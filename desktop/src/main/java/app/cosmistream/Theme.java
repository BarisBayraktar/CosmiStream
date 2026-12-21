package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dynamic Nuvio / Stremio inspired theme engine supporting built-in presets
 * and user-created / imported custom themes persisted under ~/.config/cosmistream/themes/.
 */
final class Theme {

  record Palette(
      String id,
      String name,
      Color bg,
      Color sidebar,
      Color surface,
      Color accent,
      Color secondaryAccent,
      Color text,
      Color mutedText,
      boolean builtIn
  ) {
    Color surfaceAlt() { return blend(surface, Color.WHITE, 0.08f); }
    Color border() { return blend(surface, text, 0.14f); }
    Color borderStrong() { return blend(surface, text, 0.28f); }
    Color accentBright() { return blend(accent, Color.WHITE, 0.22f); }
    Color accentDim() { return new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 44); }
    Color textDim() { return blend(bg, mutedText, 0.55f); }
    Color onAccent() {
      double lum = (0.299 * accent.getRed() + 0.587 * accent.getGreen() + 0.114 * accent.getBlue()) / 255.0;
      return lum > 0.52 ? new Color(11, 19, 43) : new Color(248, 250, 252);
    }
  }

  static final List<Palette> BUILT_IN = List.of(
      new Palette("cosmic-gold", "Cosmic Gold",
          hex("#0A0D16"), hex("#0E1322"), hex("#151C2E"), hex("#D4A353"), hex("#6092FF"),
          hex("#F5F7FC"), hex("#92A0BD"), true),
      new Palette("nuvio-midnight", "Nuvio Midnight",
          hex("#06070B"), hex("#0B0D14"), hex("#131622"), hex("#8B5CF6"), hex("#38BDF8"),
          hex("#F8FAFC"), hex("#94A3B8"), true),
      new Palette("stremio-deep", "Stremio Deep",
          hex("#0C0B1D"), hex("#12102B"), hex("#1B183D"), hex("#7B5BF5"), hex("#22D3EE"),
          hex("#F4F3FF"), hex("#A5A3C7"), true),
      new Palette("emerald-cinema", "Emerald Cinema",
          hex("#081213"), hex("#0D1A1C"), hex("#142629"), hex("#34D399"), hex("#60A5FA"),
          hex("#F0FDF9"), hex("#8FB3AC"), true),
      new Palette("crimson-theater", "Crimson Theater",
          hex("#120A0E"), hex("#1A0F14"), hex("#26161E"), hex("#F43F5E"), hex("#FB923C"),
          hex("#FFF1F2"), hex("#B8959D"), true),
      new Palette("oled-obsidian", "OLED Obsidian",
          hex("#06070A"), hex("#0A0B0F"), hex("#13151B"), hex("#D4A353"), hex("#6092FF"),
          hex("#F8FAFC"), hex("#94A3B8"), true),
      new Palette("cosmic-light", "Cosmic Light",
          hex("#FAF6EC"), hex("#F3ECDC"), hex("#FFFDF8"), hex("#B8842E"), hex("#2563EB"),
          hex("#0E1629"), hex("#5A657D"), true)
  );

  // Active live theme colors (updated atomically when switching themes)
  static Color BG;
  static Color SIDEBAR;
  static Color SURFACE;
  static Color SURFACE_ALT;
  static Color BORDER;
  static Color BORDER_STRONG;
  static Color GOLD;
  static Color GOLD_BRIGHT;
  static Color GOLD_DIM;
  static Color INDIGO;
  static Color EMERALD = new Color(56, 201, 142);
  static Color DANGER = new Color(235, 92, 108);
  static Color CREAM = new Color(253, 246, 227);
  static Color NAVY_TEXT;
  static Color TEXT;
  static Color TEXT_MUTED;
  static Color TEXT_DIM;

  private static Palette activePalette = BUILT_IN.get(0);
  private static final Map<String, Palette> ALL_THEMES = new LinkedHashMap<>();
  private static final String FONT_FAMILY = resolveFontFamily();

  static {
    for (Palette p : BUILT_IN) {
      ALL_THEMES.put(p.id(), p);
    }
    applyPalette(BUILT_IN.get(0));
  }

  private Theme() {}

  static Palette active() { return activePalette; }

  static List<Palette> allThemes() { return new ArrayList<>(ALL_THEMES.values()); }

  static void loadCustomThemes(Path themesDir) {
    if (!Files.isDirectory(themesDir)) return;
    try (var stream = Files.list(themesDir)) {
      stream.filter(p -> p.getFileName().toString().endsWith(".properties"))
          .forEach(file -> {
            try (InputStream in = Files.newInputStream(file)) {
              Properties props = new Properties();
              props.load(in);
              Palette custom = fromProperties(props);
              if (custom != null && !isBuiltInId(custom.id())) {
                ALL_THEMES.put(custom.id(), custom);
              }
            } catch (Exception ignored) {}
          });
    } catch (IOException ignored) {}
  }

  static void saveCustomTheme(Path themesDir, Palette palette) throws IOException {
    Files.createDirectories(themesDir);
    String safeFile = palette.id().replaceAll("[^a-zA-Z0-9_-]", "_") + ".properties";
    Properties props = new Properties();
    props.setProperty("id", palette.id());
    props.setProperty("name", palette.name());
    props.setProperty("bg", toHex(palette.bg()));
    props.setProperty("sidebar", toHex(palette.sidebar()));
    props.setProperty("surface", toHex(palette.surface()));
    props.setProperty("accent", toHex(palette.accent()));
    props.setProperty("secondaryAccent", toHex(palette.secondaryAccent()));
    props.setProperty("text", toHex(palette.text()));
    props.setProperty("mutedText", toHex(palette.mutedText()));
    try (OutputStream out = Files.newOutputStream(themesDir.resolve(safeFile))) {
      props.store(out, "CosmiStream custom theme");
    }
    ALL_THEMES.put(palette.id(), palette);
  }

  static boolean deleteCustomTheme(Path themesDir, String id) {
    Palette p = ALL_THEMES.get(id);
    if (p == null || p.builtIn()) return false;
    ALL_THEMES.remove(id);
    String safeFile = id.replaceAll("[^a-zA-Z0-9_-]", "_") + ".properties";
    try {
      Files.deleteIfExists(themesDir.resolve(safeFile));
    } catch (IOException ignored) {}
    if (activePalette.id().equals(id)) {
      applyPalette(BUILT_IN.get(0));
    }
    return true;
  }

  static Palette parseThemeJson(String json) {
    String name = extractJsonStr(json, "name");
    String bg = extractJsonStr(json, "backgroundHex");
    String sidebar = extractJsonStr(json, "sidebarHex");
    String surface = extractJsonStr(json, "surfaceHex");
    String accent = extractJsonStr(json, "accentHex");
    String secondary = extractJsonStr(json, "secondaryAccentHex");
    String text = extractJsonStr(json, "textHex");
    String muted = extractJsonStr(json, "mutedTextHex");
    if (name == null || name.isBlank() || bg == null || surface == null || accent == null) {
      throw new IllegalArgumentException("JSON must include name, backgroundHex, surfaceHex, and accentHex.");
    }
    String rawId = extractJsonStr(json, "id");
    String id = (rawId != null && !rawId.isBlank() && !isBuiltInId(rawId))
        ? rawId.toLowerCase().replaceAll("[^a-z0-9_-]", "-")
        : "custom-" + name.toLowerCase().replaceAll("[^a-z0-9]+", "-");
    Color bgCol = parseHexStrict(bg);
    Color surfCol = parseHexStrict(surface);
    Color sideCol = sidebar != null ? parseHexStrict(sidebar) : blend(bgCol, surfCol, 0.45f);
    Color accCol = parseHexStrict(accent);
    Color secCol = secondary != null ? parseHexStrict(secondary) : INDIGO;
    Color txtCol = text != null ? parseHexStrict(text) : hex("#F5F7FC");
    Color mutCol = muted != null ? parseHexStrict(muted) : blend(bgCol, txtCol, 0.62f);
    return new Palette(id, name.trim(), bgCol, sideCol, surfCol, accCol, secCol, txtCol, mutCol, false);
  }

  static String toThemeJson(Palette p) {
    return "{\n"
        + "  \"id\": \"" + escapeJson(p.id()) + "\",\n"
        + "  \"name\": \"" + escapeJson(p.name()) + "\",\n"
        + "  \"backgroundHex\": \"" + toHex(p.bg()) + "\",\n"
        + "  \"sidebarHex\": \"" + toHex(p.sidebar()) + "\",\n"
        + "  \"surfaceHex\": \"" + toHex(p.surface()) + "\",\n"
        + "  \"accentHex\": \"" + toHex(p.accent()) + "\",\n"
        + "  \"secondaryAccentHex\": \"" + toHex(p.secondaryAccent()) + "\",\n"
        + "  \"textHex\": \"" + toHex(p.text()) + "\",\n"
        + "  \"mutedTextHex\": \"" + toHex(p.mutedText()) + "\"\n"
        + "}";
  }

  static void selectById(String id) {
    Palette target = ALL_THEMES.getOrDefault(id, BUILT_IN.get(0));
    applyPalette(target);
  }

  static void applyPalette(Palette p) {
    activePalette = p;
    BG = p.bg();
    SIDEBAR = p.sidebar();
    SURFACE = p.surface();
    SURFACE_ALT = p.surfaceAlt();
    BORDER = p.border();
    BORDER_STRONG = p.borderStrong();
    GOLD = p.accent();
    GOLD_BRIGHT = p.accentBright();
    GOLD_DIM = p.accentDim();
    INDIGO = p.secondaryAccent();
    NAVY_TEXT = p.onAccent();
    TEXT = p.text();
    TEXT_MUTED = p.mutedText();
    TEXT_DIM = p.textDim();
    applyGlobalDefaults();
  }

  private static boolean isBuiltInId(String id) {
    return BUILT_IN.stream().anyMatch(p -> p.id().equals(id));
  }

  private static Palette fromProperties(Properties props) {
    String id = props.getProperty("id");
    String name = props.getProperty("name");
    if (id == null || id.isBlank() || name == null || name.isBlank()) return null;
    return new Palette(
        id.trim(),
        name.trim(),
        parseHexStrict(props.getProperty("bg", "#0A0D16")),
        parseHexStrict(props.getProperty("sidebar", "#0E1322")),
        parseHexStrict(props.getProperty("surface", "#151C2E")),
        parseHexStrict(props.getProperty("accent", "#D4A353")),
        parseHexStrict(props.getProperty("secondaryAccent", "#6092FF")),
        parseHexStrict(props.getProperty("text", "#F5F7FC")),
        parseHexStrict(props.getProperty("mutedText", "#92A0BD")),
        false
    );
  }

  static Color hex(String s) {
    return Color.decode(s);
  }

  static Color parseHexStrict(String s) {
    if (s == null || !s.trim().matches("^#[0-9A-Fa-f]{6}$")) {
      throw new IllegalArgumentException("Invalid hex color: " + s + " (use #RRGGBB)");
    }
    return Color.decode(s.trim());
  }

  static String toHex(Color c) {
    return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
  }

  static Color blend(Color a, Color b, float ratio) {
    float r = Math.max(0f, Math.min(1f, ratio));
    int red = Math.round(a.getRed() * (1 - r) + b.getRed() * r);
    int grn = Math.round(a.getGreen() * (1 - r) + b.getGreen() * r);
    int blu = Math.round(a.getBlue() * (1 - r) + b.getBlue() * r);
    return new Color(red, grn, blu);
  }

  private static String extractJsonStr(String json, String key) {
    Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
    return m.find() ? m.group(1) : null;
  }

  private static String escapeJson(String s) {
    return s.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static String resolveFontFamily() {
    String[] preferred = {"Inter", "Noto Sans", "Ubuntu", "Cantarell", "DejaVu Sans", Font.SANS_SERIF};
    java.util.Set<String> available = java.util.Set.of(
        GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()
    );
    for (String f : preferred) {
      if (available.contains(f)) return f;
    }
    return Font.SANS_SERIF;
  }

  static Font font(int style, float size) {
    return new Font(FONT_FAMILY, style, Math.round(size)).deriveFont(size);
  }

  static void applyGlobalDefaults() {
    UIManager.put("Panel.background", BG);
    UIManager.put("OptionPane.background", SURFACE);
    UIManager.put("OptionPane.messageForeground", TEXT);
    UIManager.put("Label.foreground", TEXT);
    UIManager.put("TextField.background", SURFACE_ALT);
    UIManager.put("TextField.foreground", TEXT);
    UIManager.put("TextField.caretForeground", GOLD);
    UIManager.put("ComboBox.background", SURFACE_ALT);
    UIManager.put("ComboBox.foreground", TEXT);
    UIManager.put("ComboBox.selectionBackground", GOLD);
    UIManager.put("ComboBox.selectionForeground", NAVY_TEXT);
    UIManager.put("Button.background", SURFACE_ALT);
    UIManager.put("Button.foreground", TEXT);
    UIManager.put("ToolTip.background", SURFACE_ALT);
    UIManager.put("ToolTip.foreground", TEXT);
    UIManager.put("ScrollPane.background", BG);
    UIManager.put("Viewport.background", BG);
  }

  static void enableAA(Graphics2D g) {
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
  }

  static class RoundedPanel extends JPanel {
    private final int radius;
    private Color fillTop;
    private Color fillBottom;
    private Color strokeColor;

    RoundedPanel(int radius, Color fill) {
      this(radius, fill, fill, BORDER);
    }

    RoundedPanel(int radius, Color fillTop, Color fillBottom, Color strokeColor) {
      this.radius = radius;
      this.fillTop = fillTop;
      this.fillBottom = fillBottom;
      this.strokeColor = strokeColor;
      setOpaque(false);
    }

    void setColors(Color top, Color bottom, Color stroke) {
      this.fillTop = top;
      this.fillBottom = bottom;
      this.strokeColor = stroke;
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      Shape shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, radius, radius);
      if (fillTop.equals(fillBottom)) {
        g2.setColor(fillTop);
      } else {
        g2.setPaint(new GradientPaint(0, 0, fillTop, w, h, fillBottom));
      }
      g2.fill(shape);
      if (strokeColor != null) {
        g2.setColor(strokeColor);
        g2.setStroke(new BasicStroke(1f));
        g2.draw(shape);
      }
      g2.dispose();
      super.paintComponent(g);
    }
  }

  static class PillButton extends JButton {
    enum Style { PRIMARY_GOLD, GLASS, SUBTLE, OUTLINE, DANGER }

    private final Style style;
    private final int radius;
    private boolean hovered = false;

    PillButton(String text, Style style) {
      this(text, style, 999);
    }

    PillButton(String text, Style style, int radius) {
      super(text);
      this.style = style;
      this.radius = radius;
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(font(Font.BOLD, 13.5f));
      setBorder(new EmptyBorder(10, 22, 10, 22));
      setForeground(style == Style.PRIMARY_GOLD ? NAVY_TEXT : TEXT);
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      int arc = Math.min(radius, h);
      Shape shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, arc, arc);

      if (style == Style.PRIMARY_GOLD) {
        Color c1 = hovered ? GOLD_BRIGHT : GOLD;
        Color c2 = hovered ? GOLD : blend(GOLD, Color.BLACK, 0.16f);
        g2.setPaint(new GradientPaint(0, 0, c1, w, h, c2));
        g2.fill(shape);
      } else if (style == Style.GLASS) {
        g2.setColor(hovered ? new Color(255, 255, 255, 36) : new Color(255, 255, 255, 18));
        g2.fill(shape);
        g2.setColor(hovered ? GOLD : new Color(255, 255, 255, 52));
        g2.draw(shape);
      } else if (style == Style.OUTLINE) {
        g2.setColor(hovered ? SURFACE_ALT : new Color(0, 0, 0, 0));
        g2.fill(shape);
        g2.setColor(hovered ? GOLD : BORDER_STRONG);
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(shape);
      } else if (style == Style.DANGER) {
        g2.setColor(hovered ? new Color(235, 92, 108, 65) : new Color(235, 92, 108, 35));
        g2.fill(shape);
        g2.setColor(DANGER);
        g2.draw(shape);
      } else {
        g2.setColor(hovered ? SURFACE_ALT : SURFACE);
        g2.fill(shape);
        g2.setColor(hovered ? BORDER_STRONG : BORDER);
        g2.draw(shape);
      }
      g2.dispose();
      super.paintComponent(g);
    }
  }

  /** Circular translucent icon action button (Prime Video / Stremio Kai style). */
  static class CircleIconButton extends JButton {
    private boolean hovered = false;
    private boolean active = false;

    CircleIconButton(String glyph, String tooltip, int size) {
      super(glyph);
      setToolTipText(tooltip);
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(font(Font.BOLD, size >= 44 ? 17f : 14f));
      setForeground(TEXT);
      setPreferredSize(new Dimension(size, size));
      setMinimumSize(new Dimension(size, size));
      setMaximumSize(new Dimension(size, size));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void setActive(boolean active) {
      this.active = active;
      setForeground(active ? NAVY_TEXT : TEXT);
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      if (active) {
        g2.setColor(GOLD);
        g2.fillOval(1, 1, w - 2, h - 2);
      } else {
        g2.setColor(hovered ? new Color(255, 255, 255, 42) : new Color(255, 255, 255, 20));
        g2.fillOval(1, 1, w - 2, h - 2);
        g2.setColor(hovered ? GOLD : new Color(255, 255, 255, 60));
        g2.setStroke(new BasicStroke(1.2f));
        g2.drawOval(1, 1, w - 2, h - 2);
      }
      g2.dispose();
      super.paintComponent(g);
    }
  }

  /** Slim icon+label rail button inspired by Stremio Kai / Nuvio left rail. */
  static class RailButton extends JButton {
    private final String glyph;
    private final String label;
    private boolean active = false;
    private boolean hovered = false;

    RailButton(String glyph, String label) {
      this.glyph = glyph;
      this.label = label;
      setToolTipText(label);
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setPreferredSize(new Dimension(64, 54));
      setMaximumSize(new Dimension(64, 54));
      setAlignmentX(Component.CENTER_ALIGNMENT);
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void setActive(boolean active) {
      this.active = active;
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      if (active) {
        g2.setColor(GOLD_DIM);
        g2.fillRoundRect(4, 2, w - 8, h - 4, 14, 14);
        g2.setColor(GOLD);
        g2.fillRoundRect(0, 12, 3, h - 24, 3, 3);
      } else if (hovered) {
        g2.setColor(new Color(255, 255, 255, 16));
        g2.fillRoundRect(4, 2, w - 8, h - 4, 14, 14);
      }
      g2.setFont(font(Font.BOLD, 17f));
      g2.setColor(active ? GOLD_BRIGHT : (hovered ? TEXT : TEXT_MUTED));
      FontMetrics fmIcon = g2.getFontMetrics();
      g2.drawString(glyph, (w - fmIcon.stringWidth(glyph)) / 2, 26);

      g2.setFont(font(active ? Font.BOLD : Font.PLAIN, 10f));
      g2.setColor(active ? TEXT : TEXT_MUTED);
      FontMetrics fmLbl = g2.getFontMetrics();
      g2.drawString(label, (w - fmLbl.stringWidth(label)) / 2, 43);
      g2.dispose();
    }
  }

  static class NavButton extends JButton {
    private boolean active = false;
    private boolean hovered = false;

    NavButton(String icon, String label) {
      super(icon + "   " + label);
      setHorizontalAlignment(SwingConstants.LEFT);
      setOpaque(false);
      setContentAreaFilled(false);
      setBorderPainted(false);
      setFocusPainted(false);
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      setFont(font(Font.BOLD, 14f));
      setForeground(TEXT_MUTED);
      setBorder(new EmptyBorder(11, 18, 11, 16));
      setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
      });
    }

    void setActive(boolean active) {
      this.active = active;
      setForeground(active ? TEXT : TEXT_MUTED);
      repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      if (active) {
        g2.setColor(GOLD_DIM);
        g2.fillRoundRect(4, 2, w - 8, h - 4, 12, 12);
        g2.setColor(GOLD);
        g2.fillRoundRect(4, 10, 4, h - 20, 4, 4);
      } else if (hovered) {
        g2.setColor(new Color(255, 255, 255, 14));
        g2.fillRoundRect(4, 2, w - 8, h - 4, 12, 12);
      }
      g2.dispose();
      super.paintComponent(g);
    }
  }

  static JComponent badge(String text, Color bg, Color fg) {
    JLabel label = new JLabel(text) {
      @Override
      protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        enableAA(g2);
        g2.setColor(bg);
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), 999, 999);
        g2.dispose();
        super.paintComponent(g);
      }
    };
    label.setOpaque(false);
    label.setForeground(fg);
    label.setFont(font(Font.BOLD, 11f));
    label.setBorder(new EmptyBorder(4, 10, 4, 10));
    return label;
  }

  static class ToggleSwitch extends JComponent {
    private boolean selected;
    private boolean hovered;
    private final java.util.function.Consumer<Boolean> onChange;

    ToggleSwitch(boolean initial, java.util.function.Consumer<Boolean> onChange) {
      this.selected = initial;
      this.onChange = onChange;
      setPreferredSize(new Dimension(48, 26));
      setMaximumSize(new Dimension(48, 26));
      setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { hovered = true; repaint(); }
        @Override public void mouseExited(MouseEvent e) { hovered = false; repaint(); }
        @Override public void mouseClicked(MouseEvent e) {
          selected = !selected;
          repaint();
          if (onChange != null) onChange.accept(selected);
        }
      });
    }

    @Override
    protected void paintComponent(Graphics g) {
      Graphics2D g2 = (Graphics2D) g.create();
      enableAA(g2);
      int w = getWidth();
      int h = getHeight();
      g2.setColor(selected ? GOLD : (hovered ? BORDER_STRONG : BORDER));
      g2.fillRoundRect(0, 0, w, h, h, h);
      int knob = h - 6;
      int kx = selected ? w - knob - 3 : 3;
      g2.setColor(selected ? NAVY_TEXT : TEXT);
      g2.fillOval(kx, 3, knob, knob);
      g2.dispose();
    }
  }

  static JScrollPane modernScroll(Component view, boolean horizontal) {
    JScrollPane sp = new JScrollPane(view);
    sp.setBorder(BorderFactory.createEmptyBorder());
    sp.setOpaque(false);
    sp.getViewport().setOpaque(false);
    sp.getVerticalScrollBar().setUnitIncrement(24);
    sp.getHorizontalScrollBar().setUnitIncrement(28);
    if (horizontal) {
      sp.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER);
      sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
    } else {
      sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    }
    styleScrollBar(sp.getVerticalScrollBar());
    styleScrollBar(sp.getHorizontalScrollBar());
    return sp;
  }

  private static void styleScrollBar(JScrollBar bar) {
    bar.setOpaque(false);
    bar.setPreferredSize(new Dimension(8, 8));
    bar.setUI(new BasicScrollBarUI() {
      @Override protected void configureScrollBarColors() {
        thumbColor = new Color(110, 126, 165, 130);
        trackColor = new Color(0, 0, 0, 0);
      }
      @Override protected JButton createDecreaseButton(int orientation) { return zeroButton(); }
      @Override protected JButton createIncreaseButton(int orientation) { return zeroButton(); }
      private JButton zeroButton() {
        JButton b = new JButton();
        b.setPreferredSize(new Dimension(0, 0));
        return b;
      }
      @Override protected void paintTrack(Graphics g, JComponent c, Rectangle r) {}
      @Override protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
        if (r.isEmpty() || !bar.isEnabled()) return;
        Graphics2D g2 = (Graphics2D) g.create();
        enableAA(g2);
        g2.setColor(isDragging ? GOLD : thumbColor);
        g2.fillRoundRect(r.x + 1, r.y + 1, r.width - 2, r.height - 2, 8, 8);
        g2.dispose();
      }
    });
  }
}
