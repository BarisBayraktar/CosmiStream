package app.cosmistream;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live TV page: free-to-air channel lists published by iptv-org (by country and by category),
 * favourites, Pluto TV's free ad-supported channels, user M3U playlists, and full XMLTV
 * Electronic Program Guide (EPG) support with both a rich Channels view and an interactive
 * TV Guide timeline view.
 */
final class LiveTv {
  static final String API = "https://iptv-org.github.io/api/";
  static final String IPTV = "https://iptv-org.github.io/iptv/";
  static final String PRESET_SCIENCE = IPTV + "categories/science.m3u";
  private static final String DEFAULT_STREAM_UA =
      "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
  private static final int MAX_CHANNELS = 6000;
  private static final int MAX_PLAYLIST_BYTES = 12 * 1024 * 1024;
  private static final int ROW_H = 92;
  private static final int GUIDE_ROW_H = 74;
  private static final int GUIDE_LEFT_W = 240;
  private static final long GUIDE_WINDOW_MS = 3L * 3600_000L; // 3-hour rolling EPG grid

  enum Src {
    COUNTRIES("Countries"), CATEGORIES("Categories"), FAVOURITES("Favourites"), PLUTO("Pluto TV"), FAMELACK("Famelack"),
    PLAYLIST("My playlist");
    final String label;
    Src(String label) { this.label = label; }
  }

  enum ViewMode { CHANNELS, GUIDE }

  /**
   * One channel. {@code key} identifies it for favourites ("url:" + stream URL, or "pluto:" + channel id).
   * {@code tvgId} and {@code tvgName} allow accurate matching against XMLTV EPG feeds.
   */
  record Channel(String key, String name, String group, List<String> groups, String logo, String url,
                 String userAgent, String referrer, boolean geoBlocked, boolean notAlways, String quality,
                 String plutoId, String info, String tvgId, String tvgName) {
    boolean unreliable() { return geoBlocked || notAlways; }
  }

  record Country(String code, String name, String flag) {}

  record Category(String id, String name, String description) {}

  /** An entry of the picker dialog. */
  private record Option(String id, String label, String sub, String badge) {}

  private final CosmiStream app;
  private final Path configDir;
  private final Path favFile;
  /** "Add stream URL" entries, one URL per line (owner-only: URLs may carry credentials). */
  private final Path customFile;
  private final PlutoTv pluto;

  // ---- state (EDT)
  private Src src;
  private ViewMode viewMode = ViewMode.CHANNELS;
  private String countryCode;
  private String categoryId;
  private String groupFilter = "All";
  private String query = "";
  private String plutoCategory = "All categories";
  private List<Channel> loaded = List.of();
  private String status = "";
  private boolean statusBad;
  private boolean loading;
  private int gen;
  private int epgGen;
  private List<Country> countries;
  private List<Category> categories;
  private final Map<String, List<Channel>> m3uCache = new LinkedHashMap<>(8, 0.75f, true) {
    @Override protected boolean removeEldestEntry(Map.Entry<String, List<Channel>> e) { return size() > 8; }
  };
  private final LinkedHashMap<String, Channel> favourites = new LinkedHashMap<>();
  /** Streams added with "Add stream URL" (this session). */
  private final List<Channel> customStreams = new ArrayList<>();
  private List<Channel> playlist;
  private List<PlutoTv.Channel> plutoChannels;
  private List<PlutoTv.Category> plutoCategories = List.of();
  private Map<String, PlutoTv.NowNext> plutoNowNext = Map.of();
  private String plutoRegion;

  // ---- XMLTV EPG state (EDT)
  private XmltvEpg.Guide epgGuide = XmltvEpg.Guide.EMPTY;
  private String epgSourceLabel = "";
  private boolean epgLoading;
  private String epgError = "";
  private boolean epgAutoInitialized;
  private long guideWindowOffsetMs = 0L;

  // ---- UI of the currently built page (EDT)
  private final DefaultListModel<Channel> model = new DefaultListModel<>();
  private JList<Channel> list;
  private JList<Channel> guideList;
  private JComponent guideRuler;
  private JLabel statusLabel;
  private JLabel epgBadgeLabel;
  private JPanel contextBar;
  private JPanel filterBar;
  private JPanel groupHolder;
  private CardLayout centerCards;
  private JPanel center;
  private JLabel emptyLabel;
  private final Map<Src, Theme.ChipButton> chips = new LinkedHashMap<>();
  private Theme.ChipButton channelsViewChip;
  private Theme.ChipButton guideViewChip;
  private Theme.PillButton epgSetupBtn;
  private int hoverIndex = -1;
  private int guideHoverIndex = -1;
  private javax.swing.Timer clockTimer;
  private javax.swing.Timer recTick;
  /** Logos are decoded at twice the larger tile (58 px), one size for the list and the guide. */
  private static final int LOGO_PX = 2 * 58;

  LiveTv(CosmiStream app, Path configDir) {
    this.app = app;
    this.configDir = configDir;
    this.favFile = configDir.resolve("livetv_favourites.tsv");
    this.customFile = configDir.resolve("livetv_custom.txt");
    this.pluto = new PlutoTv(configDir);
    readSettings();
    loadFavourites();
    loadCustomStreams();
  }

  /** After a restore: what is held here is replaced by the restored files and settings, so it can't be written back. */
  void reload() {
    favourites.clear();
    customStreams.clear();
    loadFavourites();
    loadCustomStreams();
    readSettings();
    famelackKind = null;
    playlist = null;
  }

  private void readSettings() {
    java.util.Properties p = app.prefs;
    String s = p.getProperty("livetv.source", Src.COUNTRIES.name());
    Src chosen = Src.COUNTRIES;
    for (Src v : Src.values()) if (v.name().equals(s)) chosen = v;
    if (!p.containsKey("livetv.source") && !p.getProperty("iptv.m3u", "").isBlank()) chosen = Src.PLAYLIST;
    src = chosen;
    String sys = Locale.getDefault().getCountry();
    countryCode = p.getProperty("livetv.country", sys != null && sys.matches("[A-Z]{2}") ? sys : "US");
    categoryId = p.getProperty("livetv.category", "news");
  }

  private boolean hideUnreliable() { return Boolean.parseBoolean(app.prefs.getProperty("livetv.hideUnreliable", "false")); }

  // =========================================================================================================
  // Page
  // =========================================================================================================

