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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * CosmiStream Desktop — Nuvio / Stremio inspired dark cinema media center shell.
 */
public final class CosmiStream {
  private static final Path CONFIG_DIR = resolveConfigDir();
  private static final Path THEMES_DIR = CONFIG_DIR.resolve("themes");
  private static final Path PROFILES_FILE = CONFIG_DIR.resolve("profiles.txt");
  private static final Path PLAYBACK_PREFS_FILE = CONFIG_DIR.resolve("playback.properties");
  private static final Path LIBRARY_FILE = CONFIG_DIR.resolve("library.txt");

  private final JFrame frame = new JFrame("CosmiStream");
  private final CardLayout pageCards = new CardLayout();
  private final JPanel pageHost = new JPanel(pageCards);
  private final Map<String, Theme.NavButton> navButtons = new LinkedHashMap<>();

  private final Image appIcon = loadImage("/app/cosmistream/icon.png");
  private final Image appLogo = loadImage("/app/cosmistream/logo.png");
  private final Properties prefs = loadPrefs();
  private final Set<String> libraryIds = loadLibrary();
  private final List<MediaCatalog.AddonItem> addons = new ArrayList<>(MediaCatalog.DEFAULT_ADDONS);
  private final List<MediaCatalog.IptvItem> iptvChannels = new ArrayList<>(MediaCatalog.SAMPLE_IPTV);

