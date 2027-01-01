/*
 * CosmiStream TV - subtitle helpers: SubRip (.srt) to WebVTT, loaded as blob: tracks.
 * GPL-3.0-or-later.
 */
(function () {
  var MESSAGE_ONLY = 'not subtitles';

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
  async function vttBlobUrl(url, skipMessages) {
    var text = await CS.fetchText(url, 20000);
    // Some add-ons answer "nothing found" with a subtitle of a line or two that says so: not loaded on its own.
    if (skipMessages && (text.match(/-->/g) || []).length <= 4) throw new Error(MESSAGE_ONLY);
    var blob = new Blob([srtToVtt(text)], { type: 'text/vtt' });
    return URL.createObjectURL(blob);
  }

  // ---- appearance (Settings → Playback → Subtitle appearance), as in the desktop and Android apps --------------
  var SIZES = { 'Small': 0.8, 'Normal': 1, 'Large': 1.25, 'Extra large': 1.55 };
  var COLORS = { 'White': '#FFFFFF', 'Yellow': '#FFE14D', 'Cyan': '#7FE8FF', 'Green': '#8CFF8C' };

  function style() {
    var s = CS.store.settings();
    return {
      size: SIZES[s.subSize] ? s.subSize : 'Normal',
      color: COLORS[s.subColor] ? s.subColor : 'White',
      background: s.subBackground === 'Shadow box' ? 'Shadow box' : 'Outline',
      position: s.subPosition === 'Raised' ? 'Raised' : 'Bottom',
      bold: !!s.subBold
    };
  }

  /** The CSS of the chosen look: an outline (text shadows all round) or a dark box, colour, size and weight. */
  function cueCss(st) {
    var outline = '0 0 0.12em #000, 0.06em 0.06em 0.08em #000, -0.06em -0.06em 0.08em #000, 0.06em -0.06em 0.08em #000, ' +
      '-0.06em 0.06em 0.08em #000, 0.1em 0.1em 0.2em rgba(0, 0, 0, 0.6)';
    return 'font-size: ' + (1.7 * SIZES[st.size]).toFixed(2) + 'rem; line-height: 1.3; color: ' + COLORS[st.color] + '; ' +
      'font-weight: ' + (st.bold ? 'bold' : 'normal') + '; ' +
      (st.background === 'Shadow box' ? 'background: rgba(0, 0, 0, 0.63); text-shadow: none;'
        : 'background: transparent; text-shadow: ' + outline + ';');
  }

  /** Applies the chosen look to the player's subtitles (a stylesheet for ::cue). */
  function applyStyle() {
    var tag = document.getElementById('cs-cue-style');
    if (!tag) {
      tag = document.createElement('style');
      tag.id = 'cs-cue-style';
      document.head.appendChild(tag);
    }
    tag.textContent = '.player-video::cue { ' + cueCss(style()) + ' }';
  }

  /** How much of the video's height the player controls cover at the bottom (0 when hidden). */
  var lift = 0;
  var placed = [];

  /**
   * Where a track's cues sit: "Raised" a few lines up (above burned-in text); while the controls show, just above
   * them (as a share of the picture's height), back down when they hide.
   */
  function placeCues(track) {
    var raised = style().position === 'Raised';
    var cues = track.cues;
    if (!cues) return;
    for (var i = 0; i < cues.length; i++) {
      try {
        if (lift > 0) {
          cues[i].snapToLines = false;
          cues[i].lineAlign = 'end';
          cues[i].line = Math.max(10, Math.round(100 - lift * 100 - (raised ? 8 : 2)));
        } else {
          cues[i].snapToLines = true;
          cues[i].lineAlign = 'start';
          cues[i].line = raised ? -4 : 'auto';
        }
      } catch (e) { /* a cue type without line */ }
    }
  }

  /** Tracks keep their place (Raised / above the controls) as their cues load. */
  function placeTrack(track) {
    if (!track || track.csPlaced) return;
    track.csPlaced = true;
    placed.push(track);
    if (placed.length > 8) placed = placed.slice(-8); // earlier videos' tracks

    track.addEventListener('cuechange', function () { placeCues(track); });
    placeCues(track);
  }

  /** The controls now cover [fraction] of the picture's height at the bottom (0: hidden): move the cues. */
  function setLift(fraction) {
    var f = Math.max(0, Math.min(0.45, fraction || 0));
    if (Math.abs(f - lift) < 0.005) return;
    lift = f;
    for (var i = 0; i < placed.length; i++) placeCues(placed[i]);
  }

  /** A 16:9 film frame with a two-line sample subtitle in the chosen look; update() redraws it. */
  function preview() {
    var box = document.createElement('div');
    box.className = 'sub-preview';
    var text = document.createElement('div');
    text.className = 'sub-preview-text';
    ['The night is darkest', 'just before the dawn.'].forEach(function (l) {
      var line = document.createElement('div');
      var span = document.createElement('span');
      span.textContent = l;
      line.appendChild(span);
      text.appendChild(line);
    });
    box.appendChild(text);
    function update() {
      var st = style();
      text.style.bottom = st.position === 'Raised' ? '10%' : '3%';
      // The preview is a small copy of the screen: the text shrinks with it.
      var ratio = box.offsetWidth && window.innerWidth ? box.offsetWidth / window.innerWidth : 0.36;
      Array.prototype.forEach.call(text.querySelectorAll('span'), function (s) {
        s.style.cssText = cueCss(st);
        s.style.fontSize = (1.7 * SIZES[st.size] * ratio * 2.2).toFixed(3) + 'rem';
      });
    }
    update();
    setTimeout(update, 0); // once laid out, with its real width
    return { el: box, update: update };
  }

  CS.subtitles = {
    MESSAGE_ONLY: MESSAGE_ONLY, srtToVtt: srtToVtt, vttBlobUrl: vttBlobUrl,
    SIZES: Object.keys(SIZES), COLORS: Object.keys(COLORS), BACKGROUNDS: ['Outline', 'Shadow box'], POSITIONS: ['Bottom', 'Raised'],
    style: style, applyStyle: applyStyle, placeTrack: placeTrack, setLift: setLift, preview: preview
  };
})();
