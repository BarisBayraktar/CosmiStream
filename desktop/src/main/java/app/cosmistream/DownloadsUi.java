package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Swing views for downloads and local files: the Downloads page (rail entry), the Home "Local files" row, and the
 * Library "Downloaded" grid. Rows paint their progress from the live {@link Downloads.Item} fields on a timer;
 * structural / state changes rebuild the views through the manager's listener.
 */
final class DownloadsUi {
  private final CosmiStream app;
  private final Downloads downloads;
  private final LocalMedia local;
  private String filter = "All";
  /** Rows of the Downloads page that is currently built (repainted by the timer). */
  private final List<JComponent> liveRows = new ArrayList<>();
  private final Timer ticker;

  DownloadsUi(CosmiStream app, Downloads downloads, LocalMedia local) {
    this.app = app;
    this.downloads = downloads;
    this.local = local;
    ticker = new Timer(500, e -> {
      for (JComponent r : liveRows) if (r.isShowing()) r.repaint();
    });
    ticker.start();
  }

  // =========================================================================================================
  // Downloads page
  // =========================================================================================================

  JComponent page() {
    liveRows.clear();
    JPanel root = app.pageRoot();
    List<Downloads.Item> all = downloads.items();
    int active = 0;
    int finished = 0;
    int paused = 0;
    int failed = 0;
    for (Downloads.Item it : all) {
      switch (it.state) {
        case COMPLETED -> finished++;
        case PAUSED -> paused++;
        case FAILED -> failed++;
        default -> active++;
      }
    }
    List<String> counts = new ArrayList<>();
    if (active > 0) counts.add(active + " downloading");
    if (paused > 0) counts.add(paused + " paused");
    if (failed > 0) counts.add(failed + " failed");
    counts.add(finished + " finished");

    JPanel north = new JPanel();
    north.setOpaque(false);
    north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));
    JPanel head = new JPanel(new BorderLayout(20, 0));
    head.setOpaque(false);
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    String folder = app.downloadFolder().toString();
    String home = System.getProperty("user.home");
    if (folder.startsWith(home + "/")) folder = "~" + folder.substring(home.length());
    head.add(app.pageTitle("Downloads", String.join("  \u00B7  ", counts) + "  \u00B7  Saved to " + folder),
        BorderLayout.CENTER);
    JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    actions.setOpaque(false);
    Theme.PillButton openFile = new Theme.PillButton("Open file\u2026", Theme.PillButton.Style.GLASS).compact().withIcon(Theme.Icon.FILE_VIDEO);
    openFile.setToolTipText("Play a video file from this computer (Ctrl+O)");
    openFile.addActionListener(e -> app.openFileChooser());
    Theme.PillButton openDir = new Theme.PillButton("Open folder", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.FOLDER);
    openDir.addActionListener(e -> openFolder(app.downloadFolder()));
    Theme.PillButton settings = new Theme.PillButton("Settings", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.GEAR);
    settings.setToolTipText("Download folder and seeding");
    settings.addActionListener(e -> app.openDownloadSettings());
    actions.add(openFile);
    actions.add(openDir);
    actions.add(settings);
    JPanel actionsWrap = new JPanel(new GridBagLayout());
    actionsWrap.setOpaque(false);
    actionsWrap.add(actions);
    head.add(actionsWrap, BorderLayout.EAST);
    head.setMaximumSize(new Dimension(Integer.MAX_VALUE, head.getPreferredSize().height));
    north.add(head);
    north.add(Box.createVerticalStrut(18));
    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    bar.setOpaque(false);
    bar.setAlignmentX(Component.LEFT_ALIGNMENT);
    bar.add(app.segmented(new String[]{"All", "Active", "Finished"}, filter, v -> {
      filter = v;
      app.refreshDownloadsPage();
    }));
    bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, bar.getPreferredSize().height));
    north.add(bar);
    root.add(north, BorderLayout.NORTH);

    Theme.ScrollColumn list = new Theme.ScrollColumn();
    list.setBorder(Theme.pad(0, 0, 40, 6));
    List<JComponent> rows = new ArrayList<>();
    for (Downloads.Item it : all) {
      boolean done = it.state == Downloads.State.COMPLETED;
      if ("Active".equals(filter) && done) continue;
      if ("Finished".equals(filter) && !done) continue;
      JComponent row = downloadRow(it, rows);
      rows.add(row);
      list.add(row);
      list.add(Box.createVerticalStrut(10));
    }
    if (rows.isEmpty()) {
      list.add(emptyState(all.isEmpty()));
    }
    liveRows.addAll(rows);
    root.add(Theme.modernScroll(list, false), BorderLayout.CENTER);
    return root;
  }

  private JComponent emptyState(boolean nothingAtAll) {
    JPanel p = new JPanel();
    p.setOpaque(false);
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    p.setBorder(Theme.pad(60, 0, 0, 0));
    JComponent tile = Theme.iconTile(Theme.Icon.DOWNLOAD, 72, Theme.GOLD);
    tile.setAlignmentX(Component.CENTER_ALIGNMENT);
    p.add(tile);
    p.add(Box.createVerticalStrut(18));
    JLabel t = new JLabel(nothingAtAll ? "Nothing downloaded yet" : "No downloads here");
    t.setFont(Theme.font(Font.BOLD, 20f));
    t.setForeground(Theme.TEXT);
    t.setAlignmentX(Component.CENTER_ALIGNMENT);
    p.add(t);
    p.add(Box.createVerticalStrut(8));
    JLabel s = new JLabel(nothingAtAll
        ? "Use the download button next to a stream on a title's page, or on a Jellyfin movie or episode."
        : "Switch the filter to see the others.");
    s.setFont(Theme.font(Font.PLAIN, 14f));
    s.setForeground(Theme.TEXT_MUTED);
    s.setAlignmentX(Component.CENTER_ALIGNMENT);
    p.add(s);
    return p;
  }

  /** One download: artwork, title, source, progress bar + live status, and the actions for its state. */
  private JComponent downloadRow(Downloads.Item it, List<JComponent> siblings) {
    Downloads.State state = it.state;
    boolean done = state == Downloads.State.COMPLETED;
    Color base = Theme.SURFACE;
    Theme.RoundedPanel row = new Theme.RoundedPanel(20, base) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    row.setLayout(new BorderLayout(18, 0));
    row.setBorder(Theme.pad(14, 14, 14, 16));
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setFocusable(true);

    JComponent thumb = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.clip(new RoundRectangle2D.Float(0, 0, w, h, 14, 14));
        paintThumb(g2, it.mediaId, it.state == Downloads.State.COMPLETED && it.path != null ? it.path
            : it.fileName != null ? it.fileName : it.title, w, h);
        g2.dispose();
      }
    };
    thumb.setPreferredSize(Theme.dim(150, 84));
    JPanel thumbWrap = new JPanel(new GridBagLayout());
    thumbWrap.setOpaque(false);
    thumbWrap.add(thumb);
    row.add(thumbWrap, BorderLayout.WEST);

    JComponent info = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        Downloads.State st = it.state;
        g2.setFont(Theme.font(Font.BOLD, 16f));
        FontMetrics tf = g2.getFontMetrics();
        String title = (it.title != null ? it.title : "Download") + (it.episode != null ? "  \u00B7  " + it.episode : "");
        g2.setColor(Theme.TEXT);
        int y = 4 + tf.getAscent();
        g2.drawString(CosmiStream.ellipsize(title, tf, w - 4), 0, y);
        g2.setFont(Theme.font(Font.PLAIN, 13f));
        FontMetrics mf = g2.getFontMetrics();
        List<String> meta = new ArrayList<>();
        if (it.source != null && !it.source.isBlank()) meta.add(it.source.replace('\n', ' '));
        if (it.fileName != null) meta.add(it.fileName);
        y += 6 + mf.getAscent();
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(CosmiStream.ellipsize(meta.isEmpty() ? (it.isTorrent() ? "BitTorrent" : "HTTP") : String.join("  \u00B7  ", meta), mf, w - 4), 0, y);

        // progress bar
        y += 12;
        int bh = 6;
        g2.setColor(Theme.alpha(Theme.TEXT, Theme.isLight() ? 26 : 30));
        g2.fillRoundRect(0, y, w, bh, bh, bh);
        double p = st == Downloads.State.COMPLETED ? 1 : it.progress();
        Color fill = switch (st) {
          case COMPLETED -> Theme.EMERALD;
          case FAILED -> Theme.DANGER;
          case PAUSED -> Theme.TEXT_MUTED;
          default -> Theme.GOLD;
        };
        if (p > 0) {
          g2.setColor(fill);
          g2.fillRoundRect(0, y, Math.max(bh, (int) Math.round(w * p)), bh, bh, bh);
        } else if (st == Downloads.State.CONNECTING || st == Downloads.State.DOWNLOADING && it.total <= 0) {
          // indeterminate: a moving segment
          int seg = Math.max(40, w / 6);
          int x = (int) ((System.currentTimeMillis() / 6) % (w + seg)) - seg;
          g2.setColor(Theme.alpha(Theme.GOLD, 200));
          Shape old = g2.getClip();
          g2.clip(new RoundRectangle2D.Float(0, y, w, bh, bh, bh));
          g2.fillRect(x, y, seg, bh);
          g2.setClip(old);
        }
        y += bh + 10 + mf.getAscent();
        String status = statusLine(it);
        g2.setColor(st == Downloads.State.FAILED ? Theme.DANGER : st == Downloads.State.COMPLETED ? Theme.blend(Theme.EMERALD, Theme.TEXT, 0.25f) : Theme.TEXT);
        g2.setFont(Theme.font(Font.BOLD, 13f));
        FontMetrics bf = g2.getFontMetrics();
        String lead = st.label;
        if (st == Downloads.State.DOWNLOADING && it.note != null) lead = it.note;
        if (st == Downloads.State.CONNECTING && it.note != null) lead = it.note;
        if (st == Downloads.State.COMPLETED && it.seeding) lead = "Finished, seeding";
        lead = I18n.display(lead);
        g2.drawString(lead, 0, y);
        int lx = bf.stringWidth(lead);
        if (!status.isEmpty()) {
          g2.setFont(mf.getFont());
          g2.setColor(st == Downloads.State.FAILED ? Theme.alpha(Theme.DANGER, 220) : Theme.TEXT_MUTED);
          g2.drawString(CosmiStream.ellipsize("  \u00B7  " + I18n.display(status), mf, w - lx - 4), lx, y);
        }
        g2.dispose();
      }
      @Override public Dimension getPreferredSize() { return Theme.dim(300, 92); }
    };
    row.add(info, BorderLayout.CENTER);

    JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    buttons.setOpaque(false);
    Runnable play = null;
    if (done) {
      play = () -> app.playDownloaded(it);
      buttons.add(action(Theme.Icon.PLAY, "Play", 44, true, play));
    } else if (it.isTorrent() && state == Downloads.State.DOWNLOADING) {
      play = () -> app.playWhileDownloading(it);
      buttons.add(action(Theme.Icon.PLAY, "Play while downloading", 44, false, play));
    }
    Runnable toggle = null;
    if (state.active()) {
      toggle = () -> downloads.pause(it);
      buttons.add(action(Theme.Icon.PAUSE, "Pause", 40, false, toggle));
    } else if (state == Downloads.State.PAUSED || state == Downloads.State.FAILED) {
      toggle = () -> downloads.resume(it);
      buttons.add(action(state == Downloads.State.FAILED ? Theme.Icon.REPLAY : Theme.Icon.DOWNLOAD,
          state == Downloads.State.FAILED ? "Retry" : "Resume", 40, false, toggle));
    }
    if (it.path != null || it.dir != null) {
      buttons.add(action(Theme.Icon.FOLDER, "Open folder", 40, false, () -> openFolder(
          it.path != null ? Paths.get(it.path).getParent() : Paths.get(it.dir))));
    }
    Runnable delete;
    if (done) {
      delete = () -> confirmDelete(it);
      buttons.add(action(Theme.Icon.TRASH, "Delete file", 40, false, delete));
      buttons.add(action(Theme.Icon.CLOSE, "Remove from list (keep the file)", 40, false, () -> downloads.remove(it, false)));
    } else {
      delete = () -> confirmCancel(it);
      buttons.add(action(Theme.Icon.CLOSE, "Cancel and delete the partial file", 40, false, delete));
    }
    JPanel buttonsWrap = new JPanel(new GridBagLayout());
    buttonsWrap.setOpaque(false);
    buttonsWrap.add(buttons);
    row.add(buttonsWrap, BorderLayout.EAST);

    row.setToolTipText(Theme.plain(it.path != null ? it.path : it.url));
    row.getAccessibleContext().setAccessibleName((it.title != null ? it.title : "Download") + ", " + state.label);
    Color hover = Theme.blend(Theme.SURFACE, Theme.TEXT, 0.05f);
    Runnable restyle = () -> row.setColors(row.isFocusOwner() || Boolean.TRUE.equals(row.getClientProperty("hov")) ? hover : base,
        null, row.isFocusOwner() ? Theme.alpha(Theme.GOLD, 200) : null);
    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { row.putClientProperty("hov", true); restyle.run(); }
      @Override public void mouseExited(MouseEvent e) {
        Point pt = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), row);
        if (!row.contains(pt)) { row.putClientProperty("hov", false); restyle.run(); }
      }
      @Override public void mouseClicked(MouseEvent e) {
        row.requestFocusInWindow();
        if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && done) app.playDownloaded(it);
      }
    };
    row.addMouseListener(ma);
    info.addMouseListener(ma);
    thumb.addMouseListener(ma);
    row.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) {
        restyle.run();
        Theme.smoothScrollRectToVisible(row, new Rectangle(0, -8, row.getWidth(), row.getHeight() + 16));
      }
      @Override public void focusLost(java.awt.event.FocusEvent e) { restyle.run(); }
    });
    InputMap im = row.getInputMap(JComponent.WHEN_FOCUSED);
    ActionMap am = row.getActionMap();
    im.put(KeyStroke.getKeyStroke("ENTER"), "play");
    im.put(KeyStroke.getKeyStroke("SPACE"), "toggle");
    im.put(KeyStroke.getKeyStroke("DELETE"), "delete");
    im.put(KeyStroke.getKeyStroke("DOWN"), "next");
    im.put(KeyStroke.getKeyStroke("UP"), "prev");
    am.put("play", runAction(play));
    am.put("toggle", runAction(toggle));
    am.put("delete", runAction(delete));
    am.put("next", runAction(() -> {
      int i = siblings.indexOf(row);
      if (i >= 0 && i + 1 < siblings.size()) siblings.get(i + 1).requestFocusInWindow();
    }));
    am.put("prev", runAction(() -> {
      int i = siblings.indexOf(row);
      if (i > 0) siblings.get(i - 1).requestFocusInWindow();
    }));
    return row;
  }

  private static Action runAction(Runnable r) {
    return new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { if (r != null) r.run(); }
    };
  }

  private static JComponent action(Theme.Icon icon, String tip, int size, boolean primary, Runnable r) {
    Theme.CircleIconButton b = new Theme.CircleIconButton(icon, tip, size);
    b.setActive(primary);
    b.setFocusable(false);
    b.getAccessibleContext().setAccessibleName(tip);
    b.addActionListener(e -> r.run());
    return b;
  }

  /** "45% \u00B7 1.2 GB of 2.6 GB \u00B7 3.4 MB/s \u00B7 6 min left \u00B7 71 peers (53 seeds)" and friends. */
  static String statusLine(Downloads.Item it) {
    List<String> parts = new ArrayList<>();
    switch (it.state) {
      case COMPLETED -> {
        if (it.total > 0) parts.add(Downloads.size(it.total));
        if (it.seeding) {
          parts.add("\u2191 " + Downloads.rate(it.uploadSpeed));
          parts.add(it.peers + " peers");
        }
      }
      case FAILED -> parts.add(it.error != null ? it.error : "Unknown error");
      case QUEUED -> {
        if (it.done > 0 && it.total > 0) parts.add(Math.round(it.progress() * 100) + "% of " + Downloads.size(it.total));
        else parts.add("waiting for a free slot");
      }
      default -> {
        if (it.total > 0) {
          parts.add(Math.round(it.progress() * 1000) / 10.0 + "%");
          parts.add(Downloads.size(it.done) + " of " + Downloads.size(it.total));
        } else if (it.done > 0) {
          parts.add(Downloads.size(it.done));
        }
        if (it.state != Downloads.State.PAUSED) {
          if (it.speed > 0) parts.add(Downloads.rate(it.speed));
          String eta = Downloads.eta(it.etaSeconds());
          if (eta != null) parts.add(eta + " left");
          if (it.isTorrent() && it.state == Downloads.State.DOWNLOADING) {
            parts.add(it.peers + " peers (" + it.seeds + " seeds)");
          }
        }
      }
    }
    return String.join("  \u00B7  ", parts);
  }

  private void confirmCancel(Downloads.Item it) {
    int ok = JOptionPane.showConfirmDialog(app.frame(),
        "Cancel downloading \"" + it.title + "\" and delete the partial file?", "Cancel download",
        JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
    if (ok == JOptionPane.OK_OPTION) downloads.cancel(it);
  }

  private void confirmDelete(Downloads.Item it) {
    int ok = JOptionPane.showConfirmDialog(app.frame(),
        "Delete \"" + (it.fileName != null ? it.fileName : it.title) + "\" from disk?", "Delete file",
        JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
    if (ok == JOptionPane.OK_OPTION) downloads.remove(it, true);
  }

  /** Opens {@code dir} in the file manager (in the background; nothing happens when it doesn't exist). */
  static void openFolder(Path dir) {
    if (dir == null) return;
    Thread t = new Thread(() -> {
      try {
        java.nio.file.Files.createDirectories(dir);
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
          Desktop.getDesktop().open(dir.toFile());
        } else {
          Platform.open(dir.toAbsolutePath().toString());
        }
      } catch (Exception ex) {
        try {
          Platform.open(dir.toAbsolutePath().toString());
        } catch (Exception ignored) {}
      }
    }, "cosmistream-open-folder");
    t.setDaemon(true);
    t.start();
  }

  // =========================================================================================================
  // Local files (Home row, Library "Downloaded")
  // =========================================================================================================

  /** A card on the Home row / Library grid: a remembered local file or a finished download. */
  record LocalCard(String path, String title, String sub, String mediaId, double progress, Downloads.Item download) {}

  /** Recently opened files of {@code profile} plus finished downloads, newest first, up to {@link LocalMedia#RECENT_MAX}. */
  List<LocalCard> localCards(String profile) {
    List<LocalCard> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (LocalMedia.Entry e : local.recent(profile)) {
      Downloads.Item d = downloads.byPath(e.path());
      seen.add(e.path());
      out.add(new LocalCard(e.path(), d != null && d.title != null ? d.title + (d.episode != null ? " " + d.episode : "") : e.title(),
          subFor(e, d), d != null ? d.mediaId : null, e.progress(), d));
    }
    for (Downloads.Item d : downloads.completed()) {
      if (out.size() >= LocalMedia.RECENT_MAX) break;
      if (!seen.add(d.path) || local.isHidden(profile, d.path) || local.isMissing(d.path)) continue;
      out.add(new LocalCard(d.path, d.title + (d.episode != null ? " " + d.episode : ""), "Downloaded  \u00B7  "
          + (d.total > 0 ? Downloads.size(d.total) : extOf(d.path)), d.mediaId, 0, d));
    }
    return out.size() > LocalMedia.RECENT_MAX ? out.subList(0, LocalMedia.RECENT_MAX) : out;
  }

  private static String subFor(LocalMedia.Entry e, Downloads.Item d) {
    String where = d != null ? "Downloaded" : e.folderName();
    if (e.duration() > 0 && e.position() > 5) {
      return where + "  \u00B7  " + PlayerOverlay.fmt(Math.max(0, e.duration() - e.position())) + " left";
    }
    return where + "  \u00B7  " + extOf(e.path());
  }

  private static String extOf(String path) {
    int dot = path.lastIndexOf('.');
    return dot > 0 ? path.substring(dot + 1).toUpperCase(Locale.ROOT) : "Video";
  }

  /** Home "Local files" row (null when there is nothing to show). */
  JComponent homeRow(String profile) {
    List<LocalCard> cards = localCards(profile);
    List<String> extra = new ArrayList<>();
    for (Downloads.Item d : downloads.completed()) extra.add(d.path);
    local.refreshExistence(profile, extra, app::refreshHomeIfShowing);
    if (cards.isEmpty()) return null;
    JPanel wrap = new JPanel();
    wrap.setOpaque(false);
    wrap.setLayout(new BoxLayout(wrap, BoxLayout.Y_AXIS));
    wrap.setAlignmentX(Component.LEFT_ALIGNMENT);
    wrap.add(app.rowHeader("Local files", () -> app.navigateTo("Downloads")));
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 18, 0));
    row.setOpaque(false);
    row.setBorder(Theme.pad(0, CosmiStream.SIDE_PAD - 18, 0, CosmiStream.SIDE_PAD));
    for (LocalCard c : cards) {
      JComponent card = localCard(c, profile, true);
      card.setPreferredSize(new Dimension(Theme.s(300), 300 * 9 / 16 + 62));
      row.add(card);
    }
    JComponent openTile = openFileTile();
    openTile.setPreferredSize(new Dimension(Theme.s(180), 300 * 9 / 16));
    row.add(openTile);
    wrap.add(app.horizontalScroller(row, 300 * 9 / 16 + 72));
    wrap.add(Box.createVerticalStrut(30));
    wrap.setMaximumSize(new Dimension(Integer.MAX_VALUE, wrap.getPreferredSize().height));
    return wrap;
  }

  /** Library "Downloaded": finished downloads as a grid (or an empty note). */
  JComponent libraryGrid(String profile) {
    Theme.WrapGrid grid = new Theme.WrapGrid(300, 300 * 9 / 16 + 62, 22);
    grid.setBorder(Theme.pad(0, 0, 40, 4));
    for (Downloads.Item d : downloads.completed()) {
      if (local.isMissing(d.path)) continue;
      LocalMedia.Entry e = local.entry(profile, d.path);
      grid.add(localCard(new LocalCard(d.path, d.title + (d.episode != null ? " " + d.episode : ""),
          e != null && e.duration() > 0 && e.position() > 5 ? subFor(e, d)
              : (d.source != null ? d.source.replace('\n', ' ') + "  \u00B7  " : "") + (d.total > 0 ? Downloads.size(d.total) : ""),
          d.mediaId, e != null ? e.progress() : 0, d), profile, false));
    }
    if (grid.getComponentCount() == 0) {
      JLabel empty = new JLabel("No finished downloads yet. Download streams from a title's page; they show up here and on Home.");
      empty.setFont(Theme.font(Font.PLAIN, 15f));
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setBorder(Theme.pad(24, 4, 0, 0));
      grid.add(empty);
    }
    return Theme.modernScroll(grid, false);
  }

  private JComponent openFileTile() {
    final boolean[] hov = {false};
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setColor(hov[0] ? Theme.alpha(Theme.TEXT, 22) : Theme.alpha(Theme.TEXT, 10));
        g2.fill(new RoundRectangle2D.Float(1, 1, w - 2, h - 2, 18, 18));
        g2.setColor(hov[0] ? Theme.GOLD : Theme.alpha(Theme.TEXT, 70));
        g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{6f, 6f}, 0f));
        g2.draw(new RoundRectangle2D.Float(1, 1, w - 2, h - 2, 18, 18));
        Theme.drawIcon(g2, Theme.Icon.FOLDER, (w - 30) / 2.0, h / 2.0 - 34, 30, hov[0] ? Theme.GOLD : Theme.TEXT_MUTED);
        g2.setFont(Theme.font(Font.BOLD, 14f));
        FontMetrics fm = g2.getFontMetrics();
        String t = I18n.display("Open file\u2026");
        g2.setColor(Theme.TEXT);
        g2.drawString(t, (w - fm.stringWidth(t)) / 2, h / 2 + 16);
        g2.setFont(Theme.font(Font.PLAIN, 12f));
        fm = g2.getFontMetrics();
        String k = I18n.display("or drop videos here");
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(k, (w - fm.stringWidth(k)) / 2, h / 2 + 36);
        g2.dispose();
      }
    };
    c.setToolTipText("Play a video file from this computer (Ctrl+O)");
    c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    c.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; c.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; c.repaint(); }
      @Override public void mouseClicked(MouseEvent e) { app.openFileChooser(); }
    });
    return c;
  }

  /** 16:9 card: artwork (title art for downloads of catalog titles, else a file tile), resume edge, title + sub. */
  private JComponent localCard(LocalCard lc, String profile, boolean onHome) {
    final boolean[] hov = {false};
    final boolean[] hovX = {false};
    JComponent card = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        if (TvPop.hides(this)) return;
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int artH = w * 9 / 16;
        Graphics2D a2 = (Graphics2D) g2.create();
        a2.clip(new RoundRectangle2D.Float(0, 0, w, artH, 18, 18));
        paintThumb(a2, lc.mediaId(), lc.path(), w, artH);
        if (hov[0]) {
          a2.setColor(new Color(255, 255, 255, 18));
          a2.fillRect(0, 0, w, artH);
          a2.setColor(new Color(0, 0, 0, 140));
          a2.fillOval(w / 2 - 28, artH / 2 - 28, 56, 56);
          Theme.drawIcon(a2, Theme.Icon.PLAY, w / 2.0 - 11, artH / 2.0 - 11, 22, Color.WHITE);
          // remove button (top right)
          a2.setColor(hovX[0] ? new Color(0, 0, 0, 200) : new Color(0, 0, 0, 140));
          a2.fillOval(w - 40, 10, 30, 30);
          Theme.drawIcon(a2, Theme.Icon.CLOSE, w - 33, 17, 16, Color.WHITE);
        }
        String badge = extOf(lc.path());
        a2.setFont(Theme.font(Font.BOLD, 11.5f));
        FontMetrics bf = a2.getFontMetrics();
        int bw = bf.stringWidth(badge) + 16;
        a2.setColor(new Color(0, 0, 0, 150));
        a2.fillRoundRect(12, artH - 36, bw, 24, 10, 10);
        a2.setColor(Color.WHITE);
        a2.drawString(badge, 20, artH - 36 + (24 + bf.getAscent() - bf.getDescent()) / 2);
        if (lc.download() != null) {
          int dx = 12 + bw + 6;
          a2.setColor(new Color(0, 0, 0, 150));
          a2.fillRoundRect(dx, artH - 36, 24, 24, 10, 10);
          Theme.drawIcon(a2, Theme.Icon.DOWNLOAD, dx + 5, artH - 31, 14, Theme.EMERALD);
        }
        double p = lc.progress();
        if (p > 0.005 && p < 1) {
          a2.setColor(new Color(255, 255, 255, 60));
          a2.fillRect(0, artH - 5, w, 5);
          a2.setColor(Theme.GOLD);
          a2.fillRect(0, artH - 5, (int) Math.round(w * p), 5);
        }
        a2.dispose();
        if ((hov[0] || isFocusOwner()) && !TvPop.on()) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2.4f));
          g2.draw(new RoundRectangle2D.Float(1.2f, 1.2f, w - 2.4f, artH - 2.4f, 17, 17));
        }
        g2.setFont(Theme.font(Font.BOLD, 16f));
        FontMetrics tf = g2.getFontMetrics();
        int ty = artH + 10 + tf.getAscent();
        g2.setColor(Theme.TEXT);
        g2.drawString(CosmiStream.ellipsize(lc.title(), tf, w - 6), 3, ty);
        g2.setFont(Theme.font(Font.PLAIN, 13f));
        FontMetrics sf = g2.getFontMetrics();
        g2.setColor(Theme.TEXT_MUTED);
        g2.drawString(CosmiStream.ellipsize(lc.sub(), sf, w - 6), 3, ty + 6 + sf.getAscent());
        g2.dispose();
      }
    };
    card.setFocusable(true);
    TvPop.attach(card, TvPop.WIDE, false, () -> new Rectangle(0, 0, card.getWidth(), card.getWidth() * 9 / 16));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    card.setToolTipText(lc.path());
    Runnable play = () -> app.playLocalFile(Paths.get(lc.path()), lc.title(), true);
    Runnable remove = () -> {
      local.remove(profile, lc.path(), lc.download() != null);
      app.refreshHomeIfShowing();
    };
    card.addMouseListener(new MouseAdapter() {
      private boolean inX(MouseEvent e) {
        int w = card.getWidth();
        return onHome && e.getX() >= w - 42 && e.getX() <= w - 8 && e.getY() >= 8 && e.getY() <= 42;
      }
      @Override public void mouseEntered(MouseEvent e) { hov[0] = true; card.repaint(); }
      @Override public void mouseExited(MouseEvent e) { hov[0] = false; hovX[0] = false; card.repaint(); }
      @Override public void mousePressed(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
      @Override public void mouseReleased(MouseEvent e) { if (e.isPopupTrigger()) menu(e); }
      @Override public void mouseClicked(MouseEvent e) {
        if (!SwingUtilities.isLeftMouseButton(e)) return;
        if (inX(e)) remove.run();
        else play.run();
      }
      private void menu(MouseEvent e) {
        JPopupMenu m = new Theme.ContextMenu();
        JMenuItem pl = new Theme.MenuItem(lc.progress() > 0.005 ? "Resume" : "Play");
        pl.addActionListener(a -> play.run());
        m.add(pl);
        if (lc.progress() > 0.005) {
          JMenuItem start = new Theme.MenuItem("Play from the beginning");
          start.addActionListener(a -> app.playLocalFile(Paths.get(lc.path()), lc.title(), false));
          m.add(start);
        }
        JMenuItem folder = new Theme.MenuItem("Open containing folder");
        folder.addActionListener(a -> openFolder(Paths.get(lc.path()).getParent()));
        m.add(folder);
        if (onHome) {
          JMenuItem rm = new Theme.MenuItem("Remove from Local files");
          rm.addActionListener(a -> remove.run());
          m.add(rm);
        }
        m.show(card, e.getX(), e.getY());
      }
    });
    card.addMouseMotionListener(new MouseAdapter() {
      @Override public void mouseMoved(MouseEvent e) {
        int w = card.getWidth();
        boolean x = onHome && e.getX() >= w - 42 && e.getX() <= w - 8 && e.getY() >= 8 && e.getY() <= 42;
        if (x != hovX[0]) { hovX[0] = x; card.repaint(); }
      }
    });
    card.addFocusListener(new java.awt.event.FocusAdapter() {
      @Override public void focusGained(java.awt.event.FocusEvent e) {
        card.repaint();
        Theme.smoothScrollRectToVisible(card, new Rectangle(0, 0, card.getWidth(), card.getHeight()));
      }
      @Override public void focusLost(java.awt.event.FocusEvent e) { card.repaint(); }
    });
    card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("ENTER"), "play");
    card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("SPACE"), "play");
    card.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke("DELETE"), "remove");
    card.getActionMap().put("play", runAction(play));
    card.getActionMap().put("remove", runAction(onHome ? remove : null));
    return card;
  }

  /**
   * Title artwork when the media id is a known catalog title, else a frame of the file itself (once grabbed), else a
   * themed file tile with a film glyph.
   */
  private void paintThumb(Graphics2D g2, String mediaId, String name, int w, int h) {
    if (mediaId != null && app.paintTitleArt(g2, mediaId, w, h)) {
      g2.setPaint(new GradientPaint(0, h * 0.45f, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 150)));
      g2.fillRect(0, 0, w, h);
      return;
    }
    java.awt.image.BufferedImage frame = LocalMedia.isAbsolute(name) ? LocalMedia.thumbnail(name) : null;
    if (frame != null) {
      double scale = Math.max(w / (double) frame.getWidth(), h / (double) frame.getHeight());
      int dw = (int) Math.ceil(frame.getWidth() * scale);
      int dh = (int) Math.ceil(frame.getHeight() * scale);
      g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g2.drawImage(frame, (w - dw) / 2, (h - dh) / 2, dw, dh, null);
      g2.setPaint(new GradientPaint(0, h * 0.45f, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 130)));
      g2.fillRect(0, 0, w, h);
      return;
    }
    int seed = name == null ? 0 : name.hashCode();
    Color a = Theme.blend(Theme.SURFACE_ALT, Theme.INDIGO, 0.28f + (Math.floorMod(seed, 7)) * 0.03f);
    Color b = Theme.blend(Theme.BG, Theme.GOLD, 0.10f + (Math.floorMod(seed >> 3, 5)) * 0.02f);
    g2.setPaint(new GradientPaint(0, 0, a, w, h, b));
    g2.fillRect(0, 0, w, h);
    double s = Math.min(w, h) * 0.34;
    Theme.drawIcon(g2, Theme.Icon.FILE_VIDEO, (w - s) / 2, (h - s) / 2 - 4, s, Theme.alpha(Theme.TEXT, 150));
  }
}
