package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The in-app player screen. mpv renders into a heavyweight {@link Canvas} (X11 {@code --wid}) and is driven
 * over its JSON IPC socket ({@link EmbeddedMpv}). Lightweight Swing can't paint over the native video window, so
 * the controls float above it in a separate borderless window shaped to its cards (clicks elsewhere reach the
 * video; see-through with a compositor, solid without), auto-hiding after 3 s of inactivity while playing:
 * <ul>
 *   <li>top-left card: back, title and status; top-right: torrent health / stream info, quality</li>
 *   <li>bottom card: elapsed | seek bar (chapters, intro band, buffered range, skip segments) | time left, play,
 *       \u00B110 s, volume, status chip, "Skip intro", tracks, screenshot, fullscreen; LIVE chip for live streams</li>
 *   <li>centered loading card while the stream opens or buffers; "Up next" and skip-segment cards</li>
 *   <li>right drawer: audio / subtitle / video tracks, delays and speed; stream / torrent stats</li>
 * </ul>
 * Without shaped-window support, or with {@code player.overlay=false}, the same cards dock around the video
 * (solid cards by default; {@code player.overlay.style=translucent} opts into see-through cards). When the window
 * id is unavailable (Wayland-only toolkit or JDK internals not exported) mpv opens its own window and this screen acts as a remote control.
 */
final class PlayerOverlay extends JPanel {

  /** The single active player; a new playback replaces it. Guarded by PlayerOverlay.class. */
  private static PlayerOverlay current;
  private static boolean shutdownHookInstalled;

  private static final int SIDE_WIDTH = Theme.s(368);

  /**
   * What mpv loads: the URL, mpv properties applied over IPC right before {@code loadfile} (e.g.
   * {@code http-header-fields}; never on the command line), external subtitles added once the file is loaded,
   * the start position in seconds and a label for the Stream panel (e.g. "Direct play").
   */
  record Source(String url, Map<String, String> props, List<ExternalSub> subs, double start, String label) {
    Source {
      props = props == null ? Map.of() : props;
      subs = subs == null ? List.of() : subs;
    }

    static Source of(String url) { return new Source(url, Map.of(), List.of(), 0, null); }
  }

  /** An external subtitle for mpv's {@code sub-add}; {@code select} makes it the active subtitle. */
  record ExternalSub(String url, String title, String lang, boolean select) {}

  /**
   * The selected audio / subtitle track, so a context can map it to its own stream ids: external tracks by the
   * URL they were added from, embedded ones by their position among the embedded tracks of that type.
   */
  record TrackRef(boolean external, String externalUrl, int ordinal) {}

  /**
   * What is playing, for scrobbling and online subtitles: {@code type} "movie" or "episode", {@code imdbId} the
   * movie's or the show's IMDb id, season/episode for episodes ({@code episodeImdbId} when only the episode's own id
   * is known, e.g. Jellyfin), {@code localFile} for the OpenSubtitles hash and {@code filename} as a release hint.
   */
  record Media(String type, String imdbId, Integer season, Integer episode, String episodeImdbId, String title,
               Path localFile, String filename, long videoSize) {
    Media(String type, String imdbId, Integer season, Integer episode, String episodeImdbId, String title,
          Path localFile, String filename) {
      this(type, imdbId, season, episode, episodeImdbId, title, localFile, filename, 0);
    }

    boolean isEpisode() { return "episode".equals(type); }

    /** True when subtitle add-ons can be asked (they need the movie / show IMDb id). */
    boolean subtitlesLookup() {
      return imdbId != null && imdbId.matches("tt\\d+") && (!isEpisode() || (season != null && episode != null));
    }
  }

  /**
   * App services the player calls (set once at startup; may be null in tests). Scrobble calls are made on the EDT
   * and must return at once; {@link #onlineSubtitles} blocks and is called on a background thread.
   */
  interface Services {
    /** {@code action} is "start", "pause" or "stop"; {@code progress} 0..100. */
    void scrobble(String action, Media media, double progress);

    List<OnlineSubtitles.Sub> onlineSubtitles(Media media);

    List<String> subtitleLanguages();

    boolean autoLoadSubtitles();

    /** Age rating of what is playing ("TV-MA", "R"), or null. Blocking; called on a background thread. */
    default String ageRating(Media media) { return null; }

    /**
     * Hands playback to the external player from Settings -> Player. When {@code torrent} is non-null the
     * callee owns it from now on (closes it when the external player exits).
     */
    default void openExternal(String title, Source source, TorrentStreamer.Stream torrent) {}

    /** Adds what is playing to Downloads; answers what to show over the video (null: nothing). */
    default String download(DownloadRequest request) { return null; }

    /** The player that was handed {@code waiting} by {@link #download} let go of its torrent. */
    default void playerClosed(Object waiting) {}

    /** Where downloads are saved (Settings), also subtitles; null when there is no such folder. */
    default Path downloadFolder() { return null; }
  }

  /**
   * "Download video": what is playing. A torrent can't be downloaded while the player streams it, so its download
   * goes to {@code waiting} and is started by {@link Services#playerClosed}. {@code keepProxy}: the download needs the
   * add-on's local server, which must not stop with the player.
   */
  record DownloadRequest(String title, String source, Media media, Context context, String url, Map<String, String> headers,
                         TorrentStreamer.Stream torrent, java.util.function.Consumer<Object> waiting,
                         Runnable keepProxy) {}

  static volatile Services services;

  /** A player is open. */
  static boolean playing() {
    synchronized (PlayerOverlay.class) { return current != null; }
  }

  /**
   * A skippable range (e.g. a SponsorBlock segment): drawn on the seek bar; {@code auto} segments are skipped when
   * playback enters them (with an Undo toast), the others offer a "Skip" button while playing inside them.
   */
  record SkipSegment(double start, double end, String category, String label, Color color, boolean auto) {}

  /** The next item to offer in the "Up next" card; {@code play} starts it (it replaces this player). */
  record UpNext(String title, String subtitle, Runnable play) {}

  /** Live TV channel item and in-player channel switcher callback. */
  record ChannelItem(String name, String subtitle) {}
  record ChannelGuide(List<ChannelItem> channels, int currentIndex, java.util.function.IntConsumer onSwitch, Recording recording) {
    ChannelGuide(List<ChannelItem> channels, int currentIndex, java.util.function.IntConsumer onSwitch) {
      this(channels, currentIndex, onSwitch, null);
    }
  }

  /** Live TV recording of the channel playing (the Record button); null when it can't be recorded. */
  interface Recording {
    boolean active();
    /** Stops the recording running, or offers how long to record (a menu at {@code anchor}); then {@code changed}. */
    void toggle(java.awt.Component anchor, Runnable changed);
  }

  /**
   * Optional playback context (e.g. a Jellyfin session): progress reporting, load-failure fallbacks, quality
   * switching and the next episode. Every method is called on the EDT; implementations do network work in the
   * background and answer through the callbacks on the EDT.
   */
  interface Context {
    /** {@code src} finished loading and is playing. */
    void onLoaded(Source src);

    /** Position report: every 10 s while playing and on pause / unpause / seek ({@code event}). */
    void onProgress(double positionSec, boolean paused, String event);

    /** Loading or playing {@code failed} failed; answer with a replacement source, or null to give up. */
    void onLoadFailed(Source failed, String error, double positionSec, java.util.function.Consumer<Source> next);

    /** Quality choices for the player menu (empty = no menu). */
    List<String> qualities();

    String currentQuality();

    /** The user picked {@code quality}; answer with the source to load (null = keep playing as is). */
    void onQuality(String quality, double positionSec, TrackRef audio, TrackRef subtitle,
                   java.util.function.Consumer<Source> next);

    /** Looks up what plays next; answer null when nothing does. */
    void upNext(java.util.function.Consumer<UpNext> answer);

    /** The player stopped (back, error, replaced by the next item). */
    void onStop(double positionSec, double durationSec, boolean ended);

    /** What is playing (scrobbling, online subtitles); null when unknown. */
    default Media media() { return null; }

    /** Saved position to resume at (seconds) when the source has no start of its own; 0 = from the beginning. */
    default double resumePosition() { return 0; }

    /** Skippable segments of the current item (asked after each load; answer on the EDT). */
    default void skipSegments(java.util.function.Consumer<List<SkipSegment>> answer) { answer.accept(List.of()); }

    /** Live TV channel list for in-player Prev / Next / Guide zapping; null for non-Live-TV playback. */
    default ChannelGuide channelGuide() { return null; }

    /** The title's other sources, to change to from the player's Sources tab; empty when there is no list. */
    default List<SourceRow> sources() { return List.of(); }

    /** The user picked {@code row}: play it from {@code positionSec}. */
    default void switchSource(SourceRow row, double positionSec, double durationSec) {}
  }

  /** A row of the Sources tab; {@code play} starts it in place of this player. */
  record SourceRow(String label, String details, boolean current, Runnable play) {}

  private static final double[] SPEEDS = {0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0};

  private final JFrame frame;
  private final Properties prefs;
  private final String title;
  private final String subtitle;
  /** The source mpv is playing (replaced by fallbacks and quality changes). */
  private Source source;
  private final TorrentStreamer.Stream torrent;
  private final Context ctx;
  private final Runnable onBack;
  /** mpv properties set by the current source (cleared when the next source doesn't set them). */
  private final java.util.Set<String> sourceProps = new java.util.HashSet<>();
  private boolean handlingLoadError;
  private long lastProgressReport;
  private UpNext upNext;
  private boolean upNextRequested;
  private boolean upNextCancelled;
  private boolean upNextShown;
  private int upNextSeconds;

  // ---- mpv / lifecycle (EDT unless noted)
  private EmbeddedMpv mpv;
  private volatile boolean triedVlcFallback;
  private WatchTogetherClient watchTogether;
  private final Theme.PillButton wtBtn = new Theme.PillButton("Watch Together", Theme.PillButton.Style.GLASS).compact();
  private boolean embedded;
  private volatile boolean stopped;
  /** mpv's file_error when loading failed (set from the IPC thread). */
  private volatile String loadError;
  /** A load / playback error to hand to the context after the current drain (EDT). */
  private String loadErrorPending;
  private final ConcurrentLinkedQueue<Object[]> inbox = new ConcurrentLinkedQueue<>();
  private final AtomicBoolean drainScheduled = new AtomicBoolean();

  // ---- playback state mirrored from mpv (EDT)
  private double pos = Double.NaN;
  private double duration = Double.NaN;
  private double cacheAhead = Double.NaN;
  private long cacheSpeed;
  private boolean paused;
  private boolean eof;
  private boolean buffering;
  private boolean seeking;
  private int bufferingState = -1;
  private boolean seekable;
  private boolean fileLoaded;
  private boolean muted;
  private double volume = 100;
  private double speed = 1.0;
  /** mpv's {@code audio-spdif} list for this player ("" = no passthrough). */
  private String spdif = "";
  /**
   * The sound output refused passthrough since the app started: not tried again with every video (it costs a moment of
   * silence each time) until the setting is changed or the app starts again, e.g. with a receiver connected.
   */
  static volatile boolean passthroughRefused;

  /** The formats Settings → Player → Audio passthrough sends to the receiver undecoded, as mpv names them. */
  static final String[] SPDIF_CODECS = {"ac3", "eac3", "dts", "dts-hd", "truehd"};
  static final String SPDIF_DEFAULT = "ac3,dts"; // what practically every receiver takes, also over optical

  static String spdifCodecs(java.util.Properties prefs) {
    if (prefs == null || !Boolean.parseBoolean(prefs.getProperty("player.passthrough", "false"))) return "";
    List<String> chosen = List.of(prefs.getProperty("player.passthrough.codecs", SPDIF_DEFAULT).split(","));
    return java.util.stream.Stream.of(SPDIF_CODECS).filter(chosen::contains)
        .collect(java.util.stream.Collectors.joining(","));
  }
  private double subDelay;
  private double audioDelay;
  private long aid;
  private long sid;
  private long vid;
  private String mediaTitle;
  private List<MpvTracks.Track> tracks = List.of();
  private List<MpvTracks.Chapter> chapters = List.of();
  private double[] autoSkippedIntro;
  private TorrentStreamer.Stats torrentStats;

  // ---- scrobbling / online subtitles (EDT)
  private String scrobbleState;
  private boolean onlineRequested;
  /** null = not searched yet / searching. */
  private List<OnlineSubtitles.Sub> onlineSubs;
  private String onlineStatus;
  private boolean onlineAutoDone;
  private final java.util.Set<String> onlineExpanded = new java.util.HashSet<>();
  /** sub-add URLs already added to mpv (selecting again selects the existing track). */
  private final java.util.Set<String> onlineAdded = new java.util.HashSet<>();

  // ---- skip segments (EDT)
  private List<SkipSegment> skipSegments = List.of();
  private final java.util.Set<SkipSegment> skipUndone = new java.util.HashSet<>();
  private SkipSegment lastAutoSkip;
  private long lastAutoSkipAt;
  /** null = hidden, "toast" = after an automatic skip (with Undo), "button" = manual skip offer. */
  private String skipBarMode;
  private long skipToastUntil;
  private Runnable skipBarAction;
  private final Card skipBar = new Card(new BorderLayout(14, 0));
  private final JLabel skipBarText = new JLabel(" ");
  private final Theme.PillButton skipBarBtn = new Theme.PillButton("Undo", Theme.PillButton.Style.OUTLINE);

  // ---- UI
  private final Canvas videoCanvas = new Canvas();
  private final JPanel stage = new JPanel(new BorderLayout());
  private final JPanel topBar = new JPanel(new BorderLayout(16, 0));
  private final Card controlsBar = new Card(new BorderLayout(0, 6));

