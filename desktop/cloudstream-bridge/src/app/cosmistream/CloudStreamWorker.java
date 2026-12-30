package app.cosmistream;

import app.cosmistream.csbridge.CloudStreamBridge;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Out-of-process host for {@link CloudStreamBridge}: started by the app ({@code SandboxedCloudStreamEngine})
 * inside the plugin sandbox, it serves {@code CloudStreamEngine.findLinks} as JSON lines on stdin/stdout.
 * stdout is reserved for the protocol ({@code System.out} is redirected to stderr, which the app only logs).
 *
 * <p>Requests (app → worker): {@code {"id":n,"op":"ping"}}, {@code {"id":n,"op":"findLinks",...}},
 * {@code {"id":n,"op":"selftest","url":...,"paths":[...]}}, {@code {"op":"convert",...}} (the only request of a
 * converter process, which exits with the result), and answers to Cloudflare requests
 * {@code {"op":"cf","cf":k,"clearance":{...}|null}}.
 * Replies (worker → app): {@code {"id":n,"log":"..."}}, {@code {"id":n,"ok":true,...}},
 * {@code {"id":n,"error":"..."}}, and Cloudflare requests {@code {"cf":k,"url":"..."}} (the app owns the
 * browser, which must not run inside the sandbox).
 */
public final class CloudStreamWorker {
  private static final int MAX_REQUEST_CHARS = 1024 * 1024;

  private static OutputStream proto;
  private static final AtomicInteger CF_IDS = new AtomicInteger();
  private static final Map<Integer, CompletableFuture<CloudflareSolver.Clearance>> CF_PENDING = new ConcurrentHashMap<>();
  private static volatile CloudStreamBridge bridge;

  private CloudStreamWorker() {}

  public static void main(String[] args) throws Exception {
    proto = new FileOutputStream(FileDescriptor.out);
    // Plugins print freely; keep their output away from the protocol stream.
    System.setOut(System.err);
    CloudflareSolver.useRemote(CloudStreamWorker::askParentToSolve);
    ExecutorService pool = Executors.newCachedThreadPool(r -> {
      Thread t = new Thread(r, "cs-worker-call");
      t.setDaemon(true);
      return t;
    });
    InputStream in = new BufferedInputStream(new java.io.FileInputStream(FileDescriptor.in));
    String line;
    while ((line = readLine(in)) != null) {
      if (line.isBlank()) continue;
      Map<String, Object> msg;
      try {
        msg = Json.obj(Json.parse(line, MAX_REQUEST_CHARS));
      } catch (Json.ParseException e) {
        System.err.println("cs-worker: bad request: " + e.getMessage());
        continue;
      }
      if (msg == null) continue;
      String op = Json.str(msg, "op");
      if ("cf".equals(op)) {
        Long k = Json.num(msg, "cf");
        CompletableFuture<CloudflareSolver.Clearance> f = k == null ? null : CF_PENDING.remove(k.intValue());
        if (f != null) f.complete(parseClearance(Json.obj(msg.get("clearance"))));
        continue;
      }
      if ("convert".equals(op)) convertAndExit(msg);
      Long id = Json.num(msg, "id");
      if (id == null) continue;
      Map<String, Object> req = msg;
      pool.submit(() -> handle(id, op, req));
    }
    // The app closed our stdin (it quit or restarts us): exit now.
    System.exit(0);
  }

  private static void handle(long id, String op, Map<String, Object> req) {
    try {
      switch (op == null ? "" : op) {
        case "ping" -> {
          Map<String, Object> r = reply(id);
          r.put("ok", true);
          r.put("java", System.getProperty("java.version"));
          r.put("sniBypass", SniBypass.enabled());
          send(r);
        }
        case "findLinks" -> findLinks(id, req);
        case "selftest" -> selftest(id, req);
        default -> fail(id, "unknown op " + op);
      }
    } catch (Throwable t) {
      String m = t.getMessage();
      fail(id, m == null || m.isBlank() ? t.getClass().getSimpleName() : m);
    }
  }

  private static CloudStreamBridge bridge() {
    CloudStreamBridge b = bridge;
    if (b != null) return b;
    synchronized (CloudStreamWorker.class) {
      if (bridge == null) bridge = new CloudStreamBridge();
      return bridge;
    }
  }

  private static void convertAndExit(Map<String, Object> req) {
    try {
      CloudStreamBridge.convert(verifiedPlugin(req), Path.of(require(req, "cache")), System.err::println);
      System.exit(0);
    } catch (Throwable t) {
      String m = t.getMessage();
      System.err.println("cs-convert: " + (m == null || m.isBlank() ? t.getClass().getSimpleName() : m));
      System.exit(1);
    }
  }

