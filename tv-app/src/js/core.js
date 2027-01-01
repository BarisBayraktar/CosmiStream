/*
 * CosmiStream TV - shared helpers.
 * Copyright (C) CosmiStream contributors. GPL-3.0-or-later.
 *
 * Plain ES2017 for Chromium 56 (Tizen 4) and 68 (webOS 5): no modules, no optional chaining,
 * no nullish coalescing, no class fields. Every file adds to the global CS namespace.
 */
var CS = window.CS || {};
window.CS = CS;

CS.VERSION = '0.7.10'; // build.sh and the TizenBrew publish step stamp the release version

/** Creates an element: el('div.card.focusable', {attrs}, [children or text]). */
CS.el = function (spec, attrs, children) {
  var parts = spec.split('.');
  var node = document.createElement(parts[0] || 'div');
  if (parts.length > 1) node.className = parts.slice(1).join(' ');
  if (attrs) {
    Object.keys(attrs).forEach(function (k) {
      var v = attrs[k];
      if (v === undefined || v === null || v === false) return;
      if (k === 'text') node.textContent = v;
      else if (k === 'html') node.innerHTML = v;
      else if (k.indexOf('on') === 0 && typeof v === 'function') node.addEventListener(k.slice(2), v);
      else if (k === 'style' && typeof v === 'object') Object.keys(v).forEach(function (s) { node.style[s] = v[s]; });
      else node.setAttribute(k, v === true ? '' : String(v));
    });
  }
  if (children !== undefined && children !== null) {
    if (!Array.isArray(children)) children = [children];
    children.forEach(function (c) {
      if (c === null || c === undefined || c === false) return;
      node.appendChild(typeof c === 'string' || typeof c === 'number' ? document.createTextNode(String(c)) : c);
    });
  }
  return node;
};

CS.clear = function (node) { while (node.firstChild) node.removeChild(node.firstChild); return node; };

/** Resolves after ms (no AbortController on Chromium 56, so timeouts just stop waiting). */
CS.delay = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };

CS.withTimeout = function (promise, ms, label) {
  return new Promise(function (resolve, reject) {
    var done = false;
    var t = setTimeout(function () {
      if (done) return;
      done = true;
      reject(new Error((label || 'Request') + ' timed out'));
    }, ms);
    promise.then(function (v) {
      if (done) return;
      done = true; clearTimeout(t); resolve(v);
    }, function (e) {
      if (done) return;
      done = true; clearTimeout(t); reject(e);
    });
  });
};

/** GET url and read its body; the timeout covers both (a server can stall after the headers). */
CS.fetchBody = function (url, timeoutMs, read) {
  return CS.withTimeout(fetch(url, { credentials: 'omit' }).then(function (res) {
    if (!res.ok) throw new Error('HTTP ' + res.status + ' for ' + url);
    return read(res);
  }), timeoutMs || 15000, url);
};

/** GET a JSON document; rejects on non-2xx, bad JSON or timeout. */
CS.fetchJson = async function (url, timeoutMs) {
  return CS.fetchBody(url, timeoutMs, function (res) { return res.json(); });
};

CS.fetchText = async function (url, timeoutMs) {
  return CS.fetchBody(url, timeoutMs, function (res) { return res.text(); });
};

CS.debounce = function (fn, ms) {
  var t = null;
  return function () {
    var args = arguments, self = this;
    clearTimeout(t);
    t = setTimeout(function () { fn.apply(self, args); }, ms);
  };
};

/** 3725 -> "1:02:05", 65 -> "1:05". */
CS.formatTime = function (sec) {
  if (!isFinite(sec) || sec < 0) sec = 0;
  sec = Math.floor(sec);
  var h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
  var ss = (s < 10 ? '0' : '') + s;
  if (h > 0) return h + ':' + (m < 10 ? '0' : '') + m + ':' + ss;
  return m + ':' + ss;
};

/** True for a set value (0 counts: season 0 holds the specials). */
CS.has = function (v) { return v !== null && v !== undefined && v !== ''; };

CS.pad2 = function (n) { return (n < 10 ? '0' : '') + n; };

/** "S01E02". */
CS.episodeCode = function (season, episode) { return 'S' + CS.pad2(season) + 'E' + CS.pad2(episode); };

var toastTimer = null;
CS.toast = function (msg, ms) {
  var t = document.getElementById('toast');
  if (!t) return;
  t.textContent = msg;
  t.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(function () { t.classList.remove('show'); }, ms || 3200);
};

CS.log = function () {
  try { console.log.apply(console, ['[CosmiStream]'].concat(Array.prototype.slice.call(arguments))); } catch (e) { /* no console */ }
};

/** Lazy image loading for posters inside scrolled rows (IntersectionObserver exists on Chromium 51+). */
CS.lazy = (function () {
  var io = null;
  if ('IntersectionObserver' in window) {
    io = new IntersectionObserver(function (entries) {
      entries.forEach(function (en) {
        // Chromium 51-57 (Tizen 4 has 56) has no isIntersecting.
        if (!(en.isIntersecting === undefined ? en.intersectionRatio > 0 : en.isIntersecting)) return;
        var img = en.target;
        io.unobserve(img);
        if (img.getAttribute('data-src')) {
          img.src = img.getAttribute('data-src');
          img.removeAttribute('data-src');
        }
      });
    }, { rootMargin: '400px 800px' });
  }
  return function (img, src) {
    if (!src) return img;
    img.addEventListener('error', function () { img.classList.add('broken'); });
    if (io) { img.setAttribute('data-src', src); io.observe(img); } else img.src = src;
    return img;
  };
})();
