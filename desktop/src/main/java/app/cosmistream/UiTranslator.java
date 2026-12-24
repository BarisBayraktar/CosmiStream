package app.cosmistream;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.ContainerEvent;
import java.awt.event.WindowEvent;
import java.beans.PropertyChangeListener;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTabbedPane;
import javax.swing.ListCellRenderer;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.border.CompoundBorder;
import javax.swing.border.TitledBorder;
import javax.swing.text.JTextComponent;

/**
 * Translates the whole Swing UI without touching each call site: every component added to a container
 * (and every window that opens) gets its label / button text, tooltip, titled border, tab titles and
 * combo-box items run through {@link I18n#display}, and later {@code setText} / {@code setToolTipText}
 * calls are translated as they happen. Only display text changes; text fields are never touched, and a
 * component can opt out with {@code putClientProperty(UiTranslator.SKIP, true)} (e.g. titles of media).
 */
final class UiTranslator {
  /** Client property: {@code Boolean.TRUE} keeps this component's text as-is. */
  static final String SKIP = "cosmistream.i18n.skip";
  private static final String HOOKED = "cosmistream.i18n.hooked";
  private static boolean installed;
  /** Guards against re-entering while we set the translated text ourselves. */
  private static boolean applying;

  private UiTranslator() {}

  /** Call once on the EDT before any UI is built. */
  static void install() {
    if (installed) return;
    installed = true;
    applyDefaults();
    Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
      if (I18n.isEnglish()) return;
      if (e instanceof ContainerEvent ce && ce.getID() == ContainerEvent.COMPONENT_ADDED) {
        visit(ce.getChild(), false);
        if (ce.getContainer() instanceof JTabbedPane tp) translateTabs(tp);
      } else if (e instanceof WindowEvent we && we.getID() == WindowEvent.WINDOW_OPENED) {
        Window w = we.getWindow();
        if (w instanceof Dialog d) d.setTitle(I18n.display(d.getTitle()));
        else if (w instanceof Frame f) f.setTitle(I18n.display(f.getTitle()));
        visit(w, true);
      }
    }, AWTEvent.CONTAINER_EVENT_MASK | AWTEvent.WINDOW_EVENT_MASK);
  }

  /** Standard Swing dialog buttons (JOptionPane etc.). Called again whenever the language changes. */
  static void applyDefaults() {
    String[][] keys = {
        {"OptionPane.okButtonText", "OK"}, {"OptionPane.cancelButtonText", "Cancel"},
        {"OptionPane.yesButtonText", "Yes"}, {"OptionPane.noButtonText", "No"},
        {"OptionPane.inputDialogTitle", "Input"}, {"OptionPane.messageDialogTitle", "Message"},
        {"OptionPane.titleText", "Select an Option"},
    };
    for (String[] k : keys) UIManager.put(k[0], I18n.isEnglish() ? null : I18n.display(k[1]));
  }

  /**
   * Translates {@code c} and its subtree. Components already hooked were visited when they were added
   * (every add fires an event), so their subtrees are skipped unless {@code full} (a window opening).
   */
  private static void visit(Component c, boolean full) {
    if (c == null) return;
    boolean fresh = !(c instanceof JComponent jc) || jc.getClientProperty(HOOKED) == null;
    if (fresh) hook(c);
    else if (!full) return;
    if (c instanceof JTabbedPane tp) translateTabs(tp);
    if (c instanceof Container ct && !(c instanceof JTextComponent)) {
      for (Component child : ct.getComponents()) visit(child, full);
    }
  }

  private static void hook(Component c) {
    if (!(c instanceof JComponent jc)) return;
    jc.putClientProperty(HOOKED, Boolean.TRUE);
    if (Boolean.TRUE.equals(jc.getClientProperty(SKIP)) || c instanceof JTextComponent) return;

    if (c instanceof JLabel l) {
      l.setText(I18n.display(l.getText()));
      l.addPropertyChangeListener("text", textListener);
    } else if (c instanceof AbstractButton b) {
      b.setText(I18n.display(b.getText()));
      b.addPropertyChangeListener(AbstractButton.TEXT_CHANGED_PROPERTY, textListener);
    }
    String tip = jc.getToolTipText();
    if (tip != null) jc.setToolTipText(I18n.display(tip));
    jc.addPropertyChangeListener("ToolTipText", tipListener);
    translateBorder(jc.getBorder());
    if (c instanceof JComboBox<?> cb) wrapRenderer(cb);
  }

  private static final PropertyChangeListener textListener = evt -> {
    if (applying || !(evt.getNewValue() instanceof String s)) return;
    Object src = evt.getSource();
    if (src instanceof JComponent jc && Boolean.TRUE.equals(jc.getClientProperty(SKIP))) return;
    String tr = I18n.display(s);
    if (tr.equals(s)) return;
    applying = true;
    try {
      if (src instanceof JLabel l) l.setText(tr);
      else if (src instanceof AbstractButton b) b.setText(tr);
    } finally {
      applying = false;
    }
  };

  private static final PropertyChangeListener tipListener = evt -> {
    if (applying || !(evt.getNewValue() instanceof String s) || !(evt.getSource() instanceof JComponent jc)) return;
    if (Boolean.TRUE.equals(jc.getClientProperty(SKIP))) return;
    String tr = I18n.display(s);
    if (tr.equals(s)) return;
    applying = true;
    try {
      jc.setToolTipText(tr);
    } finally {
      applying = false;
    }
  };

  private static void translateBorder(Border b) {
    if (b instanceof TitledBorder tb) tb.setTitle(I18n.display(tb.getTitle()));
    else if (b instanceof CompoundBorder cb) {
      translateBorder(cb.getOutsideBorder());
      translateBorder(cb.getInsideBorder());
    }
  }

  private static void translateTabs(JTabbedPane tp) {
    for (int i = 0; i < tp.getTabCount(); i++) {
      String t = tp.getTitleAt(i);
      String tr = I18n.display(t);
      if (tr != null && !tr.equals(t)) tp.setTitleAt(i, tr);
      String tip = tp.getToolTipTextAt(i);
      if (tip != null) tp.setToolTipTextAt(i, I18n.display(tip));
    }
  }

  /** Shows String items translated; the model (and so what the code reads back) keeps the English value. */
  @SuppressWarnings({"unchecked", "rawtypes"})
  private static void wrapRenderer(JComboBox cb) {
    ListCellRenderer inner = cb.getRenderer();
    if (inner == null || inner instanceof Translating) return;
    cb.setRenderer(new Translating(inner));
  }

  @SuppressWarnings({"rawtypes", "unchecked"})
  private record Translating(ListCellRenderer inner) implements ListCellRenderer {
    @Override public Component getListCellRendererComponent(JList list, Object value, int index, boolean sel, boolean focus) {
      Object shown = value instanceof String s ? I18n.display(s) : value;
      return inner.getListCellRendererComponent(list, shown, index, sel, focus);
    }
  }
}
