package app.cosmistream;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;

public final class CosmiStream {
  private static final Path CONFIG_DIR = resolveConfigDir();
  private static final Path PROFILES_FILE = CONFIG_DIR.resolve("profiles.txt");
  private static final Path PLAYBACK_PREFS_FILE = CONFIG_DIR.resolve("playback.properties");
  private static final Color BRAND_CREAM = new Color(253, 246, 227);
  private static final Color BRAND_NAVY = new Color(11, 19, 43);
  private static final Color BRAND_GOLD = new Color(201, 151, 76);

  private final JFrame frame = new JFrame("CosmiStream");
  private final CardLayout cards = new CardLayout();
  private final JPanel content = new JPanel(cards);
  private final Image appIcon = loadImage("/app/cosmistream/icon.png");
  private final Image appLogo = loadImage("/app/cosmistream/logo.png");
  private final Properties playbackPrefs = loadPlaybackPrefs();
  private String profile = "Default";

  public static void main(String[] args) {
    SwingUtilities.invokeLater(() -> new CosmiStream().start());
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
      if (in != null) {
        return ImageIO.read(in);
      }
    } catch (IOException ex) {
      System.err.println("Could not load resource " + resourcePath + ": " + ex.getMessage());
    }
    return null;
  }

  private static ImageIcon scaledIcon(Image image, int maxWidth, int maxHeight) {
    if (image == null) {
      return null;
    }
    int w = image.getWidth(null);
    int h = image.getHeight(null);
    if (w <= 0 || h <= 0) {
      return null;
    }
    double scale = Math.min((double) maxWidth / w, (double) maxHeight / h);
    int tw = Math.max(1, (int) Math.round(w * scale));
    int th = Math.max(1, (int) Math.round(h * scale));
    BufferedImage dst = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = dst.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.drawImage(image, 0, 0, tw, th, null);
    g.dispose();
    return new ImageIcon(dst);
  }

  private static Properties loadPlaybackPrefs() {
    Properties p = new Properties();
    p.setProperty("skip.intro", "PROMPT");
    p.setProperty("skip.recap", "PROMPT");
    p.setProperty("skip.credits", "PROMPT");
    p.setProperty("next.autoplay", "true");
    p.setProperty("next.countdown", "10");
    if (Files.exists(PLAYBACK_PREFS_FILE)) {
      try (InputStream in = Files.newInputStream(PLAYBACK_PREFS_FILE)) {
        p.load(in);
      } catch (IOException ex) {
        System.err.println("Failed to load playback preferences: " + ex.getMessage());
      }
    }
    return p;
  }

  private void savePlaybackPrefs() {
    try {
      Files.createDirectories(CONFIG_DIR);
      try (var out = Files.newOutputStream(PLAYBACK_PREFS_FILE)) {
        playbackPrefs.store(out, "CosmiStream playback automation settings");
      }
    } catch (IOException ex) {
      JOptionPane.showMessageDialog(
          frame,
          "Could not save playback preferences:\n" + ex.getMessage(),
          "CosmiStream",
          JOptionPane.ERROR_MESSAGE
      );
    }
  }

  private void start() {
    frame.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
    if (appIcon != null) {
      frame.setIconImage(appIcon);
    }
    frame.setMinimumSize(new Dimension(1040, 680));
    frame.setSize(1280, 800);
    frame.setLocationRelativeTo(null);
    chooseProfile();
    frame.setVisible(true);
  }

  private List<String> profiles() {
    try {
      if (Files.exists(PROFILES_FILE)) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String line : Files.readAllLines(PROFILES_FILE, StandardCharsets.UTF_8)) {
          String trimmed = sanitizeProfileName(line);
          if (!trimmed.isEmpty()) {
            unique.add(trimmed);
          }
        }
        if (!unique.isEmpty()) {
          return new ArrayList<>(unique);
        }
      }
    } catch (IOException ex) {
      System.err.println("Failed to read profiles from " + PROFILES_FILE + ": " + ex.getMessage());
    }
    return new ArrayList<>(List.of("Default"));
  }

  private boolean saveProfiles(List<String> profiles) {
    try {
      Files.createDirectories(CONFIG_DIR);
      Files.write(PROFILES_FILE, profiles, StandardCharsets.UTF_8);
      return true;
    } catch (IOException ex) {
      JOptionPane.showMessageDialog(
          frame,
          "Could not save profiles to " + PROFILES_FILE + ":\n" + ex.getMessage(),
          "CosmiStream",
          JOptionPane.ERROR_MESSAGE
      );
      return false;
    }
  }

  private static String sanitizeProfileName(String raw) {
    if (raw == null) {
      return "";
    }
    return raw.replaceAll("[\\r\\n\\u0000]", "").trim();
  }

  private void chooseProfile() {
    List<String> currentProfiles = profiles();
    JPanel panel = new JPanel(new BorderLayout(20, 20));
    panel.setBackground(BRAND_CREAM);
    panel.setBorder(new EmptyBorder(48, 80, 60, 80));

    JPanel head = new JPanel();
    head.setOpaque(false);
    head.setLayout(new BoxLayout(head, BoxLayout.Y_AXIS));
    ImageIcon logoIcon = scaledIcon(appLogo, 280, 200);
    if (logoIcon != null) {
      JLabel logoLabel = new JLabel(logoIcon);
      logoLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
      head.add(logoLabel);
    } else {
      JLabel title = new JLabel("CosmiStream", SwingConstants.CENTER);
      title.setForeground(BRAND_NAVY);
      title.setFont(title.getFont().deriveFont(Font.BOLD, 36f));
      title.setAlignmentX(Component.CENTER_ALIGNMENT);
      head.add(title);
    }
    head.add(Box.createVerticalStrut(12));
    JLabel sub = new JLabel("Who's watching?", SwingConstants.CENTER);
    sub.setForeground(BRAND_NAVY);
    sub.setFont(sub.getFont().deriveFont(20f));
    sub.setAlignmentX(Component.CENTER_ALIGNMENT);
    head.add(sub);

    JPanel buttons = new JPanel(new GridLayout(0, 3, 16, 16));
    buttons.setOpaque(false);
    for (String name : currentProfiles) {
      JButton b = new JButton("◉  " + name);
      b.setPreferredSize(new Dimension(180, 90));
      b.addActionListener(e -> {
        profile = name;
        showShell();
      });
      buttons.add(b);
    }

    JButton add = new JButton("＋ Add profile");
    add.addActionListener(e -> {
      String input = JOptionPane.showInputDialog(frame, "Profile name:");
      String cleaned = sanitizeProfileName(input);
      if (cleaned.isEmpty()) {
        return;
      }
      boolean duplicate = currentProfiles.stream().anyMatch(existing -> existing.equalsIgnoreCase(cleaned));
      if (duplicate) {
        JOptionPane.showMessageDialog(
            frame,
            "A profile named \"" + cleaned + "\" already exists.",
            "CosmiStream",
            JOptionPane.WARNING_MESSAGE
        );
        return;
      }
      currentProfiles.add(cleaned);
      if (saveProfiles(currentProfiles)) {
        chooseProfile();
      }
    });
    buttons.add(add);

    panel.add(head, BorderLayout.NORTH);
    panel.add(buttons, BorderLayout.CENTER);

    frame.setContentPane(panel);
    frame.revalidate();
    frame.repaint();
  }

  private void showShell() {
    content.removeAll();
    JPanel root = new JPanel(new BorderLayout());
    JPanel nav = new JPanel(new GridLayout(0, 1, 8, 8));
    nav.setBorder(new EmptyBorder(24, 16, 24, 16));
    nav.setPreferredSize(new Dimension(210, 0));

    ImageIcon navIcon = scaledIcon(appIcon, 32, 32);
    JLabel brand = new JLabel("CosmiStream", navIcon, SwingConstants.LEFT);
    brand.setIconTextGap(10);
    brand.setFont(brand.getFont().deriveFont(Font.BOLD, 18f));
    nav.add(brand);

    String[] names = {"Home", "Discover", "Library", "Calendar", "Add-ons", "Settings"};
    for (String name : names) {
      JButton b = new JButton(name);
      b.addActionListener(e -> cards.show(content, name));
      nav.add(b);
      content.add(page(name), name);
    }

    nav.add(Box.createVerticalStrut(20));
    JButton prof = new JButton("◉ " + profile);
    prof.addActionListener(e -> chooseProfile());
    nav.add(prof);

    root.add(nav, BorderLayout.WEST);
    root.add(content, BorderLayout.CENTER);
    frame.setContentPane(root);
    cards.show(content, "Home");
    frame.revalidate();
    frame.repaint();
  }

  private JPanel page(String name) {
    JPanel p = new JPanel(new BorderLayout(16, 16));
    p.setBorder(new EmptyBorder(28, 32, 28, 32));
    JLabel h = new JLabel(name);
    h.setFont(h.getFont().deriveFont(Font.BOLD, 30f));
    p.add(h, BorderLayout.NORTH);

    JPanel body = new JPanel();
    body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
    if (name.equals("Home")) {
      body.add(section("Continue Watching", "Nothing here yet — playback progress for " + profile + " will appear here."));
      body.add(Box.createVerticalStrut(12));
      body.add(section("Up Next", "Connect Trakt or Jellyfin to populate your personalized feed.\nNext Episode auto-play and Skip Intro overlays activate automatically during series playback."));
    } else if (name.equals("Calendar")) {
      body.add(section("Upcoming", "Trakt calendar is ready for OAuth configuration. Episodes and movie releases will be shown per profile."));
    } else if (name.equals("Add-ons")) {
      body.add(section("Installed providers", "No add-ons installed."));
      body.add(Box.createVerticalStrut(12));
      body.add(section("Provider API", "Catalog, metadata, stream, subtitle and IntroDB skip-segment providers are isolated behind the CosmiStream API."));
    } else if (name.equals("Settings")) {
      body.add(playbackAutomationPanel());
      body.add(Box.createVerticalStrut(12));
      body.add(section("Integrations", "Trakt — Not connected\nJellyfin — Not connected\nKodi — Not connected\nIntroDB Skip Segments — Ready (with embedded chapter fallback)"));
      body.add(Box.createVerticalStrut(12));
      body.add(section("Torrent engine", "libtorrent adapter — not bundled in this bootstrap build\nSupports user-supplied magnet/.torrent and add-on supplied torrent descriptors."));
    } else if (name.equals("Discover")) {
      body.add(section("Search & catalogs", "Connect metadata/catalog providers to discover movies and series."));
    } else {
      body.add(section("Unified Library", "Local, Jellyfin, Kodi and synced media will appear here."));
    }
    p.add(new JScrollPane(body), BorderLayout.CENTER);
    return p;
  }

  private JPanel playbackAutomationPanel() {
    JPanel card = new JPanel(new BorderLayout(12, 12));
    card.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(BRAND_GOLD, 1, true),
        new EmptyBorder(16, 18, 16, 18)
    ));
    card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 240));

    JLabel title = new JLabel("Playback Automation (Intro Skip & Next Episode)");
    title.setFont(title.getFont().deriveFont(Font.BOLD, 19f));
    card.add(title, BorderLayout.NORTH);

    JPanel grid = new JPanel(new GridLayout(0, 2, 12, 8));
    String[] modes = {"PROMPT", "AUTO_SKIP", "OFF"};

    JComboBox<String> introBox = new JComboBox<>(modes);
    introBox.setSelectedItem(playbackPrefs.getProperty("skip.intro", "PROMPT"));
    introBox.addActionListener(e -> {
      playbackPrefs.setProperty("skip.intro", String.valueOf(introBox.getSelectedItem()));
      savePlaybackPrefs();
    });

    JComboBox<String> recapBox = new JComboBox<>(modes);
    recapBox.setSelectedItem(playbackPrefs.getProperty("skip.recap", "PROMPT"));
    recapBox.addActionListener(e -> {
      playbackPrefs.setProperty("skip.recap", String.valueOf(recapBox.getSelectedItem()));
      savePlaybackPrefs();
    });

    JComboBox<String> creditsBox = new JComboBox<>(modes);
    creditsBox.setSelectedItem(playbackPrefs.getProperty("skip.credits", "PROMPT"));
    creditsBox.addActionListener(e -> {
      playbackPrefs.setProperty("skip.credits", String.valueOf(creditsBox.getSelectedItem()));
      savePlaybackPrefs();
    });

    JCheckBox autoNext = new JCheckBox(
        "Auto-play Next Episode (Up Next overlay)",
        Boolean.parseBoolean(playbackPrefs.getProperty("next.autoplay", "true"))
    );
    autoNext.addActionListener(e -> {
      playbackPrefs.setProperty("next.autoplay", Boolean.toString(autoNext.isSelected()));
      savePlaybackPrefs();
    });

    int initialSec = 10;
    try {
      initialSec = Math.max(3, Math.min(30, Integer.parseInt(playbackPrefs.getProperty("next.countdown", "10"))));
    } catch (NumberFormatException ignored) {}
    JSpinner countdown = new JSpinner(new SpinnerNumberModel(initialSec, 3, 30, 1));
    countdown.addChangeListener(e -> {
      playbackPrefs.setProperty("next.countdown", String.valueOf(countdown.getValue()));
      savePlaybackPrefs();
    });

    grid.add(new JLabel("Skip Intro behavior:"));
    grid.add(introBox);
    grid.add(new JLabel("Skip Recap behavior:"));
    grid.add(recapBox);
    grid.add(new JLabel("Skip Credits behavior:"));
    grid.add(creditsBox);
    grid.add(autoNext);
    JPanel spinWrap = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
    spinWrap.add(new JLabel("Up Next countdown (sec):"));
    spinWrap.add(countdown);
    grid.add(spinWrap);

    card.add(grid, BorderLayout.CENTER);
    return card;
  }

  private JPanel section(String title, String text) {
    JPanel x = new JPanel(new BorderLayout(8, 8));
    x.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createEtchedBorder(),
        new EmptyBorder(18, 18, 18, 18)
    ));
    JLabel t = new JLabel(title);
    t.setFont(t.getFont().deriveFont(Font.BOLD, 19f));
    JTextArea a = new JTextArea(text);
    a.setEditable(false);
    a.setOpaque(false);
    a.setLineWrap(true);
    a.setWrapStyleWord(true);
    x.add(t, BorderLayout.NORTH);
    x.add(a, BorderLayout.CENTER);
    x.setMaximumSize(new Dimension(Integer.MAX_VALUE, 160));
    return x;
  }
}
