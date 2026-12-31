package app.cosmistream;

import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.RadialGradientPaint;
import java.awt.Window;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.border.AbstractBorder;
import javax.swing.text.JTextComponent;

/**
 * The app's questions, messages, and modal dialog chrome, in its own style (Swing's JOptionPane shows a grey system box
 * with OK / Cancel). Messages may be text (new lines kept, {@code <html>} as it is), a component, or an array of both;
 * texts are looked up in the translation table.
 */
final class Dialogs {
  enum Kind { PLAIN, QUESTION, INFO, SUCCESS, WARNING, ERROR, DANGER }

  private static final int TEXT_WIDTH = 410;

  private Dialogs() {}

  /** Asks before {@code action} (a verb: "Restore"); true when chosen. Esc, closing and {@code Cancel} say no. */
  static boolean confirm(Component parent, Kind kind, String heading, Object message, String action) {
    return ask(parent, kind, heading, message, "Cancel", action) == 1;
  }

  /** Asks before something is lost; {@code keep} is the way out and what Enter picks. */
  static boolean confirmLoss(Component parent, String heading, Object message, String keep, String action) {
    return ask(parent, Kind.DANGER, heading, message, keep, action) == 1;
  }

  static void message(Component parent, Kind kind, String heading, Object message) {
    ask(parent, kind, heading, message, "OK");
  }

  /** A line of text; null when cancelled. */
  static String input(Component parent, String heading, String message, String initial, String action) {
    JTextField field = style(new JTextField(initial == null ? "" : initial, 26));
    Object body = message == null ? field : new Object[]{message, field};
    return ask(parent, Kind.PLAIN, heading, body, "Cancel", action) == 1 ? field.getText() : null;
  }

  /** One of {@code options}; -1 when cancelled. */
  static int choose(Component parent, String heading, String message, String[] options, String action) {
    JComboBox<String> box = style(new JComboBox<>(options));
    return ask(parent, Kind.PLAIN, heading, new Object[]{message, box}, "Cancel", action) == 1 ? box.getSelectedIndex() : -1;
  }

