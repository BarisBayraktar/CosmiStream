/*
 * CosmiStream TV - built-in profile avatars: the same set as the phone, Android TV and PC apps
 * (desktop BuiltInAvatars, exported to img/avatars/<index>.png in that order).
 * GPL-3.0-or-later.
 */
(function () {
  var NAMES = [
    'Planet', 'Moon', 'Rocket', 'Astronaut', 'Comet', 'Sun',
    'Alien', 'UFO', 'Black hole', 'Galaxy', 'Satellite', 'Stars',
    'HAL 9000', 'Monolith', 'Xenomorph', 'Ovomorph', 'Blade Runner', 'Starfleet',
    'Starship', 'Twin Suns', 'Lightsabers', 'Dark Helmet', 'Gotham Signal', 'Man of Steel',
    'Arc Reactor', 'Web-Slinger', 'Star Shield', 'Arrakis', 'Digital Rain', 'Time Machine'
  ];

  function index(id) {
    var m = /^b(\d+)$/.exec(String(id || ''));
    var i = m ? parseInt(m[1], 10) : -1;
    return i >= 0 && i < NAMES.length ? i : -1;
  }

  CS.avatars = {
    list: function () { return NAMES.map(function (n, i) { return { id: 'b' + i, label: n, bg: 'transparent' }; }); },
    has: function (id) { return index(id) >= 0; },
    /** Markup for the avatar picture (fills its box), or ''. */
    svg: function (id) {
      var i = index(id);
      return i < 0 ? '' : '<img src="img/avatars/' + i + '.png" alt="" style="width:100%;height:100%;display:block;border-radius:inherit">';
    },
    background: function (id) { return index(id) >= 0 ? 'transparent' : ''; },
    /** Fills [node] (an avatar box) for profile [name]: its chosen picture, else its first letter on [fallbackBg]. */
    paint: function (node, name, fallbackBg) {
      var id = CS.store.profileAvatar(name);
      if (index(id) >= 0) {
        node.innerHTML = CS.avatars.svg(id);
        node.style.background = 'transparent';
        node.classList.add('has-avatar');
      } else {
        node.textContent = (name || '?').charAt(0).toUpperCase();
        if (fallbackBg) node.style.background = fallbackBg;
        node.classList.remove('has-avatar');
      }
    }
  };
})();
