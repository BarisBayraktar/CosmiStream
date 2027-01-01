/*
 * CosmiStream TV - what other services know about a title: where to watch it, and, for a series, its own title and the
 * plots of it and its episodes in the app's language. As WatchPlatforms, HomeTitles and EpisodePlots in the desktop
 * and Android apps: TVmaze and Wikidata by IMDb id, and tabii's page of its own series.
 * GPL-3.0-or-later.
 */
(function () {
  /** Wikidata property -> service. Not Apple TV, Amazon and MUBI: theirs also list what is only sold or described. */
  var SERVICES = {
    P1874: 'Netflix',
    P7595: 'Disney+',
    P7596: 'Disney+',
    P13902: 'Disney+',
    P8298: 'HBO Max',
    P6466: 'Hulu',
    P6467: 'Hulu',
    P11330: 'Crunchyroll',
    P13147: 'Paramount+',
    P11815: 'Peacock'
  };

  /** By plain name. Loaded from the services when shown, so none are shipped with the app. */
  var ICONS = {
    'netflix': 'https://assets.nflxext.com/us/ffe/siteui/common/icons/nficon2016.png',
    'disney+': 'https://static-assets.bamgrid.com/product/disneyplus/favicons/disPlus-favicon-180x180.7d56f648dc95f591721935193bc827cb.png',
    'hbomax': 'https://www.hbomax.com/dotcom/img/hbomax/apple-touch-icon.png',
    'max': 'https://www.hbomax.com/dotcom/img/hbomax/apple-touch-icon.png',
    'hulu': 'https://assetshuluimcom-a.akamaihd.net/h3o/icons/favicon.ico.png',
    'crunchyroll': 'https://www.crunchyroll.com/build/assets/img/favicons/apple-touch-icon-v2-114x114.png',
    'paramount+': 'https://www.paramountplus.com/favicon.ico',
    'peacock': 'https://www.peacocktv.com/static/toolkit/0.53.0/peacock/favicons/apple-touch-icon_180x180.png',
    'tabii': 'https://www.tabii.com/favicon.ico',
    'primevideo': 'https://m.media-amazon.com/images/G/01/digital/video/DVUI/favicons/favicon-196x196.png',
    'amazonprimevideo': 'https://m.media-amazon.com/images/G/01/digital/video/DVUI/favicons/favicon-196x196.png',
    'appletv': 'https://tv.apple.com/assets/favicon/favicon-180.png',
    'appletv+': 'https://tv.apple.com/assets/favicon/favicon-180.png',
    'gain': 'https://www.gain.tv/apple-touch-icon.png',
    'exxen': 'https://www.exxen.com/favicon.png',
    'tod': 'https://www.todtv.com.tr/favicon.ico',
    'puhutv': 'https://img-puhutv.mncdn.com/assets/android-icon-192x192.png',
    'mubi': 'https://mubi.com/apple-touch-icon.png',
    'youtube': 'https://www.youtube.com/img/desktop/yt_1200.png',
    'dailymotion': 'https://static.neon-ssr.dailymotion.com/neon-user-ssr/static/favicons/android-icon-192x192.12ce02f3a914dc2f3d6d.png',
    'odysee': 'https://odysee.com/public/favicon_128.png',
    'broadwayhd': 'https://static.diceplatform.com/prod/original/dce.bhd/settings/Web_48x48.XdWQS.png',
    'nationaltheatreathome': 'https://dr56wvhu2c8zo.cloudfront.net/na316/assets/5244fe5d-552e-4791-beb6-a7da3121b8a9.png',
    'marqueetv': 'https://marquee.tv/images/favicon.ico',
    'globeplayer': 'https://player.shakespearesglobe.com/static/favicon/apple-touch-icon.59f504dfebda.png',
    'digitaltheatre': 'https://www.digitaltheatre.com/static/favicon/dtheatre/apple-touch-icon.png',
    'metoperaondemand': 'https://ondemand.metopera.org/favicon.ico',
    'royalballetandoperastream': 'https://static.roh.org.uk/images/favicons_rbo/apple-touch-icon.png',
    'glyndebourneencore': 'https://www.glyndebourne.com/wp-content/themes/glyndebourne/images/favicon/apple-touch-icon.png',
    'operavision': 'https://operavision.eu/sites/default/files/favicons/apple-touch-icon.png',
    'medicitv': 'https://www.medici.tv/favicon.ico',
    'stage+': 'https://www.stage-plus.com/apple-touch-icon.png'
  };

  var STAGE = ['BroadwayHD', 'National Theatre at Home', 'Marquee TV', 'Globe Player', 'Digital Theatre', 'Met Opera on Demand', 'Royal Ballet and Opera Stream', 'Glyndebourne Encore', 'OperaVision', 'medici.tv', 'STAGE+'];

  /** TVmaze names a show's language in English. */
  var LANGUAGES = { tr: 'Turkish', ar: 'Arabic', de: 'German', es: 'Spanish', fr: 'French', it: 'Italian', ja: 'Japanese',
    ko: 'Korean', nl: 'Dutch', pl: 'Polish', pt: 'Portuguese', ru: 'Russian', zh: 'Chinese' };
  var TABII = ['tr', 'es', 'ar'];
  var TABII_ID = /^https?:\/\/(?:www\.)?tabii\.com\/(?:.*[?&]dt=|(?:[a-z]{2}\/)?(?:detail|watch)\/)(\d+)/;

  function plain(name) { return String(name).toLowerCase().replace('plus', '+').replace(/[^a-z0-9+]/g, ''); }

  /** Remembers the answers of ask(key); a failed one is asked again. */
  function once(ask) {
    var known = {};
    return function (key) {
      if (!known[key]) known[key] = ask(key).catch(function (e) { delete known[key]; throw e; });
      return known[key];
    };
  }

  var show = once(function (id) {
    return fetchOr404('https://api.tvmaze.com/lookup/shows?imdb=' + id);
  });

  /** A JSON answer; null when the server has no such thing. */
  function fetchOr404(url) {
    return CS.fetchJson(url, 12000).catch(function (e) { if (/^HTTP 404/.test(e.message)) return null; throw e; });
  }

  var tabiiPage = once(async function (path) {
    var html = await CS.fetchText('https://www.tabii.com/' + path, 15000);
    var at = html.indexOf('<script id="__NEXT_DATA__"');
    if (at < 0) return null;
    at = html.indexOf('>', at) + 1;
    return JSON.parse(html.slice(at, html.indexOf('</script>', at))).props.pageProps.data;
  });

  /** What tabii's page says of one of its series in the app's language, or null. */
  async function tabii(id) {
    var l = CS.i18n.current();
    if (TABII.indexOf(l) < 0) return null;
    var s = await show(id), m = s && TABII_ID.exec(s.officialSite || '');
    return m ? tabiiPage(l + '/detail/' + m[1]) : null;
  }

  var services = once(async function (id) {
    var q = 'SELECT ?p WHERE { ?item wdt:P345 "' + id + '" . VALUES (?p ?d) { ' +
      Object.keys(SERVICES).map(function (p) { return '("' + p + '" wdt:' + p + ')'; }).join(' ') + ' } ?item ?d ?v . }';
    var body = await CS.fetchJson('https://query.wikidata.org/sparql?format=json&query=' + encodeURIComponent(q), 15000);
    return body.results.bindings.map(function (r) { return SERVICES[r.p.value]; });
  });

  var englishEpisodes = once(async function (id) {
    var s = await show(id);
    return s ? await fetchOr404('https://api.tvmaze.com/shows/' + s.id + '/episodes') || [] : [];
  });

  function imdb(id) { return /^tt\d+$/.test(id || ''); }

  /** ask()'s answer, or other when it can't be reached: every part is an extra to the page. */
  async function or(other, ask) {
    try { return await ask(); } catch (e) { CS.log('platforms', e.message); return other; }
  }

  CS.platforms = {
    STAGE: STAGE,

    /** Names of the streaming services that have a title; not necessarily in every country. */
    find: async function (type, id) {
      if (!imdb(id)) return [];
      var home = type === 'series' ? await or(null, function () { return show(id); }) : null;
      var names = home && home.webChannel && home.webChannel.name ? [home.webChannel.name] : [];
      names = names.concat(await or([], function () { return services(id); }));
      var seen = {};
      return names.filter(function (n) { var k = plain(n); return seen[k] ? false : (seen[k] = true); }).slice(0, 8);
    },

    /** {title, plot} of a series in the app's language, '' for what isn't known. */
    series: async function (id) {
      var out = { title: '', plot: '' };
      if (!imdb(id)) return out;
      var s = await or(null, function () { return show(id); });
      if (s && s.language && s.language === LANGUAGES[CS.i18n.current()]) out.title = s.name || '';
      var page = await or(null, function () { return tabii(id); });
      if (page && page.description) out.plot = String(page.description).trim();
      return out;
    },

    /** Resolves to plot(season, episode, own): the app language's, else own (Cinemeta's), else TVmaze's English one. */
    episodes: async function (id, missing) {
      var page = imdb(id) ? await or(null, function () { return tabii(id); }) : null;
      var english = missing && !page && imdb(id) ? await or([], function () { return englishEpisodes(id); }) : [];
      return function (season, episode, own) {
        // tabii numbers episodes through all seasons (season 2 starts with 11): here by their place in the season.
        var s = page && (page.seasons || []).filter(function (x) { return x.seasonNumber === season; })[0];
        var e = s && s.episodes && s.episodes[episode - 1];
        if (e && e.description) return String(e.description).trim();
        if (own) return own;
        var t = english.filter(function (x) { return x.season === season && x.number === episode; })[0];
        return t && t.summary ? new DOMParser().parseFromString(t.summary, 'text/html').body.textContent.trim() : '';
      };
    },

    /** The services as names with their logos. */
    row: function (names) {
      return CS.el('div.platforms', null, names.map(function (n) {
        var src = ICONS[plain(n)];
        return CS.el('span.platform', null, [
          src ? CS.el('img', { src: src, alt: '', onerror: function () { if (this.parentNode) this.parentNode.removeChild(this); } }) : null, n]);
      }));
    }
  };
})();
