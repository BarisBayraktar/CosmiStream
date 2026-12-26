/*
 * CosmiStream TV - UI translations. English strings are the keys; Turkish reuses the desktop app's wording
 * (desktop/src/main/java/app/cosmistream/I18n.java) where the same string exists there.
 * GPL-3.0-or-later.
 */
(function () {
  var LANGUAGES = [
    { code: 'en', name: 'English' },
    { code: 'tr', name: 'Türkçe' }
  ];

  var TABLES = {
    tr: {
      // Navigation and rows
      'Home': 'Ana Sayfa',
      'Search': 'Ara',
      'Settings': 'Ayarlar',
      'Continue watching': 'İzlemeye devam et',
      'Popular movies': 'Popüler filmler',
      'Popular series': 'Popüler diziler',
      'Documentaries': 'Belgeseller',
      'Cartoons': 'Çizgi Filmler',
      'Checking the audio…': 'Ses kontrol ediliyor…',
      'This channel\'s server doesn\'t let browsers play it. Connect CosmiStream on your PC (Settings \u2192 Streaming) and it plays through the PC.':
        'Bu kanalın sunucusu tarayıcıların oynatmasına izin vermiyor. Bilgisayarınızdaki CosmiStream\'i bağlayın (Ayarlar \u2192 Yayın), kanal bilgisayar üzerinden oynar.',
      'HEVC: can\'t play in this browser': 'HEVC: bu tarayıcıda oynatılamaz',
      'Starting the stream took too long': 'Yayını başlatmak çok uzun sürdü',
      'Finding peers...': 'Eşler aranıyor...',
      'Avatar': 'Avatar',
      'Letter': 'Harf',
      'Theater': 'Tiyatro',
      'Free documentaries': 'Ücretsiz belgeseller',
      'Free cartoons': 'Ücretsiz çizgi filmler',
      'Recommended': 'Önerilenler',
      'More': 'Daha fazla',
      'Nothing here yet.': 'Burada henüz bir şey yok.',
      'Plays, opera and ballet from theater channels play through CosmiStream on your PC. Connect it in Settings \u2192 Streaming.':
        'Tiyatro kanallarındaki oyunlar, opera ve bale bilgisayarınızdaki CosmiStream üzerinden oynar. Ayarlar \u2192 Yayın bölümünden bağlayın.',
      'Interface': 'Arayüz',
      'Themes': 'Temalar',
      'Playback': 'Oynatma',
      'Streaming': 'Yayın',
      'Live TV': 'Canlı TV',
      'Library': 'Kitaplık',
      'Popular documentaries': 'Popüler belgeseller',
      'Top rated documentaries': 'En beğenilen belgeseller',
      'Top rated documentary series': 'En beğenilen belgesel diziler',
      'Popular animated films': 'Popüler animasyon filmleri',
      'Top rated animated films': 'En beğenilen animasyon filmleri',
      'Top rated animated series': 'En beğenilen animasyon diziler',
      'Saved': 'Kaydedilenler',
      'Add to Library': 'Kitaplığa ekle',
      'In Library ✓': 'Kitaplıkta ✓',
      'Your Library is empty. Add titles with "Add to Library" on their page; what you watch shows up here too.':
        'Kitaplığınız boş. Bir yapımın sayfasındaki "Kitaplığa ekle" ile ekleyin; izledikleriniz de burada görünür.',
      'Country': 'Ülke',
      '{n} channels · iptv-org': '{n} kanal · iptv-org',
      'No channels for this country.': 'Bu ülke için kanal yok.',
      "Couldn't load channels": 'Kanallar yüklenemedi',
      // Picture / HDR
      'Picture': 'Görüntü',
      'Videos play in this TV\'s own player, so its picture processor handles upscaling, motion, frame rate and HDR. Adjust them in the TV\'s picture settings.':
        'Videolar bu TV\'nin kendi oynatıcısında oynar; ölçekleme, hareket, kare hızı ve HDR\'yi TV\'nin görüntü işlemcisi üstlenir. Bunları TV\'nin görüntü ayarlarından değiştirebilirsiniz.',
      'This TV can\'t show Dolby Vision: Dolby Vision + HDR10 files play in HDR10, and a Dolby Vision-only source plays an HDR10 copy of the title instead.':
        'Bu TV Dolby Vision gösteremez: Dolby Vision + HDR10 dosyalar HDR10 olarak oynar, yalnızca Dolby Vision olan bir kaynak yerine başlığın HDR10 kopyası oynatılır.',
      'Dolby Vision only': 'Yalnızca Dolby Vision',
      'This TV can\'t show Dolby Vision: playing the HDR10 version': 'Bu TV Dolby Vision gösteremez: HDR10 sürümü oynatılıyor',
      'No HDR10 version found: colours may look wrong on this TV': 'HDR10 sürümü bulunamadı: bu TV\'de renkler bozuk görünebilir',
      'Not reported': 'Bildirilmiyor',
      'Yes': 'Evet',
      'No': 'Hayır',
      'Documentary series': 'Belgesel dizileri',
      'Animation': 'Animasyon',
      'Animated series': 'Animasyon dizileri',
      'Movies': 'Filmler',
      'Series': 'Diziler',
      'Nothing here yet': 'Burada henüz bir şey yok',
      'Could not load this row': 'Bu satır yüklenemedi',
      '{time} left': '{time} kaldı',
      'Press Back again to exit': 'Çıkmak için Geri tuşuna tekrar basın',
      'CosmiStream {0} is available.': 'CosmiStream {0} yayımlandı.',
      'TizenBrew installs it the next time you start CosmiStream.': 'TizenBrew, CosmiStream’i bir sonraki açışınızda kurar.',
      'Update it in Homebrew Channel (CosmiStream repository).': 'Homebrew Channel’dan güncelleyin (CosmiStream deposu).',
      'Reload the page to get it.': 'Almak için sayfayı yenileyin.',
      'Connected to {name}': '{name} cihazına bağlı',

      // Search
      'Search movies and series': 'Film ve dizi ara',
      'Type a title to search': 'Aramak için bir ad yazın',
      'Searching…': 'Aranıyor…',
      'Search failed': 'Arama başarısız',
      'Results for “{q}”': '“{q}” için sonuçlar',
      'No results for “{q}”': '“{q}” için sonuç yok',
      'Space': 'Boşluk',
      'Clear': 'Temizle',

      // Details
      'Watch': 'İzle',
      'Watch {code}': '{code} izle',
      'Resume at {time}': '{time} konumundan devam et',
      'Resume {code} at {time}': '{code} bölümüne {time} konumundan devam et',
      'Cast': 'Oyuncular',
      'Seasons': 'Sezonlar',
      'Season {n}': '{n}. Sezon',
      'Specials': 'Özel bölümler',
      'Episodes': 'Bölümler',
      'Episode {n}': '{n}. Bölüm',
      'Airs {date}': '{date} tarihinde yayında',
      'No episodes listed': 'Listelenmiş bölüm yok',
      'Could not load this title': 'Bu yapım yüklenemedi',
      'Back': 'Geri',

      // Sources
      'Language': 'Dil',
      'All': 'Tümü',
      'Loading sources…': 'Kaynaklar yükleniyor…',
      'Looking for sources…': 'Kaynaklar aranıyor…',
      '{n} sources': '{n} kaynak',
      'No sources found': 'Kaynak bulunamadı',
      'No add-on offers streams for this title': 'Bu yapım için yayın sunan eklenti yok',
      'CosmiStream server did not answer': 'CosmiStream sunucusu yanıt vermedi',
      'Torrents need CosmiStream on your network (Settings)': 'Torrentler için ağınızda CosmiStream gerekir (Ayarlar)',
      'Needs CosmiStream on your network': 'Ağınızda CosmiStream gerekir',
      'This stream type is not supported on TV': 'Bu yayın türü TV’de desteklenmiyor',
      'Torrent': 'Torrent',
      'Plugin': 'Eklenti',

      // Player
      'Loading…': 'Yükleniyor…',
      'Buffering…': 'Arabelleğe alınıyor…',
      'Starting the stream on your CosmiStream…': 'Yayın CosmiStream’de başlatılıyor…',
      'Audio': 'Ses',
      'Subtitles': 'Altyazılar',
      'Off': 'Kapalı',
      'In the stream': 'Yayının içinde',
      'Add-on': 'Eklenti',
      'Track {n}': '{n}. parça',
      'This video has one audio track': 'Bu videoda tek ses parçası var',
      'This TV does not list the audio tracks of this video': 'Bu TV, bu videonun ses parçalarını listelemiyor',
      'Could not load these subtitles': 'Bu altyazılar yüklenemedi',
      'Nothing to choose from': 'Seçilecek bir şey yok',
      'Playback failed': 'Oynatma başarısız',
      'The stream could not be played': 'Yayın oynatılamadı',
      'The server returned no stream': 'Sunucu yayın döndürmedi',
      'No source': 'Kaynak yok',

      // Settings
      'Interface language': 'Arayüz dili',
      'Automatic': 'Otomatik',
      'CosmiStream on your network': 'Ağınızdaki CosmiStream',
      'Torrents, CloudStream, Kodi and other sources play through CosmiStream on your PC. Enter its address, for example 192.168.1.20:11475, and the PIN it shows under Settings → Streaming → TV app.':
        'Torrentler, CloudStream, Kodi ve diğer kaynaklar bilgisayarınızdaki CosmiStream üzerinden oynatılır. Adresini (örneğin 192.168.1.20:11475) ve Ayarlar → Yayın → TV uygulaması altında gösterdiği PIN’i girin.',
      'Connect': 'Bağlan',
      'Forget': 'Unut',
      'Connecting…': 'Bağlanıyor…',
      'Not connected': 'Bağlı değil',
      'Not a CosmiStream server': 'Bu bir CosmiStream sunucusu değil',
      'Could not reach the server': 'Sunucuya ulaşılamadı',
      'Enter the address of the PC running CosmiStream': 'CosmiStream çalışan bilgisayarın adresini girin',
      'Enter the PIN shown on your PC': 'Bilgisayarınızda gösterilen PIN’i girin',
      'Pair with CosmiStream': 'CosmiStream ile eşleştir',
      'On the PC: Settings → Streaming → TV app': 'Bilgisayarda: Ayarlar → Yayın → TV uygulaması',
      'PIN': 'PIN',
      'Asking CosmiStream on your PC…': 'Bilgisayarınızdaki CosmiStream’e soruluyor…',
      'Starting torrent… (this can take a minute)': 'Torrent başlatılıyor… (bu bir dakika sürebilir)',
      'Add-ons': 'Eklentiler',
      'Stremio add-on manifest URLs. Streams with a direct link play on the TV; torrents need CosmiStream on your network.':
        'Stremio eklenti manifest adresleri. Doğrudan bağlantılı yayınlar TV’de oynar; torrentler için ağınızda CosmiStream gerekir.',
      'Add': 'Ekle',
      'Added {name}': '{name} eklendi',
      'Remove': 'Kaldır',
      'Reset to defaults': 'Varsayılanlara dön',
      'No add-ons installed': 'Yüklü eklenti yok',
      'Not loaded yet': 'Henüz yüklenmedi',
      'Could not add the add-on': 'Eklenti eklenemedi',
      'Enter an add-on URL': 'Bir eklenti adresi girin',
      'This add-on is already installed': 'Bu eklenti zaten yüklü',
      'Preferred audio language': 'Tercih edilen ses dili',
      'Sources in this language are listed first, and this audio track is picked when a video has several.':
        'Bu dildeki kaynaklar önce listelenir; bir videoda birden çok ses parçası varsa bu seçilir.',
      'Video default': 'Videonun varsayılanı',
      'Preferred subtitle language': 'Tercih edilen altyazı dili',
      'Subtitles in this language are turned on automatically.': 'Bu dildeki altyazılar otomatik olarak açılır.',
      'About': 'Hakkında',
      'Free software under the GNU GPL v3 or later. Includes hls.js (Apache-2.0).':
        'GNU GPL v3 veya sonrası altında özgür yazılım. hls.js (Apache-2.0) içerir.',
      'Metadata from Cinemeta. CosmiStream hosts no content.': 'Meta veriler Cinemeta’dan. CosmiStream içerik barındırmaz.',

      // Languages (as in the desktop app)
      'dubbed': 'dublaj',
      'subtitles': 'altyazı',
      'Multi audio': 'Çoklu ses',
      'Unspecified': 'Belirtilmemiş',
      'Turkish': 'Türkçe',
      'English': 'İngilizce',
      'Italian': 'İtalyanca',
      'Spanish': 'İspanyolca',
      'French': 'Fransızca',
      'German': 'Almanca',
      'Russian': 'Rusça',
      'Ukrainian': 'Ukraynaca',
      'Portuguese': 'Portekizce',
      'Hindi': 'Hintçe',
      'Japanese': 'Japonca',
      'Korean': 'Korece',
      'Chinese': 'Çince',
      'Arabic': 'Arapça',
      'Polish': 'Lehçe',
      'Dutch': 'Felemenkçe',
      'Hungarian': 'Macarca',
      'Czech': 'Çekçe',
      'Greek': 'Yunanca',
      'Hebrew': 'İbranice',
      'Persian': 'Farsça',
      'Swedish': 'İsveççe',
      'Vietnamese': 'Vietnamca',
      'Thai': 'Tayca',
      'Indonesian': 'Endonezce',
      'Norwegian': 'Norveççe',
      'Danish': 'Danca',
      'Finnish': 'Fince',
      'Romanian': 'Rumence',
      'Bulgarian': 'Bulgarca',
      'Serbian': 'Sırpça',
      'Croatian': 'Hırvatça',

      // Profile / welcome screen & backgrounds
      'Choose a profile': 'Bir profil seçin',
      'Edit profiles': 'Profilleri düzenle',
      'Done editing': 'Düzenlemeyi bitir',
      'Pick who\'s watching on this device': 'Bu cihazda kimin izlediğini seçin',
      'Select a profile to rename or remove it': 'Yeniden adlandırmak veya silmek için bir profil seçin',
      'Profiles are stored locally on this device': 'Profiller bu cihazda yerel olarak saklanır',
      'Add Profile': 'Profil Ekle',
      'Enter a profile name': 'Bir profil adı girin',
      'Profile name': 'Profil adı',
      'Please enter a name.': 'Lütfen bir ad girin.',
      'A profile with that name already exists.': 'Bu adda bir profil zaten var.',
      'Rename or remove this profile': 'Bu profili yeniden adlandırın veya silin',
      'Save': 'Kaydet',
      'Cancel': 'İptal',
      'Theme': 'Tema',
      'Changes the palette across the app and the profile screen background.': 'Uygulama genelindeki renk paletini ve profil ekranı arka planını değiştirir.',
      'Profile screen background': 'Profil ekranı arka planı',
      'Shown behind "Choose a profile", automatically adapted to your active theme.': '"Bir profil seçin" ekranının arkasında gösterilir ve aktif temanıza otomatik uyum sağlar.',
      'Preview profile screen': 'Profil ekranını önizle',
      'Astro & Cinema': 'Astro ve Sinema',
      'Sci-Fi': 'Bilim Kurgu',
      'Comic': 'Çizgi Roman',
      'Classic (Original)': 'Klasik (Orijinal)',
      'Solid': 'Düz Renk'
    }
  };

  var current = 'en';

  function detect() {
    var langs = [];
    if (navigator.languages) langs = langs.concat(Array.prototype.slice.call(navigator.languages));
    if (navigator.language) langs.push(navigator.language);
    for (var i = 0; i < langs.length; i++) {
      var base = String(langs[i] || '').toLowerCase().split(/[-_]/)[0];
      if (LANGUAGES.some(function (l) { return l.code === base; })) return base;
    }
    return 'en';
  }

  CS.i18n = {
    LANGUAGES: LANGUAGES,
    init: function () {
      var pref = CS.store.settings().uiLanguage;
      current = pref && pref !== 'auto' && LANGUAGES.some(function (l) { return l.code === pref; }) ? pref : detect();
    },
    current: function () { return current; }
  };

  /** Translates key and fills {placeholders}. */
  CS.t = function (key, vars) {
    var table = TABLES[current];
    var s = table && Object.prototype.hasOwnProperty.call(table, key) ? table[key] : key;
    if (vars) Object.keys(vars).forEach(function (k) { s = s.split('{' + k + '}').join(String(vars[k])); });
    return s;
  };
})();
