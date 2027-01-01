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
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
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
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * The "Theater" page: full recordings of stage plays, musicals, opera and ballet from YouTube, Dailymotion and
 * Odysee (topic chips run curated searches; the search box runs the user's own), at least 30 minutes long so
 * trailers and clips stay out. Also hosts the shared web-video card and the Discover page's "Videos" results.
 */
final class TheaterUi {
  private final CosmiStream app;
  private final ExecutorService io = Executors.newFixedThreadPool(2, r -> {
    Thread t = new Thread(r, "cosmistream-theater");
    t.setDaemon(true);
    return t;
  });

  /** Chip label → search text. */
  static final String[][] TOPICS = {
      {"Stage plays", "full stage play performance"},
      {"Shakespeare", "shakespeare full play performance"},
      {"Musicals", "full musical stage recording"},
      {"Opera", "full opera performance"},
      {"Ballet", "full ballet performance"},
      {"Comedy", "full comedy play stage"},
      {"Türk tiyatrosu", "tiyatro oyunu tamamı"},
      {"Devlet Tiyatroları", "devlet tiyatrosu oyunu"},
      {"Şehir Tiyatroları", "ibb şehir tiyatroları oyun"},
      {"Kids' theater", "children's theatre full play"},
  };
  private static final List<String> SITES = List.of("YouTube", "Dailymotion", "Odysee", "OK.ru");

  /**
   * Filmed stage productions on IMDb / Cinemeta, by the series that release them: label, the searches that list
   * them, and the title markers that identify them ("^" = the title starts with it, otherwise it appears in it).
   * Opening one is a normal Details page (Torrentio, plugins, torrents, video sites…).
   */
  static final String[][][] BRANDS = {
      {{"National Theatre Live"}, {"National Theatre Live", "NT Live"}, {"^National Theatre Live", "^NT Live"}},
      {{"Met Opera"}, {"MET Opera", "Metropolitan Opera"}, {"^MET Opera", "^The Metropolitan Opera", "^Metropolitan Opera"}},
      {{"Royal Opera & Ballet"}, {"Royal Opera House", "Royal Ballet", "Royal Ballet and Opera"}, {"^Royal Opera House", "^Royal Ballet"}},
      {{"Bolshoi Ballet"}, {"Bolshoi Ballet"}, {"^Bolshoi Ballet"}},
      {{"Paris Opera"}, {"Opera de Paris", "Paris Opera Ballet"}, {"^Opera de Paris", "^Opéra de Paris", "^Paris Opera"}},
      {{"Glyndebourne"}, {"Glyndebourne"}, {"^Glyndebourne:"}},
      {{"English National Ballet & Opera"}, {"English National Ballet", "English National Opera"},
          {"^English National Opera", "from English National Ballet"}},
      {{"Shakespeare on stage"}, {"Stratford Festival", "Shakespeare's Globe", "Globe on Screen", "RSC Live", "Royal Shakespeare Company"},
          {"^Stratford Festival:", "^Shakespeare's Globe", "^Globe on Screen", "^RSC Live", "^Royal Shakespeare Company"}},
      {{"Matthew Bourne"}, {"Matthew Bourne"}, {"^Matthew Bourne's"}},
      {{"Great Performances & Lincoln Center"}, {"Great Performances", "Live from Lincoln Center"},
          {"^Great Performances", "Live from Lincoln Center"}},
  };
  /** Chip value for every brand together. */
  static final int ALL_BRANDS = -1;
  /** Chip value for the uploads topics / a search (not a brand). */
  static final int NO_BRAND = -2;
  /** Chip value for films of plays. */
  static final int PLAY_FILMS = -3;

  private static final Map<Integer, List<MediaCatalog.MediaCard>> STAGE_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

  private static String norm(String s) {
    return java.text.Normalizer.normalize(s == null ? "" : s.toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "").replace("’", "'").replaceAll("\\s+", " ").trim();
  }

  /** The brand a catalog title belongs to, or -1. */
  static int brandOf(String title) {
    String t = norm(title);
    for (int b = 0; b < BRANDS.length; b++) {
      for (String m : BRANDS[b][2]) {
        boolean start = m.startsWith("^");
        String k = norm(start ? m.substring(1) : m);
        if (start ? t.startsWith(k) : t.contains(k)) return b;
      }
    }
    return -1;
  }

  static boolean isStageProduction(String title) { return brandOf(title) >= 0; }

  /**
   * Well-known plays, for recognising films of them ("The Tragedy of Macbeth", "Uncle Vanya", "Fences" left out:
   * titles that are also everyday words would catch unrelated films).
   */
  static final List<String> PLAYS = List.of(
      // Shakespeare
      "Hamlet", "Macbeth", "Othello", "King Lear", "Romeo and Juliet", "Julius Caesar", "The Tempest", "Richard III",
      "Richard II", "Henry V", "Henry IV", "Henry VIII", "Much Ado About Nothing", "A Midsummer Night's Dream",
      "Twelfth Night", "As You Like It", "The Merchant of Venice", "The Taming of the Shrew", "Coriolanus",
      "Antony and Cleopatra", "Titus Andronicus", "Titus", "Measure for Measure", "The Merry Wives of Windsor",
      "The Winter's Tale", "Cymbeline", "Love's Labour's Lost", "The Two Gentlemen of Verona", "Timon of Athens",
      "Troilus and Cressida", "All's Well That Ends Well", "The Comedy of Errors", "Pericles", "Chimes at Midnight",
      // Chekhov, Ibsen, Strindberg
      "Uncle Vanya", "Vanya on 42nd Street", "The Seagull", "Three Sisters", "The Cherry Orchard", "A Doll's House",
      "Hedda Gabler", "An Enemy of the People", "Peer Gynt", "The Wild Duck", "Miss Julie",
      // English / Irish
      "The Importance of Being Earnest", "An Ideal Husband", "Lady Windermere's Fan", "Pygmalion", "Major Barbara",
      "Saint Joan", "Doctor Faustus", "The Duchess of Malfi", "Waiting for Godot", "Look Back in Anger",
      "The Birthday Party", "Betrayal", "Equus", "Amadeus", "Art", "The History Boys", "The Lehman Trilogy",
      // American
      "Death of a Salesman", "The Crucible", "All My Sons", "A View from the Bridge", "A Streetcar Named Desire",
      "Cat on a Hot Tin Roof", "The Glass Menagerie", "Suddenly, Last Summer", "Long Day's Journey into Night",
      "Who's Afraid of Virginia Woolf?", "A Raisin in the Sun", "Ma Rainey's Black Bottom", "The Piano Lesson",
      "Glengarry Glen Ross", "Angels in America", "Doubt", "August: Osage County", "The Normal Heart", "Proof",
      // classical & European
      "Oedipus Rex", "Antigone", "Medea", "Electra", "The Oresteia", "Lysistrata", "Cyrano de Bergerac", "Tartuffe",
      "The Misanthrope", "The Miser", "Faust", "Woyzeck", "The Threepenny Opera", "Mother Courage",
      "Six Characters in Search of an Author", "The Visit", "Rhinoceros", "No Exit");

  private static final java.util.Set<String> PLAY_KEYS = new java.util.HashSet<>();
  static {
    for (String p : PLAYS) PLAY_KEYS.add(playKey(p));
  }

  /** "William Shakespeare's Romeo + Juliet" / "The Tragedy of Macbeth" → "romeo and juliet" / "macbeth". */
  private static String playKey(String title) {
    String t = norm(title).replace("+", " and ").replace("&", " and ");
    t = t.replaceAll("^(william shakespeare's|shakespeare's|the tragedy of|the tragedie of|the life and death of|"
        + "the life of|the history of|the famous history of|the comedy of)\\s+(?!errors)", "");
    t = t.replaceAll("\\s*\\((19|20)\\d{2}\\)\\s*$", "");
    return t.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
  }

  /** A film / TV version of a well-known play (by its title), e.g. The Tragedy of Macbeth (2021). */
  static boolean isPlayAdaptation(String title) {
    if (title == null) return false;
    return PLAY_KEYS.contains(playKey(title));
  }

  /** Stage production or film of a play: what Theater lists from the Library and from "Plays on film". */
  static boolean isTheater(String title) { return isStageProduction(title) || isPlayAdaptation(title); }

  private static volatile List<MediaCatalog.MediaCard> playFilmsCache;

  /** Films of the plays above (Cinemeta, exact play titles only), highest rated first. Blocking, cached. */
  static List<MediaCatalog.MediaCard> playFilms() {
    List<MediaCatalog.MediaCard> cached = playFilmsCache;
    if (cached != null) return cached;
    ExecutorService pool = Executors.newFixedThreadPool(8, r -> {
      Thread t = new Thread(r, "theater-plays");
      t.setDaemon(true);
      return t;
    });
    List<MediaCatalog.MediaCard> out = new ArrayList<>();
    try {
      List<java.util.concurrent.Future<List<MediaCatalog.MediaCard>>> fs = new ArrayList<>();
      for (String play : PLAYS) {
        fs.add(pool.submit(() -> {
          List<MediaCatalog.MediaCard> l = new ArrayList<>();
          for (MediaCatalog.MediaCard c : Cinemeta.catalog("movie", play)) {
            if (c.id() != null && c.id().matches("tt\\d+") && isPlayAdaptation(c.title())
                && playKey(c.title()).equals(playKey(play))) l.add(c);
            if (l.size() >= 5) break; // Cinemeta lists the best-known versions first
          }
          return l;
        }));
      }
      java.util.Set<String> seen = new java.util.HashSet<>();
      for (java.util.concurrent.Future<List<MediaCatalog.MediaCard>> f : fs) {
        try {
          for (MediaCatalog.MediaCard c : f.get(40, java.util.concurrent.TimeUnit.SECONDS)) {
            if (seen.add(c.id())) {
              MediaCatalog.KNOWN.putIfAbsent(c.id(), c);
              out.add(c);
            }
          }
        } catch (Exception ignored) {
        }
      }
    } finally {
      pool.shutdownNow();
    }
    // Plays in the list's order (Shakespeare first), each with its best-known versions.
    if (!out.isEmpty()) playFilmsCache = List.copyOf(out);
    return out;
  }

  private static double rating(MediaCatalog.MediaCard c) {
    try {
      return Double.parseDouble(c.rating());
    } catch (RuntimeException e) {
      return 0;
    }
  }

  private static final Map<String, java.util.Optional<MediaCatalog.MediaCard>> UPLOAD_MATCH = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * The IMDb title an upload is ("Great Performances — Macbeth (2010)" → Macbeth (2010)): each part of the title
   * between separators, minus brand / noise words, matched exactly on Cinemeta (year ±1 when the title has one).
   * Null when nothing matches safely. Blocking, cached.
   */
  static MediaCatalog.MediaCard imdbFor(WebVideos.Hit h) {
    if (h == null || h.title() == null) return null;
    return UPLOAD_MATCH.computeIfAbsent(h.url(), k -> java.util.Optional.ofNullable(findImdb(h.title()))).orElse(null);
  }

  private static MediaCatalog.MediaCard findImdb(String title) {
    java.util.regex.Matcher ym = java.util.regex.Pattern.compile("\\b(19\\d{2}|20\\d{2})\\b").matcher(title);
    Integer year = ym.find() ? Integer.parseInt(ym.group(1)) : null;
    // The parts of the title between separators, cleaned, plus their play names ("Shakespeare's Macbeth" → macbeth).
    java.util.LinkedHashSet<String> parts = new java.util.LinkedHashSet<>();
    List<String> raw = new ArrayList<>(List.of(title));
    raw.addAll(List.of(title.split("\\s+[|｜–—-]\\s+|:\\s+")));
    for (String r : raw) {
      String c = cleanTitle(r).replaceAll("\\s*\\((19|20)\\d{2}\\)", "").replaceAll("^(19|20)\\d{2}\\s+", "").trim();
      // The play name before quote marks go ("Shakespeare's Macbeth" → macbeth), then the part without quotes.
      String k = playKey(c.replaceAll("^[\"‘“']+|[\"’”']+$", ""));
      String p = c.replaceAll("[\"‘’“”]", "").replaceAll("(^'|'$)", "").trim();
      if (p.length() >= 3) parts.add(p);
      if (k.length() >= 3) parts.add(k);
    }
    // An upload naming a brand ("2017 Stratford Festival: … Macbeth") is looked for in that brand's titles.
    String nt = norm(title);
    List<String> queries = new ArrayList<>();
    int uploadBrand = -1;
    for (int b = 0; b < BRANDS.length && uploadBrand < 0; b++) {
      for (String q : BRANDS[b][1]) if (nt.contains(norm(q))) { uploadBrand = b; break; }
    }
    for (String p : parts) {
      if (uploadBrand >= 0) for (String q : BRANDS[uploadBrand][1]) queries.add(q + " " + p);
      queries.add(p);
      if (year != null) queries.add(p + " " + year); // Cinemeta answers 20 titles: "Macbeth 2010" finds that one
    }
    MediaCatalog.MediaCard best = null;
    int bestScore = Integer.MAX_VALUE;
    for (String q : queries) {
      for (String type : List.of("movie", "series")) {
        List<MediaCatalog.MediaCard> hits;
        try {
          hits = Cinemeta.catalog(type, q);
        } catch (java.io.IOException e) {
          continue;
        }
        for (MediaCatalog.MediaCard c : hits) {
          if (c.id() == null || !c.id().matches("tt\\d+")) continue;
          String a = norm(c.title()).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
          boolean brandHit = uploadBrand >= 0 && brandOf(c.title()) == uploadBrand;
          boolean same = false;
          for (String p : parts) {
            String bp = norm(p).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
            if (a.equals(bp) || (brandHit && (a.endsWith(" " + bp) || playKey(c.title().replaceFirst("^[^:]*:\\s*", "")).equals(playKey(p))))) {
              same = true;
              break;
            }
          }
          if (!same) continue;
          // A year is required (or the upload's brand): a bare play name would pick some film of the play.
          if (year == null && !brandHit) continue;
          int score = year == null || c.year() <= 0 ? 5 : Math.abs(c.year() - year);
          // Same name, different year is usually a different production (Macbeth 2010 ≠ the 2011 Verdi opera):
          // exact year, except within a brand (release vs. recording year).
          if (year != null && score > (brandHit ? 1 : 0)) continue;
          if (brandHit) score -= 10;
          if (score < bestScore) {
            bestScore = score;
            best = c;
          }
        }
      }
      if (best != null && bestScore <= -10 + 0) break; // brand + exact year
    }
    if (best != null) MediaCatalog.KNOWN.putIfAbsent(best.id(), best);
    return best;
  }

  /** A brand's productions (or all of them, newest first). Blocking. */
  static List<MediaCatalog.MediaCard> stageCatalog(int brand) {
    List<MediaCatalog.MediaCard> cached = STAGE_CACHE.get(brand);
    if (cached != null) return cached;
    List<MediaCatalog.MediaCard> out = new ArrayList<>();
    if (brand == ALL_BRANDS) {
      ExecutorService pool = Executors.newFixedThreadPool(5, r -> {
        Thread t = new Thread(r, "theater-catalog");
        t.setDaemon(true);
        return t;
      });
      try {
        List<java.util.concurrent.Future<List<MediaCatalog.MediaCard>>> fs = new ArrayList<>();
        for (int b = 0; b < BRANDS.length; b++) {
          int bb = b;
          fs.add(pool.submit(() -> stageCatalog(bb)));
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (java.util.concurrent.Future<List<MediaCatalog.MediaCard>> f : fs) {
          try {
            for (MediaCatalog.MediaCard c : f.get(40, java.util.concurrent.TimeUnit.SECONDS)) if (seen.add(c.id())) out.add(c);
          } catch (Exception ignored) {
          }
        }
      } finally {
        pool.shutdownNow();
      }
    } else {
      java.util.Set<String> seen = new java.util.HashSet<>();
      for (String q : BRANDS[brand][1]) {
        for (String type : List.of("movie", "series")) {
          try {
            for (MediaCatalog.MediaCard c : Cinemeta.catalog(type, q)) {
              if (c.id() != null && c.id().matches("tt\\d+") && brandOf(c.title()) == brand && seen.add(c.id())) {
                MediaCatalog.KNOWN.putIfAbsent(c.id(), c);
                out.add(c);
              }
            }
          } catch (java.io.IOException ignored) {
          }
        }
      }
    }
    out.sort((a, b) -> Integer.compare(b.year(), a.year()));
    if (!out.isEmpty()) STAGE_CACHE.put(brand, List.copyOf(out));
    return out;
  }

  /** Stage productions matching a search: the plain search plus each brand searched with the query. Blocking. */
  static List<MediaCatalog.MediaCard> stageSearch(String q) {
    List<String> queries = new ArrayList<>(List.of(q));
    for (String[][] b : BRANDS) queries.add(b[1][0] + " " + q);
    ExecutorService pool = Executors.newFixedThreadPool(6, r -> {
      Thread t = new Thread(r, "theater-search");
      t.setDaemon(true);
      return t;
    });
    List<MediaCatalog.MediaCard> out = new ArrayList<>();
    try {
      List<java.util.concurrent.Future<List<MediaCatalog.MediaCard>>> fs = new ArrayList<>();
      for (String one : queries) {
        for (String type : List.of("movie", "series")) {
          fs.add(pool.submit(() -> {
            List<MediaCatalog.MediaCard> l = new ArrayList<>();
            for (MediaCatalog.MediaCard c : Cinemeta.catalog(type, one)) {
              if (c.id() != null && c.id().matches("tt\\d+") && isTheater(c.title()) && WebVideos.relevant(q, c.title())) l.add(c);
            }
            return l;
          }));
        }
      }
      java.util.Set<String> seen = new java.util.HashSet<>();
      for (java.util.concurrent.Future<List<MediaCatalog.MediaCard>> f : fs) {
        try {
          for (MediaCatalog.MediaCard c : f.get(30, java.util.concurrent.TimeUnit.SECONDS)) {
            if (seen.add(c.id())) {
              MediaCatalog.KNOWN.putIfAbsent(c.id(), c);
              out.add(c);
            }
          }
        } catch (Exception ignored) {
        }
      }
    } finally {
      pool.shutdownNow();
    }
    return out;
  }

  /** A word that says an upload is a stage performance (and not a vlog, kids' channel or audiobook). */
  private static final java.util.regex.Pattern STAGE_WORD = java.util.regex.Pattern.compile(
      "(?iu)\\b(play|plays|theatre|theater|stage|staged|opera|operas|ballet|musical|shakespeare|performance|"
          + "tiyatro|tiyatrosu|tiyatroları|oyun|oyunu|sahne|sahnesi|perde|orta ?oyunu|ortaoyuncular|operet|bale|müzikal|"
          + "karagöz|gölge oyunu|meddah|"
          + "teatro|théâtre|spektakl|спектакль|театр)\\b");
  private static final java.util.regex.Pattern NOT_STAGE = java.util.regex.Pattern.compile(
      "(?iu)\\b(audiobook|audio book|sesli kitap|radio play|radyo tiyatrosu|trailer|fragman|reaction|tepki|kids|for kids|"
          + "çocuk şarkı|asmr|gameplay|walkthrough|review|inceleme)\\b");

  static boolean looksLikeStageUpload(String title) {
    return title != null && STAGE_WORD.matcher(title).find() && !NOT_STAGE.matcher(title).find();
  }
  private static final long MIN_SECONDS = 30 * 60;
  /** Chip for {@link TheaterChannels}' productions. */
  private static final String CHANNELS_CHIP = "Theater channels";

  private JPanel root;
  private JPanel body;
  private JPanel header;
  private JLabel status;
  private String query = TOPICS[0][1];
  private String chip = "Stage productions";
  private int brand = ALL_BRANDS;
  private int gen;
  private final Map<String, List<WebVideos.Hit>> cache = new java.util.concurrent.ConcurrentHashMap<>();

  TheaterUi(CosmiStream app) {
    this.app = app;
  }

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
        load();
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
    top.add(app.pageTitle(I18n.t("Theater"), I18n.t("Filmed stage productions, opera & ballet · every source, plus full-length uploads")),
        BorderLayout.WEST);
    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    right.setOpaque(false);
    JTextField q = CosmiStream.placeholderField(chip == null ? query : "");
    Theme.RoundedPanel pill = app.searchPill(q, I18n.t("Search plays & performances"), 380, 44, Theme.SURFACE);
    q.addActionListener(e -> {
      String text = q.getText().trim();
      if (text.isEmpty()) return;
      chip = null;
      query = text;
      brand = NO_BRAND;
      buildHeader();
      load();
    });
    right.add(pill);
    top.add(right, BorderLayout.EAST);
    top.setMaximumSize(new Dimension(Integer.MAX_VALUE, top.getPreferredSize().height));
    header.add(top);
    header.add(Box.createVerticalStrut(16));

    JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    tabs.setOpaque(false);
    // Filmed productions (IMDb titles) first, then full-length uploads on the video sites.
    Theme.ChipButton all = new Theme.ChipButton(I18n.t("Stage productions"), brand == ALL_BRANDS && chip != null);
    all.addActionListener(e -> {
      chip = "Stage productions";
      brand = ALL_BRANDS;
      buildHeader();
      load();
    });
    tabs.add(all);
    for (int b = 0; b < BRANDS.length; b++) {
      int bb = b;
      String label = BRANDS[b][0][0];
      Theme.ChipButton c = new Theme.ChipButton(I18n.t(label), brand == bb);
      c.addActionListener(e -> {
        chip = label;
        brand = bb;
        buildHeader();
        load();
      });
      tabs.add(c);
    }
    Theme.ChipButton films = new Theme.ChipButton(I18n.t("Plays on film"), brand == PLAY_FILMS);
    films.setToolTipText(I18n.t("Films of Shakespeare, Chekhov, Ibsen, Miller… plays"));
    films.addActionListener(e -> {
      chip = "Plays on film";
      brand = PLAY_FILMS;
      buildHeader();
      load();
    });
    tabs.add(films);
    Theme.ChipButton channels = new Theme.ChipButton("▶ " + I18n.t(CHANNELS_CHIP), brand == NO_BRAND && CHANNELS_CHIP.equals(chip));
    channels.setToolTipText(I18n.t("Full productions from Shakespeare Network, National Theatre, OperaVision, Stratford Festival, EuroArts and Turkish theaters"));
    channels.addActionListener(e -> {
      chip = CHANNELS_CHIP;
      brand = NO_BRAND;
      buildHeader();
      load();
    });
    tabs.add(channels);
    for (String[] t : TOPICS) {
      Theme.ChipButton c = new Theme.ChipButton("▶ " + I18n.t(t[0]), brand == NO_BRAND && t[0].equals(chip));
      c.setToolTipText(I18n.t("Full-length uploads on YouTube, Dailymotion and Odysee"));
      c.addActionListener(e -> {
        chip = t[0];
        query = t[1];
        brand = NO_BRAND;
        buildHeader();
        load();
      });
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
    JLabel services = new JLabel("Theater streaming services");
    services.setFont(Theme.font(Font.BOLD, 13f));
    services.setForeground(Theme.TEXT_MUTED);
    services.setAlignmentX(Component.LEFT_ALIGNMENT);
    services.setBorder(Theme.pad(8, 2, 6, 0));
    header.add(services);
    JPanel serviceRow = CosmiStream.platformRow(StagePlatforms.SERVICES);
    JScrollPane serviceScroll = Theme.modernScroll(serviceRow, true);
    serviceScroll.setBorder(BorderFactory.createEmptyBorder());
    serviceScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
    serviceScroll.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
    int serviceH = serviceRow.getPreferredSize().height + Theme.s(10);
    serviceScroll.setPreferredSize(new Dimension(10, serviceH));
    serviceScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, serviceH));
    header.add(serviceScroll);
    status = new JLabel(" ");
    status.setFont(Theme.font(Font.PLAIN, 13f));
    status.setForeground(Theme.TEXT_MUTED);
    status.setAlignmentX(Component.LEFT_ALIGNMENT);
    status.setBorder(Theme.pad(8, 2, 0, 0));
    header.add(status);
    header.revalidate();
    header.repaint();
  }

  private void load() {
    int token = ++gen;
    String q = query;
    int br = brand;
    boolean search = chip == null;
    String chipNow = chip;
    setBody(message(I18n.t("Searching…")));
    io.execute(() -> {
      List<MediaCatalog.MediaCard> titles = br == PLAY_FILMS ? playFilms()
          : br != NO_BRAND ? stageCatalog(br) : search ? stageSearch(q) : List.of();
      List<WebVideos.Hit> hits = br != NO_BRAND ? List.of()
          : CHANNELS_CHIP.equals(chipNow) ? TheaterChannels.all() : performances(q, search);
      if (search) {
        // A search also looks through the theater channels' productions, listed first.
        List<WebVideos.Hit> mixed = new ArrayList<>(TheaterChannels.search(q));
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (WebVideos.Hit h : mixed) seen.add(h.url());
        for (WebVideos.Hit h : hits) if (seen.add(h.url())) mixed.add(h);
        hits = mixed;
      }
      List<WebVideos.Hit> shown = hits;
      SwingUtilities.invokeLater(() -> {
        if (token != gen) return;
        setBody(results(app, titles, shown, search ? q : null));
        status.setText((titles.isEmpty() ? "" : titles.size() + " " + I18n.t("productions"))
            + (!titles.isEmpty() && !shown.isEmpty() ? "  ·  " : "")
            + (shown.isEmpty() ? "" : shown.size() + " " + I18n.t("uploads") + " ("
                + (CHANNELS_CHIP.equals(chipNow) ? TheaterChannels.CHANNELS.size() + " YouTube " + I18n.t("channels")
                    : String.join(", ", SITES)) + ")"));
      });
    });
  }

  /** Productions as posters (normal Details pages), then uploads as cards; a message when both are empty. */
  static JComponent results(CosmiStream app, List<MediaCatalog.MediaCard> titles, List<WebVideos.Hit> hits, String query) {
    if (titles.isEmpty() && hits.isEmpty()) {
      return message(query == null ? I18n.t("Nothing here yet.") : I18n.t("No full-length performances found for") + " “" + query + "”.");
    }
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(0, 0, 40, 0));
    List<Theme.WrapGrid> grids = new ArrayList<>();
    if (!titles.isEmpty()) {
      if (!hits.isEmpty()) col.add(heading(I18n.t("Filmed stage productions") + "  ·  " + titles.size()));
      Theme.WrapGrid g = new Theme.WrapGrid(168, 304, 18);
      g.setBorder(Theme.pad(6, 0, 20, 4));
      g.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (MediaCatalog.MediaCard c : titles) g.add(app.posterCard(c));
      col.add(g);
      grids.add(g);
    }
    if (!hits.isEmpty()) {
      if (!titles.isEmpty()) col.add(heading(I18n.t("Full-length uploads") + "  ·  " + hits.size()));
      Theme.WrapGrid g = new Theme.WrapGrid(280, 236, 20);
      g.setBorder(Theme.pad(6, 0, 20, 4));
      g.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (WebVideos.Hit h : hits) g.add(theaterCard(app, h, false));
      col.add(g);
      grids.add(g);
    }
    col.addComponentListener(new java.awt.event.ComponentAdapter() {
      @Override public void componentResized(java.awt.event.ComponentEvent e) {
        for (Theme.WrapGrid g : grids) g.revalidate();
      }
    });
    return Theme.modernScroll(col, false);
  }

  private static JComponent heading(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.BOLD, 18f));
    l.setForeground(Theme.TEXT);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    l.setBorder(Theme.pad(12, 2, 10, 0));
    return l;
  }

  /** Long uploads (≥ 30 min) on the theater sites, interleaved site by site so one site doesn't fill the page. */
  private List<WebVideos.Hit> performances(String q) { return performances(q, false); }

  /**
   * Uploads that look like stage performances (a stage word in the title, no audiobook / kids / trailer words);
   * for a user's search also every word of the query.
   */
  private List<WebVideos.Hit> performances(String q, boolean userQuery) {
    String key = (userQuery ? "q:" : "t:") + q;
    List<WebVideos.Hit> cached = cache.get(key);
    if (cached != null) return cached;
    Map<String, List<WebVideos.Hit>> by = new java.util.LinkedHashMap<>();
    for (Map.Entry<String, List<WebVideos.Hit>> e : WebVideos.searchAll(q).entrySet()) {
      if (!SITES.contains(e.getKey())) continue;
      List<WebVideos.Hit> keep = new ArrayList<>();
      for (WebVideos.Hit h : e.getValue()) {
        if (WebVideos.seconds(h.duration()) < MIN_SECONDS || h.title() == null || NOT_STAGE.matcher(h.title()).find()) continue;
        // A topic chip's search is already about plays; the user's own words also need a stage word in the title.
        if (userQuery && (!WebVideos.relevant(q, h.title()) || !looksLikeStageUpload(h.title()))) continue;
        keep.add(h);
      }
      by.put(e.getKey(), keep);
    }
    List<WebVideos.Hit> out = new ArrayList<>();
    for (int i = 0; ; i++) {
      boolean any = false;
      for (List<WebVideos.Hit> l : by.values()) {
        if (i < l.size()) {
          out.add(l.get(i));
          any = true;
        }
      }
      if (!any) break;
    }
    if (!out.isEmpty()) cache.put(key, out);
    return out;
  }

  /** Home: a poster strip of filmed stage productions (hidden until Cinemeta answers, or if it doesn't). */
  JComponent homeRow(int sidePad) {
    JPanel wrap = new JPanel(new BorderLayout()) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    wrap.setOpaque(false);
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrap.setVisible(false);
    io.execute(() -> {
      List<MediaCatalog.MediaCard> list = stageCatalog(ALL_BRANDS);
      SwingUtilities.invokeLater(() -> {
        if (list.isEmpty()) return;
        wrap.add(app.posterStrip(list), BorderLayout.CENTER);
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
  // Discover page "Videos" results (all video sites)
  // =========================================================================================================

  /** The Discover page's "Videos" tab: every video site's hits for the query, grouped by site. */
  static JComponent searchGrid(CosmiStream app, String query) {
    JPanel host = new JPanel(new BorderLayout());
    host.setOpaque(false);
    if (query == null || query.isBlank()) {
      host.add(message(I18n.t("Type a search to find videos on YouTube, Dailymotion, Odysee, Bilibili, Mail.ru and OK.ru.")), BorderLayout.NORTH);
      return host;
    }
    host.add(message(I18n.t("Searching…")), BorderLayout.NORTH);
    Thread t = new Thread(() -> {
      Map<String, List<WebVideos.Hit>> r = WebVideos.searchAll(query);
      SwingUtilities.invokeLater(() -> {
        host.removeAll();
        Theme.ScrollColumn col = new Theme.ScrollColumn();
        col.setBorder(Theme.pad(0, 0, 40, 0));
        boolean any = false;
        for (Map.Entry<String, List<WebVideos.Hit>> e : r.entrySet()) {
          if (e.getValue().isEmpty()) continue;
          any = true;
          JLabel h = new JLabel(Theme.plain(e.getKey() + "  ·  " + e.getValue().size()));
          h.setFont(Theme.font(Font.BOLD, 17f));
          h.setForeground(Theme.TEXT);
          h.setAlignmentX(Component.LEFT_ALIGNMENT);
          h.setBorder(Theme.pad(14, 0, 8, 0));
          col.add(h);
          JComponent row = app.horizontalScroller(cardRow(app, e.getValue(), 24, 240, 210, 0), 222);
          JPanel w = new JPanel(new BorderLayout()) {
            @Override public Dimension getPreferredSize() { return new Dimension(Theme.s(800), Theme.s(222)); }
            @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
          };
          w.setOpaque(false);
          w.setAlignmentX(Component.LEFT_ALIGNMENT);
          w.add(row);
          col.add(w);
        }
        if (!any) host.add(message(I18n.t("No videos found for") + " “" + query + "”."), BorderLayout.NORTH);
        else host.add(Theme.modernScroll(col, false), BorderLayout.CENTER);
        host.revalidate();
        host.repaint();
      });
    }, "cosmistream-video-search");
    t.setDaemon(true);
    t.start();
    return host;
  }

  /** A compact strip for the Discover page's "All" results; invisible when no site has anything. */
  static JComponent searchStrip(CosmiStream app, String query, Runnable seeAll) {
    JPanel strip = new JPanel(new BorderLayout(0, 8)) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    strip.setOpaque(false);
    strip.setAlignmentX(Component.LEFT_ALIGNMENT);
    strip.setVisible(false);
    if (query == null || query.isBlank()) return strip;
    Thread t = new Thread(() -> {
      Map<String, List<WebVideos.Hit>> r = WebVideos.searchAll(query);
      List<WebVideos.Hit> mixed = new ArrayList<>();
      for (int i = 0; i < 4; i++) for (List<WebVideos.Hit> l : r.values()) if (i < l.size()) mixed.add(l.get(i));
      SwingUtilities.invokeLater(() -> {
        if (mixed.isEmpty()) return;
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        JLabel tl = new JLabel(I18n.t("Videos") + "  ·  YouTube, Dailymotion, Odysee, Bilibili, Mail.ru, OK.ru");
        tl.setFont(Theme.font(Font.BOLD, 17f));
        tl.setForeground(Theme.TEXT);
        head.add(tl, BorderLayout.WEST);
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
        strip.add(app.horizontalScroller(cardRow(app, mixed, 20, 220, 196, 0), 204), BorderLayout.CENTER);
        strip.setBorder(Theme.pad(10, 0, 8, 0));
        strip.setVisible(true);
        if (strip.getParent() instanceof JComponent jp) {
          jp.revalidate();
          jp.repaint();
        }
      });
    }, "cosmistream-video-strip");
    t.setDaemon(true);
    t.start();
    return strip;
  }

  // =========================================================================================================
  // cards
  // =========================================================================================================

  static JPanel cardRow(CosmiStream app, List<WebVideos.Hit> hits, int max, int cardW, int cardH, int sidePad) {
    return cardRow(app, hits, max, cardW, cardH, sidePad, false);
  }

  static JPanel cardRow(CosmiStream app, List<WebVideos.Hit> hits, int max, int cardW, int cardH, int sidePad, boolean theater) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, sidePad, 0, Math.max(0, sidePad - 20)));
    int n = 0;
    for (WebVideos.Hit h : hits) {
      if (n++ >= max) break;
      JComponent c = theater ? theaterCard(app, h, false) : hitCard(app, h);
      c.setPreferredSize(Theme.dim(cardW, cardH));
      JPanel cell = new JPanel(new BorderLayout());
      cell.setOpaque(false);
      cell.setBorder(Theme.pad(0, 0, 0, 18));
      cell.add(c);
      row.add(cell);
    }
    return row;
  }

  /** Plays a hit: YouTube through the YouTube page's player, the other sites resolved by {@link WebVideos}. */
  static void play(CosmiStream app, WebVideos.Hit h) { play(app, h, null); }

  /** As above, with the Details page's playback context (Continue watching, resume) for the non-YouTube sites. */
  static void play(CosmiStream app, WebVideos.Hit h, PlayerOverlay.Context ctx) {
    String yt = YouTube.videoIdOf(h.url());
    if (yt != null) {
      app.youtube.play(new YouTube.VideoItem(yt, h.title(), h.channel(), null, null, -1, -1, null, false), List.of(), -1, false, null, ctx);
    } else {
      app.playWebVideo(h.title(), h.url(), ctx);
    }
  }

  // =========================================================================================================
  // Library ("THEATER" entries of FreeSitesLibrary) and search
  // =========================================================================================================

  static final String LIBRARY_KIND = "THEATER";

  /**
   * The play's name out of an upload title, for searching other sources: the part before a " | " separator,
   * without "full play", "HD", "(Official…)" and similar noise. Falls back to the whole title.
   */
  static String cleanTitle(String title) {
    if (title == null) return "";
    String t = title.replaceAll("(?i)\\[(?:[^\\]]*)\\]", " ")
        .replaceAll("(?i)\\((?:full|official|hd|4k|1080p|720p|subtitles?|eng[^)]*|altyaz[^)]*)[^)]*\\)", " ");
    // Only "|" separators are cut: they almost always add the channel / series. A dash can lead with the play
    // ("Macbeth - Ian McKellen") or follow a composer or brand ("Tchaikovsky - The Nutcracker"), so it stays.
    String first = t.split("\\s+[|｜]\\s+")[0];
    if (first.trim().length() >= 3) t = first;
    t = t.replaceAll("(?i)\\b(full|complete|entire)\\s+(play|performance|show|musical|opera|ballet|movie|version)\\b", " ")
        .replaceAll("(?i)\\b(full play|full performance|tek parça|tamamı|tam kayıt|hd|4k|1080p|720p)\\b", " ")
        .replaceAll("\\s+", " ").replaceAll("[\\s:,-]+$", "").trim();
    return t.isEmpty() ? title.trim() : t;
  }

  static FreeSites.Item toItem(WebVideos.Hit h) {
    String sub = h.site() + (h.channel() == null || h.channel().isBlank() ? "" : " · " + h.channel());
    return new FreeSites.Item(h.url(), h.title(), sub, h.thumb(), h.duration(), null, null, null, false);
  }

  static WebVideos.Hit toHit(FreeSites.Item it) {
    String sub = it.subtitle() == null ? "" : it.subtitle();
    int dot = sub.indexOf(" · ");
    String site = dot > 0 ? sub.substring(0, dot) : (sub.isBlank() ? WebVideos.siteOf(it.url()) : sub);
    String channel = dot > 0 ? sub.substring(dot + 3) : null;
    return new WebVideos.Hit(site, it.url(), it.title(), channel, it.thumb(), it.duration());
  }

  /** A theater card: plays (and records the play in the Library); right-click adds it to / removes it from the Library. */
  static JComponent theaterCard(CosmiStream app, WebVideos.Hit h, boolean inLibrary) {
    return hitCard(app, h, true, inLibrary);
  }

  /** Saved / played uploads as a bare grid for the Library page, or null when there are none. */
  static Theme.WrapGrid libraryCards(CosmiStream app, java.util.Set<String> skipUrls) {
    List<FreeSitesLibrary.Entry> entries = FreeSitesLibrary.of(app.freeSitesLibraryFile(), LIBRARY_KIND);
    Theme.WrapGrid g = new Theme.WrapGrid(280, 236, 20);
    g.setBorder(Theme.pad(6, 0, 20, 4));
    for (FreeSitesLibrary.Entry e : entries) {
      if (skipUrls != null && skipUrls.contains(e.item().url())) continue; // shown as its IMDb title above
      g.add(theaterCard(app, toHit(e.item()), true));
    }
    return g.getComponentCount() == 0 ? null : g;
  }

  /** Marker for "not looked up yet" in {@link #cachedImdbFor}. */
  static final MediaCatalog.MediaCard UNKNOWN = new MediaCatalog.MediaCard("?", "?", "Movie", 0, "", "", "", "", "",
      null, null, null, 0, java.awt.Color.BLACK, java.awt.Color.BLACK, null);

  /** {@link #imdbFor}'s answer if already known, without network: the card, null (no match) or {@link #UNKNOWN}. */
  static MediaCatalog.MediaCard cachedImdbFor(WebVideos.Hit h) {
    java.util.Optional<MediaCatalog.MediaCard> o = UPLOAD_MATCH.get(h.url());
    return o == null ? UNKNOWN : o.orElse(null);
  }

  /** The Library page's "Theater" view: saved performances, then played ones (newest first). */
  static JComponent libraryGrid(CosmiStream app) {
    List<FreeSitesLibrary.Entry> entries = FreeSitesLibrary.of(app.freeSitesLibraryFile(), LIBRARY_KIND);
    if (entries.isEmpty()) {
      return message(I18n.t("No plays yet. Play one or right-click → Add to Library on the Theater page."));
    }
    Theme.WrapGrid g = new Theme.WrapGrid(280, 236, 20);
    g.setBorder(Theme.pad(6, 0, 40, 4));
    for (FreeSitesLibrary.Entry e : entries) g.add(theaterCard(app, toHit(e.item()), true));
    return Theme.modernScroll(g, false);
  }

  /** The Discover page's "Theater" tab: filmed productions for the query (all of them when empty), then uploads. */
  JComponent searchTab(String q) {
    JPanel host = new JPanel(new BorderLayout());
    host.setOpaque(false);
    host.add(message(I18n.t("Searching…")), BorderLayout.NORTH);
    boolean blank = q == null || q.isBlank();
    io.execute(() -> {
      List<MediaCatalog.MediaCard> titles = blank ? stageCatalog(ALL_BRANDS) : stageSearch(q);
      List<WebVideos.Hit> hits = blank ? List.of() : performances(q, true);
      SwingUtilities.invokeLater(() -> {
        host.removeAll();
        host.add(results(app, titles, hits, blank ? null : q), BorderLayout.CENTER);
        host.revalidate();
        host.repaint();
      });
    });
    return host;
  }

  /** Discover "All" results: a poster strip of matching filmed stage productions; invisible when there are none. */
  JComponent searchStripTheater(String query, Runnable seeAll) {
    JPanel strip = new JPanel(new BorderLayout(0, 8)) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    strip.setOpaque(false);
    strip.setAlignmentX(Component.LEFT_ALIGNMENT);
    strip.setVisible(false);
    if (query == null || query.isBlank()) return strip;
    io.execute(() -> {
      List<MediaCatalog.MediaCard> titles = stageSearch(query);
      SwingUtilities.invokeLater(() -> {
        if (titles.isEmpty()) return;
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        JLabel tl = new JLabel(I18n.t("Theater") + "  ·  " + titles.size());
        tl.setFont(Theme.font(Font.BOLD, 17f));
        tl.setForeground(Theme.TEXT);
        head.add(tl, BorderLayout.WEST);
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

  /** A 16:9 thumbnail card: duration badge, title (two lines), "Site · channel". */
  static JComponent hitCard(CosmiStream app, WebVideos.Hit h) { return hitCard(app, h, false, false); }

  private static JComponent hitCard(CosmiStream app, WebVideos.Hit h, boolean theater, boolean inLibrary) {
    final boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int th = w * 9 / 16;
        YouTubeUi.paintThumb(g2, h.thumb(), 0, 0, w, th, 16);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(new RoundRectangle2D.Float(0, 0, w, th, 16, 16));
        if (h.duration() != null && !h.duration().isBlank()) {
          a.setFont(Theme.font(Font.BOLD, 12f));
          FontMetrics fm = a.getFontMetrics();
          int bw = fm.stringWidth(h.duration()) + 12;
          a.setColor(new Color(0, 0, 0, 190));
          a.fillRoundRect(w - bw - 8, th - 28, bw, 20, 8, 8);
          a.setColor(Color.WHITE);
          a.drawString(h.duration(), w - bw - 2, th - 14);
        }
        a.setFont(Theme.font(Font.BOLD, 11.5f));
        FontMetrics sf = a.getFontMetrics();
        int sw = sf.stringWidth(h.site()) + 12;
        a.setColor(new Color(0, 0, 0, 170));
        a.fillRoundRect(8, 8, sw, 20, 8, 8);
        a.setColor(Color.WHITE);
        a.drawString(h.site(), 14, 22);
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
        g2.setFont(Theme.font(Font.BOLD, 14f));
        FontMetrics tf = g2.getFontMetrics();
        g2.setColor(Theme.TEXT);
        int y = th + 10 + tf.getAscent();
        for (String l : YouTubeUi.wrap(h.title() == null ? "" : h.title(), tf, w - 4, 2)) {
          g2.drawString(l, 2, y);
          y += tf.getHeight();
        }
        if (h.channel() != null && !h.channel().isBlank()) {
          g2.setFont(Theme.font(Font.PLAIN, 12.5f));
          FontMetrics mf = g2.getFontMetrics();
          g2.setColor(Theme.TEXT_MUTED);
          g2.drawString(CosmiStream.ellipsize(h.channel(), mf, w - 4), 2, y + 2);
        }
        g2.dispose();
      }
    };
    TvPop.attach(c, TvPop.WIDE, false, () -> new java.awt.Rectangle(0, 0, c.getWidth(), c.getWidth() * 9 / 16));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(Theme.plain(h.title()));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isRightMouseButton(e)) {
          JPopupMenu m = new Theme.ContextMenu();
          if (theater) {
            JMenuItem d = new Theme.MenuItem(I18n.t("Details & sources"));
            d.addActionListener(x -> app.openTheaterDetails(app.theater, h));
            m.add(d);
          }
          JMenuItem p = new Theme.MenuItem(I18n.t(theater ? "Play on" : "Play") + (theater ? " " + h.site() : ""));
          p.addActionListener(x -> {
            if (theater) {
              recordTheaterPlay(app, h);
              play(app, h, app.theaterContext(app.theater, h));
            } else {
              play(app, h);
            }
          });
          m.add(p);
          if (theater) {
            java.nio.file.Path lib = app.freeSitesLibraryFile();
            boolean saved = FreeSitesLibrary.isSaved(lib, h.url());
            JMenuItem li = new Theme.MenuItem(I18n.t(saved ? "Remove from Library" : "Add to Library"));
            li.addActionListener(x -> {
              FreeSitesLibrary.setSaved(lib, LIBRARY_KIND, toItem(h), !saved);
              app.toast(I18n.t(saved ? "Removed from Library" : "Added to Library") + ": " + h.title(), null, null);
              if (inLibrary) app.refreshLibraryPage();
            });
            m.add(li);
            if (inLibrary && !saved) {
              JMenuItem rm = new Theme.MenuItem(I18n.t("Remove from history"));
              rm.addActionListener(x -> {
                FreeSitesLibrary.forget(lib, h.url());
                app.refreshLibraryPage();
              });
              m.add(rm);
            }
          }
          JMenuItem web = new Theme.MenuItem(I18n.t("Open in browser"));
          web.addActionListener(x -> AutoUpdateClient.openUrl(h.url()));
          m.add(web);
          m.show(c, e.getX(), e.getY());
          return;
        }
        if (SwingUtilities.isLeftMouseButton(e)) {
          if (theater) app.openTheaterDetails(app.theater, h);
          else play(app, h);
        }
      }
    });
    return c;
  }

  static void recordTheaterPlay(CosmiStream app, WebVideos.Hit h) {
    java.nio.file.Path lib = app.freeSitesLibraryFile();
    Thread t = new Thread(() -> FreeSitesLibrary.recordPlay(lib, LIBRARY_KIND, toItem(h)), "theater-library");
    t.setDaemon(true);
    t.start();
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
}
