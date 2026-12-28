package app.cosmistream;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Desktop counterpart of CloudStream's {@code CloudflareKiller}: when a provider site answers with a
 * Cloudflare challenge page, the page is opened in a real Chromium-family browser (Chromium, Chrome,
 * Brave, Edge, Vivaldi; or {@code COSMISTREAM_BROWSER}) with its own CosmiStream profile. The browser
 * runs the challenge itself; when a click is needed the window is brought on screen for the user.
 * The resulting {@code cf_clearance} cookie and the browser's user agent are then reused for that site.
 *
 * <p>Talks to the browser over the DevTools protocol through {@code --remote-debugging-pipe} (two owner-only
 * FIFOs on fds 3/4), so no other local process can attach to the browser and read the profile's cookies. Only
 * when FIFOs can't be created does it fall back to a random loopback port, and the browser is closed right after
 * the check either way. Clearances are cached until
 * they expire, and the profile keeps them across runs. A site that could not be cleared is not
 * retried for a few minutes.
 */
public final class CloudflareSolver {
  /** Cookies + user agent that pass a site's Cloudflare check (the cookie is bound to this user agent). */
  public record Clearance(String userAgent, Map<String, String> cookies, long expiresAtMs) {
    public String cookieHeader() {
      StringBuilder sb = new StringBuilder();
      cookies.forEach((k, v) -> {
        if (sb.length() > 0) sb.append("; ");
        sb.append(k).append('=').append(v);
      });
      return sb.toString();
    }
  }

  private static final long AUTO_WAIT_MS = 12_000;
  private static final long TOTAL_WAIT_MS = 120_000;
  private static final long FAILURE_BACKOFF_MS = 5 * 60_000;
  private static final int MAX_CDP_MESSAGE_CHARS = 16 * 1024 * 1024;
  private static final HttpClient WS_HTTP = HttpClient.newBuilder()
      .connectTimeout(java.time.Duration.ofSeconds(10))
      .build();

  private static final Map<String, Clearance> CACHE = new ConcurrentHashMap<>();
  private static final Map<String, Long> FAILED_UNTIL = new ConcurrentHashMap<>();
  private static volatile Path profileDir;
  private static volatile Consumer<String> notifier = m -> {};
  private static volatile String lastProblem = "";
  /** Set inside the sandboxed CloudStream worker: solving is delegated to the app (which owns the browser). */
  private static volatile java.util.function.Function<String, Clearance> remote;

  private CloudflareSolver() {}

  /** Inside Flatpak (own check: this class is also compiled into the CloudStream bridge, without YtDlp). */
  private static boolean inFlatpak() {
    return System.getenv("FLATPAK_ID") != null || Files.exists(Path.of("/.flatpak-info"));
  }

  /** Worker only: forward {@link #solve} to the parent process instead of launching a browser here. */
  public static void useRemote(java.util.function.Function<String, Clearance> solver) {
    remote = solver;
  }

  /** Called once by the app: where the browser profile lives and how to tell the user to finish a check. */
  static void configure(Path configDir, Consumer<String> userNotifier) {
    profileDir = configDir.resolve("cloudflare-browser");
    if (userNotifier != null) notifier = userNotifier;
  }

  /** Why the last solve failed (no browser found, timed out, …), or "". */
  public static String lastProblem() {
    return lastProblem;
  }

  /** A still-valid clearance for {@code host} (or a parent domain), or null. */
  public static Clearance cached(String host) {
    if (host == null) return null;
    String h = host.toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    for (Map.Entry<String, Clearance> e : CACHE.entrySet()) {
      String d = e.getKey();
      if ((h.equals(d) || h.endsWith("." + d)) && e.getValue().expiresAtMs() > now) return e.getValue();
    }
    return null;
  }

