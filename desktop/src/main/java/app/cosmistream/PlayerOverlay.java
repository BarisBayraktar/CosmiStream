package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.Properties;

/**
 * Interactive CosmiStream playback screen with:
 * - Highlighted Intro & Credits bands on the scrubbable timeline
 * - Floating glass "Skip Intro" pill (respects PROMPT / AUTO_SKIP / OFF)
 * - Floating "Up Next" episode card with live countdown, Play Next & Cancel
 * - Direct launch button for native mpv playback on GNU/Linux
 */
final class PlayerOverlay extends JPanel {
  private static final int DURATION_SEC = 150;
  private static final int INTRO_START_SEC = 10;
  private static final int INTRO_END_SEC = 38;
  private static final int CREDITS_START_SEC = 132;

  private MediaCatalog.MediaCard media;
  private final Properties prefs;
  private final Runnable onBack;

  private int positionSec = 8;
  private boolean playing = true;
  private boolean introDismissed = false;
  private boolean nextCancelled = false;
  private int nextCountdown = 10;
  private String statusToast = "";

  private final JLabel titleLabel = new JLabel();
  private final JLabel timeLabel = new JLabel();
  private final JLabel toastLabel = new JLabel();
  private final Theme.PillButton playPauseBtn = new Theme.PillButton("Pause", Theme.PillButton.Style.PRIMARY_GOLD).withIcon(Theme.Icon.PAUSE);
  private final Theme.PillButton skipIntroPill = skipPill();
  private final Theme.RoundedPanel upNextCard = new Theme.RoundedPanel(18, new Color(18, 24, 42, 242), new Color(12, 16, 30, 248), Theme.GOLD);
  private final JLabel upNextEpLabel = new JLabel();
  private final JLabel upNextSubLabel = new JLabel();
  private final JProgressBar upNextBar = new JProgressBar(0, 100);
  private final TimelineBar timeline = new TimelineBar();
  private final Timer tickTimer;

  PlayerOverlay(MediaCatalog.MediaCard media, Properties prefs, Runnable onBack) {
    this.media = media;
    this.prefs = prefs;
    this.onBack = onBack;
    setLayout(new BorderLayout());
    setBackground(Color.BLACK);

    buildUi();
    loadEpisode(media);

    tickTimer = new Timer(1000, e -> onTick());
    tickTimer.start();
  }

  void stopTimer() {
    tickTimer.stop();
  }

  private void loadEpisode(MediaCatalog.MediaCard item) {
    this.media = item;
    this.positionSec = 8;
    this.playing = true;
    this.introDismissed = false;
    this.nextCancelled = false;
    this.nextCountdown = configuredCountdown();
    this.statusToast = "";

    String ep = item.episodeCode() != null ? "  ·  " + item.episodeCode() : "";
    titleLabel.setText(item.title() + ep);
    playPauseBtn.setText("Pause");
    playPauseBtn.withIcon(Theme.Icon.PAUSE);
    updateOverlayState();
  }

  private int configuredCountdown() {
    try {
      return Math.max(3, Math.min(30, Integer.parseInt(prefs.getProperty("next.countdown", "10"))));
    } catch (NumberFormatException ex) {
      return 10;
    }
  }

  private static Theme.PillButton skipPill() {
    Theme.PillButton b = new Theme.PillButton("Skip Intro", Theme.PillButton.Style.GLASS).withIcon(Theme.Icon.SKIP_NEXT);
    b.setHorizontalTextPosition(SwingConstants.LEADING);
    return b;
  }

