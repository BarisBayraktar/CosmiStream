<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (Koyu)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (Açık)" width="180" />
</p>

# CosmiStream

[![Obtainium'dan edinin](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Barış'ın F-Droid deposundan edinin](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · **Türkçe** · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream; **GNU/Linux**, **Android** ve **Android TV** için özgür (GPLv3+), gizliliği önceleyen bir medya merkezidir.
**Windows**, **macOS**, **BSD'ler** (FreeBSD, OpenBSD, NetBSD, DragonFly BSD), **GNU/Hurd** ve
**Samsung (Tizen) / LG (webOS) akıllı TV'ler** için deneysel sürümleri de vardır.
Eklenti yayınlarınızı, torrentleri, kendi Jellyfin / Emby / Silo sunucunuzu, yerel dosyaları, Canlı TV'yi ve resmî
YouTube içeriklerini tek bir oynatıcıda bir araya getirir: Trakt, FOSS ve bulut izleme takipçileri, bir çıkış takvimi,
hem Android TV hem PC'de 10-foot TV arayüzü ve Birlikte İzle ile; reklam, analiz, hesap ya da Google hizmetleri olmadan.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **İnsan incelemesine açığız.** Kodu okursanız, bir sürümü denerseniz ya da güvenliğini incelerseniz lütfen [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream) üzerinde bir kayıt (issue) ya da birleştirme isteği açın: her bulgu işe yarar.
>
> **Yapay zekâ beyanı.** Daha önce medya merkezi uygulaması geliştirme deneyimi olmayan bir astrofizik öğrencisiyim; bu yüzden CosmiStream,
> benim yönlendirmem, testlerim, incelemem ve yinelemelerim altında önemli ölçüde yapay zekâ desteğiyle geliştirildi.
>
> Şeffaflık adına, yapay zekâ destekli yazılım projelerimi Codeberg yerine, uygun olduğunda bir GitHub yansısıyla
> birlikte CodeFloe'da barındırıyorum. Codeberg hesabımı araştırmalarım ve yapay zekâ desteği almamış ya da yalnızca
> hafifçe almış yazılımlar için ayırıyorum.
>
> CosmiStream özgür yazılım olmaya devam ediyor: kaynak kodu herkese açık, yapay zekâ desteği kullanımı açıkça
> beyan ediliyor ve topluluk incelemelerine ve katkılarına kapımız açık.

## Ekran görüntüleri

### TV ve telefon

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Android TV'de ve bir telefonda Ana Sayfa" />
      <h3>Ana Sayfa</h3>
      Popüler olanların yer aldığı bir vitrin, Bugünün İlk 10'u ve Cinemeta'dan, eklentilerinizden, Jellyfin'den ve Trakt'tan satırlar.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="Android TV'de ve bir telefonda bir dizinin sayfası" />
      <h3>Başlık sayfaları</h3>
      Puanlar, oyuncular, sezonlar ve eklentilerinizden, torrentlerden, uzantılardan ve Jellyfin'den gelen tüm yayınlar tek bir listede.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="Android TV'de bir filmin oyuncuları ve fragmanları" />
      <h3>Oyuncular, bölümler ve fragmanlar</h3>
      Görselleriyle sezonlar ve bölümler, oyuncu kadrosu ve uygulama içinde oynayan fragmanlar.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Android TV'de Çizgi Filmler ve bir telefonda Keşfet" />
      <h3>Keşfet, belgeseller ve çizgi filmler</h3>
      Türe ve janra göre göz atın; ayrıca kendi sitelerinden ücretsiz belgeseller, çizgi filmler ve tiyatro.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Android TV'de bir Canlı TV kanal listesi" />
      <h3>Canlı TV</h3>
      Ülkeye ve kategoriye göre ücretsiz kanallar, Pluto TV, kendi M3U oynatma listeleriniz, Xtream Codes ve Stalker portalları;
      TV rehberleri ve geriye dönük izleme ile.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Android TV'de canlı önizlemeli altyazı görünümü ayarları" />
      <h3>Altyazılar</h3>
      Dillerinizde çevrim içi altyazılar; boyutları, renkleri ve arka planları canlı önizlemeyle.
    </td>
  </tr>
</table>

### Masaüstünde

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="GNU/Linux'ta masaüstü uygulamasında Ana Sayfa" />
      <h3>Ana Sayfa</h3>
      GNU/Linux, Windows, macOS ve BSD'lerde aynı kütüphane; CosmiStream'in kendi başlık çubuğuna sahip bir pencerede.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="Masaüstü uygulamasında sezonları ve bölümleriyle bir dizinin sayfası" />
      <h3>Başlık sayfaları</h3>
      Sezonlar, bölümler, puanlar ve tüm kaynaklar; kaldığınız yer hatırlanır ve oradan devam edebilirsiniz.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="Denetimleriyle masaüstü oynatıcısı" />
      <h3>Oynatıcı</h3>
      Pencerenin içinde mpv (Wayland'de yerel olarak); altyazılar, yayınlar, yansıtma ve Birlikte İzle ile.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Masaüstü uygulamasında yayın akışıyla Canlı TV kanalları" />
      <h3>Canlı TV</h3>
      Ülkeye ve kategoriye göre kanallar, şu an ve sırada ne olduğu bilgisiyle; ayrıca Xtream Codes, Stalker portalları,
      kendi oynatma listeleriniz, geriye dönük izleme ve kayıt.
    </td>
  </tr>
</table>

### Ayarlar

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Arayüz ayarları" />
      <b>Arayüz</b><br />Yakınlaştırma, metin boyutu, dil, TV modu, başlık çubuğu ve gezinme düzeni.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Canlı önizlemeli altyazı görünümü ayarları" />
      <b>Ses ve Altyazılar</b><br />Diller, çevrim içi altyazılar ve canlı önizlemeyle görünümleri.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Oynatıcı ayarları" />
      <b>Oynatıcı</b><br />Oynatıcı motoru, Dolby Vision, donanımsal kod çözme, çevresel ses ve atlanacak bölümler.
    </td>
  </tr>
</table>

## İçindekiler

- [Ekran görüntüleri](#ekran-görüntüleri)
- [Öne çıkanlar](#öne-çıkanlar)
- [Değişiklik günlüğü](#değişiklik-günlüğü)
- [Kurulum](#kurulum)
- [Başlarken](#başlarken)
- [Masaüstü kılavuzu](#masaüstü-kılavuzu)
  - [Ana Sayfa, Keşfet, Kütüphane ve Takvim](#ana-sayfa-keşfet-kütüphane-ve-takvim)
  - [Evrenler](#evrenler)
  - [Başlık sayfaları ve yayınlar](#başlık-sayfaları-ve-yayınlar)
  - [Oynatıcı](#oynatıcı)
  - [Canlı TV ve IPTV](#canlı-tv-ve-iptv)
  - [YouTube](#youtube)
  - [Birlikte izleme](#birlikte-izleme)
  - [Yerel dosyalar ve indirmeler](#yerel-dosyalar-ve-indirmeler)
  - [Eklentiler, Mağaza ve Web Kaynakları](#eklentiler-mağaza-ve-web-kaynakları)
  - [Jellyfin, Emby ve Silo](#jellyfin-emby-ve-silo)
  - [Trakt ve izleme takipçileri](#trakt-ve-izleme-takipçileri)
  - [Ayarlar rehberi](#ayarlar-rehberi)
- [Android ve Android TV](#android-ve-android-tv)
  - [CosmiStream TV (Android TV uygulaması)](#cosmistream-tv-android-tv-uygulaması)
- [Dosyalar ve gizlilik](#dosyalar-ve-gizlilik)
- [Güvenlik](#güvenlik)
- [Kaynaktan derleme](#kaynaktan-derleme)
- [Kendi barındırdığınız bildirici](#kendi-barındırdığınız-bildirici-yeni-bölümler-ve-çıkışlar)
- [Otomatik derlemeler ve sürümler](#otomatik-derlemeler-ve-sürümler)
- [Test durumu](#test-durumu)
- [Proje yapısı ve diğer belgeler](#proje-yapısı-ve-diğer-belgeler)
- [Yapay zekâ beyanı](#ai-disclosure)
- [Lisans](#lisans)

## Öne çıkanlar

- **Her şey için tek kütüphane:** Stremio uyumlu eklentiler, **CloudStream `.cs3` depoları ve uzantıları**
  (Android'de yerel olarak, GNU/Linux'ta ise bir dex2jar köprüsüyle çalışır ve doğrudan yayınları Kaynaklar'da gösterir),
  Kodi eklenti ve depo ZIP'leri (masaüstünde uygulama içi Kodi tarayıcısı ve Python çalışma ortamıyla), indirilirken
  oynatılan torrentler, Jellyfin (filmler, diziler, müzik, fotoğraflar, kitaplar), yerel dosyalar, indirmeler,
  Canlı TV / IPTV, Pluto TV ve doğrulanmış YouTube kanallarından resmî tam bölümler.
- **Evrenler:** Star Trek, Star Wars, MCU, DC, MonsterVerse, Orta Dünya, Doctor Who ve
  daha fazlası; her biri dizileri, filmleri, belgeselleri, **özel videoları** ve **hayran yapımlarıyla** (Axanar,
  Roddenberry Archive ve yapımcılarının yayımladığı yerden doğrudan oynatılan diğer hayran filmleri); Wikidata'dan,
  elle denetlenmiş listelerden ve YouTube'dan.
- **GPU ile ölçeklendirme yapan gerçek bir oynatıcı:** X11/XWayland'de pencereye gömülü ya da Wayland'de yerel olarak
  çalışan mpv; kesirli ölçekleme, VRR ve Wayland HDR ile (yedek olarak VLC ya da seçtiğiniz herhangi bir harici oynatıcı).
  Parça seçimi, oynayan sürümle eşleşen çevrim içi altyazılar (denetimler görünürken onların üstüne taşınır),
  jeneriği / özeti / kapanışı atlama, Sıradaki, SponsorBlock, HDR yönetimi, torrent eşlerinin
  durumu, hem Masaüstü hem Android'de **18 GLSL ölçeklendirme ve keskinleştirme ön ayarı** (NVIDIA NIS, ArtCNN sinir ağı
  ile ölçeklendirme, Sony Reality Creation XR tarzı, AMD CAS, Anime4K v4, FSRCNNX) ve GNU/Linux'ta isteğe bağlı bir
  **VapourSynth / NVIDIA RTX VSR (`.vpy`)** filtre kancası.
- **Eşitleme ve Takipçiler:** Trakt'ı (scrobbling, Kütüphane'de tam izleme geçmişi, çift yönlü izleme listesi ve
  Sıradaki) FOSS kendi barındırılan takipçilerle (**MediaTracker**, **Ryot**, **Yamtrack**, **Watcharr**, özel
  Jellyfin/JSON webhook'ları) ve bulut takipçileriyle (**Letterboxd**, **Simkl**, **MDBList**) birleştiren tek bir
  **Ayarlar → Takipçiler** sayfası; **AniList / MyAnimeList** anime listesi ilerlemesi; başlık başına izlendi rozetleri
  ve takip edilen diziler için bir çıkış Takvimi.
- **10-foot Sinema TV arayüzü (Android TV, Samsung / LG ve PC):** Android TV'de solda simge şeridi, Samsung / LG'de
  üst çubuk bulunan sinema düzeni (**Ana Sayfa**, **Keşfet**, **Belgeseller**, **Tiyatro**, **Çizgi Filmler**, Android
  TV'de **Evrenler**, **Canlı TV**, **Kütüphane**, **Ayarlar**); temanın vurgu renginde ince bir odak halkası ve
  odaklanan afişin Android TV başlatıcısının kartları gibi öne çıkması, canlı odak önizlemeli tam genişlikte vitrin,
  numaralı Bugünün İlk 10'u satırı, temiz 2 satırlık kart başlıkları, animasyonlu torrent arabelleğe alma,
  **Android TV Ana Ekran kanalları ve Sıradakine geç (Play Next) eşitlemesi** (odaklandığında canlı oynayan,
  yıldızladığınız kanallardan oluşan bir Canlı TV kanalı), PC'de akıcı kumanda / klavye gezinmesi ve Masaüstü
  PC'de anında TV modu geçişi (`Ctrl+Shift+T`).
- **Birlikte İzle:** Syncplay protokolü üzerinden arkadaşlarla eşzamanlı oynatma (masaüstü, Android, TV).
- **Eklenti Mağazası ve Ana Sayfa katalogları:** stremio-addons.net'teki, Stremio'nun resmî koleksiyonundaki ve
  Kodi'nin resmî deposundaki 700'den fazla topluluk eklentisine göz atıp kurun (Kodi eklenti ve depo `.zip`
  arşivlerini yükleyebilir, yerel `stremio://` bağlantılarını kullanabilirsiniz); kurulu katalog eklentileri Ana
  Sayfa'da otomatik olarak satır olarak görünür.
- **Size ait:** **14 dil** arasında otomatik cihaz dili algılama (Ayarlar → Arayüz'den elle değiştirilebilir),
  yerleşik profil resimleri ya da kendi fotoğrafınızla yerel profiller, temanıza göre renklendirilen çizim
  "Bir profil seçin" arka planları (astro ve sinema, bilimkurgu, çizgi roman), 10 tema ve özel JSON temaları,
  masaüstünde sistemin dosya pencereleri (TV modunda ve sistem dosya seçicisi olmayan Android / Android TV
  cihazlarında temaya uyumlu özel bir dosya seçici), arayüz yakınlaştırma ve metin boyutu, yedekleme ve geri yükleme.
- **Masaüstünde evindeymiş gibi:** Windows'ta, isteğe bağlı olarak da GNU/Linux, BSD ve GNU/Hurd'da uygulamanın
  temasıyla çizilen bir başlık çubuğu (Breeze tarzı: uygulama simgesi, ∨ ∧ ve bir kapatma dairesi, yuvarlatılmış
  köşeler; iletişim kutularında başlık ortalanır); macOS'te yerel trafik ışıklarıyla temalı bir başlık çubuğu.
  Menüler (**Dosya**, **Git**, **Görüntüle**, **Yardım**) masaüstünün genel menüsünde yer alır: X11 ve Wayland'de
  Plasma paneli, Unity tarzı paneller ve macOS menü çubuğu.
- **Gizli ve sağlamlaştırılmış:** reklam yok, analiz yok, telemetri yok, hesap yok. Her şey cihazınızda saklanır.
  Masaüstünde (GNU/Linux, Windows, macOS) CloudStream ve Kodi eklentileri ev klasörünüze erişimi olmayan bir korumalı alanda çalışır ve
  masaüstü güncellemeleri yalnızca sürüm imzaları doğrulandığında kurulur (bkz. [Güvenlik](#güvenlik)).

## Değişiklik günlüğü

En yeni sürümler; [tüm sürümlerin](https://codefloe.com/BarisBayraktar/CosmiStream/releases) tam notları sürüm
sayfasındadır. Masaüstü, Android ve Android TV uygulamaları bir güncellemeyi kurmadan önce sizdeki sürümden bu yana
çıkan her sürümün (en fazla son 10) notlarıyla **Yenilikler** bölümünü gösterir.

**0.7.10**

- PC, Android ve YouTube için yenilenen Resim içinde Resim (PiP): ±10 sn, köşelere yaslama, Canlı TV kanal değiştirme ve gerçek en-boy oranı
- PC uygulama arka planları (Ayarlar → Temalar): Yıldızlı Gece, Kozmik Bulutsu, Kuzey Işıkları, Takımyıldızlar, Sinema Işıltısı ve özel görsel
- Eklentiler listesinde gerçek eklenti logoları ve canlı önizlemeli yeni bağlantı ekleme penceresi
- Üzerine gelince açılan fragman önizlemeleri artık sesli, yükleme göstergeli ve İzlemeye Devam Et kartlarında da çalışıyor
- Dizi sayfalarına tüm 13 dilde "Yeni bölümler için bildirim al" anahtarı eklendi
- Takvimdeki titreme düzeltildi ve Google Takvim / `.ics` dışa aktarma menüsü yenilendi

**0.7.9**

- Takvim artık telefonlarda ve TV'lerde de var: takip ettiğiniz dizilerin bölümleri ay ay
- Yaklaşan tüm bölümleri ya da tek bir bölümü kendi takviminize ekleyin; TV, telefonunuz için bir QR kodu gösteriyor
- Hâlâ İngilizce kalan yüzlerce metin çevrildi, birçok küçük hata düzeltildi
- Ayarlar'daki arama artık her sayfanın içindeki seçenekleri de buluyor
- Android TV: bölüm bitince sıradakini oynatma düğmesi kumandayla çalışıyor; altyazı bulunamayınca görüntünün
  üstünde açıklama çıkmıyor
- Samsung, LG: Sıradaki: sonraki bölüm kendiliğinden başlıyor ya da önce size soruyor (Ayarlar → Oynatma)

**0.7.8**

- Yapım sayfaları, platform logolarıyla nereden izlenebileceğini gösteriyor; sahne yapımları National Theatre at Home,
  Marquee TV veya Globe Player'a bağlanıyor, Tiyatro sayfasında tiyatro platformları listeleniyor
- Her profilin kendi teması ve vurgu rengi var
- Sizin dilinizde çekilen diziler kendi adıyla gösteriliyor (“Çırak”); eksik bölüm özetleri, varsa sizin dilinizde
  tamamlanıyor
- TV'de veya başka bir cihazda Trakt girişi: QR kodu tarayıp telefonunuzdan onaylayın, yazacak bir şey yok
- Yapımı bulunmayan kaynaklar artık “arama başarısız” demiyor
- Arama alanları ve liste menüleri çevrildi; Android TV'de yan menü adları artık kesilmiyor
- Telefonun zorunlu karanlık modu artık düğmeleri soldurmuyor ve adların arkasında parlama yapmıyor
- Samsung, LG: Nereden izlenir, her profile ayrı tema, sizin dilinizde adlar ve bölüm özetleri burada da var;
  kullanılan profili yeniden adlandırmak artık başka profile geçirmiyor

**0.7.7**

- Yapım adları afişlerde, Ana Sayfa'da, yapım sayfalarında ve oynatıcıda meta veri dilinde gösteriliyor (çevirisi
  varsa)
- Kendi adı olmayan bölümler uygulamanın dilinde yazılıyor: “Bölüm 1”
- Tarihler uygulama dilinin biçiminde: “31 Tem 2006”

**0.7.6**

- Android, Android TV: Eklenti kurmak ya da kaldırmak artık listeyi zıplatmıyor; sayfalar yenilenirken yerinde
  kalıyor
- Masaüstü: Daha az bellek kullanıyor; yeni kurulan CloudStream eklentileri yarıdan kısa sürede hazır oluyor
- Masaüstü: Ana Sayfa, Keşfet ve Canlı TV'de daha akıcı kaydırma
- Canlı TV: sıradaki program olarak artık yayında olan program gösterilmiyor
- Afişlerde “Sinemada” ve “Tiyatroda” rozetleri
- Bir sonraki güncellemeden itibaren Yenilikler uygulamanın dilinde gösteriliyor

**0.7.5**

- **Daha küçük Android uygulamaları**: telefon uygulaması yaklaşık 37 MB, Android TV uygulaması yaklaşık 15 MB
  küçüldü.
- **Ana sayfadan devam**: bir bölüm bitince sonraki bölüm aynı kaynaktan başlar.
- **Harici oynatıcı**: masaüstünde ve Android'de oynatıcıda kendi düğmesi var. Telefonda oynatıcıda daha az düğme ve
  sekmeli bir panel vardır; eşitleme, görüntü ve HDR Daha fazla altındadır.
- **HDR rozeti**: oynatıcı HDR10, HDR10+, HLG veya Dolby Vision'ı gösterir.
- Marketplace'te topluluğun CloudStream depoları; bir başlık yeniden açıldığında kaynak listesi artık eksilmez.
- Yeni güncelleme, yenilikler ve ileti pencereleri ile birçok çeviri.

**0.7.4**

- **Eklentiler verilerinizden uzak tutulur**: Android'de CloudStream eklentileri yalıtılmış bir işlemde çalışır;
  cihaz destekliyorsa Kodi eklentileri de. Windows ve macOS da artık eklentileri korumalı alanda çalıştırır;
  GNU/Linux'ta korumalı alan olmadan çalışmazlar.
- **Kaldığınız yerden aynı kaynakla devam**: Oynat, izlemeye devam etme ve sonraki bölüm, masaüstünde, Android'de ve
  Android TV'de son kullanılan kaynağı başlatır.
- **Surround ses**: Samsung / LG TV'ler için dönüştürülen ses 5.1 olarak kalır; masaüstünde ve Android'de yeni bir
  ses doğrudan aktarımı ayarı vardır.
- Mağaza (Marketplace), masaüstünde ve Android'de Eklentiler bölümünde; artık CloudStream eklentileriyle.
- Android / Android TV: Ana Sayfa satırları gizlenebilir ve yeniden sıralanabilir, Geri tuşu aynı yere döner. TV
  uygulaması yaklaşık 40 MB küçüldü ve eklenti kataloglarını gösterir.
- Masaüstü: sistemin dosya pencereleri, oynatıcının yayın panelinde HDR satırı ve Windows için `.exe` yükleyici.
- Trakt eşitlemesi artık Kitaplık öğelerini silemez, kayıtlar ağ kesintilerinden sonra sürer.
- Desteklenen en eski sürüm artık Android 8.0.

**0.7.3**

- Masaüstü TV modu, Android TV uygulaması gibi çalışır: odaklanan kart beyaz çerçeve almak yerine öne çıkar, satırı
  altından kayar, sayfa odaklanan satırı izler ve afiş, odaklanan yapıma geçişle değişir.
- ARM64 üzerinde GNU/Linux ve ARM üzerinde Windows 11 için yeni paketler (ARM üzerinde Windows torrent oynatamaz).
- Güncelleme penceresinde **Yenilikler**: Android ve Android TV'de yeni, masaüstünde artık atlanmıyor, Samsung / LG
  TV'lerde Ayarlar → Hakkında bölümünde.
- **Samsung / LG TV'ler ile bilgisayar şifreli haberleşir**: PIN eşleştirme için bir kez kullanılır ve hiçbir zaman
  gönderilmez. CosmiStream'i ikisinde de güncelleyip yeniden eşleştirin.
- **Kayıtlı oturumlar ve eklenti anahtarları şifrelenir**: masaüstünde sistem anahtarlığıyla, telefonlarda ve
  Android TV'de Android Keystore ile. Yedeklere parola konabilir.
- Android: zamanlanmış kayıtlar uygulama kapalıyken ve yeniden başlatmadan sonra da başlar, yarıda kesilen kayıt
  devam eder.
- Android: güncellemeler her Android sürümünde sürüm imzasını denetler, telefon uygulaması artık tüm dosyalara
  erişim istemez.
- Android / Android TV: Ana Sayfa son listeleriyle hemen açılır; afişler her açılışta ve kaydırmada yeniden
  indirilmek yerine cihazda saklanır.
- Tüm uygulamalarda birçok güvenlik ve kararlılık düzeltmesi.

**0.7.2**

- Masaüstü: KDE Plasma'da yerel Wayland modunda video yeniden oynatıcının içinde görünür.
- Masaüstü: görev yöneticileri işlemi java yerine CosmiStream olarak listeler.

**0.7.1**

- Evrenler: Star Trek, Star Wars, MCU, DC, Orta Dünya, Doctor Who ve daha fazlası; her biri dizileri, filmleri,
  belgeselleri, hayran yapımları ve kamera arkası videolarıyla.
- Her yapım sayfasında ek videolar: kamera arkası, silinmiş sahneler ve çekim hataları.
- Altyazılar oynatıcı denetimlerinin üstüne çıkar, oynayan dosyayla eşleşir ve gecikmelerini hatırlar.
- Daha fazla video kaynağı: Internet Archive, PeerTube, BitChute ve Odysee.

**0.7.0**

- Canlı TV: Xtream Codes, Stalker / Ministra portalları, geriye dönük izleme ve kayıt (masaüstü, telefon ve
  tablet).
- AniList ve MyAnimeList; birden fazla Jellyfin / Emby / Silo sunucusu; uygulamalar 14 dilde.
- Android TV: yüzen gezinme, görüntüleme profilleri, yavaş kutulardaki donma ve bellek sorunlarına düzeltmeler.
- Masaüstü: CosmiStream'in kendi başlık çubuğu ve genel menü; Intel Mac'lerde torrent oynatma.

## Kurulum

- **Barış'ın F-Droid deposu (F-Droid / Droid-ify / Neo Store):** [kurulum sayfası ve QR kodu](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - Depo URL'si: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Hem **CosmiStream**'i (`app.cosmistream.android`, telefonlar ve tabletler) hem de **CosmiStream TV**'yi
    (`app.cosmistream.android.tv`, [Android TV uygulaması](#cosmistream-tv-android-tv-uygulaması)) içerir.
  - Deponun SHA-256 parmak izi: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** CodeFloe sürümlerini doğrudan takip etmek için yukarıdaki *Get it on Obtainium* rozetine dokunun. TV uygulaması için
  [Obtainium'da CosmiStream TV](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) bağlantısını kullanın (64 bit kutular; 32 bit bir kutuda APK filtresini `-armv7` olarak değiştirin).
- **Doğrudan indirme:** her [CodeFloe sürümünde](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  ([GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)'da yansıtılır) şunlar bulunur:
  - ABI başına Android APK'leri (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) ve evrensel bir APK,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` ve `…-x86.apk`:
    Android TV / Google TV için [CosmiStream TV](#cosmistream-tv-android-tv-uygulaması),
  - GNU/Linux için `CosmiStream-x86_64.AppImage`,
  - bir Flatpak paketi olan `CosmiStream-x86_64.flatpak`,
  - ARM64 üzerinde GNU/Linux için `CosmiStream-<version>-linux-arm64.tar.gz` (Java dahil),
  - Windows 10/11 için `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (kurulum programı) ve `…-windows-x86_64.zip` (taşınabilir),
  - ARM üzerinde Windows 11 için `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` (torrent oynatma yok),
  - Apple Silicon'lu macOS için `CosmiStream-<version>-macos-arm64.dmg` ve Intel Mac'ler için `…-macos-x86_64.dmg`
    (macOS 11 veya üstü),
  - FreeBSD, OpenBSD, NetBSD, DragonFly BSD ve GNU/Hurd için `CosmiStream-<version>-unix-portable.tar.gz`,
  - GNU/Linux-libre ve GNU/Hurd için [FSDG özgür sürümü](#cosmistream-libre-fsdg) olan
    `CosmiStream-Libre-<version>-portable.tar.gz`,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) ve `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - isteğe bağlı [kendi barındırdığınız bildirici](#kendi-barındırdığınız-bildirici-yeni-bölümler-ve-çıkışlar) olan `cosmistream-notifier.jar`.

### GNU/Linux gereksinimleri

- AppImage için **Java 17 veya daha yenisi** (Flatpak kendi çalışma ortamını içerir).
- Oynatma için **mpv** (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC**, otomatik
  yedek ya da seçilen oynatıcı olarak çalışır.
- **bubblewrap** (`bwrap`; CloudStream ve Kodi eklentileri yalnızca korumalı alanda çalıştığı için AppImage'da
  gereklidir). Çoğu dağıtım onu zaten Flatpak ile birlikte getirir; Flatpak sürümü ise kendi alt korumalı alanını
  kullanır. Yoksa ya da korumalı alan oluşturamıyorsa (Ubuntu, AppArmor ile yetkisiz kullanıcı ad alanlarını
  kısıtlar), eklentiler çalışmaz ve uygulama nedenini söyler.
- Masaüstünde Kodi eklentileri için **Python 3** (`/usr/bin/python3`).
- Hem **X11** hem **Wayland** üzerinde çalışır (yerel Wayland ve XWayland):
  - **CosmiStream içinde (X11 / XWayland):** mpv'yi doğrudan CosmiStream penceresinin içine gömer.
  - **Yerel Wayland penceresi (Ayarlar → Oynatıcı → Video Penceresi ya da XWayland olmayan saf Wayland'de otomatik yedek):**
    mpv'yi Wayland'de `--wayland-app-id`, kesirli ölçekleme, VRR, Wayland HDR (`--target-colorspace-hint=yes`)
    ile yerel olarak başlatır; JSON IPC üzerinden CosmiStream'in tüm uzaktan denetimleri ve tam ekran eşitlemesi çalışır.
    **KDE Plasma**, **Hyprland** ve **Sway**'de (ve Sway'in IPC'sine sahip diğer bileşiklendiricilerde) video
    *oynatıcının içinde* oynar: Wayland bir uygulamanın penceresini başka bir uygulamanınkinin içine koyamaz, bu yüzden
    bileşiklendirici mpv'nin kenarlıksız penceresini oynatıcının video alanının üzerine yerleştirir (KWin'de küçük bir
    KWin betiğiyle, diğerlerinde `hyprctl` / `swaymsg` ile) ve pencere taşındıkça, boyutlandırıldıkça ya da tam ekrana
    geçtikçe onu orada tutar; CosmiStream'in denetimleri üstte kalır. Video üzerindeki tıklamalar, fare tekerleği ve
    oynatıcının tuşları CosmiStream'e gider. GNOME başka bir uygulamanın penceresini konumlandırmanın bir yolunu sunmaz
    (bunun için bir Shell uzantısı gerekirdi), bu yüzden orada ve başka yerlerde mpv kendi penceresini korur.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (deneysel)

Kurulum programı ve taşınabilir zip kendi Java çalışma ortamlarını, **mpv**'yi ve **yt-dlp**'yi içerir; başka bir şey
gerekmez. CosmiStream'i kurmak için `.msi`'yi kullanın (Başlat menüsü girdisi, güncellemeler kurulum programıyla) ya da
`.zip`'i herhangi bir yere açıp `CosmiStream.exe`'yi çalıştırın (güncellemeler açılmış klasörü değiştirir). mpv,
CosmiStream penceresinin içinde oynar. **ffmpeg** pakete dahil değildir: o olmadan YouTube indirmeleri tek dosyalı
biçimleri kullanır (oynatma etkilenmez); en iyi kalite için `ffmpeg.exe`'yi `PATH` üzerine koyun. Paketteki yt-dlp'den
daha yenisini istiyorsanız Ayarlar → YouTube → *Kendi kopyasını yükle* `yt-dlp.exe`'yi indirir. Ayarlar
`%APPDATA%\CosmiStream` içinde, önbellekler `%LOCALAPPDATA%\cosmistream` içinde durur. VLC motoru Windows'ta
kullanılamaz (VLC'nin oradaki uzaktan denetiminin yerel bir soketi yoktur), bu yüzden her zaman mpv kullanılır.
Eklentiler bir Windows
AppContainer'ında çalışır (bkz. [Güvenlik](#güvenlik)).

Kaldırma (`.msi` / `.exe`), CosmiStream'in kullanıcınız için kaydettiği bağlantı işleyicilerini siler. Açılmış
taşınabilir klasörü silmeden önce `CosmiStream.exe --unregister-links` komutunu çalıştırın. Elle: `HKCU\Software\Classes`
altındaki `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` anahtarlarından hâlâ `CosmiStream.exe`'yi gösterenleri silin.

### macOS (deneysel)

İki `.dmg` vardır: Apple Silicon için `…-macos-arm64.dmg` ve Intel Mac'ler için `…-macos-x86_64.dmg`; ikisi de
macOS 11 veya üstü içindir, ikisinde de Java ve yt-dlp bulunur ve torrent oynatma desteklenir (asıl libtorrent4j
projesi yalnızca Apple Silicon kütüphanesi sağlar; Intel olanı CI'da aynı kaynaktan derlenir). mpv'yi Homebrew
(`brew install mpv`) ya da MacPorts ile kurun. mpv kendi penceresinde oynar, CosmiStream denetimleri de uzaktan
kumanda gibi çalışır. CosmiStream'i *Uygulamalar* (Applications) klasörüne sürükleyin. Uygulama ad-hoc imzalıdır,
noter onaylı (notarized) değildir: ilk seferde Finder'da sağ tıklayıp *Aç*'ı seçin. CosmiStream'in menüleri ekranın
üstündeki menü çubuğundadır. Güncellemeler Mac'inizin işlemcisine uygun `.dmg`'yi indirir. Ayarlar
`~/Library/Application Support/CosmiStream` içinde durur.

### BSD ve GNU/Hurd (deneysel)

`CosmiStream-<version>-unix-portable.tar.gz` sistemin Java 17+ ve mpv kurulumuyla çalışır:

| Sistem | Gereksinimleri kurun |
| --- | --- |
| FreeBSD / DragonFly BSD | `pkg install openjdk17 mpv yt-dlp` |
| OpenBSD | `pkg_add jdk mpv yt-dlp` |
| NetBSD | `pkgin install openjdk17 mpv yt-dlp` |
| GNU/Hurd (Debian) | `apt install openjdk-17-jre mpv yt-dlp` |

```sh
tar -xzf CosmiStream-<version>-unix-portable.tar.gz && cd CosmiStream-<version>
./bin/cosmistream            # run in place
./install.sh                 # or install into ~/.local (PREFIX=/usr/local ./install.sh as root)
```

Açılmış klasör kendini günceller (kullanıcınız tarafından yazılabilir tutun; sistem genelinde `PREFIX=/usr/local`
kurulumu ise yeni tar arşivinin `install.sh`'si root olarak çalıştırılarak güncellenir; uygulama bu durumda sürüme
bağlantı verir).

Bunlar X11 masaüstleridir, bu yüzden mpv GNU/Linux'taki gibi CosmiStream penceresinin içinde oynar. FreeBSD'de
torrent oynatma CosmiStream'in kendi libtorrent derlemesini (`.github/workflows/natives.yml`) kullanır; asıl
libtorrent4j projesinin onun için bir derlemesi yoktur; OpenBSD, NetBSD ve DragonFly BSD için de yoktur, oralarda
torrent kaynakları dışındaki her şey çalışır.

**GNU/Hurd**'ün henüz bir OpenJDK uyarlaması yoktur (sonuncusu 32 bit Hurd için deneysel bir OpenJDK 7 idi), bu
yüzden masaüstü uygulaması orada çalışamaz. Bunun yerine `./bin/cosmistream`, **CosmiStream web uygulamasını** (masaüstü
tarayıcılarda da çalışan TV uygulaması) Firefox'ta (`apt install firefox-esr`) açar. Web uygulaması kataloglara
kendi başına göz atar, eklenti ve doğrudan yayınları kendi başına oynatır; torrentler ve CloudStream / Kodi
uzantıları için CosmiStream'i başka bir bilgisayarda çalıştırın, orada **Ayarlar → Yayın → TV uygulaması**'nı açın ve
onun adresini ve PIN'ini web uygulamasının **Ayarlar → Ağınızdaki CosmiStream** bölümüne girin. Her sistem web
uygulamasını `./bin/cosmistream --web` ile açabilir. Hurd için libtorrent derlemesi (`natives.yml`,
`packaging/natives/hurd-libtorrent-routes.patch` ile) Java geldiğinde kullanılmak üzere hazırdır.

### CosmiStream Libre (FSDG)

CosmiStream her yerde özgür yazılımdır (GPL-3.0-or-later). **CosmiStream Libre** buna ek olarak GNU
[Özgür Sistem Dağıtım Yönergeleri](https://www.gnu.org/distros/free-system-distribution-guidelines.html)'ne
(Free System Distribution Guidelines) uyar; **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) ve
**GNU/Hurd** üzerindeki FSF onaylı dağıtımlar içindir: özgür olmayan yazılımları asla sunmaz, önermez ya da kurmaz.
Normal sürüme kıyasla şunları içermez:

- CloudStream uzantı depoları ve Kodi eklenti depoları / zip'leri (lisansı bilinmeyen ya da özgür olmayan üçüncü
  taraf kodu),
- UMedia (özgür yazılım değildir) ve NVIDIA RTX VSR ön ayarı (NVIDIA'nın özgür olmayan sürücüsünü gerektirir);
  VapourSynth kancası kalır,
- Cloudflare denetimi için Chrome, Edge ve Vivaldi (yalnızca Chromium / ungoogled-chromium),
- kendi kendini güncelleyici ve yt-dlp ikili dosyası indirmesi: dağıtımınız her şeyi kaynaktan derler ve günceller.

Ağ hizmetleri (Stremio eklentileri, Trakt ve diğer takipçiler, Jellyfin, OpenSubtitles) bilgisayarınızda çalışan
yazılımlar değildir ve kullanılabilir kalır. Torrent oynatma, ikisi de özgür olan libtorrent4j (MIT) ve libtorrent
(BSD-3) ile yapılır.

**GNU Guix**, libtorrent ve libtorrent4j dahil hepsini [`guix.scm`](guix.scm) ile kaynaktan derler:

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Guix'in OpenJDK'sının olmadığı GNU/Hurd'de, `cosmistream-libre-web` (o da `guix.scm` içinde) web uygulamasını GNU
IceCat ya da Firefox için bir `cosmistream-web` başlatıcısıyla kurar.

Diğer özgür dağıtımlarda `CosmiStream-Libre-<version>-portable.tar.gz`'yi yukarıdaki taşınabilir tar arşivi gibi
kullanın (Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Her sürüm `-Dcosmistream.libre=true` ya da
`COSMISTREAM_LIBRE=1` ile Libre olarak başlar. Guix'te eklentiler, `/gnu/store`'a salt okunur erişimle bubblewrap
korumalı alanında çalışır.

### Akıllı TV'ler: Samsung Tizen ve LG webOS (deneysel)

`tv-app/`, Android uygulamalarını çalıştıramayan TV'ler için ayrı bir web uygulamasıdır; üst çubuğunda Android TV
uygulamasıyla aynı bölümler bulunur: **Ana Sayfa**, **Ara**, **Belgeseller**, **Çizgi Filmler**, **Tiyatro**,
**Canlı TV** (iptv-org'dan ülkeye göre ücretsiz kanallar), **Kütüphane** (İzlemeye Devam Et ve *Kütüphaneye Ekle*
ile kaydedilen başlıklar) ve **Ayarlar** (Arayüz, Temalar, Oynatma, Yayın, Eklentiler ve Hakkında sayfaları).
Profiller diğer uygulamalarla aynı yerleşik resimleri kullanır. Tek başına kataloglara, Stremio eklentilerine,
doğrudan / debrid yayınlara ve Canlı TV'ye göz atar. Torrentleri, CloudStream ve Kodi kaynaklarını, **Tiyatro**'yu
ve ücretsiz belgesel ve çizgi film sitelerini de oynatmak için onu, Stremio'nun TV uygulamalarının bir yayın
sunucusunu kullanması gibi, aynı ağdaki bir bilgisayarda çalışan CosmiStream ile eşleştirin:

1. Bilgisayarda **Ayarlar → Yayın → TV uygulaması (Samsung / LG)**'yı açın. Girilecek adresi (örneğin
   `192.168.1.20:11475`) ve 6 haneli bir eşleştirme PIN'ini, her biri bir *Kopyala* düğmesiyle gösterir.
2. TV'de **Ayarlar → Yayın**'ı açın ve bu adresi ve PIN'i girin.

TV ikisini de hatırlar ve açılışta yeniden bağlanır. Bilgisayar bundan sonra:

- torrent ya da uzantı kaynağını oynatır ve TV'ye aktarır; bir torrent başlarken oynatıcı ilerlemesini gösterir
  (*12 eşten torrent bilgisi alınıyor…*);
- dosyanın sesi gerektirdiğinde (DTS veya TrueHD gibi TV'nin çözemediği bir biçim ya da ses diliniz ilk parça değilse)
  başka bir parçayı oynatır veya FFmpeg ile dönüştürür (surround 5.1 kalır) ve videoyu olduğu gibi iletir; bu,
  torrentler ve doğrudan video bağlantıları için geçerlidir, oynatma listeli (HLS / DASH) yayınlar olduğu gibi
  aktarılır;
- TV tarayıcısının kendisinin okuyamadığı Tiyatro yapımlarını ve ücretsiz belgesel (ihavenotv) ve çizgi film
  (SuperCartoons) sitelerini bulur ve TV'ye oynatabileceği bir yayın verir;
- uygulama yerleşik HLS desteği olmayan bir tarayıcıda çalıştığında (PC'de test ederken) tarayıcıları engelleyen
  canlı kanalları aktarır.

**Görüntü ve HDR:** videolar TV'nin kendi oynatıcısında oynar, böylece ölçeklendirme, hareket, kare hızı ve HDR'yi
TV'nin görüntü işlemcisi (Samsung'un Neural Quantum / Crystal işlemcileri, LG'nin α serisi) üstlenir; HDR10 / HLG /
Dolby Vision HDR olarak gösterilir. HDR ve SDR sürümleri olan bir HLS yayını, HDR TV'de HDR olanı, aksi hâlde SDR
olanı oynatır. Kaynaklarda HDR / HDR10+ / DV rozetleri bulunur. Samsung TV'ler Dolby Vision gösteremez, bu yüzden
orada HDR10'a geri dönülür: HDR10 tabanlı Dolby Vision dosyaları (profil 7 / 8, "DV HDR10") HDR10 olarak oynar ve
öyle etiketlenir, HLS yayınları HDR10 varyantlarını kullanır; yalnızca Dolby Vision olan bir kaynağı (içinde HDR10
görüntü bulunmayan ve mor / yeşil renklerle oynayacak olan profil 5) seçmek ise bunun yerine başlığın en iyi HDR10
kopyasını oynatır; bu kaynaklar listenin sonunda yer alır.
**Ayarlar → Görüntü**, TV'nin bildirdiklerini gösterir.

**Kurulum ve güncelleme:**

- **Samsung:** [TizenBrew](https://github.com/reisxd/TizenBrew)'da **`cosmistream-tv`** npm modülünü ekleyin.
  Kendi kendine güncellenir: TizenBrew, CosmiStream'i her başlattığınızda en yeni sürümü yükler.
- **LG (root'lu, Homebrew Channel):** *Settings → Extra repositories* bölümünde
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json` adresini ekleyin, ardından
  CosmiStream'i uygulama listesinden kurun. Yeni sürümler orada güncelleme olarak görünür.
- **Elle yüklenen** (sideload) `.wgt` / `.ipk` dosyaları (Tizen CLI, webOS Geliştirici Modu) kendi kendine
  güncellenmez; yeni bir sürüm çıktığında uygulama bir bildirim gösterir.

Adım adım talimatlar için [`tv-app/README.md`](tv-app/README.md) dosyasına bakın.

### Güncellemeler

Masaüstü uygulaması açılışta CodeFloe'da güncellemeleri denetler (Ayarlar → Hakkında) ve bunları **Kur ve Yeniden
Başlat** ile kurar:

| Sürüm | Nasıl güncellenir |
| --- | --- |
| AppImage | yerinde değiştirilir |
| Flatpak | yeni paketi indirip kurar |
| Windows `.msi` | CosmiStream kapandıktan sonra yeni kurulum programını çalıştırır, ardından uygulamayı yeniden başlatır |
| Windows `.zip` | CosmiStream kapandıktan sonra açılmış klasörü değiştirir, ardından uygulamayı yeniden başlatır |
| macOS `.dmg` | kapandıktan sonra `CosmiStream.app`'i değiştirir, ardından yeniden açar |
| Taşınabilir tar arşivi (BSD, GNU/Hurd, GNU/Linux) | CosmiStream kapandıktan sonra açılmış klasörü değiştirir |
| Libre sürümü, dağıtım paketleri, Guix | kendi kendini güncelleyici yok: paket yöneticiniz üzerinden güncelleyin |

**0.6.5'ten eski** Windows ve macOS kopyaları henüz kendilerini güncelleyemez: 0.6.5'i bir kez elle kurun. Bir
güncelleme yalnızca `SHA256SUMS` dosyasının Ed25519 imzası ve indirilen dosyanın SHA-256 değeri doğrulandıktan sonra
kurulur. Android güncellemeleri (telefon ve CosmiStream TV) F-Droid deposundan, Obtainium'dan ya da çalıştığı
uygulamaya ve işlemciye uygun APK'yi seçen uygulama içi güncelleyiciden gelir; Samsung / LG TV güncellemeleri
[yukarıda](#akıllı-tvler-samsung-tizen-ve-lg-webos-deneysel) anlatılmıştır.

## Başlarken

1. **Bir profil seçin ya da oluşturun.** Her profilin kendi kütüphanesi, izleme geçmişi, devam noktaları ve ayarları vardır.
2. **Eklentiler**'de **kaynak ekleyin**: **Ayarlar → Mağaza**'dan yayın eklentileri kurun, **Eklenti ekle** ile bir
   eklenti manifest URL'si yapıştırın ya da bir Jellyfin sunucusu bağlayın. CosmiStream kendine ait hiçbir yayın
   kaynağıyla gelmez.
3. Ana Sayfa'ya ve Keşfet'e **göz atın**, bir başlık açın, bir yayın seçin ve oynatın.
4. İsterseniz **Trakt**'a giriş yapmak ya da FOSS kendi barındırılan takipçileri (MediaTracker, Ryot, Yamtrack,
   Watcharr, webhook'lar), Letterboxd'u, Simkl'ı veya MDBList'i bağlamak için **Ayarlar → Takipçiler**'i açın.

## Masaüstü kılavuzu

### Ana Sayfa, Keşfet, Kütüphane ve Takvim

- **Ana Sayfa:** bir vitrin karuseli, *İzlemeye Devam Et*, Trakt *Sıradaki*, Jellyfin satırları (*İzlemeye Devam Et*,
  *Sıradaki*, *En yeniler …*), *Yerel dosyalar*ınız, **kurulu Stremio eklentilerinizden katalog satırları** ve
  trend kataloglar. *İzlemeyi bırak* (üzerine gelip × ya da sağ tık) bir başlığı İzlemeye Devam Et / Sıradaki'den
  kaldırır. Genişletilebilir sol simge şeridi, numaralı Bugünün İlk 10'u satırı ve fareyle üzerine gelince / odakta
  canlı vitrin önizlemesi olan Netflix/Prime tarzı özel bir sinema düzeni için üst çubuktan, Ayarlar → Arayüz'den ya
  da **Ctrl+Shift+T** ile **TV arayüzü (10-foot)**'na geçin.
- **Keşfet:** Tümü / Filmler / Diziler ve türe göre süzün; Son / Başlık / Puan / Yıl'a göre sıralayın ve izlenen
  başlıkları gizleyin. Jellyfin arama sonuçları da burada görünür.
- **Kütüphane:** kaydettiğiniz başlıklar **ve** Trakt'tan, alternatif takipçilerden ve yerel oynatmalardan gelen tam
  izleme geçmişiniz (İzleme Listesi'nden ayrı tutulur, böylece çift yönlü izleme listesi eşitlemesi geçmişi asla
  izleme listenize dökmez). Bir **Tür** açılır menüsü (Tümü, Filmler, Diziler, İndirilenler) ve bir durum süzgeci içerir:
  - **Tümü:** kaydedilmiş Kütüphane başlıkları ve eşitlenmiş tüm izleme geçmişi,
  - **Geçmiş:** Trakt'tan, bağlı takipçilerden ve yerel geçmişten izlenmiş her film ve dizi, en son izlenen başta
    olacak şekilde,
  - **İzlendi:** izlendi olarak işaretlenenler ya da tüm bölümleri izlenmiş diziler,
  - **İzlenmedi:** kaydedilmiş Kütüphanenizdeki izlenmemiş başlıklar,
  - **Yeni çıkanlar:** son 30 günde çıkmış izlenmemiş bir bölümü olan diziler ve bu yıldan ya da geçen yıldan
    izlenmemiş filmler.
- **Takvim:** yayın tarihlerinde çıkış afişlerinin, sağda ise seçilen günün bölümlerinin yer aldığı aylık bir ızgara.
  Kütüphanenizdeki dizileri, İzlemeye Devam Et başlıklarınızı ve bir bölümünü izlediğiniz her diziyi (örneğin Trakt
  geçmişi üzerinden) takip eder.

### Evrenler

Kenar çubuğundaki **Evrenler**, her evren için bir kart gösterir (logosu ve görseliyle, dizi ve film sayılarıyla).
Bir evren sayfasında özeti, hayran vikisine (Memory Alpha, Wookieepedia, …) bir bağlantı ve her biri *Tümünü gör*
seçeneğine sahip **Diziler**, **Filmler**, **Belgeseller**, **Hayran yapımları** ve **Özel videolar** satırları
bulunur; bir başlıktan Geri dönmek sizi evren sayfasına ya da geldiğiniz ızgaraya götürür. Başlıklar Wikidata'dan ve
elle denetlenmiş listelerden gelir (hayran filmleri, belgeseller, Wikidata'nın dizileri altında listelediği
MonsterVerse filmleri, Battlestar Galactica mini dizisi ve web bölümleri). IMDb sayfası olmayan yapımlar kendi
satırlarını alır ve yapımcılarının yayımladığı yerden oynatılır: **Axanar** (Internet Archive), **Roddenberry Archive**
ve *Inside the Roddenberry Archive* (YouTube).

### Başlık sayfaları ve yayınlar

Bir başlık sayfası logoyu, yılı, süreyi, yaş sınırını, IMDb puanını, türleri, özeti ve oyuncu kadrosunu; diziler için
ise sezonları ve bölümleri (izlendi ve ilerleme rozetleriyle) gösterir. Yayın paneli, eklentilerinizin,
torrentlerin ve Jellyfin'in başlık ya da bölüm için döndürdüklerini listeler; odaklı bir yayında **D**'ye (ya da
indirme düğmesine) basarak onu indirin. Bir başlığın yayınları yarım saat, diskte de tutulur; CloudStream uzantı
sonuçları ise 15 dakika. Böylece bir başlığı yeniden açmak (ya da oynatıcıdan geri dönmek) her kaynağa yeniden sormak
yerine onları hemen gösterir. Başlık listesi olan eklenti girdileri (Based On'un *Books* ya da *Comics* girdileri
gibi) bu başlıkların afiş ızgarası olarak açılır, her biri kendi sayfasını açar.
Kodi eklenti ya da depo ZIP'leri yüklediyseniz, bunlar Kaynaklar panelinin en üstünde **Kodi Eklentileri** altında
görünür ve doğrudan CosmiStream'in içinde açılır (depolara göz atın, uzantıları ve Python bağımlılıklarını kurun,
klasörlerde gezinin ve çözümlenen yayınları doğrudan CosmiStream'in yerleşik mpv oynatıcısında oynatın).
**İzlendi işaretle**, ⋯ menüsü ve sağ tık; izlendi / izlenmedi, kütüphane ve başlık başına meta veri geçersiz kılma
seçeneklerini sunar.

Fragmanların altında, **Özel videolar** başlığın kamera arkası videolarını, silinmiş sahnelerini ve
bloopers'larını tek bir satırda toplar: TMDB'nin videoları, bir YouTube araması, yayın eklentilerinizin döndürdüğü
ekstra dosyaları ve torrent dizini araması açıksa torrent dizinlerinin ekstra sürümleri (satırda ilk sırada, başlığın
arka plan görseliyle). Eşleştirme katıdır: başlığın adı videonun adında tek başına geçmelidir ("Star Trek: The Next
Generation", "Star Trek" değildir), bir filmin ekstraları yılını belirtmelidir; müzik döngüleri, reklamlar, bilgi
listeleri, tık tuzakları, çizgi romanlar ve 10 MB'ın altındaki sürümler dışarıda bırakılır. Video sitesi kaynakları da
aynı özeni gösterir: başka filmler de aynı adı taşıyorsa (*Macbeth*, *Dune*), bir yüklemenin sayılması için yılı
belirtmesi gerekir.

### Oynatıcı

mpv, X11/XWayland'de CosmiStream penceresinin içine gömülür ya da yerel bir Wayland penceresi olarak çalışır (kesirli
ölçekleme, VRR ve Wayland HDR ile); her iki modda da CosmiStream oynatmayı JSON IPC üzerinden denetler. Yüzen
denetimler üstte başlığı, alt çubukta ise arama çubuğunu, oynatma düğmelerini, hızı, ses düzeyini, **Yayın**'ı
(yayın ayrıntıları ve torrent eşleri), **Birlikte İzle**'yi, **Kanallar**'ı (Canlı TV), altyazı / ses parçalarını,
ekran görüntüsünü ve tam ekranı gösterir. Denetimler fare üç saniye hareket etmezse gizlenir ve fareyi
oynattığınızda geri gelir. Varsayılan olarak opak kartlardır. **Ayarlar → Oynatıcı → Denetim Stili → Yarı saydam**
onları saydamlaştırır: Windows ve macOS'te her kart saydam çizilir; GNU/Linux ve BSD'lerde (X11 ve Wayland) KDE
Plasma'nın paneli gibi buzlu cam görünümündedir: denetim penceresinin tamamı biraz saydamdır ve kartların arkasında
kalan şey KWin tarafından bulanıklaştırılır (diğer bileşiklendiricilerde bulanıklık olmadan). Windows'taki gibi piksel
başına saydam bir pencere KWin tarafından videonun üzerinde gösterilmez; Linux'un bunu farklı yapmasının nedeni budur.

| Tuş | Eylem | Tuş | Eylem |
| --- | --- | --- | --- |
| Space / K | Oynat / duraklat | F | Tam ekran |
| ← / → | −10 sn / +10 sn | Shift+← / → | −60 sn / +60 sn |
| ↑ / ↓ | Ses düzeyi | M | Sessiz |
| C / A | Altyazılar / ses arasında geçiş | Z / X | Altyazı gecikmesi −/+ 0,1 sn |
| [ / ] | Daha yavaş / daha hızlı | S | Ekran görüntüsü |
| I | Jeneriği atla | T | Parçalar paneli |
| PgUp / PgDn | Sonraki / önceki bölüm (Canlı TV: kanal) | N / P | Sonraki / önceki kanal |
| G | Kanal rehberi (Canlı TV) | L | Canlıya atla (timeshift) |
| Esc, Backspace, Alt+← | Geri | | |

- **Parçalar:** dil, kodek, kanal ve çözünürlük bilgisiyle altyazılar (Kapalı dahil), ses ve video parçaları;
  altyazı ve ses gecikmesi; hız.
- **Çevrim içi altyazılar:** OpenSubtitles v3'ten ve kurulu altyazı eklentilerinden, tercih ettiğiniz dillerde
  (Ayarlar → Altyazılar); yayında dilinizde altyazı yoksa otomatik olarak yüklenir. Aramaya hangi dosyanın oynadığı
  bildirilir (bir torrentin dosya adı ve boyutu ya da bir yayın URL'sindeki dosya adı) ve o sürüm için yapılmış
  altyazılar (kaynağı, çözünürlüğü, kodeki ve grubu) önce gelir; indirilmiş bir dosya ayrıca karma (hash) değeriyle
  eşleştirilir. Dosyanın tercih edilen dildeki kendi altyazı parçası kendiliğinden seçilir.
- **Denetimlerin üstünde altyazılar:** oynatıcının denetimleri görüntünün altını kaplarken altyazılar onların üstüne
  çıkar, denetimler gizlenince yeniden aşağı iner (mpv ya da ExoPlayer ile masaüstü ve Android'de ve TV uygulamasında).
- **Altyazı gecikmesi** (Z / X) her başlık ve dosya için hatırlanır ve bir sonraki oynatmada yeniden uygulanır.
- **Jeneriği / özeti / kapanışı atlama:** IntroDB, AniSkip (anime) ve TheIntroDB'den topluluk zaman damgaları,
  gömülü bölüm (chapter) yedeğiyle; her bölüm türü sorabilir, otomatik atlayabilir ya da kapalı olabilir (Ayarlar → Oynatıcı).
- **Sıradaki:** sonraki bölüm için *Şimdi oynat* / *İptal* seçenekli bir geri sayım kartı.
- **Torrentler:** Stremio tarzı animasyonlu arabelleğe alma katmanı (eş merkezli nabız halkaları, yörüngesel ilerleme
  yayı, nefes alan başlık ve canlı eş / kaynak (seed) / hız / %) ve oynatıcıda canlı eş durumu (sinyal, eşler / kaynaklar,
  sürü, ↓ / ↑ hız, ilerleme, erişilebilirlik).
- **HDR ve GPU ile ölçeklendirme:** yerel HDR10 / HLG / Dolby Vision geçişi, HDR10 yedeği ya da SDR ton eşleme
  (Ayarlar → Oynatıcı → HDR Uyum Politikası) ve tek tıkla **GLSL ölçeklendirme gölgelendiricileri** (NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX); GNU/Linux'ta ise
  isteğe bağlı bir **Özel VapourSynth / NVIDIA RTX VSR (`.vpy`)** kancası.
- **Yayın ve torrent ince ayarı:** Ayarlar → Yayın; disk ve mpv ileri okuma önbellek bütçesini, libtorrent eş
  profilini (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), yönlendirici port eşlemesini ve kod çözme / dönüştürme
  profilini yapılandırır ve Stremio yayın sunucularının Çevrim içi/Çevrim dışı durumunu gösterir.
- **Hangi oynatıcı:** Ayarlar → Oynatıcı → *Video oynatıcı*; **Yerleşik (mpv)** (varsayılan, VLC yedekli),
  **Yerleşik (VLC)** ya da bir **Harici oynatıcı** (mpv, [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna
  ya da `{url}` ve `{title}` içeren özel bir komut) arasında seçim yapar. Yerleşik oynatıcılar denetimleri, Trakt
  scrobbling'i, devam etmeyi ve Sıradaki'yi korur; harici oynatıcılar yalnızca yayını alır (mpv ayrıca başlığı, devam
  konumunu, altyazıları, altyazı görünümünüzü ve dillerinizi ve kimlik doğrulama başlıklarını; VLC ise altyazı
  dillerinizi alır). Flatpak'te harici oynatıcı ana sistemde çalışır.

### Canlı TV ve IPTV

**Canlı TV**; **Ülkeler** ve **Kategoriler**'e göre ücretsiz kanalları (iptv-org listeleri), **Favoriler**'inizi,
**Pluto TV**'yi ve kendi M3U / M3U8 oynatma listesi URL'leriniz, **yüklenmiş yerel `.m3u` / `.m3u8` dosyaları**
(*M3U yükle*) ve XMLTV EPG (düz ya da gzip'li; ayrıştırılırken akış hâlinde okunur, böylece yüzlerce MB'lık çok günlü
büyük rehberler de çalışır) için **Oynatma listem**'i listeler. *Yayın URL'si ekle* herhangi bir canlı yayını oynatır.
Coğrafi olarak engellenmiş ve yarı zamanlı kanallar gizlenebilir. Oynatıcıda canlı yayınlar timeshift'i (*CANLIYA
GEÇ* / **L**), kanal gezinmeyi (**N / P**, **PgUp / PgDn**) ve kanal rehberini (**G**) destekler. CosmiStream kanal
listeleri ya da sağlayıcı kimlik bilgileri içermez.

- **Xtream Codes:** sağlayıcınızın sunucusu, kullanıcı adı ve parolasıyla giriş yapın. Canlı kanallar ve
  sağlayıcının kendi TV rehberi onun API'sinden yüklenir.
- **Stalker / Ministra portalları** (MAG set üstü kutu ara yazılımı): portal adresi ve sağlayıcınızın kaydettiği MAC
  adresiyle giriş yapın. Kanallar türleri, rehber kimlikleri ve logolarıyla gelir.
- **Geriye dönük izleme (catch-up):** sağlayıcı bir arşiv tutuyorsa, bir kanalın yayın akışı önceden yayınlanmış
  programları **İzle** ile, şu an yayında olanı ise **Baştan izle** ile listeler. Bu, `catchup` /
  `catchup-source` / `catchup-days` özniteliklerine sahip M3U oynatma listelerinde (default, append, shift ve
  Flussonic modları) ve sağlayıcının arşivlediği Xtream Codes kanallarında çalışır.
- **Kayıt** (masaüstü ve Android telefonlar / tabletler):
  - Masaüstü canlı oynatıcıdaki ve her kanalın yayın akışındaki **Kaydet** (telefonlarda **Kaydet…**) şunları sunar:
    şu an yayında olan program (bitene kadar), bir sonraki, 30 dakika, 1 ya da 2 saat, siz durdurana kadar (en fazla
    6 saat) ya da kendi belirlediğiniz bir başlangıç zamanı ve süre için **Zamanla…**. Zamanlanmış kayıtlar uygulama
    çalışırken kendiliğinden başlar ve durur.
  - **Kaydet**, bir geriye dönük izleme programını arşivden indirir.
  - **Kayıtlar** (masaüstünde Canlı TV başlığında, telefonlarda kaynaklar arasında bir kutucuk) süren, zamanlanmış ve
    kaydedilmiş kayıtları, önceki oturumlardakiler dahil, Durdur, Oynat ve (masaüstünde) Sil seçenekleriyle listeler.
    Bir şey kaydedilirken masaüstü düğmesi kırmızı bir **● REC** sayısı gösterir.
  - Düz yayınlar geldikleri gibi kopyalanır; HLS en iyi kalitesinden izlenir ve AES-128 şifresi çözülür.
  - Dosyalar masaüstünde `Videos/CosmiStream/Recordings`'e, Android 10+'da `Movies/CosmiStream`'e kaydedilir.
  - Android TV uygulamasında kayıt yoktur: H618 sınıfı bir kutuda yapılan testlerde kaydırmanın takılmasına yol açtı.
    TV'de geriye dönük izleme kalır.

### YouTube

Google hesabı olmadan LibreTube tarzı bir YouTube sayfası: **Abonelikler** (her kanalın herkese açık RSS akışı,
yerel olarak saklanır), **Popüler**, **Daha sonra izle**, **Geçmiş** ve abonelikleri NewPipe'tan, LibreTube'dan ya da
Google Takeout'tan içe aktarabileceğiniz **Kanallar**. Videolar yt-dlp aracılığıyla yerleşik oynatıcıda; SponsorBlock
bölüm atlama, Return YouTube Dislike sayıları ve tercih edilen bir kaliteyle (Ayarlar → YouTube) oynar.

### Birlikte izleme

**Syncplay** protokolü üzerinden GNU/Linux, Android ve Android TV'de arkadaşlarınızla filmleri, dizileri ve Canlı
TV'yi eşzamanlı izleyin. **Birlikte İzle** sayfasında bir sunucu (herkese açık `syncplay.pl:8999` ya da kendinizinki),
bir oda adı (*Rastgele* bir oda oluşturur, *Kopyala* paylaşır), bir görünen ad ve isteğe bağlı bir parola belirleyin
ya da oynatıcının *Birlikte İzle* düğmesinden katılın. *Oynatınca Otomatik Katıl*, bir videoyu her başlattığınızda
odaya bağlanır. Sunucu destekliyorsa bağlantı TLS'ye yükseltilir (`syncplay.pl` destekler) ve **Ne izlediğimi
gizle** gerçek başlık yerine genel bir başlık gönderir. Yalnızca dosya adı paylaşılır, asla tam bir URL ya da yol
paylaşılmaz.

### Yerel dosyalar ve indirmeler

- **İndirmeler:** başlık sayfalarından doğrudan HTTP(S) yayınları ve torrentler ile Jellyfin filmleri / bölümleri.
  İndirmeler sayfası ilerlemeyi, boyutu, hızı, kalan süreyi ve eşleri; Duraklat / Devam Et, İptal, Dosyayı sil,
  Klasörü aç, Oynat ve torrentler için *İndirirken oynat* seçenekleriyle gösterir. HTTP indirmeleri aynı anda ikişer
  çalışır, yeniden başlatmadan sonra kaldığı yerden devam eder ve önce boş alan denetlenir. *İndirmeden sonra
  tohumla* (Ayarlar → İndirmeler, varsayılan olarak kapalı) biten torrentleri CosmiStream kapanana kadar paylaşır
  (seed). Dosyalar `$XDG_VIDEOS_DIR/CosmiStream`'e (ya da `~/Videos/CosmiStream`'e) kaydedilir.
- **Yerel dosyalar:** MKV / MP4 / WebM / AVI / MOV / TS / FLAC ve daha fazlasını *Dosya aç…* (**Ctrl+O**), sürükle ve bırak
  (bir klasör oynatma listesi olarak oynar), *Ara veya bağlantı yapıştır* alanına bir yol ya da `file://` URL'si
  yapıştırarak veya `cosmistream /path/movie.mkv` ile oynatın. Videonun yanındaki aynı temel ada sahip altyazılar
  otomatik olarak yüklenir. Ana Sayfa'daki *Yerel dosyalar* satırı en son 12 dosyayı devam konumlarıyla birlikte tutar.

### Eklentiler, Mağaza ve Web Kaynakları

- **Eklentiler**; kurulu Stremio eklentilerini, yüklenmiş Kodi ZIP eklentilerini (etkinleştir / devre dışı bırak /
  `~/.kodi/addons/` içine **Kodi'ye yükle** / kaldır) ve yerleşik entegrasyonları listeler. **Eklenti ekle**, Stremio
  uyumlu herhangi bir eklentiyi manifest URL'sinden kurar; **Kodi ZIP Yükle** ise yerel Kodi eklenti ya da Kodi depo
  `.zip` dosyalarını içe aktarır. CosmiStream ayrıca yerel `stremio://` bağlantılarını destekler (GNU/Linux'ta Ayarlar →
  Kaynaklar ve Eklentiler altında tek tıkla varsayılan işleyici kaydıyla), böylece eklenti sitelerindeki *Install*
  düğmeleri doğrudan CosmiStream'de açılır. Etkin Stremio eklentilerinin göz atılabilir katalogları Ana Sayfa'da
  otomatik olarak satır olarak görünür.
- **Ayarlar → Mağaza**; [stremio-addons.net](https://stremio-addons.net/)'teki topluluk eklentilerine, Stremio'nun
  resmî koleksiyonuna, **Kodi'nin resmî Omega deposuna** ve **yüklenmiş tüm Kodi depo ZIP'lerine** göz atar: arama,
  bir tür süzgeci (Tümü, Kodi, Yayınlar, Kataloglar, Altyazılar, Filmler, Diziler, TV, Anime), ızgara ya da liste
  görünümü, **Kodi ZIP Yükle**, **Yükle / Kaldır**, **Yapılandır** (Stremio) ve **Kodi.tv'de aç / ZIP indir**
  (Kodi). Katalog 12 saat önbellekte tutulur (*Yenile* onu yeniden yükler).
- **Web Kaynakları** (Eklentiler → Web Kaynakları), ücretsiz medya sunan web sitelerinin kullanıcı tarafından
  yapılandırılabilen bir listesidir: [IHavenoTV](https://ihavenotv.com/) (belgeseller), [Famelack](https://famelack.com/)
  (canlı TV, radyo, web kameraları), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) ve
  [supercartoons.net](https://supercartoons.net/) için yerleşik girdiler ve kendi HTTPS kaynaklarınız (*Web kaynağı ekle*).
- İsteğe bağlı herkese açık torrent dizini araması (Bitsearch, BT4G; Ayarlar → Yayın, masaüstü) kendi sağlayıcısının
  arkasında yalıtılmıştır; oradaki hatalar diğer oynatmaları asla etkilemez. Sonuçlar kaynak seçicide ayrı kaynaklar
  olarak görünür.

### Jellyfin, Emby ve Silo

Aynı entegrasyon **Jellyfin**, **Emby** ve **Silo** sunucularıyla çalışır (Jellyfin'in API'sini paylaşırlar; sunucu
türü `/System/Info/Public` üzerinden algılanır ve Emby'nin `/emby` temel yolu da ele alınır). Masaüstünde **Ayarlar →
Entegrasyonlar → Jellyfin / Emby / Silo Sunucusu** altında, Android'de ise **Ayarlar → Jellyfin / Emby / Silo**
altında giriş yapın (`192.168.1.10:8096` gibi yerel ağ adresleri çalışır; yapıştırılan bir `/web/…` URL'si kırpılır).
Ana Sayfa sunucunun *İzlemeye Devam Et*, *Sıradaki* ve *En yeniler* satırlarını gösterir; Kütüphane onun
kütüphanelerini listeler.
Oynatma doğrudan oynatmayı kullanır (kimlik doğrulama başlıkları mpv'ye IPC üzerinden gider, asla komut satırında
yer almaz), gerekirse sunucunun HLS dönüştürmesine geri döner ve konumu ve parça seçimlerini koruyan bir Kalite menüsü
(Orijinal, 20 … 1 Mbps) sunar; ayrıca harici altyazılar, devam etme, ilerleme bildirimi ve Sıradaki. Müzik bir ses
kuyruğu olarak oynar, fotoğraflar tam ekran bir görüntüleyicide açılır ve kitaplar indirilip varsayılan
uygulamanızda açılır. Yalnızca erişim belirteci saklanır (`jellyfin.properties`, mod 600); parolanız asla kaydedilmez.

### Trakt ve izleme takipçileri

Tüm izleme takipçileri, birleşik bir **Tümünü şimdi eşitle** özetiyle birlikte **Ayarlar → Takipçiler**'de bir arada
bulunur. Eşitlenen geçmiş doğrudan Kütüphane'ye karışır ve oynatmalar bağlı her takipçiye scrobble edilir:

- **Trakt:** Giriş yap, tarayıcınızda trakt.tv'yi açar (PKCE, gizli anahtar gerekmez; Android TV'de QR / kod akışı);
  orada CosmiStream'i onaylayın ve geri dönün. Her parça ayrı ayrı açılıp kapatılabilir: **Otomatik kayıt**
  (eklenti yayınlarından, indirmelerden ve Jellyfin'den oynat / duraklat / durdur), **İzleme geçmişi** (çift yönlü,
  izlenen tüm başlıklar Kütüphane'de görünür), **İzleme Listesi ve Kütüphane** (çift yönlü) ve **Ana Sayfada
  Sıradaki**. Kendi Trakt API uygulamanızı da kaydedebilirsiniz. CosmiStream Trakt'ı kullanır ancak Trakt tarafından
  onaylanmamış ya da sertifikalandırılmamıştır.
- **FOSS ve kendi barındırılan takipçiler:** **MediaTracker** (MIT — tam geçmiş, izleme listesi ve izlendi gönderimi),
  **Ryot** (GPL-3.0 — Jellyfin sink webhook'u ile scrobbling + isteğe bağlı GraphQL geçmiş çekme), **Yamtrack**
  (AGPL-3.0 — Jellyfin webhook'u ile scrobbling), **Watcharr** (MIT — JWT kimlik doğrulama + izlenen/planlanan çekme)
  ve **Özel Scrobble Webhook'u** (Home Assistant, n8n ya da kendi barındırdığınız herhangi bir alıcı için Jellyfin
  Webhook ya da CosmiStream JSON).
- **Bulut takipçileri:** **Letterboxd** (kullanıcı adıyla herkese açık günlük RSS eşitlemesi + masaüstünde
  `watched.csv`, `diary.csv` ve `watchlist.csv` için CSV içe aktarma), **Simkl** (PIN OAuth / belirteç; film, TV ve
  anime geçmişi, izleme listesi ve scrobbling) ve **MDBList** (kişisel API anahtarı, izleme geçmişi ve izleme listesi
  eşitlemesi).
- **Anime: AniList ve MyAnimeList:** **Ayarlar → Takipçiler → Anime**'den giriş yapın. Tarayıcı CosmiStream'e geri
  döner ya da gösterdiği adresi siz yapıştırırsınız. Bir anime bölümünün ya da filminin %80'ini izlediğinizde
  listenizdeki ilerlemesi artar (asla azalmaz) ve son bölüm onu tamamlandı olarak işaretler. CosmiStream doğru
  girdiyi, başlığın IMDb kimliğini açık [ARM](https://arm.haglund.dev) eşlemesinde arayarak bulur. Anime olmayan
  başlıkların orada girdisi yoktur, bu yüzden onlar için hiçbir şey gönderilmez.

Kimlik bilgileri gizli olarak saklanır (masaüstünde `trakt.properties` / `trackers.properties` /
`anime-tracking.properties`, mod 600; Android yedeklerinin dışında tutulur).

### Ayarlar rehberi

Ayarlar'da bir profil başlığı, bir **Ayarlarda ara** kutusu (Enter ilk eşleşmeyi açar) ve şu bölümler bulunur:

| Grup | Bölüm | İçeriği |
| --- | --- | --- |
| Tercihler | **Arayüz** | Uygulama dili (14 dil arasından cihazdan otomatik algılanır), arayüz modu (Masaüstü / TV 10-foot), arayüz yakınlaştırma, metin boyutu, gezinme düzeni (yan şerit / üst çubuk), CosmiStream başlık çubuğu (GNU/Linux, BSD, GNU/Hurd; yeniden başlatmadan sonra), gizlilik |
| | **Oynatıcı** | Video oynatıcı seçimi ve penceresi (X11/XWayland gömülü, yerel Wayland HDR/VRR ya da ayrı pencere), oynatma seçenekleri (çevresel ses, donanımsal kod çözme, küçültünce duraklat), masaüstü uygulaması seçenekleri, atlanacak bölümler (jenerik/özet/kapanış), Sıradaki geri sayımı, HDR politikası, denetim stili, GLSL ölçeklendirme gölgelendiricileri ve VapourSynth (`.vpy`) |
| | **Yayın** | Önbellek boyutu, libtorrent eş profili (Varsayılan / Hafif / Hızlı / Çok Hızlı / Özel), yönlendirici port eşlemesi, dönüştürme profili ve Stremio yayın sunucuları için bir durum denetimi |
| | **Altyazılar** | Tercih edilen diller, otomatik yükleme, altyazı kaynakları |
| | **Meta Veriler** | Kaynaklar (Cinemeta; anahtarla TMDB), dil (varsayılan olarak cihaz yerel ayarı), API anahtarları |
| | **Eşitleme ve Puanlar** | Puan kaynakları (MDBList, bölüm puanları), Takipçiler kısayolu |
| Entegrasyonlar | **Kaynaklar ve Eklentiler** | Bağlı sağlayıcıların özeti, `stremio://` varsayılan işleyici kaydı, eklenti yöneticisi |
| | **Jellyfin** · **Takipçiler** · **YouTube** | Jellyfin, Trakt + FOSS/bulut takipçileri ve YouTube için giriş ve seçenekler |
| Bu cihaz | **İndirmeler** | İndirme klasörü, tohumlama (seeding), yerel dosya geçmişi |
| | **Hakkında** | Sürüm, güncelleme denetimi, otomatik yedekleme, dışa aktarma / geri yükleme, kaynak kodu ve geri bildirim |
| Hesap | **Profilleri Yönet** | Profil kutucukları (geçiş / düzenleme), profil ekleme, ad ve resim, profil seçici |
| CosmiStream | **Temalar** | 10 yerleşik tema, özel temalar, JSON içe / dışa aktarma |
| | **Mağaza** | Topluluk eklenti kataloğu |

**Arayüz yakınlaştırma ve metin boyutu.** X11'de Java tüm pencereleri yalnızca tam sayılarla ölçekleyebilir, bu yüzden
CosmiStream kendini kendisi ölçekler. **Arayüz Yakınlaştırma** (%80–200) metni, simgeleri ve boşlukları ölçekler;
**Otomatik** masaüstü ölçeğinizi (örneğin %150'deki KDE Plasma %135 verir) ya da ekran çözünürlüğünü izler.
**Metin Boyutu** (%100–175) metni yakınlaştırmanın üzerine ek olarak büyütür. İkisi de yeniden başlatmadan sonra
uygulanır.

**Profiller ve resimler.** Her profil yerleşik bir resim, kendi fotoğrafınızı (kare kırpılmış) ya da renkli bir
zemin üzerinde baş harfini kullanabilir. Profiller yalnızca bu cihazda bulunur.

**Temalar.** Event Horizon (varsayılan), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian ve Cosmic Light; ayrıca kendi temalarınız (JSON paletleri oluşturun,
içe ya da dışa aktarın).

**Meta veriler.** Başlıklar, özetler ve görseller Cinemeta'dan gelir (metahub afişleri ve arka plan görselleriyle).
Bir TMDB anahtarıyla TMDB; fotoğraflı tam oyuncu kadrosunu, fragmanları ve biyografileri meta veri dilinizde ekler;
MDBList (anahtarla) ve Rotten Tomatoes ise IMDb / RT / Metacritic puanlarını ekler.

**Yedekleme ve geri yükleme ile dosya seçici.** Ayarlar → Hakkında; profilleri, kütüphaneyi, izlenme durumunu,
temaları, eklentileri ve ayarları taşınabilir bir JSON dosyasına aktarır, masaüstünde ya da Android'de alınmış
yedekleri geri yükler ve beşe kadar otomatik yerel anlık görüntü tutar (günlük, haftalık ya da her açılışta).
0.3.7'den beri yedekler **CloudStream depolarınızı ve uzantılarınızı** ve **Kodi eklentilerinizi** de içerir (16 MB'a
kadar ZIP'ler gömülür; depodan kurulmuş daha büyükleri yeniden indirilir). Eklentiler kod çalıştırdığı için geri
yükleme, her uzantıyı ve eklentiyi indirme sunucusuyla birlikte listeler ve yalnızca işaretli bıraktıklarınızı kurar;
komut ya da betik çalıştıran ayarlar (özel oynatıcı komutu, VapourSynth betiği) asla geri yüklenmez. Yedekler
eklenti URL'lerinizi (çoğu zaman debrid anahtarları içerir) ve IPTV girişlerinizi içerir, bu yüzden onları gizli
tutun. Masaüstündeki dosya açma / kaydetme / yükleme pencereleri
sistemin kendisininkilerdir (Linux, BSD ve Flatpak'te XDG masaüstü portalı; Windows ve macOS'ta yerel pencereler); TV
modunda ve portal yoksa CosmiStream'in temaya uyumlu seçicisi (Konumlar kenar çubuğu, canlı süzgeçli arama,
sürükle-bırak) kullanılır; Android'de CosmiStream mümkün olduğunda
sistem dosya seçicisini kullanır ve yerel bir seçicisi olmayan Android TV kutularında ve minimal cihazlarda otomatik
olarak kendi yerleşik dosya seçicisine (Konumlar, USB/SD depolama ve MediaStore erişimiyle) geri döner.

## Android ve Android TV

**Android 8.0 (API 26) veya daha yenisini** gerektirir (otomatik libVLC yedeğiyle gömülü libmpv kullanır).
Ayarlar → Oynatma → *Oynatıcı motoru* her videoyu
[Just Player](https://github.com/moneytoo/Player)'a da verebilir; bu, uyumlu cihazlarda Dolby Vision için iyi bir
seçimdir (Profil 7 dosyaları iyileştirme katmanı olmadan Profil 8.1 olarak oynar; sonuçlar cihazın donanımına
bağlıdır). CosmiStream başlığı, başlangıç konumunu ve yayını (istek başlıkları gerektiğinde yerel bir aktarıcı
üzerinden) iletir ve durma konumunu geri okur, böylece devam etme, izlendi işaretleri ve İzlemeye Devam Et çalışmaya
devam eder. Ayrıca oynatıcının *Paylaş ve Yayınla* sayfasında *Just Player'da aç* olarak da bulunur.

**Dolby Vision ve HDR10+, uygulamanın içinde.** DV / HDR10+ yayınları CosmiStream'in kendi oynatıcısında oynar (aynı
denetimler, parçalar, devam etme, jeneriği atlama ve Sıradaki). Masaüstünde motor libplacebo'lu (`gpu-next`) mpv'dir:
Dolby Vision RPU'sunu (profil 5 IPT yeniden şekillendirme, tam iyileştirme katmanıyla profil 7, profil 8) ve HDR10+
meta verilerini kare başına dinamik ton eşlemeyle uygular. Dolby Vision yayın adından ve dosyanın kendisinden tanınır
(mpv, oynatıcının Yayın panelinde gösterilen DoVi profilini bildirir). Ayarlar → Oynatıcı → *Dolby Vision ve HDR10+
modu* onu kapatır. Flatpak, FFmpeg 9.1 ve libplacebo ile mpv 0.42'yi içerir; AppImage sistemin mpv'sini kullanır
(Dolby Vision için 0.36+ gerekir). Android'de uygulama içi bir ExoPlayer (Media3) motoru cihazın donanımsal Dolby
Vision kod çözücüsünü kullanır ya da Just Player harici bir uygulama olarak kullanılabilir.

Android uygulaması aynı kapsamı sunar: Ana Sayfa (**kurulu eklenti katalog satırları** dahil), Keşfet, Kütüphane
(tam Trakt ve takipçi izleme geçmişini gösteren `All | History | Watchlist` süzgeçleriyle), Takvim, yayınlarıyla
başlık sayfaları, mpv/libVLC oynatıcısı (parçalar, çevrim içi altyazılar, jeneriği / özeti / kapanışı atlama,
Sıradaki geri sayımı, SponsorBlock, HDR politikası, **18 GLSL ölçeklendirme gölgelendiricisinin tamamı** — NVIDIA NIS,
ArtCNN, Sony Reality Creation, AMD CAS, Anime4K, FSRCNNX — ve Stremio tarzı animasyonlu torrent arabelleğe alma),
Stremio uyumlu eklentiler (yerel `stremio://` bağlantı işlemeyle), **CloudStream depoları ve `.cs3` uzantıları**
(WebView ile Cloudflare çözme ve SNI atlatmayla DexClassLoader üzerinden yerel olarak çalışır), **Topluluk ve Kodi
Mağazası** ile **Kodi ZIP Yükle**, torrentler (**Ayarlar → Yayın**'da sunucu durumu, önbellek boyutu, torrent
profilleri ve dönüştürme seçenekleriyle), Jellyfin, Canlı TV (**yerel M3U/M3U8 ve XMLTV EPG yükleme** ile) ve Pluto
TV, resmî YouTube bölümleri (NewPipeExtractor aracılığıyla) ve bir YouTube sayfası, birleşik **Ayarlar → Takipçiler**
(Trakt, MediaTracker, Ryot, Yamtrack, Watcharr, Özel Webhook, Letterboxd, Simkl, MDBList), Birlikte İzle, 14 dil
arasında otomatik cihaz dili algılama, yerel sistem seçicisi olmayan cihazlarda yerleşik bir Android dosya seçici
yedeği, yerleşik resimli profiller, yedeklemeler ve **Kaynaklar** (Web Kaynakları). Ayarlar; arama, gruplanmış
kartlar ve tablet ile TV'de iki bölmeli düzeniyle Masaüstü'yle aynıdır. Android TV özel bir **sinema TV arayüzü**
kullanır (**Ana Sayfa**, **Keşfet**, **Belgeseller**, **Tiyatro**, **Çizgi Filmler**, **Evrenler**, **Canlı TV**,
**Kütüphane** ve **Ayarlar** için simgeli ve etiketli sol şerit, Stremio tarzı çift kontrastlı odak halkaları,
canlı odak önizlemeli tam genişlikte vitrin, Bugünün İlk 10'u satırı, temiz 2 satırlık başlıklara sahip 16:9
İzlemeye Devam Et kartları); Android TV başlatıcısına doğrudan bir **CosmiStream Ana Ekran kanalı** ve
**Play Next** ("Sıradakine geç") İzlemeye Devam Et girdileri yayımlar ve
[kendi barındırdığınız bildiriciden](#kendi-barındırdığınız-bildirici-yeni-bölümler-ve-çıkışlar) gelen çıkış
bildirimleri için **UnifiedPush** dağıtıcılarına (**Sunup**, ntfy, NextPush) sorunsuzca kaydolur. Hiçbir Google
hizmeti gerekmez.

### CosmiStream TV (Android TV uygulaması)

**CosmiStream TV**, aynı uygulamanın Android TV / Google TV kutuları ve akıllı TV'ler için derlenmiş ayrı bir
APK'sidir (`app.cosmistream.android.tv`; böylece telefon uygulamasının yanına kurulur ve kendi ayarlarını tutar).
[Barış'ın F-Droid deposundan](#kurulum), [Obtainium](#kurulum)'dan ya da sürüm sayfasından edinin
(64 bit kutular için `CosmiStream-TV-<version>-arm64.apk`, eski 32 bit kutular için `…-armv7.apk`, Intel kutular için
`…-x86_64.apk` / `…-x86.apk`). Uygulama içi güncelleyicisi her zaman yalnızca kutunun kendi işlemcisine uygun TV
APK'sini kurar. Telefon uygulamasından farklı olarak yaptıkları:

- **Her zaman 10-foot TV düzeni**, her cihazda, yukarıdaki D-pad şeridiyle.
- **Görüntü kalitesi, TV'nin yöntemiyle.** *Ayarlar → Video ve HDR Hattı → TV görüntü işleme* (varsayılan olarak
  açık) her videoyu TV'nin kendi donanımsal kod çözücüsünden doğrudan video düzlemine oynatır, böylece cihazın
  görüntü işlemcisi onun üzerinde tam kapasiteyle çalışır: **Sony Cognitive Processor XR / X1** (XR upscaling, XR
  Contrast, XR Motion Clarity), LG α, Samsung, Philips, TCL ve diğerleri. Bu durumda GLSL gölgelendiricileri
  kullanılmaz. Bir dosya bu şekilde oynatılamıyorsa oynatıcı kendiliğinden mpv / libVLC'ye geri döner. Canlı TV
  kanalları mpv'de kalır (IPTV biçimleri, hızlı kanal değiştirme).
- **Yerel HDR.** HDR10, HLG, Dolby Vision ve HDR10+ TV'yi yayının kendi meta verileriyle HDR moduna geçirir. Buna
  YouTube HDR videoları da (VP9.2 / 10 bit AV1) dahildir; bunlar yalnızca ekran HDR bildirdiğinde seçilir. SDR bir
  ekranda ya da *HDR Uyum Politikası* TONE_MAP / FORCE_SDR olarak ayarlıyken HDR, mpv tarafından ton eşlenir.
  (Telefon uygulaması bunu yalnızca politika PASSTHROUGH olarak ayarlıyken yapar; AUTO'da mpv'yi ve
  gölgelendiricilerini korur.)
- **Kare hızını eşle** (varsayılan olarak açık): ekran videonun kare hızına geçer (23,976 / 24 / 25 / 50 /
  59,94 / 60 Hz), böylece filmler 3:2 titremesi olmadan oynar. Oynatıcı kapanınca normal moda geri döner.
- **Daha hızlı torrentler:** varsayılan olarak *Hızlı* eş profili ve bir torrent oynarken Wi-Fi'nin yüksek
  performans / düşük gecikme modunda tutulması (TV kutuları Wi-Fi'de agresif biçimde güç tasarrufu yapar). Kablolu
  bağlantı ve yönlendiriciniz izin veriyorsa *Ayarlar → Yayın → Yönlendirici portlarını aç* en çok yardımcı olanlardır.
- **Kendine ait başlatıcı entegrasyonu:** Ana Ekran kanalları, Play Next ve canlı kanal kutucukları, aynı cihazda
  telefon uygulaması kurulu olsa bile her zaman CosmiStream TV'yi açar.
- **Kumandaya uygun dosya seçici:** M3U / XMLTV dosyalarını, eklenti ZIP'lerini, yedekleri ve resimleri açmak, dokunmatik
  odaklı sistem seçicisi yerine her zaman CosmiStream'in D-pad seçicisini (USB sürücüler, Download, Movies…) kullanır.
- **Zayıf kutularda hafif:** satırları yalnızca ekrandaki kartları oluşturan bir leanback Ana Sayfa, 16 bit görseller,
  afiş animasyonları ya da zamanlanmış arka plan değişimleri yok, kutunun RAM'ine göre boyutlandırılan oynatma
  arabellekleri, yalnızca bir video gerektirdiğinde başlatılan ve arayüz iş parçacığı dışında kapatılan mpv (bir
  videodan ya da uygulamadan çıkarken donma olmaz) ve kutunun donanımsal olarak çözebildikleriyle sınırlı YouTube
  biçimleri (VP9 / AV1 olmayan kutularda H.264). TV uygulamasında indirme ve Canlı TV kaydı yoktur (ikisi de telefon /
  tablet özellikleridir); geriye dönük izleme çalışır.
- **Ana oynatıcıda YouTube:** YouTube videoları, fragmanlar ve YouTube canlı kanalları CosmiStream'in kendi
  oynatıcısında, devam etme ve SponsorBlock ile açılır.
- **Güncel kalan başlatıcı kanalları:** Popüler / Yakında / Kütüphane kanalları ve yıldızladığınız kanallardan
  (iptv-org, Famelack, Pluto TV…) logolarıyla oluşan, kutucuğa odaklanıldığında kanalı canlı oynatan bir **Canlı TV**
  kanalı. Kanallar *Ayarlar → Temalar → Uygulama simgesi*'nde seçtiğiniz uygulama simgesini kullanır.

## Dosyalar ve gizlilik

CosmiStream'de hesap, reklam, analiz ya da telemetri yoktur. GNU/Linux'ta her şey
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` içinde durur (Flatpak kendi korumalı yapılandırma dizinini kullanır):

| Dosya / klasör | İçerik |
| --- | --- |
| `profiles.txt`, `avatars/` | Profil adları ve profil resimleri |
| `playback.properties` | Uygulama ve oynatıcı ayarları (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Kütüphane ve izlendi işaretleri |
| `addons.txt`, `addons/` | Kurulu Stremio eklentileri ve önbelleğe alınmış manifestleri |
| `kodi-addons.json`, `kodi-addons/` | Yüklenmiş Kodi eklenti ve depo ZIP arşivleri |
| `trakt.properties`, `trakt_state.json` | Trakt belirteçleri (mod 600) ve eşitleme / geçmiş durumu |
| `trackers.properties`, `trackers_state.json` | Alternatif takipçi belirteçleri / anahtarları (mod 600) ve önbelleğe alınmış geçmiş |
| `jellyfin.properties` | Jellyfin sunucusu ve erişim belirteci (mod 600) |
| `youtube.json` | YouTube abonelikleri, Daha sonra izle, geçmiş |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Canlı TV favorileri ve yüklenmiş M3U oynatma listesi |
| `web_sources.txt` | Web Kaynaklarınız |
| `downloads.json`, `local_media.json` | İndirme listesi ve yerel dosya geçmişi |
| `themes/` | Özel temalar |
| `backups/` | Otomatik yedekler |
| `marketplace-*.json`, `marketplace-kodi.xml` | Mağaza kataloğu önbelleği (Stremio ve Kodi) |

Masaüstünde yapılandırma klasörü kullanıcınıza özeldir (mod 700) ve anahtar ya da belirteç içeren dosyalar mod 600'dür.
Android'de eklenti URL'leri, IPTV girişleri ve Birlikte İzle parolası Android'in bulut yedeklemesi ve cihaz aktarımı
dışında tutulur ve belirteçler günlük iletilerinden çıkarılır.

Kullanılan ağ hizmetleri: Cinemeta / metahub (başlıklar ve görseller), kurduğunuz eklentiler, Mağaza'yı açtığınızda
Mağaza katalogları (stremio-addons.net, api.strem.io, mirrors.kodi.tv ve yüklenmiş tüm Kodi depoları), anahtarlarını
eklediğinizde TMDB / MDBList, Wikidata ve Wikipedia (evrenler, özetler, yapım adları), Wikimedia Commons (evren logoları), video
sitesi kaynakları ve hayran yapımları için Internet Archive, Odysee, PeerTube, BitChute ve diğer video siteleri, TMDB
anahtarı olmadığında sezon afişleri için TVmaze (Ayarlar → Meta Veriler → *Sezon Afişleri*), atlama zaman damgaları
için IntroDB / AniSkip / ani.zip / TheIntroDB, torrent dizini araması açıkken Bitsearch / BT4G, Trakt (puanlar,
yorumlar ve ilgili başlıklar; hesabınız yalnızca giriş yaparsanız), bağladığınız alternatif izleme takipçileri
(MediaTracker, Ryot, Yamtrack, Watcharr, Letterboxd RSS, Simkl, MDBList ya da özel webhook'lar), YouTube (yt-dlp /
NewPipeExtractor aracılığıyla), SponsorBlock, altyazı eklentileri, Canlı TV için iptv-org ve Pluto TV, güncelleme
denetimleri için CodeFloe, Birlikte İzle için seçtiğiniz Syncplay sunucusu ve bir torrent oynattığınızda BitTorrent
eşleri. Torrent eşleri IP adresinizi görür (VPN önerilir) ve UPnP / NAT-PMP yönlendirici port eşlemesi siz
etkinleştirmedikçe kapalıdır (Ayarlar → Yayın → Yönlendirici portlarını aç).

Yapım sayfaları ayrıca bir dizinin kendi adı, yayın platformu ve bölüm özetleri için TVmaze'e, kendi dizilerinin
özetleri için tabii'ye, sahne yapımları için National Theatre at Home, Marquee TV ve Globe Player kataloglarına
bağlanır. Platform logoları platformların kendi sitelerinden veya TMDB'den yüklenir.

## Güvenlik

- **Eklenti korumalı alanı:** masaüstünde CloudStream `.cs3` uzantıları uygulamanın dışında, depo başına bir çalışan
  süreçte (aynı anda en fazla dört), Kodi eklentileri ise her biri ayrı bir Python sürecinde çalışır. İnternet erişimleri
  vardır; döndürdükleri her şey (yayın URL'leri, başlıklar, altyazılar) doğrulanır. Çalışan bir korumalı alan yoksa
  çalışmazlar. Ayarlar → Eklentiler → **Eklenti korumalı alanı** etkin modu gösterir.
  - **GNU/Linux:** **bubblewrap** ev klasörünüzü, CosmiStream'in belirteçlerini, D-Bus'ı ve ekranı gizler; x86_64 ve
    ARM64'te bir seccomp filtresi Unix soketlerini de engeller. Dönüştürülen uzantı kodu uzantılar için salt okunurdur.
  - **Flatpak:** aynı seccomp filtresiyle bir `flatpak-spawn --sandbox` alt korumalı alanı.
  - **Windows:** bir AppContainer (yalnızca internet, dosyalarınıza erişim yok) ve süreç sayısı ile belleği sınırlayan
    bir iş nesnesi (job object).
  - **macOS:** dosyalarınıza, anahtar zincirine ve CosmiStream'in belirteçlerine erişimi olmayan bir `sandbox-exec`
    profili.
  - CI, uygulamanın korumalı alan öz sınamasını Windows ve macOS'ta çalıştırır; bu iki korumalı alan bunun ötesinde çok
    az kullanıldı.
  - **BSD ve GNU/Hurd:** korumalı alan yoktur, bu yüzden eklentiler çalışmaz.
- **Android'de eklentiler:** CloudStream uzantıları izni ve ağı olmayan yalıtılmış bir süreçte çalışır (bağlantıları
  uygulama kurar). Kodi eklentileri sağlamlaştırılmıştır, ama hesaplarınız dahil CosmiStream'in erişebildiği her şeye
  erişebileceklerini varsayın: yalnızca güvendiklerinizi kurun.
- **Eklenti güveni:** bir CloudStream deposu eklemek ya da bir Kodi ZIP'i kurmak bir kez onay ister, uzantılar
  yalnızca HTTPS üzerinden indirilir ve kurulu her `.cs3` SHA-256 ile sabitlenir ve yüklenmeden önce denetlenir. Kodi
  eklenti bağımlılıkları kurulmadan önce onay için listelenir.
- **İmzalı güncellemeler:** her sürüm `SHA256SUMS` ve `SHA256SUMS.sig` (Ed25519) içerir. Masaüstü güncelleyicisi
  ikisini de uygulamaya gömülü açık anahtara karşı denetler; Android güncellemeleri APK imzalama anahtarıyla korunur.
- **Ağ:** eklentiler istekleri yerel ağınıza yönlendiremez, Jellyfin ve Kodi kimlik bilgileri yönlendirmeleri asla
  izlemez, magnet bağlantıları ve diğer uygulamalardan gelen bağlantılar oynatmadan önce sorar ve mpv TLS
  sertifikalarını her zaman doğrular.
- **Bildirme:** lütfen güvenlik sorunlarını CodeFloe ya da GitHub deposu üzerinden gizli olarak bildirin.

## Kaynaktan derleme

### Masaüstü (GNU/Linux; aynı jar her masaüstü sisteminde çalışır)

**JDK 17+** ve **Gradle** (ortak `:core` modülü için) gerekir:

```sh
gradle :core:jvmJar
mkdir -p build/desktop-classes dist/CosmiStream.AppDir/usr/lib
desktop/cloudstream-bridge/build.sh   # optional: CloudStream (.cs3) plugin support
javac --release 17 -cp 'desktop/lib/*:core/build/libs/*' -d build/desktop-classes desktop/src/main/java/app/cosmistream/*.java
cp -r desktop/src/main/resources/* build/desktop-classes/
jar --create --main-class app.cosmistream.CosmiStream --file dist/CosmiStream.AppDir/usr/lib/cosmistream-desktop.jar -C build/desktop-classes .
packaging/prepare-appdir.sh
dist/CosmiStream.AppDir/AppRun
```

Diğer sistemler için jar'ı `dist/desktop-jars/` içine kopyalayın ve `packaging/build-jpackage.sh windows` (Windows'ta,
JDK 17+ ve 7-Zip ile) ya da `packaging/build-jpackage.sh macos` (macOS'te) komutunu, BSD / GNU/Hurd tar arşivi için
ise `packaging/build-portable.sh` komutunu çalıştırın. `packaging/natives/README.md` FreeBSD ve GNU/Hurd libtorrent
derlemelerini açıklar.

`desktop/cloudstream-bridge/build.sh`, masaüstü uygulamasının CloudStream `.cs3` uzantılarını (kendi aramaları,
bölüm aramaları, `loadLinks` ve çıkarıcıları) çalıştırmasını sağlayan küçük uyarlayıcı jar'ı derler; böylece
yayınları doğrudan Kaynaklar panelinde oynar. Kullandığı uzantı çalışma ortamı (CloudStream'in JVM kütüphanesi,
Kotlin, OkHttp, Jsoup ve dex2jar, ~24 MB, `desktop/src/main/resources/cloudstream/runtime.lock` içinde SHA-256 ile
sabitlenmiş), bir CloudStream uzantısı ilk kullanıldığında uygulama tarafından indirilir. Uyarlayıcı olmadan uygulama
basit bir sayfa kazıyıcıya geri döner. CloudStream istekleri, İSS'lerin ana makine adı (SNI) filtrelemesi onları
sıfırlamasın diye TLS ClientHello'yu böler; bunu kapatmak için `COSMISTREAM_SNI_BYPASS=0` ayarlayın. Uzantılardan
gelen magnet / `.torrent` bağlantıları Torrentio'nunkiler gibi oynatılır ve indirilir. Cloudflare denetiminin
arkasındaki siteler, kurulu bir Chromium ailesi tarayıcıda (Chromium, Chrome, Brave, Edge, Vivaldi ya da
`COSMISTREAM_BROWSER`) kendi CosmiStream profiliyle açılır; pencere yalnızca denetim bir tıklama gerektirdiğinde ekrana
gelir ve elde edilen izin (clearance) çerezi o site için yeniden kullanılır.

Android'de Ayarlar → Kaynaklar ve eklentiler → CloudStream eklentileri depo ekler ve `.cs3` uzantılarını kurar; bunlar
paketteki CloudStream kütüphanesine karşı yerel olarak (DexClassLoader) çalışır; Cloudflare denetimleri bir WebView
kullanır.

Başlatıcı, mpv'nin X11/XWayland'de pencerenin içine (X11 pencere kimliği aracılığıyla) gömülebilmesi için
`--add-exports=java.desktop/sun.awt` ve `--add-opens=java.desktop/sun.awt.X11` seçeneklerini geçirir. Yerel Wayland
modu (Ayarlar → Oynatıcı → Video Penceresi ya da saf Wayland oturumlarında otomatik yedek), bir X11 pencere kimliğine
gerek duymadan mpv'yi JSON IPC üzerinden doğrudan Wayland'de çalıştırır.

- **AppImage:** `packaging/build-appimage.sh` (AppImageKit `appimagetool` kullanır; AppDir
  `dist/CosmiStream.AppDir` altında oluşturulur).
- **Flatpak:** `packaging/build-flatpak.sh` (OpenJDK 17 uzantısıyla Freedesktop 26.08 çalışma ortamı; manifest
  `packaging/flatpak/` içinde).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

Sürüm imzalaması `COSMISTREAM_KEYSTORE` (yol), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` ve
`COSMISTREAM_KEY_PASSWORD` değerlerini ortamdan okur; bunlar olmadan sürüm APK'leri hata ayıklama anahtarıyla
imzalanır. R8 koruma kuralları `android-app/proguard-rules.pro` içindedir.

## Kendi barındırdığınız bildirici (yeni bölümler ve çıkışlar)

`notifier/`, Cinemeta çıkış verilerini kullanarak takip edilen dizilerin yeni bölümleri ve takip edilen filmlerin
yaklaşan ve çıkan sürümleri için Android uygulamasına **UnifiedPush** bildirimleri gönderen, isteğe bağlı, kendi
barındırdığınız bir hizmettir (Java 17, üçüncü taraf bağımlılığı yok, GPLv3). İletiler standart WebPush'tur (RFC 8291
ile şifreli, VAPID imzalı), bu yüzden ntfy gibi herhangi bir UnifiedPush dağıtıcısıyla çalışır.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Onu bir TLS ters vekil sunucusunun arkasına koyun ve URL'sini ve belirtecini uygulamaya girin. Her cihaz ayrıca
kendi rastgele anahtarını kaydeder, böylece diğer belirteç sahipleri onun aboneliğini değiştiremez ya da kaldıramaz;
push uç noktaları herkese açık HTTPS sunucuları olmalıdır ve `/test` hız sınırlıdır. Yapılandırma, HTTP API ve
yük biçimi için [`notifier/README.md`](notifier/README.md) dosyasına bakın.

## Otomatik derlemeler ve sürümler

`.github/workflows/build.yml`; push'larda ve çekme isteklerinde R8 ile küçültülmüş Android sürüm APK'lerini (ABI
başına bir tane ve evrensel bir APK), bir GNU/Linux AppImage'ı, bir Flatpak paketini, Windows kurulum programını ve
zip'ini, macOS disk görüntüsünü, BSD / GNU/Hurd taşınabilir tar arşivini, Tizen ve webOS TV paketlerini ve bildirici
jar'ını (artı bir kapsayıcı imajı duman testi derlemesini) derler. CI'da `COSMISTREAM_KEYSTORE_B64` (base64 anahtar
deposu) ve yukarıdaki üç imzalama gizli anahtarını depo gizli anahtarları (secrets) olarak ayarlayın; R8 eşleme
dosyası, çökme izlerinin karartmasını kaldırmak için bir yapı (artifact) olarak yüklenir. Tüm eylemler commit SHA'larına
sabitlenmiştir; appimagetool ve AppImage çalışma ortamı da sabitlenmiş ve sağlama toplamı doğrulanmıştır.

`v*` ile eşleşen etiketler bir `SHA256SUMS` dosyasını `COSMISTREAM_UPDATE_SIGNING_KEY` gizli anahtarıyla
(Ed25519, PKCS#8 PEM; o olmadan sürüm başarısız olur) imzalar ve onu, `SHA256SUMS.sig` dosyasını ve yapıları GitHub
Release'e yayımlar; aynı iş bunları `packaging/forgejo-release.sh` aracılığıyla eşleşen
[CodeFloe sürümüne](https://codefloe.com/BarisBayraktar/CosmiStream/releases) (Obtainium'un ve Barış'ın F-Droid
deposunun kaynağı) yansıtır ve gerekirse sürümü oluşturur. CodeFloe'nun ek dosya kotasının rahatça altında kalmak
için birincil dosyalar (ARM APK'leri, AppImage, Flatpak ve bildirici jar'ı) son 3 sürüm için doğrudan CodeFloe'ya
yüklenir; daha büyük evrensel ve x86/x86_64 APK'leri ile daha eski ya da yerini yenisine bırakmış sürümlerin ek
dosyaları ise GitHub Release'i gösteren Forgejo harici sürüm varlıkları olarak bağlanır. `-suffix` içeren etiketler
(örneğin `v0.2.0-beta.1`) ön sürüm olur. Her şey yalnızca GitHub çalıştırıcılarında derlenir ve iş akışını
CodeFloe'nun Actions'ı alırsa işler kendilerini atlar. Yansıtma adımı bir `CODEFLOE_TOKEN` gizli anahtarı (depo
yazma yetkisine sahip CodeFloe erişim belirteci) gerektirir ve sürüm imzalama gizli anahtarları eksikse yayımlamayı
reddeder, böylece hata ayıklama anahtarıyla imzalanmış APK'ler asla CodeFloe'ya ulaşmaz.

## Test durumu

0.7 itibarıyla neyin, nasıl denetlendiği. [Kurulum](#kurulum) bölümündeki "deneysel" ifadesi, bir platformun CI
tarafından derlenip denetlendiği ancak gerçek cihazlarda az kullanıldığı anlamına gelir.

**Her push'ta CI tarafından denetlenenler** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Paket | Otomatik denetimler |
|---|---|
| Android ve Android TV APK'leri | çekirdek birim testleri (`:core:jvmTest`), R8 ile sürüm derlemesi |
| GNU/Linux AppImage ve Flatpak | çekirdek birim testleri, derleme |
| Windows `.msi` ve `.zip` | yalnızca derleme (henüz açılış denetimi yok); eklenti korumalı alanı öz sınaması |
| macOS `.dmg`, Apple Silicon ve Intel | `.dmg`'deki uygulama açılır ve bir çökme raporu olmadan 45 sn çalışmaya devam eder, bir ekran görüntüsüyle (Apple Silicon olanı profil ekranını, macOS menü çubuğundaki menüleri ve temalı başlık çubuğunu gösterir); paketteki libtorrent4j kütüphanesi yüklenir ve bir torrent oturumu 15 sn çalışır; başlatıcının ve Java çalışma ortamının `.dmg`'nin işlemcisine ait olduğu denetlenir; eklenti korumalı alanı öz sınaması |
| Intel macOS libtorrent4j kütüphanesi | libtorrent4j'nin v2.1.0-35 kaynağından derlenir; dışa aktarılan JNI işlevleri asıl projeninkilerle karşılaştırılır, yerel ve Java duman testleri yapılır, yalnızca sistem kütüphanelerine bağlanır |
| Samsung Tizen / LG webOS uygulaması | JavaScript denetimi |
| Kendi barındırdığınız bildirici | birim testleri |
| FreeBSD / GNU/Hurd torrent kütüphaneleri (sürüm etiketleri) | sanal makinelerde derlenir; yerel duman testi, FreeBSD'de Java duman testi |
| Sürümler | `SHA256SUMS` imzalanır ve imza uygulamaların güncelleme anahtarına karşı doğrulanır |

**Elle denenenler:**

- GNU/Linux (X11 ve Wayland'de KDE Plasma): AppImage ve Flatpak; uygulamanın kendi başlık çubuğu ve Plasma
  panelindeki genel menü dahil.
- Android: APK'ler bir telefonda, bir tablette, bir Android TV kutusunda (Allwinner H618: iyi çalışıyor, zaman zaman
  biraz yavaş) ve bir sanal makinede.
- Windows: bir sanal makinede `.msi` kurulum programı (taşınabilir `.zip` henüz değil), uygulamanın kendi başlık
  çubuğu dahil.
- Samsung Tizen / LG webOS uygulaması: bir masaüstü tarayıcısında web sayfası olarak.

**Henüz test edilmedi. Test edenlere kapımız açık:** proje sorumlusu bunları test edemiyor. Yapabiliyorsanız lütfen
en son sürümü deneyin ve neyin çalışıp neyin çalışmadığını içeren bir
[sorun kaydı açın](https://codefloe.com/BarisBayraktar/CosmiStream/issues) (Ayarlar → Hakkında → Sorun Bildir sistem
bilgilerinizi doldurur).

- Gerçek bir TV'de Samsung `.wgt` ve LG `.ipk` (yalnızca tarayıcı sürümü denendi).
- Elle macOS: CI'ın açılış denetiminin ötesinde Apple Silicon `.dmg` ve Intel `.dmg` (aşağıdaki macOS sanal makinesi
  Ventura kurulumunu hiç tamamlayamadı, bu yüzden şimdilik bir kenara bırakıldı).
- Windows: taşınabilir `.zip` (CI yalnızca derliyor; henüz açılış denetimi yok).
- Sony Android TV gibi daha fazla kutu ve TV'de CosmiStream TV (Ayarlar → Hakkında → Uygulama günlüğü'nden
  `CosmiFrames` satırlarını gönderin; cihazın hangi işleme profilini aldığını söylerler).

**CosmiStream TV'yi düşük donanımlı bir TV kutusu gibi test etmek.** `packaging/android-tv-emulator.sh [app.apk]`,
bir Allwinner H618 kutusu gibi şekillendirilmiş (4 çekirdek, 4 GB RAM, 384 MB Java yığını, yalnızca 32 bit kullanıcı
alanı) bir Android TV 12 emülatörü oluşturup başlatır ve verilen APK'yi kurar. `x86` APK'sini kullanın: bu tür
kutulardaki `armeabi-v7a` gibi 32 bit bir süreçte çalışır. `SLOW_CORES=1` onu hibrit bir Intel işlemcinin E
çekirdeklerinde çalıştırır, `HEAP_MB` / `RAM_MB` / `CORES` gerisini değiştirir. KVM ve bir ekran gerektirir; çökmeler
`adb logcat -b crash -d` ile ve bir sonraki açılışta uygulamanın kendi raporunda görünür.

**Intel macOS uygulamasını Mac olmadan test etmek.** `packaging/macos-vm-qemu.sh`, macOS Ventura'yı OpenCore ile
QEMU/KVM'de çalıştırır (sabitlenmiş [OSX-KVM](https://github.com/kholia/OSX-KVM) kurulumu): Ventura'nın kurtarma
görüntüsünü Apple'dan indirir, diski oluşturur ve kurulum programını başlatır (sonrasında `--no-installer`, sanal
makineyi kaldırmak için `--delete`; indirilenler siz o klasörü silene kadar `~/.cache/cosmistream-macos-vm` içinde
kalır). VT-x destekli bir Intel işlemci, `ignore_msrs=1` ile KVM (betik komutu yazdırır) ve bir pencere için QEMU'nun
GTK ya da SDL arka ucu (Arch'ta `qemu-ui-gtk`; biri yoksa ekran `localhost:5900` adresinde VNC üzerindedir) gerektirir.
`packaging/macos-vm.sh` aynısını VirtualBox'ta yapar, ancak Ventura'nın kurtarma ortamı VirtualBox'ın klavyesini her
ana makinede görmez. Apple'ın lisansı macOS sanal makinelerine yalnızca Apple donanımında izin verir. Durum: şimdiye
kadar denenen tek PC'de Ventura'nın kurulumu tamamlanamadı (çekirdek paniği); betikler, işi daha ileri götürmek
isteyenler için duruyor.

## Proje yapısı ve diğer belgeler

| Yol | Ne olduğu |
| --- | --- |
| `core/` | Kotlin Multiplatform ortak mantığı: sağlayıcılar, meta veriler, atlama / Sıradaki, oynatma modelleri, güncelleyici |
| `desktop/` | GNU/Linux, Windows, macOS, BSD'ler ve GNU/Hurd için masaüstü uygulaması (Java Swing, JSON IPC üzerinden gömülü ya da yerel pencereli mpv, libtorrent4j) |
| `tv-app/` | Samsung Tizen / LG webOS TV web uygulaması |
| `android-app/` | Android ve Android TV uygulaması |
| `notifier/` | İsteğe bağlı, kendi barındırdığınız UnifiedPush bildiricisi |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), taşınabilir BSD / GNU/Hurd ve Libre tar arşivleri, libtorrent yerel kütüphaneleri, AppStream meta verileri, sürüm betikleri |
| `guix.scm` | GNU Guix paketleri: CosmiStream Libre (kaynaktan derlenir, GNU/Linux-libre) ve web uygulaması (GNU/Hurd) |
| `fastlane/` | F-Droid / mağaza meta verileri ve değişiklik günlükleri |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): mimariye genel bakış
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): Stremio eklenti protokolü, Trakt, Jellyfin, Kodi ve torrent sınırları
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): oynatma hattı, atlanacak bölümler, Sıradaki ve HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): planlar

## Lisans

CosmiStream özgür yazılımdır: onu Özgür Yazılım Vakfı (Free Software Foundation) tarafından yayımlanan
[GNU Genel Kamu Lisansı](LICENSE)'nın 3. sürümü ya da (tercihinize bağlı olarak) daha sonraki herhangi bir sürümü
koşulları altında yeniden dağıtabilir ve/veya değiştirebilirsiniz.

Her pakette başka neler var: [üçüncü taraf bildirimleri](THIRD-PARTY-NOTICES.md) (İngilizce).
