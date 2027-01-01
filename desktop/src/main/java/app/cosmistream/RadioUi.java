package app.cosmistream;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * Radio, in the spirit of a podcast app such as AntennaPod: a Radio page (favourites, recently played, top
 * stations of a country, genres, search; stations from the open Radio Browser directory and Famelack) and a
 * now-playing bar docked at the bottom of the window that keeps playing while you browse. The bar shows the
 * station, the song it is playing (the stream's ICY title), previous / play-pause / next station, favourite,
 * volume and a sleep timer. Playback is an audio-only mpv, like Jellyfin music.
 */
final class RadioUi {
  /** One station. {@code id} is the Radio Browser uuid, or "famelack:…" / "url:…" for others. */
  record Station(String id, String name, String url, String logo, String tags, String country, String codec, int bitrate) {}

  private static final String UA = "CosmiStream/" + version() + " (radio)";
  private static final String[] API_HOSTS = {"https://de1.api.radio-browser.info", "https://fi1.api.radio-browser.info"};
  /** Genre chips: label → Radio Browser tag. */
  static final String[][] GENRES = {
      {"Pop", "pop"}, {"Rock", "rock"}, {"News", "news"}, {"Talk", "talk"}, {"Jazz", "jazz"}, {"Classical", "classical"},
      {"Dance", "dance"}, {"Hits", "hits"}, {"80s", "80s"}, {"90s", "90s"}, {"Chillout", "chillout"}, {"Lounge", "lounge"},
      {"Metal", "metal"}, {"Hip hop", "hip hop"}, {"Electronic", "electronic"}, {"Folk", "folk"}, {"Oldies", "oldies"},
      {"Sports", "sports"}, {"Kids", "kids"}, {"Religious", "religious"},
  };

  private final CosmiStream app;
  private final ExecutorService io = Executors.newFixedThreadPool(3, r -> {
    Thread t = new Thread(r, "cosmistream-radio");
    t.setDaemon(true);
    return t;
  });

  // ---- page state ----
  private JPanel root, header, body;
  private JLabel status;
  /** "fav", "recent", "top", "genre:<tag>", "search:<text>". */
  private String view = "fav";
  private String country;
  private int gen;
  private List<Station> shown = List.of();
  private List<String[]> countries; // {iso, name, count}

  // ---- player state ----
  private volatile EmbeddedMpv mpv;
  private boolean starting;
  private Station playing;
  private List<Station> queue = List.of();
  private boolean paused, buffering;
  private String nowTitle;
  private String error;
  private long sleepAt;
  private int volume = 80;
  private final JPanel bar = new JPanel(new BorderLayout(18, 0));
  private final JLabel nameLbl = new JLabel(" ");
  { nameLbl.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); } // a title, never translated
  private final JLabel nowLbl = new JLabel(" ");
  private final JLabel sleepLbl = new JLabel(" ");
  private final Theme.CircleIconButton playBtn = new Theme.CircleIconButton(Theme.Icon.PAUSE, "Play / pause", 42);
  private final Theme.CircleIconButton favBtn = new Theme.CircleIconButton(Theme.Icon.STAR, "Favourite", 34);
  private final Logo barLogo = new Logo(null);
  private final Timer uiTimer = new Timer(1000, e -> tick());

  RadioUi(CosmiStream app) {
    this.app = app;
    country = app.prefs.getProperty("radio.country", Locale.getDefault().getCountry().isEmpty() ? "US" : Locale.getDefault().getCountry());
    try {
      volume = Integer.parseInt(app.prefs.getProperty("radio.volume", "80"));
    } catch (NumberFormatException ignored) {
    }
    buildBar();
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      EmbeddedMpv m = mpv;
      if (m != null) m.killNow();
    }, "cosmistream-radio-exit"));
  }

  private static String version() {
    try {
      return Files.readString(Path.of("VERSION")).trim();
    } catch (IOException | RuntimeException e) {
      return "desktop";
    }
  }

  // =========================================================================================================
  // Station sources
  // =========================================================================================================

  private static String api(String path) throws IOException {
    IOException last = null;
    for (String host : API_HOSTS) {
      try {
        java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(host + path))
            .timeout(java.time.Duration.ofSeconds(15)).header("User-Agent", UA).GET().build();
        java.net.http.HttpResponse<String> r = HttpBodies.text(HTTP, req, 16 * 1024 * 1024, java.time.Duration.ofSeconds(30));
        if (r.statusCode() == 200) return r.body();
        last = new IOException("Radio Browser answered HTTP " + r.statusCode());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new IOException("interrupted");
      } catch (IOException e) {
        last = e;
      }
    }
    throw last != null ? last : new IOException("Radio Browser is unreachable");
  }

  private static final java.net.http.HttpClient HTTP = java.net.http.HttpClient.newBuilder()
      .followRedirects(java.net.http.HttpClient.Redirect.NORMAL).connectTimeout(java.time.Duration.ofSeconds(10)).build();

  private static List<Station> parseStations(String json) throws IOException {
    Object root;
    try {
      root = Json.parse(json, 16 * 1024 * 1024);
    } catch (Json.ParseException e) {
      throw new IOException("Radio Browser: " + e.getMessage());
    }
    List<Station> out = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    if (!(root instanceof List<?> l)) return out;
    for (Object o : l) {
      if (!(o instanceof Map<?, ?> m)) continue;
      String url = str(m.get("url_resolved"));
      if (url == null || url.isBlank()) url = str(m.get("url"));
      String name = str(m.get("name"));
      if (url == null || name == null || name.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) continue;
      if (!seen.add(name.trim().toLowerCase(Locale.ROOT) + "|" + url)) continue;
      String logo = str(m.get("favicon"));
      int br = m.get("bitrate") instanceof Number n ? n.intValue() : 0;
      out.add(new Station(str(m.get("stationuuid")), name.trim(), url, logo == null || !logo.startsWith("https://") ? null : logo,
          str(m.get("tags")), str(m.get("countrycode")), str(m.get("codec")), br));
    }
    return out;
  }

  private static String str(Object o) { return o instanceof String s ? s : null; }

  static List<Station> top(String countryCode) throws IOException {
    return parseStations(api("/json/stations/search?countrycode=" + enc(countryCode)
        + "&order=clickcount&reverse=true&limit=120&hidebroken=true"));
  }

  static List<Station> byTag(String tag) throws IOException {
    return parseStations(api("/json/stations/search?tag=" + enc(tag) + "&tagExact=true&order=clickcount&reverse=true&limit=120&hidebroken=true"));
  }

  static List<Station> search(String q) throws IOException {
    return parseStations(api("/json/stations/search?name=" + enc(q) + "&order=clickcount&reverse=true&limit=120&hidebroken=true"));
  }

  /** Countries with stations, most stations first: {iso, name, count}. */
  static List<String[]> countryList() throws IOException {
    Object root;
    try {
      root = Json.parse(api("/json/countries?order=stationcount&reverse=true&hidebroken=true"), 4 * 1024 * 1024);
    } catch (Json.ParseException e) {
      throw new IOException(e.getMessage());
    }
    List<String[]> out = new ArrayList<>();
    if (root instanceof List<?> l) {
      for (Object o : l) {
        if (!(o instanceof Map<?, ?> m)) continue;
        String iso = str(m.get("iso_3166_1"));
        String name = str(m.get("name"));
        int n = m.get("stationcount") instanceof Number x ? x.intValue() : 0;
        if (iso != null && iso.length() == 2 && name != null && n >= 5) out.add(new String[]{iso, name, String.valueOf(n)});
      }
    }
    return out;
  }

  /** Radio Browser counts plays to rank stations (its documented courtesy call). */
  private void countClick(Station s) {
    if (s.id() == null || !s.id().matches("[0-9a-f-]{36}")) return;
    io.execute(() -> {
      try {
        api("/json/url/" + s.id());
      } catch (IOException ignored) {
      }
    });
  }

  private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }

  // =========================================================================================================
  // Favourites & recent (per profile)
  // =========================================================================================================

  private List<Station> loadList(String key) {
    List<Station> out = new ArrayList<>();
    Path f = app.radioFile();
    if (!Files.isRegularFile(f)) return out;
    try {
      Object root = Json.parse(Files.readString(f, StandardCharsets.UTF_8));
      if (root instanceof Map<?, ?> m && m.get(key) instanceof List<?> l) {
        for (Object o : l) {
          if (!(o instanceof Map<?, ?> s)) continue;
          String url = str(s.get("url")), name = str(s.get("name"));
          if (url == null || name == null) continue;
          int br = s.get("bitrate") instanceof Number n ? n.intValue() : 0;
          out.add(new Station(str(s.get("id")), name, url, str(s.get("logo")), str(s.get("tags")), str(s.get("country")),
              str(s.get("codec")), br));
        }
      }
    } catch (IOException | RuntimeException | Json.ParseException ignored) {
    }
    return out;
  }

  private void saveLists(List<Station> favs, List<Station> recent) {
    Map<String, Object> root = new LinkedHashMap<>();
    root.put("favourites", toJson(favs));
    root.put("recent", toJson(recent));
    try {
      SecureFiles.writeString(app.radioFile(), Json.write(root));
    } catch (IOException ignored) {
    }
  }

  private static List<Object> toJson(List<Station> l) {
    List<Object> out = new ArrayList<>();
    for (Station s : l) {
      Map<String, Object> m = new LinkedHashMap<>();
      if (s.id() != null) m.put("id", s.id());
      m.put("name", s.name());
      m.put("url", s.url());
      if (s.logo() != null) m.put("logo", s.logo());
      if (s.tags() != null) m.put("tags", s.tags());
      if (s.country() != null) m.put("country", s.country());
      if (s.codec() != null) m.put("codec", s.codec());
      if (s.bitrate() > 0) m.put("bitrate", s.bitrate());
      out.add(m);
    }
    return out;
  }

  private static boolean same(Station a, Station b) { return a != null && b != null && a.url().equals(b.url()); }

  boolean isFavourite(Station s) {
    for (Station f : loadList("favourites")) if (same(f, s)) return true;
    return false;
  }

  void toggleFavourite(Station s) {
    List<Station> favs = loadList("favourites");
    boolean was = favs.removeIf(f -> same(f, s));
    if (!was) favs.add(0, s);
    saveLists(favs, loadList("recent"));
    app.toast(I18n.t(was ? "Removed from favourites" : "Added to favourites") + ": " + s.name(), null, null);
    refreshBar();
    if ("fav".equals(view)) render();
  }

  private void addRecent(Station s) {
    List<Station> recent = loadList("recent");
    recent.removeIf(r -> same(r, s));
    recent.add(0, s);
    if (recent.size() > 40) recent = new ArrayList<>(recent.subList(0, 40));
    saveLists(loadList("favourites"), recent);
  }

  // =========================================================================================================
  // Page
  // =========================================================================================================

  JComponent page() {
    root = app.pageRoot();
    header = new JPanel();
    header.setOpaque(false);
    header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
    root.add(header, BorderLayout.NORTH);
    body = new JPanel(new BorderLayout());
    body.setOpaque(false);
    root.add(body, BorderLayout.CENTER);
    JPanel r = root;
    r.addHierarchyListener(e -> {
      if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && r.isShowing() && r == root
          && body.getComponentCount() == 0) {
        if (loadList("favourites").isEmpty() && "fav".equals(view)) view = "top";
        render();
      }
    });
    buildHeader();
    return root;
  }

  private void buildHeader() {
    header.removeAll();
    JPanel top = new JPanel(new BorderLayout(14, 0));
    top.setOpaque(false);
    top.setAlignmentX(Component.LEFT_ALIGNMENT);
    top.add(app.pageTitle(I18n.t("Radio"), I18n.t("Live radio from around the world · keeps playing while you browse")), BorderLayout.WEST);
    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    right.setOpaque(false);
    JTextField q = CosmiStream.placeholderField(view.startsWith("search:") ? view.substring(7) : "");
    Theme.RoundedPanel pill = app.searchPill(q, I18n.t("Search stations"), 340, 44, Theme.SURFACE);
    q.addActionListener(e -> {
      String t = q.getText().trim();
      if (t.isEmpty()) return;
      view = "search:" + t;
      buildHeader();
      render();
    });
    right.add(pill);
    top.add(right, BorderLayout.EAST);
    top.setMaximumSize(new Dimension(Integer.MAX_VALUE, top.getPreferredSize().height));
    header.add(top);
    header.add(Box.createVerticalStrut(16));

    JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    tabs.setOpaque(false);
    tabs.add(chip("Favourites", "fav"));
    tabs.add(chip("Recent", "recent"));
    tabs.add(chip(I18n.t("Top") + " · " + countryName(country), "top"));
    JComponent countryPick = app.dropdownPill(countryOptions(), countryLabel(country), 220, v -> {
      for (String[] c : countriesOrEmpty()) {
        if (countryLabel(c[0]).equals(v)) {
          country = c[0];
          app.prefs.setProperty("radio.country", country);
          app.savePrefs();
          view = "top";
          buildHeader();
          render();
          return;
        }
      }
    });
    tabs.add(countryPick);
    for (String[] g : GENRES) tabs.add(chip(g[0], "genre:" + g[1]));
    JScrollPane chipScroll = Theme.modernScroll(tabs, true);
    chipScroll.setBorder(BorderFactory.createEmptyBorder());
    chipScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
    chipScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
    int chipH = tabs.getPreferredSize().height + Theme.s(10);
    chipScroll.setPreferredSize(new Dimension(10, chipH));
    chipScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, chipH));
    header.add(chipScroll);
    status = new JLabel(" ");
    status.setFont(Theme.font(Font.PLAIN, 13f));
    status.setForeground(Theme.TEXT_MUTED);
    status.setAlignmentX(Component.LEFT_ALIGNMENT);
    status.setBorder(Theme.pad(8, 2, 0, 0));
    header.add(status);
    header.revalidate();
    header.repaint();
    if (countries == null) {
      io.execute(() -> {
        try {
          List<String[]> cs = countryList();
          SwingUtilities.invokeLater(() -> {
            countries = cs;
            buildHeader();
          });
        } catch (IOException ignored) {
        }
      });
    }
  }

  private List<String[]> countriesOrEmpty() { return countries == null ? List.of() : countries; }

  private String[] countryOptions() {
    List<String> out = new ArrayList<>();
    boolean has = false;
    for (String[] c : countriesOrEmpty()) {
      out.add(countryLabel(c[0]));
      if (c[0].equalsIgnoreCase(country)) has = true;
    }
    if (!has) out.add(0, countryLabel(country));
    return out.toArray(new String[0]);
  }

  private static String countryName(String iso) {
    String n = new Locale("", iso).getDisplayCountry(Locale.getDefault());
    return n == null || n.isBlank() ? iso : n;
  }

  private static String countryLabel(String iso) { return countryName(iso) + " (" + iso.toUpperCase(Locale.ROOT) + ")"; }

  private Theme.ChipButton chip(String label, String v) {
    Theme.ChipButton c = new Theme.ChipButton(I18n.t(label), v.equals(view));
    c.addActionListener(e -> {
      view = v;
      buildHeader();
      render();
    });
    return c;
  }

  private void render() {
    if (root == null) return;
    int token = ++gen;
    String v = view;
    if ("fav".equals(v) || "recent".equals(v)) {
      List<Station> l = loadList("fav".equals(v) ? "favourites" : "recent");
      showStations(l, I18n.t("fav".equals(v)
          ? "No favourites yet. Play a station and press ★ in the player, or right-click a station."
          : "Stations you play appear here."));
      return;
    }
    setBody(message(I18n.t("Loading stations…")));
    io.execute(() -> {
      List<Station> l;
      String err = null;
      try {
        l = "top".equals(v) ? top(country) : v.startsWith("genre:") ? byTag(v.substring(6)) : search(v.substring(7));
      } catch (IOException e) {
        l = List.of();
        err = e.getMessage();
      }
      List<Station> result = l;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        if (token != gen) return;
        if (error != null && result.isEmpty()) setBody(message(I18n.t("Couldn't load stations:") + " " + error));
        else showStations(result, I18n.t("No stations found."));
      });
    });
  }

  private void showStations(List<Station> l, String empty) {
    shown = l;
    if (status != null) status.setText(l.isEmpty() ? " " : l.size() + " " + I18n.t("stations"));
    if (l.isEmpty()) {
      setBody(message(empty));
      return;
    }
    Theme.WrapGrid g = new Theme.WrapGrid(176, 214, 18);
    g.setBorder(Theme.pad(6, 0, 40, 4));
    for (Station s : l) g.add(stationCard(s, l));
    setBody(Theme.modernScroll(g, false));
  }

  private JComponent stationCard(Station s, List<Station> list) {
    final boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int side = w;
        boolean now = same(s, playing);
        paintLogo(g2, s, 0, 0, side, side, 18);
        if (now) {
          g2.setColor(Theme.alpha(Theme.GOLD, 230));
          g2.fillRoundRect(8, 8, Theme.s(60), Theme.s(22), 10, 10);
          g2.setColor(Color.BLACK);
          g2.setFont(Theme.font(Font.BOLD, 11.5f));
          g2.drawString(I18n.t(paused ? "PAUSED" : "LIVE"), 16, 8 + Theme.s(15));
        }
        if (hov[0] || now) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.2f));
          g2.draw(new RoundRectangle2D.Float(1.1f, 1.1f, side - 2.2f, side - 2.2f, 17, 17));
        }
        g2.setFont(Theme.font(Font.BOLD, 14f));
        FontMetrics tf = g2.getFontMetrics();
        g2.setColor(Theme.TEXT);
        int y = side + 8 + tf.getAscent();
        for (String line : YouTubeUi.wrap(s.name(), tf, w - 4, 2)) {
          g2.drawString(line, 2, y);
          y += tf.getHeight();
        }
        String sub = subtitle(s);
        if (!sub.isEmpty()) {
          g2.setFont(Theme.font(Font.PLAIN, 12f));
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(CosmiStream.ellipsize(sub, g2.getFontMetrics(), w - 4), 2, y + 1);
        }
        g2.dispose();
      }
    };
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(Theme.plain(s.name()));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isRightMouseButton(e)) {
          JPopupMenu m = new Theme.ContextMenu();
          JMenuItem p = new Theme.MenuItem(I18n.t("Play"));
          p.addActionListener(x -> play(s, list));
          m.add(p);
          JMenuItem f = new Theme.MenuItem(I18n.t(isFavourite(s) ? "Remove from favourites" : "Add to favourites"));
          f.addActionListener(x -> toggleFavourite(s));
          m.add(f);
          m.show(c, e.getX(), e.getY());
          return;
        }
        if (SwingUtilities.isLeftMouseButton(e)) {
          if (same(s, playing)) togglePause();
          else play(s, list);
        }
      }
    });
    return c;
  }

  private static String subtitle(Station s) {
    List<String> parts = new ArrayList<>();
    if (s.tags() != null && !s.tags().isBlank()) {
      String[] t = s.tags().split(",");
      parts.add(String.join(", ", java.util.Arrays.copyOf(t, Math.min(2, t.length))).trim());
    }
    if (s.bitrate() > 0) parts.add(s.bitrate() + " kbps");
    else if (s.codec() != null && !s.codec().isBlank() && !"UNKNOWN".equalsIgnoreCase(s.codec())) parts.add(s.codec());
    return String.join("  ·  ", parts);
  }

  /** The station's logo (ImageIO reads PNG / JPEG / GIF; .ico favicons and failures fall back to its initials). */
  static void paintLogo(Graphics2D g2, Station s, int x, int y, int w, int h, int arc) {
    Graphics2D g = (Graphics2D) g2.create();
    g.clip(new RoundRectangle2D.Float(x, y, w, h, arc, arc));
    int hash = s.name().hashCode();
    Color a = Color.getHSBColor(((hash >>> 8) & 0xFF) / 255f, 0.45f, 0.32f);
    Color b = Color.getHSBColor(((hash >>> 16) & 0xFF) / 255f, 0.40f, 0.16f);
    g.setPaint(new java.awt.GradientPaint(x, y, a, x + w, y + h, b));
    g.fillRect(x, y, w, h);
    BufferedImage img = s.logo() == null ? null
        : Artwork.get(s.logo(), (int) Math.ceil(2 * Math.max(w, h) * g2.getTransform().getScaleX()));
    if (img != null) {
      g.setColor(new Color(255, 255, 255, 235));
      g.fillRect(x, y, w, h);
      double sc = Math.min((w * 0.82) / img.getWidth(), (h * 0.82) / img.getHeight());
      int iw = (int) (img.getWidth() * sc), ih = (int) (img.getHeight() * sc);
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.drawImage(img, x + (w - iw) / 2, y + (h - ih) / 2, iw, ih, null);
    } else {
      String initials = initials(s.name());
      g.setFont(Theme.font(Font.BOLD, Math.max(12f, h / 3.2f)));
      FontMetrics fm = g.getFontMetrics();
      g.setColor(new Color(255, 255, 255, 220));
      g.drawString(initials, x + (w - fm.stringWidth(initials)) / 2, y + (h + fm.getAscent() - fm.getDescent()) / 2);
    }
    g.dispose();
  }

  private static String initials(String name) {
    StringBuilder b = new StringBuilder();
    for (String w : name.replaceAll("[^\\p{L}\\p{N} ]", " ").trim().split("\\s+")) {
      if (!w.isEmpty()) b.appendCodePoint(w.codePointAt(0));
      if (b.length() >= 2) break;
    }
    return b.length() == 0 ? "♪" : b.toString().toUpperCase(Locale.ROOT);
  }

  private void setBody(JComponent c) {
    body.removeAll();
    body.add(c, BorderLayout.CENTER);
    body.revalidate();
    body.repaint();
  }

  private static JComponent message(String text) {
    JPanel p = new JPanel(new BorderLayout());
    p.setOpaque(false);
    p.setBorder(Theme.pad(24, 6, 0, 0));
    p.add(YouTubeUi.textArea(text, 14f, Theme.TEXT_MUTED), BorderLayout.NORTH);
    return p;
  }

  // =========================================================================================================
  // Player
  // =========================================================================================================

  /** The now-playing bar (hidden while nothing plays); the shell docks it at the bottom. */
  JComponent bar() { return bar; }

  boolean isPlaying() { return playing != null; }

  /** Plays a station; {@code list} is what previous / next step through. */
  void play(Station s, List<Station> list) {
    if (s == null) return;
    app.stopMusicForRadio();
    playing = s;
    queue = list == null || list.isEmpty() ? List.of(s) : List.copyOf(list);
    nowTitle = null;
    error = null;
    buffering = true;
    paused = false;
    bar.setVisible(true);
    relayout();
    refreshBar();
    addRecent(s);
    countClick(s);
    uiTimer.start();
    Map<String, String> props = Map.of("user-agent", UA);
    if (mpv != null && mpv.isAlive()) {
      mpv.setProperty("pause", false);
      mpv.command("loadfile", s.url(), "replace");
      if (root != null) root.repaint();
      return;
    }
    if (starting) return;
    starting = true;
    List<String> opts = List.of("--vid=no", "--force-window=no", "--idle=yes", "--keep-open=no", "--audio-display=no",
        "--ytdl=no", "--msg-level=all=error", "--volume=" + volume, "--cache=yes", "--demuxer-max-bytes=8MiB",
        "--network-timeout=20");
    Station first = s;
    Thread t = new Thread(() -> {
      EmbeddedMpv m = null;
      String err = null;
      Listener l = new Listener();
      try {
        m = EmbeddedMpv.start(first.url(), null, "Radio", l, opts, props);
      } catch (IOException | RuntimeException mpvEx) {
        try {
          m = EmbeddedMpv.startVlc(first.url(), "Radio", l, true, props);
        } catch (IOException | RuntimeException vlcEx) {
          err = mpvEx instanceof EmbeddedMpv.MpvMissingException ? "Neither mpv nor vlc is installed (needed for radio)"
              : "Couldn't start mpv (" + mpvEx.getMessage() + ")";
        }
      }
      EmbeddedMpv started = m;
      String error0 = err;
      SwingUtilities.invokeLater(() -> {
        starting = false;
        if (started == null) {
          error = error0;
          buffering = false;
          refreshBar();
          return;
        }
        if (playing == null) {
          started.close();
          return;
        }
        mpv = started;
        l.owner = started;
        if (!same(playing, first)) {
          mpv.command("loadfile", playing.url(), "replace");
        }
      });
    }, "cosmistream-radio-start");
    t.setDaemon(true);
    t.start();
    if (root != null) root.repaint();
  }

  void stop() {
    playing = null;
    sleepAt = 0;
    uiTimer.stop();
    EmbeddedMpv m = mpv;
    mpv = null;
    if (m != null) m.close();
    bar.setVisible(false);
    relayout();
    if (root != null) root.repaint();
  }

  /** Pauses for video playback (the station stays in the bar). */
  void pauseForVideo() {
    if (mpv != null && playing != null && !paused) mpv.setProperty("pause", true);
  }

  void togglePause() {
    if (mpv != null) mpv.setProperty("pause", !paused);
  }

  private void step(int dir) {
    if (playing == null || queue.size() < 2) return;
    int i = 0;
    for (int k = 0; k < queue.size(); k++) if (same(queue.get(k), playing)) { i = k; break; }
    int n = (i + dir + queue.size()) % queue.size();
    play(queue.get(n), queue);
  }

  private void relayout() {
    Container p = bar.getParent();
    if (p != null) {
      p.revalidate();
      p.repaint();
    }
  }

  private void tick() {
    if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
      app.toast(I18n.t("Sleep timer: radio stopped"), null, null);
      stop();
      return;
    }
    refreshBar();
  }

  private void refreshBar() {
    Station s = playing;
    if (s == null) return;
    nameLbl.setText(Theme.plain(s.name()));
    String line;
    if (error != null) line = error;
    else if (buffering) line = I18n.t("Connecting…");
    else if (nowTitle != null && !nowTitle.isBlank()) line = "♪ " + nowTitle;
    else line = subtitle(s).isEmpty() ? I18n.t("Live") : I18n.t("Live") + "  ·  " + subtitle(s);
    nowLbl.setText(line);
    nowLbl.setToolTipText(Theme.plain(nowTitle));
    playBtn.setKind(paused ? Theme.Icon.PLAY : Theme.Icon.PAUSE);
    favBtn.setActive(isFavourite(s));
    if (sleepAt > 0) {
      long left = Math.max(0, sleepAt - System.currentTimeMillis()) / 1000;
      sleepLbl.setText(I18n.t("Sleep") + " " + (left / 60) + ":" + String.format("%02d", left % 60));
    } else {
      sleepLbl.setText(" ");
    }
    barLogo.station = s;
    barLogo.repaint();
  }

  private void buildBar() {
    bar.setBackground(Theme.SURFACE);
    bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
        Theme.pad(10, 18, 10, 18)));
    bar.setVisible(false);

    JPanel left = new JPanel(new BorderLayout(12, 0));
    left.setOpaque(false);
    barLogo.setPreferredSize(Theme.dim(52, 52));
    barLogo.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    barLogo.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { app.navigateTo("Radio"); }
    });
    left.add(barLogo, BorderLayout.WEST);
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    nameLbl.setFont(Theme.font(Font.BOLD, 14.5f));
    nameLbl.setForeground(Theme.TEXT);
    nowLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    nowLbl.setForeground(Theme.TEXT_MUTED);
    text.add(Box.createVerticalGlue());
    text.add(nameLbl);
    text.add(Box.createVerticalStrut(3));
    text.add(nowLbl);
    text.add(Box.createVerticalGlue());
    left.add(text, BorderLayout.CENTER);
    left.setPreferredSize(Theme.dim(380, 52));

    Theme.CircleIconButton prev = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT, "Previous station", 36);
    prev.addActionListener(e -> step(-1));
    Theme.CircleIconButton nxt = new Theme.CircleIconButton(Theme.Icon.SKIP_NEXT, "Next station", 36);
    nxt.addActionListener(e -> step(1));
    playBtn.setActive(true);
    playBtn.addActionListener(e -> togglePause());
    favBtn.addActionListener(e -> { if (playing != null) toggleFavourite(playing); });
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
    buttons.setOpaque(false);
    buttons.add(prev);
    buttons.add(playBtn);
    buttons.add(nxt);
    buttons.add(Box.createHorizontalStrut(6));
    buttons.add(favBtn);
    JPanel center = new JPanel(new GridBagLayout());
    center.setOpaque(false);
    center.add(buttons);

    JSlider vol = new JSlider(0, 100, volume);
    vol.setOpaque(false);
    vol.setPreferredSize(Theme.dim(120, 24));
    vol.setToolTipText(I18n.t("Volume"));
    vol.addChangeListener(e -> {
      volume = vol.getValue();
      if (mpv != null) mpv.setProperty("volume", volume);
      if (!vol.getValueIsAdjusting()) {
        app.prefs.setProperty("radio.volume", String.valueOf(volume));
        app.savePrefs();
      }
    });
    JComponent sleep = app.dropdownPill(new String[]{I18n.t("Sleep: off"), "15 min", "30 min", "45 min", "60 min", "90 min"},
        I18n.t("Sleep: off"), 130, v -> {
          int min = v.endsWith(" min") ? Integer.parseInt(v.replace(" min", "")) : 0;
          sleepAt = min == 0 ? 0 : System.currentTimeMillis() + min * 60_000L;
          if (min > 0) app.toast(I18n.t("Radio stops in") + " " + min + " min", null, null);
          refreshBar();
        });
    sleep.setPreferredSize(Theme.dim(130, 36));
    sleepLbl.setFont(Theme.font(Font.PLAIN, 12f));
    sleepLbl.setForeground(Theme.TEXT_DIM);
    Theme.CircleIconButton close = new Theme.CircleIconButton(Theme.Icon.CLOSE, "Stop radio", 32);
    close.addActionListener(e -> stop());
    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
    right.setOpaque(false);
    right.add(sleepLbl);
    right.add(vol);
    right.add(sleep);
    right.add(close);
    JPanel rightWrap = new JPanel(new GridBagLayout());
    rightWrap.setOpaque(false);
    rightWrap.add(right);

    bar.add(left, BorderLayout.WEST);
    bar.add(center, BorderLayout.CENTER);
    bar.add(rightWrap, BorderLayout.EAST);
  }

  private static final class Logo extends JComponent {
    Station station;

    Logo(Station s) { station = s; }

    @Override protected void paintComponent(Graphics g) {
      if (station == null) return;
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      paintLogo(g2, station, 0, 0, getWidth(), getHeight(), 10);
      g2.dispose();
    }
  }

  /** mpv IPC → EDT; ignores a stale instance. */
  private final class Listener implements EmbeddedMpv.Listener {
    volatile EmbeddedMpv owner;

    private boolean stale() { return owner != null && owner != mpv; }

    @Override public void onProperty(String name, Object value) {
      SwingUtilities.invokeLater(() -> {
        if (stale() || playing == null) return;
        switch (name) {
          case "pause" -> {
            paused = Boolean.TRUE.equals(value);
            refreshBar();
            if (root != null) root.repaint();
          }
          case "paused-for-cache" -> {
            buffering = Boolean.TRUE.equals(value);
            refreshBar();
          }
          case "metadata/by-key/icy-title" -> {
            String t = value instanceof String v ? v.trim() : null;
            if (t != null && !t.isEmpty()) {
              nowTitle = t;
              refreshBar();
            }
          }
          case "media-title" -> {
            // Streams that send ICY metadata put "Artist - Song" here; others show their URL or file name.
            String t = value instanceof String s ? s.trim() : null;
            if (nowTitle != null && t != null && !t.equals(nowTitle) && (t.startsWith("http") || t.matches("[\\w.-]+\\?.*"))) break;
            nowTitle = t == null || t.isEmpty() || t.startsWith("http") || t.equals(playing.name())
                || t.matches("(?i).*\\.(m3u8?|pls|aac|mp3|ogg|opus)(\\?.*)?$") || t.matches("[\\w.-]+\\?.*") ? null : t;
            refreshBar();
          }
          default -> { }
        }
      });
    }

    @Override public void onEvent(String event, Map<String, Object> message) {
      String reason = Json.str(message, "reason");
      SwingUtilities.invokeLater(() -> {
        if (stale() || playing == null) return;
        if ("file-loaded".equals(event) || "playback-restart".equals(event)) {
          buffering = false;
          error = null;
          refreshBar();
        } else if ("end-file".equals(event) && ("error".equals(reason) || "eof".equals(reason))) {
          buffering = false;
          error = I18n.t("This station isn't answering right now");
          refreshBar();
        }
      });
    }

    @Override public void onExit(int code, boolean requested, String logTail) {
      SwingUtilities.invokeLater(() -> {
        if (stale() || requested) return;
        mpv = null;
        if (playing != null) {
          error = I18n.t("Radio playback stopped");
          refreshBar();
        }
      });
    }
  }
}
