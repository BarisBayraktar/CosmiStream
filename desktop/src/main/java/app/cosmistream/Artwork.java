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
  private static final long MAX_CACHED_BYTES = 128L * 1024 * 1024;
  /** What stays while a video plays. */
  private static final long PLAYING_BYTES = 16L * 1024 * 1024;
  private static final int MAX_BYTES = 6 * 1024 * 1024;
  private static final int MAX_WIDTH = 1280;
  private static final int MAX_HEIGHT = 1280;
  private static final long DISK_TTL_MS = 14L * 24 * 3600 * 1000; // 14 days

  /** Called on the EDT after any image finishes loading (typically a frame repaint). */
  static volatile Runnable onLoaded;

  private static final Map<String, BufferedImage> CACHE = new LinkedHashMap<>(96, 0.75f, true); // guarded by itself
  private static long cachedBytes; // guarded by CACHE

  private static long bytes(BufferedImage img) {
    java.awt.image.DataBuffer d = img.getRaster().getDataBuffer();
    return (long) d.getSize() * java.awt.image.DataBuffer.getDataTypeSize(d.getDataType()) / 8;
  }

  static void cache(String url, BufferedImage img) {
    synchronized (CACHE) {
      BufferedImage old = CACHE.put(url, img);
      cachedBytes += bytes(img) - (old == null ? 0 : bytes(old));
      dropDownTo(MAX_CACHED_BYTES);
    }
  }

  /** Least recently used first, but never the last one. Call with CACHE locked. */
  private static void dropDownTo(long max) {
    java.util.Iterator<BufferedImage> it = CACHE.values().iterator();
    while (cachedBytes > max && CACHE.size() > 1) {
      cachedBytes -= bytes(it.next());
      it.remove();
    }
  }

  /** A video fills the window: most pictures aren't needed until it closes, and are read back from the disk then. */
  static void playerOpened() {
    synchronized (CACHE) { dropDownTo(PLAYING_BYTES); }
  }

  /** What the cache holds now, in bytes. */
  static long cachedBytes() {
    synchronized (CACHE) { return cachedBytes; }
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

  static BufferedImage get(String url) { return get(url, 0); }

  /**
   * As {@link #get(String)}, shrunk to fit {@code maxDim} pixels (0: not shrunk) and cached apart: logo tiles would
   * otherwise keep megabytes of pixels to draw a few dozen.
   */
  static BufferedImage get(String url, int maxDim) {
    if (url == null) return null;
    String origin = trustedHttpOrigin;
    if (!url.startsWith("https://") && !(origin != null && url.startsWith(origin))) return null;
    String key = maxDim > 0 ? url + "#max" + maxDim : url;
    BufferedImage img;
    synchronized (CACHE) { img = CACHE.get(key); }
    if (img != null || FAILED.contains(url) || !IN_FLIGHT.add(key)) return img;
    POOL.execute(() -> {
      try {
        String diskKey = diskKey(url);
        BufferedImage loaded = readDiskCache(diskKey);
        if (loaded == null) {
          Fetched fetched = fetchAndDecode(url);
          if (fetched != null) {
            loaded = downscale(fetched.image(), MAX_WIDTH, MAX_HEIGHT);
            writeDiskCache(diskKey, loaded, loaded == fetched.image() ? fetched.original() : null);
          }
        } else {
          loaded = downscale(loaded, MAX_WIDTH, MAX_HEIGHT);
        }
        if (loaded == null) {
          FAILED.add(url);
          return;
        }
        if (maxDim > 0) loaded = shrink(loaded, maxDim);
        cache(key, loaded);
        Runnable r = onLoaded;
        if (r != null) SwingUtilities.invokeLater(r);
      } catch (IOException | RuntimeException ex) {
        FAILED.add(url);
      } finally {
        IN_FLIGHT.remove(key);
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

  /** A downloaded picture and, when the disk cache can keep them as they are, the bytes it came in. */
  private record Fetched(BufferedImage image, byte[] original) {}

  private static Fetched fetched(BufferedImage img, byte[] b) {
    if (img == null) return null;
    boolean jpeg = b.length > 3 && b[0] == (byte) 0xFF && b[1] == (byte) 0xD8 && b[2] == (byte) 0xFF;
    boolean png = b.length > 3 && b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    return new Fetched(img, jpeg || png ? b : null);
  }

  private static Fetched fetchAndDecode(String url) throws IOException {
    java.util.regex.Matcher mh = METAHUB_POSTER.matcher(url);
    if (mh.matches()) {
      String imdb = imdbPoster(mh.group(2), mh.group(1));
      if (imdb != null) {
        byte[] b = StremioAddons.fetchBytes(imdb, "image/jpeg,image/*;q=0.5", MAX_BYTES);
        BufferedImage img = b != null && b.length >= 4 ? ImageIO.read(new ByteArrayInputStream(b)) : null;
        if (img != null) return fetched(img, b);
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
      if (img != null) return fetched(img, jpg);
    }
    if (img == null && raw != null && isWebp(raw)) {
      img = decodeWebp(raw);
    }
    if (img == null && raw != null) {
      img = decodeIco(raw);
      if (img != null) return new Fetched(img, null); // kept on disk as PNG: ImageIO doesn't read .ico
    }
    return fetched(img, raw);
  }

  /** The largest picture of a Windows .ico (sites' icons): PNG, or 32 or 8 bits a pixel; null for anything else. */
  static BufferedImage decodeIco(byte[] b) {
    try {
      java.nio.ByteBuffer in = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN);
      if (b.length < 22 || in.getInt(0) != 0x00010000) return null;
      BufferedImage best = null;
      for (int i = 0, n = Math.min(in.getShort(4), 32); i < n; i++) {
        int size = in.getInt(6 + i * 16 + 8);
        int at = in.getInt(6 + i * 16 + 12);
        if (at < 0 || size < 40 || (long) at + size > b.length) continue;
        BufferedImage img;
        if (in.getInt(at) == 0x474E5089) {
          img = ImageIO.read(new ByteArrayInputStream(b, at, size));
        } else {
          int w = in.getInt(at + 4);
          int h = in.getInt(at + 8) / 2; // the picture, then its mask
          int bits = in.getShort(at + 14);
          if (w < 1 || h < 1 || w > 256 || h > 256 || in.getInt(at + 16) != 0 || (bits != 32 && bits != 8)) continue;
          int palette = at + in.getInt(at);
          int colors = bits == 8 ? (in.getInt(at + 32) == 0 ? 256 : in.getInt(at + 32)) : 0;
          int pixels = palette + colors * 4;
          int stride = bits == 32 ? w * 4 : (w + 3) / 4 * 4;
          int mask = pixels + stride * h;
          int maskStride = (w + 31) / 32 * 4;
          img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
          for (int y = 0; y < h; y++) {
            int row = h - 1 - y; // bottom row first
            for (int x = 0; x < w; x++) {
              int argb;
              if (bits == 32) {
                argb = in.getInt(pixels + row * stride + x * 4);
              } else {
                boolean clear = (b[mask + row * maskStride + x / 8] >> (7 - x % 8) & 1) == 1;
                argb = clear ? 0 : 0xFF000000 | in.getInt(palette + (b[pixels + row * stride + x] & 0xFF) * 4);
              }
              img.setRGB(x, y, argb);
            }
          }
        }
        if (img != null && (best == null || img.getWidth() > best.getWidth())) best = img;
      }
      return best;
    } catch (IOException | RuntimeException e) {
      return null;
    }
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
    Path dir = d;
    Thread prune = new Thread(() -> prune(dir), "cosmistream-artwork-prune");
    prune.setDaemon(true);
    prune.start();
    return d;
  }

  /** Expired files are never read again: drop them, once a run. Only the names this cache writes. */
  private static void prune(Path dir) {
    long cutoff = System.currentTimeMillis() - DISK_TTL_MS;
    try (java.nio.file.DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
      for (Path f : files) {
        if (!String.valueOf(f.getFileName()).matches("[0-9a-f]{32}\\.png.*")) continue;
        try {
          if (Files.getLastModifiedTime(f).toMillis() < cutoff) Files.deleteIfExists(f);
        } catch (IOException ignored) {
        }
      }
    } catch (IOException | java.nio.file.DirectoryIteratorException ignored) {
    }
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

  private static void writeDiskCache(String url, BufferedImage img, byte[] original) {
    Path p = cachePathFor(url);
    if (p == null || img == null) return;
    try {
      // Its own temporary file: a tile and a full-size request for one URL may write at the same time.
      Path tmp = Files.createTempFile(p.getParent(), p.getFileName().toString(), ".tmp");
      try {
        boolean written = true;
        if (original != null) Files.write(tmp, original);
        else written = ImageIO.write(img, "png", tmp.toFile());
        if (written) Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      } finally {
        Files.deleteIfExists(tmp);
      }
    } catch (IOException ignored) {
    }
  }

  private static BufferedImage downscale(BufferedImage src, int maxW, int maxH) {
    double k = Math.min(maxW / (double) src.getWidth(), maxH / (double) src.getHeight());
    if (k >= 1) return src;
    return resize(src, Math.max(1, (int) Math.round(src.getWidth() * k)), Math.max(1, (int) Math.round(src.getHeight() * k)));
  }

  /** {@link #downscale} to a tile: halving first, as one bilinear step over a large ratio skips most pixels. */
  private static BufferedImage shrink(BufferedImage src, int maxDim) {
    while (Math.max(src.getWidth(), src.getHeight()) >= 2 * maxDim && Math.min(src.getWidth(), src.getHeight()) >= 2) {
      src = resize(src, src.getWidth() / 2, src.getHeight() / 2);
    }
    return downscale(src, maxDim, maxDim);
  }

  private static BufferedImage resize(BufferedImage src, int w, int h) {
    int type = src.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB;
    BufferedImage out = new BufferedImage(w, h, type);
    Graphics2D g = out.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(src, 0, 0, w, h, null);
    g.dispose();
    return out;
  }
}
