package app.cosmistream;

import java.util.List;
import java.util.Set;

/** The audio track picked for a TV, the format it is converted to, and the track names built from mpv's profile. */
public final class TvAudioTest {
  private static int failures;

  private static final String FILM = """
      Input #0, matroska,webm, from 'film.mkv':
        Metadata:
          ENCODER         : Lavf63.1.100
        Stream #0:0: Video: h264 (High), yuv420p(progressive), 1920x1080, 24 fps
        Stream #0:1(eng): Audio: truehd, 48000 Hz, 7.1, s32 (24 bit) (default)
        Stream #0:2(tur): Audio: dts (dca) (DTS), 48000 Hz, 5.1(side), fltp, 1536 kb/s
        Stream #0:3(tur): Audio: aac (LC), 48000 Hz, stereo, fltp
          Metadata:
            title           : Director Commentary
        Stream #0:4(ger): Audio: ac3, 48000 Hz, 5.1(side), fltp, 448 kb/s
        Stream #0:5(eng): Audio: ac3, 48000 Hz, 5.1(side), fltp, 640 kb/s
        Stream #0:6(eng): Subtitle: subrip (srt)
      """;

  public static void main(String[] args) {
    TvServer.Probe film = TvServer.parseProbe(FILM);
    Set<String> ac3 = Set.of("aac", "ac3");
    check("container", film.container().equals("matroska,webm"));
    check("tracks", film.audio().size() == 5 && film.audio().get(0).channels() == 8 && film.audio().get(1).channels() == 6);
    check("commentary", film.audio().get(2).commentary() && !film.audio().get(1).commentary());
    pick(film, ac3, null, 4, true);         // the English AC-3 next to the TrueHD
    pick(film, ac3, "German", 3, true);
    pick(film, ac3, "Turkish", 1, false);   // not the commentary, though the TV plays it
    pick(film, Set.of("aac", "dts"), "Turkish", 1, true);
    pick(film, ac3, "Japanese", 4, true);   // not there: the file's own language
    pick(film, Set.of("aac", "truehd"), null, 0, true);

    TvServer.Probe pcm = TvServer.parseProbe("Input #0, matroska,webm, from 'a':\n  Stream #0:1: Audio: pcm_s16le, 48000 Hz, 6 channels, s16\n");
    check("PCM in MKV converts", !TvServer.chooseAudio(pcm, Set.of("aac", "pcm_s16le"), null).copy() && pcm.audio().get(0).channels() == 6);
    TvServer.Probe wav = TvServer.parseProbe("Input #0, wav, from 'a':\n  Stream #0:0: Audio: pcm_s16le, 48000 Hz, 2 channels, s16\n");
    check("PCM in WAV plays", TvServer.chooseAudio(wav, Set.of("aac", "pcm_s16le"), null).copy());

    check("surround to AC-3", TvServer.audioEncoder(8, Set.of("aac", "ac3", "eac3")).containsAll(List.of("ac3", "640k")));
    check("surround to E-AC-3", TvServer.audioEncoder(6, Set.of("aac", "eac3")).contains("eac3"));
    check("surround to AAC", TvServer.audioEncoder(6, Set.of("aac")).containsAll(List.of("aac", "384k")));
    check("stereo to AAC", TvServer.audioEncoder(2, ac3).equals(List.of("-c:a", "aac", "-b:a", "192k", "-af", "aformat=sample_rates=48000|44100|32000")));

    check("Chromecast: compat track", TvServer.silentOnChromecast(film) == null);
    check("Chromecast: TrueHD only", "truehd".equals(TvServer.silentOnChromecast(
        TvServer.parseProbe("Input #0, matroska,webm, from 'a':\n  Stream #0:1(eng): Audio: truehd, 48000 Hz, 7.1, s32\n"))));

    check("Chromecast: FLAC up to 96 kHz", TvServer.silentOnChromecast(flac(96000)) == null);
    check("Chromecast: not 192 kHz FLAC", "flac".equals(TvServer.silentOnChromecast(flac(192000))));
    check("FLAC soundtrack copied for a TV that plays it", TvServer.chooseAudio(flac(96000), Set.of("aac", "flac"), null).copy());
    check("content type", "audio/flac".equals(CastSession.guessMime("/music/a.FLAC")));
    check("local names", LocalMedia.EXTENSIONS.contains("flac") && !LocalMedia.isVideoName("a.flac"));
    try {
      java.nio.file.Path album = java.nio.file.Files.createTempDirectory("tvaudio"), movie = java.nio.file.Files.createTempDirectory("tvaudio");
      for (String n : new String[]{"2.flac", "10.flac", "cover.jpg"}) java.nio.file.Files.createFile(album.resolve(n));
      for (String n : new String[]{"a.mkv", "score.flac"}) java.nio.file.Files.createFile(movie.resolve(n));
      check("album folder", LocalMedia.expand(List.of(album), false).stream().map(f -> f.getFileName().toString()).toList()
          .equals(List.of("2.flac", "10.flac")));
      check("film folder", LocalMedia.expand(List.of(movie), false).equals(List.of(movie.resolve("a.mkv"))));
      check("dropped file", LocalMedia.expand(List.of(album.resolve("2.flac"), album.resolve("cover.jpg")), false).size() == 1);
      for (java.nio.file.Path dir : List.of(album, movie)) {
        try (var files = java.nio.file.Files.list(dir)) { for (var f : files.toList()) java.nio.file.Files.delete(f); }
        java.nio.file.Files.delete(dir);
      }
    } catch (java.io.IOException e) {
      check("folders: " + e, false);
    }

    // Alternates: what the TV decodes and fits in the playlist, next to the chosen track.
    check("alternates", TvServer.alternates(film, film.audio().get(4), Set.of("aac", "ac3")).stream()
        .map(TvServer.AudioTrack::index).toList().equals(List.of(2, 3)));
    java.nio.file.Path dir = java.nio.file.Path.of("d");
    List<String> single = TvServer.hlsOutput(dir, film.audio().get(1), TvServer.audioEncoder(6, ac3), List.of());
    check("single track playlist", single.contains("0:a:1") && single.contains("-c:a") && !single.contains("-var_stream_map")
        && single.get(single.size() - 1).endsWith("index.m3u8"));
    List<String> many = TvServer.hlsOutput(dir, film.audio().get(1), TvServer.audioEncoder(6, ac3), List.of(film.audio().get(3)));
    check("renditions: " + many, many.containsAll(List.of("-c:a:0", "-b:a:0", "-filter:a:0", "-c:a:1", "-master_pl_name"))
        && !many.contains("-af") && many.contains("v:0,agroup:aud a:0,agroup:aud,language:tur,default:yes a:1,agroup:aud,language:ger"));

    name("eac3", "Dolby Digital Plus + Dolby Atmos", "Dolby Digital+ Atmos");
    name("truehd", "Dolby TrueHD + Dolby Atmos", "TrueHD Atmos");
    name("eac3", null, "Dolby Digital+");
    name("dts", "DTS-HD MA", "DTS-HD MA");
    name("dts", "DTS-HD MA + DTS:X", "DTS:X");
    name("dts", "DTS", "DTS");
    name("aac", "LC", "AAC");

    check("passthrough off", PlayerOverlay.spdifCodecs(new java.util.Properties()).isEmpty());
    java.util.Properties on = new java.util.Properties();
    on.setProperty("player.passthrough", "true");
    check("passthrough default", PlayerOverlay.spdifCodecs(on).equals("ac3,dts"));
    on.setProperty("player.passthrough.codecs", "truehd,eac3,bogus");
    check("passthrough chosen", PlayerOverlay.spdifCodecs(on).equals("eac3,truehd"));

    if (failures > 0) System.exit(1);
    System.out.println("TvAudioTest passed");
  }

  private static TvServer.Probe flac(int rate) {
    return TvServer.parseProbe("Input #0, flac, from 'a':\n  Stream #0:0: Audio: flac, " + rate + " Hz, stereo, s32 (24 bit)\n");
  }

  private static void pick(TvServer.Probe p, Set<String> ok, String language, int track, boolean copy) {
    TvServer.AudioChoice c = TvServer.chooseAudio(p, ok, language);
    check(ok + " " + language + " -> " + c, c.track().index() == track && c.copy() == copy);
  }

  private static void name(String codec, String profile, String expected) {
    check(codec + " " + profile, expected.equals(MpvTracks.codecName(codec, profile)));
  }

  private static void check(String what, boolean ok) {
    if (!ok) {
      failures++;
      System.out.println("FAIL " + what);
    }
  }
}
