package app.cosmistream;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;

/** Settings → Trakt: PKCE sign-in (bounce page + loopback, paste-code fallback), sync status, own API app. */
final class TraktUi {
  private final CosmiStream app;
  private final Trakt trakt;
  /** Bumped when a sign-in dialog closes, so its poller stops. */
  private int signInGen;

  TraktUi(CosmiStream app, Trakt trakt) {
    this.app = app;
    this.trakt = trakt;
  }

  void populateSettings(JPanel pane) {
    app.settingsPageHeader(pane, "Trakt", "Scrobble what you watch, sync history, watchlist and resume points");
    JLabel disclaimer = new JLabel("CosmiStream uses Trakt but is not endorsed or certified by Trakt.");
    disclaimer.setFont(Theme.font(Font.PLAIN, 12.5f));
    disclaimer.setForeground(Theme.TEXT_DIM);
    disclaimer.setAlignmentX(Component.LEFT_ALIGNMENT);
    disclaimer.setBorder(Theme.pad(0, 6, 18, 0));
    pane.add(disclaimer);
    Trakt.Credentials cred = trakt.credentials();
    Theme.RoundedPanel account = app.settingsCard(pane, "Account");
    if (trakt.signedIn()) {
      String user = trakt.username();
      Theme.PillButton signOut = new Theme.PillButton("Sign out", Theme.PillButton.Style.DANGER).compact();
      signOut.addActionListener(e -> {
        signOut.setEnabled(false);
        Trakt.IO.execute(() -> {
          trakt.signOut();
          SwingUtilities.invokeLater(app::traktChanged);
        });
      });
      app.addRow(account, app.settingsRow(user.isBlank() ? "Signed in" : "Signed in as " + user,
          "Token stored in an owner-only file in " + CosmiStream.CONFIG_DIR, signOut));
      JLabel status = new JLabel(syncStatus());
      status.setFont(Theme.font(Font.PLAIN, 12.5f));
      status.setForeground(Theme.TEXT_MUTED);
      Theme.PillButton syncNow = new Theme.PillButton("Sync now", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.REPLAY);
      syncNow.addActionListener(e -> {
        syncNow.setEnabled(false);
        status.setText("Syncing…");
        app.traktSync(err -> {
          syncNow.setEnabled(true);
          status.setForeground(err == null ? Theme.TEXT_MUTED : Theme.DANGER);
          status.setText(err == null ? syncStatus() : err);
        });
      });
      app.addRow(account, app.settingsRow("Sync", status, syncNow));
    } else {
      JLabel note = new JLabel("Opens trakt.tv in your browser; approve CosmiStream there and come back");
      note.setFont(Theme.font(Font.PLAIN, 12.5f));
      note.setForeground(cred.usable() ? Theme.TEXT_MUTED : Theme.DANGER);
      Theme.PillButton signIn = new Theme.PillButton("Sign in", Theme.PillButton.Style.PRIMARY_GOLD).compact();
      signIn.setEnabled(cred.usable());
      signIn.addActionListener(e -> startSignIn(signIn, note));
      app.addRow(account, app.settingsRow("Connect Trakt", note, signIn));
    }

    Theme.RoundedPanel what = app.settingsCard(pane, "What syncs");
    app.addRow(what, app.settingsRow("Scrobbling", "Movies and episodes with IMDb ids (add-on streams, downloads, Jellyfin) report play / pause / stop",
        app.prefToggle("trakt.scrobble", "true")));
    app.addRow(what, app.settingsRow("Watched history", "Imported as watched marks; marking watched in the app adds to (or removes from) your history",
        app.prefToggle("trakt.history", "true")));
    app.addRow(what, app.settingsRow("Watchlist & Library", "Two-way: titles added or removed on either side follow on the other",
        app.prefToggle("trakt.watchlist", "true")));
    app.addRow(what, app.settingsRow("Up next on Home", "Resume points and next episodes from Trakt as a Home row",
        app.prefToggle("trakt.upnext", "true")));
    Theme.PillButton cfgTrackers = new Theme.PillButton("Configure Trackers", Theme.PillButton.Style.OUTLINE).compact();
    cfgTrackers.addActionListener(e -> app.openSettingsSection("Configure Trackers"));
    app.addRow(what, app.settingsRow("Other Watch Trackers",
        "Connect FOSS self-hosted & cloud trackers (MediaTracker, Ryot, Yamtrack, Watcharr, Letterboxd, Simkl, MDBList)",
        cfgTrackers));

    Theme.RoundedPanel own = app.settingsCard(pane, "Use your own Trakt API app");
    JTextField id = field(trakt.ownClientId(), "Client ID");
    Theme.PillButton create = new Theme.PillButton("Create app", Theme.PillButton.Style.OUTLINE).compact().withIcon(Theme.Icon.EXTERNAL);
    create.addActionListener(e -> AutoUpdateClient.openUrl(Trakt.APPS_URL));
    app.addRow(own, app.settingsRow("1. Create an app on trakt.tv",
        "Optional: CosmiStream has its own app. A PKCE app needs no secret.", create));
    Theme.PillButton copy = new Theme.PillButton("Copy", Theme.PillButton.Style.SUBTLE).compact();
    copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
        new StringSelection(Trakt.REDIRECT_URI), null));
    app.addRow(own, app.settingsRow("2. Redirect URI", Trakt.REDIRECT_URI, copy));
    app.addRow(own, app.settingsRow("3. Client ID", "From the app page (no secret needed)", pill(id, 380)));
    JLabel saved = new JLabel(switch (cred.source()) {
      case "own" -> "Using your own app";
      case "env" -> "Using the app from TRAKT_CLIENT_ID";
      default -> "Using CosmiStream's app";
    });
    saved.setFont(Theme.font(Font.PLAIN, 12.5f));
    saved.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton save = new Theme.PillButton("Save", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    Theme.PillButton clear = new Theme.PillButton("Use default", Theme.PillButton.Style.OUTLINE).compact();
    save.addActionListener(e -> {
      String sid = id.getText().trim();
      if (sid.equals(trakt.ownClientId())) return;
      if (!sid.matches("[A-Za-z0-9_-]{20,128}")) {
        saved.setForeground(Theme.DANGER);
        saved.setText("That doesn't look like a Trakt client ID");
        return;
      }
      try {
        trakt.setOwnApp(sid);
        app.traktChanged();
      } catch (IOException ex) {
        saved.setForeground(Theme.DANGER);
        saved.setText("Couldn't save: " + ex.getMessage());
      }
    });
    clear.addActionListener(e -> {
      try {
        trakt.setOwnApp("");
        app.traktChanged();
      } catch (IOException ex) {
        saved.setForeground(Theme.DANGER);
        saved.setText("Couldn't save: " + ex.getMessage());
      }
    });
    JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    btns.setOpaque(false);
    if (trakt.hasOwnApp()) btns.add(clear);
    btns.add(save);
    app.addRow(own, app.settingsRow("4. Save", saved, btns));
  }

  private String syncStatus() {
    int q = trakt.queued();
    return "Last sync " + Trakt.ago(trakt.lastSync()) + (q > 0 ? "  ·  " + q + " change" + (q == 1 ? "" : "s") + " waiting to upload" : "");
  }

  /**
   * Authorization code + PKCE: opens trakt.tv/oauth/authorize with a loopback redirect (127.0.0.1:53682/callback)
   * and waits for it; when the port is busy, or on request, falls back to the out-of-band code the user pastes.
   */
  private void startSignIn(Theme.PillButton btn, JLabel note) {
    btn.setEnabled(false);
    int gen = ++signInGen;
    Trakt.Loopback loop;
    try {
      loop = Trakt.Loopback.open();
    } catch (IOException ex) {
      loop = null; // port busy: paste-the-code fallback
    }
    showSignInDialog(gen, loop, btn, note);
  }

  private void showSignInDialog(int gen, Trakt.Loopback loopback, Theme.PillButton btn, JLabel note) {
    JDialog dlg = new JDialog(app.frame, "Sign in to Trakt", true);
    JPanel body = new JPanel(new BorderLayout(0, 16));
    body.setBackground(Theme.SURFACE);
    body.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1), Theme.pad(24, 28, 22, 28)));
    JLabel head = new JLabel("Sign in to Trakt");
    head.setFont(Theme.font(Font.BOLD, 19f));
    head.setForeground(Theme.TEXT);
    JLabel how = new JLabel();
    how.setFont(Theme.font(Font.PLAIN, 14f));
    how.setForeground(Theme.TEXT_MUTED);
    JLabel status = new JLabel(" ");
    status.setFont(Theme.font(Font.PLAIN, 13f));
    status.setForeground(Theme.TEXT_MUTED);
    JTextField codeField = field("", "Paste the code from trakt.tv");
    JComponent codePill = pill(codeField, 420);
    Theme.PillButton submit = new Theme.PillButton("Sign in", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    JPanel codeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    codeRow.setOpaque(false);
    codeRow.add(codePill);
    codeRow.add(submit);
    JPanel mid = new JPanel();
    mid.setOpaque(false);
    mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));
    for (JComponent c : new JComponent[]{how, codeRow, status}) {
      c.setAlignmentX(Component.LEFT_ALIGNMENT);
      mid.add(c);
      mid.add(Box.createVerticalStrut(10));
    }
    Theme.PillButton open = new Theme.PillButton("Open trakt.tv", Theme.PillButton.Style.PRIMARY_GOLD).compact().withIcon(Theme.Icon.EXTERNAL);
    Theme.PillButton copy = new Theme.PillButton("Copy link", Theme.PillButton.Style.OUTLINE).compact();
    Theme.PillButton manual = new Theme.PillButton("Enter code instead", Theme.PillButton.Style.SUBTLE).compact();
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    foot.setOpaque(false);
    foot.add(cancel);
    foot.add(manual);
    foot.add(copy);
    foot.add(open);
    body.add(head, BorderLayout.NORTH);
    body.add(mid, BorderLayout.CENTER);
    body.add(foot, BorderLayout.SOUTH);
    dlg.setContentPane(body);

    Trakt.Pkce[] current = new Trakt.Pkce[1];
    boolean[] done = {false};
    java.util.function.Consumer<String> exchange = code -> {
      Trakt.Pkce p = current[0];
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Signing in\u2026");
      submit.setEnabled(false);
      Trakt.IO.execute(() -> {
        try {
          trakt.exchangeCode(code, p);
          SwingUtilities.invokeLater(() -> {
            done[0] = true;
            dlg.dispose();
            app.traktChanged();
            app.traktSync(err -> { });
          });
        } catch (IOException ex) {
          String m = ex.getMessage();
          SwingUtilities.invokeLater(() -> {
            submit.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(m);
          });
        }
      });
    };
    // Paste fallback: the bounce page shows the code for this same attempt (same verifier / redirect).
    Runnable showCodeField = () -> {
      how.setText("<html>Approve CosmiStream on trakt.tv. If this window doesn't close by itself,<br>"
          + "copy the code the Trakt sign-in page shows and paste it here:</html>");
      codeRow.setVisible(true);
      manual.setVisible(false);
      dlg.pack();
      codeField.requestFocusInWindow();
    };
    submit.addActionListener(e -> exchange.accept(codeField.getText()));
    codeField.addActionListener(e -> exchange.accept(codeField.getText()));
    open.addActionListener(e -> AutoUpdateClient.openUrl(trakt.authorizeUrl(current[0])));
    copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
        new StringSelection(trakt.authorizeUrl(current[0])), null));
    manual.addActionListener(e -> showCodeField.run());

    current[0] = Trakt.newPkce();
    if (loopback != null) {
      how.setText("<html>Your browser opened trakt.tv. Approve CosmiStream there;<br>this window closes by itself.</html>");
      codeRow.setVisible(false);
      status.setText("Waiting for your browser\u2026");
      Trakt.Pkce p = current[0];
      Thread waiter = new Thread(() -> {
        try {
          String code = loopback.awaitCode(p.state(), 10 * 60 * 1000L);
          SwingUtilities.invokeLater(() -> { if (gen == signInGen && current[0] == p) exchange.accept(code); });
        } catch (IOException ex) {
          String m = ex.getMessage();
          SwingUtilities.invokeLater(() -> {
            if (gen != signInGen || current[0] != p) return;
            status.setForeground(Theme.DANGER);
            status.setText(m);
            showCodeField.run(); // timed out: the code is still on the Trakt sign-in page
          });
        } finally {
          loopback.close();
        }
      }, "cosmistream-trakt-callback");
      waiter.setDaemon(true);
      waiter.start();
      AutoUpdateClient.openUrl(trakt.authorizeUrl(p));
    } else {
      showCodeField.run();
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("(Port " + Trakt.LOOPBACK_PORT + " is busy, so paste the code from the sign-in page.)");
      AutoUpdateClient.openUrl(trakt.authorizeUrl(current[0]));
    }
    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosed(java.awt.event.WindowEvent e) {
        if (gen == signInGen) signInGen++;
        if (loopback != null) loopback.close();
        btn.setEnabled(true);
        if (!done[0] && !trakt.signedIn()) note.setText("Sign-in cancelled");
      }
    });
    dlg.pack();
    dlg.setSize(Math.max(600, dlg.getWidth()), dlg.getHeight());
    dlg.setLocationRelativeTo(app.frame);
    dlg.setVisible(true);
  }

  private static JTextField field(String text, String placeholder) {
    JTextField f = CosmiStream.placeholderField(text);
    style(f, placeholder);
    return f;
  }

  private static void style(JTextField f, String placeholder) {
    f.setOpaque(false);
    f.setBorder(BorderFactory.createEmptyBorder());
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 14f));
    f.putClientProperty("placeholder", placeholder);
  }

  private static JComponent pill(JTextField f, int width0) {
    int width = Theme.s(width0);
    Theme.RoundedPanel wrap = new Theme.RoundedPanel(12, Theme.alpha(Theme.TEXT, 20));
    wrap.setLayout(new BorderLayout());
    wrap.setBorder(Theme.pad(0, 14, 0, 14));
    wrap.add(f, BorderLayout.CENTER);
    Dimension d = new Dimension(width, Theme.s(38));
    wrap.setPreferredSize(d);
    wrap.setMaximumSize(d);
    return wrap;
  }
}
