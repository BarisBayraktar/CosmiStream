package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * Offline metadata: Cinemeta's answers (title details with episodes and cast, the top catalogs) kept on disk in
 * the cache folder ($XDG_CACHE_HOME/cosmistream/metadata). Every successful answer is stored; when the network
 * fails, the stored one is used, so titles opened before keep their page and Home keeps its rows offline. At most
 * 3000 answers / 40 MB, oldest out first. Same as the Android app's MetaDiskCache.
 */
final class MetaDiskCache {
  private static final int MAX_FILES = 3000;
  private static final long MAX_BYTES = 40L * 1024 * 1024;
  private static final Path DIR = Platform.cacheBase().resolve("cosmistream").resolve("metadata");
  private static int writes;

  private MetaDiskCache() {}

  /** {@code url}'s answer from the network (also stored), else the stored one; the network error when neither. */
  static String fetch(String url, Fetcher network) throws IOException {
    // Searches aren't kept: nothing needs them offline.
    if (url.contains("/search=")) return network.fetch(url);
    try {
      String body = network.fetch(url);
      put(url, body);
      return body;
    } catch (IOException e) {
      String kept = get(url);
      if (kept != null) return kept;
      throw e;
    }
  }

  interface Fetcher {
    String fetch(String url) throws IOException;
  }

  private static Path fileFor(String url) {
    try {
      byte[] h = MessageDigest.getInstance("SHA-256").digest(url.getBytes(StandardCharsets.UTF_8));
      return DIR.resolve(HexFormat.of().formatHex(h).substring(0, 40) + ".json");
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static synchronized void put(String url, String body) {
    try {
      Files.createDirectories(DIR);
      Path f = fileFor(url);
      Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
      Files.writeString(tmp, body, StandardCharsets.UTF_8);
      Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
      if (++writes % 50 == 0) prune();
    } catch (IOException | RuntimeException ignored) {
      // the cache is best effort
    }
  }

  private static String get(String url) {
    Path f = fileFor(url);
    try {
      if (!Files.isRegularFile(f)) return null;
      String s = Files.readString(f, StandardCharsets.UTF_8);
      Files.setLastModifiedTime(f, FileTime.fromMillis(System.currentTimeMillis()));
      return s;
    } catch (IOException | RuntimeException e) {
      return null;
    }
  }

  /** Oldest files out until under the limits. */
  private static void prune() throws IOException {
    List<Path> files = new ArrayList<>();
    try (Stream<Path> s = Files.list(DIR)) {
      s.filter(p -> p.getFileName().toString().endsWith(".json")).forEach(files::add);
    }
    files.sort(Comparator.comparingLong(p -> {
      try { return Files.getLastModifiedTime(p).toMillis(); } catch (IOException e) { return 0L; }
    }));
    long total = 0;
    for (Path p : files) total += Files.size(p);
    int count = files.size();
    for (Path p : files) {
      if (count <= MAX_FILES && total <= MAX_BYTES) break;
      total -= Files.size(p);
      count--;
      Files.deleteIfExists(p);
    }
  }
}
