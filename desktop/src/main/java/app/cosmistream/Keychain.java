package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Where the system keeps this user's secrets. Holds one: the key of {@link SecretStore}. */
interface Keychain {
  /**
   * The key, or null when this keychain certainly has none. {@code ask}: the user may be asked to unlock it (there are
   * encrypted files that need it); otherwise a locked one fails, so nobody gets a password prompt they didn't expect.
   */
  byte[] load(boolean ask) throws IOException;

  void save(byte[] key) throws IOException;

  /** Gets a key that can't be opened out of the way of {@link #save}; the system keychains simply replace theirs. */
  default void discard() throws IOException {}

  /** There is a key, but it can never be opened. */
  final class DamagedKeyException extends IOException {
    DamagedKeyException(String message) { super(message); }
  }

  /** This system's keychain, or null. COSMISTREAM_KEYCHAIN=off turns it off. */
  static Keychain system(Path configDir) {
    if ("off".equalsIgnoreCase(System.getenv("COSMISTREAM_KEYCHAIN"))) return null;
    if (Platform.isWindows()) return new Windows(configDir.resolve("secrets.key"));
    if (Platform.isMac()) return new Mac();
    return Platform.isUnixDesktop() ? new SecretService() : null;
  }

  // ---- Linux / BSD: org.freedesktop.secrets (KWallet, GNOME Keyring, KeePassXC) ----

  final class SecretService implements Keychain {
    private static final String DEST = "org.freedesktop.secrets", ROOT = "/org/freedesktop/secrets";
    private static final String IFACE = "org.freedesktop.Secret.";
    private static final Map<String, String> ATTRIBUTES = new LinkedHashMap<>(Map.of(
        "application", "app.cosmistream.CosmiStream", "purpose", "sign-ins"));

    @Override public byte[] load(boolean ask) throws IOException {
      try (Session s = new Session()) {
        String collection = s.collection();
        // KWallet shows nothing at all while its wallet is closed: "none" only counts once it is open.
        if (s.locked(collection)) {
          if (!ask) throw new IOException("the wallet is locked");
          s.unlock(collection);
        }
        return s.find(ask);
      }
    }

    @Override public void save(byte[] key) throws IOException {
      try (Session s = new Session()) {
        String collection = s.collection();
        if (s.locked(collection)) throw new IOException("the wallet is locked");
        Map<String, Object> props = new LinkedHashMap<>();
        props.put(IFACE + "Item.Label", new DBus.Variant("s", "CosmiStream sign-ins"));
        props.put(IFACE + "Item.Attributes", new DBus.Variant("a{ss}", ATTRIBUTES));
        Object[] secret = {s.session, List.of(), boxed(Base64.getEncoder().encode(key)), "text/plain"};
        DBus.Message r = s.call(collection, IFACE + "Collection", "CreateItem", "a{sv}(oayays)b", props, secret, true);
        s.prompt((String) r.arg(1));
      }
    }

    private static List<Byte> boxed(byte[] b) {
      List<Byte> l = new ArrayList<>(b.length);
      for (byte x : b) l.add(x);
      return l;
    }

    private static final class Session implements java.io.Closeable {
      private final DBus bus;
      final String session;

      Session() throws IOException {
        bus = DBus.session();
        try {
          DBus.Message r = call(ROOT, IFACE + "Service", "OpenSession", "sv", "plain", new DBus.Variant("s", ""));
          session = (String) r.arg(1);
        } catch (IOException | RuntimeException e) {
          bus.close();
          throw e;
        }
      }

      DBus.Message call(String path, String iface, String member, String sig, Object... args) throws IOException {
        return wait(bus.call(DEST, path, iface, member, sig, args), 15);
      }

      private static <T> T wait(CompletableFuture<T> f, int seconds) throws IOException {
        try {
          return f.get(seconds, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
          throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
        } catch (TimeoutException e) {
          throw new IOException("the keychain didn't answer");
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IOException("interrupted");
        }
      }

      /** The default wallet; a system without one yet would ask the user to create it, so that counts as no keychain. */
      String collection() throws IOException {
        String c = (String) call(ROOT, IFACE + "Service", "ReadAlias", "s", "default").arg(0);
        if (c == null || c.equals("/")) throw new IOException("there is no wallet");
        return c;
      }

      boolean locked(String collection) throws IOException {
        DBus.Message r = call(collection, "org.freedesktop.DBus.Properties", "Get", "ss", IFACE + "Collection", "Locked");
        return r.arg(0) instanceof DBus.Variant v && Boolean.TRUE.equals(v.value());
      }

      void unlock(String object) throws IOException {
        prompt((String) call(ROOT, IFACE + "Service", "Unlock", "ao", List.of(object)).arg(1));
      }

      byte[] find(boolean ask) throws IOException {
        DBus.Message r = call(ROOT, IFACE + "Service", "SearchItems", "a{ss}", ATTRIBUTES);
        List<?> open = (List<?>) r.arg(0), locked = (List<?>) r.arg(1);
        if (open.isEmpty() && !locked.isEmpty()) {
          if (!ask) throw new IOException("the wallet is locked");
          unlock((String) locked.get(0));
          open = locked;
        }
        if (open.isEmpty()) return null;
        Map<?, ?> secrets = (Map<?, ?>) call(ROOT, IFACE + "Service", "GetSecrets", "aoo", List.of(open.get(0)), session).arg(0);
        if (secrets.isEmpty()) throw new IOException("the wallet didn't hand out the key");
        List<?> value = (List<?>) ((Object[]) secrets.values().iterator().next())[2];
        byte[] b = new byte[value.size()];
        for (int i = 0; i < b.length; i++) b[i] = (Byte) value.get(i);
        return decode(new String(b, StandardCharsets.US_ASCII));
      }

      /** Shows the keychain's own password window when it needs one, and waits for it. */
      void prompt(String path) throws IOException {
        if (path == null || path.equals("/")) return;
        CompletableFuture<Boolean> done = new CompletableFuture<>();
        bus.onSignal(m -> {
          if (path.equals(m.path()) && "Completed".equals(m.member())) done.complete(Boolean.TRUE.equals(m.arg(0)));
        });
        wait(bus.call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "AddMatch", "s",
            "type='signal',interface='" + IFACE + "Prompt',path='" + path + "'"), 5);
        call(path, IFACE + "Prompt", "Prompt", "s", "");
        if (wait(done, 180)) throw new IOException("the wallet stayed locked");
      }

