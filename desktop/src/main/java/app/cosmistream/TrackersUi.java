package app.cosmistream;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.util.List;

/**
 * Settings -> Watch Trackers: configure Trakt alternatives — both cloud services (Simkl, MDBList)
 * and FOSS self-hosted trackers (MediaTracker, Ryot, Yamtrack, Watcharr, and custom webhooks).
 */
final class TrackersUi {
  private final CosmiStream app;
  private final Trackers trackers;
  private int simklPollGen;

  TrackersUi(CosmiStream app, Trackers trackers) {
    this.app = app;
    this.trackers = trackers;
  }

  void populateSettings(JPanel pane) {
    app.settingsPageHeader(pane, "Trackers",
        "Trakt, FOSS self-hosted & cloud watch history, watchlists, Letterboxd and scrobbling");

    // Overview & manual sync card
    Theme.RoundedPanel overview = app.settingsCard(pane, "Sync Status");
    java.util.ArrayList<String> connected = new java.util.ArrayList<>();
    if (app.trakt.signedIn()) {
      connected.add("Trakt" + (app.trakt.username().isBlank() ? "" : " (" + app.trakt.username() + ")"));
    }
    connected.addAll(trackers.connectedNames());
    boolean anyConnected = app.trakt.signedIn() || trackers.anyConnected();
    long lastSync = Math.max(trackers.lastSync(), app.trakt.signedIn() ? app.trakt.lastSync() : 0L);
    int totalCached = trackers.historyItems().size() + (app.trakt.signedIn() ? app.trakt.historyItems().size() : 0);
    String summary = connected.isEmpty()
        ? "No trackers connected yet. Configure Trakt or any FOSS self-hosted / cloud tracker below."
        : "Connected: " + String.join(", ", connected) + "  \u00B7  Last sync " + Trakt.ago(lastSync)
            + "  \u00B7  " + totalCached + " history titles cached";
    JLabel statusLbl = new JLabel(Theme.plain(summary));
    statusLbl.setFont(Theme.font(Font.PLAIN, 12.5f));
    statusLbl.setForeground(Theme.TEXT_MUTED);
    Theme.PillButton syncNow = new Theme.PillButton("Sync all now", Theme.PillButton.Style.PRIMARY_GOLD)
        .compact().withIcon(Theme.Icon.REPLAY);
    syncNow.setEnabled(anyConnected);
    syncNow.addActionListener(e -> {
      syncNow.setEnabled(false);
      statusLbl.setForeground(Theme.TEXT_MUTED);
      statusLbl.setText("Syncing trackers\u2026");
      final java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(
          (app.trakt.signedIn() ? 1 : 0) + (trackers.anyConnected() ? 1 : 0));
      final java.util.List<String> errs = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
      Runnable finishOne = () -> {
        if (remaining.decrementAndGet() <= 0) {
          syncNow.setEnabled(app.trakt.signedIn() || trackers.anyConnected());
          long nowLast = Math.max(trackers.lastSync(), app.trakt.signedIn() ? app.trakt.lastSync() : 0L);
          int nowCached = trackers.historyItems().size() + (app.trakt.signedIn() ? app.trakt.historyItems().size() : 0);
          statusLbl.setForeground(errs.isEmpty() ? Theme.TEXT_MUTED : Theme.DANGER);
          statusLbl.setText(errs.isEmpty()
              ? "Synced  \u00B7  Last sync " + Trakt.ago(nowLast) + "  \u00B7  " + nowCached + " history titles cached"
              : String.join("  \u00B7  ", errs));
        }
      };
      if (app.trakt.signedIn()) {
        app.traktSync(err -> { if (err != null) errs.add("Trakt: " + err); finishOne.run(); });
      }
      if (trackers.anyConnected()) {
        app.trackersSync(err -> { if (err != null) errs.add(err); finishOne.run(); });
      }
    });
    app.addRow(overview, app.settingsRow("Connected Trackers", statusLbl, syncNow));

    // Trakt (inline in the unified Trackers section)
    app.traktUi.populateSection(pane);

    // =================================================================================================
    // FOSS & Self-Hosted Trackers
    // =================================================================================================
    Theme.RoundedPanel foss = app.settingsCard(pane, "FOSS & Self-Hosted Trackers");

    // MediaTracker (MIT)
    populateProviderRow(foss,
        "MediaTracker  \u00B7  FOSS (MIT)",
        trackers.mediaTrackerConnected()
            ? "Connected to " + trackers.get("mediatracker.url") + "  \u00B7  history, watchlist & scrobble"
            : "Self-hosted movie/TV tracker with full IMDb history & watchlist sync",
        trackers.mediaTrackerConnected(),
        Trackers.MEDIATRACKER_URL,
        this::showMediaTrackerDialog,
        () -> runDisconnect(trackers::disconnectMediaTracker));

    // Ryot (GPL-3.0)
    populateProviderRow(foss,
        "Ryot  \u00B7  FOSS (GPL-3.0)",
        trackers.ryotConnected()
            ? "Connected (" + (!trackers.get("ryot.webhookUrl").isEmpty() ? "Sink webhook" : "")
                + (!trackers.get("ryot.webhookUrl").isEmpty() && !trackers.get("ryot.url").isEmpty() ? " + " : "")
                + (!trackers.get("ryot.url").isEmpty() ? "GraphQL" : "") + ")"
            : "Roll Your Own Tracker — Jellyfin sink scrobbling + optional GraphQL history pull",
        trackers.ryotConnected(),
        Trackers.RYOT_URL,
        this::showRyotDialog,
        () -> runDisconnect(trackers::disconnectRyot));

    // Yamtrack (AGPL-3.0)
    populateProviderRow(foss,
        "Yamtrack  \u00B7  FOSS (AGPL-3.0)",
        trackers.yamtrackConnected()
            ? "Webhook active  \u00B7  " + shortenUrl(trackers.get("yamtrack.webhookUrl"))
            : "Self-hosted all-in-one tracker — real-time scrobbling via Jellyfin webhook URL",
        trackers.yamtrackConnected(),
        Trackers.YAMTRACK_URL,
        this::showYamtrackDialog,
        () -> runDisconnect(trackers::disconnectYamtrack));

    // Watcharr (MIT)
    populateProviderRow(foss,
        "Watcharr  \u00B7  FOSS (MIT)",
        trackers.watcharrConnected()
            ? "Connected to " + trackers.get("watcharr.url")
                + (trackers.get("watcharr.user").isEmpty() ? "" : " as " + trackers.get("watcharr.user"))
            : "Lightweight self-hosted watched list — syncs watched & planned items",
        trackers.watcharrConnected(),
        Trackers.WATCHARR_URL,
        this::showWatcharrDialog,
        () -> runDisconnect(trackers::disconnectWatcharr));

    // Custom Webhook
    populateProviderRow(foss,
        "Custom Scrobble Webhook  \u00B7  FOSS / Self-Hosted",
        trackers.webhookConnected()
            ? "Active (" + ("json".equalsIgnoreCase(trackers.get("webhook.format")) ? "CosmiStream JSON" : "Jellyfin Webhook")
                + ")  \u00B7  " + shortenUrl(trackers.get("webhook.url"))
            : "Send play/pause/stop & watched events to any self-hosted server, Home Assistant or n8n",
        trackers.webhookConnected(),
        null,
        this::showWebhookDialog,
        () -> runDisconnect(trackers::disconnectWebhook));

    // =================================================================================================
    // Anime
    // =================================================================================================
    Theme.RoundedPanel animeCard = app.settingsCard(pane, "Anime");
    AnimeTracking anime = app.anime;
    populateProviderRow(animeCard,
        "AniList",
        anime.anilistConnected()
            ? "Connected" + (anime.get("anilist.user").isEmpty() ? "" : " as " + anime.get("anilist.user"))
                + "  \u00B7  episodes you finish update your list"
            : "Anime you watch (80 % or more of an episode) moves your AniList progress on",
        anime.anilistConnected(),
        null,
        () -> showAnimeSignIn("AniList", anime.anilistSignInUrl()),
        () -> { anime.disconnectAnilist(); app.trackersChanged(); });
    populateProviderRow(animeCard,
        "MyAnimeList",
        anime.malConnected()
            ? "Connected" + (anime.get("mal.user").isEmpty() ? "" : " as " + anime.get("mal.user"))
                + "  \u00B7  episodes you finish update your list"
            : "Anime you watch (80 % or more of an episode) moves your MyAnimeList progress on",
        anime.malConnected(),
        null,
        () -> showAnimeSignIn("MyAnimeList", anime.malSignInUrl()),
        () -> { anime.disconnectMal(); app.trackersChanged(); });

    // =================================================================================================
    // Cloud Trackers
    // =================================================================================================
    Theme.RoundedPanel cloud = app.settingsCard(pane, "Cloud Trackers");

    // Letterboxd
    populateProviderRow(cloud,
        "Letterboxd",
        trackers.letterboxdConnected()
            ? "Connected as @" + trackers.get("letterboxd.username")
                + "  \u00B7  public diary RSS sync + CSV history/watchlist import"
            : "Sync your public Letterboxd diary RSS feed by username, or import watched/watchlist CSV",
        trackers.letterboxdConnected(),
        Trackers.LETTERBOXD_URL,
        this::showLetterboxdDialog,
        () -> runDisconnect(trackers::disconnectLetterboxd));

    // Simkl
    populateProviderRow(cloud,
        "Simkl",
        trackers.simklConnected()
            ? "Connected" + (trackers.get("simkl.user").isEmpty() ? "" : " as " + trackers.get("simkl.user"))
                + "  \u00B7  movies, TV & anime history, watchlist & scrobbling"
            : "Movies, TV shows & anime tracker with PIN sign-in, two-way history & scrobbling",
        trackers.simklConnected(),
        Trackers.SIMKL_APPS_URL,
        this::showSimklDialog,
        () -> runDisconnect(trackers::disconnectSimkl));

    // MDBList
    populateProviderRow(cloud,
        "MDBList",
        trackers.mdblistConnected()
            ? "Connected" + (trackers.get("mdblist.user").isEmpty() ? "" : " (" + trackers.get("mdblist.user") + ")")
                + "  \u00B7  watched history & watchlist sync via API key"
            : "Watched history & watchlist sync using your personal MDBList API key",
        trackers.mdblistConnected(),
        Trackers.MDBLIST_PREFS_URL,
        this::showMdblistDialog,
        () -> runDisconnect(trackers::disconnectMdblist));
  }

