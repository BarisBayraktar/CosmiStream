package app.cosmistream;

import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.MouseEvent;
import javax.swing.JPasswordField;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Right-click menu with Cut / Copy / Paste / Delete / Select all on every text field and text area in the app (the
 * search box, Settings, add-on and source URLs…), which Swing doesn't give text components on its own. Installed
 * once for the whole app; a component with its own popup menu keeps it. Password fields get no Cut / Copy.
 */
final class TextMenu {
  private TextMenu() {}

  static void install() {
    Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
      if (!(e instanceof MouseEvent me) || !me.isPopupTrigger()) return; // pressed on X11 / macOS, released on Windows
      if (!(me.getComponent() instanceof JTextComponent tc) || tc.getComponentPopupMenu() != null) return;
      if (!tc.isShowing()) return;
      me.consume();
      show(tc, me.getX(), me.getY());
    }, AWTEvent.MOUSE_EVENT_MASK);
  }

  private static void show(JTextComponent tc, int x, int y) {
    // Right-clicking outside the selection moves the caret there, as in native text fields.
    int pos = tc.viewToModel2D(new java.awt.Point(x, y));
    boolean inSelection = pos >= Math.min(tc.getSelectionStart(), tc.getSelectionEnd())
        && pos <= Math.max(tc.getSelectionStart(), tc.getSelectionEnd()) && tc.getSelectionStart() != tc.getSelectionEnd();
    if (!inSelection && pos >= 0) tc.setCaretPosition(pos);
    if (tc.isFocusable()) tc.requestFocusInWindow();

    boolean editable = tc.isEditable() && tc.isEnabled();
    boolean selected = tc.getSelectionStart() != tc.getSelectionEnd();
    boolean secret = tc instanceof JPasswordField;
    boolean clip;
    try {
      clip = Toolkit.getDefaultToolkit().getSystemClipboard().isDataFlavorAvailable(DataFlavor.stringFlavor);
    } catch (IllegalStateException e) {
      clip = true; // clipboard busy: let Paste try
    }
    boolean hasText = tc.getDocument().getLength() > 0;

    Theme.ContextMenu m = new Theme.ContextMenu();
    if (!secret) add(m, "Cut", Theme.Icon.EDIT, editable && selected, tc::cut);
    if (!secret) add(m, "Copy", Theme.Icon.LINK, selected, tc::copy);
    add(m, "Paste", Theme.Icon.DOWNLOAD, editable && clip, tc::paste);
    add(m, "Delete", Theme.Icon.TRASH, editable && selected, () -> tc.replaceSelection(""));
    m.addSeparator();
    add(m, "Select all", Theme.Icon.CHECK, hasText, () -> {
      tc.requestFocusInWindow();
      tc.selectAll();
    });
    m.show(tc, x, y);
  }

  private static void add(Theme.ContextMenu m, String label, Theme.Icon icon, boolean enabled, Runnable action) {
    Theme.MenuItem it = new Theme.MenuItem(I18n.t(label), icon, false);
    it.setEnabled(enabled);
    it.addActionListener(e -> SwingUtilities.invokeLater(action));
    m.add(it);
  }
}
