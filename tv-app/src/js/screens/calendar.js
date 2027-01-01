/*
 * CosmiStream TV - Calendar: when the episodes of the followed series air, a month at a time.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  var shows = {};        // series id -> its dated episodes, for this run of the app
  var ADD_ICON = '<svg viewBox="0 0 24 24"><path fill="currentColor" d="M19 4h-1V2h-2v2H8V2H6v2H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6a2 2 0 0 0-2-2zm0 16H5V9h14v11zm-8-9h2v2.5h2.5v2H13V18h-2v-2.5H8.5v-2H11z"/></svg>';
  var shownMonth = null; // {y, m}: kept while the app runs, as the details page opens on top or after a tab change

  function dayKey(y, m, d) { return y * 10000 + (m + 1) * 100 + d; }
  function keyOf(date) { return dayKey(date.getFullYear(), date.getMonth(), date.getDate()); }

  /** Followed series, like on the PC: the Library and everything with a saved position. */
  function followed() {
    var ids = {};
    CS.store.library().forEach(function (m) { if (m.type === 'series') ids[m.id] = true; });
    var all = CS.store.progressAll();
    Object.keys(all).forEach(function (k) { if (all[k] && all[k].type === 'series') ids[all[k].metaId || k] = true; });
    return Object.keys(ids).filter(function (id) { return /^tt\d+$/.test(id); });
  }

  /** An episode's day and time here. Midnight UTC means only the day is known: it stays that day in every time zone. */
  function dated(meta) {
    return (meta.videos || []).map(function (v) {
      var at = new Date(v.released || v.firstAired || '');
      if (isNaN(at.getTime()) || !(v.season > 0)) return null;
      var timeKnown = at.getUTCHours() + at.getUTCMinutes() + at.getUTCSeconds() > 0;
      return {
        id: meta.id, show: meta.name || '', poster: meta.poster || '', season: v.season, episode: CS.has(v.episode) ? v.episode : v.number,
        name: v.name || v.title || '', still: v.thumbnail || '', timeKnown: timeKnown, at: at,
        day: timeKnown ? keyOf(at) : dayKey(at.getUTCFullYear(), at.getUTCMonth(), at.getUTCDate())
      };
    }).filter(Boolean);
  }

  function capital(s) { return s.charAt(0).toLocaleUpperCase(CS.i18n.current()) + s.slice(1); }
  function format(date, opts) { return capital(date.toLocaleDateString(CS.i18n.current(), opts)); }
  function two(n) { return (n < 10 ? '0' : '') + n; }

  /** Google Calendar's "new event" page for an episode: an hour from its start, or the whole day without a time. */
  function googleUrl(e, title) {
    function stamp(t) { return new Date(t).toISOString().replace(/[-:]|\.\d+/g, ''); }
    var t = e.at.getTime(), dates = e.timeKnown ? stamp(t) + '/' + stamp(t + 3600000)
      : stamp(t).slice(0, 8) + '/' + stamp(t + 86400000).slice(0, 8);
    return 'https://calendar.google.com/calendar/render?action=TEMPLATE&text=' + encodeURIComponent(title) + '&dates=' + dates;
  }

  /** A TV has no calendar of its own: the phone opens the event from a QR code. */
  function showModal(title, children) {
    var close = CS.ui.button(CS.t('Close'), function () { CS.app.closeModal(); }, 'primary');
    CS.app.openModal(el('div.picker.qr-modal', null, [el('h2.picker-title', { text: title })].concat(children, close)), close);
  }
  function addToOwn(e, title) {
    showModal(CS.t('Add to your calendar'), [
      el('div.qr-event', { text: title }),
      CS.qr.canvas(googleUrl(e, title)),
      el('div.qr-note', { text: CS.t('Scan with your phone to add this episode to Google Calendar.') })
    ]);
  }

  function upcoming(e) { return e.timeKnown ? e.at > new Date() : e.day >= keyOf(new Date()); }

  /** All of them don't fit in a code, and this app can't serve a file: the PC does. */
  function addAll(ids) {
    var body = el('div.qr-body', null, el('div.qr-note', { text: CS.t('Loading episodes\u2026') }));
    showModal(CS.t('Add all upcoming episodes to your calendar'), [body]);
    function say(text) { CS.clear(body).appendChild(el('div.qr-note', { text: text })); }
    CS.api.server.ready().then(function (there) {
      if (!there) {
        say(CS.t('To add the whole calendar from this TV, connect CosmiStream on your PC (Settings \u2192 Streaming).'));
        return;
      }
      return CS.api.server.calendar(ids).then(function (url) {
        CS.clear(body);
        body.appendChild(CS.qr.canvas(url));
        body.appendChild(el('div.qr-note', { text: CS.t('Scan with your phone on the same Wi-Fi, then open the file in your calendar app. Keep this open until then.') }));
      });
    }).catch(function (e) { say(e.message); });
  }

  CS.screens.calendar = function () {
    var alive = true, loading = 0, redrawTimer = null;
    var now = new Date(), today = keyOf(now);
    if (!shownMonth) shownMonth = { y: now.getFullYear(), m: now.getMonth() };
    var picked = null, byDay = {}, cells = {};
    var node = el('div.calendar');
    var monthName = el('div.cal-month');
    // From the episodes, back to the day they belong to: the nearest one would be picked instead.
    var weeks = el('div.cal-weeks', { 'data-group': 'cal-days', 'data-remember': '' });
    var note = el('div.cal-note');
    var dayPanel = el('div.cal-day.vscroll', { 'data-group': 'cal-list', 'data-pad': '20' });
    var prev = CS.ui.button('\u2039', function () { go(-1); }, 'cal-arrow');
    var next = CS.ui.button('\u203A', function () { go(1); }, 'cal-arrow');
    var back = CS.ui.button(CS.t('Back to this month'), function () {
      var d = new Date();
      shownMonth = { y: d.getFullYear(), m: d.getMonth() };
      picked = null;
      draw();
      CS.nav.focusFirst(cells[picked]);
    });
    var all = CS.ui.button(CS.t('Add to your calendar'), function () { addAll(toCome()); });
    all.classList.add('cal-all');
    all.insertBefore(el('span.cal-all-icon', { html: ADD_ICON }), all.firstChild);
    all.setAttribute('aria-label', CS.t('Add all upcoming episodes to your calendar'));
    var head = el('div.cal-head', { 'data-group': 'cal-head' }, [prev, monthName, next, back, all]);

    /** The followed series with episodes still to come. */
    function toCome() { return followed().filter(function (id) { return (shows[id] || []).some(upcoming); }); }

    function go(step) {
      var d = new Date(shownMonth.y, shownMonth.m + step, 1);
      shownMonth = { y: d.getFullYear(), m: d.getMonth() };
      picked = null;
      draw();
    }

    function open(e) {
      CS.app.push('details', { type: 'series', id: e.id, name: e.show, poster: e.poster, season: e.season, episode: e.episode });
    }

    function episodeRow(e) {
      var title = el('div.cal-show'), img = el('img', { alt: '' });
      if (e.still || e.poster) CS.lazy(img, e.still || e.poster);
      if (e.still && e.poster) img.addEventListener('error', function once() { img.removeEventListener('error', once); img.src = e.poster; });
      CS.titles.show(e.id, e.show, function (t) { title.textContent = t; });
      var name = CS.titles.generic(e.name) || /^tba$/i.test(e.name) ? '' : e.name;
      var time = e.timeKnown ? two(e.at.getHours()) + ':' + two(e.at.getMinutes()) : CS.t('TBA');
      var row = CS.ui.focusable(el('div.cal-ep', null, [
        el('div.cal-still', null, img),
        el('div.cal-ep-text', null, [
          el('div.cal-code', { text: CS.episodeCode(e.season, e.episode) }), title,
          el('div.cal-name', { text: [name, time].filter(Boolean).join(' \u00B7 ') })
        ])
      ]), function () { open(e); });
      if (!upcoming(e)) return row;
      var add = CS.ui.focusable(el('div.cal-add', { role: 'button', 'aria-label': CS.t('Add to your calendar'), html: ADD_ICON }),
        function () { addToOwn(e, [(title.textContent || e.show) + ' ' + CS.episodeCode(e.season, e.episode), name].filter(Boolean).join(' \u00B7 ')); });
      return el('div.cal-row', null, [row, add]);
    }

    function drawDay() {
      CS.clear(dayPanel);
      var date = new Date(Math.floor(picked / 10000), Math.floor(picked / 100) % 100 - 1, picked % 100);
      dayPanel.appendChild(el('div.cal-day-name', { text: format(date, { weekday: 'long', day: 'numeric', month: 'long' }) }));
      var list = byDay[picked] || [];
      if (!list.length) {
        dayPanel.appendChild(el('div.cal-none', { text: CS.t(loading ? 'Loading episodes\u2026' : 'No episodes on this day.') }));
      }
      list.forEach(function (e) { dayPanel.appendChild(episodeRow(e)); });
    }

    function pick(key) {
      if (key === picked) return;
      if (cells[picked]) cells[picked].classList.remove('picked');
      picked = key;
      if (cells[picked]) { cells[picked].classList.add('picked'); weeks.__last = cells[picked]; }
      drawDay();
    }

    function cellFor(y, m, d) {
      var key = dayKey(y, m, d), list = byDay[key] || [];
      var poster = list.filter(function (e) { return e.poster; })[0];
      var children = [];
      if (poster) { var img = el('img.cal-art', { alt: '' }); CS.lazy(img, poster.poster); children.push(img); }
      children.push(el('span.cal-num', { text: String(d) }));
      if (list.length > 1) children.push(el('span.cal-count', { text: String(list.length) }));
      var cell = CS.ui.focusable(el('div.cal-cell' + (key === today ? '.today' : '') + (list.length ? '.has' : ''), null, children),
        function () {
          pick(key);
          var first = dayPanel.querySelector('.focusable');
          if (first) CS.nav.focus(first);
        }, function () { pick(key); });
      cell.__day = key;
      cells[key] = cell;
      return cell;
    }

    function draw() {
      var cur = CS.nav.current(), focusedDay = cur && weeks.contains(cur) ? cur.__day : null;
      var inList = cur && dayPanel.contains(cur) ? [].indexOf.call(dayPanel.querySelectorAll('.focusable'), cur) : -1;
      var y = shownMonth.y, m = shownMonth.m, ids = followed();
      if (!ids.length) { drawEmpty(); return; }
      byDay = {};
      ids.forEach(function (id) { (shows[id] || []).forEach(function (e) { (byDay[e.day] = byDay[e.day] || []).push(e); }); });
      Object.keys(byDay).forEach(function (k) {
        byDay[k].sort(function (a, b) { return a.show.localeCompare(b.show) || a.season - b.season || a.episode - b.episode; });
      });
      var days = new Date(y, m + 1, 0).getDate(), thisMonth = Math.floor(today / 100) === y * 100 + m + 1;
      if (!picked || Math.floor(picked / 100) !== y * 100 + m + 1) {
        picked = thisMonth ? today : null;
        for (var i = 1; i <= days && !picked; i++) if (byDay[dayKey(y, m, i)]) picked = dayKey(y, m, i);
        if (!picked) picked = dayKey(y, m, 1);
      }
      monthName.textContent = format(new Date(y, m, 1), { month: 'long' }) + ' ' + y;
      back.style.display = thisMonth ? 'none' : '';
      all.style.display = loading || !toCome().length ? 'none' : '';
      note.textContent = loading ? CS.t(Object.keys(byDay).length ? 'Loading more episodes\u2026' : 'Loading episodes\u2026') : '';

      CS.clear(weeks);
      cells = {};
      var names = el('div.cal-week.names');
      // 5 January 2026 is a Monday.
      for (var n = 0; n < 7; n++) names.appendChild(el('div.cal-wd', { text: format(new Date(2026, 0, 5 + n), { weekday: 'short' }) }));
      weeks.appendChild(names);
      var lead = (new Date(y, m, 1).getDay() + 6) % 7;
      for (var at = 0; at < lead + days; at += 7) {
        var line = el('div.cal-week');
        for (var c = at; c < at + 7; c++) {
          line.appendChild(c < lead || c >= lead + days ? el('div.cal-blank') : cellFor(y, m, c - lead + 1));
        }
        weeks.appendChild(line);
      }
      cells[picked].classList.add('picked');
      weeks.__last = cells[picked];
      drawDay();
      if (focusedDay && cells[focusedDay]) CS.nav.focus(cells[focusedDay]);
      else if (inList >= 0) CS.nav.focusFirst(dayPanel.querySelectorAll('.focusable')[inList] || cells[picked]);
    }

    function drawEmpty() {
      CS.clear(node).appendChild(el('div.cal-empty', null, [
        el('div.browse-empty', { text: CS.t('Add series to your Library to see their episodes here.') }),
        CS.ui.button(CS.t('Browse series'), function () { CS.app.resetTo('search'); })
      ]));
    }

    function build() {
      if (!followed().length) { drawEmpty(); return; }
      CS.clear(node);
      node.appendChild(el('div.cal-main', null, [head, weeks, note]));
      node.appendChild(dayPanel);
      load();
      draw();
    }

    /** Reads the series not read yet, three at a time; one that failed is asked again when the screen is next opened. */
    function load() {
      var todo = followed().filter(function (id) { return !shows[id]; });
      if (loading || !todo.length) return;
      loading = todo.length;
      function one() {
        var id = todo.shift();
        if (!id || !alive) return;
        CS.api.cinemeta.meta('series', id).then(function (meta) { shows[id] = dated(meta); }, function (e) { CS.log('calendar', id, e.message); })
          .then(function () {
            loading--;
            if (!alive) return;
            if (!loading) { clearTimeout(redrawTimer); redrawTimer = null; redraw(); }
            else if (!redrawTimer) redrawTimer = setTimeout(redraw, 1500);
            one();
          });
      }
      one(); one(); one();
    }

    function redraw() {
      redrawTimer = null;
      if (alive && node.style.display !== 'none') draw();
    }

    build();
    return {
      el: node,
      initialFocus: function () { return cells[picked] || node.querySelector('.focusable'); },
      onShow: function (returning) { if (returning) build(); },
      destroy: function () { alive = false; clearTimeout(redrawTimer); }
    };
  };
})();
