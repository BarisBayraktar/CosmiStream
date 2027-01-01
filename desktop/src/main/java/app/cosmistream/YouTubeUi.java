package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.HyperlinkEvent;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The YouTube page (LibreTube-style, no Google account): search for videos / channels / playlists, "Popular this
 * week", local subscriptions with an RSS feed, Watch later, history, channel / playlist / video pages, playback in
 * the embedded player and downloads through yt-dlp. Also the Settings section and the Details-page "YouTube" source.
 */
final class YouTubeUi {
  private final CosmiStream app;
  final YouTubeStore store;
  private final ExecutorService io = Executors.newFixedThreadPool(4, r -> {
    Thread t = new Thread(r, "cosmistream-youtube");
    t.setDaemon(true);
    return t;
  });
  private final ExecutorService feedPool = Executors.newFixedThreadPool(6, r -> {
    Thread t = new Thread(r, "cosmistream-youtube-feed");
    t.setDaemon(true);
    return t;
  });

  /** One screen of the page. */
  private record View(String kind, String arg, String label, YouTube.VideoItem video, List<YouTube.VideoItem> queue) {
    static View tab(String name) { return new View("tab", name, name, null, null); }
  }

  private final Deque<View> back = new ArrayDeque<>();
  private View current = View.tab("Subscriptions");
  private int gen;
  private JPanel root;
  private JPanel body;
  private JPanel header;
  private JLabel status;
  private String searchKind = "Videos";
  private String lastQuery = "";

  private final Map<String, Object[]> officialCache = new java.util.concurrent.ConcurrentHashMap<>();
  private List<YouTube.VideoItem> feed;
  private long feedAt;