  private static Path verifiedPlugin(Map<String, Object> req) throws Exception {
    Path cs3 = Path.of(require(req, "cs3"));
    String expected = Json.str(req, "sha256");
    if (expected != null && !expected.isBlank()) {
      // The app verified the file against its install-time hash; make sure we load exactly those bytes.
      String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(cs3)));
      if (!actual.equalsIgnoreCase(expected)) throw new IOException("plugin file changed after verification");
    }
    return cs3;
  }

  private static void findLinks(long id, Map<String, Object> req) throws Exception {
    Path cs3 = verifiedPlugin(req);
    List<String> titles = new ArrayList<>();
    List<Object> t = Json.arr(req.get("titles"));
    if (t != null) for (Object o : t) if (o instanceof String s) titles.add(s);
    Long season = Json.num(req, "season");
    Long episode = Json.num(req, "episode");
    Long timeout = Json.num(req, "timeoutMs");
    List<CloudStreamEngine.Link> links = bridge().findLinks(cs3, require(req, "name"), Path.of(require(req, "cache")),
        titles, Json.str(req, "year"), Boolean.TRUE.equals(req.get("series")),
        season == null ? null : season.intValue(), episode == null ? null : episode.intValue(),
        timeout == null ? 75_000 : timeout, m -> {
          Map<String, Object> r = reply(id);
          r.put("log", m == null ? "" : m.length() > 600 ? m.substring(0, 600) : m);
          send(r);
        });
    List<Object> out = new ArrayList<>();
    for (CloudStreamEngine.Link l : links) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("name", l.name());
      m.put("source", l.source());
      m.put("url", l.url());
      m.put("referer", l.referer());
      m.put("headers", l.headers() == null ? Map.of() : new LinkedHashMap<>(l.headers()));
      m.put("quality", l.quality());
      m.put("type", l.type());
      List<Object> subs = new ArrayList<>();
      if (l.subtitles() != null) {
        for (CloudStreamEngine.Subtitle s : l.subtitles()) {
          Map<String, Object> sm = new LinkedHashMap<>();
          sm.put("lang", s.lang());
          sm.put("url", s.url());
          sm.put("headers", s.headers() == null ? Map.of() : new LinkedHashMap<>(s.headers()));
          subs.add(sm);
        }
      }
      m.put("subtitles", subs);
      m.put("matchedTitle", l.matchedTitle());
      out.add(m);
    }
    Map<String, Object> r = reply(id);
    r.put("ok", true);
    r.put("links", out);
    send(r);
  }

  /**
   * Diagnostics for the sandbox itself: starts the plugin runtime, fetches {@code url} through CloudStream's
   * own HTTP stack, and reports whether each of {@code paths} can be read (they must not be, in the sandbox).
   */
  private static void selftest(long id, Map<String, Object> req) {
    Map<String, Object> r = reply(id);
    r.put("ok", true);
    r.put("userHome", System.getProperty("user.home"));
    try {
      bridge();
      r.put("runtime", "loaded " + Class.forName("com.lagradost.cloudstream3.MainAPI").getName());
    } catch (Throwable t) {
      r.put("runtime", "FAILED " + t);
    }
    String url = Json.str(req, "url");
    if (url != null) {
      try {
        okhttp3.OkHttpClient c = com.lagradost.cloudstream3.MainActivityKt.getApp().getBaseClient();
        try (okhttp3.Response resp = c.newCall(new okhttp3.Request.Builder().url(url).build()).execute()) {
          r.put("http", "HTTP " + resp.code() + " (" + (resp.body() == null ? 0 : resp.body().bytes().length) + " bytes)");
        }
      } catch (Throwable t) {
        r.put("http", "FAILED " + t);
      }
    }
    try (var socket = java.nio.channels.SocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
      r.put("unix", "OPEN");
    } catch (Exception e) {
      r.put("unix", "denied: " + e.getMessage());
    }
    Map<String, Object> reads = new LinkedHashMap<>();
    List<Object> paths = Json.arr(req.get("paths"));
    if (paths != null) {
      for (Object o : paths) {
        if (!(o instanceof String p)) continue;
        Path path = Path.of(p);
        String res;
        try {
          if (Files.isDirectory(path)) {
            try (var l = Files.list(path)) {
              res = "READABLE directory (" + l.count() + " entries)";
            }
          } else {
            res = "READABLE file (" + Files.readAllBytes(path).length + " bytes)";
          }
        } catch (Throwable t) {
          res = "denied: " + t.getClass().getSimpleName();
        }
        reads.put(p, res);
      }
    }
    r.put("reads", reads);
    send(r);
  }

  private static CloudflareSolver.Clearance askParentToSolve(String url) {
    int k = CF_IDS.incrementAndGet();
    CompletableFuture<CloudflareSolver.Clearance> f = new CompletableFuture<>();
    CF_PENDING.put(k, f);
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("cf", k);
    m.put("url", url);
    send(m);
    try {
      return f.get(150, TimeUnit.SECONDS);
    } catch (Exception e) {
      return null;
    } finally {
      CF_PENDING.remove(k);
    }
  }

  private static CloudflareSolver.Clearance parseClearance(Map<String, Object> c) {
    if (c == null) return null;
    String ua = Json.str(c, "ua");
    Map<String, Object> ck = Json.obj(c.get("cookies"));
    Long exp = Json.num(c, "expires");
    if (ua == null || ck == null || exp == null) return null;
    Map<String, String> cookies = new LinkedHashMap<>();
    ck.forEach((k, v) -> { if (v instanceof String s) cookies.put(k, s); });
    return new CloudflareSolver.Clearance(ua, cookies, exp);
  }

  // ---------- Protocol helpers ----------

  private static Map<String, Object> reply(long id) {
    Map<String, Object> r = new LinkedHashMap<>();
    r.put("id", id);
    return r;
  }

  private static void fail(long id, String message) {
    Map<String, Object> r = reply(id);
    r.put("error", message);
    send(r);
  }

  private static String require(Map<String, Object> m, String k) throws IOException {
    String v = Json.str(m, k);
    if (v == null || v.isBlank()) throw new IOException("missing " + k);
    return v;
  }

  private static void send(Map<String, Object> m) {
    byte[] b = (Json.write(m) + "\n").getBytes(StandardCharsets.UTF_8);
    synchronized (CloudStreamWorker.class) {
      try {
        proto.write(b);
        proto.flush();
      } catch (IOException e) {
        System.exit(0); // the app is gone
      }
    }
  }

  private static String readLine(InputStream in) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    int c;
    while ((c = in.read()) >= 0) {
      if (c == '\n') return buf.toString(StandardCharsets.UTF_8);
      if (buf.size() < MAX_REQUEST_CHARS) buf.write(c);
    }
    return buf.size() > 0 ? buf.toString(StandardCharsets.UTF_8) : null;
  }
}