  /** True when a response looks like a Cloudflare challenge (not an ordinary 403/503 from the site). */
  public static boolean isChallenge(int status, String server, String cfMitigated, String bodyStart) {
    if (status != 403 && status != 503 && status != 429) return false;
    if (cfMitigated != null && cfMitigated.toLowerCase(Locale.ROOT).contains("challenge")) return true;
    boolean cf = server != null && server.toLowerCase(Locale.ROOT).contains("cloudflare");
    String b = bodyStart == null ? "" : bodyStart.toLowerCase(Locale.ROOT);
    return cf && (b.contains("challenge-platform") || b.contains("cf-turnstile") || b.contains("just a moment")
        || b.contains("cf_chl_") || b.contains("verify you are human") || b.contains("attention required"));
  }

  /**
   * Opens {@code url} in the browser until it gets a {@code cf_clearance} cookie for the site (blocking,
   * at most about two minutes). Returns null when no browser is available or the check was not passed.
   */
  public static Clearance solve(String url) {
    URI uri;
    try {
      uri = URI.create(url);
    } catch (IllegalArgumentException e) {
      return null;
    }
    String scheme = uri.getScheme();
    if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) return null;
    String host = uri.getHost();
    if (host == null) return null;
    host = host.toLowerCase(Locale.ROOT);
    Clearance have = cached(host);
    if (have != null) return have;
    Long until = FAILED_UNTIL.get(host);
    if (until != null && until > System.currentTimeMillis()) return null;
    synchronized (CloudflareSolver.class) {
      have = cached(host); // solved by another thread while we waited
      if (have != null) return have;
      until = FAILED_UNTIL.get(host);
      if (until != null && until > System.currentTimeMillis()) return null;
      Clearance c = null;
      try {
        java.util.function.Function<String, Clearance> r = remote;
        c = r != null ? r.apply(url) : runBrowser(url, host);
      } catch (Exception e) {
        lastProblem = "Cloudflare check for " + host + " failed: " + e.getMessage();
      }
      if (c == null) {
        FAILED_UNTIL.put(host, System.currentTimeMillis() + FAILURE_BACKOFF_MS);
        return null;
      }
      FAILED_UNTIL.remove(host);
      CACHE.put(host.replaceFirst("^www\\.", ""), c);
      lastProblem = "";
      return c;
    }
  }

  // ---------- Browser ----------

  static String findBrowser() {
    String forced = System.getenv("COSMISTREAM_BROWSER");
    if (forced != null && !forced.isBlank()) return forced.trim();
    String[] names = {
        "chromium", "chromium-browser", "google-chrome-stable", "google-chrome", "brave-browser", "brave",
        "microsoft-edge-stable", "microsoft-edge", "vivaldi-stable", "vivaldi", "thorium-browser", "ungoogled-chromium"
    };
    String path = System.getenv("PATH");
    List<String> dirs = new ArrayList<>(List.of((path == null ? "" : path).split(":")));
    dirs.add("/usr/bin");
    dirs.add("/usr/local/bin");
    dirs.add("/opt/google/chrome");
    // Windows and macOS install browsers in fixed app folders, not on PATH.
    List<String> fixed = new ArrayList<>();
    if (Platform.isWindows()) {
      for (String env : new String[]{"ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA"}) {
        String b = System.getenv(env);
        if (b == null) continue;
        fixed.add(b + "\\Google\\Chrome\\Application\\chrome.exe");
        fixed.add(b + "\\Microsoft\\Edge\\Application\\msedge.exe");
        fixed.add(b + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe");
        fixed.add(b + "\\Chromium\\Application\\chrome.exe");
        fixed.add(b + "\\Vivaldi\\Application\\vivaldi.exe");
      }
    } else if (Platform.isMac()) {
      fixed.add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
      fixed.add("/Applications/Chromium.app/Contents/MacOS/Chromium");
      fixed.add("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser");
      fixed.add("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge");
      fixed.add("/Applications/Vivaldi.app/Contents/MacOS/Vivaldi");
    }
    if (Libre.ENABLED) {
      // Free browsers only (Chrome, Edge and Vivaldi are nonfree): see Libre.
      names = new String[]{"chromium", "chromium-browser", "ungoogled-chromium"};
      fixed.clear();
    }
    if (inFlatpak()) return findHostBrowser(names);
    for (String f : fixed) if (Files.isRegularFile(Path.of(f))) return f;
    if (Platform.isWindows()) dirs = new ArrayList<>(List.of((path == null ? "" : path).split(";")));
    for (String n : names) {
      String w = Platform.isWindows() ? Platform.which(n) : null;
      if (w != null) return w;
      for (String d : dirs) {
        if (d.isBlank()) continue;
        Path p = Path.of(d, n);
        if (Files.isExecutable(p)) return p.toString();
      }
    }
    return null;
  }

  /**
   * Inside Flatpak there is no browser in the sandbox: the host's is used, started with {@code flatpak-spawn --host}
   * (the app may already run host commands; see the manifest). Returns its host path, or null.
   */
  private static String findHostBrowser(String[] names) {
    StringBuilder sh = new StringBuilder();
    for (String n : names) sh.append("command -v '").append(n).append("' && exit 0; ");
    if (!Libre.ENABLED) {
      sh.append("for f in /opt/google/chrome/chrome /opt/brave.com/brave/brave /opt/microsoft/msedge/msedge; do ")
          .append("[ -x \"$f\" ] && echo \"$f\" && exit 0; done; ");
    }
    sh.append("exit 1");
    try {
      Process p = new ProcessBuilder("flatpak-spawn", "--host", "/bin/sh", "-c", sh.toString())
          .redirectError(ProcessBuilder.Redirect.DISCARD).start();
      String out = new String(p.getInputStream().readNBytes(4096), StandardCharsets.UTF_8).strip();
      if (!p.waitFor(10, TimeUnit.SECONDS)) {
        p.destroyForcibly();
        return null;
      }
      if (p.exitValue() != 0 || out.isEmpty()) return null;
      String first = out.lines().findFirst().orElse("").strip();
      return first.startsWith("/") ? first : null;
    } catch (IOException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  /** {@code cmd} as run on the host inside Flatpak (with {@code env} passed along), unchanged elsewhere. */
  private static ProcessBuilder browserProcess(List<String> cmd, Map<String, String> env) {
    List<String> full = new ArrayList<>();
    if (inFlatpak()) {
      // --watch-bus: the host browser is closed if CosmiStream exits while a check is running.
      full.addAll(List.of("flatpak-spawn", "--host", "--watch-bus"));
      for (Map.Entry<String, String> e : env.entrySet()) full.add("--env=" + e.getKey() + "=" + e.getValue());
    }
    full.addAll(cmd);
    ProcessBuilder pb = new ProcessBuilder(full).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
    if (!inFlatpak()) pb.environment().putAll(env);
    return pb;
  }

  private static Clearance runBrowser(String url, String host) throws Exception {
    String browser = findBrowser();
    if (browser == null) {
      lastProblem = "Cloudflare check for " + host + " needs Chromium, Chrome, Brave or Edge installed";
      return null;
    }
    Path profile = profileDir != null ? profileDir
        : Path.of(System.getProperty("user.home"), ".config", "cosmistream", "cloudflare-browser");
    Files.createDirectories(profile);
    Path portFile = profile.resolve("DevToolsActivePort");
    Files.deleteIfExists(portFile);

    List<String> common = List.of(
        "--user-data-dir=" + profile,
        "--no-first-run",
        "--no-default-browser-check",
        "--disable-sync",
        "--disable-features=Translate",
        "--password-store=basic",
        "--window-size=520,720",
        // Start off screen: most checks pass on their own; the window is shown only if a click is needed.
        "--window-position=-2400,-2400",
        "--app=" + url);
    Path pipeDir = createPipes();
    Process proc;
    if (pipeDir != null) {
      // sh only wires the FIFOs to fds 3 (commands in) and 4 (replies out), then execs the browser.
      List<String> cmd = new ArrayList<>(List.of("/bin/sh", "-c",
          "exec \"$0\" \"$@\" 3<\"$COSMI_CDP_IN\" 4>\"$COSMI_CDP_OUT\"", browser, "--remote-debugging-pipe"));
      cmd.addAll(common);
      proc = browserProcess(cmd, Map.of("COSMI_CDP_IN", pipeDir.resolve("in").toString(),
          "COSMI_CDP_OUT", pipeDir.resolve("out").toString())).start();
    } else {
      List<String> cmd = new ArrayList<>(List.of(browser, "--remote-debugging-port=0", "--remote-debugging-address=127.0.0.1"));
      cmd.addAll(common);
      proc = browserProcess(cmd, Map.of()).start();
    }
    Cdp cdp = null;
    try {
      if (pipeDir != null) {
        cdp = Cdp.connectPipe(pipeDir.resolve("in"), pipeDir.resolve("out"));
        // Wait until the browser answers on the pipe.
        long deadline = System.currentTimeMillis() + 20_000;
        while (true) {
          if (!proc.isAlive()) throw new IOException(Path.of(browser).getFileName() + " exited (is it already running with this profile?)");
          try {
            cdp.call("Browser.getVersion", Map.of(), 1500);
            break;
          } catch (java.util.concurrent.TimeoutException ignored) {
            if (System.currentTimeMillis() > deadline) throw new IOException("browser did not start");
          }
        }
      } else {
        long deadline = System.currentTimeMillis() + 20_000;
        while (!Files.isRegularFile(portFile) || Files.size(portFile) == 0) {
          if (!proc.isAlive()) throw new IOException(Path.of(browser).getFileName() + " exited (is it already running with this profile?)");
          if (System.currentTimeMillis() > deadline) throw new IOException("browser did not start");
          Thread.sleep(150);
        }
        List<String> lines = Files.readAllLines(portFile, StandardCharsets.UTF_8);
        int port = Integer.parseInt(lines.get(0).trim());
        String wsPath = lines.size() > 1 ? lines.get(1).trim() : "/devtools/browser";
        cdp = Cdp.connect(URI.create("ws://127.0.0.1:" + port + wsPath));
      }

      long start = System.currentTimeMillis();
      boolean shown = false;
      while (System.currentTimeMillis() - start < TOTAL_WAIT_MS && proc.isAlive()) {
        Clearance c = readClearance(cdp, host);
        if (c != null) return c;
        if (!shown && System.currentTimeMillis() - start > AUTO_WAIT_MS) {
          shown = true;
          showWindow(cdp);
          notifier.accept(host + " needs a quick Cloudflare check: complete it in the browser window that opened.");
        }
        Thread.sleep(1000);
      }
      lastProblem = "Cloudflare check for " + host + (proc.isAlive() ? " timed out" : " was closed before it finished");
      return null;
    } finally {
      if (cdp != null) {
        try { cdp.call("Browser.close", Map.of(), 3000); } catch (Exception ignored) {}
        cdp.close();
      }
      if (!proc.waitFor(4, TimeUnit.SECONDS)) {
        proc.destroy();
        if (!proc.waitFor(2, TimeUnit.SECONDS)) {
          proc.descendants().forEach(ProcessHandle::destroyForcibly);
          proc.destroyForcibly();
        }
      }
      if (pipeDir != null) {
        try { Files.deleteIfExists(pipeDir.resolve("in")); } catch (IOException ignored) {}
        try { Files.deleteIfExists(pipeDir.resolve("out")); } catch (IOException ignored) {}
        try { Files.deleteIfExists(pipeDir); } catch (IOException ignored) {}
      }
    }
  }

  /** Creates an owner-only directory with two FIFOs ("in", "out") for --remote-debugging-pipe, or null. */
  private static Path createPipes() {
    Path dir = null;
    try {
      try {
        // Host-visible inside Flatpak, where the browser runs on the host and opens the FIFOs by path.
        dir = Files.createTempDirectory(Platform.hostVisibleTempBase(), "cosmi-cdp-",
            java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
            java.nio.file.attribute.PosixFilePermissions.fromString("rwx------")));
      } catch (UnsupportedOperationException e) {
        return null;
      }
      Process mk = new ProcessBuilder("mkfifo", "-m", "600", dir.resolve("in").toString(), dir.resolve("out").toString())
          .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
      if (mk.waitFor(5, TimeUnit.SECONDS) && mk.exitValue() == 0 && Files.exists(dir.resolve("in"))
          && Files.exists(dir.resolve("out")) && Files.exists(Path.of("/bin/sh"))) {
        return dir;
      }
    } catch (Exception ignored) {}
    if (dir != null) {
      try { Files.deleteIfExists(dir.resolve("in")); } catch (IOException ignored) {}
      try { Files.deleteIfExists(dir.resolve("out")); } catch (IOException ignored) {}
      try { Files.deleteIfExists(dir); } catch (IOException ignored) {}
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  private static Clearance readClearance(Cdp cdp, String host) throws Exception {
    Map<String, Object> res = cdp.call("Storage.getCookies", Map.of(), 5000);
    List<Object> cookies = Json.arr(res.get("cookies"));
    if (cookies == null) return null;
    Map<String, String> jar = new LinkedHashMap<>();
    long expires = 0;
    boolean cleared = false;
    for (Object o : cookies) {
      Map<String, Object> c = Json.obj(o);
      if (c == null) continue;
      String domain = String.valueOf(c.get("domain")).toLowerCase(Locale.ROOT).replaceFirst("^\\.", "");
      if (!(host.equals(domain) || host.endsWith("." + domain))) continue;
      String name = String.valueOf(c.get("name"));
      jar.put(name, String.valueOf(c.get("value")));
      if (name.equals("cf_clearance")) {
        cleared = true;
        Object e = c.get("expires");
        if (e instanceof Number n && n.doubleValue() > 0) expires = (long) (n.doubleValue() * 1000);
      }
    }
    if (!cleared) return null;
    Map<String, Object> ver = cdp.call("Browser.getVersion", Map.of(), 5000);
    String ua = String.valueOf(ver.get("userAgent"));
    long now = System.currentTimeMillis();
    long until = expires > now ? Math.min(expires, now + 6 * 3600_000L) : now + 30 * 60_000L;
    return new Clearance(ua, jar, until);
  }

  private static void showWindow(Cdp cdp) {
    try {
      Map<String, Object> targets = cdp.call("Target.getTargets", Map.of(), 5000);
      List<Object> infos = Json.arr(targets.get("targetInfos"));
      if (infos == null) return;
      for (Object o : infos) {
        Map<String, Object> t = Json.obj(o);
        if (t == null || !"page".equals(t.get("type"))) continue;
        Map<String, Object> w = cdp.call("Browser.getWindowForTarget", Map.of("targetId", t.get("targetId")), 5000);
        Object id = w.get("windowId");
        cdp.call("Browser.setWindowBounds", Map.of("windowId", id,
            "bounds", Map.of("left", 120, "top", 90, "width", 520, "height", 720)), 5000);
        return;
      }
    } catch (Exception ignored) {
      // Window managers may refuse; the window still exists.
    }
  }

  /** Minimal DevTools protocol client over the JDK WebSocket. */
  private static final class Cdp implements WebSocket.Listener {
    private final AtomicInteger ids = new AtomicInteger();
    private final Map<Integer, CompletableFuture<Map<String, Object>>> pending = new ConcurrentHashMap<>();
    private final StringBuilder partial = new StringBuilder();
    private WebSocket ws;
    // --remote-debugging-pipe transport: NUL-terminated JSON messages over two FIFOs.
    private java.nio.channels.FileChannel pipeIn;
    private java.nio.channels.FileChannel pipeOut;
    private Thread pipeReader;

    static Cdp connect(URI uri) throws Exception {
      Cdp c = new Cdp();
      c.ws = WS_HTTP.newWebSocketBuilder().buildAsync(uri, c).get(10, TimeUnit.SECONDS);
      return c;
    }

    /**
     * Opens both FIFOs read-write (on Linux that never blocks waiting for the other side) and starts a reader for
     * the browser's replies.
     */
    static Cdp connectPipe(Path in, Path out) throws IOException {
      Cdp c = new Cdp();
      c.pipeIn = java.nio.channels.FileChannel.open(in, java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE);
      c.pipeOut = java.nio.channels.FileChannel.open(out, java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE);
      c.pipeReader = new Thread(c::readPipe, "cosmistream-cdp-pipe");
      c.pipeReader.setDaemon(true);
      c.pipeReader.start();
      return c;
    }

    private void readPipe() {
      java.io.ByteArrayOutputStream msg = new java.io.ByteArrayOutputStream();
      java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(64 * 1024);
      try {
        while (pipeOut.read(buf) >= 0) {
          buf.flip();
          while (buf.hasRemaining()) {
            byte b = buf.get();
            if (b == 0) {
              handleMessage(msg.toString(StandardCharsets.UTF_8));
              msg.reset();
            } else {
              if (msg.size() >= MAX_CDP_MESSAGE_CHARS) throw new IOException("CDP message too large");
              msg.write(b);
            }
          }
          buf.clear();
        }
      } catch (IOException e) {
        pending.values().forEach(f -> f.completeExceptionally(e));
      }
    }

    private void send(String text) throws IOException {
      if (pipeIn != null) {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(b.length + 1);
        bb.put(b).put((byte) 0).flip();
        synchronized (this) {
          while (bb.hasRemaining()) pipeIn.write(bb);
        }
      } else {
        ws.sendText(text, true);
      }
    }

    private void handleMessage(String text) {
      try {
        Map<String, Object> m = Json.obj(Json.parse(text, MAX_CDP_MESSAGE_CHARS));
        Object id = m == null ? null : m.get("id");
        if (id instanceof Number n) {
          CompletableFuture<Map<String, Object>> f = pending.get(n.intValue());
          if (f != null) {
            Map<String, Object> err = Json.obj(m.get("error"));
            if (err != null) f.completeExceptionally(new IOException(String.valueOf(err.get("message"))));
            else {
              Map<String, Object> r = Json.obj(m.get("result"));
              f.complete(r == null ? Map.of() : r);
            }
          }
        }
      } catch (Json.ParseException ignored) {}
    }

    Map<String, Object> call(String method, Map<String, Object> params, long timeoutMs) throws Exception {
      int id = ids.incrementAndGet();
      CompletableFuture<Map<String, Object>> f = new CompletableFuture<>();
      pending.put(id, f);
      Map<String, Object> msg = new LinkedHashMap<>();
      msg.put("id", id);
      msg.put("method", method);
      msg.put("params", params);
      send(Json.write(msg));
      try {
        return f.get(timeoutMs, TimeUnit.MILLISECONDS);
      } finally {
        pending.remove(id);
      }
    }

    void close() {
      if (pipeIn != null) {
        try { pipeIn.close(); } catch (IOException ignored) {}
        try { pipeOut.close(); } catch (IOException ignored) {}
        if (pipeReader != null) pipeReader.interrupt();
      } else {
        try {
          ws.sendClose(WebSocket.NORMAL_CLOSURE, "").get(2, TimeUnit.SECONDS);
        } catch (Exception ignored) {
          try { ws.abort(); } catch (Exception ignored2) {}
        }
      }
      pending.values().forEach(f -> f.completeExceptionally(new IOException("closed")));
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
      if (partial.length() + data.length() > MAX_CDP_MESSAGE_CHARS) {
        partial.setLength(0);
        webSocket.abort();
        pending.values().forEach(f -> f.completeExceptionally(new IOException("CDP frame too large")));
        return null;
      }
      partial.append(data);
      if (last) {
        String text = partial.toString();
        partial.setLength(0);
        handleMessage(text);
      }
      webSocket.request(1);
      return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
      pending.values().forEach(f -> f.completeExceptionally(new IOException("CDP closed (" + statusCode + ")")));
      return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
      pending.values().forEach(f -> f.completeExceptionally(error));
    }
  }
}
