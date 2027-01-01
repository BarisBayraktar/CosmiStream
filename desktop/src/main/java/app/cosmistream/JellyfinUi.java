package app.cosmistream;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Desktop Jellyfin integration: sign-in (Settings → Jellyfin), Home rows, library pages, details with seasons and
 * episodes, playback through {@link JellyfinPlayback}, music ({@link JellyfinMusic}), photos and books, and search
 * results for Discover. All network work runs on {@link #io}; results are applied on the EDT only while the page
 * that asked for them is still current ({@link #gen}).
 */
final class JellyfinUi implements JellyfinPlayback.Host {
  private static final int PAGE_SIZE = 60;
  private static final long HOME_TTL_MS = 60_000;
  private static final long MAX_BOOK_BYTES = 2L * 1024 * 1024 * 1024;

  private final CosmiStream app;
  private final Path configFile;
  /** Every server signed in to on this device (jellyfin-servers.properties, owner-only); one is the current one. */
  private final Path serversFile;
  /** Settings shows the sign-in form while connected, for another server. */
  private boolean addingServer;
  private final String deviceId;
  private volatile JellyfinClient client;
  private final ExecutorService io = Executors.newFixedThreadPool(4, r -> {
    Thread t = new Thread(r, "cosmistream-jellyfin");
    t.setDaemon(true);
    return t;
  });
  private final JellyfinMusic music;

  /** Bumped by every Jellyfin page render and every app navigation; async results for older pages are dropped. */
  private int gen;
  /** Renderers of the Jellyfin pages the user came through (Back pops). */
  private final List<Runnable> backStack = new ArrayList<>();
  /** True when the showing Jellyfin page is a details page (re-rendered after playback / watched changes). */
  private boolean detailsShowing;

  // Home cache
  private HomeData home;
  private long homeFetchedAt;
  private boolean homeLoading;
  private String homeError;
  private final List<JPanel> homeSlots = new ArrayList<>();

  // Search
  private String searchFor = "";
  private List<JellyfinClient.Item> searchResults = List.of();

  private record HomeData(List<JellyfinClient.Item> resume, List<JellyfinClient.Item> nextUp,
                          List<JellyfinClient.Item> views, Map<String, List<JellyfinClient.Item>> latest) {}

  JellyfinUi(CosmiStream app, Path configDir) {
    this.app = app;
    this.configFile = configDir.resolve("jellyfin.properties");
    this.serversFile = configDir.resolve("jellyfin-servers.properties");
    JellyfinClient.Stored st = JellyfinClient.load(configFile);
    this.deviceId = st.deviceId();
    this.client = new JellyfinClient("CosmiStream", JellyfinClient.hostName(), deviceId, AutoUpdateClient.CURRENT_VERSION,
        st.session());
    if (st.session() == null) {
      persist(); // keep the generated device id stable
    }
    trustImages(st.session());
    // Sign-ins from before the server list: the current one becomes its first entry.
    if (st.session() != null && JellyfinClient.loadServers(serversFile).isEmpty()) remember(st.session());
    this.music = new JellyfinMusic(() -> client, io, null);
  }

  JellyfinMusic music() { return music; }

  boolean connected() { return client.session() != null; }

  JellyfinClient.Session session() { return client.session(); }

  /** Called by the app on every navigation away from Jellyfin pages. */
  void invalidate() {
    gen++;
    backStack.clear();
  }

  private void persist() {
    try {
      JellyfinClient.save(configFile, new JellyfinClient.Stored(deviceId, client.session()));
    } catch (IOException e) {
      System.err.println("Jellyfin: couldn't save the account (" + e.getClass().getSimpleName() + ")");
    }
  }

  // ---- several servers -------------------------------------------------------------------------------------

  private static String key(JellyfinClient.Session s) {
    return s.server().replaceAll("/+$", "").toLowerCase(java.util.Locale.ROOT) + "|" + s.userId();
  }

  private List<JellyfinClient.Session> savedServers() { return JellyfinClient.loadServers(serversFile); }

  private void writeServers(List<JellyfinClient.Session> list) {
    try {
      JellyfinClient.saveServers(serversFile, list);
    } catch (IOException e) {
      System.err.println("Jellyfin: couldn't save the server list (" + e.getClass().getSimpleName() + ")");
    }
  }

  private void remember(JellyfinClient.Session s) {
    List<JellyfinClient.Session> list = new ArrayList<>();
    list.add(s);
    for (JellyfinClient.Session o : savedServers()) if (!key(o).equals(key(s))) list.add(o);
    writeServers(list);
  }

  private void forget(JellyfinClient.Session s) {
    List<JellyfinClient.Session> list = new ArrayList<>();
    for (JellyfinClient.Session o : savedServers()) if (!key(o).equals(key(s))) list.add(o);
    writeServers(list);
  }

  /** Makes a saved server the current one (its saved sign-in; no password needed). */
  private void switchTo(JellyfinClient.Session s) {
    music.stop();
    searchResults = List.of();
    searchFor = "";
    signedIn(s);
  }

  private static void trustImages(JellyfinClient.Session s) {
    Artwork.trustedHttpOrigin = s != null && s.server().startsWith("http://") ? s.server() + "/" : null;
  }

  // =========================================================================================================
  // Async helpers
  // =========================================================================================================

  private interface Work<T> { T run() throws IOException; }

  /** Runs {@code work} on {@link #io}; {@code ok} / {@code err} run on the EDT only if page {@code token} is current. */
  private <T> void async(int token, Work<T> work, Consumer<T> ok, Consumer<String> err) {
    io.execute(() -> {
      T result = null;
      String error = null;
      try {
        result = work.run();
      } catch (IOException | RuntimeException e) {
        error = e instanceof JellyfinClient.JellyfinException ? e.getMessage()
            : "Something went wrong (" + e.getClass().getSimpleName() + ")";
        if (!(e instanceof JellyfinClient.JellyfinException)) e.printStackTrace();
      }
      T r = result;
      String er = error;
      SwingUtilities.invokeLater(() -> {
        if (token >= 0 && token != gen) return;
        if (er != null) {
          if (err != null) err.accept(er);
        } else {
          ok.accept(r);
        }
      });
    });
  }

  private void showPage(JComponent page) { app.showCustomPage(page); }

  /** Shows a page rendered by {@code render}: pushed on the back stack, or replacing the top entry. */
  private void navigate(Runnable render, boolean push) {
    if (push) backStack.add(render);
    else if (!backStack.isEmpty()) backStack.set(backStack.size() - 1, render);
    else backStack.add(render);
    render.run();
  }

  private void back() {
    if (!backStack.isEmpty()) backStack.remove(backStack.size() - 1);
    if (backStack.isEmpty()) {
      app.navigateTo(app.activePage());
    } else {
      backStack.get(backStack.size() - 1).run();
    }
  }

  private void rerenderTop() {
    if (!backStack.isEmpty()) backStack.get(backStack.size() - 1).run();
  }

  // =========================================================================================================
  // Opening items
  // =========================================================================================================

  /** Opens {@code item} in the page that fits its type (pushes onto the back stack). */
  void open(JellyfinClient.Item item) {
    if (item.isAlbum()) navigate(() -> renderAlbum(item), true);
    else if (item.isAudio()) music.playQueue(List.of(item), 0);
    else if (item.isPhoto()) new PhotoViewer(List.of(item), 0).show();
    else if (item.isFolder()) navigate(() -> renderLibrary(item), true);
    else if (item.isSeason() && item.seriesId != null) {
      JellyfinClient.Item series = new JellyfinClient.Item();
      series.id = item.seriesId;
      series.name = item.seriesName != null ? item.seriesName : item.name;
      series.type = "Series";
      navigate(() -> renderDetails(series, item.id), true);
    } else navigate(() -> renderDetails(item, null), true);
  }

  /** Starts playback of a movie / episode ({@code resume}: from the saved position). */
  /** Adds a movie / episode to Downloads (its original file via /Items/{id}/Download). */
  void download(JellyfinClient.Item it) {
    JellyfinClient c = client;
    if (c == null || c.session() == null || !it.isPlayable()) return;
    String title = it.isEpisode() && it.seriesName != null ? it.seriesName : it.name;
    String code = it.episodeCode();
    String ep = it.isEpisode() ? (code != null ? code + " \u00B7 " + it.name : it.name) : null;
    try {
      app.downloadJellyfin(title, ep, it.id, c.downloadUrl(it.id));
    } catch (JellyfinClient.JellyfinException ex) {
      Dialogs.message(app.frame(), Dialogs.Kind.WARNING, "Jellyfin", ex.getMessage());
    }
  }

  /** Auth headers for a Jellyfin download URL of the signed-in server (the token is never stored with the download). */
  Map<String, String> downloadHeaders(String url) throws IOException {
    JellyfinClient c = client;
    JellyfinClient.Session s = c == null ? null : c.session();
    if (s == null) throw new IOException("Sign in to Jellyfin to download this item");
    if (url == null || !url.startsWith(s.server() + "/")) throw new IOException("This download belongs to another Jellyfin server");
    return c.authHeaders();
  }

  void play(JellyfinClient.Item item, boolean resume) {
    JellyfinClient c = client;
    if (c.session() == null) return;
    async(-1, () -> JellyfinPlayback.prepare(c, item, resume, io, this), p -> {
      music.stop();
      app.playJellyfin(p.title(), p.subtitle(), p.source(), p.context());
    }, err -> Dialogs.message(app.frame(), Dialogs.Kind.ERROR, "Jellyfin", "Couldn't play \"" + item.name + "\":\n" + err));
  }

  @Override public void playNext(JellyfinClient.Item next) { play(next, false); }

  @Override public void playbackStopped(JellyfinClient.Item item) {
    homeFetchedAt = 0; // progress changed: refresh Home rows next time
    app.refreshHomeIfShowing();
    // The details page under the player is still the old render; refresh it with the new progress.
    // (Grids are left alone so their scroll position and loaded pages survive.)
    if (!backStack.isEmpty() && app.isCustomPageShowing() && detailsShowing) {
      rerenderTop();
    }
  }

  private void setPlayed(JellyfinClient.Item item, boolean played, Runnable after) {
    JellyfinClient c = client;
    async(-1, () -> {
      c.setPlayed(item.id, played);
      return Boolean.TRUE;
    }, ok -> {
      homeFetchedAt = 0;
      if (after != null) after.run();
    }, err -> Dialogs.message(app.frame(), Dialogs.Kind.ERROR, "Jellyfin", "Couldn't update \"" + item.name + "\":\n" + err));
  }

  // =========================================================================================================
  // Home
  // =========================================================================================================

  /** Home rows (Continue watching, Next up, Latest per library); empty when not signed in. Fills asynchronously. */
  JComponent homeSection() {
    JPanel slot = new JPanel();
    slot.setOpaque(false);
    slot.setLayout(new BoxLayout(slot, BoxLayout.Y_AXIS));
    slot.setAlignmentX(Component.LEFT_ALIGNMENT);
    if (!connected()) return slot;
    homeSlots.removeIf(p -> !p.isDisplayable());
    homeSlots.add(slot);
    if (home != null) fillHome(slot, home);
    else if (homeError != null) fillHomeError(slot);
    if (home == null || System.currentTimeMillis() - homeFetchedAt > HOME_TTL_MS) loadHome();
    return slot;
  }

  private void loadHome() {
    if (homeLoading || !connected()) return;
    homeLoading = true;
    JellyfinClient c = client;
    async(-1, () -> {
      List<JellyfinClient.Item> resume = c.resume(20);
      List<JellyfinClient.Item> next = c.nextUp(20, null);
      List<JellyfinClient.Item> views = c.views();
      Map<String, List<JellyfinClient.Item>> latest = new LinkedHashMap<>();
      for (JellyfinClient.Item v : views) {
        if (!showLatestFor(v)) continue;
        try {
          latest.put(v.id, c.latest(v.id, 20));
        } catch (JellyfinClient.JellyfinException e) {
          if (e.unauthorized) throw e;
        }
      }
      return new HomeData(resume, next, views, latest);
    }, data -> {
      homeLoading = false;
      if (c != client) return; // signed out / switched meanwhile
      home = data;
      homeError = null;
      homeFetchedAt = System.currentTimeMillis();
      refreshHomeSlots();
    }, err -> {
      homeLoading = false;
      if (c != client) return;
      homeError = err;
      homeFetchedAt = System.currentTimeMillis();
      if (home == null) refreshHomeSlots();
    });
  }

  private void refreshHomeSlots() {
    homeSlots.removeIf(p -> !p.isDisplayable());
    for (JPanel slot : homeSlots) {
      slot.removeAll();
      if (home != null) fillHome(slot, home);
      else fillHomeError(slot);
      slot.revalidate();
      slot.repaint();
    }
  }

  private static boolean showLatestFor(JellyfinClient.Item view) {
    String ct = view.collectionType;
    return !"playlists".equals(ct) && !"livetv".equals(ct) && !"boxsets".equals(ct) && !"folders".equals(ct);
  }

  private void fillHomeError(JPanel slot) {
    if (homeError == null) return;
    slot.add(app.rowHeader("Jellyfin", null));
    JLabel l = new JLabel(Theme.plain(homeError));
    l.setFont(Theme.font(Font.PLAIN, 13.5f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setBorder(Theme.pad(0, CosmiStream.SIDE_PAD, 0, 0));
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    slot.add(l);
    slot.add(Box.createVerticalStrut(30));
  }

  private void fillHome(JPanel slot, HomeData d) {
    if (!d.resume().isEmpty()) {
      slot.add(app.rowHeader("Continue watching (Jellyfin)", null));
      slot.add(wideRow(d.resume()));
      slot.add(Box.createVerticalStrut(30));
    }
    if (!d.nextUp().isEmpty()) {
      slot.add(app.rowHeader("Next up", null));
      slot.add(wideRow(d.nextUp()));
      slot.add(Box.createVerticalStrut(30));
    }
    for (JellyfinClient.Item v : d.views()) {
      List<JellyfinClient.Item> items = d.latest().get(v.id);
      if (items == null || items.isEmpty()) continue;
      slot.add(app.rowHeader("Latest in " + v.name, () -> navigate(() -> renderLibrary(v), true)));
      boolean square = "music".equals(v.collectionType) || "photos".equals(v.collectionType);
      slot.add(posterRow(items, square));
      slot.add(Box.createVerticalStrut(30));
    }
  }

  private JComponent wideRow(List<JellyfinClient.Item> items) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, CosmiStream.SIDE_PAD - 16, 0, CosmiStream.SIDE_PAD));
    for (JellyfinClient.Item it : items) {
      row.add(wideCard(it, () -> {
        if (it.isPlayable()) play(it, it.userData.positionTicks() > 0);
        else open(it);
      }));
    }
    return app.horizontalScroller(row, 240);
  }

  private JComponent posterRow(List<JellyfinClient.Item> items, boolean square) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, CosmiStream.SIDE_PAD - 18, 0, CosmiStream.SIDE_PAD));
    for (JellyfinClient.Item it : items) {
      JComponent card = posterCard(it, square, () -> open(it));
      card.setPreferredSize(square ? Theme.dim(168, 222) : Theme.dim(168, 304));
      row.add(card);
    }
    return app.horizontalScroller(row, square ? 232 : 314);
  }

  // =========================================================================================================
  // Cards
  // =========================================================================================================

  private static void paintCover(Graphics2D g, BufferedImage img, double x, double y, double w, double h) {
    Graphics2D gi = (Graphics2D) g.create();
    gi.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    gi.clip(new Rectangle2D.Double(x, y, w, h));
    double scale = Math.max(w / img.getWidth(), h / img.getHeight());
    double dw = img.getWidth() * scale;
    double dh = img.getHeight() * scale;
    gi.drawImage(img, (int) Math.round(x + (w - dw) / 2), (int) Math.round(y + (h - dh) * 0.3), (int) Math.ceil(dw),
        (int) Math.ceil(dh), null);
    gi.dispose();
  }

  /** Placeholder art: a soft gradient with the item's icon (no image yet / none on the server). */
  private static void paintPlaceholder(Graphics2D g, JellyfinClient.Item item, double x, double y, double w, double h) {
    int hash = item.name.hashCode();
    Color a = Color.getHSBColor((hash & 0xff) / 255f, 0.35f, 0.32f);
    Color b = Color.getHSBColor(((hash >> 8) & 0xff) / 255f, 0.45f, 0.14f);
    g.setPaint(new GradientPaint((float) x, (float) y, a, (float) (x + w), (float) (y + h), b));
    g.fill(new Rectangle2D.Double(x, y, w, h));
    Theme.Icon icon = item.isAlbum() || item.isAudio() ? Theme.Icon.PLAY_CIRCLE : item.isBook() ? Theme.Icon.LIBRARY
        : item.isPhoto() ? Theme.Icon.EYE : item.isFolder() ? Theme.Icon.LIBRARY : Theme.Icon.PLAY;
    double s = Math.min(w, h) * 0.22;
    Theme.drawIcon(g, icon, x + (w - s) / 2, y + (h - s) / 2 - h * 0.06, s, new Color(255, 255, 255, 120));
  }

  private static double progressOf(JellyfinClient.Item it) {
    JellyfinClient.UserData ud = it.userData;
    if (ud.played() || ud.positionTicks() <= 0) return 0;
    if (ud.playedPercentage() > 0) return Math.min(1, ud.playedPercentage() / 100.0);
    return it.runTimeTicks > 0 ? Math.min(1, ud.positionTicks() / (double) it.runTimeTicks) : 0;
  }

  /** Gold check (watched) top-left, unwatched-episode count top-right. */
  private static void paintBadges(Graphics2D g, JellyfinClient.Item it, double x, double y, double w) {
    if (it.userData.played()) {
      g.setColor(Theme.GOLD);
      g.fill(new Ellipse2D.Double(x + 8, y + 8, 22, 22));
      Theme.drawIcon(g, Theme.Icon.CHECK, x + 12, y + 12, 14, Theme.NAVY_TEXT);
    } else if ((it.isSeries() || it.isSeason()) && it.userData.unplayedCount() > 0) {
      String n = String.valueOf(it.userData.unplayedCount());
      g.setFont(Theme.font(Font.BOLD, 11.5f));
      FontMetrics fm = g.getFontMetrics();
      int bw = Math.max(22, fm.stringWidth(n) + 12);
      int bx = (int) (x + w - bw - 8);
      g.setColor(Theme.GOLD);
      g.fillRoundRect(bx, (int) y + 8, bw, 22, 22, 22);
      g.setColor(Theme.NAVY_TEXT);
      g.drawString(n, bx + (bw - fm.stringWidth(n)) / 2f, (float) (y + 8 + 15));
    }
  }

  private String subtitleLine(JellyfinClient.Item it) {
    if (it.isEpisode()) {
      String code = it.episodeCode();
      return (code != null ? code + "  •  " : "") + it.name;
    }
    if (it.isAlbum() || it.isAudio()) {
      String artist = it.albumArtist != null ? it.albumArtist : !it.artists.isEmpty() ? it.artists.get(0) : "";
      return artist.isEmpty() ? (it.year > 0 ? String.valueOf(it.year) : "Album") : artist;
    }
    String type = it.isSeries() ? "Series" : it.isMovie() ? "Movie" : it.isBook() ? "Book" : it.isPhoto() ? "Photo"
        : it.isFolder() ? "Folder" : it.type;
    return it.year > 0 ? it.year + "  •  " + type : type;
  }

  /** 2:3 (or square) poster with title + subtitle below, hover ring, badges and progress; right-click menu. */
  private JComponent posterCard(JellyfinClient.Item it, boolean square, Runnable onClick) {
    final boolean[] hov = {false};
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int pad = 5;
        double aw = w - pad * 2.0;
        double ah = square ? aw : aw * 1.5;
        double ax = pad;
        double ay = pad;
        if (hov[0] && !TvPop.on()) {
          ax -= 3; ay -= 3; aw += 6; ah += 6;
        }
        Shape art = new RoundRectangle2D.Double(ax, ay, aw, ah, 20, 20);
        Graphics2D a2 = (Graphics2D) g2.create();
        a2.clip(art);
        JellyfinClient c = client;
        BufferedImage img = Artwork.get(c.posterUrl(it, 400));
        if (img != null) paintCover(a2, img, ax, ay, aw, ah);
        else paintPlaceholder(a2, it, ax, ay, aw, ah);
        a2.setPaint(new GradientPaint(0, (float) (ay + ah * 0.6), new Color(0, 0, 0, 0), 0, (float) (ay + ah), new Color(0, 0, 0, 140)));
        a2.fill(art);
        paintBadges(a2, it, ax, ay, aw);
        double p = progressOf(it);
        if (p > 0) {
          a2.setColor(new Color(255, 255, 255, 60));
          a2.fillRect((int) ax, (int) (ay + ah - 5), (int) aw, 5);
          a2.setColor(Theme.GOLD);
          a2.fillRect((int) ax, (int) (ay + ah - 5), (int) Math.round(aw * p), 5);
        }
        a2.dispose();
        if (hov[0] && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Double(ax + 1, ay + 1, aw - 2, ah - 2, 19, 19));
        }
        double ty = pad + (square ? (w - pad * 2.0) : (w - pad * 2.0) * 1.5) + 22;
        g2.setFont(Theme.font(Font.BOLD, 13.5f));
        FontMetrics tf = g2.getFontMetrics();
        String title = CosmiStream.ellipsize(it.isEpisode() && it.seriesName != null ? it.seriesName : it.name, tf, w - 8);
        g2.setColor(Theme.TEXT);
        g2.drawString(title, (w - tf.stringWidth(title)) / 2f, (float) ty);
        g2.setFont(Theme.font(Font.PLAIN, 12f));
        FontMetrics yf = g2.getFontMetrics();
        String sub = CosmiStream.ellipsize(subtitleLine(it), yf, w - 8);
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(sub, (w - yf.stringWidth(sub)) / 2f, (float) (ty + 18));
        g2.dispose();
      }
    };
    card.setPreferredSize(square ? Theme.dim(168, 222) : Theme.dim(168, 304));
    TvPop.attach(card, TvPop.POSTER, false, () -> new Rectangle(0, 0, card.getWidth(),
        (int) ((card.getWidth() - 10) * (square ? 1.0 : 1.5)) + 8));
    wireCard(card, hov, it, onClick);
    return card;
  }

  /** 16:9 card for Continue watching / Next up / episodes: art with progress edge, title + meta below. */
  private JComponent wideCard(JellyfinClient.Item it, Runnable onClick) {
    final boolean[] hov = {false};
    final int artH = 180;
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        Shape clip = new RoundRectangle2D.Float(0, 0, w, artH, 22, 22);
        Graphics2D a2 = (Graphics2D) g2.create();
        a2.clip(clip);
        JellyfinClient c = client;
        String url = c.wideUrl(it, 640);
        if (url == null) url = c.backdropUrl(it, 640);
        BufferedImage img = Artwork.get(url);
        if (img != null) paintCover(a2, img, 0, 0, w, artH);
        else paintPlaceholder(a2, it, 0, 0, w, artH);
        a2.setPaint(new GradientPaint(0, artH * 0.55f, new Color(0, 0, 0, 0), 0, artH, new Color(0, 0, 0, 120)));
        a2.fillRect(0, 0, w, artH);
        if (hov[0]) {
          a2.setColor(new Color(0, 0, 0, 130));
          a2.fillOval(w / 2 - 26, artH / 2 - 26, 52, 52);
          Theme.drawIcon(a2, Theme.Icon.PLAY, w / 2.0 - 11, artH / 2.0 - 11, 22, Color.WHITE);
        }
        paintBadges(a2, it, 0, 0, w);
        double p = progressOf(it);
        a2.setColor(new Color(255, 255, 255, 50));
        a2.fillRect(0, artH - 4, w, 4);
        if (p > 0) {
          a2.setColor(Theme.GOLD);
          a2.fillRect(0, artH - 4, (int) Math.round(w * p), 4);
        }
        a2.dispose();
        if (hov[0] && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2f));
          g2.draw(new RoundRectangle2D.Float(1, 1, w - 2, artH - 2, 21, 21));
        }
        g2.setFont(Theme.font(Font.BOLD, 15f));
        g2.setColor(Theme.TEXT);
        String title = it.isEpisode() && it.seriesName != null ? it.seriesName : it.name;
        g2.drawString(CosmiStream.ellipsize(title, g2.getFontMetrics(), w - 8), 2, artH + 24);
        g2.setFont(Theme.font(Font.PLAIN, 12.5f));
        g2.setColor(Theme.TEXT_MUTED);
        String meta = it.isEpisode() ? subtitleLine(it) : subtitleLine(it);
        long leftMs = it.runtimeMs() - it.userData.positionMs();
        if (it.userData.positionTicks() > 0 && leftMs > 0) {
          long m = Math.max(1, leftMs / 60000);
          meta = meta + "  ·  " + (m >= 60 ? (m / 60) + "h " + (m % 60) + "m left" : m + "m left");
        }
        g2.drawString(CosmiStream.ellipsize(meta, g2.getFontMetrics(), w - 8), 2, artH + 44);
        g2.dispose();
      }
    };
    card.setPreferredSize(new Dimension(Theme.s(320), artH + 54));
    TvPop.attach(card, TvPop.WIDE, false, () -> new Rectangle(0, 0, card.getWidth(), artH));
    wireCard(card, hov, it, onClick);
    return card;
  }

  private void wireCard(JComponent card, boolean[] hov, JellyfinClient.Item it, Runnable onClick) {
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText(Theme.plain(it.isEpisode() && it.seriesName != null ? it.seriesName + " · " + it.name : it.name));
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; card.repaint(); }
      @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) itemMenu(card, e, it); }
      @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) itemMenu(card, e, it); }
      @Override public void mouseClicked(MouseEvent e) {
        if (SwingUtilities.isLeftMouseButton(e)) onClick.run();
      }
    });
  }

  /** Right-click menu: open, play, mark watched / unwatched. */
  private void itemMenu(JComponent anchor, MouseEvent e, JellyfinClient.Item it) {
    JPopupMenu m = new Theme.ContextMenu();
    JMenuItem openItem = new Theme.MenuItem("Open");
    openItem.addActionListener(a -> open(it));
    m.add(openItem);
    if (it.isPlayable()) {
      JMenuItem playItem = new Theme.MenuItem(it.userData.positionTicks() > 0 ? "Resume" : "Play");
      playItem.addActionListener(a -> play(it, it.userData.positionTicks() > 0));
      m.add(playItem);
      JMenuItem dlItem = new Theme.MenuItem("Download");
      dlItem.addActionListener(a -> download(it));
      m.add(dlItem);
    }
    if (it.isPlayable() || it.isSeries() || it.isSeason()) {
      boolean played = it.userData.played();
      JMenuItem w = new Theme.MenuItem(played ? "Mark as unwatched" : "Mark as watched");
      w.addActionListener(a -> setPlayed(it, !played, () -> {
        app.refreshHomeIfShowing();
        if (app.isCustomPageShowing() && detailsShowing) {
          rerenderTop();
        } else {
          JellyfinClient.UserData u = it.userData;
          it.userData = new JellyfinClient.UserData(!played, 0, played ? 0 : 100, u.unplayedCount() < 0 ? -1 : (played ? u.unplayedCount() : 0));
          anchor.repaint();
        }
      }));
      m.add(w);
    }
    m.show(anchor, e.getX(), e.getY());
  }

  // =========================================================================================================
  // Library section + library grid
  // =========================================================================================================

  /** Library page section: the server's libraries as tiles (empty when not signed in). */
  JComponent librarySection() {
    JPanel slot = new JPanel();
    slot.setOpaque(false);
    slot.setLayout(new BoxLayout(slot, BoxLayout.Y_AXIS));
    slot.setAlignmentX(Component.LEFT_ALIGNMENT);
    if (!connected()) return slot;
    if (home != null && !home.views().isEmpty()) {
      fillLibrarySection(slot, home.views());
    } else {
      JellyfinClient c = client;
      async(-1, c::views, views -> {
        if (!slot.isDisplayable() || c != client) return;
        fillLibrarySection(slot, views);
        slot.revalidate();
        slot.repaint();
      }, err -> {
        if (!slot.isDisplayable()) return;
        JLabel l = new JLabel("Jellyfin: " + err);
        l.setFont(Theme.font(Font.PLAIN, 13f));
        l.setForeground(Theme.TEXT_MUTED);
        slot.add(l);
        slot.revalidate();
      });
    }
    return slot;
  }

  private void fillLibrarySection(JPanel slot, List<JellyfinClient.Item> views) {
    slot.removeAll();
    JLabel head = new JLabel("Jellyfin · " + serverLabel());
    head.setFont(Theme.font(Font.BOLD, 18f));
    head.setForeground(Theme.TEXT);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.setBorder(Theme.pad(0, 2, 10, 0));
    slot.add(head);
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, -14, 0, 0));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (JellyfinClient.Item v : views) row.add(libraryTile(v));
    if (views.isEmpty()) {
      JLabel none = new JLabel("No libraries are shared with this user.");
      none.setForeground(Theme.TEXT_MUTED);
      row.add(none);
    }
    JScrollPane sp = Theme.modernScroll(row, true);
    sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    sp.setPreferredSize(Theme.dim(10, 118));
    sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(118)));
    sp.setAlignmentX(Component.LEFT_ALIGNMENT);
    slot.add(sp);
    slot.add(Box.createVerticalStrut(18));
  }

  private String serverLabel() {
    JellyfinClient.Session s = client.session();
    if (s == null) return "";
    return s.serverName() != null && !s.serverName().isBlank() ? s.serverName() : s.server();
  }

  private JComponent libraryTile(JellyfinClient.Item v) {
    final boolean[] hov = {false};
    JComponent tile = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        Shape s = new RoundRectangle2D.Float(0, 0, w, h, 18, 18);
        g2.clip(s);
        BufferedImage img = Artwork.get(client.posterUrl(v, 400));
        if (img != null) paintCover(g2, img, 0, 0, w, h);
        else paintPlaceholder(g2, v, 0, 0, w, h);
        g2.setPaint(new GradientPaint(0, h * 0.3f, new Color(0, 0, 0, 40), 0, h, new Color(0, 0, 0, 190)));
        g2.fillRect(0, 0, w, h);
        g2.setFont(Theme.font(Font.BOLD, 15f));
        g2.setColor(Color.WHITE);
        g2.drawString(CosmiStream.ellipsize(v.name, g2.getFontMetrics(), w - 24), 14, h - 16);
        if (hov[0]) {
          g2.setClip(null);
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Float(1, 1, w - 2, h - 2, 17, 17));
        }
        g2.dispose();
      }
    };
    tile.setPreferredSize(Theme.dim(190, 106));
    tile.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    tile.setToolTipText("Open " + v.name);
    tile.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; tile.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; tile.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { navigate(() -> renderLibrary(v), true); }
    });
    return tile;
  }

  private JPanel pageHeader(String title, String subtitle) {
    JPanel head = new JPanel(new BorderLayout(14, 0));
    head.setOpaque(false);
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
    backBtn.addActionListener(e -> back());
    JPanel bw = new JPanel(new GridBagLayout());
    bw.setOpaque(false);
    bw.add(backBtn);
    head.add(bw, BorderLayout.WEST);
    head.add(app.pageTitle(title, subtitle), BorderLayout.CENTER);
    return head;
  }

  private JPanel pageRootPanel() {
    JPanel root = new JPanel(new BorderLayout(0, 20));
    root.setOpaque(false);
    root.setBorder(Theme.pad(CosmiStream.TOP_INSET + 4, CosmiStream.SIDE_PAD, 0, CosmiStream.SIDE_PAD));
    return root;
  }

  private static JLabel muted(String text) {
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.PLAIN, 14f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    return l;
  }

  /** Paginated grid of a library (or folder / box set). */
  private void renderLibrary(JellyfinClient.Item view) {
    int token = ++gen;
    detailsShowing = false;
    String ct = view.collectionType == null ? "" : view.collectionType;
    boolean square = "music".equals(ct) || "photos".equals(ct) || "homevideos".equals(ct);
    JPanel root = pageRootPanel();
    JLabel count = new JLabel("Loading…");
    JPanel head = pageHeader(view.name, null);
    count.setFont(Theme.font(Font.PLAIN, 14f));
    count.setForeground(Theme.TEXT_MUTED);
    ((JPanel) head.getComponent(1)).add(count);
    root.add(head, BorderLayout.NORTH);
    Theme.WrapGrid grid = new Theme.WrapGrid(168, square ? 222 : 304, 18);
    grid.setBorder(Theme.pad(0, 0, 40, 4));
    root.add(Theme.modernScroll(grid, false), BorderLayout.CENTER);
    showPage(root);

    List<JellyfinClient.Item> loaded = new ArrayList<>();
    JellyfinClient c = client;
    Runnable[] loadMore = new Runnable[1];
    loadMore[0] = () -> {
      int start = loaded.size();
      async(token, () -> c.libraryItems(view.id, ct, start, PAGE_SIZE), page -> {
        // remove the "Load more" tile
        if (grid.getComponentCount() > 0 && "more".equals(((JComponent) grid.getComponent(grid.getComponentCount() - 1)).getName())) {
          grid.remove(grid.getComponentCount() - 1);
        }
        if (start == 0) grid.removeAll();
        int base = loaded.size();
        loaded.addAll(page.items());
        for (int i = 0; i < page.items().size(); i++) {
          JellyfinClient.Item it = page.items().get(i);
          int idx = base + i;
          grid.add(posterCard(it, square, () -> {
            if (it.isPhoto()) {
              List<JellyfinClient.Item> photos = new ArrayList<>();
              int at = 0;
              for (JellyfinClient.Item x : loaded) {
                if (!x.isPhoto()) continue;
                if (x == loaded.get(idx)) at = photos.size();
                photos.add(x);
              }
              new PhotoViewer(photos, at).show();
            } else if (it.isPlayable() && !it.isMovie() && !it.isEpisode()) {
              play(it, it.userData.positionTicks() > 0); // home videos
            } else {
              open(it);
            }
          }));
        }
        count.setText(page.total() + (page.total() == 1 ? " item" : " items"));
        if (loaded.isEmpty()) {
          grid.add(muted("This library is empty."));
        } else if (loaded.size() < page.total() && !page.items().isEmpty()) {
          grid.add(moreTile(page.total() - loaded.size(), loadMore[0]));
        }
        grid.revalidate();
        grid.repaint();
      }, err -> {
        count.setText(Theme.plain(err));
        count.setForeground(Theme.DANGER);
      });
    };
    loadMore[0].run();
  }

  private JComponent moreTile(int remaining, Runnable onClick) {
    Theme.RoundedPanel tile = new Theme.RoundedPanel(20, Theme.alpha(Theme.TEXT, 16));
    tile.setName("more");
    tile.setLayout(new GridBagLayout());
    Theme.PillButton b = new Theme.PillButton("Load " + Math.min(PAGE_SIZE, remaining) + " more", Theme.PillButton.Style.GLASS).compact();
    b.addActionListener(e -> {
      b.setEnabled(false);
      b.setText("Loading…");
      onClick.run();
    });
    tile.add(b);
    return tile;
  }

  // =========================================================================================================
  // Details (movie / series / episode / book / video)
  // =========================================================================================================

  private record DetailsData(JellyfinClient.Item item, List<JellyfinClient.Item> seasons, String seasonId,
                             List<JellyfinClient.Item> episodes, JellyfinClient.Item nextUp) {}

  private void renderDetails(JellyfinClient.Item partial, String seasonId) {
    int token = ++gen;
    detailsShowing = true;
    showPage(detailsSkeleton(partial));
    JellyfinClient c = client;
    async(token, () -> {
      JellyfinClient.Item full = c.item(partial.id);
      List<JellyfinClient.Item> seasons = List.of();
      List<JellyfinClient.Item> episodes = List.of();
      JellyfinClient.Item next = null;
      String sid = seasonId;
      if (full.isSeries()) {
        seasons = c.seasons(full.id);
        List<JellyfinClient.Item> nu = c.nextUp(1, full.id);
        next = nu.isEmpty() ? null : nu.get(0);
        if (sid == null && next != null && next.seasonId != null) sid = next.seasonId;
        if (sid == null) {
          for (JellyfinClient.Item s : seasons) if (s.indexNumber > 0) { sid = s.id; break; }
          if (sid == null && !seasons.isEmpty()) sid = seasons.get(0).id;
        }
        if (sid != null) episodes = c.episodes(full.id, sid);
      } else if (full.isEpisode() && full.seriesId != null && full.seasonId != null) {
        sid = full.seasonId;
        episodes = c.episodes(full.seriesId, sid);
      }
      return new DetailsData(full, seasons, sid, episodes, next);
    }, d -> showPage(detailsPage(d)), err -> showPage(errorPage(partial.name, err)));
  }

  private JComponent errorPage(String title, String err) {
    JPanel root = pageRootPanel();
    root.add(pageHeader(title, null), BorderLayout.NORTH);
    JPanel body = new JPanel();
    body.setOpaque(false);
    body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
    JLabel l = muted(err);
    l.setForeground(Theme.DANGER);
    body.add(l);
    body.add(Box.createVerticalStrut(14));
    Theme.PillButton retry = new Theme.PillButton("Try again", Theme.PillButton.Style.OUTLINE).compact();
    retry.setAlignmentX(Component.LEFT_ALIGNMENT);
    retry.addActionListener(e -> rerenderTop());
    body.add(retry);
    root.add(body, BorderLayout.CENTER);
    return root;
  }

  /** Backdrop panel with the existing details-page gradients. */
  private JPanel backdropPanel(JellyfinClient.Item item) {
    JPanel backdrop = new JPanel(new BorderLayout()) {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        BufferedImage img = Artwork.get(client.backdropUrl(item, 1600));
        if (img != null) paintCover(g2, img, 0, 0, w, h);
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
    backdrop.setBorder(Theme.pad(CosmiStream.TOP_INSET, CosmiStream.SIDE_PAD, 28, CosmiStream.SIDE_PAD));
    JPanel topBar = new JPanel(new BorderLayout());
    topBar.setOpaque(false);
    Theme.CircleIconButton backBtn = new Theme.CircleIconButton(Theme.Icon.ARROW_LEFT, "Back", 42);
    backBtn.addActionListener(e -> back());
    JPanel backWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    backWrap.setOpaque(false);
    backWrap.add(backBtn);
    topBar.add(backWrap, BorderLayout.WEST);
    JComponent src = Theme.badge("Jellyfin · " + serverLabel(), Theme.alpha(Theme.TEXT, 26), Theme.TEXT, Theme.Icon.DATABASE);
    JPanel srcWrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    srcWrap.setOpaque(false);
    srcWrap.add(src);
    topBar.add(srcWrap, BorderLayout.EAST);
    backdrop.add(topBar, BorderLayout.NORTH);
    return backdrop;
  }

  private JComponent detailsSkeleton(JellyfinClient.Item item) {
    JPanel backdrop = backdropPanel(item);
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    col.setBorder(Theme.pad(26, 4, 12, 12));
    col.add(titleLabel(item.isEpisode() && item.seriesName != null ? item.seriesName : item.name));
    col.add(Box.createVerticalStrut(14));
    col.add(muted("Loading from Jellyfin…"));
    backdrop.add(col, BorderLayout.CENTER);
    return backdrop;
  }

  private static JLabel titleLabel(String title) {
    JLabel t = new JLabel(Theme.plain(title)); t.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // from outside, never translated
    t.setFont(Theme.tracked(Font.BOLD, title.length() > 16 ? 46f : 60f, -0.01f));
    t.setForeground(Theme.TEXT);
    t.setAlignmentX(Component.LEFT_ALIGNMENT);
    return t;
  }

  static String runtimeText(long ms) {
    long m = ms / 60000;
    if (m <= 0) return null;
    return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + "m";
  }

  private JComponent detailsPage(DetailsData d) {
    JellyfinClient.Item item = d.item();
    JPanel backdrop = backdropPanel(item);

    Theme.ScrollColumn left = new Theme.ScrollColumn();
    left.setBorder(Theme.pad(26, 4, 12, 12));
    if (item.isEpisode() && item.seriesName != null) {
      JLabel series = new JLabel(Theme.plain(item.seriesName.toUpperCase(Locale.ROOT)));
      series.setFont(Theme.tracked(Font.BOLD, 13f, 0.1f));
      series.setForeground(Theme.GOLD);
      series.setAlignmentX(Component.LEFT_ALIGNMENT);
      series.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      series.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          JellyfinClient.Item s = new JellyfinClient.Item();
          s.id = item.seriesId;
          s.name = item.seriesName;
          s.type = "Series";
          navigate(() -> renderDetails(s, item.seasonId), true);
        }
      });
      left.add(series);
      left.add(Box.createVerticalStrut(6));
    }
    left.add(titleLabel(item.name));
    left.add(Box.createVerticalStrut(14));

    JPanel metaLine = new JPanel();
    metaLine.setOpaque(false);
    metaLine.setLayout(new BoxLayout(metaLine, BoxLayout.X_AXIS));
    metaLine.setAlignmentX(Component.LEFT_ALIGNMENT);
    List<String> parts = new ArrayList<>();
    if (item.episodeCode() != null) parts.add(item.episodeCode());
    if (item.year > 0) parts.add(String.valueOf(item.year));
    String rt = runtimeText(item.runtimeMs());
    if (rt != null) parts.add(rt);
    for (String part : parts) {
      JLabel l = new JLabel(Theme.plain(part));
      l.setFont(Theme.font(Font.BOLD, 16f));
      l.setForeground(Theme.TEXT);
      metaLine.add(l);
      metaLine.add(Box.createHorizontalStrut(22));
    }
    if (item.communityRating > 0) {
      JLabel r = new JLabel(I18n.num(item.communityRating, 1));
      r.setFont(Theme.font(Font.BOLD, 16f));
      r.setForeground(Theme.TEXT);
      r.setIcon(Theme.icon(Theme.Icon.STAR, 15, Theme.INDIGO));
      r.setIconTextGap(6);
      metaLine.add(r);
      metaLine.add(Box.createHorizontalStrut(22));
    }
    if (!item.officialRating.isEmpty()) metaLine.add(Theme.badge(item.officialRating, Theme.alpha(Theme.TEXT, 26), Theme.TEXT));
    if (item.userData.played()) {
      metaLine.add(Box.createHorizontalStrut(10));
      metaLine.add(Theme.badge("Watched", Theme.GOLD, Theme.NAVY_TEXT, Theme.Icon.CHECK));
    }
    metaLine.setMaximumSize(new Dimension(Integer.MAX_VALUE, metaLine.getPreferredSize().height));
    left.add(metaLine);
    left.add(Box.createVerticalStrut(24));

    if (!item.genres.isEmpty()) {
      left.add(app.detailLabel("Genres"));
      JPanel genreRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
      genreRow.setOpaque(false);
      genreRow.setAlignmentX(Component.LEFT_ALIGNMENT);
      genreRow.setBorder(Theme.pad(0, -8, 0, 0));
      for (String g : item.genres) genreRow.add(app.glassChip(g));
      genreRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, genreRow.getPreferredSize().height));
      left.add(genreRow);
      left.add(Box.createVerticalStrut(22));
    }

    if (!item.overview.isBlank()) {
      left.add(app.detailLabel("Summary"));
      JTextArea syn = new JTextArea(item.overview);
      syn.setEditable(false);
      syn.setFocusable(false);
      syn.setOpaque(false);
      syn.setLineWrap(true);
      syn.setWrapStyleWord(true);
      syn.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.1f));
      syn.setFont(Theme.font(Font.PLAIN, 15.5f));
      syn.setMaximumSize(Theme.dim(640, 160));
      syn.setAlignmentX(Component.LEFT_ALIGNMENT);
      left.add(syn);
      left.add(Box.createVerticalStrut(28));
    }

    left.add(actionRow(d));

    JPanel split = new JPanel(new BorderLayout(36, 0));
    split.setOpaque(false);
    split.setBorder(Theme.pad(14, 0, 0, 0));
    split.add(Theme.modernScroll(left, false), BorderLayout.CENTER);
    JComponent right = rightPanel(d);
    if (right != null) split.add(right, BorderLayout.EAST);
    backdrop.add(split, BorderLayout.CENTER);
    return backdrop;
  }

  private JComponent actionRow(DetailsData d) {
    JellyfinClient.Item item = d.item();
    JPanel row = new JPanel();
    row.setOpaque(false);
    row.setLayout(new BoxLayout(row, BoxLayout.X_AXIS));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);

    if (item.isBook()) {
      Theme.PillButton dl = new Theme.PillButton("Download & open", Theme.PillButton.Style.PRIMARY_GOLD);
      dl.setFont(Theme.font(Font.BOLD, 14.5f));
      dl.setBorder(Theme.pad(12, 22, 12, 26));
      dl.withIcon(Theme.Icon.DOWNLOAD);
      JLabel status = muted(" ");
      dl.addActionListener(e -> downloadBook(item, dl, status));
      row.add(dl);
      row.add(Box.createHorizontalStrut(14));
      row.add(status);
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
      return row;
    }

    JellyfinClient.Item target = item.isSeries() ? d.nextUp() : item;
    if (item.isSeries() && target == null && !d.episodes().isEmpty()) target = d.episodes().get(0);
    if (target != null && (target.isPlayable())) {
      JellyfinClient.Item t = target;
      boolean canResume = t.userData.positionTicks() > 0 && !t.userData.played();
      String code = item.isSeries() && t.episodeCode() != null ? " " + t.episodeCode() : "";
      Theme.PillButton play = new Theme.PillButton((canResume ? "Resume" : "Play") + code, Theme.PillButton.Style.PRIMARY_GOLD);
      play.setFont(Theme.font(Font.BOLD, 14.5f));
      play.setBorder(Theme.pad(12, 22, 12, 26));
      play.withIcon(Theme.Icon.PLAY);
      if (canResume) {
        String at = PlayerOverlay.fmt(t.userData.positionTicks() / (double) JellyfinClient.TICKS_PER_SECOND);
        play.setToolTipText("Resume from " + at);
      }
      play.addActionListener(e -> play(t, canResume));
      row.add(play);
      if (canResume) {
        row.add(Box.createHorizontalStrut(10));
        Theme.PillButton over = new Theme.PillButton("Start over", Theme.PillButton.Style.GLASS);
        over.setFont(Theme.font(Font.BOLD, 14f));
        over.setBorder(Theme.pad(12, 20, 12, 20));
        over.withIcon(Theme.Icon.REPLAY);
        over.addActionListener(e -> play(t, false));
        row.add(over);
      }
      row.add(Box.createHorizontalStrut(12));
    }
    if (item.isPlayable() || item.isSeries()) {
      boolean played = item.userData.played();
      Theme.CircleIconButton watched = new Theme.CircleIconButton(Theme.Icon.EYE,
          played ? "Watched — click to mark as unwatched" : "Mark as watched", 46);
      watched.setActive(played);
      watched.addActionListener(e -> {
        watched.setEnabled(false);
        setPlayed(item, !played, this::rerenderTop);
      });
      row.add(watched);
    }
    if (item.isPlayable()) {
      row.add(Box.createHorizontalStrut(10));
      Theme.CircleIconButton dl = new Theme.CircleIconButton(Theme.Icon.DOWNLOAD, "Download for offline viewing", 46);
      dl.getAccessibleContext().setAccessibleName("Download");
      dl.addActionListener(e -> download(item));
      row.add(dl);
    }
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    return row;
  }

  private Theme.RoundedPanel sidePanel() {
    Theme.RoundedPanel p = new Theme.RoundedPanel(22, Theme.alpha(Theme.blend(Theme.BG, Theme.SURFACE, 0.35f), 222)) {
      @Override public Dimension getPreferredSize() {
        Container parent = getParent();
        int pw = parent != null && parent.getWidth() > 0 ? parent.getWidth() : 1200;
        return new Dimension(Math.max(420, Math.min(540, (int) (pw * 0.40))), Theme.s(400));
      }
    };
    p.setLayout(new BorderLayout(0, 12));
    p.setBorder(Theme.pad(18, 16, 16, 16));
    return p;
  }

  private JComponent rightPanel(DetailsData d) {
    JellyfinClient.Item item = d.item();
    if (item.isSeries() || (item.isEpisode() && !d.episodes().isEmpty())) return episodesPanel(d);
    if (item.mediaSources.isEmpty()) return null;
    // Movies / videos: media info
    Theme.RoundedPanel panel = sidePanel();
    JLabel head = new JLabel("Media");
    head.setFont(Theme.font(Font.BOLD, 17f));
    head.setForeground(Theme.TEXT);
    panel.add(head, BorderLayout.NORTH);
    Theme.ScrollColumn col = new Theme.ScrollColumn();
    JellyfinClient.MediaSource ms = item.mediaSources.get(0);
    addInfo(col, "Container", ms.container().isEmpty() ? "—" : ms.container().toUpperCase(Locale.ROOT));
    for (String type : new String[]{"Video", "Audio", "Subtitle"}) {
      for (JellyfinClient.Stream st : ms.ofType(type)) {
        String lang = st.language() != null ? MpvTracks.languageName(st.language()) : null;
        String desc = (st.title() != null ? st.title() : lang != null ? lang : st.codec().toUpperCase(Locale.ROOT))
            + (st.external() ? "  ·  external" : "") + (st.forced() ? "  ·  forced" : "");
        addInfo(col, type, desc);
      }
    }
    panel.add(Theme.modernScroll(col, false), BorderLayout.CENTER);
    return panel;
  }

  private static void addInfo(JPanel col, String k, String v) {
    JPanel row = new JPanel(new BorderLayout(12, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(6, 2, 6, 2));
    JLabel kl = new JLabel(Theme.plain(k));
    kl.setFont(Theme.font(Font.PLAIN, 13f));
    kl.setForeground(Theme.TEXT_MUTED);
    kl.setPreferredSize(Theme.dim(80, 20));
    JLabel vl = new JLabel(Theme.plain(v == null ? "" : v));
    vl.setFont(Theme.font(Font.BOLD, 13f));
    vl.setForeground(Theme.TEXT);
    row.add(kl, BorderLayout.WEST);
    row.add(vl, BorderLayout.CENTER);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    col.add(row);
  }

  private JComponent episodesPanel(DetailsData d) {
    JellyfinClient.Item item = d.item();
    Theme.RoundedPanel panel = sidePanel();
    JPanel header = new JPanel();
    header.setOpaque(false);
    header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
    if (item.isSeries() && !d.seasons().isEmpty()) {
      JPanel chips = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
      chips.setOpaque(false);
      chips.setAlignmentX(Component.LEFT_ALIGNMENT);
      chips.setBorder(Theme.pad(0, -6, 0, 0));
      for (JellyfinClient.Item s : d.seasons()) {
        Theme.ChipButton chip = new Theme.ChipButton(s.name, s.id.equals(d.seasonId()));
        chip.setBorder(Theme.pad(7, 14, 7, 14));
        chip.setFont(Theme.font(Font.BOLD, 12.5f));
        if (s.userData.played()) chip.setToolTipText("Watched");
        else if (s.userData.unplayedCount() > 0) chip.setToolTipText(s.userData.unplayedCount() + " unwatched");
        chip.addActionListener(e -> navigate(() -> renderDetails(item, s.id), false));
        chips.add(chip);
      }
      // wrap into as many lines as needed inside the panel width
      JPanel chipWrap = new JPanel(new BorderLayout()) {
        @Override public Dimension getPreferredSize() {
          int w = Math.max(200, panel.getPreferredSize().width - 32);
          chips.setSize(w, 10);
          Dimension p = chips.getPreferredSize();
          int lines = Math.max(1, (int) Math.ceil(p.width / (double) w));
          return new Dimension(w, lines * (chips.getComponentCount() > 0 ? chips.getComponent(0).getPreferredSize().height + 6 : 30) + 6);
        }
      };
      chipWrap.setOpaque(false);
      chipWrap.add(chips, BorderLayout.CENTER);
      chipWrap.setAlignmentX(Component.LEFT_ALIGNMENT);
      header.add(chipWrap);
      header.add(Box.createVerticalStrut(6));
    } else {
      JLabel l = new JLabel(Theme.plain(item.seasonName != null ? item.seasonName : "Episodes"));
      l.setFont(Theme.font(Font.BOLD, 17f));
      l.setForeground(Theme.TEXT);
      l.setAlignmentX(Component.LEFT_ALIGNMENT);
      header.add(l);
    }
    panel.add(header, BorderLayout.NORTH);

    Theme.ScrollColumn list = new Theme.ScrollColumn();
    for (JellyfinClient.Item ep : d.episodes()) list.add(episodeRow(ep, ep.id.equals(item.id)));
    if (d.episodes().isEmpty()) list.add(muted("No episodes in this season."));
    JScrollPane sp = Theme.modernScroll(list, false);
    panel.add(sp, BorderLayout.CENTER);
    // keep the current / next episode in view
    String focus = item.isEpisode() ? item.id : d.nextUp() != null ? d.nextUp().id : null;
    if (focus != null) {
      SwingUtilities.invokeLater(() -> {
        for (Component c : list.getComponents()) {
          if (focus.equals(c.getName())) {
            list.scrollRectToVisible(c.getBounds());
            break;
          }
        }
      });
    }
    return panel;
  }

  private JComponent episodeRow(JellyfinClient.Item ep, boolean current) {
    Color base = current ? Theme.alpha(Theme.GOLD, 26) : new Color(0, 0, 0, 0);
    Theme.RoundedPanel card = new Theme.RoundedPanel(16, base);
    card.setName(ep.id);
    card.setLayout(new BorderLayout(14, 0));
    card.setBorder(Theme.pad(8, 8, 8, 10));
    card.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(92)));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    JComponent thumb = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.clip(new RoundRectangle2D.Float(0, 0, w, h, 14, 14));
        String url = client.wideUrl(ep, 320);
        BufferedImage img = Artwork.get(url != null ? url : client.posterUrl(ep, 320));
        if (img != null) paintCover(g2, img, 0, 0, w, h);
        else paintPlaceholder(g2, ep, 0, 0, w, h);
        g2.setPaint(new GradientPaint(0, h * 0.4f, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 190)));
        g2.fillRect(0, 0, w, h);
        double p = progressOf(ep);
        if (p > 0) {
          g2.setColor(new Color(255, 255, 255, 60));
          g2.fillRect(0, h - 4, w, 4);
          g2.setColor(Theme.GOLD);
          g2.fillRect(0, h - 4, (int) Math.round(w * p), 4);
        }
        String code = ep.episodeCode();
        if (code != null) {
          g2.setColor(Color.WHITE);
          g2.setFont(Theme.font(Font.BOLD, 11.5f));
          g2.drawString(code, 9, h - 9);
        }
        g2.dispose();
      }
    };
    thumb.setPreferredSize(Theme.dim(128, 72));

    JPanel meta = new JPanel();
    meta.setOpaque(false);
    meta.setLayout(new BoxLayout(meta, BoxLayout.Y_AXIS));
    JLabel name = new JLabel(Theme.plain((ep.indexNumber >= 0 ? ep.indexNumber + ". " : "") + ep.name));
    name.setFont(Theme.font(Font.BOLD, 14.5f));
    name.setForeground(Theme.TEXT);
    List<String> bits = new ArrayList<>();
    if (ep.premiereDate != null && ep.premiereDate.length() >= 10) bits.add(ep.premiereDate.substring(0, 10));
    String rt = runtimeText(ep.runtimeMs());
    if (rt != null) bits.add(rt);
    if (progressOf(ep) > 0) {
      bits.add(PlayerOverlay.fmt(ep.userData.positionTicks() / (double) JellyfinClient.TICKS_PER_SECOND) + " watched");
    }
    JLabel sub = new JLabel(Theme.plain(bits.isEmpty() ? " " : String.join("  ·  ", bits)));
    sub.setFont(Theme.font(Font.PLAIN, 12f));
    sub.setForeground(Theme.TEXT_MUTED);
    JLabel desc = new JLabel(Theme.plain(ep.overview.isBlank() ? " " : ep.overview)); desc.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // from outside, never translated
    desc.setFont(Theme.font(Font.PLAIN, 12.5f));
    desc.setForeground(Theme.blend(Theme.TEXT, Theme.BG, 0.3f));
    meta.add(Box.createVerticalGlue());
    meta.add(name);
    meta.add(Box.createVerticalStrut(3));
    meta.add(sub);
    meta.add(Box.createVerticalStrut(4));
    meta.add(desc);
    meta.add(Box.createVerticalGlue());

    boolean played = ep.userData.played();
    Theme.CircleIconButton eye = new Theme.CircleIconButton(played ? Theme.Icon.CHECK : Theme.Icon.EYE,
        played ? "Watched — click to mark as unwatched" : "Mark as watched", 32);
    eye.setActive(played);
    eye.addActionListener(e -> {
      eye.setEnabled(false);
      setPlayed(ep, !played, this::rerenderTop);
    });
    JPanel eyeWrap = new JPanel(new GridBagLayout());
    eyeWrap.setOpaque(false);
    Theme.CircleIconButton dlBtn = new Theme.CircleIconButton(Theme.Icon.DOWNLOAD, "Download " + (ep.episodeCode() != null ? ep.episodeCode() : "episode"), 32);
    dlBtn.getAccessibleContext().setAccessibleName("Download");
    dlBtn.addActionListener(e -> download(ep));
    GridBagConstraints dgc = new GridBagConstraints();
    dgc.insets = new Insets(0, 0, 0, 6);
    eyeWrap.add(dlBtn, dgc);
    eyeWrap.add(eye);

    card.add(thumb, BorderLayout.WEST);
    card.add(meta, BorderLayout.CENTER);
    card.add(eyeWrap, BorderLayout.EAST);
    boolean resume = ep.userData.positionTicks() > 0 && !played;
    card.setToolTipText((resume ? "Resume " : "Play ") + (ep.episodeCode() != null ? ep.episodeCode() + " · " : "") + ep.name);
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { card.setColors(Theme.alpha(Theme.TEXT, 18), null, null); }
      @Override public void mouseExited(MouseEvent e) { card.setColors(base, null, null); }
      @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) itemMenu(card, e, ep); }
      @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) itemMenu(card, e, ep); }
      @Override public void mouseClicked(MouseEvent e) { if (SwingUtilities.isLeftMouseButton(e)) play(ep, resume); }
    });
    JPanel wrap = new JPanel(new BorderLayout());
    wrap.setOpaque(false);
    wrap.setName(ep.id);
    wrap.add(card);
    wrap.setBorder(Theme.pad(0, 0, 4, 0));
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(96)));
    return wrap;
  }

  // =========================================================================================================
  // Books
  // =========================================================================================================

  static Path cacheDir() {
    Path base = Platform.cacheBase();
    return base.resolve("cosmistream").resolve("jellyfin");
  }

  private void downloadBook(JellyfinClient.Item item, Theme.PillButton btn, JLabel status) {
    JellyfinClient c = client;
    btn.setEnabled(false);
    status.setText("Downloading…");
    async(-1, () -> {
      Path file = c.download(item, cacheDir().resolve("books"), MAX_BOOK_BYTES);
      // The server picks the name: anything that isn't a document could run, so only its folder is shown.
      Path shown = isDocumentName(file.getFileName().toString()) ? file : file.getParent();
      if (shown.equals(file)) openWithSystem(file);
      else DownloadsUi.openFolder(shown);
      return shown;
    }, shown -> {
      btn.setEnabled(true);
      if (status.isDisplayable()) status.setText("Opened " + shown.getFileName() + " (saved in " + shown.getParent() + ")");
    }, err -> {
      btn.setEnabled(true);
      if (status.isDisplayable()) {
        status.setText(Theme.plain(err));
        status.setForeground(Theme.DANGER);
      }
    });
  }

  private static final Set<String> DOCUMENT_TYPES = Set.of("pdf", "epub", "mobi", "azw3", "cbz", "cbr", "djvu", "txt", "fb2",
      "m4b", "m4a", "mp3", "aac", "flac", "ogg", "opus", "wav"); // audiobooks

  static boolean isDocumentName(String name) {
    int dot = name.lastIndexOf('.');
    return dot >= 0 && DOCUMENT_TYPES.contains(name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT));
  }

  /** Opens a downloaded file with the desktop's default application (blocking; call off the EDT). */
  static void openWithSystem(Path file) throws IOException {
    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
      try {
        Desktop.getDesktop().open(file.toFile());
        return;
      } catch (IOException | RuntimeException e) {
        // fall back to xdg-open
      }
    }
    if (!Platform.open(file.toString())) {
      throw new JellyfinClient.JellyfinException("Downloaded to " + file + ", but no application could open it");
    }
  }

  // =========================================================================================================
  // Music
  // =========================================================================================================

  private void renderAlbum(JellyfinClient.Item album) {
    int token = ++gen;
    detailsShowing = false;
    JPanel root = pageRootPanel();
    root.add(pageHeader(album.name, subtitleLine(album)), BorderLayout.NORTH);
    JLabel loading = muted("Loading tracks…");
    root.add(loading, BorderLayout.CENTER);
    showPage(root);
    JellyfinClient c = client;
    async(token, () -> c.albumTracks(album.id), tracks -> {
      root.remove(loading);
      JPanel body = new JPanel(new BorderLayout(32, 0));
      body.setOpaque(false);
      JPanel leftCol = new JPanel();
      leftCol.setOpaque(false);
      leftCol.setLayout(new BoxLayout(leftCol, BoxLayout.Y_AXIS));
      JComponent cover = new JComponent() {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.clip(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 22, 22));
          BufferedImage img = Artwork.get(client.imageUrl(album.id, "Primary", album.primaryTag, 600, null));
          if (img != null) paintCover(g2, img, 0, 0, getWidth(), getHeight());
          else paintPlaceholder(g2, album, 0, 0, getWidth(), getHeight());
          g2.dispose();
        }
      };
      Dimension cs = Theme.dim(260, 260);
      cover.setPreferredSize(cs);
      cover.setMaximumSize(cs);
      cover.setAlignmentX(Component.LEFT_ALIGNMENT);
      leftCol.add(cover);
      leftCol.add(Box.createVerticalStrut(16));
      Theme.PillButton playAll = new Theme.PillButton("Play album", Theme.PillButton.Style.PRIMARY_GOLD).withIcon(Theme.Icon.PLAY);
      playAll.setAlignmentX(Component.LEFT_ALIGNMENT);
      playAll.setEnabled(!tracks.isEmpty());
      playAll.addActionListener(e -> music.playQueue(tracks, 0));
      leftCol.add(playAll);
      leftCol.add(Box.createVerticalStrut(10));
      long totalMs = 0;
      for (JellyfinClient.Item t : tracks) totalMs += t.runtimeMs();
      String rt = runtimeText(totalMs);
      leftCol.add(muted(tracks.size() + (tracks.size() == 1 ? " track" : " tracks") + (rt != null ? "  ·  " + rt : "")));
      body.add(leftCol, BorderLayout.WEST);

      Theme.ScrollColumn list = new Theme.ScrollColumn();
      list.setBorder(Theme.pad(0, 0, 40, 8));
      int disc = Integer.MIN_VALUE;
      boolean multiDisc = tracks.stream().map(t -> t.parentIndexNumber).distinct().count() > 1;
      for (int i = 0; i < tracks.size(); i++) {
        JellyfinClient.Item t = tracks.get(i);
        if (multiDisc && t.parentIndexNumber != disc) {
          disc = t.parentIndexNumber;
          JLabel dl = new JLabel(disc > 0 ? "DISC " + disc : "OTHER");
          dl.setFont(Theme.tracked(Font.BOLD, 11.5f, 0.1f));
          dl.setForeground(Theme.GOLD);
          dl.setBorder(Theme.pad(12, 12, 6, 0));
          dl.setAlignmentX(Component.LEFT_ALIGNMENT);
          list.add(dl);
        }
        int idx = i;
        list.add(trackRow(t, () -> music.playQueue(tracks, idx)));
      }
      if (tracks.isEmpty()) list.add(muted("This album has no tracks."));
      body.add(Theme.modernScroll(list, false), BorderLayout.CENTER);
      root.add(body, BorderLayout.CENTER);
      root.revalidate();
      root.repaint();
    }, err -> {
      loading.setText(Theme.plain(err));
      loading.setForeground(Theme.DANGER);
    });
  }

  private JComponent trackRow(JellyfinClient.Item t, Runnable onPlay) {
    Color base = new Color(0, 0, 0, 0);
    Theme.RoundedPanel row = new Theme.RoundedPanel(12, base);
    row.setLayout(new BorderLayout(14, 0));
    row.setBorder(Theme.pad(10, 12, 10, 14));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JLabel num = new JLabel(t.indexNumber > 0 ? String.valueOf(t.indexNumber) : "•");
    num.setFont(Theme.font(Font.BOLD, 13f));
    num.setForeground(Theme.TEXT_MUTED);
    num.setPreferredSize(Theme.dim(28, 20));
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel name = new JLabel(Theme.plain(t.name)); name.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); // from outside, never translated
    name.setFont(Theme.font(Font.BOLD, 14f));
    name.setForeground(Theme.TEXT);
    text.add(name);
    if (!t.artists.isEmpty() && (t.albumArtist == null || !String.join(", ", t.artists).equals(t.albumArtist))) {
      JLabel ar = new JLabel(Theme.plain(String.join(", ", t.artists)));
      ar.setFont(Theme.font(Font.PLAIN, 12f));
      ar.setForeground(Theme.TEXT_MUTED);
      text.add(ar);
    }
    JLabel dur = new JLabel(t.runTimeTicks > 0 ? PlayerOverlay.fmt(t.runTimeTicks / (double) JellyfinClient.TICKS_PER_SECOND) : "");
    dur.setFont(Theme.font(Font.PLAIN, 13f));
    dur.setForeground(Theme.TEXT_MUTED);
    row.add(num, BorderLayout.WEST);
    row.add(text, BorderLayout.CENTER);
    row.add(dur, BorderLayout.EAST);
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
    row.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { row.setColors(Theme.alpha(Theme.TEXT, 18), null, null); }
      @Override public void mouseExited(MouseEvent e) { row.setColors(base, null, null); }
      @Override public void mouseClicked(MouseEvent e) { onPlay.run(); }
    });
    return row;
  }

  // =========================================================================================================
  // Photos
  // =========================================================================================================

  /** Full-screen photo viewer (undecorated dialog over the main window's screen); ←/→ browse, Esc closes. */
  private final class PhotoViewer {
    private final List<JellyfinClient.Item> photos;
    private int index;
    private final JDialog dlg;
    private final Map<String, BufferedImage> cache = Collections.synchronizedMap(new LinkedHashMap<>(8, 0.75f, true) {
      @Override protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) { return size() > 6; }
    });
    private final java.util.Set<String> loading = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Set<String> failed = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final JComponent canvas;
    private final int maxW;
    private final int maxH;

    PhotoViewer(List<JellyfinClient.Item> photos, int start) {
      this.photos = photos;
      this.index = Math.max(0, Math.min(start, photos.size() - 1));
      JFrame owner = app.frame();
      dlg = new JDialog(owner, "Photos", false);
      dlg.setUndecorated(true);
      Rectangle screen = owner.getGraphicsConfiguration() != null ? owner.getGraphicsConfiguration().getBounds()
          : new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
      maxW = Math.max(800, screen.width);
      maxH = Math.max(600, screen.height);
      dlg.setBounds(screen);
      canvas = new JComponent() {
        @Override protected void paintComponent(Graphics g) { paintPhoto((Graphics2D) g, getWidth(), getHeight()); }
      };
      canvas.setOpaque(true);
      canvas.setBackground(Color.BLACK);
      canvas.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          if (e.getY() < 70 && e.getX() > canvas.getWidth() - 90) close();
          else if (e.getX() < canvas.getWidth() / 3) step(-1);
          else if (e.getX() > canvas.getWidth() * 2 / 3) step(1);
        }
      });
      dlg.setContentPane(canvas);
      JRootPane rp = dlg.getRootPane();
      bind(rp, "LEFT", "prev", () -> step(-1));
      bind(rp, "RIGHT", "next", () -> step(1));
      bind(rp, "ESCAPE", "close", this::close);
      bind(rp, "SPACE", "next2", () -> step(1));
    }

    private void bind(JRootPane rp, String key, String name, Runnable r) {
      rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
      rp.getActionMap().put(name, new AbstractAction() {
        @Override public void actionPerformed(ActionEvent e) { r.run(); }
      });
    }

    void show() {
      if (photos.isEmpty()) return;
      dlg.setVisible(true);
      canvas.requestFocusInWindow();
      ensureLoaded(index);
      ensureLoaded(index + 1);
    }

    private void close() { dlg.dispose(); }

    private void step(int d) {
      int n = index + d;
      if (n < 0 || n >= photos.size()) return;
      index = n;
      ensureLoaded(index);
      ensureLoaded(index + d);
      canvas.repaint();
    }

    private void ensureLoaded(int i) {
      if (i < 0 || i >= photos.size()) return;
      String url = client.photoUrl(photos.get(i), maxW, maxH);
      if (url == null || cache.containsKey(url) || failed.contains(url) || !loading.add(url)) return;
      io.execute(() -> {
        try {
          BufferedImage img = ImageIO.read(new ByteArrayInputStream(StremioAddons.fetchBytes(url, "image/jpeg,image/png;q=0.9,image/*;q=0.5", 40 * 1024 * 1024)));
          if (img == null) failed.add(url);
          else cache.put(url, img);
        } catch (IOException | RuntimeException e) {
          failed.add(url);
        } finally {
          loading.remove(url);
          SwingUtilities.invokeLater(canvas::repaint);
        }
      });
    }

    private void paintPhoto(Graphics2D g, int w, int h) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      g2.setColor(Color.BLACK);
      g2.fillRect(0, 0, w, h);
      JellyfinClient.Item it = photos.get(index);
      String url = client.photoUrl(it, maxW, maxH);
      BufferedImage img = url == null ? null : cache.get(url);
      g2.setFont(Theme.font(Font.BOLD, 15f));
      if (img != null) {
        double scale = Math.min(w / (double) img.getWidth(), h / (double) img.getHeight());
        scale = Math.min(scale, 2.0);
        int dw = (int) Math.round(img.getWidth() * scale);
        int dh = (int) Math.round(img.getHeight() * scale);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
      } else {
        g2.setColor(new Color(255, 255, 255, 150));
        String msg = url != null && failed.contains(url) ? "Couldn't load this photo" : "Loading…";
        g2.drawString(msg, (w - g2.getFontMetrics().stringWidth(msg)) / 2, h / 2);
      }
      // caption + controls
      g2.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 150), 0, 80, new Color(0, 0, 0, 0)));
      g2.fillRect(0, 0, w, 80);
      g2.setColor(Color.WHITE);
      g2.drawString(it.name + "   " + (index + 1) + " / " + photos.size(), 24, 36);
      g2.setFont(Theme.font(Font.PLAIN, 12.5f));
      g2.setColor(new Color(255, 255, 255, 170));
      g2.drawString("← / → to browse  ·  Esc to close", 24, 56);
      Theme.drawIcon(g2, Theme.Icon.CLOSE, w - 56, 22, 26, Color.WHITE);
      if (index > 0) Theme.drawIcon(g2, Theme.Icon.CHEVRON_LEFT, 20, h / 2.0 - 20, 40, new Color(255, 255, 255, 150));
      if (index < photos.size() - 1) Theme.drawIcon(g2, Theme.Icon.CHEVRON_RIGHT, w - 60, h / 2.0 - 20, 40, new Color(255, 255, 255, 150));
      g2.dispose();
    }
  }

  // =========================================================================================================
  // Search (Discover)
  // =========================================================================================================

  /** Searches the server for {@code q}; {@code done} runs on the EDT with the results (only if signed in). */
  void search(String q, Runnable done) {
    if (!connected() || q.length() < 2) return;
    JellyfinClient c = client;
    async(-1, () -> c.search(q, 24), items -> {
      searchFor = q;
      searchResults = items;
      done.run();
    }, err -> {
      searchFor = q;
      searchResults = List.of();
      System.err.println("Jellyfin: search failed: " + err);
    });
  }

  /** "From your Jellyfin" strip for Discover, or null when there are no results for {@code q}. */
  JComponent searchSection(String q) {
    if (!connected() || q == null || q.isEmpty() || !q.equals(searchFor) || searchResults.isEmpty()) return null;
    JPanel p = new JPanel();
    p.setOpaque(false);
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel head = new JLabel("From your Jellyfin");
    head.setFont(Theme.font(Font.BOLD, 18f));
    head.setForeground(Theme.TEXT);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.setBorder(Theme.pad(0, 2, 10, 0));
    p.add(head);
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, -14, 0, 0));
    for (JellyfinClient.Item it : searchResults) {
      boolean square = it.isAlbum();
      JComponent card = posterCard(it, square, () -> open(it));
      card.setPreferredSize(new Dimension(Theme.s(140), square ? 196 : 262));
      row.add(card);
    }
    JScrollPane sp = Theme.modernScroll(row, true);
    sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    sp.setPreferredSize(Theme.dim(10, 280));
    sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(280)));
    sp.setAlignmentX(Component.LEFT_ALIGNMENT);
    p.add(sp);
    p.add(Box.createVerticalStrut(16));
    JLabel more = new JLabel("From Cinemeta");
    more.setFont(Theme.font(Font.BOLD, 18f));
    more.setForeground(Theme.TEXT);
    more.setBorder(Theme.pad(0, 2, 6, 0));
    more.setAlignmentX(Component.LEFT_ALIGNMENT);
    p.add(more);
    return p;
  }

  // =========================================================================================================
  // Settings
  // =========================================================================================================

  /** One-line status for the Add-ons page card. */
  String statusLine() {
    JellyfinClient.Session s = client.session();
    if (s == null) return "Not connected. Sign in to browse and play your Jellyfin libraries.";
    return "Signed in as " + s.userName() + " on " + serverLabel() + " (" + s.server() + ")";
  }

  private static JTextField styledField(JTextField f, String placeholder) {
    f.setOpaque(false);
    f.setBorder(BorderFactory.createEmptyBorder());
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 14f));
    f.putClientProperty("placeholder", placeholder);
    f.setToolTipText(placeholder);
    return f;
  }

  private static JComponent fieldPill(JTextField f, int width0) {
    int width = Theme.s(width0);
    Theme.RoundedPanel wrap = new Theme.RoundedPanel(12, Theme.alpha(Theme.TEXT, 20));
    wrap.setLayout(new BorderLayout());
    wrap.setBorder(Theme.pad(0, 14, 0, 14));
    wrap.add(f, BorderLayout.CENTER);
    Dimension d = new Dimension(width, Theme.s(38));
    wrap.setPreferredSize(d);
    wrap.setMaximumSize(d);
    return wrap;
  }

  /** Settings → Jellyfin: connect / sign in, or the signed-in account with Disconnect. */
  void populateSettings(JPanel pane) {
    app.settingsPageHeader(pane, "Jellyfin / Emby / Silo", "Browse and play your own Jellyfin, Emby or Silo server (LAN or remote)");
    JellyfinClient.Session s = client.session();
    if (s != null && !addingServer) {
      Theme.RoundedPanel card = app.settingsCard(pane, "Account");
      app.addRow(card, app.settingsRow("Server", serverLabel() + "  ·  " + s.server(),
          Theme.badge("Connected", Theme.alpha(Theme.EMERALD, 40), Theme.EMERALD, Theme.Icon.CHECK)));
      JLabel libs = new JLabel("Loading libraries…");
      libs.setFont(Theme.font(Font.PLAIN, 12.5f));
      libs.setForeground(Theme.TEXT_MUTED);
      Theme.PillButton disconnect = new Theme.PillButton("Disconnect", Theme.PillButton.Style.DANGER).compact();
      disconnect.addActionListener(e -> disconnect(disconnect));
      app.addRow(card, app.settingsRow("Signed in as " + s.userName(), libs, disconnect));
      JellyfinClient c = client;
      async(-1, c::views, views -> {
        if (!libs.isDisplayable()) return;
        List<String> names = new ArrayList<>();
        for (JellyfinClient.Item v : views) names.add(v.name);
        libs.setText(names.isEmpty() ? "No libraries shared with this user" : "Libraries: " + String.join(", ", names));
      }, err -> {
        if (libs.isDisplayable()) {
          libs.setText(Theme.plain(err));
          libs.setForeground(Theme.DANGER);
        }
      });
      // Other servers signed in to on this device: switch without a password, or remove.
      Theme.RoundedPanel others = app.settingsCard(pane, "Other servers");
      for (JellyfinClient.Session o : savedServers()) {
        if (key(o).equals(key(s))) continue;
        Theme.PillButton sw = new Theme.PillButton("Switch", Theme.PillButton.Style.OUTLINE).compact();
        sw.addActionListener(e -> switchTo(o));
        Theme.PillButton rm = new Theme.PillButton("Remove", Theme.PillButton.Style.DANGER).compact();
        rm.addActionListener(e -> {
          forget(o);
          JellyfinClient gone = client.withSession(o);
          io.execute(() -> {
            try { gone.logout(); } catch (JellyfinClient.JellyfinException ignored) { /* forgotten locally either way */ }
          });
          app.jellyfinChanged();
        });
        JPanel bs = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        bs.setOpaque(false);
        bs.add(sw);
        bs.add(rm);
        String name = o.serverName() == null || o.serverName().isBlank() ? o.server() : o.serverName();
        app.addRow(others, app.settingsRow(name, (o.userName() == null || o.userName().isBlank() ? "" : o.userName() + "  ·  ") + o.server(), bs));
      }
      Theme.PillButton add = new Theme.PillButton("Add Server", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.PLUS);
      add.addActionListener(e -> {
        addingServer = true;
        app.jellyfinChanged();
      });
      app.addRow(others, app.settingsRow("Add another server", "Sign in to one more Jellyfin, Emby or Silo server; switch between them here", add));
      Theme.RoundedPanel about = app.settingsCard(pane, "Privacy");
      app.addRow(about, app.settingsRow("Stored credentials",
          "Only the access token is saved (owner-only file in " + configFile.getParent() + "); the password is never stored",
          new JLabel()));
      return;
    }

    Theme.RoundedPanel card = app.settingsCard(pane, addingServer && s != null ? "Add another server" : "Connect to a server");
    JTextField server = styledField(CosmiStream.placeholderField(""), "http://192.168.1.10:8096");
    JTextField user = styledField(CosmiStream.placeholderField(""), "Username");
    JPasswordField pw = new JPasswordField();
    styledField(pw, "Password");
    app.addRow(card, app.settingsRow("Server address", "Jellyfin, Emby or Silo address (e.g. http://192.168.1.10:8096 or https://host/emby)", fieldPill(server, 300)));
    app.addRow(card, app.settingsRow("Username", "Your Jellyfin, Emby or Silo user", fieldPill(user, 300)));
    app.addRow(card, app.settingsRow("Password", "Sent once to sign in; never stored", fieldPill(pw, 300)));
    JLabel status = new JLabel("Not connected");
    status.setFont(Theme.font(Font.PLAIN, 12.5f));
    status.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton test = new Theme.PillButton("Test connection", Theme.PillButton.Style.OUTLINE).compact();
    Theme.PillButton signIn = new Theme.PillButton("Sign in", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    buttons.setOpaque(false);
    buttons.add(test);
    buttons.add(signIn);
    if (addingServer && s != null) {
      Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
      cancel.addActionListener(e -> {
        addingServer = false;
        app.jellyfinChanged();
      });
      buttons.add(cancel);
    }
    app.addRow(card, app.settingsRow("Status", status, buttons));

    test.addActionListener(e -> {
      String addr = server.getText();
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Checking…");
      test.setEnabled(false);
      JellyfinClient c = client;
      async(-1, () -> c.publicInfo(addr), info -> {
        test.setEnabled(true);
        status.setForeground(Theme.EMERALD);
        status.setText("Found " + info.name() + " (" + info.brand() + (info.version().isEmpty() ? "" : " " + info.version()) + ")");
      }, err -> {
        test.setEnabled(true);
        status.setForeground(Theme.DANGER);
        status.setText(Theme.plain(err));
      });
    });
    Runnable doSignIn = () -> {
      String addr = server.getText();
      String name = user.getText().trim();
      char[] pwChars = pw.getPassword();
      if (name.isEmpty()) {
        status.setForeground(Theme.DANGER);
        status.setText("Enter your username");
        return;
      }
      String insecure = JellyfinClient.insecureServerWarning(addr);
      if (insecure != null && !Dialogs.confirm(server, Dialogs.Kind.WARNING, "Unencrypted Connection",
          insecure, "Sign in anyway")) {
        java.util.Arrays.fill(pwChars, '\0');
        return;
      }
      String password = new String(pwChars);
      java.util.Arrays.fill(pwChars, '\0');
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Signing in…");
      signIn.setEnabled(false);
      test.setEnabled(false);
      JellyfinClient c = client;
      async(-1, () -> {
        JellyfinClient.ServerInfo info = c.publicInfo(addr);
        return c.authenticate(info.resolvedServer(), name, password, info.name());
      }, session -> {
        pw.setText("");
        signedIn(session);
      }, err -> {
        signIn.setEnabled(true);
        test.setEnabled(true);
        status.setForeground(Theme.DANGER);
        status.setText(Theme.plain(err));
      });
    };
    signIn.addActionListener(e -> doSignIn.run());
    pw.addActionListener(e -> doSignIn.run());
  }

  private void signedIn(JellyfinClient.Session s) {
    addingServer = false;
    remember(s);
    client = client.withSession(s);
    trustImages(s);
    persist();
    home = null;
    homeError = null;
    homeFetchedAt = 0;
    app.jellyfinChanged();
  }

  private void disconnect(Theme.PillButton btn) {
    btn.setEnabled(false);
    JellyfinClient c = client;
    music.stop();
    io.execute(() -> {
      try {
        c.logout();
      } catch (JellyfinClient.JellyfinException e) {
        System.err.println("Jellyfin: sign-out on the server failed (" + e.getMessage() + "); forgetting the token anyway");
      }
    });
    if (c.session() != null) forget(c.session());
    client = client.withSession(null);
    trustImages(null);
    persist();
    home = null;
    homeError = null;
    searchResults = List.of();
    searchFor = "";
    app.jellyfinChanged();
  }
}
