<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (ciemne)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (jasne)" width="180" />
</p>

# CosmiStream

[![Pobierz z Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Pobierz z repozytorium F-Droid Barışa](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · **Polski** · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream to wolne (GPLv3+), stawiające prywatność na pierwszym miejscu centrum multimedialne dla **GNU/Linux**, **Androida**
i **Android TV**, z eksperymentalnymi wersjami dla **Windows**, **macOS**, systemów **BSD** (FreeBSD, OpenBSD, NetBSD,
DragonFly BSD), **GNU/Hurd** oraz **telewizorów Smart TV Samsung (Tizen) / LG (webOS)**.
Łączy w jednym odtwarzaczu strumienie z dodatków, torrenty, Twój własny serwer Jellyfin / Emby / Silo, pliki lokalne,
telewizję na żywo i oficjalne treści z YouTube — z Traktem, wolnymi (FOSS) i chmurowymi trackerami oglądania,
kalendarzem premier, interfejsem TV „10-foot” zarówno na Android TV, jak i na PC, oraz Wspólnym oglądaniem, bez reklam,
analityki, kont i usług Google.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **Recenzje ludzi są mile widziane.** Jeśli czytasz kod, testujesz wydanie albo sprawdzasz bezpieczeństwo, otwórz zgłoszenie lub pull request na [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream): każde znalezisko pomaga.
>
> **Informacja o użyciu AI.** Jestem studentem astrofizyki bez wcześniejszego doświadczenia w tworzeniu aplikacji typu centrum multimedialne,
> dlatego CosmiStream powstał przy znacznym wsparciu AI, pod moim kierunkiem, z moim testowaniem, przeglądem
> i kolejnymi iteracjami.
>
> W trosce o przejrzystość projekty programistyczne tworzone z pomocą AI hostuję na CodeFloe, w stosownych przypadkach
> z kopią na GitHubie, a nie na Codebergu. Konto na Codebergu zachowuję dla badań i oprogramowania, które powstało bez
> pomocy AI lub tylko z niewielkim jej udziałem.
>
> CosmiStream pozostaje wolnym oprogramowaniem: jego kod źródłowy jest publiczny, korzystanie ze wsparcia AI jest
> otwarcie ujawnione, a przegląd i wkład społeczności są mile widziane.

## Zrzuty ekranu

### Telewizor i telefon

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Ekran główny na Android TV i na telefonie" />
      <h3>Główna</h3>
      Billboard z popularnymi tytułami, Top 10 dzisiaj i rzędy z Cinemeta, Twoich dodatków, Jellyfin i Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="Strona serialu na Android TV i na telefonie" />
      <h3>Strony tytułów</h3>
      Oceny, obsada, sezony i wszystkie strumienie z Twoich dodatków, torrentów, wtyczek i Jellyfin na jednej liście.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="Obsada i zwiastuny filmu na Android TV" />
      <h3>Obsada, odcinki i zwiastuny</h3>
      Sezony i odcinki z grafikami, obsada oraz zwiastuny odtwarzane w aplikacji.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Kreskówki na Android TV i Odkrywaj na telefonie" />
      <h3>Odkrywaj, filmy dokumentalne i kreskówki</h3>
      Przeglądanie według typu i gatunku, a do tego darmowe filmy dokumentalne, kreskówki i teatr z ich własnych stron.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Lista kanałów TV na żywo na Android TV" />
      <h3>TV na żywo</h3>
      Darmowe kanały według kraju i kategorii, Pluto TV, Twoje własne playlisty M3U, portale Xtream Codes i Stalker,
      z przewodnikami telewizyjnymi i catch-upem.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Ustawienia wyglądu napisów z podglądem na żywo na Android TV" />
      <h3>Napisy</h3>
      Napisy online w Twoich językach oraz ich rozmiar, kolor i tło z podglądem na żywo.
    </td>
  </tr>
</table>

### Na komputerze

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="Ekran główny aplikacji desktopowej na GNU/Linux" />
      <h3>Główna</h3>
      Ta sama biblioteka na GNU/Linux, Windows, macOS i systemach BSD, w oknie z własnym paskiem tytułu CosmiStream.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="Strona serialu z sezonami i odcinkami w aplikacji desktopowej" />
      <h3>Strony tytułów</h3>
      Sezony, odcinki, oceny i wszystkie źródła, z zapamiętanym miejscem, od którego można wznowić.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="Odtwarzacz desktopowy z elementami sterowania" />
      <h3>Odtwarzacz</h3>
      mpv wewnątrz okna (natywnie na Waylandzie), z napisami, strumieniami, przesyłaniem i Wspólnym oglądaniem.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Kanały TV na żywo z przewodnikiem po programach w aplikacji desktopowej" />
      <h3>TV na żywo</h3>
      Kanały według kraju i kategorii z informacją, co leci teraz i co dalej, a także Xtream Codes, portale Stalker,
      Twoje własne playlisty, catch-up i nagrywanie.
    </td>
  </tr>
</table>

### Ustawienia

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Ustawienia interfejsu" />
      <b>Interfejs</b><br />Powiększenie, rozmiar tekstu, język, tryb TV, pasek tytułu i układ nawigacji.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Ustawienia wyglądu napisów z podglądem na żywo" />
      <b>Audio i napisy</b><br />Języki, napisy online i ich wygląd z podglądem na żywo.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Ustawienia odtwarzacza" />
      <b>Odtwarzacz</b><br />Silnik odtwarzacza, Dolby Vision, dekodowanie sprzętowe, dźwięk przestrzenny i pomijanie fragmentów.
    </td>
  </tr>
</table>

## Spis treści

- [Zrzuty ekranu](#zrzuty-ekranu)
- [Najważniejsze funkcje](#najważniejsze-funkcje)
- [Lista zmian](#lista-zmian)
- [Instalacja](#instalacja)
- [Pierwsze kroki](#pierwsze-kroki)
- [Przewodnik po aplikacji desktopowej](#przewodnik-po-aplikacji-desktopowej)
  - [Główna, Odkrywaj, Biblioteka i Kalendarz](#główna-odkrywaj-biblioteka-i-kalendarz)
  - [Franczyzy](#franczyzy)
  - [Strony tytułów i strumienie](#strony-tytułów-i-strumienie)
  - [Odtwarzacz](#odtwarzacz)
  - [TV na żywo i IPTV](#tv-na-żywo-i-iptv)
  - [YouTube](#youtube)
  - [Wspólne oglądanie](#wspólne-oglądanie)
  - [Pobrane i pliki lokalne](#pobrane-i-pliki-lokalne)
  - [Dodatki, Sklep i Źródła web](#dodatki-sklep-i-źródła-web)
  - [Jellyfin, Emby i Silo](#jellyfin-emby-i-silo)
  - [Trakt i trackery oglądania](#trakt-i-trackery-oglądania)
  - [Przegląd ustawień](#przegląd-ustawień)
- [Android i Android TV](#android-i-android-tv)
  - [CosmiStream TV (aplikacja na Android TV)](#cosmistream-tv-aplikacja-na-android-tv)
- [Pliki i prywatność](#pliki-i-prywatność)
- [Bezpieczeństwo](#bezpieczeństwo)
- [Budowanie ze źródeł](#budowanie-ze-źródeł)
- [Własny serwer powiadomień](#własny-serwer-powiadomień-nowe-odcinki-i-premiery)
- [Automatyczne kompilacje i wydania](#automatyczne-kompilacje-i-wydania)
- [Stan testów](#stan-testów)
- [Struktura projektu i dalsza dokumentacja](#struktura-projektu-i-dalsza-dokumentacja)
- [Informacja o użyciu AI](#ai-disclosure)
- [Licencja](#licencja)

## Najważniejsze funkcje

- **Jedna biblioteka na wszystko:** dodatki zgodne ze Stremio, **repozytoria i wtyczki CloudStream `.cs3`**
  (działające natywnie na Androidzie, a na GNU/Linux przez mostek dex2jar, z bezpośrednimi strumieniami w Źródłach),
  archiwa ZIP dodatków i repozytoriów Kodi (z wbudowaną przeglądarką Kodi i środowiskiem Pythona na komputerze),
  torrenty odtwarzane w trakcie pobierania, Jellyfin (filmy, seriale, muzyka, zdjęcia, książki), pliki lokalne,
  pobrane pliki, TV na żywo / IPTV, Pluto TV oraz oficjalne pełne odcinki ze zweryfikowanych kanałów YouTube.
- **Franczyzy:** Star Trek, Star Wars, MCU, DC, MonsterVerse, Śródziemie, Doctor Who i inne, każda ze swoimi
  serialami, filmami, filmami dokumentalnymi, **materiałami dodatkowymi** i **produkcjami fanów** (Axanar,
  Roddenberry Archive i inne filmy fanowskie odtwarzane prosto z miejsc, w których publikują je ich twórcy),
  na podstawie Wikidata, ręcznie sprawdzanych list i YouTube.
- **Prawdziwy odtwarzacz ze skalowaniem na GPU:** mpv osadzony w oknie na X11/XWayland lub działający natywnie na
  Waylandzie ze skalowaniem ułamkowym, VRR i Wayland HDR (VLC jako rozwiązanie zapasowe albo dowolny wybrany
  odtwarzacz zewnętrzny), z wyborem ścieżek, napisami online dopasowanymi do odtwarzanego wydania (i przesuwanymi
  nad elementy sterowania, gdy są widoczne), pomijaniem czołówki / streszczenia / napisów końcowych, Następnym
  odcinkiem, SponsorBlock, obsługą HDR, stanem peerów torrenta, **18 presetami skalowania i wyostrzania GLSL**
  (NVIDIA NIS, neuronowe skalowanie ArtCNN, styl Sony Reality Creation XR, AMD CAS, Anime4K v4, FSRCNNX) zarówno na
  komputerze, jak i na Androidzie, oraz opcjonalnym hookiem filtrów **VapourSynth / NVIDIA RTX VSR (`.vpy`)** na
  GNU/Linux.
- **Synchronizacja i trackery:** wspólna strona **Ustawienia → Trackery** łącząca Trakt (scrobblowanie, pełna
  historia oglądania bezpośrednio w Bibliotece, dwukierunkowa lista do obejrzenia i Następne) z wolnymi trackerami
  hostowanymi samodzielnie (**MediaTracker**, **Ryot**, **Yamtrack**, **Watcharr**, własne webhooki Jellyfin/JSON)
  i trackerami chmurowymi (**Letterboxd**, **Simkl**, **MDBList**), postęp na listach anime **AniList / MyAnimeList**;
  znaczniki obejrzenia przy każdym tytule i Kalendarz premier obserwowanych seriali.
- **Kinowy interfejs TV „10-foot” (Android TV, Samsung / LG i PC):** kinowy układ z lewym paskiem ikon na Android TV
  i górnym paskiem na Samsung / LG (**Główna**, **Odkrywaj**, **Filmy dokumentalne**, **Teatr**, **Kreskówki**,
  **Franczyzy** na Android TV, **TV na żywo**, **Biblioteka**, **Ustawienia**), cienka obwódka fokusu w kolorze
  akcentu motywu, przy której zaznaczony plakat wyskakuje jak karty launchera Android TV, pełnoekranowy baner
  z podglądem zaznaczonego tytułu na żywo, numerowany rząd Top 10 dzisiaj, czyste dwuwierszowe podpisy kart,
  animowane buforowanie torrentów, **kanały ekranu głównego Android TV i synchronizacja Odtwórz następne** (kanał
  TV na żywo z Twoimi kanałami oznaczonymi gwiazdką, który odtwarza transmisję na żywo po zaznaczeniu), płynna
  nawigacja pilotem / klawiaturą na PC oraz natychmiastowe przełączanie trybu TV na komputerze (`Ctrl+Shift+T`).
- **Wspólne oglądanie:** zsynchronizowane odtwarzanie ze znajomymi przez protokół Syncplay (komputer, Android, TV).
- **Sklep z dodatkami i katalogi na stronie głównej:** przeglądanie i instalowanie ponad 700 dodatków społeczności
  z serwisu stremio-addons.net, oficjalnej kolekcji Stremio i oficjalnego repozytorium Kodi (a także przesyłanie archiwów
  `.zip` dodatków i repozytoriów Kodi oraz natywne linki `stremio://`); zainstalowane dodatki z katalogami
  automatycznie pojawiają się jako rzędy na stronie Główna.
- **Na Twoją modłę:** automatyczne wykrywanie języka urządzenia spośród **14 języków** (z ręcznym wyborem
  w Ustawienia → Interfejs), lokalne profile z wbudowanymi obrazkami profilowymi lub Twoim własnym zdjęciem, do
  wyboru rysowane tła ekranu „Wybierz profil” (astro i kino, sci-fi, komiks) zabarwione zgodnie z motywem,
  10 motywów oraz własne motywy JSON, systemowe okna wyboru plików na komputerze (oraz własny selektor dopasowany do motywu w trybie TV i na
  urządzeniach z Androidem / Android TV bez systemowego selektora plików), powiększenie
  interfejsu i rozmiar tekstu, kopia zapasowa i przywracanie.
- **Jak u siebie na pulpicie:** pasek tytułu rysowany w motywie aplikacji (w stylu Breeze: ikona aplikacji, ∨ ∧
  i okrągły przycisk zamykania, zaokrąglone rogi; okna dialogowe mają wyśrodkowany tytuł) na Windows, a opcjonalnie
  także na GNU/Linux, BSD i GNU/Hurd; na macOS pasek tytułu w motywie z natywnymi „światłami drogowymi”. Menu
  (**Plik**, **Przejdź**, **Widok**, **Pomoc**) w globalnym menu pulpitu: w panelu Plasmy na X11 i Waylandzie,
  w panelach w stylu Unity oraz na pasku menu macOS.
- **Prywatny i zabezpieczony:** bez reklam, bez analityki, bez telemetrii, bez konta. Wszystko jest przechowywane na
  Twoim urządzeniu. Na komputerach (GNU/Linux, Windows, macOS) dodatki CloudStream i Kodi działają w piaskownicy bez dostępu do Twojego katalogu
  domowego, a aktualizacje aplikacji desktopowej są instalowane tylko wtedy, gdy ich podpis wydania przejdzie
  weryfikację (zob. [Bezpieczeństwo](#bezpieczeństwo)).

## Lista zmian

Najnowsze wersje; [wszystkie wydania](https://codefloe.com/BarisBayraktar/CosmiStream/releases) mają pełne opisy.
Aplikacje na komputer, Androida i Android TV przed instalacją aktualizacji pokazują **Co nowego** z opisami
wszystkich wersji od twojej (najwyżej 10 ostatnich).

**0.7.10**

- Odświeżony obraz w obrazie (PiP) na PC, Androidzie i YouTube (±10 s, przyciąganie do rogów, zmiana kanałów i właściwe proporcje)
- Tła aplikacji PC (Ustawienia → Motywy): Gwiaździsta noc, Kosmiczna mgławica, Zorza polarna, Konstelacje, Kinowy blask i własny obraz
- Prawdziwe logo dodatków i przeprojektowane okno dodawania dodatku z podglądem na żywo
- Zwiastuny po najechaniu teraz z dźwiękiem, wskaźnikiem ładowania oraz na kartach „Oglądaj dalej”
- Przełącznik „Otrzymuj powiadomienia o nowych odcinkach” na stronach seriali we wszystkich 13 językach
- Naprawiono drgania Kalendarza i przeprojektowano menu eksportu do Kalendarza Google / `.ics`

**0.7.9**

- Kalendarz jest teraz także na telefonach i telewizorach: odcinki obserwowanych seriali, miesiąc po miesiącu
- Dodaj wszystkie nadchodzące odcinki albo tylko jeden do własnego kalendarza; telewizor pokazuje kod QR dla
  telefonu
- Przetłumaczono setki tekstów, które były jeszcze po angielsku, i naprawiono wiele drobnych błędów
- Wyszukiwanie w Ustawieniach znajduje też opcje na poszczególnych stronach
- Android TV: na końcu odcinka następny można uruchomić pilotem, a brak napisów nie wyświetla już komunikatu na
  obrazie
- Samsung, LG: Następne: kolejny odcinek zaczyna się sam albo najpierw pyta (Ustawienia → Odtwarzanie)

**0.7.8**

- Strony tytułów pokazują, gdzie je obejrzeć, z logo serwisów; spektakle prowadzą do National Theatre at Home, Marquee
  TV lub Globe Player, a strona Teatr wymienia serwisy teatralne
- Każdy profil ma własny motyw i kolor akcentu
- Seriale nakręcone w twoim języku mają własny tytuł („Çırak”), a brakujące opisy odcinków są uzupełniane, w miarę
  możliwości w twoim języku
- Logowanie do Trakt na TV lub innym urządzeniu: zeskanuj kod QR i zatwierdź w telefonie, nic nie trzeba wpisywać
- Źródła, które nie mają danego tytułu, nie zgłaszają już nieudanego wyszukiwania
- Pola wyszukiwania i menu list są przetłumaczone; na Android TV pasek boczny nie ucina już nazw
- Wymuszony tryb ciemny telefonu nie przyciemnia już przycisków ani nie dodaje poświaty za tytułami
- Samsung, LG: „Gdzie obejrzeć”, motyw dla każdego profilu oraz tytuły i opisy odcinków w twoim języku są także tutaj;
  zmiana nazwy używanego profilu nie przełącza już na inny

**0.7.7**

- Tytuły na plakatach, stronie głównej, stronach tytułów i w odtwarzaczu są w języku metadanych (jeśli istnieje
  tłumaczenie)
- Odcinki bez własnej nazwy są opisane w języku aplikacji
- Daty mają format zgodny z językiem aplikacji

**0.7.6**

- Android, Android TV: Instalowanie i usuwanie wtyczki nie powoduje już przeskakiwania listy, a strony zachowują
  pozycję przy odświeżaniu
- Pulpit: Zużywa mniej pamięci, a świeżo zainstalowane wtyczki CloudStream są gotowe w mniej niż połowę
  dotychczasowego czasu
- Pulpit: Płynniejsze przewijanie na stronie głównej, w Odkrywaj i w TV na żywo
- TV na żywo: następny program nie jest już tym, który właśnie trwa
- Oznaczenia „W kinach” i „W teatrze” na plakatach
- Od następnej aktualizacji Co nowego jest wyświetlane w języku aplikacji

**0.7.5**

- **Mniejsze aplikacje na Androida**: aplikacja na telefon jest mniejsza o około 37 MB, a na Android TV o około 15
  MB.
- **Wznawianie z ekranu głównego**: po ukończonym odcinku następny startuje z tego samego źródła.
- **Zewnętrzny odtwarzacz**: osobny przycisk w odtwarzaczu na komputerze i Androidzie. Na telefonach odtwarzacz ma
  mniej przycisków i panel z kartami; synchronizacja, obraz i HDR są pod Więcej.
- **Oznaczenie HDR**: odtwarzacz pokazuje HDR10, HDR10+, HLG lub Dolby Vision.
- Repozytoria CloudStream społeczności w Marketplace; listy źródeł nie tracą już pozycji po ponownym otwarciu
  tytułu.
- Nowe okna aktualizacji, nowości i komunikatów oraz wiele tłumaczeń.

**0.7.4**

- **Dodatki z dala od twoich danych**: na Androidzie wtyczki CloudStream działają w odizolowanym procesie, podobnie
  jak dodatki Kodi tam, gdzie urządzenie to obsługuje. Windows i macOS także uruchamiają teraz dodatki w
  piaskownicy, a na GNU/Linux nie działają już bez niej.
- **Wznawianie z tego samego źródła**: Odtwórz, Kontynuuj oglądanie i następny odcinek uruchamiają ostatnio używane
  źródło na komputerze, Androidzie i Android TV.
- **Dźwięk przestrzenny**: dźwięk konwertowany dla telewizorów Samsung / LG zachowuje 5.1, a na komputerze i
  Androidzie jest nowe ustawienie przesyłania dźwięku bez dekodowania.
- Katalog dodatków znajduje się w sekcji Dodatki na komputerze i Androidzie, teraz z wtyczkami CloudStream.
- Android / Android TV: rzędy ekranu głównego można ukrywać i przestawiać, a Wstecz wraca w to samo miejsce.
  Aplikacja TV jest o około 40 MB mniejsza i pokazuje katalogi dodatków.
- Komputer: systemowe okna wyboru plików, wiersz HDR w panelu strumienia odtwarzacza i instalator `.exe` dla
  Windows.
- Synchronizacja z Trakt nie może już usuwać pozycji z Biblioteki, a nagrania są odporne na przerwy w sieci.
- Najstarszą obsługiwaną wersją jest teraz Android 8.0.

**0.7.3**

- Tryb TV na komputerze działa jak aplikacja Android TV: zaznaczona karta wysuwa się zamiast dostawać białą ramkę,
  jej rząd przesuwa się pod nią, strona podąża za zaznaczonym rzędem, a baner płynnie przechodzi do zaznaczonego
  tytułu.
- Nowe pakiety dla GNU/Linux na ARM64 i Windows 11 na ARM (Windows na ARM nie odtwarza torrentów).
- **Co nowego** w oknie aktualizacji: nowość na Androidzie i Android TV, na komputerze nie jest już pomijane, a na
  telewizorach Samsung / LG w Ustawienia → O programie.
- **Telewizory Samsung / LG i komputer komunikują się w sposób zaszyfrowany**: PIN służy raz do sparowania i nigdy
  nie jest wysyłany. Zaktualizuj CosmiStream na obu urządzeniach, a potem sparuj je ponownie.
- **Zapisane logowania i klucze dodatków są zaszyfrowane**: przez systemowy pęk kluczy na komputerze i Android
  Keystore na telefonach i Android TV. Kopie zapasowe mogą mieć hasło.
- Android: zaplanowane nagrania startują przy zamkniętej aplikacji i po ponownym uruchomieniu, a przerwane są
  kontynuowane.
- Android: aktualizacje sprawdzają podpis wydania na każdej wersji Androida, a aplikacja na telefon nie prosi już o
  dostęp do wszystkich plików.
- Android / Android TV: ekran główny otwiera się od razu z ostatnimi listami, a plakaty są przechowywane na
  urządzeniu zamiast pobierać się przy każdym starcie i przewijaniu.
- Wiele poprawek bezpieczeństwa i stabilności we wszystkich aplikacjach.

**0.7.2**

- Komputer: wideo znów wyświetla się w odtwarzaczu w natywnym trybie Wayland w KDE Plasma.
- Komputer: menedżery zadań pokazują proces jako CosmiStream zamiast java.

**0.7.1**

- Franczyzy: Star Trek, Star Wars, MCU, DC, Śródziemie, Doctor Who i inne, każda z serialami, filmami, dokumentami,
  produkcjami fanów i materiałami dodatkowymi.
- Materiały dodatkowe na stronie każdego tytułu: zza kulis, usunięte sceny i wpadki.
- Napisy przesuwają się nad przyciski odtwarzacza, pasują do odtwarzanego pliku i pamiętają swoje opóźnienie.
- Więcej źródeł wideo: Internet Archive, PeerTube, BitChute i Odysee.

**0.7.0**

- Telewizja na żywo: Xtream Codes, portale Stalker / Ministra, archiwum audycji i nagrywanie (komputer, telefony i
  tablety).
- AniList i MyAnimeList; więcej niż jeden serwer Jellyfin / Emby / Silo; aplikacje w 14 językach.
- Android TV: pływająca nawigacja, profile renderowania oraz poprawki zacięć i zużycia pamięci na wolnych
  przystawkach.
- Komputer: własny pasek tytułu CosmiStream i menu globalne; strumieniowanie torrentów na Macach z procesorem
  Intel.

## Instalacja

- **Repozytorium F-Droid Barışa (F-Droid / Droid-ify / Neo Store):** [strona konfiguracji i kod QR](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - Adres URL repozytorium: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Zawiera zarówno **CosmiStream** (`app.cosmistream.android`, telefony i tablety), jak i **CosmiStream TV**
    (`app.cosmistream.android.tv`, [aplikację na Android TV](#cosmistream-tv-aplikacja-na-android-tv)).
  - Odcisk SHA-256 repozytorium: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** stuknij powyższą plakietkę *Pobierz z Obtainium*, aby śledzić wydania na CodeFloe bezpośrednio. Dla
  aplikacji TV użyj
  [CosmiStream TV w Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (urządzenia 64-bitowe; na 32-bitowym urządzeniu zmień filtr APK na `-armv7`).
- **Pobieranie bezpośrednie:** każde [wydanie na CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (z kopią na [GitHubie](https://github.com/BarisBayraktar/CosmiStream/releases)) zawiera:
  - pliki APK dla Androida dla każdego ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) oraz uniwersalny APK,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` i `…-x86.apk`,
    czyli [CosmiStream TV](#cosmistream-tv-aplikacja-na-android-tv) dla Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` dla GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, pakiet Flatpak,
  - `CosmiStream-<version>-linux-arm64.tar.gz` dla GNU/Linux na ARM64 (z dołączoną Javą),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (instalator) i `…-windows-x86_64.zip` (wersja przenośna) dla Windows 10/11,
  - `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` dla Windows 11 na ARM (bez strumieniowania torrentów),
  - `CosmiStream-<version>-macos-arm64.dmg` dla macOS na Apple Silicon i `…-macos-x86_64.dmg` dla Maców z procesorem
    Intel (macOS 11 lub nowszy),
  - `CosmiStream-<version>-unix-portable.tar.gz` dla FreeBSD, OpenBSD, NetBSD, DragonFly BSD i GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, czyli [wolną edycję FSDG](#cosmistream-libre-fsdg) dla
    GNU/Linux-libre i GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) i `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, opcjonalny [własny serwer powiadomień](#własny-serwer-powiadomień-nowe-odcinki-i-premiery).

### Wymagania dla GNU/Linux

- **Java 17 lub nowsza** dla AppImage (Flatpak zawiera własne środowisko uruchomieniowe).
- **mpv** do odtwarzania (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC** działa jako
  automatyczne rozwiązanie zapasowe lub jako wybrany odtwarzacz.
- **bubblewrap** (`bwrap`; AppImage potrzebuje go dla dodatków CloudStream i Kodi, które działają tylko w piaskownicy).
  Większość dystrybucji dostarcza go już razem z Flatpakiem; wersja Flatpak używa zamiast tego własnej podpiaskownicy.
  Jeśli go brakuje albo nie może utworzyć piaskownicy (Ubuntu ogranicza przez AppArmor nieuprzywilejowane przestrzenie
  nazw użytkowników), dodatki nie działają, a aplikacja mówi dlaczego.
- **Python 3** (`/usr/bin/python3`) dla dodatków Kodi na komputerze.
- Działa zarówno na **X11**, jak i na **Waylandzie** (natywny Wayland i XWayland):
  - **Wewnątrz CosmiStream (X11 / XWayland):** osadza mpv bezpośrednio w oknie CosmiStream.
  - **Natywne okno Wayland (Ustawienia → Odtwarzacz → Okno wideo lub automatycznie na czystym Waylandzie bez XWayland):**
    uruchamia mpv natywnie na Waylandzie z `--wayland-app-id`, skalowaniem ułamkowym, VRR, Wayland HDR
    (`--target-colorspace-hint=yes`) oraz pełnym zdalnym sterowaniem z CosmiStream i synchronizacją pełnego ekranu
    przez JSON IPC. Na **KDE Plasma**, **Hyprland** i **Sway** (oraz innych kompozytorach z IPC Swaya) odtwarza
    *wewnątrz odtwarzacza*: Wayland nie pozwala umieścić okna jednej aplikacji wewnątrz okna innej, więc kompozytor
    kładzie bezramkowe okno mpv nad obszarem wideo odtwarzacza (KWin za pomocą małego skryptu KWin, pozostałe przez
    `hyprctl` / `swaymsg`) i utrzymuje je tam, gdy okno jest przesuwane, zmienia rozmiar lub przechodzi na pełny
    ekran, a elementy sterowania CosmiStream są na wierzchu. Kliknięcia, kółko myszy i klawisze odtwarzacza nad
    obrazem trafiają do CosmiStream. GNOME nie daje możliwości umieszczania okna innej aplikacji (wymagałoby to
    rozszerzenia powłoki), więc tam i w innych środowiskach mpv zachowuje własne okno.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (eksperymentalnie)

Instalator i przenośne archiwum zip zawierają własne środowisko Java, **mpv** i **yt-dlp**; nic więcej nie jest
potrzebne. Użyj pliku `.msi`, aby zainstalować CosmiStream (pozycja w menu Start, aktualizacje przez instalator), albo
rozpakuj `.zip` w dowolnym miejscu i uruchom `CosmiStream.exe` (aktualizacje zastępują rozpakowany folder). mpv
odtwarza wewnątrz okna CosmiStream. **ffmpeg** nie jest dołączony: bez niego pobieranie z YouTube używa formatów
jednoplikowych (nie wpływa to na odtwarzanie); umieść `ffmpeg.exe` w `PATH`, aby uzyskać najlepszą jakość.
Ustawienia → YouTube → *Zainstaluj własną kopię* pobiera `yt-dlp.exe`, jeśli chcesz nowszej wersji yt-dlp niż
dołączona. Ustawienia są przechowywane w `%APPDATA%\CosmiStream`, a pamięć podręczna w `%LOCALAPPDATA%\cosmistream`.
Silnik VLC nie jest dostępny na Windows (zdalne sterowanie VLC nie ma tam lokalnego gniazda), więc zawsze używany
jest mpv. Dodatki działają w Windows
AppContainer (zob. [Bezpieczeństwo](#bezpieczeństwo)).

Odinstalowanie (`.msi` / `.exe`) usuwa obsługę odnośników, którą CosmiStream zarejestrował dla użytkownika. Przed
usunięciem rozpakowanego folderu przenośnego uruchom `CosmiStream.exe --unregister-links`. Ręcznie: skasuj w
`HKCU\Software\Classes` te z kluczy `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo`, które nadal wskazują na `CosmiStream.exe`.

### macOS (eksperymentalnie)

Są dwa pliki `.dmg`: `…-macos-arm64.dmg` dla Apple Silicon i `…-macos-x86_64.dmg` dla Maców z procesorem Intel, oba dla
macOS 11 lub nowszego, oba z dołączoną Javą i yt-dlp oraz z odtwarzaniem torrentów (oryginalny libtorrent4j dostarcza
bibliotekę tylko dla Apple Silicon; wersja dla Intela jest budowana z tych samych źródeł w CI). Zainstaluj mpv przez
Homebrew (`brew install mpv`) lub MacPorts. mpv odtwarza we własnym oknie, a elementy sterowania CosmiStream działają
jak pilot. Przeciągnij CosmiStream do *Aplikacji*. Aplikacja jest podpisana ad hoc, bez notaryzacji: za pierwszym
razem kliknij ją prawym przyciskiem w Finderze i wybierz *Otwórz*. Menu CosmiStream znajdują się na pasku menu
u góry ekranu. Aktualizacje pobierają `.dmg` dla procesora Twojego Maca. Ustawienia są przechowywane
w `~/Library/Application Support/CosmiStream`.

### BSD i GNU/Hurd (eksperymentalnie)

`CosmiStream-<version>-unix-portable.tar.gz` działa na systemowej Javie 17+ i mpv:

| System | Instalacja wymagań |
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

Rozpakowany folder aktualizuje się sam (pozostaw go zapisywalnym dla Twojego użytkownika; instalacja ogólnosystemowa
z `PREFIX=/usr/local` jest zamiast tego aktualizowana przez uruchomienie `install.sh` z nowego archiwum jako root;
aplikacja podaje wtedy link do wydania).

Są to pulpity X11, więc mpv odtwarza wewnątrz okna CosmiStream, tak jak na GNU/Linux. Odtwarzanie torrentów na
FreeBSD używa własnej kompilacji libtorrent przygotowanej przez CosmiStream (`.github/workflows/natives.yml`);
oryginalny libtorrent4j nie ma kompilacji dla tego systemu ani dla OpenBSD, NetBSD czy DragonFly BSD, gdzie działa
wszystko oprócz źródeł torrentowych.

**GNU/Hurd** nie ma jeszcze portu OpenJDK (ostatnim był eksperymentalny OpenJDK 7 dla 32-bitowego Hurda), więc
aplikacja desktopowa nie może tam działać. Zamiast tego `./bin/cosmistream` otwiera **aplikację webową CosmiStream**
(aplikację TV, która działa również w przeglądarkach na komputerze) w Firefoksie (`apt install firefox-esr`).
Samodzielnie przegląda katalogi i odtwarza strumienie z dodatków oraz strumienie bezpośrednie; w przypadku torrentów
i wtyczek CloudStream / Kodi uruchom CosmiStream na innym komputerze, włącz tam **Ustawienia → Strumieniowanie →
Aplikacja TV** i wpisz jego adres oraz PIN w **Ustawienia → CosmiStream w Twojej sieci** w aplikacji webowej. Każdy
system może otworzyć aplikację webową poleceniem `./bin/cosmistream --web`. Kompilacja libtorrent dla Hurda
(`natives.yml`, z `packaging/natives/hurd-libtorrent-routes.patch`) jest gotowa na moment, gdy pojawi się Java.

### CosmiStream Libre (FSDG)

CosmiStream jest wszędzie wolnym oprogramowaniem (GPL-3.0-or-later). **CosmiStream Libre** dodatkowo przestrzega
[wytycznych GNU dotyczących wolnych dystrybucji systemów](https://www.gnu.org/distros/free-system-distribution-guidelines.html)
(Free System Distribution Guidelines), przeznaczonych dla dystrybucji popieranych przez FSF na **GNU/Linux-libre**
(GNU Guix, Trisquel, Parabola, PureOS…) i na **GNU/Hurd**: nigdy nie oferuje, nie poleca ani nie instaluje
niewolnego oprogramowania. W porównaniu ze zwykłą wersją pomija:

- repozytoria wtyczek CloudStream oraz repozytoria / archiwa zip dodatków Kodi (kod firm trzecich o nieznanej lub
  niewolnej licencji),
- UMedia (nie jest wolnym oprogramowaniem) i preset NVIDIA RTX VSR (wymaga niewolnego sterownika NVIDIA); hook
  VapourSynth pozostaje,
- Chrome, Edge i Vivaldi przy weryfikacji Cloudflare (tylko Chromium / ungoogled-chromium),
- samoaktualizację i pobieranie pliku binarnego yt-dlp: Twoja dystrybucja buduje i aktualizuje wszystko ze źródeł.

Usługi sieciowe (dodatki Stremio, Trakt i inne trackery, Jellyfin, OpenSubtitles) nie są oprogramowaniem działającym
na Twoim komputerze i pozostają dostępne. Odtwarzanie torrentów korzysta z libtorrent4j (MIT) i libtorrent (BSD-3),
obu wolnych.

**GNU Guix** buduje całość ze źródeł, łącznie z libtorrent i libtorrent4j, przy użyciu [`guix.scm`](guix.scm):

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Na GNU/Hurd, gdzie Guix nie ma OpenJDK, `cosmistream-libre-web` (również w `guix.scm`) instaluje aplikację webową
z programem uruchamiającym `cosmistream-web` dla GNU IceCat lub Firefoksa.

W innych wolnych dystrybucjach używaj `CosmiStream-Libre-<version>-portable.tar.gz` tak jak opisanego wyżej archiwum
przenośnego (Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Każda wersja uruchamia się jako Libre z
`-Dcosmistream.libre=true` lub `COSMISTREAM_LIBRE=1`. Na Guix dodatki działają w piaskownicy bubblewrap z dostępem
tylko do odczytu do `/gnu/store`.

### Telewizory Smart TV: Samsung Tizen i LG webOS (eksperymentalnie)

`tv-app/` to osobna aplikacja webowa dla telewizorów, które nie mogą uruchamiać aplikacji na Androida, z tymi samymi
sekcjami na górnym pasku co aplikacja na Android TV: **Główna**, **Szukaj**, **Filmy dokumentalne**, **Bajki**,
**Teatr**, **TV na żywo** (darmowe kanały według kraju z iptv-org), **Biblioteka** (Kontynuuj oglądanie oraz tytuły
zapisane przez *Dodaj do Biblioteki*) i **Ustawienia** (strony Interfejs, Motywy, Odtwarzanie, Strumieniowanie,
Dodatki i O programie). Profile używają tych samych wbudowanych obrazków co pozostałe aplikacje. Samodzielnie
przegląda katalogi, dodatki Stremio, strumienie bezpośrednie / debrid oraz TV na żywo. Aby odtwarzać także torrenty,
źródła CloudStream i Kodi, **Teatr** oraz darmowe strony z filmami dokumentalnymi i kreskówkami, połącz ją
z CosmiStream na komputerze w tej samej sieci, tak jak aplikacje TV Stremio korzystają z serwera strumieniowania:

1. Na komputerze włącz **Ustawienia → Strumieniowanie → Aplikacja TV (Samsung / LG)**. Wyświetli adres do wpisania
   (na przykład `192.168.1.20:11475`) i 6-cyfrowy PIN parowania, każdy z przyciskiem *Kopiuj*.
2. Na telewizorze otwórz **Ustawienia → Strumieniowanie** i wpisz ten adres oraz PIN.

Telewizor zapamiętuje oba i łączy się ponownie po uruchomieniu. Komputer wtedy:

- odtwarza źródło torrentowe lub z wtyczki i strumieniuje je do telewizora; podczas uruchamiania torrenta odtwarzacz
  pokazuje postęp (*Pobieranie informacji o torrencie od 12 peerów…*);
- gdy wymaga tego dźwięk pliku (format, którego telewizor nie zdekoduje, np. DTS lub TrueHD, albo Twój język dźwięku
  nie jest pierwszą ścieżką), odtwarza inną ścieżkę lub konwertuje ją za pomocą FFmpeg (dźwięk przestrzenny zostaje
  5.1), a obraz przepuszcza bez zmian; dotyczy to torrentów i bezpośrednich linków do wideo, a strumienie z listą
  odtwarzania (HLS / DASH) są przekazywane bez zmian;
- wyszukuje produkcje z Teatru oraz darmowe strony z filmami dokumentalnymi (ihavenotv) i kreskówkami
  (SuperCartoons), których przeglądarka telewizora nie potrafi sama odczytać, i przekazuje telewizorowi strumień,
  który może odtworzyć;
- przekazuje kanały na żywo blokujące przeglądarki, gdy aplikacja działa w przeglądarce bez wbudowanej obsługi HLS
  (testowanie na PC).

**Obraz i HDR:** filmy są odtwarzane we własnym odtwarzaczu telewizora, więc jego procesor obrazu (procesory Neural
Quantum / Crystal Samsunga, seria α LG) zajmuje się skalowaniem, ruchem, liczbą klatek i HDR, a HDR10 / HLG / Dolby
Vision są wyświetlane w HDR. Strumień HLS z wersjami HDR i SDR odtwarza wersję HDR na telewizorze z HDR, a w przeciwnym
razie wersję SDR. Źródła mają plakietki HDR / HDR10+ / DV. Telewizory Samsung nie potrafią wyświetlać Dolby Vision,
więc korzystają tam z HDR10: pliki Dolby Vision z warstwą bazową HDR10 (profile 7 / 8, „DV HDR10”) są odtwarzane jako
HDR10 i tak oznaczane, strumienie HLS wybierają wariant HDR10, a wybranie źródła wyłącznie Dolby Vision (profil 5,
który nie zawiera obrazu HDR10 i byłby odtwarzany w fioletowo-zielonych barwach) odtwarza zamiast niego najlepszą
kopię HDR10 danego tytułu; takie źródła są wyświetlane na końcu listy.
**Ustawienia → Obraz** pokazuje, co zgłasza telewizor.

**Instalacja i aktualizacja:**

- **Samsung:** w [TizenBrew](https://github.com/reisxd/TizenBrew) dodaj moduł npm **`cosmistream-tv`**. Aktualizuje się
  sam: TizenBrew wczytuje najnowsze wydanie przy każdym uruchomieniu CosmiStream.
- **LG (z rootem, Homebrew Channel):** w *Settings → Extra repositories* dodaj
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json`, a następnie zainstaluj
  CosmiStream z listy aplikacji. Nowe wydania pojawiają się tam jako aktualizacje.
- **Ręcznie wgrywane** pliki `.wgt` / `.ipk` (Tizen CLI, tryb dewelopera webOS) nie aktualizują się same; aplikacja
  wyświetla powiadomienie, gdy pojawi się nowa wersja.

Instrukcje krok po kroku znajdziesz w [`tv-app/README.md`](tv-app/README.md).

### Aktualizacje

Aplikacja desktopowa przy uruchomieniu sprawdza dostępność aktualizacji na CodeFloe (Ustawienia → O programie)
i instaluje je przyciskiem **Zainstaluj i uruchom ponownie**:

| Wersja | Sposób aktualizacji |
| --- | --- |
| AppImage | zastępowany w miejscu |
| Flatpak | pobiera i instaluje nowy pakiet |
| Windows `.msi` | uruchamia nowy instalator po zamknięciu CosmiStream, a następnie ponownie uruchamia aplikację |
| Windows `.zip` | zastępuje rozpakowany folder po zamknięciu CosmiStream, a następnie ponownie uruchamia aplikację |
| macOS `.dmg` | zastępuje `CosmiStream.app` po jej zamknięciu, a następnie ponownie ją otwiera |
| Archiwum przenośne (BSD, GNU/Hurd, GNU/Linux) | zastępuje rozpakowany folder po zamknięciu CosmiStream |
| Edycja Libre, pakiety dystrybucji, Guix | bez samoaktualizacji: aktualizuj menedżerem pakietów |

Kopie dla Windows i macOS **starsze niż 0.6.5** nie potrafią jeszcze same się aktualizować: zainstaluj raz ręcznie
wersję 0.6.5. Aktualizacja jest instalowana dopiero po pomyślnej weryfikacji podpisu Ed25519 pliku `SHA256SUMS` oraz
sumy SHA-256 pobranego pliku. Aktualizacje na Androida (telefon i CosmiStream TV) pochodzą z repozytorium F-Droid,
Obtainium lub wbudowanego aktualizatora, który wybiera APK odpowiedni dla aplikacji i procesora, na którym działa;
aktualizacje telewizorów Samsung / LG opisano
[powyżej](#telewizory-smart-tv-samsung-tizen-i-lg-webos-eksperymentalnie).

## Pierwsze kroki

1. **Wybierz lub utwórz profil.** Każdy profil ma własną bibliotekę, historię oglądania, punkty wznowienia i ustawienia.
2. **Dodaj źródła** w sekcji **Dodatki**: zainstaluj dodatki ze strumieniami z **Ustawienia → Sklep**, wklej adres URL
   manifestu dodatku przyciskiem **Dodaj dodatek** lub połącz serwer Jellyfin. CosmiStream nie dostarcza żadnych
   własnych źródeł strumieni.
3. **Przeglądaj** strony Główna i Odkrywaj, otwórz tytuł, wybierz strumień i odtwórz.
4. Opcjonalnie otwórz **Ustawienia → Trackery**, aby zalogować się do **Trakt** lub połączyć wolne trackery hostowane
   samodzielnie (MediaTracker, Ryot, Yamtrack, Watcharr, webhooki), Letterboxd, Simkl lub MDBList.

## Przewodnik po aplikacji desktopowej

### Główna, Odkrywaj, Biblioteka i Kalendarz

- **Główna:** karuzela z banerem, *Kontynuuj oglądanie*, *Następne* z Trakt, rzędy Jellyfin (*Kontynuuj oglądanie*,
  *Następne*, *Najnowsze w …*), Twoje *Pliki lokalne*, **rzędy katalogów z zainstalowanych dodatków Stremio** oraz
  popularne katalogi. *Przestań oglądać* (× po najechaniu lub prawy przycisk myszy) usuwa tytuł z Kontynuuj oglądanie /
  Następne. Przełącz na **interfejs TV (10-foot)** z górnego paska, w Ustawienia → Interfejs lub skrótem
  **Ctrl+Shift+T**, aby uzyskać osobny kinowy układ w stylu Netflixa/Prime z rozwijanym lewym paskiem ikon,
  numerowanym rzędem Top 10 dzisiaj i podglądem na żywo w banerze po najechaniu/zaznaczeniu.
- **Odkrywaj:** filtrowanie według Wszystko / Filmy / Seriale i gatunku, sortowanie według Ostatnie / Tytuł / Ocena /
  Rok oraz ukrywanie obejrzanych tytułów. Pojawiają się tu także wyniki wyszukiwania z Jellyfin.
- **Biblioteka:** Twoje zapisane tytuły **oraz** pełna historia oglądania z Trakt, alternatywnych trackerów i lokalnego
  odtwarzania (przechowywana osobno od listy do obejrzenia, aby dwukierunkowa synchronizacja listy nigdy nie wrzucała
  do niej historii). Zawiera listę rozwijaną **Typ** (Wszystko, Filmy, Seriale, Pobrano) i filtr stanu:
  - **Wszystko:** zapisane tytuły z Biblioteki oraz cała zsynchronizowana historia oglądania,
  - **Historia:** każdy obejrzany film i serial z Trakt, połączonych trackerów i historii lokalnej, od ostatnio
    obejrzanych,
  - **Obejrzane:** oznaczone jako obejrzane albo seriale, których wszystkie odcinki obejrzano,
  - **Nieobejrzane:** nieobejrzane tytuły z zapisanej Biblioteki,
  - **Nowości:** seriale z nieobejrzanym odcinkiem z ostatnich 30 dni oraz nieobejrzane filmy z tego lub
    poprzedniego roku.
- **Kalendarz:** miesięczna siatka z plakatami premier w dniach emisji i odcinkami wybranego dnia po prawej stronie.
  Obejmuje seriale z Twojej Biblioteki, tytuły z Kontynuuj oglądanie oraz każdy serial, z którego obejrzałeś choć
  jeden odcinek (na przykład według historii Trakt).

### Franczyzy

**Franczyzy** na pasku bocznym wyświetlają kartę dla każdej franczyzy (jej logo i grafikę, z liczbą seriali
i filmów). Strona franczyzy zawiera jej opis, link do wiki fanów (Memory Alpha, Wookieepedia, …) oraz rzędy
**Seriale**, **Filmy**, **Filmy dokumentalne**, **Produkcje fanów** i **Materiały dodatkowe**, każdy z przyciskiem
*Zobacz wszystko*; Wstecz z poziomu tytułu wraca do strony franczyzy lub siatki, z której przyszedłeś. Tytuły pochodzą
z Wikidata oraz ręcznie sprawdzanych list (filmy fanowskie, filmy dokumentalne, filmy MonsterVerse, które Wikidata
przypisuje do ich serii, miniserial i webisody Battlestar Galactica). Produkcje bez strony w IMDb dostają własne rzędy
i są odtwarzane z miejsc, w których publikują je ich twórcy: **Axanar** (Internet Archive), **Roddenberry Archive**
oraz *Inside the Roddenberry Archive* (YouTube).

### Strony tytułów i strumienie

Strona tytułu pokazuje logo, rok, czas trwania, kategorię wiekową, ocenę IMDb, gatunki, opis i obsadę, a w przypadku
seriali także sezony i odcinki (ze znacznikami obejrzenia i postępu). Panel strumieni zawiera to, co dla danego tytułu
lub odcinka zwracają Twoje dodatki, torrenty i Jellyfin; naciśnij **D** na zaznaczonym strumieniu (lub przycisk
pobierania), aby go pobrać. Strumienie tytułu są przechowywane przez pół godziny, także na dysku, a wyniki wtyczek
CloudStream przez 15 minut, więc ponowne otwarcie tytułu (lub powrót z odtwarzacza) pokazuje je od razu, zamiast
ponownie odpytywać wszystkie źródła.
Pozycje dodatków, które są listami tytułów (np. *Books* lub *Comics* z Based On), otwierają się jako siatka plakatów
tych tytułów, z których każdy otwiera własną stronę.
Jeśli przesłałeś archiwa ZIP dodatków lub repozytoriów Kodi, pojawiają się one na górze panelu Źródła w sekcji
**Dodatki Kodi** i otwierają się bezpośrednio w CosmiStream (przeglądanie repozytoriów, instalowanie wtyczek i zależności
Pythona, poruszanie się po folderach i odtwarzanie rozwiązanych strumieni bezpośrednio we wbudowanym odtwarzaczu mpv
CosmiStream).
**Oznacz jako obejrzane**, menu ⋯ i prawy przycisk myszy dają dostęp do oznaczania jako obejrzane / nieobejrzane,
biblioteki i nadpisywania metadanych poszczególnych tytułów.

Pod zwiastunami sekcja **Materiały dodatkowe** zbiera w jednym rzędzie materiały zza kulis, usunięte sceny i wpadki
z planu danego tytułu: z TMDB, z wyszukiwania w YouTube, pliki dodatków zwracane przez Twoje dodatki ze strumieniami
oraz, przy włączonym wyszukiwaniu w indeksach torrentów, wydania z dodatkami z tych indeksów (na początku rzędu, na tle
grafiki tytułu). Dopasowanie jest ścisłe: nazwa tytułu musi występować w nazwie filmu samodzielnie („Star Trek: The
Next Generation” to nie „Star Trek”), materiały do filmu muszą podawać jego rok, a pętle muzyczne, reklamy, listy
ciekawostek, clickbait, komiksy i wydania poniżej 10 MB są pomijane. Źródła z serwisów wideo podlegają tej samej
staranności: gdy inne filmy mają ten sam tytuł (*Macbeth*, *Diuna*), przesłany film musi podawać rok, aby się liczył.

### Odtwarzacz

mpv osadza się w oknie CosmiStream na X11/XWayland lub działa jako natywne okno Wayland (ze skalowaniem ułamkowym,
VRR i Wayland HDR) — w obu trybach CosmiStream steruje odtwarzaniem przez JSON IPC. Pływające elementy sterowania
pokazują tytuł u góry, a na dolnym pasku pasek przewijania, przyciski odtwarzania, prędkość, głośność, **Strumień**
(szczegóły strumienia i peery torrenta), **Wspólne oglądanie**, **Kanały** (TV na żywo), napisy / ścieżki dźwiękowe,
zrzut ekranu i pełny ekran. Elementy sterowania chowają się po trzech sekundach bez ruchu myszy i wracają, gdy ją
poruszysz. Domyślnie są to pełne karty. **Ustawienia → Odtwarzacz → Styl sterowania → Półprzezroczysty** sprawia, że
stają się przezierne: na Windows i macOS każda karta jest rysowana jako przezroczysta; na GNU/Linux i systemach BSD
(X11 i Wayland) wyglądają jak matowe szkło, podobnie jak panel KDE Plasma — całe okno sterowania jest lekko
przezroczyste, a to, co znajduje się za kartami, rozmywa KWin (inne kompozytory bez rozmycia). Okno przezroczyste na
poziomie pikseli, jak na Windows, nie jest wyświetlane przez KWin nad obrazem wideo, dlatego Linux robi to inaczej.

| Klawisz | Działanie | Klawisz | Działanie |
| --- | --- | --- | --- |
| Space / K | Odtwórz / wstrzymaj | F | Pełny ekran |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Głośność | M | Wycisz |
| C / A | Przełącz napisy / dźwięk | Z / X | Opóźnienie napisów −/+ 0,1 s |
| [ / ] | Wolniej / szybciej | S | Zrzut ekranu |
| I | Pomiń czołówkę | T | Panel ścieżek |
| PgUp / PgDn | Następny / poprzedni rozdział (TV na żywo: kanał) | N / P | Następny / poprzedni kanał |
| G | Przewodnik po kanałach (TV na żywo) | L | Przejdź do transmisji na żywo (timeshift) |
| Esc, Backspace, Alt+← | Wstecz | | |

- **Ścieżki:** napisy (łącznie z Wył.), ścieżki dźwiękowe i wideo z językiem, kodekiem, liczbą kanałów
  i rozdzielczością; opóźnienie napisów i dźwięku; prędkość.
- **Napisy online:** z OpenSubtitles v3 i zainstalowanych dodatków z napisami, w preferowanych językach
  (Ustawienia → Napisy), wczytywane automatycznie, gdy strumień nie ma napisów w Twoim języku. Wyszukiwarka dostaje
  informację, który plik jest odtwarzany (nazwę i rozmiar pliku z torrenta lub nazwę pliku z adresu URL strumienia),
  a napisy przygotowane dla tego wydania (jego źródła, rozdzielczości, kodeka i grupy) są na pierwszym miejscu; pobrany
  plik jest dopasowywany także po skrócie (hash). Własna ścieżka napisów pliku w preferowanym języku jest wybierana
  automatycznie.
- **Napisy nad elementami sterowania:** gdy elementy sterowania odtwarzacza zasłaniają dół obrazu, napisy przesuwają
  się nad nie, a gdy sterowanie się chowa — wracają na dół (komputer i Android z mpv lub ExoPlayer oraz aplikacja TV).
- **Opóźnienie napisów** (Z / X) jest zapamiętywane dla każdego tytułu i pliku i ustawiane ponownie przy następnym
  odtwarzaniu.
- **Pomijanie czołówki / streszczenia / napisów końcowych:** znaczniki czasu od społeczności z IntroDB, AniSkip (anime)
  i TheIntroDB, z rozdziałami osadzonymi w pliku jako rozwiązaniem zapasowym; dla każdego typu fragmentu można wybrać
  pytanie, automatyczne pomijanie lub wyłączenie (Ustawienia → Odtwarzacz).
- **Następny odcinek:** karta z odliczaniem do następnego odcinka z przyciskami *Odtwórz teraz* / *Anuluj*.
- **Torrenty:** animowana nakładka buforowania w stylu Stremio (koncentryczne pulsujące pierścienie, orbitalny łuk
  postępu, „oddychający” tytuł i bieżące peery / seedy / prędkość / %) oraz bieżący stan peerów w odtwarzaczu
  (sygnał, peery / seedy, rój, prędkość ↓ / ↑, postęp, dostępność).
- **HDR i skalowanie na GPU:** natywne przekazywanie HDR10 / HLG / Dolby Vision, HDR10 jako rozwiązanie zapasowe lub
  mapowanie tonów do SDR (Ustawienia → Odtwarzacz → Zasady negocjacji HDR), a także włączane jednym kliknięciem
  **shadery skalowania GLSL** (NVIDIA NIS, ArtCNN HQ / Denoise+Sharpen / Fast, Sony Reality Creation Balanced /
  Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX) oraz opcjonalny hook **własnego VapourSynth / NVIDIA RTX VSR (`.vpy`)** na
  GNU/Linux.
- **Dostrajanie strumieniowania i torrentów:** Ustawienia → Strumieniowanie konfiguruje budżet pamięci podręcznej na
  dysku i bufora odczytu z wyprzedzeniem mpv, profil peerów libtorrent (`Default`, `Soft`, `Fast`, `Ultra Fast`,
  `Custom`), przekierowanie portów routera i profil dekodowania / transkodowania oraz pokazuje stan Online/Offline
  serwerów strumieniowania Stremio.
- **Który odtwarzacz:** Ustawienia → Odtwarzacz → *Odtwarzacz wideo* pozwala wybrać **Wbudowany (mpv)** (domyślny,
  z VLC jako rozwiązaniem zapasowym), **Wbudowany (VLC)** lub **Zewnętrzny odtwarzacz** (mpv,
  [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna albo własne polecenie z `{url}` i `{title}`). Wbudowane
  odtwarzacze zachowują elementy sterowania, scrobblowanie do Trakt, wznawianie i Następny odcinek; zewnętrzne
  odtwarzacze dostają tylko strumień (mpv otrzymuje również tytuł, pozycję wznowienia, napisy, Twój wygląd i języki
  napisów oraz nagłówki uwierzytelniania; VLC — Twoje języki napisów). We Flatpaku zewnętrzny odtwarzacz działa
  w systemie gospodarza.

### TV na żywo i IPTV

**TV na żywo** zawiera darmowe kanały według sekcji **Kraje** i **Kategorie** (listy z iptv-org), Twoje **Ulubione**,
**Pluto TV** oraz **Moja playlista** dla adresów URL Twoich własnych playlist M3U / M3U8, **przesłanych lokalnych
plików `.m3u` / `.m3u8`** (*Prześlij M3U*) i EPG w formacie XMLTV (zwykłego lub spakowanego gzipem, przetwarzanego
strumieniowo w trakcie wczytywania, więc działają nawet duże, wielodniowe przewodniki o rozmiarze kilkuset MB).
*Dodaj URL strumienia* odtwarza dowolny strumień na żywo. Kanały z blokadą regionalną i nadające tylko w części doby
można ukryć. W odtwarzaczu strumienie na żywo obsługują timeshift (*GO LIVE* / **L**), przełączanie kanałów (**N / P**,
**PgUp / PgDn**) oraz przewodnik po kanałach (**G**). CosmiStream nie dołącza list kanałów ani danych logowania
dostawców.

- **Xtream Codes:** zaloguj się, podając serwer, nazwę użytkownika i hasło od dostawcy. Kanały na żywo i własny
  przewodnik telewizyjny dostawcy są wczytywane z jego API.
- **Portale Stalker / Ministra** (middleware dla dekoderów MAG): zaloguj się, podając adres portalu i adres MAC
  zarejestrowany przez dostawcę. Kanały mają swoje gatunki, identyfikatory przewodnika i logo.
- **Catch-up:** gdy dostawca przechowuje archiwum, harmonogram kanału zawiera programy, które już zostały wyemitowane,
  z przyciskiem **Oglądaj**, a program nadawany teraz — z przyciskiem **Od początku**. Działa to dla playlist M3U
  z atrybutami `catchup` / `catchup-source` / `catchup-days` (tryby default, append, shift i Flussonic) oraz dla
  kanałów Xtream Codes archiwizowanych przez dostawcę.
- **Nagrywanie** (komputer oraz telefony / tablety z Androidem):
  - **Nagraj** w desktopowym odtwarzaczu na żywo i w harmonogramie każdego kanału (**Nagraj…** na telefonach)
    oferuje: program nadawany teraz (do jego końca), następny program, 30 minut, 1 lub 2 godziny, do zatrzymania
    (maksymalnie 6 godzin) albo **Zaplanuj…** z własnym czasem rozpoczęcia i długością. Zaplanowane nagrania
    rozpoczynają się i kończą same, dopóki aplikacja działa.
  - **Zapisz** pobiera program catch-up z archiwum.
  - **Nagrania** (w nagłówku TV na żywo na komputerze, kafelek wśród źródeł na telefonach) wyświetlają trwające,
    zaplanowane i zapisane nagrania, także z wcześniejszych sesji, z opcjami Zatrzymaj, Odtwórz i (na komputerze)
    Usuń. Podczas nagrywania przycisk na komputerze pokazuje czerwony licznik **● REC**.
  - Zwykłe strumienie są kopiowane tak, jak przychodzą; HLS jest śledzony od najlepszej jakości, z odszyfrowaniem
    AES-128.
  - Pliki trafiają do `Videos/CosmiStream/Recordings` na komputerze i do `Movies/CosmiStream` na Androidzie 10+.
  - Aplikacja na Android TV nie ma nagrywania: podczas testów na urządzeniu klasy H618 powodowało ono przycinanie
    przewijania. Na TV pozostaje oglądanie catch-up.

### YouTube

Strona YouTube w stylu LibreTube bez konta Google: **Subskrypcje** (publiczny kanał RSS każdego kanału,
przechowywany lokalnie), **Popularne**, **Do obejrzenia później**, **Historia** i **Kanały**, gdzie można
zaimportować subskrypcje z NewPipe, LibreTube lub Google Takeout. Filmy są odtwarzane we wbudowanym odtwarzaczu
przez yt-dlp, z pomijaniem fragmentów SponsorBlock, licznikami Return YouTube Dislike i preferowaną jakością
(Ustawienia → YouTube).

### Wspólne oglądanie

Oglądaj filmy, seriale i TV na żywo synchronicznie ze znajomymi na GNU/Linux, Androidzie i Android TV przez protokół
**Syncplay**. Na stronie **Wspólne oglądanie** ustaw serwer (publiczny `syncplay.pl:8999` lub własny), nazwę pokoju
(*Losowo* tworzy nową, *Kopiuj* ją udostępnia), wyświetlaną nazwę i opcjonalne hasło albo dołącz z przycisku
*Wspólne oglądanie* w odtwarzaczu. *Autodołączanie przy odtwarzaniu* łączy z pokojem za każdym razem, gdy
uruchamiasz film. Połączenie jest przełączane na TLS, gdy serwer to obsługuje (`syncplay.pl` obsługuje), a opcja
**Ukryj, co oglądam** wysyła ogólny tytuł zamiast prawdziwego. Udostępniana jest tylko nazwa pliku, nigdy pełny adres
URL ani ścieżka.

### Pobrane i pliki lokalne

- **Pobrane:** bezpośrednie strumienie HTTP(S) i torrenty ze stron tytułów oraz filmy / odcinki z Jellyfin. Strona
  Pobrane pokazuje postęp, rozmiar, prędkość, szacowany czas i peery, z opcjami Wstrzymaj / Wznów, Anuluj, Usuń plik,
  Otwórz folder, Odtwórz oraz *Odtwarzaj podczas pobierania* dla torrentów. Pobierania HTTP działają po dwa naraz,
  są wznawiane po ponownym uruchomieniu, a wolne miejsce jest sprawdzane przed ich rozpoczęciem. *Seeduj po pobraniu*
  (Ustawienia → Pobrane, domyślnie wyłączone) udostępnia ukończone torrenty do zamknięcia CosmiStream. Pliki trafiają
  do `$XDG_VIDEOS_DIR/CosmiStream` (lub `~/Videos/CosmiStream`).
- **Pliki lokalne:** odtwarzaj MKV / MP4 / WebM / AVI / MOV / TS / FLAC i inne przez *Otwórz plik…* (**Ctrl+O**),
  przeciągnij i upuść (folder jest odtwarzany jako playlista), wklejenie ścieżki lub adresu `file://` w polu
  *Szukaj lub wklej link* albo `cosmistream /path/movie.mkv`. Napisy obok filmu o tej samej nazwie bazowej są wczytywane
  automatycznie. Rząd *Pliki lokalne* na stronie Główna przechowuje 12 ostatnich plików wraz z pozycjami wznowienia.

### Dodatki, Sklep i Źródła web

- **Dodatki** zawierają zainstalowane dodatki Stremio, przesłane dodatki Kodi w ZIP (włącz / wyłącz / **Zainstaluj
  w Kodi** do `~/.kodi/addons/` / usuń) oraz wbudowane integracje. **Dodaj dodatek** instaluje dowolny dodatek zgodny
  ze Stremio z adresu URL jego manifestu, a **Prześlij ZIP Kodi** importuje lokalne pliki `.zip` dodatków lub
  repozytoriów Kodi. CosmiStream obsługuje też natywne linki `stremio://` (z rejestracją domyślnej obsługi jednym
  kliknięciem w Ustawienia → Źródła i dodatki na GNU/Linux), dzięki czemu przyciski *Install* na stronach dodatków
  otwierają się prosto w CosmiStream. Katalogi do przeglądania z włączonych dodatków Stremio automatycznie pojawiają
  się jako rzędy na stronie Główna.
- **Ustawienia → Sklep** przegląda dodatki społeczności z serwisu [stremio-addons.net](https://stremio-addons.net/),
  oficjalnej kolekcji Stremio, **oficjalnego repozytorium Omega Kodi** oraz wszelkich **przesłanych archiwów ZIP
  repozytoriów Kodi**: wyszukiwanie, filtr typu (Wszystko, Kodi, Strumienie, Katalogi, Napisy, Filmy, Seriale, TV,
  Anime), widok siatki lub listy, **Prześlij ZIP Kodi**, **Zainstaluj / Odinstaluj**, **Konfiguruj** (Stremio) oraz
  **Otwórz w Kodi.tv / Pobierz ZIP** (Kodi). Katalog jest przechowywany w pamięci podręcznej przez 12 godzin
  (*Odśwież* wczytuje go ponownie).
- **Źródła web** (Dodatki → Źródła web) to konfigurowalna przez użytkownika lista stron z darmowymi multimediami:
  wbudowane pozycje dla [IHavenoTV](https://ihavenotv.com/) (filmy dokumentalne), [Famelack](https://famelack.com/)
  (TV na żywo, radio, kamery internetowe), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/)
  i [supercartoons.net](https://supercartoons.net/), a także Twoje własne źródła HTTPS (*Dodaj źródło web*).
- Opcjonalne wyszukiwanie w publicznych indeksach torrentów (Bitsearch, BT4G; Ustawienia → Strumieniowanie, komputer)
  jest odizolowane we własnym dostawcy; jego błędy nigdy nie wpływają na inne odtwarzanie. Wyniki pojawiają się jako
  osobne źródła w wyborze źródeł.

### Jellyfin, Emby i Silo

Ta sama integracja działa z serwerami **Jellyfin**, **Emby** i **Silo** (korzystają z API Jellyfin; typ serwera jest
wykrywany na podstawie `/System/Info/Public`, a ścieżka bazowa `/emby` w Emby jest obsługiwana). Zaloguj się
w **Ustawienia → Integracje → Serwer Jellyfin / Emby / Silo** na komputerze lub w **Ustawienia → Jellyfin / Emby /
Silo** na Androidzie (działają adresy w sieci lokalnej, takie jak `192.168.1.10:8096`; wklejony adres `/web/…` jest
przycinany). Strona Główna pokazuje rzędy *Kontynuuj oglądanie*, *Następne* i *Najnowsze* z serwera; Biblioteka
wyświetla jego biblioteki.
Odtwarzanie korzysta z odtwarzania bezpośredniego (nagłówki uwierzytelniania trafiają do mpv przez IPC, nigdy przez
jego wiersz poleceń), w razie potrzeby przechodzi na transkodowanie HLS przez serwer i oferuje menu Jakość (Oryginalna,
20 … 1 Mb/s), które zachowuje pozycję i wybór ścieżek, a także napisy zewnętrzne, wznawianie, raportowanie postępu
i Następny odcinek. Muzyka jest odtwarzana jako kolejka audio, zdjęcia otwierają się w pełnoekranowej przeglądarce,
a książki są pobierane i otwierane w domyślnej aplikacji. Przechowywany jest tylko token dostępu
(`jellyfin.properties`, tryb 600); Twoje hasło nigdy nie jest zapisywane.

### Trakt i trackery oglądania

Wszystkie trackery oglądania znajdują się razem w **Ustawienia → Trackery**, ze wspólnym przeglądem
**Synchronizuj wszystko teraz**. Zsynchronizowana historia trafia bezpośrednio do Biblioteki, a odtwarzanie jest
scrobblowane do każdego połączonego trackera:

- **Trakt:** logowanie otwiera trakt.tv w przeglądarce (PKCE, bez potrzeby sekretu; na Android TV logowanie kodem
  QR / kodem); zatwierdź tam CosmiStream i wróć. Każdą część można włączyć lub wyłączyć: **Scrobblowanie**
  (odtwarzanie / wstrzymanie / zatrzymanie dla strumieni z dodatków, pobranych plików i Jellyfin), **Historia
  obejrzanych** (dwukierunkowo, ze wszystkimi obejrzanymi tytułami widocznymi w Bibliotece), **Lista do obejrzenia
  i Biblioteka** (dwukierunkowo) oraz **Następne na stronie głównej**. Możesz też zarejestrować własną aplikację API
  Trakt. CosmiStream korzysta z Trakt, ale nie jest przez Trakt popierany ani certyfikowany.
- **Wolne trackery hostowane samodzielnie:** **MediaTracker** (MIT — pełna historia, wysyłanie listy do obejrzenia
  i obejrzanych), **Ryot** (GPL-3.0 — scrobblowanie przez webhook ujścia Jellyfin + opcjonalne pobieranie historii
  przez GraphQL), **Yamtrack** (AGPL-3.0 — scrobblowanie przez webhook Jellyfin), **Watcharr** (MIT — uwierzytelnianie
  JWT + pobieranie obejrzanych/zaplanowanych) oraz **Własny webhook scrobblowania** (Jellyfin Webhook lub JSON
  CosmiStream dla Home Assistant, n8n lub dowolnego odbiornika hostowanego samodzielnie).
- **Trackery chmurowe:** **Letterboxd** (synchronizacja publicznego dziennika RSS według nazwy użytkownika + import CSV
  dla `watched.csv`, `diary.csv` i `watchlist.csv` na komputerze), **Simkl** (PIN OAuth / token, historia filmów,
  seriali i anime, lista do obejrzenia i scrobblowanie) oraz **MDBList** (osobisty klucz API, synchronizacja historii
  obejrzanych i listy do obejrzenia).
- **Anime: AniList i MyAnimeList:** zaloguj się w **Ustawienia → Trackery → Anime**. Przeglądarka wraca do
  CosmiStream lub wklejasz adres, który wyświetli. Gdy obejrzysz 80 % odcinka lub filmu anime, jego postęp na Twojej
  liście rośnie (nigdy nie maleje), a ostatni odcinek oznacza tytuł jako ukończony. CosmiStream znajduje właściwą
  pozycję, wyszukując identyfikator IMDb tytułu w otwartym mapowaniu [ARM](https://arm.haglund.dev). Tytuły, które nie
  są anime, nie mają tam pozycji, więc nic nie jest dla nich wysyłane.

Dane logowania są przechowywane prywatnie (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`,
tryb 600 na komputerze; wyłączone z kopii zapasowych Androida).

### Przegląd ustawień

Ustawienia mają nagłówek profilu, pole **Szukaj w ustawieniach** (Enter otwiera pierwsze dopasowanie) i następujące
sekcje:

| Grupa | Sekcja | Zawartość |
| --- | --- | --- |
| Preferencje | **Interfejs** | Język aplikacji (wykrywany automatycznie z urządzenia spośród 14 języków), tryb interfejsu (Komputer / TV 10-foot), powiększenie interfejsu, rozmiar tekstu, układ nawigacji (pasek boczny / górny pasek), pasek tytułu CosmiStream (GNU/Linux, BSD, GNU/Hurd; po ponownym uruchomieniu), prywatność |
| | **Odtwarzacz** | Wybór odtwarzacza wideo i okna (osadzony X11/XWayland, natywny Wayland HDR/VRR lub osobne okno), przełączniki odtwarzania (dźwięk przestrzenny, dekodowanie sprzętowe, pauza po zminimalizowaniu), opcje aplikacji desktopowej, pomijanie fragmentów (czołówka/streszczenie/napisy końcowe), odliczanie do następnego, zasady HDR, styl sterowania, shadery skalowania GLSL i VapourSynth (`.vpy`) |
| | **Strumieniowanie** | Rozmiar pamięci podręcznej, profil peerów libtorrent (Default / Soft / Fast / Ultra Fast / Custom), przekierowanie portów routera, profil transkodowania i sprawdzanie stanu serwerów strumieniowania Stremio |
| | **Napisy** | Preferowane języki, automatyczne wczytywanie, źródła napisów |
| | **Metadane** | Źródła (Cinemeta; TMDB z kluczem), język (domyślnie język urządzenia), klucze API |
| | **Synchronizacja i oceny** | Źródła ocen (MDBList, oceny odcinków), skrót do Trackerów |
| Integracje | **Źródła i dodatki** | Przegląd połączonych dostawców, rejestracja domyślnej obsługi `stremio://`, menedżer dodatków |
| | **Jellyfin** · **Trackery** · **YouTube** | Logowanie i opcje dla Jellyfin, Trakt + wolnych/chmurowych trackerów oraz YouTube |
| To urządzenie | **Pobrane** | Folder pobierania, seedowanie, historia plików lokalnych |
| | **O programie** | Wersja, sprawdzanie aktualizacji, automatyczna kopia zapasowa, eksport / przywracanie, kod źródłowy i opinie |
| Konto | **Zarządzaj profilami** | Kafelki profili (przełączanie / edycja), dodawanie profilu, nazwa i obrazek, wybór profilu |
| CosmiStream | **Motywy** | 10 wbudowanych motywów, własne motywy, import / eksport JSON |
| | **Sklep** | Katalog dodatków społeczności |

**Powiększenie interfejsu i rozmiar tekstu.** Java na X11 potrafi skalować całe okna tylko o liczby całkowite, więc
CosmiStream skaluje się sam. **Powiększenie interfejsu** (80–200 %) skaluje tekst, ikony i odstępy; **Auto** podąża za
skalą pulpitu (na przykład KDE Plasma przy 150 % daje 135 %) lub rozdzielczością ekranu. **Rozmiar tekstu**
(100–175 %) dodatkowo powiększa tekst ponad powiększenie. Oba ustawienia działają po ponownym uruchomieniu.

**Profile i obrazki.** Każdy profil może używać wbudowanego obrazka, Twojego własnego zdjęcia (kwadratowy kadr) lub
swojego inicjału na kolorowym tle. Profile istnieją tylko na tym urządzeniu.

**Motywy.** Event Horizon (domyślny), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian i Cosmic Light, a także Twoje własne motywy (tworzenie, import lub
eksport palet JSON).

**Metadane.** Tytuły, opisy i grafiki pochodzą z Cinemeta (z plakatami i tłami z metahub). Z kluczem TMDB, TMDB dodaje
pełną obsadę ze zdjęciami, zwiastuny i biografie w Twoim języku metadanych; MDBList (z kluczem) i Rotten Tomatoes
dodają oceny IMDb / RT / Metacritic.

**Kopia zapasowa, przywracanie i selektor plików.** Ustawienia → O programie eksportuje profile, bibliotekę, stan
obejrzenia, motywy, dodatki i ustawienia do przenośnego pliku JSON, przywraca kopie zapasowe wykonane na komputerze lub
Androidzie i przechowuje do pięciu automatycznych lokalnych migawek (codziennie, co tydzień lub przy każdym
uruchomieniu). Od wersji 0.3.7 kopie zapasowe zawierają także Twoje **repozytoria i wtyczki CloudStream** oraz
**dodatki Kodi** (archiwa ZIP do 16 MB są osadzane; większe, zainstalowane z repozytoriów, są pobierane ponownie).
Ponieważ dodatki uruchamiają kod, przywracanie wyświetla każdą wtyczkę i dodatek wraz z hostem, z którego są pobierane,
i instaluje tylko te, które pozostawisz zaznaczone; ustawienia uruchamiające polecenia lub skrypty (własne polecenie
odtwarzacza, skrypt VapourSynth) nigdy nie są przywracane. Kopie zapasowe zawierają adresy URL Twoich dodatków (które
często zawierają klucze debrid) i dane logowania IPTV, więc trzymaj je w tajemnicy. Okna otwierania / zapisywania /
przesyłania plików na komputerze to okna systemowe (portal XDG w Linuksie, BSD i we Flatpaku; natywne w Windows i macOS);
w trybie TV i bez portalu używany jest selektor CosmiStream dopasowany do motywu (pasek boczny Miejsca, filtrowanie na
żywo, przeciąganie i upuszczanie); na Androidzie CosmiStream używa
systemowego selektora plików, gdy jest dostępny, i automatycznie przechodzi na własny wbudowany selektor (z Miejscami,
pamięcią USB/SD i dostępem do MediaStore) na urządzeniach Android TV i minimalistycznych urządzeniach, które nie mają
lokalnego selektora.

## Android i Android TV

Wymaga **Androida 8.0 (API 26) lub nowszego** (używa osadzonego libmpv z automatycznym przejściem na libVLC).
Ustawienia → Odtwarzanie → *Silnik odtwarzacza*
może też przekazywać każdy film do [Just Player](https://github.com/moneytoo/Player), który jest dobrym wyborem dla
Dolby Vision na zgodnych urządzeniach (pliki w profilu 7 są odtwarzane jako profil 8.1 bez warstwy rozszerzającej;
wyniki zależą od sprzętu urządzenia). CosmiStream przekazuje tytuł, pozycję startową i strumień (przez lokalny
przekaźnik, gdy wymaga on nagłówków żądań) i odczytuje z powrotem pozycję zatrzymania, dzięki czemu wznawianie,
znaczniki obejrzenia i Kontynuuj oglądanie nadal działają. Jest też dostępny w arkuszu *Udostępnij i przesyłaj*
odtwarzacza jako *Otwórz w Just Player*.

**Dolby Vision i HDR10+ w aplikacji.** Strumienie DV / HDR10+ są odtwarzane we własnym odtwarzaczu CosmiStream (te same
elementy sterowania, ścieżki, wznawianie, pomijanie czołówki i Następny odcinek). Na komputerze silnikiem jest mpv
z libplacebo (`gpu-next`): stosuje on RPU Dolby Vision (przekształcanie IPT w profilu 5, profil 7 z pełną warstwą
rozszerzającą, profil 8) i metadane HDR10+, z dynamicznym mapowaniem tonów klatka po klatce. Dolby Vision jest
rozpoznawane na podstawie nazwy strumienia i samego pliku (mpv zgłasza profil DoVi, widoczny w panelu Strumień
odtwarzacza). Ustawienia → Odtwarzacz → *Tryb Dolby Vision i HDR10+* wyłącza tę funkcję. Flatpak zawiera mpv 0.42
z FFmpeg 9.1 i libplacebo; AppImage używa systemowego mpv (dla Dolby Vision wymagana jest wersja 0.36+). Na Androidzie
wbudowany silnik ExoPlayer (Media3) korzysta ze sprzętowego dekodera Dolby Vision urządzenia; można też użyć Just
Player jako aplikacji zewnętrznej.

Aplikacja na Androida obejmuje ten sam zakres: Główna (łącznie z **rzędami katalogów zainstalowanych dodatków**),
Odkrywaj, Biblioteka (z filtrami `All | History | Watchlist` pokazującymi pełną historię oglądania z Trakt i trackerów),
Kalendarz, strony tytułów ze strumieniami, odtwarzacz mpv/libVLC (ścieżki, napisy online, pomijanie czołówki /
streszczenia / napisów końcowych, odliczanie do następnego odcinka, SponsorBlock, zasady HDR, **wszystkie 18 shaderów
skalowania GLSL** — NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS, Anime4K, FSRCNNX — i animowane buforowanie
torrentów w stylu Stremio), dodatki zgodne ze Stremio (z natywną obsługą linków `stremio://`), **repozytoria CloudStream
i wtyczki `.cs3`** (działające natywnie przez DexClassLoader, z rozwiązywaniem weryfikacji Cloudflare w WebView
i obejściem SNI), **Sklep społeczności i Kodi** oraz **Prześlij ZIP Kodi**, torrenty (ze stanem serwera, rozmiarem
pamięci podręcznej, profilami torrentów i opcjami transkodowania w **Ustawienia → Strumieniowanie**), Jellyfin, TV na
żywo (z **przesyłaniem lokalnych plików M3U/M3U8 i EPG XMLTV**) i Pluto TV, oficjalne odcinki z YouTube (przez
NewPipeExtractor) i stronę YouTube, wspólne **Ustawienia → Trackery** (Trakt, MediaTracker, Ryot, Yamtrack, Watcharr,
własny webhook, Letterboxd, Simkl, MDBList), Wspólne oglądanie, automatyczne wykrywanie języka urządzenia spośród
14 języków, wbudowany zapasowy selektor plików na urządzeniach bez lokalnego selektora systemowego, profile
z wbudowanymi obrazkami, kopie zapasowe i **Źródła** (Źródła web). Ustawienia odpowiadają wersji desktopowej:
wyszukiwanie, pogrupowane karty i podział na dwa panele na tabletach i telewizorach. Android TV używa osobnego
**kinowego interfejsu TV** (lewy pasek z ikonami i etykietami **Start**, **Odkrywaj**, **Dokumenty**, **Teatr**,
**Kreskówki**, **Franczyzy**, **TV na żywo**, **Biblioteka** i **Ustawienia**, obwódki fokusu o podwójnym kontraście
w stylu Stremio, pełnoekranowy baner z podglądem zaznaczonego tytułu na żywo, rząd Top 10 dzisiaj, karty Kontynuuj
oglądanie w formacie 16:9 z czystymi dwuwierszowymi podpisami), publikuje **kanał ekranu głównego CosmiStream**
i pozycje Kontynuuj oglądanie w **Odtwórz następne** („Sıradakine geç”) bezpośrednio w launcherze Android TV oraz
poprawnie rejestruje się u dystrybutorów **UnifiedPush** (**Sunup**, ntfy, NextPush), aby otrzymywać powiadomienia
o premierach z Twojego [własnego serwera powiadomień](#własny-serwer-powiadomień-nowe-odcinki-i-premiery). Usługi Google
nie są wymagane.

### CosmiStream TV (aplikacja na Android TV)

**CosmiStream TV** to osobny plik APK tej samej aplikacji, przygotowany dla przystawek Android TV / Google TV
i telewizorów Smart TV (`app.cosmistream.android.tv`, dzięki czemu instaluje się obok aplikacji na telefon i ma
własne ustawienia). Pobierz ją z [repozytorium F-Droid Barışa](#instalacja), [Obtainium](#instalacja) lub ze strony
wydań (`CosmiStream-TV-<version>-arm64.apk` dla urządzeń 64-bitowych, `…-armv7.apk` dla starszych 32-bitowych,
`…-x86_64.apk` / `…-x86.apk` dla urządzeń z procesorem Intel). Jej wbudowany aktualizator instaluje zawsze tylko APK TV
dla procesora danego urządzenia. Czym różni się od aplikacji na telefon:

- **Zawsze układ TV „10-foot”**, na każdym urządzeniu, z opisanym wyżej paskiem obsługiwanym D-padem.
- **Jakość obrazu po telewizyjnemu.** *Ustawienia → Potok wideo i HDR → Przetwarzanie obrazu TV* (domyślnie
  włączone) odtwarza każdy film przez własny sprzętowy dekoder telewizora prosto na jego płaszczyznę wideo, dzięki
  czemu procesor obrazu odbiornika może w pełni nad nim pracować: **Sony Cognitive Processor XR / X1** (skalowanie
  XR, XR Contrast, XR Motion Clarity), LG α, Samsung, Philips, TCL i inne. Shadery GLSL nie są wtedy używane. Jeśli
  pliku nie da się w ten sposób odtworzyć, odtwarzacz sam przechodzi na mpv / libVLC. Kanały TV na żywo pozostają na
  mpv (formaty IPTV, szybkie przełączanie).
- **Natywny HDR.** HDR10, HLG, Dolby Vision i HDR10+ przełączają telewizor w tryb HDR z własnymi metadanymi strumienia.
  Dotyczy to także filmów HDR z YouTube (VP9.2 / 10-bitowy AV1), które są wybierane tylko wtedy, gdy ekran zgłasza
  obsługę HDR. Na ekranie SDR lub przy *Zasady negocjacji HDR* ustawionych na TONE_MAP / FORCE_SDR mpv mapuje tony HDR.
  (Aplikacja na telefon robi to tylko przy zasadach ustawionych na PASSTHROUGH; przy AUTO pozostaje przy mpv i jego
  shaderach).
- **Dopasuj liczbę klatek** (domyślnie włączone): ekran przełącza się na liczbę klatek filmu (23,976 / 24 / 25 / 50 /
  59,94 / 60 Hz), więc filmy są odtwarzane bez szarpania 3:2. Po zamknięciu odtwarzacza ekran wraca do zwykłego trybu.
- **Szybsze torrenty:** domyślnie profil peerów *Fast*, a Wi-Fi utrzymywane w trybie wysokiej wydajności / niskich
  opóźnień podczas strumieniowania torrenta (przystawki TV agresywnie oszczędzają energię na Wi-Fi). Najbardziej
  pomaga połączenie przewodowe oraz, jeśli router na to pozwala, *Ustawienia → Strumieniowanie → Otwórz porty routera*.
- **Własna integracja z launcherem:** kanały ekranu głównego, Odtwórz następne i kafelki kanałów na żywo zawsze
  otwierają CosmiStream TV, nawet gdy na tym samym urządzeniu zainstalowana jest aplikacja na telefon.
- **Selektor plików przyjazny pilotowi:** otwieranie plików M3U / XMLTV, archiwów ZIP dodatków, kopii zapasowych
  i obrazków zawsze korzysta z obsługiwanego D-padem selektora CosmiStream (dyski USB, Download, Movies…) zamiast
  systemowego, nastawionego na dotyk.
- **Lekka na słabych urządzeniach:** ekran główny w stylu leanback, którego rzędy tworzą tylko karty widoczne na
  ekranie, 16-bitowe grafiki, brak animacji banerów i zmian tła co określony czas, bufory odtwarzania dopasowane do
  ilości RAM urządzenia, mpv uruchamiany tylko wtedy, gdy film go potrzebuje, i zamykany poza wątkiem interfejsu
  (bez zawieszania przy wychodzeniu z filmu lub aplikacji) oraz formaty YouTube ograniczone do tych, które urządzenie
  dekoduje sprzętowo (H.264 na urządzeniach bez VP9 / AV1). Aplikacja TV nie ma pobierania ani nagrywania TV na żywo
  (obie funkcje są dostępne na telefonach / tabletach); oglądanie catch-up działa.
- **YouTube w głównym odtwarzaczu:** filmy z YouTube, zwiastuny i kanały na żywo YouTube otwierają się we własnym
  odtwarzaczu CosmiStream, ze wznawianiem i SponsorBlock.
- **Kanały launchera, które nadążają:** kanały Popularne / Nadchodzące / Biblioteka oraz kanał **TV na żywo** z Twoimi
  kanałami oznaczonymi gwiazdką (iptv-org, Famelack, Pluto TV…) wraz z ich logo, który odtwarza kanał na żywo
  w kafelku, gdy ten jest zaznaczony. Kanały używają ikony aplikacji wybranej w *Ustawienia → Motywy → Ikona
  aplikacji*.

## Pliki i prywatność

CosmiStream nie ma konta, reklam, analityki ani telemetrii. Na GNU/Linux wszystko znajduje się
w `${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (Flatpak używa własnego katalogu konfiguracji w piaskownicy):

| Plik / folder | Zawartość |
| --- | --- |
| `profiles.txt`, `avatars/` | Nazwy profili i obrazki profilowe |
| `playback.properties` | Ustawienia aplikacji i odtwarzacza (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Biblioteka i znaczniki obejrzenia |
| `addons.txt`, `addons/` | Zainstalowane dodatki Stremio i ich zapisane w pamięci podręcznej manifesty |
| `kodi-addons.json`, `kodi-addons/` | Przesłane archiwa ZIP dodatków i repozytoriów Kodi |
| `trakt.properties`, `trakt_state.json` | Tokeny Trakt (tryb 600) i stan synchronizacji / historii |
| `trackers.properties`, `trackers_state.json` | Tokeny / klucze alternatywnych trackerów (tryb 600) i historia w pamięci podręcznej |
| `jellyfin.properties` | Serwer Jellyfin i token dostępu (tryb 600) |
| `youtube.json` | Subskrypcje YouTube, Do obejrzenia później, historia |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Ulubione TV na żywo i przesłana playlista M3U |
| `web_sources.txt` | Twoje Źródła web |
| `downloads.json`, `local_media.json` | Lista pobranych i historia plików lokalnych |
| `themes/` | Własne motywy |
| `backups/` | Automatyczne kopie zapasowe |
| `marketplace-*.json`, `marketplace-kodi.xml` | Pamięć podręczna katalogu Sklepu (Stremio i Kodi) |

Na komputerze folder konfiguracji jest prywatny dla Twojego użytkownika (tryb 700), a pliki zawierające klucze lub
tokeny mają tryb 600. Na Androidzie adresy URL dodatków, dane logowania IPTV i hasło Wspólnego oglądania są wyłączone
z kopii zapasowej Androida w chmurze i przenoszenia na inne urządzenie, a tokeny są usuwane z komunikatów w logach.

Używane usługi sieciowe: Cinemeta / metahub (tytuły i grafiki), instalowane przez Ciebie dodatki, katalogi Sklepu
(stremio-addons.net, api.strem.io, mirrors.kodi.tv i wszelkie przesłane repozytoria Kodi) po otwarciu Sklepu,
TMDB / MDBList po dodaniu ich kluczy, Wikidata i Wikipedia (franczyzy, opisy, tytuły), Wikimedia Commons (logo franczyz),
Internet Archive, Odysee, PeerTube, BitChute i inne serwisy wideo dla źródeł z serwisów wideo i produkcji fanów,
TVmaze dla plakatów sezonów bez klucza TMDB (Ustawienia → Metadane → *Plakaty sezonów*), IntroDB / AniSkip / ani.zip /
TheIntroDB dla znaczników pomijania, Bitsearch / BT4G przy włączonym wyszukiwaniu w indeksach torrentów, Trakt (oceny,
komentarze i powiązane tytuły; Twoje konto tylko po zalogowaniu), wszelkie połączone alternatywne trackery oglądania
(MediaTracker, Ryot, Yamtrack, Watcharr, RSS Letterboxd, Simkl, MDBList lub własne webhooki), YouTube (przez yt-dlp /
NewPipeExtractor), SponsorBlock, dodatki z napisami, iptv-org i Pluto TV dla TV na żywo, CodeFloe do sprawdzania
aktualizacji, wybrany serwer Syncplay dla Wspólnego oglądania oraz peery BitTorrent podczas strumieniowania torrenta.
Peery torrentów widzą Twój adres IP (zalecany jest VPN), a przekierowanie portów routera UPnP / NAT-PMP jest
wyłączone, dopóki go nie włączysz (Ustawienia → Strumieniowanie → Otwórz porty routera).

Strony tytułów pytają też TVmaze o własny tytuł serialu, jego serwis streamingowy i opisy odcinków, tabii o opisy jego
seriali oraz katalogi National Theatre at Home, Marquee TV i Globe Player o spektakle. Logo serwisów są pobierane z
ich własnych stron lub z TMDB.

## Bezpieczeństwo

- **Piaskownica dodatków:** na komputerach wtyczki CloudStream `.cs3` działają poza aplikacją, w jednym procesie roboczym
  na repozytorium (najwyżej cztery naraz), a każdy dodatek Kodi w osobnym procesie Pythona. Zachowują dostęp do
  internetu; wszystko, co zwracają (adresy URL strumieni, nagłówki, napisy), jest weryfikowane. Bez działającej
  piaskownicy nie działają. Ustawienia → Dodatki → **Piaskownica wtyczek** pokazuje aktywny tryb.
  - **GNU/Linux:** **bubblewrap** ukrywa Twój katalog domowy, tokeny CosmiStream, D-Bus i ekran; na x86_64 i ARM64 filtr
    seccomp blokuje też gniazda Unix. Przekonwertowany kod wtyczki mogą tylko czytać.
  - **Flatpak:** podpiaskownica `flatpak-spawn --sandbox` z tym samym filtrem seccomp.
  - **Windows:** AppContainer (tylko internet, bez dostępu do Twoich plików) oraz obiekt zadania (job object)
    ograniczający procesy i pamięć.
  - **macOS:** profil `sandbox-exec` bez dostępu do Twoich plików, pęku kluczy i tokenów CosmiStream.
  - CI uruchamia autotest piaskownicy aplikacji na Windows i macOS; poza tym te dwie piaskownice były mało używane.
  - **BSD i GNU/Hurd:** nie ma piaskownicy, więc dodatki nie działają.
- **Dodatki na Androidzie:** wtyczki CloudStream działają w odizolowanym procesie bez uprawnień i bez sieci (połączenia
  nawiązuje aplikacja). Dodatki Kodi są zabezpieczone, ale przyjmij, że mogą sięgnąć do wszystkiego, do czego sięga
  CosmiStream, w tym do Twoich kont: instaluj tylko te, którym ufasz.
- **Zaufanie do dodatków:** dodanie repozytorium CloudStream lub zainstalowanie ZIP-a Kodi wymaga jednorazowego
  potwierdzenia, wtyczki są pobierane wyłącznie przez HTTPS, a każdy zainstalowany plik `.cs3` jest przypięty sumą
  SHA-256 i sprawdzany przed wczytaniem. Zależności dodatków Kodi są wyświetlane do zatwierdzenia przed instalacją.
- **Podpisane aktualizacje:** każde wydanie zawiera `SHA256SUMS` i `SHA256SUMS.sig` (Ed25519). Aktualizator
  desktopowy sprawdza oba pliki przy użyciu klucza publicznego wbudowanego w aplikację; aktualizacje na Androida są
  chronione kluczem podpisującym APK.
- **Sieć:** dodatki nie mogą przekierowywać żądań do Twojej sieci lokalnej, dane logowania Jellyfin i Kodi nigdy nie
  podążają za przekierowaniami, linki magnet i linki z innych aplikacji wymagają potwierdzenia przed odtworzeniem,
  a mpv zawsze weryfikuje certyfikaty TLS.
- **Zgłaszanie:** problemy z bezpieczeństwem zgłaszaj prywatnie przez repozytorium na CodeFloe lub GitHubie.

## Budowanie ze źródeł

### Komputer (GNU/Linux; ten sam jar działa na każdym systemie desktopowym)

Wymaga **JDK 17+** i **Gradle** (dla wspólnego modułu `:core`):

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

Dla pozostałych systemów skopiuj jar do `dist/desktop-jars/` i uruchom `packaging/build-jpackage.sh windows` (na
Windows, z JDK 17+ i 7-Zip) lub `packaging/build-jpackage.sh macos` (na macOS) albo `packaging/build-portable.sh` dla
archiwum BSD / GNU/Hurd. `packaging/natives/README.md` opisuje kompilacje libtorrent dla FreeBSD i GNU/Hurd.

`desktop/cloudstream-bridge/build.sh` buduje mały jar adaptera, który pozwala aplikacji desktopowej uruchamiać wtyczki
CloudStream `.cs3` (z ich własnym wyszukiwaniem, wyszukiwaniem odcinków, `loadLinks` i ekstraktorami), dzięki czemu
ich strumienie są odtwarzane bezpośrednio w panelu Źródła. Środowisko uruchomieniowe wtyczek, którego używa (biblioteka
JVM CloudStream, Kotlin, OkHttp, Jsoup i dex2jar, ok. 24 MB, przypięte sumami SHA-256
w `desktop/src/main/resources/cloudstream/runtime.lock`), aplikacja pobiera przy pierwszym użyciu wtyczki
CloudStream. Bez adaptera aplikacja przechodzi na prosty scraper stron. Żądania CloudStream dzielą komunikat TLS
ClientHello, aby filtrowanie nazw hostów (SNI) przez dostawcę internetu ich nie zrywało; ustaw
`COSMISTREAM_SNI_BYPASS=0`, aby to wyłączyć. Linki magnet / `.torrent` z wtyczek są strumieniowane i pobierane tak jak
z Torrentio. Strony chronione wyzwaniem Cloudflare są otwierane w zainstalowanej przeglądarce z rodziny Chromium
(Chromium, Chrome, Brave, Edge, Vivaldi lub `COSMISTREAM_BROWSER`) z osobnym profilem CosmiStream; okno pojawia się na
ekranie tylko wtedy, gdy weryfikacja wymaga kliknięcia, a uzyskane ciasteczko clearance jest ponownie używane dla
tej strony.

Na Androidzie Ustawienia → Źródła i dodatki → Wtyczki CloudStream dodaje repozytoria i instaluje wtyczki `.cs3`, które
działają natywnie (DexClassLoader) z dołączoną biblioteką CloudStream; weryfikacje Cloudflare korzystają z WebView.

Program uruchamiający przekazuje `--add-exports=java.desktop/sun.awt` i `--add-opens=java.desktop/sun.awt.X11`, aby
mpv mógł zostać osadzony w oknie na X11/XWayland (przez identyfikator okna X11). Tryb natywnego Waylanda (Ustawienia →
Odtwarzacz → Okno wideo lub automatycznie w sesjach czystego Waylanda) uruchamia mpv bezpośrednio na Waylandzie przez
JSON IPC, bez potrzeby identyfikatora okna X11.

- **AppImage:** `packaging/build-appimage.sh` (używa `appimagetool` z AppImageKit; AppDir jest generowany
  w `dist/CosmiStream.AppDir`).
- **Flatpak:** `packaging/build-flatpak.sh` (środowisko Freedesktop 26.08 z rozszerzeniem OpenJDK 17; manifest
  w `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

Podpisywanie wydań odczytuje ze środowiska `COSMISTREAM_KEYSTORE` (ścieżka), `COSMISTREAM_KEYSTORE_PASSWORD`,
`COSMISTREAM_KEY_ALIAS` i `COSMISTREAM_KEY_PASSWORD`; bez nich wydania APK są podpisywane kluczem debugowania. Reguły
zachowywania R8 znajdują się w `android-app/proguard-rules.pro`.

## Własny serwer powiadomień (nowe odcinki i premiery)

`notifier/` to opcjonalna usługa hostowana samodzielnie (Java 17, bez zależności od firm trzecich, GPLv3), która wysyła
do aplikacji na Androida powiadomienia **UnifiedPush** o nowych odcinkach obserwowanych seriali oraz o nadchodzących
i wydanych obserwowanych filmach, korzystając z danych o premierach z Cinemeta. Wiadomości to standardowy WebPush
(szyfrowany zgodnie z RFC 8291, podpisany VAPID), więc działają z dowolnym dystrybutorem UnifiedPush, takim jak ntfy.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Umieść go za odwrotnym proxy TLS i wpisz jego adres URL oraz token w aplikacji. Każde urządzenie rejestruje też
własny losowy klucz, więc inni posiadacze tokenu nie mogą zmienić ani usunąć jego subskrypcji; punkty końcowe push
muszą być publicznymi hostami HTTPS, a `/test` ma ograniczenie liczby żądań. Konfigurację, API HTTP i format danych
opisuje [`notifier/README.md`](notifier/README.md).

## Automatyczne kompilacje i wydania

`.github/workflows/build.yml` przy każdym pushu i pull requeście buduje zminimalizowane przez R8 wydania APK na
Androida (po jednym na ABI oraz uniwersalny APK), AppImage dla GNU/Linux, pakiet Flatpak, instalator i archiwum zip dla
Windows, obraz dysku macOS, archiwum przenośne BSD / GNU/Hurd, pakiety TV dla Tizen i webOS oraz jar serwera
powiadomień (a także testową kompilację obrazu kontenera). W CI ustaw sekrety repozytorium `COSMISTREAM_KEYSTORE_B64`
(magazyn kluczy w base64) oraz trzy wymienione wyżej sekrety podpisywania; plik mapowania R8 jest przesyłany jako
artefakt do deobfuskacji śladów awarii. Wszystkie akcje są przypięte do SHA commitów, a appimagetool i środowisko
uruchomieniowe AppImage są przypięte i weryfikowane sumami kontrolnymi.

Tagi pasujące do `v*` podpisują plik `SHA256SUMS` sekretem `COSMISTREAM_UPDATE_SIGNING_KEY` (Ed25519, PKCS#8 PEM;
bez niego wydanie kończy się błędem) i publikują go, jego `SHA256SUMS.sig` oraz artefakty w GitHub Release, a to samo
zadanie tworzy ich kopię w odpowiadającym [wydaniu na CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
(źródle dla Obtainium i repozytorium F-Droid Barışa) za pomocą `packaging/forgejo-release.sh`, w razie potrzeby
tworząc wydanie. Aby z zapasem zmieścić się w limicie załączników CodeFloe, główne zasoby (APK na ARM, AppImage,
Flatpak i jar serwera powiadomień) są przesyłane bezpośrednio na CodeFloe dla 3 najnowszych wydań, natomiast większe
uniwersalne APK i APK x86/x86_64 — oraz załączniki starszych lub zastąpionych wydań — są dołączane jako zewnętrzne
zasoby wydań Forgejo wskazujące na GitHub Release. Tagi z sufiksem `-suffix` (na przykład `v0.2.0-beta.1`) stają się
wydaniami przedpremierowymi. Wszystko jest budowane wyłącznie na runnerach GitHub, a zadania same się pomijają, jeśli
workflow zostanie podjęty przez Actions CodeFloe. Krok tworzenia kopii wymaga sekretu `CODEFLOE_TOKEN` (token dostępu
CodeFloe z uprawnieniem zapisu do repozytorium) i odmawia publikacji, gdy brakuje sekretów podpisywania wydań, dzięki
czemu APK podpisane kluczem debugowania nigdy nie trafiają na CodeFloe.

## Stan testów

Co jest sprawdzane i w jaki sposób, według stanu na wersję 0.7. „Eksperymentalnie” w sekcji
[Instalacja](#instalacja) oznacza, że platforma jest budowana i sprawdzana przez CI, ale była mało używana na
prawdziwych urządzeniach.

**Sprawdzane przez CI przy każdym pushu** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Pakiet | Automatyczne testy |
|---|---|
| APK na Androida i Android TV | testy jednostkowe rdzenia (`:core:jvmTest`), kompilacja wydania z R8 |
| AppImage i Flatpak dla GNU/Linux | testy jednostkowe rdzenia, kompilacja |
| Windows `.msi` i `.zip` | tylko kompilacja (bez testu uruchomienia na razie); autotest piaskownicy wtyczek |
| macOS `.dmg`, Apple Silicon i Intel | aplikacja z `.dmg` uruchamia się i działa przez 45 s bez raportu o awarii, ze zrzutem ekranu (wersja dla Apple Silicon pokazuje ekran profilu, menu na pasku menu macOS i pasek tytułu w motywie); dołączona biblioteka libtorrent4j wczytuje się, a sesja torrenta działa przez 15 s; sprawdzane jest, czy program uruchamiający i środowisko Java są dla procesora danego `.dmg`; autotest piaskownicy wtyczek |
| Biblioteka libtorrent4j dla macOS na Intelu | zbudowana ze źródeł libtorrent4j v2.1.0-35; eksportowane funkcje JNI porównane z oryginalnymi, natywne testy i testy Javy, linkowana wyłącznie z bibliotekami systemowymi |
| Aplikacja Samsung Tizen / LG webOS | sprawdzenie JavaScriptu |
| Własny serwer powiadomień | testy jednostkowe |
| Biblioteki torrentowe dla FreeBSD / GNU/Hurd (tagi wydań) | zbudowane w maszynach wirtualnych; natywny test podstawowy, test Javy na FreeBSD |
| Wydania | `SHA256SUMS` podpisany, a podpis zweryfikowany kluczem aktualizacji aplikacji |

**Wypróbowane ręcznie:**

- GNU/Linux (KDE Plasma na X11 i Waylandzie): AppImage i Flatpak, łącznie z własnym paskiem tytułu aplikacji
  i globalnym menu w panelu Plasmy.
- Android: pliki APK na telefonie, tablecie, przystawce Android TV (Allwinner H618: działa dobrze, czasami nieco
  wolno) i w maszynie wirtualnej.
- Windows: instalator `.msi` w maszynie wirtualnej (przenośny `.zip` jeszcze nie), łącznie z własnym paskiem tytułu
  aplikacji.
- Aplikacja Samsung Tizen / LG webOS: jako strona internetowa w przeglądarce na komputerze.

**Jeszcze nie przetestowane. Testerzy mile widziani:** opiekun projektu nie może tego przetestować. Jeśli możesz,
wypróbuj najnowsze wydanie i [zgłoś problem](https://codefloe.com/BarisBayraktar/CosmiStream/issues), opisując, co
działało, a co nie (Ustawienia → O programie → Zgłoś problem uzupełnia szczegóły Twojego systemu).

- Pliki `.wgt` dla Samsunga i `.ipk` dla LG na prawdziwym telewizorze (wypróbowano tylko wersję przeglądarkową).
- macOS ręcznie: `.dmg` dla Apple Silicon i `.dmg` dla Intela poza testem uruchomienia w CI (opisana niżej maszyna
  wirtualna macOS nigdy nie przeszła instalacji Ventury, więc na razie odłożono ją na bok).
- Windows: przenośny `.zip` (CI tylko go buduje; testu uruchomienia jeszcze nie ma).
- CosmiStream TV na większej liczbie przystawek i telewizorów, np. Sony z Android TV (wyślij wiersze `CosmiFrames`
  z Ustawienia → O programie → Log aplikacji; mówią one, jaki profil renderowania otrzymało urządzenie).

**Testowanie CosmiStream TV jak na słabej przystawce TV.** `packaging/android-tv-emulator.sh [app.apk]` tworzy
i uruchamia emulator Android TV 12 o parametrach przystawki z Allwinner H618 (4 rdzenie, 4 GB RAM, sterta Javy
384 MB, wyłącznie 32-bitowa przestrzeń użytkownika) i instaluje podany APK. Używaj APK `x86`: działa w procesie
32-bitowym, tak jak `armeabi-v7a` na takich przystawkach. `SLOW_CORES=1` uruchamia go na rdzeniach E hybrydowego
procesora Intel, a `HEAP_MB` / `RAM_MB` / `CORES` zmieniają pozostałe parametry. Wymaga KVM i ekranu; awarie widać
w `adb logcat -b crash -d` oraz we własnym raporcie aplikacji przy następnym uruchomieniu.

**Testowanie aplikacji macOS dla Intela bez Maca.** `packaging/macos-vm-qemu.sh` uruchamia macOS Ventura w QEMU/KVM
z OpenCore (konfiguracja [OSX-KVM](https://github.com/kholia/OSX-KVM), przypięta): pobiera obraz odzyskiwania Ventury
od Apple, tworzy dysk i uruchamia instalator (`--no-installer` później, `--delete`, aby usunąć maszynę wirtualną;
pobrane pliki pozostają w `~/.cache/cosmistream-macos-vm`, dopóki nie usuniesz tego folderu). Wymaga procesora Intel
z VT-x, KVM z `ignore_msrs=1` (skrypt wyświetla polecenie) oraz, dla okna, backendu GTK lub SDL QEMU (na Archu
`qemu-ui-gtk`; bez niego ekran jest dostępny przez VNC pod `localhost:5900`).
`packaging/macos-vm.sh` robi to samo w VirtualBoxie, ale system odzyskiwania Ventury nie na każdym hoście widzi
klawiaturę VirtualBoxa. Licencja Apple zezwala na maszyny wirtualne macOS wyłącznie na sprzęcie Apple. Stan: na
jedynym dotąd wypróbowanym PC instalacja Ventury nie przeszła (kernel panic); skrypty pozostają dla każdego, kto
zechce pójść dalej.

## Struktura projektu i dalsza dokumentacja

| Ścieżka | Czym jest |
| --- | --- |
| `core/` | Wspólna logika w Kotlin Multiplatform: dostawcy, metadane, pomijanie / Następny odcinek, modele odtwarzania, aktualizator |
| `desktop/` | Aplikacja desktopowa dla GNU/Linux, Windows, macOS, systemów BSD i GNU/Hurd (Java Swing, mpv osadzony lub w natywnym oknie przez JSON IPC, libtorrent4j) |
| `tv-app/` | Aplikacja webowa na telewizory Samsung Tizen / LG webOS |
| `android-app/` | Aplikacja na Androida i Android TV |
| `notifier/` | Opcjonalny, hostowany samodzielnie serwer powiadomień UnifiedPush |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), przenośne archiwa BSD / GNU/Hurd i Libre, natywne biblioteki libtorrent, metadane AppStream, skrypty wydań |
| `guix.scm` | Pakiety GNU Guix: CosmiStream Libre (budowany ze źródeł, GNU/Linux-libre) i jego aplikacja webowa (GNU/Hurd) |
| `fastlane/` | Metadane F-Droid / sklepów i listy zmian |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): przegląd architektury
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): protokół dodatków Stremio, Trakt, Jellyfin, Kodi i granice obsługi torrentów
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): potok odtwarzania, pomijanie fragmentów, Następny odcinek i HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): plany

## Licencja

CosmiStream jest wolnym oprogramowaniem: możesz je rozpowszechniać i/lub modyfikować zgodnie z warunkami
[Powszechnej Licencji Publicznej GNU](LICENSE) (GNU General Public License) w wersji opublikowanej przez Free Software
Foundation, w wersji 3 tej Licencji lub (według Twojego wyboru) dowolnej późniejszej wersji.

Co jeszcze zawierają pakiety: [informacje o składnikach innych autorów](THIRD-PARTY-NOTICES.md) (po angielsku).
