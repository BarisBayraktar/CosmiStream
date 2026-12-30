package app.cosmistream;

import java.io.Closeable;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.Map;

/** A playing cast on a LAN receiver (Chromecast or FCast). All calls may block briefly; call off the EDT. */
interface CastSession extends Closeable {
  void pause() throws IOException;

  void resume() throws IOException;

  void seek(double seconds) throws IOException;

  /**
   * Current position in seconds (NaN when unknown): the last position the receiver reported, extrapolated by the
   * time since that report and the playback rate while it is playing.
   */
  double position();

  /** True when the receiver reports playback as paused (or not playing). */
  boolean paused();

  /**
   * Called once, on a background thread, when the cast ends without {@link #stop()} being called: the receiver
   * finished or failed the media, or the connection dropped. The argument is null for a normal finish, else a
   * human-readable error. Registered after the session started; an end that already happened is delivered at once.
   */
  void setOnEnded(java.util.function.Consumer<String> onEnded);

  /** Stops playback on the receiver and closes the connection. */
  void stop();

  @Override default void close() { stop(); }

  /** Starts {@code url} on {@code device}. {@code headers} are sent along where the protocol supports them. */
  static CastSession start(CastDiscovery.Device device, String url, String mime, String title, double startSeconds,
                           Map<String, String> headers) throws IOException {
    return switch (device.kind()) {
      // The Default Media Receiver refuses a LOAD declared as video/x-matroska, while it often plays the same file
      // (H.264/AAC in MKV) when told it is MP4.
      case CHROMECAST -> ChromecastClient.start(device.host(), device.port(), url,
          mime != null && mime.contains("matroska") ? "video/mp4" : mime, title, startSeconds);
      case FCAST -> FCastClient.start(device.host(), device.port(), url, mime, startSeconds, headers);
    };
  }

  /** Delivers a session's end exactly once, also to a listener registered after it happened. */
  final class EndSignal {
    private java.util.function.Consumer<String> listener;
    private boolean fired;
    private String reason;

    void fire(String why) {
      java.util.function.Consumer<String> l;
      synchronized (this) {
        if (fired) return;
        fired = true;
        reason = why;
        l = listener;
      }
      if (l != null) l.accept(why);
    }

    void listen(java.util.function.Consumer<String> l) {
      boolean now;
      String why;
      synchronized (this) {
        listener = l;
        now = fired;
        why = reason;
      }
      if (now && l != null) l.accept(why);
    }

    /** Marks the session as ended by the user, so a later socket close is not reported. */
    synchronized void suppress() { fired = true; }
  }

  /** Best-guess MIME type from the URL / file name (receivers refuse a load without one). */
  static String guessMime(String nameOrUrl) {
    String s = nameOrUrl == null ? "" : nameOrUrl.toLowerCase(Locale.ROOT);
    try {
      String path = URI.create(s).getPath();
      if (path != null && !path.isEmpty()) s = path;
    } catch (IllegalArgumentException ignored) {
      // Not a URL: a bare file name.
    }
    if (s.endsWith(".m3u8") || s.contains("/master.m3u8")) return "application/x-mpegURL";
    if (s.endsWith(".mpd")) return "application/dash+xml";
    if (s.endsWith(".mkv")) return "video/x-matroska";
    if (s.endsWith(".webm")) return "video/webm";
    if (s.endsWith(".ts") || s.endsWith(".m2ts")) return "video/mp2t";
    if (s.endsWith(".avi")) return "video/x-msvideo";
    if (s.endsWith(".mov")) return "video/quicktime";
    if (s.endsWith(".mp3")) return "audio/mpeg";
    if (s.endsWith(".flac")) return "audio/flac";
    if (s.endsWith(".m4a") || s.endsWith(".aac")) return "audio/mp4";
    return "video/mp4";
  }
}
