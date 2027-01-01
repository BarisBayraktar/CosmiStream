/*
 * CosmiStream TV - Sources for one movie / episode: the user's Stremio add-ons merged with everything the
 * CosmiStream desktop app on the LAN finds (torrents, CloudStream, Kodi, ...), with a language filter.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  var RES_P = /(?:^|[^A-Za-z0-9])(2160p|4k|uhd|1440p|1080p|720p|480p)(?![A-Za-z0-9])/i;
  var SIZE_P = /(\d+(?:[.,]\d+)?)\s*(GB|MB|GiB|MiB)(?![A-Za-z])/i;
  var SEEDS_P = /👤\s*(\d+)/; // 👤 12

  /** A Stremio add-on stream as a list row. */
  /** HEVC (x265) in a file name, and whether this player can decode it (TVs can; Firefox on a PC can't). */
  var HEVC_P = /\b(x265|h\.?265|hevc)\b/i;
  var canHevc = (function () {
    try {
      var v = document.createElement('video');
      return !!(v.canPlayType('video/mp4; codecs="hvc1.1.6.L93.B0"') || v.canPlayType('video/mp4; codecs="hev1.1.6.L93.B0"'));
    } catch (e) { return true; }
  })();

  function fromAddon(addon, st, index) {
    var name = String(st.name || addon.manifest.name || '');
    var title = String(st.title || st.description || '');
    var all = name + '\n' + title;
    var lines = title.split(/\r?\n/).map(function (l) { return l.trim(); }).filter(Boolean);
    var headline = lines.length ? lines[0] : name.replace(/\n/g, ' ').trim();
    var details = lines.slice(1).join(' · ');
    var m = RES_P.exec(all);
    var quality = m ? m[1].toLowerCase().replace('2160p', '4K').replace('uhd', '4K').replace('4k', '4K') : '';
    m = SIZE_P.exec(all);
    var size = m ? CS.decimal(m[1]) + ' ' + m[2].toUpperCase() : '';
    m = SEEDS_P.exec(all);
    var infoHash = st.infoHash ? String(st.infoHash).toLowerCase() : '';
    return {
      key: 'a:' + addon.url + ':' + index,
      provider: addon.manifest.name,
      title: headline || addon.manifest.name,
      details: details,
      quality: quality,
      size: size,
      seeds: m ? Number(m[1]) : null,
      languages: CS.languages.ofText(all),
      picture: CS.display.ofText(all),
      hdrKind: CS.display.kindOf(all),
      url: st.url || '',
      infoHash: st.url ? '' : infoHash,
      fileIdx: st.fileIdx,
      kind: st.url ? 'http' : infoHash ? 'torrent' : 'other',
      // YouTube ids / external links can't play in the <video> element.
      unsupported: !st.url && !infoHash,
      subtitles: Array.isArray(st.subtitles) ? st.subtitles : []
    };
  }

  /** A desktop /api/sources entry as a list row. */
  function fromServer(src) {
    var text = (src.quality || '') + ' ' + (src.title || '');
    var langs = Array.isArray(src.languages) ? src.languages.slice() : [];
    CS.languages.ofText(text).forEach(function (l) { if (langs.indexOf(l) < 0) langs.push(l); });
    var lines = String(src.title || '').split(/\r?\n/).map(function (l) { return l.trim(); }).filter(Boolean);
    return {
      key: 's:' + src.id,
      serverId: String(src.id),
      provider: src.provider || 'CosmiStream',
      title: lines[0] || src.provider || '',
      details: lines.slice(1).join(' · '),
      quality: src.quality || '',
      size: src.size || '',
      seeds: null,
      languages: langs,
      picture: CS.display.ofText(text),
      hdrKind: CS.display.kindOf(text),
      kind: src.kind || 'http',
      viaServer: true,
      infoHash: src.infoHash ? String(src.infoHash).toLowerCase() : '',
      fileIdx: src.fileIdx,
      haystack: (String(src.id) + ' ' + String(src.title || '')).toLowerCase()
    };
  }

  CS.screens.sources = function (params) {
    var addonItems = [];   // in add-on order
    var addonOrder = [];
    var serverItems = [];
    var filter = 'all';
    var loadingAddons = false;
    var serverState = 'idle'; // idle | loading | done | error | off | pin
    var serverError = '';
    var moved = false;
    var addonCount = 0;
    var alive = true;
    var lastKey = null;    // the row focused when another screen opened on top
    var pinWanted = null;  // the PC asked for its PIN while another screen was on top

    // Up next: start the episode by itself, from the source most like the one that just played ({provider, quality,
    // infoHash}). Off as soon as the viewer moves or picks; with nothing playable the list stays for them.
    var auto = params.auto || null;
    var autoTimer = auto ? setTimeout(function () { autoPick(true); }, 15000) : null;

    /** now: don't wait for the add-ons and the PC any longer. */
    function autoPick(now) {
      if (!auto || !alive || hidden() || CS.app.modalOpen()) return;
      var best = null, bestScore = -1;
      merged().forEach(function (it) {
        if (it.disabled || it.wrongColours || it.noHevc) return;
        var score = (auto.infoHash && it.infoHash === auto.infoHash ? 8 : 0) + (auto.provider && it.provider === auto.provider ? 4 : 0) +
          (auto.quality && it.quality === auto.quality ? 2 : 0);
        if (score > bestScore) { best = it; bestScore = score; }
      });
      if (!best) return;
      if (now || bestScore >= 6 || (!loadingAddons && serverState !== 'loading')) choose(best);
    }

    function hidden() { return node.style.display === 'none'; }

    var settings = CS.store.settings();
    var heading = params.type === 'series' && CS.has(params.season)
      ? CS.episodeCode(params.season, params.episode) + (CS.titles.generic(params.episodeName) ? '' : ' · ' + params.episodeName)
      : '';
    var status = el('div.sources-status');
    var chips = CS.ui.chips(function (k) { filter = k; draw(true); }, 'lang');
    var list = el('div.sources-list', { 'data-group': 'sources' });
    var scroller = el('div.sources-scroll.vscroll', { 'data-pad': '100' }, [list]);
    var titleEl = el('h1.sources-title');
    CS.titles.show(params.metaId, params.name, function (t) { titleEl.textContent = t; });
    var node = el('div.sources', null, [
      el('div.sources-bg', { style: params.background ? { backgroundImage: 'url("' + params.background + '")' } : null }),
      el('div.sources-head', null, [
        titleEl,
        heading ? el('div.sources-episode', { text: heading }) : null,
        status
      ]),
      el('div.sources-filter', null, [el('span.filter-label', { text: CS.t('Language') }), chips.el]),
      scroller
    ]);

    function connected() { return CS.api.server.isConnected(); }

    function merged() {
      var out = [];
      addonOrder.forEach(function (url) {
        addonItems.forEach(function (it) { if (it.addonUrl === url) out.push(it); });
      });
      var hashes = out.filter(function (it) { return it.infoHash; });
      var seen = {};
      serverItems.forEach(function (s) {
        if (seen[s.serverId]) return;
        seen[s.serverId] = true;
        // Same torrent as an add-on row: keep the add-on row, adopt the server's language info.
        for (var i = 0; i < hashes.length; i++) {
          if (s.infoHash === hashes[i].infoHash || s.haystack.indexOf(hashes[i].infoHash) >= 0) {
            s.languages.forEach(function (l) { if (hashes[i].languages.indexOf(l) < 0) hashes[i].languages.push(l); });
            return;
          }
        }
        out.push(s);
      });
      out.forEach(function (it) {
        it.needsServer = !!(it.viaServer || (it.infoHash && !it.url));
        it.disabled = it.unsupported || (it.needsServer && !connected());
        // Dolby Vision-only file on a TV without Dolby Vision (every Samsung): still playable, but listed last.
        it.wrongColours = CS.display.dvOnlyUnsupported(it.picture);
        // HEVC where this player has no HEVC decoder (testing in a PC browser): would load and never play.
        it.noHevc = !canHevc && HEVC_P.test((it.title || '') + ' ' + (it.details || ''));
      });
      // Preferred audio language first, playable before greyed-out; otherwise keep the add-ons' order.
      var pref = settings.audioLanguage;
      return out.map(function (it, i) { return { it: it, i: i }; }).sort(function (a, b) {
        var pa = pref && a.it.languages.indexOf(pref) >= 0 ? 0 : 1, pb = pref && b.it.languages.indexOf(pref) >= 0 ? 0 : 1;
        var da = a.it.disabled ? 2 : a.it.wrongColours || a.it.noHevc ? 1 : 0, db = b.it.disabled ? 2 : b.it.wrongColours || b.it.noHevc ? 1 : 0;
        return da - db || pa - pb || a.i - b.i;
      }).map(function (x) { return x.it; });
    }

    function langKeys(it) {
      return it.languages.length ? it.languages : ['Unspecified'];
    }

    function drawStatus(count) {
      var bits = [];
      if (loadingAddons) bits.push(CS.t('Loading sources…'));
      else bits.push(CS.t('{n} sources', { n: count }));
      if (!loadingAddons && !addonCount && serverState !== 'done' && serverState !== 'loading') bits.push(CS.t('No add-on offers streams for this title'));
      if (serverState === 'error') bits.push(CS.t('CosmiStream server did not answer') + (serverError ? ' (' + serverError + ')' : ''));
      if (serverState === 'pin') bits.push(CS.t('Enter the PIN shown on your PC'));
      if (!connected()) bits.push(CS.t('Torrents need CosmiStream on your network (Settings)'));
      CS.clear(status);
      // The desktop asks every provider (CloudStream, Kodi...) and can take ~45 s: say so, with a spinner.
      if (serverState === 'loading') {
        status.appendChild(el('span.spinner'));
        status.appendChild(document.createTextNode(CS.t('Asking CosmiStream on your PC…') + '   \u00B7   '));
      }
      status.appendChild(document.createTextNode(bits.join('   \u00B7   ')));
    }

    function draw(keepFocus) {
      if (!alive) return;
      var items = merged();
      var counts = {};
      items.forEach(function (it) { langKeys(it).forEach(function (k) { counts[k] = (counts[k] || 0) + 1; }); });
      var keys = Object.keys(counts).sort(CS.languages.compareKeys);
      if (filter !== 'all' && !counts[filter]) filter = 'all';
      var chipItems = [{ key: 'all', label: CS.t('All'), count: items.length }].concat(keys.map(function (k) {
        return { key: k, label: CS.languages.label(k), count: counts[k] };
      }));
      var cur = CS.nav.current();
      var focusedChip = cur && chips.el.contains(cur) ? cur.__key : null;
      var focusedKey = cur && list.contains(cur) ? cur.__key : null;
      chips.set(chipItems, filter);
      Array.prototype.forEach.call(chips.el.children, function (c, i) { c.__key = chipItems[i].key; });

      var shown = items.filter(function (it) { return filter === 'all' || langKeys(it).indexOf(filter) >= 0; });
      CS.clear(list);
      var refocus = null;
      shown.forEach(function (it) {
        var row = renderRow(it);
        if (it.key === focusedKey) refocus = row;
        list.appendChild(row);
      });
      if (!shown.length) list.appendChild(el('div.row-empty', { text: loadingAddons || serverState === 'loading' ? CS.t('Looking for sources…') : CS.t('No sources found') }));
      drawStatus(items.length);
      if (auto) setTimeout(autoPick, 0); // not while this screen is still being made
      // Under another screen (the player): its focus stays where it is.
      if (hidden()) return;

      if (focusedChip !== null) {
        for (var i = 0; i < chips.el.children.length; i++) if (chips.el.children[i].__key === focusedChip) CS.nav.focus(chips.el.children[i]);
      } else if (refocus) {
        CS.nav.focus(refocus);
      } else if (!moved && shown.length && !CS.app.modalOpen() && (!cur || chips.el.contains(cur) || !node.contains(cur))) {
        // Until the user moves, the first source takes the focus as soon as there is one.
        CS.nav.focusFirst(list.querySelector('.focusable'));
      } else if (keepFocus && cur && !document.body.contains(cur)) {
        CS.nav.focusFirst(list.querySelector('.focusable'));
      } else if (!cur || !document.body.contains(cur)) {
        CS.nav.focusFirst(list.querySelector('.focusable') || chips.el.querySelector('.focusable'));
      }
    }

    /** DV / HDR10+ / HDR, and a warning when this TV can't show a Dolby Vision-only file. */
    function pictureBadge(it) {
      var p = it.picture;
      if (!p) return null;
      if (it.noHevc) return el('span.badge.warn', { text: CS.t('HEVC: can\'t play in this browser') });
      if (it.wrongColours) return el('span.badge.warn', { text: CS.t('Dolby Vision only') });
      // A TV without Dolby Vision shows the HDR10 / HDR10+ base of a DV + HDR file.
      var noDv = CS.display.caps().dolbyVision === false;
      var label = p.dv && noDv && p.hdr ? (p.hdr10plus ? 'HDR10+' : 'HDR10') + ' (DV)'
        : p.dv ? (p.hdr10plus ? 'DV · HDR10+' : 'DV') : p.hdr10plus ? 'HDR10+' : p.hdr ? 'HDR' : '';
      return label ? el('span.badge.hdr', { text: label }) : null;
    }

    function renderRow(it) {
      var badges = el('div.src-badges', null, [
        it.quality ? el('span.badge.q', { text: it.quality }) : null,
        pictureBadge(it),
        el('span.badge', { text: it.provider }),
        it.kind && it.kind !== 'http' && it.kind !== 'other' ? el('span.badge.kind', { text: CS.t(it.kind === 'torrent' ? 'Torrent' : it.kind === 'plugin' ? 'Plugin' : it.kind) }) : null,
        it.size ? el('span.badge.dim', { text: it.size }) : null,
        it.seeds !== null && it.seeds !== undefined ? el('span.badge.dim', { text: '▲ ' + it.seeds }) : null
      ]);
      var langs = it.languages.filter(function (l) { return l.indexOf('(') < 0; });
      var note = it.unsupported ? CS.t('This stream type is not supported on TV')
        : it.disabled ? CS.t('Needs CosmiStream on your network') : '';
      var row = el('div.src' + (it.disabled ? '.disabled' : ''), null, [
        el('div.src-main', null, [
          el('div.src-title', { text: it.title }),
          it.details ? el('div.src-details', { text: it.details }) : null,
          note ? el('div.src-note', { text: note }) : null
        ]),
        el('div.src-side', null, [badges, langs.length ? el('div.src-langs', { text: langs.map(CS.t).join(', ') }) : null])
      ]);
      row.__key = it.key;
      return CS.ui.focusable(row, function () { choose(it); });
    }

    /**
     * The HDR10 fallback for a Dolby Vision-only source on a TV without Dolby Vision: the best playable HDR10 / HDR10+
     * (or DV with an HDR10 base) source of this title, same quality first, then one sharing a language, then the
     * add-ons' order. null when there is none.
     */
    function hdr10Fallback(it) {
      var best = null, bestScore = -1;
      merged().forEach(function (o, i) {
        if (o === it || o.disabled || o.unsupported || o.wrongColours || !o.picture || !o.picture.hdr) return;
        var shared = o.languages.some(function (l) { return it.languages.indexOf(l) >= 0; });
        var score = (o.quality && o.quality === it.quality ? 4 : 0) + (shared ? 2 : 0);
        if (score > bestScore) { best = o; bestScore = score; }
      });
      return best;
    }

    function choose(it) {
      auto = null;
      clearTimeout(autoTimer);
      if (it.unsupported) { CS.toast(CS.t('This stream type is not supported on TV')); return; }
      if (it.disabled) { CS.toast(CS.t('Needs CosmiStream on your network')); return; }
      if (it.wrongColours) {
        // Dolby Vision profile 5 has no HDR10 picture inside to fall back to: play an HDR10 copy instead.
        var alt = hdr10Fallback(it);
        if (alt) {
          CS.toast(CS.t('This TV can\'t show Dolby Vision: playing the HDR10 version'), 4000);
          it = alt;
        } else {
          CS.toast(CS.t('No HDR10 version found: colours may look wrong on this TV'), 4000);
        }
      }
      var source;
      if (it.viaServer) source = { kind: 'server', id: it.serverId };
      else if (it.infoHash) source = { kind: 'torrent', infoHash: it.infoHash, fileIdx: it.fileIdx };
      else source = { kind: 'url', url: it.url, subtitles: it.subtitles };
      var p = {};
      Object.keys(params).forEach(function (k) { p[k] = params[k]; });
      delete p.auto;
      p.source = source;
      p.from = { provider: it.provider, quality: it.quality || '', infoHash: it.infoHash || '' };
      p.sourceLabel = it.provider + (it.quality ? ' \u00B7 ' + it.quality : '');
      p.sourceKind = it.kind;
      p.hdr = it.hdrKind || '';
      p.startAt = 0;
      CS.app.push('player', p);
    }

    // ---- load ----------------------------------------------------------------------------------------------

    loadingAddons = true;
    CS.api.addons.streams(params.type, params.videoId, function (addon, streams) {
      if (!alive) return;
      if (addonOrder.indexOf(addon.url) < 0) addonOrder.push(addon.url);
      streams.forEach(function (st, i) {
        var it = fromAddon(addon, st, i);
        it.addonUrl = addon.url;
        addonItems.push(it);
      });
      draw(true);
    }).then(function (n) {
      addonCount = n;
      loadingAddons = false;
      draw(true);
    }).catch(function (e) {
      CS.log('add-on streams failed', e);
      loadingAddons = false;
      draw(true);
    });

    function loadServer() {
      serverState = 'loading';
      serverError = '';
      draw(true);
      CS.api.server.ready().then(function (ok) {
        if (!alive) return null;
        if (!ok) { serverState = 'off'; draw(true); return null; }
        return CS.api.server.sources(params.type, params.metaId, params.season, params.episode,
          { title: params.name, year: params.year }).then(function (list) {
          if (!alive) return;
          serverItems = list.map(fromServer);
          serverState = 'done';
          draw(true);
        });
      }).catch(function (e) {
        if (!alive) return;
        CS.log('server sources failed', e);
        if (e && e.needsPin) {
          serverState = 'pin';
          draw(true);
          if (hidden()) pinWanted = e.message; else askPin(e.message);
          return;
        }
        serverState = 'error';
        serverError = e && e.message ? e.message : '';
        draw(true);
      });
    }
    function askPin(message) { CS.ui.pinPrompt(message, function () { if (alive) loadServer(); }); }
    loadServer();

    var wasConnected = connected();
    function onServer() {
      // Connected later (e.g. the saved PC answered after this screen opened): ask it now.
      if (!wasConnected && connected() && serverState !== 'loading' && serverState !== 'done') { wasConnected = true; loadServer(); return; }
      wasConnected = connected();
      draw(true);
    }
    CS.api.server.onChange(onServer);

    draw(false);

    return {
      el: node,
      initialFocus: function () {
        var rows = list.querySelectorAll('.focusable');
        for (var i = 0; i < rows.length; i++) if (rows[i].__key === lastKey) return rows[i];
        return rows[0] || chips.el.querySelector('.focusable');
      },
      onHide: function () { var cur = CS.nav.current(); lastKey = cur && list.contains(cur) ? cur.__key : null; },
      onShow: function (returning) {
        if (returning && pinWanted !== null) {
          var message = pinWanted;
          pinWanted = null;
          setTimeout(function () { if (alive) askPin(message); }, 0); // after the screen has its focus back
        }
      },
      onKey: function (name) { if (name === 'UP' || name === 'DOWN' || name === 'LEFT' || name === 'RIGHT') { moved = true; auto = null; } return false; },
      destroy: function () { alive = false; clearTimeout(autoTimer); CS.api.server.offChange(onServer); }
    };
  };
})();
