/*
 * CosmiStream TV - update notice.
 * Copyright (C) CosmiStream contributors. GPL-3.0-or-later.
 *
 * TV apps can't install packages themselves, so this only tells the user that a newer CosmiStream exists and how
 * their TV gets it: TizenBrew loads the newest published module on the next start (Samsung); Homebrew Channel
 * offers the update from the CosmiStream repository (LG, see tv-app/README.md). Checked at most once a day, a few
 * seconds after start, against GitHub's releases API (it allows cross-origin requests).
 */
var CS = window.CS || {};
window.CS = CS;

CS.update = (function () {
  var API = 'https://api.github.com/repos/BarisBayraktar/CosmiStream/releases/latest';
  var KEY_CHECKED = 'cs.update.checkedAt';
  var KEY_LATEST = 'cs.update.latest';
  var DAY = 24 * 60 * 60 * 1000;

  /** -1 / 0 / 1 comparing "0.6.4" style versions (missing parts count as 0). */
  function compare(a, b) {
    var x = String(a).replace(/^v/i, '').split('.'), y = String(b).replace(/^v/i, '').split('.');
    for (var i = 0; i < Math.max(x.length, y.length); i++) {
      var p = parseInt(x[i] || '0', 10) || 0, q = parseInt(y[i] || '0', 10) || 0;
      if (p !== q) return p < q ? -1 : 1;
    }
    return 0;
  }

  function get(k) { try { return localStorage.getItem(k); } catch (e) { return null; } }
  function set(k, v) { try { localStorage.setItem(k, v); } catch (e) { /* private mode */ } }

  /** The newer version found by the last check, or null. */
  function available() {
    var latest = get(KEY_LATEST);
    return latest && compare(CS.VERSION, latest) < 0 ? latest : null;
  }

  /** How this TV gets the update (shown in the notice and in Settings → About). */
  function howTo() {
    if (CS.platform.name === 'tizen') return CS.t('TizenBrew installs it the next time you start CosmiStream.');
    if (CS.platform.name === 'webos') return CS.t('Update it in Homebrew Channel (CosmiStream repository).');
    return CS.t('Reload the page to get it.');
  }

  function notify(latest) {
    CS.toast(CS.t('CosmiStream {0} is available.').replace('{0}', latest) + ' ' + howTo(), 9000);
  }

  function check() {
    var last = parseInt(get(KEY_CHECKED) || '0', 10) || 0;
    if (Date.now() - last < DAY) {
      var known = available();
      if (known) notify(known);
      return;
    }
    set(KEY_CHECKED, String(Date.now()));
    var done = false;
    var xhr = new XMLHttpRequest();
    xhr.open('GET', API, true);
    xhr.setRequestHeader('Accept', 'application/vnd.github+json');
    xhr.timeout = 15000;
    xhr.onload = function () {
      if (done || xhr.status !== 200) return;
      done = true;
      try {
        var tag = JSON.parse(xhr.responseText).tag_name;
        if (!tag) return;
        var latest = String(tag).replace(/^v/i, '');
        set(KEY_LATEST, latest);
        if (compare(CS.VERSION, latest) < 0) notify(latest);
      } catch (e) { /* not JSON: ignore */ }
    };
    xhr.send();
  }

  function init() { setTimeout(check, 6000); }

  return { init: init, available: available, howTo: howTo, compare: compare };
})();
