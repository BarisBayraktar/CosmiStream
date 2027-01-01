/*
 * CosmiStream TV - Details: backdrop, poster, description; for series a season picker and episodes.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  CS.screens.details = function (params) {
    var type = params.type === 'series' ? 'series' : 'movie';
    var backdrop = el('div.details-backdrop');
    var content = el('div.details-content.vscroll', { 'data-pad': '120' });
    var node = el('div.details', null, [backdrop, el('div.details-shade'), content]);
    var meta = null;
    var seasonChips = null, episodesRow = null, currentSeason = null;
    var alive = true, moved = false, hiddenFocus = null;
    var own = null, platforms = null, plotOf = null; // platforms.js, once it has answered

    /** Focus for what has just arrived: not while another screen is on top, nor once the user has moved. */
    function takeFocus(target) {
      if (!alive || node.style.display === 'none' || CS.app.modalOpen()) return;
      var cur = CS.nav.current();
      if (!cur || (!moved && cur.classList.contains('tab'))) CS.nav.focusFirst(target);
    }

    content.appendChild(CS.ui.spinner(params.name || ''));

    function playerParams(video, saved) {
      return {
        type: type, metaId: meta.id || params.id, videoId: video.id,
        season: video.season, episode: video.episode, episodeName: video.name || video.title || '',
        name: meta.name, poster: meta.poster, background: meta.background,
        year: (String(meta.year || meta.releaseInfo || '').match(/\d{4}/) || [''])[0],
        source: saved ? saved.source : null, from: saved ? saved.from || null : null, startAt: saved ? saved.t : 0, hdr: saved ? saved.hdr || '' : ''
      };
    }

    function openSources(video) {
      CS.app.push('sources', playerParams(video, null));
    }

    function render() {
      CS.clear(content);
      if (meta.background) backdrop.style.backgroundImage = 'url("' + meta.background + '")';
      var poster = el('img.details-poster', { alt: '' });
      if (meta.poster || params.poster) poster.src = meta.poster || params.poster;
      // Logos spell the English title: a localized one is written instead.
      var name = meta.name || params.name || '', titleBox = el('div'), logoFailed = false, shownName = name;
      function drawTitle() {
        CS.clear(titleBox);
        titleBox.appendChild(meta.logo && !logoFailed && shownName === name
          ? el('img.details-logo', { src: meta.logo, alt: name, onerror: function () { logoFailed = true; drawTitle(); } })
          : el('h1.details-title', { text: shownName }));
      }
      var descBox = el('p.details-desc', { text: meta.description || '' });
      var platformsBox = el('div.details-platforms');
      CS.titles.show(meta.id || params.id, name, function (t) { shownName = t; drawTitle(); });
      drawExtras = function () {
        if (own && own.title && shownName === name && own.title !== name) { shownName = own.title; drawTitle(); }
        if (own && own.plot) descBox.textContent = own.plot;
        CS.clear(platformsBox);
        if (platforms && platforms.length) {
          platformsBox.appendChild(el('div.platforms-title', { text: CS.t('Where to watch') }));
          platformsBox.appendChild(CS.platforms.row(platforms));
          platformsBox.appendChild(el('div.platforms-note', { text: CS.t('May not be available in every country') }));
        }
      };
      var facts = [];
      if (meta.releaseInfo || meta.year) facts.push(String(meta.releaseInfo || meta.year));
      if (meta.runtime) facts.push(meta.runtime);
      if (meta.imdbRating) facts.push('IMDb ' + CS.decimal(meta.imdbRating));
      var genres = Array.isArray(meta.genres) ? meta.genres : Array.isArray(meta.genre) ? meta.genre : [];

      var actions = el('div.details-actions', { 'data-group': 'actions' });
      var progress = CS.store.progressFor(meta.id || params.id);
      var episodes = type === 'series' ? videosOf(meta) : [];
      var movieVideo = { id: meta.id || params.id, season: null, episode: null, name: '' };

      if (progress && progress.t > 5 && progress.d && progress.t / progress.d < 0.92) {
        var label = type === 'series' && CS.has(progress.season)
          ? CS.t('Resume {code} at {time}', { code: CS.episodeCode(progress.season, progress.episode), time: CS.formatTime(progress.t) })
          : CS.t('Resume at {time}', { time: CS.formatTime(progress.t) });
        actions.appendChild(CS.ui.button(label, function () {
          var v = type === 'series' ? findEpisode(episodes, progress.season, progress.episode) || { id: progress.videoId, season: progress.season, episode: progress.episode } : movieVideo;
          if (progress.source) CS.app.push('player', playerParams(v, progress));
          else openSources(v);
        }, 'primary'));
      }
      if (type === 'movie') {
        actions.appendChild(CS.ui.button(CS.t('Watch'), function () { openSources(movieVideo); }, progress ? '' : 'primary'));
      } else if (episodes.length) {
        var first = progress && CS.has(progress.season) ? findEpisode(episodes, progress.season, progress.episode) : null;
        // Finished: the one after it, once it is out.
        if (first && progress.d && progress.t / progress.d >= 0.92) {
          var after = episodes[episodes.indexOf(first) + 1];
          if (after && !(new Date(after.released).getTime() > Date.now())) first = after;
        }
        if (!first) first = episodes.filter(function (v) { return v.season > 0; })[0] || episodes[0];
        actions.appendChild(CS.ui.button(
          CS.t('Watch {code}', { code: CS.episodeCode(first.season, first.episode) }),
          function () { openSources(first); }, progress ? '' : 'primary'));
      }

      var libMeta = { id: meta.id || params.id, type: type, name: meta.name, poster: meta.poster || params.poster,
        background: meta.background, releaseInfo: meta.releaseInfo || meta.year, imdbRating: meta.imdbRating };
      var libBtn = CS.ui.button(CS.t(CS.store.inLibrary(libMeta.id) ? 'In Library ✓' : 'Add to Library'), function () {
        var on = CS.store.toggleLibrary(libMeta);
        libBtn.textContent = CS.t(on ? 'In Library ✓' : 'Add to Library');
      });
      actions.appendChild(libBtn);

      var info = el('div.details-info', { 'data-scroll-anchor': '' }, [
        titleBox,
        el('div.details-facts', { text: facts.join('   ·   ') }),
        genres.length ? el('div.details-genres', { text: genres.join(' · ') }) : null,
        descBox,
        meta.cast && meta.cast.length ? el('div.details-cast', { text: CS.t('Cast') + ': ' + meta.cast.slice(0, 5).join(', ') }) : null,
        actions,
        platformsBox
      ]);
      drawExtras();
      content.appendChild(el('div.details-head', null, [poster, info]));

      if (type === 'series') renderSeasons(episodes, CS.has(params.season) ? params.season : progress && CS.has(progress.season) ? progress.season : null);
      takeFocus(actions.querySelector('.focusable'));
    }

    var drawExtras = function () {};
    var drawPlots = function () {};

    /** Asks the other services once; what they answer is filled in where it belongs. */
    function askOthers() {
      var id = meta.id || params.id;
      CS.platforms.find(type, id).then(function (names) { if (alive) { platforms = names; drawExtras(); } });
      if (type !== 'series') return;
      CS.platforms.series(id).then(function (s) {
        if (!alive) return;
        own = s;
        CS.titles.keep(id, s.title);
        drawExtras();
      });
      CS.platforms.episodes(id, videosOf(meta).some(function (v) { return v.season > 0 && !v.overview; })).then(function (f) {
        if (alive) { plotOf = f; drawPlots(); }
      });
    }

    function videosOf(m) {
      return (m.videos || []).map(function (v) {
        return { id: v.id, season: Number(v.season), episode: Number(v.episode || v.number), name: v.name || v.title || '',
          thumbnail: v.thumbnail, released: v.released, overview: v.overview || v.description || '' };
      }).filter(function (v) { return v.id && isFinite(v.season) && isFinite(v.episode); })
        .sort(function (a, b) { return a.season - b.season || a.episode - b.episode; });
    }

    function findEpisode(list, s, e) {
      for (var i = 0; i < list.length; i++) if (list[i].season === Number(s) && list[i].episode === Number(e)) return list[i];
      return null;
    }

    function renderSeasons(episodes, wanted) {
      var seasons = [];
      episodes.forEach(function (v) { if (seasons.indexOf(v.season) < 0) seasons.push(v.season); });
      // Specials (season 0) last.
      seasons.sort(function (a, b) { return (a === 0 ? 1e6 : a) - (b === 0 ? 1e6 : b); });
      if (!seasons.length) {
        content.appendChild(el('div.row-empty', { text: CS.t('No episodes listed') }));
        return;
      }
      currentSeason = CS.has(wanted) && seasons.indexOf(Number(wanted)) >= 0 ? Number(wanted) : seasons[0];
      seasonChips = CS.ui.chips(function (s) {
        currentSeason = s;
        var active = drawSeasons();
        drawEpisodes();
        if (active) CS.nav.focus(active);
      }, 'seasons');
      episodesRow = CS.ui.row(CS.t('Episodes'), 'episodes');
      var block = el('section.details-seasons', { 'data-scroll-anchor': '' }, [el('h2.row-title', { text: CS.t('Seasons') }), seasonChips.el]);
      content.appendChild(block);
      content.appendChild(episodesRow.el);

      function drawSeasons() {
        return seasonChips.set(seasons.map(function (s) {
          return { key: s, label: s === 0 ? CS.t('Specials') : CS.t('Season {n}', { n: s }) };
        }), currentSeason);
      }
      function drawEpisodes() {
        var now = Date.now(), plots = [];
        var cards = episodes.filter(function (v) { return v.season === currentSeason; }).map(function (v) {
          var saved = CS.store.progressForVideo(v.id);
          var upcoming = v.released && Date.parse(v.released) > now;
          var plot = el('div.ep-plot');
          plots.push([plot, v]);
          var thumb = el('img.ep-thumb', { alt: '' });
          CS.lazy(thumb, v.thumbnail);
          var kids = [
            el('div.ep-image', null, [thumb,
              saved && saved.d ? el('div.poster-progress', null, el('div', { style: { width: Math.round(Math.min(1, saved.t / saved.d) * 100) + '%' } })) : null]),
            el('div.ep-title', { text: CS.titles.generic(v.name) ? CS.titles.episode(v.episode, v.name) : v.episode + '. ' + v.name }),
            el('div.ep-sub', { text: upcoming ? CS.t('Airs {date}', { date: CS.titles.date(v.released) })
              : v.released ? CS.titles.date(v.released) : '' }),
            plot
          ];
          var card = el('div.episode' + (upcoming ? '.upcoming' : ''), null, kids);
          return CS.ui.focusable(card, function () { openSources(v); });
        });
        drawPlots = function () {
          plots.forEach(function (p) {
            p[0].textContent = plotOf ? plotOf(p[1].season, p[1].episode, p[1].overview) : p[1].overview;
          });
        };
        drawPlots();
        episodesRow.fill(cards);
        var want = CS.has(params.episode) && currentSeason === Number(params.season)
          ? episodesRow.track.children[Number(params.episode) - 1] : null;
        if (want) episodesRow.el.__last = want;
      }
      drawSeasons();
      drawEpisodes();
    }

    CS.api.cinemeta.meta(type, params.id).then(function (m) {
      if (!alive) return;
      meta = m;
      if (!meta.id) meta.id = params.id;
      render();
      askOthers();
    }).catch(function (e) {
      if (!alive) return;
      CS.clear(content);
      content.appendChild(el('div.error-box', null, [
        el('h2', { text: CS.t('Could not load this title') }),
        el('p', { text: e.message }),
        CS.ui.button(CS.t('Back'), function () { CS.app.back(); })
      ]));
      takeFocus(content.querySelector('.focusable'));
    });

    return {
      el: node,
      onKey: function () { moved = true; return false; },
      onHide: function () { hiddenFocus = CS.nav.current(); },
      destroy: function () { alive = false; },
      onShow: function (returning) {
        // Progress may have changed in the player: refresh the Resume button and episode bars.
        if (returning && meta) {
          var f = hiddenFocus; // the focus is still on the closed screen now
          var inEpisodes = f && episodesRow && episodesRow.el.contains(f);
          var idx = inEpisodes ? Array.prototype.indexOf.call(episodesRow.track.children, f) : -1;
          var keepSeason = currentSeason;
          params.season = keepSeason;
          if (idx >= 0) params.episode = idx + 1;
          render();
          if (idx >= 0 && episodesRow && episodesRow.track.children[idx]) CS.nav.focus(episodesRow.track.children[idx]);
        }
      }
    };
  };
})();
