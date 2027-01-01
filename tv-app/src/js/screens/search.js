/*
 * CosmiStream TV - Search: on-screen keyboard (plus the TV's own keyboard in the text field) over Cinemeta.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  var KEYS_LATIN = ['abcdefghi', 'jklmnopqr', 'stuvwxyz\'', '123456789', '0çğıöşü-&'];

  CS.screens.search = function () {
    var query = '';
    var lastRun = '';
    var runs = 0;
    var input = CS.ui.textField({
      placeholder: CS.t('Search movies and series'),
      onInput: function (v) { query = v; schedule(); },
      onSubmit: function (v) { query = v; run(); }
    });
    var keyboard = el('div.osk', { 'data-group': 'osk' });
    KEYS_LATIN.forEach(function (line) {
      var r = el('div.osk-row');
      Array.from(line).forEach(function (ch) {
        r.appendChild(CS.ui.focusable(el('div.osk-key', { text: ch }), function () { type(ch); }));
      });
      keyboard.appendChild(r);
    });
    keyboard.appendChild(el('div.osk-row', null, [
      CS.ui.focusable(el('div.osk-key.wide', { text: CS.t('Space') }), function () { type(' '); }),
      CS.ui.focusable(el('div.osk-key.wide', { text: '⌫' }), function () { setQuery(query.slice(0, -1)); }),
      CS.ui.focusable(el('div.osk-key.wide', { text: CS.t('Clear') }), function () { setQuery(''); })
    ]));

    var status = el('div.search-status', { text: CS.t('Type a title to search') });
    var results = el('div.search-results');
    var resultsScroll = el('div.search-right.vscroll', { 'data-pad': '0' }, [status, results]);
    var node = el('div.search', null, [
      el('div.search-left', null, [input, keyboard]),
      resultsScroll
    ]);

    function setQuery(q) { query = q; input.value = q; schedule(); }
    function type(ch) { setQuery(query + ch); }

    var schedule = CS.debounce(run, 600);

    function open(meta) {
      CS.app.push('details', { type: meta.type, id: meta.imdb_id || meta.id, name: meta.name, poster: meta.poster });
    }

    function run() {
      var q = query.trim();
      if (q === lastRun) return;
      lastRun = q;
      var mine = ++runs;
      var cur = CS.nav.current();
      if (cur && results.contains(cur)) CS.nav.focus(input); // the results go away under the focus
      CS.clear(results);
      if (q.length < 2) { status.textContent = CS.t('Type a title to search'); return; }
      status.textContent = CS.t('Searching…');
      var rows = [['movie', 'Movies'], ['series', 'Series']].map(function (p) {
        var row = CS.ui.row(CS.t(p[1]), 'search-' + p[0]);
        row.loading();
        results.appendChild(row.el);
        return CS.api.cinemeta.search(p[0], q).then(function (metas) {
          if (mine !== runs) return 0;
          var list = metas.filter(function (m) { return m && (m.imdb_id || m.id); }).slice(0, 30);
          if (!list.length) { results.removeChild(row.el); return 0; }
          row.fill(list.map(function (m) { if (!m.type) m.type = p[0]; return CS.ui.posterCard(m, open); }));
          return list.length;
        }).catch(function (e) {
          if (mine === runs) lastRun = ''; // the same words can be searched again
          row.error(CS.t('Search failed') + ' (' + e.message + ')');
          return 0;
        });
      });
      Promise.all(rows).then(function (counts) {
        if (mine !== runs) return;
        status.textContent = counts[0] + counts[1] ? CS.t('Results for “{q}”', { q: q }) : CS.t('No results for “{q}”', { q: q });
      });
    }

    return {
      el: node,
      initialFocus: function () { return keyboard.querySelector('.osk-key'); }
    };
  };
})();
