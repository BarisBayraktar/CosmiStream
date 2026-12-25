/*
 * CosmiStream TV - platform detection and remote-control keys for Samsung Tizen, LG webOS and browsers.
 * GPL-3.0-or-later.
 */
(function () {
  var ua = navigator.userAgent || '';
  var isTizen = typeof window.tizen !== 'undefined' || /Tizen/i.test(ua);
  var isWebOS = typeof window.webOS !== 'undefined' || typeof window.PalmSystem !== 'undefined' || /Web0S|webOS/i.test(ua);

  /** Logical key names -> key codes. Tizen codes are refreshed from tvinputdevice when available. */
  var CODES = {
    LEFT: [37], UP: [38], RIGHT: [39], DOWN: [40],
    ENTER: [13],
    BACK: [10009, 461, 27, 8],      // Tizen Return, webOS Back, Escape, Backspace
    PLAY_PAUSE: [10252, 179],
    PLAY: [415, 250],
    PAUSE: [19],
    STOP: [413, 178],
    FAST_FORWARD: [417, 228],
    REWIND: [412, 227],
    NEXT: [10233, 176],
    PREVIOUS: [10232, 177],
    RED: [403], GREEN: [404], YELLOW: [405], BLUE: [406],
    CHANNEL_UP: [427, 33], CHANNEL_DOWN: [428, 34]  // also PageUp / PageDown
  };

  /** Tizen key names registered so media keys reach the app (others are reserved by the TV). */
  var TIZEN_KEYS = ['MediaPlayPause', 'MediaPlay', 'MediaPause', 'MediaStop', 'MediaFastForward', 'MediaRewind',
    'MediaTrackNext', 'MediaTrackPrevious', 'ColorF0Red', 'ColorF1Green', 'ColorF2Yellow', 'ColorF3Blue',
    'ChannelUp', 'ChannelDown'];
  var TIZEN_MAP = {
    MediaPlayPause: 'PLAY_PAUSE', MediaPlay: 'PLAY', MediaPause: 'PAUSE', MediaStop: 'STOP',
    MediaFastForward: 'FAST_FORWARD', MediaRewind: 'REWIND', MediaTrackNext: 'NEXT', MediaTrackPrevious: 'PREVIOUS',
    ColorF0Red: 'RED', ColorF1Green: 'GREEN', ColorF2Yellow: 'YELLOW', ColorF3Blue: 'BLUE',
    ChannelUp: 'CHANNEL_UP', ChannelDown: 'CHANNEL_DOWN'
  };

  function registerTizenKeys() {
    if (!window.tizen || !tizen.tvinputdevice) return;
    var supported = [];
    try { supported = tizen.tvinputdevice.getSupportedKeys().map(function (k) { return k.name; }); } catch (e) { /* old firmware */ }
    TIZEN_KEYS.forEach(function (name) {
      if (supported.length && supported.indexOf(name) < 0) return;
      try {
        tizen.tvinputdevice.registerKey(name);
        var key = tizen.tvinputdevice.getKey(name);
        var logical = TIZEN_MAP[name];
        if (key && logical && CODES[logical].indexOf(key.code) < 0) CODES[logical].unshift(key.code);
      } catch (e) {
        CS.log('registerKey failed', name, e && e.message);
      }
    });
  }

  /** Logical name for a keydown event, or null. Backspace is only Back outside text fields. */
  function keyName(e) {
    var code = e.keyCode || e.which;
    var names = Object.keys(CODES);
    for (var i = 0; i < names.length; i++) {
      if (CODES[names[i]].indexOf(code) >= 0) {
        if (names[i] === 'BACK' && code === 8 && isEditing(e.target)) return null;
        return names[i];
      }
    }
    if (e.key === 'MediaPlayPause') return 'PLAY_PAUSE';
    if (e.key === 'GoBack' || e.key === 'BrowserBack') return 'BACK';
    return null;
  }

  function isEditing(target) {
    return !!(target && target.tagName === 'INPUT' && !target.readOnly);
  }

  /** Leaves the app (called on Back at the root). */
  function exitApp() {
    try {
      if (isTizen && window.tizen && tizen.application) {
        tizen.application.getCurrentApplication().exit();
        return;
      }
    } catch (e) { /* fall through */ }
    try {
      if (window.webOS && typeof webOS.platformBack === 'function') { webOS.platformBack(); return; }
      if (window.PalmSystem && typeof PalmSystem.platformBack === 'function') { PalmSystem.platformBack(); return; }
    } catch (e) { /* fall through */ }
    window.close();
  }

  /** Keeps the screen saver away during playback where the platform lets us. */
  function setScreenSaver(on) {
    try {
      if (window.webapis && webapis.appcommon && webapis.appcommon.setScreenSaver) {
        webapis.appcommon.setScreenSaver(on ? webapis.appcommon.AppCommonScreenSaverState.SCREEN_SAVER_ON
          : webapis.appcommon.AppCommonScreenSaverState.SCREEN_SAVER_OFF);
      }
    } catch (e) { /* not available */ }
  }

  CS.platform = {
    name: isTizen ? 'tizen' : isWebOS ? 'webos' : 'browser',
    isTizen: isTizen,
    isWebOS: isWebOS,
    isTV: isTizen || isWebOS,
    init: registerTizenKeys,
    keyName: keyName,
    isEditing: isEditing,
    exitApp: exitApp,
    setScreenSaver: setScreenSaver
  };
})();
