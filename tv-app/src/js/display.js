/*
 * CosmiStream TV - what this TV's screen can show (HDR, Dolby Vision).
 *
 * On Samsung Tizen and LG webOS the <video> element is the TV's own media player: hardware decoding straight to the
 * video plane, where the TV's picture processor (upscaling, motion, contrast) and its native HDR / frame-rate
 * handling work on it. There is nothing to switch on; what the app can do is give that player the right stream:
 * the HDR variant of an HLS stream on an HDR TV, and no Dolby Vision-only file on a TV that can't decode Dolby
 * Vision (every Samsung: those play with purple / green colours).
 *
 * hdr / dolbyVision: true, false, or null when this TV doesn't say.
 * GPL-3.0-or-later.
 */
(function () {
  var probe = null;

  function canPlay(type) {
    try {
      if (!probe) probe = document.createElement('video');
      if (probe.canPlayType(type)) return true;
      return !!(window.MediaSource && MediaSource.isTypeSupported && MediaSource.isTypeSupported(type));
    } catch (e) { return false; }
  }

  function media(q) {
    try { return !!(window.matchMedia && window.matchMedia(q).matches); } catch (e) { return false; }
  }

  function detectHdr() {
    // Samsung: webapis.avinfo (Tizen 3.0+, loaded by the Tizen package's webapis.js).
    try {
      if (window.webapis && webapis.avinfo && typeof webapis.avinfo.isHdrTvSupport === 'function') {
        return !!webapis.avinfo.isHdrTvSupport();
      }
    } catch (e) { /* not available */ }
    // Newer webOS / Tizen web engines: the HDR media queries.
    if (media('(video-dynamic-range: high)') || media('(dynamic-range: high)')) return true;
    return null;
  }

  function detectDolbyVision() {
    // Samsung TVs have no Dolby Vision decoder (they use HDR10+).
    if (CS.platform.isTizen) return false;
    var dv = canPlay('video/mp4; codecs="dvh1.05.06"') || canPlay('video/mp4; codecs="dvhe.05.06"') ||
      canPlay('video/mp4; codecs="dvh1.08.06"');
    if (dv) return true;
    return CS.platform.isWebOS ? null : false;
  }

  var cache = null;

  function caps() {
    if (cache) return cache;
    var hdr = detectHdr();
    var dv = detectDolbyVision();
    // A TV that decodes Dolby Vision has an HDR panel.
    if (dv === true && hdr === null) hdr = true;
    cache = { hdr: hdr, dolbyVision: dv, hdr10plus: CS.platform.isTizen ? hdr : null };
    CS.log('display', JSON.stringify(cache));
    return cache;
  }

  var DV = /(?:^|[^a-z0-9])(dv|dovi|dolby[ ._-]?vision)(?![a-z0-9])/i;
  var HDR10P = /(?:^|[^a-z0-9])(hdr10\+|hdr10[ ._-]?plus)(?![a-z0-9])/i;
  var HDR = /(?:^|[^a-z0-9])(hdr|hdr10|hlg|pq10|bt\.?2020)(?![a-z0-9])/i;

  var NOT_HDR = /(?:^|[^a-z0-9])(sdr|hdr2sdr|[xh][ .]?264|avc|8[ ._-]?bits?)(?![a-z0-9])/i;

  /** {dv, hdr10plus, hdr} as a stream's name / description says. */
  function ofText(text) {
    var t = String(text || '');
    var hdr10plus = HDR10P.test(t);
    return { dv: DV.test(t), hdr10plus: hdr10plus, hdr: hdr10plus || HDR.test(t) };
  }

  /**
   * A Dolby Vision file with no HDR10 / HDR10+ base named alongside (usually profile 5) on a TV that can't decode
   * Dolby Vision: it plays with wrong colours there.
   */
  function dvOnlyUnsupported(flags) {
    return !!(flags && flags.dv && !flags.hdr && caps().dolbyVision === false);
  }

  /**
   * The player's badge for a source named like this: 'dv', 'hdr10plus', 'hlg', 'hdr' or '' (SDR). A TV without Dolby
   * Vision shows the HDR10 / HDR10+ picture of a file that has both.
   */
  function kindOf(text) {
    var f = ofText(text);
    // Names that mention HDR for an SDR picture: "HDR to SDR", or 8-bit / H.264 video, which carries no HDR.
    if (!f.dv && NOT_HDR.test(String(text || ''))) return '';
    if (f.dv && !(f.hdr && caps().dolbyVision === false)) return 'dv';
    if (f.hdr10plus) return 'hdr10plus';
    if (/(?:^|[^a-z0-9])hlg(?![a-z0-9])/i.test(String(text || ''))) return 'hlg';
    return f.hdr ? 'hdr' : '';
  }

  var KIND_LABEL = { dv: 'Dolby Vision', hdr10plus: 'HDR10+', hdr10: 'HDR10', hlg: 'HLG', hdr: 'HDR' };

  /** Draws the badge for a kind into its element; dim when this TV's screen has no HDR. */
  function drawBadge(node, kind) {
    var label = KIND_LABEL[kind] || '';
    node.className = 'hdr-badge' + (kind === 'dv' ? ' dv' : '') + (label ? '' : ' off') + (caps().hdr === false ? ' dim' : '');
    node.setAttribute('aria-label', label);
    node.textContent = '';
    if (kind === 'dv') {
      ['l', 'r'].forEach(function (side) {
        var d = document.createElement('span');
        d.className = 'dd ' + side;
        node.appendChild(d);
      });
      node.appendChild(document.createTextNode('VISION'));
    } else {
      node.textContent = label;
    }
  }

  CS.display = { caps: caps, ofText: ofText, dvOnlyUnsupported: dvOnlyUnsupported, kindOf: kindOf, drawBadge: drawBadge };
})();