  private void buildUi() {
    // Top translucent chrome bar
    JPanel topBar = new JPanel(new BorderLayout(16, 0));
    topBar.setBackground(Theme.BG);
    topBar.setBorder(new EmptyBorder(16, 24, 14, 24));

    Theme.PillButton backBtn = new Theme.PillButton("Back", Theme.PillButton.Style.SUBTLE).withIcon(Theme.Icon.ARROW_LEFT);
    backBtn.addActionListener(e -> {
      tickTimer.stop();
      stopMpv();
      onBack.run();
    });

    titleLabel.setFont(Theme.font(Font.BOLD, 18f));
    titleLabel.setForeground(Theme.TEXT);

    JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
    left.setOpaque(false);
    left.add(backBtn);
    left.add(titleLabel);

    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    right.setOpaque(false);
    right.add(Theme.badge("HDR10 · mpv gpu-next", Theme.GOLD_DIM, Theme.GOLD_BRIGHT));

    Theme.PillButton mpvBtn = new Theme.PillButton("Launch in mpv", Theme.PillButton.Style.GLASS).withIcon(Theme.Icon.EXTERNAL);
    mpvBtn.setHorizontalTextPosition(SwingConstants.LEADING);
    mpvBtn.addActionListener(e -> launchExternalMpv());
    right.add(mpvBtn);

    topBar.add(left, BorderLayout.WEST);
    topBar.add(right, BorderLayout.EAST);
    add(topBar, BorderLayout.NORTH);

    // Center cinematic video stage with layered overlays
    JPanel stage = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        Color top = media != null ? media.artTop().darker() : new Color(24, 30, 56);
        Color bot = new Color(6, 8, 15);
        g2.setPaint(new RadialGradientPaint(
            w * 0.5f, h * 0.42f, Math.max(w, h) * 0.65f,
            new float[]{0f, 1f}, new Color[]{top, bot}
        ));
        g2.fillRect(0, 0, w, h);
        g2.dispose();
      }
    };
    stage.setOpaque(false);
    stage.setBorder(new EmptyBorder(24, 32, 24, 32));

    // Center artwork caption
    JPanel centerInfo = new JPanel();
    centerInfo.setOpaque(false);
    centerInfo.setLayout(new BoxLayout(centerInfo, BoxLayout.Y_AXIS));
    centerInfo.add(Box.createVerticalGlue());

    JLabel stageHint = new JLabel("COSMISTREAM PLAYER · INTERACTIVE PLAYER PREVIEW");
    stageHint.setFont(Theme.font(Font.BOLD, 11.5f));
    stageHint.setForeground(Theme.GOLD);
    stageHint.setAlignmentX(Component.CENTER_ALIGNMENT);
    centerInfo.add(stageHint);
    centerInfo.add(Box.createVerticalStrut(10));

    toastLabel.setFont(Theme.font(Font.BOLD, 15f));
    toastLabel.setForeground(Theme.TEXT);
    toastLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
    centerInfo.add(toastLabel);
    centerInfo.add(Box.createVerticalStrut(16));

    // Quick jump demo pills so user can test Skip Intro and Up Next instantly
    JPanel jumpRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
    jumpRow.setOpaque(false);
    Theme.PillButton toIntro = new Theme.PillButton("Jump to Intro (0:12)", Theme.PillButton.Style.GLASS);
    toIntro.addActionListener(e -> { introDismissed = false; positionSec = 12; updateOverlayState(); });
    Theme.PillButton toCredits = new Theme.PillButton("Jump to Credits / Up Next (2:12)", Theme.PillButton.Style.GLASS);
    toCredits.addActionListener(e -> { nextCancelled = false; nextCountdown = configuredCountdown(); positionSec = CREDITS_START_SEC; updateOverlayState(); });
    jumpRow.add(toIntro);
    jumpRow.add(toCredits);
    centerInfo.add(jumpRow);
    centerInfo.add(Box.createVerticalGlue());
    stage.add(centerInfo, BorderLayout.CENTER);

    // Bottom-right floating overlays (Skip Intro pill + Up Next card)
    JPanel overlayDock = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    overlayDock.setOpaque(false);

    skipIntroPill.setFont(Theme.font(Font.BOLD, 14f));
    skipIntroPill.setBorder(new EmptyBorder(12, 24, 12, 24));
    skipIntroPill.addActionListener(e -> {
      positionSec = INTRO_END_SEC;
      introDismissed = true;
      statusToast = "Skipped Intro - " + formatTime(INTRO_END_SEC);
      updateOverlayState();
    });

    buildUpNextCard();

    JPanel overlayStack = new JPanel();
    overlayStack.setOpaque(false);
    overlayStack.setLayout(new BoxLayout(overlayStack, BoxLayout.Y_AXIS));
    skipIntroPill.setAlignmentX(Component.RIGHT_ALIGNMENT);
    upNextCard.setAlignmentX(Component.RIGHT_ALIGNMENT);
    overlayStack.add(skipIntroPill);
    overlayStack.add(Box.createVerticalStrut(10));
    overlayStack.add(upNextCard);
    overlayDock.add(overlayStack);

    stage.add(overlayDock, BorderLayout.SOUTH);
    add(stage, BorderLayout.CENTER);

    // Bottom player controls & scrubbable timeline
    JPanel controls = new JPanel(new BorderLayout(0, 10));
    controls.setBackground(new Color(10, 13, 22));
    controls.setBorder(new EmptyBorder(14, 28, 20, 28));

    controls.add(timeline, BorderLayout.NORTH);

    JPanel bar = new JPanel(new BorderLayout());
    bar.setOpaque(false);

    JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    leftBtns.setOpaque(false);
    playPauseBtn.addActionListener(e -> {
      playing = !playing;
      playPauseBtn.setText(playing ? "Pause" : "Play");
      playPauseBtn.withIcon(playing ? Theme.Icon.PAUSE : Theme.Icon.PLAY);
    });
    Theme.PillButton back10 = new Theme.PillButton("10s", Theme.PillButton.Style.SUBTLE).withIcon(Theme.Icon.REPLAY);
    back10.addActionListener(e -> { positionSec = Math.max(0, positionSec - 10); updateOverlayState(); });
    Theme.PillButton fwd10 = new Theme.PillButton("10s", Theme.PillButton.Style.SUBTLE).withIcon(Theme.Icon.FORWARD);
    fwd10.setHorizontalTextPosition(SwingConstants.LEADING);
    fwd10.addActionListener(e -> { positionSec = Math.min(DURATION_SEC, positionSec + 10); updateOverlayState(); });
    leftBtns.add(playPauseBtn);
    leftBtns.add(back10);
    leftBtns.add(fwd10);

    timeLabel.setFont(Theme.font(Font.BOLD, 13f));
    timeLabel.setForeground(Theme.TEXT_MUTED);

    bar.add(leftBtns, BorderLayout.WEST);
    bar.add(timeLabel, BorderLayout.EAST);
    controls.add(bar, BorderLayout.SOUTH);
    add(controls, BorderLayout.SOUTH);
  }

  private void buildUpNextCard() {
    upNextCard.setLayout(new BorderLayout(12, 10));
    upNextCard.setBorder(new EmptyBorder(16, 18, 16, 18));
    upNextCard.setPreferredSize(new Dimension(340, 148));
    upNextCard.setMaximumSize(new Dimension(340, 148));

    JLabel tag = new JLabel("UP NEXT");
    tag.setFont(Theme.font(Font.BOLD, 11f));
    tag.setForeground(Theme.GOLD);

    upNextEpLabel.setFont(Theme.font(Font.BOLD, 15f));
    upNextEpLabel.setForeground(Theme.TEXT);
    upNextSubLabel.setFont(Theme.font(Font.PLAIN, 12.5f));
    upNextSubLabel.setForeground(Theme.TEXT_MUTED);

    JPanel textCol = new JPanel();
    textCol.setOpaque(false);
    textCol.setLayout(new BoxLayout(textCol, BoxLayout.Y_AXIS));
    textCol.add(tag);
    textCol.add(Box.createVerticalStrut(4));
    textCol.add(upNextEpLabel);
    textCol.add(Box.createVerticalStrut(2));
    textCol.add(upNextSubLabel);

    upNextBar.setPreferredSize(new Dimension(300, 5));
    upNextBar.setBorderPainted(false);
    upNextBar.setBackground(Theme.SURFACE_ALT);
    upNextBar.setForeground(Theme.GOLD);

    JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    btnRow.setOpaque(false);
    Theme.PillButton cancelBtn = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE);
    cancelBtn.setBorder(new EmptyBorder(7, 14, 7, 14));
    cancelBtn.addActionListener(e -> {
      nextCancelled = true;
      statusToast = "Auto-play cancelled";
      updateOverlayState();
    });
    Theme.PillButton nextBtn = new Theme.PillButton("Play Next", Theme.PillButton.Style.PRIMARY_GOLD).withIcon(Theme.Icon.PLAY);
    nextBtn.setBorder(new EmptyBorder(7, 16, 7, 16));
    nextBtn.addActionListener(e -> advanceToNextEpisode());
    btnRow.add(cancelBtn);
    btnRow.add(nextBtn);

    JPanel bottom = new JPanel(new BorderLayout(0, 10));
    bottom.setOpaque(false);
    bottom.add(upNextBar, BorderLayout.NORTH);
    bottom.add(btnRow, BorderLayout.SOUTH);

    upNextCard.add(textCol, BorderLayout.CENTER);
    upNextCard.add(bottom, BorderLayout.SOUTH);
  }

  private void onTick() {
    if (!playing) return;
    if (positionSec < DURATION_SEC) {
      positionSec++;
    }
    boolean hasNext = media.nextEpisodeCode() != null;
    boolean autoPlay = Boolean.parseBoolean(prefs.getProperty("next.autoplay", "true"));
    if (hasNext && !nextCancelled && positionSec >= CREDITS_START_SEC && autoPlay) {
      nextCountdown--;
      if (nextCountdown <= 0) {
        advanceToNextEpisode();
        return;
      }
    }
    updateOverlayState();
  }

  private void advanceToNextEpisode() {
    if (media.nextEpisodeCode() == null) return;
    MediaCatalog.MediaCard nextCard = new MediaCatalog.MediaCard(
        media.id(),
        media.title(),
        media.type(),
        media.year(),
        media.rating(),
        media.quality(),
        media.genre(),
        media.duration(),
        media.synopsis(),
        media.nextEpisodeCode(),
        null,
        null,
        0.0,
        media.artTop().brighter(),
        media.artBottom(),
        media.sampleStreamUrl()
    );
    loadEpisode(nextCard);
    // Keep the real player in step with the overlay (otherwise mpv keeps playing the previous episode).
    launchExternalMpv();
    statusToast = "Now playing " + nextCard.title() + " · " + nextCard.episodeCode();
    updateOverlayState();
  }

  private void updateOverlayState() {
    String introMode = prefs.getProperty("skip.intro", "PROMPT");
    boolean inIntro = positionSec >= INTRO_START_SEC && positionSec < INTRO_END_SEC;
    if (inIntro && !introDismissed && "AUTO_SKIP".equals(introMode)) {
      positionSec = INTRO_END_SEC;
      introDismissed = true;
      statusToast = "Auto-skipped Intro - " + formatTime(INTRO_END_SEC);
      inIntro = false;
    }

    boolean showSkip = inIntro && !introDismissed && "PROMPT".equals(introMode);
    skipIntroPill.setVisible(showSkip);

    boolean hasNext = media.nextEpisodeCode() != null;
    boolean showUpNext = hasNext && !nextCancelled && positionSec >= CREDITS_START_SEC;
    upNextCard.setVisible(showUpNext);
    if (showUpNext) {
      boolean autoPlay = Boolean.parseBoolean(prefs.getProperty("next.autoplay", "true"));
      upNextEpLabel.setText(media.nextEpisodeCode() + " · " + media.nextEpisodeTitle());
      upNextSubLabel.setText(autoPlay ? ("Playing in " + Math.max(1, nextCountdown) + "s") : "Ready when you are");
      int total = configuredCountdown();
      int pct = autoPlay ? Math.max(0, Math.min(100, (int) ((total - nextCountdown) * 100.0 / total))) : 0;
      upNextBar.setValue(pct);
      upNextBar.setVisible(autoPlay);
    }

    timeLabel.setText(formatTime(positionSec) + "  /  " + formatTime(DURATION_SEC));
    toastLabel.setText(statusToast.isEmpty() ? media.synopsis() : statusToast);
    timeline.repaint();
    revalidate();
    repaint();
  }

  private void launchExternalMpv() {
    String url = media.sampleStreamUrl();
    launchMpv(this, media.title(), url, msg -> {
      statusToast = msg;
      updateOverlayState();
    });
  }

  /**
   * Plays {@code url} in an external mpv window. Reports status through {@code status} (on the EDT)
   * and shows an error dialog when mpv is missing or exits with an error (e.g. the stream failed).
   */
  /** The single mpv instance CosmiStream controls; a new launch replaces it. Guarded by PlayerOverlay.class. */
  private static Process currentMpv;
  private static boolean shutdownHookInstalled;

  /** Stops the mpv instance started by {@link #launchMpv}, if any. */
  static synchronized void stopMpv() {
    Process p = currentMpv;
    currentMpv = null;
    if (p != null && p.isAlive()) {
      p.destroy();
      Thread reaper = new Thread(() -> {
        try {
          if (!p.waitFor(1500, java.util.concurrent.TimeUnit.MILLISECONDS)) p.destroyForcibly();
        } catch (InterruptedException ex) {
          p.destroyForcibly();
        }
      }, "cosmistream-mpv-stop");
      reaper.setDaemon(true);
      reaper.start();
    }
  }

  private static synchronized boolean isCurrent(Process p) { return currentMpv == p; }

  private static synchronized void setCurrent(Process p) {
    currentMpv = p;
    if (!shutdownHookInstalled) {
      shutdownHookInstalled = true;
      Runtime.getRuntime().addShutdownHook(new Thread(() -> {
        Process cur;
        synchronized (PlayerOverlay.class) { cur = currentMpv; }
        if (cur != null) cur.destroyForcibly();
      }, "cosmistream-mpv-exit"));
    }
  }

  static void launchMpv(Component parent, String title, String url, java.util.function.Consumer<String> status) {
    launchMpv(parent, title, url, status, null);
  }

  /**
   * As above; {@code onExit} (may be null) runs exactly once, off the EDT, when this playback ends for any
   * reason: mpv exits, is stopped/replaced from the app, or could not be started at all.
   */
  static void launchMpv(Component parent, String title, String url, java.util.function.Consumer<String> status,
                        Runnable onExit) {
    Runnable exitHook = () -> {
      if (onExit != null) {
        try { onExit.run(); } catch (RuntimeException ex) { ex.printStackTrace(); }
      }
    };
    java.util.function.Consumer<String> report = msg -> SwingUtilities.invokeLater(() -> { if (status != null) status.accept(msg); });
    if (url == null || url.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) {
      report.accept("No playable stream URL for " + title + ".");
      SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(parent,
          "There is no playable stream URL for \"" + title + "\".", "CosmiStream", JOptionPane.WARNING_MESSAGE));
      exitHook.run();
      return;
    }
    stopMpv(); // one player at a time: never leave an older mpv playing alongside
    Process proc;
    try {
      ProcessBuilder pb = new ProcessBuilder("mpv", "--force-window=immediate", "--hwdec=auto-safe",
          "--title=" + title + " - CosmiStream", "--", url);
      pb.redirectErrorStream(true);
      proc = pb.start();
    } catch (IOException ex) {
      report.accept("mpv is not installed.");
      SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(parent,
          "CosmiStream plays streams with mpv, but mpv was not found in PATH.\n\n"
              + "Install it with your package manager (e.g. \"sudo apt install mpv\", \"sudo dnf install mpv\",\n"
              + "\"sudo pacman -S mpv\") or Flatpak (io.mpv.Mpv), then try again.\n\nStream URL:\n" + url,
          "mpv not found", JOptionPane.ERROR_MESSAGE));
      exitHook.run();
      return;
    }
    setCurrent(proc);
    report.accept("Opening " + title + " in mpv...");
    Process p = proc;
    Thread watcher = new Thread(() -> {
      java.util.ArrayDeque<String> tail = new java.util.ArrayDeque<>();
      try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) {
        String line;
        while ((line = r.readLine()) != null) {
          if (tail.size() >= 12) tail.removeFirst();
          tail.addLast(line);
        }
        int code = p.waitFor();
        boolean stoppedByUs = !isCurrent(p);
        synchronized (PlayerOverlay.class) { if (currentMpv == p) currentMpv = null; }
        if (stoppedByUs) return; // replaced or stopped from the app: not a playback failure
        if (code != 0) {
          String log = String.join("\n", tail);
          report.accept("Playback failed (mpv exit code " + code + ").");
          SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(parent,
              "The stream could not be played (mpv exit code " + code + ").\n\n" + url
                  + (log.isBlank() ? "" : "\n\nmpv said:\n" + log),
              "Playback failed", JOptionPane.ERROR_MESSAGE));
        } else {
          report.accept("Playback finished.");
        }
      } catch (Exception ignored) {
      } finally {
        exitHook.run();
      }
    }, "cosmistream-mpv-watch");
    watcher.setDaemon(true);
    watcher.start();
  }


  private static String formatTime(int sec) {
    return String.format("%d:%02d", sec / 60, sec % 60);
  }

  private final class TimelineBar extends JComponent {
    TimelineBar() {
      setPreferredSize(new Dimension(600, 20));
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      MouseAdapter ma = new MouseAdapter() {
        @Override public void mousePressed(MouseEvent e) { seekFromX(e.getX()); }
        @Override public void mouseDragged(MouseEvent e) { seekFromX(e.getX()); }
      };
      addMouseListener(ma);
      addMouseMotionListener(ma);
    }

    private void seekFromX(int x) {
      int w = Math.max(1, getWidth());
      double ratio = Math.max(0.0, Math.min(1.0, (double) x / w));
      positionSec = (int) Math.round(ratio * DURATION_SEC);
      if (positionSec < INTRO_START_SEC) introDismissed = false;
      if (positionSec < CREDITS_START_SEC) {
        nextCancelled = false;
        nextCountdown = configuredCountdown();
      }
      updateOverlayState();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      int w = getWidth();
      int y = getHeight() / 2 - 3;
      int h = 6;

      // Track
      g2.setColor(Theme.SURFACE_ALT);
      g2.fillRoundRect(0, y, w, h, h, h);

      // Intro band (gold)
      int ix1 = (int) (w * (INTRO_START_SEC / (double) DURATION_SEC));
      int ix2 = (int) (w * (INTRO_END_SEC / (double) DURATION_SEC));
      g2.setColor(new Color(212, 163, 83, 145));
      g2.fillRoundRect(ix1, y, Math.max(4, ix2 - ix1), h, h, h);

      // Credits band (indigo)
      int cx1 = (int) (w * (CREDITS_START_SEC / (double) DURATION_SEC));
      g2.setColor(new Color(96, 146, 255, 145));
      g2.fillRoundRect(cx1, y, w - cx1, h, h, h);

      // Played progress
      int px = (int) (w * (positionSec / (double) DURATION_SEC));
      g2.setColor(Theme.GOLD);
      g2.fillRoundRect(0, y, px, h, h, h);

      // Scrubber thumb
      g2.setColor(Theme.TEXT);
      g2.fillOval(Math.max(0, Math.min(w - 14, px - 7)), y - 4, 14, 14);
      g2.dispose();
    }
  }
}
