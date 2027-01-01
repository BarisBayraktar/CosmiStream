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
    serverPin: '',          // PIN saved by versions before 0.7.3; used once to pair, then cleared
    serverKey: '',          // this TV's key with the PC, from pairing (base64)
    deviceId: '',           // this TV's random id for pairing
    lastServerHost: '',     // host of the last server that answered /api/info
    theme: 'cosmic-gold',   // theme palette id (see backdrops.js)
    loginBg: 'astrolabe',   // profile screen background id (see backdrops.js)
    liveCountry: '',        // Live TV country code ("TR"); '' = from the TV's language
    subSize: 'Normal',      // subtitle appearance: the values subtitles.js knows
    subColor: 'White',
    subBackground: 'Outline',
    subPosition: 'Bottom',
    subBold: false,
    autoNext: true          // the next episode starts by itself when one ends
  };

  function profileList() {
    var list = read('profiles', null);
    if (!Array.isArray(list) || !list.length) {
      list = ['Default'];
      write('profiles', list);
    }
    return list;
  }

  function activeProfileName() {
    var list = profileList();
    var active = read('activeProfile', list[0]);
    if (list.indexOf(active) < 0) active = list[0];
    return active;
  }

  function progressKeyFor(name) {
    var list = profileList();
    // First profile keeps the legacy 'progress' key so existing Continue watching history stays intact.
    if (!name || name === list[0]) return 'progress';
    return progressKeyOf(name);
  }

  /** Exact for every name: "Çağ" and "Şağ" once shared "progress._a_". Plain names keep the key they had. */
  function progressKeyOf(name) { return 'progress.' + encodeURIComponent(String(name).toLowerCase()); }

  /** Moves histories from the shared keys; profiles that shared one each keep a copy, so nothing is lost. */
  function splitSharedProgress() {
    if (read('progressKeys', 0) >= 2) return;
    var names = profileList().slice(1), old = {}, keep = {};
    names.forEach(function (n) {
      var was = 'progress.' + String(n).toLowerCase().replace(/[^a-z0-9._-]+/g, '_'), now = progressKeyOf(n);
      keep[now] = true;
      if (was === now) return;
      old[was] = true;
      var history = read(was, null);
      if (history && !read(now, null)) write(now, history);
    });
    Object.keys(old).forEach(function (k) { if (!keep[k]) remove(k); });
    write('progressKeys', 2);
  }

  /** Profile name -> theme. Profiles from before themes were per profile start with the shared one. */
  function themes() {
    var m = read('themes', null), list = profileList();
    if (!m || typeof m !== 'object') m = {};
    var missing = list.filter(function (n) { return !Object.prototype.hasOwnProperty.call(m, n); });
    if (missing.length) {
      var shared = read('settings', {}).theme || DEFAULT_SETTINGS.theme;
      missing.forEach(function (n) { m[n] = shared; });
      write('themes', m);
    }
    return m;
  }

  function moveTheme(oldName, newName) {
    var m = read('themes', {}) || {};
    if (!Object.prototype.hasOwnProperty.call(m, oldName)) return;
    if (newName) m[newName] = m[oldName];
    if (newName !== oldName) delete m[oldName];
    write('themes', m);
  }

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
      out.theme = themes()[activeProfileName()] || out.theme; // each profile has its own
      return out;
    },

    setSetting: function (key, value) {
      if (key === 'theme') {
        var own = themes();
        own[activeProfileName()] = value;
        write('themes', own);
      }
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

    // ---- Library (saved titles, per profile) ---------------------------------------------------------------

    library: function () {
      var l = read('library.' + activeProfileName(), []);
      return Array.isArray(l) ? l : [];
    },
    inLibrary: function (id) { return CS.store.library().some(function (m) { return m.id === id; }); },
    /** Adds or removes [meta] ({id, type, name, poster, background}); returns true when it is now saved. */
    toggleLibrary: function (meta) {
      var l = CS.store.library();
      var on = !l.some(function (m) { return m.id === meta.id; });
      l = l.filter(function (m) { return m.id !== meta.id; });
      if (on) l.unshift({ id: meta.id, imdb_id: meta.id, type: meta.type, name: meta.name || '', poster: meta.poster || '',
        background: meta.background || '', releaseInfo: meta.releaseInfo || '', imdbRating: meta.imdbRating || '' });
      write('library.' + activeProfileName(), l.slice(0, 300));
      return on;
    },

    // ---- local profiles -------------------------------------------------------------------------------------

    /** The profile's built-in avatar id (avatars.js), or '' for its letter. */
    profileAvatar: function (name) {
      var m = read('avatars', {});
      return (m && typeof m === 'object' && m[name]) || '';
    },
    setProfileAvatar: function (name, id) {
      var m = read('avatars', {});
      if (!m || typeof m !== 'object') m = {};
      if (id) m[name] = id; else delete m[name];
      write('avatars', m);
    },

    profiles: profileList,

    activeProfile: activeProfileName,

    setActiveProfile: function (name) {
      var list = profileList();
      if (list.indexOf(name) >= 0) write('activeProfile', name);
      CS.backdrops.applyTheme(CS.store.settings().theme);
    },

    addProfile: function (raw) {
      var name = String(raw || '').trim();
      if (!name) return { ok: false, error: 'Please enter a name.' };
      if (name.length > 24) name = name.slice(0, 24);
      var list = profileList();
      var lower = name.toLowerCase();
      for (var i = 0; i < list.length; i++) {
        if (list[i].toLowerCase() === lower) return { ok: false, error: 'A profile with that name already exists.' };
      }
      list.push(name);
      write('profiles', list);
      return { ok: true, name: name };
    },

    renameProfile: function (oldName, rawNew) {
      var name = String(rawNew || '').trim();
      if (!name) return { ok: false, error: 'Please enter a name.' };
      if (name.length > 24) name = name.slice(0, 24);
      var list = profileList();
      var idx = list.indexOf(oldName);
      if (idx < 0) return { ok: false, error: 'Profile not found.' };
      var lower = name.toLowerCase();
      for (var i = 0; i < list.length; i++) {
        if (i !== idx && list[i].toLowerCase() === lower) return { ok: false, error: 'A profile with that name already exists.' };
      }
      var oldKey = progressKeyFor(oldName);
      var wasActive = activeProfileName() === oldName; // asked before the old name is gone from the list
      list[idx] = name;
      moveTheme(oldName, name);
      write('profiles', list);
      var newKey = progressKeyFor(name);
      if (oldKey !== newKey) {
        var moved = read(oldKey, null);
        if (moved) { write(newKey, moved); remove(oldKey); }
      }
      if (wasActive) write('activeProfile', name);
      // The avatar and the saved Library follow the new name.
      var av = CS.store.profileAvatar(oldName);
      CS.store.setProfileAvatar(oldName, '');
      if (av) CS.store.setProfileAvatar(name, av);
      var lib = read('library.' + oldName, null);
      if (lib) { write('library.' + name, lib); remove('library.' + oldName); }
      return { ok: true, name: name };
    },

    removeProfile: function (name) {
      var list = profileList();
      if (list.length <= 1) return false;
      var wasActive = activeProfileName() === name; // also when it is so only by default
      CS.store.setProfileAvatar(name, '');
      remove('library.' + name);
      var idx = list.indexOf(name);
      if (idx < 0) return false;
      moveTheme(name, '');
      var wasFirst = idx === 0;
      var removedKey = progressKeyFor(name);
      if (!wasFirst) remove(removedKey);
      list.splice(idx, 1);
      if (wasFirst) {
        // Promote new first profile's history into the primary 'progress' slot.
        var nextKey = progressKeyOf(list[0]);
        var nextProg = read(nextKey, null);
        if (nextProg) { write('progress', nextProg); remove(nextKey); }
        else remove('progress');
      }
      write('profiles', list);
      if (wasActive) CS.store.setActiveProfile(list[0]);
      return true;
    },

    // ---- resume positions / Continue watching --------------------------------------------------------------

    /**
     * Progress entries keyed by meta id:
     * {metaId, type, videoId, season, episode, name, episodeName, poster, background, t, d, updated, source, from}
     */
    progressAll: function () {
      var p = read(progressKeyFor(activeProfileName()), {});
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
      var key = progressKeyFor(activeProfileName());
      var all = CS.store.progressAll();
      entry.updated = Date.now();
      all[entry.metaId] = entry;
      // Keep the 60 most recent.
      var keys = Object.keys(all).sort(function (a, b) { return all[b].updated - all[a].updated; });
      keys.slice(60).forEach(function (k) { delete all[k]; });
      write(key, all);
    },

    removeProgress: function (metaId) {
      var key = progressKeyFor(activeProfileName());
      var all = CS.store.progressAll();
      delete all[metaId];
      write(key, all);
    },

    /** Unfinished entries, newest first. */
    continueWatching: function () {
      var all = CS.store.progressAll();
      return Object.keys(all).map(function (k) { return all[k]; })
        .filter(function (e) { return e && e.t > 5 && !(e.d > 0 && e.t / e.d > 0.92); })
        .sort(function (a, b) { return b.updated - a.updated; });
    }
  };

  splitSharedProgress();
})();
