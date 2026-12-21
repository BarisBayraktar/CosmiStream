package app.cosmistream;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * CosmiStream Desktop — Nuvio / Stremio Kai / Prime Video inspired privacy-first media center.
 */
public final class CosmiStream {
  private static final Path CONFIG_DIR = resolveConfigDir();
  private static final Path THEMES_DIR = CONFIG_DIR.resolve("themes");
  private static final Path PROFILES_FILE = CONFIG_DIR.resolve("profiles.txt");
  private static final Path PLAYBACK_PREFS_FILE = CONFIG_DIR.resolve("playback.properties");
  private static final Path LIBRARY_FILE = CONFIG_DIR.resolve("library.txt");
  private static final Path WEB_SOURCES_FILE = CONFIG_DIR.resolve("web_sources.txt");

  private static final Color[] AVATAR_PALETTE = {
      new Color(62, 96, 178),
      new Color(172, 114, 46),
      new Color(48, 138, 108),
      new Color(142, 66, 134),
      new Color(184, 62, 74)
  };

  private final JFrame frame = new JFrame("CosmiStream");
  private final CardLayout pageCards = new CardLayout();
  private final JPanel pageHost = new JPanel(pageCards);
  private final Map<String, Theme.RailButton> railButtons = new LinkedHashMap<>();
  private final Map<String, Theme.PillButton> topNavButtons = new LinkedHashMap<>();

  private final Image appIcon = loadImage("/app/cosmistream/icon.png");
  private final Image appIconLight = loadImage("/app/cosmistream/icon-light.png");
  private final Image appLogo = loadImage("/app/cosmistream/logo.png");
  private final Image appLogoLight = loadImage("/app/cosmistream/logo-light.png");
  private final Properties prefs = loadPrefs();
  private final Set<String> libraryIds = loadLibrary();
  private final Set<String> watchedIds = new LinkedHashSet<>(List.of("tt2285752"));
  private final List<MediaCatalog.AddonItem> addons = new ArrayList<>(MediaCatalog.DEFAULT_ADDONS);
  private final List<MediaCatalog.IptvItem> iptvChannels = new ArrayList<>(MediaCatalog.SAMPLE_IPTV);
  private final List<MediaCatalog.WebSourceItem> webSources = loadWebSources();

  private String profile = "Default";
  private boolean manageProfilesMode = false;
  private String activePage = "Home";
  private String searchQuery = "";
  private String discoverFilter = "All";
  private String libraryTypeFilter = "All";
  private String librarySort = "Last Watched";
  private String addonTab = "Installed";
  private String addonSearch = "";
  private String activeSettingsSection = "General";
  private int heroIndex = 0;
  private YearMonth calendarMonth = YearMonth.now();
  private AutoUpdateClient.UpdateInfo latestUpdate = null;
  private JPanel updateBannerSlot;
  private JLabel updateStatusLabel;
  private PlayerOverlay activePlayer;

  public static void main(String[] args) {
    System.setProperty("awt.useSystemAAFontSettings", "on");
    System.setProperty("swing.aatext", "true");
    SwingUtilities.invokeLater(() -> {
      Theme.applyGlobalDefaults();
      new CosmiStream().start();
    });
  }

  private static Path resolveConfigDir() {
    String xdg = System.getenv("XDG_CONFIG_HOME");
    Path base = (xdg != null && !xdg.isBlank())
        ? Paths.get(xdg)
        : Paths.get(System.getProperty("user.home"), ".config");
    return base.resolve("cosmistream");
  }

  private static Image loadImage(String resourcePath) {
    try (InputStream in = CosmiStream.class.getResourceAsStream(resourcePath)) {
      if (in != null) return ImageIO.read(in);
    } catch (IOException ex) {
      System.err.println("Could not load resource " + resourcePath + ": " + ex.getMessage());
    }
    return null;
  }

  private static boolean isLightColor(Color c) {
    if (c == null) return false;
    return (0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue()) / 255.0 > 0.52;
  }

  private static Color avatarColorFor(String name) {
    int idx = Math.abs(name.hashCode()) % AVATAR_PALETTE.length;
    return AVATAR_PALETTE[idx];
  }

  private static ImageIcon scaledIcon(Image image, int maxW, int maxH) {
    if (image == null) return null;
    int w = image.getWidth(null);
    int h = image.getHeight(null);
    if (w <= 0 || h <= 0) return null;
    double scale = Math.min((double) maxW / w, (double) maxH / h);
    int tw = Math.max(1, (int) Math.round(w * scale));
    int th = Math.max(1, (int) Math.round(h * scale));
    BufferedImage dst = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = dst.createGraphics();
    Theme.enableAA(g);
    g.drawImage(image, 0, 0, tw, th, null);
    g.dispose();
    return new ImageIcon(dst);
  }

  private static Properties loadPrefs() {
    Properties p = new Properties();
    p.setProperty("skip.intro", "PROMPT");
    p.setProperty("skip.recap", "PROMPT");
    p.setProperty("skip.credits", "PROMPT");
    p.setProperty("next.autoplay", "true");
    p.setProperty("next.countdown", "10");
    p.setProperty("hdr.policy", "AUTO");
    p.setProperty("update.auto", "true");
    p.setProperty("ui.theme", "oled-obsidian");
    p.setProperty("ui.navLayout", "Side Rail");
    p.setProperty("meta.movieProvider", "TMDB");
    p.setProperty("meta.seriesProvider", "TMDB");
    p.setProperty("meta.animeProvider", "AniList");
    p.setProperty("meta.language", "en-US");
    p.setProperty("meta.artworkProvider", "Match Primary");
    p.setProperty("meta.artworkFallback", "true");
    p.setProperty("meta.tmdbEnrich", "true");
    p.setProperty("meta.mdblistRatings", "true");
    p.setProperty("meta.episodeRatings", "true");
    if (Files.exists(PLAYBACK_PREFS_FILE)) {
      try (InputStream in = Files.newInputStream(PLAYBACK_PREFS_FILE)) {
        p.load(in);
      } catch (IOException ex) {
        System.err.println("Failed to load preferences: " + ex.getMessage());
      }
    }
    return p;
  }

  private void savePrefs() {
    try {
      Files.createDirectories(CONFIG_DIR);
      try (OutputStream out = Files.newOutputStream(PLAYBACK_PREFS_FILE)) {
        prefs.store(out, "CosmiStream settings");
      }
    } catch (IOException ex) {
      showError("Could not save settings:\n" + ex.getMessage());
    }
  }

  private static Set<String> loadLibrary() {
    Set<String> ids = new LinkedHashSet<>();
    if (Files.exists(LIBRARY_FILE)) {
      try {
        for (String line : Files.readAllLines(LIBRARY_FILE, StandardCharsets.UTF_8)) {
          String s = line.trim();
          if (!s.isEmpty()) ids.add(s);
        }
      } catch (IOException ignored) {}
    } else {
      ids.add("tt1727587");
      ids.add("tt2285752");
      ids.add("tt4821368");
      ids.add("tt2184991");
    }
    return ids;
  }

  private void saveLibrary() {
    try {
      Files.createDirectories(CONFIG_DIR);
      Files.write(LIBRARY_FILE, libraryIds, StandardCharsets.UTF_8);
    } catch (IOException ignored) {}
  }

  private static List<MediaCatalog.WebSourceItem> loadWebSources() {
    List<MediaCatalog.WebSourceItem> list = new ArrayList<>(MediaCatalog.DEFAULT_WEB_SOURCES);
    if (Files.exists(WEB_SOURCES_FILE)) {
      try {
        for (String line : Files.readAllLines(WEB_SOURCES_FILE, StandardCharsets.UTF_8)) {
          String[] parts = line.split("\\t", -1);
          if (parts.length >= 4 && parts[2].startsWith("https://")) {
            list.add(new MediaCatalog.WebSourceItem(
                parts[0], parts[1], parts[2], parts[3],
                parts.length >= 5 ? parts[4] : "User-added HTTPS web source",
                false
            ));
          }
        }
      } catch (IOException ignored) {}
    }
    return list;
  }

  private void saveCustomWebSources() {
    try {
      Files.createDirectories(CONFIG_DIR);
      List<String> lines = new ArrayList<>();
      for (MediaCatalog.WebSourceItem src : webSources) {
        if (!src.builtIn()) {
          lines.add(String.join("\t",
              src.id().replace('\t', ' '),
              src.name().replace('\t', ' '),
              src.url().replace('\t', ' '),
              src.category().replace('\t', ' '),
              src.description().replace('\t', ' ')
          ));
        }
      }
      Files.write(WEB_SOURCES_FILE, lines, StandardCharsets.UTF_8);
    } catch (IOException ignored) {}
  }

  private String activeMetadataProviderFor(MediaCatalog.MediaCard item) {
    String override = prefs.getProperty("meta.override." + item.id(), "");
    if (!override.isBlank()) return override;
    return "Series".equalsIgnoreCase(item.type())
        ? prefs.getProperty("meta.seriesProvider", "TMDB")
        : prefs.getProperty("meta.movieProvider", "TMDB");
  }

  private void start() {
    Theme.loadCustomThemes(THEMES_DIR);
    Theme.selectById(prefs.getProperty("ui.theme", "oled-obsidian"));
    frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
    if (appIcon != null) frame.setIconImage(appIcon);
    frame.getContentPane().setBackground(Theme.BG);
    frame.setMinimumSize(new Dimension(1120, 720));
    frame.setSize(1380, 860);
    frame.setLocationRelativeTo(null);
    chooseProfile();
    frame.setVisible(true);

    if (Boolean.parseBoolean(prefs.getProperty("update.auto", "true"))) {
      checkUpdatesAsync(false);
    }
  }

