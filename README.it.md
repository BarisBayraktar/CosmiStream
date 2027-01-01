<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (scuro)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (chiaro)" width="180" />
</p>

# CosmiStream

[![Disponibile su Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Disponibile nel repository F-Droid di Barış](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · **Italiano** · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream è un media center libero (GPLv3+) e rispettoso della privacy per **GNU/Linux**, **Android** e **Android TV**, con
build sperimentali per **Windows**, **macOS**, i **BSD** (FreeBSD, OpenBSD, NetBSD, DragonFly BSD),
**GNU/Hurd** e le **smart TV Samsung (Tizen) / LG (webOS)**.
Riunisce in un unico lettore gli stream dei tuoi componenti aggiuntivi, i torrent, il tuo server Jellyfin / Emby / Silo, i file locali, la TV in diretta e i contenuti
ufficiali di YouTube, con Trakt, tracker di visione FOSS e cloud, un calendario delle uscite, un'interfaccia TV 10-foot sia su
Android TV sia su PC e Guarda insieme, senza pubblicità, analisi statistiche, account o servizi Google.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **La revisione umana è benvenuta.** Se leggi il codice, provi una build o controlli la sicurezza, apri una segnalazione o una pull request su [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream): ogni scoperta aiuta.
>
> **Dichiarazione sull'IA.** Sono uno studente di astrofisica senza precedenti esperienze nello sviluppo di app media center, quindi CosmiStream è stato sviluppato
> con un consistente aiuto dell'IA sotto la mia direzione, con i miei test, le mie revisioni e le mie iterazioni.
>
> Per trasparenza, ospito i miei progetti software sviluppati con l'aiuto dell'IA su CodeFloe, con un mirror su GitHub dove applicabile,
> anziché su Codeberg. Riservo il mio account Codeberg alla ricerca e al software sviluppati senza IA o solo
> con un lieve aiuto dell'IA.
>
> CosmiStream resta software libero: il suo codice sorgente è pubblico, l'uso dell'assistenza dell'IA è dichiarato apertamente,
> e la revisione e i contributi della community sono benvenuti.

## Screenshot

### TV e telefono

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="La Home su Android TV e su un telefono" />
      <h3>Home</h3>
      Un cartellone con i titoli più popolari, la Top 10 di oggi e righe da Cinemeta, dai tuoi componenti aggiuntivi, da Jellyfin e da Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="La pagina di una serie su Android TV e su un telefono" />
      <h3>Pagine dei titoli</h3>
      Valutazioni, cast, stagioni e ogni stream dei tuoi componenti aggiuntivi, torrent, plugin e Jellyfin in un unico elenco.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="Il cast e i trailer di un film su Android TV" />
      <h3>Cast, episodi e trailer</h3>
      Stagioni ed episodi con le loro immagini, il cast e trailer che si riproducono nell'app.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Cartoni animati su Android TV e Scopri su un telefono" />
      <h3>Scopri, documentari e cartoni animati</h3>
      Sfoglia per tipo e genere, più documentari, cartoni animati e teatro gratuiti dai rispettivi siti.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Un elenco di canali TV in diretta su Android TV" />
      <h3>TV in diretta</h3>
      Canali gratuiti per paese e categoria, Pluto TV, le tue playlist M3U, portali Xtream Codes e Stalker, con
      guide TV e catch-up.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Impostazioni dell'aspetto dei sottotitoli con anteprima dal vivo su Android TV" />
      <h3>Sottotitoli</h3>
      Sottotitoli online nelle tue lingue, con dimensione, colore e sfondo regolabili e un'anteprima dal vivo.
    </td>
  </tr>
</table>

### Sul desktop

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="La Home nell'app desktop su GNU/Linux" />
      <h3>Home</h3>
      La stessa libreria su GNU/Linux, Windows, macOS e i BSD, in una finestra con la barra del titolo propria di CosmiStream.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="La pagina di una serie con stagioni ed episodi nell'app desktop" />
      <h3>Pagine dei titoli</h3>
      Stagioni, episodi, valutazioni e ogni fonte, con il punto da cui riprendere memorizzato.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="Il lettore desktop con i suoi controlli" />
      <h3>Lettore</h3>
      mpv dentro la finestra (in modo nativo su Wayland), con sottotitoli, stream, trasmissione e Guarda insieme.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Canali TV in diretta con la guida dei programmi nell'app desktop" />
      <h3>TV in diretta</h3>
      Canali per paese e categoria con ciò che va in onda ora e dopo, più Xtream Codes, portali Stalker, le tue
      playlist, catch-up e registrazione.
    </td>
  </tr>
</table>

### Impostazioni

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Impostazioni dell'interfaccia" />
      <b>Interfaccia</b><br />Zoom, dimensione del testo, lingua, modalità TV, barra del titolo e disposizione della navigazione.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Impostazioni dell'aspetto dei sottotitoli con anteprima dal vivo" />
      <b>Audio e sottotitoli</b><br />Lingue, sottotitoli online e il loro aspetto con un'anteprima dal vivo.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Impostazioni del lettore" />
      <b>Lettore</b><br />Motore del lettore, Dolby Vision, decodifica hardware, audio surround e salto dei segmenti.
    </td>
  </tr>
</table>

## Indice

- [Screenshot](#screenshot)
- [Punti di forza](#punti-di-forza)
- [Registro delle modifiche](#registro-delle-modifiche)
- [Installazione](#installazione)
- [Primi passi](#primi-passi)
- [Guida desktop](#guida-desktop)
  - [Home, Scopri, Libreria e Calendario](#home-scopri-libreria-e-calendario)
  - [Franchise](#franchise)
  - [Pagine dei titoli e stream](#pagine-dei-titoli-e-stream)
  - [Il lettore](#il-lettore)
  - [TV in diretta e IPTV](#tv-in-diretta-e-iptv)
  - [YouTube](#youtube)
  - [Guarda insieme](#guarda-insieme)
  - [Download e file locali](#download-e-file-locali)
  - [Componenti aggiuntivi, Marketplace e Fonti web](#componenti-aggiuntivi-marketplace-e-fonti-web)
  - [Jellyfin, Emby e Silo](#jellyfin-emby-e-silo)
  - [Trakt e tracker di visione](#trakt-e-tracker-di-visione)
  - [Riferimento delle impostazioni](#riferimento-delle-impostazioni)
- [Android e Android TV](#android-e-android-tv)
  - [CosmiStream TV (app per Android TV)](#cosmistream-tv-app-per-android-tv)
- [File e privacy](#file-e-privacy)
- [Sicurezza](#sicurezza)
- [Compilazione dai sorgenti](#compilazione-dai-sorgenti)
- [Notificatore self-hosted](#notificatore-self-hosted-nuovi-episodi-e-uscite)
- [Build e release automatiche](#build-e-release-automatiche)
- [Stato dei test](#stato-dei-test)
- [Struttura del progetto e altra documentazione](#struttura-del-progetto-e-altra-documentazione)
- [Dichiarazione sull'IA](#ai-disclosure)
- [Licenza](#licenza)

## Punti di forza

- **Una sola libreria per tutto:** componenti aggiuntivi compatibili con Stremio, **repository e plugin CloudStream `.cs3`**
  (eseguiti in modo nativo su Android e tramite un bridge dex2jar su GNU/Linux, con stream diretti in Fonti), ZIP di componenti
  aggiuntivi e repository Kodi (con un browser Kodi integrato e un runtime Python su desktop), torrent riprodotti mentre
  si scaricano, Jellyfin (film, serie, musica, foto, libri), file locali, download, TV in diretta / IPTV, Pluto TV ed
  episodi completi ufficiali da canali YouTube verificati.
- **Franchise:** Star Trek, Star Wars, l'MCU, DC, il MonsterVerse, la Terra di Mezzo, Doctor Who e
  altri, ciascuno con le sue serie, i suoi film, documentari, **featurette** e **produzioni dei fan** (Axanar, il
  Roddenberry Archive e altri fan film riprodotti direttamente da dove i loro autori li pubblicano), da Wikidata,
  elenchi verificati a mano e YouTube.
- **Un vero lettore con upscaling su GPU:** mpv incorporato nella finestra su X11/XWayland o eseguito in modo nativo su Wayland
  con scaling frazionario, VRR e HDR di Wayland (VLC come ripiego, o qualsiasi lettore esterno a tua scelta), con selezione
  delle tracce, sottotitoli online abbinati alla release in riproduzione (e spostati sopra i controlli quando questi sono visibili),
  salto di intro / riassunto / titoli di coda, Prossimi, SponsorBlock, gestione dell'HDR, stato dei peer
  dei torrent, **18 preset GLSL di upscaling e nitidezza** (NVIDIA NIS, upscaling neurale ArtCNN, stile Sony Reality Creation
  XR, AMD CAS, Anime4K v4, FSRCNNX) sia su desktop sia su Android, e un hook opzionale per filtri **VapourSynth / NVIDIA
  RTX VSR (`.vpy`)** su GNU/Linux.
- **Sincronizzazione e tracker:** **Impostazioni → Tracker** unificato, che combina Trakt (scrobbling, cronologia di visione completa direttamente
  nella Libreria, lista Da guardare bidirezionale e Prossimi) con tracker FOSS self-hosted (**MediaTracker**, **Ryot**,
  **Yamtrack**, **Watcharr**, webhook Jellyfin/JSON personalizzati) e tracker cloud (**Letterboxd**, **Simkl**,
  **MDBList**), avanzamento delle liste anime **AniList / MyAnimeList**; badge di visione per titolo e un
  Calendario delle uscite per le serie seguite.
- **Interfaccia TV Cinema 10-foot (Android TV, Samsung / LG e PC):** layout cinema con una barra laterale di icone a sinistra su Android TV e
  una barra in alto su Samsung / LG (**Home**, **Scopri**, **Documentari**, **Teatro**, **Cartoni animati**, **Franchise**
  su Android TV, **TV in diretta**, **Libreria**, **Impostazioni**), un sottile anello di focus nel colore d'accento del tema, con la locandina selezionata che si solleva come
  le schede del launcher di Android TV, hero a tutto schermo con anteprima dal vivo dell'elemento selezionato, riga numerata Top 10 di oggi, didascalie
  pulite su 2 righe, buffering animato dei torrent, **canali della schermata Home di Android TV e sincronizzazione di Play Next** (un canale TV in diretta
  con i tuoi canali preferiti, che va in onda dal vivo quando è selezionato), navigazione fluida con telecomando / tastiera su PC e un
  passaggio istantaneo alla modalità TV su PC desktop (`Ctrl+Shift+T`).
- **Guarda insieme:** riproduzione sincronizzata con gli amici tramite il protocollo Syncplay (desktop, Android, TV).
- **Marketplace dei componenti aggiuntivi e cataloghi nella Home:** sfoglia e installa oltre 700 componenti aggiuntivi della community da stremio-addons.net,
  dalla collezione ufficiale di Stremio e dal repository ufficiale di Kodi (oltre a caricare archivi `.zip` di componenti aggiuntivi e repository Kodi
  e link nativi `stremio://`); i componenti aggiuntivi di catalogo installati compaiono automaticamente come righe nella Home.
- **Su misura per te:** rilevamento automatico della lingua del dispositivo tra **14 lingue** (con scelta manuale in Impostazioni →
  Interfaccia), profili locali con immagini del profilo integrate o una tua foto, una scelta di sfondi disegnati per "Scegli un profilo"
  (astro e cinema, fantascienza, fumetto) colorati secondo il tuo tema, 10 temi più temi JSON personalizzati,
  le finestre di dialogo dei file di sistema su desktop (con un selettore personalizzato e coerente con il tema per la modalità TV e per i dispositivi Android / Android TV
  privi di un selettore di file di sistema), zoom dell'interfaccia e dimensione del testo, backup e ripristino.
- **A casa sul desktop:** una barra del titolo disegnata con il tema dell'app (in stile Breeze: l'icona dell'app, ∨ ∧ e un cerchio
  di chiusura, angoli arrotondati; le finestre di dialogo mostrano il titolo centrato) su Windows, e facoltativamente su GNU/Linux, BSD e GNU/Hurd; su macOS una barra del titolo a tema
  con i semafori nativi. Menu (**File**, **Vai**, **Visualizza**, **Aiuto**) nel menu globale del desktop: il pannello di
  Plasma su X11 e Wayland, i pannelli in stile Unity e la barra dei menu di macOS.
- **Privato e protetto:** niente pubblicità, niente analisi statistiche, niente telemetria, niente account. Tutto è salvato sul tuo dispositivo.
  Su desktop (GNU/Linux, Windows, macOS) i componenti aggiuntivi CloudStream e Kodi vengono eseguiti in una sandbox senza accesso alla tua cartella home, e gli
  aggiornamenti desktop vengono installati solo se la firma della release è verificata (vedi [Sicurezza](#sicurezza)).

## Registro delle modifiche

Le versioni più recenti; [tutte le versioni](https://codefloe.com/BarisBayraktar/CosmiStream/releases) hanno le
note complete. Le app desktop, Android e Android TV mostrano le **Novità** prima di installare un aggiornamento,
con le note di ogni versione successiva alla tua (al massimo le ultime 10).

**0.7.10**

- Picture-in-Picture ridisegnato su PC, Android e YouTube (±10 s, aggancio agli angoli, cambio canale e proporzioni reali)
- Sfondi dell’app su PC (Impostazioni → Temi): Notte stellata, Nebulosa cosmica, Aurora boreale, Costellazioni, Bagliore cinema e immagine personalizzata
- Loghi reali per i componenti aggiuntivi e finestra «Aggiungi componente» ridisegnata con anteprima live
- Anteprime trailer al passaggio ora con audio, indicatore di caricamento e su «Continua a guardare»
- Interruttore «Ricevi notifiche per i nuovi episodi» nelle pagine delle serie in tutte le 13 lingue
- Risolto il tremolio del Calendario e ridisegnato il menu di esportazione Google Calendar / `.ics`

**0.7.9**

- Il Calendario ora è anche su telefoni e TV: gli episodi delle serie che segui, mese per mese
- Aggiungi tutti i prossimi episodi, o uno solo, al tuo calendario; la TV mostra un codice QR per il telefono
- Centinaia di testi ancora in inglese sono tradotti e molti piccoli errori sono corretti
- La ricerca nelle Impostazioni trova anche le opzioni di ogni pagina
- Android TV: alla fine di un episodio il successivo si avvia con il telecomando, e nessun messaggio copre
  l’immagine quando non ci sono sottotitoli
- Samsung, LG: Prossimi: l’episodio successivo parte da solo o prima chiede (Impostazioni → Riproduzione)

**0.7.8**

- Le pagine dei titoli mostrano dove guardarli, con i loghi dei servizi; le produzioni teatrali rimandano a National
  Theatre at Home, Marquee TV o Globe Player, e la pagina Teatro elenca i servizi teatrali
- Ogni profilo ha il proprio tema e colore d'accento
- Le serie girate nella tua lingua mostrano il proprio titolo ("Çırak") e le trame mancanti degli episodi vengono
  aggiunte, nella tua lingua se disponibili
- Accesso a Trakt su TV o un altro dispositivo: scansiona un codice QR e approva dal telefono, niente da digitare
- Le fonti che non hanno un titolo non dicono più "ricerca non riuscita"
- I campi di ricerca e i menu a elenco sono tradotti; su Android TV la barra laterale non taglia più i nomi
- La modalità scura forzata del telefono non scurisce più i pulsanti né mette un alone dietro i titoli
- Samsung, LG: Dove guardare, un tema per profilo e titoli e trame degli episodi nella tua lingua ci sono anche qui;
  rinominare il profilo in uso non passa più a un altro

**0.7.7**

- I titoli appaiono nella lingua dei metadati su locandine, Home, schede e nel lettore (se esiste una traduzione)
- Gli episodi senza un nome proprio sono indicati nella lingua dell'app
- Le date seguono il formato della lingua dell'app

**0.7.6**

- Android, Android TV: Installare o rimuovere un plugin non fa più saltare l'elenco e le pagine mantengono la
  posizione quando si aggiornano
- Desktop: Usa meno memoria e i plugin CloudStream appena installati sono pronti in meno della metà del tempo
- Desktop: Scorrimento più fluido in Home, Scopri e TV in diretta
- TV in diretta: il programma successivo non è più quello già in onda
- Badge "Al cinema" e "A teatro" sulle locandine
- Dal prossimo aggiornamento le Novità sono mostrate nella lingua dell'app

**0.7.5**

- **App Android più piccole**: circa 37 MB in meno sul telefono e 15 MB in meno su Android TV.
- **Riprendi dalla Home**: finito un episodio, il successivo parte dalla stessa sorgente.
- **Lettore esterno**: un pulsante dedicato nel lettore, su desktop e Android. Sui telefoni il lettore ha meno
  pulsanti e un pannello a schede; sincronizzazione, immagine e HDR sono sotto Altro.
- **Indicatore HDR**: il lettore mostra HDR10, HDR10+, HLG o Dolby Vision.
- Repository CloudStream della comunità nel Marketplace; gli elenchi delle sorgenti non perdono più voci riaprendo
  un titolo.
- Nuove finestre per aggiornamenti, novità e messaggi, e molte traduzioni.

**0.7.4**

- **I componenti aggiuntivi restano lontani dai tuoi dati**: su Android i plugin CloudStream girano in un processo
  isolato, e anche i componenti aggiuntivi di Kodi dove il dispositivo lo consente. Ora anche Windows e macOS li
  eseguono in una sandbox, e su GNU/Linux non vengono più eseguiti senza.
- **Si riprende con la stessa sorgente**: Riproduci, Continua a guardare e l'episodio successivo avviano l'ultima
  sorgente usata, su desktop, Android e Android TV.
- **Audio surround**: l'audio convertito per i TV Samsung / LG mantiene il 5.1, e desktop e Android hanno una nuova
  impostazione per il passthrough audio.
- Il Marketplace è in Componenti aggiuntivi su desktop e Android, ora con i plugin CloudStream.
- Android / Android TV: le righe della Home si possono nascondere e riordinare, e Indietro torna allo stesso punto.
  L'app TV è più leggera di circa 40 MB e mostra i cataloghi dei componenti aggiuntivi.
- Desktop: le finestre dei file di sistema, una riga HDR nel pannello dello streaming del lettore e un programma di
  installazione `.exe` per Windows.
- La sincronizzazione con Trakt non può più eliminare elementi della Libreria, e le registrazioni resistono alle
  interruzioni di rete.
- Android 8.0 è ora la versione più vecchia supportata.

**0.7.3**

- La modalità TV del desktop funziona come l'app Android TV: la scheda selezionata risalta invece di avere una
  cornice bianca, la sua riga le scorre sotto, la pagina segue la riga selezionata e il banner passa in dissolvenza
  al titolo selezionato.
- Nuovi pacchetti per GNU/Linux su ARM64 e Windows 11 su ARM (Windows su ARM non può riprodurre i torrent).
- **Novità** nella finestra di aggiornamento: nuovo su Android e Android TV, non più saltato sul desktop, e in
  Impostazioni → Informazioni sui TV Samsung / LG.
- **I TV Samsung / LG e il PC comunicano in modo cifrato**: il PIN serve una volta per l'abbinamento e non viene mai
  inviato. Aggiorna CosmiStream su entrambi, poi abbinali di nuovo.
- **Gli accessi salvati e le chiavi dei componenti aggiuntivi sono cifrati**: con il portachiavi di sistema sul
  desktop, con Android Keystore su telefoni e Android TV. I backup possono avere una password.
- Android: le registrazioni programmate partono ad app chiusa e dopo un riavvio, e una interrotta riprende.
- Android: gli aggiornamenti verificano la firma della versione su ogni versione di Android, e l'app per telefoni
  non chiede più l'accesso a tutti i file.
- Android / Android TV: la Home si apre subito con gli ultimi elenchi e le locandine restano sul dispositivo invece
  di essere riscaricate a ogni avvio e scorrimento.
- Molte correzioni di sicurezza e stabilità in tutte le app.

**0.7.2**

- Desktop: il video appare di nuovo dentro il lettore nella modalità Wayland nativa su KDE Plasma.
- Desktop: i gestori delle attività elencano il processo come CosmiStream invece di java.

**0.7.1**

- Franchise: Star Trek, Star Wars, MCU, DC, Terra di Mezzo, Doctor Who e altri, ognuno con serie, film,
  documentari, produzioni dei fan e contenuti extra.
- Contenuti extra nella pagina di ogni titolo: dietro le quinte, scene tagliate e papere.
- I sottotitoli si spostano sopra i comandi del lettore, corrispondono al file in riproduzione e ricordano il loro
  ritardo.
- Altre fonti video: Internet Archive, PeerTube, BitChute e Odysee.

**0.7.0**

- TV in diretta: Xtream Codes, portali Stalker / Ministra, catch-up e registrazione (desktop, telefoni e tablet).
- AniList e MyAnimeList; più di un server Jellyfin / Emby / Silo; le app in 14 lingue.
- Android TV: navigazione fluttuante, profili di rendering e correzioni per blocchi e uso di memoria sui box lenti.
- Desktop: barra del titolo propria di CosmiStream e menu globale; streaming dei torrent sui Mac Intel.

## Installazione

- **Repository F-Droid di Barış (F-Droid / Droid-ify / Neo Store):** [pagina di configurazione e codice QR](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - URL del repository: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Contiene sia **CosmiStream** (`app.cosmistream.android`, telefoni e tablet) sia **CosmiStream TV**
    (`app.cosmistream.android.tv`, [l'app per Android TV](#cosmistream-tv-app-per-android-tv)).
  - Impronta SHA-256 del repository: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** tocca il badge *Disponibile su Obtainium* qui sopra per seguire direttamente le release su CodeFloe. Per l'app TV usa
  [CosmiStream TV su Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (box a 64 bit; su un box a 32 bit cambia il filtro APK in `-armv7`).
- **Download diretto:** ogni [release su CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (replicata su [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)) contiene:
  - APK Android per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) e un APK universale,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` e `…-x86.apk`,
    [CosmiStream TV](#cosmistream-tv-app-per-android-tv) per Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` per GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, un bundle Flatpak,
  - `CosmiStream-<version>-linux-arm64.tar.gz` per GNU/Linux su ARM64 (Java incluso),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (programma di installazione) e `…-windows-x86_64.zip` (portabile) per Windows 10/11,
  - `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` per Windows 11 su ARM (senza streaming dei torrent),
  - `CosmiStream-<version>-macos-arm64.dmg` per macOS su Apple Silicon e `…-macos-x86_64.dmg` per i Mac Intel
    (macOS 11 o successivo),
  - `CosmiStream-<version>-unix-portable.tar.gz` per FreeBSD, OpenBSD, NetBSD, DragonFly BSD e GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, l'[edizione libera FSDG](#cosmistream-libre-fsdg) per
    GNU/Linux-libre e GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) e `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, il [notificatore self-hosted](#notificatore-self-hosted-nuovi-episodi-e-uscite) opzionale.

### Requisiti per GNU/Linux

- **Java 17 o successivo** per l'AppImage (il Flatpak include il proprio runtime).
- **mpv** per la riproduzione (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC** funziona come
  ripiego automatico o come lettore scelto.
- **bubblewrap** (`bwrap`; l'AppImage ne ha bisogno per i componenti aggiuntivi CloudStream e Kodi, che vengono eseguiti
  solo in sandbox). La maggior parte delle distribuzioni lo include già insieme a Flatpak; la build Flatpak usa invece
  una propria sotto-sandbox. Se manca o non riesce a creare una sandbox (Ubuntu limita con AppArmor i namespace utente
  non privilegiati), i componenti aggiuntivi non vengono eseguiti e l'app ti dice perché.
- **Python 3** (`/usr/bin/python3`) per i componenti aggiuntivi Kodi su desktop.
- Funziona sia su **X11** sia su **Wayland** (Wayland nativo e XWayland):
  - **Dentro CosmiStream (X11 / XWayland):** incorpora mpv direttamente nella finestra di CosmiStream.
  - **Finestra Wayland nativa (Impostazioni → Lettore → Finestra video, o ripiego automatico su Wayland puro senza XWayland):**
    avvia mpv in modo nativo su Wayland con `--wayland-app-id`, scaling frazionario, VRR, HDR di Wayland
    (`--target-colorspace-hint=yes`) e controllo remoto completo da CosmiStream e sincronizzazione dello schermo intero tramite JSON IPC.
    Su **KDE Plasma**, **Hyprland** e **Sway** (e su altri compositor con l'IPC di Sway) la riproduzione avviene *dentro il lettore*:
    Wayland non permette di inserire la finestra di un'app dentro quella di un'altra, quindi il compositor posiziona la finestra senza bordi di mpv sopra
    l'area video del lettore (KWin tramite un piccolo script KWin, gli altri tramite `hyprctl` / `swaymsg`) e ve la mantiene
    mentre la finestra si sposta, si ridimensiona o passa a schermo intero, con i controlli di CosmiStream in primo piano. I clic, la rotellina
    e i tasti del lettore sul video vanno a CosmiStream. GNOME non offre alcun modo di posizionare la finestra di un'altra app (servirebbe
    un'estensione della Shell), quindi lì e altrove mpv mantiene la propria finestra.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (sperimentale)

Il programma di installazione e lo zip portabile includono il proprio runtime Java, **mpv** e **yt-dlp**; non serve altro.
Usa il `.msi` per installare CosmiStream (voce nel menu Start, aggiornamenti tramite il programma di installazione), oppure estrai lo `.zip`
dove preferisci ed esegui `CosmiStream.exe` (gli aggiornamenti sostituiscono la cartella estratta). mpv riproduce dentro la finestra di CosmiStream.
**ffmpeg** non è incluso: senza di esso, i download da YouTube usano formati a file singolo (la riproduzione non ne risente); metti
`ffmpeg.exe` nel `PATH` per la qualità migliore. Impostazioni → YouTube → *Installa una copia propria* scarica `yt-dlp.exe` se
vuoi un yt-dlp più recente di quello incluso. Le impostazioni si trovano in `%APPDATA%\CosmiStream`, le cache in
`%LOCALAPPDATA%\cosmistream`. Il motore VLC non è disponibile su Windows (lì il controllo remoto di VLC non ha un socket
locale), quindi si usa sempre mpv. I componenti aggiuntivi vengono
eseguiti in un AppContainer di Windows (vedi [Sicurezza](#sicurezza)).

La disinstallazione (`.msi` / `.exe`) rimuove i gestori dei collegamenti che CosmiStream ha registrato per il tuo
utente. Prima di eliminare una cartella portatile estratta, esegui `CosmiStream.exe --unregister-links`. A mano:
elimina in `HKCU\Software\Classes` le chiavi `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` che puntano ancora a `CosmiStream.exe`.

### macOS (sperimentale)

Ci sono due `.dmg`: `…-macos-arm64.dmg` per Apple Silicon e `…-macos-x86_64.dmg` per i Mac Intel, entrambi per
macOS 11 o successivo, entrambi con Java e yt-dlp inclusi e con lo streaming dei torrent (libtorrent4j upstream fornisce solo una
libreria per Apple Silicon; quella Intel viene compilata dagli stessi sorgenti nella CI). Installa mpv con Homebrew
(`brew install mpv`) o MacPorts. mpv riproduce nella propria finestra, con i controlli di CosmiStream che funzionano da telecomando.
Trascina CosmiStream in *Applicazioni*. L'app ha una firma ad hoc e non è notarizzata: la prima volta, fai clic destro su di essa nel
Finder e scegli *Apri*. I menu di CosmiStream si trovano nella barra dei menu in cima allo schermo. Gli aggiornamenti scaricano il
`.dmg` per la CPU del tuo Mac. Le impostazioni si trovano in `~/Library/Application Support/CosmiStream`.

### BSD e GNU/Hurd (sperimentale)

`CosmiStream-<version>-unix-portable.tar.gz` funziona con Java 17+ e mpv del sistema:

| Sistema | Installare i requisiti |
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

La cartella estratta si aggiorna da sola (lasciala scrivibile dal tuo utente; un'installazione a livello di sistema con `PREFIX=/usr/local` si
aggiorna invece eseguendo come root lo `install.sh` del nuovo tarball; l'app poi rimanda alla release).

Questi sono desktop X11, quindi mpv riproduce dentro la finestra di CosmiStream, come su GNU/Linux. Lo streaming dei torrent su FreeBSD
usa la build di libtorrent propria di CosmiStream (`.github/workflows/natives.yml`); libtorrent4j upstream non ha una build per
FreeBSD, né per OpenBSD, NetBSD o DragonFly BSD, dove funziona tutto tranne le fonti torrent.

**GNU/Hurd** non ha ancora un port di OpenJDK (l'ultimo era un OpenJDK 7 sperimentale per Hurd a 32 bit), quindi l'app
desktop non può funzionare lì. Al suo posto, `./bin/cosmistream` apre la **web app di CosmiStream** (l'app TV, che funziona anche nei
browser desktop) in Firefox (`apt install firefox-esr`). Da sola sfoglia i cataloghi e riproduce gli stream dei componenti aggiuntivi e quelli
diretti; per i torrent e i plugin CloudStream / Kodi, esegui CosmiStream su un altro computer, attiva lì
**Impostazioni → Streaming → App TV** e inserisci il suo indirizzo e il PIN in **Impostazioni → CosmiStream nella tua rete** della web app.
Qualsiasi sistema può aprire la web app con `./bin/cosmistream --web`. La build di libtorrent per Hurd
(`natives.yml`, con `packaging/natives/hurd-libtorrent-routes.patch`) è pronta per quando arriverà Java.

### CosmiStream Libre (FSDG)

CosmiStream è software libero (GPL-3.0-or-later) ovunque. **CosmiStream Libre** segue inoltre le
[Free System Distribution Guidelines](https://www.gnu.org/distros/free-system-distribution-guidelines.html) di GNU, per le
distribuzioni approvate dalla FSF su **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) e su **GNU/Hurd**: non
offre, raccomanda né installa mai software non libero. Rispetto alla build normale esclude:

- i repository di plugin CloudStream e i repository / zip di componenti aggiuntivi Kodi (codice di terze parti con licenza sconosciuta o
  non libera),
- UMedia (non è software libero) e il preset NVIDIA RTX VSR (richiede il driver non libero di NVIDIA); l'hook VapourSynth
  resta,
- Chrome, Edge e Vivaldi per la verifica di Cloudflare (solo Chromium / ungoogled-chromium),
- l'aggiornamento automatico e il download del binario yt-dlp: la tua distribuzione compila e aggiorna tutto dai sorgenti.

I servizi di rete (componenti aggiuntivi Stremio, Trakt e gli altri tracker, Jellyfin, OpenSubtitles) non sono software in esecuzione sul
tuo computer e restano disponibili. Lo streaming dei torrent usa libtorrent4j (MIT) con libtorrent (BSD-3), entrambi liberi.

**GNU Guix** compila tutto dai sorgenti, libtorrent e libtorrent4j inclusi, con [`guix.scm`](guix.scm):

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Su GNU/Hurd, dove Guix non ha OpenJDK, `cosmistream-libre-web` (anch'esso in `guix.scm`) installa la web app con un
launcher `cosmistream-web` per GNU IceCat o Firefox.

Sulle altre distribuzioni libere, usa `CosmiStream-Libre-<version>-portable.tar.gz` come il tarball portabile descritto sopra
(Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Qualsiasi build si avvia come Libre con `-Dcosmistream.libre=true` o
`COSMISTREAM_LIBRE=1`. Su Guix, i componenti aggiuntivi vengono eseguiti nella sandbox bubblewrap con accesso in sola lettura a `/gnu/store`.

### Smart TV: Samsung Tizen e LG webOS (sperimentale)

`tv-app/` è una web app separata per le TV che non possono eseguire app Android, con le stesse sezioni dell'app per Android TV nella
barra in alto: **Home**, **Cerca**, **Documentari**, **Cartoni animati**, **Teatro**, **TV in diretta** (canali gratuiti per paese
da iptv-org), **Libreria** (Continua a guardare più i titoli salvati con *Aggiungi alla Libreria*) e **Impostazioni** (pagine per
Interfaccia, Temi, Riproduzione, Streaming, Componenti aggiuntivi e Informazioni). I profili usano le stesse immagini integrate delle altre
app. Da sola sfoglia cataloghi, componenti aggiuntivi Stremio, stream diretti / debrid e la TV in diretta. Per riprodurre anche torrent,
fonti CloudStream e Kodi, **Teatro** e i siti gratuiti di documentari e cartoni animati, abbinala a CosmiStream su un
computer della stessa rete, come le app TV di Stremio usano un server di streaming:

1. Sul computer, attiva **Impostazioni → Streaming → App TV (Samsung / LG)**. Mostra l'indirizzo da inserire
   (per esempio `192.168.1.20:11475`) e un PIN di abbinamento a 6 cifre, ciascuno con un pulsante *Copia*.
2. Sulla TV, apri **Impostazioni → Streaming** e inserisci quell'indirizzo e quel PIN.

La TV ricorda entrambi e si riconnette all'avvio. Il computer quindi:

- riproduce la fonte torrent o plugin e la trasmette in streaming alla TV; mentre un torrent si avvia, il lettore ne mostra
  l'avanzamento (*Recupero delle informazioni del torrent da 12 peer…*);
- quando l'audio del file lo richiede (un formato che la TV non decodifica, come DTS o TrueHD, oppure la tua lingua
  audio non è la prima traccia), riproduce un'altra traccia o la converte con FFmpeg (il surround resta 5.1) e lascia
  passare il video invariato; vale per i torrent e i link video diretti, mentre i flussi a playlist (HLS / DASH)
  vengono passati così come sono;
- trova le produzioni di Teatro e i siti gratuiti di documentari (ihavenotv) e cartoni animati (SuperCartoons), che il browser della TV
  non riesce a leggere da solo, e consegna alla TV uno stream che può riprodurre;
- inoltra i canali in diretta che bloccano i browser, quando l'app gira in un browser senza HLS integrato (test su un PC).

**Immagine e HDR:** i video vengono riprodotti nel lettore proprio della TV, quindi il suo processore d'immagine (i processori Neural Quantum / Crystal
di Samsung, la serie α di LG) gestisce upscaling, movimento, frequenza dei fotogrammi e HDR, e HDR10 / HLG / Dolby Vision vengono mostrati in HDR.
Uno stream HLS con versioni HDR e SDR riproduce quella HDR su una TV HDR e quella SDR altrimenti. Le fonti riportano
i badge HDR / HDR10+ / DV. Le TV Samsung non possono mostrare il Dolby Vision, quindi lì si ripiega su HDR10: i file Dolby Vision
con base HDR10 (profili 7 / 8, "DV HDR10") vengono riprodotti come HDR10 e sono etichettati così, gli stream HLS usano la loro variante
HDR10, e scegliendo una fonte solo Dolby Vision (profilo 5, che non contiene un'immagine HDR10 e verrebbe riprodotta con
colori viola / verdi) si riproduce invece la migliore copia HDR10 del titolo; queste fonti sono elencate per ultime.
**Impostazioni → Immagine** mostra ciò che la TV comunica.

**Installazione e aggiornamento:**

- **Samsung:** in [TizenBrew](https://github.com/reisxd/TizenBrew), aggiungi il modulo npm **`cosmistream-tv`**. Si
  aggiorna da solo: TizenBrew carica la release più recente ogni volta che avvii CosmiStream.
- **LG (con root, Homebrew Channel):** in *Settings → Extra repositories*, aggiungi
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json`, poi installa
  CosmiStream dall'elenco delle app. Le nuove release compaiono lì come aggiornamenti.
- I file `.wgt` / `.ipk` **installati manualmente** (Tizen CLI, modalità sviluppatore di webOS) non si aggiornano da soli; l'app mostra
  un avviso quando esce una nuova versione.

Consulta [`tv-app/README.md`](tv-app/README.md) per le istruzioni passo passo.

### Aggiornamenti

L'app desktop controlla gli aggiornamenti su CodeFloe all'avvio (Impostazioni → Informazioni) e li installa con **Installa e
riavvia**:

| Build | Come si aggiorna |
| --- | --- |
| AppImage | sostituita sul posto |
| Flatpak | scarica e installa il nuovo bundle |
| Windows `.msi` | esegue il nuovo programma di installazione dopo la chiusura di CosmiStream, poi lo riavvia |
| Windows `.zip` | sostituisce la cartella estratta dopo la chiusura di CosmiStream, poi lo riavvia |
| macOS `.dmg` | sostituisce `CosmiStream.app` dopo la chiusura, poi lo riapre |
| Tarball portabile (BSD, GNU/Hurd, GNU/Linux) | sostituisce la cartella estratta dopo la chiusura di CosmiStream |
| Edizione Libre, pacchetti delle distribuzioni, Guix | nessun aggiornamento automatico: aggiorna tramite il tuo gestore di pacchetti |

Le copie per Windows e macOS **precedenti alla 0.6.5** non possono ancora aggiornarsi da sole: installa la 0.6.5 a mano una volta. Un aggiornamento
viene installato solo dopo che sia la firma Ed25519 del suo file `SHA256SUMS` sia lo SHA-256 del download sono stati verificati.
Gli aggiornamenti Android (telefono e CosmiStream TV) arrivano dal repository F-Droid, da Obtainium o dall'aggiornamento integrato nell'app,
che sceglie l'APK adatto all'app e al processore su cui gira; gli aggiornamenti per le TV Samsung / LG sono descritti
[sopra](#smart-tv-samsung-tizen-e-lg-webos-sperimentale).

## Primi passi

1. **Scegli o crea un profilo.** Ogni profilo ha la propria libreria, cronologia di visione, punti di ripresa e impostazioni.
2. **Aggiungi fonti** in **Componenti aggiuntivi**: installa componenti aggiuntivi di stream da **Impostazioni → Marketplace**, incolla l'URL del manifest di un
   componente aggiuntivo con **Aggiungi componente** oppure collega un server Jellyfin. CosmiStream non include fonti di stream proprie.
3. **Sfoglia** la Home e Scopri, apri un titolo, scegli uno stream e riproducilo.
4. Facoltativamente apri **Impostazioni → Tracker** per accedere a **Trakt** o collegare tracker FOSS self-hosted
   (MediaTracker, Ryot, Yamtrack, Watcharr, webhook), Letterboxd, Simkl o MDBList.

## Guida desktop

### Home, Scopri, Libreria e Calendario

- **Home:** un carosello in evidenza, *Continua a guardare*, *Prossimi* di Trakt, righe Jellyfin (*Continua a guardare*,
  *Prossimi*, *Più recenti in …*), i tuoi *File locali*, **righe di catalogo dai componenti aggiuntivi Stremio installati** e
  cataloghi di tendenza. *Smetti di guardare* (× al passaggio del mouse o clic destro) rimuove un titolo da Continua a guardare / Prossimi.
  Passa all'**interfaccia TV (10-foot)** dalla barra in alto, da Impostazioni → Interfaccia o con **Ctrl+Shift+T** per un layout cinema
  dedicato in stile Netflix/Prime, con una barra di icone espandibile a sinistra, la riga numerata Top 10 di oggi e un'anteprima
  dal vivo in evidenza al passaggio del mouse o alla selezione.
- **Scopri:** filtra per Tutti / Film / Serie e genere, ordina per Recenti / Titolo / Valutazione / Anno e nascondi
  i titoli già visti. Anche i risultati di ricerca di Jellyfin compaiono qui.
- **Libreria:** i tuoi titoli salvati **e** la tua cronologia di visione completa da Trakt, dai tracker alternativi e dalla
  riproduzione locale (tenuta separata dalla lista Da guardare, così la sincronizzazione bidirezionale della lista non vi riversa mai la cronologia).
  Include un menu a tendina **Tipo** (Tutti, Film, Serie, Scaricati) e un filtro per stato:
  - **Tutti:** i titoli salvati nella Libreria più tutta la cronologia di visione sincronizzata,
  - **Cronologia:** ogni film e serie visti da Trakt, dai tracker collegati e dalla cronologia locale, ordinati dal più
    recente,
  - **Visto:** segnati come visti, oppure serie di cui è stato visto ogni episodio,
  - **Non visto:** titoli non visti nella tua Libreria salvata,
  - **Nuove uscite:** serie con un episodio non visto degli ultimi 30 giorni e film non visti di quest'anno o
    dell'anno scorso.
- **Calendario:** una griglia mensile con le locandine delle uscite nei giorni di messa in onda e gli episodi del giorno selezionato sulla destra.
  Segue le serie nella tua Libreria, i titoli in Continua a guardare e ogni serie di cui hai visto almeno un
  episodio (per esempio tramite la cronologia di Trakt).

### Franchise

**Franchise** nella barra laterale mostra una scheda per ogni franchise (con logo e immagini e il numero di serie e film).
La pagina di un franchise contiene il suo riepilogo, un link alla sua wiki dei fan (Memory Alpha, Wookieepedia, …) e righe di
**Serie**, **Film**, **Documentari**, **Produzioni dei fan** e **Featurette**, ciascuna con *Vedi tutto*; Indietro
da un titolo riporta alla pagina del franchise o alla griglia da cui sei arrivato. I titoli provengono da Wikidata più elenchi
verificati a mano (fan film, documentari, i film del MonsterVerse che Wikidata classifica sotto la loro serie, la miniserie
e le webisodi di Battlestar Galactica). Le produzioni senza una pagina IMDb hanno righe proprie e vengono riprodotte da dove
i loro autori le pubblicano: **Axanar** (Internet Archive), il **Roddenberry Archive** e *Inside the Roddenberry
Archive* (YouTube).

### Pagine dei titoli e stream

La pagina di un titolo mostra logo, anno, durata, classificazione per età, valutazione IMDb, generi, trama e cast, più stagioni ed
episodi per le serie (con badge di visione e di avanzamento). Il pannello degli stream elenca ciò che i tuoi componenti aggiuntivi, i torrent e
Jellyfin restituiscono per il titolo o l'episodio; premi **D** su uno stream selezionato (o il pulsante di download) per scaricarlo.
Gli stream di un titolo vengono conservati per mezz'ora, anche su disco, e i risultati dei plugin CloudStream per 15 minuti, così
riaprendo un titolo (o tornando dal lettore) compaiono subito invece di interrogare di nuovo ogni fonte.
Le voci dei componenti aggiuntivi che sono elenchi di titoli (come *Books* o *Comics* di Based On) si aprono come griglia di locandine di quei
titoli, ognuno dei quali apre la propria pagina.
Se hai caricato ZIP di componenti aggiuntivi o repository Kodi, compaiono in cima al pannello Fonti sotto
**Componenti aggiuntivi Kodi** e si aprono direttamente dentro CosmiStream (sfoglia i repository, installa plugin e dipendenze Python,
naviga tra le cartelle e riproduci gli stream risolti direttamente nel lettore mpv integrato di CosmiStream).
**Segna come visto**, il menu ⋯ e il clic destro offrono visto / non visto, libreria e sostituzioni dei metadati per titolo.

Sotto i trailer, **Featurette** raccoglie in una riga i contenuti dietro le quinte del titolo,
le scene eliminate e gli errori sul set: quelli di TMDB, una ricerca su YouTube, i file extra restituiti dai tuoi componenti aggiuntivi di stream e,
con la ricerca negli indici torrent attiva, le release di extra degli indici torrent (prime nella riga, sullo sfondo del titolo). L'abbinamento
è rigoroso: il nome del titolo deve comparire a sé nel nome del video ("Star Trek: The Next Generation"
non è "Star Trek"), gli extra di un film devono riportarne l'anno, e loop musicali, pubblicità, elenchi di curiosità, clickbait, fumetti
e release sotto i 10 MB vengono esclusi. Le fonti dei siti video seguono la stessa cura: quando altri film condividono un titolo
(*Macbeth*, *Dune*), un caricamento deve riportare l'anno per essere preso in considerazione.

### Il lettore

mpv si incorpora dentro la finestra di CosmiStream su X11/XWayland o gira come finestra Wayland nativa (con scaling
frazionario, VRR e HDR di Wayland); in entrambe le modalità CosmiStream controlla la riproduzione tramite JSON IPC. I controlli flottanti
mostrano il titolo in alto e, nella barra inferiore, la barra di avanzamento, i comandi di trasporto, la velocità, il volume, **Stream** (dettagli dello stream
e peer del torrent), **Guarda insieme**, **Canali** (TV in diretta), sottotitoli / tracce audio, screenshot e
schermo intero. I controlli si nascondono dopo tre secondi senza movimenti del mouse e ricompaiono quando muovi il mouse.
Di default sono schede opache. **Impostazioni → Lettore → Stile dei controlli → Traslucido** li rende trasparenti: su
Windows e macOS ogni scheda viene disegnata trasparente; su GNU/Linux e sui BSD (X11 e Wayland) sono di vetro smerigliato
come il pannello di KDE Plasma, con l'intera finestra dei controlli leggermente trasparente e ciò che sta dietro le schede sfocato da
KWin (gli altri compositor non applicano la sfocatura). Una finestra con trasparenza per pixel, come fa Windows, non viene mostrata sopra il
video da KWin, ed è per questo che su Linux si procede diversamente.

| Tasto | Azione | Tasto | Azione |
| --- | --- | --- | --- |
| Space / K | Riproduci / pausa | F | Schermo intero |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Volume | M | Disattiva audio |
| C / A | Cambia sottotitoli / audio | Z / X | Ritardo sottotitoli −/+ 0.1 s |
| [ / ] | Più lento / più veloce | S | Screenshot |
| I | Salta intro | T | Pannello tracce |
| PgUp / PgDn | Capitolo successivo / precedente (TV in diretta: canale) | N / P | Canale successivo / precedente |
| G | Guida canali (TV in diretta) | L | Vai alla diretta (timeshift) |
| Esc, Backspace, Alt+← | Indietro | | |

- **Tracce:** sottotitoli (incluso Disattivati), tracce audio e video con lingua, codec, canali e risoluzione;
  ritardo di sottotitoli e audio; velocità.
- **Sottotitoli online:** da OpenSubtitles v3 e dai componenti aggiuntivi di sottotitoli installati, nelle tue lingue preferite
  (Impostazioni → Sottotitoli), caricati automaticamente quando lo stream non ne ha nella tua lingua. Alla ricerca viene indicato
  quale file è in riproduzione (nome e dimensione del file di un torrent, o il nome del file in un URL di stream) e i sottotitoli fatti per
  quella release (sorgente, risoluzione, codec e gruppo) vengono per primi; un file scaricato viene abbinato anche tramite il suo hash.
  La traccia di sottotitoli del file stesso in una lingua preferita viene scelta automaticamente.
- **Sottotitoli sopra i controlli:** mentre i controlli del lettore coprono la parte inferiore dell'immagine, i sottotitoli si spostano
  sopra di essi e tornano giù quando i controlli si nascondono (desktop e Android con mpv o ExoPlayer, e l'app TV).
- **Ritardo dei sottotitoli** (Z / X): viene ricordato per ogni titolo e file e reimpostato alla riproduzione successiva.
- **Salto di intro / riassunto / titoli di coda:** timestamp della community da IntroDB, AniSkip (anime) e TheIntroDB, con
  ripiego sui capitoli incorporati; per ogni tipo di segmento si può chiedere, saltare automaticamente o disattivare (Impostazioni → Lettore).
- **Prossimi:** una scheda con conto alla rovescia per l'episodio successivo, con *Riproduci ora* / *Annulla*.
- **Torrent:** overlay di buffering animato in stile Stremio (anelli pulsanti concentrici, arco di avanzamento orbitale,
  titolo "respirante" e peer / seed / velocità / % in tempo reale) più lo stato dei peer in tempo reale nel lettore (segnale, peer / seed,
  sciame, velocità ↓ / ↑, avanzamento, disponibilità).
- **HDR e upscaling su GPU:** passthrough nativo di HDR10 / HLG / Dolby Vision, ripiego su HDR10 o tone mapping in SDR
  (Impostazioni → Lettore → Criterio di negoziazione HDR), più **shader di upscaling GLSL** con un clic (NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX) e un hook opzionale
  **VapourSynth personalizzato / NVIDIA RTX VSR (`.vpy`)** su GNU/Linux.
- **Regolazione di streaming e torrent:** Impostazioni → Streaming configura il budget della cache di lettura anticipata su disco e di mpv, il
  profilo peer di libtorrent (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), la mappatura delle porte del router e il profilo di decodifica / transcodifica,
  e mostra lo stato Online/Offline dei server di streaming di Stremio.
- **Quale lettore:** Impostazioni → Lettore → *Lettore video* sceglie tra **Integrato (mpv)** (predefinito, con ripiego su VLC),
  **Integrato (VLC)** o un **Lettore esterno** (mpv, [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna o un comando personalizzato con `{url}` e
  `{title}`). I lettori integrati mantengono i controlli, lo scrobbling su Trakt, la ripresa e Prossimi; i lettori esterni ricevono
  solo lo stream (mpv riceve anche il titolo, la posizione di ripresa, i sottotitoli, l'aspetto e le lingue dei sottotitoli e
  gli header di autenticazione; VLC le lingue dei sottotitoli). Nel Flatpak il
  lettore esterno gira sul sistema host.

### TV in diretta e IPTV

**TV in diretta** elenca i canali gratuiti per **Paesi** e **Categorie** (elenchi di iptv-org), i tuoi **Preferiti**,
**Pluto TV** e **La mia playlist** per gli URL delle tue playlist M3U / M3U8, i **file locali `.m3u` / `.m3u8`
caricati** (*Carica M3U*) e l'EPG XMLTV (semplice o compresso con gzip, letto in streaming durante l'analisi, così funzionano anche guide
di più giorni da diverse centinaia di MB). *Aggiungi URL dello stream* riproduce qualsiasi stream in diretta. I canali con blocco geografico e quelli a orario
parziale possono essere nascosti. Nel lettore, gli stream in diretta supportano il timeshift (*GO LIVE* / **L**), lo zapping tra canali (**N / P**,
**PgUp / PgDn**) e la guida dei canali (**G**). CosmiStream non include elenchi di canali né credenziali di provider.

- **Xtream Codes:** accedi con il server, il nome utente e la password del tuo provider. I canali in diretta e la
  guida TV propria del provider vengono caricati dalla sua API.
- **Portali Stalker / Ministra** (middleware per set-top box MAG): accedi con l'indirizzo del portale e l'indirizzo MAC
  registrato dal tuo provider. I canali arrivano con i loro generi, ID della guida e loghi.
- **Catch-up:** quando il provider conserva un archivio, il palinsesto di un canale elenca i programmi già andati in onda
  con **Guarda**, e quello in onda ora con **Dall'inizio**. Funziona per le playlist M3U con gli attributi `catchup` /
  `catchup-source` / `catchup-days` (modalità default, append, shift e Flussonic) e per i canali Xtream Codes
  che il provider archivia.
- **Registrazione** (desktop e telefoni / tablet Android):
  - **Registra** nel lettore della diretta su desktop e nel palinsesto di ogni canale (**Registra…** sui telefoni) offre: il
    programma in onda ora (fino al termine), il successivo, 30 minuti, 1 o 2 ore, finché non la interrompi (al massimo 6 ore),
    oppure **Programma…** con un orario di inizio e una durata a tua scelta. Le registrazioni programmate si avviano e si interrompono da sole mentre
    l'app è in esecuzione.
  - **Salva** scarica un programma catch-up dall'archivio.
  - **Registrazioni** (nell'intestazione di TV in diretta su desktop, un riquadro tra le fonti sui telefoni) elenca quelle in corso,
    quelle programmate e quelle salvate, anche delle sessioni precedenti, con Interrompi, Riproduci e (su desktop) Elimina. Mentre è in corso
    una registrazione, il pulsante su desktop mostra un contatore rosso **● REC**.
  - Gli stream semplici vengono copiati così come arrivano; gli HLS vengono seguiti dalla qualità migliore, con decrittazione AES-128.
  - I file vanno in `Videos/CosmiStream/Recordings` su desktop e in `Movies/CosmiStream` su Android 10+.
  - L'app per Android TV non ha la registrazione: nei test su un box di classe H618 rendeva lo scorrimento scattoso. La TV mantiene
    la visione in catch-up.

### YouTube

Una pagina YouTube in stile LibreTube senza account Google: **Iscrizioni** (il feed RSS pubblico di ogni canale, salvato
in locale), **Popolari**, **Guarda più tardi**, **Cronologia** e **Canali**, dove puoi importare le iscrizioni da
NewPipe, LibreTube o Google Takeout. I video vengono riprodotti nel lettore integrato tramite yt-dlp, con salto dei segmenti
SponsorBlock, conteggi di Return YouTube Dislike e una qualità preferita (Impostazioni → YouTube).

### Guarda insieme

Guarda film, serie e TV in diretta in sincronia con gli amici su GNU/Linux, Android e Android TV tramite il protocollo
**Syncplay**. Imposta un server (quello pubblico `syncplay.pl:8999` o il tuo), un nome della stanza (*Casuale* ne crea uno,
*Copia* lo condivide), un nome visualizzato e una password facoltativa nella pagina **Guarda insieme**, oppure entra dal
pulsante *Guarda insieme* del lettore. *Accesso automatico alla riproduzione* si collega alla stanza ogni volta che avvii un video.
La connessione passa a TLS quando il server lo supporta (`syncplay.pl` lo fa), e **Nascondi ciò che sto
guardando** invia un titolo generico al posto di quello reale. Viene condiviso solo il nome del file, mai un URL o un percorso completo.

### Download e file locali

- **Download:** stream HTTP(S) diretti e torrent dalle pagine dei titoli, e film / episodi di Jellyfin. La
  pagina Download mostra avanzamento, dimensione, velocità, tempo stimato e peer, con Pausa / Riprendi, Annulla, Elimina file, Apri cartella,
  Riproduci e *Riproduci durante il download* per i torrent. I download HTTP procedono due alla volta, riprendono dopo un riavvio e
  prima verificano lo spazio libero. *Seed dopo il download* (Impostazioni → Download, disattivato di default) fa il seeding dei torrent
  completati finché CosmiStream non viene chiuso. I file vanno in `$XDG_VIDEOS_DIR/CosmiStream` (o `~/Videos/CosmiStream`).
- **File locali:** riproduci MKV / MP4 / WebM / AVI / MOV / TS / FLAC e altro tramite *Apri file…* (**Ctrl+O**), trascinamento (una
  cartella viene riprodotta come playlist), incollando un percorso o un URL `file://` in *Cerca o incolla un link*, oppure con
  `cosmistream /path/movie.mkv`. I sottotitoli accanto al video con lo stesso nome base vengono caricati automaticamente. La riga
  *File locali* della Home conserva i 12 file più recenti con le loro posizioni di ripresa.

### Componenti aggiuntivi, Marketplace e Fonti web

- **Componenti aggiuntivi** elenca i componenti aggiuntivi Stremio installati, i componenti aggiuntivi Kodi caricati da ZIP (attiva / disattiva / **Installa in Kodi**
  in `~/.kodi/addons/` / rimuovi) e le integrazioni incorporate. **Aggiungi componente** installa qualsiasi componente aggiuntivo compatibile con Stremio
  dal suo URL del manifest, e **Carica ZIP Kodi** importa file `.zip` locali di componenti aggiuntivi o repository Kodi.
  CosmiStream supporta anche i link nativi `stremio://` (con registrazione come gestore predefinito in un clic in
  Impostazioni → Fonti e componenti aggiuntivi su GNU/Linux), così i pulsanti *Install* sui siti dei componenti aggiuntivi si aprono direttamente in CosmiStream.
  I cataloghi sfogliabili dei componenti aggiuntivi Stremio attivi compaiono automaticamente come righe nella Home.
- **Impostazioni → Marketplace** sfoglia i componenti aggiuntivi della community da [stremio-addons.net](https://stremio-addons.net/),
  la collezione ufficiale di Stremio, il **repository ufficiale Omega di Kodi** e qualsiasi **ZIP di repository Kodi caricato**:
  ricerca, un filtro per tipo (Tutti, Kodi, Stream, Cataloghi, Sottotitoli, Film, Serie, TV, Anime), vista a griglia o a elenco,
  **Carica ZIP Kodi**, **Installa / Disinstalla**, **Configura** (Stremio) e **Apri su Kodi.tv / Scarica ZIP**
  (Kodi). Il catalogo resta in cache per 12 ore (*Aggiorna* lo ricarica).
- **Fonti web** (Componenti aggiuntivi → Fonti web) è un elenco configurabile di siti web con media gratuiti: voci
  integrate per [IHavenoTV](https://ihavenotv.com/) (documentari), [Famelack](https://famelack.com/) (TV in diretta,
  radio, webcam), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) e
  [supercartoons.net](https://supercartoons.net/), più le tue fonti HTTPS (*Aggiungi fonte web*).
- La ricerca facoltativa negli indici torrent pubblici (Bitsearch, BT4G; Impostazioni → Streaming, desktop) è isolata dietro un proprio
  provider; i suoi errori non influiscono mai sulle altre riproduzioni. I risultati compaiono come fonti a sé nel selettore delle fonti.

### Jellyfin, Emby e Silo

La stessa integrazione funziona con i server **Jellyfin**, **Emby** e **Silo** (condividono l'API di Jellyfin; il tipo di
server viene rilevato da `/System/Info/Public` e il percorso base `/emby` di Emby viene gestito). Accedi da **Impostazioni →
Integrazioni → Server Jellyfin / Emby / Silo** su desktop o da **Impostazioni → Jellyfin / Emby / Silo** su Android (gli indirizzi
LAN come `192.168.1.10:8096` funzionano; un URL `/web/…` incollato viene accorciato). La Home mostra le righe *Continua a guardare*, *Prossimi* e *Più recenti* del server; la Libreria elenca le sue librerie.
La riproduzione usa la riproduzione diretta (gli header di autenticazione arrivano a mpv tramite IPC, mai dalla riga di comando), ripiega sulla
transcodifica HLS del server e offre un menu Qualità (Originale, 20 … 1 Mbps) che mantiene la posizione e le tracce scelte, più
sottotitoli esterni, ripresa, segnalazione dell'avanzamento e Prossimi. La musica viene riprodotta come coda audio, le foto si aprono in un
visualizzatore a schermo intero e i libri vengono scaricati e aperti nell'app predefinita. Viene salvato solo il token di accesso
(`jellyfin.properties`, modalità 600); la tua password non viene mai salvata.

### Trakt e tracker di visione

Tutti i tracker di visione si trovano insieme in **Impostazioni → Tracker**, con una panoramica unificata **Sincronizza tutto ora**. La cronologia
sincronizzata confluisce direttamente nella Libreria e la riproduzione viene inviata come scrobble a ogni tracker collegato:

- **Trakt:** l'accesso apre trakt.tv nel browser (PKCE, nessun segreto necessario; flusso con QR / codice su Android TV);
  approva CosmiStream lì e torna nell'app. Ogni parte può essere attivata o disattivata: **Scrobbling** (riproduzione / pausa /
  stop da stream dei componenti aggiuntivi, download e Jellyfin), **Cronologia visti** (bidirezionale, con tutti i titoli visti
  visibili nella Libreria), **Lista e Libreria** (bidirezionale) e **Prossimi nella Home**. Puoi anche registrare la tua
  app API di Trakt. CosmiStream usa Trakt ma non è approvato né certificato da Trakt.
- **Tracker FOSS e self-hosted:** **MediaTracker** (MIT: cronologia completa, invio di lista Da guardare e titoli visti), **Ryot**
  (GPL-3.0: scrobbling tramite webhook sink di Jellyfin + recupero facoltativo della cronologia via GraphQL), **Yamtrack** (AGPL-3.0: scrobbling tramite
  webhook di Jellyfin), **Watcharr** (MIT: autenticazione JWT + recupero di visti/pianificati) e **Webhook di scrobbling personalizzato**
  (Jellyfin Webhook o JSON di CosmiStream per Home Assistant, n8n o qualsiasi ricevitore self-hosted).
- **Tracker cloud:** **Letterboxd** (sincronizzazione del feed RSS pubblico del diario per nome utente + importazione CSV di `watched.csv`,
  `diary.csv` e `watchlist.csv` su desktop), **Simkl** (OAuth con PIN / token, cronologia di film, serie TV e anime,
  lista Da guardare e scrobbling) e **MDBList** (chiave API personale, sincronizzazione di cronologia visti e lista Da guardare).
- **Anime: AniList e MyAnimeList:** accedi da **Impostazioni → Tracker → Anime**. Il browser
  torna a CosmiStream, oppure incolli l'indirizzo che mostra. Quando hai visto l'80 % di un episodio o
  film anime, il suo avanzamento nella tua lista sale (mai scende), e l'ultimo episodio lo segna come completato. CosmiStream
  trova la voce giusta cercando l'ID IMDb del titolo nella mappatura aperta [ARM](https://arm.haglund.dev).
  I titoli che non sono anime non hanno una voce lì, quindi per loro non viene inviato nulla.

Le credenziali vengono salvate in forma privata (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`, modalità 600
su desktop; escluse dai backup di Android).

### Riferimento delle impostazioni

Le Impostazioni hanno un'intestazione del profilo, una casella **Cerca nelle impostazioni** (Invio apre il primo risultato) e queste sezioni:

| Gruppo | Sezione | Contenuto |
| --- | --- | --- |
| Preferenze | **Interfaccia** | Lingua dell'app (rilevata automaticamente dal dispositivo tra 14 lingue), modalità interfaccia (Desktop / TV 10-foot), zoom dell'interfaccia, dimensione del testo, disposizione della navigazione (barra laterale / barra in alto), barra del titolo di CosmiStream (GNU/Linux, BSD, GNU/Hurd; dopo un riavvio), privacy |
| | **Lettore** | Scelta del lettore video e della finestra (incorporata in X11/XWayland, Wayland nativo HDR/VRR o finestra separata), opzioni di riproduzione (audio surround, decodifica hardware, pausa alla riduzione a icona), opzioni dell'app desktop, salto dei segmenti (intro/riassunto/titoli di coda), conto alla rovescia di Prossimi, criterio HDR, stile dei controlli, shader di upscaling GLSL e VapourSynth (`.vpy`) |
| | **Streaming** | Dimensione della cache, profilo peer di libtorrent (Default / Soft / Fast / Ultra Fast / Custom), mappatura delle porte del router, profilo di transcodifica e verifica dello stato dei server di streaming di Stremio |
| | **Sottotitoli** | Lingue preferite, caricamento automatico, fonti dei sottotitoli |
| | **Metadati** | Fonti (Cinemeta; TMDB con una chiave), lingua (per impostazione predefinita quella del dispositivo), chiavi API |
| | **Sincronizzazione e valutazioni** | Fonti delle valutazioni (MDBList, valutazioni degli episodi), scorciatoia per i Tracker |
| Integrazioni | **Fonti e componenti aggiuntivi** | Panoramica dei provider collegati, registrazione come gestore predefinito di `stremio://`, gestione dei componenti aggiuntivi |
| | **Jellyfin** · **Tracker** · **YouTube** | Accesso e opzioni per Jellyfin, Trakt + tracker FOSS/cloud e YouTube |
| Questo dispositivo | **Download** | Cartella di download, seeding, cronologia dei file locali |
| | **Informazioni** | Versione, controllo degli aggiornamenti, backup automatico, esportazione / ripristino, codice sorgente e feedback |
| Account | **Gestisci profili** | Riquadri dei profili (cambia / modifica), aggiunta di un profilo, nome e immagine, selettore del profilo |
| CosmiStream | **Temi** | 10 temi integrati, temi personalizzati, importazione / esportazione JSON |
| | **Marketplace** | Catalogo dei componenti aggiuntivi della community |

**Zoom dell'interfaccia e dimensione del testo.** Java su X11 può scalare solo finestre intere e solo per numeri interi, quindi CosmiStream si
ridimensiona da solo. **Zoom interfaccia** (80–200 %) scala testo, icone e spaziature; **Auto** segue la scala del desktop (per
esempio, KDE Plasma al 150 % dà 135 %) o la risoluzione dello schermo. **Dimensione del testo** (100–175 %) ingrandisce il testo
in aggiunta allo zoom. Entrambe si applicano dopo un riavvio.

**Profili e immagini.** Ogni profilo può usare un'immagine integrata, una tua foto (ritaglio quadrato) o la sua iniziale su
uno sfondo colorato. I profili esistono solo su questo dispositivo.

**Temi.** Event Horizon (predefinito), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian e Cosmic Light, più i tuoi temi (crea, importa o esporta palette JSON).

**Metadati.** Titoli, trame e immagini provengono da Cinemeta (con locandine e sfondi di metahub). Con una chiave
TMDB, TMDB aggiunge il cast completo con foto, trailer e biografie nella lingua dei metadati; MDBList (con una chiave) e
Rotten Tomatoes aggiungono le valutazioni IMDb / RT / Metacritic.

**Backup e ripristino e selettore di file.** Impostazioni → Informazioni esporta profili, libreria, stato di visione, temi, componenti aggiuntivi
e impostazioni in un file JSON portabile, ripristina i backup creati su desktop o Android e conserva fino a cinque istantanee
locali automatiche (giornaliere, settimanali o a ogni avvio). Dalla 0.3.7 i backup contengono anche i tuoi **repository
e plugin CloudStream** e i **componenti aggiuntivi Kodi** (gli ZIP fino a 16 MB vengono incorporati; quelli più grandi installati da repository vengono scaricati di nuovo).
Poiché i componenti aggiuntivi eseguono codice, il ripristino elenca ogni plugin e componente aggiuntivo con il relativo host di download e installa solo
quelli che lasci spuntati; le impostazioni che eseguono comandi o script (comando del lettore personalizzato, script VapourSynth) non vengono mai
ripristinate. I backup contengono gli URL dei tuoi componenti aggiuntivi (che spesso includono chiavi debrid) e gli accessi IPTV, quindi tienili privati. Le finestre di dialogo desktop per aprire / salvare / caricare file sono quelle del sistema (il portale XDG su Linux, BSD e nel Flatpak; quelle native su Windows e macOS); in modalità TV, o senza portale, si usa il selettore di CosmiStream coerente con il tema (barra laterale Risorse, ricerca con
filtro in tempo reale e trascinamento); su Android, CosmiStream usa il selettore di file di sistema quando è disponibile e
ripiega automaticamente sul proprio selettore di file integrato (con Risorse, archiviazione USB/SD e accesso a MediaStore) sui
box Android TV e sui dispositivi minimali privi di un selettore locale.

## Android e Android TV

Richiede **Android 8.0 (API 26) o successivo** (usa libmpv incorporata con ripiego automatico su libVLC).
Impostazioni → Riproduzione → *Motore del lettore* può anche affidare ogni
video a [Just Player](https://github.com/moneytoo/Player), una buona scelta per il Dolby Vision sui dispositivi compatibili
(i file Profile 7 vengono riprodotti come Profile 8.1 senza l'enhancement layer; i risultati dipendono dall'hardware del dispositivo).
CosmiStream passa il titolo, la posizione di partenza e lo stream (tramite un relay locale quando servono header della richiesta) e
rilegge la posizione di arresto, così ripresa, segni di visione e Continua a guardare continuano a funzionare. È disponibile anche nel
foglio *Condividi e trasmetti* del lettore come *Apri in Just Player*.

**Dolby Vision e HDR10+, nell'app.** Gli stream DV / HDR10+ vengono riprodotti nel lettore proprio di CosmiStream (stessi controlli, tracce,
ripresa, salto dell'intro e Prossimi). Su desktop il motore è mpv con libplacebo (`gpu-next`): applica l'RPU Dolby
Vision (rimodellamento IPT del profilo 5, profilo 7 con l'intero enhancement layer, profilo 8) e i metadati HDR10+, con
tone mapping dinamico fotogramma per fotogramma. Il Dolby Vision viene riconosciuto dal nome dello stream e dal file stesso (mpv riporta
il profilo DoVi, mostrato nel pannello Stream del lettore). Impostazioni → Lettore → *Modalità Dolby Vision e HDR10+* lo disattiva.
Il Flatpak include mpv 0.42 con FFmpeg 9.1 e libplacebo; l'AppImage usa l'mpv del sistema (serve la 0.36+ per il
Dolby Vision). Su Android, un motore ExoPlayer (Media3) integrato nell'app usa il decoder hardware Dolby Vision del dispositivo, oppure
si può usare Just Player come app esterna.

L'app Android copre le stesse funzioni: Home (incluse le **righe di catalogo dei componenti aggiuntivi installati**), Scopri, Libreria
(con i filtri `All | History | Watchlist` che mostrano la cronologia di visione completa di Trakt e dei tracker), Calendario, pagine dei titoli con
stream, il lettore mpv/libVLC (tracce, sottotitoli online, salto di intro / riassunto / titoli di coda, conto alla rovescia di Prossimi,
SponsorBlock, criterio HDR, **tutti i 18 shader di upscaling GLSL**: NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS,
Anime4K, FSRCNNX, e buffering animato dei torrent in stile Stremio), componenti aggiuntivi compatibili con Stremio (con gestione nativa dei link
`stremio://`), **repository CloudStream e plugin `.cs3`** (eseguiti in modo nativo tramite DexClassLoader,
con risoluzione delle verifiche Cloudflare in WebView e aggiramento del filtro SNI), **Marketplace della community e di Kodi** più **Carica ZIP Kodi**,
torrent (con stato del server in **Impostazioni → Streaming**, dimensione della cache, profili torrent e opzioni di transcodifica),
Jellyfin, TV in diretta (con **caricamento di M3U/M3U8 locali e di EPG XMLTV**) e Pluto TV, episodi ufficiali di YouTube (tramite
NewPipeExtractor) e una pagina YouTube, **Impostazioni → Tracker** unificato (Trakt, MediaTracker, Ryot, Yamtrack,
Watcharr, webhook personalizzato, Letterboxd, Simkl, MDBList), Guarda insieme, rilevamento automatico della lingua del dispositivo tra
14 lingue, un selettore di file Android integrato come ripiego sui dispositivi senza un selettore di sistema locale, profili con
immagini integrate, backup e **Fonti** (Fonti web). Le Impostazioni corrispondono a quelle desktop, con ricerca, schede raggruppate e
una divisione a due riquadri su tablet e TV. Android TV usa un'**interfaccia TV cinema** dedicata (barra a sinistra con icone ed etichette per
**Home**, **Scopri**, **Documentari**, **Teatro**, **Cartoni animati**, **Franchise**, **TV in diretta**, **Libreria** e **Impostazioni**,
anelli di focus a doppio contrasto in stile Stremio,
hero a tutto schermo con anteprima dal vivo dell'elemento selezionato, riga Top 10 di oggi, schede 16:9 di Continua a guardare con didascalie pulite
su 2 righe), pubblica un **canale CosmiStream nella schermata Home** e voci **Play Next** ("Sıradakine geç") di Continua a guardare
direttamente nel launcher di Android TV, e si registra correttamente con i distributori **UnifiedPush** (**Sunup**,
ntfy, NextPush) per le notifiche delle uscite dal tuo
[notificatore self-hosted](#notificatore-self-hosted-nuovi-episodi-e-uscite). Non servono servizi Google.

### CosmiStream TV (app per Android TV)

**CosmiStream TV** è un APK separato della stessa app, pensato per i box Android TV / Google TV e le smart TV
(`app.cosmistream.android.tv`, quindi si installa accanto all'app per telefono e mantiene le proprie impostazioni). Scaricalo dal
[repository F-Droid di Barış](#installazione), da [Obtainium](#installazione) o dalla pagina delle release (`CosmiStream-TV-<version>-arm64.apk`
per i box a 64 bit, `…-armv7.apk` per quelli più vecchi a 32 bit, `…-x86_64.apk` / `…-x86.apk` per i box Intel). Il suo aggiornamento
integrato installa sempre e solo l'APK TV per il processore del box. Cosa fa di diverso rispetto all'app per telefono:

- **Sempre il layout TV 10-foot**, su qualsiasi dispositivo, con la barra per il D-pad descritta sopra.
- **Qualità dell'immagine, come la intende la TV.** *Impostazioni → Pipeline video e HDR → Elaborazione immagine TV* (attiva di default) riproduce
  ogni video tramite il decoder hardware proprio della TV direttamente sul suo piano video, così il processore d'immagine del televisore
  lavora al massimo: **Sony Cognitive Processor XR / X1** (XR upscaling, XR Contrast, XR Motion Clarity),
  LG α, Samsung, Philips, TCL e altri. In questo caso gli shader GLSL non vengono usati. Se un file non può essere riprodotto così, il
  lettore ripiega da solo su mpv / libVLC. I canali della TV in diretta restano su mpv (formati IPTV, zapping veloce).
- **HDR nativo.** HDR10, HLG, Dolby Vision e HDR10+ portano la TV in modalità HDR con i metadati propri dello stream.
  Questo vale anche per i video HDR di YouTube (VP9.2 / AV1 a 10 bit), che vengono scelti solo quando lo schermo dichiara il supporto HDR. Su uno
  schermo SDR, o con *Criterio di negoziazione HDR* impostato su TONE_MAP / FORCE_SDR, l'HDR viene convertito con tone mapping da mpv. (L'app per
  telefono lo fa solo con il criterio impostato su PASSTHROUGH; con AUTO mantiene mpv e i suoi shader.)
- **Adattamento della frequenza dei fotogrammi** (attivo di default): lo schermo passa alla frequenza dei fotogrammi del video (23.976 / 24 / 25 / 50 /
  59.94 / 60 Hz), così i film vengono riprodotti senza il judder 3:2. Torna alla modalità normale quando il lettore si chiude.
- **Torrent più veloci:** il profilo peer *Fast* di default, e il Wi-Fi mantenuto in modalità ad alte prestazioni / bassa latenza
  mentre un torrent è in streaming (i box TV risparmiano energia sul Wi-Fi in modo aggressivo). Una connessione via cavo e, se il router
  lo consente, *Impostazioni → Streaming → Apri le porte del router* aiutano più di tutto.
- **Integrazione propria con il launcher:** i canali della schermata Home, Play Next e i riquadri dei canali in diretta aprono sempre
  CosmiStream TV, anche con l'app per telefono installata sullo stesso dispositivo.
- **Selettore di file adatto al telecomando:** l'apertura di file M3U / XMLTV, ZIP di componenti aggiuntivi, backup e immagini usa sempre
  il selettore per D-pad di CosmiStream (unità USB, Download, Film…) invece di quello di sistema pensato per il touch.
- **Leggera sui box poco potenti:** una Home leanback le cui righe costruiscono solo le schede visibili sullo schermo, immagini a 16 bit, nessuna
  animazione dei banner né cambi temporizzati dello sfondo, buffer di riproduzione dimensionati sulla RAM del box, mpv avviato solo quando un video ne ha bisogno
  e chiuso fuori dal thread dell'interfaccia (nessun blocco quando si esce da un video o dall'app), e formati YouTube limitati a quelli che
  il box decodifica in hardware (H.264 sui box senza VP9 / AV1). L'app TV non ha download né registrazione della
  TV in diretta (entrambe sono funzioni per telefono / tablet); la visione in catch-up funziona.
- **YouTube nel lettore principale:** video di YouTube, trailer e canali in diretta di YouTube si aprono nel lettore proprio di
  CosmiStream, con ripresa e SponsorBlock.
- **Canali del launcher sempre aggiornati:** canali Popolari / In arrivo / Libreria, e un canale **TV in diretta** con i tuoi
  canali preferiti (iptv-org, Famelack, Pluto TV…) con i loro loghi, che riproduce il canale in diretta sul riquadro quando è
  selezionato. I canali usano l'icona dell'app scelta in *Impostazioni → Temi → Icona dell'app*.

## File e privacy

CosmiStream non ha account, pubblicità, analisi statistiche né telemetria. Su GNU/Linux tutto si trova in
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (il Flatpak usa la propria directory di configurazione in sandbox):

| File / cartella | Contenuto |
| --- | --- |
| `profiles.txt`, `avatars/` | Nomi e immagini dei profili |
| `playback.properties` | Impostazioni dell'app e del lettore (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Libreria e segni di visione |
| `addons.txt`, `addons/` | Componenti aggiuntivi Stremio installati e relativi manifest in cache |
| `kodi-addons.json`, `kodi-addons/` | Archivi ZIP caricati di componenti aggiuntivi e repository Kodi |
| `trakt.properties`, `trakt_state.json` | Token di Trakt (modalità 600) e stato di sincronizzazione / cronologia |
| `trackers.properties`, `trackers_state.json` | Token / chiavi dei tracker alternativi (modalità 600) e cronologia in cache |
| `jellyfin.properties` | Server Jellyfin e token di accesso (modalità 600) |
| `youtube.json` | Iscrizioni YouTube, Guarda più tardi, cronologia |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Preferiti della TV in diretta e playlist M3U caricata |
| `web_sources.txt` | Le tue Fonti web |
| `downloads.json`, `local_media.json` | Elenco dei download e cronologia dei file locali |
| `themes/` | Temi personalizzati |
| `backups/` | Backup automatici |
| `marketplace-*.json`, `marketplace-kodi.xml` | Cache del catalogo del Marketplace (Stremio e Kodi) |

Su desktop la cartella di configurazione è privata per il tuo utente (modalità 700) e i file che contengono chiavi o token hanno modalità 600.
Su Android, gli URL dei componenti aggiuntivi, gli accessi IPTV e la password di Guarda insieme vengono esclusi dal backup su cloud di Android e dal
trasferimento tra dispositivi, e i token vengono rimossi dai messaggi di log.

Servizi di rete utilizzati: Cinemeta / metahub (titoli e immagini), i componenti aggiuntivi che installi, i cataloghi del Marketplace
(stremio-addons.net, api.strem.io, mirrors.kodi.tv e qualsiasi repository Kodi caricato) quando apri il Marketplace,
TMDB / MDBList quando aggiungi le loro chiavi, Wikidata e Wikipedia (franchise, riepiloghi, titoli), Wikimedia Commons (loghi dei
franchise), l'Internet Archive, Odysee, PeerTube, BitChute e altri siti video per le fonti dei siti video e le produzioni
dei fan, TVmaze per le locandine delle stagioni senza una chiave TMDB (Impostazioni → Metadati →
*Locandine delle stagioni*), IntroDB / AniSkip / ani.zip / TheIntroDB per i timestamp dei salti, Bitsearch / BT4G
quando la ricerca negli indici torrent è attiva, Trakt (valutazioni, commenti e titoli correlati; il tuo account solo
se accedi), qualsiasi tracker di visione alternativo che colleghi (MediaTracker, Ryot, Yamtrack, Watcharr, RSS di Letterboxd,
Simkl, MDBList o webhook personalizzati), YouTube (tramite yt-dlp / NewPipeExtractor), SponsorBlock, componenti aggiuntivi di sottotitoli,
iptv-org e Pluto TV per la TV in diretta, CodeFloe per il controllo degli aggiornamenti, il server Syncplay che scegli per Guarda insieme
e i peer BitTorrent quando riproduci un torrent. I peer dei torrent vedono il tuo indirizzo IP (si consiglia una VPN), e la
mappatura delle porte del router UPnP / NAT-PMP è disattivata a meno che tu non la attivi (Impostazioni → Streaming → Apri le porte del router).

Le pagine dei titoli interrogano anche TVmaze (titolo originale di una serie, servizio di streaming e trame degli
episodi), tabii (trame delle sue serie) e i cataloghi di National Theatre at Home, Marquee TV e Globe Player
(produzioni teatrali). I loghi vengono caricati dai siti dei servizi stessi o da TMDB.

## Sicurezza

- **Sandbox dei componenti aggiuntivi:** su desktop i plugin CloudStream `.cs3` vengono eseguiti fuori dall'app, in un
  processo worker per repository (al massimo quattro alla volta), e ogni componente aggiuntivo Kodi in un proprio processo
  Python. Mantengono l'accesso a internet; tutto ciò che restituiscono (URL degli stream, header, sottotitoli) viene
  convalidato. Senza una sandbox funzionante non vengono eseguiti. Impostazioni → Componenti aggiuntivi → **Sandbox dei
  plugin** mostra la modalità attiva.
  - **GNU/Linux:** **bubblewrap** nasconde la tua cartella home, i token di CosmiStream, D-Bus e il display; su x86_64 e
    ARM64 un filtro seccomp blocca anche i socket Unix. I plugin possono solo leggere il codice convertito.
  - **Flatpak:** una sotto-sandbox `flatpak-spawn --sandbox` con lo stesso filtro seccomp.
  - **Windows:** un AppContainer (solo internet, nessun accesso ai tuoi file) e un job object che limita processi e
    memoria.
  - **macOS:** un profilo `sandbox-exec` senza accesso ai tuoi file, al portachiavi o ai token di CosmiStream.
  - La CI esegue l'autotest della sandbox dell'app su Windows e macOS; oltre a questo, queste due sandbox sono state usate
    poco.
  - **BSD e GNU/Hurd:** non c'è una sandbox, quindi i componenti aggiuntivi non vengono eseguiti.
- **Componenti aggiuntivi su Android:** i plugin CloudStream vengono eseguiti in un processo isolato, senza autorizzazioni
  né rete (si collega l'app per loro). I componenti aggiuntivi Kodi sono protetti, ma considera che possano raggiungere
  tutto ciò che raggiunge CosmiStream, i tuoi account compresi: installa solo quelli di cui ti fidi.
- **Fiducia nei componenti aggiuntivi:** l'aggiunta di un repository CloudStream o l'installazione di uno ZIP Kodi chiede una conferma una volta, i plugin
  vengono scaricati solo tramite HTTPS e ogni `.cs3` installato viene fissato tramite SHA-256 e verificato prima del caricamento. Le dipendenze
  dei componenti aggiuntivi Kodi vengono elencate per l'approvazione prima di essere installate.
- **Aggiornamenti firmati:** ogni release include `SHA256SUMS` e `SHA256SUMS.sig` (Ed25519). L'aggiornamento desktop verifica
  entrambi con la chiave pubblica incorporata nell'app; gli aggiornamenti Android sono protetti dalla chiave di firma dell'APK.
- **Rete:** i componenti aggiuntivi non possono reindirizzare le richieste verso la tua rete locale, le credenziali di Jellyfin e Kodi non seguono mai
  i reindirizzamenti, i link magnet e i link provenienti da altre app chiedono conferma prima della riproduzione, e mpv verifica sempre i certificati TLS.
- **Segnalazioni:** segnala i problemi di sicurezza in privato tramite il repository su CodeFloe o su GitHub.

## Compilazione dai sorgenti

### Desktop (GNU/Linux; lo stesso jar gira su ogni sistema desktop)

Richiede **JDK 17+** e **Gradle** (per il modulo condiviso `:core`):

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

Per gli altri sistemi, copia il jar in `dist/desktop-jars/` ed esegui `packaging/build-jpackage.sh windows` (su
Windows, con JDK 17+ e 7-Zip) o `packaging/build-jpackage.sh macos` (su macOS), oppure `packaging/build-portable.sh`
per il tarball BSD / GNU/Hurd. `packaging/natives/README.md` spiega le build di libtorrent per FreeBSD e GNU/Hurd.

`desktop/cloudstream-bridge/build.sh` compila il piccolo jar adattatore che permette all'app desktop di eseguire i plugin CloudStream `.cs3`
(con la loro ricerca, la ricerca degli episodi, `loadLinks` e gli estrattori), così i loro stream vengono riprodotti direttamente nel
pannello Fonti. Il runtime dei plugin che usa (la libreria JVM di CloudStream, Kotlin, OkHttp, Jsoup e dex2jar, ~24 MB,
fissati tramite SHA-256 in `desktop/src/main/resources/cloudstream/runtime.lock`) viene scaricato dall'app la prima volta
che si usa un plugin CloudStream. Senza l'adattatore, l'app ripiega su un semplice scraper di pagine. Le richieste
CloudStream dividono il ClientHello TLS così che il filtraggio dei nomi host (SNI) da parte del provider non le interrompa; imposta
`COSMISTREAM_SNI_BYPASS=0` per disattivarlo. I link magnet / `.torrent` dei plugin vengono riprodotti e scaricati come quelli di
Torrentio. I siti protetti da una verifica Cloudflare vengono aperti in un browser della famiglia Chromium installato (Chromium,
Chrome, Brave, Edge, Vivaldi o `COSMISTREAM_BROWSER`) con un proprio profilo CosmiStream; la finestra compare sullo
schermo solo quando la verifica richiede un clic, e il cookie di autorizzazione ottenuto viene riutilizzato per quel sito.

Su Android, Impostazioni → Fonti e componenti aggiuntivi → Plugin CloudStream aggiunge repository e installa plugin `.cs3`,
che vengono eseguiti in modo nativo (DexClassLoader) con la libreria CloudStream inclusa; le verifiche Cloudflare usano una WebView.

Il launcher passa `--add-exports=java.desktop/sun.awt` e `--add-opens=java.desktop/sun.awt.X11` affinché mpv possa essere
incorporato nella finestra su X11/XWayland (tramite l'ID della sua finestra X11). La modalità Wayland nativa (Impostazioni → Lettore → Finestra
video, o ripiego automatico nelle sessioni Wayland pure) esegue mpv direttamente su Wayland tramite JSON IPC senza bisogno
dell'ID di una finestra X11.

- **AppImage:** `packaging/build-appimage.sh` (usa `appimagetool` di AppImageKit; l'AppDir viene generata in
  `dist/CosmiStream.AppDir`).
- **Flatpak:** `packaging/build-flatpak.sh` (runtime Freedesktop 26.08 con l'estensione OpenJDK 17; manifest
  in `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

La firma delle release legge `COSMISTREAM_KEYSTORE` (percorso), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` e
`COSMISTREAM_KEY_PASSWORD` dall'ambiente; senza di essi gli APK di release vengono firmati con la chiave di debug. Le regole keep di R8
si trovano in `android-app/proguard-rules.pro`.

## Notificatore self-hosted (nuovi episodi e uscite)

`notifier/` è un servizio opzionale e self-hosted (Java 17, nessuna dipendenza di terze parti, GPLv3) che invia
notifiche **UnifiedPush** all'app Android per i nuovi episodi delle serie seguite e per i film seguiti in arrivo e
usciti, usando i dati di uscita di Cinemeta. I messaggi sono WebPush standard (cifrati secondo RFC 8291,
firmati VAPID), quindi funzionano con qualsiasi distributore UnifiedPush come ntfy.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Mettilo dietro un reverse proxy TLS e inserisci il suo URL e il token nell'app. Ogni dispositivo registra anche una propria
chiave casuale, così gli altri possessori del token non possono modificarne o rimuoverne l'iscrizione; gli endpoint push devono essere host HTTPS
pubblici e `/test` ha un limite di frequenza. Consulta
[`notifier/README.md`](notifier/README.md) per la configurazione, l'API HTTP e il formato del payload.

## Build e release automatiche

`.github/workflows/build.yml` compila gli APK di release Android minimizzati con R8 (uno per ABI più un APK universale), un'AppImage
per GNU/Linux, un bundle Flatpak, il programma di installazione e lo zip per Windows, l'immagine disco per macOS, il tarball portabile
BSD / GNU/Hurd, i pacchetti TV Tizen e webOS e il jar del notificatore (più una build di prova dell'immagine container) a ogni push e pull
request. Nella CI, imposta i segreti del repository `COSMISTREAM_KEYSTORE_B64` (keystore in base64) e i tre segreti di firma
indicati sopra; il file di mapping di R8 viene caricato come artefatto per deoffuscare le tracce dei crash. Tutte le action sono fissate
a SHA di commit, e appimagetool e il runtime AppImage sono fissati e verificati tramite checksum.

I tag che corrispondono a `v*` firmano un file `SHA256SUMS` con il segreto `COSMISTREAM_UPDATE_SIGNING_KEY` (Ed25519, PEM PKCS#8;
senza di esso la release fallisce) e pubblicano quel file, il relativo `SHA256SUMS.sig` e gli artefatti nella GitHub Release, e
lo stesso job li replica nella corrispondente [release su CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases) (la fonte per Obtainium e
per il repository F-Droid di Barış) tramite `packaging/forgejo-release.sh`, creando la release se necessario. Per restare ben entro
la quota di allegati di CodeFloe, le risorse principali (APK ARM, AppImage, Flatpak e jar del notificatore) vengono caricate
direttamente su CodeFloe per le ultime 3 release, mentre gli APK universali e x86/x86_64, più grandi, e gli allegati
delle release più vecchie o superate vengono collegati come risorse di release esterne di Forgejo che puntano alla GitHub Release.
I tag con un `-suffix` (per esempio `v0.2.0-beta.1`) diventano pre-release. Tutto viene compilato solo sui runner di
GitHub, e i job si saltano da soli se le Actions di CodeFloe prendono in carico il workflow. Il passaggio di replica richiede un
segreto `CODEFLOE_TOKEN` (token di accesso CodeFloe con permesso di scrittura sul repository) e si rifiuta di pubblicare quando
mancano i segreti di firma delle release, così gli APK firmati con la chiave di debug non arrivano mai su CodeFloe.

## Stato dei test

Cosa viene verificato, e come, alla versione 0.7. "Sperimentale" in
[Installazione](#installazione) significa che una piattaforma viene compilata e verificata dalla CI ma è stata poco usata su dispositivi reali.

**Verificato dalla CI a ogni push** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Pacchetto | Verifiche automatiche |
|---|---|
| APK Android e Android TV | test unitari del core (`:core:jvmTest`), build di release con R8 |
| AppImage e Flatpak per GNU/Linux | test unitari del core, build |
| Windows `.msi` e `.zip` | solo build (ancora nessuna verifica dell'avvio); autotest della sandbox dei plugin |
| macOS `.dmg`, Apple Silicon e Intel | l'app dal `.dmg` si avvia e resta in esecuzione per 45 s senza rapporti di crash, con uno screenshot (quello per Apple Silicon mostra la schermata dei profili, i menu nella barra dei menu di macOS e la barra del titolo a tema); la libreria libtorrent4j inclusa si carica e una sessione torrent resta attiva per 15 s; si verifica che il launcher e il runtime Java corrispondano alla CPU del `.dmg`; autotest della sandbox dei plugin |
| Libreria libtorrent4j per macOS Intel | compilata dai sorgenti v2.1.0-35 di libtorrent4j; funzioni JNI esportate confrontate con quelle upstream, smoke test nativi e Java, collegata solo a librerie di sistema |
| App Samsung Tizen / LG webOS | controllo del JavaScript |
| Notificatore self-hosted | test unitari |
| Librerie torrent per FreeBSD / GNU/Hurd (tag di release) | compilate in VM; smoke test nativo, smoke test Java su FreeBSD |
| Release | `SHA256SUMS` firmato e firma verificata con la chiave di aggiornamento delle app |

**Provato a mano:**

- GNU/Linux (KDE Plasma su X11 e Wayland): l'AppImage e il Flatpak, inclusa la barra del titolo propria dell'app e
  il menu globale nel pannello di Plasma.
- Android: gli APK su un telefono, un tablet, un box Android TV (Allwinner H618: funziona bene, a volte è un po' lento) e
  in una macchina virtuale.
- Windows: il programma di installazione `.msi` in una macchina virtuale (lo `.zip` portabile non ancora), inclusa la barra del titolo
  propria dell'app.
- App Samsung Tizen / LG webOS: come pagina web in un browser desktop.

**Non ancora testato. Tester benvenuti:** il maintainer non può testare queste cose. Se puoi, prova l'ultima release
e [apri una segnalazione](https://codefloe.com/BarisBayraktar/CosmiStream/issues) indicando cosa ha funzionato e cosa no
(Impostazioni → Informazioni → Segnala un problema compila i dettagli del tuo sistema).

- Il `.wgt` Samsung e l'`.ipk` LG su una TV reale (è stata provata solo la versione per browser).
- macOS a mano: il `.dmg` per Apple Silicon e il `.dmg` per Intel oltre alla verifica dell'avvio della CI (la VM macOS descritta sotto
  non ha mai superato l'installazione di Ventura, quindi per ora è stata accantonata).
- Windows: lo `.zip` portabile (la CI lo compila soltanto; non c'è ancora una verifica dell'avvio).
- CosmiStream TV su altri box e TV, come una Sony Android TV (invia le righe `CosmiFrames` da Impostazioni →
  Informazioni → Log dell'app; indicano quale profilo di rendering ha ricevuto il dispositivo).

**Testare CosmiStream TV come su un box TV economico.** `packaging/android-tv-emulator.sh [app.apk]` crea e avvia un
emulatore Android TV 12 configurato come un box Allwinner H618 (4 core, 4 GB di RAM, un heap Java da 384 MB, uno userland
solo a 32 bit) e installa l'APK indicato. Usa l'APK `x86`: gira in un processo a 32 bit come `armeabi-v7a` su quei
box. `SLOW_CORES=1` lo esegue sugli E-core di una CPU Intel ibrida, `HEAP_MB` / `RAM_MB` / `CORES` modificano il resto. Richiede
KVM e un display; i crash compaiono con `adb logcat -b crash -d` e nel rapporto proprio dell'app al successivo avvio.

**Testare l'app macOS per Intel senza un Mac.** `packaging/macos-vm-qemu.sh` esegue macOS Ventura in QEMU/KVM con
OpenCore (la configurazione di [OSX-KVM](https://github.com/kholia/OSX-KVM), fissata a una versione): scarica l'immagine di ripristino di Ventura
da Apple, crea il disco e avvia il programma di installazione (`--no-installer` in seguito, `--delete` per rimuovere la VM;
i download restano in `~/.cache/cosmistream-macos-vm` finché non elimini quella cartella). Richiede
una CPU Intel con VT-x, KVM con `ignore_msrs=1` (lo script stampa il comando) e, per una finestra, il backend GTK
o SDL di QEMU (su Arch `qemu-ui-gtk`; senza di esso lo schermo è su VNC a `localhost:5900`).
`packaging/macos-vm.sh` fa lo stesso in VirtualBox, ma il ripristino di Ventura non vede la tastiera di VirtualBox su
tutti gli host. La licenza di Apple consente le VM macOS solo su hardware Apple. Stato: sull'unico PC provato finora, l'installazione
di Ventura non è andata a buon fine (kernel panic); gli script restano a disposizione di chi voglia portare avanti il lavoro.

## Struttura del progetto e altra documentazione

| Percorso | Che cos'è |
| --- | --- |
| `core/` | Logica condivisa Kotlin Multiplatform: provider, metadati, salto / Prossimi, modelli di riproduzione, aggiornamento |
| `desktop/` | App desktop per GNU/Linux, Windows, macOS, i BSD e GNU/Hurd (Java Swing, mpv incorporato o in finestra nativa tramite JSON IPC, libtorrent4j) |
| `tv-app/` | Web app TV per Samsung Tizen / LG webOS |
| `android-app/` | App per Android e Android TV |
| `notifier/` | Notificatore UnifiedPush self-hosted opzionale |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), tarball portabili BSD / GNU/Hurd e Libre, librerie native di libtorrent, metadati AppStream, script di release |
| `guix.scm` | Pacchetti GNU Guix: CosmiStream Libre (compilato dai sorgenti, GNU/Linux-libre) e la sua web app (GNU/Hurd) |
| `fastlane/` | Metadati per F-Droid / store e changelog |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): panoramica dell'architettura
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): protocollo dei componenti aggiuntivi Stremio, Trakt, Jellyfin, Kodi e confini dei torrent
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): pipeline di riproduzione, salto dei segmenti, Prossimi e HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): piani

## Licenza

CosmiStream è software libero: puoi redistribuirlo e/o modificarlo secondo i termini della
[GNU General Public License](LICENSE) pubblicata dalla Free Software Foundation, nella versione 3 della
Licenza o (a tua scelta) in qualsiasi versione successiva.

Cos’altro contiene ogni pacchetto: [note sui componenti di terze parti](THIRD-PARTY-NOTICES.md) (in inglese).
