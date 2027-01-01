/*
 * CosmiStream TV - Player: HTML5 <video> (hls.js for .m3u8 where the TV has no native HLS), remote-friendly
 * controls, audio / subtitle tracks, Stremio add-on subtitles (.srt -> WebVTT) and resume positions.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };
  var SEEK_STEP = 10;
  var HIDE_AFTER = 4500;

  function isHls(url, mime) {
    return /\.m3u8($|\?|#)/i.test(url || '') || /mpegurl/i.test(mime || '');
  }

  function nativeHlsSupported() {
    try { return !!document.createElement('video').canPlayType('application/vnd.apple.mpegurl'); } catch (e) { return false; }
  }

  /** Turns a source descriptor into {url, mime, subtitles}. */
  async function resolve(source, onStatus, alive, startAt, onStream, repackage) {
    if (!source) throw new Error(CS.t('No source'));
    if (source.kind === 'url') {
      // A live HLS channel where this player has no built-in HLS (a PC browser): hls.js needs CORS, which most
      // channel servers don't send, so it goes through CosmiStream on the PC when that is connected.
      if (source.live && isHls(source.url, source.mime) && !nativeHlsSupported() && CS.api.server.isConnected()) {
        try { var rel = await CS.api.server.relay(source.url); rel.viaPc = true; return rel; } catch (e) { /* try directly */ }
      }
      return { url: source.url, mime: source.mime || '', subtitles: (source.subtitles || []).map(function (s) { return { lang: s.lang || '', url: s.url }; }) };
    }
    if (!(await CS.api.server.ready())) throw new Error(CS.t('Needs CosmiStream on your network'));
    if (!alive()) throw new Error('cancelled'); // left while waiting for the PC: don't stop what plays now
    if (source.kind === 'torrent') return CS.api.server.torrent(source.infoHash, source.fileIdx, onStatus, alive, startAt, onStream, repackage);
    if (source.kind === 'server') return CS.api.server.play(source.id, onStatus, alive, startAt, onStream, repackage);
    if (source.kind === 'web') return CS.api.server.web.play(source.webKind, source.url);
    throw new Error(CS.t('No source'));
  }

  CS.screens.player = function (params) {
    var settings = CS.store.settings();
    var video = el('video.player-video', { preload: 'auto', autoplay: true, playsinline: true });
    CS.subtitles.applyStyle(); // Settings → Playback → Subtitle appearance
    var isTorrent = !!(params.source && (params.source.kind === 'torrent' || params.sourceKind === 'torrent'));
    var loadingText = el('div.player-loading-text', {
      text: isTorrent ? CS.t('Starting torrent… (this can take a minute)')
        : params.source && params.source.kind !== 'url' ? CS.t('Starting the stream on your CosmiStream…') : CS.t('Loading…')
    });
    // Back on screen too (a mouse / Magic Remote, or a browser without a Back key), also while a torrent starts.
    // Straight out: app.back() would only hide the controls while a video plays (the Back key's first step).
    function leave() {
      if (!alive) return;
      saveProgress(true);
      CS.app.closeModal();
      CS.app.pop();
    }
    var loadingBack = CS.ui.button(CS.t('Back'), leave);
    var loading = el('div.player-loading', null, [el('div.spinner'), loadingText, el('div.player-loading-actions', null, [loadingBack])]);
    var topBack = CS.ui.focusable(el('div.pbtn.player-back', { text: '\u2190 ' + CS.t('Back') }), leave);
    var errorBox = el('div.player-error');

    var title = el('div.player-title');
    CS.titles.show(params.metaId, params.name, function (t) { title.textContent = t; });
    var subtitleLine = params.type === 'series' && CS.has(params.season)
      ? CS.episodeCode(params.season, params.episode) + (CS.titles.generic(params.episodeName) ? '' : ' · ' + params.episodeName) : '';
    var timeCur = el('span.time', { text: '0:00' });
    var timeDur = el('span.time', { text: '0:00' });
    var barFill = el('div.bar-fill');
    var barBuf = el('div.bar-buffer');
    var barKnob = el('div.bar-knob');
    var bar = CS.ui.focusable(el('div.bar', null, [barBuf, barFill, barKnob]));
    var playBtn = CS.ui.focusable(el('div.pbtn.big', { text: '❚❚' }), togglePlay);
    var backBtn = CS.ui.focusable(el('div.pbtn', { text: '↺ ' + SEEK_STEP }), function () { seekBy(-SEEK_STEP); });
    var fwdBtn = CS.ui.focusable(el('div.pbtn', { text: SEEK_STEP + ' ↻' }), function () { seekBy(SEEK_STEP); });
    var audioBtn = CS.ui.focusable(el('div.pbtn.text', { text: CS.t('Audio') }), pickAudio);
    var subBtn = CS.ui.focusable(el('div.pbtn.text', { text: CS.t('Subtitles') }), pickSubtitles);
    var nextBtn = CS.ui.focusable(el('div.pbtn.text', { text: CS.t('Next Episode') }), playNext);
    nextBtn.style.display = 'none'; // until there is one
    var upTitle = el('div.upnext-title'), upTime = el('div.upnext-time');
    var upPlay = CS.ui.button(CS.t('Play Next'), playNext, 'primary');
    var upCancel = CS.ui.button(CS.t('Cancel'), function () { dismissNext(); });
    var upCard = el('div.upnext', { 'data-group': 'upnext' }, [el('div.upnext-label', { text: CS.t('Up next') }), upTitle, upTime,
      el('div.upnext-actions', null, [upPlay, upCancel])]);
    upCard.style.display = 'none';
    var bottomBar;
    var ui = el('div.player-ui', null, [
      el('div.player-top', { 'data-group': 'player-top' }, [topBack, title, subtitleLine ? el('div.player-sub', { text: subtitleLine }) : null,
        params.sourceLabel ? el('div.player-source', { text: params.sourceLabel }) : null]),
      bottomBar = el('div.player-bottom', null, [
        el('div.bar-row', null, [timeCur, bar, timeDur]),
        el('div.btn-row', { 'data-group': 'player-buttons' }, [backBtn, playBtn, fwdBtn, nextBtn, el('div.spacer'), audioBtn, subBtn])
      ])
    ]);
    var hdrBadge = el('div.hdr-badge');
    ui.appendChild(hdrBadge);
    // What the source is called (params.hdr); an HLS stream says itself what it sends.
    var hdrKind = params.hdr || '';
    CS.display.drawBadge(hdrBadge, hdrKind);
    var node = el('div.player', null, [video, ui, upCard, loading, errorBox]);

    var hls = null;
    var alive = true;
    var hideTimer = null;
    var pendingSeek = null, seekTimer = null;
    var lastSave = 0;
    var started = false;
    var externalSubs = [];     // [{lang, url, label, track(TextTrack)|null, el}]
    var ownTracks = [];        // TextTracks we added
    var userPickedSub = false, userPickedAudio = false;
    // The PC named the audio track to pick in the file: still to do, and (once it failed here) ask for it repackaged.
    var toSelect = null, selectTimer = null, repackage = false;
    var blobUrls = [];
    var saved = CS.store.progressForVideo(params.videoId);
    var startAt = params.startAt || (saved && saved.t > 5 && !(saved.d && saved.t / saved.d > 0.92) ? saved.t : 0);
    var resolved = null;
    var stream = null;         // the PC's number for what it plays for this screen
    var pausedAt = 0;
    var longPaused = false;    // paused so long that the PC may have stopped the stream
    var LONG_PAUSE = 10 * 60000;
    var restartOnPlay = false;
    var SWITCH_CHECK = 500, SWITCH_WAIT = 4000; // for the track list to hold what was set / to appear at all

    // ---- controls ------------------------------------------------------------------------------------------

    // ---- up next ---------------------------------------------------------------------------------------------

    var UP_NEXT_LEFT = 30;     // seconds before the end
    var next = null;           // the episode after this one
    var over = false;          // played to its end, and the card asks what now
    var nextDismissed = false;
    var knownLength = 0, lengthSince = 0;

    if (params.type === 'series' && !params.live && params.metaId && CS.has(params.season) && CS.has(params.episode)) {
      CS.api.cinemeta.next(params.metaId, params.season, params.episode).then(function (v) {
        if (!alive || !v) return;
        next = v;
        nextBtn.style.display = '';
        upTitle.textContent = CS.episodeCode(v.season, v.episode) + (CS.titles.generic(v.name) ? '' : ' \u00B7 ' + v.name);
        drawNext();
      }).catch(function (e) { CS.log('next episode lookup failed', e && e.message); });
    }

    function cardShown() { return upCard.style.display !== 'none'; }
    /** The card takes the remote when something is about to happen; otherwise the keys keep driving the video. */
    function cardHasRemote() { return cardShown() && (over || settings.autoNext !== false); }

    function drawNext() {
      var d = duration();
      // A file the PC is still converting only has the length made so far: wait until that stands still.
      if (Math.abs(d - knownLength) > 1) { knownLength = d; lengthSince = Date.now(); }
      var left = d - video.currentTime;
      var near = started && d > 120 && pendingSeek === null && left <= UP_NEXT_LEFT && Date.now() - lengthSince > 12000;
      if (!near && !over) nextDismissed = false;
      var show = !!next && (near || over) && !nextDismissed && errorBox.style.display !== 'block';
      if (!show) { hideCard(); return; }
      upTime.textContent = !over && settings.autoNext !== false ? CS.t('Playing in {n}s', { n: Math.max(0, Math.ceil(left)) }) : '';
      upCard.style.display = '';
      var cur = CS.nav.current();
      if (cardHasRemote() && !uiVisible() && !CS.app.modalOpen() && !(cur && upCard.contains(cur))) CS.nav.focus(upPlay);
    }

    function hideCard() {
      if (!cardShown()) return;
      var had = upCard.contains(CS.nav.current());
      upCard.style.display = 'none';
      if (had) CS.nav.focus(playBtn);
    }

    function dismissNext() {
      if (over) { leave(); return; }
      nextDismissed = true;
      hideCard();
    }

    function playNext() {
      if (!alive || !next) return;
      var p = {};
      ['type', 'metaId', 'name', 'poster', 'background', 'year'].forEach(function (k) { p[k] = params[k]; });
      p.videoId = next.id;
      p.season = next.season;
      p.episode = next.episode;
      p.episodeName = next.name;
      p.auto = params.from || {};
      leave();
      // In place of this episode's list, so that Back still goes to the series.
      if (CS.app.topName() === 'sources') CS.app.replace('sources', p); else CS.app.push('sources', p);
    }

    function onEnded() {
      if (!alive) return;
      var d = duration();
      // Far from the end it is a stream that broke off.
      var whole = !d || d - video.currentTime < 60;
      if (!next || nextDismissed || !whole) { leave(); return; }
      if (settings.autoNext !== false) { playNext(); return; }
      over = true;
      clearTimeout(hideTimer);
      node.classList.remove('ui-on'); // the pause at the end brought the controls up
      CS.subtitles.setLift(0);
      drawNext();
    }

    function uiVisible() { return node.classList.contains('ui-on'); }

    /**
     * How much of the picture's height the bottom controls cover (their fade-in top padding counts half): the
     * subtitles sit above them while they show.
     */
    function coveredByControls() {
      var h = video.clientHeight || node.clientHeight;
      if (!bottomBar || !h) return 0;
      var pad = parseFloat(window.getComputedStyle(bottomBar).paddingTop) || 0;
      return Math.max(0, bottomBar.offsetHeight - pad / 2) / h;
    }

    function showUI(focusEl) {
      if (!alive) return; // a late event must not take the focus from the next screen
      node.classList.add('ui-on');
      CS.subtitles.setLift(coveredByControls());
      clearTimeout(hideTimer);
      hideTimer = setTimeout(hideUI, HIDE_AFTER);
      var cur = CS.nav.current();
      if (focusEl) CS.nav.focus(focusEl);
      else if (!cur || !node.contains(cur)) CS.nav.focus(playBtn);
    }

    function hideUI() {
      if (video.paused && started) { hideTimer = setTimeout(hideUI, HIDE_AFTER); return; }
      if (CS.app.modalOpen()) { hideTimer = setTimeout(hideUI, HIDE_AFTER); return; }
      node.classList.remove('ui-on');
      CS.subtitles.setLift(0);
    }

    function togglePlay() {
      if (video.paused) play(); else video.pause();
      showUI();
    }

    function play() {
      if (restartOnPlay) { restart(); return; }
      var p = video.play();
      if (p && p.catch) p.catch(function (e) { CS.log('play() rejected', e && e.message); });
    }

    function duration() { return isFinite(video.duration) ? video.duration : 0; }

    function seekBy(delta) {
      var d = duration();
      var base = pendingSeek !== null ? pendingSeek : video.currentTime;
      var target = Math.max(0, base + delta);
      if (d) target = Math.min(d - 1, target);
      pendingSeek = target;
      drawTime();
      clearTimeout(seekTimer);
      // Collect quick presses into one seek (cheaper for torrents streamed over the LAN).
      seekTimer = setTimeout(function () {
        if (pendingSeek !== null) { try { video.currentTime = pendingSeek; } catch (e) { /* not seekable yet */ } }
        pendingSeek = null;
      }, 450);
      showUI();
    }

    function drawTime() {
      var d = duration();
      var t = pendingSeek !== null ? pendingSeek : video.currentTime;
      timeCur.textContent = CS.formatTime(t);
      timeDur.textContent = d ? CS.formatTime(d) : '--:--';
      var pct = d ? Math.min(100, t / d * 100) : 0;
      barFill.style.width = pct + '%';
      barKnob.style.left = pct + '%';
      try {
        if (d && video.buffered.length) barBuf.style.width = Math.min(100, video.buffered.end(video.buffered.length - 1) / d * 100) + '%';
      } catch (e) { /* no buffered info */ }
    }

    function drawPlayState() { playBtn.textContent = video.paused ? '▶' : '❚❚'; }

    // ---- progress --------------------------------------------------------------------------------------------

    function saveProgress(force) {
      if (params.live) return; // live channels have no resume position
      var now = Date.now();
      if (!started || (!force && now - lastSave < 10000)) return;
      var d = duration();
      if (!d || video.currentTime < 1) return;
      lastSave = now;
      var src = params.source || null;
      if (src && src.kind === 'url') src = { kind: 'url', url: src.url, mime: src.mime || '' };
      CS.store.saveProgress({
        metaId: params.metaId, type: params.type, videoId: params.videoId,
        season: CS.has(params.season) ? params.season : null, episode: CS.has(params.episode) ? params.episode : null,
        name: params.name || '', episodeName: params.episodeName || '',
        poster: params.poster || '', background: params.background || '',
        t: Math.floor(video.currentTime), d: Math.floor(d), source: src, from: params.from || null, hdr: hdrKind
      });
    }

    // ---- tracks ----------------------------------------------------------------------------------------------

    /** A track's own name; "audio_2" is what the PC's ffmpeg calls a rendition, not a name. */
    function trackName(name) { return /^audio_\d+$/.test(name || '') ? '' : name || ''; }

    function audioOptions() {
      var out = [];
      if (hls && hls.audioTracks && hls.audioTracks.length) {
        hls.audioTracks.forEach(function (t, i) {
          var name = trackName(t.name);
          out.push({ label: name || CS.languages.label(CS.languages.nameOf(t.lang)) || CS.t('Track {n}', { n: i + 1 }), lang: t.lang || '',
            selected: hls.audioTrack === i, apply: function () { hls.audioTrack = i; } });
        });
        return out;
      }
      var list = video.audioTracks;
      if (list && list.length) {
        for (var i = 0; i < list.length; i++) {
          (function (idx) {
            var t = list[idx];
            var lang = t.language ? CS.t(CS.languages.nameOf(t.language)) : '';
            var name = trackName(t.label);
            out.push({ label: name || lang || CS.t('Track {n}', { n: idx + 1 }), sub: name && lang ? lang : '', lang: t.language || '',
              selected: t.enabled, apply: function () { for (var j = 0; j < list.length; j++) list[j].enabled = j === idx; } });
          })(i);
        }
      }
      return out;
    }

    function pickAudio() {
      var opts = audioOptions();
      if (opts.length < 2) { CS.toast(opts.length ? CS.t('This video has one audio track') : CS.t('This TV does not list the audio tracks of this video')); return; }
      CS.ui.picker(CS.t('Audio'), opts.map(function (o, i) { return { label: o.label, sub: o.sub, value: i, selected: o.selected }; }), function (i) {
        userPickedAudio = true;
        toSelect = null; // the viewer's own pick: don't check the PC's
        clearTimeout(selectTimer);
        opts[i].apply();
        showUI(audioBtn);
      });
    }

    function nativeTextTracks() {
      var out = [];
      var list = video.textTracks;
      for (var i = 0; list && i < list.length; i++) {
        var t = list[i];
        if (ownTracks.indexOf(t) >= 0) continue;
        if (t.kind !== 'subtitles' && t.kind !== 'captions') continue;
        out.push(t);
      }
      return out;
    }

    function disableAllText() {
      subChoice++;
      var list = video.textTracks;
      for (var i = 0; list && i < list.length; i++) list[i].mode = 'disabled';
      if (hls) hls.subtitleTrack = -1;
    }

    function subtitleOptions() {
      var out = [{ label: CS.t('Off'), apply: function () { disableAllText(); }, selected: true, lang: '' }];
      var any = false;
      if (hls && hls.subtitleTracks && hls.subtitleTracks.length) {
        hls.subtitleTracks.forEach(function (t, i) {
          var sel = hls.subtitleTrack === i;
          any = any || sel;
          out.push({ label: t.name || CS.t(CS.languages.nameOf(t.lang)), sub: CS.t('In the stream'), lang: t.lang || '', selected: sel,
            apply: function () { disableAllText(); hls.subtitleTrack = i; hls.subtitleDisplay = true; } });
        });
      } else {
        nativeTextTracks().forEach(function (t) {
          var sel = t.mode === 'showing';
          any = any || sel;
          out.push({ label: t.label || CS.t(CS.languages.nameOf(t.language)) || CS.t('Subtitles'), sub: CS.t('In the stream'), lang: t.language || '',
            selected: sel, apply: function () { disableAllText(); t.mode = 'showing'; CS.subtitles.placeTrack(t); } });
        });
      }
      externalSubs.forEach(function (s) {
        var sel = !!(s.track && s.track.mode === 'showing');
        any = any || sel;
        out.push({ label: s.label, sub: s.source, lang: s.lang, selected: sel, failed: s.message, apply: function (auto) { showExternal(s, auto === true); } });
      });
      out[0].selected = !any;
      return out;
    }

    function pickSubtitles() {
      var opts = subtitleOptions();
      CS.ui.picker(CS.t('Subtitles'), opts.map(function (o, i) { return { label: o.label, sub: o.sub, value: i, selected: o.selected }; }), function (i) {
        userPickedSub = true;
        opts[i].apply();
        showUI(subBtn);
      });
    }

    var subChoice = 0; // goes up with every subtitle choice: a slow download must not override a later one
    async function showExternal(s, auto) {
      disableAllText();
      var choice = subChoice;
      if (!s.track) {
        var src;
        try {
          src = await CS.subtitles.vttBlobUrl(s.url, auto);
        } catch (e) {
          if (e.message === CS.subtitles.MESSAGE_ONLY) {
            s.message = true;
            if (alive && choice === subChoice) { userPickedSub = false; autoSubtitle(); }
            return;
          }
          CS.log('subtitle fetch failed, trying the URL directly', e.message);
          src = s.url;
        }
        if (!alive || choice !== subChoice || s.track) {
          if (src !== s.url) URL.revokeObjectURL(src);
          return;
        }
        if (src !== s.url) blobUrls.push(src);
        var trackEl = el('track', { kind: 'subtitles', label: s.label, srclang: s.code || '', src: src });
        video.appendChild(trackEl);
        s.el = trackEl;
        s.track = trackEl.track;
        ownTracks.push(s.track);
        trackEl.addEventListener('error', function () { if (!auto) CS.toast(CS.t('Could not load these subtitles')); });
      }
      disableAllText();
      s.track.mode = 'showing';
      CS.subtitles.placeTrack(s.track);
    }

    function addExternal(list, source) {
      var counts = {};
      externalSubs.forEach(function (s) { counts[s.langName] = (counts[s.langName] || 0) + 1; });
      list.forEach(function (s) {
        if (!s || !s.url || externalSubs.some(function (e) { return e.url === s.url; })) return;
        var langName = CS.languages.nameOf(s.lang) || CS.t('Unspecified');
        counts[langName] = (counts[langName] || 0) + 1;
        var codes = langName;
        externalSubs.push({
          lang: s.lang || '', langName: langName, url: s.url, source: s.source || source,
          code: /^[a-z]{2,3}$/i.test(s.lang || '') ? s.lang.toLowerCase() : '',
          label: CS.t(codes) + (counts[langName] > 1 ? ' ' + counts[langName] : ''), track: null
        });
      });
      // Preferred language first.
      var pref = settings.subtitleLanguage;
      externalSubs.sort(function (a, b) {
        var pa = a.langName === pref ? 0 : 1, pb = b.langName === pref ? 0 : 1;
        return pa - pb;
      });
      autoSubtitle();
    }

    function autoSubtitle() {
      var pref = settings.subtitleLanguage;
      if (!alive || !pref || userPickedSub || !started) return;
      var opts = subtitleOptions();
      if (opts.some(function (o, i) { return i > 0 && o.selected && CS.languages.matches(o.lang, pref); })) return;
      for (var i = 1; i < opts.length; i++) {
        if (!opts[i].failed && CS.languages.matches(opts[i].lang, pref)) { opts[i].apply(true); userPickedSub = true; return; }
      }
    }

    /** Turns on the track the PC named, once the file lists all its tracks; then checks that it took. */
    function selectNamed() {
      var want = toSelect, list = video.audioTracks;
      if (!alive || !want || !list || list.length !== want.tracks) return;
      var named = list[want.track].language, lang = want.language;
      // A track list in another order than the file's: better repackaged than the wrong language.
      if (named && lang && named !== 'und' && CS.languages.nameOf(named) !== CS.languages.nameOf(lang)) return;
      try {
        for (var i = 0; i < list.length; i++) list[i].enabled = i === want.track;
      } catch (e) { return; }
      clearTimeout(selectTimer);
      selectTimer = setTimeout(function () {
        if (!alive || toSelect !== want) return;
        for (var j = 0; j < list.length; j++) if (!!list[j].enabled !== (j === want.track)) { cannotSwitch(); return; }
        toSelect = null;
        userPickedAudio = true;
      }, SWITCH_CHECK);
    }

    /** This player didn't switch: once, the PC sends a stream that plays the wanted track by itself. */
    function cannotSwitch() {
      if (!alive || !toSelect || repackage) return;
      toSelect = null;
      repackage = true;
      restart();
    }

    function autoAudio() {
      var pref = settings.audioLanguage;
      if (!alive || !pref || userPickedAudio || toSelect) return;
      var opts = audioOptions();
      if (opts.length < 2) return;
      for (var i = 0; i < opts.length; i++) {
        if (CS.languages.matches(opts[i].lang, pref)) { if (!opts[i].selected) opts[i].apply(); userPickedAudio = true; return; }
      }
    }

    // ---- loading ----------------------------------------------------------------------------------------------

    /** Lets go of the current stream; the added subtitle tracks stay. */
    function detach() {
      toSelect = null;
      clearTimeout(selectTimer);
      try { if (hls) hls.destroy(); } catch (e) { /* ignore */ }
      hls = null;
      try {
        video.removeAttribute('src');
        Array.prototype.slice.call(video.querySelectorAll('source')).forEach(function (s) { video.removeChild(s); });
        video.load();
      } catch (e) { /* ignore */ }
    }

    function restart() {
      var at = pendingSeek !== null ? pendingSeek : video.currentTime;
      if (at > 0) startAt = at;
      clearTimeout(seekTimer);
      pendingSeek = null;
      longPaused = false;
      restartOnPlay = false;
      pausedAt = 0;
      detach();
      loadingText.textContent = CS.t('Loading…');
      start();
    }

    function fail(msg) {
      if (!alive) return;
      // The PC ends a stream nobody has used for 15 minutes: after a long pause, start it again where it was, once.
      // Still paused: not before Play is pressed.
      if (resolved && resolved.stream !== undefined) {
        if (pausedAt && Date.now() - pausedAt > LONG_PAUSE) { restartOnPlay = true; return; }
        if (longPaused) { restart(); return; }
      }
      loading.style.display = 'none';
      CS.clear(errorBox);
      errorBox.appendChild(el('h2', { text: CS.t('Playback failed') }));
      errorBox.appendChild(el('p', { text: msg }));
      errorBox.appendChild(CS.ui.button(CS.t('Back'), function () { CS.app.back(); }, 'primary'));
      errorBox.style.display = 'block';
      hideCard();
      node.classList.remove('ui-on');
      ui.style.display = 'none'; // its buttons can't take the focus under the message
      CS.subtitles.setLift(0);
      CS.nav.focusFirst(errorBox.querySelector('.focusable'));
    }

    /** The video file name at the end of a stream URL ("…/Movie.2019.1080p.WEB-DL.mkv"), or ''. */
    function fileNameOf(url) {
      try {
        var path = decodeURIComponent(String(url || '').split(/[?#]/)[0]);
        var last = path.substring(path.lastIndexOf('/') + 1);
        return last.length > 8 && /\.(mkv|mp4|avi|m4v|webm|mov)$/i.test(last) ? last : '';
      } catch (e) { return ''; }
    }

    var subtitlesAsked = false;
    /** The add-ons' subtitles, once: for the playing file (its name) as soon as the stream is known. */
    function askSubtitles(url) {
      if (subtitlesAsked) return;
      subtitlesAsked = true;
      CS.api.addons.subtitles(params.type, params.videoId, fileNameOf(url)).then(function (list) {
        if (alive) addExternal(list, CS.t('Add-on'));
      });
    }

    function attach(r) {
      var url = r.url;
      askSubtitles(url);
      var wantHls = isHls(url, r.mime);
      var nativeHls = !!video.canPlayType('application/vnd.apple.mpegurl');
      if (wantHls && !nativeHls && window.Hls && Hls.isSupported()) {
        // An HLS stream with HDR and SDR variants: the HDR one on an HDR TV (its player shows it in HDR), the SDR one
        // on an SDR TV; the TV doesn't say -> hls.js decides. Full resolution always (the TV's processor upscales).
        var hdrTv = CS.display.caps().hdr;
        // Converted audio is a playlist that is still being written: hls.js would take it for live and start at its
        // newest end.
        var hlsConfig = { enableWorker: true, startPosition: startAt > 0 ? startAt : r.converted ? 0 : -1, maxBufferLength: 30,
          capLevelToPlayerSize: false };
        if (hdrTv !== null) hlsConfig.videoPreference = { preferHDR: hdrTv };
        hls = new Hls(hlsConfig);
        var netErrors = 0, lastNetError = 0, mediaRecoveries = [];
        // Data flowing again for a while: earlier blips no longer count (a live channel runs for hours).
        hls.on(Hls.Events.FRAG_BUFFERED, function () { if (netErrors && Date.now() - lastNetError > 30000) netErrors = 0; });
        hls.on(Hls.Events.ERROR, function (ev, data) {
          if (!data || !data.fatal) return;
          // Retry a network error a few times, then stop: a channel server that blocks browsers (no CORS) fails
          // the same way forever, and the player sat on its spinner.
          if (data.type === Hls.ErrorTypes.NETWORK_ERROR) lastNetError = Date.now();
          if (data.type === Hls.ErrorTypes.NETWORK_ERROR && ++netErrors <= 3) {
            setTimeout(function () {
              if (!alive || !hls) return;
              // startLoad() asks for nothing when the playlist itself never arrived.
              if (/^manifest/.test(data.details)) hls.loadSource(url); else hls.startLoad();
            }, 1500);
            return;
          }
          if (data.type === Hls.ErrorTypes.NETWORK_ERROR) {
            fail(params.live && !r.viaPc
              ? CS.t('This channel\'s server doesn\'t let browsers play it. Connect CosmiStream on your PC (Settings \u2192 Streaming) and it plays through the PC.')
              : CS.t('The stream could not be played') + ' (' + (data.details || 'network') + ')');
            return;
          }
          if (data.type === Hls.ErrorTypes.MEDIA_ERROR) {
            // Three recoveries a minute; a stream that keeps breaking the decoder is given up on.
            var now = Date.now();
            mediaRecoveries = mediaRecoveries.filter(function (t) { return now - t < 60000; });
            if (mediaRecoveries.push(now) <= 3) { hls.recoverMediaError(); return; }
            hls.stopLoad();
          }
          fail(CS.t('The stream could not be played') + ' (' + (data.details || 'hls') + ')');
        });
        hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, autoAudio);
        hls.on(Hls.Events.SUBTITLE_TRACKS_UPDATED, function () { setTimeout(autoSubtitle, 0); });
        hls.subtitleDisplay = false;
        hls.loadSource(url);
        hls.attachMedia(video);
        hls.on(Hls.Events.MANIFEST_PARSED, function () { play(); });
        hls.on(Hls.Events.LEVEL_SWITCHED, function (ev, data) {
          var level = hls && hls.levels[data.level];
          if (!level) return;
          var codec = level.videoCodec || '';
          if (/^(dvh1|dvhe|dva1|dvav|dav1)/.test(codec)) hdrKind = 'dv';
          else if (level.videoRange === 'HLG') hdrKind = 'hlg';
          else if (level.videoRange === 'PQ') hdrKind = hdrKind === 'dv' || hdrKind === 'hdr10plus' ? hdrKind : 'hdr10';
          else if (level.attrs && level.attrs['VIDEO-RANGE'] === 'SDR') hdrKind = '';
          CS.display.drawBadge(hdrBadge, hdrKind);
        });
      } else {
        if (r.mime && !wantHls) {
          // A type the TV refuses is reported on the <source>, not on the video: let the player look at the file
          // itself then, whose errors do arrive (below).
          var typed = el('source', { src: url, type: r.mime });
          typed.addEventListener('error', function () {
            if (!alive || typed.parentNode !== video) return;
            video.removeChild(typed);
            video.src = url;
            play();
          });
          video.appendChild(typed);
          video.load();
        } else {
          video.src = url;
        }
        play();
      }
    }

    video.addEventListener('loadedmetadata', function () {
      if (!alive) return;
      var converted = !!(resolved && resolved.converted); // the TV's own HLS player also starts those at the end
      if ((startAt > 0 || converted) && !hls) { try { video.currentTime = startAt > 0 ? startAt : 0; } catch (e) { /* later */ } }
      drawTime();
      if (toSelect) {
        selectTimer = setTimeout(cannotSwitch, SWITCH_WAIT);
        selectNamed();
      }
      autoAudio();
      setTimeout(autoSubtitle, 300);
    });
    video.addEventListener('playing', function () {
      if (!alive) return;
      if (!started) {
        started = true;
        if (CS.nav.current() === loadingBack) CS.nav.focus(playBtn);
        showUI();
        autoSubtitle();
      }
      loading.style.display = 'none';
      CS.platform.setScreenSaver(false);
      drawPlayState();
    });
    video.addEventListener('waiting', function () { if (started) { loadingText.textContent = CS.t('Buffering…'); loading.style.display = ''; } });
    video.addEventListener('canplay', function () { if (started) loading.style.display = 'none'; });
    video.addEventListener('pause', function () {
      if (!alive) return;
      pausedAt = Date.now();
      drawPlayState(); saveProgress(true); CS.platform.setScreenSaver(true); showUI();
    });
    video.addEventListener('play', function () {
      over = false; // played again from the card
      if (pausedAt && Date.now() - pausedAt > LONG_PAUSE) longPaused = true;
      pausedAt = 0;
      drawPlayState();
    });
    video.addEventListener('timeupdate', function () { if (pendingSeek === null) drawTime(); drawNext(); saveProgress(false); });
    video.addEventListener('progress', drawTime);
    video.addEventListener('ended', onEnded);
    video.addEventListener('error', function () {
      if (hls || !alive) return; // hls.js reports its own errors
      if (toSelect && !started) { cannotSwitch(); return; } // the file's own first track may be what it chokes on
      var err = video.error;
      var codes = { 1: 'aborted', 2: 'network', 3: 'decode', 4: 'format not supported' };
      fail(CS.t('The stream could not be played') + (err ? ' (' + (codes[err.code] || err.code) + ')' : ''));
    });
    if (video.textTracks && video.textTracks.addEventListener) {
      video.textTracks.addEventListener('addtrack', function () { setTimeout(autoSubtitle, 0); });
    }
    if (video.audioTracks && video.audioTracks.addEventListener) {
      video.audioTracks.addEventListener('addtrack', function () { setTimeout(function () { selectNamed(); autoAudio(); }, 0); });
    }

    function onVisibility() { if (document.hidden && !video.paused) video.pause(); }
    document.addEventListener('visibilitychange', onVisibility);

    function start() {
      var onError = errorBox.contains(CS.nav.current());
      errorBox.style.display = 'none';
      ui.style.display = '';
      loading.style.display = '';
      if (onError) CS.nav.focus(loadingBack); // the message's Back goes away with it
      stream = null; // a new start replaces the old stream on the PC by itself
      var forced = repackage;
      resolve(params.source, function (status) { if (alive) loadingText.textContent = CS.t(status); },
      function () { return alive; }, startAt, function (n) { stream = n; }, forced).then(function (r) {
        if (!alive) { CS.api.server.stop(r.stream); return; } // arrived after leaving
        stream = r.stream === undefined ? null : r.stream;
        resolved = r;
        toSelect = forced ? null : r.select || null;
        addExternal(r.subtitles || [], 'CosmiStream');
        attach(r);
      }).catch(function (e) {
        if (!alive) return;
        if (e && e.needsPin) {
          // Wrong or missing PIN: ask for it and try again.
          fail(e.message || CS.t('Enter the PIN shown on your PC'));
          CS.ui.pinPrompt(e.message, function () { if (alive) start(); });
          return;
        }
        if (e && e.gone && params.source && params.source.kind === 'server') {
          // The PC restarted since (its source ids last as long as it runs). The position is saved with the title.
          var again = {};
          Object.keys(params).forEach(function (k) { if (k !== 'source' && k !== 'sourceLabel' && k !== 'sourceKind' && k !== 'hdr') again[k] = params[k]; });
          CS.toast(CS.t('This source is no longer on the PC. Choose one again.'), 4000);
          // In place of the list that named it, not on top of it.
          CS.app.pop();
          if (CS.app.topName() === 'sources') CS.app.replace('sources', again);
          else CS.app.push('sources', again);
          return;
        }
        fail(e.message || String(e));
      });
    }
    start();

    // No stream after a while (a slow source): ask without the file name.
    setTimeout(function () { if (alive) askSubtitles(null); }, 20000);

    // ---- keys -------------------------------------------------------------------------------------------------

    function onKey(name) {
      if (errorBox.style.display === 'block') return false;
      switch (name) {
        case 'PLAY_PAUSE': togglePlay(); return true;
        case 'PLAY': play(); showUI(); return true;
        case 'PAUSE': video.pause(); showUI(); return true;
        case 'STOP': leave(); return true;
        case 'FAST_FORWARD': seekBy(30); return true;
        case 'REWIND': seekBy(-30); return true;
        case 'BACK': return false;
        default: break;
      }
      if (!uiVisible() && cardHasRemote()) {
        if (name === 'ENTER') return false; // the focused button of the card
        if (name === 'LEFT' || name === 'RIGHT') { CS.nav.focus(CS.nav.current() === upPlay ? upCancel : upPlay); return true; }
        if (name === 'UP' || name === 'DOWN') { if (!over) showUI(playBtn); return true; }
        return false;
      }
      if (!uiVisible()) {
        if (name === 'LEFT') { seekBy(-SEEK_STEP); CS.nav.focus(bar); return true; }
        if (name === 'RIGHT') { seekBy(SEEK_STEP); CS.nav.focus(bar); return true; }
        if (name === 'ENTER') {
          if (!started) return false; // still loading: OK is for the Back button on screen
          togglePlay();
          return true;
        }
        if (name === 'UP' || name === 'DOWN') { showUI(playBtn); return true; }
        return false;
      }
      showUI();
      if (CS.nav.current() === bar) {
        if (name === 'LEFT') { seekBy(-SEEK_STEP); return true; }
        if (name === 'RIGHT') { seekBy(SEEK_STEP); return true; }
        if (name === 'ENTER') { togglePlay(); return true; }
      }
      return false;
    }

    return {
      el: node,
      nav: false,
      initialFocus: function () { return started ? playBtn : loadingBack; },
      onKey: onKey,
      onBack: function () {
        if (uiVisible() && started && !video.paused && errorBox.style.display !== 'block') { node.classList.remove('ui-on'); CS.subtitles.setLift(0); return true; }
        if (cardShown() && !over) { dismissNext(); return true; }
        return false;
      },
      onHide: function () { video.pause(); },
      destroy: function () {
        saveProgress(true);
        alive = false;
        CS.subtitles.setLift(0);
        clearTimeout(hideTimer);
        clearTimeout(seekTimer);
        document.removeEventListener('visibilitychange', onVisibility);
        CS.platform.setScreenSaver(true);
        while (video.querySelector('track')) video.removeChild(video.querySelector('track'));
        detach();
        CS.api.server.stop(stream); // the PC stops torrenting / converting (also while still starting)
        stream = null;
        blobUrls.forEach(function (u) { try { URL.revokeObjectURL(u); } catch (e) { /* ignore */ } });
      }
    };
  };
})();
