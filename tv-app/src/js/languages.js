/*
 * CosmiStream TV - stream languages, a simplified port of the desktop CosmiStream.languagesOf:
 * flag emoji (Torrentio writes them), language words / release tags, the script of the text,
 * "Multi audio" and dubbed vs. subtitled releases.
 * GPL-3.0-or-later.
 *
 * Chromium 56 has no lookbehind, no \p{Script} and no inline (?i:) groups, so word boundaries are
 * spelled out with a consumed prefix and a lookahead, and short tags are matched case-sensitively.
 */
(function () {
  /** Flag country code -> language. */
  var FLAG_LANG = {
    TR: 'Turkish', GB: 'English', US: 'English', AU: 'English', CA: 'English', IT: 'Italian', ES: 'Spanish',
    MX: 'Spanish', AR: 'Spanish', FR: 'French', DE: 'German', AT: 'German', RU: 'Russian', UA: 'Ukrainian',
    PT: 'Portuguese', BR: 'Portuguese', JP: 'Japanese', KR: 'Korean', CN: 'Chinese', TW: 'Chinese', HK: 'Chinese',
    IN: 'Hindi', SA: 'Arabic', AE: 'Arabic', EG: 'Arabic', PL: 'Polish', NL: 'Dutch', SE: 'Swedish',
    NO: 'Norwegian', DK: 'Danish', FI: 'Finnish', GR: 'Greek', HU: 'Hungarian', CZ: 'Czech', RO: 'Romanian',
    BG: 'Bulgarian', IL: 'Hebrew', IR: 'Persian', TH: 'Thai', VN: 'Vietnamese', ID: 'Indonesian', RS: 'Serbian',
    HR: 'Croatian', SK: 'Slovak', LT: 'Lithuanian', LV: 'Latvian', EE: 'Estonian', MY: 'Malay', PH: 'Filipino'
  };

  /** [language, case-insensitive words, case-sensitive release tags]. */
  var LANG_WORDS = [
    ['Turkish', 'turkish|türkçe|turkce|dublaj|altyaz[ıi]|tr ?dub', 'TR|TUR'],
    ['English', 'english', 'ENG|EN'],
    ['Italian', 'italian|italiano', 'ITA'],
    ['Spanish', 'spanish|español|espanol|latino|castellano', 'SPA|ESP|LAT'],
    ['French', 'french|français|truefrench|vostfr|vff|vf2', 'FRE|FRA|VF'],
    ['German', 'german|deutsch', 'GER|DEU'],
    ['Russian', 'russian', 'RUS'],
    ['Ukrainian', 'ukrainian', 'UKR'],
    ['Portuguese', 'portuguese|português|dublado|legendado', 'POR|PT-BR'],
    ['Hindi', 'hindi', 'HIN'],
    ['Japanese', 'japanese', 'JPN|JAP'],
    ['Korean', 'korean', 'KOR'],
    ['Chinese', 'chinese|mandarin|cantonese', 'CHI|CHS|CHT'],
    ['Arabic', 'arabic', 'ARA'],
    ['Polish', 'polish|polski|lektor', 'PL|POL'],
    ['Dutch', 'dutch|nederlands', 'NLD|DUT'],
    ['Hungarian', 'hungarian', 'HUN'],
    ['Czech', 'czech', 'CZE|CZ'],
    ['Greek', 'greek', 'GRE'],
    ['Hebrew', 'hebrew', 'HEB'],
    ['Persian', 'persian|farsi', 'PER'],
    ['Swedish', 'swedish', 'SWE'],
    ['Vietnamese', 'vietnamese', 'VIE'],
    ['Thai', 'thai', 'THA'],
    ['Indonesian', 'indonesian', 'IND']
  ];

  // A "word character" for boundaries: ASCII word chars plus Latin-1/Extended letters (ç, ı, ş, ü...).
  var W = 'A-Za-z0-9_À-ɏ';
  var PRE = '(?:^|[^' + W + '])';
  var POST = '(?=$|[^' + W + '])';

  function wordRe(alts, flags) { return new RegExp(PRE + '(?:' + alts + ')' + POST, flags || ''); }

  var COMPILED = LANG_WORDS.map(function (row) {
    return { lang: row[0], words: wordRe(row[1], 'i'), tags: wordRe(row[2]), alts: row[1] + '|' + row[2] };
  });

  var MULTI_AUDIO = wordRe('multi|multi-?audio|dual[ .-]?audio|dual', 'i');

  /** [language, dub|sub, words that say it]. */
  var DUB_SUB = [
    ['Turkish', 'dub', wordRe('dublaj|dublajl[ıi]|tr[ ._-]?dub|türkçe[ ._-]?dub[' + W + ']*|turkce[ ._-]?dub[' + W + ']*', 'i')],
    ['Turkish', 'sub', wordRe('altyaz[ıi]|altyaz[ıi]l[ıi]|tr[ ._-]?sub[' + W + ']*|türkçe[ ._-]?altyaz[' + W + ']*|turkce[ ._-]?altyaz[' + W + ']*', 'i')],
    ['Portuguese', 'dub', wordRe('dublado|dual[ ._-]?áudio', 'i')],
    ['Portuguese', 'sub', wordRe('legendado', 'i')],
    ['Spanish', 'dub', wordRe('doblado|doblaje|audio[ ._-]?latino', 'i')],
    ['Spanish', 'sub', wordRe('subtitulado|subtitulos|subtítulos', 'i')],
    ['French', 'sub', wordRe('vostfr|vost', 'i')],
    ['French', 'dub', wordRe('vff|vf2|truefrench', 'i')],
    ['Polish', 'dub', wordRe('lektor|dubbing[ ._-]?pl', 'i')],
    ['Polish', 'sub', wordRe('napisy', 'i')],
    ['Italian', 'sub', wordRe('sub[ ._-]?ita', 'i')],
    ['Russian', 'dub', /(?:дубляж|dub[ ._-]?rus)/i],
    ['Russian', 'sub', /субтитры/i]
  ];

  // Generic "<lang> dub" / "<lang> subs" next to a language tag.
  var DUB_GENERIC = COMPILED.map(function (c) {
    var tag = '(?:' + c.alts + ')';
    return {
      lang: c.lang,
      dub: new RegExp(PRE + tag + '[\\s._-]*(?:dub|dubbed|dublaj|dubbing|audio)' + POST + '|dubbed (?:in )?' + tag + POST, 'i'),
      sub: new RegExp(PRE + tag + '[\\s._-]*(?:sub|subs|subbed|subtitles?|altyaz[ıi]l?[ıi]?)' + POST + '(?![\\s._-]*[A-Za-z]{2,3}' + POST + ')'
        + '|' + PRE + '(?:sub|subs|subtitles?)[\\s._:-]*' + tag + POST, 'i')
    };
  });

  function add(out, v) { if (out.indexOf(v) < 0) out.push(v); }

  /** Languages of a free-form stream text, e.g. ["Turkish", "Turkish (dubbed)", "Multi audio"]. */
  function languagesOfText(text) {
    var t = String(text || '');
    var out = [];
    // Flag emoji: two regional-indicator symbols (Array.from walks code points).
    var cps = Array.from(t).map(function (ch) { return ch.codePointAt(0); });
    for (var i = 0; i + 1 < cps.length; i++) {
      if (cps[i] >= 0x1F1E6 && cps[i] <= 0x1F1FF && cps[i + 1] >= 0x1F1E6 && cps[i + 1] <= 0x1F1FF) {
        var cc = String.fromCharCode(65 + cps[i] - 0x1F1E6) + String.fromCharCode(65 + cps[i + 1] - 0x1F1E6);
        if (FLAG_LANG[cc]) add(out, FLAG_LANG[cc]);
        i++;
      }
    }
    COMPILED.forEach(function (c) { if (c.words.test(t) || c.tags.test(t)) add(out, c.lang); });
    // The script of the text itself.
    if (/[Ѐ-ӿ]/.test(t) && out.indexOf('Ukrainian') < 0) add(out, 'Russian');
    if (/[؀-ۿ]/.test(t) && out.indexOf('Persian') < 0) add(out, 'Arabic');
    if (/[֐-׿]/.test(t)) add(out, 'Hebrew');
    if (/[Ͱ-Ͽ]/.test(t)) add(out, 'Greek');
    if (/[฀-๿]/.test(t)) add(out, 'Thai');
    if (/[가-힯ᄀ-ᇿ]/.test(t)) add(out, 'Korean');
    if (/[぀-ヿ]/.test(t)) add(out, 'Japanese');
    else if (/[一-鿿]/.test(t)) add(out, 'Chinese');
    var multi = MULTI_AUDIO.test(t);
    if (multi || out.length >= 3) add(out, 'Multi audio');
    DUB_SUB.forEach(function (d) {
      if (!d[2].test(t)) return;
      add(out, d[0]);
      add(out, d[0] + (d[1] === 'dub' ? ' (dubbed)' : ' (subtitles)'));
    });
    DUB_GENERIC.forEach(function (g) {
      if (out.indexOf(g.lang) < 0) return;
      if (g.dub.test(t)) add(out, g.lang + ' (dubbed)');
      if (g.sub.test(t)) add(out, g.lang + ' (subtitles)');
    });
    // An explicit dual / multi-audio release carries its non-English languages as audio.
    if (multi) {
      out.slice().forEach(function (l) {
        if (l.indexOf('(') >= 0 || l === 'English' || l === 'Multi audio' || out.indexOf(l + ' (subtitles)') >= 0) return;
        add(out, l + ' (dubbed)');
      });
    }
    return out;
  }

  /** Sort keys for the filter chips: languages (X, X dubbed, X subtitles), then Multi audio, then Unspecified. */
  function compareKeys(a, b) {
    function tail(k) { return k === 'Unspecified' ? 2 : k === 'Multi audio' ? 1 : 0; }
    function base(k) { var i = k.indexOf(' ('); return i < 0 ? k : k.slice(0, i); }
    function rank(k) { return /\(dubbed\)$/.test(k) ? 1 : /\(subtitles\)$/.test(k) ? 2 : 0; }
    if (tail(a) !== tail(b)) return tail(a) - tail(b);
    if (base(a) !== base(b)) return base(a) < base(b) ? -1 : 1;
    return rank(a) - rank(b);
  }

  /** "Turkish (dubbed)" -> "Turkish · dubbed" (translated). */
  function label(key) {
    var m = /^(.+) \((dubbed|subtitles)\)$/.exec(key);
    if (!m) return CS.t(key);
    return CS.t(m[1]) + ' · ' + CS.t(m[2]);
  }

  /** Language name -> ISO 639-1 / 639-2 codes, for matching media tracks and add-on subtitles. */
  var CODES = {
    English: ['en', 'eng'], Turkish: ['tr', 'tur'], Italian: ['it', 'ita'], Spanish: ['es', 'spa', 'spl', 'spn'],
    French: ['fr', 'fre', 'fra'], German: ['de', 'ger', 'deu'], Russian: ['ru', 'rus'], Ukrainian: ['uk', 'ukr'],
    Portuguese: ['pt', 'por', 'pob', 'pt-br'], Hindi: ['hi', 'hin'], Japanese: ['ja', 'jpn'], Korean: ['ko', 'kor'],
    Chinese: ['zh', 'chi', 'zho', 'zht', 'zhs'], Arabic: ['ar', 'ara'], Polish: ['pl', 'pol'], Dutch: ['nl', 'dut', 'nld'],
    Hungarian: ['hu', 'hun'], Czech: ['cs', 'cze', 'ces'], Greek: ['el', 'gre', 'ell'], Hebrew: ['he', 'heb'],
    Persian: ['fa', 'per', 'fas'], Swedish: ['sv', 'swe'], Vietnamese: ['vi', 'vie'], Thai: ['th', 'tha'],
    Indonesian: ['id', 'ind'], Norwegian: ['no', 'nor', 'nob'], Danish: ['da', 'dan'], Finnish: ['fi', 'fin'],
    Romanian: ['ro', 'rum', 'ron'], Bulgarian: ['bg', 'bul'], Serbian: ['sr', 'srp', 'scc'], Croatian: ['hr', 'hrv']
  };

  /** Language name from a code or a name ("tur", "tr-TR", "Turkish", "Türkçe"), or the input itself. */
  function nameOf(codeOrName) {
    if (!codeOrName) return '';
    var c = String(codeOrName).trim().toLowerCase();
    var names = Object.keys(CODES);
    for (var i = 0; i < names.length; i++) {
      var n = names[i];
      if (n.toLowerCase() === c || CODES[n].indexOf(c) >= 0 || CODES[n].indexOf(c.split(/[-_]/)[0]) >= 0) return n;
    }
    var hit = languagesOfText(codeOrName).filter(function (l) { return l.indexOf('(') < 0 && l !== 'Multi audio'; });
    return hit.length ? hit[0] : String(codeOrName);
  }

  /** True when a track language (code or name) is the given language name. */
  function matches(trackLang, languageName) {
    if (!trackLang || !languageName) return false;
    return nameOf(trackLang) === languageName;
  }

  CS.languages = {
    ofText: languagesOfText,
    compareKeys: compareKeys,
    label: label,
    nameOf: nameOf,
    matches: matches,
    /** Languages offered as preferred audio / subtitle languages in Settings. */
    CHOICES: ['English', 'Turkish', 'German', 'French', 'Spanish', 'Italian', 'Portuguese', 'Russian', 'Arabic',
      'Dutch', 'Polish', 'Japanese', 'Korean', 'Chinese', 'Hindi']
  };
})();
