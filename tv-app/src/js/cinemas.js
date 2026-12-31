/*
 * CosmiStream TV - which films are in cinemas now, for the badge on posters (the same rule as the desktop's
 * InCinemas.java and Android's InCinemas.kt). Cinemeta only knows a film's date, which for many is the day it came to a
 * streaming service; Trakt's public list of releases says which kind each one was. It is asked only about films whose
 * date is near today, and its answers are kept for a few days.
 * GPL-3.0-or-later.
 */
(function () {
  var DAY = 86400000;
  var RUN_DAYS = 45;        // how long a film counts as in cinemas after it opened
  var ASK_BEFORE_DAYS = 75; // Cinemeta's date can be the streaming one, or before the film opens elsewhere
  var ASK_AHEAD_DAYS = 45;
  var REFRESH_DAYS = 3;
  var STORE = 'cosmistream.inCinemas';
  var TRAKT_CLIENT_ID = '29ptKY0HRLr8MqeK7j8JAIa1YKGjzVIvrUcIx-SnCmQ'; // CosmiStream's Trakt app; public by design

  // Filmed stage productions, by how their titles start ("^") or what they contain (Android: WebVideos.BRANDS).
  var STAGE = ['^national theatre live', '^nt live', '^met opera', '^the metropolitan opera', '^metropolitan opera',
    '^royal opera house', '^royal ballet', '^bolshoi ballet', '^opera de paris', '^paris opera', '^glyndebourne:',
    '^english national opera', 'from english national ballet', '^stratford festival:', "^shakespeare's globe",
    '^globe on screen', '^rsc live', '^royal shakespeare company', "^matthew bourne's", '^great performances',
    'live from lincoln center'];

  var known = null;    // id -> [day it opened or null, day it was asked]; days since 1970
  var waiting = {};    // id -> callbacks of the cards that wait for its answer
  var asked = {};      // asked in this run: a failure is asked again next run
  var queue = [], busy = 0;

  function today() { var d = new Date(); return Math.floor(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / DAY); }

  /** "2026-12-25T00:00:00.000Z" -> days since 1970, or null. */
  function day(s) {
    var m = /^(\d{4})-(\d{2})-(\d{2})/.exec(String(s || ''));
    return m ? Math.floor(Date.UTC(+m[1], +m[2] - 1, +m[3]) / DAY) : null;
  }

  function worthAsking(released, now) {
    return released !== null && released >= now - ASK_BEFORE_DAYS && released <= now + ASK_AHEAD_DAYS;
  }

  function running(opened, now) { return opened !== null && opened <= now && opened > now - RUN_DAYS; }

  /**
   * The day a film opened in cinemas: in country, else in the US, else where it was first. Null when it had no cinema
   * release, or could be streamed or bought before one.
   */
  function openedOn(releases, country) {
    var home = null, us = null, first = null, atHome = null;
    var earlier = function (a, b) { return a === null || b < a ? b : a; };
    (Array.isArray(releases) ? releases : []).forEach(function (r) {
      var d = r ? day(r.release_date) : null;
      if (d === null) return;
      if (r.release_type === 'theatrical' || r.release_type === 'limited') {
        var c = String(r.country || '').toLowerCase();
        first = earlier(first, d);
        if (c === 'us') us = earlier(us, d);
        if (c === country) home = earlier(home, d);
      } else if (r.release_type === 'digital' || r.release_type === 'physical' || r.release_type === 'tv') {
        atHome = earlier(atHome, d);
      } // else: premieres, at festivals
    });
    if (first === null || (atHome !== null && first >= atHome)) return null;
    return home !== null ? home : us !== null ? us : first;
  }

  function country() {
    var m = /[-_]([A-Za-z]{2})$/.exec(navigator.language || '');
    return m ? m[1].toLowerCase() : '';
  }

  function load() {
    if (known) return;
    known = {};
    try {
      var saved = JSON.parse(window.localStorage.getItem(STORE) || '{}'), old = today() - ASK_BEFORE_DAYS - ASK_AHEAD_DAYS;
      Object.keys(saved).forEach(function (id) {
        if (Array.isArray(saved[id]) && saved[id][1] > old) known[id] = saved[id];
      });
    } catch (e) { /* asked again */ }
  }

  function save() {
    try { window.localStorage.setItem(STORE, JSON.stringify(known)); } catch (e) { /* asked again next run */ }
  }

  async function ask(id) {
    try {
      var res = await CS.withTimeout(fetch('https://api.trakt.tv/movies/' + id + '/releases/', {
        headers: { 'trakt-api-version': '2', 'trakt-api-key': TRAKT_CLIENT_ID }
      }), 20000, 'Trakt');
      if (res.status !== 404 && !res.ok) throw new Error('HTTP ' + res.status);
      var list = res.status === 404 ? [] : await CS.withTimeout(res.json(), 20000, 'Trakt');
      known[id] = [openedOn(list, country()), today()];
    } catch (e) {
      CS.log('in cinemas', id, e.message);
    }
    var cards = waiting[id] || [];
    delete waiting[id];
    if (known[id] && running(known[id][0], today())) cards.forEach(function (f) { f(); });
  }

  function next() {
    while (busy < 2 && queue.length) {
      busy++;
      ask(queue.shift()).then(function () {
        busy--;
        if (!queue.length) save();
        next();
      });
    }
  }

  /** Runs onShowing, now or once it was looked up, if the film (a Cinemeta meta) is in cinemas. */
  function showing(meta, onShowing) {
    if (!meta || meta.type !== 'movie' || !/^tt\d+$/.test(meta.id || '')) return;
    var now = today();
    if (!worthAsking(day(meta.released), now)) return;
    load();
    var id = meta.id, e = known[id];
    if (e && running(e[0], now)) onShowing();
    else if (!e || now - e[1] > REFRESH_DAYS) { if (!asked[id] || waiting[id]) (waiting[id] = waiting[id] || []).push(onShowing); }
    if ((!e || now - e[1] > REFRESH_DAYS) && !asked[id]) {
      asked[id] = true;
      queue.push(id);
      next();
    }
  }

  /** True for a filmed stage production: it is in a theater, not a cinema's film. */
  function onStage(title) {
    var t = String(title || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/\u2019/g, "'")
      .replace(/\s+/g, ' ').trim();
    return STAGE.some(function (k) { return k[0] === '^' ? t.indexOf(k.slice(1)) === 0 : t.indexOf(k) >= 0; });
  }

  CS.cinemas = { showing: showing, onStage: onStage, openedOn: openedOn, worthAsking: worthAsking, running: running, day: day };
})();
