package app.cosmistream;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Runs downloaded CloudStream {@code .cs3} plugins for real on the desktop, so their streams show up
 * in the Sources panel and play directly, like Torrentio.
 *
 * <p>The plugin runtime (CloudStream's JVM library, Kotlin, OkHttp, Jsoup, … and dex2jar, ~24 MB,
 * listed with SHA-256 pins in {@code /cloudstream/runtime.lock}) is downloaded once on first use into
 * {@code ~/.config/cosmistream/cloudstream-runtime/}. Together with the bundled
 * {@code /cloudstream/cloudstream-bridge.jar} it gets its own class loader; the app only talks to it
 * through {@link CloudStreamEngine}. By default that engine is {@link SandboxedCloudStreamEngine}: the bridge runs
 * in a separate JVM inside {@link PluginSandbox}, never in the app's own process, with one worker (and private home)
 * per plugin source, so one repository's plugins can't read another's cookies or state. If anything is missing or fails,
 * callers fall back to
 * {@link CloudStreamStreamer}'s built-in page scraper.
 */
final class CloudStreamRuntime {
  private static final String LOCK_RESOURCE = "/cloudstream/runtime.lock";
  private static final String BRIDGE_RESOURCE = "/cloudstream/cloudstream-bridge.jar";
  private static final String BRIDGE_CLASS = "app.cosmistream.csbridge.CloudStreamBridge";

  private static final Object LOCK = new Object();
  private static CloudStreamEngine engine;
  private static Function<String, SandboxedCloudStreamEngine> newWorker;
  private static final Map<String, SandboxedCloudStreamEngine> workers = new ConcurrentHashMap<>();
  private static String unavailable;
  private static volatile String status = "";

  private CloudStreamRuntime() {}

  /** Short state line for the UI ("Downloading CloudStream runtime 12/58…"), or "". */
  static String status() {
    return status;
  }

  /** True when this build carries the bridge (built with {@code desktop/cloudstream-bridge/build.sh}). */
  static boolean bundled() {
    return CloudStreamRuntime.class.getResource(BRIDGE_RESOURCE) != null
        && CloudStreamRuntime.class.getResource(LOCK_RESOURCE) != null;
  }

  /**
   * Starts the runtime if needed (downloading it the first time) and reports whether plugins can run.
   * On false, {@link #lastError()} says why; a network failure is retried on the next call.
   */
  static boolean ready(Path configDir) {
    try {
      engine(configDir);
      lastError = "";
      return true;
    } catch (Exception e) {
      lastError = e.getMessage() == null ? e.toString() : e.getMessage();
      return false;
    }
  }

  private static volatile String lastError = "";

  static String lastError() {
    return lastError;
  }

  /** Runs {@code plugin} for {@code title} and returns its links (empty list when it found none). */
  static List<CloudStreamEngine.Link> findLinks(Path configDir, CloudStreamRepos.Plugin plugin, List<String> titles,
                                                String year, boolean isSeries, Integer season, Integer episode,
                                                Consumer<String> log) throws Exception {
    CloudStreamRepos.verifyInstalledPlugin(configDir, plugin); // refuse a .cs3 changed since install
    CloudStreamEngine e = engine(configDir);
    if (e instanceof SandboxedCloudStreamEngine) {
      e = workers.computeIfAbsent(sourceKey(CloudStreamRepos.loadInstalled(configDir), plugin.localPath()), newWorker);
    }
    return e.findLinks(Path.of(plugin.localPath()), plugin.name(), configDir.resolve("cloudstream-classes"), titles, year,
        isSeries, season, episode, 40_000, log);
  }

