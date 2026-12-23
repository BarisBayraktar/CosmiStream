package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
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
 * Live TV page: free-to-air channel lists published by the iptv-org project (by country and by category),
 * favourites, Pluto TV's free ad-supported channels, and the user's own M3U playlist / stream URLs.
 * Channel lists can be long (the US list has ~1,500 entries), so they are shown in a virtualized {@link JList}.
 * Network work runs on background threads; a result is applied only while its request is still the current one.
 */
final class LiveTv {
  static final String API = "https://iptv-org.github.io/api/";
  static final String IPTV = "https://iptv-org.github.io/iptv/";
  static final String PRESET_SCIENCE = IPTV + "categories/science.m3u";
  private static final int MAX_CHANNELS = 6000;
  private static final int MAX_PLAYLIST_BYTES = 12 * 1024 * 1024;
  private static final int ROW_H = 76;

  enum Src {
    COUNTRIES("Countries"), CATEGORIES("Categories"), FAVOURITES("Favourites"), PLUTO("Pluto TV"), PLAYLIST("My playlist");
    final String label;
    Src(String label) { this.label = label; }
  }

  /**
   * One channel. {@code key} identifies it for favourites ("url:" + stream URL, or "pluto:" + channel id, whose
   * stream URL is built from the current Pluto session at play time). {@code info} is the secondary line.
   */
  record Channel(String key, String name, String group, List<String> groups, String logo, String url,
                 String userAgent, String referrer, boolean geoBlocked, boolean notAlways, String quality,
                 String plutoId, String info) {
    boolean unreliable() { return geoBlocked || notAlways; }
  }

  record Country(String code, String name, String flag) {}

  record Category(String id, String name, String description) {}

  /** An entry of the picker dialog. */
  private record Option(String id, String label, String sub, String badge) {}

  private final CosmiStream app;
  private final Path favFile;
  private final PlutoTv pluto;

  // ---- state (EDT)
  private Src src;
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

  // ---- UI of the currently built page (EDT)
  private final DefaultListModel<Channel> model = new DefaultListModel<>();
  private JList<Channel> list;
  private JLabel statusLabel;
  private JPanel contextBar;
  private JPanel groupHolder;
  private CardLayout centerCards;
  private JPanel center;
  private JLabel emptyLabel;
  private final Map<Src, Theme.ChipButton> chips = new LinkedHashMap<>();
  private int hoverIndex = -1;

