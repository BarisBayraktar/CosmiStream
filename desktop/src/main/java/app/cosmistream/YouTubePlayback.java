package app.cosmistream;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Player context for a YouTube video resolved by yt-dlp: separate video + audio streams ({@code audio-files}),
 * quality menu (re-resolves from the cached format list), audio-only mode, live HLS, captions, chapters (an
 * ffmetadata file passed as the per-load {@code chapters-file}), SponsorBlock segments, resume position, local
 * history and the next item of the queue. Callbacks arrive on the EDT; lookups run on {@code io}.
 */
final class YouTubePlayback implements PlayerOverlay.Context {
  /** What the UI provides. */
  interface Host {
    /** Plays {@code next} from {@code queue} (replaces the current player). */
    void playNext(YouTube.VideoItem next, List<YouTube.VideoItem> queue);
  }

  /** A playback ready to start. */
  record Prepared(String title, String subtitle, PlayerOverlay.Source source, YouTubePlayback context) {}

  private static Path chapterDir;

  private final YouTube.Video video;
  private final YouTube.VideoItem item;
  private final List<YouTube.VideoItem> queue;
  private final YouTubeStore store;
  private final Properties prefs;
  private final Executor io;
  private final Host host;
  private final PlayerOverlay.Media media;
  private volatile String quality;
  private final Path chaptersFile;
  private boolean refetched;
  private double lastPos;
  private List<PlayerOverlay.SkipSegment> segments;

  YouTube.VideoItem item() { return item; }

  private YouTubePlayback(YouTube.Video video, YouTube.VideoItem item, List<YouTube.VideoItem> queue, YouTubeStore store,
                          Properties prefs, Executor io, Host host, PlayerOverlay.Media media, String quality, Path chaptersFile) {
    this.video = video;
    this.item = item;
    this.queue = queue == null ? List.of() : List.copyOf(queue);
    this.store = store;
    this.prefs = prefs;
    this.io = io;
    this.host = host;
    this.media = media;
    this.quality = quality;
    this.chaptersFile = chaptersFile;
  }

  /**
   * Resolves the video (yt-dlp) and builds the first source. Blocking: call off the EDT.
   *
   * @param start seconds to start at; negative = resume from the local history
   */
  static Prepared prepare(String videoId, List<YouTube.VideoItem> queue, YouTubeStore store, Properties prefs,
                          Executor io, Host host, PlayerOverlay.Media media, boolean audioOnly, double start) throws IOException {
    YouTube.Video v = YouTube.video(videoId);
    v.awaitAvailable();
    String quality = audioOnly ? "Audio only" : "Auto";
    Path chapters = writeChapters(v);
    YouTubePlayback pb = new YouTubePlayback(v, v.item(), queue, store, prefs, io, host, media, quality, chapters);
    double at = start;
    if (at < 0) {
      at = 0;
      YouTubeStore.HistoryEntry h = store == null ? null : store.historyOf(videoId);
      if (h != null && h.position() > 10 && (h.duration() <= 0 || h.position() < h.duration() * 0.95) && !v.live()) at = h.position();
    }
    PlayerOverlay.Source src = pb.sourceFor(v, quality, at, null);
    String sub = (v.channel().isBlank() ? "YouTube" : "YouTube · " + v.channel()+ (Boolean.TRUE.equals(v.verified()) ? " (verified)" : ""))
        + (v.live() ? "  ·  LIVE" : "");
    return new Prepared(v.title(), sub, src, pb);
  }