  private String profile = "Default";
  private String activePage = "Home";
  private String searchQuery = "";
  private String discoverFilter = "All";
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
    p.setProperty("ui.theme", "cosmic-gold");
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
      ids.add("tt4821368");
    }
    return ids;
  }

  private void saveLibrary() {
    try {
      Files.createDirectories(CONFIG_DIR);
      Files.write(LIBRARY_FILE, libraryIds, StandardCharsets.UTF_8);
    } catch (IOException ignored) {}
  }

  private void start() {
    Theme.loadCustomThemes(THEMES_DIR);
    Theme.selectById(prefs.getProperty("ui.theme", "cosmic-gold"));
    frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
    if (appIcon != null) frame.setIconImage(appIcon);
    frame.getContentPane().setBackground(Theme.BG);
    frame.setMinimumSize(new Dimension(1080, 700));
    frame.setSize(1340, 840);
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

  // =========================================================================
  // 1. PROFILE GATE ("Who's watching?")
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
        g2.setPaint(new RadialGradientPaint(
            getWidth() * 0.5f, getHeight() * 0.22f, Math.max(getWidth(), getHeight()) * 0.72f,
            new float[]{0f, 1f}, new Color[]{new Color(26, 33, 62), Theme.BG}
        ));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
      }
    };
    root.setBorder(new EmptyBorder(48, 72, 48, 72));

    // Centered cream badge framing the uploaded CosmiStream logo
    JPanel header = new JPanel();
    header.setOpaque(false);
    header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));

    Theme.RoundedPanel logoFrame = new Theme.RoundedPanel(28, Theme.CREAM, Theme.CREAM, Theme.GOLD);
    logoFrame.setLayout(new FlowLayout(FlowLayout.CENTER, 24, 14));
    logoFrame.setAlignmentX(Component.CENTER_ALIGNMENT);
    ImageIcon logoIcon = scaledIcon(appLogo, 220, 150);
    if (logoIcon != null) {
      logoFrame.add(new JLabel(logoIcon));
    } else {
      JLabel fallback = new JLabel("CosmiStream");
      fallback.setFont(Theme.font(Font.BOLD, 30f));
      fallback.setForeground(Theme.NAVY_TEXT);
      logoFrame.add(fallback);
    }
    logoFrame.setMaximumSize(logoFrame.getPreferredSize());
    header.add(logoFrame);
    header.add(Box.createVerticalStrut(26));

    JLabel heading = new JLabel("Who's watching?");
    heading.setFont(Theme.font(Font.BOLD, 28f));
    heading.setForeground(Theme.TEXT);
    heading.setAlignmentX(Component.CENTER_ALIGNMENT);
    header.add(heading);
    header.add(Box.createVerticalStrut(8));

    JLabel sub = new JLabel("Select a local profile to enter your private cinema");
    sub.setFont(Theme.font(Font.PLAIN, 14f));
    sub.setForeground(Theme.TEXT_MUTED);
    sub.setAlignmentX(Component.CENTER_ALIGNMENT);
    header.add(sub);

    // Centered avatar card row
    JPanel cardsRow = new JPanel(new FlowLayout(FlowLayout.CENTER, 24, 24));
    cardsRow.setOpaque(false);

    Color[] palette = {
        new Color(62, 92, 168), new Color(156, 108, 48),
        new Color(52, 130, 106), new Color(128, 66, 126)
    };
    for (int i = 0; i < currentProfiles.size(); i++) {
      String name = currentProfiles.get(i);
      Color accent = palette[i % palette.length];
      cardsRow.add(profileCard(name, accent, false, () -> {
        profile = name;
        showShell();
      }));
    }
    cardsRow.add(profileCard("Add Profile", Theme.SURFACE_ALT, true, () -> {
      String input = JOptionPane.showInputDialog(frame, "Profile name:");
      String cleaned = sanitizeProfileName(input);
      if (cleaned.isEmpty()) return;
      boolean duplicate = currentProfiles.stream().anyMatch(e -> e.equalsIgnoreCase(cleaned));
      if (duplicate) {
        JOptionPane.showMessageDialog(frame, "A profile named \"" + cleaned + "\" already exists.", "CosmiStream", JOptionPane.WARNING_MESSAGE);
        return;
      }
      currentProfiles.add(cleaned);
      if (saveProfiles(currentProfiles)) chooseProfile();
    }));

    JPanel centerWrap = new JPanel(new GridBagLayout());
    centerWrap.setOpaque(false);
    centerWrap.add(cardsRow);

    JLabel footer = new JLabel("CosmiStream v" + AutoUpdateClient.CURRENT_VERSION + "  ·  GPLv3+  ·  Privacy-First Media Center", SwingConstants.CENTER);
    footer.setFont(Theme.font(Font.PLAIN, 12f));
    footer.setForeground(Theme.TEXT_DIM);

    root.add(header, BorderLayout.NORTH);
    root.add(centerWrap, BorderLayout.CENTER);
    root.add(footer, BorderLayout.SOUTH);

    frame.setContentPane(root);
    frame.revalidate();
    frame.repaint();
  }

  private JComponent profileCard(String name, Color accent, boolean isAdd, Runnable onClick) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(20, Theme.SURFACE, new Color(15, 21, 36), Theme.BORDER);
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setBorder(new EmptyBorder(24, 22, 20, 22));
    card.setPreferredSize(new Dimension(164, 194));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    String glyph = isAdd ? "＋" : name.substring(0, 1).toUpperCase();
    JLabel avatar = new JLabel(glyph, SwingConstants.CENTER) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        if (isAdd) {
          g2.setColor(Theme.SURFACE_ALT);
          g2.fillOval(0, 0, getWidth(), getHeight());
          g2.setColor(Theme.BORDER_STRONG);
          g2.drawOval(1, 1, getWidth() - 2, getHeight() - 2);
        } else {
          g2.setPaint(new GradientPaint(0, 0, accent.brighter(), getWidth(), getHeight(), accent.darker()));
          g2.fillOval(0, 0, getWidth(), getHeight());
        }
        g2.dispose();
        super.paintComponent(g);
      }
    };
    avatar.setOpaque(false);
    avatar.setForeground(isAdd ? Theme.GOLD : Theme.TEXT);
    avatar.setFont(Theme.font(Font.BOLD, 34f));
    avatar.setPreferredSize(new Dimension(84, 84));
    avatar.setMaximumSize(new Dimension(84, 84));
    avatar.setAlignmentX(Component.CENTER_ALIGNMENT);

    JLabel label = new JLabel(name, SwingConstants.CENTER);
    label.setFont(Theme.font(Font.BOLD, 15f));
    label.setForeground(isAdd ? Theme.TEXT_MUTED : Theme.TEXT);
    label.setAlignmentX(Component.CENTER_ALIGNMENT);

    card.add(Box.createVerticalGlue());
    card.add(avatar);
    card.add(Box.createVerticalStrut(16));
    card.add(label);
    card.add(Box.createVerticalGlue());

    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) {
        card.setColors(Theme.SURFACE_ALT, Theme.SURFACE, Theme.GOLD);
      }
      @Override public void mouseExited(MouseEvent e) {
        card.setColors(Theme.SURFACE, new Color(15, 21, 36), Theme.BORDER);
      }
      @Override public void mouseClicked(MouseEvent e) {
        onClick.run();
      }
    });
    return card;
  }

  // =========================================================================
  // 2. MAIN NUVIO / STREMIO APP SHELL
  // =========================================================================

  private void showShell() {
    if (activePlayer != null) {
      activePlayer.stopTimer();
      activePlayer = null;
    }

    JPanel shell = new JPanel(new BorderLayout());
    shell.setBackground(Theme.BG);

    shell.add(buildSidebar(), BorderLayout.WEST);

    JPanel mainArea = new JPanel(new BorderLayout());
    mainArea.setBackground(Theme.BG);
    mainArea.add(buildTopBar(), BorderLayout.NORTH);

    pageHost.setBackground(Theme.BG);
    rebuildPages();
    mainArea.add(pageHost, BorderLayout.CENTER);

    shell.add(mainArea, BorderLayout.CENTER);

    frame.setContentPane(shell);
    navigateTo(activePage);
    refreshUpdateBanner();
    frame.revalidate();
    frame.repaint();
  }

  private JPanel buildSidebar() {
    JPanel rail = new JPanel(new BorderLayout());
    rail.setBackground(Theme.SIDEBAR);
    rail.setPreferredSize(new Dimension(228, 0));
    rail.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.BORDER));

    // Brand header with uploaded CosmiStream icon in warm cream badge
    JPanel brandRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
    brandRow.setOpaque(false);
    brandRow.setBorder(new EmptyBorder(22, 16, 20, 16));

    Theme.RoundedPanel iconBadge = new Theme.RoundedPanel(12, Theme.CREAM, Theme.CREAM, Theme.GOLD);
    iconBadge.setLayout(new GridBagLayout());
    iconBadge.setPreferredSize(new Dimension(38, 38));
    ImageIcon ic = scaledIcon(appIcon, 30, 30);
    if (ic != null) iconBadge.add(new JLabel(ic));

    JLabel brandText = new JLabel("<html><span style='color:" + Theme.toHex(Theme.TEXT) + ";'><b>Cosmi</b></span><span style='color:" + Theme.toHex(Theme.GOLD) + ";'>Stream</span></html>");
    brandText.setFont(Theme.font(Font.PLAIN, 19f));
    brandRow.add(iconBadge);
    brandRow.add(brandText);
    rail.add(brandRow, BorderLayout.NORTH);

    // Navigation items
    JPanel navList = new JPanel();
    navList.setOpaque(false);
    navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));
    navList.setBorder(new EmptyBorder(4, 10, 10, 10));
    navButtons.clear();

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
      Theme.NavButton btn = new Theme.NavButton(entry[0], entry[1]);
      String target = entry[1];
      btn.addActionListener(e -> navigateTo(target));
      navButtons.put(target, btn);
      navList.add(btn);
      navList.add(Box.createVerticalStrut(4));
    }
    rail.add(navList, BorderLayout.CENTER);

    // Profile footer card
    JPanel footer = new JPanel(new BorderLayout());
    footer.setOpaque(false);
    footer.setBorder(new EmptyBorder(12, 14, 18, 14));

    Theme.PillButton profileBtn = new Theme.PillButton("◉  " + profile + "  ⇄", Theme.PillButton.Style.SUBTLE, 14);
    profileBtn.setHorizontalAlignment(SwingConstants.LEFT);
    profileBtn.addActionListener(e -> chooseProfile());
    footer.add(profileBtn, BorderLayout.CENTER);
    rail.add(footer, BorderLayout.SOUTH);

    return rail;
  }

  private JPanel buildTopBar() {
    JPanel wrapper = new JPanel();
    wrapper.setOpaque(false);
    wrapper.setLayout(new BoxLayout(wrapper, BoxLayout.Y_AXIS));

    JPanel top = new JPanel(new BorderLayout(16, 0));
    top.setBackground(Theme.BG);
    top.setBorder(new EmptyBorder(16, 28, 12, 28));

    // Rounded pill search input
    Theme.RoundedPanel searchWrap = new Theme.RoundedPanel(999, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
    searchWrap.setLayout(new BorderLayout(10, 0));
    searchWrap.setBorder(new EmptyBorder(6, 16, 6, 16));
    searchWrap.setPreferredSize(new Dimension(380, 40));

    JLabel searchIcon = new JLabel("⌕");
    searchIcon.setFont(Theme.font(Font.BOLD, 16f));
    searchIcon.setForeground(Theme.TEXT_MUTED);

    JTextField searchField = new JTextField(searchQuery);
    searchField.setOpaque(false);
    searchField.setBorder(BorderFactory.createEmptyBorder());
    searchField.setForeground(Theme.TEXT);
    searchField.setCaretColor(Theme.GOLD);
    searchField.setFont(Theme.font(Font.PLAIN, 13.5f));
    searchField.setToolTipText("Search movies, shows, IPTV channels...");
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

    searchWrap.add(searchIcon, BorderLayout.WEST);
    searchWrap.add(searchField, BorderLayout.CENTER);

    // Quick status pills on right
    JPanel chips = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
    chips.setOpaque(false);
    String introMode = prefs.getProperty("skip.intro", "PROMPT");
    chips.add(Theme.badge("Intro Skip: " + introMode, new Color(212, 163, 83, 30), Theme.GOLD_BRIGHT));
    chips.add(Theme.badge("HDR: " + prefs.getProperty("hdr.policy", "AUTO"), new Color(96, 146, 255, 32), Theme.INDIGO));
    chips.add(Theme.badge("v" + AutoUpdateClient.CURRENT_VERSION, Theme.SURFACE, Theme.TEXT_MUTED));

    top.add(searchWrap, BorderLayout.WEST);
    top.add(chips, BorderLayout.EAST);

    updateBannerSlot = new JPanel(new BorderLayout());
    updateBannerSlot.setOpaque(false);

    wrapper.add(top);
    wrapper.add(updateBannerSlot);
    return wrapper;
  }

  private void navigateTo(String pageName) {
    activePage = pageName;
    for (Map.Entry<String, Theme.NavButton> e : navButtons.entrySet()) {
      e.getValue().setActive(e.getKey().equals(pageName));
    }
    if ("Library".equals(pageName)) {
      rebuildPages();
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
  // 3. HOME PAGE (Hero Spotlight + Continue Watching + Trending Posters)
  // =========================================================================

  private JComponent buildHomePage() {
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(6, 28, 32, 28));

    MediaCatalog.MediaCard hero = MediaCatalog.CATALOG.get(0);
    content.add(buildHeroBanner(hero));
    content.add(Box.createVerticalStrut(28));

    // Continue Watching row
    List<MediaCatalog.MediaCard> inProgress = MediaCatalog.CATALOG.stream()
        .filter(c -> c.progress() > 0.0)
        .toList();
    content.add(sectionHeader("Continue Watching", "Pick up right where " + profile + " left off"));
    content.add(Box.createVerticalStrut(12));
    JPanel cwRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 4));
    cwRow.setOpaque(false);
    for (MediaCatalog.MediaCard card : inProgress) {
      cwRow.add(buildContinueCard(card));
    }
    JScrollPane cwScroll = Theme.modernScroll(cwRow, true);
    cwScroll.setPreferredSize(new Dimension(0, 198));
    cwScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 204));
    cwScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
    content.add(cwScroll);
    content.add(Box.createVerticalStrut(26));

    // Trending Posters row
    content.add(sectionHeader("Trending on CosmiStream", "Open cinema & connected add-on catalogs"));
    content.add(Box.createVerticalStrut(12));
    JPanel posterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 4));
    posterRow.setOpaque(false);
    for (MediaCatalog.MediaCard card : MediaCatalog.CATALOG) {
      posterRow.add(buildPosterCard(card));
    }
    JScrollPane posterScroll = Theme.modernScroll(posterRow, true);
    posterScroll.setPreferredSize(new Dimension(0, 266));
    posterScroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, 272));
    posterScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
    content.add(posterScroll);

    return Theme.modernScroll(content, false);
  }

  private JComponent buildHeroBanner(MediaCatalog.MediaCard item) {
    Theme.RoundedPanel hero = new Theme.RoundedPanel(
        24,
        item.artTop(),
        new Color(14, 18, 34),
        Theme.BORDER_STRONG
    ) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int h = getHeight();
        Shape clip = new RoundRectangle2D.Float(0, 0, w, h, 24, 24);
        g2.setClip(clip);
        // Cinematic layered backdrop
        g2.setPaint(new GradientPaint(0, 0, new Color(14, 18, 34), w, 0, item.artTop()));
        g2.fillRect(0, 0, w, h);
        // Soft gold atmospheric bloom on the right
        g2.setPaint(new RadialGradientPaint(
            w * 0.82f, h * 0.28f, w * 0.45f,
            new float[]{0f, 1f}, new Color[]{new Color(212, 163, 83, 62), new Color(212, 163, 83, 0)}
        ));
        g2.fillRect(0, 0, w, h);
        // Dark left scrim for crisp readability
        g2.setPaint(new GradientPaint(0, 0, new Color(10, 13, 22, 232), w * 0.65f, 0, new Color(10, 13, 22, 20)));
        g2.fillRect(0, 0, w, h);
        g2.setClip(null);
        g2.setColor(Theme.BORDER_STRONG);
        g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 24, 24));
        g2.dispose();
      }
    };
    hero.setLayout(new BorderLayout());
    hero.setBorder(new EmptyBorder(32, 36, 30, 36));
    hero.setPreferredSize(new Dimension(0, 310));
    hero.setMaximumSize(new Dimension(Integer.MAX_VALUE, 310));
    hero.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel left = new JPanel();
    left.setOpaque(false);
    left.setLayout(new BoxLayout(left, BoxLayout.Y_AXIS));

    JPanel badges = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    badges.setOpaque(false);
    badges.setAlignmentX(Component.LEFT_ALIGNMENT);
    badges.add(Theme.badge("★  " + item.rating(), new Color(212, 163, 83, 48), Theme.GOLD_BRIGHT));
    badges.add(Theme.badge(item.quality(), new Color(255, 255, 255, 22), Theme.TEXT));
    badges.add(Theme.badge("INTRO SKIP · UP NEXT", new Color(96, 146, 255, 42), Theme.INDIGO));
    left.add(badges);
    left.add(Box.createVerticalStrut(14));

    JLabel title = new JLabel(item.title());
    title.setFont(Theme.font(Font.BOLD, 38f));
    title.setForeground(Theme.TEXT);
    title.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(title);
    left.add(Box.createVerticalStrut(6));

    String metaText = item.year() + "  ·  " + item.genre() + "  ·  " + item.duration()
        + (item.episodeCode() != null ? "  ·  " + item.episodeCode() : "");
    JLabel meta = new JLabel(metaText);
    meta.setFont(Theme.font(Font.BOLD, 13.5f));
    meta.setForeground(Theme.GOLD);
    meta.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(meta);
    left.add(Box.createVerticalStrut(12));

    JTextArea syn = new JTextArea(item.synopsis());
    syn.setEditable(false);
    syn.setOpaque(false);
    syn.setLineWrap(true);
    syn.setWrapStyleWord(true);
    syn.setForeground(Theme.TEXT_MUTED);
    syn.setFont(Theme.font(Font.PLAIN, 14f));
    syn.setMaximumSize(new Dimension(560, 64));
    syn.setAlignmentX(Component.LEFT_ALIGNMENT);
    left.add(syn);
    left.add(Box.createVerticalStrut(18));

    JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
    actions.setOpaque(false);
    actions.setAlignmentX(Component.LEFT_ALIGNMENT);

    Theme.PillButton playBtn = new Theme.PillButton("▶  Play " + (item.episodeCode() != null ? item.episodeCode() : "Now"), Theme.PillButton.Style.PRIMARY_GOLD);
    playBtn.addActionListener(e -> openPlayer(item));

    boolean inLib = libraryIds.contains(item.id());
    Theme.PillButton libBtn = new Theme.PillButton(inLib ? "✓  In Library" : "＋  My Library", Theme.PillButton.Style.GLASS);
    libBtn.addActionListener(e -> {
      if (libraryIds.contains(item.id())) {
        libraryIds.remove(item.id());
        libBtn.setText("＋  My Library");
      } else {
        libraryIds.add(item.id());
        libBtn.setText("✓  In Library");
      }
      saveLibrary();
    });

    Theme.PillButton detailsBtn = new Theme.PillButton("Streams & Info", Theme.PillButton.Style.GLASS);
    detailsBtn.addActionListener(e -> showDetailsDialog(item));

    actions.add(playBtn);
    actions.add(libBtn);
    actions.add(detailsBtn);
    left.add(actions);

    hero.add(left, BorderLayout.CENTER);
    return hero;
  }

  private JComponent buildContinueCard(MediaCatalog.MediaCard item) {
    Theme.RoundedPanel card = new Theme.RoundedPanel(16, Theme.SURFACE, new Color(15, 20, 35), Theme.BORDER) {
      @Override
      protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth();
        int barH = 112;
        Shape artShape = new RoundRectangle2D.Float(1, 1, w - 2, barH, 15, 15);
        g2.setClip(artShape);
        g2.setPaint(new GradientPaint(0, 0, item.artTop(), w, barH, item.artBottom()));
        g2.fillRect(0, 0, w, barH);
        // Subtle play circle center
        int cx = w / 2;
        int cy = barH / 2;
        g2.setColor(new Color(10, 13, 22, 145));
        g2.fillOval(cx - 22, cy - 22, 44, 44);
        g2.setColor(Theme.GOLD);
        g2.fillPolygon(new int[]{cx - 6, cx - 6, cx + 10}, new int[]{cy - 9, cy + 9, cy}, 3);
        g2.setClip(null);

        // Progress bar at bottom of artwork
        g2.setColor(new Color(0, 0, 0, 150));
        g2.fillRect(1, barH - 5, w - 2, 5);
        g2.setColor(Theme.GOLD);
        g2.fillRect(1, barH - 5, (int) ((w - 2) * item.progress()), 5);
        g2.dispose();
      }
    };
    card.setLayout(new BorderLayout());
    card.setPreferredSize(new Dimension(266, 178));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    JPanel topSpacer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 8));
    topSpacer.setOpaque(false);
    topSpacer.setPreferredSize(new Dimension(266, 112));
    topSpacer.add(Theme.badge(item.episodeCode() != null ? item.episodeCode() : item.quality(), new Color(10, 13, 22, 185), Theme.GOLD_BRIGHT));

    JPanel meta = new JPanel(new BorderLayout());
    meta.setOpaque(false);
    meta.setBorder(new EmptyBorder(10, 14, 12, 14));
    JLabel t = new JLabel(item.title());
    t.setFont(Theme.font(Font.BOLD, 14.5f));
    t.setForeground(Theme.TEXT);
    int pct = (int) Math.round(item.progress() * 100);
    JLabel s = new JLabel(pct + "% watched  ·  " + item.duration());
    s.setFont(Theme.font(Font.PLAIN, 12f));
    s.setForeground(Theme.TEXT_MUTED);
    meta.add(t, BorderLayout.NORTH);
    meta.add(s, BorderLayout.SOUTH);

    card.add(topSpacer, BorderLayout.NORTH);
    card.add(meta, BorderLayout.CENTER);

    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { card.setColors(Theme.SURFACE_ALT, Theme.SURFACE, Theme.GOLD); }
      @Override public void mouseExited(MouseEvent e) { card.setColors(Theme.SURFACE, new Color(15, 20, 35), Theme.BORDER); }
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
        // Subtle cosmic orbital ring watermark
        g2.setColor(new Color(255, 255, 255, 22));
        g2.setStroke(new BasicStroke(2f));
        g2.drawOval(-20, 32, w + 40, 86);
        // Bottom dark vignette
        g2.setPaint(new GradientPaint(0, h * 0.48f, new Color(10, 13, 22, 0), 0, h, new Color(10, 13, 22, 242)));
        g2.fillRect(0, 0, w, h);
        g2.setClip(null);
        g2.dispose();
        super.paintComponent(g);
      }
    };
    card.setLayout(new BorderLayout());
    card.setPreferredSize(new Dimension(168, 248));
    card.setBorder(new EmptyBorder(10, 10, 12, 10));
    card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

    JPanel topRow = new JPanel(new BorderLayout());
    topRow.setOpaque(false);
    topRow.add(Theme.badge(item.quality(), new Color(10, 13, 22, 175), Theme.TEXT), BorderLayout.WEST);
    topRow.add(Theme.badge("★ " + item.rating(), new Color(10, 13, 22, 175), Theme.GOLD_BRIGHT), BorderLayout.EAST);

    JPanel bottom = new JPanel();
    bottom.setOpaque(false);
    bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
    JLabel title = new JLabel(item.title());
    title.setFont(Theme.font(Font.BOLD, 14.5f));
    title.setForeground(Theme.TEXT);
    JLabel sub = new JLabel(item.year() + "  ·  " + item.type());
    sub.setFont(Theme.font(Font.PLAIN, 12f));
    sub.setForeground(Theme.TEXT_MUTED);
    bottom.add(title);
    bottom.add(Box.createVerticalStrut(3));
    bottom.add(sub);

    card.add(topRow, BorderLayout.NORTH);
    card.add(bottom, BorderLayout.SOUTH);

    card.addMouseListener(new MouseAdapter() {
      @Override public void mouseEntered(MouseEvent e) { card.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), Theme.GOLD); }
      @Override public void mouseExited(MouseEvent e) { card.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), Theme.BORDER); }
      @Override public void mouseClicked(MouseEvent e) { showDetailsDialog(item); }
    });
    // Keep fill transparent so custom art paints cleanly underneath border
    card.setColors(new Color(0, 0, 0, 0), new Color(0, 0, 0, 0), Theme.BORDER);
    return card;
  }

  private void openPlayer(MediaCatalog.MediaCard item) {
    if (activePlayer != null) activePlayer.stopTimer();
    activePlayer = new PlayerOverlay(item, prefs, () -> showShell());
    frame.setContentPane(activePlayer);
    frame.revalidate();
    frame.repaint();
  }

  private void showDetailsDialog(MediaCatalog.MediaCard item) {
    JDialog dlg = new JDialog(frame, item.title(), true);
    dlg.setSize(620, 400);
    dlg.setLocationRelativeTo(frame);

    Theme.RoundedPanel body = new Theme.RoundedPanel(0, Theme.SURFACE, Theme.BG, null);
    body.setLayout(new BorderLayout(0, 16));
    body.setBorder(new EmptyBorder(26, 28, 24, 28));

    JPanel head = new JPanel();
    head.setOpaque(false);
    head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
    JLabel title = new JLabel(item.title());
    title.setFont(Theme.font(Font.BOLD, 28f));
    title.setForeground(Theme.TEXT);
    JLabel meta = new JLabel(item.year() + "  ·  " + item.type() + "  ·  " + item.genre() + "  ·  ★ " + item.rating() + "  ·  " + item.quality());
    meta.setFont(Theme.font(Font.BOLD, 13f));
    meta.setForeground(Theme.GOLD);
    head.add(title);
    head.add(Box.createVerticalStrut(6));
    head.add(meta);

    JTextArea syn = new JTextArea(item.synopsis() + "\n\nAvailable Streams:\n• Direct 4K Stream (CosmiStream Open Cinema)\n• IntroDB Skip Segments + Chapter Fallback enabled"
        + (item.nextEpisodeCode() != null ? "\n• Up Next: " + item.nextEpisodeCode() + " · " + item.nextEpisodeTitle() : ""));
    syn.setEditable(false);
    syn.setOpaque(false);
    syn.setLineWrap(true);
    syn.setWrapStyleWord(true);
    syn.setForeground(Theme.TEXT_MUTED);
    syn.setFont(Theme.font(Font.PLAIN, 14f));

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    footer.setOpaque(false);
    Theme.PillButton closeBtn = new Theme.PillButton("Close", Theme.PillButton.Style.SUBTLE);
    closeBtn.addActionListener(e -> dlg.dispose());
    Theme.PillButton playBtn = new Theme.PillButton("▶  Play Stream", Theme.PillButton.Style.PRIMARY_GOLD);
    playBtn.addActionListener(e -> {
      dlg.dispose();
      openPlayer(item);
    });
    footer.add(closeBtn);
    footer.add(playBtn);

    body.add(head, BorderLayout.NORTH);
    body.add(syn, BorderLayout.CENTER);
    body.add(footer, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.setVisible(true);
  }

  // =========================================================================
  // 4. DISCOVER / LIBRARY / CALENDAR / IPTV / ADD-ONS / SETTINGS
  // =========================================================================

  private JComponent buildDiscoverPage() {
    JPanel root = new JPanel(new BorderLayout(0, 16));
    root.setOpaque(false);
    root.setBorder(new EmptyBorder(8, 28, 24, 28));

    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    top.add(sectionHeader("Discover", "Browse catalogs across movies, series, and installed add-ons"));
    top.add(Box.createVerticalStrut(12));

    JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
    filterBar.setOpaque(false);
    filterBar.setAlignmentX(Component.LEFT_ALIGNMENT);
    String[] filters = {"All", "Movie", "Series", "Sci-Fi", "Fantasy", "Animation", "Action"};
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
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(8, 28, 28, 28));

    content.add(sectionHeader("My Library · " + profile, "Unified Watchlist, Local, Jellyfin & Kodi items"));
    content.add(Box.createVerticalStrut(16));

    JPanel grid = new JPanel(new FlowLayout(FlowLayout.LEFT, 16, 16));
    grid.setOpaque(false);
    grid.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (MediaCatalog.MediaCard item : MediaCatalog.CATALOG) {
      if (libraryIds.contains(item.id())) {
        grid.add(buildPosterCard(item));
      }
    }
    if (grid.getComponentCount() == 0) {
      JLabel empty = new JLabel("Your library is empty — click \"+ My Library\" on any title to save it here.");
      empty.setForeground(Theme.TEXT_MUTED);
      empty.setFont(Theme.font(Font.PLAIN, 14.5f));
      grid.add(empty);
    }
    content.add(grid);
    return Theme.modernScroll(content, false);
  }

  private JComponent buildCalendarPage() {
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(8, 28, 28, 28));

    content.add(sectionHeader("Release Calendar", "Upcoming episodes synced via Trakt when connected"));
    content.add(Box.createVerticalStrut(18));

    for (MediaCatalog.CalendarSlot slot : MediaCatalog.CALENDAR) {
      Theme.RoundedPanel row = new Theme.RoundedPanel(16, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
      row.setLayout(new BorderLayout(16, 0));
      row.setBorder(new EmptyBorder(16, 20, 16, 20));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 76));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);

      JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
      left.setOpaque(false);
      left.add(Theme.badge(slot.dayLabel(), Theme.GOLD_DIM, Theme.GOLD_BRIGHT));
      JLabel show = new JLabel(slot.showTitle() + "  ·  " + slot.episodeCode() + " — " + slot.episodeTitle());
      show.setFont(Theme.font(Font.BOLD, 14.5f));
      show.setForeground(Theme.TEXT);
      left.add(show);

      JLabel time = new JLabel(slot.airTime());
      time.setFont(Theme.font(Font.BOLD, 13f));
      time.setForeground(Theme.TEXT_MUTED);

      row.add(left, BorderLayout.WEST);
      row.add(time, BorderLayout.EAST);
      content.add(row);
      content.add(Box.createVerticalStrut(10));
    }
    return Theme.modernScroll(content, false);
  }

  private JComponent buildIptvPage() {
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(8, 28, 28, 28));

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

      Theme.PillButton watch = new Theme.PillButton("▶  Watch Live", Theme.PillButton.Style.GLASS);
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

  private JComponent buildAddonsPage() {
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(8, 28, 28, 28));

    JPanel head = new JPanel(new BorderLayout());
    head.setOpaque(false);
    head.setMaximumSize(new Dimension(Integer.MAX_VALUE, 56));
    head.setAlignmentX(Component.LEFT_ALIGNMENT);
    head.add(sectionHeader("Add-ons & Providers", "Isolated data-only Stremio add-ons and core integrations"), BorderLayout.WEST);

    Theme.PillButton installBtn = new Theme.PillButton("＋  Install Add-on URL", Theme.PillButton.Style.PRIMARY_GOLD);
    installBtn.addActionListener(e -> {
      String url = JOptionPane.showInputDialog(frame, "Stremio manifest URL (https://.../manifest.json):");
      if (url != null && url.trim().startsWith("https://")) {
        addons.add(new MediaCatalog.AddonItem("user." + addons.size(), "Custom Stremio Add-on", "1.0.0", url.trim(), List.of("NETWORK", "STREAM"), true));
        rebuildPages();
        navigateTo("Add-ons");
      }
    });
    head.add(installBtn, BorderLayout.EAST);
    content.add(head);
    content.add(Box.createVerticalStrut(18));

    for (int i = 0; i < addons.size(); i++) {
      final int idx = i;
      MediaCatalog.AddonItem addon = addons.get(i);
      Theme.RoundedPanel row = new Theme.RoundedPanel(16, Theme.SURFACE, Theme.SURFACE, Theme.BORDER);
      row.setLayout(new BorderLayout(16, 0));
      row.setBorder(new EmptyBorder(16, 20, 16, 20));
      row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 96));
      row.setAlignmentX(Component.LEFT_ALIGNMENT);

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
      info.add(Box.createVerticalStrut(4));
      info.add(desc);
      info.add(capRow);

      JPanel right = new JPanel(new GridBagLayout());
      right.setOpaque(false);
      right.add(new Theme.ToggleSwitch(addon.enabled(), on ->
          addons.set(idx, new MediaCatalog.AddonItem(addon.id(), addon.name(), addon.version(), addon.description(), addon.caps(), on))
      ));

      row.add(info, BorderLayout.CENTER);
      row.add(right, BorderLayout.EAST);
      content.add(row);
      content.add(Box.createVerticalStrut(10));
    }
    return Theme.modernScroll(content, false);
  }

  private JComponent buildSettingsPage() {
    JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setBorder(new EmptyBorder(8, 28, 32, 28));

    content.add(sectionHeader("Settings", "Playback automation, auto-update, HDR & profile preferences"));
    content.add(Box.createVerticalStrut(18));

    // Card 1: Appearance & Custom Themes
    Theme.RoundedPanel themeCard = settingsCard("Appearance & Custom Themes");
    themeCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 360));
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
    Theme.PillButton importThemeBtn = new Theme.PillButton("Import Theme JSON", Theme.PillButton.Style.GLASS);
    importThemeBtn.addActionListener(e -> openImportThemeDialog());
    Theme.PillButton exportThemeBtn = new Theme.PillButton("Export Active JSON", Theme.PillButton.Style.SUBTLE);
    exportThemeBtn.addActionListener(e -> showExportThemeDialog());
    themeActions.add(createThemeBtn);
    themeActions.add(importThemeBtn);
    themeActions.add(exportThemeBtn);
    themeCard.add(themeActions);
    content.add(themeCard);
    content.add(Box.createVerticalStrut(16));

    // Card 2: Intro Skip & Next Episode (Nuvio-style)
    Theme.RoundedPanel playbackCard = settingsCard("Intro Skip & Next Episode (Nuvio-Style)");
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
    content.add(playbackCard);
    content.add(Box.createVerticalStrut(16));

    // Card 2: Auto-Update
    Theme.RoundedPanel updateCard = settingsCard("Auto-Update");
    AutoUpdateClient.PackageMode mode = AutoUpdateClient.detectMode();
    updateCard.add(settingsRow("Auto-check on startup", "Check CodeFloe releases automatically when launching CosmiStream", new Theme.ToggleSwitch(
        Boolean.parseBoolean(prefs.getProperty("update.auto", "true")),
        on -> { prefs.setProperty("update.auto", Boolean.toString(on)); savePrefs(); }
    )));

    updateStatusLabel = new JLabel("Version " + AutoUpdateClient.CURRENT_VERSION + "  ·  Package: " + mode);
    updateStatusLabel.setFont(Theme.font(Font.PLAIN, 13f));
    updateStatusLabel.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton checkBtn = new Theme.PillButton("Check for Updates", Theme.PillButton.Style.PRIMARY_GOLD);
    checkBtn.addActionListener(e -> checkUpdatesAsync(true));
    updateCard.add(settingsRow("Current Installation", updateStatusLabel, checkBtn));
    content.add(updateCard);
    content.add(Box.createVerticalStrut(16));

    // Card 3: Video & HDR
    Theme.RoundedPanel videoCard = settingsCard("Video & HDR Pipeline");
    String[] hdrModes = {"AUTO", "PASSTHROUGH", "TONE_MAP", "FORCE_SDR"};
    videoCard.add(settingsRow("HDR Negotiation Policy", "Native HDR10/DV/HLG output, HDR10 fallback, or SDR tone mapping", styledCombo(hdrModes, prefs.getProperty("hdr.policy", "AUTO"), v -> {
      prefs.setProperty("hdr.policy", v); savePrefs();
    })));
    videoCard.add(settingsRow("GNU/Linux Backend", "mpv JSON-IPC with gpu-next, hwdec=auto-safe & private socket", Theme.badge("ACTIVE", new Color(56, 201, 142, 36), Theme.EMERALD)));
    content.add(videoCard);

    return Theme.modernScroll(content, false);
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
      pick.setForeground(idx == 5 || idx == 3 ? Theme.NAVY_TEXT : Theme.TEXT);
      pick.addActionListener(e -> {
        Color picked = JColorChooser.showDialog(dlg, "Pick " + labels[idx], chosen[idx]);
        if (picked != null) {
          chosen[idx] = picked;
          pick.setText(Theme.toHex(picked));
          pick.setBackground(picked);
        }
      });
      form.add(pick);
    }

    JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    footer.setOpaque(false);
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE);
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
    card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 460));

    JLabel heading = new JLabel(title);
    heading.setFont(Theme.font(Font.BOLD, 17f));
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
        new EmptyBorder(12, 0, 12, 0)
    ));
    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 68));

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
    box.setPreferredSize(new Dimension(148, 34));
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
  // 5. AUTO-UPDATE CHECK & INSTALL FLOW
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
      pad.setBorder(new EmptyBorder(0, 28, 10, 28));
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
