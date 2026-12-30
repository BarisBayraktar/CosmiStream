package app.cosmistream;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Where files and folders are chosen: the system's dialog ({@link SystemPicker}), else (TV mode, no desktop portal)
 * a theme-matched browser of its own with Places shortcuts, live search filtering, drag-and-drop and keyboard
 * navigation.
 */
final class FilePicker {
  enum Mode { OPEN_FILE, OPEN_MULTI, SAVE_FILE, CHOOSE_DIR }

  private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault());
  private static Path lastDirectory = Paths.get(System.getProperty("user.home", "."));

  private FilePicker() {}

  /** True where the system's dialog can't be driven: TV mode, which has a remote and no mouse or keyboard. */
  static java.util.function.BooleanSupplier builtInOnly = () -> false;

  /** Where the last dialog of each kind (its title) ended up. */
  private static final java.util.Map<String, Path> lastByTitle = new java.util.HashMap<>();

  static Path openFile(Component parent, String title, Path startDir, String filterLabel, String... exts) {
    List<Path> res = pick(parent, title, Mode.OPEN_FILE, startDir, null, "Open", filterLabel, exts);
    return res.isEmpty() ? null : res.get(0);
  }

  static List<Path> openFiles(Component parent, String title, Path startDir, String filterLabel, String... exts) {
    return pick(parent, title, Mode.OPEN_MULTI, startDir, null, "Open", filterLabel, exts);
  }

  static Path saveFile(Component parent, String title, Path startDir, String defaultFileName,
                       String filterLabel, String... exts) {
    List<Path> res = pick(parent, title, Mode.SAVE_FILE, startDir, defaultFileName, "Save", filterLabel, exts);
    return res.isEmpty() ? null : res.get(0);
  }

  static Path chooseDirectory(Component parent, String title, Path startDir, String approveLabel) {
    List<Path> res = pick(parent, title, Mode.CHOOSE_DIR, startDir, null,
        approveLabel == null || approveLabel.isBlank() ? "Select Folder" : approveLabel, null);
    return res.isEmpty() ? null : res.get(0);
  }

  /** The system's dialog where there is one, else this one. */
  private static List<Path> pick(Component parent, String title, Mode mode, Path startDir,
                                 String defaultName, String approveText, String filterLabel, String... exts) {
    String[] types = exts == null ? new String[0] : exts;
    Path start = resolveStartDir(startDir != null ? startDir : lastByTitle.get(title));
    List<Path> res = builtInOnly.getAsBoolean() ? null : SystemPicker.pick(parent,
        new SystemPicker.Ask(mode, title, start, defaultName, approveText, filterLabel, types));
    if (res == null) res = show(parent, title, mode, start, defaultName, approveText, filterLabel, exts);
    if (!res.isEmpty()) {
      Path first = res.get(0).toAbsolutePath();
      lastDirectory = mode == Mode.CHOOSE_DIR ? first : first.getParent();
      lastByTitle.put(title, lastDirectory);
    }
    return res;
  }

  private record FileRow(Path path, boolean directory, String name, long size, long modified) {}

  private static List<Path> show(Component parent, String title, Mode mode, Path startDir,
                                 String defaultName, String approveText, String filterLabel, String... exts) {
    Window owner = parent instanceof Window w ? w : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
    JDialog dlg = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
    dlg.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

    Path initial = resolveStartDir(startDir);
    final Path[] currentDir = {initial};
    final boolean[] filterActive = {exts != null && exts.length > 0};
    final boolean[] showHidden = {false};
    final List<Path> result = new ArrayList<>();

    JPanel root = new JPanel(new BorderLayout(0, Theme.s(14)));
    root.setBackground(Theme.BG);
    root.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.BORDER_STRONG, 1),
        Theme.pad(20, 22, 18, 22)));

    // ---- Top bar: title + drag hint + navigation + search ----
    JPanel top = new JPanel();
    top.setOpaque(false);
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));

    JPanel titleRow = new JPanel(new BorderLayout(Theme.s(12), 0));
    titleRow.setOpaque(false);
    titleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
    JLabel heading = new JLabel(title);
    heading.setFont(Theme.font(Font.BOLD, 20f));
    heading.setForeground(Theme.TEXT);
    titleRow.add(heading, BorderLayout.WEST);

    JLabel dropHint = new JLabel(mode == Mode.SAVE_FILE ? "Pick a folder and enter a file name"
        : mode == Mode.CHOOSE_DIR ? "Navigate to the folder you want to use"
        : "Select a file or drag & drop it anywhere in this window");
    dropHint.setFont(Theme.font(Font.PLAIN, 12.5f));
    dropHint.setForeground(Theme.TEXT_MUTED);
    titleRow.add(dropHint, BorderLayout.EAST);
    top.add(titleRow);
    top.add(Box.createVerticalStrut(Theme.s(12)));

    // Navigation bar: Up, Home, New Folder, Path pill, Search pill
    JPanel navRow = new JPanel(new BorderLayout(Theme.s(10), 0));
    navRow.setOpaque(false);
    navRow.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel navLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.s(6), 0));
    navLeft.setOpaque(false);
    Theme.PillButton upBtn = new Theme.PillButton("Up", Theme.PillButton.Style.SUBTLE).compact();
    Theme.PillButton homeBtn = new Theme.PillButton("Home", Theme.PillButton.Style.SUBTLE).compact();
    navLeft.add(upBtn);
    navLeft.add(homeBtn);
    if (mode == Mode.SAVE_FILE || mode == Mode.CHOOSE_DIR) {
      Theme.PillButton newDirBtn = new Theme.PillButton("+ Folder", Theme.PillButton.Style.SUBTLE).compact();
      navLeft.add(newDirBtn);
      newDirBtn.addActionListener(e -> {
        String name = JOptionPane.showInputDialog(dlg, "New folder name:");
        if (name == null || name.isBlank()) return;
        String safe = name.trim().replace("/", "").replace("\\", "");
        if (safe.isEmpty() || safe.equals(".") || safe.equals("..")) return;
        Path created = currentDir[0].resolve(safe);
        try {
          Files.createDirectories(created);
          currentDir[0] = created;
        } catch (IOException ex) {
          JOptionPane.showMessageDialog(dlg, "Couldn't create folder: " + ex.getMessage(), title, JOptionPane.ERROR_MESSAGE);
        }
        dlg.getRootPane().putClientProperty("refresh", Boolean.TRUE);
      });
    }
    navRow.add(navLeft, BorderLayout.WEST);

    JTextField pathField = styledInput(currentDir[0].toString(), "Folder path");
    Theme.RoundedPanel pathWrap = inputPill(pathField, 320);
    navRow.add(pathWrap, BorderLayout.CENTER);

    JTextField searchField = styledInput("", "Filter files\u2026");
    Theme.RoundedPanel searchWrap = inputPill(searchField, 190);
    navRow.add(searchWrap, BorderLayout.EAST);

    top.add(navRow);
    root.add(top, BorderLayout.NORTH);

    // ---- Center split: Places sidebar + File list ----
    JPanel center = new JPanel(new BorderLayout(Theme.s(14), 0));
    center.setOpaque(false);

    // Left places rail
    Theme.RoundedPanel placesPanel = new Theme.RoundedPanel(16, Theme.SURFACE);
    placesPanel.setLayout(new BoxLayout(placesPanel, BoxLayout.Y_AXIS));
    placesPanel.setBorder(Theme.pad(12, 10, 12, 10));
    placesPanel.setPreferredSize(Theme.dim(175, 360));
    JLabel placesHdr = new JLabel("PLACES");
    placesHdr.setFont(Theme.font(Font.BOLD, 11f));
    placesHdr.setForeground(Theme.TEXT_DIM);
    placesHdr.setBorder(Theme.pad(2, 10, 8, 6));
    placesHdr.setAlignmentX(Component.LEFT_ALIGNMENT);
    placesPanel.add(placesHdr);

    List<Object[]> places = buildPlaces();
    // Center list model & component
    DefaultListModel<FileRow> model = new DefaultListModel<>();
    JList<FileRow> list = new JList<>(model);
    list.setBackground(Theme.SURFACE);
    list.setForeground(Theme.TEXT);
    list.setSelectionMode(mode == Mode.OPEN_MULTI
        ? ListSelectionModel.MULTIPLE_INTERVAL_SELECTION
        : ListSelectionModel.SINGLE_SELECTION);
    list.setFixedCellHeight(Theme.s(38));
    list.setBorder(Theme.pad(6, 6, 6, 6));

    final int[] hoveredIdx = {-1};
    list.addMouseMotionListener(new MouseAdapter() {
      @Override public void mouseMoved(MouseEvent e) {
        int idx = list.locationToIndex(e.getPoint());
        if (idx != hoveredIdx[0]) { hoveredIdx[0] = idx; list.repaint(); }
      }
    });
    list.addMouseListener(new MouseAdapter() {
      @Override public void mouseExited(MouseEvent e) { hoveredIdx[0] = -1; list.repaint(); }
    });

    list.setCellRenderer((jlist, row, index, isSelected, cellHasFocus) -> {
      Theme.RoundedPanel cell = new Theme.RoundedPanel(10,
          isSelected ? Theme.alpha(Theme.GOLD, 42)
              : index == hoveredIdx[0] ? Theme.alpha(Theme.TEXT, 14) : new Color(0, 0, 0, 0));
      cell.setLayout(new BorderLayout(Theme.s(10), 0));
      cell.setBorder(Theme.pad(0, 12, 0, 14));
      JLabel iconLbl = new JLabel(row.directory() ? "\uD83D\uDCC1" : fileGlyph(row.name()));
      iconLbl.setFont(Theme.font(Font.PLAIN, 15f));
      iconLbl.setForeground(row.directory() ? Theme.GOLD : Theme.TEXT_MUTED);
      cell.add(iconLbl, BorderLayout.WEST);

      JLabel nameLbl = new JLabel(Theme.plain(row.name()));
      nameLbl.putClientProperty("html.disable", Boolean.TRUE);
      nameLbl.setFont(Theme.font(row.directory() ? Font.BOLD : Font.PLAIN, 14f));
      nameLbl.setForeground(isSelected ? Theme.GOLD : Theme.TEXT);
      cell.add(nameLbl, BorderLayout.CENTER);

      String meta = row.directory() ? "Folder"
          : formatSize(row.size()) + (row.modified() > 0 ? "  \u00B7  " + DATE_FMT.format(
              LocalDateTime.ofInstant(Instant.ofEpochMilli(row.modified()), ZoneId.systemDefault())) : "");
      JLabel metaLbl = new JLabel(Theme.plain(meta));
      metaLbl.setFont(Theme.font(Font.PLAIN, 12f));
      metaLbl.setForeground(Theme.TEXT_MUTED);
      cell.add(metaLbl, BorderLayout.EAST);
      return cell;
    });

    JScrollPane listScroll = Theme.modernScroll(list, false);
    Theme.RoundedPanel listWrap = new Theme.RoundedPanel(16, Theme.SURFACE);
    listWrap.setLayout(new BorderLayout());
    listWrap.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.alpha(Theme.TEXT, 18), 1),
        Theme.pad(4, 4, 4, 4)));
    listWrap.add(listScroll, BorderLayout.CENTER);

    JLabel emptyLbl = new JLabel("Empty folder");
    emptyLbl.setFont(Theme.font(Font.PLAIN, 14f));
    emptyLbl.setForeground(Theme.TEXT_MUTED);
    emptyLbl.setHorizontalAlignment(SwingConstants.CENTER);

    center.add(placesPanel, BorderLayout.WEST);
    center.add(listWrap, BorderLayout.CENTER);
    root.add(center, BorderLayout.CENTER);

    // ---- Bottom bar: filename field (Save), filter/hidden toggles, Cancel + Approve ----
    JPanel bottom = new JPanel();
    bottom.setOpaque(false);
    bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));

    JTextField fileNameField = styledInput(defaultName == null ? "" : defaultName, "File name");
    if (mode == Mode.SAVE_FILE) {
      JPanel nameRow = new JPanel(new BorderLayout(Theme.s(10), 0));
      nameRow.setOpaque(false);
      nameRow.setAlignmentX(Component.LEFT_ALIGNMENT);
      JLabel lbl = new JLabel("File name");
      lbl.setFont(Theme.font(Font.BOLD, 13.5f));
      lbl.setForeground(Theme.TEXT_MUTED);
      nameRow.add(lbl, BorderLayout.WEST);
      nameRow.add(inputPill(fileNameField, 460), BorderLayout.CENTER);
      bottom.add(nameRow);
      bottom.add(Box.createVerticalStrut(Theme.s(12)));
    }

    JPanel footRow = new JPanel(new BorderLayout(Theme.s(12), 0));
    footRow.setOpaque(false);
    footRow.setAlignmentX(Component.LEFT_ALIGNMENT);

    JPanel footLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.s(8), 0));
    footLeft.setOpaque(false);
    Theme.PillButton filterBtn = null;
    if (exts != null && exts.length > 0) {
      String fLabel = filterLabel != null && !filterLabel.isBlank() ? filterLabel : String.join(", ", exts);
      filterBtn = new Theme.PillButton(fLabel, Theme.PillButton.Style.OUTLINE).compact();
      footLeft.add(filterBtn);
    }
    Theme.PillButton hiddenBtn = new Theme.PillButton("Show hidden", Theme.PillButton.Style.SUBTLE).compact();
    footLeft.add(hiddenBtn);
    footRow.add(footLeft, BorderLayout.WEST);

    JPanel footRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.s(10), 0));
    footRight.setOpaque(false);
    Theme.PillButton cancelBtn = new Theme.PillButton("Cancel", Theme.PillButton.Style.SUBTLE).compact();
    Theme.PillButton okBtn = new Theme.PillButton(approveText, Theme.PillButton.Style.PRIMARY_GOLD).compact();
    footRight.add(cancelBtn);
    footRight.add(okBtn);
    footRow.add(footRight, BorderLayout.EAST);
    bottom.add(footRow);
    root.add(bottom, BorderLayout.SOUTH);

    // ---- Refresh logic ----
    // The folder is listed off the EDT (large or network folders); the filters work on that listing.
    final Path[] listedDir = {null};
    final List<FileRow> listing = new ArrayList<>();
    final int[] listingGen = {0};
    Runnable render = () -> {
      if (!currentDir[0].equals(listedDir[0])) return; // still loading
      String q = searchField.getText().trim().toLowerCase(Locale.ROOT);
      List<FileRow> rows = new ArrayList<>();
      for (FileRow r : listing) {
        if (!showHidden[0] && r.name().startsWith(".")) continue;
        if (mode == Mode.CHOOSE_DIR && !r.directory()) continue;
        if (!r.directory() && filterActive[0] && !matchesExt(r.name(), exts)) continue;
        if (!q.isEmpty() && !r.name().toLowerCase(Locale.ROOT).contains(q)) continue;
        rows.add(r);
      }
      model.clear();
      model.addAll(rows);
      emptyLbl.setText("Empty folder");
      listWrap.removeAll();
      listWrap.add(rows.isEmpty() ? emptyLbl : listScroll, BorderLayout.CENTER);
      listWrap.revalidate();
      listWrap.repaint();
    };
    Runnable reload = () -> {
      Path dir = currentDir[0];
      pathField.setText(dir.toString());
      upBtn.setEnabled(dir.getParent() != null);
      if (!dir.equals(listedDir[0])) {
        model.clear();
        emptyLbl.setText("Loading\u2026");
        listWrap.removeAll();
        listWrap.add(emptyLbl, BorderLayout.CENTER);
        listWrap.revalidate();
        listWrap.repaint();
      }
      int gen = ++listingGen[0];
      Thread lister = new Thread(() -> {
        List<FileRow> rows = listFolder(dir);
        SwingUtilities.invokeLater(() -> {
          if (gen != listingGen[0]) return; // the user has moved on
          listedDir[0] = dir;
          listing.clear();
          listing.addAll(rows);
          render.run();
        });
      }, "cosmistream-file-list");
      lister.setDaemon(true);
      lister.start();
    };

    // Populate Places buttons
    for (Object[] pl : places) {
      String label = (String) pl[0];
      Path target = (Path) pl[1];
      Theme.RoundedPanel rowP = new Theme.RoundedPanel(10, new Color(0, 0, 0, 0));
      rowP.setLayout(new BorderLayout(Theme.s(8), 0));
      rowP.setBorder(Theme.pad(8, 10, 8, 10));
      rowP.setAlignmentX(Component.LEFT_ALIGNMENT);
      rowP.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
      JLabel lbl = new JLabel(Theme.plain(label));
      lbl.setFont(Theme.font(Font.PLAIN, 13.5f));
      lbl.setForeground(Theme.TEXT);
      rowP.add(lbl, BorderLayout.CENTER);
      rowP.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.s(36)));
      rowP.addMouseListener(new MouseAdapter() {
        @Override public void mouseEntered(MouseEvent e) { rowP.setColors(Theme.alpha(Theme.TEXT, 14), null, null); }
        @Override public void mouseExited(MouseEvent e) { rowP.setColors(new Color(0, 0, 0, 0), null, null); }
        @Override public void mouseClicked(MouseEvent e) {
          currentDir[0] = target;
          searchField.setText("");
          reload.run();
        }
      });
      placesPanel.add(rowP);
      placesPanel.add(Box.createVerticalStrut(2));
    }

    Runnable confirm = () -> {
      if (mode == Mode.CHOOSE_DIR) {
        FileRow sel = list.getSelectedValue();
        Path chosen = (sel != null && sel.directory()) ? sel.path() : currentDir[0];
        lastDirectory = chosen;
        result.add(chosen);
        dlg.dispose();
        return;
      }
      if (mode == Mode.SAVE_FILE) {
        String name = fileNameField.getText().trim();
        if (name.isEmpty()) {
          FileRow sel = list.getSelectedValue();
          if (sel != null && !sel.directory()) name = sel.name();
        }
        if (name.isEmpty()) return;
        // Never over an existing file: the caller shows the name that was used.
        Path out = freeName(currentDir[0].resolve(withExtension(name, exts)));
        lastDirectory = currentDir[0];
        result.add(out);
        dlg.dispose();
        return;
      }
      List<FileRow> sels = list.getSelectedValuesList();
      if (sels.isEmpty()) return;
      if (sels.size() == 1 && sels.get(0).directory()) {
        currentDir[0] = sels.get(0).path();
        searchField.setText("");
        reload.run();
        return;
      }
      for (FileRow r : sels) if (!r.directory()) result.add(r.path());
      if (!result.isEmpty()) {
        lastDirectory = currentDir[0];
        dlg.dispose();
      }
    };

    // Wire events
    upBtn.addActionListener(e -> {
      Path p = currentDir[0].getParent();
      if (p != null) { currentDir[0] = p; reload.run(); }
    });
    homeBtn.addActionListener(e -> {
      currentDir[0] = Paths.get(System.getProperty("user.home", "."));
      reload.run();
    });
    pathField.addActionListener(e -> {
      Path entered = Paths.get(pathField.getText().trim());
      if (Files.isDirectory(entered)) { currentDir[0] = entered; reload.run(); }
    });
    searchField.getDocument().addDocumentListener(new DocumentListener() {
      @Override public void insertUpdate(DocumentEvent e) { render.run(); }
      @Override public void removeUpdate(DocumentEvent e) { render.run(); }
      @Override public void changedUpdate(DocumentEvent e) { render.run(); }
    });
    if (filterBtn != null) {
      Theme.PillButton fb = filterBtn;
      String fLabel = filterLabel != null && !filterLabel.isBlank() ? filterLabel : String.join(", ", exts);
      fb.addActionListener(e -> {
        filterActive[0] = !filterActive[0];
        fb.setText(filterActive[0] ? fLabel : "All files");
        render.run();
      });
    }
    hiddenBtn.addActionListener(e -> {
      showHidden[0] = !showHidden[0];
      hiddenBtn.setText(showHidden[0] ? "Hide hidden" : "Show hidden");
      render.run();
    });
    list.addListSelectionListener(e -> {
      if (e.getValueIsAdjusting()) return;
      FileRow sel = list.getSelectedValue();
      if (mode == Mode.SAVE_FILE && sel != null && !sel.directory()) fileNameField.setText(sel.name());
    });
    list.addMouseListener(new MouseAdapter() {
      @Override public void mouseClicked(MouseEvent e) {
        if (e.getClickCount() == 2) {
          FileRow sel = list.getSelectedValue();
          if (sel == null) return;
          if (sel.directory()) {
            currentDir[0] = sel.path();
            searchField.setText("");
            reload.run();
          } else {
            confirm.run();
          }
        }
      }
    });
    list.addKeyListener(new KeyAdapter() {
      @Override public void keyPressed(KeyEvent e) {
        if (e.getKeyCode() == KeyEvent.VK_ENTER) confirm.run();
        else if (e.getKeyCode() == KeyEvent.VK_BACK_SPACE) {
          Path p = currentDir[0].getParent();
          if (p != null) { currentDir[0] = p; reload.run(); }
        }
      }
    });
    fileNameField.addActionListener(e -> confirm.run());
    okBtn.addActionListener(e -> confirm.run());
    cancelBtn.addActionListener(e -> dlg.dispose());

    // Escape closes dialog
    root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "close");
    root.getActionMap().put("close", new AbstractAction() {
      @Override public void actionPerformed(java.awt.event.ActionEvent e) { dlg.dispose(); }
    });

    // Drag & drop support onto the picker dialog
    dlg.setTransferHandler(new TransferHandler() {
      @Override public boolean canImport(TransferSupport s) {
        return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
      }
      @Override public boolean importData(TransferSupport s) {
        try {
          Object data = s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
          if (data instanceof List<?> files && !files.isEmpty()) {
            for (Object o : files) {
              if (o instanceof File f) {
                Path p = f.toPath();
                if (Files.isDirectory(p)) {
                  if (mode == Mode.CHOOSE_DIR) { result.add(p); lastDirectory = p; dlg.dispose(); return true; }
                  currentDir[0] = p;
                  reload.run();
                  return true;
                } else if (mode == Mode.OPEN_FILE || mode == Mode.OPEN_MULTI) {
                  result.add(p);
                  if (mode == Mode.OPEN_FILE) break;
                }
              }
            }
            if (!result.isEmpty()) {
              lastDirectory = result.get(0).getParent();
              dlg.dispose();
              return true;
            }
          }
        } catch (Exception ignored) {}
        return false;
      }
    });

    // Property listener for "+ Folder" refresh
    dlg.getRootPane().addPropertyChangeListener("refresh", evt -> reload.run());

    reload.run();
    dlg.setContentPane(root);
    dlg.setSize(Theme.dim(820, 560));
    dlg.setMinimumSize(Theme.dim(640, 420));
    dlg.setLocationRelativeTo(owner);
    if (mode == Mode.SAVE_FILE) SwingUtilities.invokeLater(() -> {
      fileNameField.requestFocusInWindow();
      fileNameField.selectAll();
    });
    dlg.setVisible(true);
    return result;
  }

  /** Folders first, then by name. Blocking. */
  private static List<FileRow> listFolder(Path dir) {
    List<FileRow> rows = new ArrayList<>();
    try (var stream = Files.list(dir)) {
      stream.forEach(p -> {
        String name = p.getFileName() == null ? p.toString() : p.getFileName().toString();
        boolean isDir = false;
        long sz = 0L, mod = 0L;
        try {
          BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
          isDir = a.isDirectory();
          if (!isDir) sz = a.size();
          mod = a.lastModifiedTime().toMillis();
        } catch (IOException ignored) {}
        rows.add(new FileRow(p, isDir, name, sz, mod));
      });
    } catch (IOException | UncheckedIOException ignored) {}
    rows.sort(Comparator.comparing(FileRow::directory).reversed()
        .thenComparing(FileRow::name, String.CASE_INSENSITIVE_ORDER));
    return rows;
  }

  /** {@code name} with the first of {@code exts} added when it has none of them. */
  static String withExtension(String name, String[] exts) {
    if (matchesExt(name, exts)) return name;
    return name + (exts[0].startsWith(".") ? "" : ".") + exts[0];
  }

  /** {@code file}, or "name (2).ext" ... when it exists. */
  static Path freeName(Path file) {
    if (!Files.exists(file)) return file;
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    String base = dot > 0 ? name.substring(0, dot) : name, ext = dot > 0 ? name.substring(dot) : "";
    Path p = file;
    for (int i = 2; Files.exists(p); i++) p = file.resolveSibling(base + " (" + i + ")" + ext);
    return p;
  }

  private static Path resolveStartDir(Path startDir) {
    if (startDir != null && Files.isDirectory(startDir)) return startDir.toAbsolutePath().normalize();
    if (startDir != null && startDir.getParent() != null && Files.isDirectory(startDir.getParent())) {
      return startDir.getParent().toAbsolutePath().normalize();
    }
    if (lastDirectory != null && Files.isDirectory(lastDirectory)) return lastDirectory;
    return Paths.get(System.getProperty("user.home", ".")).toAbsolutePath().normalize();
  }

  private static List<Object[]> buildPlaces() {
    List<Object[]> out = new ArrayList<>();
    Path home = Paths.get(System.getProperty("user.home", "."));
    if (Files.isDirectory(home)) out.add(new Object[]{"Home", home});
    for (String sub : List.of("Desktop", "Documents", "Downloads", "Videos", "Pictures", "Music")) {
      Path p = home.resolve(sub);
      if (Files.isDirectory(p)) out.add(new Object[]{sub, p});
    }
    Path root = Paths.get("/");
    if (Files.isDirectory(root)) out.add(new Object[]{"Filesystem", root});
    return out;
  }

  static boolean matchesExt(String name, String[] exts) {
    if (exts == null || exts.length == 0) return true;
    String lower = name.toLowerCase(Locale.ROOT);
    for (String e : exts) {
      String clean = e.startsWith(".") ? e.toLowerCase(Locale.ROOT) : "." + e.toLowerCase(Locale.ROOT);
      if (lower.endsWith(clean)) return true;
    }
    return false;
  }

  private static String fileGlyph(String name) {
    String lower = name.toLowerCase(Locale.ROOT);
    if (lower.endsWith(".m3u") || lower.endsWith(".m3u8")) return "\uD83D\uDCFA";
    if (lower.endsWith(".mkv") || lower.endsWith(".mp4") || lower.endsWith(".webm") || lower.endsWith(".avi")) return "\uD83C\uDFAC";
    if (lower.endsWith(".json") || lower.endsWith(".csv") || lower.endsWith(".txt")) return "\uD83D\uDCC4";
    if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp")) return "\uD83D\uDDBC";
    return "\uD83D\uDCC4";
  }

  private static String formatSize(long bytes) {
    if (bytes < 1024) return bytes + " B";
    if (bytes < 1024 * 1024) return I18n.num(bytes / 1024.0, 1) + " KB";
    if (bytes < 1024L * 1024 * 1024) return I18n.num(bytes / (1024.0 * 1024.0), 1) + " MB";
    return I18n.num(bytes / (1024.0 * 1024.0 * 1024.0), 2) + " GB";
  }

  private static JTextField styledInput(String text, String placeholder) {
    JTextField f = CosmiStream.placeholderField(text);
    f.setOpaque(false);
    f.setBorder(BorderFactory.createEmptyBorder());
    f.setForeground(Theme.TEXT);
    f.setCaretColor(Theme.GOLD);
    f.setFont(Theme.font(Font.PLAIN, 13.5f));
    f.putClientProperty("placeholder", placeholder);
    return f;
  }

  private static Theme.RoundedPanel inputPill(JTextField f, int width0) {
    Theme.RoundedPanel wrap = new Theme.RoundedPanel(12, Theme.SURFACE);
    wrap.setLayout(new BorderLayout());
    wrap.setBorder(BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(Theme.alpha(Theme.TEXT, 22), 1),
        Theme.pad(0, 12, 0, 12)));
    wrap.add(f, BorderLayout.CENTER);
    wrap.setPreferredSize(Theme.dim(width0, 36));
    return wrap;
  }
}