  private PlayerOverlay.Source sourceFor(YouTube.Video v, String q, double start, String selectSubUrl) throws IOException {
    boolean audioOnly = "Audio only".equals(q);
    int h = YouTube.heightFor(q, prefs.getProperty("yt.quality", "1080p"));
    YouTube.Pick pick = YouTube.pick(v, h, audioOnly);
    Map<String, String> props = new LinkedHashMap<>();
    String audio = pick.audioUrl();
    props.put("audio-files", audio == null ? "" : audio);
    // no user-agent override: googlevideo answers mpv's default, and yt-dlp's randomised browser UA was seen to 403
    props.put("force-media-title", v.title());
    if (chaptersFile != null) props.put("chapters-file", chaptersFile.toString());
    List<PlayerOverlay.ExternalSub> subs = new ArrayList<>();
    List<String> pref = OnlineSubtitles.preferredLanguages(prefs);
    boolean auto = !"false".equalsIgnoreCase(prefs.getProperty(OnlineSubtitles.PREF_AUTOLOAD, "true"));
    List<YouTube.Caption> caps = YouTube.captionsFor(v, pref, 4);
    for (int i = 0; i < caps.size(); i++) {
      YouTube.Caption c = caps.get(i);
      boolean select = selectSubUrl != null ? c.url().equals(selectSubUrl)
          // auto-select the first preferred language when a real (non machine-made) caption exists and the video
          // isn't in that language anyway
          : auto && i == 0 && !c.auto() && OnlineSubtitles.rank(c.lang(), pref) == 0 && !isOriginalLanguage(v, c.lang());
      subs.add(new PlayerOverlay.ExternalSub(c.url(), "YouTube" + (c.auto() ? " (auto-generated)" : "") + " · " + c.name(),
          c.lang(), select));
    }
    return new PlayerOverlay.Source(pick.mainUrl(), props, subs, v.live() ? 0 : start, "YouTube · " + pick.label());
  }

  /** True when the video's original audio is in {@code lang} (no need to show subtitles by default). */
  private static boolean isOriginalLanguage(YouTube.Video v, String lang) {
    for (YouTube.Caption c : v.captions()) {
      if (c.auto() && c.lang().endsWith("-orig")) return OnlineSubtitles.sameLanguage(c.lang().replace("-orig", ""), lang);
    }
    return false;
  }

  /** Writes the chapters as an ffmetadata file in a private (0700) temp dir; null when there are none. */
  static Path writeChapters(YouTube.Video v) {
    if (v.chapters().isEmpty()) return null;
    try {
      Path dir = chapterDir();
      StringBuilder sb = new StringBuilder(";FFMETADATA1\n");
      for (YouTube.Chapter c : v.chapters()) {
        sb.append("[CHAPTER]\nTIMEBASE=1/1000\n")
            .append("START=").append(Math.round(c.start() * 1000)).append('\n')
            .append("END=").append(Math.round(Math.max(c.end(), c.start()) * 1000)).append('\n')
            .append("title=").append(escapeMeta(c.title())).append('\n');
      }
      Path f = dir.resolve(v.id() + ".ffmeta");
      Files.writeString(f, sb.toString(), StandardCharsets.UTF_8);
      return f;
    } catch (IOException ex) {
      return null;
    }
  }

  static String escapeMeta(String s) {
    StringBuilder b = new StringBuilder();
    for (char ch : s.toCharArray()) {
      if (ch == '=' || ch == ';' || ch == '#' || ch == '\\') b.append('\\').append(ch);
      else if (ch == '\n' || ch == '\r') b.append(' ');
      else b.append(ch);
    }
    return b.toString();
  }

  private static synchronized Path chapterDir() throws IOException {
    if (chapterDir != null && Files.isDirectory(chapterDir)) return chapterDir;
    String runtime = System.getenv("XDG_RUNTIME_DIR");
    Path base = runtime != null && !runtime.isBlank() && Files.isDirectory(Paths.get(runtime))
        ? Paths.get(runtime) : Paths.get(System.getProperty("java.io.tmpdir"));
    var perms = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"));
    try {
      chapterDir = Files.createTempDirectory(base, "cosmistream-yt-", perms);
    } catch (IOException | UnsupportedOperationException ex) {
      chapterDir = Files.createTempDirectory(Paths.get(System.getProperty("java.io.tmpdir")), "cosmistream-yt-", perms);
    }
    Path d = chapterDir;
    Runtime.getRuntime().addShutdownHook(new Thread(() -> EmbeddedMpv.deleteTree(d)));
    return chapterDir;
  }

  // ---- PlayerOverlay.Context -----------------------------------------------------------------------------------

  /** The Details page's context when the video is one of a title's sources: Continue watching and Up next are its. */
  PlayerOverlay.Context mirror;

  @Override public void onLoaded(PlayerOverlay.Source src) {
    if (mirror != null) mirror.onLoaded(src);
    if (store != null) io.execute(() -> store.watched(item, Math.max(lastPos, src.start()), video.durationSec()));
  }

