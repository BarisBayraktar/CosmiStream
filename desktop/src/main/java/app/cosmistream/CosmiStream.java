package app.cosmistream;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * CosmiStream Desktop: a privacy-first, cosmic-themed media center.
 */
public final class CosmiStream {
  static final Path CONFIG_DIR = resolveConfigDir();
  private static final Path THEMES_DIR = CONFIG_DIR.resolve("themes");
  private static final Path PROFILES_FILE = CONFIG_DIR.resolve("profiles.txt");
  private static final Path PLAYBACK_PREFS_FILE = CONFIG_DIR.resolve("playback.properties");
  private static final Path LIBRARY_FILE = CONFIG_DIR.resolve("library.txt");
  private static final Path WEB_SOURCES_FILE = CONFIG_DIR.resolve("web_sources.txt");
  private static final Path WATCHED_FILE = CONFIG_DIR.resolve("watched.txt");

  private static final Color[] AVATAR_PALETTE = {
      new Color(62, 96, 178),
      new Color(172, 114, 46),
      new Color(48, 138, 108),
      new Color(142, 66, 134),
      new Color(184, 62, 74)
  };

  final JFrame frame = new JFrame("CosmiStream");
  private final CardLayout pageCards = new CardLayout();
  private final JPanel pageHost = new JPanel(pageCards);
  private final Map<String, Theme.RailButton> railButtons = new LinkedHashMap<>();
  private final Map<String, Theme.ChipButton> topNavButtons = new LinkedHashMap<>();
  private final Map<String, Component> pageMap = new LinkedHashMap<>();

  private final Image appIcon = loadImage("/app/cosmistream/icon.png");
  private final Image appIconLight = loadImage("/app/cosmistream/icon-light.png");
  private final Image appLogo = loadImage("/app/cosmistream/logo.png");
  private final Image appLogoLight = loadImage("/app/cosmistream/logo-light.png");
  private static final Path CUSTOM_ICON_FILE = CONFIG_DIR.resolve("custom_icon.png");
  private volatile BufferedImage customAppIconCache;
  private volatile boolean customAppIconLoaded;

  private static final String[][] APP_ICON_STYLES = {
      {"default", "Auto"},
      {"dark", "Cosmic Dark"},
      {"light", "Cosmic Light"},
      {"gold", "Solar Gold"},
      {"crimson", "Red Giant"},
      {"emerald", "Aurora Mint"},
      {"oled", "Midnight OLED"},
      {"sakura", "Nebula Rose"}
  };

  private BufferedImage loadCustomAppIcon() {
    if (customAppIconLoaded) return customAppIconCache;
    customAppIconLoaded = true;
    try {
      if (Files.isRegularFile(CUSTOM_ICON_FILE)) {
        customAppIconCache = ImageIO.read(CUSTOM_ICON_FILE.toFile());
      }
    } catch (IOException ignored) {
    }
    return customAppIconCache;
  }

  /** Renders a crisp built-in alternate orbital CosmiStream icon for the given style id. */
  private BufferedImage renderIconStyle(String style, int size) {
    String id = style == null ? "default" : style;
    if ("custom".equals(id)) {
      BufferedImage c = loadCustomAppIcon();
      if (c != null) return c;
      id = "default";
    }
    if ("default".equals(id)) {
      Image src = Theme.isLight() && appIconLight != null ? appIconLight : appIcon;
      if (src != null) return toBuffered(src, size);
    } else if ("dark".equals(id) && appIcon != null) {
      return toBuffered(appIcon, size);
    } else if ("light".equals(id) && appIconLight != null) {
      return toBuffered(appIconLight, size);
    }
    Color bgTop, bgBot, ring, core;
    switch (id) {
      case "gold" -> { bgTop = new Color(40, 28, 12); bgBot = new Color(18, 12, 6); ring = new Color(250, 204, 21); core = new Color(255, 244, 204); }
      case "crimson" -> { bgTop = new Color(56, 12, 22); bgBot = new Color(20, 6, 12); ring = new Color(244, 63, 94); core = new Color(255, 224, 230); }
      case "emerald" -> { bgTop = new Color(10, 42, 34); bgBot = new Color(6, 18, 16); ring = new Color(52, 211, 153); core = new Color(220, 252, 238); }
      case "oled" -> { bgTop = new Color(14, 14, 16); bgBot = new Color(0, 0, 0); ring = new Color(240, 240, 245); core = Color.WHITE; }
      case "sakura" -> { bgTop = new Color(46, 18, 44); bgBot = new Color(18, 10, 26); ring = new Color(244, 114, 182); core = new Color(253, 232, 244); }
      default -> { bgTop = new Color(22, 28, 52); bgBot = new Color(10, 12, 24); ring = Theme.GOLD; core = Color.WHITE; }
    }
    BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = img.createGraphics();
    Theme.enableAA(g);
    float arc = size * 0.28f;
    Shape tile = new RoundRectangle2D.Float(1, 1, size - 2, size - 2, arc, arc);
    g.setPaint(new GradientPaint(0, 0, bgTop, size, size, bgBot));
    g.fill(tile);
    g.setPaint(new RadialGradientPaint(size * 0.5f, size * 0.45f, size * 0.45f,
        new float[]{0f, 1f}, new Color[]{Theme.alpha(ring, 85), new Color(0, 0, 0, 0)}));
    g.fill(tile);
    g.setColor(Theme.alpha(ring, 90));
    g.setStroke(new BasicStroke(Math.max(1.2f, size * 0.025f)));
    g.draw(tile);

    double cx = size / 2.0, cy = size / 2.0;
    double r1 = size * 0.33, r2 = size * 0.22;
    g.setColor(Theme.alpha(ring, 120));
    g.setStroke(new BasicStroke(Math.max(1.4f, size * 0.032f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new java.awt.geom.Arc2D.Double(cx - r1, cy - r1, r1 * 2, r1 * 2, 30, 265, java.awt.geom.Arc2D.OPEN));
    g.setColor(ring);
    g.setStroke(new BasicStroke(Math.max(1.8f, size * 0.045f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new java.awt.geom.Arc2D.Double(cx - r2, cy - r2, r2 * 2, r2 * 2, -45, 220, java.awt.geom.Arc2D.OPEN));

    // Orbit star dot
    double a = Math.toRadians(30);
    double sx = cx + r1 * Math.cos(a), sy = cy - r1 * Math.sin(a);
    double sr = Math.max(2.0, size * 0.055);
    g.setColor(core);
    g.fill(new Ellipse2D.Double(sx - sr, sy - sr, sr * 2, sr * 2));

    // Centered play triangle
    double ps = size * 0.24;
    java.awt.geom.Path2D play = new java.awt.geom.Path2D.Double();
    play.moveTo(cx - ps * 0.34, cy - ps * 0.48);
    play.lineTo(cx + ps * 0.56, cy);
    play.lineTo(cx - ps * 0.34, cy + ps * 0.48);
    play.closePath();
    g.setColor(core);
    g.fill(play);
    g.dispose();
    return img;
  }

  private static BufferedImage toBuffered(Image img, int size) {
    BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = out.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.drawImage(img, 0, 0, size, size, null);
    g.dispose();
    return out;
  }

  private Image activeAppIcon() {
    String style = prefs.getProperty("ui.appIcon", "default");
    if ("default".equals(style)) return Theme.isLight() && appIconLight != null ? appIconLight : appIcon;
    return renderIconStyle(style, 128);
  }

  private Image activeAppLogo() {
    String style = prefs.getProperty("ui.appIcon", "default");
    if ("default".equals(style)) return Theme.isLight() && appLogoLight != null ? appLogoLight : appLogo;
    return renderIconStyle(style, 128);
  }

  private void applyAppIconStyle(String style) {
    prefs.setProperty("ui.appIcon", style);
    savePrefs();
    exportedIconKey = null; // a new custom image keeps the id "custom": always re-export on a pick
    refreshWindowIcon();
  }

  /**
   * Pushes the active icon style to the window (several sizes, so title bars, Alt-Tab and
   * task switchers each pick a crisp one) and, where supported, to the Windows taskbar / macOS dock.
   * Called on startup, on every shell rebuild (theme switches flip the "Auto" light/dark icon) and on style change.
   */
  private void refreshWindowIcon() {
    if (frame == null) return;
    String style = prefs.getProperty("ui.appIcon", "default");
    List<Image> sizes = new ArrayList<>();
    for (int s : new int[]{16, 24, 32, 48, 64, 128, 256}) {
      BufferedImage img = renderIconStyle(style, s);
      if (img != null) sizes.add(img.getWidth() == s ? img : toBuffered(img, s));
    }
    if (sizes.isEmpty()) return;
    frame.setIconImages(sizes);
    exportLauncherIcon(style);
    try {
      if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
        Taskbar.getTaskbar().setIconImage(sizes.get(sizes.size() - 1));
      }
    } catch (RuntimeException ignored) {
      // Some window managers report support and then refuse; the frame icon is enough there.
    }
  }

  private String exportedIconKey;

  /**
   * Puts the chosen icon style into ~/.local/share/icons/hicolor/<size>/apps/app.cosmistream.CosmiStream.png, which
   * desktop launchers (Plasma, Plasma Bigscreen, GNOME…) look up before the installed icon, so the app menu and
   * Bigscreen's launcher show the same icon as the window. Only once a style has been picked (the installed icon
   * stays otherwise), and not from inside the Flatpak (no access to the host's icon folders).
   */
  private void exportLauncherIcon(String style) {
    if (!Platform.isUnixDesktop() || AutoUpdateClient.detectMode() == AutoUpdateClient.PackageMode.FLATPAK) return;
    if ("default".equals(style) && prefs.getProperty("ui.appIcon.exported") == null) return;
    String key = style + "|" + Theme.isLight();
    if (key.equals(exportedIconKey)) return;
    exportedIconKey = key;
    Thread t = new Thread(() -> {
      Path base = Paths.get(System.getProperty("user.home"), ".local", "share", "icons", "hicolor");
      try {
        for (int size : new int[]{48, 64, 128, 256, 512}) {
          BufferedImage img = renderIconStyle(style, size);
          if (img == null) continue;
          if (img.getWidth() != size) img = toBuffered(img, size);
          Path dir = base.resolve(size + "x" + size).resolve("apps");
          Files.createDirectories(dir);
          Path tmp = Files.createTempFile(dir, ".cosmistream-icon", ".png");
          ImageIO.write(img, "png", tmp.toFile());
          Files.move(tmp, dir.resolve("app.cosmistream.CosmiStream.png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
              java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        }
        Files.setLastModifiedTime(base, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
        // Plasma Bigscreen card artwork (packaging/upstream/plasma-bigscreen: looked up by desktop file id).
        String card = switch (style) {
          case "default" -> Theme.isLight() ? "light" : "dark";
          case "custom" -> "dark";
          default -> style;
        };
        try (InputStream in = CosmiStream.class.getResourceAsStream("/app/cosmistream/bigscreen/" + card + ".png")) {
          if (in != null) {
            Path artDir = Paths.get(System.getProperty("user.home"), ".local", "share", "plasma-bigscreen", "artwork");
            Files.createDirectories(artDir);
            Path tmp = Files.createTempFile(artDir, ".cosmistream-card", ".png");
            Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, artDir.resolve("app.cosmistream.CosmiStream.png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
          }
        }
        // Refresh the icon caches launchers read (whichever tools this desktop has).
        for (List<String> cmd : List.of(List.of("gtk-update-icon-cache", "-f", "-t", base.toString()),
            List.of("kbuildsycoca6"), List.of("kbuildsycoca5"))) {
          if (Platform.which(cmd.get(0)) == null) continue;
          try {
            new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
          } catch (IOException ignored) {
          }
        }
        if (prefs.getProperty("ui.appIcon.exported") == null) {
          prefs.setProperty("ui.appIcon.exported", "true");
          SwingUtilities.invokeLater(this::savePrefs);
        }
      } catch (IOException ignored) {
        // read-only home or no icon folder: the window icon still changed
      }
    }, "cosmistream-launcher-icon");
    t.setDaemon(true);
    t.start();
  }

  /** Deletes the uploaded custom icon and falls back to the automatic light/dark icon. */
  private void removeCustomAppIcon() {
    try {
      Files.deleteIfExists(CUSTOM_ICON_FILE);
    } catch (IOException ex) {
      showError("Could not remove the custom app icon:\n" + ex.getMessage());
      return;
    }
    customAppIconCache = null;
    customAppIconLoaded = true;
    if ("custom".equals(prefs.getProperty("ui.appIcon", "default"))) applyAppIconStyle("default");
  }
  final Properties prefs = loadPrefs();
  private final Set<String> libraryIds = loadLibrary();
  /** Hover quick look for poster cards (created with the main window). */
  private QuickLook quickLook;
  /** Watched titles ("tt1") and episodes ("tt1:2:3"); persisted, merged with Trakt history. */
  private final Set<String> watchedIds = loadWatched();
  final Trakt trakt = new Trakt(CONFIG_DIR);
  final TraktUi traktUi = new TraktUi(this, trakt);
  private boolean traktSyncing;
  final Trackers trackers = new Trackers(CONFIG_DIR);
  {
    // Simkl removal must not wipe history of titles (or episodes) the user has watched.
    trackers.hasWatchHistory = id -> {
      if (id == null) return false;
      try {
        return watchedIds.stream().anyMatch(w -> w.equals(id) || w.startsWith(id + ":"));
      } catch (java.util.ConcurrentModificationException ex) {
        return true; // unsure: err on the side of keeping the history
      }
    };
  }
  final TrackersUi trackersUi = new TrackersUi(this, trackers);
  /** AniList / MyAnimeList list progress (AnimeTracking.java). */
  final AnimeTracking anime = new AnimeTracking(CONFIG_DIR);
  private boolean trackersSyncing;
  private final List<MediaCatalog.AddonItem> addons = new ArrayList<>(MediaCatalog.DEFAULT_ADDONS);
  /** Real Stremio add-ons installed from manifest URLs (persisted in addons.txt + cached manifests). */
  private final List<StremioAddons.Addon> stremioAddons = new ArrayList<>(StremioAddons.loadInstalled(CONFIG_DIR));
  /** Catalog rows fetched from installed Stremio add-ons for the Home screen. */
  record AddonCatalogRow(String title, String addonName, String type, List<MediaCatalog.MediaCard> items) {}
  private volatile List<AddonCatalogRow> addonHomeRows = List.of();
  private int addonCatalogGen = 0;
  /** Bumped every time a Details page builds its stream list; late add-on results for an older page are dropped. */
  private int streamsGen = 0;
  /** Bumped on navigation and new playback requests so slow Kodi/CloudStream resolves don't open stale media. */
  private int playGen = 0;
  private final List<MediaCatalog.WebSourceItem> webSources = loadWebSources();

  private String profile = "Default";
  private boolean manageProfilesMode = false;
  private String activePage = "Home";
  private String searchQuery = "";
  private String discoverFilter = "All";      // genre filter
  /** Per-genre Cinemeta catalogs (movies + series) loaded for the Discover genre filter. */
  private final Map<String, List<MediaCatalog.MediaCard>> genreCatalogs = new java.util.concurrent.ConcurrentHashMap<>();
  private final Set<String> genreLoading = java.util.concurrent.ConcurrentHashMap.newKeySet();
  private String discoverType = "All";        // All | Movies | Series
  private String discoverSort = "Recent";
  private boolean discoverHideWatched = false;
  private String libraryTypeFilter = "All";
  private String librarySort = "Recent";
  private String libraryStatus = "All";       // All | Watched | Not watched | New releases
  private String addonTab = "Installed";
  private String addonSearch = "";
  private String addonTypeFilter = "All";
  private String activeSettingsSection = "Interface";
  private String settingsSearch = "";
  // Marketplace (Settings -> Marketplace)
  private List<AddonMarketplace.Entry> marketEntries;   // null until loaded
  private String marketError;
  private boolean marketLoading;
  private boolean marketReposChanged;
  private boolean marketGrid = true;
  private String marketQuery = "";
  private String marketType = "All";
  private int marketLimit = 40;
  private int heroIndex = 0;
  /** Null when the Cinemeta catalog is loaded; otherwise a loading / offline message for Home. */
  private String catalogStatus = "Loading catalog from Cinemeta...";
  private boolean catalogLoading = false;
  /** Cinemeta search results for {@link #searchResultsFor}. */
  private List<MediaCatalog.MediaCard> searchResults = List.of();
  private String searchResultsFor = "";
  private javax.swing.Timer searchDebounce;
  /** IMDb id of the title whose Details page is showing (null elsewhere). */
  private String detailsItemId;
  /** The card and season the Details page was last built for (to rebuild it when watched marks change). */
  private MediaCatalog.MediaCard detailsItem;
  private int detailsSeason = 1;
  private final Set<String> metaInFlight = new java.util.HashSet<>();
  private final Set<String> metaFailed = new java.util.HashSet<>();
  private final Set<String> libraryLookups = new java.util.HashSet<>();
  private YearMonth calendarMonth = YearMonth.now();
  private AutoUpdateClient.UpdateInfo latestUpdate = null;
  private JPanel updateBannerSlot;
  private JLabel updateStatusLabel;
  private PlayerOverlay activePlayer;
  /** Where Back from the player returns to (kept when one playback replaces another, e.g. the next episode). */
  private Container playerReturn;
  /** True while a Jellyfin page (library, details, album) is showing instead of a rail page. */
  private boolean customPage;
  final JellyfinUi jellyfin = new JellyfinUi(this, CONFIG_DIR);
  /** In-app Kodi repository & Python plugin browser (plays directly in CosmiStream's mpv player). */
  final KodiBrowserUi kodiBrowser = new KodiBrowserUi(this, CONFIG_DIR);
  /** Live TV: channel lists, favourites and Pluto TV. */
  final LiveTv liveTv = new LiveTv(this, CONFIG_DIR);
  /** YouTube page, player context, downloads and the Details-page official-upload source (yt-dlp). */
  final YouTubeUi youtube = new YouTubeUi(this, CONFIG_DIR);
  final FreeSitesUi documentaries = new FreeSitesUi(this, FreeSitesUi.Kind.DOCUMENTARIES);
  final FreeSitesUi cartoons = new FreeSitesUi(this, FreeSitesUi.Kind.CARTOONS);
  final TheaterUi theater = new TheaterUi(this);
  final RadioUi radio = new RadioUi(this);
  /** Per-profile history of opened local files (Home "Local files" row, resume positions). */
  final LocalMedia localMedia = new LocalMedia(CONFIG_DIR);
  /** Default download folder; refined in the background from xdg-user-dir (XDG_VIDEOS_DIR). */
  private volatile Path defaultDownloadFolder = Paths.get(System.getProperty("user.home"), "Videos", "CosmiStream");
  final Downloads downloads = new Downloads(CONFIG_DIR, this::downloadFolder,
      () -> Boolean.parseBoolean(prefs.getProperty("download.seed", "false")), this::downloadHeaders);
  final DownloadsUi downloadsUi = new DownloadsUi(this, downloads, localMedia);
  /** Command-line arguments (files / folders / links to open once a profile is chosen). */
  private static List<String> launchArgs = List.of();
  /** Local files from the command line, ready to play once the main shell is showing. */
  private List<Path> pendingOpen;
  /** A magnet / http / stremio link from the command line, opened once the main shell is showing. */
  private String pendingLink;
  private int lastCompletedDownloads = -1;

  public static void main(String[] arguments) {
    String[] args = onlyTheLink(arguments);
    DebugLog.install();
    if (args.length > 0 && args[0].equals("--plugin-sandbox-test")) {
      System.exit(CloudStreamRuntime.sandboxTest());
      return;
    }
    if (args.length > 0 && args[0].equals("--unregister-links")) { // also run by the Windows uninstaller
      System.exit(unregisterWindowsSchemes());
      return;
    }
    if (args.length > 0 && args[0].equals("--register-links")) { // what a normal start does, without the window (CI)
      Thread registration = registerWindowsSchemes();
      if (registration != null) try { registration.join(); } catch (InterruptedException e) { return; }
      System.exit(registration == null ? 1 : 0);
      return;
    }
    if (args.length > 0 && args[0].equals("--cloudstream-test")) {
      System.exit(CloudStreamStreamer.cliTest(java.util.Arrays.copyOfRange(args, 1, args.length)));
      return;
    }
    if (args.length > 0 && forwardArgsToRunningInstance(args)) {
      return;
    }
    // One instance per data folder: two would overwrite each other's settings, Library and queues.
    if (!claimInstance()) {
      // The first one may still be starting (no socket yet) or be closing.
      long until = System.currentTimeMillis() + 15_000;
      do {
        if (forwardArgsToRunningInstance(args)) return;
        try { Thread.sleep(250); } catch (InterruptedException e) { return; }
        if (claimInstance()) break;
      } while (System.currentTimeMillis() < until);
      if (System.currentTimeMillis() >= until) {
        System.err.println("CosmiStream is already running and didn't answer.");
        return;
      }
    }
    launchArgs = List.of(args);
    // The config dir holds add-on URLs with API keys, tokens and backups: owner-only (0700).
    try {
      SecureFiles.ownerOnlyDir(CONFIG_DIR);
      SecureFiles.restrict(CONFIG_DIR.resolve("addons.txt"));
      SecureFiles.restrict(WEB_SOURCES_FILE);
      SecureFiles.restrict(PLAYBACK_PREFS_FILE);
      if (Files.isDirectory(BackupManager.backupsDir(CONFIG_DIR))) SecureFiles.restrictDir(BackupManager.backupsDir(CONFIG_DIR));
    } catch (IOException ignored) {}
    SecretStore.State secrets = SecretStore.open(CONFIG_DIR, Keychain.system(CONFIG_DIR)); // before anything reads a sign-in
    Properties startPrefs = loadPrefs();
    Theme.ZOOM = effectiveZoom(startPrefs); // before any UI is built
    Theme.TEXT_SCALE = textScaleFor(startPrefs.getProperty("ui.textExtra", "Auto"));
    System.setProperty("awt.useSystemAAFontSettings", "on");
    System.setProperty("swing.aatext", "true");
    // X11 / XWayland: AWT clears a window's background before each repaint. For the translucent (ARGB) player
    // controls that is a fully transparent frame, which KWin shows between the clear and Swing's paint: the bar
    // flickered empty several times a second. Swing paints every pixel itself, so the clear isn't needed.
    if (Platform.isUnixDesktop()) System.setProperty("sun.awt.noerasebackground", "true");
    GlobalMenu.prepareMac(); // macOS: menus in the screen menu bar (before any Swing class loads)
    configureDesktopAppId();
    I18n.init(startPrefs); // so the first windows come up translated
    WindowsTitleBar.install(); // dark Windows title bars / borders in dark themes
    SwingUtilities.invokeLater(() -> {
      Theme.applyGlobalDefaults();
      UiTranslator.install();
      TextMenu.install(); // right-click Cut / Copy / Paste on every text field
      if (secrets == SecretStore.State.LOCKED) askAboutLockedSignIns();
      CosmiStream app = new CosmiStream();
      instance = app;
      app.start();
    });
    installOpenUriHandler();
  }

  /** The keychain didn't give the key of the saved sign-ins: try again, go on without them, or sign in anew. */
  private static void askAboutLockedSignIns() {
    String[] buttons = {"Sign In Again", "Continue", "Try Again"};
    while (SecretStore.state() == SecretStore.State.LOCKED) {
      int pick = Dialogs.ask(null, Dialogs.Kind.WARNING, "Sign-ins are locked", I18n.t("Your saved sign-ins and add-ons are encrypted, and the system keychain didn't give their key.") + "\n\n"
          + I18n.t("Unlock the keychain and try again, or continue without them for now: nothing is lost.") + "\n"
          + I18n.t("If the key is gone for good, choose Sign In Again to start over."), buttons);
      if (pick == 2) {
        SecretStore.open(CONFIG_DIR, Keychain.system(CONFIG_DIR));
      } else if (pick == 0) {
        try {
          SecretStore.startOver(CONFIG_DIR);
          SecretStore.open(CONFIG_DIR, Keychain.system(CONFIG_DIR));
        } catch (IOException e) {
          System.err.println("Could not set the locked sign-ins aside: " + e.getMessage());
        }
        return;
      } else {
        return;
      }
    }
  }

  private static volatile CosmiStream instance;

  /** Held for as long as the app runs; the system releases it when the process ends, crashed or not. */
  private static java.nio.channels.FileLock instanceLock;
  private static java.nio.channels.ServerSocketChannel ipcServer;

  /** False when another running CosmiStream owns the data folder. */
  private static boolean claimInstance() {
    try {
      SecureFiles.ownerOnlyDir(CONFIG_DIR);
      java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(CONFIG_DIR.resolve("instance.lock"),
          java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE);
      instanceLock = ch.tryLock();
      if (instanceLock == null) ch.close();
      return instanceLock != null;
    } catch (IOException | RuntimeException ex) {
      System.err.println("Could not lock the data folder: " + ex.getMessage());
      return true; // a file system without locks must not keep the app from starting
    }
  }

  /** Before a relaunch: the new process starts while this one is still exiting. */
  private static void releaseInstance() {
    try {
      if (ipcServer != null) {
        ipcServer.close();
        ipcServer = null;
        Files.deleteIfExists(CONFIG_DIR.resolve("ipc.sock"));
      }
      if (instanceLock != null) instanceLock.acquiredBy().close();
    } catch (IOException ignored) {}
    instanceLock = null;
  }

  /**
   * macOS hands stremio:// links (and files opened from Finder) to the running app as Apple events, not as
   * command-line arguments: route them to the same handler the arguments use.
   */
  private static void installOpenUriHandler() {
    if (!Platform.isMac() || !java.awt.Desktop.isDesktopSupported()) return;
    try {
      java.awt.Desktop d = java.awt.Desktop.getDesktop();
      if (d.isSupported(java.awt.Desktop.Action.APP_OPEN_URI)) {
        d.setOpenURIHandler(e -> deliverOpenedArgs(List.of(e.getURI().toString())));
      }
      if (d.isSupported(java.awt.Desktop.Action.APP_OPEN_FILE)) {
        d.setOpenFileHandler(e -> {
          List<String> files = new ArrayList<>();
          for (java.io.File f : e.getFiles()) files.add(f.getAbsolutePath());
          deliverOpenedArgs(files);
        });
      }
    } catch (RuntimeException ignored) {
      // no Apple event support in this runtime
    }
  }

  private static void deliverOpenedArgs(List<String> args) {
    SwingUtilities.invokeLater(() -> {
      CosmiStream app = instance;
      if (app == null) launchArgs = args; // still starting: handled once the window is up
      else app.handleLaunchArgs(args);
    });
  }

  /**
   * Interface zoom. Java on X11 scales only by whole numbers and ignores KDE/Qt's fractional desktop scale, so
   * CosmiStream scales itself ({@link Theme#ZOOM}): "80%".."200%", or Auto from the desktop scale / screen height.
   */
  static float zoomFor(String pref) {
    Float p = percentPref(pref, 0.8f, 2f);
    return p != null ? p : autoZoom();
  }

  /** Effective UI zoom (respects explicit percentage or auto desktop scale). */
  static float effectiveZoom(Properties p) {
    return zoomFor(p.getProperty("ui.zoom", "Auto"));
  }

  boolean isTvUi() {
    return "TV".equalsIgnoreCase(prefs.getProperty("ui.mode", "Desktop")) || bigscreenAuto();
  }

  /** Running in Plasma Bigscreen with "TV mode on Plasma Bigscreen" on (default): 10-foot UI and fullscreen. */
  boolean bigscreenAuto() {
    return RemoteNav.isPlasmaBigscreen() && Boolean.parseBoolean(prefs.getProperty("ui.bigscreenAuto", "true"));
  }

  /** Remote / controller navigation: Auto = in the TV (10-foot) UI and under Plasma Bigscreen. */
  boolean remoteNavEnabled() {
    String m = prefs.getProperty("ui.remoteNav", "Auto");
    if ("On".equalsIgnoreCase(m)) return true;
    if ("Off".equalsIgnoreCase(m)) return false;
    return isTvUi();
  }

  private void setTvUi(boolean tv) {
    prefs.setProperty("ui.mode", tv ? "TV" : "Desktop");
    if (!tv && RemoteNav.isPlasmaBigscreen()) prefs.setProperty("ui.bigscreenAuto", "false"); // the user chose Desktop
    savePrefs();
    showShell();
    toast(tv ? "TV UI (Cinema 10-foot) enabled  \u00B7  Ctrl+Shift+T to return to Desktop" : "Desktop UI restored", null, null);
  }

  /** 90% of the desktop scale (150% -> 135%), or from the screen height when the desktop gives no hint. */
  static float autoZoom() {
    float desktop = desktopScaleHint();
    float z;
    if (desktop > 0f) {
      z = desktop <= 1.05f ? 1f : desktop * 0.9f;
    } else {
      int h = 0;
      try {
        if (!GraphicsEnvironment.isHeadless()) {
          h = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDisplayMode().getHeight();
        }
      } catch (RuntimeException ignored) {}
      z = h < 1300 ? 1f : h < 1700 ? 1.15f : h < 2300 ? 1.35f : 1.75f;
    }
    z = Math.round(z * 20f) / 20f; // 5% steps
    return Math.max(0.8f, Math.min(2f, z));
  }

  /** The desktop's scale hint (KDE/Qt on X11), 0 when none. */
  static float desktopScaleHint() {
    float desktop = 0f;
    String qs = System.getenv("QT_SCREEN_SCALE_FACTORS"); // "eDP-1=1.5;HDMI-A-1=1;"
    if (qs != null) {
      for (String part : qs.split(";")) {
        int eq = part.indexOf('=');
        desktop = Math.max(desktop, parseScaleHint(eq >= 0 ? part.substring(eq + 1) : part));
      }
    }
    desktop = Math.max(desktop, parseScaleHint(System.getenv("QT_SCALE_FACTOR")));
    float gdk = parseScaleHint(System.getenv("GDK_SCALE"));
    float gdkDpi = parseScaleHint(System.getenv("GDK_DPI_SCALE"));
    if (gdk > 0f || gdkDpi > 0f) desktop = Math.max(desktop, (gdk > 0f ? gdk : 1f) * (gdkDpi > 0f ? gdkDpi : 1f));
    return desktop;
  }

  private static float parseScaleHint(String v) {
    if (v == null || v.isBlank()) return 0f;
    try {
      float f = Float.parseFloat(v.trim());
      return f > 0 && f <= 4 ? f : 0f;
    } catch (NumberFormatException ex) {
      return 0f;
    }
  }

  /** "125%" -> 1.25 when within [min, max], else null (Auto / invalid). */
  private static Float percentPref(String pref, float min, float max) {
    if (pref == null || !pref.trim().matches("\\d{2,3}%")) return null;
    float p = Integer.parseInt(pref.trim().replace("%", "")) / 100f;
    return p >= min && p <= max ? p : null;
  }

  /** Extra text size on top of the zoom: "100%".."175%", Auto = 100% (the zoom already follows the desktop). */
  static float textScaleFor(String pref) {
    Float p = percentPref(pref, 0.9f, 1.75f);
    return p != null ? p : 1f;
  }

  /**
   * Align X11 WM_CLASS with our freedesktop / Flatpak desktop ID ({@code app.cosmistream.CosmiStream}).
   * OpenJDK's XToolkit otherwise derives {@code app-cosmistream-CosmiStream} (dots replaced by hyphens),
   * which prevents KDE Plasma and other panels from matching the running window to its {@code .desktop}
   * entry for pinning and icon grouping.
   */
  private static void configureDesktopAppId() {
    try {
      Toolkit tk = Toolkit.getDefaultToolkit();
      if ("sun.awt.X11.XToolkit".equals(tk.getClass().getName())) {
        java.lang.reflect.Field field = tk.getClass().getDeclaredField("awtAppClassName");
        field.setAccessible(true);
        field.set(null, "app.cosmistream.CosmiStream");
      }
    } catch (Throwable ignored) {
      // Falls back to OpenJDK's default WM_CLASS if --add-opens is absent or on non-X11 platforms.
    }
  }

  private static Path resolveConfigDir() {
    // GNU/Linux, BSD, Hurd: ~/.config/cosmistream (unchanged); Windows %APPDATA%\\CosmiStream; macOS ~/Library/Application Support/CosmiStream.
    Path base = Platform.configBase();
    return base.resolve(Platform.isWindows() || Platform.isMac() ? "CosmiStream" : "cosmistream");
  }

  private static Image loadImage(String resourcePath) {
    try (InputStream in = CosmiStream.class.getResourceAsStream(resourcePath)) {
      if (in != null) return ImageIO.read(in);
    } catch (IOException ex) {
      System.err.println("Could not load resource " + resourcePath + ": " + ex.getMessage());
    }
    return null;
  }

  private static boolean isLightColor(Color c) {
    if (c == null) return false;
    return (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) / 255.0 > 0.52;
  }

  private static Color avatarColorFor(String name) {
    int idx = Math.abs(name.hashCode()) % AVATAR_PALETTE.length;
    return AVATAR_PALETTE[idx];
  }

  private static ImageIcon scaledIcon(Image image, int maxW, int maxH) {
    if (image == null) return null;
    int w = image.getWidth(null);
    int h = image.getHeight(null);
    if (w <= 0 || h <= 0) return null;
    double scale = Math.min((double) maxW / w, (double) maxH / h);
    int tw = Math.max(1, (int) Math.round(w * scale));
    int th = Math.max(1, (int) Math.round(h * scale));
    BufferedImage dst = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = dst.createGraphics();
    Theme.enableAA(g);
    g.drawImage(image, 0, 0, tw, th, null);
    g.dispose();
    return new ImageIcon(dst);
  }

  private static final java.util.regex.Pattern BAD_ESCAPE =
      java.util.regex.Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*)\\\\u(?![0-9a-fA-F]{4})");

  /** Properties.load, but a broken \\u escape (a hand edit, a cut-off write) doesn't stop the app from starting. */
  static void loadLenient(Properties p, byte[] file) throws IOException {
    Properties read = new Properties();
    try {
      read.load(new java.io.ByteArrayInputStream(file));
    } catch (IllegalArgumentException ex) {
      System.err.println("Settings file has a broken escape; reading the rest: " + ex.getMessage());
      read.clear();
      String text = new String(file, StandardCharsets.ISO_8859_1); // what Properties.load(InputStream) reads
      read.load(new java.io.StringReader(BAD_ESCAPE.matcher(text).replaceAll("$1u")));
    }
    p.putAll(read);
  }

  private static Properties loadPrefs() {
    Properties p = new Properties();
    p.setProperty("skip.intro", "PROMPT");
    p.setProperty("skip.recap", "PROMPT");
    p.setProperty("skip.credits", "PROMPT");
    p.setProperty("next.autoplay", "true");
    p.setProperty("next.countdown", "10");
    p.setProperty("hdr.policy", "AUTO");
    p.setProperty("update.auto", "true");
    p.setProperty("ui.theme", Theme.DEFAULT_ID);
    p.setProperty("ui.language", I18n.AUTO);
    p.setProperty("ui.navLayout", "Side Rail");
    p.setProperty("meta.movieProvider", "TMDB");
    p.setProperty("meta.seriesProvider", "TMDB");
    p.setProperty("meta.animeProvider", "AniList");
    p.setProperty("meta.language", I18n.defaultMetadataLanguage());
    p.setProperty("meta.artworkProvider", "Match Primary");
    p.setProperty("meta.artworkFallback", "true");
    p.setProperty("meta.tmdbEnrich", "true");
    p.setProperty("meta.mdblistRatings", "true");
    p.setProperty("meta.episodeRatings", "true");
    if (Files.exists(PLAYBACK_PREFS_FILE)) {
      try {
        loadLenient(p, Files.readAllBytes(PLAYBACK_PREFS_FILE));
        SecretStore.openSettings(p);
      } catch (IOException ex) {
        System.err.println("Failed to load preferences: " + ex.getMessage());
      }
    }
    I18n.init(p);
    SniBypass.setEnabled(!"false".equalsIgnoreCase(p.getProperty("cloudstream.sniBypass", "true")));
    return p;
  }

  void savePrefs() {
    try {
      Files.createDirectories(CONFIG_DIR);
      Path tmp;
      try {
        tmp = Files.createTempFile(CONFIG_DIR, ".playback-", ".tmp",
            java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
      } catch (UnsupportedOperationException ignored) {
        tmp = Files.createTempFile(CONFIG_DIR, ".playback-", ".tmp");
      }
      try {
        try (OutputStream out = Files.newOutputStream(tmp)) {
          SecretStore.settingsForDisk(prefs).store(out, "CosmiStream settings");
        }
        try {
          Files.move(tmp, PLAYBACK_PREFS_FILE,
              java.nio.file.StandardCopyOption.REPLACE_EXISTING,
              java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {
          Files.move(tmp, PLAYBACK_PREFS_FILE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        try {
          Files.setPosixFilePermissions(PLAYBACK_PREFS_FILE,
              java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException ignored) {}
      } finally {
        try { Files.deleteIfExists(tmp); } catch (IOException ignored) {}
      }
    } catch (IOException ex) {
      showError("Could not save settings:\n" + ex.getMessage());
    }
  }

  /** Safe, collision-free file-name part for a profile name ("Ali Veli" -> "Ali_Veli-3f2a"). */
  static String profileFileKey(String name) {
    String n = name == null ? "" : name;
    String safe = n.replaceAll("[^A-Za-z0-9_-]", "_");
    if (safe.length() > 40) safe = safe.substring(0, 40);
    return safe + "-" + String.format(Locale.ROOT, "%08x", n.hashCode());
  }

  /** This profile's radio favourites and recently played stations. */
  Path radioFile() { return CONFIG_DIR.resolve("radio-" + profileFileKey(profile) + ".json"); }

  /** Radio and Jellyfin music share the bottom bar: starting a station stops the music queue. */
  void stopMusicForRadio() { jellyfin.music().stop(); }

  /** This profile's saved / played Documentaries and Cartoons (see {@link FreeSitesLibrary}). */
  Path freeSitesLibraryFile() { return CONFIG_DIR.resolve("freesites-" + profileFileKey(profile) + ".json"); }

  /** Rebuilds the Library page if it is showing (after a Documentaries / Cartoons entry changed). */
  void refreshLibraryPage() {
    if ("Library".equals(activePage) && detailsItemId == null && !customPage) navigateTo("Library");
  }

  private static Path libraryFileFor(String profileName) { return CONFIG_DIR.resolve("library-" + profileFileKey(profileName) + ".txt"); }
  private static Path watchedFileFor(String profileName) { return CONFIG_DIR.resolve("watched-" + profileFileKey(profileName) + ".txt"); }

  /** The profile whose Library / watch history is in {@link #libraryIds} / {@link #watchedIds}. */
  private String dataProfile;
  /** A file that exists but couldn't be read: not saved over, and not synced as if it were empty. */
  private boolean libraryUnreadable, watchedUnreadable;
  private boolean toldNotSaved;

  /** Once per loaded profile: changes to a file that couldn't be read are lost at exit. */
  private void tellNotSaved(Path file) {
    if (toldNotSaved) return;
    toldNotSaved = true;
    String message = I18n.t("Couldn't save: %s").formatted(file);
    SwingUtilities.invokeLater(() -> showError(message));
  }

  /**
   * Each profile has its own Library and watch history. The first run of this version copies the old shared
   * library.txt / watched.txt to every existing profile (kept as a backup); profiles made later start empty.
   */
  private void ensureProfileData() {
    if (profile == null || profile.equals(dataProfile)) return;
    if (!"1".equals(prefs.getProperty("profiles.dataSplit"))) {
      for (String p : profiles()) {
        try {
          if (Files.exists(LIBRARY_FILE) && !Files.exists(libraryFileFor(p))) Files.copy(LIBRARY_FILE, libraryFileFor(p));
          if (Files.exists(WATCHED_FILE) && !Files.exists(watchedFileFor(p))) Files.copy(WATCHED_FILE, watchedFileFor(p));
        } catch (IOException ignored) {}
      }
      prefs.setProperty("profiles.dataSplit", "1");
      savePrefs();
    }
    toldNotSaved = false;
    libraryIds.clear();
    Set<String> read = readIds(libraryFileFor(profile), false);
    libraryUnreadable = read == null;
    if (read != null) libraryIds.addAll(read);
    watchedIds.clear();
    read = readIds(watchedFileFor(profile), true);
    watchedUnreadable = read == null;
    if (read != null) watchedIds.addAll(read);
    // Trakt / trackers are per profile too: a new profile doesn't sync someone else's account into its Library.
    // The sign-ins that existed before stay with the original (first) profile.
    List<String> all = profiles();
    boolean legacyOwner = all.isEmpty() || all.get(0).equals(profile);
    trakt.useProfile(profileFileKey(profile), legacyOwner);
    trackers.useProfile(profileFileKey(profile), legacyOwner);
    dataProfile = profile;
  }

  private static Set<String> readIds(Path file, boolean watched) {
    Set<String> ids = new LinkedHashSet<>();
    if (!Files.exists(file)) return ids;
    try {
      for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        String s = line.trim();
        if (s.isEmpty() || (watched && !s.matches("tt\\d+(:\\d+:\\d+)?"))) continue;
        ids.add(s);
      }
    } catch (IOException ex) {
      System.err.println("Could not read " + file.getFileName() + ": " + ex.getMessage());
      return null; // not the same as empty
    }
    return ids;
  }

  private static Set<String> loadLibrary() {
    Set<String> ids = new LinkedHashSet<>();
    if (Files.exists(LIBRARY_FILE)) {
      try {
        for (String line : Files.readAllLines(LIBRARY_FILE, StandardCharsets.UTF_8)) {
          String s = line.trim();
          if (!s.isEmpty()) ids.add(s);
        }
      } catch (IOException ignored) {}
    } else {
      ids.add("tt1727587");
      ids.add("tt2285752");
      ids.add("tt4821368");
      ids.add("tt2184991");
    }
    return ids;
  }

  private static Set<String> loadWatched() {
    Set<String> ids = new LinkedHashSet<>();
    if (Files.exists(WATCHED_FILE)) {
      try {
        for (String line : Files.readAllLines(WATCHED_FILE, StandardCharsets.UTF_8)) {
          String s = line.trim();
          if (s.matches("tt\\d+(:\\d+:\\d+)?")) ids.add(s);
        }
      } catch (IOException ignored) {}
    } else {
      ids.add("tt2285752");
    }
    return ids;
  }

  private void saveWatched() {
    if (dataProfile == null) return; // nothing loaded for a profile yet
    if (watchedUnreadable) {
      tellNotSaved(watchedFileFor(dataProfile));
      return;
    }
    try {
      Files.createDirectories(CONFIG_DIR);
      SecureFiles.writeLines(watchedFileFor(dataProfile), watchedIds, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      System.err.println("Could not save the watch history: " + ex.getMessage());
    }
  }

  private void saveLibrary() {
    if (dataProfile == null) return;
    if (libraryUnreadable) {
      tellNotSaved(libraryFileFor(dataProfile));
      return;
    }
    try {
      Files.createDirectories(CONFIG_DIR);
      SecureFiles.writeLines(libraryFileFor(dataProfile), libraryIds, StandardCharsets.UTF_8);
    } catch (IOException ex) {
      System.err.println("Could not save the library: " + ex.getMessage());
    }
  }

  private static List<MediaCatalog.WebSourceItem> loadWebSources() {
    List<MediaCatalog.WebSourceItem> list = new ArrayList<>(MediaCatalog.DEFAULT_WEB_SOURCES);
    if (Files.exists(WEB_SOURCES_FILE)) {
      try {
        for (String line : Files.readAllLines(WEB_SOURCES_FILE, StandardCharsets.UTF_8)) {
          String[] parts = line.split("\\t", -1);
          if (parts.length >= 4 && parts[2].startsWith("https://")) {
            list.add(new MediaCatalog.WebSourceItem(
                parts[0], parts[1], parts[2], parts[3],
                parts.length >= 5 ? parts[4] : "User-added HTTPS web source",
                false
            ));
          }
        }
      } catch (IOException ignored) {}
    }
    return list;
  }

  private void saveCustomWebSources() {
    try {
      Files.createDirectories(CONFIG_DIR);
      List<String> lines = new ArrayList<>();
      for (MediaCatalog.WebSourceItem src : webSources) {
        if (!src.builtIn()) {
          lines.add(String.join("\t",
              src.id().replace('\t', ' '),
              src.name().replace('\t', ' '),
              src.url().replace('\t', ' '),
              src.category().replace('\t', ' '),
              src.description().replace('\t', ' ')
          ));
        }
      }
      SecureFiles.writeLines(WEB_SOURCES_FILE, lines);
    } catch (IOException ignored) {}
  }

  private String activeMetadataProviderFor(MediaCatalog.MediaCard item) {
    String override = prefs.getProperty("meta.override." + item.id(), "");
    if (!override.isBlank()) return override;
    return "Series".equalsIgnoreCase(item.type())
        ? prefs.getProperty("meta.seriesProvider", "TMDB")
        : prefs.getProperty("meta.movieProvider", "TMDB");
  }

  private void start() {
    if (Boolean.parseBoolean(prefs.getProperty(TvServer.PREF_ENABLED, "false"))) startTvServer(false);
    Theme.loadCustomThemes(THEMES_DIR);
    String savedTheme = prefs.getProperty("ui.theme", Theme.DEFAULT_ID);
    if (!Theme.migrateId(savedTheme).equals(savedTheme)) {
      prefs.setProperty("ui.theme", Theme.migrateId(savedTheme));
      savePrefs();
    }
    Theme.selectById(prefs.getProperty("ui.theme", Theme.DEFAULT_ID));
    // Themes are per profile: those from before that start with the shared one.
    for (String p : profiles()) prefs.putIfAbsent(themeKey(p), Theme.active().id());
    int customConns = 250;
    try { customConns = Integer.parseInt(prefs.getProperty("streaming.customConnections", "250")); }
    catch (NumberFormatException ignored) {}
    TorrentStreamer.openPorts = Boolean.parseBoolean(prefs.getProperty("streaming.openPorts", "false"));
    TorrentStreamer.configure(
        prefs.getProperty("streaming.torrentProfile", "Default"),
        prefs.getProperty("streaming.cacheSize", "10 GiB"),
        customConns);
    frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    frame.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosing(java.awt.event.WindowEvent e) {
        boolean quit = !"false".equalsIgnoreCase(prefs.getProperty("app.quitOnClose", "true"));
        if (quit) {
          quitApp();
        } else {
          frame.setState(Frame.ICONIFIED);
        }
      }
    });
    refreshWindowIcon();
    if (WindowDecorations.enabled(prefs)) WindowDecorations.install(frame); // before the frame is first shown
    globalMenu = GlobalMenu.install(frame, this::globalMenuItems); // Plasma / Unity global menu, macOS menu bar
    frame.getContentPane().setBackground(Theme.BG);
    frame.setMinimumSize(new Dimension(1120, 720)); // physical: must fit small screens
    Rectangle usable = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    // The first time a size that follows the zoom; later the one the window was left with.
    WindowMemory.install(frame, prefs,
        new Dimension(Math.min(Theme.s(1380), usable.width), Math.min(Theme.s(860), usable.height)),
        () -> appFullscreen || frame.isAlwaysOnTop() // the player's picture-in-picture
            || frame.getGraphicsConfiguration().getDevice().getFullScreenWindow() == frame,
        this::savePrefs);
    installLocalFileInput();
    List<String> profileNames = profiles();
    if (!launchArgs.isEmpty() && profileNames.size() == 1) {
      // Opened with a file (e.g. from the file manager) and only one profile: skip the profile gate.
      profile = profileNames.get(0);
      showShell();
    } else {
      chooseProfile();
    }
    frame.setVisible(true);
    TvPop.install(frame, this::isTvUi);
    FilePicker.builtInOnly = this::isTvUi;
    // TV remotes / game controllers (Plasma Bigscreen turns them into arrows, Enter and Escape).
    RemoteNav.install(frame, this::remoteNavEnabled, () -> activePlayer != null && activePlayer.isShowing(), () -> sideRail);
    if (bigscreenAuto() && !appFullscreen) SwingUtilities.invokeLater(this::toggleAppFullscreen);
    startIpcServer();
    handleLaunchArgs();
    registerWindowsSchemes();
    CloudflareSolver.configure(CONFIG_DIR, msg -> SwingUtilities.invokeLater(() -> toast(msg, null, null)));
    PluginSandbox.configure(CONFIG_DIR, msg -> SwingUtilities.invokeLater(() -> {
      // A security warning, so a dialog (a toast is gone in seconds and shows one line).
      Dialogs.message(frame, Dialogs.Kind.WARNING, "Plugin sandbox", msg);
    }));
    KodiRuntime.dependencyConsent = this::confirmKodiDependencies;
    Thread folderProbe = new Thread(() -> defaultDownloadFolder = Downloads.defaultFolder(), "cosmistream-xdg-videos");
    folderProbe.setDaemon(true);
    folderProbe.start();
    downloads.addListener(this::downloadsChanged);
    downloads.startUp();

    if (Boolean.parseBoolean(prefs.getProperty("update.auto", "true"))) {
      checkUpdatesAsync(false);
    }
    Thread autoBackup = new Thread(() -> {
      Path created = BackupManager.runAutoBackupIfDue(CONFIG_DIR, prefs, profile, Theme.active().id());
      if (created != null) SwingUtilities.invokeLater(this::savePrefs);
    }, "cosmistream-auto-backup");
    autoBackup.setDaemon(true);
    autoBackup.start();
    if (!Libre.ENABLED) CloudStreamRuntime.prepareLater(CONFIG_DIR, 8_000); // once the window is up
    // Images arrive in bursts (a first load, a fast scroll): one repaint for those landing close together.
    javax.swing.Timer artRepaint = new javax.swing.Timer(70, e -> frame.repaint());
    artRepaint.setRepeats(false);
    Artwork.onLoaded = () -> { if (!artRepaint.isRunning()) artRepaint.start(); };
    LocalTitles.init(Platform.cacheBase().resolve("cosmistream"), this::titleLanguage,
        () -> SwingUtilities.invokeLater(() -> Artwork.onLoaded.run()));
    quickLook = new QuickLook(frame, new QuickLook.Actions() {
      @Override public void openDetails(MediaCatalog.MediaCard item) { showDetailsPage(item, 1, null); }
      @Override public boolean isWatched(String id) { return watchedIds.contains(id); }
      @Override public void setWatched(String id, boolean watched) {
        CosmiStream.this.setWatched(id, watched, true);
        frame.repaint(); // poster check marks
      }
      @Override public boolean inLibrary(String id) { return libraryIds.contains(id); }
      @Override public void setInLibrary(String id, boolean in) {
        if (in) libraryIds.add(id); else libraryIds.remove(id);
        libraryChanged(id, in);
        saveLibrary();
        calendarFetched.remove(id);
      }
      @Override public boolean trailers() { return !"false".equalsIgnoreCase(prefs.getProperty("quicklook.trailers", "true")); }
    });
    installPlayerServices();
    seedHistoryCards(trakt.historyItems());
    seedHistoryCards(trackers.historyItems());
    loadCatalog();
    loadAddonCatalogs();
    if (trakt.signedIn()) traktSync(null);
    if (trackers.anyConnected()) trackersSync(null);
    javax.swing.Timer traktTimer = new javax.swing.Timer(30 * 60 * 1000, e -> {
      if (trakt.signedIn()) traktSync(null);
      if (trackers.anyConnected()) trackersSync(null);
    });
    traktTimer.start();
  }

  // ---- Cinemeta catalog ---------------------------------------------------

  /** Loads popular movies + series from Cinemeta; falls back to the offline samples when unreachable. */
  private void loadCatalog() {
    if (catalogLoading) return;
    catalogLoading = true;
    catalogStatus = "Loading catalog from Cinemeta...";
    refreshCatalogPages();
    Thread t = new Thread(() -> {
      List<MediaCatalog.MediaCard> movies = null;
      List<MediaCatalog.MediaCard> series = null;
      String err = null;
      try {
        movies = Cinemeta.catalog("movie", null);
        series = Cinemeta.catalog("series", null);
      } catch (IOException | RuntimeException ex) {
        err = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
      }
      List<MediaCatalog.MediaCard> m = movies;
      List<MediaCatalog.MediaCard> sr = series;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        catalogLoading = false;
        MediaCatalog.CATALOG.clear();
        if (error == null && m != null && sr != null && !(m.isEmpty() && sr.isEmpty())) {
          // Interleave so the hero carousel mixes movies and series.
          for (int i = 0; i < Math.max(m.size(), sr.size()); i++) {
            if (i < m.size()) MediaCatalog.CATALOG.add(m.get(i));
            if (i < sr.size()) MediaCatalog.CATALOG.add(sr.get(i));
          }
          catalogStatus = null;
        } else {
          MediaCatalog.CATALOG.addAll(MediaCatalog.SAMPLES);
          catalogStatus = "Couldn't reach Cinemeta" + (error != null ? " (" + error + ")" : "")
              + ". Showing offline open-movie samples.";
        }
        refreshCatalogPages();
      });
    }, "cosmistream-catalog");
    t.setDaemon(true);
    t.start();
  }

  private void refreshCatalogPages() {
    if (pageMap.isEmpty()) return;
    if ("Home".equals(activePage) || "Library".equals(activePage) || "Discover".equals(activePage)) {
      staleNavigate.add(activePage);
    }
    refreshPages("Discover", "Home");
    if ("Library".equals(activePage)) refreshPages("Library");
  }

  /** Pages whose data changed since they were built: Home, Discover, Library. */
  private final Set<String> stalePages = new LinkedHashSet<>();
  /** Of those, the ones to re-open (navigateTo) rather than redraw in place. */
  private final Set<String> staleNavigate = new java.util.HashSet<>();
  private javax.swing.Timer pageRefresh;

  /**
   * Rebuilds pages after their data changed. Requests arriving together (start-up sends many) build once, and only
   * the page on screen: Home and Library are built anyway when opened, Discover when it is marked stale.
   */
  private void refreshPages(String... names) {
    if (pageMap.isEmpty()) return;
    stalePages.addAll(java.util.Arrays.asList(names));
    if (pageRefresh == null) {
      pageRefresh = new javax.swing.Timer(60, e -> flushPages());
      pageRefresh.setRepeats(false);
    }
    if (!pageRefresh.isRunning()) pageRefresh.start();
  }

  private void flushPages() {
    Set<String> navigate = new java.util.HashSet<>(staleNavigate);
    staleNavigate.clear();
    for (String name : new ArrayList<>(stalePages)) {
      // The card on show, also under the player.
      Component card = pageMap.get(name);
      if (card == null || !card.isVisible()) continue;
      boolean reopen = navigate.contains(name) && pageVisible(name);
      stalePages.remove(name);
      if (!reopen || "Discover".equals(name)) {
        putPage("Home".equals(name) ? buildHomePage() : "Library".equals(name) ? buildLibraryPage() : buildDiscoverPage(), name);
      }
      if (reopen) navigateTo(name);
    }
  }

  /** Debounced Cinemeta search for the top search box; results merge into Discover. */
  private void scheduleCinemetaSearch() {
    if (searchDebounce == null) {
      searchDebounce = new javax.swing.Timer(400, e -> runCinemetaSearch());
      searchDebounce.setRepeats(false);
    }
    searchDebounce.restart();
  }

  private void runCinemetaSearch() {
    String q = searchQuery;
    if (q.length() < 2) return;
    jellyfin.search(q, () -> { if (q.equals(searchQuery)) rebuildDiscoverPage(); });
    if (q.equals(searchResultsFor)) return;
    Thread t = new Thread(() -> {
      List<MediaCatalog.MediaCard> found = new ArrayList<>();
      Set<String> seenIds = new LinkedHashSet<>();
      try {
        for (MediaCatalog.MediaCard c : Cinemeta.catalog("movie", q)) {
          if (seenIds.add(c.id())) found.add(c);
        }
        for (MediaCatalog.MediaCard c : Cinemeta.catalog("series", q)) {
          if (seenIds.add(c.id())) found.add(c);
        }
      } catch (IOException | RuntimeException ignored) {
        // offline: Discover keeps showing local matches
      }
      // Multilang search: resolve non-English / localized titles (e.g. Turkish, German, Spanish) via Wikidata IMDb IDs.
      boolean hasNonAscii = !q.chars().allMatch(ch -> ch < 128);
      if (q.length() >= 3 && (found.size() < 4 || hasNonAscii)) {
        String metaLang = MultiLangTitles.normalizeLang(prefs.getProperty("meta.language", "en-US"));
        LinkedHashSet<String> langsToTry = new LinkedHashSet<>();
        if (!metaLang.isEmpty()) langsToTry.add(metaLang);
        String sysLang = MultiLangTitles.normalizeLang(Locale.getDefault().getLanguage());
        if (!sysLang.isEmpty()) langsToTry.add(sysLang);
        langsToTry.add("tr");
        langsToTry.add("en");
        List<String> extraImdb = new ArrayList<>();
        for (String lg : langsToTry) {
          for (String id : MultiLangTitles.searchImdbIds(q, lg)) {
            if (!seenIds.contains(id) && !extraImdb.contains(id)) extraImdb.add(id);
          }
          if (extraImdb.size() >= 4) break;
        }
        for (int i = 0; i < Math.min(4, extraImdb.size()); i++) {
          String id = extraImdb.get(i);
          try {
            Cinemeta.Meta m = Cinemeta.metaAnyType(id);
            if (m != null && seenIds.add(m.card().id())) {
              MediaCatalog.META.put(id, m);
              found.add(0, m.card());
            }
          } catch (IOException | RuntimeException ignored) {}
        }
      }
      SwingUtilities.invokeLater(() -> {
        if (!q.equals(searchQuery)) return; // user kept typing
        searchResults = found;
        searchResultsFor = q;
        rebuildDiscoverPage();
      });
    }, "cosmistream-search");
    t.setDaemon(true);
    t.start();
  }

  /** Fetches full metadata (episodes, cast...) for a title, then re-shows its Details page if still open. */
  private void loadMetaThenRefresh(MediaCatalog.MediaCard item, int season, MediaCatalog.EpisodeItem ep) {
    String id = item.id();
    if (metaInFlight.contains(id) || metaFailed.contains(id)) return;
    metaInFlight.add(id);
    String type = Cinemeta.apiType(item);
    Thread t = new Thread(() -> {
      Cinemeta.Meta meta = null;
      try {
        meta = Cinemeta.meta(type, id);
      } catch (IOException | RuntimeException ignored) {}
      Cinemeta.Meta result = meta;
      SwingUtilities.invokeLater(() -> {
        metaInFlight.remove(id);
        if (result == null) {
          metaFailed.add(id);
        } else {
          MediaCatalog.META.put(id, result);
        }
        if (id.equals(detailsItemId)) showDetailsPage(item, season, ep);
      });
    }, "cosmistream-meta");
    t.setDaemon(true);
    t.start();
  }

  private List<String> profiles() {
    try {
      if (Files.exists(PROFILES_FILE)) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String line : Files.readAllLines(PROFILES_FILE, StandardCharsets.UTF_8)) {
          String trimmed = sanitizeProfileName(line);
          if (!trimmed.isEmpty()) unique.add(trimmed);
        }
        if (!unique.isEmpty()) return new ArrayList<>(unique);
      }
    } catch (IOException ex) {
      System.err.println("Failed to read profiles: " + ex.getMessage());
    }
    return new ArrayList<>(List.of("Default"));
  }

  private boolean saveProfiles(List<String> list) {
    try {
      Files.createDirectories(CONFIG_DIR);
      SecureFiles.writeLines(PROFILES_FILE, list);
      return true;
    } catch (IOException ex) {
      showError("Could not save profiles:\n" + ex.getMessage());
      return false;
    }
  }

  private static String sanitizeProfileName(String raw) {
    return raw == null ? "" : raw.replaceAll("[\\r\\n\\u0000]", "").trim();
  }

  private void promptAddProfile(Runnable onAdded) {
    openProfileEditor(null, onAdded);
  }

  // =========================================================================
  // SHARED PAINTING HELPERS (artwork, popups, dropdowns, headers)
  // =========================================================================

  static final int TOP_INSET = 76;
  static final int SIDE_PAD = 40;

  private static void radialGlow(Graphics2D g, double cx, double cy, double r, Color c, double w, double h) {
    if (r <= 1) return;
    g.setPaint(new RadialGradientPaint(
        new Point2D.Double(cx, cy), (float) r,
        new float[]{0f, 1f}, new Color[]{c, Theme.alpha(c, 0)}
    ));
    g.fill(new Rectangle2D.Double(0, 0, w, h));
  }

  /** The downloaded picture {@link #paintArt} draws for a box of this shape, or null. */
  private static java.awt.image.BufferedImage artImage(MediaCatalog.MediaCard item, double w, double h, boolean rich) {
    String poster = MediaCatalog.POSTERS.get(item.id());
    String backdrop = MediaCatalog.BACKGROUNDS.getOrDefault(item.id(), poster);
    java.awt.image.BufferedImage img = Artwork.get(rich || w > h * 1.15 ? backdrop : poster);
    if (img == null && poster != null) img = Artwork.get(poster);
    return img;
  }

  /**
   * Procedural cinematic artwork for a title (gradient sky, glows, planet + ring, stars, vignette).
   * Colors come from the item's artTop / artBottom so every title keeps its identity across themes.
   */
  static boolean paintArt(Graphics2D g, MediaCatalog.MediaCard item, double x, double y, double w, double h, boolean rich) {
    // Real artwork (Cinemeta posters / backdrops) once downloaded; procedural art meanwhile and offline.
    java.awt.image.BufferedImage img = artImage(item, w, h, rich);
    if (img != null) {
      Graphics2D gi = (Graphics2D) g.create();
      gi.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      gi.clip(new Rectangle2D.Double(x, y, w, h));
      double scale = Math.max(w / img.getWidth(), h / img.getHeight());
      double dw = img.getWidth() * scale;
      double dh = img.getHeight() * scale;
      gi.drawImage(img, (int) Math.round(x + (w - dw) / 2), (int) Math.round(y + (h - dh) * 0.3),
          (int) Math.ceil(dw), (int) Math.ceil(dh), null);
      gi.dispose();
      return true;
    }
    paintProceduralArt(g, item, x, y, w, h, rich);
    return false;
  }

  private static void paintProceduralArt(Graphics2D g, MediaCatalog.MediaCard item, double x, double y, double w, double h, boolean rich) {
    Color top = item.artTop();
    Color bottom = item.artBottom();
    java.util.Random rnd = new java.util.Random(item.id().hashCode() * 31L + item.title().length());
    Graphics2D g2 = (Graphics2D) g.create();
    Theme.enableAA(g2);
    g2.translate(x, y);
    g2.clip(new Rectangle2D.Double(0, 0, w, h));
    double m = Math.max(w, h);
    g2.setPaint(new GradientPaint(0, 0, Theme.blend(top, Color.WHITE, 0.05f), (float) (w * 0.35), (float) h, bottom));
    g2.fill(new Rectangle2D.Double(0, 0, w, h));

    radialGlow(g2, w * (0.55 + rnd.nextDouble() * 0.25), h * (0.22 + rnd.nextDouble() * 0.2), m * 0.62,
        Theme.alpha(Theme.blend(top, Color.WHITE, 0.32f), 225), w, h);
    radialGlow(g2, w * 0.96, h * 0.04, m * 0.42,
        Theme.alpha(Theme.blend(top, new Color(255, 190, 140), 0.38f), 120), w, h);
    radialGlow(g2, w * 0.08, h * 1.02, m * 0.5,
        Theme.alpha(Theme.blend(bottom, new Color(90, 140, 255), 0.35f), 110), w, h);

    if (rich) {
      for (int i = 0; i < 70; i++) {
        double sx = rnd.nextDouble() * w;
        double sy = rnd.nextDouble() * h * 0.8;
        double sz = 0.6 + rnd.nextDouble() * 1.6;
        g2.setColor(new Color(255, 255, 255, 30 + rnd.nextInt(120)));
        g2.fill(new Ellipse2D.Double(sx, sy, sz, sz));
      }
    } else {
      rnd.nextDouble();
    }

    double pr = Math.min(w, h) * (0.30 + rnd.nextDouble() * 0.12);
    double px = w * (0.60 + rnd.nextDouble() * 0.22);
    double py = h * (0.50 + rnd.nextDouble() * 0.22);
    g2.setPaint(new RadialGradientPaint(
        new Point2D.Double(px - pr * 0.45, py - pr * 0.5), (float) (pr * 1.7),
        new float[]{0f, 0.5f, 1f},
        new Color[]{Theme.blend(top, Color.WHITE, 0.42f), Theme.blend(top, bottom, 0.45f), bottom}
    ));
    g2.fill(new Ellipse2D.Double(px - pr, py - pr, pr * 2, pr * 2));
    g2.setStroke(new BasicStroke((float) Math.max(1, pr * 0.035)));
    g2.setColor(Theme.alpha(Theme.blend(top, Color.WHITE, 0.6f), 60));
    g2.draw(new Ellipse2D.Double(px - pr, py - pr, pr * 2, pr * 2));
    g2.setColor(new Color(255, 255, 255, 36));
    g2.setStroke(new BasicStroke((float) Math.max(1, pr * 0.03)));
    Graphics2D ring = (Graphics2D) g2.create();
    ring.rotate(Math.toRadians(-14), px, py);
    ring.draw(new Ellipse2D.Double(px - pr * 1.75, py - pr * 0.3, pr * 3.5, pr * 0.6));
    ring.dispose();

    g2.setPaint(new RadialGradientPaint(
        new Point2D.Double(w / 2, h / 2), (float) (m * 0.78),
        new float[]{0f, 0.55f, 1f},
        new Color[]{new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), new Color(0, 0, 0, 150)}
    ));
    g2.fill(new Rectangle2D.Double(0, 0, w, h));
    g2.dispose();
  }

  /** Paints a "title logo" on poster art: bold uppercase, centered, up to two lines. */
  private static void paintArtTitle(Graphics2D g, String title, double x, double y, double w, double baseline, float size) {
    Graphics2D g2 = (Graphics2D) g.create();
    Theme.enableAA(g2);
    Font f = Theme.tracked(Font.BOLD, size, 0.04f);
    g2.setFont(f);
    FontMetrics fm = g2.getFontMetrics();
    String up = title.toUpperCase(Locale.ROOT);
    List<String> lines = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    for (String word : up.split(" ")) {
      String test = cur.length() == 0 ? word : cur + " " + word;
      if (fm.stringWidth(test) > w * 0.86 && cur.length() > 0) {
        lines.add(cur.toString());
        cur = new StringBuilder(word);
      } else {
        cur = new StringBuilder(test);
      }
    }
    if (cur.length() > 0) lines.add(cur.toString());
    if (lines.size() > 2) lines = lines.subList(0, 2);
    int lh = fm.getAscent();
    double startY = baseline - (lines.size() - 1) * (lh + 2);
    for (int i = 0; i < lines.size(); i++) {
      String ln = lines.get(i);
      float tx = (float) (x + (w - fm.stringWidth(ln)) / 2.0);
      float ty = (float) (startY + i * (lh + 2));
      g2.setColor(new Color(0, 0, 0, 120));
      g2.drawString(ln, tx + 1, ty + 2);
      g2.setColor(Color.WHITE);
      g2.drawString(ln, tx, ty);
    }
    g2.dispose();
  }

  static String ellipsize(String s, FontMetrics fm, int maxW) {
    if (fm.stringWidth(s) <= maxW) return s;
    String dots = "...";
    int end = s.length();
    while (end > 0 && fm.stringWidth(s.substring(0, end) + dots) > maxW) end--;
    return s.substring(0, Math.max(0, end)).trim() + dots;
  }

  /** "S01E02" -> "S1 E2" (short episode code). */
  private static String shortCode(String code) {
    if (code == null) return null;
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("S(\\d+)E(\\d+)").matcher(code);
    if (m.find()) return "S" + Integer.parseInt(m.group(1)) + " E" + Integer.parseInt(m.group(2));
    return code;
  }

  private static String episodeTitleFor(MediaCatalog.MediaCard item) {
    if (item.episodeCode() == null) return null;
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("S(\\d+)E(\\d+)").matcher(item.episodeCode());
    if (!m.find()) return null;
    int s = Integer.parseInt(m.group(1));
    int e = Integer.parseInt(m.group(2));
    List<MediaCatalog.EpisodeItem> eps = MediaCatalog.episodesFor(item, s);
    return (e >= 1 && e <= eps.size()) ? eps.get(e - 1).title() : null;
  }

  /** Shows a popup with transparent corners so the rounded card inside reads as a floating sheet. */
  private static void showRounded(JPopupMenu popup, Component anchor, int x, int y) {
    popup.setOpaque(false);
    popup.setBackground(new Color(0, 0, 0, 0));
    popup.show(anchor, x, y);
    Container pc = popup.getParent();
    if (pc instanceof JComponent jc && !(pc instanceof JLayeredPane)) {
      jc.setOpaque(false);
      jc.setBackground(new Color(0, 0, 0, 0));
    }
  }

  /** Rounded options popup (used by dropdown pills and settings choice rows). */
  void showChoicePopup(Component anchor, String[] options, String selected, int minWidth, boolean alignRight,
                               java.util.function.Consumer<String> onPick) {
    JPopupMenu popup = new JPopupMenu();
    popup.setBorder(BorderFactory.createEmptyBorder());
    popup.setBackground(Theme.SURFACE_ALT);
    Theme.RoundedPanel card = new Theme.RoundedPanel(14, Theme.SURFACE_ALT);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(Theme.pad(6, 6, 6, 6));
    int width = Math.max(minWidth, 200);
    for (String opt : options) {
      boolean sel = opt.equals(selected);
      Theme.RoundedPanel row = new Theme.RoundedPanel(10, new Color(0, 0, 0, 0));
      row.setLayout(new BorderLayout(10, 0));
      row.setBorder(Theme.pad(9, 12, 9, 12));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(40)));
      row.setPreferredSize(new Dimension(width - 12, Theme.s(38)));
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      JLabel l = new JLabel(Theme.plain(opt));
      l.setFont(Theme.font(sel ? Font.BOLD : Font.PLAIN, 13.5f));
      l.setForeground(sel ? Theme.GOLD : Theme.TEXT);
      row.add(l, BorderLayout.CENTER);
      if (sel) row.add(Theme.iconLabel(Theme.Icon.CHECK, 16, Theme.GOLD), BorderLayout.EAST);
      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { row.setColors(Theme.alpha(Theme.TEXT, 18), null, null); }
        @Override public void mouseExited(MouseEvent e) { row.setColors(new Color(0, 0, 0, 0), null, null); }
        @Override public void mouseClicked(MouseEvent e) {
          popup.setVisible(false);
          onPick.accept(opt);
        }
      });
      card.add(row);
    }
    Dimension ps = card.getPreferredSize();
    // Long lists (languages, countries…) scroll inside the popup instead of running off the screen.
    int maxRows = 12;
    if (options.length > maxRows) {
      int rowH = Theme.s(38);
      JScrollPane sp = Theme.modernScroll(card, false);
      sp.setBorder(BorderFactory.createEmptyBorder());
      sp.getVerticalScrollBar().setUnitIncrement(rowH);
      sp.setPreferredSize(new Dimension(Math.max(ps.width, width) + Theme.s(14), rowH * maxRows + Theme.s(12)));
      popup.add(sp);
      int selIdx = java.util.Arrays.asList(options).indexOf(selected);
      if (selIdx > 3) {
        SwingUtilities.invokeLater(() -> sp.getViewport().setViewPosition(new Point(0, Math.max(0, (selIdx - 3) * rowH))));
      }
    } else {
      popup.add(card);
    }
    int x = alignRight ? anchor.getWidth() - Math.max(ps.width, width) : 0;
    showRounded(popup, anchor, x, anchor.getHeight() + 6);
  }

  /** Rounded dropdown pill ("All  v"). */
  JComponent dropdownPill(String[] options, String selected, int width, java.util.function.Consumer<String> onPick) {
    return dropdownPill(options, selected, width, null, onPick);
  }

  /** As above; {@code fill} (null = surface colours) for dropdowns on translucent panels. */
  JComponent dropdownPill(String[] options, String selected, int width0, Color fill,
                                  java.util.function.Consumer<String> onPick) {
    int width = Theme.s(width0);
    final boolean[] hov = {false};
    final String[] cur = {selected};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        if (fill != null) g2.setColor(hov[0] ? Theme.alpha(fill, Math.min(255, fill.getAlpha() * 2)) : fill);
        else g2.setColor(hov[0] ? Theme.SURFACE_ALT : Theme.SURFACE);
        g2.fillRoundRect(0, 0, w, h, h, h);
        g2.setFont(Theme.font(Font.BOLD, fill != null ? 16f : 13.5f));
        g2.setColor(Theme.TEXT);
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(ellipsize(cur[0], fm, w - 56), 20, (h + fm.getAscent() - fm.getDescent()) / 2);
        Theme.drawIcon(g2, Theme.Icon.CHEVRON_DOWN, w - (fill != null ? 44 : 34), (h - 16) / 2.0, 16,
            fill != null ? Theme.TEXT : Theme.TEXT_MUTED);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(width, Theme.s(42)));
    c.setMaximumSize(new Dimension(width, Theme.s(42)));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        showChoicePopup(c, options, cur[0], c.getWidth(), false, v -> {
          cur[0] = v;
          c.repaint();
          onPick.accept(v);
        });
      }
    });
    return c;
  }

  /** Settings choice: accent value text + chevron; click opens the options popup. */
  /** Pill dropdown (value + caret) used for settings choices. */
  JComponent choiceValue(String[] options, String selected, java.util.function.Consumer<String> onPick) {
    JLabel l = new JLabel(Theme.plain(selected));
    String[] current = {selected}; // l shows the translation; keep the English value for the popup
    l.setFont(Theme.font(Font.BOLD, 14f));
    l.setForeground(Theme.TEXT);
    Theme.RoundedPanel pill = new Theme.RoundedPanel(999, Theme.SURFACE_ALT) {
      @Override public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        return new Dimension(Math.max(Theme.s(200), d.width), d.height);
      }
    };
    pill.setLayout(new BorderLayout(14, 0));
    pill.setBorder(Theme.pad(10, 20, 10, 16));
    pill.add(l, BorderLayout.CENTER);
    pill.add(Theme.iconLabel(Theme.Icon.CHEVRON_DOWN, 15, Theme.TEXT_MUTED), BorderLayout.EAST);
    pill.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    Color hover = Theme.blend(Theme.SURFACE_ALT, Theme.TEXT, 0.07f);
    pill.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { pill.setColors(hover, null, null); }
      @Override public void mouseExited(MouseEvent e) { pill.setColors(Theme.SURFACE_ALT, null, null); }
      @Override public void mouseClicked(MouseEvent e) {
        showChoicePopup(pill, options, current[0], pill.getWidth(), true, v -> {
          current[0] = v;
          l.setText(v);
          pill.revalidate();
          onPick.accept(v);
        });
      }
    });
    return pill;
  }

  /** Rounded search field pill with a drawn magnifier. */
  Theme.RoundedPanel searchPill(JTextField field, String placeholder, int width0, int height0, Color fill) {
    int width = Theme.s(width0);
    int height = Theme.s(height0);
    Color actualFill = Theme.searchFill(fill);
    Color stroke = Theme.isRedGiant() ? Theme.alpha(Theme.GOLD, 95) : null;
    Theme.RoundedPanel wrap = new Theme.RoundedPanel(999, actualFill, actualFill, stroke);
    wrap.setLayout(new BorderLayout(10, 0));
    wrap.setBorder(Theme.pad(0, 20, 0, 16));
    wrap.setPreferredSize(new Dimension(width, height));
    wrap.setMaximumSize(new Dimension(width, height));
    field.setOpaque(false);
    field.setBorder(BorderFactory.createEmptyBorder());
    field.setForeground(Theme.TEXT);
    field.setCaretColor(Theme.GOLD);
    field.setFont(Theme.font(Font.PLAIN, 14f));
    field.putClientProperty("placeholder", placeholder);
    wrap.add(field, BorderLayout.CENTER);
    wrap.add(Theme.iconLabel(Theme.Icon.SEARCH, 19, Theme.TEXT_MUTED), BorderLayout.EAST);
    return wrap;
  }

  static JTextField placeholderField(String text) {
    return new JTextField(text) {
      @Override
      protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Object ph = getClientProperty("placeholder");
        if (ph != null && getText().isEmpty() && !isFocusOwner()) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setColor(Theme.TEXT_MUTED);
          g2.setFont(getFont());
          FontMetrics fm = g2.getFontMetrics();
          g2.drawString(I18n.display(String.valueOf(ph)), getInsets().left + 1, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
          g2.dispose();
        }
      }
    };
  }

  /** Bold row header with optional "See All >". */
  JComponent rowHeader(String title, Runnable seeAll) {
    return rowHeader(title, seeAll, 20f);
  }

  /** Row header with a custom title size (Home's large "Continue watching"). */
  JComponent rowHeader(String title, Runnable seeAll, float size) {
    JPanel p = new JPanel(new BorderLayout());
    p.setOpaque(false);
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    p.setBorder(Theme.pad(0, SIDE_PAD, 12, SIDE_PAD));
    JLabel t = new JLabel(Theme.plain(title));
    t.setFont(Theme.font(size > 20f ? Font.PLAIN : Font.BOLD, size));
    t.setForeground(Theme.TEXT);
    p.add(t, BorderLayout.WEST);
    if (seeAll != null) {
      JLabel more = new JLabel("See All");
      more.setFont(Theme.font(size > 20f ? Font.PLAIN : Font.BOLD, size > 20f ? 17f : 13f));
      more.setForeground(Theme.TEXT_MUTED);
      more.setIcon(Theme.icon(Theme.Icon.CHEVRON_RIGHT, size > 20f ? 18 : 14, null));
      more.setHorizontalTextPosition(SwingConstants.LEFT);
      more.setIconTextGap(4);
      more.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      more.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { more.setForeground(Theme.TEXT); }
        @Override public void mouseExited(MouseEvent e) { more.setForeground(Theme.TEXT_MUTED); }
        @Override public void mouseClicked(MouseEvent e) { seeAll.run(); }
      });
      p.add(more, BorderLayout.EAST);
    }
    p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
    return p;
  }

  /** Large page title + muted subtitle. */
  JPanel pageTitle(String title, String subtitle) {
    JPanel p = new JPanel();
    p.setOpaque(false);
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel t = new JLabel(Theme.plain(title));
    t.setFont(Theme.font(Font.BOLD, 30f));
    t.setForeground(Theme.TEXT);
    p.add(t);
    if (subtitle != null && !subtitle.isEmpty()) {
      p.add(Box.createVerticalStrut(4));
      JLabel s = new JLabel(Theme.plain(subtitle));
      s.setFont(Theme.font(Font.PLAIN, 14f));
      s.setForeground(Theme.TEXT_MUTED);
      p.add(s);
    }
    return p;
  }

  /** Kept for compatibility with older call sites. */
  private JPanel sectionHeader(String title, String subtitle) {
    return pageTitle(title, subtitle);
  }

  JLabel sectionLabel(String text) {
    JLabel l = new JLabel(text.toUpperCase(Locale.ROOT));
    l.setFont(Theme.tracked(Font.BOLD, 12f, 0.12f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(0, 6, 0, 0));
    return l;
  }

  /**
   * Horizontal row scroller: no visible scrollbar, plain wheel scrolls the page, shift+wheel scrolls
   * sideways, and round prev/next arrows appear on hover.
   */
  JComponent horizontalScroller(JComponent row, int height0) {
    int height = Theme.s(height0);
    JScrollPane sp = Theme.modernScroll(row, true);
    sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    sp.setWheelScrollingEnabled(false);
    // modernScroll's own wheel glide slid the row sideways while the wheel was scrolling the page.
    for (java.awt.event.MouseWheelListener l : sp.getMouseWheelListeners()) sp.removeMouseWheelListener(l);
    JViewport vp = sp.getViewport();
    vp.putClientProperty("cs.row", row); // RemoteNav slides it under the focused card in the TV UI
    java.util.function.IntConsumer scrollBy = dx -> {
      Point p = Theme.scrollTarget(vp);
      Theme.animateViewport(vp, new Point(p.x + dx, p.y));
    };
    sp.addMouseWheelListener(e -> {
      if (e.isShiftDown()) {
        scrollBy.accept(e.getWheelRotation() * 80);
      } else {
        Container outer = SwingUtilities.getAncestorOfClass(JScrollPane.class, sp.getParent());
        if (outer != null) outer.dispatchEvent(SwingUtilities.convertMouseEvent(sp, e, outer));
      }
    });
    Theme.CircleIconButton prev = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT, "Scroll left", 44);
    Theme.CircleIconButton next = new Theme.CircleIconButton(Theme.Icon.CHEVRON_RIGHT, "Scroll right", 44);
    prev.setVisible(false);
    next.setVisible(false);
    prev.addActionListener(e -> scrollBy.accept(-(int) (vp.getWidth() * 0.8)));
    next.addActionListener(e -> scrollBy.accept((int) (vp.getWidth() * 0.8)));

    JPanel wrap = new JPanel(null) {
      @Override public boolean isOptimizedDrawingEnabled() { return false; }
      @Override public void doLayout() {
        int w = getWidth();
        int h = getHeight();
        sp.setBounds(0, 0, w, h);
        int by = Math.min(h - 44, Math.max(0, (row.getComponentCount() > 0 ? row.getComponent(0).getHeight() : h) / 2 - 22));
        prev.setBounds(10, by, 44, 44);
        next.setBounds(w - 54, by, 44, 44);
      }
    };
    wrap.setOpaque(false);
    wrap.add(prev);
    wrap.add(next);
    wrap.add(sp);
    MouseAdapter hover = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) {
        if (RemoteNav.synthetic()) return; // the arrows are for the mouse
        boolean scrollable = row.getPreferredSize().width > vp.getWidth();
        prev.setVisible(scrollable);
        next.setVisible(scrollable);
      }
      @Override public void mouseExited(MouseEvent e) {
        Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), wrap);
        if (!new Rectangle(0, 0, wrap.getWidth(), wrap.getHeight()).contains(p)) {
          prev.setVisible(false);
          next.setVisible(false);
        }
      }
    };
    wrap.addMouseListener(hover);
    sp.addMouseListener(hover);
    row.addMouseListener(hover);
    for (Component c : row.getComponents()) c.addMouseListener(hover);
    prev.addMouseListener(hover);
    next.addMouseListener(hover);
    wrap.setPreferredSize(new Dimension(0, height));
    wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, height));
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    return wrap;
  }

  // =========================================================================
  // 1. PROFILE GATE ("Choose a profile")
  // =========================================================================

  private String activeLoginBgId() {
    return LoginBackdrops.resolveId(prefs.getProperty("ui.loginBg", LoginBackdrops.DEFAULT_ID));
  }

  private void chooseProfile() {
    shellShowing = false;
    refreshGlobalMenu();
    if (activePlayer != null) {
      activePlayer.stop();
      activePlayer = null;
    }
    List<String> currentProfiles = profiles();
    String bgId = activeLoginBgId();

    // Theme-aware minimalist geometric profile screen background (Astro & Cinema, Sci-Fi, Comic)
    JPanel root = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        LoginBackdrops.paint(g2, bgId, getWidth(), getHeight());
        g2.dispose();
      }
    };
    root.setBorder(Theme.pad(32, 48, 40, 48));

    JPanel north = new JPanel(new BorderLayout());
    north.setOpaque(false);
    JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    brand.setOpaque(false);
    Image themedLogo = activeAppLogo();
    ImageIcon logoIcon = scaledIcon(themedLogo, 38, 38);
    if (logoIcon != null) brand.add(new JLabel(logoIcon));
    JLabel wordmark = new JLabel("CosmiStream");
    wordmark.setFont(Theme.font(Font.BOLD, 19f));
    wordmark.setForeground(Theme.TEXT);
    brand.add(wordmark);
    north.add(brand, BorderLayout.WEST);

    Theme.CircleIconButton editBtn = new Theme.CircleIconButton(
        manageProfilesMode ? Theme.Icon.CHECK : Theme.Icon.EDIT,
        manageProfilesMode ? "Done editing" : "Edit profiles", 44);
    editBtn.setActive(manageProfilesMode);
    editBtn.addActionListener(e -> {
      manageProfilesMode = !manageProfilesMode;
      chooseProfile();
    });
    JPanel editWrap = new JPanel(new GridBagLayout());
    editWrap.setOpaque(false);
    editWrap.add(editBtn);
    north.add(editWrap, BorderLayout.EAST);

    JPanel centerStack = new JPanel();
    centerStack.setOpaque(false);
    centerStack.setLayout(new BoxLayout(centerStack, BoxLayout.Y_AXIS));

    JLabel heading = new JLabel(manageProfilesMode ? "Edit profiles" : "Choose a profile");
    heading.setFont(Theme.font(Font.BOLD, 36f));
    heading.setForeground(Theme.TEXT);
    heading.setAlignmentX(Component.CENTER_ALIGNMENT);
    centerStack.add(heading);
    centerStack.add(Box.createVerticalStrut(8));
    JLabel hint = new JLabel(manageProfilesMode ? "Select a profile to rename or remove it" : "Pick who's watching on this device");
    hint.setFont(Theme.font(Font.PLAIN, 15f));
    hint.setForeground(Theme.TEXT_MUTED);
    hint.setAlignmentX(Component.CENTER_ALIGNMENT);
    centerStack.add(hint);
    centerStack.add(Box.createVerticalStrut(44));

    JPanel avatarRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 30, 0));
    avatarRow.setOpaque(false);
    for (String name : currentProfiles) {
      avatarRow.add(circularProfileItem(name, profileColor(name), false, () -> {
        if (manageProfilesMode) {
          manageSingleProfile(name, currentProfiles);
        } else {
          profile = name;
          showShell();
        }
      }));
    }
    avatarRow.add(circularProfileItem("Add Profile", Theme.SURFACE_ALT, true, () -> promptAddProfile(this::chooseProfile)));
    centerStack.add(avatarRow);
    centerStack.add(Box.createVerticalStrut(60));

    JPanel centerWrap = new JPanel(new GridBagLayout());
    centerWrap.setOpaque(false);
    centerWrap.add(centerStack);

    JLabel foot = new JLabel("Profiles are stored locally on this device", SwingConstants.CENTER);
    foot.setFont(Theme.font(Font.PLAIN, 12.5f));
    foot.setForeground(Theme.TEXT_DIM);

    root.add(north, BorderLayout.NORTH);
    root.add(centerWrap, BorderLayout.CENTER);
    root.add(foot, BorderLayout.SOUTH);

    frame.setContentPane(root);
    frame.revalidate();
    frame.repaint();
  }

  // =========================================================================
  // PROFILE CUSTOMIZER (photo, name, fallback colour)
  // =========================================================================

  private static final Path AVATARS_DIR = CONFIG_DIR.resolve("avatars");
  private static final Color[] PROFILE_SWATCHES = {
      new Color(0xF0B44C), new Color(0xE2725B), new Color(0xD9487A), new Color(0x9B6BF2),
      new Color(0x7C9CFF), new Color(0x3FB6D9), new Color(0x3FBF8F), new Color(0x8C94A8)
  };
  private final Map<String, java.util.Optional<BufferedImage>> avatarCache = new java.util.HashMap<>();

  /** Avatar file for a profile: sanitized lowercase name plus a short hash so similar names never collide. */
  private static Path avatarFileFor(String name) {
    String lower = name.toLowerCase(Locale.ROOT);
    String safe = lower.replaceAll("[^a-z0-9._-]+", "_");
    if (safe.length() > 40) safe = safe.substring(0, 40);
    return AVATARS_DIR.resolve(safe + "-" + Integer.toHexString(lower.hashCode()) + ".png");
  }

  private BufferedImage avatarImage(String name) {
    return avatarCache.computeIfAbsent(name.toLowerCase(Locale.ROOT), k -> {
      Path f = avatarFileFor(name);
      if (Files.exists(f)) {
        try {
          return java.util.Optional.ofNullable(ImageIO.read(f.toFile()));
        } catch (IOException ignored) {}
      }
      return java.util.Optional.empty();
    }).orElse(null);
  }

  private static String colorKey(String name) {
    return "profile." + name + ".color";
  }

  private static String themeKey(String name) {
    return "profile." + name + ".theme";
  }

  /** Each profile has its own theme ("ui.theme" is the last one used: for the profile chooser and backups). */
  private void useProfileTheme() {
    String id = prefs.getProperty(themeKey(profile));
    if (id != null && !id.equals(Theme.active().id())) Theme.selectById(id);
    String now = Theme.active().id();
    Theme.setProfileAccent(profileAccent(profile));
    if (now.equals(id) && now.equals(prefs.getProperty("ui.theme"))) return;
    prefs.setProperty(themeKey(profile), now);
    prefs.setProperty("ui.theme", now);
    savePrefs();
  }

  /** A theme picked for the active profile; its accent replaces the profile's colour (the last choice wins). */
  private void saveThemeChoice(String id) {
    prefs.setProperty("ui.theme", id);
    prefs.setProperty(themeKey(profile), id);
    prefs.setProperty(themeAccentKey(profile), "true");
  }

  /** Set while the profile uses the theme's own accent: a theme was picked after the profile's colour. */
  private static String themeAccentKey(String name) {
    return "profile." + name + ".themeAccent";
  }

  /** The accent colour chosen for a profile, or null to use the theme's. */
  private Color profileAccent(String name) {
    String hex = prefs.getProperty(colorKey(name), "");
    if (!hex.matches("^#[0-9A-Fa-f]{6}$") || "true".equals(prefs.getProperty(themeAccentKey(name)))) return null;
    return Color.decode(hex);
  }

  /** Fallback avatar colour: user-chosen swatch, otherwise derived from the name. */
  private Color profileColor(String name) {
    String hex = prefs.getProperty(colorKey(name), "");
    if (hex.matches("^#[0-9A-Fa-f]{6}$")) return Color.decode(hex);
    return avatarColorFor(name);
  }

  /** Paints a profile avatar (photo when present, else coloured initial) clipped to {@code shape}. */
  private static void paintAvatarContent(Graphics2D g2, String name, BufferedImage photo, Color base, Shape shape, float fontSize) {
    Rectangle b = shape.getBounds();
    Graphics2D c = (Graphics2D) g2.create();
    Theme.enableAA(c);
    c.clip(shape);
    if (photo != null) {
      c.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      c.drawImage(photo, b.x, b.y, b.width, b.height, null);
    } else {
      c.setPaint(new GradientPaint(b.x, b.y, Theme.blend(base, Color.WHITE, 0.24f), b.x + b.width, b.y + b.height, Theme.blend(base, Color.BLACK, 0.32f)));
      c.fill(shape);
      c.setColor(Color.WHITE);
      c.setFont(Theme.font(Font.BOLD, fontSize));
      String ch = name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
      FontMetrics fm = c.getFontMetrics();
      c.drawString(ch, b.x + (b.width - fm.stringWidth(ch)) / 2f, b.y + (b.height + fm.getAscent() - fm.getDescent()) / 2f);
    }
    c.dispose();
  }

  /** Centre-crops to a square and scales to 256x256 with progressive bicubic steps. */
  private static BufferedImage squareAvatar(BufferedImage src) {
    int side = Math.min(src.getWidth(), src.getHeight());
    BufferedImage cur = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = cur.createGraphics();
    g.drawImage(src, -(src.getWidth() - side) / 2, -(src.getHeight() - side) / 2, null);
    g.dispose();
    int target = 256;
    int size = side;
    while (size > target) {
      size = Math.max(target, size / 2);
      cur = scaleTo(cur, size);
    }
    if (size < target) cur = scaleTo(cur, target);
    return cur;
  }

  private static BufferedImage scaleTo(BufferedImage src, int size) {
    BufferedImage dst = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = dst.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.drawImage(src, 0, 0, size, size, null);
    g.dispose();
    return dst;
  }

  /** Returns an error message, or null when {@code name} is a valid new name for {@code original}. */
  private String validateProfileName(String raw, String original) {
    if (raw == null) return "Please enter a name.";
    if (raw.chars().anyMatch(ch -> Character.isISOControl(ch) || ch == '/' || ch == '\\')) {
      return "Names cannot contain slashes or control characters.";
    }
    String name = sanitizeProfileName(raw);
    if (name.isEmpty()) return "Please enter a name.";
    if (name.length() > 32) return "Names can be at most 32 characters.";
    for (String other : profiles()) {
      if (other.equalsIgnoreCase(name) && (original == null || !other.equalsIgnoreCase(original))) {
        return "A profile named \"" + name + "\" already exists.";
      }
    }
    return null;
  }

  /** Quits as the player's Back would leave it: position, watched mark, scrobble and volume are saved first. */
  private void quitApp() {
    try {
      if (activePlayer != null) activePlayer.stop(); // stays set: its page isn't built again on the way out
    } catch (RuntimeException ex) {
      System.err.println("Closing the player failed: " + ex);
    }
    frame.dispose();
    SwingUtilities.invokeLater(() -> { // after what the player just queued
      localMedia.flush();
      System.exit(0);
    });
  }

  /** The player on screen, if any. */
  PlayerOverlay activePlayer() { return activePlayer; }

  /** Renames every profile-scoped preference key ("profile.<name>.*"). */
  private void migrateProfilePrefs(String oldName, String newName) {
    String prefix = "profile." + oldName + ".";
    for (String key : new ArrayList<>(prefs.stringPropertyNames())) {
      // Profile setting names never contain '.', so "profile.Al.x.color" belongs to "Al.x", not "Al".
      if (key.startsWith(prefix) && key.indexOf('.', prefix.length()) < 0) {
        String v = prefs.getProperty(key);
        prefs.remove(key);
        if (newName != null) prefs.setProperty("profile." + newName + "." + key.substring(prefix.length()), v);
      }
    }
    // Per-profile lists keyed by the bare name (Continue watching, hidden Up next): move on rename, drop on
    // delete, so a later profile with the old name doesn't inherit them.
    for (String base : new String[]{"continue.", "upnext.hidden.", "lastsource.", "resumeat."}) {
      String v = prefs.getProperty(base + oldName);
      if (v == null) continue;
      prefs.remove(base + oldName);
      if (newName != null) prefs.setProperty(base + newName, v);
    }
    // Library / watch history / Trakt / tracker files follow the profile (deleted with it).
    String ok = profileFileKey(oldName), nk = newName == null ? null : profileFileKey(newName);
    for (Path[] f : new Path[][]{{libraryFileFor(oldName), newName == null ? null : libraryFileFor(newName)},
        {watchedFileFor(oldName), newName == null ? null : watchedFileFor(newName)},
        {CONFIG_DIR.resolve("trakt-" + ok + ".properties"), nk == null ? null : CONFIG_DIR.resolve("trakt-" + nk + ".properties")},
        {CONFIG_DIR.resolve("trakt_state-" + ok + ".json"), nk == null ? null : CONFIG_DIR.resolve("trakt_state-" + nk + ".json")},
        {CONFIG_DIR.resolve("trackers-" + ok + ".properties"), nk == null ? null : CONFIG_DIR.resolve("trackers-" + nk + ".properties")},
        {CONFIG_DIR.resolve("trackers_state-" + ok + ".json"), nk == null ? null : CONFIG_DIR.resolve("trackers_state-" + nk + ".json")},
        {CONFIG_DIR.resolve("radio-" + ok + ".json"), nk == null ? null : CONFIG_DIR.resolve("radio-" + nk + ".json")},
        {CONFIG_DIR.resolve("freesites-" + ok + ".json"), nk == null ? null : CONFIG_DIR.resolve("freesites-" + nk + ".json")}}) {
      try {
        if (!Files.exists(f[0])) continue;
        if (f[1] == null) Files.delete(f[0]);
        else Files.move(f[0], f[1], java.nio.file.StandardCopyOption.REPLACE_EXISTING);
      } catch (IOException ignored) {}
    }
    if (!ok.equals(nk)) {
      trakt.profileMoved(ok, nk);
      trackers.profileMoved(ok, nk);
    }
    localMedia.renameProfile(oldName, newName);
    if (oldName.equals(dataProfile)) dataProfile = newName; // the loaded sets now belong to the new name
  }

  /**
   * Opens the full-page Profile Studio for creating ({@code name == null}) or editing a profile.
   * Mounts inside {@code pageHost} when the shell is active, or directly in {@code frame} from the picker.
   */
  private void openProfileEditor(String name, Runnable afterChange) {
    if (quickLook != null) quickLook.hide();
    boolean inShell = pageHost != null && pageHost.isShowing();
    Runnable close = inShell
        ? () -> navigateTo(activePage)
        : this::chooseProfile;
    JComponent editor = buildProfileEditor(name, close, afterChange != null ? afterChange : close);
    editor.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
        KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "profileStudioBack");
    editor.getActionMap().put("profileStudioBack", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { close.run(); }
    });
    if (inShell) {
      putPage(editor, "ProfileStudio");
      detailsItemId = null;
      customPage = true;
      jellyfin.invalidate();
      pageCards.show(pageHost, "ProfileStudio");
      pageHost.revalidate();
      pageHost.repaint();
    } else {
      frame.setContentPane(editor);
      frame.revalidate();
      frame.repaint();
    }
  }

  /** Full-page Profile Studio (create when {@code name == null}, edit otherwise). */
  private JComponent buildProfileEditor(String name, Runnable close, Runnable afterChange) {
    final boolean isNew = (name == null || name.isBlank());
    final String initialName = isNew ? "" : name;
    final BufferedImage[] photo = {isNew ? null : avatarImage(name)};
    final boolean[] photoChanged = {false};
    final int[] picked = {-1};
    final Color[] color = {isNew ? PROFILE_SWATCHES[profiles().size() % PROFILE_SWATCHES.length] : profileColor(name)};
    final JTextField nameField = new JTextField(initialName);
    final String[] avatarTab = {"All"};

    JPanel root = new JPanel(new BorderLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setPaint(new RadialGradientPaint(
            getWidth() * 0.24f, getHeight() * 0.28f, Math.max(260f, getWidth() * 0.45f),
            new float[]{0f, 1f},
            new Color[]{Theme.alpha(color[0], Theme.isLight() ? 38 : 52), Theme.alpha(Theme.BG, 0)}));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
      }
    };
    root.setBorder(Theme.pad(TOP_INSET, SIDE_PAD, 28, SIDE_PAD));

    // Top bar: Back + page title + subtitle
    JPanel topBar = new JPanel(new BorderLayout(16, 0));
    topBar.setOpaque(false);
    topBar.setBorder(Theme.pad(0, 0, 18, 0));
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back (Esc)", 42);
    backBtn.addActionListener(e -> close.run());
    JPanel backWrap = new JPanel(new GridBagLayout());
    backWrap.setOpaque(false);
    backWrap.add(backBtn);
    topBar.add(backWrap, BorderLayout.WEST);

    JPanel headingStack = new JPanel();
    headingStack.setOpaque(false);
    headingStack.setLayout(new BoxLayout(headingStack, BoxLayout.Y_AXIS));
    JLabel pageTitle = new JLabel(isNew ? I18n.t("Create Profile") : I18n.t("Edit profile"));
    pageTitle.setFont(Theme.tracked(Font.BOLD, 30f, -0.01f));
    pageTitle.setForeground(Theme.TEXT);
    JLabel pageSub = new JLabel(isNew
        ? "Personalize a local profile with its own library, watch history and avatar"
        : "Customize your profile identity, avatar picture and accent colour");
    pageSub.setFont(Theme.font(Font.PLAIN, 14f));
    pageSub.setForeground(Theme.TEXT_MUTED);
    headingStack.add(pageTitle);
    headingStack.add(Box.createVerticalStrut(3));
    headingStack.add(pageSub);
    topBar.add(headingStack, BorderLayout.CENTER);
    root.add(topBar, BorderLayout.NORTH);

    // ---- LEFT COLUMN: Live Profile Identity Card ----
    Theme.RoundedPanel previewCard = new Theme.RoundedPanel(26, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    previewCard.setLayout(new BoxLayout(previewCard, BoxLayout.Y_AXIS));
    previewCard.setBorder(Theme.pad(28, 26, 26, 26));
    previewCard.setPreferredSize(Theme.dim(320, 520));

    JComponent livePreview = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth(), h = getHeight();
        int d = Theme.s(156);
        int ax = (w - d) / 2;
        int ay = (h - d) / 2;
        // Ambient colour halo
        g2.setPaint(new RadialGradientPaint(w / 2f, h / 2f, d * 0.72f,
            new float[]{0f, 0.65f, 1f},
            new Color[]{Theme.alpha(color[0], 95), Theme.alpha(color[0], 25), new Color(0, 0, 0, 0)}));
        g2.fillOval(0, 0, w, h);
        Shape sq = new RoundRectangle2D.Float(ax, ay, d, d, 62, 62);
        String n = nameField.getText().trim();
        paintAvatarContent(g2, n.isEmpty() ? (isNew ? "?" : name) : n, photo[0], color[0], sq, 62f);
        g2.setColor(Theme.alpha(Color.WHITE, 65));
        g2.setStroke(new BasicStroke(2f));
        g2.draw(sq);
        g2.dispose();
      }
    };
    livePreview.setPreferredSize(Theme.dim(210, 194));
    livePreview.setMaximumSize(Theme.dim(260, 194));
    livePreview.setAlignmentX(Component.CENTER_ALIGNMENT);
    previewCard.add(livePreview);

    JLabel liveNameLbl = new JLabel(isNew ? "New Profile" : name);
    liveNameLbl.putClientProperty("html.disable", Boolean.TRUE);
    liveNameLbl.setFont(Theme.font(Font.BOLD, 22f));
    liveNameLbl.setForeground(Theme.TEXT);
    liveNameLbl.setAlignmentX(Component.CENTER_ALIGNMENT);
    previewCard.add(Box.createVerticalStrut(6));
    previewCard.add(liveNameLbl);

    // Live mini header pill preview
    JComponent miniChip = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        String n = nameField.getText().trim();
        String label = n.isEmpty() ? (isNew ? "New Profile" : name) : n;
        g2.setFont(Theme.font(Font.BOLD, 12.5f));
        FontMetrics fm = g2.getFontMetrics();
        String shown = ellipsize(label, fm, getWidth() - 56);
        int pw = Math.min(getWidth() - 8, fm.stringWidth(shown) + 48);
        int ph = 34;
        int px = (getWidth() - pw) / 2;
        int py = (getHeight() - ph) / 2;
        g2.setColor(Theme.SURFACE_ALT);
        g2.fillRoundRect(px, py, pw, ph, ph, ph);
        g2.setColor(Theme.BORDER);
        g2.drawRoundRect(px, py, pw - 1, ph - 1, ph, ph);
        Shape av = new RoundRectangle2D.Float(px + 5, py + 5, 24, 24, 10, 10);
        paintAvatarContent(g2, shown, photo[0], color[0], av, 12f);
        g2.setColor(Theme.TEXT);
        g2.drawString(shown, px + 36, py + (ph + fm.getAscent() - fm.getDescent()) / 2f);
        g2.dispose();
      }
    };
    miniChip.setPreferredSize(Theme.dim(240, 44));
    miniChip.setMaximumSize(Theme.dim(260, 44));
    miniChip.setAlignmentX(Component.CENTER_ALIGNMENT);
    previewCard.add(Box.createVerticalStrut(10));
    previewCard.add(miniChip);
    previewCard.add(Box.createVerticalStrut(20));

    Theme.PillButton chooseBtn = new Theme.PillButton("Upload Photo…", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLUS);
    Theme.PillButton randomBtn = new Theme.PillButton("Randomize", Theme.PillButton.Style.GLASS).compact().withIcon(Theme.Icon.SPARKLE);
    Theme.PillButton removeBtn = new Theme.PillButton("Remove Photo", Theme.PillButton.Style.OUTLINE).compact();
    removeBtn.setEnabled(photo[0] != null);
    for (Theme.PillButton b : new Theme.PillButton[]{chooseBtn, randomBtn, removeBtn}) {
      b.setAlignmentX(Component.CENTER_ALIGNMENT);
      b.setMaximumSize(new Dimension(Theme.s(240), Theme.s(40)));
    }
    previewCard.add(chooseBtn);
    previewCard.add(Box.createVerticalStrut(10));
    previewCard.add(randomBtn);
    previewCard.add(Box.createVerticalStrut(10));
    previewCard.add(removeBtn);
    previewCard.add(Box.createVerticalStrut(18));

    JLabel localHint = new JLabel("<html><center>Stored privately on this device.<br>Pick a built-in illustration, upload<br>a photo, or use your initial.</center></html>", SwingConstants.CENTER);
    localHint.setFont(Theme.font(Font.PLAIN, 12f));
    localHint.setForeground(Theme.TEXT_MUTED);
    localHint.setAlignmentX(Component.CENTER_ALIGNMENT);
    previewCard.add(localHint);
    previewCard.add(Box.createVerticalGlue());

    // ---- RIGHT COLUMN: Name, Built-in Avatar Gallery, Colour Swatches ----
    JPanel rightCol = new JPanel();
    rightCol.setOpaque(false);
    rightCol.setLayout(new BoxLayout(rightCol, BoxLayout.Y_AXIS));

    // Card 1: Profile Name
    Theme.RoundedPanel nameCard = new Theme.RoundedPanel(22, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    nameCard.setLayout(new BoxLayout(nameCard, BoxLayout.Y_AXIS));
    nameCard.setBorder(Theme.pad(18, 22, 16, 22));
    nameCard.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel nameHead = new JPanel(new BorderLayout());
    nameHead.setOpaque(false);
    nameHead.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel nameTitle = new JLabel("Profile Name");
    nameTitle.setFont(Theme.font(Font.BOLD, 15.5f));
    nameTitle.setForeground(Theme.TEXT);
    JLabel charCount = new JLabel(initialName.length() + " / 32");
    charCount.setFont(Theme.font(Font.BOLD, 12f));
    charCount.setForeground(Theme.TEXT_MUTED);
    nameHead.add(nameTitle, BorderLayout.WEST);
    nameHead.add(charCount, BorderLayout.EAST);
    nameHead.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(24)));
    nameCard.add(nameHead);
    nameCard.add(Box.createVerticalStrut(10));

    Theme.RoundedPanel nameWrap = new Theme.RoundedPanel(14, Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.BORDER);
    nameWrap.setLayout(new BorderLayout());
    nameWrap.setBorder(Theme.pad(11, 16, 11, 16));
    nameWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    nameWrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(48)));
    nameField.setOpaque(false);
    nameField.setBorder(BorderFactory.createEmptyBorder());
    nameField.setForeground(Theme.TEXT);
    nameField.setCaretColor(Theme.GOLD);
    nameField.setFont(Theme.font(Font.BOLD, 16f));
    nameWrap.add(nameField, BorderLayout.CENTER);
    nameCard.add(nameWrap);

    JLabel error = new JLabel(" ");
    error.setFont(Theme.font(Font.PLAIN, 12.5f));
    error.setForeground(Theme.DANGER);
    error.setAlignmentX(Component.LEFT_ALIGNMENT);
    error.setBorder(Theme.pad(6, 4, 0, 0));
    nameCard.add(error);
    nameCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, nameCard.getPreferredSize().height + 8));
    rightCol.add(nameCard);
    rightCol.add(Box.createVerticalStrut(16));

    // Card 2: Avatar Gallery with Category Filter Tabs
    Theme.RoundedPanel galleryCard = new Theme.RoundedPanel(22, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    galleryCard.setLayout(new BoxLayout(galleryCard, BoxLayout.Y_AXIS));
    galleryCard.setBorder(Theme.pad(18, 22, 18, 22));
    galleryCard.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel galHead = new JPanel(new BorderLayout(12, 0));
    galHead.setOpaque(false);
    galHead.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel galTitle = new JLabel("Built-in Avatars");
    galTitle.setFont(Theme.font(Font.BOLD, 15.5f));
    galTitle.setForeground(Theme.TEXT);
    galHead.add(galTitle, BorderLayout.WEST);

    JPanel galTabs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    galTabs.setOpaque(false);
    List<Theme.ChipButton> tabBtns = new ArrayList<>();
    JPanel avatarGridHost = new JPanel(new BorderLayout());
    avatarGridHost.setOpaque(false);
    avatarGridHost.setAlignmentX(Component.LEFT_ALIGNMENT);

    Runnable refreshAllPreviews = () -> {
      livePreview.repaint();
      miniChip.repaint();
      root.repaint();
    };

    Runnable[] rebuildGalleryRef = new Runnable[1];
    rebuildGalleryRef[0] = () -> {
      int start = 0, end = BuiltInAvatars.NAMES.length;
      if ("Cinema".equals(avatarTab[0])) { start = BuiltInAvatars.CINEMA_START; end = BuiltInAvatars.NAMES.length; }
      else if ("Cosmic".equals(avatarTab[0])) { start = 0; end = BuiltInAvatars.CINEMA_START; }

      JPanel grid = new JPanel(new GridLayout(0, 6, Theme.s(12), Theme.s(12)));
      grid.setOpaque(false);
      grid.setBorder(Theme.pad(6, 2, 6, 8));
      for (int i = start; i < end; i++) {
        final int idx = i;
        BufferedImage art = BuiltInAvatars.render(i);
        final boolean[] hov = {false};
        JComponent tile = new JComponent() {
          @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.enableAA(g2);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth();
            int d = Theme.s(62);
            int x = (w - d) / 2;
            int y = 4;
            Shape c = new Ellipse2D.Double(x, y, d, d);
            Graphics2D a = (Graphics2D) g2.create();
            a.clip(c);
            a.drawImage(art, x, y, d, d, null);
            a.dispose();
            boolean sel = picked[0] == idx;
            if (sel) {
              g2.setColor(Theme.GOLD);
              g2.setStroke(new BasicStroke(3f));
              g2.draw(new Ellipse2D.Double(x - 1.5, y - 1.5, d + 3, d + 3));
              g2.fillOval(x + d - 16, y + d - 16, 18, 18);
              Theme.drawIcon(g2, Theme.Icon.CHECK, x + d - 13, y + d - 13, 12, Color.BLACK);
            } else if (hov[0]) {
              g2.setColor(Theme.alpha(Theme.TEXT, 180));
              g2.setStroke(new BasicStroke(2f));
              g2.draw(new Ellipse2D.Double(x - 1, y - 1, d + 2, d + 2));
            }
            g2.setFont(Theme.font(sel ? Font.BOLD : Font.PLAIN, 11f));
            FontMetrics fm = g2.getFontMetrics();
            String lbl = ellipsize(BuiltInAvatars.NAMES[idx], fm, w - 2);
            g2.setColor(sel ? Theme.GOLD : Theme.TEXT_MUTED);
            g2.drawString(lbl, (w - fm.stringWidth(lbl)) / 2f, y + d + 16);
            g2.dispose();
          }
        };
        tile.setPreferredSize(Theme.dim(78, 88));
        tile.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        tile.setToolTipText(BuiltInAvatars.NAMES[i]);
        tile.addMouseListener(new MouseAdapter() {
          @Override public void mouseEntered(MouseEvent e) { hov[0] = true; tile.repaint(); }
          @Override public void mouseExited(MouseEvent e) { hov[0] = false; tile.repaint(); }
          @Override public void mouseClicked(MouseEvent e) {
            picked[0] = idx;
            photo[0] = art;
            photoChanged[0] = true;
            removeBtn.setEnabled(true);
            avatarGridHost.repaint();
            refreshAllPreviews.run();
          }
        });
        grid.add(tile);
      }
      JScrollPane sp = Theme.modernScroll(grid, false);
      sp.setPreferredSize(Theme.dim(560, 210));
      avatarGridHost.removeAll();
      avatarGridHost.add(sp, BorderLayout.CENTER);
      avatarGridHost.revalidate();
      avatarGridHost.repaint();
    };

    for (String tab : new String[]{"All", "Cinema", "Cosmic"}) {
      Theme.ChipButton tb = new Theme.ChipButton(tab, "All".equals(tab));
      tb.addActionListener(e -> {
        avatarTab[0] = tab;
        for (Theme.ChipButton b : tabBtns) b.setActive(b == tb);
        rebuildGalleryRef[0].run();
      });
      tabBtns.add(tb);
      galTabs.add(tb);
    }
    galHead.add(galTabs, BorderLayout.EAST);
    galHead.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(38)));
    galleryCard.add(galHead);
    galleryCard.add(Box.createVerticalStrut(10));
    galleryCard.add(avatarGridHost);
    rebuildGalleryRef[0].run();
    rightCol.add(galleryCard);
    rightCol.add(Box.createVerticalStrut(16));

    // Card 3: Accent Colour Swatches + Custom Color Picker
    Theme.RoundedPanel colorCard = new Theme.RoundedPanel(22, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    colorCard.setLayout(new BoxLayout(colorCard, BoxLayout.Y_AXIS));
    colorCard.setBorder(Theme.pad(18, 22, 18, 22));
    colorCard.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel colorHead = new JPanel(new BorderLayout());
    colorHead.setOpaque(false);
    colorHead.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel colorTitle = new JLabel("Accent Colour");
    colorTitle.setFont(Theme.font(Font.BOLD, 15.5f));
    colorTitle.setForeground(Theme.TEXT);
    JLabel colorHexLbl = new JLabel(Theme.toHex(color[0]));
    colorHexLbl.setFont(Theme.font(Font.BOLD, 12.5f));
    colorHexLbl.setForeground(Theme.TEXT_MUTED);
    colorHead.add(colorTitle, BorderLayout.WEST);
    colorHead.add(colorHexLbl, BorderLayout.EAST);
    colorHead.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(24)));
    colorCard.add(colorHead);
    colorCard.add(Box.createVerticalStrut(12));

    JPanel swatches = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 6));
    swatches.setOpaque(false);
    swatches.setBorder(Theme.pad(0, -10, 0, 0));
    swatches.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (Color sw : PROFILE_SWATCHES) {
      JComponent chip = new JComponent() {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          boolean sel = sw.getRGB() == color[0].getRGB();
          g2.setPaint(new GradientPaint(0, 0, Theme.blend(sw, Color.WHITE, 0.2f), 40, 40, Theme.blend(sw, Color.BLACK, 0.25f)));
          g2.fill(new RoundRectangle2D.Float(4, 4, 32, 32, 14, 14));
          if (sel) {
            g2.setColor(Theme.TEXT);
            g2.setStroke(new BasicStroke(2.2f));
            g2.draw(new RoundRectangle2D.Float(1, 1, 38, 38, 17, 17));
            Theme.drawIcon(g2, Theme.Icon.CHECK, 12, 12, 16, Color.WHITE);
          }
          g2.dispose();
        }
      };
      chip.setPreferredSize(Theme.dim(40, 40));
      chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      chip.setToolTipText(Theme.toHex(sw));
      chip.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          color[0] = sw;
          colorHexLbl.setText(Theme.toHex(sw));
          swatches.repaint();
          refreshAllPreviews.run();
        }
      });
      swatches.add(chip);
    }
    // Custom colour picker chip
    JComponent customSwatch = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(Theme.SURFACE_ALT);
        g2.fill(new RoundRectangle2D.Float(4, 4, 32, 32, 14, 14));
        g2.setColor(Theme.BORDER_STRONG);
        g2.draw(new RoundRectangle2D.Float(4, 4, 32, 32, 14, 14));
        Theme.drawIcon(g2, Theme.Icon.PALETTE, 11, 11, 18, Theme.TEXT);
        g2.dispose();
      }
    };
    customSwatch.setPreferredSize(Theme.dim(40, 40));
    customSwatch.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    customSwatch.setToolTipText("Pick any custom colour");
    customSwatch.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        Color pickedCol = JColorChooser.showDialog(root, "Pick Profile Colour", color[0]);
        if (pickedCol != null) {
          color[0] = pickedCol;
          colorHexLbl.setText(Theme.toHex(pickedCol));
          swatches.repaint();
          refreshAllPreviews.run();
        }
      }
    });
    swatches.add(customSwatch);
    colorCard.add(swatches);
    colorCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, colorCard.getPreferredSize().height + 8));
    rightCol.add(colorCard);

    // Wire actions
    chooseBtn.addActionListener(e -> {
      List<String> exts = new ArrayList<>();
      Set<String> readable = Set.of(ImageIO.getReaderFileSuffixes());
      for (String ext : List.of("png", "jpg", "jpeg", "gif", "bmp", "webp")) {
        if (readable.contains(ext)) exts.add(ext);
      }
      Path pickedFile = FilePicker.openFile(root, "Choose a profile photo", null,
          "Images (" + String.join(", ", exts) + ")", exts.toArray(new String[0]));
      if (pickedFile == null) return;
      try {
        BufferedImage img = ImageIO.read(pickedFile.toFile());
        if (img == null) { showError("That file could not be read as an image."); return; }
        photo[0] = squareAvatar(img);
        photoChanged[0] = true;
        picked[0] = -1;
        removeBtn.setEnabled(true);
        avatarGridHost.repaint();
        refreshAllPreviews.run();
      } catch (IOException ex) {
        showError("Could not read image:\n" + ex.getMessage());
      }
    });
    randomBtn.addActionListener(e -> {
      java.util.Random rnd = new java.util.Random();
      int idx = rnd.nextInt(BuiltInAvatars.NAMES.length);
      picked[0] = idx;
      photo[0] = BuiltInAvatars.render(idx);
      photoChanged[0] = true;
      color[0] = PROFILE_SWATCHES[rnd.nextInt(PROFILE_SWATCHES.length)];
      colorHexLbl.setText(Theme.toHex(color[0]));
      removeBtn.setEnabled(true);
      swatches.repaint();
      avatarGridHost.repaint();
      refreshAllPreviews.run();
    });
    removeBtn.addActionListener(e -> {
      photo[0] = null;
      photoChanged[0] = true;
      picked[0] = -1;
      removeBtn.setEnabled(false);
      avatarGridHost.repaint();
      refreshAllPreviews.run();
    });

    nameField.getDocument().addDocumentListener(new DocumentListener() {
      private void go() {
        String raw = nameField.getText();
        String trimmed = raw.trim();
        charCount.setText(trimmed.length() + " / 32");
        charCount.setForeground(trimmed.length() > 32 ? Theme.DANGER : Theme.TEXT_MUTED);
        liveNameLbl.setText(trimmed.isEmpty() ? (isNew ? "New Profile" : name) : trimmed);
        String err = trimmed.isEmpty() ? null : validateProfileName(raw, isNew ? null : name);
        error.setText(err == null ? " " : err);
        refreshAllPreviews.run();
      }
      @Override public void insertUpdate(DocumentEvent e) { go(); }
      @Override public void removeUpdate(DocumentEvent e) { go(); }
      @Override public void changedUpdate(DocumentEvent e) { go(); }
    });

    // Center two-column studio layout
    JPanel studio = new JPanel(new BorderLayout(24, 0));
    studio.setOpaque(false);
    JPanel leftWrap = new JPanel(new BorderLayout());
    leftWrap.setOpaque(false);
    leftWrap.add(previewCard, BorderLayout.NORTH);
    studio.add(leftWrap, BorderLayout.WEST);
    studio.add(rightCol, BorderLayout.CENTER);

    JPanel centerContainer = new JPanel(new GridBagLayout());
    centerContainer.setOpaque(false);
    GridBagConstraints gbc = new GridBagConstraints();
    gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 1.0; gbc.weighty = 1.0;
    gbc.anchor = GridBagConstraints.NORTH;
    gbc.fill = GridBagConstraints.HORIZONTAL;
    studio.setMaximumSize(new Dimension(Theme.s(1040), Integer.MAX_VALUE));
    centerContainer.add(studio, gbc);
    JScrollPane mainScroll = Theme.modernScroll(centerContainer, false);
    root.add(mainScroll, BorderLayout.CENTER);

    // Action Footer
    Runnable doSave = () -> {
      String err = validateProfileName(nameField.getText(), isNew ? null : name);
      if (err != null) { error.setText(err); nameField.requestFocusInWindow(); return; }
      String newName = sanitizeProfileName(nameField.getText());
      List<String> list = profiles();
      if (isNew) {
        list.add(newName);
      } else {
        int idx = list.indexOf(name);
        if (idx < 0) list.add(newName); else list.set(idx, newName);
      }
      if (!saveProfiles(list)) return;

      Path oldFile = isNew ? null : avatarFileFor(name);
      Path newFile = avatarFileFor(newName);
      try {
        Files.createDirectories(AVATARS_DIR);
        if (photoChanged[0]) {
          if (oldFile != null) Files.deleteIfExists(oldFile);
          if (photo[0] != null) ImageIO.write(photo[0], "png", newFile.toFile());
          else Files.deleteIfExists(newFile);
        } else if (oldFile != null && !oldFile.equals(newFile) && Files.exists(oldFile)) {
          Files.move(oldFile, newFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
      } catch (IOException ex) {
        showError("Could not save the profile photo:\n" + ex.getMessage());
      }
      if (!isNew) avatarCache.remove(name.toLowerCase(Locale.ROOT));
      avatarCache.remove(newName.toLowerCase(Locale.ROOT));
      // A newly chosen colour becomes the app's accent for this profile; saving only a name or photo changes nothing.
      boolean themeAccent = !isNew && color[0].getRGB() == profileColor(name).getRGB() && profileAccent(name) == null;
      if (!isNew && !newName.equals(name)) migrateProfilePrefs(name, newName);
      prefs.setProperty(colorKey(newName), Theme.toHex(color[0]));
      prefs.setProperty(themeAccentKey(newName), Boolean.toString(themeAccent));
      savePrefs();
      if (isNew || profile.equals(name)) profile = newName;
      afterChange.run();
    };
    nameField.addActionListener(e -> doSave.run());

    JPanel footer = new JPanel(new BorderLayout());
    footer.setOpaque(false);
    footer.setBorder(Theme.pad(16, 0, 0, 0));
    if (!isNew) {
      boolean lastProfile = profiles().size() <= 1;
      Theme.PillButton deleteBtn = new Theme.PillButton("Delete Profile", Theme.PillButton.Style.DANGER).compact();
      deleteBtn.setEnabled(!lastProfile);
      deleteBtn.setToolTipText(lastProfile ? "At least one profile must remain" : "Delete this profile");
      deleteBtn.addActionListener(e -> {
        if (!Dialogs.confirmLoss(root, "Delete profile",
            I18n.t("Its photo, colour, library, watch history, Continue watching and Trakt / tracker sign-ins will be removed from this device.")
                + "\n\n" + I18n.t("This can't be undone."), "Cancel", "Delete")) return;
        List<String> list = profiles();
        if (list.size() <= 1) return;
        list.removeIf(p -> p.equals(name));
        if (!saveProfiles(list)) return;
        try { Files.deleteIfExists(avatarFileFor(name)); } catch (IOException ignored) {}
        avatarCache.remove(name.toLowerCase(Locale.ROOT));
        migrateProfilePrefs(name, null);
        savePrefs();
        if (profile.equals(name)) profile = list.get(0);
        afterChange.run();
      });
      footer.add(deleteBtn, BorderLayout.WEST);
    }

    JPanel rightFoot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    rightFoot.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton(I18n.t("Cancel"), Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> close.run());
    Theme.PillButton save = new Theme.PillButton(isNew ? "Create Profile" : "Save Changes",
        Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.CHECK);
    save.addActionListener(e -> doSave.run());
    rightFoot.add(cancel);
    rightFoot.add(save);
    footer.add(rightFoot, BorderLayout.EAST);
    root.add(footer, BorderLayout.SOUTH);

    SwingUtilities.invokeLater(nameField::requestFocusInWindow);
    return root;
  }

  private void manageSingleProfile(String name, List<String> currentProfiles) {
    openProfileEditor(name, this::chooseProfile);
  }

  /** Profile tile: rounded-square ("squircle") avatar with the name below. */
  private JComponent circularProfileItem(String name, Color accent, boolean isAdd, Runnable onClick) {
    JPanel item = new JPanel();
    item.setOpaque(false);
    item.setLayout(new BoxLayout(item, BoxLayout.Y_AXIS));
    item.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    final boolean[] hovered = {false};
    int size = 136;
    JComponent circle = new JComponent() {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int pad = 5;
        int d = getWidth() - pad * 2;
        float arc = 56f;
        Shape sq = new RoundRectangle2D.Float(pad, pad, d, d, arc, arc);
        if (isAdd) {
          g2.setColor(hovered[0] ? Theme.SURFACE_ALT : Theme.alpha(Theme.SURFACE, 220));
          g2.fill(sq);
          g2.setColor(Theme.alpha(Theme.TEXT, hovered[0] ? 90 : 46));
          g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6f, 6f}, 0f));
          g2.draw(new RoundRectangle2D.Float(pad + 1, pad + 1, d - 2, d - 2, arc, arc));
          Theme.drawIcon(g2, Theme.Icon.PLUS, getWidth() / 2.0 - 18, getHeight() / 2.0 - 18, 36,
              hovered[0] ? Theme.TEXT : Theme.TEXT_MUTED);
        } else {
          BufferedImage photo = avatarImage(name);
          paintAvatarContent(g2, name, photo, accent, sq, 52f);
          if (photo == null) {
          // small orbit motif
          Graphics2D o = (Graphics2D) g2.create();
          o.clip(sq);
          o.setColor(new Color(255, 255, 255, 34));
          o.setStroke(new BasicStroke(2f));
          o.rotate(Math.toRadians(-18), getWidth() / 2.0, getHeight() / 2.0);
          o.draw(new Ellipse2D.Double(pad - 10, getHeight() * 0.42, d + 20, d * 0.34));
          o.dispose();
          }
          if (manageProfilesMode) {
            g2.setColor(new Color(0, 0, 0, 125));
            g2.fill(sq);
            Theme.drawIcon(g2, Theme.Icon.EDIT, getWidth() / 2.0 - 16, getHeight() / 2.0 - 16, 32, Color.WHITE);
          }
          if (hovered[0]) {
            g2.setColor(Theme.GOLD);
            g2.setStroke(new BasicStroke(2.6f));
            g2.draw(new RoundRectangle2D.Float(1.5f, 1.5f, getWidth() - 3f, getHeight() - 3f, arc + 8, arc + 8));
          }
        }
        g2.dispose();
      }
    };
    circle.setPreferredSize(new Dimension(size, size));
    circle.setMaximumSize(new Dimension(size, size));
    circle.setAlignmentX(Component.CENTER_ALIGNMENT);

    JLabel label = new JLabel(Theme.plain(name));
    label.setFont(Theme.font(Font.BOLD, 16f));
    label.setForeground(isAdd ? Theme.TEXT_MUTED : Theme.TEXT);
    label.setAlignmentX(Component.CENTER_ALIGNMENT);

    item.add(circle);
    item.add(Box.createVerticalStrut(14));
    item.add(label);

    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) {
        hovered[0] = true;
        label.setForeground(Theme.TEXT);
        circle.repaint();
      }
      @Override public void mouseExited(MouseEvent e) {
        hovered[0] = false;
        label.setForeground(isAdd ? Theme.TEXT_MUTED : Theme.TEXT);
        circle.repaint();
      }
      @Override public void mouseClicked(MouseEvent e) { onClick.run(); }
    };
    item.addMouseListener(ma);
    circle.addMouseListener(ma);
    return item;
  }

  // =========================================================================
  // 2. MAIN SHELL (icon rail + floating top bar)
  // =========================================================================

  private GlobalMenu globalMenu;
  private boolean shellShowing; // the main UI (not the profile picker or an editor) is in the window

  private boolean profileChosen; // a profile was opened in this session

  /**
   * The profile a menu item opens when the profile picker is showing: the one used last in this session, else the
   * only one; null when the picker has to ask (several profiles).
   */
  private String menuProfile() {
    List<String> names = profiles();
    if (profileChosen && names.contains(profile)) return profile;
    return names.size() == 1 ? names.get(0) : null;
  }

  /** Runs {@code r} in the main UI: on the profile picker it opens {@link #menuProfile()} first. */
  private Runnable inShell(Runnable r) {
    return () -> {
      if (!shellShowing) {
        String p = menuProfile();
        if (p == null) return;
        profile = p;
        showShell();
      }
      r.run();
    };
  }

  /** The global menu (Plasma / Unity panels, macOS menu bar): built from the app's current state. */
  private List<GlobalMenu.Item> globalMenuItems() {
    // Plasma draws disabled items like enabled ones, so on the profile picker they work too: they open the profile.
    boolean ui = shellShowing || menuProfile() != null;
    List<GlobalMenu.Item> file = new ArrayList<>();
    file.add(GlobalMenu.Item.action(I18n.t("Open File or Link…"), ui, inShell(this::openFileChooser)));
    file.add(GlobalMenu.Item.action(I18n.t("Switch Profile…"), shellShowing, this::chooseProfile));
    if (!Platform.isMac()) { // macOS has Quit in the app menu
      file.add(GlobalMenu.Item.separator());
      file.add(GlobalMenu.Item.action(I18n.t("Quit"), true, this::quitApp));
    }
    List<GlobalMenu.Item> go = new ArrayList<>();
    // The side bar's pages, in its order.
    for (String page : List.of("Home", "Discover", "Library", "Calendar", "Documentaries", "Theater", "Cartoons",
        "Franchises", "Live TV", "Watch Together", "Downloads", "Add-ons", "Settings")) {
      go.add(GlobalMenu.Item.radio(I18n.t(page), shellShowing && page.equals(activePage), ui, inShell(() -> navigateTo(page))));
    }
    List<GlobalMenu.Item> view = List.of(
        GlobalMenu.Item.check(I18n.t("Fullscreen"), appFullscreen, true, this::toggleAppFullscreen),
        GlobalMenu.Item.check(I18n.t("TV Mode"), isTvUi(), ui, inShell(() -> setTvUi(!isTvUi()))));
    List<GlobalMenu.Item> help = List.of(
        GlobalMenu.Item.action(I18n.t("About CosmiStream"), ui, inShell(() -> openSettingsSection("About"))));
    return List.of(
        GlobalMenu.Item.menu(I18n.t("File"), file),
        GlobalMenu.Item.menu(I18n.t("Go"), go),
        GlobalMenu.Item.menu(I18n.t("View"), view),
        GlobalMenu.Item.menu(I18n.t("Help"), help));
  }

  private void refreshGlobalMenu() {
    if (globalMenu != null) globalMenu.refresh();
  }

  private void showShell() {
    shellShowing = true;
    profileChosen = true;
    if (activePlayer != null) {
      activePlayer.stop();
      activePlayer = null;
    }
    ensureProfileData(); // switching profile: load that profile's Library / watch history
    useProfileTheme();
    manageProfilesMode = false;
    refreshWindowIcon();

    JPanel shell = new JPanel(new BorderLayout());
    shell.setBackground(Theme.BG);

    boolean tvUi = isTvUi();
    boolean topBarMode = !tvUi && "Top Bar".equalsIgnoreCase(prefs.getProperty("ui.navLayout", "Side Rail"));
    railButtons.clear();
    topNavButtons.clear();

    if (tvUi) {
      shell.add(buildTvCinemaRail(), BorderLayout.WEST);
    } else if (!topBarMode) {
      shell.add(buildSlimRail(), BorderLayout.WEST);
    }

    // Ctrl+Shift+T toggles 10-foot TV UI mode on PC from anywhere.
    shell.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
        KeyStroke.getKeyStroke("control shift T"), "toggleTvUi");
    shell.getActionMap().put("toggleTvUi", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { setTvUi(!isTvUi()); }
    });

    // Main area: pages fill the whole area, the top bar floats above them (hero runs under it).
    JPanel mainArea = new JPanel(null) {
      @Override public boolean isOptimizedDrawingEnabled() { return false; }
      @Override public void doLayout() {
        int w = getWidth();
        int h = getHeight();
        if (getComponentCount() < 2) return;
        Component bar = getComponent(0);
        bar.setBounds(0, 0, w, bar.getPreferredSize().height);
        getComponent(1).setBounds(0, 0, w, h);
      }
    };
    mainArea.setBackground(Theme.BG);
    mainArea.add(tvUi ? buildTvCornerBar() : buildTopBar(topBarMode));
    pageHost.setOpaque(false);
    rebuildPages();
    mainArea.add(pageHost);

    shell.add(mainArea, BorderLayout.CENTER);
    // Now-playing bars (Jellyfin music, radio) stack at the bottom of the window.
    JPanel nowPlaying = new JPanel();
    nowPlaying.setOpaque(false);
    nowPlaying.setLayout(new BoxLayout(nowPlaying, BoxLayout.Y_AXIS));
    nowPlaying.add(jellyfin.music().bar());
    nowPlaying.add(radio.bar());
    shell.add(nowPlaying, BorderLayout.SOUTH);

    frame.setContentPane(shell);
    navigateTo(activePage);
    refreshUpdateBanner();
    frame.revalidate();
    frame.repaint();
    SwingUtilities.invokeLater(this::openPendingLaunchFiles);
  }

  /**
   * Netflix / Prime Video / Max style PC TV Cinema left rail:
   * whisper-thin 76px icon rail that smoothly expands to 220px with full labels on hover or focus.
   */
  private JPanel buildTvCinemaRail() {
    final boolean[] expanded = {false};
    int collapsedW = Theme.s(76);
    int expandedW = Theme.s(220);

    JPanel rail = new JPanel(new BorderLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Color base = Theme.SIDEBAR;
        g2.setPaint(new GradientPaint(0, 0, Theme.alpha(base, 248), getWidth(), 0,
            Theme.alpha(base, expanded[0] ? 235 : 210)));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setColor(Theme.alpha(Theme.TEXT, 18));
        g2.fillRect(getWidth() - 1, 0, 1, getHeight());
        g2.dispose();
      }
    };
    rail.setOpaque(false);
    rail.setPreferredSize(new Dimension(collapsedW, 0));
    sideRail = rail;

    Object[][] tvItems = {
        {Theme.Icon.HOME, "Home", "Home"},
        {Theme.Icon.COMPASS, "Discover", "Discover"},
        {Theme.Icon.LIBRARY, "Library", "Library"},
        {Theme.Icon.FILM, "Documentaries", "Documentaries"},
        {Theme.Icon.MASKS, "Theater", "Theater"},
        {Theme.Icon.SPARKLE, "Cartoons", "Cartoons"},
        {Theme.Icon.COSMOS, "Franchises", "Franchises"},
        {Theme.Icon.TV, "Live TV", "Live TV"},
        {Theme.Icon.GEAR, "Settings", "Settings"}
    };

    List<JLabel> labels = new ArrayList<>();
    List<JComponent> rows = new ArrayList<>();

    Runnable syncWidth = () -> {
      rail.setPreferredSize(new Dimension(expanded[0] ? expandedW : collapsedW, 0));
      for (JLabel l : labels) l.setVisible(expanded[0]);
      rail.revalidate();
      if (rail.getParent() != null) rail.getParent().revalidate();
      rail.repaint();
    };

    // Brand top
    JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.s(12), 0));
    top.setOpaque(false);
    top.setBorder(Theme.pad(22, 18, 22, 10));
    Image themedIcon = activeAppIcon();
    ImageIcon ic = scaledIcon(themedIcon, 34, 34);
    top.add(ic != null ? new JLabel(ic) : Theme.iconLabel(Theme.Icon.SPARKLE, 26, Theme.GOLD));
    JLabel brandLbl = new JLabel("CosmiStream");
    brandLbl.setFont(Theme.font(Font.BOLD, 17f));
    brandLbl.setForeground(Theme.TEXT);
    brandLbl.setVisible(false);
    labels.add(brandLbl);
    top.add(brandLbl);
    top.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    top.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { navigateTo("Home"); }
      @Override public void mouseEntered(MouseEvent e) { if (!expanded[0]) { expanded[0] = true; syncWidth.run(); } }
    });
    rail.add(top, BorderLayout.NORTH);

    JPanel nav = new JPanel();
    nav.setOpaque(false);
    nav.setLayout(new BoxLayout(nav, BoxLayout.Y_AXIS));
    nav.setBorder(Theme.pad(6, 10, 6, 10));

    for (Object[] it : tvItems) {
      Theme.Icon icon = (Theme.Icon) it[0];
      String caption = I18n.t((String) it[1]);
      String target = (String) it[2];
      boolean active = target.equals(activePage);
      boolean[] hov = {false};
      JPanel row = new JPanel(new BorderLayout(Theme.s(12), 0)) {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          boolean sel = target.equals(activePage);
          if (sel || hov[0] || isFocusOwner()) {
            g2.setColor(Theme.alpha(isFocusOwner() ? Theme.GOLD : Color.WHITE, isFocusOwner() ? 76 : sel ? 34 : 18));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
          }
          if (isFocusOwner()) {
            g2.setColor(Color.WHITE);
            g2.setStroke(new BasicStroke(3f));
            g2.drawRoundRect(1, 1, getWidth() - 3, getHeight() - 3, 14, 14);
          }
          if (sel || isFocusOwner()) {
            g2.setColor(Theme.GOLD);
            g2.fillRoundRect(3, 9, 4, getHeight() - 18, 4, 4);
          }
          g2.dispose();
        }
      };
      row.setOpaque(false);
      row.setFocusable(true);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      row.setBorder(Theme.pad(12, 16, 12, 14));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(48)));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      JComponent ico = Theme.iconLabel(icon, 22, active ? Color.WHITE : Theme.TEXT_MUTED);
      row.add(ico, BorderLayout.WEST);
      JLabel lbl = new JLabel(caption);
      lbl.setFont(Theme.font(active ? Font.BOLD : Font.PLAIN, 15.5f));
      lbl.setForeground(active ? Color.WHITE : Theme.TEXT);
      lbl.setVisible(false);
      labels.add(lbl);
      row.add(lbl, BorderLayout.CENTER);
      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hov[0] = true; if (!expanded[0]) { expanded[0] = true; syncWidth.run(); } row.repaint(); }
        @Override public void mouseExited(MouseEvent e) { hov[0] = false; row.repaint(); }
        @Override public void mouseClicked(MouseEvent e) { navigateTo(target); }
      });
      row.addFocusListener(new java.awt.event.FocusAdapter() {
        @Override public void focusGained(java.awt.event.FocusEvent e) { if (!expanded[0]) { expanded[0] = true; syncWidth.run(); } row.repaint(); }
        @Override public void focusLost(java.awt.event.FocusEvent e) { row.repaint(); }
      });
      row.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "go");
      row.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "go");
      row.getActionMap().put("go", new AbstractAction() {
        @Override public void actionPerformed(java.awt.event.ActionEvent e) { navigateTo(target); }
      });
      rows.add(row);
      nav.add(row);
      nav.add(Box.createVerticalStrut(6));
    }
    for (int i = 0; i < rows.size(); i++) {
      JComponent r = rows.get(i);
      JComponent prev = rows.get((i - 1 + rows.size()) % rows.size());
      JComponent next = rows.get((i + 1) % rows.size());
      r.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("UP"), "up");
      r.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DOWN"), "down");
      r.getActionMap().put("up", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent e) { prev.requestFocusInWindow(); } });
      r.getActionMap().put("down", new AbstractAction() { @Override public void actionPerformed(java.awt.event.ActionEvent e) { next.requestFocusInWindow(); } });
    }
    nav.add(Box.createVerticalGlue());
    rail.add(nav, BorderLayout.CENTER);

    // Bottom: Profile + Exit TV UI
    JPanel bottom = new JPanel();
    bottom.setOpaque(false);
    bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
    bottom.setBorder(Theme.pad(10, 10, 18, 10));

    JPanel profRow = new JPanel(new BorderLayout(Theme.s(10), 0));
    profRow.setOpaque(false);
    profRow.setBorder(Theme.pad(8, 10, 8, 10));
    profRow.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    profRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    profRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(48)));
    profRow.add(squircleAvatar(profile, 34, Theme.GOLD), BorderLayout.WEST);
    JLabel profLbl = new JLabel(profile);
    profLbl.setFont(Theme.font(Font.BOLD, 14f));
    profLbl.setForeground(Theme.TEXT);
    profLbl.setVisible(false);
    labels.add(profLbl);
    profRow.add(profLbl, BorderLayout.CENTER);
    profRow.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { showProfilePopover(profRow); }
      @Override public void mouseEntered(MouseEvent e) { if (!expanded[0]) { expanded[0] = true; syncWidth.run(); } }
    });
    bottom.add(profRow);
    bottom.add(Box.createVerticalStrut(6));

    JPanel exitRow = new JPanel(new BorderLayout(Theme.s(12), 0));
    exitRow.setOpaque(false);
    exitRow.setBorder(Theme.pad(10, 14, 10, 10));
    exitRow.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    exitRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    exitRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(44)));
    exitRow.setToolTipText("Return to Desktop UI (Ctrl+Shift+T)");
    exitRow.add(Theme.iconLabel(Theme.Icon.CHEVRON_LEFT, 20, Theme.TEXT_MUTED), BorderLayout.WEST);
    JLabel exitLbl = new JLabel("Desktop UI");
    exitLbl.setFont(Theme.font(Font.PLAIN, 14f));
    exitLbl.setForeground(Theme.TEXT_MUTED);
    exitLbl.setVisible(false);
    labels.add(exitLbl);
    exitRow.add(exitLbl, BorderLayout.CENTER);
    exitRow.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { setTvUi(false); }
      @Override public void mouseEntered(MouseEvent e) { if (!expanded[0]) { expanded[0] = true; syncWidth.run(); } }
    });
    bottom.add(exitRow);
    rail.add(bottom, BorderLayout.SOUTH);

    // Collapse rail automatically when pointer leaves the entire rail
    java.awt.event.AWTEventListener collapseListener = ev -> {
      if (!expanded[0] || !rail.isShowing()) return;
      if (ev instanceof MouseEvent me && me.getID() == MouseEvent.MOUSE_MOVED) {
        Point p = SwingUtilities.convertPoint(me.getComponent(), me.getPoint(), rail);
        if (!rail.contains(p)) {
          boolean anyFocus = false;
          for (JComponent r : rows) if (r.isFocusOwner()) { anyFocus = true; break; }
          if (!anyFocus) { expanded[0] = false; syncWidth.run(); }
        }
      }
    };
    Toolkit.getDefaultToolkit().addAWTEventListener(collapseListener, AWTEvent.MOUSE_MOTION_EVENT_MASK);
    rail.addHierarchyListener(ev -> {
      if ((ev.getChangeFlags() & java.awt.event.HierarchyEvent.DISPLAYABILITY_CHANGED) != 0 && !rail.isDisplayable()) {
        Toolkit.getDefaultToolkit().removeAWTEventListener(collapseListener);
      }
    });
    return rail;
  }

  /** Minimal corner bar for TV UI mode: leaves the hero 100% clean, with subtle top-right Desktop/Fullscreen controls. */
  private JPanel buildTvCornerBar() {
    JPanel wrapper = new JPanel();
    wrapper.setOpaque(false);
    wrapper.setLayout(new BoxLayout(wrapper, BoxLayout.Y_AXIS));

    JPanel top = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.s(10), Theme.s(16))) {
      @Override public Dimension getPreferredSize() { return Theme.dim(800, 68); }
    };
    top.setOpaque(false);
    top.setBorder(Theme.pad(0, 0, 0, 22));
    Theme.PillButton desktopBtn = new Theme.PillButton("Desktop UI", Theme.PillButton.Style.GLASS).compact();
    desktopBtn.setToolTipText("Return to Desktop UI (Ctrl+Shift+T)");
    desktopBtn.addActionListener(e -> setTvUi(false));
    Theme.PillButton fsBtn = new Theme.PillButton(appFullscreen ? "Exit Fullscreen" : "Fullscreen", Theme.PillButton.Style.GLASS)
        .compact().withIcon(Theme.Icon.FULLSCREEN);
    fsBtn.addActionListener(e -> toggleAppFullscreen());
    top.add(desktopBtn);
    top.add(fsBtn);

    updateBannerSlot = new JPanel(new BorderLayout());
    updateBannerSlot.setOpaque(false);
    updateBannerSlot.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrapper.add(top);
    wrapper.add(updateBannerSlot);
    return wrapper;
  }

  private JPanel sideRail;

  private boolean railExpanded() {
    return !"false".equalsIgnoreCase(prefs.getProperty("ui.railExpanded", "true"));
  }

  /** Side navigation: expandable rail (wide with labels, or compact icons with captions), persisted per install. */
  private JPanel buildSlimRail() {
    JPanel rail = new JPanel(new BorderLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(Theme.SIDEBAR);
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setColor(Theme.alpha(Theme.TEXT, 16));
        g2.fillRect(getWidth() - 1, 0, 1, getHeight());
        g2.dispose();
      }
    };
    rail.setOpaque(true);
    sideRail = rail;
    populateRail(rail);
    // Ctrl+B toggles the rail from anywhere in the window.
    rail.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("control B"), "toggleRail");
    rail.getActionMap().put("toggleRail", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { toggleRail(); }
    });
    return rail;
  }

  private void toggleRail() {
    if (sideRail == null) return;
    prefs.setProperty("ui.railExpanded", String.valueOf(!railExpanded()));
    savePrefs();
    populateRail(sideRail);
  }

  private void populateRail(JPanel rail) {
    boolean expanded = railExpanded();
    int railW = expanded ? Theme.RailButton.EXPANDED_W : Theme.RailButton.COLLAPSED_W;
    rail.removeAll();
    rail.setPreferredSize(new Dimension(railW, 0));
    railButtons.clear();

    // Top: CosmiStream mark (+ wordmark when expanded); click goes Home.
    JPanel top = new JPanel(new FlowLayout(expanded ? FlowLayout.LEFT : FlowLayout.CENTER, 12, 0));
    top.setOpaque(false);
    top.setBorder(Theme.pad(20, expanded ? 16 : 0, 18, 0));
    Image themedIcon = activeAppIcon();
    ImageIcon ic = scaledIcon(themedIcon, 38, 38);
    JComponent logoLbl = ic != null ? new JLabel(ic) : Theme.iconLabel(Theme.Icon.SPARKLE, 28, Theme.GOLD);
    top.add(logoLbl);
    if (expanded) {
      JLabel word = new JLabel("CosmiStream");
      word.setFont(Theme.font(Font.BOLD, 19f));
      word.setForeground(Theme.TEXT);
      top.add(word);
    }
    top.setToolTipText("CosmiStream \u00B7 Home");
    top.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    top.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { navigateTo("Home"); }
    });
    rail.add(top, BorderLayout.NORTH);

    Object[][] main = {
        {"Browse", null},
        {Theme.Icon.HOME, "Home"},
        {Theme.Icon.COMPASS, "Discover"},
        {Theme.Icon.LIBRARY, "Library"},
        {Theme.Icon.CALENDAR, "Calendar"},
        {"Watch", null},
        {Theme.Icon.FILM, "Documentaries"},
        {Theme.Icon.MASKS, "Theater"},
        {Theme.Icon.SPARKLE, "Cartoons"},
        {Theme.Icon.COSMOS, "Franchises"},
        {Theme.Icon.TV, "Live TV"},
        {Theme.Icon.USERS, "Watch Together"},
        {Theme.Icon.DOWNLOAD, "Downloads"},
    };
    Object[][] bottomEntries = {
        {Theme.Icon.PUZZLE, "Add-ons"},
        {Theme.Icon.GEAR, "Settings"},
    };
    List<Theme.RailButton> order = new ArrayList<>();

    JPanel navList = new JPanel();
    navList.setOpaque(false);
    navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));
    navList.setBorder(Theme.pad(0, 0, 0, 1));
    for (Object[] entry : main) {
      if (entry[1] == null) {
        navList.add(railSection((String) entry[0], expanded, navList.getComponentCount() == 0));
        continue;
      }
      navList.add(railButton((Theme.Icon) entry[0], (String) entry[1], expanded, order));
      navList.add(Box.createVerticalStrut(4));
    }
    navList.add(Box.createVerticalGlue());
    rail.add(navList, BorderLayout.CENTER);

    JPanel bottom = new JPanel();
    bottom.setOpaque(false);
    bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
    bottom.setBorder(Theme.pad(8, 0, 14, 1));
    for (Object[] entry : bottomEntries) {
      bottom.add(railButton((Theme.Icon) entry[0], (String) entry[1], expanded, order));
      bottom.add(Box.createVerticalStrut(4));
    }
    bottom.add(Box.createVerticalStrut(6));
    bottom.add(railToggle(expanded));
    rail.add(bottom, BorderLayout.SOUTH);

    // Up / Down move between entries, Enter / Space opens (JButton default).
    for (int i = 0; i < order.size(); i++) {
      Theme.RailButton b = order.get(i);
      Theme.RailButton prev = order.get((i - 1 + order.size()) % order.size());
      Theme.RailButton next = order.get((i + 1) % order.size());
      b.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("UP"), "railPrev");
      b.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DOWN"), "railNext");
      b.getActionMap().put("railPrev", new AbstractAction() {
        @Override public void actionPerformed(java.awt.event.ActionEvent e) { prev.requestFocusInWindow(); }
      });
      b.getActionMap().put("railNext", new AbstractAction() {
        @Override public void actionPerformed(java.awt.event.ActionEvent e) { next.requestFocusInWindow(); }
      });
      b.setActive(b == railButtons.get(activePage));
    }
    updateRailBadges();
    rail.revalidate();
    rail.repaint();
  }

  private Theme.RailButton railButton(Theme.Icon icon, String target, boolean expanded, List<Theme.RailButton> order) {
    Theme.RailButton btn = new Theme.RailButton(icon, I18n.t(target));
    btn.setExpanded(expanded);
    btn.addActionListener(e -> openFromMenu(target));
    railButtons.put(target, btn);
    order.add(btn);
    return btn;
  }

  /** Section caption (expanded) or a short divider (collapsed). */
  private JComponent railSection(String title, boolean expanded, boolean first) {
    int w = expanded ? Theme.RailButton.EXPANDED_W - 28 : Theme.RailButton.COLLAPSED_W - 16;
    int h = expanded ? (first ? 28 : 40) : (first ? 6 : 22);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        if (expanded) {
          g2.setFont(Theme.font(Font.BOLD, 11.5f));
          g2.setColor(Theme.alpha(Theme.TEXT_MUTED, 190));
          g2.drawString(title.toUpperCase(Locale.ROOT), 18, getHeight() - 10);
        } else if (!first) {
          g2.setColor(Theme.alpha(Theme.TEXT, 22));
          g2.fillRoundRect(getWidth() / 2 - 14, getHeight() / 2 - 1, 28, 2, 2, 2);
        }
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() { return new Dimension(w, h); }
      @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    };
    c.setAlignmentX(Component.CENTER_ALIGNMENT);
    return c;
  }

  /** Collapse / expand control at the foot of the rail. */
  private JComponent railToggle(boolean expanded) {
    final boolean[] hov = {false};
    JComponent t = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        if (hov[0]) {
          g2.setColor(Theme.alpha(Theme.TEXT, 16));
          g2.fillRoundRect(0, 0, w, h, 14, 14);
        }
        Color fg = hov[0] ? Theme.TEXT : Theme.TEXT_MUTED;
        Theme.Icon icon = expanded ? Theme.Icon.CHEVRON_LEFT : Theme.Icon.CHEVRON_RIGHT;
        if (expanded) {
          Theme.drawIcon(g2, icon, 18, (h - 20) / 2.0, 20, fg);
          g2.setFont(Theme.font(Font.PLAIN, 13.5f));
          FontMetrics fm = g2.getFontMetrics();
          g2.setColor(fg);
          g2.drawString(I18n.t("Collapse"), 58, (h + fm.getAscent() - fm.getDescent()) / 2f);
          g2.setColor(Theme.alpha(Theme.TEXT_MUTED, 150));
          g2.setFont(Theme.font(Font.PLAIN, 11.5f));
          FontMetrics km = g2.getFontMetrics();
          g2.drawString("Ctrl+B", w - km.stringWidth("Ctrl+B") - 14, (h + km.getAscent() - km.getDescent()) / 2f);
        } else {
          Theme.drawIcon(g2, icon, (w - 20) / 2.0, (h - 20) / 2.0, 20, fg);
        }
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() {
        return expanded ? new Dimension(Theme.RailButton.EXPANDED_W - 28, Theme.s(40)) : new Dimension(Theme.RailButton.COLLAPSED_W - 16, Theme.s(40));
      }
      @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    };
    t.setAlignmentX(Component.CENTER_ALIGNMENT);
    t.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    t.setToolTipText(expanded ? "Collapse sidebar (Ctrl+B)" : "Expand sidebar (Ctrl+B)");
    t.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; t.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; t.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { SwingUtilities.invokeLater(() -> toggleRail()); }
    });
    return t;
  }

  /** Running-downloads count on the rail's Downloads entry. */
  private void updateRailBadges() {
    Theme.RailButton dl = railButtons.get("Downloads");
    if (dl == null) return;
    int n = 0;
    for (Downloads.Item it : downloads.items()) if (it.state.active()) n++;
    dl.setBadge(n);
  }

  private JPanel buildTopBar(boolean includeNavTabs) {
    JPanel wrapper = new JPanel();
    wrapper.setOpaque(false);
    wrapper.setLayout(new BoxLayout(wrapper, BoxLayout.Y_AXIS));

    JComponent leftNav = null;
    if (includeNavTabs) {
      JPanel ln = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
      ln.setOpaque(false);
      Image themedIcon = activeAppIcon();
      ImageIcon ic = scaledIcon(themedIcon, 30, 30);
      if (ic != null) {
        JLabel l = new JLabel(ic);
        l.setBorder(Theme.pad(0, 0, 0, 8));
        ln.add(l);
      }
      for (String tab : List.of("Home", "Discover", "Library", "Downloads", "Calendar", "Documentaries", "Theater", "Cartoons", "Franchises", "Live TV", "Watch Together", "Add-ons", "Settings")) {
        Theme.ChipButton btn = new Theme.ChipButton(I18n.t(tab), false);
        btn.setBorder(Theme.pad(8, 14, 8, 14));
        btn.addActionListener(e -> openFromMenu(tab));
        topNavButtons.put(tab, btn);
        ln.add(btn);
      }
      leftNav = ln;
    }

    JTextField searchField = placeholderField(searchQuery);
    searchField.getDocument().addDocumentListener(new DocumentListener() {
      private void update(boolean inserted, int insertLen) {
        String text = searchField.getText().trim();
        if (looksLikeLink(text)) {
          // A pasted link (the whole text arrived in one insert) is opened right away; typed ones on Enter.
          boolean local = LocalMedia.looksLikeLocal(text);
          if (inserted && insertLen >= searchField.getText().length() - 1 && (!local || insertLen > 2)) {
            SwingUtilities.invokeLater(() -> {
              if (openPastedLink(text)) searchField.setText("");
              else applySearch(text);
            });
          }
          return;
        }
        applySearch(text);
      }
      @Override public void insertUpdate(DocumentEvent e) { update(true, e.getLength()); }
      @Override public void removeUpdate(DocumentEvent e) { update(false, 0); }
      @Override public void changedUpdate(DocumentEvent e) { update(false, 0); }
    });
    searchField.addActionListener(e -> {
      String text = searchField.getText().trim();
      if (!looksLikeLink(text)) return;
      if (openPastedLink(text)) searchField.setText("");
      else applySearch(text);
    });
    searchField.setToolTipText("Search titles, or paste a magnet, stremio://, add-on manifest link or a local file path");
    Theme.RoundedPanel searchWrap = searchPill(searchField, "Search or paste link", 620, 48,
        Theme.alpha(Theme.blend(Theme.BG, Theme.SURFACE, 0.75f), 205));

    Theme.CircleIconButton tvBtn = new Theme.CircleIconButton(Theme.Icon.TV,
        isTvUi() ? "Switch to Desktop UI (Ctrl+Shift+T)" : "Switch to TV UI (Ctrl+Shift+T)", 42) {
      @Override protected void paintComponent(Graphics g) {
        if (getModel().isRollover() || isTvUi()) { super.paintComponent(g); return; }
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.drawIcon(g2, Theme.Icon.TV, (getWidth() - 22) / 2.0, (getHeight() - 22) / 2.0, 22, Theme.TEXT);
        g2.dispose();
      }
    };
    tvBtn.setRolloverEnabled(true);
    tvBtn.setActive(isTvUi());
    tvBtn.addActionListener(e -> setTvUi(!isTvUi()));

    Theme.CircleIconButton fullBtn = new Theme.CircleIconButton(Theme.Icon.FULLSCREEN,
        appFullscreen ? "Exit fullscreen" : "Fullscreen", 42) {
      @Override protected void paintComponent(Graphics g) {
        // icon only (no disc) until hovered, like the rest of the floating bar
        if (getModel().isRollover() || appFullscreen) { super.paintComponent(g); return; }
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.drawIcon(g2, Theme.Icon.FULLSCREEN, (getWidth() - 22) / 2.0, (getHeight() - 22) / 2.0, 22, Theme.TEXT);
        g2.dispose();
      }
    };
    fullBtn.setRolloverEnabled(true);
    fullBtn.setActive(appFullscreen);
    fullBtn.addActionListener(e -> toggleAppFullscreen());

    Theme.CircleIconButton openBtn = new Theme.CircleIconButton(Theme.Icon.FILE_VIDEO, "Open a video file (Ctrl+O)", 42) {
      @Override protected void paintComponent(Graphics g) {
        if (getModel().isRollover()) { super.paintComponent(g); return; }
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.drawIcon(g2, Theme.Icon.FILE_VIDEO, (getWidth() - 22) / 2.0, (getHeight() - 22) / 2.0, 22, Theme.TEXT);
        g2.dispose();
      }
    };
    openBtn.setRolloverEnabled(true);
    openBtn.getAccessibleContext().setAccessibleName("Open file");
    openBtn.addActionListener(e -> openFileChooser());

    // Profile: round avatar + chevron (opens the profile switcher)
    JPanel profileTrigger = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    profileTrigger.setOpaque(false);
    profileTrigger.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    profileTrigger.setToolTipText(profile + " (switch profile)");
    JComponent avatar = squircleAvatar(profile, 40, Theme.GOLD);
    profileTrigger.add(avatar);
    JComponent chev = Theme.iconLabel(Theme.Icon.CHEVRON_DOWN, 16, Theme.TEXT_MUTED);
    profileTrigger.add(chev);
    MouseAdapter openProfiles = new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { showProfilePopover(profileTrigger); }
    };
    profileTrigger.addMouseListener(openProfiles);
    avatar.addMouseListener(openProfiles);
    chev.addMouseListener(openProfiles);

    final JComponent leftRef = leftNav;
    JPanel top = new JPanel(null) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setPaint(new GradientPaint(0, 0, Theme.alpha(Theme.BG, 190), 0, getHeight(), Theme.alpha(Theme.BG, 0)));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
      }
      @Override public void doLayout() {
        int w = getWidth();
        int h = getHeight();
        int pad = 28;
        int leftEnd = pad;
        if (leftRef != null) {
          Dimension lp = leftRef.getPreferredSize();
          leftRef.setBounds(pad, (h - lp.height) / 2, lp.width, lp.height);
          leftEnd = pad + lp.width;
        }
        Dimension pp = profileTrigger.getPreferredSize();
        int px = w - pad - pp.width;
        profileTrigger.setBounds(px, (h - pp.height) / 2, pp.width, pp.height);
        int fx = px - 22 - 42;
        fullBtn.setBounds(fx, (h - 42) / 2, 42, 42);
        fx -= 8 + 42;
        tvBtn.setBounds(fx, (h - 42) / 2, 42, 42);
        fx -= 8 + 42;
        openBtn.setBounds(fx, (h - 42) / 2, 42, 42);
        Dimension sp = searchWrap.getPreferredSize();
        // Centered in the window; pushed right of the nav chips (Top Bar mode) when they would overlap.
        int sw = Math.min(sp.width, Math.max(220, (int) (w * 0.36)));
        int sx = (w - sw) / 2;
        if (sx < leftEnd + 16) sx = leftEnd + 16;
        if (sx + sw > fx - 16) sw = Math.max(180, fx - 16 - sx);
        searchWrap.setBounds(sx, (h - sp.height) / 2, sw, sp.height);
      }
      @Override public Dimension getPreferredSize() { return Theme.dim(800, 80); }
    };
    top.setOpaque(false);
    if (leftNav != null) top.add(leftNav);
    top.add(searchWrap);
    top.add(fullBtn);
    top.add(tvBtn);
    top.add(openBtn);
    top.add(profileTrigger);
    top.setAlignmentX(Component.LEFT_ALIGNMENT);

    updateBannerSlot = new JPanel(new BorderLayout());
    updateBannerSlot.setOpaque(false);
    updateBannerSlot.setAlignmentX(Component.LEFT_ALIGNMENT);

    wrapper.add(top);
    wrapper.add(updateBannerSlot);
    return wrapper;
  }

  private boolean appFullscreen;
  private Rectangle windowedBounds;
  private int windowedState;

  /** Window fullscreen toggle from the top bar (the player has its own). */
  private void toggleAppFullscreen() {
    GraphicsDevice gd = frame.getGraphicsConfiguration() != null
        ? frame.getGraphicsConfiguration().getDevice()
        : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
    appFullscreen = !appFullscreen;
    if (appFullscreen) {
      windowedBounds = frame.getBounds();
      windowedState = frame.getExtendedState();
      if (gd.isFullScreenSupported()) gd.setFullScreenWindow(frame);
      else frame.setExtendedState(Frame.MAXIMIZED_BOTH);
    } else {
      if (gd.getFullScreenWindow() == frame) gd.setFullScreenWindow(null);
      else frame.setExtendedState(Frame.NORMAL);
      if ((windowedState & Frame.MAXIMIZED_BOTH) != 0) frame.setExtendedState(windowedState);
      else if (windowedBounds != null) frame.setBounds(windowedBounds);
    }
    showShell();
  }

  /** Top-bar search: Cinemeta + Jellyfin search, results shown on Discover. */
  private void applySearch(String text) {
    searchQuery = text;
    scheduleCinemetaSearch();
    if (!searchQuery.isEmpty() && !"Discover".equals(activePage)) {
      navigateTo("Discover");
    } else {
      rebuildDiscoverPage();
    }
  }

  private static boolean looksLikeLink(String t) {
    String l = t.toLowerCase(Locale.ROOT);
    return l.startsWith("magnet:?") || l.startsWith("stremio://") || l.startsWith("cloudstreamrepo://")
        || l.startsWith("http://") || l.startsWith("https://")
        || LocalMedia.looksLikeLocal(t);
  }

  private static final java.util.regex.Pattern IMDB_ID_P = java.util.regex.Pattern.compile("\\b(tt\\d{5,10})\\b");
  private static final java.util.regex.Pattern BTIH_P = java.util.regex.Pattern.compile(
      "xt=urn:btih:([0-9a-fA-F]{40}|[A-Za-z2-7]{32})");

  /**
   * Handles a link pasted into the top search field: magnet links start a torrent, add-on manifests
   * (https or stremio://) open the Add add-on dialog prefilled, Stremio/IMDb title links open Details,
   * direct media URLs play; anything else falls back to a title search. Returns true when handled.
   */
  private boolean openPastedLink(String link) {
    String l = link.toLowerCase(Locale.ROOT);
    if (LocalMedia.looksLikeLocal(link)) {
      Path p = LocalMedia.toPath(link);
      if (p == null) {
        showError("That doesn't look like a file on this computer.");
        return true;
      }
      openLocalPaths(List.of(p), true);
      return true;
    }
    if (l.startsWith("cloudstreamrepo://")) {
      if (Libre.ENABLED) showError(Libre.unavailable("CloudStream plugins"));
      // Links also come from browsers: the dialog shows the real address, and nothing is fetched before "Add".
      else openAddCloudStreamRepoModal(CloudStreamRepos.normalizeRepoUrl(link));
      return true;
    }
    if (l.startsWith("magnet:?")) {
      java.util.regex.Matcher m = BTIH_P.matcher(link);
      if (!m.find()) {
        showError("That magnet link has no BitTorrent info hash.");
        return true;
      }
      String hash = m.group(1).length() == 32 ? base32ToHex(m.group(1)) : m.group(1).toLowerCase(Locale.ROOT);
      List<String> sources = new ArrayList<>();
      String name = "Magnet link";
      for (String part : link.substring(link.indexOf('?') + 1).split("&")) {
        int eq = part.indexOf('=');
        if (eq < 0) continue;
        String key = part.substring(0, eq);
        String val = java.net.URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8);
        if (key.equals("tr") && sources.size() < 20) sources.add("tracker:" + val);
        if (key.equals("dn") && !val.isBlank()) name = val;
      }
      // Magnets also arrive from other apps (x-scheme-handler/magnet, command line, single-instance IPC): never
      // join a swarm without the user seeing what it is.
      String shownName = name.length() > 160 ? name.substring(0, 160) + "\u2026" : name;
      shownName = shownName.replaceAll("\\p{Cntrl}", " ");
      if (!Dialogs.confirm(frame, Dialogs.Kind.WARNING, "Stream this torrent?",
          "Name: " + shownName + "\nInfo hash: " + hash
              + "\nTrackers: " + sources.size()
              + "\n\nBitTorrent is peer-to-peer: other peers and trackers will see your IP address "
              + "(use a VPN if that matters to you).",
          "Play")) return true;
      playTorrent(name, new StremioAddons.Stream("Magnet", name, name, null, hash, null, sources),
          resumeContext(LastSource.torrentIdentity(hash, null)));
      return true;
    }
    if (l.contains("manifest.json")) {
      openAddAddonModal(link);
      return true;
    }
    java.util.regex.Matcher idm = IMDB_ID_P.matcher(link);
    if ((l.startsWith("stremio://") || l.contains("imdb.com/") || l.contains("strem.io/")) && idm.find()) {
      String id = idm.group(1);
      MediaCatalog.MediaCard known = MediaCatalog.byId(id);
      if (known != null) {
        showDetailsPage(known, 1, null);
      } else {
        Thread t = new Thread(() -> {
          try {
            Cinemeta.Meta meta = Cinemeta.metaAnyType(id);
            MediaCatalog.META.put(id, meta);
            SwingUtilities.invokeLater(() -> showDetailsPage(meta.card(), 1, null));
          } catch (IOException | RuntimeException ex) {
            SwingUtilities.invokeLater(() -> showError("Couldn't find " + id + " on Cinemeta."));
          }
        }, "cosmistream-link-meta");
        t.setDaemon(true);
        t.start();
      }
      return true;
    }
    if (l.endsWith("/repo.json") || l.endsWith("/plugins.json")) {
      openAddCloudStreamRepoModal(link);
      return true;
    }
    if (l.startsWith("stremio://")) {
      openAddAddonModal(link);
      return true;
    }
    if (l.matches("https?://\\S+\\.(m3u8|mp4|mkv|webm|mov|m4v|ts|avi)([?#]\\S*)?")) {
      String file = link.replaceFirst("[?#].*$", "");
      playInApp(file.substring(file.lastIndexOf('/') + 1), "Pasted link", PlayerOverlay.Source.of(link), null,
          resumeContext(LastSource.pageIdentity(link)));
      return true;
    }
    if (VideoExtractors.canExtract(link)) {
      toast("Extracting video stream\u2026", null, null);
      Thread t = new Thread(() -> {
        VideoExtractors.Extracted ex = VideoExtractors.tryExtract(link, null);
        SwingUtilities.invokeLater(() -> {
          if (ex != null) {
            playInApp(ex.extractorName() + " stream", ex.extractorName(),
                new PlayerOverlay.Source(ex.url(), ex.headers(), List.of(), 0, ex.extractorName()), null,
                resumeContext(LastSource.pageIdentity(link)));
          } else {
            playInApp("Pasted link", "Web stream", PlayerOverlay.Source.of(link), null,
                resumeContext(LastSource.pageIdentity(link)));
          }
        });
      }, "cosmistream-link-extract");
      t.setDaemon(true);
      t.start();
      return true;
    }
    return false; // an ordinary web page: let it be searched as text
  }

  static String base32ToHex(String b32) {
    String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    StringBuilder hex = new StringBuilder();
    long buffer = 0;
    int bits = 0;
    for (char c : b32.toUpperCase(Locale.ROOT).toCharArray()) {
      buffer = (buffer << 5) | alphabet.indexOf(c);
      bits += 5;
      while (bits >= 4) {
        bits -= 4;
        hex.append(Character.forDigit((int) ((buffer >> bits) & 0xF), 16));
      }
    }
    return hex.toString();
  }

  /** Floating profile switcher popover. */
  private void showProfilePopover(Component anchor) {
    JPopupMenu popup = new JPopupMenu();
    popup.setBorder(BorderFactory.createEmptyBorder());
    popup.setBackground(Theme.SURFACE);

    Theme.RoundedPanel card = new Theme.RoundedPanel(18, Theme.SURFACE);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(Theme.pad(10, 10, 10, 10));
    int cardW = 250;

    JLabel head = new JLabel("Profiles");
    head.setFont(Theme.tracked(Font.BOLD, 11.5f, 0.12f));
    head.setForeground(Theme.TEXT_MUTED);
    head.setBorder(Theme.pad(4, 10, 8, 0));
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.add(head);

    for (String pName : profiles()) {
      boolean isActive = pName.equals(profile);
      Theme.RoundedPanel row = new Theme.RoundedPanel(12, isActive ? Theme.SURFACE_ALT : new Color(0, 0, 0, 0));
      row.setLayout(new BorderLayout(12, 0));
      row.setBorder(Theme.pad(7, 10, 7, 12));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(48)));
      row.setPreferredSize(new Dimension(cardW - 20, Theme.s(48)));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      row.add(squircleAvatar(pName, 34, isActive ? Theme.INDIGO : null), BorderLayout.WEST);
      JLabel lbl = new JLabel(Theme.plain(pName)); lbl.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // a name
      lbl.setFont(Theme.font(isActive ? Font.BOLD : Font.PLAIN, 14.5f));
      lbl.setForeground(isActive ? Theme.TEXT : Theme.TEXT_MUTED);
      row.add(lbl, BorderLayout.CENTER);
      if (isActive) row.add(Theme.iconLabel(Theme.Icon.CHECK, 16, Theme.GOLD), BorderLayout.EAST);
      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { if (!isActive) row.setColors(Theme.alpha(Theme.TEXT, 16), null, null); }
        @Override public void mouseExited(MouseEvent e) { if (!isActive) row.setColors(new Color(0, 0, 0, 0), null, null); }
        @Override public void mouseClicked(MouseEvent e) {
          popup.setVisible(false);
          if (!pName.equals(profile)) {
            profile = pName;
            showShell();
          }
        }
      });
      card.add(row);
      card.add(Box.createVerticalStrut(2));
    }

    Theme.RoundedPanel addRow = new Theme.RoundedPanel(12, new Color(0, 0, 0, 0));
    addRow.setLayout(new BorderLayout(12, 0));
    addRow.setBorder(Theme.pad(7, 10, 7, 12));
    addRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(48)));
    addRow.setPreferredSize(new Dimension(cardW - 20, Theme.s(48)));
    addRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    addRow.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JComponent plusCircle = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(Theme.SURFACE_ALT);
        g2.fillRoundRect(0, 0, 32, 32, 14, 14);
        Theme.drawIcon(g2, Theme.Icon.PLUS, 8, 8, 16, Theme.TEXT_MUTED);
        g2.dispose();
      }
    };
    plusCircle.setPreferredSize(Theme.dim(32, 32));
    JLabel addLbl = new JLabel("Add Profile");
    addLbl.setFont(Theme.font(Font.PLAIN, 14.5f));
    addLbl.setForeground(Theme.TEXT_MUTED);
    addRow.add(plusCircle, BorderLayout.WEST);
    addRow.add(addLbl, BorderLayout.CENTER);
    addRow.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { addRow.setColors(Theme.alpha(Theme.TEXT, 16), null, null); addLbl.setForeground(Theme.TEXT); }
      @Override public void mouseExited(MouseEvent e) { addRow.setColors(new Color(0, 0, 0, 0), null, null); addLbl.setForeground(Theme.TEXT_MUTED); }
      @Override public void mouseClicked(MouseEvent e) {
        popup.setVisible(false);
        promptAddProfile(() -> showShell());
      }
    });
    card.add(addRow);
    card.add(Box.createVerticalStrut(8));

    Theme.PillButton switchBtn = new Theme.PillButton("Manage Profiles", Theme.PillButton.Style.SUBTLE).compact();
    switchBtn.withIcon(Theme.Icon.USER);
    switchBtn.setStyle(Theme.PillButton.Style.GLASS);
    switchBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
    switchBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(38)));
    switchBtn.addActionListener(e -> {
      popup.setVisible(false);
      chooseProfile();
    });
    Theme.PillButton editBtn = new Theme.PillButton("Edit profile", Theme.PillButton.Style.GLASS).compact();
    editBtn.withIcon(Theme.Icon.EDIT);
    editBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
    editBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(38)));
    editBtn.addActionListener(e -> {
      popup.setVisible(false);
      openProfileEditor(profile, this::showShell);
    });
    Theme.PillButton openFileBtn = new Theme.PillButton("Open file\u2026", Theme.PillButton.Style.GLASS).compact();
    openFileBtn.withIcon(Theme.Icon.FILE_VIDEO);
    openFileBtn.setToolTipText("Play a video file from this computer (Ctrl+O)");
    openFileBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
    openFileBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(38)));
    openFileBtn.addActionListener(e -> {
      popup.setVisible(false);
      openFileChooser();
    });
    card.add(openFileBtn);
    card.add(Box.createVerticalStrut(6));
    card.add(editBtn);
    card.add(Box.createVerticalStrut(6));
    card.add(switchBtn);

    popup.add(card);
    Dimension ps = card.getPreferredSize();
    boolean anchorOnLeft = anchor.getLocationOnScreen().x < frame.getLocationOnScreen().x + frame.getWidth() / 2;
    int x = anchorOnLeft ? anchor.getWidth() + 10 : anchor.getWidth() - Math.max(cardW, ps.width);
    int y = anchorOnLeft ? anchor.getHeight() - ps.height : anchor.getHeight() + 8;
    showRounded(popup, anchor, x, y);
  }

  /** Rounded-square ("squircle") profile avatar with the profile initial. */
  private JComponent squircleAvatar(String name, int size0, Color ring) {
    int size = Theme.s(size0);
    Color base = profileColor(name);
    BufferedImage photo = avatarImage(name);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int d = Math.min(getWidth(), getHeight());
        float arc = d * 0.42f;
        int pad = ring != null ? 3 : 0;
        if (ring != null) {
          g2.setColor(ring);
          g2.setStroke(new BasicStroke(2f));
          g2.draw(new RoundRectangle2D.Float(1, 1, d - 2, d - 2, arc + 4, arc + 4));
        }
        paintAvatarContent(g2, name, photo, base,
            new RoundRectangle2D.Float(pad, pad, d - pad * 2, d - pad * 2, arc, arc), size * 0.44f);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    c.setMinimumSize(new Dimension(size, size));
    c.setMaximumSize(new Dimension(size, size));
    return c;
  }

  private JComponent smallProfileAvatar(String name, int size, boolean ring) {
    Color base = avatarColorFor(name);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int pad = ring ? 3 : 0;
        int d = Math.min(getWidth(), getHeight()) - pad * 2;
        if (ring) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2f));
          g2.drawOval(1, 1, getWidth() - 2, getHeight() - 2);
        }
        g2.setPaint(new GradientPaint(0, 0, Theme.blend(base, Color.WHITE, 0.22f), getWidth(), getHeight(), base.darker()));
        g2.fillOval(pad, pad, d, d);
        g2.setColor(Color.WHITE);
        g2.setFont(Theme.font(Font.BOLD, size * 0.44f));
        String ch = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(ch, (getWidth() - fm.stringWidth(ch)) / 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    c.setMinimumSize(new Dimension(size, size));
    c.setMaximumSize(new Dimension(size, size));
    return c;
  }

  void navigateTo(String pageName) {
    if (quickLook != null) quickLook.hide();
    if (!"Franchises".equals(pageName)) {
      openFranchise = null;
      openFranchiseRow = null;
    }
    streamsGen++;
    playGen++;
    pendingAutoPlay = null; // left the page: nothing starts by itself later
    // The title that was open starts at its top when it is opened again.
    if (pageMap.get("Details") instanceof JComponent d) d.putClientProperty("cs.pageContent", null);
    activePage = pageName;
    detailsItemId = null;
    customPage = false;
    jellyfin.invalidate();
    for (Map.Entry<String, Theme.RailButton> e : railButtons.entrySet()) {
      e.getValue().setActive(e.getKey().equals(pageName));
    }
    for (Map.Entry<String, Theme.ChipButton> e : topNavButtons.entrySet()) {
      e.getValue().setActive(e.getKey().equals(pageName));
    }
    if (sideRail != null) sideRail.repaint();
    if ("Discover".equals(pageName) && stalePages.contains("Discover")) {
      putPage(buildDiscoverPage(), "Discover");
    } else if ("Library".equals(pageName)) {
      putPage(buildLibraryPage(), "Library");
    } else if ("Home".equals(pageName)) {
      putPage(buildHomePage(), "Home");
    } else if ("Downloads".equals(pageName)) {
      putPage(downloadsUi.page(), "Downloads");
    } else if ("Watch Together".equals(pageName)) {
      putPage(buildWatchTogetherPage(), "Watch Together");
    } else if ("Franchises".equals(pageName) && !franchisesBuilt) {
      franchisesBuilt = true;
      putPage(buildFranchisesPage(), "Franchises");
    }
    pageCards.show(pageHost, pageName);
    pageHost.revalidate();
    pageHost.repaint();
    refreshGlobalMenu(); // the Go menu's check mark
  }

  // ---- hooks for JellyfinUi -------------------------------------------------

  JFrame frame() { return frame; }

  String activePage() { return activePage; }

  boolean isCustomPageShowing() { return customPage && activePlayer == null; }

  /** Shows a Jellyfin page in place of the current page (the rail keeps its active entry). */
  void showCustomPage(Component page) {
    putPage(page, "Jellyfin");
    detailsItemId = null;
    customPage = true;
    pageCards.show(pageHost, "Jellyfin");
    pageHost.revalidate();
    pageHost.repaint();
  }

  /** Rebuilds Home (Jellyfin rows changed); re-shows it only when it is the visible page. */
  void refreshHomeIfShowing() {
    if (pageMap.isEmpty()) return;
    staleNavigate.add("Home");
    refreshPages("Home");
  }

  // ---- Trakt ------------------------------------------------------------------

  /** Trakt sign-in / app changed: rebuild Settings and Home. */
  void traktChanged() {
    if (pageMap.isEmpty()) return;
    putPage(buildSettingsPage(), "Settings");
    putPage(buildHomePage(), "Home");
    if (detailsItemId == null && !customPage) navigateTo(activePage);
  }

  private boolean traktOn(String feature) {
    return trakt.signedIn() && !"false".equalsIgnoreCase(prefs.getProperty("trakt." + feature, "true"));
  }

  /** "movie" / "show" for an id the app knows, else null. */
  private static String traktTypeOf(String id) {
    Cinemeta.Meta meta = MediaCatalog.META.get(id);
    MediaCatalog.MediaCard c = meta != null ? meta.card() : MediaCatalog.byId(id);
    if (c == null) return null;
    return "Series".equalsIgnoreCase(c.type()) ? "show" : "movie";
  }

  /** Seeds KNOWN and Metahub poster URLs from synced watch-history entries so Library renders instantly. */
  private void seedHistoryCards(List<Trakt.HistoryEntry> entries) {
    if (entries == null) return;
    for (Trakt.HistoryEntry h : entries) {
      if (h == null || h.imdbId() == null || !h.imdbId().matches("tt\\d+")) continue;
      MediaCatalog.POSTERS.putIfAbsent(h.imdbId(),
          "https://images.metahub.space/poster/medium/" + h.imdbId() + "/img");
      if (!MediaCatalog.KNOWN.containsKey(h.imdbId())) {
        int hash = h.imdbId().hashCode();
        Color top = Color.getHSBColor(((hash >>> 8) & 0xFF) / 255f, 0.55f, 0.42f);
        Color bottom = Color.getHSBColor(((hash >>> 16) & 0xFF) / 255f, 0.45f, 0.14f);
        MediaCatalog.KNOWN.putIfAbsent(h.imdbId(), new MediaCatalog.MediaCard(
            h.imdbId(),
            h.title() == null || h.title().isBlank() ? h.imdbId() : h.title(),
            h.series() ? "Series" : "Movie",
            h.year(),
            "",
            "HD",
            "",
            "",
            "",
            null,
            null,
            null,
            0.0,
            top,
            bottom,
            null));
      }
    }
  }

  /** Alternative trackers changed: rebuild Settings, Library, and Home. */
  void trackersChanged() {
    seedHistoryCards(trackers.historyItems());
    if (pageMap.isEmpty()) return;
    putPage(buildSettingsPage(), "Settings");
    putPage(buildLibraryPage(), "Library");
    putPage(buildHomePage(), "Home");
    if (detailsItemId == null && !customPage) navigateTo(activePage);
  }

  /** Applies an ad-hoc import (e.g. Letterboxd CSV) to local watched/library state and refreshes Library. */
  void applyTrackerImport(Set<String> newWatched, List<Trakt.HistoryEntry> newHistory, Set<String> newWatchlist) {
    if (newHistory != null) seedHistoryCards(newHistory);
    boolean wChanged = false;
    if (newWatched != null) {
      for (String k : newWatched) if (watchedIds.add(k)) wChanged = true;
      if (wChanged) saveWatched();
    }
    if (newWatchlist != null && !newWatchlist.isEmpty()) {
      boolean lChanged = false;
      for (String id : newWatchlist) if (libraryIds.add(id)) lChanged = true;
      if (lChanged) saveLibrary();
    }
    refreshPages("Library");
    if (wChanged) refreshPages("Home", "Discover");
  }

  /** Syncs all connected alternative trackers (Simkl, MDBList, Letterboxd, MediaTracker, Ryot, Watcharr). */
  void trackersSync(java.util.function.Consumer<String> done) {
    if (trackersSyncing || !trackers.anyConnected()) {
      if (done != null) done.accept(trackersSyncing ? null : "No additional trackers connected");
      return;
    }
    trackersSyncing = true;
    Trackers.IO.execute(() -> {
      Trackers.SyncResult r = null;
      String err = null;
      try {
        r = trackers.syncAll();
      } catch (RuntimeException ex) {
        err = "Tracker sync failed: " + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
      }
      Trackers.SyncResult result = r;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        trackersSyncing = false;
        if (result != null && !trackers.isCurrent(result.profile())) {
          if (done != null) done.accept(null);
          trackersSync(null);
          return;
        }
        if (result != null) {
          seedHistoryCards(result.history());
          boolean watchedChanged = false;
          for (String key : result.watched()) {
            if (watchedIds.add(key)) watchedChanged = true;
          }
          if (watchedChanged) saveWatched();
          boolean libChanged = false;
          for (String id : result.watchlistAdd()) {
            if (libraryIds.add(id)) libChanged = true;
          }
          if (libChanged) saveLibrary();
          refreshPages("Library");
          if (watchedChanged) refreshPages("Home", "Discover");
        }
        if (done != null) done.accept(error != null ? error : result == null ? null : result.warning());
      });
    });
  }

  /**
   * Full Trakt sync in the background: watched marks, watchlist and Library, Up next. {@code done} (may be null)
   * gets null or an error message on the EDT.
   */
  void traktSync(java.util.function.Consumer<String> done) {
    if (traktSyncing || !trakt.signedIn()) {
      if (done != null) done.accept(traktSyncing ? null : "Not signed in to Trakt");
      return;
    }
    traktSyncing = true;
    Set<String> library = new LinkedHashSet<>(libraryIds);
    Map<String, String> types = new java.util.HashMap<>();
    for (String id : library) {
      String t = traktTypeOf(id);
      if (t != null) types.put(id, t);
    }
    // An unreadable Library would look empty and empty the Trakt watchlist with it.
    boolean syncWatchlist = traktOn("watchlist") && !libraryUnreadable;
    Trakt.IO.execute(() -> {
      Trakt.SyncResult r = null;
      String err = null;
      try {
        r = trakt.sync(syncWatchlist ? library : null, types::get);
      } catch (IOException | RuntimeException ex) {
        err = "Trakt sync failed: " + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
      }
      Trakt.SyncResult result = r;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        traktSyncing = false;
        // The profile or account changed while this ran: sync the current one instead.
        if (result != null && !trakt.isCurrent(result.profile())) {
          if (done != null) done.accept(null);
          traktSync(null);
          return;
        }
        boolean watchedChanged = false;
        boolean detailsMarksChanged = false;
        if (result != null) {
          if (traktOn("history")) {
            seedHistoryCards(result.history());
            String prefix = detailsItemId == null ? null : detailsItemId + ":";
            for (String key : result.watched()) {
              if (watchedIds.add(key)) {
                watchedChanged = true;
                if (prefix != null && (key.equals(detailsItemId) || key.startsWith(prefix))) {
                  detailsMarksChanged = true;
                }
              }
            }
            saveWatched();
          }
          if (syncWatchlist) {
            libraryIds.addAll(result.libraryAdd());
            libraryIds.removeAll(result.libraryRemove());
            saveLibrary();
          }
          ensureTraktMetas();
          refreshPages("Library");
          if (watchedChanged) refreshPages("Home", "Discover");
          else refreshHomeIfShowing();
          // The Details page open while the sync ran was built without these marks: rebuild it.
          if (detailsMarksChanged && detailsItem != null && detailsItemId != null
              && activePlayer == null && !customPage) {
            showDetailsPage(detailsItem, detailsSeason, null);
          }
        }
        if (done != null) done.accept(error != null ? error : result == null ? null : result.warning());
      });
    });
  }

  /** Marks a title ("tt1") or episode ("tt1:2:3") watched / unwatched and mirrors it to Trakt history. */
  private void setWatched(String key, boolean watched, boolean pushToTrakt) {
    setWatched(List.of(key), watched, pushToTrakt);
  }

  /** Several marks at once (a season): saved, redrawn and pushed once. */
  private void setWatched(List<String> keys, boolean watched, boolean pushToTrakt) {
    List<String> changed = new ArrayList<>();
    for (String key : keys) if (watched ? watchedIds.add(key) : watchedIds.remove(key)) changed.add(key);
    if (changed.isEmpty()) return;
    saveWatched();
    refreshPages("Home", "Discover", "Library");
    if (!pushToTrakt) return;
    List<Trakt.Ref> refs = new ArrayList<>();
    for (String key : changed) {
      if (key.startsWith("site:")) continue; // a site's own title: no tracker knows it
      String[] p = key.split(":");
      if (p.length == 3) {
        refs.add(Trakt.Ref.episode(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2])));
      } else {
        String t = traktTypeOf(key);
        refs.add("show".equals(t) ? Trakt.Ref.show(key) : Trakt.Ref.movie(key));
      }
    }
    if (refs.isEmpty()) return;
    if (traktOn("history")) {
      Trakt.IO.execute(() -> trakt.history(refs, watched));
    }
    if (trackers.anyConnected()) {
      String imdbId = refs.get(0).imdbId(); // one title: a season's episodes share it
      MediaCatalog.MediaCard card = MediaCatalog.byId(imdbId);
      String titleHint = card != null ? card.title() : imdbId;
      Trackers.IO.execute(() -> trackers.historyAll(refs, watched, titleHint));
    }
  }

  /** The Library changed in the app: follow on Trakt & connected tracker watchlists. */
  private void libraryChanged(String id, boolean nowIn) {
    if (id == null || !id.matches("tt\\d+")) return;
    String type = traktTypeOf(id);
    if (traktOn("watchlist")) {
      Trakt.IO.execute(() -> {
        String t = type != null ? type : trakt.lookupType(id);
        if (t != null) trakt.watchlist(new Trakt.Ref(t, id, 0, 0), nowIn);
      });
    }
    if (trackers.anyConnected()) {
      Trackers.IO.execute(() -> {
        String t = type != null ? type : "movie";
        trackers.watchlistAll(new Trakt.Ref(t, id, 0, 0), nowIn);
      });
    }
  }

  private final Set<String> traktMetaTried = new java.util.HashSet<>();

  /** Loads metadata (artwork, episodes) for Trakt Up next titles that aren't known yet. */
  private void ensureTraktMetas() {
    List<Trakt.UpNext> todo = new ArrayList<>();
    for (Trakt.UpNext u : trakt.upNext()) {
      if (!MediaCatalog.META.containsKey(u.imdbId()) && traktMetaTried.add(u.imdbId())) todo.add(u);
    }
    if (todo.isEmpty()) return;
    Thread t = new Thread(() -> {
      boolean any = false;
      for (Trakt.UpNext u : todo) {
        try {
          MediaCatalog.META.put(u.imdbId(), Cinemeta.meta(u.series() ? "series" : "movie", u.imdbId()));
          any = true;
        } catch (IOException | RuntimeException ignored) {
          // offline
        }
      }
      if (any) SwingUtilities.invokeLater(this::refreshHomeIfShowing);
    }, "cosmistream-trakt-meta");
    t.setDaemon(true);
    t.start();
  }

  /** Wires the player to Trakt scrobbling and subtitle add-ons. */
  private void installPlayerServices() {
    PlayerOverlay.services = new PlayerOverlay.Services() {
      @Override public void openExternal(String title, PlayerOverlay.Source source, TorrentStreamer.Stream torrent) {
        SwingUtilities.invokeLater(() -> playExternal(title, source, torrent));
      }
      @Override public String download(PlayerOverlay.DownloadRequest r) { return downloadPlaying(r); }
      @Override public void playerClosed(Object waiting) { downloads.startWaiting((Downloads.Item) waiting); }
      @Override public Path downloadFolder() { return CosmiStream.this.downloadFolder(); }
      @Override public void scrobble(String action, PlayerOverlay.Media media, double progress) {
        if (traktOn("scrobble")) {
          Object owner = trakt.profile();
          Trakt.IO.execute(() -> {
            boolean recorded = trakt.scrobble(action, media, progress);
            if (recorded && media.imdbId() != null) {
              String key = media.isEpisode() && media.season() != null && media.episode() != null
                  ? media.imdbId() + ":" + media.season() + ":" + media.episode() : media.isEpisode() ? null : media.imdbId();
              if (key != null) SwingUtilities.invokeLater(() -> {
                if (trakt.isCurrent(owner)) setWatched(key, true, false);
              });
            }
          });
        }
        if (trackers.anyConnected()) {
          Trackers.IO.execute(() -> trackers.scrobbleAll(action, media, progress));
        }
        if ("stop".equals(action) && anime.anyConnected()) {
          Trackers.IO.execute(() -> anime.onStop(media, progress));
        }
      }

      @Override public List<OnlineSubtitles.Sub> onlineSubtitles(PlayerOverlay.Media media) {
        List<OnlineSubtitles.Source> sources = OnlineSubtitles.sources(prefs, new ArrayList<>(stremioAddons), a -> isAddonEnabled(a));
        OnlineSubtitles.Query q = new OnlineSubtitles.Query(media.isEpisode() ? "series" : "movie", media.imdbId(),
            media.season(), media.episode(), media.localFile(), media.filename(), media.videoSize());
        return OnlineSubtitles.fetchAll(sources, q);
      }

      @Override public List<String> subtitleLanguages() { return OnlineSubtitles.preferredLanguages(prefs); }

      @Override public boolean autoLoadSubtitles() {
        return !"false".equalsIgnoreCase(prefs.getProperty(OnlineSubtitles.PREF_AUTOLOAD, "true"));
      }

      @Override public String ageRating(PlayerOverlay.Media media) {
        if ("false".equalsIgnoreCase(prefs.getProperty("player.rating", "true"))) return null;
        return trakt.certification(media.imdbId(), media.isEpisode());
      }
    };
  }

  /** Sign-in state changed: rebuild the pages that show Jellyfin content. */
  void jellyfinChanged() {
    if (pageMap.isEmpty()) return;
    putPage(buildSettingsPage(), "Settings");
    putPage(buildAddonsPage(), "Add-ons");
    putPage(buildHomePage(), "Home");
    putPage(buildLibraryPage(), "Library");
    rebuildDiscoverPage();
    if (detailsItemId == null && !customPage) navigateTo(activePage);
  }

  /** True when the list already has a row for this YouTube video. */
  private static boolean hasYouTubeVideo(List<MediaCatalog.StreamSource> rows, String videoId) {
    if (videoId == null) return false;
    for (MediaCatalog.StreamSource r : rows) if (videoId.equals(YouTube.videoIdOf(r.url()))) return true;
    return false;
  }

  /** Details-page row for an official YouTube upload ("YouTube · <channel> ✓"). */
  private static MediaCatalog.StreamSource youTubeSource(YouTube.VideoItem v) {
    String channel = (v.channel() == null ? "" : "\u00B7 " + v.channel()) + (Boolean.TRUE.equals(v.verified()) ? " \u2713" : "");
    String details = (v.durationSec() > 0 ? YouTube.duration(v.durationSec()) + "  \u00B7  " : "")
        + (v.views() >= 0 ? YouTube.count(v.views()) + " views  \u00B7  " : "")
        + (Boolean.TRUE.equals(v.verified()) ? "Official upload" : "YouTube upload") + " \u00B7 plays in CosmiStream";
    return new MediaCatalog.StreamSource("YouTube", channel, v.title(), details, "", 0, v.url());
  }

  /** A new playback is being prepared: whatever was still being resolved is dropped. */
  int newPlay() { return ++playGen; }

  boolean stillWanted(int gen) { return gen == playGen; }

  /** A source that couldn't start while the title before still covers the page: back to the page. */
  void leaveFinishedPlayer() {
    if (activePlayer != null) activePlayer.leave();
  }

  private void playYouTubeSource(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode, MediaCatalog.StreamSource src) {
    String ytId = YouTube.videoIdOf(src.url());
    if (ytId == null) {
      youtube.offerInstall(null);
      return;
    }
    boolean series = "Series".equalsIgnoreCase(item.type());
    PlayerOverlay.Media media = item.id() != null && item.id().matches("tt\\d+")
        ? new PlayerOverlay.Media(series ? "episode" : "movie", item.id(), episode != null ? episode.season() : null,
            episode != null ? episode.episode() : null, null, item.title(), null, null)
        : null;
    String channel = src.quality() == null ? null : src.quality().replace("\u00B7", "").replace("\u2713", "").trim();
    youtube.play(new YouTube.VideoItem(ytId, src.title(), channel, null, null, -1, -1, null, false), List.of(), -1, false, media,
        continueContext(item, episode));
  }

  private void playKodiDiscoveredStream(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode,
                                        KodiRuntime.DiscoveredStream ds) {
    int gen = ++playGen;
    String playTitle = item.title() + (episode != null ? " " + episode.code() : "");
    PlayerOverlay.Context ctx = continueContext(item, episode);
    toast("Resolving " + ds.addonName() + "\u2026", null, null);
    Thread t = new Thread(() -> {
      try {
        PlayerOverlay.Source resolved;
        if (ds.item().isDirectStream() && !ds.item().folder()) {
          resolved = KodiRuntime.toPlayerSource(ds.item(), ds.addonName());
        } else {
          resolved = KodiRuntime.resolveToPlayable(
              CONFIG_DIR, ds.addonId(), ds.addonName(), ds.item(), (heading, options) -> {
                final Integer[] picked = {null};
                try {
                  SwingUtilities.invokeAndWait(() -> {
                    if (gen != playGen) return;
                    List<String> before = java.util.Arrays.asList(resumePicks.split(","));
                    for (int i = 0; i < options.size(); i++) {
                      if (before.contains(LastSource.pickKey(options.get(i)))) {
                        picked[0] = i;
                        rememberPick(item.id(), episode, options.get(i)); // the run just recorded it without
                        return;
                      }
                    }
                    picked[0] = kodiBrowser.promptSelect(heading, options);
                    if (picked[0] != null && picked[0] >= 0 && picked[0] < options.size()) {
                      rememberPick(item.id(), episode, options.get(picked[0]));
                    }
                  });
                } catch (Exception ignored) {}
                return picked[0];
              });
        }
        if (resolved == null) { // user cancelled picker or moved away
          SwingUtilities.invokeLater(() -> {
            if (gen == playGen) leaveForSources(item, episode);
          });
          return;
        }
        SwingUtilities.invokeLater(() -> {
          if (gen != playGen) return;
          playInApp(playTitle, ds.addonName() + " \u00B7 " + ds.title(), resolved, null, ctx);
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          if (gen != playGen) return;
          leaveForSources(item, episode);
          showError("Couldn't play from " + ds.addonName() + ":\n" + ex.getMessage());
        });
      }
    }, "kodi-resolve-play");
    t.setDaemon(true);
    t.start();
  }

  /** Sources panel: cards for Kodi plugins that found nothing (off: the panel lists only providers with streams). */
  private static final boolean SHOW_EMPTY_KODI_CARDS = false;

  private void playCloudStreamDiscoveredStream(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode,
                                               CloudStreamStreamer.DiscoveredStream ds) {
    // A plugin row that is a YouTube video (often a youtube-nocookie.com embed): play it with the YouTube player
    // (yt-dlp), which the generic embed extractor can't do.
    String ytId = ds.link() == null ? YouTube.videoIdOf(ds.url()) : null;
    if (ytId != null) {
      playYouTubeSource(item, episode, new MediaCatalog.StreamSource("YouTube", ds.pluginName(), ds.title(),
          "via " + ds.pluginName(), "", 0, "https://www.youtube.com/watch?v=" + ytId));
      return;
    }
    int gen = ++playGen;
    String playTitle = item.title() + (episode != null ? " " + episode.code() : "");
    PlayerOverlay.Context ctx = continueContext(item, episode);
    toast("Resolving " + ds.pluginName() + "\u2026", null, null);
    Thread t = new Thread(() -> {
      try {
        PlayerOverlay.Source resolved = CloudStreamStreamer.resolveToPlayable(ds);
        SwingUtilities.invokeLater(() -> {
          if (gen != playGen) return;
          playInApp(playTitle, ds.pluginName() + " \u00B7 " + ds.title(), resolved, null, ctx);
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          if (gen != playGen) return;
          leaveForSources(item, episode);
          showError("Couldn't play from " + ds.pluginName() + ":\n" + ex.getMessage());
        });
      }
    }, "cloudstream-resolve-play");
    t.setDaemon(true);
    t.start();
  }

  /** Rebuilds the Settings page in place (e.g. after installing yt-dlp). */
  void refreshSettings() {
    if (pageMap.isEmpty()) return;
    putPage(buildSettingsPage(), "Settings");
  }

  void openJellyfinSettings() {
    activeSettingsSection = "Jellyfin";
    putPage(buildSettingsPage(), "Settings");
    navigateTo("Settings");
  }

  void playJellyfin(String title, String subtitle, PlayerOverlay.Source source, PlayerOverlay.Context ctx) {
    playInApp(title, subtitle, source, null, ctx);
  }

  private boolean pageFromTop;

  /** A page picked in the menu starts at its top; Back and refreshes keep its position ({@link #putPage}). */
  private void openFromMenu(String pageName) {
    pageFromTop = true;
    try {
      navigateTo(pageName);
    } finally {
      pageFromTop = false;
    }
  }

  /** What a rebuilt page shows; a rebuild with the same content keeps its scroll position. Null: always from the top. */
  private String pageContent(String name) {
    return switch (name) {
      case "Home" -> "Home";
      case "Library" -> "Library|" + libraryTypeFilter + "|" + librarySort;
      case "Settings" -> "Settings|" + activeSettingsSection + "|" + marketType + "|" + marketGrid;
      case "Add-ons" -> "Add-ons|" + addonTab + "|" + addonTypeFilter + "|" + addonSearch + "|" + marketType + "|" + marketGrid;
      default -> null;
    };
  }

  private void putPage(Component page, String name) {
    putPage(page, name, pageContent(name));
  }

  private void putPage(Component page, String name, String content) {
    Component old = pageMap.get(name);
    boolean keep = !pageFromTop && content != null && old instanceof JComponent o && old != page
        && content.equals(o.getClientProperty("cs.pageContent"));
    Map<String, Point> positions = keep ? Theme.scrollPositions(old) : null;
    if (page instanceof JComponent p) p.putClientProperty("cs.pageContent", content);
    stalePages.remove(name);
    swapPage(page, name);
    if (positions != null && !positions.isEmpty()) {
      if (pageHost.isShowing()) pageHost.validate(); // sizes first, so the page is never painted at its top
      Theme.restoreScrollPositions(page, positions);
    }
  }

  /** Shows a page that is still there as it was left; false when it isn't. */
  private boolean showKeptPage(String name, Object content) {
    if (!(pageMap.get(name) instanceof JComponent p) || !content.equals(p.getClientProperty("cs.pageContent"))) return false;
    if (quickLook != null) quickLook.hide();
    detailsItemId = null;
    customPage = true;
    pageCards.show(pageHost, name);
    pageHost.revalidate();
    pageHost.repaint();
    return true;
  }

  private void swapPage(Component page, String name) {
    Component old = pageMap.put(name, page);
    // Replacing the card that is showing must keep showing it (CardLayout would flip to another card).
    boolean wasShowing = old != null && old != page && old.getParent() == pageHost && old.isVisible();
    if (old != null && old != page) pageHost.remove(old);
    pageHost.add(page, name);
    if (wasShowing) {
      pageCards.show(pageHost, name);
      pageHost.revalidate();
      pageHost.repaint();
    }
  }

  private void rebuildPages() {
    pageHost.removeAll();
    pageMap.clear();
    putPage(buildHomePage(), "Home");
    putPage(buildDiscoverPage(), "Discover");
    putPage(buildLibraryPage(), "Library");
    putPage(downloadsUi.page(), "Downloads");
    putPage(buildCalendarPage(), "Calendar");
    putPage(buildIptvPage(), "Live TV");
    putPage(youtube.page(), "YouTube");
    putPage(documentaries.page(), "Documentaries");
    putPage(cartoons.page(), "Cartoons");
    // Built when first opened: it asks Wikidata, which shouldn't happen on every start.
    franchisesBuilt = "Franchises".equals(activePage); // rebuilt now only when it is the page being shown
    putPage(franchisesBuilt ? buildFranchisesPage() : new JPanel(), "Franchises");
    putPage(theater.page(), "Theater");
    putPage(radio.page(), "Radio");
    putPage(buildWatchTogetherPage(), "Watch Together");
    putPage(buildAddonsPage(), "Add-ons");
    putPage(buildSettingsPage(), "Settings");
  }

  private void rebuildDiscoverPage() {
    putPage(buildDiscoverPage(), "Discover");
    if ("Discover".equals(activePage)) {
      pageCards.show(pageHost, "Discover");
      pageHost.revalidate();
      pageHost.repaint();
    }
  }


  // =========================================================================
  // 3. HOME (full-bleed hero + Continue Watching + poster rows)
  // =========================================================================

  private JComponent buildHomePage() {
    if (isTvUi()) return buildTvHomePage();
    Theme.ScrollColumn content = new Theme.ScrollColumn();
    content.setBorder(Theme.pad(0, 0, 44, 0));

    int heroCount = Math.min(8, MediaCatalog.CATALOG.size());
    if (heroCount == 0) {
      heroAdvance = null;
      content.add(Box.createVerticalStrut(Theme.s(TOP_INSET + 8)));
      if (catalogStatus != null) content.add(catalogBanner());
      content.add(jellyfin.homeSection());
      return Theme.modernScroll(content, false);
    }
    content.add(buildHeroCarousel(heroCount));
    if (catalogStatus != null) content.add(catalogBanner());
    content.add(Box.createVerticalStrut(6));

    // Continue watching: titles played from add-on streams (per profile), plus offline samples with progress.
    final int[] cwWidth = {460};
    List<JComponent> cwCards = new ArrayList<>();
    restoreSiteCards();
    for (ContinueEntry ce : continueEntries()) {
      MediaCatalog.MediaCard card = MediaCatalog.byId(ce.id());
      Cinemeta.Meta meta = MediaCatalog.META.get(ce.id());
      if (meta != null) card = meta.card();
      if (card == null) continue;
      cwCards.add(buildContinueCard(card, ce, cwWidth, () -> stopWatching(ce)));
    }
    for (MediaCatalog.MediaCard c : MediaCatalog.CATALOG) {
      if (c.progress() > 0.0) cwCards.add(buildContinueCard(c, null, cwWidth, null));
    }
    ensureContinueMetas();
    if (!cwCards.isEmpty()) {
      content.add(rowHeader("Continue watching", () -> {
        libraryTypeFilter = "All";
        navigateTo("Library");
      }, 26f));
      JPanel cwRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      cwRow.setOpaque(false);
      cwRow.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD - 32));
      for (JComponent c : cwCards) {
        c.setBorder(Theme.pad(0, 0, 0, 32));
        cwRow.add(c);
      }
      JComponent cwScroller = horizontalScroller(cwRow, 380);
      cwScroller.setPreferredSize(null);
      JComponent cwWrap = new JPanel(new BorderLayout()) {
        @Override public Dimension getPreferredSize() {
          return new Dimension(Theme.s(800), cwWidth[0] * 9 / 16 + 86);
        }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
      };
      cwWrap.setOpaque(false);
      cwWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
      cwWrap.add(cwScroller, BorderLayout.CENTER);
      content.add(cwWrap);
      content.add(Box.createVerticalStrut(30));
    }
    JComponent traktRow = traktUpNextRow(cwWidth);
    if (traktRow != null) content.add(traktRow);
    JComponent localRow = downloadsUi.homeRow(profile);
    if (localRow != null) content.add(localRow);
    content.add(jellyfin.homeSection());

    // Add-on catalog rows from installed Stremio add-ons
    for (AddonCatalogRow row : addonHomeRows) {
      if (row.items().isEmpty()) continue;
      String heading = row.title().equalsIgnoreCase(row.addonName())
          ? row.title() : row.title() + "  \u00B7  " + row.addonName();
      content.add(rowHeader(heading, null));
      content.add(horizontalPosterStrip(row.items()));
      content.add(Box.createVerticalStrut(30));
    }

    List<MediaCatalog.MediaCard> movies = MediaCatalog.CATALOG.stream()
        .filter(c -> "Movie".equalsIgnoreCase(c.type()))
        .toList();
    content.add(rowHeader("Trending Movies", () -> { discoverType = "Movies"; discoverFilter = "All"; rebuildDiscoverPage(); navigateTo("Discover"); }));
    content.add(horizontalPosterStrip(movies));
    content.add(Box.createVerticalStrut(30));

    List<MediaCatalog.MediaCard> series = MediaCatalog.CATALOG.stream()
        .filter(c -> "Series".equalsIgnoreCase(c.type()))
        .toList();
    content.add(rowHeader("Popular Series", () -> { discoverType = "Series"; discoverFilter = "All"; rebuildDiscoverPage(); navigateTo("Discover"); }));
    content.add(horizontalPosterStrip(series));
    content.add(Box.createVerticalStrut(30));

    content.add(documentaries.homeCatalogRow());
    content.add(Box.createVerticalStrut(30));
    content.add(cartoons.homeCatalogRow());
    content.add(rowHeader("SuperCartoons", () -> navigateTo("Cartoons")));
    content.add(cartoons.homeRow(SIDE_PAD));
    content.add(Box.createVerticalStrut(30));
    content.add(rowHeader("Theater", () -> navigateTo("Theater")));
    content.add(theater.homeRow(SIDE_PAD));
    content.add(Box.createVerticalStrut(30));

    List<MediaCatalog.MediaCard> topRated = new ArrayList<>(MediaCatalog.CATALOG);
    topRated.sort(Comparator.comparing(MediaCatalog.MediaCard::rating).reversed());
    content.add(rowHeader("Top Rated", () -> { discoverType = "All"; discoverFilter = "All"; discoverSort = "Rating"; rebuildDiscoverPage(); navigateTo("Discover"); }));
    content.add(horizontalPosterStrip(topRated));

    JScrollPane sp = Theme.modernScroll(content, false);
    // Hero height follows the viewport height and the Continue watching cards its width (about three
    // across), so re-layout when the window is resized.
    sp.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
      private Dimension last;
      @Override public void componentResized(java.awt.event.ComponentEvent e) {
        Dimension d = sp.getViewport().getSize();
        if (!d.equals(last)) {
          last = d;
          int avail = Math.max(Theme.s(600), d.width - Theme.s(SIDE_PAD));
          cwWidth[0] = Math.max(300, Math.min(620, (int) (avail / 3.3) - 32));
          content.revalidate();
        }
      }
    });
    return sp;
  }

  /** "Up next (Trakt)": Trakt resume points and next episodes (titles already in Continue watching are skipped). */
  private JComponent traktUpNextRow(int[] cwWidth) {
    if (!traktOn("upnext")) return null;
    Set<String> inContinue = new java.util.HashSet<>();
    for (ContinueEntry ce : continueEntries()) inContinue.add(ce.id());
    List<JComponent> cards = new ArrayList<>();
    for (Trakt.UpNext u : trakt.upNext()) {
      if (inContinue.contains(u.imdbId()) || upNextHidden(u)) continue;
      Cinemeta.Meta meta = MediaCatalog.META.get(u.imdbId());
      MediaCatalog.MediaCard card = meta != null ? meta.card() : MediaCatalog.byId(u.imdbId());
      if (card == null) continue;
      double dur = 1000;
      ContinueEntry entry = new ContinueEntry(u.imdbId(), u.season(), u.episode(), u.progress() * dur, dur, u.at());
      cards.add(buildContinueCard(card, entry, cwWidth, () -> stopWatchingUpNext(u)));
      if (cards.size() >= 15) break;
    }
    ensureTraktMetas();
    if (cards.isEmpty()) return null;
    JPanel block = new JPanel() {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    block.setOpaque(false);
    block.setLayout(new BoxLayout(block, BoxLayout.Y_AXIS));
    block.setAlignmentX(Component.LEFT_ALIGNMENT);
    block.add(rowHeader("Up next (Trakt)", null, 26f));
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD - 32));
    for (JComponent c : cards) {
      c.setBorder(Theme.pad(0, 0, 0, 32));
      row.add(c);
    }
    JComponent scroller = horizontalScroller(row, 380);
    scroller.setPreferredSize(null);
    JComponent wrap = new JPanel(new BorderLayout()) {
      @Override public Dimension getPreferredSize() { return new Dimension(Theme.s(800), cwWidth[0] * 9 / 16 + 86); }
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    wrap.setOpaque(false);
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrap.add(scroller, BorderLayout.CENTER);
    block.add(wrap);
    block.add(Box.createVerticalStrut(30));
    return block;
  }

  // ---- 10-foot Cinema TV Home Page (Netflix / Prime Video / Max style on PC) ----

  private JComponent buildTvHomePage() {
    Theme.ScrollColumn content = new Theme.ScrollColumn();
    content.setBorder(Theme.pad(0, 0, 56, 0));

    int heroCount = Math.min(8, MediaCatalog.CATALOG.size());
    if (heroCount == 0) {
      heroAdvance = null;
      content.add(Box.createVerticalStrut(Theme.s(76)));
      if (catalogStatus != null) content.add(catalogBanner());
      content.add(jellyfin.homeSection());
      return Theme.modernScroll(content, false);
    }

    final MediaCatalog.MediaCard[] heroCur = {MediaCatalog.CATALOG.get(Math.floorMod(heroIndex, heroCount))};
    final int[] heroIdx = {Math.floorMod(heroIndex, heroCount)};
    final MediaCatalog.MediaCard[] previewOverride = {null};
    final Runnable[] refreshHero = {null};

    JComponent tvHero = buildTvHeroBanner(heroCount, heroCur, heroIdx, previewOverride, refreshHero);
    content.add(tvHero);
    if (catalogStatus != null) content.add(catalogBanner());
    content.add(Box.createVerticalStrut(10));

    final javax.swing.Timer[] previewTimer = {null};
    java.util.function.Consumer<MediaCatalog.MediaCard> onHoverPreview = card -> {
      // Like Android TV: once the focus rests on a card for 200 ms, and only while the banner is on screen.
      if (previewTimer[0] != null) previewTimer[0].stop();
      if (card == null || card == previewOverride[0]) return;
      previewTimer[0] = new javax.swing.Timer(200, e -> {
        if (!tvHero.isShowing() || tvHero.getVisibleRect().isEmpty()) return;
        previewOverride[0] = card;
        if (refreshHero[0] != null) refreshHero[0].run();
      });
      previewTimer[0].setRepeats(false);
      previewTimer[0].start();
    };

    // Top 10 Today (matching Android TV cinema row with oversized stylized rank numbers!)
    List<MediaCatalog.MediaCard> top10 = new ArrayList<>(MediaCatalog.CATALOG);
    top10.sort(Comparator.comparing(MediaCatalog.MediaCard::rating).reversed());
    if (top10.size() > 10) top10 = top10.subList(0, 10);
    if (!top10.isEmpty()) {
      content.add(rowHeader("Top 10 Today", () -> {
        discoverType = "All"; discoverFilter = "All"; discoverSort = "Rating"; rebuildDiscoverPage(); navigateTo("Discover");
      }, 24f));
      content.add(buildTvTop10Row(top10, onHoverPreview));
      content.add(Box.createVerticalStrut(28));
    }

    // Continue watching (16:9 cinema cards with generous height so nothing ever clips)
    final int[] cwWidth = {420};
    List<JComponent> cwCards = new ArrayList<>();
    restoreSiteCards();
    for (ContinueEntry ce : continueEntries()) {
      MediaCatalog.MediaCard card = MediaCatalog.byId(ce.id());
      Cinemeta.Meta meta = MediaCatalog.META.get(ce.id());
      if (meta != null) card = meta.card();
      if (card == null) continue;
      cwCards.add(buildContinueCard(card, ce, cwWidth, () -> stopWatching(ce)));
    }
    if (!cwCards.isEmpty()) {
      content.add(rowHeader("Continue watching", () -> { libraryTypeFilter = "All"; navigateTo("Library"); }, 24f));
      JPanel cwRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      cwRow.setOpaque(false);
      cwRow.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD - 28));
      for (JComponent c : cwCards) {
        c.setBorder(Theme.pad(0, 0, 0, 28));
        cwRow.add(c);
      }
      JComponent cwScroller = horizontalScroller(cwRow, 360);
      cwScroller.setPreferredSize(null);
      JComponent cwWrap = new JPanel(new BorderLayout()) {
        @Override public Dimension getPreferredSize() { return new Dimension(Theme.s(800), cwWidth[0] * 9 / 16 + 104); }
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
      };
      cwWrap.setOpaque(false);
      cwWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
      cwWrap.add(cwScroller, BorderLayout.CENTER);
      content.add(cwWrap);
      content.add(Box.createVerticalStrut(26));
    }

    JComponent traktRow = traktUpNextRow(cwWidth);
    if (traktRow != null) content.add(traktRow);
    content.add(jellyfin.homeSection());

    for (AddonCatalogRow row : addonHomeRows) {
      if (row.items().isEmpty()) continue;
      String heading = row.title().equalsIgnoreCase(row.addonName()) ? row.title() : row.title() + "  \u00B7  " + row.addonName();
      content.add(rowHeader(heading, null, 24f));
      content.add(buildTvPosterRow(row.items(), onHoverPreview));
      content.add(Box.createVerticalStrut(28));
    }

    List<MediaCatalog.MediaCard> movies = MediaCatalog.CATALOG.stream()
        .filter(c -> "Movie".equalsIgnoreCase(c.type())).toList();
    content.add(rowHeader("Trending Movies", () -> { discoverType = "Movies"; discoverFilter = "All"; rebuildDiscoverPage(); navigateTo("Discover"); }, 24f));
    content.add(buildTvPosterRow(movies, onHoverPreview));
    content.add(Box.createVerticalStrut(28));

    List<MediaCatalog.MediaCard> series = MediaCatalog.CATALOG.stream()
        .filter(c -> "Series".equalsIgnoreCase(c.type())).toList();
    content.add(rowHeader("Popular Series", () -> { discoverType = "Series"; discoverFilter = "All"; rebuildDiscoverPage(); navigateTo("Discover"); }, 24f));
    content.add(buildTvPosterRow(series, onHoverPreview));
    content.add(Box.createVerticalStrut(28));
    content.add(documentaries.homeCatalogRow());
    content.add(Box.createVerticalStrut(28));
    content.add(cartoons.homeCatalogRow());
    content.add(rowHeader("SuperCartoons", () -> navigateTo("Cartoons"), 24f));
    content.add(cartoons.homeRow(SIDE_PAD));
    content.add(Box.createVerticalStrut(28));
    content.add(rowHeader("Theater", () -> navigateTo("Theater"), 24f));
    content.add(theater.homeRow(SIDE_PAD));

    return Theme.modernScroll(content, false);
  }

  private JComponent buildTvHeroBanner(int count, MediaCatalog.MediaCard[] heroCur, int[] heroIdx,
                                       MediaCatalog.MediaCard[] previewOverride, Runnable[] refreshOut) {
    final MediaCatalog.MediaCard[] display = {heroCur[0]}; // what is drawn: it changes in the middle of the crossfade
    final float[] fade = {1f, 1f}; // opacity of the text and buttons, of the artwork
    JPanel left = new JPanel() {
      @Override public void paint(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        if (fade[0] < 1f) g2.setComposite(AlphaComposite.SrcOver.derive(fade[0]));
        super.paint(g2);
        g2.dispose();
      }
      @Override public void scrollRectToVisible(Rectangle aRect) {}
    };
    left.setOpaque(false);
    left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));

    JPanel hero = new JPanel(null) {
      @Override public boolean isOptimizedDrawingEnabled() { return false; }
      @Override public void scrollRectToVisible(Rectangle aRect) {}
      @Override public void doLayout() {
        Dimension lp = left.getPreferredSize();
        int padL = Theme.s(SIDE_PAD);
        int w = Math.min(Math.max(320, getWidth() - padL - 40), Math.max(lp.width, 580));
        int h = lp.height + 8;
        int y = Math.max(Theme.s(44), getHeight() - h - Theme.s(28));
        left.setBounds(padL, y, w, h);
      }
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth(), h = getHeight();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        Graphics2D art = (Graphics2D) g2.create();
        if (fade[1] < 1f) art.setComposite(AlphaComposite.SrcOver.derive(fade[1]));
        paintArt(art, display[0], 0, 0, w, h, true);
        art.dispose();
        // Strong Netflix-style left + bottom scrim so text & buttons are razor sharp
        g2.setPaint(new LinearGradientPaint(0f, 0f, (float) (w * 0.70), 0f,
            new float[]{0f, 0.35f, 0.72f, 1f},
            new Color[]{Theme.alpha(Theme.BG, 248), Theme.alpha(Theme.BG, 215), Theme.alpha(Theme.BG, 85), Theme.alpha(Theme.BG, 0)}));
        g2.fillRect(0, 0, (int) (w * 0.70) + 1, h);
        g2.setPaint(new LinearGradientPaint(0f, (float) (h * 0.52), 0f, (float) h,
            new float[]{0f, 0.65f, 1f},
            new Color[]{Theme.alpha(Theme.BG, 0), Theme.alpha(Theme.BG, 185), Theme.BG}));
        g2.fillRect(0, (int) (h * 0.52), w, h - (int) (h * 0.52) + 1);
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() {
        int fh = frame != null && frame.getHeight() > 0 ? frame.getHeight() : 820;
        int h = Math.max(460, Math.min(620, (int) (fh * 0.64)));
        return new Dimension(Theme.s(900), h);
      }
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    hero.setAlignmentX(Component.LEFT_ALIGNMENT);

    // Segment dashes
    JComponent dashes = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int dw = 24, gap = 6;
        for (int i = 0; i < count; i++) {
          g2.setColor(i == heroIdx[0] ? Theme.GOLD : Theme.alpha(Color.WHITE, 75));
          g2.fillRoundRect(i * (dw + gap), 0, dw, 4, 4, 4);
        }
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() { return new Dimension(count * 30, 8); }
      @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    };
    dashes.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(dashes);
    left.add(Box.createVerticalStrut(10));

    JLabel eyebrow = new JLabel();
    eyebrow.setFont(Theme.font(Font.BOLD, 12.5f));
    eyebrow.setForeground(Theme.GOLD);
    eyebrow.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(eyebrow);
    left.add(Box.createVerticalStrut(8));

    JComponent titleBox = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        MediaCatalog.MediaCard shown = display[0];
        if (!paintLogo((Graphics2D) g, shown, 0, 0, getWidth(), getHeight(), false, true)) {
          paintTitleText((Graphics2D) g, LocalTitles.of(shown), 0, 0, getWidth(), getHeight(), 44f, Color.WHITE);
        }
      }
      @Override public Dimension getPreferredSize() { return new Dimension(560, 108); }
      @Override public Dimension getMaximumSize() { return new Dimension(600, 112); }
    };
    titleBox.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(titleBox);
    left.add(Box.createVerticalStrut(10));

    JLabel meta = new JLabel();
    meta.setFont(Theme.font(Font.BOLD, 14.5f));
    meta.setForeground(Theme.alpha(Color.WHITE, 230));
    meta.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(meta);
    left.add(Box.createVerticalStrut(10));

    JLabel synopsis = new JLabel();
    synopsis.setFont(Theme.font(Font.PLAIN, 14.5f));
    synopsis.setForeground(Theme.alpha(Color.WHITE, 195));
    synopsis.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(synopsis);
    left.add(Box.createVerticalStrut(20));

    // Signature Netflix / Prime TV buttons: Solid white Play + Glass More info + Glass + My List
    JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
    btns.setOpaque(false);
    btns.setAlignmentX(Component.LEFT_ALIGNMENT);
    btns.setBorder(Theme.pad(0, -12, 0, 0));

    JButton playBtn = tvActionButton("Play", Theme.Icon.PLAY, true);
    JButton infoBtn = tvActionButton("More info", Theme.Icon.INFO, false);
    JButton listBtn = tvActionButton("+ Library", null, false);

    playBtn.addActionListener(e -> {
      MediaCatalog.MediaCard shown = previewOverride[0] != null ? previewOverride[0] : heroCur[0];
      playFromHome(shown);
    });
    infoBtn.addActionListener(e -> {
      MediaCatalog.MediaCard shown = previewOverride[0] != null ? previewOverride[0] : heroCur[0];
      showDetailsPage(shown, 1, null);
    });
    listBtn.addActionListener(e -> {
      MediaCatalog.MediaCard shown = previewOverride[0] != null ? previewOverride[0] : heroCur[0];
      boolean nowIn = !libraryIds.contains(shown.id());
      if (nowIn) libraryIds.add(shown.id()); else libraryIds.remove(shown.id());
      libraryChanged(shown.id(), nowIn);
      saveLibrary();
      listBtn.setText(nowIn ? "\u2713 In Library" : "+ Library");
      if (pageMap.containsKey("Library")) putPage(buildLibraryPage(), "Library");
    });
    btns.add(playBtn);
    btns.add(infoBtn);
    btns.add(listBtn);
    left.add(btns);

    Runnable bind = () -> {
      MediaCatalog.MediaCard shown = previewOverride[0] != null ? previewOverride[0] : heroCur[0];
      display[0] = shown;
      eyebrow.setText(previewOverride[0] != null ? "PREVIEW  \u00B7  " + shown.type().toUpperCase(Locale.ROOT)
          : "FEATURED  \u00B7  " + (heroIdx[0] + 1) + " / " + count);
      List<String> parts = new ArrayList<>();
      if (shown.rating() != null && !shown.rating().isBlank()) parts.add("\u2605 " + I18n.decimal(shown.rating().trim()));
      String g = genresOf(shown);
      if (!g.isBlank()) parts.add(g);
      parts.add(shown.type());
      if (shown.year() > 0) parts.add(String.valueOf(shown.year()));
      meta.setText(String.join("  \u00B7  ", parts));
      String syn = shown.synopsis() == null ? "" : shown.synopsis().trim();
      if (syn.length() > 190) syn = syn.substring(0, 187).trim() + "\u2026";
      synopsis.setText("<html><div style='width:460px'>" + syn.replace("&", "&amp;").replace("<", "&lt;") + "</div></html>");
      listBtn.setText(libraryIds.contains(shown.id()) ? "\u2713 In Library" : "+ Library");
      dashes.repaint();
      titleBox.repaint();
      hero.revalidate();
      hero.repaint();
    };
    // Android TV's crossfade: text out in 110 ms and in over 190, artwork dimmed in 120 ms and back over 240.
    final long[] fadeStart = {0};
    final float[] fadeFrom = {1f, 1f};
    final boolean[] bound = {true};
    javax.swing.Timer fader = new javax.swing.Timer(16, null);
    fader.addActionListener(e -> {
      float ms = hero.isShowing() ? (System.nanoTime() - fadeStart[0]) / 1_000_000f : 1000f;
      if (!bound[0] && ms >= 110f) { bound[0] = true; bind.run(); }
      fade[0] = ms < 110f ? fadeFrom[0] + (0.15f - fadeFrom[0]) * ms / 110f : Math.min(1f, 0.15f + 0.85f * (ms - 110f) / 190f);
      fade[1] = ms < 120f ? fadeFrom[1] + (0.45f - fadeFrom[1]) * ms / 120f : Math.min(1f, 0.45f + 0.55f * (ms - 120f) / 240f);
      if (ms >= 360f) fader.stop();
      hero.repaint();
    });
    Runnable crossfade = () -> {
      fadeFrom[0] = fade[0];
      fadeFrom[1] = fade[1];
      fadeStart[0] = System.nanoTime();
      bound[0] = false;
      fader.start();
    };
    refreshOut[0] = crossfade;
    bind.run();

    hero.add(left);
    hero.putClientProperty("cs.pageTop", true); // RemoteNav: back at its buttons, the page is at the top again
    heroView = hero;
    heroDashes = dashes;
    heroDashFill = () -> 0; // these dashes change with the title only
    heroAdvance = () -> {
      if (previewOverride[0] != null) return;
      heroIdx[0] = (heroIdx[0] + 1) % count;
      heroIndex = heroIdx[0];
      heroCur[0] = MediaCatalog.CATALOG.get(heroIdx[0]);
      crossfade.run();
    };
    return hero;
  }

  private JButton tvActionButton(String label, Theme.Icon icon, boolean solidWhite) {
    JButton b = new JButton(label) {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        boolean hov = getModel().isRollover() || isFocusOwner();
        if (solidWhite) {
          g2.setColor(hov ? new Color(235, 235, 235) : Color.WHITE);
          g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
        } else {
          g2.setColor(Theme.alpha(Color.WHITE, hov ? 78 : 48));
          g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
          g2.setColor(Theme.alpha(Color.WHITE, hov ? 180 : 80));
          g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
        }
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        int iconW = icon != null ? 20 : 0;
        int gap = icon != null ? 8 : 0;
        int tw = fm.stringWidth(getText());
        int totalW = iconW + gap + tw;
        int x = (getWidth() - totalW) / 2;
        Color fg = solidWhite ? Color.BLACK : Color.WHITE;
        if (icon != null) {
          Theme.drawIcon(g2, icon, x, (getHeight() - 18) / 2.0, 18, fg);
          x += iconW + gap;
        }
        g2.setColor(fg);
        g2.drawString(getText(), x, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
        g2.dispose();
      }
    };
    TvPop.attach(b, TvPop.BUTTON, true, null);
    b.setFont(Theme.font(Font.BOLD, 15.5f));
    b.setOpaque(false);
    b.setContentAreaFilled(false);
    b.setBorderPainted(false);
    b.setFocusPainted(false);
    b.setRolloverEnabled(true);
    b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    b.setPreferredSize(Theme.dim(solidWhite ? 132 : 148, 46));
    return b;
  }

  /** Oversized stylized rank numbers (1..10) behind crisp 2:3 posters — matches Android TV Top 10 row. */
  private JComponent buildTvTop10Row(List<MediaCatalog.MediaCard> items,
                                     java.util.function.Consumer<MediaCatalog.MediaCard> onHover) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, SIDE_PAD - 12, 0, SIDE_PAD));
    for (int i = 0; i < items.size(); i++) {
      final int rank = i + 1;
      MediaCatalog.MediaCard card = items.get(i);
      JPanel cell = new JPanel(null) {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          String num = String.valueOf(rank);
          Font f = Theme.font(Font.BOLD, rank >= 10 ? 116f : 148f);
          g2.setFont(f);
          g2.setColor(Theme.alpha(Color.WHITE, 46));
          g2.drawString(num, rank >= 10 ? 0 : 8, getHeight() - 26);
          g2.dispose();
        }
      };
      cell.setOpaque(false);
      int numOffset = rank >= 10 ? 64 : 52;
      int pw = 176, ph = 264;
      JComponent poster = buildTvPosterCard(card, pw, ph, onHover);
      poster.setBounds(numOffset, 6, pw, ph + 52);
      cell.add(poster);
      cell.setPreferredSize(new Dimension(numOffset + pw + 6, ph + 62));
      row.add(cell);
    }
    return horizontalScroller(row, 332);
  }

  private JComponent buildTvPosterRow(List<MediaCatalog.MediaCard> items,
                                      java.util.function.Consumer<MediaCatalog.MediaCard> onHover) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 18, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, SIDE_PAD - 16, 0, SIDE_PAD));
    for (MediaCatalog.MediaCard card : items) {
      row.add(buildTvPosterCard(card, 180, 270, onHover));
    }
    return horizontalScroller(row, 336);
  }

  /** Clean 2:3 cinema poster with Stremio-style 2-line title + meta caption; focused, the poster pops (TvPop). */
  private JComponent buildTvPosterCard(MediaCatalog.MediaCard card, int w, int h,
                                       java.util.function.Consumer<MediaCatalog.MediaCard> onHover) {
    boolean rated = card.rating() != null && !card.rating().isBlank();
    String meta = cardMetaText(card, rated);
    JPanel p = new JPanel(null) {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int cw = getWidth();
        int artH = h;
        java.awt.geom.RoundRectangle2D clip = new java.awt.geom.RoundRectangle2D.Double(3, 3, cw - 6, artH - 6, 16, 16);
        Graphics2D art = (Graphics2D) g2.create();
        art.clip(clip);
        paintArt(art, card, 3, 3, cw - 6, artH - 6, false);
        String cinema = cinemaBadge(card);
        if (cinema != null) paintCinemaBadge(art, cinema, 3 + Theme.s(8), artH - 3 - Theme.s(8), cw - 6 - Theme.s(16));
        art.dispose();
        // Stremio-style full-width 2-line caption underneath: bold title, then "★ rating • year • genres"
        g2.setFont(Theme.font(Font.BOLD, 14.5f));
        FontMetrics tf = g2.getFontMetrics();
        int ty = artH + 10 + tf.getAscent();
        g2.setColor(Theme.TEXT);
        g2.drawString(ellipsize(LocalTitles.of(card), tf, cw - 8), 4, ty);
        g2.setFont(Theme.font(Font.PLAIN, 12.5f));
        FontMetrics mf = g2.getFontMetrics();
        int my = ty + mf.getHeight() + 2;
        int star = rated ? 15 : 0;
        g2.setColor(Theme.TEXT_MUTED);
        if (rated) Theme.drawIcon(g2, Theme.Icon.STAR, 4, my - mf.getAscent() + 2, 11, Theme.TEXT_MUTED);
        g2.drawString(ellipsize(meta, mf, cw - 8 - star), 4 + star, my);
        g2.dispose();
      }
    };
    TvPop.attach(p, TvPop.POSTER, false, () -> new Rectangle(0, 0, p.getWidth(), h));
    p.setOpaque(false);
    p.setFocusable(true);
    p.setPreferredSize(new Dimension(w, h + 52));
    p.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    p.setToolTipText(Theme.plain(LocalTitles.of(card) + (card.year() > 0 ? " (" + card.year() + ")" : "")));
    p.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { if (onHover != null) onHover.accept(card); }
      @Override public void mouseClicked(MouseEvent e) { showDetailsPage(card, 1, null); }
    });
    p.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) {
        Theme.smoothScrollRectToVisible(p, new Rectangle(-24, -24, p.getWidth() + 48, p.getHeight() + 48));
        if (onHover != null) onHover.accept(card);
      }
    });
    p.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "open");
    p.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "open");
    p.getActionMap().put("open", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { showDetailsPage(card, 1, null); }
    });
    return p;
  }

  private JComponent horizontalPosterStrip(List<MediaCatalog.MediaCard> items) {
    boolean tv = isTvUi();
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, tv ? 18 : 14, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, SIDE_PAD - 18, 0, SIDE_PAD));
    int pw = tv ? 192 : 168;
    int ph = tv ? 344 : 304;
    for (MediaCatalog.MediaCard card : items) {
      JComponent poster = buildPosterCard(card);
      poster.setPreferredSize(Theme.dim(pw, ph));
      row.add(poster);
    }
    return horizontalScroller(row, ph + 10);
  }

  // ---- hero carousel --------------------------------------------------------

  private static final int HERO_ROTATE_MS = 8000;
  private static final int HERO_TICK_MS = 100;
  /** Auto-rotation clock: advances the visible hero; paused on hover, by the user, and off Home. */
  private javax.swing.Timer heroTimer;
  private boolean heroPaused;
  private int heroElapsed;
  /** Advances the hero that is currently built (null when Home has no hero). */
  private Runnable heroAdvance;
  private JComponent heroView;
  private JComponent heroDashes;

  /** Filled width of the running dash, and what was last repainted: most ticks move it by less than a pixel. */
  private java.util.function.IntSupplier heroDashFill = () -> 0;
  private int heroDashDrawn = -1;

  private void heroTick() {
    // Nothing turns in a minimised or hidden window.
    if (!frame.isShowing() || (frame.getExtendedState() & Frame.ICONIFIED) != 0) return;
    JComponent view = heroView;
    if (heroAdvance == null || view == null || !view.isShowing() || heroPaused) return;
    if (!"Home".equals(activePage) || detailsItemId != null || customPage || activePlayer != null) return;
    // Pause auto-rotation when scrolled down past the hero so Home never jumps or churns off-screen.
    if (view.getVisibleRect().height < 40) return;
    PointerInfo pi = MouseInfo.getPointerInfo();
    if (pi != null) {
      Point p = new Point(pi.getLocation());
      SwingUtilities.convertPointFromScreen(p, view);
      if (view.contains(p) && frame.isFocused()) return; // hovering: hold the current title
    }
    heroElapsed += HERO_TICK_MS;
    if (heroElapsed >= HERO_ROTATE_MS) {
      heroElapsed = 0;
      heroAdvance.run();
    } else if (heroDashes != null && heroDashFill.getAsInt() != heroDashDrawn) {
      heroDashDrawn = heroDashFill.getAsInt();
      heroDashes.repaint();
    }
  }

  private static final Color IMDB_YELLOW = new Color(245, 197, 24);

  /** Small yellow "IMDb" badge for rating lines. */
  static JComponent imdbBadge(float size) {
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(IMDB_YELLOW);
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 6, 6);
        g2.setColor(new Color(10, 10, 10));
        g2.setFont(Theme.font(Font.BOLD, size));
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString("IMDb", (getWidth() - fm.stringWidth("IMDb")) / 2f, (getHeight() + fm.getAscent() - fm.getDescent()) / 2f);
        g2.dispose();
      }
    };
    FontMetrics fm = c.getFontMetrics(Theme.font(Font.BOLD, size));
    Dimension d = new Dimension(fm.stringWidth("IMDb") + 12, Math.round(size + 9));
    c.setPreferredSize(d);
    c.setMaximumSize(d);
    c.setToolTipText("IMDb rating");
    return c;
  }

  /** All genres known for a title ("Action, Adventure, Drama"). */
  private static String genresOf(MediaCatalog.MediaCard item) {
    List<String> g = MediaCatalog.GENRES.get(item.id());
    if (g != null && !g.isEmpty()) return String.join(", ", I18n.genres(g));
    return item.genre() == null ? "" : I18n.genreList(item.genre(), ", ");
  }

  /** Runtime as "155 min" (series: per episode). */
  private static String runtimeLabel(MediaCatalog.MediaCard item) {
    int m = durationMinutes(item.duration());
    return m > 0 ? I18n.runtime(m) : (item.duration() == null ? "" : item.duration());
  }

  private static final Map<BufferedImage, Map<Integer, BufferedImage>> SILHOUETTES = new java.util.WeakHashMap<>();

  /** Logo alpha mask filled with one colour (title logos are mostly white; light themes need dark ink). */
  private static BufferedImage silhouette(BufferedImage src, Color ink) {
    Map<Integer, BufferedImage> inks = SILHOUETTES.computeIfAbsent(src, k -> new java.util.HashMap<>(2));
    BufferedImage cached = inks.get(ink.getRGB());
    if (cached != null) return cached;
    BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = out.createGraphics();
    g.drawImage(src, 0, 0, null);
    g.setComposite(AlphaComposite.SrcIn);
    g.setColor(ink);
    g.fillRect(0, 0, src.getWidth(), src.getHeight());
    g.dispose();
    inks.put(ink.getRGB(), out);
    return out;
  }

  /**
   * Paints a title's logo image fitted into (x, y, w, h), anchored left (or centered) and bottom; returns
   * false when the logo isn't available (yet), so callers can draw the title as text instead.
   */
  private static boolean paintLogo(Graphics2D g, MediaCatalog.MediaCard item, double x, double y, double w, double h,
                                   boolean center, boolean forceLight) {
    BufferedImage logo = Artwork.get(LocalTitles.logo(item.id(), item.title()));
    if (logo == null || logo.getColorModel().getTransparency() == java.awt.Transparency.OPAQUE) return false;
    double scale = Math.min(w / logo.getWidth(), h / logo.getHeight());
    int dw = (int) Math.round(logo.getWidth() * scale);
    int dh = (int) Math.round(logo.getHeight() * scale);
    int dx = (int) Math.round(center ? x + (w - dw) / 2 : x);
    int dy = (int) Math.round(center ? y + (h - dh) / 2 : y + h - dh);
    Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    BufferedImage img = Theme.isLight() && !forceLight ? silhouette(logo, Theme.TEXT) : logo;
    g2.drawImage(img, dx, dy, dw, dh, null);
    g2.dispose();
    return true;
  }

  /** Wrapped bold title text, bottom-aligned in the box (fallback for a missing logo). */
  private static void paintTitleText(Graphics2D g, String title, int x, int y, int w, int h, float size, Color color) {
    Graphics2D g2 = (Graphics2D) g.create();
    Theme.enableAA(g2);
    Font f = Theme.tracked(Font.BOLD, size, -0.01f);
    g2.setFont(f);
    FontMetrics fm = g2.getFontMetrics();
    while (fm.stringWidth(title) > w * 2 && f.getSize2D() > 28) {
      f = f.deriveFont(f.getSize2D() - 4f);
      g2.setFont(f);
      fm = g2.getFontMetrics();
    }
    List<String> lines = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    for (String word : title.split(" ")) {
      String test = cur.length() == 0 ? word : cur + " " + word;
      if (fm.stringWidth(test) > w && cur.length() > 0) {
        lines.add(cur.toString());
        cur = new StringBuilder(word);
      } else {
        cur = new StringBuilder(test);
      }
    }
    if (cur.length() > 0) lines.add(cur.toString());
    if (lines.size() > 2) {
      lines = new ArrayList<>(lines.subList(0, 2));
      lines.set(1, ellipsize(lines.get(1) + " …", fm, w));
    }
    int lh = fm.getAscent() + fm.getDescent() - 4;
    int base = y + h - fm.getDescent() - (lines.size() - 1) * lh;
    g2.setColor(color);
    for (int i = 0; i < lines.size(); i++) g2.drawString(lines.get(i), x, base + i * lh);
    g2.dispose();
  }

  private JComponent buildHeroCarousel(int count) {
    final MediaCatalog.MediaCard[] cur = {MediaCatalog.CATALOG.get(Math.floorMod(heroIndex, count))};
    final MediaCatalog.MediaCard[] prev = {null};
    final long[] fadeStart = {0};
    final int fadeMs = 450;
    javax.swing.Timer fade = new javax.swing.Timer(16, null);

    JPanel left = new JPanel() {
      @Override public void scrollRectToVisible(Rectangle aRect) {}
    };
    left.setOpaque(false);
    left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));

    JPanel hero = new JPanel(null) {
      @Override public boolean isOptimizedDrawingEnabled() { return false; }
      @Override public void scrollRectToVisible(Rectangle aRect) {}

      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        float t = prev[0] == null ? 1f : Math.min(1f, (System.currentTimeMillis() - fadeStart[0]) / (float) fadeMs);
        if (t < 1f) {
          paintHeroLayer(g2, prev[0], w, h);
          g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, t));
        }
        paintHeroLayer(g2, cur[0], w, h);
        g2.dispose();
      }

      @Override public Dimension getPreferredSize() {
        JViewport vp = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
        int vh = (vp != null && vp.getHeight() > 0) ? vp.getHeight() : 820;
        int h = (int) Math.max(540, Math.min(860, vh * 0.63));
        return new Dimension(Theme.s(800), h);
      }

      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    hero.setAlignmentX(Component.LEFT_ALIGNMENT);
    fade.addActionListener(e -> {
      hero.repaint();
      if (System.currentTimeMillis() - fadeStart[0] >= fadeMs) {
        fade.stop();
        prev[0] = null;
      }
    });

    // ---- bottom-right controls: prev, one dash per title, next, pause/play ----
    JComponent dashes = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int active = Math.floorMod(heroIndex, count);
        int x = 0;
        int y = getHeight() / 2 - 2;
        for (int i = 0; i < count; i++) {
          int segW = i == active ? 52 : 30;
          g2.setColor(Theme.alpha(Theme.TEXT, i == active ? 70 : 60));
          g2.fillRoundRect(x, y, segW, 4, 4, 4);
          if (i == active) {
            float p = heroPaused ? 1f : Math.min(1f, heroElapsed / (float) HERO_ROTATE_MS);
            g2.setColor(Theme.TEXT);
            g2.fillRoundRect(x, y, Math.max(4, Math.round(segW * (heroPaused ? 1f : 0.25f + 0.75f * p))), 4, 4, 4);
          }
          x += segW + 8;
        }
        g2.dispose();
      }
    };
    Dimension dashSize = new Dimension(count * 38 + 22 - 8, Theme.s(24));
    dashes.setPreferredSize(dashSize);
    dashes.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    dashes.setToolTipText("Featured titles");
    heroDashes = dashes;
    heroDashFill = () -> Math.round(52 * (0.25f + 0.75f * Math.min(1f, heroElapsed / (float) HERO_ROTATE_MS)));

    Theme.CircleIconButton prevBtn = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT, "Previous", 40);
    Theme.CircleIconButton nextBtn = new Theme.CircleIconButton(Theme.Icon.CHEVRON_RIGHT, "Next", 40);
    Theme.CircleIconButton pauseBtn = new Theme.CircleIconButton(heroPaused ? Theme.Icon.PLAY : Theme.Icon.PAUSE,
        heroPaused ? "Resume rotation" : "Pause rotation", 40);

    java.util.function.IntConsumer show = idx -> {
      int target = Math.floorMod(idx, count);
      if (target == Math.floorMod(heroIndex, count) && prev[0] == null && left.getComponentCount() > 0) return;
      heroIndex = target;
      heroElapsed = 0;
      MediaCatalog.MediaCard next = MediaCatalog.CATALOG.size() > target ? MediaCatalog.CATALOG.get(target) : cur[0];
      if (next != cur[0] && left.getComponentCount() > 0) {
        prev[0] = cur[0];
        fadeStart[0] = System.currentTimeMillis();
        fade.restart();
      }
      cur[0] = next;
      fillHeroInfo(left, next);
      hero.revalidate();
      hero.repaint();
    };
    prevBtn.addActionListener(e -> show.accept(heroIndex - 1));
    nextBtn.addActionListener(e -> show.accept(heroIndex + 1));
    pauseBtn.addActionListener(e -> {
      heroPaused = !heroPaused;
      pauseBtn.setKind(heroPaused ? Theme.Icon.PLAY : Theme.Icon.PAUSE);
      pauseBtn.setToolTipText(heroPaused ? "Resume rotation" : "Pause rotation");
      dashes.repaint();
    });
    dashes.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        int active = Math.floorMod(heroIndex, count);
        int x = 0;
        for (int i = 0; i < count; i++) {
          int segW = i == active ? 52 : 30;
          if (e.getX() < x + segW + 4) { show.accept(i); return; }
          x += segW + 8;
        }
      }
    });

    JPanel controls = new JPanel();
    controls.setOpaque(false);
    controls.setLayout(new BoxLayout(controls, BoxLayout.X_AXIS));
    controls.add(prevBtn);
    controls.add(Box.createHorizontalStrut(14));
    controls.add(dashes);
    controls.add(Box.createHorizontalStrut(14));
    controls.add(nextBtn);
    controls.add(Box.createHorizontalStrut(14));
    controls.add(pauseBtn);

    hero.setLayout(new LayoutManager() {
      @Override public void addLayoutComponent(String name, Component comp) {}
      @Override public void removeLayoutComponent(Component comp) {}
      @Override public Dimension preferredLayoutSize(Container parent) { return hero.getPreferredSize(); }
      @Override public Dimension minimumLayoutSize(Container parent) { return Theme.dim(400, 400); }
      @Override public void layoutContainer(Container parent) {
        int w = hero.getWidth();
        int h = hero.getHeight();
        int lw = Math.min(Math.max(Theme.s(520), (int) (w * 0.42)), w - Theme.s(SIDE_PAD) * 2);
        left.setSize(lw, 10);
        Dimension lp = left.getPreferredSize();
        int bottom = h - 40;
        left.setBounds(Theme.s(SIDE_PAD + 4), Math.max(Theme.s(TOP_INSET + 10), bottom - lp.height), lw, lp.height);
        Dimension cp = controls.getPreferredSize();
        controls.setBounds(w - Theme.s(SIDE_PAD) - cp.width, bottom - cp.height - Theme.s(20), cp.width, cp.height);
      }
    });
    hero.add(controls);
    hero.add(left);

    heroView = hero;
    heroAdvance = () -> show.accept(heroIndex + 1);
    if (heroTimer == null) {
      heroTimer = new javax.swing.Timer(HERO_TICK_MS, e -> heroTick());
      heroTimer.start();
    }
    fillHeroInfo(left, cur[0]);
    return hero;
  }

  private record HeroKey(MediaCatalog.MediaCard item, BufferedImage art, int w, int h, int dw, int dh, int bg,
                         boolean light) {}

  /** The current title and the one fading out. */
  private final Map<HeroKey, BufferedImage> heroLayers = new LinkedHashMap<>(4, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<HeroKey, BufferedImage> eldest) { return size() > 2; }
  };

  /**
   * One hero title's artwork under its scrims, composed once at device scale: the dashes repaint over it many times a
   * second, which is then a blit instead of a scaled backdrop and four gradients. Fading between two such layers
   * gives the same picture as fading the artwork under the scrims.
   */
  private void paintHeroLayer(Graphics2D g, MediaCatalog.MediaCard item, int w, int h) {
    if (w <= 0 || h <= 0) return;
    java.awt.geom.AffineTransform at = g.getTransform();
    int dw = (int) Math.ceil(w * at.getScaleX()), dh = (int) Math.ceil(h * at.getScaleY());
    Color bg = Theme.BG;
    boolean light = Theme.isLight();
    HeroKey key = new HeroKey(item, artImage(item, w, h, true), w, h, dw, dh, bg.getRGB(), light);
    BufferedImage layer = heroLayers.get(key);
    if (layer == null) {
      layer = g.getDeviceConfiguration().createCompatibleImage(dw, dh, java.awt.Transparency.OPAQUE);
      Graphics2D g2 = layer.createGraphics();
      Theme.enableAA(g2);
      g2.scale(at.getScaleX(), at.getScaleY());
      g2.setColor(bg);
      g2.fillRect(0, 0, w, h);
      paintArt(g2, item, 0, 0, w, h, true);
      // Darken: left-to-right scrim behind the text, a bottom fade into the page, a light top fade for the bar.
      g2.setPaint(new LinearGradientPaint(0f, 0f, (float) (w * 0.72), 0f,
          new float[]{0f, 0.3f, 0.62f, 1f},
          new Color[]{Theme.alpha(bg, light ? 245 : 235), Theme.alpha(bg, light ? 215 : 190),
              Theme.alpha(bg, light ? 110 : 70), Theme.alpha(bg, 0)}));
      g2.fillRect(0, 0, (int) (w * 0.72) + 1, h);
      g2.setColor(Theme.alpha(bg, light ? 40 : 60));
      g2.fillRect(0, 0, w, h);
      g2.setPaint(new LinearGradientPaint(0f, (float) (h * 0.48), 0f, (float) h,
          new float[]{0f, 0.6f, 1f}, new Color[]{Theme.alpha(bg, 0), Theme.alpha(bg, 175), bg}));
      g2.fillRect(0, (int) (h * 0.48), w, h - (int) (h * 0.48) + 1);
      g2.setPaint(new GradientPaint(0, 0, Theme.alpha(bg, 130), 0, 150, Theme.alpha(bg, 0)));
      g2.fillRect(0, 0, w, 150);
      g2.dispose();
      heroLayers.put(key, layer);
    }
    Graphics2D d = (Graphics2D) g.create();
    d.setTransform(java.awt.geom.AffineTransform.getTranslateInstance(
        Math.round(at.getTranslateX()), Math.round(at.getTranslateY())));
    d.drawImage(layer, 0, 0, null);
    d.dispose();
  }

  /** Logo (or title), meta line, synopsis and the Watch / Library / Trailer actions for one hero title. */
  private void fillHeroInfo(JPanel left, MediaCatalog.MediaCard item) {
    left.removeAll();

    JComponent logo = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int lw = Math.min(getWidth(), 460);
        if (!paintLogo(g2, item, 0, 0, lw, getHeight(), false, false)) {
          String title = LocalTitles.of(item);
          paintTitleText(g2, title, 0, 0, getWidth(), getHeight(), title.length() > 18 ? 54f : 68f, Theme.TEXT);
        }
        g2.dispose();
      }
    };
    logo.setAlignmentX(Component.LEFT_ALIGNMENT);
    logo.setPreferredSize(Theme.dim(460, 168));
    logo.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(168)));
    logo.setToolTipText(Theme.plain(LocalTitles.of(item)));
    left.add(logo);
    left.add(Box.createVerticalStrut(26));

    JPanel meta = new JPanel();
    meta.setOpaque(false);
    meta.setLayout(new BoxLayout(meta, BoxLayout.X_AXIS));
    meta.setAlignmentX(Component.LEFT_ALIGNMENT);
    java.util.function.BiConsumer<String, Font> part = (text, font) -> {
      if (text == null || text.isBlank()) return;
      if (meta.getComponentCount() > 0) meta.add(Box.createHorizontalStrut(30));
      JLabel l = new JLabel(Theme.plain(text));
      l.setFont(font);
      l.setForeground(Theme.TEXT);
      meta.add(l);
    };
    part.accept(item.year() > 0 ? String.valueOf(item.year()) : null, Theme.font(Font.BOLD, 19f));
    part.accept(runtimeLabel(item), Theme.font(Font.BOLD, 19f));
    if (item.rating() != null && !item.rating().isBlank()) {
      part.accept(I18n.decimal(item.rating().trim()), Theme.font(Font.BOLD, 16.5f));
      meta.add(Box.createHorizontalStrut(10));
      meta.add(imdbBadge(11.5f));
    }
    String genres = genresOf(item);
    if (!genres.isBlank()) {
      meta.add(Box.createHorizontalStrut(30));
      JLabel gl = new JLabel(Theme.plain(genres));
      gl.setFont(Theme.font(Font.PLAIN, 17f));
      gl.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.12f));
      meta.add(gl);
    }
    meta.setMaximumSize(new Dimension(Integer.MAX_VALUE, meta.getPreferredSize().height));
    left.add(meta);
    left.add(Box.createVerticalStrut(20));

    JTextArea syn = new JTextArea(item.synopsis()) {
      @Override public void scrollRectToVisible(Rectangle aRect) {}
    };
    if (syn.getCaret() instanceof javax.swing.text.DefaultCaret dc) {
      dc.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
    }
    syn.setEditable(false);
    syn.setFocusable(false);
    syn.setOpaque(false);
    syn.setLineWrap(true);
    syn.setWrapStyleWord(true);
    syn.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.16f));
    syn.setFont(Theme.font(Font.PLAIN, 16.5f));
    syn.setAlignmentX(Component.LEFT_ALIGNMENT);
    int synW = 640;
    syn.setSize(new Dimension(synW, Theme.s(400)));
    int lineH = syn.getFontMetrics(syn.getFont()).getHeight();
    int synH = Math.min(syn.getPreferredSize().height, lineH * 3);
    syn.setPreferredSize(new Dimension(synW, synH));
    syn.setMaximumSize(new Dimension(synW, synH));
    if (!item.synopsis().isBlank()) {
      left.add(syn);
      left.add(Box.createVerticalStrut(30));
      // Same three lines, in the metadata / interface language once found (the hero may have moved on by then).
      localizedPlot(item, "series".equalsIgnoreCase(item.type()), text -> {
        if (!syn.isDisplayable() || syn.getParent() != left) return;
        syn.setText(text);
      });
    }

    JPanel actions = new JPanel();
    actions.setOpaque(false);
    actions.setLayout(new BoxLayout(actions, BoxLayout.X_AXIS));
    actions.setAlignmentX(Component.LEFT_ALIGNMENT);

    Theme.PillButton watch = new Theme.PillButton("Watch", Theme.PillButton.Style.PRIMARY_GOLD);
    watch.setFont(Theme.font(Font.BOLD, 18f));
    watch.setBorder(Theme.pad(17, 34, 17, 40));
    watch.setIconTextGap(14);
    watch.withIcon(Theme.Icon.PLAY);
    watch.setToolTipText("Watch " + LocalTitles.of(item));
    watch.addActionListener(e -> openPlayer(item));
    actions.add(watch);
    actions.add(Box.createHorizontalStrut(20));

    boolean inLib = libraryIds.contains(item.id());
    Theme.CircleIconButton lib = new Theme.CircleIconButton(inLib ? Theme.Icon.CHECK : Theme.Icon.LIBRARY,
        inLib ? "In your Library (click to remove)" : "Add to Library", 60);
    lib.setActive(inLib);
    lib.getAccessibleContext().setAccessibleName("Library");
    lib.addActionListener(e -> {
      boolean nowIn = !libraryIds.contains(item.id());
      if (nowIn) libraryIds.add(item.id()); else libraryIds.remove(item.id());
      libraryChanged(item.id(), nowIn);
      lib.setKind(nowIn ? Theme.Icon.CHECK : Theme.Icon.LIBRARY);
      lib.setActive(nowIn);
      lib.setToolTipText(nowIn ? "In your Library (click to remove)" : "Add to Library");
      saveLibrary();
      calendarFetched.remove(item.id());
    });
    actions.add(lib);

    String trailer = MediaCatalog.TRAILERS.get(item.id());
    if (trailer != null) {
      Theme.CircleIconButton tr = new Theme.CircleIconButton(Theme.Icon.FILM,
          YtDlp.available() ? "Watch the trailer" : "Watch the trailer on YouTube", 60);
      tr.getAccessibleContext().setAccessibleName("Trailer");
      tr.addActionListener(e -> {
        // In the app's player via yt-dlp; without yt-dlp fall back to the browser rather than nagging to install.
        // No Media: a trailer must not be scrobbled to Trakt as the title itself.
        if (YtDlp.available()) {
          youtube.play(new YouTube.VideoItem(trailer, item.title() + " · Trailer", null, null, null, -1, -1, null, false),
              List.of(), 0, false, null);
        } else {
          AutoUpdateClient.openUrl(YouTube.watchUrl(trailer));
        }
      });
      actions.add(Box.createHorizontalStrut(18));
      actions.add(tr);
    }
    actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, actions.getPreferredSize().height));
    left.add(actions);
  }

  /** Parses "42m" / "1h 54m" into minutes (0 when unknown). */
  private static int durationMinutes(String d) {
    if (d == null) return 0;
    int mins = 0;
    java.util.regex.Matcher h = java.util.regex.Pattern.compile("(\\d+)\\s*h").matcher(d);
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*m").matcher(d);
    if (h.find()) mins += Integer.parseInt(h.group(1)) * 60;
    if (m.find()) mins += Integer.parseInt(m.group(1));
    return mins;
  }

  // ---- Continue watching ------------------------------------------------------

  /** A title played from an add-on stream: where the profile left off (season/episode 0 for movies). */
  record ContinueEntry(String id, int season, int episode, double position, double duration, long at) {
    double progress() { return duration > 0 ? Math.max(0, Math.min(1, position / duration)) : 0; }
    String encode() {
      return id + "," + season + "," + episode + "," + Math.round(position) + "," + Math.round(duration) + "," + at;
    }
    static ContinueEntry decode(String s) {
      String[] p = s.split(",");
      if (p.length != 6 || p[0].isBlank()) return null;
      try {
        return new ContinueEntry(p[0], Integer.parseInt(p[1]), Integer.parseInt(p[2]),
            Double.parseDouble(p[3]), Double.parseDouble(p[4]), Long.parseLong(p[5]));
      } catch (NumberFormatException ex) {
        return null;
      }
    }
  }

  /** Playback progress in [0, 1] for a specific episode (or movie when season == 0), else 0. */
  private double episodeProgressFor(String itemId, int season, int episode) {
    if (itemId == null || itemId.isBlank()) return 0.0;
    for (ContinueEntry e : continueEntries()) {
      if (itemId.equals(e.id()) && e.season() == season && e.episode() == episode) return e.progress();
    }
    return 0.0;
  }

  /** Marks every episode in {@code season} of {@code item} watched or unwatched. */
  private void setSeasonWatched(MediaCatalog.MediaCard item, int season, boolean watched) {
    List<MediaCatalog.EpisodeItem> eps = MediaCatalog.episodesFor(item, season);
    if (eps.isEmpty()) return;
    List<String> keys = new ArrayList<>();
    for (MediaCatalog.EpisodeItem ep : eps) keys.add(item.id() + ":" + ep.season() + ":" + ep.episode());
    setWatched(keys, watched, true);
  }

  private static final int CONTINUE_MAX = 20;

  private String continueKey() { return "continue." + profile; }

  /** Newest first. */
  private List<ContinueEntry> continueEntries() {
    List<ContinueEntry> out = new ArrayList<>();
    for (String s : prefs.getProperty(continueKey(), "").split(";")) {
      ContinueEntry e = ContinueEntry.decode(s.trim());
      if (e != null) out.add(e);
    }
    out.sort(Comparator.comparingLong(ContinueEntry::at).reversed());
    return out;
  }

  private void saveContinue(ContinueEntry entry, boolean remove) {
    List<ContinueEntry> list = continueEntries();
    list.removeIf(e -> e.id().equals(entry.id()));
    if (!remove) list.add(0, entry);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < list.size() && i < CONTINUE_MAX; i++) {
      if (sb.length() > 0) sb.append(';');
      sb.append(list.get(i).encode());
    }
    prefs.setProperty(continueKey(), sb.toString());
    savePrefs();
  }

  /**
   * Player context for an add-on stream of a Cinemeta title: remembers the position for Continue watching
   * (finished movies drop out; series stay so new episodes show up).
   */
  private PlayerOverlay.Context continueContext(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep) {
    return continueContext(item, ep, null, null);
  }

  /**
   * The next released episode after S{@code s}E{@code e}: the next one in the season, else the first of the next
   * season; null when there is none (yet).
   */
  private static MediaCatalog.EpisodeItem nextEpisodeAfter(MediaCatalog.MediaCard item, int s, int e) {
    MediaCatalog.EpisodeItem next = null;
    for (MediaCatalog.EpisodeItem x : MediaCatalog.episodesFor(item, s)) {
      if (x.episode() > e && (next == null || x.episode() < next.episode())) next = x;
    }
    if (next == null) {
      for (MediaCatalog.EpisodeItem x : MediaCatalog.episodesFor(item, s + 1)) {
        if (x.episode() >= 1 && (next == null || x.episode() < next.episode())) next = x;
      }
    }
    if (next == null) return null;
    Cinemeta.Meta meta = MediaCatalog.META.get(item.id());
    if (meta != null) {
      for (Cinemeta.Release r : meta.releases()) {
        if (r.season() == next.season() && r.episode() == next.episode() && r.released() != null
            && r.released().isAfter(java.time.Instant.now())) return null; // not out yet
      }
    }
    return next;
  }

  /** As above; {@code provider} / {@code resolution} of the playing stream steer Up next to the same kind. */
  private PlayerOverlay.Context continueContext(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep,
                                                String provider, String resolution) {
    if (item == null || item.id() == null || item.id().isBlank() || MediaCatalog.isSample(item)) return null;
    int season = ep != null ? ep.season() : 0;
    int episode = ep != null ? ep.episode() : 0;
    double[] last = {0, 0};
    // Where this title / episode was left off (any stream source): playback resumes there.
    double resume = 0;
    for (ContinueEntry e : continueEntries()) {
      if (!e.id().equals(item.id()) || e.season() != season || e.episode() != episode) continue;
      if (e.position() > 5 && (e.duration() <= 0 || e.position() < e.duration() * 0.95)) {
        resume = e.position();
        last[1] = e.duration();
      }
      break;
    }
    double resumeAt = resume;
    long[] lastSave = {0};
    String rowKey = startingRowKey;
    List<JComponent> sourceRows = rowKey == null ? List.of() : fallbackRows;
    PlayerOverlay.Media media = new PlayerOverlay.Media(ep != null ? "episode" : "movie", item.id(),
        ep != null ? season : null, ep != null ? episode : null, null, item.title(), null, null);
    return new PlayerOverlay.Context() {
      @Override public PlayerOverlay.Media media() { return media; }
      @Override public double resumePosition() { return resumeAt; }
      @Override public List<PlayerOverlay.SourceRow> sources() {
        if (rowKey == null) return List.of();
        if (sourceRows == fallbackRows) flushStreamRows.run(); // answers that came while the player covered the page
        List<PlayerOverlay.SourceRow> out = new ArrayList<>();
        for (JComponent r : sourceRows) {
          if (!(r.getClientProperty("cosmistream.play") instanceof Runnable run)) continue;
          out.add(new PlayerOverlay.SourceRow((String) r.getClientProperty("cosmistream.label"),
              (String) r.getClientProperty("cosmistream.details"), rowKey.equals(r.getClientProperty("cosmistream.key")), run));
        }
        return out;
      }
      @Override public void switchSource(PlayerOverlay.SourceRow row, double positionSec, double durationSec) {
        // The new player starts where this one is.
        if (positionSec > 5) {
          saveContinue(new ContinueEntry(item.id(), season, episode, positionSec, durationSec, System.currentTimeMillis()), false);
        }
        fallbackRows = sourceRows;
        failedStreamKeys.clear();
        row.play().run();
      }
      @Override public void skipSegments(java.util.function.Consumer<List<PlayerOverlay.SkipSegment>> answer) {
        if (!introDbEnabled()) {
          answer.accept(List.of());
          return;
        }
        Thread t = new Thread(() -> {
          List<PlayerOverlay.SkipSegment> segs = IntroDb.segments(item.id(), season, episode, prefs);
          SwingUtilities.invokeLater(() -> answer.accept(segs));
        }, "cosmistream-introdb");
        t.setDaemon(true);
        t.start();
      }
      @Override public void onLoaded(PlayerOverlay.Source src) {
        // Moves the title to the front of Continue watching without dropping its resume point.
        SwingUtilities.invokeLater(() -> {
          commitSource(item.id(), season, episode);
          saveContinue(new ContinueEntry(item.id(), season, episode, resumeAt, last[1], System.currentTimeMillis()), false);
        });
      }
      @Override public void onProgress(double positionSec, boolean paused, String event) {
        last[0] = positionSec;
        long now = System.currentTimeMillis();
        // Saved while playing too, so a crash or a closed window doesn't lose the place.
        if (positionSec > 5 && now - lastSave[0] >= 30_000) {
          lastSave[0] = now;
          SwingUtilities.invokeLater(() -> saveContinue(new ContinueEntry(item.id(), season, episode, positionSec, last[1], now), false));
        }
      }
      @Override public void onLoadFailed(PlayerOverlay.Source failed, String error, double positionSec,
                                         java.util.function.Consumer<PlayerOverlay.Source> next) {
        // Another source of the same list before giving up (the player then tries VLC / shows the error).
        SwingUtilities.invokeLater(() -> {
          if (provider == null || !playNextStreamAfterFailure()) next.accept(null);
        });
      }
      @Override public List<String> qualities() { return List.of(); }
      @Override public String currentQuality() { return ""; }
      @Override public void onQuality(String quality, double positionSec, PlayerOverlay.TrackRef audio,
                                      PlayerOverlay.TrackRef subtitle, java.util.function.Consumer<PlayerOverlay.Source> next) {
        next.accept(null);
      }
      @Override public void upNext(java.util.function.Consumer<PlayerOverlay.UpNext> answer) {
        if (ep == null && item.id().startsWith("site:")) {
          upNextOnSite(item, answer);
          return;
        }
        MediaCatalog.EpisodeItem next = ep == null ? null : nextEpisodeAfter(item, season, episode);
        if (next == null) {
          answer.accept(null);
          return;
        }
        String sub = "S" + next.season() + " E" + next.episode()
            + "  \u00B7  " + I18n.episodeTitle(next.episode(), next.title());
        answer.accept(new PlayerOverlay.UpNext(LocalTitles.of(item), sub, () -> {
          // Open the next episode's sources pre-filtered to the same add-on / resolution and start the first.
          pendingAutoPlay = item.id() + ":" + next.season() + ":" + next.episode();
          // With the remembered source there is nothing to filter: it is matched among all of them.
          boolean remembered = lastSourceFor(item.id(), next.season(), next.episode()) != null;
          pendingAutoPlayProvider = remembered ? null : provider;
          pendingAutoPlayResolution = remembered ? null : resolution;
          showDetailsPage(item, next.season(), next);
        }));
      }
      @Override public void onStop(double positionSec, double durationSec, boolean ended) {
        double pos = positionSec > 0 ? positionSec : last[0];
        last[1] = durationSec;
        boolean done = ended || (durationSec > 0 && pos / durationSec >= 0.85);
        SwingUtilities.invokeLater(() -> {
          if (pos < 5 && !done) return; // barely started: keep whatever was there before
          ContinueEntry e = new ContinueEntry(item.id(), season, episode, done ? durationSec : pos,
              durationSec, System.currentTimeMillis());
          saveContinue(e, done && season == 0);
          if (done) {
            // Trakt gets it from the scrobble; push history only when scrobbling is off.
            setWatched(season > 0 ? item.id() + ":" + season + ":" + episode : item.id(), true, !traktOn("scrobble"));
          }
          refreshPages("Home");
          // Not when another source took over: its Sources tab and its fallback need the list the page has.
          if (activePlayer == null && item.id().equals(detailsItemId)) showDetailsPage(item, season > 0 ? season : 1, null);
        });
      }
    };
  }

  /** The built-in "IntroDB Skip Segments" add-on (Add-ons page) is installed and switched on. */
  private boolean introDbEnabled() {
    return Boolean.parseBoolean(prefs.getProperty("addon.enabled.core.introdb", "true"));
  }

  private final Set<String> continueMetaTried = new java.util.HashSet<>();

  /** Loads metadata (episodes, artwork) for Continue watching titles that aren't known yet. */
  private void ensureContinueMetas() {
    List<String> todo = new ArrayList<>();
    for (ContinueEntry e : continueEntries()) {
      if (!MediaCatalog.META.containsKey(e.id()) && continueMetaTried.add(e.id())) todo.add(e.id());
    }
    if (todo.isEmpty()) return;
    Thread t = new Thread(() -> {
      boolean any = false;
      for (String id : todo) {
        try {
          MediaCatalog.MediaCard known = MediaCatalog.byId(id);
          Cinemeta.Meta meta = known != null ? Cinemeta.meta(Cinemeta.apiType(known), id) : Cinemeta.metaAnyType(id);
          MediaCatalog.META.put(id, meta);
          any = true;
        } catch (IOException | RuntimeException ignored) {
          // offline: the card falls back to what is known
        }
      }
      if (any) SwingUtilities.invokeLater(this::refreshHomeIfShowing);
    }, "cosmistream-continue-meta");
    t.setDaemon(true);
    t.start();
  }

  /** Episodes released (by now) after the one the profile watched last. */
  private static int newEpisodesSince(String id, int season, int episode) {
    Cinemeta.Meta meta = MediaCatalog.META.get(id);
    if (meta == null || season <= 0) return 0;
    java.time.Instant now = java.time.Instant.now();
    int n = 0;
    for (Cinemeta.Release r : meta.releases()) {
      if (r.season() <= 0 || r.released() == null || r.released().isAfter(now)) continue;
      if (r.season() > season || (r.season() == season && r.episode() > episode)) n++;
    }
    return n;
  }

  /** "Stop watching" on a Continue watching card: forget the resume point and drop the title from the row. */
  private void stopWatching(ContinueEntry entry) {
    saveContinue(entry, true);
    refreshHomeIfShowing();
  }

  private String upNextHiddenKey() { return "upnext.hidden." + profile; }

  /** imdb id -> time of the newest activity the user dismissed ("Stop watching" on Up next). */
  private Map<String, Long> upNextHiddenMap() {
    Map<String, Long> out = new LinkedHashMap<>();
    for (String part : prefs.getProperty(upNextHiddenKey(), "").split(";")) {
      int eq = part.indexOf('=');
      if (eq <= 0) continue;
      try {
        out.put(part.substring(0, eq).trim(), Long.parseLong(part.substring(eq + 1).trim()));
      } catch (NumberFormatException ignored) {}
    }
    return out;
  }

  /** Hidden until there is newer activity on the title than when it was dismissed. */
  private boolean upNextHidden(Trakt.UpNext u) {
    Long at = upNextHiddenMap().get(u.imdbId());
    return at != null && u.at() <= at;
  }

  /** "Stop watching" on an Up next (Trakt) card: hide it here and, for shows, in Trakt's progress too. */
  private void stopWatchingUpNext(Trakt.UpNext u) {
    Map<String, Long> hidden = upNextHiddenMap();
    hidden.put(u.imdbId(), Math.max(u.at(), System.currentTimeMillis()));
    StringBuilder sb = new StringBuilder();
    int i = 0;
    for (Map.Entry<String, Long> e : hidden.entrySet()) {
      if (hidden.size() - i++ > 200) continue; // keep the newest 200
      if (sb.length() > 0) sb.append(';');
      sb.append(e.getKey()).append('=').append(e.getValue());
    }
    prefs.setProperty(upNextHiddenKey(), sb.toString());
    savePrefs();
    if (u.series() && traktOn("upnext")) Trakt.IO.execute(() -> trakt.hideFromProgress(u.imdbId()));
    refreshHomeIfShowing();
  }

  /** Clean Stremio-style card metadata text: "7.5  •  2022  •  Drama, Mystery, Sci-Fi" (never trailing dots). */
  private String cardMetaText(MediaCatalog.MediaCard item, boolean rated) {
    List<String> parts = new ArrayList<>();
    if (rated) parts.add(I18n.decimal(item.rating().trim()));
    if (item.year() > 0) parts.add(String.valueOf(item.year()));
    String genres = genresOf(item);
    if (genres != null && !genres.isBlank()) parts.add(genres.trim());
    else if (parts.isEmpty() && item.type() != null && !item.type().isBlank()) parts.add(item.type());
    return String.join("  \u2022  ", parts);
  }

  /**
   * Continue watching card: 16:9 backdrop (with the title logo) in a rounded frame, a "+N" new-episodes
   * badge, a progress edge; full-width bold title with "★ rating • year • genres" cleanly below it.
   */
  private JComponent buildContinueCard(MediaCatalog.MediaCard item, ContinueEntry entry, int[] widthRef,
                                       Runnable onStop) {
    final boolean[] hov = {false};
    final boolean[] stopHov = {false};
    double progress = entry != null ? entry.progress() : item.progress();
    String code = entry != null && entry.season() > 0 ? "S" + entry.season() + " E" + entry.episode() : shortCode(item.episodeCode());
    int newEps = entry != null ? newEpisodesSince(item.id(), entry.season(), entry.episode()) : (item.nextEpisodeCode() != null ? 1 : 0);
    boolean rated = item.rating() != null && !item.rating().isBlank();
    String meta = cardMetaText(item, rated);
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth() - getInsets().right;
        int artH = w * 9 / 16;
        Shape clip = new RoundRectangle2D.Float(0, 0, w, artH, 18, 18);
        Graphics2D a2 = (Graphics2D) g2.create();
        a2.clip(clip);
        paintArt(a2, item, 0, 0, w, artH, true);
        a2.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 40), 0, artH, new Color(0, 0, 0, 120)));
        a2.fillRect(0, 0, w, artH);
        paintLogo(a2, item, w * 0.18, artH * 0.24, w * 0.64, artH * 0.48, true, true);
        if (hov[0]) {
          a2.setColor(new Color(255, 255, 255, 18));
          a2.fillRect(0, 0, w, artH);
          a2.setColor(new Color(0, 0, 0, 140));
          a2.fillOval(w / 2 - 30, artH / 2 - 30, 60, 60);
          Theme.drawIcon(a2, Theme.Icon.PLAY, w / 2.0 - 12, artH / 2.0 - 12, 24, Color.WHITE);
        }
        if (code != null) {
          a2.setFont(Theme.font(Font.BOLD, 12.5f));
          FontMetrics cf = a2.getFontMetrics();
          int cw = cf.stringWidth(code) + 18;
          a2.setColor(new Color(0, 0, 0, 150));
          a2.fillRoundRect(12, artH - 40, cw, 26, 10, 10);
          a2.setColor(Color.WHITE);
          a2.drawString(code, 21, artH - 40 + (26 + cf.getAscent() - cf.getDescent()) / 2);
        }
        if (progress > 0 && progress < 1) {
          a2.setColor(new Color(255, 255, 255, 60));
          a2.fillRect(0, artH - 5, w, 5);
          a2.setColor(Theme.GOLD);
          a2.fillRect(0, artH - 5, (int) Math.round(w * progress), 5);
        }
        if (newEps > 0) {
          String b = "+" + newEps;
          a2.setFont(Theme.font(Font.BOLD, 13.5f));
          FontMetrics bf = a2.getFontMetrics();
          int bw = bf.stringWidth(b) + 18;
          int bh = 26;
          int bx = w - bw - 14;
          int by = 14;
          // Warm gold in Cosmic Epoch (red-giant); each theme's own accent color in all other themes
          Color badgeBase = Theme.isRedGiant() ? Theme.active().secondaryAccent() : Theme.GOLD;
          Color badgeTint = Theme.blend(badgeBase, Color.WHITE, 0.30f);
          Color badgeFill = Theme.alpha(badgeTint, 215);
          Color backFill = Theme.alpha(Theme.blend(badgeBase, Color.WHITE, 0.24f), 115);
          double lum = (0.299 * badgeTint.getRed() + 0.587 * badgeTint.getGreen() + 0.114 * badgeTint.getBlue()) / 255.0;
          Color badgeText = lum > 0.52 ? new Color(18, 20, 26) : Color.WHITE;
          a2.setColor(backFill);
          a2.fillRoundRect(bx + 4, by - 4, bw, bh, 7, 7);
          a2.setColor(badgeFill);
          a2.fillRoundRect(bx, by, bw, bh, 7, 7);
          a2.setColor(badgeText);
          a2.drawString(b, bx + 9, by + (bh + bf.getAscent() - bf.getDescent()) / 2);
        }
        if (onStop != null && (hov[0] || isFocusOwner())) {
          // "Stop watching" pill, top-left: circle with an X, label slides in while the pointer is on it.
          a2.setFont(Theme.font(Font.BOLD, 13f));
          FontMetrics sf = a2.getFontMetrics();
          int ph = 34;
          int pw = stopHov[0] ? ph + sf.stringWidth(I18n.t("Stop watching")) + 14 : ph;
          a2.setColor(stopHov[0] ? Theme.alpha(Theme.DANGER, 230) : new Color(0, 0, 0, 165));
          a2.fillRoundRect(14, 14, pw, ph, ph, ph);
          Theme.drawIcon(a2, Theme.Icon.CLOSE, 14 + (ph - 18) / 2.0, 14 + (ph - 18) / 2.0, 18, Color.WHITE);
          if (stopHov[0]) {
            a2.setColor(Color.WHITE);
            a2.drawString(I18n.t("Stop watching"), 14 + ph - 2, 14 + (ph + sf.getAscent() - sf.getDescent()) / 2);
          }
        }
        a2.dispose();
        if ((hov[0] || isFocusOwner()) && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Float(1.2f, 1.2f, w - 2.4f, artH - 2.4f, 17, 17));
        }
        // Stremio-style landscape card caption: crisp white title on left (up to 2 lines),
        // with "★ rating • year" (row 1) and "genres" (row 2) neatly aligned beside it on the right.
        g2.setFont(Theme.font(Font.BOLD, 16.5f));
        FontMetrics tf = g2.getFontMetrics();
        g2.setFont(Theme.font(Font.PLAIN, 13.5f));
        FontMetrics mf = g2.getFontMetrics();
        int ty = artH + 12 + tf.getAscent();
        int lineH = Math.max(tf.getHeight(), mf.getHeight()) + 2;
        int star = rated ? 16 : 0;
        String genresText = genresOf(item);
        String topMeta;
        if (rated && item.year() > 0) topMeta = I18n.decimal(item.rating().trim()) + "  \u2022  " + item.year();
        else if (rated) topMeta = I18n.decimal(item.rating().trim());
        else if (item.year() > 0) topMeta = String.valueOf(item.year());
        else topMeta = "";

        String title = LocalTitles.of(item);
        int fullTitleW = tf.stringWidth(title);
        int fullMetaW = star + mf.stringWidth(meta);
        if (fullTitleW + 16 + fullMetaW <= w - 8) {
          // Short title: single crisp inline row with comfortable gap
          g2.setFont(tf.getFont());
          g2.setColor(Theme.TEXT);
          g2.drawString(title, 4, ty);
          int mx = 4 + fullTitleW + 16;
          g2.setFont(mf.getFont());
          g2.setColor(Theme.TEXT_MUTED);
          if (rated) Theme.drawIcon(g2, Theme.Icon.STAR, mx, ty - mf.getAscent() + 1, 12, Theme.TEXT_MUTED);
          g2.drawString(meta, mx + star, ty);
        } else {
          // Two-column Stremio split: left wraps title up to 2 lines; right shows rating•year over genres
          int leftW = Math.min(Math.max(fullTitleW, (int) (w * 0.44)), (int) (w * 0.54));
          int rightX = 4 + leftW + 14;
          int rightW = Math.max(60, w - rightX - 4);

          g2.setFont(tf.getFont());
          g2.setColor(Theme.TEXT);
          List<String> titleLines = wrapTwoLines(title, tf, leftW);
          g2.drawString(titleLines.get(0), 4, ty);
          if (titleLines.size() > 1) {
            g2.drawString(titleLines.get(1), 4, ty + lineH);
          }

          g2.setFont(mf.getFont());
          g2.setColor(Theme.TEXT_MUTED);
          if (!topMeta.isEmpty()) {
            if (rated) Theme.drawIcon(g2, Theme.Icon.STAR, rightX, ty - mf.getAscent() + 1, 12, Theme.TEXT_MUTED);
            g2.drawString(ellipsize(topMeta, mf, rightW - star), rightX + star, ty);
          }
          if (genresText != null && !genresText.isBlank()) {
            int gy = topMeta.isEmpty() ? ty : ty + lineH;
            g2.drawString(ellipsize(genresText, mf, rightW), rightX, gy);
          }
        }
        g2.dispose();
      }

      private List<String> wrapTwoLines(String s, FontMetrics fm, int maxW) {
        if (s == null || s.isEmpty() || fm.stringWidth(s) <= maxW) return List.of(s == null ? "" : s);
        String[] words = s.split("\\s+");
        StringBuilder l1 = new StringBuilder();
        int idx = 0;
        while (idx < words.length) {
          String cand = l1.length() == 0 ? words[idx] : l1 + " " + words[idx];
          if (fm.stringWidth(cand) <= maxW || l1.length() == 0) {
            l1.setLength(0);
            l1.append(cand);
            idx++;
          } else {
            break;
          }
        }
        if (idx >= words.length) return List.of(ellipsize(l1.toString(), fm, maxW));
        StringBuilder l2 = new StringBuilder();
        for (int i = idx; i < words.length; i++) {
          if (l2.length() > 0) l2.append(' ');
          l2.append(words[i]);
        }
        return List.of(ellipsize(l1.toString(), fm, maxW), ellipsize(l2.toString(), fm, maxW));
      }

      @Override public Dimension getPreferredSize() {
        int w = widthRef[0];
        return new Dimension(w + getInsets().right, w * 9 / 16 + 78);
      }
    };
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setFocusable(true);
    TvPop.attach(card, TvPop.WIDE, false, () -> {
      int w = card.getWidth() - card.getInsets().right;
      return new Rectangle(0, 0, w, w * 9 / 16);
    });
    String tip = (entry != null ? "Continue " : "Resume ") + LocalTitles.of(item) + (code != null ? " · " + code : "");
    card.setToolTipText(tip);
    Runnable open = () -> {
      if (entry != null) resumeWithLastSource(item.id(), entry.season(), entry.episode());
      if (entry != null && entry.season() > 0) {
        MediaCatalog.EpisodeItem ep = null;
        for (MediaCatalog.EpisodeItem e : MediaCatalog.episodesFor(item, entry.season())) {
          if (e.episode() == entry.episode()) ep = e;
        }
        showDetailsPage(item, entry.season(), ep);
      } else {
        openPlayer(item);
      }
    };
    // Hit area of the "Stop watching" control (generous, so the expanded pill is clickable too).
    java.util.function.Predicate<Point> onStopBtn = p -> onStop != null
        && p.x >= 14 && p.y >= 14 && p.y <= 48 && p.x <= (stopHov[0] ? 190 : 48);
    Runnable confirmStop = () -> {
      if (onStop != null) onStop.run();
    };
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; stopHov[0] = false; card.repaint(); }
      @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) showMenu(e); }
      @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) showMenu(e); }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        if (onStopBtn.test(e.getPoint())) confirmStop.run();
        else open.run();
      }
      private void showMenu(MouseEvent e) {
        JPopupMenu menu = new Theme.ContextMenu();
        JMenuItem cont = new Theme.MenuItem(entry != null ? "Continue watching" : "Resume");
        cont.addActionListener(a -> open.run());
        menu.add(cont);
        if (onStop != null) {
          JMenuItem stop = new Theme.MenuItem("Stop watching");
          stop.addActionListener(a -> confirmStop.run());
          menu.add(stop);
        }
        menu.show(card, e.getX(), e.getY());
      }
    });
    card.addMouseMotionListener(new MouseAdapter() {
      @Override public void mouseMoved(MouseEvent e) {
        boolean over = onStopBtn.test(e.getPoint());
        if (over != stopHov[0]) {
          stopHov[0] = over;
          card.setToolTipText(over ? "Stop watching (remove from this row)" : tip);
          card.repaint();
        }
      }
    });
    if (onStop != null) {
      card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DELETE"), "stopWatching");
      card.getActionMap().put("stopWatching", new AbstractAction() {
        @Override public void actionPerformed(java.awt.event.ActionEvent e) { confirmStop.run(); }
      });
    }
    card.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) { card.repaint(); Theme.smoothScrollRectToVisible(card, new Rectangle(0, 0, card.getWidth(), card.getHeight())); }
      @Override public void focusLost(java.awt.event.FocusEvent e) { card.repaint(); }
    });
    card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "open");
    card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "open");
    card.getActionMap().put("open", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { open.run(); }
    });
    return card;
  }

  /** Number of watched regular episodes (season > 0) for a show IMDb id. */
  private int watchedEpisodesCount(String imdbId) {
    if (imdbId == null || imdbId.isEmpty()) return 0;
    String prefix = imdbId + ":";
    int n = 0;
    for (String k : watchedIds) {
      if (k.startsWith(prefix) && !k.startsWith(prefix + "0:")) n++;
    }
    return n;
  }

  /** Total known regular episodes (season > 0) for a show when metadata is loaded, else 0. */
  private int totalEpisodesCount(MediaCatalog.MediaCard item) {
    int total = 0;
    for (int s : MediaCatalog.seasonsFor(item)) {
      if (s > 0) total += MediaCatalog.episodesFor(item, s).size();
    }
    return total;
  }

  /** 2:3 rounded poster with title painted on the art, title + year below. */
  /** A Discover-style poster card (opens the Details page) for other pages. */
  JComponent posterCard(MediaCatalog.MediaCard item) { return buildPosterCard(item); }

  /** A Home-style horizontal poster strip for other pages. */
  JComponent posterStrip(List<MediaCatalog.MediaCard> items) { return horizontalPosterStrip(items); }

  /** The art of a poster card with its rating, watched marks and cinema badge, in rounded corners. */
  private static void paintPosterArt(Graphics2D g, MediaCatalog.MediaCard item, double ax, double ay, double aw, double ah,
                                     boolean watched, int watchedEps, int totalEps, String cinema) {
    Shape art = new RoundRectangle2D.Double(ax, ay, aw, ah, 20, 20);
    Graphics2D a2 = (Graphics2D) g.create();
    a2.clip(art);
    boolean realArt = paintArt(a2, item, ax, ay, aw, ah, false);
    a2.setPaint(new GradientPaint(0, (float) (ay + ah * 0.5), new Color(0, 0, 0, 0), 0, (float) (ay + ah), new Color(0, 0, 0, 170)));
    a2.fill(art);
    if (!realArt) paintArtTitle(a2, LocalTitles.of(item), ax, ay, aw, ay + ah * 0.86, (float) Math.max(13, aw * 0.115));
    // Rating chip (only with a rating)
    if (item.rating() != null && !item.rating().isBlank()) {
      a2.setFont(Theme.font(Font.BOLD, 11f));
      FontMetrics fm = a2.getFontMetrics();
      int rh = Theme.s(22);
      String shownRating = I18n.decimal(item.rating().trim()); // 7,5 in Turkish
      int rw = fm.stringWidth(shownRating) + Theme.s(30);
      int rx = (int) (ax + aw - rw - Theme.s(8));
      int ry = (int) (ay + Theme.s(8));
      a2.setColor(new Color(0, 0, 0, 160));
      a2.fillRoundRect(rx, ry, rw, rh, rh / 2, rh / 2);
      int is = Theme.s(12);
      Theme.drawIcon(a2, Theme.Icon.STAR, rx + Theme.s(7), ry + (rh - is) / 2.0, is, new Color(245, 197, 24));
      a2.setColor(Color.WHITE);
      a2.drawString(shownRating, rx + Theme.s(23), ry + (rh + fm.getAscent() - fm.getDescent()) / 2);
    }
    if (watched) {
      a2.setColor(new Color(34, 197, 94, 240));
      double o = Theme.s(8.0);
      double cd = Theme.s(24.0);
      a2.fill(new Ellipse2D.Double(ax + o, ay + o, cd, cd));
      a2.setColor(new Color(255, 255, 255, 180));
      a2.setStroke(new BasicStroke(1.2f));
      a2.draw(new Ellipse2D.Double(ax + o + 0.6, ay + o + 0.6, cd - 1.2, cd - 1.2));
      double ci = Theme.s(14.0);
      Theme.drawIcon(a2, Theme.Icon.CHECK, ax + o + (cd - ci) / 2, ay + o + (cd - ci) / 2, ci, Color.WHITE);
    } else if (watchedEps > 0) {
      String badge = totalEps > 0 ? (watchedEps + "/" + totalEps) : String.valueOf(watchedEps);
      a2.setFont(Theme.font(Font.BOLD, 11f));
      FontMetrics bfm = a2.getFontMetrics();
      int bh = Theme.s(22);
      int bw = bfm.stringWidth(badge) + Theme.s(26);
      int bx = (int) (ax + Theme.s(8));
      int by = (int) (ay + Theme.s(8));
      a2.setColor(new Color(0, 0, 0, 185));
      a2.fillRoundRect(bx, by, bw, bh, bh / 2, bh / 2);
      a2.setColor(new Color(34, 197, 94, 210));
      a2.setStroke(new BasicStroke(1f));
      a2.drawRoundRect(bx, by, bw, bh, bh / 2, bh / 2);
      int bi = Theme.s(12);
      Theme.drawIcon(a2, Theme.Icon.CHECK, bx + Theme.s(6), by + (bh - bi) / 2.0, bi, new Color(34, 197, 94));
      a2.setColor(Color.WHITE);
      a2.drawString(badge, bx + Theme.s(20), by + (bh + bfm.getAscent() - bfm.getDescent()) / 2);
    }
    if (cinema != null) paintCinemaBadge(a2, cinema, ax + Theme.s(8), ay + ah - Theme.s(8), aw - Theme.s(16));
    a2.dispose();
  }

  /** "In cinema" for a film that is there now ("In theater" for a filmed stage production), else null. */
  static String cinemaBadge(MediaCatalog.MediaCard item) {
    if (!"Movie".equalsIgnoreCase(item.type()) || !InCinemas.showing(item.id())) return null;
    return CINEMA_BADGES.computeIfAbsent(item.title(), t -> TheaterUi.isStageProduction(t) ? "In theater" : "In cinema");
  }

  /** By title, for films in cinemas only: asked at each repaint of a card. */
  private static final Map<String, String> CINEMA_BADGES = new java.util.concurrent.ConcurrentHashMap<>();

  /** The badge with its lower left corner at {@code x}, {@code bottom}. */
  private static void paintCinemaBadge(Graphics2D g, String label, double x, double bottom, double maxWidth) {
    g.setFont(Theme.font(Font.BOLD, 11f));
    FontMetrics fm = g.getFontMetrics();
    int h = Theme.s(22), icon = Theme.s(13), gap = Theme.s(6), pad = Theme.s(7);
    String text = ellipsize(I18n.t(label), fm, (int) maxWidth - icon - gap - 2 * pad);
    int w = fm.stringWidth(text) + icon + gap + 2 * pad;
    int bx = (int) Math.round(x), by = (int) Math.round(bottom) - h;
    g.setColor(new Color(0, 0, 0, 175));
    g.fillRoundRect(bx, by, w, h, Theme.s(8), Theme.s(8));
    Theme.drawIcon(g, "In theater".equals(label) ? Theme.Icon.MASKS : Theme.Icon.FILM, bx + pad, by + (h - icon) / 2.0, icon, Color.WHITE);
    g.setColor(Color.WHITE);
    g.drawString(text, bx + pad + icon + gap, by + (h + fm.getAscent() - fm.getDescent()) / 2);
  }

  private JComponent buildPosterCard(MediaCatalog.MediaCard item) {
    final boolean[] hov = {false};
    boolean isSeries = "Series".equalsIgnoreCase(item.type());
    int watchedEps = isSeries ? watchedEpisodesCount(item.id()) : 0;
    int totalEps = isSeries && watchedEps > 0 ? totalEpisodesCount(item) : 0;
    boolean watched = watchedIds.contains(item.id()) || (totalEps > 0 && watchedEps >= totalEps);
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int pad = 5;
        double aw = w - pad * 2.0;
        double ah = aw * 1.5;
        double ax = pad;
        double ay = pad;
        if (hov[0] && !TvPop.on()) {
          ax -= 3; ay -= 3; aw += 6; ah += 6;
        }
        String cinema = cinemaBadge(item);
        double bw = aw, bh = ah;
        PosterLayers.paint(g2, ax, ay, aw, ah,
            List.of(item, LocalTitles.of(item), System.identityHashCode(artImage(item, aw, ah, false)), watched, watchedEps, totalEps,
                cinema == null ? "" : I18n.t(cinema), I18n.decimal("0.5"), Theme.s(1000)),
            d -> paintPosterArt(d, item, 0, 0, bw, bh, watched, watchedEps, totalEps, cinema));
        if (hov[0] && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Double(ax + 1, ay + 1, aw - 2, ah - 2, 19, 19));
        }
        double ty = pad + (w - pad * 2.0) * 1.5 + 22;
        g2.setFont(Theme.font(Font.BOLD, 14f));
        FontMetrics tf = g2.getFontMetrics();
        String t = ellipsize(LocalTitles.of(item), tf, w - 10);
        g2.setColor(Theme.TEXT);
        g2.drawString(t, pad, (float) ty);
        g2.setFont(Theme.font(Font.PLAIN, 12f));
        FontMetrics yf = g2.getFontMetrics();
        boolean hasRating = item.rating() != null && !item.rating().isBlank();
        String metaLine = cardMetaText(item, hasRating);
        int star = hasRating ? 14 : 0;
        g2.setColor(Theme.TEXT_MUTED);
        if (hasRating) Theme.drawIcon(g2, Theme.Icon.STAR, pad, ty + 18 - yf.getAscent() + 2, 10, Theme.TEXT_MUTED);
        g2.drawString(ellipsize(metaLine, yf, w - 10 - star), pad + star, (float) (ty + 18));
        g2.dispose();
      }
    };
    card.setPreferredSize(Theme.dim(168, 304));
    TvPop.attach(card, TvPop.POSTER, false, () -> new Rectangle(0, 0, card.getWidth(), (int) ((card.getWidth() - 10) * 1.5) + 8));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText(Theme.plain(LocalTitles.of(item) + (item.year() > 0 ? " (" + item.year() + ")" : "")));
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; card.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { showDetailsPage(item, 1, null); }
    });
    if (quickLook != null) quickLook.install(card, item);
    return card;
  }

  // =========================================================================
  // 4. DETAILS (full-bleed backdrop + right episodes / streams panel)
  // =========================================================================

  JLabel detailLabel(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.BOLD, 13.5f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(0, 2, 8, 0));
    return l;
  }

  JComponent glassChip(String text) {
    JComponent b = Theme.badge(text, Theme.alpha(Theme.TEXT, 26), Theme.TEXT);
    b.setFont(Theme.font(Font.BOLD, 13f));
    ((JLabel) b).setBorder(Theme.pad(7, 16, 7, 16));
    return b;
  }

  // =========================================================================
  // DETAILS PAGE SECTIONS (one scrolling column over the backdrop)
  // =========================================================================

  /** "tt..." or "tt..:s:e" whose first stream should start as soon as the add-ons list one (Play was pressed). */
  private String pendingAutoPlay;
  /** Stream fallback: rows of the open source list, what is playing, and what already failed for this episode. */
  private List<JComponent> fallbackRows = List.of();
  /** Builds the rows of answers still waiting to be drawn, before {@link #fallbackRows} is read. */
  private Runnable flushStreamRows = () -> {};
  private String fallbackFor;
  private String playingStreamKey;
  /** Set while a row of the source list starts: the player it opens offers the list in its Sources tab. */
  private String startingRowKey;
  private final Set<String> failedStreamKeys = new java.util.HashSet<>();

  /**
   * A stream failed to load: starts the next source of the same list (same add-on first), up to 4 per episode.
   * Returns false when there is none, so the player falls back / reports the error as before.
   */
  private boolean playNextStreamAfterFailure() {
    if (playingStreamKey != null) failedStreamKeys.add(playingStreamKey);
    if (failedStreamKeys.size() > 4) return false;
    String provider = null;
    flushStreamRows.run();
    for (JComponent r : fallbackRows) {
      if (java.util.Objects.equals(r.getClientProperty("cosmistream.key"), playingStreamKey)) {
        provider = (String) r.getClientProperty("cosmistream.provider");
      }
    }
    Runnable sameAddon = null, any = null;
    for (JComponent r : fallbackRows) {
      if (!(r.getClientProperty("cosmistream.play") instanceof Runnable run)) continue;
      if (Boolean.TRUE.equals(r.getClientProperty("cosmistream.youtube"))) continue;
      Object key = r.getClientProperty("cosmistream.key");
      if (key == null || failedStreamKeys.contains(key)) continue;
      if (sameAddon == null && provider != null && provider.equals(r.getClientProperty("cosmistream.provider"))) sameAddon = run;
      if (any == null) any = run;
    }
    Runnable next = sameAddon != null ? sameAddon : any;
    if (next == null) return false;
    toast("That source didn't play \u2014 trying another\u2026", null, null);
    next.run(); // replaces the failing player
    return true;
  }
  /** Up next: start the next episode's source list on the add-on / resolution that was playing. */
  private static final int PRESET_WAIT_MS = 12_000;
  private String pendingAutoPlayProvider;
  private String pendingAutoPlayResolution;

  /** Bumped on every details render: async sections only fill in the page they were started for. */
  private int detailsGen;


  /**
   * The details page content: hero (logo, meta, genres, synopsis, play), seasons and episode cards, cast, comments,
   * trailer, show details and "more like this". Comments, the age rating and related titles fill in asynchronously.
   */
  private JComponent detailsContent(MediaCatalog.MediaCard item, List<Integer> seasons, int season,
                                    MediaCatalog.EpisodeItem selectedEpisode, boolean metaPending, boolean isSeries,
                                    Runnable playFirstStream) {
    int gen = ++detailsGen;
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(6, 4, 48, 16));

    // ---- hero
    col.add(detailsTitle(item));
    col.add(Box.createVerticalStrut(20));

    JPanel meta = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    meta.setOpaque(false);
    if (item.year() > 0) meta.add(metaText(String.valueOf(item.year()), 18));
    if (isSeries) {
      List<Integer> real = new ArrayList<>(seasons);
      real.removeIf(s -> s == 0);
      if (!real.isEmpty()) meta.add(metaText(real.size() + (real.size() == 1 ? " Season" : " Seasons"), 18));
    } else if (item.duration() != null && !item.duration().isBlank()) {
      meta.add(metaText(I18n.runtime(item.duration()), 18));
    }
    JLabel cert = new JLabel();
    cert.setFont(Theme.font(Font.BOLD, 13.5f));
    cert.setForeground(Theme.TEXT_MUTED);
    cert.setBorder(BorderFactory.createCompoundBorder(Theme.pad(0, 0, 0, 18),
        BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(Theme.alpha(Theme.TEXT, 120), 1, true),
            Theme.pad(1, 8, 1, 8))));
    cert.setVisible(false);
    meta.add(cert);
    if (item.rating() != null && !item.rating().isBlank()) meta.add(imdbBadge(item.rating(), 16f));
    JPanel rtSlot = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    rtSlot.setOpaque(false);
    rtSlot.setBorder(Theme.pad(0, 10, 0, 0));
    RottenTomatoes.Score cachedRt = RottenTomatoes.cached(item.id());
    if (cachedRt != null) populateRtBadges(rtSlot, cachedRt, 16f);
    meta.add(rtSlot);
    meta.setAlignmentX(Component.LEFT_ALIGNMENT);
    meta.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(36)));
    col.add(meta);

    List<String> genres = MediaCatalog.GENRES.getOrDefault(item.id(),
        item.genre() == null || item.genre().isBlank() ? List.of() : List.of(item.genre()));
    if (!genres.isEmpty()) {
      col.add(Box.createVerticalStrut(12));
      JLabel g = new JLabel(Theme.plain(String.join("  •  ", genres.size() == 1 ? List.of(I18n.genreList(genres.get(0), "  •  "))
          : I18n.genres(genres))));
      g.setFont(Theme.font(Font.BOLD, 15f));
      g.setForeground(Theme.TEXT_MUTED);
      g.setAlignmentX(Component.LEFT_ALIGNMENT);
      col.add(g);
    }
    JTextArea syn = null;
    if (item.synopsis() != null && !item.synopsis().isBlank()) {
      col.add(Box.createVerticalStrut(18));
      syn = new JTextArea(item.synopsis());
      syn.setEditable(false);
      syn.setFocusable(false);
      syn.setOpaque(false);
      syn.setLineWrap(true);
      syn.setWrapStyleWord(true);
      syn.setForeground(Theme.TEXT);
      syn.setFont(Theme.font(Font.PLAIN, 17f));
      syn.setAlignmentX(Component.LEFT_ALIGNMENT);
      syn.setMaximumSize(Theme.dim(860, 140));
      col.add(syn);
    }
    col.add(Box.createVerticalStrut(28));
    JComponent actions = detailsActions(item, season, selectedEpisode, isSeries, playFirstStream);
    col.add(actions);
    // ---- where to watch: the streaming services that have it (async)
    JPanel platformsBlock = asyncBlock();
    col.add(platformsBlock);
    Object[] upload = item.id().startsWith("site:") ? freeSiteItems.get(item.id().substring(5)) : null;
    if (upload != null && upload[0] instanceof TheaterUi) { // an uploaded performance: the site it is on
      WebVideos.Hit h = TheaterUi.toHit((FreeSites.Item) upload[1]);
      renderPlatforms(platformsBlock, new WatchPlatforms.Found(List.of(new WatchPlatforms.Platform(h.site(), h.url())), false, false));
    }

    // ---- an add-on entry that is a list of titles (Based On's "Books"…): its own meta, as a poster grid
    JPanel listBlock = asyncBlock();
    col.add(listBlock);
    if (!item.id().startsWith("tt") && !item.id().startsWith("site:") && !stremioAddons.isEmpty()) {
      List<StremioAddons.Addon> addons = new ArrayList<>(stremioAddons);
      String listType = isSeries ? "series" : "movie";
      Thread t = new Thread(() -> {
        StremioAddons.AddonList list = StremioAddons.fetchAddonList(addons, listType, item.id());
        if (list == null) return;
        SwingUtilities.invokeLater(() -> {
          if (gen != detailsGen) return;
          actions.setVisible(false);
          listBlock.add(Box.createVerticalStrut(36));
          listBlock.add(detailsHeading("Titles  \u00B7  " + list.entries().size()));
          JPanel grid = new JPanel(new GridLayout(0, 6, Theme.s(16), Theme.s(18)));
          grid.setOpaque(false);
          grid.setAlignmentX(Component.LEFT_ALIGNMENT);
          for (StremioAddons.ListEntry e : list.entries()) {
            MediaCatalog.MediaCard card = MediaCatalog.KNOWN.get(e.id());
            if (card == null) {
              if (e.poster() != null) MediaCatalog.POSTERS.putIfAbsent(e.id(), e.poster());
              int h = e.id().hashCode();
              card = new MediaCatalog.MediaCard(e.id(), e.title(), "series".equals(e.type()) ? "Series" : "Movie", e.year(),
                  "", "HD", "", "", "", null, null, null, 0.0,
                  java.awt.Color.getHSBColor(((h >>> 8) & 0xFF) / 255f, 0.55f, 0.42f),
                  java.awt.Color.getHSBColor(((h >>> 16) & 0xFF) / 255f, 0.45f, 0.14f), null);
            }
            grid.add(posterCard(card));
          }
          listBlock.add(grid);
          listBlock.revalidate();
          listBlock.repaint();
        });
      }, "cosmistream-addon-list");
      t.setDaemon(true);
      t.start();
    }

    // ---- seasons + episodes
    if (isSeries) {
      List<MediaCatalog.EpisodeItem> eps = MediaCatalog.episodesFor(item, season);
      if (seasons.size() > 1) {
        col.add(Box.createVerticalStrut(44));
        col.add(detailsHeading("Seasons"));
        JPanel row = flushRow(16);
        for (int s : seasons) row.add(seasonCard(item, s, s == season));
        if (seasonPostersEnabled()) { // real season posters replace the cropped episode stills once they arrive
          SeasonPosters.ensure(item.id(), tmdbKeyIfEnabled(),
              prefs.getProperty("meta.language", I18n.defaultMetadataLanguage()), row::repaint);
        }
        col.add(fullWidth(horizontalScroller(row, 286)));
      } else {
        col.add(Box.createVerticalStrut(44));
      }
      col.add(Box.createVerticalStrut(seasons.size() > 1 ? 14 : 0));
      if (seasons.size() <= 1) col.add(detailsHeading(season == 0 ? "Specials" : "Episodes"));
      if (eps.isEmpty()) {
        col.add(mutedLine(metaPending ? "Loading episodes…" : "No episodes found."));
      } else {
        JPanel row = flushRow(16);
        for (MediaCatalog.EpisodeItem ep : eps) {
          boolean sel = selectedEpisode != null && selectedEpisode.season() == ep.season() && selectedEpisode.episode() == ep.episode();
          row.add(episodeCard(item, ep, sel));
        }
        col.add(fullWidth(horizontalScroller(row, 262)));
      }
    }

    // ---- cast (immediate cached/Cinemeta render, async full cast with portraits & character names)
    JPanel castBlock = asyncBlock();
    Runnable returnToDetails = () -> showDetailsPage(item, season, selectedEpisode);
    List<MediaCatalog.CastMember> initialCast = initialCastFor(item);
    if (!initialCast.isEmpty()) renderCastBlock(castBlock, initialCast, returnToDetails);
    col.add(castBlock);

    // ---- comments (Trakt, async)
    JPanel commentsBlock = asyncBlock();
    col.add(commentsBlock);

    // ---- trailers (immediate cached/Cinemeta render, async full videos with category filter)
    JPanel trailersBlock = asyncBlock();
    List<MediaCatalog.TrailerItem> initialTrailers = initialTrailersFor(item);
    // Featurettes (behind the scenes, deleted scenes, bloopers): TMDB's, YouTube's and, with torrent search on, the
    // torrent indexes' extras releases, in their own section below the trailers.
    JPanel featurettesBlock = asyncBlock();
    FeaturetteState feat = new FeaturetteState();
    if (!initialTrailers.isEmpty()) {
      renderTrailersBlock(trailersBlock, item, trailersOnly(initialTrailers), "Trailers");
      feat.tmdb = featurettesOnly(initialTrailers);
      renderFeaturettesBlock(featurettesBlock, item, feat);
    }
    col.add(trailersBlock);
    col.add(featurettesBlock);
    {
      int fgen = detailsGen;
      boolean torrents = Boolean.parseBoolean(prefs.getProperty("streaming.torrentSearch", "false"));
      List<StremioAddons.Addon> streamAddons = new ArrayList<>();
      for (StremioAddons.Addon a : stremioAddons) if (isAddonEnabled(a) && a.providesStreams()) streamAddons.add(a);
      if (!isSeries && item.id().matches("tt\\d+") && !streamAddons.isEmpty()) {
        Trakt.META_IO.execute(() -> {
          List<StremioAddons.Stream> ad = Featurettes.addonExtras(streamAddons, item.id());
          SwingUtilities.invokeLater(() -> {
            if (fgen != detailsGen) return;
            feat.addons = ad;
            renderFeaturettesBlock(featurettesBlock, item, feat);
          });
        });
      }
      Trakt.META_IO.execute(() -> {
        List<MediaCatalog.TrailerItem> yt = Featurettes.youtube(item.title(), item.year());
        SwingUtilities.invokeLater(() -> {
          if (fgen != detailsGen) return;
          feat.youtube = yt;
          renderFeaturettesBlock(featurettesBlock, item, feat);
        });
        if (!torrents) return;
        List<StremioAddons.Stream> tr = Featurettes.torrents(item.title(), item.year());
        SwingUtilities.invokeLater(() -> {
          if (fgen != detailsGen) return;
          feat.torrents = tr;
          renderFeaturettesBlock(featurettesBlock, item, feat);
        });
      });
    }

    // ---- show details
    col.add(Box.createVerticalStrut(40));
    col.add(detailsHeading(isSeries ? "Show Details" : "Movie Details"));
    JPanel table = new JPanel();
    table.setOpaque(false);
    table.setLayout(new BoxLayout(table, BoxLayout.Y_AXIS));
    table.setAlignmentX(Component.LEFT_ALIGNMENT);
    String[] origin = Cinemeta.ORIGIN.get(item.id());
    JLabel certValue = new JLabel("—");
    addDetailRow(table, "Status", Cinemeta.STATUS.get(item.id()), null);
    addDetailRow(table, "Release Info", Cinemeta.RELEASE_INFO.getOrDefault(item.id(), item.year() > 0 ? String.valueOf(item.year()) : null), null);
    addDetailRow(table, "Certification", null, certValue);
    addDetailRow(table, "Runtime", I18n.runtime(item.duration()), null);
    addDetailRow(table, "Origin Country", origin == null ? null : origin[0], null);
    addDetailRow(table, "Original Language", origin == null ? null : origin[1], null);
    table.setMaximumSize(new Dimension(Theme.s(860), table.getPreferredSize().height));
    col.add(table);

    // ---- more like this (Trakt, async)
    JPanel relatedBlock = asyncBlock();
    col.add(relatedBlock);

    // ---- async fills (run in parallel on META_IO so cast, trailers, RT scores, comments & related arrive quickly)
    boolean show = isSeries;
    String tmdbKey = tmdbKeyIfEnabled();
    String metaLang = prefs.getProperty("meta.language", I18n.defaultMetadataLanguage());
    // Settings → Metadata → MDBList Multi-Source Ratings: off = don't use the MDBList key for scores.
    String mdblistKey = Boolean.parseBoolean(prefs.getProperty("meta.mdblistRatings", "true")) ? mdblistApiKey() : "";

    // A Documentaries / Cartoons title with no IMDb match ("site:" card): nothing to look up on Trakt, TMDB or RT.
    if (item.id().startsWith("site:")) return col;
    // The catalog's plot summary is English: the metadata language's from TMDB (with a key), else the opening of the
    // Wikipedia article in that language (as on Android).
    JTextArea synopsisArea = syn;
    if (synopsisArea != null) {
      localizedPlot(item, show, text -> {
        if (gen != detailsGen) return;
        synopsisArea.setText(text);
        synopsisArea.revalidate();
      });
    }
    if (item.id().matches("tt\\d+")) Trakt.META_IO.execute(() -> {
      WatchPlatforms.Found found = WatchPlatforms.find(item.id(), show, tmdbKey, Locale.getDefault().getCountry(), shownMetadataLanguage(),
          item.title(), item.year());
      SwingUtilities.invokeLater(() -> {
        if (gen == detailsGen && !found.platforms().isEmpty()) renderPlatforms(platformsBlock, found);
      });
    });
    Trakt.META_IO.execute(() -> {
      String c = trakt.certification(item.id(), show);
      SwingUtilities.invokeLater(() -> {
        if (gen != detailsGen || c == null) return;
        cert.setText(c);
        cert.setVisible(true);
        certValue.setText(c);
        meta.revalidate();
      });
    });
    if (cachedRt == null) {
      Trakt.META_IO.execute(() -> {
        RottenTomatoes.Score rt = RottenTomatoes.lookup(item.id(), item.title(), item.year(), show, mdblistKey);
        SwingUtilities.invokeLater(() -> {
          if (gen != detailsGen || rt == null || !rt.hasAny()) return;
          populateRtBadges(rtSlot, rt, 16f);
          meta.revalidate();
          meta.repaint();
        });
      });
    }
    if (!hasRichCachedCast(item.id())) {
      Trakt.META_IO.execute(() -> {
        List<MediaCatalog.CastMember> rich = fetchFullCast(item, show, tmdbKey, metaLang);
        SwingUtilities.invokeLater(() -> {
          if (gen != detailsGen || rich.isEmpty()) return;
          renderCastBlock(castBlock, rich, returnToDetails);
        });
      });
    }
    if (!hasRichCachedVideos(item.id())) {
      Trakt.META_IO.execute(() -> {
        List<MediaCatalog.TrailerItem> vids = fetchAllTrailers(item, show, tmdbKey, metaLang);
        SwingUtilities.invokeLater(() -> {
          if (gen != detailsGen || vids.isEmpty()) return;
          renderTrailersBlock(trailersBlock, item, trailersOnly(vids), "Trailers");
          feat.tmdb = featurettesOnly(vids);
          renderFeaturettesBlock(featurettesBlock, item, feat);
        });
      });
    }
    Trakt.META_IO.execute(() -> {
      List<Trakt.Comment> list = trakt.comments(item.id(), show);
      SwingUtilities.invokeLater(() -> {
        if (gen != detailsGen || list.isEmpty()) return;
        commentsBlock.add(Box.createVerticalStrut(40));
        commentsBlock.add(detailsHeading("Comments"));
        JPanel row = flushRow(16);
        for (Trakt.Comment cm : list) row.add(commentCard(cm));
        commentsBlock.add(fullWidth(horizontalScroller(row, 236)));
        commentsBlock.revalidate();
        commentsBlock.repaint();
      });
    });
    Trakt.META_IO.execute(() -> {
      List<Trakt.Related> list = trakt.related(item.id(), show);
      SwingUtilities.invokeLater(() -> {
        if (gen != detailsGen || list.isEmpty()) return;
        relatedBlock.add(Box.createVerticalStrut(40));
        relatedBlock.add(detailsHeading("More Like This"));
        JPanel row = flushRow(14);
        for (Trakt.Related r : list) {
          MediaCatalog.MediaCard card = relatedCard(r, show);
          JComponent poster = buildPosterCard(card);
          poster.setPreferredSize(Theme.dim(168, 304));
          row.add(poster);
        }
        relatedBlock.add(fullWidth(horizontalScroller(row, 314)));
        relatedBlock.revalidate();
        relatedBlock.repaint();
      });
    });
    return col;
  }

  private static final Map<BufferedImage, BufferedImage> TRIMMED = new java.util.WeakHashMap<>();
  /** "Nothing to trim" in {@link #TRIMMED}: storing the image as its own value would keep it in memory for good. */
  private static final BufferedImage UNTRIMMED = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);

  /** {@code img} without its fully transparent border (logos often carry wide padding), cached. */
  static BufferedImage trimmed(BufferedImage img) {
    if (img == null || !img.getColorModel().hasAlpha()) return img;
    BufferedImage cut = TRIMMED.computeIfAbsent(img, src -> {
      int w = src.getWidth();
      int h = src.getHeight();
      int minX = w, minY = h, maxX = -1, maxY = -1;
      for (int y = 0; y < h; y++) {
        for (int x = 0; x < w; x++) {
          if ((src.getRGB(x, y) >>> 24) > 8) {
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
          }
        }
      }
      if (maxX < 0 || (minX == 0 && minY == 0 && maxX == w - 1 && maxY == h - 1)) return UNTRIMMED;
      return src.getSubimage(minX, minY, maxX - minX + 1, maxY - minY + 1);
    });
    return cut == UNTRIMMED ? img : cut;
  }

  /** A card for a related title (artwork from metahub, which Cinemeta uses too). */
  private static MediaCatalog.MediaCard relatedCard(Trakt.Related r, boolean show) {
    MediaCatalog.POSTERS.putIfAbsent(r.imdbId(), "https://images.metahub.space/poster/medium/" + r.imdbId() + "/img");
    MediaCatalog.BACKGROUNDS.putIfAbsent(r.imdbId(), "https://images.metahub.space/background/medium/" + r.imdbId() + "/img");
    MediaCatalog.LOGOS.putIfAbsent(r.imdbId(), "https://images.metahub.space/logo/medium/" + r.imdbId() + "/img");
    int h = r.imdbId().hashCode();
    return new MediaCatalog.MediaCard(r.imdbId(), r.title(), show ? "Series" : "Movie", r.year(), "", "", "", "", "",
        null, null, null, 0, Color.getHSBColor(((h >>> 8) & 0xFF) / 255f, 0.55f, 0.42f),
        Color.getHSBColor(((h >>> 16) & 0xFF) / 255f, 0.45f, 0.14f), null);
  }

  private static JPanel asyncBlock() {
    JPanel p = new JPanel();
    p.setOpaque(false);
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    return p;
  }

  /** A horizontal row whose first item lines up with the section heading (FlowLayout adds a leading gap). */
  private static JPanel flushRow(int gap) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, gap, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, -gap, 0, 0));
    return row;
  }

  private static JComponent fullWidth(JComponent c) {
    c.setAlignmentX(Component.LEFT_ALIGNMENT);
    c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
    return c;
  }

  private static JLabel metaText(String text, float size) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.BOLD, size));
    l.setForeground(Theme.TEXT);
    l.setBorder(Theme.pad(0, 0, 0, 18));
    return l;
  }

  private JLabel mutedLine(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.PLAIN, 14f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(4, 2, 0, 0));
    return l;
  }

  private static void renderPlatforms(JPanel block, WatchPlatforms.Found found) {
    block.add(Box.createVerticalStrut(24));
    JLabel title = new JLabel("Where to watch");
    title.setFont(Theme.font(Font.BOLD, 16f));
    title.setForeground(Theme.TEXT);
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    block.add(title);
    block.add(Box.createVerticalStrut(10));
    block.add(fullWidth(platformRow(found.platforms())));
    if (found.note()) {
      block.add(Box.createVerticalStrut(8));
      JLabel note = new JLabel(found.regional() ? "In your country \u00B7 Source: JustWatch" : "May not be available in every country");
      note.setFont(Theme.font(Font.PLAIN, 12.5f));
      note.setForeground(Theme.TEXT_MUTED);
      note.setAlignmentX(Component.LEFT_ALIGNMENT);
      block.add(note);
    }
    block.revalidate();
    block.repaint();
  }

  /** A streaming service's icon; its initial until that has loaded, or if it can't be. */
  private record PlatformLogo(WatchPlatforms.Platform platform) implements javax.swing.Icon {
    @Override public int getIconWidth() { return Theme.s(24); }
    @Override public int getIconHeight() { return Theme.s(24); }
    @Override public void paintIcon(Component c, Graphics g, int x, int y) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int s = getIconWidth();
      BufferedImage img = Artwork.get(platform.icon(), 96);
      g2.clip(new RoundRectangle2D.Float(x, y, s, s, Theme.s(8), Theme.s(8)));
      if (img == null) {
        g2.setColor(Theme.alpha(Theme.TEXT, 40));
        g2.fillRect(x, y, s, s);
        g2.setColor(Theme.TEXT);
        g2.setFont(Theme.font(Font.BOLD, 12.5f));
        FontMetrics fm = g2.getFontMetrics();
        String initial = platform.name().substring(0, 1).toUpperCase(Locale.ROOT);
        g2.drawString(initial, x + (s - fm.stringWidth(initial)) / 2f, y + (s + fm.getAscent() - fm.getDescent()) / 2f);
      } else {
        double k = Math.min((double) s / img.getWidth(), (double) s / img.getHeight());
        int w = (int) Math.round(img.getWidth() * k);
        int h = (int) Math.round(img.getHeight() * k);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.drawImage(img, x + (s - w) / 2, y + (s - h) / 2, w, h, null);
      }
      g2.dispose();
    }
  }

  static JPanel platformRow(List<WatchPlatforms.Platform> platforms) {
    JPanel row = flushRow(10);
    for (WatchPlatforms.Platform p : platforms) {
      Theme.PillButton b = new Theme.PillButton(Theme.plain(p.name()), Theme.PillButton.Style.GLASS).compact();
      if (!p.icon().isEmpty()) {
        b.setBorder(Theme.pad(6, 9, 6, 16));
        b.setIcon(new PlatformLogo(p));
      }
      if (p.url().isEmpty()) b.setFocusable(false);
      else b.addActionListener(e -> AutoUpdateClient.openUrl(p.url()));
      row.add(b);
    }
    return row;
  }

  private static JComponent detailsHeading(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.BOLD, 26f));
    l.setForeground(Theme.TEXT);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(0, 0, 14, 0));
    return l;
  }

  /** Yellow "IMDb" mark followed by the rating. */
  private static JComponent imdbBadge(String rating, float size) {
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        Font mark = Theme.font(Font.BOLD, size * 0.62f);
        FontMetrics mf = g2.getFontMetrics(mark);
        int mw = mf.stringWidth("IMDb") + 8;
        int mh = (int) (size * 0.95);
        int y = (getHeight() - mh) / 2;
        g2.setColor(IMDB_YELLOW);
        g2.fillRoundRect(0, y, mw, mh, 5, 5);
        g2.setFont(mark);
        g2.setColor(Color.BLACK);
        g2.drawString("IMDb", 4, y + (mh + mf.getAscent() - mf.getDescent()) / 2f);
        g2.setFont(Theme.font(Font.BOLD, size));
        FontMetrics rf = g2.getFontMetrics();
        g2.setColor(IMDB_YELLOW);
        g2.drawString(I18n.decimal(rating), mw + 7, (getHeight() + rf.getAscent() - rf.getDescent()) / 2f);
        g2.dispose();
      }
    };
    FontMetrics mf = c.getFontMetrics(Theme.font(Font.BOLD, size * 0.62f));
    FontMetrics rf = c.getFontMetrics(Theme.font(Font.BOLD, size));
    c.setPreferredSize(new Dimension(mf.stringWidth("IMDb") + 8 + 7 + rf.stringWidth(rating) + 2, (int) (size * 1.6)));
    return c;
  }

  /** Splits {@code text} at spaces into lines no wider than {@code width} (a single long word stays on its line). */
  private static List<String> wrapWords(String text, FontMetrics fm, int width) {
    List<String> out = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    for (String w : text.trim().split("\\s+")) {
      String next = line.length() == 0 ? w : line + " " + w;
      if (line.length() > 0 && fm.stringWidth(next) > width) {
        out.add(line.toString());
        line = new StringBuilder(w);
      } else {
        line = new StringBuilder(next);
      }
    }
    if (line.length() > 0) out.add(line.toString());
    return out;
  }

  /** The title logo when the metadata has one (scaled to fit), else the title in large type. */
  private JComponent detailsTitle(MediaCatalog.MediaCard item) {
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        String logoUrl = LocalTitles.logo(item.id(), item.title());
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        BufferedImage logo = logoUrl == null ? null : trimmed(Artwork.get(logoUrl));
        if (logo != null) {
          double s = Math.min(getWidth() / (double) logo.getWidth(), getHeight() / (double) logo.getHeight());
          int w = (int) (logo.getWidth() * s);
          int h = (int) (logo.getHeight() * s);
          g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
          g2.drawImage(logo, 0, getHeight() - h, w, h, null);
        } else {
          g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
          // Large type on one line; a long title ("Great Performances — Macbeth (2010)") gets smaller type and two
          // lines before anything is cut off.
          g2.setColor(Theme.TEXT);
          String title = LocalTitles.of(item);
          List<String> lines = null;
          FontMetrics fm = null;
          for (float size : new float[]{title.length() > 22 ? 46f : 60f, 40f, 34f}) {
            g2.setFont(Theme.tracked(Font.BOLD, size, -0.01f));
            fm = g2.getFontMetrics();
            lines = wrapWords(title, fm, getWidth());
            if (lines.size() == 1 || (lines.size() == 2 && fm.getHeight() * 2 <= getHeight())) break;
          }
          if (lines.size() > 2) lines = List.of(lines.get(0), ellipsize(String.join(" ", lines.subList(1, lines.size())), fm, getWidth()));
          int y = getHeight() - fm.getDescent() - (lines.size() - 1) * fm.getHeight();
          for (String l : lines) {
            g2.drawString(lines.size() == 1 ? ellipsize(l, fm, getWidth()) : l, 0, y);
            y += fm.getHeight();
          }
        }
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(460, 150));
    c.setMaximumSize(new Dimension(Math.max(460, 860), Theme.s(150)));
    c.setAlignmentX(Component.LEFT_ALIGNMENT);
    String note = Franchises.titleNote(item.id());
    if (note == null) return c;
    // A word under the logo that tells it apart ("Miniseries": the 2004 series has the same name and logo).
    JPanel withNote = new JPanel();
    withNote.setLayout(new BoxLayout(withNote, BoxLayout.Y_AXIS));
    withNote.setOpaque(false);
    withNote.setAlignmentX(Component.LEFT_ALIGNMENT);
    withNote.add(c);
    withNote.add(Box.createVerticalStrut(8));
    JLabel l = new JLabel(I18n.t(note).toUpperCase(I18n.locale()));
    l.setFont(Theme.tracked(Font.BOLD, 20f, 0.18f));
    l.setForeground(Theme.TEXT);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    withNote.add(l);
    return withNote;
  }

  /** Wide white "Play S1 E1" button and a "⋯" menu (library, watched, trailer). */
  private JComponent detailsActions(MediaCatalog.MediaCard item, int season, MediaCatalog.EpisodeItem selectedEpisode,
                                    boolean isSeries, Runnable playFirstStream) {
    MediaCatalog.EpisodeItem target = selectedEpisode;
    if (isSeries && target == null) target = nextEpisodeToWatch(item, season);
    MediaCatalog.EpisodeItem ep = target;
    String label = isSeries && ep != null
        ? "Play " + (ep.season() == 0 ? "Special " + ep.episode() : "S" + ep.season() + " E" + ep.episode())
        : "Play";
    JButton play = new JButton(label) {
      private boolean hover;
      {
        addMouseListener(new MouseAdapter() {
          @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
          @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
        });
      }

      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setColor(hover ? Color.WHITE : new Color(240, 242, 246));
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        int icon = 20;
        float tx = (getWidth() - fm.stringWidth(getText()) - icon - 10) / 2f;
        Theme.drawIcon(g2, Theme.Icon.PLAY, tx, (getHeight() - icon) / 2.0, icon, new Color(18, 20, 26));
        g2.setColor(new Color(18, 20, 26));
        g2.drawString(getText(), tx + icon + 10, (getHeight() + fm.getAscent() - fm.getDescent()) / 2f);
        g2.dispose();
      }
    };
    play.setFont(Theme.font(Font.BOLD, 17f));
    play.setContentAreaFilled(false);
    play.setBorderPainted(false);
    play.setFocusPainted(false);
    play.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    play.setPreferredSize(Theme.dim(500, 58));
    play.setMaximumSize(Theme.dim(500, 58));
    play.addActionListener(e -> {
      if (isSeries && ep != null && selectedEpisode == null) {
        pendingAutoPlay = item.id() + ":" + ep.season() + ":" + ep.episode(); // picks its first stream when listed
        showDetailsPage(item, ep.season(), ep);
      }
      else if (playFirstStream != null) playFirstStream.run();
      else openPlayer(item);
    });

    Theme.CircleIconButton more = new Theme.CircleIconButton(Theme.Icon.EDIT, "More", 58) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int d = Math.min(getWidth(), getHeight());
        g2.setColor(new Color(0, 0, 0, getModel().isRollover() ? 170 : 130));
        g2.fillOval((getWidth() - d) / 2, (getHeight() - d) / 2, d, d);
        g2.setColor(Color.WHITE);
        for (int i = -1; i <= 1; i++) g2.fillOval(getWidth() / 2 + i * 8 - 2, getHeight() / 2 - 2, 5, 5);
        g2.dispose();
      }
    };
    String watchKey = selectedEpisode != null
        ? item.id() + ":" + selectedEpisode.season() + ":" + selectedEpisode.episode() : item.id();
    String trailer = MediaCatalog.TRAILERS.get(item.id());
    more.addActionListener(e -> {
      List<String> opts = new ArrayList<>();
      String lib = libraryIds.contains(item.id()) ? "Remove from Library" : "Add to Library";
      String watched = watchedIds.contains(watchKey)
          ? (selectedEpisode != null ? "Mark episode unwatched" : "Mark as unwatched")
          : (selectedEpisode != null ? "Mark episode watched" : "Mark as watched");
      opts.add(lib);
      opts.add(watched);
      opts.add("Watch Together\u2026");
      if (trailer != null) opts.add("Watch trailer");
      if (item.sampleStreamUrl() != null && !item.sampleStreamUrl().isBlank()) opts.add("Open sample stream in browser");
      showChoicePopup(more, opts.toArray(new String[0]), null, 240, false, pick -> {
        if (pick.equals(lib)) {
          boolean nowIn = !libraryIds.contains(item.id());
          if (nowIn) libraryIds.add(item.id()); else libraryIds.remove(item.id());
          libraryChanged(item.id(), nowIn);
          saveLibrary();
          calendarFetched.remove(item.id());
        } else if (pick.equals(watched)) {
          setWatched(watchKey, !watchedIds.contains(watchKey), true);
          showDetailsPage(item, season, selectedEpisode);
        } else if (pick.startsWith("Watch Together")) {
          navigateTo("Watch Together");
        } else if (pick.equals("Watch trailer")) {
          playTrailer(item, trailer);
        } else if (pick.startsWith("Open sample")) {
          AutoUpdateClient.openUrl(item.sampleStreamUrl());
        }
      });
    });

    JPanel row = new JPanel();
    row.setOpaque(false);
    row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
    row.add(play);
    row.add(Box.createHorizontalStrut(14));

    // Visible watched indicator / toggle right next to Play (works for movies, episodes, and series progress).
    int showWatchedEps = isSeries && selectedEpisode == null ? watchedEpisodesCount(item.id()) : 0;
    int showTotalEps = isSeries && selectedEpisode == null ? totalEpisodesCount(item) : 0;
    boolean isMarkedWatched = isSeries && selectedEpisode == null
        ? (watchedIds.contains(item.id()) || (showTotalEps > 0 && showWatchedEps >= showTotalEps))
        : watchedIds.contains(watchKey);
    String watchLabel = isMarkedWatched
        ? "Watched"
        : (showWatchedEps > 0
            ? (showTotalEps > 0 ? showWatchedEps + "/" + showTotalEps + " watched" : showWatchedEps + " watched")
            : "Mark watched");
    boolean greenWatch = isMarkedWatched || showWatchedEps > 0;
    JButton watchBtn = new JButton(watchLabel) {
      private boolean hover;
      {
        addMouseListener(new MouseAdapter() {
          @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
          @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
        });
      }
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        Color bg = isMarkedWatched
            ? (hover ? new Color(22, 163, 74, 240) : new Color(34, 197, 94, 215))
            : (greenWatch
                ? (hover ? new Color(34, 197, 94, 80) : new Color(0, 0, 0, 155))
                : (hover ? new Color(255, 255, 255, 42) : new Color(0, 0, 0, 130)));
        g2.setColor(bg);
        g2.fillRoundRect(0, 0, w, h, h, h);
        g2.setColor(greenWatch ? new Color(34, 197, 94, 210) : new Color(255, 255, 255, 70));
        g2.setStroke(new BasicStroke(1.3f));
        g2.drawRoundRect(1, 1, w - 2, h - 2, h - 2, h - 2);
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        int icon = 18;
        float tx = (w - fm.stringWidth(getText()) - icon - 8) / 2f;
        Theme.drawIcon(g2, Theme.Icon.CHECK, tx, (h - icon) / 2.0, icon,
            isMarkedWatched ? Color.WHITE : (greenWatch ? new Color(34, 197, 94) : new Color(220, 224, 230)));
        g2.setColor(Color.WHITE);
        g2.drawString(getText(), tx + icon + 8, (h + fm.getAscent() - fm.getDescent()) / 2f);
        g2.dispose();
      }
    };
    watchBtn.setFont(Theme.font(Font.BOLD, 14.5f));
    watchBtn.setContentAreaFilled(false);
    watchBtn.setBorderPainted(false);
    watchBtn.setFocusPainted(false);
    watchBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    int wBtnW = Math.max(150, watchBtn.getFontMetrics(watchBtn.getFont()).stringWidth(watchLabel) + 64);
    watchBtn.setPreferredSize(new Dimension(wBtnW, Theme.s(58)));
    watchBtn.setMaximumSize(new Dimension(wBtnW, Theme.s(58)));
    watchBtn.setToolTipText(isSeries && selectedEpisode == null
        ? "Click to toggle watched status for Season " + season
        : (isMarkedWatched ? "Watched · click to mark unwatched" : "Click to mark watched"));
    watchBtn.addActionListener(e -> {
      if (isSeries && selectedEpisode == null) {
        List<MediaCatalog.EpisodeItem> sEps = MediaCatalog.episodesFor(item, season);
        boolean allSeasonDone = !sEps.isEmpty() && sEps.stream().allMatch(
            epItem -> epItem.watched() || watchedIds.contains(item.id() + ":" + epItem.season() + ":" + epItem.episode()));
        if (!sEps.isEmpty()) setSeasonWatched(item, season, !allSeasonDone);
        else setWatched(watchKey, !watchedIds.contains(watchKey), true);
      } else {
        setWatched(watchKey, !watchedIds.contains(watchKey), true);
      }
      showDetailsPage(item, season, selectedEpisode);
    });
    row.add(watchBtn);
    row.add(Box.createHorizontalStrut(12));
    row.add(more);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(58)));
    return row;
  }

  /**
   * Home's Play button: starts the title instead of only opening its page. A film, or the episode last watched (else
   * the first unwatched one), is opened with its source list set to start: the source used last time when one is
   * remembered, else the first one listed.
   */
  private void playFromHome(MediaCatalog.MediaCard shown) {
    if (shown == null) return;
    if (shown.sampleStreamUrl() != null && !shown.sampleStreamUrl().isBlank()) { openPlayer(shown); return; }
    if (!"Series".equalsIgnoreCase(shown.type())) {
      pendingAutoPlay = shown.id();
      showDetailsPage(shown, 1, null);
      return;
    }
    int season = 1;
    MediaCatalog.EpisodeItem ep = null;
    for (ContinueEntry ce : continueEntries()) { // newest first
      if (!ce.id().equals(shown.id()) || ce.season() <= 0) continue;
      season = ce.season();
      for (MediaCatalog.EpisodeItem x : MediaCatalog.episodesFor(shown, season)) if (x.episode() == ce.episode()) ep = x;
      break;
    }
    if (ep == null) ep = nextEpisodeToWatch(shown, season);
    if (ep != null) pendingAutoPlay = shown.id() + ":" + ep.season() + ":" + ep.episode();
    showDetailsPage(shown, ep != null ? ep.season() : season, ep); // episodes not loaded yet: its page, as before
  }

  /** The episode a "Play" button starts: the first unwatched one of {@code season} (else its first). */
  private MediaCatalog.EpisodeItem nextEpisodeToWatch(MediaCatalog.MediaCard item, int season) {
    List<MediaCatalog.EpisodeItem> eps = MediaCatalog.episodesFor(item, season);
    for (MediaCatalog.EpisodeItem ep : eps) {
      if (!ep.watched() && !watchedIds.contains(item.id() + ":" + ep.season() + ":" + ep.episode())) return ep;
    }
    return eps.isEmpty() ? null : eps.get(0);
  }

  /** Trailers play in the app's player via yt-dlp; without it, on youtube.com. Never scrobbled as the title. */
  private void playTrailer(MediaCatalog.MediaCard item, String trailer) {
    playTrailer(item, trailer, "Trailer");
  }

  private void playTrailer(MediaCatalog.MediaCard item, String trailer, String label) {
    String suffix = (label == null || label.isBlank()) ? "Trailer" : label.trim();
    if (YtDlp.available()) {
      youtube.play(new YouTube.VideoItem(trailer, item.title() + " · " + suffix, null, null, null, -1, -1, null, false),
          List.of(), 0, false, null);
    } else {
      AutoUpdateClient.openUrl(YouTube.watchUrl(trailer));
    }
  }

  private static String thumbnailOf(MediaCatalog.MediaCard item, int season, int episode) {
    Cinemeta.Meta m = MediaCatalog.META.get(item.id());
    if (m == null) return null;
    for (Cinemeta.Release r : m.releases()) {
      if (r.season() == season && r.episode() == episode) return r.thumbnail();
    }
    return null;
  }

  /** Paints {@code url} cover-cropped into the rectangle with optional vertical bias (0.0=top, 0.5=center). */
  private static boolean paintCover(Graphics2D g, String url, double x, double y, double w, double h) {
    return paintCoverBiased(g, url, x, y, w, h, 0.5);
  }

  private static boolean paintCoverBiased(Graphics2D g, String url, double x, double y, double w, double h, double yBias) {
    BufferedImage img = url == null ? null : Artwork.get(url);
    if (img == null) return false;
    Graphics2D gi = (Graphics2D) g.create();
    gi.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    gi.clip(new Rectangle2D.Double(x, y, w, h));
    double s = Math.max(w / img.getWidth(), h / img.getHeight());
    double dw = img.getWidth() * s;
    double dh = img.getHeight() * s;
    gi.drawImage(img, (int) Math.round(x + (w - dw) / 2), (int) Math.round(y + (h - dh) * yBias),
        (int) Math.ceil(dw), (int) Math.ceil(dh), null);
    gi.dispose();
    return true;
  }

  /** Settings → Metadata → Season Posters (TMDB with a key, else TVmaze). */
  private boolean seasonPostersEnabled() {
    return Boolean.parseBoolean(prefs.getProperty("meta.seasonPosters", "true"));
  }

  /**
   * Season tile: the season's poster (TMDB / TVmaze, see {@link SeasonPosters}), else the series' poster, else its
   * first-episode still cropped to a poster; "Season N" underneath, plus watched badge.
   */
  private JComponent seasonCard(MediaCatalog.MediaCard item, int season, boolean selected) {
    boolean posters = seasonPostersEnabled();
    String still = thumbnailOf(item, season, 1);
    List<MediaCatalog.EpisodeItem> seasonEps = MediaCatalog.episodesFor(item, season);
    int totalEps = seasonEps.size();
    int watchedEps = 0;
    for (MediaCatalog.EpisodeItem ep : seasonEps) {
      if (ep.watched() || watchedIds.contains(item.id() + ":" + ep.season() + ":" + ep.episode())) watchedEps++;
    }
    final int total = totalEps;
    final int done = watchedEps;
    boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int ph = (int) (w * 1.5);
        Shape art = new RoundRectangle2D.Double(2, 2, w - 4, ph - 4, 18, 18);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(art);
        // The season's own poster, else the series' poster; the cropped episode still only when neither has loaded.
        String poster = posters ? SeasonPosters.cached(item.id(), season) : null;
        if (!paintCover(a, poster, 2, 2, w - 4, ph - 4) && !paintArt(a, item, 2, 2, w - 4, ph - 4, false)) {
          paintCover(a, still, 2, 2, w - 4, ph - 4); // over paintArt's drawn placeholder
        }
        a.setPaint(new GradientPaint(0, ph * 0.55f, new Color(0, 0, 0, 0), 0, ph, new Color(0, 0, 0, 170)));
        a.fill(art);
        if (total > 0 && done >= total) {
          a.setColor(new Color(34, 197, 94, 235));
          a.fillOval(w - 38, 12, 26, 26);
          Theme.drawIcon(a, Theme.Icon.CHECK, w - 32, 18, 14, Color.WHITE);
        } else if (done > 0) {
          String badge = done + "/" + total;
          a.setFont(Theme.font(Font.BOLD, 11.5f));
          FontMetrics bfm = a.getFontMetrics();
          int bw = bfm.stringWidth(badge) + 16;
          a.setColor(new Color(0, 0, 0, 190));
          a.fillRoundRect(w - bw - 10, 12, bw, 22, 11, 11);
          a.setColor(new Color(255, 255, 255, 65));
          a.drawRoundRect(w - bw - 10, 12, bw, 22, 11, 11);
          a.setColor(Color.WHITE);
          a.drawString(badge, w - bw - 2, 27);
        }
        a.setColor(Color.WHITE);
        a.setFont(Theme.font(Font.BOLD, 30f));
        String big = season == 0 ? "SP" : String.valueOf(season);
        a.drawString(big, 14, ph - 16);
        a.dispose();
        if (selected || hov[0]) {
          g2.setColor(selected ? Theme.DANGER : Theme.alpha(Theme.TEXT, 150));
          g2.setStroke(new BasicStroke(3f));
          g2.draw(new RoundRectangle2D.Double(2, 2, w - 4, ph - 4, 18, 18));
        }
        g2.setFont(Theme.font(selected ? Font.BOLD : Font.PLAIN, 17f));
        g2.setColor(selected ? Theme.TEXT : Theme.TEXT_MUTED);
        String label = season == 0 ? "Specials" : "Season " + season;
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(label, (w - fm.stringWidth(label)) / 2f, ph + 26);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(Theme.s(160), 160 * 3 / 2 + 38));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mousePressed(MouseEvent e) { maybePopup(e); }
      @Override public void mouseReleased(MouseEvent e) { maybePopup(e); }
      private void maybePopup(MouseEvent e) {
        if (!e.isPopupTrigger() || total == 0) return;
        Theme.ContextMenu menu = new Theme.ContextMenu();
        String sLabel = season == 0 ? "Specials" : "Season " + season;
        menu.addHeader(LocalTitles.of(item) + "  \u00B7  " + I18n.display(sLabel) + "  \u00B7  " + done + "/" + total);
        boolean allDone = done >= total;
        JMenuItem mi = new Theme.MenuItem(allDone ? "Mark " + sLabel + " unwatched" : "Mark " + sLabel + " watched");
        mi.addActionListener(ev -> {
          setSeasonWatched(item, season, !allDone);
          showDetailsPage(item, season, null);
        });
        menu.add(mi);
        menu.show(c, e.getX(), e.getY());
      }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e) && !selected) showDetailsPage(item, season, null);
      }
    });
    return c;
  }

  /** Landscape episode card: still, "S1 E1" chip, title, synopsis, runtime / IMDb / air date, watched & progress indicators. */
  private JComponent episodeCard(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep, boolean selected) {
    String still = thumbnailOf(item, ep.season(), ep.episode());
    String epKey = item.id() + ":" + ep.season() + ":" + ep.episode();
    // Settings → Metadata → Per-Episode Ratings.
    String rawRating = Boolean.parseBoolean(prefs.getProperty("meta.episodeRatings", "true")) ? Cinemeta.EPISODE_RATING.get(epKey) : null;
    String rating = rawRating == null ? null : I18n.decimal(rawRating.trim()); // 7,5 in Turkish
    boolean watched = ep.watched() || watchedIds.contains(epKey);
    double progress = watched ? 0.0 : episodeProgressFor(item.id(), ep.season(), ep.episode());
    boolean[] hov = {false};
    boolean[] badgeHov = {false};
    Rectangle[] badgeBounds = {new Rectangle(0, 0, 0, 0)};
    List<String> lines = new ArrayList<>();
    String[] wrapped = {null}; // the plot in lines
    String plotLang = shownMetadataLanguage();
    String plotKey = tmdbKeyIfEnabled();
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int h = getHeight();
        Shape card = new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 18, 18);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(card);
        a.setColor(Theme.SURFACE);
        a.fillRect(0, 0, w, h);
        if (!paintCover(a, still, 0, 0, w, h)) paintArt(a, item, 0, 0, w, h, true);
        if (watched) {
          a.setColor(new Color(0, 0, 0, 88));
          a.fillRect(0, 0, w, h);
        }
        a.setPaint(new LinearGradientPaint(0, 0, 0, h, new float[]{0f, 0.22f, 0.55f, 1f},
            new Color[]{new Color(0, 0, 0, 0), new Color(0, 0, 0, 10), new Color(0, 0, 0, 175), new Color(0, 0, 0, 232)}));
        a.fillRect(0, 0, w, h);
        int x = 18;
        // chip
        String code = ep.season() == 0 ? "SP " + ep.episode() : "S" + ep.season() + " E" + ep.episode();
        a.setFont(Theme.font(Font.BOLD, 12f));
        FontMetrics cf = a.getFontMetrics();
        int cy = h - 152;
        a.setColor(new Color(255, 255, 255, 46));
        a.fillRoundRect(x, cy, cf.stringWidth(code) + 18, 24, 12, 12);
        a.setColor(Color.WHITE);
        a.drawString(code, x + 9, cy + 16);
        // title
        a.setFont(Theme.font(Font.BOLD, 19f));
        a.setColor(watched ? new Color(225, 227, 232) : Color.WHITE);
        a.drawString(ellipsize(I18n.episodeTitle(ep.episode(), ep.title()), a.getFontMetrics(), w - 2 * x), x, cy + 50);
        // synopsis, 3 lines
        a.setFont(Theme.font(Font.PLAIN, 14f));
        a.setColor(new Color(230, 232, 236));
        String plot = EpisodePlots.of(item.id(), ep.season(), ep.episode(), ep.overview(), plotLang, plotKey,
            () -> SwingUtilities.invokeLater(() -> { if (frame != null) frame.repaint(); }));
        if (!plot.equals(wrapped[0])) {
          wrapped[0] = plot;
          lines.clear();
          QuickLook.wrap(plot, a.getFontMetrics(), w - 2 * x, 3, lines);
        }
        int ly = cy + 74;
        for (String l : lines) {
          a.drawString(l, x, ly);
          ly += 20;
        }
        // footer
        int fy = h - (progress > 0.02 ? 20 : 16);
        a.setFont(Theme.font(Font.PLAIN, 14f));
        FontMetrics ff = a.getFontMetrics();
        int fx = x;
        if (ep.duration() != null && !ep.duration().isBlank()) {
          a.setColor(Color.WHITE);
          a.drawString(I18n.runtime(ep.duration()), fx, fy);
          fx += ff.stringWidth(I18n.runtime(ep.duration())) + 14;
        }
        if (rating != null) {
          a.setFont(Theme.font(Font.BOLD, 9.5f));
          FontMetrics mf = a.getFontMetrics();
          int mw = mf.stringWidth("IMDb") + 6;
          a.setColor(IMDB_YELLOW);
          a.fillRoundRect(fx, fy - 12, mw, 14, 4, 4);
          a.setColor(Color.BLACK);
          a.drawString("IMDb", fx + 3, fy - 1);
          a.setFont(Theme.font(Font.BOLD, 14f));
          a.setColor(IMDB_YELLOW);
          a.drawString(rating, fx + mw + 6, fy);
        }
        if (ep.airDate() != null && !ep.airDate().isBlank()) {
          a.setFont(Theme.font(Font.PLAIN, 14f));
          a.setColor(Color.WHITE);
          String aired = formatIsoDate(ep.airDate());
          a.drawString(aired, w - x - a.getFontMetrics().stringWidth(aired), fy);
        }
        // Top-right watched / resume / quick-mark pill
        if (watched) {
          String tag = "WATCHED";
          a.setFont(Theme.font(Font.BOLD, 11f));
          FontMetrics tf = a.getFontMetrics();
          int bw = tf.stringWidth(tag) + 34;
          int bh = 26;
          int bx = w - bw - 14;
          int by = 14;
          badgeBounds[0] = new Rectangle(bx, by, bw, bh);
          a.setColor(badgeHov[0] ? new Color(22, 163, 74, 245) : new Color(34, 197, 94, 230));
          a.fillRoundRect(bx, by, bw, bh, 13, 13);
          Theme.drawIcon(a, Theme.Icon.CHECK, bx + 9, by + 6, 14, Color.WHITE);
          a.setColor(Color.WHITE);
          a.drawString(tag, bx + 26, by + 17);
        } else if (progress > 0.02) {
          int pct = Math.min(99, Math.max(1, (int) Math.round(progress * 100)));
          String tag = badgeHov[0] ? "Mark watched" : (pct + "% · RESUME");
          a.setFont(Theme.font(Font.BOLD, 11f));
          FontMetrics tf = a.getFontMetrics();
          int bw = tf.stringWidth(tag) + 22;
          int bh = 26;
          int bx = w - bw - 14;
          int by = 14;
          badgeBounds[0] = new Rectangle(bx, by, bw, bh);
          a.setColor(badgeHov[0] ? Theme.alpha(Theme.DANGER, 235) : new Color(0, 0, 0, 195));
          a.fillRoundRect(bx, by, bw, bh, 13, 13);
          a.setColor(Theme.alpha(Theme.DANGER, 210));
          a.drawRoundRect(bx, by, bw, bh, 13, 13);
          a.setColor(Color.WHITE);
          a.drawString(tag, bx + 11, by + 17);
        } else if (hov[0]) {
          String tag = "Mark watched";
          a.setFont(Theme.font(Font.BOLD, 11f));
          FontMetrics tf = a.getFontMetrics();
          int bw = tf.stringWidth(tag) + 32;
          int bh = 26;
          int bx = w - bw - 14;
          int by = 14;
          badgeBounds[0] = new Rectangle(bx, by, bw, bh);
          a.setColor(badgeHov[0] ? Theme.alpha(Theme.DANGER, 230) : new Color(0, 0, 0, 180));
          a.fillRoundRect(bx, by, bw, bh, 13, 13);
          a.setColor(new Color(255, 255, 255, 70));
          a.drawRoundRect(bx, by, bw, bh, 13, 13);
          Theme.drawIcon(a, Theme.Icon.CHECK, bx + 9, by + 6, 13, Color.WHITE);
          a.setColor(Color.WHITE);
          a.drawString(tag, bx + 25, by + 17);
        } else {
          badgeBounds[0] = new Rectangle(0, 0, 0, 0);
        }
        // Bottom progress bar for in-progress episodes
        if (progress > 0.02) {
          int barH = 5;
          a.setColor(new Color(255, 255, 255, 55));
          a.fillRect(0, h - barH, w, barH);
          a.setColor(Theme.DANGER);
          a.fillRect(0, h - barH, Math.max(8, (int) Math.round(w * progress)), barH);
        }
        a.dispose();
        if (selected || hov[0]) {
          g2.setColor(selected ? Theme.DANGER : Theme.alpha(Color.WHITE, 140));
          g2.setStroke(new BasicStroke(selected ? 3f : 2f));
          g2.draw(card);
        }
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(440, 250));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(watched ? "Watched · click badge or right-click to toggle" : "Click to view streams · right-click to mark watched");
    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; badgeHov[0] = badgeBounds[0].contains(e.getPoint()); c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; badgeHov[0] = false; c.repaint(); }
      @Override public void mouseMoved(MouseEvent e) {
        boolean b = badgeBounds[0].contains(e.getPoint());
        if (b != badgeHov[0]) { badgeHov[0] = b; c.repaint(); }
      }
      @Override public void mousePressed(MouseEvent e) { maybePopup(e); }
      @Override public void mouseReleased(MouseEvent e) { maybePopup(e); }
      private void maybePopup(MouseEvent e) {
        if (!e.isPopupTrigger()) return;
        Theme.ContextMenu menu = new Theme.ContextMenu();
        menu.addHeader(shortCode(ep.code()) + "  \u00B7  " + I18n.episodeTitle(ep.episode(), ep.title()));
        JMenuItem toggleEp = new Theme.MenuItem(watched ? "Mark episode unwatched" : "Mark episode watched");
        toggleEp.addActionListener(ev -> {
          setWatched(epKey, !watched, true);
          showDetailsPage(item, ep.season(), selected ? ep : null);
        });
        menu.add(toggleEp);
        menu.addSeparator();
        String sLabel = ep.season() == 0 ? "Specials" : "Season " + ep.season();
        JMenuItem markSeason = new Theme.MenuItem("Mark all of " + sLabel + " watched");
        markSeason.addActionListener(ev -> {
          setSeasonWatched(item, ep.season(), true);
          showDetailsPage(item, ep.season(), selected ? ep : null);
        });
        menu.add(markSeason);
        JMenuItem unmarkSeason = new Theme.MenuItem("Mark all of " + sLabel + " unwatched");
        unmarkSeason.addActionListener(ev -> {
          setSeasonWatched(item, ep.season(), false);
          showDetailsPage(item, ep.season(), selected ? ep : null);
        });
        menu.add(unmarkSeason);
        menu.show(c, e.getX(), e.getY());
      }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        if (badgeBounds[0].width > 0 && badgeBounds[0].contains(e.getPoint())) {
          setWatched(epKey, !watched, true);
          showDetailsPage(item, ep.season(), selected ? ep : null);
          return;
        }
        showDetailsPage(item, ep.season(), ep);
      }
    };
    c.addMouseListener(ma);
    c.addMouseMotionListener(ma);
    return c;
  }

  /**
   * The plot in the metadata language (TMDB with a key, else the opening of the Wikipedia article), handed to
   * {@code onLocal} on the EDT; nothing when there is none or the language is English. The catalog's plot is
   * English. The metadata language is saved from the computer's language on first start, so with an English system
   * and, say, a Turkish interface it stays "en-US": the plot then follows the interface language.
   */
  private void localizedPlot(MediaCatalog.MediaCard item, boolean series, java.util.function.Consumer<String> onLocal) {
    if (item == null || item.id() == null || !item.id().startsWith("tt")) return;
    String lang = shownMetadataLanguage();
    String code = MultiLangTitles.normalizeLang(lang);
    if (code.isEmpty() || code.equals("en")) return;
    String key = tmdbKeyIfEnabled();
    Trakt.META_IO.execute(() -> {
      String local = TmdbClient.overview(key, lang, item.id(), series);
      if (series) {
        // Neither Wikidata nor TMDB has a title: TVmaze's, for a series made in that language.
        if (LocalTitles.of(item).equals(item.title())) LocalTitles.keep(item.id(), code, HomeTitles.title(item.id(), code));
        if (local == null) local = HomeTitles.plot(item.id(), lang);
      }
      if (local == null) local = WikiSummaries.summary(item.id(), lang);
      // Settings → Sync & Ratings → Translate Biographies & Plots (off by default): the English plot, translated.
      if (local == null && translateOn() && WikiSummaries.looksEnglish(item.synopsis())) {
        local = Translator.translate(item.synopsis(), code);
      }
      if (local == null) return;
      String text = local;
      SwingUtilities.invokeLater(() -> onLocal.accept(text));
    });
  }

  private String shownMetadataLanguage() {
    String metaLang = prefs.getProperty("meta.language", I18n.defaultMetadataLanguage());
    return MultiLangTitles.normalizeLang(metaLang).equals("en") && !I18n.isEnglish()
        ? I18n.languageByCode(I18n.currentCode()).metadataTag() : metaLang;
  }

  /** The last answer of {@link #titleLanguage}: asked for with every title painted. */
  private volatile String[] titleLanguage = {"", ""};

  /** The language titles are shown in (ISO 639-1), chosen as for the plots. */
  private String titleLanguage() {
    String tag = shownMetadataLanguage();
    String[] last = titleLanguage;
    if (!last[0].equals(tag)) titleLanguage = last = new String[]{tag, MultiLangTitles.normalizeLang(tag)};
    return last[1];
  }

  /** Settings → Sync & Ratings → Translate Biographies & Plots (Google Translate; off by default). */
  private boolean translateOn() {
    return Boolean.parseBoolean(prefs.getProperty(Translator.PREF, "false"));
  }

  private String tmdbKeyIfEnabled() {
    if (!Boolean.parseBoolean(prefs.getProperty("meta.tmdbEnrich", "true"))) return "";
    return prefs.getProperty("meta.tmdbApiKey", "").trim();
  }

  private String mdblistApiKey() {
    String k = prefs.getProperty("meta.mdblistApiKey", "").trim();
    if (!k.isEmpty()) return k;
    return trackers.get("mdblist.apiKey");
  }

  private boolean hasRichCachedCast(String imdbId) {
    List<MediaCatalog.CastMember> tm = TmdbClient.cachedCast(imdbId);
    if (tm != null && !tm.isEmpty()) return true;
    List<MediaCatalog.CastMember> tr = trakt.cachedPeople(imdbId);
    return tr != null && !tr.isEmpty();
  }

  private boolean hasRichCachedVideos(String imdbId) {
    List<MediaCatalog.TrailerItem> tm = TmdbClient.cachedVideos(imdbId);
    if (tm != null && !tm.isEmpty()) return true;
    List<MediaCatalog.TrailerItem> tr = trakt.cachedVideos(imdbId);
    return tr != null && !tr.isEmpty();
  }

  private List<MediaCatalog.CastMember> initialCastFor(MediaCatalog.MediaCard item) {
    List<MediaCatalog.CastMember> tm = TmdbClient.cachedCast(item.id());
    if (tm != null && !tm.isEmpty()) return tm;
    List<MediaCatalog.CastMember> tr = trakt.cachedPeople(item.id());
    if (tr != null && !tr.isEmpty()) return tr;
    List<String> fallback = MediaCatalog.castFor(item);
    List<MediaCatalog.CastMember> out = new ArrayList<>(fallback.size());
    for (String name : fallback) {
      out.add(new MediaCatalog.CastMember(name, "", null, null, null, 0L));
    }
    return out;
  }

  private List<MediaCatalog.CastMember> fetchFullCast(MediaCatalog.MediaCard item, boolean show,
                                                      String tmdbKey, String lang) {
    List<MediaCatalog.CastMember> list = List.of();
    if (TmdbClient.usable(tmdbKey)) {
      list = TmdbClient.cast(tmdbKey, lang, item.id(), show);
    }
    if (list.isEmpty()) {
      list = trakt.people(item.id(), show);
    }
    return list;
  }

  private List<MediaCatalog.TrailerItem> initialTrailersFor(MediaCatalog.MediaCard item) {
    List<MediaCatalog.TrailerItem> base = MediaCatalog.TRAILER_LIST.getOrDefault(item.id(), List.of());
    List<MediaCatalog.TrailerItem> tm = TmdbClient.cachedVideos(item.id());
    if (tm != null && !tm.isEmpty()) return mergeVideos(tm, base);
    List<MediaCatalog.TrailerItem> tr = trakt.cachedVideos(item.id());
    if (tr != null && !tr.isEmpty()) return mergeVideos(tr, base);
    if (!base.isEmpty()) return base;
    String single = MediaCatalog.TRAILERS.get(item.id());
    return single == null ? List.of() : List.of(new MediaCatalog.TrailerItem(single, "Trailer", "Trailer", true));
  }

  private List<MediaCatalog.TrailerItem> fetchAllTrailers(MediaCatalog.MediaCard item, boolean show,
                                                          String tmdbKey, String lang) {
    List<MediaCatalog.TrailerItem> primary = List.of();
    if (TmdbClient.usable(tmdbKey)) {
      primary = TmdbClient.videos(tmdbKey, lang, item.id(), show);
    }
    if (primary.isEmpty()) {
      primary = trakt.videos(item.id(), show);
    }
    List<MediaCatalog.TrailerItem> base = MediaCatalog.TRAILER_LIST.getOrDefault(item.id(), List.of());
    return mergeVideos(primary, base);
  }

  private static List<MediaCatalog.TrailerItem> mergeVideos(List<MediaCatalog.TrailerItem> primary,
                                                            List<MediaCatalog.TrailerItem> secondary) {
    List<MediaCatalog.TrailerItem> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (MediaCatalog.TrailerItem v : primary) if (seen.add(v.ytId())) out.add(v);
    for (MediaCatalog.TrailerItem v : secondary) if (seen.add(v.ytId())) out.add(v);
    return List.copyOf(out);
  }

  /** Populates Rotten Tomatoes critics (Tomatometer) and audience (Popcornmeter) badges beside IMDb. */
  private void populateRtBadges(JPanel slot, RottenTomatoes.Score rt, float size) {
    slot.removeAll();
    if (rt == null || !rt.hasAny()) return;
    if (rt.critics() >= 0) {
      slot.add(rtBadge(rt.critics(), false, rt.certified(), rt.url(), size));
    }
    if (rt.audience() >= 0) {
      slot.add(rtBadge(rt.audience(), true, false, rt.url(), size));
    }
  }

  /** Draws a Rotten Tomatoes score badge (tomato/splat for critics, popcorn bucket for audience). */
  private JComponent rtBadge(int score, boolean audience, boolean certified, String url, float size) {
    String pct = score + "%";
    boolean fresh = score >= 60;
    boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int h = getHeight();
        int iconS = (int) Math.round(size * 1.05);
        int ix = 2;
        int iy = (h - iconS) / 2;

        if (!audience) {
          if (fresh) {
            // Fresh red tomato with green stem/leaf (and subtle gold ring when Certified Fresh)
            if (certified) {
              g2.setColor(new Color(245, 197, 24));
              g2.setStroke(new BasicStroke(1.6f));
              g2.drawOval(ix - 1, iy, iconS + 2, iconS + 2);
            }
            g2.setColor(new Color(235, 48, 38));
            g2.fillOval(ix + 1, iy + 3, iconS - 2, iconS - 3);
            g2.setColor(new Color(255, 125, 110, 140));
            g2.fillOval(ix + 4, iy + 5, Math.max(3, iconS / 4), Math.max(2, iconS / 5));
            g2.setColor(new Color(52, 199, 89));
            g2.fillPolygon(
                new int[]{ix + iconS / 2, ix + iconS / 2 - 4, ix + iconS / 2 + 4},
                new int[]{iy + 1, iy + 5, iy + 5}, 3);
          } else {
            // Rotten green splat
            g2.setColor(new Color(62, 185, 80));
            g2.fillOval(ix + 2, iy + 3, iconS - 4, iconS - 4);
            g2.fillOval(ix, iy + iconS / 2 - 2, 5, 5);
            g2.fillOval(ix + iconS - 5, iy + 2, 5, 5);
            g2.fillOval(ix + iconS - 4, iy + iconS - 6, 4, 4);
          }
        } else {
          // Audience popcorn bucket (red/white striped with golden kernels when >=60%, muted green when <60%)
          int bw = Math.max(10, iconS - 4);
          int bh = Math.max(9, iconS - 6);
          int bx = ix + (iconS - bw) / 2;
          int by = iy + iconS - bh;
          g2.setColor(fresh ? new Color(250, 204, 21) : new Color(145, 180, 95));
          g2.fillOval(bx + 1, by - 4, 5, 5);
          g2.fillOval(bx + bw / 2 - 2, by - 5, 5, 5);
          g2.fillOval(bx + bw - 5, by - 4, 5, 5);
          g2.setColor(fresh ? new Color(235, 55, 45) : new Color(95, 140, 82));
          g2.fillRoundRect(bx, by, bw, bh, 3, 3);
          g2.setColor(new Color(255, 255, 255, 210));
          g2.fillRect(bx + bw / 3, by + 1, Math.max(2, bw / 6), bh - 2);
          g2.fillRect(bx + (bw * 2) / 3, by + 1, Math.max(2, bw / 6), bh - 2);
        }

        g2.setFont(Theme.font(Font.BOLD, size));
        FontMetrics rf = g2.getFontMetrics();
        Color textCol = !audience
            ? (fresh ? new Color(255, 92, 82) : new Color(102, 214, 118))
            : (fresh ? new Color(250, 204, 21) : new Color(145, 198, 120));
        g2.setColor(hov[0] ? Theme.blend(textCol, Color.WHITE, 0.25f) : textCol);
        g2.drawString(pct, ix + iconS + 6, (h + rf.getAscent() - rf.getDescent()) / 2f);
        g2.dispose();
      }
    };
    FontMetrics rf = c.getFontMetrics(Theme.font(Font.BOLD, size));
    int iconS = (int) Math.round(size * 1.05);
    c.setPreferredSize(new Dimension(2 + iconS + 6 + rf.stringWidth(pct) + 4, (int) (size * 1.6)));
    String tip = !audience
        ? ("Rotten Tomatoes Tomatometer: " + pct + (certified ? " · Certified Fresh" : fresh ? " · Fresh" : " · Rotten"))
        : ("Rotten Tomatoes Audience Score: " + pct);
    c.setToolTipText(Theme.plain(url != null ? tip + " · Click to open on Rotten Tomatoes" : tip));
    if (url != null) {
      c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      c.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
        @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
        @Override public void mouseClicked(MouseEvent e) {
          if (SwingUtilities.isLeftMouseButton(e)) AutoUpdateClient.openUrl(url);
        }
      });
    }
    return c;
  }

  /** Renders or updates the Cast section with portraits, actor names, character names, and click-for-info. */
  private void renderCastBlock(JPanel castBlock, List<MediaCatalog.CastMember> cast, Runnable returnToDetails) {
    castBlock.removeAll();
    if (cast.isEmpty()) {
      castBlock.revalidate();
      castBlock.repaint();
      return;
    }
    castBlock.add(Box.createVerticalStrut(40));
    castBlock.add(detailsHeading("Cast"));
    JPanel row = flushRow(18);
    for (MediaCatalog.CastMember cm : cast) {
      row.add(castMember(cm, () -> showPersonPage(cm, returnToDetails)));
    }
    castBlock.add(fullWidth(horizontalScroller(row, 192)));
    castBlock.revalidate();
    castBlock.repaint();
  }

  /** Clickable circular portrait with actor name and character name underneath. */
  private JComponent castMember(MediaCatalog.CastMember cm, Runnable onClick) {
    String name = cm.name();
    String character = cm.character() == null ? "" : cm.character().trim();
    String photoUrl = cm.photoUrl();
    Color base = avatarColorFor(name);
    boolean[] hov = {false};

    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int d = Theme.s(108);
        int ax = (w - d) / 2;
        int ay = 4;

        Shape circle = new Ellipse2D.Double(ax, ay, d, d);
        Graphics2D ac = (Graphics2D) g2.create();
        ac.clip(circle);
        boolean painted = photoUrl != null && paintCoverBiased(ac, photoUrl, ax, ay, d, d, 0.20);
        if (!painted) {
          ac.setPaint(new GradientPaint(ax, ay, Theme.blend(base, Color.WHITE, 0.22f), ax + d, ay + d, base.darker()));
          ac.fillRect(ax, ay, d, d);
          ac.setColor(Color.WHITE);
          ac.setFont(Theme.font(Font.BOLD, d * 0.42f));
          String ch = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT);
          FontMetrics fm = ac.getFontMetrics();
          ac.drawString(ch, ax + (d - fm.stringWidth(ch)) / 2, ay + (d + fm.getAscent() - fm.getDescent()) / 2);
        }
        if (hov[0]) {
          ac.setColor(new Color(255, 255, 255, 28));
          ac.fillRect(ax, ay, d, d);
        }
        ac.dispose();

        // Subtle ring (brightens to gold on hover)
        boolean ring = hov[0] && !TvPop.on();
        g2.setColor(ring ? Theme.GOLD : Theme.alpha(Color.WHITE, 42));
        g2.setStroke(new BasicStroke(ring ? 2.6f : 1.2f));
        g2.draw(new Ellipse2D.Double(ax + 0.5, ay + 0.5, d - 1, d - 1));

        // Actor name
        g2.setFont(Theme.font(hov[0] ? Font.BOLD : Font.PLAIN, 15f));
        FontMetrics nfm = g2.getFontMetrics();
        String shownName = ellipsize(name, nfm, w - 6);
        int ny = ay + d + 22;
        g2.setColor(hov[0] ? Theme.GOLD : Theme.TEXT);
        g2.drawString(shownName, (w - nfm.stringWidth(shownName)) / 2f, ny);

        // Character name underneath
        if (!character.isEmpty()) {
          g2.setFont(Theme.font(Font.PLAIN, 13f));
          FontMetrics cfm = g2.getFontMetrics();
          String shownChar = ellipsize(character, cfm, w - 6);
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(shownChar, (w - cfm.stringWidth(shownChar)) / 2f, ny + 19);
        }
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(128, 182));
    TvPop.attach(c, TvPop.WIDE, false, () -> new Rectangle(0, 0, c.getWidth(), Theme.s(108) + 6));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(Theme.plain(character.isEmpty() ? (name + " · Click for info") : (name + " as " + character + " · Click for info")));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e) && onClick != null) onClick.run();
      }
    });
    return c;
  }

  /** What the Featurettes section shows: filled in as the sources answer. */
  private static final class FeaturetteState {
    List<MediaCatalog.TrailerItem> tmdb = List.of();
    List<MediaCatalog.TrailerItem> youtube = List.of();
    List<StremioAddons.Stream> torrents = List.of();
    List<StremioAddons.Stream> addons = List.of();
  }

  private static List<MediaCatalog.TrailerItem> trailersOnly(List<MediaCatalog.TrailerItem> v) {
    return v.stream().filter(t -> !Featurettes.isFeaturetteType(t.type())).toList();
  }

  private static List<MediaCatalog.TrailerItem> featurettesOnly(List<MediaCatalog.TrailerItem> v) {
    // TMDB files music loops and ads as featurettes too ("10 Hour LoFi", "Digital Edition Ad").
    return v.stream().filter(t -> Featurettes.isFeaturetteType(t.type()) && !Featurettes.isJunk(t.title())).toList();
  }

  /** The Featurettes section: TMDB's and YouTube's videos (one row, by category), then torrent extras. */
  private void renderFeaturettesBlock(JPanel block, MediaCatalog.MediaCard item, FeaturetteState f) {
    List<MediaCatalog.TrailerItem> vids = new ArrayList<>(f.tmdb);
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (MediaCatalog.TrailerItem t : vids) seen.add(t.ytId());
    for (MediaCatalog.TrailerItem t : f.youtube) if (seen.add(t.ytId())) vids.add(t);
    // The add-ons' and the torrent indexes' extras are cards in the same row (their own categories in its picker).
    // Filed by kind, with the videos of that kind (no separate "add-ons" / "torrents" categories).
    Map<String, List<java.util.function.Supplier<JComponent>>> extra = new LinkedHashMap<>();
    List<StremioAddons.Stream> extras = new ArrayList<>(f.torrents); // torrent extras first, then the add-ons'
    extras.addAll(f.addons);
    // The cards show the title's backdrop (each a different crop of it) under the release name.
    String backdrop = MediaCatalog.BACKGROUNDS.getOrDefault(item.id(),
        item.id().matches("tt\\d+") ? "https://images.metahub.space/background/medium/" + item.id() + "/img" : null);
    int n = 0;
    for (StremioAddons.Stream st : extras) {
      int idx = n++;
      extra.computeIfAbsent(Featurettes.typeOf(extrasName(st)), k -> new ArrayList<>()).add(() -> extrasCard(st, backdrop, idx));
    }
    renderTrailersBlock(block, item, vids, "Featurettes", extra);
  }

  /** The release name of an extras stream, its first line ("Movie (1999) + Extras 1080p BluRay"). */
  private static String extrasName(StremioAddons.Stream st) {
    String text = st.title() == null || st.title().isBlank() ? st.name() : st.title();
    if (text == null) return "";
    String first = text.lines().map(String::trim).filter(l -> !l.isEmpty()).findFirst().orElse("");
    // The add-on's file path ("Folder/Bonus/The Matrix (1999).mp4"): its last part reads best.
    return first.replaceAll("^.*/", "").replaceAll("\\s+", " ").trim();
  }

  /** The size an add-on's stream text names ("💾 2.55 GB"), or "". */
  private static String extrasSize(StremioAddons.Stream st) {
    String text = (st.title() == null ? "" : st.title()) + " " + (st.name() == null ? "" : st.name());
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?\\s?(?:GB|MB|GiB|MiB))").matcher(text);
    return m.find() ? I18n.sizesIn(m.group(1)) : "";
  }

  /** An extras stream as a card the size of the video cards: a play tile with the release name, then its source. */
  private JComponent extrasCard(StremioAddons.Stream st, String image, int index) {
    double bias = new double[]{0.5, 0.2, 0.8, 0.35, 0.65}[Math.floorMod(index, 5)];
    String name = extrasName(st);
    String by = st.addonName() == null ? "" : st.addonName();
    String size = extrasSize(st);
    boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int ih = Theme.s(186);
        Shape art = new RoundRectangle2D.Double(1, 1, w - 2, ih - 2, 16, 16);
        g2.setColor(Theme.blend(Theme.SURFACE, Theme.BG, hov[0] ? 0.0f : 0.25f));
        g2.fill(art);
        // The title's backdrop under a shade that keeps the release name readable.
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(art);
        boolean painted = paintCoverBiased(a, image, 1, 1, w - 2, ih - 2, bias);
        if (painted) {
          a.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 200), 0, ih, new Color(0, 0, 0, hov[0] ? 70 : 110)));
          a.fillRect(0, 0, w, ih);
        }
        a.dispose();
        // The release name in the tile (two lines at most).
        g2.setFont(Theme.font(Font.BOLD, 14.5f));
        FontMetrics fm = g2.getFontMetrics();
        List<String> lines = new ArrayList<>();
        QuickLook.wrap(name, fm, w - 36, 2, lines);
        g2.setColor(painted ? Color.WHITE : Theme.TEXT); // white over the shaded backdrop
        int y = Theme.s(30);
        for (String l : lines) { g2.drawString(l, 18, y); y += fm.getHeight(); }
        int pd = hov[0] ? 58 : 52;
        g2.setColor(new Color(255, 255, 255, hov[0] ? 245 : 215));
        g2.fillOval((w - pd) / 2, ih - pd - Theme.s(22), pd, pd);
        Theme.drawIcon(g2, Theme.Icon.PLAY, w / 2.0 - 10, ih - pd / 2.0 - Theme.s(22) - 11, 22, new Color(18, 20, 26));
        if (hov[0] && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.2f));
          g2.draw(art);
        }
        g2.setFont(Theme.font(Font.BOLD, 15.5f));
        g2.setColor(hov[0] ? Theme.GOLD : Theme.TEXT);
        g2.drawString(ellipsize(by.isEmpty() ? I18n.t("Extras") : by, g2.getFontMetrics(), w - 4), 2, ih + 25);
        g2.setFont(Theme.font(Font.PLAIN, 13f));
        g2.setColor(Theme.TEXT_MUTED);
        String sub = (st.isTorrent() ? "Torrent" : I18n.t("Add-on")) + (size.isEmpty() ? "" : " \u00B7 " + size);
        g2.drawString(ellipsize(sub, g2.getFontMetrics(), w - 4), 2, ih + 45);
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(330, 244));
    TvPop.attach(c, TvPop.WIDE, false, () -> new Rectangle(0, 0, c.getWidth(), Theme.s(186)));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(Theme.plain(name));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        if (st.isTorrent()) playTorrent(name, st, resumeContext(LastSource.torrentIdentity(st.infoHash(), st.fileIdx())));
        else if (st.url() != null) playInApp(name, by, StremioAddons.sourceFor(st.url()), null,
            resumeContext(LastSource.textIdentity(name, by)));
      }
    });
    return c;
  }

  /** Renders or updates the Trailers section with a category filter dropdown pill and horizontal video cards. */
  private void renderTrailersBlock(JPanel trailersBlock, MediaCatalog.MediaCard item,
                                   List<MediaCatalog.TrailerItem> videos, String headingText) {
    renderTrailersBlock(trailersBlock, item, videos, headingText, Map.of());
  }

  /**
   * As above, with more cards in the same row ({@code extra}: category -> card makers, e.g. the add-ons' and the
   * torrent indexes' extras of the Featurettes section); they join "All" and get their own category.
   */
  private void renderTrailersBlock(JPanel trailersBlock, MediaCatalog.MediaCard item,
                                   List<MediaCatalog.TrailerItem> videos, String headingText,
                                   Map<String, List<java.util.function.Supplier<JComponent>>> extra) {
    trailersBlock.removeAll();
    int extraCount = 0;
    for (List<java.util.function.Supplier<JComponent>> l : extra.values()) extraCount += l.size();
    if (videos.isEmpty() && extraCount == 0) {
      trailersBlock.revalidate();
      trailersBlock.repaint();
      return;
    }

    // Collect distinct video categories in display priority order.
    Map<String, List<MediaCatalog.TrailerItem>> byType = new LinkedHashMap<>();
    List<String> order = List.of("Trailer", "Teaser", "Clip", "Featurette", "Behind the Scenes", "Opening Credits", "Bloopers", "Recap");
    for (String cat : order) {
      for (MediaCatalog.TrailerItem v : videos) {
        if (cat.equalsIgnoreCase(v.type())) {
          byType.computeIfAbsent(cat, k -> new ArrayList<>()).add(v);
        }
      }
    }
    for (MediaCatalog.TrailerItem v : videos) {
      boolean known = false;
      for (String cat : order) if (cat.equalsIgnoreCase(v.type())) known = true;
      if (known) continue; // already grouped above
      String other = v.type() == null || v.type().isBlank() ? "Other" : v.type();
      String key = byType.keySet().stream().filter(k -> k.equalsIgnoreCase(other)).findFirst().orElse(other);
      byType.computeIfAbsent(key, k -> new ArrayList<>()).add(v);
    }

    int total = videos.size() + extraCount;
    int extraKinds = 0;
    for (Map.Entry<String, List<java.util.function.Supplier<JComponent>>> en : extra.entrySet()) {
      if (!en.getValue().isEmpty() && !byType.containsKey(en.getKey())) extraKinds++;
    }
    int kinds = byType.size() + extraKinds;
    String defaultCat = !extra.isEmpty() || !"Trailers".equals(headingText) ? (kinds == 1 && byType.size() == 1 ? byType.keySet().iterator().next() : "All")
        : byType.containsKey("Trailer") ? "Trailer"
        : (byType.size() == 1 ? byType.keySet().iterator().next() : "All");
    String[] selectedCat = {defaultCat};

    trailersBlock.add(Box.createVerticalStrut(40));

    // Header row: "Trailers" + category filter dropdown pill ("Trailer v")
    JPanel headRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    headRow.setOpaque(false);
    headRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel heading = new JLabel(I18n.t(headingText));
    heading.setFont(Theme.font(Font.BOLD, 26f));
    heading.setForeground(Theme.TEXT);
    headRow.add(heading);
    headRow.add(Box.createHorizontalStrut(14));

    JPanel rowHolder = new JPanel(new BorderLayout());
    rowHolder.setOpaque(false);
    rowHolder.setAlignmentX(Component.LEFT_ALIGNMENT);

    JButton catPill = new JButton() {
      private boolean hov;
      {
        addMouseListener(new MouseAdapter() {
          @Override public void mouseEntered(MouseEvent e) { hov = true; repaint(); }
          @Override public void mouseExited(MouseEvent e) { hov = false; repaint(); }
        });
      }
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        g2.setColor(hov ? new Color(255, 255, 255, 42) : new Color(0, 0, 0, 120));
        g2.fillRoundRect(0, 0, w, h, h, h);
        g2.setColor(new Color(255, 255, 255, hov ? 95 : 52));
        g2.setStroke(new BasicStroke(1.1f));
        g2.drawRoundRect(0, 0, w - 1, h - 1, h, h);
        g2.setFont(getFont());
        FontMetrics fm = g2.getFontMetrics();
        String lbl = getText();
        g2.setColor(Theme.TEXT);
        g2.drawString(lbl, 16, (h + fm.getAscent() - fm.getDescent()) / 2f);
        Theme.drawIcon(g2, Theme.Icon.CHEVRON_DOWN, w - 26, (h - 14) / 2.0, 14, Theme.TEXT_MUTED);
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() {
        FontMetrics fm = getFontMetrics(getFont());
        return new Dimension(fm.stringWidth(getText()) + 48, Theme.s(36));
      }
    };
    catPill.setFont(Theme.font(Font.BOLD, 14f));
    catPill.setContentAreaFilled(false);
    catPill.setBorderPainted(false);
    catPill.setFocusPainted(false);
    catPill.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    Runnable refreshRow = () -> {
      catPill.setText(I18n.t(selectedCat[0]));
      catPill.revalidate();
      catPill.repaint();
      boolean all = "All".equals(selectedCat[0]);
      // A category holds its videos and the extras of the same kind (a "Behind the Scenes" release with those videos).
      List<java.util.function.Supplier<JComponent>> extraHere = extra.get(selectedCat[0]);
      List<MediaCatalog.TrailerItem> filtered = all ? videos
          : byType.containsKey(selectedCat[0]) ? byType.get(selectedCat[0]) : extraHere != null ? List.of() : videos;
      JPanel row = flushRow(16);
      // The extras (the release's own bonus material) first, then the videos.
      if (all) {
        for (List<java.util.function.Supplier<JComponent>> l : extra.values()) for (java.util.function.Supplier<JComponent> mk : l) row.add(mk.get());
      } else if (extraHere != null) {
        for (java.util.function.Supplier<JComponent> mk : extraHere) row.add(mk.get());
      }
      for (MediaCatalog.TrailerItem v : filtered) row.add(trailerCard(item, v));
      rowHolder.removeAll();
      rowHolder.add(fullWidth(horizontalScroller(row, 252)), BorderLayout.CENTER);
      rowHolder.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(258)));
      rowHolder.revalidate();
      rowHolder.repaint();
    };

    catPill.addActionListener(e -> {
      // Categories (English keys) and their labels in the app language, with counts.
      List<String> keys = new ArrayList<>();
      List<String> opts = new ArrayList<>();
      if (kinds > 1) { keys.add("All"); opts.add(I18n.t("All") + " (" + total + ")"); }
      for (Map.Entry<String, List<MediaCatalog.TrailerItem>> en : byType.entrySet()) {
        keys.add(en.getKey());
        opts.add(I18n.t(en.getKey()) + " (" + (en.getValue().size() + extra.getOrDefault(en.getKey(), List.of()).size()) + ")");
      }
      for (Map.Entry<String, List<java.util.function.Supplier<JComponent>>> en : extra.entrySet()) {
        if (en.getValue().isEmpty() || byType.containsKey(en.getKey())) continue;
        keys.add(en.getKey());
        opts.add(I18n.t(en.getKey()) + " (" + en.getValue().size() + ")");
      }
      int cur = Math.max(0, keys.indexOf(selectedCat[0]));
      showChoicePopup(catPill, opts.toArray(new String[0]), opts.isEmpty() ? "" : opts.get(cur), 210, false, pick -> {
        int i = opts.indexOf(pick);
        if (i < 0) return;
        selectedCat[0] = keys.get(i);
        refreshRow.run();
      });
    });

    headRow.add(catPill);
    headRow.setBorder(Theme.pad(0, 0, 14, 0));
    headRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(54)));
    trailersBlock.add(headRow);
    trailersBlock.add(rowHolder);
    refreshRow.run();
    trailersBlock.revalidate();
    trailersBlock.repaint();
  }

  /** A Trakt comment card: user, text (spoilers hidden until clicked), "10/10  117 likes". */
  private JComponent commentCard(Trakt.Comment cm) {
    boolean[] reveal = {!cm.spoiler()};
    List<String> lines = new ArrayList<>();
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(Theme.alpha(Theme.BG, 215));
        g2.fillRoundRect(0, 0, w, h, 20, 20);
        int x = 20;
        g2.setFont(Theme.font(Font.BOLD, 16f));
        g2.setColor(Theme.TEXT);
        g2.drawString(ellipsize(cm.user(), g2.getFontMetrics(), w - 2 * x), x, 36);
        g2.setFont(Theme.font(Font.PLAIN, 14.5f));
        int y = 64;
        if (!reveal[0]) {
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(I18n.t("Contains spoilers · click to show"), x, y);
          y += 22;
        } else {
          if (lines.isEmpty()) QuickLook.wrap(cm.text().replaceAll("\\s+", " "), g2.getFontMetrics(), w - 2 * x, 5, lines);
          g2.setColor(Theme.blend(Theme.TEXT, Theme.BG, 0.12f));
          for (String l : lines) {
            g2.drawString(l, x, y);
            y += 22;
          }
        }
        g2.setFont(Theme.font(Font.BOLD, 13f));
        g2.setColor(Theme.TEXT_MUTED);
        String foot = (cm.rating() > 0 ? cm.rating() + "/10   " : "") + cm.likes() + (cm.likes() == 1 ? " like" : " likes");
        g2.drawString(foot, x, Math.min(h - 18, y + 8));
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(380, 226));
    if (cm.spoiler()) {
      c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      c.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { reveal[0] = true; c.repaint(); }
      });
    }
    return c;
  }

  /** YouTube video thumbnail card with play overlay, title and category label; clicks to play. */
  private JComponent trailerCard(MediaCatalog.MediaCard item, MediaCatalog.TrailerItem video) {
    String thumb = "https://i.ytimg.com/vi/" + video.ytId() + "/hqdefault.jpg";
    String title = (video.title() == null || video.title().isBlank()) ? video.type() : video.title();
    boolean showTypeSub = video.type() != null && !video.type().isBlank() && !video.type().equalsIgnoreCase(title);
    boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int ih = Theme.s(186);
        Shape art = new RoundRectangle2D.Double(1, 1, w - 2, ih - 2, 16, 16);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(art);
        if (!paintCover(a, thumb, 1, 1, w - 2, ih - 2)) paintArt(a, item, 1, 1, w - 2, ih - 2, true);
        a.setColor(new Color(0, 0, 0, hov[0] ? 45 : 85));
        a.fillRect(0, 0, w, ih);
        int pd = hov[0] ? 58 : 52;
        a.setColor(new Color(255, 255, 255, hov[0] ? 245 : 215));
        a.fillOval((w - pd) / 2, (ih - pd) / 2, pd, pd);
        Theme.drawIcon(a, Theme.Icon.PLAY, w / 2.0 - 10, ih / 2.0 - 11, 22, new Color(18, 20, 26));
        a.dispose();
        if (hov[0] && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.2f));
          g2.draw(art);
        }
        g2.setFont(Theme.font(Font.BOLD, 15.5f));
        g2.setColor(hov[0] ? Theme.GOLD : Theme.TEXT);
        g2.drawString(ellipsize(title, g2.getFontMetrics(), w - 4), 2, ih + 25);
        if (showTypeSub) {
          g2.setFont(Theme.font(Font.PLAIN, 13f));
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(I18n.t(video.type()), 2, ih + 45);
        }
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(330, 244));
    TvPop.attach(c, TvPop.WIDE, false, () -> new Rectangle(0, 0, c.getWidth(), Theme.s(186)));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(Theme.plain(title + (showTypeSub ? " (" + video.type() + ")" : "")));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e)) playTrailer(item, video.ytId(), title);
      }
    });
    return c;
  }

  private int personGen;

  /** Full-screen Cast Info page: portrait, biography, personal facts, links, and clickable filmography. */
  private void showPersonPage(MediaCatalog.CastMember member, Runnable onBack) {
    if (quickLook != null) quickLook.hide();
    int gen = ++personGen;
    Runnable back = onBack != null ? onBack : () -> navigateTo(activePage);

    JPanel root = new JPanel(new BorderLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setPaint(new GradientPaint(0, 0, Theme.alpha(avatarColorFor(member.name()), 55), 0, Theme.s(360), Theme.alpha(Theme.BG, 0)));
        g2.fillRect(0, 0, getWidth(), Theme.s(360));
        g2.dispose();
      }
    };
    root.setBorder(Theme.pad(TOP_INSET, SIDE_PAD, 28, SIDE_PAD));

    // Top bar: Back button + external links slot
    JPanel topBar = new JPanel(new BorderLayout());
    topBar.setOpaque(false);
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
    backBtn.addActionListener(e -> back.run());
    JPanel backWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    backWrap.setOpaque(false);
    backWrap.add(backBtn);
    topBar.add(backWrap, BorderLayout.WEST);

    JPanel linksWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    linksWrap.setOpaque(false);
    topBar.add(linksWrap, BorderLayout.EAST);
    root.add(topBar, BorderLayout.NORTH);

    Theme.ScrollColumn body = new Theme.ScrollColumn();
    body.setBorder(Theme.pad(22, 4, 48, 16));

    // Hero block (re-rendered once PersonInfo arrives)
    JPanel heroSlot = asyncBlock();
    JPanel extrasSlot = asyncBlock(); // Known for + Personal details
    JPanel creditsSlot = asyncBlock();
    body.add(heroSlot);
    body.add(extrasSlot);
    body.add(creditsSlot);

    Runnable renderInitial = () -> {
      MediaCatalog.PersonInfo stub = new MediaCatalog.PersonInfo(
          member.name(), "", "", "", "", "", member.photoUrl(), member.imdbId(),
          member.tmdbId(), member.traktSlug(), "", List.of());
      populatePersonHero(heroSlot, linksWrap, stub, true);
    };
    renderInitial.run();

    root.add(Theme.modernScroll(body, false), BorderLayout.CENTER);
    root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
        KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "personBack");
    root.getActionMap().put("personBack", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { back.run(); }
    });

    putPage(root, "Person");
    detailsItemId = null;
    customPage = true;
    jellyfin.invalidate();
    pageCards.show(pageHost, "Person");
    pageHost.revalidate();
    pageHost.repaint();

    // Load full person info asynchronously (TMDB when key configured, else Trakt public API).
    String tmdbKey = tmdbKeyIfEnabled();
    String metaLang = prefs.getProperty("meta.language", I18n.defaultMetadataLanguage());
    Trakt.META_IO.execute(() -> {
      MediaCatalog.PersonInfo info = null;
      if (TmdbClient.usable(tmdbKey)) {
        info = TmdbClient.personInfo(tmdbKey, metaLang, member);
      }
      if (info == null) {
        info = trakt.personInfo(member);
      }
      // Trakt's biography is English, and TMDB's is often English too (or none) in another language: the opening
      // of the person's Wikipedia article in the metadata / interface language instead, when there is one.
      String bioLang = MultiLangTitles.normalizeLang(metaLang).equals("en") && !I18n.isEnglish()
          ? I18n.currentCode() : MultiLangTitles.normalizeLang(metaLang);
      if (info != null && !bioLang.isEmpty() && !bioLang.equals("en")
          && (info.biography() == null || info.biography().isBlank() || WikiSummaries.looksEnglish(info.biography()))) {
        String local = WikiSummaries.summary(info.imdbId() != null && !info.imdbId().isBlank() ? info.imdbId() : member.imdbId(), bioLang);
        // With translation on, a much fuller English biography is translated instead of a one-line article.
        String english = info.biography() == null ? "" : info.biography().trim();
        if (translateOn() && WikiSummaries.looksEnglish(english) && (local == null || english.length() > local.length() * 2)) {
          String translated = Translator.translate(english, bioLang);
          if (translated != null) local = translated;
        }
        if (local != null) {
          info = new MediaCatalog.PersonInfo(info.name(), local, info.birthday(), info.deathday(), info.birthplace(),
              info.knownFor(), info.photoUrl(), info.imdbId(), info.tmdbId(), info.traktSlug(), info.homepage(), info.credits());
        }
      }
      MediaCatalog.PersonInfo resolved = info;
      SwingUtilities.invokeLater(() -> {
        if (gen != personGen) return;
        if (resolved == null) {
          MediaCatalog.PersonInfo fallback = new MediaCatalog.PersonInfo(
              member.name(), "", "", "", "", "", member.photoUrl(), member.imdbId(),
              member.tmdbId(), member.traktSlug(), "", List.of());
          populatePersonHero(heroSlot, linksWrap, fallback, false);
          return;
        }
        populatePersonHero(heroSlot, linksWrap, resolved, false);
        Runnable toPerson = () -> showPersonPage(member, back);
        populatePersonCredits(creditsSlot, resolved, tmdbKey, toPerson);
        loadPersonExtras(extrasSlot, linksWrap, resolved, tmdbKey, metaLang, () -> gen == personGen, toPerson);
      });
    });
  }

  /**
   * Known for (the most-voted titles: TMDB with a key, else Trakt) and Personal details plus social links (Wikidata,
   * labels in the metadata / interface language), loaded in the background under the hero.
   */
  private void loadPersonExtras(JPanel slot, JPanel linksWrap, MediaCatalog.PersonInfo info, String tmdbKey,
                                String metaLang, java.util.function.BooleanSupplier current, Runnable toPerson) {
    String lang = MultiLangTitles.normalizeLang(metaLang).equals("en") && !I18n.isEnglish()
        ? I18n.currentCode() : MultiLangTitles.normalizeLang(metaLang);
    Trakt.META_IO.execute(() -> {
      List<MediaCatalog.PersonCredit> known = TmdbClient.usable(tmdbKey) && info.tmdbId() > 0
          ? TmdbClient.knownFor(tmdbKey, metaLang, info.tmdbId(), 10) : List.of();
      if (known.isEmpty()) {
        String id = info.traktSlug() != null && !info.traktSlug().isBlank() ? info.traktSlug() : info.imdbId();
        known = trakt.knownFor(id, 10);
      }
      PersonFacts.Facts facts = PersonFacts.lookup(info.imdbId(), lang);
      List<MediaCatalog.PersonCredit> knownFor = known;
      SwingUtilities.invokeLater(() -> {
        if (!current.getAsBoolean()) return;
        populatePersonExtras(slot, linksWrap, knownFor, facts, tmdbKey, toPerson);
      });
    });
  }

  private void populatePersonExtras(JPanel slot, JPanel linksWrap, List<MediaCatalog.PersonCredit> knownFor,
                                    PersonFacts.Facts facts, String tmdbKey, Runnable toPerson) {
    slot.removeAll();
    if (!knownFor.isEmpty()) {
      personReturn = toPerson;
      slot.add(Box.createVerticalStrut(36));
      JLabel heading = new JLabel(I18n.t("Known for"));
      heading.setFont(Theme.font(Font.BOLD, 26f));
      heading.setForeground(Theme.TEXT);
      heading.setAlignmentX(Component.LEFT_ALIGNMENT);
      heading.setBorder(Theme.pad(0, 0, 14, 0));
      slot.add(heading);
      JPanel row = flushRow(14);
      for (MediaCatalog.PersonCredit cr : knownFor) row.add(personCreditCard(cr, tmdbKey));
      JPanel holder = new JPanel(new BorderLayout());
      holder.setOpaque(false);
      holder.setAlignmentX(Component.LEFT_ALIGNMENT);
      holder.add(fullWidth(horizontalScroller(row, 336)), BorderLayout.CENTER);
      holder.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(342)));
      slot.add(holder);
    }
    if (facts != null && !facts.isEmpty()) {
      // Social profiles go next to the IMDb button.
      for (Map.Entry<String, String> s : facts.socials().entrySet()) {
        Theme.PillButton b = new Theme.PillButton(s.getKey(), Theme.PillButton.Style.GLASS).compact();
        b.withIcon(Theme.Icon.EXTERNAL);
        String url = s.getValue();
        b.addActionListener(e -> AutoUpdateClient.openUrl(url));
        linksWrap.add(b);
      }
      linksWrap.revalidate();
      linksWrap.repaint();

      List<String[]> rows = new ArrayList<>();
      if (!facts.occupations().isEmpty()) rows.add(new String[]{"Occupation", String.join(", ", facts.occupations())});
      if (!facts.birthName().isEmpty()) rows.add(new String[]{"Birth name", facts.birthName()});
      if (!facts.citizenships().isEmpty()) rows.add(new String[]{"Citizenship", String.join(", ", facts.citizenships())});
      if (!facts.height().isEmpty()) rows.add(new String[]{"Height", facts.height()});
      if (!facts.spouses().isEmpty()) rows.add(new String[]{"Spouse", String.join(", ", facts.spouses())});
      if (facts.awardCount() > 0 || facts.nominationCount() > 0) {
        String count = facts.awardCount() + " " + I18n.t(facts.awardCount() == 1 ? "award" : "awards")
            + (facts.nominationCount() > 0 ? " \u00B7 " + facts.nominationCount() + " "
                + I18n.t(facts.nominationCount() == 1 ? "nomination" : "nominations") : "");
        rows.add(new String[]{"Awards", count});
      }
      if (!rows.isEmpty()) {
        slot.add(Box.createVerticalStrut(36));
        JLabel heading = new JLabel(I18n.t("Personal details"));
        heading.setFont(Theme.font(Font.BOLD, 26f));
        heading.setForeground(Theme.TEXT);
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.setBorder(Theme.pad(0, 0, 14, 0));
        slot.add(heading);
        JPanel grid = new JPanel(new GridBagLayout());
        grid.setOpaque(false);
        grid.setAlignmentX(Component.LEFT_ALIGNMENT);
        GridBagConstraints gc = new GridBagConstraints();
        gc.anchor = GridBagConstraints.FIRST_LINE_START;
        gc.insets = new Insets(0, 0, Theme.s(12), Theme.s(28));
        for (int i = 0; i < rows.size(); i++) {
          gc.gridy = i;
          gc.gridx = 0;
          gc.weightx = 0;
          gc.fill = GridBagConstraints.NONE;
          JLabel k = new JLabel(I18n.t(rows.get(i)[0]));
          k.setFont(Theme.font(Font.BOLD, 14.5f));
          k.setForeground(Theme.TEXT_MUTED);
          grid.add(k, gc);
          gc.gridx = 1;
          gc.weightx = 1;
          gc.fill = GridBagConstraints.HORIZONTAL;
          boolean awardsRow = "Awards".equals(rows.get(i)[0]);
          JTextArea v = new JTextArea(rows.get(i)[1]);
          v.setEditable(false);
          v.setFocusable(false); // no text cursor in read-only facts
          v.setOpaque(false);
          v.setLineWrap(true);
          v.setWrapStyleWord(true);
          v.setFont(Theme.font(Font.PLAIN, 14.5f));
          v.setForeground(Theme.TEXT);
          v.setBorder(null);
          v.putClientProperty(UiTranslator.SKIP, true); // names and labels from Wikidata, already in the language
          if (awardsRow && !facts.awards().isEmpty()) {
            // The count, then the awards (the big ones first): all of them up to 10, else 8 and Show more.
            List<String> aw = facts.awards();
            boolean longList = aw.size() > 10;
            boolean[] open = {!longList};
            Runnable fill = () -> v.setText(facts.awardCount() + " " + I18n.t(facts.awardCount() == 1 ? "award" : "awards")
                    + (facts.nominationCount() > 0 ? " \u00B7 " + facts.nominationCount() + " "
                        + I18n.t(facts.nominationCount() == 1 ? "nomination" : "nominations") : "")
                    + "\n" + String.join("\n", open[0] ? aw : aw.subList(0, 8)));
            fill.run();
            JPanel cell = new JPanel();
            cell.setOpaque(false);
            cell.setLayout(new BoxLayout(cell, BoxLayout.Y_AXIS));
            v.setAlignmentX(Component.LEFT_ALIGNMENT);
            cell.add(v);
            if (longList) {
              JButton more = new JButton(I18n.t("Show More"));
              more.setFont(Theme.font(Font.BOLD, 13.5f));
              more.setForeground(Theme.GOLD);
              more.setContentAreaFilled(false);
              more.setBorderPainted(false);
              more.setFocusPainted(false);
              more.setBorder(Theme.pad(6, 0, 2, 0));
              more.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
              more.setAlignmentX(Component.LEFT_ALIGNMENT);
              more.addActionListener(e -> {
                open[0] = !open[0];
                fill.run();
                more.setText(I18n.t(open[0] ? "Show Less" : "Show More"));
                slot.revalidate();
                slot.repaint();
              });
              cell.add(more);
            }
            grid.add(cell, gc);
            continue;
          }
          grid.add(v, gc);
        }
        grid.setMaximumSize(new Dimension(Theme.s(900), Integer.MAX_VALUE));
        slot.add(grid);
      }
    }
    slot.revalidate();
    slot.repaint();
  }

  private void populatePersonHero(JPanel heroSlot, JPanel linksWrap, MediaCatalog.PersonInfo info, boolean loading) {
    heroSlot.removeAll();
    linksWrap.removeAll();
    if (info.imdbId() != null && info.imdbId().startsWith("nm")) {
      Theme.PillButton imdbBtn = new Theme.PillButton("IMDb", Theme.PillButton.Style.GLASS).compact();
      imdbBtn.withIcon(Theme.Icon.EXTERNAL);
      imdbBtn.addActionListener(e -> AutoUpdateClient.openUrl("https://www.imdb.com/name/" + info.imdbId() + "/"));
      linksWrap.add(imdbBtn);
    }
    if (info.homepage() != null && info.homepage().startsWith("https://")) {
      Theme.PillButton webBtn = new Theme.PillButton("Website", Theme.PillButton.Style.GLASS).compact();
      webBtn.withIcon(Theme.Icon.GLOBE);
      webBtn.addActionListener(e -> AutoUpdateClient.openUrl(info.homepage()));
      linksWrap.add(webBtn);
    }
    linksWrap.revalidate();
    linksWrap.repaint();

    JPanel row = new JPanel(new BorderLayout(28, 0));
    row.setOpaque(false);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);

    // Portrait card (180x244 rounded)
    Color base = avatarColorFor(info.name());
    JComponent portrait = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth(), h = getHeight();
        Shape clip = new RoundRectangle2D.Double(1, 1, w - 2, h - 2, 22, 22);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(clip);
        boolean painted = info.photoUrl() != null && paintCoverBiased(a, info.photoUrl(), 1, 1, w - 2, h - 2, 0.18);
        if (!painted) {
          a.setPaint(new GradientPaint(0, 0, Theme.blend(base, Color.WHITE, 0.22f), w, h, base.darker()));
          a.fillRect(0, 0, w, h);
          a.setColor(Color.WHITE);
          a.setFont(Theme.font(Font.BOLD, 64f));
          String ch = info.name().isEmpty() ? "?" : info.name().substring(0, 1).toUpperCase(Locale.ROOT);
          FontMetrics fm = a.getFontMetrics();
          a.drawString(ch, (w - fm.stringWidth(ch)) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
        }
        a.dispose();
        g2.setColor(Theme.alpha(Color.WHITE, 45));
        g2.setStroke(new BasicStroke(1.3f));
        g2.draw(clip);
        g2.dispose();
      }
    };
    portrait.setPreferredSize(Theme.dim(184, 248));
    JPanel portraitWrap = new JPanel(new BorderLayout());
    portraitWrap.setOpaque(false);
    portraitWrap.add(portrait, BorderLayout.NORTH);
    row.add(portraitWrap, BorderLayout.WEST);

    JPanel right = new JPanel();
    right.setOpaque(false);
    right.setLayout(new BoxLayout(right, BoxLayout.Y_AXIS));

    JLabel nameLbl = new JLabel(Theme.plain(info.name())); nameLbl.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // a name
    nameLbl.setFont(Theme.tracked(Font.BOLD, 38f, -0.01f));
    nameLbl.setForeground(Theme.TEXT);
    nameLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
    right.add(nameLbl);

    // Metadata chips: Known For, Born (+ age), Died, Birthplace
    List<String> facts = new ArrayList<>();
    // TMDB departments ("acting", "directing") are in genres.tsv too: "Oyunculuk" in Turkish.
    if (info.knownFor() != null && !info.knownFor().isBlank()) facts.add(I18n.genre(info.knownFor()));
    if (info.birthday() != null && !info.birthday().isBlank()) {
      String ageStr = formatBirthFact(info.birthday(), info.deathday());
      facts.add(I18n.t("Born") + " " + ageStr);
    }
    if (info.deathday() != null && !info.deathday().isBlank()) {
      facts.add(I18n.t("Died") + " " + formatIsoDate(info.deathday()));
    }
    if (info.birthplace() != null && !info.birthplace().isBlank()) {
      facts.add(info.birthplace());
    }
    if (!facts.isEmpty()) {
      right.add(Box.createVerticalStrut(10));
      JLabel factLbl = new JLabel(Theme.plain(String.join("  •  ", facts)));
      factLbl.setFont(Theme.font(Font.BOLD, 14.5f));
      factLbl.setForeground(Theme.TEXT_MUTED);
      factLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
      right.add(factLbl);
    }

    right.add(Box.createVerticalStrut(18));
    String bio = info.biography() == null ? "" : info.biography().trim();
    if (loading && bio.isEmpty()) {
      right.add(mutedLine("Loading biography and filmography…"));
    } else if (bio.isEmpty()) {
      right.add(mutedLine("No biography available."));
    } else {
      boolean longBio = bio.length() > 420;
      boolean[] expanded = {!longBio};
      JTextArea bioArea = new JTextArea(longBio ? bio.substring(0, 420).trim() + "…" : bio);
      bioArea.setEditable(false);
      bioArea.setFocusable(false);
      bioArea.setOpaque(false);
      bioArea.setLineWrap(true);
      bioArea.setWrapStyleWord(true);
      bioArea.setForeground(Theme.TEXT);
      bioArea.setFont(Theme.font(Font.PLAIN, 15.5f));
      bioArea.setAlignmentX(Component.LEFT_ALIGNMENT);
      bioArea.setMaximumSize(new Dimension(Theme.s(860), Integer.MAX_VALUE));
      right.add(bioArea);
      if (longBio) {
        right.add(Box.createVerticalStrut(8));
        JButton toggle = new JButton("Show More");
        toggle.setFont(Theme.font(Font.BOLD, 13.5f));
        toggle.setForeground(Theme.GOLD);
        toggle.setContentAreaFilled(false);
        toggle.setBorderPainted(false);
        toggle.setFocusPainted(false);
        toggle.setBorder(Theme.pad(2, 0, 2, 0));
        toggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggle.setAlignmentX(Component.LEFT_ALIGNMENT);
        toggle.addActionListener(e -> {
          expanded[0] = !expanded[0];
          bioArea.setText(expanded[0] ? bio : bio.substring(0, 420).trim() + "…");
          toggle.setText(expanded[0] ? "Show Less" : "Show More");
          heroSlot.revalidate();
          heroSlot.repaint();
        });
        right.add(toggle);
      }
    }

    row.add(right, BorderLayout.CENTER);
    heroSlot.add(row);
    heroSlot.revalidate();
    heroSlot.repaint();
  }

  /** Where the details page's Back goes for {@link #detailsBackId} (a person's filmography), else the page before. */
  private Runnable detailsBackOverride;
  private String detailsBackId;
  /** The person page the filmography cards being built belong to. */
  private Runnable personReturn;

  private void populatePersonCredits(JPanel creditsSlot, MediaCatalog.PersonInfo info,
                                     String tmdbKey, Runnable returnToPerson) {
    personReturn = returnToPerson;
    creditsSlot.removeAll();
    // Appearances as themselves and archive footage (documentaries, talk shows) after the real roles.
    List<MediaCatalog.PersonCredit> all = info.credits() == null ? null : new ArrayList<>(info.credits());
    if (all != null) {
      java.util.regex.Pattern self = java.util.regex.Pattern.compile(
          "(?i)\\b(self|himself|herself|themselves|archive footage|host|narrator)\\b");
      all.sort(java.util.Comparator.comparing(c -> c.role() != null && self.matcher(c.role()).find()));
    }
    if (all == null || all.isEmpty()) {
      creditsSlot.revalidate();
      creditsSlot.repaint();
      return;
    }

    int movieCount = 0, seriesCount = 0;
    for (MediaCatalog.PersonCredit c : all) {
      if (c.series()) seriesCount++; else movieCount++;
    }

    creditsSlot.add(Box.createVerticalStrut(40));
    JPanel headRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    headRow.setOpaque(false);
    headRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel heading = new JLabel("Filmography");
    heading.setFont(Theme.font(Font.BOLD, 26f));
    heading.setForeground(Theme.TEXT);
    headRow.add(heading);
    headRow.add(Box.createHorizontalStrut(8));

    String[] activeFilter = {"All"};
    JPanel rowHolder = new JPanel(new BorderLayout());
    rowHolder.setOpaque(false);
    rowHolder.setAlignmentX(Component.LEFT_ALIGNMENT);

    List<Theme.ChipButton> filterChips = new ArrayList<>();
    Runnable rebuildRow = () -> {
      JPanel row = flushRow(14);
      for (MediaCatalog.PersonCredit cr : all) {
        if ("Movies".equals(activeFilter[0]) && cr.series()) continue;
        if ("Series".equals(activeFilter[0]) && !cr.series()) continue;
        row.add(personCreditCard(cr, tmdbKey));
      }
      rowHolder.removeAll();
      rowHolder.add(fullWidth(horizontalScroller(row, 336)), BorderLayout.CENTER);
      rowHolder.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(342)));
      rowHolder.revalidate();
      rowHolder.repaint();
    };

    String[][] chips = {
        {"All", "All (" + all.size() + ")"},
        {"Movies", "Movies (" + movieCount + ")"},
        {"Series", "Series (" + seriesCount + ")"}
    };
    for (String[] ch : chips) {
      if ("Movies".equals(ch[0]) && movieCount == 0) continue;
      if ("Series".equals(ch[0]) && seriesCount == 0) continue;
      Theme.ChipButton btn = new Theme.ChipButton(ch[1], "All".equals(ch[0]));
      btn.addActionListener(e -> {
        activeFilter[0] = ch[0];
        for (Theme.ChipButton b : filterChips) b.setActive(b == btn);
        rebuildRow.run();
      });
      filterChips.add(btn);
      headRow.add(btn);
    }

    headRow.setBorder(Theme.pad(0, 0, 14, 0));
    headRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(54)));
    creditsSlot.add(headRow);
    creditsSlot.add(rowHolder);
    rebuildRow.run();
    creditsSlot.revalidate();
    creditsSlot.repaint();
  }

  private JComponent personCreditCard(MediaCatalog.PersonCredit cr, String tmdbKey) {
    String posterUrl = cr.posterUrl();
    String id = cr.imdbId() != null ? cr.imdbId() : ("tmdb:" + cr.tmdbId());
    if (cr.imdbId() != null && posterUrl != null) {
      MediaCatalog.POSTERS.putIfAbsent(cr.imdbId(), posterUrl);
      MediaCatalog.BACKGROUNDS.putIfAbsent(cr.imdbId(), "https://images.metahub.space/background/medium/" + cr.imdbId() + "/img");
      MediaCatalog.LOGOS.putIfAbsent(cr.imdbId(), "https://images.metahub.space/logo/medium/" + cr.imdbId() + "/img");
    }
    int h = id.hashCode();
    Color top = Color.getHSBColor(((h >>> 8) & 0xFF) / 255f, 0.55f, 0.42f);
    Color bottom = Color.getHSBColor(((h >>> 16) & 0xFF) / 255f, 0.45f, 0.14f);
    boolean[] hov = {false};

    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int pad = 4;
        double ax = pad, ay = pad, aw = w - pad * 2.0, ah = aw * 1.5;
        Shape art = new RoundRectangle2D.Double(ax, ay, aw, ah, 18, 18);
        Graphics2D a2 = (Graphics2D) g2.create();
        a2.clip(art);
        boolean realArt = posterUrl != null && paintCover(a2, posterUrl, ax, ay, aw, ah);
        if (!realArt) {
          a2.setPaint(new GradientPaint((float) ax, (float) ay, top, (float) ax, (float) (ay + ah), bottom));
          a2.fill(art);
          paintArtTitle(a2, LocalTitles.of(cr.imdbId(), cr.title()), ax, ay, aw, ay + ah * 0.86, (float) Math.max(13, aw * 0.115));
        }
        a2.setPaint(new GradientPaint(0, (float) (ay + ah * 0.6), new Color(0, 0, 0, 0), 0, (float) (ay + ah), new Color(0, 0, 0, 175)));
        a2.fill(art);
        // Type badge (Movie / Series)
        String badge = cr.series() ? "SERIES" : "MOVIE";
        a2.setFont(Theme.font(Font.BOLD, 10f));
        FontMetrics bfm = a2.getFontMetrics();
        int bw = bfm.stringWidth(badge) + 12;
        a2.setColor(new Color(0, 0, 0, 165));
        a2.fillRoundRect((int) (ax + 8), (int) (ay + 8), bw, 20, 10, 10);
        a2.setColor(Color.WHITE);
        a2.drawString(badge, (int) (ax + 14), (int) (ay + 22));
        a2.dispose();

        if (hov[0] && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Double(ax + 1, ay + 1, aw - 2, ah - 2, 19, 19));
        }

        double ty = ay + ah + 20;
        g2.setFont(Theme.font(Font.BOLD, 14f));
        g2.setColor(hov[0] ? Theme.GOLD : Theme.TEXT);
        g2.drawString(ellipsize(LocalTitles.of(cr.imdbId(), cr.title()), g2.getFontMetrics(), w - 10), pad, (float) ty);

        g2.setFont(Theme.font(Font.PLAIN, 12f));
        g2.setColor(Theme.TEXT_MUTED);
        String sub = cr.year() > 0 ? String.valueOf(cr.year()) : "";
        if (cr.role() != null && !cr.role().isBlank()) {
          sub = sub.isEmpty() ? cr.role() : (sub + " · " + cr.role());
        }
        if (!sub.isEmpty()) {
          g2.drawString(ellipsize(sub, g2.getFontMetrics(), w - 10), pad, (float) (ty + 18));
        }
        g2.dispose();
      }
    };
    card.setPreferredSize(Theme.dim(168, 322));
    TvPop.attach(card, TvPop.POSTER, false, () -> new Rectangle(0, 0, card.getWidth(), (int) ((card.getWidth() - 10) * 1.5) + 8));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText(Theme.plain(LocalTitles.of(cr.imdbId(), cr.title()) + (cr.year() > 0 ? " (" + cr.year() + ")" : "")
        + (cr.role() != null && !cr.role().isBlank() ? " — " + cr.role() : "")));
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; card.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        openPersonCredit(cr, tmdbKey, top, bottom);
      }
    });
    return card;
  }

  private void openPersonCredit(MediaCatalog.PersonCredit cr, String tmdbKey, Color top, Color bottom) {
    Runnable back = personReturn;
    if (cr.imdbId() != null && cr.imdbId().matches("tt\\d+")) {
      MediaCatalog.MediaCard existing = MediaCatalog.byId(cr.imdbId());
      MediaCatalog.MediaCard target = existing != null ? existing
          : new MediaCatalog.MediaCard(cr.imdbId(), cr.title(), cr.series() ? "Series" : "Movie", cr.year(),
              "", "", "", "", "", null, null, null, 0, top, bottom, null);
      detailsBackOverride = back;
      detailsBackId = target.id();
      showDetailsPage(target, 1, null);
      return;
    }
    if (!(cr.tmdbId() > 0 && TmdbClient.usable(tmdbKey))) {
      toast("Add a TMDB key (Settings \u2192 Metadata) to open titles without an IMDb id", null, null);
      return;
    }
    {
      Trakt.META_IO.execute(() -> {
        String imdb = TmdbClient.resolveImdbId(tmdbKey, cr.tmdbId(), cr.series());
        if (imdb == null) {
          SwingUtilities.invokeLater(() -> toast("Couldn't find \u201C" + cr.title() + "\u201D", null, null));
          return;
        }
        if (cr.posterUrl() != null) MediaCatalog.POSTERS.putIfAbsent(imdb, cr.posterUrl());
        MediaCatalog.BACKGROUNDS.putIfAbsent(imdb, "https://images.metahub.space/background/medium/" + imdb + "/img");
        MediaCatalog.LOGOS.putIfAbsent(imdb, "https://images.metahub.space/logo/medium/" + imdb + "/img");
        SwingUtilities.invokeLater(() -> {
          MediaCatalog.MediaCard existing = MediaCatalog.byId(imdb);
          MediaCatalog.MediaCard target = existing != null ? existing
              : new MediaCatalog.MediaCard(imdb, cr.title(), cr.series() ? "Series" : "Movie", cr.year(),
                  "", "", "", "", "", null, null, null, 0, top, bottom, null);
          detailsBackOverride = back;
          detailsBackId = target.id();
          showDetailsPage(target, 1, null);
        });
      });
    }
  }

  private static String formatIsoDate(String iso) {
    if (iso == null || iso.length() < 10) return iso == null ? "" : iso;
    try {
      return I18n.date(java.time.LocalDate.parse(iso.substring(0, 10)));
    } catch (Exception ex) {
      return iso;
    }
  }

  private static String formatBirthFact(String birthday, String deathday) {
    String formatted = formatIsoDate(birthday);
    try {
      java.time.LocalDate born = java.time.LocalDate.parse(birthday.substring(0, 10));
      java.time.LocalDate end = (deathday != null && deathday.length() >= 10)
          ? java.time.LocalDate.parse(deathday.substring(0, 10))
          : java.time.LocalDate.now();
      int age = java.time.Period.between(born, end).getYears();
      if (age >= 0 && age <= 130) return formatted + " (" + age + ")";
    } catch (Exception ignored) {
    }
    return formatted;
  }

  /** One "label  value" row of the details table with a hairline under it; skipped when there is no value. */
  private static void addDetailRow(JPanel table, String label, String value, JLabel valueLabel) {
    if (valueLabel == null && (value == null || value.isBlank())) return;
    JPanel row = new JPanel(new BorderLayout());
    row.setOpaque(false);
    row.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.alpha(Theme.TEXT, 30)),
        Theme.pad(12, 0, 12, 0)));
    JLabel l = new JLabel(Theme.plain(label));
    l.setFont(Theme.font(Font.BOLD, 15.5f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setPreferredSize(Theme.dim(230, 22));
    JLabel v = valueLabel != null ? valueLabel : new JLabel(Theme.plain(value));
    v.setFont(Theme.font(Font.PLAIN, 15.5f));
    v.setForeground(Theme.TEXT);
    row.add(l, BorderLayout.WEST);
    row.add(v, BorderLayout.CENTER);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setMaximumSize(Theme.dim(860, 48));
    table.add(row);
  }

  void showDetailsPage(MediaCatalog.MediaCard requested, int requestedSeason, MediaCatalog.EpisodeItem selectedEpisode) {
    if (quickLook != null) quickLook.hide();
    streamsGen++;
    playGen++;
    // A stream is likely picked next: get the torrent session's DHT going now rather than on the first play.
    // Only for people who stream torrents (no BitTorrent traffic for those who never do).
    if ("true".equals(prefs.getProperty("torrent.used"))) {
      TorrentStreamer.warmUp(Boolean.parseBoolean(prefs.getProperty("torrent.seed", "false")));
    }
    Cinemeta.Meta metaInfo = MediaCatalog.META.get(requested.id());
    final MediaCatalog.MediaCard item = metaInfo != null ? metaInfo.card() : requested;
    boolean metaPending = metaInfo == null && !MediaCatalog.isSample(requested) && !metaFailed.contains(requested.id());
    if (metaPending) loadMetaThenRefresh(requested, requestedSeason, selectedEpisode);
    final List<Integer> seasons = MediaCatalog.seasonsFor(item);
    final int season = seasons.isEmpty() || seasons.contains(requestedSeason) ? requestedSeason
        : (seasons.contains(1) ? 1 : seasons.get(0));
    final String[] providerFilter = {"All"};
    final String[] resFilter = {"All"};
    // The language last picked in any sources list, used again when this title has it.
    final String[] langFilter = {prefs.getProperty("streams.language", "All")};
    if (pendingAutoPlay != null && selectedEpisode != null
        && pendingAutoPlay.equals(requested.id() + ":" + selectedEpisode.season() + ":" + selectedEpisode.episode())) {
      if (pendingAutoPlayProvider != null) providerFilter[0] = pendingAutoPlayProvider;
      if (pendingAutoPlayResolution != null) resFilter[0] = pendingAutoPlayResolution;
    }
    boolean preset = !"All".equals(providerFilter[0]) || !"All".equals(resFilter[0]);
    long[] presetUntil = {preset ? System.currentTimeMillis() + PRESET_WAIT_MS : 0};
    pendingAutoPlayProvider = null;
    pendingAutoPlayResolution = null;

    JPanel backdrop = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        Color bg = Theme.BG;
        PosterLayers.paintBackdrop(g2, w, h, List.of(item, System.identityHashCode(artImage(item, w, h, true)), bg), d -> {
          d.setColor(bg);
          d.fillRect(0, 0, w, h);
          paintArt(d, item, 0, 0, w, h, true);
          d.setPaint(new GradientPaint(0, 0, Theme.alpha(bg, 245), (float) (w * 0.62), 0, Theme.alpha(bg, 60)));
          d.fillRect(0, 0, w, h);
          d.setPaint(new GradientPaint(0, (float) (h * 0.45), Theme.alpha(bg, 0), 0, h, Theme.alpha(bg, 250)));
          d.fillRect(0, 0, w, h);
          d.setPaint(new GradientPaint(0, 0, Theme.alpha(bg, 170), 0, 140, Theme.alpha(bg, 0)));
          d.fillRect(0, 0, w, 140);
        });
        g2.dispose();
      }
    };
    backdrop.setBorder(Theme.pad(TOP_INSET, SIDE_PAD, 28, SIDE_PAD));

    // Top row: back + metadata provider picker
    JPanel topBar = new JPanel(new BorderLayout());
    topBar.setOpaque(false);
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
    if (detailsBackId == null || !detailsBackId.equals(item.id())) {
      detailsBackOverride = null; // another title: Back goes to the page before again
      detailsBackId = null;
    }
    Runnable backTo = detailsBackOverride;
    backBtn.addActionListener(e -> {
      if (backTo != null) {
        detailsBackOverride = null;
        detailsBackId = null;
        backTo.run();
      } else if ("Franchises".equals(activePage) && openFranchiseRow != null) {
        // A title opened from a franchise row's "See All": back to that grid.
        if (!showKeptPage("FranchiseRow", "FranchiseRow|" + openFranchise.key())) openFranchiseRow.run();
      } else if ("Franchises".equals(activePage) && openFranchise != null) {
        backToFranchise(openFranchise); // a title opened from a franchise: back to that franchise
      } else {
        navigateTo(activePage);
      }
    });
    JPanel backWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    backWrap.setOpaque(false);
    backWrap.add(backBtn);
    topBar.add(backWrap, BorderLayout.WEST);

    backdrop.add(topBar, BorderLayout.NORTH);

    boolean isSeries = "Series".equalsIgnoreCase(item.type());
    boolean showStreams = !isSeries || selectedEpisode != null;
    String playKey = selectedEpisode != null
        ? item.id() + ":" + selectedEpisode.season() + ":" + selectedEpisode.episode() : item.id();
    if (pendingAutoPlay != null && !pendingAutoPlay.equals(playKey)) pendingAutoPlay = null;
    // The current stream rows (filled as add-ons answer) and "play the best one": the first playable row.
    List<JComponent> shownRows = new ArrayList<>();
    if (!playKey.equals(fallbackFor)) {
      fallbackFor = playKey;
      failedStreamKeys.clear();
    }
    fallbackRows = shownRows; // the same list object, kept up to date as rows are rendered
    flushStreamRows = () -> {};
    // Prefer the add-ons' streams (ranked by the add-on); an "official upload" found on YouTube is only a loose title
    // match, so it is picked only once it has been the sole option for a few seconds.
    long[] pressedAt = {0};
    Runnable[] playFirstRef = new Runnable[1];
    // Sources as they are listed, whatever the filters show, for resuming with the one used last time.
    List<LastSource.Candidate> listed = new ArrayList<>();
    List<Runnable> listedPlay = new ArrayList<>();
    Runnable[] listAll = {() -> {}};
    Set<String> pluginsLooking = java.util.Collections.synchronizedSet(new java.util.HashSet<>()); // plugins still looking
    PlayerOverlay playerBefore = activePlayer;
    javax.swing.Timer again = new javax.swing.Timer(5200, ev -> {
      if (playKey.equals(pendingAutoPlay) && item.id().equals(detailsItemId)) playFirstRef[0].run();
    });
    again.setRepeats(false);
    playFirstRef[0] = () -> {
      flushStreamRows.run();
      LastSource.Choice last = selectedEpisode != null
          ? lastSourceFor(item.id(), selectedEpisode.season(), selectedEpisode.episode()) : lastSourceFor(item.id(), 0, 0);
      if (last != null) {
        if (!playKey.equals(pendingAutoPlay)) return; // already started, or picked by hand
        // Left the page, or started something else, while waiting: nothing should start by itself now.
        if ((!backdrop.isShowing() && activePlayer == null) || (activePlayer != null && activePlayer != playerBefore)) {
          pendingAutoPlay = null;
          return;
        }
        if (pressedAt[0] == 0) pressedAt[0] = System.currentTimeMillis();
        long waited = System.currentTimeMillis() - pressedAt[0];
        listAll[0].run();
        boolean sameEpisode = selectedEpisode == null
            || (last.season() == selectedEpisode.season() && last.episode() == selectedEpisode.episode());
        int choice = LastSource.decide(last, sameEpisode, listed, waited, pluginsLooking.contains(last.source().provider()));
        if (choice >= 0) {
          pendingAutoPlay = null;
          listedPlay.get(choice).run();
          // After the run: a click clears the picks, a resume answers with them.
          resumePicks = last.source().picks();
        } else if (choice == LastSource.LIST) {
          pendingAutoPlay = null;
          if (activePlayer != null) { // Up next: the finished episode still covers the list
            activePlayer.leave();
            SwingUtilities.invokeLater(() -> showDetailsPage(item, season, selectedEpisode));
          }
        } else {
          pendingAutoPlay = playKey;
          again.setInitialDelay((int) (waited < LastSource.SETTLE_MS ? LastSource.SETTLE_MS - waited + 50 : 1000));
          again.restart();
        }
        return;
      }
      Runnable youtubeOnly = null;
      for (JComponent r : shownRows) {
        if (!(r.getClientProperty("cosmistream.play") instanceof Runnable run)) continue;
        if (Boolean.TRUE.equals(r.getClientProperty("cosmistream.youtube"))) {
          if (youtubeOnly == null) youtubeOnly = run;
          continue;
        }
        pendingAutoPlay = null;
        run.run();
        return;
      }
      if (pressedAt[0] == 0) pressedAt[0] = System.currentTimeMillis();
      long waited = System.currentTimeMillis() - pressedAt[0];
      if (youtubeOnly != null && waited >= 5000) {
        pendingAutoPlay = null;
        youtubeOnly.run();
        return;
      }
      if (waited > 60_000) { // no add-on answered with a stream: leave the choice to the list
        pendingAutoPlay = null;
        return;
      }
      pendingAutoPlay = playKey; // wait for the add-ons (their answers re-run this); re-check for the YouTube fallback
      javax.swing.Timer retry = new javax.swing.Timer(5200, ev -> {
        if (playKey.equals(pendingAutoPlay) && item.id().equals(detailsItemId)) playFirstRef[0].run();
      });
      retry.setRepeats(false);
      retry.start();
    };
    Runnable playFirst = () -> playFirstRef[0].run();
    Runnable playButton = () -> {
      pendingAutoPlay = playKey;
      pressedAt[0] = 0;
      playFirstRef[0].run();
    };

    // ---------- CONTENT (one scrolling column) ----------
    JComponent content = detailsContent(item, seasons, season, selectedEpisode, metaPending, isSeries,
        showStreams ? playButton : null);

    // ---------- STREAMS PANEL (movies, or the picked episode) ----------
    Theme.RoundedPanel rightPanel = new Theme.RoundedPanel(26, null) {
      @Override protected void paintComponent(Graphics g) {
        paintFrosted((Graphics2D) g, this, backdrop, item, new RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 26, 26));
        super.paintComponent(g);
      }
      @Override public Dimension getPreferredSize() {
        Container p = getParent();
        int pw = p != null && p.getWidth() > 0 ? p.getWidth() : 1200;
        return new Dimension(Math.max(400, Math.min(500, (int) (pw * 0.34))), Theme.s(400));
      }
    };
    rightPanel.setLayout(new BorderLayout(0, 12));
    rightPanel.setBorder(Theme.pad(22, 18, 14, 14));

    if (showStreams) {
      JPanel streamHeader = new JPanel();
      streamHeader.setOpaque(false);
      streamHeader.setLayout(new BoxLayout(streamHeader, BoxLayout.Y_AXIS));

      if (isSeries && selectedEpisode != null) {
        JPanel headRow = new JPanel(new BorderLayout(10, 0));
        headRow.setOpaque(false);
        headRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        Theme.CircleIconButton backToEps = new Theme.CircleIconButton(Theme.Icon.CLOSE, "Close streams", 36);
        backToEps.addActionListener(e -> showDetailsPage(item, season, null));
        headRow.add(backToEps, BorderLayout.WEST);
        JLabel epLbl = new JLabel(Theme.plain(shortCode(selectedEpisode.code()) + "  ·  "
            + I18n.episodeTitle(selectedEpisode.episode(), selectedEpisode.title())));
        epLbl.setFont(Theme.font(Font.BOLD, 15.5f));
        epLbl.setForeground(Theme.TEXT);
        headRow.add(epLbl, BorderLayout.CENTER);
        headRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(40)));
        streamHeader.add(headRow);
        streamHeader.add(Box.createVerticalStrut(12));
      }

      JPanel streamList = new Theme.ScrollColumn();
      streamList.setBorder(Theme.pad(4, 0, 8, 0));

      // Add-on filter: full-width rounded "All v" dropdown (rebuilt as add-ons answer).
      JPanel filterHolder = new JPanel(new BorderLayout());
      filterHolder.setOpaque(false);
      filterHolder.setAlignmentX(Component.LEFT_ALIGNMENT);
      filterHolder.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(50)));

      List<MediaCatalog.StreamSource> allStreams = new ArrayList<>(MediaCatalog.streamsFor(
          item, selectedEpisode != null ? selectedEpisode.code() : null
      ));
      // Opened from Documentaries / Cartoons: the site's own player is the first source.
      restoreSiteRow(item, selectedEpisode, playKey);
      String sitePage = freeSiteFor.get(selectedEpisode != null
          ? item.id() + ":" + selectedEpisode.season() + ":" + selectedEpisode.episode() : item.id());
      Object[] siteEntry = sitePage == null ? null : freeSiteItems.get(sitePage);
      if (siteEntry != null) {
        FreeSites.Item fsi = (FreeSites.Item) siteEntry[1];
        boolean theaterHit = siteEntry[0] instanceof TheaterUi;
        String siteName = theaterHit ? TheaterUi.toHit(fsi).site()
            : sitePage.startsWith(FreeSites.DOCS_BASE) ? "IHavenoTV" : "SuperCartoons";
        allStreams.add(0, new MediaCatalog.StreamSource(siteName, I18n.t(theaterHit ? "Original" : "Site"), I18n.t("Play on") + " " + siteName,
            fsi.title() + "  \u00B7  " + I18n.t(theaterHit ? "The original upload" : "The site's own player") + " \u00B7 " + FreeSites.host(sitePage)
                + (fsi.duration() != null ? "  \u00B7  " + fsi.duration() : ""), "", 0, sitePage));
      }
      addRememberedWebRow(item, selectedEpisode, allStreams);
      // The add-on's own stream (raw name / title text; torrent info) behind each row, by identity.
      Map<MediaCatalog.StreamSource, StremioAddons.Stream> streamOf = new java.util.IdentityHashMap<>();
      Map<MediaCatalog.StreamSource, KodiRuntime.DiscoveredStream> kodiStreamOf = new java.util.IdentityHashMap<>();
      Map<MediaCatalog.StreamSource, CloudStreamStreamer.DiscoveredStream> csStreamOf = new java.util.IdentityHashMap<>();
      List<KodiZipAddons.KodiZipAddon> enabledKodiAll = new ArrayList<>();
      List<KodiZipAddons.KodiZipAddon> enabledKodiPlugins = new ArrayList<>();
      for (KodiZipAddons.KodiZipAddon kz : KodiZipAddons.loadInstalled(CONFIG_DIR)) {
        if (!kz.enabled()) continue;
        rememberProviderLanguage(kz.name(), kodiAddonLanguage(kz), kz.name() + " " + kz.id() + " " + kz.description());
        enabledKodiAll.add(kz);
        if (kz.isVideoPlugin()) enabledKodiPlugins.add(kz);
      }
      listAll[0] = () -> {
        listed.clear();
        listedPlay.clear();
        for (MediaCatalog.StreamSource src : allStreams) {
          StremioAddons.Stream raw = streamOf.get(src);
          if (streamRow(item, selectedEpisode, src, raw, kodiStreamOf.get(src), csStreamOf.get(src), new ArrayList<>())
              .getClientProperty("cosmistream.play") instanceof Runnable run) {
            listed.add(candidateOf(src, raw, kodiStreamOf.get(src), csStreamOf.get(src)));
            listedPlay.add(run);
          }
        }
      };
      List<CloudStreamRepos.Plugin> installedCloudStream = new ArrayList<>();
      for (CloudStreamRepos.Plugin cp : CloudStreamRepos.loadInstalled(CONFIG_DIR)) {
        // Skip plugins whose .cs3 isn't on disk (e.g. restored from a backup, not re-downloaded yet).
        if (cp.isInstalled() && CloudStreamStreamer.supportsMediaType(cp, isSeries)) installedCloudStream.add(cp);
        rememberProviderLanguage(cp.name(), cp.language(), cp.name() + " " + cp.description());
      }
      Map<String, String> kodiSearching = java.util.Collections.synchronizedMap(new LinkedHashMap<>());
      Set<String> kodiFoundAny = java.util.Collections.synchronizedSet(new LinkedHashSet<>());
      Set<String> csFoundAny = java.util.Collections.synchronizedSet(new LinkedHashSet<>());
      String[] streamsNote = {null};

      // Resolution tabs (All · 4K · 1080p · …) under the add-on dropdown; counts follow the add-on filter.
      JPanel resTabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
      resTabs.setOpaque(false);
      resTabs.setAlignmentX(Component.LEFT_ALIGNMENT);
      resTabs.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(40)));
      Runnable[] renderStreamsRef = new Runnable[1];
      // Language dropdown (All · Turkish · English · Multi audio · Unspecified…), shown when streams differ.
      JPanel langHolder = new JPanel(new BorderLayout());
      langHolder.setOpaque(false);
      langHolder.setAlignmentX(Component.LEFT_ALIGNMENT);
      langHolder.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(46)));
      Runnable rebuildLangs = () -> {
        Map<String, Integer> counts = new java.util.TreeMap<>();
        int unspecified = 0;
        for (MediaCatalog.StreamSource src : allStreams) {
          if (!"All".equals(providerFilter[0]) && !src.provider().equalsIgnoreCase(providerFilter[0])) continue;
          if (!"All".equals(resFilter[0]) && !resolutionOf(src).equals(resFilter[0])) continue;
          java.util.Set<String> ls = languagesOf(src);
          if (ls.isEmpty()) unspecified++;
          for (String l : ls) counts.merge(l, 1, Integer::sum);
        }
        if (unspecified > 0) counts.put("Unspecified", unspecified);
        langHolder.removeAll();
        boolean show = counts.size() > 1 || (counts.size() == 1 && unspecified == 0 && !"All".equals(langFilter[0]));
        String active = "All".equals(langFilter[0]) || counts.containsKey(langFilter[0]) ? langFilter[0] : "All";
        if (show) {
          List<String> labels = new ArrayList<>();
          Map<String, String> labelToLang = new LinkedHashMap<>();
          String allLabel = I18n.t("Language") + ": " + I18n.t("All");
          labels.add(allLabel);
          labelToLang.put(allLabel, "All");
          String selected = allLabel;
          List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
          // Alphabetical by the shown name (Turkish UI sorts "Türkçe" among the T's); each language's "· dubbed" /
          // "· subtitles" right after it; Multi audio and Unspecified last.
          java.text.Collator collator = java.text.Collator.getInstance(Locale.forLanguageTag(I18n.currentCode()));
          collator.setStrength(java.text.Collator.PRIMARY);
          sorted.sort((a, b) -> {
            int ra = tail(a.getKey()), rb = tail(b.getKey());
            if (ra != rb) return Integer.compare(ra, rb);
            String ba = a.getKey().replaceFirst(" \\((dubbed|subtitles)\\)$", ""), bb = b.getKey().replaceFirst(" \\((dubbed|subtitles)\\)$", "");
            if (!ba.equals(bb)) return collator.compare(I18n.t(ba), I18n.t(bb));
            return Integer.compare(variantRank(a.getKey()), variantRank(b.getKey()));
          });
          for (Map.Entry<String, Integer> e : sorted) {
            String lbl = I18n.t("Language") + ": " + languageLabel(e.getKey()) + " (" + e.getValue() + ")";
            labels.add(lbl);
            labelToLang.put(lbl, e.getKey());
            if (e.getKey().equals(active)) selected = lbl;
          }
          JComponent dd = dropdownPill(labels.toArray(new String[0]), selected, 300,
              Theme.alpha(Theme.TEXT, Theme.isLight() ? 12 : 16), v -> {
                langFilter[0] = labelToLang.getOrDefault(v, "All");
                prefs.setProperty("streams.language", langFilter[0]);
                savePrefs();
                renderStreamsRef[0].run();
              });
          dd.setPreferredSize(Theme.dim(300, 40));
          dd.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(40)));
          dd.setToolTipText(I18n.t("Filter streams by audio / subtitle language"));
          langHolder.add(dd, BorderLayout.CENTER);
          langHolder.setBorder(Theme.pad(6, 0, 2, 0));
        }
        langHolder.setVisible(show);
        langHolder.revalidate();
        langHolder.repaint();
      };
      Runnable rebuildResTabs = () -> {
        Map<String, Integer> counts = new LinkedHashMap<>();
        int total = 0;
        for (MediaCatalog.StreamSource src : allStreams) {
          if (!"All".equals(providerFilter[0]) && !src.provider().equalsIgnoreCase(providerFilter[0])) continue;
          counts.merge(resolutionOf(src), 1, Integer::sum);
          total++;
        }
        // Up next waits for the add-on and resolution that were playing: not dropped before they had time to answer.
        boolean waiting = playKey.equals(pendingAutoPlay) && System.currentTimeMillis() < presetUntil[0];
        if (!"All".equals(resFilter[0]) && !counts.containsKey(resFilter[0]) && !waiting) resFilter[0] = "All";
        resTabs.removeAll();
        List<String> tabs = new ArrayList<>();
        tabs.add("All");
        for (String r : RESOLUTIONS) if (counts.containsKey(r)) tabs.add(r);
        for (String r : tabs) {
          int n = "All".equals(r) ? total : counts.get(r);
          Theme.ChipButton chip = new Theme.ChipButton(I18n.t(r) + " (" + n + ")", r.equals(resFilter[0]));
          chip.setFont(Theme.font(Font.BOLD, 12.5f));
          chip.setBorder(Theme.pad(6, 12, 6, 12));
          chip.addActionListener(e -> {
            if (r.equals(resFilter[0])) return;
            resFilter[0] = r;
            renderStreamsRef[0].run();
          });
          resTabs.add(chip);
        }
        resTabs.setVisible(tabs.size() > 2); // only worth showing when there's more than one resolution
        resTabs.revalidate();
        resTabs.repaint();
      };
      renderStreamsRef[0] = () -> {
        rebuildResTabs.run();
        rebuildLangs.run();
        streamList.removeAll();
        if (streamsNote[0] != null) {
          JTextArea note = new JTextArea(streamsNote[0]);
          note.setEditable(false);
          note.setFocusable(false);
          note.setOpaque(false);
          note.setLineWrap(true);
          note.setWrapStyleWord(true);
          note.setFont(Theme.font(Font.PLAIN, 12.5f));
          note.setForeground(Theme.TEXT_MUTED);
          note.setAlignmentX(Component.LEFT_ALIGNMENT);
          note.setBorder(Theme.pad(0, 10, 10, 6));
          streamList.add(note);
        }
        // Group playable streams by add-on (Torrentio, seyirTURK, YouTube, etc.), in the order they answered.
        Map<String, List<MediaCatalog.StreamSource>> groups = new LinkedHashMap<>();
        for (MediaCatalog.StreamSource src : allStreams) {
          if (!"All".equals(providerFilter[0]) && !src.provider().equalsIgnoreCase(providerFilter[0])) continue;
          if (!"All".equals(resFilter[0]) && !resolutionOf(src).equals(resFilter[0])) continue;
          if (!"All".equals(langFilter[0]) && langHolder.isVisible()) {
            java.util.Set<String> ls = languagesOf(src);
            boolean keep = "Unspecified".equals(langFilter[0]) ? ls.isEmpty() : ls.contains(langFilter[0]);
            if (!keep) continue;
          }
          groups.computeIfAbsent(src.provider(), k -> new ArrayList<>()).add(src);
        }
        if (allStreams.isEmpty() && enabledKodiAll.isEmpty() && installedCloudStream.isEmpty() && streamsNote[0] == null) {
          JTextArea none = new JTextArea("No playable streams for this title yet. Install a stream add-on in Add-ons.");
          none.setEditable(false);
          none.setFocusable(false);
          none.setOpaque(false);
          none.setLineWrap(true);
          none.setWrapStyleWord(true);
          none.setFont(Theme.font(Font.PLAIN, 13f));
          none.setForeground(Theme.TEXT_MUTED);
          none.setAlignmentX(Component.LEFT_ALIGNMENT);
          none.setBorder(Theme.pad(0, 10, 0, 6));
          streamList.add(none);
        }

        // Show subtle searching notice while Kodi video plugins look up this title in the background.
        if (!kodiSearching.isEmpty() && "All".equals(providerFilter[0])) {
          String csSetup = CloudStreamRuntime.status();
          List<String> namesSnapshot;
          synchronized (kodiSearching) { namesSnapshot = new ArrayList<>(kodiSearching.values()); }
          JLabel searching = new JLabel(!csSetup.isBlank() && !installedCloudStream.isEmpty()
              ? csSetup
              // The word first: in Turkish "%s aranıyor…" put it after the names, where a long list cut it off.
              : I18n.t("Searching:") + " " + String.join(", ", namesSnapshot) + "\u2026");
          searching.setFont(Theme.font(Font.PLAIN, 12.5f));
          searching.setForeground(Theme.GOLD);
          searching.setAlignmentX(Component.LEFT_ALIGNMENT);
          searching.setBorder(Theme.pad(4, 10, 8, 0));
          streamList.add(searching);
        }

        // The one used last time (or what would be taken for this episode) is marked.
        MediaCatalog.StreamSource used = null;
        int season0 = selectedEpisode == null ? 0 : selectedEpisode.season();
        int episode0 = selectedEpisode == null ? 0 : selectedEpisode.episode();
        LastSource.Choice last = lastSourceFor(item.id(), season0, episode0);
        if (last != null) {
          List<LastSource.Candidate> all = new ArrayList<>();
          for (MediaCatalog.StreamSource src : allStreams) {
            all.add(candidateOf(src, streamOf.get(src), kodiStreamOf.get(src), csStreamOf.get(src)));
          }
          int at = LastSource.match(last, last.season() == season0 && last.episode() == episode0, all);
          if (at >= 0) used = allStreams.get(at);
        }
        List<JComponent> rows = new ArrayList<>();
        for (Map.Entry<String, List<MediaCatalog.StreamSource>> grp : groups.entrySet()) {
          JPanel secRow = new JPanel(new BorderLayout(8, 0));
          secRow.setOpaque(false);
          secRow.setAlignmentX(Component.LEFT_ALIGNMENT);
          secRow.setBorder(Theme.pad(streamList.getComponentCount() == 0 ? 6 : 16, 10, 8, 6));
          JLabel section = new JLabel(Theme.plain(grp.getKey().toUpperCase(Locale.ROOT)));
          section.setFont(Theme.tracked(Font.BOLD, 13f, 0.06f));
          section.setForeground(Theme.TEXT_MUTED);
          secRow.add(section, BorderLayout.WEST);
          // If this section is a Kodi plugin, also offer a compact Browse button in case the user wants other mirrors/categories
          KodiZipAddons.KodiZipAddon matchedKodi = null;
          for (KodiZipAddons.KodiZipAddon kz : enabledKodiPlugins) {
            if (kz.name().equalsIgnoreCase(grp.getKey())) { matchedKodi = kz; break; }
          }
          if (matchedKodi != null) {
            KodiZipAddons.KodiZipAddon targetKz = matchedKodi;
            Theme.PillButton browseBtn = new Theme.PillButton("Browse", Theme.PillButton.Style.OUTLINE).compact();
            browseBtn.addActionListener(ev ->
                kodiBrowser.open(targetKz, item.title(), () -> showDetailsPage(item, season, selectedEpisode)));
            secRow.add(browseBtn, BorderLayout.EAST);
          }
          secRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, secRow.getPreferredSize().height));
          streamList.add(secRow);
          for (MediaCatalog.StreamSource src : grp.getValue()) {
            JComponent row = streamRow(item, selectedEpisode, src, streamOf.get(src), kodiStreamOf.get(src), csStreamOf.get(src), rows);
            if (src == used) markLastUsed(row);
            rows.add(row);
            streamList.add(row);
            streamList.add(Box.createVerticalStrut(4));
          }
        }

        // If user filtered specifically to an installed CloudStream provider that had 0 matches, show its status note.
        if (!"All".equals(providerFilter[0])) {
          for (CloudStreamRepos.Plugin cp : installedCloudStream) {
            if (cp.name().equalsIgnoreCase(providerFilter[0]) && !csFoundAny.contains(cp.internalName())) {
              String noteTxt = kodiSearching.containsKey("cs:" + cp.internalName())
                  ? "Searching " + cp.name() + "\u2026"
                  : (!CloudStreamStreamer.lastNote(cp.internalName()).isBlank()
                      ? CloudStreamStreamer.lastNote(cp.internalName())
                      : "No direct streams found from " + cp.name() + " for \"" + item.title() + "\".");
              JTextArea csNote = new JTextArea(noteTxt);
              csNote.setEditable(false);
              csNote.setFocusable(false);
              csNote.setOpaque(false);
              csNote.setLineWrap(true);
              csNote.setWrapStyleWord(true);
              csNote.setFont(Theme.font(Font.PLAIN, 13f));
              csNote.setForeground(Theme.TEXT_MUTED);
              csNote.setAlignmentX(Component.LEFT_ALIGNMENT);
              csNote.setBorder(Theme.pad(10, 10, 0, 6));
              String csTrace = CloudStreamStreamer.lastTrace(cp.internalName());
              if (!csTrace.isBlank()) csNote.setToolTipText("<html>" + csTrace.replace("&", "&amp;").replace("<", "&lt;")
                  .replace("\n", "<br>") + "</html>");
              streamList.add(csNote);
            }
          }
        }

        // Sources list only providers with streams: no fallback cards for Kodi plugins / repositories without a match
        // (a Kodi plugin with streams still gets its section and Browse button; Add-ons browses any plugin).
        List<KodiZipAddons.KodiZipAddon> fallbackKodi = new ArrayList<>();
        if (SHOW_EMPTY_KODI_CARDS && !enabledKodiPlugins.isEmpty()) {
          for (KodiZipAddons.KodiZipAddon kz : enabledKodiPlugins) {
            if (!kodiSearching.containsKey("kodi:" + kz.id()) && !kodiFoundAny.contains(kz.id())) fallbackKodi.add(kz);
          }
        } else if (SHOW_EMPTY_KODI_CARDS) {
          fallbackKodi.addAll(enabledKodiAll);
        }
        if (!fallbackKodi.isEmpty()
            && ("All".equals(providerFilter[0])
                || "Kodi Add-ons".equalsIgnoreCase(providerFilter[0])
                || fallbackKodi.stream().anyMatch(kz -> kz.name().equalsIgnoreCase(providerFilter[0])))) {
          JLabel kSec = new JLabel("KODI ADD-ONS");
          kSec.setFont(Theme.tracked(Font.BOLD, 12.5f, 0.06f));
          kSec.setForeground(Theme.TEXT_MUTED);
          kSec.setAlignmentX(Component.LEFT_ALIGNMENT);
          kSec.setBorder(Theme.pad(streamList.getComponentCount() == 0 ? 6 : 16, 10, 8, 0));
          streamList.add(kSec);
          for (KodiZipAddons.KodiZipAddon kz : fallbackKodi) {
            if (!"All".equals(providerFilter[0]) && !"Kodi Add-ons".equalsIgnoreCase(providerFilter[0])
                && !kz.name().equalsIgnoreCase(providerFilter[0])) continue;
            Theme.RoundedPanel kRow = new Theme.RoundedPanel(16, Theme.alpha(Theme.TEXT, Theme.isLight() ? 14 : 18)) {
              @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
            };
            kRow.setLayout(new BorderLayout(10, 0));
            kRow.setBorder(Theme.pad(12, 12, 12, 10));
            kRow.setAlignmentX(Component.LEFT_ALIGNMENT);
            JPanel kTxt = new JPanel();
            kTxt.setOpaque(false);
            kTxt.setLayout(new BoxLayout(kTxt, BoxLayout.Y_AXIS));
            JLabel kt = new JLabel(Theme.plain(kz.name() + (kz.version().isBlank() ? "" : "  v" + kz.version())));
            kt.setFont(Theme.font(Font.BOLD, 15f));
            kt.setForeground(Theme.TEXT);
            kt.setAlignmentX(Component.LEFT_ALIGNMENT);
            String vipNotice = KodiRuntime.lastSearchNotice(kz.id());
            String descText = kz.isVideoPlugin()
                ? (!vipNotice.isBlank() ? vipNotice : "No direct match for \"" + item.title() + "\" \u00B7 browse inside CosmiStream")
                : "Kodi repository (" + kz.id() + ") \u00B7 install a video plugin inside CosmiStream";
            RichLines ks = new RichLines(descText, Theme.font(Font.PLAIN, 12.5f), Theme.TEXT_MUTED);
            String trace = KodiRuntime.lastSearchTrace(kz.id());
            if (!trace.isBlank()) kRow.setToolTipText(Theme.plain(trace));
            kTxt.add(kt);
            kTxt.add(Box.createVerticalStrut(4));
            kTxt.add(ks);
            kRow.add(kTxt, BorderLayout.CENTER);
            Theme.PillButton openBtn = new Theme.PillButton(kz.isVideoPlugin() ? "Browse" : "Install", Theme.PillButton.Style.OUTLINE).compact();
            openBtn.addActionListener(ev ->
                kodiBrowser.open(kz, item.title(), () -> showDetailsPage(item, season, selectedEpisode)));
            JPanel btnWrap = new JPanel(new GridBagLayout());
            btnWrap.setOpaque(false);
            btnWrap.add(openBtn);
            kRow.add(btnWrap, BorderLayout.EAST);
            streamList.add(kRow);
            streamList.add(Box.createVerticalStrut(6));
          }
        }
        streamList.revalidate();
        streamList.repaint();
        shownRows.clear();
        shownRows.addAll(rows);
        // "Play" was pressed before any stream was listed: start the first one now.
        if (playKey.equals(pendingAutoPlay) && rows.stream().anyMatch(r -> r.getClientProperty("cosmistream.play") != null)) {
          SwingUtilities.invokeLater(playFirst);
        }
      };

      Runnable rebuildPills = () -> {
        List<String> providers = new ArrayList<>(List.of("All"));
        // Pre-register enabled Stremio stream add-ons (like Torrentio) immediately right after "All".
        for (StremioAddons.Addon sa : stremioAddons) {
          if (isAddonEnabled(sa) && sa.providesStreams() && !providers.contains(sa.name())) {
            providers.add(sa.name());
            rememberProviderLanguage(sa.name(), null, sa.name() + " " + sa.description());
          }
        }
        for (MediaCatalog.StreamSource src : allStreams) if (!providers.contains(src.provider())) providers.add(src.provider());
        for (KodiZipAddons.KodiZipAddon kz : enabledKodiPlugins) {
          if (!providers.contains(kz.name())) providers.add(kz.name());
        }
        for (CloudStreamRepos.Plugin cp : installedCloudStream) {
          if (!providers.contains(cp.name())) providers.add(cp.name());
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (MediaCatalog.StreamSource src : allStreams) {
          counts.merge(src.provider(), 1, Integer::sum);
        }
        // Only providers that have streams for this title (in the order above: your add-ons first); others appear
        // as soon as their first stream arrives.
        providers.removeIf(p -> !"All".equals(p) && counts.getOrDefault(p, 0) == 0);
        if (!providers.contains(providerFilter[0])) {
          if (playKey.equals(pendingAutoPlay) && System.currentTimeMillis() < presetUntil[0]) providers.add(providerFilter[0]);
          else providerFilter[0] = "All";
        }
        Map<String, String> labelToProvider = new LinkedHashMap<>();
        String[] labels = new String[providers.size()];
        String selectedLabel = providerFilter[0];
        for (int i = 0; i < providers.size(); i++) {
          String p = providers.get(i);
          int cnt = "All".equals(p) ? allStreams.size() : counts.getOrDefault(p, 0);
          String disp = "All".equals(p) ? I18n.t("All") : p;
          String lbl = cnt > 0 ? (disp + " (" + cnt + ")") : disp;
          labels[i] = lbl;
          labelToProvider.put(lbl, p);
          if (p.equals(providerFilter[0])) selectedLabel = lbl;
        }
        filterHolder.removeAll();
        JComponent dd = dropdownPill(labels, selectedLabel, 300,
            Theme.alpha(Theme.TEXT, Theme.isLight() ? 16 : 22), v -> {
              providerFilter[0] = labelToProvider.getOrDefault(v, "All");
              renderStreamsRef[0].run();
            });
        dd.setPreferredSize(Theme.dim(300, 50));
        dd.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(50)));
        dd.setToolTipText(I18n.t("Filter streams by add-on"));
        filterHolder.add(dd, BorderLayout.CENTER);
        filterHolder.revalidate();
        filterHolder.repaint();
      };
      rebuildPills.run();
      // Add-ons answer one by one, often while the player covers this page: rebuild once per burst, and only while
      // the list is on screen. "Play" waiting for a stream and the player's fallback don't wait.
      boolean[] rowsStale = {false};
      javax.swing.Timer rowsSoon = new javax.swing.Timer(100, null);
      rowsSoon.setRepeats(false);
      Runnable flushRows = () -> {
        if (!rowsStale[0]) return;
        rowsStale[0] = false;
        rowsSoon.stop();
        rebuildPills.run();
        renderStreamsRef[0].run();
      };
      rowsSoon.addActionListener(e -> {
        if (streamList.isShowing()) flushRows.run();
      });
      Runnable streamsChanged = () -> {
        rowsStale[0] = true;
        if (playKey.equals(pendingAutoPlay)) flushRows.run();
        else if (streamList.isShowing() && !rowsSoon.isRunning()) rowsSoon.start();
      };
      streamList.addHierarchyListener(e -> {
        if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && streamList.isShowing() && rowsStale[0]) {
          SwingUtilities.invokeLater(flushRows); // not while the hierarchy event is being delivered
        }
      });
      flushStreamRows = flushRows;
      if (presetUntil[0] > 0) {
        // Neither came: whatever there is starts instead.
        javax.swing.Timer giveUp = new javax.swing.Timer(PRESET_WAIT_MS + 50, e -> {
          if (!playKey.equals(pendingAutoPlay) || !item.id().equals(detailsItemId)) return;
          rowsStale[0] = true;
          flushRows.run();
        });
        giveUp.setRepeats(false);
        giveUp.start();
      }
      // Place source filter dropdown right at the top of the Streams panel (above the sources list).
      streamHeader.add(filterHolder, 0);
      if (streamHeader.getComponentCount() > 1) streamHeader.add(Box.createVerticalStrut(10), 1);
      streamHeader.add(resTabs, Math.min(2, streamHeader.getComponentCount()));
      streamHeader.add(langHolder, Math.min(3, streamHeader.getComponentCount()));
      streamHeader.add(Box.createVerticalStrut(8), Math.min(3, streamHeader.getComponentCount()));
      fetchAddonStreams(item, selectedEpisode, allStreams, streamOf, streamsNote, streamsChanged);
      int ytGen = streamsGen;
      // One title / episode: its searches are kept for a while (SearchCache).
      String lookKey = "|" + item.id() + "|" + item.title() + "|" + item.year() + "|" + isSeries + "|"
          + (selectedEpisode == null ? "" : selectedEpisode.season() + ":" + selectedEpisode.episode());
      // Optional public torrent-index search (Bitsearch, BT4G): isolated, its failures never affect other sources.
      if (Boolean.parseBoolean(prefs.getProperty("streaming.torrentSearch", "false"))) {
        String tq = TorrentSearch.queryFor(item, selectedEpisode);
        Thread ts = new Thread(() -> {
          List<StremioAddons.Stream> found = SearchCache.get("torrents|" + tq, SearchCache.PAGES_MS, () -> TorrentSearch.search(tq));
          SwingUtilities.invokeLater(() -> {
            if (ytGen != streamsGen || found.isEmpty()) return;
            for (StremioAddons.Stream st : found) {
              MediaCatalog.StreamSource ss = toStreamSource(st);
              streamOf.put(ss, st);
              allStreams.add(ss);
            }
            streamsChanged.run();
          });
        }, "cosmistream-torrent-search");
        ts.setDaemon(true);
        ts.start();
      }
      // IHavenoTV (documentaries) / SuperCartoons (animation) as sources: the site's copy of this film or episode.
      List<String> itemGenres = MediaCatalog.GENRES.getOrDefault(item.id(), List.of());
      boolean isDoc = itemGenres.stream().anyMatch(g -> g.equalsIgnoreCase("Documentary"));
      boolean isAnim = !isDoc && itemGenres.stream().anyMatch(g -> g.equalsIgnoreCase("Animation"));
      if (siteEntry == null && item.id().matches("tt\\d+") && (isDoc || isAnim)) {
        String seriesTitle = isSeries ? item.title() : null;
        String lookTitle = isSeries ? (selectedEpisode == null ? null : selectedEpisode.title()) : item.title();
        if (lookTitle != null && !lookTitle.isBlank()) {
          Thread st = new Thread(() -> {
            List<FreeSites.Item> found = SearchCache.get("site|" + isDoc + lookKey, SearchCache.PAGES_MS, () -> isDoc
                ? FreeSites.documentaryOnSite(seriesTitle, lookTitle,
                    selectedEpisode == null ? 0 : selectedEpisode.season(), selectedEpisode == null ? 0 : selectedEpisode.episode())
                : FreeSites.cartoonOnSite(lookTitle));
            SwingUtilities.invokeLater(() -> {
              if (ytGen != streamsGen || found.isEmpty()) return;
              String siteName = isDoc ? "IHavenoTV" : "SuperCartoons";
              for (FreeSites.Item fi : found) {
                freeSiteItems.put(fi.url(), new Object[]{isDoc ? documentaries : cartoons, fi});
                allStreams.add(0, new MediaCatalog.StreamSource(siteName, I18n.t("Free"), I18n.t("Play on") + " " + siteName,
                    fi.title() + (fi.subtitle() == null || fi.subtitle().isBlank() ? "" : "  \u00B7  " + fi.subtitle())
                        + (fi.duration() != null ? "  \u00B7  " + fi.duration() : "") + "  \u00B7  " + FreeSites.host(fi.url()),
                    "", 0, fi.url()));
              }
              streamsChanged.run();
            });
          }, "cosmistream-site-source");
          st.setDaemon(true);
          st.start();
        }
      }
      // Video sites (Dailymotion, Odysee, Bilibili, Mail.ru): uploads whose title has the whole title / episode name.
      if (Boolean.parseBoolean(prefs.getProperty("streaming.webVideos", "true"))) {
        if (WebVideos.queryFor(item, selectedEpisode) != null) {
          // The site search and each localized-title search (Turkish "Küçük Ev - 2. Bölüm") run in parallel; each
          // list is shown as soon as it arrives, without videos another search already listed.
          java.util.Set<String> shownWeb = new java.util.HashSet<>(); // touched on the EDT only
          java.util.function.BiConsumer<List<WebVideos.Hit>, String> publishWeb = (hits, nativeName) ->
              SwingUtilities.invokeLater(() -> {
                if (ytGen != streamsGen || hits.isEmpty()) return;
                boolean added = false;
                for (WebVideos.Hit h : hits) {
                  if (h.url().equals(sitePage) || !shownWeb.add(h.url())) continue; // "Play on <site>" row / duplicate
                  if (allStreams.stream().anyMatch(x -> h.url().equals(x.url()))) continue; // the remembered one
                  if (hasYouTubeVideo(allStreams, YouTube.videoIdOf(h.url()))) continue; // already an official row
                  // A localized hit carries its language in the channel line, so the Language filter files it there.
                  String channel = nativeName == null ? h.channel()
                      : (h.channel() == null ? "" : h.channel() + " · ") + nativeName;
                  allStreams.add(new MediaCatalog.StreamSource(h.site(), h.duration() == null ? "" : h.duration(), h.title(),
                      (channel == null ? "" : channel + "  \u00B7  ") + h.site() + " \u00B7 " + I18n.t("plays in CosmiStream"),
                      "", 0, h.url()));
                  added = true;
                }
                if (!added) return;
                streamsChanged.run();
              });
          Thread wt = new Thread(() -> {
            // Known full uploads a site search misses (Macbeth 2010 on Odysee) first, then the search's.
            List<WebVideos.Hit> web = new ArrayList<>(selectedEpisode == null ? Franchises.knownUploads(item.id(), 0, 0)
                : Franchises.knownUploads(item.id(), selectedEpisode.season(), selectedEpisode.episode()));
            for (WebVideos.Hit h : SearchCache.get("web" + lookKey, SearchCache.PAGES_MS,
                () -> WebVideos.sourcesFor(item, selectedEpisode))) {
              if (web.stream().noneMatch(k -> k.url().equals(h.url()))) web.add(h);
            }
            publishWeb.accept(web, null);
          },
              "cosmistream-web-videos");
          wt.setDaemon(true);
          wt.start();
          // A film's own production on the theater channels (Shakespeare Network, National Theatre, OperaVision…).
          if (selectedEpisode == null && item.id().matches("tt\\d+")) {
            Thread tc = new Thread(() -> publishWeb.accept(TheaterChannels.forTitle(item.title(), item.year(),
                Cinemeta.imdbStars(item.id()), Cinemeta.castFor(item.id())), null), "cosmistream-theater-channels");
            tc.setDaemon(true);
            tc.start();
          }
          if (item.id().matches("tt\\d+")) {
            Thread lt = new Thread(() -> {
              int absEp = 0;
              if (selectedEpisode != null) {
                Cinemeta.Meta meta = MediaCatalog.META.get(item.id());
                if (meta != null) {
                  int n = 0;
                  for (MediaCatalog.EpisodeItem e : meta.episodes()) {
                    if (e.season() <= 0) continue;
                    n++;
                    if (e.season() == selectedEpisode.season() && e.episode() == selectedEpisode.episode()) { absEp = n; break; }
                  }
                }
              }
              final int absEpisode = absEp;
              for (String lang : userLanguages()) {
                String nativeName = WebVideos.NATIVE_NAME.getOrDefault(lang, "");
                for (String local : MultiLangTitles.titlesFor(item.id(), item.title(), lang)) {
                  if (local.equalsIgnoreCase(item.title())) continue;
                  Thread one = new Thread(() -> publishWeb.accept(SearchCache.get("web|" + lang + "|" + local + "|" + absEpisode + lookKey,
                      SearchCache.PAGES_MS, () -> WebVideos.localizedSourcesFor(local, lang, item.year(),
                      selectedEpisode == null, selectedEpisode == null ? 0 : selectedEpisode.season(),
                      selectedEpisode == null ? 0 : selectedEpisode.episode(), absEpisode,
                      WebVideos.minSecondsFor(item, selectedEpisode))), nativeName), "cosmistream-web-videos-" + lang);
                  one.setDaemon(true);
                  one.start();
                }
              }
            }, "cosmistream-web-videos-local");
            lt.setDaemon(true);
            lt.start();
          }
        }
      }
      // Search installed Kodi video plugins (like seyirTURK) in the background so streams appear directly like Torrentio.
      for (KodiZipAddons.KodiZipAddon kz : enabledKodiPlugins) {
        String searchKey = "kodi:" + kz.id();
        kodiSearching.put(searchKey, kz.name());
        pluginsLooking.add(kz.name());
        Thread kt = new Thread(() -> {
          List<KodiRuntime.DiscoveredStream> found = List.of();
          try {
            found = SearchCache.get("kodi|" + kz.id() + "|" + kz.version() + lookKey, SearchCache.PAGES_MS,
                () -> KodiRuntime.searchStreamsForTitle(
                CONFIG_DIR, kz, item.title(), item.year() > 0 ? Integer.toString(item.year()) : "", isSeries,
                selectedEpisode != null ? selectedEpisode.season() : null,
                selectedEpisode != null ? selectedEpisode.episode() : null));
          } catch (Throwable ex) {
            System.err.println("Kodi search failed for " + kz.id() + ": " + ex);
          } finally {
            List<KodiRuntime.DiscoveredStream> result = found;
            SwingUtilities.invokeLater(() -> {
              kodiSearching.remove(searchKey);
              pluginsLooking.remove(kz.name());
              if (ytGen != streamsGen) return;
              if (!result.isEmpty()) {
                kodiFoundAny.add(kz.id());
                for (KodiRuntime.DiscoveredStream ds : result) {
                  MediaCatalog.StreamSource ss = new MediaCatalog.StreamSource(
                      ds.addonName(), "", ds.title(), ds.details(), "", 0, ds.item().url());
                  kodiStreamOf.put(ss, ds);
                  allStreams.add(ss);
                }
              }
              streamsChanged.run();
            });
          }
        }, "kodi-search-" + kz.id());
        kt.setDaemon(true);
        kt.start();
      }
      // Search installed CloudStream (.cs3) providers in the background so streams appear directly like Torrentio.
      for (CloudStreamRepos.Plugin cp : installedCloudStream) {
        String searchKey = "cs:" + cp.internalName();
        kodiSearching.put(searchKey, cp.name());
        pluginsLooking.add(cp.name());
        Thread ct = new Thread(() -> {
          List<CloudStreamStreamer.DiscoveredStream> found = List.of();
          Map<CloudStreamStreamer.DiscoveredStream, StremioAddons.Stream> torrents = new java.util.IdentityHashMap<>();
          try {
            String csKey = "cs|" + cp.localPath() + "|" + cp.internalName() + "|" + cp.version() + lookKey;
            found = SearchCache.get(csKey, SearchCache.LINKS_MS, () -> CloudStreamStreamer.searchStreams(
                cp, item.id(), item.title(), item.year() > 0 ? Integer.toString(item.year()) : "", isSeries,
                selectedEpisode != null ? selectedEpisode.season() : null,
                selectedEpisode != null ? selectedEpisode.episode() : null));
            // Magnet / .torrent links from the plugin become regular torrent rows (stream + download like Torrentio).
            for (CloudStreamStreamer.DiscoveredStream ds : found) {
              if (!CloudStreamStreamer.isTorrentLink(ds.link())) continue;
              List<StremioAddons.Stream> ts = SearchCache.get("cs-torrent|" + ds.url() + csKey, SearchCache.LINKS_MS, () -> {
                StremioAddons.Stream one = CloudStreamStreamer.torrentStream(ds);
                return one == null ? List.of() : List.of(one);
              });
              if (!ts.isEmpty()) torrents.put(ds, ts.get(0));
            }
          } catch (Throwable ex) {
            System.err.println("CloudStream search failed for " + cp.internalName() + ": " + ex);
          } finally {
            List<CloudStreamStreamer.DiscoveredStream> result = found;
            SwingUtilities.invokeLater(() -> {
              kodiSearching.remove(searchKey);
              pluginsLooking.remove(cp.name());
              if (ytGen != streamsGen) return;
              if (!result.isEmpty()) {
                for (CloudStreamStreamer.DiscoveredStream ds : result) {
                  StremioAddons.Stream ts = torrents.get(ds);
                  if (CloudStreamStreamer.isTorrentLink(ds.link()) && ts == null) continue; // no info hash
                  csFoundAny.add(cp.internalName());
                  MediaCatalog.StreamSource ss = new MediaCatalog.StreamSource(
                      ds.pluginName(), "", ds.title(), ds.details(), "", 0, ts != null ? null : ds.url());
                  if (ts != null) streamOf.put(ss, ts);
                  else csStreamOf.put(ss, ds);
                  allStreams.add(ss);
                }
              }
              streamsChanged.run();
            });
          }
        }, "cloudstream-search-" + cp.internalName());
        ct.setDaemon(true);
        ct.start();
      }
      if (!installedCloudStream.isEmpty()) {
        // Refresh the "Setting up CloudStream support (n/58)…" line while the one-time runtime download runs.
        javax.swing.Timer csStatusTimer = new javax.swing.Timer(1000, null);
        csStatusTimer.addActionListener(ev -> {
          if (ytGen != streamsGen || kodiSearching.isEmpty()) { csStatusTimer.stop(); return; }
          if (CloudStreamRuntime.status().isBlank()) return;
          if (streamList.isShowing()) renderStreamsRef[0].run();
          else streamsChanged.run();
        });
        csStatusTimer.start();
      }
      // An official upload no search finds (unlisted: the Roddenberry Archive's 765874: Unification).
      if (selectedEpisode == null) {
        WebVideos.Hit official = Franchises.officialUpload(item.title(), item.year());
        String ytId = official == null ? null : YouTube.videoIdOf(official.url());
        if (ytId != null && !hasYouTubeVideo(allStreams, ytId)) {
          allStreams.add(youTubeSource(new YouTube.VideoItem(ytId, official.title(), official.channel(), null, true,
              WebVideos.seconds(official.duration()), -1, null, false)));
        }
      }
      youtube.officialUploads(item, selectedEpisode, (vids, err) -> {
        if (ytGen != streamsGen) return; // the user moved on
        for (YouTube.VideoItem v : vids) {
          if (!hasYouTubeVideo(allStreams, v.id())) allStreams.add(youTubeSource(v));
        }
        if (vids.isEmpty() && err != null && !YtDlp.available()) {
          allStreams.add(new MediaCatalog.StreamSource("YouTube", "\u00B7 yt-dlp needed",
              "Official full episodes from verified YouTube channels", "Install yt-dlp to look for them (Settings \u203A YouTube)",
              "", 0, null));
        }
        if (!allStreams.isEmpty()) {
          streamsChanged.run();
        }
      });
      renderStreamsRef[0].run();

      rightPanel.add(streamHeader, BorderLayout.NORTH);
      rightPanel.add(Theme.modernScroll(streamList, false), BorderLayout.CENTER);
    }
    JPanel split = new JPanel(new BorderLayout(32, 0));
    split.setOpaque(false);
    split.setBorder(Theme.pad(14, 0, 0, 0));
    split.add(Theme.modernScroll(content, false), BorderLayout.CENTER);
    if (showStreams) split.add(rightPanel, BorderLayout.EAST);
    backdrop.add(split, BorderLayout.CENTER);

    putPage(backdrop, "Details", "Details|" + item.id() + "|" + season + "|"
        + (selectedEpisode == null ? "" : selectedEpisode.season() + ":" + selectedEpisode.episode()));
    detailsItemId = item.id();
    detailsItem = requested;
    detailsSeason = season;
    customPage = false;
    jellyfin.invalidate();
    pageCards.show(pageHost, "Details");
    pageHost.revalidate();
    pageHost.repaint();
    // Resuming: watch for the remembered source from now, also when its add-on never answers.
    if (playKey.equals(pendingAutoPlay) && lastSourceFor(item.id(),
        selectedEpisode == null ? 0 : selectedEpisode.season(), selectedEpisode == null ? 0 : selectedEpisode.episode()) != null) {
      SwingUtilities.invokeLater(playFirst);
    }
  }

  private void recordOpenedFromSite(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode) {
    String opened = freeSiteFor.get(episode != null ? item.id() + ":" + episode.season() + ":" + episode.episode() : item.id());
    Object[] entry = opened == null ? null : freeSiteItems.get(opened);
    if (entry == null) return;
    if (entry[0] instanceof FreeSitesUi fu) fu.recordPlay((FreeSites.Item) entry[1]);
    else TheaterUi.recordTheaterPlay(this, TheaterUi.toHit((FreeSites.Item) entry[1]));
  }

  private void markLastUsed(JComponent row) {
    if (!(row.getClientProperty("cosmistream.info") instanceof JPanel info)) return;
    JLabel tag = new JLabel(I18n.t("Last used"));
    tag.setFont(Theme.font(Font.BOLD, 12f));
    tag.setForeground(Theme.GOLD);
    tag.setAlignmentX(Component.LEFT_ALIGNMENT);
    info.add(tag, 0);
  }

  /**
   * One stream in the Details list: bold first line from the add-on's stream name (its lines joined), then
   * the add-on's description lines (wrapping; emoji markers drawn as icons), and a round play button.
   * Rows are focusable: Up / Down move between them, Enter / Space play.
   */
  private JComponent streamRow(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode,
                               MediaCatalog.StreamSource src, StremioAddons.Stream raw,
                               KodiRuntime.DiscoveredStream kodiStream,
                               CloudStreamStreamer.DiscoveredStream csStream, List<JComponent> siblings) {
    String headline;
    String description;
    if (csStream != null) {
      headline = csStream.title();
      description = csStream.details();
    } else if (kodiStream != null) {
      headline = kodiStream.title();
      description = kodiStream.details();
    } else if (raw != null) {
      headline = raw.name() == null ? "" : raw.name().replaceAll("\\s*\\R\\s*", " ").replaceAll("\\s{2,}", " ").trim();
      if (headline.isEmpty()) headline = src.provider() + (src.quality().isBlank() ? "" : " " + src.quality());
      description = raw.title() == null ? "" : raw.title().strip();
    } else {
      headline = src.provider() + (src.quality() == null || src.quality().isBlank() ? "" : " " + src.quality());
      description = src.title() + "\n" + src.details() + (src.size() == null || src.size().isBlank() ? "" : " · " + src.size());
    }
    Color hoverFill = Theme.alpha(Theme.TEXT, Theme.isLight() ? 14 : 18);
    Color clear = new Color(0, 0, 0, 0);
    Theme.RoundedPanel row = new Theme.RoundedPanel(16, clear) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    row.setLayout(new BorderLayout(14, 0));
    row.setBorder(Theme.pad(14, 12, 14, 10));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    row.setFocusable(true);

    JPanel info = new JPanel();
    info.setOpaque(false);
    info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
    boolean ytVerified = raw == null && "YouTube".equals(src.provider()) && headline.endsWith(" \u2713");
    if (ytVerified) headline = headline.substring(0, headline.length() - 2);
    JLabel name = new JLabel(Theme.plain(headline));
    name.setFont(Theme.font(Font.BOLD, 16.5f));
    name.setForeground(Theme.TEXT);
    name.setAlignmentX(Component.LEFT_ALIGNMENT);
    if (ytVerified) YouTubeUi.verified(name, true, 15); // official channel (drawn: fonts often lack U+2713)
    info.add(name);
    // The add-on's own text ("💾 47.05 GB"): sizes with the app language's separator.
    RichLines desc = new RichLines(I18n.sizesIn(description), Theme.font(Font.PLAIN, 14f), Theme.blend(Theme.TEXT, Theme.BG, 0.30f));
    if (!desc.isEmpty()) {
      info.add(Box.createVerticalStrut(7));
      info.add(desc);
    }

    Theme.CircleIconButton play = new Theme.CircleIconButton(Theme.Icon.PLAY, "Play", 48);
    play.setFocusable(false);
    JPanel playWrap = new JPanel(new GridBagLayout());
    playWrap.setOpaque(false);
    boolean downloadable = raw != null && raw.isTorrent()
        || (kodiStream == null && csStream == null
            && src.url() != null && src.url().matches("(?i)https?://.*")
            && !src.url().toLowerCase(Locale.ROOT).matches(".*\\.m3u8([?#].*)?"));
    Runnable downloadIt = null;
    if (downloadable) {
      Theme.CircleIconButton dl = new Theme.CircleIconButton(Theme.Icon.DOWNLOAD, "Download for offline viewing (D)", 40);
      dl.setFocusable(false);
      dl.getAccessibleContext().setAccessibleName("Download");
      downloadIt = () -> {
        if (downloadStream(item, episode, src, raw)) {
          dl.setKind(Theme.Icon.CHECK);
          dl.setToolTipText("In Downloads");
        }
      };
      Runnable d = downloadIt;
      dl.addActionListener(e -> d.run());
      GridBagConstraints gc = new GridBagConstraints();
      gc.insets = new Insets(0, 0, 0, 8);
      playWrap.add(dl, gc);
    }
    playWrap.add(play);

    row.add(info, BorderLayout.CENTER);
    row.add(playWrap, BorderLayout.EAST);
    row.putClientProperty("cosmistream.info", info);
    String tip = raw != null && raw.isTorrent() ? "Stream torrent" : (src.url() != null ? "Play: " + src.url() : "Play");
    row.setToolTipText(Theme.plain(tip));
    row.getAccessibleContext().setAccessibleName(headline + ". " + description.replace('\n', ' '));

    String rowKey = raw != null && raw.isTorrent() ? raw.infoHash() : src.url();
    Runnable startIt = () -> {
      String playTitle = item.title() + (episode != null ? " " + episode.code() : "");
      pendingAutoPlay = null; // picked: nothing still waiting may replace it
      playGen++;              // nor a plugin link still being resolved
      resumePicks = "";
      starting = new LastSource.Choice(item.id(), episode == null ? 0 : episode.season(),
          episode == null ? 0 : episode.episode(), candidateOf(src, raw, kodiStream, csStream));
      if (csStream != null) {
        playCloudStreamDiscoveredStream(item, episode, csStream);
        return;
      }
      if (kodiStream != null) {
        playKodiDiscoveredStream(item, episode, kodiStream);
        return;
      }
      if ("YouTube".equals(src.provider()) && raw == null) {
        recordOpenedFromSite(item, episode); // its Library entry brings the card back after a restart
        playYouTubeSource(item, episode, src);
        return;
      }
      PlayerOverlay.Context ctx = continueContext(item, episode, src.provider(), resolutionOf(src));
      playingStreamKey = raw != null && raw.isTorrent() ? raw.infoHash() : src.url();
      // Dolby Vision / HDR10+: ask / decide now, before a torrent buffers, so the answer isn't a wait away.
      playingIsDv = isDolbyVisionOrHdr10Plus(src.quality() + " " + src.title() + " " + src.details()
          + (raw != null ? " " + raw.name() + " " + raw.title() : ""));
      playingIsDv = playingIsDv && Boolean.parseBoolean(prefs.getProperty("player.dvMode", "true"));
      playingDvUMedia = false; // mpv's built-in Dolby Vision mode is the engine
      Object[] site = raw == null && src.url() != null ? freeSiteItems.get(src.url()) : null;
      if (site != null) {
        if (site[0] instanceof FreeSitesUi fu) {
          fu.playOnSite((FreeSites.Item) site[1], ctx);
        } else {
          WebVideos.Hit h = TheaterUi.toHit((FreeSites.Item) site[1]);
          TheaterUi.recordTheaterPlay(this, h);
          TheaterUi.play(this, h, ctx);
        }
        return;
      }
      // Any other source of a title opened from Documentaries / Cartoons still lands in their Library history.
      recordOpenedFromSite(item, episode);
      if (raw == null && WebVideos.isSiteUrl(src.url())) {
        playWebVideo(playTitle, src.url(), ctx);
        return;
      }
      if (raw != null && raw.isTorrent()) {
        playTorrent(playTitle, raw, ctx);
      } else {
        playInApp(playTitle, src.provider() + (src.quality() != null && !src.quality().isBlank() ? " · " + src.quality() : ""),
            StremioAddons.sourceFor(src.url()), null, ctx);
      }
    };
    Runnable playIt = () -> {
      startingRowKey = rowKey;
      try {
        startIt.run();
      } finally {
        startingRowKey = null;
      }
    };
    play.addActionListener(e -> playIt.run());
    if (src.url() != null || (raw != null && raw.isTorrent())) {
      row.putClientProperty("cosmistream.play", playIt);
      row.putClientProperty("cosmistream.youtube", "YouTube".equals(src.provider()) && raw == null);
      row.putClientProperty("cosmistream.key", rowKey);
      row.putClientProperty("cosmistream.label", headline);
      String about = description.lines().map(String::trim).filter(l -> !l.isEmpty()).findFirst().orElse("");
      row.putClientProperty("cosmistream.details", src.provider() + (about.isEmpty() ? "" : " \u00B7 " + I18n.sizesIn(about)));
      row.putClientProperty("cosmistream.provider", src.provider());
    }
    if (raw != null && raw.isTorrent() && Boolean.parseBoolean(prefs.getProperty("streaming.prefetch", "true"))) {
      // Hover / focus a torrent row for a moment: fetch its torrent info now, so Play starts at once.
      String magnet = TorrentStreamer.magnetFor(raw.infoHash(), raw.sources());
      javax.swing.Timer warm = new javax.swing.Timer(350, e -> TorrentStreamer.prefetchMetadata(magnet));
      warm.setRepeats(false);
      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { warm.restart(); }
        @Override public void mouseExited(MouseEvent e) { warm.stop(); }
      });
      row.addFocusListener(new java.awt.event.FocusAdapter() {
        @Override public void focusGained(java.awt.event.FocusEvent e) { warm.restart(); }
        @Override public void focusLost(java.awt.event.FocusEvent e) { warm.stop(); }
      });
    }
    final boolean[] hov = {false};
    Runnable restyle = () -> row.setColors(hov[0] || row.isFocusOwner() ? hoverFill : clear, null,
        row.isFocusOwner() ? Theme.alpha(Theme.GOLD, 200) : null);
    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; restyle.run(); }
      @Override public void mouseExited(MouseEvent e) {
        Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), row);
        if (!row.contains(p)) { hov[0] = false; restyle.run(); }
      }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e)) playIt.run();
      }
    };
    row.addMouseListener(ma);
    info.addMouseListener(ma);
    name.addMouseListener(ma);
    desc.addMouseListener(ma);
    play.addMouseListener(ma);
    row.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) {
        restyle.run();
        Theme.smoothScrollRectToVisible(row, new Rectangle(0, -8, row.getWidth(), row.getHeight() + 16));
      }
      @Override public void focusLost(java.awt.event.FocusEvent e) { restyle.run(); }
    });
    InputMap im = row.getInputMap(JComponent.WHEN_FOCUSED);
    ActionMap am = row.getActionMap();
    im.put(KeyStroke.getKeyStroke("ENTER"), "play");
    im.put(KeyStroke.getKeyStroke("SPACE"), "play");
    im.put(KeyStroke.getKeyStroke("DOWN"), "next");
    im.put(KeyStroke.getKeyStroke("UP"), "prev");
    im.put(KeyStroke.getKeyStroke("D"), "download");
    Runnable downloadRef = downloadIt;
    am.put("download", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { if (downloadRef != null) downloadRef.run(); }
    });
    am.put("play", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { playIt.run(); }
    });
    am.put("next", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) {
        int i = siblings.indexOf(row);
        if (i >= 0 && i + 1 < siblings.size()) siblings.get(i + 1).requestFocusInWindow();
      }
    });
    am.put("prev", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) {
        int i = siblings.indexOf(row);
        if (i > 0) siblings.get(i - 1).requestFocusInWindow();
      }
    });
    return row;
  }

  private static final Map<BufferedImage, BufferedImage> BLURRED = new java.util.WeakHashMap<>();

  /** Cheap strong blur (downscale, then smooth upscale) for frosted panels; cached per image. */
  static BufferedImage blurred(BufferedImage src) {
    BufferedImage b = BLURRED.get(src);
    if (b != null) return b;
    int sw = Math.max(8, src.getWidth() / 24);
    int sh = Math.max(8, src.getHeight() / 24);
    BufferedImage small = new BufferedImage(sw, sh, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = small.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.drawImage(src, 0, 0, sw, sh, null);
    g.dispose();
    int mw = Math.max(16, src.getWidth() / 4);
    int mh = Math.max(16, src.getHeight() / 4);
    b = new BufferedImage(mw, mh, BufferedImage.TYPE_INT_RGB);
    g = b.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.drawImage(small, 0, 0, mw, mh, null);
    g.dispose();
    BLURRED.put(src, b);
    return b;
  }

  /**
   * Paints the frosted-glass fill of a panel that sits over a full-bleed backdrop: the backdrop's artwork,
   * blurred and aligned with what is behind the panel, under a translucent tint of the page colour.
   */
  private static void paintFrosted(Graphics2D g, JComponent panel, JComponent backdrop, MediaCatalog.MediaCard item,
                                   Shape shape) {
    Graphics2D g2 = (Graphics2D) g.create();
    Theme.enableAA(g2);
    g2.clip(shape);
    String poster = MediaCatalog.POSTERS.get(item.id());
    BufferedImage img = Artwork.get(MediaCatalog.BACKGROUNDS.getOrDefault(item.id(), poster));
    boolean light = Theme.isLight();
    if (img != null && backdrop != null) {
      BufferedImage bl = blurred(img);
      Point off = SwingUtilities.convertPoint(panel, 0, 0, backdrop);
      double w = backdrop.getWidth();
      double h = backdrop.getHeight();
      double scale = Math.max(w / img.getWidth(), h / img.getHeight());
      double dw = img.getWidth() * scale;
      double dh = img.getHeight() * scale;
      g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g2.drawImage(bl, (int) Math.round((w - dw) / 2) - off.x, (int) Math.round((h - dh) * 0.3) - off.y,
          (int) Math.ceil(dw), (int) Math.ceil(dh), null);
      g2.setColor(Theme.alpha(Theme.BG, light ? 200 : 150));
    } else {
      g2.setColor(Theme.alpha(Theme.blend(Theme.BG, Theme.SURFACE, 0.35f), 222));
    }
    Rectangle r = shape.getBounds();
    g2.fillRect(r.x, r.y, r.width, r.height);
    g2.setColor(Theme.alpha(Theme.TEXT, light ? 8 : 10));
    g2.fillRect(r.x, r.y, r.width, r.height);
    g2.setClip(null);
    g2.setColor(Theme.alpha(Theme.TEXT, light ? 30 : 22));
    g2.setStroke(new BasicStroke(1f));
    if (shape instanceof RoundRectangle2D rr) {
      g2.draw(new RoundRectangle2D.Double(rr.getX() + 0.5, rr.getY() + 0.5, rr.getWidth() - 1, rr.getHeight() - 1,
          rr.getArcWidth(), rr.getArcHeight()));
    }
    g2.dispose();
  }

  // ---- the source used last time ---------------------------------------------------------------------------------

  private String lastSourceKey() { return "lastsource." + profile; }

  private boolean resumesLastSource() {
    return Boolean.parseBoolean(prefs.getProperty("resume.lastSource", "true"));
  }

  /** What was last played for this episode (else for the title), when resuming is on. */
  private LastSource.Choice lastSourceFor(String id, int season, int episode) {
    return resumesLastSource()
        ? LastSource.recall(LastSource.decode(prefs.getProperty(lastSourceKey(), "")), id, season, episode) : null;
  }

  /** The title's Details page, about to be shown, starts the remembered source once it is listed. */
  private void resumeWithLastSource(String id, int season, int episode) {
    if (lastSourceFor(id, season, episode) != null) pendingAutoPlay = season > 0 ? id + ":" + season + ":" + episode : id;
  }

  private static LastSource.Candidate candidateOf(MediaCatalog.StreamSource src, StremioAddons.Stream raw,
                                                  KodiRuntime.DiscoveredStream kodi,
                                                  CloudStreamStreamer.DiscoveredStream cloud) {
    String resolution = resolutionOf(src);
    String identity;
    String binge = LastSource.bingeKey(raw == null ? null : raw.bingeGroup());
    if (raw != null && raw.isTorrent()) {
      identity = LastSource.torrentIdentity(raw.infoHash(), raw.fileIdx());
    } else if (raw != null) {
      identity = LastSource.textIdentity(raw.name(), raw.title());
    } else if (kodi != null) {
      identity = LastSource.kodiIdentity(kodi.addonId(), kodi.item().url(), kodi.title());
      binge = LastSource.kindKey(kodi.addonId(), kodi.title(), resolution);
    } else if (cloud != null) {
      CloudStreamEngine.Link link = cloud.link();
      String name = link == null ? cloud.title() : link.name() + " " + link.source();
      identity = link == null ? LastSource.cloudIdentity(cloud.pluginInternalName(), cloud.title(), "", 0, "")
          : LastSource.cloudIdentity(cloud.pluginInternalName(), link.name(), link.source(), link.quality(), link.type());
      binge = LastSource.kindKey(cloud.pluginInternalName(), name, resolution);
    } else {
      identity = src.url() != null ? LastSource.pageIdentity(src.url()) : LastSource.textIdentity(src.title(), src.details());
    }
    return new LastSource.Candidate(src.provider(), identity, binge, resolution, languagesOf(src));
  }

  /** What a resume answers a Kodi add-on's own quality / server dialog with; empty after a click. */
  private String resumePicks = "";

  /** The source being started; remembered once it plays ({@link #commitSource}), so a dead one isn't. */
  private LastSource.Choice starting;

  private void commitSource(String id, int season, int episode) {
    LastSource.Choice c = starting;
    if (c == null || !c.id().equals(id) || c.season() != season || c.episode() != episode) return;
    starting = null;
    prefs.setProperty(lastSourceKey(), LastSource.remember(prefs.getProperty(lastSourceKey(), ""), c));
    savePrefs();
  }

  /** Adds what was chosen in that dialog to the remembered source of this episode. */
  private void rememberPick(String id, MediaCatalog.EpisodeItem episode, String option) {
    if (starting != null && starting.id().equals(id)) { // chosen before anything plays
      starting = new LastSource.Choice(id, starting.season(), starting.episode(), starting.source().withPick(option));
      return;
    }
    String stored = prefs.getProperty(lastSourceKey(), "");
    LastSource.Choice c = LastSource.exact(LastSource.decode(stored), id,
        episode == null ? 0 : episode.season(), episode == null ? 0 : episode.episode());
    if (c == null) return;
    prefs.setProperty(lastSourceKey(), LastSource.remember(stored,
        new LastSource.Choice(c.id(), c.season(), c.episode(), c.source().withPick(option))));
    savePrefs();
  }

  /** A source that couldn't start while the episode before still covers the list (Up next): back to the list. */
  private void leaveForSources(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode) {
    if (activePlayer == null) return;
    activePlayer.leave();
    showDetailsPage(item, episode == null ? 1 : episode.season(), episode);
  }

  private void openPlayer(MediaCatalog.MediaCard item) {
    if (item.sampleStreamUrl() == null || item.sampleStreamUrl().isBlank()) {
      // Catalog titles have no built-in stream: streams come from add-ons on the Details page.
      if (item.id().equals(detailsItemId)) {
        Dialogs.message(frame, Dialogs.Kind.INFO, null,
            "Pick a stream from the Streams list" + ("Series".equalsIgnoreCase(item.type()) ? " after choosing an episode" : "") + ".\n"
                + "If it's empty, install a stream add-on under Add-ons.");
      } else {
        if (!"Series".equalsIgnoreCase(item.type())) resumeWithLastSource(item.id(), 0, 0);
        showDetailsPage(item, 1, null);
      }
      return;
    }
    playInApp(item.title() + (item.episodeCode() != null ? " " + item.episodeCode() : ""),
        item.type() + (item.year() > 0 ? " \u00B7 " + item.year() : ""), item.sampleStreamUrl(), null);
  }

  static final String[] EXTERNAL_PLAYERS = Libre.ENABLED
      ? new String[]{"mpv", "VLC", "Celluloid", "Haruna", "Custom command"}
      : new String[]{"mpv", "UMedia", "VLC", "Celluloid", "Haruna", "Custom command"};

  /** Stream names that announce Dolby Vision or HDR10+ (DV, DoVi, Dolby Vision, HDR10+, HDR10Plus). */
  private static final java.util.regex.Pattern DV_OR_HDR10P = java.util.regex.Pattern.compile(
      "(?i)(?<![a-z0-9])(dv|dovi|dolby[ ._-]?vision|hdr10\\+|hdr10[ ._-]?plus)(?![a-z0-9])");

  /**
   * Settings → Player → "Dolby Vision & HDR10+ player": both choices play inside CosmiStream's own player.
   * "Ask each time" (default), "UMedia" (embedded UMedia engine) or "Built-in player" (mpv in Dolby Vision mode).
   * The question can remember the answer. Returns true for UMedia.
   */
  private boolean useUMediaForDv() {
    String mode = prefs.getProperty("player.dvPlayer", "Ask each time");
    // Without UMedia there's nothing to choose: mpv's built-in Dolby Vision mode plays it, no question, no download.
    if (Libre.ENABLED || !commandOnPath("umedia")) return false;
    if ("UMedia".equals(mode)) return true;
    if (!"Ask each time".equals(mode)) return false;
    JCheckBox remember = new JCheckBox(I18n.t("Remember my choice"));
    remember.setOpaque(false);
    String msg = I18n.t("Both play inside CosmiStream: UMedia's engine (Dolby Vision profiles 5, 7 and 8, frame-by-frame tone mapping) or mpv's Dolby Vision mode.");
    int pick = Dialogs.ask(frame, Dialogs.Kind.QUESTION, "This is a Dolby Vision / HDR10+ stream", new Object[]{msg, remember},
        "Play with mpv", "Play in UMedia");
    boolean umedia = pick == 1;
    if (pick >= 0 && remember.isSelected()) {
      prefs.setProperty("player.dvPlayer", umedia ? "UMedia" : "Built-in player");
      savePrefs();
    }
    return umedia;
  }

  /** True when {@code name} is an executable on PATH (inside the Flatpak: assume the host has it). */
  static boolean commandOnPath(String name) {
    if (System.getenv("FLATPAK_ID") != null) return true;
    return Platform.which(name) != null;
  }

  static boolean isDolbyVisionOrHdr10Plus(String text) {
    return text != null && DV_OR_HDR10P.matcher(text).find();
  }

  /**
   * The next {@link #playInApp} is a Dolby Vision / HDR10+ stream (set where the stream row is picked). With
   * Settings → Player → "Dolby Vision & HDR10+ player" = UMedia, such streams open in UMedia instead of mpv / VLC.
   */
  private boolean playingIsDv;
  /** For a Dolby Vision / HDR10+ stream: embed UMedia (true) or mpv in Dolby Vision mode (false); see playInApp. */
  private boolean playingDvUMedia;

  /**
   * Hands the stream to the external player chosen in Settings -> Player. No shell is involved (arguments are passed
   * as a list). A torrent stream stays open until the player exits. Inside the Flatpak the player runs on the host.
   */
  private void playExternal(String title, PlayerOverlay.Source source, TorrentStreamer.Stream torrent) {
    playExternal(title, source, torrent, null, prefs.getProperty("player.external", "mpv"));
  }

  /**
   * As above with a playback context and an explicit player. mpv and UMedia (an mpv fork) get a private JSON-IPC
   * socket so the position is read while they play: resume, Continue watching and watched marks keep working.
   */
  private void playExternal(String title, PlayerOverlay.Source source, TorrentStreamer.Stream torrent,
                            PlayerOverlay.Context ctx, String which) {
    jellyfin.music().stop();
    radio.pauseForVideo();
    if (activePlayer != null) {
      activePlayer.stop();
      activePlayer = null;
    }
    PlayerOverlay.stopMpv();
    String url = source.url();
    List<String> cmd = new ArrayList<>();
    Path ipcSocket = null;
    Path headers = null;
    switch (which) {
      case "VLC" -> {
        cmd.add("vlc");
        cmd.add("--meta-title=" + title);
        String slang = PlayerOverlay.subtitleLanguageCodes(prefs);
        if (!slang.isEmpty()) cmd.add("--sub-language=" + slang); // the file's own subtitles in a preferred language
        if (source.start() > 0.5) cmd.add("--start-time=" + (long) source.start());
        cmd.add(url);
      }
      case "Celluloid" -> { cmd.add("celluloid"); cmd.add(url); }
      case "Haruna" -> { cmd.add("haruna"); cmd.add(url); }
      case "Custom command" -> {
        List<String> parts = splitCommand(prefs.getProperty("player.externalCmd", ""));
        if (parts.isEmpty()) {
          if (torrent != null) torrent.close();
          showError("No external player command is set.\n\nSet one in Settings \u2192 Player \u2192 Command.");
          return;
        }
        boolean hasUrl = false;
        for (String p : parts) {
          if (p.contains("{url}")) hasUrl = true;
          cmd.add(p.replace("{url}", url).replace("{title}", title));
        }
        if (!hasUrl) cmd.add(url);
      }
      default -> { // mpv / UMedia (mpv fork): title, start position, external subtitles and auth headers
        cmd.add("UMedia".equals(which) ? "umedia" : "mpv");
        cmd.add("--force-media-title=" + title);
        ipcSocket = ctx == null ? null : externalIpcSocket();
        if (ipcSocket != null) cmd.add("--input-ipc-server=" + ipcSocket);
        if (source.start() > 0.5) cmd.add(String.format(Locale.ROOT, "--start=%.3f", source.start()));
        for (PlayerOverlay.ExternalSub sub : source.subs()) if (sub.url() != null) cmd.add("--sub-file=" + sub.url());
        // Settings → Subtitles: the same look and languages as in the built-in player.
        for (Map.Entry<String, String> o : PlayerOverlay.subtitleStyle(prefs).entrySet()) cmd.add("--" + o.getKey() + "=" + o.getValue());
        String slang = PlayerOverlay.subtitleLanguageCodes(prefs);
        if (!slang.isEmpty()) cmd.add("--slang=" + slang);
        // Cookies and tokens: every local user can read a command line, so these go in an owner-only file.
        headers = externalHeaderFile(source.props());
        if (headers != null) cmd.add("--include=" + headers);
        cmd.add(url);
      }
    }
    if (System.getenv("FLATPAK_ID") != null) { // the player is installed on the host, not in our sandbox
      cmd.add(0, "--host");
      cmd.add(0, "flatpak-spawn");
    }
    String program = cmd.get(System.getenv("FLATPAK_ID") != null ? 2 : 0);
    Process proc;
    try {
      proc = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    } catch (IOException ex) {
      if (torrent != null) torrent.close();
      if (headers != null) headers.toFile().delete();
      showError("Couldn't start the external player \u201C" + program + "\u201D:\n" + ex.getMessage()
          + "\n\nInstall it, or pick another player in Settings \u2192 Player.");
      return;
    }
    toast("Playing \u201C" + title + "\u201D in " + ("Custom command".equals(which) ? program : which), null, null);
    if (ctx != null) ctx.onLoaded(source);
    Path sock = ipcSocket;
    Path headerFile = headers;
    double[] last = {Double.NaN, Double.NaN}; // position, duration (from IPC)
    if (sock != null) {
      Thread poll = new Thread(() -> {
        while (proc.isAlive()) {
          try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
          double p = mpvIpcNumber(sock, "time-pos"), d = mpvIpcNumber(sock, "duration");
          if (!Double.isNaN(p)) last[0] = p;
          if (!Double.isNaN(d)) last[1] = d;
          if (!Double.isNaN(p) && ctx != null) ctx.onProgress(p, false, "TimeUpdate");
        }
      }, "cosmistream-external-ipc");
      poll.setDaemon(true);
      poll.start();
    }
    if (torrent != null || ctx != null || headerFile != null) {
      Thread t = new Thread(() -> {
        try {
          proc.waitFor();
        } catch (InterruptedException ignored) {
          Thread.currentThread().interrupt();
        } finally {
          if (torrent != null) torrent.close();
          if (headerFile != null) headerFile.toFile().delete();
          if (sock != null) {
            try { Files.deleteIfExists(sock); } catch (IOException ignored) {}
          }
          if (ctx != null && !Double.isNaN(last[0])) {
            double pos = last[0], dur = Double.isNaN(last[1]) ? 0 : last[1];
            SwingUtilities.invokeLater(() -> ctx.onStop(pos, dur, dur > 0 && pos / dur > 0.95));
          }
        }
      }, "cosmistream-external-player");
      t.setDaemon(true);
      t.start();
    }
  }

  /**
   * A fresh socket path for an external mpv / UMedia, in an owner-only folder; null on Windows (mpv uses named
   * pipes there). Inside the Flatpak it lives in the app's runtime dir, which the host player can reach.
   */
  private static Path externalIpcSocket() {
    if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return null;
    try {
      return externalRunDir().resolve("ext-" + Long.toHexString(System.nanoTime()) + ".sock");
    } catch (IOException | RuntimeException ex) {
      return null;
    }
  }

  /** An owner-only folder for what an external player reads or serves; inside the Flatpak the host can reach it. */
  private static Path externalRunDir() throws IOException {
    String flatpak = System.getenv("FLATPAK_ID");
    String runtime = System.getenv("XDG_RUNTIME_DIR");
    Path dir = flatpak != null && runtime != null ? Paths.get(runtime, "app", flatpak)
        : runtime != null ? Paths.get(runtime, "cosmistream") : CONFIG_DIR.resolve("run");
    Files.createDirectories(dir);
    SecureFiles.ownerOnlyDir(dir);
    return dir;
  }

  /**
   * An mpv config file (0600) with the stream's HTTP headers, for {@code --include}; null when there are none or it
   * couldn't be written. The caller deletes it when the player exits.
   */
  static Path externalHeaderFile(Map<String, String> props) {
    StringBuilder conf = new StringBuilder();
    for (String k : List.of("http-header-fields", "user-agent", "referrer")) {
      String v = props.get(k);
      // %n%value: mpv takes the next n bytes as they are, so quotes, '#' and line breaks can't end the value.
      if (v != null && !v.isBlank()) {
        conf.append(k).append("=%").append(v.getBytes(StandardCharsets.UTF_8).length).append('%').append(v).append('\n');
      }
    }
    if (conf.length() == 0) return null;
    try {
      Path f = externalRunDir().resolve("ext-" + Long.toHexString(System.nanoTime()) + ".conf");
      SecureFiles.writeString(f, conf.toString());
      f.toFile().deleteOnExit();
      return f;
    } catch (IOException | RuntimeException ex) {
      System.err.println("Could not pass the stream's headers to the player: " + ex.getMessage());
      return null;
    }
  }

  /** One numeric property from mpv's JSON IPC (NaN when unavailable). */
  static double mpvIpcNumber(Path sock, String property) {
    if (!Files.exists(sock)) return Double.NaN;
    try (java.nio.channels.SocketChannel ch = java.nio.channels.SocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
      ch.connect(java.net.UnixDomainSocketAddress.of(sock));
      ch.write(java.nio.ByteBuffer.wrap(("{\"command\":[\"get_property\",\"" + property + "\"],\"request_id\":7}\n")
          .getBytes(StandardCharsets.UTF_8)));
      java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4096);
      StringBuilder sb = new StringBuilder();
      long until = System.currentTimeMillis() + 1500;
      ch.configureBlocking(true);
      while (System.currentTimeMillis() < until) {
        buf.clear();
        int n = ch.read(buf);
        if (n <= 0) break;
        sb.append(new String(buf.array(), 0, n, StandardCharsets.UTF_8));
        java.util.regex.Matcher m = java.util.regex.Pattern
            .compile("\\{[^{}]*\"request_id\"\\s*:\\s*7[^{}]*\\}").matcher(sb);
        if (m.find()) {
          java.util.regex.Matcher v = java.util.regex.Pattern.compile("\"data\"\\s*:\\s*(-?[0-9.eE+]+)").matcher(m.group());
          return v.find() ? Double.parseDouble(v.group(1)) : Double.NaN;
        }
      }
    } catch (IOException | RuntimeException ignored) {
      // player gone / not ready yet
    }
    return Double.NaN;
  }

  /** Splits a command line on spaces, honouring "double" and 'single' quotes (no shell, no expansion). */
  static List<String> splitCommand(String line) {
    List<String> out = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    char quote = 0;
    boolean any = false;
    for (char c : line.toCharArray()) {
      if (quote != 0) {
        if (c == quote) quote = 0;
        else cur.append(c);
      } else if (c == '"' || c == '\'') {
        quote = c;
        any = true;
      } else if (Character.isWhitespace(c)) {
        if (any || cur.length() > 0) out.add(cur.toString());
        cur.setLength(0);
        any = false;
      } else {
        cur.append(c);
      }
    }
    if (any || cur.length() > 0) out.add(cur.toString());
    return out;
  }

  /**
   * Opens the embedded player screen for {@code url}. {@code torrent} (may be null) is the torrent stream
   * behind the URL: the player shows its peer stats and closes it when playback ends. Back returns to the
   * page that was showing before.
   */
  private void playInApp(String title, String subtitle, String url, TorrentStreamer.Stream torrent) {
    playInApp(title, subtitle, PlayerOverlay.Source.of(url), torrent, null);
  }

  /**
   * As above with a full {@link PlayerOverlay.Source} (per-playback mpv properties such as auth headers, external
   * subtitles, start position) and an optional playback context (Jellyfin reporting, fallbacks, up next).
   */
  void playInApp(String title, String subtitle, PlayerOverlay.Source source, TorrentStreamer.Stream torrent,
                         PlayerOverlay.Context ctx) {
    String url = source == null ? null : source.url();
    // Kodi / CloudStream links can be magnets: stream them through the torrent engine, not mpv.
    StremioAddons.Stream magnet = torrent == null ? magnetStream(url, source == null ? null : source.label(), title) : null;
    if (magnet != null) {
      playTorrent(title, magnet, ctx);
      return;
    }
    // A local file (a recording, a download) by its path: also C:\\… on Windows.
    boolean localFile = url != null && !url.isBlank() && !url.contains("://") && new java.io.File(url).isFile();
    if (url == null || url.isBlank() || !(url.startsWith("http://") || url.startsWith("https://") || url.startsWith("/") || localFile)) {
      if (torrent != null) torrent.close();
      Dialogs.message(frame, Dialogs.Kind.WARNING, null, "There is no playable stream URL for \"" + title + "\".");
      return;
    }
    if (ctx != null && source.start() <= 0) {
      double resumeAt = ctx.resumePosition();
      if (resumeAt > 0) source = new PlayerOverlay.Source(source.url(), source.props(), source.subs(), resumeAt, source.label());
    }
    boolean dv = playingIsDv;
    boolean dvUMedia = playingDvUMedia;
    playingIsDv = false;
    playingDvUMedia = false;

    if ("external".equals(prefs.getProperty("player.engine", "mpv"))) {
      playExternal(title, source, torrent, ctx, prefs.getProperty("player.external", "mpv"));
      return;
    }
    jellyfin.music().stop();
    radio.pauseForVideo();
    Container previous = frame.getContentPane();
    if (activePlayer != null) {
      activePlayer.stop();
      if (previous == activePlayer) previous = playerReturn;
      activePlayer = null;
    }
    PlayerOverlay.stopMpv();
    Container back = previous;
    playerReturn = back;
    PlayerOverlay[] self = new PlayerOverlay[1];
    self[0] = new PlayerOverlay(frame, prefs, title, subtitle, source, torrent, ctx, () -> {
      if (activePlayer != self[0]) return; // a newer playback already replaced this one
      activePlayer = null;
      SwingUtilities.invokeLater(this::openPendingLaunchFiles); // a link that arrived during playback
      if (back != null) {
        frame.setContentPane(back);
        frame.revalidate();
        frame.repaint();
      } else {
        showShell();
      }
    });
    if (dv) self[0].useDolbyVision(dvUMedia); // in-app Dolby Vision / HDR10+ (mpv gpu-next or embedded UMedia)
    activePlayer = self[0];
    Artwork.playerOpened();
    PosterLayers.clear();
    frame.setContentPane(activePlayer);
    frame.revalidate();
    frame.repaint();
    activePlayer.start();
  }

  // =========================================================================
  // 5. DISCOVER / LIBRARY / CALENDAR / IPTV / ADD-ONS
  // =========================================================================

  JPanel pageRoot() {
    JPanel root = new JPanel(new BorderLayout(0, 20));
    root.setOpaque(false);
    root.setBorder(Theme.pad(TOP_INSET + 4, SIDE_PAD, 0, SIDE_PAD));
    return root;
  }

  private JComponent posterGrid(List<MediaCatalog.MediaCard> items, String emptyText) {
    return Theme.modernScroll(posterGridPanel(items, emptyText), false);
  }

  /** The poster grid itself, for placing inside another scrolling column. */
  private Theme.WrapGrid posterGridPanel(List<MediaCatalog.MediaCard> items, String emptyText) {
    Theme.WrapGrid grid = new Theme.WrapGrid(168, 304, 18);
    grid.setBorder(Theme.pad(0, 0, 40, 4));
    for (MediaCatalog.MediaCard item : items) {
      grid.add(buildPosterCard(item));
    }
    if (items.isEmpty()) {
      JLabel empty = new JLabel(emptyText);
      empty.setFont(Theme.font(Font.PLAIN, 15f));
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setBorder(Theme.pad(24, 4, 0, 0));
      grid.add(empty);
    }
    return grid;
  }

  private static final String[] SORT_OPTIONS = {"Recent", "Title", "Rating", "Year"};

  /** Segmented control: one rounded track, the selected segment tinted with the accent. */
  JComponent segmented(String[] options, String selected, java.util.function.Consumer<String> onPick) {
    Theme.RoundedPanel track = new Theme.RoundedPanel(999, Theme.SURFACE);
    track.setLayout(new FlowLayout(FlowLayout.LEFT, 0, 0));
    track.setBorder(Theme.pad(4, 4, 4, 4));
    for (String opt : options) {
      boolean sel = opt.equals(selected);
      JLabel seg = new JLabel(Theme.plain(opt), SwingConstants.CENTER) {
        @Override protected void paintComponent(Graphics g) {
          if (sel) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.enableAA(g2);
            g2.setColor(Theme.alpha(Theme.GOLD, 52));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.dispose();
          }
          super.paintComponent(g);
        }
      };
      seg.setFont(Theme.font(Font.BOLD, 13f));
      seg.setForeground(sel ? Theme.GOLD : Theme.TEXT_MUTED);
      seg.setBorder(Theme.pad(8, 20, 8, 20));
      seg.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      seg.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { if (!sel) seg.setForeground(Theme.TEXT); }
        @Override public void mouseExited(MouseEvent e) { if (!sel) seg.setForeground(Theme.TEXT_MUTED); }
        @Override public void mouseClicked(MouseEvent e) { if (!sel) onPick.accept(opt); }
      });
      track.add(seg);
    }
    return track;
  }

  /** Compact popup button "Label: Value v". */
  private JComponent popupButton(String prefix, String[] options, String selected, java.util.function.Consumer<String> onPick) {
    JLabel l = new JLabel("<html><span style='color:" + Theme.toHex(Theme.TEXT_MUTED) + "'>" + escapeHtml(prefix) + "</span>&nbsp;" + escapeHtml(selected) + "</html>");
    l.setFont(Theme.font(Font.BOLD, 13f));
    l.setForeground(Theme.TEXT);
    l.setIcon(Theme.icon(Theme.Icon.CHEVRON_DOWN, 14, Theme.TEXT_MUTED));
    l.setHorizontalTextPosition(SwingConstants.LEFT);
    l.setIconTextGap(10);
    Theme.RoundedPanel wrap = new Theme.RoundedPanel(999, Theme.SURFACE);
    wrap.setLayout(new BorderLayout());
    wrap.setBorder(Theme.pad(10, 18, 10, 16));
    wrap.add(l, BorderLayout.CENTER);
    wrap.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    wrap.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { wrap.setColors(Theme.SURFACE_ALT, null, null); }
      @Override public void mouseExited(MouseEvent e) { wrap.setColors(Theme.SURFACE, null, null); }
      @Override public void mouseClicked(MouseEvent e) { showChoicePopup(wrap, options, selected, wrap.getWidth(), false, onPick); }
    });
    return wrap;
  }

  /** On/off filter chip with an icon; on = accent tint + check. */
  private JComponent toggleChip(String label, boolean on, java.util.function.Consumer<Boolean> onToggle) {
    return toggleChip(label, on, Theme.Icon.EYE, onToggle);
  }

  /** The formats passthrough is used for, one chip each (their names are brands: not translated). */
  private JPanel passthroughFormats() {
    String[] names = {"Dolby Digital", "Dolby Digital Plus / Atmos", "DTS", "DTS-HD", "TrueHD / Atmos"};
    JPanel row = new JPanel(new GridLayout(0, 2, Theme.s(8), Theme.s(8)));
    row.setOpaque(false);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setBorder(Theme.pad(0, 20, 15, 18));
    Runnable[] fill = new Runnable[1];
    fill[0] = () -> {
      row.removeAll();
      Set<String> chosen = new java.util.LinkedHashSet<>(List.of(
          prefs.getProperty("player.passthrough.codecs", PlayerOverlay.SPDIF_DEFAULT).split(",")));
      for (int i = 0; i < names.length; i++) {
        String codec = PlayerOverlay.SPDIF_CODECS[i];
        row.add(toggleChip(names[i], chosen.contains(codec), Theme.Icon.PLUS, on -> {
          if (on) chosen.add(codec); else chosen.remove(codec);
          prefs.setProperty("player.passthrough.codecs", String.join(",", chosen));
          PlayerOverlay.passthroughRefused = false;
          savePrefs();
          fill[0].run();
        }));
      }
      row.revalidate();
      row.repaint();
    };
    fill[0].run();
    return row;
  }

  private static final String PASSTHROUGH_HELP = "Sends the compressed audio to your receiver or soundbar, which must support the format. "
      + "Volume doesn't apply to it, and other playback speeds decode it instead. On Linux, also enable the formats "
      + "on the PipeWire / PulseAudio output. (mpv only)";

  private JComponent toggleChip(String label, boolean on, Theme.Icon off, java.util.function.Consumer<Boolean> onToggle) {
    // On a card (the passthrough formats) an unselected chip needs the lighter surface to be seen.
    Color idle = off == Theme.Icon.PLUS ? Theme.SURFACE_ALT : Theme.SURFACE;
    Color hover = off == Theme.Icon.PLUS ? Theme.blend(Theme.SURFACE_ALT, Theme.TEXT, 0.07f) : Theme.SURFACE_ALT;
    Theme.RoundedPanel chip = new Theme.RoundedPanel(999, on ? Theme.alpha(Theme.GOLD, 52) : idle);
    chip.setLayout(new BorderLayout());
    chip.setBorder(Theme.pad(10, 16, 10, 18));
    JLabel l = new JLabel(Theme.plain(label));
    l.setFont(Theme.font(Font.BOLD, 13f));
    l.setForeground(on ? Theme.GOLD : Theme.TEXT);
    l.setIcon(Theme.icon(on ? Theme.Icon.CHECK : off, 15, on ? Theme.GOLD : Theme.TEXT_MUTED));
    l.setIconTextGap(8);
    chip.add(l, BorderLayout.CENTER);
    chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    chip.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { if (!on) chip.setColors(hover, null, null); }
      @Override public void mouseExited(MouseEvent e) { if (!on) chip.setColors(idle, null, null); }
      @Override public void mouseClicked(MouseEvent e) { onToggle.accept(!on); }
    });
    return chip;
  }

  private static boolean matchesType(MediaCatalog.MediaCard item, String type) {
    // Filmed stage productions (NT Live, MET Opera, Great Performances…) are Theater, not Movies / Series.
    if ("Movies".equals(type)) return "Movie".equalsIgnoreCase(item.type()) && !TheaterUi.isStageProduction(item.title());
    if ("Series".equals(type)) return "Series".equalsIgnoreCase(item.type()) && !TheaterUi.isStageProduction(item.title());
    return true;
  }

  /** Recent = most recently added first (insertion order reversed); others by title / rating / year. */
  private static void sortItems(List<MediaCatalog.MediaCard> items, String sort, List<String> recentOrder) {
    switch (sort) {
      case "Title" -> items.sort(Comparator.comparing((MediaCatalog.MediaCard c) -> LocalTitles.of(c), String.CASE_INSENSITIVE_ORDER));
      case "Rating" -> items.sort(Comparator.comparing(MediaCatalog.MediaCard::rating).reversed());
      case "Year" -> items.sort(Comparator.comparingInt(MediaCatalog.MediaCard::year).reversed());
      default -> {
        if (recentOrder != null) items.sort(Comparator.comparingInt((MediaCatalog.MediaCard c) -> recentOrder.indexOf(c.id())).reversed());
      }
    }
  }

  private JPanel filterBar() {
    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    bar.setOpaque(false);
    bar.setAlignmentX(Component.LEFT_ALIGNMENT);
    bar.setBorder(Theme.pad(0, -10, 0, 0));
    return bar;
  }

  private JComponent buildDiscoverPage() {
    JPanel root = pageRoot();

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    if (!searchQuery.isEmpty()) {
      JLabel res = new JLabel("Results for \"" + searchQuery + "\"");
      res.setFont(Theme.font(Font.BOLD, 22f));
      res.setForeground(Theme.TEXT);
      res.setAlignmentX(Component.LEFT_ALIGNMENT);
      top.add(res);
      top.add(Box.createVerticalStrut(14));
    }

    JComponent fromJellyfin = jellyfin.searchSection(searchQuery);
    if (fromJellyfin != null) top.add(fromJellyfin);

    JPanel bar = filterBar();
    bar.add(segmented(new String[]{"All", "Movies", "Series", "Documentaries", "Theater", "Cartoons", "Videos"}, discoverType,
        v -> { discoverType = v; rebuildDiscoverPage(); }));
    // Documentaries / Cartoons: that site's own search (or newest titles), not the Cinemeta catalog.
    if ("Theater".equals(discoverType)) {
      top.add(bar);
      root.add(top, BorderLayout.NORTH);
      root.add(theater.searchTab(searchQuery), BorderLayout.CENTER);
      return root;
    }
    if ("Videos".equals(discoverType)) {
      top.add(bar);
      root.add(top, BorderLayout.NORTH);
      root.add(TheaterUi.searchGrid(this, searchQuery), BorderLayout.CENTER);
      return root;
    }
    if ("Documentaries".equals(discoverType) || "Cartoons".equals(discoverType)) {
      top.add(bar);
      root.add(top, BorderLayout.NORTH);
      root.add(("Documentaries".equals(discoverType) ? documentaries : cartoons).searchGrid(searchQuery), BorderLayout.CENTER);
      return root;
    }
    List<String> genreOpts = new ArrayList<>(List.of("All"));
    genreOpts.addAll(Cinemeta.GENRE_OPTIONS);
    bar.add(popupButton("Genre:", genreOpts.toArray(new String[0]), discoverFilter,
        v -> { discoverFilter = v; rebuildDiscoverPage(); }));
    bar.add(popupButton("Sort:", SORT_OPTIONS, discoverSort, v -> { discoverSort = v; rebuildDiscoverPage(); }));
    bar.add(toggleChip("Hide watched", discoverHideWatched, on -> { discoverHideWatched = on; rebuildDiscoverPage(); }));
    top.add(bar);

    String q = searchQuery.toLowerCase();
    List<MediaCatalog.MediaCard> items = new ArrayList<>();
    List<MediaCatalog.MediaCard> pool = new ArrayList<>(MediaCatalog.CATALOG);
    Set<String> poolIds = new java.util.HashSet<>();
    for (MediaCatalog.MediaCard c : pool) poolIds.add(c.id());
    // A genre filter also pulls that genre's own Cinemeta catalogs, so it isn't limited to the overall top list.
    Set<String> genreHits = new java.util.HashSet<>();
    if (!"All".equals(discoverFilter)) {
      String g = discoverFilter;
      List<MediaCatalog.MediaCard> byGenre = genreCatalogs.get(g);
      if (byGenre != null) {
        for (MediaCatalog.MediaCard c : byGenre) {
          genreHits.add(c.id());
          if (poolIds.add(c.id())) pool.add(c);
        }
      } else if (genreLoading.add(g)) {
        Thread gt = new Thread(() -> {
          List<MediaCatalog.MediaCard> found = new ArrayList<>();
          for (String type : List.of("movie", "series")) {
            try {
              found.addAll(Cinemeta.genreCatalog(type, g));
            } catch (IOException | RuntimeException ignored) {
              // offline: the filter still works on the titles already known
            }
          }
          SwingUtilities.invokeLater(() -> {
            genreLoading.remove(g);
            if (!found.isEmpty()) genreCatalogs.put(g, List.copyOf(found));
            if (g.equals(discoverFilter) && "Discover".equals(activePage)) rebuildDiscoverPage();
          });
        }, "cosmistream-genre-catalog");
        gt.setDaemon(true);
        gt.start();
      }
    }
    // Remote search hits match by title on Cinemeta's side, so they skip the local text filter.
    Set<String> remoteHits = new java.util.HashSet<>();
    if (!searchQuery.isEmpty() && searchQuery.equals(searchResultsFor)) {
      for (MediaCatalog.MediaCard c : searchResults) {
        remoteHits.add(c.id());
        if (poolIds.add(c.id())) pool.add(c);
      }
    }
    for (MediaCatalog.MediaCard item : pool) {
      // Any of the title's genres (Cinemeta lists them alphabetically, so the first alone misses most).
      boolean matchesGenre = "All".equals(discoverFilter) || genreHits.contains(item.id()) || item.genre().equalsIgnoreCase(discoverFilter)
          || MediaCatalog.GENRES.getOrDefault(item.id(), List.of()).stream().anyMatch(g -> g.equalsIgnoreCase(discoverFilter));
      boolean matchesQuery = q.isEmpty()
          || remoteHits.contains(item.id())
          || item.title().toLowerCase().contains(q)
          || LocalTitles.of(item).toLowerCase().contains(q)
          || item.genre().toLowerCase().contains(q)
          || item.synopsis().toLowerCase().contains(q);
      if (discoverHideWatched && watchedIds.contains(item.id())) continue;
      if (matchesType(item, discoverType) && matchesGenre && matchesQuery) items.add(item);
    }
    List<String> catalogOrder = new ArrayList<>();
    for (MediaCatalog.MediaCard c : pool) catalogOrder.add(0, c.id());
    sortItems(items, discoverSort, catalogOrder);

    // "All" search results also show what IHavenoTV / SuperCartoons have for the query (strips stay hidden if nothing).
    root.add(top, BorderLayout.NORTH);
    String emptyText = searchQuery.isEmpty() ? "No titles match these filters." : "No titles match \"" + searchQuery + "\".";
    if ("All".equals(discoverType) && !searchQuery.isBlank()) {
      // The strips and the results scroll together (in the header they pushed the results off the page).
      Theme.ScrollColumn col = new Theme.ScrollColumn();
      col.add(documentaries.searchStrip(searchQuery, () -> { discoverType = "Documentaries"; rebuildDiscoverPage(); }));
      col.add(cartoons.searchStrip(searchQuery, () -> { discoverType = "Cartoons"; rebuildDiscoverPage(); }));
      col.add(theater.searchStripTheater(searchQuery, () -> { discoverType = "Theater"; rebuildDiscoverPage(); }));
      col.add(TheaterUi.searchStrip(this, searchQuery, () -> { discoverType = "Videos"; rebuildDiscoverPage(); }));
      Theme.WrapGrid grid = posterGridPanel(items, emptyText);
      grid.setAlignmentX(Component.LEFT_ALIGNMENT);
      col.add(grid);
      col.addComponentListener(new java.awt.event.ComponentAdapter() {
        @Override public void componentResized(java.awt.event.ComponentEvent e) { grid.revalidate(); }
      });
      root.add(Theme.modernScroll(col, false), BorderLayout.CENTER);
      return root;
    }
    root.add(posterGrid(items, emptyText), BorderLayout.CENTER);
    return root;
  }

  private JComponent buildLibraryPage() {
    JPanel root = pageRoot();

    JPanel bar = filterBar();
    bar.add(popupButton("Type:", new String[]{"All", "Movies", "Series", "Documentaries", "Theater", "Cartoons", "Downloaded"}, libraryTypeFilter,
        v -> { libraryTypeFilter = v; navigateTo("Library"); }));
    if ("Theater".equals(libraryTypeFilter)) {
      JPanel north = new JPanel();
      north.setOpaque(false);
      north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
      north.add(jellyfin.librarySection());
      north.add(bar);
      root.add(north, BorderLayout.NORTH);
      root.add(theaterLibraryView(), BorderLayout.CENTER);
      return root;
    }
    if ("Documentaries".equals(libraryTypeFilter) || "Cartoons".equals(libraryTypeFilter)) {
      JPanel north = new JPanel();
      north.setOpaque(false);
      north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
      north.add(jellyfin.librarySection());
      north.add(bar);
      root.add(north, BorderLayout.NORTH);
      root.add(freeSiteLibraryView("Documentaries".equals(libraryTypeFilter)), BorderLayout.CENTER);
      return root;
    }
    if ("Downloaded".equals(libraryTypeFilter)) {
      JPanel north = new JPanel();
      north.setOpaque(false);
      north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
      north.add(jellyfin.librarySection());
      north.add(bar);
      root.add(north, BorderLayout.NORTH);
      root.add(downloadsUi.libraryGrid(profile), BorderLayout.CENTER);
      return root;
    }
    bar.add(segmented(LIBRARY_STATUSES, libraryStatus, v -> { libraryStatus = v; navigateTo("Library"); }));
    bar.add(popupButton("Sort:", SORT_OPTIONS, librarySort, v -> { librarySort = v; navigateTo("Library"); }));
    // New releases needs each series' episode list; the Calendar loader fetches missing ones and refreshes us.
    if ("New releases".equals(libraryStatus)) ensureCalendarMetas();

    // Unified watch history (Trakt + alternative trackers + local watchedIds) so ALL history shows in Library
    // without polluting libraryIds (which syncs two-way with Watchlist).
    Map<String, Trakt.HistoryEntry> historyMap = allHistoryEntries();
    seedHistoryCards(new ArrayList<>(historyMap.values()));

    LinkedHashSet<String> candidateIds = new LinkedHashSet<>();
    if ("History".equals(libraryStatus)) {
      candidateIds.addAll(historyMap.keySet());
    } else if ("Not watched".equals(libraryStatus)) {
      candidateIds.addAll(libraryIds);
    } else {
      // All, Watched, New releases: show both saved Library AND full watch history
      candidateIds.addAll(libraryIds);
      candidateIds.addAll(historyMap.keySet());
    }

    List<MediaCatalog.MediaCard> items = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    for (String id : candidateIds) {
      MediaCatalog.MediaCard item = MediaCatalog.byId(id);
      if (item == null) {
        if (id.matches("tt\\d+") && libraryLookups.add(id)) missing.add(id);
        continue;
      }
      if (!matchesType(item, libraryTypeFilter)) continue;
      if (!matchesLibraryStatus(item, libraryStatus, historyMap)) continue;
      items.add(item);
    }
    if ("Recent".equals(librarySort) && ("History".equals(libraryStatus) || "Watched".equals(libraryStatus) || !historyMap.isEmpty())) {
      Map<String, Integer> libOrder = new java.util.HashMap<>();
      for (String id : libraryIds) libOrder.put(id, libOrder.size());
      items.sort((a, b) -> {
        Trakt.HistoryEntry ha = historyMap.get(a.id());
        Trakt.HistoryEntry hb = historyMap.get(b.id());
        long ta = ha != null ? ha.lastWatchedAt() : 0L;
        long tb = hb != null ? hb.lastWatchedAt() : 0L;
        if (ta != tb) return Long.compare(tb, ta);
        return Integer.compare(libOrder.getOrDefault(b.id(), -1), libOrder.getOrDefault(a.id(), -1));
      });
    } else {
      sortItems(items, librarySort, new ArrayList<>(libraryIds));
    }
    if (!missing.isEmpty()) {
      List<String> batch = missing.size() > 25 ? new ArrayList<>(missing.subList(0, 25)) : missing;
      Thread t = new Thread(() -> {
        boolean any = false;
        int doneCount = 0;
        for (String id : batch) {
          try {
            Cinemeta.Meta meta = Cinemeta.metaAnyType(id);
            MediaCatalog.META.put(id, meta);
            any = true;
            doneCount++;
            if (doneCount % 8 == 0) {
              SwingUtilities.invokeLater(() -> { if ("Library".equals(activePage) && detailsItemId == null && !customPage) navigateTo("Library"); });
            }
          } catch (IOException | RuntimeException ignored) {}
        }
        if (any) SwingUtilities.invokeLater(() -> { if ("Library".equals(activePage) && detailsItemId == null && !customPage) navigateTo("Library"); });
      }, "cosmistream-library-meta");
      t.setDaemon(true);
      t.start();
    }

    JPanel north = new JPanel();
    north.setOpaque(false);
    north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
    north.add(jellyfin.librarySection());
    north.add(bar);
    root.add(north, BorderLayout.NORTH);
    String empty = switch (libraryStatus) {
      case "History" -> "No watch history yet. Sign in to Trakt or configure trackers in Settings, or mark titles watched.";
      case "Watched" -> "No watched titles yet.";
      case "Not watched" -> "You've watched everything in your saved Library.";
      case "New releases" -> "No new releases in your Library (episodes from the last "
          + NEW_RELEASE_DAYS + " days, movies from this or last year).";
      default -> "Nothing here yet for " + profile + ". Add titles with the + button or sync Trakt / trackers.";
    };
    root.add(posterGrid(items, empty), BorderLayout.CENTER);
    return root;
  }

  /** Titles whose genres were asked of Cinemeta for the Documentaries / Cartoons Library views (once per run). */
  private final Set<String> genreLookups = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

  /**
   * Library → Documentaries / Cartoons: every saved or watched title (Library, Trakt / tracker history, local
   * watched marks, however it was played — torrents included) whose Cinemeta genres include Documentary /
   * Animation, then the IHavenoTV / SuperCartoons entries. Titles whose genres aren't known yet are looked up in
   * the background and the page refreshes as they arrive.
   */
  private JComponent freeSiteLibraryView(boolean docs) {
    String genre = docs ? "Documentary" : "Animation";
    LinkedHashSet<String> ids = new LinkedHashSet<>(libraryIds);
    Map<String, Trakt.HistoryEntry> history = allHistoryEntries();
    seedHistoryCards(new ArrayList<>(history.values()));
    ids.addAll(history.keySet());
    ids.addAll(watchedIds);
    List<MediaCatalog.MediaCard> matches = new ArrayList<>();
    List<String> unknown = new ArrayList<>();
    for (String id : ids) {
      if (id == null || !id.matches("tt\\d+")) continue;
      Cinemeta.Meta meta = MediaCatalog.META.get(id);
      MediaCatalog.MediaCard card = meta != null ? meta.card() : MediaCatalog.byId(id);
      List<String> genres = MediaCatalog.GENRES.get(id);
      boolean known = genres != null || meta != null;
      boolean hit = (genres != null && genres.stream().anyMatch(g -> g.equalsIgnoreCase(genre)))
          || (card != null && card.genre() != null && card.genre().toLowerCase(Locale.ROOT).contains(genre.toLowerCase(Locale.ROOT)));
      // Animated documentaries (Prehistoric Planet, Walking with Dinosaurs) belong under Documentaries only.
      if (!docs && hit && genres != null && genres.stream().anyMatch(g -> g.equalsIgnoreCase("Documentary"))) hit = false;
      if (hit && card != null && TheaterUi.isStageProduction(card.title())) continue; // listed under Theater
      if (hit && card != null) matches.add(card);
      else if (!known && genreLookups.add(id)) unknown.add(id);
    }
    // Newest watched first, like the Library's "Recent" sort.
    matches.sort((a, b) -> {
      Trakt.HistoryEntry ha = history.get(a.id()), hb = history.get(b.id());
      return Long.compare(hb == null ? 0 : hb.lastWatchedAt(), ha == null ? 0 : ha.lastWatchedAt());
    });
    if (!unknown.isEmpty()) {
      List<String> batch = unknown.size() > 60 ? new ArrayList<>(unknown.subList(0, 60)) : unknown;
      Thread t = new Thread(() -> {
        int n = 0;
        for (String id : batch) {
          try {
            MediaCatalog.META.put(id, Cinemeta.metaAnyType(id));
          } catch (IOException | RuntimeException ignored) {
            // stays unknown; not asked again this run
          }
          if (++n % 10 == 0 || n == batch.size()) SwingUtilities.invokeLater(this::refreshLibraryPage);
        }
      }, "cosmistream-library-genres");
      t.setDaemon(true);
      t.start();
    }

    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(6, 0, 40, 0));
    List<Theme.WrapGrid> grids = new ArrayList<>();
    if (!matches.isEmpty()) {
      col.add(libraryHeading(I18n.t(docs ? "Documentaries in your Library & history" : "Animation in your Library & history")
          + "  ·  " + matches.size()));
      Theme.WrapGrid g = new Theme.WrapGrid(168, 304, 18);
      g.setBorder(Theme.pad(0, 0, 20, 4));
      g.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (MediaCatalog.MediaCard c : matches) g.add(buildPosterCard(c));
      col.add(g);
      grids.add(g);
    } else if (!unknown.isEmpty()) {
      col.add(libraryHeading(I18n.t("Checking your Library & history for genres…")));
    }
    Theme.WrapGrid site = (docs ? documentaries : cartoons).libraryCards();
    if (site != null) {
      col.add(libraryHeading(docs ? "IHavenoTV" : "SuperCartoons"));
      site.setAlignmentX(Component.LEFT_ALIGNMENT);
      col.add(site);
      grids.add(site);
    }
    if (matches.isEmpty() && site == null && unknown.isEmpty()) {
      JLabel none = new JLabel(I18n.t(docs
          ? "No documentaries yet. Watch one (any source) or right-click → Add to Library on the Documentaries page."
          : "No cartoons yet. Watch one (any source) or right-click → Add to Library on the Cartoons page."));
      none.setFont(Theme.font(Font.PLAIN, 14f));
      none.setForeground(Theme.TEXT_MUTED);
      none.setBorder(Theme.pad(24, 6, 0, 0));
      col.add(none);
    }
    // The grids size their rows from their width, which they only learn after the first layout.
    col.addComponentListener(new java.awt.event.ComponentAdapter() {
      @Override public void componentResized(java.awt.event.ComponentEvent e) {
        for (Theme.WrapGrid g : grids) g.revalidate();
      }
    });
    return Theme.modernScroll(col, false);
  }

  /**
   * Library → Theater: filmed stage productions you saved or watched however you played them (NT Live, MET Opera…,
   * recognised by their titles), then saved / played uploads from the Theater page.
   */
  private JComponent theaterLibraryView() {
    LinkedHashSet<String> ids = new LinkedHashSet<>(libraryIds);
    Map<String, Trakt.HistoryEntry> history = allHistoryEntries();
    seedHistoryCards(new ArrayList<>(history.values()));
    ids.addAll(history.keySet());
    ids.addAll(watchedIds);
    List<MediaCatalog.MediaCard> matches = new ArrayList<>();
    for (String id : ids) {
      Cinemeta.Meta meta = id == null ? null : MediaCatalog.META.get(id);
      MediaCatalog.MediaCard card = meta != null ? meta.card() : id == null ? null : MediaCatalog.byId(id);
      if (card != null && TheaterUi.isTheater(card.title())) matches.add(card);
    }
    // Uploads you played that are an IMDb title ("Great Performances — Macbeth (2010)") show as that title.
    java.util.Set<String> matchedIds = new java.util.HashSet<>();
    for (MediaCatalog.MediaCard c : matches) matchedIds.add(c.id());
    List<FreeSitesLibrary.Entry> uploadEntries = FreeSitesLibrary.of(freeSitesLibraryFile(), TheaterUi.LIBRARY_KIND);
    java.util.Set<String> resolvedUploads = new java.util.HashSet<>();
    List<WebVideos.Hit> pending = new ArrayList<>();
    for (FreeSitesLibrary.Entry e : uploadEntries) {
      WebVideos.Hit h = TheaterUi.toHit(e.item());
      MediaCatalog.MediaCard c = TheaterUi.cachedImdbFor(h);
      if (c == TheaterUi.UNKNOWN) {
        pending.add(h);
      } else if (c != null) {
        resolvedUploads.add(h.url());
        if (matchedIds.add(c.id())) matches.add(c);
      }
    }
    if (!pending.isEmpty()) {
      Thread t = new Thread(() -> {
        for (WebVideos.Hit h : pending) TheaterUi.imdbFor(h);
        SwingUtilities.invokeLater(this::refreshLibraryPage);
      }, "cosmistream-theater-match");
      t.setDaemon(true);
      t.start();
    }
    matches.sort((a, b) -> {
      Trakt.HistoryEntry ha = history.get(a.id()), hb = history.get(b.id());
      return Long.compare(hb == null ? 0 : hb.lastWatchedAt(), ha == null ? 0 : ha.lastWatchedAt());
    });
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(6, 0, 40, 0));
    List<Theme.WrapGrid> grids = new ArrayList<>();
    if (!matches.isEmpty()) {
      col.add(libraryHeading(I18n.t("Stage productions in your Library & history") + "  ·  " + matches.size()));
      Theme.WrapGrid g = new Theme.WrapGrid(168, 304, 18);
      g.setBorder(Theme.pad(0, 0, 20, 4));
      g.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (MediaCatalog.MediaCard c : matches) g.add(buildPosterCard(c));
      col.add(g);
      grids.add(g);
    }
    Theme.WrapGrid uploads = TheaterUi.libraryCards(this, resolvedUploads);
    if (uploads != null) {
      col.add(libraryHeading(I18n.t("Full-length uploads")));
      uploads.setAlignmentX(Component.LEFT_ALIGNMENT);
      col.add(uploads);
      grids.add(uploads);
    }
    if (grids.isEmpty()) {
      JLabel none = new JLabel(I18n.t("No plays yet. Watch a stage production (any source) or right-click → Add to Library on the Theater page."));
      none.setFont(Theme.font(Font.PLAIN, 14f));
      none.setForeground(Theme.TEXT_MUTED);
      none.setBorder(Theme.pad(24, 6, 0, 0));
      col.add(none);
    }
    col.addComponentListener(new java.awt.event.ComponentAdapter() {
      @Override public void componentResized(java.awt.event.ComponentEvent e) {
        for (Theme.WrapGrid g : grids) g.revalidate();
      }
    });
    return Theme.modernScroll(col, false);
  }

  private static JComponent libraryHeading(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.BOLD, 18f));
    l.setForeground(Theme.TEXT);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(10, 2, 10, 0));
    return l;
  }

  private static final String[] LIBRARY_STATUSES = {"All", "History", "Watched", "Not watched", "New releases"};
  /** An episode aired within this many days counts as a new release. */
  private static final int NEW_RELEASE_DAYS = 30;

  /** Unified watch history from Trakt + alternative trackers + local watchedIds, newest first. */
  private Map<String, Trakt.HistoryEntry> allHistoryEntries() {
    Map<String, Trakt.HistoryEntry> map = new LinkedHashMap<>();
    java.util.function.Consumer<Trakt.HistoryEntry> merge = h -> {
      if (h == null || h.imdbId() == null) return;
      Trakt.HistoryEntry prev = map.get(h.imdbId());
      if (prev == null) {
        map.put(h.imdbId(), h);
      } else {
        long at = Math.max(prev.lastWatchedAt(), h.lastWatchedAt());
        String title = !prev.title().equals(prev.imdbId()) ? prev.title() : h.title();
        int year = prev.year() > 0 ? prev.year() : h.year();
        int eps = Math.max(prev.watchedEpisodes(), h.watchedEpisodes());
        map.put(h.imdbId(), new Trakt.HistoryEntry(h.imdbId(), prev.series() || h.series(), title, year, at, eps));
      }
    };
    for (Trakt.HistoryEntry h : trakt.historyItems()) merge.accept(h);
    for (Trakt.HistoryEntry h : trackers.historyItems()) merge.accept(h);
    // Include locally watched movies and series from watchedIds
    Map<String, Integer> localSeriesEps = new LinkedHashMap<>();
    for (String k : watchedIds) {
      int colon = k.indexOf(':');
      if (colon > 0) {
        String showId = k.substring(0, colon);
        if (showId.matches("tt\\d+")) localSeriesEps.merge(showId, 1, Integer::sum);
      } else if (k.matches("tt\\d+")) {
        MediaCatalog.MediaCard c = MediaCatalog.byId(k);
        boolean series = c != null && "Series".equalsIgnoreCase(c.type());
        merge.accept(new Trakt.HistoryEntry(k, series, c != null ? c.title() : k, c != null ? c.year() : 0, 0L, 1));
      }
    }
    for (Map.Entry<String, Integer> e : localSeriesEps.entrySet()) {
      String id = e.getKey();
      MediaCatalog.MediaCard c = MediaCatalog.byId(id);
      merge.accept(new Trakt.HistoryEntry(id, true, c != null ? c.title() : id, c != null ? c.year() : 0, 0L, e.getValue()));
    }
    List<Trakt.HistoryEntry> sorted = new ArrayList<>(map.values());
    sorted.sort((a, b) -> Long.compare(b.lastWatchedAt(), a.lastWatchedAt()));
    Map<String, Trakt.HistoryEntry> ordered = new LinkedHashMap<>();
    for (Trakt.HistoryEntry h : sorted) ordered.put(h.imdbId(), h);
    return ordered;
  }

  private boolean matchesLibraryStatus(MediaCatalog.MediaCard item, String status, Map<String, Trakt.HistoryEntry> historyMap) {
    return switch (status) {
      case "History" -> historyMap.containsKey(item.id()) || isWatchedTitle(item) || watchedEpisodesCount(item.id()) > 0;
      case "Watched" -> isWatchedTitle(item) || historyMap.containsKey(item.id());
      case "Not watched" -> !isWatchedTitle(item) && watchedEpisodesCount(item.id()) == 0;
      case "New releases" -> hasNewRelease(item);
      default -> true;
    };
  }

  /** Same rule as the poster's watched badge: marked watched, or every known regular episode watched. */
  private boolean isWatchedTitle(MediaCatalog.MediaCard item) {
    if (watchedIds.contains(item.id())) return true;
    if (!"Series".equalsIgnoreCase(item.type())) return false;
    int watchedEps = watchedEpisodesCount(item.id());
    int totalEps = watchedEps > 0 ? totalEpisodesCount(item) : 0;
    return totalEps > 0 && watchedEps >= totalEps;
  }

  /**
   * Series: an unwatched episode aired in the last {@link #NEW_RELEASE_DAYS} days (needs the series' Cinemeta
   * metadata). Movies: unwatched and from this or last year (only the year is known for movies).
   */
  private boolean hasNewRelease(MediaCatalog.MediaCard item) {
    if (!"Series".equalsIgnoreCase(item.type())) {
      int year = java.time.Year.now().getValue();
      return item.year() >= year - 1 && !watchedIds.contains(item.id());
    }
    if (watchedIds.contains(item.id())) return false;
    Cinemeta.Meta meta = MediaCatalog.META.get(item.id());
    if (meta == null) return false;
    java.time.Instant now = java.time.Instant.now();
    java.time.Instant since = now.minus(java.time.Duration.ofDays(NEW_RELEASE_DAYS));
    for (Cinemeta.Release r : meta.releases()) {
      if (r.season() <= 0 || r.released() == null) continue;
      if (r.released().isAfter(now) || r.released().isBefore(since)) continue;
      if (!watchedIds.contains(item.id() + ":" + r.season() + ":" + r.episode())) return true;
    }
    return false;
  }

  // ---- Calendar ---------------------------------------------------------------

  /** Day picked on the Calendar (null: today, or the month's first day with releases). */
  private LocalDate calendarSelected;
  /** Series ids whose Cinemeta metadata was requested for the Calendar (success or not). */
  private final Set<String> calendarFetched = java.util.concurrent.ConcurrentHashMap.newKeySet();
  private boolean calendarLoading;

  /** An episode on the Calendar. */
  private record CalendarEpisode(MediaCatalog.MediaCard show, Cinemeta.Release release, java.time.ZonedDateTime at) {}

  /**
   * Series to follow: library titles, Continue watching titles and every series with a watched episode (e.g. from
   * Trakt history), like Stremio's calendar follows the whole library. Movies are filtered out once known.
   */
  private List<String> calendarIds() {
    LinkedHashSet<String> ids = new LinkedHashSet<>();
    for (String id : libraryIds) if (id.matches("tt\\d+")) ids.add(id);
    for (ContinueEntry e : continueEntries()) ids.add(e.id());
    for (String k : watchedIds) { // episode keys are "tt123:season:episode"
      int c = k.indexOf(':');
      if (c > 2 && k.startsWith("tt") && k.substring(0, c).matches("tt\\d+")) ids.add(k.substring(0, c));
    }
    List<String> out = new ArrayList<>();
    for (String id : ids) {
      Cinemeta.Meta meta = MediaCatalog.META.get(id);
      MediaCatalog.MediaCard card = meta != null ? meta.card() : MediaCatalog.KNOWN.get(id);
      if (card != null && !"Series".equalsIgnoreCase(card.type())) continue;
      out.add(id);
    }
    return out;
  }

  /** Fetches (in the background) Cinemeta metadata of followed series that the Calendar hasn't loaded yet. */
  private void ensureCalendarMetas() {
    List<String> todo = new ArrayList<>();
    for (String id : calendarIds()) {
      Cinemeta.Meta meta = MediaCatalog.META.get(id);
      boolean hasReleases = meta != null && !meta.releases().isEmpty();
      if (!hasReleases && calendarFetched.add(id)) todo.add(id);
    }
    if (todo.isEmpty()) return;
    calendarLoading = true;
    Thread t = new Thread(() -> {
      for (String id : todo) {
        try {
          MediaCatalog.MediaCard known = MediaCatalog.KNOWN.get(id);
          Cinemeta.Meta meta = known != null && "Series".equalsIgnoreCase(known.type())
              ? Cinemeta.meta("series", id) : Cinemeta.metaAnyType(id);
          MediaCatalog.META.put(id, meta);
        } catch (IOException ex) {
          calendarFetched.remove(id); // offline / timeout: try again next time the Calendar opens
        } catch (RuntimeException ignored) {
          // unexpected answer: simply not on the calendar
        }
      }
      SwingUtilities.invokeLater(() -> {
        calendarLoading = false;
        refreshCalendarPage();
        if ("New releases".equals(libraryStatus) && "Library".equals(activePage) && detailsItemId == null
            && !customPage) {
          navigateTo("Library");
        }
      });
    }, "cosmistream-calendar-meta");
    t.setDaemon(true);
    t.start();
  }

  private void refreshCalendarPage() {
    if (pageMap.isEmpty()) return;
    putPage(buildCalendarPage(), "Calendar");
    if ("Calendar".equals(activePage) && detailsItemId == null && !customPage) {
      pageCards.show(pageHost, "Calendar");
      pageHost.revalidate();
      pageHost.repaint();
    }
  }

  /** Followed series' episodes by local release date. */
  private Map<LocalDate, List<CalendarEpisode>> calendarEpisodes() {
    Map<LocalDate, List<CalendarEpisode>> byDate = new java.util.HashMap<>();
    java.time.ZoneId zone = java.time.ZoneId.systemDefault();
    for (String id : calendarIds()) {
      Cinemeta.Meta meta = MediaCatalog.META.get(id);
      if (meta == null) continue;
      for (Cinemeta.Release r : meta.releases()) {
        if (r.released() == null || r.season() <= 0) continue;
        java.time.ZonedDateTime at = r.released().atZone(zone);
        byDate.computeIfAbsent(CalendarExport.day(r.released(), zone), k -> new ArrayList<>()).add(new CalendarEpisode(meta.card(), r, at));
      }
    }
    for (List<CalendarEpisode> l : byDate.values()) {
      l.sort(Comparator.comparing((CalendarEpisode c) -> c.show().title())
          .thenComparingInt(c -> c.release().season()).thenComparingInt(c -> c.release().episode()));
    }
    return byDate;
  }

  /** Month grid with release posters on air dates and the selected day's episodes on the right. */
  // ---- Franchises -------------------------------------------------------------------------------------------------

  /** The franchise shown on the Franchises page (kept while the app runs). */
  private String franchiseKey = "startrek";
  /** The franchise page a title was opened from (details' Back returns there), or null. */
  private Franchises.Franchise openFranchise;
  /** Reopens the franchise row's "See All" grid a title was opened from (details' Back), or null. */
  private Runnable openFranchiseRow;
  private boolean franchisesBuilt;
  private int franchiseGen;

  /**
   * Franchises: chips for Star Trek, Star Wars, Marvel… and for the chosen one its series, films and fan productions
   * (see {@link Franchises}); every title opens its details page with the usual sources (fan productions mostly play
   * from YouTube, the Internet Archive and the other video sites).
   */
  private JComponent buildFranchisesPage() {
    JPanel root = new JPanel(new BorderLayout());
    root.setOpaque(false);
    root.setBorder(Theme.pad(TOP_INSET + 6, 0, 28, 0));
    Theme.ScrollColumn body = new Theme.ScrollColumn();
    body.setBorder(Theme.pad(0, 0, 40, 0));

    JLabel title = new JLabel(I18n.t("Franchises"));
    title.setFont(Theme.font(Font.BOLD, 30f));
    title.setForeground(Theme.TEXT);
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    title.setBorder(Theme.pad(0, SIDE_PAD, 4, SIDE_PAD));
    body.add(title);
    JLabel sub = new JLabel(I18n.t("Series, films and fan productions of the big film and TV universes"));
    sub.setFont(Theme.font(Font.PLAIN, 14.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    sub.setAlignmentX(Component.LEFT_ALIGNMENT);
    sub.setBorder(Theme.pad(0, SIDE_PAD, 22, SIDE_PAD));
    body.add(sub);

    // The franchises, most popular first: logo, name and what it holds; a click opens its productions.
    WrapGrid grid = new WrapGrid(Theme.s(16), Theme.s(22));
    grid.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD));
    grid.setAlignmentX(Component.LEFT_ALIGNMENT);
    List<JLabel> infos = new ArrayList<>();
    for (Franchises.Franchise fr : Franchises.ALL) {
      JPanel card = new JPanel();
      card.setOpaque(false);
      card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
      JComponent tile = franchiseTile(fr, () -> showFranchisePage(fr));
      tile.setAlignmentX(Component.LEFT_ALIGNMENT);
      card.add(tile);
      JLabel name = new JLabel(Theme.plain(fr.qid() == null ? I18n.t(fr.name()) : fr.name()));
      name.putClientProperty(UiTranslator.SKIP, true);
      name.setFont(Theme.font(Font.BOLD, 14.5f));
      name.setForeground(Theme.TEXT);
      name.setBorder(Theme.pad(8, 2, 1, 0));
      name.setAlignmentX(Component.LEFT_ALIGNMENT);
      card.add(name);
      JLabel info = new JLabel(franchiseInfo(fr, null));
      info.putClientProperty(UiTranslator.SKIP, true);
      info.putClientProperty("franchise", fr);
      info.setFont(Theme.font(Font.PLAIN, 12.5f));
      info.setForeground(Theme.TEXT_MUTED);
      info.setBorder(Theme.pad(0, 2, 0, 0));
      info.setAlignmentX(Component.LEFT_ALIGNMENT);
      card.add(info);
      infos.add(info);
      grid.add(card);
    }
    body.add(grid);
    Trakt.META_IO.execute(() -> {
      Map<String, int[]> counts = Franchises.counts();
      if (counts == null) return;
      SwingUtilities.invokeLater(() -> {
        for (JLabel l : infos) l.setText(franchiseInfo((Franchises.Franchise) l.getClientProperty("franchise"), counts));
      });
    });
    root.add(Theme.modernScroll(body, false), BorderLayout.CENTER);
    return root;
  }

  /** "14 series · 16 films · 31 fan productions" (fan productions only until the counts are in). */
  private static String franchiseInfo(Franchises.Franchise fr, Map<String, int[]> counts) {
    List<String> parts = new ArrayList<>();
    int[] c = Franchises.countsFor(fr, counts);
    // "series (plural)" only exists for languages that have a plural form of "series" (English uses "series").
    if (c != null && c[0] > 0) parts.add(c[0] + " " + (c[0] == 1 || I18n.isEnglish() ? I18n.t("series") : I18n.t("series (plural)")));
    if (c != null && c[1] > 0) parts.add(c[1] + " " + I18n.t(c[1] == 1 ? "film" : "films"));
    int fan = Franchises.knownFanCount(fr);
    if (fan > 0) parts.add(fan + " " + I18n.t(fan == 1 ? "fan production" : "fan productions"));
    return parts.isEmpty() ? " " : String.join(" \u00B7 ", parts);
  }

  /** The franchise page as it was left, or built anew when it is gone. */
  private void backToFranchise(Franchises.Franchise fr) {
    if (showKeptPage("Franchise", "Franchise|" + fr.key())) {
      franchiseKey = fr.key();
      openFranchise = fr;
      openFranchiseRow = null;
    } else {
      showFranchisePage(fr);
    }
  }

  /** A franchise's own page: logo, what it is, its wiki, then its series, films and fan productions. */
  private void showFranchisePage(Franchises.Franchise fr) {
    if (quickLook != null) quickLook.hide();
    franchiseKey = fr.key();
    openFranchise = fr;
    openFranchiseRow = null; // on the franchise page itself again
    Runnable back = () -> {
      openFranchise = null;
      navigateTo("Franchises");
    };
    JPanel root = new JPanel(new BorderLayout());
    root.setOpaque(false);
    root.setBorder(Theme.pad(TOP_INSET, 0, 28, 0));
    JPanel topBar = new JPanel(new BorderLayout());
    topBar.setOpaque(false);
    topBar.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD));
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
    backBtn.addActionListener(e -> back.run());
    JPanel backWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    backWrap.setOpaque(false);
    backWrap.add(backBtn);
    topBar.add(backWrap, BorderLayout.WEST);
    root.add(topBar, BorderLayout.NORTH);

    Theme.ScrollColumn body = new Theme.ScrollColumn();
    body.setBorder(Theme.pad(18, 0, 40, 0));
    JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 22, 0));
    head.setOpaque(false);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.setBorder(Theme.pad(0, SIDE_PAD - 22, 18, SIDE_PAD));
    JComponent tile = franchiseTile(fr, () -> { });
    tile.setCursor(Cursor.getDefaultCursor());
    head.add(tile);
    JLabel name = new JLabel(Theme.plain(fr.qid() == null ? I18n.t(fr.name()) : fr.name()));
    name.putClientProperty(UiTranslator.SKIP, true);
    name.setFont(Theme.font(Font.BOLD, 34f));
    name.setForeground(Theme.TEXT);
    head.add(name);
    head.setMaximumSize(new Dimension(Integer.MAX_VALUE, head.getPreferredSize().height + Theme.s(20)));
    body.add(head);
    JPanel slot = asyncBlock();
    body.add(slot);
    loadFranchise(slot, fr);
    root.add(Theme.modernScroll(body, false), BorderLayout.CENTER);
    root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
        KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "franchiseBack");
    root.getActionMap().put("franchiseBack", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { back.run(); }
    });
    putPage(root, "Franchise", null); // opened anew: from the top
    root.putClientProperty("cs.pageContent", "Franchise|" + fr.key());
    detailsItemId = null;
    customPage = true;
    pageCards.show(pageHost, "Franchise");
    pageHost.revalidate();
    pageHost.repaint();
  }

  /** A franchise row's "See All": every title of the row as a grid (posters, or the playable videos). */
  private void showFranchiseRow(Franchises.Franchise fr, String label, List<MediaCatalog.MediaCard> cards,
                                List<WebVideos.Hit> hits) {
    if (quickLook != null) quickLook.hide();
    openFranchise = fr;
    openFranchiseRow = () -> showFranchiseRow(fr, label, cards, hits); // details' Back returns to this grid
    JPanel root = new JPanel(new BorderLayout());
    root.setOpaque(false);
    root.setBorder(Theme.pad(TOP_INSET, SIDE_PAD, 28, SIDE_PAD));
    JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 0));
    top.setOpaque(false);
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
    backBtn.addActionListener(e -> backToFranchise(fr));
    top.add(backBtn);
    String name = fr.qid() == null ? I18n.t(fr.name()) : fr.name();
    JLabel title = new JLabel(Theme.plain(name + " \u00B7 " + label));
    title.putClientProperty(UiTranslator.SKIP, true);
    title.setFont(Theme.font(Font.BOLD, 26f));
    title.setForeground(Theme.TEXT);
    top.add(title);
    top.setBorder(Theme.pad(0, 0, 18, 0));
    root.add(top, BorderLayout.NORTH);
    JComponent grid;
    if (cards != null) {
      grid = posterGrid(cards, "");
    } else {
      Theme.WrapGrid g = new Theme.WrapGrid(260, 236, 18); // the same card size as the franchise page's row
      g.setBorder(Theme.pad(0, 0, 40, 4));
      for (WebVideos.Hit h : hits) g.add(TheaterUi.hitCard(this, h));
      grid = Theme.modernScroll(g, false);
    }
    root.add(grid, BorderLayout.CENTER);
    root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
        KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "franchiseRowBack");
    root.getActionMap().put("franchiseRowBack", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { backToFranchise(fr); }
    });
    putPage(root, "FranchiseRow", null);
    root.putClientProperty("cs.pageContent", "FranchiseRow|" + fr.key());
    detailsItemId = null;
    customPage = true;
    pageCards.show(pageHost, "FranchiseRow");
    pageHost.revalidate();
    pageHost.repaint();
  }

  /** Lays its children out left to right in rows that wrap at the available width (Swing has no such layout). */
  static final class WrapGrid extends JPanel {
    private final int hgap, vgap;

    WrapGrid(int hgap, int vgap) {
      super(null);
      this.hgap = hgap;
      this.vgap = vgap;
      setOpaque(false);
    }

    private int width() {
      Container p = getParent();
      int w = getWidth() > 0 ? getWidth() : p != null ? p.getWidth() : 0;
      return Math.max(1, w);
    }

    private int laidOutWidth = -1;

    @Override public void doLayout() {
      // The height depends on the width: once the real width is known (or changes), ask for a new layout.
      if (getWidth() != laidOutWidth) {
        laidOutWidth = getWidth();
        SwingUtilities.invokeLater(this::revalidate);
      }
      Insets in = getInsets();
      int maxX = width() - in.right, x = in.left, y = in.top, rowH = 0;
      for (Component c : getComponents()) {
        Dimension d = c.getPreferredSize();
        if (x > in.left && x + d.width > maxX) {
          x = in.left;
          y += rowH + vgap;
          rowH = 0;
        }
        c.setBounds(x, y, d.width, d.height);
        x += d.width + hgap;
        rowH = Math.max(rowH, d.height);
      }
    }

    @Override public Dimension getPreferredSize() {
      Insets in = getInsets();
      int maxX = width() - in.right, x = in.left, y = in.top, rowH = 0;
      for (Component c : getComponents()) {
        Dimension d = c.getPreferredSize();
        if (x > in.left && x + d.width > maxX) {
          x = in.left;
          y += rowH + vgap;
          rowH = 0;
        }
        x += d.width + hgap;
        rowH = Math.max(rowH, d.height);
      }
      return new Dimension(width(), y + rowH + in.bottom);
    }

    @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
  }

  /**
   * A franchise as a wide tile: its own logo (Wikimedia Commons, see {@link Franchises#logo}) on a backdrop in the
   * franchise's colour, light behind a dark logo; a photo-like logo fills the tile; the name as text until the logo
   * is there, or without one. A gold frame on the chosen franchise.
   */
  private JComponent franchiseTile(Franchises.Franchise fr, Runnable onPick) {
    String logoUrl = Franchises.logo(fr);
    String name = fr.qid() == null ? I18n.t(fr.name()) : fr.name();
    boolean[] hov = {false};
    Boolean[] darkLogo = {null};
    // "Pop": the tile grows a little (with a shadow) under the pointer or keyboard focus, like the TV posters.
    double[] pop = {0};
    javax.swing.Timer[] anim = {null};
    JComponent tile = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int fullW = getWidth(), fullH = getHeight();
        double sc = 0.92 + 0.08 * pop[0];
        if (pop[0] > 0.01) {
          g2.setColor(new Color(0, 0, 0, (int) (90 * pop[0])));
          g2.fill(new RoundRectangle2D.Double(fullW * 0.04, fullH * 0.08, fullW * 0.92, fullH * 0.92, Theme.s(18), Theme.s(18)));
        }
        g2.translate(fullW * (1 - sc) / 2, fullH * (1 - sc) / 2);
        g2.scale(sc, sc);
        int w = fullW, h = fullH;
        double r = Theme.s(16);
        Shape box = new RoundRectangle2D.Double(1, 1, w - 2, h - 2, r, r);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(box);
        // The picture: a backdrop of one of the franchise's own titles, dimmed; its colours until it is there.
        int hc = fr.key().hashCode();
        float hue = ((hc >>> 8) & 0xFF) / 255f;
        a.setPaint(new GradientPaint(0, 0, Color.getHSBColor(hue, 0.55f, 0.42f), w, h, Color.getHSBColor((hue + 0.08f) % 1f, 0.50f, 0.13f)));
        a.fill(box);
        if (paintCover(a, Franchises.backdrop(fr), 0, 0, w, h)) {
          a.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 120), 0, h, new Color(0, 0, 0, 200)));
          a.fill(box);
        }
        // Official key art fills the tile on its own (a squarish one is fitted whole, on its edge colour).
        BufferedImage art = Franchises.art(fr) == null ? null : Artwork.get(Franchises.art(fr));
        if (art != null) {
          double ratio = art.getWidth() / (double) art.getHeight();
          if (ratio < 1.45) {
            a.setColor(new Color(art.getRGB(2, 2)));
            a.fill(box);
            double sc2 = Math.min(w / (double) art.getWidth(), h / (double) art.getHeight());
            int dw = (int) Math.round(art.getWidth() * sc2), dh = (int) Math.round(art.getHeight() * sc2);
            a.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            a.drawImage(art, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
          } else {
            paintCover(a, Franchises.art(fr), 0, 0, w, h);
          }
          a.dispose();
          if (hov[0] || isFocusOwner()) {
            g2.setColor(Theme.alpha(Theme.TEXT, 140));
            g2.setStroke(new BasicStroke(1.6f));
            g2.draw(new RoundRectangle2D.Double(1.5, 1.5, w - 3, h - 3, r, r));
          }
          g2.dispose();
          return;
        }
        // The franchise's own logo; that title's logo while it isn't there (or when there is none).
        BufferedImage logo = logoUrl == null ? null : Artwork.get(logoUrl);
        if (logo == null && (logoUrl == null || Artwork.failed(logoUrl))) logo = Artwork.get(Franchises.fallbackLogo(fr));
        boolean drawn = false;
        if (logo != null) {
          boolean opaque = logo.getColorModel().getTransparency() == java.awt.Transparency.OPAQUE;
          if (!opaque && darkLogo[0] == null) darkLogo[0] = isDarkImage(logo);
          double bw = w * 0.80, bh = h * 0.56;
          double sc2 = Math.min(bw / logo.getWidth(), bh / logo.getHeight());
          int dw = (int) Math.round(logo.getWidth() * sc2), dh = (int) Math.round(logo.getHeight() * sc2);
          int dx = (w - dw) / 2, dy = (int) Math.round((h - dh) / 2.0 - h * 0.05);
          a.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
          if (!opaque && Boolean.TRUE.equals(darkLogo[0])) {
            // A dark one-colour logo (X-Men, The Lord of the Rings, Stargate…) in white, so it reads on the picture.
            a.drawImage(silhouette(logo, Color.WHITE), dx, dy, dw, dh, null);
          } else if (opaque) {
            // A logo on its own card: as a small card on the picture.
            int pad = 0;
            Shape plate = new RoundRectangle2D.Double(dx - pad, dy - pad, dw + 2 * pad, dh + 2 * pad, Theme.s(10), Theme.s(10));
            a.setColor(new Color(0, 0, 0, 90));
            a.fill(new RoundRectangle2D.Double(dx - pad + 2, dy - pad + 3, dw + 2 * pad, dh + 2 * pad, Theme.s(10), Theme.s(10)));
            if (!opaque) {
              a.setColor(new Color(255, 255, 255, 225));
              a.fill(plate);
            }
            Graphics2D pl = (Graphics2D) a.create();
            pl.clip(plate);
            pl.drawImage(logo, dx, dy, dw, dh, null);
            pl.dispose();
          } else {
            a.drawImage(logo, dx, dy, dw, dh, null);
          }
          drawn = true;
        }
        a.setFont(Theme.font(Font.BOLD, drawn ? 11.5f : 17f));
        FontMetrics fm = a.getFontMetrics();
        String t = ellipsize(name, fm, w - Theme.s(22));
        a.setColor(new Color(255, 255, 255, drawn ? 215 : 255));
        if (drawn) a.drawString(t, (w - fm.stringWidth(t)) / 2, h - Theme.s(10));
        else a.drawString(t, (w - fm.stringWidth(t)) / 2, (h + fm.getAscent() - fm.getDescent()) / 2);
        a.dispose();
        boolean active = false;
        if (hov[0] || isFocusOwner()) {
          g2.setColor(active ? Theme.GOLD : Theme.alpha(Theme.TEXT, 140));
          g2.setStroke(new BasicStroke(active ? 3f : 1.6f));
          g2.draw(new RoundRectangle2D.Double(1.5, 1.5, w - 3, h - 3, r, r));
        }
        g2.dispose();
      }
    };
    tile.setPreferredSize(Theme.dim(250, 141));
    tile.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    tile.setToolTipText(Theme.plain(name));
    tile.setFocusable(true);
    Runnable animate = () -> {
      boolean on = hov[0] || tile.isFocusOwner();
      if (anim[0] != null) anim[0].stop();
      anim[0] = new javax.swing.Timer(15, ev -> {
        pop[0] = Math.max(0, Math.min(1, pop[0] + (on ? 0.14 : -0.14)));
        tile.repaint();
        if (pop[0] == (on ? 1 : 0)) ((javax.swing.Timer) ev.getSource()).stop();
      });
      anim[0].start();
    };
    tile.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; animate.run(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; animate.run(); }
      @Override public void mouseClicked(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) onPick.run(); }
    });
    tile.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) { animate.run(); tile.scrollRectToVisible(new Rectangle(0, 0, tile.getWidth(), tile.getHeight())); }
      @Override public void focusLost(java.awt.event.FocusEvent e) { animate.run(); }
    });
    tile.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "pick");
    tile.getActionMap().put("pick", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { onPick.run(); }
    });
    return tile;
  }

  /** True when a transparent logo's visible pixels are mostly dark (it then needs a light backdrop). */
  private static boolean isDarkImage(BufferedImage img) {
    long sum = 0, n = 0;
    int stepX = Math.max(1, img.getWidth() / 60), stepY = Math.max(1, img.getHeight() / 30);
    for (int y = 0; y < img.getHeight(); y += stepY) {
      for (int x = 0; x < img.getWidth(); x += stepX) {
        int p = img.getRGB(x, y);
        if ((p >>> 24) < 128) continue;
        sum += (((p >> 16) & 0xFF) * 299 + ((p >> 8) & 0xFF) * 587 + (p & 0xFF) * 114) / 1000;
        n++;
      }
    }
    return n > 0 && sum / n < 90;
  }

  private void loadFranchise(JPanel slot, Franchises.Franchise fr) {
    int gen = ++franchiseGen;
    slot.removeAll();
    JLabel wait = mutedLine("Loading " + I18n.t(fr.name()) + "\u2026");
    wait.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD));
    slot.add(wait);
    slot.revalidate();
    slot.repaint();
    // Titles in the interface language (Wikidata labels), English where there is none.
    String lang = I18n.isEnglish() ? "en" : I18n.currentCode();
    Trakt.META_IO.execute(() -> {
      List<Franchises.Entry> list = Franchises.load(fr, lang);
      SwingUtilities.invokeLater(() -> {
        if (gen != franchiseGen) return;
        fillFranchise(slot, fr, list);
      });
    });
  }

  private void fillFranchise(JPanel slot, Franchises.Franchise fr, List<Franchises.Entry> list) {
    slot.removeAll();
    // What the franchise is (Wikipedia in the interface language, filled in when it arrives) and its fan wiki.
    JPanel about = new JPanel(new BorderLayout(18, 0));
    about.setOpaque(false);
    about.setAlignmentX(Component.LEFT_ALIGNMENT);
    about.setBorder(Theme.pad(0, SIDE_PAD, 26, SIDE_PAD));
    JTextArea summary = new JTextArea("");
    summary.setEditable(false);
    summary.setFocusable(false);
    summary.setOpaque(false);
    summary.setLineWrap(true);
    summary.setWrapStyleWord(true);
    summary.setFont(Theme.font(Font.PLAIN, 15f));
    summary.setForeground(Theme.TEXT);
    summary.setBorder(null);
    summary.putClientProperty(UiTranslator.SKIP, true);
    about.add(summary, BorderLayout.CENTER);
    String[] wiki = Franchises.wiki(fr);
    if (wiki != null) {
      Theme.PillButton w = new Theme.PillButton(wiki[0], Theme.PillButton.Style.GLASS).compact();
      w.withIcon(Theme.Icon.EXTERNAL);
      w.putClientProperty(UiTranslator.SKIP, true);
      w.addActionListener(e -> AutoUpdateClient.openUrl(wiki[1]));
      JPanel wrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
      wrap.setOpaque(false);
      wrap.add(w);
      about.add(wrap, BorderLayout.EAST);
    }
    about.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
    slot.add(about);
    if (fr.qid() != null) {
      int gen = franchiseGen;
      String lang = I18n.isEnglish() ? "en" : I18n.currentCode();
      Trakt.META_IO.execute(() -> {
        String text = WikiSummaries.summaryOfItem(fr.mainQid(), lang);
        if (text == null && !"en".equals(lang)) text = WikiSummaries.summaryOfItem(fr.mainQid(), "en");
        String t = text;
        if (t == null) return;
        SwingUtilities.invokeLater(() -> {
          if (gen != franchiseGen) return;
          summary.setText(t.length() > 700 ? t.substring(0, t.lastIndexOf(' ', 700)) + "\u2026" : t);
          slot.revalidate();
          slot.repaint();
        });
      });
    }
    if (list == null) {
      JLabel l = mutedLine("Wikidata didn't answer. Check your connection and choose the franchise again.");
      l.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD));
      slot.add(l);
    } else {
      String[][] groups = {{"series", "Series"}, {"movie", "Movies"}, {"doc", "Documentaries"}, {"fan", "Fan productions"}};
      for (String[] g : groups) {
        List<MediaCatalog.MediaCard> cards = new ArrayList<>();
        for (Franchises.Entry e : list) if (e.kind().equals(g[0])) cards.add(franchiseCard(e));
        if (cards.isEmpty()) continue;
        String label = I18n.t(g[1]);
        slot.add(rowHeader(label + " (" + cards.size() + ")", () -> showFranchiseRow(fr, label, cards, null)));
        slot.add(horizontalPosterStrip(cards));
        slot.add(Box.createVerticalStrut(30));
      }
      // Productions without an IMDb page (Axanar, the Roddenberry Archive), played from where their makers publish them.
      for (Franchises.WatchGroup wg : Franchises.watchGroups(fr)) {
        List<WebVideos.Hit> watch = wg.hits();
        String wgName = wg.name();
        slot.add(rowHeader(wgName + " (" + watch.size() + ")", () -> showFranchiseRow(fr, wgName, null, watch)));
        JPanel row = flushRow(14);
        for (WebVideos.Hit h : watch) {
          // hitCard takes its size from the Theater grid's cells: a row has to give it one.
          JComponent card = TheaterUi.hitCard(this, h);
          card.setPreferredSize(Theme.dim(260, 236));
          row.add(card);
        }
        JPanel holder = new JPanel(new BorderLayout());
        holder.setOpaque(false);
        holder.setAlignmentX(Component.LEFT_ALIGNMENT);
        holder.add(fullWidth(horizontalScroller(row, 260)), BorderLayout.CENTER);
        slot.add(holder);
        slot.add(Box.createVerticalStrut(30));
      }
      if (slot.getComponentCount() == 1) {
        JLabel l = mutedLine("Nothing found for " + fr.name() + " yet.");
        l.setBorder(Theme.pad(0, SIDE_PAD, 0, SIDE_PAD));
        slot.add(l);
      }
      // Featurettes about the franchise (YouTube; torrent extras with torrent search on), filled in when found.
      if (!"other".equals(fr.key())) {
        JPanel featSlot = new JPanel();
        featSlot.setLayout(new BoxLayout(featSlot, BoxLayout.Y_AXIS));
        featSlot.setOpaque(false);
        featSlot.setAlignmentX(Component.LEFT_ALIGNMENT);
        slot.add(featSlot);
        boolean torrents = Boolean.parseBoolean(prefs.getProperty("streaming.torrentSearch", "false"));
        Trakt.META_IO.execute(() -> {
          List<WebVideos.Hit> hits = new ArrayList<>();
          for (MediaCatalog.TrailerItem t : Featurettes.youtube(fr.name(), 0, false)) {
            hits.add(new WebVideos.Hit("YouTube", YouTube.watchUrl(t.ytId()), t.title(), I18n.t(t.type()),
                "https://i.ytimg.com/vi/" + t.ytId() + "/hqdefault.jpg", null));
          }
          List<StremioAddons.Stream> tr = torrents ? Featurettes.torrents(fr.name(), 0) : List.of();
          SwingUtilities.invokeLater(() -> {
            if (featSlot.getParent() != slot || (hits.isEmpty() && tr.isEmpty())) return;
            String label = I18n.t("Featurettes");
            // One row: the torrent extras first, then the videos.
            featSlot.add(rowHeader(label + " (" + (tr.size() + hits.size()) + ")",
                hits.isEmpty() ? null : () -> showFranchiseRow(fr, label, null, hits)));
            JPanel row = flushRow(14);
            String backdrop = Franchises.backdrop(fr);
            int n = 0;
            for (StremioAddons.Stream st : tr) {
              JComponent card = extrasCard(st, backdrop, n++);
              card.setPreferredSize(Theme.dim(260, 236));
              row.add(card);
            }
            for (WebVideos.Hit h : hits) {
              JComponent card = TheaterUi.hitCard(this, h);
              card.setPreferredSize(Theme.dim(260, 236));
              row.add(card);
            }
            JPanel holder = new JPanel(new BorderLayout());
            holder.setOpaque(false);
            holder.setAlignmentX(Component.LEFT_ALIGNMENT);
            holder.add(fullWidth(horizontalScroller(row, 260)), BorderLayout.CENTER);
            featSlot.add(holder);
            featSlot.add(Box.createVerticalStrut(30));
            featSlot.revalidate();
            featSlot.repaint();
          });
        });
      }
    }
    slot.revalidate();
    slot.repaint();
  }

  /** A franchise title as a catalog card (the catalog's own when known), with Metahub artwork by IMDb id. */
  private MediaCatalog.MediaCard franchiseCard(Franchises.Entry e) {
    String override = Franchises.posterOverride(e.imdbId());
    if (override != null) { // Metahub has no artwork for it: the official artwork, as poster and backdrop
      MediaCatalog.POSTERS.put(e.imdbId(), override);
      MediaCatalog.BACKGROUNDS.putIfAbsent(e.imdbId(), override);
    }
    MediaCatalog.MediaCard known = MediaCatalog.byId(e.imdbId());
    if (known != null) return known;
    MediaCatalog.POSTERS.putIfAbsent(e.imdbId(), "https://images.metahub.space/poster/medium/" + e.imdbId() + "/img");
    MediaCatalog.BACKGROUNDS.putIfAbsent(e.imdbId(), "https://images.metahub.space/background/medium/" + e.imdbId() + "/img");
    MediaCatalog.LOGOS.putIfAbsent(e.imdbId(), "https://images.metahub.space/logo/medium/" + e.imdbId() + "/img");
    int h = e.imdbId().hashCode();
    Color top = Color.getHSBColor(((h >>> 8) & 0xFF) / 255f, 0.55f, 0.42f);
    Color bottom = Color.getHSBColor(((h >>> 16) & 0xFF) / 255f, 0.45f, 0.14f);
    boolean series = e.kind().equals("series") || e.series();
    return new MediaCatalog.MediaCard(e.imdbId(), e.title(), series ? "Series" : "Movie", e.year(),
        "", "", "", "", "", null, null, null, 0, top, bottom, null);
  }

  private JComponent buildCalendarPage() {
    ensureCalendarMetas();
    LocalDate today = LocalDate.now();
    Map<LocalDate, List<CalendarEpisode>> byDate = calendarEpisodes();
    boolean following = !calendarIds().isEmpty();

    LocalDate selected = calendarSelected;
    if (selected == null || !YearMonth.from(selected).equals(calendarMonth)) {
      selected = YearMonth.from(today).equals(calendarMonth) ? today : null;
      if (selected == null || !byDate.containsKey(selected)) {
        for (int d = 1; d <= calendarMonth.lengthOfMonth(); d++) {
          if (byDate.containsKey(calendarMonth.atDay(d))) { selected = calendarMonth.atDay(d); break; }
        }
      }
      if (selected == null) selected = YearMonth.from(today).equals(calendarMonth) ? today : calendarMonth.atDay(1);
    }
    final LocalDate sel = selected;
    java.util.function.Consumer<YearMonth> goMonth = ym -> {
      calendarMonth = ym;
      calendarSelected = null;
      refreshCalendarPage();
    };

    JPanel root = new JPanel(new BorderLayout(30, 0));
    root.setOpaque(false);
    root.setBorder(Theme.pad(TOP_INSET + 6, SIDE_PAD, 28, SIDE_PAD));

    // ---- header: "<  Dec      2027 / January      Feb  >" ----
    YearMonth prevM = calendarMonth.minusMonths(1);
    YearMonth nextM = calendarMonth.plusMonths(1);
    JPanel header = new JPanel(new GridBagLayout());
    header.setOpaque(false);
    header.setBorder(Theme.pad(0, 0, 18, 0));
    JComponent prevNav = monthNavLink(Theme.Icon.CHEVRON_LEFT, prevM, true, () -> goMonth.accept(prevM));
    JComponent nextNav = monthNavLink(Theme.Icon.CHEVRON_RIGHT, nextM, false, () -> goMonth.accept(nextM));
    JPanel title = new JPanel();
    title.setOpaque(false);
    title.setLayout(new BoxLayout(title, BoxLayout.Y_AXIS));
    JLabel yearLbl = new JLabel(String.valueOf(calendarMonth.getYear()));
    yearLbl.setFont(Theme.font(Font.PLAIN, 17f));
    yearLbl.setForeground(Theme.TEXT_MUTED);
    yearLbl.setAlignmentX(Component.CENTER_ALIGNMENT);
    JLabel monthLbl = new JLabel(I18n.month(calendarMonth.getMonth(), TextStyle.FULL_STANDALONE));
    monthLbl.setFont(Theme.font(Font.BOLD, 28f));
    monthLbl.setForeground(Theme.TEXT);
    monthLbl.setAlignmentX(Component.CENTER_ALIGNMENT);
    title.add(yearLbl);
    title.add(monthLbl);
    title.setPreferredSize(new Dimension(Theme.s(230), title.getPreferredSize().height));
    if (!YearMonth.from(today).equals(calendarMonth)) {
      monthLbl.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      monthLbl.setToolTipText("Back to this month");
      monthLbl.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { goMonth.accept(YearMonth.from(today)); }
      });
    }
    header.add(prevNav);
    header.add(title);
    header.add(nextNav);

    // ---- weekday names + grid ----
    JPanel days = new JPanel(new GridLayout(1, 7, 3, 0));
    days.setOpaque(false);
    days.setBorder(Theme.pad(0, 0, 12, 0));
    for (DayOfWeek dow : DayOfWeek.values()) {
      JLabel dLbl = new JLabel(I18n.weekday(dow));
      dLbl.setFont(Theme.font(Font.PLAIN, 17f));
      dLbl.setForeground(Theme.TEXT);
      dLbl.setBorder(Theme.pad(0, 12, 0, 0));
      days.add(dLbl);
    }

    LocalDate first = calendarMonth.atDay(1);
    int lead = first.getDayOfWeek().getValue() - 1;
    int weeks = (lead + calendarMonth.lengthOfMonth() + 6) / 7;
    JPanel grid = new JPanel(new GridLayout(weeks, 7, 3, 3));
    grid.setOpaque(false);
    Color cellFill = Theme.isLight() ? Theme.blend(Theme.BG, Theme.TEXT, 0.06f) : Theme.blend(Theme.BG, Theme.SURFACE, 0.72f);
    for (int i = 0; i < weeks * 7; i++) {
      int dayNum = i - lead + 1;
      if (dayNum < 1 || dayNum > calendarMonth.lengthOfMonth()) {
        JPanel empty = new JPanel();
        empty.setOpaque(false);
        grid.add(empty);
        continue;
      }
      LocalDate d = calendarMonth.atDay(dayNum);
      grid.add(calendarDayCell(d, byDate.getOrDefault(d, List.of()), d.equals(sel), d.equals(today), cellFill));
    }

    JPanel calCol = new JPanel(new BorderLayout());
    calCol.setOpaque(false);
    List<CalendarExport.Event> upcoming = new ArrayList<>();
    for (List<CalendarEpisode> l : byDate.values()) for (CalendarEpisode ce : l) {
      if (CalendarExport.upcoming(ce.at().toInstant(), java.time.Instant.now(), java.time.ZoneId.systemDefault())) upcoming.add(calendarEvent(ce));
    }
    upcoming.sort(Comparator.comparing(CalendarExport.Event::at));
    calCol.add(header, BorderLayout.NORTH);
    if (!upcoming.isEmpty() && !calendarLoading) {
      Theme.PillButton all = new Theme.PillButton("Add to your calendar", Theme.PillButton.Style.OUTLINE).compact()
          .withIcon(Theme.Icon.CALENDAR);
      all.setToolTipText("Add all upcoming episodes to your calendar");
      all.addActionListener(e -> showChoicePopup(all, new String[] {"Google Calendar", "Other calendar app"}, null, 220, false, pick -> {
        if (pick.equals("Google Calendar")) importToGoogleCalendar(upcoming); else openInCalendarApp(upcoming);
      }));
      JPanel foot = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
      foot.setOpaque(false);
      foot.setBorder(Theme.pad(12, 0, 0, 0));
      foot.add(all);
      calCol.add(foot, BorderLayout.SOUTH);
    }
    JPanel body = new JPanel(new BorderLayout());
    body.setOpaque(false);
    body.add(days, BorderLayout.NORTH);
    body.add(grid, BorderLayout.CENTER);
    calCol.add(body, BorderLayout.CENTER);

    root.add(calCol, BorderLayout.CENTER);
    root.add(calendarDayPanel(sel, byDate.getOrDefault(sel, List.of()), following), BorderLayout.EAST);
    return root;
  }

  /** "<  Dec" / "Feb  >" month link next to the month title. */
  private JComponent monthNavLink(Theme.Icon icon, YearMonth target, boolean iconFirst, Runnable go) {
    JLabel l = new JLabel(I18n.month(target.getMonth(), TextStyle.SHORT_STANDALONE));
    l.setFont(Theme.font(Font.PLAIN, 19f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setIcon(Theme.icon(icon, 20, null));
    l.setIconTextGap(26);
    l.setHorizontalTextPosition(iconFirst ? SwingConstants.RIGHT : SwingConstants.LEFT);
    l.setBorder(Theme.pad(8, 14, 8, 14));
    l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    l.setToolTipText(I18n.month(target.getMonth(), TextStyle.FULL_STANDALONE) + " " + target.getYear());
    l.setFocusable(true);
    l.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { l.setForeground(Theme.TEXT); }
      @Override public void mouseExited(MouseEvent e) { l.setForeground(Theme.TEXT_MUTED); }
      @Override public void mouseClicked(MouseEvent e) { go.run(); }
    });
    l.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "go");
    l.getActionMap().put("go", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { go.run(); }
    });
    return l;
  }

  /** One day: number top-left, release posters (scrolling sideways when many); click selects it. */
  private JComponent calendarDayCell(LocalDate d, List<CalendarEpisode> eps, boolean selected, boolean today, Color fill) {
    final boolean[] hov = {false};
    JPanel cell = new JPanel(new BorderLayout(0, 6)) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        Color f = selected ? Theme.blend(fill, Theme.GOLD, Theme.isLight() ? 0.14f : 0.10f)
            : hov[0] ? Theme.blend(fill, Theme.TEXT, 0.05f) : fill;
        g2.setColor(f);
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
        if (selected) {
          g2.setColor(Theme.alpha(Theme.GOLD, 200));
          g2.setStroke(new BasicStroke(1.6f));
          g2.drawRoundRect(1, 1, getWidth() - 2, getHeight() - 2, 12, 12);
        }
        g2.dispose();
      }
    };
    cell.setOpaque(false);
    cell.setBorder(Theme.pad(10, 12, 8, 8));
    cell.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    String dayStr = String.valueOf(d.getDayOfMonth());
    JComponent num = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setFont(Theme.font(today ? Font.BOLD : Font.PLAIN, 17f));
        FontMetrics fm = g2.getFontMetrics();
        int base = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
        if (today) {
          int dw = Math.min(getWidth(), Math.max(getHeight(), fm.stringWidth(dayStr) + Theme.s(14)));
          g2.setColor(Theme.GOLD);
          g2.fillRoundRect(0, 0, dw, getHeight(), getHeight(), getHeight());
          g2.setColor(Theme.NAVY_TEXT);
          g2.drawString(dayStr, (dw - fm.stringWidth(dayStr)) / 2, base);
        } else {
          g2.setColor(Theme.TEXT);
          g2.drawString(dayStr, 0, base);
        }
        g2.dispose();
      }
    };
    num.setPreferredSize(Theme.dim(40, 26));
    cell.add(num, BorderLayout.NORTH);
    String when = I18n.dayAndMonth(d);
    cell.getAccessibleContext().setAccessibleName(when + (eps.isEmpty() ? "" : ", " + eps.size() + " episodes"));

    Runnable pick = () -> {
      calendarSelected = d;
      refreshCalendarPage();
    };
    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; cell.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; cell.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { pick.run(); }
    };
    cell.addMouseListener(ma);
    num.addMouseListener(ma);

    if (!eps.isEmpty()) {
      // one poster per show (with an episode count when several air that day)
      Map<String, List<CalendarEpisode>> byShow = new LinkedHashMap<>();
      for (CalendarEpisode ce : eps) byShow.computeIfAbsent(ce.show().id(), k -> new ArrayList<>()).add(ce);
      PosterStrip strip = new PosterStrip(new ArrayList<>(byShow.values()));
      ToolTipManager.sharedInstance().registerComponent(strip);
      JScrollPane sc = Theme.modernScroll(strip, true);
      sc.getHorizontalScrollBar().setPreferredSize(Theme.dim(4, 4));
      sc.addMouseListener(ma);
      sc.getViewport().addMouseListener(ma);
      strip.addMouseListener(ma);
      cell.add(sc, BorderLayout.CENTER);
    }
    return cell;
  }

  private static String compactCode(int season, int episode) {
    return "S" + season + "E" + episode;
  }

  /** Right panel: "Thursday, January 14" and that day's episodes. */
  private JComponent calendarDayPanel(LocalDate day, List<CalendarEpisode> eps, boolean following) {
    Theme.RoundedPanel panel = new Theme.RoundedPanel(22, Theme.isLight()
        ? Theme.blend(Theme.BG, Theme.TEXT, 0.05f) : Theme.blend(Theme.BG, Theme.SURFACE, 0.62f)) {
      @Override public Dimension getPreferredSize() {
        int pw = frame.getWidth() > 0 ? frame.getWidth() : 1400;
        return new Dimension(Math.max(340, Math.min(470, (int) (pw * 0.24))), Theme.s(300));
      }
    };
    panel.setLayout(new BorderLayout(0, 14));
    panel.setBorder(Theme.pad(22, 16, 16, 16));
    JLabel head = new JLabel(I18n.dayAndMonth(day));
    head.setFont(Theme.font(Font.BOLD, 19f));
    head.setForeground(Theme.TEXT);
    head.setBorder(Theme.pad(0, 8, 0, 0));
    panel.add(head, BorderLayout.NORTH);

    Theme.ScrollColumn list = new Theme.ScrollColumn();
    String emptyText = null;
    if (!following) emptyText = "Add series to your Library to see their episodes here.";
    else if (eps.isEmpty() && calendarLoading) emptyText = "Loading episodes…";
    else if (eps.isEmpty()) emptyText = "No episodes on this day.";
    if (emptyText != null) {
      JTextArea msg = new JTextArea(emptyText);
      msg.setEditable(false);
      msg.setFocusable(false);
      msg.setOpaque(false);
      msg.setLineWrap(true);
      msg.setWrapStyleWord(true);
      msg.setFont(Theme.font(Font.PLAIN, 14.5f));
      msg.setForeground(Theme.TEXT_MUTED);
      msg.setBorder(Theme.pad(4, 8, 0, 8));
      msg.setAlignmentX(Component.LEFT_ALIGNMENT);
      list.add(msg);
      if (!following) {
        list.add(Box.createVerticalStrut(14));
        Theme.PillButton browse = new Theme.PillButton("Browse series", Theme.PillButton.Style.PRIMARY_GOLD).compact();
        browse.withIcon(Theme.Icon.COMPASS);
        browse.setAlignmentX(Component.LEFT_ALIGNMENT);
        browse.addActionListener(e -> { discoverType = "Series"; discoverFilter = "All"; rebuildDiscoverPage(); navigateTo("Discover"); });
        JPanel bw = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        bw.setOpaque(false);
        bw.setAlignmentX(Component.LEFT_ALIGNMENT);
        bw.add(browse);
        list.add(bw);
      }
    }
    if (calendarLoading && !eps.isEmpty()) {
      JLabel more = new JLabel("Loading more episodes…");
      more.setFont(Theme.font(Font.PLAIN, 12.5f));
      more.setForeground(Theme.TEXT_MUTED);
      more.setBorder(Theme.pad(0, 8, 8, 0));
      list.add(more);
    }
    for (CalendarEpisode ce : eps) {
      list.add(calendarEpisodeCard(ce));
      list.add(Box.createVerticalStrut(10));
    }
    panel.add(Theme.modernScroll(list, false), BorderLayout.CENTER);
    // The panel hugs its content (like a popover) but never grows taller than the page.
    JPanel holder = new JPanel(new BorderLayout()) {
      @Override public void doLayout() {
        int h = getHeight();
        int content = head.getPreferredSize().height + 14 + list.getPreferredSize().height + 22 + 16 + 4;
        panel.setBounds(0, 0, getWidth(), Math.min(h, Math.max(160, content)));
      }
      @Override public Dimension getPreferredSize() { return new Dimension(panel.getPreferredSize().width, Theme.s(300)); }
    };
    holder.setOpaque(false);
    holder.add(panel);
    return holder;
  }

  private JComponent calendarEpisodeCard(CalendarEpisode ce) {
    Color base = Theme.alpha(Theme.TEXT, Theme.isLight() ? 12 : 14);
    Theme.RoundedPanel card = new Theme.RoundedPanel(14, base);
    card.setLayout(new BorderLayout(16, 0));
    card.setBorder(Theme.pad(10, 10, 10, 12));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(104)));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setFocusable(true);
    Cinemeta.Release r = ce.release();
    JComponent thumb = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.clip(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));
        BufferedImage still = Artwork.get(r.thumbnail());
        if (still != null) {
          double s = Math.max(getWidth() / (double) still.getWidth(), getHeight() / (double) still.getHeight());
          int dw = (int) Math.ceil(still.getWidth() * s);
          int dh = (int) Math.ceil(still.getHeight() * s);
          g2.drawImage(still, (getWidth() - dw) / 2, (getHeight() - dh) / 2, dw, dh, null);
        } else {
          paintArt(g2, ce.show(), 0, 0, getWidth(), getHeight(), true);
        }
        g2.dispose();
      }
    };
    thumb.setPreferredSize(Theme.dim(136, 77));
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel code = new JLabel(compactCode(r.season(), r.episode()));
    code.setFont(Theme.font(Font.BOLD, 13.5f));
    code.setForeground(Theme.GOLD);
    JLabel show = new JLabel() {
      @Override public String getText() { return Theme.plain(LocalTitles.of(ce.show())); } // may arrive later
    };
    show.setFont(Theme.font(Font.BOLD, 17f));
    show.setForeground(Theme.TEXT);
    java.time.ZonedDateTime at = ce.at();
    boolean timeKnown = !(at.withZoneSameInstant(java.time.ZoneOffset.UTC).toLocalTime().equals(java.time.LocalTime.MIDNIGHT));
    String epTitle = r.title() == null || r.title().isBlank() || r.title().equalsIgnoreCase("TBA")
        || r.title().matches("Episode \\d+") ? null : r.title();
    String when = timeKnown ? String.format(Locale.ROOT, "%02d:%02d", at.getHour(), at.getMinute()) : "TBA";
    code.setText(code.getText() + "  ·  " + I18n.t(when)); // beside the number: a long name would cut it off
    JLabel sub = new JLabel(Theme.plain(epTitle != null ? epTitle : " "));
    sub.setFont(Theme.font(Font.PLAIN, 14f));
    sub.setForeground(Theme.TEXT_MUTED);
    text.add(Box.createVerticalGlue());
    text.add(code);
    text.add(Box.createVerticalStrut(2));
    text.add(show);
    text.add(Box.createVerticalStrut(2));
    text.add(sub);
    text.add(Box.createVerticalGlue());
    card.add(thumb, BorderLayout.WEST);
    card.add(text, BorderLayout.CENTER);
    String name = LocalTitles.of(ce.show()) + " " + compactCode(r.season(), r.episode()) + (epTitle != null ? " · " + epTitle : "");
    if (CalendarExport.upcoming(at.toInstant(), java.time.Instant.now(), java.time.ZoneId.systemDefault())) {
      Theme.CircleIconButton add = new Theme.CircleIconButton(Theme.Icon.CALENDAR, "Add to your calendar", 34);
      add.addActionListener(e -> showChoicePopup(add, new String[] {"Google Calendar", "Other calendar app"}, null, 220, true, pick -> {
        if (pick.equals("Google Calendar")) Platform.open(CalendarExport.googleUrl(name, at.toInstant()));
        else openInCalendarApp(List.of(calendarEvent(ce)));
      }));
      JPanel side = new JPanel(new GridBagLayout());
      side.setOpaque(false);
      side.add(add);
      card.add(side, BorderLayout.EAST);
      // Room for the names beside the button.
      thumb.setPreferredSize(Theme.dim(92, 62));
      ((BorderLayout) card.getLayout()).setHgap(10);
    }
    card.setToolTipText(Theme.plain(name));
    card.getAccessibleContext().setAccessibleName(name);
    Runnable open = () -> {
      MediaCatalog.EpisodeItem ep = null;
      for (MediaCatalog.EpisodeItem e : MediaCatalog.episodesFor(ce.show(), r.season())) {
        if (e.episode() == r.episode()) ep = e;
      }
      showDetailsPage(ce.show(), r.season(), ep);
    };
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { card.setColors(Theme.alpha(Theme.TEXT, 30), null, null); }
      @Override public void mouseExited(MouseEvent e) { card.setColors(card.isFocusOwner() ? Theme.alpha(Theme.TEXT, 30) : base, null, null); }
      @Override public void mouseClicked(MouseEvent e) { open.run(); }
    });
    card.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) { card.setColors(Theme.alpha(Theme.TEXT, 30), null, Theme.GOLD); }
      @Override public void focusLost(java.awt.event.FocusEvent e) { card.setColors(base, null, null); }
    });
    card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "open");
    card.getActionMap().put("open", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { open.run(); }
    });
    return card;
  }

  private static CalendarExport.Event calendarEvent(CalendarEpisode ce) {
    Cinemeta.Release r = ce.release();
    return CalendarExport.event(ce.show().id(), LocalTitles.of(ce.show()), r.season(), r.episode(), r.title(), r.released());
  }

  /** Hands the episodes to the system's calendar app as an .ics file. */
  private void openInCalendarApp(List<CalendarExport.Event> events) {
    try {
      Path file = CONFIG_DIR.resolve("calendar").resolve("CosmiStream.ics");
      Files.createDirectories(file.getParent());
      Files.writeString(file, CalendarExport.ics(events, java.time.Instant.now()));
      if (Platform.open(file.toString())) return;
    } catch (IOException e) {
      System.err.println("calendar file: " + e.getMessage());
    }
    toast("No calendar app could be opened.", null, null);
  }

  /** Google Calendar takes many events only as a file, on its import page. */
  private void importToGoogleCalendar(List<CalendarExport.Event> events) {
    Path dest = FilePicker.saveFile(frame, "Add all upcoming episodes to your calendar", writableBackupDir().toPath(),
        "CosmiStream.ics", "iCalendar (*.ics)", "ics");
    if (dest == null) return;
    try {
      Files.writeString(dest, CalendarExport.ics(events, java.time.Instant.now()));
    } catch (IOException e) {
      System.err.println("calendar file: " + e.getMessage());
      toast("The calendar file couldn't be saved there.", null, null);
      return;
    }
    Platform.open("https://calendar.google.com/calendar/r/settings/export");
    toast("In Google Calendar, import the file you just saved.", null, null);
  }

  /** Release posters inside a calendar day; as tall as the cell allows, scrolling sideways when many. */
  private static final class PosterStrip extends JPanel implements Scrollable {
    private static final int GAP = 6;
    private final List<List<CalendarEpisode>> groups;
    private int laidOutHeight = -1;

    PosterStrip(List<List<CalendarEpisode>> groups) {
      this.groups = groups;
      setOpaque(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private int posterH() { return Math.max(24, getHeight() > 0 ? getHeight() - 8 : 80); }

    private int posterW() { return (int) Math.round(posterH() / 1.45); }

    @Override public Dimension getPreferredSize() {
      return new Dimension(groups.size() * (posterW() + GAP), Theme.s(80));
    }

    @Override public void setBounds(int x, int y, int w, int h) {
      super.setBounds(x, y, w, h);
      if (h != laidOutHeight) {
        laidOutHeight = h;
        SwingUtilities.invokeLater(this::revalidate);
      }
    }

    @Override public String getToolTipText(MouseEvent e) {
      int i = e.getX() / (posterW() + GAP);
      if (i < 0 || i >= groups.size()) return null;
      List<CalendarEpisode> g = groups.get(i);
      StringBuilder tip = new StringBuilder(LocalTitles.of(g.get(0).show()));
      for (CalendarEpisode ce : g) tip.append("  ").append(compactCode(ce.release().season(), ce.release().episode()));
      return tip.toString();
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int h = posterH();
      int w = posterW();
      for (int i = 0; i < groups.size(); i++) {
        List<CalendarEpisode> group = groups.get(i);
        int x = i * (w + GAP);
        Graphics2D p2 = (Graphics2D) g2.create();
        p2.clip(new RoundRectangle2D.Float(x, 0, w, h, 8, 8));
        paintArt(p2, group.get(0).show(), x, 0, w, h, false);
        if (group.size() > 1) {
          String n = "\u00D7" + group.size();
          p2.setFont(Theme.font(Font.BOLD, 11f));
          FontMetrics fm = p2.getFontMetrics();
          int bw = fm.stringWidth(n) + 10;
          p2.setColor(new Color(0, 0, 0, 170));
          p2.fillRoundRect(x + w - bw - 3, h - 21, bw, 18, 8, 8);
          p2.setColor(Color.WHITE);
          p2.drawString(n, x + w - bw - 3 + 5, h - 21 + (18 + fm.getAscent() - fm.getDescent()) / 2);
        }
        p2.dispose();
      }
      g2.dispose();
    }

    @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
    @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return posterW() + GAP; }
    @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return r.width; }
    @Override public boolean getScrollableTracksViewportWidth() { return false; }
    @Override public boolean getScrollableTracksViewportHeight() { return true; }
  }

  /** Live TV page (iptv-org country / category lists, favourites, Pluto TV, own playlists). */
  private JComponent buildIptvPage() {
    return liveTv.buildPage();
  }

  private static String titleCase(String s) {
    if (s == null || s.isEmpty()) return s;
    String lower = s.toLowerCase(Locale.ROOT).replace('_', ' ');
    StringBuilder sb = new StringBuilder();
    for (String w : lower.split(" ")) {
      if (w.isEmpty()) continue;
      if (sb.length() > 0) sb.append(' ');
      sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
    }
    return sb.toString();
  }

  /** Add-ons manager: dropdown toolbar, add button, search, addon cards. */
  private JComponent buildAddonsPage() {
    JPanel root = pageRoot();

    JPanel top = new JPanel(new BorderLayout(16, 0));
    top.setOpaque(false);

    boolean web = "Web Sources".equals(addonTab);
    boolean cs = "CloudStream".equals(addonTab);
    boolean market = "Marketplace".equals(addonTab);
    List<String> typeOpts = new ArrayList<>(List.of("All"));
    if (web) {
      for (MediaCatalog.WebSourceItem s : webSources) if (!typeOpts.contains(s.category())) typeOpts.add(s.category());
    } else if (cs) {
      for (String lCode : List.of("en", "tr", "de", "es", "fr", "pt", "ru", "ar", "it", "ja", "ko")) typeOpts.add(lCode);
    } else {
      for (MediaCatalog.AddonItem a : addons) for (String c : a.caps()) if (!typeOpts.contains(titleCase(c))) typeOpts.add(titleCase(c));
    }
    if (!typeOpts.contains(addonTypeFilter)) addonTypeFilter = "All";

    JPanel leftBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    leftBar.setOpaque(false);
    leftBar.setBorder(Theme.pad(0, -10, 0, 0));
    String[] addonTabs = Libre.ENABLED ? new String[]{"Installed", "Marketplace", "Web Sources", "Community", "Stremio Addons"}
        : new String[]{"Installed", "Marketplace", "CloudStream", "Web Sources", "Community", "Stremio Addons"};
    if (Libre.ENABLED && "CloudStream".equals(addonTab)) addonTab = "Installed";
    leftBar.add(dropdownPill(addonTabs, addonTab, 210, v -> {
      addonTab = v;
      addonTypeFilter = "All";
      putPage(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    }));
    if (!market) leftBar.add(dropdownPill(typeOpts.toArray(new String[0]), addonTypeFilter, 170, v -> {
      addonTypeFilter = v;
      putPage(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    }));

    JPanel rightBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
    rightBar.setOpaque(false);
    JComponent upload = null;
    AbstractButton uploadSmall = null; // the same as a round icon, when the bar is too narrow for every label
    Theme.PillButton addAddonBtn = new Theme.PillButton(
        cs ? "Add CloudStream repo" : web ? "Add web source" : "Add addon",
        // Next to the Marketplace button, that one is the gold one.
        web ? Theme.PillButton.Style.PRIMARY_GOLD : Theme.PillButton.Style.OUTLINE).withIcon(Theme.Icon.PLUS);
    addAddonBtn.setBorder(Theme.pad(11, 18, 11, 22));
    addAddonBtn.addActionListener(e -> {
      if (cs) openAddCloudStreamRepoModal(null);
      else if (web) openAddWebSourceModal();
      else openAddAddonModal();
    });
    if (cs) {
      Theme.PillButton cs3Btn = new Theme.PillButton("Upload .cs3", Theme.PillButton.Style.OUTLINE)
          .withIcon(Theme.Icon.FOLDER);
      cs3Btn.setBorder(Theme.pad(11, 16, 11, 18));
      cs3Btn.setToolTipText("Import a local CloudStream .cs3 extension archive");
      cs3Btn.addActionListener(e -> uploadCloudStreamCs3());
      rightBar.add(cs3Btn);
      upload = cs3Btn;
      uploadSmall = new Theme.CircleIconButton(Theme.Icon.FOLDER, "Upload .cs3", 42);
      uploadSmall.addActionListener(e -> uploadCloudStreamCs3());
    } else if (!web) {
      Theme.PillButton kodiZipBtn = new Theme.PillButton("Upload Kodi ZIP", Theme.PillButton.Style.OUTLINE)
          .withIcon(Theme.Icon.FOLDER);
      kodiZipBtn.setBorder(Theme.pad(11, 16, 11, 18));
      kodiZipBtn.setToolTipText("Import a Kodi add-on or Kodi repository .zip file");
      kodiZipBtn.addActionListener(e -> uploadKodiZipAddon());
      rightBar.add(kodiZipBtn);
      upload = kodiZipBtn;
      uploadSmall = new Theme.CircleIconButton(Theme.Icon.FOLDER, "Upload Kodi ZIP", 42);
      uploadSmall.addActionListener(e -> uploadKodiZipAddon());
    }
    JTextField sField = placeholderField(addonSearch);
    sField.addActionListener(e -> {
      addonSearch = sField.getText().trim();
      putPage(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    });
    Theme.RoundedPanel sWrap = searchPill(sField, web ? "Search sources" : "Search addons", 250, 42, Theme.SURFACE);
    rightBar.add(addAddonBtn);
    rightBar.add(sWrap);
    if (market) rightBar.removeAll(); // the marketplace has its own search and buttons
    else if (!web) {
      Theme.PillButton browse = new Theme.PillButton("Marketplace", Theme.PillButton.Style.PRIMARY_GOLD)
          .withIcon(Theme.Icon.STORE);
      browse.setBorder(Theme.pad(11, 18, 11, 22));
      browse.addActionListener(e -> openAddonMarketplace(cs ? "CloudStream" : "All"));
      rightBar.add(browse, 0);
      if (upload != null) {
        uploadSmall.setVisible(false);
        rightBar.add(uploadSmall, 1);
        JComponent labelled = upload;
        AbstractButton small = uploadSmall;
        // Too narrow for every label: the upload button becomes a round icon; still too narrow: two rows.
        top.addComponentListener(new java.awt.event.ComponentAdapter() {
          int state = -1;
          @Override public void componentResized(java.awt.event.ComponentEvent e) {
            int left = leftBar.getPreferredSize().width + Theme.s(16);
            boolean wasLabelled = labelled.isVisible();
            labelled.setVisible(true);
            small.setVisible(false);
            int wide = rightBar.getPreferredSize().width;
            labelled.setVisible(false);
            small.setVisible(true);
            int compact = rightBar.getPreferredSize().width;
            int now = left + wide <= top.getWidth() ? 0 : left + compact <= top.getWidth() ? 1 : 2;
            labelled.setVisible(now == 0);
            small.setVisible(now != 0);
            if (now == state && wasLabelled == (now == 0)) return;
            boolean rows = now == 2;
            if (rows != (state == 2) || state < 0) {
              top.remove(leftBar);
              top.remove(rightBar);
              top.add(leftBar, rows ? BorderLayout.NORTH : BorderLayout.WEST);
              top.add(rightBar, rows ? BorderLayout.SOUTH : BorderLayout.EAST);
              ((BorderLayout) top.getLayout()).setVgap(rows ? Theme.s(10) : 0);
            }
            state = now;
            top.revalidate();
            top.repaint();
          }
        });
      }
    }

    top.add(leftBar, BorderLayout.WEST);
    top.add(rightBar, BorderLayout.EAST);

    Theme.ScrollColumn list = new Theme.ScrollColumn();
    list.setBorder(Theme.pad(0, 0, 40, 4));

    String q = addonSearch.toLowerCase();
    if (market) {
      populateMarketplace(list);
    } else if (cs) {
      populateCloudStreamTab(list, q);
    } else if (web) {
      for (int i = 0; i < webSources.size(); i++) {
        final int idx = i;
        MediaCatalog.WebSourceItem src = webSources.get(i);
        boolean qMatch = q.isEmpty() || src.name().toLowerCase().contains(q) || src.category().toLowerCase().contains(q) || src.description().toLowerCase().contains(q);
        boolean tMatch = "All".equals(addonTypeFilter) || src.category().equals(addonTypeFilter);
        if (!qMatch || !tMatch) continue;

        // IHavenoTV and SuperCartoons have built-in pages that play their videos in CosmiStream.
        String inAppPage = "open.ihavenotv".equals(src.id()) ? "Documentaries" : "open.supercartoons".equals(src.id()) ? "Cartoons" : null;
        Theme.PillButton openBtn = new Theme.PillButton("Open",
            inAppPage != null ? Theme.PillButton.Style.OUTLINE : Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.EXTERNAL);
        openBtn.setHorizontalTextPosition(SwingConstants.LEADING);
        openBtn.addActionListener(e -> AutoUpdateClient.openUrl(src.url()));
        List<JComponent> controls = new ArrayList<>();
        if (inAppPage != null) {
          Theme.PillButton browseBtn = new Theme.PillButton(I18n.t("Browse in app"), Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLAY);
          browseBtn.addActionListener(e -> navigateTo(inAppPage));
          controls.add(browseBtn);
        }
        if (!src.builtIn()) {
          Theme.PillButton rmBtn = new Theme.PillButton("Remove", Theme.PillButton.Style.OUTLINE).compact();
          rmBtn.addActionListener(e -> {
            webSources.remove(idx);
            saveCustomWebSources();
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
          controls.add(rmBtn);
        }
        controls.add(openBtn);
        list.add(addonCard(Theme.Icon.GLOBE, src.name(), src.url(),
            List.of(src.category(), src.builtIn() ? "Open Web" : "Custom"),
            inAppPage != null ? "Plays in CosmiStream" : "Web page", src.description(), controls));
        list.add(Box.createVerticalStrut(12));
      }
    } else {
      if ("Installed".equals(addonTab)) {
        for (StremioAddons.Addon sa : new ArrayList<>(stremioAddons)) {
          List<String> caps = new ArrayList<>();
          for (String r : sa.resources()) caps.add(titleCase(r));
          boolean qMatch = q.isEmpty() || sa.name().toLowerCase().contains(q) || sa.description().toLowerCase().contains(q);
          boolean tMatch = "All".equals(addonTypeFilter) || caps.contains(addonTypeFilter);
          if (!qMatch || !tMatch) continue;
          boolean on = isAddonEnabled(sa);
          List<JComponent> controls = new ArrayList<>();
          Theme.ToggleSwitch toggle = new Theme.ToggleSwitch(on, v -> {
            setAddonEnabled(sa, v);
            savePrefs();
          });
          toggle.setToolTipText("Enable / disable");
          controls.add(toggle);
          Theme.PillButton uninst = new Theme.PillButton("Uninstall", Theme.PillButton.Style.OUTLINE);
          uninst.setBorder(Theme.pad(9, 26, 9, 26));
          uninst.addActionListener(e -> {
            stremioAddons.remove(sa);
            setAddonEnabled(sa, true); // drop it from the disabled list
            saveStremioAddons();
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
          controls.add(uninst);
          list.add(addonCard(Theme.Icon.PUZZLE, sa.name(), "v" + sa.version(),
              List.of(on ? "Enabled" : "Disabled", "Stremio"),
              String.join("  ·  ", caps), sa.description().isBlank() ? sa.manifestUrl() : sa.description(), controls));
          list.add(Box.createVerticalStrut(12));
        }
        for (KodiZipAddons.KodiZipAddon kz : KodiZipAddons.loadInstalled(CONFIG_DIR)) {
          boolean qMatch = q.isEmpty() || kz.name().toLowerCase().contains(q)
              || kz.id().toLowerCase().contains(q) || kz.description().toLowerCase().contains(q);
          boolean tMatch = "All".equals(addonTypeFilter) || "Kodi".equalsIgnoreCase(addonTypeFilter);
          if (!qMatch || !tMatch) continue;
          List<JComponent> controls = new ArrayList<>();
          Theme.ToggleSwitch toggle = new Theme.ToggleSwitch(kz.enabled(), v -> {
            try {
              KodiZipAddons.update(CONFIG_DIR, all -> all.stream()
                  .map(i -> i.id().equalsIgnoreCase(kz.id()) ? i.withEnabled(v) : i).toList());
            } catch (IOException ignored) {}
            if (kz.isRepository()) loadMarketplace(true);
          });
          toggle.setToolTipText("Enable / disable");
          controls.add(toggle);
          Theme.PillButton openInApp = new Theme.PillButton("Open", Theme.PillButton.Style.PRIMARY_GOLD).compact();
          openInApp.setToolTipText(kz.isVideoPlugin()
              ? "Browse and play this Kodi add-on inside CosmiStream"
              : "Browse this Kodi repository and install add-ons inside CosmiStream");
          openInApp.addActionListener(e -> kodiBrowser.open(kz, "", () -> {
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          }));
          controls.add(openInApp);
          Theme.PillButton uninst = new Theme.PillButton("Remove", Theme.PillButton.Style.OUTLINE);
          uninst.setBorder(Theme.pad(9, 26, 9, 26));
          uninst.addActionListener(e -> {
            try { KodiZipAddons.remove(CONFIG_DIR, kz.id()); } catch (IOException ignored) {}
            if (kz.isRepository()) loadMarketplace(true);
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
          controls.add(uninst);
          String subLine = (kz.provider().isBlank() ? kz.id() : kz.provider() + "  ·  " + kz.id());
          list.add(addonCard(Theme.Icon.TV, kz.name(), kz.version().isBlank() ? "Kodi ZIP" : "v" + kz.version(),
              List.of(kz.enabled() ? "Enabled" : "Disabled", kz.isRepository() ? "Kodi Repo" : "Kodi ZIP"),
              subLine, kz.description().isBlank() ? kz.zipPath() : kz.description(), controls));
          list.add(Box.createVerticalStrut(12));
        }
      }
      for (int i = 0; i < addons.size(); i++) {
        final int idx = i;
        MediaCatalog.AddonItem addon = addons.get(i);
        boolean tabMatch = "Installed".equals(addonTab) ? addon.installed() : addon.category().equalsIgnoreCase(addonTab);
        boolean qMatch = q.isEmpty() || addon.name().toLowerCase().contains(q) || addon.description().toLowerCase().contains(q);
        boolean tMatch = "All".equals(addonTypeFilter) || addon.caps().stream().anyMatch(c -> titleCase(c).equals(addonTypeFilter));
        if (!tabMatch || !qMatch || !tMatch) continue;

        if ("core.jellyfin".equals(addon.id())) {
          // Real integration: status from the saved account, configured in Settings -> Jellyfin.
          boolean on = jellyfin.connected();
          Theme.PillButton cfg = new Theme.PillButton(on ? "Manage" : "Connect", on ? Theme.PillButton.Style.OUTLINE
              : Theme.PillButton.Style.PRIMARY_GOLD);
          cfg.setBorder(Theme.pad(9, 26, 9, 26));
          cfg.addActionListener(e -> openJellyfinSettings());
          list.add(addonCard(Theme.Icon.TV, "Jellyfin", "server",
              List.of(on ? "Connected" : "Not connected"), "Library  \u00B7  Streams  \u00B7  Music  \u00B7  Photos  \u00B7  Books",
              jellyfin.statusLine(), List.of(cfg)));
          list.add(Box.createVerticalStrut(12));
          continue;
        }

        List<JComponent> controls = new ArrayList<>();
        if ("core.introdb".equals(addon.id())) {
          // The one built-in with a real off switch (online skip timestamps); remembered across restarts.
          Theme.ToggleSwitch toggle = new Theme.ToggleSwitch(introDbEnabled(), on -> {
            prefs.setProperty("addon.enabled.core.introdb", Boolean.toString(on));
            savePrefs();
          });
          toggle.setToolTipText("Enable / disable");
          controls.add(toggle);
        } else if (addon.id().startsWith("core.") || addon.id().startsWith("community.")) {
          // Part of the app (configured in Settings): no fake toggle / uninstall.
          JLabel builtIn = new JLabel("Built in");
          builtIn.setFont(Theme.font(Font.BOLD, 12.5f));
          builtIn.setForeground(Theme.TEXT_MUTED);
          controls.add(builtIn);
        } else if (addon.installed()) {
          Theme.ToggleSwitch toggle = new Theme.ToggleSwitch(addon.enabled(), on ->
              addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), addon.category(), true, on))
          );
          toggle.setToolTipText("Enable / disable");
          controls.add(toggle);
          Theme.PillButton uninst = new Theme.PillButton("Uninstall", Theme.PillButton.Style.OUTLINE);
          uninst.setBorder(Theme.pad(9, 26, 9, 26));
          uninst.addActionListener(e -> {
            addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), "Community", false, false));
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
          controls.add(uninst);
        } else {
          Theme.PillButton inst = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD);
          inst.setBorder(Theme.pad(9, 34, 9, 34));
          inst.addActionListener(e -> {
            addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), addon.category(), true, true));
            addonTab = "Installed";
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
          controls.add(inst);
        }
        List<String> types = new ArrayList<>();
        for (String c : addon.caps()) types.add(titleCase(c));
        list.add(addonCard(Theme.Icon.PUZZLE, addon.name(), "v" + addon.version(),
            List.of(addon.installed() ? (addon.enabled() ? "Enabled" : "Disabled") : addon.category()),
            String.join("  ·  ", types), addon.description(), controls));
        list.add(Box.createVerticalStrut(12));
      }
    }
    if (list.getComponentCount() == 0) {
      JLabel empty = new JLabel("No add-ons match this filter.");
      empty.setFont(Theme.font(Font.PLAIN, 15f));
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setBorder(Theme.pad(20, 4, 0, 0));
      list.add(empty);
    }

    root.add(top, BorderLayout.NORTH);
    root.add(Theme.modernScroll(list, false), BorderLayout.CENTER);
    return root;
  }

  private JComponent addonCard(Theme.Icon icon, String name, String version, List<String> tags, String types,
                               String description, List<JComponent> controls) {
    Theme.RoundedPanel row = new Theme.RoundedPanel(20, Theme.SURFACE);
    row.setLayout(new BorderLayout(18, 0));
    row.setBorder(Theme.pad(18, 18, 18, 22));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel tileWrap = new JPanel(new BorderLayout());
    tileWrap.setOpaque(false);
    tileWrap.add(Theme.iconTile(icon, 64, Theme.GOLD), BorderLayout.NORTH);

    JPanel info = new JPanel();
    info.setOpaque(false);
    info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
    JPanel nameRow = new JPanel();
    nameRow.setOpaque(false);
    nameRow.setLayout(new BoxLayout(nameRow, BoxLayout.X_AXIS));
    nameRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel nameLbl = new JLabel(Theme.plain(name));
    nameLbl.setFont(Theme.font(Font.BOLD, 18f));
    nameLbl.setForeground(Theme.TEXT);
    JLabel verLbl = new JLabel(Theme.plain(version));
    verLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    verLbl.setForeground(Theme.TEXT_MUTED);
    nameRow.add(nameLbl);
    nameRow.add(Box.createHorizontalStrut(10));
    nameRow.add(verLbl);
    for (String t : tags) {
      nameRow.add(Box.createHorizontalStrut(8));
      nameRow.add(Theme.badge(t, Theme.SURFACE_ALT, Theme.TEXT_MUTED));
    }
    JLabel typesLbl = new JLabel(Theme.plain(types));
    typesLbl.setFont(Theme.font(Font.BOLD, 12.5f));
    typesLbl.setForeground(Theme.GOLD);
    typesLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel desc = new JLabel(Theme.plain(description));
    desc.setFont(Theme.font(Font.PLAIN, 13.5f));
    desc.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.3f));
    desc.setAlignmentX(Component.LEFT_ALIGNMENT);
    info.add(nameRow);
    info.add(Box.createVerticalStrut(5));
    info.add(typesLbl);
    info.add(Box.createVerticalStrut(7));
    info.add(desc);

    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 0));
    right.setOpaque(false);
    for (JComponent c : controls) right.add(c);
    JPanel rightWrap = new JPanel(new GridBagLayout());
    rightWrap.setOpaque(false);
    rightWrap.add(right);

    row.add(tileWrap, BorderLayout.WEST);
    row.add(info, BorderLayout.CENTER);
    row.add(rightWrap, BorderLayout.EAST);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    row.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { row.setColors(Theme.SURFACE_ALT, null, null); }
      @Override public void mouseExited(MouseEvent e) {
        Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), row);
        if (!new Rectangle(0, 0, row.getWidth(), row.getHeight()).contains(p)) row.setColors(Theme.SURFACE, null, null);
      }
    });
    return row;
  }

  private void openAddAddonModal() {
    openAddAddonModal(null);
  }

  /** Add add-on dialog; {@code prefill} (may be null) is a pasted manifest / stremio:// link. */
  private void openAddAddonModal(String prefill) {
    JDialog dlg = new JDialog(frame, "Add addon", true);

    JTextField urlField = Dialogs.style(new JTextField(prefill != null && !prefill.isBlank() ? prefill.trim() : "https://"));

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.GLASS).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton install = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    install.addActionListener(e -> {
      String u = urlField.getText().trim();
      if (u.isEmpty() || u.equals("https://")) {
        showError("Please enter the add-on's manifest URL.");
        return;
      }
      install.setEnabled(false);
      install.setText("Installing...");
      Thread t = new Thread(() -> {
        StremioAddons.Addon fetched = null;
        String err = null;
        try {
          fetched = StremioAddons.fetchManifest(u);
        } catch (IOException | RuntimeException ex) {
          err = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        }
        StremioAddons.Addon result = fetched;
        String error = err;
        SwingUtilities.invokeLater(() -> {
          if (result == null) {
            install.setEnabled(true);
            install.setText("Install");
            showError("Couldn't install the add-on: " + error);
            return;
          }
          stremioAddons.removeIf(a -> a.manifestUrl().equals(result.manifestUrl()) || a.id().equals(result.id()));
          stremioAddons.add(result);
          setAddonEnabled(result, true);
          saveStremioAddons();
          addonTab = "Installed";
          dlg.dispose();
          putPage(buildAddonsPage(), "Add-ons");
          navigateTo("Add-ons");
          if (!result.providesStreams()) {
            Dialogs.message(frame, Dialogs.Kind.INFO, null, "\"" + result.name() + "\" was installed, but it doesn't provide streams,\n"
                + "so it won't add anything to the Streams list.");
          }
        });
      }, "cosmistream-addon-install");
      t.setDaemon(true);
      t.start();
    });

    JPanel content = Dialogs.chrome(Theme.Icon.PUZZLE, Theme.GOLD, "Add addon",
        "Paste the HTTPS URL of a Stremio-compatible addon manifest.", Dialogs.natural(urlField), null, cancel, install);
    Dialogs.present(dlg, frame, content, 480, 0, install);
  }

  private void openAddWebSourceModal() {
    JDialog dlg = new JDialog(frame, "Add Custom Web Source", true);

    JPanel form = new JPanel(new GridLayout(0, 2, Theme.s(12), Theme.s(10)));
    form.setOpaque(false);
    JTextField nameField = new JTextField();
    JTextField urlField = new JTextField("https://");
    JTextField catField = new JTextField("Web Media");
    JTextField descField = new JTextField("Personal HTTPS media source");
    for (JTextField f : List.of(nameField, urlField, catField, descField)) Dialogs.style(f);
    form.add(new JLabel("Source Name:")); form.add(nameField);
    form.add(new JLabel("HTTPS URL:")); form.add(urlField);
    form.add(new JLabel("Category:")); form.add(catField);
    form.add(new JLabel("Description:")); form.add(descField);

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.GLASS).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Add Source", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      String name = sanitizeProfileName(nameField.getText());
      String url = urlField.getText().trim();
      String cat = sanitizeProfileName(catField.getText());
      String desc = sanitizeProfileName(descField.getText());
      if (name.isEmpty() || !url.startsWith("https://") || url.length() <= 10 || url.contains(" ")) {
        showError("Please enter a source name and valid https:// URL.");
        return;
      }
      String id = "custom." + System.currentTimeMillis();
      webSources.add(new MediaCatalog.WebSourceItem(
          id, name, url, cat.isEmpty() ? "Web Media" : cat,
          desc.isEmpty() ? "User-added HTTPS web source" : desc, false
      ));
      saveCustomWebSources();
      addonTab = "Web Sources";
      dlg.dispose();
      putPage(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    });

    JPanel content = Dialogs.chrome(Theme.Icon.GLOBE, Theme.GOLD, "Add HTTPS Web Source",
        null, Dialogs.natural(form), null, cancel, save);
    Dialogs.present(dlg, frame, content, 500, 0, save);
  }

  // =========================================================================
  // 6. SETTINGS (grouped section list + right detail pane)
  // =========================================================================

  /** Settings navigation: {group, {section, icon, extra search keywords}}. */
  private static final Object[][] SETTINGS_GROUPS = {
      {"Preferences", new Object[][]{
          {"Interface", Theme.Icon.SLIDERS, "navigation layout side rail top bar tv ui 10-foot cinema privacy search history"},
          {"Player", Theme.Icon.PLAY_CIRCLE,
              "playback surround sound hardware accelerated decoding hwdec minimize quit close escape fullscreen skip intro recap credits next episode autoplay countdown resume last source hdr tone map controls hud style upscaling glsl shaders nvidia nis artcnn sony reality creation xr clear image anime4k cas fsrcnnx"},
          {"Streaming", Theme.Icon.GLOBE,
              "streaming server url online https endpoint cache size torrent profile soft fast ultra custom transcode vaapi nvenc"},
          {"Audio & Subtitles", Theme.Icon.GLOBE, "audio subtitles languages dub dublaj altyazı online opensubtitles"},
          {"Metadata", Theme.Icon.DATABASE, "providers tmdb language artwork fanart"},
          {"Sync & Ratings", Theme.Icon.STAR, "ratings mdblist imdb enrichment episode"}}},
      {"Integrations", new Object[][]{
          {"Sources & Add-ons", Theme.Icon.LINK, "sources addons add-ons kodi web stremio scheme handler default protocol"},
          {"Jellyfin", Theme.Icon.TV, "media server libraries sign in emby silo"},
          {"Trackers", Theme.Icon.REPLAY, "trackers trakt scrobble history watchlist up next sync alternatives foss simkl mdblist letterboxd mediatracker ryot yamtrack watcharr webhook self-hosted"},
          {"YouTube", Theme.Icon.PLAY, "yt-dlp sponsorblock quality dislike"}}},
      {"This device", new Object[][]{
          {"Downloads", Theme.Icon.DOWNLOAD, "folder torrents seeding local files parallel"},
          {"About", Theme.Icon.INFO, "version updates check backup restore export import data"}}},
      {"Account", new Object[][]{
          {"Manage Profiles", Theme.Icon.USERS, "profiles avatar name switch add edit"}}},
      {"CosmiStream", new Object[][]{
          {"Themes", Theme.Icon.PALETTE, "look feel dark oled light palette custom colors"},
          {"Marketplace", Theme.Icon.PUZZLE, "community addons add-ons install stremio kodi cloudstream plugins catalog"}}}
  };

  /**
   * The single settings in each section, for the settings search: the rows' English titles, written out because building
   * the sections to look would also start their checks and downloads.
   */
  private static final Map<String, List<String>> SETTINGS_TITLES = Map.ofEntries(
      Map.entry("Interface", List.of(
          "App Language", "UI Mode", "Remote & Controller Navigation", "TV Mode on Plasma Bigscreen",
          "CosmiStream Title Bar", "Navigation Layout", "Clear Search History")),
      Map.entry("Player", List.of(
          "Dolby Vision & HDR10+ mode", "Video Window", "External Player", "Surround sound",
          "Audio passthrough (bitstream)", "Hardware-accelerated decoding", "Pause playback when minimized",
          "Quit on close", "Escape key exit full screen", "Skip Intro", "Skip Recap", "Skip Credits",
          "Resume with Last Source", "Auto-play Next Episode", "Up Next Countdown", "HDR Negotiation Policy",
          "Controls Style", "Video Super Resolution", "Upscaling factor", "mpv VapourSynth Support",
          "VapourSynth Script (.vpy)")),
      Map.entry("Streaming", List.of(
          "TV app (Samsung / LG)", "Serve the CosmiStream TV app", "Pairing PIN", "Cache size", "Torrent profile",
          "Prepare torrents on hover", "Public torrent-index search", "Open router ports", "Custom max connections",
          "Transcode profile")),
      Map.entry("Audio & Subtitles", List.of(
          "Preferred Subtitle Languages", "Preferred Audio Languages", "Auto-load Subtitles", "Size", "Color",
          "Background", "Position", "Bold", "OpenSubtitles v3", "Installed Subtitle Add-ons")),
      Map.entry("Metadata", List.of(
          "Titles, synopses & artwork", "Cast, trailers & biographies", "Metadata Language",
          "Provider API Keys (Optional)")),
      Map.entry("Sync & Ratings", List.of(
          "MDBList Multi-Source Ratings", "Per-Episode Ratings", "Season Posters", "Translate Biographies & Plots",
          "TMDB Enrichment")),
      Map.entry("Sources & Add-ons", List.of(
          "Online Subtitles", "Add-on Manager", "Default stremio:// Handler")),
      Map.entry("Jellyfin", List.of(
          "Add another server", "Stored credentials")),
      Map.entry("Trackers", List.of(
          "FOSS & Self-Hosted Trackers", "Anime", "Cloud Trackers", "Scrobbling", "Watched history",
          "Watchlist & Library", "Up next on Home", "Use your own Trakt API app")),
      Map.entry("YouTube", List.of(
          "yt-dlp", "ffmpeg", "Default quality", "Captions", "Return YouTube Dislike", "SponsorBlock",
          "Subscriptions", "Watch history")),
      Map.entry("Downloads", List.of(
          "Download Folder", "Parallel Downloads", "Seed After Download", "Recently Opened Files", "Play a Local File")),
      Map.entry("About", List.of(
          "Source Code", "Open-source licences", "Application Updates", "Auto-check Updates on Startup",
          "Auto-Backup", "Auto-Backup Schedule", "Backup Password", "Export Backup", "Restore from File",
          "Restore Auto-Backup", "Data Folder")),
      Map.entry("Manage Profiles", List.of(
          "Name and avatar", "Profile Picker")),
      Map.entry("Themes", List.of(
          "Create Custom Theme", "Import Theme JSON", "Export Active Theme", "App Icon", "Profile Screen Background")));

  /** Lower case without accents, so "muzik" finds "M\u00FCzik". */
  private static String foldForSearch(String s) {
    return java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{Mn}+", "").replace('\u0131', 'i');
  }

  private String[] settingsSearchWords() {
    String q = foldForSearch(settingsSearch).trim();
    return q.isEmpty() ? new String[0] : q.split("\\s+");
  }

  /** Settings of {@code sec} the search names, in English or the app language; the section's name may be among the words. */
  private List<String> matchingSettings(String sec) {
    String[] words = settingsSearchWords();
    if (words.length == 0) return List.of();
    String section = foldForSearch(sec + " " + I18n.t(sec));
    List<String> out = new ArrayList<>();
    for (String title : SETTINGS_TITLES.getOrDefault(sec, List.of())) {
      String own = foldForSearch(title + " " + I18n.t(title));
      boolean any = false, all = true;
      for (String w : words) {
        if (own.contains(w)) any = true;
        else if (!section.contains(w)) all = false;
      }
      if (any && all) out.add(title);
    }
    return out;
  }

  /** Opens {@code sec} and points at the setting called {@code title} on it. */
  private void openSetting(String sec, String title) {
    openSettingsSection(sec);
    Theme.ScrollColumn pane = settingsPane;
    SwingUtilities.invokeLater(() -> {
      JLabel label = pane == null ? null : findSettingLabel(pane, I18n.t(title));
      if (label == null) return;
      Rectangle r = SwingUtilities.convertRectangle(label.getParent(), label.getBounds(), pane);
      int view = pane.getVisibleRect().height;
      pane.scrollRectToVisible(new Rectangle(0, Math.max(0, r.y - view / 4), 1, view));
      Color was = label.getForeground();
      label.setForeground(Theme.GOLD);
      Timer back = new Timer(1800, e -> label.setForeground(was));
      back.setRepeats(false);
      back.start();
    });
  }

  private static JLabel findSettingLabel(Container in, String shown) {
    for (Component c : in.getComponents()) {
      if (c instanceof JLabel l && shown.equals(l.getText())) return l;
      if (c instanceof Container ct) {
        JLabel l = findSettingLabel(ct, shown);
        if (l != null) return l;
      }
    }
    return null;
  }

  private Theme.ScrollColumn settingsPane;

  private JComponent buildSettingsPage() {
    JPanel root = new JPanel(new BorderLayout(40, 0));
    root.setOpaque(false);
    root.setBorder(Theme.pad(TOP_INSET + 4, SIDE_PAD, 0, SIDE_PAD));

    // Left: profile header, settings search, flat grouped navigation
    Theme.ScrollColumn leftNav = new Theme.ScrollColumn();
    leftNav.setBorder(Theme.pad(0, 0, 24, 10));
    leftNav.add(settingsProfileHeader());
    leftNav.add(Box.createVerticalStrut(14));

    JPanel navList = new JPanel();
    navList.setOpaque(false);
    navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));
    navList.setAlignmentX(Component.LEFT_ALIGNMENT);

    JTextField search = placeholderField(settingsSearch);
    Theme.RoundedPanel searchWrap = searchPill(search, I18n.t("Search settings"), 300, 46, Theme.SURFACE);
    searchWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
      private void changed() {
        settingsSearch = search.getText();
        fillSettingsNav(navList);
      }
      @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
      @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
      @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }
    });
    search.addActionListener(e -> { // Enter opens the first match
      List<String> hits = matchingSettingsSections();
      if (hits.isEmpty()) return;
      List<String> rows = matchingSettings(hits.get(0));
      if (rows.isEmpty()) openSettingsSection(hits.get(0));
      else openSetting(hits.get(0), rows.get(0));
    });
    leftNav.add(searchWrap);
    leftNav.add(Box.createVerticalStrut(22));
    fillSettingsNav(navList);
    leftNav.add(navList);

    JLabel v1 = new JLabel("CosmiStream v" + AutoUpdateClient.CURRENT_VERSION + "  \u00B7  " + AutoUpdateClient.detectMode());
    v1.setFont(Theme.font(Font.PLAIN, 12f));
    v1.setForeground(Theme.TEXT_DIM);
    v1.setAlignmentX(Component.LEFT_ALIGNMENT);
    v1.setBorder(Theme.pad(4, 18, 0, 0));
    leftNav.add(v1);

    JScrollPane leftScroll = Theme.modernScroll(leftNav, false);
    leftScroll.setPreferredSize(Theme.dim(330, 0));

    // Right: detail pane
    Theme.ScrollColumn pane = new Theme.ScrollColumn();
    settingsPane = pane;
    pane.setBorder(Theme.pad(0, 4, 40, 12));

    switch (activeSettingsSection) {
      case "Themes" -> populateThemeSettings(pane);
      case "Sources & Add-ons" -> populateIntegrationsSettings(pane);
      case "Jellyfin" -> jellyfin.populateSettings(pane);
      case "YouTube" -> youtube.populateSettings(pane);
      case "Trackers" -> trackersUi.populateSettings(pane);
      case "Audio & Subtitles", "Subtitles" -> populateSubtitleSettings(pane);
      case "Metadata" -> populateMetadataPickerSettings(pane);
      case "Sync & Ratings" -> populateSyncRatingsSettings(pane);
      case "Player" -> { populatePlaybackSettings(pane); populatePlayerSettings(pane); }
      case "Streaming" -> populateStreamingSettings(pane);
      case "About" -> populateBackupUpdateSettings(pane);
      case "Downloads" -> populateDownloadSettings(pane);
      case "Manage Profiles" -> populateManageProfilesSettings(pane);
      case "Marketplace" -> populateMarketplaceSettings(pane);
      default -> populateGeneralSettings(pane);
    }

    root.add(leftScroll, BorderLayout.WEST);
    root.add(Theme.modernScroll(pane, false), BorderLayout.CENTER);
    return root;
  }

  /** Sections whose name, keywords or one of their settings match the settings search. */
  private List<String> matchingSettingsSections() {
    String[] words = settingsSearchWords();
    List<String> out = new ArrayList<>();
    for (Object[] group : SETTINGS_GROUPS) {
      String groupName = (String) group[0];
      for (Object[] it : (Object[][]) group[1]) {
        String sec = (String) it[0];
        String hay = foldForSearch(sec + " " + I18n.t(sec) + " " + groupName + " " + I18n.t(groupName) + " " + it[2]);
        boolean all = true;
        for (String w : words) if (!w.isEmpty() && !hay.contains(w)) { all = false; break; }
        if (all || !matchingSettings(sec).isEmpty()) out.add(sec);
      }
    }
    return out;
  }

  private void fillSettingsNav(JPanel nav) {
    nav.removeAll();
    List<String> hits = matchingSettingsSections();
    for (Object[] group : SETTINGS_GROUPS) {
      boolean header = false;
      for (Object[] it : (Object[][]) group[1]) {
        String sec = (String) it[0];
        if (!hits.contains(sec)) continue;
        if (!header) {
          JLabel cap = sectionLabel(I18n.t((String) group[0]));
          cap.setBorder(Theme.pad(0, 18, 0, 0));
          nav.add(cap);
          nav.add(Box.createVerticalStrut(8));
          header = true;
        }
        nav.add(settingsNavRow(sec, (Theme.Icon) it[1], sec.equals(activeSettingsSection)));
        nav.add(Box.createVerticalStrut(2));
        for (String title : matchingSettings(sec)) {
          nav.add(settingsHitRow(sec, title));
          nav.add(Box.createVerticalStrut(2));
        }
      }
      if (header) nav.add(Box.createVerticalStrut(22));
    }
    if (hits.isEmpty()) {
      JLabel none = new JLabel("No settings match \u201C" + settingsSearch.trim() + "\u201D");
      none.putClientProperty("html.disable", Boolean.TRUE);
      none.setFont(Theme.font(Font.PLAIN, 13.5f));
      none.setForeground(Theme.TEXT_MUTED);
      none.setBorder(Theme.pad(0, 18, 22, 0));
      none.setAlignmentX(Component.LEFT_ALIGNMENT);
      nav.add(none);
    }
    nav.revalidate();
    nav.repaint();
  }

  /** Avatar, profile name and a chevron; opens Manage Profiles. */
  private JComponent settingsProfileHeader() {
    Color idle = new Color(0, 0, 0, 0);
    Theme.RoundedPanel head = new Theme.RoundedPanel(20, idle);
    head.setLayout(new BorderLayout(14, 0));
    head.setBorder(Theme.pad(8, 10, 8, 12));
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    head.add(squircleAvatar(profile, 48, Theme.GOLD), BorderLayout.WEST);
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel name = new JLabel(profile); name.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // a name
    name.putClientProperty("html.disable", Boolean.TRUE);
    name.setFont(Theme.font(Font.BOLD, 16f));
    name.setForeground(Theme.TEXT);
    int count = profiles().size();
    JLabel sub = new JLabel("Local profile  \u00B7  " + count + (count == 1 ? " profile" : " profiles"));
    sub.setFont(Theme.font(Font.PLAIN, 13f));
    sub.setForeground(Theme.TEXT_MUTED);
    text.add(Box.createVerticalGlue());
    text.add(name);
    text.add(Box.createVerticalStrut(2));
    text.add(sub);
    text.add(Box.createVerticalGlue());
    head.add(text, BorderLayout.CENTER);
    head.add(Theme.iconLabel(Theme.Icon.CHEVRON_RIGHT, 16, Theme.TEXT_MUTED), BorderLayout.EAST);
    head.setMaximumSize(new Dimension(Theme.s(300), head.getPreferredSize().height));
    head.setToolTipText("Manage profiles");
    head.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { head.setColors(Theme.alpha(Theme.TEXT, 12), null, null); }
      @Override public void mouseExited(MouseEvent e) { head.setColors(idle, null, null); }
      @Override public void mouseClicked(MouseEvent e) { openSettingsSection("Manage Profiles"); }
    });
    return head;
  }

  /** A single setting found by the search, under its section. */
  private JComponent settingsHitRow(String sec, String title) {
    Color idle = new Color(0, 0, 0, 0);
    Theme.RoundedPanel row = new Theme.RoundedPanel(999, idle);
    row.setLayout(new BorderLayout());
    row.setBorder(Theme.pad(8, 54, 8, 16));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JLabel t = new JLabel(I18n.t(title));
    t.setFont(Theme.font(Font.PLAIN, 13.5f));
    t.setForeground(Theme.TEXT);
    row.add(t, BorderLayout.CENTER);
    row.setMaximumSize(new Dimension(Theme.s(300), row.getPreferredSize().height));
    row.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { row.setColors(Theme.alpha(Theme.TEXT, 12), null, null); }
      @Override public void mouseExited(MouseEvent e) { row.setColors(idle, null, null); }
      @Override public void mouseClicked(MouseEvent e) { openSetting(sec, title); }
    });
    return row;
  }

  /** Flat navigation row: icon + label; the selected section is a filled pill. */
  private JComponent settingsNavRow(String sec, Theme.Icon icon, boolean selected) {
    Color base = selected ? Theme.SURFACE : new Color(0, 0, 0, 0);
    Theme.RoundedPanel row = new Theme.RoundedPanel(999, base);
    row.setLayout(new BorderLayout(14, 0));
    row.setBorder(Theme.pad(11, 18, 11, 16));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JComponent ic = Theme.iconLabel(icon, 19, selected ? Theme.GOLD : Theme.TEXT_MUTED);
    ic.setPreferredSize(Theme.dim(22, 22));
    row.add(ic, BorderLayout.WEST);
    // "Jellyfin" stays the section key; the same integration also serves Emby and Silo servers.
    JLabel t = new JLabel("Jellyfin".equals(sec) ? "Jellyfin / Emby / Silo" : I18n.t(sec));
    t.setFont(Theme.font(selected ? Font.BOLD : Font.PLAIN, 15f));
    t.setForeground(selected ? Theme.TEXT : Theme.TEXT_MUTED);
    row.add(t, BorderLayout.CENTER);
    row.setMaximumSize(new Dimension(Theme.s(300), row.getPreferredSize().height));
    row.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) {
        if (!selected) {
          row.setColors(Theme.alpha(Theme.TEXT, 12), null, null);
          t.setForeground(Theme.TEXT);
        }
      }
      @Override public void mouseExited(MouseEvent e) {
        if (!selected) {
          row.setColors(base, null, null);
          t.setForeground(Theme.TEXT_MUTED);
        }
      }
      @Override public void mouseClicked(MouseEvent e) { openSettingsSection(sec); }
    });
    return row;
  }

  private JComponent insetDivider(int leftInset) {
    JComponent d = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        g.setColor(Theme.alpha(Theme.TEXT, 22));
        g.fillRect(leftInset, 0, getWidth() - leftInset, 1);
      }
    };
    d.setPreferredSize(Theme.dim(10, 1));
    d.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(1)));
    d.setAlignmentX(Component.LEFT_ALIGNMENT);
    return d;
  }

  /** Adds the page header for a settings section. */
  void settingsPageHeader(JPanel pane, String title, String subtitle) {
    JPanel h = pageTitle(I18n.t(title), I18n.t(subtitle));
    ((JLabel) h.getComponent(0)).setFont(Theme.font(Font.BOLD, 34f));
    h.setBorder(Theme.pad(0, 4, 0, 0));
    pane.add(h);
    pane.add(Box.createVerticalStrut(30));
  }

  /** Uppercase section label + grouped rounded card; rows are added with {@link #addRow}. */
  Theme.RoundedPanel settingsCard(JPanel pane, String label) {
    pane.add(settingsHeading(I18n.t(label)));
    pane.add(Box.createVerticalStrut(12));
    Theme.RoundedPanel card = new Theme.RoundedPanel(20, Theme.SURFACE) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(Theme.pad(4, 0, 4, 0));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    pane.add(card);
    pane.add(Box.createVerticalStrut(28));
    return card;
  }

  /** Sentence-case section heading above a settings card. */
  JLabel settingsHeading(String label) {
    JLabel h = new JLabel(label);
    h.setFont(Theme.font(Font.BOLD, 17f));
    h.setForeground(Theme.TEXT);
    h.setAlignmentX(Component.LEFT_ALIGNMENT);
    h.setBorder(Theme.pad(0, 4, 0, 0));
    return h;
  }

  void addRow(JPanel card, JComponent row) {
    if (card.getComponentCount() > 0) card.add(insetDivider(20));
    card.add(row);
  }

  JPanel settingsRow(String title, String subtitle, JComponent control) {
    JLabel sub = new JLabel(I18n.t(subtitle));
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    return settingsRow(title, sub, control);
  }

  JPanel settingsRow(String title, JLabel subtitleLabel, JComponent control) {
    JPanel row = new JPanel(new BorderLayout(18, 0));
    row.setOpaque(false);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setBorder(Theme.pad(15, 20, 15, 18));

    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel t = new JLabel(I18n.t(title));
    t.setFont(Theme.font(Font.BOLD, 15f));
    t.setForeground(Theme.TEXT);
    text.add(t);
    text.add(Box.createVerticalStrut(3));
    text.add(subtitleLabel);

    JPanel right = new JPanel(new GridBagLayout());
    right.setOpaque(false);
    right.add(control);

    row.add(text, BorderLayout.CENTER);
    row.add(right, BorderLayout.EAST);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    return row;
  }

  private volatile TvServer tvServer;
  private TvServer.Devices tvDevices;

  /** The TVs paired with this PC (one list for the app's lifetime, so a restarted server keeps it). */
  private synchronized TvServer.Devices tvDevices() {
    if (tvDevices == null) tvDevices = new TvServer.Devices(CONFIG_DIR.resolve("tv_devices.json"));
    return tvDevices;
  }

  private void startTvServer(boolean showErrors) {
    if (tvServer != null) return;
    String pin = prefs.getProperty(TvServer.PREF_PIN, "");
    // Apps before 0.7.3 sent the PIN in clear text, so a PIN from then is replaced once. Paired TVs don't need it.
    if (!pin.matches("\\d{6}") || !"true".equals(prefs.getProperty("tvserver.pinSealed"))) {
      pin = TvServer.newPin();
      prefs.setProperty(TvServer.PREF_PIN, pin);
      prefs.setProperty("tvserver.pinSealed", "true");
      savePrefs();
    }
    try {
      tvServer = TvServer.start(pin, tvDevices(), () -> new ArrayList<>(stremioAddons));
    } catch (IOException | RuntimeException e) {
      if (showErrors) showError("Couldn't start the TV app server on port " + TvServer.PORT + ":\n" + e.getMessage());
    } catch (LinkageError e) {
      // A Java runtime without the jdk.httpserver module (older AppImage builds).
      if (showErrors) showError("This CosmiStream build's Java runtime has no HTTP server module (jdk.httpserver), "
          + "so the TV app server can't run. Builds from 0.5.3 on include it.");
    }
  }

  private void stopTvServer() {
    TvServer t = tvServer;
    tvServer = null;
    if (t != null) t.stop();
  }

  /** A value the user can select and copy (a read-only, borderless field), with a Copy button when [copy]. */
  private JComponent copyableValue(String value, boolean copy) {
    JTextField f = new JTextField(value);
    f.setEditable(false);
    f.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
    f.setOpaque(false);
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.TEXT);
    f.setSelectionColor(Theme.alpha(Theme.GOLD, 110));
    f.setSelectedTextColor(Theme.TEXT);
    f.setFont(new Font(Font.MONOSPACED, Font.BOLD, Math.round(Theme.s(15))));
    f.setColumns(Math.max(6, value.length()));
    f.setMaximumSize(f.getPreferredSize());
    f.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) { f.selectAll(); }
    });
    JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
    row.setOpaque(false);
    row.add(f);
    if (copy) {
      Theme.PillButton c = new Theme.PillButton("Copy", Theme.PillButton.Style.OUTLINE).compact();
      c.addActionListener(e -> {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(value), null);
        toast(I18n.t("Copied") + " " + value, null, null);
      });
      row.add(c);
    }
    row.setAlignmentX(Component.RIGHT_ALIGNMENT);
    return row;
  }

  /** "192.168.1.20:11475" for each IPv4 home-network address of this PC. */
  static List<String> lanAddresses() {
    List<String> out = new ArrayList<>();
    try {
      for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
        if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
        // Docker / VM / container bridges (docker0's 172.17.0.1 …) are not reachable from the TV.
        String n = ni.getName().toLowerCase(java.util.Locale.ROOT);
        if (n.startsWith("docker") || n.startsWith("br-") || n.startsWith("veth") || n.startsWith("virbr")
            || n.startsWith("vmnet") || n.startsWith("vboxnet") || n.startsWith("lxc") || n.startsWith("cni")
            || n.startsWith("flannel") || n.startsWith("podman")) continue;
        for (java.net.InetAddress a : java.util.Collections.list(ni.getInetAddresses())) {
          if (a instanceof java.net.Inet4Address && a.isSiteLocalAddress()) out.add(a.getHostAddress() + ":" + TvServer.PORT);
        }
      }
    } catch (java.net.SocketException ignored) {
    }
    if (out.isEmpty()) out.add("(no home-network address found)");
    return out;
  }

  Theme.ToggleSwitch prefToggle(String key, String def) {
    return new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty(key, def)),
        on -> { prefs.setProperty(key, Boolean.toString(on)); savePrefs(); }
    );
  }

  JComponent prefChoice(String[] opts, String key, String def) {
    return choiceValue(opts, prefs.getProperty(key, def), v -> { prefs.setProperty(key, v); savePrefs(); });
  }

  private void populateGeneralSettings(JPanel pane) {
    settingsPageHeader(pane, "Interface", "Saved on this device");

    Theme.RoundedPanel display = settingsCard(pane, "Display");
    int[] zoomSteps = new int[25];
    for (int i = 0; i < zoomSteps.length; i++) zoomSteps[i] = 80 + i * 5;
    addRow(display, scaleSliderRow("Interface Zoom", "Text, icons and spacing", "ui.zoom",
        Math.round(autoZoom() * 100), zoomSteps, new int[]{80, 100, 125, 150, 175, 200}));
    int[] textSteps = new int[16];
    for (int i = 0; i < textSteps.length; i++) textSteps[i] = 100 + i * 5;
    addRow(display, scaleSliderRow("Text Size", "Extra, on top of the zoom", "ui.textExtra",
        100, textSteps, new int[]{100, 125, 150, 175}));

    Theme.RoundedPanel ui = settingsCard(pane, "Layout");
    addRow(ui, settingsRow("App Language", "Automatically follows your device's language",
        choiceValue(I18n.languageChoices(), I18n.currentChoiceLabel(), v -> {
          String code = I18n.codeForChoiceLabel(v);
          prefs.setProperty(I18n.PREF_KEY, code);
          I18n.applyPref(code, Locale.getDefault());
          savePrefs();
          showShell();
        })));
    addRow(ui, settingsRow("UI Mode", "Standard desktop layout or 10-foot TV cinema mode (Ctrl+Shift+T)",
        choiceValue(new String[]{"Desktop", "TV (10-foot)"}, isTvUi() ? "TV (10-foot)" : "Desktop", v -> {
          setTvUi("TV (10-foot)".equals(v));
        })));
    addRow(ui, settingsRow("Remote & Controller Navigation",
        "Arrow keys move a focus ring, Enter opens, Esc goes back (TV remotes, game controllers, air remotes). Auto: in TV mode",
        prefChoice(new String[]{"Auto", "On", "Off"}, "ui.remoteNav", "Auto")));
    if (RemoteNav.isPlasmaBigscreen()) {
      addRow(ui, settingsRow("TV Mode on Plasma Bigscreen", "Start in the 10-foot TV UI, fullscreen, when running in Plasma Bigscreen",
          prefToggle("ui.bigscreenAuto", "true")));
    }
    if (WindowDecorations.optional()) {
      addRow(ui, settingsRow("CosmiStream Title Bar",
          "Draw the window's title bar in the app's theme instead of the window manager's. Applies after a restart",
          new Theme.ToggleSwitch(Boolean.parseBoolean(prefs.getProperty(WindowDecorations.PREF, "false")), on -> {
            prefs.setProperty(WindowDecorations.PREF, Boolean.toString(on));
            savePrefs();
            toast("Title bar: restart CosmiStream to apply", null, null);
          })));
    }
    addRow(ui, settingsRow("Navigation Layout", "Slim icon rail on the left or a top navigation bar (Desktop mode)",
        choiceValue(new String[]{"Side Rail", "Top Bar"}, prefs.getProperty("ui.navLayout", "Side Rail"), v -> {
          prefs.setProperty("ui.navLayout", v);
          savePrefs();
          showShell();
        })));

    Theme.RoundedPanel privacy = settingsCard(pane, "Privacy");
    Theme.PillButton clearSearch = new Theme.PillButton("Clear History", Theme.PillButton.Style.OUTLINE).compact();
    clearSearch.addActionListener(e -> {
      searchQuery = "";
      Dialogs.message(frame, Dialogs.Kind.INFO, null, "Search history cleared.");
    });
    addRow(privacy, settingsRow("Clear Search History", "Remove local search queries from this session", clearSearch));
  }

  private void populateThemeSettings(JPanel pane) {
    settingsPageHeader(pane, "Themes", "Built-in dark, OLED and light themes plus custom JSON palettes");

    pane.add(sectionLabel("Theme Presets"));
    pane.add(Box.createVerticalStrut(12));
    List<Theme.Palette> all = Theme.allThemes();
    JPanel themeGrid = new JPanel(new GridLayout(0, 3, 14, 14));
    themeGrid.setOpaque(false);
    themeGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (Theme.Palette pal : all) {
      themeGrid.add(buildThemeSwatchCard(pal));
    }
    themeGrid.setMaximumSize(new Dimension(Integer.MAX_VALUE, themeGrid.getPreferredSize().height));
    pane.add(themeGrid);
    pane.add(Box.createVerticalStrut(30));

    Theme.RoundedPanel custom = settingsCard(pane, "Custom Themes");
    Theme.PillButton createThemeBtn = new Theme.PillButton("Open Theme Studio", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PALETTE);
    createThemeBtn.addActionListener(e -> openCustomThemeDialog());
    addRow(custom, settingsRow("Create Custom Theme", "Live preview studio with presets, contrast checker & custom colors", createThemeBtn));
    Theme.PillButton importThemeBtn = new Theme.PillButton("Import", Theme.PillButton.Style.OUTLINE).compact();
    importThemeBtn.addActionListener(e -> openImportThemeDialog());
    addRow(custom, settingsRow("Import Theme JSON", "Paste a shared CosmiStream palette", importThemeBtn));
    Theme.PillButton exportThemeBtn = new Theme.PillButton("Export", Theme.PillButton.Style.OUTLINE).compact();
    exportThemeBtn.addActionListener(e -> showExportThemeDialog());
    addRow(custom, settingsRow("Export Active Theme", "Copy \"" + Theme.active().name() + "\" as JSON", exportThemeBtn));

    // ---- App Icon Picker Card ----
    Theme.RoundedPanel iconCard = settingsCard(pane, "App Icon");
    JPanel iconBody = new JPanel();
    iconBody.setOpaque(false);
    iconBody.setLayout(new BoxLayout(iconBody, BoxLayout.Y_AXIS));
    iconBody.setBorder(Theme.pad(14, 18, 16, 18));
    iconBody.setAlignmentX(Component.LEFT_ALIGNMENT);

    String activeIconId = prefs.getProperty("ui.appIcon", "default");
    JPanel iconGrid = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 10));
    iconGrid.setOpaque(false);
    iconGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (String[] st : APP_ICON_STYLES) {
      iconGrid.add(appIconTile(st[0], st[1], st[0].equals(activeIconId)));
    }
    if (loadCustomAppIcon() != null) {
      iconGrid.add(appIconTile("custom", "Custom", "custom".equals(activeIconId)));
    }
    iconBody.add(iconGrid);
    iconBody.add(Box.createVerticalStrut(12));

    JPanel iconActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    iconActions.setOpaque(false);
    iconActions.setAlignmentX(Component.LEFT_ALIGNMENT);
    Theme.PillButton uploadIconBtn = new Theme.PillButton("Upload Custom Icon…", Theme.PillButton.Style.GLASS).compact().withIcon(Theme.Icon.PLUS);
    uploadIconBtn.addActionListener(e -> chooseCustomAppIcon(pane));
    Theme.PillButton resetIconBtn = new Theme.PillButton("Reset to Auto", Theme.PillButton.Style.OUTLINE).compact();
    resetIconBtn.setEnabled(!"default".equals(activeIconId));
    resetIconBtn.addActionListener(e -> {
      applyAppIconStyle("default");
      showShell();
      openSettingsSection("Themes");
    });
    iconActions.add(uploadIconBtn);
    iconActions.add(resetIconBtn);
    if (loadCustomAppIcon() != null) {
      Theme.PillButton removeIconBtn = new Theme.PillButton("Remove Custom", Theme.PillButton.Style.OUTLINE).compact();
      removeIconBtn.setToolTipText("Delete the uploaded icon from this device");
      removeIconBtn.addActionListener(e -> {
        removeCustomAppIcon();
        showShell();
        openSettingsSection("Themes");
      });
      iconActions.add(removeIconBtn);
    }
    JLabel iconNote = new JLabel("Changes the window, taskbar and Alt-Tab icon. Your desktop launcher keeps the installed icon.");
    iconNote.setFont(Theme.font(Font.PLAIN, 12f));
    iconNote.setForeground(Theme.TEXT_MUTED);
    iconNote.setAlignmentX(Component.LEFT_ALIGNMENT);
    iconNote.setBorder(Theme.pad(0, 0, 10, 0));
    iconBody.add(iconNote);
    iconBody.add(iconActions);
    addRow(iconCard, iconBody);

    // ---- Profile Screen background picker ----
    Theme.RoundedPanel gateCard = settingsCard(pane, "Profile Screen Background");
    JPanel gateBody = new JPanel();
    gateBody.setOpaque(false);
    gateBody.setLayout(new BoxLayout(gateBody, BoxLayout.Y_AXIS));
    gateBody.setBorder(Theme.pad(14, 18, 16, 18));

    JLabel gateNote = new JLabel("Shown behind \"Choose a profile\", automatically adapted to your active theme.");
    gateNote.setFont(Theme.font(Font.PLAIN, 12.5f));
    gateNote.setForeground(Theme.TEXT_MUTED);
    gateNote.setAlignmentX(Component.LEFT_ALIGNMENT);
    gateNote.setBorder(Theme.pad(0, 0, 12, 0));
    gateBody.add(gateNote);

    for (String cat : LoginBackdrops.CATEGORIES) {
      JLabel catLbl = new JLabel(I18n.t(cat));
      catLbl.setFont(Theme.font(Font.BOLD, 12.5f));
      catLbl.setForeground(Theme.TEXT_MUTED);
      catLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
      catLbl.setBorder(Theme.pad(6, 2, 8, 0));
      gateBody.add(catLbl);

      JPanel bgGrid = new JPanel(new GridLayout(0, 4, 12, 12));
      bgGrid.setOpaque(false);
      bgGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (LoginBackdrops.Option opt : LoginBackdrops.OPTIONS) {
        if (cat.equals(opt.category())) {
          bgGrid.add(loginBgTile(opt.id(), opt.label(), gateBody));
        }
      }
      gateBody.add(bgGrid);
      gateBody.add(Box.createVerticalStrut(10));
    }

    JPanel gateActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    gateActions.setOpaque(false);
    gateActions.setAlignmentX(Component.LEFT_ALIGNMENT);
    Theme.PillButton previewGateBtn = new Theme.PillButton("Preview Profile Screen", Theme.PillButton.Style.GLASS).compact();
    previewGateBtn.addActionListener(e -> chooseProfile());
    gateActions.add(previewGateBtn);
    gateBody.add(gateActions);
    addRow(gateCard, gateBody);
  }

  private JComponent loginBgTile(String id, String label, JComponent groupContainer) {
    BufferedImage thumb = new BufferedImage(224, 126, BufferedImage.TYPE_INT_RGB);
    Graphics2D tg = thumb.createGraphics();
    LoginBackdrops.paint(tg, id, thumb.getWidth(), thumb.getHeight());
    tg.dispose();

    boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        boolean selected = id.equals(activeLoginBgId());
        int w = getWidth();
        int pad = 4;
        int pw = w - pad * 2;
        int ph = Math.max(60, (int) Math.round(pw * 9.0 / 16.0));
        Shape clip = new RoundRectangle2D.Float(pad, pad, pw, ph, 14, 14);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(clip);
        a.drawImage(thumb, pad, pad, pw, ph, null);
        a.dispose();
        if (selected) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Float(pad - 1.5f, pad - 1.5f, pw + 3f, ph + 3f, 16, 16));
          g2.fillOval(pad + pw - 22, pad + 8, 16, 16);
          Theme.drawIcon(g2, Theme.Icon.CHECK, pad + pw - 19, pad + 11, 10, Theme.NAVY_TEXT);
        } else {
          g2.setColor(hov[0] ? Theme.BORDER_STRONG : Theme.BORDER);
          g2.setStroke(new BasicStroke(1.2f));
          g2.draw(new RoundRectangle2D.Float(pad, pad, pw, ph, 14, 14));
        }
        g2.setFont(Theme.font(selected ? Font.BOLD : Font.PLAIN, 12f));
        g2.setColor(selected ? Theme.GOLD : Theme.TEXT_MUTED);
        FontMetrics fm = g2.getFontMetrics();
        String t = I18n.t(label);
        g2.drawString(t, (w - fm.stringWidth(t)) / 2f, pad + ph + fm.getAscent() + 7);
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() {
        return new Dimension(Theme.s(190), Theme.s(134));
      }
    };
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        prefs.setProperty("ui.loginBg", id);
        savePrefs();
        groupContainer.repaint();
      }
    });
    return c;
  }

  private JComponent appIconTile(String id, String label, boolean selected) {
    BufferedImage art = renderIconStyle(id, 96);
    boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth();
        int s = Theme.s(60);
        int x = (w - s) / 2;
        int y = 6;
        Shape clip = new RoundRectangle2D.Float(x, y, s, s, 18, 18);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(clip);
        a.drawImage(art, x, y, s, s, null);
        a.dispose();
        if (selected) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.8f));
          g2.draw(new RoundRectangle2D.Float(x - 2, y - 2, s + 4, s + 4, 20, 20));
          g2.fillOval(x + s - 14, y + s - 14, 18, 18);
          Theme.drawIcon(g2, Theme.Icon.CHECK, x + s - 11, y + s - 11, 12, Color.BLACK);
        } else if (hov[0]) {
          g2.setColor(Theme.alpha(Theme.TEXT, 150));
          g2.setStroke(new BasicStroke(1.8f));
          g2.draw(new RoundRectangle2D.Float(x - 1, y - 1, s + 2, s + 2, 19, 19));
        }
        g2.setFont(Theme.font(selected ? Font.BOLD : Font.PLAIN, 12f));
        FontMetrics fm = g2.getFontMetrics();
        String shown = ellipsize(label, fm, w - 4);
        g2.setColor(selected ? Theme.GOLD : Theme.TEXT_MUTED);
        g2.drawString(shown, (w - fm.stringWidth(shown)) / 2f, y + s + 19);
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(86, 94));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText("Use " + label + " icon");
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        applyAppIconStyle(id);
        showShell();
        openSettingsSection("Themes");
      }
    });
    return c;
  }

  private void chooseCustomAppIcon(Component parent) {
    List<String> exts = new ArrayList<>();
    Set<String> readable = Set.of(ImageIO.getReaderFileSuffixes());
    for (String ext : List.of("png", "jpg", "jpeg", "gif", "bmp", "webp")) {
      if (readable.contains(ext)) exts.add(ext);
    }
    Path picked = FilePicker.openFile(parent, "Choose custom app icon", null,
        "Images (" + String.join(", ", exts) + ")", exts.toArray(new String[0]));
    if (picked == null) return;
    try {
      BufferedImage img = ImageIO.read(picked.toFile());
      if (img == null) { showError("That file could not be read as an image."); return; }
      BufferedImage sq = squareAvatar(img);
      Files.createDirectories(CONFIG_DIR);
      ImageIO.write(sq, "png", CUSTOM_ICON_FILE.toFile());
      customAppIconCache = sq;
      customAppIconLoaded = true;
      applyAppIconStyle("custom");
      showShell();
      openSettingsSection("Themes");
    } catch (IOException ex) {
      showError("Could not save custom app icon:\n" + ex.getMessage());
    }
  }

  private void populateMetadataPickerSettings(JPanel pane) {
    settingsPageHeader(pane, "Metadata", "Where titles, artwork, cast and ratings come from");

    // Only what the app really does: Cinemeta for catalog data, TMDB (with a key) for cast / trailers / bios.
    Theme.RoundedPanel sourcesCard = settingsCard(pane, "Sources");
    addRow(sourcesCard, settingsRow("Titles, synopses & artwork", "Cinemeta (Stremio's catalog), with metahub posters and backdrops",
        new JLabel("Cinemeta")));
    addRow(sourcesCard, settingsRow("Cast, trailers & biographies", "TMDB, when a TMDB key is set below",
        new JLabel(TmdbClient.usable(tmdbKeyIfEnabled()) ? "TMDB" : "Off")));
    addRow(sourcesCard, settingsRow("Metadata Language", "Language for TMDB cast names, trailers, biographies and search",
        prefChoice(MediaCatalog.METADATA_LANGUAGES, "meta.language", I18n.defaultMetadataLanguage())));

    Theme.RoundedPanel enrichCard = settingsCard(pane, "Keys");
    Theme.PillButton keysBtn = new Theme.PillButton("Configure", Theme.PillButton.Style.OUTLINE).compact();
    keysBtn.addActionListener(e -> openMetadataApiKeysDialog());
    addRow(enrichCard, settingsRow("Provider API Keys (Optional)", "Store personal TMDB or MDBList keys locally", keysBtn));
  }

  private void populateSyncRatingsSettings(JPanel pane) {
    settingsPageHeader(pane, "Sync & Ratings", "Rating sources and catalog enrichment");

    Theme.RoundedPanel ratings = settingsCard(pane, "Ratings");
    addRow(ratings, settingsRow("MDBList Multi-Source Ratings", "Show IMDb, Rotten Tomatoes & Metacritic ratings on detail pages",
        prefToggle("meta.mdblistRatings", "true")));
    addRow(ratings, settingsRow("Per-Episode Ratings", "Display individual episode ratings inside season episode lists",
        prefToggle("meta.episodeRatings", "true")));
    addRow(ratings, settingsRow("Season Posters",
        "Real posters on a series' season tiles: from TMDB with a TMDB key, otherwise from TVmaze (no key needed)",
        prefToggle("meta.seasonPosters", "true")));

    Theme.RoundedPanel enrich = settingsCard(pane, "Enrichment");
    addRow(enrich, settingsRow("Translate Biographies & Plots",
        "Machine-translate English biographies and plot summaries into your language with Google Translate when no "
            + "translated version exists. Off: nothing is sent to Google",
        prefToggle(Translator.PREF, "false")));
    addRow(enrich, settingsRow("TMDB Enrichment", "Enrich add-on catalogs with TMDB translations, cast & ratings",
        prefToggle("meta.tmdbEnrich", "true")));
    Theme.PillButton trackersBtn = new Theme.PillButton("Open", Theme.PillButton.Style.OUTLINE).compact();
    trackersBtn.addActionListener(e -> openSettingsSection("Trackers"));
    List<String> connTrackers = new ArrayList<>();
    if (trakt.signedIn()) connTrackers.add("Trakt" + (trakt.username().isBlank() ? "" : " (" + trakt.username() + ")"));
    connTrackers.addAll(trackers.connectedNames());
    addRow(enrich, settingsRow("Trackers", connTrackers.isEmpty()
        ? "Trakt, MediaTracker, Ryot, Yamtrack, Watcharr (FOSS), Letterboxd, Simkl, MDBList & Webhooks"
        : "Connected: " + String.join(", ", connTrackers), trackersBtn));
  }

  private void populatePlaybackSettings(JPanel pane) {
    settingsPageHeader(pane, "Player", "Which player plays your streams, skipping, Up Next and the video pipeline");

    // Video player: built-in mpv / VLC or an external application
    Theme.RoundedPanel engineCard = settingsCard(pane, "Video player");
    String[] engines = {"Built-in (mpv)", "Built-in (VLC)", "External player"};
    String engine = prefs.getProperty("player.engine", "mpv");
    String engineLabel = "vlc".equals(engine) ? engines[1] : "external".equals(engine) ? engines[2] : engines[0];
    addRow(engineCard, settingsRow("Player",
        "Built-in keeps the HUD, Trakt and resume; mpv falls back to VLC",
        choiceValue(engines, engineLabel, v -> {
          prefs.setProperty("player.engine", v.equals(engines[1]) ? "vlc" : v.equals(engines[2]) ? "external" : "mpv");
          savePrefs();
          openSettingsSection("Player");
        })));
    addRow(engineCard, settingsRow("Dolby Vision & HDR10+ mode",
        "DV / HDR10+ streams use libplacebo (gpu-next) with dynamic per-frame tone mapping: Dolby Vision profiles 5, 7 (with FEL) and 8, and HDR10+ metadata",
        prefToggle("player.dvMode", "true")));
    if ("vlc".equals(engine)) {
      addRow(engineCard, settingsRow("With VLC",
          "Upscaling shaders, VapourSynth, the HDR policy, hardware-decoding options and subtitle styling need mpv",
          new JLabel("")));
    }
    if ("mpv".equals(engine) || (!"vlc".equals(engine) && !"external".equals(engine))) {
      // Wayland / X11 only exist on GNU/Linux, the BSDs and GNU/Hurd. Windows embeds through the window handle;
      // macOS always plays in mpv's own window (there is no way to embed it into a Java window there).
      String[] windows = Platform.isUnixDesktop()
          ? new String[]{"Inside CosmiStream (X11 / XWayland)", "Native Wayland window (HDR / VRR)", "Separate window"}
          : Platform.isWindows()
              ? new String[]{"Inside CosmiStream", "Separate window"}
              : new String[]{"Separate window"};
      String curMode = prefs.getProperty("player.windowMode", "");
      if (curMode.isBlank()) {
        curMode = "false".equalsIgnoreCase(prefs.getProperty("player.embedded", "true")) ? "window" : "embedded";
      }
      String curLabel = "window".equalsIgnoreCase(curMode) || windows.length == 1 ? "Separate window"
          : "wayland".equalsIgnoreCase(curMode) && windows.length == 3 ? windows[1] : windows[0];
      String windowHint = Platform.isUnixDesktop()
          ? "Inside CosmiStream (X11 / XWayland), or native Wayland mpv with HDR / VRR: inside the player on KDE Plasma, Hyprland and Sway, its own window elsewhere"
          : Platform.isWindows()
              ? "Play inside the CosmiStream window, or in mpv's own window (the CosmiStream controls work as a remote)"
              : "On macOS mpv plays in its own window; the CosmiStream controls work as a remote";
      addRow(engineCard, settingsRow("Video Window", windowHint,
          windows.length == 1 ? new JLabel(I18n.t("Separate window")) : choiceValue(windows, curLabel, v -> {
            String mode = v.startsWith("Native Wayland") ? "wayland" : v.equals("Separate window") ? "window" : "embedded";
            prefs.setProperty("player.windowMode", mode);
            prefs.setProperty("player.embedded", Boolean.toString("embedded".equals(mode)));
            savePrefs();
          })));
    }
    if ("external".equals(engine)) {
      addRow(engineCard, settingsRow("External Player",
          "Opens streams in this application. Trakt scrobbling, resume and Up Next only work in the built-in player",
          prefChoice(EXTERNAL_PLAYERS, "player.external", "mpv")));
      if ("Custom command".equals(prefs.getProperty("player.external", "mpv"))) {
        JTextField cmd = placeholderField(prefs.getProperty("player.externalCmd", ""));
        cmd.putClientProperty("placeholder", "e.g. smplayer {url}");
        cmd.setFont(Theme.font(Font.PLAIN, 14f));
        cmd.setForeground(Theme.TEXT);
        cmd.setCaretColor(Theme.GOLD);
        cmd.setOpaque(false);
        cmd.setBorder(BorderFactory.createEmptyBorder());
        Theme.RoundedPanel cmdWrap = new Theme.RoundedPanel(999, Theme.SURFACE_ALT);
        cmdWrap.setLayout(new BorderLayout());
        cmdWrap.setBorder(Theme.pad(9, 18, 9, 18));
        cmdWrap.add(cmd, BorderLayout.CENTER);
        cmdWrap.setPreferredSize(Theme.dim(320, 42));
        Runnable save = () -> {
          prefs.setProperty("player.externalCmd", cmd.getText().trim());
          savePrefs();
        };
        cmd.addActionListener(e -> save.run());
        cmd.addFocusListener(new java.awt.event.FocusAdapter() {
          @Override public void focusLost(java.awt.event.FocusEvent e) { save.run(); }
        });
        addRow(engineCard, settingsRow("Command",
            "Program and arguments; {url} and {title} are replaced (the URL is appended if {url} is missing)", cmdWrap));
      }
    }

    Theme.RoundedPanel playbackCard = settingsCard(pane, "Playback");
    addRow(playbackCard, settingsRow("Surround sound",
        "Play 5.1 / 7.1 when the output supports it (mpv only)",
        prefToggle("player.surroundSound", "true")));
    JPanel formats = passthroughFormats();
    formats.setVisible(Boolean.parseBoolean(prefs.getProperty("player.passthrough", "false")));
    JLabel help = new JLabel(wrapHtml(I18n.t(PASSTHROUGH_HELP), Theme.s(330)));
    help.setFont(Theme.font(Font.PLAIN, 12.5f));
    help.setForeground(Theme.TEXT_MUTED);
    addRow(playbackCard, settingsRow("Audio passthrough (bitstream)", help,
        new Theme.ToggleSwitch(formats.isVisible(), on -> {
          prefs.setProperty("player.passthrough", Boolean.toString(on));
          PlayerOverlay.passthroughRefused = false;
          savePrefs();
          formats.setVisible(on);
          playbackCard.revalidate();
          playbackCard.repaint();
        })));
    playbackCard.add(formats);
    addRow(playbackCard, settingsRow("Hardware-accelerated decoding",
        "Use GPU video decoding (VAAPI / VDPAU / NVDEC) via mpv hwdec=auto-safe",
        prefToggle("player.hwdec", "true")));
    addRow(playbackCard, settingsRow("Pause playback when minimized",
        "Automatically pause video when the CosmiStream window is minimized and resume on restore",
        prefToggle("player.pauseOnMinimize", "false")));

    Theme.RoundedPanel desktopCard = settingsCard(pane, "Desktop app");
    addRow(desktopCard, settingsRow("Quit on close",
        "Exit CosmiStream when closing the window (off minimizes to keep downloads & playback running)",
        prefToggle("app.quitOnClose", "true")));
    addRow(desktopCard, settingsRow("Escape key exit full screen",
        "Pressing Esc while fullscreen exits fullscreen before closing the player",
        prefToggle("player.escExitFullscreen", "true")));

    String[] modes = {"PROMPT", "AUTO_SKIP", "OFF"};
    Theme.RoundedPanel skipCard = settingsCard(pane, "Skip Segments");
    addRow(skipCard, settingsRow("Skip Intro", "Behavior when entering an episode intro", prefChoice(modes, "skip.intro", "PROMPT")));
    addRow(skipCard, settingsRow("Skip Recap", "Behavior when entering \"Previously on\" recaps", prefChoice(modes, "skip.recap", "PROMPT")));
    addRow(skipCard, settingsRow("Skip Credits", "Behavior when end credits begin", prefChoice(modes, "skip.credits", "PROMPT")));

    Theme.RoundedPanel nextCard = settingsCard(pane, "Next Episode");
    addRow(nextCard, settingsRow("Resume with Last Source",
        "Continue watching and Play start the source you used last time, when it is still listed",
        prefToggle("resume.lastSource", "true")));
    addRow(nextCard, settingsRow("Auto-play Next Episode", "Show the Up Next card and auto-advance to the next episode",
        prefToggle("next.autoplay", "true")));
    addRow(nextCard, settingsRow("Up Next Countdown", "Seconds before automatically playing the next episode",
        prefChoice(new String[]{"5", "10", "15", "20"}, "next.countdown", "10")));
  }

  private void populateIntegrationsSettings(JPanel pane) {
    settingsPageHeader(pane, "Sources & Add-ons", "Where CosmiStream finds catalogs, streams and libraries");

    Theme.RoundedPanel card = settingsCard(pane, "Connected Providers");
    Theme.PillButton trackersBtn = new Theme.PillButton("Manage", Theme.PillButton.Style.OUTLINE).compact();
    trackersBtn.addActionListener(e -> openSettingsSection("Trackers"));
    List<String> connTrackers = new ArrayList<>();
    if (trakt.signedIn()) connTrackers.add("Trakt" + (trakt.username().isBlank() ? "" : " (" + trakt.username() + ")"));
    connTrackers.addAll(trackers.connectedNames());
    addRow(card, settingsRow("Trackers", connTrackers.isEmpty()
        ? "Trakt, MediaTracker, Ryot, Yamtrack, Watcharr (FOSS), Letterboxd, Simkl, MDBList & Webhooks"
        : "Connected: " + String.join(", ", connTrackers), trackersBtn));
    Theme.PillButton jfBtn = new Theme.PillButton("Open", Theme.PillButton.Style.OUTLINE).compact();
    jfBtn.addActionListener(e -> openSettingsSection("Jellyfin"));
    addRow(card, settingsRow("Jellyfin / Emby / Silo Server", "Browse and play your own Jellyfin, Emby or Silo media server", jfBtn));
    Theme.PillButton subsBtn = new Theme.PillButton("Open", Theme.PillButton.Style.OUTLINE).compact();
    subsBtn.addActionListener(e -> openSettingsSection("Audio & Subtitles"));
    addRow(card, settingsRow("Online Subtitles", "OpenSubtitles v3 and installed subtitle add-ons", subsBtn));
    Theme.PillButton manageAddons = new Theme.PillButton("Open", Theme.PillButton.Style.OUTLINE).compact();
    manageAddons.addActionListener(e -> navigateTo("Add-ons"));
    addRow(card, settingsRow("Add-on Manager", "Install or toggle catalog, stream and subtitle add-ons (Stremio add-on protocol)", manageAddons));

    // xdg-mime registration is for X11/Wayland desktops. On Windows the app registers its links itself at startup
    // (registerWindowsSchemes); the macOS app bundle declares them in Info.plist.
    if (!Platform.isUnixDesktop()) return;
    Theme.RoundedPanel linksCard = settingsCard(pane, "Stremio Link Recognition");
    String currentHandler = queryStremioSchemeHandler();
    boolean isDefault = "app.cosmistream.CosmiStream.desktop".equals(currentHandler);
    String handlerSub = isDefault
        ? "CosmiStream is registered as your default stremio:// handler — Install buttons on add-on websites open here."
        : (currentHandler == null || currentHandler.isBlank()
            ? "No default app is registered for stremio:// links yet. Register CosmiStream so add-on websites open here."
            : "Currently handled by " + currentHandler + ". Register CosmiStream so add-on Install buttons open here.");
    Theme.PillButton regBtn = new Theme.PillButton(
        isDefault ? "Re-register" : "Set as Default",
        isDefault ? Theme.PillButton.Style.OUTLINE : Theme.PillButton.Style.PRIMARY_GOLD).compact();
    regBtn.addActionListener(e -> {
      regBtn.setEnabled(false);
      Thread t = new Thread(() -> {
        String err = registerAsStremioSchemeHandler();
        SwingUtilities.invokeLater(() -> {
          if (err == null) {
            toast("CosmiStream is now the default handler for stremio:// links", null, null);
          } else {
            showError("Couldn't register stremio:// handler:\n" + err);
          }
          putPage(buildSettingsPage(), "Settings");
        });
      }, "cosmistream-register-scheme");
      t.setDaemon(true);
      t.start();
    });
    addRow(linksCard, settingsRow("Default stremio:// Handler", handlerSub, regBtn));
  }

  private static String queryStremioSchemeHandler() {
    if (AutoUpdateClient.detectMode() == AutoUpdateClient.PackageMode.FLATPAK) return ""; // no host access
    try {
      List<String> cmd = AutoUpdateClient.detectMode() == AutoUpdateClient.PackageMode.FLATPAK
          ? List.of("flatpak-spawn", "--host", "xdg-mime", "query", "default", "x-scheme-handler/stremio")
          : List.of("xdg-mime", "query", "default", "x-scheme-handler/stremio");
      Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
      String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
      return p.waitFor() == 0 ? out : "";
    } catch (Exception ignored) {
      return "";
    }
  }

  /**
   * Registers CosmiStream as the Linux x-scheme-handler/stremio (and cosmistream://) default so
   * "Install" buttons on Stremio add-on configuration pages open directly in CosmiStream.
   */
  private static String registerAsStremioSchemeHandler() {
    try {
      String desktopId = "app.cosmistream.CosmiStream.desktop";
      AutoUpdateClient.PackageMode mode = AutoUpdateClient.detectMode();
      if (mode != AutoUpdateClient.PackageMode.FLATPAK) {
        String execLine = null;
        String appImage = System.getenv("APPIMAGE");
        if (appImage != null && !appImage.isBlank()) {
          execLine = "\"" + appImage.replace("\"", "\\\"") + "\" %U";
        } else {
          Path desktopFile = Paths.get(System.getProperty("user.home"), ".local", "share", "applications", desktopId);
          if (!Files.exists(desktopFile)) {
            execLine = "cosmistream %U";
          }
        }
        if (execLine != null) {
          Path appsDir = Paths.get(System.getProperty("user.home"), ".local", "share", "applications");
          Files.createDirectories(appsDir);
          Path iconDir = Paths.get(System.getProperty("user.home"), ".local", "share", "icons", "hicolor", "256x256", "apps");
          String iconValue = "app.cosmistream.CosmiStream";
          try (InputStream in = CosmiStream.class.getResourceAsStream("/app/cosmistream/icon.png")) {
            if (in != null) {
              Files.createDirectories(iconDir);
              Files.copy(in, iconDir.resolve("app.cosmistream.CosmiStream.png"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
          } catch (IOException ignored) {}
          String entry = "[Desktop Entry]\n"
              + "Type=Application\n"
              + "Name=CosmiStream\n"
              + "Comment=Privacy-first media center\n"
              + "Exec=" + execLine + "\n"
              + "Icon=" + iconValue + "\n"
              + "Categories=AudioVideo;Video;Player;\n"
              + "MimeType=video/x-matroska;video/mp4;video/webm;video/x-msvideo;video/quicktime;audio/flac;audio/x-flac;"
              + "x-scheme-handler/stremio;x-scheme-handler/magnet;x-scheme-handler/cosmistream;"
              + (Libre.ENABLED ? "\n" : "x-scheme-handler/cloudstreamrepo;\n")
              + "Terminal=false\n"
              + "StartupWMClass=app.cosmistream.CosmiStream\n";
          Files.writeString(appsDir.resolve(desktopId), entry, StandardCharsets.UTF_8);
          try {
            new ProcessBuilder("update-desktop-database", appsDir.toString()).start().waitFor();
          } catch (Exception ignored) {}
        }
      }
      String[] schemes = {"x-scheme-handler/stremio", "x-scheme-handler/cosmistream"};
      for (String scheme : schemes) {
        List<String> cmd = mode == AutoUpdateClient.PackageMode.FLATPAK
            ? List.of("flatpak-spawn", "--host", "xdg-mime", "default", desktopId, scheme)
            : List.of("xdg-mime", "default", desktopId, scheme);
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        int code = p.waitFor();
        if (code != 0) return out.isEmpty() ? ("xdg-mime exited with code " + code) : out;
      }
      return null;
    } catch (Exception ex) {
      return ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
    }
  }

  private static final List<String> WINDOWS_SCHEMES = List.of("stremio", "magnet", "cosmistream", "cloudstreamrepo");

  /**
   * Windows, packaged app only (.msi and portable zip): claims the link schemes for this user, without admin rights
   * and never in HKLM. A scheme that another program handles is left to it; our own entry is rewritten when the app
   * has moved. {@link #unregisterWindowsSchemes} takes them away again. Returns the thread doing it, or null.
   */
  private static Thread registerWindowsSchemes() {
    if (!Platform.isWindows()) return null;
    Path root = AutoUpdateClient.windowsAppRoot(); // null when run with java.exe (development)
    if (root == null) return null;
    String command = windowsOpenCommand(root.resolve("CosmiStream.exe").toString());
    Thread t = new Thread(() -> {
      for (String scheme : WINDOWS_SCHEMES) {
        if (Libre.ENABLED && "cloudstreamrepo".equals(scheme)) continue;
        try {
          Path file = Files.createTempFile("cosmistream-scheme-", ".reg");
          try {
            // Read through export and written through import: both are UTF-16 files, so a path with non-ASCII
            // letters and the quotes in the command survive (neither does on reg.exe's command line or console).
            // HKCR is what Windows acts on: this user's entries over the machine's.
            boolean exists = runReg("export", "HKCR\\" + scheme + "\\shell\\open\\command", file.toString(), "/y");
            String current = exists ? regDefaultValue(Files.readString(file, StandardCharsets.UTF_16)) : null;
            if (!shouldClaimScheme(exists, current, command)) continue;
            Files.writeString(file, "\uFEFF" + windowsSchemeReg(scheme, command), StandardCharsets.UTF_16LE);
            if (!runReg("import", file.toString())) System.err.println("Could not register " + scheme + " links");
          } finally {
            Files.deleteIfExists(file);
          }
        } catch (IOException ex) {
          System.err.println("Could not register " + scheme + " links: " + ex.getMessage());
        } catch (InterruptedException ex) {
          return;
        }
      }
    }, "cosmistream-register-schemes");
    t.setDaemon(true);
    t.start();
    return t;
  }

  /**
   * {@code CosmiStream.exe --unregister-links}: removes this user's link entries that {@link #registerWindowsSchemes}
   * wrote for this copy of the app (or for a copy that no longer exists), and nothing else. Run by the Windows
   * uninstaller; by hand before deleting an unpacked portable folder. Returns the exit code.
   */
  private static int unregisterWindowsSchemes() {
    if (!Platform.isWindows()) return 0;
    Path root = AutoUpdateClient.windowsAppRoot();
    if (root == null) return 1;
    String command = windowsOpenCommand(root.resolve("CosmiStream.exe").toString());
    int code = 0;
    for (String scheme : WINDOWS_SCHEMES) {
      try {
        Path file = Files.createTempFile("cosmistream-scheme-", ".reg");
        try {
          String key = "HKCU\\Software\\Classes\\" + scheme; // only ever this user's own entries
          if (!runReg("export", key, file.toString(), "/y")) continue; // not there
          String target = windowsSchemeRemoval(Files.readString(file, StandardCharsets.UTF_16), scheme, command,
              exe -> Files.exists(Path.of(exe)));
          if (target == null) continue;
          if (!runReg("delete", target, "/f")) code = 1;
        } finally {
          Files.deleteIfExists(file);
        }
      } catch (IOException | java.nio.file.InvalidPathException ex) {
        System.err.println("Could not unregister " + scheme + " links: " + ex.getMessage());
        code = 1;
      } catch (InterruptedException ex) {
        return 1;
      }
    }
    return code;
  }

  /**
   * What to delete of an exported {@code HKCU\Software\Classes\<scheme>} key: null (nothing) unless its command is
   * {@code command} or that of a CosmiStream.exe that is gone; the whole key when it holds only what
   * {@link #windowsSchemeReg} writes; else just the command, leaving what something else added.
   */
  static String windowsSchemeRemoval(String reg, String scheme, String command,
      java.util.function.Predicate<String> exists) {
    String base = ("HKEY_CURRENT_USER\\Software\\Classes\\" + scheme).toLowerCase(Locale.ROOT);
    String current = null, section = "";
    boolean onlyOurs = true;
    for (String line : reg.replace("\uFEFF", "").split("\\R")) {
      if (line.isBlank() || line.startsWith("Windows Registry Editor")) continue;
      if (line.startsWith("[")) {
        String name = line.substring(1, line.length() - 1).toLowerCase(Locale.ROOT);
        if (!name.equals(base) && !name.startsWith(base + "\\")) return null;
        section = name.substring(base.length());
        if (!List.of("", "\\shell", "\\shell\\open", "\\shell\\open\\command").contains(section)) onlyOurs = false;
      } else if (section.equals("\\shell\\open\\command") && line.startsWith("@=")) {
        current = regDefaultValue(line);
      } else if (!(section.isEmpty()
          && (line.equalsIgnoreCase("@=\"URL:" + scheme + "\"") || line.equals("\"URL Protocol\"=\"\"")))) {
        onlyOurs = false;
      }
    }
    if (current == null) return null;
    String end = "\" \"%1\"";
    if (!current.equalsIgnoreCase(command)) {
      if (!current.startsWith("\"") || !current.endsWith(end)) return null;
      String exe = current.substring(1, current.length() - end.length());
      if (!exe.toLowerCase(Locale.ROOT).endsWith("\\cosmistream.exe") || exe.contains("\"") || exists.test(exe)) return null;
    }
    String key = "HKCU\\Software\\Classes\\" + scheme;
    return onlyOurs ? key : key + "\\shell\\open\\command";
  }

  private static boolean runReg(String... args) throws IOException, InterruptedException {
    List<String> cmd = new ArrayList<>(List.of(Platform.system32("reg.exe")));
    cmd.addAll(List.of(args));
    Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
    if (p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) return p.exitValue() == 0;
    p.destroyForcibly();
    throw new IOException("reg.exe didn't finish");
  }

  /** What Windows runs for a link: the whole link is the one argument. */
  static String windowsOpenCommand(String exe) { return "\"" + exe + "\" \"%1\""; }

  /** The .reg file (without byte order mark) that makes {@code command} this user's handler of {@code scheme}. */
  static String windowsSchemeReg(String scheme, String command) {
    String key = "[HKEY_CURRENT_USER\\Software\\Classes\\" + scheme;
    return "Windows Registry Editor Version 5.00\r\n\r\n"
        + key + "]\r\n@=\"URL:" + scheme + "\"\r\n\"URL Protocol\"=\"\"\r\n\r\n"
        + key + "\\shell\\open\\command]\r\n@=\"" + command.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\r\n";
  }

  /** The default string value of the first key in an exported .reg file, or null when it has none. */
  static String regDefaultValue(String reg) {
    for (String line : reg.split("\\R")) {
      if (line.length() < 4 || !line.startsWith("@=\"") || !line.endsWith("\"")) continue;
      return line.substring(3, line.length() - 1).replaceAll("\\\\(.)", "$1");
    }
    return null;
  }

  /** Free, or ours from another folder. A handler without a plain command (a Store app) counts as someone else's. */
  static boolean shouldClaimScheme(boolean exists, String current, String command) {
    if (!exists) return true;
    if (current == null || current.equals(command)) return false;
    return current.toLowerCase(Locale.ROOT).contains("\\cosmistream.exe\"");
  }

  /**
   * A link handler is given exactly one argument. Anything after a link was smuggled in through a quote in it (a web
   * page can open these), so it is dropped.
   */
  static String[] onlyTheLink(String[] args) {
    if (args.length < 2) return args;
    String first = args[0].toLowerCase(Locale.ROOT);
    if (first.startsWith("magnet:")) return new String[]{args[0]};
    for (String scheme : WINDOWS_SCHEMES) if (first.startsWith(scheme + ":")) return new String[]{args[0]};
    return args;
  }

  private static final String PROJECT_URL = "https://codefloe.com/BarisBayraktar/CosmiStream";

  // ---- Settings -> Manage Profiles ----------------------------------------------

  private void populateManageProfilesSettings(JPanel pane) {
    settingsPageHeader(pane, "Manage Profiles", "Profiles on this device");

    JPanel tiles = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
    tiles.setOpaque(false);
    tiles.setBorder(Theme.pad(0, -10, 0, 0));
    tiles.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (String name : profiles()) tiles.add(settingsProfileTile(name, name.equals(profile)));
    tiles.add(settingsAddProfileTile());
    tiles.setMaximumSize(new Dimension(Integer.MAX_VALUE, tiles.getPreferredSize().height));
    pane.add(tiles);
    pane.add(Box.createVerticalStrut(30));

    Theme.RoundedPanel current = settingsCard(pane, "Name and avatar");
    JPanel row = new JPanel(new BorderLayout(18, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(16, 20, 16, 18));
    row.add(squircleAvatar(profile, 64, Theme.GOLD), BorderLayout.WEST);
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel n = new JLabel(profile);
    n.putClientProperty("html.disable", Boolean.TRUE);
    n.setFont(Theme.font(Font.BOLD, 18f));
    n.setForeground(Theme.TEXT);
    JLabel sub = new JLabel("Active profile  \u00B7  stored under ~/.config/cosmistream/");
    sub.setFont(Theme.font(Font.PLAIN, 13f));
    sub.setForeground(Theme.TEXT_MUTED);
    text.add(Box.createVerticalGlue());
    text.add(n);
    text.add(Box.createVerticalStrut(4));
    text.add(sub);
    text.add(Box.createVerticalGlue());
    row.add(text, BorderLayout.CENTER);
    Theme.PillButton edit = new Theme.PillButton("Edit Profile", Theme.PillButton.Style.PRIMARY_GOLD).compact()
        .withIcon(Theme.Icon.EDIT);
    edit.addActionListener(e -> openProfileEditor(profile, this::reopenManageProfiles));
    JPanel btnWrap = new JPanel(new GridBagLayout());
    btnWrap.setOpaque(false);
    btnWrap.add(edit);
    row.add(btnWrap, BorderLayout.EAST);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    addRow(current, row);

    Theme.RoundedPanel switching = settingsCard(pane, "Switching");
    Theme.PillButton picker = new Theme.PillButton("Open Picker", Theme.PillButton.Style.OUTLINE).compact();
    picker.addActionListener(e -> chooseProfile());
    addRow(switching, settingsRow("Profile Picker", "The full-screen \u201CWho's watching?\u201D screen", picker));
  }

  /** After a profile edit (rename, avatar, delete): rebuild the shell and come back here. */
  private void reopenManageProfiles() {
    showShell();
    openSettingsSection("Manage Profiles");
  }

  /** Profile tile: avatar + name. The active one is highlighted (click: edit); others switch to that profile. */
  private JComponent settingsProfileTile(String name, boolean active) {
    Color idle = active ? Theme.SURFACE : new Color(0, 0, 0, 0);
    Theme.RoundedPanel tile = new Theme.RoundedPanel(22, idle);
    tile.setLayout(new BoxLayout(tile, BoxLayout.Y_AXIS));
    tile.setBorder(Theme.pad(16, 18, 14, 18));
    tile.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JComponent av = squircleAvatar(name, 84, active ? Theme.GOLD : null);
    av.setAlignmentX(Component.CENTER_ALIGNMENT);
    tile.add(av);
    tile.add(Box.createVerticalStrut(10));
    JLabel n = new JLabel(Theme.plain(name)); n.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // a name
    n.putClientProperty("html.disable", Boolean.TRUE);
    n.setFont(Theme.font(Font.BOLD, 15f));
    n.setForeground(Theme.TEXT);
    n.setAlignmentX(Component.CENTER_ALIGNMENT);
    tile.add(n);
    tile.add(Box.createVerticalStrut(2));
    JLabel role = new JLabel(active ? "Active" : "Switch");
    role.setFont(Theme.font(Font.PLAIN, 12.5f));
    role.setForeground(active ? Theme.GOLD : Theme.TEXT_MUTED);
    role.setAlignmentX(Component.CENTER_ALIGNMENT);
    tile.add(role);
    tile.setToolTipText(active ? "Edit this profile" : "Switch to " + name);
    tile.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { if (!active) tile.setColors(Theme.alpha(Theme.TEXT, 12), null, null); }
      @Override public void mouseExited(MouseEvent e) { if (!active) tile.setColors(idle, null, null); }
      @Override public void mouseClicked(MouseEvent e) {
        if (active) {
          openProfileEditor(name, CosmiStream.this::reopenManageProfiles);
        } else {
          profile = name; // same as picking it in the profile picker
          showShell();
        }
      }
    });
    return tile;
  }

  private JComponent settingsAddProfileTile() {
    Color idle = new Color(0, 0, 0, 0);
    Theme.RoundedPanel tile = new Theme.RoundedPanel(22, idle);
    tile.setLayout(new BoxLayout(tile, BoxLayout.Y_AXIS));
    tile.setBorder(Theme.pad(16, 18, 14, 18));
    tile.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JComponent plus = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(Theme.SURFACE_ALT);
        g2.fill(new Ellipse2D.Double(0, 0, getWidth(), getHeight()));
        Theme.drawIcon(g2, Theme.Icon.PLUS, getWidth() / 2.0 - 14, getHeight() / 2.0 - 14, 28, Theme.TEXT);
        g2.dispose();
      }
    };
    Dimension d = Theme.dim(84, 84);
    plus.setPreferredSize(d);
    plus.setMinimumSize(d);
    plus.setMaximumSize(d);
    plus.setAlignmentX(Component.CENTER_ALIGNMENT);
    tile.add(plus);
    tile.add(Box.createVerticalStrut(10));
    JLabel n = new JLabel("Add profile");
    n.setFont(Theme.font(Font.BOLD, 15f));
    n.setForeground(Theme.TEXT);
    n.setAlignmentX(Component.CENTER_ALIGNMENT);
    tile.add(n);
    tile.add(Box.createVerticalStrut(2));
    JLabel hint = new JLabel(" ");
    hint.setFont(Theme.font(Font.PLAIN, 12.5f));
    hint.setAlignmentX(Component.CENTER_ALIGNMENT);
    tile.add(hint);
    tile.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { tile.setColors(Theme.alpha(Theme.TEXT, 12), null, null); }
      @Override public void mouseExited(MouseEvent e) { tile.setColors(idle, null, null); }
      @Override public void mouseClicked(MouseEvent e) { promptAddProfile(() -> openSettingsSection("Manage Profiles")); }
    });
    return tile;
  }

  /** A settings row with a {@link StepSlider} and an Auto button for a "NNN%" / "Auto" preference. */
  private JPanel scaleSliderRow(String title, String what, String key, int autoPct, int[] steps, int[] labelled) {
    String cur = prefs.getProperty(key, "Auto");
    boolean isAuto = !cur.matches("\\d{2,3}%");
    int curPct = isAuto ? autoPct : Integer.parseInt(cur.replace("%", ""));
    JLabel value = new JLabel(what + "  \u00B7  " + curPct + "%" + (isAuto ? " (Auto)" : ""));
    value.setFont(Theme.font(Font.PLAIN, 12.5f));
    value.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton autoBtn = new Theme.PillButton("Auto", Theme.PillButton.Style.OUTLINE).compact();
    autoBtn.setEnabled(!isAuto);
    autoBtn.setToolTipText("Automatic (" + autoPct + "% here)");
    StepSlider slider = new StepSlider(steps, curPct, labelled, pct -> {
      prefs.setProperty(key, pct + "%");
      savePrefs();
      value.setText(what + "  \u00B7  " + pct + "%");
      autoBtn.setEnabled(true);
      toast(title + " " + pct + "%: restart CosmiStream to apply", null, null);
    });
    autoBtn.addActionListener(e -> {
      prefs.setProperty(key, "Auto");
      savePrefs();
      slider.setValue(autoPct);
      value.setText(what + "  \u00B7  " + autoPct + "% (Auto)");
      autoBtn.setEnabled(false);
      toast(title + " Auto (" + autoPct + "%): restart CosmiStream to apply", null, null);
    });
    JPanel ctl = new JPanel(new FlowLayout(FlowLayout.RIGHT, 14, 0));
    ctl.setOpaque(false);
    ctl.add(slider);
    ctl.add(autoBtn);
    return settingsRow(title, value, ctl);
  }

  /**
   * Discrete slider (Stremio-style "interface zoom"): a pill track with a dot per step, labels above selected steps,
   * the filled part and a knob up to the current value. Click or drag snaps to steps; {@code onCommit} fires on release.
   */
  static final class StepSlider extends JComponent {
    private final int[] steps;
    private final int[] labelled;
    private final java.util.function.IntConsumer onCommit;
    private int index;
    private int committed;

    StepSlider(int[] steps, int value, int[] labelled, java.util.function.IntConsumer onCommit) {
      this.steps = steps;
      this.labelled = labelled;
      this.onCommit = onCommit;
      this.index = nearest(value);
      this.committed = index;
      setPreferredSize(Theme.dim(300, 54));
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFocusable(true);
      MouseAdapter ma = new MouseAdapter() {
        @Override public void mousePressed(MouseEvent e) { pick(e.getX()); }
        @Override public void mouseDragged(MouseEvent e) { pick(e.getX()); }
        @Override public void mouseReleased(MouseEvent e) { commit(); }
      };
      addMouseListener(ma);
      addMouseMotionListener(ma);
      addKeyListener(new java.awt.event.KeyAdapter() {
        @Override public void keyPressed(java.awt.event.KeyEvent e) {
          int k = e.getKeyCode();
          if (k == java.awt.event.KeyEvent.VK_LEFT || k == java.awt.event.KeyEvent.VK_DOWN) move(-1);
          else if (k == java.awt.event.KeyEvent.VK_RIGHT || k == java.awt.event.KeyEvent.VK_UP) move(1);
        }
      });
    }

    void setValue(int value) {
      index = nearest(value);
      committed = index;
      repaint();
    }

    private int nearest(int value) {
      int best = 0;
      for (int i = 1; i < steps.length; i++) {
        if (Math.abs(steps[i] - value) < Math.abs(steps[best] - value)) best = i;
      }
      return best;
    }

    private double trackX0() { return Theme.s(18.0); }
    private double trackX1() { return getWidth() - Theme.s(18.0); }
    private double xOf(int i) { return trackX0() + (trackX1() - trackX0()) * i / (steps.length - 1); }

    private void pick(int x) {
      double t = (x - trackX0()) / (trackX1() - trackX0());
      int i = (int) Math.round(Math.max(0, Math.min(1, t)) * (steps.length - 1));
      if (i != index) {
        index = i;
        repaint();
      }
    }

    private void move(int d) {
      index = Math.max(0, Math.min(steps.length - 1, index + d));
      repaint();
      commit();
    }

    private void commit() {
      if (index == committed) return;
      committed = index;
      onCommit.accept(steps[index]);
    }

    /** Label left edge centred on {@code cx}, kept inside the component. */
    private float labelX(double cx, int w) {
      return (float) Math.max(0, Math.min(getWidth() - w, cx - w / 2.0));
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int h = getHeight();
      double cy = h - Theme.s(16.0);
      double x0 = trackX0();
      double x1 = trackX1();
      // labels: fixed ones (muted) unless they would collide with the selected one, then the selected one (bright)
      g2.setFont(Theme.font(Font.BOLD, 12.5f));
      FontMetrics fm = g2.getFontMetrics();
      String selT = steps[index] + "%";
      double selX = xOf(index);
      int selW = fm.stringWidth(selT);
      float ly = (float) (cy - Theme.s(20.0));
      g2.setColor(Theme.TEXT_MUTED);
      for (int l : labelled) {
        int i = nearest(l);
        if (i == index) continue;
        String t = steps[i] + "%";
        int w = fm.stringWidth(t);
        if (Math.abs(xOf(i) - selX) < (w + selW) / 2.0 + 8) continue;
        g2.drawString(t, labelX(xOf(i), w), ly);
      }
      g2.setColor(Theme.TEXT);
      g2.drawString(selT, labelX(selX, selW), ly);
      // track
      double th = Theme.s(22.0);
      g2.setColor(Theme.SURFACE_ALT);
      g2.fill(new RoundRectangle2D.Double(x0 - th / 2, cy - th / 2, x1 - x0 + th, th, th, th));
      g2.setColor(Theme.GOLD);
      g2.fill(new RoundRectangle2D.Double(x0 - th / 2, cy - th / 2, xOf(index) - x0 + th, th, th, th));
      // step dots
      for (int i = 0; i < steps.length; i++) {
        if (i == index) continue;
        g2.setColor(i < index ? Theme.alpha(Theme.NAVY_TEXT, 120) : Theme.alpha(Theme.TEXT, 70));
        double dr = Theme.s(2.5);
        g2.fill(new Ellipse2D.Double(xOf(i) - dr, cy - dr, dr * 2, dr * 2));
      }
      // knob
      double kr = Theme.s(9.0);
      g2.setColor(Theme.NAVY_TEXT);
      g2.fill(new Ellipse2D.Double(xOf(index) - kr, cy - kr, kr * 2, kr * 2));
      if (isFocusOwner()) {
        g2.setColor(Theme.alpha(Theme.GOLD, 120));
        g2.setStroke(new BasicStroke(2f));
        g2.draw(new Ellipse2D.Double(xOf(index) - kr - 3, cy - kr - 3, kr * 2 + 6, kr * 2 + 6));
      }
      g2.dispose();
    }
  }

  // ---- Settings -> Marketplace ----------------------------------------------------

  private static final String[] MARKET_TYPES = Libre.ENABLED
      ? new String[]{"All", "Streams", "Catalogs", "Subtitles", "Movies", "Series", "TV", "Anime"}
      : new String[]{"All", "CloudStream", "Kodi", "Streams", "Catalogs", "Subtitles", "Movies", "Series", "TV", "Anime"};

  private void populateMarketplaceSettings(JPanel pane) {
    settingsPageHeader(pane, "Marketplace", Libre.ENABLED
        ? "Stremio community & official add-ons plus Kodi's official add-on repository"
        : "Stremio, Kodi and CloudStream add-ons in one search");
    populateMarketplace(pane);
  }

  /** Add-ons -> Marketplace, showing one type of add-on. */
  private void openAddonMarketplace(String type) {
    addonTab = "Marketplace";
    marketType = type;
    marketLimit = 40;
    putPage(buildAddonsPage(), "Add-ons");
    navigateTo("Add-ons");
  }

  private boolean marketInAddons() { return "Add-ons".equals(activePage) && "Marketplace".equals(addonTab); }

  /** Shows the marketplace again after a change of filter, on the page it is open on. */
  private void reopenMarketplace() {
    if (marketInAddons()) openAddonMarketplace(marketType);
    else openSettingsSection("Marketplace");
  }

  /** Redraws the marketplace where it is showing (Add-ons or Settings), without going there. */
  private void refreshMarketplaceIfShowing() {
    if (pageMap.isEmpty()) return;
    if ("Marketplace".equals(activeSettingsSection)) refreshSettingsIfShowing();
    if (!"Marketplace".equals(addonTab) || !pageMap.containsKey("Add-ons")) return;
    putPage(buildAddonsPage(), "Add-ons");
    if ("Add-ons".equals(activePage) && detailsItemId == null && !customPage) {
      pageCards.show(pageHost, "Add-ons");
      pageHost.revalidate();
      pageHost.repaint();
    }
  }

  /** After an install from the marketplace: the Add-ons page lists it, but the marketplace on it keeps its place. */
  private void rebuildAddonsPageBehindMarket() {
    if (pageMap.containsKey("Add-ons") && !marketInAddons()) putPage(buildAddonsPage(), "Add-ons");
  }

  /** The user's CloudStream repositories changed: the marketplace lists their plugins. */
  private void cloudStreamReposChanged() {
    marketReposChanged = marketLoading; // a load that is under way doesn't know them yet
    marketEntries = null;
    marketError = null;
  }

  /** The marketplace itself: filters, search and results. Shown in Settings and on the Add-ons page. */
  private void populateMarketplace(JPanel pane) {
    // Toolbar: view layout + type filter
    Theme.RoundedPanel bar = new Theme.RoundedPanel(22, Theme.SURFACE);
    bar.setLayout(new BorderLayout(12, 0));
    bar.setBorder(Theme.pad(12, 20, 12, 14));
    bar.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel viewLbl = new JLabel("View layout");
    viewLbl.setFont(Theme.font(Font.BOLD, 15f));
    viewLbl.setForeground(Theme.TEXT);
    bar.add(viewLbl, BorderLayout.WEST);
    JPanel barRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    barRight.setOpaque(false);
    JPanel results = new JPanel();
    results.setOpaque(false);
    results.setLayout(new BoxLayout(results, BoxLayout.Y_AXIS));
    results.setAlignmentX(Component.LEFT_ALIGNMENT);
    barRight.add(popupButton("Type:", MARKET_TYPES, marketType, v -> {
      marketType = v;
      marketLimit = 40;
      reopenMarketplace();
    }));
    barRight.add(segmented(new String[]{"Grid", "List"}, marketGrid ? "Grid" : "List", v -> {
      marketGrid = "Grid".equals(v);
      reopenMarketplace();
    }));
    bar.add(barRight, BorderLayout.EAST);
    bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, bar.getPreferredSize().height));
    pane.add(bar);
    pane.add(Box.createVerticalStrut(12));

    // Search (filters in place, keeps focus)
    JTextField search = placeholderField(marketQuery);
    Theme.RoundedPanel searchWrap = searchPill(search, "Search add-ons\u2026", 4000, 50, Theme.SURFACE);
    searchWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
      private void changed() {
        marketQuery = search.getText();
        marketLimit = 40;
        fillMarketResults(results);
      }
      @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { changed(); }
      @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { changed(); }
      @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { changed(); }
    });
    pane.add(searchWrap);
    pane.add(Box.createVerticalStrut(12));

    // Submit / refresh
    Theme.RoundedPanel submit = new Theme.RoundedPanel(22, Theme.SURFACE);
    submit.setLayout(new BorderLayout(12, 0));
    submit.setBorder(Theme.pad(10, 20, 10, 14));
    submit.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel subLbl = new JLabel("Made an add-on? Submit it on stremio-addons.net");
    subLbl.setFont(Theme.font(Font.BOLD, 14.5f));
    subLbl.setForeground(Theme.TEXT);
    submit.add(subLbl, BorderLayout.CENTER);
    JPanel subBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    subBtns.setOpaque(false);
    Theme.PillButton kodiUpload = new Theme.PillButton("Upload Kodi ZIP", Theme.PillButton.Style.PRIMARY_GOLD).compact()
        .withIcon(Theme.Icon.FOLDER);
    kodiUpload.setToolTipText("Import a Kodi add-on or Kodi repository .zip file");
    kodiUpload.addActionListener(e -> uploadKodiZipAddon());
    Theme.PillButton submitBtn = new Theme.PillButton("Submit", Theme.PillButton.Style.OUTLINE).compact()
        .withIcon(Theme.Icon.EXTERNAL);
    submitBtn.addActionListener(e -> AutoUpdateClient.openUrl(AddonMarketplace.SUBMIT_URL));
    Theme.PillButton refresh = new Theme.PillButton("Refresh", Theme.PillButton.Style.OUTLINE).compact()
        .withIcon(Theme.Icon.REPLAY);
    refresh.setEnabled(!marketLoading);
    refresh.addActionListener(e -> loadMarketplace(true));
    subBtns.add(kodiUpload);
    subBtns.add(submitBtn);
    subBtns.add(refresh);
    submit.add(subBtns, BorderLayout.EAST);
    submit.setMaximumSize(new Dimension(Integer.MAX_VALUE, submit.getPreferredSize().height));
    pane.add(submit);
    pane.add(Box.createVerticalStrut(18));

    pane.add(results);
    fillMarketResults(results);
    if (marketEntries == null && !marketLoading && marketError == null) loadMarketplace(false);
  }

  /** Imports a local Kodi add-on or Kodi repository .zip. */
  private void uploadKodiZipAddon() {
    Path zip = FilePicker.openFile(frame, "Upload Kodi Add-on ZIP", null, "Kodi Add-on ZIP (*.zip)", "zip");
    if (zip == null) return;
    if (!confirmAddonTrustOnce("Install a Kodi add-on ZIP?")) return;
    Thread t = new Thread(() -> {
      KodiZipAddons.KodiZipAddon imported = null;
      String err = null;
      try {
        imported = KodiZipAddons.importZip(CONFIG_DIR, zip);
      } catch (IOException | RuntimeException ex) {
        err = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
      }
      KodiZipAddons.KodiZipAddon res = imported;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        if (res == null) {
          showError("Couldn't import Kodi ZIP:\n" + error);
          return;
        }
        if (pageMap.containsKey("Add-ons")) putPage(buildAddonsPage(), "Add-ons");
        if (res.isRepository()) {
          toast("Uploaded Kodi repository \u201C" + res.name() + "\u201D  \u00B7  refreshing Marketplace\u2026", null, null);
          loadMarketplace(true);
        } else {
          toast("Uploaded Kodi add-on \u201C" + res.name() + "\u201D" + (res.version().isBlank() ? "" : " v" + res.version()), null, null);
        }
        if ("Add-ons".equals(activePage) && detailsItemId == null && !customPage) navigateTo("Add-ons");
      });
    }, "cosmistream-kodi-zip");
    t.setDaemon(true);
    t.start();
  }

  /** Renders the Add-ons -> CloudStream tab: added repositories + async extension catalog & installed .cs3 files. */
  private void populateCloudStreamTab(JPanel list, String q) {
    List<CloudStreamRepos.Repo> repos = CloudStreamRepos.loadRepos(CONFIG_DIR);
    List<CloudStreamRepos.Plugin> installed = CloudStreamRepos.loadInstalled(CONFIG_DIR);

    JLabel repoSec = new JLabel("CLOUDSTREAM REPOSITORIES (" + repos.size() + ")");
    repoSec.setFont(Theme.tracked(Font.BOLD, 12.5f, 0.08f));
    repoSec.setForeground(Theme.TEXT_MUTED);
    repoSec.setAlignmentX(Component.LEFT_ALIGNMENT);
    repoSec.setBorder(Theme.pad(4, 4, 10, 0));
    list.add(repoSec);

    if (repos.isEmpty()) {
      Theme.RoundedPanel empty = new Theme.RoundedPanel(18, Theme.SURFACE) {
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
      };
      empty.setLayout(new BoxLayout(empty, BoxLayout.Y_AXIS));
      empty.setBorder(Theme.pad(16, 20, 16, 20));
      empty.setAlignmentX(Component.LEFT_ALIGNMENT);
      JLabel h = new JLabel("No CloudStream repositories added yet");
      h.setFont(Theme.font(Font.BOLD, 15.5f));
      h.setForeground(Theme.TEXT);
      h.setAlignmentX(Component.LEFT_ALIGNMENT);
      empty.add(h);
      empty.add(Box.createVerticalStrut(6));
      empty.add(new RichLines(
          "Click \"Add CloudStream repo\" (or paste a repo.json, plugins.json, or cloudstreamrepo:// link into the top search bar) "
              + "to browse and download CloudStream .cs3 extensions. Built-in video extractors (Vidmoly, OK.ru, Streamtape, "
              + "Doodstream, Filemoon, HLS/MP4 embeds) are always active for Kodi and pasted web links.",
          Theme.font(Font.PLAIN, 13f), Theme.TEXT_MUTED));
      list.add(empty);
      list.add(Box.createVerticalStrut(18));
    } else {
      for (CloudStreamRepos.Repo r : repos) {
        List<JComponent> controls = new ArrayList<>();
        Theme.ToggleSwitch toggle = new Theme.ToggleSwitch(r.enabled(), v -> {
          try {
            CloudStreamRepos.update(CONFIG_DIR, all -> all.stream()
                .map(cur -> cur.url().equalsIgnoreCase(r.url()) ? cur.withEnabled(v) : cur).toList());
          } catch (IOException ignored) {}
          cloudStreamReposChanged();
          putPage(buildAddonsPage(), "Add-ons");
          navigateTo("Add-ons");
        });
        controls.add(toggle);
        Theme.PillButton rm = new Theme.PillButton("Remove", Theme.PillButton.Style.OUTLINE).compact();
        rm.addActionListener(e -> {
          try { CloudStreamRepos.removeRepo(CONFIG_DIR, r.url()); } catch (IOException ignored) {}
          cloudStreamReposChanged();
          putPage(buildAddonsPage(), "Add-ons");
          navigateTo("Add-ons");
        });
        controls.add(rm);
        list.add(addonCard(Theme.Icon.DATABASE, r.name(), "v" + r.manifestVersion(),
            List.of(r.enabled() ? "Enabled" : "Disabled", "CloudStream Repo"),
            r.pluginLists().size() + (r.pluginLists().size() == 1 ? " plugin list" : " plugin lists"),
            r.description().isBlank() ? r.url() : r.description(), controls));
        list.add(Box.createVerticalStrut(10));
      }
      list.add(Box.createVerticalStrut(10));
    }

    // Network setting: Split TLS hello (SNI bypass) for CloudStream sites
    JLabel netSec = new JLabel("NETWORK");
    netSec.setFont(Theme.tracked(Font.BOLD, 12.5f, 0.08f));
    netSec.setForeground(Theme.TEXT_MUTED);
    netSec.setAlignmentX(Component.LEFT_ALIGNMENT);
    netSec.setBorder(Theme.pad(4, 4, 10, 0));
    list.add(netSec);
    Theme.ToggleSwitch sniToggle = new Theme.ToggleSwitch(SniBypass.enabled(), v -> {
      SniBypass.setEnabled(v);
      prefs.setProperty("cloudstream.sniBypass", Boolean.toString(v));
      savePrefs();
    });
    list.add(addonCard(Theme.Icon.GLOBE, "Split TLS hello for CloudStream sites", "",
        List.of("SNI Bypass"), "Network",
        "Gets past ISP hostname (SNI) blocking that resets connections to some streaming sites.",
        List.of(sniToggle)));
    list.add(Box.createVerticalStrut(10));
    // Plugin sandbox status (detection runs a quick bubblewrap / portal probe once, so fill it in off the EDT).
    JPanel sandboxSlot = new JPanel(new BorderLayout());
    sandboxSlot.setOpaque(false);
    sandboxSlot.setAlignmentX(Component.LEFT_ALIGNMENT);
    list.add(sandboxSlot);
    Thread sandboxProbe = new Thread(() -> {
      String id = PluginSandbox.status();
      String text = PluginSandbox.describe();
      boolean ok = PluginSandbox.isolated();
      SwingUtilities.invokeLater(() -> {
        sandboxSlot.add(addonCard(Theme.Icon.INFO, "Plugin sandbox", "",
            List.of(ok ? "Isolated" : "Not isolated", id), "Kodi add-ons & CloudStream plugins", text, List.of()));
        sandboxSlot.revalidate();
        sandboxSlot.repaint();
      });
    }, "cosmistream-sandbox-status");
    sandboxProbe.setDaemon(true);
    sandboxProbe.start();
    list.add(Box.createVerticalStrut(18));

    JLabel extSec = new JLabel("CLOUDSTREAM EXTENSIONS (.CS3)");
    extSec.setFont(Theme.tracked(Font.BOLD, 12.5f, 0.08f));
    extSec.setForeground(Theme.TEXT_MUTED);
    extSec.setAlignmentX(Component.LEFT_ALIGNMENT);
    extSec.setBorder(Theme.pad(4, 4, 10, 0));
    list.add(extSec);

    JPanel catalogSlot = new JPanel();
    catalogSlot.setOpaque(false);
    catalogSlot.setLayout(new BoxLayout(catalogSlot, BoxLayout.Y_AXIS));
    catalogSlot.setAlignmentX(Component.LEFT_ALIGNMENT);
    list.add(catalogSlot);

    Runnable[] renderPlugins = new Runnable[1];
    List<CloudStreamRepos.Plugin>[] loadedRef = new List[]{new ArrayList<>(installed)};
    String[] catalogWarnRef = {""};
    renderPlugins[0] = () -> {
      catalogSlot.removeAll();
      if (!catalogWarnRef[0].isBlank()) {
        JLabel warn = new JLabel(catalogWarnRef[0]);
        warn.setFont(Theme.font(Font.PLAIN, 13f));
        warn.setForeground(Theme.DANGER);
        warn.setAlignmentX(Component.LEFT_ALIGNMENT);
        warn.setBorder(Theme.pad(0, 4, 10, 0));
        catalogSlot.add(warn);
      }
      int shown = 0;
      for (int idx = 0; idx < loadedRef[0].size(); idx++) {
        CloudStreamRepos.Plugin p = loadedRef[0].get(idx);
        boolean qMatch = q.isEmpty()
            || p.name().toLowerCase(Locale.ROOT).contains(q)
            || p.internalName().toLowerCase(Locale.ROOT).contains(q)
            || p.description().toLowerCase(Locale.ROOT).contains(q)
            || p.repoName().toLowerCase(Locale.ROOT).contains(q);
        boolean lMatch = "All".equals(addonTypeFilter)
            || p.language().equalsIgnoreCase(addonTypeFilter);
        if (!qMatch || !lMatch) continue;
        shown++;
        List<String> tags = new ArrayList<>();
        if (p.isInstalled()) tags.add("Downloaded");
        tags.add(p.isOnline() ? "Online" : "Down");
        if (!p.language().isBlank()) tags.add(p.language().toUpperCase(Locale.ROOT));
        if (!p.repoName().isBlank()) tags.add(p.repoName());

        List<JComponent> controls = new ArrayList<>();
        if (p.isInstalled()) {
          Theme.PillButton rm = new Theme.PillButton("Remove", Theme.PillButton.Style.OUTLINE).compact();
          rm.addActionListener(ev -> {
            rm.setEnabled(false);
            rm.setText("Removing\u2026");
            Thread t = new Thread(() -> {
              try {
                CloudStreamRepos.removeInstalledPlugin(CONFIG_DIR, p.internalName());
                SwingUtilities.invokeLater(() -> {
                  toast("Removed " + p.name(), null, null);
                  List<CloudStreamRepos.Plugin> next = new ArrayList<>(loadedRef[0]);
                  for (int j = 0; j < next.size(); j++) {
                    if (next.get(j).internalName().equalsIgnoreCase(p.internalName())) {
                      CloudStreamRepos.Plugin cur = next.get(j);
                      if (cur.url().isBlank()) next.remove(j);
                      else next.set(j, cur.withLocalPath(""));
                      break;
                    }
                  }
                  loadedRef[0] = next;
                  renderPlugins[0].run();
                });
              } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                  rm.setEnabled(true);
                  rm.setText("Remove");
                  showError("Couldn't remove " + p.name() + ":\n" + ex.getMessage());
                });
              }
            }, "cosmistream-cs3-rm");
            t.setDaemon(true);
            t.start();
          });
          controls.add(rm);
        } else if (!p.url().isBlank()) {
          Theme.PillButton dl = new Theme.PillButton("Install .cs3", Theme.PillButton.Style.PRIMARY_GOLD).compact();
          dl.addActionListener(ev -> {
            dl.setEnabled(false);
            dl.setText("Downloading\u2026");
            Thread t = new Thread(() -> {
              try {
                CloudStreamRepos.Plugin saved = CloudStreamRepos.downloadPlugin(CONFIG_DIR, p);
                SwingUtilities.invokeLater(() -> {
                  toast("Downloaded " + saved.name() + " (.cs3)", null, null);
                  List<CloudStreamRepos.Plugin> next = new ArrayList<>(loadedRef[0]);
                  for (int j = 0; j < next.size(); j++) {
                    if (next.get(j).internalName().equalsIgnoreCase(saved.internalName())) {
                      next.set(j, saved);
                      break;
                    }
                  }
                  loadedRef[0] = next;
                  renderPlugins[0].run();
                });
              } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                  dl.setEnabled(true);
                  dl.setText("Install .cs3");
                  showError("Couldn't download " + p.name() + ":\n" + ex.getMessage());
                });
              }
            }, "cosmistream-cs3-dl");
            t.setDaemon(true);
            t.start();
          });
          controls.add(dl);
        }
        String subTypes = p.tvTypes().isEmpty() ? p.internalName() : String.join("  \u00B7  ", p.tvTypes());
        String desc = p.description().isBlank()
            ? (p.authors().isEmpty() ? p.internalName() : "By " + String.join(", ", p.authors()))
            : p.description();
        catalogSlot.add(addonCard(Theme.Icon.PUZZLE, p.name(), "v" + p.version(), tags, subTypes, desc, controls));
        catalogSlot.add(Box.createVerticalStrut(10));
      }
      if (shown == 0) {
        JLabel none = new JLabel(repos.isEmpty()
            ? "Add a CloudStream repository above or upload a local .cs3 archive."
            : "No CloudStream extensions match this filter.");
        none.setFont(Theme.font(Font.PLAIN, 14f));
        none.setForeground(Theme.TEXT_MUTED);
        none.setBorder(Theme.pad(8, 4, 0, 0));
        catalogSlot.add(none);
      }
      catalogSlot.revalidate();
      catalogSlot.repaint();
    };

    if (!repos.isEmpty()) {
      JLabel loading = new JLabel("Fetching CloudStream plugins.json catalog\u2026");
      loading.setFont(Theme.font(Font.PLAIN, 14f));
      loading.setForeground(Theme.GOLD);
      loading.setBorder(Theme.pad(8, 4, 0, 0));
      catalogSlot.add(loading);
      Thread t = new Thread(() -> {
        List<CloudStreamRepos.Plugin> fetched = CloudStreamRepos.fetchCatalog(CONFIG_DIR);
        String warn = CloudStreamRepos.lastCatalogError();
        SwingUtilities.invokeLater(() -> {
          loadedRef[0] = fetched;
          catalogWarnRef[0] = warn == null ? "" : warn;
          renderPlugins[0].run();
        });
      }, "cosmistream-cs-catalog");
      t.setDaemon(true);
      t.start();
    } else {
      renderPlugins[0].run();
    }
  }

  private void openAddCloudStreamRepoModal(String prefill) {
    JDialog dlg = new JDialog(frame, "Add CloudStream Repository", true);

    JTextField urlField = Dialogs.style(new JTextField(prefill != null && !prefill.isBlank() ? prefill.trim() : "https://"));

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.GLASS).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton add = new Theme.PillButton("Add Repository", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    add.addActionListener(e -> {
      String u = urlField.getText().trim();
      if (u.isEmpty() || u.equals("https://")) {
        showError("Please enter a CloudStream repo.json, plugins.json, or cloudstreamrepo:// URL.");
        return;
      }
      if (!confirmAddonTrustOnce("Add a CloudStream repository?")) return;
      add.setEnabled(false);
      add.setText("Adding\u2026");
      Thread t = new Thread(() -> {
        try {
          CloudStreamRepos.Repo repo = CloudStreamRepos.addRepository(CONFIG_DIR, u);
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            cloudStreamReposChanged();
            if ("Settings".equals(activePage) && "Marketplace".equals(activeSettingsSection)) {
              toast("Added CloudStream repo \u201C" + repo.name() + "\u201D", null, null);
              openSettingsSection("Marketplace");
              return;
            }
            if (!marketInAddons()) addonTab = "CloudStream";
            toast("Added CloudStream repo \u201C" + repo.name() + "\u201D", null, null);
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
        } catch (IOException | RuntimeException ex) {
          SwingUtilities.invokeLater(() -> {
            add.setEnabled(true);
            add.setText("Add Repository");
            showError("Couldn't add CloudStream repository:\n" + ex.getMessage());
          });
        }
      }, "cosmistream-cs-add");
      t.setDaemon(true);
      t.start();
    });

    JPanel content = Dialogs.chrome(Theme.Icon.STORE, Theme.GOLD, "Add CloudStream Repository",
        "Paste a repo.json URL, plugins.json URL, or cloudstreamrepo:// link.", Dialogs.natural(urlField), null, cancel, add);
    // Run once the dialog is up (focus moves the caret to the end): a long address must show its host.
    SwingUtilities.invokeLater(() -> urlField.setCaretPosition(0));
    Dialogs.present(dlg, frame, content, 500, 0, add);
  }

  private void uploadCloudStreamCs3() {
    Path file = FilePicker.openFile(frame, "Upload CloudStream Extension (.cs3)", null, "CloudStream Extension (*.cs3)", "cs3");
    if (file == null) return;
    if (!confirmAddonTrustOnce("Install a CloudStream .cs3 extension?")) return;
    Thread t = new Thread(() -> {
      try {
        CloudStreamRepos.Plugin imported = CloudStreamRepos.importLocalCs3(CONFIG_DIR, file);
        SwingUtilities.invokeLater(() -> {
          addonTab = "CloudStream";
          toast("Imported CloudStream extension \u201C" + imported.name() + "\u201D", null, null);
          putPage(buildAddonsPage(), "Add-ons");
          navigateTo("Add-ons");
        });
      } catch (IOException ex) {
        SwingUtilities.invokeLater(() -> showError("Couldn't import .cs3 extension:\n" + ex.getMessage()));
      }
    }, "cosmistream-cs3-import");
    t.setDaemon(true);
    t.start();
  }

  /** Loads (or refreshes) the catalogs in the background, then rebuilds the Marketplace if it is showing. */
  private void loadMarketplace(boolean refresh) {
    if (marketLoading) return;
    marketLoading = true;
    marketError = null;
    refreshMarketplaceIfShowing();
    Thread t = new Thread(() -> {
      List<AddonMarketplace.Entry> loaded = null;
      String err = null;
      try {
        loaded = AddonMarketplace.load(CONFIG_DIR, refresh);
      } catch (IOException | RuntimeException ex) {
        err = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
      }
      List<AddonMarketplace.Entry> result = loaded;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        marketLoading = false;
        if (marketReposChanged) {
          marketReposChanged = false;
          loadMarketplace(false);
          return;
        }
        if (result != null) marketEntries = result;
        marketError = error;
        refreshMarketplaceIfShowing();
      });
    }, "cosmistream-marketplace");
    t.setDaemon(true);
    t.start();
  }

  private void refreshSettingsIfShowing() {
    if (pageMap.isEmpty()) return;
    putPage(buildSettingsPage(), "Settings");
    if ("Settings".equals(activePage) && detailsItemId == null && !customPage) {
      pageCards.show(pageHost, "Settings");
      pageHost.revalidate();
      pageHost.repaint();
    }
  }

  private void fillMarketResults(JPanel results) {
    results.removeAll();
    if (marketEntries == null) {
      results.add(marketNote(marketLoading || marketError == null ? "Loading add-ons\u2026"
          : "Couldn't load the marketplace: " + marketError));
      if (!marketLoading && marketError != null) {
        Theme.PillButton retry = new Theme.PillButton("Try Again", Theme.PillButton.Style.PRIMARY_GOLD).compact();
        retry.addActionListener(e -> loadMarketplace(true));
        JPanel w = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 10));
        w.setOpaque(false);
        w.setAlignmentX(Component.LEFT_ALIGNMENT);
        w.add(retry);
        results.add(w);
      }
      results.revalidate();
      results.repaint();
      return;
    }
    List<AddonMarketplace.Entry> hits = new ArrayList<>();
    for (AddonMarketplace.Entry e : marketEntries) if (AddonMarketplace.matches(e, marketType, marketQuery)) hits.add(e);
    results.add(marketNote(hits.size() + (hits.size() == 1 ? " add-on" : " add-ons")
        + (marketQuery.isBlank() && "All".equals(marketType) ? "" : " match")));
    results.add(Box.createVerticalStrut(10));
    if ("CloudStream".equals(marketType)) {
      JPanel own = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
      own.setOpaque(false);
      own.setBorder(Theme.pad(0, -6, 0, 0));
      own.setAlignmentX(Component.LEFT_ALIGNMENT);
      Theme.PillButton addRepo = new Theme.PillButton("Add CloudStream repo", Theme.PillButton.Style.OUTLINE).compact()
          .withIcon(Theme.Icon.PLUS);
      addRepo.addActionListener(e -> openAddCloudStreamRepoModal(null));
      own.add(addRepo);
      own.add(marketNote("Lists CloudStream's official plugins and those of the repositories you add."));
      if (!Libre.ENABLED) {
        Theme.PillButton community = new Theme.PillButton(
            marketCommunity ? "Hide community repositories" : "Community repositories", Theme.PillButton.Style.OUTLINE).compact()
            .withIcon(Theme.Icon.GLOBE);
        community.addActionListener(e -> {
          marketCommunity = !marketCommunity;
          if (marketCommunity && csDirectory == null) loadCsDirectory(results);
          fillMarketResults(results);
        });
        own.add(community, 1);
      }
      own.setMaximumSize(new Dimension(Integer.MAX_VALUE, own.getPreferredSize().height));
      results.add(own);
      results.add(Box.createVerticalStrut(12));
      if (marketCommunity && !Libre.ENABLED) addCommunityRepositories(results);
    }
    if (!Libre.ENABLED) marketCsInstalled = CloudStreamRepos.loadInstalled(CONFIG_DIR);
    int shown = Math.min(hits.size(), marketLimit);
    addMarketRows(results, shown, i -> marketCard(hits.get(i)));
    if (hits.size() > shown) {
      Theme.PillButton more = new Theme.PillButton("Show More (" + (hits.size() - shown) + " left)",
          Theme.PillButton.Style.OUTLINE).compact();
      more.addActionListener(e -> {
        marketLimit += 40;
        fillMarketResults(results);
      });
      JPanel w = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 4));
      w.setOpaque(false);
      w.setAlignmentX(Component.LEFT_ALIGNMENT);
      w.add(more);
      w.setMaximumSize(new Dimension(Integer.MAX_VALUE, w.getPreferredSize().height));
      results.add(w);
    }
    results.revalidate();
    results.repaint();
  }

  /** Marketplace → CloudStream: the wiki's community repositories are shown; {@code csDirectory} null: not read yet. */
  private boolean marketCommunity;
  private List<CloudStreamDirectory.Entry> csDirectory;
  private boolean csDirectoryLoading;

  /** The community repositories of the CloudStream wiki, each with its own Add button. */
  private void addCommunityRepositories(JPanel results) {
    results.add(marketNote("From the CloudStream wiki, written by volunteers. CosmiStream doesn't check these repositories,"
        + " and some offer films and series without permission."));
    results.add(Box.createVerticalStrut(10));
    if (csDirectory == null) {
      results.add(marketNote(csDirectoryLoading ? "Loading community repositories\u2026" : "Couldn't load the CloudStream wiki"));
      results.add(Box.createVerticalStrut(16));
      return;
    }
    java.util.Set<String> mine = new java.util.HashSet<>();
    for (CloudStreamRepos.Repo r : CloudStreamRepos.loadRepos(CONFIG_DIR)) mine.add(r.url().toLowerCase(Locale.ROOT));
    List<JComponent> cards = new ArrayList<>();
    for (CloudStreamDirectory.Entry e : csDirectory) if (e.matches(marketQuery)) cards.add(communityCard(e, mine, results));
    addMarketRows(results, cards.size(), cards::get);
  }

  /** A community repository, as the add-ons' cards look. */
  private JComponent communityCard(CloudStreamDirectory.Entry e, java.util.Set<String> mine, JPanel results) {
    List<JComponent> badges = new ArrayList<>();
    badges.add(Theme.badge("CLOUDSTREAM", Theme.alpha(Theme.GOLD, 42), Theme.GOLD, null));
    badges.add(Theme.badge(I18n.t("Repository").toUpperCase(I18n.locale()), Theme.alpha(Theme.INDIGO, 46),
        Theme.blend(Theme.INDIGO, Theme.TEXT, 0.45f), null));
    if (e.warned()) {
      JComponent warn = Theme.badge(I18n.t("Warning").toUpperCase(I18n.locale()), Theme.alpha(Theme.DANGER, 40), Theme.DANGER, null);
      warn.setToolTipText(I18n.t("The wiki warns about unwanted features in this repository"));
      badges.add(warn);
    }
    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    if (mine.contains(e.url().toLowerCase(Locale.ROOT))) {
      Theme.PillButton remove = new Theme.PillButton("Remove", Theme.PillButton.Style.DANGER).compact();
      remove.addActionListener(ev -> {
        try {
          CloudStreamRepos.removeRepo(CONFIG_DIR, e.url());
        } catch (IOException ex) {
          showError(e.name() + ":\n" + ex.getMessage());
          return;
        }
        loadMarketplace(true);
        fillMarketResults(results);
      });
      controls.add(remove);
    } else {
      Theme.PillButton add = new Theme.PillButton("Add", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLUS);
      add.setToolTipText(Theme.plain(e.url()));
      // The usual dialog, with the address filled in: it warns about third-party code and reports what went wrong.
      add.addActionListener(ev -> {
        openAddCloudStreamRepoModal(e.url());
        fillMarketResults(results);
      });
      controls.add(add);
    }
    return marketCard(e.icon(), e.name(), "", badges, e.description(), "", e.origin(), controls);
  }

  /** Cards in one or two columns (the layout chosen above). */
  private void addMarketRows(JPanel results, int count, java.util.function.IntFunction<JComponent> card) {
    int cols = marketGrid ? 2 : 1;
    for (int i = 0; i < count; i += cols) {
      JPanel rowP = new JPanel(new GridLayout(1, cols, 16, 0));
      rowP.setOpaque(false);
      rowP.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (int c = 0; c < cols; c++) {
        if (i + c < count) rowP.add(card.apply(i + c));
        else {
          JPanel filler = new JPanel();
          filler.setOpaque(false);
          rowP.add(filler);
        }
      }
      rowP.setMaximumSize(new Dimension(Integer.MAX_VALUE, rowP.getPreferredSize().height));
      results.add(rowP);
      results.add(Box.createVerticalStrut(16));
    }
  }

  private void loadCsDirectory(JPanel results) {
    if (csDirectoryLoading) return;
    csDirectoryLoading = true;
    Thread t = new Thread(() -> {
      List<CloudStreamDirectory.Entry> found = null;
      try {
        found = CloudStreamDirectory.fetch();
      } catch (IOException | RuntimeException ex) {
        System.err.println("CloudStream wiki: " + ex.getMessage());
      }
      List<CloudStreamDirectory.Entry> got = found;
      SwingUtilities.invokeLater(() -> {
        csDirectoryLoading = false;
        if (got != null) csDirectory = got;
        fillMarketResults(results);
      });
      // Then what each repository says of itself (text and icon), all at once so the list doesn't jump about.
      if (got == null) return;
      List<CloudStreamDirectory.Entry> full = CloudStreamDirectory.withDetails(got);
      SwingUtilities.invokeLater(() -> {
        csDirectory = full;
        if (marketCommunity && "CloudStream".equals(marketType)) fillMarketResults(results);
      });
    }, "cosmistream-cs-directory");
    t.setDaemon(true);
    t.start();
  }

  private JLabel marketNote(String text) {
    JLabel l = new JLabel(text);
    l.putClientProperty("html.disable", Boolean.TRUE);
    l.setFont(Theme.font(Font.PLAIN, 13.5f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setBorder(Theme.pad(0, 4, 0, 0));
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    return l;
  }

  /** One marketplace add-on: logo, name + version, badges, description, actions. Manifest text is escaped. */
  private JComponent marketCard(AddonMarketplace.Entry e) {
    List<JComponent> badges = new ArrayList<>();
    CloudStreamRepos.Plugin plugin = e.cloudStream();
    if (plugin != null) badges.add(Theme.badge("CLOUDSTREAM", Theme.alpha(Theme.GOLD, 42), Theme.GOLD, null));
    if (e.kodi()) badges.add(Theme.badge("KODI", Theme.alpha(Theme.GOLD, 42), Theme.GOLD, null));
    if (e.official()) badges.add(Theme.badge("OFFICIAL", Theme.alpha(Theme.EMERALD, 40), Theme.EMERALD, null));
    if (plugin != null && !plugin.language().isBlank()) {
      badges.add(Theme.badge(plugin.language().toUpperCase(Locale.ROOT), Theme.alpha(Theme.INDIGO, 46),
          Theme.blend(Theme.INDIGO, Theme.TEXT, 0.45f), null));
    }
    if (plugin != null && plugin.status() == 0) {
      badges.add(Theme.badge(I18n.t("Down").toUpperCase(Locale.ROOT), Theme.alpha(Theme.DANGER, 40), Theme.DANGER, null));
    }
    int nb = 0;
    for (String r : e.resources()) {
      if (nb++ >= 3) break;
      badges.add(Theme.badge(r.toUpperCase(Locale.ROOT), Theme.alpha(Theme.INDIGO, 46),
          Theme.blend(Theme.INDIGO, Theme.TEXT, 0.45f), null));
    }
    if (e.configurationRequired()) badges.add(Theme.badge("NEEDS SETUP", Theme.alpha(Theme.GOLD, 40), Theme.GOLD, null));
    JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    fillMarketControls(controls, e);
    return marketCard(e.logo(), e.name(), e.version(), badges, e.description(), String.join(", ", e.types()),
        plugin == null ? "" : plugin.repoName(), controls);
  }

  /** The Marketplace card: {@code types} and {@code note} may be empty. */
  private JComponent marketCard(String logo, String title, String version, List<JComponent> badgeList, String about,
                                String types, String note, JPanel controls) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(22, Theme.SURFACE);
    card.setLayout(new BorderLayout(18, 0));
    card.setBorder(Theme.pad(20, 20, 18, 20));

    JPanel logoCol = new JPanel(new BorderLayout());
    logoCol.setOpaque(false);
    logoCol.add(marketLogo(logo, 64), BorderLayout.NORTH);
    card.add(logoCol, BorderLayout.WEST);

    JPanel body = new JPanel();
    body.setOpaque(false);
    body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
    JPanel nameRow = new JPanel(new BorderLayout(Theme.s(8), 0)); // long names end in "…" instead of clipping
    nameRow.setOpaque(false);
    nameRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel name = new JLabel(title);
    name.putClientProperty("html.disable", Boolean.TRUE);
    name.setFont(Theme.font(Font.BOLD, 17f));
    name.setForeground(Theme.TEXT);
    name.setToolTipText(Theme.plain(title));
    name.setMinimumSize(new Dimension(Theme.s(40), name.getPreferredSize().height));
    nameRow.add(name, BorderLayout.CENTER);
    if (!version.isEmpty()) {
      JLabel ver = new JLabel("v" + version);
      ver.putClientProperty("html.disable", Boolean.TRUE);
      ver.setFont(Theme.font(Font.PLAIN, 13f));
      ver.setForeground(Theme.TEXT_MUTED);
      nameRow.add(ver, BorderLayout.EAST);
    }
    nameRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, nameRow.getPreferredSize().height));
    body.add(nameRow);
    body.add(Box.createVerticalStrut(Theme.s(8)));

    JPanel badges = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    badges.setOpaque(false);
    badges.setBorder(Theme.pad(0, -6, 0, 0));
    badges.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (JComponent bd : badgeList) badges.add(bd);
    badges.setMaximumSize(new Dimension(Integer.MAX_VALUE, badges.getPreferredSize().height));
    body.add(badges);
    body.add(Box.createVerticalStrut(10));

    String desc = about.isEmpty() ? "No description." : about;
    if (desc.length() > 240) desc = desc.substring(0, 240).trim() + "\u2026";
    RichLines d = new RichLines(desc, Theme.font(Font.PLAIN, 13.5f), Theme.TEXT_MUTED); // plain text, wraps to width
    d.setAlignmentX(Component.LEFT_ALIGNMENT);
    body.add(d);
    if (!types.isEmpty()) {
      body.add(Box.createVerticalStrut(6));
      JLabel tl = new JLabel("Types: " + types);
      tl.putClientProperty("html.disable", Boolean.TRUE);
      tl.setFont(Theme.font(Font.PLAIN, 13f));
      tl.setForeground(Theme.TEXT_MUTED);
      tl.setAlignmentX(Component.LEFT_ALIGNMENT);
      body.add(tl);
    }
    if (!note.isBlank()) {
      body.add(Box.createVerticalStrut(6));
      body.add(marketNote(note));
    }
    card.add(body, BorderLayout.CENTER);

    controls.setOpaque(false);
    controls.setBorder(Theme.pad(16, 72, 0, 0));
    card.add(controls, BorderLayout.SOUTH);
    return card;
  }

  private StremioAddons.Addon marketInstalled(AddonMarketplace.Entry e) {
    for (StremioAddons.Addon a : stremioAddons) {
      if (a.manifestUrl().equalsIgnoreCase(e.transportUrl()) || (!e.id().isEmpty() && a.id().equals(e.id()))) return a;
    }
    return null;
  }

  /** Installed CloudStream plugins, read once per drawing of the results. */
  private List<CloudStreamRepos.Plugin> marketCsInstalled = List.of();

  private void fillMarketCloudStreamControls(JPanel controls, AddonMarketplace.Entry e) {
    CloudStreamRepos.Plugin p = e.cloudStream(), installed = null;
    for (CloudStreamRepos.Plugin c : marketCsInstalled) {
      if (c.internalName().equalsIgnoreCase(p.internalName()) && c.isInstalled()) installed = c;
    }
    boolean update = installed != null && AddonMarketplace.updateAvailable(p, installed);
    if (!p.url().isBlank() && (installed == null || update)) {
      Theme.PillButton in = new Theme.PillButton(update ? "Update" : "Install", Theme.PillButton.Style.PRIMARY_GOLD).compact();
      in.addActionListener(ev -> {
        if (!confirmAddonTrustOnce("Install a CloudStream .cs3 extension?")) return;
        marketCloudStreamJob(controls, e, "Installing\u2026", "Installed " + p.name(),
            () -> CloudStreamRepos.downloadPlugin(CONFIG_DIR, p));
      });
      controls.add(in);
    }
    if (installed != null) {
      Theme.PillButton un = new Theme.PillButton("Uninstall", Theme.PillButton.Style.DANGER).compact();
      un.addActionListener(ev -> marketCloudStreamJob(controls, e, "Removing\u2026", "Removed " + p.name(), () -> {
        CloudStreamRepos.removeInstalledPlugin(CONFIG_DIR, p.internalName());
        return null;
      }));
      controls.add(un);
    }
  }

  /** Installs or removes a plugin in the background, then redraws its buttons. */
  private void marketCloudStreamJob(JPanel controls, AddonMarketplace.Entry e, String busy, String done,
                                    java.util.concurrent.Callable<?> job) {
    controls.removeAll();
    controls.add(marketNote(busy));
    controls.revalidate();
    controls.repaint();
    Thread t = new Thread(() -> {
      String err = null;
      try {
        job.call();
      } catch (Exception ex) {
        err = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
      }
      String error = err;
      List<CloudStreamRepos.Plugin> now = CloudStreamRepos.loadInstalled(CONFIG_DIR);
      SwingUtilities.invokeLater(() -> {
        marketCsInstalled = now;
        rebuildAddonsPageBehindMarket();
        fillMarketControls(controls, e);
        if (error == null) toast(done, null, null);
        else showError(e.name() + ":\n" + error);
      });
    }, "cosmistream-marketplace-cs");
    t.setDaemon(true);
    t.start();
  }

  private void fillMarketControls(JPanel controls, AddonMarketplace.Entry e) {
    controls.removeAll();
    if (e.cloudStream() != null) {
      fillMarketCloudStreamControls(controls, e);
      controls.revalidate();
      controls.repaint();
      return;
    }
    if (e.kodi()) {
      KodiZipAddons.KodiZipAddon installedKodi = null;
      for (KodiZipAddons.KodiZipAddon kz : KodiZipAddons.loadInstalled(CONFIG_DIR)) {
        if (kz.id().equalsIgnoreCase(e.id())) { installedKodi = kz; break; }
      }
      if (installedKodi != null) {
        KodiZipAddons.KodiZipAddon target = installedKodi;
        Theme.PillButton openBtn = new Theme.PillButton("Open", Theme.PillButton.Style.PRIMARY_GOLD).compact();
        openBtn.addActionListener(ev -> {
          boolean fromAddons = marketInAddons(); // where Back returns to
          kodiBrowser.open(target, "", () -> {
            // Rebuilt: add-ons may have been installed in the browser.
            if (fromAddons) {
              putPage(buildAddonsPage(), "Add-ons");
              navigateTo("Add-ons");
            } else {
              rebuildAddonsPageBehindMarket();
              openSettingsSection("Marketplace");
            }
          });
        });
        controls.add(openBtn);
        Theme.PillButton un = new Theme.PillButton("Uninstall", Theme.PillButton.Style.DANGER).compact();
        un.addActionListener(ev -> {
          try {
            KodiZipAddons.remove(CONFIG_DIR, target.id());
          } catch (IOException ex) {
            showError(e.name() + ":\n" + ex.getMessage());
            return;
          }
          rebuildAddonsPageBehindMarket();
          if (target.isRepository()) loadMarketplace(true);
          else fillMarketControls(controls, e);
        });
        controls.add(un);
      } else if (e.transportUrl().endsWith(".zip")) {
        Theme.PillButton inst = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD).compact();
        inst.addActionListener(ev -> {
          if (!confirmAddonTrustOnce("Install the Kodi add-on \u201C" + e.name() + "\u201D?")) return;
          inst.setEnabled(false);
          inst.setText("Installing…");
          Thread t = new Thread(() -> {
            try {
              KodiZipAddons.KodiZipAddon kz = KodiRuntime.installFromZipUrl(CONFIG_DIR, e.transportUrl(), e.id(), null);
              SwingUtilities.invokeLater(() -> {
                toast("Installed " + kz.name() + " in CosmiStream", null, null);
                rebuildAddonsPageBehindMarket();
                fillMarketControls(controls, e);
              });
            } catch (IOException ex) {
              SwingUtilities.invokeLater(() -> {
                inst.setEnabled(true);
                inst.setText("Install");
                showError("Couldn't install " + e.name() + ":\n" + ex.getMessage());
              });
            }
          }, "kodi-market-install");
          t.setDaemon(true);
          t.start();
        });
        controls.add(inst);
      }
      Theme.PillButton web = new Theme.PillButton("Kodi.tv", Theme.PillButton.Style.OUTLINE)
          .compact().withIcon(Theme.Icon.EXTERNAL);
      web.addActionListener(ev -> AutoUpdateClient.openUrl(e.configureUrl()));
      controls.add(web);
      controls.revalidate();
      controls.repaint();
      return;
    }
    StremioAddons.Addon installed = marketInstalled(e);
    if (installed != null) {
      Theme.PillButton un = new Theme.PillButton("Uninstall", Theme.PillButton.Style.DANGER).compact();
      un.addActionListener(ev -> {
        stremioAddons.remove(installed);
        setAddonEnabled(installed, true); // drop it from the disabled list
        saveStremioAddons();
        rebuildAddonsPageBehindMarket();
        fillMarketControls(controls, e);
      });
      controls.add(un);
    } else if (!e.configurationRequired()) {
      Theme.PillButton in = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD).compact()
          .withIcon(Theme.Icon.PLUS);
      in.addActionListener(ev -> marketInstall(e, controls, in));
      controls.add(in);
    }
    if (e.configurable()) {
      Theme.PillButton cfg = new Theme.PillButton(e.configurationRequired() && installed == null ? "Configure & Install"
          : "Configure", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.EXTERNAL);
      cfg.setToolTipText("Opens the add-on's setup page; install the link it gives you with Add-ons \u2192 Add addon");
      cfg.addActionListener(ev -> AutoUpdateClient.openUrl(e.configureUrl()));
      controls.add(cfg);
    }
    controls.revalidate();
    controls.repaint();
  }

  private void marketInstall(AddonMarketplace.Entry e, JPanel controls, Theme.PillButton btn) {
    btn.setEnabled(false);
    btn.setText("Installing\u2026");
    Thread t = new Thread(() -> {
      StremioAddons.Addon fetched = null;
      String err = null;
      try {
        fetched = StremioAddons.fetchManifest(e.transportUrl());
      } catch (IOException | RuntimeException ex) {
        err = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
      }
      StremioAddons.Addon result = fetched;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        if (result == null) {
          showError("Couldn't install \u201C" + e.name() + "\u201D: " + error);
          fillMarketControls(controls, e);
          return;
        }
        stremioAddons.removeIf(a -> a.manifestUrl().equals(result.manifestUrl()) || a.id().equals(result.id()));
        stremioAddons.add(result);
        setAddonEnabled(result, true);
        saveStremioAddons();
        rebuildAddonsPageBehindMarket();
        fillMarketControls(controls, e);
      });
    }, "cosmistream-marketplace-install");
    t.setDaemon(true);
    t.start();
  }

  /** Rounded add-on logo (https only, loaded in the background); a puzzle glyph until/unless it loads. */
  private JComponent marketLogo(String url, int size0) {
    int size = Theme.s(size0);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        Shape clip = new RoundRectangle2D.Float(0, 0, size, size, 16, 16);
        g2.setColor(Theme.SURFACE_ALT);
        g2.fill(clip);
        BufferedImage img = Artwork.get(url);
        if (img != null) {
          g2.clip(clip);
          double sc = Math.min((double) size / img.getWidth(), (double) size / img.getHeight());
          int w = (int) Math.round(img.getWidth() * sc);
          int h = (int) Math.round(img.getHeight() * sc);
          g2.drawImage(img, (size - w) / 2, (size - h) / 2, w, h, null);
        } else {
          Theme.drawIcon(g2, Theme.Icon.PUZZLE, size / 2.0 - 15, size / 2.0 - 15, 30, Theme.TEXT_MUTED);
        }
        g2.dispose();
      }
    };
    Dimension d = new Dimension(size, size);
    c.setPreferredSize(d);
    c.setMinimumSize(d);
    c.setMaximumSize(d);
    return c;
  }

  void openSettingsSection(String section) {
    activeSettingsSection = section;
    putPage(buildSettingsPage(), "Settings");
    navigateTo("Settings");
  }

  private void populateSubtitleSettings(JPanel pane) {
    settingsPageHeader(pane, "Audio & Subtitles", "Audio and subtitle languages, and online subtitles from Stremio add-ons");

    Theme.RoundedPanel langs = settingsCard(pane, "Languages");
    List<String> pref = OnlineSubtitles.preferredLanguages(prefs);
    List<String> names = new ArrayList<>();
    for (String l : pref) names.add(OnlineSubtitles.languageName(l));
    Theme.PillButton edit = new Theme.PillButton("Edit", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.EDIT);
    edit.addActionListener(e -> openSubtitleLanguagesDialog());
    addRow(langs, settingsRow("Preferred Subtitle Languages", "In order: " + String.join(", ", names)
        + (prefs.getProperty(OnlineSubtitles.PREF_LANGS, "").isBlank() ? "  (system language, then English)" : ""), edit));
    List<String> audioNames = new ArrayList<>();
    for (String l : audioLanguages()) audioNames.add(OnlineSubtitles.languageName(l));
    Theme.PillButton editAudio = new Theme.PillButton("Edit", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.EDIT);
    editAudio.addActionListener(e -> openLanguageListDialog("Audio Languages",
        "Preferred audio languages, first is chosen when a video has several", PREF_AUDIO_LANGS, audioLanguages()));
    addRow(langs, settingsRow("Preferred Audio Languages", audioNames.isEmpty()
        ? "None: each video starts in its default track (usually the original)"
        : "In order: " + String.join(", ", audioNames) + "  ·  picks the audio track, ranks the Sources language list", editAudio));
    addRow(langs, settingsRow("Auto-load Subtitles", "Load the best match in your first language when the stream has none in your languages",
        prefToggle(OnlineSubtitles.PREF_AUTOLOAD, "true")));

    Theme.RoundedPanel look = settingsCard(pane, "Appearance");
    // A live preview: every change redraws the sample, and restyles a video that is playing right away.
    SubtitlePreview preview = new SubtitlePreview(prefs);
    JPanel previewRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
    previewRow.setOpaque(false);
    previewRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    previewRow.setBorder(Theme.pad(16, 20, 14, 20));
    previewRow.add(preview);
    addRow(look, previewRow);
    Runnable restyle = () -> {
      preview.repaint();
      if (activePlayer != null) activePlayer.restyleSubtitles();
    };
    java.util.function.BiFunction<String[], String[], JComponent> subChoice = (opts, keyDef) ->
        choiceValue(opts, prefs.getProperty(keyDef[0], keyDef[1]), v -> {
          prefs.setProperty(keyDef[0], v);
          savePrefs();
          restyle.run();
        });
    addRow(look, settingsRow("Size", "Subtitle text size",
        subChoice.apply(new String[]{"Small", "Normal", "Large", "Extra large"}, new String[]{"subs.size", "Normal"})));
    addRow(look, settingsRow("Color", "Text color of plain subtitles (SRT, VTT)",
        subChoice.apply(new String[]{"White", "Yellow", "Cyan", "Green"}, new String[]{"subs.color", "White"})));
    addRow(look, settingsRow("Background", "Outline around the letters, or a dark box behind them",
        subChoice.apply(new String[]{"Outline", "Shadow box"}, new String[]{"subs.background", "Outline"})));
    addRow(look, settingsRow("Position", "Raise subtitles above burned-in text or the player controls",
        subChoice.apply(new String[]{"Bottom", "Raised"}, new String[]{"subs.position", "Bottom"})));
    addRow(look, settingsRow("Bold", "Bold subtitle text", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("subs.bold", "false")), on -> {
          prefs.setProperty("subs.bold", Boolean.toString(on));
          savePrefs();
          restyle.run();
        })));

    Theme.RoundedPanel sources = settingsCard(pane, "Sources");
    addRow(sources, settingsRow("OpenSubtitles v3", "Official Stremio add-on (opensubtitles-v3.strem.io), no account or key needed",
        prefToggle(OnlineSubtitles.PREF_BUILTIN, "true")));
    List<String> subAddons = new ArrayList<>();
    for (StremioAddons.Addon a : stremioAddons) if (a.resources().contains("subtitles")) subAddons.add(a.name());
    Theme.PillButton manage = new Theme.PillButton("Add-ons", Theme.PillButton.Style.OUTLINE).compact();
    manage.addActionListener(e -> navigateTo("Add-ons"));
    addRow(sources, settingsRow("Installed Subtitle Add-ons", subAddons.isEmpty()
        ? "None yet: any Stremio add-on with the \"subtitles\" resource is used automatically"
        : String.join(", ", subAddons), manage));
    addRow(sources, settingsRow("How matching works", "Titles are looked up by IMDb id; downloaded files also send their OpenSubtitles hash",
        new JLabel()));
  }

  /** Ordered list editor for the preferred subtitle languages. */
  private void openSubtitleLanguagesDialog() {
    openLanguageListDialog("Subtitle Languages", "Preferred subtitle languages, first is used for auto-load",
        OnlineSubtitles.PREF_LANGS, OnlineSubtitles.preferredLanguages(prefs));
  }

  static final String PREF_AUDIO_LANGS = "audio.languages";

  /** Preferred audio languages (ISO 639-2, in order); empty = each video's default track. */
  List<String> audioLanguages() {
    List<String> out = new ArrayList<>();
    for (String s : prefs.getProperty(PREF_AUDIO_LANGS, "").trim().split("[,\\s]+")) {
      if (!s.isBlank() && !out.contains(s.trim())) out.add(s.trim());
    }
    return out;
  }

  /** Ordered list editor for a list of languages stored as ISO 639-2 codes under {@code prefKey}. */
  private void openLanguageListDialog(String title, String header, String prefKey, List<String> initial) {
    JDialog dlg = new JDialog(frame, title, true);
    DefaultListModel<String> model = new DefaultListModel<>();
    for (String l : initial) model.addElement(l);
    JList<String> list = new JList<>(model);
    list.setCellRenderer(new DefaultListCellRenderer() {
      @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean foc) {
        JLabel c = (JLabel) super.getListCellRendererComponent(l, (i + 1) + ".  " + I18n.display(OnlineSubtitles.languageName((String) v)), i, sel, foc);
        c.setBorder(Theme.pad(8, 12, 8, 12));
        c.setFont(Theme.font(Font.BOLD, 14f));
        c.setBackground(sel ? Theme.alpha(Theme.GOLD, 60) : Theme.SURFACE_ALT);
        c.setForeground(Theme.TEXT);
        return c;
      }
    });
    list.setBackground(Theme.SURFACE_ALT);
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    List<String> addable = new ArrayList<>();
    for (String code : OnlineSubtitles.COMMON) addable.add(I18n.display(OnlineSubtitles.languageName(code)) + "  (" + code + ")");
    addable.sort(String::compareToIgnoreCase);
    JComboBox<String> add = Dialogs.style(new JComboBox<>(addable.toArray(new String[0])));
    Theme.PillButton addBtn = new Theme.PillButton("Add", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLUS);
    addBtn.addActionListener(e -> {
      String s = (String) add.getSelectedItem();
      if (s == null) return;
      String code = s.substring(s.lastIndexOf('(') + 1, s.length() - 1);
      if (!model.contains(code)) model.addElement(code);
    });
    Theme.PillButton up = new Theme.PillButton("Move up", Theme.PillButton.Style.OUTLINE).compact();
    Theme.PillButton down = new Theme.PillButton("Move down", Theme.PillButton.Style.OUTLINE).compact();
    Theme.PillButton remove = new Theme.PillButton("Remove", Theme.PillButton.Style.DANGER).compact();
    up.addActionListener(e -> {
      int i = list.getSelectedIndex();
      if (i > 0) { String v = model.remove(i); model.add(i - 1, v); list.setSelectedIndex(i - 1); }
    });
    down.addActionListener(e -> {
      int i = list.getSelectedIndex();
      if (i >= 0 && i < model.size() - 1) { String v = model.remove(i); model.add(i + 1, v); list.setSelectedIndex(i + 1); }
    });
    boolean audio = PREF_AUDIO_LANGS.equals(prefKey);
    remove.addActionListener(e -> {
      int i = list.getSelectedIndex();
      if (i >= 0 && (audio || model.size() > 1)) model.remove(i); // the audio list may be emptied
    });
    Theme.PillButton reset = new Theme.PillButton("Use system default", Theme.PillButton.Style.SUBTLE).compact();
    Theme.PillButton save = new Theme.PillButton("Save", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    if (audio) reset.setText(I18n.t("Use each video's default"));
    reset.addActionListener(e -> {
      prefs.remove(prefKey);
      savePrefs();
      dlg.dispose();
    });
    save.addActionListener(e -> {
      List<String> codes = new ArrayList<>();
      for (int i = 0; i < model.size(); i++) codes.add(model.get(i));
      if (codes.isEmpty()) prefs.remove(prefKey);
      else prefs.setProperty(prefKey, String.join(",", codes));
      savePrefs();
      dlg.dispose();
    });
    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(18, 20, 16, 20));
    JLabel head = new JLabel(Theme.plain(header));
    head.setFont(Theme.font(Font.BOLD, 14f));
    head.setForeground(Theme.TEXT);
    JPanel order = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    order.setOpaque(false);
    order.add(up);
    order.add(down);
    order.add(remove);
    JPanel addRowP = new JPanel(new BorderLayout(8, 0));
    addRowP.setOpaque(false);
    addRowP.add(add, BorderLayout.CENTER);
    addRowP.add(addBtn, BorderLayout.EAST);
    JPanel center = new JPanel(new BorderLayout(0, 10));
    center.setOpaque(false);
    JScrollPane sp = new JScrollPane(list);
    sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1));
    center.add(sp, BorderLayout.CENTER);
    JPanel controls = new JPanel(new BorderLayout(0, 10));
    controls.setOpaque(false);
    controls.add(order, BorderLayout.NORTH);
    controls.add(addRowP, BorderLayout.SOUTH);
    center.add(controls, BorderLayout.SOUTH);
    JPanel foot = Dialogs.footer();
    foot.add(reset);
    foot.add(save);
    body.add(head, BorderLayout.NORTH);
    body.add(center, BorderLayout.CENTER);
    body.add(foot, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    Theme.fitDialog(dlg, 460, 480);
    dlg.setLocationRelativeTo(frame);
    dlg.setVisible(true);
    putPage(buildSettingsPage(), "Settings");
    navigateTo("Settings");
  }

  private void populatePlayerSettings(JPanel pane) {
    Theme.RoundedPanel videoCard = settingsCard(pane, "Video & HDR Pipeline");
    addRow(videoCard, settingsRow("HDR Negotiation Policy", "Native HDR10/DV/HLG output, HDR10 fallback, or SDR tone mapping",
        prefChoice(new String[]{"AUTO", "PASSTHROUGH", "TONE_MAP", "FORCE_SDR"}, "hdr.policy", "AUTO")));
    // What actually renders on this system. HDR: mpv's target-colorspace-hint defaults to "auto" (0.40+), so with
    // the AUTO policy mpv switches to HDR output whenever the display reports HDR, on every system.
    String[] backend = Platform.isWindows()
        ? new String[]{"Windows Backend", "Bundled mpv: gpu-next on Direct3D 11, HDR when Windows HDR is on, named-pipe IPC"}
        : Platform.isMac()
            ? new String[]{"macOS Backend", "mpv from Homebrew / MacPorts: gpu-next, HDR (EDR) on HDR displays, own window, IPC socket"}
            : new String[]{Platform.displayName() + " Backend", "mpv JSON-IPC with gpu-next, hwdec=auto-safe & private socket"};
    addRow(videoCard, settingsRow(backend[0], backend[1],
        Theme.badge("Active", Theme.alpha(Theme.EMERALD, 40), Theme.EMERALD, Theme.Icon.CHECK)));

    Theme.RoundedPanel hudCard = settingsCard(pane, "Player controls");
    String[] styles = {"Solid", "Translucent"};
    String cur = "translucent".equalsIgnoreCase(prefs.getProperty("player.overlay.style", "")) ? styles[1] : styles[0];
    addRow(hudCard, settingsRow("Controls Style",
        "Translucent: frosted glass on Linux (blurred on KDE Plasma, X11 and Wayland), see-through on Windows; applies to the next playback",
        choiceValue(styles, cur, v -> {
          if (v.equals(styles[1])) prefs.setProperty("player.overlay.style", "translucent");
          else prefs.remove("player.overlay.style");
          savePrefs();
        })));

    populateShaderSettings(pane);
    populateVapourSynthSettings(pane);
  }

  private void populateVapourSynthSettings(JPanel pane) {
    // Windows: NVIDIA's RTX Video Super Resolution is built into the driver; mpv reaches it through the Direct3D 11
    // video processor (d3d11vpp, scaling-mode=nvidia), no VapourSynth or SDK needed. Not in the Libre edition
    // (NVIDIA's driver is nonfree), nor on macOS (no NVIDIA GPUs).
    if (Platform.isWindows() && !Libre.ENABLED) {
      Theme.RoundedPanel vsr = settingsCard(pane, "Video Super Resolution (NVIDIA RTX / Intel)");
      addRow(vsr, settingsRow("Video Super Resolution",
          "Upscales and cleans up video on the GPU: NVIDIA RTX 20 series or newer, or Intel Arc / recent Iris Xe, with a "
              + "current driver. Uses mpv's Direct3D 11 video processor; for NVIDIA turn on “RTX Video Enhancement” in the "
              + "NVIDIA app or Control Panel",
          prefChoice(new String[]{"Off", "NVIDIA RTX", "Intel"}, "player.vsr", "Off")));
      addRow(vsr, settingsRow("Upscaling factor", "How much larger the GPU renders the video (2x turns 1080p into 4K)",
          prefChoice(new String[]{"2x", "1.5x"}, "player.vsr.scale", "2x")));
    }
    boolean linuxRtx = !Libre.ENABLED && Platform.OS == Platform.Os.LINUX;
    Theme.RoundedPanel vsCard = settingsCard(pane, linuxRtx ? "Custom VapourSynth / NVIDIA RTX VSR" : "Custom VapourSynth");
    boolean vsSupported = MpvOptions.hasVapourSynth();
    addRow(vsCard, settingsRow("mpv VapourSynth Support",
        vsSupported
            ? "Your mpv has the VapourSynth bridge" + (linuxRtx ? " (enabling forces --hwdec=auto-copy for CUDA/VFX SDK frames)" : "")
            : Platform.isWindows()
                ? "This mpv can't run .vpy filters: install VapourSynth (vapoursynth.com) and an mpv build with VapourSynth"
                : "Your mpv binary was not built with --enable-vapoursynth; install a VapourSynth-enabled mpv build to use .vpy filters",
        Theme.badge(vsSupported ? "Ready" : "Unavailable",
            vsSupported ? Theme.alpha(Theme.EMERALD, 36) : Theme.SURFACE_ALT,
            vsSupported ? Theme.EMERALD : Theme.TEXT_MUTED,
            vsSupported ? Theme.Icon.CHECK : null)));

    addRow(vsCard, settingsRow("Enable VapourSynth Filter",
        linuxRtx ? "Run your selected .vpy filter script on playback (e.g. NVIDIA Maxine VFX SDK / vs-nvvsr / mpv-sr)"
            : "Run your selected .vpy filter script on playback",
        prefToggle("player.vapoursynth.enabled", "false")));

    String curScript = prefs.getProperty("player.vapoursynth.script", "").trim();
    JPanel scriptBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    scriptBtns.setOpaque(false);
    Theme.PillButton browseBtn = new Theme.PillButton("Browse\u2026", Theme.PillButton.Style.OUTLINE).compact();
    browseBtn.addActionListener(e -> {
      Path picked = FilePicker.openFile(frame, "Select VapourSynth Filter (.vpy)", null, "VapourSynth Script (*.vpy)", "vpy");
      if (picked != null) {
        prefs.setProperty("player.vapoursynth.script", picked.toAbsolutePath().toString());
        prefs.setProperty("player.vapoursynth.enabled", "true");
        savePrefs();
        toast("VapourSynth script set: " + picked.getFileName(), null, null);
        openSettingsSection("Player");
      }
    });
    scriptBtns.add(browseBtn);
    Theme.PillButton tmplBtn = new Theme.PillButton("Create RTX VSR Template", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    tmplBtn.setToolTipText("Generate nvidia_rtx_vsr.vpy template for NVIDIA Maxine VFX SDK / vs-nvvsr");
    tmplBtn.addActionListener(e -> {
      try {
        Path p = MpvShaders.writeRtxVsrTemplate(CONFIG_DIR, 2, 2);
        prefs.setProperty("player.vapoursynth.script", p.toAbsolutePath().toString());
        savePrefs();
        toast("Created RTX VSR template at " + p.getFileName(), null, null);
        openSettingsSection("Player");
      } catch (IOException ex) {
        showError("Couldn't create RTX VSR template:\n" + ex.getMessage());
      }
    });
    if (linuxRtx) scriptBtns.add(tmplBtn); // the template is for NVIDIA's Linux SDK
    if (!curScript.isEmpty()) {
      Theme.PillButton clrBtn = new Theme.PillButton("Clear", Theme.PillButton.Style.OUTLINE).compact();
      clrBtn.addActionListener(e -> {
        prefs.remove("player.vapoursynth.script");
        prefs.setProperty("player.vapoursynth.enabled", "false");
        savePrefs();
        openSettingsSection("Player");
      });
      scriptBtns.add(clrBtn);
    }
    addRow(vsCard, settingsRow("VapourSynth Script (.vpy)",
        curScript.isEmpty()
            ? (linuxRtx ? "Not set — pick a .vpy script or generate the NVIDIA RTX VSR starter template" : "Not set — pick a .vpy script")
            : curScript,
        scriptBtns));

    addRow(vsCard, settingsRow("Buffered Frames",
        "Frame buffer depth passed to mpv's VapourSynth bridge (4 is balanced for 2x VSR)",
        prefChoice(new String[]{"2", "4", "8", "12"}, "player.vapoursynth.bufferedFrames", "4")));
    addRow(vsCard, settingsRow("Concurrent Frames",
        "Parallel frame requests sent to VapourSynth (auto matches CPU/GPU pipeline)",
        prefChoice(new String[]{"auto", "2", "4", "8"}, "player.vapoursynth.concurrentFrames", "auto")));
  }

  private void populateShaderSettings(JPanel pane) {
    JLabel header = new JLabel("UPSCALING & GLSL SHADERS");
    header.setFont(Theme.tracked(Font.BOLD, 13.5f, 0.08f));
    header.setForeground(Theme.TEXT);
    header.setAlignmentX(Component.LEFT_ALIGNMENT);
    pane.add(header);
    pane.add(Box.createVerticalStrut(14));

    String activeId = prefs.getProperty("player.shaderPreset", "off");
    String[] groups = {
        "DEFAULT",
        "NVIDIA / NEURAL UPSCALING",
        "SONY REALITY CREATION (XR STYLE)",
        "SHARPENING (1:1)",
        "ANIME4K",
        "FSRCNNX"
    };
    for (String grp : groups) {
      JLabel gl = new JLabel(Theme.plain(grp));
      gl.setFont(Theme.tracked(Font.BOLD, 12f, 0.08f));
      gl.setForeground(Theme.TEXT_MUTED);
      gl.setAlignmentX(Component.LEFT_ALIGNMENT);
      pane.add(gl);
      pane.add(Box.createVerticalStrut(8));

      List<MpvShaders.Preset> list = new ArrayList<>();
      for (MpvShaders.Preset p : MpvShaders.PRESETS) {
        if (grp.equals(p.group())) list.add(p);
      }
      JPanel grid = new JPanel(new GridLayout(0, 2, 14, 12));
      grid.setOpaque(false);
      grid.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (MpvShaders.Preset preset : list) {
        grid.add(buildShaderPresetCard(preset, preset.id().equals(activeId)));
      }
      if (list.size() == 1) {
        JPanel spacer = new JPanel();
        spacer.setOpaque(false);
        grid.add(spacer);
      }
      grid.setMaximumSize(new Dimension(Integer.MAX_VALUE, grid.getPreferredSize().height));
      pane.add(grid);
      pane.add(Box.createVerticalStrut(18));
    }
  }

  private JComponent buildShaderPresetCard(MpvShaders.Preset preset, boolean active) {
    boolean downloaded = MpvShaders.isDownloaded(CONFIG_DIR, preset);
    Color borderCol = active ? Theme.GOLD : Theme.BORDER;
    Color fillCol = active ? Theme.alpha(Theme.GOLD, Theme.isLight() ? 22 : 26) : Theme.SURFACE;
    Theme.RoundedPanel card = new Theme.RoundedPanel(16, fillCol, fillCol, borderCol);
    card.setLayout(new BorderLayout(0, 8));
    card.setBorder(Theme.pad(14, 16, 14, 16));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    JPanel topRow = new JPanel(new BorderLayout(10, 0));
    topRow.setOpaque(false);
    JLabel title = new JLabel(Theme.plain(preset.title()));
    title.setFont(Theme.font(Font.BOLD, 14.5f));
    title.setForeground(Theme.TEXT);
    topRow.add(title, BorderLayout.CENTER);

    String badgeText = preset.isBypass() ? "Bypass"
        : active ? "Active"
        : downloaded ? "Ready" : "Download";
    Color badgeBg = preset.isBypass() ? Theme.alpha(Theme.EMERALD, 36)
        : active ? Theme.alpha(Theme.GOLD, 48)
        : downloaded ? Theme.alpha(Theme.EMERALD, 32)
        : Theme.SURFACE_ALT;
    Color badgeFg = preset.isBypass() ? Theme.EMERALD
        : active ? Theme.GOLD
        : downloaded ? Theme.EMERALD
        : Theme.TEXT_MUTED;
    JComponent badge = Theme.badge(badgeText, badgeBg, badgeFg, active && !preset.isBypass() ? Theme.Icon.CHECK : null);
    JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    badgeWrap.setOpaque(false);
    badgeWrap.add(badge);
    topRow.add(badgeWrap, BorderLayout.EAST);

    RichLines desc = new RichLines(preset.description(), Theme.font(Font.PLAIN, 12.5f), Theme.TEXT_MUTED);
    card.add(topRow, BorderLayout.NORTH);
    card.add(desc, BorderLayout.CENTER);

    Runnable activate = () -> {
      if (preset.isBypass() || MpvShaders.isDownloaded(CONFIG_DIR, preset)) {
        prefs.setProperty("player.shaderPreset", preset.id());
        savePrefs();
        toast("Shader preset: " + preset.title(), null, null);
        openSettingsSection("Player");
        return;
      }
      badgeWrap.removeAll();
      badgeWrap.add(Theme.badge("Downloading\u2026", Theme.alpha(Theme.GOLD, 40), Theme.GOLD, null));
      badgeWrap.revalidate();
      badgeWrap.repaint();
      Thread t = new Thread(() -> {
        try {
          MpvShaders.downloadPreset(CONFIG_DIR, preset);
          SwingUtilities.invokeLater(() -> {
            prefs.setProperty("player.shaderPreset", preset.id());
            savePrefs();
            toast("Downloaded & activated " + preset.title(), null, null);
            openSettingsSection("Player");
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            showError("Couldn't download shader " + preset.title() + ":\n" + ex.getMessage());
            openSettingsSection("Player");
          });
        }
      }, "cosmistream-shader-dl");
      t.setDaemon(true);
      t.start();
    };

    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) {
        if (!active) card.setColors(Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.BORDER_STRONG);
      }
      @Override public void mouseExited(MouseEvent e) {
        if (!active) card.setColors(fillCol, fillCol, borderCol);
      }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e)) activate.run();
      }
    };
    card.addMouseListener(ma);
    topRow.addMouseListener(ma);
    title.addMouseListener(ma);
    desc.addMouseListener(ma);
    badge.addMouseListener(ma);
    return card;
  }

  private void populateStreamingSettings(JPanel pane) {
    settingsPageHeader(pane, "Streaming", "Torrent cache, peer profile and transcode options");

    // Smart TV app (Samsung Tizen / LG webOS): this PC plays torrents, add-ons and plugins for it.
    Theme.RoundedPanel tvCard = settingsCard(pane, "TV app (Samsung / LG)");
    boolean tvOn = tvServer != null;
    Theme.ToggleSwitch tvToggle = new Theme.ToggleSwitch(tvOn, on -> {
      prefs.setProperty(TvServer.PREF_ENABLED, Boolean.toString(on));
      savePrefs();
      if (on) startTvServer(true);
      else stopTvServer();
      putPage(buildSettingsPage(), "Settings");
    });
    addRow(tvCard, settingsRow("Serve the CosmiStream TV app",
        "Lets the TV app on your network play torrents, add-ons and CloudStream plugins through this PC", tvToggle));
    if (tvOn) {
      // Selectable, with a Copy button each, so they can be pasted (into a phone's TV remote app, a chat, …).
      JPanel addrs = new JPanel();
      addrs.setOpaque(false);
      addrs.setLayout(new BoxLayout(addrs, BoxLayout.Y_AXIS));
      for (String a : lanAddresses()) addrs.add(copyableValue(a, !a.startsWith("(")));
      addRow(tvCard, settingsRow("Address to enter on the TV", "Type one of these into the TV app's Settings \u2192 Streaming", addrs));
      Theme.PillButton newPin = new Theme.PillButton("New PIN", Theme.PillButton.Style.OUTLINE).compact();
      newPin.addActionListener(e -> {
        prefs.setProperty(TvServer.PREF_PIN, TvServer.newPin());
        savePrefs();
        stopTvServer();
        tvDevices().clear(); // TVs that paired with the old PIN have to pair again
        startTvServer(true);
        putPage(buildSettingsPage(), "Settings");
      });
      JPanel pinRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
      pinRow.setOpaque(false);
      pinRow.add(copyableValue(prefs.getProperty(TvServer.PREF_PIN, ""), true));
      pinRow.add(newPin);
      addRow(tvCard, settingsRow("Pairing PIN", "Enter it on the TV after the address", pinRow));
    }

    // Torrents stream through CosmiStream's built-in engine; these Stremio-style servers are only status-checked.
    Theme.RoundedPanel srvCard = settingsCard(pane, "Stremio streaming servers (status only)");
    String rawUrls = prefs.getProperty("streaming.serverUrls", "http://127.0.0.1:11470/");
    List<String> urls = new ArrayList<>();
    for (String u : rawUrls.split("\\|")) {
      String t = u.trim();
      if (!t.isEmpty() && !urls.contains(t)) urls.add(t);
    }
    if (urls.isEmpty()) urls.add("http://127.0.0.1:11470/");
    String activeUrl = prefs.getProperty("streaming.activeServer", urls.get(0));
    if (!urls.contains(activeUrl)) activeUrl = urls.get(0);

    JPanel srvList = new JPanel();
    srvList.setOpaque(false);
    srvList.setLayout(new BoxLayout(srvList, BoxLayout.Y_AXIS));
    srvList.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel hdr = new JPanel(new BorderLayout());
    hdr.setOpaque(false);
    hdr.setBorder(Theme.pad(0, 14, 8, 18));
    JLabel hUrl = new JLabel("URL");
    hUrl.setFont(Theme.font(Font.BOLD, 12.5f));
    hUrl.setForeground(Theme.TEXT_MUTED);
    JLabel hSt = new JLabel("Status");
    hSt.setFont(Theme.font(Font.BOLD, 12.5f));
    hSt.setForeground(Theme.TEXT_MUTED);
    hdr.add(hUrl, BorderLayout.WEST);
    hdr.add(hSt, BorderLayout.EAST);
    hdr.setMaximumSize(new Dimension(Integer.MAX_VALUE, hdr.getPreferredSize().height));
    srvList.add(hdr);

    List<Runnable> probes = new ArrayList<>();
    for (String u : urls) {
      boolean sel = u.equals(activeUrl);
      Theme.RoundedPanel row = new Theme.RoundedPanel(999, Theme.SURFACE_ALT) {
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, Theme.s(48)); }
      };
      row.setLayout(new BorderLayout(12, 0));
      row.setBorder(Theme.pad(10, 16, 10, 18));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

      JLabel urlLbl = new JLabel(Theme.plain((sel ? "\u25C9  " : "\u25CB  ") + u));
      urlLbl.setFont(Theme.font(sel ? Font.BOLD : Font.PLAIN, 14f));
      urlLbl.setForeground(sel ? Theme.TEXT : Theme.TEXT_MUTED);
      row.add(urlLbl, BorderLayout.WEST);

      JLabel stLbl = new JLabel("\u25CF  Checking\u2026");
      stLbl.setFont(Theme.font(Font.BOLD, 13f));
      stLbl.setForeground(Theme.TEXT_MUTED);
      row.add(stLbl, BorderLayout.EAST);

      Runnable probe = () -> {
        stLbl.setText("\u25CF  Checking\u2026");
        stLbl.setForeground(Theme.TEXT_MUTED);
        Thread t = new Thread(() -> {
          boolean ok = probeStreamingServer(u);
          boolean builtInReady = u.startsWith("http://127.0.0.1:") && TorrentStreamer.isAvailable();
          SwingUtilities.invokeLater(() -> {
            if (ok) {
              stLbl.setText("\u25CF  Online");
              stLbl.setForeground(Theme.EMERALD);
            } else if (builtInReady) {
              stLbl.setText("\u25CF  Online (Built-in)");
              stLbl.setForeground(Theme.EMERALD);
            } else {
              stLbl.setText("\u25CF  Offline");
              stLbl.setForeground(Theme.DANGER);
            }
          });
        }, "cosmistream-srv-probe");
        t.setDaemon(true);
        t.start();
      };
      probes.add(probe);
      probe.run();

      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          prefs.setProperty("streaming.activeServer", u);
          savePrefs();
          openSettingsSection("Streaming");
        }
      });
      srvList.add(row);
      srvList.add(Box.createVerticalStrut(8));
    }

    JPanel btnBar = new JPanel(new BorderLayout());
    btnBar.setOpaque(false);
    btnBar.setBorder(Theme.pad(8, 2, 0, 2));
    Theme.PillButton addUrlBtn = new Theme.PillButton("Add URL", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLUS);
    addUrlBtn.addActionListener(e -> {
      String entered = Dialogs.input(frame, "Add URL", "Enter streaming server URL (e.g. http://127.0.0.1:11470/):", "http://", "Add");
      if (entered == null) return;
      String cleanUrl = entered.trim();
      if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
        showError("Server URL must start with http:// or https://");
        return;
      }
      if (!cleanUrl.endsWith("/")) cleanUrl = cleanUrl + "/";
      if (!urls.contains(cleanUrl)) urls.add(cleanUrl);
      prefs.setProperty("streaming.serverUrls", String.join("|", urls));
      prefs.setProperty("streaming.activeServer", cleanUrl);
      savePrefs();
      openSettingsSection("Streaming");
    });
    Theme.PillButton reloadBtn = new Theme.PillButton("Reload", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.REPLAY);
    reloadBtn.addActionListener(e -> {
      for (Runnable p : probes) p.run();
      toast("Re-checked streaming server status", null, null);
    });
    btnBar.add(addUrlBtn, BorderLayout.WEST);
    btnBar.add(reloadBtn, BorderLayout.EAST);
    btnBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(46)));
    srvList.add(btnBar);

    srvCard.add(srvList);

    Theme.RoundedPanel optsCard = settingsCard(pane, "Server options");
    String[] cacheOpts = {"No caching", "2 GiB", "5 GiB", "10 GiB", "20 GiB", "Unlimited"};
    addRow(optsCard, settingsRow("Cache size",
        "Maximum disk budget for torrent streaming cache and mpv read-ahead buffer",
        choiceValue(cacheOpts, prefs.getProperty("streaming.cacheSize", "10 GiB"), v -> {
          prefs.setProperty("streaming.cacheSize", v);
          savePrefs();
          applyTorrentProfileFromPrefs();
        })));

    String[] profiles = {"Default", "Soft", "Fast", "Ultra Fast", "Custom"};
    String curProf = prefs.getProperty("streaming.torrentProfile", "Default");
    addRow(optsCard, settingsRow("Torrent profile",
        "libtorrent peer connection limits, swarm connect boost and timeouts",
        choiceValue(profiles, curProf, v -> {
          prefs.setProperty("streaming.torrentProfile", v);
          savePrefs();
          applyTorrentProfileFromPrefs();
          openSettingsSection("Streaming");
        })));
    addRow(optsCard, settingsRow("Prepare torrents on hover",
        "Fetch a torrent's info (a few KB from its peers) when you hover or focus it, so playback starts at once. Peers see your IP then.",
        prefToggle("streaming.prefetch", "true")));
    addRow(optsCard, settingsRow("Public torrent-index search",
        "Also search Bitsearch and BT4G for torrents of the title (shown as their own sources). Off by default.",
        prefToggle("streaming.torrentSearch", "false")));
    addRow(optsCard, settingsRow("Open router ports",
        "Let torrents ask the router to forward a port (UPnP / NAT-PMP) for more peers. Off for privacy.",
        new Theme.ToggleSwitch(Boolean.parseBoolean(prefs.getProperty("streaming.openPorts", "false")), on -> {
          prefs.setProperty("streaming.openPorts", Boolean.toString(on));
          savePrefs();
          applyTorrentProfileFromPrefs();
        })));
    if ("Custom".equalsIgnoreCase(curProf)) {
      String[] connChoices = {"100", "150", "250", "400", "600"};
      addRow(optsCard, settingsRow("Custom max connections",
          "Maximum simultaneous peer connections for Custom torrent profile",
          choiceValue(connChoices, prefs.getProperty("streaming.customConnections", "250"), v -> {
            prefs.setProperty("streaming.customConnections", v);
            savePrefs();
            applyTorrentProfileFromPrefs();
          })));
    }

    addRow(optsCard, settingsRow("Transcode profile",
        "Decode / hardware pipeline override for incompatible or high-bitrate streams",
        prefChoice(new String[]{"Disabled", "Software (CPU)", "VAAPI (Intel/AMD)", "NVENC (NVIDIA)"},
            "streaming.transcodeProfile", "Disabled")));
  }

  private void applyTorrentProfileFromPrefs() {
    int customConns = 250;
    try { customConns = Integer.parseInt(prefs.getProperty("streaming.customConnections", "250")); }
    catch (NumberFormatException ignored) {}
    TorrentStreamer.openPorts = Boolean.parseBoolean(prefs.getProperty("streaming.openPorts", "false"));
    TorrentStreamer.configure(
        prefs.getProperty("streaming.torrentProfile", "Default"),
        prefs.getProperty("streaming.cacheSize", "10 GiB"),
        customConns);
  }

  private static boolean probeStreamingServer(String urlStr) {
    try {
      java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder()
          .connectTimeout(java.time.Duration.ofSeconds(2)).build();
      java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(urlStr))
          .timeout(java.time.Duration.ofSeconds(2)).GET().build();
      java.net.http.HttpResponse<Void> resp = http.send(req, java.net.http.HttpResponse.BodyHandlers.discarding());
      return resp.statusCode() >= 200 && resp.statusCode() < 500;
    } catch (Exception ex) {
      return false;
    }
  }

  /**
   * Report an Issue: the full redacted log goes to a file shown in the file manager (a link can't carry an
   * attachment; drag it into the issue's "Drop files" box), then the prefilled issue opens.
   */
  private void reportIssue() {
    Path logFile = null;
    try {
      String stamp = java.time.LocalDateTime.now().withNano(0).toString().replace(':', '-');
      Path home = Paths.get(System.getProperty("user.home"));
      Path dir = Files.isDirectory(home.resolve("Downloads")) ? home.resolve("Downloads") : downloadFolder();
      Files.createDirectories(dir);
      logFile = dir.resolve("cosmistream-log-" + stamp + ".txt");
      String full = DebugLog.recent(400, 400_000);
      Files.writeString(logFile, "CosmiStream v" + AutoUpdateClient.CURRENT_VERSION + " (" + AutoUpdateClient.detectMode() + ")  "
          + Platform.displayName() + "  " + System.getProperty("os.version") + "  Java " + System.getProperty("java.version") + "\n"
          + "Secrets, addresses, info hashes and your home folder are masked. Check before posting.\n\n"
          + (full.isEmpty() ? "(The app hasn't logged anything since it started.)" : full) + "\n");
      showInFileManager(logFile);
    } catch (IOException | RuntimeException ex) {
      logFile = null;
    }
    AutoUpdateClient.openUrl(bugReportUrl(logFile == null ? null : logFile.getFileName().toString()));
  }

  /** Opens the file manager with {@code file} selected (freedesktop FileManager1), else its folder. */
  private static void showInFileManager(Path file) {
    Thread t = new Thread(() -> {
      if (Platform.isUnixDesktop()) {
        try (DBus b = DBus.session()) {
          b.call("org.freedesktop.FileManager1", "/org/freedesktop/FileManager1", "org.freedesktop.FileManager1",
              "ShowItems", "ass", List.of(file.toUri().toString()), "").get(3, java.util.concurrent.TimeUnit.SECONDS);
          return;
        } catch (Exception ignored) {
          // no FileManager1 service: open the folder below
        }
      }
      DownloadsUi.openFolder(file.getParent());
    }, "cosmistream-show-log");
    t.setDaemon(true);
    t.start();
  }

  /** New CodeFloe issue prefilled with a template and non-personal diagnostics (no accounts, add-ons or history). */
  private String bugReportUrl(String logFileName) {
    String player = prefs.getProperty("player.engine", "mpv");
    String info = "- CosmiStream: v" + AutoUpdateClient.CURRENT_VERSION + " (" + AutoUpdateClient.detectMode() + ")\n"
        + "- OS: " + Platform.displayName() + " (" + System.getProperty("os.name") + " " + System.getProperty("os.version") + ")" + " " + System.getProperty("os.arch") + "\n"
        + "- Java: " + System.getProperty("java.version") + "\n"
        + "- Desktop: " + java.util.Objects.toString(System.getenv("XDG_CURRENT_DESKTOP"), "?") + " / "
        + java.util.Objects.toString(System.getenv("XDG_SESSION_TYPE"), "?") + "\n"
        + "- Player: " + player + "\n"
        + "- UI language: " + Locale.getDefault().toLanguageTag();
    String log = DebugLog.recent(60, 3500);
    String body = "**What happened?**\n\n\n**What did you expect?**\n\n\n**Steps to reproduce**\n1. \n\n**Environment**\n" + info
        + (log.isEmpty() ? "" : "\n\n<details><summary>Debug log (last lines, secrets removed; check before posting)</summary>\n\n```\n"
            + log + "\n```\n</details>")
        + (logFileName == null ? "" : "\n\n**Full log:** drag `" + logFileName + "` (in the folder that just opened) into the box below.");
    java.util.function.Function<String, String> enc =
        v -> java.net.URLEncoder.encode(v, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    return PROJECT_URL + "/issues/new?title=" + enc.apply("[Desktop] ") + "&body=" + enc.apply(body);
  }

  private void populateBackupUpdateSettings(JPanel pane) {
    settingsPageHeader(pane, "About", (Libre.ENABLED ? "CosmiStream Libre v" : "CosmiStream v") + AutoUpdateClient.CURRENT_VERSION + "  \u00B7  "
        + AutoUpdateClient.detectMode());

    Theme.RoundedPanel project = settingsCard(pane, "Project");
    Theme.PillButton srcBtn = new Theme.PillButton("Open on CodeFloe", Theme.PillButton.Style.OUTLINE).compact()
        .withIcon(Theme.Icon.EXTERNAL);
    srcBtn.addActionListener(e -> AutoUpdateClient.openUrl(PROJECT_URL));
    addRow(project, settingsRow("Source Code", "Libre software (GPLv3+), developed on CodeFloe", srcBtn));
    Theme.PillButton licencesBtn = new Theme.PillButton("Open on CodeFloe", Theme.PillButton.Style.OUTLINE).compact()
        .withIcon(Theme.Icon.EXTERNAL);
    licencesBtn.addActionListener(e -> AutoUpdateClient.openUrl(PROJECT_URL + "/src/branch/main/THIRD-PARTY-NOTICES.md"));
    addRow(project, settingsRow("Open-source licences", "What else CosmiStream includes, and under which licences", licencesBtn));
    Theme.PillButton issueBtn = new Theme.PillButton("Report an Issue", Theme.PillButton.Style.OUTLINE).compact()
        .withIcon(Theme.Icon.EXTERNAL);
    issueBtn.addActionListener(e -> reportIssue());
    addRow(project, settingsRow("Feedback", "Bugs, ideas and questions", issueBtn));

    Theme.RoundedPanel updateCard = settingsCard(pane, "Application");
    updateStatusLabel = new JLabel("Version " + AutoUpdateClient.CURRENT_VERSION + "  ·  Package: " + AutoUpdateClient.detectMode());
    updateStatusLabel.setFont(Theme.font(Font.PLAIN, 12.5f));
    updateStatusLabel.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton checkBtn = new Theme.PillButton("Check again", Theme.PillButton.Style.OUTLINE).compact();
    checkBtn.addActionListener(e -> checkUpdatesAsync(true));
    addRow(updateCard, settingsRow("Application Updates", updateStatusLabel, checkBtn));
    addRow(updateCard, settingsRow("Auto-check Updates on Startup", "Check CodeFloe releases automatically when CosmiStream launches",
        prefToggle("update.auto", "true")));

    Theme.RoundedPanel dataCard = settingsCard(pane, "Backup & Restore");
    List<BackupManager.AutoBackupEntry> snapshots = BackupManager.listAutoBackups(CONFIG_DIR);
    long lastAt = 0L;
    try { lastAt = Long.parseLong(prefs.getProperty("backup.last_at", "0")); } catch (NumberFormatException ignored) {}
    String lastText = lastAt > 0L
        ? I18n.dateTime(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(lastAt), java.time.ZoneId.systemDefault()))
        : "Never";

    addRow(dataCard, settingsRow("Auto-Backup",
        "Automatically save rotating snapshots (keeps last " + BackupManager.MAX_AUTO_BACKUPS + ") · Last: " + lastText,
        prefToggle("backup.auto", "true")));
    addRow(dataCard, settingsRow("Auto-Backup Schedule", "How often automatic local backups run on launch",
        prefChoice(new String[]{"daily", "weekly", "startup"}, "backup.frequency", "daily")));

    boolean backupLocked = !prefs.getProperty(BackupManager.PREF_PASSWORD, "").isEmpty();
    Theme.PillButton backupPassBtn = new Theme.PillButton(backupLocked ? "Change\u2026" : "Set Password\u2026", Theme.PillButton.Style.OUTLINE).compact();
    backupPassBtn.addActionListener(e -> backupPasswordDialog());
    addRow(dataCard, settingsRow("Backup Password", backupLocked
        ? "Backups are encrypted, automatic ones too. You need the password to restore them"
        : "Encrypt backups with a password, automatic ones too. Without one, anyone with the file can read it", backupPassBtn));

    Theme.PillButton backupNowBtn = new Theme.PillButton("Backup Now", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.DOWNLOAD);
    backupNowBtn.addActionListener(e -> exportBackupDialog());
    addRow(dataCard, settingsRow("Export Backup",
        "Save profiles, library, watched status, themes, add-ons and settings to a portable JSON file. "
            + "It includes add-on configuration keys (e.g. debrid) \u2014 keep it private", backupNowBtn));

    Theme.PillButton restoreFileBtn = new Theme.PillButton("Restore File\u2026", Theme.PillButton.Style.OUTLINE).compact();
    restoreFileBtn.addActionListener(e -> importBackupFromFileDialog());
    addRow(dataCard, settingsRow("Restore from File",
        "Import a CosmiStream backup exported from Desktop or Android / Android TV", restoreFileBtn));

    Theme.PillButton restoreAutoBtn = new Theme.PillButton(
        snapshots.isEmpty() ? "No Snapshots" : "Restore (" + snapshots.size() + ")\u2026",
        Theme.PillButton.Style.OUTLINE).compact();
    restoreAutoBtn.setEnabled(!snapshots.isEmpty());
    restoreAutoBtn.addActionListener(e -> restoreAutoBackupDialog(snapshots));
    addRow(dataCard, settingsRow("Restore Auto-Backup",
        "Restore from one of the local automatic snapshots in " + BackupManager.backupsDir(CONFIG_DIR), restoreAutoBtn));

    Theme.PillButton folderBtn = new Theme.PillButton("Open Folder", Theme.PillButton.Style.OUTLINE).compact();
    folderBtn.addActionListener(e -> {
      try { Files.createDirectories(CONFIG_DIR); } catch (IOException ignored) {}
      AutoUpdateClient.openFile(CONFIG_DIR);
    });
    addRow(dataCard, settingsRow("Data Folder", CONFIG_DIR.toString(), folderBtn));
  }

  private void exportBackupDialog() {
    String date = LocalDate.now().toString();
    java.io.File startDir = writableBackupDir();
    for (int attempt = 0; attempt < 3; attempt++) {
      Path dest = FilePicker.saveFile(frame, "Export CosmiStream Backup", startDir.toPath(),
          "cosmistream-backup-" + date + ".json", "CosmiStream Backup (*.json)", "json");
      if (dest == null) return;
      try {
        savePrefs();
        BackupManager.exportToFile(CONFIG_DIR, dest, profile, Theme.active().id(), prefs.getProperty(BackupManager.PREF_PASSWORD, ""));
        prefs.setProperty("backup.last_at", String.valueOf(System.currentTimeMillis()));
        savePrefs();
        showThemedInfo("Backup Saved", "Exported backup to:\n" + dest + "\n\n"
            + (prefs.getProperty(BackupManager.PREF_PASSWORD, "").isEmpty()
                ? "Keep this file private: it contains your add-ons' configuration (add-on URLs can include "
                    + "debrid / API keys). It was saved readable by your user only."
                : I18n.t("The backup is encrypted. Remember its password: the file can't be opened without it.")));
        return;
      } catch (java.nio.file.FileSystemException ex) { // incl. AccessDenied, read-only FS
        // Typically the Flatpak sandbox: home is read-only except Documents, Downloads and Videos.
        boolean flatpak = System.getenv("FLATPAK_ID") != null;
        showError("Can't write the backup to:\n" + dest.getParent() + "\n\n"
            + (flatpak ? "In the Flatpak, only Documents, Downloads and Videos are writable. " : "That folder is read-only. ")
            + "Choose another folder.");
        startDir = writableBackupDir();
      } catch (IOException ex) {
        showError("Backup failed:\n" + ex.getMessage());
        return;
      }
    }
  }

  /** First writable of ~/Documents, ~/Downloads, the download folder, home (falls back to home). */
  private java.io.File writableBackupDir() {
    Path home = Paths.get(System.getProperty("user.home"));
    List<Path> candidates = new ArrayList<>(List.of(home.resolve("Documents"), home.resolve("Downloads")));
    try {
      candidates.add(downloadFolder());
    } catch (RuntimeException ignored) {}
    candidates.add(home);
    for (Path p : candidates) {
      if (p != null && Files.isDirectory(p) && Files.isWritable(p)) return p.toFile();
    }
    return home.toFile();
  }

  private void importBackupFromFileDialog() {
    Path picked = FilePicker.openFile(frame, "Restore CosmiStream Backup", writableBackupDir().toPath(),
        "CosmiStream Backup (*.json)", "json");
    if (picked == null) return;
    confirmAndRestoreBackup(picked);
  }

  private void restoreAutoBackupDialog(List<BackupManager.AutoBackupEntry> snapshots) {
    if (snapshots.isEmpty()) return;
    String[] labels = snapshots.stream().map(BackupManager.AutoBackupEntry::label).toArray(String[]::new);
    int picked = Dialogs.choose(frame, "Restore Auto-Backup", "Choose a snapshot to restore:", labels, "Restore");
    if (picked >= 0) confirmAndRestoreBackup(snapshots.get(picked).file());
  }

  /** Opens a backup: an encrypted one with the password set here, else asks for it until it fits. Null = cancelled. */
  private Map<String, Object> openBackup(Path file) throws IOException {
    String password = prefs.getProperty(BackupManager.PREF_PASSWORD, "");
    String note = "";
    boolean own = true;
    while (true) {
      try {
        return BackupManager.read(file, password);
      } catch (BackupManager.PasswordNeededException | BackupCrypto.WrongPasswordException ex) {
        if (!own && ex instanceof BackupCrypto.WrongPasswordException) note = I18n.t("Wrong password, or the file is damaged") + "\n\n";
        own = false;
      }
      JPasswordField field = new JPasswordField(24);
      if (!Dialogs.confirm(frame, Dialogs.Kind.PLAIN, "Restore Backup",
          new Object[]{note + I18n.t("This backup is encrypted. Enter its password:"), field}, "Continue")) return null;
      password = new String(field.getPassword());
    }
  }

  private void backupPasswordDialog() {
    boolean has = !prefs.getProperty(BackupManager.PREF_PASSWORD, "").isEmpty();
    String note = "";
    while (true) {
      JPasswordField one = new JPasswordField(24), two = new JPasswordField(24);
      List<String> buttons = new ArrayList<>(List.of("Cancel", "Save"));
      if (has) buttons.add(1, "Remove Password");
      int pick = Dialogs.ask(frame, Dialogs.Kind.PLAIN, "Backup Password", new Object[]{
          note + I18n.t("A forgotten password can't be recovered: without it, encrypted backups can't be restored."),
          I18n.t("New password"), one, I18n.t("Repeat password"), two},
          buttons.toArray(new String[0]));
      if (has && pick == 1) {
        prefs.remove(BackupManager.PREF_PASSWORD);
      } else if (pick == buttons.size() - 1) {
        String p = new String(one.getPassword());
        if (p.length() < 8) { note = I18n.t("Use at least 8 characters.") + "\n\n"; continue; }
        if (!p.equals(new String(two.getPassword()))) { note = I18n.t("The passwords don't match.") + "\n\n"; continue; }
        prefs.setProperty(BackupManager.PREF_PASSWORD, p);
      } else {
        return;
      }
      savePrefs();
      putPage(buildSettingsPage(), "Settings");
      return;
    }
  }

  private void confirmAndRestoreBackup(Path file) {
    try {
      Map<String, Object> backup = openBackup(file);
      if (backup == null) return;
      BackupManager.Summary s = BackupManager.inspectBackup(backup);
      String msg = String.format(Locale.ROOT,
          "Restore %s backup (v%s)?\nProfiles: %d  ·  Library: %d  ·  Watched: %d  ·  Add-ons: %d\n\n"
              + "Current local library, profiles and settings will be replaced.",
          s.platform(), s.appVersion(), s.profilesCount(), s.libraryCount(), s.watchedCount(), s.addonsCount());
      if (!Dialogs.confirm(frame, Dialogs.Kind.WARNING, "Restore Backup", msg, "Restore")) return;
      Set<String> chosenAddons = chooseAddonsToRestore(BackupManager.listAddons(backup));
      if (chosenAddons == null) return; // cancelled
      localMedia.flush(); // a queued write must not land on the restored history
      String themeId = BackupManager.restoreBackup(CONFIG_DIR, backup, chosenAddons);
      reloadAfterRestore(themeId);
      showThemedInfo("Backup Restored", "Your profiles, library, themes and settings have been restored.");
    } catch (IOException ex) {
      showError("Could not restore backup:\n" + ex.getMessage());
    }
  }

  /**
   * Shows every add-on in a backup with a checkbox (checked by default) and a warning that add-ons run code. Returns
   * the keys the user kept checked, or null when the restore is cancelled.
   */
  private Set<String> chooseAddonsToRestore(List<BackupManager.AddonItem> items) {
    Set<String> keep = new LinkedHashSet<>();
    if (items.isEmpty()) return keep;
    JPanel panel = new JPanel(new BorderLayout(0, 10));
    JLabel warn = new JLabel("<html><div style='width:460px'><b>Add-ons run code inside CosmiStream and can access "
        + "your accounts and files. Only restore backups you made yourself or fully trust.</b><br><br>"
        + "Uncheck anything you don't recognise. Plugins are downloaded again over HTTPS from the host shown."
        + "</div></html>");
    panel.add(warn, BorderLayout.NORTH);
    JPanel list = new JPanel();
    list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
    List<JCheckBox> boxes = new ArrayList<>();
    List<BackupManager.AddonItem> boxItems = new ArrayList<>();
    for (BackupManager.AddonItem it : items) {
      String kind = switch (it.kind()) {
        case CLOUDSTREAM_REPO -> "CloudStream repository";
        case CLOUDSTREAM_PLUGIN -> "CloudStream plugin";
        case KODI_ZIP -> "Kodi add-on (ZIP)";
        case KODI_METADATA -> "Kodi add-on (no ZIP)";
      };
      String label = "<html><b>" + escapeHtml(it.name()) + "</b>  <span style='color:gray'>" + kind
          + (it.repo().isBlank() ? "" : " \u00B7 " + escapeHtml(it.repo()))
          + (it.host().isBlank() ? "" : " \u00B7 " + escapeHtml(it.host()))
          + (it.restorable() ? "" : " \u00B7 skipped: not HTTPS") + "</span></html>";
      JCheckBox cb = new JCheckBox(label, it.restorable());
      cb.setEnabled(it.restorable());
      cb.setAlignmentX(Component.LEFT_ALIGNMENT);
      list.add(cb);
      boxes.add(cb);
      boxItems.add(it);
    }
    JScrollPane sp = new JScrollPane(list);
    sp.setPreferredSize(new Dimension(520, Math.min(320, 40 + 26 * items.size())));
    panel.add(sp, BorderLayout.CENTER);
    if (!Dialogs.confirm(frame, Dialogs.Kind.PLAIN, "Restore Add-ons", panel, "Restore")) return null;
    for (int i = 0; i < boxes.size(); i++) {
      if (boxes.get(i).isSelected() && boxItems.get(i).restorable()) keep.add(boxItems.get(i).key());
    }
    return keep;
  }

  /**
   * One-time warning before the first CloudStream repository / Kodi ZIP is added. Must run on the EDT.
   * Returns false when the user cancels.
   */
  boolean confirmAddonTrustOnce(String what) {
    if ("true".equals(prefs.getProperty("trust.addonWarningAccepted"))) return true;
    if (!Dialogs.confirm(frame, Dialogs.Kind.WARNING, "Third-party Add-ons",
        what + "\n\nCloudStream plugins and Kodi add-ons are third-party code that runs inside CosmiStream. "
            + "They can access your accounts, settings and files, and contact any server.\n\n"
            + "Only install add-ons and repositories from sources you trust.", "Continue")) return false;
    prefs.setProperty("trust.addonWarningAccepted", "true");
    savePrefs();
    return true;
  }

  /** Called from a background thread by {@link KodiRuntime} before it installs missing dependencies. */
  private boolean confirmKodiDependencies(List<String> deps) {
    boolean[] ok = {false};
    Runnable ask = () -> {
      StringBuilder sb = new StringBuilder("This add-on needs "
          + deps.size() + " more add-on" + (deps.size() == 1 ? "" : "s")
          + " that will be installed and can run code inside CosmiStream:\n\n");
      int shown = 0;
      for (String d : deps) {
        if (shown++ >= 40) { sb.append("\u2026and ").append(deps.size() - 40).append(" more\n"); break; }
        sb.append("\u2022 ").append(d).append("\n");
      }
      sb.append("\nInstall them?");
      ok[0] = Dialogs.confirm(frame, Dialogs.Kind.WARNING, "Install Kodi Dependencies", sb.toString(), "Install");
    };
    if (SwingUtilities.isEventDispatchThread()) {
      ask.run();
    } else {
      try {
        SwingUtilities.invokeAndWait(ask);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        return false;
      } catch (java.lang.reflect.InvocationTargetException ex) {
        return false;
      }
    }
    return ok[0];
  }

  private static String escapeHtml(String s) {
    if (s == null) return "";
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
  }

  private void reloadAfterRestore(String themeId) {
    Theme.loadCustomThemes(THEMES_DIR);
    prefs.clear();
    prefs.putAll(loadPrefs());
    // Everything held in memory is read again, so none of it is written back over the restored files.
    localMedia.reload();
    webSources.clear();
    webSources.addAll(loadWebSources());
    liveTv.reload();
    dataProfile = null; // re-read this profile's Library / watch history (and split a pre-split backup)
    prefs.remove("profiles.dataSplit");
    ensureProfileData();
    stremioAddons.clear();
    stremioAddons.addAll(StremioAddons.loadInstalled(CONFIG_DIR));
    SniBypass.setEnabled(!"false".equalsIgnoreCase(prefs.getProperty("cloudstream.sniBypass", "true")));
    String targetTheme = (themeId != null && !themeId.isBlank()) ? themeId : prefs.getProperty("ui.theme", Theme.DEFAULT_ID);
    Theme.selectById(targetTheme);
    prefs.setProperty("ui.theme", Theme.active().id());
    prefs.setProperty(themeKey(profile), Theme.active().id());
    savePrefs();
    showShell();
    // Re-download any CloudStream .cs3 plugins restored from backup that aren't cached on disk yet.
    List<CloudStreamRepos.Plugin> pendingCs = new ArrayList<>();
    for (CloudStreamRepos.Plugin cp : CloudStreamRepos.loadInstalled(CONFIG_DIR)) {
      if (!cp.isInstalled() && !cp.url().isBlank()) pendingCs.add(cp);
    }
    if (!pendingCs.isEmpty()) {
      Thread t = new Thread(() -> {
        int restored = 0;
        for (CloudStreamRepos.Plugin cp : pendingCs) {
          try {
            CloudStreamRepos.downloadPlugin(CONFIG_DIR, cp);
            restored++;
          } catch (IOException ignored) {}
        }
        int done = restored;
        if (done > 0) {
          SwingUtilities.invokeLater(() -> toast("Restored " + done + " CloudStream plugin" + (done == 1 ? "" : "s") + " from backup", null, null));
        }
      }, "cosmistream-restore-cs");
      t.setDaemon(true);
      t.start();
    }
  }

  private void showThemedInfo(String headingText, String bodyText) {
    Dialogs.message(frame, Dialogs.Kind.PLAIN, headingText, bodyText);
  }

  /** Theme preview swatch: mini UI mock (rail, surface, accent pill) in the palette's own colors. */
  private JComponent buildThemeSwatchCard(Theme.Palette pal) {
    boolean isSelected = Theme.active().id().equals(pal.id());
    final boolean[] hov = {false};
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        Shape outer = new RoundRectangle2D.Float(0, 0, w, h, 22, 22);
        g2.setColor(pal.bg());
        g2.fill(outer);
        // mini rail
        g2.setColor(pal.sidebar());
        g2.fill(new RoundRectangle2D.Float(10, 10, 18, h - 56, 10, 10));
        g2.setColor(pal.accent());
        g2.fillRoundRect(13, 18, 12, 12, 5, 5);
        g2.setColor(Theme.alpha(pal.mutedText(), 140));
        g2.fillRoundRect(15, 38, 8, 8, 4, 4);
        g2.fillRoundRect(15, 54, 8, 8, 4, 4);
        // mini surface cards
        g2.setColor(pal.surface());
        g2.fillRoundRect(36, 10, w - 46, 30, 10, 10);
        g2.fillRoundRect(36, 46, (w - 52) / 2, h - 92, 10, 10);
        g2.fillRoundRect(42 + (w - 52) / 2, 46, (w - 52) / 2, h - 92, 10, 10);
        g2.setColor(pal.accent());
        g2.fillRoundRect(44, 19, 46, 12, 12, 12);
        g2.setColor(pal.secondaryAccent());
        g2.fillOval(96, 19, 12, 12);
        g2.setColor(Theme.alpha(pal.text(), 200));
        g2.fillRoundRect(46, 54, 40, 6, 6, 6);
        g2.setColor(Theme.alpha(pal.mutedText(), 160));
        g2.fillRoundRect(46, 64, 28, 5, 5, 5);
        // name
        g2.setFont(Theme.font(Font.BOLD, 13.5f));
        g2.setColor(pal.text());
        g2.drawString(pal.name(), 14, h - 16);
        if (isSelected) {
          g2.setColor(pal.accent());
          g2.fillOval(w - 30, h - 32, 20, 20);
          Theme.drawIcon(g2, Theme.Icon.CHECK, w - 26, h - 28, 12, pal.onAccent());
        }
        if (!pal.builtIn()) {
          g2.setColor(Theme.alpha(pal.text(), hov[0] ? 70 : 34));
          g2.fillOval(w - 30, 10, 20, 20);
          Theme.drawIcon(g2, Theme.Icon.CLOSE, w - 25, 15, 10, Theme.DANGER);
        }
        if (isSelected || hov[0]) {
          g2.setColor(isSelected ? Theme.GOLD : Theme.alpha(Theme.TEXT, 120));
          g2.setStroke(new BasicStroke(isSelected ? 2.6f : 1.6f));
          g2.draw(new RoundRectangle2D.Float(1.3f, 1.3f, w - 2.6f, h - 2.6f, 21, 21));
        } else {
          g2.setColor(Theme.alpha(Theme.TEXT, 26));
          g2.setStroke(new BasicStroke(1f));
          g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 22, 22));
        }
        g2.dispose();
      }
    };
    card.setPreferredSize(Theme.dim(200, 126));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText(Theme.plain(pal.builtIn() ? pal.name() : pal.name() + " (custom, x to delete)"));
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; card.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        boolean onDelete = !pal.builtIn() && e.getX() >= card.getWidth() - 34 && e.getY() <= 34;
        if (onDelete) {
          Theme.deleteCustomTheme(THEMES_DIR, pal.id());
          prefs.setProperty("ui.theme", Theme.active().id());
          prefs.setProperty(themeKey(profile), Theme.active().id());
          savePrefs();
          showShell();
          return;
        }
        Theme.applyPalette(pal);
        saveThemeChoice(pal.id());
        savePrefs();
        showShell();
      }
    });
    return card;
  }

  private void openMetadataApiKeysDialog() {
    JDialog dlg = new JDialog(frame, "Metadata Provider API Keys", true);

    JPanel form = new JPanel(new GridLayout(0, 2, Theme.s(12), Theme.s(10)));
    form.setOpaque(false);
    JTextField tmdb = Dialogs.style(new JTextField(prefs.getProperty("meta.tmdbApiKey", "")));
    JTextField mdblist = Dialogs.style(new JTextField(prefs.getProperty("meta.mdblistApiKey", "")));
    form.add(new JLabel("TMDB API Key:")); form.add(tmdb);
    form.add(new JLabel("MDBList API Key:")); form.add(mdblist);

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.GLASS).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save Keys", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      prefs.setProperty("meta.tmdbApiKey", tmdb.getText().trim());
      prefs.setProperty("meta.mdblistApiKey", mdblist.getText().trim());
      savePrefs();
      dlg.dispose();
    });

    JPanel content = Dialogs.chrome(Theme.Icon.DATABASE, Theme.GOLD, "Metadata API Keys (Stored Locally)",
        null, Dialogs.natural(form), null, cancel, save);
    Dialogs.present(dlg, frame, content, 500, 0, save);
  }

  /** Full-page Theme Studio: live miniature app preview, WCAG contrast checker, starter presets & 6-role studio. */
  private void openCustomThemeDialog() {
    if (quickLook != null) quickLook.hide();
    Runnable goBack = () -> {
      navigateTo("Settings");
      openSettingsSection("Themes");
    };

    final Color[] chosen = {
        Theme.BG,
        Theme.SIDEBAR,
        Theme.SURFACE,
        Theme.GOLD,
        Theme.INDIGO,
        Theme.TEXT
    };
    final String[] roleNames = {"Background", "Sidebar", "Card Surface", "Primary Accent", "Secondary Accent", "Text Color"};
    final String[] roleHints = {
        "Main app canvas backdrop",
        "Navigation rail & side drawers",
        "Cards, settings rows & popups",
        "Primary buttons, active badges & glow",
        "Secondary tags, gradients & highlights",
        "Primary headings & body typography"
    };
    final String[][] roleQuickSwatches = {
        {"#080A12", "#000000", "#111827", "#140D1B", "#0B1914", "#F4F1EA"},
        {"#0D101B", "#08080A", "#182032", "#1C1326", "#0F221C", "#EAE5DA"},
        {"#161B2B", "#141418", "#1F293D", "#271B36", "#152E26", "#FFFFFF"},
        {"#F5C518", "#F43F5E", "#38BDF8", "#34D399", "#A855F7", "#FB923C"},
        {"#6366F1", "#EC4899", "#14B8A6", "#F59E0B", "#8B5CF6", "#06B6D4"},
        {"#F8FAFC", "#F2EAD3", "#E2E8F0", "#FFFFFF", "#1E293B", "#18181B"}
    };
    final Object[][] starterPresets = {
        {"Active", Theme.BG, Theme.SIDEBAR, Theme.SURFACE, Theme.GOLD, Theme.INDIGO, Theme.TEXT},
        {"Midnight Gold", new Color(0x090C16), new Color(0x0E1322), new Color(0x161D31), new Color(0xF5C518), new Color(0x6366F1), new Color(0xF8FAFC)},
        {"Sakura Dusk", new Color(0x160D1A), new Color(0x1F1324), new Color(0x2B1B32), new Color(0xF472B6), new Color(0xC084FC), new Color(0xFDF2F8)},
        {"Emerald Forest", new Color(0x081512), new Color(0x0D201B), new Color(0x142E27), new Color(0x34D399), new Color(0x2DD4BF), new Color(0xECFDF5)},
        {"Crimson Noir", new Color(0x12090B), new Color(0x1B0E11), new Color(0x28151A), new Color(0xF43F5E), new Color(0xFB923C), new Color(0xFFF1F2)},
        {"Nordic Ice", new Color(0xF3F6FA), new Color(0xE8EEF5), new Color(0xFFFFFF), new Color(0x2563EB), new Color(0x0EA5E9), new Color(0x0F172A)},
        {"OLED Pure", new Color(0x000000), new Color(0x08080A), new Color(0x141418), new Color(0xF5C518), new Color(0x38BDF8), new Color(0xFFFFFF)}
    };

    JTextField nameField = new JTextField("My Cosmic Theme");
    JTextField[] hexFields = new JTextField[6];
    JComponent[] swatchBtns = new JComponent[6];
    boolean[] updatingFields = {false};

    JPanel root = new JPanel(new BorderLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.setPaint(new RadialGradientPaint(getWidth() * 0.25f, getHeight() * 0.25f, Math.max(300f, getWidth() * 0.48f),
            new float[]{0f, 1f}, new Color[]{Theme.alpha(chosen[3], Theme.isLight() ? 34 : 44), Theme.alpha(Theme.BG, 0)}));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
      }
    };
    root.setBorder(Theme.pad(TOP_INSET, SIDE_PAD, 24, SIDE_PAD));

    // Top bar
    JPanel topBar = new JPanel(new BorderLayout(16, 0));
    topBar.setOpaque(false);
    topBar.setBorder(Theme.pad(0, 0, 18, 0));
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back (Esc)", 42);
    backBtn.addActionListener(e -> goBack.run());
    JPanel backWrap = new JPanel(new GridBagLayout());
    backWrap.setOpaque(false);
    backWrap.add(backBtn);
    topBar.add(backWrap, BorderLayout.WEST);

    JPanel headTitles = new JPanel();
    headTitles.setOpaque(false);
    headTitles.setLayout(new BoxLayout(headTitles, BoxLayout.Y_AXIS));
    JLabel hTitle = new JLabel("Theme Studio");
    hTitle.setFont(Theme.tracked(Font.BOLD, 30f, -0.01f));
    hTitle.setForeground(Theme.TEXT);
    JLabel hSub = new JLabel("Craft a custom CosmiStream palette with live preview and contrast verification");
    hSub.setFont(Theme.font(Font.PLAIN, 14f));
    hSub.setForeground(Theme.TEXT_MUTED);
    headTitles.add(hTitle);
    headTitles.add(Box.createVerticalStrut(3));
    headTitles.add(hSub);
    topBar.add(headTitles, BorderLayout.CENTER);

    Theme.PillButton importBtn = new Theme.PillButton("Import JSON", Theme.PillButton.Style.GLASS).compact().withIcon(Theme.Icon.DOWNLOAD);
    importBtn.addActionListener(e -> openImportThemeDialog());
    JPanel headRight = new JPanel(new GridBagLayout());
    headRight.setOpaque(false);
    headRight.add(importBtn);
    topBar.add(headRight, BorderLayout.EAST);
    root.add(topBar, BorderLayout.NORTH);

    // ---- LEFT COLUMN: Live Miniature CosmiStream App Preview + Contrast + Presets ----
    JPanel leftCol = new JPanel();
    leftCol.setOpaque(false);
    leftCol.setLayout(new BoxLayout(leftCol, BoxLayout.Y_AXIS));
    leftCol.setPreferredSize(Theme.dim(410, 560));

    Theme.RoundedPanel previewShell = new Theme.RoundedPanel(24, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    previewShell.setLayout(new BorderLayout(0, 12));
    previewShell.setBorder(Theme.pad(18, 18, 16, 18));
    previewShell.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel prevHead = new JPanel(new BorderLayout());
    prevHead.setOpaque(false);
    JLabel prevTitle = new JLabel("Live Preview");
    prevTitle.setFont(Theme.font(Font.BOLD, 14.5f));
    prevTitle.setForeground(Theme.TEXT);
    JLabel contrastBadge = new JLabel();
    contrastBadge.setFont(Theme.font(Font.BOLD, 12f));
    prevHead.add(prevTitle, BorderLayout.WEST);
    prevHead.add(contrastBadge, BorderLayout.EAST);
    previewShell.add(prevHead, BorderLayout.NORTH);

    JComponent miniApp = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        Color bg = chosen[0], side = chosen[1], surf = chosen[2], acc = chosen[3], acc2 = chosen[4], txt = chosen[5];
        Color muted = Theme.blend(bg, txt, 0.60f);

        Shape frameShape = new RoundRectangle2D.Float(1, 1, w - 2, h - 2, 18, 18);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(frameShape);

        // Background canvas
        a.setColor(bg);
        a.fillRect(0, 0, w, h);

        // Miniature sidebar
        int sw = 68;
        a.setColor(side);
        a.fillRect(0, 0, sw, h);
        a.setColor(Theme.alpha(txt, 22));
        a.drawLine(sw, 0, sw, h);
        // Sidebar brand dot + nav pills
        a.setColor(acc);
        a.fillOval(22, 16, 24, 24);
        a.setColor(isLightColor(acc) ? new Color(16, 18, 24) : Color.WHITE);
        Theme.drawIcon(a, Theme.Icon.PLAY, 28, 22, 12, isLightColor(acc) ? new Color(16, 18, 24) : Color.WHITE);
        for (int i = 0; i < 4; i++) {
          int ny = 58 + i * 32;
          if (i == 0) {
            a.setColor(Theme.alpha(acc, 42));
            a.fillRoundRect(10, ny, sw - 20, 24, 12, 12);
            a.setColor(acc);
            a.fillRoundRect(4, ny + 4, 3, 16, 3, 3);
          }
          a.setColor(i == 0 ? acc : Theme.alpha(txt, 110));
          a.fillRoundRect(20, ny + 8, sw - 40, 8, 4, 4);
        }

        // Main area: title bar + Hero banner
        int mx = sw + 16;
        int mw = w - mx - 16;
        String tName = nameField.getText().trim().isEmpty() ? "My Cosmic Theme" : nameField.getText().trim();
        a.setFont(Theme.font(Font.BOLD, 12.5f));
        a.setColor(txt);
        a.drawString(ellipsize(tName, a.getFontMetrics(), mw - 60), mx, 28);
        // Secondary accent chip top-right
        a.setColor(Theme.alpha(acc2, 55));
        a.fillRoundRect(w - 64, 14, 48, 20, 10, 10);
        a.setFont(Theme.font(Font.BOLD, 9.5f));
        a.setColor(acc2);
        a.drawString("4K HDR", w - 58, 27);

        // Hero card
        int hy = 42, hh = 112;
        Shape heroShape = new RoundRectangle2D.Float(mx, hy, mw, hh, 14, 14);
        a.setPaint(new GradientPaint(mx, hy, Theme.blend(surf, acc2, 0.22f), mx + mw, hy + hh, surf));
        a.fill(heroShape);
        a.setColor(Theme.alpha(txt, 24));
        a.draw(heroShape);

        a.setFont(Theme.font(Font.BOLD, 16f));
        a.setColor(txt);
        a.drawString("Dune: Part Three", mx + 14, hy + 30);
        a.setFont(Theme.font(Font.PLAIN, 10.5f));
        a.setColor(muted);
        a.drawString("2026  •  Sci-Fi  •  IMDb 7.9", mx + 14, hy + 48);
        a.drawString("Political plots and a galaxy-wide journey.", mx + 14, hy + 64);

        // Primary Accent Play button + Outline chip
        a.setColor(acc);
        a.fillRoundRect(mx + 14, hy + 76, 80, 24, 12, 12);
        a.setColor(isLightColor(acc) ? new Color(16, 18, 24) : Color.WHITE);
        a.setFont(Theme.font(Font.BOLD, 10.5f));
        a.drawString("▶  Play", mx + 32, hy + 92);
        a.setColor(Theme.alpha(txt, 26));
        a.fillRoundRect(mx + 102, hy + 76, 72, 24, 12, 12);
        a.setColor(txt);
        a.drawString("+ Library", mx + 114, hy + 92);

        // Mini poster row underneath
        int py = hy + hh + 14;
        int cardW = (mw - 20) / 3;
        int cardH = h - py - 14;
        for (int i = 0; i < 3; i++) {
          int cx = mx + i * (cardW + 10);
          a.setColor(surf);
          a.fillRoundRect(cx, py, cardW, cardH, 10, 10);
          a.setPaint(new GradientPaint(cx, py, Theme.blend(surf, i == 0 ? acc : (i == 1 ? acc2 : muted), 0.30f),
              cx, py + cardH - 22, surf));
          a.fillRoundRect(cx + 4, py + 4, cardW - 8, Math.max(20, cardH - 26), 7, 7);
          if (i == 0) {
            a.setColor(acc);
            a.setStroke(new BasicStroke(1.6f));
            a.drawRoundRect(cx, py, cardW, cardH, 10, 10);
            a.setStroke(new BasicStroke(1f));
          }
          a.setColor(txt);
          a.fillRoundRect(cx + 6, py + cardH - 16, (int) (cardW * 0.65), 6, 3, 3);
        }
        a.dispose();

        g2.setColor(Theme.BORDER_STRONG);
        g2.draw(frameShape);
        g2.dispose();
      }
    };
    miniApp.setPreferredSize(Theme.dim(374, 276));
    previewShell.add(miniApp, BorderLayout.CENTER);

    JPanel prevFoot = new JPanel(new BorderLayout(8, 0));
    prevFoot.setOpaque(false);
    Theme.PillButton autoContrastBtn = new Theme.PillButton("Auto-Fix Text Contrast", Theme.PillButton.Style.GLASS).compact();
    Theme.PillButton randThemeBtn = new Theme.PillButton("Randomize", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.SPARKLE);
    prevFoot.add(autoContrastBtn, BorderLayout.WEST);
    prevFoot.add(randThemeBtn, BorderLayout.EAST);
    previewShell.add(prevFoot, BorderLayout.SOUTH);
    leftCol.add(previewShell);
    leftCol.add(Box.createVerticalStrut(16));

    // Starter Presets card
    Theme.RoundedPanel presetCard = new Theme.RoundedPanel(22, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    presetCard.setLayout(new BoxLayout(presetCard, BoxLayout.Y_AXIS));
    presetCard.setBorder(Theme.pad(16, 18, 16, 18));
    presetCard.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel presTitle = new JLabel("Starter Palettes");
    presTitle.setFont(Theme.font(Font.BOLD, 14.5f));
    presTitle.setForeground(Theme.TEXT);
    presTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
    presetCard.add(presTitle);
    presetCard.add(Box.createVerticalStrut(10));
    JPanel presetFlow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
    presetFlow.setOpaque(false);
    presetFlow.setBorder(Theme.pad(0, -8, 0, 0));
    presetFlow.setAlignmentX(Component.LEFT_ALIGNMENT);

    Runnable refreshStudio = () -> {
      updatingFields[0] = true;
      for (int i = 0; i < 6; i++) {
        if (hexFields[i] != null) hexFields[i].setText(Theme.toHex(chosen[i]));
        if (swatchBtns[i] != null) swatchBtns[i].repaint();
      }
      updatingFields[0] = false;
      double ratio = contrastRatio(chosen[0], chosen[5]);
      String grade = ratio >= 7.0 ? "AAA" : ratio >= 4.5 ? "AA" : "Low";
      contrastBadge.setText("Contrast " + I18n.num(ratio, 1) + ":1 · " + grade);
      contrastBadge.setForeground(ratio >= 7.0 ? Theme.EMERALD : ratio >= 4.5 ? Theme.GOLD : Theme.DANGER);
      miniApp.repaint();
      root.repaint();
    };

    for (Object[] sp : starterPresets) {
      String pName = (String) sp[0];
      Color pBg = (Color) sp[1], pAcc = (Color) sp[4];
      JButton pb = new JButton(pName) {
        private boolean hov;
        {
          addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { hov = true; repaint(); }
            @Override public void mouseExited(MouseEvent e) { hov = false; repaint(); }
          });
        }
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
          int w = getWidth(), h = getHeight();
          g2.setColor(hov ? Theme.SURFACE_ALT : Theme.alpha(Theme.TEXT, 14));
          g2.fillRoundRect(0, 0, w, h, h, h);
          g2.setColor(Theme.BORDER);
          g2.drawRoundRect(0, 0, w - 1, h - 1, h, h);
          g2.setColor(pBg);
          g2.fillOval(8, (h - 16) / 2, 16, 16);
          g2.setColor(pAcc);
          g2.fillOval(16, (h - 12) / 2, 12, 12);
          g2.setFont(getFont());
          g2.setColor(Theme.TEXT);
          FontMetrics fm = g2.getFontMetrics();
          g2.drawString(getText(), 34, (h + fm.getAscent() - fm.getDescent()) / 2f);
          g2.dispose();
        }
        @Override public Dimension getPreferredSize() {
          FontMetrics fm = getFontMetrics(getFont());
          return new Dimension(fm.stringWidth(getText()) + 48, Theme.s(32));
        }
      };
      pb.setFont(Theme.font(Font.BOLD, 12f));
      pb.setContentAreaFilled(false);
      pb.setBorderPainted(false);
      pb.setFocusPainted(false);
      pb.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      pb.addActionListener(e -> {
        for (int i = 0; i < 6; i++) chosen[i] = (Color) sp[i + 1];
        if (!"Active".equals(pName)) nameField.setText(pName + " Custom");
        refreshStudio.run();
      });
      presetFlow.add(pb);
    }
    presetCard.add(presetFlow);
    leftCol.add(presetCard);

    autoContrastBtn.addActionListener(e -> {
      chosen[5] = isLightColor(chosen[0]) ? new Color(0x0F172A) : new Color(0xF8FAFC);
      refreshStudio.run();
    });
    randThemeBtn.addActionListener(e -> {
      java.util.Random r = new java.util.Random();
      float hue = r.nextFloat();
      boolean light = r.nextInt(5) == 0;
      if (light) {
        chosen[0] = Color.getHSBColor(hue, 0.08f, 0.96f);
        chosen[1] = Color.getHSBColor(hue, 0.12f, 0.91f);
        chosen[2] = Color.WHITE;
        chosen[3] = Color.getHSBColor(hue, 0.78f, 0.78f);
        chosen[4] = Color.getHSBColor((hue + 0.14f) % 1f, 0.70f, 0.75f);
        chosen[5] = new Color(0x0F172A);
      } else {
        chosen[0] = Color.getHSBColor(hue, 0.36f, 0.09f);
        chosen[1] = Color.getHSBColor(hue, 0.34f, 0.13f);
        chosen[2] = Color.getHSBColor(hue, 0.30f, 0.18f);
        chosen[3] = Color.getHSBColor((hue + 0.12f) % 1f, 0.78f, 0.94f);
        chosen[4] = Color.getHSBColor((hue + 0.55f) % 1f, 0.70f, 0.88f);
        chosen[5] = new Color(0xF8FAFC);
      }
      refreshStudio.run();
    });

    // ---- RIGHT COLUMN: Theme Name + 6 Color Role Studio Cards ----
    JPanel rightCol = new JPanel();
    rightCol.setOpaque(false);
    rightCol.setLayout(new BoxLayout(rightCol, BoxLayout.Y_AXIS));

    Theme.RoundedPanel nameCard = new Theme.RoundedPanel(20, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    nameCard.setLayout(new BoxLayout(nameCard, BoxLayout.Y_AXIS));
    nameCard.setBorder(Theme.pad(14, 18, 16, 18));
    nameCard.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel nLbl = new JLabel("Theme Name");
    nLbl.setFont(Theme.font(Font.BOLD, 14f));
    nLbl.setForeground(Theme.TEXT);
    nLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
    nameCard.add(nLbl);
    nameCard.add(Box.createVerticalStrut(8));
    Theme.RoundedPanel nameWrap = new Theme.RoundedPanel(12, Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.BORDER);
    nameWrap.setLayout(new BorderLayout());
    nameWrap.setBorder(Theme.pad(9, 14, 9, 14));
    nameWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    nameWrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(44)));
    nameField.setOpaque(false);
    nameField.setBorder(BorderFactory.createEmptyBorder());
    nameField.setForeground(Theme.TEXT);
    nameField.setCaretColor(Theme.GOLD);
    nameField.setFont(Theme.font(Font.BOLD, 15f));
    nameField.getDocument().addDocumentListener(new DocumentListener() {
      @Override public void insertUpdate(DocumentEvent e) { miniApp.repaint(); }
      @Override public void removeUpdate(DocumentEvent e) { miniApp.repaint(); }
      @Override public void changedUpdate(DocumentEvent e) { miniApp.repaint(); }
    });
    nameWrap.add(nameField, BorderLayout.CENTER);
    nameCard.add(nameWrap);
    nameCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, nameCard.getPreferredSize().height + 6));
    rightCol.add(nameCard);
    rightCol.add(Box.createVerticalStrut(12));

    JPanel rolesGrid = new JPanel(new GridLayout(0, 2, 12, 12));
    rolesGrid.setOpaque(false);
    rolesGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (int i = 0; i < 6; i++) {
      final int idx = i;
      Theme.RoundedPanel rc = new Theme.RoundedPanel(18, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
      rc.setLayout(new BoxLayout(rc, BoxLayout.Y_AXIS));
      rc.setBorder(Theme.pad(14, 16, 14, 16));

      JPanel topRow = new JPanel(new BorderLayout(10, 0));
      topRow.setOpaque(false);
      topRow.setAlignmentX(Component.LEFT_ALIGNMENT);

      JComponent swatch = new JComponent() {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setColor(chosen[idx]);
          g2.fillRoundRect(1, 1, getWidth() - 2, getHeight() - 2, 12, 12);
          g2.setColor(Theme.alpha(Theme.TEXT, 75));
          g2.drawRoundRect(1, 1, getWidth() - 2, getHeight() - 2, 12, 12);
          g2.dispose();
        }
      };
      swatch.setPreferredSize(Theme.dim(38, 38));
      swatch.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      swatch.setToolTipText("Click to open colour picker for " + roleNames[idx]);
      swatch.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          Color p = JColorChooser.showDialog(root, "Pick " + roleNames[idx], chosen[idx]);
          if (p != null) {
            chosen[idx] = p;
            refreshStudio.run();
          }
        }
      });
      swatchBtns[idx] = swatch;

      JPanel info = new JPanel();
      info.setOpaque(false);
      info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
      JLabel rn = new JLabel(roleNames[idx]);
      rn.setFont(Theme.font(Font.BOLD, 13.5f));
      rn.setForeground(Theme.TEXT);
      JLabel rh = new JLabel(roleHints[idx]);
      rh.setFont(Theme.font(Font.PLAIN, 11.5f));
      rh.setForeground(Theme.TEXT_MUTED);
      info.add(rn);
      info.add(rh);

      JTextField hex = new JTextField(Theme.toHex(chosen[idx]), 7);
      hex.setFont(new Font(Font.MONOSPACED, Font.BOLD, 12));
      hex.setForeground(Theme.TEXT);
      hex.setBackground(Theme.SURFACE_ALT);
      hex.setCaretColor(Theme.GOLD);
      hex.setBorder(BorderFactory.createCompoundBorder(
          BorderFactory.createLineBorder(Theme.BORDER, 1, true), Theme.pad(4, 7, 4, 7)));
      hex.getDocument().addDocumentListener(new DocumentListener() {
        private void parse() {
          if (updatingFields[0]) return;
          String t = hex.getText().trim();
          if (t.matches("^#?[0-9A-Fa-f]{6}$")) {
            String clean = t.startsWith("#") ? t : ("#" + t);
            chosen[idx] = Color.decode(clean);
            swatch.repaint();
            double ratio = contrastRatio(chosen[0], chosen[5]);
            String grade = ratio >= 7.0 ? "AAA" : ratio >= 4.5 ? "AA" : "Low";
            contrastBadge.setText("Contrast " + I18n.num(ratio, 1) + ":1 · " + grade);
            contrastBadge.setForeground(ratio >= 7.0 ? Theme.EMERALD : ratio >= 4.5 ? Theme.GOLD : Theme.DANGER);
            miniApp.repaint();
            root.repaint();
          }
        }
        @Override public void insertUpdate(DocumentEvent e) { parse(); }
        @Override public void removeUpdate(DocumentEvent e) { parse(); }
        @Override public void changedUpdate(DocumentEvent e) { parse(); }
      });
      hexFields[idx] = hex;

      topRow.add(swatch, BorderLayout.WEST);
      topRow.add(info, BorderLayout.CENTER);
      topRow.add(hex, BorderLayout.EAST);
      rc.add(topRow);
      rc.add(Box.createVerticalStrut(10));

      JPanel miniSwatches = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
      miniSwatches.setOpaque(false);
      miniSwatches.setBorder(Theme.pad(0, -7, 0, 0));
      miniSwatches.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (String sh : roleQuickSwatches[idx]) {
        Color sc = Color.decode(sh);
        JComponent dot = new JComponent() {
          @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.enableAA(g2);
            boolean sel = sc.getRGB() == chosen[idx].getRGB();
            g2.setColor(sc);
            g2.fillOval(2, 2, 20, 20);
            g2.setColor(sel ? Theme.GOLD : Theme.alpha(Theme.TEXT, 65));
            g2.setStroke(new BasicStroke(sel ? 2.2f : 1f));
            g2.drawOval(1, 1, 22, 22);
            g2.dispose();
          }
        };
        dot.setPreferredSize(Theme.dim(24, 24));
        dot.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        dot.setToolTipText(sh);
        dot.addMouseListener(new MouseAdapter() {
          @Override public void mouseClicked(MouseEvent e) {
            chosen[idx] = sc;
            refreshStudio.run();
            rolesGrid.repaint();
          }
        });
        miniSwatches.add(dot);
      }
      rc.add(miniSwatches);
      rolesGrid.add(rc);
    }
    rightCol.add(rolesGrid);

    JPanel studio = new JPanel(new BorderLayout(24, 0));
    studio.setOpaque(false);
    JPanel leftWrap = new JPanel(new BorderLayout());
    leftWrap.setOpaque(false);
    leftWrap.add(leftCol, BorderLayout.NORTH);
    studio.add(leftWrap, BorderLayout.WEST);
    studio.add(rightCol, BorderLayout.CENTER);

    JScrollPane scroll = Theme.modernScroll(studio, false);
    root.add(scroll, BorderLayout.CENTER);

    // Footer
    JPanel footer = new JPanel(new BorderLayout());
    footer.setOpaque(false);
    footer.setBorder(Theme.pad(16, 0, 0, 0));
    Theme.PillButton resetBtn = new Theme.PillButton("Reset to Active", Theme.PillButton.Style.OUTLINE).compact();
    resetBtn.addActionListener(e -> {
      chosen[0] = Theme.BG; chosen[1] = Theme.SIDEBAR; chosen[2] = Theme.SURFACE;
      chosen[3] = Theme.GOLD; chosen[4] = Theme.INDIGO; chosen[5] = Theme.TEXT;
      refreshStudio.run();
    });
    footer.add(resetBtn, BorderLayout.WEST);

    JPanel rightFoot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    rightFoot.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton(I18n.t("Cancel"), Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> goBack.run());
    Theme.PillButton save = new Theme.PillButton("Save & Apply Theme", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.CHECK);
    save.addActionListener(e -> {
      String rawName = sanitizeProfileName(nameField.getText());
      if (rawName.isEmpty()) { showError("Please enter a theme name."); nameField.requestFocusInWindow(); return; }
      String id = "custom-" + rawName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-");
      Color muted = Theme.blend(chosen[0], chosen[5], 0.62f);
      Theme.Palette custom = new Theme.Palette(
          id, rawName, chosen[0], chosen[1], chosen[2], chosen[3], chosen[4], chosen[5], muted, false
      );
      try {
        Theme.saveCustomTheme(THEMES_DIR, custom);
        Theme.applyPalette(custom);
        saveThemeChoice(custom.id());
        savePrefs();
        showShell();
        openSettingsSection("Themes");
      } catch (IOException ex) {
        showError("Could not save custom theme:\n" + ex.getMessage());
      }
    });
    rightFoot.add(cancel);
    rightFoot.add(save);
    footer.add(rightFoot, BorderLayout.EAST);
    root.add(footer, BorderLayout.SOUTH);

    refreshStudio.run();
    root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
        KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "themeStudioBack");
    root.getActionMap().put("themeStudioBack", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { goBack.run(); }
    });

    putPage(root, "ThemeStudio");
    detailsItemId = null;
    customPage = true;
    jellyfin.invalidate();
    pageCards.show(pageHost, "ThemeStudio");
    pageHost.revalidate();
    pageHost.repaint();
  }

  private static double relLuminance(Color c) {
    double[] rgb = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
    for (int i = 0; i < 3; i++) {
      rgb[i] = rgb[i] <= 0.03928 ? (rgb[i] / 12.92) : Math.pow((rgb[i] + 0.055) / 1.055, 2.4);
    }
    return 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2];
  }

  private static double contrastRatio(Color a, Color b) {
    double l1 = relLuminance(a), l2 = relLuminance(b);
    return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
  }

  private void openImportThemeDialog() {
    JTextArea area = new JTextArea(Theme.toThemeJson(Theme.active()), 12, 42);
    area.setBackground(Theme.SURFACE_ALT);
    area.setForeground(Theme.TEXT);
    area.setCaretColor(Theme.GOLD);
    area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    if (!Dialogs.confirm(frame, Dialogs.Kind.PLAIN, "Paste Theme JSON to Import", new JScrollPane(area), "Import")) return;
    try {
      Theme.Palette imported = Theme.parseThemeJson(area.getText());
      Theme.saveCustomTheme(THEMES_DIR, imported);
      Theme.applyPalette(imported);
      saveThemeChoice(imported.id());
      savePrefs();
      showShell();
    } catch (Exception ex) {
      showError("Invalid theme JSON:\n" + ex.getMessage());
    }
  }

  private void showExportThemeDialog() {
    JTextArea area = new JTextArea(Theme.toThemeJson(Theme.active()), 12, 42);
    area.setEditable(false);
    area.setBackground(Theme.SURFACE_ALT);
    area.setForeground(Theme.TEXT);
    area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    Dialogs.message(frame, Dialogs.Kind.PLAIN, "Active Theme JSON (" + Theme.active().name() + ")", new JScrollPane(area));
  }

  // =========================================================================
  // 7. AUTO-UPDATE CHECK & INSTALL FLOW
  // =========================================================================

  private void checkUpdatesAsync(boolean interactive) {
    if (Libre.ENABLED) {
      if (interactive && updateStatusLabel != null) {
        updateStatusLabel.setText(I18n.t("CosmiStream Libre is updated by your distribution (e.g. guix pull && guix upgrade)"));
      }
      return;
    }
    if (interactive && updateStatusLabel != null) {
      updateStatusLabel.setText("Checking CodeFloe releases...");
    }
    Thread worker = new Thread(() -> {
      AutoUpdateClient.UpdateInfo info = AutoUpdateClient.checkLatest();
      SwingUtilities.invokeLater(() -> {
        latestUpdate = info;
        refreshUpdateBanner();
        if (updateStatusLabel != null) {
          if (info.errorMessage() != null) {
            updateStatusLabel.setText("Update check error: " + info.errorMessage());
          } else if (info.updateAvailable()) {
            updateStatusLabel.setText("Update available: v" + info.latestVersion());
          } else {
            updateStatusLabel.setText("Up to date (v" + AutoUpdateClient.CURRENT_VERSION + ")");
          }
        }
        if (interactive) {
          if (info.errorMessage() != null) {
            showError("Could not check for updates:\n" + info.errorMessage());
          } else if (info.updateAvailable()) {
            promptInstallUpdate(info);
          } else {
            showUpToDateDialog();
          }
        }
      });
    }, "cosmistream-update-check");
    worker.setDaemon(true);
    worker.start();
  }

  private void refreshUpdateBanner() {
    if (updateBannerSlot == null) return;
    updateBannerSlot.removeAll();
    if (latestUpdate != null && latestUpdate.updateAvailable()) {
      Theme.RoundedPanel banner = new Theme.RoundedPanel(18, Theme.SURFACE, Theme.blend(Theme.SURFACE, Theme.SURFACE_ALT, 0.35f),
          Theme.alpha(Theme.GOLD, Theme.isLight() ? 100 : 88));
      banner.setLayout(new BorderLayout(Theme.s(14), 0));
      banner.setBorder(Theme.pad(11, 16, 11, 14));

      banner.add(updateIcon(40), BorderLayout.WEST);
      JPanel text = new JPanel();
      text.setOpaque(false);
      text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
      JLabel msg = new JLabel("CosmiStream v" + latestUpdate.latestVersion() + " is available");
      msg.setFont(Theme.font(Font.BOLD, 14f));
      msg.setForeground(Theme.TEXT);
      JLabel sub = new JLabel("You are on v" + AutoUpdateClient.CURRENT_VERSION);
      sub.setFont(Theme.font(Font.PLAIN, 12f));
      sub.setForeground(Theme.TEXT_MUTED);
      text.add(msg);
      text.add(Box.createVerticalStrut(Theme.s(2)));
      text.add(sub);
      banner.add(text, BorderLayout.CENTER);

      Theme.PillButton installBtn = new Theme.PillButton("Install Update", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.DOWNLOAD);
      installBtn.addActionListener(e -> promptInstallUpdate(latestUpdate));
      JPanel actions = new JPanel(new GridBagLayout());
      actions.setOpaque(false);
      actions.add(installBtn);
      banner.add(actions, BorderLayout.EAST);

      JPanel pad = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
      pad.setOpaque(false);
      pad.setBorder(Theme.pad(0, SIDE_PAD, 8, 24));
      pad.add(banner);
      updateBannerSlot.add(pad, BorderLayout.CENTER);
    }
    updateBannerSlot.revalidate();
    updateBannerSlot.repaint();
  }

  private void showUpToDateDialog() {
    Dialogs.message(frame, Dialogs.Kind.SUCCESS, "You're up to date", "CosmiStream v" + AutoUpdateClient.CURRENT_VERSION + " is the latest release.");
  }

  /** The CosmiStream logo as a one-colour silhouette on a tinted tile with a crisp ring, for the update banner and dialog. */
  static JComponent updateIcon(int size0) {
    int size = Theme.s(size0);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g2.translate((getWidth() - size) / 2.0, (getHeight() - size) / 2.0);
        int arc = size * 3 / 5;
        g2.setColor(Theme.alpha(Theme.GOLD, Theme.isLight() ? 34 : 44));
        g2.fillRoundRect(0, 0, size, size, arc, arc);
        g2.setColor(Theme.alpha(Theme.GOLD, Theme.isLight() ? 86 : 104));
        g2.setStroke(new BasicStroke(1.25f));
        g2.draw(new RoundRectangle2D.Float(0.6f, 0.6f, size - 1.2f, size - 1.2f, arc, arc));
        double mark = size * 0.62;
        g2.translate((size - mark) / 2, (size - mark) / 2);
        g2.scale(mark / 24, mark / 24);
        g2.setColor(Theme.GOLD);
        paintLogoSilhouette(g2);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    c.setMinimumSize(new Dimension(size, size));
    c.setMaximumSize(new Dimension(size, size));
    return c;
  }

  /** Play triangle, orbit and sparkle in a 24 x 24 box, in the current colour (Android: ic_stat_cosmistream.xml). */
  private static void paintLogoSilhouette(Graphics2D g2) {
    java.awt.geom.Path2D play = new java.awt.geom.Path2D.Double();
    play.moveTo(8.1, 5.1);
    play.lineTo(17.9, 10.9);
    play.quadTo(19.6, 12, 17.9, 13.1);
    play.lineTo(8.1, 18.9);
    play.quadTo(6.6, 19.8, 6.6, 18.1);
    play.lineTo(6.6, 5.9);
    play.quadTo(6.6, 4.2, 8.1, 5.1);
    play.closePath();
    g2.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
    g2.draw(play);
    g2.setStroke(new BasicStroke(1.3f));
    g2.draw(java.awt.geom.AffineTransform.getRotateInstance(Math.toRadians(-22), 12, 12.6)
        .createTransformedShape(new java.awt.geom.Ellipse2D.Double(1.4, 8.7, 21.2, 7.8)));
    java.awt.geom.Path2D sparkle = new java.awt.geom.Path2D.Double();
    sparkle.moveTo(15.9, 5.2);
    sparkle.quadTo(16.5, 8, 19.3, 8.6);
    sparkle.quadTo(16.5, 9.2, 15.9, 12);
    sparkle.quadTo(15.3, 9.2, 12.5, 8.6);
    sparkle.quadTo(15.3, 8, 15.9, 5.2);
    sparkle.closePath();
    g2.fill(sparkle);
  }

  private void promptInstallUpdate(AutoUpdateClient.UpdateInfo info) {
    AutoUpdateClient.PackageMode mode = AutoUpdateClient.detectMode();
    if (info.assetDownloadUrl() == null) {
      AutoUpdateClient.openUrl(info.releaseUrl());
      return;
    }

    JDialog dlg = new JDialog(frame, "CosmiStream Update", false);
    dlg.setResizable(false);
    dlg.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

    JPanel root = new JPanel(new BorderLayout());
    root.setBackground(Theme.SURFACE);

    // Everything sizes from the zoomed content (dlg.pack), so nothing is cut off at large interface zooms.
    final int contentW = Theme.s(540);
    final Color[] headerGlow = {Theme.GOLD};

    // Hero header with subtle ambient radial glow, icon tile, title, mode chip, and unified version pill
    JPanel head = new JPanel(new BorderLayout(Theme.s(16), 0)) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth(), h = getHeight();
        g2.setColor(Theme.SURFACE);
        g2.fillRect(0, 0, w, h);
        if (w > 0 && h > 0) {
          Color glow = headerGlow[0];
          int peak = Theme.isLight() ? 26 : 42;
          g2.setPaint(new RadialGradientPaint(Theme.s(54), Theme.s(36), Math.max(Theme.s(210), w * 0.65f),
              new float[]{0f, 0.52f, 1f},
              new Color[]{Theme.alpha(glow, peak), Theme.alpha(glow, peak / 3), Theme.alpha(glow, 0)}));
          g2.fillRect(0, 0, w, h);
        }
        g2.dispose();
      }
    };
    head.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
        Theme.pad(22, 26, 20, 26)));

    JPanel iconSlot = new JPanel(new BorderLayout());
    iconSlot.setOpaque(false);
    iconSlot.add(updateIcon(56), BorderLayout.CENTER);
    JPanel iconWrap = new JPanel(new BorderLayout());
    iconWrap.setOpaque(false);
    iconWrap.add(iconSlot, BorderLayout.NORTH);
    head.add(iconWrap, BorderLayout.WEST);

    JPanel headText = new JPanel();
    headText.setOpaque(false);
    headText.setLayout(new BoxLayout(headText, BoxLayout.Y_AXIS));

    JLabel heading = new JLabel(I18n.t("Update Available"));
    heading.setFont(Theme.font(Font.BOLD, 21f));
    heading.setForeground(Theme.TEXT);
    heading.setAlignmentX(Component.LEFT_ALIGNMENT);

    String modeName = mode == AutoUpdateClient.PackageMode.FLATPAK ? "Flatpak"
        : mode == AutoUpdateClient.PackageMode.APPIMAGE ? "AppImage" : Platform.displayName();
    JLabel sub = new JLabel("CosmiStream " + info.latestVersion() + "  \u00B7  " + modeName);
    sub.setFont(Theme.font(Font.PLAIN, 13f));
    sub.setForeground(Theme.TEXT_MUTED);
    sub.setAlignmentX(Component.LEFT_ALIGNMENT);

    // Sleek unified version transition capsule: [ v0.7.3  →  v0.7.4 ]
    Theme.RoundedPanel verCapsule = new Theme.RoundedPanel(999,
        Theme.alpha(Theme.TEXT, Theme.isLight() ? 14 : 16),
        Theme.alpha(Theme.TEXT, Theme.isLight() ? 14 : 16),
        Theme.alpha(Theme.GOLD, Theme.isLight() ? 70 : 76));
    verCapsule.setLayout(new FlowLayout(FlowLayout.LEFT, Theme.s(7), 0));
    verCapsule.setBorder(Theme.pad(4, 10, 4, 6));
    JLabel curVer = new JLabel("v" + AutoUpdateClient.CURRENT_VERSION);
    curVer.setFont(Theme.font(Font.BOLD, 12f));
    curVer.setForeground(Theme.TEXT_MUTED);
    JComponent arrow = new JComponent() {
      { setPreferredSize(Theme.dim(18, 12)); }
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(Theme.GOLD);
        g2.setStroke(new BasicStroke(Math.max(1.5f, Theme.s(1.7f)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int w = getWidth(), cy = getHeight() / 2;
        g2.drawLine(Theme.s(1), cy, w - Theme.s(2), cy);
        g2.drawLine(w - Theme.s(6), cy - Theme.s(4), w - Theme.s(2), cy);
        g2.drawLine(w - Theme.s(6), cy + Theme.s(4), w - Theme.s(2), cy);
        g2.dispose();
      }
    };
    JComponent newVerBadge = Theme.badge("v" + info.latestVersion(), Theme.alpha(Theme.GOLD, Theme.isLight() ? 40 : 52),
        Theme.isLight() ? Theme.GOLD : Theme.GOLD_BRIGHT);
    verCapsule.add(curVer);
    verCapsule.add(arrow);
    verCapsule.add(newVerBadge);

    JPanel verRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    verRow.setOpaque(false);
    verRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    verRow.add(verCapsule);

    headText.add(heading);
    headText.add(Box.createVerticalStrut(Theme.s(3)));
    headText.add(sub);
    headText.add(Box.createVerticalStrut(Theme.s(10)));
    headText.add(verRow);
    head.add(headText, BorderLayout.CENTER);
    root.add(head, BorderLayout.NORTH);

    // Body: What's new card + elevated status/progress card + optional fallback command card
    JPanel body = new JPanel();
    body.setOpaque(false);
    body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
    body.setBorder(Theme.pad(18, 26, 20, 26));

    // What's new: structured card with sparkle header bar and scrollable release notes; stays visible during download.
    String notesText = cleanReleaseNotes(info.notes());
    JComponent notesList = releaseNotesView(notesText, contentW - Theme.s(44));
    JScrollPane notesScroll = Theme.modernScroll(notesList, false);
    notesScroll.setBorder(BorderFactory.createEmptyBorder());
    notesScroll.setFocusable(true); // arrow keys scroll it
    int notesH = Math.min(notesList.getPreferredSize().height,
        Math.min(Theme.s(320), Math.max(Theme.s(140), frame.getHeight() - Theme.s(430))));
    notesScroll.setPreferredSize(new Dimension(contentW, notesH));
    // The dialog can end up wider than contentW: lay the lines out for the width they really get.
    notesScroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
      int laidOut = contentW;
      @Override public void componentResized(java.awt.event.ComponentEvent e) {
        int w = notesScroll.getViewport().getWidth();
        if (w <= 0 || Math.abs(w - laidOut) < Theme.s(4)) return;
        laidOut = w;
        notesScroll.setViewportView(releaseNotesView(notesText, w - Theme.s(44)));
      }
    });

    JPanel notesHeader = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.s(8), 0));
    notesHeader.setOpaque(false);
    notesHeader.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
        Theme.pad(10, 14, 10, 14)));
    notesHeader.add(Theme.iconLabel(Theme.Icon.SPARKLE, 14, Theme.GOLD));
    JLabel notesTitle = new JLabel(I18n.t("What's new"));
    notesTitle.setFont(Theme.font(Font.BOLD, 13f));
    notesTitle.setForeground(Theme.TEXT);
    notesHeader.add(notesTitle);

    Theme.RoundedPanel notesBox = new Theme.RoundedPanel(16, Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.BORDER);
    notesBox.setLayout(new BorderLayout());
    notesBox.add(notesHeader, BorderLayout.NORTH);
    notesBox.add(notesScroll, BorderLayout.CENTER);
    notesBox.setAlignmentX(Component.LEFT_ALIGNMENT);
    notesBox.setVisible(!notesText.isBlank());

    // Elevated status & progress card
    final int statusTextW = contentW - Theme.s(92);
    JLabel statusLbl = new JLabel() {
      @Override public void setText(String t) { super.setText(wrapHtml(t, statusTextW)); }
    };
    statusLbl.setText("Ready to download and automatically install " + info.assetName() + ".");
    statusLbl.setFont(Theme.font(Font.BOLD, 13.5f));
    statusLbl.setForeground(Theme.TEXT);

    JLabel pctBadge = new JLabel("") {
      @Override protected void paintComponent(Graphics g) {
        if (getText() == null || getText().isEmpty()) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(Theme.alpha(Theme.GOLD, Theme.isLight() ? 36 : 48));
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
        g2.dispose();
        super.paintComponent(g);
      }
    };
    pctBadge.setOpaque(false);
    pctBadge.setFont(Theme.font(Font.BOLD, 11.5f));
    pctBadge.setForeground(Theme.isLight() ? Theme.GOLD : Theme.GOLD_BRIGHT);
    pctBadge.setBorder(Theme.pad(3, 9, 3, 9));
    pctBadge.setVisible(false);

    JPanel statusTop = new JPanel(new BorderLayout(Theme.s(10), 0));
    statusTop.setOpaque(false);
    statusTop.setAlignmentX(Component.LEFT_ALIGNMENT);
    statusTop.add(statusLbl, BorderLayout.CENTER);
    JPanel pctWrap = new JPanel(new BorderLayout());
    pctWrap.setOpaque(false);
    pctWrap.add(pctBadge, BorderLayout.NORTH);
    statusTop.add(pctWrap, BorderLayout.EAST);

    JLabel detailLbl = new JLabel() {
      @Override public void setText(String t) { super.setText(wrapHtml(t, contentW - Theme.s(32))); }
    };
    detailLbl.setText("The signed download is verified, then CosmiStream updates in place and offers a relaunch.");
    detailLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    detailLbl.setForeground(Theme.TEXT_MUTED);
    detailLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

    final double[] progressFrac = {-1.0}; // <0 = indeterminate
    final int[] pulseTick = {0};
    JComponent progressBar = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth(), h = getHeight(), r = h;
        g2.setColor(Theme.alpha(Theme.TEXT, Theme.isLight() ? 24 : 26));
        g2.fill(new RoundRectangle2D.Float(0, 0, w, h, r, r));
        if (progressFrac[0] >= 0.0) {
          int fw = (int) Math.round(w * Math.max(0.0, Math.min(1.0, progressFrac[0])));
          if (fw > 0) {
            Color c1 = progressFrac[0] >= 1.0 ? Theme.EMERALD : Theme.GOLD;
            Color c2 = progressFrac[0] >= 1.0 ? Theme.blend(Theme.EMERALD, Color.WHITE, 0.25f) : Theme.GOLD_BRIGHT;
            g2.setPaint(new GradientPaint(0, 0, c1, Math.max(1, fw), 0, c2));
            g2.fill(new RoundRectangle2D.Float(0, 0, fw, h, r, r));
          }
        } else {
          int seg = Math.max(Theme.s(72), w / 3);
          int pos = ((pulseTick[0] * 10) % (w + seg)) - seg;
          g2.setClip(new RoundRectangle2D.Float(0, 0, w, h, r, r));
          g2.setPaint(new GradientPaint(pos, 0, Theme.alpha(Theme.GOLD, 40), pos + seg / 2f, 0, Theme.GOLD_BRIGHT, true));
          g2.fill(new RoundRectangle2D.Float(pos, 0, seg, h, r, r));
        }
        g2.dispose();
      }
    };
    progressBar.setPreferredSize(new Dimension(contentW - Theme.s(32), Theme.s(8)));
    progressBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(8)));
    progressBar.setAlignmentX(Component.LEFT_ALIGNMENT);
    progressBar.setVisible(false);

    Theme.RoundedPanel statusCard = new Theme.RoundedPanel(14, Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.BORDER);
    statusCard.setLayout(new BoxLayout(statusCard, BoxLayout.Y_AXIS));
    statusCard.setBorder(Theme.pad(14, 16, 14, 16));
    statusCard.setAlignmentX(Component.LEFT_ALIGNMENT);
    statusCard.add(statusTop);
    statusCard.add(Box.createVerticalStrut(Theme.s(4)));
    statusCard.add(detailLbl);
    statusCard.add(Box.createVerticalStrut(Theme.s(10)));
    statusCard.add(progressBar);

    Timer pulseTimer = new Timer(28, e -> {
      pulseTick[0]++;
      progressBar.repaint();
    });

    JTextArea cmdArea = new JTextArea();
    cmdArea.setEditable(false);
    cmdArea.setLineWrap(true);
    cmdArea.setWrapStyleWord(false);
    cmdArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, Theme.s(12)));
    cmdArea.setBackground(Theme.BG);
    cmdArea.setForeground(Theme.TEXT);
    cmdArea.setBorder(Theme.pad(12, 14, 12, 14));
    Theme.RoundedPanel cmdWrap = new Theme.RoundedPanel(12, Theme.BG, Theme.BG, Theme.BORDER_STRONG);
    cmdWrap.setLayout(new BorderLayout());
    cmdWrap.add(cmdArea, BorderLayout.CENTER);
    cmdWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    cmdWrap.setVisible(false);

    if (!notesText.isBlank()) {
      body.add(notesBox);
      body.add(Box.createVerticalStrut(Theme.s(14)));
    }
    body.add(statusCard);
    body.add(Box.createVerticalStrut(Theme.s(10)));
    body.add(cmdWrap);
    root.add(body, BorderLayout.CENTER);

    // Recessed hairline-separated footer: trust badge on the left, actions on the right
    JPanel trust = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.s(6), 0));
    trust.setOpaque(false);
    trust.setBorder(BorderFactory.createEmptyBorder(0, -Theme.s(6), 0, 0));
    trust.add(Theme.iconLabel(Theme.Icon.CHECK, 14, Theme.EMERALD));
    JLabel trustLbl = new JLabel(I18n.t("Signed and verified before installing"));
    trustLbl.setFont(Theme.font(Font.PLAIN, 12f));
    trustLbl.setForeground(Theme.TEXT_MUTED);
    trust.add(trustLbl);
    JPanel trustMiddle = new JPanel(new GridBagLayout());
    trustMiddle.setOpaque(false);
    trustMiddle.add(trust);

    JPanel foot = Dialogs.footer();
    root.add(Dialogs.footerBar(trustMiddle, foot), BorderLayout.SOUTH);
    dlg.setContentPane(root);
    Runnable relayout = () -> {
      Theme.fitDialog(dlg, 560, 0);
      dlg.setLocationRelativeTo(frame);
    };

    java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean(false);
    java.util.concurrent.atomic.AtomicBoolean busy = new java.util.concurrent.atomic.AtomicBoolean(false);

    Runnable closeDlg = () -> {
      pulseTimer.stop();
      dlg.dispose();
    };
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosing(java.awt.event.WindowEvent e) {
        if (!busy.get()) closeDlg.run();
      }
    });

    Runnable startInstall = () -> {
      busy.set(true);
      cancelled.set(false);
      headerGlow[0] = Theme.GOLD;
      head.repaint();
      heading.setText(I18n.t("Updating CosmiStream"));
      statusLbl.setText("Downloading " + info.assetName() + "\u2026");
      detailLbl.setText("Connecting to CodeFloe Releases\u2026");
      pctBadge.setText("");
      pctBadge.setVisible(false);
      progressFrac[0] = -1.0;
      progressBar.setVisible(true);
      cmdWrap.setVisible(false);
      pulseTimer.start();

      foot.removeAll();
      Theme.PillButton cancelBtn = new Theme.PillButton("Cancel", Theme.PillButton.Style.GLASS).compact();
      cancelBtn.addActionListener(ev -> {
        cancelled.set(true);
        cancelBtn.setEnabled(false);
        detailLbl.setText("Cancelling\u2026");
      });
      foot.add(cancelBtn);
      foot.revalidate();
      foot.repaint();
      relayout.run();

      Thread dl = new Thread(() -> {
        Path dest = null;
        try {
          if (mode == AutoUpdateClient.PackageMode.APPIMAGE) {
            dest = Paths.get(System.getenv("APPIMAGE"));
          } else {
            dest = CONFIG_DIR.resolve("updates").resolve(info.assetName());
          }
          final Path target = dest;
          SwingUtilities.invokeLater(() -> detailLbl.setText("Verifying release signature (SHA256SUMS.sig)\u2026"));
          AutoUpdateClient.downloadVerifiedUpdate(info, target, (done, total) ->
              SwingUtilities.invokeLater(() -> {
                if (total > 0) {
                  progressFrac[0] = (double) done / (double) total;
                  int pct = (int) Math.min(100, (done * 100L) / total);
                  pctBadge.setText(pct + "%");
                  pctBadge.setVisible(true);
                  detailLbl.setText(I18n.num(done / (1024.0 * 1024.0), 1) + " / " + I18n.num(total / (1024.0 * 1024.0), 1) + " MB");
                } else {
                  progressFrac[0] = -1.0;
                  pctBadge.setVisible(false);
                  detailLbl.setText(I18n.num(done / (1024.0 * 1024.0), 1) + " MB downloaded");
                }
                progressBar.repaint();
              }), cancelled::get);

          if (mode != AutoUpdateClient.PackageMode.APPIMAGE && target.getFileName().toString().endsWith(".flatpak")) {
            SwingUtilities.invokeLater(() -> {
              cancelBtn.setEnabled(false);
              pctBadge.setVisible(false);
              statusLbl.setText("Installing Flatpak package\u2026");
              detailLbl.setText("Signature verified \u00B7 applying update automatically (this may take a few seconds)");
              progressFrac[0] = -1.0;
              progressBar.repaint();
            });
            try {
              // Only reached after downloadVerifiedUpdate checked SHA256SUMS.sig and the bundle's SHA-256.
              AutoUpdateClient.installFlatpak(target);
              // Clean up the temporary bundle once installed.
              try { Files.deleteIfExists(target); } catch (IOException ignored) {}
            } catch (IOException installEx) {
              // Older Flatpak sandboxes without --talk-name=org.freedesktop.Flatpak fall back cleanly.
              String escapedTarget = target.toAbsolutePath().toString().replace("'", "'\"'\"'");
              String cmd = "flatpak install --user --or-update -y '" + escapedTarget + "'";
              SwingUtilities.invokeLater(() -> {
                busy.set(false);
                pulseTimer.stop();
                progressBar.setVisible(false);
                pctBadge.setVisible(false);
                heading.setText(I18n.t("Finish Installation"));
                statusLbl.setText("Update downloaded and verified. One quick step to install:");
                detailLbl.setText("Sandbox blocked automatic install on this older build; future updates will install automatically.");
                cmdArea.setText(cmd);
                cmdWrap.setVisible(true);
                foot.removeAll();
                Theme.PillButton openSoftware = new Theme.PillButton("Open Installer", Theme.PillButton.Style.GLASS).compact();
                openSoftware.addActionListener(ev -> AutoUpdateClient.openFile(target));
                Theme.PillButton copyBtn = new Theme.PillButton("Copy Command", Theme.PillButton.Style.PRIMARY_GOLD).compact();
                copyBtn.addActionListener(ev -> {
                  Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                      new java.awt.datatransfer.StringSelection(cmd), null);
                  copyBtn.setText("Copied!");
                });
                Theme.PillButton closeBtn = new Theme.PillButton("Close", Theme.PillButton.Style.GLASS).compact();
                closeBtn.addActionListener(ev -> closeDlg.run());
                foot.add(openSoftware);
                foot.add(copyBtn);
                foot.add(closeBtn);
                foot.revalidate();
                foot.repaint();
                relayout.run();
              });
              return;
            }
          }

          // Success (verified AppImage replaced atomically or verified Flatpak installed automatically)
          SwingUtilities.invokeLater(() -> {
            busy.set(false);
            pulseTimer.stop();
            progressFrac[0] = 1.0;
            pctBadge.setText("100%");
            pctBadge.setForeground(Theme.EMERALD);
            pctBadge.setVisible(true);
            progressBar.repaint();
            headerGlow[0] = Theme.EMERALD;
            head.repaint();
            iconSlot.removeAll();
            iconSlot.add(Dialogs.iconBadge(Theme.Icon.CHECK, 56, Theme.EMERALD), BorderLayout.CENTER);
            iconSlot.revalidate();
            // Windows / macOS / portable tarball: the install happens after CosmiStream closes (its files are in use).
            boolean windowsInstall = AutoUpdateClient.installsAfterExit(mode); // Windows, macOS app, portable tarball
            heading.setText(I18n.t(windowsInstall ? "Ready to Install" : "Update Installed"));
            statusLbl.setText(windowsInstall
                ? "CosmiStream v" + info.latestVersion() + " is downloaded and verified."
                : "CosmiStream v" + info.latestVersion() + " is ready.");
            detailLbl.setText(windowsInstall
                ? "CosmiStream closes, installs the update and starts again by itself."
                : "Relaunch now to start using the new version.");
            foot.removeAll();
            Theme.PillButton laterBtn = new Theme.PillButton("Later", Theme.PillButton.Style.GLASS).compact();
            laterBtn.addActionListener(ev -> closeDlg.run());
            Theme.PillButton relaunchBtn = new Theme.PillButton(windowsInstall ? "Install & Restart" : "Relaunch Now",
                Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLAY);
            relaunchBtn.addActionListener(ev -> {
              try {
                releaseInstance();
                AutoUpdateClient.relaunch(mode, target);
                System.exit(0);
              } catch (IOException ex) {
                claimInstance();
                startIpcServer();
                detailLbl.setText("Please restart CosmiStream manually (" + ex.getMessage() + ").");
              }
            });
            foot.add(laterBtn);
            foot.add(relaunchBtn);
            dlg.getRootPane().setDefaultButton(relaunchBtn);
            foot.revalidate();
            foot.repaint();
            relayout.run();
          });
        } catch (InterruptedException ex) {
          SwingUtilities.invokeLater(() -> {
            busy.set(false);
            closeDlg.run();
          });
        } catch (Exception ex) {
          String err = ex.getMessage() != null ? ex.getMessage() : ex.toString();
          SwingUtilities.invokeLater(() -> {
            busy.set(false);
            pulseTimer.stop();
            progressBar.setVisible(false);
            pctBadge.setVisible(false);
            headerGlow[0] = Theme.DANGER;
            head.repaint();
            iconSlot.removeAll();
            iconSlot.add(Dialogs.iconBadge(Theme.Icon.ALERT, 56, Theme.DANGER), BorderLayout.CENTER);
            iconSlot.revalidate();
            heading.setText(I18n.t("Update Failed"));
            statusLbl.setText("Could not complete the update.");
            detailLbl.setText(err);
            foot.removeAll();
            Theme.PillButton openRel = new Theme.PillButton("Open Releases", Theme.PillButton.Style.GLASS).compact();
            openRel.addActionListener(ev -> AutoUpdateClient.openUrl(info.releaseUrl()));
            Theme.PillButton closeBtn = new Theme.PillButton("Close", Theme.PillButton.Style.PRIMARY_GOLD).compact();
            closeBtn.addActionListener(ev -> closeDlg.run());
            foot.add(openRel);
            foot.add(closeBtn);
            dlg.getRootPane().setDefaultButton(closeBtn);
            foot.revalidate();
            foot.repaint();
            relayout.run();
          });
        }
      }, "cosmistream-update-download");
      dl.setDaemon(true);
      dl.start();
    };

    Theme.PillButton laterBtn = new Theme.PillButton("Later", Theme.PillButton.Style.GLASS).compact();
    laterBtn.addActionListener(e -> closeDlg.run());
    Theme.PillButton updateBtn = new Theme.PillButton("Update & Restart", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.DOWNLOAD);
    updateBtn.addActionListener(e -> startInstall.run());
    foot.add(laterBtn);
    foot.add(updateBtn);
    dlg.getRootPane().setDefaultButton(updateBtn);
    dlg.getRootPane().registerKeyboardAction(e -> { if (!busy.get()) closeDlg.run(); },
        KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    relayout.run();
    dlg.setVisible(true);
  }

  /** {@code text} as HTML wrapped at {@code widthPx} (escaped), so long status lines wrap instead of being cut off. */
  static String wrapHtml(String text, int widthPx) {
    if (text == null || text.isEmpty()) return "";
    // Already wrapped (the interface translation reads a label's text back and sets it again): keep it as is,
    // instead of escaping the markup and showing "<html><div ...>" on screen.
    if (text.startsWith("<html><div style='width:" + widthPx + "px'>")) return text;
    String esc = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    return "<html><div style='width:" + widthPx + "px'>" + esc + "</div></html>";
  }

  enum NoteKind { VERSION, SUMMARY, SECTION, BULLET, TEXT }

  record NoteLine(NoteKind kind, String text) {}

  private static final java.util.regex.Pattern NOTE_VERSION = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)+)(?::\\s*(.*))?");

  /** {@link #cleanReleaseNotes}'s text by what each line is. (Android: ReleaseNotes.lines.) */
  static List<NoteLine> noteLines(String notes) {
    List<NoteLine> out = new ArrayList<>();
    String[] lines = notes.split("\n");
    for (int i = 0; i < lines.length; i++) {
      String l = lines[i].strip();
      if (l.isEmpty()) continue;
      java.util.regex.Matcher version = NOTE_VERSION.matcher(l);
      if (version.matches()) {
        out.add(new NoteLine(NoteKind.VERSION, version.group(1)));
        if (version.group(2) != null && !version.group(2).isBlank()) out.add(new NoteLine(NoteKind.SUMMARY, version.group(2)));
      } else if (l.startsWith("\u2022")) {
        out.add(new NoteLine(NoteKind.BULLET, l.substring(1).strip()));
      } else {
        boolean section = l.length() <= 40 && i + 1 < lines.length && lines[i + 1].strip().startsWith("\u2022");
        out.add(new NoteLine(section ? NoteKind.SECTION : NoteKind.TEXT, l));
      }
    }
    return out;
  }

  /** The release notes laid out: a styled version pill per release with dividers, summary, section headings and crisp bullets. */
  static JComponent releaseNotesView(String notes, int width) {
    // Cosmic latte on dark themes; a light theme keeps its own dark text.
    Color ink = Theme.SURFACE_ALT.getRed() + Theme.SURFACE_ALT.getGreen() + Theme.SURFACE_ALT.getBlue() < 384
        ? new Color(0xFF, 0xF8, 0xE7) : Theme.TEXT;
    JPanel col = new JPanel();
    col.setOpaque(false);
    col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
    col.setBorder(Theme.pad(14, 16, 16, 16));
    boolean first = true;
    for (NoteLine line : noteLines(notes)) {
      JComponent item;
      int gap;
      switch (line.kind()) {
        case VERSION -> {
          JPanel row = new JPanel(new BorderLayout(Theme.s(10), 0));
          row.setOpaque(false);
          if (!first) {
            row.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
                Theme.pad(14, 0, 0, 0)));
          }
          String verText = line.text().startsWith("v") ? line.text() : "v" + line.text();
          JComponent badge = Theme.badge(verText, Theme.alpha(Theme.GOLD, Theme.isLight() ? 36 : 46),
              Theme.isLight() ? Theme.GOLD : Theme.GOLD_BRIGHT);
          badge.putClientProperty(UiTranslator.SKIP, true);
          JPanel badgeWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
          badgeWrap.setOpaque(false);
          badgeWrap.add(badge);
          row.add(badgeWrap, BorderLayout.WEST);
          item = row;
          gap = 18;
        }
        case SUMMARY -> {
          item = noteText(line.text(), Theme.font(Font.BOLD, 13.5f), ink, width);
          gap = 6;
        }
        case SECTION -> {
          JPanel secRow = new JPanel(new BorderLayout());
          secRow.setOpaque(false);
          secRow.add(noteText(line.text(), Theme.font(Font.BOLD, 13f), Theme.isLight() ? Theme.GOLD : Theme.GOLD_BRIGHT, width), BorderLayout.CENTER);
          item = secRow;
          gap = 14;
        }
        case BULLET -> {
          int indent = Theme.s(18);
          JPanel row = new JPanel(new BorderLayout()) {
            @Override protected void paintComponent(Graphics g) {
              Graphics2D g2 = (Graphics2D) g.create();
              Theme.enableAA(g2);
              int lineH = g2.getFontMetrics(Theme.font(Font.PLAIN, 13f)).getHeight();
              int d = Theme.s(5);
              int cy = (lineH - d) / 2 + 1;
              g2.setColor(Theme.alpha(Theme.GOLD, 56));
              g2.fillOval(Theme.s(1), cy - Theme.s(2), d + Theme.s(4), d + Theme.s(4));
              g2.setColor(Theme.GOLD);
              g2.fillOval(Theme.s(3), cy, d, d);
              g2.dispose();
            }
          };
          row.setOpaque(false);
          row.setBorder(BorderFactory.createEmptyBorder(0, indent, 0, 0));
          row.add(noteText(line.text(), Theme.font(Font.PLAIN, 13f), ink, width - indent), BorderLayout.CENTER);
          item = row;
          gap = 7;
        }
        default -> {
          item = noteText(line.text(), Theme.font(Font.PLAIN, 13f), Theme.TEXT_MUTED, width);
          gap = 8;
        }
      }
      item.setAlignmentX(Component.LEFT_ALIGNMENT);
      item.setMaximumSize(new Dimension(Integer.MAX_VALUE, item.getPreferredSize().height));
      if (!first) col.add(Box.createVerticalStrut(Theme.s(gap)));
      first = false;
      col.add(item);
    }
    return col;
  }

  private static JTextArea noteText(String text, Font font, Color color, int width) {
    JTextArea t = new JTextArea(text);
    t.putClientProperty(UiTranslator.SKIP, true);
    t.setEditable(false);
    t.setFocusable(false);
    t.setOpaque(false);
    t.setBorder(null);
    t.setCaret(new javax.swing.text.DefaultCaret() {
      @Override protected void adjustVisibility(Rectangle r) {} // else every line scrolls the notes to itself
    });
    t.setLineWrap(true);
    t.setWrapStyleWord(true);
    t.setFont(font);
    t.setForeground(color);
    t.setSize(width, Short.MAX_VALUE); // wraps now, so the preferred height is the real one
    t.setPreferredSize(new Dimension(width, t.getPreferredSize().height));
    return t;
  }

  /**
   * Release notes (Markdown from the release page) as readable plain text: headings and emphasis markers dropped,
   * "- " / "* " bullets as "•", the commit trailer (Co-Authored-By) removed, lines wrapped by
   * hand joined again (the dialog wraps them itself), at most 200 lines.
   */
  static String cleanReleaseNotes(String md) {
    if (md == null) return "";
    StringBuilder out = new StringBuilder();
    int lines = 0;
    for (String raw : md.replace("\r", "").split("\n")) {
      String l = raw.stripTrailing();
      if (l.startsWith("Co-Authored-By:") || l.startsWith("Signed-off-by:")
          || l.matches("\\[skip [a-z ]+]")) continue; // CI switches in a release commit
      l = l.replaceFirst("^#{1,6}\\s*", "");
      l = l.replaceFirst("^(\\s*)[-*+]\\s+", "$1\u2022 ");
      l = l.replace("**", "").replace("__", "").replace("`", "");
      l = l.replaceAll("\\[([^\\]]+)]\\([^)]+\\)", "$1"); // [text](link) -> text
      if (l.matches("\\s+\\S.*") && !l.stripLeading().startsWith("\u2022") && out.length() > 1
          && out.charAt(out.length() - 1) == '\n' && out.charAt(out.length() - 2) != '\n') {
        out.setCharAt(out.length() - 1, ' '); // the rest of the bullet above
        out.append(l.strip()).append('\n');
        continue;
      }
      if (l.isBlank() && (out.length() == 0 || out.toString().endsWith("\n\n"))) continue;
      out.append(l).append('\n');
      if (++lines >= 200) { out.append("\u2026"); break; }
    }
    return out.toString().strip();
  }

  // ---- Stremio add-ons & torrent playback ---------------------------------

  private boolean isAddonEnabled(StremioAddons.Addon a) {
    return !List.of(prefs.getProperty("stremio.disabled", "").split(" ")).contains(a.manifestUrl());
  }

  private void setAddonEnabled(StremioAddons.Addon a, boolean enabled) {
    Set<String> off = new LinkedHashSet<>();
    for (String u : prefs.getProperty("stremio.disabled", "").split(" ")) if (!u.isBlank()) off.add(u);
    if (enabled) off.remove(a.manifestUrl()); else off.add(a.manifestUrl());
    prefs.setProperty("stremio.disabled", String.join(" ", off));
  }

  private void saveStremioAddons() {
    savePrefs();
    try {
      StremioAddons.saveInstalled(CONFIG_DIR, stremioAddons);
    } catch (IOException ex) {
      showError("Couldn't save add-ons: " + ex.getMessage());
    }
    loadAddonCatalogs();
  }

  /** Loads browsable catalog rows from all enabled installed Stremio add-ons and shows them on Home. */
  private void loadAddonCatalogs() {
    int gen = ++addonCatalogGen;
    List<StremioAddons.Addon> snapshot = new ArrayList<>();
    for (StremioAddons.Addon a : stremioAddons) {
      if (!isAddonEnabled(a) || !a.providesCatalogs()) continue;
      if ("com.linvo.cinemeta".equalsIgnoreCase(a.id())) continue; // already built into Home
      snapshot.add(a);
    }
    if (snapshot.isEmpty()) {
      addonHomeRows = List.of();
      refreshHomeIfShowing();
      return;
    }
    Thread t = new Thread(() -> {
      List<AddonCatalogRow> rows = new ArrayList<>();
      for (StremioAddons.Addon addon : snapshot) {
        if (gen != addonCatalogGen) return;
        int addedForAddon = 0;
        for (StremioAddons.CatalogDef cat : addon.catalogs()) {
          if (gen != addonCatalogGen || addedForAddon >= 4 || rows.size() >= 18) break;
          try {
            List<MediaCatalog.MediaCard> cards = StremioAddons.fetchCatalog(addon, cat);
            if (!cards.isEmpty()) {
              String label = cat.name();
              if ("top".equalsIgnoreCase(label) || "popular".equalsIgnoreCase(label)) {
                label = ("series".equalsIgnoreCase(cat.type()) ? "Series" : "Movies") + " \u00B7 " + label;
              }
              rows.add(new AddonCatalogRow(label, addon.name(), cat.type(), cards));
              addedForAddon++;
            }
          } catch (IOException | RuntimeException ignored) {
            // Skip failing catalog without breaking other add-ons
          }
        }
      }
      if (gen != addonCatalogGen) return;
      addonHomeRows = List.copyOf(rows);
      SwingUtilities.invokeLater(this::refreshHomeIfShowing);
    }, "cosmistream-addon-catalogs");
    t.setDaemon(true);
    t.start();
  }

  /**
   * Asks every enabled stream add-on for streams of {@code item} (IMDb id; series need an episode) and
   * appends them to {@code out} on the EDT, calling {@code changed} after each add-on answers.
   */
  private void fetchAddonStreams(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode,
                                 List<MediaCatalog.StreamSource> out,
                                 Map<MediaCatalog.StreamSource, StremioAddons.Stream> streamOf,
                                 String[] note, Runnable changed) {
    int gen = ++streamsGen;
    boolean series = "Series".equalsIgnoreCase(item.type());
    String type = series ? "series" : "movie";
    List<StremioAddons.Addon> enabled = new ArrayList<>();
    for (StremioAddons.Addon a : stremioAddons) if (isAddonEnabled(a) && a.providesStreams()) enabled.add(a);
    if (enabled.isEmpty()) return;
    if (item.id() == null || !item.id().startsWith("tt")) {
      note[0] = "Add-on streams need an IMDb id, and this title has none.";
      return;
    }
    if (series && episode == null) {
      note[0] = "Pick an episode to search your add-ons for streams.";
      return;
    }
    String videoId = series ? StremioAddons.videoId(item.id(), episode.season(), episode.episode()) : item.id();
    List<StremioAddons.Addon> asked = new ArrayList<>();
    for (StremioAddons.Addon a : enabled) if (a.supportsStream(type, videoId)) asked.add(a);
    if (asked.isEmpty()) {
      note[0] = "None of your enabled add-ons provide " + type + " streams for this title.";
      return;
    }
    int[] pending = {asked.size()};
    List<String> failed = new ArrayList<>();
    note[0] = "Searching " + asked.size() + " add-on" + (asked.size() == 1 ? "" : "s") + " for streams...";
    for (StremioAddons.Addon a : asked) {
      StremioAddons.fetchStreamsAsync(a, type, videoId).whenComplete((streams, err) -> SwingUtilities.invokeLater(() -> {
        if (gen != streamsGen) return; // the user moved on to another title / episode
        pending[0]--;
        if (err != null) {
          failed.add(a.name());
        } else {
          for (StremioAddons.Stream st : streams) {
            MediaCatalog.StreamSource src = toStreamSource(st);
            out.add(src);
            streamOf.put(src, st);
          }
        }
        if (pending[0] > 0) {
          note[0] = "Searching " + asked.size() + " add-on" + (asked.size() == 1 ? "" : "s") + " for streams... ("
              + (asked.size() - pending[0]) + " done)";
        } else if (!failed.isEmpty()) {
          note[0] = "Couldn't reach: " + String.join(", ", failed);
        } else {
          note[0] = null;
        }
        changed.run();
      }));
    }
  }

  private static final java.util.regex.Pattern SIZE_P = java.util.regex.Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s?(GB|MB|GiB|MiB)", java.util.regex.Pattern.CASE_INSENSITIVE);
  private static final java.util.regex.Pattern SEEDS_P = java.util.regex.Pattern.compile("\uD83D\uDC64\\s*(\\d+)");
  /** Resolution tabs of the source picker, best first ("Other" = no resolution in the name). */
  static final List<String> RESOLUTIONS = List.of("4K", "1440p", "1080p", "720p", "SD", "Other");
  private static final java.util.regex.Pattern RES_4K = java.util.regex.Pattern.compile("(?i)\\b(2160p|4k|uhd)\\b");
  private static final java.util.regex.Pattern RES_1440 = java.util.regex.Pattern.compile("(?i)\\b(1440p|2k)\\b");
  private static final java.util.regex.Pattern RES_1080 = java.util.regex.Pattern.compile("(?i)\\b(1080p|1080i|fhd)\\b");
  private static final java.util.regex.Pattern RES_720 = java.util.regex.Pattern.compile("(?i)\\b720p\\b");
  private static final java.util.regex.Pattern RES_SD = java.util.regex.Pattern.compile("(?i)\\b(576p|540p|480p|360p|240p|sd|dvdrip|dvdscr|dvd)\\b");

  /** Which resolution tab a stream belongs to, from its quality, title and details text (Kodi / CloudStream too). */
  // ---- stream languages ---------------------------------------------------------------------------------------

  /** Flag emoji country → language. */
  private static final Map<String, String> FLAG_LANG = Map.ofEntries(
      Map.entry("TR", "Turkish"), Map.entry("GB", "English"), Map.entry("US", "English"), Map.entry("AU", "English"),
      Map.entry("CA", "English"), Map.entry("IT", "Italian"), Map.entry("ES", "Spanish"), Map.entry("MX", "Spanish"),
      Map.entry("AR", "Spanish"), Map.entry("FR", "French"), Map.entry("DE", "German"), Map.entry("AT", "German"),
      Map.entry("RU", "Russian"), Map.entry("UA", "Ukrainian"), Map.entry("PT", "Portuguese"), Map.entry("BR", "Portuguese"),
      Map.entry("JP", "Japanese"), Map.entry("KR", "Korean"), Map.entry("CN", "Chinese"), Map.entry("TW", "Chinese"),
      Map.entry("HK", "Chinese"), Map.entry("IN", "Hindi"), Map.entry("SA", "Arabic"), Map.entry("AE", "Arabic"),
      Map.entry("EG", "Arabic"), Map.entry("PL", "Polish"), Map.entry("NL", "Dutch"), Map.entry("SE", "Swedish"),
      Map.entry("NO", "Norwegian"), Map.entry("DK", "Danish"), Map.entry("FI", "Finnish"), Map.entry("GR", "Greek"),
      Map.entry("HU", "Hungarian"), Map.entry("CZ", "Czech"), Map.entry("RO", "Romanian"), Map.entry("BG", "Bulgarian"),
      Map.entry("IL", "Hebrew"), Map.entry("IR", "Persian"), Map.entry("TH", "Thai"), Map.entry("VN", "Vietnamese"),
      Map.entry("ID", "Indonesian"), Map.entry("RS", "Serbian"), Map.entry("HR", "Croatian"), Map.entry("SK", "Slovak"),
      Map.entry("LT", "Lithuanian"), Map.entry("LV", "Latvian"), Map.entry("EE", "Estonian"), Map.entry("MY", "Malay"),
      Map.entry("PH", "Filipino"));

  /** Words and release tags → language (whole words; the short tags only in capitals, as release names write them). */
  private static final String[][] LANG_WORDS = {
      {"Turkish", "\\b(?i:(turkish|türkçe|turkce|dublaj|altyaz[ıi]|tr ?dub))\\b|\\b(TR|TUR)\\b"},
      {"English", "\\b(?i:(english))\\b|\\b(ENG|EN)\\b"},
      {"Italian", "\\b(?i:(italian|italiano))\\b|\\b(ITA)\\b"},
      {"Spanish", "\\b(?i:(spanish|español|espanol|latino|castellano))\\b|\\b(SPA|ESP|LAT)\\b"},
      {"French", "\\b(?i:(french|français|truefrench|vostfr|vff|vf2))\\b|\\b(FRE|FRA|VF)\\b"},
      {"German", "\\b(?i:(german|deutsch))\\b|\\b(GER|DEU)\\b"},
      {"Russian", "\\b(?i:(russian))\\b|\\b(RUS)\\b"},
      {"Ukrainian", "\\b(?i:(ukrainian))\\b|\\b(UKR)\\b"},
      {"Portuguese", "\\b(?i:(portuguese|português|dublado|legendado))\\b|\\b(POR|PT-BR)\\b"},
      {"Hindi", "\\b(?i:(hindi))\\b|\\b(HIN)\\b"},
      {"Japanese", "\\b(?i:(japanese))\\b|\\b(JPN|JAP)\\b"},
      {"Korean", "\\b(?i:(korean))\\b|\\b(KOR)\\b"},
      {"Chinese", "\\b(?i:(chinese|mandarin|cantonese))\\b|\\b(CHI|CHS|CHT)\\b"},
      {"Arabic", "\\b(?i:(arabic))\\b|\\b(ARA)\\b"},
      {"Polish", "\\b(?i:(polish|polski|lektor))\\b|\\b(PL|POL)\\b"},
      {"Dutch", "\\b(?i:(dutch|nederlands))\\b|\\b(NLD|DUT)\\b"},
      {"Hungarian", "\\b(?i:(hungarian))\\b|\\b(HUN)\\b"},
      {"Czech", "\\b(?i:(czech))\\b|\\b(CZE|CZ)\\b"},
      {"Greek", "\\b(?i:(greek))\\b|\\b(GRE)\\b"},
      {"Hebrew", "\\b(?i:(hebrew))\\b|\\b(HEB)\\b"},
      {"Persian", "\\b(?i:(persian|farsi))\\b|\\b(PER)\\b"},
      {"Swedish", "\\b(?i:(swedish))\\b|\\b(SWE)\\b"},
      {"Vietnamese", "\\b(?i:(vietnamese))\\b|\\b(VIE)\\b"},
      {"Thai", "\\b(?i:(thai))\\b|\\b(THA)\\b"},
      {"Indonesian", "\\b(?i:(indonesian))\\b|\\b(IND)\\b"},
  };
  private static final java.util.regex.Pattern[] LANG_PATTERNS = new java.util.regex.Pattern[LANG_WORDS.length];
  static {
    for (int i = 0; i < LANG_WORDS.length; i++) {
      LANG_PATTERNS[i] = java.util.regex.Pattern.compile(LANG_WORDS[i][1], java.util.regex.Pattern.UNICODE_CHARACTER_CLASS);
    }
  }
  private static final java.util.regex.Pattern MULTI_AUDIO =
      java.util.regex.Pattern.compile("(?i)\\b(multi|multi-?audio|dual[ .-]?audio|dual)\\b");

  /**
   * Languages a stream row is in, from its name / description: flag emoji (Torrentio writes them), language words
   * and release tags, and the script of the text (Cyrillic → Russian…). "Multi audio" for multi/dual releases.
   * Empty when nothing says.
   */
  /**
   * The language a source's add-on / plugin is in (CloudStream plugins say so; Kodi add-ons in their addon.xml;
   * otherwise its name, "seyirTURK"), for rows whose own text names none. Filled when a Details page asks them.
   */
  static final Map<String, String> PROVIDER_LANGUAGE = new java.util.concurrent.ConcurrentHashMap<>();

  static void rememberProviderLanguage(String provider, String langCodeOrName, String fallbackText) {
    if (provider == null) return;
    String name = CloudStreamStreamer.languageName(langCodeOrName);
    if ((name == null || "English".equals(name)) && fallbackText != null) {
      String t = fallbackText.toLowerCase(Locale.ROOT);
      if (t.contains("turk") || t.contains("türk")) name = "Turkish";
    }
    if (name != null && !"English".equals(name)) PROVIDER_LANGUAGE.put(provider.toLowerCase(Locale.ROOT), name);
  }

  /** {@code <language>tr</language>} of an installed Kodi add-on (its first non-English one), or null. */
  static String kodiAddonLanguage(KodiZipAddons.KodiZipAddon kz) {
    try {
      Path xml = KodiRuntime.addonsDir(CONFIG_DIR).resolve(kz.id()).resolve("addon.xml");
      if (!Files.isRegularFile(xml)) return null;
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("<language>([^<]+)</language>").matcher(Files.readString(xml));
      while (m.find()) {
        for (String code : m.group(1).trim().split("\\s+")) {
          if (!code.isBlank() && !code.toLowerCase(Locale.ROOT).startsWith("en")) return code;
        }
      }
    } catch (IOException | RuntimeException ignored) {
    }
    return null;
  }

  static java.util.Set<String> languagesOf(MediaCatalog.StreamSource s) {
    // The stream list asks for every row on every rebuild: scan each row's text once (also asked off the EDT by TvServer).
    java.util.Set<String> out = new java.util.LinkedHashSet<>(TEXT_LANGUAGES.computeIfAbsent(s, CosmiStream::languagesOfText));
    // Nothing in the row itself: the add-on's / plugin's own language.
    boolean any = out.stream().anyMatch(l -> !l.contains("(") && !"Multi audio".equals(l));
    if (!any && s.provider() != null) {
      String pl = PROVIDER_LANGUAGE.get(s.provider().toLowerCase(Locale.ROOT));
      if (pl != null) out.add(pl);
    }
    return out;
  }

  private static final Map<MediaCatalog.StreamSource, java.util.Set<String>> TEXT_LANGUAGES =
      java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

  private static java.util.Set<String> languagesOfText(MediaCatalog.StreamSource s) {
    String t = (s.quality() == null ? "" : s.quality()) + " " + (s.title() == null ? "" : s.title()) + " "
        + (s.details() == null ? "" : s.details());
    java.util.Set<String> out = new java.util.LinkedHashSet<>();
    // Flag emoji: two regional-indicator symbols.
    int[] cps = t.codePoints().toArray();
    for (int i = 0; i + 1 < cps.length; i++) {
      if (cps[i] >= 0x1F1E6 && cps[i] <= 0x1F1FF && cps[i + 1] >= 0x1F1E6 && cps[i + 1] <= 0x1F1FF) {
        String cc = "" + (char) ('A' + cps[i] - 0x1F1E6) + (char) ('A' + cps[i + 1] - 0x1F1E6);
        String lang = FLAG_LANG.get(cc);
        if (lang != null) out.add(lang);
        i++;
      }
    }
    for (int i = 0; i < LANG_PATTERNS.length; i++) if (LANG_PATTERNS[i].matcher(t).find()) out.add(LANG_WORDS[i][0]);
    // The script of the text itself.
    boolean cyr = false, arab = false, heb = false, greek = false, thai = false, hangul = false, kana = false, han = false;
    for (int cp : cps) {
      Character.UnicodeScript sc;
      try {
        sc = Character.UnicodeScript.of(cp);
      } catch (IllegalArgumentException e) {
        continue;
      }
      switch (sc) {
        case CYRILLIC -> cyr = true;
        case ARABIC -> arab = true;
        case HEBREW -> heb = true;
        case GREEK -> greek = true;
        case THAI -> thai = true;
        case HANGUL -> hangul = true;
        case HIRAGANA, KATAKANA -> kana = true;
        case HAN -> han = true;
        default -> { }
      }
    }
    if (cyr && !out.contains("Ukrainian")) out.add("Russian");
    if (arab && !out.contains("Persian")) out.add("Arabic");
    if (heb) out.add("Hebrew");
    if (greek) out.add("Greek");
    if (thai) out.add("Thai");
    if (hangul) out.add("Korean");
    if (kana) out.add("Japanese");
    else if (han) out.add("Chinese");
    if (MULTI_AUDIO.matcher(t).find() || out.size() >= 3) out.add("Multi audio");
    // Dubbed audio vs. subtitles, where the release says which (Turkish: dublaj / altyazı).
    for (int i = 0; i < DUB_SUB.length; i++) {
      String[] d = DUB_SUB[i];
      if (!DUB_SUB_PATTERNS[i].matcher(t).find()) continue;
      out.add(d[0]);
      out.add(d[0] + ("dub".equals(d[1]) ? " (dubbed)" : " (subtitles)"));
    }
    // Generic "<lang> dub" / "<lang> subs" next to a language tag ("ITA dub", "Eng subs", "Dubbed in Spanish").
    for (int i = 0; i < LANG_WORDS.length; i++) {
      String lang = LANG_WORDS[i][0];
      if (!out.contains(lang)) continue;
      if (LANG_DUB_PATTERNS[i].matcher(t).find()) out.add(lang + " (dubbed)");
      if (LANG_SUB_PATTERNS[i].matcher(t).find()) out.add(lang + " (subtitles)");
    }
    // An explicit dual / multi-audio release carries its non-English languages as audio ("TR-ENG Dual Audio").
    if (MULTI_AUDIO.matcher(t).find()) {
      for (String l : new ArrayList<>(out)) {
        if (l.contains("(") || "English".equals(l) || "Multi audio".equals(l) || out.contains(l + " (subtitles)")) continue;
        out.add(l + " (dubbed)");
      }
    }
    return out;
  }

  /** Sort group in the Language dropdown: languages, then Multi audio, then Unspecified. */
  private static int tail(String key) { return "Unspecified".equals(key) ? 2 : "Multi audio".equals(key) ? 1 : 0; }

  /** X, then X (dubbed), then X (subtitles). */
  private static int variantRank(String key) { return key.endsWith("(dubbed)") ? 1 : key.endsWith("(subtitles)") ? 2 : 0; }

  private static final java.util.regex.Pattern LANG_VARIANT_P = java.util.regex.Pattern.compile("^(.+) \\((dubbed|subtitles)\\)$");

  /** "Turkish (dubbed)" → "Turkish · dubbed" / Turkish UI "Türkçe dublaj". */
  static String languageLabel(String key) {
    java.util.regex.Matcher m = LANG_VARIANT_P.matcher(key);
    if (!m.matches()) return I18n.t(key);
    return I18n.t(m.group(1)) + " · " + I18n.t("dubbed".equals(m.group(2)) ? "dubbed" : "subtitles");
  }

  /** {language, dub|sub, words that say it}: dubbed audio vs. subtitles in a language's own terms. */
  private static final String[][] DUB_SUB = {
      {"Turkish", "dub", "(?i)\\b(dublaj|dublajl[ıi]|tr[ ._-]?dub|türkçe[ ._-]?dub\\w*|turkce[ ._-]?dub\\w*)\\b"},
      {"Turkish", "sub", "(?i)\\b(altyaz[ıi]|altyaz[ıi]l[ıi]|tr[ ._-]?sub\\w*|türkçe[ ._-]?altyaz\\w*|turkce[ ._-]?altyaz\\w*)\\b"},
      {"Portuguese", "dub", "(?i)\\b(dublado|dual[ ._-]?áudio)\\b"},
      {"Portuguese", "sub", "(?i)\\b(legendado)\\b"},
      {"Spanish", "dub", "(?i)\\b(doblado|doblaje|audio[ ._-]?latino)\\b"},
      {"Spanish", "sub", "(?i)\\b(subtitulado|subtitulos|subtítulos)\\b"},
      {"French", "sub", "(?i)\\b(vostfr|vost)\\b"},
      {"French", "dub", "(?i)\\b(vff|vf2|truefrench)\\b"},
      {"Polish", "dub", "(?i)\\b(lektor|dubbing[ ._-]?pl)\\b"},
      {"Polish", "sub", "(?i)\\b(napisy)\\b"},
      {"Italian", "sub", "(?i)\\b(sub[ ._-]?ita)\\b"},
      {"Russian", "dub", "(?i)\\b(дубляж|dub[ ._-]?rus)\\b"},
      {"Russian", "sub", "(?i)\\b(субтитры)\\b"},
  };

  private static final java.util.regex.Pattern[] DUB_SUB_PATTERNS = new java.util.regex.Pattern[DUB_SUB.length];
  /** "<lang> dub" and "<lang> subs" for each of {@link #LANG_WORDS}. */
  private static final java.util.regex.Pattern[] LANG_DUB_PATTERNS = new java.util.regex.Pattern[LANG_WORDS.length];
  private static final java.util.regex.Pattern[] LANG_SUB_PATTERNS = new java.util.regex.Pattern[LANG_WORDS.length];
  static {
    int flags = java.util.regex.Pattern.UNICODE_CHARACTER_CLASS;
    for (int i = 0; i < DUB_SUB.length; i++) DUB_SUB_PATTERNS[i] = java.util.regex.Pattern.compile(DUB_SUB[i][2], flags);
    for (int i = 0; i < LANG_WORDS.length; i++) {
      String tag = "(?:" + LANG_WORDS[i][1].replace("(?i:", "(?:") + ")";
      LANG_DUB_PATTERNS[i] = java.util.regex.Pattern.compile(
          "(?i)" + tag + "[\\s._-]*(dub|dubbed|dublaj|dubbing|audio)\\b|\\bdubbed (in )?" + tag, flags);
      // "<lang> subs" — but not "ENG Sub Ita", where the language after "Sub" is the subtitle one.
      LANG_SUB_PATTERNS[i] = java.util.regex.Pattern.compile(
          "(?i)" + tag + "[\\s._-]*(sub|subs|subbed|subtitles?|altyaz[ıi]l?[ıi]?)\\b(?![\\s._-]*[A-Za-z]{2,3}\\b)"
              + "|\\b(sub|subs|subtitles?)[\\s._:-]*" + tag, flags);
    }
  }

  static String resolutionOf(MediaCatalog.StreamSource s) {
    String t = (s.quality() == null ? "" : s.quality()) + " " + (s.title() == null ? "" : s.title()) + " "
        + (s.details() == null ? "" : s.details());
    if (RES_4K.matcher(t).find()) return "4K";
    if (RES_1440.matcher(t).find()) return "1440p";
    if (RES_1080.matcher(t).find()) return "1080p";
    if (RES_720.matcher(t).find()) return "720p";
    if (RES_SD.matcher(t).find()) return "SD";
    return "Other";
  }

  private static final java.util.regex.Pattern RES_P = java.util.regex.Pattern.compile("\\b(2160p|4k|1440p|1080p|720p|480p)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

  /** Maps an add-on stream to the Details list row (name/title lines carry quality, size and seeders). */
  static MediaCatalog.StreamSource toStreamSource(StremioAddons.Stream st) {
    String all = st.name() + "\n" + st.title();
    String[] lines = st.title().split("\\r?\\n");
    String headline = lines.length > 0 && !lines[0].isBlank() ? lines[0].trim() : st.name().replace('\n', ' ').trim();
    StringBuilder rest = new StringBuilder();
    for (int i = 1; i < lines.length; i++) {
      if (lines[i].isBlank()) continue;
      if (rest.length() > 0) rest.append(" \u00B7 ");
      rest.append(lines[i].trim());
    }
    java.util.regex.Matcher m = RES_P.matcher(all);
    String quality = m.find() ? m.group(1).toLowerCase(Locale.ROOT).replace("2160p", "4K").replace("4k", "4K") : st.name().replace('\n', ' ').trim();
    if (quality.isBlank()) quality = st.isTorrent() ? "Torrent" : "Stream";
    if (quality.length() > 12) quality = quality.substring(0, 12);
    m = SIZE_P.matcher(all);
    // The add-on writes "69.33 GB": shown with the app language's separator (69,33 GB in Turkish).
    String size = m.find() ? I18n.decimal(m.group(1)) + " " + m.group(2).toUpperCase(Locale.ROOT) : (st.isTorrent() ? "Torrent" : "HTTP");
    m = SEEDS_P.matcher(all);
    int seeds = 0;
    if (m.find()) {
      try { seeds = Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
    }
    String details = rest.length() > 0 ? I18n.sizesIn(rest.toString()) : (st.isTorrent() ? "BitTorrent" : "Direct HTTP");
    return new MediaCatalog.StreamSource(st.addonName(), quality, headline, details, size, seeds,
        st.isTorrent() ? null : st.url());
  }

  /**
   * Fetches torrent metadata, buffers the start of the file, then plays it in mpv via the loopback server.
   * {@code ctx} (may be null) is the playback context, e.g. Continue watching bookkeeping.
   */
  /** A {@code magnet:} link as a torrent stream (hex info hash, its trackers), or null when it isn't one. */
  static StremioAddons.Stream magnetStream(String url, String addon, String title) {
    if (url == null || !url.regionMatches(true, 0, "magnet:", 0, 7)) return null;
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)xt=urn:btih:([0-9a-f]{40}|[a-z2-7]{32})").matcher(url);
    if (!m.find()) return null;
    String hash = m.group(1);
    if (hash.length() == 32) { // base32 -> hex
      String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
      StringBuilder hex = new StringBuilder();
      long buf = 0;
      int bits = 0;
      for (char c : hash.toUpperCase(Locale.ROOT).toCharArray()) {
        buf = (buf << 5) | alphabet.indexOf(c);
        bits += 5;
        while (bits >= 8) {
          bits -= 8;
          hex.append(String.format(Locale.ROOT, "%02x", (buf >> bits) & 0xff));
        }
      }
      hash = hex.toString();
    }
    List<String> trackers = new ArrayList<>();
    for (String part : url.substring(url.indexOf('?') + 1).split("&")) {
      if (part.startsWith("tr=")) {
        trackers.add("tracker:" + java.net.URLDecoder.decode(part.substring(3), java.nio.charset.StandardCharsets.UTF_8));
      }
    }
    String name = addon == null ? "Torrent" : addon;
    return new StremioAddons.Stream(name, name, title == null ? "" : title, null, hash.toLowerCase(Locale.ROOT), null, trackers);
  }

  /**
   * The non-English languages this user watches in, for finding uploads under a title's local name: the app
   * language, the metadata language, the computer's language, the preferred subtitle languages and the language
   * last picked in a Sources list.
   */
  java.util.LinkedHashSet<String> userLanguages() {
    java.util.LinkedHashSet<String> langs = new java.util.LinkedHashSet<>();
    langs.add(I18n.currentCode());
    String metaLang = prefs.getProperty("meta.language", I18n.defaultMetadataLanguage());
    if (metaLang != null && metaLang.length() >= 2) langs.add(metaLang.substring(0, 2).toLowerCase(Locale.ROOT));
    langs.add(Locale.getDefault().getLanguage());
    // Where the computer is (an English system in Istanbul still watches Turkish uploads).
    String tzLang = TZ_LANGUAGE.get(java.util.TimeZone.getDefault().getID());
    if (tzLang != null) langs.add(tzLang);
    for (String name : prefs.getProperty(OnlineSubtitles.PREF_LANGS, "").split("[,;|]")) {
      String code = languageCode(name.trim());
      if (code != null) langs.add(code);
    }
    for (String a : audioLanguages()) {
      String c = languageCode(OnlineSubtitles.languageName(a));
      if (c != null) langs.add(c);
    }
    String picked = prefs.getProperty("streams.language", "All").replaceFirst(" \\((dubbed|subtitles)\\)$", "");
    String code = languageCode(picked);
    if (code != null) langs.add(code);
    langs.removeIf(l -> l == null || l.isBlank() || "en".equals(l));
    return langs;
  }

  private static final Map<String, String> TZ_LANGUAGE = Map.ofEntries(
      Map.entry("Europe/Istanbul", "tr"), Map.entry("Asia/Istanbul", "tr"), Map.entry("Turkey", "tr"),
      Map.entry("Europe/Berlin", "de"), Map.entry("Europe/Vienna", "de"), Map.entry("Europe/Zurich", "de"),
      Map.entry("Europe/Paris", "fr"), Map.entry("Europe/Madrid", "es"), Map.entry("America/Mexico_City", "es"),
      Map.entry("America/Argentina/Buenos_Aires", "es"), Map.entry("Europe/Rome", "it"), Map.entry("Europe/Lisbon", "pt"),
      Map.entry("America/Sao_Paulo", "pt"), Map.entry("Europe/Moscow", "ru"), Map.entry("Europe/Warsaw", "pl"),
      Map.entry("Europe/Amsterdam", "nl"), Map.entry("Europe/Kiev", "uk"), Map.entry("Europe/Kyiv", "uk"),
      Map.entry("Europe/Athens", "el"), Map.entry("Europe/Bucharest", "ro"), Map.entry("Europe/Budapest", "hu"),
      Map.entry("Europe/Prague", "cs"), Map.entry("Asia/Tokyo", "ja"), Map.entry("Asia/Seoul", "ko"),
      Map.entry("Asia/Shanghai", "zh"), Map.entry("Asia/Tehran", "fa"), Map.entry("Asia/Riyadh", "ar"),
      Map.entry("Africa/Cairo", "ar"), Map.entry("Asia/Baku", "az"));

  /** "Turkish" / "tr" / "tur" / "Türkçe" → "tr"; null when it isn't a language. */
  static String languageCode(String nameOrCode) {
    if (nameOrCode == null || nameOrCode.isBlank() || "All".equals(nameOrCode) || "Unspecified".equals(nameOrCode)) return null;
    return LanguageNames.code(nameOrCode);
  }

  /** Plays a Dailymotion / Odysee / Bilibili / Mail.ru video page: resolved with yt-dlp (or the site's API) first. */
  void playWebVideo(String title, String pageUrl, PlayerOverlay.Context ctx) {
    if (ctx == null && WebVideos.isSiteUrl(pageUrl)) { // played from its card: Continue watching like a performance
      WebVideos.Hit h = new WebVideos.Hit(WebVideos.siteOf(pageUrl), pageUrl, title, null, null, null);
      java.nio.file.Path lib = freeSitesLibraryFile();
      FreeSitesLibrary.recordPlay(lib, WEB_KIND, TheaterUi.toItem(h));
      ctx = theaterContext(theater, h);
    }
    PlayerOverlay.Context context = ctx;
    int gen = ++playGen;
    String site = WebVideos.siteOf(pageUrl);
    toast(I18n.t("Opening") + " " + site + "\u2026", null, null);
    Thread t = new Thread(() -> {
      try {
        PlayerOverlay.Source src = WebVideos.resolve(pageUrl, site);
        SwingUtilities.invokeLater(() -> {
          if (gen == playGen) playInApp(title, src.label(), src, null, context);
        });
      } catch (IOException | RuntimeException ex) {
        SwingUtilities.invokeLater(() -> {
          if (gen != playGen) return;
          leaveFinishedPlayer();
          showError(I18n.t("Couldn't play from") + " " + site + ":\n" + ex.getMessage());
        });
      }
    }, "cosmistream-web-video");
    t.setDaemon(true);
    t.start();
  }

  /** Documentaries / Cartoons titles by site page URL: {FreeSitesUi, FreeSites.Item} (their "Play on <site>" rows). */
  private final Map<String, Object[]> freeSiteItems = new java.util.concurrent.ConcurrentHashMap<>();
  /** Details-page key (card id, or {@code id:season:episode}) → site page URL of the title opened there. */
  private final Map<String, String> freeSiteFor = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * Opens a Documentaries / Cartoons title on the Details page, like a film or series. With an IMDb match it is
   * that film, or that episode of the series (so Torrentio & co. answer); otherwise a card is made from the site's
   * own title, artwork and synopsis. Either way the sources list gets a "Play on <site>" row.
   */
  /**
   * Opens a Theater performance (a YouTube / Dailymotion / Odysee upload) on the Details page like a film: the upload
   * is the first source, then the other sources searched by a cleaned-up title ("Macbeth | Full Play" → "Macbeth").
   */
  void openTheaterDetails(TheaterUi ui, WebVideos.Hit h) {
    showDetailsPage(theaterCard(ui, h), 1, null);
  }

  /** The card of a Theater performance ({@code site:<url>}), registered for its Details page and Continue watching. */
  private MediaCatalog.MediaCard theaterCard(TheaterUi ui, WebVideos.Hit h) {
    FreeSites.Item it = TheaterUi.toItem(h);
    freeSiteItems.put(it.url(), new Object[]{ui, it});
    String id = "site:" + it.url();
    String clean = TheaterUi.cleanTitle(h.title());
    Integer year = null;
    java.util.regex.Matcher ym = java.util.regex.Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b").matcher(h.title() == null ? "" : h.title());
    if (ym.find()) year = Integer.parseInt(ym.group(1));
    String synopsis = h.title() + "\n" + h.site() + (h.channel() == null ? "" : " · " + h.channel());
    MediaCatalog.MediaCard card = new MediaCatalog.MediaCard(id, clean, "Movie", year == null ? 0 : year, "", "",
        "Theater", h.duration() == null ? "" : h.duration(), synopsis, null, null, null, 0, Theme.SURFACE, Theme.BG, null);
    if (h.thumb() != null) {
      MediaCatalog.POSTERS.put(id, h.thumb());
      MediaCatalog.BACKGROUNDS.put(id, h.thumb());
    }
    MediaCatalog.KNOWN.put(id, card);
    metaFailed.add(id);
    freeSiteFor.put(id, it.url());
    return card;
  }

  void openFreeSiteDetails(FreeSitesUi ui, boolean docs, FreeSites.Item it, FreeSites.ImdbMatch match, Cinemeta.Meta meta) {
    freeSiteItems.put(it.url(), new Object[]{ui, it});
    if (match != null && meta != null) {
      MediaCatalog.MediaCard card = meta.card();
      MediaCatalog.META.put(card.id(), meta);
      MediaCatalog.KNOWN.putIfAbsent(card.id(), card);
      if (match.isEpisode()) {
        freeSiteFor.put(card.id() + ":" + match.season() + ":" + match.episode(), it.url());
        MediaCatalog.EpisodeItem ep = null;
        for (MediaCatalog.EpisodeItem e : meta.episodes()) {
          if (e.season() == match.season() && e.episode() == match.episode()) { ep = e; break; }
        }
        showDetailsPage(card, match.season(), ep);
      } else {
        freeSiteFor.put(card.id(), it.url());
        showDetailsPage(card, 1, null);
      }
      return;
    }
    showDetailsPage(siteCard(ui, docs, it), 1, null);
  }

  /**
   * The card of a documentary / cartoon that isn't on IMDb ({@code site:<url>}), registered so its Details page,
   * Continue watching and its "Play on <site>" source find it.
   */
  MediaCatalog.MediaCard siteCard(FreeSitesUi ui, boolean docs, FreeSites.Item it) {
    freeSiteItems.put(it.url(), new Object[]{ui, it});
    String id = "site:" + it.url();
    Integer year = null;
    java.util.regex.Matcher ym = java.util.regex.Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b")
        .matcher(it.subtitle() == null ? "" : it.subtitle());
    if (ym.find()) year = Integer.parseInt(ym.group(1));
    String synopsis = it.synopsis() != null && !it.synopsis().isBlank() ? it.synopsis()
        : (it.subtitle() == null ? "" : it.subtitle());
    MediaCatalog.MediaCard card = new MediaCatalog.MediaCard(id, it.title(), "Movie", year == null ? 0 : year, "", "",
        docs ? "Documentary" : "Animation", it.duration() == null ? "" : it.duration(), synopsis,
        null, null, null, 0, Theme.SURFACE, Theme.BG, null);
    if (it.thumb() != null) {
      MediaCatalog.POSTERS.put(id, it.thumb());
      MediaCatalog.BACKGROUNDS.put(id, it.thumb());
    }
    MediaCatalog.KNOWN.put(id, card);
    metaFailed.add(id); // nothing to fetch from Cinemeta
    freeSiteFor.put(id, it.url());
    return card;
  }

  /** Playback context for "Play on <site>" outside a Details page: saves Continue watching like any source. */
  PlayerOverlay.Context freeSiteContext(FreeSitesUi ui, boolean docs, FreeSites.Item it) {
    MediaCatalog.MediaCard card = siteCard(ui, docs, it);
    rememberPage(card.id(), docs ? "IHavenoTV" : "SuperCartoons", it.url());
    return continueContext(card, null);
  }

  /** The same for a Theater performance played straight from its card. */
  PlayerOverlay.Context theaterContext(TheaterUi ui, WebVideos.Hit h) {
    MediaCatalog.MediaCard card = theaterCard(ui, h);
    rememberPage(card.id(), h.site(), h.url());
    return continueContext(card, null);
  }

  private void rememberPage(String id, String provider, String pageUrl) {
    starting = new LastSource.Choice(id, 0, 0,
        new LastSource.Candidate(provider, LastSource.pageIdentity(pageUrl), "", "Other", Set.of()));
  }

  /** Library entries of web videos played from their own card: only for bringing their Continue watching card back. */
  private static final String WEB_KIND = "WEB";

  // ---- resume points for plays without a title page (pasted links, Kodi browsing, extras, recordings) -------------

  private String resumeAtKey() { return "resumeat." + profile; }

  private void saveResumeAt(String identity, double position) {
    prefs.setProperty(resumeAtKey(), LastSource.savePosition(prefs.getProperty(resumeAtKey(), ""), identity, position));
    savePrefs();
  }

  /** Picks up where {@code identity} was left; nothing but a hash of it is stored. */
  PlayerOverlay.Context resumeContext(String identity) {
    double[] last = {0};
    long[] saved = {System.currentTimeMillis()};
    double from = LastSource.positionOf(prefs.getProperty(resumeAtKey(), ""), identity);
    return new PlayerOverlay.Context() {
      @Override public double resumePosition() { return from; }
      @Override public void onLoaded(PlayerOverlay.Source src) {}
      @Override public void onProgress(double positionSec, boolean paused, String event) {
        last[0] = positionSec;
        long now = System.currentTimeMillis();
        if (positionSec > 5 && now - saved[0] >= 30_000) {
          saved[0] = now;
          SwingUtilities.invokeLater(() -> saveResumeAt(identity, positionSec));
        }
      }
      @Override public void onLoadFailed(PlayerOverlay.Source failed, String error, double positionSec,
                                         java.util.function.Consumer<PlayerOverlay.Source> next) { next.accept(null); }
      @Override public List<String> qualities() { return List.of(); }
      @Override public String currentQuality() { return ""; }
      @Override public void onQuality(String quality, double positionSec, PlayerOverlay.TrackRef audio,
                                      PlayerOverlay.TrackRef subtitle, java.util.function.Consumer<PlayerOverlay.Source> next) {
        next.accept(null);
      }
      @Override public void upNext(java.util.function.Consumer<PlayerOverlay.UpNext> answer) { answer.accept(null); }
      @Override public void onStop(double positionSec, double durationSec, boolean ended) {
        double pos = positionSec > 0 ? positionSec : last[0];
        boolean done = ended || (durationSec > 0 && pos / durationSec >= 0.95);
        if (pos > 5 || done) SwingUtilities.invokeLater(() -> saveResumeAt(identity, done ? 0 : pos));
      }
    };
  }

  /** The "Play on <site>" row of the source used last time, after a restart: from the site library's entry. */
  private void restoreSiteRow(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode, String playKey) {
    if (freeSiteFor.containsKey(playKey)) return;
    LastSource.Choice last = lastSourceFor(item.id(), episode == null ? 0 : episode.season(),
        episode == null ? 0 : episode.episode());
    if (last == null || !last.source().identity().startsWith("page:")) return;
    for (FreeSitesLibrary.Entry e : FreeSitesLibrary.load(freeSitesLibraryFile())) {
      if (!LastSource.pageIdentity(e.item().url()).equals(last.source().identity())) continue;
      Object ui = TheaterUi.LIBRARY_KIND.equals(e.kind()) || WEB_KIND.equals(e.kind()) ? theater
          : FreeSitesUi.Kind.CARTOONS.name().equals(e.kind()) ? cartoons : documentaries;
      freeSiteItems.put(e.item().url(), new Object[]{ui, e.item()});
      freeSiteFor.put(playKey, e.item().url());
      return;
    }
  }

  /**
   * The web video used last time (OK.ru, Odysee, Mail.ru, Archive.org, YouTube…) is listed from its page even when
   * the search doesn't find it again; its stream is resolved when it plays.
   */
  private void addRememberedWebRow(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode,
                                   List<MediaCatalog.StreamSource> streams) {
    LastSource.Choice last = lastSourceFor(item.id(), episode == null ? 0 : episode.season(),
        episode == null ? 0 : episode.episode());
    if (last == null || !last.source().identity().startsWith("page:")) return;
    if (last.season() != (episode == null ? 0 : episode.season()) || last.episode() != (episode == null ? 0 : episode.episode())) {
      return; // the episode before: its video is not this one's
    }
    String url = last.source().identity().substring(5);
    if (!WebVideos.isSiteUrl(url) && YouTube.videoIdOf(url) == null) return;
    if (streams.stream().anyMatch(s -> url.equals(s.url()))) return;
    streams.add(new MediaCatalog.StreamSource(last.source().provider(), "", item.title(),
        FreeSites.host(url) + " \u00B7 " + I18n.t("plays in CosmiStream"), "", 0, url));
  }

  /** Up next for an IHavenoTV episode that isn't on IMDb: the next numbered one of its series on the site. */
  private void upNextOnSite(MediaCatalog.MediaCard item, java.util.function.Consumer<PlayerOverlay.UpNext> answer) {
    Object[] entry = freeSiteItems.get(item.id().substring(5));
    FreeSites.Item it = entry == null ? null : (FreeSites.Item) entry[1];
    int[] now = it == null ? null : FreeSites.episodeCode(it.subtitle());
    if (entry == null || entry[0] != documentaries || it.seriesUrl() == null || now == null) {
      answer.accept(null);
      return;
    }
    Thread t = new Thread(() -> {
      List<FreeSites.Item> items = new ArrayList<>();
      try {
        String url = it.seriesUrl();
        for (int page = 0; url != null && page < 5; page++) {
          FreeSites.Page p = FreeSites.documentaries(url);
          items.addAll(p.items());
          url = p.nextUrl();
        }
      } catch (IOException | RuntimeException e) {
        System.err.println("Up next on IHavenoTV: " + e.getMessage());
      }
      List<int[]> codes = new ArrayList<>();
      for (FreeSites.Item x : items) codes.add(FreeSites.episodeCode(x.subtitle()));
      int at = LastSource.nextByCode(codes, now);
      SwingUtilities.invokeLater(() -> {
        if (at < 0) {
          answer.accept(null);
          return;
        }
        FreeSites.Item next = items.get(at);
        answer.accept(new PlayerOverlay.UpNext(next.title(), next.subtitle(), () -> {
          MediaCatalog.MediaCard card = siteCard(documentaries, true, next);
          pendingAutoPlay = card.id(); // its first row is the site's own player
          showDetailsPage(card, 1, null);
        }));
      });
    }, "cosmistream-site-next");
    t.setDaemon(true);
    t.start();
  }

  /**
   * Continue watching after a restart: the cards of documentaries / cartoons that aren't on IMDb ({@code site:})
   * come back from the free-site library, which keeps every played title.
   */
  private void restoreSiteCards() {
    List<FreeSitesLibrary.Entry> lib = null;
    for (ContinueEntry ce : continueEntries()) {
      if (!ce.id().startsWith("site:") || MediaCatalog.byId(ce.id()) != null) continue;
      if (lib == null) lib = FreeSitesLibrary.load(freeSitesLibraryFile());
      String url = ce.id().substring(5);
      for (FreeSitesLibrary.Entry e : lib) {
        if (!url.equals(e.item().url())) continue;
        if (TheaterUi.LIBRARY_KIND.equals(e.kind()) || WEB_KIND.equals(e.kind())) {
          theaterCard(theater, TheaterUi.toHit(e.item()));
        } else if (FreeSitesUi.Kind.DOCUMENTARIES.name().equals(e.kind())) {
          siteCard(documentaries, true, e.item());
        } else if (FreeSitesUi.Kind.CARTOONS.name().equals(e.kind())) {
          siteCard(cartoons, false, e.item());
        }
        break;
      }
    }
  }

  private void playTorrent(String title, StremioAddons.Stream st, PlayerOverlay.Context ctx) {
    if (!TorrentStreamer.isAvailable()) {
      String why = TorrentStreamer.unavailableReason();
      System.err.println("[torrent] unavailable: " + why);
      showError("Torrent streaming isn't available on this system.\n"
          + "It needs the bundled libtorrent4j library (GNU/Linux x86_64 or 32-bit ARM)."
          + (why == null ? "" : "\n\n" + why));
      return;
    }
    TorrentStreamer.installShutdownHook();
    PlayerOverlay.stopMpv(); // also closes the previous player's torrent stream

    JDialog dlg = new JDialog(frame, "Starting torrent", true);
    dlg.setUndecorated(true);
    final String[] stageText = {"Starting torrent engine\u2026"};
    final int[] bufPct = {0};
    final long animStart = System.nanoTime();
    java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
    PlayerOverlay.Media mediaMeta = ctx == null ? null : ctx.media();
    String imdbId = mediaMeta == null ? null : mediaMeta.imdbId();
    String bgUrl = imdbId == null ? null : MediaCatalog.BACKGROUNDS.get(imdbId);
    String mediaTitle = mediaMeta == null ? null : mediaMeta.title();
    String logoUrl = LocalTitles.logo(imdbId, mediaTitle);

    final int starCount = 22;
    final double[] starX = new double[starCount];
    final double[] starY = new double[starCount];
    final double[] starR = new double[starCount];
    final double[] starSpd = new double[starCount];
    final double[] starPh = new double[starCount];
    java.util.Random starRnd = new java.util.Random((title == null ? 0 : title.hashCode()) * 31L + 7919L);
    for (int i = 0; i < starCount; i++) {
      starX[i] = starRnd.nextDouble();
      starY[i] = starRnd.nextDouble();
      starR[i] = 0.9 + starRnd.nextDouble() * 1.7;
      starSpd[i] = 0.012 + starRnd.nextDouble() * 0.022;
      starPh[i] = starRnd.nextDouble() * Math.PI * 2.0;
    }

    JPanel body = new JPanel(new BorderLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        double elapsed = (System.nanoTime() - animStart) / 1_000_000_000.0;
        double breath = 0.5 + 0.5 * Math.sin(elapsed * 1.9);

        // 1) Deep cosmic background + breathing backdrop image
        g2.setColor(new Color(8, 10, 18));
        g2.fillRect(0, 0, w, h);
        BufferedImage bg = bgUrl == null ? null : Artwork.get(bgUrl);
        if (bg != null) {
          Graphics2D bi = (Graphics2D) g2.create();
          bi.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.28f));
          bi.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
          double zoom = 1.0 + 0.035 * breath;
          double s = Math.max(w / (double) bg.getWidth(), h / (double) bg.getHeight()) * zoom;
          int dw = (int) Math.ceil(bg.getWidth() * s);
          int dh = (int) Math.ceil(bg.getHeight() * s);
          bi.drawImage(bg, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
          bi.dispose();
        }

        // 2) Cinema vignette + breathing nebula glow
        g2.setPaint(new RadialGradientPaint(w / 2f, h / 2f, (float) (Math.hypot(w, h) * 0.6),
            new float[]{0f, 0.55f, 1f},
            new Color[]{new Color(8, 10, 18, 90), new Color(8, 10, 18, 210), new Color(5, 6, 11, 248)}));
        g2.fillRect(0, 0, w, h);

        double cx = w / 2.0;
        double cy = h * 0.34;
        float auraR = (float) (120 + 18 * breath);
        g2.setPaint(new RadialGradientPaint((float) cx, (float) cy, auraR,
            new float[]{0f, 0.55f, 1f},
            new Color[]{Theme.alpha(Theme.GOLD, (int) (46 + 26 * breath)), Theme.alpha(Theme.GOLD, 12), new Color(0, 0, 0, 0)}));
        g2.fillRect(0, 0, w, h);

        // 3) Drifting starlight dust
        for (int i = 0; i < starCount; i++) {
          double sx = ((starX[i] + elapsed * starSpd[i] * 0.35) % 1.0) * w;
          double sy = ((starY[i] - elapsed * starSpd[i]) % 1.0 + 1.0) % 1.0 * h;
          double tw = 0.35 + 0.65 * (0.5 + 0.5 * Math.sin(elapsed * 2.2 + starPh[i]));
          g2.setColor(new Color(255, 252, 240, (int) (tw * 115)));
          g2.fill(new Ellipse2D.Double(sx - starR[i], sy - starR[i], starR[i] * 2, starR[i] * 2));
        }

        // 4) Dual-orbit Cosmic Aperture Emblem
        double outerR = 54.0;
        double innerR = 40.0;
        g2.setColor(new Color(255, 255, 255, 34));
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(new Ellipse2D.Double(cx - outerR, cy - outerR, outerR * 2, outerR * 2));

        Graphics2D gOuter = (Graphics2D) g2.create();
        gOuter.rotate(-elapsed * 0.65, cx, cy);
        gOuter.setColor(Theme.alpha(Theme.GOLD_BRIGHT, 115));
        gOuter.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{9f, 16f}, 0f));
        gOuter.draw(new Ellipse2D.Double(cx - outerR, cy - outerR, outerR * 2, outerR * 2));
        gOuter.dispose();

        g2.setColor(new Color(255, 255, 255, 36));
        g2.setStroke(new BasicStroke(3.2f));
        g2.draw(new Ellipse2D.Double(cx - innerR, cy - innerR, innerR * 2, innerR * 2));

        int pct = Math.max(0, Math.min(100, bufPct[0]));
        if (pct > 0) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(3.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          g2.draw(new java.awt.geom.Arc2D.Double(cx - innerR, cy - innerR, innerR * 2, innerR * 2,
              90, -3.6 * pct, java.awt.geom.Arc2D.OPEN));
        }

        double headDeg = (elapsed * 155.0) % 360.0;
        for (int seg = 0; seg < 14; seg++) {
          double t = seg / 14.0;
          int a = (int) Math.round((1.0 - t) * (1.0 - t) * 235);
          g2.setColor(Theme.alpha(seg < 3 ? Color.WHITE : Theme.GOLD_BRIGHT, a));
          g2.setStroke(new BasicStroke((float) (3.8 - t * 2.0), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          g2.draw(new java.awt.geom.Arc2D.Double(cx - innerR, cy - innerR, innerR * 2, innerR * 2,
              -(headDeg - seg * 7.5), 8.5, java.awt.geom.Arc2D.OPEN));
        }
        double headRad = Math.toRadians(headDeg);
        double hx = cx + innerR * Math.cos(headRad);
        double hy = cy + innerR * Math.sin(headRad);
        g2.setPaint(new RadialGradientPaint((float) hx, (float) hy, 11f,
            new float[]{0f, 0.45f, 1f},
            new Color[]{Color.WHITE, Theme.alpha(Theme.GOLD_BRIGHT, 150), new Color(0, 0, 0, 0)}));
        g2.fill(new Ellipse2D.Double(hx - 11, hy - 11, 22, 22));

        if (pct > 0) {
          String pctStr = pct + "%";
          g2.setFont(Theme.font(Font.BOLD, 17f));
          FontMetrics pfm = g2.getFontMetrics();
          g2.setColor(Color.WHITE);
          g2.drawString(pctStr, (float) (cx - pfm.stringWidth(pctStr) / 2.0), (float) (cy + (pfm.getAscent() - pfm.getDescent()) / 2.0));
        } else {
          double pSize = 22.0 * (0.94 + 0.09 * breath);
          Theme.drawIcon(g2, Theme.Icon.PLAY, cx - pSize * 0.42, cy - pSize * 0.5, pSize,
              new Color(255, 255, 255, (int) (195 + 60 * breath)));
        }

        // 5) Title Logo or breathing cinema title
        double yCur = cy + outerR + 18;
        BufferedImage logo = logoUrl == null ? null : trimmed(Artwork.get(logoUrl));
        if (logo != null) {
          double ls = Math.min(260.0 / logo.getWidth(), 50.0 / logo.getHeight());
          int lw = (int) Math.round(logo.getWidth() * ls);
          int lh = (int) Math.round(logo.getHeight() * ls);
          Graphics2D lg = (Graphics2D) g2.create();
          lg.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) (0.76 + 0.24 * breath)));
          lg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
          lg.drawImage(logo, (int) Math.round(cx - lw / 2.0), (int) Math.round(yCur), lw, lh, null);
          lg.dispose();
          yCur += lh + 10;
        } else {
          g2.setFont(Theme.tracked(Font.BOLD, 21f, -0.01f));
          FontMetrics tfm = g2.getFontMetrics();
          String shownTitle = ellipsize(title == null ? "" : LocalTitles.in(title, imdbId, mediaTitle), tfm, w - 72);
          g2.setColor(new Color(255, 255, 255, (int) (190 + 65 * breath)));
          g2.drawString(shownTitle, (float) (cx - tfm.stringWidth(shownTitle) / 2.0), (float) (yCur + tfm.getAscent()));
          yCur += tfm.getHeight() + 8;
        }

        // 6) Frosted status capsule + shimmer sweep bar
        String stLine = stageText[0] == null ? "" : stageText[0];
        g2.setFont(Theme.font(Font.BOLD, 13.5f));
        FontMetrics sfm = g2.getFontMetrics();
        int pillW = Math.max(300, Math.min(w - 64, sfm.stringWidth(stLine) + 64));
        int pillH = 54;
        double px = cx - pillW / 2.0;
        double py = yCur + 4;
        g2.setColor(new Color(16, 19, 30, 195));
        g2.fill(new RoundRectangle2D.Double(px, py, pillW, pillH, 16, 16));
        g2.setColor(new Color(255, 255, 255, 42));
        g2.setStroke(new BasicStroke(1.1f));
        g2.draw(new RoundRectangle2D.Double(px + 0.5, py + 0.5, pillW - 1, pillH - 1, 16, 16));

        String shownSt = ellipsize(stLine, sfm, pillW - 44);
        double stX = cx - (sfm.stringWidth(shownSt) + 14) / 2.0;
        double stY = py + 24;
        g2.setColor(Theme.alpha(Theme.GOLD_BRIGHT, (int) (145 + 110 * breath)));
        g2.fill(new Ellipse2D.Double(stX, stY - 8, 7, 7));
        g2.setColor(Color.WHITE);
        g2.drawString(shownSt, (float) (stX + 13), (float) stY);

        double barW = pillW - 40;
        double barH = 4.0;
        double bx = cx - barW / 2.0;
        double by = py + pillH - 14;
        Shape track = new RoundRectangle2D.Double(bx, by, barW, barH, barH, barH);
        g2.setColor(new Color(255, 255, 255, 44));
        g2.fill(track);
        Graphics2D bg2 = (Graphics2D) g2.create();
        bg2.clip(track);
        if (pct > 0) {
          bg2.setColor(Theme.GOLD);
          bg2.fill(new RoundRectangle2D.Double(bx, by, Math.max(barH, barW * (pct / 100.0)), barH, barH, barH));
        }
        double bandW = barW * 0.36;
        double sx = bx - bandW + (barW + bandW * 2.0) * ((elapsed * 0.65) % 1.0);
        bg2.setPaint(new LinearGradientPaint((float) sx, (float) by, (float) (sx + bandW), (float) by,
            new float[]{0f, 0.5f, 1f},
            new Color[]{new Color(255, 255, 255, 0), new Color(255, 255, 255, 210), new Color(255, 255, 255, 0)}));
        bg2.fillRect((int) bx, (int) by, (int) Math.ceil(barW), (int) Math.ceil(barH));
        bg2.dispose();

        g2.setColor(Theme.alpha(Color.WHITE, 46));
        g2.setStroke(new BasicStroke(1.2f));
        g2.drawRect(0, 0, w - 1, h - 1);
        g2.dispose();
      }
    };
    body.setBorder(Theme.pad(18, 22, 18, 22));
    javax.swing.Timer animTimer = new javax.swing.Timer(16, e -> body.repaint());
    animTimer.start();

    Runnable closeDlg = () -> {
      animTimer.stop();
      dlg.dispose();
    };
    Theme.PillButton cancel = new Theme.PillButton(I18n.t("Cancel"), Theme.PillButton.Style.OUTLINE);
    cancel.setBorder(Theme.pad(7, 20, 7, 20));
    cancel.addActionListener(e -> {
      cancelled.set(true);
      closeDlg.run();
    });
    JPanel foot = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
    foot.setOpaque(false);
    foot.add(cancel);
    body.add(foot, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    Theme.fitDialog(dlg, 580, 380);
    dlg.setLocationRelativeTo(frame);
    dlg.getRootPane().registerKeyboardAction(e -> { cancelled.set(true); closeDlg.run(); },
        KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosed(java.awt.event.WindowEvent e) { animTimer.stop(); }
    });

    java.util.function.Consumer<String> say = msg -> SwingUtilities.invokeLater(() -> {
      stageText[0] = msg;
      body.repaint();
    });
    boolean seed = Boolean.parseBoolean(prefs.getProperty("torrent.seed", "false"));
    if (!"true".equals(prefs.getProperty("torrent.used"))) {
      prefs.setProperty("torrent.used", "true"); // from now on the session warms up when a title opens
      savePrefs();
    }
    Thread worker = new Thread(() -> {
      TorrentStreamer.Stream ts = null;
      try {
        PlayerOverlay.Media m = ctx == null ? null : ctx.media();
        if (m != null && m.season() != null && m.episode() != null) {
          TorrentStreamer.EPISODE_HINT.set(new int[]{m.season(), m.episode()}); // season packs: that episode
        }
        try {
          ts = TorrentStreamer.open(TorrentStreamer.magnetFor(st.infoHash(), st.sources()), st.fileIdx(),
              seed, false, 60, say, cancelled::get);
        } finally {
          TorrentStreamer.EPISODE_HINT.remove();
        }
        long started = System.currentTimeMillis();
        while (!cancelled.get()) {
          TorrentStreamer.Stats s = ts.stats();
          int pct = s.bufferedPercent();
          String rate = s.downloadRate() >= 1024 * 1024
              ? I18n.num(s.downloadRate() / (1024.0 * 1024), 1) + " MB/s"
              : (s.downloadRate() / 1024) + " KB/s";
          say.accept("Buffering " + pct + "%  \u00B7  " + s.peers() + " peers  \u00B7  " + rate);
          SwingUtilities.invokeLater(() -> { bufPct[0] = pct; body.repaint(); });
          // Start the player once the container header is on disk: mpv buffers the rest itself (its loading card
          // shows peers and speed), instead of this dialog waiting for the whole start buffer first.
          if (pct >= 100 || ts.headerReady()) break;
          if (System.currentTimeMillis() - started > 180_000) {
            throw new IOException("Nothing downloaded for 3 minutes. The torrent may have no active peers.");
          }
          Thread.sleep(500);
        }
        TorrentStreamer.Stream ready = ts;
        if (cancelled.get()) {
          ready.close();
          return;
        }
        SwingUtilities.invokeLater(() -> {
          closeDlg.run();
          if (cancelled.get()) {
            ready.close();
            return;
          }
          playInApp(title, ready.fileName(), PlayerOverlay.Source.of(ready.url()), ready, ctx);
        });
      } catch (java.io.InterruptedIOException | InterruptedException ex) {
        if (ts != null) ts.close();
      } catch (Exception ex) {
        if (ts != null) ts.close();
        String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        SwingUtilities.invokeLater(() -> {
          closeDlg.run();
          if (cancelled.get()) return;
          // No peers / metadata timeout: try the next source of the list before reporting the error.
          if (ctx != null && st.infoHash() != null && st.infoHash().equals(playingStreamKey) && playNextStreamAfterFailure()) return;
          showError("Couldn't start the torrent:\n" + msg);
        });
      } catch (LinkageError ex) {
        if (ts != null) ts.close();
        SwingUtilities.invokeLater(() -> {
          closeDlg.run();
          showError("The torrent engine failed to load: " + ex);
        });
      }
    }, "cosmistream-torrent-open");
    worker.setDaemon(true);
    worker.start();
    dlg.setVisible(true); // modal: returns once the worker (or Cancel) disposes it
  }

  // =========================================================================
  // LOCAL FILES & DOWNLOADS
  // =========================================================================

  private static final java.awt.datatransfer.DataFlavor URI_LIST_FLAVOR = uriListFlavor();

  private static java.awt.datatransfer.DataFlavor uriListFlavor() {
    try {
      return new java.awt.datatransfer.DataFlavor("text/uri-list;class=java.lang.String");
    } catch (ClassNotFoundException ex) {
      return null;
    }
  }

  /** Ctrl+O anywhere in the window, and dropping video files / folders onto it. */
  private void installLocalFileInput() {
    JRootPane rp = frame.getRootPane();
    rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(
        KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O, java.awt.event.InputEvent.CTRL_DOWN_MASK), "cosmistream-open-file");
    rp.getActionMap().put("cosmistream-open-file", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { openFileChooser(); }
    });
    frame.setTransferHandler(new TransferHandler() {
      @Override public boolean canImport(TransferSupport support) {
        if (!support.isDrop()) return false;
        boolean ok = support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
            || URI_LIST_FLAVOR != null && support.isDataFlavorSupported(URI_LIST_FLAVOR);
        if (ok && (support.getSourceDropActions() & COPY) != 0) support.setDropAction(COPY);
        return ok;
      }

      @Override public boolean importData(TransferSupport support) {
        if (!canImport(support)) return false;
        List<Path> paths = droppedPaths(support.getTransferable());
        if (paths.isEmpty()) return false;
        SwingUtilities.invokeLater(() -> openLocalPaths(paths, false));
        return true;
      }
    });
  }

  /** Files from a drop: the Java file list when offered, else a text/uri-list (GTK file managers). */
  static List<Path> droppedPaths(java.awt.datatransfer.Transferable t) {
    try {
      if (t.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
        Object data = t.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
        List<java.io.File> files = new ArrayList<>();
        if (data instanceof List<?> l) for (Object o : l) if (o instanceof java.io.File f) files.add(f);
        if (!files.isEmpty()) return LocalMedia.fromFiles(files);
      }
      if (URI_LIST_FLAVOR != null && t.isDataFlavorSupported(URI_LIST_FLAVOR)) {
        return LocalMedia.parseUriList((String) t.getTransferData(URI_LIST_FLAVOR));
      }
    } catch (java.awt.datatransfer.UnsupportedFlavorException | IOException | RuntimeException ignored) {
      // nothing usable was dropped
    }
    return List.of();
  }

  /** Forwards command-line args (e.g. a browser-opened stremio:// link) to an already-running CosmiStream window. */
  private static boolean forwardArgsToRunningInstance(String[] args) {
    Path sock = CONFIG_DIR.resolve("ipc.sock");
    if (!Files.exists(sock)) return false;
    try (java.nio.channels.SocketChannel ch = java.nio.channels.SocketChannel.open(java.net.StandardProtocolFamily.UNIX)) {
      ch.connect(java.net.UnixDomainSocketAddress.of(sock));
      // A frozen first instance must not leave this one hanging invisibly: closing the channel ends the read.
      Thread giveUp = new Thread(() -> {
        try {
          Thread.sleep(5_000);
          ch.close();
        } catch (InterruptedException | IOException ignored) {}
      }, "cosmistream-ipc-timeout");
      giveUp.setDaemon(true);
      giveUp.start();
      StringBuilder payload = new StringBuilder();
      for (String a : args) {
        if (a != null && !a.isBlank()) payload.append(absoluteArg(a).replace('\n', ' ').replace('\r', ' ')).append('\n');
      }
      payload.append('\n');
      java.nio.ByteBuffer buf = java.nio.ByteBuffer.wrap(payload.toString().getBytes(StandardCharsets.UTF_8));
      while (buf.hasRemaining()) ch.write(buf);
      ch.shutdownOutput();
      java.nio.ByteBuffer reply = java.nio.ByteBuffer.allocate(8);
      int n = ch.read(reply);
      return n > 0 && new String(reply.array(), 0, n, StandardCharsets.UTF_8).startsWith("OK");
    } catch (IOException | UnsupportedOperationException ignored) {
      return false;
    }
  }

  /** A relative file path made absolute: the running instance has another working folder. */
  private static String absoluteArg(String a) {
    try {
      Path p = Paths.get(a);
      return !p.isAbsolute() && Files.exists(p) ? p.toAbsolutePath().toString() : a;
    } catch (java.nio.file.InvalidPathException ex) {
      return a; // a link
    }
  }

  /** Listens on a per-user Unix socket so stremio:// links & "Open with" reuse the open window. */
  private void startIpcServer() {
    Path sock = CONFIG_DIR.resolve("ipc.sock");
    Thread server = new Thread(() -> {
      try {
        Files.createDirectories(CONFIG_DIR);
        Files.deleteIfExists(sock);
        java.nio.channels.ServerSocketChannel srv = java.nio.channels.ServerSocketChannel.open(java.net.StandardProtocolFamily.UNIX);
        srv.bind(java.net.UnixDomainSocketAddress.of(sock));
        ipcServer = srv;
        try {
          Files.setPosixFilePermissions(sock, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {}
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
          if (!srv.isOpen()) return; // already handed over to a relaunched app, whose socket this must not delete
          try { srv.close(); } catch (IOException ignored) {}
          try { Files.deleteIfExists(sock); } catch (IOException ignored) {}
        }, "cosmistream-ipc-cleanup"));
        while (srv.isOpen()) {
          try (java.nio.channels.SocketChannel client = srv.accept()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocate(4096);
            int n;
            while ((n = client.read(buf)) > 0) {
              out.write(buf.array(), 0, n);
              buf.clear();
              if (out.size() > 65536) break;
            }
            List<String> incoming = new ArrayList<>();
            for (String line : out.toString(StandardCharsets.UTF_8).split("\n")) {
              if (!line.isBlank()) incoming.add(line.trim());
            }
            client.write(java.nio.ByteBuffer.wrap("OK\n".getBytes(StandardCharsets.UTF_8)));
            { // a start without arguments only brings the window forward
              SwingUtilities.invokeLater(() -> {
                if ((frame.getExtendedState() & Frame.ICONIFIED) != 0) {
                  frame.setExtendedState(frame.getExtendedState() & ~Frame.ICONIFIED);
                }
                frame.toFront();
                frame.requestFocus();
                handleLaunchArgs(incoming);
              });
            }
          } catch (IOException ignored) {}
        }
      } catch (IOException | UnsupportedOperationException ignored) {}
    }, "cosmistream-ipc-server");
    server.setDaemon(true);
    server.start();
  }

  /** Files and folders named on the command line (local paths or file:// URIs; links go through the paste handler). */
  /** cosmistream://anilist#access_token=… or cosmistream://mal?code=… from the browser (or pasted). */
  void finishAnimeSignIn(String link) {
    Trackers.IO.execute(() -> {
      String msg;
      boolean ok;
      try {
        msg = anime.handleCallback(link);
        ok = true;
      } catch (IOException e) {
        msg = e.getMessage();
        ok = false;
      }
      String m = msg;
      boolean good = ok;
      SwingUtilities.invokeLater(() -> {
        trackersChanged();
        if (good) {
          if (frame != null) { frame.toFront(); frame.requestFocus(); }
          Dialogs.message(frame, Dialogs.Kind.INFO, null, m);
        } else {
          showError(m);
        }
      });
    });
  }

  private void handleLaunchArgs() {
    handleLaunchArgs(launchArgs);
  }

  private void handleLaunchArgs(List<String> args) {
    List<Path> paths = new ArrayList<>();
    List<String> links = new ArrayList<>();
    for (String a : args) {
      if (a == null || a.isBlank() || a.startsWith("-")) continue;
      if (AnimeTracking.isCallback(a)) {
        finishAnimeSignIn(a);
        continue;
      }
      String l = a.toLowerCase(Locale.ROOT);
      if (l.startsWith("magnet:?") || l.startsWith("http://") || l.startsWith("https://") || l.startsWith("stremio://")
          || l.startsWith("cloudstreamrepo://")) {
        links.add(a);
      } else if (LocalMedia.looksLikeLocal(a)) {
        Path p = LocalMedia.toPath(a);
        if (p != null) paths.add(p);
      } else {
        try {
          paths.add(Paths.get(a).toAbsolutePath().normalize());
        } catch (java.nio.file.InvalidPathException ignored) {}
      }
    }
    if (!links.isEmpty() && paths.isEmpty()) {
      pendingLink = links.get(0);
      SwingUtilities.invokeLater(this::openPendingLaunchFiles);
    }
    if (paths.isEmpty()) return;
    Thread t = new Thread(() -> {
      List<Path> files = LocalMedia.expand(paths, true);
      SwingUtilities.invokeLater(() -> {
        if (files.isEmpty()) {
          showError("Nothing to play in:\n" + paths.get(0));
          return;
        }
        pendingOpen = files;
        openPendingLaunchFiles();
      });
    }, "cosmistream-launch-files");
    t.setDaemon(true);
    t.start();
  }

  /** Plays the command-line files once the main shell (not the profile gate) is showing. */
  private void openPendingLaunchFiles() {
    if (pageMap.isEmpty()) return;
    // Files and magnets take over from what is playing, like a dropped file. A link that opens a page would do so
    // unseen behind the player, so it waits for playback to end.
    if (pendingLink != null && (activePlayer == null || pendingLink.regionMatches(true, 0, "magnet:", 0, 7))) {
      String link = pendingLink;
      pendingLink = null;
      if (!openPastedLink(link)) applySearch(link);
      return;
    }
    if (pendingOpen == null) return;
    List<Path> files = pendingOpen;
    pendingOpen = null;
    playLocalFiles(files, 0, true);
  }

  /** Plays dropped / pasted / chosen files; folders become a playlist of their videos. IO runs in the background. */
  void openLocalPaths(List<Path> paths, boolean keepNonVideo) {
    Thread t = new Thread(() -> {
      List<Path> files = LocalMedia.expand(paths, keepNonVideo);
      SwingUtilities.invokeLater(() -> {
        if (files.isEmpty()) {
          showError(paths.size() == 1 && !java.nio.file.Files.exists(paths.get(0))
              ? "File not found:\n" + paths.get(0)
              : "No video files found (supported: " + String.join(", ", LocalMedia.EXTENSIONS) + ").");
          return;
        }
        if (pageMap.isEmpty()) { // still on the profile gate
          pendingOpen = files;
          return;
        }
        playLocalFiles(files, 0, true);
      });
    }, "cosmistream-open-local");
    t.setDaemon(true);
    t.start();
  }

  /** "Open file..." dialog (videos and FLAC filter + All files); multiple files play as a playlist. */
  void openFileChooser() {
    String last = prefs.getProperty("local.lastDir", "");
    Path start = !last.isBlank() ? Paths.get(last) : downloadFolder().getParent();
    List<Path> paths = FilePicker.openFiles(frame, "Open file", start,
        "Video and FLAC files", LocalMedia.EXTENSIONS.toArray(new String[0]));
    if (paths.isEmpty()) return;
    Path dir = paths.get(0).getParent();
    if (dir != null) {
      prefs.setProperty("local.lastDir", dir.toAbsolutePath().toString());
      savePrefs();
    }
    List<Path> sorted = new ArrayList<>(paths);
    sorted.sort(LocalMedia.NATURAL);
    openLocalPaths(sorted, true);
  }

  /** Plays one local file; {@code resume} starts where the profile left off. */
  void playLocalFile(Path file, String title, boolean resume) {
    playLocalFiles(List.of(file), 0, resume, title);
  }

  void playLocalFiles(List<Path> files, int index, boolean resume) {
    playLocalFiles(files, index, resume, null);
  }

  private void playLocalFiles(List<Path> files, int index, boolean resume, String titleOverride) {
    if (files.isEmpty() || index < 0 || index >= files.size()) return;
    Path p = files.get(index).toAbsolutePath().normalize();
    String path = p.toString();
    Downloads.Item dl = downloads.byPath(path);
    String title = titleOverride != null ? titleOverride
        : dl != null && dl.title != null ? dl.title + (dl.episode != null ? " " + dl.episode : "") : LocalMedia.displayTitle(p);
    LocalMedia.Entry e = localMedia.entry(profile, path);
    double start = 0;
    if (resume && e != null && e.position() > 5 && (e.duration() <= 0 || e.position() < e.duration() * 0.95)) start = e.position();
    Path parent = p.getParent();
    String sub = (files.size() > 1 ? (index + 1) + " of " + files.size() + "  \u00B7  " : "")
        + (dl != null ? "Downloaded" : "Local file") + (parent != null && parent.getFileName() != null ? "  \u00B7  " + parent.getFileName() : "");
    PlayerOverlay.Source src = new PlayerOverlay.Source(path, Map.of(), List.of(), start, "Local file");
    playingIsDv = isDolbyVisionOrHdr10Plus(p.getFileName() == null ? path : p.getFileName().toString());
    playingIsDv = playingIsDv && Boolean.parseBoolean(prefs.getProperty("player.dvMode", "true"));
    playingDvUMedia = false;
    playInApp(title, sub, src, null, localContext(files, index, path, title));
  }

  /**
   * Player context for local files: remembers the file in Local files, saves the resume position (every progress
   * report, so a closed window keeps it too) and offers the next file of a dropped folder as Up next.
   */
  private PlayerOverlay.Context localContext(List<Path> files, int index, String path, String title) {
    String prof = profile;
    double[] last = {0};
    PlayerOverlay.Media media = localMediaInfo(path, title);
    return new PlayerOverlay.Context() {
      @Override public PlayerOverlay.Media media() { return media; }
      @Override public void onLoaded(PlayerOverlay.Source src) { localMedia.touch(prof, path, title); }
      @Override public void onProgress(double positionSec, boolean paused, String event) {
        last[0] = positionSec;
        if (positionSec > 5) localMedia.savePosition(prof, path, title, positionSec, 0, false);
      }
      @Override public void onLoadFailed(PlayerOverlay.Source failed, String error, double positionSec,
                                         java.util.function.Consumer<PlayerOverlay.Source> next) { next.accept(null); }
      @Override public List<String> qualities() { return List.of(); }
      @Override public String currentQuality() { return ""; }
      @Override public void onQuality(String quality, double positionSec, PlayerOverlay.TrackRef audio,
                                      PlayerOverlay.TrackRef subtitle, java.util.function.Consumer<PlayerOverlay.Source> next) {
        next.accept(null);
      }
      @Override public void upNext(java.util.function.Consumer<PlayerOverlay.UpNext> answer) {
        if (index + 1 >= files.size()) {
          answer.accept(null);
          return;
        }
        Path n = files.get(index + 1);
        answer.accept(new PlayerOverlay.UpNext(LocalMedia.displayTitle(n), "Next in folder  \u00B7  " + (index + 2) + " of " + files.size(),
            () -> playLocalFiles(files, index + 1, true)));
      }
      @Override public void onStop(double positionSec, double durationSec, boolean ended) {
        double pos = positionSec > 0 ? positionSec : last[0];
        boolean finished = ended || (durationSec > 0 && pos / durationSec > 0.95);
        if (pos > 5 || finished) localMedia.savePosition(prof, path, title, pos, durationSec, finished);
        SwingUtilities.invokeLater(() -> {
          // A finished download of a known title counts as watched, like a finished stream.
          if (finished && media != null && media.imdbId() != null) {
            boolean ep = media.season() != null && media.episode() != null && media.season() > 0;
            setWatched(ep ? media.imdbId() + ":" + media.season() + ":" + media.episode() : media.imdbId(), true, !traktOn("scrobble"));
          }
          refreshPages("Home");
          if ("Downloaded".equals(libraryTypeFilter)) refreshPages("Library");
        });
      }
    };
  }

  /**
   * Scrobble / subtitle identity of a local file: downloads remember their IMDb id and episode ("S1 E2"); other
   * files have none (subtitle add-ons need an IMDb id), so they only get Trakt-less playback.
   */
  private PlayerOverlay.Media localMediaInfo(String path, String title) {
    Downloads.Item dl = downloads.byPath(path);
    if (dl == null || dl.mediaId == null || !dl.mediaId.matches("tt\\d+")) return null;
    Path file = Paths.get(path);
    String name = file.getFileName() == null ? null : file.getFileName().toString();
    java.util.regex.Matcher m = dl.episode == null ? null
        : java.util.regex.Pattern.compile("S(\\d+)\\s*E(\\d+)", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(dl.episode);
    if (m != null && m.find()) {
      return new PlayerOverlay.Media("episode", dl.mediaId, Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
          null, title, file, name);
    }
    return new PlayerOverlay.Media("movie", dl.mediaId, null, null, null, title, file, name);
  }

  void playDownloaded(Downloads.Item it) {
    if (it.path == null) return;
    playLocalFile(Paths.get(it.path), it.title + (it.episode != null ? " " + it.episode : ""), true);
  }

  /** Streams a torrent download from its partial data (the download keeps running when playback stops). */
  void playWhileDownloading(Downloads.Item it) {
    String title = it.title + (it.episode != null ? " " + it.episode : "");
    Thread t = new Thread(() -> {
      try {
        TorrentStreamer.Stream s = downloads.streamWhileDownloading(it);
        SwingUtilities.invokeLater(() -> playInApp(title, "Playing while downloading  \u00B7  " + it.fileName,
            PlayerOverlay.Source.of(s.url()), s,
            it.path != null ? localContext(List.of(Paths.get(it.path)), 0, it.path, title) : null));
      } catch (IOException | RuntimeException ex) {
        String msg = ex.getMessage() != null ? ex.getMessage() : ex.toString();
        SwingUtilities.invokeLater(() -> showError("Couldn't play the download:\n" + msg));
      }
    }, "cosmistream-play-download");
    t.setDaemon(true);
    t.start();
  }

  /** The download folder: the one chosen in Settings, else XDG videos dir / ~/Videos + "CosmiStream". */
  Path downloadFolder() {
    String custom = prefs.getProperty("download.folder", "");
    if (!custom.isBlank()) {
      try {
        return Paths.get(custom).toAbsolutePath().normalize();
      } catch (java.nio.file.InvalidPathException ignored) {}
    }
    return defaultDownloadFolder;
  }

  private Map<String, String> downloadHeaders(Downloads.Item it) throws IOException {
    if (it.kind != Downloads.Kind.JELLYFIN) return Map.of();
    return jellyfin.downloadHeaders(it.url);
  }

  /** Adds a Details-page stream to Downloads; true when it is (now or already) in the list. */
  private boolean downloadStream(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode,
                                 MediaCatalog.StreamSource src, StremioAddons.Stream raw) {
    String ep = episode != null ? shortCode(episode.code()) : null;
    if ("YouTube".equals(src.provider()) && raw == null) {
      String ytId = YouTube.videoIdOf(src.url());
      if (ytId == null) {
        youtube.offerInstall(null);
      } else {
        youtube.openDownloadDialog(new YouTube.VideoItem(ytId, src.title(), null, null, null, -1, -1, null, false), item.id(), ep);
      }
      return false;
    }
    String source = src.provider() + (src.quality() != null && !src.quality().isBlank() ? " \u00B7 " + src.quality() : "");
    int before = downloads.items().size();
    try {
      Downloads.Item it = raw != null && raw.isTorrent()
          ? downloads.addTorrent(item.title(), ep, source, item.id(), raw.infoHash(), raw.sources(), raw.fileIdx())
          : downloads.addHttp(item.title(), ep, source, item.id(), src.url());
      boolean added = downloads.items().size() > before;
      toast(added ? "Downloading " + item.title() + (ep != null ? " " + ep : "") : "Already in Downloads (" + it.state.label.toLowerCase(Locale.ROOT) + ")",
          "View", () -> navigateTo("Downloads"));
      return true;
    } catch (IllegalArgumentException | IllegalStateException ex) {
      showError(ex.getMessage());
      return false;
    }
  }

  /** "Download video" in the player: adds what is playing to Downloads; the answer is shown over the video. */
  private String downloadPlaying(PlayerOverlay.DownloadRequest r) {
    if (r.context() instanceof JellyfinPlayback jp) {
      jellyfin.download(jp.item());
      return null; // says so itself
    }
    if (r.context() instanceof YouTubePlayback yp) {
      youtube.openDownloadDialog(yp.item(), null, null);
      return null;
    }
    PlayerOverlay.Media m = r.media();
    String title = m != null && m.title() != null && !m.title().isBlank() ? m.title() : r.title();
    String ep = m != null && m.isEpisode() && m.season() != null && m.episode() != null ? "S" + m.season() + " E" + m.episode() : null;
    String mediaId = m == null ? null : m.imdbId();
    int before = downloads.items().size();
    try {
      if (r.torrent() != null) {
        if (r.torrent().fromDownload()) return "Already in Downloads";
        List<String> trackers = new ArrayList<>();
        for (String t : TorrentStreamer.trackersOf(r.torrent().magnetUri())) trackers.add("tracker:" + t);
        Downloads.Item it = downloads.addTorrent(title, ep, r.source(), mediaId, r.torrent().infoHash(), trackers,
            r.torrent().fileIndex(), false);
        if (downloads.items().size() == before) return "Already in Downloads";
        r.waiting().accept(it);
        return "Added to Downloads: starts when you close the player";
      }
      Downloads.Item it = downloads.addHttp(title, ep, r.source(), mediaId, r.url(), r.headers());
      if (KodiRuntime.isLocalAddress(r.url()) && KodiRuntime.keepProxyWhile(() -> it.state.active() && downloads.items().contains(it))) {
        r.keepProxy().run();
      }
      return downloads.items().size() > before ? "Added to Downloads" : "Already in Downloads";
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return ex.getMessage();
    }
  }

  /** Jellyfin movie / episode download (called by {@link JellyfinUi}). */
  void downloadJellyfin(String title, String episode, String jellyfinId, String url) {
    int before = downloads.items().size();
    try {
      Downloads.Item it = downloads.addJellyfin(title, episode, jellyfinId, url);
      boolean added = downloads.items().size() > before;
      toast(added ? "Downloading " + title + (episode != null ? " " + episode : "") : "Already in Downloads (" + it.state.label.toLowerCase(Locale.ROOT) + ")",
          "View", () -> navigateTo("Downloads"));
    } catch (IllegalArgumentException ex) {
      showError(ex.getMessage());
    }
  }

  /** Download list changed (EDT): refresh the Downloads page if it shows, Home / Library when a download finished. */
  private void downloadsChanged() {
    updateRailBadges();
    if (pageMap.isEmpty()) return;
    int completed = downloads.completed().size();
    boolean finishedChanged = completed != lastCompletedDownloads;
    lastCompletedDownloads = completed;
    if (pageVisible("Downloads")) refreshDownloadsPage();
    if (finishedChanged) {
      refreshHomeIfShowing();
      if ("Downloaded".equals(libraryTypeFilter)) {
        if (pageVisible("Library")) navigateTo("Library");
        else refreshPages("Library");
      }
    }
  }

  private boolean pageVisible(String name) {
    return name.equals(activePage) && detailsItemId == null && !customPage && activePlayer == null;
  }

  void refreshDownloadsPage() {
    putPage(downloadsUi.page(), "Downloads");
    if (pageVisible("Downloads")) {
      pageCards.show(pageHost, "Downloads");
      pageHost.revalidate();
      pageHost.repaint();
    }
  }

  void openDownloadSettings() {
    activeSettingsSection = "Downloads";
    putPage(buildSettingsPage(), "Settings");
    navigateTo("Settings");
  }

  /** Paints a catalog title's artwork (real or procedural); false when the id is unknown. */
  boolean paintTitleArt(Graphics2D g, String id, int w, int h) {
    Cinemeta.Meta meta = MediaCatalog.META.get(id);
    MediaCatalog.MediaCard card = meta != null ? meta.card() : MediaCatalog.byId(id);
    if (card == null) return false;
    paintArt(g, card, 0, 0, w, h, true);
    return true;
  }

  private JComponent activeToast;

  /** Small rounded notice at the bottom of the window with an optional action; hides after a few seconds. */
  void toast(String message, String actionLabel, Runnable action) {
    JLayeredPane lp = frame.getLayeredPane();
    if (activeToast != null) lp.remove(activeToast);
    Theme.RoundedPanel t = new Theme.RoundedPanel(18, Theme.alpha(Theme.SURFACE_ALT, 245), Theme.alpha(Theme.SURFACE_ALT, 245),
        Theme.alpha(Theme.TEXT, 30));
    t.setLayout(new BorderLayout(16, 0));
    t.setBorder(Theme.pad(12, 18, 12, 12));
    JLabel l = new JLabel(Theme.plain(message));
    l.setIcon(Theme.icon(Theme.Icon.DOWNLOAD, 18, Theme.GOLD));
    l.setIconTextGap(10);
    l.setFont(Theme.font(Font.BOLD, 14f));
    l.setForeground(Theme.TEXT);
    t.add(l, BorderLayout.CENTER);
    javax.swing.Timer hide = new javax.swing.Timer(4500, null);
    if (actionLabel != null && action != null) {
      Theme.PillButton b = new Theme.PillButton(actionLabel, Theme.PillButton.Style.PRIMARY_GOLD).compact();
      b.addActionListener(e -> {
        hide.stop();
        lp.remove(t);
        lp.repaint();
        action.run();
      });
      t.add(b, BorderLayout.EAST);
    }
    Dimension ps = t.getPreferredSize();
    int w = Math.min(ps.width, lp.getWidth() - 40);
    t.setBounds((lp.getWidth() - w) / 2, lp.getHeight() - ps.height - 34, w, ps.height);
    lp.add(t, JLayeredPane.POPUP_LAYER);
    activeToast = t;
    lp.revalidate();
    lp.repaint();
    hide.setRepeats(false);
    hide.addActionListener(e -> {
      lp.remove(t);
      if (activeToast == t) activeToast = null;
      lp.repaint();
    });
    hide.start();
  }

  private void populateDownloadSettings(JPanel pane) {
    settingsPageHeader(pane, "Downloads", "Where offline copies go, torrent seeding and local files");

    Theme.RoundedPanel storage = settingsCard(pane, "Storage");
    JLabel folderLbl = new JLabel(downloadFolder().toString());
    folderLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    folderLbl.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton change = new Theme.PillButton("Change\u2026", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.FOLDER);
    change.addActionListener(e -> {
      Path start = Files.isDirectory(downloadFolder()) ? downloadFolder() : downloadFolder().getParent();
      Path picked = FilePicker.chooseDirectory(frame, "Choose the download folder", start, "Use this folder");
      if (picked == null) return;
      Path chosen = picked.toAbsolutePath().normalize();
      if (chosen.startsWith(TorrentStreamer.cacheRoot()) || chosen.startsWith(CONFIG_DIR)) {
        showError("Please choose a folder outside CosmiStream's cache and settings folders\n(the streaming cache is cleared on exit).");
        return;
      }
      prefs.setProperty("download.folder", chosen.toString());
      savePrefs();
      folderLbl.setText(chosen.toString());
    });
    Theme.PillButton reset = new Theme.PillButton("Default", Theme.PillButton.Style.OUTLINE).compact();
    reset.setToolTipText(defaultDownloadFolder.toString());
    reset.addActionListener(e -> {
      prefs.remove("download.folder");
      savePrefs();
      folderLbl.setText(downloadFolder().toString());
    });
    Theme.PillButton open = new Theme.PillButton("Open", Theme.PillButton.Style.OUTLINE).compact();
    open.addActionListener(e -> DownloadsUi.openFolder(downloadFolder()));
    JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    btns.setOpaque(false);
    btns.add(open);
    btns.add(reset);
    btns.add(change);
    addRow(storage, settingsRow("Download Folder", folderLbl, btns));
    addRow(storage, settingsRow("Parallel Downloads", "Direct (HTTP) downloads run " + Downloads.MAX_HTTP
        + " at a time; the rest wait in the queue and unfinished ones resume when CosmiStream starts",
        Theme.badge(String.valueOf(Downloads.MAX_HTTP), Theme.alpha(Theme.GOLD, 40), Theme.GOLD)));

    Theme.RoundedPanel torrents = settingsCard(pane, "Torrents");
    addRow(torrents, settingsRow("Seed After Download", "Keep sharing finished torrent downloads until CosmiStream quits",
        new Theme.ToggleSwitch(Boolean.parseBoolean(prefs.getProperty("download.seed", "false")), on -> {
          prefs.setProperty("download.seed", Boolean.toString(on));
          savePrefs();
          if (!on) downloads.stopSeeding();
        })));

    Theme.RoundedPanel localCard = settingsCard(pane, "Local Files");
    Theme.PillButton clear = new Theme.PillButton("Clear", Theme.PillButton.Style.OUTLINE).compact();
    clear.addActionListener(e -> {
      for (LocalMedia.Entry en : localMedia.recent(profile)) localMedia.remove(profile, en.path(), false);
      putPage(buildHomePage(), "Home");
      toast("Local files history cleared for " + profile, null, null);
    });
    addRow(localCard, settingsRow("Recently Opened Files", "Forget the Local files row and resume positions of " + profile
        + " (files stay on disk)", clear));
    Theme.PillButton openNow = new Theme.PillButton("Open file\u2026", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.FILE_VIDEO);
    openNow.addActionListener(e -> openFileChooser());
    addRow(localCard, settingsRow("Play a Local File", "MKV, MP4, WebM, AVI, MOV and more; subtitles next to the video load automatically. "
        + "Also: Ctrl+O, drag & drop, or paste a path", openNow));
  }

  private JComponent catalogBanner() {
    Theme.RoundedPanel banner = new Theme.RoundedPanel(16, Theme.alpha(Theme.TEXT, 18));
    banner.setLayout(new BorderLayout(14, 0));
    banner.setBorder(Theme.pad(12, 18, 12, 14));
    JLabel msg = new JLabel(Theme.plain(catalogStatus));
    msg.setFont(Theme.font(Font.BOLD, 13f));
    msg.setForeground(catalogLoading ? Theme.TEXT_MUTED : Theme.DANGER);
    banner.add(msg, BorderLayout.CENTER);
    if (!catalogLoading) {
      Theme.PillButton retry = new Theme.PillButton("Retry", Theme.PillButton.Style.OUTLINE).compact();
      retry.addActionListener(e -> loadCatalog());
      banner.add(retry, BorderLayout.EAST);
    }
    JPanel wrap = new JPanel(new BorderLayout());
    wrap.setOpaque(false);
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrap.setBorder(Theme.pad(18, SIDE_PAD, 8, SIDE_PAD));
    wrap.add(banner, BorderLayout.CENTER);
    wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(84)));
    return wrap;
  }

  private JComponent buildWatchTogetherPage() {
    Theme.ScrollColumn pane = new Theme.ScrollColumn();
    pane.setBorder(Theme.pad(TOP_INSET + 8, SIDE_PAD, 40, SIDE_PAD));

    settingsPageHeader(pane, "Watch Together",
        "Watch movies, series and Live TV in sync with friends on GNU/Linux, Android and Android TV (Syncplay protocol)");

    boolean armed = Boolean.parseBoolean(prefs.getProperty("wt.autojoin", "false"));
    String curServer = prefs.getProperty("wt.server", "syncplay.pl:8999");
    String curRoom = prefs.getProperty("wt.room", "");
    if (curRoom.isBlank()) curRoom = "cosmi-" + (1000 + new java.util.Random().nextInt(9000));
    String curUser = prefs.getProperty("wt.user", profile != null && !profile.isBlank()
        ? profile : System.getProperty("user.name", "CosmiStream"));
    String curPass = prefs.getProperty("wt.pass", "");

    Theme.RoundedPanel statusCard = settingsCard(pane, "Session Status");
    JComponent statusBadge = armed
        ? Theme.badge("\u25CF  Auto-join armed  \u00B7  " + curRoom, new Color(34, 197, 94, 48), new Color(74, 222, 128))
        : Theme.badge("Not armed", Theme.alpha(Theme.TEXT, 26), Theme.TEXT_MUTED);
    final String shareServer = curServer;
    final String shareRoom = curRoom;
    Theme.PillButton copyInviteBtn = new Theme.PillButton("Copy Invite", Theme.PillButton.Style.OUTLINE).compact();
    copyInviteBtn.addActionListener(e -> {
      String txt = "CosmiStream Watch Together (Syncplay)\nServer: " + shareServer + "\nRoom: " + shareRoom;
      Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(txt), null);
      toast("Copied room invite (" + shareRoom + ")", null, null);
    });
    JPanel statusRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    statusRight.setOpaque(false);
    statusRight.add(statusBadge);
    statusRight.add(copyInviteBtn);
    addRow(statusCard, settingsRow(
        armed ? "Ready to sync on next playback" : "Configure a room below",
        armed
            ? "Any movie, episode or Live TV stream you start will automatically join " + curRoom + " on " + curServer
            : "You can also open Watch Together directly from the player HUD at any time",
        statusRight));

    Theme.RoundedPanel roomCard = settingsCard(pane, "Syncplay Room");
    JTextField serverIn = wtFormField(curServer, 260);
    JTextField roomIn = wtFormField(curRoom, 200);
    JTextField userIn = wtFormField(curUser, 260);
    JPasswordField passIn = new JPasswordField(curPass);
    passIn.setBackground(Theme.BG);
    passIn.setForeground(Theme.TEXT);
    passIn.setCaretColor(Theme.GOLD);
    passIn.setFont(Theme.font(Font.PLAIN, 13.5f));
    passIn.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER, 1), Theme.pad(7, 10, 7, 10)));
    passIn.setPreferredSize(Theme.dim(260, 36));

    Theme.PillButton randBtn = new Theme.PillButton("Random", Theme.PillButton.Style.OUTLINE).compact();
    randBtn.addActionListener(e -> roomIn.setText("cosmi-" + (1000 + new java.util.Random().nextInt(9000))));
    Theme.PillButton copyRoomBtn = new Theme.PillButton("Copy", Theme.PillButton.Style.OUTLINE).compact();
    copyRoomBtn.addActionListener(e -> {
      String rm = roomIn.getText().trim();
      if (!rm.isEmpty()) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(rm), null);
        toast("Copied room name: " + rm, null, null);
      }
    });
    JPanel roomControl = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    roomControl.setOpaque(false);
    roomControl.add(roomIn);
    roomControl.add(randBtn);
    roomControl.add(copyRoomBtn);

    addRow(roomCard, settingsRow("Syncplay Server", "Public server (syncplay.pl:8999) or your own self-hosted Syncplay instance", serverIn));
    addRow(roomCard, settingsRow("Room Name", "Everyone in the same room stays synced across PC, Android and Android TV", roomControl));
    addRow(roomCard, settingsRow("Display Name", "Shown to other members in the room and in chat notices", userIn));
    addRow(roomCard, settingsRow("Server Password", "Optional — leave blank for syncplay.pl", passIn));
    addRow(roomCard, settingsRow("Hide What I'm Watching",
        "Send a generic name instead of the title to the Syncplay server and room members",
        prefToggle("wt.hideTitle", "false")));

    Theme.PillButton armBtn = new Theme.PillButton(
        armed ? "Update Armed Room" : "Arm Auto-Join for Next Play",
        Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.USERS);
    armBtn.addActionListener(e -> {
      String srv = serverIn.getText().trim();
      String rm = roomIn.getText().trim();
      String usr = userIn.getText().trim();
      String pw = new String(passIn.getPassword());
      if (srv.isEmpty() || rm.isEmpty() || usr.isEmpty()) {
        toast("Server, room name and display name are required", null, null);
        return;
      }
      prefs.setProperty("wt.server", srv);
      prefs.setProperty("wt.room", rm);
      prefs.setProperty("wt.user", usr);
      if (pw.isEmpty()) prefs.remove("wt.pass"); else prefs.setProperty("wt.pass", pw);
      prefs.setProperty("wt.autojoin", "true");
      savePrefs();
      putPage(buildWatchTogetherPage(), "Watch Together");
      toast("Watch Together armed for " + rm + " — start playing any title to connect", null, null);
    });
    JPanel actionWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    actionWrap.setOpaque(false);
    if (armed) {
      Theme.PillButton disarmBtn = new Theme.PillButton("Disarm", Theme.PillButton.Style.OUTLINE).compact();
      disarmBtn.addActionListener(e -> {
        prefs.setProperty("wt.autojoin", "false");
        savePrefs();
        putPage(buildWatchTogetherPage(), "Watch Together");
        toast("Watch Together auto-join disarmed", null, null);
      });
      actionWrap.add(disarmBtn);
    }
    actionWrap.add(armBtn);
    addRow(roomCard, settingsRow("Auto-Join on Play", "Automatically connect to this room whenever you start a video", actionWrap));

    Theme.RoundedPanel howCard = settingsCard(pane, "How It Works");
    addRow(howCard, settingsRow("1. Pick & share a room", "Use the same Syncplay server and room name with your friends on Desktop, Android, or Android TV", new JLabel()));
    addRow(howCard, settingsRow("2. Arm auto-join or join in-player", "Arm the room here before hitting Play, or click Watch Together in the player top-right HUD", new JLabel()));
    addRow(howCard, settingsRow("3. Stay in sync", "Play, pause, seek and quick room chat stay synced automatically for everyone in the room", new JLabel()));

    return Theme.modernScroll(pane, false);
  }

  private static JTextField wtFormField(String value, int width) {
    JTextField f = new JTextField(value);
    f.setBackground(Theme.BG);
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 13.5f));
    f.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER, 1), Theme.pad(7, 10, 7, 10)));
    f.setPreferredSize(new Dimension(width, Theme.s(36)));
    return f;
  }

  void showError(String message) {
    Dialogs.message(frame, Dialogs.Kind.ERROR, null, Theme.plain(message));
  }
}
