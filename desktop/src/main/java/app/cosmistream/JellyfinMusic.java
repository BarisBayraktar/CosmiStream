package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * Jellyfin music queue played by an audio-only mpv (no window, no video), with a now-playing bar for the main
 * window: cover, title / artist, previous / play-pause / next, a seek bar and the queue position. Auth headers go
 * to mpv over IPC ({@code http-header-fields}), never on its command line. EDT-confined except the mpv start.
 */
final class JellyfinMusic {
  private final Supplier<JellyfinClient> client;
  private final Executor io;
  private final Runnable onError;

  private final List<JellyfinClient.Item> queue = new ArrayList<>();
  private int index = -1;
  private volatile EmbeddedMpv mpv;
  private boolean starting;
  private double pos = Double.NaN;
  private double duration = Double.NaN;
  private boolean paused;
  private boolean loaded;
  private String status;
  private long reportedItemStart;

  private final JPanel bar = new JPanel(new BorderLayout(18, 0));
  private final JLabel titleLbl = new JLabel(" ");
  { titleLbl.putClientProperty(UiTranslator.SKIP, Boolean.TRUE); } // a title, never translated
  private final JLabel artistLbl = new JLabel(" ");
  private final JLabel timeLbl = new JLabel("0:00 / 0:00");
  private final JLabel queueLbl = new JLabel(" ");
  private final Theme.CircleIconButton playBtn = new Theme.CircleIconButton(Theme.Icon.PAUSE, "Play / pause", 42);
  private final Cover cover = new Cover();
  private final Seek seek = new Seek();
  private final Timer uiTimer = new Timer(500, e -> refresh());

  JellyfinMusic(Supplier<JellyfinClient> client, Executor io, Runnable onError) {
    this.client = client;
    this.io = io;
    this.onError = onError;
    buildBar();
    Runtime.getRuntime().addShutdownHook(new Thread(() -> {
      EmbeddedMpv m = mpv;
      if (m != null) m.killNow();
    }, "cosmistream-music-exit"));
  }

  /** The now-playing bar (hidden while nothing is queued); the shell docks it at the bottom. */
  JComponent bar() {
    applyTheme(); // the palette may have changed since the last shell build
    return bar;
  }