  LiveTv(CosmiStream app, Path configDir) {
    this.app = app;
    this.favFile = configDir.resolve("livetv_favourites.tsv");
    this.pluto = new PlutoTv(configDir);
    java.util.Properties p = app.prefs;
    String s = p.getProperty("livetv.source", Src.COUNTRIES.name());
    Src chosen = Src.COUNTRIES;
    for (Src v : Src.values()) if (v.name().equals(s)) chosen = v;
    // A saved playlist from older versions: open on it.
    if (!p.containsKey("livetv.source") && !p.getProperty("iptv.m3u", "").isBlank()) chosen = Src.PLAYLIST;
    src = chosen;
    String sys = Locale.getDefault().getCountry();
    countryCode = p.getProperty("livetv.country", sys != null && sys.matches("[A-Z]{2}") ? sys : "US");
    categoryId = p.getProperty("livetv.category", "news");
    loadFavourites();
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

    JPanel head = new JPanel(new BorderLayout());
    head.setOpaque(false);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.add(app.pageTitle("Live TV", "Free channels from public lists and Pluto TV; they play in mpv"), BorderLayout.WEST);
    Theme.PillButton addBtn = new Theme.PillButton("Add stream URL", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.PLUS);
    addBtn.addActionListener(e -> addStreamUrl());
    JPanel addWrap = new JPanel(new GridBagLayout());
    addWrap.setOpaque(false);
    addWrap.add(addBtn);
    head.add(addWrap, BorderLayout.EAST);
    head.setMaximumSize(new Dimension(Integer.MAX_VALUE, head.getPreferredSize().height));
    north.add(head);
    north.add(Box.createVerticalStrut(18));

    // Sources + reliability toggle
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
    north.add(Box.createVerticalStrut(14));

    contextBar = new JPanel();
    contextBar.setOpaque(false);
    contextBar.setLayout(new BoxLayout(contextBar, BoxLayout.X_AXIS));
    contextBar.setAlignmentX(Component.LEFT_ALIGNMENT);
    contextBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(44)));
    north.add(contextBar);
    north.add(Box.createVerticalStrut(10));

    statusLabel = new JLabel(" ");
    statusLabel.setFont(Theme.font(Font.BOLD, 13f));
    statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
    statusLabel.setBorder(Theme.pad(0, 8, 0, 0));
    north.add(statusLabel);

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

    centerCards = new CardLayout();
    center = new JPanel(centerCards);
    center.setOpaque(false);
    center.add(sp, "list");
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
    center.add(empty, "empty");

    root.add(north, BorderLayout.NORTH);
    root.add(center, BorderLayout.CENTER);

    rebuildContextBar();
    updateStatus();
    refilter();
    // Load lazily: the first time the page is actually shown.
    root.addHierarchyListener(e -> {
      if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && root.isShowing()
          && loaded.isEmpty() && !loading) {
        loadSource();
      }
    });
    return root;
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

  // ---- context bar per source --------------------------------------------------------------------------

  private void rebuildContextBar() {
    if (contextBar == null) return;
    contextBar.removeAll();
    switch (src) {
      case COUNTRIES -> {
        contextBar.add(selectorPill(countryCode, countryName(countryCode), "Choose a country", this::pickCountry));
        contextBar.add(Box.createHorizontalStrut(10));
        addGroupAndSearch();
      }
      case CATEGORIES -> {
        contextBar.add(selectorPill(null, categoryName(categoryId), "Choose a category", this::pickCategory));
        contextBar.add(Box.createHorizontalStrut(10));
        addGroupAndSearch();
      }
      case FAVOURITES -> addGroupAndSearch();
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
      case PLAYLIST -> buildPlaylistBar();
    }
    contextBar.add(Box.createHorizontalGlue());
    contextBar.revalidate();
    contextBar.repaint();
  }

  private void addGroupAndSearch() {
    groupHolder = new JPanel(new BorderLayout());
    groupHolder.setOpaque(false);
    groupHolder.setMaximumSize(Theme.dim(240, 42));
    groupHolder.setPreferredSize(Theme.dim(240, 42));
    contextBar.add(groupHolder);
    contextBar.add(Box.createHorizontalStrut(10));
    contextBar.add(searchBox());
    rebuildGroupDropdown();
  }

  private JComponent searchBox() {
    JTextField f = CosmiStream.placeholderField(query);
    Theme.RoundedPanel pill = app.searchPill(f, "Search channels", 320, 42, Theme.SURFACE);
    f.getDocument().addDocumentListener(new DocumentListener() {
      private void go() {
        query = f.getText().trim();
        refilter();
      }
      @Override public void insertUpdate(DocumentEvent e) { go(); }
      @Override public void removeUpdate(DocumentEvent e) { go(); }
      @Override public void changedUpdate(DocumentEvent e) { go(); }
    });
    return pill;
  }

  /** Group filter: "All (n)" plus each group-title with its channel count. */
  private void rebuildGroupDropdown() {
    if (groupHolder == null || src == Src.PLUTO || src == Src.PLAYLIST) return;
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
    dd.setToolTipText("Filter by group");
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
        g2.drawString(ellipsize(text, fm, w - x - 44), x, (h + fm.getAscent() - fm.getDescent()) / 2);
        Theme.drawIcon(g2, Theme.Icon.CHEVRON_DOWN, w - 34, (h - 16) / 2.0, 16, Theme.TEXT_MUTED);
        g2.dispose();
      }
    };
    Dimension d = Theme.dim(280, 42);
    c.setPreferredSize(d);
    c.setMaximumSize(d);
    c.setToolTipText(tip);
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
    fieldWrap.setPreferredSize(Theme.dim(440, 42));
    fieldWrap.setMaximumSize(Theme.dim(560, 42));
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
    contextBar.add(Box.createHorizontalStrut(10));
    contextBar.add(preset);
  }

  private void uploadM3uFile(JTextField urlField) {
    Path picked = FilePicker.openFile(app.frame, "Upload M3U Playlist", null,
        "M3U Playlists (*.m3u, *.m3u8)", "m3u", "m3u8");
    if (picked == null) return;
    String fileName = picked.getFileName() == null ? "playlist.m3u" : picked.getFileName().toString();
    async("Reading " + fileName + "\u2026", () -> {
      if (Files.size(picked) > 32L * 1024 * 1024) throw new IOException("Playlist file is too large (> 32 MB)");
      String text = Files.readString(picked, StandardCharsets.UTF_8);
      List<Channel> chs = parseM3u(text, MAX_CHANNELS);
      if (!chs.isEmpty()) {
        Path dest = CosmiStream.CONFIG_DIR.resolve("live_uploaded.m3u");
        Files.createDirectories(dest.getParent());
        Files.writeString(dest, text, StandardCharsets.UTF_8);
      }
      return chs;
    }, chs -> {
      playlist = chs;
      if (!chs.isEmpty()) {
        app.prefs.setProperty("iptv.m3u", "local:m3u");
        app.prefs.setProperty("iptv.m3u.name", fileName);
        app.savePrefs();
        urlField.setText("");
      }
      setStatus(chs.isEmpty() ? "No channels found in " + fileName + "."
          : "Loaded " + chs.size() + " channels from " + fileName + ".", chs.isEmpty());
      rebuildGroupDropdown();
      showPlaylist();
    }, err -> setStatus("Could not read M3U file: " + err, true));
  }

  private void loadUploadedPlaylistFile() {
    Path file = CosmiStream.CONFIG_DIR.resolve("live_uploaded.m3u");
    String name = app.prefs.getProperty("iptv.m3u.name", "Uploaded M3U");
    if (!Files.isRegularFile(file)) {
      playlist = List.of();
      showPlaylist();
      return;
    }
    async("Loading " + name + "\u2026", () -> parseM3u(Files.readString(file, StandardCharsets.UTF_8), MAX_CHANNELS), chs -> {
      playlist = chs;
      setStatus(chs.isEmpty() ? "No channels found in " + name + "."
          : "Loaded " + chs.size() + " channels from " + name + ".", chs.isEmpty());
      rebuildGroupDropdown();
      showPlaylist();
    }, err -> setStatus("Could not load " + name + ": " + err, true));
  }

  // =========================================================================================================
  // Loading
  // =========================================================================================================

  private interface Work<T> { T run() throws IOException; }

  /** Runs {@code work} off the EDT; {@code ok} / {@code err} run on the EDT only if no newer load started. */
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
    async("Loading channels…", () -> parseM3u(fetch(url), MAX_CHANNELS), chs -> {
      m3uCache.put(url, chs);
      loaded = chs;
      setStatus(chs.isEmpty() ? "No channels in this list." : countLine(chs), chs.isEmpty());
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
    return chs.size() + " channels" + (unreliable > 0 ? "  ·  " + unreliable + " geo-blocked or part-time" : "")
        + "  ·  list by iptv-org";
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
    if (!(url.startsWith("https://") || url.startsWith("http://"))) {
      setStatus("Playlist URL must start with https:// or http://", true);
      return;
    }
    async("Loading playlist…", () -> parseM3u(fetch(url), MAX_CHANNELS), chs -> {
      playlist = chs;
      if (!chs.isEmpty()) {
        // Remember the playlist only once it actually loaded, so a typo isn't refetched every start.
        app.prefs.setProperty("iptv.m3u", url);
        app.savePrefs();
      }
      setStatus(chs.isEmpty() ? "No channels found in that playlist." : "Loaded " + chs.size() + " channels.", chs.isEmpty());
      showPlaylist();
    }, err -> setStatus("Could not load playlist: " + err, true));
  }

  private void showPlaylist() {
    List<Channel> all = new ArrayList<>(customStreams);
    if (playlist != null) all.addAll(playlist);
    for (MediaCatalog.IptvItem s : MediaCatalog.SAMPLE_IPTV) {
      all.add(new Channel("url:" + s.streamUrl(), s.name(), s.group(), List.of(s.group()), null, s.streamUrl(), null, null,
          false, false, "", null, s.nowPlaying()));
    }
    loaded = all;
    refilter();
  }

  private void addStreamUrl() {
    String url = JOptionPane.showInputDialog(app.frame, "Enter a single live stream URL (http/https, e.g. .m3u8):");
    if (url == null) return;
    url = url.trim();
    if (!(url.startsWith("http://") || url.startsWith("https://"))) return;
    customStreams.add(0, new Channel("url:" + url, "Custom Stream", "User", List.of("User"), null, url, null, null,
        false, false, "", null, null));
    if (src != Src.PLAYLIST) selectSource(Src.PLAYLIST);
    else showPlaylist();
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
    async("Connecting to Pluto TV…", () -> {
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
      setStatus(plutoChannels.size() + " channels  ·  free with ads  ·  Pluto TV"
          + (plutoRegion == null || plutoRegion.isBlank() ? "" : " (" + plutoRegion + ")"), false);
    }
    refilter();
  }

  private Channel plutoChannel(PlutoTv.Channel c, List<String> groups) {
    PlutoTv.NowNext nn = plutoNowNext.get(c.id());
    String info = nn == null || nn.now().isEmpty() ? c.summary()
        : "Now: " + nn.now() + (nn.next().isEmpty() ? "" : "    ·    Next: " + nn.next());
    String name = (c.number() > 0 ? c.number() + "  " : "") + c.name();
    return new Channel("pluto:" + c.id(), name, groups.isEmpty() ? "Pluto TV" : groups.get(0), groups, c.logo(), null,
        null, null, false, false, "", c.id(), info);
  }

  private static String fetch(String url) throws IOException {
    return new String(StremioAddons.fetchBytes(url, "audio/x-mpegurl,application/vnd.apple.mpegurl,text/plain,*/*",
        MAX_PLAYLIST_BYTES), StandardCharsets.UTF_8);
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
    withList("Loading countries…", this::countries, cs -> {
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
    withList("Loading categories…", this::categories, cs -> {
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

  /** Fetches a cached list off the EDT (no generation check: pickers are independent of the channel list). */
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

  /** Themed modal picker with a search box; Enter / click picks, Esc closes. */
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
    JLabel h = new JLabel(title);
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
      // Best matches first: exact code, name prefix, word prefix, then anywhere in the name.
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
    dlg.setSize(540, Math.min(680, app.frame.getHeight() - 80));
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
  // Filtering, status, list
  // =========================================================================================================

  private void refilter() {
    if (list == null) return;
    boolean hide = hideUnreliable();
    String q = query.toLowerCase(Locale.ROOT);
    List<Channel> out = new ArrayList<>();
    for (Channel c : loaded) {
      if (hide && c.unreliable()) continue;
      if (src == Src.PLUTO) {
        if (!"All categories".equals(plutoCategory) && !c.groups().contains(plutoCategory)) continue;
      } else if (!"All".equals(groupFilter) && !c.groups().contains(groupFilter)) {
        continue;
      }
      if (!q.isEmpty() && !c.name().toLowerCase(Locale.ROOT).contains(q)
          && !c.group().toLowerCase(Locale.ROOT).contains(q)
          && !(c.info() != null && c.info().toLowerCase(Locale.ROOT).contains(q))) continue;
      out.add(c);
    }
    model.clear();
    model.addAll(out);
    hoverIndex = -1;
    rebuildGroupDropdown();
    String note = null;
    if (out.isEmpty()) {
      if (loading) note = "Loading…";
      else if (src == Src.PLUTO && plutoChannels != null && plutoChannels.isEmpty()) {
        note = "<html><div style='text-align:center'><b>Pluto TV isn't available in your region"
            + (plutoRegion == null || plutoRegion.isBlank() ? "" : " (" + esc(plutoRegion) + ")") + ".</b><br>"
            + "Pluto TV decides by the location of your internet connection; CosmiStream doesn't change it.</div></html>";
      } else if (src == Src.FAVOURITES && favourites.isEmpty()) {
        note = "<html><div style='text-align:center'>No favourites yet.<br>Click the star on any channel to keep it here.</div></html>";
      } else if (!loaded.isEmpty()) {
        note = "No channels match.";
      } else if (statusBad) {
        note = "Nothing to show.";
      } else {
        note = src == Src.PLAYLIST ? "Load an M3U playlist URL above." : "No channels.";
      }
    }
    if (emptyLabel != null) emptyLabel.setText(note == null ? " " : note);
    if (centerCards != null) centerCards.show(center, note == null ? "list" : "empty");
  }

  private void setStatus(String s, boolean bad) {
    status = s == null ? "" : s;
    statusBad = bad;
    updateStatus();
  }

  private void updateStatus() {
    if (statusLabel == null) return;
    statusLabel.setText(status.isEmpty() ? " " : status);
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
        if (e.getX() >= r.x + r.width - STAR_RIGHT && e.getX() < r.x + r.width - STAR_RIGHT + 40) toggleFavourite(c);
        else play(c);
      }
    };
    jl.addMouseListener(ma);
    jl.addMouseMotionListener(ma);
    jl.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "play");
    jl.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("F"), "fav");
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
  }

  private static int indexAt(JList<?> jl, Point p) {
    int i = jl.locationToIndex(p);
    if (i < 0) return -1;
    Rectangle r = jl.getCellBounds(i, i);
    return r != null && r.contains(p) ? i : -1;
  }

  /** Distance of the favourite star's left edge from the row's right edge. */
  private static final int STAR_RIGHT = 108;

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
      if (selected) {
        g2.setColor(Theme.alpha(Theme.GOLD, 190));
        g2.setStroke(new BasicStroke(1.6f));
        g2.draw(new RoundRectangle2D.Float(0.8f, y0 + 0.8f, w - 1.6f, h - 1.6f, 20, 20));
      }
      // logo tile
      int ts = 52;
      int tx = 12;
      int ty = y0 + (h - ts) / 2;
      BufferedImage logo = ch.logo() == null ? null : Artwork.get(ch.logo());
      if (logo != null) {
        g2.setColor(Theme.blend(Theme.SURFACE_ALT, Color.WHITE, 0.86f));
        g2.fillRoundRect(tx, ty, ts, ts, 16, 16);
        double sc = Math.min((ts - 10.0) / logo.getWidth(), (ts - 10.0) / logo.getHeight());
        int lw = Math.max(1, (int) Math.round(logo.getWidth() * sc));
        int lh = Math.max(1, (int) Math.round(logo.getHeight() * sc));
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(logo, tx + (ts - lw) / 2, ty + (ts - lh) / 2, lw, lh, null);
      } else {
        g2.setColor(Theme.alpha(Theme.GOLD, 46));
        g2.fillRoundRect(tx, ty, ts, ts, 30, 30);
        Theme.drawIcon(g2, Theme.Icon.TV, tx + 12, ty + 12, 28, Theme.GOLD);
      }
      int x = tx + ts + 18;
      int right = w - STAR_RIGHT - 12;
      // name + badges
      g2.setFont(Theme.font(Font.BOLD, 16f));
      FontMetrics nf = g2.getFontMetrics();
      int line1 = y0 + h / 2 - 4;
      String name = ellipsize(ch.name(), nf, Math.max(60, right - x - 260));
      g2.setColor(Theme.TEXT);
      g2.drawString(name, x, line1);
      int bx = x + nf.stringWidth(name) + 10;
      if (ch.plutoId() == null || ch.url() != null) bx = pill(g2, "LIVE", Theme.alpha(Theme.DANGER, 50), Theme.blend(Theme.DANGER, Theme.TEXT, 0.3f), bx, line1);
      else bx = pill(g2, "PLUTO TV", Theme.alpha(Theme.INDIGO, 70), Theme.blend(Theme.INDIGO, Theme.TEXT, 0.55f), bx, line1);
      if (ch.quality() != null && !ch.quality().isEmpty()) bx = pill(g2, ch.quality(), Theme.alpha(Theme.TEXT, 22), Theme.TEXT_MUTED, bx, line1);
      if (ch.geoBlocked()) bx = pill(g2, "Geo-blocked", Theme.alpha(Theme.GOLD, 40), Theme.GOLD, bx, line1);
      if (ch.notAlways()) pill(g2, "Not 24/7", Theme.alpha(Theme.TEXT, 26), Theme.TEXT_MUTED, bx, line1);
      // second line
      g2.setFont(Theme.font(Font.PLAIN, 13f));
      FontMetrics sf = g2.getFontMetrics();
      StringBuilder sub = new StringBuilder(ch.group() == null ? "" : String.join(", ", ch.groups().isEmpty() ? List.of(ch.group()) : ch.groups()));
      if (ch.info() != null && !ch.info().isBlank()) sub.append(sub.length() > 0 ? "    ·    " : "").append(ch.info());
      else if (ch.url() != null) sub.append(sub.length() > 0 ? "    ·    " : "").append(host(ch.url()));
      g2.setColor(Theme.TEXT_MUTED);
      g2.drawString(ellipsize(sub.toString(), sf, right - x), x, y0 + h / 2 + sf.getAscent() + 2);
      // favourite star + play
      boolean fav = favourites.containsKey(ch.key());
      int sx = w - STAR_RIGHT;
      Theme.drawIcon(g2, Theme.Icon.STAR, sx + 8, y0 + (h - 24) / 2.0, 24, fav ? Theme.GOLD : Theme.alpha(Theme.TEXT, hovered ? 90 : 46));
      int ps = 44;
      int px = w - ps - 16;
      int py = y0 + (h - ps) / 2;
      g2.setColor(hovered || selected ? Theme.GOLD : Theme.alpha(Theme.GOLD, 200));
      g2.fillOval(px, py, ps, ps);
      Theme.drawIcon(g2, Theme.Icon.PLAY, px + 12, py + 12, 20, Theme.NAVY_TEXT);
      g2.dispose();
    }

    private int pill(Graphics2D g2, String text, Color bg, Color fg, int x, int baseline) {
      Font old = g2.getFont();
      g2.setFont(Theme.font(Font.BOLD, 11f));
      FontMetrics fm = g2.getFontMetrics();
      int pw = fm.stringWidth(text) + 16;
      int ph = 20;
      int py = baseline - 15;
      g2.setColor(bg);
      g2.fillRoundRect(x, py, pw, ph, ph, ph);
      g2.setColor(fg);
      g2.drawString(text, x + 8, py + (ph + fm.getAscent() - fm.getDescent()) / 2);
      g2.setFont(old);
      return x + pw + 6;
    }
  }

  /** Paints the emoji flag when the UI font can show it, else the country code in a rounded badge; returns the width. */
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
    List<PlayerOverlay.ChannelItem> guideItems = new ArrayList<>(channels.size());
    for (Channel ch : channels) {
      String sub = ch.info() != null && !ch.info().isBlank() ? ch.info() : ch.group();
      guideItems.add(new PlayerOverlay.ChannelItem(ch.name(), sub == null ? "" : sub));
    }
    PlayerOverlay.ChannelGuide guide = new PlayerOverlay.ChannelGuide(guideItems, index,
        nextIdx -> playFromList(channels, nextIdx));
    PlayerOverlay.Context liveCtx = new PlayerOverlay.Context() {
      @Override public void onLoaded(PlayerOverlay.Source src) {}
      @Override public void onProgress(double positionSec, boolean paused, String event) {}
      @Override public void onLoadFailed(PlayerOverlay.Source failed, String error, double positionSec,
                                         java.util.function.Consumer<PlayerOverlay.Source> next) { next.accept(null); }
      @Override public List<String> qualities() { return List.of(); }
      @Override public String currentQuality() { return ""; }
      @Override public void onQuality(String quality, double positionSec, PlayerOverlay.TrackRef audio,
                                      PlayerOverlay.TrackRef subtitle, java.util.function.Consumer<PlayerOverlay.Source> next) {
        next.accept(null);
      }
      @Override public void upNext(java.util.function.Consumer<PlayerOverlay.UpNext> answer) { answer.accept(null); }
      @Override public void onStop(double positionSec, double durationSec, boolean ended) {}
      @Override public PlayerOverlay.ChannelGuide channelGuide() { return guide; }
    };
    if (c.plutoId() != null) {
      Thread t = new Thread(() -> {
        try {
          String url = pluto.streamUrl(c.plutoId());
          SwingUtilities.invokeLater(() -> app.playInApp(c.name(), "Pluto TV  ·  Live",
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
    Map<String, String> props = new LinkedHashMap<>();
    if (c.userAgent() != null && !c.userAgent().isBlank()) props.put("user-agent", c.userAgent());
    if (c.referrer() != null && !c.referrer().isBlank()) props.put("referrer", c.referrer());
    app.playInApp(c.name(), "Live TV" + (c.group() == null || c.group().isBlank() ? "" : "  ·  " + c.group()),
        new PlayerOverlay.Source(c.url(), props, List.of(), 0, "Live"), null, liveCtx);
  }

  private void toggleFavourite(Channel c) {
    if (favourites.remove(c.key()) == null) {
      // Pluto's info line (now/next) goes stale; keep the summary-free form.
      favourites.put(c.key(), c.plutoId() != null
          ? new Channel(c.key(), c.name(), c.group(), c.groups(), c.logo(), null, null, null, false, false, "", c.plutoId(), null)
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
        favourites.put(key, new Channel(key, p[1], groups.isEmpty() ? "" : groups.get(0), groups,
            p[3].isEmpty() ? null : p[3], url, p[5].isEmpty() ? null : p[5], p[6].isEmpty() ? null : p[6],
            p[7].contains("g"), p[7].contains("n"), p.length > 8 ? p[8] : "", plutoId, null));
      }
    } catch (IOException ignored) {
      // unreadable favourites: start empty
    }
  }

  private void saveFavourites() {
    List<String> lines = new ArrayList<>();
    for (Channel c : favourites.values()) {
      lines.add(String.join("\t", tsv(c.key()), tsv(c.name()), tsv(String.join(";", c.groups())), tsv(c.logo()),
          tsv(c.url()), tsv(c.userAgent()), tsv(c.referrer()), (c.geoBlocked() ? "g" : "") + (c.notAlways() ? "n" : "") + "-",
          tsv(c.quality())));
    }
    try {
      Files.createDirectories(favFile.getParent());
      Files.write(favFile, lines, StandardCharsets.UTF_8);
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

  /**
   * Parses an M3U/M3U8 playlist: {@code #EXTINF} attributes ({@code tvg-logo}, {@code group-title}, optional
   * {@code http-user-agent} / {@code http-referrer}), {@code #EXTVLCOPT:http-user-agent=} / {@code http-referrer=}
   * lines, the name after the attribute list (iptv-org's "(720p)" and "[Geo-blocked]" / "[Not 24/7]" markers become
   * fields) and the following http(s) URL.
   */
  static List<Channel> parseM3u(String text, int max) {
    List<Channel> out = new ArrayList<>();
    Map<String, String> attrs = null;
    String name = null;
    String ua = null;
    String ref = null;
    for (String raw : text.split("\\r?\\n")) {
      String line = raw.trim();
      if (line.isEmpty()) continue;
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
          out.add(channelFrom(line, name, attrs == null ? Map.of() : attrs, ua, ref, out.size() + 1));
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
    return new Channel("url:" + url, name, groups.get(0), Collections.unmodifiableList(groups), logo, url,
        blankToNull(ua), blankToNull(ref), geo, part, quality, null, null);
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

  private static String host(String url) {
    return url.replaceFirst("^https?://", "").replaceFirst("[/?#].*$", "");
  }

  private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

  private static String nz(String s) { return s == null ? "" : s; }

  private static String esc(String s) { return s.replace("&", "&amp;").replace("<", "&lt;"); }

  static String ellipsize(String s, FontMetrics fm, int max) {
    if (s == null) return "";
    if (fm.stringWidth(s) <= max) return s;
    String e = "…";
    int lo = 0;
    int hi = s.length();
    while (lo < hi) {
      int mid = (lo + hi + 1) / 2;
      if (fm.stringWidth(s.substring(0, mid) + e) <= max) lo = mid; else hi = mid - 1;
    }
    return s.substring(0, lo) + e;
  }
}