  JComponent buildPage() {
    JPanel root = app.pageRoot();
    JPanel north = new JPanel();
    north.setOpaque(false);
    north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));

    // ---- Top Header: Title + View Switcher (Channels / TV Guide) + EPG Setup + Add URL
    JPanel head = new JPanel(new BorderLayout(16, 0));
    head.setOpaque(false);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.add(app.pageTitle("Live TV", "Free broadcasts, M3U playlists & Electronic Program Guide (EPG)"), BorderLayout.WEST);

    JPanel headRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    headRight.setOpaque(false);

    channelsViewChip = new Theme.ChipButton("Channels", viewMode == ViewMode.CHANNELS);
    channelsViewChip.addActionListener(e -> setViewMode(ViewMode.CHANNELS));
    guideViewChip = new Theme.ChipButton("TV Guide (EPG)", viewMode == ViewMode.GUIDE);
    guideViewChip.addActionListener(e -> setViewMode(ViewMode.GUIDE));

    epgSetupBtn = new Theme.PillButton(epgGuide.isEmpty() ? "EPG Setup" : "EPG Active",
        Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.CALENDAR);
    epgSetupBtn.setToolTipText("Load an XMLTV EPG URL or upload a .xml / .xml.gz guide");
    epgSetupBtn.addActionListener(e -> openEpgSetupDialog());

    // Radio stations (RadioUi) open from here rather than as their own sidebar tab.
    Theme.PillButton radioBtn = new Theme.PillButton("Radio", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.RADIO);
    radioBtn.setToolTipText("Live radio stations worldwide (Radio Browser)");
    radioBtn.addActionListener(e -> app.navigateTo("Radio"));

    // Xtream Codes login, from any source (it opens My playlist with the provider's channels).
    Theme.PillButton xtreamHeadBtn = new Theme.PillButton("Xtream Codes", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.LINK);
    xtreamHeadBtn.setToolTipText("Log in to an IPTV provider with server, username and password");
    xtreamHeadBtn.addActionListener(e -> openXtreamDialog(null));

    Theme.PillButton addBtn = new Theme.PillButton("Stream URL", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.PLUS);
    addBtn.setToolTipText("Play a direct HLS/MP4 live stream URL");
    addBtn.addActionListener(e -> addStreamUrl());

    headRight.add(channelsViewChip);
    headRight.add(guideViewChip);
    headRight.add(Box.createHorizontalStrut(4));
    headRight.add(radioBtn);
    headRight.add(xtreamHeadBtn);
    // Recordings, on every source: while something records (or waits for its time) "● REC 1" in red.
    Theme.PillButton recordingsBtn = new Theme.PillButton("Recordings", Theme.PillButton.Style.OUTLINE).compact()
        .withIcon(Theme.Icon.RECORD);
    recordingsBtn.setToolTipText("Recordings: running, scheduled and saved");
    recordingsBtn.addActionListener(e -> openRecordingsDialog());
    if (recTick != null) recTick.stop(); // the page being replaced must not stay alive through it
    recTick = new javax.swing.Timer(2000, e -> {
      long rec = Recorder.JOBS.stream().filter(j -> j.state == Recorder.State.RECORDING).count();
      long waiting = Recorder.JOBS.stream().filter(j -> j.state == Recorder.State.WAITING).count();
      String label = rec > 0 ? "\u25CF REC " + rec : waiting > 0 ? "Recordings \u00B7 " + waiting + " scheduled" : "Recordings";
      if (!label.equals(recordingsBtn.getText())) {
        recordingsBtn.setText(label);
        recordingsBtn.setForeground(rec > 0 ? new Color(0xE5, 0x39, 0x35) : Theme.TEXT);
        recordingsBtn.revalidate();
      }
    });
    recTick.start();
    headRight.add(recordingsBtn);
    headRight.add(epgSetupBtn);
    headRight.add(addBtn);

    JPanel headRightWrap = new JPanel(new GridBagLayout());
    headRightWrap.setOpaque(false);
    headRightWrap.add(headRight);
    head.add(headRightWrap, BorderLayout.EAST);
    head.setMaximumSize(new Dimension(Integer.MAX_VALUE, head.getPreferredSize().height));
    north.add(head);
    north.add(Box.createVerticalStrut(14));

    // ---- Source Tabs + Hide Unreliable Toggle
    JPanel srcRow = new JPanel(new BorderLayout());
    srcRow.setOpaque(false);
    srcRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    JPanel chipRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    chipRow.setOpaque(false);
    chips.clear();
    for (Src s : Src.values()) {
      Theme.ChipButton c = new Theme.ChipButton(s.label, s == src);
      c.addActionListener(e -> selectSource(s));
      chips.put(s, c);
      chipRow.add(c);
    }
    srcRow.add(chipRow, BorderLayout.WEST);

    JPanel toggleRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    toggleRow.setOpaque(false);
    JLabel tl = new JLabel("Hide geo-blocked & part-time");
    tl.setFont(Theme.font(Font.PLAIN, 13f));
    tl.setForeground(Theme.TEXT_MUTED);
    tl.setToolTipText("Hide channels marked [Geo-blocked] or [Not 24/7] in the lists");
    Theme.ToggleSwitch hide = new Theme.ToggleSwitch(hideUnreliable(), on -> {
      app.prefs.setProperty("livetv.hideUnreliable", Boolean.toString(on));
      app.savePrefs();
      refilter();
    });
    toggleRow.add(tl);
    toggleRow.add(hide);
    srcRow.add(toggleRow, BorderLayout.EAST);
    srcRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, srcRow.getPreferredSize().height));
    north.add(srcRow);
    north.add(Box.createVerticalStrut(12));

    // ---- Source-specific Controls Bar (Country/Category/Playlist URL)
    contextBar = new JPanel();
    contextBar.setOpaque(false);
    contextBar.setLayout(new BoxLayout(contextBar, BoxLayout.X_AXIS));
    contextBar.setAlignmentX(Component.LEFT_ALIGNMENT);
    contextBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(44)));
    north.add(contextBar);

    // ---- Dedicated Filter & Search Bar (shown for My playlist too so users can search & filter 200+ channels!)
    filterBar = new JPanel();
    filterBar.setOpaque(false);
    filterBar.setLayout(new BoxLayout(filterBar, BoxLayout.X_AXIS));
    filterBar.setAlignmentX(Component.LEFT_ALIGNMENT);
    filterBar.setBorder(Theme.pad(10, 0, 0, 0));
    filterBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(54)));
    north.add(filterBar);
    north.add(Box.createVerticalStrut(8));

    // ---- Status + EPG Indicator Strip
    JPanel statusStrip = new JPanel(new BorderLayout(12, 0));
    statusStrip.setOpaque(false);
    statusStrip.setAlignmentX(Component.LEFT_ALIGNMENT);
    statusStrip.setBorder(Theme.pad(0, 6, 4, 6));
    statusLabel = new JLabel(" ");
    statusLabel.setFont(Theme.font(Font.BOLD, 12.5f));
    epgBadgeLabel = new JLabel("");
    epgBadgeLabel.setFont(Theme.font(Font.PLAIN, 12.5f));
    epgBadgeLabel.setForeground(Theme.TEXT_MUTED);
    epgBadgeLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    epgBadgeLabel.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { openEpgSetupDialog(); }
    });
    statusStrip.add(statusLabel, BorderLayout.WEST);
    statusStrip.add(epgBadgeLabel, BorderLayout.EAST);
    statusStrip.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(26)));
    north.add(statusStrip);

    // ---- Center Cards: 1) Channels List, 2) TV Guide (EPG) Grid, 3) Empty/Setup State
    list = new JList<>(model);
    list.setOpaque(false);
    list.setBackground(new Color(0, 0, 0, 0));
    list.setFixedCellHeight(ROW_H);
    list.setCellRenderer(new ChannelRenderer());
    list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    list.setBorder(Theme.pad(4, 0, 40, 4));
    installListInput(list);
    JScrollPane sp = Theme.modernScroll(list, false);
    sp.getVerticalScrollBar().setUnitIncrement(ROW_H / 2);

    JPanel guidePanel = buildGuidePanel();

    JPanel empty = new JPanel(new GridBagLayout());
    empty.setOpaque(false);
    JPanel emptyBox = new JPanel();
    emptyBox.setOpaque(false);
    emptyBox.setLayout(new BoxLayout(emptyBox, BoxLayout.Y_AXIS));
    JComponent tile = Theme.iconTile(Theme.Icon.TV, 72, Theme.GOLD);
    tile.setAlignmentX(Component.CENTER_ALIGNMENT);
    emptyLabel = new JLabel(" ", SwingConstants.CENTER);
    emptyLabel.setFont(Theme.font(Font.PLAIN, 15f));
    emptyLabel.setForeground(Theme.TEXT_MUTED);
    emptyLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
    emptyBox.add(tile);
    emptyBox.add(Box.createVerticalStrut(16));
    emptyBox.add(emptyLabel);
    empty.add(emptyBox);

    centerCards = new CardLayout();
    center = new JPanel(centerCards);
    center.setOpaque(false);
    center.add(sp, "list");
    center.add(guidePanel, "guide");
    center.add(empty, "empty");

    root.add(north, BorderLayout.NORTH);
    root.add(center, BorderLayout.CENTER);

    rebuildContextBar();
    updateStatus();
    updateEpgBadge();
    refilter();

    // Repaint EPG progress bars every 60s while Live TV is visible
    if (clockTimer != null) clockTimer.stop();
    clockTimer = new javax.swing.Timer(60_000, e -> {
      if (root.isShowing()) {
        if (list != null) list.repaint();
        if (guideList != null) guideList.repaint();
        if (guideRuler != null) guideRuler.repaint();
      }
    });
    clockTimer.start();

    root.addHierarchyListener(e -> {
      if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0) {
        if (root.isShowing()) {
          if (!epgAutoInitialized) {
            epgAutoInitialized = true;
            autoLoadSavedEpg();
          }
          if (loaded.isEmpty() && !loading) loadSource();
        }
      }
    });
    return root;
  }

  private JPanel buildGuidePanel() {
    JPanel panel = new JPanel(new BorderLayout(0, 8));
    panel.setOpaque(false);

    // Top bar: Time navigation (-2h / Now / +2h) + Time ruler
    JPanel topBar = new JPanel(new BorderLayout(10, 0));
    topBar.setOpaque(false);

    JPanel navControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    navControls.setOpaque(false);
    navControls.setPreferredSize(new Dimension(GUIDE_LEFT_W, 38));
    Theme.PillButton prevBtn = new Theme.PillButton("-2h", Theme.PillButton.Style.OUTLINE).compact();
    prevBtn.addActionListener(e -> {
      guideWindowOffsetMs = Math.max(-6L * 3600_000L, guideWindowOffsetMs - 2L * 3600_000L);
      repaintGuide();
    });
    Theme.PillButton nowBtn = new Theme.PillButton("Now", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    nowBtn.addActionListener(e -> {
      guideWindowOffsetMs = 0L;
      repaintGuide();
    });
    Theme.PillButton nextBtn = new Theme.PillButton("+2h", Theme.PillButton.Style.OUTLINE).compact();
    nextBtn.addActionListener(e -> {
      guideWindowOffsetMs = Math.min(24L * 3600_000L, guideWindowOffsetMs + 2L * 3600_000L);
      repaintGuide();
    });
    navControls.add(prevBtn);
    navControls.add(nowBtn);
    navControls.add(nextBtn);

    guideRuler = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(Theme.SURFACE);
        g2.fillRoundRect(0, 0, w, h, 14, 14);
        long winStart = guideWindowStartMs();
        long now = System.currentTimeMillis();
        g2.setFont(Theme.font(Font.BOLD, 12f));
        FontMetrics fm = g2.getFontMetrics();
        int slots = 6; // 6 x 30min = 3 hours
        for (int i = 0; i < slots; i++) {
          int x = (int) ((i * (long) w) / slots);
          long t = winStart + i * 30L * 60_000L;
          g2.setColor(Theme.alpha(Theme.TEXT, 22));
          if (i > 0) g2.drawLine(x, 6, x, h - 6);
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(XmltvEpg.formatTime(t), x + 10, (h + fm.getAscent() - fm.getDescent()) / 2);
        }
        // Current time marker
        if (now >= winStart && now <= winStart + GUIDE_WINDOW_MS) {
          int nx = (int) (((now - winStart) * (long) w) / GUIDE_WINDOW_MS);
          g2.setColor(Theme.GOLD);
          g2.fillRoundRect(nx - 2, 3, 4, h - 6, 4, 4);
        }
        g2.dispose();
      }
    };
    guideRuler.setPreferredSize(new Dimension(400, 38));
    topBar.add(navControls, BorderLayout.WEST);
    topBar.add(guideRuler, BorderLayout.CENTER);
    panel.add(topBar, BorderLayout.NORTH);

    guideList = new JList<>(model);
    guideList.setOpaque(false);
    guideList.setBackground(new Color(0, 0, 0, 0));
    guideList.setFixedCellHeight(GUIDE_ROW_H);
    guideList.setCellRenderer(new GuideRowRenderer());
    guideList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    guideList.setBorder(Theme.pad(2, 0, 40, 4));
    installGuideInput(guideList);
    JScrollPane gsp = Theme.modernScroll(guideList, false);
    gsp.getVerticalScrollBar().setUnitIncrement(GUIDE_ROW_H / 2);
    panel.add(gsp, BorderLayout.CENTER);
    return panel;
  }

  private void setViewMode(ViewMode mode) {
    if (viewMode == mode) return;
    viewMode = mode;
    if (channelsViewChip != null) channelsViewChip.setActive(mode == ViewMode.CHANNELS);
    if (guideViewChip != null) guideViewChip.setActive(mode == ViewMode.GUIDE);
    refilter();
  }

  private void repaintGuide() {
    if (guideRuler != null) guideRuler.repaint();
    if (guideList != null) guideList.repaint();
  }

  private long guideWindowStartMs() {
    long now = System.currentTimeMillis();
    long halfHour = 30L * 60_000L;
    long snapped = (now / halfHour) * halfHour;
    return snapped + guideWindowOffsetMs;
  }

  private void selectSource(Src s) {
    if (s == src && !loaded.isEmpty()) return;
    src = s;
    app.prefs.setProperty("livetv.source", s.name());
    app.savePrefs();
    for (Map.Entry<Src, Theme.ChipButton> e : chips.entrySet()) e.getValue().setActive(e.getKey() == s);
    groupFilter = "All";
    loaded = List.of();
    rebuildContextBar();
    loadSource();
  }

  private void loadSource() {
    switch (src) {
      case COUNTRIES -> loadPlaylistUrl(IPTV + "countries/" + countryCode.toLowerCase(Locale.ROOT) + ".m3u",
          "Couldn't load channels for " + countryName(countryCode));
      case CATEGORIES -> loadPlaylistUrl(IPTV + "categories/" + categoryId + ".m3u", "Couldn't load " + categoryName(categoryId));
      case FAVOURITES -> {
        gen++;
        loading = false;
        loaded = new ArrayList<>(favourites.values());
        setStatus(loaded.isEmpty() ? "" : loaded.size() + " favourite" + (loaded.size() == 1 ? "" : "s"), false);
        refilter();
      }
      case PLUTO -> loadPluto();
      case FAMELACK -> loadFamelack();
      case PLAYLIST -> {
        String saved = app.prefs.getProperty("iptv.m3u", "");
        if (playlist == null && "local:m3u".equals(saved)) {
          loadUploadedPlaylistFile();
        } else if (playlist == null && !saved.isBlank()) {
          loadCustomPlaylist(saved);
        } else {
          gen++;
          loading = false;
          showPlaylist();
        }
      }
    }
  }

  // ---- context & filter bars --------------------------------------------------------------------------

  private void rebuildContextBar() {
    if (contextBar == null || filterBar == null) return;
    contextBar.removeAll();
    filterBar.removeAll();
    filterBar.setVisible(false);

    switch (src) {
      case COUNTRIES -> {
        contextBar.add(selectorPill(countryCode, countryName(countryCode), "Choose a country", this::pickCountry));
        contextBar.add(Box.createHorizontalStrut(10));
        addGroupAndSearch(contextBar);
      }
      case CATEGORIES -> {
        contextBar.add(selectorPill(null, categoryName(categoryId), "Choose a category", this::pickCategory));
        contextBar.add(Box.createHorizontalStrut(10));
        addGroupAndSearch(contextBar);
      }
      case FAVOURITES -> addGroupAndSearch(contextBar);
      case PLUTO -> {
        if (plutoChannels != null && plutoChannels.isEmpty()) break;
        List<String> opts = new ArrayList<>(List.of("All categories"));
        for (PlutoTv.Category c : plutoCategories) opts.add(c.name());
        if (!opts.contains(plutoCategory)) plutoCategory = "All categories";
        contextBar.add(app.dropdownPill(opts.toArray(new String[0]), plutoCategory, 260, v -> {
          plutoCategory = v;
          refilter();
        }));
        contextBar.add(Box.createHorizontalStrut(10));
        contextBar.add(searchBox());
      }
      case FAMELACK -> {
        contextBar.add(app.dropdownPill(new String[]{"TV", "Radio", "Webcams"}, famelackKindLabel(), 160, v -> {
          famelackKind = "Radio".equals(v) ? "radio" : "Webcams".equals(v) ? "webcams" : "tv";
          app.prefs.setProperty("livetv.famelackKind", famelackKind);
          app.savePrefs();
          groupFilter = "All";
          loadSource();
        }));
        contextBar.add(Box.createHorizontalStrut(10));
        contextBar.add(selectorPill(countryCode, countryName(countryCode), "Choose a country", this::pickCountry));
        contextBar.add(Box.createHorizontalStrut(10));
        addGroupAndSearch(contextBar);
      }
      case PLAYLIST -> {
        buildPlaylistBar();
        filterBar.setVisible(true);
        addGroupAndSearch(filterBar);
        filterBar.add(Box.createHorizontalGlue());
      }
    }
    contextBar.add(Box.createHorizontalGlue());
    contextBar.revalidate();
    contextBar.repaint();
    filterBar.revalidate();
    filterBar.repaint();
  }

  private void addGroupAndSearch(JPanel target) {
    groupHolder = new JPanel(new BorderLayout());
    groupHolder.setOpaque(false);
    groupHolder.setMaximumSize(Theme.dim(240, 42));
    groupHolder.setPreferredSize(Theme.dim(240, 42));
    target.add(groupHolder);
    target.add(Box.createHorizontalStrut(10));
    target.add(searchBox());
    rebuildGroupDropdown();
  }

  private JComponent searchBox() {
    JTextField f = CosmiStream.placeholderField(query);
    Theme.RoundedPanel pill = app.searchPill(f, "Search channels or shows", 340, 42, Theme.SURFACE);
    // A long channel list is filtered once typing pauses, not on every key.
    javax.swing.Timer debounce = new javax.swing.Timer(150, e -> refilter());
    debounce.setRepeats(false);
    f.getDocument().addDocumentListener(new DocumentListener() {
      private void go() {
        query = f.getText().trim();
        debounce.restart();
      }
      @Override public void insertUpdate(DocumentEvent e) { go(); }
      @Override public void removeUpdate(DocumentEvent e) { go(); }
      @Override public void changedUpdate(DocumentEvent e) { go(); }
    });
    return pill;
  }

  /** Group filter: "All groups (n)" plus each group-title with its channel count. */
  private void rebuildGroupDropdown() {
    if (groupHolder == null || src == Src.PLUTO) return;
    Map<String, Integer> counts = new HashMap<>();
    boolean hide = hideUnreliable();
    int total = 0;
    for (Channel c : loaded) {
      if (hide && c.unreliable()) continue;
      total++;
      for (String g : c.groups()) counts.merge(g, 1, Integer::sum);
    }
    List<String> groups = new ArrayList<>(counts.keySet());
    groups.sort(String.CASE_INSENSITIVE_ORDER);
    Map<String, String> byLabel = new LinkedHashMap<>();
    byLabel.put("All groups (" + total + ")", "All");
    for (String g : groups) byLabel.put(g + " (" + counts.get(g) + ")", g);
    if (!"All".equals(groupFilter) && !counts.containsKey(groupFilter)) groupFilter = "All";
    String current = "All groups (" + total + ")";
    for (Map.Entry<String, String> e : byLabel.entrySet()) if (e.getValue().equals(groupFilter)) current = e.getKey();
    groupHolder.removeAll();
    JComponent dd = app.dropdownPill(byLabel.keySet().toArray(new String[0]), current, 240, v -> {
      groupFilter = byLabel.getOrDefault(v, "All");
      refilter();
    });
    dd.setToolTipText("Filter by channel group");
    groupHolder.add(dd, BorderLayout.CENTER);
    groupHolder.revalidate();
    groupHolder.repaint();
  }

  /** Rounded selector: flag / code badge + name + chevron. */
  private JComponent selectorPill(String code, String text, String tip, Consumer<JComponent> onClick) {
    final boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(hov[0] ? Theme.SURFACE_ALT : Theme.SURFACE);
        g2.fillRoundRect(0, 0, w, h, h, h);
        int x = 18;
        if (code != null) x += paintFlag(g2, code, flagOf(code), x, (h - 22) / 2, 22) + 10;
        else {
          Theme.drawIcon(g2, Theme.Icon.SLIDERS, x, (h - 18) / 2.0, 18, Theme.GOLD);
          x += 28;
        }
        g2.setFont(Theme.font(Font.BOLD, 14f));
        g2.setColor(Theme.TEXT);
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(ellipsize(I18n.display(text), fm, w - x - 44), x, (h + fm.getAscent() - fm.getDescent()) / 2);
        Theme.drawIcon(g2, Theme.Icon.CHEVRON_DOWN, w - 34, (h - 16) / 2.0, 16, Theme.TEXT_MUTED);
        g2.dispose();
      }
    };
    Dimension d = Theme.dim(280, 42);
    c.setPreferredSize(d);
    c.setMaximumSize(d);
    c.setToolTipText(Theme.plain(tip));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { onClick.accept(c); }
    });
    return c;
  }

  private void buildPlaylistBar() {
    String saved = app.prefs.getProperty("iptv.m3u", "");
    JTextField m3uField = CosmiStream.placeholderField("local:m3u".equals(saved) ? "" : saved);
    Theme.RoundedPanel fieldWrap = new Theme.RoundedPanel(999, Theme.SURFACE);
    fieldWrap.setLayout(new BorderLayout(10, 0));
    fieldWrap.setBorder(Theme.pad(0, 18, 0, 18));
    m3uField.setOpaque(false);
    m3uField.setBorder(BorderFactory.createEmptyBorder());
    m3uField.setForeground(Theme.TEXT);
    m3uField.setCaretColor(Theme.GOLD);
    m3uField.setFont(Theme.font(Font.PLAIN, 14f));
    m3uField.putClientProperty("placeholder", "M3U playlist URL (https://...)");
    fieldWrap.add(Theme.iconLabel(Theme.Icon.LINK, 17, Theme.TEXT_MUTED), BorderLayout.WEST);
    fieldWrap.add(m3uField, BorderLayout.CENTER);
    fieldWrap.setPreferredSize(Theme.dim(400, 42));
    fieldWrap.setMaximumSize(Theme.dim(520, 42));
    Theme.PillButton loadBtn = new Theme.PillButton("Load", Theme.PillButton.Style.PRIMARY_GOLD).withIcon(Theme.Icon.DOWNLOAD);
    loadBtn.addActionListener(e -> loadCustomPlaylist(m3uField.getText().trim()));
    m3uField.addActionListener(e -> loadCustomPlaylist(m3uField.getText().trim()));
    Theme.PillButton uploadBtn = new Theme.PillButton("Upload M3U", Theme.PillButton.Style.OUTLINE).withIcon(Theme.Icon.FOLDER);
    uploadBtn.setToolTipText("Import a local .m3u or .m3u8 playlist file");
    uploadBtn.addActionListener(e -> uploadM3uFile(m3uField));
    Theme.PillButton preset = new Theme.PillButton("iptv-org: Science", Theme.PillButton.Style.GLASS).withIcon(Theme.Icon.GLOBE);
    preset.setToolTipText(PRESET_SCIENCE);
    preset.addActionListener(e -> {
      m3uField.setText(PRESET_SCIENCE);
      loadCustomPlaylist(PRESET_SCIENCE);
    });
    contextBar.add(fieldWrap);
    contextBar.add(Box.createHorizontalStrut(10));
    contextBar.add(loadBtn);
    contextBar.add(Box.createHorizontalStrut(10));
    contextBar.add(uploadBtn);
    Theme.PillButton xtreamBtn = new Theme.PillButton("Xtream Codes", Theme.PillButton.Style.OUTLINE).withIcon(Theme.Icon.LINK);
    xtreamBtn.setToolTipText("Log in to an IPTV provider with server, username and password");
    xtreamBtn.addActionListener(e -> openXtreamDialog(m3uField));
    contextBar.add(Box.createHorizontalStrut(10));
    contextBar.add(xtreamBtn);
    Theme.PillButton stalkerBtn = new Theme.PillButton("Stalker portal", Theme.PillButton.Style.OUTLINE).withIcon(Theme.Icon.LINK);
    stalkerBtn.setToolTipText("Sign in to a Stalker / Ministra (MAG) portal with its address and your MAC address");
    stalkerBtn.addActionListener(e -> openStalkerDialog(m3uField));
    contextBar.add(Box.createHorizontalStrut(10));
    contextBar.add(stalkerBtn);
    contextBar.add(Box.createHorizontalStrut(10));
    contextBar.add(preset);
  }

  /** Server + username + password of an Xtream Codes provider, saved as its playlist link (the guide comes with it). */
  private void openXtreamDialog(JTextField urlField) {
    Xtream.Login cur = Xtream.parse(app.prefs.getProperty("iptv.m3u", ""));
    JDialog dlg = new JDialog(app.frame, "Xtream Codes login", true);
    Theme.fitDialog(dlg, 520, 380);
    dlg.setLocationRelativeTo(app.frame);

    JPanel body = new JPanel(new BorderLayout(0, 14));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(22, 24, 20, 24));

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    JLabel h = new JLabel("Xtream Codes login");
    h.setFont(Theme.font(Font.BOLD, 19f));
    h.setForeground(Theme.TEXT);
    JLabel sub = new JLabel("The details your IPTV provider gave you. Live channels and the TV guide load from them.");
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    top.add(h);
    top.add(Box.createVerticalStrut(4));
    top.add(sub);

    JPanel mid = new JPanel();
    mid.setOpaque(false);
    mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));
    JTextField server = xtreamField(cur == null ? "" : cur.base(), "http://provider.example:8080");
    JTextField user = xtreamField(cur == null ? "" : cur.user(), "Username");
    JPasswordField pass = new JPasswordField(cur == null ? "" : cur.pass());
    styleXtreamField(pass, "Password");
    for (Object[] row : new Object[][]{{"Server", server}, {"Username", user}, {"Password", pass}}) {
      JLabel l = new JLabel(Theme.plain((String) row[0]));
      l.setFont(Theme.font(Font.BOLD, 12.5f));
      l.setForeground(Theme.TEXT);
      l.setAlignmentX(Component.LEFT_ALIGNMENT);
      mid.add(l);
      mid.add(Box.createVerticalStrut(5));
      mid.add((JComponent) row[1]);
      mid.add(Box.createVerticalStrut(10));
    }

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton ok = new Theme.PillButton("Log in", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    Runnable submit = () -> {
      Xtream.Login l = Xtream.login(server.getText(), user.getText(), new String(pass.getPassword()));
      if (l == null) {
        app.showError("Enter the server address, username and password.");
        return;
      }
      dlg.dispose();
      String url = l.playlistUrl();
      if (urlField != null) urlField.setText(url);
      if (src != Src.PLAYLIST) {
        // Opened from the header on another source: My playlist loads the saved link.
        app.prefs.setProperty("iptv.m3u", url);
        app.savePrefs();
        playlist = null;
        selectSource(Src.PLAYLIST);
      } else {
        loadCustomPlaylist(url);
      }
    };
    ok.addActionListener(e -> submit.run());
    pass.addActionListener(e -> submit.run());
    footer.add(cancel);
    footer.add(ok);

    body.add(top, BorderLayout.NORTH);
    body.add(mid, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  // =========================================================================================================
  // Recording
  // =========================================================================================================

  private java.nio.file.Path recordingsFolder() { return app.downloadFolder().resolve("Recordings"); }

  /** Records channel {@code c} (or {@code fixedUrl}, a catch-up address) from {@code startAt} to {@code stopAt}. */
  private static final java.time.format.DateTimeFormatter HM = java.time.format.DateTimeFormatter.ofPattern("HH:mm");

  private static String hm(long ms) {
    return HM.format(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()));
  }

  /**
   * How long to record channel {@code c}: the programme on now (with a guide), 30 min / 1 h / 2 h, until stopped
   * (at most 6 h), or a time and length of one's own (Schedule…).
   */
  private void showRecordMenu(Channel c, Component anchor, Consumer<Recorder.Job> started) {
    List<Object[]> items = new ArrayList<>(); // {label, action}; null = divider
    long now = System.currentTimeMillis();
    XmltvEpg.NowNext nn = epgGuide.isEmpty() ? null : epgGuide.nowNext(c.tvgId(), c.tvgName(), c.name(), now);
    if (nn != null && nn.now() != null) {
      XmltvEpg.Programme p = nn.now();
      items.add(new Object[]{I18n.display("This programme: " + p.title() + "  (until " + hm(p.stopMs()) + ")"),
          (Runnable) () -> started.accept(record(c, c.name() + " - " + p.title(), System.currentTimeMillis(), p.stopMs() + 120_000, null))});
      if (nn.next() != null) {
        XmltvEpg.Programme n = nn.next();
        items.add(new Object[]{I18n.display("Next: " + n.title() + "  (" + hm(n.startMs()) + "\u2013" + hm(n.stopMs()) + ")"),
            (Runnable) () -> started.accept(record(c, c.name() + " - " + n.title(),
                Math.max(System.currentTimeMillis(), n.startMs() - 60_000), n.stopMs() + 120_000, null))});
      }
      items.add(null);
    }
    for (int minutes : new int[]{30, 60, 120}) {
      String label = minutes < 60 ? minutes + " minutes" : (minutes / 60) + (minutes == 60 ? " hour" : " hours");
      items.add(new Object[]{I18n.display(label), (Runnable) () -> {
        long t = System.currentTimeMillis();
        started.accept(record(c, c.name() + " " + hm(t), t, t + minutes * 60_000L, null));
      }});
    }
    items.add(new Object[]{I18n.display("Until I stop it (at most 6 hours)"), (Runnable) () -> {
      long t = System.currentTimeMillis();
      started.accept(record(c, c.name() + " " + hm(t), t, t + 6 * 3_600_000L, null));
    }});
    items.add(null);
    items.add(new Object[]{I18n.display("Schedule\u2026"), (Runnable) () -> openScheduleRecordingDialog(c, anchor, started)});
    items.add(new Object[]{I18n.display("Recordings\u2026"), (Runnable) this::openRecordingsDialog});
    styledMenu(I18n.display("Record"), items).show(anchor, 0, anchor.getHeight() + Theme.s(4));
  }

  /** A popup in the app's style (a rounded card, rows that light up under the pointer) instead of Swing's default. */
  private static JPopupMenu styledMenu(String heading, List<Object[]> items) {
    JPopupMenu popup = new JPopupMenu();
    popup.setBorder(BorderFactory.createEmptyBorder());
    popup.setBackground(Theme.SURFACE);
    Theme.RoundedPanel card = new Theme.RoundedPanel(16, Theme.SURFACE);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(Theme.pad(8, 8, 8, 8));
    JLabel head = new JLabel(Theme.plain(heading.toUpperCase(java.util.Locale.ROOT)));
    head.setFont(Theme.tracked(Font.BOLD, 11f, 0.12f));
    head.setForeground(Theme.TEXT_MUTED);
    head.setBorder(Theme.pad(4, 10, 6, 0));
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.add(head);
    for (Object[] it : items) {
      if (it == null) {
        JPanel line = new JPanel() {
          @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, Theme.s(9)); }
          @Override public Dimension getPreferredSize() { return new Dimension(Theme.s(10), Theme.s(9)); }
          @Override protected void paintComponent(Graphics g) {
            g.setColor(Theme.alpha(Theme.TEXT, 28));
            g.fillRect(Theme.s(10), getHeight() / 2, getWidth() - Theme.s(20), 1);
          }
        };
        line.setOpaque(false);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(line);
        continue;
      }
      Theme.RoundedPanel row = new Theme.RoundedPanel(10, new Color(0, 0, 0, 0));
      row.setLayout(new BorderLayout());
      row.setBorder(Theme.pad(8, 10, 8, 14));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(40)));
      JLabel l = new JLabel(Theme.plain((String) it[0]));
      l.setFont(Theme.font(Font.BOLD, 13.5f));
      l.setForeground(Theme.TEXT);
      row.add(l, BorderLayout.CENTER);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      Runnable action = (Runnable) it[1];
      row.addMouseListener(new java.awt.event.MouseAdapter() {
        @Override public void mouseEntered(java.awt.event.MouseEvent e) { row.setColors(Theme.SURFACE_ALT, Theme.SURFACE_ALT, null); row.repaint(); }
        @Override public void mouseExited(java.awt.event.MouseEvent e) { row.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), null); row.repaint(); }
        @Override public void mouseClicked(java.awt.event.MouseEvent e) {
          popup.setVisible(false);
          SwingUtilities.invokeLater(action);
        }
      });
      card.add(row);
    }
    popup.add(card);
    return popup;
  }

  /** A timer of one's own: start date and time, and length. */
  private void openScheduleRecordingDialog(Channel c, Component anchor, Consumer<Recorder.Job> started) {
    java.util.Calendar cal = java.util.Calendar.getInstance();
    cal.add(java.util.Calendar.MINUTE, 30 - cal.get(java.util.Calendar.MINUTE) % 30);
    cal.set(java.util.Calendar.SECOND, 0);
    cal.set(java.util.Calendar.MILLISECOND, 0);
    JSpinner start = new JSpinner(new SpinnerDateModel(cal.getTime(), null, null, java.util.Calendar.MINUTE));
    start.setEditor(new JSpinner.DateEditor(start, "EEE d MMM  HH:mm"));
    JSpinner length = new JSpinner(new SpinnerNumberModel(60, 5, 720, 5));
    JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
    form.add(new JLabel("Channel"));
    form.add(new JLabel(Theme.plain(c.name())));
    form.add(new JLabel("Starts"));
    form.add(start);
    form.add(new JLabel("Length (minutes)"));
    form.add(length);
    JLabel note = new JLabel("<html><small>CosmiStream has to be running at that time.</small></html>");
    Object[] msg = {form, note};
    // Over the window the menu came from (the player's, in full screen), not behind it.
    Component parent = SwingUtilities.getWindowAncestor(anchor);
    int r = JOptionPane.showConfirmDialog(parent != null ? parent : app.frame, msg, "Schedule a recording",
        JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
    if (r != JOptionPane.OK_OPTION) return;
    long at = ((java.util.Date) start.getValue()).getTime();
    long len = ((Number) length.getValue()).longValue() * 60_000L;
    if (at + len <= System.currentTimeMillis()) {
      app.showError("That time has already passed.");
      return;
    }
    started.accept(record(c, c.name() + " " + hm(at), Math.max(at, System.currentTimeMillis()), at + len, null));
  }

  /** Finished recordings in the folder (.ts / .mp4), newest first. */
  private List<java.nio.file.Path> savedRecordings() {
    List<java.nio.file.Path> out = new ArrayList<>();
    try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.list(recordingsFolder())) {
      s.filter(p -> p.getFileName().toString().matches("(?i).+\\.(ts|mp4)$")).forEach(out::add);
    } catch (IOException e) {
      return out;
    }
    out.sort((a, b) -> Long.compare(b.toFile().lastModified(), a.toFile().lastModified()));
    return out;
  }

  /** Recordings started from the player's Record button, by channel key (so the button can stop them). */
  private final Map<String, Recorder.Job> liveRecordings = new java.util.concurrent.ConcurrentHashMap<>();

  private Recorder.Job record(Channel c, String title, long startAt, long stopAt, String fixedUrl) {
    Map<String, String> headers = new HashMap<>();
    if (c.userAgent() != null && !c.userAgent().isBlank()) headers.put("User-Agent", c.userAgent());
    if (c.referrer() != null && !c.referrer().isBlank()) headers.put("Referer", c.referrer());
    Recorder.Source source = () -> {
      if (fixedUrl != null) return fixedUrl;
      if (Stalker.isPlaceholder(c.url())) return Stalker.resolve(c.url());
      if (c.plutoId() != null) return pluto.streamUrl(c.plutoId());
      return c.url();
    };
    Recorder.Job job0 = Recorder.start(title, source, headers, recordingsFolder(), startAt, stopAt, job -> SwingUtilities.invokeLater(() -> {
      if (job.state == Recorder.State.DONE) setStatus("Recorded \u201C" + job.title + "\u201D", false);
      else if (job.state == Recorder.State.FAILED) setStatus("Recording \u201C" + job.title + "\u201D failed: " + job.error, true);
    }));
    long wait = startAt - System.currentTimeMillis();
    setStatus(wait > 60_000
        ? "Will record \u201C" + title + "\u201D at " + java.time.format.DateTimeFormatter.ofPattern("HH:mm")
            .format(java.time.Instant.ofEpochMilli(startAt).atZone(java.time.ZoneId.systemDefault()))
            + " (keep CosmiStream open)"
        : "Recording \u201C" + title + "\u201D to " + recordingsFolder(), false);
    return job0;
  }

  /** The recordings of this session: their state, Stop, and the folder they go to. */
  private void openRecordingsDialog() {
    // Over the window it is opened from (the player's, in full screen), not behind it.
    Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
    Window owner = active != null ? active : app.frame;
    JDialog dlg = new JDialog(owner, "Recordings", Dialog.ModalityType.APPLICATION_MODAL);
    Theme.fitDialog(dlg, 660, 520);
    dlg.setLocationRelativeTo(owner);
    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(20, 22, 18, 22));
    JLabel h = new JLabel("Recordings");
    h.setFont(Theme.font(Font.BOLD, 19f));
    h.setForeground(Theme.TEXT);
    body.add(h, BorderLayout.NORTH);
    JPanel col = new Theme.ScrollColumn();
    Runnable[] fill = new Runnable[1];
    fill[0] = () -> {
      col.removeAll();
      List<java.nio.file.Path> saved = savedRecordings();
      if (Recorder.JOBS.isEmpty() && saved.isEmpty()) {
        JLabel none = new JLabel("<html>Nothing recorded yet. Use Record in the live player or in a channel's schedule "
            + "(the programme on now, a length, or Schedule\u2026), or Save on a catch-up programme.</html>");
        none.setFont(Theme.font(Font.PLAIN, 13.5f));
        none.setForeground(Theme.TEXT_MUTED);
        none.setAlignmentX(Component.LEFT_ALIGNMENT);
        col.add(none);
      }
      java.time.format.DateTimeFormatter hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
      java.time.ZoneId zone = java.time.ZoneId.systemDefault();
      for (int i = Recorder.JOBS.size() - 1; i >= 0; i--) {
        Recorder.Job j = Recorder.JOBS.get(i);
        JPanel row = new JPanel(new BorderLayout(12, 0)) {
          @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(Theme.pad(6, 2, 6, 2));
        String state = switch (j.state) {
          case WAITING -> "Starts at " + hm.format(java.time.Instant.ofEpochMilli(j.startAtMs).atZone(zone));
          case RECORDING -> "Recording · " + (j.bytes / (1024 * 1024)) + " MB · until " + hm.format(java.time.Instant.ofEpochMilli(j.stopAtMs).atZone(zone));
          case DONE -> "Done · " + (j.bytes / (1024 * 1024)) + " MB";
          case FAILED -> "Failed" + (j.error == null ? "" : ": " + j.error);
          case CANCELLED -> "Stopped";
        };
        JLabel l = new JLabel("<html><b>" + escapeHtml(j.title) + "</b><br>" + escapeHtml(state) + "</html>");
        l.setFont(Theme.font(Font.PLAIN, 13f));
        l.setForeground(j.state == Recorder.State.FAILED ? Theme.DANGER : Theme.TEXT);
        row.add(l, BorderLayout.CENTER);
        if (j.active()) {
          Theme.PillButton stop = new Theme.PillButton(j.state == Recorder.State.WAITING ? "Cancel" : "Stop",
              Theme.PillButton.Style.OUTLINE).compact();
          stop.addActionListener(e -> { j.cancel(); SwingUtilities.invokeLater(fill[0]); });
          row.add(stop, BorderLayout.EAST);
        } else if (j.file != null) {
          Theme.PillButton play = new Theme.PillButton("Play", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.PLAY);
          java.nio.file.Path f = j.file;
          play.addActionListener(e -> {
            dlg.dispose();
            app.playInApp(j.title, "Recording", new PlayerOverlay.Source(f.toAbsolutePath().toString(), Map.of(), List.of(), 0, "Recording"), null, app.resumeContext(f.toAbsolutePath().toString()));
          });
          row.add(play, BorderLayout.EAST);
        }
        col.add(row);
      }
      // Recordings from earlier sessions: the files in the folder.
      java.util.Set<java.nio.file.Path> inJobs = new java.util.HashSet<>();
      for (Recorder.Job j : Recorder.JOBS) if (j.file != null) inJobs.add(j.file.toAbsolutePath());
      boolean header = false;
      for (java.nio.file.Path f : saved) {
        if (inJobs.contains(f.toAbsolutePath())) continue;
        if (!header) {
          JLabel h2 = new JLabel("Saved recordings");
          h2.setFont(Theme.font(Font.BOLD, 14.5f));
          h2.setForeground(Theme.TEXT);
          h2.setBorder(Theme.pad(14, 2, 6, 0));
          h2.setAlignmentX(Component.LEFT_ALIGNMENT);
          col.add(h2);
          header = true;
        }
        JPanel row = new JPanel(new BorderLayout(12, 0)) {
          @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setBorder(Theme.pad(6, 2, 6, 2));
        String name = f.getFileName().toString().replaceFirst("\\.(ts|mp4)$", "");
        long size;
        try { size = java.nio.file.Files.size(f); } catch (IOException ex) { size = 0; }
        JLabel l = new JLabel("<html><b>" + escapeHtml(name) + "</b><br>" + (size / (1024 * 1024)) + " MB</html>");
        l.setFont(Theme.font(Font.PLAIN, 13f));
        l.setForeground(Theme.TEXT);
        row.add(l, BorderLayout.CENTER);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        btns.setOpaque(false);
        Theme.PillButton play = new Theme.PillButton("Play", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.PLAY);
        play.addActionListener(e -> {
          dlg.dispose();
          app.playInApp(name, "Recording", new PlayerOverlay.Source(f.toAbsolutePath().toString(), Map.of(), List.of(), 0, "Recording"), null, app.resumeContext(f.toAbsolutePath().toString()));
        });
        Theme.PillButton del = new Theme.PillButton("Delete", Theme.PillButton.Style.SUBTLE).compact().withIcon(Theme.Icon.TRASH);
        del.addActionListener(e -> {
          int ok = JOptionPane.showConfirmDialog(dlg, "Delete \u201C" + name + "\u201D?", "Delete recording",
              JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
          if (ok != JOptionPane.OK_OPTION) return;
          try { java.nio.file.Files.deleteIfExists(f); } catch (IOException ex) { app.showError("Couldn't delete " + f); }
          fill[0].run();
        });
        btns.add(play);
        btns.add(del);
        row.add(btns, BorderLayout.EAST);
        col.add(row);
      }
      col.revalidate();
      col.repaint();
    };
    fill[0].run();
    javax.swing.Timer tick = new javax.swing.Timer(2000, e -> { if (Recorder.JOBS.stream().anyMatch(Recorder.Job::active)) fill[0].run(); });
    tick.start();
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosed(java.awt.event.WindowEvent e) { tick.stop(); }
    });
    body.add(Theme.modernScroll(col, false), BorderLayout.CENTER);
    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    footer.setOpaque(false);
    Theme.PillButton folder = new Theme.PillButton("Open folder", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.FOLDER);
    folder.addActionListener(e -> {
      try {
        java.nio.file.Files.createDirectories(recordingsFolder());
        java.awt.Desktop.getDesktop().open(recordingsFolder().toFile());
      } catch (IOException | RuntimeException ex) {
        app.showError("Couldn't open " + recordingsFolder());
      }
    });
    Theme.PillButton close = new Theme.PillButton("Close", Theme.PillButton.Style.OUTLINE).compact();
    close.addActionListener(e -> dlg.dispose());
    footer.add(folder);
    footer.add(close);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
    dlg.setVisible(true);
  }

  /** A Stalker / Ministra portal: its address and the MAC address the provider registered, saved as the playlist. */
  private void openStalkerDialog(JTextField urlField) {
    Stalker.Portal cur = Stalker.parse(app.prefs.getProperty("iptv.m3u", ""));
    JDialog dlg = new JDialog(app.frame, "Stalker portal", true);
    Theme.fitDialog(dlg, 520, 330);
    dlg.setLocationRelativeTo(app.frame);
    JPanel body = new JPanel(new BorderLayout(0, 14));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(22, 24, 20, 24));
    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    JLabel h = new JLabel("Stalker portal");
    h.setFont(Theme.font(Font.BOLD, 19f));
    h.setForeground(Theme.TEXT);
    JLabel sub = new JLabel("The portal address and the MAC address your provider registered (00:1A:79:…).");
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    top.add(h);
    top.add(Box.createVerticalStrut(4));
    top.add(sub);
    JPanel mid = new JPanel();
    mid.setOpaque(false);
    mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));
    JTextField portal = xtreamField(cur == null ? "" : cur.url(), "http://portal.example:8080/c/");
    JTextField mac = xtreamField(cur == null ? "" : cur.mac(), "00:1A:79:00:00:00");
    for (Object[] row : new Object[][]{{"Portal address", portal}, {"MAC address", mac}}) {
      JLabel l = new JLabel(Theme.plain((String) row[0]));
      l.setFont(Theme.font(Font.BOLD, 12.5f));
      l.setForeground(Theme.TEXT);
      l.setAlignmentX(Component.LEFT_ALIGNMENT);
      mid.add(l);
      mid.add(Box.createVerticalStrut(5));
      mid.add((JComponent) row[1]);
      mid.add(Box.createVerticalStrut(10));
    }
    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton ok = new Theme.PillButton("Sign in", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    Runnable submit = () -> {
      Stalker.Portal p = Stalker.portal(portal.getText(), mac.getText());
      if (p == null) {
        app.showError("Enter the portal address and a MAC address like 00:1A:79:12:34:56.");
        return;
      }
      dlg.dispose();
      String url = p.pref();
      if (urlField != null) urlField.setText(url);
      if (src != Src.PLAYLIST) {
        app.prefs.setProperty("iptv.m3u", url);
        app.savePrefs();
        playlist = null;
        selectSource(Src.PLAYLIST);
      } else {
        loadCustomPlaylist(url);
      }
    };
    ok.addActionListener(e -> submit.run());
    mac.addActionListener(e -> submit.run());
    footer.add(cancel);
    footer.add(ok);
    body.add(top, BorderLayout.NORTH);
    body.add(mid, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  private static JTextField xtreamField(String value, String placeholder) {
    JTextField f = CosmiStream.placeholderField(value);
    styleXtreamField(f, placeholder);
    return f;
  }

  private static void styleXtreamField(JTextField f, String placeholder) {
    f.setBackground(Theme.SURFACE_ALT);
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 13.5f));
    f.putClientProperty("placeholder", placeholder);
    f.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1, true),
        Theme.pad(9, 12, 9, 12)
    ));
    f.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
    f.setAlignmentX(Component.LEFT_ALIGNMENT);
  }

  private void uploadM3uFile(JTextField urlField) {
    Path picked = FilePicker.openFile(app.frame, "Upload M3U Playlist", null,
        "M3U Playlists (*.m3u, *.m3u8)", "m3u", "m3u8");
    if (picked == null) return;
    String fileName = picked.getFileName() == null ? "playlist.m3u" : picked.getFileName().toString();
    async("Reading " + fileName + "\u2026", () -> {
      if (Files.size(picked) > 32L * 1024 * 1024) throw new IOException("Playlist file is too large (> 32 MB)");
      String text = Files.readString(picked, StandardCharsets.UTF_8);
      List<Channel> chs = parseM3u(text, MAX_CHANNELS + 1);
      if (!chs.isEmpty()) {
        Path dest = configDir.resolve("live_uploaded.m3u");
        Files.createDirectories(dest.getParent());
        SecretStore.writeString(dest, text); // IPTV playlists often embed user:password in their URLs
      }
      return new Object[]{chs, XmltvEpg.extractM3uEpgUrls(text)};
    }, res -> {
      @SuppressWarnings("unchecked") List<Channel> chs = (List<Channel>) res[0];
      @SuppressWarnings("unchecked") List<String> m3uEpgs = (List<String>) res[1];
      boolean cut = trimToCap(chs);
      playlist = chs;
      if (!chs.isEmpty()) {
        app.prefs.setProperty("iptv.m3u", "local:m3u");
        app.prefs.setProperty("iptv.m3u.name", fileName);
        app.savePrefs();
        urlField.setText("");
      }
      setStatus(chs.isEmpty() ? "No channels found in " + fileName + "."
          : cut ? CUT_CHANNELS : "Loaded " + chs.size() + " channels from " + fileName + ".", chs.isEmpty());
      maybeAutoLoadM3uEpg(m3uEpgs);
      showPlaylist();
    }, err -> setStatus("Could not read M3U file: " + err, true));
  }

  private void loadUploadedPlaylistFile() {
    Path file = configDir.resolve("live_uploaded.m3u");
    String name = app.prefs.getProperty("iptv.m3u.name", "Uploaded M3U");
    if (!Files.isRegularFile(file)) {
      playlist = List.of();
      showPlaylist();
      return;
    }
    async("Loading " + name + "\u2026", () -> {
      String text = SecretStore.readString(file);
      return new Object[]{parseM3u(text, MAX_CHANNELS + 1), XmltvEpg.extractM3uEpgUrls(text)};
    }, res -> {
      @SuppressWarnings("unchecked") List<Channel> chs = (List<Channel>) res[0];
      @SuppressWarnings("unchecked") List<String> m3uEpgs = (List<String>) res[1];
      boolean cut = trimToCap(chs);
      playlist = chs;
      setStatus(chs.isEmpty() ? "No channels found in " + name + "."
          : cut ? CUT_CHANNELS : "Loaded " + chs.size() + " channels from " + name + ".", chs.isEmpty());
      maybeAutoLoadM3uEpg(m3uEpgs);
      showPlaylist();
    }, err -> setStatus("Could not load " + name + ": " + err, true));
  }

  // =========================================================================================================
  // XMLTV EPG Loading & Setup Dialog
  // =========================================================================================================

  private void autoLoadSavedEpg() {
    String saved = app.prefs.getProperty("livetv.epg.url", "").trim();
    if ("local:epg".equals(saved)) {
      Path local = configDir.resolve("live_uploaded.epg");
      if (Files.isRegularFile(local)) {
        loadEpgFileAsync(local, app.prefs.getProperty("livetv.epg.name", "Uploaded XMLTV"));
      }
    } else if (saved.startsWith("https://") || saved.startsWith("http://")) {
      loadEpgUrlAsync(saved, false);
    }
  }

  private void maybeAutoLoadM3uEpg(List<String> urls) {
    if (urls == null || urls.isEmpty()) return;
    if (!epgGuide.isEmpty() || epgLoading) return;
    String saved = app.prefs.getProperty("livetv.epg.url", "").trim();
    if (!saved.isEmpty()) return; // user explicitly configured their own EPG
    loadEpgUrlAsync(urls.get(0), false);
  }

  private void loadEpgUrlAsync(String url, boolean savePref) {
    int g = ++epgGen;
    epgLoading = true;
    epgError = "";
    updateEpgBadge();
    Thread t = new Thread(() -> {
      try {
        XmltvEpg.Guide loadedGuide = XmltvEpg.fetchUrl(url);
        SwingUtilities.invokeLater(() -> {
          if (g != epgGen) return;
          epgLoading = false;
          epgGuide = loadedGuide;
          epgSourceLabel = host(url);
          epgError = loadedGuide.isEmpty() ? "No programmes found in EPG" : "";
          if (savePref && !loadedGuide.isEmpty()) {
            app.prefs.setProperty("livetv.epg.url", url);
            app.savePrefs();
          }
          updateEpgBadge();
          refilter();
          sayIfGuideCut(loadedGuide);
        });
      } catch (Exception ex) {
        String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        SwingUtilities.invokeLater(() -> {
          if (g != epgGen) return;
          epgLoading = false;
          epgError = "EPG error: " + msg;
          updateEpgBadge();
        });
      }
    }, "cosmistream-epg-load");
    t.setDaemon(true);
    t.start();
  }

  private void loadEpgFileAsync(Path file, String label) {
    int g = ++epgGen;
    epgLoading = true;
    epgError = "";
    updateEpgBadge();
    Thread t = new Thread(() -> {
      try {
        XmltvEpg.Guide loadedGuide = XmltvEpg.readFile(file);
        SwingUtilities.invokeLater(() -> {
          if (g != epgGen) return;
          epgLoading = false;
          epgGuide = loadedGuide;
          epgSourceLabel = label;
          epgError = loadedGuide.isEmpty() ? "No programmes found in " + label : "";
          updateEpgBadge();
          refilter();
          sayIfGuideCut(loadedGuide);
        });
      } catch (Exception ex) {
        String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        SwingUtilities.invokeLater(() -> {
          if (g != epgGen) return;
          epgLoading = false;
          epgError = "EPG error: " + msg;
          updateEpgBadge();
        });
      }
    }, "cosmistream-epg-file");
    t.setDaemon(true);
    t.start();
  }

  private void sayIfGuideCut(XmltvEpg.Guide guide) {
    if (guide.programmeCount() >= XmltvEpg.MAX_PROGRAMMES) {
      setStatus("Only the first " + XmltvEpg.MAX_PROGRAMMES + " programmes are shown", false);
    }
  }

  private void updateEpgBadge() {
    if (epgSetupBtn != null) {
      epgSetupBtn.setText(epgLoading ? "Loading EPG\u2026" : (!epgGuide.isEmpty() ? "EPG Active" : "EPG Setup"));
    }
    if (epgBadgeLabel == null) return;
    if (epgLoading) {
      epgBadgeLabel.setText("Loading XMLTV TV Guide\u2026");
      epgBadgeLabel.setForeground(Theme.GOLD);
    } else if (!epgError.isBlank()) {
      epgBadgeLabel.setText(Theme.plain(epgError));
      epgBadgeLabel.setForeground(Theme.DANGER);
    } else if (!epgGuide.isEmpty()) {
      epgBadgeLabel.setText("EPG: " + epgGuide.channelCount() + " channels  \u00B7  " + epgGuide.programmeCount()
          + " programmes" + (epgSourceLabel.isBlank() ? "" : " (" + epgSourceLabel + ")"));
      epgBadgeLabel.setForeground(Theme.GOLD);
    } else {
      epgBadgeLabel.setText("No XMLTV EPG loaded  \u00B7  Click EPG Setup to add TV Guide");
      epgBadgeLabel.setForeground(Theme.TEXT_MUTED);
    }
  }

  private void openEpgSetupDialog() {
    JDialog dlg = new JDialog(app.frame, "Electronic Program Guide (XMLTV EPG)", true);
    Theme.fitDialog(dlg, 560, 310);
    dlg.setLocationRelativeTo(app.frame);

    JPanel body = new JPanel(new BorderLayout(0, 14));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(22, 24, 20, 24));

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    JLabel h = new JLabel("TV Guide (XMLTV EPG)");
    h.setFont(Theme.font(Font.BOLD, 19f));
    h.setForeground(Theme.TEXT);
    JLabel sub = new JLabel("Load an XMLTV .xml or .xml.gz guide to show Now Playing, progress bars, and upcoming schedules.");
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    top.add(h);
    top.add(Box.createVerticalStrut(4));
    top.add(sub);

    JPanel mid = new JPanel();
    mid.setOpaque(false);
    mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));

    String savedEpg = app.prefs.getProperty("livetv.epg.url", "");
    JTextField urlField = CosmiStream.placeholderField("local:epg".equals(savedEpg) ? "" : savedEpg);
    urlField.setBackground(Theme.SURFACE_ALT);
    urlField.setForeground(Theme.TEXT);
    urlField.setCaretColor(Theme.GOLD);
    urlField.setFont(Theme.font(Font.PLAIN, 13.5f));
    urlField.putClientProperty("placeholder", "https://example.com/epg.xml.gz");
    urlField.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1, true),
        Theme.pad(9, 12, 9, 12)
    ));
    urlField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
    mid.add(urlField);
    mid.add(Box.createVerticalStrut(12));

    JLabel infoLbl = new JLabel(Theme.plain(!epgGuide.isEmpty()
        ? "Active guide: " + epgGuide.channelCount() + " channels, " + epgGuide.programmeCount() + " programmes (" + epgSourceLabel + ")"
        : "Tip: M3U playlists with url-tvg=\"...\" automatically load their EPG when opened."));
    infoLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    infoLbl.setForeground(!epgGuide.isEmpty() ? Theme.GOLD : Theme.TEXT_MUTED);
    infoLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
    mid.add(infoLbl);

    JPanel actionsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 12));
    actionsRow.setOpaque(false);
    actionsRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    Theme.PillButton uploadBtn = new Theme.PillButton("Upload .xml / .xml.gz", Theme.PillButton.Style.OUTLINE)
        .compact().withIcon(Theme.Icon.FOLDER);
    uploadBtn.addActionListener(e -> {
      Path picked = FilePicker.openFile(app.frame, "Upload XMLTV EPG", null,
          "XMLTV Guides (*.xml, *.xml.gz, *.gz)", "xml", "gz");
      if (picked == null) return;
      String fname = picked.getFileName() == null ? "guide.xml" : picked.getFileName().toString();
      try {
        if (Files.size(picked) > XmltvEpg.MAX_FILE_BYTES) {
          app.showError("EPG file is too large (max 512 MB).");
          return;
        }
        Path dest = configDir.resolve("live_uploaded.epg");
        Files.createDirectories(dest.getParent());
        Files.copy(picked, dest, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        app.prefs.setProperty("livetv.epg.url", "local:epg");
        app.prefs.setProperty("livetv.epg.name", fname);
        app.savePrefs();
        dlg.dispose();
        loadEpgFileAsync(dest, fname);
      } catch (IOException ex) {
        app.showError("Couldn't save EPG file:\n" + ex.getMessage());
      }
    });
    actionsRow.add(uploadBtn);

    if (!epgGuide.isEmpty() || !savedEpg.isBlank()) {
      Theme.PillButton clearBtn = new Theme.PillButton("Clear EPG", Theme.PillButton.Style.OUTLINE).compact();
      clearBtn.addActionListener(e -> {
        epgGen++;
        epgLoading = false;
        epgGuide = XmltvEpg.Guide.EMPTY;
        epgSourceLabel = "";
        epgError = "";
        app.prefs.remove("livetv.epg.url");
        app.prefs.remove("livetv.epg.name");
        app.savePrefs();
        try { Files.deleteIfExists(configDir.resolve("live_uploaded.epg")); } catch (IOException ignored) {}
        updateEpgBadge();
        refilter();
        dlg.dispose();
      });
      actionsRow.add(clearBtn);
    }
    mid.add(actionsRow);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Close", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton load = new Theme.PillButton("Load EPG URL", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    Runnable submit = () -> {
      String u = urlField.getText().trim();
      if (!(u.startsWith("https://") || u.startsWith("http://"))) {
        app.showError("Enter an https:// or http:// XMLTV URL.");
        return;
      }
      dlg.dispose();
      loadEpgUrlAsync(u, true);
    };
    load.addActionListener(e -> submit.run());
    urlField.addActionListener(e -> submit.run());
    footer.add(cancel);
    footer.add(load);

    body.add(top, BorderLayout.NORTH);
    body.add(mid, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  private void openChannelScheduleDialog(Channel c) {
    long now = System.currentTimeMillis();
    List<XmltvEpg.Programme> progs = epgGuide.upcoming(c.tvgId(), c.tvgName(), c.name(), now, 24);

    JDialog dlg = new JDialog(app.frame, c.name() + " — TV Guide", true);
    Theme.fitDialog(dlg, 540, 560);
    dlg.setLocationRelativeTo(app.frame);

    JPanel body = new JPanel(new BorderLayout(0, 14));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(20, 22, 18, 22));

    JPanel head = new JPanel(new BorderLayout(12, 0));
    head.setOpaque(false);
    JPanel titles = new JPanel();
    titles.setOpaque(false);
    titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
    JLabel nameLbl = new JLabel(Theme.plain(c.name()));
    nameLbl.setFont(Theme.font(Font.BOLD, 19f));
    nameLbl.setForeground(Theme.TEXT);
    JLabel subLbl = new JLabel(Theme.plain((c.group() == null || c.group().isBlank() ? "Live TV" : c.group())
        + "  \u00B7  " + progs.size() + " upcoming programme" + (progs.size() == 1 ? "" : "s")));
    subLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    subLbl.setForeground(Theme.TEXT_MUTED);
    titles.add(nameLbl);
    titles.add(Box.createVerticalStrut(3));
    titles.add(subLbl);
    head.add(titles, BorderLayout.CENTER);

    Theme.PillButton watchBtn = new Theme.PillButton("Watch Live", Theme.PillButton.Style.PRIMARY_GOLD)
        .compact().withIcon(Theme.Icon.PLAY);
    watchBtn.addActionListener(e -> { dlg.dispose(); play(c); });
    JPanel headBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    headBtns.setOpaque(false);
    Theme.PillButton recMenuBtn = new Theme.PillButton("Record\u2026", Theme.PillButton.Style.OUTLINE)
        .compact().withIcon(Theme.Icon.RECORD);
    recMenuBtn.setToolTipText("Record this channel: the programme on now, a length, or a time of your own");
    recMenuBtn.addActionListener(e -> showRecordMenu(c, recMenuBtn, job -> {}));
    headBtns.add(recMenuBtn);
    headBtns.add(watchBtn);
    head.add(headBtns, BorderLayout.EAST);
    body.add(head, BorderLayout.NORTH);

    JPanel col = new Theme.ScrollColumn();
    // Catch-up: programmes that already aired, on a channel whose provider keeps an archive (newest first).
    Catchup.Info catchup = Catchup.of(c.url());
    if (catchup != null) {
      List<XmltvEpg.Programme> past = new ArrayList<>(epgGuide.window(c.tvgId(), c.tvgName(), c.name(),
          now - catchup.days() * 86_400_000L, now));
      past.removeIf(p -> !Catchup.available(catchup, p.startMs(), now));
      Collections.reverse(past);
      if (!past.isEmpty()) {
        JLabel h = new JLabel("Catch-up · the last " + catchup.days() + " day" + (catchup.days() == 1 ? "" : "s"));
        h.setFont(Theme.font(Font.BOLD, 14f));
        h.setForeground(Theme.TEXT);
        h.setBorder(Theme.pad(4, 4, 8, 0));
        h.setAlignmentX(Component.LEFT_ALIGNMENT);
        col.add(h);
        int shown = 0;
        for (XmltvEpg.Programme p : past) {
          if (shown++ >= 60) break;
          JPanel row = new JPanel(new BorderLayout(12, 0)) {
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
          };
          row.setOpaque(false);
          row.setAlignmentX(Component.LEFT_ALIGNMENT);
          row.setBorder(Theme.pad(4, 4, 4, 4));
          JLabel when = new JLabel("<html><b>" + XmltvEpg.formatTimeRange(p) + "</b>&nbsp;&nbsp;"
              + escapeHtml(p.title()) + (p.subTitle().isBlank() ? "" : " — " + escapeHtml(p.subTitle())) + "</html>");
          when.setFont(Theme.font(Font.PLAIN, 13f));
          when.setForeground(p.isAiringAt(now) ? Theme.GOLD : Theme.TEXT);
          row.add(when, BorderLayout.CENTER);
          Theme.PillButton w = new Theme.PillButton(p.isAiringAt(now) ? "From the start" : "Watch",
              Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.PLAY);
          w.addActionListener(e -> {
            String u = Catchup.url(c.url(), catchup, p.startMs(), p.stopMs(), System.currentTimeMillis());
            if (u == null) {
              app.showError("This channel's catch-up address couldn't be made.");
              return;
            }
            dlg.dispose();
            Channel archived = new Channel("catchup:" + c.key() + "@" + p.startMs(), c.name() + " · " + p.title(), c.group(), c.groups(), c.logo(), u,
                c.userAgent(), c.referrer(), false, false, c.quality(), null, null, c.tvgId(), c.tvgName());
            playFromList(List.of(archived), 0);
          });
          JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
          btns.setOpaque(false);
          if (!p.isAiringAt(now)) {
            Theme.PillButton save = new Theme.PillButton("Save", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.DOWNLOAD);
            save.setToolTipText("Save this programme from the archive to a file");
            save.addActionListener(e -> {
              String u = Catchup.url(c.url(), catchup, p.startMs(), p.stopMs(), System.currentTimeMillis());
              if (u == null) return;
              long dur = Math.max(60_000, p.stopMs() - p.startMs());
              record(c, c.name() + " - " + p.title(), System.currentTimeMillis(), System.currentTimeMillis() + dur * 2 + 300_000, u);
              save.setText("Saving");
              save.setEnabled(false);
            });
            btns.add(save);
          }
          btns.add(w);
          row.add(btns, BorderLayout.EAST);
          col.add(row);
        }
        JLabel next = new JLabel("Coming up");
        next.setFont(Theme.font(Font.BOLD, 14f));
        next.setForeground(Theme.TEXT);
        next.setBorder(Theme.pad(14, 4, 8, 0));
        next.setAlignmentX(Component.LEFT_ALIGNMENT);
        col.add(next);
      }
    }
    if (progs.isEmpty()) {
      JLabel empty = new JLabel("No XMLTV schedule entries matched this channel.");
      empty.setFont(Theme.font(Font.PLAIN, 14f));
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setBorder(Theme.pad(16, 4, 0, 0));
      col.add(empty);
    } else {
      for (XmltvEpg.Programme p : progs) {
        boolean airing = p.isAiringAt(now);
        Theme.RoundedPanel card = new Theme.RoundedPanel(14,
            airing ? Theme.alpha(Theme.GOLD, 30) : Theme.SURFACE_ALT) {
          @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
        };
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(Theme.pad(12, 14, 12, 14));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);

        String timeStr = XmltvEpg.formatTimeRange(p)
            + (airing ? "  \u00B7  ON NOW (" + p.progressPercent(now) + "%)" : "")
            + (!p.category().isBlank() ? "  \u00B7  " + p.category() : "");
        JLabel tLbl = new JLabel(timeStr);
        tLbl.setFont(Theme.font(Font.BOLD, 11.5f));
        tLbl.setForeground(airing ? Theme.GOLD : Theme.TEXT_MUTED);
        tLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        JLabel titleLbl = new JLabel(Theme.plain(p.title() + (!p.subTitle().isBlank() ? " — " + p.subTitle() : "")));
        titleLbl.setFont(Theme.font(Font.BOLD, 15f));
        titleLbl.setForeground(Theme.TEXT);
        titleLbl.setAlignmentX(Component.LEFT_ALIGNMENT);

        card.add(tLbl);
        card.add(Box.createVerticalStrut(3));
        card.add(titleLbl);
        if (!p.desc().isBlank()) {
          card.add(Box.createVerticalStrut(5));
          card.add(new RichLines(p.desc(), Theme.font(Font.PLAIN, 12.5f), Theme.TEXT_MUTED));
        }
        if (p.stopMs() > now) {
          // Recording: the programme on now from this moment, an upcoming one from its start (a minute either side).
          JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
          actions.setOpaque(false);
          actions.setAlignmentX(Component.LEFT_ALIGNMENT);
          actions.setBorder(Theme.pad(8, 0, 0, 0));
          Theme.PillButton rec = new Theme.PillButton(airing ? "Record" : "Record when it starts",
              Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.RECORD);
          rec.addActionListener(e -> {
            record(c, c.name() + " - " + p.title(), Math.max(System.currentTimeMillis(), p.startMs() - 60_000), p.stopMs() + 120_000, null);
            rec.setText(airing ? "Recording" : "Scheduled");
            rec.setEnabled(false);
          });
          actions.add(rec);
          card.add(actions);
        }
        col.add(card);
        col.add(Box.createVerticalStrut(8));
      }
    }
    body.add(Theme.modernScroll(col, false), BorderLayout.CENTER);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    footer.setOpaque(false);
    Theme.PillButton close = new Theme.PillButton("Close", Theme.PillButton.Style.OUTLINE).compact();
    close.addActionListener(e -> dlg.dispose());
    footer.add(close);
    body.add(footer, BorderLayout.SOUTH);

    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  // =========================================================================================================
  // Loading
  // =========================================================================================================

  private static String escapeHtml(String t) {
    return t == null ? "" : t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private interface Work<T> { T run() throws IOException; }

  private <T> void async(String what, Work<T> work, Consumer<T> ok, Consumer<String> err) {
    int g = ++gen;
    loading = true;
    setStatus(what, false);
    Thread t = new Thread(() -> {
      T result = null;
      String error = null;
      try {
        result = work.run();
      } catch (IOException | RuntimeException ex) {
        error = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
      }
      T r = result;
      String e = error;
      SwingUtilities.invokeLater(() -> {
        if (g != gen) return;
        loading = false;
        if (e != null) err.accept(e);
        else ok.accept(r);
      });
    }, "cosmistream-livetv");
    t.setDaemon(true);
    t.start();
  }

  // ---- Famelack (famelack.com: free live TV, radio and public webcams, by country) ---------------------------

  static final String FAMELACK_DATA = "https://data.famelack.com/";
  private String famelackKind;
  private final Map<String, List<Channel>> famelackCache = new java.util.concurrent.ConcurrentHashMap<>();

  private String famelackKindLabel() {
    if (famelackKind == null) famelackKind = app.prefs.getProperty("livetv.famelackKind", "tv");
    return "radio".equals(famelackKind) ? "Radio" : "webcams".equals(famelackKind) ? "Webcams" : "TV";
  }

  private void loadFamelack() {
    famelackKindLabel();
    String kind = famelackKind;
    String cc = countryCode.toLowerCase(Locale.ROOT);
    String url = FAMELACK_DATA + kind + "/countries/" + cc + ".json";
    List<Channel> cached = famelackCache.get(url);
    if (cached != null) {
      gen++;
      loading = false;
      loaded = cached;
      setStatus(countLine(cached) + "  \u00B7  Famelack", false);
      rebuildGroupDropdown();
      refilter();
      return;
    }
    loaded = List.of();
    refilter();
    async("Loading channels\u2026", () -> parseFamelack(fetch(url), kind), chs -> {
      famelackCache.put(url, chs);
      loaded = chs;
      setStatus(chs.isEmpty() ? "Famelack has no " + famelackKindLabel().toLowerCase(Locale.ROOT) + " for "
          + countryName(countryCode) + "." : countLine(chs) + "  \u00B7  Famelack", chs.isEmpty());
      rebuildGroupDropdown();
      refilter();
    }, err -> {
      setStatus("Couldn't load Famelack for " + countryName(countryCode) + ": " + err, true);
      refilter();
    });
  }

  /**
   * Famelack's JSON: [{nanoid, name, sources: {streams: [...], youtube: [embed urls]}, languages, isGeoBlocked}].
   * The first direct stream plays; a YouTube-only channel plays its live video through the YouTube player.
   */
  static List<Channel> parseFamelack(String json, String kind) throws IOException {
    Object root;
    try {
      root = Json.parse(json, 16 * 1024 * 1024);
    } catch (Json.ParseException e) {
      throw new IOException("Famelack answered something unexpected");
    }
    List<Channel> out = new ArrayList<>();
    if (!(root instanceof List<?> list)) return out;
    String group = "radio".equals(kind) ? "Radio" : "webcams".equals(kind) ? "Webcams" : "TV";
    for (Object o : list) {
      if (!(o instanceof Map<?, ?> m)) continue;
      String name = m.get("name") instanceof String n ? n.trim() : null;
      if (name == null || name.isEmpty()) continue;
      String url = null;
      if (m.get("sources") instanceof Map<?, ?> src) {
        if (src.get("streams") instanceof List<?> st) {
          for (Object u : st) if (u instanceof String us && us.startsWith("https://")) { url = us; break; }
          if (url == null) for (Object u : st) if (u instanceof String us && us.startsWith("http://")) { url = us; break; }
        }
        if (url == null && src.get("youtube") instanceof List<?> yt) {
          for (Object u : yt) {
            if (!(u instanceof String us)) continue;
            java.util.regex.Matcher vm = java.util.regex.Pattern.compile("/embed/([A-Za-z0-9_-]{11})").matcher(us);
            if (vm.find()) { url = "https://www.youtube.com/watch?v=" + vm.group(1); break; }
          }
        }
      }
      if (url == null) continue;
      List<String> groups = new ArrayList<>(List.of(group));
      if (m.get("languages") instanceof List<?> langs) {
        for (Object l : langs) if (l instanceof String ls && ls.length() == 3) groups.add(languageName(ls));
      }
      boolean geo = Boolean.TRUE.equals(m.get("isGeoBlocked"));
      String id = m.get("nanoid") instanceof String nid ? nid : url;
      out.add(new Channel("famelack:" + id, name, group, groups, null, url, null, null, geo, false, null, null,
          "Famelack", null, name));
    }
    out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
    return out;
  }

  /** ISO 639-2 "tur" → "Turkish". */
  private static String languageName(String iso3) {
    for (Locale l : LanguageNames.isoLocales()) {
      try {
        if (iso3.equalsIgnoreCase(l.getISO3Language())) return l.getDisplayLanguage(Locale.ENGLISH);
      } catch (java.util.MissingResourceException ignored) {
      }
    }
    return iso3;
  }

  private void loadPlaylistUrl(String url, String failPrefix) {
    List<Channel> cached = m3uCache.get(url);
    if (cached != null) {
      gen++;
      loading = false;
      loaded = cached;
      setStatus(countLine(cached), false);
      rebuildGroupDropdown();
      refilter();
      return;
    }
    loaded = List.of();
    refilter();
    async("Loading channels\u2026", () -> {
      String text = fetch(url);
      return new Object[]{parseM3u(text, MAX_CHANNELS + 1), XmltvEpg.extractM3uEpgUrls(text)};
    }, res -> {
      @SuppressWarnings("unchecked") List<Channel> chs = (List<Channel>) res[0];
      @SuppressWarnings("unchecked") List<String> m3uEpgs = (List<String>) res[1];
      boolean cut = trimToCap(chs);
      m3uCache.put(url, chs);
      loaded = chs;
      setStatus(chs.isEmpty() ? "No channels in this list." : cut ? CUT_CHANNELS : countLine(chs), chs.isEmpty());
      maybeAutoLoadM3uEpg(m3uEpgs);
      rebuildGroupDropdown();
      refilter();
    }, err -> {
      setStatus(failPrefix + ": " + err, true);
      refilter();
    });
  }

  private static String countLine(List<Channel> chs) {
    int unreliable = 0;
    for (Channel c : chs) if (c.unreliable()) unreliable++;
    return chs.size() + " channels" + (unreliable > 0 ? "  \u00B7  " + unreliable + " geo-blocked or part-time" : "")
        + "  \u00B7  list by iptv-org";
  }

  private void loadCustomPlaylist(String url) {
    if (url == null || url.isBlank()) {
      app.prefs.remove("iptv.m3u");
      app.savePrefs();
      playlist = List.of();
      gen++;
      loading = false;
      setStatus("Playlist cleared.", false);
      showPlaylist();
      return;
    }
    if (!(url.startsWith("https://") || url.startsWith("http://") || Stalker.parse(url) != null)) {
      setStatus("Playlist URL must start with https:// or http://", true);
      return;
    }
    async("Loading playlist\u2026", () -> {
      String text = fetchPlaylist(url);
      return new Object[]{parseM3u(text, MAX_CHANNELS + 1), XmltvEpg.extractM3uEpgUrls(text)};
    }, res -> {
      @SuppressWarnings("unchecked") List<Channel> chs = (List<Channel>) res[0];
      @SuppressWarnings("unchecked") List<String> m3uEpgs = (List<String>) res[1];
      boolean cut = trimToCap(chs);
      playlist = chs;
      if (!chs.isEmpty()) {
        app.prefs.setProperty("iptv.m3u", url);
        app.savePrefs();
      }
      setStatus(chs.isEmpty() ? "No channels found in that playlist." : cut ? CUT_CHANNELS
          : "Loaded " + chs.size() + " channels.", chs.isEmpty());
      maybeAutoLoadM3uEpg(m3uEpgs);
      showPlaylist();
    }, err -> setStatus("Could not load playlist: " + err, true));
  }

  private static final String CUT_CHANNELS = "Only the first " + MAX_CHANNELS + " channels are shown";

  private static boolean trimToCap(List<Channel> chs) {
    if (chs.size() <= MAX_CHANNELS) return false;
    chs.subList(MAX_CHANNELS, chs.size()).clear();
    return true;
  }

  private void showPlaylist() {
    List<Channel> all = new ArrayList<>(customStreams);
    if (playlist != null) all.addAll(playlist);
    for (MediaCatalog.IptvItem s : MediaCatalog.SAMPLE_IPTV) {
      all.add(new Channel("url:" + s.streamUrl(), s.name(), s.group(), List.of(s.group()), null, s.streamUrl(), null, null,
          false, false, "", null, s.nowPlaying(), null, null));
    }
    loaded = all;
    rebuildGroupDropdown();
    refilter();
  }

  private void addStreamUrl() {
    JDialog dlg = new JDialog(app.frame, "Add Live Stream URL", true);
    Theme.fitDialog(dlg, 480, 195);
    dlg.setLocationRelativeTo(app.frame);
    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(20, 22, 18, 22));
    JLabel h = new JLabel("Play a direct live stream URL");
    h.setFont(Theme.font(Font.BOLD, 17f));
    h.setForeground(Theme.TEXT);
    JTextField tf = CosmiStream.placeholderField("");
    tf.setBackground(Theme.SURFACE_ALT);
    tf.setForeground(Theme.TEXT);
    tf.setCaretColor(Theme.GOLD);
    tf.setFont(Theme.font(Font.PLAIN, 13.5f));
    tf.putClientProperty("placeholder", "https://example.com/live/stream.m3u8");
    tf.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1, true), Theme.pad(8, 12, 8, 12)));
    JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    foot.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton add = new Theme.PillButton("Add & Play", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    Runnable submit = () -> {
      String u = tf.getText().trim();
      if (!(u.startsWith("http://") || u.startsWith("https://"))) {
        app.showError("Stream URL must start with http:// or https://");
        return;
      }
      dlg.dispose();
      Channel ch = customChannel(u);
      customStreams.removeIf(c -> c.url().equals(u));
      customStreams.add(0, ch);
      saveCustomStreams();
      if (src != Src.PLAYLIST) selectSource(Src.PLAYLIST);
      else showPlaylist();
      play(ch);
    };
    add.addActionListener(e -> submit.run());
    tf.addActionListener(e -> submit.run());
    foot.add(cancel);
    foot.add(add);
    body.add(h, BorderLayout.NORTH);
    body.add(tf, BorderLayout.CENTER);
    body.add(foot, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  private void loadPluto() {
    if (plutoChannels != null) {
      gen++;
      loading = false;
      showPluto();
      return;
    }
    loaded = List.of();
    refilter();
    async("Connecting to Pluto TV\u2026", () -> {
      PlutoTv.Session s = pluto.session();
      List<PlutoTv.Channel> chs = pluto.channels();
      List<PlutoTv.Category> cats = chs.isEmpty() ? List.of() : pluto.categories();
      return new Object[]{s, chs, cats};
    }, r -> {
      PlutoTv.Session s = (PlutoTv.Session) r[0];
      @SuppressWarnings("unchecked") List<PlutoTv.Channel> chs = (List<PlutoTv.Channel>) r[1];
      @SuppressWarnings("unchecked") List<PlutoTv.Category> cats = (List<PlutoTv.Category>) r[2];
      plutoRegion = s.countryCode();
      plutoChannels = chs;
      plutoCategories = cats;
      rebuildContextBar();
      showPluto();
      if (!chs.isEmpty()) loadPlutoGuide(chs);
    }, err -> {
      setStatus("Couldn't reach Pluto TV: " + err, true);
      refilter();
    });
  }

  private void loadPlutoGuide(List<PlutoTv.Channel> chs) {
    List<String> ids = new ArrayList<>();
    for (PlutoTv.Channel c : chs) ids.add(c.id());
    Thread t = new Thread(() -> {
      try {
        Map<String, PlutoTv.NowNext> nn = pluto.nowNext(ids);
        SwingUtilities.invokeLater(() -> {
          plutoNowNext = nn;
          if (src == Src.PLUTO) showPluto();
        });
      } catch (IOException | RuntimeException ex) {
        System.err.println("Pluto TV guide: " + ex.getMessage());
      }
    }, "cosmistream-pluto-guide");
    t.setDaemon(true);
    t.start();
  }

  private void showPluto() {
    List<Channel> out = new ArrayList<>();
    Map<String, String> catNames = new HashMap<>();
    for (PlutoTv.Category c : plutoCategories) catNames.put(c.id(), c.name());
    for (PlutoTv.Channel c : plutoChannels) {
      List<String> groups = new ArrayList<>();
      for (String id : c.categoryIds()) if (catNames.containsKey(id)) groups.add(catNames.get(id));
      out.add(plutoChannel(c, groups));
    }
    loaded = out;
    if (plutoChannels.isEmpty()) {
      setStatus("", false);
    } else {
      setStatus(plutoChannels.size() + " channels  \u00B7  free with ads  \u00B7  Pluto TV"
          + (plutoRegion == null || plutoRegion.isBlank() ? "" : " (" + plutoRegion + ")"), false);
    }
    refilter();
  }

  private Channel plutoChannel(PlutoTv.Channel c, List<String> groups) {
    PlutoTv.NowNext nn = plutoNowNext.get(c.id());
    String info = nn == null || nn.now().isEmpty() ? c.summary()
        : "Now: " + nn.now() + (nn.next().isEmpty() ? "" : "    \u00B7    Next: " + nn.next());
    String name = (c.number() > 0 ? c.number() + "  " : "") + c.name();
    return new Channel("pluto:" + c.id(), name, groups.isEmpty() ? "Pluto TV" : groups.get(0), groups, c.logo(), null,
        null, null, false, false, "", c.id(), info, null, c.name());
  }

  /**
   * A playlist URL's M3U text. An Xtream Codes link (get.php with username and password) is read through the panel's
   * API (live channels only); when the panel has no API, its M3U link is read as usual.
   */
  private static String fetchPlaylist(String url) throws IOException {
    Stalker.Portal portal = Stalker.parse(url);
    if (portal != null) return Stalker.liveM3u(portal);
    Xtream.Login x = Xtream.parse(url);
    if (x != null) {
      try {
        // A big panel's channel list is slow to generate: a longer deadline than a normal reply's.
        return Xtream.liveM3u(x, u -> new String(StremioAddons.fetchBytes(u, "application/json,*/*", Xtream.MAX_JSON_CHARS,
            java.time.Duration.ofSeconds(300)), StandardCharsets.UTF_8));
      } catch (Xtream.LoginFailed e) {
        throw e;
      } catch (IOException e) {
        System.err.println("Xtream API: " + e.getClass().getSimpleName() + "; reading the M3U link"); // messages may hold the login
      }
    }
    return fetch(url);
  }

  private static String fetch(String url) throws IOException {
    return new String(StremioAddons.fetchBytes(url, "audio/x-mpegurl,application/vnd.apple.mpegurl,text/plain,*/*",
        MAX_PLAYLIST_BYTES, java.time.Duration.ofSeconds(120)), StandardCharsets.UTF_8);
  }

  private List<Country> countries() throws IOException {
    if (countries != null) return countries;
    List<Country> out = new ArrayList<>();
    List<Object> arr = Json.arr(parseJson(StremioAddons.fetchText(API + "countries.json")));
    if (arr != null) {
      for (Object o : arr) {
        Map<String, Object> m = Json.obj(o);
        String code = Json.str(m, "code");
        String name = Json.str(m, "name");
        if (code == null || !code.matches("[A-Z]{2}") || name == null) continue;
        out.add(new Country(code, name, nz(Json.str(m, "flag"))));
      }
    }
    out.sort(Comparator.comparing(Country::name, String.CASE_INSENSITIVE_ORDER));
    return countries = out;
  }

  private List<Category> categories() throws IOException {
    if (categories != null) return categories;
    List<Category> out = new ArrayList<>();
    List<Object> arr = Json.arr(parseJson(StremioAddons.fetchText(API + "categories.json")));
    if (arr != null) {
      for (Object o : arr) {
        Map<String, Object> m = Json.obj(o);
        String id = Json.str(m, "id");
        String name = Json.str(m, "name");
        if (id == null || !id.matches("[a-z0-9_-]{1,40}") || name == null) continue;
        out.add(new Category(id, name, nz(Json.str(m, "description"))));
      }
    }
    out.sort(Comparator.comparing(Category::name, String.CASE_INSENSITIVE_ORDER));
    return categories = out;
  }

  private static Object parseJson(String body) throws IOException {
    try {
      return Json.parse(body, StremioAddons.MAX_BYTES);
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid list: " + ex.getMessage());
    }
  }

  private String countryName(String code) {
    if (countries != null) for (Country c : countries) if (c.code().equals(code)) return c.name();
    String n = new Locale("", code).getDisplayCountry(Locale.ENGLISH);
    return n.isBlank() ? code : n;
  }

  private String flagOf(String code) {
    if (countries != null) for (Country c : countries) if (c.code().equals(code)) return c.flag();
    return "";
  }

  private String categoryName(String id) {
    if (categories != null) for (Category c : categories) if (c.id().equals(id)) return c.name();
    return id.isEmpty() ? id : Character.toUpperCase(id.charAt(0)) + id.substring(1);
  }

  // ---- pickers ------------------------------------------------------------------------------------------

  private void pickCountry(JComponent anchor) {
    withList("Loading countries\u2026", this::countries, cs -> {
      List<Option> opts = new ArrayList<>();
      for (Country c : cs) opts.add(new Option(c.code(), c.name(), c.code(), c.code()));
      showPicker("Choose a country", "Search countries", opts, countryCode, id -> {
        countryCode = id;
        app.prefs.setProperty("livetv.country", id);
        app.savePrefs();
        groupFilter = "All";
        rebuildContextBar();
        loadSource();
      });
    });
  }

  private void pickCategory(JComponent anchor) {
    withList("Loading categories\u2026", this::categories, cs -> {
      List<Option> opts = new ArrayList<>();
      for (Category c : cs) opts.add(new Option(c.id(), c.name(), c.description(), null));
      showPicker("Choose a category", "Search categories", opts, categoryId, id -> {
        categoryId = id;
        app.prefs.setProperty("livetv.category", id);
        app.savePrefs();
        groupFilter = "All";
        rebuildContextBar();
        loadSource();
      });
    });
  }

  private <T> void withList(String what, Work<T> work, Consumer<T> ok) {
    String before = status;
    boolean beforeBad = statusBad;
    boolean cached = what.contains("countries") ? countries != null : categories != null;
    if (!cached) setStatus(what, false);
    Thread t = new Thread(() -> {
      try {
        T r = work.run();
        SwingUtilities.invokeLater(() -> {
          if (!cached && what.equals(status)) setStatus(before, beforeBad);
          ok.accept(r);
        });
      } catch (IOException | RuntimeException ex) {
        String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        SwingUtilities.invokeLater(() -> setStatus("Couldn't load the list: " + msg, true));
      }
    }, "cosmistream-livetv-list");
    t.setDaemon(true);
    t.start();
  }

  private void showPicker(String title, String placeholder, List<Option> options, String current, Consumer<String> onPick) {
    JDialog dlg = new JDialog(app.frame, title, true);
    dlg.setUndecorated(true);
    JPanel body = new JPanel(new BorderLayout(0, 14));
    body.setBackground(Theme.SURFACE);
    body.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1), Theme.pad(20, 20, 16, 20)));
    JPanel top = new JPanel(new BorderLayout(0, 12));
    top.setOpaque(false);
    JPanel headRow = new JPanel(new BorderLayout());
    headRow.setOpaque(false);
    JLabel h = new JLabel(Theme.plain(title));
    h.setFont(Theme.font(Font.BOLD, 19f));
    h.setForeground(Theme.TEXT);
    Theme.CircleIconButton close = new Theme.CircleIconButton(Theme.Icon.CLOSE, "Close (Esc)", 32);
    close.addActionListener(e -> dlg.dispose());
    headRow.add(h, BorderLayout.WEST);
    headRow.add(close, BorderLayout.EAST);
    top.add(headRow, BorderLayout.NORTH);
    JTextField search = CosmiStream.placeholderField("");
    top.add(app.searchPill(search, placeholder, 480, 42, Theme.SURFACE_ALT), BorderLayout.CENTER);
    body.add(top, BorderLayout.NORTH);

    DefaultListModel<Option> m = new DefaultListModel<>();
    JList<Option> jl = new JList<>(m);
    jl.setOpaque(false);
    jl.setBackground(new Color(0, 0, 0, 0));
    jl.setFixedCellHeight(50);
    jl.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    jl.setCellRenderer((l, o, index, selected, focus) -> new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int hh = getHeight();
        boolean cur = o.id().equals(current);
        if (selected) {
          g2.setColor(Theme.alpha(Theme.GOLD, 40));
          g2.fill(new RoundRectangle2D.Float(0, 2, w, hh - 4, 12, 12));
        }
        int x = 12;
        if (o.badge() != null) x += paintFlag(g2, o.badge(), flagOf(o.badge()), x, (hh - 22) / 2, 22) + 12;
        g2.setFont(Theme.font(cur ? Font.BOLD : Font.PLAIN, 14.5f));
        g2.setColor(cur ? Theme.GOLD : Theme.TEXT);
        FontMetrics fm = g2.getFontMetrics();
        boolean hasSub = o.badge() == null && !o.sub().isBlank();
        int ty = hasSub ? hh / 2 - 3 : (hh + fm.getAscent() - fm.getDescent()) / 2;
        g2.drawString(ellipsize(o.label(), fm, w - x - 40), x, ty);
        if (hasSub) {
          g2.setFont(Theme.font(Font.PLAIN, 12f));
          g2.setColor(Theme.TEXT_MUTED);
          FontMetrics sf = g2.getFontMetrics();
          g2.drawString(ellipsize(o.sub(), sf, w - x - 40), x, hh / 2 + sf.getAscent() + 1);
        }
        if (cur) Theme.drawIcon(g2, Theme.Icon.CHECK, w - 30, (hh - 16) / 2.0, 16, Theme.GOLD);
        g2.dispose();
      }
    });
    Runnable fill = () -> {
      String q = search.getText().trim().toLowerCase(Locale.ROOT);
      m.clear();
      List<List<Option>> tiers = List.of(new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), new ArrayList<>());
      for (Option o : options) {
        String l = o.label().toLowerCase(Locale.ROOT);
        if (q.isEmpty() || l.startsWith(q)) tiers.get(1).add(o);
        else if (o.id().toLowerCase(Locale.ROOT).equals(q)) tiers.get(0).add(o);
        else if (l.contains(" " + q) || l.contains("-" + q) || l.contains("(" + q)) tiers.get(2).add(o);
        else if (l.contains(q)) tiers.get(3).add(o);
      }
      for (List<Option> tier : tiers) for (Option o : tier) m.addElement(o);
      int sel = 0;
      for (int i = 0; i < m.size(); i++) if (m.get(i).id().equals(current)) sel = i;
      if (!m.isEmpty()) {
        jl.setSelectedIndex(q.isEmpty() ? sel : 0);
        jl.ensureIndexIsVisible(jl.getSelectedIndex());
      }
    };
    search.getDocument().addDocumentListener(new DocumentListener() {
      @Override public void insertUpdate(DocumentEvent e) { fill.run(); }
      @Override public void removeUpdate(DocumentEvent e) { fill.run(); }
      @Override public void changedUpdate(DocumentEvent e) { fill.run(); }
    });
    Runnable choose = () -> {
      Option o = jl.getSelectedValue();
      if (o == null) return;
      dlg.dispose();
      onPick.accept(o.id());
    };
    jl.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        int i = jl.locationToIndex(e.getPoint());
        if (i >= 0 && jl.getCellBounds(i, i).contains(e.getPoint())) {
          jl.setSelectedIndex(i);
          choose.run();
        }
      }
    });
    search.addActionListener(e -> choose.run());
    search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "down");
    search.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "up");
    search.getActionMap().put("down", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { move(jl, 1); }
    });
    search.getActionMap().put("up", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { move(jl, -1); }
    });
    body.add(Theme.modernScroll(jl, false), BorderLayout.CENTER);
    dlg.setContentPane(body);
    Theme.fitDialog(dlg, 540, Math.min(680, app.frame.getHeight() - 80));
    dlg.setLocationRelativeTo(app.frame);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
    fill.run();
    SwingUtilities.invokeLater(search::requestFocusInWindow);
    dlg.setVisible(true);
  }

  private static void move(JList<?> jl, int d) {
    int n = jl.getModel().getSize();
    if (n == 0) return;
    int i = Math.max(0, Math.min(n - 1, jl.getSelectedIndex() + d));
    jl.setSelectedIndex(i);
    jl.ensureIndexIsVisible(i);
  }

  // =========================================================================================================
  // Filtering, status, lists
  // =========================================================================================================

  private void refilter() {
    if (list == null) return;
    boolean hide = hideUnreliable();
    String q = query.toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    List<Channel> out = new ArrayList<>();
    for (Channel c : loaded) {
      if (hide && c.unreliable()) continue;
      if (src == Src.PLUTO) {
        if (!"All categories".equals(plutoCategory) && !c.groups().contains(plutoCategory)) continue;
      } else if (!"All".equals(groupFilter) && !c.groups().contains(groupFilter)) {
        continue;
      }
      if (!q.isEmpty()) {
        boolean match = c.name().toLowerCase(Locale.ROOT).contains(q)
            || c.group().toLowerCase(Locale.ROOT).contains(q)
            || (c.info() != null && c.info().toLowerCase(Locale.ROOT).contains(q));
        if (!match && !epgGuide.isEmpty()) {
          XmltvEpg.NowNext nn = epgGuide.nowNext(c.tvgId(), c.tvgName(), c.name(), now);
          if (nn != null) {
            if (nn.now() != null && nn.now().title().toLowerCase(Locale.ROOT).contains(q)) match = true;
            else if (nn.next() != null && nn.next().title().toLowerCase(Locale.ROOT).contains(q)) match = true;
          }
        }
        if (!match) continue;
      }
      out.add(c);
    }
    model.clear();
    model.addAll(out);
    hoverIndex = -1;
    guideHoverIndex = -1;
    rebuildGroupDropdown();
    String note = null;
    if (out.isEmpty()) {
      if (loading) note = "Loading\u2026";
      else if (src == Src.PLUTO && plutoChannels != null && plutoChannels.isEmpty()) {
        note = "<html><div style='text-align:center'><b>Pluto TV isn't available in your region"
            + (plutoRegion == null || plutoRegion.isBlank() ? "" : " (" + esc(plutoRegion) + ")") + ".</b><br>"
            + "Pluto TV decides by the location of your internet connection; CosmiStream doesn't change it.</div></html>";
      } else if (src == Src.FAVOURITES && favourites.isEmpty()) {
        note = "<html><div style='text-align:center'>No favourites yet.<br>Click the star on any channel to keep it here.</div></html>";
      } else if (!loaded.isEmpty()) {
        note = "No channels or shows match your filter.";
      } else if (statusBad) {
        note = "Nothing to show.";
      } else {
        note = src == Src.PLAYLIST ? "Load an M3U playlist URL or upload an .m3u file above." : "No channels.";
      }
    }
    if (emptyLabel != null) emptyLabel.setText(note == null ? " " : note);
    if (centerCards != null) {
      if (note != null) centerCards.show(center, "empty");
      else centerCards.show(center, viewMode == ViewMode.GUIDE ? "guide" : "list");
    }
    repaintGuide();
  }

  private void setStatus(String s, boolean bad) {
    status = s == null ? "" : s;
    statusBad = bad;
    updateStatus();
  }

  private void updateStatus() {
    if (statusLabel == null) return;
    statusLabel.setText(status.isEmpty() ? " " : Theme.plain(status));
    statusLabel.setForeground(statusBad ? Theme.DANGER : Theme.TEXT_MUTED);
  }

  private void installListInput(JList<Channel> jl) {
    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseMoved(MouseEvent e) {
        int i = indexAt(jl, e.getPoint());
        if (i != hoverIndex) {
          hoverIndex = i;
          jl.setCursor(Cursor.getPredefinedCursor(i >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
          jl.repaint();
        }
      }
      @Override public void mouseExited(MouseEvent e) {
        hoverIndex = -1;
        jl.repaint();
      }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        int i = indexAt(jl, e.getPoint());
        if (i < 0) return;
        Channel c = model.get(i);
        Rectangle r = jl.getCellBounds(i, i);
        int relRight = r.x + r.width - e.getX();
        if (relRight >= STAR_RIGHT - 40 && relRight <= STAR_RIGHT) {
          toggleFavourite(c);
        } else if (!epgGuide.isEmpty() && relRight > STAR_RIGHT && relRight <= GUIDE_BTN_RIGHT) {
          openChannelScheduleDialog(c);
        } else {
          play(c);
        }
      }
    };
    jl.addMouseListener(ma);
    jl.addMouseMotionListener(ma);
    jl.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "play");
    jl.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("F"), "fav");
    jl.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("G"), "guide");
    jl.getActionMap().put("play", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) {
        Channel c = jl.getSelectedValue();
        if (c != null) play(c);
      }
    });
    jl.getActionMap().put("fav", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) {
        Channel c = jl.getSelectedValue();
        if (c != null) toggleFavourite(c);
      }
    });
    jl.getActionMap().put("guide", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) {
        Channel c = jl.getSelectedValue();
        if (c != null) openChannelScheduleDialog(c);
      }
    });
  }

  private void installGuideInput(JList<Channel> jl) {
    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseMoved(MouseEvent e) {
        int i = indexAt(jl, e.getPoint());
        if (i != guideHoverIndex) {
          guideHoverIndex = i;
          jl.setCursor(Cursor.getPredefinedCursor(i >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
          jl.repaint();
        }
      }
      @Override public void mouseExited(MouseEvent e) {
        guideHoverIndex = -1;
        jl.repaint();
      }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        int i = indexAt(jl, e.getPoint());
        if (i < 0) return;
        Channel c = model.get(i);
        if (e.getX() <= GUIDE_LEFT_W || e.getClickCount() >= 2) {
          play(c);
        } else if (!epgGuide.isEmpty()) {
          openChannelScheduleDialog(c);
        } else {
          play(c);
        }
      }
    };
    jl.addMouseListener(ma);
    jl.addMouseMotionListener(ma);
  }

  private static int indexAt(JList<?> jl, Point p) {
    int i = jl.locationToIndex(p);
    if (i < 0) return -1;
    Rectangle r = jl.getCellBounds(i, i);
    return r != null && r.contains(p) ? i : -1;
  }

  /** Distances from the row's right edge for action hitboxes. */
  private static final int STAR_RIGHT = 112;
  private static final int GUIDE_BTN_RIGHT = 156;

  private final class ChannelRenderer extends JComponent implements ListCellRenderer<Channel> {
    private static final long serialVersionUID = 1L;
    private Channel ch;
    private boolean selected;
    private boolean hovered;

    @Override public Component getListCellRendererComponent(JList<? extends Channel> l, Channel value, int index,
                                                            boolean isSelected, boolean cellHasFocus) {
      ch = value;
      selected = isSelected && l.hasFocus();
      hovered = index == hoverIndex;
      return this;
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int h = getHeight() - 8;
      int y0 = 4;
      g2.setColor(hovered || selected ? Theme.SURFACE_ALT : Theme.SURFACE);
      g2.fill(new RoundRectangle2D.Float(0, y0, w, h, 20, 20));
      g2.setColor(selected ? Theme.alpha(Theme.GOLD, 190) : Theme.alpha(Theme.TEXT, hovered ? 26 : 12));
      g2.setStroke(new BasicStroke(selected ? 1.6f : 1f));
      g2.draw(new RoundRectangle2D.Float(0.8f, y0 + 0.8f, w - 1.6f, h - 1.6f, 20, 20));

      long nowMs = System.currentTimeMillis();
      XmltvEpg.NowNext epg = epgGuide.isEmpty() ? null : epgGuide.nowNext(ch.tvgId(), ch.tvgName(), ch.name(), nowMs);

      // Logo tile (M3U tvg-logo, else XMLTV <icon>, else crisp TV emblem)
      int ts = 58;
      int tx = 14;
      int ty = y0 + (h - ts) / 2;
      String logoUrl = ch.logo() != null ? ch.logo() : (epg != null ? epg.channelIcon() : null);
      BufferedImage logo = logoUrl == null ? null
          : Artwork.get(logoUrl, (int) Math.ceil(LOGO_PX * g2.getTransform().getScaleX()));
      if (logo != null) {
        g2.setColor(Theme.blend(Theme.SURFACE_ALT, Color.WHITE, 0.90f));
        g2.fillRoundRect(tx, ty, ts, ts, 16, 16);
        double sc = Math.min((ts - 10.0) / logo.getWidth(), (ts - 10.0) / logo.getHeight());
        int lw = Math.max(1, (int) Math.round(logo.getWidth() * sc));
        int lh = Math.max(1, (int) Math.round(logo.getHeight() * sc));
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(logo, tx + (ts - lw) / 2, ty + (ts - lh) / 2, lw, lh, null);
      } else {
        g2.setColor(Theme.alpha(Theme.GOLD, 38));
        g2.fillRoundRect(tx, ty, ts, ts, 16, 16);
        Theme.drawIcon(g2, Theme.Icon.TV, tx + 15, ty + 15, 28, Theme.GOLD);
      }

      boolean hasEpgIcon = !epgGuide.isEmpty();
      int right = w - (hasEpgIcon ? GUIDE_BTN_RIGHT + 10 : STAR_RIGHT + 10);
      int x = tx + ts + 18;

      // Line 1: Channel Name + Badges
      g2.setFont(Theme.font(Font.BOLD, 16f));
      FontMetrics nf = g2.getFontMetrics();
      int line1 = y0 + (epg != null && epg.now() != null ? 26 : h / 2 - 4);
      String name = ellipsize(ch.name(), nf, Math.max(80, right - x - 230));
      g2.setColor(Theme.TEXT);
      g2.drawString(name, x, line1);
      int bx = x + nf.stringWidth(name) + 10;
      if (ch.plutoId() == null || ch.url() != null) {
        bx = pill(g2, "\u25CF LIVE", Theme.alpha(Theme.DANGER, 55), Theme.blend(Theme.DANGER, Theme.TEXT, 0.35f), bx, line1);
      } else {
        bx = pill(g2, "PLUTO TV", Theme.alpha(Theme.INDIGO, 70), Theme.blend(Theme.INDIGO, Theme.TEXT, 0.55f), bx, line1);
      }
      if (ch.quality() != null && !ch.quality().isEmpty()) {
        bx = pill(g2, ch.quality(), Theme.alpha(Theme.TEXT, 22), Theme.TEXT_MUTED, bx, line1);
      }
      if (ch.group() != null && !ch.group().isBlank() && !"Live".equalsIgnoreCase(ch.group()) && bx < right - 80) {
        bx = pill(g2, ellipsize(ch.group(), g2.getFontMetrics(Theme.font(Font.BOLD, 11f)), 110),
            Theme.alpha(Theme.TEXT, 18), Theme.TEXT_MUTED, bx, line1);
      }
      if (ch.geoBlocked() && bx < right - 70) bx = pill(g2, "Geo", Theme.alpha(Theme.GOLD, 40), Theme.GOLD, bx, line1);
      if (ch.notAlways() && bx < right - 70) pill(g2, "Part-time", Theme.alpha(Theme.TEXT, 26), Theme.TEXT_MUTED, bx, line1);

      // Line 2 + Line 3: EPG Now Playing + Progress Bar + Next, OR clean subtitle
      if (epg != null && epg.now() != null) {
        XmltvEpg.Programme cur = epg.now();
        g2.setFont(Theme.font(Font.BOLD, 13f));
        FontMetrics pf = g2.getFontMetrics();
        String nowLine = XmltvEpg.formatTimeRange(cur) + "  " + cur.title();
        g2.setColor(Theme.blend(Theme.GOLD, Theme.TEXT, 0.35f));
        g2.drawString(ellipsize(nowLine, pf, right - x), x, line1 + 22);

        // Sleek progress bar + Up Next label
        int barW = Math.min(180, Math.max(90, (right - x) / 3));
        int barY = line1 + 33;
        g2.setColor(Theme.alpha(Theme.TEXT, 28));
        g2.fillRoundRect(x, barY, barW, 5, 5, 5);
        int fillW = Math.max(4, (barW * epg.progressPercent()) / 100);
        g2.setColor(Theme.GOLD);
        g2.fillRoundRect(x, barY, fillW, 5, 5, 5);

        if (epg.next() != null && x + barW + 24 < right) {
          g2.setFont(Theme.font(Font.PLAIN, 12f));
          FontMetrics sf = g2.getFontMetrics();
          String nextStr = "Next " + XmltvEpg.formatTime(epg.next().startMs()) + ": " + epg.next().title();
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(ellipsize(nextStr, sf, right - (x + barW + 14)), x + barW + 14, barY + 6);
        }
      } else {
        g2.setFont(Theme.font(Font.PLAIN, 13f));
        FontMetrics sf = g2.getFontMetrics();
        StringBuilder sub = new StringBuilder();
        if (ch.info() != null && !ch.info().isBlank()) sub.append(ch.info());
        else {
          if (ch.group() != null && !ch.group().isBlank()) {
            sub.append(String.join(", ", ch.groups().isEmpty() ? List.of(ch.group()) : ch.groups()));
          }
          if (ch.url() != null) sub.append(sub.length() > 0 ? "  \u00B7  " : "").append(host(ch.url()));
        }
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(ellipsize(sub.toString(), sf, right - x), x, y0 + h / 2 + sf.getAscent() + 4);
      }

      // Action icons: Schedule (if EPG loaded) + Favourite star + Play circle
      if (hasEpgIcon) {
        int gx = w - GUIDE_BTN_RIGHT + 6;
        Theme.drawIcon(g2, Theme.Icon.CALENDAR, gx, y0 + (h - 22) / 2.0, 22,
            epg != null ? Theme.GOLD : Theme.alpha(Theme.TEXT, hovered ? 85 : 42));
      }
      boolean fav = favourites.containsKey(ch.key());
      int sx = w - STAR_RIGHT + 6;
      Theme.drawIcon(g2, Theme.Icon.STAR, sx, y0 + (h - 24) / 2.0, 24, fav ? Theme.GOLD : Theme.alpha(Theme.TEXT, hovered ? 95 : 46));

      int ps = 44;
      int px = w - ps - 16;
      int py = y0 + (h - ps) / 2;
      g2.setColor(hovered || selected ? Theme.GOLD : Theme.alpha(Theme.GOLD, 210));
      g2.fillOval(px, py, ps, ps);
      Theme.drawIcon(g2, Theme.Icon.PLAY, px + 12, py + 12, 20, Theme.NAVY_TEXT);
      g2.dispose();
    }

    private int pill(Graphics2D g2, String text, Color bg, Color fg, int x, int baseline) {
      Font old = g2.getFont();
      g2.setFont(Theme.font(Font.BOLD, 10.5f));
      FontMetrics fm = g2.getFontMetrics();
      text = I18n.display(text);
      int pw = fm.stringWidth(text) + 14;
      int ph = 19;
      int py = baseline - 14;
      g2.setColor(bg);
      g2.fillRoundRect(x, py, pw, ph, ph, ph);
      g2.setColor(fg);
      g2.drawString(text, x + 7, py + (ph + fm.getAscent() - fm.getDescent()) / 2);
      g2.setFont(old);
      return x + pw + 6;
    }
  }

  /** Horizontal timeline row renderer for the TV Guide (EPG) mode. */
  private final class GuideRowRenderer extends JComponent implements ListCellRenderer<Channel> {
    private static final long serialVersionUID = 1L;
    private Channel ch;
    private boolean selected;
    private boolean hovered;

    @Override public Component getListCellRendererComponent(JList<? extends Channel> l, Channel value, int index,
                                                            boolean isSelected, boolean cellHasFocus) {
      ch = value;
      selected = isSelected && l.hasFocus();
      hovered = index == guideHoverIndex;
      return this;
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int h = getHeight() - 6;
      int y0 = 3;

      // Left pinned channel card
      g2.setColor(hovered || selected ? Theme.SURFACE_ALT : Theme.SURFACE);
      g2.fill(new RoundRectangle2D.Float(0, y0, GUIDE_LEFT_W - 8, h, 14, 14));
      int ts = 40;
      int tx = 10;
      int ty = y0 + (h - ts) / 2;
      String logoUrl = ch.logo() != null ? ch.logo() : epgGuide.iconFor(ch.tvgId(), ch.tvgName(), ch.name());
      BufferedImage logo = logoUrl == null ? null
          : Artwork.get(logoUrl, (int) Math.ceil(LOGO_PX * g2.getTransform().getScaleX()));
      if (logo != null) {
        g2.setColor(Theme.blend(Theme.SURFACE_ALT, Color.WHITE, 0.9f));
        g2.fillRoundRect(tx, ty, ts, ts, 10, 10);
        double sc = Math.min((ts - 6.0) / logo.getWidth(), (ts - 6.0) / logo.getHeight());
        int lw = Math.max(1, (int) Math.round(logo.getWidth() * sc));
        int lh = Math.max(1, (int) Math.round(logo.getHeight() * sc));
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(logo, tx + (ts - lw) / 2, ty + (ts - lh) / 2, lw, lh, null);
      } else {
        g2.setColor(Theme.alpha(Theme.GOLD, 38));
        g2.fillRoundRect(tx, ty, ts, ts, 10, 10);
        Theme.drawIcon(g2, Theme.Icon.TV, tx + 9, ty + 9, 22, Theme.GOLD);
      }
      int cx = tx + ts + 10;
      g2.setFont(Theme.font(Font.BOLD, 13.5f));
      FontMetrics nf = g2.getFontMetrics();
      g2.setColor(Theme.TEXT);
      g2.drawString(ellipsize(ch.name(), nf, GUIDE_LEFT_W - cx - 16), cx, y0 + h / 2 - 2);
      g2.setFont(Theme.font(Font.PLAIN, 11.5f));
      FontMetrics sf = g2.getFontMetrics();
      g2.setColor(Theme.TEXT_MUTED);
      g2.drawString(ellipsize(ch.group() == null ? I18n.display("Live TV") : ch.group(), sf, GUIDE_LEFT_W - cx - 16),
          cx, y0 + h / 2 + sf.getAscent() + 2);

      // Right timeline strip
      int gx = GUIDE_LEFT_W;
      int gw = Math.max(120, w - gx);
      long winStart = guideWindowStartMs();
      long winEnd = winStart + GUIDE_WINDOW_MS;
      long now = System.currentTimeMillis();

      List<XmltvEpg.Programme> progs = epgGuide.isEmpty()
          ? List.of() : epgGuide.window(ch.tvgId(), ch.tvgName(), ch.name(), winStart, winEnd);

      if (progs.isEmpty()) {
        g2.setColor(Theme.alpha(Theme.SURFACE, 210));
        g2.fillRoundRect(gx, y0, gw, h, 14, 14);
        g2.setFont(Theme.font(Font.PLAIN, 12.5f));
        g2.setColor(Theme.TEXT_MUTED);
        String msg = ch.info() != null && !ch.info().isBlank()
            ? ch.info()
            : (epgGuide.isEmpty() ? "No XMLTV EPG loaded  \u00B7  Click EPG Setup above or click channel to watch live"
                : "No schedule entries in this time window");
        g2.drawString(ellipsize(I18n.display(msg), g2.getFontMetrics(), gw - 24), gx + 14, y0 + h / 2 + 5);
      } else {
        for (XmltvEpg.Programme p : progs) {
          long s = Math.max(winStart, p.startMs());
          long e = Math.min(winEnd, p.stopMs() > p.startMs() ? p.stopMs() : p.startMs() + 30 * 60_000L);
          int px = gx + (int) (((s - winStart) * (long) gw) / GUIDE_WINDOW_MS);
          int pw = Math.max(28, (int) (((e - s) * (long) gw) / GUIDE_WINDOW_MS) - 4);
          boolean airing = p.isAiringAt(now);
          g2.setColor(airing ? Theme.alpha(Theme.GOLD, 38) : Theme.SURFACE);
          g2.fillRoundRect(px, y0, pw, h, 12, 12);
          g2.setColor(airing ? Theme.alpha(Theme.GOLD, 160) : Theme.alpha(Theme.TEXT, 20));
          g2.setStroke(new BasicStroke(airing ? 1.4f : 1f));
          g2.drawRoundRect(px, y0, pw, h, 12, 12);
          if (pw >= 52) {
            g2.setFont(Theme.font(Font.BOLD, 12.5f));
            g2.setColor(Theme.TEXT);
            g2.drawString(ellipsize(p.title(), g2.getFontMetrics(), pw - 16), px + 8, y0 + 25);
            g2.setFont(Theme.font(Font.PLAIN, 11f));
            g2.setColor(airing ? Theme.GOLD : Theme.TEXT_MUTED);
            g2.drawString(ellipsize(XmltvEpg.formatTimeRange(p), g2.getFontMetrics(), pw - 16), px + 8, y0 + 44);
          }
          if (airing && pw >= 36) {
            int barW = pw - 16;
            int fillW = Math.max(4, (barW * p.progressPercent(now)) / 100);
            g2.setColor(Theme.alpha(Theme.TEXT, 30));
            g2.fillRoundRect(px + 8, y0 + h - 10, barW, 4, 4, 4);
            g2.setColor(Theme.GOLD);
            g2.fillRoundRect(px + 8, y0 + h - 10, fillW, 4, 4, 4);
          }
        }
      }

      // Live vertical now-line across timeline
      if (now >= winStart && now <= winEnd) {
        int nx = gx + (int) (((now - winStart) * (long) gw) / GUIDE_WINDOW_MS);
        g2.setColor(Theme.alpha(Theme.GOLD, 180));
        g2.fillRect(nx, y0, 2, h);
      }
      g2.dispose();
    }
  }

  static int paintFlag(Graphics2D g2, String code, String flag, int x, int y, int size) {
    Font f = Theme.font(Font.PLAIN, size * 0.9f);
    if (flag != null && !flag.isEmpty() && f.canDisplayUpTo(flag) == -1) {
      g2.setFont(f);
      g2.setColor(Theme.TEXT);
      FontMetrics fm = g2.getFontMetrics();
      g2.drawString(flag, x, y + (size + fm.getAscent() - fm.getDescent()) / 2);
      return fm.stringWidth(flag);
    }
    Font bf = Theme.font(Font.BOLD, size * 0.5f);
    g2.setFont(bf);
    FontMetrics fm = g2.getFontMetrics();
    int bw = Math.max(size + 6, fm.stringWidth(code) + 12);
    g2.setColor(Theme.alpha(Theme.GOLD, 52));
    g2.fillRoundRect(x, y, bw, size, 8, 8);
    g2.setColor(Theme.GOLD);
    g2.drawString(code, x + (bw - fm.stringWidth(code)) / 2f, y + (size + fm.getAscent() - fm.getDescent()) / 2f);
    return bw;
  }

  // =========================================================================================================
  // Playback & favourites
  // =========================================================================================================

  void play(Channel c) {
    List<Channel> currentList = new ArrayList<>();
    for (int i = 0; i < model.size(); i++) currentList.add(model.get(i));
    if (currentList.isEmpty()) currentList.addAll(loaded);
    int idx = -1;
    for (int i = 0; i < currentList.size(); i++) {
      if (currentList.get(i).key().equals(c.key())) { idx = i; break; }
    }
    if (idx < 0) {
      currentList.add(0, c);
      idx = 0;
    }
    playFromList(currentList, idx);
  }

  private void playFromList(List<Channel> channels, int index) {
    if (channels.isEmpty() || index < 0 || index >= channels.size()) return;
    Channel c = channels.get(index);
    long now = System.currentTimeMillis();
    List<PlayerOverlay.ChannelItem> guideItems = new ArrayList<>(channels.size());
    for (Channel ch : channels) {
      XmltvEpg.NowNext nn = epgGuide.isEmpty() ? null : epgGuide.nowNext(ch.tvgId(), ch.tvgName(), ch.name(), now);
      String sub = nn != null && nn.now() != null
          ? XmltvEpg.formatTimeRange(nn.now()) + " · " + nn.now().title()
          : (ch.info() != null && !ch.info().isBlank() ? ch.info() : ch.group());
      guideItems.add(new PlayerOverlay.ChannelItem(ch.name(), sub == null ? "" : sub));
    }
    PlayerOverlay.Recording recording = new PlayerOverlay.Recording() {
      @Override public boolean active() {
        Recorder.Job j = liveRecordings.get(c.key());
        return j != null && j.active();
      }
      @Override public void toggle(Component anchor, Runnable changed) {
        Recorder.Job j = liveRecordings.get(c.key());
        if (j != null && j.active()) {
          j.cancel();
          setStatus("Stopped recording \u201C" + j.title + "\u201D", false);
          changed.run();
          return;
        }
        showRecordMenu(c, anchor, job -> {
          if (job.startAtMs <= System.currentTimeMillis() + 60_000) liveRecordings.put(c.key(), job);
          changed.run();
        });
      }
    };
    PlayerOverlay.ChannelGuide guide = new PlayerOverlay.ChannelGuide(guideItems, index,
        nextIdx -> playFromList(channels, nextIdx), recording);
    // A catch-up programme is a recording: it carries on where it was left, a live channel doesn't.
    PlayerOverlay.Context archive = c.key().startsWith("catchup:") ? app.resumeContext(c.key()) : null;
    PlayerOverlay.Context liveCtx = new PlayerOverlay.Context() {
      @Override public void onLoaded(PlayerOverlay.Source src) {}
      @Override public double resumePosition() { return archive == null ? 0 : archive.resumePosition(); }
      @Override public void onProgress(double positionSec, boolean paused, String event) {
        if (archive != null) archive.onProgress(positionSec, paused, event);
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
        if (archive != null) archive.onStop(positionSec, durationSec, ended);
      }
      @Override public PlayerOverlay.ChannelGuide channelGuide() { return guide; }
    };
    if (Stalker.isPlaceholder(c.url())) {
      // Stalker portal: the channel's address is made when it starts (it is short-lived).
      Thread t = new Thread(() -> {
        try {
          String url = Stalker.resolve(c.url());
          SwingUtilities.invokeLater(() -> app.playInApp(c.name(), c.group() + "  \u00B7  Live",
              new PlayerOverlay.Source(url, Map.of(), List.of(), 0, "Stalker portal"), null, liveCtx));
        } catch (IOException | RuntimeException ex) {
          String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
          SwingUtilities.invokeLater(() -> app.showError("Couldn't start the channel:\n" + msg));
        }
      }, "cosmistream-stalker-play");
      t.setDaemon(true);
      t.start();
      return;
    }
    if (c.plutoId() != null) {
      Thread t = new Thread(() -> {
        try {
          String url = pluto.streamUrl(c.plutoId());
          SwingUtilities.invokeLater(() -> app.playInApp(c.name(), "Pluto TV  \u00B7  Live",
              new PlayerOverlay.Source(url, Map.of(), List.of(), 0, "Pluto TV"), null, liveCtx));
        } catch (IOException | RuntimeException ex) {
          String msg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
          SwingUtilities.invokeLater(() -> app.showError("Couldn't start the Pluto TV channel:\n" + msg));
        }
      }, "cosmistream-pluto-play");
      t.setDaemon(true);
      t.start();
      return;
    }
    // Radio stations (Famelack's Radio list) play in the radio player, not the video player.
    if ("Radio".equals(c.group()) && YouTube.videoIdOf(c.url()) == null) {
      List<RadioUi.Station> list = new ArrayList<>();
      RadioUi.Station self = null;
      for (Channel ch : loaded) {
        if (!"Radio".equals(ch.group())) continue;
        RadioUi.Station st = new RadioUi.Station(ch.key(), ch.name(), ch.url(), ch.logo(),
            ch.groups().size() > 1 ? String.join(",", ch.groups().subList(1, ch.groups().size())) : null, null, null, 0);
        list.add(st);
        if (ch == c) self = st;
      }
      if (self == null) self = new RadioUi.Station(c.key(), c.name(), c.url(), c.logo(), null, null, null, 0);
      app.radio.play(self, list);
      return;
    }
    // Famelack channels without a direct stream are YouTube live videos.
    String ytId = YouTube.videoIdOf(c.url());
    if (ytId != null) {
      app.youtube.play(new YouTube.VideoItem(ytId, c.name(), c.group(), null, null, -1, -1, null, true), List.of(), -1, false, null);
      return;
    }
    Map<String, String> props = new LinkedHashMap<>();
    props.put("user-agent", (c.userAgent() != null && !c.userAgent().isBlank()) ? c.userAgent() : DEFAULT_STREAM_UA);
    if (c.referrer() != null && !c.referrer().isBlank()) props.put("referrer", c.referrer());
    XmltvEpg.NowNext curEpg = epgGuide.isEmpty() ? null : epgGuide.nowNext(c.tvgId(), c.tvgName(), c.name(), now);
    String sub = curEpg != null && curEpg.now() != null
        ? curEpg.now().title() + "  \u00B7  " + XmltvEpg.formatTimeRange(curEpg.now())
        : "Live TV" + (c.group() == null || c.group().isBlank() ? "" : "  \u00B7  " + c.group());
    app.playInApp(c.name(), sub, new PlayerOverlay.Source(c.url(), props, List.of(), 0, "Live"), null, liveCtx);
  }

  private void toggleFavourite(Channel c) {
    if (favourites.remove(c.key()) == null) {
      favourites.put(c.key(), c.plutoId() != null
          ? new Channel(c.key(), c.name(), c.group(), c.groups(), c.logo(), null, null, null, false, false, "", c.plutoId(), null, c.tvgId(), c.tvgName())
          : c);
    }
    saveFavourites();
    if (src == Src.FAVOURITES) {
      loaded = new ArrayList<>(favourites.values());
      refilter();
    } else if (list != null) {
      list.repaint();
    }
  }

  private void loadFavourites() {
    if (!Files.exists(favFile)) return;
    try {
      for (String line : Files.readAllLines(favFile, StandardCharsets.UTF_8)) {
        String[] p = line.split("\t", -1);
        if (p.length < 8) continue;
        String key = p[0];
        String url = p[4].isEmpty() ? null : p[4];
        String plutoId = key.startsWith("pluto:") ? key.substring(6) : null;
        if (plutoId == null && (url == null || !(url.startsWith("https://") || url.startsWith("http://")))) continue;
        List<String> groups = p[2].isEmpty() ? List.of() : List.of(p[2].split(";"));
        String tvgId = p.length > 9 && !p[9].isEmpty() ? p[9] : null;
        String tvgName = p.length > 10 && !p[10].isEmpty() ? p[10] : null;
        favourites.put(key, new Channel(key, p[1], groups.isEmpty() ? "" : groups.get(0), groups,
            p[3].isEmpty() ? null : p[3], url, p[5].isEmpty() ? null : p[5], p[6].isEmpty() ? null : p[6],
            p[7].contains("g"), p[7].contains("n"), p.length > 8 ? p[8] : "", plutoId, null, tvgId, tvgName));
      }
    } catch (IOException ignored) {}
  }

  private Channel customChannel(String u) {
    return new Channel("url:" + u, "Custom Stream (" + host(u) + ")", "User", List.of("User"), null, u, null, null,
        false, false, "", null, null, null, null);
  }

  private void loadCustomStreams() {
    if (!Files.exists(customFile)) return;
    try {
      for (String line : SecretStore.readLines(customFile)) {
        String u = line.trim();
        if (u.startsWith("http://") || u.startsWith("https://")) customStreams.add(customChannel(u));
      }
    } catch (IOException ignored) {}
  }

  private void saveCustomStreams() {
    StringBuilder sb = new StringBuilder();
    for (Channel c : customStreams) sb.append(c.url()).append('\n');
    try {
      Files.createDirectories(customFile.getParent());
      SecretStore.writeString(customFile, sb.toString());
    } catch (IOException ex) {
      app.showError("Couldn't save:\n" + ex.getMessage());
    }
  }

  private void saveFavourites() {
    List<String> lines = new ArrayList<>();
    for (Channel c : favourites.values()) {
      lines.add(String.join("\t", tsv(c.key()), tsv(c.name()), tsv(String.join(";", c.groups())), tsv(c.logo()),
          tsv(c.url()), tsv(c.userAgent()), tsv(c.referrer()), (c.geoBlocked() ? "g" : "") + (c.notAlways() ? "n" : "") + "-",
          tsv(c.quality()), tsv(c.tvgId()), tsv(c.tvgName())));
    }
    try {
      Files.createDirectories(favFile.getParent());
      SecureFiles.writeLines(favFile, lines); // whole or not at all: a crash or full disk keeps the old list
    } catch (IOException ex) {
      app.showError("Couldn't save Live TV favourites:\n" + ex.getMessage());
    }
  }

  private static String tsv(String s) { return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '); }

  // =========================================================================================================
  // M3U parsing
  // =========================================================================================================

  private static final Pattern ATTR = Pattern.compile("([a-zA-Z0-9-]+)=\"([^\"]*)\"");
  private static final Pattern QUALITY = Pattern.compile("\\((\\d{3,4}[pi])\\)");
  private static final Pattern TAG = Pattern.compile("\\[([^\\]]+)]");

  static List<Channel> parseM3u(String text, int max) {
    List<Channel> out = new ArrayList<>();
    // Catch-up attributes on the #EXTM3U line apply to every channel that has none of its own.
    Map<String, String> header = new HashMap<>();
    Map<String, String> attrs = null;
    String name = null;
    String ua = null;
    String ref = null;
    for (String raw : text.split("\\r?\\n")) {
      String line = raw.trim();
      if (line.isEmpty()) continue;
      if (line.startsWith("#EXTM3U")) {
        Matcher hm = ATTR.matcher(line);
        while (hm.find()) {
          String k = hm.group(1).toLowerCase(Locale.ROOT);
          if (k.startsWith("catchup") || k.equals("timeshift")) header.put(k, hm.group(2));
        }
        continue;
      }
      if (line.startsWith("#EXTINF")) {
        attrs = new HashMap<>();
        int comma = extinfNameComma(line);
        String head = comma >= 0 ? line.substring(0, comma) : line;
        Matcher m = ATTR.matcher(head);
        while (m.find()) attrs.put(m.group(1).toLowerCase(Locale.ROOT), m.group(2));
        name = comma >= 0 ? line.substring(comma + 1).trim() : "";
        ua = attrs.get("http-user-agent");
        ref = attrs.get("http-referrer");
      } else if (line.startsWith("#EXTVLCOPT:")) {
        String opt = line.substring("#EXTVLCOPT:".length());
        if (opt.startsWith("http-user-agent=")) ua = opt.substring("http-user-agent=".length()).trim();
        else if (opt.startsWith("http-referrer=")) ref = opt.substring("http-referrer=".length()).trim();
      } else if (!line.startsWith("#")) {
        if (line.startsWith("http://") || line.startsWith("https://")) {
          Map<String, String> a = attrs == null ? Map.of() : attrs;
          if (!header.isEmpty() && !a.containsKey("catchup") && !a.containsKey("catchup-type")) {
            Map<String, String> merged = new HashMap<>(header);
            merged.putAll(a);
            a = merged;
          }
          Catchup.register(line, a);
          out.add(channelFrom(line, name, a, ua, ref, out.size() + 1));
          if (out.size() >= max) break;
        }
        attrs = null;
        name = null;
        ua = null;
        ref = null;
      }
    }
    return out;
  }

  private static Channel channelFrom(String url, String rawName, Map<String, String> attrs, String ua, String ref, int n) {
    String name = rawName == null ? "" : rawName;
    boolean geo = false;
    boolean part = false;
    Matcher t = TAG.matcher(name);
    while (t.find()) {
      String tag = t.group(1).toLowerCase(Locale.ROOT);
      if (tag.contains("geo")) geo = true;
      if (tag.contains("24/7")) part = true;
    }
    name = TAG.matcher(name).replaceAll("");
    String quality = "";
    Matcher q = QUALITY.matcher(name);
    if (q.find()) {
      quality = q.group(1);
      name = q.replaceAll("");
    }
    name = name.replaceAll("\\s{2,}", " ").trim();
    if (name.isEmpty()) name = attrs.getOrDefault("tvg-name", "Channel " + n);
    List<String> groups = new ArrayList<>();
    String gt = attrs.getOrDefault("group-title", "");
    for (String g : gt.split(";")) if (!g.isBlank() && !groups.contains(g.trim())) groups.add(g.trim());
    if (groups.isEmpty()) groups.add("Undefined".equalsIgnoreCase(gt) ? "Other" : "Live");
    groups.replaceAll(g -> "Undefined".equalsIgnoreCase(g) ? "Other" : g);
    String logo = attrs.get("tvg-logo");
    if (logo != null && !logo.startsWith("https://")) logo = null;
    String tvgId = blankToNull(attrs.get("tvg-id"));
    String tvgName = blankToNull(attrs.get("tvg-name"));
    return new Channel("url:" + url, name, groups.get(0), Collections.unmodifiableList(groups), logo, url,
        blankToNull(ua), blankToNull(ref), geo, part, quality, null, null, tvgId, tvgName);
  }

  static int extinfNameComma(String line) {
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (c == '"') quoted = !quoted;
      else if (c == ',' && !quoted) return i;
    }
    return -1;
  }

  private static String host(String url) {
    return url.replaceFirst("^https?://", "").replaceFirst("[/?#].*$", "");
  }

  private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

  private static String nz(String s) { return s == null ? "" : s; }

  private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }

  static String ellipsize(String s, FontMetrics fm, int max) {
    if (s == null) return "";
    if (fm.stringWidth(s) <= max) return s;
    String e = "\u2026";
    int lo = 0;
    int hi = s.length();
    while (lo < hi) {
      int mid = (lo + hi + 1) / 2;
      if (fm.stringWidth(s.substring(0, mid) + e) <= max) lo = mid; else hi = mid - 1;
    }
    return s.substring(0, lo) + e;
  }
}
