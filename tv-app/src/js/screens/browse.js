/*
 * CosmiStream TV - the browse tabs that match the Android TV rail: Documentaries, Cartoons (Cinemeta genre rows),
 * Live TV (iptv-org's free country playlists) and Library (Continue watching + saved titles).
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  // ---- Theater and the free documentary / cartoon sites (through CosmiStream on the PC) ----------------------

  var WEB_SITE = { docs: 'ihavenotv', cartoons: 'SuperCartoons', theater: 'Theater' };

  function playWeb(kind, item, startAt) {
    CS.app.push('player', {
      type: 'web', metaId: 'web:' + item.url, videoId: 'web:' + item.url, name: item.title,
      sourceLabel: item.subtitle || WEB_SITE[kind], poster: item.thumb || '', background: item.thumb || '',
      startAt: startAt || 0, source: { kind: 'web', webKind: kind, url: item.url }
    });
  }

  function openWeb(kind, item) {
    if (item.folder) CS.app.push('webfolder', { kind: kind, url: item.url, title: item.title });
    else playWeb(kind, item);
  }

  /** Continue watching entry from Theater / a free site: back into the player at its position. */
  CS.webResume = function (p) {
    if (!p || p.type !== 'web' || !p.source || p.source.kind !== 'web') return false;
    playWeb(p.source.webKind, { url: p.source.url, title: p.name, subtitle: p.episodeName, thumb: p.poster }, p.t);
    return true;
  };

  function webMeta(kind, it) {
    return { id: it.url, name: it.title, poster: it.thumb, background: it.thumb, description: it.synopsis || '',
      releaseInfo: [it.subtitle, it.duration].filter(Boolean).join(' · '), type: 'web' };
  }

  function webCard(kind, it, onFocus) {
    return CS.ui.posterCard(webMeta(kind, it), function () { openWeb(kind, it); }, onFocus,
      { wide: true, subtitle: [it.duration, it.folder ? CS.t('Series') : ''].filter(Boolean).join(' · ') || it.subtitle });
  }

  /**
   * A Home-style page: a hero for the focused title over rows. rows: [{title, type, genre, list}] loaded from
   * Cinemeta, or {title, items: fn() -> metas} for local lists. emptyText shows when every row is empty.
   */
  function catalogPage(rows, emptyText) {
    var heroBg = el('div.hero-bg');
    var heroTitle = el('h1.hero-title');
    var heroMeta = el('div.hero-meta');
    var heroDesc = el('p.hero-desc');
    var hero = el('div.hero', null, [heroBg, el('div.hero-shade'), el('div.hero-text', null, [heroTitle, heroMeta, heroDesc])]);
    var rowsEl = el('div.home-rows.vscroll', { 'data-pad': '0' });
    var empty = el('div.browse-empty', { text: emptyText || '' });
    var node = el('div.home', null, [hero, rowsEl]);
    var shownHero = false;
    var alive = true;
    var builds = 0;       // goes up with every build(): rows of an earlier one that arrive late are dropped
    var moreTimer = null;
    var lastCard = null;  // {row, id}: the card focused when another screen opened on top
    var LOCAL_STEP = 40;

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

    function focusFirstCard() {
      var cur = CS.nav.current(), card = rowsEl.querySelector('.card.focusable');
      if (card && alive && !node.__moved && node.style.display !== 'none' && !CS.app.modalOpen()
          && (!cur || cur.classList.contains('tab'))) {
        CS.nav.focusFirst(card);
      }
    }

    function usable(metas) { return metas.filter(function (m) { return m && (m.imdb_id || m.id); }); }

    function cardFor(m, r) {
      if (!m.type) m.type = r.type;
      var card = CS.ui.posterCard(m, m.__onSelect || open, showHero, m.__opts);
      card.__id = m.id || m.imdb_id;
      return card;
    }

    function cardsFor(metas, r) {
      return usable(metas).slice(0, LOCAL_STEP).map(function (m) { return cardFor(m, r); });
    }

    /** A list of the user's own is shown whole, a step at a time (the Library holds up to 300 titles). */
    function fillLocal(lrow, metas, r) {
      var list = usable(metas), build = builds;
      var first = LOCAL_STEP;
      if (lastCard && lastCard.row === r.title) {
        list.forEach(function (m, i) { if ((m.id || m.imdb_id) === lastCard.id) first = Math.max(first, i + 10); });
      }
      lrow.fill(list.slice(0, first).map(function (m) { return cardFor(m, r); }));
      (function more(from) {
        if (from >= list.length) return;
        moreTimer = setTimeout(function () {
          if (!alive || build !== builds) return;
          list.slice(from, from + LOCAL_STEP).forEach(function (m) { lrow.track.appendChild(cardFor(m, r)); });
          more(from + LOCAL_STEP);
        }, 100);
      })(first);
    }

    function build() {
      var mine = ++builds;
      clearTimeout(moreTimer);
      CS.clear(rowsEl);
      shownHero = false;
      var anyLocal = false;
      rows.forEach(function (r) {
        if (r.platforms) {
          rowsEl.appendChild(el('div.stage-services', null, [el('div.platforms-title', { text: CS.t(r.title) }), CS.platforms.row(r.platforms)]));
          return;
        }
        if (r.web) {
          // Rows from CosmiStream on the PC, added in place once its sections arrive.
          var holder = el('div.web-rows');
          rowsEl.appendChild(holder);
          CS.api.server.ready().then(function (ok) {
            if (!alive || mine !== builds) return;
            if (!ok) {
              if (r.note) holder.appendChild(el('div.web-note', { text: r.note }));
              return;
            }
            return CS.api.server.web.sections(r.web).then(function (secs) {
              if (!alive || mine !== builds) return;
              secs.slice(0, r.take || 3).forEach(function (sec) {
                var wrow = CS.ui.row(CS.t(sec.label === 'Latest' || sec.label === 'Newest' ? r.title : sec.label), r.web + sec.url);
                holder.appendChild(wrow.el);
                wrow.loading();
                CS.api.server.web.list(r.web, sec.url).then(function (page) {
                  if (!alive || mine !== builds) return;
                  if (!page.items.length) { holder.removeChild(wrow.el); return; }
                  wrow.fill(page.items.slice(0, 40).map(function (it) { return webCard(r.web, it, showHero); }));
                  if (!shownHero) { shownHero = true; showHero(webMeta(r.web, page.items[0])); }
                  focusFirstCard();
                }).catch(function (e) { wrow.error(CS.t('Could not load this row') + ' (' + e.message + ')'); });
              });
            });
          }).catch(function (e) {
            holder.appendChild(el('div.web-note', { text: CS.t('Could not load this row') + ' (' + e.message + ')' }));
          });
          return;
        }
        if (r.items) {
          var metas = r.items();
          if (!metas.length) return;
          anyLocal = true;
          var lrow = CS.ui.row(CS.t(r.title), r.title);
          rowsEl.appendChild(lrow.el);
          lrow.el.__title = r.title;
          fillLocal(lrow, metas, r);
          if (!shownHero) { shownHero = true; showHero(metas[0]); }
          return;
        }
        var row = CS.ui.row(CS.t(r.title), r.title);
        rowsEl.appendChild(row.el);
        row.loading();
        CS.api.cinemeta.catalog(r.type, r.genre, r.list).then(function (metas) {
          if (!alive || mine !== builds) return;
          row.fill(cardsFor(metas, r));
          if (!shownHero && metas[0]) { shownHero = true; showHero(metas[0]); }
          focusFirstCard();
        }).catch(function (e) {
          row.error(CS.t('Could not load this row') + ' (' + e.message + ')');
        });
      });
      var isEmpty = !rowsEl.firstChild && !!emptyText;
      if (isEmpty) rowsEl.appendChild(empty);
      node.classList.toggle('is-empty', isEmpty);
      if (anyLocal) focusFirstCard();
    }

    build();

    return {
      el: node,
      initialFocus: function () {
        var cards = rowsEl.querySelectorAll('.card.focusable');
        for (var i = 0; lastCard && i < cards.length; i++) {
          if (cards[i].__id === lastCard.id && cards[i].closest('.row').__title === lastCard.row) return cards[i];
        }
        return cards[0];
      },
      onHide: function () {
        var cur = CS.nav.current(), row = cur && rowsEl.contains(cur) && cur.closest('.row');
        lastCard = row && row.__title ? { row: row.__title, id: cur.__id } : null;
      },
      onShow: function (returning) { if (returning && rows.some(function (r) { return r.items; })) build(); },
      destroy: function () { alive = false; clearTimeout(moreTimer); },
      onKey: function () { node.__moved = true; return false; }
    };
  }

  CS.screens.documentaries = function () {
    return catalogPage([
      { web: 'docs', take: 3, title: 'Free documentaries' },
      { title: 'Popular documentaries', type: 'movie', genre: 'Documentary' },
      { title: 'Documentary series', type: 'series', genre: 'Documentary' },
      { title: 'Top rated documentaries', type: 'movie', genre: 'Documentary', list: 'imdbRating' },
      { title: 'Top rated documentary series', type: 'series', genre: 'Documentary', list: 'imdbRating' }
    ]);
  };

  CS.screens.cartoons = function () {
    return catalogPage([
      { web: 'cartoons', take: 4, title: 'Free cartoons' },
      { title: 'Popular animated films', type: 'movie', genre: 'Animation' },
      { title: 'Animated series', type: 'series', genre: 'Animation' },
      { title: 'Top rated animated films', type: 'movie', genre: 'Animation', list: 'imdbRating' },
      { title: 'Top rated animated series', type: 'series', genre: 'Animation', list: 'imdbRating' }
    ]);
  };

  CS.screens.library = function () {
    return catalogPage([
      {
        title: 'Continue watching',
        items: function () {
          return CS.store.continueWatching().map(function (p) {
            var sub = p.type === 'series' && CS.has(p.season) ? CS.episodeCode(p.season, p.episode) + ' · ' + CS.formatTime(p.t)
              : CS.t('{time} left', { time: CS.formatTime(Math.max(0, p.d - p.t)) });
            return { id: p.metaId, imdb_id: p.metaId, type: p.type, name: p.name, poster: p.poster, background: p.background,
              description: p.type === 'series' ? CS.titles.episode(p.episode, p.episodeName) : p.episodeName || '', __onSelect: p.type === 'web' ? function () { CS.webResume(p); } : null,
              __opts: { progress: p.d ? p.t / p.d : 0, subtitle: sub, wide: p.type === 'web' } };
          });
        }
      },
      { title: 'Saved', items: function () { return CS.store.library(); } }
    ], CS.t('Your Library is empty. Add titles with "Add to Library" on their page; what you watch shows up here too.'));
  };

  CS.screens.theater = function () {
    return catalogPage([
      { platforms: CS.platforms.STAGE, title: 'Theater streaming services' },
      { web: 'theater', take: 20, title: 'Theater',
        note: CS.t('Plays, opera and ballet from theater channels play through CosmiStream on your PC. Connect it in Settings \u2192 Streaming.') }
    ]);
  };

  /** A series / folder on a free site: its episodes as a grid, with More for the next page. */
  CS.screens.webfolder = function (params) {
    var grid = el('div.web-grid', { 'data-group': 'web-grid' });
    var status = el('div.live-status');
    var moreBtn = null;
    var scroller = el('div.webfolder-scroll.vscroll', { 'data-pad': '120' }, [grid, status]);
    var node = el('div.webfolder', null, [el('h1.webfolder-title', { text: params.title || '' }), scroller]);
    var alive = true, moved = false, loading = false;

    function load(url) {
      if (loading) return;
      loading = true;
      status.textContent = CS.t('Loading…');
      CS.api.server.web.list(params.kind, url).then(function (page) {
        if (!alive) return;
        loading = false;
        // "More" stays until its page is here, so the focus has somewhere to be meanwhile.
        var fromMore = !!moreBtn && CS.nav.current() === moreBtn;
        var count = grid.children.length;
        if (moreBtn) { moreBtn.remove(); moreBtn = null; }
        status.textContent = page.items.length || grid.firstChild ? '' : CS.t('Nothing here yet.');
        var first = !grid.firstChild;
        page.items.forEach(function (it) { grid.appendChild(webCard(params.kind, it, null)); });
        if (page.next) {
          moreBtn = CS.ui.button(CS.t('More'), function () { load(page.next); });
          scroller.appendChild(moreBtn);
        }
        var cur = CS.nav.current();
        if (node.style.display === 'none' || CS.app.modalOpen()) return;
        if (fromMore) CS.nav.focusFirst(grid.children[count] || moreBtn || grid.lastChild);
        else if (first && grid.firstChild && !moved && (!cur || cur.classList.contains('tab'))) CS.nav.focusFirst(grid.firstChild);
      }).catch(function (e) {
        if (!alive) return;
        loading = false;
        status.textContent = CS.t('Could not load this row') + ' (' + e.message + ')';
      });
    }
    load(params.url);

    return {
      el: node,
      initialFocus: function () { return grid.querySelector('.focusable'); },
      onKey: function () { moved = true; return false; },
      destroy: function () { alive = false; }
    };
  };

  // ---- Live TV ------------------------------------------------------------------------------------------------

  CS.screens.livetv = function () {
    var countryBtn = CS.ui.button('', pickCountry);
    var status = el('div.live-status');
    var grid = el('div.live-grid', { 'data-group': 'live-grid' });
    var scroller = el('div.live-scroll.vscroll', { 'data-pad': '120' }, [grid]);
    var head = el('div.live-head', { 'data-group': 'live-head' }, [countryBtn, status]);
    var node = el('div.livetv', null, [head, scroller]);
    var countries = [];
    var alive = true, loads = 0;

    function countryCode() {
      var c = CS.store.settings().liveCountry;
      if (c) return c;
      var lang = (navigator.language || 'en-US').split('-');
      // A language without a region ("de") picks its main country's channels.
      var byLang = { tr: 'TR', de: 'DE', fr: 'FR', es: 'ES', it: 'IT', nl: 'NL', pl: 'PL', pt: 'BR', ru: 'RU', ja: 'JP',
        ko: 'KR', zh: 'CN', ar: 'SA' };
      return (lang[1] || byLang[lang[0]] || 'US').toUpperCase();
    }

    function countryLabel(code) {
      var c = countries.filter(function (x) { return x.code === code; })[0];
      return c ? (c.flag ? c.flag + ' ' : '') + c.name : code;
    }

    function pickCountry() {
      var cur = countryCode();
      CS.ui.picker(CS.t('Country'), countries.map(function (c) {
        return { label: (c.flag ? c.flag + ' ' : '') + c.name, value: c.code, selected: c.code === cur };
      }), function (code) {
        CS.store.setSetting('liveCountry', code);
        load();
      });
    }

    function play(ch) {
      CS.app.push('player', {
        type: 'live', live: true, metaId: 'live:' + ch.url, videoId: 'live:' + ch.url, name: ch.name,
        sourceLabel: ch.group || CS.t('Live TV'), source: { kind: 'url', url: ch.url, live: true }
      });
    }

    function tile(ch) {
      var logo = el('div.live-logo');
      if (ch.logo) {
        var img = el('img', { alt: '', onerror: function () { img.remove(); logo.textContent = ch.name.charAt(0); } });
        CS.lazy(img, ch.logo); // hundreds of channels: only the logos near the screen are loaded
        logo.appendChild(img);
      } else logo.textContent = ch.name.charAt(0);
      return CS.ui.focusable(el('div.live-tile', null, [logo, el('div.live-name', { text: ch.name }),
        el('div.live-group', { text: ch.group || '' })]), function () { play(ch); });
    }

    function load() {
      var code = countryCode();
      countryBtn.textContent = CS.t('Country') + ': ' + countryLabel(code);
      CS.clear(grid);
      status.textContent = CS.t('Loading…');
      var mine = ++loads;
      CS.api.iptv.channels(code).then(function (list) {
        if (!alive || mine !== loads) return; // another country was picked meanwhile
        CS.clear(grid);
        status.textContent = list.length ? CS.t('{n} channels · iptv-org', { n: list.length }) : CS.t('No channels for this country.');
        list.slice(0, 400).forEach(function (ch) { grid.appendChild(tile(ch)); });
        var cur = CS.nav.current();
        if (list.length && !node.__moved && node.style.display !== 'none' && !CS.app.modalOpen() && (!cur || cur.classList.contains('tab'))) {
          CS.nav.focusFirst(grid.querySelector('.focusable'));
        }
      }).catch(function (e) {
        if (!alive || mine !== loads) return;
        status.textContent = CS.t("Couldn't load channels") + ' (' + e.message + ')';
      });
    }

    CS.api.iptv.countries().then(function (list) {
      countries = list;
      countryBtn.textContent = CS.t('Country') + ': ' + countryLabel(countryCode());
    }).catch(function () { /* the button still shows the code */ });
    load();

    return {
      el: node,
      initialFocus: function () { return grid.querySelector('.focusable') || countryBtn; },
      onKey: function () { node.__moved = true; return false; },
      destroy: function () { alive = false; }
    };
  };
})();
