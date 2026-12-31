package app.cosmistream;

import javax.swing.SwingUtilities;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Jellyfin playback context for the embedded player: direct play with auth headers, a one-time {@code api_key}
 * retry when the server answers 401, the server's HLS transcode when direct play fails, quality switching,
 * progress reporting ({@code /Sessions/Playing*}) and the next episode. Callbacks arrive on the EDT; network work
 * runs on {@code io} (lookups) and a single ordered reporter thread.
 */
final class JellyfinPlayback implements PlayerOverlay.Context {
  static final List<String> QUALITIES = List.of("Original", "20 Mbps", "10 Mbps", "8 Mbps", "4 Mbps", "2 Mbps", "1 Mbps");

  /** Reports go through one thread so start / progress / stopped keep their order across playbacks. */
  static final ExecutorService REPORTS = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "cosmistream-jellyfin-report");
    t.setDaemon(true);
    return t;
  });

  /** What the UI provides. */
  interface Host {
    /** Play {@code next} (replaces the current player). */
    void playNext(JellyfinClient.Item next);

    /** Playback of {@code item} stopped and was reported (refresh progress badges). Called on the EDT. */
    void playbackStopped(JellyfinClient.Item item);
  }

  /** A playback ready to start: title lines, the first source and this context. */
  record Prepared(String title, String subtitle, PlayerOverlay.Source source, JellyfinPlayback context) {}

  private enum Stage { DIRECT, DIRECT_KEY, TRANSCODE }

  private final JellyfinClient client;
  private final JellyfinClient.Item item;
  private final Executor io;
  private final Host host;
  private volatile JellyfinClient.MediaSource source;
  private volatile String playSessionId;
  private volatile Stage stage = Stage.DIRECT;
  private volatile boolean directFailed;
  private volatile String quality = "Original";
  private volatile int transcodeAudioIndex = -1;
  /** Jellyfin subtitle stream index by the URL it was added from (current source). */
  private final Map<String, Integer> subIndexByUrl = new java.util.concurrent.ConcurrentHashMap<>();
  private volatile boolean stopped;

  JellyfinClient.Item item() { return item; }

  private JellyfinPlayback(JellyfinClient client, JellyfinClient.Item item, JellyfinClient.PlaybackInfo info,
                           Executor io, Host host) {
    this.client = client;
    this.item = item;
    this.io = io;
    this.host = host;
    this.source = info.source();
    this.playSessionId = info.playSessionId();
  }

  /** Scrobbling identity: movies by IMDb id, episodes by the episode's own IMDb id (Trakt resolves the show). */
  @Override public PlayerOverlay.Media media() {
    if (item.imdbId == null) return null;
    if (item.isMovie()) return new PlayerOverlay.Media("movie", item.imdbId, null, null, null, item.name, null, null);
    if (item.isEpisode()) {
      return new PlayerOverlay.Media("episode", null, item.parentIndexNumber >= 0 ? item.parentIndexNumber : null,
          item.indexNumber >= 0 ? item.indexNumber : null, item.imdbId, item.name, null, null);
    }
    return null;
  }

  /**
   * Looks up the media source and builds the first (direct play) source. Blocking: call off the EDT.
   *
   * @param resume start at the saved position ({@code PlaybackPositionTicks})
   */
  static Prepared prepare(JellyfinClient client, JellyfinClient.Item item, boolean resume, Executor io, Host host)
      throws JellyfinClient.JellyfinException {
    JellyfinClient.PlaybackInfo info = client.playbackInfo(item.id, null);
    if (info.source() == null) throw new JellyfinClient.JellyfinException("This item has no playable media on the server");
    JellyfinPlayback pb = new JellyfinPlayback(client, item, info, io, host);
    double start = resume ? item.userData.positionTicks() / (double) JellyfinClient.TICKS_PER_SECOND : 0;
    PlayerOverlay.Source first = pb.directSource(false, start, -1);
    return new Prepared(titleOf(item), subtitleOf(item), first, pb);
  }

  static String titleOf(JellyfinClient.Item item) {
    if (item.isEpisode()) {
      String code = item.episodeCode();
      return (item.seriesName != null ? item.seriesName : item.name) + (code != null ? " " + code : "");
    }
    return item.name;
  }

  static String subtitleOf(JellyfinClient.Item item) {
    String s = item.isEpisode() ? item.name : (item.year > 0 ? String.valueOf(item.year) : "");
    return (s.isEmpty() ? "" : s + " · ") + "Jellyfin";
  }

  // ---------------------------------------------------------------------------------------------------------
  // Sources
  // ---------------------------------------------------------------------------------------------------------

  private Map<String, String> headers() throws JellyfinClient.JellyfinException {
    return Map.of("http-header-fields", client.mpvHeaderFields());
  }

  /** Direct play: the container as-is, external text subtitles added by mpv. */
  private PlayerOverlay.Source directSource(boolean withKey, double start, int selectIndex)
      throws JellyfinClient.JellyfinException {
    String url = withKey ? client.streamUrlWithKey(item.id, source.id(), playSessionId)
        : client.streamUrl(item.id, source.id(), playSessionId);
    List<PlayerOverlay.ExternalSub> subs = subtitles(true, selectIndex);
    return new PlayerOverlay.Source(url, headers(), subs, start, withKey ? "Direct play (api_key)" : "Direct play");
  }

  /** The server's HLS transcode; all text subtitles (embedded ones extracted by the server) are added externally. */
  private PlayerOverlay.Source transcodeSource(long maxBitrate, double start, int audioIndex, int subIndex)
      throws JellyfinClient.JellyfinException {
    JellyfinClient.PlaybackInfo info = client.transcodeInfo(item.id, source.id(), maxBitrate, audioIndex, -1);
    if (info.playSessionId() != null) playSessionId = info.playSessionId();
    JellyfinClient.MediaSource ms = info.source();
    if (!ms.streams().isEmpty()) source = new JellyfinClient.MediaSource(source.id(), source.container(), source.name(),
        source.streams().isEmpty() ? ms.streams() : source.streams(), ms.transcodingUrl());
    transcodeAudioIndex = audioIndex;
    String url = client.absolute(ms.transcodingUrl());
    List<PlayerOverlay.ExternalSub> subs = subtitles(false, subIndex);
    String label = "Transcode · " + (maxBitrate <= 0 ? "original quality" : (maxBitrate / 1_000_000) + " Mbps");
    return new PlayerOverlay.Source(url, headers(), subs, start, label);
  }

  private List<PlayerOverlay.ExternalSub> subtitles(boolean externalOnly, int selectIndex) throws JellyfinClient.JellyfinException {
    subIndexByUrl.clear();
    List<PlayerOverlay.ExternalSub> out = new ArrayList<>();
    for (JellyfinClient.Stream st : source.ofType("Subtitle")) {
      if (!st.textSubtitle()) continue;
      if (externalOnly && !st.external()) continue;
      String url = client.subtitleUrl(item.id, source, st);
      subIndexByUrl.put(url, st.index());
      String title = st.title() != null ? st.title() : st.language() != null ? st.language() : "Subtitle " + st.index();
      boolean select = selectIndex >= 0 ? st.index() == selectIndex : (st.isDefault() && st.external() && externalOnly);
      out.add(new PlayerOverlay.ExternalSub(url, title, st.language(), select));
    }
    return out;
  }

  /** Jellyfin audio stream index for the player's selected track (-1 = server default). */
  private int audioIndexFor(PlayerOverlay.TrackRef ref) {
    if (stage == Stage.TRANSCODE) return transcodeAudioIndex;
    if (ref == null || ref.external()) return -1;
    int n = 0;
    for (JellyfinClient.Stream st : source.ofType("Audio")) {
      if (st.external()) continue;
      if (n++ == ref.ordinal()) return st.index();
    }
    return -1;
  }

  /** Jellyfin subtitle stream index for the player's selected subtitle (-1 = none / unknown). */
  private int subtitleIndexFor(PlayerOverlay.TrackRef ref) {
    if (ref == null) return -1;
    if (ref.external()) {
      Integer i = ref.externalUrl() == null ? null : subIndexByUrl.get(ref.externalUrl());
      return i == null ? -1 : i;
    }
    if (stage == Stage.TRANSCODE) return -1;
    int n = 0;
    for (JellyfinClient.Stream st : source.ofType("Subtitle")) {
      if (st.external()) continue;
      if (n++ == ref.ordinal()) return st.index();
    }
    return -1;
  }

  private static long bitrateOf(String quality) {
    if (quality == null || quality.startsWith("Original")) return 0;
    try {
      return Long.parseLong(quality.replaceAll("[^0-9]", "")) * 1_000_000L;
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private String playMethod() { return stage == Stage.TRANSCODE ? "Transcode" : "DirectPlay"; }

  // ---------------------------------------------------------------------------------------------------------
  // PlayerOverlay.Context
  // ---------------------------------------------------------------------------------------------------------

  @Override public void onLoaded(PlayerOverlay.Source src) {
    long ms = (long) (src.start() * 1000);
    String msId = source.id();
    String ps = playSessionId;
    String method = playMethod();
    REPORTS.execute(() -> quietly(() -> client.reportStart(item.id, msId, ps, ms, false, method)));
  }

  @Override public void onProgress(double positionSec, boolean paused, String event) {
    long ms = (long) (positionSec * 1000);
    String msId = source.id();
    String ps = playSessionId;
    String method = playMethod();
    REPORTS.execute(() -> quietly(() -> client.reportProgress(item.id, msId, ps, ms, paused, event, method)));
  }

  @Override public void onLoadFailed(PlayerOverlay.Source failed, String error, double positionSec,
                                     Consumer<PlayerOverlay.Source> next) {
    Stage at = stage;
    io.execute(() -> {
      PlayerOverlay.Source replacement = null;
      try {
        if (at == Stage.DIRECT) {
          int code = client.probe(client.streamUrl(item.id, source.id(), playSessionId), true);
          if (code == 401 || code == 403) {
            stage = Stage.DIRECT_KEY;
            replacement = directSource(true, positionSec, -1);
          }
        }
        if (replacement == null && at != Stage.TRANSCODE) {
          directFailed = true;
          stage = Stage.TRANSCODE;
          long br = bitrateOf(quality);
          replacement = transcodeSource(br, positionSec, -1, -1);
        }
      } catch (JellyfinClient.JellyfinException e) {
        System.err.println("Jellyfin: fallback failed: " + e.getMessage());
        replacement = null;
      }
      PlayerOverlay.Source r = replacement;
      SwingUtilities.invokeLater(() -> next.accept(stopped ? null : r));
    });
  }

  @Override public List<String> qualities() { return QUALITIES; }

  @Override public String currentQuality() { return quality; }

  @Override public void onQuality(String q, double positionSec, PlayerOverlay.TrackRef audio, PlayerOverlay.TrackRef subtitle,
                                  Consumer<PlayerOverlay.Source> next) {
    int audioIndex = audioIndexFor(audio);
    int subIndex = subtitleIndexFor(subtitle);
    Stage was = stage;
    String oldSession = playSessionId;
    io.execute(() -> {
      PlayerOverlay.Source s = null;
      try {
        if (was == Stage.TRANSCODE) client.stopEncoding(oldSession);
      } catch (JellyfinClient.JellyfinException ignored) {
        // best effort
      }
      try {
        long br = bitrateOf(q);
        if (br == 0 && !directFailed) {
          stage = Stage.DIRECT;
          s = directSource(false, positionSec, subIndex);
          // keep the chosen audio track: mpv picks the same embedded track by position
          if (audioIndex >= 0) {
            Map<String, String> props = new HashMap<>(s.props());
            props.put("aid", String.valueOf(audioOrdinal(audioIndex) + 1));
            s = new PlayerOverlay.Source(s.url(), props, s.subs(), s.start(), s.label());
          }
        } else {
          stage = Stage.TRANSCODE;
          s = transcodeSource(br, positionSec, audioIndex, subIndex);
        }
        quality = q;
      } catch (JellyfinClient.JellyfinException e) {
        System.err.println("Jellyfin: quality change failed: " + e.getMessage());
      }
      PlayerOverlay.Source r = s;
      SwingUtilities.invokeLater(() -> next.accept(stopped ? null : r));
    });
  }

  /** Position of the Jellyfin audio stream {@code index} among the embedded audio streams. */
  private int audioOrdinal(int index) {
    int n = 0;
    for (JellyfinClient.Stream st : source.ofType("Audio")) {
      if (st.external()) continue;
      if (st.index() == index) return n;
      n++;
    }
    return 0;
  }

  @Override public void upNext(Consumer<PlayerOverlay.UpNext> answer) {
    if (!item.isEpisode()) {
      answer.accept(null);
      return;
    }
    io.execute(() -> {
      JellyfinClient.Item n = null;
      try {
        n = client.nextEpisode(item);
      } catch (JellyfinClient.JellyfinException e) {
        System.err.println("Jellyfin: next episode lookup failed: " + e.getMessage());
      }
      JellyfinClient.Item found = n;
      SwingUtilities.invokeLater(() -> {
        if (found == null || stopped) {
          answer.accept(null);
          return;
        }
        String code = found.episodeCode();
        answer.accept(new PlayerOverlay.UpNext((code != null ? code + "  ·  " : "") + found.name,
            found.seriesName, () -> host.playNext(found)));
      });
    });
  }

  @Override public void onStop(double positionSec, double durationSec, boolean ended) {
    if (stopped) return;
    stopped = true;
    long ms = (long) ((ended && durationSec > 0 ? durationSec : positionSec) * 1000);
    String msId = source.id();
    String ps = playSessionId;
    boolean transcoding = stage == Stage.TRANSCODE;
    REPORTS.execute(() -> {
      quietly(() -> client.reportStopped(item.id, msId, ps, ms));
      if (transcoding) quietly(() -> client.stopEncoding(ps));
      SwingUtilities.invokeLater(() -> host.playbackStopped(item));
    });
  }

  private interface Call { void run() throws JellyfinClient.JellyfinException; }

  private static void quietly(Call c) {
    try {
      c.run();
    } catch (JellyfinClient.JellyfinException e) {
      System.err.println("Jellyfin: report failed: " + e.getMessage());
    }
  }
}