  {
    // The bar or the video moved / resized (layout, fullscreen, the floating window): lift the subtitles to match.
    java.awt.event.ComponentAdapter relift = new java.awt.event.ComponentAdapter() {
      @Override public void componentResized(java.awt.event.ComponentEvent e) { liftSubtitles(); }
      @Override public void componentMoved(java.awt.event.ComponentEvent e) { liftSubtitles(); }
      @Override public void componentShown(java.awt.event.ComponentEvent e) { liftSubtitles(); }
      @Override public void componentHidden(java.awt.event.ComponentEvent e) { liftSubtitles(); }
    };
    controlsBar.addComponentListener(relift);
    videoCanvas.addComponentListener(relift);
  }
  private final Card sidePanel = new Card(new BorderLayout());
  private final CardLayout sideCards = new CardLayout();
  private final JPanel sideBody = new JPanel(sideCards);
  /** Per-type accents so Audio / Subtitles / Video read as different places at a glance. */
  private static final Color AUDIO_ACCENT = new Color(0x38BDF8);
  private static final Color VIDEO_ACCENT = new Color(0x34D399);
  private static Color subsAccent() { return Theme.GOLD; }
  private final TypeTab audioTab = new TypeTab("Audio", AUDIO_ACCENT);
  private final TypeTab subsTab = new TypeTab("Subtitles", null);
  private final TypeTab videoTab = new TypeTab("Video", VIDEO_ACCENT);
  private final TypeTab streamTab = new TypeTab("Stream", null);
  private final TypeTab sourcesTab = new TypeTab("Sources", null);
  private final Theme.ScrollColumn sourcesColumn = new Theme.ScrollColumn();
  private final Theme.ScrollColumn audioColumn = new Theme.ScrollColumn();
  private final Theme.ScrollColumn subsColumn = new Theme.ScrollColumn();
  private final Theme.ScrollColumn videoColumn = new Theme.ScrollColumn();
  /** Which track tab "T" / the subtitles button reopens. */
  private String lastTrackView = "subs";
  /** Accent picked up by {@link OptionRow}s created while a track column is being built. */
  private Color rowAccent = Theme.GOLD;
  private final Theme.ScrollColumn streamColumn = new Theme.ScrollColumn();
  private String sideView;
  private final JLabel titleLabel = new JLabel();
  { titleLabel.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); } // a title, never translated
  private final JLabel statusLabel = new JLabel(" ");
  private final SignalChip signalChip = new SignalChip();
  private final HdrBadge hdrBadge = new HdrBadge();
  private final Theme.PillButton qualityBtn = new Theme.PillButton("Quality", Theme.PillButton.Style.GLASS);
  private final Card upNextBar = new Card(new BorderLayout(16, 0));
  private final JLabel upNextTitle = new JLabel(" ");
  { upNextTitle.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); } // a title, never translated
  private final JLabel upNextNote = new JLabel(" ");
  private final Theme.CircleIconButton playBtn = new Theme.CircleIconButton(Theme.Icon.PAUSE, "Play / pause (Space)", 52);
  private final GlyphButton muteBtn = new GlyphButton(Glyph.VOLUME, "Mute (M)", 38);
  private final GlyphButton pipBtn = new GlyphButton(Glyph.PIP, "Picture-in-Picture (P)", 40);
  private final GlyphButton castBtn = new GlyphButton(Glyph.CAST, I18n.t("Share, cast & open externally"), 40);
  /** Set when the torrent was handed to an external player, which then owns (and closes) it. */
  private boolean torrentHandedOff;
  /** Download of the torrent playing, started once the player has closed (see {@link DownloadRequest}). */
  private Object waitingDownload;
  /** "Download subtitles" was picked before the online ones were found: shows its list when they are. */
  private boolean subtitleMenuWanted;
  private boolean hdrHinted;
  /** A download reads from the add-on's local server: it outlives this player. */
  private boolean proxyKept;
  private CastSession castSession;
  private CastRelay castRelay;
  private JDialog castDialog;
  /**
   * Dolby Vision / HDR10+ stream: render with libplacebo ({@code --vo=gpu-next}), which applies the DoVi RPU
   * (Profile 5 reshaping, dynamic tone mapping) and HDR10+ metadata, and hint HDR to the display. {@code engine}
   * is the mpv-compatible program to embed ("mpv", or "umedia" for UMedia's Dolby Vision pipeline).
   */
  private boolean dolbyVisionMode;
  private String engine = "mpv";
  /** {profile, level} mpv reported for the playing video track, or null (not Dolby Vision / not known yet). */
  private int[] dolbyVisionProfile;
  /** mpv's video-params (the file's colours) and video-target-params (what is sent to the display), for the HDR row. */
  private volatile Map<String, Object> videoParams, videoTargetParams;

  /** Call before {@link #start()}. */
  void useDolbyVision(boolean umedia) {
    dolbyVisionMode = true;
    engine = umedia ? "umedia" : "mpv";
  }

  /** The receiver being cast to and an optional hint (MKV on Chromecast), shown in the remote. */
  private String castDeviceName;
  private String castHint;
  private final Theme.CircleIconButton fullscreenBtn = new Theme.CircleIconButton(Theme.Icon.FULLSCREEN, "Fullscreen (F)", 40);
  private boolean pipMode;
  private Rectangle prePipBounds;
  private int prePipState;
  private Dimension prePipMinSize;
  private PipGeometry.Corner pipCorner = PipGeometry.Corner.BOTTOM_RIGHT;
  private int pipWidth = PipGeometry.SIZE_MEDIUM;
  private Point pipDragStartScreen;
  private Point pipDragStartWin;
  private boolean pipDragging;
  private boolean pipPointerInside;
  private final Card pipTopCard = new Card(new BorderLayout(8, 0));
  private final Card pipTopRightCard = new Card(new FlowLayout(FlowLayout.RIGHT, 4, 0));
  private final Card pipBottomCard = new Card(new BorderLayout(0, 4));
  private final JLabel pipTitleLabel = new JLabel();
  { pipTitleLabel.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); }
  private final JLabel pipLiveDot = new JLabel("\u25CF LIVE");
  private final Theme.PillButton pipSizeBtn = new Theme.PillButton("M", Theme.PillButton.Style.GLASS).compact();
  private final Theme.CircleIconButton pipPlayBtn = new Theme.CircleIconButton(Theme.Icon.PAUSE, "Play / pause (Space)", 34);
  private final GlyphButton pipMuteBtn = new GlyphButton(Glyph.VOLUME, "Mute (M)", 28);
  private final GlyphButton pipBackBtn = new GlyphButton(Glyph.BACK10, "Back 10 s (\u2190)", 28);
  private final GlyphButton pipFwdBtn = new GlyphButton(Glyph.FWD10, "Forward 10 s (\u2192)", 28);
  private final GlyphButton pipCornerBtn = new GlyphButton(Glyph.PIP_CORNER, "Snap to next corner", 28);
  private final GlyphButton pipExitBtn = new GlyphButton(Glyph.PIP_EXIT, "Return to full player (P)", 28);
  private final GlyphButton pipRestoreTopBtn = new GlyphButton(Glyph.PIP_EXIT, "Return to full player (P)", 26);
  private final GlyphButton pipCloseTopBtn = new GlyphButton(Glyph.CLOSE, "Close player", 26);
  private final JLabel pipTimeLabel = new JLabel("0:00");
  private final MiniSeekBar pipSeekBar = new MiniSeekBar();
  private final Theme.PillButton speedChipBtn = new Theme.PillButton("1\u00D7", Theme.PillButton.Style.GLASS).compact();
  private final JComponent vlcBadge = Theme.badge("VLC", Theme.alpha(Theme.GOLD, 52), Theme.GOLD_BRIGHT);
  private final VolumeBar volumeBar = new VolumeBar();
  private final SeekBar seekBar = new SeekBar();
  private final JLabel elapsedLabel = new JLabel("0:00");
  private final JLabel remainingLabel = new JLabel("--:--");
  /** Right-hand time shows the time left ("-12:34"); clicking it switches to the total duration. */
  private boolean showRemaining = true;
  private final JPanel seekRow = new JPanel(new BorderLayout(12, 0));
  private final Theme.PillButton liveJumpBtn = new Theme.PillButton("\u25CF  LIVE", Theme.PillButton.Style.GLASS).compact();
  private final Theme.PillButton channelsBtn = new Theme.PillButton("Channels", Theme.PillButton.Style.GLASS).compact();
  private final Theme.PillButton prevChBtn = new Theme.PillButton("\u2039 CH", Theme.PillButton.Style.GLASS).compact();
  private final Theme.PillButton nextChBtn = new Theme.PillButton("CH \u203A", Theme.PillButton.Style.GLASS).compact();
  private final JComponent bufferingBadge = Theme.badge("Buffering", Theme.alpha(Theme.GOLD, 46), Theme.GOLD_BRIGHT);
  private final Theme.PillButton skipIntroBtn = new Theme.PillButton("Skip Intro", Theme.PillButton.Style.WHITE);
  private final JLabel speedLabel = new JLabel();
  private final JLabel subDelayLabel = new JLabel();
  private final JLabel audioDelayLabel = new JLabel();

  // stream-info widgets (rebuilt in place)
  private final SignalBars bigBars = new SignalBars(36);
  private final JLabel healthWord = new JLabel(" ");
  private final JLabel healthNote = new JLabel(" ");
  private final JPanel statsGrid = new JPanel(new GridBagLayout());
  private final JProgressBar torrentProgress = new JProgressBar(0, 1000);

  private boolean fullscreen;
  private Rectangle windowedBounds;
  private int windowedState;
  private final Timer chromeTimer;
  private final Timer pointerTimer;
  private Point lastPolledPointer;
  private long lastActivity = System.currentTimeMillis();
  private final Timer uiTimer;

  // ---- floating chrome: the controls live in a shaped, borderless window stacked over the video (lightweight
  // Swing can't paint over mpv's native window). Only the cards' outlines are part of the window shape, so clicks
  // anywhere else reach the video. Without shaped-window support (or with player.overlay=false) they dock around it.
  private final boolean floating;
  /** Cards are drawn see-through (needs per-pixel translucency, i.e. a compositor); otherwise solid. */
  private final boolean translucent;
  /**
   * "Translucent" on GNU/Linux, BSD and Hurd (X11 and Wayland, Java runs on X11 / XWayland): frosted glass like
   * Plasma's panel. The cards stay solid, the whole controls window gets a uniform opacity (_NET_WM_WINDOW_OPACITY,
   * which the compositor applies) and KWin blurs what is behind the cards (_KDE_NET_WM_BLUR_BEHIND_REGION). A
   * per-pixel translucent (ARGB) window, the Windows / macOS way, isn't shown over mpv by KWin on X11 or Wayland.
   */
  private final boolean glass;
  /**
   * "Translucent" on GNU/Linux, BSD and Hurd, the Konsole way: a per-pixel translucent (ARGB) window, see-through card
   * backgrounds with solid text, and KWin's blur behind the cards. Unshaped: an ARGB window that is also XShape'd
   * (the cards' outline) was never shown by KWin over the video, on X11 or Wayland. Covering the whole video, it
   * hands the clicks, moves and wheel that land beside the cards on to the video ([videoMouse]).
   * {@code -Dcosmistream.hud=glass} picks [glass] instead.
   */
  private final boolean argbUnshaped;
  /** The video's mouse handling (activity, double-click fullscreen, wheel volume), shared with [argbUnshaped]. */
  private MouseAdapter videoMouse;
  /**
   * Native Wayland mpv inside the player ({@link WaylandVideoPlacer}): the compositor that places mpv's window over
   * the video area ("kwin", "hyprland", "sway"), or null when mpv has its own window (or is embedded on X11).
   */
  private String waylandPlacerBackend;
  private WaylandVideoPlacer waylandPlacer;
  private java.awt.event.ComponentListener waylandAreaFollower;
  private final Timer waylandAreaTimer = new Timer(120, e -> updateWaylandPlacer());

  /** The RepaintManager before [FullLayerRepaints] was installed for [argbUnshaped]; restored on detach. */
  private RepaintManager previousRepaintManager;

  /**
   * [argbUnshaped], opt-in ({@code -Dcosmistream.hud.fullrepaint=true}) while it is being tried: every repaint inside
   * the controls window repaints the whole controls layer. Under XWayland a small repaint of a per-pixel translucent
   * window (the clock, the seek bar) left the rest of it transparent: the bottom bar flickered empty. Repainting from
   * the window's root pane instead turned the whole window black, so the layer (as the 1 Hz repaint does) it is.
   */
  private static final class FullLayerRepaints extends RepaintManager {
    final JWindow window;
    final JComponent layer;

    FullLayerRepaints(JWindow window, JComponent layer) { this.window = window; this.layer = layer; }

    @Override public void addDirtyRegion(JComponent c, int x, int y, int w, int h) {
      if (c != null && c != layer && layer.getWidth() > 0 && SwingUtilities.isDescendingFrom(c, layer)) {
        super.addDirtyRegion(layer, 0, 0, layer.getWidth(), layer.getHeight());
        return;
      }
      super.addDirtyRegion(c, x, y, w, h);
    }
  }
  private static final float GLASS_OPACITY = 0.82f;
  /** The blur region last set on the controls window ("" for none), so xprop only runs when it changes. */
  private String glassBlurRegion = "";
  private Long glassWindowId;
  private static final java.util.concurrent.ExecutorService GLASS_XPROP =
      java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "player-glass-xprop");
        t.setDaemon(true);
        return t;
      });
  private JWindow chromeWindow;
  private final ChromeLayer chromeLayer = new ChromeLayer();
  private final Card topLeft = new Card(new BorderLayout(12, 0));
  /** Stream / Watch Together / Channels / Quality: sits in the bottom bar's right group, left of the tools. */
  private final JPanel streamActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
  private final Card loadingCard = new Card(new BorderLayout(16, 0));
  private final Spinner spinner = new Spinner();
  private final JLabel loadingTitle = new JLabel(" ");
  { loadingTitle.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); } // a title, never translated
  private final JLabel loadingStatus = new JLabel(" ");
  /** Full-stage cosmic cinema opening animation shown from play-press until the first frame is ready. */
  private CosmicOpeningStage openingStage;
  /** Age rating shown under the title for a few seconds when playback starts (red bar, "TV-MA", its meaning). */
  private final RatingCard ratingCard = new RatingCard();
  private boolean ratingRequested;
  private boolean chromeShown = true;
  /** The chrome window is hidden while the app window is inactive or minimized (it must not float over other apps). */
  private boolean chromeSuspended;
  private java.awt.event.AWTEventListener activityHook;
  private java.awt.event.ComponentListener chromeFollower;
  private java.awt.event.WindowAdapter frameWatcher;
  private Thread statsThread;

  /**
   * @param torrent optional torrent stream behind {@code url}: its stats feed the health panel and it is
   *                closed when playback ends
   */
  PlayerOverlay(JFrame frame, Properties prefs, String title, String subtitle, String url,
                TorrentStreamer.Stream torrent, Runnable onBack) {
    this(frame, prefs, title, subtitle, Source.of(url), torrent, null, onBack);
  }

  /**
   * @param source  what to play (URL plus per-playback mpv properties and external subtitles)
   * @param ctx     optional playback context (progress reporting, fallbacks, quality, up next); may be null
   */
  PlayerOverlay(JFrame frame, Properties prefs, String title, String subtitle, Source source,
                TorrentStreamer.Stream torrent, Context ctx, Runnable onBack) {
    this.frame = frame;
    this.prefs = prefs;
    this.title = title == null || title.isBlank() ? "CosmiStream" : title;
    this.subtitle = subtitle;
    this.source = source;
    this.torrent = torrent;
    this.ctx = ctx;
    this.onBack = onBack;
    GraphicsDevice gd = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
    boolean wantOverlay = !"false".equalsIgnoreCase(prefs.getProperty("player.overlay", "true"));
    this.floating = wantOverlay && !GraphicsEnvironment.isHeadless()
        && gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT);
    // Solid cards by default: the per-pixel translucent (ARGB) chrome window painted fine on the Java side but was not
    // shown on screen under X11/KWin with embedded mpv, so the HUD looked missing. Translucency stays an opt-in.
    boolean wantTranslucent = floating && "translucent".equalsIgnoreCase(prefs.getProperty("player.overlay.style", ""));
    boolean x11 = Platform.isUnixDesktop();
    boolean perPixel = gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
    boolean preferGlass = "glass".equalsIgnoreCase(System.getProperty("cosmistream.hud", ""));
    this.translucent = wantTranslucent && perPixel && !(x11 && preferGlass);
    this.argbUnshaped = translucent && x11;
    this.glass = wantTranslucent && !translucent && x11
        && gd.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.TRANSLUCENT);
    // Lightweight popups/tooltips would be hidden behind the native video window.
    JPopupMenu.setDefaultLightWeightPopupEnabled(false);
    ToolTipManager.sharedInstance().setLightWeightPopupEnabled(false);

    setLayout(new BorderLayout());
    setBackground(Color.BLACK);
    setFocusable(true);
    buildTopBar();
    buildStage();
    buildControls();
    buildSidePanel();
    installKeys();
    refreshAll();

    chromeTimer = new Timer(500, e -> autoHideChrome());
    // Embedded mpv (--wid) on X11 can swallow pointer MotionNotify on its child window even with --input-cursor=no,
    // so videoCanvas's MouseMotionListener stops firing once the HUD hides. Polling the screen pointer via MouseInfo
    // (XQueryPointer) reliably wakes the HUD whenever the user moves the mouse over the player window.
    pointerTimer = new Timer(100, e -> pollPointer());
    uiTimer = new Timer(1000, e -> {
      if (torrent == null && "stream".equals(sideView)) refreshStreamPanel();
      tickContext();
      updateUpNext(true);
      if ("toast".equals(skipBarMode) && System.currentTimeMillis() > skipToastUntil) hideSkipBar();
    });
  }

  // =====================================================================================
  // Lifecycle
  // =====================================================================================

  private java.awt.event.WindowStateListener minimizeListener;
  private boolean pausedByMinimize;

  /** Starts mpv. Call after this panel is in the (visible) frame, on the EDT. */
  void start() {
    PlayerOverlay previous;
    synchronized (PlayerOverlay.class) {
      previous = current;
      current = this;
      installShutdownHook();
    }
    if (previous != null && previous != this) previous.stop();
    minimizeListener = e -> {
      if (!Boolean.parseBoolean(prefs.getProperty("player.pauseOnMinimize", "false"))) return;
      if (mpv == null || stopped) return;
      boolean iconified = (e.getNewState() & java.awt.Frame.ICONIFIED) != 0;
      if (iconified && !paused && fileLoaded && !eof) {
        pausedByMinimize = true;
        mpv.setProperty("pause", true);
      } else if (!iconified && pausedByMinimize && paused) {
        pausedByMinimize = false;
        mpv.setProperty("pause", false);
      }
    };
    frame.addWindowStateListener(minimizeListener);
    requestFocusInWindow();
    attachChrome();
    chromeTimer.start();
    pointerTimer.start();
    uiTimer.start();
    if (torrent != null) startStatsPoller();
    setStatus("Opening stream\u2026");
    if (Boolean.parseBoolean(prefs.getProperty("wt.autojoin", "false"))) {
      String srv = prefs.getProperty("wt.server", "syncplay.pl:8999").trim();
      String rm = prefs.getProperty("wt.room", "").trim();
      String usr = prefs.getProperty("wt.user", System.getProperty("user.name", "CosmiStream")).trim();
      String pw = prefs.getProperty("wt.pass", "");
      if (!srv.isEmpty() && !rm.isEmpty() && !usr.isEmpty()) {
        joinWatchTogether(srv, rm, usr, pw);
      }
    }
    // Run after layout so the canvas has its native window.
    SwingUtilities.invokeLater(() -> {
      if (stopped) return;
      // The VLC engine is controlled over a Unix socket (rc-unix), which VLC doesn't offer on Windows.
      boolean preferVlc = !Platform.isWindows() && "vlc".equalsIgnoreCase(prefs.getProperty("player.engine", "mpv"));
      String windowMode = prefs.getProperty("player.windowMode", "");
      if (windowMode.isBlank()) {
        windowMode = "false".equalsIgnoreCase(prefs.getProperty("player.embedded", "true")) ? "window" : "embedded";
      }
      boolean preferWayland = !preferVlc && "wayland".equalsIgnoreCase(windowMode) && EmbeddedMpv.isWaylandAvailable();
      boolean allowEmbed = !preferVlc && "embedded".equalsIgnoreCase(windowMode);
      Long wid = allowEmbed ? EmbeddedMpv.x11WindowId(videoCanvas) : null;
      // Settings → Player → HDR Negotiation Policy (hdr.policy; older builds read player.hdrPolicy).
      String hdrPolicy = prefs.getProperty("hdr.policy", prefs.getProperty("player.hdrPolicy", "AUTO")).toUpperCase(Locale.ROOT);
      boolean forceSdr = hdrPolicy.equals("FORCE_SDR") || hdrPolicy.equals("SDR_TONEMAP");
      boolean waylandHdr = !forceSdr;
      hdrHinted = preferWayland && !allowEmbed;
      embedded = wid != null;
      // Native Wayland mpv (HDR / VRR) inside the player where the compositor can place its window over the video.
      waylandPlacerBackend = preferWayland && wid == null && floating ? WaylandVideoPlacer.backend() : null;
      if (!embedded && waylandPlacerBackend == null) showRemotePanel();
      Listener listener = new Listener();
      Source first = source;
      Map<String, String> props = propsFor(first);
      // With a context, a failed load must not end mpv (idle=once would): the context retries another way.
      // ytdl=no: a failed URL must not be handed to youtube-dl (its command line would expose an api_key).
      List<String> extra = new ArrayList<>();
      // Settings → Subtitles → Preferred Audio Languages: mpv picks the first matching audio track. Tracks are
      // tagged with 3- or 2-letter codes, so both are given ("tur,tr").
      String audioPref = prefs == null ? "" : prefs.getProperty("audio.languages", "").trim();
      if (!audioPref.isEmpty()) {
        java.util.LinkedHashSet<String> codes = new java.util.LinkedHashSet<>();
        for (String c : audioPref.split("[,\\s]+")) {
          if (c.isBlank()) continue;
          codes.add(c);
          String two = LanguageNames.twoLetter(c);
          if (two != null) codes.add(two);
        }
        extra.add("--alang=" + String.join(",", codes));
      }
      // Settings → Subtitles → Preferred Languages, when subtitles load by themselves: mpv picks the file's own
      // subtitle track in the first of them (never one in the audio's language: subs-with-matching-audio is off).
      String slang = subtitleLanguageCodes(prefs);
      if (!slang.isEmpty()) extra.add("--slang=" + slang);
      if (ctx != null) {
        extra.add("--idle=yes");
        extra.add("--ytdl=no");
      }
      if (waylandPlacerBackend != null) {
        // mpv's window sits inside the player: no border, and its mouse and keys go to CosmiStream (over IPC), as
        // if the video were the player's own (it may have the keyboard focus on compositors that don't hand it back).
        extra.add("--no-border");
        // The window takes exactly the player's video area (mpv letterboxes inside it), and stays where it is put.
        extra.add("--no-keepaspect-window");
        extra.add("--auto-window-resize=no");
        extra.add("--no-window-dragging");
        extra.add("--no-input-default-bindings");
        extra.add("--cursor-autohide=1000");
        Path conf = waylandInputConf();
        if (conf != null) extra.add("--input-conf=" + conf);
      }
      switch (hdrPolicy) {
        case "FORCE_SDR", "SDR_TONEMAP" -> {
          // Always tone-map HDR down to an SDR (BT.709 / BT.1886) target, never hint HDR to the display.
          extra.add("--target-colorspace-hint=no");
          extra.add("--target-prim=bt.709");
          extra.add("--target-trc=bt.1886");
          extra.add("--tone-mapping=bt.2446a");
        }
        case "TONE_MAP" -> {
          // HDR10 fallback: tone-map with measured scene peaks instead of relying on display metadata.
          extra.add("--tone-mapping=bt.2446a");
          extra.add("--hdr-compute-peak=yes");
        }
        case "PASSTHROUGH" -> extra.add("--target-colorspace-hint=yes");
        default -> {}
      }
      if (dolbyVisionMode) {
        // Dolby Vision / HDR10+ in the app's own player: libplacebo reads the DoVi RPU and HDR10+ dynamic metadata.
        extra.add("--vo=gpu-next"); // mpv < 0.41 defaulted to vo=gpu, which ignores Dolby Vision metadata
        extra.add("--hdr-compute-peak=yes"); // per-frame peak detection: dynamic tone mapping
      }
      // Surround sound vs stereo downmix
      boolean surround = !"false".equalsIgnoreCase(prefs.getProperty("player.surroundSound", "true"));
      extra.add(surround ? "--audio-channels=auto-safe" : "--audio-channels=stereo");
      spdif = passthroughRefused ? "" : spdifCodecs(prefs);
      if (!spdif.isEmpty()) extra.add("--audio-spdif=" + spdif);
      // Hardware-accelerated decoding (also respects Streaming -> Transcode profile & VapourSynth copy mode)
      boolean hwdecOn = !"false".equalsIgnoreCase(prefs.getProperty("player.hwdec", "true"));
      String transcode = prefs.getProperty("streaming.transcodeProfile", "Disabled");
      boolean vsEnabled = Boolean.parseBoolean(prefs.getProperty("player.vapoursynth.enabled", "false"));
      String vsPathStr = prefs.getProperty("player.vapoursynth.script", "").trim();
      String vsOpt = null;
      if (vsEnabled && !vsPathStr.isEmpty()) {
        int vsBuf = 4;
        try { vsBuf = Integer.parseInt(prefs.getProperty("player.vapoursynth.bufferedFrames", "4")); }
        catch (NumberFormatException ignored) {}
        String vsConc = prefs.getProperty("player.vapoursynth.concurrentFrames", "auto");
        vsOpt = MpvShaders.vapourSynthMpvOption(java.nio.file.Path.of(vsPathStr), vsBuf, vsConc);
      }
      // Windows: NVIDIA RTX / Intel Video Super Resolution through the Direct3D 11 video processor (D3D11 frames).
      String vsrMode = Platform.isWindows() && !Libre.ENABLED ? prefs.getProperty("player.vsr", "Off") : "Off";
      String vsrScale = "1.5x".equals(prefs.getProperty("player.vsr.scale", "2x")) ? "1.5" : "2";
      String rtxOpt = switch (vsrMode) {
        case "NVIDIA RTX" -> "--vf-append=d3d11vpp=scaling-mode=nvidia:scale=" + vsrScale;
        case "Intel" -> "--vf-append=d3d11vpp=scaling-mode=intel:scale=" + vsrScale;
        default -> null;
      };
      if (rtxOpt != null && vsOpt == null && hwdecOn && !"Software (CPU)".equalsIgnoreCase(transcode)) {
        extra.add("--hwdec=d3d11va");
      } else if (!hwdecOn || "Software (CPU)".equalsIgnoreCase(transcode)) {
        rtxOpt = null; // d3d11vpp works on hardware-decoded frames only
        extra.add("--hwdec=no");
      } else if (vsOpt != null) {
        rtxOpt = null; // VapourSynth wants copied-back frames
        // VapourSynth filters (including NVIDIA Maxine RTX VSR) require CPU/CUDA copy-back hwdec.
        extra.add("--hwdec=auto-copy");
      } else if ("VAAPI (Intel/AMD)".equalsIgnoreCase(transcode)) {
        extra.add("--hwdec=vaapi-copy");
      } else if ("NVENC (NVIDIA)".equalsIgnoreCase(transcode)) {
        extra.add("--hwdec=nvdec-copy");
      } else {
        extra.add("--hwdec=auto-safe");
      }
      // Demuxer cache tuned to Streaming -> Cache size
      String cacheLbl = prefs.getProperty("streaming.cacheSize", "10 GiB");
      long cacheBytes = TorrentStreamer.parseCacheBytes(cacheLbl);
      if (cacheBytes == 0L) {
        extra.add("--demuxer-max-bytes=32MiB");
        extra.add("--demuxer-max-back-bytes=16MiB");
      } else if (cacheBytes >= 20L * 1024 * 1024 * 1024) {
        extra.add("--demuxer-max-bytes=200MiB");
        extra.add("--demuxer-max-back-bytes=50MiB");
      }
      // Upscaling & GLSL Shaders preset (NVIDIA NIS / ArtCNN, Sony Reality Creation style, AMD CAS, Anime4K, FSRCNNX)
      extra.addAll(MpvShaders.mpvOptions(CosmiStream.CONFIG_DIR, prefs.getProperty("player.shaderPreset", "off")));
      // Optional Custom VapourSynth / NVIDIA RTX VSR (.vpy) filter script
      if (vsOpt != null) extra.add(vsOpt);
      if (rtxOpt != null) extra.add(rtxOpt);
      Thread t = new Thread(() -> {
        if (preferVlc) { // Settings -> Player: Built-in (VLC); VLC plays in its own window
          triedVlcFallback = true; // VLC is the chosen engine, not a fallback to try later
          try {
            EmbeddedMpv vlc = EmbeddedMpv.startVlc(first.url(), title, listener, false, props);
            SwingUtilities.invokeLater(() -> {
              if (stopped) {
                vlc.close();
                return;
              }
              mpv = vlc;
              setStatus("Playing with VLC\u2026");
              applyInitialSettings();
            });
          } catch (IOException | RuntimeException vlcEx) {
            String vMsg = vlcEx.getMessage() != null ? vlcEx.getMessage() : vlcEx.toString();
            SwingUtilities.invokeLater(() -> failAndGoBack("VLC not available",
                "VLC could not be started (" + vMsg + ").\n\nInstall VLC, or choose Built-in (mpv) in "
                    + "Settings \u2192 Player."));
          }
          return;
        }
        try {
          EmbeddedMpv m;
          boolean usedWaylandFallback = false;
          try {
            if ("mpv".equals(engine)) {
              m = EmbeddedMpv.start(first.url(), wid, preferWayland, waylandHdr, title, listener, extra, props);
            } else {
              try {
                m = EmbeddedMpv.start(engine, first.url(), wid, preferWayland, waylandHdr, title, listener, extra, props);
              } catch (IOException | RuntimeException engineEx) {
                // UMedia missing / failed: the same stream in mpv's Dolby Vision mode.
                System.err.println("CosmiStream: " + engine + " didn't start (" + engineEx.getMessage() + "), using mpv");
                engine = "mpv";
                m = EmbeddedMpv.start(first.url(), wid, preferWayland, waylandHdr, title, listener, extra, props);
              }
            }
          } catch (IOException | RuntimeException embedEx) {
            // If X11/XWayland embedding failed on a Wayland session, fall back to native Wayland mpv before VLC.
            if (wid != null && !(embedEx instanceof EmbeddedMpv.MpvMissingException) && EmbeddedMpv.isWaylandAvailable()) {
              m = EmbeddedMpv.start(first.url(), null, true, waylandHdr, title, listener, extra, props);
              usedWaylandFallback = true;
            } else {
              throw embedEx;
            }
          }
          EmbeddedMpv started = m;
          boolean waylandFallback = usedWaylandFallback;
          SwingUtilities.invokeLater(() -> {
            if (stopped) {
              started.close();
              return;
            }
            mpv = started;
            started.onAudioRefused(() -> SwingUtilities.invokeLater(this::dropPassthrough));
            if (waylandFallback && embedded) {
              embedded = false;
              showRemotePanel();
            }
            if (waylandPlacerBackend != null && !started.isVlc()) startWaylandPlacer(started);
            applyInitialSettings();
          });
        } catch (IOException | RuntimeException mpvEx) {
          // Automatic fallback to system VLC / libVLC when mpv is missing or fails to start.
          triedVlcFallback = true;
          try {
            EmbeddedMpv vlc = EmbeddedMpv.startVlc(first.url(), title, listener, false, props);
            SwingUtilities.invokeLater(() -> {
              if (stopped) {
                vlc.close();
                return;
              }
              mpv = vlc;
              if (embedded) {
                embedded = false;
                showRemotePanel();
              }
              setStatus("Playing with VLC (fallback)\u2026");
              applyInitialSettings();
            });
          } catch (IOException | RuntimeException vlcEx) {
            if (mpvEx instanceof EmbeddedMpv.MpvMissingException) {
              SwingUtilities.invokeLater(() -> failAndGoBack("mpv / VLC not found",
                  "CosmiStream plays streams with mpv (or VLC as a fallback), but neither was found.\n\n"
                      + Platform.mpvInstallHint() + ", then try again."));
            } else {
              String msg = mpvEx.getMessage() != null ? mpvEx.getMessage() : mpvEx.toString();
              String vMsg = vlcEx.getMessage() != null ? vlcEx.getMessage() : vlcEx.toString();
              SwingUtilities.invokeLater(() -> failAndGoBack("Playback failed",
                  "Could not start mpv (" + msg + ") or VLC fallback (" + vMsg + ")."));
            }
          }
        }
      }, "cosmistream-mpv-start");
      t.setDaemon(true);
      t.start();
    });
  }

  /** mpv properties for {@code s}: its own, a reset for those the previous source set, and the start position. */
  private Map<String, String> propsFor(Source s) {
    Map<String, String> props = new java.util.LinkedHashMap<>();
    for (String k : sourceProps) {
      if (!s.props().containsKey(k)) props.put(k, k.equals("aid") || k.equals("sid") || k.equals("vid") ? "auto" : "");
    }
    props.putAll(s.props());
    sourceProps.clear();
    sourceProps.addAll(s.props().keySet());
    props.put("start", s.start() > 0.5 ? String.format(Locale.ROOT, "+%.3f", s.start()) : "none");
    return props;
  }

  /** Loads {@code s} into the running mpv (fallbacks, quality changes). */
  private void loadSource(Source s) {
    if (stopped || mpv == null) return;
    rememberSubDelay(); // the file being replaced
    source = s;
    fileLoaded = false;
    eof = false;
    pos = s.start() > 0 ? s.start() : Double.NaN;
    for (Map.Entry<String, String> e : propsFor(s).entrySet()) mpv.setLoadProperty(e.getKey(), e.getValue());
    mpv.command("loadfile", EmbeddedMpv.target(s.url()), "replace");
    refreshAll();
  }

  /** After a file loaded: external subtitles, then tell the context. */
  /** The output can't play the bitstream (Bluetooth, speakers): mpv decodes instead, for as long as this player lives. */
  private void dropPassthrough() {
    if (spdif.isEmpty() || mpv == null || mpv.isVlc()) return;
    spdif = "";
    mpv.setPropertyString("audio-spdif", "");
    boolean known = passthroughRefused;
    passthroughRefused = true;
    if (!known) mpv.showText(I18n.display("This audio output can't do passthrough: playing decoded sound"), 5000);
  }

  private void onFileLoaded() {
    // This file's name (for the subtitle search and the remembered delay), and its remembered subtitle delay.
    playingFileName = null;
    subtitleMedia();
    subDelayTouched = false;
    restoreSubDelay();
    if (mpv != null) {
      for (ExternalSub sub : source.subs()) {
        mpv.command("sub-add", sub.url(), sub.select() ? "select" : "auto",
            sub.title() == null ? "" : sub.title(), sub.lang() == null ? "" : sub.lang());
      }
    }
    if (ctx != null) {
      lastProgressReport = System.currentTimeMillis();
      ctx.onLoaded(source);
    }
    scrobble(paused ? "pause" : "start");
    if (source.start() > 5 && mpv != null) {
      long s = (long) source.start();
      String at = s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
          : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
      mpv.showText(I18n.display("Resumed at %s · Home to start over").replace("%s", at), 4000);
    }
    requestOnlineSubtitles();
    requestAgeRating();
    if (ctx != null) {
      ctx.skipSegments(list -> {
        if (stopped) return;
        skipSegments = list == null ? List.of() : List.copyOf(list);
        seekBar.repaint();
      });
    }
  }

  /** Looks the age rating up once per playback and shows it for 7 s (floating chrome only). */
  private void requestAgeRating() {
    Services svc = services;
    Media md = media();
    if (!floating || ratingRequested || svc == null || md == null || md.imdbId() == null) return;
    ratingRequested = true;
    Thread t = new Thread(() -> {
      String rating = svc.ageRating(md);
      if (rating == null || rating.isBlank()) return;
      SwingUtilities.invokeLater(() -> {
        if (stopped) return;
        ratingCard.set(rating, ratingMeaning(rating));
        ratingCard.setVisible(true);
        chromeLayer.relayout();
        Timer hide = new Timer(7000, e -> {
          ratingCard.setVisible(false);
          chromeLayer.relayout();
        });
        hide.setRepeats(false);
        hide.start();
      });
    }, "cosmistream-age-rating");
    t.setDaemon(true);
    t.start();
  }

  /** Plain-words meaning of the US TV and film ratings (others are shown without one). */
  static String ratingMeaning(String rating) {
    return switch (rating.trim().toUpperCase(Locale.ROOT)) {
      case "TV-Y" -> "Suitable for all children";
      case "TV-Y7", "TV-Y7-FV" -> "For children 7 and older";
      case "TV-G", "G" -> "General audiences";
      case "TV-PG", "PG" -> "Parental guidance suggested";
      case "TV-14" -> "Parents strongly cautioned \u00B7 14+";
      case "PG-13" -> "Parents strongly cautioned \u00B7 13+";
      case "TV-MA" -> "Mature audiences only";
      case "R" -> "Restricted \u00B7 under 17 with a parent";
      case "NC-17" -> "Adults only";
      default -> null;
    };
  }

  // ---------------------------------------------------------------- skip segments (SponsorBlock)

  /** A segment's end; "until the end" segments (credits) end at the duration, NaN while that's unknown. */
  private double segEnd(SkipSegment sg) {
    if (!Double.isInfinite(sg.end())) return sg.end();
    return duration > 0 ? duration : Double.NaN;
  }

  private void checkSegments() {
    if (!fileLoaded || Double.isNaN(pos) || skipSegments.isEmpty() || seekBar.dragging) return;
    SkipSegment inside = null;
    for (SkipSegment sg : skipSegments) {
      double end = segEnd(sg);
      if (!Double.isNaN(end) && pos >= sg.start() && pos < end - 0.4) {
        inside = sg;
        break;
      }
    }
    long now = System.currentTimeMillis();
    if (inside != null && inside.auto() && !skipUndone.contains(inside) && seekable
        && !(inside.equals(lastAutoSkip) && now - lastAutoSkipAt < 2500)) {
      SkipSegment sg = inside;
      lastAutoSkip = sg;
      lastAutoSkipAt = now;
      seekTo(segEnd(sg));
      osd("Skipped " + sg.label());
      showSkipBar("toast", "Skipped " + sg.label(), "Undo", () -> {
        skipUndone.add(sg);
        seekTo(sg.start());
        hideSkipBar();
      });
      skipToastUntil = now + 6000;
      return;
    }
    if (inside != null && (!inside.auto() || skipUndone.contains(inside))) {
      SkipSegment sg = inside;
      if (!"toast".equals(skipBarMode) || now > skipToastUntil) {
        showSkipBar("button", sg.label() + "  \u00B7  " + fmt(segEnd(sg) - sg.start()), "Skip " + sg.label(), () -> {
          seekTo(segEnd(sg));
          hideSkipBar();
        });
      }
    } else if ("button".equals(skipBarMode)) {
      hideSkipBar();
    }
  }

  private void showSkipBar(String mode, String text, String button, Runnable action) {
    boolean same = mode.equals(skipBarMode) && I18n.display(text).equals(skipBarText.getText());
    skipBarMode = mode;
    skipBarAction = action;
    if (same) return;
    skipBarText.setText(text);
    skipBarBtn.setText(button);
    skipBar.setVisible(true);
    revalidate();
    repaint();
    chromeLayer.relayout();
  }

  private void hideSkipBar() {
    if (skipBarMode == null) return;
    skipBarMode = null;
    skipBarAction = null;
    skipBar.setVisible(false);
    revalidate();
    repaint();
    chromeLayer.relayout();
  }

  private Media media() { return ctx == null ? null : ctx.media(); }

  private double progressPercent() {
    if (!(duration > 0) || Double.isNaN(pos)) return 0;
    return Math.max(0, Math.min(100, pos / duration * 100.0));
  }

  /** Sends a scrobble action once per state change (start / pause / stop). */
  private void scrobble(String action) {
    Services svc = services;
    Media m = media();
    if (svc == null || m == null || !fileLoaded && !"stop".equals(action)) return;
    if (action.equals(scrobbleState)) return;
    if ("stop".equals(action) && scrobbleState == null) return;
    scrobbleState = action;
    try {
      svc.scrobble(action, m, eof ? 100 : progressPercent());
    } catch (RuntimeException ex) {
      ex.printStackTrace();
    }
  }

  // ---------------------------------------------------------------- online subtitles

  /** The playing file's name for the subtitle search ("Movie.2019.1080p.BluRay.x264-GRP.mkv"), or null. */
  private String playingFileName;

  /**
   * The media as the subtitle search should see it: with the playing file's name and size when they're known
   * (a torrent's file, or the file name in a stream URL), so the add-ons can answer for this very release.
   */
  private Media subtitleMedia() {
    Media m = media();
    if (m == null || m.localFile() != null || m.filename() != null) {
      playingFileName = m == null ? null : m.filename() != null ? m.filename()
          : m.localFile() != null && m.localFile().getFileName() != null ? m.localFile().getFileName().toString() : null;
      return m;
    }
    String name = null;
    long size = 0;
    if (torrent != null) {
      name = torrent.fileName();
      size = torrent.fileSize();
    } else if (source != null && source.url() != null) {
      name = OnlineSubtitles.fileNameOfUrl(source.url());
    }
    playingFileName = name;
    if (name == null) return m;
    return new Media(m.type(), m.imdbId(), m.season(), m.episode(), m.episodeImdbId(), m.title(), null, name, size);
  }

  private void requestOnlineSubtitles() {
    Services svc = services;
    Media m = subtitleMedia();
    if (onlineRequested || svc == null || m == null || !m.subtitlesLookup()) return;
    onlineRequested = true;
    onlineStatus = "Searching\u2026";
    rebuildTracksPanel();
    Thread t = new Thread(() -> {
      List<OnlineSubtitles.Sub> found;
      try {
        found = svc.onlineSubtitles(m);
      } catch (RuntimeException ex) {
        found = List.of();
      }
      List<OnlineSubtitles.Sub> result = found == null ? List.of() : found;
      SwingUtilities.invokeLater(() -> {
        if (stopped) return;
        onlineSubs = result;
        if (!result.isEmpty()) {
          List<String> pref = svc.subtitleLanguages();
          java.util.Iterator<String> first = OnlineSubtitles.grouped(result, pref).keySet().iterator();
          String lang = first.next();
          if (OnlineSubtitles.rank(lang, pref) < pref.size()) onlineExpanded.add(lang);
        }
        onlineStatus = result.isEmpty() ? "none found" : result.size() + " found";
        rebuildTracksPanel();
        maybeAutoLoadOnline();
        if (subtitleMenuWanted) {
          subtitleMenuWanted = false;
          showSubtitleDownloads(castBtn.isShowing() ? castBtn : null, null);
        }
      });
    }, "cosmistream-online-subs");
    t.setDaemon(true);
    t.start();
  }

  /**
   * Loads the best online subtitle in the first preferred language once, unless the stream already has an embedded
   * (or external) subtitle in one of the preferred languages.
   */
  private void maybeAutoLoadOnline() {
    Services svc = services;
    if (onlineAutoDone || svc == null || onlineSubs == null || onlineSubs.isEmpty() || !fileLoaded) return;
    if (!svc.autoLoadSubtitles()) return;
    List<String> pref = svc.subtitleLanguages();
    onlineAutoDone = true;
    for (MpvTracks.Track t : MpvTracks.ofType(tracks, "sub")) {
      if (t.lang() != null && OnlineSubtitles.rank(t.lang(), pref) < pref.size()) return;
    }
    OnlineSubtitles.Sub best = OnlineSubtitles.best(onlineSubs, pref, playingFileName);
    if (best != null) addOnlineSub(best, true);
  }

  private void addOnlineSub(OnlineSubtitles.Sub sub, boolean auto) {
    if (mpv == null) return;
    String name = OnlineSubtitles.languageName(sub.lang());
    if (onlineAdded.contains(sub.url())) {
      for (MpvTracks.Track t : MpvTracks.ofType(tracks, "sub")) {
        if (t.external() && sub.url().equals(t.externalFile())) {
          selectTrack("sub", t.id());
          return;
        }
      }
    }
    onlineAdded.add(sub.url());
    String title = sub.addon() + (sub.title().isBlank() ? "" : " \u00B7 " + sub.title());
    mpv.command("sub-add", sub.url(), "select", title.length() > 80 ? title.substring(0, 80) : title, sub.lang());
    osd((auto ? "Subtitles loaded: " : "Subtitles: ") + name + " (" + sub.addon() + ")");
  }

  private void handleLoadError(String error) {
    if (ctx == null || stopped || handlingLoadError) return;
    handlingLoadError = true;
    loadError = null;
    double at = fileLoaded && !Double.isNaN(pos) ? pos : source.start();
    setStatus("Trying another way to play\u2026");
    ctx.onLoadFailed(source, error, at, next -> {
      handlingLoadError = false;
      if (stopped) return;
      if (next == null) {
        if (!triedVlcFallback && (mpv == null || !mpv.isVlc())) {
          switchToVlcFallback(source, error);
          return;
        }
        String engine = mpv != null && mpv.isVlc() ? "VLC" : "mpv";
        failAndGoBack("Playback failed", "The stream could not be played (" + engine + ": " + error + ").");
      } else {
        osd(next.label() != null ? "Retrying: " + next.label() : "Retrying\u2026");
        loadSource(next);
      }
    });
  }

  /** Closes a failing mpv instance and retries the current source with the VLC / libVLC fallback. */
  private void switchToVlcFallback(Source s, String mpvReason) {
    if (stopped || triedVlcFallback) return;
    triedVlcFallback = true;
    EmbeddedMpv prev = mpv;
    mpv = null;
    if (prev != null) prev.close();
    fileLoaded = false;
    eof = false;
    loadError = null;
    if (embedded) {
      embedded = false;
      showRemotePanel();
    }
    setStatus("mpv failed \u2014 trying VLC fallback\u2026");
    Map<String, String> props = propsFor(s);
    Listener listener = new Listener();
    Thread t = new Thread(() -> {
      try {
        EmbeddedMpv vlc = EmbeddedMpv.startVlc(s.url(), title, listener, false, props);
        SwingUtilities.invokeLater(() -> {
          if (stopped) {
            vlc.close();
            return;
          }
          mpv = vlc;
          applyInitialSettings();
        });
      } catch (IOException | RuntimeException ex) {
        String vMsg = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        String detail = ex instanceof EmbeddedVlc.VlcMissingException
            ? "The stream could not be played (" + mpvReason + ").\n\nThe broadcast or server may be offline, or VLC is not installed for fallback."
            : "The stream could not be played (mpv: " + mpvReason + "; VLC fallback: " + vMsg + ").";
        SwingUtilities.invokeLater(() -> failAndGoBack("Playback failed", detail));
      }
    }, "cosmistream-vlc-fallback");
    t.setDaemon(true);
    t.start();
  }

  private void tickContext() {
    if (ctx == null || stopped || !fileLoaded || paused) return;
    long now = System.currentTimeMillis();
    if (now - lastProgressReport >= 10_000) {
      lastProgressReport = now;
      ctx.onProgress(Double.isNaN(pos) ? 0 : pos, paused, "TimeUpdate");
    }
  }

  private TrackRef trackRef(String type, long id) {
    int ordinal = 0;
    for (MpvTracks.Track t : tracks) {
      if (!t.type().equals(type)) continue;
      if (t.id() == id) return t.external() ? new TrackRef(true, t.externalFile(), -1) : new TrackRef(false, null, ordinal);
      if (!t.external()) ordinal++;
    }
    return null;
  }

  private void pickQuality(Component anchor) {
    if (ctx == null) return;
    List<Object[]> items = new ArrayList<>();
    String cur = ctx.currentQuality();
    for (String q : ctx.qualities()) {
      items.add(new Object[]{q, q.equals(cur) ? "\u2713" : "", (Runnable) () -> {
        if (q.equals(ctx.currentQuality())) return;
        double at = Double.isNaN(pos) ? 0 : pos;
        setStatus("Switching to " + q + "\u2026");
        osd("Quality: " + q);
        ctx.onQuality(q, at, trackRef("audio", aid), trackRef("sub", sid), next -> {
          if (stopped) return;
          if (next != null) loadSource(next);
          qualityBtn.setText("Quality: " + ctx.currentQuality());
        });
      }});
    }
    showGlassMenu(items, null, anchor); // above the button in the bottom bar
  }

  // ---------------------------------------------------------------- share & cast

  private Map<String, String> streamHeaders() { return CastRelay.headersFromMpvProps(source.props()); }

  /**
   * The stream URL as something another device or app can open, or null when it only works inside this player
   * (the loopback torrent server, a local file). A media-server token that travels in a header is moved into
   * {@code api_key} so the copied link still plays.
   */
  private String shareableUrl() {
    String url = source.url();
    if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) return null;
    if (CastRelay.needsRelay(url, Map.of())) return null;
    String token = null;
    for (Map.Entry<String, String> h : streamHeaders().entrySet()) {
      String k = h.getKey().toLowerCase(Locale.ROOT);
      if (k.equals("x-emby-token") || k.equals("x-mediabrowser-token")) token = h.getValue();
      if ((k.equals("authorization") || k.equals("x-emby-authorization")) && token == null) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Token=\"([^\"]+)\"").matcher(h.getValue());
        if (m.find()) token = m.group(1);
      }
    }
    if (token != null && !url.contains("api_key=")) {
      url += (url.contains("?") ? "&" : "?") + "api_key=" + java.net.URLEncoder.encode(token, java.nio.charset.StandardCharsets.UTF_8);
    }
    return url;
  }

  private void showShareCastMenu(Component anchor) {
    List<Object[]> items = new ArrayList<>();
    java.util.function.BiConsumer<String, Runnable> item = (label, action) -> items.add(new Object[]{label, "", action});
    String share = shareableUrl();
    boolean needsHeaders = !streamHeaders().isEmpty();
    if (torrent != null) item.accept("Copy magnet link", () -> copyToClipboard(torrent.magnetUri(), "Magnet link copied"));
    if (share != null) {
      item.accept(needsHeaders ? "Copy download link (includes access key)" : "Copy download link",
          () -> copyToClipboard(share, "Download link copied"));
    }
    if (torrent != null) item.accept("Download with torrent client", () -> openExternally(torrent.magnetUri()));
    else if (share != null && !needsHeaders) item.accept("Download in browser", () -> openExternally(share));
    if (canDownloadVideo()) item.accept("Download video", this::downloadVideo);
    if (canDownloadSubtitles()) item.accept("Download subtitles\u2026", () -> showSubtitleDownloads(anchor, null));
    if (!items.isEmpty()) items.add(null);
    if (castSession != null) {
      item.accept("Cast controls…", () -> showCastControls(null));
      item.accept("Stop casting", this::endCast);
    } else {
      item.accept("Cast to Chromecast…", () -> pickCastDevice(CastDiscovery.Kind.CHROMECAST));
      item.accept("Cast to FCast…", () -> pickCastDevice(CastDiscovery.Kind.FCAST));
    }
    item.accept("Screen mirroring (Miracast)…", this::openScreenMirroring);
    items.add(null);
    item.accept("Open in external player", this::handOffToExternalPlayer);
    showGlassMenu(items, null, anchor); // above the button in the bottom bar
  }

  // ---------------------------------------------------------------- HDR, downloads

  static final String[] HDR_POLICIES = {"AUTO", "PASSTHROUGH", "TONE_MAP", "FORCE_SDR"};

  private static String hdrPolicyOf(Properties prefs) {
    String p = prefs.getProperty("hdr.policy", prefs.getProperty("player.hdrPolicy", "AUTO")).toUpperCase(Locale.ROOT);
    return p.equals("SDR_TONEMAP") ? "FORCE_SDR" : List.of(HDR_POLICIES).contains(p) ? p : "AUTO";
  }

  static String hdrLabel(String policy) {
    return switch (policy) {
      case "PASSTHROUGH" -> "HDR: Always on";
      case "TONE_MAP" -> "HDR: Tone map";
      case "FORCE_SDR" -> "HDR: Off (SDR)";
      default -> "HDR: Auto";
    };
  }

  /**
   * mpv's settings for {@code policy}, all of them every time so that a change leaves nothing of the one before.
   * {@code hinted}: mpv was started telling the display about HDR (native Wayland), which Auto keeps.
   */
  static List<String[]> hdrProperties(String policy, boolean hinted, boolean measurePeak) {
    boolean sdr = policy.equals("FORCE_SDR");
    boolean map = policy.equals("TONE_MAP");
    List<String[]> out = new ArrayList<>();
    out.add(new String[]{"target-colorspace-hint", "no"});
    // "auto" is unknown to mpv before 0.40, whose default is the "no" set above.
    if (!sdr) out.add(new String[]{"target-colorspace-hint", policy.equals("PASSTHROUGH") || hinted ? "yes" : "auto"});
    out.add(new String[]{"target-prim", sdr ? "bt.709" : "auto"});
    out.add(new String[]{"target-trc", sdr ? "bt.1886" : "auto"});
    out.add(new String[]{"tone-mapping", sdr || map ? "bt.2446a" : "auto"});
    out.add(new String[]{"hdr-compute-peak", map || measurePeak ? "yes" : "auto"});
    return out;
  }

  /** HDR can be changed while playing (mpv only). */
  private boolean canChangeHdr() { return mpv != null && !mpv.isVlc(); }

  private void setHdrPolicy(String policy) {
    prefs.setProperty("hdr.policy", policy);
    if (!canChangeHdr()) return;
    for (String[] p : hdrProperties(policy, hdrHinted, dolbyVisionMode)) mpv.setPropertyString(p[0], p[1]);
    osd(I18n.display(hdrLabel(policy)));
    rebuildTracksPanel();
  }

  private void showHdrMenu(Point at, Component above) {
    List<Object[]> items = new ArrayList<>();
    String cur = hdrPolicyOf(prefs);
    for (String p : HDR_POLICIES) {
      items.add(new Object[]{hdrLabel(p), p.equals(cur) ? "\u2713" : "", (Runnable) () -> setHdrPolicy(p)});
    }
    showGlassMenu(items, at, above);
  }

  private boolean canDownloadVideo() {
    if (services == null || (ctx != null && ctx.channelGuide() != null)) return false;
    if (ctx instanceof JellyfinPlayback || ctx instanceof YouTubePlayback) return true;
    if (fileLoaded && !(duration > 0)) return false; // live
    String u = source.url();
    // Also from this computer's own address: some add-ons serve their videos through a small server here.
    return torrent != null || (u != null && u.matches("(?i)https?://.*"));
  }

  private void downloadVideo() {
    Services sv = services;
    if (sv == null) return;
    boolean own = ctx instanceof JellyfinPlayback || ctx instanceof YouTubePlayback;
    if (torrent == null && !own && isPlaylistUrl(source.url())) {
      osd(I18n.display("This stream is a live / adaptive playlist and can't be saved as a file"));
      return;
    }
    String from = torrent != null ? "Torrent" : source.label();
    String said = sv.download(new DownloadRequest(title, from, ctx == null ? null : ctx.media(), ctx, source.url(), streamHeaders(),
        torrent, it -> waitingDownload = it, () -> proxyKept = true));
    if (said != null && mpv != null) mpv.showText(I18n.display(said), 4000);
  }

  /** HLS / DASH: the link is a list of pieces, not the video. */
  static boolean isPlaylistUrl(String url) {
    if (url == null) return false;
    String p = url.split("[?#]", 2)[0].toLowerCase(Locale.ROOT);
    return p.endsWith(".m3u8") || p.endsWith(".m3u") || p.endsWith(".mpd");
  }

  private boolean canDownloadSubtitles() {
    if (services == null || services.downloadFolder() == null) return false;
    Media m = subtitleMedia();
    return (m != null && m.subtitlesLookup()) || playingExternalSub() != null;
  }

  /** The subtitle showing, when it is a file of its own on the web (one inside the video comes with the video). */
  private MpvTracks.Track playingExternalSub() {
    for (MpvTracks.Track t : MpvTracks.ofType(tracks, "sub")) {
      if (t.id() == sid && t.external() && t.externalFile() != null && t.externalFile().matches("(?i)https?://.*")) return t;
    }
    return null;
  }

  /** The subtitles that can be saved: the one showing, then online ones, preferred languages first. */
  private void showSubtitleDownloads(Component anchor, Point at) {
    Services sv = services;
    if (sv == null) return;
    Media m = subtitleMedia();
    if (onlineSubs == null && m != null && m.subtitlesLookup()) {
      subtitleMenuWanted = true;
      requestOnlineSubtitles();
      osd(I18n.display("Searching for subtitles\u2026"));
      return;
    }
    List<Object[]> items = new ArrayList<>();
    MpvTracks.Track now = playingExternalSub();
    if (now != null) {
      items.add(new Object[]{now.label(), "\u2713", (Runnable) () -> saveSubtitle(now.externalFile(), now.lang())});
    }
    if (onlineSubs != null) {
      for (Map.Entry<String, List<OnlineSubtitles.Sub>> g : OnlineSubtitles.grouped(onlineSubs, sv.subtitleLanguages()).entrySet()) {
        int n = 0;
        for (OnlineSubtitles.Sub sub : g.getValue()) {
          if (n == 3 || items.size() >= 12) break;
          if (now != null && sub.url().equals(now.externalFile())) continue;
          n++;
          String name = I18n.display(OnlineSubtitles.languageName(sub.lang()));
          String label = sub.title().isBlank() ? name : name + " \u00B7 " + sub.title();
          items.add(new Object[]{label.length() > 60 ? label.substring(0, 59) + "\u2026" : label, "",
              (Runnable) () -> saveSubtitle(sub.url(), sub.lang())});
        }
      }
    }
    if (items.isEmpty()) {
      osd(I18n.display("No subtitles found"));
      return;
    }
    showGlassMenu(items, at, anchor);
  }

  /** Saves a subtitle next to the downloads, named after the video so that players find it. */
  private void saveSubtitle(String url, String lang) {
    Services sv = services;
    Path dir = sv == null ? null : sv.downloadFolder();
    if (dir == null) return;
    Media m = ctx == null ? null : ctx.media();
    String base = torrent != null ? torrent.fileName().replaceFirst("\\.[A-Za-z0-9]{2,4}$", "")
        : (m != null && m.title() != null ? m.title() : title)
            + (m != null && m.isEpisode() && m.season() != null && m.episode() != null
                ? String.format(Locale.ROOT, " S%02dE%02d", m.season(), m.episode()) : "");
    String code = lang == null || lang.isBlank() ? "" : "." + OnlineSubtitles.normalize(lang);
    Map<String, String> headers = sameHost(url, source.url()) ? streamHeaders() : Map.of();
    Thread t = new Thread(() -> {
      String said;
      try {
        Path saved = SubtitleFiles.save(url, headers, dir, base + code);
        said = I18n.t("Subtitles saved to %s").formatted(saved);
      } catch (IOException | RuntimeException ex) {
        said = I18n.t("Couldn't save the subtitles: %s").formatted(ex.getMessage() != null ? ex.getMessage() : ex.toString());
      }
      String text = said;
      SwingUtilities.invokeLater(() -> { if (!stopped && mpv != null) mpv.showText(text, 4000); });
    }, "cosmistream-save-subtitle");
    t.setDaemon(true);
    t.start();
  }

  private static boolean sameHost(String a, String b) {
    try {
      java.net.URI x = java.net.URI.create(a), y = java.net.URI.create(b);
      return x.getHost() != null && x.getHost().equalsIgnoreCase(y.getHost()) && x.getPort() == y.getPort()
          && x.getScheme().equalsIgnoreCase(y.getScheme());
    } catch (RuntimeException ex) {
      return false;
    }
  }

  private void copyToClipboard(String text, String done) {
    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(text), null);
    osd(I18n.t(done));
  }

  /** Opens a URL / magnet with the system handler (browser, torrent client). */
  private void openExternally(String uri) {
    try {
      if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
        Desktop.getDesktop().browse(java.net.URI.create(uri));
        return;
      }
    } catch (IOException | RuntimeException ignored) {
      // No handler registered through AWT: try xdg-open below.
    }
    if (!Platform.open(uri)) {
      message("No app is set up to open this link.\n\nIt was copied to the clipboard instead.");
      copyToClipboard(uri, "Copied");
    }
  }

  private void message(String text) {
    Dialogs.message(frame, Dialogs.Kind.INFO, null, I18n.t(text));
  }

  /** Stops the embedded player and continues in the external player at the current position. */
  private void handOffToExternalPlayer() {
    Services sv = services;
    if (sv == null) return;
    double at = Double.isNaN(pos) ? source.start() : pos;
    Source s = new Source(source.url(), source.props(), source.subs(), at, source.label());
    TorrentStreamer.Stream t = torrent;
    if (t != null) torrentHandedOff = true; // the external player keeps streaming from it
    String ttl = title;
    goBack();
    sv.openExternal(ttl, s, t);
  }

  private void openScreenMirroring() {
    String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
    try {
      if (os.contains("win")) {
        // The "Cast" / Connect flyout (same as Win+K).
        // By full path: a bare name would also find a planted explorer.exe in the working folder.
        String root = System.getenv("SystemRoot");
        String explorer = root == null || root.isBlank() ? "explorer.exe" : root + "\\explorer.exe";
        new ProcessBuilder(explorer, "ms-settings-connectabledevices:devicediscovery").start();
        return;
      }
      if (os.contains("mac")) {
        message("macOS mirrors over AirPlay, not Miracast:\nopen Control Center → Screen Mirroring and pick your TV.");
        return;
      }
      boolean flatpak = System.getenv("FLATPAK_ID") != null;
      List<List<String>> cands = List.of(List.of("gnome-network-displays"), List.of("flatpak", "run", "org.gnome.NetworkDisplays"));
      for (List<String> c : cands) {
        List<String> cmd = new ArrayList<>(c);
        if (flatpak) { cmd.add(0, "--host"); cmd.add(0, "flatpak-spawn"); }
        try {
          Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
          if (!p.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS) || p.exitValue() == 0) return; // still running = launched
        } catch (IOException ignored) {
          // Not installed: try the next one.
        }
      }
    } catch (IOException | InterruptedException e) {
      if (e instanceof InterruptedException) Thread.currentThread().interrupt();
    }
    message("Miracast mirroring on GNU/Linux needs GNOME Network Displays.\n\nInstall it from Flathub (org.gnome.NetworkDisplays) or your distribution, then try again.");
  }

  /** Device picker: scans the LAN for receivers of {@code kind}; also takes a typed IP address. */
  /** Device picker: scans the LAN for receivers of {@code kind}; also takes a typed IP address. */
  private void pickCastDevice(CastDiscovery.Kind kind) {
    String what = kind == CastDiscovery.Kind.CHROMECAST ? "Chromecast" : "FCast";
    JDialog dlg = new JDialog(frame, I18n.t("Cast to %s").formatted(what), Dialog.ModalityType.MODELESS);
    List<CastDiscovery.Device> devices = new ArrayList<>();
    CastDiscovery.Device[] selected = {null};
    boolean[] scanning = {false};

    // Header: gold TV badge, title, live status line.
    JPanel header = new JPanel(new BorderLayout(14, 0));
    header.setOpaque(false);
    header.add(castBadge(), BorderLayout.WEST);
    JPanel titles = new JPanel();
    titles.setOpaque(false);
    titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
    JLabel title = new JLabel(Theme.plain(I18n.t("Cast to %s").formatted(what)));
    title.setFont(Theme.font(Font.BOLD, 17f));
    title.setForeground(Theme.TEXT);
    JLabel status = new JLabel(I18n.t("Searching your network…"));
    status.setFont(Theme.font(Font.PLAIN, 12.5f));
    status.setForeground(Theme.TEXT_MUTED);
    titles.add(title);
    titles.add(Box.createVerticalStrut(3));
    titles.add(status);
    header.add(titles, BorderLayout.CENTER);

    Theme.ScrollColumn listCol = new Theme.ScrollColumn();
    listCol.setOpaque(false);
    listCol.setBorder(Theme.pad(4, 2, 4, 2));
    JScrollPane sp = Theme.modernScroll(listCol, false);
    sp.setPreferredSize(new Dimension(Theme.s(420), Theme.s(230)));
    sp.setBorder(BorderFactory.createEmptyBorder());
    sp.setOpaque(false);
    sp.getViewport().setOpaque(false);

    Theme.PillButton castGo = new Theme.PillButton(I18n.t("Start casting"), Theme.PillButton.Style.PRIMARY_GOLD).compact();
    castGo.setEnabled(false);
    Runnable go = () -> {
      CastDiscovery.Device d = selected[0];
      if (d == null) return;
      dlg.dispose();
      startCast(d);
    };
    castGo.addActionListener(e -> go.run());

    Runnable[] render = new Runnable[1];
    render[0] = () -> {
      listCol.removeAll();
      if (devices.isEmpty()) {
        JPanel empty = new JPanel();
        empty.setOpaque(false);
        empty.setLayout(new BoxLayout(empty, BoxLayout.Y_AXIS));
        empty.setBorder(Theme.pad(34, 10, 20, 10));
        JComponent tv = Theme.iconLabel(Theme.Icon.TV, 34, Theme.alpha(Theme.TEXT_MUTED, 150));
        tv.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel msg = new JLabel(scanning[0] ? I18n.t("Looking for receivers on this Wi-Fi…")
            : I18n.t("No %s receivers found. Same Wi-Fi? Or enter the IP address.").formatted(what));
        msg.setFont(Theme.font(Font.PLAIN, 13f));
        msg.setForeground(Theme.TEXT_MUTED);
        msg.setAlignmentX(Component.CENTER_ALIGNMENT);
        empty.add(tv);
        empty.add(Box.createVerticalStrut(12));
        empty.add(msg);
        listCol.add(empty);
      }
      for (CastDiscovery.Device d : devices) {
        boolean sel = d.equals(selected[0]);
        Color fill = sel ? Theme.alpha(Theme.GOLD, 30) : Theme.SURFACE_ALT;
        Theme.RoundedPanel card = new Theme.RoundedPanel(14, fill, fill, sel ? Theme.GOLD : Theme.alpha(Theme.TEXT, 22));
        card.setLayout(new BorderLayout(12, 0));
        card.setBorder(Theme.pad(11, 14, 11, 14));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(62)));
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        card.add(Theme.iconLabel(Theme.Icon.TV, 22, sel ? Theme.GOLD : Theme.TEXT_MUTED), BorderLayout.WEST);
        JPanel txt = new JPanel();
        txt.setOpaque(false);
        txt.setLayout(new BoxLayout(txt, BoxLayout.Y_AXIS));
        JLabel name = new JLabel(Theme.plain(d.name()));
        name.setFont(Theme.font(Font.BOLD, 14f));
        name.setForeground(Theme.TEXT);
        name.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // a device name, never translated
        JLabel addr = new JLabel(Theme.plain(d.host() + ":" + d.port()));
        addr.setFont(Theme.font(Font.PLAIN, 12f));
        addr.setForeground(Theme.TEXT_MUTED);
        txt.add(name);
        txt.add(Box.createVerticalStrut(2));
        txt.add(addr);
        card.add(txt, BorderLayout.CENTER);
        if (sel) card.add(Theme.iconLabel(Theme.Icon.CHECK, 18, Theme.GOLD), BorderLayout.EAST);
        card.addMouseListener(new MouseAdapter() {
          @Override public void mouseEntered(MouseEvent e) { if (!sel) card.setColors(Theme.alpha(Theme.TEXT, 18), null, null); }
          @Override public void mouseExited(MouseEvent e) { if (!sel) card.setColors(Theme.SURFACE_ALT, null, null); }
          @Override public void mouseClicked(MouseEvent e) {
            selected[0] = d;
            castGo.setEnabled(true);
            if (e.getClickCount() >= 2) go.run();
            else render[0].run();
          }
        });
        listCol.add(card);
        listCol.add(Box.createVerticalStrut(8));
      }
      listCol.revalidate();
      listCol.repaint();
    };

    Runnable[] scan = new Runnable[1];
    scan[0] = () -> {
      scanning[0] = true;
      status.setText(I18n.t("Searching your network…"));
      render[0].run();
      Thread t = new Thread(() -> {
        List<CastDiscovery.Device> found = CastDiscovery.scan(3500);
        SwingUtilities.invokeLater(() -> {
          scanning[0] = false;
          for (CastDiscovery.Device d : found) {
            if (d.kind() != kind) continue;
            if (devices.stream().noneMatch(x -> x.host().equals(d.host()))) devices.add(d);
          }
          if (selected[0] == null && !devices.isEmpty()) {
            selected[0] = devices.get(0);
            castGo.setEnabled(true);
          }
          status.setText(devices.isEmpty()
              ? I18n.t("No %s receivers found. Same Wi-Fi? Or enter the IP address.").formatted(what)
              : I18n.t("%d found — pick one.").formatted(devices.size()));
          render[0].run();
        });
      }, "cosmistream-cast-scan");
      t.setDaemon(true);
      t.start();
    };

    Theme.PillButton ipBtn = new Theme.PillButton(I18n.t("Enter IP…"), Theme.PillButton.Style.OUTLINE).compact();
    ipBtn.addActionListener(e -> {
      String ip = Dialogs.input(dlg, "Enter IP…", I18n.t("%s receiver IP address (optionally ip:port):").formatted(what), "", "Connect");
      if (ip == null || ip.isBlank()) return;
      ip = ip.trim();
      int port = kind == CastDiscovery.Kind.CHROMECAST ? CastDiscovery.CHROMECAST_PORT : CastDiscovery.FCAST_PORT;
      int colon = ip.lastIndexOf(':');
      if (colon > 0 && ip.indexOf(':') == colon) {
        try { port = Integer.parseInt(ip.substring(colon + 1)); } catch (NumberFormatException ignored) {}
        ip = ip.substring(0, colon);
      }
      if (!ip.matches("[A-Za-z0-9.\\-]+")) { message("That doesn't look like an IP address or host name."); return; }
      dlg.dispose();
      startCast(new CastDiscovery.Device(kind, ip, ip, port));
    });
    Theme.PillButton rescan = new Theme.PillButton(I18n.t("Rescan"), Theme.PillButton.Style.OUTLINE).compact();
    rescan.addActionListener(e -> scan[0].run());

    JPanel footer = new JPanel(new BorderLayout());
    footer.setOpaque(false);
    footer.add(ipBtn, BorderLayout.WEST);
    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    right.setOpaque(false);
    right.add(rescan);
    right.add(castGo);
    footer.add(right, BorderLayout.EAST);

    JPanel body = new JPanel(new BorderLayout(0, 14));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(20, 22, 18, 22));
    body.add(header, BorderLayout.NORTH);
    body.add(sp, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    body.registerKeyboardAction(e -> go.run(), KeyStroke.getKeyStroke("ENTER"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    body.registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    dlg.setContentPane(body);
    dlg.pack();
    dlg.setLocationRelativeTo(frame);
    dlg.setVisible(true);
    scan[0].run();
  }

  /** Round gold badge with a TV glyph (cast dialogs' header). */
  private static JComponent castBadge() {
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int d = Math.min(getWidth(), getHeight());
        g2.setColor(Theme.alpha(Theme.GOLD, 46));
        g2.fillOval(0, 0, d, d);
        Theme.drawIcon(g2, Theme.Icon.TV, d * 0.25, d * 0.25, d * 0.5, Theme.GOLD);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(Theme.s(46), Theme.s(46)));
    return c;
  }

  private void startCast(CastDiscovery.Device device) {
    endCast();
    String url = source.url();
    Map<String, String> headers = streamHeaders();
    String fileName = torrent != null ? torrent.fileName() : null;
    java.nio.file.Path localFile = CastRelay.localPath(url);
    if (fileName == null && localFile != null && localFile.getFileName() != null) fileName = localFile.getFileName().toString();
    if (fileName == null) {
      try {
        String path = java.net.URI.create(url).getPath();
        if (path != null && path.lastIndexOf('/') >= 0) fileName = path.substring(path.lastIndexOf('/') + 1);
      } catch (IllegalArgumentException ignored) {
        // Keep the default name.
      }
    }
    String mime = CastSession.guessMime(fileName != null && fileName.contains(".") ? fileName : url);
    double at = Double.isNaN(pos) ? source.start() : pos;
    String name = fileName;
    osd(I18n.t("Connecting to %s…").formatted(device.name()));
    Thread t = new Thread(() -> {
      CastRelay relay = null;
      try {
        String castUrl = url;
        if (device.kind() == CastDiscovery.Kind.CHROMECAST) {
          String silent = TvServer.chromecastSilentAudio(url, headers);
          if (silent != null) {
            throw new IOException(I18n.t("This file's audio (%s) doesn't play on a Chromecast. Pick another source.")
                .formatted(MpvTracks.codecName(silent)));
          }
        }
        if (CastRelay.needsRelay(url, headers)) {
          relay = CastRelay.start(url, headers, device.host(), name);
          castUrl = relay.url();
        }
        CastSession cs = CastSession.start(device, castUrl, mime, title, at, Map.of());
        CastRelay r = relay;
        SwingUtilities.invokeLater(() -> {
          if (stopped) {
            new Thread(cs::stop).start();
            if (r != null) r.close();
            return;
          }
          castSession = cs;
          castRelay = r;
          cs.setOnEnded(why -> SwingUtilities.invokeLater(() -> {
            if (castSession != cs) return; // already ended or replaced by a newer cast
            endCast();
            if (why == null) osd(I18n.t("Casting finished"));
            else message(I18n.t("Casting ended:") + "\n" + I18n.t(why));
          }));
          castBtn.setActive(true);
          set("pause", true);
          osd(I18n.t("Casting to %s").formatted(device.name()));
          String hint = device.kind() == CastDiscovery.Kind.CHROMECAST && mime.contains("matroska")
              ? I18n.t("Chromecasts often can't play MKV / HEVC / AC3. If the TV stays black, pick another source.") : null;
          castDeviceName = device.name();
          castHint = hint;
          showCastControls(null);
        });
      } catch (IOException | RuntimeException ex) {
        if (relay != null) relay.close();
        String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        SwingUtilities.invokeLater(() -> message(I18n.t("Couldn't cast to %s:").formatted(device.name()) + "\n" + msg));
      }
    }, "cosmistream-cast-start");
    t.setDaemon(true);
    t.start();
  }

  /** Remote for the active cast: device & title, seekable progress, −30 / play-pause / +30, Play here, Stop. */
  private void showCastControls(String ignored) {
    if (castSession == null) return;
    if (castDialog != null && castDialog.isDisplayable()) {
      castDialog.toFront();
      return;
    }
    JDialog dlg = new JDialog(frame, I18n.t("Casting"), Dialog.ModalityType.MODELESS);
    castDialog = dlg;

    JPanel header = new JPanel(new BorderLayout(14, 0));
    header.setOpaque(false);
    header.add(castBadge(), BorderLayout.WEST);
    JPanel titles = new JPanel();
    titles.setOpaque(false);
    titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
    JLabel dev = new JLabel(Theme.plain(I18n.t("Casting to %s").formatted(castDeviceName == null ? "TV" : castDeviceName)));
    dev.setFont(Theme.font(Font.BOLD, 16f));
    dev.setForeground(Theme.TEXT);
    JLabel what = new JLabel(Theme.plain(title == null ? "" : title));
    what.setFont(Theme.font(Font.PLAIN, 12.5f));
    what.setForeground(Theme.TEXT_MUTED);
    what.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // media title
    titles.add(dev);
    titles.add(Box.createVerticalStrut(3));
    titles.add(what);
    header.add(titles, BorderLayout.CENTER);

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    header.setAlignmentX(Component.LEFT_ALIGNMENT);
    top.add(header);
    if (castHint != null) {
      Color amber = new Color(240, 180, 70);
      Theme.RoundedPanel chip = new Theme.RoundedPanel(12, Theme.alpha(amber, 34), Theme.alpha(amber, 34), Theme.alpha(amber, 110));
      chip.setLayout(new BorderLayout(10, 0));
      chip.setBorder(Theme.pad(9, 12, 9, 12));
      chip.setAlignmentX(Component.LEFT_ALIGNMENT);
      chip.add(Theme.iconLabel(Theme.Icon.INFO, 16, amber), BorderLayout.WEST);
      JLabel hl = new JLabel("<html>" + castHint.replace("&", "&amp;").replace("<", "&lt;") + "</html>");
      hl.setFont(Theme.font(Font.PLAIN, 12.5f));
      hl.setForeground(Theme.TEXT);
      chip.add(hl, BorderLayout.CENTER);
      top.add(Box.createVerticalStrut(12));
      top.add(chip);
    }

    // Seekable progress: times on both sides, gold fill, click to jump.
    JLabel posLbl = new JLabel("0:00");
    JLabel durLbl = new JLabel(duration > 0 ? clock(duration) : "–:––");
    for (JLabel l : new JLabel[]{posLbl, durLbl}) {
      l.setFont(Theme.font(Font.BOLD, 12.5f));
      l.setForeground(Theme.TEXT_MUTED);
    }
    double[] shownPos = {0};
    java.util.function.Consumer<CastAction> run = a -> {
      CastSession cs = castSession;
      if (cs == null) return;
      Thread t = new Thread(() -> {
        try {
          a.apply(cs);
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> posLbl.setText(I18n.t("Connection lost")));
        }
      }, "cosmistream-cast-cmd");
      t.setDaemon(true);
      t.start();
    };
    JComponent bar = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth(), h = getHeight(), th = Theme.s(6), y = (h - th) / 2;
        g2.setColor(Theme.alpha(Theme.TEXT, 34));
        g2.fillRoundRect(0, y, w, th, th, th);
        double f = duration > 0 ? Math.max(0, Math.min(1, shownPos[0] / duration)) : 0;
        int fw = (int) Math.round(w * f);
        if (fw > 0) {
          g2.setPaint(new GradientPaint(0, y, Theme.GOLD, Math.max(1, fw), y, Theme.GOLD_BRIGHT));
          g2.fillRoundRect(0, y, fw, th, th, th);
        }
        int k = Theme.s(14);
        g2.setColor(Theme.GOLD_BRIGHT);
        g2.fillOval(Math.max(0, Math.min(w - k, fw - k / 2)), (h - k) / 2, k, k);
        g2.dispose();
      }
    };
    bar.setPreferredSize(new Dimension(Theme.s(300), Theme.s(22)));
    bar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    bar.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        if (!(duration > 0)) return;
        double target = Math.max(0, Math.min(duration - 1, duration * e.getX() / (double) Math.max(1, bar.getWidth())));
        shownPos[0] = target;
        bar.repaint();
        run.accept(cs -> cs.seek(target));
      }
    });
    JPanel progress = new JPanel(new BorderLayout(10, 0));
    progress.setOpaque(false);
    progress.add(posLbl, BorderLayout.WEST);
    progress.add(bar, BorderLayout.CENTER);
    progress.add(durLbl, BorderLayout.EAST);

    // Transport: −30 / play-pause (gold) / +30.
    boolean[] castPaused = {false};
    Theme.CircleIconButton back30 = new Theme.CircleIconButton(Theme.Icon.REPLAY, I18n.t("Back 30 s"), 46);
    back30.addActionListener(e -> run.accept(cs -> cs.seek(Math.max(0, (Double.isNaN(cs.position()) ? 0 : cs.position()) - 30))));
    Theme.CircleIconButton playPause = new Theme.CircleIconButton(Theme.Icon.PAUSE, I18n.t("Pause"), 60);
    playPause.setActive(true);
    playPause.addActionListener(e -> {
      CastSession now = castSession;
      castPaused[0] = now != null ? !now.paused() : !castPaused[0];
      playPause.setKind(castPaused[0] ? Theme.Icon.PLAY : Theme.Icon.PAUSE);
      playPause.setToolTipText(I18n.t(castPaused[0] ? "Play" : "Pause"));
      run.accept(castPaused[0] ? CastSession::pause : CastSession::resume);
    });
    Theme.CircleIconButton fwd30 = new Theme.CircleIconButton(Theme.Icon.FORWARD, I18n.t("Forward 30 s"), 46);
    fwd30.addActionListener(e -> run.accept(cs -> cs.seek((Double.isNaN(cs.position()) ? 0 : cs.position()) + 30)));
    JPanel transport = new JPanel(new FlowLayout(FlowLayout.CENTER, Theme.s(18), 0));
    transport.setOpaque(false);
    transport.add(back30);
    transport.add(playPause);
    transport.add(fwd30);

    // Actions: continue here, or stop.
    Theme.PillButton playHere = new Theme.PillButton(I18n.t("Play here"), Theme.PillButton.Style.OUTLINE).compact();
    playHere.addActionListener(e -> {
      CastSession cs = castSession;
      double at = cs == null || Double.isNaN(cs.position()) ? Double.NaN : cs.position();
      endCast();
      if (!Double.isNaN(at)) seekTo(at);
      set("pause", false);
    });
    Theme.PillButton stopBtn = new Theme.PillButton(I18n.t("Stop casting"), Theme.PillButton.Style.DANGER).compact();
    stopBtn.addActionListener(e -> endCast());
    JPanel actions = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
    actions.setOpaque(false);
    actions.add(playHere);
    actions.add(stopBtn);

    JPanel middle = new JPanel();
    middle.setOpaque(false);
    middle.setLayout(new BoxLayout(middle, BoxLayout.Y_AXIS));
    for (JComponent c : new JComponent[]{progress, transport, actions}) c.setAlignmentX(Component.CENTER_ALIGNMENT);
    middle.add(progress);
    middle.add(Box.createVerticalStrut(16));
    middle.add(transport);
    middle.add(Box.createVerticalStrut(18));
    middle.add(actions);

    JPanel body = new JPanel(new BorderLayout(0, 18));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(20, 22, 20, 22));
    body.add(top, BorderLayout.NORTH);
    body.add(middle, BorderLayout.CENTER);
    body.registerKeyboardAction(e -> playPause.doClick(), KeyStroke.getKeyStroke("SPACE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    body.registerKeyboardAction(e -> back30.doClick(), KeyStroke.getKeyStroke("LEFT"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    body.registerKeyboardAction(e -> fwd30.doClick(), KeyStroke.getKeyStroke("RIGHT"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    body.registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);

    javax.swing.Timer tick = new javax.swing.Timer(500, e -> {
      CastSession cs = castSession;
      if (cs == null) return;
      if (cs.paused() != castPaused[0]) { // follow the receiver (paused on the TV remote, buffering, ...)
        castPaused[0] = cs.paused();
        playPause.setKind(castPaused[0] ? Theme.Icon.PLAY : Theme.Icon.PAUSE);
      }
      double p = cs.position();
      if (!Double.isNaN(p)) {
        shownPos[0] = p;
        posLbl.setText(clock(p));
        if (duration > 0) durLbl.setText(clock(duration));
        bar.repaint();
      }
    });
    tick.start();
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosed(java.awt.event.WindowEvent e) { tick.stop(); }
    });
    dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    dlg.setContentPane(body);
    dlg.pack();
    dlg.setMinimumSize(new Dimension(Theme.s(440), dlg.getHeight()));
    dlg.setLocationRelativeTo(frame);
    dlg.setVisible(true);
  }

  /** h:mm:ss, or m:ss under an hour. */
  private static String clock(double sec) {
    long s = Math.max(0, (long) sec);
    return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
  }

  private interface CastAction { void apply(CastSession cs) throws IOException; }

  /** Ends the active cast (receiver stopped, relay closed). Local playback stays paused where it was. */
  private void endCast() {
    CastSession cs = castSession;
    castSession = null;
    if (cs != null) {
      Thread t = new Thread(cs::stop, "cosmistream-cast-stop");
      t.setDaemon(true);
      t.start();
    }
    CastRelay r = castRelay;
    castRelay = null;
    if (r != null) r.close();
    if (castDialog != null) {
      castDialog.dispose();
      castDialog = null;
    }
    castBtn.setActive(false);
  }

  // ---------------------------------------------------------------- up next

  private int countdownSeconds() {
    try {
      return Math.max(3, Math.min(60, Integer.parseInt(prefs.getProperty("next.countdown", "10").trim())));
    } catch (NumberFormatException e) {
      return 10;
    }
  }

  /** Shows the "Up next" card near the end (countdown per {@code next.countdown}; none when auto-play is off). */
  private void updateUpNext(boolean tick) {
    if (ctx == null || stopped || !fileLoaded || !(duration > 0) || upNextCancelled) return;
    double remaining = duration - (Double.isNaN(pos) ? 0 : pos);
    int countdown = countdownSeconds();
    if (!upNextRequested && (remaining <= countdown + 60 || eof)) {
      upNextRequested = true;
      ctx.upNext(n -> {
        if (stopped) return;
        upNext = n;
        updateUpNext(false);
      });
    }
    if (upNext == null) return;
    boolean inWindow = eof || remaining <= countdown + 0.5;
    if (!upNextShown && inWindow) {
      boolean autoplay = !"false".equalsIgnoreCase(prefs.getProperty("next.autoplay", "true"));
      showUpNext(autoplay ? countdown : -1);
    } else if (upNextShown && !eof && remaining > countdown + 3) {
      hideUpNext(); // the user seeked back
    } else if (upNextShown && tick && upNextSeconds > 0 && (!paused || eof)) {
      upNextSeconds--;
      refreshUpNextText();
      if (upNextSeconds == 0) playUpNext();
    }
  }

  private void showUpNext(int seconds) {
    upNextShown = true;
    upNextSeconds = seconds;
    upNextTitle.setText(Theme.plain(upNext.title()));
    refreshUpNextText();
    upNextBar.setVisible(true);
    revalidate();
    repaint();
    chromeLayer.relayout();
  }

  private void refreshUpNextText() {
    String sub = upNext != null && upNext.subtitle() != null ? upNext.subtitle() : "";
    upNextNote.setText(upNextSeconds > 0 ? (sub.isEmpty() ? "" : sub + "  \u00B7  ") + "Playing in " + upNextSeconds + " s" : sub);
  }

  private void hideUpNext() {
    upNextShown = false;
    upNextBar.setVisible(false);
    revalidate();
    repaint();
    chromeLayer.relayout();
  }

  private void cancelUpNext() {
    upNextCancelled = true;
    hideUpNext();
    osd("Up next cancelled");
    requestFocusInWindow();
  }

  private void playUpNext() {
    UpNext n = upNext;
    if (n == null) return;
    upNextCancelled = true;
    hideUpNext();
    n.play().run();
  }

  private void applyInitialSettings() {
    String v = prefs.getProperty("player.volume");
    if (v != null) {
      try {
        mpv.setProperty("volume", Math.max(0, Math.min(130, Double.parseDouble(v))));
      } catch (NumberFormatException ignored) {}
    }
    if (embedded && mpv != null && !mpv.isVlc()) {
      mpv.setPropertyString("cursor-autohide", chromeShown ? "no" : "always");
    }
    if (mpv != null && !mpv.isVlc()) applySubtitleStyle();
  }

  /**
   * Settings → Subtitles → Appearance, over IPC (an option an older mpv lacks is just ignored there, while on the
   * command line it would stop mpv from starting). Styles plain subtitles; ASS keeps its own look but is scaled.
   */
  /** Settings changed the subtitle look while this video plays: apply it now. */
  void restyleSubtitles() {
    if (!stopped && mpv != null && !mpv.isVlc()) applySubtitleStyle();
  }

  private void applySubtitleStyle() {
    for (Map.Entry<String, String> e : subtitleStyle(prefs).entrySet()) mpv.setPropertyString(e.getKey(), e.getValue());
    liftedMargin = osdMargin = -1; // a new mpv / style: set the margins again
    liftSubtitles();
  }

  /** Settings → Subtitles → Appearance as mpv options (also given to an external mpv). */
  static Map<String, String> subtitleStyle(java.util.Properties prefs) {
    Map<String, String> o = new java.util.LinkedHashMap<>();
    o.put("sub-scale", switch (prefs.getProperty("subs.size", "Normal")) {
      case "Small" -> "0.8";
      case "Large" -> "1.25";
      case "Extra large" -> "1.55";
      default -> "1";
    });
    o.put("sub-color", switch (prefs.getProperty("subs.color", "White")) {
      case "Yellow" -> "#FFE14D";
      case "Cyan" -> "#7FE8FF";
      case "Green" -> "#8CFF8C";
      default -> "#FFFFFF";
    });
    boolean box = "Shadow box".equals(prefs.getProperty("subs.background", "Outline"));
    o.put("sub-border-style", box ? "background-box" : "outline-and-shadow");
    if (box) o.put("sub-back-color", "#A0000000");
    o.put("sub-pos", "Raised".equals(prefs.getProperty("subs.position", "Bottom")) ? "90" : "100");
    o.put("sub-bold", Boolean.parseBoolean(prefs.getProperty("subs.bold", "false")) ? "yes" : "no");
    return o;
  }

  /**
   * The preferred subtitle languages as track codes ("tur,tr,eng,en") when subtitles load by themselves, else "":
   * players then pick the file's own subtitle track in the first of them.
   */
  static String subtitleLanguageCodes(java.util.Properties prefs) {
    if (prefs == null || "false".equalsIgnoreCase(prefs.getProperty(OnlineSubtitles.PREF_AUTOLOAD, "true"))) return "";
    java.util.LinkedHashSet<String> codes = new java.util.LinkedHashSet<>();
    for (String c : OnlineSubtitles.preferredLanguages(prefs)) {
      if (c.isBlank()) continue;
      codes.add(c);
      String two = LanguageNames.twoLetter(c);
      if (two != null) codes.add(two);
    }
    return String.join(",", codes);
  }

  /** Stops mpv and closes the torrent stream. Idempotent; does not navigate. */
  void stop() {
    if (stopped) return;
    stopped = true;
    synchronized (PlayerOverlay.class) {
      if (current == this) current = null;
    }
    chromeTimer.stop();
    pointerTimer.stop();
    uiTimer.stop();
    if (statsThread != null) statsThread.interrupt();
    scrobble("stop");
    if (ctx != null) ctx.onStop(Double.isNaN(pos) ? 0 : pos, duration, eof);
    if (fullscreen) setFullscreen(false);
    if (pipMode) setPip(false);
    if (minimizeListener != null) {
      frame.removeWindowStateListener(minimizeListener);
      minimizeListener = null;
    }
    closePlayerMenu();
    stopWaylandPlacer();
    detachChrome();
    spinner.setRunning(false);
    if (openingStage != null) openingStage.stopImmediately();
    if (mpv != null) mpv.close();
    if (!proxyKept) KodiRuntime.stopActiveProxy();
    if (watchTogether != null) { watchTogether.close(); watchTogether = null; }
    endCast();
    if (torrent != null && !torrentHandedOff) torrent.close();
    if (waitingDownload != null && services != null) services.playerClosed(waitingDownload);
    if (!Double.isNaN(volume)) prefs.setProperty("player.volume", String.valueOf(Math.round(volume)));
    rememberSubDelay();
  }

  private static final String SUB_DELAY_PREFIX = "subs.delay.";

  /**
   * Where this video's subtitle delay is remembered: the title (and episode), and the file when its name is known
   * (another release needs another delay); null when the title has no id.
   */
  private String subDelayKey() {
    Media m = media();
    if (m == null || m.imdbId() == null || m.imdbId().isBlank()) return null;
    String k = m.imdbId() + (m.season() != null && m.episode() != null ? ":" + m.season() + ":" + m.episode() : "");
    if (playingFileName == null) subtitleMedia(); // fills playingFileName
    return SUB_DELAY_PREFIX + k + (playingFileName == null ? "" : "|" + playingFileName.toLowerCase(Locale.ROOT));
  }

  /** Saves the subtitle delay set for this video (none: forgets it). */
  private void rememberSubDelay() {
    if (prefs == null || !subDelayTouched) return;
    String key = subDelayKey();
    if (key == null) return;
    if (Math.abs(subDelay) < 0.05) prefs.remove(key);
    else prefs.setProperty(key, String.valueOf(Math.round(subDelay * 10) / 10.0));
  }

  /** The delay remembered for this video, set again when it loads. */
  private void restoreSubDelay() {
    if (prefs == null || mpv == null || mpv.isVlc()) return;
    String key = subDelayKey();
    String v = key == null ? null : prefs.getProperty(key);
    if (v == null) return;
    try {
      double d = Double.parseDouble(v);
      set("sub-delay", d);
      osd("Subtitle delay " + delayText(d) + " (remembered)");
    } catch (NumberFormatException ignored) {}
  }

  /** The viewer changed the subtitle delay of this video (only then is it saved). */
  private boolean subDelayTouched;

  /** Kept for callers of the old overlay API. */
  void stopTimer() { stop(); }

  /** Stops the active player, if any (mpv and its torrent stream). */
  static void stopMpv() {
    PlayerOverlay p;
    synchronized (PlayerOverlay.class) { p = current; }
    if (p == null) return;
    if (SwingUtilities.isEventDispatchThread()) p.stop();
    else SwingUtilities.invokeLater(p::stop);
  }

  private static void installShutdownHook() {
    if (shutdownHookInstalled) return;
    shutdownHookInstalled = true;
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      KodiRuntime.stopActiveProxy();
      PlayerOverlay p;
      synchronized (PlayerOverlay.class) { p = current; }
      if (p == null) return;
      EmbeddedMpv m = p.mpv;
      if (m != null) m.killNow();
      if (p.torrent != null && !p.torrentHandedOff) p.torrent.close();
    }, "cosmistream-mpv-exit"));
  }

  /** Closes the player, back to the page it was opened from. */
  void leave() {
    if (!stopped) goBack();
  }

  private void goBack() {
    if (fullscreen) setFullscreen(false);
    if (pipMode) setPip(false);
    stop();
    onBack.run();
  }

  private void failAndGoBack(String heading, String message) {
    if (stopped) return;
    goBack();
    Dialogs.message(frame, Dialogs.Kind.ERROR, heading, message);
  }

  /** mpv \u2192 EDT bridge: queue every update and drain them in one EDT task (time-pos changes per frame). */
  private final class Listener implements EmbeddedMpv.Listener {
    @Override public void onProperty(String name, Object value) {
      if ("mouse-pos".equals(name)) { // the pointer over the native Wayland video (Java doesn't see it there)
        if (value instanceof Map<?, ?> m && m.get("x") instanceof Number x && m.get("y") instanceof Number y) {
          lastMpvMouse = new Point(x.intValue(), y.intValue());
        }
        SwingUtilities.invokeLater(() -> { if (!stopped) activity(); });
        return;
      }
      inbox.add(new Object[]{name, value});
      scheduleDrain();
    }

    @Override public void onEvent(String event, Map<String, Object> message) {
      if ("client-message".equals(event)) {
        List<Object> args = Json.arr(message.get("args"));
        if (args != null && !args.isEmpty()) {
          List<String> a = new ArrayList<>();
          for (Object o : args) a.add(String.valueOf(o));
          SwingUtilities.invokeLater(() -> { if (!stopped) onMpvInput(a); });
        }
        return;
      }
      if ("end-file".equals(event) && "error".equals(Json.str(message, "reason"))) {
        String err = Json.str(message, "file_error");
        loadError = err != null ? err : "loading failed";
      }
      if ("file-loaded".equals(event) || "end-file".equals(event)) {
        inbox.add(new Object[]{"@" + event, message});
        scheduleDrain();
      }
    }

    @Override public void onExit(int code, boolean requested, String logTail) {
      if (requested) return;
      SwingUtilities.invokeLater(() -> {
        if (stopped) return;
        String err = loadError;
        if (err != null || code != 0) {
          String engine = mpv != null && mpv.isVlc() ? "VLC" : "mpv";
          String detail = err != null ? engine + ": " + err : engine + " exit code " + code;
          if (!triedVlcFallback && (mpv == null || !mpv.isVlc()) && source != null) {
            switchToVlcFallback(source, detail);
            return;
          }
          String tail = logTail == null ? "" : logTail.strip();
          if (tail.length() > 1200) tail = tail.substring(tail.length() - 1200);
          String srcHint = "";
          if (tail.isEmpty() && source != null && source.url() != null && !source.url().isBlank()) {
            String rawUrl = source.url();
            String safeUrl = rawUrl.contains("?") ? rawUrl.substring(0, rawUrl.indexOf('?')) + "?…" : rawUrl;
            if (safeUrl.length() > 110) safeUrl = safeUrl.substring(0, 110) + "…";
            String h = hostOf(rawUrl);
            srcHint = "\n\nTarget: " + (h != null && !"Local stream".equals(h) ? h : safeUrl)
                + "\n(The remote host may have rejected the request or returned an unsupported embed/format.)";
          }
          failAndGoBack("Playback failed", "The stream could not be played (" + detail + ")."
              + (tail.isEmpty() ? srcHint : "\n\n" + engine + " said:\n" + tail));
        } else {
          goBack(); // the user closed the player's own window (remote mode)
        }
      });
    }
  }

  /** Properties that change all the time while playing; alone they refresh the controls four times a second. */
  private static final java.util.Set<String> TICKING =
      java.util.Set.of("time-pos", "demuxer-cache-duration", "cache-speed");
  private long lastRefreshNs = System.nanoTime() - 1_000_000_000L;

  private void scheduleDrain() {
    if (drainScheduled.compareAndSet(false, true)) SwingUtilities.invokeLater(this::drain);
  }

  private void drain() {
    drainScheduled.set(false);
    if (stopped) {
      inbox.clear();
      return;
    }
    boolean tracksChanged = false;
    boolean structural = false;
    boolean ticksOnly = true;
    Object[] e;
    while ((e = inbox.poll()) != null) {
      String name = (String) e[0];
      Object v = e[1];
      ticksOnly &= TICKING.contains(name);
      switch (name) {
        case "time-pos" -> pos = MpvTracks.dbl(v);
        case "duration" -> { duration = MpvTracks.dbl(v); structural = true; }
        case "pause" -> {
          boolean was = paused;
          paused = Boolean.TRUE.equals(v);
          if (ctx != null && fileLoaded && was != paused && !eof) {
            ctx.onProgress(Double.isNaN(pos) ? 0 : pos, paused, paused ? "Pause" : "Unpause");
            scrobble(paused ? "pause" : "start");
          }
        }
        case "eof-reached" -> eof = Boolean.TRUE.equals(v);
        case "paused-for-cache" -> {
          boolean b = Boolean.TRUE.equals(v);
          if (b && !buffering && mpv != null) mpv.showText("Buffering\u2026", 1500);
          buffering = b;
        }
        case "cache-buffering-state" -> {
          bufferingState = v instanceof Number n ? n.intValue() : -1;
          if (buffering && mpv != null && bufferingState >= 0) mpv.showText("Buffering " + bufferingState + "%", 1500);
        }
        case "demuxer-cache-duration" -> cacheAhead = MpvTracks.dbl(v);
        case "cache-speed" -> cacheSpeed = v instanceof Number n ? n.longValue() : 0;
        case "seekable" -> seekable = Boolean.TRUE.equals(v);
        case "seeking" -> {
          boolean was = seeking;
          seeking = Boolean.TRUE.equals(v);
          if (ctx != null && fileLoaded && was && !seeking) {
            lastProgressReport = System.currentTimeMillis();
            ctx.onProgress(Double.isNaN(pos) ? 0 : pos, paused, "TimeUpdate");
          }
        }
        case "volume" -> { if (v instanceof Number n) volume = n.doubleValue(); }
        case "mute" -> muted = Boolean.TRUE.equals(v);
        case "speed" -> {
          if (v instanceof Number n) {
            boolean was = speed == 1.0;
            speed = n.doubleValue();
            // A bitstream can't be sped up (mpv would drop parts of it): decode while the speed isn't 1.
            if (was != (speed == 1.0) && !spdif.isEmpty() && mpv != null && !mpv.isVlc()) {
              mpv.setPropertyString("audio-spdif", speed == 1.0 ? spdif : "");
            }
          }
        }
        case "sub-delay" -> { if (v instanceof Number n) subDelay = n.doubleValue(); }
        case "audio-delay" -> { if (v instanceof Number n) audioDelay = n.doubleValue(); }
        case "media-title" -> mediaTitle = v instanceof String s ? s : null;
        case "chapter-list" -> { chapters = MpvTracks.parseChapters(v); structural = true; }
        case "video-params" -> videoParams = v == null ? null : Json.obj(v);
        case "video-target-params" -> videoTargetParams = v == null ? null : Json.obj(v);
        case "track-list" -> {
          tracks = MpvTracks.parseTracks(v);
          tracksChanged = true;
          int[] dv = MpvTracks.dolbyVision(v);
          boolean found = dv != null && dolbyVisionProfile == null;
          // Follows the file: the next one may be SDR.
          dolbyVisionProfile = dv;
          if (found) {
            // Dolby Vision found in the file itself (the name may not say so): per-frame peak detection for
            // dynamic tone mapping. The DoVi RPU / FEL are applied by gpu-next (mpv's default VO since 0.41).
            if (mpv != null && !mpv.isVlc()) mpv.setPropertyString("hdr-compute-peak", "yes");
          }
        }
        case "aid" -> { aid = MpvTracks.trackId(v); tracksChanged = true; }
        case "sid" -> { sid = MpvTracks.trackId(v); tracksChanged = true; }
        case "vid" -> { vid = MpvTracks.trackId(v); tracksChanged = true; }
        case "@file-loaded" -> { fileLoaded = true; structural = true; onFileLoaded(); }
        case "@end-file" -> {
          Map<String, Object> m = Json.obj(v);
          if (ctx != null && m != null && "error".equals(Json.str(m, "reason"))) {
            String err = Json.str(m, "file_error");
            loadErrorPending = err != null ? err : "loading failed";
          }
        }
        default -> { }
      }
    }
    if (tracksChanged) {
      rebuildTracksPanel();
      maybeAutoLoadOnline();
    }
    if (structural) seekBar.repaint();
    // mpv reports the position with every video frame: redrawing the controls that often kept a CPU core busy.
    long now = System.nanoTime();
    if (ticksOnly && now - lastRefreshNs < 250_000_000L) return;
    lastRefreshNs = now;
    checkIntro();
    checkSegments();
    refreshAll();
    refreshHdrBadge();
    if (loadErrorPending != null) {
      String err = loadErrorPending;
      loadErrorPending = null;
      handleLoadError(err);
    }
    updateUpNext(false);
  }

  // =====================================================================================
  // Commands
  // =====================================================================================

  private void cmd(Object... args) {
    if (mpv != null) mpv.command(args);
  }

  private void set(String prop, Object value) {
    if (mpv != null) mpv.setProperty(prop, value);
  }

  private void osd(String text) {
    if (mpv != null) mpv.showText(text, 1400);
  }

  private void togglePause() {
    if (eof) {
      cmd("seek", 0, "absolute");
      set("pause", false);
      if (watchTogether != null) watchTogether.notifyLocalAction(0.0, false, true);
      return;
    }
    boolean nextPaused = !paused;
    set("pause", nextPaused);
    if (watchTogether != null) watchTogether.notifyLocalAction(Double.isNaN(pos) ? 0.0 : pos, nextPaused, false);
  }

  private void seekRelative(double seconds) {
    boolean live = fileLoaded && !(duration > 0);
    if (!seekable && fileLoaded && !live) {
      osd("This stream can't be seeked");
      return;
    }
    cmd("seek", seconds, "relative");
    double target = Math.max(0.0, (Double.isNaN(pos) ? 0.0 : pos) + seconds);
    if (watchTogether != null) watchTogether.notifyLocalAction(target, paused, true);
    osd((seconds > 0 ? "+" : "\u2212") + Math.round(Math.abs(seconds)) + " s");
  }

  private void jumpToLive() {
    if (mpv == null) return;
    if (cacheAhead > 1.0) cmd("seek", Math.max(0, cacheAhead - 0.5), "relative");
    else cmd("seek", 100, "absolute-percent");
    set("pause", false);
    osd("Back to Live");
  }

  private void switchChannelBy(int delta) {
    ChannelGuide g = ctx == null ? null : ctx.channelGuide();
    if (g == null || g.channels().size() <= 1) return;
    int n = g.channels().size();
    int next = ((g.currentIndex() + delta) % n + n) % n;
    g.onSwitch().accept(next);
  }

  private void openChannelGuideDialog() {
    ChannelGuide g = ctx == null ? null : ctx.channelGuide();
    if (g == null || g.channels().isEmpty()) return;
    JDialog dlg = new JDialog(frame, "Live TV Channels (" + g.channels().size() + ")", true);
    dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    JPanel root = new JPanel(new BorderLayout(0, 10));
    root.setBackground(Theme.BG);
    root.setBorder(Theme.pad(16, 16, 16, 16));

    JTextField search = new JTextField();
    search.setFont(Theme.font(Font.PLAIN, 14f));
    search.setForeground(Theme.TEXT);
    search.setCaretColor(Theme.TEXT);
    search.setBackground(Theme.SURFACE);
    search.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER), Theme.pad(8, 12, 8, 12)));
    search.setToolTipText("Filter channels…");
    JLabel hint = new JLabel("Search channels · Enter or click to switch  (Prev/Next: PgDn/PgUp or P/N · Live: L)");
    hint.setFont(Theme.font(Font.PLAIN, 12f));
    hint.setForeground(Theme.TEXT_MUTED);
    JPanel north = new JPanel(new BorderLayout(0, 6));
    north.setOpaque(false);
    north.add(search, BorderLayout.CENTER);
    north.add(hint, BorderLayout.SOUTH);
    root.add(north, BorderLayout.NORTH);

    record IndexedChannel(int index, ChannelItem item) {
      @Override public String toString() {
        String sub = item.subtitle() == null || item.subtitle().isBlank() ? "" : "  ·  " + item.subtitle();
        return (index + 1) + ".  " + item.name() + sub;
      }
    }
    DefaultListModel<IndexedChannel> lm = new DefaultListModel<>();
    JList<IndexedChannel> jl = new JList<>(lm);
    jl.setBackground(Theme.SURFACE);
    jl.setForeground(Theme.TEXT);
    jl.setSelectionBackground(Theme.alpha(Theme.DANGER, 175));
    jl.setSelectionForeground(Color.WHITE);
    jl.setFont(Theme.font(Font.PLAIN, 14f));
    jl.setFixedCellHeight(38);
    jl.setCellRenderer((l, val, idx, sel, foc) -> {
      JLabel lbl = new JLabel(Theme.plain((val.index() == g.currentIndex() ? "\u25CF  " : "    ") + val.toString()));
      lbl.setOpaque(true);
      lbl.setBorder(Theme.pad(0, 10, 0, 10));
      lbl.setFont(Theme.font(val.index() == g.currentIndex() ? Font.BOLD : Font.PLAIN, 14f));
      if (sel) {
        lbl.setBackground(Theme.alpha(Theme.DANGER, 185));
        lbl.setForeground(Color.WHITE);
      } else {
        lbl.setBackground(val.index() == g.currentIndex() ? Theme.SURFACE_ALT : Theme.SURFACE);
        lbl.setForeground(val.index() == g.currentIndex() ? Theme.GOLD_BRIGHT : Theme.TEXT);
      }
      return lbl;
    });

    Runnable fill = () -> {
      String q = search.getText().trim().toLowerCase(Locale.ROOT);
      lm.clear();
      int selIdx = -1;
      for (int i = 0; i < g.channels().size(); i++) {
        ChannelItem ch = g.channels().get(i);
        if (q.isEmpty() || ch.name().toLowerCase(Locale.ROOT).contains(q)
            || (ch.subtitle() != null && ch.subtitle().toLowerCase(Locale.ROOT).contains(q))) {
          if (i == g.currentIndex()) selIdx = lm.size();
          lm.addElement(new IndexedChannel(i, ch));
        }
      }
      if (!lm.isEmpty()) {
        jl.setSelectedIndex(selIdx >= 0 ? selIdx : 0);
        jl.ensureIndexIsVisible(jl.getSelectedIndex());
      }
    };
    search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
      @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { fill.run(); }
      @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { fill.run(); }
      @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { fill.run(); }
    });
    Runnable pick = () -> {
      IndexedChannel ic = jl.getSelectedValue();
      if (ic == null) return;
      dlg.dispose();
      if (ic.index() != g.currentIndex()) g.onSwitch().accept(ic.index());
    };
    jl.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e)) pick.run();
      }
    });
    search.addActionListener(e -> pick.run());
    search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "down");
    search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "up");
    search.getActionMap().put("down", new AbstractAction() {
      @Override public void actionPerformed(ActionEvent e) {
        int n = lm.size();
        if (n > 0) {
          int i = Math.min(n - 1, jl.getSelectedIndex() + 1);
          jl.setSelectedIndex(i); jl.ensureIndexIsVisible(i);
        }
      }
    });
    search.getActionMap().put("up", new AbstractAction() {
      @Override public void actionPerformed(ActionEvent e) {
        if (!lm.isEmpty()) {
          int i = Math.max(0, jl.getSelectedIndex() - 1);
          jl.setSelectedIndex(i); jl.ensureIndexIsVisible(i);
        }
      }
    });
    root.add(Theme.modernScroll(jl, false), BorderLayout.CENTER);
    dlg.setContentPane(root);
    Theme.fitDialog(dlg, 520, Math.min(620, Math.max(380, frame.getHeight() - 100)));
    dlg.setLocationRelativeTo(frame);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
    fill.run();
    SwingUtilities.invokeLater(search::requestFocusInWindow);
    dlg.setVisible(true);
  }

  private void seekTo(double seconds) {
    if (!seekable && fileLoaded) return;
    double target = Math.max(0.0, seconds);
    cmd("seek", target, "absolute");
    if (watchTogether != null) watchTogether.notifyLocalAction(target, paused, true);
  }

  private void changeVolume(double delta) {
    double v = Math.max(0, Math.min(130, Math.round(volume + delta)));
    set("volume", v);
    if (muted && delta > 0) set("mute", false);
    osd("Volume " + Math.round(v) + "%");
  }

  private void toggleMute() {
    set("mute", !muted);
    osd(!muted ? "Muted" : "Unmuted");
  }

  private void stepSpeed(int dir) {
    int idx = 3;
    double best = Double.MAX_VALUE;
    for (int i = 0; i < SPEEDS.length; i++) {
      double d = Math.abs(SPEEDS[i] - speed);
      if (d < best) { best = d; idx = i; }
    }
    double nv = SPEEDS[Math.max(0, Math.min(SPEEDS.length - 1, idx + dir))];
    set("speed", nv);
    osd("Speed " + speedText(nv));
  }

  private void stepSubDelay(double delta) {
    subDelayTouched = true;
    double nv = Math.round((subDelay + delta) * 10) / 10.0;
    set("sub-delay", nv);
    osd("Subtitle delay " + delayText(nv));
  }

  private void stepAudioDelay(double delta) {
    double nv = Math.round((audioDelay + delta) * 10) / 10.0;
    set("audio-delay", nv);
    osd("Audio delay " + delayText(nv));
  }

  private void selectTrack(String type, long id) {
    String prop = switch (type) {
      case "audio" -> "aid";
      case "video" -> "vid";
      default -> "sid";
    };
    set(prop, id <= 0 ? "no" : (Object) id);
    if (id <= 0) {
      osd("Subtitles off");
    } else {
      for (MpvTracks.Track t : tracks) {
        if (t.id() == id && t.type().equals(type)) osd(("sub".equals(type) ? "Subtitles: " : "audio".equals(type) ? "Audio: " : "Video: ") + t.label());
      }
    }
  }

  private void cycleTrack(String type) {
    List<MpvTracks.Track> list = MpvTracks.ofType(tracks, type);
    if (list.isEmpty()) {
      osd("sub".equals(type) ? "No subtitles" : "No other audio tracks");
      return;
    }
    long cur = "sub".equals(type) ? sid : aid;
    List<Long> ids = new ArrayList<>();
    if ("sub".equals(type)) ids.add(0L);
    for (MpvTracks.Track t : list) ids.add(t.id());
    int i = ids.indexOf(cur);
    selectTrack(type, ids.get((i + 1) % ids.size()));
  }

  private void skipIntro() {
    double[] r = MpvTracks.introRangeAt(chapters, pos, duration);
    if (r == null) return;
    seekTo(r[1]);
    osd("Skipped intro");
  }

  private void checkIntro() {
    String mode = prefs.getProperty("skip.intro", "PROMPT");
    double[] r = fileLoaded && !Double.isNaN(pos) ? MpvTracks.introRangeAt(chapters, pos, duration) : null;
    // Online intro timestamps (IntroDB) have their own Skip bar: don't offer the chapter button as well.
    for (SkipSegment sg : skipSegments) if ("intro".equals(sg.category())) r = null;
    boolean show = r != null && !"OFF".equalsIgnoreCase(mode);
    if (r != null && "AUTO_SKIP".equalsIgnoreCase(mode) && seekable) {
      // Skip each intro once, so seeking back into it on purpose is respected.
      if (autoSkippedIntro == null || autoSkippedIntro[0] != r[0]) {
        autoSkippedIntro = r;
        seekTo(r[1]);
        osd("Intro skipped");
      }
      show = false;
    }
    if (skipIntroBtn.isVisible() != show) {
      skipIntroBtn.setVisible(show);
      controlsBar.revalidate();
      chromeLayer.relayout();
    }
  }

  private void takeScreenshot() {
    if (mpv == null) return;
    Path dir = picturesDir().resolve("CosmiStream");
    try {
      Files.createDirectories(dir);
    } catch (IOException ex) {
      osd("Screenshot failed: " + ex.getMessage());
      return;
    }
    String safe = title.replaceAll("[^\\p{L}\\p{N} ._-]+", "").trim();
    if (safe.isEmpty()) safe = "screenshot";
    String file = safe + " " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss")) + ".png";
    Path target = dir.resolve(file);
    mpv.request("screenshot-to-file", target.toString(), "subtitles").whenComplete((r, ex) ->
        SwingUtilities.invokeLater(() -> osd(ex == null ? "Screenshot saved to " + target : "Screenshot failed")));
  }

  private static Path picturesDir() {
    Path home = Paths.get(System.getProperty("user.home"));
    String xdg = System.getenv("XDG_PICTURES_DIR");
    if (xdg != null && !xdg.isBlank()) return Paths.get(xdg);
    Path p = home.resolve("Pictures");
    return Files.isDirectory(p) ? p : home;
  }

  // =====================================================================================
  // Torrent stats
  // =====================================================================================

  private void startStatsPoller() {
    statsThread = new Thread(() -> {
      while (!stopped) {
        TorrentStreamer.Stats s = torrent.stats();
        SwingUtilities.invokeLater(() -> {
          if (stopped) return;
          torrentStats = s;
          refreshHealth();
          if ("stream".equals(sideView)) refreshStreamPanel();
        });
        try {
          Thread.sleep(1000);
        } catch (InterruptedException ex) {
          return;
        }
      }
    }, "cosmistream-torrent-stats");
    statsThread.setDaemon(true);
    statsThread.start();
  }

  /** Bytes per second the stream needs at 1x (file size / duration), or NaN when unknown. */
  private double neededRate() {
    if (torrent == null || !(duration > 0)) return Double.NaN;
    return torrent.fileSize() / duration;
  }

  /**
   * Torrent health 0..4 from connected peers and from how the download rate compares with the stream's
   * bitrate (file size / duration); a fully downloaded file is always 4.
   */
  static int healthLevel(TorrentStreamer.Stats s, double neededBytesPerSec, double bufferedAheadSec) {
    if (s == null) return 0;
    if (s.progress() >= 0.999f) return 4;
    if (s.peers() <= 0) return 0;
    int byPeers = s.peers() >= 25 ? 4 : s.peers() >= 10 ? 3 : s.peers() >= 4 ? 2 : 1;
    if (!(neededBytesPerSec > 0)) return byPeers;
    double ratio = s.downloadRate() / neededBytesPerSec;
    int byRate = ratio >= 2.0 ? 4 : ratio >= 1.2 ? 3 : ratio >= 0.7 ? 2 : ratio > 0.05 ? 1 : 0;
    int level = (int) Math.round((byPeers + byRate) / 2.0);
    if (bufferedAheadSec >= 60) level = Math.max(level, 3); // well buffered: playback is safe for now
    return Math.max(1, Math.min(4, level));
  }

  static String healthName(int level) {
    return switch (level) {
      case 4 -> "Excellent";
      case 3 -> "Good";
      case 2 -> "Fair";
      case 1 -> "Weak";
      default -> "No peers";
    };
  }

  private static Color healthColor(int level) {
    return switch (level) {
      case 4, 3 -> Theme.EMERALD;
      case 2 -> Theme.GOLD;
      default -> Theme.DANGER;
    };
  }

  private void refreshHdrBadge() {
    boolean dv = dolbyVisionProfile != null;
    boolean moved = hdrBadge.set(HdrBadge.kindOf(videoParams, dv), HdrBadge.sentAsHdr(videoTargetParams),
        hdrStatus(videoParams, videoTargetParams, dv));
    if (moved && floating && streamActions.isVisible()) chromeLayer.relayout();
  }

  private void refreshHealth() {
    if (torrent == null) return;
    TorrentStreamer.Stats s = torrentStats;
    int level = healthLevel(s, neededRate(), cacheAhead);
    String nextText = s == null ? "Connecting\u2026" : s.peers() + (s.peers() == 1 ? " peer" : " peers");
    boolean textChanged = !I18n.display(nextText).equals(signalChip.getText());
    signalChip.set(level, nextText);
    if (textChanged && floating && streamActions.isVisible()) chromeLayer.relayout();
    signalChip.setToolTipText(s == null ? "Torrent health" : healthName(level) + " \u00B7 " + s.peers() + " peers ("
        + s.seeds() + " seeds) \u00B7 \u2193 " + rate(s.downloadRate()) + " \u00B7 \u2191 " + rate(s.uploadRate()));
  }

  // =====================================================================================
  // UI construction
  // =====================================================================================

  /** The title on screen, in the metadata language; file names, casting and Watch Together go by {@link #title}. */
  private String shownTitle() {
    Media m = ctx == null ? null : ctx.media();
    return m == null ? title : LocalTitles.in(title, m.imdbId(), m.title());
  }

  private void buildTopBar() {
    Theme.CircleIconButton back = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back (Esc)", 40);
    back.addActionListener(e -> goBack());
    nf(back);

    titleLabel.setText(Theme.plain(shownTitle()));
    titleLabel.setFont(Theme.font(Font.BOLD, 16f));
    titleLabel.setForeground(Theme.TEXT);
    statusLabel.setFont(Theme.font(Font.PLAIN, 12.5f));
    statusLabel.setForeground(Theme.TEXT_MUTED);
    JPanel titles = new JPanel();
    titles.setOpaque(false);
    titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
    titles.add(titleLabel);
    titles.add(Box.createVerticalStrut(2));
    titles.add(statusLabel);
    JPanel titleWrap = new JPanel(new GridBagLayout());
    titleWrap.setOpaque(false);
    titleWrap.add(titles);

    topLeft.add(back, BorderLayout.WEST);
    topLeft.add(titleWrap, BorderLayout.CENTER);

    hdrBadge.addActionListener(e -> {
      if (canChangeHdr()) showHdrMenu(null, hdrBadge);
      else toggleSide("stream");
    });
    streamActions.add(nf(hdrBadge));
    if (torrent != null) {
      signalChip.set(0, "Connecting\u2026");
      signalChip.addActionListener(e -> toggleSide("stream"));
      streamActions.add(nf(signalChip));
    } else {
      Theme.PillButton info = new Theme.PillButton("Stream", Theme.PillButton.Style.GLASS).compact().withIcon(Theme.Icon.INFO);
      info.setToolTipText("Stream details");
      info.addActionListener(e -> toggleSide("stream"));
      streamActions.add(nf(info));
    }
    if (ctx != null && !ctx.sources().isEmpty()) {
      Theme.PillButton sources = new Theme.PillButton("Sources", Theme.PillButton.Style.GLASS).compact().withIcon(Theme.Icon.LINK);
      sources.addActionListener(e -> toggleSide("sources"));
      streamActions.add(nf(sources));
    }
    wtBtn.setToolTipText("Watch Together (Syncplay room)");
    wtBtn.addActionListener(e -> openWatchTogetherDialog());
    streamActions.add(nf(wtBtn));

    if (ctx != null && ctx.channelGuide() != null && !ctx.channelGuide().channels().isEmpty()) {
      channelsBtn.withIcon(Theme.Icon.TV);
      channelsBtn.setToolTipText("Browse & switch Live TV channels (G)");
      channelsBtn.addActionListener(e -> openChannelGuideDialog());
      streamActions.add(nf(channelsBtn));
      Recording rec = ctx.channelGuide().recording();
      if (rec != null) {
        Theme.PillButton recBtn = new Theme.PillButton(rec.active() ? "Recording" : "Record", Theme.PillButton.Style.GLASS)
            .compact().withIcon(Theme.Icon.RECORD);
        recBtn.setToolTipText(rec.active() ? "Stop recording" : "Record this channel (Videos/CosmiStream/Recordings)");
        recBtn.addActionListener(e -> rec.toggle(recBtn, () -> {
          recBtn.setText(rec.active() ? "Recording" : "Record");
          recBtn.setToolTipText(rec.active() ? "Stop recording" : "Record this channel (Videos/CosmiStream/Recordings)");
        }));
        streamActions.add(nf(recBtn));
      }
    }

    if (ctx != null && !ctx.qualities().isEmpty()) {
      qualityBtn.setText("Quality: " + ctx.currentQuality());
      qualityBtn.compact();
      qualityBtn.withIcon(Theme.Icon.SLIDERS);
      qualityBtn.setToolTipText("Streaming quality (lower values transcode on the server)");
      qualityBtn.addActionListener(e -> pickQuality(qualityBtn));
      streamActions.add(nf(qualityBtn));
    }

    streamActions.setOpaque(false); // added to the bottom bar by buildControls(); only the title stays on top
    if (floating) {
      topLeft.setBorder(Theme.pad(10, 12, 10, 22));
      chromeLayer.add(topLeft);
    } else {
      topLeft.setBackground(Theme.BG);
      topBar.setBackground(Theme.BG);
      topBar.setBorder(Theme.pad(12, 18, 12, 18));
      topBar.add(topLeft, BorderLayout.WEST);
      add(topBar, BorderLayout.NORTH);
    }
  }

  private void buildStage() {
    stage.setBackground(Color.BLACK);
    videoCanvas.setBackground(Color.BLACK);
    videoCanvas.setFocusable(false);
    videoCanvas.setMinimumSize(Theme.dim(160, 90));
    MouseAdapter ma = videoMouse = new MouseAdapter() {
      @Override public void mouseMoved(MouseEvent e) { activity(); }
      @Override public void mouseDragged(MouseEvent e) {
        activity();
        if (pipMode && pipDragStartScreen != null && pipDragStartWin != null) {
          Point now = e.getLocationOnScreen();
          int dx = now.x - pipDragStartScreen.x;
          int dy = now.y - pipDragStartScreen.y;
          if (pipDragging || Math.abs(dx) + Math.abs(dy) >= 4) {
            pipDragging = true;
            frame.setLocation(pipDragStartWin.x + dx, pipDragStartWin.y + dy);
          }
        }
      }
      @Override public void mouseClicked(MouseEvent e) {
        activity();
        if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
          if (pipMode) setPip(false);
          else setFullscreen(!fullscreen);
        }
        requestFocusInWindow();
      }
      @Override public void mouseWheelMoved(MouseWheelEvent e) { changeVolume(-e.getWheelRotation() * 5); }
      @Override public void mousePressed(MouseEvent e) {
        if (e.isPopupTrigger()) {
          showPlayerMenu(e.getLocationOnScreen());
          return;
        }
        if (pipMode && SwingUtilities.isLeftMouseButton(e)) {
          pipDragStartScreen = e.getLocationOnScreen();
          pipDragStartWin = frame.getLocation();
          pipDragging = false;
        }
      }
      @Override public void mouseReleased(MouseEvent e) {
        if (e.isPopupTrigger()) {
          showPlayerMenu(e.getLocationOnScreen());
          return;
        }
        if (pipMode && pipDragStartScreen != null) {
          boolean moved = pipDragging;
          pipDragStartScreen = null;
          pipDragStartWin = null;
          pipDragging = false;
          if (moved) finishPipDrag();
        }
      }
    };
    videoCanvas.addMouseListener(ma);
    videoCanvas.addMouseMotionListener(ma);
    videoCanvas.addMouseWheelListener(ma);
    stage.add(videoCanvas, BorderLayout.CENTER);
    add(stage, BorderLayout.CENTER);
    addMouseMotionListener(ma);
  }

  private void openWatchTogetherDialog() {
    JDialog dlg = new JDialog(frame, "Watch Together", true);
    dlg.setResizable(false);
    JPanel root = new JPanel(new BorderLayout());
    root.setBackground(Theme.BG);
    root.setBorder(Theme.pad(16, 16, 16, 16));

    Theme.RoundedPanel card = new Theme.RoundedPanel(20, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    card.setLayout(new BorderLayout(0, 14));
    card.setBorder(Theme.pad(20, 22, 18, 22));

    WatchTogetherClient active = watchTogether;
    JLabel head = new JLabel(active != null && active.isConnected()
        ? "Watch Together  \u00B7  " + active.room() : "Watch Together (Syncplay)");
    head.setFont(Theme.font(Font.BOLD, 17f));
    head.setForeground(Theme.TEXT);
    card.add(head, BorderLayout.NORTH);

    JPanel body = new JPanel();
    body.setOpaque(false);
    body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));

    JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    foot.setOpaque(false);

    if (active != null && active.isConnected()) {
      JLabel srv = new JLabel("Server: " + active.server());
      srv.setFont(Theme.font(Font.PLAIN, 12.5f));
      srv.setForeground(Theme.TEXT_MUTED);
      srv.setAlignmentX(Component.LEFT_ALIGNMENT);

      List<String> mems = active.members();
      JLabel who = new JLabel("Watching (" + mems.size() + "): " + String.join(", ", mems));
      who.setFont(Theme.font(Font.BOLD, 13f));
      who.setForeground(Theme.TEXT);
      who.setAlignmentX(Component.LEFT_ALIGNMENT);

      JTextField chatIn = new JTextField();
      chatIn.setBackground(Theme.BG);
      chatIn.setForeground(Theme.TEXT);
      chatIn.setCaretColor(Theme.GOLD);
      chatIn.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createLineBorder(Theme.BORDER, 1), Theme.pad(8, 10, 8, 10)));
      Theme.PillButton sendBtn = new Theme.PillButton("Send", Theme.PillButton.Style.OUTLINE).compact();
      Runnable sendChat = () -> {
        String txt = chatIn.getText().trim();
        if (!txt.isEmpty()) {
          active.sendChat(txt);
          osd("You: " + txt);
          chatIn.setText("");
        }
      };
      chatIn.addActionListener(e -> sendChat.run());
      sendBtn.addActionListener(e -> sendChat.run());
      JPanel chatRow = new JPanel(new BorderLayout(8, 0));
      chatRow.setOpaque(false);
      chatRow.setAlignmentX(Component.LEFT_ALIGNMENT);
      chatRow.add(chatIn, BorderLayout.CENTER);
      chatRow.add(sendBtn, BorderLayout.EAST);

      body.add(srv);
      body.add(Box.createVerticalStrut(8));
      body.add(who);
      body.add(Box.createVerticalStrut(14));
      body.add(chatRow);

      Theme.PillButton copyBtn = new Theme.PillButton("Copy Room", Theme.PillButton.Style.OUTLINE).compact();
      copyBtn.addActionListener(e -> {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
            new java.awt.datatransfer.StringSelection(active.room()), null);
        copyBtn.setText("Copied!");
      });
      Theme.PillButton leaveBtn = new Theme.PillButton("Leave Room", Theme.PillButton.Style.OUTLINE).compact();
      leaveBtn.addActionListener(e -> {
        active.close();
        watchTogether = null;
        prefs.setProperty("wt.autojoin", "false");
        wtBtn.setText("Watch Together");
        if (floating && streamActions.isVisible()) chromeLayer.relayout();
        chromeLayer.relayout();
        osd("Left Watch Together room");
        dlg.dispose();
      });
      Theme.PillButton closeBtn = new Theme.PillButton("Done", Theme.PillButton.Style.PRIMARY_GOLD).compact();
      closeBtn.addActionListener(e -> dlg.dispose());
      foot.add(copyBtn);
      foot.add(leaveBtn);
      foot.add(closeBtn);
    } else {
      JTextField serverIn = wtField(prefs.getProperty("wt.server", "syncplay.pl:8999"));
      JTextField roomIn = wtField(prefs.getProperty("wt.room", "cosmi-" + (1000 + new java.util.Random().nextInt(9000))));
      JTextField userIn = wtField(prefs.getProperty("wt.user", System.getProperty("user.name", "CosmiStream")));
      JPasswordField passIn = new JPasswordField(prefs.getProperty("wt.pass", ""));
      passIn.setBackground(Theme.BG);
      passIn.setForeground(Theme.TEXT);
      passIn.setCaretColor(Theme.GOLD);
      passIn.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createLineBorder(Theme.BORDER, 1), Theme.pad(7, 10, 7, 10)));

      Theme.PillButton randBtn = new Theme.PillButton("Random", Theme.PillButton.Style.OUTLINE).compact();
      randBtn.addActionListener(e -> roomIn.setText("cosmi-" + (1000 + new java.util.Random().nextInt(9000))));
      JPanel roomRow = new JPanel(new BorderLayout(8, 0));
      roomRow.setOpaque(false);
      roomRow.setAlignmentX(Component.LEFT_ALIGNMENT);
      roomRow.add(roomIn, BorderLayout.CENTER);
      roomRow.add(randBtn, BorderLayout.EAST);

      body.add(wtLabel("Server (Syncplay host:port)"));
      body.add(serverIn);
      body.add(Box.createVerticalStrut(10));
      body.add(wtLabel("Room name (share with friends on PC or Android/TV)"));
      body.add(roomRow);
      body.add(Box.createVerticalStrut(10));
      body.add(wtLabel("Your display name"));
      body.add(userIn);
      body.add(Box.createVerticalStrut(10));
      body.add(wtLabel("Server password (optional, blank for syncplay.pl)"));
      body.add(passIn);

      Theme.PillButton cancelBtn = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
      cancelBtn.addActionListener(e -> dlg.dispose());
      Theme.PillButton joinBtn = new Theme.PillButton("Join Room", Theme.PillButton.Style.PRIMARY_GOLD).compact();
      joinBtn.addActionListener(e -> {
        String srv = serverIn.getText().trim();
        String rm = roomIn.getText().trim();
        String usr = userIn.getText().trim();
        String pw = new String(passIn.getPassword());
        if (srv.isEmpty() || rm.isEmpty() || usr.isEmpty()) return;
        prefs.setProperty("wt.server", srv);
        prefs.setProperty("wt.room", rm);
        prefs.setProperty("wt.user", usr);
        if (pw.isEmpty()) prefs.remove("wt.pass"); else prefs.setProperty("wt.pass", pw);
        joinWatchTogether(srv, rm, usr, pw);
        dlg.dispose();
      });
      foot.add(cancelBtn);
      foot.add(joinBtn);
    }

    card.add(body, BorderLayout.CENTER);
    card.add(foot, BorderLayout.SOUTH);
    root.add(card, BorderLayout.CENTER);
    dlg.setContentPane(root);
    Theme.fitDialog(dlg, 470, active != null && active.isConnected() ? 235 : 375);
    dlg.setLocationRelativeTo(frame);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    dlg.setVisible(true);
    requestFocusInWindow();
  }

  private static JLabel wtLabel(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.BOLD, 12f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(0, 0, 4, 0));
    return l;
  }

  private static JTextField wtField(String value) {
    JTextField f = new JTextField(value);
    f.setBackground(Theme.BG);
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 13f));
    f.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER, 1), Theme.pad(7, 10, 7, 10)));
    f.setAlignmentX(Component.LEFT_ALIGNMENT);
    return f;
  }

  private void joinWatchTogether(String server, String room, String username, String password) {
    if (watchTogether != null) watchTogether.close();
    wtBtn.setText("Connecting\u2026");
    chromeLayer.relayout();
    WatchTogetherClient client = new WatchTogetherClient(server, room, username, password,
        new WatchTogetherClient.PlaybackSnapshot() {
          @Override public double positionSeconds() { return Double.isNaN(pos) ? 0.0 : pos; }
          @Override public double durationSeconds() { return Double.isNaN(duration) ? 0.0 : duration; }
          @Override public boolean isPaused() { return paused; }
          // Settings -> Watch Together -> "Hide what I'm watching" sends a generic name instead of the title.
          @Override public String fileName() {
            return "true".equalsIgnoreCase(prefs.getProperty("wt.hideTitle", "false")) ? "" : title;
          }
        },
        new WatchTogetherClient.Listener() {
          @Override public void onConnected(String r, String u, List<String> mems) {
            SwingUtilities.invokeLater(() -> {
              if (stopped) return;
              wtBtn.setText("Sync \u00B7 " + r + " (" + mems.size() + ")");
              chromeLayer.relayout();
              osd("Joined Watch Together: " + r);
            });
          }
          @Override public void onMembersChanged(List<String> mems) {
            SwingUtilities.invokeLater(() -> {
              if (stopped || watchTogether == null) return;
              wtBtn.setText("Sync \u00B7 " + watchTogether.room() + " (" + mems.size() + ")");
              if (floating && streamActions.isVisible()) chromeLayer.relayout();
              chromeLayer.relayout();
            });
          }
          @Override public void onRemoteState(double positionSec, boolean remotePaused, boolean doSeek, String setBy) {
            SwingUtilities.invokeLater(() -> {
              if (stopped || mpv == null) return;
              if (doSeek) {
                pos = positionSec;
                cmd("seek", Math.max(0.0, positionSec), "absolute");
              }
              if (remotePaused != paused) {
                set("pause", remotePaused);
              }
              if (setBy != null && !setBy.isBlank()) {
                osd(setBy + (doSeek ? " seeked to " + fmt(positionSec) : (remotePaused ? " paused" : " resumed")));
              }
            });
          }
          @Override public void onNotice(String message) {
            // Only our own notices are translated: the others carry chat text and server messages.
            SwingUtilities.invokeLater(() -> { if (!stopped) osd(noTls(message) ? I18n.display(message) : message); });
          }
          @Override public void onDisconnected(String reason) {
            SwingUtilities.invokeLater(() -> {
              if (stopped) return;
              watchTogether = null;
              wtBtn.setText("Watch Together");
        if (floating && streamActions.isVisible()) chromeLayer.relayout();
              chromeLayer.relayout();
              // A refused plain-text connection is its own complete, translated sentence.
              osd(noTls(reason) ? I18n.display(reason) : "Watch Together disconnected: " + reason);
            });
          }
        });
    watchTogether = client;
    client.connectAsync();
  }

  private static boolean noTls(String s) {
    return s.startsWith("Watch Together: ") && s.contains(" doesn't support TLS ");
  }

  /** Replaces the video canvas with a "playing in mpv's window" panel (remote-control mode). */
  private void showRemotePanel() {
    stage.remove(videoCanvas);
    JPanel remote = new JPanel(new GridBagLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setPaint(new RadialGradientPaint(w * 0.5f, h * 0.45f, Math.max(w, h) * 0.6f,
            new float[]{0f, 1f}, new Color[]{Theme.alpha(Theme.GOLD, 40), new Color(6, 8, 15)}));
        g2.fillRect(0, 0, w, h);
        g2.dispose();
      }
    };
    JPanel col = new JPanel();
    col.setOpaque(false);
    col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
    JComponent icon = Theme.iconLabel(Theme.Icon.EXTERNAL, 40, Theme.GOLD);
    icon.setAlignmentX(Component.CENTER_ALIGNMENT);
    boolean isVlc = mpv != null && mpv.isVlc();
    boolean isWayland = !isVlc && EmbeddedMpv.isWaylandAvailable();
    JLabel head = new JLabel(isVlc ? "Playing in VLC (fallback)"
        : isWayland ? "Playing in native Wayland mpv window" : "Playing in the mpv window");
    head.setFont(Theme.font(Font.BOLD, 20f));
    head.setForeground(Theme.TEXT);
    head.setAlignmentX(Component.CENTER_ALIGNMENT);
    JLabel note = new JLabel(isVlc
        ? "<html><div style='text-align:center;width:440px'>VLC opened its own video window as a fallback to mpv. "
            + "These controls, tracks and stream stats still drive playback.</div></html>"
        : isWayland
            ? "<html><div style='text-align:center;width:440px'>mpv is running natively on Wayland (with fractional scaling, "
                + "VRR and Wayland HDR support). CosmiStream controls, tracks, online subtitles, skip intro, Watch Together "
                + "and Trakt/tracker scrobbling all stay active here over IPC.</div></html>"
            : "<html><div style='text-align:center;width:440px'>mpv opened its own video window. "
                + "These controls, tracks, online subtitles and stream stats still drive playback over IPC.</div></html>");
    note.setFont(Theme.font(Font.PLAIN, 13f));
    note.setForeground(Theme.TEXT_MUTED);
    note.setAlignmentX(Component.CENTER_ALIGNMENT);
    col.add(icon);
    col.add(Box.createVerticalStrut(14));
    col.add(head);
    col.add(Box.createVerticalStrut(8));
    col.add(note);
    remote.add(col);
    stage.add(remote, BorderLayout.CENTER);
    stage.revalidate();
    stage.repaint();
  }

  private void buildControls() {
    controlsBar.setBackground(Theme.BG);
    controlsBar.setBorder(floating ? Theme.pad(10, 22, 14, 22) : Theme.pad(10, 24, 16, 24));

    // Row 1: elapsed | seek bar | time left (click: total). Live streams show a LIVE chip instead.
    for (JLabel l : new JLabel[]{elapsedLabel, remainingLabel}) {
      l.setFont(Theme.font(Font.BOLD, 12.5f));
      l.setForeground(Theme.TEXT_MUTED);
      l.setPreferredSize(Theme.dim(56, 22));
    }
    remainingLabel.setHorizontalAlignment(SwingConstants.RIGHT);
    remainingLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    remainingLabel.setToolTipText("Show time left / total");
    remainingLabel.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        showRemaining = !showRemaining;
        refreshAll();
      }
    });
    seekRow.setOpaque(false);
    seekRow.add(elapsedLabel, BorderLayout.WEST);
    seekRow.add(seekBar, BorderLayout.CENTER);
    seekRow.add(remainingLabel, BorderLayout.EAST);
    controlsBar.add(seekRow, BorderLayout.NORTH);

    // Row 2: volume + speed + badges (left) | hero transport (center) | tracks + tools + fullscreen (right)
    playBtn.setActive(true);
    playBtn.addActionListener(e -> togglePause());
    GlyphButton back10 = new GlyphButton(Glyph.BACK10, "Back 10 s (\u2190)", 42);
    back10.addActionListener(e -> seekRelative(-10));
    GlyphButton fwd10 = new GlyphButton(Glyph.FWD10, "Forward 10 s (\u2192)", 42);
    fwd10.addActionListener(e -> seekRelative(10));
    muteBtn.addActionListener(e -> toggleMute());

    speedChipBtn.setToolTipText("Playback speed ([ / ] to step)");
    speedChipBtn.addActionListener(e -> {
      stepSpeed(1);
      if (speed >= 2.0) set("speed", 1.0);
    });
    vlcBadge.setVisible(false);

    JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    left.setOpaque(false);
    left.add(nf(muteBtn));
    left.add(volumeBar);
    left.add(Box.createHorizontalStrut(4));
    left.add(nf(speedChipBtn));
    liveJumpBtn.setToolTipText("Jump back to Live edge (L)");
    liveJumpBtn.addActionListener(e -> jumpToLive());
    liveJumpBtn.setVisible(false);
    left.add(nf(liveJumpBtn));
    left.add(vlcBadge);

    boolean hasChannels = ctx != null && ctx.channelGuide() != null && ctx.channelGuide().channels().size() > 1;
    prevChBtn.setToolTipText("Previous channel (PgDn / P)");
    prevChBtn.addActionListener(e -> switchChannelBy(-1));
    nextChBtn.setToolTipText("Next channel (PgUp / N)");
    nextChBtn.addActionListener(e -> switchChannelBy(1));

    JPanel center = new JPanel(new FlowLayout(FlowLayout.CENTER, 12, 0));
    center.setOpaque(false);
    if (hasChannels) center.add(nf(prevChBtn));
    center.add(nf(back10));
    center.add(nf(playBtn));
    center.add(nf(fwd10));
    if (hasChannels) center.add(nf(nextChBtn));

    skipIntroBtn.compact();
    skipIntroBtn.withIcon(Theme.Icon.SKIP_NEXT);
    skipIntroBtn.setHorizontalTextPosition(SwingConstants.LEADING);
    skipIntroBtn.setToolTipText("Skip to the end of the intro chapter (I)");
    skipIntroBtn.setVisible(false);
    skipIntroBtn.addActionListener(e -> skipIntro());

    bufferingBadge.setVisible(false);
    GlyphButton subsBtn = new GlyphButton(Glyph.SUBTITLES, "Audio & subtitles (T)", 40);
    subsBtn.setToolTipText("Audio, subtitles & video (T)");
    subsBtn.addActionListener(e -> toggleSide("tracks"));
    GlyphButton shotBtn = new GlyphButton(Glyph.CAMERA, "Screenshot (S)", 40);
    shotBtn.addActionListener(e -> takeScreenshot());
    fullscreenBtn.addActionListener(e -> setFullscreen(!fullscreen));

    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    right.setOpaque(false);
    right.add(streamActions);
    right.add(bufferingBadge);
    right.add(nf(skipIntroBtn));
    right.add(nf(subsBtn));
    right.add(nf(shotBtn));
    castBtn.addActionListener(e -> showShareCastMenu(castBtn));
    right.add(nf(castBtn));
    Theme.CircleIconButton externalBtn = new Theme.CircleIconButton(Theme.Icon.EXTERNAL, "Open in external player", 40);
    externalBtn.addActionListener(e -> handOffToExternalPlayer());
    right.add(nf(externalBtn));
    pipBtn.addActionListener(e -> setPip(!pipMode));
    right.add(nf(pipBtn));
    right.add(nf(fullscreenBtn));

    JPanel row = new JPanel(new SidesCenterLayout(12));
    row.setOpaque(false);
    row.setBorder(Theme.pad(4, 0, 0, 0));
    row.add(center(left));   // order matters: left, center, right
    row.add(center(center));
    row.add(center(right));
    controlsBar.add(row, BorderLayout.CENTER);

    // "Up next" card
    upNextBar.setBackground(Theme.SURFACE);
    upNextBar.setBorder(floating ? Theme.pad(14, 18, 14, 16)
        : BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
            Theme.pad(10, 22, 10, 22)));
    JPanel unText = new JPanel();
    unText.setOpaque(false);
    unText.setLayout(new BoxLayout(unText, BoxLayout.Y_AXIS));
    JLabel unHead = new JLabel("UP NEXT");
    unHead.setFont(Theme.tracked(Font.BOLD, 11f, 0.08f));
    unHead.setForeground(Theme.GOLD);
    upNextTitle.setFont(Theme.font(Font.BOLD, 15f));
    upNextTitle.setForeground(Theme.TEXT);
    upNextNote.setFont(Theme.font(Font.PLAIN, 12.5f));
    upNextNote.setForeground(Theme.TEXT_MUTED);
    unText.add(unHead);
    unText.add(Box.createVerticalStrut(2));
    unText.add(upNextTitle);
    unText.add(Box.createVerticalStrut(2));
    unText.add(upNextNote);
    Theme.PillButton unPlay = new Theme.PillButton("Play now", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLAY);
    unPlay.addActionListener(e -> playUpNext());
    Theme.PillButton unCancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    unCancel.addActionListener(e -> cancelUpNext());
    JPanel unButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    unButtons.setOpaque(false);
    unButtons.add(nf(unCancel));
    unButtons.add(nf(unPlay));
    upNextBar.add(Theme.iconLabel(Theme.Icon.SKIP_NEXT, 26, Theme.GOLD), BorderLayout.WEST);
    upNextBar.add(unText, BorderLayout.CENTER);
    upNextBar.add(center(unButtons), BorderLayout.EAST);
    upNextBar.setVisible(false);

    // SponsorBlock "Skipped sponsor · Undo" toast / "Skip" offer
    skipBar.setBackground(Theme.SURFACE);
    skipBar.setBorder(floating ? Theme.pad(10, 16, 10, 12)
        : BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
            Theme.pad(8, 22, 8, 22)));
    skipBarText.setFont(Theme.font(Font.BOLD, 14f));
    skipBarText.setForeground(Theme.TEXT);
    skipBarBtn.compact();
    skipBarBtn.addActionListener(e -> {
      Runnable r = skipBarAction;
      if (r != null) r.run();
      requestFocusInWindow();
    });
    skipBar.add(Theme.iconLabel(Theme.Icon.SKIP_NEXT, 22, Theme.GOLD), BorderLayout.WEST);
    skipBar.add(skipBarText, BorderLayout.CENTER);
    skipBar.add(center(nf(skipBarBtn)), BorderLayout.EAST);
    skipBar.setVisible(false);

    if (floating) {
      buildLoadingCard();
      buildPipHud();
      ratingCard.setVisible(false);
      chromeLayer.add(ratingCard);
      chromeLayer.add(controlsBar);
      chromeLayer.add(skipBar);
      chromeLayer.add(upNextBar);
      chromeLayer.add(pipTopCard);
      chromeLayer.add(pipTopRightCard);
      chromeLayer.add(pipBottomCard);
      return;
    }
    buildPipHud();
    JPanel bars = new JPanel();
    bars.setOpaque(false);
    bars.setLayout(new BoxLayout(bars, BoxLayout.Y_AXIS));
    bars.add(skipBar);
    bars.add(upNextBar);
    bars.add(pipBottomCard);
    JPanel south = new JPanel(new BorderLayout());
    south.setOpaque(false);
    south.add(bars, BorderLayout.NORTH);
    south.add(controlsBar, BorderLayout.CENTER);
    add(south, BorderLayout.SOUTH);
  }

  /** Builds the compact floating Picture-in-Picture mini-HUD (title pill, top actions, slim bottom dock). */
  private void buildPipHud() {
    pipTopCard.setBackground(Theme.BG);
    pipTopCard.setBorder(Theme.pad(5, 10, 5, 10));
    pipTopCard.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
    pipTitleLabel.setText(Theme.plain(shownTitle()));
    pipTitleLabel.setFont(Theme.font(Font.BOLD, 12.5f));
    pipTitleLabel.setForeground(Theme.TEXT);
    pipLiveDot.setFont(Theme.font(Font.BOLD, 10.5f));
    pipLiveDot.setForeground(Theme.DANGER);
    pipLiveDot.setVisible(false);
    pipTopCard.add(pipLiveDot, BorderLayout.WEST);
    pipTopCard.add(pipTitleLabel, BorderLayout.CENTER);
    installPipDrag(pipTopCard);
    installPipDrag(pipTitleLabel);
    pipTopCard.setVisible(false);

    pipTopRightCard.setBackground(Theme.BG);
    pipTopRightCard.setBorder(Theme.pad(4, 6, 4, 6));
    pipSizeBtn.setFont(Theme.font(Font.BOLD, 11f));
    pipSizeBtn.setToolTipText("Cycle PiP size (S / M / L)");
    pipSizeBtn.addActionListener(e -> cyclePipSize());
    pipRestoreTopBtn.addActionListener(e -> setPip(false));
    pipCloseTopBtn.addActionListener(e -> goBack());
    pipTopRightCard.add(nf(pipSizeBtn));
    pipTopRightCard.add(nf(pipRestoreTopBtn));
    pipTopRightCard.add(nf(pipCloseTopBtn));
    pipTopRightCard.setVisible(false);

    pipBottomCard.setBackground(Theme.BG);
    pipBottomCard.setBorder(floating ? Theme.pad(6, 10, 7, 10) : Theme.pad(6, 12, 8, 12));
    pipBottomCard.add(pipSeekBar, BorderLayout.NORTH);

    pipPlayBtn.setActive(true);
    pipPlayBtn.addActionListener(e -> togglePause());
    pipMuteBtn.addActionListener(e -> toggleMute());
    pipBackBtn.addActionListener(e -> seekRelative(-10));
    pipFwdBtn.addActionListener(e -> seekRelative(10));
    pipCornerBtn.addActionListener(e -> cyclePipCorner());
    pipExitBtn.setActive(true);
    pipExitBtn.addActionListener(e -> setPip(false));

    pipTimeLabel.setFont(Theme.font(Font.BOLD, 11.5f));
    pipTimeLabel.setForeground(Theme.TEXT_MUTED);
    pipTimeLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    pipTimeLabel.setToolTipText("Show elapsed / remaining time");
    pipTimeLabel.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        if (fileLoaded && !(duration > 0)) jumpToLive();
        else {
          showRemaining = !showRemaining;
          refreshAll();
        }
      }
    });

    JPanel pipLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));
    pipLeft.setOpaque(false);
    pipLeft.add(nf(pipMuteBtn));
    pipLeft.add(pipTimeLabel);

    JPanel pipCenter = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 0));
    pipCenter.setOpaque(false);
    pipCenter.add(nf(pipBackBtn));
    pipCenter.add(nf(pipPlayBtn));
    pipCenter.add(nf(pipFwdBtn));

    JPanel pipRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
    pipRight.setOpaque(false);
    pipRight.add(nf(pipCornerBtn));
    pipRight.add(nf(pipExitBtn));

    JPanel pipRow = new JPanel(new BorderLayout(4, 0));
    pipRow.setOpaque(false);
    pipRow.add(center(pipLeft), BorderLayout.WEST);
    pipRow.add(center(pipCenter), BorderLayout.CENTER);
    pipRow.add(center(pipRight), BorderLayout.EAST);
    pipBottomCard.add(pipRow, BorderLayout.CENTER);
    pipBottomCard.setVisible(false);
  }

  /** Allows dragging the PiP window from any compact header element, with magnetic corner snap on release. */
  private void installPipDrag(Component c) {
    MouseAdapter drag = new MouseAdapter() {
      @Override public void mousePressed(MouseEvent e) {
        if (!pipMode || !SwingUtilities.isLeftMouseButton(e)) return;
        pipDragStartScreen = e.getLocationOnScreen();
        pipDragStartWin = frame.getLocation();
        pipDragging = false;
      }
      @Override public void mouseDragged(MouseEvent e) {
        if (!pipMode || pipDragStartScreen == null || pipDragStartWin == null) return;
        Point now = e.getLocationOnScreen();
        int dx = now.x - pipDragStartScreen.x;
        int dy = now.y - pipDragStartScreen.y;
        if (pipDragging || Math.abs(dx) + Math.abs(dy) >= 3) {
          pipDragging = true;
          frame.setLocation(pipDragStartWin.x + dx, pipDragStartWin.y + dy);
        }
      }
      @Override public void mouseReleased(MouseEvent e) {
        if (!pipMode || pipDragStartScreen == null) return;
        boolean moved = pipDragging;
        pipDragStartScreen = null;
        pipDragStartWin = null;
        pipDragging = false;
        if (moved) finishPipDrag();
      }
      @Override public void mouseClicked(MouseEvent e) {
        if (pipMode && e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) setPip(false);
      }
    };
    c.addMouseListener(drag);
    c.addMouseMotionListener(drag);
  }

  private void finishPipDrag() {
    GraphicsConfiguration gc = frame.getGraphicsConfiguration() != null
        ? frame.getGraphicsConfiguration()
        : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
    Rectangle screen = gc.getBounds();
    Insets ins = Toolkit.getDefaultToolkit().getScreenInsets(gc);
    Rectangle snapped = PipGeometry.clampAndSnap(frame.getBounds(), screen, ins, PipGeometry.MARGIN, PipGeometry.SNAP_THRESHOLD);
    frame.setBounds(snapped);
    pipCorner = PipGeometry.nearestCorner(snapped, screen, ins);
    pipWidth = snapped.width;
    savePipPrefs();
    SwingUtilities.invokeLater(this::syncChrome);
  }

  private void cyclePipSize() {
    if (!pipMode) return;
    GraphicsConfiguration gc = frame.getGraphicsConfiguration() != null
        ? frame.getGraphicsConfiguration()
        : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
    Rectangle screen = gc.getBounds();
    Insets ins = Toolkit.getDefaultToolkit().getScreenInsets(gc);
    Rectangle usable = PipGeometry.usable(screen, ins);
    pipCorner = PipGeometry.nearestCorner(frame.getBounds(), screen, ins);
    pipWidth = PipGeometry.nextSizePreset(frame.getWidth(), usable.width);
    applyPipBounds();
    savePipPrefs();
    osd("PiP " + PipGeometry.sizeLabel(pipWidth));
  }

  private void setPipSizePreset(int width) {
    pipWidth = width;
    if (pipMode) {
      applyPipBounds();
      savePipPrefs();
    }
  }

  private void cyclePipCorner() {
    if (!pipMode) return;
    pipCorner = pipCorner.next();
    applyPipBounds();
    savePipPrefs();
  }

  private void setPipCorner(PipGeometry.Corner corner) {
    pipCorner = corner;
    if (pipMode) {
      applyPipBounds();
      savePipPrefs();
    }
  }

  private void applyPipBounds() {
    GraphicsConfiguration gc = frame.getGraphicsConfiguration() != null
        ? frame.getGraphicsConfiguration()
        : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
    Rectangle screen = gc.getBounds();
    Insets ins = Toolkit.getDefaultToolkit().getScreenInsets(gc);
    Rectangle r = PipGeometry.boundsFor(screen, ins, pipWidth, PipGeometry.aspectOf(videoParams), pipCorner, PipGeometry.MARGIN);
    frame.setExtendedState(Frame.NORMAL);
    frame.setBounds(r);
    pipSizeBtn.setText(PipGeometry.sizeLabel(r.width));
    SwingUtilities.invokeLater(this::syncChrome);
  }

  private void savePipPrefs() {
    if (prefs == null) return;
    prefs.setProperty("player.pip.corner", pipCorner.code);
    prefs.setProperty("player.pip.width", Integer.toString(Math.max(PipGeometry.MIN_WIDTH, pipWidth)));
  }

  /** Centered cosmic buffering card (mid-playback) + full-stage Cosmic Opening Animation (initial open). */
  private void buildLoadingCard() {
    loadingCard.setBorder(Theme.pad(16, 20, 16, 26));
    loadingTitle.setFont(Theme.font(Font.BOLD, 15.5f));
    loadingTitle.setForeground(Theme.TEXT);
    loadingStatus.setFont(Theme.font(Font.PLAIN, 13f));
    loadingStatus.setForeground(Theme.TEXT_MUTED);
    JPanel words = new JPanel();
    words.setOpaque(false);
    words.setLayout(new BoxLayout(words, BoxLayout.Y_AXIS));
    words.add(loadingTitle);
    words.add(Box.createVerticalStrut(4));
    words.add(loadingStatus);
    loadingCard.add(center(spinner), BorderLayout.WEST);
    loadingCard.add(center(words), BorderLayout.CENTER);
    loadingCard.setVisible(false);
    chromeLayer.add(loadingCard);

    Media m = ctx == null ? null : ctx.media();
    String imdb = m == null ? null : m.imdbId();
    String bgUrl = imdb == null ? null : MediaCatalog.BACKGROUNDS.get(imdb);
    String logoUrl = LocalTitles.logo(imdb, m == null ? null : m.title());
    openingStage = new CosmicOpeningStage(shownTitle(), subtitle, bgUrl, logoUrl, () -> {
      if (floating) chromeLayer.relayout();
    });
    chromeLayer.add(openingStage);
  }

  /** Wraps {@code c} so it is vertically centered in a BorderLayout slot. */
  private static JComponent center(JComponent c) {
    JPanel p = new JPanel(new GridBagLayout());
    p.setOpaque(false);
    p.add(c);
    return p;
  }

  private void buildSidePanel() {
    sidePanel.setBackground(Theme.SIDEBAR);
    sidePanel.setPreferredSize(new Dimension(SIDE_WIDTH, Theme.s(10)));
    if (!floating) sidePanel.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, Theme.BORDER));

    JPanel head = new JPanel(new BorderLayout(8, 0));
    head.setOpaque(false);
    head.setBorder(Theme.pad(14, 16, 10, 12));
    boolean hasSources = ctx != null && !ctx.sources().isEmpty();
    JPanel tabs = new JPanel(new GridLayout(0, hasSources ? 3 : 4, Theme.s(4), Theme.s(4))); // five: two lines
    tabs.setOpaque(false);
    tabs.setBorder(Theme.pad(10, 0, 0, 0));
    for (TypeTab c : new TypeTab[]{audioTab, subsTab, videoTab, streamTab}) tabs.add(nf(c));
    if (hasSources) tabs.add(nf(sourcesTab));
    sourcesTab.addActionListener(e -> showSide("sources"));
    audioTab.addActionListener(e -> showSide("audio"));
    subsTab.addActionListener(e -> showSide("subs"));
    videoTab.addActionListener(e -> showSide("video"));
    streamTab.addActionListener(e -> showSide("stream"));
    Theme.CircleIconButton close = new Theme.CircleIconButton(Theme.Icon.CLOSE, "Close panel", 30);
    close.addActionListener(e -> toggleSide(sideView));
    JLabel headTitle = new JLabel("Tracks & stream");
    headTitle.setFont(Theme.font(Font.BOLD, 14f));
    headTitle.setForeground(Theme.TEXT);
    head.add(headTitle, BorderLayout.CENTER);
    head.add(nf(close), BorderLayout.EAST);
    head.add(tabs, BorderLayout.SOUTH);
    sidePanel.add(head, BorderLayout.NORTH);

    for (Theme.ScrollColumn c : new Theme.ScrollColumn[]{audioColumn, subsColumn, videoColumn, streamColumn, sourcesColumn}) {
      c.setBorder(Theme.pad(4, 16, 18, 14));
    }
    buildStreamColumn();
    sideBody.setOpaque(false);
    sideBody.add(Theme.modernScroll(audioColumn, false), "audio");
    sideBody.add(Theme.modernScroll(subsColumn, false), "subs");
    sideBody.add(Theme.modernScroll(videoColumn, false), "video");
    sideBody.add(Theme.modernScroll(streamColumn, false), "stream");
    sideBody.add(Theme.modernScroll(sourcesColumn, false), "sources");
    sidePanel.add(sideBody, BorderLayout.CENTER);
    sidePanel.setVisible(false);
    if (floating) chromeLayer.add(sidePanel);
    else stage.add(sidePanel, BorderLayout.EAST);
    rebuildTracksPanel();
  }

  private void toggleSide(String view) {
    if ("tracks".equals(view)) {
      // The tracks shortcut toggles the panel when any track tab is open, else reopens the last one used.
      view = isTrackView(sideView) ? sideView : lastTrackView;
    }
    if (sidePanel.isVisible() && view != null && view.equals(sideView)) {
      sidePanel.setVisible(false);
      sideView = null;
    } else {
      showSide(view == null ? lastTrackView : view);
    }
    stage.revalidate();
    stage.repaint();
    chromeLayer.relayout();
    requestFocusInWindow();
  }

  private static boolean isTrackView(String v) { return "audio".equals(v) || "subs".equals(v) || "video".equals(v); }

  private void showSide(String view) {
    if ("tracks".equals(view)) view = lastTrackView;
    if (isTrackView(view)) lastTrackView = view;
    sideView = view;
    sideCards.show(sideBody, view);
    audioTab.setActive("audio".equals(view));
    subsTab.setActive("subs".equals(view));
    videoTab.setActive("video".equals(view));
    streamTab.setActive("stream".equals(view));
    sourcesTab.setActive("sources".equals(view));
    if (!sidePanel.isVisible()) {
      sidePanel.setVisible(true);
      stage.revalidate();
      chromeLayer.relayout();
    }
    if ("stream".equals(view)) refreshStreamPanel();
    if ("sources".equals(view)) rebuildSources();
    requestFocusInWindow();
  }

  /** The Sources tab: the title's source list as it is now (add-ons may have answered since playback began). */
  private void rebuildSources() {
    List<SourceRow> rows = ctx == null ? List.of() : ctx.sources();
    sourcesColumn.removeAll();
    rowAccent = Theme.GOLD;
    String now = null;
    for (SourceRow r : rows) if (r.current()) now = r.label();
    typeBanner(sourcesColumn, I18n.t("Sources"), String.valueOf(rows.size()), now, Theme.GOLD);
    for (SourceRow r : rows) {
      sourcesColumn.add(new OptionRow(r.label(), r.details(), r.current(), () -> {
        if (!r.current() && !stopped) ctx.switchSource(r, Double.isNaN(pos) ? 0 : pos, duration);
      }));
    }
    sourcesColumn.revalidate();
    sourcesColumn.repaint();
  }

  // ---------------------------------------------------------------- tracks panel

  private void rebuildTracksPanel() {
    List<MpvTracks.Track> subs = MpvTracks.ofType(tracks, "sub");
    List<MpvTracks.Track> audio = MpvTracks.ofType(tracks, "audio");
    List<MpvTracks.Track> video = MpvTracks.ofType(tracks, "video");
    audioTab.setCount(audio.size());
    subsTab.setCount(subs.size());
    videoTab.setCount(video.size());

    // ---- Subtitles
    subsColumn.removeAll();
    rowAccent = subsAccent();
    typeBanner(subsColumn, "Subtitles", subs.isEmpty() ? "None in this stream" : subs.size() + " available",
        activeLabel(subs, sid, "Off"), subsAccent());
    subsColumn.add(new OptionRow("Off", "No subtitles", sid == 0, () -> selectTrack("sub", 0)));
    for (MpvTracks.Track t : subs) {
      subsColumn.add(new OptionRow(t.label(), t.details(), t.id() == sid, () -> selectTrack("sub", t.id())));
    }
    addOnlineSection();
    sectionHeader(subsColumn, "Timing", null, subsAccent());
    subsColumn.add(stepper("Subtitle delay", subDelayLabel, () -> stepSubDelay(-0.1), () -> stepSubDelay(0.1),
        () -> { subDelayTouched = true; set("sub-delay", 0); osd("Subtitle delay 0 ms"); }));

    // ---- Audio
    audioColumn.removeAll();
    rowAccent = AUDIO_ACCENT;
    typeBanner(audioColumn, "Audio", audio.isEmpty() ? (fileLoaded ? "No audio" : "Loading\u2026") : audio.size() + " available",
        activeLabel(audio, aid, null), AUDIO_ACCENT);
    for (MpvTracks.Track t : audio) {
      audioColumn.add(new OptionRow(t.label(), t.details(), t.id() == aid, () -> selectTrack("audio", t.id())));
    }
    sectionHeader(audioColumn, "Timing", null, AUDIO_ACCENT);
    audioColumn.add(stepper("Audio delay", audioDelayLabel, () -> stepAudioDelay(-0.1), () -> stepAudioDelay(0.1),
        () -> { set("audio-delay", 0); osd("Audio delay 0 ms"); }));

    // ---- Video
    videoColumn.removeAll();
    rowAccent = VIDEO_ACCENT;
    List<MpvTracks.Track> realVideo = new ArrayList<>();
    for (MpvTracks.Track t : video) if (!t.image()) realVideo.add(t);
    typeBanner(videoColumn, "Video", video.isEmpty() ? (fileLoaded ? "No video" : "Loading\u2026")
        : video.size() + (video.size() == 1 ? " track" : " tracks"), activeLabel(video, vid, null), VIDEO_ACCENT);
    for (MpvTracks.Track t : video) {
      videoColumn.add(new OptionRow(t.label(), t.details(), t.id() == vid, () -> selectTrack("video", t.id())));
    }
    if (!video.isEmpty() && realVideo.isEmpty()) {
      videoColumn.add(new OptionRow("Off", "Audio only", vid == 0, () -> selectTrack("video", 0)));
    }
    if (canChangeHdr()) {
      sectionHeader(videoColumn, "HDR", null, VIDEO_ACCENT);
      String cur = hdrPolicyOf(prefs);
      for (String p : HDR_POLICIES) {
        String about = switch (p) {
          case "PASSTHROUGH" -> "Sends HDR to the screen as it is";
          case "TONE_MAP" -> "Adapts HDR scene by scene to what the screen can show";
          case "FORCE_SDR" -> "Always shows HDR video as SDR";
          default -> "HDR when the screen supports it";
        };
        videoColumn.add(new OptionRow(I18n.display(hdrLabel(p)), I18n.display(about), p.equals(cur), () -> setHdrPolicy(p)));
      }
    }
    sectionHeader(videoColumn, "Playback", null, VIDEO_ACCENT);
    videoColumn.add(stepper("Speed", speedLabel, () -> stepSpeed(-1), () -> stepSpeed(1),
        () -> { set("speed", 1.0); osd("Speed 1\u00D7"); }));
    rowAccent = Theme.GOLD;

    refreshTrackLabels();
    for (JComponent c : new JComponent[]{audioColumn, subsColumn, videoColumn}) {
      c.revalidate();
      c.repaint();
    }
  }

  /** Label of the active track among {@code list}, or {@code offLabel} when none (id 0) is selected. */
  private static String activeLabel(List<MpvTracks.Track> list, long activeId, String offLabel) {
    for (MpvTracks.Track t : list) if (t.id() == activeId) return t.label();
    return activeId == 0 ? offLabel : null;
  }

  /** Coloured heading at the top of a track tab: accent bar, title, count and what's playing now. */
  private static void typeBanner(JPanel col, String title, String note, String current, Color accent) {
    JComponent banner = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight() - Theme.s(8);
        g2.setColor(Theme.alpha(accent, 26));
        g2.fill(new RoundRectangle2D.Float(0, Theme.s(4), w, h, 14, 14));
        g2.setColor(accent);
        g2.fill(new RoundRectangle2D.Float(0, Theme.s(4), Theme.s(4), h, 4, 4));
        int tx = Theme.s(16);
        g2.setFont(Theme.font(Font.BOLD, 16f));
        FontMetrics fm = g2.getFontMetrics();
        int base = Theme.s(4) + Theme.s(10) + fm.getAscent();
        g2.drawString(title, tx, base);
        g2.setFont(Theme.font(Font.PLAIN, 11.5f));
        FontMetrics fm2 = g2.getFontMetrics();
        g2.setColor(Theme.TEXT_DIM);
        g2.drawString(note, w - fm2.stringWidth(note) - Theme.s(12), base);
        String now = current == null ? "" : "Now: " + current;
        if (!now.isEmpty()) {
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(clip(now, fm2, w - tx - Theme.s(12)), tx, base + fm2.getHeight() + Theme.s(3));
        }
        g2.dispose();
      }
    };
    int h = Theme.s(current == null ? 50 : 66);
    banner.setPreferredSize(new Dimension(SIDE_WIDTH - 40, h));
    banner.setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
    banner.setAlignmentX(Component.LEFT_ALIGNMENT);
    col.add(banner);
    col.add(Box.createVerticalStrut(Theme.s(6)));
  }

  /** "Online" subtitles from subtitle add-ons, grouped by language (preferred languages first). */
  private void addOnlineSection() {
    Services svc = services;
    if (!onlineRequested || svc == null) return;
    sectionHeader(subsColumn, "Online", onlineStatus, subsAccent());
    if (onlineSubs == null || onlineSubs.isEmpty()) return;
    List<String> pref = svc.subtitleLanguages();
    for (Map.Entry<String, List<OnlineSubtitles.Sub>> g : OnlineSubtitles.grouped(onlineSubs, pref).entrySet()) {
      String lang = g.getKey();
      List<OnlineSubtitles.Sub> list = g.getValue();
      boolean preferred = OnlineSubtitles.rank(lang, pref) < pref.size();
      boolean open = onlineExpanded.contains(lang);
      String name = OnlineSubtitles.languageName(lang);
      JPanel head = new JPanel(new BorderLayout());
      head.setOpaque(false);
      head.setBorder(Theme.pad(6, 4, 4, 2));
      head.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      JLabel l = new JLabel(Theme.plain(name + (preferred ? "  \u00B7  preferred" : "")));
      l.setFont(Theme.font(Font.BOLD, 13f));
      l.setForeground(preferred ? Theme.TEXT : Theme.TEXT_MUTED);
      l.setIcon(Theme.icon(open ? Theme.Icon.CHEVRON_DOWN : Theme.Icon.CHEVRON_RIGHT, 13, preferred ? Theme.GOLD : Theme.TEXT_MUTED));
      l.setIconTextGap(8);
      JLabel n = new JLabel(Theme.plain(String.valueOf(list.size())));
      n.setFont(Theme.font(Font.PLAIN, 12f));
      n.setForeground(Theme.TEXT_DIM);
      head.add(l, BorderLayout.WEST);
      head.add(n, BorderLayout.EAST);
      head.setAlignmentX(Component.LEFT_ALIGNMENT);
      head.setMaximumSize(new Dimension(Integer.MAX_VALUE, head.getPreferredSize().height));
      head.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          if (!onlineExpanded.remove(lang)) onlineExpanded.add(lang);
          rebuildTracksPanel();
          requestFocusInWindow();
        }
      });
      subsColumn.add(head);
      if (!open) continue;
      int shown = 0;
      for (OnlineSubtitles.Sub sub : list) {
        if (shown++ >= 12) break;
        boolean selected = false;
        for (MpvTracks.Track t : MpvTracks.ofType(tracks, "sub")) {
          if (t.id() == sid && t.external() && sub.url().equals(t.externalFile())) selected = true;
        }
        String label = sub.title().isBlank() ? name : sub.title();
        String detail = sub.addon() + (sub.hashMatch() ? "  \u00B7  matches this file" : "");
        subsColumn.add(new OptionRow(label, detail, selected, () -> addOnlineSub(sub, false)));
      }
    }
  }

  private void refreshTrackLabels() {
    speedLabel.setText(speedText(speed));
    subDelayLabel.setText(delayText(subDelay));
    audioDelayLabel.setText(delayText(audioDelay));
  }

  private static void sectionHeader(JPanel col, String text, String note) {
    sectionHeader(col, text, note, Theme.GOLD);
  }

  private static void sectionHeader(JPanel col, String text, String note, Color accent) {
    JPanel row = new JPanel(new BorderLayout());
    row.setOpaque(false);
    row.setBorder(Theme.pad(16, 2, 8, 2));
    JLabel l = new JLabel(Theme.plain(text.toUpperCase(Locale.ROOT)));
    l.setFont(Theme.tracked(Font.BOLD, 11f, 0.08f));
    l.setForeground(accent);
    row.add(l, BorderLayout.WEST);
    if (note != null) {
      JLabel n = new JLabel(Theme.plain(note));
      n.setFont(Theme.font(Font.PLAIN, 11.5f));
      n.setForeground(Theme.TEXT_DIM);
      row.add(n, BorderLayout.EAST);
    }
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    col.add(row);
  }

  private JComponent stepper(String label, JLabel value, Runnable minus, Runnable plus, Runnable reset) {
    JPanel row = new JPanel(new BorderLayout(8, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(8, 4, 4, 0));
    JLabel l = new JLabel(Theme.plain(label));
    l.setFont(Theme.font(Font.PLAIN, 13f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    l.setToolTipText("Click to reset");
    l.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { reset.run(); }
    });
    value.setFont(Theme.font(Font.BOLD, 13f));
    value.setForeground(Theme.TEXT);
    value.setHorizontalAlignment(SwingConstants.CENTER);
    value.setPreferredSize(Theme.dim(70, 26));
    Theme.PillButton m = new Theme.PillButton("\u2212", Theme.PillButton.Style.SUBTLE);
    Theme.PillButton p = new Theme.PillButton("+", Theme.PillButton.Style.SUBTLE);
    for (Theme.PillButton b : new Theme.PillButton[]{m, p}) {
      b.setBorder(Theme.pad(4, 12, 4, 12));
      b.setFont(Theme.font(Font.BOLD, 14f));
      nf(b);
    }
    m.addActionListener(e -> minus.run());
    p.addActionListener(e -> plus.run());
    JPanel ctl = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
    ctl.setOpaque(false);
    ctl.add(m);
    ctl.add(value);
    ctl.add(p);
    row.add(l, BorderLayout.WEST);
    row.add(ctl, BorderLayout.EAST);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    return row;
  }

  // ---------------------------------------------------------------- stream panel

  private void buildStreamColumn() {
    streamColumn.removeAll();
    sectionHeader(streamColumn, torrent != null ? "Torrent health" : "Stream", null);
    JPanel hero = new JPanel(new BorderLayout(14, 0));
    hero.setOpaque(false);
    hero.setBorder(Theme.pad(4, 2, 10, 2));
    healthWord.setFont(Theme.font(Font.BOLD, 18f));
    healthWord.setForeground(Theme.TEXT);
    healthNote.setFont(Theme.font(Font.PLAIN, 12.5f));
    healthNote.setForeground(Theme.TEXT_MUTED);
    JPanel words = new JPanel();
    words.setOpaque(false);
    words.setLayout(new BoxLayout(words, BoxLayout.Y_AXIS));
    words.add(healthWord);
    words.add(Box.createVerticalStrut(3));
    words.add(healthNote);
    if (torrent != null) hero.add(bigBars, BorderLayout.WEST);
    hero.add(words, BorderLayout.CENTER);
    hero.setAlignmentX(Component.LEFT_ALIGNMENT);
    hero.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(64)));
    streamColumn.add(hero);

    if (torrent != null) {
      torrentProgress.setBorderPainted(false);
      torrentProgress.setBackground(Theme.SURFACE_ALT);
      torrentProgress.setForeground(Theme.GOLD);
      torrentProgress.setPreferredSize(Theme.dim(10, 5));
      torrentProgress.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(5)));
      torrentProgress.setAlignmentX(Component.LEFT_ALIGNMENT);
      streamColumn.add(torrentProgress);
      streamColumn.add(Box.createVerticalStrut(6));
    }
    statsGrid.setOpaque(false);
    statsGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
    streamColumn.add(statsGrid);
    streamColumn.add(Box.createVerticalGlue());
  }

  /**
   * The HDR row: what the file is (SDR, HDR10, HLG, Dolby Vision) and what reaches the display (sent as HDR, or tone
   * mapped to SDR). {@code null} until mpv has decoded a frame.
   */
  static String hdrStatus(Map<String, Object> video, Map<String, Object> target, boolean dolbyVision) {
    if (video == null) return null;
    String gamma = String.valueOf(video.get("gamma")), prim = String.valueOf(video.get("primaries"));
    boolean pq = "pq".equals(gamma), hlg = "hlg".equals(gamma), hdr = pq || hlg || dolbyVision;
    StringBuilder sb = new StringBuilder(dolbyVision ? "Dolby Vision" : pq ? "HDR10 (PQ)" : hlg ? "HLG" : "SDR");
    if (!hdr) {
      // What mpv read from the file, so a file named "HDR" that carries no HDR signalling can be told apart.
      if (video.get("primaries") != null) sb.append(" \u00B7 ").append(prim.replace("bt.", "BT."));
      if (video.get("gamma") != null) sb.append(" \u00B7 ").append(gamma);
      return sb.toString();
    }
    if ("bt.2020".equals(prim)) sb.append(" \u00B7 BT.2020");
    double peak = MpvTracks.dbl(video.get("max-luma"));
    if (peak > 0) sb.append(" \u00B7 ").append(Math.round(peak)).append(" nits");
    if (target == null) return sb.append(" \u00B7 output unknown").toString();
    // What mpv renders to: an HDR signal, an SDR signal with headroom above white (a compositor's extended dynamic
    // range on an SDR panel), or plain SDR.
    String out = String.valueOf(target.get("gamma"));
    double tp = MpvTracks.dbl(target.get("max-luma"));
    String nits = tp > 0 ? " (" + Math.round(tp) + " nits)" : "";
    if ("pq".equals(out) || "hlg".equals(out)) sb.append(" \u00B7 sent to the display as HDR").append(nits);
    else if (tp > SDR_WHITE_NITS * 1.1) sb.append(" \u00B7 shown with extended range").append(nits);
    else sb.append(" \u00B7 tone mapped to SDR").append(nits);
    return sb.toString();
  }

  /** Reference white of an SDR signal in mpv (libplacebo): a target peak clearly above it is headroom for highlights. */
  private static final double SDR_WHITE_NITS = 203;

  private void refreshStreamPanel() {
    List<String[]> rows = new ArrayList<>();
    if (torrent != null) {
      TorrentStreamer.Stats s = torrentStats;
      int level = healthLevel(s, neededRate(), cacheAhead);
      bigBars.setLevel(level);
      healthWord.setText(s == null ? "Connecting\u2026" : healthName(level));
      healthWord.setForeground(s == null ? Theme.TEXT : healthColor(level));
      double need = neededRate();
      healthNote.setText(s == null ? "Waiting for peer statistics" : "\u2193 " + rate(s.downloadRate())
          + (need > 0 ? "  \u00B7  stream needs ~" + rate((long) need) : ""));
      if (s != null) {
        torrentProgress.setValue(Math.round(s.progress() * 1000));
        rows.add(new String[]{"Connected", s.peers() + " peers \u00B7 " + s.seeds() + " seeds"});
        rows.add(new String[]{"Swarm", (s.swarmSeeds() >= 0 ? s.swarmSeeds() + " seeds" : "? seeds") + " \u00B7 "
            + (s.swarmPeers() >= 0 ? s.swarmPeers() + " leechers" : "? leechers")});
        rows.add(new String[]{"Download", rate(s.downloadRate())});
        rows.add(new String[]{"Upload", rate(s.uploadRate())});
        rows.add(new String[]{"Downloaded", I18n.num(s.progress() * 100, 1) + "% of " + size(torrent.fileSize())});
        rows.add(new String[]{"Start buffer", s.bufferedPercent() + "%"});
        rows.add(new String[]{"Availability", s.availability() >= 0
            ? I18n.num(s.availability(), 2) + " copies" : "unknown"});
        rows.add(new String[]{"State", prettyState(s.state())});
      }
      rows.add(new String[]{"File", torrent.fileName()});
    } else {
      boolean live = fileLoaded && !(duration > 0);
      healthWord.setText(!fileLoaded ? "Connecting\u2026" : buffering ? "Buffering" : live ? "Live stream" : "Streaming");
      healthWord.setForeground(buffering ? Theme.GOLD : Theme.TEXT);
      healthNote.setText(hostOf(source.url()));
      if (source.label() != null) rows.add(new String[]{"Method", source.label()});
      if (cacheSpeed > 0) rows.add(new String[]{"Network", rate(cacheSpeed)});
    }
    rows.add(new String[]{"Buffered ahead", cacheAhead >= 0 ? String.format(Locale.ROOT, "%.0f s", cacheAhead) : "\u2014"});
    if (buffering) rows.add(new String[]{"Buffering", bufferingState >= 0 ? bufferingState + "%" : "\u2026"});
    rows.add(new String[]{"Seekable", fileLoaded ? (seekable ? "yes" : "no") : "\u2014"});
    MpvTracks.Track v = selected("video", vid);
    if (v != null && !v.details().isEmpty()) rows.add(new String[]{"Video", v.details()});
    int[] dvp = dolbyVisionProfile;
    if (dvp != null) {
      rows.add(new String[]{"Dolby Vision", "Profile " + dvp[0] + (dvp[1] > 0 ? " \u00B7 level " + dvp[1] : "")
          + (dvp[0] == 7 ? " \u00B7 FEL applied" : dvp[0] == 5 ? " \u00B7 IPT reshaping" : "")});
    }
    String hdr = hdrStatus(videoParams, videoTargetParams, dvp != null);
    if (v != null && hdr != null) rows.add(new String[]{"HDR", hdr});
    MpvTracks.Track a = selected("audio", aid);
    if (a != null) {
      String lang = MpvTracks.languageName(a.lang());
      String d = a.details();
      rows.add(new String[]{"Audio", lang == null ? (d.isEmpty() ? a.label() : d) : lang + (d.isEmpty() ? "" : " \u00B7 " + d)});
    }
    rows.add(new String[]{"Output", (embedded ? "Embedded (" + engine + " --wid)"
        : waylandPlacer != null ? "Native Wayland " + engine + " in the player (" + waylandPlacerBackend + ")"
        : "Separate " + engine + " window")
        + (dolbyVisionMode ? "  \u00B7  Dolby Vision mode (gpu-next)" : "")});

    statsGrid.removeAll();
    GridBagConstraints c = new GridBagConstraints();
    c.gridy = 0;
    c.insets = new Insets(5, 2, 5, 8);
    c.anchor = GridBagConstraints.NORTHWEST;
    for (String[] r : rows) {
      JLabel k = new JLabel(Theme.plain(r[0]));
      k.setFont(Theme.font(Font.PLAIN, 12.5f));
      k.setForeground(Theme.TEXT_MUTED);
      JLabel val = new JLabel("<html>" + escape(r[1]) + "</html>");
      val.setFont(Theme.font(Font.BOLD, 12.5f));
      val.setForeground(Theme.TEXT);
      c.gridx = 0;
      c.weightx = 0;
      c.fill = GridBagConstraints.NONE;
      statsGrid.add(k, c);
      c.gridx = 1;
      c.weightx = 1;
      c.fill = GridBagConstraints.HORIZONTAL;
      statsGrid.add(val, c);
      c.gridy++;
    }
    statsGrid.setMaximumSize(new Dimension(Integer.MAX_VALUE, statsGrid.getPreferredSize().height));
    streamColumn.revalidate();
    streamColumn.repaint();
  }

  private MpvTracks.Track selected(String type, long id) {
    for (MpvTracks.Track t : tracks) if (t.type().equals(type) && t.id() == id) return t;
    return null;
  }

  // =====================================================================================
  // Refresh
  // =====================================================================================

  private void refreshAll() {
    Theme.Icon playIcon = eof ? Theme.Icon.REPLAY : paused ? Theme.Icon.PLAY : Theme.Icon.PAUSE;
    playBtn.setKind(playIcon);
    pipPlayBtn.setKind(playIcon);
    Glyph volGlyph = muted || volume <= 0 ? Glyph.MUTED : Glyph.VOLUME;
    muteBtn.setGlyph(volGlyph);
    pipMuteBtn.setGlyph(volGlyph);
    speedChipBtn.setText(speedText(speed));
    vlcBadge.setVisible(mpv != null && mpv.isVlc());
    volumeBar.repaint();
    seekBar.repaint();
    pipSeekBar.repaint();

    boolean live = fileLoaded && !(duration > 0);
    double cur = seekBar.dragging ? seekBar.dragValue : pipSeekBar.dragging ? pipSeekBar.dragValue : pos;
    elapsedLabel.setText(fileLoaded ? fmt(cur) : "0:00");
    pipLiveDot.setVisible(live);
    pipSeekBar.setVisible(!live);
    if (live) {
      pipTimeLabel.setText("\u25CF LIVE");
      pipTimeLabel.setForeground(Theme.DANGER);
    } else if (!(duration > 0)) {
      pipTimeLabel.setText(fileLoaded ? fmt(cur) : "0:00");
      pipTimeLabel.setForeground(Theme.TEXT_MUTED);
    } else {
      pipTimeLabel.setText(showRemaining
          ? "-" + fmt(Math.max(0, duration - (Double.isNaN(cur) ? 0 : cur)))
          : fmt(cur));
      pipTimeLabel.setForeground(Theme.TEXT_MUTED);
    }
    // Per-pixel translucent chrome on X11 (KWin/XWayland) can lose everything outside a small dirty rect when only
    // one label (the 1 Hz clock) repaints. Repainting the whole layer here merges with those small repaints in the
    // same paint pass. (A custom global RepaintManager did this before, but it stopped translucent cards painting.)
    if (floating && translucent && !chromeLayer.solid && chromeWindow != null && chromeWindow.isVisible()) {
      chromeLayer.repaint();
    }
    if (!(duration > 0)) remainingLabel.setText("--:--");
    else if (showRemaining) remainingLabel.setText("-" + fmt(Math.max(0, duration - (Double.isNaN(cur) ? 0 : cur))));
    else remainingLabel.setText(fmt(duration));
    seekRow.setVisible(!live);
    liveJumpBtn.setVisible(live);
    if (live) {
      double behind = Math.max(0.0, cacheAhead);
      String liveText = (paused || behind >= 5.0)
          ? "\u25CF  GO LIVE (\u2212" + fmt(behind) + ")"
          : "\u25CF  LIVE";
      if (!I18n.display(liveText).equals(liveJumpBtn.getText())) liveJumpBtn.setText(liveText);
    }

    String chip = !fileLoaded ? (mpv == null ? "Starting" : "Loading")
        : buffering ? (bufferingState >= 0 ? "Buffering " + bufferingState + "%" : "Buffering")
        : seeking ? "Seeking"
        : speed != 1.0 ? speedText(speed) : null;
    // The centered loading card already says "Connecting / Buffering"; the bar chip would repeat it.
    if (floating && !eof && (!fileLoaded || (buffering && !paused))) chip = speed != 1.0 ? speedText(speed) : null;
    bufferingBadge.setVisible(chip != null);
    if (chip != null && bufferingBadge instanceof JLabel bl) bl.setText(chip);

    String status;
    if (!fileLoaded) status = mpv == null ? "Starting player\u2026" : "Opening stream\u2026";
    else if (buffering) status = "Buffering" + (bufferingState >= 0 ? " " + bufferingState + "%" : "\u2026");
    else if (seeking) status = "Seeking\u2026";
    else if (eof) status = "Finished";
    else if (paused) status = "Paused";
    else status = subtitle != null && !subtitle.isBlank() ? subtitle
          : mediaTitle != null && !mediaTitle.equals(title) ? mediaTitle : live ? "Live" : "Playing";
    setStatus(status);
    refreshLoadingCard();
    refreshTrackLabels();
    refreshHealth();
  }

  /** Full-stage cosmic opening animation while the stream opens; compact buffering card during mid-playback stalls. */
  private void refreshLoadingCard() {
    if (!floating) return;
    boolean initialOpen = !eof && !fileLoaded && loadError == null;
    boolean midBuffer = !eof && fileLoaded && buffering && !paused;

    String stageText;
    String detailText = "";
    int pct = -1;
    if (torrent != null) {
      TorrentStreamer.Stats st = torrentStats;
      if (st == null) {
        stageText = "Finding peers\u2026";
        detailText = "Connecting to swarm";
      } else {
        pct = fileLoaded ? bufferingState : st.bufferedPercent();
        stageText = fileLoaded
            ? ("Buffering" + (bufferingState >= 0 ? " " + bufferingState + "%" : "\u2026"))
            : (pct > 0 ? "Buffering " + pct + "%" : prettyState(st.state()));
        detailText = st.peers() + (st.peers() == 1 ? " peer" : " peers")
            + "  \u00B7  " + st.seeds() + (st.seeds() == 1 ? " seed" : " seeds")
            + "  \u00B7  \u2193 " + rate(st.downloadRate());
      }
    } else if (!fileLoaded) {
      String host = source == null ? null : hostOf(source.url());
      stageText = mpv == null ? "Starting player\u2026"
          : (host == null || !host.contains(".") ? "Opening stream\u2026" : "Connecting to " + host + "\u2026");
      if (source != null && source.label() != null && !source.label().isBlank()) detailText = source.label();
    } else {
      pct = bufferingState;
      stageText = "Buffering" + (bufferingState >= 0 ? " " + bufferingState + "%" : "\u2026");
      if (cacheSpeed > 0) detailText = "\u2193 " + rate(cacheSpeed);
    }

    if (openingStage != null) {
      if (initialOpen) {
        openingStage.update(shownTitle(), subtitle, stageText, detailText, pct);
        if (!openingStage.isVisible()) {
          openingStage.showOpening();
          chromeLayer.relayout();
        }
      } else if (openingStage.isVisible()) {
        openingStage.dismissSmoothly(translucent);
      }
    }

    if (midBuffer) {
      String line = detailText.isEmpty() ? stageText : (stageText + "  \u00B7  " + detailText);
      boolean changed = !I18n.display(line).equals(loadingStatus.getText()) || !I18n.display(shownTitle()).equals(loadingTitle.getText());
      loadingTitle.setText(Theme.plain(shownTitle()));
      loadingStatus.setText(line);
      if (changed && loadingCard.isVisible()) chromeLayer.relayout();
    }
    if (loadingCard.isVisible() != midBuffer) {
      loadingCard.setVisible(midBuffer);
      chromeLayer.relayout();
    }
    spinner.setRunning(midBuffer);
  }

  private void setStatus(String s) {
    statusLabel.setText(s == null || s.isEmpty() ? " " : s);
  }

  // =====================================================================================
  // Keyboard, fullscreen, auto-hide
  // =====================================================================================

  // ---------------------------------------------------------------- native Wayland mpv inside the player

  /**
   * mpv's input.conf for the native Wayland window inside the player: clicks, the wheel and the player's keys go to
   * CosmiStream as script messages ({@link #onMpvInput}); mpv's own bindings are off.
   */
  private static Path waylandInputConf() {
    String[][] keys = {
        {"SPACE", "SPACE"}, {"ENTER", "ENTER"}, {"k", "K"}, {"LEFT", "LEFT"}, {"RIGHT", "RIGHT"},
        {"Shift+LEFT", "shift LEFT"}, {"Shift+RIGHT", "shift RIGHT"}, {"HOME", "HOME"}, {"UP", "UP"},
        {"DOWN", "DOWN"}, {"f", "F"}, {"p", "P"}, {"m", "M"}, {"c", "C"}, {"a", "A"}, {"z", "Z"}, {"x", "X"},
        {"[", "OPEN_BRACKET"}, {"]", "CLOSE_BRACKET"}, {"s", "S"}, {"i", "I"}, {"l", "L"}, {"g", "G"}, {"n", "N"},
        {"PGUP", "PAGE_UP"}, {"PGDWN", "PAGE_DOWN"}, {"t", "T"}, {"ESC", "ESCAPE"}, {"BS", "BACK_SPACE"},
        {"Alt+LEFT", "alt LEFT"}};
    StringBuilder sb = new StringBuilder("# CosmiStream: the video window inside the player\n");
    sb.append("MBTN_LEFT script-message cosmistream-click\n");
    sb.append("MBTN_LEFT_DBL script-message cosmistream-dblclick\n");
    sb.append("MBTN_RIGHT script-message cosmistream-menu\n");
    sb.append("WHEEL_UP script-message cosmistream-wheel 1\n");
    sb.append("WHEEL_DOWN script-message cosmistream-wheel -1\n");
    for (String[] k : keys) sb.append(k[0]).append(" script-message cosmistream-key \"").append(k[1]).append("\"\n");
    try {
      Path f = Files.createTempFile("cosmistream-mpv-input", ".conf");
      f.toFile().deleteOnExit();
      Files.writeString(f, sb.toString());
      return f;
    } catch (IOException e) {
      return null;
    }
  }

  /** A click, wheel turn or key on the native Wayland video window (see {@link #waylandInputConf}). */
  private void onMpvInput(List<String> a) {
    switch (a.get(0)) {
      case "cosmistream-click" -> { activity(); closePlayerMenu(); }
      case "cosmistream-menu" -> showPlayerMenu(waylandPointerOnScreen());
      case "cosmistream-dblclick" -> { activity(); setFullscreen(!fullscreen); }
      case "cosmistream-wheel" -> changeVolume(a.size() > 1 && a.get(1).startsWith("-") ? -5 : 5);
      case "cosmistream-key" -> {
        if (a.size() < 2) return;
        KeyStroke ks = KeyStroke.getKeyStroke(a.get(1));
        Object name = ks == null ? null : getInputMap(WHEN_IN_FOCUSED_WINDOW).get(ks);
        Action act = name == null ? null : getActionMap().get(name);
        if (act != null) act.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, a.get(1)));
      }
      default -> { }
    }
  }

  /** The video area in the window's root pane coordinates, and the root pane's size. */
  private Rectangle waylandVideoArea() {
    JRootPane rp = frame.getRootPane();
    if (rp == null || !videoCanvas.isShowing()) return null;
    return SwingUtilities.convertRectangle(videoCanvas.getParent(), videoCanvas.getBounds(), rp);
  }

  private void startWaylandPlacer(EmbeddedMpv m) {
    long pid = m.pid();
    Rectangle area = waylandVideoArea();
    String backend = waylandPlacerBackend;
    if (pid <= 0 || area == null) {
      waylandPlacerBackend = null;
      showRemotePanel();
      return;
    }
    Dimension win = frame.getRootPane().getSize();
    m.command("observe_property", 900, "mouse-pos");
    waylandAreaFollower = new java.awt.event.ComponentAdapter() {
      @Override public void componentResized(java.awt.event.ComponentEvent e) { waylandAreaTimer.restart(); }
      @Override public void componentMoved(java.awt.event.ComponentEvent e) { waylandAreaTimer.restart(); }
    };
    waylandAreaTimer.setRepeats(false);
    videoCanvas.addComponentListener(waylandAreaFollower);
    frame.addComponentListener(waylandAreaFollower);
    Thread t = new Thread(() -> {
      try {
        WaylandVideoPlacer placer = WaylandVideoPlacer.start(backend, pid, area, win);
        SwingUtilities.invokeLater(() -> {
          if (stopped) {
            placer.stop();
            return;
          }
          waylandPlacer = placer;
          // Mapped again so the controls stack above mpv's window on compositors that put new windows on top.
          if (!"kwin".equals(backend) && chromeWindow != null && chromeWindow.isVisible()) {
            chromeWindow.setVisible(false);
            syncChrome();
          }
        });
      } catch (IOException | RuntimeException e) {
        System.err.println("CosmiStream: mpv's Wayland window can't be placed in the player (" + e.getMessage()
            + "); it plays in its own window");
        SwingUtilities.invokeLater(() -> {
          if (stopped) return;
          waylandPlacerBackend = null;
          showRemotePanel();
        });
      }
    }, "cosmistream-wayland-placer-start");
    t.setDaemon(true);
    t.start();
  }

  private void updateWaylandPlacer() {
    WaylandVideoPlacer p = waylandPlacer;
    Rectangle area = waylandVideoArea();
    if (p == null || area == null || stopped) return;
    Dimension win = frame.getRootPane().getSize();
    Thread t = new Thread(() -> p.update(area, win), "cosmistream-wayland-placer-update");
    t.setDaemon(true);
    t.start();
  }

  private void stopWaylandPlacer() {
    waylandAreaTimer.stop();
    if (waylandAreaFollower != null) {
      videoCanvas.removeComponentListener(waylandAreaFollower);
      frame.removeComponentListener(waylandAreaFollower);
      waylandAreaFollower = null;
    }
    WaylandVideoPlacer p = waylandPlacer;
    waylandPlacer = null;
    if (p != null) {
      Thread t = new Thread(p::stop, "cosmistream-wayland-placer-stop");
      t.setDaemon(true);
      t.start();
    }
  }

  // ---------------------------------------------------------------- right-click menu

  /** The pointer over mpv's native Wayland window (mpv's mouse-pos, in that window's pixels). */
  private volatile Point lastMpvMouse;
  private JWindow playerMenu;
  private java.awt.event.AWTEventListener playerMenuCloser;

  /**
   * The translucent cards' fill on Linux. On KDE Plasma: the colour scheme's toolbar / header background with its own
   * translucency (Colors:Header BackgroundNormal, e.g. 29,29,39 at 204), exactly what Konsole's toolbar is drawn in
   * over KWin's blur. Elsewhere the app theme's background, darkened. {@code alpha} is the fallback opacity.
   */
  private static Color glassFill(Color base, int alpha) {
    Color kde = plasmaHeaderColor();
    if (kde != null) return kde;
    return Theme.alpha(Theme.blend(base, Color.BLACK, 0.45f), alpha);
  }

  private static volatile Color plasmaHeader;
  private static volatile boolean plasmaHeaderRead;

  /**
   * The KDE glass colour (read once), or null off KDE: the terminal background of the default Konsole profile when
   * its colour scheme is see-through (exactly how Konsole draws over KWin's blur), else Plasma's Colors:Header
   * BackgroundNormal through the XDG desktop portal.
   */
  private static Color plasmaHeaderColor() {
    if (plasmaHeaderRead) return plasmaHeader;
    plasmaHeaderRead = true;
    String desktop = System.getenv("XDG_CURRENT_DESKTOP");
    if (!Platform.isUnixDesktop() || desktop == null || !desktop.toUpperCase(Locale.ROOT).contains("KDE")) return null;
    try {
      plasmaHeader = konsoleBackground();
    } catch (RuntimeException e) {
      plasmaHeader = null;
    }
    if (plasmaHeader != null) return plasmaHeader;
    try (DBus b = DBus.session()) {
      DBus.Message r = b.call("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop",
          "org.freedesktop.portal.Settings", "ReadOne", "ss", "org.kde.kdeglobals.Colors:Header", "BackgroundNormal")
          .get(2, java.util.concurrent.TimeUnit.SECONDS);
      Object v = r.arg(0);
      while (v instanceof DBus.Variant dv) v = dv.value();
      String[] p = String.valueOf(v).trim().split("\\s*,\\s*");
      if (p.length >= 3) {
        int a = p.length >= 4 ? Integer.parseInt(p[3]) : 255;
        // An opaque header colour (a scheme without translucency) still gets a little of the blur through.
        plasmaHeader = new Color(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Math.min(a, 235));
      }
    } catch (Exception e) {
      plasmaHeader = null;
    }
    return plasmaHeader;
  }

  /**
   * The default Konsole profile's terminal background with its colour scheme's opacity ([Background] Color and
   * [General] Opacity), when that scheme is see-through; else null. Reads the files Konsole itself reads: konsolerc's
   * DefaultProfile, the profile's ColorScheme, then the scheme (the user's own, else the system's).
   */
  static Color konsoleBackground() {
    String home = System.getProperty("user.home");
    String cfg = System.getenv("XDG_CONFIG_HOME");
    java.nio.file.Path config = cfg != null && !cfg.isBlank() ? java.nio.file.Path.of(cfg) : java.nio.file.Path.of(home, ".config");
    String data = System.getenv("XDG_DATA_HOME");
    List<java.nio.file.Path> dirs = new ArrayList<>();
    dirs.add((data != null && !data.isBlank() ? java.nio.file.Path.of(data) : java.nio.file.Path.of(home, ".local", "share")).resolve("konsole"));
    String sys = System.getenv("XDG_DATA_DIRS");
    for (String d : (sys == null || sys.isBlank() ? "/usr/local/share:/usr/share" : sys).split(":")) {
      if (!d.isBlank()) dirs.add(java.nio.file.Path.of(d, "konsole"));
    }
    String profile = iniValue(config.resolve("konsolerc"), "Desktop Entry", "DefaultProfile");
    String scheme = null;
    if (profile != null && !profile.isBlank()) {
      for (java.nio.file.Path d : dirs) {
        java.nio.file.Path pf = d.resolve(profile);
        if (java.nio.file.Files.isRegularFile(pf)) {
          scheme = iniValue(pf, "Appearance", "ColorScheme");
          break;
        }
      }
    }
    if (scheme == null || scheme.isBlank()) scheme = "Breeze"; // Konsole's built-in default
    for (java.nio.file.Path d : dirs) {
      java.nio.file.Path cs = d.resolve(scheme + ".colorscheme");
      if (!java.nio.file.Files.isRegularFile(cs)) continue;
      String color = iniValue(cs, "Background", "Color");
      String opacity = iniValue(cs, "General", "Opacity");
      if (color == null || opacity == null) return null;
      double op = Double.parseDouble(opacity.trim());
      if (!(op > 0 && op < 0.995)) return null; // an opaque terminal: nothing see-through to match
      String[] p = color.trim().split("\\s*,\\s*");
      if (p.length < 3) return null;
      return new Color(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), (int) Math.round(op * 255));
    }
    return null;
  }

  /** {@code key} in {@code [section]} of a KDE ini file, or null. */
  private static String iniValue(java.nio.file.Path file, String section, String key) {
    List<String> lines;
    try {
      lines = java.nio.file.Files.readAllLines(file, java.nio.charset.StandardCharsets.UTF_8);
    } catch (IOException | RuntimeException e) {
      return null;
    }
    boolean in = false;
    for (String raw : lines) {
      String l = raw.trim();
      if (l.startsWith("[")) {
        in = l.equals("[" + section + "]");
      } else if (in) {
        int eq = l.indexOf('=');
        if (eq > 0 && l.substring(0, eq).trim().equals(key)) return l.substring(eq + 1).trim();
      }
    }
    return null;
  }

  /** Where the pointer is on screen while it is over the native Wayland video (Java's own pointer position is stale). */
  private Point waylandPointerOnScreen() {
    Point m = lastMpvMouse;
    if (!videoCanvas.isShowing()) return MouseInfo.getPointerInfo() != null ? MouseInfo.getPointerInfo().getLocation() : new Point();
    Point o = videoCanvas.getLocationOnScreen();
    if (m == null) return new Point(o.x + videoCanvas.getWidth() / 2, o.y + videoCanvas.getHeight() / 2);
    // mpv reports its window's pixels; the canvas is the same area in Java's.
    return new Point(o.x + m.x, o.y + m.y);
  }

  /**
   * The player's right-click menu: playback, fullscreen, picture-in-picture, tracks, speed, screenshot, stream info.
   * Its own window over the video (a Swing popup can't be see-through once made), drawn like the controls: with
   * Translucent controls on Linux dark and see-through with KWin's blur behind it, otherwise the solid cards' look.
   */
  private void showPlayerMenu(Point at) {
    List<Object[]> items = new ArrayList<>();
    items.add(new Object[]{paused || eof ? "Play" : "Pause", "Space", (Runnable) this::togglePause});
    items.add(new Object[]{"Back 10 s", "\u2190", (Runnable) () -> seekRelative(-10)});
    items.add(new Object[]{"Forward 10 s", "\u2192", (Runnable) () -> seekRelative(10)});
    items.add(null);
    items.add(new Object[]{fullscreen ? "Exit fullscreen" : "Fullscreen", "F", (Runnable) () -> setFullscreen(!fullscreen)});
    items.add(new Object[]{pipMode ? "Return to full player" : "Picture-in-picture", "P", (Runnable) () -> setPip(!pipMode)});
    if (pipMode) {
      items.add(new Object[]{"PiP size: Small", "", (Runnable) () -> setPipSizePreset(PipGeometry.SIZE_SMALL)});
      items.add(new Object[]{"PiP size: Medium", "", (Runnable) () -> setPipSizePreset(PipGeometry.SIZE_MEDIUM)});
      items.add(new Object[]{"PiP size: Large", "", (Runnable) () -> setPipSizePreset(PipGeometry.SIZE_LARGE)});
      items.add(new Object[]{"Move to " + pipCorner.next().label.toLowerCase(Locale.ROOT), "", (Runnable) this::cyclePipCorner});
    }
    items.add(null);
    items.add(new Object[]{"Subtitles & audio\u2026", "T", (Runnable) () -> toggleSide("tracks")});
    if (canChangeHdr()) items.add(new Object[]{hdrLabel(hdrPolicyOf(prefs)), "", (Runnable) () -> showHdrMenu(at, null)});
    items.add(new Object[]{"Slower", "[", (Runnable) () -> stepSpeed(-1)});
    items.add(new Object[]{"Faster", "]", (Runnable) () -> stepSpeed(1)});
    items.add(new Object[]{"Screenshot", "S", (Runnable) this::takeScreenshot});
    items.add(new Object[]{"Stream info", "", (Runnable) () -> toggleSide("stream")});
    if (ctx != null && !ctx.sources().isEmpty()) items.add(new Object[]{"Sources", "", (Runnable) () -> toggleSide("sources")});
    if (canDownloadVideo() || canDownloadSubtitles()) items.add(null);
    if (canDownloadSubtitles()) items.add(new Object[]{"Download subtitles\u2026", "", (Runnable) () -> showSubtitleDownloads(null, at)});
    if (canDownloadVideo()) items.add(new Object[]{"Download video", "", (Runnable) this::downloadVideo});
    items.add(null);
    items.add(new Object[]{"Back", "Esc", (Runnable) this::goBack});
    showGlassMenu(items, at, null);
  }

  /**
   * A player menu in the controls' look (see {@link #showPlayerMenu}): {@code items} are {label, key hint, action}
   * ({@code null} for a separator), shown at {@code at} or, with {@code above}, just above that control.
   */
  private void showGlassMenu(List<Object[]> items, Point at, Component above) {
    closePlayerMenu();
    activity();
    boolean see = argbUnshaped;
    JWindow w = new JWindow(frame);
    w.setType(Window.Type.POPUP);
    w.setFocusableWindowState(false);
    w.setAutoRequestFocus(false);
    if (see) {
      try {
        w.setBackground(new Color(0, 0, 0, 0));
      } catch (RuntimeException | Error ex) {
        see = false;
      }
    }
    final boolean seeThrough = see;
    JPanel card = new JPanel() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        RoundRectangle2D r = new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), CARD_RADIUS, CARD_RADIUS);
        if (seeThrough) {
          g2.setComposite(AlphaComposite.Clear);
          g2.fillRect(0, 0, getWidth(), getHeight());
          g2.setComposite(AlphaComposite.Src);
          g2.setColor(glassFill(Theme.BG, 236));
        } else {
          g2.setColor(Theme.BG);
        }
        g2.fill(r);
        g2.setComposite(AlphaComposite.SrcOver);
        if (!(seeThrough && plasmaHeaderColor() != null)) { // Plasma: the scheme colour alone, like its own menus
          g2.setPaint(new GradientPaint(0, 0, Theme.alpha(Theme.TEXT, 48), 0, 36, Theme.alpha(Theme.TEXT, 16)));
          g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, CARD_RADIUS, CARD_RADIUS));
        }
        g2.dispose();
      }
    };
    card.setOpaque(false);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(Theme.pad(8, 6, 8, 6));
    for (Object[] it : items) {
      if (it == null) menuSeparator(card);
      else menuItem(card, (String) it[0], (String) it[1], (Runnable) it[2]);
    }
    JPanel root = new JPanel(new BorderLayout());
    root.setOpaque(false);
    root.add(card);
    w.setContentPane(root);
    if (seeThrough) {
      w.getRootPane().setOpaque(false);
      w.getLayeredPane().setOpaque(false);
    }
    w.pack();
    Rectangle screen = frame.getGraphicsConfiguration() != null ? frame.getGraphicsConfiguration().getBounds()
        : new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
    if (above != null && above.isShowing()) {
      Point a = above.getLocationOnScreen();
      at = new Point(a.x, a.y - w.getHeight() - 6);
    } else if (at == null) {
      PointerInfo pi = MouseInfo.getPointerInfo();
      at = pi != null ? pi.getLocation() : new Point(screen.x + screen.width / 2, screen.y + screen.height / 2);
    }
    int x = Math.max(screen.x, Math.min(at.x, screen.x + screen.width - w.getWidth()));
    int y = Math.max(screen.y, Math.min(at.y, screen.y + screen.height - w.getHeight()));
    w.setLocation(x, y);
    w.setVisible(true);
    playerMenu = w;
    if (seeThrough) setKwinBlur(w, card);
    // A click anywhere else (or a key) closes it.
    playerMenuCloser = ev -> {
      if (ev instanceof MouseEvent me && me.getID() == MouseEvent.MOUSE_PRESSED) {
        Window src = me.getComponent() == null ? null : SwingUtilities.getWindowAncestor(me.getComponent());
        if (src != playerMenu) SwingUtilities.invokeLater(this::closePlayerMenu);
      } else if (ev instanceof KeyEvent ke && ke.getID() == KeyEvent.KEY_PRESSED) {
        SwingUtilities.invokeLater(this::closePlayerMenu);
      }
    };
    Toolkit.getDefaultToolkit().addAWTEventListener(playerMenuCloser, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
  }

  private void closePlayerMenu() {
    if (playerMenuCloser != null) {
      Toolkit.getDefaultToolkit().removeAWTEventListener(playerMenuCloser);
      playerMenuCloser = null;
    }
    JWindow m = playerMenu;
    playerMenu = null;
    if (m != null) {
      m.setVisible(false);
      m.dispose();
    }
  }

  private void menuItem(JPanel card, String label, String key, Runnable action) {
    boolean[] hover = {false};
    final Theme.Icon shownIcon = Theme.menuIconFor(label.replace("\u2022", "").trim());
    JComponent item = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (hover[0]) {
          g2.setColor(Theme.alpha(Theme.TEXT, 30));
          g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
        }
        g2.setFont(Theme.font(Font.PLAIN, 14f));
        FontMetrics fm = g2.getFontMetrics();
        int base = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
        int tx = 14;
        if (shownIcon != null) {
          Theme.drawIcon(g2, shownIcon, 14, (getHeight() - 16) / 2.0, 16, Theme.TEXT_MUTED);
          tx = 40;
        }
        g2.setColor(Theme.TEXT);
        g2.drawString(I18n.display(label), tx, base);
        if (!key.isEmpty()) {
          g2.setFont(Theme.font(Font.PLAIN, 12.5f));
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(key, getWidth() - 14 - g2.getFontMetrics().stringWidth(key), base);
        }
        g2.dispose();
      }
    };
    FontMetrics fm = item.getFontMetrics(Theme.font(Font.PLAIN, 14f));
    int w = Math.max(Theme.s(230), fm.stringWidth(I18n.display(label)) + Theme.s(shownIcon != null ? 116 : 90));
    item.setPreferredSize(new Dimension(w, Theme.s(34)));
    item.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(34)));
    item.setAlignmentX(Component.LEFT_ALIGNMENT);
    item.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    item.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hover[0] = true; item.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hover[0] = false; item.repaint(); }
      @Override public void mouseReleased(MouseEvent e) {
        if (!item.contains(e.getPoint())) return;
        closePlayerMenu();
        activity();
        action.run();
      }
    });
    card.add(item);
  }

  private static void menuSeparator(JPanel card) {
    JComponent sep = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        g.setColor(Theme.alpha(Theme.TEXT, 26));
        g.fillRect(12, getHeight() / 2, Math.max(0, getWidth() - 24), 1);
      }
    };
    sep.setPreferredSize(new Dimension(1, 11));
    sep.setMaximumSize(new Dimension(Integer.MAX_VALUE, 11));
    sep.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.add(sep);
  }

  /** KWin blur behind {@code card} (in {@code w}), as a cross of two rectangles so the corners stay round. */
  private static void setKwinBlur(JWindow w, JComponent card) {
    Long id = EmbeddedMpv.x11TopLevelWindowId(w);
    if (id == null) return;
    Rectangle b = SwingUtilities.convertRectangle(card.getParent(), card.getBounds(), w.getRootPane());
    int r = CARD_RADIUS / 2;
    String region = (b.x + r) + "," + b.y + "," + (b.width - 2 * r) + "," + b.height + ","
        + b.x + "," + (b.y + r) + "," + b.width + "," + (b.height - 2 * r);
    GLASS_XPROP.execute(() -> {
      try {
        Process p = new ProcessBuilder("xprop", "-id", "0x" + Long.toHexString(id), "-f", "_KDE_NET_WM_BLUR_BEHIND_REGION",
            "32c", "-set", "_KDE_NET_WM_BLUR_BEHIND_REGION", region).redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
      } catch (IOException e) {
        // no xprop: see-through without blur
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
  }

  private void installKeys() {
    InputMap im = getInputMap(WHEN_IN_FOCUSED_WINDOW);
    ActionMap am = getActionMap();
    bind(im, am, "SPACE", "pause", this::togglePause);
    // TV remotes / game controllers (Plasma Bigscreen: OK / A = Enter): play/pause and show the controls. Enter on a
    // focused control button still clicks it (buttons handle Enter themselves before this window binding).
    bind(im, am, "ENTER", "pauseEnter", () -> { activity(); togglePause(); });
    bind(im, am, "K", "pause2", this::togglePause);
    bind(im, am, "LEFT", "back10", () -> seekRelative(-10));
    bind(im, am, "RIGHT", "fwd10", () -> seekRelative(10));
    bind(im, am, "shift LEFT", "back60", () -> seekRelative(-60));
    bind(im, am, "shift RIGHT", "fwd60", () -> seekRelative(60));
    bind(im, am, "HOME", "startOver", () -> {
      cmd("seek", 0, "absolute");
      osd(I18n.display("Started from the beginning"));
    });
    bind(im, am, "UP", "volUp", () -> changeVolume(5));
    bind(im, am, "DOWN", "volDown", () -> changeVolume(-5));
    bind(im, am, "F", "fullscreen", () -> setFullscreen(!fullscreen));
    bind(im, am, "P", "pip", () -> {
      if (ctx != null && ctx.channelGuide() != null) switchChannelBy(-1);
      else setPip(!pipMode);
    });
    bind(im, am, "M", "mute", this::toggleMute);
    bind(im, am, "C", "cycleSub", () -> cycleTrack("sub"));
    bind(im, am, "A", "cycleAudio", () -> cycleTrack("audio"));
    bind(im, am, "Z", "subDelayMinus", () -> stepSubDelay(-0.1));
    bind(im, am, "X", "subDelayPlus", () -> stepSubDelay(0.1));
    bind(im, am, "OPEN_BRACKET", "slower", () -> stepSpeed(-1));
    bind(im, am, "CLOSE_BRACKET", "faster", () -> stepSpeed(1));
    bind(im, am, "S", "screenshot", this::takeScreenshot);
    bind(im, am, "I", "skipIntro", () -> { if (skipIntroBtn.isVisible()) skipIntro(); });
    bind(im, am, "L", "jumpLive", () -> { if (fileLoaded && !(duration > 0)) jumpToLive(); });
    bind(im, am, "G", "channelGuide", this::openChannelGuideDialog);
    bind(im, am, "N", "nextChannel", () -> switchChannelBy(1));
    bind(im, am, "PAGE_UP", "nextChapter", () -> {
      if (ctx != null && ctx.channelGuide() != null) switchChannelBy(1);
      else cmd("add", "chapter", 1);
    });
    bind(im, am, "PAGE_DOWN", "prevChapter", () -> {
      if (ctx != null && ctx.channelGuide() != null) switchChannelBy(-1);
      else cmd("add", "chapter", -1);
    });
    bind(im, am, "T", "tracks", () -> toggleSide("tracks"));
    bind(im, am, "ESCAPE", "escape", () -> {
      boolean escFullscreen = !"false".equalsIgnoreCase(prefs.getProperty("player.escExitFullscreen", "true"));
      if (pipMode) setPip(false);
      else if (fullscreen && escFullscreen) setFullscreen(false);
      else goBack();
    });
    bind(im, am, "BACK_SPACE", "back", this::goBack);
    bind(im, am, "alt LEFT", "back2", this::goBack);
    im.put(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, InputEvent.SHIFT_DOWN_MASK), "back");
  }

  private void bind(InputMap im, ActionMap am, String key, String name, Runnable r) {
    im.put(KeyStroke.getKeyStroke(key), name);
    am.put(name, new AbstractAction() {
      @Override public void actionPerformed(ActionEvent e) {
        activity();
        r.run();
      }
    });
  }

  private void setFullscreen(boolean on) {
    if (on == fullscreen) return;
    if (on && pipMode) setPip(false);
    fullscreen = on;
    // In native Wayland / separate mpv window mode, toggle fullscreen on mpv's video window directly over IPC.
    if (!embedded && waylandPlacer == null && mpv != null && !mpv.isVlc()) {
      mpv.setProperty("fullscreen", on);
      fullscreenBtn.setActive(on);
      fullscreenBtn.setToolTipText(on ? "Exit video fullscreen (F / Esc)" : "Fullscreen video (F)");
      return;
    }
    GraphicsDevice gd = frame.getGraphicsConfiguration() != null
        ? frame.getGraphicsConfiguration().getDevice()
        : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
    if (on) {
      windowedBounds = frame.getBounds();
      windowedState = frame.getExtendedState();
      if (gd.isFullScreenSupported()) gd.setFullScreenWindow(frame);
      else frame.setExtendedState(Frame.MAXIMIZED_BOTH);
    } else {
      if (gd.getFullScreenWindow() == frame) gd.setFullScreenWindow(null);
      else frame.setExtendedState(Frame.NORMAL);
      if ((windowedState & Frame.MAXIMIZED_BOTH) != 0) frame.setExtendedState(windowedState);
      else if (windowedBounds != null) frame.setBounds(windowedBounds);
      showChrome(true);
    }
    fullscreenBtn.setActive(on);
    fullscreenBtn.setToolTipText(on ? "Exit fullscreen (F / Esc)" : "Fullscreen (F)");
    SwingUtilities.invokeLater(this::syncChrome);
    activity();
    requestFocusInWindow();
  }

  /** Toggles floating always-on-top Picture-in-Picture mini-player mode (compact HUD, corner snap, aspect fit). */
  private void setPip(boolean on) {
    if (on == pipMode) return;
    if (on && fullscreen) setFullscreen(false);
    closePlayerMenu();
    pipMode = on;
    if (on && sidePanel.isVisible()) toggleSide(sideView);

    // Native Wayland / separate mpv window mode: toggle ontop + borderless compact floating window via IPC.
    if (!embedded && waylandPlacer == null && mpv != null && !mpv.isVlc()) {
      mpv.setProperty("ontop", on);
      mpv.setProperty("border", !on);
      mpv.setProperty("keepaspect-window", true);
      if (on) {
        mpv.setProperty("window-scale", 0.35);
        mpv.setPropertyString("geometry", "-24-24");
      } else {
        mpv.setProperty("window-scale", 1.0);
      }
      pipBtn.setActive(on);
      pipBtn.setToolTipText(on ? "Exit Picture-in-Picture (P)" : "Picture-in-Picture (P)");
      return;
    }

    if (on) {
      prePipBounds = frame.getBounds();
      prePipState = frame.getExtendedState();
      prePipMinSize = frame.getMinimumSize();
      if (prefs != null) {
        pipCorner = PipGeometry.Corner.fromCode(prefs.getProperty("player.pip.corner", "BR"));
        pipWidth = PipGeometry.parseWidth(prefs.getProperty("player.pip.width"), PipGeometry.SIZE_MEDIUM);
      }
      pipTitleLabel.setText(Theme.plain(shownTitle()));
      WindowDecorations.setPip(frame, true);
      frame.setMinimumSize(new Dimension(PipGeometry.MIN_WIDTH, PipGeometry.MIN_HEIGHT));
      applyPipBounds();
      frame.setAlwaysOnTop(true);
      otherAppActive = false;
      setChromeSuspended(false);
    } else {
      if (frame.isShowing()) {
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        if (gc != null) {
          pipCorner = PipGeometry.nearestCorner(frame.getBounds(), gc.getBounds(), Toolkit.getDefaultToolkit().getScreenInsets(gc));
          pipWidth = Math.max(PipGeometry.MIN_WIDTH, frame.getWidth());
          savePipPrefs();
        }
      }
      frame.setAlwaysOnTop(false);
      WindowDecorations.setPip(frame, false);
      if (prePipMinSize != null) frame.setMinimumSize(prePipMinSize);
      if ((prePipState & Frame.MAXIMIZED_BOTH) != 0) {
        frame.setExtendedState(prePipState);
      } else if (prePipBounds != null) {
        frame.setExtendedState(Frame.NORMAL);
        frame.setBounds(prePipBounds);
      }
    }
    pipBtn.setActive(on);
    pipBtn.setToolTipText(on ? "Exit Picture-in-Picture (P)" : "Picture-in-Picture (P)");
    showChrome(true);
    SwingUtilities.invokeLater(this::syncChrome);
    activity();
    requestFocusInWindow();
  }

  /**
   * Polls screen pointer motion so embedded mpv swallowing X11 MotionNotify never traps the HUD hidden.
   *
   * <p>Not gated on {@link #ourWindowActive()}: Java's active-window state can go stale with an embedded mpv child
   * (focus lost with no opposite window, no WINDOW_ACTIVATED afterwards), which left a suspended HUD unrecoverable.
   * {@link #getMousePosition()} asks the X server (XQueryPointer) whether this panel really is the window under the
   * pointer, so moves over another application's window that happens to cover the player never wake the HUD.
   */
  private void pollPointer() {
    if (stopped || !isShowing() || isIconified()) return;
    try {
      PointerInfo pi = MouseInfo.getPointerInfo();
      if (pi == null) return;
      Point p = pi.getLocation();
      if (pipMode) {
        // In PiP, hover reveals the compact controls even while the user is working in another application
        // (without stealing keyboard focus), and hides cleanly once the pointer moves off the mini-player.
        Rectangle bounds = frame.getBounds();
        boolean inside = bounds.contains(p);
        pipPointerInside = inside;
        if (inside) {
          if (chromeSuspended) setChromeSuspended(false);
          Point prev = lastPolledPointer;
          lastPolledPointer = p;
          if (!chromeShown || prev == null || Math.abs(p.x - prev.x) + Math.abs(p.y - prev.y) >= 2) {
            activity();
          }
        } else {
          lastPolledPointer = p;
        }
        return;
      }
      Point prev = lastPolledPointer;
      lastPolledPointer = p;
      if (prev == null) return;
      if (Math.abs(p.x - prev.x) + Math.abs(p.y - prev.y) < 3) return;
      if (getMousePosition() != null) activity();
    } catch (RuntimeException ignored) {}
  }

  private void activity() {
    lastActivity = System.currentTimeMillis();
    reconcileChromeSuspended(true);
    if (!chromeShown) showChrome(true);
  }

  /** Hides the controls after 3 s without mouse/keyboard activity (PiP hides promptly when pointer leaves). */
  private void autoHideChrome() {
    reconcileChromeSuspended(false);
    if (!chromeShown) return;
    if (!floating && !fullscreen && !pipMode) return;
    if (pipMode) {
      long timeout = pipPointerInside ? 2600 : 750;
      boolean idle = System.currentTimeMillis() - lastActivity > timeout;
      boolean keep = paused || eof || !fileLoaded || pipSeekBar.dragging || pipDragging
          || (!embedded && waylandPlacer == null) || pointerOverChrome();
      if (idle && !keep) showChrome(false);
      return;
    }
    boolean idle = System.currentTimeMillis() - lastActivity > 3000;
    boolean keep = paused || eof || !fileLoaded || seekBar.dragging || sidePanel.isVisible() || (!embedded && waylandPlacer == null)
        || upNextShown || pointerOverChrome();
    if (idle && !keep) showChrome(false);
  }

  private void showChrome(boolean show) {
    chromeShown = show;
    if (floating) {
      if (pipMode) {
        topLeft.setVisible(false);
        controlsBar.setVisible(false);
        ratingCard.setVisible(false);
        upNextBar.setVisible(false);
        skipBar.setVisible(false);
        pipTopCard.setVisible(show);
        pipTopRightCard.setVisible(show);
        pipBottomCard.setVisible(show);
      } else {
        pipTopCard.setVisible(false);
        pipTopRightCard.setVisible(false);
        pipBottomCard.setVisible(false);
        topLeft.setVisible(show);
        controlsBar.setVisible(show);
      }
      chromeLayer.relayout();
    } else {
      if (pipMode) {
        topBar.setVisible(false);
        controlsBar.setVisible(false);
        pipBottomCard.setVisible(show);
      } else {
        pipBottomCard.setVisible(false);
        controlsBar.setVisible(show);
        topBar.setVisible(show);
      }
      revalidate();
      repaint();
    }
    Cursor c = (show || pipMode) ? Cursor.getDefaultCursor() : blankCursor();
    videoCanvas.setCursor(c);
    setCursor(c);
    if (argbUnshaped) chromeLayer.setCursor(c); // the unshaped controls window lies over the whole video
    // The pointer usually rests on the embedded mpv window here, where AWT doesn't apply cursor changes itself.
    if (embedded) EmbeddedMpv.applyCursorNow(videoCanvas, c);
    if (embedded && mpv != null && !mpv.isVlc()) {
      mpv.setPropertyString("cursor-autohide", (show || pipMode) ? "no" : "always");
    }
    liftSubtitles();
  }

  /** mpv's own bottom margin for subtitles (in its 720-line script space). */
  private static final int SUB_MARGIN_Y = 22;
  private int liftedMargin = -1;
  /** mpv's messages ("Resumed at 3:17…") sit at the top centre; their top margin, in the same script space. */
  private static final int OSD_MARGIN_Y = 16;
  private int osdMargin = -1;

  /**
   * Subtitles move up while the controls lie over the video, so the controls never cover them, and drop back when
   * the controls hide. Measured on screen (the part of the video the bar covers), so it holds for the floating
   * player, fullscreen and the docked player alike.
   */
  private void liftSubtitles() {
    if (stopped || mpv == null || mpv.isVlc()) return;
    int margin = SUB_MARGIN_Y;
    int videoH = videoCanvas.getHeight();
    // mpv's messages stay below the title: they were drawn behind it.
    int top = OSD_MARGIN_Y;
    int coveredTop = chromeShown ? coveredTop() : 0;
    if (coveredTop > 0 && videoH > 0) top += (int) Math.round(Math.min(coveredTop, videoH * 0.4) * 720.0 / videoH);
    if (top != osdMargin) {
      osdMargin = top;
      mpv.setPropertyString("osd-margin-y", Integer.toString(top));
    }
    int covered = chromeShown ? coveredBottom() : 0;
    if (covered > 0 && videoH > 0) {
      margin += (int) Math.round(Math.min(covered, videoH * 0.4) * 720.0 / videoH);
    }
    if (margin == liftedMargin) return;
    liftedMargin = margin;
    mpv.setPropertyString("sub-margin-y", Integer.toString(margin));
  }

  /** How many pixels of the video's top the title (and the age rating below it) covers on screen. */
  private int coveredTop() {
    int covered = 0;
    try {
      int videoTop = videoCanvas.getLocationOnScreen().y;
      JComponent[] tops = pipMode
          ? new JComponent[]{pipTopCard, pipTopRightCard}
          : new JComponent[]{topLeft, ratingCard};
      for (JComponent c : tops) {
        if (c != null && c.isShowing()) covered = Math.max(covered, c.getLocationOnScreen().y + c.getHeight() - videoTop);
      }
    } catch (java.awt.IllegalComponentStateException e) {
      return 0; // not on screen (any more)
    }
    return covered;
  }

  /** How many pixels of the video's bottom the controls bar covers on screen (0: none, or not showing). */
  private int coveredBottom() {
    try {
      JComponent bar = pipMode ? pipBottomCard : controlsBar;
      if (!bar.isShowing() || !videoCanvas.isShowing()) return 0;
      Point b = bar.getLocationOnScreen();
      Point v = videoCanvas.getLocationOnScreen();
      int barTop = b.y, barBottom = b.y + bar.getHeight();
      int videoBottom = v.y + videoCanvas.getHeight();
      boolean overlapsX = b.x < v.x + videoCanvas.getWidth() && v.x < b.x + bar.getWidth();
      if (!overlapsX || barTop >= videoBottom || barBottom <= v.y) return 0;
      return videoBottom - barTop;
    } catch (java.awt.IllegalComponentStateException e) {
      return 0;
    }
  }

  private boolean pointerOverChrome() {
    if (!floating || chromeWindow == null || !chromeWindow.isShowing()) return false;
    try {
      PointerInfo pi = MouseInfo.getPointerInfo();
      if (pi == null) return false;
      Point p = new Point(pi.getLocation());
      SwingUtilities.convertPointFromScreen(p, chromeLayer);
      for (Component c : chromeLayer.getComponents()) {
        if (c.isVisible() && c.getBounds().contains(p)) return true;
      }
    } catch (RuntimeException ignored) {}
    return false;
  }

  // ---------------------------------------------------------------- floating chrome window

  /** Creates the chrome window over the video and keeps it in place. EDT; floating mode only. */
  private void attachChrome() {
    if (!floating || chromeWindow != null) return;
    JWindow w = new JWindow(frame) {
      /**
       * A see-through window's AWT paint first fills the whole window with its (transparent) background, in Src mode,
       * then paints the controls over it. When AWT paints the window on its own, the empty first step could reach the
       * screen: the translucent controls flickered empty on X11 / XWayland. Here the controls are painted into a fresh
       * transparent buffer and copied over the window in one step: old pixels (a closed loading screen) are still
       * replaced, but no empty frame is ever shown.
       */
      @Override public void paint(Graphics g) {
        JRootPane rp = getRootPane();
        if (!translucent || rp == null || getWidth() <= 0 || getHeight() <= 0) {
          super.paint(g);
          return;
        }
        Rectangle clip = g.getClipBounds();
        if (clip == null) clip = new Rectangle(0, 0, getWidth(), getHeight());
        clip = clip.intersection(new Rectangle(0, 0, getWidth(), getHeight()));
        if (clip.isEmpty()) return;
        java.awt.image.BufferedImage buf = new java.awt.image.BufferedImage(clip.width, clip.height,
            java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D bg = buf.createGraphics();
        bg.translate(-clip.x, -clip.y);
        bg.setClip(clip);
        rp.paint(bg);
        bg.dispose();
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setComposite(AlphaComposite.Src);
        g2.drawImage(buf, clip.x, clip.y, null);
        g2.dispose();
      }

      @Override public void update(Graphics g) { paint(g); }
    };
    w.setType(Window.Type.UTILITY);        // stays with (and above) the app window, no taskbar entry
    w.setFocusableWindowState(false);      // clicks never take keyboard focus from the player
    w.setAutoRequestFocus(false);
    if (translucent) {
      try {
        w.setBackground(new Color(0, 0, 0, 0));
        w.getRootPane().setOpaque(false);
        w.getLayeredPane().setOpaque(false);
      } catch (RuntimeException | Error ex) { // per-pixel translucency refused: cards are drawn solid
        chromeLayer.solid = true;
      }
    } else {
      chromeLayer.solid = true;
      // Outside the cards only the shape's edge can ever show: dark like the video, never a white flash.
      w.setBackground(Color.BLACK);
      w.getRootPane().setBackground(Color.BLACK);
      w.getLayeredPane().setBackground(Color.BLACK);
    }
    chromeLayer.setOpaque(false);
    w.setContentPane(chromeLayer);
    if (argbUnshaped && Boolean.getBoolean("cosmistream.hud.fullrepaint")) {
      previousRepaintManager = RepaintManager.currentManager(w);
      RepaintManager.setCurrentManager(new FullLayerRepaints(w, chromeLayer));
    }
    if (argbUnshaped && videoMouse != null) {
      // The window covers the video: what lands beside the cards is the video's.
      chromeLayer.addMouseListener(videoMouse);
      chromeLayer.addMouseMotionListener(videoMouse);
      chromeLayer.addMouseWheelListener(videoMouse);
    }
    if (glass) {
      try {
        w.setOpacity(GLASS_OPACITY);
      } catch (RuntimeException ex) {
        System.err.println("Player controls: no window opacity (" + ex + "); solid cards");
      }
    }
    chromeWindow = w;

    chromeFollower = new java.awt.event.ComponentAdapter() {
      @Override public void componentResized(java.awt.event.ComponentEvent e) { syncChrome(); }
      @Override public void componentMoved(java.awt.event.ComponentEvent e) { syncChrome(); }
      @Override public void componentShown(java.awt.event.ComponentEvent e) { syncChrome(); }
      @Override public void componentHidden(java.awt.event.ComponentEvent e) { syncChrome(); }
    };
    addComponentListener(chromeFollower);
    frame.addComponentListener(chromeFollower);
    frameWatcher = new java.awt.event.WindowAdapter() {
      @Override public void windowActivated(java.awt.event.WindowEvent e) {
        otherAppActive = false;
        setChromeSuspended(false);
        activity();
      }
      @Override public void windowDeiconified(java.awt.event.WindowEvent e) {
        otherAppActive = false;
        setChromeSuspended(false);
        activity();
      }
      @Override public void windowIconified(java.awt.event.WindowEvent e) { setChromeSuspended(true); }
      @Override public void windowDeactivated(java.awt.event.WindowEvent e) {
        // Keep it while one of our own windows (dialogs, menus) takes over; hide it for other apps.
        // In PiP (always on top), the user works in another app and hovers the mini-player to control it:
        // keep the chrome window alive and let autoHideChrome() fade it out when the pointer leaves.
        if (pipMode) return;
        Window to = e.getOppositeWindow();
        boolean ours = false;
        for (Window o = to; o != null; o = o.getOwner()) if (o == frame) ours = true;
        if (!ours) {
          otherAppActive = true;
          setChromeSuspended(true);
        }
      }
    };
    frame.addWindowListener(frameWatcher);
    // Mouse movement over the cards counts as activity (the canvas only sees moves over the bare video).
    activityHook = ev -> {
      if (ev.getSource() instanceof Component c && SwingUtilities.getWindowAncestor(c) == chromeWindow) activity();
    };
    Toolkit.getDefaultToolkit().addAWTEventListener(activityHook,
        AWTEvent.MOUSE_MOTION_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_WHEEL_EVENT_MASK);
    // Not frame.isActive(): playback usually starts right after a modal dialog (torrent buffering) was disposed,
    // when the frame has not got focus back yet. Suspending then left the HUD hidden for good whenever the
    // window manager didn't send WINDOW_ACTIVATED afterwards (black screen, no controls). Our own dialog still
    // being active counts as "ours"; only another application being active (or the frame minimised) suspends.
    chromeSuspended = isIconified() || !ourWindowActive();
    SwingUtilities.invokeLater(this::syncChrome);
  }

  private void detachChrome() {
    if (chromeWindow == null) return;
    removeComponentListener(chromeFollower);
    frame.removeComponentListener(chromeFollower);
    frame.removeWindowListener(frameWatcher);
    Toolkit.getDefaultToolkit().removeAWTEventListener(activityHook);
    chromeWindow.setVisible(false);
    chromeWindow.dispose();
    if (previousRepaintManager != null) {
      RepaintManager.setCurrentManager(previousRepaintManager);
      previousRepaintManager = null;
    }
    chromeWindow = null;
    glassWindowId = null;
    glassBlurRegion = "";
  }

  /** Our window was active and another application's took over (WINDOW_DEACTIVATED). */
  private boolean otherAppActive;

  private boolean isIconified() {
    return (frame.getExtendedState() & Frame.ICONIFIED) != 0;
  }

  /** True when the frame or one of the windows it owns (dialogs, menus, the chrome) is the active window. */
  private boolean ourWindowActive() {
    if (frame.isActive()) return true;
    Window a = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
    for (Window o = a; o != null; o = o.getOwner()) if (o == frame) return true;
    return false;
  }

  /**
   * Safety net for missed WINDOW_ACTIVATED events: resumes the chrome once our window is active again, or when the
   * pointer moves over the (visible, non-minimised) video. Not after another application took over: showing the
   * controls again raised them, and with them the video and the app's window, over the window in use.
   */
  private void reconcileChromeSuspended(boolean pointerActivity) {
    if (!chromeSuspended || chromeWindow == null || isIconified()) return;
    boolean active = ourWindowActive();
    if (active) otherAppActive = false;
    if (active || (pointerActivity && !otherAppActive)) setChromeSuspended(false);
  }

  private void setChromeSuspended(boolean s) {
    if (chromeSuspended == s) return;
    chromeSuspended = s;
    syncChrome();
  }

  /** Places the chrome window exactly over the video area (this panel), or hides it. */
  private void syncChrome() {
    JWindow w = chromeWindow;
    if (w == null) return;
    if (stopped || !isShowing() || chromeSuspended || getWidth() < 50 || getHeight() < 50) {
      if (w.isVisible()) w.setVisible(false);
      return;
    }
    Point p = getLocationOnScreen();
    Rectangle r = new Rectangle(p.x, p.y, getWidth(), getHeight());
    if (!r.equals(w.getBounds()) || chromeLayer.getWidth() != r.width || chromeLayer.getHeight() != r.height) {
      w.setBounds(r);
      chromeLayer.setSize(r.width, r.height); // before the window's first layout pass
      chromeLayer.relayout();
    } else {
      chromeLayer.applyShape();
    }
  }

  private static Cursor blank;

  private static Cursor blankCursor() {
    if (blank == null) {
      try {
        blank = Toolkit.getDefaultToolkit().createCustomCursor(
            new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), new Point(0, 0), "blank");
      } catch (RuntimeException ex) {
        blank = Cursor.getDefaultCursor();
      }
    }
    return blank;
  }

  // =====================================================================================
  // Helpers
  // =====================================================================================

  private static <T extends JComponent> T nf(T c) {
    c.setFocusable(false); // keep keyboard focus on the player (Space must not "click" a button)
    return c;
  }

  static String fmt(double sec) {
    if (Double.isNaN(sec) || sec < 0 || Double.isInfinite(sec)) return "0:00";
    long s = (long) sec;
    // The player asks for the same second many times: mpv reports the position several times in each.
    TimeText hit = TIME_TEXTS[(int) (s & 15)];
    if (hit != null && hit.sec == s) return hit.text;
    String text = s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    TIME_TEXTS[(int) (s & 15)] = new TimeText(s, text);
    return text;
  }

  private record TimeText(long sec, String text) {}
  private static final TimeText[] TIME_TEXTS = new TimeText[16];

  static String rate(long bytesPerSec) {
    if (bytesPerSec >= 1024 * 1024) return I18n.num(bytesPerSec / (1024.0 * 1024), 1) + " MB/s";
    if (bytesPerSec >= 1024) return (bytesPerSec / 1024) + " KB/s";
    return bytesPerSec + " B/s";
  }

  private static String size(long bytes) {
    if (bytes >= 1L << 30) return I18n.num(bytes / (double) (1L << 30), 2) + " GB";
    return String.format(Locale.ROOT, "%.0f MB", bytes / (double) (1L << 20));
  }

  private static String speedText(double s) {
    if (s == 1.0) return "1\u00D7";
    return (s == Math.rint(s) ? String.format(Locale.ROOT, "%.0f", s) : I18n.num(s, 2).replaceAll("0$", "")) + "\u00D7";
  }

  private static String delayText(double d) {
    long ms = Math.round(d * 1000);
    return (ms > 0 ? "+" : "") + ms + " ms";
  }

  private static String prettyState(String s) {
    if (s == null) return "";
    String t = s.toLowerCase(Locale.ROOT).replace('_', ' ');
    return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
  }

  private static String hostOf(String u) {
    try {
      String h = java.net.URI.create(u).getHost();
      if (h == null) return "Direct stream";
      return h.equals("127.0.0.1") || h.equals("localhost") ? "Local stream" : h;
    } catch (RuntimeException ex) {
      return "Direct stream";
    }
  }

  private static String escape(String s) {
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  // =====================================================================================
  // Components
  // =====================================================================================

  /** Seek bar with played / buffered ranges, chapter ticks, intro bands and floating hover timestamp. */
  private final class SeekBar extends JComponent {
    boolean dragging;
    double dragValue;
    private int hoverX = -1;

    SeekBar() {
      setPreferredSize(Theme.dim(600, 34));
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      MouseAdapter ma = new MouseAdapter() {
        @Override public void mousePressed(MouseEvent e) {
          if (!canSeek()) return;
          dragging = true;
          dragValue = valueAt(e.getX());
          refreshAll();
        }
        @Override public void mouseDragged(MouseEvent e) {
          activity();
          hoverX = e.getX();
          if (!dragging) return;
          dragValue = valueAt(e.getX());
          refreshAll();
        }
        @Override public void mouseReleased(MouseEvent e) {
          if (!dragging) return;
          dragging = false;
          dragValue = valueAt(e.getX());
          pos = dragValue; // optimistic until mpv reports the new time-pos
          seekTo(dragValue);
          refreshAll();
          requestFocusInWindowOfPlayer();
        }
        @Override public void mouseMoved(MouseEvent e) { hoverX = e.getX(); activity(); repaint(); }
        @Override public void mouseExited(MouseEvent e) { hoverX = -1; repaint(); }
      };
      addMouseListener(ma);
      addMouseMotionListener(ma);
    }

    private boolean canSeek() { return duration > 0 && (seekable || !fileLoaded); }

    private double valueAt(int x) {
      int pad = 10;
      double r = Math.max(0, Math.min(1, (x - pad) / (double) Math.max(1, getWidth() - 2 * pad)));
      return r * (duration > 0 ? duration : 0);
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      int pad = 10;
      int w = getWidth() - 2 * pad;
      boolean hot = hoverX >= 0 || dragging;
      int th = hot ? 7 : 4;
      int cy = getHeight() - 11;
      int y = cy - th / 2;
      g2.setColor(Theme.alpha(Theme.TEXT, 34));
      g2.fill(new RoundRectangle2D.Float(pad, y, w, th, th, th));
      if (duration > 0) {
        double cur = dragging ? dragValue : (Double.isNaN(pos) ? 0 : pos);
        // buffered ahead (demuxer cache)
        if (cacheAhead > 0 && !Double.isNaN(pos)) {
          int bx = pad + (int) (w * Math.min(1, pos / duration));
          int bw = (int) (w * Math.min(1, cacheAhead / duration));
          g2.setColor(Theme.alpha(Theme.TEXT, 75));
          g2.fill(new RoundRectangle2D.Float(bx, y, Math.min(bw, pad + w - bx), th, th, th));
        }
        // intro chapters
        for (int i = 0; i < chapters.size(); i++) {
          MpvTracks.Chapter c = chapters.get(i);
          if (!MpvTracks.isIntroTitle(c.title())) continue;
          double end = i + 1 < chapters.size() ? chapters.get(i + 1).time() : duration;
          int x1 = pad + (int) (w * c.time() / duration);
          int x2 = pad + (int) (w * Math.min(1, end / duration));
          g2.setColor(Theme.alpha(Theme.GOLD, 130));
          g2.fill(new RoundRectangle2D.Float(x1, y, Math.max(3, x2 - x1), th, th, th));
        }
        int px = pad + (int) (w * Math.min(1, cur / duration));
        int playedW = Math.max(0, px - pad);
        if (playedW > 0) {
          g2.setPaint(new GradientPaint(pad, y, Theme.GOLD, px, y, Theme.GOLD_BRIGHT));
          g2.fill(new RoundRectangle2D.Float(pad, y, playedW, th, th, th));
        }
        // skip segments (SponsorBlock), over the progress so they stay visible
        for (SkipSegment sg : skipSegments) {
          int x1 = pad + (int) (w * Math.max(0, sg.start()) / duration);
          int x2 = pad + (int) (w * Math.min(1, (Double.isInfinite(sg.end()) ? duration : sg.end()) / duration));
          g2.setColor(sg.color() == null ? Theme.EMERALD : sg.color());
          g2.fillRect(x1, y, Math.max(2, x2 - x1), th);
        }
        // chapter ticks
        g2.setColor(Theme.alpha(Theme.BG, 210));
        for (MpvTracks.Chapter c : chapters) {
          if (c.time() <= 0.5) continue;
          int cx = pad + (int) (w * c.time() / duration);
          g2.fillRect(cx - 1, y, 2, th);
        }
        if (hot) {
          int hx = dragging ? px : Math.max(pad, Math.min(pad + w, hoverX));
          if (!dragging) {
            g2.setColor(Theme.alpha(Theme.TEXT, 130));
            g2.fillRect(hx - 1, y - 2, 2, th + 4);
          }
          // Instant scrubbed time pill above the track
          double hv = dragging ? dragValue : valueAt(hx);
          String chapter = null;
          for (MpvTracks.Chapter c : chapters) if (c.time() <= hv) chapter = c.title();
          String label = fmt(hv) + (chapter != null && !chapter.isBlank() ? " \u00B7 " + chapter : "");
          g2.setFont(Theme.font(Font.BOLD, 11f));
          FontMetrics fm = g2.getFontMetrics();
          if (label.length() > 38) label = label.substring(0, 37) + "\u2026";
          int tw = fm.stringWidth(label) + 12;
          int thPill = 16;
          int tx = Math.max(2, Math.min(getWidth() - tw - 2, hx - tw / 2));
          g2.setColor(Theme.alpha(Theme.SURFACE, 235));
          g2.fill(new RoundRectangle2D.Float(tx, 0, tw, thPill, thPill, thPill));
          g2.setColor(Theme.alpha(Theme.TEXT, 36));
          g2.draw(new RoundRectangle2D.Float(tx + 0.5f, 0.5f, tw - 1f, thPill - 1f, thPill, thPill));
          g2.setColor(Theme.TEXT);
          g2.drawString(label, tx + 6, 12);
        }
        int knob = hot ? 14 : 10;
        if (hot) {
          g2.setColor(Theme.alpha(Theme.GOLD, 90));
          g2.fillOval(px - knob / 2 - 4, cy - knob / 2 - 4, knob + 8, knob + 8);
        }
        g2.setColor(Theme.TEXT);
        g2.fillOval(px - knob / 2, cy - knob / 2, knob, knob);
      }
      g2.dispose();
    }
  }

  private void requestFocusInWindowOfPlayer() {
    requestFocusInWindow();
  }

  /** Horizontal volume slider (0-100 %, mpv allows up to 130 via keys/wheel). */
  private final class VolumeBar extends JComponent {
    VolumeBar() {
      setPreferredSize(Theme.dim(92, 30));
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setToolTipText("Volume (\u2191 / \u2193, mouse wheel)");
      MouseAdapter ma = new MouseAdapter() {
        @Override public void mousePressed(MouseEvent e) { setFrom(e.getX()); }
        @Override public void mouseDragged(MouseEvent e) { setFrom(e.getX()); }
        @Override public void mouseWheelMoved(MouseWheelEvent e) { changeVolume(-e.getWheelRotation() * 5); }
      };
      addMouseListener(ma);
      addMouseMotionListener(ma);
      addMouseWheelListener(ma);
    }

    private void setFrom(int x) {
      double v = Math.round(Math.max(0, Math.min(1, (x - 6) / (double) Math.max(1, getWidth() - 12))) * 100);
      volume = v;
      set("volume", v);
      if (muted && v > 0) set("mute", false);
      repaint();
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth() - 12;
      int y = getHeight() / 2 - 2;
      g2.setColor(Theme.alpha(Theme.TEXT, 34));
      g2.fillRoundRect(6, y, w, 4, 4, 4);
      double r = Math.max(0, Math.min(1, volume / 100.0));
      int px = 6 + (int) (w * r);
      g2.setColor(muted ? Theme.TEXT_DIM : Theme.GOLD);
      g2.fillRoundRect(6, y, Math.max(0, px - 6), 4, 4, 4);
      g2.setColor(muted ? Theme.TEXT_DIM : Theme.TEXT);
      g2.fillOval(px - 5, getHeight() / 2 - 5, 10, 10);
      g2.dispose();
    }
  }

  /** Side-panel tab with its own accent colour (null = the theme accent) and an optional track count. */
  private static final class TypeTab extends JButton {
    private final Color fixedAccent;
    private boolean active;
    private boolean hovered;
    private int count = -1;

    TypeTab(String text, Color accent) {
      super(text);
      this.fixedAccent = accent;
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setRolloverEnabled(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(Theme.font(Font.BOLD, 12f));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    private Color accent() { return fixedAccent != null ? fixedAccent : Theme.GOLD; }

    void setActive(boolean a) {
      active = a;
      repaint();
    }

    void setCount(int n) {
      if (n == count) return;
      count = n;
      revalidate();
      repaint();
    }

    private String badge() { return count > 0 ? String.valueOf(count) : null; }

    @Override public Dimension getPreferredSize() {
      FontMetrics fm = getFontMetrics(getFont());
      return new Dimension(fm.stringWidth(getText()) + Theme.s(20), Theme.s(30));
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      int w = getWidth(), h = getHeight();
      Color a = accent();
      g2.setColor(active ? Theme.alpha(a, hovered ? 70 : 52) : (hovered ? Theme.SURFACE_ALT : Theme.SURFACE));
      g2.fillRoundRect(0, 0, w, h, h, h);
      if (active) {
        g2.setColor(Theme.alpha(a, 150));
        g2.drawRoundRect(0, 0, w - 1, h - 1, h, h);
      }
      g2.setFont(getFont());
      FontMetrics fm = g2.getFontMetrics();
      FontMetrics fbm = g2.getFontMetrics(Theme.font(Font.BOLD, 10.5f));
      int dot = Theme.s(7);
      int textW = fm.stringWidth(getText());
      String b0 = badge();
      int badgeW = b0 == null ? 0 : Theme.s(5) + fbm.stringWidth(b0) + Theme.s(10);
      int dotW = dot + Theme.s(5);
      int avail = w - Theme.s(12);
      boolean showDot = true;
      if (textW + dotW + badgeW > avail) badgeW = 0;      // narrow: the banner still shows the count
      if (textW + dotW + badgeW > avail) showDot = false;
      int x = Math.max(Theme.s(6), (w - (textW + (showDot ? dotW : 0) + badgeW)) / 2);
      if (showDot) {
        g2.setColor(active ? a : Theme.alpha(a, 170));
        g2.fillOval(x, (h - dot) / 2, dot, dot);
        x += dotW;
      }
      g2.setColor(active ? a : Theme.TEXT);
      g2.drawString(getText(), x, (h + fm.getAscent() - fm.getDescent()) / 2f);
      x += fm.stringWidth(getText());
      String b = badgeW > 0 ? b0 : null;
      if (b != null) {
        g2.setFont(Theme.font(Font.BOLD, 10.5f));
        FontMetrics fb = g2.getFontMetrics();
        int bw = fb.stringWidth(b) + Theme.s(10), bh = Theme.s(17);
        int bx = x + Theme.s(5), by = (h - bh) / 2;
        g2.setColor(Theme.alpha(a, active ? 90 : 45));
        g2.fillRoundRect(bx, by, bw, bh, bh, bh);
        g2.setColor(Theme.TEXT);
        g2.drawString(b, bx + (bw - fb.stringWidth(b)) / 2f, by + (bh + fb.getAscent() - fb.getDescent()) / 2f);
      }
      g2.dispose();
    }
  }

  /** A selectable row in the tracks panel (radio-style). */
  private final class OptionRow extends JComponent {
    private final String label;
    private final String detail;
    private final boolean selected;
    private final Color accent = rowAccent;
    private boolean hovered;

    OptionRow(String label, String detail, boolean selected, Runnable action) {
      this.label = label;
      this.detail = detail == null ? "" : detail;
      this.selected = selected;
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setAlignmentX(Component.LEFT_ALIGNMENT);
      int h = this.detail.isEmpty() ? 38 : 52;
      setPreferredSize(new Dimension(SIDE_WIDTH - 40, h));
      setMaximumSize(new Dimension(Integer.MAX_VALUE, h));
      setToolTipText(Theme.plain(this.detail.isEmpty() ? label : label + " \u2014 " + this.detail));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
        @Override public void mouseClicked(MouseEvent e) {
          action.run();
          requestFocusInWindowOfPlayer();
        }
      });
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int h = getHeight() - 4;
      if (selected || hovered) {
        g2.setColor(selected ? Theme.alpha(accent, hovered ? 52 : 36) : Theme.alpha(Theme.TEXT, 16));
        g2.fill(new RoundRectangle2D.Float(0, 2, w, h, 12, 12));
      }
      // radio
      int cy = 2 + h / 2;
      g2.setStroke(new BasicStroke(1.6f));
      g2.setColor(selected ? accent : Theme.alpha(Theme.TEXT, 110));
      g2.drawOval(12, cy - 8, 16, 16);
      if (selected) g2.fillOval(16, cy - 4, 8, 8);
      int tx = 40;
      FontMetrics fm;
      g2.setFont(Theme.font(Font.BOLD, 13f));
      fm = g2.getFontMetrics();
      g2.setColor(Theme.TEXT);
      if (detail.isEmpty()) {
        g2.drawString(clip(label, fm, w - tx - 10), tx, cy + fm.getAscent() / 2 - 2);
      } else {
        g2.drawString(clip(label, fm, w - tx - 10), tx, cy - 3);
        g2.setFont(Theme.font(Font.PLAIN, 11.5f));
        FontMetrics fm2 = g2.getFontMetrics();
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(clip(detail, fm2, w - tx - 10), tx, cy + fm2.getAscent() + 1);
      }
      g2.dispose();
    }
  }

  private static String clip(String s, FontMetrics fm, int max) {
    if (fm.stringWidth(s) <= max) return s;
    String e = "\u2026";
    int n = s.length();
    while (n > 0 && fm.stringWidth(s.substring(0, n) + e) > max) n--;
    return s.substring(0, n) + e;
  }

  /** 0-4 signal bars. */
  private static final class SignalBars extends JComponent {
    private int level;
    private final int size;

    SignalBars(int size) {
      this.size = size;
      setPreferredSize(new Dimension(size, size));
      setMinimumSize(new Dimension(size, size));
      setOpaque(false);
    }

    void setLevel(int l) {
      if (l != level) {
        level = l;
        repaint();
      }
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      paintBars(g2, level, (getWidth() - size) / 2, (getHeight() - size) / 2, size);
      g2.dispose();
    }
  }

  static void paintBars(Graphics2D g2, int level, int x, int y, int size) {
    double gap = size * 0.08;
    double bw = (size - 3 * gap) / 4.0;
    Color on = healthColor(level);
    for (int i = 0; i < 4; i++) {
      double bh = size * (0.3 + 0.7 * (i + 1) / 4.0);
      double bx = x + i * (bw + gap);
      double by = y + size - bh;
      g2.setColor(i < level ? on : Theme.alpha(Theme.TEXT, 40));
      g2.fill(new RoundRectangle2D.Double(bx, by, bw, bh, bw * 0.6, bw * 0.6));
    }
  }

  /** Top-bar chip: signal bars + peer count; opens the stream panel. */
  private static final class SignalChip extends JButton {
    private int level;
    private boolean hovered;

    SignalChip() {
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(Theme.font(Font.BOLD, 12.5f));
      setForeground(Theme.TEXT);
      setBorder(Theme.pad(7, 38, 7, 14));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void set(int level, String text) {
      this.level = level;
      if (!I18n.display(text).equals(getText())) setText(text);
      repaint();
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int h = getHeight();
      g2.setColor(Theme.alpha(Theme.TEXT, hovered ? 48 : 26));
      g2.fillRoundRect(0, 0, getWidth(), h, h, h);
      paintBars(g2, level, 14, (h - 16) / 2, 16);
      g2.dispose();
      super.paintComponent(g);
    }
  }


  // =====================================================================================
  // Floating chrome building blocks
  // =====================================================================================

  private static final int CARD_RADIUS = 20;

  /**
   * Bottom row: first child flush left, third flush right, second centered on the whole row (not just the space
   * between the sides) and only pushed aside when a side group would overlap it. When the three do not fit on one
   * line (narrow window, side drawer open) the right group wraps onto a second, right-aligned line so the transport
   * never gets squeezed. The preferred height follows the row's current width; a change of line count re-validates.
   */
  private static final class SidesCenterLayout implements LayoutManager {
    private final int gap;
    private final int lineGap = 8;
    private boolean prefTwoLines;

    SidesCenterLayout(int gap) {
      this.gap = gap;
    }

    @Override public void addLayoutComponent(String name, Component comp) {}

    @Override public void removeLayoutComponent(Component comp) {}

    private boolean twoLines(Dimension l, Dimension c, Dimension r, int width) {
      return width > 0 && l.width + c.width + r.width + 2 * gap > width;
    }

    @Override public Dimension preferredLayoutSize(Container parent) {
      synchronized (parent.getTreeLock()) {
        Insets in = parent.getInsets();
        Component[] cs = parent.getComponents();
        if (cs.length < 3) return new Dimension(in.left + in.right, in.top + in.bottom);
        Dimension l = cs[0].getPreferredSize();
        Dimension c = cs[1].getPreferredSize();
        Dimension r = cs[2].getPreferredSize();
        int line1 = Math.max(l.height, c.height);
        prefTwoLines = twoLines(l, c, r, parent.getWidth() - in.left - in.right);
        int w = 2 * Math.max(l.width, r.width) + c.width + 2 * gap;
        int h = prefTwoLines ? line1 + lineGap + r.height : Math.max(line1, r.height);
        return new Dimension(w + in.left + in.right, h + in.top + in.bottom);
      }
    }

    @Override public Dimension minimumLayoutSize(Container parent) {
      return preferredLayoutSize(parent);
    }

    @Override public void layoutContainer(Container parent) {
      synchronized (parent.getTreeLock()) {
        Component[] cs = parent.getComponents();
        if (cs.length < 3) return;
        Insets in = parent.getInsets();
        int x0 = in.left;
        int y0 = in.top;
        int w = parent.getWidth() - in.left - in.right;
        int h = parent.getHeight() - in.top - in.bottom;
        Dimension l = cs[0].getPreferredSize();
        Dimension c = cs[1].getPreferredSize();
        Dimension r = cs[2].getPreferredSize();
        boolean two = twoLines(l, c, r, w);
        if (two != prefTwoLines) SwingUtilities.invokeLater(parent::revalidate); // height was sized for the other mode
        int lw = Math.min(l.width, w);
        if (two) {
          int line1 = Math.max(l.height, c.height);
          int cx = Math.max(x0 + lw + gap, x0 + (w - c.width) / 2);
          int cw = Math.max(0, Math.min(c.width, x0 + w - cx));
          cs[0].setBounds(x0, y0 + (line1 - l.height) / 2, lw, l.height);
          cs[1].setBounds(cx, y0 + (line1 - c.height) / 2, cw, c.height);
          int rw = Math.min(r.width, w);
          cs[2].setBounds(x0 + w - rw, y0 + line1 + lineGap, rw, r.height);
          return;
        }
        int rw = Math.min(r.width, Math.max(0, w - lw - gap));
        int rx = x0 + w - rw;
        int cx = x0 + (w - c.width) / 2;
        if (cx + c.width > rx - gap) cx = rx - gap - c.width;
        if (cx < x0 + lw + gap) cx = x0 + lw + gap;
        int cw = Math.max(0, Math.min(c.width, rx - gap - cx));
        cs[0].setBounds(x0, y0 + (h - l.height) / 2, lw, Math.min(l.height, h));
        cs[1].setBounds(cx, y0 + (h - c.height) / 2, cw, Math.min(c.height, h));
        cs[2].setBounds(rx, y0 + (h - r.height) / 2, rw, Math.min(r.height, h));
      }
    }
  }

  /**
   * A control group. Floating: a clean rounded card with subtle transparency when per-pixel translucency is available.
   * Docked: a flat bar in its background color.
   */
  private final class Card extends JPanel {
    Card(LayoutManager layout) {
      super(layout);
      setOpaque(false);
      setBackground(Theme.BG);
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      if (!floating) {
        g2.setColor(getBackground());
        g2.fillRect(0, 0, w, h);
      } else {
        boolean seeThrough = translucent && !chromeLayer.solid;
        Color base = getBackground();
        int alpha = this == sidePanel ? 238 : 208;
        RoundRectangle2D shape = new RoundRectangle2D.Float(0, 0, w, h, CARD_RADIUS, CARD_RADIUS);
        if (seeThrough) {
          g2.setComposite(AlphaComposite.Src);
          // Linux (KWin blur behind): dark like Konsole's toolbar, the blurred video showing through.
          // Linux: the theme's own background, a little more see-through than elsewhere (the blur keeps it readable).
          g2.setColor(argbUnshaped ? glassFill(base, this == sidePanel ? 244 : 232) : Theme.alpha(base, alpha));
          g2.fill(shape);
          g2.setComposite(AlphaComposite.SrcOver);
        } else {
          // Glass: dark like Konsole's blurred toolbar; the blurred video tints it through the window's opacity.
          g2.setColor(base);
          g2.fill(shape);
        }
        if (argbUnshaped && plasmaHeaderColor() != null) {
          // KDE Plasma: nothing over the scheme's header colour, exactly as Konsole's toolbar is drawn.
        } else if (glass || argbUnshaped) {
          // Frosted glass (Plasma / Konsole): a very faint light sheen, stronger at the top, and a soft brighter edge.
          g2.setPaint(new GradientPaint(0, 0, Theme.alpha(Theme.TEXT, 16), 0, h, Theme.alpha(Theme.TEXT, 4)));
          g2.fill(shape);
          g2.setPaint(new GradientPaint(0, 0, Theme.alpha(Theme.TEXT, 48), 0, Math.min(h, 36), Theme.alpha(Theme.TEXT, 16)));
          g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, CARD_RADIUS, CARD_RADIUS));
        } else {
          g2.setColor(Theme.alpha(Theme.TEXT, 30));
          g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, CARD_RADIUS, CARD_RADIUS));
        }
      }
      g2.dispose();
    }
  }

  /** Content of the chrome window: positions the cards over the video and shapes the window to them. */
  private final class ChromeLayer extends JPanel {
    /** Cards are painted opaque (no per-pixel translucency available). */
    boolean solid;

    ChromeLayer() {
      super(null);
      setOpaque(false);
    }

    @Override protected void paintComponent(Graphics g) {
      if (translucent && !solid) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setComposite(AlphaComposite.Clear);
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
      }
    }

    /** Re-positions the cards and re-applies the window shape (call after any card's visibility/size changes). */
    void relayout() {
      if (!floating) return;
      doLayout();
      applyShape();
      repaint();
    }

    @Override public void doLayout() {
      int w = getWidth();
      int h = getHeight();
      if (w <= 0 || h <= 0) return;
      if (pipMode) {
        if (topLeft.isVisible()) topLeft.setVisible(false);
        if (controlsBar.isVisible()) controlsBar.setVisible(false);
        if (ratingCard.isVisible()) ratingCard.setVisible(false);
        if (upNextBar.isVisible()) upNextBar.setVisible(false);
        if (skipBar.isVisible()) skipBar.setVisible(false);
        String sz = PipGeometry.sizeLabel(w);
        if (!sz.equals(pipSizeBtn.getText())) pipSizeBtn.setText(sz);
        int m = 8;
        Dimension tr = pipTopRightCard.getPreferredSize();
        int trW = Math.min(tr.width, Math.max(80, w - 2 * m));
        int trH = tr.height;
        pipTopRightCard.setBounds(w - m - trW, m, trW, trH);

        Dimension tl = pipTopCard.getPreferredSize();
        int tlMax = Math.max(0, w - 3 * m - trW);
        if (tlMax >= 72) {
          pipTopCard.setBounds(m, m, Math.min(tl.width, tlMax), Math.max(tl.height, trH));
        } else {
          pipTopCard.setBounds(m, m, 0, 0);
        }

        int bw = Math.max(180, w - 2 * m);
        pipBottomCard.setSize(bw, Math.max(1, pipBottomCard.getHeight()));
        pipBottomCard.doLayout();
        int bh = pipBottomCard.getPreferredSize().height;
        pipBottomCard.setBounds(m, Math.max(m, h - m - bh), bw, bh);

        if (openingStage != null && openingStage.isVisible()) {
          openingStage.setBounds(0, 0, w, h);
        }
        if (loadingCard.isVisible()) {
          Dimension d = loadingCard.getPreferredSize();
          int cw = Math.min(d.width, bw);
          loadingCard.setBounds(m + (bw - cw) / 2, Math.max(m, (h - d.height) / 2), cw, d.height);
        }
        for (Component c : getComponents()) if (c.isVisible()) c.validate();
        if (!shaping) {
          shaping = true;
          try { applyShape(); } finally { shaping = false; }
        }
        return;
      }
      int m = w < 760 ? 10 : 16;
      boolean side = sidePanel.isVisible();
      int sideW = side ? Math.min(SIDE_WIDTH, w - 2 * m) : 0;
      int right = side ? w - m - sideW - 12 : w - m; // right edge of the area left of the drawer
      if (side) sidePanel.setBounds(w - m - sideW, m, sideW, h - 2 * m);

      Dimension tl = topLeft.getPreferredSize();
      int topH = tl.height;
      int tlMax = Math.max(180, right - m);
      topLeft.setBounds(m, m, Math.min(tl.width, tlMax), topH);

      if (ratingCard.isVisible()) {
        Dimension rd = ratingCard.getPreferredSize();
        ratingCard.setBounds(m, m + topH + 12, Math.min(rd.width, right - m), rd.height);
      }

      int bw = Math.max(200, right - m);
      // Width first: the bottom row wraps onto two lines when narrow, so its preferred height depends on the width.
      controlsBar.setSize(bw, Math.max(1, controlsBar.getHeight()));
      controlsBar.doLayout();
      int bh = controlsBar.getPreferredSize().height;
      controlsBar.setBounds(m, h - m - bh, bw, bh);

      int y = (controlsBar.isVisible() ? h - m - bh : h - m) - 12;
      for (Card c : new Card[]{upNextBar, skipBar}) {
        if (!c.isVisible()) continue;
        Dimension d = c.getPreferredSize();
        int cw = Math.min(Math.max(d.width, 380), Math.min(640, bw));
        c.setBounds(right - cw, y - d.height, cw, d.height);
        y -= d.height + 10;
      }

      if (openingStage != null && openingStage.isVisible()) {
        openingStage.setBounds(0, 0, w, h);
      }

      if (loadingCard.isVisible()) {
        Dimension d = loadingCard.getPreferredSize();
        int cw = Math.min(Math.max(d.width, 340), bw);
        loadingCard.setBounds(m + (bw - cw) / 2, Math.max(m, (h - d.height) / 2), cw, d.height);
      }
      for (Component c : getComponents()) if (c.isVisible()) c.validate();
      // Swing also lays the cards out by itself (a card's text changed, e.g. the title card's second line from the
      // file name to "Paused"): the shape must follow, or the old, larger shape shows the window's blank background
      // as a white box beside the shrunk card.
      if (!shaping) {
        shaping = true;
        try { applyShape(); } finally { shaping = false; }
      }
    }

    private boolean shaping;

    /** Window shape = the visible cards, so everything else (the bare video) gets the clicks. */
    void applyShape() {
      JWindow win = chromeWindow;
      if (win == null) return;
      java.awt.geom.Area area = new java.awt.geom.Area();
      for (Component c : getComponents()) {
        if (!c.isVisible() || c.getWidth() <= 0 || c.getHeight() <= 0) continue;
        area.add(new java.awt.geom.Area(new RoundRectangle2D.Float(c.getX(), c.getY(), c.getWidth(), c.getHeight(),
            CARD_RADIUS, CARD_RADIUS)));
      }
      boolean live = !stopped && !chromeSuspended && PlayerOverlay.this.isShowing();
      if (!live) {
        if (win.isVisible()) win.setVisible(false);
        return;
      }
      if (argbUnshaped) {
        // No shape: the see-through window stays over the whole video; only the blur follows the cards.
        if (!win.isVisible()) win.setVisible(true);
        updateGlassBlur(win);
        return;
      }
      if (area.isEmpty()) {
        // The controls faded out: keep the window mapped rather than hiding it, or the window manager plays its open
        // / close animation every time the controls fade. Not with an empty shape: AWT takes an empty region as "no
        // shape", i.e. the whole (black) window, which covered the video. One pixel in the corner stays instead.
        if (win.isVisible()) {
          try {
            win.setShape(new Rectangle(0, 0, 1, 1));
          } catch (RuntimeException ex) {
            win.setVisible(false);
          }
          if (glass) updateGlassBlur(win); // no cards: no blur patches left over the video
        }
        return;
      }
      try {
        win.setShape(area);
      } catch (RuntimeException ex) {
        return; // shaping refused at runtime: keep the window hidden rather than covering the video
      }
      if (!win.isVisible()) win.setVisible(true);
      if (glass) updateGlassBlur(win);
    }

    /**
     * Glass: asks KWin to blur what is behind each visible card. Each card is two rectangles (a cross: full width
     * minus the corners' height, full height minus the corners' width), so the square blur never shows outside the
     * card's rounded corners. Other compositors ignore the property; the cards are then just see-through.
     */
    private void updateGlassBlur(JWindow win) {
      StringBuilder region = new StringBuilder();
      int r = CARD_RADIUS / 2;
      for (Component c : getComponents()) {
        if (!c.isVisible() || c.getWidth() <= 2 * r || c.getHeight() <= 2 * r) continue;
        if (c == openingStage) continue; // the full-stage opening animation covers the video anyway
        int x = c.getX(), y = c.getY(), cw = c.getWidth(), ch = c.getHeight();
        for (int[] rect : new int[][]{{x + r, y, cw - 2 * r, ch}, {x, y + r, cw, ch - 2 * r}}) {
          for (int v : rect) region.append(region.length() == 0 ? "" : ",").append(v);
        }
      }
      String value = region.toString();
      if (value.equals(glassBlurRegion)) return;
      glassBlurRegion = value;
      if (glassWindowId == null) glassWindowId = EmbeddedMpv.x11TopLevelWindowId(win);
      Long id = glassWindowId;
      if (id == null) return;
      GLASS_XPROP.execute(() -> {
        // An empty region would mean "blur the whole window": no cards shown removes the property instead.
        List<String> cmd = value.isEmpty()
            ? List.of("xprop", "-id", "0x" + Long.toHexString(id), "-remove", "_KDE_NET_WM_BLUR_BEHIND_REGION")
            : List.of("xprop", "-id", "0x" + Long.toHexString(id), "-f", "_KDE_NET_WM_BLUR_BEHIND_REGION", "32c",
                "-set", "_KDE_NET_WM_BLUR_BEHIND_REGION", value);
        try {
          Process p = new ProcessBuilder(cmd).redirectErrorStream(true)
              .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
          p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
        } catch (IOException e) {
          // no xprop: see-through without blur
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      });
    }
  }

  /** The age-rating card: a red bar, the rating in bold and its meaning underneath. */
  private final class RatingCard extends JComponent {
    private String rating = "";
    private String meaning;

    void set(String rating, String meaning) {
      this.rating = rating;
      this.meaning = meaning;
      FontMetrics a = getFontMetrics(Theme.font(Font.BOLD, 20f));
      FontMetrics b = getFontMetrics(Theme.font(Font.PLAIN, 13.5f));
      int w = Math.max(a.stringWidth(rating), meaning == null ? 0 : b.stringWidth(meaning));
      setPreferredSize(new Dimension(18 + 4 + 14 + w + 22, meaning == null ? 52 : 70));
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      int w = getWidth();
      int h = getHeight();
      boolean seeThrough = translucent && !chromeLayer.solid;
      g2.setColor(seeThrough ? Theme.alpha(Theme.BG, 226) : Theme.BG);
      g2.fill(new RoundRectangle2D.Float(0, 0, w, h, CARD_RADIUS, CARD_RADIUS));
      g2.setColor(Theme.DANGER);
      g2.fill(new RoundRectangle2D.Float(18, 12, 4, h - 24, 4, 4));
      g2.setFont(Theme.font(Font.BOLD, 20f));
      g2.setColor(Theme.TEXT);
      int x = 18 + 4 + 14;
      g2.drawString(rating, x, meaning == null ? h / 2 + 7 : 34);
      if (meaning != null) {
        g2.setFont(Theme.font(Font.PLAIN, 13.5f));
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(meaning, x, 55);
      }
      g2.dispose();
    }
  }

  /**
   * Full-stage Cosmic Cinema video opening animation: breathing dimmed backdrop + vignette,
   * drifting starlight particles, counter-rotating dual-orbit glowing comet aperture with play emblem
   * or live percentage, smoothly breathing title/logo, and a frosted glass status capsule with light sweep.
   */
  private static final class CosmicOpeningStage extends JComponent {
    private static final int STAR_COUNT = 26;
    private final double[] starX = new double[STAR_COUNT];
    private final double[] starY = new double[STAR_COUNT];
    private final double[] starR = new double[STAR_COUNT];
    private final double[] starSpd = new double[STAR_COUNT];
    private final double[] starPhase = new double[STAR_COUNT];

    private String title;
    private String subtitle;
    private String stage = "Opening stream\u2026";
    private String detail = "";
    private int percent = -1;
    private final String bgUrl;
    private final String logoUrl;
    private final Runnable onHidden;

    private double phase;
    private float opacity = 0f;
    private boolean fadingOut;
    private long lastNs;
    private final Timer animTimer;

    CosmicOpeningStage(String title, String subtitle, String bgUrl, String logoUrl, Runnable onHidden) {
      this.title = title == null ? "" : title;
      this.subtitle = subtitle == null ? "" : subtitle;
      this.bgUrl = bgUrl;
      this.logoUrl = logoUrl;
      this.onHidden = onHidden;
      setOpaque(false);
      setVisible(false);
      // Deterministic starlight distribution so repainting is flicker-free.
      java.util.Random rnd = new java.util.Random(this.title.hashCode() * 31L + 7919L);
      for (int i = 0; i < STAR_COUNT; i++) {
        starX[i] = rnd.nextDouble();
        starY[i] = rnd.nextDouble();
        starR[i] = 1.0 + rnd.nextDouble() * 1.9;
        starSpd[i] = 0.010 + rnd.nextDouble() * 0.022;
        starPhase[i] = rnd.nextDouble() * Math.PI * 2.0;
      }
      animTimer = new Timer(16, e -> tick());
    }

    void update(String title, String subtitle, String stage, String detail, int percent) {
      if (title != null) this.title = title;
      this.subtitle = subtitle == null ? "" : subtitle;
      this.stage = stage == null ? "" : stage;
      this.detail = detail == null ? "" : detail;
      this.percent = percent;
    }

    void showOpening() {
      fadingOut = false;
      opacity = Math.max(opacity, 0.08f);
      lastNs = System.nanoTime();
      setVisible(true);
      if (!animTimer.isRunning()) animTimer.start();
      repaint();
    }

    void dismissSmoothly(boolean canFade) {
      if (!isVisible()) return;
      if (!canFade) {
        stopImmediately();
        if (onHidden != null) onHidden.run();
        return;
      }
      fadingOut = true;
      if (!animTimer.isRunning()) {
        lastNs = System.nanoTime();
        animTimer.start();
      }
    }

    void stopImmediately() {
      fadingOut = false;
      opacity = 0f;
      animTimer.stop();
      setVisible(false);
      vignette = null;
    }

    /** The full-screen radial vignette at device size: computed once, not 60 times a second while mpv starts. */
    private BufferedImage vignette;

    private void paintVignette(Graphics2D g2, int w, int h) {
      java.awt.geom.AffineTransform at = g2.getTransform();
      int dw = (int) Math.ceil(w * at.getScaleX()), dh = (int) Math.ceil(h * at.getScaleY());
      if (vignette == null || vignette.getWidth() != dw || vignette.getHeight() != dh) {
        vignette = g2.getDeviceConfiguration().createCompatibleImage(dw, dh, java.awt.Transparency.TRANSLUCENT);
        Graphics2D v = vignette.createGraphics();
        Theme.enableAA(v);
        v.scale(at.getScaleX(), at.getScaleY());
        float maxR = (float) (Math.hypot(w, h) * 0.58);
        v.setPaint(new java.awt.RadialGradientPaint(
            w / 2f, h / 2f, Math.max(1f, maxR),
            new float[]{0f, 0.52f, 1f},
            new Color[]{new Color(8, 10, 18, 95), new Color(8, 10, 18, 215), new Color(5, 6, 11, 250)}));
        v.fillRect(0, 0, w, h);
        v.dispose();
      }
      Graphics2D d = (Graphics2D) g2.create();
      d.setTransform(java.awt.geom.AffineTransform.getTranslateInstance(
          Math.round(at.getTranslateX()), Math.round(at.getTranslateY())));
      d.drawImage(vignette, 0, 0, null);
      d.dispose();
    }

    private void tick() {
      long now = System.nanoTime();
      double dt = lastNs == 0 ? 0.016 : Math.min(0.08, Math.max(0.004, (now - lastNs) / 1_000_000_000.0));
      lastNs = now;
      phase += dt;
      if (fadingOut) {
        opacity = Math.max(0f, opacity - (float) (dt / 0.26));
        if (opacity <= 0.005f) {
          stopImmediately();
          if (onHidden != null) onHidden.run();
          return;
        }
      } else if (opacity < 1f) {
        opacity = Math.min(1f, opacity + (float) (dt / 0.22));
      }
      repaint();
    }

    @Override protected void paintComponent(Graphics g) {
      int w = getWidth();
      int h = getHeight();
      if (w <= 0 || h <= 0 || opacity <= 0.005f) return;

      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      if (opacity < 0.995f) {
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, opacity));
      }

      // 1) Deep cosmic background
      g2.setColor(new Color(8, 10, 18));
      g2.fillRect(0, 0, w, h);

      // 2) Subtle breathing cinema backdrop image (when available)
      double breath = 0.5 + 0.5 * Math.sin(phase * 1.9);
      java.awt.image.BufferedImage bg = bgUrl == null ? null : Artwork.get(bgUrl);
      if (bg != null) {
        Graphics2D bi = (Graphics2D) g2.create();
        bi.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) (0.26 * opacity)));
        bi.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        double zoom = 1.0 + 0.035 * breath;
        double s = Math.max(w / (double) bg.getWidth(), h / (double) bg.getHeight()) * zoom;
        int dw = (int) Math.ceil(bg.getWidth() * s);
        int dh = (int) Math.ceil(bg.getHeight() * s);
        bi.drawImage(bg, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
        bi.dispose();
      }

      // 3) Cinema radial vignette + subtle breathing nebula aura
      paintVignette(g2, w, h);

      Color accent = Theme.GOLD;
      Color accentBright = Theme.GOLD_BRIGHT;
      float auraR = (float) (Math.min(w, h) * (0.34 + 0.04 * breath));
      g2.setPaint(new java.awt.RadialGradientPaint(
          w / 2f, h * 0.42f, Math.max(1f, auraR),
          new float[]{0f, 0.55f, 1f},
          new Color[]{
              Theme.alpha(accent, (int) (36 + 22 * breath)),
              Theme.alpha(accent, (int) (12 + 8 * breath)),
              new Color(0, 0, 0, 0)
          }));
      // Transparent outside its radius: only that square needs painting.
      g2.fill(new java.awt.geom.Rectangle2D.Float(w / 2f - auraR, h * 0.42f - auraR, auraR * 2, auraR * 2));

      // 4) Drifting starlight dust particles
      for (int i = 0; i < STAR_COUNT; i++) {
        double sx = ((starX[i] + phase * starSpd[i] * 0.35) % 1.0) * w;
        double sy = ((starY[i] - phase * starSpd[i]) % 1.0 + 1.0) % 1.0 * h;
        double twinkle = 0.35 + 0.65 * (0.5 + 0.5 * Math.sin(phase * 2.2 + starPhase[i]));
        int a = (int) Math.round(twinkle * 115);
        g2.setColor(new Color(255, 252, 240, a));
        double r = starR[i];
        g2.fill(new java.awt.geom.Ellipse2D.Double(sx - r, sy - r, r * 2, r * 2));
      }

      // Gentle entrance / reveal zoom transform on the centerpiece
      double scale = fadingOut ? (1.0 + (1.0 - opacity) * 0.04) : (0.96 + 0.04 * opacity);
      double cx = w / 2.0;
      double cy = h / 2.0;
      g2.translate(cx, cy);
      g2.scale(scale, scale);
      g2.translate(-cx, -cy);

      // 5) Signature Dual-Orbit Cosmic Aperture Emblem
      double orbCy = h * 0.41;
      double outerR = Theme.s(58);
      double innerR = Theme.s(44);

      // Outer faint orbit with rotating dashed accents
      g2.setColor(new Color(255, 255, 255, 34));
      g2.setStroke(new BasicStroke(1.2f));
      g2.draw(new java.awt.geom.Ellipse2D.Double(cx - outerR, orbCy - outerR, outerR * 2, outerR * 2));

      Graphics2D gOuter = (Graphics2D) g2.create();
      gOuter.rotate(-phase * 0.65, cx, orbCy);
      gOuter.setColor(Theme.alpha(accentBright, 110));
      gOuter.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{10f, 18f}, 0f));
      gOuter.draw(new java.awt.geom.Ellipse2D.Double(cx - outerR, orbCy - outerR, outerR * 2, outerR * 2));
      gOuter.dispose();

      // Inner orbit track
      g2.setColor(new Color(255, 255, 255, 36));
      g2.setStroke(new BasicStroke(3.2f));
      g2.draw(new java.awt.geom.Ellipse2D.Double(cx - innerR, orbCy - innerR, innerR * 2, innerR * 2));

      // Live circular progress arc when percent > 0
      if (percent > 0) {
        int clamped = Math.min(100, percent);
        g2.setColor(accent);
        g2.setStroke(new BasicStroke(3.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new java.awt.geom.Arc2D.Double(cx - innerR, orbCy - innerR, innerR * 2, innerR * 2,
            90, -360.0 * (clamped / 100.0), java.awt.geom.Arc2D.OPEN));
      }

      // Luminous comet arc with glowing leading starhead dot
      double headDeg = (phase * 155.0) % 360.0;
      for (int seg = 0; seg < 14; seg++) {
        double t = seg / 14.0;
        int alpha = (int) Math.round((1.0 - t) * (1.0 - t) * 235);
        g2.setColor(Theme.alpha(seg < 3 ? Color.WHITE : accentBright, alpha));
        g2.setStroke(new BasicStroke((float) (4.0 - t * 2.2), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.draw(new java.awt.geom.Arc2D.Double(cx - innerR, orbCy - innerR, innerR * 2, innerR * 2,
            -(headDeg - seg * 7.5), 8.5, java.awt.geom.Arc2D.OPEN));
      }
      double headRad = Math.toRadians(headDeg);
      double hx = cx + innerR * Math.cos(headRad);
      double hy = orbCy + innerR * Math.sin(headRad);
      g2.setPaint(new java.awt.RadialGradientPaint(
          (float) hx, (float) hy, 12f,
          new float[]{0f, 0.45f, 1f},
          new Color[]{Color.WHITE, Theme.alpha(accentBright, 150), new Color(0, 0, 0, 0)}));
      g2.fill(new java.awt.geom.Ellipse2D.Double(hx - 12, hy - 12, 24, 24));

      // Centerpiece inside orbit: live percentage OR pulsing cinema play aperture
      if (percent > 0) {
        String pctStr = Math.min(100, percent) + "%";
        g2.setFont(Theme.font(Font.BOLD, 19f));
        FontMetrics pfm = g2.getFontMetrics();
        g2.setColor(Color.WHITE);
        g2.drawString(pctStr, (float) (cx - pfm.stringWidth(pctStr) / 2.0), (float) (orbCy + (pfm.getAscent() - pfm.getDescent()) / 2.0));
      } else {
        double pSize = Theme.s(24) * (0.94 + 0.09 * breath);
        Theme.drawIcon(g2, Theme.Icon.PLAY, cx - pSize * 0.42, orbCy - pSize * 0.5, pSize,
            new Color(255, 255, 255, (int) (195 + 60 * breath)));
      }

      // 6) Title Logo (when available) or smoothly breathing bold cinema title
      double yCursor = orbCy + outerR + Theme.s(26);
      java.awt.image.BufferedImage logoImg = logoUrl == null ? null : CosmiStream.trimmed(Artwork.get(logoUrl));
      if (logoImg != null) {
        double maxW = Math.min(w * 0.52, Theme.s(360));
        double maxH = Theme.s(82);
        double ls = Math.min(maxW / logoImg.getWidth(), maxH / logoImg.getHeight());
        int lw = (int) Math.round(logoImg.getWidth() * ls);
        int lh = (int) Math.round(logoImg.getHeight() * ls);
        Graphics2D lg = (Graphics2D) g2.create();
        lg.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) ((0.76 + 0.24 * breath) * opacity)));
        lg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        lg.drawImage(logoImg, (int) Math.round(cx - lw / 2.0), (int) Math.round(yCursor), lw, lh, null);
        lg.dispose();
        yCursor += lh + Theme.s(12);
      } else if (!title.isBlank()) {
        g2.setFont(Theme.tracked(Font.BOLD, 28f, -0.01f));
        FontMetrics tfm = g2.getFontMetrics();
        String shown = ellipsize(title, tfm, (int) Math.min(w - 80, Theme.s(680)));
        g2.setColor(new Color(255, 255, 255, (int) (190 + 65 * breath)));
        g2.drawString(shown, (float) (cx - tfm.stringWidth(shown) / 2.0), (float) (yCursor + tfm.getAscent()));
        yCursor += tfm.getHeight() + Theme.s(6);
      }
      if (!subtitle.isBlank()) {
        g2.setFont(Theme.font(Font.PLAIN, 14.5f));
        FontMetrics sfm = g2.getFontMetrics();
        String sub = ellipsize(subtitle, sfm, (int) Math.min(w - 80, Theme.s(640)));
        g2.setColor(new Color(255, 255, 255, 175));
        g2.drawString(sub, (float) (cx - sfm.stringWidth(sub) / 2.0), (float) (yCursor + sfm.getAscent()));
        yCursor += sfm.getHeight() + Theme.s(12);
      } else {
        yCursor += Theme.s(10);
      }

      // 7) Frosted glass status capsule + luminous light-sweep progress bar
      g2.setFont(Theme.font(Font.BOLD, 14.5f));
      FontMetrics stFm = g2.getFontMetrics();
      g2.setFont(Theme.font(Font.PLAIN, 12.5f));
      FontMetrics dtFm = g2.getFontMetrics();
      int textW = Math.max(stFm.stringWidth(stage) + 18, detail.isBlank() ? 0 : dtFm.stringWidth(detail));
      int pillW = Math.max(Theme.s(280), Math.min(w - 64, textW + Theme.s(56)));
      int pillH = detail.isBlank() ? Theme.s(62) : Theme.s(82);
      double px = cx - pillW / 2.0;
      double py = yCursor + Theme.s(6);

      g2.setColor(new Color(16, 19, 30, 190));
      g2.fill(new RoundRectangle2D.Double(px, py, pillW, pillH, 18, 18));
      g2.setColor(new Color(255, 255, 255, 42));
      g2.setStroke(new BasicStroke(1.1f));
      g2.draw(new RoundRectangle2D.Double(px + 0.5, py + 0.5, pillW - 1, pillH - 1, 18, 18));

      // Pulsing status dot + stage text
      g2.setFont(Theme.font(Font.BOLD, 14.5f));
      int stW = stFm.stringWidth(stage);
      double stX = cx - (stW + 14) / 2.0;
      double stY = py + Theme.s(26);
      g2.setColor(Theme.alpha(accentBright, (int) (145 + 110 * breath)));
      g2.fill(new java.awt.geom.Ellipse2D.Double(stX, stY - 9, 8, 8));
      g2.setColor(Color.WHITE);
      g2.drawString(stage, (float) (stX + 14), (float) stY);

      if (!detail.isBlank()) {
        g2.setFont(Theme.font(Font.PLAIN, 12.5f));
        String dtShown = ellipsize(detail, dtFm, pillW - 32);
        g2.setColor(new Color(255, 255, 255, 185));
        g2.drawString(dtShown, (float) (cx - dtFm.stringWidth(dtShown) / 2.0), (float) (stY + Theme.s(20)));
      }

      // Shimmer progress bar inside capsule
      double barW = pillW - Theme.s(44);
      double barH = 4.0;
      double bx = cx - barW / 2.0;
      double by = py + pillH - Theme.s(15);
      Shape track = new RoundRectangle2D.Double(bx, by, barW, barH, barH, barH);
      g2.setColor(new Color(255, 255, 255, 44));
      g2.fill(track);
      Graphics2D bg2 = (Graphics2D) g2.create();
      bg2.clip(track);
      if (percent > 0) {
        double fw = Math.max(barH, barW * (Math.min(100, percent) / 100.0));
        bg2.setColor(accent);
        bg2.fill(new RoundRectangle2D.Double(bx, by, fw, barH, barH, barH));
      }
      double bandW = barW * 0.36;
      double sx = bx - bandW + (barW + bandW * 2.0) * ((phase * 0.65) % 1.0);
      bg2.setPaint(new java.awt.LinearGradientPaint(
          (float) sx, (float) by, (float) (sx + bandW), (float) by,
          new float[]{0f, 0.5f, 1f},
          new Color[]{new Color(255, 255, 255, 0), new Color(255, 255, 255, 210), new Color(255, 255, 255, 0)}));
      bg2.fillRect((int) bx, (int) by, (int) Math.ceil(barW), (int) Math.ceil(barH));
      bg2.dispose();

      g2.dispose();
    }

    private static String ellipsize(String s, FontMetrics fm, int maxW) {
      if (s == null || fm.stringWidth(s) <= maxW) return s == null ? "" : s;
      String ell = "\u2026";
      int lo = 0, hi = s.length();
      while (lo < hi) {
        int mid = (lo + hi + 1) >>> 1;
        if (fm.stringWidth(s.substring(0, mid) + ell) <= maxW) lo = mid;
        else hi = mid - 1;
      }
      return s.substring(0, lo) + ell;
    }
  }

  /** Dual-orbit cosmic aperture spinner for the compact mid-playback buffering card. */
  private static final class Spinner extends JComponent {
    private final Timer timer = new Timer(16, e -> repaint());
    private double angle;

    Spinner() {
      setOpaque(false);
      setPreferredSize(Theme.dim(44, 44));
    }

    void setRunning(boolean on) {
      if (on && !timer.isRunning()) timer.start();
      else if (!on && timer.isRunning()) timer.stop();
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      angle = (angle + 4.5) % 360;
      double cx = getWidth() / 2.0;
      double cy = getHeight() / 2.0;
      double outerR = Math.min(getWidth(), getHeight()) / 2.0 - 3.5;
      double innerR = outerR * 0.72;

      g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g2.setColor(Theme.alpha(Theme.TEXT, 32));
      g2.draw(new java.awt.geom.Ellipse2D.Double(cx - outerR, cy - outerR, outerR * 2, outerR * 2));
      g2.setColor(Theme.alpha(Theme.GOLD_BRIGHT, 140));
      g2.draw(new java.awt.geom.Arc2D.Double(cx - outerR, cy - outerR, outerR * 2, outerR * 2, angle * 0.65, 95, java.awt.geom.Arc2D.OPEN));

      g2.setStroke(new BasicStroke(2.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g2.setColor(Theme.alpha(Theme.TEXT, 28));
      g2.draw(new java.awt.geom.Ellipse2D.Double(cx - innerR, cy - innerR, innerR * 2, innerR * 2));
      g2.setColor(Theme.GOLD);
      g2.draw(new java.awt.geom.Arc2D.Double(cx - innerR, cy - innerR, innerR * 2, innerR * 2, -angle, 125, java.awt.geom.Arc2D.OPEN));

      double headRad = Math.toRadians(angle);
      double hx = cx + innerR * Math.cos(headRad);
      double hy = cy + innerR * Math.sin(headRad);
      g2.setColor(Color.WHITE);
      g2.fill(new java.awt.geom.Ellipse2D.Double(hx - 2.3, hy - 2.3, 4.6, 4.6));
      g2.dispose();
    }
  }

  /** Compact interactive scrub bar for Picture-in-Picture mode (slim pill track + buffered + hover time). */
  private final class MiniSeekBar extends JComponent {
    boolean dragging;
    double dragValue;
    private int hoverX = -1;

    MiniSeekBar() {
      setOpaque(false);
      setPreferredSize(Theme.dim(240, 16));
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      MouseAdapter ma = new MouseAdapter() {
        @Override public void mousePressed(MouseEvent e) {
          if (!canSeek()) return;
          dragging = true;
          dragValue = valueAt(e.getX());
          refreshAll();
        }
        @Override public void mouseDragged(MouseEvent e) {
          activity();
          hoverX = e.getX();
          if (!dragging) return;
          dragValue = valueAt(e.getX());
          refreshAll();
        }
        @Override public void mouseReleased(MouseEvent e) {
          if (!dragging) return;
          dragging = false;
          dragValue = valueAt(e.getX());
          pos = dragValue;
          seekTo(dragValue);
          refreshAll();
          requestFocusInWindowOfPlayer();
        }
        @Override public void mouseMoved(MouseEvent e) { hoverX = e.getX(); activity(); repaint(); }
        @Override public void mouseExited(MouseEvent e) { hoverX = -1; repaint(); }
      };
      addMouseListener(ma);
      addMouseMotionListener(ma);
    }

    private boolean canSeek() { return duration > 0 && (seekable || !fileLoaded); }

    private double valueAt(int x) {
      int pad = 4;
      double r = Math.max(0, Math.min(1, (x - pad) / (double) Math.max(1, getWidth() - 2 * pad)));
      return r * (duration > 0 ? duration : 0);
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int pad = 4;
      int w = Math.max(1, getWidth() - 2 * pad);
      boolean hot = hoverX >= 0 || dragging;
      int th = hot ? 6 : 3;
      int cy = getHeight() / 2;
      int y = cy - th / 2;
      g2.setColor(Theme.alpha(Theme.TEXT, 38));
      g2.fill(new RoundRectangle2D.Float(pad, y, w, th, th, th));
      if (duration > 0) {
        double cur = dragging ? dragValue : (Double.isNaN(pos) ? 0 : pos);
        if (cacheAhead > 0 && !Double.isNaN(pos)) {
          int bx = pad + (int) (w * Math.min(1, pos / duration));
          int bw = Math.max(0, (int) (w * Math.min(1, (pos + cacheAhead) / duration)) - (bx - pad));
          g2.setColor(Theme.alpha(Theme.TEXT, 64));
          g2.fill(new RoundRectangle2D.Float(bx, y, Math.min(bw, pad + w - bx), th, th, th));
        }
        int fw = (int) Math.round(w * Math.max(0, Math.min(1, cur / duration)));
        if (fw > 0) {
          g2.setColor(Theme.GOLD);
          g2.fill(new RoundRectangle2D.Float(pad, y, fw, th, th, th));
        }
        if (hot) {
          int kx = pad + fw;
          int kr = 5;
          g2.setColor(Color.WHITE);
          g2.fillOval(kx - kr, cy - kr, kr * 2, kr * 2);
        }
      }
      g2.dispose();
    }
  }

  private enum Glyph { VOLUME, MUTED, SUBTITLES, CAMERA, BACK10, FWD10, PIP, PIP_EXIT, PIP_CORNER, CLOSE, CAST }

  /** Circle button with glyphs Theme.Icon doesn't have (speaker, CC, camera, PiP). */
  private static final class GlyphButton extends JButton {
    private Glyph glyph;
    private boolean hovered;
    private boolean active;

    void setActive(boolean on) {
      if (active != on) {
        active = on;
        repaint();
      }
    }

    GlyphButton(Glyph glyph, String tip, int size0) {
      int size = Theme.s(size0);
      this.glyph = glyph;
      setToolTipText(Theme.plain(tip));
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setPreferredSize(new Dimension(size, size));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void setGlyph(Glyph g) {
      if (g != glyph) {
        glyph = g;
        repaint();
      }
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int d = Math.min(getWidth(), getHeight());
      int ox = (getWidth() - d) / 2;
      int oy = (getHeight() - d) / 2;
      g2.setColor(active ? Theme.alpha(Theme.GOLD, 195) : Theme.alpha(Theme.TEXT, hovered ? 52 : 28));
      g2.fillOval(ox, oy, d, d);
      double s = d * 0.46;
      double x = ox + (d - s) / 2.0;
      double y = oy + (d - s) / 2.0;
      g2.setColor(active ? new Color(18, 20, 26) : Theme.TEXT);
      g2.setStroke(new BasicStroke((float) (s * 0.1), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      switch (glyph) {
        case VOLUME, MUTED -> {
          Path2D sp = new Path2D.Double();
          sp.moveTo(x, y + s * 0.36);
          sp.lineTo(x + s * 0.22, y + s * 0.36);
          sp.lineTo(x + s * 0.5, y + s * 0.1);
          sp.lineTo(x + s * 0.5, y + s * 0.9);
          sp.lineTo(x + s * 0.22, y + s * 0.64);
          sp.lineTo(x, y + s * 0.64);
          sp.closePath();
          g2.fill(sp);
          if (glyph == Glyph.VOLUME) {
            g2.draw(new java.awt.geom.Arc2D.Double(x + s * 0.42, y + s * 0.3, s * 0.32, s * 0.4, -55, 110, java.awt.geom.Arc2D.OPEN));
            g2.draw(new java.awt.geom.Arc2D.Double(x + s * 0.42, y + s * 0.12, s * 0.56, s * 0.76, -55, 110, java.awt.geom.Arc2D.OPEN));
          } else {
            g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.66, y + s * 0.34, x + s * 0.98, y + s * 0.66));
            g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.98, y + s * 0.34, x + s * 0.66, y + s * 0.66));
          }
        }
        case SUBTITLES -> {
          g2.draw(new RoundRectangle2D.Double(x, y + s * 0.14, s, s * 0.72, s * 0.2, s * 0.2));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.2, y + s * 0.5, x + s * 0.5, y + s * 0.5));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.62, y + s * 0.5, x + s * 0.8, y + s * 0.5));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.2, y + s * 0.68, x + s * 0.36, y + s * 0.68));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.48, y + s * 0.68, x + s * 0.8, y + s * 0.68));
        }
        case BACK10, FWD10 -> {
          // Circular arrow (open at the top) with "10" inside: counter-clockwise for back, clockwise for forward.
          boolean back = glyph == Glyph.BACK10;
          double cx = ox + d / 2.0;
          double cy = oy + d / 2.0;
          double r = d * 0.3;
          g2.setStroke(new BasicStroke((float) (d * 0.045), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          double startDeg = back ? 115 : 65;   // gap at the top; the arrowhead sits at the start of the arc
          double extent = back ? 290 : -290;
          g2.draw(new java.awt.geom.Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, startDeg, extent, java.awt.geom.Arc2D.OPEN));
          double a = Math.toRadians(startDeg);
          double ax = cx + r * Math.cos(a);
          double ay = cy - r * Math.sin(a);
          double head = d * 0.11;
          double dir = back ? 1 : -1; // arrowhead points away from the arc, along the tangent
          Path2D ah = new Path2D.Double();
          ah.moveTo(ax + dir * head, ay - head * 0.35);
          ah.lineTo(ax, ay);
          ah.lineTo(ax + dir * head * 0.2, ay + head);
          g2.draw(ah);
          g2.setFont(Theme.font(Font.BOLD, (float) (d * 0.24)));
          FontMetrics fm = g2.getFontMetrics();
          String t = "10";
          g2.drawString(t, (float) (cx - fm.stringWidth(t) / 2.0), (float) (cy + fm.getAscent() * 0.36));
        }
        case CAMERA -> {
          g2.draw(new RoundRectangle2D.Double(x, y + s * 0.24, s, s * 0.66, s * 0.18, s * 0.18));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.32, y + s * 0.24, x + s * 0.4, y + s * 0.1));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.4, y + s * 0.1, x + s * 0.6, y + s * 0.1));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.6, y + s * 0.1, x + s * 0.68, y + s * 0.24));
          g2.draw(new java.awt.geom.Ellipse2D.Double(x + s * 0.32, y + s * 0.38, s * 0.36, s * 0.36));
        }
        case PIP -> {
          g2.draw(new RoundRectangle2D.Double(x, y + s * 0.14, s, s * 0.72, s * 0.18, s * 0.18));
          g2.fill(new RoundRectangle2D.Double(x + s * 0.48, y + s * 0.48, s * 0.42, s * 0.30, s * 0.10, s * 0.10));
        }
        case PIP_EXIT -> {
          // Outer screen with an outward top-left expand arrow returning from the mini-player.
          g2.draw(new RoundRectangle2D.Double(x, y + s * 0.14, s, s * 0.72, s * 0.18, s * 0.18));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.68, y + s * 0.66, x + s * 0.30, y + s * 0.34));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.30, y + s * 0.34, x + s * 0.56, y + s * 0.34));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.30, y + s * 0.34, x + s * 0.30, y + s * 0.58));
        }
        case PIP_CORNER -> {
          // Four corner brackets representing magnetic corner snapping.
          double len = s * 0.26;
          // Top-left
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.08, y + s * 0.14 + len, x + s * 0.08, y + s * 0.14));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.08, y + s * 0.14, x + s * 0.08 + len, y + s * 0.14));
          // Top-right
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.92 - len, y + s * 0.14, x + s * 0.92, y + s * 0.14));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.92, y + s * 0.14, x + s * 0.92, y + s * 0.14 + len));
          // Bottom-left
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.08, y + s * 0.86 - len, x + s * 0.08, y + s * 0.86));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.08, y + s * 0.86, x + s * 0.08 + len, y + s * 0.86));
          // Bottom-right (highlighted solid dot to indicate active corner snap)
          g2.fill(new java.awt.geom.RoundRectangle2D.Double(x + s * 0.56, y + s * 0.56, s * 0.34, s * 0.28, s * 0.08, s * 0.08));
        }
        case CLOSE -> {
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.16, y + s * 0.16, x + s * 0.84, y + s * 0.84));
          g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.84, y + s * 0.16, x + s * 0.16, y + s * 0.84));
        }
        case CAST -> {
          // Screen outline open at the bottom-left, with the cast "signal" arcs in that corner.
          Path2D scr = new Path2D.Double();
          scr.moveTo(x, y + s * 0.4);
          scr.lineTo(x, y + s * 0.18);
          scr.quadTo(x, y + s * 0.1, x + s * 0.08, y + s * 0.1);
          scr.lineTo(x + s * 0.92, y + s * 0.1);
          scr.quadTo(x + s, y + s * 0.1, x + s, y + s * 0.18);
          scr.lineTo(x + s, y + s * 0.82);
          scr.quadTo(x + s, y + s * 0.9, x + s * 0.92, y + s * 0.9);
          scr.lineTo(x + s * 0.6, y + s * 0.9);
          g2.draw(scr);
          double bx = x, by = y + s * 0.9;
          g2.draw(new java.awt.geom.Arc2D.Double(bx - s * 0.46, by - s * 0.46, s * 0.92, s * 0.92, 0, 90, java.awt.geom.Arc2D.OPEN));
          g2.draw(new java.awt.geom.Arc2D.Double(bx - s * 0.26, by - s * 0.26, s * 0.52, s * 0.52, 0, 90, java.awt.geom.Arc2D.OPEN));
          g2.fill(new java.awt.geom.Ellipse2D.Double(bx - s * 0.06, by - s * 0.12, s * 0.12, s * 0.12));
        }
      }
      g2.dispose();
    }
  }
}
