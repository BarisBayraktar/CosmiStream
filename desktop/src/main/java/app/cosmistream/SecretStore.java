package app.cosmistream;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts saved sign-ins (tokens, API keys, add-on addresses) with AES-256-GCM. The key is random and lives in the
 * system's keychain ({@link Keychain}: KWallet / GNOME Keyring, Windows, macOS), not next to the files, so a copied
 * config folder or disk doesn't give the accounts away. Without a usable keychain the files stay readable only by
 * this user account (0600), as before.
 *
 * <p>A file that can't be opened is never overwritten while the keychain is merely locked, and is set aside
 * ({@code .locked}) when its key is gone for good.
 */
final class SecretStore {
  private static final String FILE_HEAD = "cosmistream-encrypted 1 ";
  private static final String VALUE_HEAD = "encrypted:1:";
  /** Holds the id of the key in use: its presence says that a missing key is a problem, not a first start. */
  private static final String MARKER = "secrets.id";
  /** Files that hold sign-ins or keys; ones from before this version are encrypted at the next start. */
  private static final Pattern FILES = Pattern.compile(
      "(trakt|trackers|jellyfin)(-.*)?\\.properties|anime-tracking\\.properties|addons\\.txt|livetv_custom\\.txt|live_uploaded\\.m3u|tv_devices\\.json");

  /** The files are encrypted and their key can't be read right now. */
  static final class LockedException extends IOException {
    LockedException() { super("The saved sign-ins are locked: the system keychain didn't give their key"); }
  }

  enum State { PLAIN, READY, LOCKED }

  private static volatile State state = State.PLAIN;
  private static volatile byte[] key;
  private static volatile String keyId = "";

  private SecretStore() {}

  static State state() { return state; }

  static boolean isSecretFile(String name) { return FILES.matcher(name).matches(); }

  // ---- Opening ----

  /** Fetches (first time: makes) the key and encrypts files from older versions. Blocks while the keychain asks for its password. */
  static synchronized State open(Path configDir, Keychain chain) {
    Path marker = configDir.resolve(MARKER);
    String known = null;
    try {
      if (Files.isRegularFile(marker)) known = Files.readString(marker, StandardCharsets.UTF_8).trim();
    } catch (IOException e) {
      known = "?";
    }
    if (known != null && known.isEmpty()) known = "?";
    key = null;
    keyId = "";
    state = known == null ? State.PLAIN : State.LOCKED;
    if (chain == null) return state;
    try {
      byte[] k;
      try {
        k = chain.load(known != null);
      } catch (Keychain.DamagedKeyException e) {
        // Nothing on disk depends on it (say after "Sign In Again"): set it aside, or encryption stays off for good.
        if (known != null || secretFiles(configDir).stream().anyMatch(SecretStore::isEncrypted)) throw e;
        chain.discard();
        k = null;
      }
      if (k == null) {
        // Encrypted files without their key (another wallet, a copied config folder): the user decides, see startOver.
        if (known != null) throw new IOException("there is no key for the saved sign-ins");
        byte[] fresh = new byte[32];
        new SecureRandom().nextBytes(fresh);
        chain.save(fresh);
        k = chain.load(true);
        // Only rely on a keychain that hands back what it was given.
        if (k == null || !MessageDigest.isEqual(k, fresh)) throw new IOException("the keychain didn't keep the key");
      }
      if (k.length != 32) throw new IOException("the keychain has a key of the wrong size");
      String id = idOf(k);
      if (known == null) SecureFiles.writeString(marker, id);
      else if (!id.equals(known)) throw new IOException("the key isn't the one the saved sign-ins were encrypted with");
      key = k;
      keyId = id;
      state = State.READY;
    } catch (IOException | GeneralSecurityException | RuntimeException e) {
      System.err.println("Keychain: " + e.getMessage());
      return state;
    }
    encryptOldFiles(configDir);
    return state;
  }

  /** Gives up on files whose key is gone: sets them aside, so the user can sign in again. */
  static synchronized void startOver(Path configDir) throws IOException {
    for (Path f : secretFiles(configDir)) if (isEncrypted(f)) setAside(f);
    Files.deleteIfExists(configDir.resolve(MARKER));
    key = null;
    keyId = "";
    state = State.PLAIN;
  }