  /**
   * Shows the dialog and returns the index of the button picked, -1 when closed. The last button is the main one: Enter
   * picks it, except before a loss ({@link Kind#DANGER}), where Enter picks the first.
   */
  static int ask(Component parent, Kind kind, String heading, Object message, String... buttons) {
    if (GraphicsEnvironment.isHeadless()) return -1;
    Window owner = parent == null ? null : parent instanceof Window w ? w : SwingUtilities.getWindowAncestor(parent);
    JDialog dlg = new JDialog(owner, "CosmiStream", Dialog.ModalityType.APPLICATION_MODAL);
    dlg.setResizable(false);
    int[] picked = {-1};
    JPanel root = content(kind, heading, message, i -> { picked[0] = i; dlg.dispose(); }, buttons);
    dlg.setContentPane(root);
    Theme.fitDialog(dlg, 400, 0);
    dlg.setLocationRelativeTo(owner);
    Theme.PillButton main = findButton(root, kind == Kind.DANGER ? 0 : buttons.length - 1);
    if (main != null) dlg.getRootPane().setDefaultButton(main);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    JComponent first = firstField(dlg.getContentPane());
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowOpened(java.awt.event.WindowEvent e) {
        JComponent target = first != null ? first : main;
        if (target != null) target.requestFocusInWindow();
      }
    });
    dlg.setVisible(true);
    return picked[0];
  }

  private static Theme.PillButton findButton(JPanel root, int index) {
    Object prop = root.getClientProperty("dialogs.footer");
    if (prop instanceof JPanel foot && index >= 0 && index < foot.getComponentCount()
        && foot.getComponent(index) instanceof Theme.PillButton b) {
      return b;
    }
    return null;
  }

  /** The dialog's content: subtle ambient accent header wash, semantic icon tile, message, hairline-separated footer bar. */
  static JPanel content(Kind kind, String heading, Object message, java.util.function.IntConsumer pick, String... buttons) {
    Color accent = accentFor(kind);
    JPanel root = new JPanel(new BorderLayout());
    root.setBackground(Theme.SURFACE);

    JPanel topSection = ambientPanel(accent);
    topSection.setLayout(new BorderLayout(Theme.s(16), 0));
    topSection.setBorder(Theme.pad(24, 26, 22, 26));

    JPanel text = new JPanel();
    text.setOpaque(false);
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    boolean headed = heading != null && !heading.isBlank();
    if (headed) {
      JTextArea h = area(translated(heading), TEXT_WIDTH, Theme.font(Font.BOLD, 18f), Theme.TEXT);
      text.add(h);
    }
    for (Object part : message instanceof Object[] parts ? parts : new Object[]{message}) {
      if (part == null || part.equals("")) continue;
      if (text.getComponentCount() > 0) text.add(Box.createVerticalStrut(Theme.s(part instanceof String ? 8 : 12)));
      text.add(part(part, headed));
    }

    Theme.Icon icon = switch (kind) {
      case INFO -> Theme.Icon.INFO;
      case QUESTION -> Theme.Icon.HELP;
      case WARNING, ERROR -> Theme.Icon.ALERT;
      case SUCCESS -> Theme.Icon.CHECK;
      case DANGER -> Theme.Icon.TRASH;
      default -> null;
    };
    if (icon != null) {
      JPanel slot = new JPanel(new BorderLayout());
      slot.setOpaque(false);
      slot.add(iconBadge(icon, 44, accent), BorderLayout.NORTH);
      topSection.add(slot, BorderLayout.WEST);
    }
    topSection.add(text, BorderLayout.CENTER);
    root.add(topSection, BorderLayout.CENTER);

    JPanel foot = footer();
    for (int i = 0; i < buttons.length; i++) {
      int index = i;
      boolean main = i == buttons.length - 1;
      Theme.PillButton b = new Theme.PillButton(I18n.display(buttons[i]), !main ? Theme.PillButton.Style.GLASS
          : kind == Kind.DANGER ? Theme.PillButton.Style.DANGER : Theme.PillButton.Style.PRIMARY_GOLD).compact();
      b.addActionListener(e -> pick.accept(index));
      foot.add(b);
    }
    root.putClientProperty("dialogs.footer", foot);
    root.add(footerBar(null, foot), BorderLayout.SOUTH);
    return root;
  }

  /**
   * Builds a cohesive modal dialog with an ambient-accent header (optional icon + heading + subtitle), centered body,
   * hairline-separated footer bar, Escape-to-close, and zoom-safe sizing.
   */
  static JPanel chrome(Theme.Icon icon, Color iconAccent, String heading, String subtitle, JComponent body, JComponent leftFooter, JComponent... buttons) {
    Color glow = iconAccent != null ? iconAccent : Theme.GOLD;
    JPanel root = new JPanel(new BorderLayout());
    root.setBackground(Theme.SURFACE);

    JPanel header = ambientPanel(glow);
    header.setLayout(new BorderLayout(Theme.s(14), 0));
    header.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
        Theme.pad(20, 24, 18, 24)));
    if (icon != null) {
      JPanel slot = new JPanel(new BorderLayout());
      slot.setOpaque(false);
      slot.add(iconBadge(icon, 42, glow), BorderLayout.NORTH);
      header.add(slot, BorderLayout.WEST);
    }
    JPanel headText = new JPanel();
    headText.setOpaque(false);
    headText.setLayout(new BoxLayout(headText, BoxLayout.Y_AXIS));
    if (heading != null && !heading.isBlank()) {
      JLabel h = new JLabel(Theme.plain(I18n.display(heading)));
      h.setFont(Theme.font(Font.BOLD, 18.5f));
      h.setForeground(Theme.TEXT);
      h.setAlignmentX(Component.LEFT_ALIGNMENT);
      headText.add(h);
    }
    if (subtitle != null && !subtitle.isBlank()) {
      if (headText.getComponentCount() > 0) headText.add(Box.createVerticalStrut(Theme.s(4)));
      JLabel sub = new JLabel(Theme.plain(I18n.display(subtitle)));
      sub.setFont(Theme.font(Font.PLAIN, 12.5f));
      sub.setForeground(Theme.TEXT_MUTED);
      sub.setAlignmentX(Component.LEFT_ALIGNMENT);
      headText.add(sub);
    }
    header.add(headText, BorderLayout.CENTER);
    root.add(header, BorderLayout.NORTH);

    JPanel bodyWrap = new JPanel(new BorderLayout());
    bodyWrap.setOpaque(false);
    bodyWrap.setBorder(Theme.pad(18, 24, 20, 24));
    bodyWrap.add(body, BorderLayout.CENTER);
    root.add(bodyWrap, BorderLayout.CENTER);

    JPanel foot = footer();
    for (JComponent b : buttons) if (b != null) foot.add(b);
    root.add(footerBar(leftFooter, foot), BorderLayout.SOUTH);
    return root;
  }

  /** Installs Escape-to-close on {@code dlg}, fits it for the current UI zoom, and centers it on {@code owner}. */
  static void present(JDialog dlg, Window owner, JPanel content, int minW, int minH, Theme.PillButton defaultBtn) {
    dlg.setContentPane(content);
    dlg.getRootPane().registerKeyboardAction(e -> dlg.dispose(), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    if (defaultBtn != null) dlg.getRootPane().setDefaultButton(defaultBtn);
    Theme.fitDialog(dlg, minW, minH);
    dlg.setLocationRelativeTo(owner);
    dlg.setVisible(true);
  }

  /** Subtle recessed footer strip with a hairline top divider, optional left slot (e.g. trust note), and right-aligned actions. */
  static JPanel footerBar(JComponent left, JPanel actions) {
    JPanel bar = new JPanel(new BorderLayout(Theme.s(12), 0));
    bar.setBackground(footerTint());
    bar.setOpaque(true);
    bar.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
        Theme.pad(13, 24, 13, 24)));
    if (left != null) bar.add(left, BorderLayout.WEST);
    if (actions != null) bar.add(actions, BorderLayout.EAST);
    return bar;
  }

  /** Slightly recessed surface tint for dialog footers (works on both dark and light themes). */
  static Color footerTint() {
    return Theme.isLight() ? Theme.blend(Theme.SURFACE, Theme.TEXT, 0.04f) : Theme.blend(Theme.SURFACE, Theme.BG, 0.42f);
  }

  /** Panel with a soft ambient radial accent glow in the upper-left corner, safe for dark and light themes. */
  static JPanel ambientPanel(Color accent) {
    return new JPanel() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int w = getWidth(), h = getHeight();
        g2.setColor(Theme.SURFACE);
        g2.fillRect(0, 0, w, h);
        if (accent != null && w > 0 && h > 0) {
          float r = Math.max(Theme.s(170), Math.min(w, Theme.s(360)));
          int peak = Theme.isLight() ? 22 : 34;
          g2.setPaint(new RadialGradientPaint(Theme.s(42), Theme.s(26), r,
              new float[]{0f, 0.55f, 1f},
              new Color[]{Theme.alpha(accent, peak), Theme.alpha(accent, peak / 3), Theme.alpha(accent, 0)}));
          g2.fillRect(0, 0, w, h);
        }
        g2.dispose();
      }
    };
  }

  /** Rounded icon tile with a subtle accent border ring for crisp dialog headers. */
  static JComponent iconBadge(Theme.Icon kind, int tileSize0, Color accent) {
    int size = Theme.s(tileSize0);
    Color col = accent != null ? accent : Theme.GOLD;
    JComponent c = new JComponent() {
      @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int x = (getWidth() - size) / 2;
        int y = (getHeight() - size) / 2;
        int arc = size * 3 / 5;
        g2.setColor(Theme.alpha(col, Theme.isLight() ? 32 : 42));
        g2.fillRoundRect(x, y, size, size, arc, arc);
        g2.setColor(Theme.alpha(col, Theme.isLight() ? 78 : 96));
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(new RoundRectangle2D.Float(x + 0.6f, y + 0.6f, size - 1.2f, size - 1.2f, arc, arc));
        double is = size * 0.50;
        Theme.drawIcon(g2, kind, x + (size - is) / 2.0, y + (size - is) / 2.0, is, col);
        g2.dispose();
      }
    };
    c.setPreferredSize(new Dimension(size, size));
    c.setMinimumSize(new Dimension(size, size));
    c.setMaximumSize(new Dimension(size, size));
    return c;
  }

  private static Color accentFor(Kind kind) {
    return switch (kind) {
      case ERROR, DANGER -> Theme.DANGER;
      case SUCCESS -> Theme.EMERALD;
      case INFO -> Theme.INDIGO;
      case WARNING, QUESTION -> Theme.GOLD;
      default -> Theme.GOLD;
    };
  }

  private static JComponent part(Object part, boolean muted) {
    if (part instanceof JComponent c) {
      restyle(c);
      c.setAlignmentX(Component.LEFT_ALIGNMENT);
      if (!(c instanceof JScrollPane)) c.setMaximumSize(new Dimension(Integer.MAX_VALUE, c.getPreferredSize().height));
      return c;
    }
    String s = String.valueOf(part);
    if (s.regionMatches(true, 0, "<html", 0, 5)) {
      JLabel l = new JLabel(s);
      l.setFont(Theme.font(Font.PLAIN, 13.5f));
      l.setForeground(muted ? Theme.TEXT_MUTED : Theme.TEXT);
      l.setAlignmentX(Component.LEFT_ALIGNMENT);
      return l;
    }
    JTextArea a = area(translated(s), TEXT_WIDTH, Theme.font(Font.PLAIN, 13.5f), muted ? Theme.TEXT_MUTED : Theme.TEXT);
    if (a.getPreferredSize().height <= Theme.s(380)) return a;
    a.setSize(a.getPreferredSize());
    JScrollPane sp = Theme.modernScroll(a, false); // a very long message: scrolls instead of leaving the screen
    sp.setPreferredSize(new Dimension(Theme.s(TEXT_WIDTH + 14), Theme.s(380)));
    sp.setAlignmentX(Component.LEFT_ALIGNMENT);
    return sp;
  }

  /** Wrapped text that knows its height at this width (a label doesn't wrap; HTML would read a title's "<"). */
  private static JTextArea area(String text, int width, Font font, Color color) {
    JTextArea a = new JTextArea(text);
    a.setFont(font);
    a.setForeground(color);
    a.setOpaque(false);
    a.setEditable(false);
    a.setFocusable(false);
    a.setBorder(null);
    int widest = 0;
    for (String line : text.split("\n")) widest = Math.max(widest, a.getFontMetrics(font).stringWidth(line));
    int w = Math.min(Theme.s(width), widest + Theme.s(4));
    a.setLineWrap(true);
    a.setWrapStyleWord(true);
    a.setSize(w, Short.MAX_VALUE);
    a.setPreferredSize(new Dimension(w, a.getPreferredSize().height));
    a.setMaximumSize(new Dimension(Integer.MAX_VALUE, a.getPreferredSize().height));
    a.setAlignmentX(Component.LEFT_ALIGNMENT);
    return a;
  }

  /** A dialog's row of buttons, flush with the right edge of what is above it. */
  static JPanel footer() {
    JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.s(10), 0));
    p.setOpaque(false);
    p.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, -Theme.s(10))); // FlowLayout's own gap at the edge
    return p;
  }

  /** Keeps a field at its own height where the layout would stretch it. */
  static JPanel natural(JComponent field) {
    JPanel p = new JPanel(new BorderLayout());
    p.setOpaque(false);
    p.add(field, BorderLayout.NORTH);
    return p;
  }

  /** Rounded field border that highlights in the theme accent when focused. */
  private static final class FieldBorder extends AbstractBorder {
    private final int padV, padH;

    FieldBorder(int padV, int padH) {
      this.padV = padV;
      this.padH = padH;
    }

    @Override public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
      Graphics2D g2 = (Graphics2D) g.create();
      Theme.enableAA(g2);
      boolean focused = c.hasFocus() || (c instanceof javax.swing.JSpinner s && s.getEditor() instanceof javax.swing.JSpinner.DefaultEditor e && e.getTextField().hasFocus());
      int arc = Theme.s(10);
      g2.setColor(focused ? Theme.GOLD : Theme.BORDER_STRONG);
      g2.setStroke(new BasicStroke(focused ? 1.6f : 1.15f));
      g2.draw(new RoundRectangle2D.Float(x + 0.8f, y + 0.8f, width - 1.6f, height - 1.6f, arc, arc));
      g2.dispose();
    }

    @Override public Insets getBorderInsets(Component c) {
      return new Insets(Theme.s(padV), Theme.s(padH), Theme.s(padV), Theme.s(padH));
    }

    @Override public Insets getBorderInsets(Component c, Insets insets) {
      insets.set(Theme.s(padV), Theme.s(padH), Theme.s(padV), Theme.s(padH));
      return insets;
    }
  }

  private static void repaintOnFocus(Component c, Component target) {
    c.addFocusListener(new FocusAdapter() {
      @Override public void focusGained(FocusEvent e) { target.repaint(); }
      @Override public void focusLost(FocusEvent e) { target.repaint(); }
    });
  }

  /** A drop-down in the app's look: dark field, rounded border with focus highlight, arrow in the text colour. */
  static <T> JComboBox<T> style(JComboBox<T> box) {
    box.setUI(new javax.swing.plaf.basic.BasicComboBoxUI() {
      @Override protected javax.swing.JButton createArrowButton() {
        javax.swing.JButton b = new javax.swing.JButton() {
          @Override protected void paintComponent(Graphics g) {
            Theme.drawIcon((Graphics2D) g, Theme.Icon.CHEVRON_DOWN, (getWidth() - Theme.s(14)) / 2, (getHeight() - Theme.s(14)) / 2,
                Theme.s(14), Theme.TEXT_MUTED);
          }
        };
        b.setBorder(null);
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setFocusable(false);
        return b;
      }
      @Override public void paintCurrentValueBackground(Graphics g, java.awt.Rectangle r, boolean focus) {
        g.setColor(Theme.SURFACE_ALT);
        g.fillRect(r.x, r.y, r.width, r.height);
      }
      @Override public void paintCurrentValue(Graphics g, java.awt.Rectangle r, boolean focus) {
        super.paintCurrentValue(g, r, false);
      }
    });
    box.setFont(Theme.font(Font.PLAIN, 13.5f));
    box.setBackground(Theme.SURFACE_ALT);
    box.setForeground(Theme.TEXT);
    box.setBorder(new FieldBorder(2, 4));
    repaintOnFocus(box, box);
    javax.swing.ListCellRenderer<? super T> plain = new javax.swing.DefaultListCellRenderer();
    box.setRenderer((list, value, i, selected, focus) -> {
      JComponent c = (JComponent) plain.getListCellRendererComponent(list, value, i, selected, false);
      c.setBorder(Theme.pad(7, 12, 7, 12));
      return c;
    });
    return box;
  }

  /** The whole text's translation, else line by line (how the tables hold older messages). */
  static String translated(String s) {
    if (s.indexOf('\n') < 0) return I18n.display(s);
    String whole = I18n.t(s); // exact only: "Name: %s" would take every line after it as the name
    if (!whole.equals(s)) return whole;
    List<String> out = new ArrayList<>();
    for (String line : s.split("\n", -1)) out.add(I18n.display(line));
    return String.join("\n", out);
  }

  static <T extends JTextField> T style(T f) {
    f.setBackground(Theme.SURFACE_ALT);
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 13.5f));
    f.setBorder(new FieldBorder(9, 12));
    repaintOnFocus(f, f);
    return f;
  }

  /** Swing's own fields and panels inside a message get the dialog's colours. */
  private static void restyle(Component c) {
    if (c instanceof javax.swing.JSpinner s) { style(s); return; }
    if (c instanceof JCheckBox b) checkIcons(b);
    if (c instanceof JTextField f) style(f);
    else if (c instanceof JCheckBox || c instanceof JLabel || c instanceof JPanel) {
      if (c instanceof JComponent j && !(c instanceof JLabel)) j.setOpaque(false);
      if (!(c instanceof JPanel)) c.setForeground(Theme.TEXT);
    } else if (c instanceof JScrollPane sp) {
      sp.setBorder(new FieldBorder(1, 1));
      sp.getViewport().setBackground(Theme.SURFACE_ALT);
    }
    if (c instanceof java.awt.Container box && !(c instanceof JTextComponent) && !(c instanceof JComboBox)) {
      Arrays.stream(box.getComponents()).forEach(Dialogs::restyle);
    }
  }

  /** A number or date field with small arrows, in the app's colours. */
  private static void style(javax.swing.JSpinner s) {
    s.setUI(new javax.swing.plaf.basic.BasicSpinnerUI() {
      private Component arrow(boolean up) {
        javax.swing.JButton b = new javax.swing.JButton() {
          @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.enableAA(g2);
            int w = Theme.s(8), h = Theme.s(4), x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
            g2.setColor(getModel().isRollover() ? Theme.TEXT : Theme.TEXT_MUTED);
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.drawPolyline(new int[]{x, x + w / 2, x + w}, up ? new int[]{y + h, y, y + h} : new int[]{y, y + h, y}, 3);
            g2.dispose();
          }
          @Override public Dimension getPreferredSize() { return new Dimension(Theme.s(26), Theme.s(16)); }
        };
        b.setBorder(null);
        b.setOpaque(false);
        b.setContentAreaFilled(false);
        b.setFocusable(false);
        if (up) installNextButtonListeners(b);
        else installPreviousButtonListeners(b);
        return b;
      }
      @Override protected Component createNextButton() { return arrow(true); }
      @Override protected Component createPreviousButton() { return arrow(false); }
    });
    s.setBackground(Theme.SURFACE_ALT);
    s.setBorder(new FieldBorder(1, 1));
    s.setOpaque(true);
    if (s.getEditor() instanceof javax.swing.JSpinner.DefaultEditor e) {
      e.setBackground(Theme.SURFACE_ALT);
      e.setOpaque(true);
      style(e.getTextField());
      e.getTextField().setBorder(Theme.pad(8, 12, 8, 6));
      e.getTextField().setHorizontalAlignment(JTextField.LEADING);
      repaintOnFocus(e.getTextField(), s);
    }
  }

  private static void checkIcons(JCheckBox b) {
    record Box(boolean on) implements javax.swing.Icon {
      @Override public int getIconWidth() { return Theme.s(18); }
      @Override public int getIconHeight() { return Theme.s(18); }
      @Override public void paintIcon(Component c, Graphics g, int x, int y) {
        Graphics2D g2 = (Graphics2D) g.create();
        Theme.enableAA(g2);
        int s = getIconWidth();
        g2.setColor(on ? Theme.GOLD : Theme.SURFACE_ALT);
        g2.fillRoundRect(x, y, s - 1, s - 1, Theme.s(6), Theme.s(6));
        if (on) Theme.drawIcon(g2, Theme.Icon.CHECK, x + Theme.s(3), y + Theme.s(3), Theme.s(12), Theme.NAVY_TEXT);
        else {
          g2.setColor(Theme.BORDER_STRONG);
          g2.drawRoundRect(x, y, s - 1, s - 1, Theme.s(6), Theme.s(6));
        }
        g2.dispose();
      }
    }
    b.setIcon(new Box(false));
    b.setSelectedIcon(new Box(true));
    b.setIconTextGap(Theme.s(8));
    b.setFocusPainted(false);
    b.setBorder(Theme.pad(4, 0, 4, 0));
    b.setFont(Theme.font(Font.PLAIN, 13.5f));
  }

  private static JComponent firstField(java.awt.Container box) {
    for (Component c : box.getComponents()) {
      if (c instanceof JTextComponent t && t.isEditable() && t.isFocusable()) return t;
      if (c instanceof java.awt.Container inner) {
        JComponent f = firstField(inner);
        if (f != null) return f;
      }
    }
    return null;
  }
}
