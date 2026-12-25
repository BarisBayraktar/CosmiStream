/*
 * CosmiStream TV - persistent state in localStorage: settings, add-ons, resume positions.
 * GPL-3.0-or-later.
 */
(function () {
  var PREFIX = 'cosmistream.';

  function read(key, fallback) {
    try {
      var raw = window.localStorage.getItem(PREFIX + key);
      if (raw === null || raw === undefined) return fallback;
      return JSON.parse(raw);
    } catch (e) {
      return fallback;
    }
  }

  function write(key, value) {
    try {
      window.localStorage.setItem(PREFIX + key, JSON.stringify(value));
    } catch (e) {
      CS.log('localStorage write failed', key, e);
    }
  }

  function remove(key) {
    try { window.localStorage.removeItem(PREFIX + key); } catch (e) { /* ignore */ }
  }

  var DEFAULT_ADDONS = [
    'https://torrentio.strem.fun/manifest.json',
    'https://opensubtitles-v3.strem.io/manifest.json'
  ];

  var DEFAULT_SETTINGS = {
    uiLanguage: 'auto',     // 'auto' | 'en' | 'tr'
    audioLanguage: '',      // '' = each video's default, else a language name ("Turkish")
    subtitleLanguage: '',   // '' = off, else a language name
    server: '',             // "192.168.1.20:11475"
    serverPin: '',          // 6-digit PIN shown by the desktop app (Settings -> Streaming -> TV app)
    lastServerHost: ''      // host of the last server that answered /api/info
  };

  CS.store = {
    read: read,
    write: write,
    remove: remove,

    settings: function () {
      var s = read('settings', {});
      var out = {};
      Object.keys(DEFAULT_SETTINGS).forEach(function (k) {
        out[k] = Object.prototype.hasOwnProperty.call(s, k) ? s[k] : DEFAULT_SETTINGS[k];
      });
      return out;
    },

    setSetting: function (key, value) {
      var s = CS.store.settings();
      s[key] = value;
      write('settings', s);
    },

    /** [{url, manifest}] in the user's order. Defaults on first run. */
    addons: function () {
      var list = read('addons', null);
      if (!Array.isArray(list)) {
        list = DEFAULT_ADDONS.map(function (u) { return { url: u, manifest: null }; });
        write('addons', list);
      }
      return list;
    },

    saveAddons: function (list) { write('addons', list); },

    // ---- resume positions / Continue watching --------------------------------------------------------------

    /**
     * Progress entries keyed by meta id:
     * {metaId, type, videoId, season, episode, name, episodeName, poster, background, t, d, updated, source}
     */
    progressAll: function () {
      var p = read('progress', {});
      return p && typeof p === 'object' ? p : {};
    },

    progressFor: function (metaId) { return CS.store.progressAll()[metaId] || null; },

    /** Position saved for exactly this video (movie id or episode id), or null. */
    progressForVideo: function (videoId) {
      var all = CS.store.progressAll();
      var keys = Object.keys(all);
      for (var i = 0; i < keys.length; i++) if (all[keys[i]].videoId === videoId) return all[keys[i]];
      return null;
    },

    saveProgress: function (entry) {
      var all = CS.store.progressAll();
      entry.updated = Date.now();
      all[entry.metaId] = entry;
      // Keep the 60 most recent.
      var keys = Object.keys(all).sort(function (a, b) { return all[b].updated - all[a].updated; });
      keys.slice(60).forEach(function (k) { delete all[k]; });
      write('progress', all);
    },

    removeProgress: function (metaId) {
      var all = CS.store.progressAll();
      delete all[metaId];
      write('progress', all);
    },

    /** Unfinished entries, newest first. */
    continueWatching: function () {
      var all = CS.store.progressAll();
      return Object.keys(all).map(function (k) { return all[k]; })
        .filter(function (e) { return e && e.t > 5 && !(e.d > 0 && e.t / e.d > 0.92); })
        .sort(function (a, b) { return b.updated - a.updated; });
    }
  };
})();
