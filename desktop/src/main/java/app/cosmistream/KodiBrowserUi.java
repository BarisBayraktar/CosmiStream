package app.cosmistream;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * In-app Kodi Repository & Python Plugin browser inside CosmiStream Desktop.
 * Lets users browse uploaded Kodi repositories, install plugins + dependencies into CosmiStream,
 * navigate plugin folders, answer plugin search/quality prompts, and play streams directly in
 * CosmiStream's built-in mpv player.
 */
final class KodiBrowserUi {
  private final CosmiStream app;
  private final Path configDir;
  private final AtomicInteger loadGen = new AtomicInteger();

  private record NavEntry(String url, String title) {}

  private KodiZipAddons.KodiZipAddon activeAddon;
  private String searchHint = "";
  private Runnable onExit;
  private final Deque<NavEntry> history = new ArrayDeque<>();
  private List<KodiRuntime.PluginItem> currentItems = List.of();
  private List<KodiRuntime.RepoAddon> currentRepoAddons = List.of();
  private List<KodiZipAddons.KodiZipAddon> cachedInstalledAddons = List.of();
  private boolean showingRepo;

  private JLabel titleLbl;
  private JLabel crumbLbl;
  private JLabel statusLbl;
  private JTextField filterField;
  private JPanel listHost;
  private Theme.PillButton backBtn;

  KodiBrowserUi(CosmiStream app, Path configDir) {
    this.app = app;
    this.configDir = configDir;
  }

  /** Opens a Kodi repository or video plugin directly inside CosmiStream. */
  void open(KodiZipAddons.KodiZipAddon addon, String titleHint, Runnable onBack) {
    this.activeAddon = addon;
    this.searchHint = titleHint == null ? "" : titleHint.trim();
    this.onExit = onBack;
    this.history.clear();
    this.currentItems = List.of();
    this.currentRepoAddons = List.of();
    this.showingRepo = !addon.isVideoPlugin() && addon.isRepository();

    JPanel root = buildShell();
    app.showCustomPage(root);

    if (showingRepo) {
      loadRepository(addon);
    } else {
      String rootUrl = "plugin://" + addon.id() + "/";
      history.push(new NavEntry(rootUrl, addon.name()));
      openPluginUrl(addon, rootUrl, null, null, true);
    }
  }

