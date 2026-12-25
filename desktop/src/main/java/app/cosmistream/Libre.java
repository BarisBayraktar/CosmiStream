package app.cosmistream;

/**
 * CosmiStream Libre: the edition for FSF-endorsed free distributions (GNU Guix, Trisquel, Parabola, PureOS…), following
 * the GNU Free System Distribution Guidelines. On top of the app already being free software (GPL-3.0-or-later), it
 * never steers users to nonfree software:
 * <ul>
 *   <li>no CloudStream plugin repositories and no Kodi add-on repositories / zips (third-party code of unknown or
 *       nonfree licence that would be downloaded and run);</li>
 *   <li>no UMedia (not free software) and no NVIDIA RTX VSR promotion (needs NVIDIA's nonfree driver);</li>
 *   <li>the Cloudflare check uses only Chromium / ungoogled-chromium, never Chrome, Edge or Vivaldi;</li>
 *   <li>no self-updater and no yt-dlp binary download: the distribution builds and updates everything from source.</li>
 * </ul>
 * Network services (Stremio add-ons, trackers, Jellyfin, OpenSubtitles…) are not software you run, so they stay.
 * Enabled with {@code -Dcosmistream.libre=true} (set by the Guix package's launcher) or {@code COSMISTREAM_LIBRE=1}.
 */
final class Libre {
  private Libre() {}

  static final boolean ENABLED = Boolean.getBoolean("cosmistream.libre")
      || "1".equals(System.getenv("COSMISTREAM_LIBRE"));

  /** The message for features the libre edition leaves out. */
  static String unavailable(String what) {
    return what + " aren't part of CosmiStream Libre: it would install third-party code whose licence isn't known to be "
        + "free (GNU Free System Distribution Guidelines).";
  }
}
