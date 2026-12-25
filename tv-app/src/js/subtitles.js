/*
 * CosmiStream TV - subtitle helpers: SubRip (.srt) to WebVTT, loaded as blob: tracks.
 * GPL-3.0-or-later.
 */
(function () {
  /** Converts SubRip text to WebVTT (WebVTT input is returned as is). */
  function srtToVtt(text) {
    var s = String(text || '').replace(/^﻿/, '').replace(/\r\n?/g, '\n');
    if (/^WEBVTT/.test(s)) return s;
    // 00:01:02,345 --> 00:01:04,000  ->  00:01:02.345 --> 00:01:04.000 (also tolerates 1-digit hours)
    s = s.replace(/(\d{1,2}:\d{2}:\d{2}),(\d{1,3})/g, '$1.$2');
    // Drop SubRip-only position hints like {\an8}.
    s = s.replace(/\{\\[^}]*\}/g, '');
    return 'WEBVTT\n\n' + s.trim() + '\n';
  }

  /**
   * Fetches a subtitle file and returns a blob: URL with WebVTT, so the <track> needs no CORS headers
   * on the subtitle host. Rejects when the file can't be fetched.
   */
  async function vttBlobUrl(url) {
    var text = await CS.fetchText(url, 20000);
    var blob = new Blob([srtToVtt(text)], { type: 'text/vtt' });
    return URL.createObjectURL(blob);
  }

  CS.subtitles = { srtToVtt: srtToVtt, vttBlobUrl: vttBlobUrl };
})();