  @Override public void onProgress(double positionSec, boolean paused, String event) {
    lastPos = positionSec;
    if (mirror != null) mirror.onProgress(positionSec, paused, event);
    if (store != null && positionSec > 5 && !video.live()) {
      double p = positionSec;
      io.execute(() -> store.watched(item, p, video.durationSec()));
    }
  }

  @Override public void onLoadFailed(PlayerOverlay.Source failed, String error, double positionSec, Consumer<PlayerOverlay.Source> next) {
    if (refetched) {
      next.accept(null);
      return;
    }
    refetched = true;
    // stream URLs expire: resolve again once
    io.execute(() -> {
      PlayerOverlay.Source s = null;
      try {
        YouTube.Video fresh = YouTube.parseVideo(YtDlp.json(YtDlp.run(List.of("--dump-json", "--no-playlist", "--",
            YouTube.watchUrl(video.id())), 120, 32 * 1024 * 1024)));
        fresh.awaitAvailable();
        s = sourceFor(fresh, quality, positionSec, null);
      } catch (IOException ex) {
        System.err.println("YouTube: re-resolving failed (" + ex.getMessage() + ")");
      }
      PlayerOverlay.Source r = s;
      SwingUtilities.invokeLater(() -> next.accept(r));
    });
  }

  @Override public List<String> qualities() { return YouTube.qualitiesFor(video); }

  @Override public String currentQuality() { return quality; }

  @Override public void onQuality(String q, double positionSec, PlayerOverlay.TrackRef audio, PlayerOverlay.TrackRef subtitle,
                                  Consumer<PlayerOverlay.Source> next) {
    String keep = subtitle != null && subtitle.external() ? subtitle.externalUrl() : null;
    try {
      PlayerOverlay.Source s = sourceFor(video, q, positionSec, keep);
      quality = q;
      next.accept(s);
    } catch (IOException ex) {
      next.accept(null);
    }
  }

  @Override public void upNext(Consumer<PlayerOverlay.UpNext> answer) {
    int i = -1;
    for (int k = 0; k < queue.size(); k++) if (queue.get(k).id().equals(item.id())) i = k;
    YouTube.VideoItem n = i >= 0 && i + 1 < queue.size() ? queue.get(i + 1) : null;
    if (n == null || host == null) {
      if (mirror != null) mirror.upNext(answer);
      else answer.accept(null);
      return;
    }
    answer.accept(new PlayerOverlay.UpNext(n.title(), (n.channel() == null ? "YouTube" : n.channel())
        + (n.durationSec() > 0 ? "  ·  " + YouTube.duration(n.durationSec()) : ""), () -> host.playNext(n, queue)));
  }

  @Override public double resumePosition() { return mirror == null ? 0 : mirror.resumePosition(); }

  @Override public List<PlayerOverlay.SourceRow> sources() { return mirror == null ? List.of() : mirror.sources(); }

  @Override public void switchSource(PlayerOverlay.SourceRow row, double positionSec, double durationSec) {
    if (mirror != null) mirror.switchSource(row, positionSec, durationSec);
  }

  @Override public void onStop(double positionSec, double durationSec, boolean ended) {
    double pos = positionSec > 0 ? positionSec : lastPos;
    double dur = durationSec > 0 ? durationSec : video.durationSec();
    if (mirror != null) mirror.onStop(positionSec, dur, ended);
    if (store != null && !video.live()) io.execute(() -> store.watched(item, ended ? dur : pos, dur));
    if (chaptersFile != null) {
      try {
        Files.deleteIfExists(chaptersFile);
      } catch (IOException ignored) {
        // temp file; removed with the directory at exit
      }
    }
  }

  @Override public PlayerOverlay.Media media() { return media; }

  @Override public void skipSegments(Consumer<List<PlayerOverlay.SkipSegment>> answer) {
    if (segments != null) {
      answer.accept(segments);
      return;
    }
    if (video.live() || !SponsorBlock.enabled(prefs)) {
      answer.accept(List.of());
      return;
    }
    io.execute(() -> {
      List<PlayerOverlay.SkipSegment> s;
      try {
        s = SponsorBlock.segments(video.id(), prefs);
      } catch (IOException ex) {
        System.err.println("SponsorBlock: " + ex.getMessage());
        s = List.of();
      }
      List<PlayerOverlay.SkipSegment> r = s;
      SwingUtilities.invokeLater(() -> {
        segments = r;
        answer.accept(r);
      });
    });
  }
}
