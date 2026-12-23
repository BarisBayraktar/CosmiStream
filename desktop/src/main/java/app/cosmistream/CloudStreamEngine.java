package app.cosmistream;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * JDK-only contract between CosmiStream Desktop and the CloudStream plugin bridge
 * ({@code cloudstream-bridge.jar}). The bridge runs in its own class loader together with the
 * downloaded CloudStream library, Kotlin and dex2jar, so nothing here may mention their types.
 */
public interface CloudStreamEngine {

  /** A playable link a plugin produced through its own {@code loadLinks} (and extractors). */
  record Link(
      String name,
      String source,
      String url,
      String referer,
      Map<String, String> headers,
      int quality,
      /** VIDEO, M3U8, DASH, TORRENT or MAGNET. */
      String type,
      List<Subtitle> subtitles,
      /** The provider page the links came from, for display. */
      String matchedTitle
  ) {}

  record Subtitle(String lang, String url, Map<String, String> headers) {}

  /**
   * Loads the {@code .cs3} (converting its DEX to JVM bytecode into {@code jvmCacheDir} on first use),
   * searches each title in {@code titles}, picks the best match for {@code year}, loads it, finds
   * {@code season}/{@code episode} for series, and returns every link from {@code loadLinks}.
   *
   * @param log receives short progress / diagnostic lines (may be shown as a tooltip)
   * @throws Exception with a readable message when nothing could be found
   */
  List<Link> findLinks(Path cs3, String pluginName, Path jvmCacheDir, List<String> titles, String year,
                       boolean isSeries, Integer season, Integer episode, long timeoutMs,
                       Consumer<String> log) throws Exception;
}
