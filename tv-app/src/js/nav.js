/*
 * CosmiStream TV - spatial D-pad navigation.
 *
 * Every element with the class "focusable" inside the active scope can take focus. Arrow keys move to the
 * nearest focusable element in that direction. An element inside [data-group] remembers its position, so
 * moving up or down into a poster row lands on the card that was focused there before.
 * GPL-3.0-or-later.
 */
(function () {
  var scopeFn = function () { return [document.body]; };
  var current = null;

  function visible(el) {
    if (!el || el.offsetParent === null && getComputedStyle(el).position !== 'fixed') return false;
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }

  function candidates() {
    var out = [];
    scopeFn().forEach(function (root) {
      if (!root) return;
      var list = root.querySelectorAll('.focusable');
      for (var i = 0; i < list.length; i++) if (visible(list[i])) out.push(list[i]);
    });
    return out;
  }

  function inScope(el) {
    if (!el) return false;
    return scopeFn().some(function (root) { return root && root.contains(el); });
  }

  function groupOf(el) { return el && el.closest ? el.closest('[data-group]') : null; }

  /** Picks the best candidate in direction dir ('LEFT'|'RIGHT'|'UP'|'DOWN') from element from. */
  function best(from, dir, list) {
    var a = from.getBoundingClientRect();
    var ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    var winner = null, winnerScore = Infinity;
    list.forEach(function (el) {
      if (el === from) return;
      var b = el.getBoundingClientRect();
      var bx = b.left + b.width / 2, by = b.top + b.height / 2;
      var primary, secondary, overlap;
      if (dir === 'RIGHT') {
        if (b.left < a.right - 2 && bx <= ax + 1) return;
        primary = Math.max(0, b.left - a.right); secondary = Math.abs(by - ay);
        overlap = b.top < a.bottom && b.bottom > a.top;
      } else if (dir === 'LEFT') {
        if (b.right > a.left + 2 && bx >= ax - 1) return;
        primary = Math.max(0, a.left - b.right); secondary = Math.abs(by - ay);
        overlap = b.top < a.bottom && b.bottom > a.top;
      } else if (dir === 'DOWN') {
        if (b.top < a.bottom - 2 && by <= ay + 1) return;
        primary = Math.max(0, b.top - a.bottom); secondary = Math.abs(bx - ax);
        overlap = b.left < a.right && b.right > a.left;
      } else {
        if (b.bottom > a.top + 2 && by >= ay - 1) return;
        primary = Math.max(0, a.top - b.bottom); secondary = Math.abs(bx - ax);
        overlap = b.left < a.right && b.right > a.left;
      }
      // Same row / column first; then near over far.
      var score = primary + secondary * (overlap ? 0.5 : 3) + (overlap ? 0 : 400);
      // Left / right stay on the same line whenever something is there (player buttons vs. progress bar).
      if (!overlap && (dir === 'LEFT' || dir === 'RIGHT')) score += 1e6;
      if (score < winnerScore) { winnerScore = score; winner = el; }
    });
    return winner;
  }

  /** Scrolls the element into view inside .hscroll / .vscroll containers (instant, cheap on TVs). */
  function ensureVisible(el) {
    var node = el.parentElement;
    while (node && node !== document.body) {
      var cs = node.classList;
      if (cs.contains('hscroll')) {
        var n = node.getBoundingClientRect(), r = el.getBoundingClientRect();
        var pad = parseFloat(node.getAttribute('data-pad') || '60');
        if (r.left < n.left + pad) node.scrollLeft -= (n.left + pad - r.left);
        else if (r.right > n.right - pad) node.scrollLeft += (r.right - (n.right - pad));
      }
      if (cs.contains('vscroll')) {
        var nv = node.getBoundingClientRect(), rv = el.getBoundingClientRect();
        var anchor = el.closest('[data-scroll-anchor]');
        if (anchor && node.contains(anchor) && anchor !== node) {
          var ar = anchor.getBoundingClientRect();
          if (ar.height <= nv.height) rv = ar; // a section taller than the view: the focused element itself
        }
        var padv = parseFloat(node.getAttribute('data-pad') || '80');
        if (rv.top < nv.top + padv) node.scrollTop -= (nv.top + padv - rv.top);
        else if (rv.bottom > nv.bottom - padv) node.scrollTop += (rv.bottom - (nv.bottom - padv));
      }
      node = node.parentElement;
    }
  }

  function focus(el) {
    if (!el) return false;
    if (current && current !== el) current.classList.remove('focused');
    current = el;
    el.classList.add('focused');
    try { el.focus({ preventScroll: true }); } catch (e) { el.focus(); }
    ensureVisible(el);
    var g = groupOf(el);
    if (g) g.__last = el;
    return true;
  }

  /** Nothing further to focus: text beyond the last control (release notes, notes under a setting) scrolls instead. */
  function scrollOn(dir) {
    if (dir !== 'UP' && dir !== 'DOWN') return false;
    var box = current.closest('.vscroll');
    scopeFn().forEach(function (root) { if (!box && root) box = root.querySelector('.vscroll'); });
    if (!box) return false;
    var at = box.scrollTop;
    box.scrollTop += (dir === 'DOWN' ? 0.4 : -0.4) * box.clientHeight;
    return box.scrollTop !== at;
  }

  function move(dir) {
    var list = candidates();
    if (!list.length) return false;
    if (!current || !inScope(current) || !visible(current)) return focus(list[0]);
    var target = best(current, dir, list);
    if (!target) return scrollOn(dir);
    // Entering another group vertically: go back to the element that group last had focused. A group with data-remember
    // (the Settings menu, where focusing an entry opens it) does so from the side too.
    var g = groupOf(target);
    if (dir === 'UP' || dir === 'DOWN' || g && g.hasAttribute('data-remember')) {
      if (g && g !== groupOf(current) && g.__last && g.contains(g.__last) && visible(g.__last)) target = g.__last;
    }
    return focus(target);
  }

  /** Focuses el, or else the first focusable element in the scope. */
  function focusFirst(el) {
    if (el && inScope(el) && visible(el)) return focus(el);
    var list = candidates();
    return list.length ? focus(list[0]) : false;
  }

  CS.nav = {
    setScope: function (fn) { scopeFn = fn; },
    move: move,
    focus: focus,
    focusFirst: focusFirst,
    current: function () { return current && inScope(current) ? current : null; },
    ensureVisible: ensureVisible
  };
})();