  private JPanel buildShell() {
    JPanel root = app.pageRoot();

    JPanel top = new JPanel(new BorderLayout(16, 0));
    top.setOpaque(false);

    JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
    left.setOpaque(false);
    backBtn = new Theme.PillButton("Back", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.ARROW_LEFT);
    backBtn.addActionListener(e -> goBack());
    left.add(backBtn);

    JPanel titleStack = new JPanel();
    titleStack.setOpaque(false);
    titleStack.setLayout(new BoxLayout(titleStack, BoxLayout.Y_AXIS));
    titleLbl = new JLabel(Theme.plain(activeAddon.name() + (activeAddon.version().isBlank() ? "" : "  v" + activeAddon.version())));
    titleLbl.setFont(Theme.font(Font.BOLD, 22f));
    titleLbl.setForeground(Theme.TEXT);
    crumbLbl = new JLabel(Theme.plain(showingRepo
        ? "Kodi Repository (" + activeAddon.id() + ")  ·  Install a plugin to browse & play inside CosmiStream"
        : "Kodi Plugin (" + activeAddon.id() + ")  ·  Playing inside CosmiStream"));
    crumbLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    crumbLbl.setForeground(Theme.TEXT_MUTED);
    titleStack.add(titleLbl);
    titleStack.add(Box.createVerticalStrut(2));
    titleStack.add(crumbLbl);
    left.add(titleStack);

    JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    right.setOpaque(false);
    filterField = new JTextField(16);
    filterField.setBackground(Theme.SURFACE);
    filterField.setForeground(Theme.TEXT);
    filterField.setCaretColor(Theme.GOLD);
    filterField.setFont(Theme.font(Font.PLAIN, 13.5f));
    filterField.setToolTipText("Filter items in this list");
    filterField.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1, true),
        Theme.pad(7, 12, 7, 12)
    ));
    filterField.getDocument().addDocumentListener(new DocumentListener() {
      @Override public void insertUpdate(DocumentEvent e) { rerenderList(); }
      @Override public void removeUpdate(DocumentEvent e) { rerenderList(); }
      @Override public void changedUpdate(DocumentEvent e) { rerenderList(); }
    });
    right.add(filterField);

    Theme.PillButton refreshBtn = new Theme.PillButton("Refresh", Theme.PillButton.Style.OUTLINE).compact();
    refreshBtn.addActionListener(e -> {
      if (showingRepo) loadRepository(activeAddon);
      else if (!history.isEmpty()) openPluginUrl(activeAddon, history.peek().url(), null, null, false);
    });
    right.add(refreshBtn);

    Theme.PillButton extKodi = new Theme.PillButton("External Kodi", Theme.PillButton.Style.OUTLINE).compact();
    extKodi.setToolTipText("Fallback: open this add-on in external Kodi desktop app");
    extKodi.addActionListener(e -> {
      KodiZipAddons.KodiZipAddon target = activeAddon;
      Thread t = new Thread(() -> {
        String err = KodiZipAddons.openInLocalKodi(target);
        SwingUtilities.invokeLater(() -> {
          if (err != null) app.showError(err);
          else app.toast("Opened " + target.name() + " in external Kodi", null, null);
        });
      }, "kodi-open-external");
      t.setDaemon(true);
      t.start();
    });
    right.add(extKodi);

    top.add(left, BorderLayout.WEST);
    top.add(right, BorderLayout.EAST);

    statusLbl = new JLabel("");
    statusLbl.setFont(Theme.font(Font.PLAIN, 13f));
    statusLbl.setForeground(Theme.GOLD);
    statusLbl.setBorder(Theme.pad(0, 4, 0, 4));
    statusLbl.setVisible(false);

    JPanel northWrap = new JPanel(new BorderLayout(0, 8));
    northWrap.setOpaque(false);
    northWrap.add(top, BorderLayout.NORTH);
    northWrap.add(statusLbl, BorderLayout.SOUTH);

    listHost = new Theme.ScrollColumn();
    listHost.setBorder(Theme.pad(4, 2, 32, 8));

    root.add(northWrap, BorderLayout.NORTH);
    root.add(Theme.modernScroll(listHost, false), BorderLayout.CENTER);
    return root;
  }

  private void goBack() {
    if (!showingRepo && history.size() > 1) {
      history.pop();
      NavEntry prev = history.peek();
      if (prev != null) {
        updateBreadcrumb();
        openPluginUrl(activeAddon, prev.url(), null, null, false);
        return;
      }
    }
    loadGen.incrementAndGet();
    if (onExit != null) onExit.run();
    else app.navigateTo("Add-ons");
  }

  private void setStatus(String text, boolean error) {
    SwingUtilities.invokeLater(() -> {
      if (text == null || text.isBlank()) {
        statusLbl.setVisible(false);
      } else {
        statusLbl.setText(Theme.plain(text));
        statusLbl.setForeground(error ? Theme.DANGER : Theme.GOLD);
        statusLbl.setVisible(true);
      }
    });
  }

  private void updateBreadcrumb() {
    List<NavEntry> list = new ArrayList<>(history);
    java.util.Collections.reverse(list);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < list.size(); i++) {
      if (i > 0) sb.append("  ›  ");
      sb.append(list.get(i).title());
    }
    if (!searchHint.isBlank()) sb.append("   ·   Title: ").append(searchHint);
    crumbLbl.setText(Theme.plain(sb.toString()));
  }

  // ---------- Repository Browser ----------

  private void loadRepository(KodiZipAddons.KodiZipAddon repo) {
    int gen = loadGen.incrementAndGet();
    setStatus("Fetching add-on catalog from " + repo.name() + "…", false);
    showLoadingPlaceholder("Loading add-ons from " + repo.name() + "…");
    Thread t = new Thread(() -> {
      try {
        List<KodiRuntime.RepoAddon> all = KodiRuntime.fetchRepoAddons(repo);
        List<KodiZipAddons.KodiZipAddon> installed = KodiZipAddons.loadInstalled(configDir);
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          currentRepoAddons = all;
          cachedInstalledAddons = installed;
          setStatus(null, false);
          rerenderList();
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          setStatus("Couldn't fetch repository catalog: " + ex.getMessage(), true);
          showMessageCard("Repository couldn't be reached",
              ex.getMessage() != null ? ex.getMessage() : "Unable to load addons.xml from this repository.");
        });
      }
    }, "kodi-repo-fetch");
    t.setDaemon(true);
    t.start();
  }

  private void installAndOpenRepoAddon(KodiRuntime.RepoAddon ra) {
    if (!app.confirmAddonTrustOnce("Install the Kodi add-on \u201C" + ra.name() + "\u201D?")) return;
    int gen = loadGen.incrementAndGet();
    List<KodiRuntime.RepoAddon> catalogSnapshot = List.copyOf(currentRepoAddons);
    setStatus("Installing " + ra.name() + " and dependencies…", false);
    Thread t = new Thread(() -> {
      try {
        KodiZipAddons.KodiZipAddon installed = KodiRuntime.installFromRepo(
            configDir, ra, catalogSnapshot, msg -> {
              if (gen == loadGen.get()) setStatus(msg, false);
            });
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          setStatus(null, false);
          app.toast("Installed " + installed.name() + " in CosmiStream", null, null);
          open(installed, searchHint, onExit);
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          setStatus("Install failed: " + ex.getMessage(), true);
          app.showError("Couldn't install " + ra.name() + ":\n" + ex.getMessage());
        });
      }
    }, "kodi-repo-install");
    t.setDaemon(true);
    t.start();
  }

  // ---------- Plugin Execution ----------

  private void openPluginUrl(KodiZipAddons.KodiZipAddon addon, String url,
                             String searchQuery, Integer selectIndex, boolean prepareDeps) {
    int gen = loadGen.incrementAndGet();
    updateBreadcrumb();
    setStatus("Loading " + addon.name() + "…", false);
    if (currentItems.isEmpty()) showLoadingPlaceholder("Running " + addon.name() + " inside CosmiStream…");

    Thread t = new Thread(() -> {
      try {
        if (prepareDeps) {
          KodiRuntime.ensureExtracted(configDir, addon, msg -> {
            if (gen == loadGen.get()) setStatus(msg, false);
          });
        }
        KodiRuntime.RunResult res = KodiRuntime.runPlugin(configDir, addon.id(), url, searchQuery, selectIndex);
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          handleRunResult(addon, url, res, searchQuery);
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          setStatus("Error: " + ex.getMessage(), true);
          showMessageCard("Couldn't start " + addon.name(), ex.getMessage());
        });
      }
    }, "kodi-plugin-run");
    t.setDaemon(true);
    t.start();
  }

  private void handleRunResult(KodiZipAddons.KodiZipAddon addon, String url,
                               KodiRuntime.RunResult res, String prevSearch) {
    setStatus(null, false);
    if (!res.notices().isEmpty()) {
      app.toast(res.notices().get(res.notices().size() - 1), null, null);
    }

    // 1. Plugin asked for text input (e.g. Search box)
    if (!res.inputHeading().isBlank()) {
      String prefill = !res.inputDefault().isBlank() ? res.inputDefault() : searchHint;
      String entered = promptInput(res.inputHeading(), prefill);
      if (entered != null && !entered.isBlank()) {
        searchHint = entered.trim();
        openPluginUrl(addon, url, entered.trim(), null, false);
      }
      return;
    }

    // 2. Plugin asked the user to pick from a list (e.g. quality / server / mirror)
    if (!res.selectOptions().isEmpty()) {
      Integer idx = promptSelect(res.selectHeading().isBlank() ? "Choose source" : res.selectHeading(), res.selectOptions());
      if (idx != null && idx >= 0) {
        openPluginUrl(addon, url, prevSearch, idx, false);
      }
      return;
    }

    // 3. Plugin resolved a playable stream!
    if (res.resolved() != null && !res.resolved().url().isBlank()) {
      KodiRuntime.PluginItem resolved = res.resolved();
      if (resolved.url().toLowerCase(Locale.ROOT).startsWith("plugin://")) {
        openPluginUrl(addon, resolved.url(), null, null, false);
      } else {
        playKodiItem(resolved);
      }
      return;
    }

    // 4. Plugin requested a redirect (Container.Update / RunPlugin)
    if (!res.redirectUrl().isBlank() && !res.redirectUrl().equals(url)) {
      if (res.redirectUrl().toLowerCase(Locale.ROOT).startsWith("plugin://")) {
        openPluginUrl(addon, res.redirectUrl(), null, null, false);
        return;
      }
    }

    // 5. Plugin returned directory items
    if (!res.items().isEmpty()) {
      currentItems = res.items();
      filterField.setText("");
      rerenderList();
      return;
    }

    // 6. Error or empty listing
    if (!res.error().isBlank()) {
      setStatus(res.error(), true);
      String detail = res.error();
      if (!res.stderrLog().isBlank()) {
        String tail = res.stderrLog().length() > 600
            ? res.stderrLog().substring(res.stderrLog().length() - 600) : res.stderrLog();
        detail = detail + "\n\n" + tail;
      }
      showMessageCard("Plugin returned an error", detail);
    } else {
      currentItems = List.of();
      showMessageCard("No items returned",
          "This folder is empty. Try going Back or opening another category.");
    }
  }

  private void onItemClicked(KodiRuntime.PluginItem item) {
    if (item.url().isBlank()) return;
    if (item.isDirectStream() && !item.folder()) {
      playKodiItem(item);
      return;
    }
    String normUrl = KodiRuntime.normalizePluginUrl(item.url(), activeAddon.id());
    if (item.folder() || normUrl.toLowerCase(Locale.ROOT).startsWith("plugin://")) {
      String targetAddonId = normUrl.toLowerCase(Locale.ROOT).startsWith("plugin://")
          ? extractPluginId(normUrl, activeAddon.id()) : activeAddon.id();
      KodiZipAddons.KodiZipAddon target = activeAddon;
      if (!targetAddonId.equalsIgnoreCase(activeAddon.id())) {
        for (KodiZipAddons.KodiZipAddon kz : KodiZipAddons.loadInstalled(configDir)) {
          if (kz.id().equalsIgnoreCase(targetAddonId)) { target = kz; break; }
        }
      }
      boolean switched = !target.id().equalsIgnoreCase(activeAddon.id());
      if (switched) {
        activeAddon = target;
        if (titleLbl != null) {
          titleLbl.setText(Theme.plain(target.name() + (target.version().isBlank() ? "" : "  v" + target.version())));
        }
      }
      if (item.folder() || !item.playable()) {
        history.push(new NavEntry(normUrl, item.label()));
      }
      openPluginUrl(target, normUrl, null, null, switched);
      return;
    }
    playKodiItem(item);
  }

  private void playKodiItem(KodiRuntime.PluginItem item) {
    int gen = loadGen.incrementAndGet();
    KodiZipAddons.KodiZipAddon addonSnapshot = activeAddon;
    String title = item.label().isBlank() ? addonSnapshot.name() : item.label();
    String sub = addonSnapshot.name() + (item.year().isBlank() ? "" : "  ·  " + item.year());
    setStatus("Preparing stream…", false);
    Thread t = new Thread(() -> {
      try {
        PlayerOverlay.Source src = KodiRuntime.toPlayerSource(item, addonSnapshot.name());
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          setStatus(null, false);
          app.playInApp(title, sub, src, null,
              app.resumeContext(LastSource.kodiIdentity(addonSnapshot.id(), item.url(), title)));
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          if (gen != loadGen.get()) return;
          setStatus("Couldn't prepare stream: " + ex.getMessage(), true);
        });
      }
    }, "kodi-prepare-play");
    t.setDaemon(true);
    t.start();
  }

  // ---------- Rendering ----------

  private void rerenderList() {
    listHost.removeAll();
    String q = filterField == null ? "" : filterField.getText().trim().toLowerCase(Locale.ROOT);
    if (showingRepo) {
      List<KodiZipAddons.KodiZipAddon> installed = cachedInstalledAddons;
      List<KodiRuntime.RepoAddon> visible = new ArrayList<>();
      for (KodiRuntime.RepoAddon ra : currentRepoAddons) {
        if (!ra.isUserFacing()) continue;
        if (!q.isEmpty() && !ra.name().toLowerCase(Locale.ROOT).contains(q)
            && !ra.id().toLowerCase(Locale.ROOT).contains(q)
            && !ra.description().toLowerCase(Locale.ROOT).contains(q)) continue;
        visible.add(ra);
      }
      if (visible.isEmpty()) {
        showMessageCard("No video plugins found in repository",
            "This repository didn't list any installable video/audio plugins matching your filter.");
        return;
      }
      for (KodiRuntime.RepoAddon ra : visible) {
        KodiZipAddons.KodiZipAddon already = null;
        for (KodiZipAddons.KodiZipAddon kz : installed) {
          if (kz.id().equalsIgnoreCase(ra.id())) { already = kz; break; }
        }
        listHost.add(buildRepoAddonCard(ra, already));
        listHost.add(Box.createVerticalStrut(10));
      }
    } else {
      List<KodiRuntime.PluginItem> visible = new ArrayList<>();
      for (KodiRuntime.PluginItem pi : currentItems) {
        if (!q.isEmpty() && !pi.label().toLowerCase(Locale.ROOT).contains(q)
            && !pi.plot().toLowerCase(Locale.ROOT).contains(q)
            && !pi.label2().toLowerCase(Locale.ROOT).contains(q)) continue;
        visible.add(pi);
      }
      if (visible.isEmpty()) {
        showMessageCard("No matching items", "Try clearing the filter box above.");
        return;
      }
      for (KodiRuntime.PluginItem pi : visible) {
        listHost.add(buildPluginItemCard(pi));
        listHost.add(Box.createVerticalStrut(8));
      }
    }
    listHost.revalidate();
    listHost.repaint();
  }

  private JComponent buildRepoAddonCard(KodiRuntime.RepoAddon ra, KodiZipAddons.KodiZipAddon alreadyInstalled) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(18, Theme.SURFACE) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    card.setLayout(new BorderLayout(16, 0));
    card.setBorder(Theme.pad(14, 16, 14, 18));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);

    card.add(thumbView(ra.iconUrl(), 64, 64, Theme.Icon.TV), BorderLayout.WEST);

    JPanel info = new JPanel();
    info.setOpaque(false);
    info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
    JLabel name = new JLabel(Theme.plain(ra.name() + (ra.version().isBlank() ? "" : "  v" + ra.version())));
    name.setFont(Theme.font(Font.BOLD, 16.5f));
    name.setForeground(Theme.TEXT);
    name.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel meta = new JLabel(Theme.plain(ra.id() + (ra.provider().isBlank() ? "" : "  ·  " + ra.provider())));
    meta.setFont(Theme.font(Font.BOLD, 12f));
    meta.setForeground(Theme.GOLD);
    meta.setAlignmentX(Component.LEFT_ALIGNMENT);
    info.add(name);
    info.add(Box.createVerticalStrut(3));
    info.add(meta);
    if (!ra.description().isBlank()) {
      info.add(Box.createVerticalStrut(5));
      info.add(new RichLines(ra.description(), Theme.font(Font.PLAIN, 13f), Theme.TEXT_MUTED));
    }
    card.add(info, BorderLayout.CENTER);

    JPanel right = new JPanel(new GridBagLayout());
    right.setOpaque(false);
    if (alreadyInstalled != null) {
      Theme.PillButton openBtn = new Theme.PillButton("Open", Theme.PillButton.Style.PRIMARY_GOLD).compact();
      openBtn.addActionListener(e -> open(alreadyInstalled, searchHint, onExit));
      right.add(openBtn);
    } else {
      Theme.PillButton instBtn = new Theme.PillButton("Install & Open", Theme.PillButton.Style.PRIMARY_GOLD).compact();
      instBtn.addActionListener(e -> installAndOpenRepoAddon(ra));
      right.add(instBtn);
    }
    card.add(right, BorderLayout.EAST);
    return card;
  }

  private JComponent buildPluginItemCard(KodiRuntime.PluginItem pi) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(16, Theme.SURFACE) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    card.setLayout(new BorderLayout(14, 0));
    card.setBorder(Theme.pad(12, 14, 12, 16));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    boolean isPlay = pi.isDirectStream() || (!pi.folder() && pi.playable());
    card.add(thumbView(pi.thumb(), 60, 60, isPlay ? Theme.Icon.PLAY : Theme.Icon.TV), BorderLayout.WEST);

    JPanel info = new JPanel();
    info.setOpaque(false);
    info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
    JLabel title = new JLabel(Theme.plain(pi.label()));
    title.setFont(Theme.font(Font.BOLD, 15.5f));
    title.setForeground(Theme.TEXT);
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    info.add(title);

    StringBuilder sub = new StringBuilder();
    if (!pi.year().isBlank()) sub.append(pi.year());
    if (!pi.label2().isBlank()) {
      if (sub.length() > 0) sub.append("  ·  ");
      sub.append(pi.label2());
    }
    if (!pi.plot().isBlank()) {
      if (sub.length() > 0) sub.append("\n");
      String p = pi.plot().length() > 220 ? pi.plot().substring(0, 220).trim() + "…" : pi.plot();
      sub.append(p);
    }
    if (sub.length() > 0) {
      info.add(Box.createVerticalStrut(4));
      info.add(new RichLines(sub.toString(), Theme.font(Font.PLAIN, 13f), Theme.TEXT_MUTED));
    }
    card.add(info, BorderLayout.CENTER);

    JPanel right = new JPanel(new GridBagLayout());
    right.setOpaque(false);
    Theme.PillButton action = new Theme.PillButton(
        isPlay ? "Play" : "Open",
        isPlay ? Theme.PillButton.Style.PRIMARY_GOLD : Theme.PillButton.Style.OUTLINE
    ).compact();
    action.addActionListener(e -> onItemClicked(pi));
    right.add(action);
    card.add(right, BorderLayout.EAST);

    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { card.setColors(Theme.SURFACE_ALT, null, null); }
      @Override public void mouseExited(MouseEvent e) { card.setColors(Theme.SURFACE, null, null); }
      @Override public void mouseClicked(MouseEvent e) { onItemClicked(pi); }
    });
    return card;
  }

  private JComponent thumbView(String url, int w, int h, Theme.Icon fallback) {
    JComponent box = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int cw = getWidth(), ch = getHeight();
        RoundRectangle2D clip = new RoundRectangle2D.Double(0, 0, cw, ch, 12, 12);
        g2.setColor(Theme.SURFACE_ALT);
        g2.fill(clip);
        BufferedImage img = (url != null && (url.startsWith("http://") || url.startsWith("https://")))
            ? Artwork.get(url) : null;
        if (img != null) {
          g2.setClip(clip);
          double scale = Math.max((double) cw / img.getWidth(), (double) ch / img.getHeight());
          int dw = (int) Math.round(img.getWidth() * scale);
          int dh = (int) Math.round(img.getHeight() * scale);
          g2.drawImage(img, (cw - dw) / 2, (ch - dh) / 2, dw, dh, null);
        } else {
          double is = Math.min(cw, ch) * 0.5;
          Theme.drawIcon(g2, fallback, (cw - is) / 2.0, (ch - is) / 2.0, is, Theme.GOLD);
        }
        g2.dispose();
      }
    };
    Dimension d = Theme.dim(w, h);
    box.setPreferredSize(d);
    box.setMinimumSize(d);
    box.setMaximumSize(d);
    return box;
  }

  private void showLoadingPlaceholder(String msg) {
    listHost.removeAll();
    JLabel l = new JLabel(Theme.plain(msg));
    l.setFont(Theme.font(Font.PLAIN, 15f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setBorder(Theme.pad(24, 8, 0, 0));
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    listHost.add(l);
    listHost.revalidate();
    listHost.repaint();
  }

  private void showMessageCard(String heading, String body) {
    listHost.removeAll();
    Theme.RoundedPanel card = new Theme.RoundedPanel(18, Theme.SURFACE) {
      @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
    };
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(Theme.pad(18, 20, 18, 20));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel h = new JLabel(Theme.plain(heading));
    h.setFont(Theme.font(Font.BOLD, 16f));
    h.setForeground(Theme.TEXT);
    h.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.add(h);
    if (body != null && !body.isBlank()) {
      card.add(Box.createVerticalStrut(8));
      card.add(new RichLines(body, Theme.font(Font.PLAIN, 13f), Theme.TEXT_MUTED));
    }
    listHost.add(card);
    listHost.revalidate();
    listHost.repaint();
  }

  // ---------- Interactive Plugin Prompts (Search / Mirror Picker) ----------

  private String promptInput(String heading, String prefill) {
    final String[] result = {null};
    JDialog dlg = new JDialog(app.frame(), heading, true);
    Theme.fitDialog(dlg, 440, 195);
    dlg.setLocationRelativeTo(app.frame());

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(20, 22, 18, 22));

    JLabel h = new JLabel(Theme.plain(heading));
    h.setFont(Theme.font(Font.BOLD, 17f));
    h.setForeground(Theme.TEXT);
    body.add(h, BorderLayout.NORTH);

    JTextField tf = new JTextField(prefill == null ? "" : prefill);
    tf.setBackground(Theme.SURFACE_ALT);
    tf.setForeground(Theme.TEXT);
    tf.setCaretColor(Theme.GOLD);
    tf.setFont(Theme.font(Font.PLAIN, 14f));
    tf.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1, true),
        Theme.pad(8, 12, 8, 12)
    ));
    body.add(tf, BorderLayout.CENTER);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton ok = new Theme.PillButton("Search", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    Runnable submit = () -> { result[0] = tf.getText(); dlg.dispose(); };
    ok.addActionListener(e -> submit.run());
    tf.addActionListener(e -> submit.run());
    footer.add(cancel);
    footer.add(ok);
    body.add(footer, BorderLayout.SOUTH);

    dlg.setContentPane(body);
    dlg.setVisible(true);
    return result[0];
  }

  Integer promptSelect(String heading, List<String> options) {
    final Integer[] chosen = {null};
    JDialog dlg = new JDialog(app.frame(), heading, true);
    Theme.fitDialog(dlg, 460, Math.min(520, 140 + options.size() * 48));
    dlg.setLocationRelativeTo(app.frame());

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(Theme.pad(20, 22, 18, 22));

    JLabel h = new JLabel(Theme.plain(heading));
    h.setFont(Theme.font(Font.BOLD, 17f));
    h.setForeground(Theme.TEXT);
    body.add(h, BorderLayout.NORTH);

    JPanel list = new Theme.ScrollColumn();
    for (int i = 0; i < options.size(); i++) {
      final int idx = i;
      Theme.RoundedPanel row = new Theme.RoundedPanel(12, Theme.SURFACE_ALT) {
        @Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
      };
      row.setLayout(new BorderLayout());
      row.setBorder(Theme.pad(11, 14, 11, 14));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      JLabel lbl = new JLabel(Theme.plain(options.get(i)));
      lbl.setFont(Theme.font(Font.PLAIN, 14f));
      lbl.setForeground(Theme.TEXT);
      row.add(lbl, BorderLayout.CENTER);
      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { row.setColors(Theme.alpha(Theme.GOLD, 42), null, null); }
        @Override public void mouseExited(MouseEvent e) { row.setColors(Theme.SURFACE_ALT, null, null); }
        @Override public void mouseClicked(MouseEvent e) { chosen[0] = idx; dlg.dispose(); }
      });
      list.add(row);
      list.add(Box.createVerticalStrut(6));
    }
    body.add(Theme.modernScroll(list, false), BorderLayout.CENTER);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    footer.add(cancel);
    body.add(footer, BorderLayout.SOUTH);

    dlg.setContentPane(body);
    dlg.setVisible(true);
    return chosen[0];
  }

  private static String extractPluginId(String pluginUrl, String fallback) {
    String rest = pluginUrl.substring("plugin://".length());
    int slash = rest.indexOf('/');
    int q = rest.indexOf('?');
    int end = rest.length();
    if (slash >= 0) end = Math.min(end, slash);
    if (q >= 0) end = Math.min(end, q);
    String id = rest.substring(0, end).trim();
    return id.isEmpty() ? fallback : id;
  }
}
