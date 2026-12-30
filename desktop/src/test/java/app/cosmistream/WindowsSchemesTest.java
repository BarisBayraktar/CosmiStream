package app.cosmistream;

import java.util.Arrays;
import java.util.Objects;

/** Windows link registration: the registry text and the decisions, which can be checked on any system. */
public final class WindowsSchemesTest {
  public static void main(String[] args) {
    String cmd = CosmiStream.windowsOpenCommand("C:\\Users\\\u015eule O'Neil\\Cosmi Stream\\CosmiStream.exe");
    check(cmd, "\"C:\\Users\\\u015eule O'Neil\\Cosmi Stream\\CosmiStream.exe\" \"%1\"");

    String reg = CosmiStream.windowsSchemeReg("magnet", cmd);
    check(reg, "Windows Registry Editor Version 5.00\r\n\r\n"
        + "[HKEY_CURRENT_USER\\Software\\Classes\\magnet]\r\n@=\"URL:magnet\"\r\n\"URL Protocol\"=\"\"\r\n\r\n"
        + "[HKEY_CURRENT_USER\\Software\\Classes\\magnet\\shell\\open\\command]\r\n"
        + "@=\"\\\"C:\\\\Users\\\\\u015eule O'Neil\\\\Cosmi Stream\\\\CosmiStream.exe\\\" \\\"%1\\\"\"\r\n");
    check(reg.contains("HKEY_LOCAL_MACHINE"), false);

    // What "reg export" writes reads back as the same command.
    check(CosmiStream.regDefaultValue(reg.substring(reg.indexOf("[HKEY_CURRENT_USER\\Software\\Classes\\magnet\\shell"))), cmd);
    check(CosmiStream.regDefaultValue("[HKEY_CLASSES_ROOT\\x]\r\n\"DelegateExecute\"=\"{0}\"\r\n"), null);
    check(CosmiStream.regDefaultValue("@=hex(2):22,00\r\n"), null);

    check(CosmiStream.shouldClaimScheme(false, null, cmd), true);
    check(CosmiStream.shouldClaimScheme(true, cmd, cmd), false);
    check(CosmiStream.shouldClaimScheme(true, "\"D:\\old\\CosmiStream.exe\" \"%1\"", cmd), true);
    check(CosmiStream.shouldClaimScheme(true, "\"C:\\Program Files\\qBittorrent\\qbittorrent.exe\" \"%1\"", cmd), false);
    check(CosmiStream.shouldClaimScheme(true, null, cmd), false);

    check(CosmiStream.onlyTheLink(new String[]{"cosmistream://x", "--cloudstream-test", "a"}),
        new String[]{"cosmistream://x"});
    check(CosmiStream.onlyTheLink(new String[]{"MAGNET:?xt=1", "\\\\host\\share\\a.mkv"}), new String[]{"MAGNET:?xt=1"});
    check(CosmiStream.onlyTheLink(new String[]{"a.mkv", "b.mkv"}), new String[]{"a.mkv", "b.mkv"});
    removal(cmd);
    System.out.println("WindowsSchemesTest: ok");
  }

  /** --unregister-links: only what the app wrote, and only while it is the app's. */
  private static void removal(String cmd) {
    String key = "HKCU\\Software\\Classes\\magnet";
    String ours = CosmiStream.windowsSchemeReg("magnet", cmd);
    check(removal(ours, cmd, false), key);
    check(removal("\uFEFF" + ours, cmd.toUpperCase(java.util.Locale.ROOT).replace("%1", "%1"), true), key);
    // As "reg export" prints it, with the keys in between.
    check(removal(ours + "\r\n[HKEY_CURRENT_USER\\Software\\Classes\\magnet\\shell]\r\n\r\n"
        + "[HKEY_CURRENT_USER\\Software\\Classes\\magnet\\shell\\open]\r\n", cmd, true), key);

    // Another program's handler, or a command that merely mentions CosmiStream, stays.
    for (String other : new String[]{"\"C:\\Program Files\\qBittorrent\\qbittorrent.exe\" \"%1\"",
        "\"C:\\x\\other.exe\" \"C:\\y\\CosmiStream.exe\" \"%1\"", "C:\\gone\\CosmiStream.exe %1"}) {
      check(removal(CosmiStream.windowsSchemeReg("magnet", other), cmd, false), null);
    }
    // Another copy of CosmiStream keeps its links while it exists, and loses them once it is gone.
    String copy = CosmiStream.windowsSchemeReg("magnet", "\"D:\\portable\\CosmiStream.exe\" \"%1\"");
    check(removal(copy, cmd, true), null);
    check(removal(copy, cmd, false), key);
    // What something else added under our key survives.
    check(removal(ours + "\r\n[HKEY_CURRENT_USER\\Software\\Classes\\magnet\\DefaultIcon]\r\n@=\"x\"\r\n", cmd, true),
        key + "\\shell\\open\\command");
    check(removal(ours.replace("@=\"URL:magnet\"", "@=\"Magnet link\""), cmd, true), key + "\\shell\\open\\command");
    // No command, or some other key: nothing to do.
    check(removal("[HKEY_CURRENT_USER\\Software\\Classes\\magnet]\r\n\"URL Protocol\"=\"\"\r\n", cmd, false), null);
    check(removal(CosmiStream.windowsSchemeReg("magnetx", cmd), cmd, false), null);
  }

  private static String removal(String reg, String command, boolean exists) {
    return CosmiStream.windowsSchemeRemoval(reg, "magnet", command, exe -> exists);
  }

  private static void check(Object actual, Object expected) {
    boolean same = actual instanceof String[] a ? Arrays.equals(a, (String[]) expected) : Objects.equals(actual, expected);
    if (!same) throw new AssertionError("expected " + expected + ", got " + actual);
  }
}