  private List<String> profiles() {
    try {
      if (Files.exists(PROFILES_FILE)) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String line : Files.readAllLines(PROFILES_FILE, StandardCharsets.UTF_8)) {
          String trimmed = sanitizeProfileName(line);
          if (!trimmed.isEmpty()) unique.add(trimmed);
        }
        if (!unique.isEmpty()) return new ArrayList<>(unique);
      }
    } catch (IOException ex) {
      System.err.println("Failed to read profiles: " + ex.getMessage());
    }
    return new ArrayList<>(List.of("Default"));
  }

  private boolean saveProfiles(List<String> list) {
    try {
      Files.createDirectories(CONFIG_DIR);
      Files.write(PROFILES_FILE, list, StandardCharsets.UTF_8);
      return true;
    } catch (IOException ex) {
      showError("Could not save profiles:\n" + ex.getMessage());
      return false;
    }
  }

  private static String sanitizeProfileName(String raw) {
    return raw == null ? "" : raw.replaceAll("[\\r\\n\\u0000]", "").trim();
  }

  private void promptAddProfile(Runnable onAdded) {
    List<String> currentProfiles = profiles();
    String input = JOptionPane.showInputDialog(frame, "Profile name:");
    String cleaned = sanitizeProfileName(input);
    if (cleaned.isEmpty()) return;
    boolean duplicate = currentProfiles.stream().anyMatch(e -> e.equalsIgnoreCase(cleaned));
    if (duplicate) {
      JOptionPane.showMessageDialog(frame, "A profile named \"" + cleaned + "\" already exists.", "CosmiStream", JOptionPane.WARNING_MESSAGE);
      return;
    }
    currentProfiles.add(cleaned);
    if (saveProfiles(currentProfiles)) {
      profile = cleaned;
      onAdded.run();
    }
  }

  // =========================================================================
  // 1. MINIMALIST PROFILE GATE (Prime Video-inspired "Who's watching?")
  // =========================================================================

  private void chooseProfile() {
    if (activePlayer != null) {
      activePlayer.stopTimer();
      activePlayer = null;
    }
    List<String> currentProfiles = profiles();

    JPanel root = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        Color glow = isLightColor(Theme.BG)
            ? Theme.blend(Theme.BG, Theme.GOLD, 0.08f)
            : Theme.blend(Theme.BG, new Color(26, 36, 68), 0.35f);
        g2.setPaint(new RadialGradientPaint(
            getWidth() * 0.5f, getHeight() * 0.25f, Math.max(getWidth(), getHeight()) * 0.65f,
            new float[]{0f, 1f}, new Color[]{glow, Theme.BG}
        ));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
      }
    };
    root.setBorder(new EmptyBorder(42, 64, 34, 64));

    // Top-left subtle brand label + centered heading
    JPanel north = new JPanel();
    north.setOpaque(false);
    north.setLayout(new BoxLayout(north, BoxLayout.Y_AXIS));

    JLabel topBrand = new JLabel("CosmiStream");
    topBrand.setFont(Theme.font(Font.BOLD, 15f));
    topBrand.setForeground(Theme.TEXT_MUTED);
    topBrand.setAlignmentX(Component.LEFT_ALIGNMENT);
    north.add(topBrand);
    north.add(Box.createVerticalStrut(32));

    JLabel heading = new JLabel(manageProfilesMode ? "Manage Profiles" : "Who's watching?");
    heading.setFont(Theme.font(Font.BOLD, 34f));
    heading.setForeground(Theme.TEXT);
    heading.setAlignmentX(Component.CENTER_ALIGNMENT);
    north.add(heading);
    if (manageProfilesMode) {
      north.add(Box.createVerticalStrut(8));
      JLabel hint = new JLabel("Click a profile to rename or remove it");
      hint.setFont(Theme.font(Font.PLAIN, 14f));
      hint.setForeground(Theme.TEXT_MUTED);
      hint.setAlignmentX(Component.CENTER_ALIGNMENT);
      north.add(hint);
    }

    // Center circular avatars + Manage Profiles pill
    JPanel centerStack = new JPanel();
    centerStack.setOpaque(false);
    centerStack.setLayout(new BoxLayout(centerStack, BoxLayout.Y_AXIS));

    JPanel avatarRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 36, 16));
    avatarRow.setOpaque(false);
    for (String name : currentProfiles) {
      avatarRow.add(circularProfileItem(name, avatarColorFor(name), false, () -> {
        if (manageProfilesMode) {
          manageSingleProfile(name, currentProfiles);
        } else {
          profile = name;
          showShell();
        }
      }));
    }
    avatarRow.add(circularProfileItem("Add New", Theme.SURFACE_ALT, true, () -> promptAddProfile(this::chooseProfile)));
    centerStack.add(avatarRow);
    centerStack.add(Box.createVerticalStrut(42));

    Theme.PillButton manageBtn = new Theme.PillButton(
        manageProfilesMode ? "Done" : "Manage Profiles",
        manageProfilesMode ? Theme.PillButton.Style.PRIMARY_GOLD : Theme.PillButton.Style.SUBTLE,
        10
    );
    manageBtn.setAlignmentX(Component.CENTER_ALIGNMENT);
    manageBtn.setBorder(new EmptyBorder(11, 26, 11, 26));
    manageBtn.addActionListener(e -> {
      manageProfilesMode = !manageProfilesMode;
      chooseProfile();
    });
    centerStack.add(manageBtn);

    JPanel centerWrap = new JPanel(new GridBagLayout());
    centerWrap.setOpaque(false);
    centerWrap.add(centerStack);

    // Bottom centered CosmiStream logo + wordmark (Prime Video-style footer anchor)
    JPanel bottomBrand = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
    bottomBrand.setOpaque(false);
    Image themedLogo = isLightColor(Theme.BG) && appLogoLight != null ? appLogoLight : appLogo;
    ImageIcon footIcon = scaledIcon(themedLogo, 30, 30);
    if (footIcon != null) bottomBrand.add(new JLabel(footIcon));
    JLabel wordmark = new JLabel("<html><span style='color:" + Theme.toHex(Theme.TEXT) + ";'><b>Cosmi</b></span><span style='color:" + Theme.toHex(Theme.GOLD) + ";'>Stream</span></html>");
    wordmark.setFont(Theme.font(Font.PLAIN, 18f));
    bottomBrand.add(wordmark);

    root.add(north, BorderLayout.NORTH);
    root.add(centerWrap, BorderLayout.CENTER);
    root.add(bottomBrand, BorderLayout.SOUTH);

    frame.setContentPane(root);
    frame.revalidate();
    frame.repaint();
  }

  private void manageSingleProfile(String name, List<String> currentProfiles) {
    Object[] options = {"Rename", "Delete", "Cancel"};
    int pick = JOptionPane.showOptionDialog(
        frame, "Manage profile \"" + name + "\"", "Manage Profiles",
        JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]
    );
    if (pick == 0) {
      String renamed = sanitizeProfileName(JOptionPane.showInputDialog(frame, "New name for " + name + ":", name));
      if (!renamed.isEmpty() && !renamed.equals(name)) {
        int idx = currentProfiles.indexOf(name);
        if (idx >= 0) {
          currentProfiles.set(idx, renamed);
          if (profile.equals(name)) profile = renamed;
          saveProfiles(currentProfiles);
          chooseProfile();
        }
      }
    } else if (pick == 1) {
      if (currentProfiles.size() <= 1) {
        showError("At least one local profile must remain.");
        return;
      }
      currentProfiles.remove(name);
      if (profile.equals(name)) profile = currentProfiles.get(0);
      saveProfiles(currentProfiles);
      chooseProfile();
    }
  }

  private JComponent circularProfileItem(String name, Color accent, boolean isAdd, Runnable onClick) {
    JPanel item = new JPanel();
    item.setOpaque(false);
    item.setLayout(new BoxLayout(item, BoxLayout.Y_AXIS));
    item.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    final boolean[] hovered = {false};
    int size = 126;
    JComponent circle = new JComponent() {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int pad = 5;
        int d = getWidth() - pad * 2;
        if (isAdd) {
          g2.setColor(hovered[0] ? Theme.SURFACE_ALT : Theme.blend(Theme.SURFACE, Theme.TEXT, 0.08f));
          g2.fillOval(pad, pad, d, d);
          g2.setColor(hovered[0] ? Theme.TEXT : Theme.TEXT_MUTED);
          g2.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          int cx = getWidth() / 2;
          int cy = getHeight() / 2;
          g2.drawLine(cx - 14, cy, cx + 14, cy);
          g2.drawLine(cx, cy - 14, cx, cy + 14);
        } else {
          g2.setPaint(new RadialGradientPaint(
              getWidth() * 0.35f, getHeight() * 0.30f, d * 0.75f,
              new float[]{0f, 1f},
              new Color[]{Theme.blend(accent, Color.WHITE, 0.25f), Theme.blend(accent, Color.BLACK, 0.35f)}
          ));
          g2.fillOval(pad, pad, d, d);
          String glyph = name.substring(0, 1).toUpperCase();
          g2.setFont(Theme.font(Font.BOLD, 44f));
          g2.setColor(Color.WHITE);
          FontMetrics fm = g2.getFontMetrics();
          g2.drawString(glyph, (getWidth() - fm.stringWidth(glyph)) / 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
          if (manageProfilesMode) {
            g2.setColor(new Color(0, 0, 0, 115));
            g2.fillOval(pad, pad, d, d);
            g2.setFont(Theme.font(Font.BOLD, 24f));
            g2.setColor(Theme.GOLD_BRIGHT);
            String editGlyph = "✎";
            FontMetrics fmE = g2.getFontMetrics();
            g2.drawString(editGlyph, (getWidth() - fmE.stringWidth(editGlyph)) / 2, (getHeight() + fmE.getAscent() - fmE.getDescent()) / 2);
          }
        }
        if (hovered[0]) {
          g2.setColor(isAdd ? Theme.TEXT : Theme.GOLD_BRIGHT);
          g2.setStroke(new BasicStroke(2.6f));
          g2.drawOval(2, 2, getWidth() - 4, getHeight() - 4);
        }
        g2.dispose();
      }
    };
    circle.setPreferredSize(new Dimension(size, size));
    circle.setMaximumSize(new Dimension(size, size));
    circle.setAlignmentX(Component.CENTER_ALIGNMENT);

    JLabel label = new JLabel(name);
    label.setFont(Theme.font(Font.PLAIN, 15.5f));
    label.setForeground(isAdd ? Theme.TEXT_MUTED : Theme.TEXT);
    label.setAlignmentX(Component.CENTER_ALIGNMENT);

    item.add(circle);
    item.add(Box.createVerticalStrut(12));
    item.add(label);

    MouseAdapter ma = new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) {
        hovered[0] = true;
        label.setForeground(Theme.TEXT);
        circle.repaint();
      }
      @Override public void mouseExited(MouseEvent e) {
        hovered[0] = false;
        label.setForeground(isAdd ? Theme.TEXT_MUTED : Theme.TEXT);
        circle.repaint();
      }
      @Override public void mouseClicked(MouseEvent e) { onClick.run(); }
    };
    item.addMouseListener(ma);
    circle.addMouseListener(ma);
    return item;
  }

  // =========================================================================
  // 2. MAIN SHELL (Slim Icon Rail or Top Bar + Floating Profile Popover)
  // =========================================================================

  private void showShell() {
    if (activePlayer != null) {
      activePlayer.stopTimer();
      activePlayer = null;
    }
    manageProfilesMode = false;

    JPanel shell = new JPanel(new BorderLayout());
    shell.setBackground(Theme.BG);

    boolean topBarMode = "Top Bar".equalsIgnoreCase(prefs.getProperty("ui.navLayout", "Side Rail"));
    railButtons.clear();
    topNavButtons.clear();

    if (!topBarMode) {
      shell.add(buildSlimRail(), BorderLayout.WEST);
    }

    JPanel mainArea = new JPanel(new BorderLayout());
    mainArea.setBackground(Theme.BG);
    mainArea.add(buildTopBar(topBarMode), BorderLayout.NORTH);

    pageHost.setOpaque(false);
    rebuildPages();
    mainArea.add(pageHost, BorderLayout.CENTER);

    shell.add(mainArea, BorderLayout.CENTER);

    frame.setContentPane(shell);
    navigateTo(activePage);
    refreshUpdateBanner();
    frame.revalidate();
    frame.repaint();
  }

  private JPanel buildSlimRail() {
    JPanel rail = new JPanel(new BorderLayout());
    rail.setBackground(Theme.SIDEBAR);
    rail.setPreferredSize(new Dimension(76, 0));
    rail.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.BORDER));

    // Top theme-aware CosmiStream icon
    JPanel logoWrap = new JPanel(new GridBagLayout());
    logoWrap.setOpaque(false);
    logoWrap.setBorder(new EmptyBorder(16, 8, 16, 8));
    Image themedIcon = isLightColor(Theme.SIDEBAR) && appIconLight != null ? appIconLight : appIcon;
    ImageIcon ic = scaledIcon(themedIcon, 40, 40);
    JLabel logoLbl = ic != null ? new JLabel(ic) : new JLabel("✦");
    logoLbl.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    logoLbl.setToolTipText("CosmiStream · Home");
    logoLbl.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { navigateTo("Home"); }
    });
    logoWrap.add(logoLbl);
    rail.add(logoWrap, BorderLayout.NORTH);

    // Slim icon + micro-label nav rail (Stremio Kai / Nuvio style)
    JPanel navList = new JPanel();
    navList.setOpaque(false);
    navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));
    navList.setBorder(new EmptyBorder(4, 6, 8, 6));

    String[][] entries = {
        {"⌂", "Home"},
        {"✦", "Discover"},
        {"▤", "Library"},
        {"◷", "Calendar"},
        {"◉", "IPTV"},
        {"❖", "Add-ons"},
        {"⚙", "Settings"}
    };
    for (String[] entry : entries) {
      Theme.RailButton btn = new Theme.RailButton(entry[0], entry[1]);
      String target = entry[1];
      btn.addActionListener(e -> navigateTo(target));
      railButtons.put(target, btn);
      navList.add(btn);
      navList.add(Box.createVerticalStrut(4));
    }
    rail.add(navList, BorderLayout.CENTER);

    // Bottom quick profile avatar circle
    JPanel bottom = new JPanel(new GridBagLayout());
    bottom.setOpaque(false);
    bottom.setBorder(new EmptyBorder(10, 8, 16, 8));
    JComponent miniAvatar = smallProfileAvatar(profile, 34, true);
    miniAvatar.setToolTipText("Profile: " + profile + " (click to switch)");
    miniAvatar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    miniAvatar.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) { showProfilePopover(miniAvatar); }
    });
    bottom.add(miniAvatar);
    rail.add(bottom, BorderLayout.SOUTH);

    return rail;
  }

  private JPanel buildTopBar(boolean includeNavTabs) {
    JPanel wrapper = new JPanel();
    wrapper.setOpaque(false);
    wrapper.setLayout(new BoxLayout(wrapper, BoxLayout.Y_AXIS));

    JPanel top = new JPanel(new BorderLayout(16, 0));
    top.setBackground(Theme.BG);
    top.setBorder(new EmptyBorder(12, 24, 10, 24));

    // Left: optional brand + inline nav pills when Top Bar layout is selected
    if (includeNavTabs) {
      JPanel leftNav = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
      leftNav.setOpaque(false);
      Image themedIcon = isLightColor(Theme.BG) && appIconLight != null ? appIconLight : appIcon;
      ImageIcon ic = scaledIcon(themedIcon, 32, 32);
      if (ic != null) leftNav.add(new JLabel(ic));
      for (String tab : List.of("Home", "Discover", "Library", "Calendar", "IPTV", "Add-ons", "Settings")) {
        Theme.PillButton btn = new Theme.PillButton(tab, Theme.PillButton.Style.SUBTLE);
        btn.setBorder(new EmptyBorder(7, 14, 7, 14));
        btn.addActionListener(e -> navigateTo(tab));
        topNavButtons.put(tab, btn);
        leftNav.add(btn);
      }
      top.add(leftNav, BorderLayout.WEST);
    }

    // Center: Stremio Kai-style centered rounded pill "Search or paste link"
    JPanel searchCenter = new JPanel(new FlowLayout(includeNavTabs ? FlowLayout.CENTER : FlowLayout.CENTER, 0, 0));
    searchCenter.setOpaque(false);
    Theme.RoundedPanel searchWrap = new Theme.RoundedPanel(999, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    searchWrap.setLayout(new BorderLayout(10, 0));
    searchWrap.setBorder(new EmptyBorder(6, 18, 6, 16));
    searchWrap.setPreferredSize(new Dimension(includeNavTabs ? 280 : 440, 38));

    JTextField searchField = new JTextField(searchQuery) {
      @Override
      protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (getText().isEmpty() && !isFocusOwner()) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setColor(Theme.TEXT_MUTED);
          g2.setFont(getFont());
          FontMetrics fm = g2.getFontMetrics();
          g2.drawString("Search or paste link...", 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2 - 1);
          g2.dispose();
        }
      }
    };
    searchField.setOpaque(false);
    searchField.setBorder(BorderFactory.createEmptyBorder());
    searchField.setForeground(Theme.TEXT);
    searchField.setCaretColor(Theme.GOLD);
    searchField.setFont(Theme.font(Font.PLAIN, 13.5f));
    searchField.getDocument().addDocumentListener(new DocumentListener() {
      private void update() {
        searchQuery = searchField.getText().trim();
        if (!searchQuery.isEmpty() && !"Discover".equals(activePage)) {
          navigateTo("Discover");
        } else {
          rebuildDiscoverPage();
        }
      }
      @Override public void insertUpdate(DocumentEvent e) { update(); }
      @Override public void removeUpdate(DocumentEvent e) { update(); }
      @Override public void changedUpdate(DocumentEvent e) { update(); }
    });

    JLabel searchIcon = new JLabel("⌕");
    searchIcon.setFont(Theme.font(Font.BOLD, 16f));
    searchIcon.setForeground(Theme.TEXT_MUTED);

    searchWrap.add(searchField, BorderLayout.CENTER);
    searchWrap.add(searchIcon, BorderLayout.EAST);
    searchCenter.add(searchWrap);
    top.add(searchCenter, BorderLayout.CENTER);

    // Right: Profile Switcher Trigger (Screenshot 1 style)
    JPanel rightArea = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    rightArea.setOpaque(false);

    Theme.RoundedPanel profileTrigger = new Theme.RoundedPanel(999, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    profileTrigger.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 4));
    profileTrigger.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    profileTrigger.add(smallProfileAvatar(profile, 26, true));
    JLabel profLbl = new JLabel(profile + "  ▾");
    profLbl.setFont(Theme.font(Font.BOLD, 13f));
    profLbl.setForeground(Theme.TEXT);
    profLbl.setBorder(new EmptyBorder(0, 2, 0, 6));
    profileTrigger.add(profLbl);
    profileTrigger.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { profileTrigger.setColors(Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.GOLD); }
      @Override public void mouseExited(MouseEvent e) { profileTrigger.setColors(Theme.SURFACE, Theme.SURFACE, Theme.BORDER); }
      @Override public void mouseClicked(MouseEvent e) { showProfilePopover(profileTrigger); }
    });
    rightArea.add(profileTrigger);
    top.add(rightArea, BorderLayout.EAST);

    updateBannerSlot = new JPanel(new BorderLayout());
    updateBannerSlot.setOpaque(false);

    wrapper.add(top);
    wrapper.add(updateBannerSlot);
    return wrapper;
  }

  /**
   * Floating Profile Switcher popover directly modeled on Screenshot 1:
   * active profile highlighted in rounded pill with colored ring + circular "+ Add Profile" row.
   */
  private void showProfilePopover(Component anchor) {
    JPopupMenu popup = new JPopupMenu();
    popup.setOpaque(false);
    popup.setBorder(BorderFactory.createEmptyBorder());

    Theme.RoundedPanel card = new Theme.RoundedPanel(18, Theme.SURFACE, Theme.blend(Theme.SURFACE, Theme.BG, 0.35f), Theme.BORDER_STRONG);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(new EmptyBorder(12, 12, 12, 12));
    card.setPreferredSize(new Dimension(232, 68 + profiles().size() * 52 + 46));

    for (String pName : profiles()) {
      boolean isActive = pName.equals(profile);
      Theme.RoundedPanel row = new Theme.RoundedPanel(
          14,
          isActive ? Theme.SURFACE_ALT : new Color(0, 0, 0, 0),
          isActive ? Theme.SURFACE_ALT : new Color(0, 0, 0, 0),
          isActive ? Theme.BORDER_STRONG : null
      );
      row.setLayout(new FlowLayout(FlowLayout.LEFT, 12, 7));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
      row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      row.add(smallProfileAvatar(pName, 30, isActive));
      JLabel lbl = new JLabel(pName);
      lbl.setFont(Theme.font(isActive ? Font.BOLD : Font.PLAIN, 14.5f));
      lbl.setForeground(isActive ? Theme.TEXT : Theme.TEXT_MUTED);
      row.add(lbl);
      row.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) {
          if (!isActive) row.setColors(Theme.SURFACE_ALT, Theme.SURFACE_ALT, null);
        }
        @Override public void mouseExited(MouseEvent e) {
          if (!isActive) row.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), null);
        }
        @Override public void mouseClicked(MouseEvent e) {
          popup.setVisible(false);
          if (!pName.equals(profile)) {
            profile = pName;
            showShell();
          }
        }
      });
      card.add(row);
      card.add(Box.createVerticalStrut(4));
    }

    // "+ Add Profile" row with circular "+" icon (Screenshot 1)
    JPanel addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 7));
    addRow.setOpaque(false);
    addRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
    addRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    addRow.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    JComponent plusCircle = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(Theme.SURFACE_ALT);
        g2.fillOval(0, 0, 30, 30);
        g2.setColor(Theme.TEXT_MUTED);
        g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.drawLine(15, 9, 15, 21);
        g2.drawLine(9, 15, 21, 15);
        g2.dispose();
      }
    };
    plusCircle.setPreferredSize(new Dimension(30, 30));
    JLabel addLbl = new JLabel("Add Profile");
    addLbl.setFont(Theme.font(Font.PLAIN, 14f));
    addLbl.setForeground(Theme.TEXT_MUTED);
    addRow.add(plusCircle);
    addRow.add(addLbl);
    addRow.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { addLbl.setForeground(Theme.TEXT); }
      @Override public void mouseExited(MouseEvent e) { addLbl.setForeground(Theme.TEXT_MUTED); }
      @Override public void mouseClicked(MouseEvent e) {
        popup.setVisible(false);
        promptAddProfile(() -> showShell());
      }
    });
    card.add(addRow);

    JSeparator sep = new JSeparator();
    sep.setForeground(Theme.BORDER);
    sep.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
    card.add(Box.createVerticalStrut(4));
    card.add(sep);
    card.add(Box.createVerticalStrut(6));

    Theme.PillButton switchBtn = new Theme.PillButton("Profile Picker & Manage", Theme.PillButton.Style.OUTLINE, 10);
    switchBtn.setBorder(new EmptyBorder(6, 12, 6, 12));
    switchBtn.setFont(Theme.font(Font.BOLD, 12f));
    switchBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
    switchBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
    switchBtn.addActionListener(e -> {
      popup.setVisible(false);
      chooseProfile();
    });
    card.add(switchBtn);

    popup.add(card);
    popup.show(anchor, Math.min(0, anchor.getWidth() - 232), anchor.getHeight() + 6);
  }

  private JComponent smallProfileAvatar(String name, int size, boolean ring) {
    Color base = avatarColorFor(name);
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int pad = ring ? 3 : 1;
        int d = getWidth() - pad * 2;
        if (ring) {
          g2.setColor(Theme.GOLD);
          g2.setStroke(new BasicStroke(2f));
          g2.drawOval(1, 1, getWidth() - 2, getHeight() - 2);
        }
        g2.setPaint(new GradientPaint(0, 0, Theme.blend(base, Color.WHITE, 0.2f), getWidth(), getHeight(), base.darker()));
        g2.fillOval(pad, pad, d, d);
        g2.setColor(Color.WHITE);
        g2.setFont(Theme.font(Font.BOLD, size * 0.44f));
        String ch = name.substring(0, 1).toUpperCase();
        FontMetrics fm = g2.getFontMetrics();
        g2.drawString(ch, (getWidth() - fm.stringWidth(ch)) / 2, (getHeight() + fm.getAscent() - fm.getDescent()) / 2);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    c.setMinimumSize(new Dimension(size, size));
    return c;
  }

  private void navigateTo(String pageName) {
    activePage = pageName;
    for (Map.Entry<String, Theme.RailButton> e : railButtons.entrySet()) {
      e.getValue().setActive(e.getKey().equals(pageName));
    }
    for (Map.Entry<String, Theme.PillButton> e : topNavButtons.entrySet()) {
      boolean isAct = e.getKey().equals(pageName);
      e.getValue().setForeground(isAct ? Theme.GOLD_BRIGHT : Theme.TEXT_MUTED);
    }
    if ("Library".equals(pageName)) {
      pageHost.add(buildLibraryPage(), "Library");
    } else if ("Home".equals(pageName)) {
      pageHost.add(buildHomePage(), "Home");
    }
    pageCards.show(pageHost, pageName);
    pageHost.revalidate();
    pageHost.repaint();
  }

  private void rebuildPages() {
    pageHost.removeAll();
    pageHost.add(buildHomePage(), "Home");
    pageHost.add(buildDiscoverPage(), "Discover");
    pageHost.add(buildLibraryPage(), "Library");
    pageHost.add(buildCalendarPage(), "Calendar");
    pageHost.add(buildIptvPage(), "IPTV");
    pageHost.add(buildAddonsPage(), "Add-ons");
    pageHost.add(buildSettingsPage(), "Settings");
  }

  private void rebuildDiscoverPage() {
    pageHost.add(buildDiscoverPage(), "Discover");
    if ("Discover".equals(activePage)) {
      pageCards.show(pageHost, "Discover");
      pageHost.revalidate();
      pageHost.repaint();
    }
  }

  // =========================================================================
  // 3. HOME PAGE (Hero Carousel + Continue Watching + Category Poster Rows)
  // =========================================================================

  private JComponent buildHomePage() {
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(4, 24, 34, 24));

    int heroCount = Math.min(5, MediaCatalog.CATALOG.size());
    MediaCatalog.MediaCard hero = MediaCatalog.CATALOG.get(Math.floorMod(heroIndex, heroCount));
    content.add(buildHeroCarousel(hero, heroCount));
    content.add(Box.createVerticalStrut(26));

    // Continue Watching landscape cards (Nuvio style with "Next Up" badge)
    List<MediaCatalog.MediaCard> inProgress = MediaCatalog.CATALOG.stream()
        .filter(c -> c.progress() > 0.0)
        .toList();
    content.add(sectionHeader("Continue Watching", "Pick up right where " + profile + " left off"));
    content.add(Box.createVerticalStrut(10));
    JPanel cwRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 4));
    cwRow.setOpaque(false);
    for (MediaCatalog.MediaCard card : inProgress) {
      cwRow.add(buildContinueCard(card));
    }
    JScrollPane cwScroll = Theme.modernScroll(cwRow, true);
    cwScroll.setPreferredSize(new Dimension(0, 204));
    cwScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 210));
    cwScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
    content.add(cwScroll);
    content.add(Box.createVerticalStrut(24));

    // Trending Movies row
    List<MediaCatalog.MediaCard> movies = MediaCatalog.CATALOG.stream()
        .filter(c -> "Movie".equalsIgnoreCase(c.type()))
        .toList();
    content.add(sectionHeader("Trending Movies", "4K HDR open cinema & connected Stremio add-ons"));
    content.add(Box.createVerticalStrut(10));
    content.add(horizontalPosterStrip(movies));
    content.add(Box.createVerticalStrut(24));

    // Popular Series row
    List<MediaCatalog.MediaCard> series = MediaCatalog.CATALOG.stream()
        .filter(c -> "Series".equalsIgnoreCase(c.type()))
        .toList();
    content.add(sectionHeader("Popular Series", "Intro Skip & Up Next automation ready"));
    content.add(Box.createVerticalStrut(10));
    content.add(horizontalPosterStrip(series));

    return Theme.modernScroll(content, false);
  }

  private JScrollPane horizontalPosterStrip(List<MediaCatalog.MediaCard> items) {
    JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 4));
    row.setOpaque(false);
    for (MediaCatalog.MediaCard card : items) {
      row.add(buildPosterCard(card));
    }
    JScrollPane sp = Theme.modernScroll(row, true);
    sp.setPreferredSize(new Dimension(0, 272));
    sp.setMaximumSize(new Dimension(Integer.MAX_VALUE, 278));
    sp.setAlignmentX(Component.LEFT_ALIGNMENT);
    return sp;
  }

  private JComponent buildHeroCarousel(MediaCatalog.MediaCard item, int count) {
    Theme.RoundedPanel hero = new Theme.RoundedPanel(22, item.artTop(), Theme.BG, Theme.BORDER) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        Shape clip = new RoundRectangle2D.Float(0, 0, w, h, 22, 22);
        g2.setClip(clip);
        // Full-bleed atmospheric backdrop
        g2.setPaint(new GradientPaint(0, 0, new Color(10, 12, 20), w, h * 0.4f, item.artTop()));
        g2.fillRect(0, 0, w, h);
        // Soft radial accent bloom on right
        g2.setPaint(new RadialGradientPaint(
            w * 0.78f, h * 0.34f, w * 0.46f,
            new float[]{0f, 1f}, new Color[]{new Color(Theme.GOLD.getRed(), Theme.GOLD.getGreen(), Theme.GOLD.getBlue(), 78), new Color(0, 0, 0, 0)}
        ));
        g2.fillRect(0, 0, w, h);
        // Cinematic orbital arc watermark on right
        g2.setColor(new Color(255, 255, 255, 18));
        g2.setStroke(new BasicStroke(2.2f));
        g2.drawOval((int) (w * 0.56f), -40, (int) (w * 0.48f), h + 40);
        // Left & bottom gradient scrims for crisp readability (Prime Video / Nuvio style)
        g2.setPaint(new GradientPaint(0, 0, new Color(6, 7, 10, 240), w * 0.62f, 0, new Color(6, 7, 10, 25)));
        g2.fillRect(0, 0, w, h);
        g2.setPaint(new GradientPaint(0, h * 0.55f, new Color(6, 7, 10, 0), 0, h, new Color(6, 7, 10, 220)));
        g2.fillRect(0, 0, w, h);
        g2.setClip(null);
        g2.setColor(Theme.BORDER_STRONG);
        g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 22, 22));
        g2.dispose();
      }
    };
    hero.setLayout(new BorderLayout());
    hero.setBorder(new EmptyBorder(26, 30, 22, 26));
    hero.setPreferredSize(new Dimension(0, 340));
    hero.setMaximumSize(new Dimension(Integer.MAX_VALUE, 340));
    hero.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel left = new JPanel();
    left.setOpaque(false);
    left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));

    JPanel badges = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    badges.setOpaque(false);
    badges.setAlignmentX(Component.LEFT_ALIGNMENT);
    badges.add(Theme.badge("★  " + item.rating(), new Color(212, 163, 83, 52), Theme.GOLD_BRIGHT));
    badges.add(Theme.badge(item.quality(), new Color(255, 255, 255, 26), Color.WHITE));
    badges.add(Theme.badge(item.genre() + " · " + item.year(), new Color(255, 255, 255, 16), new Color(226, 232, 240)));
    left.add(badges);
    left.add(Box.createVerticalStrut(14));

    JLabel title = new JLabel(item.title());
    title.setFont(Theme.font(Font.BOLD, 42f));
    title.setForeground(Color.WHITE);
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(title);
    left.add(Box.createVerticalStrut(6));

    String metaText = item.type() + "  ·  " + item.duration()
        + (item.episodeCode() != null ? "  ·  " + item.episodeCode() : "")
        + "  ·  Intro Skip Ready";
    JLabel meta = new JLabel(metaText);
    meta.setFont(Theme.font(Font.BOLD, 13f));
    meta.setForeground(Theme.GOLD_BRIGHT);
    meta.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(meta);
    left.add(Box.createVerticalStrut(12));

    JTextArea syn = new JTextArea(item.synopsis());
    syn.setEditable(false);
    syn.setOpaque(false);
    syn.setLineWrap(true);
    syn.setWrapStyleWord(true);
    syn.setForeground(new Color(215, 222, 235));
    syn.setFont(Theme.font(Font.PLAIN, 14f));
    syn.setMaximumSize(new Dimension(560, 62));
    syn.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(syn);
    left.add(Box.createVerticalStrut(18));

    // Prime Video / Nuvio CTA row: Primary Play pill + circular "+" & "i" action buttons
    JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    actions.setOpaque(false);
    actions.setAlignmentX(Component.LEFT_ALIGNMENT);

    Theme.PillButton playBtn = new Theme.PillButton("▶  Play " + (item.episodeCode() != null ? item.episodeCode() : "Now"), Theme.PillButton.Style.PRIMARY_GOLD);
    playBtn.addActionListener(e -> openPlayer(item));

    Theme.PillButton detailsBtn = new Theme.PillButton("View Details", Theme.PillButton.Style.GLASS);
    detailsBtn.setForeground(Color.WHITE);
    detailsBtn.addActionListener(e -> showDetailsPage(item, 1, null));

    boolean inLib = libraryIds.contains(item.id());
    Theme.CircleIconButton libCircle = new Theme.CircleIconButton(inLib ? "✓" : "＋", inLib ? "In Library" : "Add to Library", 42);
    libCircle.setActive(inLib);
    libCircle.addActionListener(e -> {
      if (libraryIds.contains(item.id())) {
        libraryIds.remove(item.id());
        libCircle.setText("＋");
        libCircle.setActive(false);
      } else {
        libraryIds.add(item.id());
        libCircle.setText("✓");
        libCircle.setActive(true);
      }
      saveLibrary();
    });

    actions.add(playBtn);
    actions.add(detailsBtn);
    actions.add(libCircle);
    left.add(actions);

    // Right / Bottom carousel arrows & dot indicators
    JPanel navControls = new JPanel(new BorderLayout());
    navControls.setOpaque(false);

    JPanel arrows = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    arrows.setOpaque(false);
    Theme.CircleIconButton prevBtn = new Theme.CircleIconButton("‹", "Previous featured title", 36);
    Theme.CircleIconButton nextBtn = new Theme.CircleIconButton("›", "Next featured title", 36);
    prevBtn.addActionListener(e -> { heroIndex = Math.floorMod(heroIndex - 1, count); navigateTo("Home"); });
    nextBtn.addActionListener(e -> { heroIndex = Math.floorMod(heroIndex + 1, count); navigateTo("Home"); });
    arrows.add(prevBtn);
    arrows.add(nextBtn);

    JPanel dots = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    dots.setOpaque(false);
    int activeIdx = Math.floorMod(heroIndex, count);
    for (int i = 0; i < count; i++) {
      final int target = i;
      boolean sel = (i == activeIdx);
      JComponent dot = new JComponent() {
        @Override protected void paintComponent(Graphics g) {
          Graphics2D g2 = (Graphics2D) g.create();
          Theme.enableAA(g2);
          g2.setColor(sel ? Theme.GOLD_BRIGHT : new Color(255, 255, 255, 85));
          g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
          g2.dispose();
        }
      };
      dot.setPreferredSize(new Dimension(sel ? 22 : 8, 8));
      dot.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      dot.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) { heroIndex = target; navigateTo("Home"); }
      });
      dots.add(dot);
    }

    navControls.add(arrows, BorderLayout.NORTH);
    navControls.add(dots, BorderLayout.SOUTH);

    hero.add(left, BorderLayout.CENTER);
    hero.add(navControls, BorderLayout.EAST);
    return hero;
  }

  private JComponent buildContinueCard(MediaCatalog.MediaCard item) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(16, Theme.SURFACE, Theme.SURFACE, Theme.BORDER) {
      @Override
      protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int barH = 122;
        Shape artShape = new RoundRectangle2D.Float(1, 1, w - 2, barH, 15, 15);
        g2.setClip(artShape);
        g2.setPaint(new GradientPaint(0, 0, item.artTop(), w, barH, item.artBottom()));
        g2.fillRect(0, 0, w, barH);
        // Subtle play circle center
        int cx = w / 2;
        int cy = barH / 2;
        g2.setColor(new Color(8, 10, 16, 155));
        g2.fillOval(cx - 22, cy - 22, 44, 44);
        g2.setColor(Theme.GOLD_BRIGHT);
        g2.fillPolygon(new int[]{cx - 6, cx - 6, cx + 10}, new int[]{cy - 9, cy + 9, cy}, 3);
        g2.setClip(null);

        // Progress bar at bottom of thumbnail
        g2.setColor(new Color(0, 0, 0, 170));
        g2.fillRect(1, barH - 4, w - 2, 4);
        g2.setColor(Theme.GOLD);
        g2.fillRect(1, barH - 4, (int) ((w - 2) * item.progress()), 4);
        g2.dispose();
      }
    };
    card.setLayout(new BorderLayout());
    card.setPreferredSize(new Dimension(276, 188));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    JPanel topBadges = new JPanel(new BorderLayout());
    topBadges.setOpaque(false);
    topBadges.setBorder(new EmptyBorder(8, 10, 8, 10));
    topBadges.setPreferredSize(new Dimension(276, 122));
    if (item.episodeCode() != null) {
      topBadges.add(Theme.badge("Next Up", new Color(8, 10, 16, 195), Color.WHITE), BorderLayout.EAST);
    }

    JPanel meta = new JPanel(new BorderLayout());
    meta.setOpaque(false);
    meta.setBorder(new EmptyBorder(10, 14, 12, 14));
    JLabel t = new JLabel(item.title());
    t.setFont(Theme.font(Font.BOLD, 14.5f));
    t.setForeground(Theme.TEXT);
    int pct = (int) Math.round(item.progress() * 100);
    String subStr = (item.episodeCode() != null ? item.episodeCode() + "  ·  " : "") + pct + "% · " + item.duration();
    JLabel s = new JLabel(subStr);
    s.setFont(Theme.font(Font.PLAIN, 12f));
    s.setForeground(Theme.TEXT_MUTED);
    meta.add(t, BorderLayout.NORTH);
    meta.add(s, BorderLayout.SOUTH);

    card.add(topBadges, BorderLayout.NORTH);
    card.add(meta, BorderLayout.CENTER);

    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { card.setColors(Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.GOLD); }
      @Override public void mouseExited(MouseEvent e) { card.setColors(Theme.SURFACE, Theme.SURFACE, Theme.BORDER); }
      @Override public void mouseClicked(MouseEvent e) { openPlayer(item); }
    });
    return card;
  }

  private JComponent buildPosterCard(MediaCatalog.MediaCard item) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(16, item.artTop(), item.artBottom(), Theme.BORDER) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        Shape clip = new RoundRectangle2D.Float(0, 0, w, h, 16, 16);
        g2.setClip(clip);
        g2.setPaint(new GradientPaint(0, 0, item.artTop(), w, h, item.artBottom()));
        g2.fillRect(0, 0, w, h);
        g2.setColor(new Color(255, 255, 255, 20));
        g2.setStroke(new BasicStroke(1.8f));
        g2.drawOval(-20, 34, w + 40, 86);
        g2.setPaint(new GradientPaint(0, h * 0.45f, new Color(8, 10, 16, 0), 0, h, new Color(8, 10, 16, 244)));
        g2.fillRect(0, 0, w, h);
        g2.setClip(null);
        g2.dispose();
        super.paintComponent(g);
      }
    };
    card.setLayout(new BorderLayout());
    card.setPreferredSize(new Dimension(170, 252));
    card.setBorder(new EmptyBorder(10, 10, 12, 10));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    JPanel topRow = new JPanel(new BorderLayout());
    topRow.setOpaque(false);
    topRow.add(Theme.badge(item.quality(), new Color(8, 10, 16, 185), Color.WHITE), BorderLayout.WEST);
    topRow.add(Theme.badge("★ " + item.rating(), new Color(8, 10, 16, 185), Theme.GOLD_BRIGHT), BorderLayout.EAST);

    JPanel bottom = new JPanel();
    bottom.setOpaque(false);
    bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
    JLabel title = new JLabel(item.title());
    title.setFont(Theme.font(Font.BOLD, 14.5f));
    title.setForeground(Color.WHITE);
    JLabel sub = new JLabel(item.year() + "  ·  " + item.type() + (watchedIds.contains(item.id()) ? "  ·  ✓" : ""));
    sub.setFont(Theme.font(Font.PLAIN, 12f));
    sub.setForeground(new Color(190, 200, 218));
    bottom.add(title);
    bottom.add(Box.createVerticalStrut(3));
    bottom.add(sub);

    card.add(topRow, BorderLayout.NORTH);
    card.add(bottom, BorderLayout.SOUTH);

    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { card.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), Theme.GOLD); }
      @Override public void mouseExited(MouseEvent e) { card.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), Theme.BORDER); }
      @Override public void mouseClicked(MouseEvent e) { showDetailsPage(item, 1, null); }
    });
    card.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), Theme.BORDER);
    return card;
  }

  // =========================================================================
  // 4. FULL-SCREEN SPLIT-VIEW DETAILS + EPISODES + STREAM PICKER (Stremio Kai / Nuvio)
  // =========================================================================

  private void showDetailsPage(MediaCatalog.MediaCard item, int season, MediaCatalog.EpisodeItem selectedEpisode) {
    final String[] providerFilter = {"All"};
    final String[] epQuery = {""};

    JPanel backdrop = new JPanel(new BorderLayout()) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        g2.setPaint(new GradientPaint(0, 0, Theme.BG, w, h * 0.35f, item.artTop()));
        g2.fillRect(0, 0, w, h);
        g2.setPaint(new GradientPaint(0, 0, new Color(6, 7, 10, 232), w * 0.55f, 0, new Color(6, 7, 10, 120)));
        g2.fillRect(0, 0, w, h);
        g2.setPaint(new GradientPaint(0, h * 0.45f, new Color(6, 7, 10, 0), 0, h, new Color(6, 7, 10, 245)));
        g2.fillRect(0, 0, w, h);
        g2.dispose();
      }
    };
    backdrop.setBorder(new EmptyBorder(18, 28, 24, 28));

    // Top Back bar + Nuvio-style per-title Metadata Provider Picker
    JPanel topBar = new JPanel(new BorderLayout());
    topBar.setOpaque(false);
    Theme.PillButton backBtn = new Theme.PillButton("←  Back", Theme.PillButton.Style.GLASS);
    backBtn.setForeground(Color.WHITE);
    backBtn.addActionListener(e -> navigateTo(activePage));
    topBar.add(backBtn, BorderLayout.WEST);

    String curMetaProv = activeMetadataProviderFor(item);
    String curMetaLang = prefs.getProperty("meta.language", "en-US");
    Theme.PillButton metaPickerBtn = new Theme.PillButton("Metadata: " + curMetaProv + " (" + curMetaLang + ")  ▾", Theme.PillButton.Style.GLASS);
    metaPickerBtn.setForeground(Color.WHITE);
    metaPickerBtn.setToolTipText("Pick or override metadata provider for this title");
    metaPickerBtn.addActionListener(e -> {
      List<String> opts = new ArrayList<>();
      opts.add("Auto (Use Settings Default)");
      for (String p : MediaCatalog.METADATA_PROVIDERS) opts.add(p);
      Object picked = JOptionPane.showInputDialog(
          frame,
          "Choose metadata provider for \"" + item.title() + "\":",
          "Metadata Picker",
          JOptionPane.PLAIN_MESSAGE,
          null,
          opts.toArray(),
          curMetaProv
      );
      if (picked != null) {
        String s = String.valueOf(picked);
        if (s.startsWith("Auto")) {
          prefs.remove("meta.override." + item.id());
        } else {
          prefs.setProperty("meta.override." + item.id(), s);
        }
        savePrefs();
        showDetailsPage(item, season, selectedEpisode);
      }
    });
    topBar.add(metaPickerBtn, BorderLayout.EAST);
    backdrop.add(topBar, BorderLayout.NORTH);

    // Split body: Left metadata + Cast + Actions | Right Episodes or Stream Sources
    JPanel split = new JPanel(new GridLayout(1, 2, 32, 0));
    split.setOpaque(false);
    split.setBorder(new EmptyBorder(20, 0, 0, 0));

    // LEFT COLUMN
    JPanel leftCol = new JPanel();
    leftCol.setOpaque(false);
    leftCol.setLayout(new BoxLayout(leftCol, BoxLayout.Y_AXIS));

    JLabel titleLbl = new JLabel(item.title());
    titleLbl.setFont(Theme.font(Font.BOLD, 44f));
    titleLbl.setForeground(Color.WHITE);
    titleLbl.setAlignmentX(Component.LEFT_ALIGNMENT);
    leftCol.add(titleLbl);
    leftCol.add(Box.createVerticalStrut(10));

    JPanel metaPills = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    metaPills.setOpaque(false);
    metaPills.setAlignmentX(Component.LEFT_ALIGNMENT);
    metaPills.add(Theme.badge(item.duration(), new Color(255, 255, 255, 20), Color.WHITE));
    metaPills.add(Theme.badge(String.valueOf(item.year()), new Color(255, 255, 255, 20), Color.WHITE));
    metaPills.add(Theme.badge("★ " + item.rating() + " IMDb", new Color(212, 163, 83, 55), Theme.GOLD_BRIGHT));
    if (Boolean.parseBoolean(prefs.getProperty("meta.mdblistRatings", "true"))) {
      metaPills.add(Theme.badge("🍅 91% RT", new Color(235, 92, 108, 45), new Color(255, 168, 178)));
      metaPills.add(Theme.badge("MC 84", new Color(56, 201, 142, 42), Theme.EMERALD));
    }
    metaPills.add(Theme.badge(item.quality(), new Color(96, 146, 255, 48), Theme.INDIGO));
    metaPills.add(Theme.badge(curMetaProv, new Color(255, 255, 255, 16), new Color(215, 224, 240)));
    leftCol.add(metaPills);
    leftCol.add(Box.createVerticalStrut(16));

    // Genres
    JLabel gHead = new JLabel("GENRES");
    gHead.setFont(Theme.font(Font.BOLD, 11f));
    gHead.setForeground(new Color(165, 178, 202));
    gHead.setAlignmentX(Component.LEFT_ALIGNMENT);
    leftCol.add(gHead);
    leftCol.add(Box.createVerticalStrut(6));
    JPanel genreRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    genreRow.setOpaque(false);
    genreRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    genreRow.add(Theme.badge(item.genre(), new Color(255, 255, 255, 18), Color.WHITE));
    genreRow.add(Theme.badge(item.type(), new Color(255, 255, 255, 18), Color.WHITE));
    genreRow.add(Theme.badge("Open Cinema", new Color(255, 255, 255, 18), Color.WHITE));
    leftCol.add(genreRow);
    leftCol.add(Box.createVerticalStrut(16));

    // Cast row with circular initials (Nuvio / Stremio Kai style)
    JLabel cHead = new JLabel("CAST");
    cHead.setFont(Theme.font(Font.BOLD, 11f));
    cHead.setForeground(new Color(165, 178, 202));
    cHead.setAlignmentX(Component.LEFT_ALIGNMENT);
    leftCol.add(cHead);
    leftCol.add(Box.createVerticalStrut(8));
    JPanel castRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 4));
    castRow.setOpaque(false);
    castRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (String member : MediaCatalog.castFor(item)) {
      JPanel chip = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
      chip.setOpaque(false);
      chip.add(smallProfileAvatar(member, 26, false));
      JLabel mLbl = new JLabel(member);
      mLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
      mLbl.setForeground(new Color(225, 232, 245));
      chip.add(mLbl);
      castRow.add(chip);
    }
    leftCol.add(castRow);
    leftCol.add(Box.createVerticalStrut(16));

    // Synopsis
    JLabel sHead = new JLabel("SUMMARY");
    sHead.setFont(Theme.font(Font.BOLD, 11f));
    sHead.setForeground(new Color(165, 178, 202));
    sHead.setAlignmentX(Component.LEFT_ALIGNMENT);
    leftCol.add(sHead);
    leftCol.add(Box.createVerticalStrut(6));
    JTextArea syn = new JTextArea(item.synopsis());
    syn.setEditable(false);
    syn.setOpaque(false);
    syn.setLineWrap(true);
    syn.setWrapStyleWord(true);
    syn.setForeground(new Color(220, 228, 240));
    syn.setFont(Theme.font(Font.PLAIN, 14.5f));
    syn.setMaximumSize(new Dimension(560, 110));
    syn.setAlignmentX(Component.LEFT_ALIGNMENT);
    leftCol.add(syn);
    leftCol.add(Box.createVerticalStrut(24));

    // Bottom Actions
    JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    actionRow.setOpaque(false);
    actionRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    String playLabel = selectedEpisode != null
        ? "▶  Play " + selectedEpisode.code()
        : "▶  Play " + (item.episodeCode() != null ? item.episodeCode() : "Now");
    Theme.PillButton playNow = new Theme.PillButton(playLabel, Theme.PillButton.Style.PRIMARY_GOLD);
    playNow.addActionListener(e -> openPlayer(item));

    boolean inLib = libraryIds.contains(item.id());
    Theme.CircleIconButton libBtn = new Theme.CircleIconButton(inLib ? "✓" : "＋", "Toggle Library", 42);
    libBtn.setActive(inLib);
    libBtn.addActionListener(e -> {
      if (libraryIds.contains(item.id())) {
        libraryIds.remove(item.id());
        libBtn.setText("＋");
        libBtn.setActive(false);
      } else {
        libraryIds.add(item.id());
        libBtn.setText("✓");
        libBtn.setActive(true);
      }
      saveLibrary();
    });

    boolean isWatched = watchedIds.contains(item.id());
    Theme.CircleIconButton watchBtn = new Theme.CircleIconButton("◉", isWatched ? "Marked Watched" : "Mark as Watched", 42);
    watchBtn.setActive(isWatched);
    watchBtn.addActionListener(e -> {
      if (watchedIds.contains(item.id())) {
        watchedIds.remove(item.id());
        watchBtn.setActive(false);
      } else {
        watchedIds.add(item.id());
        watchBtn.setActive(true);
      }
    });

    actionRow.add(playNow);
    actionRow.add(libBtn);
    actionRow.add(watchBtn);
    leftCol.add(actionRow);

    // RIGHT COLUMN (Frosted translucent panel: Episodes OR Stream Sources)
    Theme.RoundedPanel rightPanel = new Theme.RoundedPanel(
        20,
        new Color(14, 16, 24, 215),
        new Color(10, 12, 18, 225),
        new Color(255, 255, 255, 34)
    );
    rightPanel.setLayout(new BorderLayout(0, 12));
    rightPanel.setBorder(new EmptyBorder(18, 18, 18, 18));

    boolean isSeries = "Series".equalsIgnoreCase(item.type());
    boolean showStreams = !isSeries || selectedEpisode != null;

    if (!showStreams) {
      // SERIES EPISODE PICKER (Stremio Kai style)
      JPanel epHeader = new JPanel();
      epHeader.setOpaque(false);
      epHeader.setLayout(new BoxLayout(epHeader, BoxLayout.Y_AXIS));

      JPanel seasonBar = new JPanel(new BorderLayout(8, 0));
      seasonBar.setOpaque(false);
      Theme.PillButton prevSeason = new Theme.PillButton("‹ Prev", Theme.PillButton.Style.OUTLINE);
      prevSeason.setBorder(new EmptyBorder(6, 12, 6, 12));
      prevSeason.setForeground(Color.WHITE);
      prevSeason.setEnabled(season > 1);
      prevSeason.addActionListener(e -> showDetailsPage(item, Math.max(1, season - 1), null));

      JLabel seasonTitle = new JLabel("Season " + season, SwingConstants.CENTER);
      seasonTitle.setFont(Theme.font(Font.BOLD, 16f));
      seasonTitle.setForeground(Color.WHITE);

      Theme.PillButton nextSeason = new Theme.PillButton("Next ›", Theme.PillButton.Style.OUTLINE);
      nextSeason.setBorder(new EmptyBorder(6, 12, 6, 12));
      nextSeason.setForeground(Color.WHITE);
      nextSeason.setEnabled(season < 3);
      nextSeason.addActionListener(e -> showDetailsPage(item, season + 1, null));

      seasonBar.add(prevSeason, BorderLayout.WEST);
      seasonBar.add(seasonTitle, BorderLayout.CENTER);
      seasonBar.add(nextSeason, BorderLayout.EAST);
      epHeader.add(seasonBar);
      epHeader.add(Box.createVerticalStrut(10));

      JPanel epListHolder = new JPanel();
      epListHolder.setOpaque(false);
      epListHolder.setLayout(new BoxLayout(epListHolder, BoxLayout.Y_AXIS));

      Runnable fillEpisodes = () -> {
        epListHolder.removeAll();
        String q = epQuery[0].toLowerCase();
        for (MediaCatalog.EpisodeItem ep : MediaCatalog.episodesFor(item, season)) {
          if (!q.isEmpty() && !ep.title().toLowerCase().contains(q) && !ep.code().toLowerCase().contains(q)) {
            continue;
          }
          Theme.RoundedPanel epCard = new Theme.RoundedPanel(14, new Color(255, 255, 255, 14), new Color(255, 255, 255, 10), new Color(255, 255, 255, 24));
          epCard.setLayout(new BorderLayout(14, 0));
          epCard.setBorder(new EmptyBorder(10, 12, 10, 12));
          epCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 90));
          epCard.setAlignmentX(Component.LEFT_ALIGNMENT);
          epCard.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

          // Thumbnail tile
          JComponent thumb = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
              Graphics2D g2 = (Graphics2D) g.create();
              Theme.enableAA(g2);
              g2.setPaint(new GradientPaint(0, 0, item.artTop(), getWidth(), getHeight(), item.artBottom()));
              g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
              g2.setColor(Color.WHITE);
              g2.setFont(Theme.font(Font.BOLD, 12f));
              g2.drawString(ep.code(), 10, getHeight() - 10);
              g2.dispose();
            }
          };
          thumb.setPreferredSize(new Dimension(112, 66));

          JPanel epMeta = new JPanel();
          epMeta.setOpaque(false);
          epMeta.setLayout(new BoxLayout(epMeta, BoxLayout.Y_AXIS));
          JLabel epName = new JLabel(ep.episode() + ". " + ep.title());
          epName.setFont(Theme.font(Font.BOLD, 14f));
          epName.setForeground(Color.WHITE);
          JLabel epSub = new JLabel(ep.airDate() + "  ·  " + ep.duration());
          epSub.setFont(Theme.font(Font.PLAIN, 11.5f));
          epSub.setForeground(new Color(175, 188, 210));
          JLabel epDesc = new JLabel(ep.overview());
          epDesc.setFont(Theme.font(Font.PLAIN, 12f));
          epDesc.setForeground(new Color(195, 205, 222));
          epMeta.add(epName);
          epMeta.add(Box.createVerticalStrut(3));
          epMeta.add(epSub);
          epMeta.add(Box.createVerticalStrut(4));
          epMeta.add(epDesc);

          epCard.add(thumb, BorderLayout.WEST);
          epCard.add(epMeta, BorderLayout.CENTER);
          if (ep.watched()) {
            JPanel badgeWrap = new JPanel(new GridBagLayout());
            badgeWrap.setOpaque(false);
            badgeWrap.add(Theme.badge("Watched", Theme.GOLD, Theme.NAVY_TEXT));
            epCard.add(badgeWrap, BorderLayout.EAST);
          }

          epCard.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
              epCard.setColors(new Color(255, 255, 255, 24), new Color(255, 255, 255, 18), Theme.GOLD);
            }
            @Override public void mouseExited(MouseEvent e) {
              epCard.setColors(new Color(255, 255, 255, 14), new Color(255, 255, 255, 10), new Color(255, 255, 255, 24));
            }
            @Override public void mouseClicked(MouseEvent e) {
              showDetailsPage(item, season, ep);
            }
          });
          epListHolder.add(epCard);
          epListHolder.add(Box.createVerticalStrut(8));
        }
        epListHolder.revalidate();
        epListHolder.repaint();
      };

      Theme.RoundedPanel epSearchWrap = new Theme.RoundedPanel(10, new Color(255, 255, 255, 12), new Color(255, 255, 255, 12), new Color(255, 255, 255, 28));
      epSearchWrap.setLayout(new BorderLayout());
      epSearchWrap.setBorder(new EmptyBorder(6, 12, 6, 12));
      JTextField epSearch = new JTextField();
      epSearch.setOpaque(false);
      epSearch.setBorder(BorderFactory.createEmptyBorder());
      epSearch.setForeground(Color.WHITE);
      epSearch.setCaretColor(Theme.GOLD);
      epSearch.setToolTipText("Search episodes...");
      epSearch.getDocument().addDocumentListener(new DocumentListener() {
        private void go() { epQuery[0] = epSearch.getText().trim(); fillEpisodes.run(); }
        @Override public void insertUpdate(DocumentEvent e) { go(); }
        @Override public void removeUpdate(DocumentEvent e) { go(); }
        @Override public void changedUpdate(DocumentEvent e) { go(); }
      });
      epSearchWrap.add(epSearch, BorderLayout.CENTER);
      epHeader.add(epSearchWrap);

      fillEpisodes.run();
      rightPanel.add(epHeader, BorderLayout.NORTH);
      rightPanel.add(Theme.modernScroll(epListHolder, false), BorderLayout.CENTER);
    } else {
      // STREAM SOURCES PANEL (Stremio Kai / Nuvio style)
      JPanel streamHeader = new JPanel();
      streamHeader.setOpaque(false);
      streamHeader.setLayout(new BoxLayout(streamHeader, BoxLayout.Y_AXIS));

      JPanel headRow = new JPanel(new BorderLayout());
      headRow.setOpaque(false);
      headRow.setAlignmentX(Component.LEFT_ALIGNMENT);
      if (isSeries && selectedEpisode != null) {
        Theme.PillButton backToEps = new Theme.PillButton("‹  Episodes · " + selectedEpisode.code() + " " + selectedEpisode.title(), Theme.PillButton.Style.OUTLINE);
        backToEps.setBorder(new EmptyBorder(6, 14, 6, 14));
        backToEps.setForeground(Color.WHITE);
        backToEps.addActionListener(e -> showDetailsPage(item, season, null));
        headRow.add(backToEps, BorderLayout.WEST);
      } else {
        JLabel sTitle = new JLabel("Available Streams");
        sTitle.setFont(Theme.font(Font.BOLD, 16f));
        sTitle.setForeground(Color.WHITE);
        headRow.add(sTitle, BorderLayout.WEST);
      }
      streamHeader.add(headRow);
      streamHeader.add(Box.createVerticalStrut(10));

      JPanel streamList = new JPanel();
      streamList.setOpaque(false);
      streamList.setLayout(new BoxLayout(streamList, BoxLayout.Y_AXIS));

      JPanel filterPills = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
      filterPills.setOpaque(false);
      filterPills.setAlignmentX(Component.LEFT_ALIGNMENT);

      List<MediaCatalog.StreamSource> allStreams = MediaCatalog.streamsFor(
          item, selectedEpisode != null ? selectedEpisode.code() : null
      );

      Runnable[] renderStreamsRef = new Runnable[1];
      renderStreamsRef[0] = () -> {
        streamList.removeAll();
        for (MediaCatalog.StreamSource src : allStreams) {
          if (!"All".equals(providerFilter[0]) && !src.provider().equalsIgnoreCase(providerFilter[0])) {
            continue;
          }
          Theme.RoundedPanel sCard = new Theme.RoundedPanel(14, new Color(255, 255, 255, 14), new Color(255, 255, 255, 10), new Color(255, 255, 255, 26));
          sCard.setLayout(new BorderLayout(14, 0));
          sCard.setBorder(new EmptyBorder(12, 14, 12, 14));
          sCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 88));
          sCard.setAlignmentX(Component.LEFT_ALIGNMENT);
          sCard.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

          // Left provider + quality column
          JPanel leftTag = new JPanel();
          leftTag.setOpaque(false);
          leftTag.setLayout(new BoxLayout(leftTag, BoxLayout.Y_AXIS));
          leftTag.setPreferredSize(new Dimension(96, 60));
          JLabel prov = new JLabel(src.provider());
          prov.setFont(Theme.font(Font.BOLD, 12f));
          prov.setForeground(Theme.GOLD_BRIGHT);
          JLabel qual = new JLabel(src.quality());
          qual.setFont(Theme.font(Font.BOLD, 14f));
          qual.setForeground(Color.WHITE);
          leftTag.add(prov);
          leftTag.add(Box.createVerticalStrut(4));
          leftTag.add(qual);

          // Center release details
          JPanel info = new JPanel();
          info.setOpaque(false);
          info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
          JLabel nameLbl = new JLabel(src.title());
          nameLbl.setFont(Theme.font(Font.BOLD, 13f));
          nameLbl.setForeground(Color.WHITE);
          JLabel detLbl = new JLabel(src.details());
          detLbl.setFont(Theme.font(Font.PLAIN, 11.5f));
          detLbl.setForeground(new Color(175, 188, 210));
          String stats = "💾 " + src.size() + (src.seeders() > 0 ? "   ·   👤 " + src.seeders() : "   ·   Direct");
          JLabel statLbl = new JLabel(stats);
          statLbl.setFont(Theme.font(Font.BOLD, 11.5f));
          statLbl.setForeground(Theme.EMERALD);
          info.add(nameLbl);
          info.add(Box.createVerticalStrut(3));
          info.add(detLbl);
          info.add(Box.createVerticalStrut(3));
          info.add(statLbl);

          sCard.add(leftTag, BorderLayout.WEST);
          sCard.add(info, BorderLayout.CENTER);
          sCard.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
              sCard.setColors(new Color(255, 255, 255, 24), new Color(255, 255, 255, 18), Theme.GOLD);
            }
            @Override public void mouseExited(MouseEvent e) {
              sCard.setColors(new Color(255, 255, 255, 14), new Color(255, 255, 255, 10), new Color(255, 255, 255, 26));
            }
            @Override public void mouseClicked(MouseEvent e) { openPlayer(item); }
          });
          streamList.add(sCard);
          streamList.add(Box.createVerticalStrut(8));
        }
        streamList.revalidate();
        streamList.repaint();
      };

      for (String pf : List.of("All", "Open Cinema", "Torrentio", "Jellyfin")) {
        Theme.PillButton pb = new Theme.PillButton(pf, pf.equals(providerFilter[0]) ? Theme.PillButton.Style.PRIMARY_GOLD : Theme.PillButton.Style.OUTLINE);
        pb.setBorder(new EmptyBorder(5, 14, 5, 14));
        pb.setFont(Theme.font(Font.BOLD, 12f));
        if (!pf.equals(providerFilter[0])) pb.setForeground(Color.WHITE);
        pb.addActionListener(e -> {
          providerFilter[0] = pf;
          for (Component c : filterPills.getComponents()) {
            if (c instanceof JButton b) {
              boolean active = b.getText().equals(pf);
              b.setForeground(active ? Theme.GOLD_BRIGHT : Color.WHITE);
            }
          }
          renderStreamsRef[0].run();
        });
        filterPills.add(pb);
      }
      streamHeader.add(filterPills);
      renderStreamsRef[0].run();

      rightPanel.add(streamHeader, BorderLayout.NORTH);
      rightPanel.add(Theme.modernScroll(streamList, false), BorderLayout.CENTER);
    }

    split.add(Theme.modernScroll(leftCol, false));
    split.add(rightPanel);
    backdrop.add(split, BorderLayout.CENTER);

    pageHost.add(backdrop, "Details");
    pageCards.show(pageHost, "Details");
    pageHost.revalidate();
    pageHost.repaint();
  }

  private void openPlayer(MediaCatalog.MediaCard item) {
    if (activePlayer != null) activePlayer.stopTimer();
    activePlayer = new PlayerOverlay(item, prefs, () -> showShell());
    frame.setContentPane(activePlayer);
    frame.revalidate();
    frame.repaint();
  }

  // =========================================================================
  // 5. DISCOVER / LIBRARY (with Sort Pills) / MONTHLY GRID CALENDAR / IPTV / ADD-ONS
  // =========================================================================

  private JComponent buildDiscoverPage() {
    JPanel root = new JPanel(new BorderLayout(0, 16));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(6, 24, 24, 24));

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    top.add(sectionHeader("Discover", "Browse catalogs across movies, series, and installed add-ons"));
    top.add(Box.createVerticalStrut(12));

    JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    filterBar.setOpaque(false);
    filterBar.setAlignmentX(Component.LEFT_ALIGNMENT);
    String[] filters = {"All", "Movie", "Series", "Sci-Fi", "Fantasy", "Animation", "Action", "Comedy"};
    for (String f : filters) {
      Theme.PillButton pill = new Theme.PillButton(
          f,
          f.equals(discoverFilter) ? Theme.PillButton.Style.PRIMARY_GOLD : Theme.PillButton.Style.SUBTLE
      );
      pill.setBorder(new EmptyBorder(7, 16, 7, 16));
      pill.addActionListener(e -> {
        discoverFilter = f;
        rebuildDiscoverPage();
      });
      filterBar.add(pill);
    }
    top.add(filterBar);

    JPanel grid = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 16));
    grid.setOpaque(false);
    String q = searchQuery.toLowerCase();
    for (MediaCatalog.MediaCard item : MediaCatalog.CATALOG) {
      boolean matchesFilter = "All".equals(discoverFilter)
          || item.type().equalsIgnoreCase(discoverFilter)
          || item.genre().equalsIgnoreCase(discoverFilter);
      boolean matchesQuery = q.isEmpty()
          || item.title().toLowerCase().contains(q)
          || item.genre().toLowerCase().contains(q)
          || item.synopsis().toLowerCase().contains(q);
      if (matchesFilter && matchesQuery) {
        grid.add(buildPosterCard(item));
      }
    }
    if (grid.getComponentCount() == 0) {
      JLabel empty = new JLabel("No titles match \"" + searchQuery + "\" under " + discoverFilter + ".");
      empty.setFont(Theme.font(Font.PLAIN, 15f));
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setBorder(new EmptyBorder(24, 8, 0, 0));
      grid.add(empty);
    }

    root.add(top, BorderLayout.NORTH);
    root.add(Theme.modernScroll(grid, false), BorderLayout.CENTER);
    return root;
  }

  private JComponent buildLibraryPage() {
    JPanel root = new JPanel(new BorderLayout(0, 14));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(6, 24, 24, 24));

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    top.add(sectionHeader("Library · " + profile, "Unified Watchlist, Local, Jellyfin & Kodi items"));
    top.add(Box.createVerticalStrut(12));

    // Stremio Kai-style category dropdown + sort pill bar
    JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
    bar.setOpaque(false);
    bar.setAlignmentX(Component.LEFT_ALIGNMENT);

    JComboBox<String> typeBox = styledCombo(new String[]{"All", "Movies", "Series"}, libraryTypeFilter, v -> {
      libraryTypeFilter = v;
      navigateTo("Library");
    });
    typeBox.setPreferredSize(new Dimension(112, 34));
    bar.add(typeBox);
    bar.add(Box.createHorizontalStrut(6));

    String[] sorts = {"Last Watched", "A-Z", "Z-A", "Most Watched", "Watched", "Not Watched"};
    for (String s : sorts) {
      Theme.PillButton pill = new Theme.PillButton(
          s,
          s.equals(librarySort) ? Theme.PillButton.Style.PRIMARY_GOLD : Theme.PillButton.Style.SUBTLE
      );
      pill.setBorder(new EmptyBorder(7, 15, 7, 15));
      pill.setFont(Theme.font(Font.BOLD, 12.5f));
      pill.addActionListener(e -> {
        librarySort = s;
        navigateTo("Library");
      });
      bar.add(pill);
    }
    top.add(bar);

    List<MediaCatalog.MediaCard> items = new ArrayList<>();
    for (MediaCatalog.MediaCard item : MediaCatalog.CATALOG) {
      if (!libraryIds.contains(item.id())) continue;
      if ("Movies".equals(libraryTypeFilter) && !"Movie".equalsIgnoreCase(item.type())) continue;
      if ("Series".equals(libraryTypeFilter) && !"Series".equalsIgnoreCase(item.type())) continue;
      if ("Watched".equals(librarySort) && !watchedIds.contains(item.id())) continue;
      if ("Not Watched".equals(librarySort) && watchedIds.contains(item.id())) continue;
      items.add(item);
    }
    switch (librarySort) {
      case "A-Z" -> items.sort(Comparator.comparing(MediaCatalog.MediaCard::title));
      case "Z-A" -> items.sort(Comparator.comparing(MediaCatalog.MediaCard::title).reversed());
      case "Most Watched" -> items.sort(Comparator.comparingDouble(MediaCatalog.MediaCard::progress).reversed());
      default -> {}
    }

    JPanel grid = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 16));
    grid.setOpaque(false);
    for (MediaCatalog.MediaCard item : items) {
      grid.add(buildPosterCard(item));
    }
    if (grid.getComponentCount() == 0) {
      JLabel empty = new JLabel("No items match this filter in " + profile + "'s library.");
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setFont(Theme.font(Font.PLAIN, 14.5f));
      empty.setBorder(new EmptyBorder(24, 8, 0, 0));
      grid.add(empty);
    }

    root.add(top, BorderLayout.NORTH);
    root.add(Theme.modernScroll(grid, false), BorderLayout.CENTER);
    return root;
  }

  /** Stremio Kai-style 7-column monthly grid calendar with release badges placed on air dates. */
  private JComponent buildCalendarPage() {
    JPanel root = new JPanel(new BorderLayout(0, 14));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(6, 24, 24, 24));

    // Centered < Prev | Month Year | Next > header
    JPanel header = new JPanel(new BorderLayout());
    header.setOpaque(false);
    header.add(sectionHeader("Calendar", "Upcoming episode air dates (syncs with Trakt when connected)"), BorderLayout.WEST);

    JPanel monthNav = new JPanel(new FlowLayout(FlowLayout.CENTER, 14, 0));
    monthNav.setOpaque(false);
    YearMonth prevM = calendarMonth.minusMonths(1);
    YearMonth nextM = calendarMonth.plusMonths(1);

    Theme.PillButton prevBtn = new Theme.PillButton("‹  " + prevM.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH), Theme.PillButton.Style.SUBTLE);
    prevBtn.setBorder(new EmptyBorder(7, 14, 7, 14));
    prevBtn.addActionListener(e -> { calendarMonth = prevM; pageHost.add(buildCalendarPage(), "Calendar"); navigateTo("Calendar"); });

    JLabel monthLbl = new JLabel(
        calendarMonth.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + "  " + calendarMonth.getYear()
    );
    monthLbl.setFont(Theme.font(Font.BOLD, 20f));
    monthLbl.setForeground(Theme.TEXT);

    Theme.PillButton nextBtn = new Theme.PillButton(nextM.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + "  ›", Theme.PillButton.Style.SUBTLE);
    nextBtn.setBorder(new EmptyBorder(7, 14, 7, 14));
    nextBtn.addActionListener(e -> { calendarMonth = nextM; pageHost.add(buildCalendarPage(), "Calendar"); navigateTo("Calendar"); });

    monthNav.add(prevBtn);
    monthNav.add(monthLbl);
    monthNav.add(nextBtn);
    header.add(monthNav, BorderLayout.EAST);

    // Map calendar slots onto actual LocalDate days relative to today
    LocalDate today = LocalDate.now();
    Map<LocalDate, List<MediaCatalog.CalendarSlot>> byDate = new LinkedHashMap<>();
    for (MediaCatalog.CalendarSlot slot : MediaCatalog.CALENDAR) {
      LocalDate date = today.plusDays(slot.dayOffset());
      byDate.computeIfAbsent(date, k -> new ArrayList<>()).add(slot);
    }

    JPanel calContainer = new JPanel(new BorderLayout(0, 8));
    calContainer.setOpaque(false);

    // Weekday header row (Monday..Sunday)
    JPanel daysHeader = new JPanel(new GridLayout(1, 7, 6, 0));
    daysHeader.setOpaque(false);
    for (DayOfWeek dow : DayOfWeek.values()) {
      JLabel dLbl = new JLabel(dow.getDisplayName(TextStyle.FULL, Locale.ENGLISH), SwingConstants.CENTER);
      dLbl.setFont(Theme.font(Font.BOLD, 12.5f));
      dLbl.setForeground(Theme.TEXT_MUTED);
      daysHeader.add(dLbl);
    }
    calContainer.add(daysHeader, BorderLayout.NORTH);

    // 6-row x 7-col grid
    JPanel grid = new JPanel(new GridLayout(6, 7, 6, 6));
    grid.setOpaque(false);

    LocalDate firstOfMonth = calendarMonth.atDay(1);
    int leadEmpty = firstOfMonth.getDayOfWeek().getValue() - 1; // Monday=1 -> 0
    LocalDate gridStart = firstOfMonth.minusDays(leadEmpty);

    for (int cellIdx = 0; cellIdx < 42; cellIdx++) {
      LocalDate d = gridStart.plusDays(cellIdx);
      boolean inMonth = d.getMonth() == calendarMonth.getMonth();
      boolean isToday = d.equals(today);

      Theme.RoundedPanel cell = new Theme.RoundedPanel(
          10,
          inMonth ? Theme.SURFACE : Theme.blend(Theme.BG, Theme.SURFACE, 0.35f),
          inMonth ? Theme.SURFACE : Theme.blend(Theme.BG, Theme.SURFACE, 0.35f),
          isToday ? Theme.GOLD : Theme.BORDER
      );
      cell.setLayout(new BorderLayout(0, 4));
      cell.setBorder(new EmptyBorder(8, 8, 8, 8));

      JLabel num = new JLabel(String.valueOf(d.getDayOfMonth()));
      num.setFont(Theme.font(isToday ? Font.BOLD : Font.PLAIN, 12.5f));
      num.setForeground(isToday ? Theme.GOLD_BRIGHT : (inMonth ? Theme.TEXT : Theme.TEXT_DIM));
      cell.add(num, BorderLayout.NORTH);

      List<MediaCatalog.CalendarSlot> slots = byDate.get(d);
      if (slots != null && !slots.isEmpty()) {
        JPanel slotCol = new JPanel();
        slotCol.setOpaque(false);
        slotCol.setLayout(new BoxLayout(slotCol, BoxLayout.Y_AXIS));
        for (MediaCatalog.CalendarSlot slot : slots) {
          Theme.RoundedPanel chip = new Theme.RoundedPanel(8, slot.accent(), slot.accent().darker(), null);
          chip.setLayout(new BorderLayout());
          chip.setBorder(new EmptyBorder(4, 6, 4, 6));
          chip.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
          JLabel sLbl = new JLabel(slot.showTitle() + " · " + slot.episodeCode());
          sLbl.setFont(Theme.font(Font.BOLD, 10.5f));
          sLbl.setForeground(Color.WHITE);
          chip.add(sLbl, BorderLayout.CENTER);
          chip.setToolTipText(slot.showTitle() + " " + slot.episodeCode() + " — " + slot.episodeTitle() + " (" + slot.airTime() + ")");
          chip.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
              MediaCatalog.CATALOG.stream()
                  .filter(c -> c.title().equalsIgnoreCase(slot.showTitle()))
                  .findFirst()
                  .ifPresent(card -> showDetailsPage(card, 1, null));
            }
          });
          slotCol.add(chip);
          slotCol.add(Box.createVerticalStrut(4));
        }
        cell.add(slotCol, BorderLayout.CENTER);
      }
      grid.add(cell);
    }
    calContainer.add(grid, BorderLayout.CENTER);

    root.add(header, BorderLayout.NORTH);
    root.add(calContainer, BorderLayout.CENTER);
    return root;
  }

  private JComponent buildIptvPage() {
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(6, 24, 28, 24));

    JPanel head = new JPanel(new BorderLayout());
    head.setOpaque(false);
    head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.add(sectionHeader("Live IPTV & EPG", "User-supplied M3U/M3U8 playlists and XMLTV guides"), BorderLayout.WEST);

    Theme.PillButton addBtn = new Theme.PillButton("＋  Add M3U Source", Theme.PillButton.Style.PRIMARY_GOLD);
    addBtn.addActionListener(e -> {
      String url = JOptionPane.showInputDialog(frame, "Enter M3U/M3U8 playlist URL (https://...):");
      if (url != null && (url.trim().startsWith("http://") || url.trim().startsWith("https://"))) {
        iptvChannels.add(new MediaCatalog.IptvItem("Custom M3U Stream", "User Playlist", "Live Stream", "EPG pending", url.trim()));
        rebuildPages();
        navigateTo("IPTV");
      }
    });
    head.add(addBtn, BorderLayout.EAST);
    content.add(head);
    content.add(Box.createVerticalStrut(18));

    for (MediaCatalog.IptvItem ch : iptvChannels) {
      Theme.RoundedPanel row = new Theme.RoundedPanel(16, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
      row.setLayout(new BorderLayout(16, 0));
      row.setBorder(new EmptyBorder(16, 20, 16, 20));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 84));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);

      JPanel info = new JPanel();
      info.setOpaque(false);
      info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
      JPanel titleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
      titleRow.setOpaque(false);
      JLabel name = new JLabel(ch.name());
      name.setFont(Theme.font(Font.BOLD, 15.5f));
      name.setForeground(Theme.TEXT);
      titleRow.add(name);
      titleRow.add(Theme.badge(ch.group(), new Color(96, 146, 255, 34), Theme.INDIGO));
      JLabel epg = new JLabel("Now: " + ch.nowPlaying() + "   ·   Next: " + ch.nextPlaying());
      epg.setFont(Theme.font(Font.PLAIN, 12.5f));
      epg.setForeground(Theme.TEXT_MUTED);
      epg.setBorder(new EmptyBorder(4, 8, 0, 0));
      info.add(titleRow);
      info.add(epg);

      Theme.PillButton watch = new Theme.PillButton("▶  Watch Live", Theme.PillButton.Style.OUTLINE);
      watch.addActionListener(e -> openPlayer(new MediaCatalog.MediaCard(
          "iptv", ch.name(), "Live", 2026, "LIVE", "HLS", ch.group(), "Live",
          ch.nowPlaying(), null, null, null, 0.0,
          new Color(28, 56, 86), Theme.BG, ch.streamUrl()
      )));
      row.add(info, BorderLayout.CENTER);
      row.add(watch, BorderLayout.EAST);
      content.add(row);
      content.add(Box.createVerticalStrut(10));
    }
    return Theme.modernScroll(content, false);
  }

  /** Stremio Kai-style Add-ons directory + Installed manager + "+ Add addon" modal. */
  private JComponent buildAddonsPage() {
    JPanel root = new JPanel(new BorderLayout(0, 14));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(6, 24, 24, 24));

    JPanel top = new JPanel(new BorderLayout(16, 10));
    top.setOpaque(false);

    JPanel leftBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    leftBar.setOpaque(false);
    for (String tab : List.of("Installed", "Web Sources", "Community", "Stremio Addons")) {
      Theme.PillButton pb = new Theme.PillButton(tab, tab.equals(addonTab) ? Theme.PillButton.Style.PRIMARY_GOLD : Theme.PillButton.Style.SUBTLE);
      pb.setBorder(new EmptyBorder(7, 16, 7, 16));
      pb.addActionListener(e -> {
        addonTab = tab;
        pageHost.add(buildAddonsPage(), "Add-ons");
        navigateTo("Add-ons");
      });
      leftBar.add(pb);
    }

    JPanel rightBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    rightBar.setOpaque(false);
    Theme.PillButton addAddonBtn = new Theme.PillButton(
        "Web Sources".equals(addonTab) ? "＋  Add Web Source" : "＋  Add addon",
        Theme.PillButton.Style.PRIMARY_GOLD
    );
    addAddonBtn.setBorder(new EmptyBorder(7, 16, 7, 16));
    addAddonBtn.addActionListener(e -> {
      if ("Web Sources".equals(addonTab)) openAddWebSourceModal(); else openAddAddonModal();
    });

    Theme.RoundedPanel sWrap = new Theme.RoundedPanel(999, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    sWrap.setLayout(new BorderLayout());
    sWrap.setBorder(new EmptyBorder(5, 14, 5, 14));
    sWrap.setPreferredSize(new Dimension(210, 34));
    JTextField sField = new JTextField(addonSearch);
    sField.setOpaque(false);
    sField.setBorder(BorderFactory.createEmptyBorder());
    sField.setForeground(Theme.TEXT);
    sField.setCaretColor(Theme.GOLD);
    sField.setToolTipText("Search addons...");
    sField.addActionListener(e -> {
      addonSearch = sField.getText().trim();
      pageHost.add(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    });
    sWrap.add(sField, BorderLayout.CENTER);

    rightBar.add(addAddonBtn);
    rightBar.add(sWrap);

    top.add(leftBar, BorderLayout.WEST);
    top.add(rightBar, BorderLayout.EAST);

    JPanel list = new JPanel();
    list.setOpaque(false);
    list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));

    String q = addonSearch.toLowerCase();
    if ("Web Sources".equals(addonTab)) {
      for (int i = 0; i < webSources.size(); i++) {
        final int idx = i;
        MediaCatalog.WebSourceItem src = webSources.get(i);
        boolean qMatch = q.isEmpty() || src.name().toLowerCase().contains(q) || src.category().toLowerCase().contains(q) || src.description().toLowerCase().contains(q);
        if (!qMatch) continue;

        Theme.RoundedPanel row = new Theme.RoundedPanel(16, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
        row.setLayout(new BorderLayout(16, 0));
        row.setBorder(new EmptyBorder(16, 20, 16, 20));
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 102));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);

        Theme.RoundedPanel iconTile = new Theme.RoundedPanel(14, Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.BORDER);
        iconTile.setLayout(new GridBagLayout());
        iconTile.setPreferredSize(new Dimension(54, 54));
        JLabel glyph = new JLabel("🌐");
        glyph.setFont(Theme.font(Font.BOLD, 20f));
        glyph.setForeground(Theme.GOLD);
        iconTile.add(glyph);

        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        JLabel title = new JLabel(src.name() + "   ·   " + src.url());
        title.setFont(Theme.font(Font.BOLD, 15f));
        title.setForeground(Theme.TEXT);
        JLabel desc = new JLabel(src.description());
        desc.setFont(Theme.font(Font.PLAIN, 12.5f));
        desc.setForeground(Theme.TEXT_MUTED);
        JPanel capRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
        capRow.setOpaque(false);
        capRow.add(Theme.badge(src.category(), Theme.SURFACE_ALT, Theme.GOLD_BRIGHT));
        capRow.add(Theme.badge(src.builtIn() ? "OPEN WEB" : "CUSTOM", new Color(56, 201, 142, 34), Theme.EMERALD));
        info.add(title);
        info.add(Box.createVerticalStrut(3));
        info.add(desc);
        info.add(capRow);

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 10));
        rightControls.setOpaque(false);
        Theme.PillButton openBtn = new Theme.PillButton("Open ↗", Theme.PillButton.Style.PRIMARY_GOLD);
        openBtn.setBorder(new EmptyBorder(7, 16, 7, 16));
        openBtn.addActionListener(e -> AutoUpdateClient.openUrl(src.url()));
        rightControls.add(openBtn);
        if (!src.builtIn()) {
          Theme.PillButton rmBtn = new Theme.PillButton("Remove", Theme.PillButton.Style.OUTLINE);
          rmBtn.setBorder(new EmptyBorder(6, 14, 6, 14));
          rmBtn.addActionListener(e -> {
            webSources.remove(idx);
            saveCustomWebSources();
            pageHost.add(buildAddonsPage(), "Add-ons");
            navigateTo("Add-ons");
          });
          rightControls.add(rmBtn);
        }

        row.add(iconTile, BorderLayout.WEST);
        row.add(info, BorderLayout.CENTER);
        row.add(rightControls, BorderLayout.EAST);
        list.add(row);
        list.add(Box.createVerticalStrut(10));
      }
    } else for (int i = 0; i < addons.size(); i++) {
      final int idx = i;
      MediaCatalog.AddonItem addon = addons.get(i);
      boolean tabMatch = "Installed".equals(addonTab) ? addon.installed() : addon.category().equalsIgnoreCase(addonTab);
      boolean qMatch = q.isEmpty() || addon.name().toLowerCase().contains(q) || addon.description().toLowerCase().contains(q);
      if (!tabMatch || !qMatch) continue;

      Theme.RoundedPanel row = new Theme.RoundedPanel(16, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
      row.setLayout(new BorderLayout(16, 0));
      row.setBorder(new EmptyBorder(16, 20, 16, 20));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 102));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);

      // Puzzle / addon icon tile
      Theme.RoundedPanel iconTile = new Theme.RoundedPanel(14, Theme.SURFACE_ALT, Theme.SURFACE_ALT, Theme.BORDER);
      iconTile.setLayout(new GridBagLayout());
      iconTile.setPreferredSize(new Dimension(54, 54));
      JLabel glyph = new JLabel("❖");
      glyph.setFont(Theme.font(Font.BOLD, 22f));
      glyph.setForeground(Theme.GOLD);
      iconTile.add(glyph);

      JPanel info = new JPanel();
      info.setOpaque(false);
      info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
      JLabel title = new JLabel(addon.name() + "   v" + addon.version());
      title.setFont(Theme.font(Font.BOLD, 15.5f));
      title.setForeground(Theme.TEXT);
      JLabel desc = new JLabel(addon.description());
      desc.setFont(Theme.font(Font.PLAIN, 12.5f));
      desc.setForeground(Theme.TEXT_MUTED);
      JPanel capRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
      capRow.setOpaque(false);
      for (String cap : addon.caps()) {
        capRow.add(Theme.badge(cap, Theme.SURFACE_ALT, Theme.GOLD_BRIGHT));
      }
      info.add(title);
      info.add(Box.createVerticalStrut(3));
      info.add(desc);
      info.add(capRow);

      JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 10));
      rightControls.setOpaque(false);
      if (addon.installed()) {
        rightControls.add(new Theme.ToggleSwitch(addon.enabled(), on ->
            addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), addon.category(), true, on))
        ));
        Theme.PillButton uninst = new Theme.PillButton("Uninstall", Theme.PillButton.Style.OUTLINE);
        uninst.setBorder(new EmptyBorder(6, 14, 6, 14));
        uninst.addActionListener(e -> {
          addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), "Community", false, false));
          pageHost.add(buildAddonsPage(), "Add-ons");
          navigateTo("Add-ons");
        });
        rightControls.add(uninst);
      } else {
        Theme.PillButton inst = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD);
        inst.setBorder(new EmptyBorder(7, 18, 7, 18));
        inst.addActionListener(e -> {
          addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), addon.category(), true, true));
          addonTab = "Installed";
          pageHost.add(buildAddonsPage(), "Add-ons");
          navigateTo("Add-ons");
        });
        rightControls.add(inst);
      }

      row.add(iconTile, BorderLayout.WEST);
      row.add(info, BorderLayout.CENTER);
      row.add(rightControls, BorderLayout.EAST);
      list.add(row);
      list.add(Box.createVerticalStrut(10));
    }

    root.add(top, BorderLayout.NORTH);
    root.add(Theme.modernScroll(list, false), BorderLayout.CENTER);
    return root;
  }

  private void openAddAddonModal() {
    JDialog dlg = new JDialog(frame, "Add addon", true);
    dlg.setSize(460, 210);
    dlg.setLocationRelativeTo(frame);

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(new EmptyBorder(22, 24, 20, 24));

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    JLabel h = new JLabel("Add addon");
    h.setFont(Theme.font(Font.BOLD, 18f));
    h.setForeground(Theme.TEXT);
    JLabel sub = new JLabel("Paste the HTTPS URL of a Stremio-compatible addon manifest.");
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    top.add(h);
    top.add(Box.createVerticalStrut(4));
    top.add(sub);

    JTextField urlField = new JTextField("https://");
    urlField.setBackground(Theme.SURFACE_ALT);
    urlField.setForeground(Theme.TEXT);
    urlField.setCaretColor(Theme.GOLD);
    urlField.setFont(Theme.font(Font.PLAIN, 13.5f));
    urlField.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1, true),
        new EmptyBorder(8, 12, 8, 12)
    ));

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.setBorder(new EmptyBorder(7, 18, 7, 18));
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton install = new Theme.PillButton("Install", Theme.PillButton.Style.PRIMARY_GOLD);
    install.setBorder(new EmptyBorder(7, 20, 7, 20));
    install.addActionListener(e -> {
      String u = urlField.getText().trim();
      if (!u.startsWith("https://") || u.length() <= 10) {
        showError("Please enter a valid https:// manifest URL.");
        return;
      }
      addons.add(new MediaCatalog.AddonItem("user." + addons.size(), "Custom Stremio Add-on", "1.0.0", u, List.of("NETWORK", "STREAM"), "Installed", true, true));
      addonTab = "Installed";
      dlg.dispose();
      pageHost.add(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    });
    footer.add(cancel);
    footer.add(install);

    body.add(top, BorderLayout.NORTH);
    body.add(urlField, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  private void openAddWebSourceModal() {
    JDialog dlg = new JDialog(frame, "Add Custom Web Source", true);
    dlg.setSize(480, 290);
    dlg.setLocationRelativeTo(frame);

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(new EmptyBorder(20, 24, 18, 24));

    JLabel heading = new JLabel("Add HTTPS Web Source");
    heading.setFont(Theme.font(Font.BOLD, 18f));
    heading.setForeground(Theme.TEXT);

    JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
    form.setOpaque(false);
    JTextField nameField = new JTextField();
    JTextField urlField = new JTextField("https://");
    JTextField catField = new JTextField("Web Media");
    JTextField descField = new JTextField("Personal HTTPS media source");
    form.add(new JLabel("Source Name:")); form.add(nameField);
    form.add(new JLabel("HTTPS URL:")); form.add(urlField);
    form.add(new JLabel("Category:")); form.add(catField);
    form.add(new JLabel("Description:")); form.add(descField);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Add Source", Theme.PillButton.Style.PRIMARY_GOLD);
    save.addActionListener(e -> {
      String name = sanitizeProfileName(nameField.getText());
      String url = urlField.getText().trim();
      String cat = sanitizeProfileName(catField.getText());
      String desc = sanitizeProfileName(descField.getText());
      if (name.isEmpty() || !url.startsWith("https://") || url.length() <= 10 || url.contains(" ")) {
        showError("Please enter a source name and valid https:// URL.");
        return;
      }
      String id = "custom." + System.currentTimeMillis();
      webSources.add(new MediaCatalog.WebSourceItem(
          id, name, url, cat.isEmpty() ? "Web Media" : cat,
          desc.isEmpty() ? "User-added HTTPS web source" : desc, false
      ));
      saveCustomWebSources();
      addonTab = "Web Sources";
      dlg.dispose();
      pageHost.add(buildAddonsPage(), "Add-ons");
      navigateTo("Add-ons");
    });
    footer.add(cancel);
    footer.add(save);

    body.add(heading, BorderLayout.NORTH);
    body.add(form, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  // =========================================================================
  // 6. TWO-COLUMN SETTINGS (Stremio Kai style: Left Section List + Right Pane)
  // =========================================================================

  private JComponent buildSettingsPage() {
    JPanel root = new JPanel(new BorderLayout(24, 0));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(8, 24, 24, 24));

    // Left settings section nav
    JPanel leftNav = new JPanel(new BorderLayout());
    leftNav.setOpaque(false);
    leftNav.setPreferredSize(new Dimension(216, 0));

    JPanel sections = new JPanel();
    sections.setOpaque(false);
    sections.setLayout(new BoxLayout(sections, BoxLayout.Y_AXIS));

    String[] names = {
        "General",
        "Appearance & Themes",
        "Metadata Picker",
        "Playback & Skip",
        "Integrations",
        "Player & HDR",
        "Backup & Updates"
    };
    for (String sec : names) {
      boolean act = sec.equals(activeSettingsSection);
      Theme.NavButton btn = new Theme.NavButton(act ? "•" : " ", sec);
      btn.setActive(act);
      btn.addActionListener(e -> {
        activeSettingsSection = sec;
        pageHost.add(buildSettingsPage(), "Settings");
        navigateTo("Settings");
      });
      sections.add(btn);
      sections.add(Box.createVerticalStrut(4));
    }
    leftNav.add(sections, BorderLayout.NORTH);

    JPanel verInfo = new JPanel();
    verInfo.setOpaque(false);
    verInfo.setLayout(new BoxLayout(verInfo, BoxLayout.Y_AXIS));
    verInfo.setBorder(new EmptyBorder(12, 16, 8, 8));
    JLabel v1 = new JLabel("CosmiStream v" + AutoUpdateClient.CURRENT_VERSION);
    v1.setFont(Theme.font(Font.BOLD, 11.5f));
    v1.setForeground(Theme.TEXT_MUTED);
    JLabel v2 = new JLabel("Package: " + AutoUpdateClient.detectMode());
    v2.setFont(Theme.font(Font.PLAIN, 11f));
    v2.setForeground(Theme.TEXT_DIM);
    verInfo.add(v1);
    verInfo.add(v2);
    leftNav.add(verInfo, BorderLayout.SOUTH);

    // Right settings content pane
    JPanel pane = new JPanel();
    pane.setOpaque(false);
    pane.setLayout(new BoxLayout(pane, BoxLayout.Y_AXIS));
    pane.setBorder(new EmptyBorder(0, 8, 28, 16));

    switch (activeSettingsSection) {
      case "Appearance & Themes" -> populateThemeSettings(pane);
      case "Metadata Picker" -> populateMetadataPickerSettings(pane);
      case "Playback & Skip" -> populatePlaybackSettings(pane);
      case "Integrations" -> populateIntegrationsSettings(pane);
      case "Player & HDR" -> populatePlayerSettings(pane);
      case "Backup & Updates" -> populateBackupUpdateSettings(pane);
      default -> populateGeneralSettings(pane);
    }

    root.add(leftNav, BorderLayout.WEST);
    root.add(Theme.modernScroll(pane, false), BorderLayout.CENTER);
    return root;
  }

  private void populateGeneralSettings(JPanel pane) {
    pane.add(sectionHeader("General", "Profile, layout & application basics"));
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel card = settingsCard("Account & Interface");
    JPanel profInfo = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    profInfo.setOpaque(false);
    profInfo.add(smallProfileAvatar(profile, 34, true));
    JLabel pLbl = new JLabel(profile + "  (Local Profile)");
    pLbl.setFont(Theme.font(Font.BOLD, 14f));
    pLbl.setForeground(Theme.TEXT);
    profInfo.add(pLbl);
    Theme.PillButton switchProf = new Theme.PillButton("Switch Profile", Theme.PillButton.Style.OUTLINE);
    switchProf.setBorder(new EmptyBorder(7, 16, 7, 16));
    switchProf.addActionListener(e -> chooseProfile());
    card.add(settingsRow("Active Profile", "Stored locally under ~/.config/cosmistream/", switchProf));

    String[] navOpts = {"Side Rail", "Top Bar"};
    card.add(settingsRow("Navigation Layout", "Choose between the slim left rail or top horizontal navigation bar", styledCombo(navOpts, prefs.getProperty("ui.navLayout", "Side Rail"), v -> {
      prefs.setProperty("ui.navLayout", v);
      savePrefs();
      showShell();
    })));

    card.add(settingsRow("Auto-check Updates on Startup", "Check CodeFloe releases automatically when CosmiStream launches", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("update.auto", "true")),
        on -> { prefs.setProperty("update.auto", Boolean.toString(on)); savePrefs(); }
    )));

    Theme.PillButton clearSearch = new Theme.PillButton("Clear History", Theme.PillButton.Style.OUTLINE);
    clearSearch.setBorder(new EmptyBorder(7, 16, 7, 16));
    clearSearch.addActionListener(e -> {
      searchQuery = "";
      JOptionPane.showMessageDialog(frame, "Search history cleared.", "CosmiStream", JOptionPane.INFORMATION_MESSAGE);
    });
    card.add(settingsRow("Clear Search History", "Remove local search queries from this session", clearSearch));

    pane.add(card);
  }

  private void populateThemeSettings(JPanel pane) {
    pane.add(sectionHeader("Appearance & Themes", "Built-in dark, OLED, and light themes plus custom JSON palettes"));
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel themeCard = settingsCard("Theme Presets & Custom Palettes");
    themeCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 460));
    JPanel themeGrid = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10));
    themeGrid.setOpaque(false);
    themeGrid.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (Theme.Palette pal : Theme.allThemes()) {
      themeGrid.add(buildThemeSwatchCard(pal));
    }
    themeCard.add(themeGrid);

    JPanel themeActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 10));
    themeActions.setOpaque(false);
    themeActions.setAlignmentX(Component.LEFT_ALIGNMENT);
    Theme.PillButton createThemeBtn = new Theme.PillButton("＋  Create Custom Theme", Theme.PillButton.Style.PRIMARY_GOLD);
    createThemeBtn.addActionListener(e -> openCustomThemeDialog());
    Theme.PillButton importThemeBtn = new Theme.PillButton("Import Theme JSON", Theme.PillButton.Style.OUTLINE);
    importThemeBtn.addActionListener(e -> openImportThemeDialog());
    Theme.PillButton exportThemeBtn = new Theme.PillButton("Export Active JSON", Theme.PillButton.Style.OUTLINE);
    exportThemeBtn.addActionListener(e -> showExportThemeDialog());
    themeActions.add(createThemeBtn);
    themeActions.add(importThemeBtn);
    themeActions.add(exportThemeBtn);
    themeCard.add(themeActions);
    pane.add(themeCard);
  }

  private void populateMetadataPickerSettings(JPanel pane) {
    pane.add(sectionHeader("Metadata Picker (Nuvio-Style)", "Choose primary metadata providers, language fallback, and rating/poster enrichers"));
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel providersCard = settingsCard("Primary Metadata Providers");
    providersCard.add(settingsRow("Movies Metadata Provider", "Default provider for movie titles, synopses, cast & artwork", styledCombo(
        MediaCatalog.METADATA_PROVIDERS, prefs.getProperty("meta.movieProvider", "TMDB"), v -> {
          prefs.setProperty("meta.movieProvider", v); savePrefs();
        }
    )));
    providersCard.add(settingsRow("Series Metadata Provider", "Default provider for TV series, seasons & episode air dates", styledCombo(
        MediaCatalog.METADATA_PROVIDERS, prefs.getProperty("meta.seriesProvider", "TMDB"), v -> {
          prefs.setProperty("meta.seriesProvider", v); savePrefs();
        }
    )));
    providersCard.add(settingsRow("Anime Metadata Provider", "Preferred metadata & episode mapping source for anime", styledCombo(
        MediaCatalog.METADATA_PROVIDERS, prefs.getProperty("meta.animeProvider", "AniList"), v -> {
          prefs.setProperty("meta.animeProvider", v); savePrefs();
        }
    )));
    providersCard.add(settingsRow("Metadata Language", "Preferred locale for titles, descriptions & localized posters", styledCombo(
        MediaCatalog.METADATA_LANGUAGES, prefs.getProperty("meta.language", "en-US"), v -> {
          prefs.setProperty("meta.language", v); savePrefs();
        }
    )));
    providersCard.add(settingsRow("Original-Language Artwork Fallback", "Fall back cleanly to original/English backdrops when localized artwork is unavailable", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("meta.artworkFallback", "true")),
        on -> { prefs.setProperty("meta.artworkFallback", Boolean.toString(on)); savePrefs(); }
    )));
    pane.add(providersCard);
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel enrichCard = settingsCard("Enrichment, Ratings & Posters");
    enrichCard.add(settingsRow("TMDB Enrichment", "Enrich Cinemeta / add-on catalogs with TMDB translations, cast & ratings", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("meta.tmdbEnrich", "true")),
        on -> { prefs.setProperty("meta.tmdbEnrich", Boolean.toString(on)); savePrefs(); }
    )));
    enrichCard.add(settingsRow("MDBList Multi-Source Ratings", "Show IMDb, Rotten Tomatoes & Metacritic ratings on detail pages", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("meta.mdblistRatings", "true")),
        on -> { prefs.setProperty("meta.mdblistRatings", Boolean.toString(on)); savePrefs(); }
    )));
    enrichCard.add(settingsRow("Per-Episode Ratings", "Display individual episode ratings inside season episode lists", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("meta.episodeRatings", "true")),
        on -> { prefs.setProperty("meta.episodeRatings", Boolean.toString(on)); savePrefs(); }
    )));
    enrichCard.add(settingsRow("Poster / Artwork Provider", "Select RatingPosterDB (RPDB), TMDB, Fanart.tv, or match primary provider", styledCombo(
        MediaCatalog.ARTWORK_PROVIDERS, prefs.getProperty("meta.artworkProvider", "Match Primary"), v -> {
          prefs.setProperty("meta.artworkProvider", v); savePrefs();
        }
    )));

    Theme.PillButton keysBtn = new Theme.PillButton("Configure API Keys", Theme.PillButton.Style.OUTLINE);
    keysBtn.setBorder(new EmptyBorder(7, 16, 7, 16));
    keysBtn.addActionListener(e -> openMetadataApiKeysDialog());
    enrichCard.add(settingsRow("Provider API Keys (Optional)", "Store your personal TMDB, TheTVDB, MDBList, or RPDB API keys locally", keysBtn));
    pane.add(enrichCard);
  }

  private void openMetadataApiKeysDialog() {
    JDialog dlg = new JDialog(frame, "Metadata Provider API Keys", true);
    dlg.setSize(480, 290);
    dlg.setLocationRelativeTo(frame);

    JPanel body = new JPanel(new BorderLayout(0, 12));
    body.setBackground(Theme.SURFACE);
    body.setBorder(new EmptyBorder(20, 24, 18, 24));

    JLabel heading = new JLabel("Metadata API Keys (Stored Locally)");
    heading.setFont(Theme.font(Font.BOLD, 17f));
    heading.setForeground(Theme.GOLD);

    JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
    form.setOpaque(false);
    JTextField tmdb = new JTextField(prefs.getProperty("meta.tmdbApiKey", ""));
    JTextField tvdb = new JTextField(prefs.getProperty("meta.tvdbApiKey", ""));
    JTextField mdblist = new JTextField(prefs.getProperty("meta.mdblistApiKey", ""));
    JTextField rpdb = new JTextField(prefs.getProperty("meta.rpdbApiKey", ""));
    form.add(new JLabel("TMDB API Key:")); form.add(tmdb);
    form.add(new JLabel("TheTVDB API Key:")); form.add(tvdb);
    form.add(new JLabel("MDBList API Key:")); form.add(mdblist);
    form.add(new JLabel("RPDB API Key:")); form.add(rpdb);

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save Keys", Theme.PillButton.Style.PRIMARY_GOLD);
    save.addActionListener(e -> {
      prefs.setProperty("meta.tmdbApiKey", tmdb.getText().trim());
      prefs.setProperty("meta.tvdbApiKey", tvdb.getText().trim());
      prefs.setProperty("meta.mdblistApiKey", mdblist.getText().trim());
      prefs.setProperty("meta.rpdbApiKey", rpdb.getText().trim());
      savePrefs();
      dlg.dispose();
    });
    footer.add(cancel);
    footer.add(save);

    body.add(heading, BorderLayout.NORTH);
    body.add(form, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  private void populatePlaybackSettings(JPanel pane) {
    pane.add(sectionHeader("Playback & Skip", "Nuvio-style Intro / Recap / Credits skip and Up Next automation"));
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel playbackCard = settingsCard("Intro Skip & Next Episode");
    String[] modes = {"PROMPT", "AUTO_SKIP", "OFF"};
    playbackCard.add(settingsRow("Skip Intro", "Behavior when entering an episode intro", styledCombo(modes, prefs.getProperty("skip.intro", "PROMPT"), v -> {
      prefs.setProperty("skip.intro", v); savePrefs();
    })));
    playbackCard.add(settingsRow("Skip Recap", "Behavior when entering \"Previously on\" recaps", styledCombo(modes, prefs.getProperty("skip.recap", "PROMPT"), v -> {
      prefs.setProperty("skip.recap", v); savePrefs();
    })));
    playbackCard.add(settingsRow("Skip Credits", "Behavior when end credits begin", styledCombo(modes, prefs.getProperty("skip.credits", "PROMPT"), v -> {
      prefs.setProperty("skip.credits", v); savePrefs();
    })));
    playbackCard.add(settingsRow("Auto-play Next Episode", "Show Up Next card and auto-advance to next episode", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("next.autoplay", "true")),
        on -> { prefs.setProperty("next.autoplay", Boolean.toString(on)); savePrefs(); }
    )));
    String[] counts = {"5", "10", "15", "20"};
    playbackCard.add(settingsRow("Up Next Countdown (seconds)", "Time before automatically playing the next episode", styledCombo(counts, prefs.getProperty("next.countdown", "10"), v -> {
      prefs.setProperty("next.countdown", v); savePrefs();
    })));
    pane.add(playbackCard);
  }

  private void populateIntegrationsSettings(JPanel pane) {
    pane.add(sectionHeader("Integrations", "Connect Trakt, Jellyfin, Kodi, and Stremio add-ons"));
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel card = settingsCard("Connected Providers");
    String[] providers = {"Trakt (PKCE OAuth)", "Jellyfin Server", "Kodi JSON-RPC", "Syncplay Room"};
    card.add(settingsRow("Add Integration", "Select metadata, scrobbling, or self-hosted library provider", styledCombo(providers, providers[0], v -> {})));

    Theme.PillButton manageAddons = new Theme.PillButton("Open Add-ons Manager", Theme.PillButton.Style.OUTLINE);
    manageAddons.setBorder(new EmptyBorder(7, 16, 7, 16));
    manageAddons.addActionListener(e -> navigateTo("Add-ons"));
    card.add(settingsRow("Stremio Protocol Add-ons", "Install or toggle data-only catalog, stream, and subtitle add-ons", manageAddons));
    pane.add(card);
  }

  private void populatePlayerSettings(JPanel pane) {
    pane.add(sectionHeader("Player & HDR", "mpv JSON-IPC backend, hardware decoding, and HDR negotiation"));
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel videoCard = settingsCard("Video & HDR Pipeline");
    String[] hdrModes = {"AUTO", "PASSTHROUGH", "TONE_MAP", "FORCE_SDR"};
    videoCard.add(settingsRow("HDR Negotiation Policy", "Native HDR10/DV/HLG output, HDR10 fallback, or SDR tone mapping", styledCombo(hdrModes, prefs.getProperty("hdr.policy", "AUTO"), v -> {
      prefs.setProperty("hdr.policy", v); savePrefs();
    })));
    videoCard.add(settingsRow("GNU/Linux Backend", "mpv JSON-IPC with gpu-next, hwdec=auto-safe & private socket", Theme.badge("ACTIVE", new Color(56, 201, 142, 36), Theme.EMERALD)));
    pane.add(videoCard);
  }

  private void populateBackupUpdateSettings(JPanel pane) {
    pane.add(sectionHeader("Backup & Updates", "Application updates and local configuration export"));
    pane.add(Box.createVerticalStrut(16));

    Theme.RoundedPanel updateCard = settingsCard("Application Updates & Data");
    updateStatusLabel = new JLabel("Version " + AutoUpdateClient.CURRENT_VERSION + "  ·  Package: " + AutoUpdateClient.detectMode());
    updateStatusLabel.setFont(Theme.font(Font.PLAIN, 13f));
    updateStatusLabel.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton checkBtn = new Theme.PillButton("Check again", Theme.PillButton.Style.OUTLINE);
    checkBtn.setBorder(new EmptyBorder(7, 18, 7, 18));
    checkBtn.addActionListener(e -> checkUpdatesAsync(true));
    updateCard.add(settingsRow("Application updates", updateStatusLabel, checkBtn));

    Theme.PillButton exportBtn = new Theme.PillButton("Export Data", Theme.PillButton.Style.OUTLINE);
    exportBtn.setBorder(new EmptyBorder(7, 18, 7, 18));
    exportBtn.addActionListener(e -> JOptionPane.showMessageDialog(
        frame, "Local profile, themes, and library live in:\n" + CONFIG_DIR, "CosmiStream Data", JOptionPane.INFORMATION_MESSAGE
    ));
    updateCard.add(settingsRow("Backup Application Data", "Inspect or back up your local profiles, library, and custom themes", exportBtn));
    pane.add(updateCard);
  }

  private JComponent buildThemeSwatchCard(Theme.Palette pal) {
    boolean isSelected = Theme.active().id().equals(pal.id());
    Theme.RoundedPanel card = new Theme.RoundedPanel(
        14,
        pal.bg(),
        pal.surface(),
        isSelected ? pal.accent() : Theme.BORDER
    );
    card.setLayout(new BorderLayout(8, 6));
    card.setBorder(new EmptyBorder(10, 12, 10, 12));
    card.setPreferredSize(new Dimension(178, 86));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    JPanel dots = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    dots.setOpaque(false);
    dots.add(colorDot(pal.accent()));
    dots.add(colorDot(pal.secondaryAccent()));
    dots.add(colorDot(pal.surface()));
    if (isSelected) {
      dots.add(Theme.badge("ACTIVE", pal.accentDim(), pal.accentBright()));
    }

    JPanel bottom = new JPanel(new BorderLayout());
    bottom.setOpaque(false);
    JLabel name = new JLabel(pal.name());
    name.setFont(Theme.font(Font.BOLD, 13f));
    name.setForeground(pal.text());
    bottom.add(name, BorderLayout.WEST);

    if (!pal.builtIn()) {
      JLabel del = new JLabel("✕");
      del.setForeground(Theme.DANGER);
      del.setFont(Theme.font(Font.BOLD, 12f));
      del.setToolTipText("Delete custom theme");
      del.addMouseListener(new MouseAdapter() {
        @Override public void mouseClicked(MouseEvent e) {
          e.consume();
          Theme.deleteCustomTheme(THEMES_DIR, pal.id());
          prefs.setProperty("ui.theme", Theme.active().id());
          savePrefs();
          showShell();
        }
      });
      bottom.add(del, BorderLayout.EAST);
    }

    card.add(dots, BorderLayout.NORTH);
    card.add(bottom, BorderLayout.SOUTH);
    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        Theme.applyPalette(pal);
        prefs.setProperty("ui.theme", pal.id());
        savePrefs();
        showShell();
      }
    });
    return card;
  }

  private JComponent colorDot(Color c) {
    JComponent dot = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        g2.setColor(c);
        g2.fillOval(0, 0, 14, 14);
        g2.setColor(new Color(255, 255, 255, 65));
        g2.drawOval(0, 0, 13, 13);
        g2.dispose();
      }
    };
    dot.setPreferredSize(new Dimension(15, 15));
    return dot;
  }

  private void openCustomThemeDialog() {
    JDialog dlg = new JDialog(frame, "Create Custom Theme", true);
    dlg.setSize(480, 420);
    dlg.setLocationRelativeTo(frame);

    JPanel root = new JPanel(new BorderLayout(0, 14));
    root.setBackground(Theme.SURFACE);
    root.setBorder(new EmptyBorder(20, 24, 20, 24));

    JLabel heading = new JLabel("Create Custom Theme");
    heading.setFont(Theme.font(Font.BOLD, 20f));
    heading.setForeground(Theme.GOLD);
    root.add(heading, BorderLayout.NORTH);

    JPanel form = new JPanel(new GridLayout(0, 2, 10, 10));
    form.setOpaque(false);

    JTextField nameField = new JTextField("My Cosmic Theme");
    Color[] chosen = {
        Theme.BG,
        Theme.SIDEBAR,
        Theme.SURFACE,
        Theme.GOLD,
        Theme.INDIGO,
        Theme.TEXT
    };
    String[] labels = {"Background", "Sidebar", "Card Surface", "Primary Accent", "Secondary Accent", "Text Color"};

    form.add(new JLabel("Theme Name:"));
    form.add(nameField);

    for (int i = 0; i < labels.length; i++) {
      final int idx = i;
      form.add(new JLabel(labels[i] + ":"));
      JButton pick = new JButton(Theme.toHex(chosen[idx]));
      pick.setBackground(chosen[idx]);
      pick.setForeground(isLightColor(chosen[idx]) ? new Color(11, 19, 43) : Color.WHITE);
      pick.addActionListener(e -> {
        Color picked = JColorChooser.showDialog(dlg, "Pick " + labels[idx], chosen[idx]);
        if (picked != null) {
          chosen[idx] = picked;
          pick.setText(Theme.toHex(picked));
          pick.setBackground(picked);
          pick.setForeground(isLightColor(picked) ? new Color(11, 19, 43) : Color.WHITE);
        }
      });
      form.add(pick);
    }

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.OUTLINE);
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save & Apply", Theme.PillButton.Style.PRIMARY_GOLD);
    save.addActionListener(e -> {
      String rawName = sanitizeProfileName(nameField.getText());
      if (rawName.isEmpty()) {
        showError("Please enter a theme name.");
        return;
      }
      String id = "custom-" + rawName.toLowerCase().replaceAll("[^a-z0-9]+", "-");
      Color muted = Theme.blend(chosen[0], chosen[5], 0.62f);
      Theme.Palette custom = new Theme.Palette(
          id, rawName, chosen[0], chosen[1], chosen[2], chosen[3], chosen[4], chosen[5], muted, false
      );
      try {
        Theme.saveCustomTheme(THEMES_DIR, custom);
        Theme.applyPalette(custom);
        prefs.setProperty("ui.theme", custom.id());
        savePrefs();
        dlg.dispose();
        showShell();
      } catch (IOException ex) {
        showError("Could not save custom theme:\n" + ex.getMessage());
      }
    });
    footer.add(cancel);
    footer.add(save);

    root.add(form, BorderLayout.CENTER);
    root.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(root);
    dlg.setVisible(true);
  }

  private void openImportThemeDialog() {
    JTextArea area = new JTextArea(Theme.toThemeJson(Theme.active()), 12, 42);
    area.setBackground(Theme.SURFACE_ALT);
    area.setForeground(Theme.TEXT);
    area.setCaretColor(Theme.GOLD);
    area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    int ok = JOptionPane.showConfirmDialog(
        frame,
        new JScrollPane(area),
        "Paste Theme JSON to Import",
        JOptionPane.OK_CANCEL_OPTION,
        JOptionPane.PLAIN_MESSAGE
    );
    if (ok != JOptionPane.OK_OPTION) return;
    try {
      Theme.Palette imported = Theme.parseThemeJson(area.getText());
      Theme.saveCustomTheme(THEMES_DIR, imported);
      Theme.applyPalette(imported);
      prefs.setProperty("ui.theme", imported.id());
      savePrefs();
      showShell();
    } catch (Exception ex) {
      showError("Invalid theme JSON:\n" + ex.getMessage());
    }
  }

  private void showExportThemeDialog() {
    JTextArea area = new JTextArea(Theme.toThemeJson(Theme.active()), 12, 42);
    area.setEditable(false);
    area.setBackground(Theme.SURFACE_ALT);
    area.setForeground(Theme.TEXT);
    area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
    JOptionPane.showMessageDialog(frame, new JScrollPane(area), "Active Theme JSON (" + Theme.active().name() + ")", JOptionPane.PLAIN_MESSAGE);
  }

  private Theme.RoundedPanel settingsCard(String title) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(18, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(new EmptyBorder(18, 22, 14, 22));
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 520));

    JLabel heading = new JLabel(title);
    heading.setFont(Theme.font(Font.BOLD, 16.5f));
    heading.setForeground(Theme.GOLD);
    heading.setAlignmentX(Component.LEFT_ALIGNMENT);
    heading.setBorder(new EmptyBorder(0, 0, 12, 0));
    card.add(heading);
    return card;
  }

  private JPanel settingsRow(String title, String subtitle, JComponent control) {
    JLabel sub = new JLabel(subtitle);
    sub.setFont(Theme.font(Font.PLAIN, 12.5f));
    sub.setForeground(Theme.TEXT_MUTED);
    return settingsRow(title, sub, control);
  }

  private JPanel settingsRow(String title, JLabel subtitleLabel, JComponent control) {
    JPanel row = new JPanel(new BorderLayout(16, 0));
    row.setOpaque(false);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    row.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
        new EmptyBorder(13, 0, 13, 0)
    ));
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 70));

    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    JLabel t = new JLabel(title);
    t.setFont(Theme.font(Font.BOLD, 14f));
    t.setForeground(Theme.TEXT);
    text.add(t);
    text.add(Box.createVerticalStrut(3));
    text.add(subtitleLabel);

    JPanel right = new JPanel(new GridBagLayout());
    right.setOpaque(false);
    right.add(control);

    row.add(text, BorderLayout.CENTER);
    row.add(right, BorderLayout.EAST);
    return row;
  }

  private JComboBox<String> styledCombo(String[] items, String selected, java.util.function.Consumer<String> onChange) {
    JComboBox<String> box = new JComboBox<>(items);
    box.setSelectedItem(selected);
    box.setFont(Theme.font(Font.BOLD, 12.5f));
    box.setBackground(Theme.SURFACE_ALT);
    box.setForeground(Theme.TEXT);
    box.setPreferredSize(new Dimension(164, 34));
    box.addActionListener(e -> onChange.accept(String.valueOf(box.getSelectedItem())));
    return box;
  }

  private JPanel sectionHeader(String title, String subtitle) {
    JPanel p = new JPanel();
    p.setOpaque(false);
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel t = new JLabel(title);
    t.setFont(Theme.font(Font.BOLD, 22f));
    t.setForeground(Theme.TEXT);
    JLabel s = new JLabel(subtitle);
    s.setFont(Theme.font(Font.PLAIN, 13f));
    s.setForeground(Theme.TEXT_MUTED);
    p.add(t);
    p.add(Box.createVerticalStrut(3));
    p.add(s);
    return p;
  }

  // =========================================================================
  // 7. AUTO-UPDATE CHECK & INSTALL FLOW
  // =========================================================================

  private void checkUpdatesAsync(boolean interactive) {
    if (interactive && updateStatusLabel != null) {
      updateStatusLabel.setText("Checking CodeFloe releases...");
    }
    Thread worker = new Thread(() -> {
      AutoUpdateClient.UpdateInfo info = AutoUpdateClient.checkLatest();
      SwingUtilities.invokeLater(() -> {
        latestUpdate = info;
        refreshUpdateBanner();
        if (updateStatusLabel != null) {
          if (info.errorMessage() != null) {
            updateStatusLabel.setText("Update check error: " + info.errorMessage());
          } else if (info.updateAvailable()) {
            updateStatusLabel.setText("Update available: v" + info.latestVersion());
          } else {
            updateStatusLabel.setText("Up to date (v" + AutoUpdateClient.CURRENT_VERSION + ")");
          }
        }
        if (interactive) {
          if (info.errorMessage() != null) {
            showError("Could not check for updates:\n" + info.errorMessage());
          } else if (info.updateAvailable()) {
            promptInstallUpdate(info);
          } else {
            JOptionPane.showMessageDialog(frame, "You are on the latest version (v" + AutoUpdateClient.CURRENT_VERSION + ").", "CosmiStream Auto-Update", JOptionPane.INFORMATION_MESSAGE);
          }
        }
      });
    }, "cosmistream-update-check");
    worker.setDaemon(true);
    worker.start();
  }

  private void refreshUpdateBanner() {
    if (updateBannerSlot == null) return;
    updateBannerSlot.removeAll();
    if (latestUpdate != null && latestUpdate.updateAvailable()) {
      Theme.RoundedPanel banner = new Theme.RoundedPanel(14, new Color(46, 37, 22), new Color(28, 24, 18), Theme.GOLD);
      banner.setLayout(new BorderLayout(12, 0));
      banner.setBorder(new EmptyBorder(10, 18, 10, 14));

      JLabel msg = new JLabel("✦  CosmiStream v" + latestUpdate.latestVersion() + " is available!");
      msg.setFont(Theme.font(Font.BOLD, 13.5f));
      msg.setForeground(Theme.GOLD_BRIGHT);

      JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
      actions.setOpaque(false);
      Theme.PillButton installBtn = new Theme.PillButton("Install Update", Theme.PillButton.Style.PRIMARY_GOLD);
      installBtn.setBorder(new EmptyBorder(6, 16, 6, 16));
      installBtn.addActionListener(e -> promptInstallUpdate(latestUpdate));
      actions.add(installBtn);

      banner.add(msg, BorderLayout.WEST);
      banner.add(actions, BorderLayout.EAST);

      JPanel pad = new JPanel(new BorderLayout());
      pad.setOpaque(false);
      pad.setBorder(new EmptyBorder(0, 24, 8, 24));
      pad.add(banner, BorderLayout.CENTER);
      updateBannerSlot.add(pad, BorderLayout.CENTER);
    }
    updateBannerSlot.revalidate();
    updateBannerSlot.repaint();
  }

  private void promptInstallUpdate(AutoUpdateClient.UpdateInfo info) {
    AutoUpdateClient.PackageMode mode = AutoUpdateClient.detectMode();
    if (info.assetDownloadUrl() == null) {
      AutoUpdateClient.openUrl(info.releaseUrl());
      return;
    }

    int choice = JOptionPane.showConfirmDialog(
        frame,
        "Download and install CosmiStream v" + info.latestVersion() + " (" + info.assetName() + ")?",
        "CosmiStream Auto-Update",
        JOptionPane.YES_NO_OPTION
    );
    if (choice != JOptionPane.YES_OPTION) return;

    JDialog progressDlg = new JDialog(frame, "Downloading Update", false);
    progressDlg.setSize(420, 140);
    progressDlg.setLocationRelativeTo(frame);
    JPanel p = new JPanel(new BorderLayout(0, 12));
    p.setBackground(Theme.SURFACE);
    p.setBorder(new EmptyBorder(20, 24, 20, 24));
    JLabel lbl = new JLabel("Downloading " + info.assetName() + "...");
    lbl.setForeground(Theme.TEXT);
    JProgressBar bar = new JProgressBar(0, 100);
    bar.setIndeterminate(true);
    bar.setForeground(Theme.GOLD);
    p.add(lbl, BorderLayout.NORTH);
    p.add(bar, BorderLayout.CENTER);
    progressDlg.setContentPane(p);
    progressDlg.setVisible(true);

    Thread dl = new Thread(() -> {
      try {
        Path dest;
        if (mode == AutoUpdateClient.PackageMode.APPIMAGE) {
          dest = Paths.get(System.getenv("APPIMAGE"));
        } else {
          dest = CONFIG_DIR.resolve("updates").resolve(info.assetName());
        }
        AutoUpdateClient.downloadUpdate(info.assetDownloadUrl(), dest, (done, total) ->
            SwingUtilities.invokeLater(() -> {
              if (total > 0) {
                bar.setIndeterminate(false);
                bar.setValue((int) Math.min(100, (done * 100L) / total));
              }
              lbl.setText(String.format("Downloading %s (%.1f MB)...", info.assetName(), done / (1024.0 * 1024.0)));
            })
        );
        SwingUtilities.invokeLater(() -> {
          progressDlg.dispose();
          if (mode == AutoUpdateClient.PackageMode.APPIMAGE) {
            int relaunch = JOptionPane.showConfirmDialog(
                frame,
                "Update v" + info.latestVersion() + " installed! Relaunch CosmiStream now?",
                "Update Complete",
                JOptionPane.YES_NO_OPTION
            );
            if (relaunch == JOptionPane.YES_OPTION) {
              try {
                new ProcessBuilder(dest.toString()).start();
                System.exit(0);
              } catch (IOException ex) {
                showError("Relaunch failed: " + ex.getMessage());
              }
            }
          } else {
            JOptionPane.showMessageDialog(
                frame,
                "Downloaded to:\n" + dest + "\n\nInstall with:\nflatpak install --user -y \"" + dest + "\"",
                "Update Downloaded",
                JOptionPane.INFORMATION_MESSAGE
            );
          }
        });
      } catch (Exception ex) {
        SwingUtilities.invokeLater(() -> {
          progressDlg.dispose();
          showError("Update download failed:\n" + ex.getMessage());
        });
      }
    }, "cosmistream-update-download");
    dl.setDaemon(true);
    dl.start();
  }

  private void showError(String message) {
    JOptionPane.showMessageDialog(frame, message, "CosmiStream", JOptionPane.ERROR_MESSAGE);
  }
}
