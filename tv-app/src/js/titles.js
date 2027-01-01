/*
 * CosmiStream TV - titles, episode names and dates as shown on screen, in the app's language: "Arka Sokaklar" for
 * Cinemeta's "Back Streets". As LocalTitles in the desktop and Android apps: names from Wikidata, by IMDb id, only for
 * display (source searches and saved records keep Cinemeta's).
 * GPL-3.0-or-later.
 */
(function () {
  var BATCH = 80, MAX_STORED = 3000, RETRY_MS = 60000;
  var GENERIC = /^Episode #?\d+(\.\d+)?$/i;

  var lang = null;     // the language the tables below are for
  var local = {};      // id -> title, '' when Wikidata has none (that only until the app restarts)
  var english = {};    // id + '|' + original title -> English title
  var waiting = {};    // id -> [{name, show}]
  var timer = null, busy = false, retryAt = 0;

  function use() {
    var now = CS.i18n.current();
    if (now === lang) return;
    lang = now;
    local = {};
    waiting = {};
    var saved = lang === 'en' ? null : CS.store.read('titles.' + lang, null);
    if (saved && typeof saved === 'object') Object.keys(saved).forEach(function (id) { local[id] = String(saved[id]); });
  }

  function save() {
    var out = {};
    Object.keys(local).filter(function (id) { return local[id]; }).slice(-MAX_STORED).forEach(function (id) { out[id] = local[id]; });
    CS.store.write('titles.' + lang, out);
  }

  function englishKey(id, original) { return id + '|' + String(original || '').trim().toLowerCase(); }

  /** "Attack on Titan (TV serisi)" -> "Attack on Titan": the note tells articles apart, it isn't in the title. */
  function withoutNote(label) { var l = label.trim(); return l.replace(/\s*\([^()]*\)$/, '') || l; }

  /** The title known for id, else the English one if name is a foreign original, else name. */
  function best(id, name) { return local[id] || english[englishKey(id, name)] || name || ''; }

  function query(ids, l) {
    return 'SELECT ?i ?l ?o ?e WHERE { VALUES ?i { "' + ids.join('" "') + '" } ?item wdt:P345 ?i . ' +
      'OPTIONAL { ?item rdfs:label ?l . FILTER(LANG(?l) = "' + l + '") } ' +
      'OPTIONAL { ?item wdt:P1476 ?o ; rdfs:label ?e . FILTER(LANG(?e) = "en" && ' +
      'LANG(?o) NOT IN ("en", "mul", "zxx") && LCASE(STR(?o)) != LCASE(STR(?e))) } }';
  }

  /** Takes the rows of an answer for ids. */
  function take(ids, rows) {
    ids.forEach(function (id) { if (!local[id]) local[id] = ''; }); // one from keep() stays
    rows.forEach(function (r) {
      var v = function (k) { return r[k] && r[k].value ? String(r[k].value) : ''; };
      if (v('l') && !local[v('i')]) local[v('i')] = withoutNote(v('l'));
      if (v('o') && v('e')) english[englishKey(v('i'), v('o'))] = withoutNote(v('e'));
    });
  }

  function schedule(ms) {
    if (timer || busy) return;
    timer = setTimeout(function () { timer = null; drain(); }, ms);
  }

  async function drain() {
    use();
    var ids = Object.keys(waiting).slice(0, BATCH), asked = lang;
    if (!ids.length) return;
    busy = true;
    var failed = false;
    try {
      var body = await CS.fetchJson('https://query.wikidata.org/sparql?format=json&query=' + encodeURIComponent(query(ids, asked)), 15000);
      if (lang === asked && CS.i18n.current() === asked) {
        take(ids, body.results.bindings);
        save();
        ids.forEach(function (id) {
          var cards = waiting[id] || [];
          delete waiting[id];
          cards.forEach(function (c) { var t = best(id, c.name); if (t !== c.name) c.show(t); });
        });
      }
    } catch (e) {
      failed = true;
      waiting = {}; // the next screen that shows these titles asks again
      retryAt = Date.now() + RETRY_MS;
      CS.log('titles', e.message);
    }
    busy = false;
    if (!failed && Object.keys(waiting).length) schedule(0);
  }

  CS.titles = {
    /** Calls show with the title to show for an IMDb id, now and again if a localized one arrives later. */
    show: function (id, name, show) {
      use();
      name = name || '';
      show(best(id, name));
      if (lang === 'en' || !/^tt\d+$/.test(id || '') || local[id] !== undefined || Date.now() < retryAt) return;
      (waiting[id] = waiting[id] || []).push({ name: name, show: show });
      schedule(120);
    },

    /** A title found elsewhere (TVmaze), for one Wikidata has none for. */
    keep: function (id, title) {
      use();
      if (lang === 'en' || local[id] || !title) return;
      local[id] = title;
      save();
    },

    /** True for a placeholder instead of an episode's own name: none, "Episode 3" or IMDb's "Episode #1.3". */
    generic: function (name) { return !String(name || '').trim() || GENERIC.test(String(name).trim()); },

    /** An episode's own name, else "Episode 3" in the app's language. */
    episode: function (n, name) { return CS.titles.generic(name) ? (CS.has(n) ? CS.t('Episode {n}', { n: n }) : '') : name; },

    /** "31 Tem 2006". */
    date: function (released) {
      var d = new Date(released);
      return isNaN(d.getTime()) ? '' : d.toLocaleDateString(CS.i18n.current(), { day: 'numeric', month: 'short', year: 'numeric' });
    }
  };
})();