  private void applyTheme() {
    bar.setBackground(Theme.SURFACE);
    bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
        Theme.pad(10, 18, 10, 18)));
    titleLbl.setForeground(Theme.TEXT);
    artistLbl.setForeground(Theme.TEXT_MUTED);
    timeLbl.setForeground(Theme.TEXT_MUTED);
    queueLbl.setForeground(Theme.TEXT_DIM);
  }

  boolean isActive() { return index >= 0; }

  List<JellyfinClient.Item> queue() { return List.copyOf(queue); }

  int index() { return index; }

  /** Replaces the queue with {@code tracks} and plays {@code start}. */
  void playQueue(List<JellyfinClient.Item> tracks, int start) {
    if (tracks.isEmpty()) return;
    reportStopped();
    queue.clear();
    queue.addAll(tracks);
    index = Math.max(0, Math.min(start, tracks.size() - 1));
    bar.setVisible(true);
    bar.revalidate();
    playCurrent();
  }

  /** Stops playback and hides the bar. */
  void stop() {
    reportStopped();
    queue.clear();
    index = -1;
    uiTimer.stop();
    EmbeddedMpv m = mpv;
    mpv = null;
    if (m != null) m.close();
    loaded = false;
    bar.setVisible(false);
    Container p = bar.getParent();
    if (p != null) {
      p.revalidate();
      p.repaint();
    }
  }

  void next() {
    if (index < 0) return;
    if (index + 1 >= queue.size()) {
      stop();
      return;
    }
    reportStopped();
    index++;
    playCurrent();
  }

  void previous() {
    if (index < 0) return;
    if (!Double.isNaN(pos) && pos > 4 && mpv != null) {
      mpv.command("seek", 0, "absolute");
      return;
    }
    reportStopped();
    index = Math.max(0, index - 1);
    playCurrent();
  }

  void togglePause() {
    if (mpv != null) mpv.setProperty("pause", !paused);
  }

  private JellyfinClient.Item current() { return index >= 0 && index < queue.size() ? queue.get(index) : null; }

  private void playCurrent() {
    JellyfinClient.Item it = current();
    JellyfinClient c = client.get();
    if (it == null || c == null || c.session() == null) {
      stop();
      return;
    }
    pos = Double.NaN;
    duration = it.runTimeTicks > 0 ? it.runTimeTicks / (double) JellyfinClient.TICKS_PER_SECOND : Double.NaN;
    loaded = false;
    status = "Loading…";
    refresh();
    String url;
    Map<String, String> props;
    try {
      url = c.audioUrl(it.id);
      props = Map.of("http-header-fields", c.mpvHeaderFields());
    } catch (JellyfinClient.JellyfinException e) {
      status = e.getMessage();
      refresh();
      return;
    }
    uiTimer.start();
    if (mpv != null && mpv.isAlive()) {
      for (Map.Entry<String, String> e : props.entrySet()) mpv.setPropertyString(e.getKey(), e.getValue());
      mpv.setProperty("pause", false);
      mpv.command("loadfile", url, "replace");
      return;
    }
    if (starting) return; // the starting mpv loads the current item once it is up
    starting = true;
    List<String> opts = List.of("--vid=no", "--force-window=no", "--idle=yes", "--keep-open=no", "--audio-display=no",
        "--ytdl=no", "--msg-level=all=error");
    Thread t = new Thread(() -> {
      EmbeddedMpv m = null;
      String err = null;
      Listener l = new Listener();
      try {
        m = EmbeddedMpv.start(url, null, "Music", l, opts, props);
      } catch (IOException | RuntimeException mpvEx) {
        try {
          m = EmbeddedMpv.startVlc(url, "Music", l, true, props);
        } catch (IOException | RuntimeException vlcEx) {
          if (mpvEx instanceof EmbeddedMpv.MpvMissingException) {
            err = "Neither mpv nor vlc is installed (required for music playback)";
          } else {
            err = "Couldn't start mpv (" + mpvEx.getMessage() + ") or VLC fallback (" + vlcEx.getMessage() + ")";
          }
        }
      }
      EmbeddedMpv started = m;
      String error = err;
      SwingUtilities.invokeLater(() -> {
        starting = false;
        if (started == null) {
          status = error;
          refresh();
          if (onError != null) onError.run();
          return;
        }
        if (index < 0) {
          started.close();
          return;
        }
        mpv = started;
        l.owner = started;
        JellyfinClient.Item now = current();
        if (now != it) playCurrent(); // the user skipped while mpv was starting
      });
    }, "cosmistream-music-start");
    t.setDaemon(true);
    t.start();
  }

  private void reportStart() {
    JellyfinClient.Item it = current();
    JellyfinClient c = client.get();
    if (it == null || c == null) return;
    reportedItemStart = System.currentTimeMillis();
    JellyfinPlayback.REPORTS.execute(() -> {
      try {
        c.reportStart(it.id, it.id, null, 0, false, "DirectPlay");
      } catch (JellyfinClient.JellyfinException e) {
        System.err.println("Jellyfin: report failed: " + e.getMessage());
      }
    });
  }

  private void reportStopped() {
    JellyfinClient.Item it = current();
    JellyfinClient c = client.get();
    if (it == null || c == null || reportedItemStart == 0) return;
    reportedItemStart = 0;
    long ms = Double.isNaN(pos) ? 0 : (long) (pos * 1000);
    JellyfinPlayback.REPORTS.execute(() -> {
      try {
        c.reportStopped(it.id, it.id, null, ms);
      } catch (JellyfinClient.JellyfinException e) {
        System.err.println("Jellyfin: report failed: " + e.getMessage());
      }
    });
  }

  /** IPC → EDT; ignores a stale mpv instance. */
  private final class Listener implements EmbeddedMpv.Listener {
    volatile EmbeddedMpv owner;

    private boolean stale() { return owner != null && owner != mpv; }

    @Override public void onProperty(String name, Object value) {
      SwingUtilities.invokeLater(() -> {
        if (stale()) return;
        switch (name) {
          case "time-pos" -> pos = MpvTracks.dbl(value);
          case "duration" -> { double d = MpvTracks.dbl(value); if (d > 0) duration = d; }
          case "pause" -> { paused = Boolean.TRUE.equals(value); refresh(); }
          default -> { }
        }
      });
    }

    @Override public void onEvent(String event, Map<String, Object> message) {
      String reason = Json.str(message, "reason");
      SwingUtilities.invokeLater(() -> {
        if (stale() || index < 0) return;
        if ("file-loaded".equals(event)) {
          loaded = true;
          status = null;
          reportStart();
          refresh();
        } else if ("end-file".equals(event)) {
          if ("eof".equals(reason)) {
            next();
          } else if ("error".equals(reason)) {
            JellyfinClient.Item it = current();
            System.err.println("Jellyfin: couldn't play a track: " + Json.str(message, "file_error"));
            status = "Couldn't play " + (it != null ? it.name : "this track");
            refresh();
            if (index + 1 < queue.size()) next();
          }
        }
      });
    }

    @Override public void onExit(int code, boolean requested, String logTail) {
      SwingUtilities.invokeLater(() -> {
        if (stale() || requested) return;
        mpv = null;
        stop();
      });
    }
  }

  // ---------------------------------------------------------------------------------------------------------
  // UI
  // ---------------------------------------------------------------------------------------------------------

  private void buildBar() {
    bar.setBackground(Theme.SURFACE);
    bar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
        Theme.pad(10, 18, 10, 18)));
    bar.setVisible(false);

    JPanel left = new JPanel(new BorderLayout(12, 0));
    left.setOpaque(false);
    cover.setPreferredSize(Theme.dim(52, 52));
    left.add(cover, BorderLayout.WEST);
    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    titleLbl.setFont(Theme.font(Font.BOLD, 14.5f));
    titleLbl.setForeground(Theme.TEXT);
    artistLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    artistLbl.setForeground(Theme.TEXT_MUTED);
    text.add(Box.createVerticalGlue());
    text.add(titleLbl);
    text.add(Box.createVerticalStrut(3));
    text.add(artistLbl);
    text.add(Box.createVerticalGlue());
    left.add(text, BorderLayout.CENTER);
    left.setPreferredSize(Theme.dim(300, 52));

    Theme.CircleIconButton prev = new Theme.CircleIconButton(Theme.Icon.CHEVRON_LEFT, "Previous", 36);
    prev.addActionListener(e -> previous());
    Theme.CircleIconButton nxt = new Theme.CircleIconButton(Theme.Icon.SKIP_NEXT, "Next", 36);
    nxt.addActionListener(e -> next());
    playBtn.setActive(true);
    playBtn.addActionListener(e -> togglePause());
    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 0));
    buttons.setOpaque(false);
    buttons.add(prev);
    buttons.add(playBtn);
    buttons.add(nxt);
    timeLbl.setFont(Theme.font(Font.BOLD, 12f));
    timeLbl.setForeground(Theme.TEXT_MUTED);
    JPanel seekRow = new JPanel(new BorderLayout(10, 0));
    seekRow.setOpaque(false);
    seek.setPreferredSize(Theme.dim(360, 16));
    seekRow.add(seek, BorderLayout.CENTER);
    seekRow.add(timeLbl, BorderLayout.EAST);
    JPanel center = new JPanel();
    center.setOpaque(false);
    center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));
    center.add(buttons);
    center.add(Box.createVerticalStrut(4));
    center.add(seekRow);

    queueLbl.setFont(Theme.font(Font.PLAIN, 12f));
    queueLbl.setForeground(Theme.TEXT_DIM);
    Theme.CircleIconButton close = new Theme.CircleIconButton(Theme.Icon.CLOSE, "Stop music", 32);
    close.addActionListener(e -> stop());
    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
    right.setOpaque(false);
    right.add(queueLbl);
    right.add(close);
    JPanel rightWrap = new JPanel(new GridBagLayout());
    rightWrap.setOpaque(false);
    rightWrap.add(right);
    rightWrap.setPreferredSize(Theme.dim(160, 52));

    bar.add(left, BorderLayout.WEST);
    bar.add(center, BorderLayout.CENTER);
    bar.add(rightWrap, BorderLayout.EAST);
  }

  private void refresh() {
    JellyfinClient.Item it = current();
    if (it == null) return;
    titleLbl.setText(Theme.plain(it.name));
    String artist = it.albumArtist != null ? it.albumArtist : !it.artists.isEmpty() ? String.join(", ", it.artists) : "";
    String sub = status != null ? status : (artist + (it.album != null ? (artist.isEmpty() ? "" : "  ·  ") + it.album : ""));
    artistLbl.setText(sub.isEmpty() ? " " : Theme.plain(sub));
    timeLbl.setText(PlayerOverlay.fmt(pos) + " / " + PlayerOverlay.fmt(duration));
    queueLbl.setText((index + 1) + " / " + queue.size());
    playBtn.setKind(paused ? Theme.Icon.PLAY : Theme.Icon.PAUSE);
    seek.repaint();
    cover.repaint();
  }

  private final class Cover extends JComponent {
    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      g2.clip(new RoundRectangle2D.Float(0, 0, w, h, 10, 10));
      JellyfinClient.Item it = current();
      JellyfinClient c = client.get();
      BufferedImage img = it == null || c == null ? null : Artwork.get(c.posterUrl(it, 200));
      if (img != null) {
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(img, 0, 0, w, h, null);
      } else {
        g2.setColor(Theme.SURFACE_ALT);
        g2.fillRect(0, 0, w, h);
        Theme.drawIcon(g2, Theme.Icon.PLAY_CIRCLE, w / 2.0 - 11, h / 2.0 - 11, 22, Theme.TEXT_MUTED);
      }
      g2.dispose();
    }
  }

  private final class Seek extends JComponent {
    Seek() {
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      MouseAdapter ma = new MouseAdapter() {
        @Override public void mousePressed(MouseEvent e) { seekAt(e.getX()); }
        @Override public void mouseDragged(MouseEvent e) { seekAt(e.getX()); }
      };
      addMouseListener(ma);
      addMouseMotionListener(ma);
    }

    private void seekAt(int x) {
      if (mpv == null || !(duration > 0) || !loaded) return;
      double r = Math.max(0, Math.min(1, x / (double) Math.max(1, getWidth())));
      pos = r * duration;
      mpv.command("seek", pos, "absolute");
      refresh();
    }

    @Override protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int y = getHeight() / 2 - 2;
      g2.setColor(Theme.alpha(Theme.TEXT, 34));
      g2.fill(new RoundRectangle2D.Float(0, y, w, 4, 4, 4));
      if (duration > 0 && !Double.isNaN(pos)) {
        float played = (float) Math.max(0, Math.min(1, pos / duration)) * w;
        g2.setColor(Theme.GOLD);
        g2.fill(new RoundRectangle2D.Float(0, y, played, 4, 4, 4));
        g2.fillOval(Math.round(played) - 5, y - 3, 10, 10);
      }
      g2.dispose();
    }
  }
}
