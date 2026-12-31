package app.cosmistream;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** What's new in the app's language: a release-notes file replaces the notes of the releases it has. */
public final class ReleaseNotesLanguageTest {
  public static void main(String[] args) throws Exception {
    List<Object> releases = List.of(
        Map.of("tag_name", "v9.0.1", "body", "Release 9.0.1: new\n\n- One"),
        Map.of("tag_name", "v9.0.0", "body", "Release 9.0.0: older\n\n- Two"));
    Map<String, String> tr = AutoUpdateClient.notesByVersion("9.0.1: yeni\r\n\r\nMasaüstü\r\n- Bir\r\n\r\n0.1.0: eski\n");
    check("9.0.1: yeni\n\nMasaüstü\n- Bir\n\n9.0.0: older\n\n- Two", AutoUpdateClient.notesSince("8.0.0", releases, tr));
    check("9.0.1: new\n\n- One", AutoUpdateClient.notesSince("9.0.0", releases, AutoUpdateClient.notesByVersion("<html>no</html>")));
    check("https://codefloe.com/BarisBayraktar/CosmiStream/raw/tag/v0.7.6/release-notes/tr.md",
        AutoUpdateClient.translationUrl("v0.7.6", "tr"));
    check(null, AutoUpdateClient.translationUrl("v0.7.6", "en"));
    check(null, AutoUpdateClient.translationUrl("v1/../../x", "tr"));
    Path file = Path.of("release-notes", "tr.md");
    if (Files.exists(file) && !AutoUpdateClient.notesByVersion(Files.readString(file)).containsKey(AutoUpdateClient.CURRENT_VERSION)) {
      throw new AssertionError("release-notes/tr.md has no " + AutoUpdateClient.CURRENT_VERSION);
    }
    System.out.println("ReleaseNotesLanguageTest passed");
  }

  private static void check(String want, String got) {
    if (!java.util.Objects.equals(want, got)) throw new AssertionError("expected " + want + "\n got " + got);
  }
}
