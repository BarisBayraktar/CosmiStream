/*
 * CosmiStream TV - data sources: Cinemeta catalogs and metadata, Stremio add-ons (streams, subtitles) and the
 * CosmiStream desktop app on the LAN (sources, torrents, plugins).
 * GPL-3.0-or-later.
 */
(function () {
  var CINEMETA = 'https://v3-cinemeta.strem.io';
  var SERVER_PORT = 11475;

  // ---- Cinemeta ---------------------------------------------------------------------------------------------

  // A small LRU with a time-to-live: the app runs for days on a TV with little memory.
  var CACHE_MAX = 40, MINUTE = 60000;
  var cache = new Map(); // key -> {p, until}, least recently used first
  function cached(key, ttl, loader) {
    var now = Date.now(), hit = cache.get(key);
    cache.delete(key);
    if (hit && hit.until > now) { cache.set(key, hit); return hit.p; }
    var entry = { p: null, until: now + ttl };
    cache.set(key, entry);
    cache.forEach(function (v, k) { if (v.until <= now || cache.size > CACHE_MAX) cache.delete(k); });
    entry.p = loader().catch(function (e) { if (cache.get(key) === entry) cache.delete(key); throw e; });
    return entry.p;
  }

  var cinemeta = {
    /** Catalog items; genre optional ("Documentary"); list "top" (default), "imdbRating" or "year". */
    catalog: function (type, genre, list) {
      var url = CINEMETA + '/catalog/' + type + '/' + (list || 'top') + (genre ? '/genre=' + encodeURIComponent(genre) : '') + '.json';
      return cached(url, 30 * MINUTE, function () {
        return CS.fetchJson(url).then(function (j) { return (j && j.metas) || []; });
      });
    },
    search: function (type, query) {
      var url = CINEMETA + '/catalog/' + type + '/top/search=' + encodeURIComponent(query) + '.json';
      return cached(url, 5 * MINUTE, function () {
        return CS.fetchJson(url).then(function (j) { return (j && j.metas) || []; });
      });
    },
    meta: function (type, id) {
      var url = CINEMETA + '/meta/' + type + '/' + encodeURIComponent(id) + '.json';
      return cached(url, 30 * MINUTE, function () { // a running series gets new episodes
        return CS.fetchJson(url).then(function (j) {
          if (!j || !j.meta) throw new Error('No metadata for ' + id);
          return j.meta;
        });
      });
    },
    /** The episode after this one, or null: the last one, or the next isn't out yet. Specials only follow specials. */
    next: function (id, season, episode) {
      var s = Number(season), e = Number(episode);
      return cinemeta.meta('series', id).then(function (m) {
        var after = (m.videos || []).map(function (v) {
          return { id: v.id, season: Number(v.season), episode: Number(v.episode || v.number), name: v.name || v.title || '', released: v.released };
        }).filter(function (v) {
          return v.id && (v.season === 0) === (s === 0) && (v.season > s || v.season === s && v.episode > e);
        }).sort(function (a, b) { return a.season - b.season || a.episode - b.episode; })[0];
        return after && !(new Date(after.released).getTime() > Date.now()) ? after : null;
      });
    }
  };

  // ---- Stremio add-ons --------------------------------------------------------------------------------------

  /** "stremio://host/manifest.json" or a bare host -> https URL ending in /manifest.json. */
  function normalizeAddonUrl(raw) {
    var u = String(raw || '').trim();
    if (!u) return '';
    u = u.replace(/^stremio:\/\//i, 'https://');
    if (!/^https?:\/\//i.test(u)) u = 'https://' + u;
    if (!/\/manifest\.json(\?.*)?$/i.test(u)) u = u.replace(/\/+$/, '') + '/manifest.json';
    return u;
  }

  function addonBase(url) { return url.replace(/\/manifest\.json(\?.*)?$/i, ''); }

  /** True when the manifest offers resource for this type and id. */
  function supports(manifest, resource, type, id) {
    if (!manifest || !Array.isArray(manifest.resources)) return false;
    var types = manifest.types || [];
    var prefixes = manifest.idPrefixes;
    var ok = manifest.resources.some(function (r) {
      if (typeof r === 'string') return r === resource;
      if (!r || r.name !== resource) return false;
      if (Array.isArray(r.types)) types = r.types;
      if (Array.isArray(r.idPrefixes)) prefixes = r.idPrefixes;
      return true;
    });
    if (!ok) return false;
    if (types.length && types.indexOf(type) < 0) return false;
    if (Array.isArray(prefixes) && prefixes.length && !prefixes.some(function (p) { return id.indexOf(p) === 0; })) return false;
    return true;
  }

  async function fetchManifest(url) {
    var m = await CS.fetchJson(url, 15000);
    if (!m || !m.id || !m.name) throw new Error('Not a Stremio add-on manifest');
    // Keep only what the app needs.
    return { id: m.id, name: m.name, version: m.version || '', description: m.description || '',
      resources: m.resources || [], types: m.types || [], idPrefixes: m.idPrefixes || null };
  }

  /** The user's add-ons with manifests (fetched and stored once). */
  async function installedAddons() {
    var loaded = {}, changed = false;
    await Promise.all(CS.store.addons().map(async function (a) {
      if (a.manifest) return;
      try { loaded[a.url] = await fetchManifest(a.url); } catch (e) { CS.log('manifest failed', a.url, e.message); }
    }));
    // Read again: add-ons may have been added or removed meanwhile.
    var list = CS.store.addons();
    list.forEach(function (a) { if (!a.manifest && loaded[a.url]) { a.manifest = loaded[a.url]; changed = true; } });
    if (changed) CS.store.saveAddons(list);
    return list.filter(function (a) { return a.manifest; });
  }

  async function addAddon(raw) {
    var url = normalizeAddonUrl(raw);
    if (!url) throw new Error(CS.t('Enter an add-on URL'));
    var installed = function (a) { return a.url === url; };
    if (CS.store.addons().some(installed)) throw new Error(CS.t('This add-on is already installed'));
    var manifest = await fetchManifest(url);
    var list = CS.store.addons();
    if (list.some(installed)) throw new Error(CS.t('This add-on is already installed'));
    list.push({ url: url, manifest: manifest });
    CS.store.saveAddons(list);
    return manifest;
  }

  function removeAddon(url) {
    CS.store.saveAddons(CS.store.addons().filter(function (a) { return a.url !== url; }));
  }

  /**
   * Streams of every add-on for a video. onBatch(addon, streams) is called as each add-on answers, so the
   * list fills progressively; resolves when all have answered or failed.
   */
  async function addonStreams(type, videoId, onBatch) {
    var addons = (await installedAddons()).filter(function (a) { return supports(a.manifest, 'stream', type, videoId); });
    await Promise.all(addons.map(async function (a) {
      try {
        var j = await CS.fetchJson(addonBase(a.url) + '/stream/' + type + '/' + videoId + '.json', 20000);
        onBatch(a, (j && Array.isArray(j.streams)) ? j.streams : []);
      } catch (e) {
        CS.log('streams failed', a.manifest.name, e.message);
        onBatch(a, [], e);
      }
    }));
    return addons.length;
  }

  /**
   * Subtitles of every add-on with the subtitles resource: [{lang, url, source}]. With the playing file's name
   * ([filename], may be empty) the add-ons can answer for that very release.
   */
  async function addonSubtitles(type, videoId, filename) {
    var addons = (await installedAddons()).filter(function (a) { return supports(a.manifest, 'subtitles', type, videoId); });
    var out = [];
    var extra = filename ? '/filename=' + encodeURIComponent(filename) : '';
    await Promise.all(addons.map(async function (a) {
      try {
        var j = await CS.fetchJson(addonBase(a.url) + '/subtitles/' + type + '/' + videoId + extra + '.json', 15000);
        ((j && j.subtitles) || []).forEach(function (s) {
          if (s && s.url) out.push({ lang: s.lang || '', url: s.url, source: a.manifest.name });
        });
      } catch (e) {
        CS.log('subtitles failed', a.manifest.name, e.message);
      }
    }));
    return out;
  }

  // ---- CosmiStream desktop on the LAN -----------------------------------------------------------------------

  var server = { base: '', info: null, connecting: null, listeners: [], pinListeners: [], needsPin: false, pin: '', pairing: null, epoch: '',
    attempt: 0, lastAttempt: 0 };
  var RETRY_AFTER = 20000; // serverReady() looks for an absent PC again this often at most

  /** "192.168.1.20" / "192.168.1.20:11475" / "http://pc:11475/" -> "http://192.168.1.20:11475". */
  function normalizeServer(raw) {
    var s = String(raw || '').trim().replace(/\/+$/, '');
    if (!s) return '';
    if (!/^https?:\/\//i.test(s)) s = 'http://' + s;
    var m = /^(https?:\/\/)([^\/:]+|\[[^\]]+\])(:\d+)?(\/.*)?$/i.exec(s);
    if (!m) return '';
    return m[1].toLowerCase() + m[2] + (m[3] || ':' + SERVER_PORT);
  }

  function hostOf(base) {
    var m = /^https?:\/\/([^\/:]+|\[[^\]]+\])/i.exec(base || '');
    return m ? m[1] : '';
  }

  function notify() { server.listeners.forEach(function (fn) { try { fn(server.info); } catch (e) { /* ignore */ } }); }

  async function probe(base) {
    var info = await CS.fetchJson(base + '/api/info', 4000);
    if (!info || info.app !== 'CosmiStream') throw new Error(CS.t('Not a CosmiStream server'));
    if (info.pairing !== 1) throw new Error(CS.t('Update CosmiStream on your PC: this TV app needs 0.7.3 or newer'));
    return info;
  }

  /** Connects to the given address (or the saved / last known one). Resolves to the info or null. */
  function connect(raw) {
    var settings = CS.store.settings();
    var tries = [];
    if (raw) tries.push(normalizeServer(raw));
    else {
      if (settings.server) tries.push(normalizeServer(settings.server));
      if (settings.lastServerHost) tries.push(normalizeServer(settings.lastServerHost + ':' + SERVER_PORT));
    }
    tries = tries.filter(function (t, i) { return t && tries.indexOf(t) === i; });
    if (!tries.length) return Promise.resolve(null);
    // A newer connect or disconnect() supersedes this attempt: it then changes nothing.
    var attempt = ++server.attempt;
    server.lastAttempt = Date.now();
    server.connecting = (async function () {
      var lastError = null;
      for (var i = 0; i < tries.length; i++) {
        try {
          var info = await probe(tries[i]);
          if (attempt !== server.attempt) return server.info;
          server.base = tries[i];
          server.info = info;
          server.epoch = info.epoch || '';
          CS.store.setSetting('lastServerHost', hostOf(tries[i]));
          if (raw) CS.store.setSetting('server', tries[i].replace(/^http:\/\//, ''));
          // A PIN from an app version that sent it with every request: pair with it once, then forget it.
          if (!server.pin && !paired()) server.pin = CS.store.settings().serverPin || '';
          CS.store.setSetting('serverPin', '');
          server.needsPin = !paired();
          if (server.pin) { try { await pair(); } catch (e) { if (!e.needsPin) throw e; } }
          if (attempt !== server.attempt) return server.info;
          notify();
          return info;
        } catch (e) {
          lastError = e;
        }
        if (attempt !== server.attempt) return server.info;
      }
      server.base = '';
      server.info = null;
      notify();
      if (raw) throw lastError || new Error(CS.t('Could not reach the server'));
      return null;
    })();
    var p = server.connecting;
    p.then(function () { if (server.connecting === p) server.connecting = null; },
      function () { if (server.connecting === p) server.connecting = null; });
    return p;
  }

  function disconnect() {
    server.attempt++;
    server.connecting = null;
    server.base = '';
    server.info = null;
    CS.store.setSetting('server', '');
    CS.store.setSetting('lastServerHost', '');
    CS.store.setSetting('serverPin', '');
    CS.store.setSetting('serverKey', '');
    server.pin = '';
    server.needsPin = false;
    notify();
  }

  /**
   * Waits for a running connection attempt, then reports whether a server is connected. Without one it looks for the
   * saved PC again (it may have been off when the app started).
   */
  async function serverReady() {
    if (!server.connecting && !server.info && Date.now() - server.lastAttempt >= RETRY_AFTER) connect();
    if (server.connecting) { try { await server.connecting; } catch (e) { /* not connected */ } }
    return !!server.info;
  }

  /** Error raised on HTTP 401: the PIN shown on the PC is missing or wrong. */
  function pinError(msg) {
    var e = new Error(msg || CS.t('Enter the PIN shown on your PC'));
    e.needsPin = true;
    return e;
  }

  // Pairing and messages: see crypto.js. The PIN is used once and never sent; the key it leads to stays on this TV.

  function paired() { return /^[A-Za-z0-9+\/]{43}=$/.test(CS.store.settings().serverKey || ''); }

  /** This TV's random id for the PC's list of paired TVs. */
  function deviceId() {
    var id = CS.store.settings().deviceId;
    if (!/^[0-9a-f]{32}$/.test(id || '')) {
      id = Array.prototype.map.call(CS.crypto.random(16), function (b) { return ('0' + b.toString(16)).slice(-2); }).join('');
      CS.store.setSetting('deviceId', id);
    }
    return id;
  }

  /** POST JSON as text/plain (no CORS preflight) -> {status, body}. */
  async function post(path, body, timeoutMs) {
    return CS.withTimeout(fetch(server.base + path, { method: 'POST', credentials: 'omit',
      headers: { 'Content-Type': 'text/plain' }, body: JSON.stringify(body) }).then(function (res) {
      return res.json().catch(function () { return null; }).then(function (j) { return { status: res.status, body: j || {} }; });
    }), timeoutMs || 15000, CS.t('CosmiStream'));
  }

  async function pairStep(body) {
    var r = await post('/api/pair', body);
    if (r.status !== 200) throw r.status === 401 ? pinError(r.body.error) : new Error(r.body.error || 'HTTP ' + r.status);
    return r.body;
  }

  /** Turns the PIN into this TV's key with the PC (CPace). One attempt per PIN entered. */
  function pair() {
    if (server.pairing) return server.pairing;
    var C = CS.crypto, pin = server.pin, device = deviceId();
    server.pin = '';
    server.pairing = (async function () {
      var id = C.utf8(device), pc = C.utf8('pc');
      var sa = C.random(16);
      var one = await pairStep({ step: 1, device: device, nonce: C.toBase64(sa) });
      var sid = C.cat(sa, C.fromBase64(one.nonce));
      var g = C.generator(C.utf8(pin), C.lvCat(C.utf8('CosmiStream TV pairing 1'), id), sid);
      var y = C.random(32), ya = C.x25519(y, g);
      var two = await pairStep({ step: 2, session: one.session, point: C.toBase64(ya) });
      var yb = C.fromBase64(two.point);
      var isk = C.sharedKey(sid, C.x25519(y, yb), ya, id, yb, pc);
      var three = await pairStep({ step: 3, session: one.session, proof: C.toBase64(C.hmac(isk, C.utf8('tv proof'))) });
      if (!C.equal(C.fromBase64(three.proof || ''), C.hmac(isk, C.utf8('pc proof')))) throw pinError();
      CS.store.setSetting('serverKey', C.toBase64(C.hmac(isk, C.utf8('key')).subarray(0, 32)));
      server.needsPin = false;
      notify();
    })();
    var done = function () { server.pairing = null; };
    server.pairing.then(done, done);
    return server.pairing;
  }

  function askForPin(message) {
    server.needsPin = true;
    notify();
    var err = pinError(message);
    server.pinListeners.forEach(function (fn) { try { fn(err); } catch (x) { /* ignore */ } });
    return err;
  }

  /** Asks the PC for an API path, sealed both ways; an unpaired TV gets a PIN error and {"error"} bodies become messages. */
  async function serverGet(pathAndQuery, timeoutMs) {
    if (!server.info) throw new Error(CS.t('Needs CosmiStream on your network'));
    if (server.pairing || server.pin) {
      try { await pair(); } catch (e) { throw e.needsPin ? askForPin(e.message) : e; }
    }
    if (!paired()) throw askForPin();
    var C = CS.crypto, key = C.fromBase64(CS.store.settings().serverKey), device = deviceId();
    for (var attempt = 0; ; attempt++) {
      var salt = C.random(24), about = C.utf8(device + ' ' + server.epoch);
      var r = await post('/api/x', { device: device, epoch: server.epoch, salt: C.toBase64(salt),
        data: C.toBase64(C.seal(key, 'request', salt, about, C.utf8(JSON.stringify({ path: pathAndQuery })))) }, timeoutMs);
      if (r.status === 409 && r.body.epoch && attempt < 2) { server.epoch = String(r.body.epoch); continue; } // the PC restarted
      // Not proof that the key is gone (anyone on the network could answer this): it stays until a new pairing.
      if (r.status === 401) throw askForPin(r.body.error);
      if (r.status !== 200) throw new Error(r.body.error || 'HTTP ' + r.status);
      var answerSalt = C.fromBase64(r.body.salt);
      var j = JSON.parse(C.text(C.open(key, 'answer', C.cat(salt, answerSalt), about, C.fromBase64(r.body.data))));
      if (j.status < 200 || j.status > 299) {
        var failure = new Error((j.body && j.body.error) || ('HTTP ' + j.status));
        failure.gone = !!(j.body && j.body.gone);
        throw failure;
      }
      server.needsPin = false;
      return j.body;
    }
  }

  /** Keeps a newly entered PIN for the pairing that the next request (or connect) does. */
  function setPin(pin) {
    server.pin = String(pin || '').replace(/\D/g, '');
    notify();
  }

  /**
   * Sources the desktop app finds. meta: {title, year} (CloudStream plugins search by name). The desktop may take
   * ~45 s while it asks every provider.
   */
  async function serverSources(type, id, season, episode, meta) {
    if (!(await serverReady())) return [];
    var q = 'type=' + encodeURIComponent(type) + '&id=' + encodeURIComponent(id);
    if (season !== undefined && season !== null) q += '&season=' + encodeURIComponent(season) + '&episode=' + encodeURIComponent(episode);
    if (meta && meta.title) q += '&title=' + encodeURIComponent(meta.title);
    if (meta && meta.year) q += '&year=' + encodeURIComponent(meta.year);
    var j = await serverGet('/api/sources?' + q, 75000);
    return (j && Array.isArray(j.sources)) ? j.sources : [];
  }

  function checkPlay(j) {
    if (!j || !j.url) throw new Error(CS.t('The server returned no stream'));
    // converted: the PC is converting the audio; its playlist grows until ffmpeg is done.
    return { url: j.url, mime: j.mime || '', subtitles: Array.isArray(j.subtitles) ? j.subtitles : [], converted: !!j.converted,
      stream: j.stream, // the PC's number for this stream (undefined from an older CosmiStream)
      select: j.select || null }; // {track, tracks, language}: the audio track to pick in the file
  }

  // A torrent's first play can take ~90 s (metadata and the first pieces).
  var PLAY_TIMEOUT = 150000;

  /**
   * Starting a stream on the PC can take minutes (a torrent finding peers): the PC answers {pending, status, job,
   * stream} and this asks again every 2 s with &job=, passing the status to onStatus, until the stream is ready (or 5
   * minutes pass). It stops asking once alive() is false or another start takes over. onStream gets the PC's stream
   * number as soon as it is known, for stop().
   */
  var starts = 0;
  var latest = {};  // path -> number of its newest start
  var pathOf = {};  // stream number -> path
  var left = {};    // path -> the stream stop() ended there
  // The PC (up to now) keeps a stopped job for a new request that comes within 10 s of its last "ask again".
  var OLD_JOB_WAIT = 10500;

  function pause(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }

  /** Ends stream number [stream] on the PC (it does nothing if another stream has taken over meanwhile). */
  function serverStop(stream) {
    if (stream === undefined || stream === null || !server.info) return;
    if (pathOf[stream]) left[pathOf[stream]] = stream;
    serverGet('/api/stop?stream=' + encodeURIComponent(stream), 5000)
      .catch(function () { /* an older CosmiStream has no stop; a gone PC has nothing to stop */ });
  }

  async function pollStart(path, startAt, onStatus, alive, onStream) {
    var until = Date.now() + 300000, mine = ++starts, job = '';
    var url = path + '&start=' + Math.floor(startAt || 0); // where playback resumes, for the PC's audio conversion
    latest[path] = mine;
    var old = left[path]; // a stream of this path that was stopped just before
    delete left[path];
    function dead() { return mine !== starts || (alive && !alive()); }
    function check() { if (dead()) throw new Error('cancelled'); }
    for (;;) {
      check();
      var j;
      try {
        // an older CosmiStream answers only when the stream is ready
        j = await serverGet(url + (job ? '&job=' + encodeURIComponent(job) : ''), PLAY_TIMEOUT);
      } catch (e) {
        check();
        // Asking after a job the PC no longer has: another start replaced this one (not "the source is gone").
        if (job && e.gone) { e.gone = false; throw e; }
        if (old === undefined || e.needsPin) throw e;
        old = undefined; // the stopped job's error: once it has expired, start afresh
        await pause(OLD_JOB_WAIT);
        continue;
      }
      if (old !== undefined && j && j.pending && j.stream === old) {
        old = undefined;
        await pause(OLD_JOB_WAIT);
        continue;
      }
      old = undefined;
      if (j && j.stream !== undefined) pathOf[j.stream] = path;
      if (dead()) {
        // Left before the PC said which stream this is: stop it, unless a newer start of the same thing shares it.
        if (j && latest[path] === mine) serverStop(j.stream);
        check();
      }
      if (j && j.stream !== undefined && onStream) onStream(j.stream);
      if (!j || !j.pending) return checkPlay(j);
      job = j.job || '';
      if (onStatus && j.status) { try { onStatus(j.status); } catch (e) { /* ignore */ } }
      if (Date.now() > until) throw new Error(CS.t('Starting the stream took too long') + (j.status ? ' (' + j.status + ')' : ''));
      await pause(2000);
    }
  }

  /**
   * The audio formats this player decodes, as ffmpeg names ("aac,ac3,eac3"): CosmiStream on the PC converts other
   * audio (DTS, TrueHD; EAC3 in a PC browser) instead of the video playing silently.
   */
  var audioCodecs = (function () {
    var out = ['aac', 'mp3'];
    try {
      var v = document.createElement('video');
      var test = { ac3: 'audio/mp4; codecs="ac-3"', eac3: 'audio/mp4; codecs="ec-3"', dts: 'audio/mp4; codecs="dtsc"',
        opus: 'audio/mp4; codecs="opus"', flac: 'audio/mp4; codecs="flac"', vorbis: 'audio/webm; codecs="vorbis"' };
      Object.keys(test).forEach(function (k) { if (v.canPlayType(test[k])) out.push(k); });
      // Some players only know FLAC in MP4 by its box name. (audio/flac alone would not mean FLAC inside a video.)
      if (out.indexOf('flac') < 0 && v.canPlayType('audio/mp4; codecs="fLaC"')) out.push('flac');
      // PCM only on a firm yes: the PC passes it on only inside WAV / MP4, which is what is asked here.
      if (v.canPlayType('audio/wav; codecs="1"') === 'probably' || v.canPlayType('audio/mp4; codecs="ipcm"') === 'probably') {
        out.push('pcm_s16le', 'pcm_s24le');
      }
    } catch (e) { /* keep the safe list */ }
    return out.join(',');
  })();

  /** Whether this player lists a video file's audio tracks so one can be picked (not every TV does). */
  function canSwitchAudio() {
    return !!(window.HTMLMediaElement && 'audioTracks' in window.HTMLMediaElement.prototype);
  }

  /**
   * What the PC needs to pick or convert the audio track: the formats decoded here, the preferred language and whether
   * tracks can be switched here. [repackage]: switching was tried and failed.
   */
  function audioQuery(repackage) {
    var language = CS.store.settings().audioLanguage;
    return 'audio=' + encodeURIComponent(audioCodecs) + (language ? '&alang=' + encodeURIComponent(language) : '') +
      '&switch=' + (canSwitchAudio() ? 1 : 0) + (repackage ? '&repackage=1' : '');
  }

  async function serverPlay(sourceId, onStatus, alive, startAt, onStream, repackage) {
    return pollStart('/api/play/' + encodeURIComponent(sourceId) + '?' + audioQuery(repackage),
      startAt, onStatus, alive, onStream);
  }

  /** Theater and the free documentary / cartoon sites, scraped by CosmiStream on the PC (/api/web/...). */
  function webQuery(kind, url, extra) {
    return 'kind=' + encodeURIComponent(kind) + (url ? '&url=' + encodeURIComponent(url) : '') + (extra || '');
  }
  var serverWeb = {
    sections: async function (kind) {
      var j = await serverGet('/api/web/sections?' + webQuery(kind), 60000);
      return (j && Array.isArray(j.sections)) ? j.sections : [];
    },
    list: async function (kind, url) {
      var j = await serverGet('/api/web/list?' + webQuery(kind, url), 90000);
      return { items: (j && Array.isArray(j.items)) ? j.items : [], next: (j && j.next) || '' };
    },
    search: async function (kind, q) {
      var j = await serverGet('/api/web/search?' + webQuery(kind, '', '&q=' + encodeURIComponent(q)), 60000);
      return { items: (j && Array.isArray(j.items)) ? j.items : [], next: '' };
    },
    play: async function (kind, url) {
      return checkPlay(await serverGet('/api/web/play?' + webQuery(kind, url), PLAY_TIMEOUT));
    }
  };

  /** A live channel through the PC's relay (CORS + rewritten playlists) for players without built-in HLS. */
  async function serverRelay(url) {
    return checkPlay(await serverGet('/api/relay?url=' + encodeURIComponent(url), 30000));
  }

  async function serverTorrent(infoHash, fileIdx, onStatus, alive, startAt, onStream, repackage) {
    var q = 'infoHash=' + encodeURIComponent(infoHash);
    if (fileIdx !== undefined && fileIdx !== null) q += '&fileIdx=' + encodeURIComponent(fileIdx);
    q += '&' + audioQuery(repackage);
    return pollStart('/api/torrent?' + q, startAt, onStatus, alive, onStream);
  }

  // ---- iptv-org: free, publicly listed live channels by country ------------------------------------------------

  var IPTV = 'https://iptv-org.github.io';

  /** #EXTINF lines -> [{name, group, logo, url}]; channels marked [Geo-blocked] / [Not 24/7] keep their label off. */
  function parseM3u(text) {
    var out = [], cur = null;
    text.split(/\r?\n/).forEach(function (line) {
      line = line.trim();
      if (line.indexOf('#EXTINF') === 0) {
        var attr = function (k) { var m = line.match(new RegExp(k + '="([^"]*)"')); return m ? m[1] : ''; };
        var name = line.substring(line.lastIndexOf(',') + 1).replace(/\s*\[[^\]]*\]/g, '').replace(/\s*\(\d{3,4}[pi]\)/g, '').trim();
        cur = { name: name || attr('tvg-name'), group: (attr('group-title') || '').split(';')[0], logo: attr('tvg-logo') };
      } else if (cur && /^https?:\/\//.test(line)) {
        cur.url = line;
        out.push(cur);
        cur = null;
      }
    });
    return out;
  }

  var iptv = {
    countries: function () {
      return cached(IPTV + '/api/countries.json', 24 * 60 * MINUTE, function () {
        return CS.fetchJson(IPTV + '/api/countries.json').then(function (list) {
          return (list || []).map(function (c) { return { code: c.code, name: c.name, flag: c.flag || '' }; })
            .sort(function (a, b) { return a.name.localeCompare(b.name); });
        });
      });
    },
    channels: function (code) {
      var url = IPTV + '/iptv/countries/' + String(code).toLowerCase() + '.m3u';
      return cached(url, 60 * MINUTE, function () { return CS.fetchText(url, 15000).then(parseM3u); });
    }
  };

  CS.api = {
    cinemeta: cinemeta,
    iptv: iptv,
    addons: {
      installed: installedAddons,
      add: addAddon,
      remove: removeAddon,
      normalize: normalizeAddonUrl,
      streams: addonStreams,
      subtitles: addonSubtitles,
      supports: supports
    },
    server: {
      connect: connect,
      disconnect: disconnect,
      ready: serverReady,
      info: function () { return server.info; },
      base: function () { return server.base; },
      isConnected: function () { return !!server.info; },
      isConnecting: function () { return !!server.connecting; },
      onChange: function (fn) { server.listeners.push(fn); },
      offChange: function (fn) { server.listeners = server.listeners.filter(function (f) { return f !== fn; }); },
      normalize: normalizeServer,
      sources: serverSources,
      play: serverPlay,
      torrent: serverTorrent,
      web: serverWeb,
      relay: serverRelay,
      stop: serverStop,
      /** The address of a calendar file with these series' episodes to come, made and served by the PC. */
      calendar: function (ids) {
        return serverGet('/api/calendar?ids=' + ids.join(','), 60000).then(function (j) {
          if (!j || !/^http:\/\//.test(j.url || '')) throw new Error(CS.t('Could not reach the server'));
          return j.url;
        });
      },
      setPin: setPin,
      /** True when this TV isn't paired with the PC, or the PC no longer knows it. */
      needsPin: function () { return !!server.info && (server.needsPin || !paired()); },
      onPinNeeded: function (fn) { server.pinListeners.push(fn); }
    }
  };
})();
