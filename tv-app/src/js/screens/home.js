/*
 * CosmiStream TV - Home: Continue watching and Cinemeta rows, with a hero for the focused title.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  var ROWS = [
    { title: 'Popular movies', type: 'movie' },
    { title: 'Popular series', type: 'series' },
    { title: 'Documentaries', type: 'movie', genre: 'Documentary' },
    { title: 'Documentary series', type: 'series', genre: 'Documentary' },
    { title: 'Animation', type: 'movie', genre: 'Animation' },
    { title: 'Animated series', type: 'series', genre: 'Animation' }
  ];

  CS.screens.home = function () {
    var heroBg = el('div.hero-bg');
    var heroTitle = el('h1.hero-title');
    var heroMeta = el('div.hero-meta');
    var heroDesc = el('p.hero-desc');
    var hero = el('div.hero', null, [heroBg, el('div.hero-shade'), el('div.hero-text', null, [heroTitle, heroMeta, heroDesc])]);
    var rowsEl = el('div.home-rows.vscroll', { 'data-pad': '0' });
    var node = el('div.home', null, [hero, rowsEl]);
    var cwRow = null;
    var alive = true;

    function open(meta) {
      CS.app.push('details', { type: meta.type, id: meta.imdb_id || meta.id, name: meta.name, poster: meta.poster });
    }

    var heroOf = null;
    var showHero = CS.debounce(function (meta) {
      heroOf = meta;
      CS.titles.show(meta.imdb_id || meta.id, meta.name, function (t) { if (heroOf === meta) heroTitle.textContent = t; });
      var bits = [];
      if (meta.releaseInfo || meta.year) bits.push(meta.releaseInfo || meta.year);
      if (meta.imdbRating) bits.push('★ ' + CS.decimal(meta.imdbRating));
      var genres = meta.genres || meta.genre;
      if (Array.isArray(genres) && genres.length) bits.push(genres.slice(0, 3).join(' · '));
      heroMeta.textContent = bits.join('   ');
      heroDesc.textContent = meta.description || '';
      var bg = meta.background || meta.poster;
      heroBg.style.backgroundImage = bg ? 'url("' + bg + '")' : 'none';
    }, 220);

    var lastCw = null;

    function renderContinue() {
      var items = CS.store.continueWatching();
      if (!items.length) {
        if (cwRow) { rowsEl.removeChild(cwRow.el); cwRow = null; }
        return;
      }
      if (!cwRow) {
        cwRow = CS.ui.row(CS.t('Continue watching'), 'continue');
        rowsEl.insertBefore(cwRow.el, rowsEl.firstChild);
      }
      cwRow.fill(items.map(function (p) {
        var meta = { id: p.metaId, imdb_id: p.metaId, type: p.type, name: p.name, poster: p.poster,
          background: p.background, description: p.type === 'series' ? CS.titles.episode(p.episode, p.episodeName) : p.episodeName || '' };
        var sub = p.type === 'series' && CS.has(p.season) ? CS.episodeCode(p.season, p.episode) + ' · ' + CS.formatTime(p.t)
          : CS.t('{time} left', { time: CS.formatTime(Math.max(0, p.d - p.t)) });
        var card = CS.ui.posterCard(meta, function () {
          if (CS.webResume(p)) return;
          CS.app.push('details', { type: p.type, id: p.metaId, name: p.name, poster: p.poster, season: p.season, episode: p.episode });
        }, showHero, { progress: p.d ? p.t / p.d : 0, subtitle: sub, wide: p.type === 'web' });
        card.__cw = p.metaId;
        return card;
      }));
    }

    ROWS.forEach(function (r) {
      var row = CS.ui.row(CS.t(r.title), r.title);
      rowsEl.appendChild(row.el);
      row.loading();
      CS.api.cinemeta.catalog(r.type, r.genre).then(function (metas) {
        if (!alive) return;
        var cards = metas.filter(function (m) { return m && (m.imdb_id || m.id); }).slice(0, 40).map(function (m) {
          if (!m.type) m.type = r.type;
          return CS.ui.posterCard(m, open, showHero);
        });
        row.fill(cards);
        if (r === ROWS[0] && metas[0] && !cwRow) showHero(metas[0]);
        // Until the user moves, the focus waits on the Home tab: hand it to the first card once there is one.
        var cur = CS.nav.current();
        if (!node.__moved && node.style.display !== 'none' && !CS.app.modalOpen() && (!cur || cur.classList.contains('tab'))) {
          CS.nav.focusFirst(rowsEl.querySelector('.card.focusable'));
        }
      }).catch(function (e) {
        row.error(CS.t('Could not load this row') + ' (' + e.message + ')');
      });
    });

    renderContinue();

    return {
      el: node,
      initialFocus: function () {
        var cards = cwRow && lastCw ? cwRow.el.querySelectorAll('.card.focusable') : [];
        for (var i = 0; i < cards.length; i++) if (cards[i].__cw === lastCw) return cards[i];
        return rowsEl.querySelector('.card.focusable');
      },
      // The Continue watching row is made again on the way back: its focused card is found by its title.
      onHide: function () { var cur = CS.nav.current(); lastCw = cur && cur.__cw || null; },
      onShow: function (returning) { if (returning) renderContinue(); },
      destroy: function () { alive = false; },
      onKey: function () { node.__moved = true; return false; }
    };
  };
})();
