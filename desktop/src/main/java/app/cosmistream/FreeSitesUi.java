package app.cosmistream;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * The "Documentaries" (IHavenoTV) and "Cartoons" (SuperCartoons) pages: topic / series chips, a thumbnail grid
 * that pages in with a "Load more" tile, search, series folders, and playback in the embedded player
 * (YouTube-hosted documentaries go through the YouTube page's player).
 */
final class FreeSitesUi {
  enum Kind { DOCUMENTARIES, CARTOONS }

  private final CosmiStream app;
  private final Kind kind;
  private final ExecutorService io;

  /** One screen: a chip ("tab"), a folder (series / character) or a search. */
  private record View(String kind, String url, String label) {}

  private final Deque<View> back = new ArrayDeque<>();
  private View current;
  private int gen;
  private JPanel root;
  private JPanel header;
  private JPanel body;
  private JLabel status;
  private List<FreeSites.Section> chips;
  private boolean chipsLoading;

  /** Items on screen and the page that comes after them (for "Load more"). */
  private final List<FreeSites.Item> shown = new ArrayList<>();
  private String nextUrl;
  private Theme.WrapGrid grid;

  FreeSitesUi(CosmiStream app, Kind kind) {
    this.app = app;
    this.kind = kind;
    this.io = Executors.newFixedThreadPool(3, r -> {
      Thread t = new Thread(r, kind == Kind.DOCUMENTARIES ? "cosmistream-docs" : "cosmistream-cartoons");
      t.setDaemon(true);
      return t;
    });
    current = new View("tab", CATALOG_SERIES, docs() ? "Popular series" : "Animated series");
  }

  private boolean docs() { return kind == Kind.DOCUMENTARIES; }

  // =========================================================================================================
  // Page shell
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
    // Nothing is fetched until the page is first shown (pages are rebuilt on theme / language changes too).
    JPanel r = root;
    r.addHierarchyListener(e -> {
      if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && r.isShowing() && r == root
          && body.getComponentCount() == 0) {
        render();
        loadChips();
      }
    });
    buildHeader();
    return root;
  }

  private void go(View v) {
    if (current != null) back.push(current);
    if (back.size() > 30) back.removeLast();
    current = v;
    render();
  }

  private void goTab(View v) {
    back.clear();
    current = v;
    render();
  }

  private void goBack() {
    if (back.isEmpty()) return;
    current = back.pop();
    render();
  }

  private void render() {
    if (root == null) return;
    gen++;
    buildHeader();
    View v = current;
    switch (v.kind()) {
      case "search" -> showSearch(v.url());
      case "characters" -> showCharacters();
      // A documentary tab's first page leads with the series its episodes belong to (each opens to its episodes).
      default -> {
        if (v.url().startsWith("catalog:")) showCatalog(v.url().substring(8));
        else load(() -> docs()
          ? ("tab".equals(v.kind()) ? withSeriesFirst(FreeSites.documentaries(v.url())) : FreeSites.documentaries(v.url()))
          : FreeSites.cartoons(v.url()), "Nothing here yet.");
      }
    }
  }

  /**
   * Catalog (IMDb) titles first. Documentaries stop there (IHavenoTV is a source on their Details pages);
   * Cartoons also keep SuperCartoons' own listings: its newest cartoons, its series and its characters.
   */
  private void loadChips() {
    if (chips != null || chipsLoading) return;
    chips = catalogChips();
    if (docs()) return;
    chipsLoading = true;
    io.execute(() -> {
      List<FreeSites.Section> list = new ArrayList<>(catalogChips());
      list.add(new FreeSites.Section("Newest", FreeSites.CARTOONS_BASE + "/", null, null));
      try {
        list.addAll(FreeSites.cartoonSeries());
      } catch (IOException ignored) {
        // the catalog chips and Newest still work
      }
      list.add(new FreeSites.Section("Characters", "characters:", null, null));
      SwingUtilities.invokeLater(() -> {
        chipsLoading = false;
        chips = list;
        if (root != null) buildHeader();
      });
    });
  }

  private void buildHeader() {
    header.removeAll();
    JPanel top = new JPanel(new BorderLayout(14, 0));
    top.setOpaque(false);
    top.setAlignmentX(Component.LEFT_ALIGNMENT);
    JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
    left.setOpaque(false);
    if (!back.isEmpty()) {
      Theme.CircleIconButton b = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, I18n.t("Back"), 42);
      b.addActionListener(e -> goBack());
      left.add(b);
    }
    left.add(docs()
        ? app.pageTitle(I18n.t("Documentaries"), I18n.t("Documentary series & films · every source, IHavenoTV included"))
        : app.pageTitle(I18n.t("Cartoons"), I18n.t("Animated series & films · every source, SuperCartoons included")));
    top.add(left, BorderLayout.WEST);

    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    right.setOpaque(false);
    JTextField q = CosmiStream.placeholderField("search".equals(current.kind()) ? current.url() : "");
    Theme.RoundedPanel pill = app.searchPill(q, I18n.t(docs() ? "Search documentaries" : "Search cartoons"), 380, 44, Theme.SURFACE);
    q.addActionListener(e -> {
      String text = q.getText().trim();
      if (text.isEmpty()) return;
      go(new View("search", text, text));
    });
    right.add(pill);
    top.add(right, BorderLayout.EAST);
    top.setMaximumSize(new Dimension(Integer.MAX_VALUE, top.getPreferredSize().height));
    header.add(top);
    header.add(Box.createVerticalStrut(16));

    JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    tabs.setOpaque(false);
    List<FreeSites.Section> list = chips != null ? chips : catalogChips();
    String activeUrl = "tab".equals(current.kind()) ? current.url() : "characters".equals(current.kind()) ? "characters:" : null;
    for (FreeSites.Section s : list) {
      Theme.ChipButton c = new Theme.ChipButton(I18n.t(s.label()), s.url().equals(activeUrl));
      if (s.url().equals("characters:")) c.addActionListener(e -> goTab(new View("characters", "characters:", "Characters")));
      else c.addActionListener(e -> goTab(new View("tab", s.url(), s.label())));
      tabs.add(c);
    }
    JScrollPane chipScroll = Theme.modernScroll(tabs, true);
    chipScroll.setBorder(BorderFactory.createEmptyBorder());
    chipScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
    chipScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
    int chipH = tabs.getPreferredSize().height + Theme.s(10);
    chipScroll.setPreferredSize(new Dimension(10, chipH));
    chipScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, chipH));
    header.add(chipScroll);

    JPanel crumbs = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    crumbs.setOpaque(false);
    crumbs.setAlignmentX(Component.LEFT_ALIGNMENT);
    String where = switch (current.kind()) {
      case "search" -> I18n.t("Search") + ": “" + current.label() + "”";
      case "folder" -> current.label();
      default -> null;
    };
    if (where != null) {
      JLabel w = new JLabel(Theme.plain(where));
      w.setFont(Theme.font(Font.BOLD, 17f));
      w.setForeground(Theme.TEXT);
      crumbs.add(w);
    }
    status = new JLabel(" ");
    status.setFont(Theme.font(Font.PLAIN, 13f));
    status.setForeground(Theme.TEXT_MUTED);
    status.setBorder(Theme.pad(0, where == null ? 0 : 14, 0, 0));
    crumbs.add(status);
    crumbs.setMaximumSize(new Dimension(Integer.MAX_VALUE, crumbs.getPreferredSize().height));
    header.add(Box.createVerticalStrut(8));
    header.add(crumbs);
    header.revalidate();
    header.repaint();
  }

  private void setStatus(String s) {
    if (status != null) status.setText(s == null || s.isEmpty() ? " " : s);
  }

  private void setBody(JComponent c) {
    body.removeAll();
    body.add(c, BorderLayout.CENTER);
    body.revalidate();
    body.repaint();
  }

  private JComponent message(String text) {
    JPanel p = new JPanel(new BorderLayout());
    p.setOpaque(false);
    p.setBorder(Theme.pad(24, 6, 0, 0));
    p.add(YouTubeUi.textArea(text, 14f, Theme.TEXT_MUTED), BorderLayout.NORTH);
    return p;
  }

  private interface Work<T> { T run() throws IOException; }

  /** Runs {@code work} off the EDT; {@code ok} / {@code err} run on the EDT only if the screen is still current. */
  private <T> void async(Work<T> work, Consumer<T> ok, Consumer<String> err) {
    int token = gen;
    io.execute(() -> {
      T r = null;
      String e = null;
      try {
        r = work.run();
      } catch (IOException | RuntimeException ex) {
        e = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
      }
      T result = r;
      String error = e;
      SwingUtilities.invokeLater(() -> {
        if (token != gen) return;
        if (error != null) err.accept(error);
        else ok.accept(result);
      });
    });
  }

  // =========================================================================================================
  // Screens
  // =========================================================================================================

  private void load(Work<FreeSites.Page> work, String empty) {
    shown.clear();
    nextUrl = null;
    setBody(message(I18n.t("Loading…")));
    async(work, page -> {
      if (page.items().isEmpty()) {
        setBody(message(I18n.t(empty)));
        return;
      }
      grid = new Theme.WrapGrid(docs() ? 280 : 250, docs() ? 236 : 248, 20);
      grid.setBorder(Theme.pad(6, 0, 40, 4));
      append(page);
      setBody(Theme.modernScroll(grid, false));
    }, e -> setBody(message(I18n.t("Couldn't load this page:") + " " + e)));
  }

  private void append(FreeSites.Page page) {
    if (grid.getComponentCount() > 0 && grid.getComponent(grid.getComponentCount() - 1) instanceof LoadMore lm) grid.remove(lm);
    for (FreeSites.Item it : page.items()) {
      shown.add(it);
      grid.add(card(it));
    }
    nextUrl = page.nextUrl();
    if (nextUrl != null) grid.add(new LoadMore());
    grid.revalidate();
    grid.repaint();
  }

  private void loadMore(LoadMore tile) {
    String url = nextUrl;
    if (url == null || tile.busy) return;
    tile.busy = true;
    tile.repaint();
    async(() -> docs() ? FreeSites.documentaries(url) : FreeSites.cartoons(url), this::append, e -> {
      tile.busy = false;
      tile.repaint();
      setStatus(I18n.t("Couldn't load more:") + " " + e);
    });
  }

  private void showCharacters() {
    setBody(message(I18n.t("Loading…")));
    async(FreeSites::cartoonCharacters, list -> {
      Theme.WrapGrid g = new Theme.WrapGrid(200, 64, 12);
      g.setBorder(Theme.pad(6, 0, 40, 4));
      for (FreeSites.Section s : list) {
        Theme.PillButton b = new Theme.PillButton(s.label() + (s.note() == null ? "" : "  ·  " + s.note()), Theme.PillButton.Style.SUBTLE);
        b.addActionListener(e -> go(new View("folder", s.url(), s.label())));
        g.add(b);
      }
      setBody(Theme.modernScroll(g, false));
    }, e -> setBody(message(I18n.t("Couldn't load this page:") + " " + e)));
  }

  // =========================================================================================================
  // Catalog titles (IMDb / Cinemeta): documentaries and animation "everywhere", not only on the site
  // =========================================================================================================

  static final String CATALOG_SERIES = "catalog:series";
  static final String CATALOG_MOVIES = "catalog:movie";
  private static final Map<String, List<MediaCatalog.MediaCard>> CATALOG_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

  private List<FreeSites.Section> catalogChips() {
    return List.of(
        new FreeSites.Section(docs() ? "Popular series" : "Animated series", CATALOG_SERIES, null, null),
        new FreeSites.Section(docs() ? "Popular films" : "Animated films", CATALOG_MOVIES, null, null));
  }

  private String genre() { return docs() ? "Documentary" : "Animation"; }

  /** Cartoons leave out animated documentaries (Prehistoric Planet), which are under Documentaries. */
  private boolean fits(MediaCatalog.MediaCard c) {
    // Filmed stage productions (Great Performances, NT Live…) are Theater, whatever IMDb's genre says.
    if (TheaterUi.isStageProduction(c.title())) return false;
    List<String> g = MediaCatalog.GENRES.getOrDefault(c.id(), List.of());
    boolean has = g.stream().anyMatch(x -> x.equalsIgnoreCase(genre()))
        || (c.genre() != null && c.genre().equalsIgnoreCase(genre()));
    if (!docs() && g.stream().anyMatch(x -> x.equalsIgnoreCase("Documentary"))) return false;
    return has;
  }

  /** Cinemeta's most popular series / films of the genre (opens the normal Details page with every source). */
  List<MediaCatalog.MediaCard> catalogTitles(String type) throws IOException {
    String key = genre() + "|" + type;
    List<MediaCatalog.MediaCard> cached = CATALOG_CACHE.get(key);
    if (cached != null) return cached;
    List<MediaCatalog.MediaCard> out = new ArrayList<>();
    for (MediaCatalog.MediaCard c : Cinemeta.genreCatalog(type, genre())) {
      if ((docs() && !TheaterUi.isStageProduction(c.title())) || fits(c)) {
        MediaCatalog.KNOWN.putIfAbsent(c.id(), c);
        out.add(c);
      }
    }
    if (!out.isEmpty()) CATALOG_CACHE.put(key, List.copyOf(out));
    return out;
  }

  private void showCatalog(String type) {
    setBody(message(I18n.t("Loading…")));
    async(() -> catalogTitles(type), list -> {
      if (list.isEmpty()) {
        setBody(message(I18n.t("Nothing here yet.")));
        return;
      }
      setBody(Theme.modernScroll(posterGrid(list), false));
    }, e -> setBody(message(I18n.t("Couldn't load this page:") + " " + e)));
  }

  private final Map<String, List<MediaCatalog.MediaCard>> searchTitlesCache = java.util.Collections.synchronizedMap(
      new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, List<MediaCatalog.MediaCard>> e) { return size() > 20; }
      });

  /**
   * Series and films of this page's genre matching {@code q} (Cinemeta search; its answers carry no genres, so
   * the top hits' metadata is read in parallel to filter them). Blocking.
   */
  List<MediaCatalog.MediaCard> catalogSearch(String q) {
    String key = q.trim().toLowerCase(java.util.Locale.ROOT);
    List<MediaCatalog.MediaCard> cached = searchTitlesCache.get(key);
    if (cached != null) return cached;
    List<MediaCatalog.MediaCard> titles = new ArrayList<>();
    java.util.Set<String> seen = new java.util.HashSet<>();
    ExecutorService pool = Executors.newFixedThreadPool(8, r -> {
      Thread t = new Thread(r, "cosmistream-genre-search");
      t.setDaemon(true);
      return t;
    });
    try {
      List<java.util.concurrent.Future<MediaCatalog.MediaCard>> fs = new ArrayList<>();
      for (String type : List.of("series", "movie")) {
        List<MediaCatalog.MediaCard> hits;
        try {
          hits = Cinemeta.catalog(type, q);
        } catch (IOException e) {
          continue;
        }
        int n = 0;
        for (MediaCatalog.MediaCard c : hits) {
          if (c.id() == null || !c.id().matches("tt\\d+") || !seen.add(c.id()) || n++ >= 15) continue;
          fs.add(pool.submit(() -> {
            if (!MediaCatalog.GENRES.containsKey(c.id()) && !MediaCatalog.META.containsKey(c.id())) {
              try {
                MediaCatalog.META.put(c.id(), Cinemeta.meta(type, c.id()));
              } catch (IOException ignored) {
                return null;
              }
            }
            return fits(c) ? c : null;
          }));
        }
      }
      for (java.util.concurrent.Future<MediaCatalog.MediaCard> f : fs) {
        try {
          MediaCatalog.MediaCard c = f.get(20, java.util.concurrent.TimeUnit.SECONDS);
          if (c != null) {
            MediaCatalog.KNOWN.putIfAbsent(c.id(), c);
            titles.add(c);
          }
        } catch (Exception ignored) {
        }
      }
    } finally {
      pool.shutdownNow();
    }
    if (!titles.isEmpty()) searchTitlesCache.put(key, List.copyOf(titles));
    return titles;
  }

  /** Search on this page: matching series & films of the genre; for Cartoons, then SuperCartoons' own results. */
  private void showSearch(String q) {
    setBody(message(I18n.t("Searching…")));
    async(() -> {
      List<MediaCatalog.MediaCard> titles = catalogSearch(q);
      FreeSites.Page site = new FreeSites.Page(List.of(), null);
      if (!docs()) {
        try {
          site = FreeSites.searchCartoons(q);
        } catch (IOException ignored) {
        }
      }
      return new Object[]{titles, site};
    }, r -> {
      @SuppressWarnings("unchecked") List<MediaCatalog.MediaCard> titles = (List<MediaCatalog.MediaCard>) r[0];
      FreeSites.Page site = (FreeSites.Page) r[1];
      if (titles.isEmpty() && site.items().isEmpty()) {
        setBody(message(I18n.t("Nothing found for") + " “" + q + "”."));
        return;
      }
      if (site.items().isEmpty()) {
        setBody(Theme.modernScroll(posterGrid(titles), false));
        return;
      }
      Theme.ScrollColumn col = new Theme.ScrollColumn();
      col.setBorder(Theme.pad(0, 0, 40, 0));
      List<Theme.WrapGrid> grids = new ArrayList<>();
      if (!titles.isEmpty()) {
        col.add(heading(I18n.t("Animated series & films") + "  ·  " + titles.size()));
        Theme.WrapGrid g = posterGrid(titles);
        g.setAlignmentX(Component.LEFT_ALIGNMENT);
        col.add(g);
        grids.add(g);
      }
      col.add(heading("SuperCartoons  ·  " + site.items().size()));
      Theme.WrapGrid g = new Theme.WrapGrid(250, 248, 20);
      g.setBorder(Theme.pad(0, 0, 20, 4));
      g.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (FreeSites.Item it : site.items()) g.add(card(it));
      col.add(g);
      grids.add(g);
      col.addComponentListener(new java.awt.event.ComponentAdapter() {
        @Override public void componentResized(java.awt.event.ComponentEvent e) {
          for (Theme.WrapGrid x : grids) x.revalidate();
        }
      });
      setBody(Theme.modernScroll(col, false));
    }, e -> setBody(message(I18n.t("Couldn't load this page:") + " " + e)));
  }

  private Theme.WrapGrid posterGrid(List<MediaCatalog.MediaCard> titles) {
    Theme.WrapGrid g = new Theme.WrapGrid(168, 304, 18);
    g.setBorder(Theme.pad(6, 0, 40, 4));
    for (MediaCatalog.MediaCard c : titles) g.add(app.posterCard(c));
    return g;
  }

  private static JComponent heading(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.BOLD, 18f));
    l.setForeground(Theme.TEXT);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(12, 2, 10, 0));
    return l;
  }

  /** Home: a poster strip of the genre's popular series (filled in when Cinemeta answers; hidden if it doesn't). */
  JComponent homeCatalogRow() {
    JPanel wrap = new JPanel(new BorderLayout()) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    wrap.setOpaque(false);
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrap.setVisible(false);
    io.execute(() -> {
      List<MediaCatalog.MediaCard> list;
      try {
        list = catalogTitles("series");
      } catch (IOException | RuntimeException e) {
        list = List.of();
      }
      List<MediaCatalog.MediaCard> result = list;
      SwingUtilities.invokeLater(() -> {
        if (result.isEmpty()) return;
        wrap.add(app.rowHeader(I18n.t(docs() ? "Popular documentary series" : "Popular animated series"),
            () -> { goTab(new View("tab", CATALOG_SERIES, docs() ? "Popular series" : "Animated series"));
                    app.navigateTo(docs() ? "Documentaries" : "Cartoons"); }), BorderLayout.NORTH);
        wrap.add(app.posterStrip(result), BorderLayout.CENTER);
        wrap.setVisible(true);
        if (wrap.getParent() instanceof JComponent p) {
          p.revalidate();
          p.repaint();
        }
      });
    });
    return wrap;
  }

  // =========================================================================================================
  // Playback
  // =========================================================================================================

  /**
   * Opens a title like a film or series: the Details page with its full sources panel (Torrentio and the other
   * Stremio add-ons, torrent search, Kodi / CloudStream plugins…) plus a "Play on <site>" row. A title found on IMDb
   * opens as that film or that series episode; anything else gets a Details page built from the site's own info.
   */
  private void open(FreeSites.Item it) {
    if (it.folder()) {
      go(new View("folder", it.url(), it.title()));
      app.navigateTo(docs() ? "Documentaries" : "Cartoons");
      return;
    }
    app.toast(I18n.t("Opening") + " “" + it.title() + "”…", null, null);
    io.execute(() -> {
      FreeSites.ImdbMatch m = null;
      Cinemeta.Meta meta = null;
      try {
        m = FreeSites.matchImdb(it);
        if (m != null) meta = Cinemeta.meta(m.type(), m.imdbId());
      } catch (IOException | RuntimeException ignored) {
        m = null;
      }
      FreeSites.ImdbMatch match = meta == null ? null : m;
      Cinemeta.Meta md = meta;
      SwingUtilities.invokeLater(() -> app.openFreeSiteDetails(this, docs(), it, match, md));
    });
  }

  /** Plays the title with the site's own player (the Details page's "Play on <site>" row). */
  void playOnSite(FreeSites.Item it) { playOnSite(it, null); }

  /** As above, with the Details page's playback context (Continue watching, resume); null makes one for the title. */
  void playOnSite(FreeSites.Item it, PlayerOverlay.Context context) {
    PlayerOverlay.Context ctx = context != null ? context : app.freeSiteContext(this, docs(), it);
    String site = docs() ? "IHavenoTV" : "SuperCartoons";
    java.nio.file.Path libFile = app.freeSitesLibraryFile();
    io.execute(() -> FreeSitesLibrary.recordPlay(libFile, kind, it));
    app.toast(I18n.t("Preparing") + " “" + it.title() + "”…", null, null);
    int gen = app.newPlay();
    io.execute(() -> {
      try {
        FreeSites.Playable p = docs() ? FreeSites.resolveDocumentary(it.url()) : FreeSites.resolveCartoon(it.url());
        SwingUtilities.invokeLater(() -> {
          if (!app.stillWanted(gen)) return; // left the page, or picked something else
          String sub = site + (it.subtitle() == null || it.subtitle().isBlank() ? "" : "  ·  " + it.subtitle());
          if (p.youTubeId() != null) {
            app.youtube.play(new YouTube.VideoItem(p.youTubeId(), it.title(), site, null, null, -1, -1, null, false),
                List.of(), -1, false, null, ctx);
          } else {
            app.playInApp(it.title(), sub, p.source(), null, ctx);
          }
        });
      } catch (IOException | RuntimeException ex) {
        String msg = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
        SwingUtilities.invokeLater(() -> {
          if (!app.stillWanted(gen)) return;
          app.leaveFinishedPlayer();
          app.showError(I18n.t("Couldn't play") + " “" + it.title() + "” "
              + I18n.t("on") + " " + site + ":\n" + msg + "\n\n" + I18n.t("Pick another source in the list."));
        });
      }
    });
  }

  /** Records a play of this title from any source of its Details page (Library → Watched). */
  void recordPlay(FreeSites.Item it) {
    java.nio.file.Path libFile = app.freeSitesLibraryFile();
    io.execute(() -> FreeSitesLibrary.recordPlay(libFile, kind, it));
  }

  // =========================================================================================================
  // Cards
  // =========================================================================================================

  /** Cards built for the Library page (the menu then offers removing from history and refreshes the Library). */
  private boolean inLibrary;

  // =========================================================================================================
  // Global search (Discover page)
  // =========================================================================================================

  /** Search results by query (shared by the All strip and the tab), so switching tabs doesn't search again. */
  private final Map<String, FreeSites.Page> searchCache = java.util.Collections.synchronizedMap(
      new java.util.LinkedHashMap<>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, FreeSites.Page> e) { return size() > 20; }
      });

  private void search(String query, Consumer<FreeSites.Page> done) {
    String key = query.trim().toLowerCase(java.util.Locale.ROOT);
    FreeSites.Page cached = searchCache.get(key);
    if (cached != null) {
      done.accept(cached);
      return;
    }
    io.execute(() -> {
      FreeSites.Page p;
      try {
        if (key.isEmpty()) p = docs() ? FreeSites.documentaries(FreeSites.DOCS_BASE + "/latest") : FreeSites.cartoons(FreeSites.CARTOONS_BASE + "/");
        else p = docs() ? FreeSites.searchDocumentaries(query) : FreeSites.searchCartoons(query);
      } catch (IOException | RuntimeException e) {
        p = null;
      }
      FreeSites.Page result = p;
      SwingUtilities.invokeLater(() -> {
        if (result != null) searchCache.put(key, result);
        done.accept(result == null ? new FreeSites.Page(List.of(), null) : result);
      });
    });
  }

  /**
   * The Discover page's "Documentaries" / "Cartoons" tab: this site's search results for {@code query} (its newest
   * titles when the query is empty) as a grid that pages in with "Load more", like this page's own grid.
   */
  JComponent searchGrid(String query) {
    JPanel host = new JPanel(new BorderLayout());
    host.setOpaque(false);
    host.add(message(I18n.t("Searching…")), BorderLayout.NORTH);
    io.execute(() -> {
      List<MediaCatalog.MediaCard> titles;
      if (query == null || query.isBlank()) {
        titles = new ArrayList<>();
        try {
          titles.addAll(catalogTitles("series"));
          titles.addAll(catalogTitles("movie"));
        } catch (IOException | RuntimeException ignored) {
        }
      } else {
        titles = catalogSearch(query);
      }
      List<MediaCatalog.MediaCard> result = titles;
      SwingUtilities.invokeLater(() -> {
        host.removeAll();
        if (result.isEmpty()) {
          host.add(message(I18n.t(docs() ? "No documentaries match" : "No cartoons match") + " “" + query + "”."), BorderLayout.NORTH);
        } else {
          host.add(Theme.modernScroll(posterGrid(result), false), BorderLayout.CENTER);
        }
        host.revalidate();
        host.repaint();
      });
    });
    return host;
  }

  /** Discover "All" results: a poster strip of matching titles of the genre; invisible when there are none. */
  JComponent searchStrip(String query, Runnable seeAll) {
    JPanel strip = new JPanel(new BorderLayout(0, 8)) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    strip.setOpaque(false);
    strip.setAlignmentX(Component.LEFT_ALIGNMENT);
    strip.setVisible(false);
    if (query == null || query.isBlank()) return strip;
    io.execute(() -> {
      List<MediaCatalog.MediaCard> titles = catalogSearch(query);
      SwingUtilities.invokeLater(() -> {
        if (titles.isEmpty()) return;
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        JLabel t = new JLabel(I18n.t(docs() ? "Documentaries" : "Cartoons") + "  ·  " + titles.size());
        t.setFont(Theme.font(Font.BOLD, 17f));
        t.setForeground(Theme.TEXT);
        head.add(t, BorderLayout.WEST);
        JLabel more = new JLabel(I18n.t("See All"));
        more.setFont(Theme.font(Font.BOLD, 13f));
        more.setForeground(Theme.TEXT_MUTED);
        more.setIcon(Theme.icon(Theme.Icon.CHEVRON_RIGHT, 14, null));
        more.setHorizontalTextPosition(javax.swing.SwingConstants.LEFT);
        more.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        more.addMouseListener(new MouseAdapter() {
          @Override public void mouseClicked(MouseEvent e) { seeAll.run(); }
        });
        head.add(more, BorderLayout.EAST);
        strip.add(head, BorderLayout.NORTH);
        strip.add(app.posterStrip(titles), BorderLayout.CENTER);
        strip.setBorder(Theme.pad(10, 0, 8, 0));
        strip.setVisible(true);
        if (strip.getParent() instanceof JComponent jp) {
          jp.revalidate();
          jp.repaint();
        }
      });
    });
    return strip;
  }

  /** First page of the default tab, shared by every Home rebuild for {@link #HOME_TTL_MS}. */
  private volatile FreeSites.Page homePage;
  private volatile long homePageAt;
  private static final long HOME_TTL_MS = 30L * 60 * 1000;
  private static final int HOME_MAX = 22;

  /**
   * Home rows lead with series (each opens to its episodes): for documentaries the series behind the newest
   * episodes, for cartoons the site's series.
   */
  private FreeSites.Page withSeriesFirst(FreeSites.Page p) {
    List<FreeSites.Item> out = new ArrayList<>();
    try {
      if (docs()) {
        java.util.LinkedHashMap<String, String> series = new java.util.LinkedHashMap<>();
        for (FreeSites.Item it : p.items()) {
          if (it.seriesUrl() != null && it.seriesName() != null) series.putIfAbsent(it.seriesUrl(), it.seriesName());
          if (series.size() >= 6) break;
        }
        for (java.util.Map.Entry<String, String> e : series.entrySet()) out.add(FreeSites.seriesFolder(e.getKey(), e.getValue()));
      } else {
        for (FreeSites.Section s : FreeSites.cartoonSeries()) {
          out.add(new FreeSites.Item(s.url(), s.label(), s.note(), s.thumb(), null, null, null, null, true));
        }
      }
    } catch (IOException | RuntimeException ignored) {
      // the row still shows the titles
    }
    out.addAll(p.items());
    return new FreeSites.Page(out, p.nextUrl());
  }

  /**
   * A Home-screen strip: the newest titles of this page (plus "See all"), scrolling sideways like the other
   * Home rows. Loads once in the background and is cached, so rebuilding Home doesn't refetch.
   */
  JComponent homeRow(int sidePad) {
    int cardW = docs() ? 290 : 230;
    int cardH = docs() ? 240 : 236;
    JPanel wrap = new JPanel(new BorderLayout()) {
      @Override public Dimension getPreferredSize() { return new Dimension(Theme.s(800), Theme.s(cardH + 12)); }
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    wrap.setOpaque(false);
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    Runnable fill = () -> {
      FreeSites.Page p = homePage;
      wrap.removeAll();
      if (p == null || p.items().isEmpty()) {
        JLabel l = new JLabel(I18n.t(p == null ? "Loading…" : "Nothing here yet."));
        l.setFont(Theme.font(Font.PLAIN, 14f));
        l.setForeground(Theme.TEXT_MUTED);
        l.setBorder(Theme.pad(0, sidePad, 0, 0));
        wrap.add(l, BorderLayout.NORTH);
      } else {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.setBorder(Theme.pad(0, sidePad, 0, Math.max(0, sidePad - 20)));
        int n = 0;
        for (FreeSites.Item it : p.items()) {
          if (n++ >= HOME_MAX) break;
          JComponent c = card(it);
          c.setPreferredSize(Theme.dim(cardW, cardH));
          JPanel cell = new JPanel(new BorderLayout());
          cell.setOpaque(false);
          cell.setBorder(Theme.pad(0, 0, 0, 20));
          cell.add(c);
          row.add(cell);
        }
        wrap.add(app.horizontalScroller(row, cardH + 12), BorderLayout.CENTER);
      }
      wrap.revalidate();
      wrap.repaint();
    };
    fill.run();
    if (homePage == null || System.currentTimeMillis() - homePageAt > HOME_TTL_MS) {
      String url = docs() ? FreeSites.DOCS_BASE + "/latest" : FreeSites.CARTOONS_BASE + "/";
      io.execute(() -> {
        FreeSites.Page p;
        try {
          p = docs() ? FreeSites.documentaries(url) : FreeSites.cartoons(url);
          p = withSeriesFirst(p);
        } catch (IOException | RuntimeException e) {
          p = new FreeSites.Page(List.of(), null);
        }
        FreeSites.Page result = p;
        SwingUtilities.invokeLater(() -> {
          homePage = result;
          homePageAt = result.items().isEmpty() ? 0 : System.currentTimeMillis();
          fill.run();
        });
      });
    }
    return wrap;
  }

  /**
   * The Library page's "Documentaries" / "Cartoons" view: saved titles, then played ones (newest first).
   * Clicks play through this page's resolver; series folders open on this page.
   */
  /** This page's Library entries as a bare (non-scrolling) grid, or null when there are none. */
  Theme.WrapGrid libraryCards() {
    List<FreeSitesLibrary.Entry> entries = FreeSitesLibrary.of(app.freeSitesLibraryFile(), kind);
    if (entries.isEmpty()) return null;
    Theme.WrapGrid g = new Theme.WrapGrid(docs() ? 280 : 250, docs() ? 236 : 248, 20);
    g.setBorder(Theme.pad(6, 0, 20, 4));
    inLibrary = true;
    try {
      for (FreeSitesLibrary.Entry e : entries) {
        FreeSites.Item it = e.item();
        String tag = I18n.t(e.saved() ? "Saved" : "Watched");
        g.add(card(new FreeSites.Item(it.url(), it.title(),
            tag + (it.subtitle() == null || it.subtitle().isBlank() ? "" : "  ·  " + it.subtitle()), it.thumb(), it.duration(),
            it.synopsis(), it.seriesUrl(), it.seriesName(), it.folder()), it));
      }
    } finally {
      inLibrary = false;
    }
    return g;
  }

  JComponent libraryGrid() {
    List<FreeSitesLibrary.Entry> entries = FreeSitesLibrary.of(app.freeSitesLibraryFile(), kind);
    if (entries.isEmpty()) {
      return message(I18n.t(docs()
          ? "No documentaries yet. Play one or right-click → Add to Library on the Documentaries page."
          : "No cartoons yet. Play one or right-click → Add to Library on the Cartoons page."));
    }
    Theme.WrapGrid g = new Theme.WrapGrid(docs() ? 280 : 250, docs() ? 236 : 248, 20);
    g.setBorder(Theme.pad(6, 0, 40, 4));
    inLibrary = true;
    try {
      for (FreeSitesLibrary.Entry e : entries) {
        FreeSites.Item it = e.item();
        String tag = I18n.t(e.saved() ? "Saved" : "Watched");
        FreeSites.Item shownItem = new FreeSites.Item(it.url(), it.title(),
            tag + (it.subtitle() == null || it.subtitle().isBlank() ? "" : "  ·  " + it.subtitle()), it.thumb(), it.duration(),
            it.synopsis(), it.seriesUrl(), it.seriesName(), it.folder());
        g.add(card(shownItem, it));
      }
    } finally {
      inLibrary = false;
    }
    return Theme.modernScroll(g, false);
  }

  private JComponent card(FreeSites.Item it) { return card(it, it); }

  /** {@code shownItem} is what the card paints; {@code it} is what is played / saved. */
  private JComponent card(FreeSites.Item shownItem, FreeSites.Item it) {
    final boolean[] hov = {false};
    final boolean inLibrary = this.inLibrary;
    final boolean wide = docs();
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int th = wide ? w * 9 / 16 : w * 3 / 4;
        YouTubeUi.paintThumb(g2, it.thumb(), 0, 0, w, th, 16);
        Shape clip = new RoundRectangle2D.Float(0, 0, w, th, 16, 16);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(clip);
        if (it.thumb() == null) {
          Theme.drawIcon(a, it.folder() ? Theme.Icon.FOLDER : wide ? Theme.Icon.FILM : Theme.Icon.PLAY_CIRCLE,
              w / 2 - 18, th / 2 - 18, 36, Theme.alpha(Theme.TEXT, 90));
        }
        String badge = it.folder() ? I18n.t("Series") : it.duration();
        if (badge != null && !badge.isBlank()) {
          a.setFont(Theme.font(Font.BOLD, 12f));
          FontMetrics fm = a.getFontMetrics();
          int bw = fm.stringWidth(badge) + 12;
          a.setColor(it.folder() ? Theme.alpha(Theme.GOLD, 230) : new Color(0, 0, 0, 190));
          a.fillRoundRect(w - bw - 8, th - 28, bw, 20, 8, 8);
          a.setColor(it.folder() ? Color.BLACK : Color.WHITE);
          a.drawString(badge, w - bw - 2, th - 14);
        }
        if (hov[0]) {
          a.setColor(new Color(255, 255, 255, 22));
          a.fillRect(0, 0, w, th);
        }
        a.dispose();
        if (hov[0] && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.2f));
          g2.draw(new RoundRectangle2D.Float(1.1f, 1.1f, w - 2.2f, th - 2.2f, 15, 15));
        }
        g2.setFont(Theme.font(Font.BOLD, 14.5f));
        FontMetrics tf = g2.getFontMetrics();
        g2.setColor(Theme.TEXT);
        int y = th + 10 + tf.getAscent();
        for (String l : YouTubeUi.wrap(it.title(), tf, w - 4, 2)) {
          g2.drawString(l, 2, y);
          y += tf.getHeight();
        }
        String sub = shownItem.subtitle();
        if (sub != null && !sub.isBlank()) {
          g2.setFont(Theme.font(Font.PLAIN, 12.5f));
          FontMetrics mf = g2.getFontMetrics();
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(CosmiStream.ellipsize(sub, mf, w - 4), 2, y + 2);
        }
        g2.dispose();
      }
    };
    TvPop.attach(c, TvPop.WIDE, false, () -> new java.awt.Rectangle(0, 0, c.getWidth(), wide ? c.getWidth() * 9 / 16 : c.getWidth() * 3 / 4));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(tooltip(it));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isRightMouseButton(e)) {
          JPopupMenu m = new Theme.ContextMenu();
          JMenuItem p = new Theme.MenuItem(I18n.t(it.folder() ? "Open" : "Details & sources"));
          p.addActionListener(x -> open(it));
          m.add(p);
          if (!it.folder()) {
            JMenuItem site = new Theme.MenuItem(I18n.t("Play on") + " " + (docs() ? "IHavenoTV" : "SuperCartoons"));
            site.addActionListener(x -> playOnSite(it));
            m.add(site);
          }
          if (it.seriesUrl() != null) {
            JMenuItem s = new Theme.MenuItem(I18n.t("Open series") + ": " + it.seriesName());
            s.addActionListener(x -> {
              go(new View("folder", it.seriesUrl(), it.seriesName()));
              if (inLibrary) app.navigateTo(docs() ? "Documentaries" : "Cartoons");
            });
            m.add(s);
          }
          java.nio.file.Path libFile = app.freeSitesLibraryFile();
          boolean saved = FreeSitesLibrary.isSaved(libFile, it.url());
          JMenuItem lib = new Theme.MenuItem(I18n.t(saved ? "Remove from Library" : "Add to Library"));
          lib.addActionListener(x -> {
            FreeSitesLibrary.setSaved(libFile, kind, it, !saved);
            app.toast(I18n.t(saved ? "Removed from Library" : "Added to Library") + ": " + it.title(), null, null);
            if (inLibrary) app.refreshLibraryPage();
          });
          m.add(lib);
          if (inLibrary && !saved) {
            JMenuItem rm = new Theme.MenuItem(I18n.t("Remove from history"));
            rm.addActionListener(x -> {
              FreeSitesLibrary.forget(libFile, it.url());
              app.refreshLibraryPage();
            });
            m.add(rm);
          }
          JMenuItem web = new Theme.MenuItem(I18n.t("Open in browser"));
          web.addActionListener(x -> AutoUpdateClient.openUrl(it.url()));
          m.add(web);
          m.show(c, e.getX(), e.getY());
          return;
        }
        if (SwingUtilities.isLeftMouseButton(e)) open(it);
      }
    });
    return c;
  }

  private static String tooltip(FreeSites.Item it) {
    String syn = it.synopsis();
    if (syn == null || syn.isBlank()) return it.title();
    return "<html><b>" + YouTubeUi.esc(it.title()) + "</b><br><div style='width:280px'>" + YouTubeUi.esc(syn) + "</div></html>";
  }

  /** Last grid cell while more pages exist. */
  private final class LoadMore extends JComponent {
    boolean busy;
    /** What a click does; null = load this page's next page. */
    Runnable action;
    private boolean hov;

    LoadMore() {
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hov = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hov = false; repaint(); }
        @Override public void mouseClicked(MouseEvent e) {
          if (action != null) action.run();
          else loadMore(LoadMore.this);
        }
      });
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int th = docs() ? w * 9 / 16 : w * 3 / 4;
      g2.setColor(Theme.alpha(Theme.TEXT, hov ? 34 : 18));
      g2.fillRoundRect(0, 0, w, th, 16, 16);
      if (hov) {
        g2.setColor(Theme.GOLD);
        g2.setStroke(new BasicStroke(2.2f));
        g2.draw(new RoundRectangle2D.Float(1.1f, 1.1f, w - 2.2f, th - 2.2f, 15, 15));
      }
      String label = I18n.t(busy ? "Loading…" : "Load more");
      g2.setFont(Theme.font(Font.BOLD, 15f));
      FontMetrics fm = g2.getFontMetrics();
      g2.setColor(Theme.TEXT);
      int iw = Theme.s(22);
      int tw = fm.stringWidth(label);
      int x = (w - iw - 8 - tw) / 2;
      Theme.drawIcon(g2, busy ? Theme.Icon.REPLAY : Theme.Icon.PLUS, x, th / 2 - iw / 2, iw, Theme.TEXT);
      g2.drawString(label, x + iw + 8, th / 2 + fm.getAscent() / 2 - 2);
      g2.dispose();
    }
  }
}
