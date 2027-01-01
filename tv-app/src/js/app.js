/*
 * CosmiStream TV - screen stack, top bar, modal layer and the remote-control key loop.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };
  var stack = [];          // [{name, screen, focus}]
  var modal = null;        // {box, returnFocus}
  var screensEl, topbarEl, modalEl, serverDot, tabs = {};
  var lastBackAt = 0;

  CS.screens = CS.screens || {};

  function top() { return stack.length ? stack[stack.length - 1] : null; }

  function scope() {
    if (modal) return [modalEl];
    var t = top();
    if (!t) return [document.body];
    return t.screen.nav === false ? [t.screen.el] : [topbarEl, t.screen.el];
  }

  function updateTopbar() {
    var t = top();
    var show = t && t.screen.nav !== false;
    topbarEl.style.display = show ? '' : 'none';
    var root = stack.length ? stack[0].name : '';
    Object.keys(tabs).forEach(function (k) { tabs[k].classList.toggle('active', k === root && stack.length === 1); });
  }

  function hideEntry(entry) {
    if (!entry) return;
    entry.focus = CS.nav.current();
    if (entry.screen.onHide) entry.screen.onHide();
    entry.screen.el.style.display = 'none';
  }

  function showEntry(entry, returning) {
    entry.screen.el.style.display = '';
    updateTopbar();
    if (entry.screen.onShow) entry.screen.onShow(returning);
    var f = returning && entry.focus && document.body.contains(entry.focus) ? entry.focus : null;
    var cur = CS.nav.current();
    // onShow may already have placed the focus (after re-rendering).
    if (!f && cur && entry.screen.el.contains(cur)) return;
    if (!f && entry.screen.initialFocus) f = entry.screen.initialFocus();
    CS.nav.focusFirst(f);
  }

  function destroyEntry(entry) {
    if (entry.screen.onHide) entry.screen.onHide();
    if (entry.screen.destroy) entry.screen.destroy();
    if (entry.screen.el.parentNode) entry.screen.el.parentNode.removeChild(entry.screen.el);
  }

  /** Opens a screen on top of the stack. */
  function push(name, params) {
    var factory = CS.screens[name];
    if (!factory) throw new Error('No screen ' + name);
    hideEntry(top());
    var screen = factory(params || {});
    screen.el.classList.add('screen');
    screensEl.appendChild(screen.el);
    var entry = { name: name, screen: screen, focus: null };
    stack.push(entry);
    showEntry(entry, false);
    return screen;
  }

  function pop() {
    if (stack.length <= 1) return false;
    destroyEntry(stack.pop());
    showEntry(top(), true);
    return true;
  }

  /** Replaces the whole stack with one screen (top bar tabs). */
  function resetTo(name, params) {
    closeModal();
    while (stack.length) destroyEntry(stack.pop());
    push(name, params);
  }

  /** Replaces the top screen (e.g. Sources -> Player keeps Back going to Details). */
  function replace(name, params) {
    if (stack.length) destroyEntry(stack.pop());
    var factory = CS.screens[name];
    var screen = factory(params || {});
    screen.el.classList.add('screen');
    screensEl.appendChild(screen.el);
    var entry = { name: name, screen: screen, focus: null };
    stack.push(entry);
    showEntry(entry, false);
    return screen;
  }

  function openModal(box, focusEl, onClose) {
    closeModal();
    modal = { box: box, returnFocus: CS.nav.current(), onClose: onClose || null };
    CS.clear(modalEl).appendChild(box);
    modalEl.classList.add('open');
    CS.nav.focusFirst(focusEl);
  }

  function closeModal() {
    if (!modal) return false;
    var back = modal.returnFocus;
    var onClose = modal.onClose;
    modal = null;
    if (onClose) { try { onClose(); } catch (e) { /* ignore */ } }
    CS.clear(modalEl);
    modalEl.classList.remove('open');
    CS.nav.focusFirst(back);
    return true;
  }

  function back() {
    if (closeModal()) return;
    var t = top();
    if (t && t.screen.onBack && t.screen.onBack()) return;
    if (pop()) return;
    if (t && t.name !== 'home' && t.name !== 'profiles') { resetTo('home'); return; }
    var now = Date.now();
    if (now - lastBackAt < 2500) { CS.platform.exitApp(); return; }
    lastBackAt = now;
    CS.toast(CS.t('Press Back again to exit'), 2500);
  }

  function onKeyDown(e) {
    var code = e.keyCode || e.which;
    var target = e.target;
    var editing = CS.platform.isEditing(target);

    // Ctrl / Cmd + V on a field that isn't being edited: make it editable first, so the browser's paste lands in it.
    if (!editing && (e.ctrlKey || e.metaKey) && (code === 86 || e.key === 'v' || e.key === 'V') && target && target.__field) {
      target.__field.start();
      return;
    }

    // Tizen IME: Done (65376) / Cancel (65385).
    if (editing && (code === 65376 || code === 65385)) {
      target.__field.stop(code === 65376);
      e.preventDefault();
      return;
    }

    var name = CS.platform.keyName(e);
    if (!name) return;

    if (editing) {
      if (name === 'ENTER') { e.preventDefault(); target.__field.stop(true); return; }
      if (name === 'BACK') { e.preventDefault(); target.__field.stop(false); return; }
      if (name === 'LEFT' || name === 'RIGHT') return; // move the caret
      if (name === 'UP' || name === 'DOWN') target.__field.stop(false);
    }

    var t = top();
    if (!modal && t && t.screen.onKey && t.screen.onKey(name, e)) { e.preventDefault(); return; }

    switch (name) {
      case 'LEFT': case 'RIGHT': case 'UP': case 'DOWN':
        e.preventDefault();
        CS.nav.move(name);
        break;
      case 'ENTER': {
        e.preventDefault();
        var cur = CS.nav.current();
        if (!cur) { CS.nav.focusFirst(); break; }
        if (cur.__field) cur.__field.start();
        else cur.click();
        break;
      }
      case 'BACK':
        e.preventDefault();
        back();
        break;
      default:
        break;
    }
  }

  var TABS = [['home', 'Home'], ['search', 'Search'], ['library', 'Library'], ['calendar', 'Calendar'], ['documentaries', 'Documentaries'], ['cartoons', 'Cartoons'],
    ['theater', 'Theater'], ['livetv', 'Live TV'], ['settings', 'Settings']];

  function buildTopbar() {
    CS.clear(topbarEl);
    tabs = {};
    var nav = el('nav.tabs', { 'data-group': 'tabs' });
    // The same sections as the Android TV rail. Theater and the free sites come through CosmiStream on the PC.
    TABS.forEach(function (p) {
      var b = CS.ui.focusable(el('div.tab', { text: CS.t(p[1]) }), function () { resetTo(p[0]); });
      tabs[p[0]] = b;
      nav.appendChild(b);
    });
    var activeName = CS.store.activeProfile();
    var profileBtn = CS.ui.focusable(el('div.tab.profile-pill', null, [
      (function () { var d = el('span.profile-pill-dot'); CS.avatars.paint(d, activeName, null); return d; })(),
      el('span', { text: activeName })
    ]), function () { resetTo('profiles', { fromShell: true }); });
    nav.appendChild(profileBtn);
    serverDot = el('div.server-status');
    topbarEl.appendChild(el('div.brand', null, [el('img.brand-logo', { src: 'img/logo.png', alt: '' }), el('span.brand-name', { text: 'CosmiStream' })]));
    topbarEl.appendChild(nav);
    topbarEl.appendChild(serverDot);
    renderServerStatus();
    updateTopbar();
  }

  function renderServerStatus() {
    if (!serverDot) return;
    var info = CS.api.server.info();
    serverDot.className = 'server-status' + (info ? ' on' : '');
    serverDot.textContent = info ? (info.name || 'CosmiStream') : '';
    serverDot.title = info ? CS.t('Connected to {name}', { name: info.name || 'CosmiStream' }) : '';
  }

  function init() {
    screensEl = document.getElementById('screens');
    topbarEl = document.getElementById('topbar');
    modalEl = document.getElementById('modal-layer');
    CS.platform.init();
    CS.i18n.init();
    if (CS.backdrops) CS.backdrops.applyTheme(CS.store.settings().theme);
    CS.i18n.applyToDocument();
    document.body.classList.add('platform-' + CS.platform.name);
    // 1080p layout; scale rem with the viewport (Tizen / webOS apps run at 1280x720 or 1920x1080).
    function scale() { document.documentElement.style.fontSize = (window.innerHeight / 1080 * 20) + 'px'; }
    scale();
    window.addEventListener('resize', scale);
    CS.nav.setScope(scope);
    document.addEventListener('keydown', onKeyDown, true);
    // webOS: app sent to the background while playing -> the player pauses itself via visibilitychange.
    CS.api.server.onChange(renderServerStatus);
    buildTopbar();
    CS.api.server.connect();
    var start = (location.hash || '').replace('#', '');
    if (CS.screens[start] && TABS.some(function (t) { return t[0] === start; })) {
      resetTo(start);
    } else {
      resetTo('profiles', { fromShell: false });
    }
    if (CS.update) CS.update.init();
  }

  CS.app = {
    init: init,
    push: push,
    pop: pop,
    replace: replace,
    resetTo: resetTo,
    back: back,
    topName: function () { var t = top(); return t ? t.name : ''; },
    openModal: openModal,
    closeModal: closeModal,
    modalOpen: function () { return !!modal; },
    rebuildChrome: function () { CS.i18n.applyToDocument(); buildTopbar(); }
  };

  document.addEventListener('DOMContentLoaded', init);
})();