  private static List<Path> secretFiles(Path configDir) {
    try (Stream<Path> s = Files.list(configDir)) {
      return s.filter(p -> FILES.matcher(p.getFileName().toString()).matches() && Files.isRegularFile(p)).toList();
    } catch (IOException e) {
      return List.of();
    }
  }

  private static void encryptOldFiles(Path configDir) {
    for (Path f : secretFiles(configDir)) {
      try {
        byte[] raw = Files.readAllBytes(f);
        if (!startsWith(raw, FILE_HEAD)) writeBytes(f, raw);
      } catch (IOException e) {
        System.err.println("Could not encrypt " + f.getFileName() + ": " + e.getMessage());
      }
    }
  }

  // ---- Files ----

  static String readString(Path f) throws IOException {
    return new String(readBytes(f), StandardCharsets.UTF_8);
  }

  static List<String> readLines(Path f) throws IOException {
    return readString(f).lines().toList();
  }

  static void writeString(Path f, String text) throws IOException {
    writeBytes(f, text.getBytes(StandardCharsets.UTF_8));
  }

  /** Writes a restored config file, encrypted when it is one that holds secrets. */
  static void writeConfig(Path f, String text) throws IOException {
    if (isSecretFile(f.getFileName().toString())) writeString(f, text);
    else SecureFiles.writeString(f, text);
  }

  static void load(Path f, Properties into) throws IOException {
    byte[] raw = readBytes(f);
    try {
      into.load(new java.io.ByteArrayInputStream(raw));
    } catch (IllegalArgumentException e) {
      throw new IOException("damaged file", e);
    }
  }

  static void store(Path f, Properties p, String comment) throws IOException {
    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
    p.store(o, comment);
    writeBytes(f, o.toByteArray());
  }

  private static byte[] readBytes(Path f) throws IOException {
    byte[] raw = Files.readAllBytes(f);
    if (!startsWith(raw, FILE_HEAD)) return raw;
    return decrypt(new String(raw, FILE_HEAD.length(), raw.length - FILE_HEAD.length(), StandardCharsets.US_ASCII).trim(), "file");
  }

  private static synchronized void writeBytes(Path f, byte[] plain) throws IOException {
    boolean lost = false;
    if (Files.isRegularFile(f) && isEncrypted(f)) {
      if (state == State.LOCKED) throw new LockedException(); // keep what is there: the key may be back next time
      if (state == State.PLAIN) lost = true;
      else {
        try { readBytes(f); } catch (IOException e) { lost = true; }
      }
    }
    byte[] out = plain;
    if (state == State.READY) {
      String sealed = encrypt(plain, "file");
      if (!Arrays.equals(decrypt(sealed, "file"), plain)) throw new IOException("encryption check failed");
      out = (FILE_HEAD + sealed + "\n").getBytes(StandardCharsets.US_ASCII);
    }
    if (lost) setAside(f);
    SecureFiles.write(f, out);
  }

  private static void setAside(Path f) throws IOException {
    Path to = f.resolveSibling(f.getFileName() + ".locked");
    for (int i = 2; Files.exists(to); i++) to = f.resolveSibling(f.getFileName() + ".locked" + i);
    Files.move(f, to, StandardCopyOption.ATOMIC_MOVE);
  }

  static boolean isEncrypted(Path f) {
    try (var in = Files.newInputStream(f)) {
      return startsWith(in.readNBytes(FILE_HEAD.length()), FILE_HEAD);
    } catch (IOException e) {
      return false;
    }
  }

  private static boolean startsWith(byte[] b, String head) {
    byte[] h = head.getBytes(StandardCharsets.US_ASCII);
    return b.length >= h.length && Arrays.equals(b, 0, h.length, h, 0, h.length);
  }

  // ---- Single values in the settings file ----

  /** Settings whose value is a secret, or an address that can carry a user name and password. */
  static boolean isSecretSetting(String name) {
    String k = name.toLowerCase(Locale.ROOT);
    return k.endsWith("apikey") || k.endsWith(".pass") || k.endsWith("password") || k.endsWith("token") || k.endsWith("secret")
        || k.equals(TvServer.PREF_PIN) || k.equals("iptv.m3u") || k.startsWith("iptv.m3u.url") || k.equals("livetv.epg.url");
  }