  YouTubeUi(CosmiStream app, Path configDir) {
    this.app = app;
    YtDlp.init(configDir);
    this.store = new YouTubeStore(configDir);
    // Windows has no ffmpeg: install yt-dlp's build in the background, so downloads get full quality.
    FfmpegInstaller.ensureInBackground(() -> SwingUtilities.invokeLater(app::refreshSettings));
  }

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
    render();
    return root;
  }

  private void go(View v) {
    if (current != null) back.push(current);
    if (back.size() > 30) back.removeLast();
    current = v;
    render();
  }

  private void goTab(String tab) {
    back.clear();
    current = View.tab(tab);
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
    body.removeAll();
    View v = current;
    switch (v.kind()) {
      case "search" -> showSearch(v.arg(), v.label());
      case "channel" -> showChannel(v.arg());
      case "playlist" -> showPlaylist(v.arg());
      case "video" -> showVideo(v.video(), v.queue());
      default -> showTab(v.arg());
    }
    body.revalidate();
    body.repaint();
  }

  private void buildHeader() {
    header.removeAll();
    JPanel top = new JPanel(new BorderLayout(14, 0));
    top.setOpaque(false);
    top.setAlignmentX(Component.LEFT_ALIGNMENT);
    JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
    left.setOpaque(false);
    if (!back.isEmpty()) {
      Theme.CircleIconButton b = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
      b.addActionListener(e -> goBack());
      left.add(b);
    }
    left.add(app.pageTitle("YouTube", "Official channels, no account · plays in CosmiStream · SponsorBlock"));
    top.add(left, BorderLayout.WEST);

    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    right.setOpaque(false);
    JTextField q = CosmiStream.placeholderField("search".equals(current.kind()) ? current.arg() : "");
    Theme.RoundedPanel pill = app.searchPill(q, "Search YouTube", 380, 44, Theme.SURFACE);
    q.addActionListener(e -> {
      String text = q.getText().trim();
      if (text.isEmpty()) return;
      String id = YouTube.videoIdOf(text);
      if (id != null) {
        openVideo(new YouTube.VideoItem(id, "YouTube video", null, null, null, -1, -1, null, false), List.of());
        return;
      }
      lastQuery = text;
      go(new View("search", text, searchKind, null, null));
    });
    JComponent kind = app.dropdownPill(new String[]{"Videos", "Channels", "Playlists"}, searchKind, 140, v -> {
      searchKind = v;
      if ("search".equals(current.kind())) {
        current = new View("search", current.arg(), v, null, null);
        render();
      }
    });
    kind.setPreferredSize(Theme.dim(140, 44));
    right.add(pill);
    right.add(kind);
    top.add(right, BorderLayout.EAST);
    top.setMaximumSize(new Dimension(Integer.MAX_VALUE, top.getPreferredSize().height));
    header.add(top);
    header.add(Box.createVerticalStrut(16));

    JPanel tabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    tabs.setOpaque(false);
    tabs.setAlignmentX(Component.LEFT_ALIGNMENT);
    String activeTab = "tab".equals(current.kind()) ? current.arg() : null;
    for (String t : List.of("Subscriptions", "Popular", "Watch later", "History", "Channels")) {
      Theme.ChipButton c = new Theme.ChipButton(t, t.equals(activeTab));
      c.addActionListener(e -> goTab(t));
      tabs.add(c);
    }
    status = new JLabel(" ");
    status.setFont(Theme.font(Font.PLAIN, 13f));
    status.setForeground(Theme.TEXT_MUTED);
    status.setBorder(Theme.pad(0, 14, 0, 0));
    tabs.add(status);
    tabs.setMaximumSize(new Dimension(Integer.MAX_VALUE, tabs.getPreferredSize().height));
    header.add(tabs);
    header.add(Box.createVerticalStrut(6));
    if (!YtDlp.available()) header.add(missingBanner());
    header.revalidate();
    header.repaint();
  }

  private JComponent missingBanner() {
    Theme.RoundedPanel b = new Theme.RoundedPanel(16, Theme.alpha(Theme.GOLD, 30));
    b.setLayout(new BorderLayout(14, 0));
    b.setBorder(Theme.pad(12, 16, 12, 14));
    b.setAlignmentX(Component.LEFT_ALIGNMENT);
    JTextArea t = textArea(YtDlp.installHint(), 13f, Theme.TEXT);
    b.add(Theme.iconLabel(Theme.Icon.INFO, 20, Theme.GOLD), BorderLayout.WEST);
    b.add(t, BorderLayout.CENTER);
    Theme.PillButton install = new Theme.PillButton("Install yt-dlp", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    install.addActionListener(e -> offerInstall(() -> render()));
    JPanel w = new JPanel(new GridBagLayout());
    w.setOpaque(false);
    w.add(install);
    if (!Libre.ENABLED) b.add(w, BorderLayout.EAST); // Libre: yt-dlp comes from the distribution
    b.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(90)));
    JPanel wrap = new JPanel(new BorderLayout());
    wrap.setOpaque(false);
    wrap.setBorder(Theme.pad(8, 0, 0, 0));
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrap.add(b);
    wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(100)));
    return wrap;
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
    JTextArea t = textArea(text, 14f, Theme.TEXT_MUTED);
    p.add(t, BorderLayout.NORTH);
    return p;
  }

  static JTextArea textArea(String text, float size, Color color) {
    JTextArea t = new JTextArea(text);
    t.setEditable(false);
    t.setFocusable(false);
    t.setOpaque(false);
    t.setLineWrap(true);
    t.setWrapStyleWord(true);
    t.setFont(Theme.font(Font.PLAIN, size));
    t.setForeground(color);
    t.setAlignmentX(Component.LEFT_ALIGNMENT);
    return t;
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

  private void showTab(String tab) {
    switch (tab) {
      case "Popular" -> {
        if (!YtDlp.available()) {
          setBody(message("Popular videos need yt-dlp."));
          return;
        }
        setBody(message("Loading…"));
        Locale country = Locale.getDefault().getCountry().isEmpty() ? Locale.US : Locale.getDefault();
        async(() -> YouTube.popular(country, 36), r -> {
          setStatus(r.note());
          setBody(videoGrid(r.videos(), "Nothing found."));
        }, e -> setBody(message("Couldn't load popular videos: " + e)));
      }
      case "Watch later" -> setBody(videoGrid(store.watchLater(), "Nothing saved yet. Use “Watch later” on a video page."));
      case "History" -> {
        List<YouTube.VideoItem> h = new ArrayList<>();
        for (YouTubeStore.HistoryEntry e : store.history()) h.add(e.video());
        JPanel wrap = new JPanel(new BorderLayout(0, 12));
        wrap.setOpaque(false);
        if (!h.isEmpty()) {
          Theme.PillButton clear = new Theme.PillButton("Clear history", Theme.PillButton.Style.OUTLINE).compact();
          clear.addActionListener(e -> {
            if (Dialogs.confirmLoss(app.frame, "Clear history", "Clear your local YouTube watch history?", "Cancel", "Clear history")) {
              store.clearHistory();
              render();
            }
          });
          JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
          bar.setOpaque(false);
          bar.add(clear);
          wrap.add(bar, BorderLayout.NORTH);
        }
        wrap.add(videoGrid(h, "No history yet. Videos you play appear here (stored only on this computer)."), BorderLayout.CENTER);
        setBody(wrap);
      }
      case "Channels" -> setBody(channelsManager());
      default -> showFeed(false);
    }
  }

  private void showFeed(boolean force) {
    List<YouTubeStore.Sub> subs = store.subscriptions();
    if (subs.isEmpty()) {
      setBody(message("No subscriptions yet. Search for a channel and press Subscribe, or import your subscriptions "
          + "from NewPipe / LibreTube / Google Takeout in the Channels tab. Subscriptions stay on this computer and "
          + "use each channel's public RSS feed."));
      return;
    }
    if (!force && feed != null && System.currentTimeMillis() - feedAt < 15 * 60_000) {
      setStatus(subs.size() + " channels");
      setBody(feedView());
      return;
    }
    setBody(message("Loading " + subs.size() + " channel feed" + (subs.size() == 1 ? "" : "s") + "…"));
    async(() -> {
      List<Future<List<YouTube.VideoItem>>> fs = new ArrayList<>();
      for (YouTubeStore.Sub s : subs) fs.add(feedPool.submit(() -> {
        try {
          return YouTube.feed(s.channelId());
        } catch (IOException ex) {
          return List.<YouTube.VideoItem>of();
        }
      }));
      List<YouTube.VideoItem> all = new ArrayList<>();
      for (Future<List<YouTube.VideoItem>> f : fs) {
        try {
          all.addAll(f.get(40, java.util.concurrent.TimeUnit.SECONDS));
        } catch (Exception ex) {
          f.cancel(true);
        }
      }
      all.sort(Comparator.comparing((YouTube.VideoItem v) -> v.published() == null ? "" : v.published()).reversed());
      return all.size() > 120 ? new ArrayList<>(all.subList(0, 120)) : all;
    }, list -> {
      feed = list;
      feedAt = System.currentTimeMillis();
      setStatus(subs.size() + " channels");
      setBody(feedView());
    }, e -> setBody(message("Couldn't load the feed: " + e)));
  }

  private JComponent feedView() {
    JPanel wrap = new JPanel(new BorderLayout(0, 12));
    wrap.setOpaque(false);
    Theme.PillButton refresh = new Theme.PillButton("Refresh", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.REPLAY);
    refresh.addActionListener(e -> showFeed(true));
    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    bar.setOpaque(false);
    bar.add(refresh);
    wrap.add(bar, BorderLayout.NORTH);
    wrap.add(videoGrid(feed, "No recent uploads."), BorderLayout.CENTER);
    return wrap;
  }

  private void showSearch(String query, String kind) {
    if (!YtDlp.available()) {
      setBody(message("Searching needs yt-dlp."));
      return;
    }
    searchKind = kind;
    setBody(message("Searching “" + query + "”…"));
    YouTube.Kind k = "Channels".equals(kind) ? YouTube.Kind.CHANNELS : "Playlists".equals(kind) ? YouTube.Kind.PLAYLISTS : YouTube.Kind.VIDEOS;
    async(() -> YouTube.search(query, k, 30), r -> {
      setStatus("Results for “" + query + "”");
      if (k == YouTube.Kind.CHANNELS) setBody(channelList(r.channels()));
      else if (k == YouTube.Kind.PLAYLISTS) setBody(playlistList(r.playlists()));
      else setBody(videoGrid(r.videos(), "No videos found."));
    }, e -> setBody(message("Search failed: " + e)));
  }

  private void showChannel(String id) {
    setBody(message("Loading channel…"));
    async(() -> YouTube.channel(id, 48), r -> {
      JPanel wrap = new JPanel(new BorderLayout(0, 14));
      wrap.setOpaque(false);
      wrap.add(channelHeader(r.channel(), r.description()), BorderLayout.NORTH);
      wrap.add(videoGrid(r.videos(), "This channel has no public videos."), BorderLayout.CENTER);
      setStatus(null);
      setBody(wrap);
    }, e -> setBody(message("Couldn't load the channel: " + e)));
  }

  private JComponent channelHeader(YouTube.ChannelItem ch, String description) {
    Theme.RoundedPanel p = new Theme.RoundedPanel(20, Theme.SURFACE);
    p.setLayout(new BorderLayout(16, 0));
    p.setBorder(Theme.pad(14, 16, 14, 16));
    p.add(avatar(ch.avatar(), ch.name(), 64), BorderLayout.WEST);
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel n = new JLabel(Theme.plain(ch.name())); n.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // from outside, never translated
    n.setFont(Theme.font(Font.BOLD, 22f));
    n.setForeground(Theme.TEXT);
    verified(n, ch.verified(), 18);
    text.add(n);
    String line = (ch.note() == null ? "" : ch.note());
    if (description != null && !description.isBlank()) {
      String d = description.replaceAll("\\s+", " ").trim();
      line = (line.isEmpty() ? "" : line + "  ·  ") + (d.length() > 180 ? d.substring(0, 180) + "…" : d);
    }
    if (!line.isEmpty()) {
      JLabel l = new JLabel(Theme.plain(line));
      l.setFont(Theme.font(Font.PLAIN, 13f));
      l.setForeground(Theme.TEXT_MUTED);
      text.add(Box.createVerticalStrut(4));
      text.add(l);
    }
    p.add(text, BorderLayout.CENTER);
    JPanel w = new JPanel(new GridBagLayout());
    w.setOpaque(false);
    w.add(subscribeButton(ch.id(), ch.name()));
    p.add(w, BorderLayout.EAST);
    return p;
  }

  private Theme.PillButton subscribeButton(String channelId, String name) {
    boolean subbed = store.isSubscribed(channelId);
    Theme.PillButton b = new Theme.PillButton(subbed ? "Subscribed" : "Subscribe",
        subbed ? Theme.PillButton.Style.OUTLINE : Theme.PillButton.Style.PRIMARY_GOLD).compact();
    if (subbed) b.withIcon(Theme.Icon.CHECK);
    b.addActionListener(e -> {
      boolean now = !store.isSubscribed(channelId);
      store.subscribe(channelId, name, now);
      feed = null;
      b.setText(now ? "Subscribed" : "Subscribe");
      setStatus(now ? "Subscribed to " + name : "Unsubscribed from " + name);
    });
    return b;
  }

  private void showPlaylist(String id) {
    setBody(message("Loading playlist…"));
    async(() -> YouTube.playlist(id, 200), r -> {
      setStatus(r.title() + "  ·  " + r.videos().size() + " videos");
      JPanel wrap = new JPanel(new BorderLayout(0, 12));
      wrap.setOpaque(false);
      JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
      bar.setOpaque(false);
      JLabel t = new JLabel(Theme.plain(r.title())); t.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // from outside, never translated
      t.setFont(Theme.font(Font.BOLD, 20f));
      t.setForeground(Theme.TEXT);
      bar.add(t);
      if (!r.videos().isEmpty()) {
        Theme.PillButton playAll = new Theme.PillButton("Play all", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.PLAY);
        playAll.addActionListener(e -> play(r.videos().get(0), r.videos(), -1, false, null));
        bar.add(playAll);
      }
      if (r.channel() != null) {
        Theme.PillButton ch = new Theme.PillButton(r.channel().name() == null ? "Channel" : r.channel().name(),
            Theme.PillButton.Style.OUTLINE).compact();
        ch.addActionListener(e -> go(new View("channel", r.channel().id(), r.channel().name(), null, null)));
        bar.add(ch);
      }
      wrap.add(bar, BorderLayout.NORTH);
      wrap.add(videoGrid(r.videos(), "This playlist is empty."), BorderLayout.CENTER);
      setBody(wrap);
    }, e -> setBody(message("Couldn't load the playlist: " + e)));
  }

  private JComponent channelsManager() {
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(4, 0, 40, 4));
    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    bar.setOpaque(false);
    bar.setAlignmentX(Component.LEFT_ALIGNMENT);
    Theme.PillButton imp = new Theme.PillButton("Import subscriptions…", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.DOWNLOAD);
    imp.addActionListener(e -> importSubscriptions());
    bar.add(imp);
    JLabel hint = new JLabel("NewPipe / LibreTube JSON export or Google Takeout subscriptions.csv");
    hint.setFont(Theme.font(Font.PLAIN, 12.5f));
    hint.setForeground(Theme.TEXT_MUTED);
    bar.add(hint);
    bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, bar.getPreferredSize().height));
    col.add(bar);
    col.add(Box.createVerticalStrut(14));
    List<YouTubeStore.Sub> subs = store.subscriptions();
    subs.sort(Comparator.comparing(s -> s.name().toLowerCase(Locale.ROOT)));
    if (subs.isEmpty()) col.add(message("You aren't subscribed to any channel yet."));
    for (YouTubeStore.Sub s : subs) {
      col.add(listRow(null, s.name(), false, "Channel", () -> go(new View("channel", s.channelId(), s.name(), null, null)),
          subscribeButton(s.channelId(), s.name())));
      col.add(Box.createVerticalStrut(6));
    }
    return Theme.modernScroll(col, false);
  }

  private void importSubscriptions() {
    Path f = FilePicker.openFile(app.frame, "Import YouTube subscriptions", null,
        "Subscriptions (*.json, *.csv, *.opml, *.xml)", "json", "csv", "opml", "xml");
    if (f == null) return;
    async(() -> {
      if (Files.size(f) > 32L * 1024 * 1024) throw new IOException("File too large");
      return YouTubeStore.parseImport(Files.readString(f, StandardCharsets.UTF_8));
    }, subs -> {
      int n = store.addAll(subs);
      feed = null;
      Dialogs.message(app.frame, Dialogs.Kind.INFO, "YouTube", "Imported " + n + " new subscription" + (n == 1 ? "" : "s")
          + " (" + subs.size() + " channels in the file).");
      render();
    }, e -> Dialogs.message(app.frame, Dialogs.Kind.ERROR, "YouTube", "Couldn't import: " + e));
  }

  // =========================================================================================================
  // Video page
  // =========================================================================================================

  void openVideo(YouTube.VideoItem v, List<YouTube.VideoItem> queue) {
    go(new View("video", v.id(), v.title(), v, queue));
  }

  private void showVideo(YouTube.VideoItem item, List<YouTube.VideoItem> queue) {
    if (!YtDlp.available()) {
      setBody(message("Video details and playback need yt-dlp."));
      return;
    }
    setBody(message("Loading “" + item.title() + "”…"));
    async(() -> YouTube.video(item.id()), v -> {
      setStatus(null);
      setBody(videoPage(v, queue == null ? List.of() : queue));
    }, e -> setBody(message("Couldn't load the video: " + e)));
  }

  private JComponent videoPage(YouTube.Video v, List<YouTube.VideoItem> queue) {
    JPanel split = new JPanel(new BorderLayout(28, 0));
    split.setOpaque(false);
    Theme.ScrollColumn main = new Theme.ScrollColumn();
    main.setBorder(Theme.pad(4, 0, 40, 8));

    YouTube.VideoItem item = v.item();
    YouTubeStore.HistoryEntry h = store.historyOf(v.id());
    double progress = h == null ? 0 : h.progress();
    JComponent hero = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int hh = getHeight();
        paintThumb(g2, v.thumbnail(), 0, 0, w, hh, 22);
        g2.setColor(new Color(0, 0, 0, 120));
        g2.fillOval(w / 2 - 40, hh / 2 - 40, 80, 80);
        Theme.drawIcon(g2, Theme.Icon.PLAY, w / 2.0 - 17, hh / 2.0 - 17, 34, Color.WHITE);
        if (progress > 0 && progress < 1) {
          g2.setClip(new RoundRectangle2D.Float(0, 0, w, hh, 22, 22));
          g2.setColor(new Color(255, 255, 255, 70));
          g2.fillRect(0, hh - 6, w, 6);
          g2.setColor(Theme.GOLD);
          g2.fillRect(0, hh - 6, (int) (w * progress), 6);
        }
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() {
        int w = Math.min(960, Math.max(480, getParent() == null ? 800 : getParent().getWidth() - 20));
        return new Dimension(w, w * 9 / 16);
      }
      @Override public Dimension getMaximumSize() { return getPreferredSize(); }
    };
    hero.setAlignmentX(Component.LEFT_ALIGNMENT);
    hero.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    hero.setToolTipText("Play");
    hero.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { play(item, queue, -1, false, null); }
    });
    main.add(hero);
    main.add(Box.createVerticalStrut(16));

    JLabel title = new JLabel("<html>" + esc(v.title()) + "</html>");
    title.setFont(Theme.font(Font.BOLD, 22f));
    title.setForeground(Theme.TEXT);
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    main.add(title);
    main.add(Box.createVerticalStrut(8));

    StringBuilder stats = new StringBuilder();
    if (v.live()) stats.append("LIVE");
    if (v.views() >= 0) stats.append(stats.length() > 0 ? "  ·  " : "").append(YouTube.count(v.views())).append(" views");
    String d = YouTube.date(v.uploadDate());
    if (!d.isEmpty()) stats.append("  ·  ").append(d);
    if (v.likes() >= 0) stats.append("  ·  ").append(YouTube.count(v.likes())).append(" likes");
    if (v.durationSec() > 0) stats.append("  ·  ").append(YouTube.duration(v.durationSec()));
    JLabel st = new JLabel(stats.toString());
    st.setFont(Theme.font(Font.PLAIN, 14f));
    st.setForeground(Theme.TEXT_MUTED);
    st.setAlignmentX(Component.LEFT_ALIGNMENT);
    main.add(st);
    if ("true".equalsIgnoreCase(app.prefs.getProperty("yt.ryd", "false"))) {
      io.execute(() -> {
        try {
          Map<String, Object> m = Json.obj(Json.parse(new String(StremioAddons.fetchBytes(
              "https://returnyoutubedislikeapi.com/votes?videoId=" + v.id(), "application/json", 64 * 1024), StandardCharsets.UTF_8)));
          Long dis = Json.num(m, "dislikes");
          if (dis != null) SwingUtilities.invokeLater(() -> st.setText(st.getText() + "  ·  " + YouTube.count(dis)
              + " dislikes (est.)"));
        } catch (IOException | Json.ParseException ignored) {
          // optional
        }
      });
    }
    main.add(Box.createVerticalStrut(14));

    JPanel chRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    chRow.setOpaque(false);
    chRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel ch = new JLabel(Theme.plain(v.channel()));
    ch.setFont(Theme.font(Font.BOLD, 16f));
    ch.setForeground(Theme.TEXT);
    verified(ch, v.verified(), 15);
    if (v.channelId() != null) {
      ch.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      ch.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { go(new View("channel", v.channelId(), v.channel(), null, null)); }
      });
      chRow.add(ch);
      chRow.add(subscribeButton(v.channelId(), v.channel()));
    } else {
      chRow.add(ch);
    }
    chRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, chRow.getPreferredSize().height));
    main.add(chRow);
    main.add(Box.createVerticalStrut(14));

    JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    actions.setOpaque(false);
    actions.setAlignmentX(Component.LEFT_ALIGNMENT);
    boolean resume = h != null && h.position() > 10 && progress < 0.95 && !v.live();
    Theme.PillButton play = new Theme.PillButton(resume ? "Resume " + YouTube.duration((long) h.position()) : "Play",
        Theme.PillButton.Style.PRIMARY_GOLD).withIcon(Theme.Icon.PLAY);
    play.addActionListener(e -> play(item, queue, -1, false, null));
    actions.add(play);
    if (resume) {
      Theme.PillButton fromStart = new Theme.PillButton("From start", Theme.PillButton.Style.OUTLINE).compact();
      fromStart.addActionListener(e -> play(item, queue, 0, false, null));
      actions.add(fromStart);
    }
    Theme.PillButton audio = new Theme.PillButton("Audio only", Theme.PillButton.Style.OUTLINE).compact();
    audio.addActionListener(e -> play(item, queue, -1, true, null));
    actions.add(audio);
    boolean later = store.inWatchLater(v.id());
    Theme.PillButton wl = new Theme.PillButton(later ? "In Watch later" : "Watch later", Theme.PillButton.Style.OUTLINE).compact();
    if (later) wl.withIcon(Theme.Icon.CHECK);
    wl.addActionListener(e -> {
      boolean now = !store.inWatchLater(v.id());
      store.setWatchLater(item, now);
      wl.setText(now ? "In Watch later" : "Watch later");
    });
    actions.add(wl);
    if (!v.live()) {
      Theme.PillButton dl = new Theme.PillButton("Download", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.DOWNLOAD);
      dl.addActionListener(e -> openDownloadDialog(item, null, null));
      actions.add(dl);
    }
    Theme.PillButton web = new Theme.PillButton("YouTube", Theme.PillButton.Style.SUBTLE).compact().withIcon(Theme.Icon.EXTERNAL);
    web.setToolTipText("Open on youtube.com");
    web.addActionListener(e -> AutoUpdateClient.openUrl(YouTube.watchUrl(v.id())));
    actions.add(web);
    actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, actions.getPreferredSize().height));
    main.add(actions);
    main.add(Box.createVerticalStrut(18));

    if (!v.chapters().isEmpty()) {
      main.add(app.sectionLabel("Chapters"));
      main.add(Box.createVerticalStrut(6));
      JPanel chs = new JPanel(new WrapFlow(FlowLayout.LEFT, 8, 8));
      chs.setOpaque(false);
      chs.setAlignmentX(Component.LEFT_ALIGNMENT);
      for (YouTube.Chapter c : v.chapters()) {
        Theme.ChipButton b = new Theme.ChipButton(YouTube.duration((long) c.start()) + "  " + c.title(), false);
        b.setFont(Theme.font(Font.PLAIN, 12.5f));
        b.addActionListener(e -> play(item, queue, c.start(), false, null));
        chs.add(b);
      }
      main.add(chs);
      main.add(Box.createVerticalStrut(16));
    }

    if (!v.description().isBlank()) {
      main.add(app.sectionLabel("Description"));
      main.add(Box.createVerticalStrut(6));
      main.add(descriptionPane(v.description(), sec -> play(item, queue, sec, false, null)));
    }

    split.add(Theme.modernScroll(main, false), BorderLayout.CENTER);

    // side: queue (playlist / list it came from) or more from the channel
    Theme.ScrollColumn side = new Theme.ScrollColumn();
    side.setBorder(Theme.pad(4, 0, 40, 4));
    JScrollPane sideScroll = Theme.modernScroll(side, false);
    sideScroll.setPreferredSize(Theme.dim(400, 10));
    List<YouTube.VideoItem> rest = new ArrayList<>();
    boolean after = false;
    for (YouTube.VideoItem q : queue) {
      if (after) rest.add(q);
      if (q.id().equals(v.id())) after = true;
    }
    if (!rest.isEmpty()) {
      side.add(app.sectionLabel("Up next"));
      side.add(Box.createVerticalStrut(8));
      for (YouTube.VideoItem q : rest.subList(0, Math.min(40, rest.size()))) {
        side.add(compactRow(q, queue));
        side.add(Box.createVerticalStrut(6));
      }
    } else if (v.channelId() != null) {
      side.add(app.sectionLabel("More from " + v.channel()));
      side.add(Box.createVerticalStrut(8));
      JLabel loading = new JLabel("Loading…");
      loading.setForeground(Theme.TEXT_MUTED);
      side.add(loading);
      async(() -> YouTube.channel(v.channelId(), 20), r -> {
        side.remove(loading);
        List<YouTube.VideoItem> more = new ArrayList<>();
        for (YouTube.VideoItem x : r.videos()) if (!x.id().equals(v.id())) more.add(x);
        for (YouTube.VideoItem x : more) {
          side.add(compactRow(x, more));
          side.add(Box.createVerticalStrut(6));
        }
        side.revalidate();
        side.repaint();
      }, e -> loading.setText("Couldn't load: " + e));
    }
    split.add(sideScroll, BorderLayout.EAST);
    return split;
  }

  private static final Pattern TIMESTAMP = Pattern.compile("(?<![\\d:])((?:\\d{1,2}:)?\\d{1,2}:\\d{2})(?![\\d:])");
  private static final Pattern LINK = Pattern.compile("https?://[^\\s<>\"]+");

  /** Description with clickable timestamps (seek) and links (browser). */
  private JComponent descriptionPane(String text, Consumer<Double> seek) {
    StringBuilder html = new StringBuilder();
    String color = String.format("#%06x", Theme.TEXT.getRGB() & 0xffffff);
    String link = String.format("#%06x", Theme.GOLD.getRGB() & 0xffffff);
    html.append("<html><body style='font-family:sans-serif;font-size:11pt;color:").append(color).append("'>");
    String[] lines = text.split("\\R", -1);
    for (int li = 0; li < lines.length && li < 400; li++) {
      String line = lines[li];
      Matcher m = Pattern.compile(TIMESTAMP.pattern() + "|" + LINK.pattern()).matcher(line);
      int last = 0;
      while (m.find()) {
        html.append(esc(line.substring(last, m.start())));
        String tok = m.group();
        if (m.group(1) != null) {
          html.append("<a style='color:").append(link).append("' href='t:").append(seconds(tok)).append("'>").append(esc(tok)).append("</a>");
        } else {
          html.append("<a style='color:").append(link).append("' href='").append(esc(tok)).append("'>").append(esc(tok)).append("</a>");
        }
        last = m.end();
      }
      html.append(esc(line.substring(last))).append("<br>");
    }
    html.append("</body></html>");
    JEditorPane p = new JEditorPane("text/html", html.toString());
    p.setEditable(false);
    p.setOpaque(false);
    p.setBorder(Theme.pad(0, 2, 0, 0));
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    p.addHyperlinkListener(e -> {
      if (e.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;
      String d = e.getDescription();
      if (d != null && d.startsWith("t:")) {
        seek.accept(Double.parseDouble(d.substring(2)));
      } else if (d != null && (d.startsWith("https://") || d.startsWith("http://"))) {
        String id = YouTube.videoIdOf(d);
        if (id != null) openVideo(new YouTube.VideoItem(id, "YouTube video", null, null, null, -1, -1, null, false), List.of());
        else AutoUpdateClient.openUrl(d);
      }
    });
    return p;
  }

  static double seconds(String ts) {
    String[] p = ts.split(":");
    double s = 0;
    for (String x : p) s = s * 60 + Integer.parseInt(x);
    return s;
  }

  static String esc(String s) {
    return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;").replace("\"", "&quot;");
  }

  /** ISO 639-2/T ("tur", "por-br") to the two-letter code YouTube uses ("tr", "pt"); null when unknown. */
  static String twoLetter(String iso3) {
    String base = iso3 == null ? "" : iso3.split("-")[0];
    if (base.length() == 2) return base;
    for (String lang : Locale.getISOLanguages()) {
      try {
        if (new Locale(lang).getISO3Language().equals(base)) return lang;
      } catch (java.util.MissingResourceException ignored) {
        // no 3-letter code
      }
    }
    return null;
  }

  /** FlowLayout that wraps inside a BoxLayout column (reports the wrapped height). */
  private static final class WrapFlow extends FlowLayout {
    WrapFlow(int align, int h, int v) { super(align, h, v); }

    @Override public Dimension preferredLayoutSize(Container target) {
      int maxW = target.getParent() != null && target.getParent().getWidth() > 0 ? target.getParent().getWidth() : 800;
      int x = 0;
      int y = getVgap();
      int rowH = 0;
      for (Component c : target.getComponents()) {
        Dimension d = c.getPreferredSize();
        if (x > 0 && x + d.width + getHgap() > maxW) {
          y += rowH + getVgap();
          x = 0;
          rowH = 0;
        }
        x += d.width + getHgap();
        rowH = Math.max(rowH, d.height);
      }
      return new Dimension(maxW, y + rowH + getVgap());
    }
  }

  // =========================================================================================================
  // Lists and cards
  // =========================================================================================================

  private JComponent videoGrid(List<YouTube.VideoItem> videos, String empty) {
    if (videos == null || videos.isEmpty()) return message(empty);
    Theme.WrapGrid grid = new Theme.WrapGrid(300, 262, 20);
    grid.setBorder(Theme.pad(6, 0, 40, 4));
    for (YouTube.VideoItem v : videos) grid.add(videoCard(v, videos));
    return Theme.modernScroll(grid, false);
  }

  private JComponent videoCard(YouTube.VideoItem v, List<YouTube.VideoItem> list) {
    final boolean[] hov = {false};
    YouTubeStore.HistoryEntry h = store.historyOf(v.id());
    double progress = h == null ? 0 : h.progress();
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int th = w * 9 / 16;
        paintThumb(g2, v.thumbnail(), 0, 0, w, th, 16);
        Shape clip = new RoundRectangle2D.Float(0, 0, w, th, 16, 16);
        Graphics2D a = (Graphics2D) g2.create();
        a.clip(clip);
        String badge = v.live() ? "LIVE" : YouTube.duration(v.durationSec());
        if (!badge.isEmpty()) {
          a.setFont(Theme.font(Font.BOLD, 12f));
          FontMetrics fm = a.getFontMetrics();
          int bw = fm.stringWidth(badge) + 12;
          a.setColor(v.live() ? new Color(204, 0, 0, 220) : new Color(0, 0, 0, 190));
          a.fillRoundRect(w - bw - 8, th - 28, bw, 20, 8, 8);
          a.setColor(Color.WHITE);
          a.drawString(badge, w - bw - 2, th - 14);
        }
        if (progress > 0) {
          a.setColor(new Color(255, 255, 255, 70));
          a.fillRect(0, th - 4, w, 4);
          a.setColor(Theme.GOLD);
          a.fillRect(0, th - 4, (int) (w * Math.min(1, progress)), 4);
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
        List<String> lines = wrap(v.title(), tf, w - 4, 2);
        for (String l : lines) {
          g2.drawString(l, 2, y);
          y += tf.getHeight();
        }
        g2.setFont(Theme.font(Font.PLAIN, 12.5f));
        FontMetrics mf = g2.getFontMetrics();
        g2.setColor(Theme.TEXT_MUTED);
        String channel = CosmiStream.ellipsize(v.channel() == null ? "" : v.channel(), mf, w - 24);
        y += 2;
        g2.drawString(channel, 2, y);
        if (Boolean.TRUE.equals(v.verified())) {
          Theme.drawIcon(g2, Theme.Icon.CHECK, 6 + mf.stringWidth(channel), y - mf.getAscent() + 1, 13, Theme.TEXT_MUTED);
        }
        StringBuilder meta = new StringBuilder();
        if (v.views() >= 0) meta.append(YouTube.count(v.views())).append(" views");
        String d = YouTube.date(v.published());
        if (!d.isEmpty()) meta.append(meta.length() > 0 ? "  ·  " : "").append(d);
        g2.drawString(CosmiStream.ellipsize(meta.toString(), mf, w - 4), 2, y + mf.getHeight());
        g2.dispose();
      }
    };
    TvPop.attach(c, TvPop.WIDE, false, () -> new Rectangle(0, 0, c.getWidth(), c.getWidth() * 9 / 16));
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(v.title());
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isRightMouseButton(e)) {
          JPopupMenu m = new Theme.ContextMenu();
          JMenuItem p = new Theme.MenuItem("Play");
          p.addActionListener(x -> play(v, list, -1, false, null));
          JMenuItem a = new Theme.MenuItem("Play audio only");
          a.addActionListener(x -> play(v, list, -1, true, null));
          JMenuItem wl = new Theme.MenuItem(store.inWatchLater(v.id()) ? "Remove from Watch later" : "Watch later");
          wl.addActionListener(x -> store.setWatchLater(v, !store.inWatchLater(v.id())));
          JMenuItem dl = new Theme.MenuItem("Download…");
          dl.addActionListener(x -> openDownloadDialog(v, null, null));
          m.add(p);
          m.add(a);
          m.add(wl);
          m.add(dl);
          if (v.channelId() != null) {
            JMenuItem chn = new Theme.MenuItem("Open channel");
            chn.addActionListener(x -> go(new View("channel", v.channelId(), v.channel(), null, null)));
            m.add(chn);
          }
          m.show(c, e.getX(), e.getY());
          return;
        }
        openVideo(v, list);
      }
    });
    return c;
  }

  private JComponent compactRow(YouTube.VideoItem v, List<YouTube.VideoItem> list) {
    final boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int h = getHeight();
        int tw = h * 16 / 9;
        if (hov[0]) {
          g2.setColor(Theme.alpha(Theme.TEXT, 16));
          g2.fillRoundRect(0, 0, getWidth(), h, 12, 12);
        }
        paintThumb(g2, v.thumbnail(), 0, 0, tw, h, 10);
        if (v.durationSec() > 0) {
          String b = YouTube.duration(v.durationSec());
          g2.setFont(Theme.font(Font.BOLD, 10.5f));
          FontMetrics fm = g2.getFontMetrics();
          int bw = fm.stringWidth(b) + 8;
          g2.setColor(new Color(0, 0, 0, 190));
          g2.fillRoundRect(tw - bw - 4, h - 20, bw, 16, 6, 6);
          g2.setColor(Color.WHITE);
          g2.drawString(b, tw - bw, h - 8);
        }
        g2.setFont(Theme.font(Font.BOLD, 13f));
        FontMetrics tf = g2.getFontMetrics();
        int x = tw + 12;
        int y = 4 + tf.getAscent();
        g2.setColor(Theme.TEXT);
        for (String l : wrap(v.title(), tf, getWidth() - x - 4, 2)) {
          g2.drawString(l, x, y);
          y += tf.getHeight();
        }
        g2.setFont(Theme.font(Font.PLAIN, 11.5f));
        g2.setColor(Theme.TEXT_MUTED);
        FontMetrics mf = g2.getFontMetrics();
        String meta = (v.channel() == null ? "" : v.channel()) + (v.views() >= 0 ? "  ·  " + YouTube.count(v.views()) + " views" : "");
        g2.drawString(CosmiStream.ellipsize(meta, mf, getWidth() - x - 4), x, y + 2);
        g2.dispose();
      }
    };
    c.setPreferredSize(Theme.dim(380, 84));
    c.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(84)));
    c.setAlignmentX(Component.LEFT_ALIGNMENT);
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.setToolTipText(v.title());
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { openVideo(v, list); }
    });
    return c;
  }

  private JComponent channelList(List<YouTube.ChannelItem> channels) {
    if (channels.isEmpty()) return message("No channels found.");
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(4, 0, 40, 4));
    for (YouTube.ChannelItem ch : channels) {
      col.add(listRow(ch.avatar(), ch.name(), Boolean.TRUE.equals(ch.verified()),
          ch.note() == null ? "Channel" : ch.note(), () -> go(new View("channel", ch.id(), ch.name(), null, null)),
          subscribeButton(ch.id(), ch.name())));
      col.add(Box.createVerticalStrut(8));
    }
    return Theme.modernScroll(col, false);
  }

  private JComponent playlistList(List<YouTube.PlaylistItem> lists) {
    if (lists.isEmpty()) return message("No playlists found.");
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(4, 0, 40, 4));
    for (YouTube.PlaylistItem p : lists) {
      String sub = (p.channel() == null ? "Playlist" : p.channel()) + (p.count() > 0 ? "  ·  " + p.count() + " videos" : "");
      col.add(listRow(p.thumbnail(), p.title(), false, sub, () -> go(new View("playlist", p.id(), p.title(), null, null)), null));
      col.add(Box.createVerticalStrut(8));
    }
    return Theme.modernScroll(col, false);
  }

  /** Puts the "verified channel" check mark after a label's text (drawn: UI fonts often lack U+2713). */
  static void verified(JLabel l, Boolean verified, int size) {
    if (!Boolean.TRUE.equals(verified)) return;
    l.setIcon(Theme.icon(Theme.Icon.CHECK, size, Theme.TEXT_MUTED));
    l.setHorizontalTextPosition(SwingConstants.LEFT);
    l.setIconTextGap(6);
    l.setToolTipText("Verified channel");
  }

  private JComponent listRow(String image, String title, boolean verifiedChannel, String sub, Runnable open, JComponent action) {
    Theme.RoundedPanel row = new Theme.RoundedPanel(18, Theme.SURFACE);
    row.setLayout(new BorderLayout(16, 0));
    row.setBorder(Theme.pad(10, 12, 10, 16));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    row.add(avatar(image, title, 52), BorderLayout.WEST);
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel t = new JLabel(Theme.plain(title)); t.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // from outside, never translated
    t.setFont(Theme.font(Font.BOLD, 15.5f));
    t.setForeground(Theme.TEXT);
    verified(t, verifiedChannel, 14);
    JLabel s = new JLabel(Theme.plain(sub));
    s.setFont(Theme.font(Font.PLAIN, 12.5f));
    s.setForeground(Theme.TEXT_MUTED);
    text.add(Box.createVerticalGlue());
    text.add(t);
    text.add(Box.createVerticalStrut(3));
    text.add(s);
    text.add(Box.createVerticalGlue());
    row.add(text, BorderLayout.CENTER);
    if (action != null) {
      JPanel w = new JPanel(new GridBagLayout());
      w.setOpaque(false);
      w.add(action);
      row.add(w, BorderLayout.EAST);
    }
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(74)));
    row.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { row.setColors(Theme.SURFACE_ALT, null, null); }
      @Override public void mouseExited(MouseEvent e) { row.setColors(Theme.SURFACE, null, null); }
      @Override public void mouseClicked(MouseEvent e) { open.run(); }
    });
    return row;
  }

  private static JComponent avatar(String url, String name, int size) {
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        BufferedImage img = Artwork.get(url);
        g2.clip(new java.awt.geom.Ellipse2D.Float(0, 0, size, size));
        if (img != null) {
          double sc = Math.max(size / (double) img.getWidth(), size / (double) img.getHeight());
          int w = (int) (img.getWidth() * sc);
          int h = (int) (img.getHeight() * sc);
          g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
          g2.drawImage(img, (size - w) / 2, (size - h) / 2, w, h, null);
        } else {
          g2.setColor(Theme.alpha(Theme.GOLD, 60));
          g2.fillRect(0, 0, size, size);
          g2.setColor(Theme.TEXT);
          g2.setFont(Theme.font(Font.BOLD, size * 0.42f));
          String ch = name == null || name.isBlank() ? "?" : name.trim().substring(0, 1).toUpperCase(Locale.ROOT);
          FontMetrics fm = g2.getFontMetrics();
          g2.drawString(ch, (size - fm.stringWidth(ch)) / 2f, (size + fm.getAscent() - fm.getDescent()) / 2f);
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

  /** Cover-crops the (async-loaded) image into a rounded rectangle; a dark placeholder until it arrives. */
  static void paintThumb(Graphics2D g2, String url, int x, int y, int w, int h, int arc) {
    Graphics2D g = (Graphics2D) g2.create();
    g.clip(new RoundRectangle2D.Float(x, y, w, h, arc, arc));
    g.setColor(Theme.alpha(Theme.TEXT, 22));
    g.fillRect(x, y, w, h);
    BufferedImage img = Artwork.get(url);
    if (img != null) {
      double sc = Math.max(w / (double) img.getWidth(), h / (double) img.getHeight());
      int iw = (int) Math.ceil(img.getWidth() * sc);
      int ih = (int) Math.ceil(img.getHeight() * sc);
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.drawImage(img, x + (w - iw) / 2, y + (h - ih) / 2, iw, ih, null);
    }
    g.dispose();
  }

  static List<String> wrap(String text, FontMetrics fm, int width, int maxLines) {
    List<String> out = new ArrayList<>();
    String[] words = text.split("\\s+");
    StringBuilder line = new StringBuilder();
    for (int i = 0; i < words.length; i++) {
      String candidate = line.length() == 0 ? words[i] : line + " " + words[i];
      if (fm.stringWidth(candidate) <= width || line.length() == 0) {
        line = new StringBuilder(candidate);
      } else {
        out.add(line.toString());
        line = new StringBuilder(words[i]);
        if (out.size() == maxLines - 1) {
          StringBuilder rest = new StringBuilder(line);
          for (int k = i + 1; k < words.length; k++) rest.append(' ').append(words[k]);
          out.add(CosmiStream.ellipsize(rest.toString(), fm, width));
          return out;
        }
      }
    }
    if (line.length() > 0) out.add(CosmiStream.ellipsize(line.toString(), fm, width));
    return out;
  }

  // =========================================================================================================
  // Playback
  // =========================================================================================================

  /**
   * Resolves {@code v} with yt-dlp and plays it in the embedded player.
   *
   * @param start seconds; negative = resume from the local history
   * @param media for official episodes of a catalog title (Trakt scrobbling, online subtitles); may be null
   */
  void play(YouTube.VideoItem v, List<YouTube.VideoItem> queue, double start, boolean audioOnly, PlayerOverlay.Media media) {
    play(v, queue, start, audioOnly, media, null);
  }

  /** As above; {@code title} is the context of the Details title this video is a source of. */
  void play(YouTube.VideoItem v, List<YouTube.VideoItem> queue, double start, boolean audioOnly, PlayerOverlay.Media media,
            PlayerOverlay.Context title) {
    if (!YtDlp.available()) {
      offerInstall(null);
      return;
    }
    JDialog dlg = busyDialog("Opening “" + v.title() + "”…");
    boolean[] cancelled = {false};
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosed(java.awt.event.WindowEvent e) { cancelled[0] = true; }
    });
    double from = title != null && title.resumePosition() > 0 ? title.resumePosition() : start;
    YouTubePlayback.Host host = (next, q) -> play(next, q, -1, false, null);
    io.execute(() -> {
      YouTubePlayback.Prepared p = null;
      String err = null;
      try {
        p = YouTubePlayback.prepare(v.id(), queue, store, app.prefs, io, host, media, audioOnly, from);
      } catch (IOException | RuntimeException ex) {
        err = ex.getMessage() != null ? ex.getMessage() : ex.toString();
      }
      YouTubePlayback.Prepared prepared = p;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        boolean wasCancelled = cancelled[0];
        dlg.dispose();
        if (wasCancelled) return;
        if (error != null) {
          app.showError("Couldn't play this video:\n" + error);
          return;
        }
        if (title != null) prepared.context().mirror = title;
        app.playInApp(prepared.title(), prepared.subtitle(), prepared.source(), null, prepared.context());
      });
    });
    dlg.setVisible(true);
  }

  private JDialog busyDialog(String text) {
    // "Opening “Title”…" → caption OPENING over the title; anything else is the title alone.
    String caption = null;
    String title = text;
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^Opening “(.*)”…$").matcher(text);
    if (m.matches()) {
      caption = "Opening";
      title = m.group(1);
    }
    return busyCard(app, caption, title, text.startsWith("Installing") ? Theme.Icon.DOWNLOAD : Theme.Icon.PLAY);
  }

  /**
   * A floating card while something loads: a rounded panel over the window (rounded window shape where the
   * system allows it), an accent icon badge, a small caption over the title, a sliding accent bar and Cancel.
   * Closing it (Cancel / Escape) fires the dialog's windowClosed.
   */
  static JDialog busyCard(CosmiStream app, String caption, String title, Theme.Icon icon) {
    JDialog dlg = new JDialog(app.frame, "CosmiStream", false);
    dlg.setUndecorated(true);
    dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    int radius = Theme.s(22);
    javax.swing.Timer[] animOut = new javax.swing.Timer[1];
    JPanel root = busyCardPanel(caption, title, icon, radius, dlg::dispose, animOut);
    javax.swing.Timer anim = animOut[0];
    dlg.setContentPane(root);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
    dlg.pack();
    dlg.setSize(Math.max(Theme.s(440), Math.min(Theme.s(640), dlg.getWidth())), dlg.getHeight());
    // Rounded corners: shape the window to the card (where shaped windows work), else the square corners show
    // the page colour behind the card.
    try {
      if (java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
          .isWindowTranslucencySupported(java.awt.GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) {
        dlg.setShape(new java.awt.geom.RoundRectangle2D.Float(0, 0, dlg.getWidth(), dlg.getHeight(), radius, radius));
      }
    } catch (RuntimeException ignored) {
      // square card
    }
    dlg.setLocationRelativeTo(app.frame);
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowOpened(java.awt.event.WindowEvent e) { anim.start(); }
      @Override public void windowClosed(java.awt.event.WindowEvent e) { anim.stop(); }
    });
    return dlg;
  }

  /** The busy card's content (see {@link #busyCard}); {@code animOut[0]} receives its bar animation timer. */
  static JPanel busyCardPanel(String caption, String title, Theme.Icon icon, int radius, Runnable onCancel,
                              javax.swing.Timer[] animOut) {
    Theme.RoundedPanel body = new Theme.RoundedPanel(radius,
        Theme.SURFACE_ALT, Theme.SURFACE, Theme.alpha(Theme.TEXT, 34));
    body.setLayout(new BorderLayout(Theme.s(14), 0));
    body.setBorder(Theme.pad(16, 16, 16, 16));

    // accent badge with the icon
    JComponent badge = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int d = Math.min(getWidth(), getHeight());
        g2.setPaint(new GradientPaint(0, 0, Theme.GOLD_BRIGHT, d, d, Theme.GOLD));
        g2.fill(new java.awt.geom.RoundRectangle2D.Float(0, (getHeight() - d) / 2f, d, d, d * 0.42f, d * 0.42f));
        javax.swing.Icon ic = Theme.icon(icon, Math.round(d * 0.46f), Theme.NAVY_TEXT);
        ic.paintIcon(this, g2, (d - ic.getIconWidth()) / 2, (getHeight() - ic.getIconHeight()) / 2);
        g2.dispose();
      }
    };
    badge.setPreferredSize(Theme.dim(46, 46));
    JPanel badgeWrap = new JPanel(new GridBagLayout());
    badgeWrap.setOpaque(false);
    badgeWrap.add(badge);

    JPanel mid = new JPanel();
    mid.setOpaque(false);
    mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));
    if (caption != null) {
      JLabel cap = new JLabel(I18n.t(caption).toUpperCase(java.util.Locale.ROOT));
      cap.setFont(Theme.tracked(Font.BOLD, 11f, 0.08f));
      cap.setForeground(Theme.GOLD);
      cap.setAlignmentX(Component.LEFT_ALIGNMENT);
      mid.add(cap);
      mid.add(Box.createVerticalStrut(Theme.s(3)));
    }
    JLabel tl = new JLabel(Theme.plain(title)) {
      @Override public Dimension getPreferredSize() {
        Dimension d = super.getPreferredSize();
        return new Dimension(Math.min(d.width, Theme.s(380)), d.height); // long titles end in "…"
      }
    };
    tl.setToolTipText(title);
    tl.setFont(Theme.font(Font.BOLD, 15f));
    tl.setForeground(Theme.TEXT);
    tl.setAlignmentX(Component.LEFT_ALIGNMENT);
    mid.add(tl);
    mid.add(Box.createVerticalStrut(Theme.s(10)));
    int[] tick = {0};
    JComponent bar = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        java.awt.geom.RoundRectangle2D track = new java.awt.geom.RoundRectangle2D.Float(0, 0, w, h, h, h);
        g2.setColor(Theme.alpha(Theme.TEXT, 26));
        g2.fill(track);
        g2.setClip(track);
        int seg = Math.max(Theme.s(60), w / 3);
        // ease in and out across the track
        double t = (tick[0] % 90) / 90.0;
        double e = t < 0.5 ? 2 * t * t : 1 - Math.pow(-2 * t + 2, 2) / 2;
        int pos = (int) Math.round(e * (w + seg)) - seg;
        g2.setPaint(new GradientPaint(pos, 0, Theme.GOLD, pos + seg, 0, Theme.GOLD_BRIGHT));
        g2.fill(new java.awt.geom.RoundRectangle2D.Float(pos, 0, seg, h, h, h));
        g2.dispose();
      }
    };
    bar.setPreferredSize(new Dimension(Theme.s(300), Theme.s(6)));
    bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(6)));
    bar.setAlignmentX(Component.LEFT_ALIGNMENT);
    mid.add(bar);
    animOut[0] = new javax.swing.Timer(16, e -> {
      tick[0]++;
      bar.repaint();
    });

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> onCancel.run());
    JPanel cancelWrap = new JPanel(new GridBagLayout());
    cancelWrap.setOpaque(false);
    cancelWrap.add(cancel);

    body.add(badgeWrap, BorderLayout.WEST);
    body.add(mid, BorderLayout.CENTER);
    body.add(cancelWrap, BorderLayout.EAST);
    JPanel root = new JPanel(new BorderLayout());
    root.setBackground(Theme.BG);
    root.add(body);
    return root;
  }

  /** Asks before downloading the official yt-dlp binary (checksum-verified) into the config dir. */
  void offerInstall(Runnable after) {
    String msg = YtDlp.installHint() + "\n\nDownload the official yt-dlp now?\n"
        + "Source: " + YtDlp.RELEASE_BASE + YtDlp.releaseAsset() + "\n"
        + "It is verified against the release's SHA2-256SUMS and saved to:\n" + YtDlp.installedBinary()
        + (YtDlp.needsPython() ? "\n(This build needs python3; " : "\n(") + "yt-dlp is free software under the Unlicense.)";
    if (!Dialogs.confirm(app.frame, Dialogs.Kind.QUESTION, "Install yt-dlp", msg, "Install")) return;
    JDialog dlg = busyDialog("Installing yt-dlp…");
    io.execute(() -> {
      String result;
      boolean ok;
      try {
        result = "Installed yt-dlp " + YtDlp.installOfficial(s -> { });
        ok = true;
      } catch (IOException ex) {
        result = "Couldn't install yt-dlp: " + ex.getMessage();
        ok = false;
      }
      String r = result;
      boolean good = ok;
      SwingUtilities.invokeLater(() -> {
        dlg.dispose();
        Dialogs.message(app.frame, good ? Dialogs.Kind.INFO : Dialogs.Kind.ERROR, "yt-dlp", r);
        if (after != null) after.run();
      });
    });
    dlg.setVisible(true);
  }

  // =========================================================================================================
  // Downloads
  // =========================================================================================================

  /** Download options dialog; adds a yt-dlp download to the Downloads page. */
  void openDownloadDialog(YouTube.VideoItem v, String mediaId, String episodeCode) {
    if (!YtDlp.available()) {
      offerInstall(null);
      return;
    }
    boolean ffmpeg = YtDlp.ffmpegAvailable();
    JDialog dlg = new JDialog(app.frame, "Download", true);
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(18, 20, 16, 20));
    JPanel bodyPanel = new JPanel(new BorderLayout());
    bodyPanel.setBackground(Theme.BG);
    JLabel head = new JLabel("<html><b>Download</b><br>" + esc(v.title()) + "</html>");
    head.setFont(Theme.font(Font.PLAIN, 15f));
    head.setForeground(Theme.TEXT);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    col.add(head);
    col.add(Box.createVerticalStrut(14));
    Theme.RoundedPanel card = app.settingsCard(col, "Options");
    String[] mode = {app.prefs.getProperty("yt.dl.mode", "Video")};
    String[] height = {app.prefs.getProperty("yt.dl.height", "1080p")};
    String[] container = {app.prefs.getProperty("yt.dl.container", "mkv")};
    String[] audioFmt = {app.prefs.getProperty("yt.dl.audio", "m4a")};
    boolean[] subs = {true};
    boolean[] chapters = {true};
    boolean[] thumb = {true};
    app.addRow(card, app.settingsRow("Type", "Video with sound, or the audio track only",
        app.choiceValue(new String[]{"Video", "Audio only"}, mode[0], x -> mode[0] = x)));
    app.addRow(card, app.settingsRow("Video quality", "Highest quality up to this resolution",
        app.choiceValue(new String[]{"Best", "1080p", "720p", "480p"}, height[0], x -> height[0] = x)));
    app.addRow(card, app.settingsRow("Container", ffmpeg ? "Video + audio are merged with ffmpeg" : "Needs ffmpeg (not found)",
        app.choiceValue(new String[]{"mkv", "mp4"}, container[0], x -> container[0] = x)));
    app.addRow(card, app.settingsRow("Audio format", ffmpeg ? "For “Audio only” (converted with ffmpeg)" : "Without ffmpeg: the original m4a",
        app.choiceValue(new String[]{"m4a", "opus", "mp3"}, audioFmt[0], x -> audioFmt[0] = x)));
    List<String> pref = OnlineSubtitles.preferredLanguages(app.prefs);
    List<String> codes = new ArrayList<>();
    for (String p : pref) {
      String c = twoLetter(p);
      if (c != null && !codes.contains(c)) codes.add(c);
    }
    String subLangs = String.join(",", codes);
    app.addRow(card, app.settingsRow("Embed subtitles", "YouTube captions in " + (codes.isEmpty() ? "your languages" : subLangs),
        new Theme.ToggleSwitch(true, on -> subs[0] = on)));
    app.addRow(card, app.settingsRow("Embed chapters", "Chapter marks from the description", new Theme.ToggleSwitch(true, on -> chapters[0] = on)));
    app.addRow(card, app.settingsRow("Embed thumbnail", "Cover image inside the file", new Theme.ToggleSwitch(true, on -> thumb[0] = on)));
    if (!ffmpeg) {
      JTextArea warn = textArea("ffmpeg isn't installed: CosmiStream will download a single-file format instead "
          + "(often 360p) and can't convert or embed anything. Install ffmpeg for full quality.", 12.5f, Theme.GOLD);
      col.add(warn);
      col.add(Box.createVerticalStrut(10));
    }
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    buttons.setOpaque(false);
    buttons.setAlignmentX(Component.LEFT_ALIGNMENT);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton go = new Theme.PillButton("Download", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.DOWNLOAD);
    go.addActionListener(e -> {
      app.prefs.setProperty("yt.dl.mode", mode[0]);
      app.prefs.setProperty("yt.dl.height", height[0]);
      app.prefs.setProperty("yt.dl.container", container[0]);
      app.prefs.setProperty("yt.dl.audio", audioFmt[0]);
      app.savePrefs();
      String opts = "mode=" + ("Audio only".equals(mode[0]) ? "audio" : "video")
          + ";height=" + ("Best".equals(height[0]) ? "best" : height[0].replace("p", ""))
          + ";container=" + container[0] + ";audio=" + audioFmt[0]
          + ";subs=" + (subs[0] ? subLangs : "") + ";chapters=" + (chapters[0] ? 1 : 0) + ";thumb=" + (thumb[0] ? 1 : 0);
      try {
        app.downloads.addYtDlp(v.title(), episodeCode, "YouTube" + (v.channel() == null ? "" : " · " + v.channel()),
            mediaId, YouTube.watchUrl(v.id()), opts);
        dlg.dispose();
        setStatus("Added to Downloads: " + v.title());
      } catch (RuntimeException ex) {
        app.showError("Couldn't add the download:\n" + ex.getMessage());
      }
    });
    buttons.add(cancel);
    buttons.add(go);
    buttons.setMaximumSize(new Dimension(Integer.MAX_VALUE, buttons.getPreferredSize().height));
    // The buttons stay in view: the options scroll when the screen is too small for them.
    JScrollPane options = Theme.modernScroll(col, false);
    Dimension want = col.getPreferredSize();
    int room = app.frame.getGraphicsConfiguration().getBounds().height * 92 / 100 - Theme.s(150);
    options.setPreferredSize(new Dimension(want.width + Theme.s(14), Math.min(want.height, room)));
    options.getViewport().setBackground(Theme.BG);
    buttons.setBorder(Theme.pad(10, 20, 16, 10));
    bodyPanel.add(options, BorderLayout.CENTER);
    bodyPanel.add(buttons, BorderLayout.SOUTH);
    dlg.setContentPane(bodyPanel);
    Theme.fitDialog(dlg, 620, 0);
    dlg.setLocationRelativeTo(app.frame);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
    dlg.setVisible(true);
  }

  // =========================================================================================================
  // Details page: official full episodes / movies
  // =========================================================================================================

  /**
   * Looks for the title's official upload on verified YouTube channels (Turkish broadcasters post full episodes as
   * "&lt;Series&gt; &lt;N&gt;. Bölüm"). {@code done} runs on the EDT with the matches (possibly empty), or an error text.
   */
  /** A Turkish film's Turkish title (Wikidata), when it differs from the catalog's English one. */
  private static String turkishTitle(MediaCatalog.MediaCard item) {
    for (String t : MultiLangTitles.titlesFor(item.id(), item.title(), "tr")) {
      if (t == null) continue;
      t = t.replaceAll("\\s*\\((film|dizi|tv film|\\d{4} filmi?)\\)\\s*$", "").trim(); // Wikidata's "(film)"
      if (!t.isBlank() && !YouTube.fold(t).equals(YouTube.fold(item.title()))) return t;
    }
    return null;
  }

  void officialUploads(MediaCatalog.MediaCard item, MediaCatalog.EpisodeItem ep,
                       java.util.function.BiConsumer<List<YouTube.VideoItem>, String> done) {
    boolean movie = !"Series".equalsIgnoreCase(item.type());
    if (!movie && ep == null) return;
    if (item.title() == null || item.title().isBlank() || MediaCatalog.isSample(item)) return;
    Cinemeta.Meta meta = MediaCatalog.META.get(item.id());
    int absolute = ep == null ? 0 : ep.episode();
    if (meta != null && ep != null && ep.season() > 0) {
      int before = 0;
      for (MediaCatalog.EpisodeItem e : meta.episodes()) if (e.season() > 0 && e.season() < ep.season()) before++;
      absolute = before + ep.episode();
    }
    String[] origin = Cinemeta.ORIGIN.get(item.id());
    boolean turkish = origin != null && ((origin[0] != null && origin[0].matches("(?i).*(turkey|türkiye).*"))
        || (origin[1] != null && origin[1].toLowerCase(Locale.ROOT).startsWith("turkish")));
    int abs = absolute;
    String key = item.id() + ":" + (ep == null ? "" : ep.season() + ":" + ep.episode());
    Object[] hit = officialCache.get(key);
    if (hit != null && System.currentTimeMillis() - (Long) hit[0] < 30 * 60_000L) {
      @SuppressWarnings("unchecked") List<YouTube.VideoItem> cachedList = (List<YouTube.VideoItem>) hit[1];
      done.accept(cachedList, null);
      return;
    }
    if (!YtDlp.available()) {
      // only worth a hint where broadcasters publish full episodes (Turkish series)
      if (turkish) done.accept(List.of(), YtDlp.installHint());
      return;
    }
    io.execute(() -> {
      List<YouTube.VideoItem> r = List.of();
      String err = null;
      try {
        r = YouTube.officialEpisodes(item.title(), movie, item.year(), ep == null ? 0 : ep.season(),
            ep == null ? 0 : ep.episode(), abs, turkish, movie ? Cinemeta.castFor(item.id()) : List.of(),
            movie ? WebVideos.seconds(item.duration()) : 0, movie && turkish ? turkishTitle(item) : null);
      } catch (IOException | RuntimeException ex) {
        err = ex.getMessage();
      }
      List<YouTube.VideoItem> res = r;
      String e = err;
      if (e == null) officialCache.put(key, new Object[]{System.currentTimeMillis(), res});
      SwingUtilities.invokeLater(() -> done.accept(res, e));
    });
  }

  // =========================================================================================================
  // Settings
  // =========================================================================================================

  void populateSettings(JPanel pane) {
    app.settingsPageHeader(pane, "YouTube", "yt-dlp, playback quality, SponsorBlock and your local YouTube data");

    Theme.RoundedPanel tools = app.settingsCard(pane, "Tools");
    JLabel ytStatus = new JLabel("Checking…");
    ytStatus.setFont(Theme.font(Font.PLAIN, 12.5f));
    ytStatus.setForeground(Theme.TEXT_MUTED);
    boolean installed = YtDlp.installedBinary() != null && Files.isRegularFile(YtDlp.installedBinary());
    Theme.PillButton install = new Theme.PillButton(installed ? "Update" : YtDlp.available() ? "Install own copy" : "Install",
        Theme.PillButton.Style.OUTLINE).compact();
    install.setToolTipText("Download the official yt-dlp release (checksum-verified) into " + YtDlp.installedBinary());
    install.addActionListener(e -> offerInstall(() -> app.refreshSettings()));
    app.addRow(tools, app.settingsRow("yt-dlp", ytStatus, install));
    io.execute(() -> {
      String exe = YtDlp.executable();
      String v = exe == null ? null : YtDlp.version();
      SwingUtilities.invokeLater(() -> {
        if (exe == null) {
          ytStatus.setText(YtDlp.inFlatpak() ? "Not available in the Flatpak sandbox: install the official binary" : "Not found on PATH");
          ytStatus.setForeground(Theme.DANGER);
        } else {
          ytStatus.setText("Version " + (v == null ? "?" : v) + "  ·  " + exe);
        }
      });
    });
    boolean ff = YtDlp.ffmpegAvailable();
    JComponent ffRight;
    if (!ff && FfmpegInstaller.supported()) {
      // Installs itself on Windows: progress while it runs, else Install (again after a failure).
      Theme.PillButton ffInstall = new Theme.PillButton("Install", Theme.PillButton.Style.OUTLINE).compact();
      JLabel prog = new JLabel(" ");
      prog.setFont(Theme.font(Font.BOLD, 12.5f));
      prog.setForeground(Theme.GOLD);
      JPanel right = new JPanel(new java.awt.CardLayout());
      right.setOpaque(false);
      right.add(ffInstall, "button");
      right.add(prog, "progress");
      javax.swing.Timer poll = new javax.swing.Timer(400, null);
      poll.addActionListener(e -> {
        if (!right.isShowing() && poll.isRunning() && !FfmpegInstaller.running()) { poll.stop(); return; }
        boolean busy = FfmpegInstaller.running();
        ((java.awt.CardLayout) right.getLayout()).show(right, busy ? "progress" : "button");
        if (busy) prog.setText(I18n.t(FfmpegInstaller.status.isBlank() ? "Installing ffmpeg…" : FfmpegInstaller.status));
      });
      ffInstall.addActionListener(e -> {
        FfmpegInstaller.ensureInBackground(() -> SwingUtilities.invokeLater(app::refreshSettings));
        poll.start();
      });
      poll.start();
      poll.getActionListeners()[0].actionPerformed(null);
      ffRight = right;
    } else {
      ffRight = Theme.badge(ff ? "Found" : "Missing", Theme.alpha(ff ? Theme.EMERALD : Theme.GOLD, 40), ff ? Theme.EMERALD : Theme.GOLD);
    }
    String ffWhere = YtDlp.installedFfmpegDir() != null && YtDlp.onPath("ffmpeg") == null
        ? "  ·  " + FfmpegInstaller.installedFfmpeg() : "";
    String ffErr = FfmpegInstaller.lastError();
    app.addRow(tools, app.settingsRow("ffmpeg", ff ? "Found: downloads can merge best video + audio, convert audio and embed extras" + ffWhere
            : FfmpegInstaller.supported()
                ? (ffErr != null ? "Couldn't install ffmpeg: " + ffErr
                    : "Installing yt-dlp's ffmpeg build (about 200 MB, checksum-verified) for full-quality downloads")
                : "Not found: downloads fall back to single-file formats (install ffmpeg for full quality)",
        ffRight));

    Theme.RoundedPanel playback = app.settingsCard(pane, "Playback");
    app.addRow(playback, app.settingsRow("Default quality", "Highest resolution to stream (“Auto” in the player)",
        app.prefChoice(new String[]{"2160p", "1440p", "1080p", "720p", "480p", "360p"}, "yt.quality", "1080p")));
    app.addRow(playback, app.settingsRow("Captions", "YouTube captions in your preferred subtitle languages are added automatically "
        + "(Settings › Subtitles)", new JLabel()));
    app.addRow(playback, app.settingsRow("Return YouTube Dislike", "Show estimated dislikes (asks returnyoutubedislikeapi.com, a third party)",
        app.prefToggle("yt.ryd", "false")));

    Theme.RoundedPanel sb = app.settingsCard(pane, "SponsorBlock");
    app.addRow(sb, app.settingsRow("SponsorBlock", "Community-marked segments; only a 4-character hash prefix of the video id is sent",
        app.prefToggle("sb.enabled", "true")));
    String[] labels = {"Skip automatically", "Show skip button", "Off"};
    for (SponsorBlock.Category c : SponsorBlock.CATEGORIES) {
      String cur = SponsorBlock.mode(app.prefs, c);
      String label = labels[cur.equals("skip") ? 0 : cur.equals("button") ? 1 : 2];
      JPanel dot = new JPanel() {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setColor(c.color());
          g2.fillOval(0, 4, 12, 12);
          g2.dispose();
        }
      };
      dot.setOpaque(false);
      dot.setPreferredSize(Theme.dim(14, 20));
      JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
      right.setOpaque(false);
      right.add(dot);
      right.add(app.choiceValue(labels, label, v -> {
        app.prefs.setProperty("sb." + c.id(), v.startsWith("Skip") ? "skip" : v.startsWith("Show") ? "button" : "off");
        app.savePrefs();
      }));
      app.addRow(sb, app.settingsRow(c.label(), "SponsorBlock category “" + c.id() + "”", right));
    }

    Theme.RoundedPanel data = app.settingsCard(pane, "Your YouTube data (local)");
    Theme.PillButton imp = new Theme.PillButton("Import", Theme.PillButton.Style.OUTLINE).compact();
    imp.addActionListener(e -> importSubscriptions());
    app.addRow(data, app.settingsRow("Subscriptions", store.subscriptions().size() + " channels  ·  import NewPipe / LibreTube JSON or Takeout CSV", imp));
    Theme.PillButton clear = new Theme.PillButton("Clear", Theme.PillButton.Style.OUTLINE).compact();
    clear.addActionListener(e -> {
      store.clearHistory();
      clear.setEnabled(false);
    });
    app.addRow(data, app.settingsRow("Watch history", store.history().size() + " videos with resume positions", clear));
  }
}
