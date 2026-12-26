package app.cosmistream;

import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Windows draws the title bar and border of every window itself, white unless the window asks for dark mode
 * through {@code DwmSetWindowAttribute}. Java 17 can't call it, so a hidden PowerShell helper (started once,
 * without a console window, like mpv and yt-dlp) does it for each window CosmiStream opens: dark mode in a dark
 * theme, and on Windows 11 the theme's own title-bar, text and border colours. Nothing happens elsewhere.
 */
final class WindowsTitleBar {
  private WindowsTitleBar() {}

  private static final String SCRIPT = String.join("\r\n",
      "$ErrorActionPreference = 'SilentlyContinue'",
      "Add-Type -Namespace CosmiStream -Name Dwm -MemberDefinition @'",
      "[DllImport(\"dwmapi.dll\")] public static extern int DwmSetWindowAttribute(IntPtr h, int a, ref int v, int s);",
      "[DllImport(\"user32.dll\")] public static extern bool SetWindowPos(IntPtr h, IntPtr a, int x, int y, int cx, int cy, uint f);",
      "[DllImport(\"user32.dll\")] public static extern IntPtr GetWindowLongPtr(IntPtr h, int i);",
      "[DllImport(\"user32.dll\")] public static extern IntPtr SetWindowLongPtr(IntPtr h, int i, IntPtr v);",
      "'@",
      "while ($null -ne ($l = [Console]::In.ReadLine())) {",
      "  $p = $l.Split(' ')",
      // "S <hwnd>": an undecorated window (CosmiStream's own title bar) gets WS_MINIMIZEBOX | WS_MAXIMIZEBOX |
      // WS_SYSMENU, so its taskbar button minimizes / restores it and Win+arrow keys work; no caption is drawn.
      "  if ($p.Length -eq 2 -and $p[0] -eq 'S') {",
      "    $h = [IntPtr][long]$p[1]",
      "    $s = [long][CosmiStream.Dwm]::GetWindowLongPtr($h, -16) -bor 0x000B0000",
      "    [void][CosmiStream.Dwm]::SetWindowLongPtr($h, -16, [IntPtr]$s)",
      // 33 = DWMWA_WINDOW_CORNER_PREFERENCE, 2 = round (Windows 11; ignored before)
      "    $r = 2; [void][CosmiStream.Dwm]::DwmSetWindowAttribute($h, 33, [ref]$r, 4)",
      "    [void][CosmiStream.Dwm]::SetWindowPos($h, [IntPtr]::Zero, 0, 0, 0, 0, 0x37)",
      "    continue",
      "  }",
      "  if ($p.Length -lt 5) { continue }",
      "  $h = [IntPtr][long]$p[0]",
      "  $d = [int]$p[1]",
      // 20 = DWMWA_USE_IMMERSIVE_DARK_MODE (Windows 10 20H1+), 19 = the same before 20H1
      "  if ([CosmiStream.Dwm]::DwmSetWindowAttribute($h, 20, [ref]$d, 4) -ne 0) { [void][CosmiStream.Dwm]::DwmSetWindowAttribute($h, 19, [ref]$d, 4) }",
      // 35 caption, 36 caption text, 34 border colour (Windows 11; 0xFFFFFFFF = system default)
      "  $c = [int]$p[2]; [void][CosmiStream.Dwm]::DwmSetWindowAttribute($h, 35, [ref]$c, 4)",
      "  $t = [int]$p[3]; [void][CosmiStream.Dwm]::DwmSetWindowAttribute($h, 36, [ref]$t, 4)",
      "  $b = [int]$p[4]; [void][CosmiStream.Dwm]::DwmSetWindowAttribute($h, 34, [ref]$b, 4)",
      // repaint the frame now: SWP_NOSIZE | SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED
      "  [void][CosmiStream.Dwm]::SetWindowPos($h, [IntPtr]::Zero, 0, 0, 0, 0, 0x37)",
      "}",
      "");

  private static Writer helper;
  private static boolean failed;

  /** On Windows: styles every window from now on, and each open one again when the theme changes. */
  static void install() {
    if (!Platform.isWindows()) return;
    Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
      if (e.getID() == WindowEvent.WINDOW_OPENED && e.getSource() instanceof Window w) style(w);
    }, AWTEvent.WINDOW_EVENT_MASK);
  }

  /** After a theme change: every open window to the new colours. */
  static void restyleAll() {
    if (!Platform.isWindows()) return;
    for (Window w : Window.getWindows()) if (w.isDisplayable()) style(w);
  }

  private static void style(Window w) {
    boolean decorated = (w instanceof Frame f && !f.isUndecorated()) || (w instanceof Dialog d && !d.isUndecorated());
    if (!decorated) return;
    Long hwnd = EmbeddedMpv.x11WindowId(w); // WComponentPeer.getHWnd on Windows
    if (hwnd == null) return;
    boolean light = Theme.isLight();
    int caption = light ? -1 : colorRef(Theme.SIDEBAR != null ? Theme.SIDEBAR : Theme.BG);
    int text = light ? -1 : colorRef(Theme.TEXT);
    int border = light ? -1 : colorRef(Theme.BORDER != null ? Theme.BORDER : Theme.BG);
    send(Long.toUnsignedString(hwnd) + " " + (light ? 0 : 1) + " " + caption + " " + text + " " + border);
  }

  /**
   * An undecorated window (CosmiStream's own title bar, {@link WindowDecorations}) has no minimize box, so Windows
   * wouldn't minimize it from its taskbar button: give it the minimize / maximize boxes and the system menu, and on
   * Windows 11 rounded corners.
   */
  static void allowTaskbarMinimize(Window w) {
    if (!Platform.isWindows()) return;
    Long hwnd = EmbeddedMpv.x11WindowId(w); // WComponentPeer.getHWnd on Windows
    if (hwnd != null) send("S " + Long.toUnsignedString(hwnd));
  }

  /** A Windows COLORREF (0x00BBGGRR); -1 (0xFFFFFFFF) keeps the system colour. */
  private static int colorRef(Color c) {
    if (c == null) return -1;
    return (c.getBlue() << 16) | (c.getGreen() << 8) | c.getRed();
  }

  private static synchronized void send(String line) {
    if (failed) return;
    try {
      if (helper == null) helper = start();
      helper.write(line + "\r\n");
      helper.flush();
    } catch (IOException ex) {
      failed = true; // no PowerShell: the system title bar stays
      System.err.println("Title bar helper unavailable: " + ex.getMessage());
    }
  }

  private static Writer start() throws IOException {
    Path dir = Platform.cacheBase().resolve("cosmistream");
    Files.createDirectories(dir);
    Path ps1 = dir.resolve("titlebar.ps1");
    Files.writeString(ps1, SCRIPT, StandardCharsets.US_ASCII);
    String shell;
    try { shell = AutoUpdateClient.windowsPowerShell(); } catch (java.io.IOException e) { shell = "powershell.exe"; }
    Process p = new ProcessBuilder(List.of(shell, "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
        "-WindowStyle", "Hidden", "-File", ps1.toString()))
        .redirectErrorStream(true)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .start();
    return new OutputStreamWriter(p.getOutputStream(), StandardCharsets.US_ASCII);
  }
}
