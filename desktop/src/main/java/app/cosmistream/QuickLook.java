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
  }

  private static final int DELAY_MS = 650;
  private static final int CARD_W = 344;
  private static final int RADIUS = 18;
  /** How long the card must stay open before its trailer starts (yt-dlp needs a moment to resolve it anyway). */
  private static final int TRAILER_DELAY_MS = 900;
  /** Resolved trailer stream URLs (YouTube's expire after a few hours). */
  private static final java.util.Map<String, String[]> STREAMS = new java.util.concurrent.ConcurrentHashMap<>();
  private static final long STREAM_TTL_MS = 2L * 60 * 60 * 1000;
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

  /** The trailer's direct stream URL (a small progressive format with audio), cached; blocks. */
  private static String streamUrl(String youtubeId) throws java.io.IOException {
    String[] hit = STREAMS.get(youtubeId);
    if (hit != null && System.currentTimeMillis() - Long.parseLong(hit[1]) < STREAM_TTL_MS) return hit[0];
    String out = YtDlp.run(List.of("-f", "18/b[height<=480][vcodec!=none][acodec!=none]/b[height<=720]/b", "-g",
        "--no-playlist", "--", YouTube.watchUrl(youtubeId)), 45, 64 * 1024);
    String url = out == null ? null : out.strip().split("\\R")[0].strip();
    if (url == null || !url.startsWith("http")) throw new java.io.IOException("no playable format");
    STREAMS.put(youtubeId, new String[]{url, String.valueOf(System.currentTimeMillis())});
    return url;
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
    private final SoundToggle soundBtn;
    // trailer (EDT): mpv renders into a heavyweight canvas over the art, shown once the first frame plays
    private Timer trailerTimer;
    private Canvas video;
    private EmbeddedMpv mpv;
    private boolean trailerStopped;
    private boolean muted = true;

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
      soundBtn = new SoundToggle(() -> muted, () -> {
        muted = !muted;
        if (mpv != null) mpv.setProperty("mute", muted);
      });
      soundBtn.setVisible(false);
      add(details);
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

    void scheduleTrailer() {
      if (!actions.trailers() || !YtDlp.available() || item.id() == null || !item.id().matches("tt\\d+")) return;
      trailerTimer = new Timer(TRAILER_DELAY_MS, e -> IO.execute(() -> {
        if (trailerStopped) return;
        String url;
        try {
          String yt = MediaCatalog.TRAILERS.get(item.id());
          if (yt == null && !MediaCatalog.META.containsKey(item.id())) {
            // Catalog rows carry no trailer; the full metadata (as the details page loads it) does.
            Cinemeta.Meta meta = Cinemeta.meta(Cinemeta.apiType(item), item.id());
            MediaCatalog.META.putIfAbsent(item.id(), meta);
            yt = MediaCatalog.TRAILERS.get(item.id());
            SwingUtilities.invokeLater(this::repaint); // full genre list
          }
          if (yt == null || trailerStopped) return;
          url = streamUrl(yt);
        } catch (java.io.IOException | RuntimeException ex) {
          return; // no trailer then: the backdrop stays
        }
        SwingUtilities.invokeLater(() -> startTrailer(url));
      }));
      trailerTimer.setRepeats(false);
      trailerTimer.start();
    }

    private void startTrailer(String url) {
      if (trailerStopped || card != this || !isShowing()) return;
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
        stopTrailer();
        return;
      }
      EmbeddedMpv.Listener l = new EmbeddedMpv.Listener() {
        @Override public void onProperty(String name, Object value) {
          if ("time-pos".equals(name) && value instanceof Number n && n.doubleValue() > 0.05) {
            SwingUtilities.invokeLater(() -> {
              if (video != null && !video.isVisible() && !trailerStopped) {
                video.setVisible(true);
                soundBtn.setVisible(true);
                doLayout();
                repaint();
              }
            });
          }
        }
        @Override public void onEvent(String event, java.util.Map<String, Object> message) {}
        @Override public void onExit(int code, boolean requested, String logTail) {
          SwingUtilities.invokeLater(() -> { if (!trailerStopped) stopTrailer(); });
        }
      };
      List<String> opts = List.of("--mute=yes", "--loop-file=inf", "--osd-level=0", "--sub-visibility=no",
          "--ytdl=no", "--audio-display=no", "--msg-level=all=error", "--cache=yes");
      IO.execute(() -> {
        try {
          EmbeddedMpv m = EmbeddedMpv.start(url, wid, item.title() + " trailer", l, opts);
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
      int y = artH + 14 + 20 + (genres().isEmpty() ? 0 : 20) + 6 + synopsisLines.size() * 19 + 12;
      if (apply) {
        int b = 38;
        int x = CARD_W - 16 - b;
        libBtn.setBounds(x, y, b, b);
        x -= 8 + b;
        watchedBtn.setBounds(x, y, b, b);
        if (soundBtn.isVisible()) {
          x -= 8 + b;
          soundBtn.setBounds(x, y, b, b);
        }
        details.setBounds(16, y, x - 16 - 16, b);
      }
      return y + 38 + 16;
    }

    @Override public void doLayout() { layoutButtons(true); }

    private String meta() {
      List<String> parts = new ArrayList<>();
      if (item.type() != null && !item.type().isBlank()) parts.add(item.type());
      if (item.year() > 0) parts.add(String.valueOf(item.year()));
      String r = item.rating();
      if (r != null && !r.isBlank() && !r.equals("0") && !r.equals("0.0")) parts.add("IMDb " + I18n.decimal(r.trim()));
      return String.join("  \u2022  ", parts);
    }

    private String genres() {
      List<String> all = MediaCatalog.GENRES.get(item.id());
      if (all != null && !all.isEmpty()) return String.join("  \u2022  ", I18n.genres(all));
      String gs = item.genre();
      if (gs == null || gs.isBlank()) return "";
      return I18n.genreList(gs, "  \u2022  ");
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
      String genres = genres();
      if (!genres.isEmpty()) {
        y += 20;
        g2.setFont(Theme.font(Font.PLAIN, 13f));
        g2.setColor(Theme.TEXT_DIM);
        g2.drawString(ellipsize(genres, g2.getFontMetrics(), w - 32), 16, y);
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