      @Override public void close() { bus.close(); }
    }
  }

  private static byte[] decode(String s) throws IOException {
    try {
      byte[] b = Base64.getDecoder().decode(s.trim());
      if (b.length == 32) return b;
    } catch (IllegalArgumentException ignored) {
    }
    throw new DamagedKeyException("the keychain has a damaged key");
  }

  /** Runs a system tool with {@code input} on stdin (secrets never go on the command line, where others can see them). */
  private static String[] run(List<String> command, String input) throws IOException {
    Process p = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    CompletableFuture.delayedExecutor(60, TimeUnit.SECONDS).execute(p::destroyForcibly);
    try (var o = p.getOutputStream()) {
      o.write(input.getBytes(StandardCharsets.US_ASCII));
    } catch (IOException ignored) {
      // it ended without reading: the exit code says why
    }
    String out = new String(p.getInputStream().readNBytes(64 * 1024), StandardCharsets.UTF_8).trim();
    try {
      return new String[]{Integer.toString(p.waitFor()), out};
    } catch (InterruptedException e) {
      p.destroyForcibly();
      Thread.currentThread().interrupt();
      throw new IOException("interrupted");
    }
  }

  // ---- Windows: the key in a file only this Windows account can open (DPAPI) ----

  final class Windows implements Keychain {
    private final Path file;

    Windows(Path file) { this.file = file; }

    @Override public byte[] load(boolean ask) throws IOException {
      if (!Files.isRegularFile(file)) return null;
      String sealed = new String(Files.readAllBytes(file), StandardCharsets.US_ASCII).trim();
      try {
        return decode(dpapi("Unprotect", sealed));
      } catch (IOException e) {
        // Another PC or Windows account, a reset password, a damaged file.
        throw new DamagedKeyException(e.getMessage());
      }
    }

    /** Renamed, not deleted: it may still open where it came from. */
    @Override public void discard() throws IOException {
      Path to = file.resolveSibling(file.getFileName() + ".old");
      for (int i = 2; Files.exists(to); i++) to = file.resolveSibling(file.getFileName() + ".old" + i);
      Files.move(file, to);
    }

    @Override public void save(byte[] key) throws IOException {
      String sealed = dpapi("Protect", Base64.getEncoder().encodeToString(key));
      if (sealed.length() < 64) throw new IOException("Windows didn't protect the key");
      SecureFiles.writeString(file, sealed);
    }

    private static String dpapi(String action, String base64) throws IOException {
      String script = "$ErrorActionPreference='Stop';Add-Type -AssemblyName System.Security;"
          + "$b=[Convert]::FromBase64String([Console]::In.ReadToEnd().Trim());"
          + "[Console]::Out.Write([Convert]::ToBase64String([Security.Cryptography.ProtectedData]::" + action
          + "($b,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)))";
      String[] r = run(List.of(AutoUpdateClient.windowsPowerShell(), "-NoLogo", "-NoProfile", "-NonInteractive", "-EncodedCommand",
          Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE))), base64);
      if (!r[0].equals("0") || r[1].isEmpty()) throw new IOException("Windows data protection failed (" + r[0] + ")");
      return r[1];
    }
  }

  // ---- macOS: the login keychain ----

  final class Mac implements Keychain {
    private static final String TOOL = "/usr/bin/security", ACCOUNT = "CosmiStream", SERVICE = "app.cosmistream.sign-ins";
    private static final String NOT_FOUND = "44";

    @Override public byte[] load(boolean ask) throws IOException {
      String[] r = run(List.of(TOOL, "find-generic-password", "-a", ACCOUNT, "-s", SERVICE, "-w"), "");
      if (r[0].equals(NOT_FOUND)) return null;
      if (!r[0].equals("0")) throw new IOException("the macOS keychain refused (" + r[0] + ")");
      return decode(r[1]);
    }

    @Override public void save(byte[] key) throws IOException {
      String[] r = run(List.of(TOOL, "-i"), "add-generic-password -U -a " + ACCOUNT + " -s " + SERVICE + " -w "
          + Base64.getEncoder().encodeToString(key) + "\n");
      if (!r[0].equals("0")) throw new IOException("the macOS keychain refused (" + r[0] + ")");
    }
  }
}