  /** A copy of {@code p} to write to disk, with its secrets encrypted. */
  static Properties sealSettings(Properties p) {
    Properties out = new Properties();
    for (String n : p.stringPropertyNames()) {
      String v = p.getProperty(n);
      // An unreadable value is kept as it is until its key is back.
      if (state == State.READY && !v.isEmpty() && isSecretSetting(n) && !v.startsWith(VALUE_HEAD)) {
        try {
          v = VALUE_HEAD + encrypt(v.getBytes(StandardCharsets.UTF_8), n);
        } catch (IOException e) {
          System.err.println("Could not encrypt the setting " + n + ": " + e.getMessage());
        }
      }
      out.setProperty(n, v);
    }
    return out;
  }

  /** Values that couldn't be opened are kept here (encrypted) and written back, instead of being used as text. */
  private static final java.util.Map<String, String> unreadable = new java.util.concurrent.ConcurrentHashMap<>();

  static void openSettings(Properties p) {
    for (String n : p.stringPropertyNames()) {
      String v = p.getProperty(n);
      if (!v.startsWith(VALUE_HEAD)) continue;
      try {
        p.setProperty(n, new String(decrypt(v.substring(VALUE_HEAD.length()), n), StandardCharsets.UTF_8));
        unreadable.remove(n);
      } catch (IOException e) {
        unreadable.put(n, v);
        p.remove(n);
      }
    }
  }

  /** The settings text to write: secrets encrypted, and ones that couldn't be read kept unless set again. */
  static Properties settingsForDisk(Properties p) {
    Properties out = sealSettings(p);
    unreadable.forEach((n, v) -> { if (state == State.LOCKED && p.getProperty(n, "").isEmpty()) out.setProperty(n, v); });
    return out;
  }

  /** The settings file's text with its secrets readable (for a backup). */
  static String openSettingsText(String content) throws IOException {
    Properties p = new Properties();
    p.load(new StringReader(content));
    for (String n : p.stringPropertyNames()) {
      String v = p.getProperty(n);
      if (!v.startsWith(VALUE_HEAD)) continue;
      try {
        p.setProperty(n, new String(decrypt(v.substring(VALUE_HEAD.length()), n), StandardCharsets.UTF_8));
      } catch (IOException e) {
        p.remove(n);
      }
    }
    StringWriter w = new StringWriter();
    p.store(w, "CosmiStream settings");
    return w.toString();
  }

  // ---- AES-256-GCM ----

  private static String idOf(byte[] k) throws GeneralSecurityException {
    MessageDigest d = MessageDigest.getInstance("SHA-256");
    d.update("CosmiStream key id".getBytes(StandardCharsets.US_ASCII));
    return HexFormat.of().formatHex(d.digest(k), 0, 8);
  }

  private static String encrypt(byte[] plain, String about) throws IOException {
    byte[] k = key;
    if (k == null) throw new LockedException();
    try {
      byte[] nonce = new byte[12];
      new SecureRandom().nextBytes(nonce);
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(k, "AES"), new GCMParameterSpec(128, nonce));
      c.updateAAD(about.getBytes(StandardCharsets.UTF_8));
      byte[] sealed = c.doFinal(plain);
      byte[] all = Arrays.copyOf(nonce, 12 + sealed.length);
      System.arraycopy(sealed, 0, all, 12, sealed.length);
      return keyId + ":" + Base64.getEncoder().encodeToString(all);
    } catch (GeneralSecurityException e) {
      throw new IOException("encryption failed", e);
    }
  }

  private static byte[] decrypt(String sealed, String about) throws IOException {
    byte[] k = key;
    if (k == null) throw new LockedException();
    int colon = sealed.indexOf(':');
    if (colon < 0) throw new IOException("damaged file");
    if (!sealed.substring(0, colon).equals(keyId)) throw new IOException("encrypted with another key");
    try {
      byte[] all = Base64.getDecoder().decode(sealed.substring(colon + 1));
      if (all.length < 28) throw new IOException("damaged file");
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(k, "AES"), new GCMParameterSpec(128, all, 0, 12));
      c.updateAAD(about.getBytes(StandardCharsets.UTF_8));
      return c.doFinal(all, 12, all.length - 12);
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      throw new IOException("damaged file", e);
    }
  }
}
