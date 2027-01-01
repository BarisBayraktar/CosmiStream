/*
 * CosmiStream TV - Settings: UI language, CosmiStream on the LAN, add-ons, preferred audio / subtitle languages.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  var savedPage = 'interface';

  CS.screens.settings = function () {
    var lastPage = null;
    var content = el('div.settings.vscroll', { 'data-pad': '120' });
    var node = el('div.settings-screen', null, [content]);
    var alive = true;

    function section(title, hint, body) {
      return el('section.set-section', { 'data-scroll-anchor': '' }, [
        el('h2.set-title', { text: title }),
        hint ? el('p.set-hint', { text: hint }) : null
      ].concat(body));
    }

    // ---- UI language ---------------------------------------------------------------------------------------
    var uiChips = CS.ui.chips(function (code) {
      CS.store.setSetting('uiLanguage', code);
      CS.i18n.init();
      CS.app.rebuildChrome();
      CS.app.resetTo('settings');
    }, 'ui-lang');
    uiChips.set([{ key: 'auto', label: CS.t('Automatic') }].concat(CS.i18n.LANGUAGES.map(function (l) {
      return { key: l.code, label: l.name };
    })), CS.store.settings().uiLanguage);

    // ---- server -------------------------------------------------------------------------------------------
    var serverStatus = el('div.set-status');
    var serverField = CS.ui.textField({
      placeholder: '192.168.1.20:11475',
      value: CS.store.settings().server || CS.store.settings().lastServerHost || '',
      onSubmit: function () { connect(); }
    });
    var pinField = CS.ui.textField({ type: 'tel', placeholder: CS.t('PIN'), value: '', onSubmit: function () { connect(); } });
    pinField.classList.add('pin-input');
    pinField.setAttribute('maxlength', '6');
    var connectBtn = CS.ui.button(CS.t('Connect'), connect, 'primary');
    var forgetBtn = CS.ui.button(CS.t('Forget'), function () {
      CS.api.server.disconnect();
      serverField.value = '';
      pinField.value = '';
      drawServer();
    });

    function drawServer(msg) {
      var info = CS.api.server.info();
      if (msg) serverStatus.textContent = msg;
      else if (info) {
        serverStatus.textContent = CS.t('Connected to {name}', { name: info.name || 'CosmiStream' }) + ' · ' + CS.api.server.base()
          + (info.version ? ' · ' + info.version : '');
      } else if (CS.api.server.isConnecting()) serverStatus.textContent = CS.t('Connecting…');
      else serverStatus.textContent = CS.t('Not connected');
      serverStatus.className = 'set-status' + (info ? ' ok' : '');
      if (info && CS.api.server.needsPin()) {
        serverStatus.textContent += ' \u00B7 ' + CS.t('Enter the PIN shown on your PC');
        serverStatus.className = 'set-status';
      }
    }

    function connect() {
      var v = serverField.value.trim();
      if (!v) { drawServer(CS.t('Enter the address of the PC running CosmiStream')); return; }
      var pin = pinField.value.replace(/\D/g, '');
      if (pin) CS.api.server.setPin(pin);
      drawServer(CS.t('Connecting…'));
      CS.api.server.connect(v).then(function () {
        if (alive) { if (!CS.api.server.needsPin()) pinField.value = ''; drawServer(); }
      }).catch(function (e) {
        if (alive) drawServer(CS.t('Could not reach the server') + ' (' + e.message + ')');
      });
    }
    function onServer() { if (alive) drawServer(); }
    CS.api.server.onChange(onServer);
    drawServer();

    // ---- add-ons --------------------------------------------------------------------------------------------
    var addonList = el('div.addon-list', { 'data-group': 'addons' });
    var addonStatus = el('div.set-status');
    var addonField = CS.ui.textField({ placeholder: 'https://…/manifest.json', onSubmit: function () { addAddon(); } });

    function drawAddons() {
      // The redraw (names arriving) must not lose the focus on a Remove button.
      var cur = CS.nav.current();
      var at = cur && addonList.contains(cur)
        ? Array.prototype.indexOf.call(addonList.querySelectorAll('.focusable'), cur) : -1;
      CS.clear(addonList);
      var list = CS.store.addons();
      if (!list.length) addonList.appendChild(el('div.row-empty', { text: CS.t('No add-ons installed') }));
      list.forEach(function (a) {
        var m = a.manifest;
        var types = m && m.resources ? m.resources.map(function (r) { return typeof r === 'string' ? r : r.name; }).join(', ') : '';
        addonList.appendChild(el('div.addon', null, [
          el('div.addon-main', null, [
            el('div.addon-name', { text: m ? m.name + (m.version ? '  v' + m.version : '') : CS.t('Not loaded yet') }),
            el('div.addon-url', { text: a.url }),
            types ? el('div.addon-res', { text: types }) : null
          ]),
          CS.ui.button(CS.t('Remove'), function () {
            CS.api.addons.remove(a.url);
            drawAddons();
            CS.nav.focusFirst(addonList.querySelector('.focusable') || addonField);
          })
        ]));
      });
      if (at >= 0) CS.nav.focus(addonList.querySelectorAll('.focusable')[at]);
    }

    function addAddon() {
      var v = addonField.value.trim();
      addonStatus.textContent = CS.t('Loading…');
      CS.api.addons.add(v).then(function (m) {
        if (!alive) return;
        addonStatus.textContent = CS.t('Added {name}', { name: m.name });
        addonField.value = '';
        drawAddons();
      }).catch(function (e) {
        if (alive) addonStatus.textContent = CS.t('Could not add the add-on') + ' (' + e.message + ')';
      });
    }

    // Manifests of the defaults are fetched on first use; show their names once in.
    CS.api.addons.installed().then(function () { if (alive) drawAddons(); });
    drawAddons();

    // ---- languages ------------------------------------------------------------------------------------------
    function langChips(settingKey, noneLabel, group) {
      var c = CS.ui.chips(function (k) {
        CS.store.setSetting(settingKey, k);
        draw();
      }, group);
      function draw() {
        var active = CS.store.settings()[settingKey] || '';
        var cur = CS.nav.current();
        var refocus = cur && c.el.contains(cur);
        var activeNode = c.set([{ key: '', label: noneLabel }].concat(CS.languages.CHOICES.map(function (l) {
          return { key: l, label: CS.t(l) };
        })), active);
        if (refocus && activeNode) CS.nav.focus(activeNode);
      }
      draw();
      return c.el;
    }

    // ---- theme & profile screen background -----------------------------------------------------------------
    var bgTiles = [];
    function repaintBgPreviews() {
      var s = CS.store.settings();
      var chosen = CS.backdrops.resolveId(s.loginBg);
      bgTiles.forEach(function (it) {
        it.node.classList.toggle('active', it.id === chosen);
        it.check.textContent = it.id === chosen ? '✓' : '';
        CS.backdrops.paint(it.canvas, it.id, s.theme);
      });
    }

    var themeChips = CS.ui.chips(function (id) {
      CS.store.setSetting('theme', id);
      CS.backdrops.applyTheme(id);
      drawThemeChips();
      repaintBgPreviews();
    }, 'theme');
    function drawThemeChips() {
      var active = CS.store.settings().theme || 'cosmic-gold';
      var cur = CS.nav.current();
      var refocus = cur && themeChips.el.contains(cur);
      var activeNode = themeChips.set(CS.backdrops.THEMES.map(function (t) {
        return { key: t.id, label: t.name };
      }), active);
      if (refocus && activeNode) CS.nav.focus(activeNode);
    }
    drawThemeChips();

    var bgGroups = [];
    CS.backdrops.CATEGORIES.forEach(function (cat, catIdx) {
      var track = el('div.bg-grid', { 'data-group': 'login-bg-' + catIdx });
      CS.backdrops.OPTIONS.forEach(function (opt) {
        if (opt.category !== cat) return;
        var cvs = el('canvas.bg-thumb', { width: '240', height: '135' });
        var chk = el('span.bg-tile-check');
        var tile = CS.ui.focusable(el('div.bg-tile', null, [
          cvs,
          el('div.bg-tile-foot', null, [
            el('span.bg-tile-label', { text: CS.t(opt.label) }),
            chk
          ])
        ]), function () {
          CS.store.setSetting('loginBg', opt.id);
          repaintBgPreviews();
        });
        bgTiles.push({ id: opt.id, node: tile, canvas: cvs, check: chk });
        track.appendChild(tile);
      });
      bgGroups.push(el('div.bg-cat', null, [
        el('div.bg-cat-title', { text: CS.t(cat) }),
        track
      ]));
    });
    repaintBgPreviews();
    var previewProfilesBtn = CS.ui.button(CS.t('Preview profile screen'), function () {
      CS.app.resetTo('profiles', { fromShell: true });
    });

    // ---- pages: a menu on the left (like the Android and PC apps), the chosen page's sections on the right ----
    var PAGES = [];
    function page(key, label) { PAGES.push({ key: key, label: label, sections: [] }); }
    function add(sec) { PAGES[PAGES.length - 1].sections.push(sec); }

    page('interface', 'Interface');
    add(section(CS.t('Interface language'), null, [uiChips.el]));
    page('themes', 'Themes');
    add(section(CS.t('Theme'), CS.t('Changes the palette across the app and the profile screen background.'), [themeChips.el]));
    add(section(CS.t('Profile screen background'),
      CS.t('Shown behind "Choose a profile", automatically adapted to your active theme.'),
      bgGroups.concat([el('div.set-line', null, [previewProfilesBtn])])));
    page('streaming', 'Streaming');
    add(section(CS.t('CosmiStream on your network'),
      CS.t('Torrents, CloudStream, Kodi and other sources play through CosmiStream on your PC. Enter its address, for example 192.168.1.20:11475, and the PIN it shows under Settings \u2192 Streaming \u2192 TV app.'),
      [el('div.set-line', { 'data-group': 'server' }, [serverField, pinField, connectBtn, forgetBtn]), serverStatus]));
    page('addons', 'Add-ons');
    add(section(CS.t('Add-ons'),
      CS.t('Stremio add-on manifest URLs. Streams with a direct link play on the TV; torrents need CosmiStream on your network.'),
      [addonList, el('div.set-line', { 'data-group': 'addon-add' }, [addonField, CS.ui.button(CS.t('Add'), addAddon, 'primary'),
        CS.ui.button(CS.t('Reset to defaults'), function () {
          CS.store.remove('addons');
          drawAddons();
          CS.api.addons.installed().then(function () { if (alive) drawAddons(); });
        })]), addonStatus]));
    page('playback', 'Playback');
    add(section(CS.t('Preferred audio language'),
      CS.t('Sources in this language are listed first, and this audio track is picked when a video has several.'),
      [langChips('audioLanguage', CS.t('Video default'), 'audio-lang')]));
    add(section(CS.t('Preferred subtitle language'),
      CS.t('Subtitles in this language are turned on automatically.'),
      [langChips('subtitleLanguage', CS.t('Off'), 'sub-lang')]));
    // Subtitle appearance, with a live preview (as in the desktop and Android apps).
    var subPreview = CS.subtitles.preview();
    function subChips(key, options, group, toValue, fromValue) {
      var c = CS.ui.chips(function (k) {
        CS.store.setSetting(key, toValue ? toValue(k) : k);
        draw();
        subPreview.update();
      }, group);
      function draw() {
        var cur = CS.nav.current();
        var refocus = cur && c.el.contains(cur);
        var v = CS.store.settings()[key];
        var activeNode = c.set(options.map(function (o) { return { key: o, label: CS.t(o) }; }),
          fromValue ? fromValue(v) : (v || options[0]));
        if (refocus && activeNode) CS.nav.focus(activeNode);
      }
      draw();
      return c.el;
    }
    add(section(CS.t('Auto-play Next Episode'), CS.t('When an episode ends, the next one starts by itself. Off: you are asked first.'), [
      subChips('autoNext', ['Off', 'On'], 'auto-next', function (k) { return k === 'On'; }, function (v) { return v === false ? 'Off' : 'On'; })
    ]));
    add(section(CS.t('Subtitle appearance'), CS.t('Size, color and background of subtitles in the player.'), [
      subPreview.el,
      el('p.set-hint', { text: CS.t('Size') }),
      subChips('subSize', CS.subtitles.SIZES, 'sub-size', null, function (v) { return v || 'Normal'; }),
      el('p.set-hint', { text: CS.t('Color') }),
      subChips('subColor', CS.subtitles.COLORS, 'sub-color'),
      el('p.set-hint', { text: CS.t('Background') }),
      subChips('subBackground', CS.subtitles.BACKGROUNDS, 'sub-bg'),
      el('p.set-hint', { text: CS.t('Position') }),
      subChips('subPosition', CS.subtitles.POSITIONS, 'sub-pos'),
      el('p.set-hint', { text: CS.t('Bold') }),
      subChips('subBold', ['Off', 'On'], 'sub-bold', function (k) { return k === 'On'; }, function (v) { return v ? 'On' : 'Off'; })
    ]));
    // ---- picture: the TV's own player and processor do the work; say what this screen can show ----------------
    var caps = CS.display.caps();
    function yesNo(v) { return v === true ? CS.t('Yes') : v === false ? CS.t('No') : CS.t('Not reported'); }
    add(section(CS.t('Picture'),
      CS.t('Videos play in this TV\'s own player, so its picture processor handles upscaling, motion, frame rate and HDR. Adjust them in the TV\'s picture settings.'),
      [
        el('p.set-about', { text: 'HDR: ' + yesNo(caps.hdr) + ' \u00B7 Dolby Vision: ' + yesNo(caps.dolbyVision) +
          (CS.platform.isTizen ? ' \u00B7 HDR10+: ' + yesNo(caps.hdr10plus) : '') }),
        caps.dolbyVision === false
          ? el('p.set-about', { text: CS.t('This TV can\'t show Dolby Vision: Dolby Vision + HDR10 files play in HDR10, and a Dolby Vision-only source plays an HDR10 copy of the title instead.') })
          : null
      ]));
    page('about', 'About');
    var availVer = CS.update && CS.update.available();
    var availNotes = availVer ? CS.update.notes() : '';
    var updateCard = availVer ? el('div.update-card', null, [
      el('div.update-card-head', null, [
        el('div.update-card-title', { text: CS.t('CosmiStream {0} is available.').replace('{0}', availVer) }),
        el('div.ver-capsule', null, [
          el('span.ver-old', { text: 'v' + CS.VERSION }),
          el('span.ver-arrow', { text: '\u2192' }),
          el('span.ver-new', { text: 'v' + availVer })
        ])
      ]),
      el('p.set-about', { text: CS.update.howTo() }),
      availNotes ? el('div.update-card-notes', null, [
        el('div.update-card-notes-title', { text: CS.t('What\'s new') }),
        CS.update.renderNotes(availNotes)
      ]) : null,
      availNotes ? el('div.set-line', null, [
        CS.ui.button(CS.t('What\'s new'), function () { CS.update.openWhatsNew(); }, 'primary')
      ]) : null
    ]) : null;
    add(section(CS.t('About'), null, [
      el('p.set-about', { text: 'CosmiStream TV ' + CS.VERSION + ' · ' + CS.platform.name }),
      updateCard,
      el('p.set-about', { text: CS.t('Free software under the GNU GPL v3 or later. Includes hls.js (Apache-2.0).') }),
      el('p.set-about', { text: CS.t('Metadata from Cinemeta. CosmiStream hosts no content.') })
    ]));


    // Playback before Streaming in the menu, as in the other apps.
    var ORDER = ['interface', 'themes', 'playback', 'streaming', 'addons', 'about'];
    PAGES.sort(function (x, y) { return ORDER.indexOf(x.key) - ORDER.indexOf(y.key); });
    var menu = el('nav.set-menu', { 'data-group': 'set-menu', 'data-remember': '' });
    var menuItems = {};
    function showPage(key) {
      if (lastPage === key && content.firstChild) return;
      lastPage = key;
      CS.clear(content);
      content.scrollTop = 0;
      PAGES.filter(function (pg) { return pg.key === key; })[0].sections.forEach(function (sec) { content.appendChild(sec); });
      Object.keys(menuItems).forEach(function (k) { menuItems[k].classList.toggle('active', k === key); });
    }
    PAGES.forEach(function (pg) {
      // Focusing an entry shows its page; Enter (or Right) moves into it.
      var item = CS.ui.focusable(el('div.set-menu-item', { text: CS.t(pg.label) }), function () {
        showPage(pg.key);
        CS.nav.focusFirst(content.querySelector('.focusable'));
      }, function () { showPage(pg.key); });
      menuItems[pg.key] = item;
      menu.appendChild(item);
    });
    node.insertBefore(menu, content);
    var startPage = PAGES.some(function (pg) { return pg.key === savedPage; }) ? savedPage : 'interface';
    lastPage = null;
    showPage(startPage);

    return {
      el: node,
      initialFocus: function () { return menuItems[lastPage] || menu.querySelector('.focusable'); },
      destroy: function () { alive = false; savedPage = lastPage || savedPage; CS.api.server.offChange(onServer); }
    };
  };
})();