  /** Opens the service's sign-in page; the browser comes back with a cosmistream:// link, or it can be pasted. */
  private void showAnimeSignIn(String service, String url) {
    AutoUpdateClient.openUrl(url);
    JTextField paste = new JTextField();
    Object[] msg = {
        "<html><body style='width:380px'>Approve CosmiStream on the " + service + " page that opened in your browser. "
            + "When the browser asks to open CosmiStream, allow it and you're done.<br><br>"
            + "If nothing happens, copy the address the browser tried to open (it starts with cosmistream://) "
            + "and paste it here:</body></html>",
        paste
    };
    int r = JOptionPane.showConfirmDialog(app.frame, msg, service + " sign-in", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
    if (r != JOptionPane.OK_OPTION && "AniList".equals(service)) app.anime.cancelAnilistSignIn();
    String link = paste.getText().trim();
    if (r == JOptionPane.OK_OPTION && AnimeTracking.isCallback(link)) app.finishAnimeSignIn(link);
  }

  private void populateProviderRow(Theme.RoundedPanel card, String title, String subtitle, boolean connected,
                                   String docsUrl, Runnable onConfigure, Runnable onDisconnect) {
    JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
    btns.setOpaque(false);
    if (docsUrl != null) {
      Theme.PillButton info = new Theme.PillButton("Docs", Theme.PillButton.Style.SUBTLE)
          .compact().withIcon(Theme.Icon.EXTERNAL);
      info.addActionListener(e -> AutoUpdateClient.openUrl(docsUrl));
      btns.add(info);
    }
    if (connected) {
      Theme.PillButton disc = new Theme.PillButton("Disconnect", Theme.PillButton.Style.DANGER).compact();
      disc.addActionListener(e -> onDisconnect.run());
      btns.add(disc);
    }
    Theme.PillButton cfgBtn = new Theme.PillButton(connected ? "Configure" : "Connect",
        connected ? Theme.PillButton.Style.OUTLINE : Theme.PillButton.Style.PRIMARY_GOLD).compact();
    cfgBtn.addActionListener(e -> onConfigure.run());
    btns.add(cfgBtn);
    app.addRow(card, app.settingsRow(title, subtitle, btns));
  }

  @FunctionalInterface
  private interface IoAction { void run() throws IOException; }

  private void runDisconnect(IoAction action) {
    Trackers.IO.execute(() -> {
      try {
        action.run();
      } catch (IOException ex) {
        System.err.println("Trackers disconnect failed: " + ex.getMessage());
      }
      SwingUtilities.invokeLater(app::trackersChanged);
    });
  }

  // =====================================================================================================
  // Dialogs
  // =====================================================================================================

  private void showLetterboxdDialog() {
    JDialog dlg = makeDialog("Configure Letterboxd");
    JPanel mid = verticalBox();
    JTextField userField = field(trackers.get("letterboxd.username"), "Letterboxd username (e.g. johndoe)");
    JLabel status = statusLabel();
    mid.add(labeled("Letterboxd Username (syncs your public diary RSS feed into Library)", pill(userField, 460)));
    mid.add(Box.createVerticalStrut(12));
    JPanel csvRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    csvRow.setOpaque(false);
    csvRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    Theme.PillButton importWatched = new Theme.PillButton("Import watched/diary CSV", Theme.PillButton.Style.OUTLINE).compact();
    Theme.PillButton importWatchlist = new Theme.PillButton("Import watchlist CSV", Theme.PillButton.Style.OUTLINE).compact();
    csvRow.add(importWatched);
    csvRow.add(importWatchlist);
    mid.add(labeled("Full historical import (from letterboxd.com/settings/data/)", csvRow));
    mid.add(Box.createVerticalStrut(8));
    mid.add(status);

    java.util.function.Consumer<Boolean> pickCsv = isWatchlist -> {
      java.nio.file.Path file = FilePicker.openFile(dlg,
          isWatchlist ? "Select Letterboxd watchlist.csv" : "Select Letterboxd watched.csv or diary.csv",
          null, "CSV Files (*.csv)", "csv");
      if (file == null) return;
      importWatched.setEnabled(false);
      importWatchlist.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Importing " + file.getFileName() + "\u2026");
      trackers.background(() -> {
        Object profile = trackers.profile();
        try {
          java.util.Set<String> w = new java.util.LinkedHashSet<>();
          java.util.List<Trakt.HistoryEntry> h = new java.util.ArrayList<>();
          java.util.Set<String> wl = new java.util.LinkedHashSet<>();
          int n = trackers.importLetterboxdCsv(file, isWatchlist, w, h, wl);
          SwingUtilities.invokeLater(() -> {
            importWatched.setEnabled(true);
            importWatchlist.setEnabled(true);
            if (trackers.isCurrent(profile)) app.applyTrackerImport(w, h, wl);
            status.setForeground(Theme.GOLD);
            status.setText("Imported " + n + " film" + (n == 1 ? "" : "s") + " into Library.");
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            importWatched.setEnabled(true);
            importWatchlist.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    };
    importWatched.addActionListener(e -> pickCsv.accept(false));
    importWatchlist.addActionListener(e -> pickCsv.accept(true));

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Connect & Sync", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      save.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Checking Letterboxd RSS feed\u2026");
      Trackers.IO.execute(() -> {
        try {
          trackers.connectLetterboxd(userField.getText());
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
            app.trackersSync(null);
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            save.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });
    finishDialog(dlg, "Configure Letterboxd", mid, cancel, save);
  }

  private void showSimklDialog() {
    JDialog dlg = makeDialog("Connect Simkl");
    JPanel mid = verticalBox();
    JTextField clientIdField = field(trackers.get("simkl.clientId"), "Simkl App Client ID");
    JTextField tokenField = field(trackers.get("simkl.accessToken"), "Optional: paste existing Access Token");
    JLabel pinBox = new JLabel("Enter your Simkl Client ID and click \"Get PIN\" (or paste an Access Token).");
    pinBox.setFont(Theme.font(Font.PLAIN, 13.5f));
    pinBox.setForeground(Theme.TEXT_MUTED);
    JLabel status = statusLabel();

    mid.add(labeled("Client ID (create a free app at simkl.com/settings/developer/new)", pill(clientIdField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Access Token (filled automatically by PIN sign-in)", pill(tokenField, 460)));
    mid.add(Box.createVerticalStrut(10));
    pinBox.setAlignmentX(Component.LEFT_ALIGNMENT);
    mid.add(pinBox);
    mid.add(Box.createVerticalStrut(6));
    mid.add(status);

    int gen = ++simklPollGen;
    Theme.PillButton createApp = new Theme.PillButton("Create Simkl App", Theme.PillButton.Style.SUBTLE)
        .compact().withIcon(Theme.Icon.EXTERNAL);
    createApp.addActionListener(e -> AutoUpdateClient.openUrl(Trackers.SIMKL_APPS_URL));

    Theme.PillButton getPin = new Theme.PillButton("Get PIN", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    Theme.PillButton saveToken = new Theme.PillButton("Save Token", Theme.PillButton.Style.OUTLINE).compact();
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());

    getPin.addActionListener(e -> {
      String cid = clientIdField.getText().trim();
      getPin.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Requesting Simkl PIN\u2026");
      trackers.background(() -> {
        try {
          Trackers.SimklPin pin = trackers.startSimklPin(cid);
          SwingUtilities.invokeLater(() -> {
            pinBox.setForeground(Theme.GOLD);
            pinBox.setText("<html>Open <b>" + YouTubeUi.esc(pin.verificationUrl()) + "</b> and enter PIN: <b>" + YouTubeUi.esc(pin.userCode()) + "</b></html>");
            status.setText("Waiting for approval on simkl.com\u2026");
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(pin.userCode()), null);
            AutoUpdateClient.openUrl(pin.verificationUrl());
          });
          long deadline = System.currentTimeMillis() + Math.min(pin.expiresIn(), 600) * 1000L;
          while (gen == simklPollGen && System.currentTimeMillis() < deadline && dlg.isDisplayable()) {
            try { Thread.sleep(pin.interval() * 1000L); } catch (InterruptedException ie) { break; }
            if (gen != simklPollGen || !dlg.isDisplayable()) break;
            String tok = trackers.pollSimklPin(cid, pin.userCode());
            if (tok != null) {
              SwingUtilities.invokeLater(() -> {
                dlg.dispose();
                app.trackersChanged();
                app.trackersSync(null);
              });
              return;
            }
          }
          SwingUtilities.invokeLater(() -> {
            getPin.setEnabled(true);
            status.setText("PIN timed out. Try again.");
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            getPin.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });

    saveToken.addActionListener(e -> {
      saveToken.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Verifying Simkl token\u2026");
      Trackers.IO.execute(() -> {
        try {
          trackers.saveSimklToken(clientIdField.getText(), tokenField.getText());
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
            app.trackersSync(null);
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            saveToken.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });

    dlg.addWindowListener(new java.awt.event.WindowAdapter() {
      @Override public void windowClosed(java.awt.event.WindowEvent e) { if (gen == simklPollGen) simklPollGen++; }
    });
    finishDialog(dlg, "Connect Simkl", mid, cancel, createApp, saveToken, getPin);
  }

  private void showMdblistDialog() {
    JDialog dlg = makeDialog("Connect MDBList");
    JPanel mid = verticalBox();
    JTextField keyField = field(trackers.get("mdblist.apiKey"), "MDBList API key");
    JLabel status = statusLabel();
    mid.add(labeled("Personal API Key (from mdblist.com/preferences)", pill(keyField, 460)));
    mid.add(Box.createVerticalStrut(8));
    mid.add(status);

    Theme.PillButton openPrefs = new Theme.PillButton("Get API Key", Theme.PillButton.Style.SUBTLE)
        .compact().withIcon(Theme.Icon.EXTERNAL);
    openPrefs.addActionListener(e -> AutoUpdateClient.openUrl(Trackers.MDBLIST_PREFS_URL));
    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Connect", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      save.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Verifying API key\u2026");
      Trackers.IO.execute(() -> {
        try {
          trackers.connectMdblist(keyField.getText());
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
            app.trackersSync(null);
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            save.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });
    finishDialog(dlg, "Connect MDBList", mid, cancel, openPrefs, save);
  }

  private void showMediaTrackerDialog() {
    JDialog dlg = makeDialog("Connect MediaTracker (FOSS)");
    JPanel mid = verticalBox();
    JTextField urlField = field(trackers.get("mediatracker.url"), "https://mediatracker.example.com");
    JTextField tokField = field(trackers.get("mediatracker.token"), "Application Token (Settings -> Application Tokens)");
    JLabel status = statusLabel();
    mid.add(labeled("Server URL", pill(urlField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Application Token", pill(tokField, 460)));
    mid.add(Box.createVerticalStrut(8));
    mid.add(status);

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Connect & Sync", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      save.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Connecting to MediaTracker\u2026");
      Trackers.IO.execute(() -> {
        try {
          trackers.connectMediaTracker(urlField.getText(), tokField.getText());
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
            app.trackersSync(null);
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            save.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });
    finishDialog(dlg, "Connect MediaTracker (FOSS)", mid, cancel, save);
  }

  private void showRyotDialog() {
    JDialog dlg = makeDialog("Connect Ryot (FOSS)");
    JPanel mid = verticalBox();
    JTextField whField = field(trackers.get("ryot.webhookUrl"), "https://ryot.example.com/_i/your-slug");
    JTextField srvField = field(trackers.get("ryot.url"), "Optional: https://ryot.example.com");
    JTextField tokField = field(trackers.get("ryot.token"), "Optional: Ryot API / Auth Token (for GraphQL history pull)");
    JLabel status = statusLabel();
    mid.add(labeled("Jellyfin Sink Webhook URL (Settings -> Integrations -> Create Sink)", pill(whField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Server URL (optional, for pulling watched history into Library)", pill(srvField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("API Token (optional)", pill(tokField, 460)));
    mid.add(Box.createVerticalStrut(8));
    mid.add(status);

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      save.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Saving Ryot configuration\u2026");
      Trackers.IO.execute(() -> {
        try {
          trackers.connectRyot(whField.getText(), srvField.getText(), tokField.getText());
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
            app.trackersSync(null);
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            save.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });
    finishDialog(dlg, "Connect Ryot (FOSS)", mid, cancel, save);
  }

  private void showYamtrackDialog() {
    JDialog dlg = makeDialog("Connect Yamtrack (FOSS)");
    JPanel mid = verticalBox();
    JTextField whField = field(trackers.get("yamtrack.webhookUrl"), "https://yamtrack.example.com/webhook/jellyfin/<token>");
    JLabel status = statusLabel();
    mid.add(labeled("Jellyfin Webhook URL (from Yamtrack -> Integrations -> Jellyfin)", pill(whField, 460)));
    mid.add(Box.createVerticalStrut(8));
    mid.add(status);

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      save.setEnabled(false);
      Trackers.IO.execute(() -> {
        try {
          trackers.connectYamtrack(whField.getText());
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            save.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });
    finishDialog(dlg, "Connect Yamtrack (FOSS)", mid, cancel, save);
  }

  private void showWatcharrDialog() {
    JDialog dlg = makeDialog("Connect Watcharr (FOSS)");
    JPanel mid = verticalBox();
    JTextField urlField = field(trackers.get("watcharr.url"), "https://watcharr.example.com");
    JTextField userField = field(trackers.get("watcharr.user"), "Username");
    JPasswordField passField = new JPasswordField();
    passField.setOpaque(false);
    passField.setBorder(BorderFactory.createEmptyBorder());
    passField.setForeground(Theme.TEXT);
    passField.setCaretColor(Theme.GOLD);
    passField.setFont(Theme.font(Font.PLAIN, 14f));
    JTextField tokField = field(trackers.get("watcharr.token"), "Or paste an existing JWT token");
    JLabel status = statusLabel();

    mid.add(labeled("Server URL", pill(urlField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Username (password is exchanged for a token and never stored)", pill(userField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Password", pill(passField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Or JWT Token", pill(tokField, 460)));
    mid.add(Box.createVerticalStrut(8));
    mid.add(status);

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Sign in & Sync", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      save.setEnabled(false);
      status.setForeground(Theme.TEXT_MUTED);
      status.setText("Signing in to Watcharr\u2026");
      String pass = new String(passField.getPassword());
      Trackers.IO.execute(() -> {
        try {
          if (!pass.isEmpty()) trackers.loginWatcharr(urlField.getText(), userField.getText(), pass);
          else trackers.saveWatcharrToken(urlField.getText(), tokField.getText());
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
            app.trackersSync(null);
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            save.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });
    finishDialog(dlg, "Connect Watcharr (FOSS)", mid, cancel, save);
  }

  private void showWebhookDialog() {
    JDialog dlg = makeDialog("Custom Scrobble Webhook");
    JPanel mid = verticalBox();
    JTextField urlField = field(trackers.get("webhook.url"), "https://tracker.example.com/webhook");
    JTextField tokField = field(trackers.get("webhook.token"), "Optional Bearer token");
    String[] fmts = {"Jellyfin Webhook (Yamtrack / Ryot / compatible)", "CosmiStream JSON"};
    JComboBox<String> fmtBox = new JComboBox<>(fmts);
    fmtBox.setSelectedIndex("json".equalsIgnoreCase(trackers.get("webhook.format")) ? 1 : 0);
    fmtBox.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel status = statusLabel();

    mid.add(labeled("Webhook URL", pill(urlField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Bearer Token (optional)", pill(tokField, 460)));
    mid.add(Box.createVerticalStrut(10));
    mid.add(labeled("Payload Format", fmtBox));
    mid.add(Box.createVerticalStrut(8));
    mid.add(status);

    Theme.PillButton cancel = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    cancel.addActionListener(e -> dlg.dispose());
    Theme.PillButton save = new Theme.PillButton("Save", Theme.PillButton.Style.PRIMARY_GOLD).compact();
    save.addActionListener(e -> {
      save.setEnabled(false);
      String fmt = fmtBox.getSelectedIndex() == 1 ? "json" : "jellyfin";
      Trackers.IO.execute(() -> {
        try {
          trackers.connectWebhook(urlField.getText(), tokField.getText(), fmt);
          SwingUtilities.invokeLater(() -> {
            dlg.dispose();
            app.trackersChanged();
          });
        } catch (IOException ex) {
          SwingUtilities.invokeLater(() -> {
            save.setEnabled(true);
            status.setForeground(Theme.DANGER);
            status.setText(Theme.plain(ex.getMessage()));
          });
        }
      });
    });
    finishDialog(dlg, "Custom Scrobble Webhook", mid, cancel, save);
  }

  // =====================================================================================================
  // Small Swing helpers
  // =====================================================================================================

  private JDialog makeDialog(String title) {
    return new JDialog(app.frame, title, true);
  }

  private void finishDialog(JDialog dlg, String heading, JPanel mid, JComponent... buttons) {
    JPanel body = new JPanel(new BorderLayout(0, 16));
    body.setBackground(Theme.SURFACE);
    body.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1), Theme.pad(24, 28, 22, 28)));
    JLabel head = new JLabel(Theme.plain(heading));
    head.setFont(Theme.font(Font.BOLD, 19f));
    head.setForeground(Theme.TEXT);
    JPanel foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
    foot.setOpaque(false);
    for (JComponent b : buttons) foot.add(b);
    body.add(head, BorderLayout.NORTH);
    body.add(mid, BorderLayout.CENTER);
    body.add(foot, BorderLayout.SOUTH);
    dlg.setContentPane(body);
    dlg.pack();
    dlg.setSize(Math.max(540, dlg.getWidth()), dlg.getHeight());
    dlg.setLocationRelativeTo(app.frame);
    dlg.setVisible(true);
  }

  private static JPanel verticalBox() {
    JPanel p = new JPanel();
    p.setOpaque(false);
    p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
    return p;
  }

  private static JPanel labeled(String text, JComponent field) {
    JPanel p = verticalBox();
    p.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel l = new JLabel(Theme.plain(text));
    l.setFont(Theme.font(Font.PLAIN, 12.5f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    field.setAlignmentX(Component.LEFT_ALIGNMENT);
    p.add(l);
    p.add(Box.createVerticalStrut(5));
    p.add(field);
    return p;
  }

  private static JLabel statusLabel() {
    JLabel l = new JLabel(" ");
    l.setFont(Theme.font(Font.PLAIN, 13f));
    l.setForeground(Theme.TEXT_MUTED);
    l.setAlignmentX(Component.LEFT_ALIGNMENT);
    return l;
  }

  private static JTextField field(String text, String placeholder) {
    JTextField f = CosmiStream.placeholderField(text);
    f.setOpaque(false);
    f.setBorder(BorderFactory.createEmptyBorder());
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 14f));
    f.putClientProperty("placeholder", placeholder);
    return f;
  }

  private static JComponent pill(JComponent f, int width0) {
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

  private static String shortenUrl(String url) {
    if (url == null) return "";
    String clean = url.replaceFirst("^https?://", "");
    int slash = clean.indexOf('/');
    String host = slash > 0 ? clean.substring(0, slash) : clean;
    return host + (slash > 0 ? "/\u2026" : "");
  }
}
