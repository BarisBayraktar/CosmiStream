package app.cosmistream;

import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Asynchronous poster/backdrop/portrait loader with a bounded in-memory LRU cache and local disk cache.
 * {@link #get} never blocks: it returns the image when cached, otherwise starts a download and returns null;
 * {@link #onLoaded} runs on the EDT once an image arrives so the UI can repaint.
 * Supports JPEG/PNG/GIF/BMP natively via ImageIO and WebP (e.g. Trakt headshots) via ffmpeg/dwebp/magick.
 */
final class Artwork {
  /** Decoded images kept in memory, by size: a poster takes about 0.5 MB, a 1280 px backdrop about 3 MB. */
  private static final long MAX_CACHED_BYTES = 256L * 1024 * 1024;
  private static final int MAX_BYTES = 6 * 1024 * 1024;
  private static final int MAX_WIDTH = 1280;
  private static final long DISK_TTL_MS = 14L * 24 * 3600 * 1000; // 14 days

  /** Called on the EDT after any image finishes loading (typically a frame repaint). */
  static volatile Runnable onLoaded;

  private static final Map<String, BufferedImage> CACHE = new LinkedHashMap<>(96, 0.75f, true); // guarded by itself
  private static long cachedBytes; // guarded by CACHE

  private static long bytes(BufferedImage img) {
    java.awt.image.DataBuffer d = img.getRaster().getDataBuffer();
    return (long) d.getSize() * java.awt.image.DataBuffer.getDataTypeSize(d.getDataType()) / 8;
  }

  private static void cache(String url, BufferedImage img) {
    synchronized (CACHE) {
      BufferedImage old = CACHE.put(url, img);
      cachedBytes += bytes(img) - (old == null ? 0 : bytes(old));
      java.util.Iterator<BufferedImage> it = CACHE.values().iterator(); // least recently used first
      while (cachedBytes > MAX_CACHED_BYTES && CACHE.size() > 1) {
        cachedBytes -= bytes(it.next());
        it.remove();
      }
    }
  }

  private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
  private static final Set<String> FAILED = ConcurrentHashMap.newKeySet();
  private static final ExecutorService POOL = Executors.newFixedThreadPool(4, r -> {
    Thread t = new Thread(r, "cosmistream-artwork");
    t.setDaemon(true);
    return t;
  });

  private static volatile Path diskCacheDir;
  private static volatile String webpDecoder; // "dwebp", "ffmpeg", "magick", or "" (none)

  private Artwork() {}

  /**
   * An extra origin (e.g. a LAN Jellyfin server, "http://192.168.1.10:8096/") whose plain-http images may be
   * loaded; everything else must be https. Ends with "/" so "http://host:8096evil" doesn't match.
   */
  static volatile String trustedHttpOrigin;

  /** True when {@code url} couldn't be loaded (it isn't tried again this run). */
  static boolean failed(String url) { return url != null && FAILED.contains(url); }

  static BufferedImage get(String url) {
    if (url == null) return null;
    String origin = trustedHttpOrigin;
    if (!url.startsWith("https://") && !(origin != null && url.startsWith(origin))) return null;
    BufferedImage img;
    synchronized (CACHE) { img = CACHE.get(url); }
    if (img != null || FAILED.contains(url) || !IN_FLIGHT.add(url)) return img;
    POOL.execute(() -> {
      try {
        String diskKey = diskKey(url);
        BufferedImage loaded = readDiskCache(diskKey);
        if (loaded == null) {
          loaded = fetchAndDecode(url);
          if (loaded != null) {
            loaded = downscale(loaded);
            writeDiskCache(diskKey, loaded);
          }
        }
        if (loaded == null) {
          FAILED.add(url);
          return;
        }
        cache(url, loaded);
        Runnable r = onLoaded;
        if (r != null) SwingUtilities.invokeLater(r);
      } catch (IOException | RuntimeException ex) {
        FAILED.add(url);
      } finally {
        IN_FLIGHT.remove(url);
      }
    });
    return null;
  }

  // ---- IMDb posters ------------------------------------------------------------------------------------------
  // metahub (Cinemeta's artwork) files some posters under the wrong IMDb id (Frozen Planet, tt2092588, shows a
  // Korean variety show). IMDb's own poster, from its public suggestion feed, comes first; metahub is the fallback.

  private static final java.util.regex.Pattern METAHUB_POSTER =
      java.util.regex.Pattern.compile("^https://images\\.metahub\\.space/poster/(small|medium|large)/(tt\\d+)/img(?:\\.jpg)?$");
  private static final Map<String, String> IMDB_POSTERS = new java.util.concurrent.ConcurrentHashMap<>();
  private static volatile java.util.Properties imdbPosterFile;

  /** Posters looked up through IMDb are cached under a new key (older metahub copies on disk are not reused). */
  private static String diskKey(String url) {
    return METAHUB_POSTER.matcher(url).matches() ? url + "#imdb-v1" : url;
  }

  private static synchronized java.util.Properties imdbPosterFile() {
    if (imdbPosterFile != null) return imdbPosterFile;
    java.util.Properties p = new java.util.Properties();
    Path f = cacheDir().resolve("imdb-posters.properties");
    try (java.io.InputStream in = Files.newInputStream(f)) {
      p.load(in);
    } catch (IOException ignored) {
    }
    imdbPosterFile = p;
    return p;
  }

  private static synchronized void rememberImdbPoster(String id, String url) {
    java.util.Properties p = imdbPosterFile();
    p.setProperty(id, url);
    try (java.io.OutputStream out = Files.newOutputStream(cacheDir().resolve("imdb-posters.properties"))) {
      p.store(out, "IMDb poster URLs by title id (\"-\" = IMDb has none)");
    } catch (IOException ignored) {
    }
  }

  /** IMDb's poster for a title id, sized for cards; null when it has none or the lookup fails. */
  static String imdbPoster(String id, String size) {
    String known = IMDB_POSTERS.get(id);
    if (known == null) known = imdbPosterFile().getProperty(id);
    if (known == null) {
      try {
        String body = StremioAddons.fetchText("https://v3.sg.media-imdb.com/suggestion/x/" + id + ".json");
        Object root = Json.parse(body);
        String found = "-";
        if (root instanceof Map<?, ?> m && m.get("d") instanceof List<?> d) {
          for (Object o : d) {
            if (o instanceof Map<?, ?> e && id.equals(e.get("id")) && e.get("i") instanceof Map<?, ?> i
                && i.get("imageUrl") instanceof String u && u.startsWith("https://")) {
              found = u;
              break;
            }
          }
        }
        known = found;
        rememberImdbPoster(id, found);
      } catch (IOException | RuntimeException | Json.ParseException e) {
        return null; // not remembered: tried again next run
      }
      IMDB_POSTERS.put(id, known);
    }
    if ("-".equals(known)) return null;
    // Amazon image URLs take a resize directive before the extension: ..._V1_.jpg → ..._V1_QL75_UY<h>_.jpg
    int h = "small".equals(size) ? 300 : "large".equals(size) ? 900 : 450;
    return known.replaceFirst("\\._V1_.*\\.jpg$", "._V1_QL75_UY" + h + "_.jpg");
  }

  private static BufferedImage fetchAndDecode(String url) throws IOException {
    java.util.regex.Matcher mh = METAHUB_POSTER.matcher(url);
    if (mh.matches()) {
      String imdb = imdbPoster(mh.group(2), mh.group(1));
      if (imdb != null) {
        byte[] b = StremioAddons.fetchBytes(imdb, "image/jpeg,image/*;q=0.5", MAX_BYTES);
        BufferedImage img = b != null && b.length >= 4 ? ImageIO.read(new ByteArrayInputStream(b)) : null;
        if (img != null) return img;
      }
    }
    // Fandom's image server (wiki logos) refuses clients that aren't browsers.
    byte[] raw = url.startsWith("https://static.wikia.nocookie.net/") ? fetchAsBrowser(url)
        : StremioAddons.fetchBytes(url, "image/jpeg,image/png,image/webp;q=0.9,image/*;q=0.5", MAX_BYTES);
    BufferedImage img = raw != null && raw.length >= 4 ? ImageIO.read(new ByteArrayInputStream(raw)) : null;
    // metahub serves WebP posters when no ".jpg" suffix is appended; prefer its native JPEG to avoid spawning a decoder.
    if (img == null && url.contains("metahub.space/") && url.endsWith("/img")) {
      byte[] jpg = StremioAddons.fetchBytes(url + ".jpg", "image/jpeg,image/png;q=0.9,image/*;q=0.5", MAX_BYTES);
      if (jpg != null && jpg.length >= 4) img = ImageIO.read(new ByteArrayInputStream(jpg));
    }
    if (img == null && raw != null && isWebp(raw)) {
      img = decodeWebp(raw);
    }
    return img;
  }

  private static final java.net.http.HttpClient BROWSER_HTTP = java.net.http.HttpClient.newBuilder()
      .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).connectTimeout(java.time.Duration.ofSeconds(10)).build();

  /** {@code url} fetched with a browser User-Agent (Fandom's image server answers nothing else); null on failure. */
  private static byte[] fetchAsBrowser(String url) {
    try {
      java.net.http.HttpResponse<byte[]> r = BROWSER_HTTP.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
          .timeout(java.time.Duration.ofSeconds(20)).header("User-Agent", FreeSites.UA)
          .header("Accept", "image/png,image/webp;q=0.9,image/*;q=0.5").GET().build(),
          java.net.http.HttpResponse.BodyHandlers.ofByteArray());
      return r.statusCode() == 200 && r.body().length <= MAX_BYTES ? r.body() : null;
    } catch (java.io.IOException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }

  private static boolean isWebp(byte[] b) {
    return b.length >= 12
        && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
        && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
  }

  private static String findWebpDecoder() {
    String dec = webpDecoder;
    if (dec != null) return dec;
    for (String cmd : new String[]{"ffmpeg", "dwebp", "magick"}) {
      if (commandExists(cmd)) {
        webpDecoder = cmd;
        return cmd;
      }
    }
    webpDecoder = "";
    return "";
  }

  private static boolean commandExists(String cmd) {
    try {
      Process p = new ProcessBuilder(Platform.exe(cmd), "-version")
          .redirectOutput(ProcessBuilder.Redirect.DISCARD)
          .redirectError(ProcessBuilder.Redirect.DISCARD)
          .start();
      boolean done = p.waitFor(3, TimeUnit.SECONDS);
      if (!done) p.destroyForcibly();
      return done && p.exitValue() == 0;
    } catch (Exception ex) {
      return false;
    }
  }

  private static BufferedImage decodeWebp(byte[] webp) {
    String dec = findWebpDecoder();
    if (dec.isEmpty()) return null;
    String[] argv = switch (dec) {
      case "dwebp" -> new String[]{"dwebp", "-o", "-", "--", "-"};
      case "magick" -> new String[]{"magick", "webp:-", "png:-"};
      default -> new String[]{"ffmpeg", "-v", "error", "-f", "webp_pipe", "-i", "pipe:0", "-frames:v", "1", "-f", "image2pipe", "-vcodec", "png", "pipe:1"};
    };
    Process proc = null;
    try {
      argv[0] = Platform.exe(argv[0]);
      proc = new ProcessBuilder(argv).start();
      final Process p = proc;
      // Write WebP bytes on a short daemon thread so stdout draining cannot deadlock on large buffers.
      Thread writer = new Thread(() -> {
        try (OutputStream out = p.getOutputStream()) {
          out.write(webp);
          out.flush();
        } catch (IOException ignored) {
        }
      }, "cosmistream-webp-in");
      writer.setDaemon(true);
      writer.start();
      // Drain stderr in background so process never blocks on stderr.
      Thread errDrainer = new Thread(() -> {
        try (InputStream err = p.getErrorStream()) {
          err.readAllBytes();
        } catch (IOException ignored) {
        }
      }, "cosmistream-webp-err");
      errDrainer.setDaemon(true);
      errDrainer.start();
      ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
      try (InputStream in = p.getInputStream()) {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
          pngOut.write(buf, 0, n);
          if (pngOut.size() > MAX_BYTES * 2) break;
        }
      }
      boolean finished = p.waitFor(5, TimeUnit.SECONDS);
      if (!finished) {
        p.destroyForcibly();
        return null;
      }
      byte[] png = pngOut.toByteArray();
      if (png.length < 8) return null;
      return ImageIO.read(new ByteArrayInputStream(png));
    } catch (Exception ex) {
      if (proc != null) proc.destroyForcibly();
      return null;
    }
  }

  private static Path cacheDir() {
    Path d = diskCacheDir;
    if (d != null) return d;
    Path base = Platform.cacheBase();
    d = base.resolve("cosmistream").resolve("art");
    try {
      Files.createDirectories(d);
    } catch (IOException ignored) {
    }
    diskCacheDir = d;
    return d;
  }

  private static Path cachePathFor(String url) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
      StringBuilder sb = new StringBuilder(32);
      for (int i = 0; i < 16; i++) sb.append(String.format("%02x", digest[i]));
      return cacheDir().resolve(sb + ".png");
    } catch (Exception ex) {
      return null;
    }
  }

  private static BufferedImage readDiskCache(String url) {
    Path p = cachePathFor(url);
    if (p == null || !Files.isRegularFile(p)) return null;
    try {
      long age = System.currentTimeMillis() - Files.getLastModifiedTime(p).toMillis();
      if (age > DISK_TTL_MS) return null;
      return ImageIO.read(p.toFile());
    } catch (IOException ignored) {
      return null;
    }
  }

  private static void writeDiskCache(String url, BufferedImage img) {
    Path p = cachePathFor(url);
    if (p == null || img == null) return;
    try {
      Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
      if (ImageIO.write(img, "png", tmp.toFile())) {
        Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } else {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ignored) {
    }
  }

  private static BufferedImage downscale(BufferedImage src) {
    if (src.getWidth() <= MAX_WIDTH) return src;
    int h = (int) Math.round(src.getHeight() * (MAX_WIDTH / (double) src.getWidth()));
    int type = src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
    BufferedImage out = new BufferedImage(MAX_WIDTH, h, type);
    Graphics2D g = out.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(src, 0, 0, MAX_WIDTH, h, null);
    g.dispose();
    return out;
  }
}