  private static final java.util.concurrent.ScheduledExecutorService PREPARE =
      java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "cs-prepare");
        t.setDaemon(true);
        return t;
      });
  private static java.util.concurrent.ScheduledFuture<?> preparing; // guarded by PREPARE

  /**
   * Converts the installed plugins that aren't yet, in the background: after one was installed, and after the app has
   * started. Several calls in a row (a list of plugins being installed) become one run.
   */
  static void prepareLater(Path configDir, long delayMs) {
    if (!bundled() || PluginSandbox.cloudStreamInProcess()) return;
    synchronized (PREPARE) {
      if (preparing != null) preparing.cancel(false);
      preparing = PREPARE.schedule(() -> prepareAll(configDir), delayMs, TimeUnit.MILLISECONDS);
    }
  }

  private static void prepareAll(Path configDir) {
    List<CloudStreamRepos.Plugin> all = CloudStreamRepos.loadInstalled(configDir).stream()
        .filter(CloudStreamRepos.Plugin::isInstalled).toList();
    if (all.isEmpty()) return;
    var pool = java.util.concurrent.Executors.newFixedThreadPool(Math.min(4, all.size()), r -> {
      Thread t = new Thread(r, "cs-prepare-plugin");
      t.setDaemon(true);
      return t;
    });
    try {
      if (!(engine(configDir) instanceof SandboxedCloudStreamEngine)) return;
      for (CloudStreamRepos.Plugin p : all) {
        pool.submit(() -> {
          try {
            CloudStreamRepos.verifyInstalledPlugin(configDir, p);
            workers.computeIfAbsent(sourceKey(all, p.localPath()), newWorker).prepare(Path.of(p.localPath()));
          } catch (Exception e) {
            System.err.println("[cloudstream] " + p.internalName() + " not converted: " + e.getMessage()); // a search says it too
          }
        });
      }
    } catch (Exception e) {
      System.err.println("[cloudstream] plugins not converted ahead: " + e.getMessage());
    } finally {
      pool.shutdown();
    }
  }

  /**
   * Which worker runs the plugin file: a hash of the folder it was downloaded from, so a source can't claim to be
   * another one (its name it can). A local import is a source of its own. Taken from the install record, not from
   * {@code plugin}: a listing can lend an installed file another repository's URL.
   */
  static String sourceKey(List<CloudStreamRepos.Plugin> installed, String localPath) {
    String source = localPath;
    for (CloudStreamRepos.Plugin p : installed) {
      if (p.localPath().equals(localPath) && p.url().lastIndexOf('/') > 0) {
        source = p.url().substring(0, p.url().lastIndexOf('/'));
      }
    }
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(source.getBytes(StandardCharsets.UTF_8)), 0, 8);
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Builds the mpv source for a link: headers go over IPC as {@code user-agent}/{@code referrer}/{@code http-header-fields}. */
  static PlayerOverlay.Source toSource(CloudStreamEngine.Link link, String label) {
    Map<String, String> props = new LinkedHashMap<>();
    StringBuilder extra = new StringBuilder();
    String referer = link.referer();
    for (Map.Entry<String, String> h : link.headers().entrySet()) {
      String k = h.getKey(), v = h.getValue();
      if (k == null || v == null) continue;
      String ck = k.replace("\r", "").replace("\n", "").trim();
      String cv = v.replace("\r", " ").replace("\n", " ").trim();
      if (ck.isEmpty() || cv.isEmpty()) continue;
      if (ck.equalsIgnoreCase("user-agent")) props.put("user-agent", cv);
      else if (ck.equalsIgnoreCase("referer") || ck.equalsIgnoreCase("referrer")) referer = cv;
      else extra.append(ck).append(": ").append(cv).append('\n');
    }
    props.putIfAbsent("user-agent", VideoExtractors.BROWSER_UA);
    if (referer != null && !referer.isBlank()) props.put("referrer", referer);
    if (extra.length() > 0) props.put("http-header-fields", extra.toString());
    List<PlayerOverlay.ExternalSub> subs = new ArrayList<>();
    for (CloudStreamEngine.Subtitle s : link.subtitles()) {
      if (s.url() == null || s.url().isBlank()) continue;
      String lang = s.lang() == null ? "" : s.lang();
      boolean pick = subs.isEmpty() && lang.toLowerCase(Locale.ROOT).matches(".*(t[uü]rk|tr\\b).*");
      subs.add(new PlayerOverlay.ExternalSub(s.url(), lang.isBlank() ? "Subtitle" : lang, lang, pick));
    }
    return new PlayerOverlay.Source(link.url(), props, subs, 0, label);
  }

  /** "1080p" style label for a CloudStream quality value (Qualities enum ints), or "". */
  static String qualityLabel(int q) {
    if (q >= 2160) return "4K";
    if (q >= 1440) return "1440p";
    if (q >= 1080) return "1080p";
    if (q >= 720) return "720p";
    if (q >= 480) return "480p";
    if (q >= 360) return "360p";
    if (q > 0) return q + "p";
    return "";
  }

  /**
   * {@code cosmistream --plugin-sandbox-test}: starts the plugin worker in the sandbox and checks from inside that the
   * runtime loads, HTTPS works, and neither a file next to its folders nor the home folder can be read. With CosmiStream's
   * own Java inside the home folder (an unpacked portable build), the sandbox shows the empty folders that lead to
   * it: then everything else in the home folder must be hidden. Uses a temporary config folder. Returns the exit code: 0 only when plugins are isolated and still work.
   */
  static int sandboxTest() {
    Path dir = null;
    boolean ok = false;
    try {
      dir = Files.createTempDirectory("cosmistream-sandbox-test");
      Path secret = Files.writeString(dir.resolve("secret"), "must stay unreadable");
      PluginSandbox.configure(dir, System.err::println);
      if (!(engine(dir) instanceof SandboxedCloudStreamEngine worker)) throw new IOException("plugins run inside the app");
      Path home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
      Path java = Path.of(System.getProperty("java.home", "/usr")).toAbsolutePath().normalize();
      boolean javaInHome = java.startsWith(home) && !java.equals(home);
      List<String> paths = new ArrayList<>(List.of(secret.toString(), home.toString()));
      if (javaInHome) {
        Path toJava = home.resolve(java.getName(home.getNameCount()));
        try (var entries = Files.list(home)) {
          entries.filter(p -> !p.equals(toJava)).sorted().limit(8).forEach(p -> paths.add(p.toString()));
        }
      }
      Map<String, Object> r = worker.selftest("https://codefloe.com/", paths);
      System.out.println("sandbox: " + PluginSandbox.status() + " (" + PluginSandbox.describe() + ")");
      System.out.println("runtime: " + Json.str(r, "runtime"));
      System.out.println("https:   " + Json.str(r, "http"));
      Map<String, Object> reads = Json.obj(r.get("reads"));
      boolean denied = reads != null && reads.size() == paths.size();
      if (reads != null) {
        for (Map.Entry<String, Object> e : reads.entrySet()) {
          String result = String.valueOf(e.getValue());
          // Only the folder that leads to CosmiStream's Java may show in the home folder, nothing beside it.
          boolean pathToJava = javaInHome && e.getKey().equals(home.toString()) && result.equals("READABLE directory (1 entries)");
          System.out.println("read " + e.getKey() + ": " + (pathToJava ? "only the folder with CosmiStream's Java" : result));
          denied &= pathToJava || result.startsWith("denied");
        }
      }
      // Linux: the desktop's Unix sockets (X11 …) share the network namespace, so none may be opened at all.
      String unix = Json.str(r, "unix");
      boolean filtered = PluginSandbox.seccompSupported()
          && (PluginSandbox.mode() == PluginSandbox.Mode.BWRAP || PluginSandbox.mode() == PluginSandbox.Mode.FLATPAK);
      System.out.println("unix sockets: " + unix + (filtered ? "" : " (not filtered here)"));
      ok = PluginSandbox.isolated() && denied && (!filtered || String.valueOf(unix).startsWith("denied")) && String.valueOf(r.get("runtime")).startsWith("loaded")
          && String.valueOf(r.get("http")).startsWith("HTTP ");
    } catch (Exception e) {
      System.out.println("failed: " + e.getMessage());
    } finally {
      if (dir != null) {
        try (var files = Files.walk(dir)) {
          files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException ignored) {}
      }
    }
    System.out.println(ok ? "PASS" : "FAIL");
    return ok ? 0 : 1;
  }

  // ---------- Engine bootstrap ----------

  private static CloudStreamEngine engine(Path configDir) throws Exception {
    synchronized (LOCK) {
      if (engine != null) return engine;
      if (unavailable != null) throw new IOException(unavailable);
      if (!bundled()) {
        unavailable = "This CosmiStream build has no CloudStream plugin runtime";
        throw new IOException(unavailable);
      }
      if (!PluginSandbox.cloudStreamInProcess() && PluginSandbox.mode() == PluginSandbox.Mode.NONE) {
        PluginSandbox.noticeIfUnsandboxed();
        throw new IOException(PluginSandbox.blockedMessage());
      }
      try {
        Path dir = configDir.resolve("cloudstream-runtime");
        Files.createDirectories(dir);
        List<Path> jars = new ArrayList<>(ensureRuntime(dir));
        jars.add(extractBridge(dir));
        if (!PluginSandbox.cloudStreamInProcess()) {
          // Default: plugins run in a separate, sandboxed JVM (see PluginSandbox / CloudStreamWorker).
          dropOldClassCache(configDir.resolve("cloudstream-jvm"));
          Function<String, SandboxedCloudStreamEngine> create = key -> new SandboxedCloudStreamEngine(jars, dir,
              CloudStreamRepos.pluginsDir(configDir), configDir.resolve("cloudstream-classes"),
              configDir.resolve("cloudstream-homes").resolve(key));
          newWorker = create;
          SandboxedCloudStreamEngine sandboxed = create.apply("check"); // loads no plugin
          status = "Starting CloudStream plugin sandbox\u2026";
          try {
            sandboxed.start();
          } catch (IOException e) {
            // Not a network problem: don't respawn a failing worker on every search this session.
            throw new IllegalStateException("plugin sandbox did not start (" + e.getMessage() + ")", e);
          }
          engine = sandboxed;
          status = "";
          return engine;
        }
        System.err.println("[cloudstream] WARNING: plugins run inside the app (COSMISTREAM_PLUGIN_SANDBOX=inprocess)");
        List<URL> urls = new ArrayList<>();
        for (Path jar : jars) urls.add(jar.toUri().toURL());
        URLClassLoader cl = new URLClassLoader(urls.toArray(URL[]::new), CloudStreamRuntime.class.getClassLoader());
        try {
          engine = (CloudStreamEngine) cl.loadClass(BRIDGE_CLASS).getDeclaredConstructor().newInstance();
        } catch (Throwable t) {
          try { cl.close(); } catch (IOException ignored) {}
          throw t;
        }
        status = "";
        return engine;
      } catch (IOException e) {
        status = "";
        throw e; // network trouble: try again next time
      } catch (Throwable t) {
        status = "";
        unavailable = "CloudStream runtime failed to start: " + (t instanceof IllegalStateException && t.getMessage() != null ? t.getMessage() : t.toString());
        throw new IOException(unavailable, t);
      }
    }
  }

  /**
   * Deletes the converted plugins of earlier versions, which plugin code could rewrite. Only jars lying directly in
   * that folder, and no link or junction is followed.
   */
  private static void dropOldClassCache(Path old) {
    try {
      var a = Files.readAttributes(old, java.nio.file.attribute.BasicFileAttributes.class,
          java.nio.file.LinkOption.NOFOLLOW_LINKS);
      if (!a.isDirectory() || a.isOther()) return;
      try (var list = Files.list(old)) {
        for (Path p : list.toList()) {
          if (p.getFileName().toString().endsWith(".jar")) Files.deleteIfExists(p);
        }
      }
      Files.delete(old);
    } catch (IOException ignored) {}
  }

  private record Pin(String sha256, String url, String file) {}

  private static List<Pin> pins() throws IOException {
    List<Pin> out = new ArrayList<>();
    try (InputStream in = CloudStreamRuntime.class.getResourceAsStream(LOCK_RESOURCE)) {
      if (in == null) throw new IOException("runtime.lock missing");
      BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
      for (String line; (line = r.readLine()) != null; ) {
        line = line.trim();
        if (line.isEmpty() || line.startsWith("#")) continue;
        String[] parts = line.split("\\s+");
        if (parts.length < 2 || !parts[0].matches("[0-9a-f]{64}") || !parts[1].startsWith("https://")) continue;
        String name = parts[1].substring(parts[1].lastIndexOf('/') + 1);
        out.add(new Pin(parts[0], parts[1], parts[0].substring(0, 12) + "-" + name));
      }
    }
    return out;
  }

  private static final long MAX_RUNTIME_JAR_BYTES = 48L * 1024 * 1024;
  private static final HttpClient RUNTIME_HTTP = HttpClient.newBuilder()
      .connectTimeout(Duration.ofSeconds(15))
      .followRedirects(HttpClient.Redirect.NORMAL)
      .build();

  private static boolean verifySha256(Path file, String expectedHex) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      try (InputStream in = Files.newInputStream(file)) {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) >= 0) md.update(buf, 0, n);
      }
      return HexFormat.of().formatHex(md.digest()).equalsIgnoreCase(expectedHex);
    } catch (Exception e) {
      return false;
    }
  }

  /** Downloads missing or modified runtime jars, verifying each against its pinned SHA-256; removes stale ones. */
  private static List<Path> ensureRuntime(Path dir) throws IOException {
    List<Pin> pins = pins();
    List<Path> jars = new ArrayList<>();
    int done = 0;
    for (Pin p : pins) {
      Path target = dir.resolve(p.file());
      done++;
      if (!Files.isRegularFile(target) || !verifySha256(target, p.sha256())) {
        status = "Setting up CloudStream support (one-time download " + done + "/" + pins.size() + ")…";
        download(RUNTIME_HTTP, p, target);
      }
      jars.add(target);
    }
    try (var list = Files.list(dir)) {
      List<String> keep = new ArrayList<>();
      for (Pin p : pins) keep.add(p.file());
      list.filter(f -> f.getFileName().toString().endsWith(".jar") && !keep.contains(f.getFileName().toString())
              && !f.getFileName().toString().startsWith("bridge-"))
          .forEach(f -> { try { Files.deleteIfExists(f); } catch (IOException ignored) {} });
    }
    return jars;
  }

  private static void download(HttpClient http, Pin p, Path target) throws IOException {
    Path tmp = Files.createTempFile(target.getParent(), target.getFileName().toString() + "-", ".part");
    try {
      HttpRequest req = HttpRequest.newBuilder(URI.create(p.url())).timeout(Duration.ofSeconds(30))
          .header("User-Agent", "CosmiStream").GET().build();
      HttpResponse<InputStream> resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
      if (resp.statusCode() != 200) {
        resp.body().close();
        throw new IOException("HTTP " + resp.statusCode() + " for " + p.url());
      }
      long deadline = System.currentTimeMillis() + Duration.ofMinutes(3).toMillis();
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      try (InputStream in = new DigestInputStream(resp.body(), md);
           java.io.OutputStream out = Files.newOutputStream(tmp)) {
        byte[] buf = new byte[16384];
        long total = 0;
        int n;
        while ((n = in.read(buf)) >= 0) {
          if (System.currentTimeMillis() > deadline) throw new IOException("Download timed out for " + p.url());
          total += n;
          if (total > MAX_RUNTIME_JAR_BYTES) throw new IOException("Runtime jar exceeds size limit: " + p.url());
          out.write(buf, 0, n);
        }
      }
      String got = HexFormat.of().formatHex(md.digest());
      if (!got.equals(p.sha256())) throw new IOException("Checksum mismatch for " + p.url());
      try {
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException("Interrupted", e);
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IOException(e);
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  private static Path extractBridge(Path dir) throws Exception {
    byte[] bytes;
    try (InputStream in = CloudStreamRuntime.class.getResourceAsStream(BRIDGE_RESOURCE)) {
      if (in == null) throw new IOException("cloudstream-bridge.jar missing");
      bytes = in.readAllBytes();
    }
    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)).substring(0, 12);
    Path target = dir.resolve("bridge-" + hash + ".jar");
    if (!Files.isRegularFile(target)) {
      Path tmp = Files.createTempFile(dir, "bridge-" + hash + "-", ".part");
      try {
        Files.write(tmp, bytes);
        try {
          Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
          Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
      } finally {
        Files.deleteIfExists(tmp);
      }
      try (var list = Files.list(dir)) {
        list.filter(f -> f.getFileName().toString().startsWith("bridge-") && !f.equals(target))
            .forEach(f -> { try { Files.deleteIfExists(f); } catch (IOException ignored) {} });
      }
    }
    return target;
  }
}
