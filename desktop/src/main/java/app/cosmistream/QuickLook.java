package app.cosmistream;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Hover "quick look" for poster cards: resting the pointer on a poster for a moment grows a larger card over it
 * (on the window's popup layer, so it may overlap neighbouring posters) with the backdrop and title logo,
 * "Series \u2022 2023 \u2022 IMDb 8.6", genres, a three-line synopsis, "View details" and watched / library toggles.
 * It closes when the pointer leaves both the poster and the card, on scrolling and on navigation.
 */
final class QuickLook {

  /** What the card can do in the app. All methods are called on the EDT. */
  interface Actions {
    void openDetails(MediaCatalog.MediaCard item);

    boolean isWatched(String id);

    void setWatched(String id, boolean watched);

    boolean inLibrary(String id);

    void setInLibrary(String id, boolean in);

    /** Autoplay the trailer (muted) in the card, Prime Video style. */
    boolean trailers();

    /** Opens the full trailer player for {@code item}. */
    default void playTrailer(MediaCatalog.MediaCard item, String youtubeId) {}
  }

  private static final int DELAY_MS = 600;
  private static final int CARD_W = 356;
  private static final int RADIUS = 18;
  /** How long the card stays open before starting the trailer preview. */
  private static final int TRAILER_DELAY_MS = 260;
  /** Resolved trailer stream URLs (video + optional separate audio; YouTube's expire after a few hours). */
  private record TrailerStream(String videoUrl, String audioUrl, long fetchedAt) {}
  private static final java.util.Map<String, TrailerStream> STREAMS = new java.util.concurrent.ConcurrentHashMap<>();
  private static final long STREAM_TTL_MS = 2L * 60 * 60 * 1000;
  /** Remembered mute preference across hover previews (sound on by default). */
  private static volatile boolean rememberMuted = false;
  /** The trailer's mpv, killed if the app exits while it plays. */
  private static volatile EmbeddedMpv playing;
  static {
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      EmbeddedMpv m = playing;
      if (m != null) m.killNow();
    }, "cosmistream-quicklook-exit"));
  }
  private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "cosmistream-quicklook");
    t.setDaemon(true);
    return t;
  });

  private final JFrame frame;
  private final Actions actions;
  private final Timer showTimer;
  private final Timer watchTimer;
  private JComponent pendingAnchor;
  private MediaCatalog.MediaCard pendingItem;
  private JComponent anchor;
  private Card card;

  QuickLook(JFrame frame, Actions actions) {
    this.frame = frame;
    this.actions = actions;
    showTimer = new Timer(DELAY_MS, e -> showPending());
    showTimer.setRepeats(false);
    // Closes the card once the pointer is over neither the poster nor the card (cheaper and sturdier than
    // juggling enter/exit events between two overlapping components).
    watchTimer = new Timer(120, e -> {
      if (card != null && !pointerOver(card) && (anchor == null || !pointerOver(anchor))) hide();
    });
    AWTEventListener scrollHide = ev -> {
      if (card != null && ev.getID() == MouseEvent.MOUSE_WHEEL) hide();
      else if (pendingAnchor != null && ev.getID() == MouseEvent.MOUSE_WHEEL) showTimer.stop();
    };
    Toolkit.getDefaultToolkit().addAWTEventListener(scrollHide, AWTEvent.MOUSE_WHEEL_EVENT_MASK);
  }

  /** Makes {@code poster} open a quick look for {@code item} when hovered. */
  void install(JComponent poster, MediaCatalog.MediaCard item) {
    poster.setToolTipText(null); // the card shows the title; a tooltip would pop up over it
    poster.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) {
        if (card != null && anchor == poster) return;
        pendingAnchor = poster;
        pendingItem = item;
        showTimer.restart();
      }

      @Override public void mouseExited(MouseEvent e) {
        if (pendingAnchor == poster) {
          showTimer.stop();
          pendingAnchor = null;
        }
      }

      @Override public void mousePressed(MouseEvent e) {
        showTimer.stop(); // a click opens the details page right away
        pendingAnchor = null;
      }
    });
  }

  /** Closes the card (e.g. on navigation). */
  void hide() {
    showTimer.stop();
    watchTimer.stop();
    pendingAnchor = null;
    if (card != null) {
      card.stopTrailer();
      Container parent = card.getParent();
      if (parent != null) {
        Rectangle r = card.getBounds();
        parent.remove(card);
        parent.repaint(r.x, r.y, r.width, r.height);
      }
      card = null;
    }
    anchor = null;
  }

  private void showPending() {
    JComponent a = pendingAnchor;
    MediaCatalog.MediaCard item = pendingItem;
    pendingAnchor = null;
    if (a == null || item == null || !a.isShowing() || !pointerOver(a) || !frame.isActive()) return;
    hide();
    JLayeredPane layer = frame.getLayeredPane();
    Card c = new Card(item);
    Dimension d = c.getPreferredSize();
    Rectangle ab = SwingUtilities.convertRectangle(a.getParent(), a.getBounds(), layer);
    int x = ab.x + ab.width / 2 - d.width / 2;
    int y = ab.y + Math.max(0, (int) (ab.width * 0.75 * 0.5)) - d.height / 4; // grows mostly downward from the art
    x = Math.max(8, Math.min(x, layer.getWidth() - d.width - 8));
    y = Math.max(8, Math.min(y, layer.getHeight() - d.height - 8));
    c.setBounds(x, y, d.width, d.height);
    layer.add(c, JLayeredPane.POPUP_LAYER);
    layer.revalidate();
    c.repaint();
    card = c;
    anchor = a;
    watchTimer.restart();
    c.scheduleTrailer();
  }

  /** The trailer's direct stream URL(s) (muxed or separate video + audio), cached; blocks. */
  private static TrailerStream streamUrl(String youtubeId) throws java.io.IOException {
    TrailerStream hit = STREAMS.get(youtubeId);
    if (hit != null && System.currentTimeMillis() - hit.fetchedAt() < STREAM_TTL_MS) return hit;
    String out = YtDlp.run(List.of("--no-warnings",
        "-f", "18/b[height<=480][vcodec!=none][acodec!=none]/bv*[height<=480]+ba/bv*[height<=720]+ba/b",
        "-g", "--no-playlist", "--", YouTube.watchUrl(youtubeId)), 35, 64 * 1024);
    List<String> urls = new ArrayList<>();
    if (out != null) {
      for (String line : out.strip().split("\\R")) {
        String u = line.strip();
        if (u.startsWith("http://") || u.startsWith("https://")) urls.add(u);
      }
    }
    if (urls.isEmpty()) throw new java.io.IOException("no playable format");
    TrailerStream stream = new TrailerStream(urls.get(0), urls.size() > 1 ? urls.get(1) : null, System.currentTimeMillis());
    STREAMS.put(youtubeId, stream);
    return stream;
  }

  private static boolean pointerOver(Component c) {
    if (c == null || !c.isShowing()) return false;
    PointerInfo pi = MouseInfo.getPointerInfo();
    if (pi == null) return false;
    Point p = new Point(pi.getLocation());
    SwingUtilities.convertPointFromScreen(p, c);
    return c.contains(p);
  }

  // ---------------------------------------------------------------------------------------------------------------

  /** The quick-look card. Painted by hand except for its three buttons. */
  private final class Card extends JPanel {
    private final MediaCatalog.MediaCard item;
    private final int artH = (int) Math.round(CARD_W * 9 / 16.0);
    private final List<String> synopsisLines = new ArrayList<>();
    private final JButton details;
    private final RoundToggle watchedBtn;
    private final RoundToggle libBtn;
    private final RoundAction trailerBtn;
    private final SoundToggle soundBtn;
    // trailer (EDT): mpv renders into a heavyweight canvas over the art, shown once the first frame plays
    private Timer trailerTimer;
    private Timer loadAnimTimer;
    private int loadAnimTick;
    private boolean loadingPreview;
    private String resolvedTrailerId;
    private Canvas video;
    private EmbeddedMpv mpv;
    private boolean trailerStopped;
    private boolean muted = rememberMuted;

    Card(MediaCatalog.MediaCard item) {
      super(null);
      this.item = item;
      setOpaque(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

      details = new JButton("View Details") {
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
          g2.setColor(hover ? Theme.GOLD_BRIGHT : Theme.GOLD);
          g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
          g2.setFont(getFont());
          FontMetrics fm = g2.getFontMetrics();
          g2.setColor(Theme.NAVY_TEXT);
          String t = getText();
          int icon = 13;
          float tx = (getWidth() - fm.stringWidth(t) - 6 - icon) / 2f;
          g2.drawString(t, tx, (getHeight() + fm.getAscent() - fm.getDescent()) / 2f);
          Theme.drawIcon(g2, Theme.Icon.CHEVRON_RIGHT, tx + fm.stringWidth(t) + 6, (getHeight() - icon) / 2.0, icon, Theme.NAVY_TEXT);
          g2.dispose();
        }
      };
      details.setFont(Theme.font(Font.BOLD, 13.5f));
      details.setContentAreaFilled(false);
      details.setBorderPainted(false);
      details.setFocusPainted(false);
      details.setFocusable(false);
      details.addActionListener(e -> open());

      watchedBtn = new RoundToggle(Theme.Icon.CHECK, "Mark as watched", "Watched (click to unmark)",
          () -> actions.isWatched(item.id()), on -> actions.setWatched(item.id(), on));
      libBtn = new RoundToggle(Theme.Icon.PLUS, "Add to Library", "In your Library (click to remove)",
          () -> actions.inLibrary(item.id()), on -> actions.setInLibrary(item.id(), on));
      trailerBtn = new RoundAction(Theme.Icon.PLAY, "Watch trailer", () -> {
        String yt = resolvedTrailerId != null ? resolvedTrailerId : MediaCatalog.TRAILERS.get(item.id());
        if (yt != null) {
          hide();
          actions.playTrailer(item, yt);
        }
      });
      trailerBtn.setVisible(MediaCatalog.TRAILERS.get(item.id()) != null);
      soundBtn = new SoundToggle(() -> muted, () -> {
        muted = !muted;
        rememberMuted = muted;
        if (mpv != null) mpv.setProperty("mute", muted);
      });
      soundBtn.setVisible(false);
      add(details);
      add(trailerBtn);
      add(soundBtn);
      add(watchedBtn);
      add(libBtn);

      addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { open(); }
      });
      // Synopsis wrapped once, for the fixed card width.
      FontMetrics fm = getFontMetrics(Theme.font(Font.PLAIN, 13f));
      wrap(item.synopsis() == null ? "" : item.synopsis().trim(), fm, CARD_W - 32, 3, synopsisLines);
      setPreferredSize(new Dimension(CARD_W, layoutButtons(false)));
    }

    private void open() {
      hide();
      actions.openDetails(item);
    }

    private void setLoadingPreview(boolean on) {
      loadingPreview = on;
      if (on) {
        if (loadAnimTimer == null) {
          loadAnimTimer = new Timer(80, ev -> { loadAnimTick++; repaint(0, 0, getWidth(), artH); });
        }
        if (!loadAnimTimer.isRunning()) loadAnimTimer.start();
      } else if (loadAnimTimer != null) {
        loadAnimTimer.stop();
      }
      repaint(0, 0, getWidth(), artH);
    }

    void scheduleTrailer() {
      if (!actions.trailers() || !YtDlp.available()) return;
      String id = item.id();
      if (id == null || id.isBlank() || id.startsWith("site:")) return;
      trailerTimer = new Timer(TRAILER_DELAY_MS, e -> {
        if (trailerStopped) return;
        setLoadingPreview(true);
        IO.execute(() -> {
          if (trailerStopped) return;
          String yt = null;
          TrailerStream stream = null;
          try {
            yt = MediaCatalog.TRAILERS.get(id);
            if (yt == null && id.matches("tt\\d+") && !MediaCatalog.META.containsKey(id)) {
              // Catalog rows carry no trailer; the full metadata (as the details page loads it) does.
              Cinemeta.Meta meta = Cinemeta.meta(Cinemeta.apiType(item), id);
              MediaCatalog.META.putIfAbsent(id, meta);
              yt = MediaCatalog.TRAILERS.get(id);
              SwingUtilities.invokeLater(() -> {
                if (!trailerStopped) {
                  setPreferredSize(new Dimension(CARD_W, layoutButtons(false)));
                  revalidate();
                  repaint();
                }
              });
            }
            // Fallback: find the official trailer via YouTube search when Cinemeta didn't supply one.
            if (yt == null && !trailerStopped && item.title() != null && !item.title().isBlank()) {
              String q = item.title() + (item.year() > 0 ? " " + item.year() : "") + " official trailer";
              YouTube.Results found = YouTube.search(q, YouTube.Kind.VIDEOS, 1);
              if (found != null && !found.videos().isEmpty()) {
                yt = found.videos().get(0).id();
                if (yt != null && !yt.isBlank()) MediaCatalog.TRAILERS.putIfAbsent(id, yt);
              }
            }
            if (yt == null || trailerStopped) {
              SwingUtilities.invokeLater(() -> setLoadingPreview(false));
              return;
            }
            final String foundYt = yt;
            SwingUtilities.invokeLater(() -> {
              if (!trailerStopped) {
                resolvedTrailerId = foundYt;
                trailerBtn.setVisible(true);
                doLayout();
                repaint();
              }
            });
            stream = streamUrl(yt);
          } catch (java.io.IOException | RuntimeException ex) {
            SwingUtilities.invokeLater(() -> setLoadingPreview(false));
            return; // no trailer then: the backdrop stays
          }
          final TrailerStream resolved = stream;
          SwingUtilities.invokeLater(() -> startTrailer(resolved));
        });
      });
      trailerTimer.setRepeats(false);
      trailerTimer.start();
    }

    private void startTrailer(TrailerStream stream) {
      if (trailerStopped || card != this || !isShowing() || stream == null) {
        setLoadingPreview(false);
        return;
      }
      Canvas c = new Canvas();
      c.setBackground(Color.BLACK);
      c.setVisible(false); // has its X window already; mapped once a frame is playing
      c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      c.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { open(); }
      });
      // inset a little so the card's rounded top corners stay visible around the (square) video window
      int inset = 6;
      c.setBounds(inset, inset, getWidth() - 2 * inset, artH - inset);
      add(c, 0);
      video = c;
      Long wid = EmbeddedMpv.x11WindowId(c);
      if (wid == null) {
        setLoadingPreview(false);
        stopTrailer();
        return;
      }
      Runnable revealVideo = () -> {
        if (video != null && !video.isVisible() && !trailerStopped) {
          setLoadingPreview(false);
          video.setVisible(true);
          soundBtn.setVisible(true);
          doLayout();
          repaint();
        }
      };
      EmbeddedMpv.Listener l = new EmbeddedMpv.Listener() {
        @Override public void onProperty(String name, Object value) {
          if (("time-pos".equals(name) && value instanceof Number n && n.doubleValue() > 0.02)
              || ("@file-loaded".equals(name))) {
            SwingUtilities.invokeLater(revealVideo);
          }
        }
        @Override public void onEvent(String event, java.util.Map<String, Object> message) {}
        @Override public void onExit(int code, boolean requested, String logTail) {
          SwingUtilities.invokeLater(() -> { if (!trailerStopped) stopTrailer(); });
        }
      };
      List<String> opts = List.of("--mute=" + (muted ? "yes" : "no"), "--volume=75", "--loop-file=inf",
          "--osd-level=0", "--sub-visibility=no", "--ytdl=no", "--audio-display=no",
          "--msg-level=all=error", "--cache=yes", "--keepaspect-window=no");
      java.util.Map<String, String> props = stream.audioUrl() != null
          ? java.util.Map.of("audio-files", stream.audioUrl())
          : java.util.Map.of();
      IO.execute(() -> {
        try {
          EmbeddedMpv m = EmbeddedMpv.start(stream.videoUrl(), wid, item.title() + " trailer", l, opts, props);
          SwingUtilities.invokeLater(() -> {
            if (trailerStopped) {
              m.close();
            } else {
              mpv = m;
              playing = m;
            }
          });
        } catch (java.io.IOException | RuntimeException ex) {
          SwingUtilities.invokeLater(this::stopTrailer);
        }
      });
    }

    /** Stops and removes the trailer (idempotent); the card falls back to its backdrop. */
    void stopTrailer() {
      trailerStopped = true;
      setLoadingPreview(false);
      if (trailerTimer != null) trailerTimer.stop();
      if (mpv != null) {
        if (playing == mpv) playing = null;
        mpv.close();
        mpv = null;
      }
      if (video != null) {
        remove(video);
        video = null;
        soundBtn.setVisible(false);
        doLayout();
        repaint();
      }
    }

    /** Positions the buttons below the text; returns the card height. */
    private int layoutButtons(boolean apply) {
      boolean hasGenres = !genreList().isEmpty();
      int y = artH + 14 + 22 + (hasGenres ? 28 : 0) + 6 + synopsisLines.size() * 19 + 14;
      if (apply) {
        int b = 36;
        int x = CARD_W - 16 - b;
        libBtn.setBounds(x, y, b, b);
        x -= 6 + b;
        watchedBtn.setBounds(x, y, b, b);
        if (soundBtn.isVisible()) {
          x -= 6 + b;
          soundBtn.setBounds(x, y, b, b);
        }
        if (trailerBtn.isVisible()) {
          x -= 6 + b;
          trailerBtn.setBounds(x, y, b, b);
        }
        details.setBounds(16, y, Math.max(108, x - 16 - 10), b);
      }
      return y + 36 + 16;
    }

    @Override public void doLayout() { layoutButtons(true); }

    private String meta() {
      List<String> parts = new ArrayList<>();
      if (item.year() > 0) parts.add(String.valueOf(item.year()));
      if (item.duration() != null && !item.duration().isBlank()) parts.add(item.duration().trim());
      String r = item.rating();
      if (r != null && !r.isBlank() && !r.equals("0") && !r.equals("0.0")) parts.add("IMDb " + I18n.decimal(r.trim()));
      if (parts.isEmpty() && item.type() != null && !item.type().isBlank()) parts.add(item.type());
      return String.join("  \u2022  ", parts);
    }

    private List<String> genreList() {
      List<String> all = MediaCatalog.GENRES.get(item.id());
      if (all != null && !all.isEmpty()) return I18n.genres(all);
      String gs = item.genre();
      if (gs == null || gs.isBlank()) return List.of();
      List<String> out = new ArrayList<>();
      for (String g : gs.split("[,/\\u2022\u00B7]+")) {
        String t = g.trim();
        if (!t.isEmpty()) out.add(I18n.genre(t));
      }
      return out;
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      int w = getWidth();
      int h = getHeight();
      // soft shadow
      for (int i = 6; i >= 1; i--) {
        g2.setColor(new Color(0, 0, 0, 10));
        g2.fill(new RoundRectangle2D.Float(-i + 2, -i + 4, w + 2 * i - 4, h + 2 * i - 4, RADIUS + i, RADIUS + i));
      }
      Shape body = new RoundRectangle2D.Float(0, 0, w - 1, h - 1, RADIUS, RADIUS);
      Color cardBg = Theme.quickLookSurface();
      g2.setColor(cardBg);
      g2.fill(body);

      // backdrop (art area), fading into the card
      Graphics2D a2 = (Graphics2D) g2.create();
      a2.clip(body);
      a2.clipRect(0, 0, w, artH);
      a2.setColor(Theme.alpha(Theme.TEXT, 14));
      a2.fillRect(0, 0, w, artH);
      boolean real = CosmiStream.paintArt(a2, item, 0, 0, w, artH, true);
      if (!real) Theme.drawIcon(a2, Theme.Icon.PLAY, w / 2.0 - 11, artH / 2.0 - 11, 22, Theme.alpha(Theme.TEXT, 150));
      a2.setPaint(new GradientPaint(0, artH * 0.45f, Theme.alpha(cardBg, 0), 0, artH, cardBg));
      a2.fillRect(0, 0, w, artH);
      // Animated "Loading preview..." indicator while resolving/buffering the hover trailer
      if (loadingPreview && (video == null || !video.isVisible())) {
        a2.setColor(new Color(0, 0, 0, 105));
        a2.fillRect(0, 0, w, artH);
        int dotR = 4;
        int gap = 14;
        int cx = w / 2;
        int cy = artH / 2 - 10;
        for (int i = -1; i <= 1; i++) {
          double phase = (loadAnimTick * 0.28) - (i + 1) * 0.9;
          int alpha = (int) Math.round(90 + 165 * (0.5 + 0.5 * Math.sin(phase)));
          a2.setColor(new Color(255, 255, 255, Math.max(40, Math.min(255, alpha))));
          a2.fillOval(cx + i * gap - dotR, cy - dotR, dotR * 2, dotR * 2);
        }
        String loadTxt = I18n.t("Loading preview\u2026");
        a2.setFont(Theme.font(Font.BOLD, 12.5f));
        FontMetrics lfm = a2.getFontMetrics();
        a2.setColor(new Color(255, 255, 255, 225));
        a2.drawString(loadTxt, (w - lfm.stringWidth(loadTxt)) / 2f, cy + 24);
      }
      a2.dispose();

      // title logo (or the title) at the bottom-left of the art
      BufferedImage logo = logo();
      if (logo != null) {
        double maxW = w * 0.55;
        double maxH = artH * 0.32;
        double s = Math.min(maxW / logo.getWidth(), maxH / logo.getHeight());
        int lw = (int) (logo.getWidth() * s);
        int lh = (int) (logo.getHeight() * s);
        Graphics2D l2 = (Graphics2D) g2.create();
        l2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        l2.drawImage(logo, 16, artH - lh - 6, lw, lh, null);
        l2.dispose();
      } else {
        g2.setFont(Theme.font(Font.BOLD, 20f));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(Theme.TEXT);
        g2.drawString(ellipsize(LocalTitles.of(item), fm, w - 32), 16, artH - 10);
      }

      int y = artH + 14 + 14;
      g2.setFont(Theme.font(Font.BOLD, 13f));
      g2.setColor(Theme.TEXT_MUTED);
      FontMetrics mf = g2.getFontMetrics();
      g2.drawString(ellipsize(meta(), mf, w - 32), 16, y);
      List<String> gList = genreList();
      if (!gList.isEmpty()) {
        y += 8;
        g2.setFont(Theme.font(Font.BOLD, 11.5f));
        FontMetrics gfm = g2.getFontMetrics();
        int gx = 16;
        int chipH = 22;
        int shown = 0;
        for (String gn : gList) {
          if (shown >= 3) break;
          int cw = gfm.stringWidth(gn) + 18;
          if (gx + cw > w - 16) break;
          g2.setColor(Theme.alpha(Theme.TEXT, 20));
          g2.fill(new RoundRectangle2D.Float(gx, y, cw, chipH, chipH, chipH));
          g2.setColor(Theme.alpha(Theme.TEXT, 200));
          g2.drawString(gn, gx + 9, y + (chipH + gfm.getAscent() - gfm.getDescent()) / 2f);
          gx += cw + 6;
          shown++;
        }
        y += chipH;
      }
      y += 6;
      g2.setFont(Theme.font(Font.PLAIN, 13f));
      g2.setColor(Theme.TEXT);
      for (String line : synopsisLines) {
        y += 19;
        g2.drawString(line, 16, y);
      }
      g2.setColor(Theme.alpha(Theme.TEXT, 26));
      g2.draw(body);
      g2.dispose();
    }

    private BufferedImage logo() {
      String url = LocalTitles.logo(item.id(), item.title());
      return url == null ? null : Artwork.get(url);
    }
  }

  /** Speaker toggle for the trailer's sound (muted by default). */
  private static final class SoundToggle extends JButton {
    private final java.util.function.BooleanSupplier muted;
    private boolean hover;

    SoundToggle(java.util.function.BooleanSupplier muted, Runnable toggle) {
      this.muted = muted;
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setFocusable(false);
      setToolTipText("Trailer sound");
      addActionListener(e -> {
        toggle.run();
        repaint();
      });
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
      });
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int d = Math.min(getWidth(), getHeight());
      g2.setColor(Theme.alpha(Theme.TEXT, hover ? 46 : 22));
      g2.fill(new Ellipse2D.Float(0, 0, d, d));
      double s = d * 0.44;
      double x = (d - s) / 2.0;
      double y = (d - s) / 2.0;
      g2.setColor(Theme.TEXT);
      g2.setStroke(new BasicStroke((float) (s * 0.1), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      java.awt.geom.Path2D sp = new java.awt.geom.Path2D.Double();
      sp.moveTo(x, y + s * 0.36);
      sp.lineTo(x + s * 0.22, y + s * 0.36);
      sp.lineTo(x + s * 0.5, y + s * 0.1);
      sp.lineTo(x + s * 0.5, y + s * 0.9);
      sp.lineTo(x + s * 0.22, y + s * 0.64);
      sp.lineTo(x, y + s * 0.64);
      sp.closePath();
      g2.fill(sp);
      if (muted.getAsBoolean()) {
        g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.66, y + s * 0.34, x + s * 0.98, y + s * 0.66));
        g2.draw(new java.awt.geom.Line2D.Double(x + s * 0.98, y + s * 0.34, x + s * 0.66, y + s * 0.66));
      } else {
        g2.draw(new java.awt.geom.Arc2D.Double(x + s * 0.42, y + s * 0.3, s * 0.32, s * 0.4, -55, 110, java.awt.geom.Arc2D.OPEN));
        g2.draw(new java.awt.geom.Arc2D.Double(x + s * 0.42, y + s * 0.12, s * 0.56, s * 0.76, -55, 110, java.awt.geom.Arc2D.OPEN));
      }
      g2.dispose();
    }
  }

  /** Circular action button (e.g. Watch full trailer). */
  private static final class RoundAction extends JButton {
    private final Theme.Icon icon;
    private boolean hover;

    RoundAction(Theme.Icon icon, String tip, Runnable onClick) {
      this.icon = icon;
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setFocusable(false);
      setToolTipText(I18n.t(tip));
      addActionListener(e -> onClick.run());
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
      });
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int d = Math.min(getWidth(), getHeight());
      g2.setColor(Theme.alpha(Theme.TEXT, hover ? 46 : 22));
      g2.fill(new Ellipse2D.Float(0, 0, d, d));
      double s = d * 0.44;
      Theme.drawIcon(g2, icon, (d - s) / 2, (d - s) / 2, s, Theme.TEXT);
      g2.dispose();
    }
  }

  /** Circular toggle (watched / library) that reflects the app state each time it paints. */
  private static final class RoundToggle extends JButton {
    private final Theme.Icon icon;
    private final java.util.function.BooleanSupplier state;
    private boolean hover;

    RoundToggle(Theme.Icon icon, String offTip, String onTip, java.util.function.BooleanSupplier state,
                java.util.function.Consumer<Boolean> set) {
      this.icon = icon;
      this.state = state;
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setFocusable(false);
      setToolTipText(state.getAsBoolean() ? onTip : offTip);
      addActionListener(e -> {
        boolean now = !state.getAsBoolean();
        set.accept(now);
        setToolTipText(now ? onTip : offTip);
        repaint();
      });
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
      });
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int d = Math.min(getWidth(), getHeight());
      boolean on = state.getAsBoolean();
      g2.setColor(on ? Theme.GOLD : Theme.alpha(Theme.TEXT, hover ? 46 : 22));
      g2.fill(new Ellipse2D.Float(0, 0, d, d));
      // "+" turns into a check once the title is in the library
      Theme.Icon shown = on && icon == Theme.Icon.PLUS ? Theme.Icon.CHECK : icon;
      double s = d * 0.46;
      Theme.drawIcon(g2, shown, (d - s) / 2, (d - s) / 2, s, on ? Theme.NAVY_TEXT : Theme.TEXT);
      g2.dispose();
    }
  }

  // ---------------------------------------------------------------------------------------------------------------

  static String ellipsize(String s, FontMetrics fm, int max) {
    if (s == null) return "";
    if (fm.stringWidth(s) <= max) return s;
    String dots = "\u2026";
    int end = s.length();
    while (end > 0 && fm.stringWidth(s.substring(0, end) + dots) > max) end--;
    return s.substring(0, end).stripTrailing() + dots;
  }

  /** Greedy word wrap into at most {@code maxLines}; the last line is ellipsized when text remains. */
  static void wrap(String text, FontMetrics fm, int width, int maxLines, List<String> out) {
    if (text.isEmpty()) return;
    String[] words = text.split("\\s+");
    StringBuilder line = new StringBuilder();
    int i = 0;
    while (i < words.length && out.size() < maxLines) {
      String candidate = line.length() == 0 ? words[i] : line + " " + words[i];
      if (fm.stringWidth(candidate) <= width || line.length() == 0) {
        line.setLength(0);
        line.append(candidate);
        i++;
        continue;
      }
      out.add(line.toString());
      line.setLength(0);
    }
    if (line.length() > 0 && out.size() < maxLines) out.add(line.toString());
    if (i < words.length && !out.isEmpty()) {
      // More text remains: the next word didn't fit, so appending it forces an ellipsis on the last line.
      int last = out.size() - 1;
      out.set(last, ellipsize(out.get(last) + " " + words[i], fm, width));
    }
  }
}
