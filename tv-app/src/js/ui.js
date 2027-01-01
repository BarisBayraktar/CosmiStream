/*
 * CosmiStream TV - UI building blocks: buttons, poster cards and rows, text fields, pickers.
 * GPL-3.0-or-later.
 */
(function () {
  var el = function () { return CS.el.apply(null, arguments); };

  /**
   * Makes node D-pad focusable: Enter (and a click / Magic Remote pointer) runs onSelect, focus runs onFocus.
   */
  function focusable(node, onSelect, onFocus) {
    node.classList.add('focusable');
    if (!node.hasAttribute('tabindex')) node.setAttribute('tabindex', '-1');
    if (onSelect) node.addEventListener('click', function (e) { e.preventDefault(); onSelect(e); });
    if (onFocus) node.addEventListener('focus', function () { onFocus(node); });
    // LG Magic Remote / mouse: hovering moves the focus.
    node.addEventListener('mouseenter', function () { if (CS.nav.current() !== node) CS.nav.focus(node); });
    return node;
  }

  function button(label, onSelect, cls) {
    return focusable(el('div.btn' + (cls ? '.' + cls : ''), { role: 'button', text: label }), onSelect);
  }

  /** A poster card for a Cinemeta meta (or a Continue watching entry). */
  function posterCard(meta, onSelect, onFocus, opts) {
    opts = opts || {};
    var img = el('img.poster-img', { alt: '' });
    CS.lazy(img, meta.poster);
    var fallback = el('div.poster-fallback'), caption = el('div.card-title', { text: opts.title || '' });
    CS.titles.show(meta.imdb_id || meta.id, meta.name, function (t) {
      fallback.textContent = t;
      if (!opts.title) caption.textContent = t;
    });
    var children = [img, fallback];
    if (opts.progress) children.push(el('div.poster-progress', null, el('div', { style: { width: Math.round(opts.progress * 100) + '%' } })));
    if (opts.badge) children.push(el('div.poster-badge', { text: opts.badge }));
    var poster = el('div.poster', null, children);
    CS.cinemas.showing(meta, function () {
      var label = CS.cinemas.onStage(meta.name) ? 'In theater' : 'In cinema';
      poster.appendChild(el('div.poster-cinema' + (opts.progress ? '.raised' : ''), { text: CS.t(label) }));
    });
    var card = el('div.card' + (opts.wide ? '.wide' : ''), null, [
      poster,
      caption,
      opts.subtitle ? el('div.card-sub', { text: opts.subtitle }) : null
    ]);
    return focusable(card, function () { onSelect(meta); }, onFocus ? function () { onFocus(meta); } : null);
  }

  /** A titled horizontal row; items are filled later with fill(cards). */
  function row(title, id) {
    var track = el('div.row-track.hscroll', { 'data-pad': '120' });
    var node = el('section.row', { 'data-group': id || title, 'data-scroll-anchor': '' }, [
      el('h2.row-title', { text: title }),
      track
    ]);
    return {
      el: node,
      track: track,
      loading: function () {
        CS.clear(track);
        for (var i = 0; i < 7; i++) track.appendChild(el('div.card.skeleton', null, el('div.poster')));
      },
      fill: function (cards) {
        CS.clear(track);
        cards.forEach(function (c) { track.appendChild(c); });
        if (!cards.length) track.appendChild(el('div.row-empty', { text: CS.t('Nothing here yet') }));
      },
      error: function (msg) {
        CS.clear(track);
        track.appendChild(el('div.row-empty', { text: msg }));
      }
    };
  }

  /**
   * A text field that the D-pad passes over without opening the TV keyboard: Enter starts editing (the
   * platform IME opens), Enter / Done finishes and calls onSubmit. While editing, Up / Down leave the field.
   */
  function textField(opts) {
    var input = el('input.text-input', {
      type: opts.type || 'text', placeholder: opts.placeholder || '', autocomplete: 'off', autocorrect: 'off',
      autocapitalize: 'off', spellcheck: 'false', readonly: true
    });
    input.value = opts.value || '';
    focusable(input);
    input.__field = {
      start: function () {
        // Blur first (still read-only, so the blur handler has nothing to stop), then re-focus the now editable
        // field so the platform keyboard opens.
        input.blur();
        input.readOnly = false;
        input.classList.add('editing');
        input.focus();
        try { input.setSelectionRange(input.value.length, input.value.length); } catch (e) { /* not all types */ }
      },
      stop: function (submit) {
        if (input.readOnly) return;
        input.readOnly = true;
        input.classList.remove('editing');
        if (submit && opts.onSubmit) opts.onSubmit(input.value);
      }
    };
    input.addEventListener('blur', function () { input.__field.stop(false); });
    // Mouse / LG Magic Remote click: edit right away.
    input.addEventListener('click', function () { if (input.readOnly) input.__field.start(); });
    // Paste into a field that isn't being edited yet (read-only fields refuse it): edit and insert the text.
    input.addEventListener('paste', function (e) {
      if (!input.readOnly) return;
      var text = (e.clipboardData || window.clipboardData) ? (e.clipboardData || window.clipboardData).getData('text') : '';
      if (!text) return;
      e.preventDefault();
      input.__field.start();
      input.value = text.trim();
      input.dispatchEvent(new Event('input'));
    });
    if (opts.onInput) input.addEventListener('input', function () { opts.onInput(input.value); });
    return input;
  }

  /**
   * A modal list to pick one option: options [{label, sub, value, selected}].
   * onPick(value) runs after the modal closes.
   */
  function picker(title, options, onPick) {
    var list = el('div.picker-list.vscroll', { 'data-pad': '40' });
    var selectedNode = null;
    options.forEach(function (o) {
      var item = focusable(el('div.picker-item' + (o.selected ? '.selected' : ''), null, [
        el('div.picker-check', { text: o.selected ? '✓' : '' }),
        el('div', null, [el('div.picker-label', { text: o.label }), o.sub ? el('div.picker-sub', { text: o.sub }) : null])
      ]), function () {
        CS.app.closeModal();
        onPick(o.value);
      });
      if (o.selected) selectedNode = item;
      list.appendChild(item);
    });
    if (!options.length) list.appendChild(el('div.picker-empty', { text: CS.t('Nothing to choose from') }));
    var box = el('div.picker', null, [el('h2.picker-title', { text: title }), list]);
    CS.app.openModal(box, selectedNode);
  }

  /** A row of chips (filter buttons); returns {el, set(items, activeKey)}. */
  function chips(onPick, group) {
    var node = el('div.chips.hscroll', { 'data-group': group || 'chips', 'data-pad': '80' });
    return {
      el: node,
      set: function (items, active) {
        CS.clear(node);
        var activeNode = null;
        items.forEach(function (it) {
          var c = focusable(el('div.chip' + (it.key === active ? '.active' : ''), null, [
            it.label, it.count !== undefined ? el('span.chip-count', { text: String(it.count) }) : null
          ]), function () { onPick(it.key); });
          if (it.key === active) activeNode = c;
          node.appendChild(c);
        });
        if (activeNode) node.__last = activeNode;
        return activeNode;
      }
    };
  }

  /**
   * Asks for the 6-digit pairing PIN that CosmiStream shows on the PC (Settings -> Streaming -> TV app), with
   * an on-screen digit pad and the TV keyboard. onDone(pin) runs after it is saved.
   */
  var pinOpen = false;
  function pinPrompt(message, onDone) {
    if (pinOpen) return;
    pinOpen = true;
    var field = textField({ type: 'tel', placeholder: '123456', value: '', onSubmit: function () { save(); } });
    field.setAttribute('maxlength', '6');
    var pad = el('div.pin-pad', { 'data-group': 'pin-pad' });
    var digits = ['1', '2', '3', '4', '5', '6', '7', '8', '9', '⌫', '0', '✓'];
    var line = null;
    digits.forEach(function (d, i) {
      if (i % 3 === 0) { line = el('div.osk-row'); pad.appendChild(line); }
      line.appendChild(focusable(el('div.osk-key' + (d === '✓' ? '.ok' : ''), { text: d }), function () {
        if (d === '⌫') field.value = field.value.slice(0, -1);
        else if (d === '✓') save();
        else if (field.value.length < 6) field.value += d;
      }));
    });
    function save() {
      var pin = field.value.replace(/\D/g, '');
      if (pin.length < 4) { msg.textContent = CS.t('Enter the PIN shown on your PC'); return; }
      CS.api.server.setPin(pin);
      pinOpen = false;
      CS.app.closeModal();
      if (onDone) onDone(pin);
    }
    var msg = el('p.picker-sub.pin-msg', { text: message || CS.t('Enter the PIN shown on your PC') });
    var box = el('div.picker.pin', null, [
      el('h2.picker-title', { text: CS.t('Pair with CosmiStream') }),
      msg,
      el('p.picker-sub', { text: CS.t('On the PC: Settings → Streaming → TV app') }),
      field, pad
    ]);
    CS.app.openModal(box, pad.querySelector('.osk-key'), function () { pinOpen = false; });
  }

  function spinner(text) {
    return el('div.loading', null, [el('div.spinner'), text ? el('div', { text: text }) : null]);
  }

  CS.ui = {
    focusable: focusable,
    button: button,
    posterCard: posterCard,
    row: row,
    textField: textField,
    picker: picker,
    pinPrompt: pinPrompt,
    chips: chips,
    spinner: spinner
  };
})();
