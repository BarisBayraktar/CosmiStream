/*
 * CosmiStream TV - Settings: UI language, CosmiStream on the LAN, add-ons, preferred audio / subtitle languages.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  CS.screens.settings = function () {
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
    var pinField = CS.ui.textField({ type: 'tel', placeholder: CS.t('PIN'), value: CS.api.server.pin(), onSubmit: function () { connect(); } });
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
        if (alive) drawServer();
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

    content.appendChild(section(CS.t('Interface language'), null, [uiChips.el]));
    content.appendChild(section(CS.t('CosmiStream on your network'),
      CS.t('Torrents, CloudStream, Kodi and other sources play through CosmiStream on your PC. Enter its address, for example 192.168.1.20:11475, and the PIN it shows under Settings \u2192 Streaming \u2192 TV app.'),
      [el('div.set-line', { 'data-group': 'server' }, [serverField, pinField, connectBtn, forgetBtn]), serverStatus]));
    content.appendChild(section(CS.t('Add-ons'),
      CS.t('Stremio add-on manifest URLs. Streams with a direct link play on the TV; torrents need CosmiStream on your network.'),
      [addonList, el('div.set-line', { 'data-group': 'addon-add' }, [addonField, CS.ui.button(CS.t('Add'), addAddon, 'primary'),
        CS.ui.button(CS.t('Reset to defaults'), function () {
          CS.store.remove('addons');
          drawAddons();
          CS.api.addons.installed().then(function () { if (alive) drawAddons(); });
        })]), addonStatus]));
    content.appendChild(section(CS.t('Preferred audio language'),
      CS.t('Sources in this language are listed first, and this audio track is picked when a video has several.'),
      [langChips('audioLanguage', CS.t('Video default'), 'audio-lang')]));
    content.appendChild(section(CS.t('Preferred subtitle language'),
      CS.t('Subtitles in this language are turned on automatically.'),
      [langChips('subtitleLanguage', CS.t('Off'), 'sub-lang')]));
    // ---- picture: the TV's own player and processor do the work; say what this screen can show ----------------
    var caps = CS.display.caps();
    function yesNo(v) { return v === true ? CS.t('Yes') : v === false ? CS.t('No') : CS.t('Not reported'); }
    content.appendChild(section(CS.t('Picture'),
      CS.t('Videos play in this TV\'s own player, so its picture processor handles upscaling, motion, frame rate and HDR. Adjust them in the TV\'s picture settings.'),
      [
        el('p.set-about', { text: 'HDR: ' + yesNo(caps.hdr) + ' \u00B7 Dolby Vision: ' + yesNo(caps.dolbyVision) +
          (CS.platform.isTizen ? ' \u00B7 HDR10+: ' + yesNo(caps.hdr10plus) : '') }),
        caps.dolbyVision === false
          ? el('p.set-about', { text: CS.t('This TV can\'t show Dolby Vision: Dolby Vision + HDR10 files play in HDR10, and a Dolby Vision-only source plays an HDR10 copy of the title instead.') })
          : null
      ]));
    content.appendChild(section(CS.t('About'), null, [
      el('p.set-about', { text: 'CosmiStream TV ' + CS.VERSION + ' · ' + CS.platform.name }),
      (CS.update && CS.update.available())
        ? el('p.set-about', { text: CS.t('CosmiStream {0} is available.').replace('{0}', CS.update.available()) + ' ' + CS.update.howTo() })
        : null,
      el('p.set-about', { text: CS.t('Free software under the GNU GPL v3 or later. Includes hls.js (Apache-2.0).') }),
      el('p.set-about', { text: CS.t('Metadata from Cinemeta. CosmiStream hosts no content.') })
    ]));

    return {
      el: node,
      initialFocus: function () { return uiChips.el.querySelector('.active') || uiChips.el.querySelector('.focusable'); },
      destroy: function () { alive = false; CS.api.server.offChange(onServer); }
    };
  };
})();
