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

  private static final Color[] AVATAR_PALETTE = {
      new Color(62, 96, 178),
      new Color(172, 114, 46),
      new Color(48, 138, 108),
      new Color(142, 66, 134),
      new Color(184, 62, 74)
  };

  private final JFrame frame = new JFrame("CosmiStream");
  private final CardLayout pageCards = new CardLayout();
  private final JPanel pageHost = new JPanel(pageCards);
  private final Map<String, Theme.RailButton> railButtons = new LinkedHashMap<>();
  private final Map<String, Theme.ChipButton> topNavButtons = new LinkedHashMap<>();
  private final Map<String, Component> pageMap = new LinkedHashMap<>();

  private final Image appIcon = loadImage("/app/cosmistream/icon.png");
  private final Image appIconLight = loadImage("/app/cosmistream/icon-light.png");
  private final Image appLogo = loadImage("/app/cosmistream/logo.png");
  private final Image appLogoLight = loadImage("/app/cosmistream/logo-light.png");
  private final Properties prefs = loadPrefs();
  private final Set<String> libraryIds = loadLibrary();
  private final Set<String> watchedIds = new LinkedHashSet<>(List.of("tt2285752"));
  private final List<MediaCatalog.AddonItem> addons = new ArrayList<>(MediaCatalog.DEFAULT_ADDONS);
  /** Real Stremio add-ons installed from manifest URLs (persisted in addons.txt + cached manifests). */
  private final List<StremioAddons.Addon> stremioAddons = new ArrayList<>(StremioAddons.loadInstalled(CONFIG_DIR));
  /** Bumped every time a Details page builds its stream list; late add-on results for an older page are dropped. */
  private int streamsGen = 0;
  private static boolean torrentShutdownHookInstalled;
  private final List<MediaCatalog.IptvItem> iptvChannels = new ArrayList<>(MediaCatalog.SAMPLE_IPTV);
  private final List<MediaCatalog.WebSourceItem> webSources = loadWebSources();

  private String profile = "Default";
  private boolean manageProfilesMode = false;
  private String activePage = "Home";
  private String searchQuery = "";
  private String discoverFilter = "All";      // genre filter
  private String discoverType = "All";        // All | Movies | Series
  private String discoverSort = "Recent";
  private boolean discoverHideWatched = false;
  private String libraryTypeFilter = "All";
  private String librarySort = "Recent";
  private boolean libraryHideWatched = false;
  private String addonTab = "Installed";
  private String addonSearch = "";
  private String addonTypeFilter = "All";
  private String activeSettingsSection = "Profiles";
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

  public static void main(String[] args) {
    System.setProperty("awt.useSystemAAFontSettings", "on");
    System.setProperty("swing.aatext", "true");
    SwingUtilities.invokeLater(() -> {
      Theme.applyGlobalDefaults();
      new CosmiStream().start();
    });
  }

  private static Path resolveConfigDir() {
    String xdg = System.getenv("XDG_CONFIG_HOME");
    Path base = (xdg != null && !xdg.isBlank())
        ? Paths.get(xdg)
        : Paths.get(System.getProperty("user.home"), ".config");
    return base.resolve("cosmistream");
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
    p.setProperty("ui.navLayout", "Side Rail");
    p.setProperty("meta.movieProvider", "TMDB");
    p.setProperty("meta.seriesProvider", "TMDB");
    p.setProperty("meta.animeProvider", "AniList");
    p.setProperty("meta.language", "en-US");
    p.setProperty("meta.artworkProvider", "Match Primary");
    p.setProperty("meta.artworkFallback", "true");
    p.setProperty("meta.tmdbEnrich", "true");
    p.setProperty("meta.mdblistRatings", "true");
    p.setProperty("meta.episodeRatings", "true");
    if (Files.exists(PLAYBACK_PREFS_FILE)) {
      try (InputStream in = Files.newInputStream(PLAYBACK_PREFS_FILE)) {
        p.load(in);
      } catch (IOException ex) {
        System.err.println("Failed to load preferences: " + ex.getMessage());
      }
    }
    return p;
  }

  private void savePrefs() {
    try {
      Files.createDirectories(CONFIG_DIR);
      try (OutputStream out = Files.newOutputStream(PLAYBACK_PREFS_FILE)) {
        prefs.store(out, "CosmiStream settings");
      }
    } catch (IOException ex) {
      showError("Could not save settings:\n" + ex.getMessage());
    }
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

  private void saveLibrary() {
    try {
      Files.createDirectories(CONFIG_DIR);
      Files.write(LIBRARY_FILE, libraryIds, StandardCharsets.UTF_8);
    } catch (IOException ignored) {}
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
      Files.write(WEB_SOURCES_FILE, lines, StandardCharsets.UTF_8);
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
    Theme.loadCustomThemes(THEMES_DIR);
    String savedTheme = prefs.getProperty("ui.theme", Theme.DEFAULT_ID);
    if (!Theme.migrateId(savedTheme).equals(savedTheme)) {
      prefs.setProperty("ui.theme", Theme.migrateId(savedTheme));
      savePrefs();
    }
    Theme.selectById(prefs.getProperty("ui.theme", Theme.DEFAULT_ID));
    frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
    if (appIcon != null) frame.setIconImage(appIcon);
    frame.getContentPane().setBackground(Theme.BG);
    frame.setMinimumSize(new Dimension(1120, 720));
    frame.setSize(1380, 860);
    frame.setLocationRelativeTo(null);
    chooseProfile();
    frame.setVisible(true);

    if (Boolean.parseBoolean(prefs.getProperty("update.auto", "true"))) {
      checkUpdatesAsync(false);
    }
    String savedM3u = prefs.getProperty("iptv.m3u", "");
    if (!savedM3u.isBlank()) loadM3uPlaylist(savedM3u, false);
    Artwork.onLoaded = frame::repaint;
    loadCatalog();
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
    putPage(buildDiscoverPage(), "Discover");
    if ("Home".equals(activePage) || "Library".equals(activePage) || "Discover".equals(activePage)) {
      if (detailsItemId == null && !customPage) navigateTo(activePage);
      else putPage(buildHomePage(), "Home");
    } else {
      putPage(buildHomePage(), "Home");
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
      try {
        found.addAll(Cinemeta.catalog("movie", q));
        found.addAll(Cinemeta.catalog("series", q));
      } catch (IOException | RuntimeException ignored) {
        // offline: Discover keeps showing local matches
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
      Files.write(PROFILES_FILE, list, StandardCharsets.UTF_8);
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
    List<String> currentProfiles = profiles();
    String input = JOptionPane.showInputDialog(frame, "Profile name:");
    if (input == null || input.isBlank()) return;
    String cleaned = sanitizeProfileName(input);
    String err = validateProfileName(input, null);
    if (err != null) {
      JOptionPane.showMessageDialog(frame, err, "CosmiStream", JOptionPane.WARNING_MESSAGE);
      return;
    }
    currentProfiles.add(cleaned);
    if (saveProfiles(currentProfiles)) {
      profile = cleaned;
      onAdded.run();
    }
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

  /**
   * Procedural cinematic artwork for a title (gradient sky, glows, planet + ring, stars, vignette).
   * Colors come from the item's artTop / artBottom so every title keeps its identity across themes.
   */
  private static boolean paintArt(Graphics2D g, MediaCatalog.MediaCard item, double x, double y, double w, double h, boolean rich) {
    // Real artwork (Cinemeta posters / backdrops) once downloaded; procedural art meanwhile and offline.
    String poster = MediaCatalog.POSTERS.get(item.id());
    String backdrop = MediaCatalog.BACKGROUNDS.getOrDefault(item.id(), poster);
    java.awt.image.BufferedImage img = Artwork.get(rich || w > h * 1.15 ? backdrop : poster);
    if (img == null && poster != null) img = Artwork.get(poster);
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
  private void showChoicePopup(Component anchor, String[] options, String selected, int minWidth, boolean alignRight,
                               java.util.function.Consumer<String> onPick) {
    JPopupMenu popup = new JPopupMenu();
    popup.setBorder(BorderFactory.createEmptyBorder());
    popup.setBackground(Theme.SURFACE_ALT);
    Theme.RoundedPanel card = new Theme.RoundedPanel(14, Theme.SURFACE_ALT);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(new EmptyBorder(6, 6, 6, 6));
    int width = Math.max(minWidth, 200);
    for (String opt : options) {
      boolean sel = opt.equals(selected);
      Theme.RoundedPanel row = new Theme.RoundedPanel(10, new Color(0, 0, 0, 0));
      row.setLayout(new BorderLayout(10, 0));
      row.setBorder(new EmptyBorder(9, 12, 9, 12));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
      row.setPreferredSize(new Dimension(width - 12, 38));
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      JLabel l = new JLabel(opt);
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
    popup.add(card);
    Dimension ps = card.getPreferredSize();
    int x = alignRight ? anchor.getWidth() - Math.max(ps.width, width) : 0;
    showRounded(popup, anchor, x, anchor.getHeight() + 6);
  }

  /** Rounded dropdown pill ("All  v"). */
  private JComponent dropdownPill(String[] options, String selected, int width, java.util.function.Consumer<String> onPick) {
    final boolean[] hov = {false};
    final String[] cur = {selected};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(hov[0] ? Theme.SURFACE_ALT : Theme.SURFACE);
        g2.fillRoundRect(0, 0, w, h, h, h);
        g2.setFont(Theme.font(Font.BOLD, 13.5f));
        g2.setColor(Theme.TEXT);
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(ellipsize(cur[0], fm, w - 56), 20, (h + fm.getAscent() - fm.getDescent()) / 2);
        Theme.drawIcon(g2, Theme.Icon.CHEVRON_DOWN, w - 34, (h - 16) / 2.0, 16, Theme.TEXT_MUTED);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(width, 42));
    c.setMaximumSize(new Dimension(width, 42));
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
  private JComponent choiceValue(String[] options, String selected, java.util.function.Consumer<String> onPick) {
    JLabel l = new JLabel(selected);
    l.setFont(Theme.font(Font.BOLD, 13.5f));
    l.setForeground(Theme.GOLD);
    l.setIcon(Theme.icon(Theme.Icon.CHEVRON_DOWN, 15, Theme.GOLD));
    l.setHorizontalTextPosition(SwingConstants.LEFT);
    l.setIconTextGap(8);
    l.setBorder(new EmptyBorder(6, 10, 6, 4));
    l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    l.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { l.setForeground(Theme.GOLD_BRIGHT); }
      @Override public void mouseExited(MouseEvent e) { l.setForeground(Theme.GOLD); }
      @Override public void mouseClicked(MouseEvent e) {
        showChoicePopup(l, options, l.getText(), 220, true, v -> {
          l.setText(v);
          onPick.accept(v);
        });
      }
    });
    return l;
  }

  /** Rounded search field pill with a drawn magnifier. */
  private Theme.RoundedPanel searchPill(JTextField field, String placeholder, int width, int height, Color fill) {
    Theme.RoundedPanel wrap = new Theme.RoundedPanel(999, fill);
    wrap.setLayout(new BorderLayout(10, 0));
    wrap.setBorder(new EmptyBorder(0, 20, 0, 16));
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
          g2.drawString(String.valueOf(ph), 1, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
          g2.dispose();
        }
      }
    };
  }

  /** Bold row header with optional "See All >". */
  JComponent rowHeader(String title, Runnable seeAll) {
    JPanel p = new JPanel(new BorderLayout());
    p.setOpaque(false);
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    p.setBorder(new EmptyBorder(0, SIDE_PAD, 12, SIDE_PAD));
    JLabel t = new JLabel(title);
    t.setFont(Theme.font(Font.BOLD, 20f));
    t.setForeground(Theme.TEXT);
    p.add(t, BorderLayout.WEST);
    if (seeAll != null) {
      JLabel more = new JLabel("See All");
      more.setFont(Theme.font(Font.BOLD, 13f));
      more.setForeground(Theme.TEXT_MUTED);
      more.setIcon(Theme.icon(Theme.Icon.CHEVRON_RIGHT, 14, null));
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
    JLabel t = new JLabel(title);
    t.setFont(Theme.font(Font.BOLD, 30f));
    t.setForeground(Theme.TEXT);
    p.add(t);
    if (subtitle != null && !subtitle.isEmpty()) {
      p.add(Box.createVerticalStrut(4));
      JLabel s = new JLabel(subtitle);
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

  private JLabel sectionLabel(String text) {
    JLabel l = new JLabel(text.toUpperCase(Locale.ROOT));
    l.setFont(Theme.tracked(Font.BOLD, 12f, 0.12f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(new EmptyBorder(0, 6, 0, 0));
    return l;
  }

  /**
   * Horizontal row scroller: no visible scrollbar, plain wheel scrolls the page, shift+wheel scrolls
   * sideways, and round prev/next arrows appear on hover.
   */
  JComponent horizontalScroller(JComponent row, int height) {
    JScrollPane sp = Theme.modernScroll(row, true);
    sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    sp.setWheelScrollingEnabled(false);
    JViewport vp = sp.getViewport();
    java.util.function.IntConsumer scrollBy = dx -> {
      int maxX = Math.max(0, row.getPreferredSize().width - vp.getWidth());
      Point p = vp.getViewPosition();
      p.x = Math.max(0, Math.min(maxX, p.x + dx));
      vp.setViewPosition(p);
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

  private void chooseProfile() {
    if (activePlayer != null) {
      activePlayer.stop();
      activePlayer = null;
    }
    List<String> currentProfiles = profiles();

    // Starfield background with a soft accent glow
    JPanel root = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        Color glow = Theme.isLight()
            ? Theme.blend(Theme.BG, Theme.GOLD, 0.10f)
            : Theme.blend(Theme.BG, Theme.INDIGO, 0.12f);
        radialGlow(g2, w * 0.5, h * 0.45, Math.max(w, h) * 0.6, glow, w, h);
        radialGlow(g2, w * 0.5, h * 1.1, Math.max(w, h) * 0.5, Theme.alpha(Theme.GOLD, Theme.isLight() ? 30 : 40), w, h);
        java.util.Random rnd = new java.util.Random(7);
        Color star = Theme.isLight() ? Theme.alpha(Theme.TEXT, 60) : Color.WHITE;
        for (int i = 0; i < 180; i++) {
          double sx = rnd.nextDouble() * w;
          double sy = rnd.nextDouble() * h;
          double sz = 0.6 + rnd.nextDouble() * 1.8;
          g2.setColor(Theme.alpha(star, 25 + rnd.nextInt(Theme.isLight() ? 60 : 150)));
          g2.fill(new Ellipse2D.Double(sx, sy, sz, sz));
        }
        g2.dispose();
      }
    };
    root.setBorder(new EmptyBorder(32, 48, 40, 48));

    JPanel north = new JPanel(new BorderLayout());
    north.setOpaque(false);
    JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    brand.setOpaque(false);
    Image themedLogo = Theme.isLight() && appLogoLight != null ? appLogoLight : appLogo;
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
  }

  private void openProfileEditor(String name, Runnable afterChange) {
    JDialog dlg = new JDialog(frame, "Edit profile", true);
    dlg.setUndecorated(true);
    JComponent editor = buildProfileEditor(name, dlg::dispose, afterChange);
    dlg.setContentPane(editor);
    dlg.pack();
    dlg.setLocationRelativeTo(frame);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(),
        KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    dlg.setVisible(true);
  }

  /** Editor panel (also used directly by the screenshot harness). */
  private JComponent buildProfileEditor(String name, Runnable close, Runnable afterChange) {
    final BufferedImage[] photo = {avatarImage(name)};
    final boolean[] photoChanged = {false};
    final Color[] color = {profileColor(name)};
    final JTextField nameField = new JTextField(name);

    JPanel root = new JPanel(new BorderLayout(0, 22));
    root.setBackground(Theme.SURFACE);
    root.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.alpha(Theme.TEXT, 30), 1),
        new EmptyBorder(22, 26, 22, 26)));

    // Header
    JPanel header = new JPanel(new BorderLayout());
    header.setOpaque(false);
    JLabel title = new JLabel("Edit profile");
    title.setFont(Theme.font(Font.BOLD, 22f));
    title.setForeground(Theme.TEXT);
    header.add(title, BorderLayout.WEST);
    Theme.CircleIconButton closeBtn = new Theme.CircleIconButton(Theme.Icon.CLOSE, "Close", 34);
    closeBtn.addActionListener(e -> close.run());
    header.add(closeBtn, BorderLayout.EAST);
    root.add(header, BorderLayout.NORTH);

    JPanel body = new JPanel();
    body.setOpaque(false);
    body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));

    // Avatar preview + photo buttons
    JComponent preview = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        Shape sq = new RoundRectangle2D.Float(0, 0, 132, 132, 56, 56);
        String n = nameField.getText().trim();
        paintAvatarContent(g2, n.isEmpty() ? name : n, photo[0], color[0], sq, 54f);
        g2.dispose();
      }
    };
    preview.setPreferredSize(new Dimension(132, 132));
    preview.setMaximumSize(new Dimension(132, 132));

    Theme.PillButton chooseBtn = new Theme.PillButton("Choose photo...", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLUS);
    Theme.PillButton removeBtn = new Theme.PillButton("Remove photo", Theme.PillButton.Style.OUTLINE).compact();
    removeBtn.setEnabled(photo[0] != null);
    chooseBtn.addActionListener(e -> {
      JFileChooser fc = new JFileChooser();
      fc.setDialogTitle("Choose a profile photo");
      List<String> exts = new ArrayList<>();
      Set<String> readable = Set.of(ImageIO.getReaderFileSuffixes());
      for (String ext : List.of("png", "jpg", "jpeg", "gif", "bmp", "webp")) {
        if (readable.contains(ext)) exts.add(ext);
      }
      fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
          "Images (" + String.join(", ", exts) + ")", exts.toArray(new String[0])));
      fc.setAcceptAllFileFilterUsed(false);
      if (fc.showOpenDialog(root) != JFileChooser.APPROVE_OPTION) return;
      try {
        BufferedImage img = ImageIO.read(fc.getSelectedFile());
        if (img == null) {
          showError("That file could not be read as an image.");
          return;
        }
        photo[0] = squareAvatar(img);
        photoChanged[0] = true;
        removeBtn.setEnabled(true);
        preview.repaint();
      } catch (IOException ex) {
        showError("Could not read image:\n" + ex.getMessage());
      }
    });
    removeBtn.addActionListener(e -> {
      photo[0] = null;
      photoChanged[0] = true;
      removeBtn.setEnabled(false);
      preview.repaint();
    });

    JPanel photoCol = new JPanel();
    photoCol.setOpaque(false);
    photoCol.setLayout(new BoxLayout(photoCol, BoxLayout.Y_AXIS));
    JLabel photoHint = new JLabel("<html>A square crop of your photo is used.<br>Without a photo, the initial is shown<br>on the colour below.</html>");
    photoHint.setFont(Theme.font(Font.PLAIN, 12.5f));
    photoHint.setForeground(Theme.TEXT_MUTED);
    chooseBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
    removeBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
    photoHint.setAlignmentX(Component.LEFT_ALIGNMENT);
    photoCol.add(Box.createVerticalGlue());
    photoCol.add(chooseBtn);
    photoCol.add(Box.createVerticalStrut(10));
    photoCol.add(removeBtn);
    photoCol.add(Box.createVerticalStrut(12));
    photoCol.add(photoHint);
    photoCol.add(Box.createVerticalGlue());

    JPanel avatarRow = new JPanel();
    avatarRow.setOpaque(false);
    avatarRow.setLayout(new BoxLayout(avatarRow, BoxLayout.X_AXIS));
    avatarRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    avatarRow.add(preview);
    avatarRow.add(Box.createHorizontalStrut(22));
    avatarRow.add(photoCol);
    body.add(avatarRow);
    body.add(Box.createVerticalStrut(24));

    // Name
    body.add(sectionLabel("Name"));
    body.add(Box.createVerticalStrut(8));
    Theme.RoundedPanel nameWrap = new Theme.RoundedPanel(16, Theme.SURFACE_ALT);
    nameWrap.setLayout(new BorderLayout());
    nameWrap.setBorder(new EmptyBorder(10, 14, 10, 14));
    nameWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    nameWrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
    nameField.setOpaque(false);
    nameField.setBorder(BorderFactory.createEmptyBorder());
    nameField.setForeground(Theme.TEXT);
    nameField.setCaretColor(Theme.GOLD);
    nameField.setFont(Theme.font(Font.BOLD, 15f));
    nameWrap.add(nameField, BorderLayout.CENTER);
    body.add(nameWrap);
    JLabel error = new JLabel(" ");
    error.setFont(Theme.font(Font.PLAIN, 12.5f));
    error.setForeground(Theme.DANGER);
    error.setAlignmentX(Component.LEFT_ALIGNMENT);
    error.setBorder(new EmptyBorder(6, 6, 0, 0));
    body.add(error);
    nameField.getDocument().addDocumentListener(new DocumentListener() {
      private void go() {
        String err = validateProfileName(nameField.getText(), name);
        error.setText(err == null ? " " : err);
        preview.repaint();
      }
      @Override public void insertUpdate(DocumentEvent e) { go(); }
      @Override public void removeUpdate(DocumentEvent e) { go(); }
      @Override public void changedUpdate(DocumentEvent e) { go(); }
    });
    body.add(Box.createVerticalStrut(14));

    // Colour swatches
    body.add(sectionLabel("Colour"));
    body.add(Box.createVerticalStrut(10));
    JPanel swatches = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    swatches.setOpaque(false);
    swatches.setBorder(new EmptyBorder(0, -10, 0, 0));
    swatches.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (Color sw : PROFILE_SWATCHES) {
      JComponent chip = new JComponent() {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          boolean sel = sw.getRGB() == color[0].getRGB();
          g2.setPaint(new GradientPaint(0, 0, Theme.blend(sw, Color.WHITE, 0.2f), 38, 38, Theme.blend(sw, Color.BLACK, 0.25f)));
          g2.fill(new RoundRectangle2D.Float(4, 4, 30, 30, 13, 13));
          if (sel) {
            g2.setColor(Theme.TEXT);
            g2.setStroke(new BasicStroke(2.2f));
            g2.draw(new RoundRectangle2D.Float(1, 1, 36, 36, 17, 17));
            Theme.drawIcon(g2, Theme.Icon.CHECK, 11, 11, 16, Color.WHITE);
          }
          g2.dispose();
        }
      };
      chip.setPreferredSize(new Dimension(38, 38));
      chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      chip.setToolTipText(Theme.toHex(sw));
      chip.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          color[0] = sw;
          swatches.repaint();
          preview.repaint();
        }
      });
      swatches.add(chip);
    }
    swatches.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
    body.add(swatches);
    root.add(body, BorderLayout.CENTER);

    // Footer
    JPanel footer = new JPanel(new BorderLayout());
    footer.setOpaque(false);
    boolean lastProfile = profiles().size() <= 1;
    Theme.PillButton deleteBtn = new Theme.PillButton("Delete profile", Theme.PillButton.Style.DANGER).compact();
    deleteBtn.setEnabled(!lastProfile);
    deleteBtn.setToolTipText(lastProfile ? "At least one profile must remain" : "Delete this profile");
    deleteBtn.addActionListener(e -> {
      int ok = JOptionPane.showConfirmDialog(root,
          "Delete the profile \"" + name + "\"? Its photo and colour will be removed.",
          "Delete profile", JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
      if (ok != JOptionPane.OK_OPTION) return;
      List<String> list = profiles();
      if (list.size() <= 1) return;
      list.removeIf(p -> p.equals(name));
      if (!saveProfiles(list)) return;
      try { Files.deleteIfExists(avatarFileFor(name)); } catch (IOException ignored) {}
      avatarCache.remove(name.toLowerCase(Locale.ROOT));
      migrateProfilePrefs(name, null);
      savePrefs();
      if (profile.equals(name)) profile = list.get(0);
      close.run();
      afterChange.run();
    });
    footer.add(deleteBtn, BorderLayout.WEST);

    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    right.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> close.run());
    Theme.PillButton save = new Theme.PillButton("Save", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.CHECK);
    save.addActionListener(e -> {
      String err = validateProfileName(nameField.getText(), name);
      if (err != null) {
        error.setText(err);
        return;
      }
      String newName = sanitizeProfileName(nameField.getText());
      List<String> list = profiles();
      int idx = list.indexOf(name);
      if (idx < 0) list.add(newName); else list.set(idx, newName);
      if (!saveProfiles(list)) return;

      Path oldFile = avatarFileFor(name);
      Path newFile = avatarFileFor(newName);
      try {
        Files.createDirectories(AVATARS_DIR);
        if (photoChanged[0]) {
          Files.deleteIfExists(oldFile);
          if (photo[0] != null) ImageIO.write(photo[0], "png", newFile.toFile());
          else Files.deleteIfExists(newFile);
        } else if (!oldFile.equals(newFile) && Files.exists(oldFile)) {
          Files.move(oldFile, newFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
      } catch (IOException ex) {
        showError("Could not save the profile photo:\n" + ex.getMessage());
      }
      avatarCache.remove(name.toLowerCase(Locale.ROOT));
      avatarCache.remove(newName.toLowerCase(Locale.ROOT));

      if (!newName.equals(name)) migrateProfilePrefs(name, newName);
      prefs.setProperty(colorKey(newName), Theme.toHex(color[0]));
      savePrefs();
      if (profile.equals(name)) profile = newName;
      close.run();
      afterChange.run();
    });
    right.add(cancel);
    right.add(save);
    footer.add(right, BorderLayout.EAST);
    root.add(footer, BorderLayout.SOUTH);

    root.setPreferredSize(new Dimension(540, root.getPreferredSize().height));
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

    JLabel label = new JLabel(name);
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

  private void showShell() {
    if (activePlayer != null) {
      activePlayer.stop();
      activePlayer = null;
    }
    manageProfilesMode = false;

    JPanel shell = new JPanel(new BorderLayout());
    shell.setBackground(Theme.BG);

    boolean topBarMode = "Top Bar".equalsIgnoreCase(prefs.getProperty("ui.navLayout", "Side Rail"));
    railButtons.clear();
    topNavButtons.clear();

    if (!topBarMode) {
      shell.add(buildSlimRail(), BorderLayout.WEST);
    }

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
    mainArea.add(buildTopBar(topBarMode));
    pageHost.setOpaque(false);
    rebuildPages();
    mainArea.add(pageHost);

    shell.add(mainArea, BorderLayout.CENTER);
    shell.add(jellyfin.music().bar(), BorderLayout.SOUTH);

    frame.setContentPane(shell);
    navigateTo(activePage);
    refreshUpdateBanner();
    frame.revalidate();
    frame.repaint();
  }

  private JPanel buildSlimRail() {
    JPanel rail = new JPanel(new BorderLayout());
    rail.setBackground(Theme.SIDEBAR);
    rail.setPreferredSize(new Dimension(72, 0));

    // Top: CosmiStream mark
    JPanel top = new JPanel(new GridBagLayout());
    top.setOpaque(false);
    top.setBorder(new EmptyBorder(18, 0, 10, 0));
    Image themedIcon = Theme.isLight() && appIconLight != null ? appIconLight : appIcon;
    ImageIcon ic = scaledIcon(themedIcon, 34, 34);
    JComponent logoLbl = ic != null ? new JLabel(ic) : Theme.iconLabel(Theme.Icon.SPARKLE, 26, Theme.GOLD);
    logoLbl.setToolTipText("CosmiStream");
    logoLbl.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    logoLbl.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { navigateTo("Home"); }
    });
    top.add(logoLbl);
    rail.add(top, BorderLayout.NORTH);

    JPanel navList = new JPanel();
    navList.setOpaque(false);
    navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));
    navList.add(Box.createVerticalGlue());
    Object[][] entries = {
        {Theme.Icon.HOME, "Home"},
        {Theme.Icon.COMPASS, "Discover"},
        {Theme.Icon.LIBRARY, "Library"},
        {Theme.Icon.CALENDAR, "Calendar"},
        {Theme.Icon.TV, "IPTV"},
        {Theme.Icon.PUZZLE, "Add-ons"},
        {Theme.Icon.GEAR, "Settings"}
    };
    for (Object[] entry : entries) {
      String target = (String) entry[1];
      Theme.RailButton btn = new Theme.RailButton((Theme.Icon) entry[0], target);
      btn.addActionListener(e -> navigateTo(target));
      railButtons.put(target, btn);
      navList.add(btn);
      navList.add(Box.createVerticalStrut(2));
    }
    navList.add(Box.createVerticalGlue());
    rail.add(navList, BorderLayout.CENTER);

    // Bottom: profile avatar (opens the profile switcher)
    JPanel bottom = new JPanel(new GridBagLayout());
    bottom.setOpaque(false);
    bottom.setBorder(new EmptyBorder(10, 0, 20, 0));
    JComponent miniAvatar = squircleAvatar(profile, 36, null);
    miniAvatar.setToolTipText(profile + " (switch profile)");
    miniAvatar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    miniAvatar.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { showProfilePopover(miniAvatar); }
    });
    bottom.add(miniAvatar);
    rail.add(bottom, BorderLayout.SOUTH);
    return rail;
  }

  private JPanel buildTopBar(boolean includeNavTabs) {
    JPanel wrapper = new JPanel();
    wrapper.setOpaque(false);
    wrapper.setLayout(new BoxLayout(wrapper, BoxLayout.Y_AXIS));

    JComponent leftNav = null;
    if (includeNavTabs) {
      JPanel ln = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
      ln.setOpaque(false);
      Image themedIcon = Theme.isLight() && appIconLight != null ? appIconLight : appIcon;
      ImageIcon ic = scaledIcon(themedIcon, 30, 30);
      if (ic != null) {
        JLabel l = new JLabel(ic);
        l.setBorder(new EmptyBorder(0, 0, 0, 8));
        ln.add(l);
      }
      for (String tab : List.of("Home", "Discover", "Library", "Calendar", "IPTV", "Add-ons", "Settings")) {
        Theme.ChipButton btn = new Theme.ChipButton(tab, false);
        btn.setBorder(new EmptyBorder(8, 14, 8, 14));
        btn.addActionListener(e -> navigateTo(tab));
        topNavButtons.put(tab, btn);
        ln.add(btn);
      }
      leftNav = ln;
    }

    JTextField searchField = placeholderField(searchQuery);
    searchField.getDocument().addDocumentListener(new DocumentListener() {
      private void update() {
        searchQuery = searchField.getText().trim();
        scheduleCinemetaSearch();
        if (!searchQuery.isEmpty() && !"Discover".equals(activePage)) {
          navigateTo("Discover");
        } else {
          rebuildDiscoverPage();
        }
      }
      @Override public void insertUpdate(DocumentEvent e) { update(); }
      @Override public void removeUpdate(DocumentEvent e) { update(); }
      @Override public void changedUpdate(DocumentEvent e) { update(); }
    });
    Theme.RoundedPanel searchWrap = searchPill(searchField, "Search titles, people, genres", 400, 44, Theme.SURFACE);

    // Profile pill (avatar + name + chevron)
    Theme.RoundedPanel profileTrigger = new Theme.RoundedPanel(999, Theme.alpha(Theme.SURFACE, 230));
    profileTrigger.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 5));
    profileTrigger.setBorder(new EmptyBorder(0, 2, 0, 8));
    profileTrigger.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    profileTrigger.add(squircleAvatar(profile, 32, null));
    JLabel profLbl = new JLabel(profile);
    profLbl.setFont(Theme.font(Font.BOLD, 13.5f));
    profLbl.setForeground(Theme.TEXT);
    profLbl.setIcon(Theme.icon(Theme.Icon.CHEVRON_DOWN, 14, Theme.TEXT_MUTED));
    profLbl.setHorizontalTextPosition(SwingConstants.LEFT);
    profLbl.setIconTextGap(8);
    profileTrigger.add(profLbl);
    profileTrigger.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { profileTrigger.setColors(Theme.SURFACE_ALT, null, null); }
      @Override public void mouseExited(MouseEvent e) { profileTrigger.setColors(Theme.alpha(Theme.SURFACE, 230), null, null); }
      @Override public void mouseClicked(MouseEvent e) { showProfilePopover(profileTrigger); }
    });

    final JComponent leftRef = leftNav;
    JPanel top = new JPanel(null) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setPaint(new GradientPaint(0, 0, Theme.alpha(Theme.BG, 215), 0, getHeight(), Theme.alpha(Theme.BG, 0)));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
      }
      @Override public void doLayout() {
        int w = getWidth();
        int h = getHeight();
        int pad = 24;
        int leftEnd = pad;
        if (leftRef != null) {
          Dimension lp = leftRef.getPreferredSize();
          leftRef.setBounds(pad, (h - lp.height) / 2, lp.width, lp.height);
          leftEnd = pad + lp.width;
        }
        Dimension pp = profileTrigger.getPreferredSize();
        int px = w - pad - pp.width;
        profileTrigger.setBounds(px, (h - pp.height) / 2, pp.width, pp.height);
        Dimension sp = searchWrap.getPreferredSize();
        int sw = sp.width;
        // Left-aligned with the page content (or right after the nav chips in Top Bar mode)
        int sx = leftRef != null ? leftEnd + 16 : SIDE_PAD;
        if (sx + sw > px - 16) sw = Math.max(180, px - 16 - sx);
        searchWrap.setBounds(sx, (h - sp.height) / 2, sw, sp.height);
      }
      @Override public Dimension getPreferredSize() { return new Dimension(800, 72); }
    };
    top.setOpaque(false);
    if (leftNav != null) top.add(leftNav);
    top.add(searchWrap);
    top.add(profileTrigger);
    top.setAlignmentX(Component.LEFT_ALIGNMENT);

    updateBannerSlot = new JPanel(new BorderLayout());
    updateBannerSlot.setOpaque(false);
    updateBannerSlot.setAlignmentX(Component.LEFT_ALIGNMENT);

    wrapper.add(top);
    wrapper.add(updateBannerSlot);
    return wrapper;
  }

  /** Floating profile switcher popover. */
  private void showProfilePopover(Component anchor) {
    JPopupMenu popup = new JPopupMenu();
    popup.setBorder(BorderFactory.createEmptyBorder());
    popup.setBackground(Theme.SURFACE);

    Theme.RoundedPanel card = new Theme.RoundedPanel(18, Theme.SURFACE);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(new EmptyBorder(10, 10, 10, 10));
    int cardW = 250;

    JLabel head = new JLabel("Profiles");
    head.setFont(Theme.tracked(Font.BOLD, 11.5f, 0.12f));
    head.setForeground(Theme.TEXT_MUTED);
    head.setBorder(new EmptyBorder(4, 10, 8, 0));
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.add(head);

    for (String pName : profiles()) {
      boolean isActive = pName.equals(profile);
      Theme.RoundedPanel row = new Theme.RoundedPanel(12, isActive ? Theme.SURFACE_ALT : new Color(0, 0, 0, 0));
      row.setLayout(new BorderLayout(12, 0));
      row.setBorder(new EmptyBorder(7, 10, 7, 12));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
      row.setPreferredSize(new Dimension(cardW - 20, 48));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      row.add(squircleAvatar(pName, 34, isActive ? Theme.INDIGO : null), BorderLayout.WEST);
      JLabel lbl = new JLabel(pName);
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
    addRow.setBorder(new EmptyBorder(7, 10, 7, 12));
    addRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
    addRow.setPreferredSize(new Dimension(cardW - 20, 48));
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
    plusCircle.setPreferredSize(new Dimension(32, 32));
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
    switchBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
    switchBtn.addActionListener(e -> {
      popup.setVisible(false);
      chooseProfile();
    });
    Theme.PillButton editBtn = new Theme.PillButton("Edit profile", Theme.PillButton.Style.GLASS).compact();
    editBtn.withIcon(Theme.Icon.EDIT);
    editBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
    editBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
    editBtn.addActionListener(e -> {
      popup.setVisible(false);
      openProfileEditor(profile, this::showShell);
    });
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
  private JComponent squircleAvatar(String name, int size, Color ring) {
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
    if ("Library".equals(pageName)) {
      putPage(buildLibraryPage(), "Library");
    } else if ("Home".equals(pageName)) {
      putPage(buildHomePage(), "Home");
    }
    pageCards.show(pageHost, pageName);
    pageHost.revalidate();
    pageHost.repaint();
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
    if ("Home".equals(activePage) && detailsItemId == null && !customPage && activePlayer == null) {
      navigateTo("Home");
    } else {
      putPage(buildHomePage(), "Home");
    }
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

  void openJellyfinSettings() {
    activeSettingsSection = "Jellyfin";
    putPage(buildSettingsPage(), "Settings");
    navigateTo("Settings");
  }

  void playJellyfin(String title, String subtitle, PlayerOverlay.Source source, PlayerOverlay.Context ctx) {
    playInApp(title, subtitle, source, null, ctx);
  }

  private void putPage(Component page, String name) {
    Component old = pageMap.put(name, page);
    if (old != null && old != page) pageHost.remove(old);
    pageHost.add(page, name);
  }

  private void rebuildPages() {
    pageHost.removeAll();
    pageMap.clear();
    putPage(buildHomePage(), "Home");
    putPage(buildDiscoverPage(), "Discover");
    putPage(buildLibraryPage(), "Library");
    putPage(buildCalendarPage(), "Calendar");
    putPage(buildIptvPage(), "IPTV");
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
    Theme.ScrollColumn content = new Theme.ScrollColumn();
    content.setBorder(new EmptyBorder(0, 0, 44, 0));

    if (catalogStatus != null) content.add(catalogBanner());
    int heroCount = Math.min(8, MediaCatalog.CATALOG.size());
    if (heroCount == 0) {
      content.add(Box.createVerticalStrut(TOP_INSET));
      content.add(jellyfin.homeSection());
      return Theme.modernScroll(content, false);
    }
    MediaCatalog.MediaCard hero = MediaCatalog.CATALOG.get(Math.floorMod(heroIndex, heroCount));
    content.add(buildHeroCarousel(hero, heroCount));
    content.add(Box.createVerticalStrut(18));

    List<MediaCatalog.MediaCard> inProgress = MediaCatalog.CATALOG.stream()
        .filter(c -> c.progress() > 0.0)
        .toList();
    if (!inProgress.isEmpty()) {
      content.add(rowHeader("Continue Watching", null));
      JPanel cwRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 0));
      cwRow.setOpaque(false);
      cwRow.setBorder(new EmptyBorder(0, SIDE_PAD - 16, 0, SIDE_PAD));
      for (MediaCatalog.MediaCard card : inProgress) {
        cwRow.add(buildContinueCard(card));
      }
      content.add(horizontalScroller(cwRow, 240));
      content.add(Box.createVerticalStrut(30));
    }
    content.add(jellyfin.homeSection());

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

    List<MediaCatalog.MediaCard> topRated = new ArrayList<>(MediaCatalog.CATALOG);
    topRated.sort(Comparator.comparing(MediaCatalog.MediaCard::rating).reversed());
    content.add(rowHeader("Top Rated", () -> { discoverType = "All"; discoverFilter = "All"; discoverSort = "Rating"; rebuildDiscoverPage(); navigateTo("Discover"); }));
    content.add(horizontalPosterStrip(topRated));

    JScrollPane sp = Theme.modernScroll(content, false);
    // Hero height follows the viewport height (~2/3), so re-layout when the window is resized.
    sp.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
      private int lastH = -1;
      @Override public void componentResized(java.awt.event.ComponentEvent e) {
        int h = sp.getViewport().getHeight();
        if (h != lastH) {
          lastH = h;
          content.revalidate();
        }
      }
    });
    return sp;
  }

  private JComponent horizontalPosterStrip(List<MediaCatalog.MediaCard> items) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
    row.setOpaque(false);
    row.setBorder(new EmptyBorder(0, SIDE_PAD - 18, 0, SIDE_PAD));
    for (MediaCatalog.MediaCard card : items) {
      JComponent poster = buildPosterCard(card);
      poster.setPreferredSize(new Dimension(168, 304));
      row.add(poster);
    }
    return horizontalScroller(row, 314);
  }

  private JComponent buildHeroCarousel(MediaCatalog.MediaCard item, int count) {
    Theme.CircleIconButton prevBtn = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT, "Previous", 46);
    Theme.CircleIconButton nextBtn = new Theme.CircleIconButton(Theme.Icon.CHEVRON_RIGHT, "Next", 46);
    prevBtn.setVisible(false);
    nextBtn.setVisible(false);
    prevBtn.addActionListener(e -> { heroIndex = Math.floorMod(heroIndex - 1, count); navigateTo("Home"); });
    nextBtn.addActionListener(e -> { heroIndex = Math.floorMod(heroIndex + 1, count); navigateTo("Home"); });

    int activeIdx = Math.floorMod(heroIndex, count);

    // ---- Left-aligned content block ----
    JPanel left = new JPanel();
    left.setOpaque(false);
    left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));

    // Story-style segmented progress: one thin segment per featured title
    JComponent segments = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int segW = 34;
        for (int i = 0; i < count; i++) {
          int x = i * (segW + 6);
          g2.setColor(i < activeIdx ? Theme.alpha(Theme.TEXT, 170) : Theme.alpha(Theme.TEXT, 50));
          g2.fillRoundRect(x, 0, segW, 3, 3, 3);
          if (i == activeIdx) {
            g2.setColor(Theme.GOLD);
            g2.fillRoundRect(x, 0, (int) (segW * 0.62), 3, 3, 3);
          }
        }
        g2.dispose();
      }
    };
    Dimension segSize = new Dimension(count * 40 - 6, 12);
    segments.setPreferredSize(segSize);
    segments.setMaximumSize(segSize);
    segments.setAlignmentX(Component.LEFT_ALIGNMENT);
    segments.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    segments.setToolTipText("Featured " + (activeIdx + 1) + " of " + count);
    segments.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        int i = Math.max(0, Math.min(count - 1, e.getX() / 40));
        heroIndex = i;
        navigateTo("Home");
      }
    });
    left.add(segments);
    left.add(Box.createVerticalStrut(14));

    JLabel eyebrow = new JLabel("FEATURED  \u00B7  " + (activeIdx + 1) + " / " + count);
    eyebrow.setFont(Theme.tracked(Font.BOLD, 12f, 0.16f));
    eyebrow.setForeground(Theme.INDIGO);
    eyebrow.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(eyebrow);
    left.add(Box.createVerticalStrut(8));

    JLabel title = new JLabel(item.title());
    title.setFont(Theme.tracked(Font.BOLD, item.title().length() > 14 ? 56f : 70f, -0.01f));
    title.setForeground(Theme.TEXT);
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(title);
    left.add(Box.createVerticalStrut(10));

    JLabel metaLine = new JLabel(item.rating() + "   \u00B7   " + item.genre() + "   \u00B7   " + item.type()
        + "   \u00B7   " + item.year());
    metaLine.setIcon(Theme.icon(Theme.Icon.STAR, 15, Theme.INDIGO));
    metaLine.setIconTextGap(7);
    metaLine.setFont(Theme.font(Font.BOLD, 14.5f));
    metaLine.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.12f));
    metaLine.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(metaLine);
    left.add(Box.createVerticalStrut(14));

    JTextArea syn = new JTextArea(item.synopsis());
    syn.setEditable(false);
    syn.setFocusable(false);
    syn.setOpaque(false);
    syn.setLineWrap(true);
    syn.setWrapStyleWord(true);
    syn.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.2f));
    syn.setFont(Theme.font(Font.PLAIN, 15.5f));
    syn.setSize(new Dimension(560, 200));
    int synH = Math.min(syn.getPreferredSize().height, 48);
    syn.setPreferredSize(new Dimension(560, synH));
    syn.setMaximumSize(new Dimension(560, synH));
    syn.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(syn);
    left.add(Box.createVerticalStrut(22));

    JPanel actions = new JPanel();
    actions.setOpaque(false);
    actions.setLayout(new BoxLayout(actions, BoxLayout.X_AXIS));
    actions.setAlignmentX(Component.LEFT_ALIGNMENT);

    Theme.PillButton playBtn = new Theme.PillButton(item.episodeCode() != null ? "Play " + shortCode(item.episodeCode()) : "Play",
        Theme.PillButton.Style.PRIMARY_GOLD);
    playBtn.setFont(Theme.font(Font.BOLD, 14.5f));
    playBtn.setBorder(new EmptyBorder(12, 22, 12, 26));
    playBtn.withIcon(Theme.Icon.PLAY);
    playBtn.addActionListener(e -> openPlayer(item));

    Theme.PillButton infoBtn = new Theme.PillButton("More info", Theme.PillButton.Style.GLASS);
    infoBtn.setFont(Theme.font(Font.BOLD, 14.5f));
    infoBtn.setBorder(new EmptyBorder(12, 20, 12, 24));
    infoBtn.withIcon(Theme.Icon.INFO);
    infoBtn.addActionListener(e -> showDetailsPage(item, 1, null));

    boolean inLib = libraryIds.contains(item.id());
    Theme.CircleIconButton libCircle = new Theme.CircleIconButton(inLib ? Theme.Icon.CHECK : Theme.Icon.PLUS, inLib ? "In Library" : "Add to Library", 46);
    libCircle.addActionListener(e -> {
      boolean nowIn = !libraryIds.contains(item.id());
      if (nowIn) libraryIds.add(item.id()); else libraryIds.remove(item.id());
      libCircle.setKind(nowIn ? Theme.Icon.CHECK : Theme.Icon.PLUS);
      libCircle.setToolTipText(nowIn ? "In Library" : "Add to Library");
      saveLibrary();
    });

    actions.add(playBtn);
    actions.add(Box.createHorizontalStrut(12));
    actions.add(infoBtn);
    actions.add(Box.createHorizontalStrut(12));
    actions.add(libCircle);
    left.add(actions);

    JPanel hero = new JPanel(null) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        paintArt(g2, item, 0, 0, w, h, true);
        // Left fade into background (multi-stop so there is no visible seam)
        g2.setPaint(new LinearGradientPaint(0f, 0f, (float) (w * 0.66), 0f,
            new float[]{0f, 0.25f, 0.55f, 1f},
            new Color[]{Theme.alpha(Theme.BG, 250), Theme.alpha(Theme.BG, 215), Theme.alpha(Theme.BG, 90), Theme.alpha(Theme.BG, 0)}));
        g2.fillRect(0, 0, (int) (w * 0.66) + 1, h);
        // Bottom fade
        g2.setPaint(new GradientPaint(0, (float) (h * 0.42), Theme.alpha(Theme.BG, 0), 0, h, Theme.BG));
        g2.fillRect(0, (int) (h * 0.42), w, h - (int) (h * 0.42) + 1);
        // Top fade for the floating bar
        g2.setPaint(new GradientPaint(0, 0, Theme.alpha(Theme.BG, 150), 0, 120, Theme.alpha(Theme.BG, 0)));
        g2.fillRect(0, 0, w, 120);
        g2.dispose();
      }

      @Override
      public Dimension getPreferredSize() {
        JViewport vp = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this);
        int vh = (vp != null && vp.getHeight() > 0) ? vp.getHeight() : 820;
        int h = (int) Math.max(500, Math.min(820, vh * 0.66));
        return new Dimension(800, h);
      }

      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }

      @Override
      public void doLayout() {
        int w = getWidth();
        int h = getHeight();
        Dimension lp = left.getPreferredSize();
        int lw = Math.min(Math.max(lp.width, 600), w - SIDE_PAD * 2);
        left.setBounds(SIDE_PAD, h - 36 - lp.height, lw, lp.height);
        prevBtn.setBounds(14, h / 2 - 23, 46, 46);
        nextBtn.setBounds(w - 60, h / 2 - 23, 46, 46);
      }
    };
    hero.setAlignmentX(Component.LEFT_ALIGNMENT);
    hero.add(prevBtn);
    hero.add(nextBtn);
    hero.add(left);
    hero.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { prevBtn.setVisible(true); nextBtn.setVisible(true); }
      @Override public void mouseExited(MouseEvent e) {
        Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), hero);
        if (!new Rectangle(0, 0, hero.getWidth(), hero.getHeight()).contains(p)) {
          prevBtn.setVisible(false);
          nextBtn.setVisible(false);
        }
      }
    });
    return hero;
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

  /** Continue Watching card: art on top with an accent progress edge, title + meta below the art. */
  private JComponent buildContinueCard(MediaCatalog.MediaCard item) {
    final boolean[] hov = {false};
    String code = shortCode(item.episodeCode());
    boolean newEpisode = item.nextEpisodeCode() != null;
    int left = (int) Math.round(durationMinutes(item.duration()) * (1 - item.progress()));
    String leftStr = left >= 60 ? (left / 60) + "h " + (left % 60) + "m left" : left + "m left";
    String meta = (code != null ? code + "  \u00B7  " : "") + leftStr;
    final int artH = 180;
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        Shape clip = new RoundRectangle2D.Float(0, 0, w, artH, 22, 22);
        Graphics2D a2 = (Graphics2D) g2.create();
        a2.clip(clip);
        paintArt(a2, item, 0, 0, w, artH, false);
        a2.setPaint(new GradientPaint(0, artH * 0.55f, new Color(0, 0, 0, 0), 0, artH, new Color(0, 0, 0, 120)));
        a2.fillRect(0, 0, w, artH);
        if (hov[0]) {
          a2.setColor(new Color(255, 255, 255, 16));
          a2.fillRect(0, 0, w, artH);
          a2.setColor(new Color(0, 0, 0, 130));
          a2.fillOval(w / 2 - 26, artH / 2 - 26, 52, 52);
          Theme.drawIcon(a2, Theme.Icon.PLAY, w / 2.0 - 11, artH / 2.0 - 11, 22, Color.WHITE);
        }
        a2.setColor(new Color(255, 255, 255, 50));
        a2.fillRect(0, artH - 4, w, 4);
        a2.setColor(Theme.GOLD);
        a2.fillRect(0, artH - 4, (int) Math.round(w * item.progress()), 4);
        a2.dispose();
        if (hov[0]) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2f));
          g2.draw(new RoundRectangle2D.Float(1, 1, w - 2, artH - 2, 21, 21));
        }
        g2.setFont(Theme.font(Font.BOLD, 15f));
        g2.setColor(Theme.TEXT);
        g2.drawString(ellipsize(item.title(), g2.getFontMetrics(), w - 8), 2, artH + 24);
        g2.setFont(Theme.font(Font.PLAIN, 12.5f));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(meta, 2, artH + 44);
        if (newEpisode) {
          int x = 2 + fm.stringWidth(meta) + 14;
          g2.setColor(Theme.INDIGO);
          g2.fillOval(x, artH + 44 - 8, 7, 7);
          g2.setFont(Theme.font(Font.BOLD, 12.5f));
          g2.drawString("New episode", x + 12, artH + 44);
        }
        g2.dispose();
      }
    };
    card.setPreferredSize(new Dimension(320, artH + 54));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText("Resume " + item.title() + (item.episodeCode() != null ? " " + item.episodeCode() : ""));
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; card.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { openPlayer(item); }
    });
    return card;
  }

  /** 2:3 rounded poster with title painted on the art, title + year below. */
  private JComponent buildPosterCard(MediaCatalog.MediaCard item) {
    final boolean[] hov = {false};
    boolean watched = watchedIds.contains(item.id());
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int pad = 5;
        double aw = w - pad * 2.0;
        double ah = aw * 1.5;
        double ax = pad;
        double ay = pad;
        if (hov[0]) {
          ax -= 3; ay -= 3; aw += 6; ah += 6;
        }
        Shape art = new RoundRectangle2D.Double(ax, ay, aw, ah, 20, 20);
        Graphics2D a2 = (Graphics2D) g2.create();
        a2.clip(art);
        boolean realArt = paintArt(a2, item, ax, ay, aw, ah, false);
        a2.setPaint(new GradientPaint(0, (float) (ay + ah * 0.5), new Color(0, 0, 0, 0), 0, (float) (ay + ah), new Color(0, 0, 0, 170)));
        a2.fill(art);
        if (!realArt) paintArtTitle(a2, item.title(), ax, ay, aw, ay + ah * 0.86, (float) Math.max(13, aw * 0.115));
        // Rating chip
        a2.setFont(Theme.font(Font.BOLD, 11f));
        FontMetrics fm = a2.getFontMetrics();
        int rw = fm.stringWidth(item.rating()) + 30;
        int rx = (int) (ax + aw - rw - 8);
        int ry = (int) (ay + 8);
        a2.setColor(new Color(0, 0, 0, 160));
        a2.fillRoundRect(rx, ry, rw, 22, 11, 11);
        Theme.drawIcon(a2, Theme.Icon.STAR, rx + 7, ry + 5, 12, new Color(245, 197, 24));
        a2.setColor(Color.WHITE);
        a2.drawString(item.rating(), rx + 23, ry + 15);
        if (watched) {
          a2.setColor(Theme.GOLD);
          a2.fill(new Ellipse2D.Double(ax + 8, ay + 8, 22, 22));
          Theme.drawIcon(a2, Theme.Icon.CHECK, ax + 12, ay + 12, 14, Theme.NAVY_TEXT);
        }
        a2.dispose();
        if (hov[0]) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Double(ax + 1, ay + 1, aw - 2, ah - 2, 19, 19));
        }
        double ty = pad + (w - pad * 2.0) * 1.5 + 22;
        g2.setFont(Theme.font(Font.BOLD, 13.5f));
        FontMetrics tf = g2.getFontMetrics();
        String t = ellipsize(item.title(), tf, w - 8);
        g2.setColor(Theme.TEXT);
        g2.drawString(t, (w - tf.stringWidth(t)) / 2f, (float) ty);
        g2.setFont(Theme.font(Font.PLAIN, 12f));
        FontMetrics yf = g2.getFontMetrics();
        String yr = item.year() + "  •  " + item.type();
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(yr, (w - yf.stringWidth(yr)) / 2f, (float) (ty + 18));
        g2.dispose();
      }
    };
    card.setPreferredSize(new Dimension(168, 304));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText(item.title() + " (" + item.year() + ")");
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; card.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { showDetailsPage(item, 1, null); }
    });
    return card;
  }

  // =========================================================================
  // 4. DETAILS (full-bleed backdrop + right episodes / streams panel)
  // =========================================================================

  JLabel detailLabel(String text) {
    JLabel l = new JLabel(text);
    l.setFont(Theme.font(Font.BOLD, 13.5f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(new EmptyBorder(0, 2, 8, 0));
    return l;
  }

  JComponent glassChip(String text) {
    JComponent b = Theme.badge(text, Theme.alpha(Theme.TEXT, 26), Theme.TEXT);
    b.setFont(Theme.font(Font.BOLD, 13f));
    ((JLabel) b).setBorder(new EmptyBorder(7, 16, 7, 16));
    return b;
  }

  private void showDetailsPage(MediaCatalog.MediaCard requested, int requestedSeason, MediaCatalog.EpisodeItem selectedEpisode) {
    Cinemeta.Meta metaInfo = MediaCatalog.META.get(requested.id());
    final MediaCatalog.MediaCard item = metaInfo != null ? metaInfo.card() : requested;
    boolean metaPending = metaInfo == null && !MediaCatalog.isSample(requested) && !metaFailed.contains(requested.id());
    if (metaPending) loadMetaThenRefresh(requested, requestedSeason, selectedEpisode);
    final List<Integer> seasons = MediaCatalog.seasonsFor(item);
    final int season = seasons.isEmpty() || seasons.contains(requestedSeason) ? requestedSeason
        : (seasons.contains(1) ? 1 : seasons.get(0));
    final int seasonPos = seasons.indexOf(season);
    final String[] providerFilter = {"All"};
    final String[] epQuery = {""};

    JPanel backdrop = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        paintArt(g2, item, 0, 0, w, h, true);
        Color bg = Theme.BG;
        g2.setPaint(new GradientPaint(0, 0, Theme.alpha(bg, 245), (float) (w * 0.62), 0, Theme.alpha(bg, 60)));
        g2.fillRect(0, 0, w, h);
        g2.setPaint(new GradientPaint(0, (float) (h * 0.45), Theme.alpha(bg, 0), 0, h, Theme.alpha(bg, 250)));
        g2.fillRect(0, 0, w, h);
        g2.setPaint(new GradientPaint(0, 0, Theme.alpha(bg, 170), 0, 140, Theme.alpha(bg, 0)));
        g2.fillRect(0, 0, w, 140);
        g2.dispose();
      }
    };
    backdrop.setBorder(new EmptyBorder(TOP_INSET, SIDE_PAD, 28, SIDE_PAD));

    // Top row: back + metadata provider picker
    JPanel topBar = new JPanel(new BorderLayout());
    topBar.setOpaque(false);
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
    backBtn.addActionListener(e -> navigateTo(activePage));
    JPanel backWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    backWrap.setOpaque(false);
    backWrap.add(backBtn);
    topBar.add(backWrap, BorderLayout.WEST);

    String curMetaProv = activeMetadataProviderFor(item);
    String curMetaLang = prefs.getProperty("meta.language", "en-US");
    Theme.PillButton metaPickerBtn = new Theme.PillButton("Metadata: " + curMetaProv + "  ·  " + curMetaLang, Theme.PillButton.Style.GLASS).compact();
    metaPickerBtn.withIcon(Theme.Icon.DATABASE);
    metaPickerBtn.setToolTipText("Pick or override metadata provider for this title");
    metaPickerBtn.addActionListener(e -> {
      List<String> opts = new ArrayList<>();
      opts.add("Auto (Use Settings Default)");
      for (String p : MediaCatalog.METADATA_PROVIDERS) opts.add(p);
      String current = prefs.getProperty("meta.override." + item.id(), "").isBlank() ? "Auto (Use Settings Default)" : curMetaProv;
      showChoicePopup(metaPickerBtn, opts.toArray(new String[0]), current, 260, true, s -> {
        if (s.startsWith("Auto")) {
          prefs.remove("meta.override." + item.id());
        } else {
          prefs.setProperty("meta.override." + item.id(), s);
        }
        savePrefs();
        showDetailsPage(item, season, selectedEpisode);
      });
    });
    JPanel metaWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    metaWrap.setOpaque(false);
    metaWrap.add(metaPickerBtn);
    topBar.add(metaWrap, BorderLayout.EAST);
    backdrop.add(topBar, BorderLayout.NORTH);

    // ---------- LEFT COLUMN ----------
    Theme.ScrollColumn leftCol = new Theme.ScrollColumn();
    leftCol.setBorder(new EmptyBorder(26, 4, 12, 12));

    JLabel titleLbl = new JLabel(item.title());
    titleLbl.setFont(Theme.tracked(Font.BOLD, item.title().length() > 16 ? 50f : 64f, -0.01f));
    titleLbl.setForeground(Theme.TEXT);
    titleLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
    leftCol.add(titleLbl);
    leftCol.add(Box.createVerticalStrut(14));

    JPanel metaLine = new JPanel();
    metaLine.setOpaque(false);
    metaLine.setLayout(new BoxLayout(metaLine, BoxLayout.X_AXIS));
    metaLine.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (String part : List.of(item.duration(), String.valueOf(item.year()), item.rating())) {
      JLabel l = new JLabel(part);
      l.setFont(Theme.font(Font.BOLD, 16f));
      l.setForeground(Theme.TEXT);
      if (part.equals(item.rating())) {
        l.setIcon(Theme.icon(Theme.Icon.STAR, 15, Theme.INDIGO));
        l.setIconTextGap(6);
      }
      metaLine.add(l);
      metaLine.add(Box.createHorizontalStrut(22));
    }
    metaLine.add(Theme.badge(item.quality(), Theme.alpha(Theme.TEXT, 26), Theme.TEXT));
    metaLine.setMaximumSize(new Dimension(Integer.MAX_VALUE, metaLine.getPreferredSize().height));
    leftCol.add(metaLine);
    leftCol.add(Box.createVerticalStrut(26));

    leftCol.add(detailLabel("Genres"));
    JPanel genreRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    genreRow.setOpaque(false);
    genreRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    genreRow.setBorder(new EmptyBorder(0, -8, 0, 0));
    genreRow.add(glassChip(item.genre()));
    genreRow.add(glassChip(item.type()));
    genreRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, genreRow.getPreferredSize().height));
    leftCol.add(genreRow);
    leftCol.add(Box.createVerticalStrut(22));

    leftCol.add(detailLabel("Cast"));
    JPanel castRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    castRow.setOpaque(false);
    castRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    castRow.setBorder(new EmptyBorder(0, -8, 0, 0));
    for (String member : MediaCatalog.castFor(item)) {
      Theme.RoundedPanel chip = new Theme.RoundedPanel(999, Theme.alpha(Theme.TEXT, 26));
      chip.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 4));
      chip.setBorder(new EmptyBorder(0, 0, 0, 8));
      chip.add(smallProfileAvatar(member, 26, false));
      JLabel mLbl = new JLabel(member);
      mLbl.setFont(Theme.font(Font.BOLD, 13f));
      mLbl.setForeground(Theme.TEXT);
      chip.add(mLbl);
      castRow.add(chip);
    }
    castRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, castRow.getPreferredSize().height));
    leftCol.add(castRow);
    leftCol.add(Box.createVerticalStrut(22));

    leftCol.add(detailLabel("Summary"));
    JTextArea syn = new JTextArea(item.synopsis());
    syn.setEditable(false);
    syn.setFocusable(false);
    syn.setOpaque(false);
    syn.setLineWrap(true);
    syn.setWrapStyleWord(true);
    syn.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.1f));
    syn.setFont(Theme.font(Font.PLAIN, 15.5f));
    syn.setMaximumSize(new Dimension(640, 120));
    syn.setAlignmentX(Component.LEFT_ALIGNMENT);
    leftCol.add(syn);
    leftCol.add(Box.createVerticalStrut(28));

    JPanel actionRow = new JPanel();
    actionRow.setOpaque(false);
    actionRow.setLayout(new BoxLayout(actionRow, BoxLayout.X_AXIS));
    actionRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    String playLabel = selectedEpisode != null
        ? "Play " + selectedEpisode.code()
        : "Play " + (item.episodeCode() != null ? item.episodeCode() : "Now");
    Theme.PillButton playNow = new Theme.PillButton(playLabel, Theme.PillButton.Style.PRIMARY_GOLD);
    playNow.setFont(Theme.font(Font.BOLD, 14.5f));
    playNow.setBorder(new EmptyBorder(12, 22, 12, 26));
    playNow.withIcon(Theme.Icon.PLAY);
    playNow.addActionListener(e -> openPlayer(item));

    boolean inLib = libraryIds.contains(item.id());
    Theme.CircleIconButton libBtn = new Theme.CircleIconButton(inLib ? Theme.Icon.CHECK : Theme.Icon.PLUS, inLib ? "In Library" : "Add to Library", 46);
    libBtn.setActive(inLib);
    libBtn.addActionListener(e -> {
      boolean nowIn = !libraryIds.contains(item.id());
      if (nowIn) libraryIds.add(item.id()); else libraryIds.remove(item.id());
      libBtn.setKind(nowIn ? Theme.Icon.CHECK : Theme.Icon.PLUS);
      libBtn.setActive(nowIn);
      libBtn.setToolTipText(nowIn ? "In Library" : "Add to Library");
      saveLibrary();
    });

    boolean isWatched = watchedIds.contains(item.id());
    Theme.CircleIconButton watchBtn = new Theme.CircleIconButton(Theme.Icon.EYE, isWatched ? "Marked Watched" : "Mark as Watched", 46);
    watchBtn.setActive(isWatched);
    watchBtn.addActionListener(e -> {
      boolean now = !watchedIds.contains(item.id());
      if (now) watchedIds.add(item.id()); else watchedIds.remove(item.id());
      watchBtn.setActive(now);
      watchBtn.setToolTipText(now ? "Marked Watched" : "Mark as Watched");
    });

    Theme.CircleIconButton extBtn = new Theme.CircleIconButton(Theme.Icon.EXTERNAL, "Open sample stream in browser", 46);
    extBtn.addActionListener(e -> { if (item.sampleStreamUrl() != null) AutoUpdateClient.openUrl(item.sampleStreamUrl()); });

    actionRow.add(playNow);
    actionRow.add(Box.createHorizontalStrut(12));
    actionRow.add(libBtn);
    actionRow.add(Box.createHorizontalStrut(10));
    actionRow.add(watchBtn);
    actionRow.add(Box.createHorizontalStrut(10));
    actionRow.add(extBtn);
    actionRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, actionRow.getPreferredSize().height));
    leftCol.add(actionRow);

    // ---------- RIGHT PANEL (episodes or streams) ----------
    Theme.RoundedPanel rightPanel = new Theme.RoundedPanel(22, Theme.alpha(Theme.blend(Theme.BG, Theme.SURFACE, 0.35f), 222)) {
      @Override public Dimension getPreferredSize() {
        Container p = getParent();
        int pw = p != null && p.getWidth() > 0 ? p.getWidth() : 1200;
        return new Dimension(Math.max(420, Math.min(540, (int) (pw * 0.40))), 400);
      }
    };
    rightPanel.setLayout(new BorderLayout(0, 12));
    rightPanel.setBorder(new EmptyBorder(18, 16, 16, 16));

    boolean isSeries = "Series".equalsIgnoreCase(item.type());
    boolean showStreams = !isSeries || selectedEpisode != null;

    if (!showStreams) {
      JPanel epHeader = new JPanel();
      epHeader.setOpaque(false);
      epHeader.setLayout(new BoxLayout(epHeader, BoxLayout.Y_AXIS));

      JPanel seasonBar = new JPanel(new BorderLayout(8, 0));
      seasonBar.setOpaque(false);
      seasonBar.setAlignmentX(Component.LEFT_ALIGNMENT);
      Theme.CircleIconButton prevSeason = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT, "Previous season", 36);
      prevSeason.setEnabled(seasonPos > 0);
      prevSeason.addActionListener(e -> { if (seasonPos > 0) showDetailsPage(item, seasons.get(seasonPos - 1), null); });
      JLabel seasonTitle = new JLabel(season == 0 ? "Specials" : "Season " + season, SwingConstants.CENTER);
      seasonTitle.setFont(Theme.font(Font.BOLD, 16.5f));
      seasonTitle.setForeground(Theme.TEXT);
      Theme.CircleIconButton nextSeason = new Theme.CircleIconButton(Theme.Icon.CHEVRON_RIGHT, "Next season", 36);
      nextSeason.setEnabled(seasonPos >= 0 && seasonPos < seasons.size() - 1);
      nextSeason.addActionListener(e -> { if (seasonPos >= 0 && seasonPos < seasons.size() - 1) showDetailsPage(item, seasons.get(seasonPos + 1), null); });
      seasonBar.add(prevSeason, BorderLayout.WEST);
      seasonBar.add(seasonTitle, BorderLayout.CENTER);
      seasonBar.add(nextSeason, BorderLayout.EAST);
      epHeader.add(seasonBar);
      epHeader.add(Box.createVerticalStrut(12));

      JPanel epListHolder = new Theme.ScrollColumn();

      Runnable fillEpisodes = () -> {
        epListHolder.removeAll();
        String q = epQuery[0].toLowerCase();
        for (MediaCatalog.EpisodeItem ep : MediaCatalog.episodesFor(item, season)) {
          if (!q.isEmpty() && !ep.title().toLowerCase().contains(q) && !ep.code().toLowerCase().contains(q)) {
            continue;
          }
          Theme.RoundedPanel epCard = new Theme.RoundedPanel(16, new Color(0, 0, 0, 0));
          epCard.setLayout(new BorderLayout(14, 0));
          epCard.setBorder(new EmptyBorder(8, 8, 8, 10));
          epCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 92));
          epCard.setAlignmentX(Component.LEFT_ALIGNMENT);
          epCard.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

          JComponent thumb = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
              Graphics2D g2 = (Graphics2D) g.create();
              Theme.enableAA(g2);
              g2.clip(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 16, 16));
              paintArt(g2, item, -ep.episode() * 14, 0, getWidth() + 60, getHeight(), false);
              g2.setPaint(new GradientPaint(0, getHeight() * 0.4f, new Color(0, 0, 0, 0), 0, getHeight(), new Color(0, 0, 0, 190)));
              g2.fillRect(0, 0, getWidth(), getHeight());
              g2.setColor(Color.WHITE);
              g2.setFont(Theme.font(Font.BOLD, 11.5f));
              g2.drawString(shortCode(ep.code()), 9, getHeight() - 9);
              g2.dispose();
            }
          };
          thumb.setPreferredSize(new Dimension(128, 72));

          JPanel epMeta = new JPanel();
          epMeta.setOpaque(false);
          epMeta.setLayout(new BoxLayout(epMeta, BoxLayout.Y_AXIS));
          JLabel epName = new JLabel(ep.episode() + ". " + ep.title());
          epName.setFont(Theme.font(Font.BOLD, 14.5f));
          epName.setForeground(Theme.TEXT);
          JLabel epSub = new JLabel(ep.airDate() + "  ·  " + ep.duration());
          epSub.setFont(Theme.font(Font.PLAIN, 12f));
          epSub.setForeground(Theme.TEXT_MUTED);
          JLabel epDesc = new JLabel(ep.overview());
          epDesc.setFont(Theme.font(Font.PLAIN, 12.5f));
          epDesc.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.3f));
          epMeta.add(Box.createVerticalGlue());
          epMeta.add(epName);
          epMeta.add(Box.createVerticalStrut(3));
          epMeta.add(epSub);
          epMeta.add(Box.createVerticalStrut(4));
          epMeta.add(epDesc);
          epMeta.add(Box.createVerticalGlue());

          epCard.add(thumb, BorderLayout.WEST);
          epCard.add(epMeta, BorderLayout.CENTER);
          if (ep.watched()) {
            JPanel badgeWrap = new JPanel(new GridBagLayout());
            badgeWrap.setOpaque(false);
            badgeWrap.add(Theme.badge("Watched", Theme.GOLD, Theme.NAVY_TEXT, Theme.Icon.EYE));
            epCard.add(badgeWrap, BorderLayout.EAST);
          }

          epCard.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { epCard.setColors(Theme.alpha(Theme.TEXT, 18), null, null); }
            @Override public void mouseExited(MouseEvent e) { epCard.setColors(new Color(0, 0, 0, 0), null, null); }
            @Override public void mouseClicked(MouseEvent e) { showDetailsPage(item, season, ep); }
          });
          epListHolder.add(epCard);
          epListHolder.add(Box.createVerticalStrut(4));
        }
        if (epListHolder.getComponentCount() == 0) {
          JLabel none = new JLabel(metaPending ? "Loading episodes..." : (epQuery[0].isEmpty() ? "No episodes found." : "No episodes match."));
          none.setFont(Theme.font(Font.PLAIN, 13f));
          none.setForeground(Theme.TEXT_MUTED);
          none.setBorder(new EmptyBorder(6, 4, 0, 0));
          epListHolder.add(none);
        }
        epListHolder.revalidate();
        epListHolder.repaint();
      };

      JTextField epSearch = placeholderField("");
      epSearch.getDocument().addDocumentListener(new DocumentListener() {
        private void go() { epQuery[0] = epSearch.getText().trim(); fillEpisodes.run(); }
        @Override public void insertUpdate(DocumentEvent e) { go(); }
        @Override public void removeUpdate(DocumentEvent e) { go(); }
        @Override public void changedUpdate(DocumentEvent e) { go(); }
      });
      Theme.RoundedPanel epSearchWrap = searchPill(epSearch, "Search episodes", Integer.MAX_VALUE, 40, Theme.alpha(Theme.TEXT, 20));
      epSearchWrap.setPreferredSize(new Dimension(300, 40));
      epSearchWrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
      epSearchWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
      epHeader.add(epSearchWrap);

      fillEpisodes.run();
      rightPanel.add(epHeader, BorderLayout.NORTH);
      rightPanel.add(Theme.modernScroll(epListHolder, false), BorderLayout.CENTER);
    } else {
      JPanel streamHeader = new JPanel();
      streamHeader.setOpaque(false);
      streamHeader.setLayout(new BoxLayout(streamHeader, BoxLayout.Y_AXIS));

      JPanel headRow = new JPanel(new BorderLayout(10, 0));
      headRow.setOpaque(false);
      headRow.setAlignmentX(Component.LEFT_ALIGNMENT);
      if (isSeries && selectedEpisode != null) {
        Theme.CircleIconButton backToEps = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT, "Back to episodes", 36);
        backToEps.addActionListener(e -> showDetailsPage(item, season, null));
        headRow.add(backToEps, BorderLayout.WEST);
        JLabel epLbl = new JLabel(shortCode(selectedEpisode.code()) + "  ·  " + selectedEpisode.title());
        epLbl.setFont(Theme.font(Font.BOLD, 15.5f));
        epLbl.setForeground(Theme.TEXT);
        headRow.add(epLbl, BorderLayout.CENTER);
      } else {
        JLabel sTitle = new JLabel("Streams");
        sTitle.setFont(Theme.font(Font.BOLD, 17f));
        sTitle.setForeground(Theme.TEXT);
        headRow.add(sTitle, BorderLayout.WEST);
      }
      headRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
      streamHeader.add(headRow);
      streamHeader.add(Box.createVerticalStrut(12));

      JPanel streamList = new Theme.ScrollColumn();

      JPanel filterPills = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
      filterPills.setOpaque(false);
      filterPills.setAlignmentX(Component.LEFT_ALIGNMENT);
      filterPills.setBorder(new EmptyBorder(0, -6, 0, 0));

      List<MediaCatalog.StreamSource> allStreams = new ArrayList<>(MediaCatalog.streamsFor(
          item, selectedEpisode != null ? selectedEpisode.code() : null
      ));
      // Torrent streams have no URL; they are looked up here (identity, not record equality) on click.
      Map<MediaCatalog.StreamSource, StremioAddons.Stream> torrentOf = new java.util.IdentityHashMap<>();
      String[] streamsNote = {null};

      Runnable[] renderStreamsRef = new Runnable[1];
      renderStreamsRef[0] = () -> {
        streamList.removeAll();
        if (streamsNote[0] != null) {
          JLabel note = new JLabel(streamsNote[0]);
          note.setFont(Theme.font(Font.PLAIN, 12.5f));
          note.setForeground(Theme.TEXT_MUTED);
          note.setAlignmentX(Component.LEFT_ALIGNMENT);
          note.setBorder(new EmptyBorder(0, 2, 10, 0));
          streamList.add(note);
        }
        if (allStreams.isEmpty() && streamsNote[0] == null) {
          JLabel none = new JLabel("No playable streams for this title yet. Install a stream add-on in Add-ons.");
          none.setFont(Theme.font(Font.PLAIN, 13f));
          none.setForeground(Theme.TEXT_MUTED);
          streamList.add(none);
        }
        for (MediaCatalog.StreamSource src : allStreams) {
          if (!"All".equals(providerFilter[0]) && !src.provider().equalsIgnoreCase(providerFilter[0])) {
            continue;
          }
          Color base = Theme.alpha(Theme.TEXT, 14);
          Theme.RoundedPanel sCard = new Theme.RoundedPanel(16, base);
          sCard.setLayout(new BorderLayout(14, 0));
          sCard.setBorder(new EmptyBorder(12, 14, 12, 14));
          sCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 92));
          sCard.setAlignmentX(Component.LEFT_ALIGNMENT);
          sCard.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

          JPanel leftTag = new JPanel();
          leftTag.setOpaque(false);
          leftTag.setLayout(new BoxLayout(leftTag, BoxLayout.Y_AXIS));
          leftTag.setPreferredSize(new Dimension(92, 60));
          JLabel prov = new JLabel(src.provider());
          prov.setFont(Theme.font(Font.BOLD, 12f));
          prov.setForeground(Theme.GOLD);
          JLabel qual = new JLabel(src.quality());
          qual.setFont(Theme.font(Font.BOLD, 15f));
          qual.setForeground(Theme.TEXT);
          leftTag.add(Box.createVerticalGlue());
          leftTag.add(prov);
          leftTag.add(Box.createVerticalStrut(4));
          leftTag.add(qual);
          leftTag.add(Box.createVerticalGlue());

          JPanel info = new JPanel();
          info.setOpaque(false);
          info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
          JLabel nameLbl = new JLabel(src.title());
          nameLbl.setFont(Theme.font(Font.BOLD, 13.5f));
          nameLbl.setForeground(Theme.TEXT);
          JLabel detLbl = new JLabel(src.details());
          detLbl.setFont(Theme.font(Font.PLAIN, 12f));
          detLbl.setForeground(Theme.TEXT_MUTED);
          JPanel stats = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
          stats.setOpaque(false);
          stats.setAlignmentX(Component.LEFT_ALIGNMENT);
          JLabel sizeLbl = new JLabel(src.size());
          sizeLbl.setFont(Theme.font(Font.BOLD, 12f));
          sizeLbl.setForeground(Theme.EMERALD);
          sizeLbl.setIcon(Theme.icon(Theme.Icon.DISK, 13, Theme.EMERALD));
          sizeLbl.setIconTextGap(5);
          stats.add(sizeLbl);
          JLabel seedLbl = new JLabel(src.seeders() > 0 ? String.valueOf(src.seeders()) : (src.url() == null ? "Torrent" : "Direct"));
          seedLbl.setFont(Theme.font(Font.BOLD, 12f));
          seedLbl.setForeground(Theme.EMERALD);
          seedLbl.setIcon(Theme.icon(src.seeders() > 0 ? Theme.Icon.USER : Theme.Icon.LINK, 13, Theme.EMERALD));
          seedLbl.setIconTextGap(5);
          seedLbl.setBorder(new EmptyBorder(0, 14, 0, 0));
          stats.add(seedLbl);
          info.add(nameLbl);
          info.add(Box.createVerticalStrut(3));
          info.add(detLbl);
          info.add(Box.createVerticalStrut(5));
          info.add(stats);
          nameLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
          detLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

          JComponent playIc = Theme.iconLabel(Theme.Icon.PLAY_CIRCLE, 26, Theme.TEXT_MUTED);
          JPanel playWrap = new JPanel(new GridBagLayout());
          playWrap.setOpaque(false);
          playWrap.add(playIc);

          sCard.add(leftTag, BorderLayout.WEST);
          sCard.add(info, BorderLayout.CENTER);
          sCard.add(playWrap, BorderLayout.EAST);
          sCard.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) { sCard.setColors(Theme.alpha(Theme.TEXT, 28), null, null); }
            @Override public void mouseExited(MouseEvent e) { sCard.setColors(base, null, null); }
            @Override public void mouseClicked(MouseEvent e) {
              String playTitle = item.title() + (selectedEpisode != null ? " " + selectedEpisode.code() : "");
              StremioAddons.Stream torrent = torrentOf.get(src);
              if (torrent != null) playTorrent(playTitle, torrent);
              else playInApp(playTitle, src.provider()
                  + (src.quality() != null && !src.quality().isBlank() ? " \u00B7 " + src.quality() : ""), src.url(), null);
            }
          });
          sCard.setToolTipText(src.url() != null ? "Play: " + src.url() : "Stream torrent (" + src.details() + ")");
          streamList.add(sCard);
          streamList.add(Box.createVerticalStrut(8));
        }
        streamList.revalidate();
        streamList.repaint();
      };

      Runnable rebuildPills = () -> {
      filterPills.removeAll();
      List<String> providers = new ArrayList<>(List.of("All"));
      for (MediaCatalog.StreamSource src : allStreams) if (!providers.contains(src.provider())) providers.add(src.provider());
      if (!providers.contains(providerFilter[0])) providerFilter[0] = "All";
      for (String pf : providers) {
        Theme.ChipButton pb = new Theme.ChipButton(pf, pf.equals(providerFilter[0]));
        pb.setBorder(new EmptyBorder(7, 14, 7, 14));
        pb.setFont(Theme.font(Font.BOLD, 12.5f));
        pb.addActionListener(e -> {
          providerFilter[0] = pf;
          for (Component c : filterPills.getComponents()) {
            if (c instanceof Theme.ChipButton b) b.setActive(b.getText().equals(pf));
          }
          renderStreamsRef[0].run();
        });
        filterPills.add(pb);
      }
      filterPills.setMaximumSize(new Dimension(Integer.MAX_VALUE, filterPills.getPreferredSize().height));
      filterPills.revalidate();
      filterPills.repaint();
      };
      rebuildPills.run();
      streamHeader.add(filterPills);
      fetchAddonStreams(item, selectedEpisode, allStreams, torrentOf, streamsNote, () -> {
        rebuildPills.run();
        renderStreamsRef[0].run();
      });
      renderStreamsRef[0].run();

      rightPanel.add(streamHeader, BorderLayout.NORTH);
      rightPanel.add(Theme.modernScroll(streamList, false), BorderLayout.CENTER);
    }

    JPanel split = new JPanel(new BorderLayout(36, 0));
    split.setOpaque(false);
    split.setBorder(new EmptyBorder(14, 0, 0, 0));
    split.add(Theme.modernScroll(leftCol, false), BorderLayout.CENTER);
    split.add(rightPanel, BorderLayout.EAST);
    backdrop.add(split, BorderLayout.CENTER);

    putPage(backdrop, "Details");
    detailsItemId = item.id();
    customPage = false;
    jellyfin.invalidate();
    pageCards.show(pageHost, "Details");
    pageHost.revalidate();
    pageHost.repaint();
  }

  private void openPlayer(MediaCatalog.MediaCard item) {
    if (item.sampleStreamUrl() == null || item.sampleStreamUrl().isBlank()) {
      // Catalog titles have no built-in stream: streams come from add-ons on the Details page.
      if (item.id().equals(detailsItemId)) {
        JOptionPane.showMessageDialog(frame,
            "Pick a stream from the Streams list" + ("Series".equalsIgnoreCase(item.type()) ? " after choosing an episode" : "") + ".\n"
                + "If it's empty, install a stream add-on under Add-ons.", "CosmiStream", JOptionPane.INFORMATION_MESSAGE);
      } else {
        showDetailsPage(item, 1, null);
      }
      return;
    }
    playInApp(item.title() + (item.episodeCode() != null ? " " + item.episodeCode() : ""),
        item.type() + (item.year() > 0 ? " \u00B7 " + item.year() : ""), item.sampleStreamUrl(), null);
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
  private void playInApp(String title, String subtitle, PlayerOverlay.Source source, TorrentStreamer.Stream torrent,
                         PlayerOverlay.Context ctx) {
    String url = source == null ? null : source.url();
    if (url == null || url.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) {
      if (torrent != null) torrent.close();
      JOptionPane.showMessageDialog(frame, "There is no playable stream URL for \"" + title + "\".",
          "CosmiStream", JOptionPane.WARNING_MESSAGE);
      return;
    }
    jellyfin.music().stop();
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
      if (back != null) {
        frame.setContentPane(back);
        frame.revalidate();
        frame.repaint();
      } else {
        showShell();
      }
    });
    activePlayer = self[0];
    frame.setContentPane(activePlayer);
    frame.revalidate();
    frame.repaint();
    activePlayer.start();
  }

  // =========================================================================
  // 5. DISCOVER / LIBRARY / CALENDAR / IPTV / ADD-ONS
  // =========================================================================

  private JPanel pageRoot() {
    JPanel root = new JPanel(new BorderLayout(0, 20));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(TOP_INSET + 4, SIDE_PAD, 0, SIDE_PAD));
    return root;
  }

  private JComponent posterGrid(List<MediaCatalog.MediaCard> items, String emptyText) {
    Theme.WrapGrid grid = new Theme.WrapGrid(168, 304, 18);
    grid.setBorder(new EmptyBorder(0, 0, 40, 4));
    for (MediaCatalog.MediaCard item : items) {
      grid.add(buildPosterCard(item));
    }
    if (items.isEmpty()) {
      JLabel empty = new JLabel(emptyText);
      empty.setFont(Theme.font(Font.PLAIN, 15f));
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setBorder(new EmptyBorder(24, 4, 0, 0));
      grid.add(empty);
    }
    return Theme.modernScroll(grid, false);
  }

  private static final String[] SORT_OPTIONS = {"Recent", "Title", "Rating", "Year"};

  /** Segmented control: one rounded track, the selected segment tinted with the accent. */
  private JComponent segmented(String[] options, String selected, java.util.function.Consumer<String> onPick) {
    Theme.RoundedPanel track = new Theme.RoundedPanel(999, Theme.SURFACE);
    track.setLayout(new FlowLayout(FlowLayout.LEFT, 0, 0));
    track.setBorder(new EmptyBorder(4, 4, 4, 4));
    for (String opt : options) {
      boolean sel = opt.equals(selected);
      JLabel seg = new JLabel(opt, SwingConstants.CENTER) {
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
      seg.setBorder(new EmptyBorder(8, 20, 8, 20));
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
    JLabel l = new JLabel("<html><span style='color:" + Theme.toHex(Theme.TEXT_MUTED) + "'>" + prefix + "</span>&nbsp;" + selected + "</html>");
    l.setFont(Theme.font(Font.BOLD, 13f));
    l.setForeground(Theme.TEXT);
    l.setIcon(Theme.icon(Theme.Icon.CHEVRON_DOWN, 14, Theme.TEXT_MUTED));
    l.setHorizontalTextPosition(SwingConstants.LEFT);
    l.setIconTextGap(10);
    Theme.RoundedPanel wrap = new Theme.RoundedPanel(999, Theme.SURFACE);
    wrap.setLayout(new BorderLayout());
    wrap.setBorder(new EmptyBorder(10, 18, 10, 16));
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
    Theme.RoundedPanel chip = new Theme.RoundedPanel(999, on ? Theme.alpha(Theme.GOLD, 52) : Theme.SURFACE);
    chip.setLayout(new BorderLayout());
    chip.setBorder(new EmptyBorder(10, 16, 10, 18));
    JLabel l = new JLabel(label);
    l.setFont(Theme.font(Font.BOLD, 13f));
    l.setForeground(on ? Theme.GOLD : Theme.TEXT);
    l.setIcon(Theme.icon(on ? Theme.Icon.CHECK : Theme.Icon.EYE, 15, on ? Theme.GOLD : Theme.TEXT_MUTED));
    l.setIconTextGap(8);
    chip.add(l, BorderLayout.CENTER);
    chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    chip.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { if (!on) chip.setColors(Theme.SURFACE_ALT, null, null); }
      @Override public void mouseExited(MouseEvent e) { if (!on) chip.setColors(Theme.SURFACE, null, null); }
      @Override public void mouseClicked(MouseEvent e) { onToggle.accept(!on); }
    });
    return chip;
  }

  private static boolean matchesType(MediaCatalog.MediaCard item, String type) {
    if ("Movies".equals(type)) return "Movie".equalsIgnoreCase(item.type());
    if ("Series".equals(type)) return "Series".equalsIgnoreCase(item.type());
    return true;
  }

  /** Recent = most recently added first (insertion order reversed); others by title / rating / year. */
  private static void sortItems(List<MediaCatalog.MediaCard> items, String sort, List<String> recentOrder) {
    switch (sort) {
      case "Title" -> items.sort(Comparator.comparing(MediaCatalog.MediaCard::title, String.CASE_INSENSITIVE_ORDER));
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
    bar.setBorder(new EmptyBorder(0, -10, 0, 0));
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
    bar.add(segmented(new String[]{"All", "Movies", "Series"}, discoverType, v -> { discoverType = v; rebuildDiscoverPage(); }));
    bar.add(popupButton("Genre:", new String[]{"All", "Sci-Fi", "Fantasy", "Animation", "Action", "Comedy"}, discoverFilter,
        v -> { discoverFilter = v; rebuildDiscoverPage(); }));
    bar.add(popupButton("Sort:", SORT_OPTIONS, discoverSort, v -> { discoverSort = v; rebuildDiscoverPage(); }));
    bar.add(toggleChip("Hide watched", discoverHideWatched, on -> { discoverHideWatched = on; rebuildDiscoverPage(); }));
    top.add(bar);

    String q = searchQuery.toLowerCase();
    List<MediaCatalog.MediaCard> items = new ArrayList<>();
    List<MediaCatalog.MediaCard> pool = new ArrayList<>(MediaCatalog.CATALOG);
    Set<String> poolIds = new java.util.HashSet<>();
    for (MediaCatalog.MediaCard c : pool) poolIds.add(c.id());
    // Remote search hits match by title on Cinemeta's side, so they skip the local text filter.
    Set<String> remoteHits = new java.util.HashSet<>();
    if (!searchQuery.isEmpty() && searchQuery.equals(searchResultsFor)) {
      for (MediaCatalog.MediaCard c : searchResults) {
        remoteHits.add(c.id());
        if (poolIds.add(c.id())) pool.add(c);
      }
    }
    for (MediaCatalog.MediaCard item : pool) {
      boolean matchesGenre = "All".equals(discoverFilter) || item.genre().equalsIgnoreCase(discoverFilter);
      boolean matchesQuery = q.isEmpty()
          || remoteHits.contains(item.id())
          || item.title().toLowerCase().contains(q)
          || item.genre().toLowerCase().contains(q)
          || item.synopsis().toLowerCase().contains(q);
      if (discoverHideWatched && watchedIds.contains(item.id())) continue;
      if (matchesType(item, discoverType) && matchesGenre && matchesQuery) items.add(item);
    }
    List<String> catalogOrder = new ArrayList<>();
    for (MediaCatalog.MediaCard c : pool) catalogOrder.add(0, c.id());
    sortItems(items, discoverSort, catalogOrder);

    root.add(top, BorderLayout.NORTH);
    root.add(posterGrid(items, searchQuery.isEmpty() ? "No titles match these filters." : "No titles match \"" + searchQuery + "\"."), BorderLayout.CENTER);
    return root;
  }

  private JComponent buildLibraryPage() {
    JPanel root = pageRoot();

    JPanel bar = filterBar();
    bar.add(segmented(new String[]{"All", "Movies", "Series"}, libraryTypeFilter, v -> { libraryTypeFilter = v; navigateTo("Library"); }));
    bar.add(popupButton("Sort:", SORT_OPTIONS, librarySort, v -> { librarySort = v; navigateTo("Library"); }));
    bar.add(toggleChip("Hide watched", libraryHideWatched, on -> { libraryHideWatched = on; navigateTo("Library"); }));

    List<MediaCatalog.MediaCard> items = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    for (String id : libraryIds) {
      MediaCatalog.MediaCard item = MediaCatalog.byId(id);
      if (item == null) {
        if (id.matches("tt\\d+") && libraryLookups.add(id)) missing.add(id);
        continue;
      }
      if (!matchesType(item, libraryTypeFilter)) continue;
      if (libraryHideWatched && watchedIds.contains(item.id())) continue;
      items.add(item);
    }
    sortItems(items, librarySort, new ArrayList<>(libraryIds));
    if (!missing.isEmpty()) {
      Thread t = new Thread(() -> {
        boolean any = false;
        for (String id : missing) {
          try {
            Cinemeta.Meta meta = Cinemeta.metaAnyType(id);
            MediaCatalog.META.put(id, meta);
            any = true;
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
    root.add(posterGrid(items, "Nothing here yet for " + profile + ". Add titles with the + button."), BorderLayout.CENTER);
    return root;
  }

  /** Monthly calendar grid with release chips on air dates. */
  private JComponent buildCalendarPage() {
    JPanel root = pageRoot();
    root.setBorder(new EmptyBorder(TOP_INSET + 4, SIDE_PAD, 28, SIDE_PAD));

    JPanel header = new JPanel(new BorderLayout());
    header.setOpaque(false);
    JPanel titleBox = pageTitle("Calendar", "Upcoming episodes from your library");
    header.add(titleBox, BorderLayout.WEST);

    YearMonth prevM = calendarMonth.minusMonths(1);
    YearMonth nextM = calendarMonth.plusMonths(1);
    JPanel monthNav = new JPanel(new FlowLayout(FlowLayout.CENTER, 16, 0));
    monthNav.setOpaque(false);
    Theme.CircleIconButton prevBtn = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT,
        prevM.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH), 38);
    prevBtn.addActionListener(e -> { calendarMonth = prevM; putPage(buildCalendarPage(), "Calendar"); navigateTo("Calendar"); });
    Theme.CircleIconButton nextBtn = new Theme.CircleIconButton(Theme.Icon.CHEVRON_RIGHT,
        nextM.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH), 38);
    nextBtn.addActionListener(e -> { calendarMonth = nextM; putPage(buildCalendarPage(), "Calendar"); navigateTo("Calendar"); });
    JPanel monthLbls = new JPanel();
    monthLbls.setOpaque(false);
    monthLbls.setLayout(new BoxLayout(monthLbls, BoxLayout.Y_AXIS));
    JLabel yearLbl = new JLabel(String.valueOf(calendarMonth.getYear()));
    yearLbl.setFont(Theme.font(Font.BOLD, 12.5f));
    yearLbl.setForeground(Theme.TEXT_MUTED);
    yearLbl.setAlignmentX(Component.CENTER_ALIGNMENT);
    JLabel monthLbl = new JLabel(calendarMonth.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
    monthLbl.setFont(Theme.font(Font.BOLD, 22f));
    monthLbl.setForeground(Theme.TEXT);
    monthLbl.setAlignmentX(Component.CENTER_ALIGNMENT);
    monthLbls.add(yearLbl);
    monthLbls.add(monthLbl);
    monthLbls.setPreferredSize(new Dimension(150, monthLbls.getPreferredSize().height));
    monthNav.add(prevBtn);
    monthNav.add(monthLbls);
    monthNav.add(nextBtn);

    Theme.PillButton todayBtn = new Theme.PillButton("Today", Theme.PillButton.Style.SUBTLE).compact();
    todayBtn.addActionListener(e -> { calendarMonth = YearMonth.now(); putPage(buildCalendarPage(), "Calendar"); navigateTo("Calendar"); });
    JPanel east = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
    east.setOpaque(false);
    east.add(monthNav);
    east.add(todayBtn);
    JPanel eastWrap = new JPanel(new GridBagLayout());
    eastWrap.setOpaque(false);
    eastWrap.add(east);
    header.add(eastWrap, BorderLayout.EAST);

    LocalDate today = LocalDate.now();
    Map<LocalDate, List<MediaCatalog.CalendarSlot>> byDate = new LinkedHashMap<>();
    for (MediaCatalog.CalendarSlot slot : MediaCatalog.CALENDAR) {
      byDate.computeIfAbsent(today.plusDays(slot.dayOffset()), k -> new ArrayList<>()).add(slot);
    }

    JPanel calContainer = new JPanel(new BorderLayout(0, 10));
    calContainer.setOpaque(false);

    JPanel daysHeader = new JPanel(new GridLayout(1, 7, 8, 0));
    daysHeader.setOpaque(false);
    for (DayOfWeek dow : DayOfWeek.values()) {
      JLabel dLbl = new JLabel(dow.getDisplayName(TextStyle.FULL, Locale.ENGLISH), SwingConstants.CENTER);
      dLbl.setFont(Theme.font(Font.BOLD, 13f));
      dLbl.setForeground(Theme.TEXT_MUTED);
      daysHeader.add(dLbl);
    }
    calContainer.add(daysHeader, BorderLayout.NORTH);

    JPanel grid = new JPanel(new GridLayout(6, 7, 8, 8));
    grid.setOpaque(false);
    LocalDate firstOfMonth = calendarMonth.atDay(1);
    int leadEmpty = firstOfMonth.getDayOfWeek().getValue() - 1;
    LocalDate gridStart = firstOfMonth.minusDays(leadEmpty);

    for (int cellIdx = 0; cellIdx < 42; cellIdx++) {
      LocalDate d = gridStart.plusDays(cellIdx);
      boolean inMonth = d.getMonth() == calendarMonth.getMonth();
      boolean isToday = d.equals(today);
      Color cellFill = inMonth ? Theme.blend(Theme.BG, Theme.SURFACE, 0.8f) : Theme.blend(Theme.BG, Theme.SURFACE, 0.3f);
      Theme.RoundedPanel cell = new Theme.RoundedPanel(16, cellFill);
      cell.setLayout(new BorderLayout(0, 4));
      cell.setBorder(new EmptyBorder(8, 8, 8, 8));

      String dayStr = String.valueOf(d.getDayOfMonth());
      JComponent num = new JComponent() {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setFont(Theme.font(Font.BOLD, 13f));
          FontMetrics fm = g2.getFontMetrics();
          if (isToday) {
            g2.setColor(Theme.GOLD);
            g2.fillOval(0, 0, 26, 26);
            g2.setColor(Theme.NAVY_TEXT);
            g2.drawString(dayStr, (26 - fm.stringWidth(dayStr)) / 2, (26 + fm.getAscent() - fm.getDescent()) / 2);
          } else {
            g2.setColor(inMonth ? Theme.TEXT : Theme.TEXT_DIM);
            g2.drawString(dayStr, 6, (26 + fm.getAscent() - fm.getDescent()) / 2);
          }
          g2.dispose();
        }
      };
      num.setPreferredSize(new Dimension(30, 26));
      cell.add(num, BorderLayout.NORTH);

      List<MediaCatalog.CalendarSlot> slots = byDate.get(d);
      if (slots != null && !slots.isEmpty()) {
        JPanel slotCol = new JPanel();
        slotCol.setOpaque(false);
        slotCol.setLayout(new BoxLayout(slotCol, BoxLayout.Y_AXIS));
        for (MediaCatalog.CalendarSlot slot : slots) {
          Theme.RoundedPanel chip = new Theme.RoundedPanel(10, Theme.alpha(slot.accent(), 215));
          chip.setLayout(new BorderLayout());
          chip.setBorder(new EmptyBorder(4, 8, 4, 6));
          chip.setAlignmentX(Component.LEFT_ALIGNMENT);
          chip.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
          chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
          JLabel sLbl = new JLabel(slot.showTitle() + "  " + shortCode(slot.episodeCode()));
          sLbl.setFont(Theme.font(Font.BOLD, 11f));
          sLbl.setForeground(Color.WHITE);
          chip.add(sLbl, BorderLayout.CENTER);
          chip.setToolTipText(slot.showTitle() + " " + slot.episodeCode() + " - " + slot.episodeTitle() + " (" + slot.airTime() + ")");
          chip.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
              MediaCatalog.CATALOG.stream()
                  .filter(c -> c.title().equalsIgnoreCase(slot.showTitle()))
                  .findFirst()
                  .ifPresent(card -> showDetailsPage(card, 1, null));
            }
          });
          slotCol.add(chip);
          slotCol.add(Box.createVerticalStrut(4));
        }
        cell.add(slotCol, BorderLayout.CENTER);
      }
      grid.add(cell);
    }
    calContainer.add(grid, BorderLayout.CENTER);

    root.add(header, BorderLayout.NORTH);
    root.add(calContainer, BorderLayout.CENTER);
    return root;
  }

  private static final String IPTV_PRESET_SCIENCE = "https://iptv-org.github.io/iptv/categories/science.m3u";
  private static final int IPTV_MAX_CHANNELS = 300;
  private String iptvStatus = "";
  private boolean iptvLoading = false;
  /** Incremented per playlist load; only the newest load may publish its result. */
  private int iptvLoadGen = 0;
  /** Streams added by hand with "Add stream URL"; kept across playlist reloads. */
  private final List<MediaCatalog.IptvItem> iptvCustom = new ArrayList<>();
  /** Status line of the currently built Live TV page, updated in place (no page rebuild). */
  private JLabel iptvStatusLabel;
  /** What the playlist field shows when the page is (re)built. */
  private String iptvFieldText;

  /** Parses an M3U/M3U8 playlist: #EXTINF name + group-title + following http(s) URL (capped). */
  static List<MediaCatalog.IptvItem> parseM3u(String text, int max) {
    List<MediaCatalog.IptvItem> out = new ArrayList<>();
    java.util.regex.Pattern groupP = java.util.regex.Pattern.compile("group-title=\"([^\"]*)\"");
    String pendingName = null;
    String pendingGroup = null;
    for (String raw : text.split("\\r?\\n")) {
      String line = raw.trim();
      if (line.isEmpty()) continue;
      if (line.startsWith("#EXTINF")) {
        int comma = extinfNameComma(line);
        pendingName = comma >= 0 ? line.substring(comma + 1).trim() : "Channel";
        java.util.regex.Matcher gm = groupP.matcher(line);
        pendingGroup = gm.find() && !gm.group(1).isBlank() ? gm.group(1).split(";")[0].trim() : "Live";
      } else if (!line.startsWith("#")) {
        if (line.startsWith("http://") || line.startsWith("https://")) {
          String name = pendingName != null && !pendingName.isEmpty() ? pendingName : "Channel " + (out.size() + 1);
          out.add(new MediaCatalog.IptvItem(name, pendingGroup != null ? pendingGroup : "Live", "", "", line));
          if (out.size() >= max) break;
        }
        pendingName = null;
        pendingGroup = null;
      }
    }
    return out;
  }

  /** Index of the comma ending the #EXTINF attributes (first comma outside quotes), or -1. */
  static int extinfNameComma(String line) {
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (c == '"') quoted = !quoted;
      else if (c == ',' && !quoted) return i;
    }
    return -1;
  }

  private void rebuildIptvChannels(List<MediaCatalog.IptvItem> playlist) {
    iptvChannels.clear();
    iptvChannels.addAll(iptvCustom);
    iptvChannels.addAll(MediaCatalog.SAMPLE_IPTV);
    if (playlist != null) iptvChannels.addAll(playlist);
  }

  /** Downloads and parses the playlist in the background, then rebuilds the Live TV page. */
  private void loadM3uPlaylist(String url, boolean navigate) {
    iptvFieldText = url == null ? "" : url;
    if (url == null || url.isBlank()) {
      // Empty field = forget the saved playlist.
      iptvLoadGen++;
      iptvLoading = false;
      prefs.remove("iptv.m3u");
      savePrefs();
      rebuildIptvChannels(null);
      iptvStatus = "Playlist cleared.";
      refreshIptvPage(navigate);
      return;
    }
    if (!(url.startsWith("https://") || url.startsWith("http://"))) {
      iptvStatus = "Playlist URL must start with https:// or http://";
      refreshIptvPage(navigate);
      return;
    }
    int gen = ++iptvLoadGen;
    iptvLoading = true;
    iptvStatus = "Loading playlist...";
    refreshIptvPage(navigate);
    Thread t = new Thread(() -> {
      String status;
      List<MediaCatalog.IptvItem> parsed = null;
      try {
        java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
            .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
            .connectTimeout(java.time.Duration.ofSeconds(12)).build();
        java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
            .timeout(java.time.Duration.ofSeconds(25)).header("User-Agent", "CosmiStream").GET().build();
        java.net.http.HttpResponse<String> resp = client.send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() / 100 != 2) {
          status = "Could not load playlist (HTTP " + resp.statusCode() + ").";
        } else {
          parsed = parseM3u(resp.body(), IPTV_MAX_CHANNELS);
          status = parsed.isEmpty() ? "No channels found in that playlist."
              : "Loaded " + parsed.size() + " channels" + (parsed.size() >= IPTV_MAX_CHANNELS ? " (first " + IPTV_MAX_CHANNELS + ")" : "") + ".";
        }
      } catch (Exception ex) {
        status = "Could not load playlist: " + (ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
      }
      List<MediaCatalog.IptvItem> result = parsed;
      String finalStatus = status;
      SwingUtilities.invokeLater(() -> {
        if (gen != iptvLoadGen) return; // a newer load (or a clear) superseded this one
        iptvLoading = false;
        iptvStatus = finalStatus;
        if (result != null && !result.isEmpty()) {
          rebuildIptvChannels(result);
          // Remember the playlist only once it actually loaded, so a typo isn't refetched every start.
          prefs.setProperty("iptv.m3u", url);
          savePrefs();
        }
        refreshIptvPage(false);
      });
    }, "cosmistream-m3u-load");
    t.setDaemon(true);
    t.start();
  }

  private void refreshIptvPage(boolean navigate) {
    if (pageMap.isEmpty()) return;
    putPage(buildIptvPage(), "IPTV");
    if (navigate || "IPTV".equals(activePage)) navigateTo("IPTV");
  }

  private void playChannel(MediaCatalog.IptvItem ch) {
    playInApp(ch.name(), "Live TV", ch.streamUrl(), null);
  }

  private static boolean isBadIptvStatus(String s) {
    return s.startsWith("Could not") || s.startsWith("Playback failed") || s.startsWith("mpv is not")
        || s.startsWith("No ") || s.startsWith("Playlist URL");
  }

  private void updateIptvStatusLabel() {
    if (iptvStatusLabel == null) return;
    iptvStatusLabel.setText(iptvStatus.isEmpty() ? " " : iptvStatus);
    iptvStatusLabel.setForeground(isBadIptvStatus(iptvStatus) ? Theme.DANGER : Theme.TEXT_MUTED);
  }

  private JComponent buildIptvPage() {
    JPanel root = pageRoot();

    JPanel north = new JPanel();
    north.setOpaque(false);
    north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));

    JPanel head = new JPanel(new BorderLayout());
    head.setOpaque(false);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.add(pageTitle("Live TV", "Load an M3U playlist; channels play in mpv"), BorderLayout.WEST);
    Theme.PillButton addBtn = new Theme.PillButton("Add stream URL", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.PLUS);
    addBtn.addActionListener(e -> {
      String url = JOptionPane.showInputDialog(frame, "Enter a single live stream URL (http/https, e.g. .m3u8):");
      if (url != null && (url.trim().startsWith("http://") || url.trim().startsWith("https://"))) {
        MediaCatalog.IptvItem custom = new MediaCatalog.IptvItem("Custom Stream", "User", "", "", url.trim());
        iptvCustom.add(0, custom);
        iptvChannels.add(0, custom);
        refreshIptvPage(true);
      }
    });
    JPanel addWrap = new JPanel(new GridBagLayout());
    addWrap.setOpaque(false);
    addWrap.add(addBtn);
    head.add(addWrap, BorderLayout.EAST);
    head.setMaximumSize(new Dimension(Integer.MAX_VALUE, head.getPreferredSize().height));
    north.add(head);
    north.add(Box.createVerticalStrut(18));

    // Playlist loader row
    JPanel loader = new JPanel();
    loader.setOpaque(false);
    loader.setLayout(new BoxLayout(loader, BoxLayout.X_AXIS));
    loader.setAlignmentX(Component.LEFT_ALIGNMENT);
    JTextField m3uField = placeholderField(iptvFieldText != null ? iptvFieldText : prefs.getProperty("iptv.m3u", ""));
    Theme.RoundedPanel fieldWrap = new Theme.RoundedPanel(999, Theme.SURFACE);
    fieldWrap.setLayout(new BorderLayout(10, 0));
    fieldWrap.setBorder(new EmptyBorder(0, 18, 0, 18));
    m3uField.setOpaque(false);
    m3uField.setBorder(BorderFactory.createEmptyBorder());
    m3uField.setForeground(Theme.TEXT);
    m3uField.setCaretColor(Theme.GOLD);
    m3uField.setFont(Theme.font(Font.PLAIN, 14f));
    m3uField.putClientProperty("placeholder", "M3U playlist URL (https://...)");
    fieldWrap.add(Theme.iconLabel(Theme.Icon.LINK, 17, Theme.TEXT_MUTED), BorderLayout.WEST);
    fieldWrap.add(m3uField, BorderLayout.CENTER);
    fieldWrap.setPreferredSize(new Dimension(520, 44));
    fieldWrap.setMaximumSize(new Dimension(640, 44));
    Theme.PillButton loadBtn = new Theme.PillButton(iptvLoading ? "Loading..." : "Load", Theme.PillButton.Style.PRIMARY_GOLD).withIcon(Theme.Icon.DOWNLOAD);
    loadBtn.setEnabled(!iptvLoading);
    loadBtn.addActionListener(e -> loadM3uPlaylist(m3uField.getText().trim(), false));
    m3uField.addActionListener(e -> { if (!iptvLoading) loadM3uPlaylist(m3uField.getText().trim(), false); });
    Theme.PillButton presetBtn = new Theme.PillButton("iptv-org: Science", Theme.PillButton.Style.GLASS).withIcon(Theme.Icon.GLOBE);
    presetBtn.setEnabled(!iptvLoading);
    presetBtn.setToolTipText(IPTV_PRESET_SCIENCE);
    presetBtn.addActionListener(e -> loadM3uPlaylist(IPTV_PRESET_SCIENCE, false));
    loader.add(fieldWrap);
    loader.add(Box.createHorizontalStrut(10));
    loader.add(loadBtn);
    loader.add(Box.createHorizontalStrut(10));
    loader.add(presetBtn);
    loader.add(Box.createHorizontalGlue());
    loader.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
    north.add(loader);
    north.add(Box.createVerticalStrut(10));
    JLabel st = new JLabel();
    st.setFont(Theme.font(Font.BOLD, 13f));
    st.setAlignmentX(Component.LEFT_ALIGNMENT);
    st.setBorder(new EmptyBorder(0, 8, 0, 0));
    north.add(st);
    iptvStatusLabel = st;
    updateIptvStatusLabel();

    Theme.ScrollColumn list = new Theme.ScrollColumn();
    list.setBorder(new EmptyBorder(0, 0, 40, 4));
    for (MediaCatalog.IptvItem ch : iptvChannels) {
      Theme.RoundedPanel row = new Theme.RoundedPanel(20, Theme.SURFACE);
      row.setLayout(new BorderLayout(18, 0));
      row.setBorder(new EmptyBorder(12, 14, 12, 18));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 80));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      row.setToolTipText(ch.streamUrl());

      JPanel info = new JPanel();
      info.setOpaque(false);
      info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
      JPanel titleRow = new JPanel();
      titleRow.setOpaque(false);
      titleRow.setLayout(new BoxLayout(titleRow, BoxLayout.X_AXIS));
      titleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
      JLabel name = new JLabel(ch.name());
      name.setFont(Theme.font(Font.BOLD, 16f));
      name.setForeground(Theme.TEXT);
      titleRow.add(name);
      titleRow.add(Box.createHorizontalStrut(10));
      titleRow.add(Theme.badge("LIVE", Theme.alpha(Theme.DANGER, 50), Theme.blend(Theme.DANGER, Theme.TEXT, 0.3f)));
      titleRow.add(Box.createHorizontalStrut(6));
      titleRow.add(Theme.badge(ch.group(), Theme.alpha(Theme.INDIGO, 56), Theme.blend(Theme.INDIGO, Theme.TEXT, 0.5f)));
      String host = ch.streamUrl().replaceFirst("^https?://", "").replaceFirst("/.*$", "");
      String sub = ch.nowPlaying() == null || ch.nowPlaying().isBlank() ? host
          : ch.nowPlaying() + (ch.nextPlaying() == null || ch.nextPlaying().isBlank() ? "" : "    \u00B7    Next: " + ch.nextPlaying()) + "    \u00B7    " + host;
      JLabel epg = new JLabel(sub);
      epg.setFont(Theme.font(Font.PLAIN, 13f));
      epg.setForeground(Theme.TEXT_MUTED);
      epg.setAlignmentX(Component.LEFT_ALIGNMENT);
      info.add(Box.createVerticalGlue());
      info.add(titleRow);
      info.add(Box.createVerticalStrut(6));
      info.add(epg);
      info.add(Box.createVerticalGlue());

      Theme.PillButton watch = new Theme.PillButton("Watch", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLAY);
      watch.addActionListener(e -> playChannel(ch));
      JPanel watchWrap = new JPanel(new GridBagLayout());
      watchWrap.setOpaque(false);
      watchWrap.add(watch);

      row.add(Theme.iconTile(Theme.Icon.TV, 52, Theme.GOLD), BorderLayout.WEST);
      row.add(info, BorderLayout.CENTER);
      row.add(watchWrap, BorderLayout.EAST);
      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { row.setColors(Theme.SURFACE_ALT, null, null); }
        @Override public void mouseExited(MouseEvent e) { row.setColors(Theme.SURFACE, null, null); }
        @Override public void mouseClicked(MouseEvent e) { playChannel(ch); }
      });
      list.add(row);
      list.add(Box.createVerticalStrut(10));
    }

    root.add(north, BorderLayout.NORTH);
    root.add(Theme.modernScroll(list, false), BorderLayout.CENTER);
    return root;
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
    List<String> typeOpts = new ArrayList<>(List.of("All"));
    if (web) {
      for (MediaCatalog.WebSourceItem s : webSources) if (!typeOpts.contains(s.category())) typeOpts.add(s.category());
    } else {
      for (MediaCatalog.AddonItem a : addons) for (String c : a.caps()) if (!typeOpts.contains(titleCase(c))) typeOpts.add(titleCase(c));
    }
    if (!typeOpts.contains(addonTypeFilter)) addonTypeFilter = "All";

    JPanel leftBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    leftBar.setOpaque(false);
    leftBar.setBorder(new EmptyBorder(0, -10, 0, 0));
    leftBar.add(dropdownPill(new String[]{"Installed", "Web Sources", "Community", "Stremio Addons"}, addonTab, 210, v -> {
      addonTab = v;
      addonTypeFilter = "All";
      putPage(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    }));
    leftBar.add(dropdownPill(typeOpts.toArray(new String[0]), addonTypeFilter, 170, v -> {
      addonTypeFilter = v;
      putPage(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    }));

    JPanel rightBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
    rightBar.setOpaque(false);
    Theme.PillButton addAddonBtn = new Theme.PillButton(web ? "Add web source" : "Add addon", Theme.PillButton.Style.PRIMARY_GOLD)
        .withIcon(Theme.Icon.PLUS);
    addAddonBtn.setBorder(new EmptyBorder(11, 18, 11, 22));
    addAddonBtn.addActionListener(e -> {
      if (web) openAddWebSourceModal(); else openAddAddonModal();
    });
    JTextField sField = placeholderField(addonSearch);
    sField.addActionListener(e -> {
      addonSearch = sField.getText().trim();
      putPage(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    });
    Theme.RoundedPanel sWrap = searchPill(sField, web ? "Search sources" : "Search addons", 250, 42, Theme.SURFACE);
    rightBar.add(addAddonBtn);
    rightBar.add(sWrap);

    top.add(leftBar, BorderLayout.WEST);
    top.add(rightBar, BorderLayout.EAST);

    Theme.ScrollColumn list = new Theme.ScrollColumn();
    list.setBorder(new EmptyBorder(0, 0, 40, 4));

    String q = addonSearch.toLowerCase();
    if (web) {
      for (int i = 0; i < webSources.size(); i++) {
        final int idx = i;
        MediaCatalog.WebSourceItem src = webSources.get(i);
        boolean qMatch = q.isEmpty() || src.name().toLowerCase().contains(q) || src.category().toLowerCase().contains(q) || src.description().toLowerCase().contains(q);
        boolean tMatch = "All".equals(addonTypeFilter) || src.category().equals(addonTypeFilter);
        if (!qMatch || !tMatch) continue;

        Theme.PillButton openBtn = new Theme.PillButton("Open", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.EXTERNAL);
        openBtn.setHorizontalTextPosition(SwingConstants.LEADING);
        openBtn.addActionListener(e -> AutoUpdateClient.openUrl(src.url()));
        List<JComponent> controls = new ArrayList<>();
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
            "Web page", src.description(), controls));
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
          uninst.setBorder(new EmptyBorder(9, 26, 9, 26));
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
          cfg.setBorder(new EmptyBorder(9, 26, 9, 26));
          cfg.addActionListener(e -> openJellyfinSettings());
          list.add(addonCard(Theme.Icon.TV, "Jellyfin", "server",
              List.of(on ? "Connected" : "Not connected"), "Library  \u00B7  Streams  \u00B7  Music  \u00B7  Photos  \u00B7  Books",
              jellyfin.statusLine(), List.of(cfg)));
          list.add(Box.createVerticalStrut(12));
          continue;
        }

        List<JComponent> controls = new ArrayList<>();
        if (addon.installed()) {
          Theme.ToggleSwitch toggle = new Theme.ToggleSwitch(addon.enabled(), on ->
              addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), addon.category(), true, on))
          );
          toggle.setToolTipText("Enable / disable");
          controls.add(toggle);
          Theme.PillButton uninst = new Theme.PillButton("Uninstall", Theme.PillButton.Style.OUTLINE);
          uninst.setBorder(new EmptyBorder(9, 26, 9, 26));
          uninst.addActionListener(e -> {
            addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), "Community", false, false));
            putPage(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
          controls.add(uninst);
        } else {
          Theme.PillButton inst = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD);
          inst.setBorder(new EmptyBorder(9, 34, 9, 34));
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
      empty.setBorder(new EmptyBorder(20, 4, 0, 0));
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
    row.setBorder(new EmptyBorder(18, 18, 18, 22));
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
    JLabel nameLbl = new JLabel(name);
    nameLbl.setFont(Theme.font(Font.BOLD, 18f));
    nameLbl.setForeground(Theme.TEXT);
    JLabel verLbl = new JLabel(version);
    verLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    verLbl.setForeground(Theme.TEXT_MUTED);
    nameRow.add(nameLbl);
    nameRow.add(Box.createHorizontalStrut(10));
    nameRow.add(verLbl);
    for (String t : tags) {
      nameRow.add(Box.createHorizontalStrut(8));
      nameRow.add(Theme.badge(t, Theme.SURFACE_ALT, Theme.TEXT_MUTED));
    }
    JLabel typesLbl = new JLabel(types);
    typesLbl.setFont(Theme.font(Font.BOLD, 12.5f));
    typesLbl.setForeground(Theme.GOLD);
    typesLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel desc = new JLabel(description);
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
    JDialog dlg = new JDialog(frame, "Add addon", true);
    dlg.setSize(460, 210);
    dlg.setLocationRelativeTo(frame);

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(new EmptyBorder(22, 24, 20, 24));

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    JLabel h = new JLabel("Add addon");
    h.setFont(Theme.font(Font.BOLD, 18f));
    h.setForeground(Theme.TEXT);
    JLabel sub = new JLabel("Paste the HTTPS URL of a Stremio-compatible addon manifest.");
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    top.add(h);
    top.add(Box.createVerticalStrut(4));
    top.add(sub);

    JTextField urlField = new JTextField("https://");
    urlField.setBackground(Theme.SURFACE_ALT);
    urlField.setForeground(Theme.TEXT);
    urlField.setCaretColor(Theme.GOLD);
    urlField.setFont(Theme.font(Font.PLAIN, 13.5f));
    urlField.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1, true),
        new EmptyBorder(8, 12, 8, 12)
    ));

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.setBorder(new EmptyBorder(7, 18, 7, 18));
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton install = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD);
    install.setBorder(new EmptyBorder(7, 20, 7, 20));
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
            JOptionPane.showMessageDialog(frame, "\"" + result.name() + "\" was installed, but it doesn't provide streams,\n"
                + "so it won't add anything to the Streams list.", "CosmiStream", JOptionPane.INFORMATION_MESSAGE);
          }
        });
      }, "cosmistream-addon-install");
      t.setDaemon(true);
      t.start();
    });
    footer.add(cancel);
    footer.add(install);

    body.add(top, BorderLayout.NORTH);
    body.add(urlField, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  private void openAddWebSourceModal() {
    JDialog dlg = new JDialog(frame, "Add Custom Web Source", true);
    dlg.setSize(480, 290);
    dlg.setLocationRelativeTo(frame);

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(new EmptyBorder(20, 24, 18, 24));

    JLabel heading = new JLabel("Add HTTPS Web Source");
    heading.setFont(Theme.font(Font.BOLD, 18f));
    heading.setForeground(Theme.TEXT);

    JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
    form.setOpaque(false);
    JTextField nameField = new JTextField();
    JTextField urlField = new JTextField("https://");
    JTextField catField = new JTextField("Web Media");
    JTextField descField = new JTextField("Personal HTTPS media source");
    form.add(new JLabel("Source Name:")); form.add(nameField);
    form.add(new JLabel("HTTPS URL:")); form.add(urlField);
    form.add(new JLabel("Category:")); form.add(catField);
    form.add(new JLabel("Description:")); form.add(descField);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Add Source", Theme.PillButton.Style.PRIMARY_GOLD);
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
    footer.add(cancel);
    footer.add(save);

    body.add(heading, BorderLayout.NORTH);
    body.add(form, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  // =========================================================================
  // 6. SETTINGS (grouped section list + right detail pane)
  // =========================================================================

  private static final Object[][] SETTINGS_GROUPS = {
      {"You", new Object[][]{
          {"Profiles", Theme.Icon.USER, "Profile, layout & privacy"},
          {"Look & Feel", Theme.Icon.PALETTE, "Themes & custom palettes"}}},
      {"Content", new Object[][]{
          {"Sources & Add-ons", Theme.Icon.PUZZLE, "Add-ons, Jellyfin, Kodi"},
          {"Jellyfin", Theme.Icon.TV, "Your media server: sign-in & libraries"},
          {"Metadata", Theme.Icon.DATABASE, "Providers, language & artwork"},
          {"Sync & Ratings", Theme.Icon.STAR, "Ratings sources & enrichment"}}},
      {"Watching", new Object[][]{
          {"Player", Theme.Icon.PLAY_CIRCLE, "Skipping, Up Next & HDR"}}},
      {"System", new Object[][]{
          {"Updates & Data", Theme.Icon.DOWNLOAD, "Updates & local data"}}}
  };

  private JComponent buildSettingsPage() {
    JPanel root = new JPanel(new BorderLayout(36, 0));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(TOP_INSET + 4, SIDE_PAD, 0, SIDE_PAD));

    // Left: grouped rounded cards
    Theme.ScrollColumn leftNav = new Theme.ScrollColumn();
    leftNav.setBorder(new EmptyBorder(0, 0, 24, 6));
    JLabel heading = new JLabel("Settings");
    heading.setFont(Theme.font(Font.BOLD, 26f));
    heading.setForeground(Theme.TEXT);
    heading.setAlignmentX(Component.LEFT_ALIGNMENT);
    heading.setBorder(new EmptyBorder(0, 4, 18, 0));
    leftNav.add(heading);

    for (Object[] group : SETTINGS_GROUPS) {
      leftNav.add(sectionLabel((String) group[0]));
      leftNav.add(Box.createVerticalStrut(8));
      Theme.RoundedPanel card = new Theme.RoundedPanel(20, Theme.SURFACE);
      card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
      card.setBorder(new EmptyBorder(6, 6, 6, 6));
      card.setAlignmentX(Component.LEFT_ALIGNMENT);
      Object[][] items = (Object[][]) group[1];
      for (int i = 0; i < items.length; i++) {
        String sec = (String) items[i][0];
        if (i > 0) card.add(insetDivider(56));
        card.add(settingsNavRow(sec, (Theme.Icon) items[i][1], (String) items[i][2], sec.equals(activeSettingsSection)));
      }
      card.setMaximumSize(new Dimension(Integer.MAX_VALUE, card.getPreferredSize().height));
      leftNav.add(card);
      leftNav.add(Box.createVerticalStrut(20));
    }

    JLabel v1 = new JLabel("CosmiStream v" + AutoUpdateClient.CURRENT_VERSION + "  ·  " + AutoUpdateClient.detectMode());
    v1.setFont(Theme.font(Font.PLAIN, 12f));
    v1.setForeground(Theme.TEXT_DIM);
    v1.setAlignmentX(Component.LEFT_ALIGNMENT);
    v1.setBorder(new EmptyBorder(0, 6, 0, 0));
    leftNav.add(v1);

    JScrollPane leftScroll = Theme.modernScroll(leftNav, false);
    leftScroll.setPreferredSize(new Dimension(330, 0));

    // Right: detail pane
    Theme.ScrollColumn pane = new Theme.ScrollColumn();
    pane.setBorder(new EmptyBorder(0, 4, 40, 12));

    switch (activeSettingsSection) {
      case "Look & Feel" -> populateThemeSettings(pane);
      case "Sources & Add-ons" -> populateIntegrationsSettings(pane);
      case "Jellyfin" -> jellyfin.populateSettings(pane);
      case "Metadata" -> populateMetadataPickerSettings(pane);
      case "Sync & Ratings" -> populateSyncRatingsSettings(pane);
      case "Player" -> { populatePlaybackSettings(pane); populatePlayerSettings(pane); }
      case "Updates & Data" -> populateBackupUpdateSettings(pane);
      default -> populateGeneralSettings(pane);
    }

    root.add(leftScroll, BorderLayout.WEST);
    root.add(Theme.modernScroll(pane, false), BorderLayout.CENTER);
    return root;
  }

  private JComponent settingsNavRow(String sec, Theme.Icon icon, String subtitle, boolean selected) {
    Color base = selected ? Theme.alpha(Theme.GOLD, 22) : new Color(0, 0, 0, 0);
    Theme.RoundedPanel row = new Theme.RoundedPanel(14, base) {
      @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (selected) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setColor(Theme.GOLD);
          g2.fillRoundRect(0, 8, 3, getHeight() - 16, 3, 3);
          g2.dispose();
        }
      }
    };
    row.setLayout(new BorderLayout(14, 0));
    row.setBorder(new EmptyBorder(10, 16, 10, 12));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JComponent ic = Theme.iconLabel(icon, 20, selected ? Theme.GOLD : Theme.blend(Theme.GOLD, Theme.TEXT_MUTED, 0.45f));
    ic.setPreferredSize(new Dimension(24, 24));
    row.add(ic, BorderLayout.WEST);
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel t = new JLabel(sec);
    t.setFont(Theme.font(Font.BOLD, 14.5f));
    t.setForeground(Theme.TEXT);
    JLabel s = new JLabel(subtitle);
    s.setFont(Theme.font(Font.PLAIN, 12.5f));
    s.setForeground(Theme.TEXT_MUTED);
    text.add(t);
    text.add(Box.createVerticalStrut(2));
    text.add(s);
    row.add(text, BorderLayout.CENTER);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    row.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { if (!selected) row.setColors(Theme.alpha(Theme.TEXT, 12), null, null); }
      @Override public void mouseExited(MouseEvent e) { if (!selected) row.setColors(base, null, null); }
      @Override public void mouseClicked(MouseEvent e) {
        activeSettingsSection = sec;
        putPage(buildSettingsPage(), "Settings");
        navigateTo("Settings");
      }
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
    d.setPreferredSize(new Dimension(10, 1));
    d.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
    d.setAlignmentX(Component.LEFT_ALIGNMENT);
    return d;
  }

  /** Adds the page header for a settings section. */
  void settingsPageHeader(JPanel pane, String title, String subtitle) {
    JPanel h = pageTitle(title, subtitle);
    ((JLabel) h.getComponent(0)).setFont(Theme.font(Font.BOLD, 26f));
    h.setBorder(new EmptyBorder(0, 4, 0, 0));
    pane.add(h);
    pane.add(Box.createVerticalStrut(28));
  }

  /** Uppercase section label + grouped rounded card; rows are added with {@link #addRow}. */
  Theme.RoundedPanel settingsCard(JPanel pane, String label) {
    pane.add(sectionLabel(label));
    pane.add(Box.createVerticalStrut(10));
    Theme.RoundedPanel card = new Theme.RoundedPanel(20, Theme.SURFACE) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(new EmptyBorder(4, 0, 4, 0));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    pane.add(card);
    pane.add(Box.createVerticalStrut(28));
    return card;
  }

  void addRow(JPanel card, JComponent row) {
    if (card.getComponentCount() > 0) card.add(insetDivider(20));
    card.add(row);
  }

  JPanel settingsRow(String title, String subtitle, JComponent control) {
    JLabel sub = new JLabel(subtitle);
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    return settingsRow(title, sub, control);
  }

  JPanel settingsRow(String title, JLabel subtitleLabel, JComponent control) {
    JPanel row = new JPanel(new BorderLayout(18, 0));
    row.setOpaque(false);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setBorder(new EmptyBorder(15, 20, 15, 18));

    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel t = new JLabel(title);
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

  private Theme.ToggleSwitch prefToggle(String key, String def) {
    return new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty(key, def)),
        on -> { prefs.setProperty(key, Boolean.toString(on)); savePrefs(); }
    );
  }

  private JComponent prefChoice(String[] opts, String key, String def) {
    return choiceValue(opts, prefs.getProperty(key, def), v -> { prefs.setProperty(key, v); savePrefs(); });
  }

  private void populateGeneralSettings(JPanel pane) {
    settingsPageHeader(pane, "Profiles", "Who is watching, how the app is laid out, and privacy");

    Theme.RoundedPanel profCard = settingsCard(pane, "Profile");
    JPanel profRow = new JPanel(new BorderLayout(14, 0));
    profRow.setOpaque(false);
    profRow.setBorder(new EmptyBorder(14, 18, 14, 18));
    profRow.add(squircleAvatar(profile, 46, null), BorderLayout.WEST);
    JPanel pText = new JPanel();
    pText.setOpaque(false);
    pText.setLayout(new BoxLayout(pText, BoxLayout.Y_AXIS));
    JLabel pName = new JLabel(profile);
    pName.setFont(Theme.font(Font.BOLD, 16f));
    pName.setForeground(Theme.TEXT);
    JLabel pSub = new JLabel("Local profile  ·  stored under ~/.config/cosmistream/");
    pSub.setFont(Theme.font(Font.PLAIN, 12.5f));
    pSub.setForeground(Theme.TEXT_MUTED);
    pText.add(Box.createVerticalGlue());
    pText.add(pName);
    pText.add(Box.createVerticalStrut(3));
    pText.add(pSub);
    pText.add(Box.createVerticalGlue());
    profRow.add(pText, BorderLayout.CENTER);
    Theme.PillButton switchProf = new Theme.PillButton("Switch Profile", Theme.PillButton.Style.OUTLINE).compact();
    switchProf.addActionListener(e -> chooseProfile());
    Theme.PillButton editProf = new Theme.PillButton("Edit Profile", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.EDIT);
    editProf.addActionListener(e -> openProfileEditor(profile, this::showShell));
    JPanel spWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    spWrap.setOpaque(false);
    spWrap.add(editProf);
    spWrap.add(switchProf);
    profRow.add(spWrap, BorderLayout.EAST);
    profRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, profRow.getPreferredSize().height));
    profRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    addRow(profCard, profRow);

    Theme.RoundedPanel ui = settingsCard(pane, "Interface");
    addRow(ui, settingsRow("Navigation Layout", "Slim icon rail on the left or a top navigation bar",
        choiceValue(new String[]{"Side Rail", "Top Bar"}, prefs.getProperty("ui.navLayout", "Side Rail"), v -> {
          prefs.setProperty("ui.navLayout", v);
          savePrefs();
          showShell();
        })));
    addRow(ui, settingsRow("Auto-check Updates on Startup", "Check CodeFloe releases automatically when CosmiStream launches",
        prefToggle("update.auto", "true")));

    Theme.RoundedPanel privacy = settingsCard(pane, "Privacy");
    Theme.PillButton clearSearch = new Theme.PillButton("Clear History", Theme.PillButton.Style.OUTLINE).compact();
    clearSearch.addActionListener(e -> {
      searchQuery = "";
      JOptionPane.showMessageDialog(frame, "Search history cleared.", "CosmiStream", JOptionPane.INFORMATION_MESSAGE);
    });
    addRow(privacy, settingsRow("Clear Search History", "Remove local search queries from this session", clearSearch));
  }

  private void populateThemeSettings(JPanel pane) {
    settingsPageHeader(pane, "Look & Feel", "Built-in dark, OLED and light themes plus custom JSON palettes");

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
    Theme.PillButton createThemeBtn = new Theme.PillButton("Create", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLUS);
    createThemeBtn.addActionListener(e -> openCustomThemeDialog());
    addRow(custom, settingsRow("Create Custom Theme", "Pick background, surface, accent and text colors", createThemeBtn));
    Theme.PillButton importThemeBtn = new Theme.PillButton("Import", Theme.PillButton.Style.OUTLINE).compact();
    importThemeBtn.addActionListener(e -> openImportThemeDialog());
    addRow(custom, settingsRow("Import Theme JSON", "Paste a shared CosmiStream palette", importThemeBtn));
    Theme.PillButton exportThemeBtn = new Theme.PillButton("Export", Theme.PillButton.Style.OUTLINE).compact();
    exportThemeBtn.addActionListener(e -> showExportThemeDialog());
    addRow(custom, settingsRow("Export Active Theme", "Copy \"" + Theme.active().name() + "\" as JSON", exportThemeBtn));
  }

  private void populateMetadataPickerSettings(JPanel pane) {
    settingsPageHeader(pane, "Metadata", "Primary metadata providers, language fallback and artwork");

    Theme.RoundedPanel providersCard = settingsCard(pane, "Primary Providers");
    addRow(providersCard, settingsRow("Movies", "Default provider for movie titles, synopses, cast & artwork",
        prefChoice(MediaCatalog.METADATA_PROVIDERS, "meta.movieProvider", "TMDB")));
    addRow(providersCard, settingsRow("Series", "Default provider for TV series, seasons & episode air dates",
        prefChoice(MediaCatalog.METADATA_PROVIDERS, "meta.seriesProvider", "TMDB")));
    addRow(providersCard, settingsRow("Anime", "Preferred metadata & episode mapping source for anime",
        prefChoice(MediaCatalog.METADATA_PROVIDERS, "meta.animeProvider", "AniList")));
    addRow(providersCard, settingsRow("Metadata Language", "Preferred locale for titles, descriptions & localized posters",
        prefChoice(MediaCatalog.METADATA_LANGUAGES, "meta.language", "en-US")));
    addRow(providersCard, settingsRow("Original-Language Artwork Fallback", "Fall back to original/English backdrops when localized artwork is missing",
        prefToggle("meta.artworkFallback", "true")));

    Theme.RoundedPanel enrichCard = settingsCard(pane, "Artwork & Keys");
    addRow(enrichCard, settingsRow("Poster / Artwork Provider", "RatingPosterDB (RPDB), TMDB, Fanart.tv, or match primary provider",
        prefChoice(MediaCatalog.ARTWORK_PROVIDERS, "meta.artworkProvider", "Match Primary")));
    Theme.PillButton keysBtn = new Theme.PillButton("Configure", Theme.PillButton.Style.OUTLINE).compact();
    keysBtn.addActionListener(e -> openMetadataApiKeysDialog());
    addRow(enrichCard, settingsRow("Provider API Keys (Optional)", "Store personal TMDB, TheTVDB, MDBList or RPDB keys locally", keysBtn));
  }

  private void populateSyncRatingsSettings(JPanel pane) {
    settingsPageHeader(pane, "Sync & Ratings", "Rating sources and catalog enrichment");

    Theme.RoundedPanel ratings = settingsCard(pane, "Ratings");
    addRow(ratings, settingsRow("MDBList Multi-Source Ratings", "Show IMDb, Rotten Tomatoes & Metacritic ratings on detail pages",
        prefToggle("meta.mdblistRatings", "true")));
    addRow(ratings, settingsRow("Per-Episode Ratings", "Display individual episode ratings inside season episode lists",
        prefToggle("meta.episodeRatings", "true")));

    Theme.RoundedPanel enrich = settingsCard(pane, "Enrichment");
    addRow(enrich, settingsRow("TMDB Enrichment", "Enrich add-on catalogs with TMDB translations, cast & ratings",
        prefToggle("meta.tmdbEnrich", "true")));
    Theme.PillButton syncBtn = new Theme.PillButton("Set up", Theme.PillButton.Style.OUTLINE).compact();
    syncBtn.addActionListener(e -> {
      activeSettingsSection = "Sources & Add-ons";
      putPage(buildSettingsPage(), "Settings");
      navigateTo("Settings");
    });
    addRow(enrich, settingsRow("Watch History Sync", "Connect Trakt to sync history, watchlist and the release calendar", syncBtn));
  }

  private void populatePlaybackSettings(JPanel pane) {
    settingsPageHeader(pane, "Player", "Segment skipping, Up Next automation and the video pipeline");

    String[] modes = {"PROMPT", "AUTO_SKIP", "OFF"};
    Theme.RoundedPanel skipCard = settingsCard(pane, "Skip Segments");
    addRow(skipCard, settingsRow("Skip Intro", "Behavior when entering an episode intro", prefChoice(modes, "skip.intro", "PROMPT")));
    addRow(skipCard, settingsRow("Skip Recap", "Behavior when entering \"Previously on\" recaps", prefChoice(modes, "skip.recap", "PROMPT")));
    addRow(skipCard, settingsRow("Skip Credits", "Behavior when end credits begin", prefChoice(modes, "skip.credits", "PROMPT")));

    Theme.RoundedPanel nextCard = settingsCard(pane, "Next Episode");
    addRow(nextCard, settingsRow("Auto-play Next Episode", "Show the Up Next card and auto-advance to the next episode",
        prefToggle("next.autoplay", "true")));
    addRow(nextCard, settingsRow("Up Next Countdown", "Seconds before automatically playing the next episode",
        prefChoice(new String[]{"5", "10", "15", "20"}, "next.countdown", "10")));
  }

  private void populateIntegrationsSettings(JPanel pane) {
    settingsPageHeader(pane, "Sources & Add-ons", "Where CosmiStream finds catalogs, streams and libraries");

    Theme.RoundedPanel card = settingsCard(pane, "Connected Providers");
    String[] providers = {"Trakt (PKCE OAuth)", "Jellyfin Server", "Kodi JSON-RPC", "Syncplay Room"};
    addRow(card, settingsRow("Add Integration", "Select metadata, scrobbling or self-hosted library provider",
        choiceValue(providers, providers[0], v -> {})));
    Theme.PillButton manageAddons = new Theme.PillButton("Open", Theme.PillButton.Style.OUTLINE).compact();
    manageAddons.addActionListener(e -> navigateTo("Add-ons"));
    addRow(card, settingsRow("Add-on Manager", "Install or toggle catalog, stream and subtitle add-ons (Stremio add-on protocol)", manageAddons));
  }

  private void populatePlayerSettings(JPanel pane) {
    Theme.RoundedPanel videoCard = settingsCard(pane, "Video & HDR Pipeline");
    addRow(videoCard, settingsRow("HDR Negotiation Policy", "Native HDR10/DV/HLG output, HDR10 fallback, or SDR tone mapping",
        prefChoice(new String[]{"AUTO", "PASSTHROUGH", "TONE_MAP", "FORCE_SDR"}, "hdr.policy", "AUTO")));
    addRow(videoCard, settingsRow("GNU/Linux Backend", "mpv JSON-IPC with gpu-next, hwdec=auto-safe & private socket",
        Theme.badge("Active", Theme.alpha(Theme.EMERALD, 40), Theme.EMERALD, Theme.Icon.CHECK)));
  }

  private void populateBackupUpdateSettings(JPanel pane) {
    settingsPageHeader(pane, "Updates & Data", "Application updates and local configuration export");

    Theme.RoundedPanel updateCard = settingsCard(pane, "Application");
    updateStatusLabel = new JLabel("Version " + AutoUpdateClient.CURRENT_VERSION + "  ·  Package: " + AutoUpdateClient.detectMode());
    updateStatusLabel.setFont(Theme.font(Font.PLAIN, 12.5f));
    updateStatusLabel.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton checkBtn = new Theme.PillButton("Check again", Theme.PillButton.Style.OUTLINE).compact();
    checkBtn.addActionListener(e -> checkUpdatesAsync(true));
    addRow(updateCard, settingsRow("Application Updates", updateStatusLabel, checkBtn));
    addRow(updateCard, settingsRow("Auto-check Updates on Startup", "Check CodeFloe releases automatically when CosmiStream launches",
        prefToggle("update.auto", "true")));

    Theme.RoundedPanel dataCard = settingsCard(pane, "Data");
    Theme.PillButton exportBtn = new Theme.PillButton("Show Location", Theme.PillButton.Style.OUTLINE).compact();
    exportBtn.addActionListener(e -> JOptionPane.showMessageDialog(
        frame, "Local profile, themes, and library live in:\n" + CONFIG_DIR, "CosmiStream Data", JOptionPane.INFORMATION_MESSAGE
    ));
    addRow(dataCard, settingsRow("Backup Application Data", "Inspect or back up your local profiles, library and custom themes", exportBtn));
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
    card.setPreferredSize(new Dimension(200, 126));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText(pal.builtIn() ? pal.name() : pal.name() + " (custom, x to delete)");
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; card.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        boolean onDelete = !pal.builtIn() && e.getX() >= card.getWidth() - 34 && e.getY() <= 34;
        if (onDelete) {
          Theme.deleteCustomTheme(THEMES_DIR, pal.id());
          prefs.setProperty("ui.theme", Theme.active().id());
          savePrefs();
          showShell();
          return;
        }
        Theme.applyPalette(pal);
        prefs.setProperty("ui.theme", pal.id());
        savePrefs();
        showShell();
      }
    });
    return card;
  }

  private void openMetadataApiKeysDialog() {
    JDialog dlg = new JDialog(frame, "Metadata Provider API Keys", true);
    dlg.setSize(480, 290);
    dlg.setLocationRelativeTo(frame);

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(new EmptyBorder(20, 24, 18, 24));

    JLabel heading = new JLabel("Metadata API Keys (Stored Locally)");
    heading.setFont(Theme.font(Font.BOLD, 17f));
    heading.setForeground(Theme.GOLD);

    JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
    form.setOpaque(false);
    JTextField tmdb = new JTextField(prefs.getProperty("meta.tmdbApiKey", ""));
    JTextField tvdb = new JTextField(prefs.getProperty("meta.tvdbApiKey", ""));
    JTextField mdblist = new JTextField(prefs.getProperty("meta.mdblistApiKey", ""));
    JTextField rpdb = new JTextField(prefs.getProperty("meta.rpdbApiKey", ""));
    form.add(new JLabel("TMDB API Key:")); form.add(tmdb);
    form.add(new JLabel("TheTVDB API Key:")); form.add(tvdb);
    form.add(new JLabel("MDBList API Key:")); form.add(mdblist);
    form.add(new JLabel("RPDB API Key:")); form.add(rpdb);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save Keys", Theme.PillButton.Style.PRIMARY_GOLD);
    save.addActionListener(e -> {
      prefs.setProperty("meta.tmdbApiKey", tmdb.getText().trim());
      prefs.setProperty("meta.tvdbApiKey", tvdb.getText().trim());
      prefs.setProperty("meta.mdblistApiKey", mdblist.getText().trim());
      prefs.setProperty("meta.rpdbApiKey", rpdb.getText().trim());
      savePrefs();
      dlg.dispose();
    });
    footer.add(cancel);
    footer.add(save);

    body.add(heading, BorderLayout.NORTH);
    body.add(form, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  private void openCustomThemeDialog() {
    JDialog dlg = new JDialog(frame, "Create Custom Theme", true);
    dlg.setSize(480, 420);
    dlg.setLocationRelativeTo(frame);

    JPanel root = new JPanel(new BorderLayout(0, 14));
    root.setBackground(Theme.SURFACE);
    root.setBorder(new EmptyBorder(20, 24, 20, 24));

    JLabel heading = new JLabel("Create Custom Theme");
    heading.setFont(Theme.font(Font.BOLD, 20f));
    heading.setForeground(Theme.GOLD);
    root.add(heading, BorderLayout.NORTH);

    JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
    form.setOpaque(false);

    JTextField nameField = new JTextField("My Cosmic Theme");
    Color[] chosen = {
        Theme.BG,
        Theme.SIDEBAR,
        Theme.SURFACE,
        Theme.GOLD,
        Theme.INDIGO,
        Theme.TEXT
    };
    String[] labels = {"Background", "Sidebar", "Card Surface", "Primary Accent", "Secondary Accent", "Text Color"};

    form.add(new JLabel("Theme Name:"));
    form.add(nameField);

    for (int i = 0; i < labels.length; i++) {
      final int idx = i;
      form.add(new JLabel(labels[i] + ":"));
      JButton pick = new JButton(Theme.toHex(chosen[idx]));
      pick.setBackground(chosen[idx]);
      pick.setForeground(isLightColor(chosen[idx]) ? new Color(11, 19, 43) : Color.WHITE);
      pick.addActionListener(e -> {
        Color picked = JColorChooser.showDialog(dlg, "Pick " + labels[idx], chosen[idx]);
        if (picked != null) {
          chosen[idx] = picked;
          pick.setText(Theme.toHex(picked));
          pick.setBackground(picked);
          pick.setForeground(isLightColor(picked) ? new Color(11, 19, 43) : Color.WHITE);
        }
      });
      form.add(pick);
    }

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save & Apply", Theme.PillButton.Style.PRIMARY_GOLD);
    save.addActionListener(e -> {
      String rawName = sanitizeProfileName(nameField.getText());
      if (rawName.isEmpty()) {
        showError("Please enter a theme name.");
        return;
      }
      String id = "custom-" + rawName.toLowerCase().replaceAll("[^a-z0-9]+", "-");
      Color muted = Theme.blend(chosen[0], chosen[5], 0.62f);
      Theme.Palette custom = new Theme.Palette(
          id, rawName, chosen[0], chosen[1], chosen[2], chosen[3], chosen[4], chosen[5], muted, false
      );
      try {
        Theme.saveCustomTheme(THEMES_DIR, custom);
        Theme.applyPalette(custom);
        prefs.setProperty("ui.theme", custom.id());
        savePrefs();
        dlg.dispose();
        showShell();
      } catch (IOException ex) {
        showError("Could not save custom theme:\n" + ex.getMessage());
      }
    });
    footer.add(cancel);
    footer.add(save);

    root.add(form, BorderLayout.CENTER);
    root.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(root);
    dlg.setVisible(true);
  }

  private void openImportThemeDialog() {
    JTextArea area = new JTextArea(Theme.toThemeJson(Theme.active()), 12, 42);
    area.setBackground(Theme.SURFACE_ALT);
    area.setForeground(Theme.TEXT);
    area.setCaretColor(Theme.GOLD);
    area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    int ok = JOptionPane.showConfirmDialog(
        frame,
        new JScrollPane(area),
        "Paste Theme JSON to Import",
        JOptionPane.OK_CANCEL_OPTION,
        JOptionPane.PLAIN_MESSAGE
    );
    if (ok != JOptionPane.OK_OPTION) return;
    try {
      Theme.Palette imported = Theme.parseThemeJson(area.getText());
      Theme.saveCustomTheme(THEMES_DIR, imported);
      Theme.applyPalette(imported);
      prefs.setProperty("ui.theme", imported.id());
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
    JOptionPane.showMessageDialog(frame, new JScrollPane(area), "Active Theme JSON (" + Theme.active().name() + ")", JOptionPane.PLAIN_MESSAGE);
  }

  // =========================================================================
  // 7. AUTO-UPDATE CHECK & INSTALL FLOW
  // =========================================================================

  private void checkUpdatesAsync(boolean interactive) {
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
            JOptionPane.showMessageDialog(frame, "You are on the latest version (v" + AutoUpdateClient.CURRENT_VERSION + ").", "CosmiStream Auto-Update", JOptionPane.INFORMATION_MESSAGE);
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
      Theme.RoundedPanel banner = new Theme.RoundedPanel(18, Theme.SURFACE);
      banner.setLayout(new BorderLayout(14, 0));
      banner.setBorder(new EmptyBorder(10, 12, 10, 12));

      banner.add(Theme.iconTile(Theme.Icon.SPARKLE, 38, Theme.GOLD), BorderLayout.WEST);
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
      pad.setBorder(new EmptyBorder(0, SIDE_PAD, 8, 24));
      pad.add(banner);
      updateBannerSlot.add(pad, BorderLayout.CENTER);
    }
    updateBannerSlot.revalidate();
    updateBannerSlot.repaint();
  }

  private void promptInstallUpdate(AutoUpdateClient.UpdateInfo info) {
    AutoUpdateClient.PackageMode mode = AutoUpdateClient.detectMode();
    if (info.assetDownloadUrl() == null) {
      AutoUpdateClient.openUrl(info.releaseUrl());
      return;
    }

    int choice = JOptionPane.showConfirmDialog(
        frame,
        "Download and install CosmiStream v" + info.latestVersion() + " (" + info.assetName() + ")?",
        "CosmiStream Auto-Update",
        JOptionPane.YES_NO_OPTION
    );
    if (choice != JOptionPane.YES_OPTION) return;

    JDialog progressDlg = new JDialog(frame, "Downloading Update", false);
    progressDlg.setSize(420, 140);
    progressDlg.setLocationRelativeTo(frame);
    JPanel p = new JPanel(new BorderLayout(0, 12));
    p.setBackground(Theme.SURFACE);
    p.setBorder(new EmptyBorder(20, 24, 20, 24));
    JLabel lbl = new JLabel("Downloading " + info.assetName() + "...");
    lbl.setForeground(Theme.TEXT);
    JProgressBar bar = new JProgressBar(0, 100);
    bar.setIndeterminate(true);
    bar.setForeground(Theme.GOLD);
    p.add(lbl, BorderLayout.NORTH);
    p.add(bar, BorderLayout.CENTER);
    progressDlg.setContentPane(p);
    progressDlg.setVisible(true);

    Thread dl = new Thread(() -> {
      try {
        Path dest;
        if (mode == AutoUpdateClient.PackageMode.APPIMAGE) {
          dest = Paths.get(System.getenv("APPIMAGE"));
        } else {
          dest = CONFIG_DIR.resolve("updates").resolve(info.assetName());
        }
        AutoUpdateClient.downloadUpdate(info.assetDownloadUrl(), dest, (done, total) ->
            SwingUtilities.invokeLater(() -> {
              if (total > 0) {
                bar.setIndeterminate(false);
                bar.setValue((int) Math.min(100, (done * 100L) / total));
              }
              lbl.setText(String.format("Downloading %s (%.1f MB)...", info.assetName(), done / (1024.0 * 1024.0)));
            })
        );
        SwingUtilities.invokeLater(() -> {
          progressDlg.dispose();
          if (mode == AutoUpdateClient.PackageMode.APPIMAGE) {
            int relaunch = JOptionPane.showConfirmDialog(
                frame,
                "Update v" + info.latestVersion() + " installed! Relaunch CosmiStream now?",
                "Update Complete",
                JOptionPane.YES_NO_OPTION
            );
            if (relaunch == JOptionPane.YES_OPTION) {
              try {
                new ProcessBuilder(dest.toString()).start();
                System.exit(0);
              } catch (IOException ex) {
                showError("Relaunch failed: " + ex.getMessage());
              }
            }
          } else {
            JOptionPane.showMessageDialog(
                frame,
                "Downloaded to:\n" + dest + "\n\nInstall with:\nflatpak install --user -y \"" + dest + "\"",
                "Update Downloaded",
                JOptionPane.INFORMATION_MESSAGE
            );
          }
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          progressDlg.dispose();
          showError("Update download failed:\n" + ex.getMessage());
        });
      }
    }, "cosmistream-update-download");
    dl.setDaemon(true);
    dl.start();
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
  }

  /**
   * Asks every enabled stream add-on for streams of {@code item} (IMDb id; series need an episode) and
   * appends them to {@code out} on the EDT, calling {@code changed} after each add-on answers.
   */
  private void fetchAddonStreams(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem episode,
                                 List<MediaCatalog.StreamSource> out,
                                 Map<MediaCatalog.StreamSource, StremioAddons.Stream> torrentOf,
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
            if (st.isTorrent()) torrentOf.put(src, st);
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
    String size = m.find() ? m.group(1) + " " + m.group(2).toUpperCase(Locale.ROOT) : (st.isTorrent() ? "Torrent" : "HTTP");
    m = SEEDS_P.matcher(all);
    int seeds = 0;
    if (m.find()) {
      try { seeds = Integer.parseInt(m.group(1)); } catch (NumberFormatException ignored) {}
    }
    String details = rest.length() > 0 ? rest.toString() : (st.isTorrent() ? "BitTorrent" : "Direct HTTP");
    return new MediaCatalog.StreamSource(st.addonName(), quality, headline, details, size, seeds,
        st.isTorrent() ? null : st.url());
  }

  /** Fetches torrent metadata, buffers the start of the file, then plays it in mpv via the loopback server. */
  private void playTorrent(String title, StremioAddons.Stream st) {
    if (!TorrentStreamer.isAvailable()) {
      showError("Torrent streaming isn't available on this system.\n"
          + "It needs the bundled libtorrent4j library (GNU/Linux x86_64 or 32-bit ARM).");
      return;
    }
    synchronized (CosmiStream.class) {
      if (!torrentShutdownHookInstalled) {
        torrentShutdownHookInstalled = true;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> TorrentStreamer.shutdown(false), "cosmistream-torrent-exit"));
      }
    }
    PlayerOverlay.stopMpv(); // also closes the previous player's torrent stream

    JDialog dlg = new JDialog(frame, "Starting torrent", true);
    dlg.setUndecorated(true);
    JPanel body = new JPanel(new BorderLayout(0, 14));
    body.setBackground(Theme.SURFACE);
    body.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1), new EmptyBorder(20, 24, 18, 24)));
    JLabel head = new JLabel(title);
    head.setFont(Theme.font(Font.BOLD, 16f));
    head.setForeground(Theme.TEXT);
    JLabel status = new JLabel("Starting torrent engine...");
    status.setFont(Theme.font(Font.PLAIN, 13f));
    status.setForeground(Theme.TEXT_MUTED);
    JProgressBar bar = new JProgressBar(0, 100);
    bar.setIndeterminate(true);
    JPanel mid = new JPanel(new BorderLayout(0, 10));
    mid.setOpaque(false);
    mid.add(status, BorderLayout.NORTH);
    mid.add(bar, BorderLayout.CENTER);
    java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.setBorder(new EmptyBorder(7, 18, 7, 18));
    cancel.addActionListener(e -> {
      cancelled.set(true);
      dlg.dispose();
    });
    JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    foot.setOpaque(false);
    foot.add(cancel);
    body.add(head, BorderLayout.NORTH);
    body.add(mid, BorderLayout.CENTER);
    body.add(foot, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setSize(460, 170);
    dlg.setLocationRelativeTo(frame);
    dlg.getRootPane().registerKeyboardAction(e -> { cancelled.set(true); dlg.dispose(); },
        KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);

    java.util.function.Consumer<String> say = msg -> SwingUtilities.invokeLater(() -> status.setText(msg));
    boolean seed = Boolean.parseBoolean(prefs.getProperty("torrent.seed", "false"));
    Thread worker = new Thread(() -> {
      TorrentStreamer.Stream ts = null;
      try {
        ts = TorrentStreamer.open(TorrentStreamer.magnetFor(st.infoHash(), st.sources()), st.fileIdx(),
            seed, false, 60, say, cancelled::get);
        long started = System.currentTimeMillis();
        while (!cancelled.get()) {
          TorrentStreamer.Stats s = ts.stats();
          int pct = s.bufferedPercent();
          String rate = s.downloadRate() >= 1024 * 1024
              ? String.format(Locale.ROOT, "%.1f MB/s", s.downloadRate() / (1024.0 * 1024))
              : (s.downloadRate() / 1024) + " KB/s";
          say.accept("Buffering " + pct + "%  \u00B7  " + s.peers() + " peers  \u00B7  " + rate);
          SwingUtilities.invokeLater(() -> { bar.setIndeterminate(false); bar.setValue(pct); });
          if (pct >= 100) break;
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
          dlg.dispose();
          if (cancelled.get()) {
            ready.close();
            return;
          }
          playInApp(title, ready.fileName(), ready.url(), ready);
        });
      } catch (java.io.InterruptedIOException | InterruptedException ex) {
        if (ts != null) ts.close();
      } catch (Exception ex) {
        if (ts != null) ts.close();
        String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        SwingUtilities.invokeLater(() -> {
          dlg.dispose();
          if (!cancelled.get()) showError("Couldn't start the torrent:\n" + msg);
        });
      } catch (LinkageError ex) {
        if (ts != null) ts.close();
        SwingUtilities.invokeLater(() -> {
          dlg.dispose();
          showError("The torrent engine failed to load: " + ex);
        });
      }
    }, "cosmistream-torrent-open");
    worker.setDaemon(true);
    worker.start();
    dlg.setVisible(true); // modal: returns once the worker (or Cancel) disposes it
  }

  private JComponent catalogBanner() {
    Theme.RoundedPanel banner = new Theme.RoundedPanel(16, Theme.alpha(Theme.TEXT, 18));
    banner.setLayout(new BorderLayout(14, 0));
    banner.setBorder(new EmptyBorder(12, 18, 12, 14));
    JLabel msg = new JLabel(catalogStatus);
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
    wrap.setBorder(new EmptyBorder(18, SIDE_PAD, 8, SIDE_PAD));
    wrap.add(banner, BorderLayout.CENTER);
    wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, 84));
    return wrap;
  }

  private void showError(String message) {
    JOptionPane.showMessageDialog(frame, message, "CosmiStream", JOptionPane.ERROR_MESSAGE);
  }
}
