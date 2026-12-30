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
    System.out.println("WindowsSchemesTest: ok");
  }

  private static void check(Object actual, Object expected) {
    boolean same = actual instanceof String[] a ? Arrays.equals(a, (String[]) expected) : Objects.equals(actual, expected);
    if (!same) throw new AssertionError("expected " + expected + ", got " + actual);
  }
}
