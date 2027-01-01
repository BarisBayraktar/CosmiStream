/*
 * CosmiStream TV - Profile / Welcome gate ("Choose a profile") with theme-aware geometric backdrop.
 * Pure ES5 / Chromium 56 safe, D-pad & LG Magic Remote friendly.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  var AVATAR_COLORS = [
    '#3E60B2', '#AC722E', '#308A6C', '#8E4286', '#B83E4A', '#2F7FA8', '#C0841A', '#5B6170'
  ];

  function hashName(name) {
    var h = 0, s = String(name || '').toLowerCase();
    for (var i = 0; i < s.length; i++) h = ((h << 5) - h + s.charCodeAt(i)) | 0;
    return Math.abs(h);
  }

  function avatarColor(name) {
    return AVATAR_COLORS[hashName(name) % AVATAR_COLORS.length];
  }

  CS.screens.profiles = function (params) {
    var fromShell = !!(params && params.fromShell);
    var editMode = false;
    var canvas = el('canvas.profile-bg');
    var headingEl = el('h1.profile-heading');
    var hintEl = el('p.profile-hint');
    var rowEl = el('div.profile-row', { 'data-group': 'profiles' });
    var editBtn;
    var backBtn = null;

    var topRow = el('div.profile-top', { 'data-group': 'profile-top' });
    var brand = el('div.profile-brand', null, [
      el('img.brand-logo', { src: 'img/logo.png', alt: '' }),
      el('span.brand-name', { text: 'CosmiStream' })
    ]);
    var actions = el('div.profile-top-actions');
    if (fromShell) {
      backBtn = CS.ui.button(CS.t('Back'), function () { CS.app.resetTo('home'); });
      actions.appendChild(backBtn);
    }
    editBtn = CS.ui.button(CS.t('Edit profiles'), function () {
      editMode = !editMode;
      render();
      CS.nav.focusFirst(rowEl.querySelector('.profile-tile.focusable') || editBtn);
    });
    actions.appendChild(editBtn);
    topRow.appendChild(brand);
    topRow.appendChild(actions);

    var center = el('div.profile-center', null, [headingEl, hintEl, rowEl]);
    var foot = el('div.profile-foot', { text: CS.t('Profiles are stored locally on this device') });
    var ui = el('div.profile-ui', null, [topRow, center, foot]);
    var node = el('div.profiles-screen', null, [canvas, ui]);

    function paintBg() {
      var w = window.innerWidth || 1920;
      var h = window.innerHeight || 1080;
      if (canvas.width !== w || canvas.height !== h) {
        canvas.width = w;
        canvas.height = h;
      }
      var s = CS.store.settings();
      CS.backdrops.paint(canvas, s.loginBg, s.theme);
    }

    /** A row of the built-in avatars plus "Letter"; returns {el, value()}. */
    function avatarPicker(current) {
      var chosen = current || '';
      var grid = el('div.avatar-grid', { 'data-group': 'avatar-grid' });
      var tiles = [];
      function mark() { tiles.forEach(function (t) { t.classList.toggle('selected', t.__id === chosen); }); }
      [{ id: '', label: CS.t('Letter') }].concat(CS.avatars.list()).forEach(function (a) {
        var face = el('div.avatar-face');
        if (a.id) { face.innerHTML = CS.avatars.svg(a.id); face.style.background = a.bg; }
        else { face.textContent = 'A'; face.classList.add('letter'); }
        var t = CS.ui.focusable(el('div.avatar-pick', { title: a.label }, [face]), function () { chosen = a.id; mark(); });
        t.__id = a.id;
        tiles.push(t);
        grid.appendChild(t);
      });
      mark();
      return { el: grid, value: function () { return chosen; } };
    }

    function openAddModal() {
      var msg = el('p.picker-sub.pin-msg', { text: CS.t('Enter a profile name') });
      var field = CS.ui.textField({
        placeholder: CS.t('Profile name'),
        value: '',
        onSubmit: function () { save(); }
      });
      field.setAttribute('maxlength', '24');
      var addPicker = avatarPicker('');
      function save() {
        var name = String(field.value || '').trim();
        if (!name) { msg.textContent = CS.t('Please enter a name.'); return; }
        var res = CS.store.addProfile(name);
        if (!res.ok) { msg.textContent = CS.t(res.error); return; }
        CS.store.setProfileAvatar(res.name, addPicker.value());
        CS.app.closeModal();
        render();
        CS.nav.focusFirst(rowEl.querySelector('.profile-tile.focusable'));
      }
      var saveBtn = CS.ui.button(CS.t('Add'), save, 'primary');
      var cancelBtn = CS.ui.button(CS.t('Cancel'), function () { CS.app.closeModal(); });
      var box = el('div.picker.profile-modal', null, [
        el('h2.picker-title', { text: CS.t('Add Profile') }),
        msg,
        field,
        el('div.avatar-label', { text: CS.t('Avatar') }),
        addPicker.el,
        el('div.profile-modal-actions', { 'data-group': 'modal-actions' }, [saveBtn, cancelBtn])
      ]);
      CS.app.openModal(box, field);
    }

    function openManageModal(name) {
      var list = CS.store.profiles();
      var msg = el('p.picker-sub.pin-msg', { text: CS.t('Rename or remove this profile') });
      var field = CS.ui.textField({
        placeholder: CS.t('Profile name'),
        value: name,
        onSubmit: function () { save(); }
      });
      field.setAttribute('maxlength', '24');
      var editPicker = avatarPicker(CS.store.profileAvatar(name));
      function save() {
        var next = String(field.value || '').trim();
        if (!next) { msg.textContent = CS.t('Please enter a name.'); return; }
        var res = CS.store.renameProfile(name, next);
        if (!res.ok) { msg.textContent = CS.t(res.error); return; }
        CS.store.setProfileAvatar(res.name, editPicker.value());
        CS.app.rebuildChrome();
        CS.app.closeModal();
        render();
        CS.nav.focusFirst(rowEl.querySelector('.profile-tile.focusable'));
      }
      var btns = [CS.ui.button(CS.t('Save'), save, 'primary')];
      if (list.length > 1) {
        btns.push(CS.ui.button(CS.t('Remove'), function () {
          CS.store.removeProfile(name);
          CS.app.rebuildChrome(); // it may have been the active one
          CS.app.closeModal();
          render();
          CS.nav.focusFirst(rowEl.querySelector('.profile-tile.focusable'));
        }, 'danger'));
      }
      btns.push(CS.ui.button(CS.t('Cancel'), function () { CS.app.closeModal(); }));
      var box = el('div.picker.profile-modal', null, [
        el('h2.picker-title', { text: name }),
        msg,
        field,
        el('div.avatar-label', { text: CS.t('Avatar') }),
        editPicker.el,
        el('div.profile-modal-actions', { 'data-group': 'modal-actions' }, btns)
      ]);
      CS.app.openModal(box, field);
    }

    var firstFocus = null;

    function render() {
      var list = CS.store.profiles();
      var active = CS.store.activeProfile();
      headingEl.textContent = CS.t(editMode ? 'Edit profiles' : 'Choose a profile');
      hintEl.textContent = CS.t(editMode ? 'Select a profile to rename or remove it' : 'Pick who\'s watching on this device');
      editBtn.textContent = CS.t(editMode ? 'Done editing' : 'Edit profiles');
      editBtn.classList.toggle('primary', editMode);

      CS.clear(rowEl);
      firstFocus = null;
      list.forEach(function (name) {
        var isCurrent = name === active && !editMode;
        var initial = (name || '?').charAt(0).toUpperCase();
        var face = el('span.profile-initial', { text: initial });
        var avatar = el('div.profile-avatar' + (isCurrent ? '.current' : ''), {
          style: { background: avatarColor(name) }
        }, [
          face,
          editMode ? el('div.profile-edit-badge', { text: '✎' }) : null
        ]);
        if (CS.avatars.has(CS.store.profileAvatar(name))) {
          face.className = 'profile-face';
          face.innerHTML = CS.avatars.svg(CS.store.profileAvatar(name));
          avatar.style.background = CS.avatars.background(CS.store.profileAvatar(name));
        }
        var tile = CS.ui.focusable(el('div.profile-tile', null, [
          avatar,
          el('div.profile-name', { text: name })
        ]), function () {
          if (editMode) {
            openManageModal(name);
          } else {
            CS.store.setActiveProfile(name);
            CS.app.rebuildChrome();
            CS.app.resetTo('home');
          }
        });
        if (isCurrent || !firstFocus) firstFocus = tile;
        rowEl.appendChild(tile);
      });

      if (list.length < 6) {
        var addTile = CS.ui.focusable(el('div.profile-tile.add-tile', null, [
          el('div.profile-avatar.add-avatar', null, [el('span.profile-plus', { text: '+' })]),
          el('div.profile-name', { text: CS.t('Add Profile') })
        ]), openAddModal);
        rowEl.appendChild(addTile);
      }
    }

    function onResize() { paintBg(); }
    window.addEventListener('resize', onResize);

    paintBg();
    render();

    return {
      el: node,
      nav: false,
      initialFocus: function () { return firstFocus || rowEl.querySelector('.focusable') || editBtn; },
      onShow: function () { paintBg(); },
      onBack: function () {
        if (editMode) {
          editMode = false;
          render();
          CS.nav.focusFirst(firstFocus || editBtn);
          return true;
        }
        if (fromShell) {
          CS.app.resetTo('home');
          return true;
        }
        return false;
      },
      destroy: function () { window.removeEventListener('resize', onResize); }
    };
  };
})();
