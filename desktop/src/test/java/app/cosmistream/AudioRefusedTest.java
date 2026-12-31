package app.cosmistream;

/** mpv's log lines that mean the sound output refuses the format. Run: java -cp … app.cosmistream.AudioRefusedTest */
public final class AudioRefusedTest {
  public static void main(String[] args) {
    check(true, "[ao/pipewire] Stream in error state, trying to reload...");
    check(true, "[   1.204][w][ao/pipewire] Error during playback: no target node available");
    check(false, "[ao/pipewire] Stream connected");
    check(false, "AO: [pipewire] 48000Hz stereo 2ch floatp");
    check(false, "[ffmpeg] http: Stream in error state");
    check(false, "");
    System.out.println("AudioRefusedTest OK");
  }

  private static void check(boolean want, String line) {
    if (EmbeddedMpv.outputRefused(line) != want) {
      System.err.println("FAIL: expected " + want + " for: " + line);
      System.exit(1);
    }
  }
}
