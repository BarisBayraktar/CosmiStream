<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (sombre)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (clair)" width="180" />
</p>

# CosmiStream

[![Disponible sur Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Disponible sur le dépôt F-Droid de Barış](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · **Français** · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream est un centre multimédia libre (GPLv3+) et respectueux de la vie privée pour **GNU/Linux**, **Android** et **Android TV**, avec
des versions expérimentales pour **Windows**, **macOS**, les **BSD** (FreeBSD, OpenBSD, NetBSD, DragonFly BSD),
**GNU/Hurd** et les **téléviseurs connectés Samsung (Tizen) / LG (webOS)**.
Il réunit dans un seul lecteur les flux de vos extensions, les torrents, votre propre serveur Jellyfin / Emby / Silo, vos fichiers locaux, la TV en direct et les contenus
officiels de YouTube — avec Trakt, des trackers de visionnage libres et en ligne, un calendrier des sorties, une interface TV « 10-foot » sur
Android TV comme sur PC, et Regarder ensemble, sans publicité, sans statistiques, sans compte ni services Google.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **Les relectures humaines sont les bienvenues.** Si vous lisez le code, testez une version ou vérifiez la sécurité, ouvrez un ticket ou une pull request sur [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream) : chaque trouvaille aide.
>
> **Transparence sur l'IA.** Je suis étudiant en astrophysique, sans expérience préalable du développement d'applications de centre multimédia ; CosmiStream a donc été développé
> avec une aide substantielle de l'IA, sous ma direction et avec mes tests, mes relectures et mes itérations.
>
> Par souci de transparence, j'héberge mes projets logiciels développés avec l'aide de l'IA sur CodeFloe, avec un miroir GitHub le cas échéant,
> plutôt que sur Codeberg. Je réserve mon compte Codeberg à la recherche et aux logiciels développés sans IA ou avec une
> aide très limitée de l'IA.
>
> CosmiStream reste un logiciel libre : son code source est public, son recours à l'IA est ouvertement déclaré,
> et les relectures et contributions de la communauté sont les bienvenues.

## Captures d'écran

### TV et téléphone

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="L'accueil sur Android TV et sur un téléphone" />
      <h3>Accueil</h3>
      Une vitrine des titres populaires, le Top 10 du jour et des rangées issues de Cinemeta, de vos extensions, de Jellyfin et de Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="La page d'une série sur Android TV et sur un téléphone" />
      <h3>Pages de titre</h3>
      Notes, distribution, saisons et tous les flux de vos extensions, torrents, plugins et de Jellyfin dans une seule liste.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="La distribution et les bandes-annonces d'un film sur Android TV" />
      <h3>Distribution, épisodes et bandes-annonces</h3>
      Les saisons et les épisodes avec leurs visuels, la distribution, et des bandes-annonces lues dans l'application.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Les dessins animés sur Android TV et Découvrir sur un téléphone" />
      <h3>Découvrir, documentaires et dessins animés</h3>
      Parcourez par type et par genre, ainsi que des documentaires, dessins animés et pièces de théâtre gratuits issus de leurs propres sites.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Une liste de chaînes de TV en direct sur Android TV" />
      <h3>TV en direct</h3>
      Des chaînes gratuites par pays et par catégorie, Pluto TV, vos propres playlists M3U, les portails Xtream Codes et Stalker, avec
      guides des programmes et replay.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Les réglages d'apparence des sous-titres avec un aperçu en direct sur Android TV" />
      <h3>Sous-titres</h3>
      Des sous-titres en ligne dans vos langues, avec leur taille, leur couleur et leur fond réglables et un aperçu en direct.
    </td>
  </tr>
</table>

### Sur le bureau

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="L'accueil de l'application de bureau sous GNU/Linux" />
      <h3>Accueil</h3>
      La même bibliothèque sous GNU/Linux, Windows, macOS et les BSD, dans une fenêtre dotée de la barre de titre propre à CosmiStream.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="La page d'une série avec ses saisons et ses épisodes dans l'application de bureau" />
      <h3>Pages de titre</h3>
      Saisons, épisodes, notes et toutes les sources, avec la position mémorisée pour reprendre la lecture.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="Le lecteur de bureau avec ses commandes" />
      <h3>Lecteur</h3>
      mpv à l'intérieur de la fenêtre (en natif sous Wayland), avec sous-titres, flux, diffusion (cast) et Regarder ensemble.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Les chaînes de TV en direct avec leur guide des programmes dans l'application de bureau" />
      <h3>TV en direct</h3>
      Des chaînes par pays et par catégorie avec le programme en cours et le suivant, ainsi que Xtream Codes, les portails Stalker, vos propres
      playlists, le replay et l'enregistrement.
    </td>
  </tr>
</table>

### Paramètres

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Les paramètres de l'interface" />
      <b>Interface</b><br />Zoom, taille du texte, langue, mode TV, barre de titre et disposition de la navigation.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Les réglages d'apparence des sous-titres avec un aperçu en direct" />
      <b>Audio et sous-titres</b><br />Langues, sous-titres en ligne et leur apparence, avec un aperçu en direct.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Les paramètres du lecteur" />
      <b>Lecteur</b><br />Moteur de lecture, Dolby Vision, décodage matériel, son surround et segments à passer.
    </td>
  </tr>
</table>

## Sommaire

- [Captures d'écran](#captures-décran)
- [Points forts](#points-forts)
- [Journal des modifications](#journal-des-modifications)
- [Installation](#installation)
- [Premiers pas](#premiers-pas)
- [Guide de la version bureau](#guide-de-la-version-bureau)
  - [Accueil, Découvrir, Bibliothèque et Calendrier](#accueil-découvrir-bibliothèque-et-calendrier)
  - [Franchises](#franchises)
  - [Pages de titre et flux](#pages-de-titre-et-flux)
  - [Le lecteur](#le-lecteur)
  - [TV en direct et IPTV](#tv-en-direct-et-iptv)
  - [YouTube](#youtube)
  - [Regarder ensemble](#regarder-ensemble)
  - [Téléchargements et fichiers locaux](#téléchargements-et-fichiers-locaux)
  - [Extensions, Boutique et Sources web](#extensions-boutique-et-sources-web)
  - [Jellyfin, Emby et Silo](#jellyfin-emby-et-silo)
  - [Trakt et trackers de visionnage](#trakt-et-trackers-de-visionnage)
  - [Référence des paramètres](#référence-des-paramètres)
- [Android et Android TV](#android-et-android-tv)
  - [CosmiStream TV (application Android TV)](#cosmistream-tv-application-android-tv)
- [Fichiers et confidentialité](#fichiers-et-confidentialité)
- [Sécurité](#sécurité)
- [Compiler depuis les sources](#compiler-depuis-les-sources)
- [Notificateur auto-hébergé](#notificateur-auto-hébergé-nouveaux-épisodes-et-sorties)
- [Compilations et publications automatisées](#compilations-et-publications-automatisées)
- [État des tests](#état-des-tests)
- [Organisation du projet et documentation complémentaire](#organisation-du-projet-et-documentation-complémentaire)
- [Transparence sur l'IA](#ai-disclosure)
- [Licence](#licence)

## Points forts

- **Une seule bibliothèque pour tout :** extensions compatibles Stremio, **dépôts et plugins CloudStream `.cs3`**
  (exécutés nativement sur Android et via un pont dex2jar sous GNU/Linux, avec des flux directs dans Sources), ZIP d'extensions
  et de dépôts Kodi (avec un navigateur Kodi intégré et un environnement Python sur ordinateur), torrents lus pendant leur
  téléchargement, Jellyfin (films, séries, musique, photos, livres), fichiers locaux, téléchargements, TV en direct / IPTV, Pluto TV et
  épisodes complets officiels de chaînes YouTube vérifiées.
- **Franchises :** Star Trek, Star Wars, le MCU, DC, le MonsterVerse, la Terre du Milieu, Doctor Who et
  d'autres, chacune avec ses séries, films, documentaires, **featurettes** et **productions de fans** (Axanar, le
  Roddenberry Archive et d'autres films de fans lus directement là où leurs auteurs les publient), à partir de Wikidata,
  de listes vérifiées à la main et de YouTube.
- **Un vrai lecteur avec mise à l'échelle GPU :** mpv intégré à la fenêtre sous X11/XWayland ou exécuté nativement sous Wayland
  avec mise à l'échelle fractionnaire, VRR et HDR Wayland (VLC en solution de repli, ou n'importe quel lecteur externe de votre choix), avec choix
  des pistes, sous-titres en ligne adaptés à la version en cours de lecture (et remontés au-dessus des commandes quand elles s'affichent),
  saut de l'intro / du récapitulatif / du générique, À suivre, SponsorBlock, gestion du HDR, santé des pairs
  torrent, **18 préréglages GLSL de mise à l'échelle et d'accentuation** (NVIDIA NIS, mise à l'échelle neuronale ArtCNN, style Sony Reality Creation
  XR, AMD CAS, Anime4K v4, FSRCNNX) sur ordinateur comme sur Android, et un **filtre VapourSynth / NVIDIA
  RTX VSR (`.vpy`)** optionnel sous GNU/Linux.
- **Synchro et trackers :** un menu unifié **Paramètres → Trackers** qui réunit Trakt (scrobbling, historique de visionnage complet directement
  dans la Bibliothèque, liste de suivi et À suivre synchronisés dans les deux sens), des trackers libres auto-hébergés (**MediaTracker**, **Ryot**,
  **Yamtrack**, **Watcharr**, webhooks Jellyfin/JSON personnalisés) et des trackers en ligne (**Letterboxd**, **Simkl**,
  **MDBList**), la progression des listes d'anime **AniList / MyAnimeList** ; des badges « vu » par titre et un
  calendrier des sorties pour les séries suivies.
- **Interface TV « 10-foot » Cinéma (Android TV, Samsung / LG et PC) :** une mise en page cinéma avec un rail d'icônes à gauche sur Android TV et
  une barre supérieure sur Samsung / LG (**Accueil**, **Découvrir**, **Documentaires**, **Théâtre**, **Dessins animés**, **Franchises**
  sur Android TV, **TV en direct**, **Bibliothèque**, **Paramètres**), un fin anneau de focus dans la couleur d'accent du thème, avec l'affiche sélectionnée qui ressort comme
  les cartes du lanceur Android TV, un bandeau pleine largeur avec aperçu en direct de l'élément sélectionné, une rangée numérotée Top 10 du jour, des légendes
  de cartes nettes sur 2 lignes, une mise en mémoire tampon des torrents animée, **les chaînes de l'écran d'accueil Android TV et la synchro de Lire ensuite** (une chaîne TV en direct
  de vos chaînes favorites, lue en direct quand elle est sélectionnée), une navigation fluide à la télécommande / au clavier sur PC, et un basculement instantané
  en mode TV sur PC de bureau (`Ctrl+Shift+T`).
- **Regarder ensemble :** lecture synchronisée avec vos amis via le protocole Syncplay (bureau, Android, TV).
- **Boutique d'extensions et catalogues sur l'Accueil :** parcourez et installez plus de 700 extensions communautaires de stremio-addons.net,
  la collection officielle de Stremio et le dépôt officiel de Kodi (et importez des archives `.zip` d'extensions et de dépôts Kodi
  ainsi que des liens `stremio://` natifs) ; les extensions de catalogue installées apparaissent automatiquement sous forme de rangées sur l'Accueil.
- **À votre image :** détection automatique de la langue de l'appareil parmi **14 langues** (modifiable manuellement dans Paramètres →
  Interface), profils locaux avec des images de profil intégrées ou votre propre photo, un choix de fonds dessinés pour « Choisir un profil »
  (astro et cinéma, science-fiction, bande dessinée) teintés selon votre thème, 10 thèmes ainsi que des thèmes JSON personnalisés,
  les boîtes de dialogue de fichiers du système sur ordinateur (avec un sélecteur personnalisé respectant le thème pour le mode TV et pour les appareils Android / Android TV
  dépourvus de sélecteur de fichiers système), zoom de l'interface et taille du texte, sauvegarde et restauration.
- **Chez soi sur le bureau :** une barre de titre dessinée dans le thème de l'application (style Breeze : l'icône de l'application, ∨ ∧ et un cercle
  de fermeture, coins arrondis ; les boîtes de dialogue affichent leur titre centré) sous Windows, et en option sous GNU/Linux, BSD et GNU/Hurd ; sous macOS, une barre de titre
  aux couleurs du thème avec les boutons natifs (feux tricolores). Les menus (**Fichier**, **Aller**, **Affichage**, **Aide**) dans le menu global du bureau : le
  panneau de Plasma sous X11 et Wayland, les panneaux de style Unity et la barre des menus de macOS.
- **Privé et renforcé :** pas de publicité, pas de statistiques, pas de télémétrie, pas de compte. Tout est stocké sur votre appareil.
  Sur ordinateur (GNU/Linux, Windows, macOS), les extensions CloudStream et Kodi s'exécutent dans un bac à sable sans accès à votre dossier personnel, et les mises à jour
  de l'application de bureau ne sont installées que si leur signature de publication est valide (voir [Sécurité](#sécurité)).

## Journal des modifications

Les versions les plus récentes ; [toutes les versions](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
ont leurs notes complètes. Les applications de bureau, Android et Android TV affichent les **Nouveautés** avant
d'installer une mise à jour, avec les notes de chaque version depuis la vôtre (les 10 dernières au plus).

**0.7.10**

- Picture-in-Picture repensé sur PC, Android et YouTube (±10 s, aimantation aux coins, changement de chaîne et ratio natif)
- Arrière-plans PC (Paramètres → Thèmes) : Nuit étoilée, Nébuleuse cosmique, Aurore boréale, Constellations, Lueur cinéma et image personnalisée
- Vrais logos d’extensions et fenêtre « Ajouter une extension » repensée avec aperçu en direct
- Bandes-annonces au survol désormais avec le son, indicateur de chargement et sur « Continuer »
- Bouton « Recevoir des notifications pour les nouveaux épisodes » sur les fiches séries dans les 13 langues
- Correction du tremblement du Calendrier et refonte du menu d’export Google Agenda / `.ics`

**0.7.9**

- Le Calendrier est désormais aussi sur téléphone et TV : les épisodes des séries que vous suivez, mois par mois
- Ajoutez tous les épisodes à venir, ou un seul, à votre agenda ; une TV affiche un QR code pour votre téléphone
- Des centaines de textes restés en anglais sont traduits, et de nombreux petits bugs sont corrigés
- La recherche des Paramètres trouve aussi les options de chaque page
- Android TV : à la fin d’un épisode, le suivant se lance avec la télécommande, et aucun message ne cache l’image
  quand aucun sous-titre n’est trouvé
- Samsung, LG: À suivre : l’épisode suivant démarre tout seul ou vous demande d’abord (Paramètres → Lecture)

**0.7.8**

- Les pages de titre indiquent où regarder, avec les logos des services ; les productions scéniques renvoient vers
  National Theatre at Home, Marquee TV ou Globe Player, et la page Théâtre liste les services de théâtre
- Chaque profil a son propre thème et sa couleur d'accentuation
- Les séries tournées dans votre langue affichent leur propre titre (« Çırak »), et les résumés d'épisodes manquants
  sont complétés, dans votre langue s'il y en a un
- Connexion Trakt sur TV ou un autre appareil : scannez un QR code et approuvez sur votre téléphone, rien à saisir
- Les sources qui n'ont pas un titre n'affichent plus « échec de la recherche »
- Les champs de recherche et les menus de liste sont traduits ; sur Android TV, le menu latéral ne coupe plus les noms
- Le mode sombre forcé d'un téléphone n'assombrit plus les boutons et ne met plus de halo derrière les titres
- Samsung, LG: Où regarder, un thème par profil ainsi que les titres et résumés d'épisodes dans votre langue sont
  aussi disponibles ici ; renommer le profil utilisé ne fait plus passer à un autre

**0.7.7**

- Les titres s'affichent dans la langue des métadonnées sur les affiches, à l'accueil, sur les fiches et dans le
  lecteur (si une traduction existe)
- Les épisodes sans nom propre sont nommés dans la langue de l'application
- Les dates suivent le format de la langue de l'application

**0.7.6**

- Android, Android TV: Installer ou supprimer un plugin ne fait plus sauter la liste, et les pages gardent leur
  position quand elles s'actualisent
- Bureau: Utilise moins de mémoire, et les plugins CloudStream tout juste installés sont prêts en moins de la moitié
  du temps
- Bureau: Défilement plus fluide dans Accueil, Découvrir et TV en direct
- TV en direct : le programme suivant n'est plus celui en cours
- Badges « Au cinéma » et « Au théâtre » sur les affiches
- Dès la prochaine mise à jour, les Nouveautés s'affichent dans la langue de l'application

**0.7.5**

- **Applications Android plus légères** : environ 37 Mo de moins sur téléphone et 15 Mo sur Android TV.
- **Reprise depuis l'accueil** : après un épisode terminé, le suivant démarre depuis la même source.
- **Lecteur externe** : un bouton dédié dans le lecteur, sur ordinateur et Android. Sur téléphone, le lecteur a
  moins de boutons et un panneau à onglets ; synchronisation, image et HDR sont sous Plus.
- **Badge HDR** : le lecteur indique HDR10, HDR10+, HLG ou Dolby Vision.
- Dépôts CloudStream de la communauté dans le Marketplace ; les listes de sources ne perdent plus d'entrées à la
  réouverture d'un titre.
- Nouvelles fenêtres de mise à jour, de nouveautés et de messages, et de nombreuses traductions.

**0.7.4**

- **Les extensions restent à l'écart de vos données** : sur Android, les plugins CloudStream s'exécutent dans un
  processus isolé, tout comme les extensions Kodi lorsque l'appareil le permet. Windows et macOS les exécutent
  désormais aussi dans un bac à sable, et sous GNU/Linux elles ne s'exécutent plus sans lui.
- **Reprise avec la même source** : Lecture, Reprendre la lecture et l'épisode suivant lancent la dernière source
  utilisée, sur le bureau, Android et Android TV.
- **Son surround** : l'audio converti pour les téléviseurs Samsung / LG conserve le 5.1, et le bureau et Android ont
  un nouveau réglage de passthrough audio.
- La Boutique se trouve dans Extensions sur le bureau et Android, désormais avec les plugins CloudStream.
- Android / Android TV : les rangées de l'accueil peuvent être masquées et réordonnées, et Retour revient au même
  endroit. L'application TV pèse environ 40 Mo de moins et affiche les catalogues des extensions.
- Bureau : les fenêtres de fichiers du système, une ligne HDR dans le panneau du flux du lecteur et un installateur
  `.exe` pour Windows.
- La synchronisation Trakt ne peut plus supprimer d'éléments de la Bibliothèque, et les enregistrements survivent
  aux coupures réseau.
- Android 8.0 est désormais la plus ancienne version prise en charge.

**0.7.3**

- Le mode TV du bureau fonctionne comme l'application Android TV : la carte sélectionnée ressort au lieu de
  recevoir un cadre blanc, sa rangée glisse dessous, la page suit la rangée sélectionnée et la bannière passe en
  fondu au titre sélectionné.
- Nouveaux paquets pour GNU/Linux sur ARM64 et Windows 11 sur ARM (Windows sur ARM ne peut pas lire les torrents).
- **Nouveautés** dans la fenêtre de mise à jour : inédit sur Android et Android TV, plus jamais sauté sur le
  bureau, et dans Paramètres → À propos sur les téléviseurs Samsung / LG.
- **Les téléviseurs Samsung / LG et le PC communiquent de façon chiffrée** : le PIN sert une fois à l'association et
  n'est jamais envoyé. Mettez CosmiStream à jour des deux côtés, puis associez-les à nouveau.
- **Les connexions enregistrées et les clés des extensions sont chiffrées** : avec le trousseau du système sur le
  bureau, avec Android Keystore sur les téléphones et Android TV. Les sauvegardes peuvent avoir un mot de passe.
- Android : les enregistrements programmés démarrent application fermée et après un redémarrage, et un
  enregistrement interrompu reprend.
- Android : les mises à jour vérifient la signature de la version sur toutes les versions d'Android, et
  l'application pour téléphone ne demande plus l'accès à tous les fichiers.
- Android / Android TV : l'accueil s'ouvre aussitôt avec ses dernières listes, et les affiches restent sur
  l'appareil au lieu d'être retéléchargées à chaque démarrage et défilement.
- De nombreuses corrections de sécurité et de stabilité dans toutes les applications.

**0.7.2**

- Bureau : la vidéo s'affiche de nouveau dans le lecteur en mode Wayland natif sous KDE Plasma.
- Bureau : les gestionnaires de tâches affichent le processus sous le nom CosmiStream au lieu de java.

**0.7.1**

- Franchises : Star Trek, Star Wars, le MCU, DC, la Terre du Milieu, Doctor Who et d'autres, chacune avec ses
  séries, films, documentaires, productions de fans et bonus.
- Des bonus sur chaque fiche : coulisses, scènes coupées et bêtisiers.
- Les sous-titres remontent au-dessus des commandes du lecteur, correspondent au fichier lu et retiennent leur
  décalage.
- Plus de sources vidéo : Internet Archive, PeerTube, BitChute et Odysee.

**0.7.0**

- TV en direct : Xtream Codes, portails Stalker / Ministra, rattrapage et enregistrement (bureau, téléphones et
  tablettes).
- AniList et MyAnimeList ; plusieurs serveurs Jellyfin / Emby / Silo ; les applications en 14 langues.
- Android TV : navigation flottante, profils de rendu, et corrections des blocages et de la consommation de mémoire
  sur les boîtiers lents.
- Bureau : barre de titre propre à CosmiStream et menu global ; streaming de torrents sur les Mac Intel.

## Installation

- **Dépôt F-Droid de Barış (F-Droid / Droid-ify / Neo Store) :** [page de configuration et code QR](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - URL du dépôt : `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Contient à la fois **CosmiStream** (`app.cosmistream.android`, téléphones et tablettes) et **CosmiStream TV**
    (`app.cosmistream.android.tv`, [l'application Android TV](#cosmistream-tv-application-android-tv)).
  - Empreinte SHA-256 du dépôt : `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium :** touchez le badge *Disponible sur Obtainium* ci-dessus pour suivre directement les versions publiées sur CodeFloe. Pour l'application TV, utilisez
  [CosmiStream TV sur Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (boîtiers 64 bits ; sur un boîtier 32 bits, remplacez le filtre d'APK par `-armv7`).
- **Téléchargement direct :** chaque [version sur CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (en miroir sur [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)) propose :
  - des APK Android par ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) et un APK universel,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` et `…-x86.apk`,
    [CosmiStream TV](#cosmistream-tv-application-android-tv) pour Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` pour GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, un bundle Flatpak,
  - `CosmiStream-<version>-linux-arm64.tar.gz` pour GNU/Linux sur ARM64 (Java inclus),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (installateur) et `…-windows-x86_64.zip` (portable) pour Windows 10/11,
  - `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` pour Windows 11 sur ARM (sans streaming de torrents),
  - `CosmiStream-<version>-macos-arm64.dmg` pour macOS sur Apple Silicon et `…-macos-x86_64.dmg` pour les Mac Intel
    (macOS 11 ou ultérieur),
  - `CosmiStream-<version>-unix-portable.tar.gz` pour FreeBSD, OpenBSD, NetBSD, DragonFly BSD et GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, l'[édition libre FSDG](#cosmistream-libre-fsdg) pour
    GNU/Linux-libre et GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) et `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, le [notificateur auto-hébergé](#notificateur-auto-hébergé-nouveaux-épisodes-et-sorties) optionnel.

### Configuration requise sous GNU/Linux

- **Java 17 ou plus récent** pour l'AppImage (le Flatpak embarque son propre environnement d'exécution).
- **mpv** pour la lecture (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC** sert de
  solution de repli automatique ou de lecteur choisi.
- **bubblewrap** (`bwrap` ; l'AppImage en a besoin pour les extensions CloudStream et Kodi, qui ne s'exécutent que dans un
  bac à sable). La plupart des distributions le fournissent déjà avec Flatpak ; la version Flatpak utilise à la place son
  propre sous-bac à sable. S'il est absent ou ne peut pas créer de bac à sable (Ubuntu restreint avec AppArmor les
  espaces de noms utilisateur non privilégiés), les extensions ne s'exécutent pas et l'application vous dit pourquoi.
- **Python 3** (`/usr/bin/python3`) pour les extensions Kodi sur ordinateur.
- Fonctionne sous **X11** comme sous **Wayland** (Wayland natif et XWayland) :
  - **Dans CosmiStream (X11 / XWayland) :** intègre mpv directement dans la fenêtre de CosmiStream.
  - **Fenêtre Wayland native (Paramètres → Lecteur → Fenêtre vidéo, ou repli automatique sur un Wayland pur sans XWayland) :**
    lance mpv nativement sous Wayland avec `--wayland-app-id`, la mise à l'échelle fractionnaire, le VRR, le HDR Wayland
    (`--target-colorspace-hint=yes`), ainsi que toutes les commandes à distance de CosmiStream et la synchro du plein écran via JSON IPC.
    Sous **KDE Plasma**, **Hyprland** et **Sway** (et les autres compositeurs dotés de l'IPC de Sway), la vidéo est lue *dans le lecteur* :
    Wayland ne permet pas de placer la fenêtre d'une application dans celle d'une autre, si bien que le compositeur place la fenêtre sans bordure de mpv au-dessus
    de la zone vidéo du lecteur (KWin au moyen d'un petit script KWin, les autres via `hyprctl` / `swaymsg`) et l'y maintient
    lorsque la fenêtre est déplacée, redimensionnée ou passe en plein écran, avec les commandes de CosmiStream par-dessus. Les clics, la molette
    et les touches du lecteur sur la vidéo sont transmis à CosmiStream. GNOME n'offre aucun moyen de placer la fenêtre d'une autre application (il
    faudrait une extension Shell) ; là, comme ailleurs, mpv garde donc sa propre fenêtre.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (expérimental)

L'installateur et le zip portable incluent leur propre environnement Java, **mpv** et **yt-dlp** ; rien d'autre n'est nécessaire.
Utilisez le `.msi` pour installer CosmiStream (entrée dans le menu Démarrer, mises à jour par l'installateur), ou décompressez le `.zip`
où vous voulez et lancez `CosmiStream.exe` (les mises à jour remplacent le dossier décompressé). mpv est lu dans la fenêtre de CosmiStream.
**ffmpeg** n'est pas inclus : sans lui, les téléchargements YouTube utilisent des formats à fichier unique (la lecture n'est pas affectée) ; placez
`ffmpeg.exe` dans le `PATH` pour obtenir la meilleure qualité. Paramètres → YouTube → *Installer ma propre copie* récupère `yt-dlp.exe` si vous
voulez une version de yt-dlp plus récente que celle fournie. Les paramètres se trouvent dans `%APPDATA%\CosmiStream`, les caches dans
`%LOCALAPPDATA%\cosmistream`. Le moteur VLC n'est pas disponible sous Windows (la télécommande de VLC n'y dispose d'aucun socket
local), mpv est donc toujours utilisé. Les extensions s'exécutent
dans un AppContainer Windows (voir [Sécurité](#sécurité)).

La désinstallation (`.msi` / `.exe`) retire les gestionnaires de liens que CosmiStream a enregistrés pour votre
utilisateur. Avant de supprimer un dossier portable décompressé, lancez `CosmiStream.exe --unregister-links`.
À la main : supprimez sous `HKCU\Software\Classes` les clés `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo`
qui pointent encore vers `CosmiStream.exe`.

### macOS (expérimental)

Il existe deux `.dmg` : `…-macos-arm64.dmg` pour Apple Silicon et `…-macos-x86_64.dmg` pour les Mac Intel, tous deux pour
macOS 11 ou ultérieur, tous deux avec Java et yt-dlp inclus et avec le streaming de torrents (libtorrent4j en amont ne fournit qu'une
bibliothèque Apple Silicon ; celle pour Intel est compilée à partir des mêmes sources dans la CI). Installez mpv avec Homebrew
(`brew install mpv`) ou MacPorts. mpv est lu dans sa propre fenêtre, les commandes de CosmiStream faisant office de télécommande.
Faites glisser CosmiStream dans *Applications*. L'application est signée ad hoc, non notarisée : la première fois, faites un clic droit dessus dans le
Finder et choisissez *Ouvrir*. Les menus de CosmiStream se trouvent dans la barre des menus en haut de l'écran. Les mises à jour téléchargent le
`.dmg` correspondant au processeur de votre Mac. Les paramètres se trouvent dans `~/Library/Application Support/CosmiStream`.

### BSD et GNU/Hurd (expérimental)

`CosmiStream-<version>-unix-portable.tar.gz` fonctionne avec le Java 17+ et le mpv du système :

| Système | Installer les prérequis |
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

Le dossier décompressé se met à jour tout seul (laissez-le accessible en écriture à votre utilisateur ; une installation globale avec `PREFIX=/usr/local` se
met à jour en exécutant à la place le `install.sh` de la nouvelle archive en tant que root ; l'application renvoie alors vers la version publiée).

Ce sont des bureaux X11 : mpv est donc lu dans la fenêtre de CosmiStream, comme sous GNU/Linux. Le streaming de torrents sous FreeBSD
utilise la compilation de libtorrent propre à CosmiStream (`.github/workflows/natives.yml`) ; libtorrent4j en amont n'a pas de version pour
ce système, ni pour OpenBSD, NetBSD ou DragonFly BSD, où tout fonctionne sauf les sources torrent.

**GNU/Hurd** ne dispose pas encore de portage d'OpenJDK (le dernier était un OpenJDK 7 expérimental pour Hurd 32 bits), l'application de
bureau ne peut donc pas y fonctionner. À la place, `./bin/cosmistream` ouvre l'**application web CosmiStream** (l'application TV, qui fonctionne aussi dans les
navigateurs de bureau) dans Firefox (`apt install firefox-esr`). Elle parcourt les catalogues et lit seule les flux d'extensions et les flux
directs ; pour les torrents et les plugins CloudStream / Kodi, lancez CosmiStream sur un autre ordinateur, activez-y
**Paramètres → Streaming → Application TV**, puis saisissez son adresse et son PIN dans **Paramètres → CosmiStream
sur votre réseau** de l'application web. N'importe quel système peut ouvrir l'application web avec `./bin/cosmistream --web`. La compilation de libtorrent pour Hurd
(`natives.yml`, avec `packaging/natives/hurd-libtorrent-routes.patch`) est prête pour le jour où Java arrivera.

### CosmiStream Libre (FSDG)

CosmiStream est un logiciel libre (GPL-3.0-or-later) partout. **CosmiStream Libre** suit en outre les
[Free System Distribution Guidelines](https://www.gnu.org/distros/free-system-distribution-guidelines.html) de GNU, pour les
distributions approuvées par la FSF sur **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) et sur **GNU/Hurd** : il ne
propose, ne recommande ni n'installe jamais de logiciel non libre. Par rapport à la version standard, il laisse de côté :

- les dépôts de plugins CloudStream et les dépôts / zips d'extensions Kodi (code tiers sous licence inconnue ou non
  libre),
- UMedia (qui n'est pas un logiciel libre) et le préréglage NVIDIA RTX VSR (qui nécessite le pilote non libre de NVIDIA) ; le hook VapourSynth
  reste,
- Chrome, Edge et Vivaldi pour la vérification Cloudflare (uniquement Chromium / ungoogled-chromium),
- l'outil de mise à jour automatique et le téléchargement du binaire yt-dlp : votre distribution compile et met à jour l'ensemble à partir des sources.

Les services réseau (extensions Stremio, Trakt et autres trackers, Jellyfin, OpenSubtitles) ne sont pas des logiciels qui s'exécutent sur
votre ordinateur et restent disponibles. Le streaming de torrents utilise libtorrent4j (MIT) avec libtorrent (BSD-3), tous deux libres.

**GNU Guix** compile l'ensemble à partir des sources, libtorrent et libtorrent4j compris, avec [`guix.scm`](guix.scm) :

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Sous GNU/Hurd, où Guix n'a pas d'OpenJDK, `cosmistream-libre-web` (également dans `guix.scm`) installe l'application web avec un
lanceur `cosmistream-web` pour GNU IceCat ou Firefox.

Sur les autres distributions libres, utilisez `CosmiStream-Libre-<version>-portable.tar.gz` comme l'archive portable ci-dessus
(Trisquel / PureOS : `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap` ; Parabola :
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). N'importe quelle version démarre en mode Libre avec `-Dcosmistream.libre=true` ou
`COSMISTREAM_LIBRE=1`. Sous Guix, les extensions s'exécutent dans le bac à sable bubblewrap avec un accès en lecture seule à `/gnu/store`.

### Téléviseurs connectés Samsung Tizen et LG webOS (expérimental)

`tv-app/` est une application web distincte pour les téléviseurs qui ne peuvent pas exécuter d'applications Android, avec les mêmes sections que l'application Android TV dans
sa barre supérieure : **Accueil**, **Rechercher**, **Documentaires**, **Dessins animés**, **Théâtre**, **TV en direct** (chaînes gratuites par pays
issues d'iptv-org), **Bibliothèque** (Reprendre la lecture ainsi que les titres enregistrés avec *Ajouter à la bibliothèque*) et **Paramètres** (pages
Interface, Thèmes, Lecture, Streaming, Extensions et À propos). Les profils utilisent les mêmes images intégrées que les autres
applications. Seule, elle parcourt les catalogues, les extensions Stremio, les flux directs / debrid et la TV en direct. Pour lire aussi les torrents,
les sources CloudStream et Kodi, **Théâtre** et les sites gratuits de documentaires et de dessins animés, associez-la à CosmiStream sur un
ordinateur du même réseau, à la manière dont les applications TV de Stremio utilisent un serveur de streaming :

1. Sur l'ordinateur, activez **Paramètres → Streaming → Application TV (Samsung / LG)**. L'adresse à saisir s'affiche
   (par exemple `192.168.1.20:11475`) ainsi qu'un PIN d'association à 6 chiffres, chacun avec un bouton *Copier*.
2. Sur le téléviseur, ouvrez **Paramètres → Streaming** et saisissez cette adresse et ce PIN.

Le téléviseur mémorise les deux et se reconnecte au démarrage. L'ordinateur, ensuite :

- lit la source torrent ou plugin et la diffuse vers le téléviseur ; pendant le démarrage d'un torrent, le lecteur affiche sa
  progression (*Récupération des infos du torrent auprès de 12 pairs…*) ;
- quand le son du fichier l'exige (un format que le téléviseur ne décode pas, comme DTS ou TrueHD, ou votre langue
  audio n'est pas la première piste), lit une autre piste ou la convertit avec FFmpeg (le surround reste en 5.1) et
  transmet la vidéo sans la toucher ; cela vaut pour les torrents et les liens vidéo directs, les flux à liste de
  lecture (HLS / DASH) sont transmis tels quels ;
- trouve les productions de Théâtre et les sites gratuits de documentaires (ihavenotv) et de dessins animés (SuperCartoons), que le navigateur du
  téléviseur ne peut pas lire lui-même, et lui transmet un flux qu'il peut lire ;
- relaie les chaînes en direct qui bloquent les navigateurs, quand l'application s'exécute dans un navigateur sans HLS intégré (tests sur PC).

**Image et HDR :** les vidéos sont lues dans le lecteur propre au téléviseur, si bien que son processeur d'image (processeurs Neural Quantum / Crystal
de Samsung, série α de LG) gère la mise à l'échelle, le mouvement, la fréquence d'images et le HDR, et que le HDR10 / HLG / Dolby Vision s'affichent en HDR.
Un flux HLS proposant des versions HDR et SDR lit la version HDR sur un téléviseur HDR et la version SDR sinon. Les sources portent des
badges HDR / HDR10+ / DV. Les téléviseurs Samsung ne peuvent pas afficher le Dolby Vision et se replient donc sur le HDR10 : les fichiers Dolby Vision
avec une base HDR10 (profils 7 / 8, « DV HDR10 ») sont lus en HDR10 et étiquetés comme tels, les flux HLS prennent leur variante
HDR10, et choisir une source uniquement Dolby Vision (profil 5, qui ne contient aucune image HDR10 et s'afficherait avec des
couleurs violettes / vertes) lit à la place la meilleure copie HDR10 du titre ; ces sources sont listées en dernier.
**Paramètres → Image** indique ce que le téléviseur signale.

**Installation et mises à jour :**

- **Samsung :** dans [TizenBrew](https://github.com/reisxd/TizenBrew), ajoutez le module npm **`cosmistream-tv`**. Il
  se met à jour tout seul : TizenBrew charge la dernière version à chaque démarrage de CosmiStream.
- **LG (rooté, Homebrew Channel) :** dans *Settings → Extra repositories*, ajoutez
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json`, puis installez
  CosmiStream depuis la liste des applications. Les nouvelles versions y apparaissent comme des mises à jour.
- Les fichiers `.wgt` / `.ipk` **installés manuellement** (Tizen CLI, mode développeur webOS) ne se mettent pas à jour tout seuls ; l'application affiche
  un avis quand une nouvelle version est disponible.

Consultez [`tv-app/README.md`](tv-app/README.md) pour les instructions pas à pas.

### Mises à jour

L'application de bureau recherche les mises à jour sur CodeFloe au démarrage (Paramètres → À propos) et les installe avec **Installer et
redémarrer** :

| Version | Mode de mise à jour |
| --- | --- |
| AppImage | remplacée sur place |
| Flatpak | télécharge et installe le nouveau bundle |
| Windows `.msi` | lance le nouvel installateur après la fermeture de CosmiStream, puis le redémarre |
| Windows `.zip` | remplace le dossier décompressé après la fermeture de CosmiStream, puis le redémarre |
| macOS `.dmg` | remplace `CosmiStream.app` après sa fermeture, puis le rouvre |
| Archive portable (BSD, GNU/Hurd, GNU/Linux) | remplace le dossier décompressé après la fermeture de CosmiStream |
| Édition Libre, paquets de distribution, Guix | pas de mise à jour automatique : mettez à jour avec votre gestionnaire de paquets |

Les copies Windows et macOS **antérieures à 0.6.5** ne peuvent pas encore se mettre à jour seules : installez une fois la 0.6.5 à la main. Une mise à jour
n'est installée qu'après vérification de la signature Ed25519 de son fichier `SHA256SUMS` et du SHA-256 du téléchargement.
Les mises à jour Android (téléphone et CosmiStream TV) proviennent du dépôt F-Droid, d'Obtainium ou de l'outil de mise à jour intégré,
qui choisit l'APK correspondant à l'application et au processeur sur lequel elle tourne ; les mises à jour des téléviseurs Samsung / LG sont décrites
[plus haut](#téléviseurs-connectés-samsung-tizen-et-lg-webos-expérimental).

## Premiers pas

1. **Choisissez ou créez un profil.** Chaque profil a sa propre bibliothèque, son historique de visionnage, ses points de reprise et ses paramètres.
2. **Ajoutez des sources** dans **Extensions** : installez des extensions de flux depuis **Paramètres → Boutique**, collez l'URL du manifeste
   d'une extension avec **Ajouter l'extension**, ou connectez un serveur Jellyfin. CosmiStream ne fournit aucune source de flux.
3. **Parcourez** l'Accueil et Découvrir, ouvrez un titre, choisissez un flux et lancez la lecture.
4. Si vous le souhaitez, ouvrez **Paramètres → Trackers** pour vous connecter à **Trakt** ou associer des trackers libres auto-hébergés
   (MediaTracker, Ryot, Yamtrack, Watcharr, webhooks), Letterboxd, Simkl ou MDBList.

## Guide de la version bureau

### Accueil, Découvrir, Bibliothèque et Calendrier

- **Accueil :** un carrousel en vedette, *Reprendre la lecture*, *À suivre* de Trakt, les rangées Jellyfin (*Reprendre la lecture*,
  *À suivre*, *Derniers ajouts dans …*), vos *Fichiers locaux*, **les rangées de catalogue de vos extensions Stremio installées** et
  les catalogues tendance. *Arrêter de regarder* (survol puis ×, ou clic droit) retire un titre de Reprendre la lecture / À suivre.
  Passez à l'**interface TV (10-foot)** depuis la barre supérieure, Paramètres → Interface, ou avec **Ctrl+Shift+T** pour obtenir une mise en page
  cinéma dédiée de style Netflix/Prime, avec un rail d'icônes extensible à gauche, une rangée numérotée Top 10 du jour et un aperçu en direct
  dans le bandeau au survol / à la sélection.
- **Découvrir :** filtrez par Tous / Films / Séries et par genre, triez par Récents / Titre / Note / Année et masquez
  les titres vus. Les résultats de recherche Jellyfin s'affichent aussi ici.
- **Bibliothèque :** vos titres enregistrés **et** votre historique de visionnage complet issu de Trakt, des autres trackers et de la lecture
  locale (séparé de votre liste de suivi, afin que la synchro bidirectionnelle de la liste de suivi n'y déverse jamais l'historique).
  Comprend un menu déroulant **Type** (Tous, Films, Séries, Téléchargé) et un filtre d'état :
  - **Tous :** les titres enregistrés dans la Bibliothèque ainsi que tout l'historique de visionnage synchronisé,
  - **Historique :** tous les films et séries vus d'après Trakt, les trackers connectés et l'historique local, du plus
    récemment vu au plus ancien,
  - **Vu :** marqués comme vus, ou séries dont tous les épisodes ont été vus,
  - **Non vu :** les titres non vus de votre Bibliothèque,
  - **Nouveautés :** les séries ayant un épisode non vu des 30 derniers jours, et les films non vus de cette année ou de
    l'année dernière.
- **Calendrier :** une grille mensuelle avec les affiches des sorties à leur date de diffusion et les épisodes du jour sélectionné à droite.
  Il suit les séries de votre Bibliothèque, vos titres de Reprendre la lecture et toutes les séries dont vous avez vu au moins un
  épisode (par exemple via l'historique Trakt).

### Franchises

**Franchises**, dans la barre latérale, affiche une carte par franchise (son logo et ses visuels, avec le nombre de séries et de films).
La page d'une franchise présente son résumé, un lien vers son wiki de fans (Memory Alpha, Wookieepedia, …) et des rangées de ses
**Séries**, **Films**, **Documentaires**, **Productions de fans** et **Featurettes**, chacune avec *Tout voir* ; le retour
depuis un titre ramène à la page de la franchise ou à la grille d'où vous venez. Les titres proviennent de Wikidata ainsi que de listes vérifiées à la main
(films de fans, documentaires, les films du MonsterVerse que Wikidata classe sous leur série, la mini-série et les webisodes de Battlestar
Galactica). Les productions sans page IMDb ont leurs propres rangées et sont lues là où
leurs auteurs les publient : **Axanar** (Internet Archive), le **Roddenberry Archive** et *Inside the Roddenberry
Archive* (YouTube).

### Pages de titre et flux

La page d'un titre affiche le logo, l'année, la durée, la classification par âge, la note IMDb, les genres, le synopsis et la distribution, ainsi que les saisons et
épisodes pour les séries (avec des badges « vu » et de progression). Le panneau des flux liste ce que vos extensions, vos torrents et
Jellyfin renvoient pour le titre ou l'épisode ; appuyez sur **D** sur un flux sélectionné (ou sur le bouton de téléchargement) pour le télécharger.
Les flux d'un titre sont conservés une demi-heure, y compris sur disque, et les résultats des plugins CloudStream 15 minutes, si bien que
rouvrir un titre (ou revenir du lecteur) les affiche immédiatement au lieu d'interroger à nouveau chaque source.
Les entrées d'extensions qui sont des listes de titres (comme les *Books* ou *Comics* de Based On) s'ouvrent sous forme de grille d'affiches de ces
titres, chacun ouvrant sa propre page.
Si vous avez importé des ZIP d'extensions ou de dépôts Kodi, ils apparaissent en haut du panneau Sources sous
**Extensions Kodi** et s'ouvrent directement dans CosmiStream (parcourir les dépôts, installer des plugins et des dépendances Python,
naviguer dans les dossiers et lire les flux résolus directement dans le lecteur mpv intégré de CosmiStream).
**Marquer comme vu**, le menu ⋯ et le clic droit permettent de marquer vu / non vu, de gérer la bibliothèque et de remplacer les métadonnées titre par titre.

Sous les bandes-annonces, **Featurettes** rassemble dans une seule rangée les making-of du titre,
les scènes coupées et les bêtisiers : ceux de TMDB, une recherche YouTube, les fichiers bonus renvoyés par vos extensions de flux et,
si la recherche dans les index torrent est activée, les versions bonus des index torrent (en tête de rangée, sur l'image de fond du titre). La
correspondance est stricte : le nom du titre doit figurer tel quel dans le nom de la vidéo (« Star Trek: The Next Generation »
n'est pas « Star Trek »), les bonus d'un film doivent mentionner son année, et les boucles musicales, publicités, listes d'anecdotes, pièges à clics, bandes dessinées
et versions de moins de 10 Mo sont écartés. Les sources issues de sites vidéo font l'objet du même soin : quand d'autres films portent le même titre
(*Macbeth*, *Dune*), une vidéo doit mentionner l'année pour être retenue.

### Le lecteur

mpv s'intègre à la fenêtre de CosmiStream sous X11/XWayland ou s'exécute dans une fenêtre Wayland native (avec mise à l'échelle
fractionnaire, VRR et HDR Wayland) — dans les deux modes, CosmiStream pilote la lecture via JSON IPC. Les commandes flottantes
affichent le titre en haut et, dans la barre inférieure, la barre de progression, les commandes de lecture, la vitesse, le volume, **Flux** (détails du flux
et pairs torrent), **Regarder ensemble**, **Chaînes** (TV en direct), les sous-titres / pistes audio, la capture d'écran et le
plein écran. Les commandes se masquent après trois secondes sans mouvement de la souris et réapparaissent quand vous la bougez.
Elles sont par défaut des cartes opaques. **Paramètres → Lecteur → Style des commandes → Translucide** les rend transparentes : sous
Windows et macOS, chaque carte est dessinée en transparence ; sous GNU/Linux et les BSD (X11 et Wayland), elles ont un effet de verre dépoli
comme le panneau de KDE Plasma, toute la fenêtre des commandes étant légèrement transparente et ce qui se trouve derrière les cartes flouté par
KWin (les autres compositeurs n'appliquent pas le flou). Une fenêtre transparente pixel par pixel, à la manière de Windows, n'est pas affichée au-dessus de la
vidéo par KWin, d'où l'approche différente sous Linux.

| Touche | Action | Touche | Action |
| --- | --- | --- | --- |
| Space / K | Lecture / pause | F | Plein écran |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Volume | M | Couper le son |
| C / A | Changer de sous-titres / d'audio | Z / X | Décalage des sous-titres −/+ 0,1 s |
| [ / ] | Plus lent / plus rapide | S | Capture d'écran |
| I | Passer l'intro | T | Panneau des pistes |
| PgUp / PgDn | Chapitre suivant / précédent (TV en direct : chaîne) | N / P | Chaîne suivante / précédente |
| G | Guide des chaînes (TV en direct) | L | Aller au direct (timeshift) |
| Esc, Backspace, Alt+← | Retour | | |

- **Pistes :** sous-titres (y compris Désactivés), pistes audio et vidéo avec langue, codec, canaux et résolution ;
  décalage des sous-titres et de l'audio ; vitesse.
- **Sous-titres en ligne :** depuis OpenSubtitles v3 et les extensions de sous-titres installées, dans vos langues préférées
  (Paramètres → Sous-titres), chargés automatiquement quand le flux n'en a aucun dans votre langue. La recherche est informée
  du fichier en cours de lecture (le nom et la taille du fichier d'un torrent, ou le nom de fichier dans l'URL d'un flux) et les sous-titres réalisés pour
  cette version (sa source, sa résolution, son codec et son groupe) passent en premier ; un fichier téléchargé est aussi identifié par son empreinte (hash).
  La piste de sous-titres du fichier dans une langue préférée est sélectionnée automatiquement.
- **Sous-titres au-dessus des commandes :** tant que les commandes du lecteur recouvrent le bas de l'image, les sous-titres remontent
  au-dessus d'elles, puis redescendent quand les commandes se masquent (bureau et Android avec mpv ou ExoPlayer, ainsi que l'application TV).
- **Le décalage des sous-titres** (Z / X) est mémorisé pour chaque titre et chaque fichier, et réappliqué à la lecture suivante.
- **Passer l'intro / le récapitulatif / le générique :** horodatages communautaires d'IntroDB, AniSkip (anime) et TheIntroDB, avec
  repli sur les chapitres intégrés ; chaque type de segment peut afficher une invite, être passé automatiquement ou être désactivé (Paramètres → Lecteur).
- **À suivre :** une carte avec compte à rebours pour l'épisode suivant, avec *Lire maintenant* / *Annuler*.
- **Torrents :** un écran de mise en mémoire tampon animé de style Stremio (anneaux pulsés concentriques, arc de progression orbital,
  titre « respirant » et pairs / seeds / vitesse / % en direct), ainsi que la santé des pairs en direct dans le lecteur (signal, pairs / seeds,
  essaim, vitesse ↓ / ↑, progression, disponibilité).
- **HDR et mise à l'échelle GPU :** passthrough natif HDR10 / HLG / Dolby Vision, repli HDR10 ou tone mapping SDR
  (Paramètres → Lecteur → Politique de négociation HDR), ainsi que des **shaders GLSL de mise à l'échelle** en un clic (NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX) et un hook
  **VapourSynth personnalisé / NVIDIA RTX VSR (`.vpy`)** optionnel sous GNU/Linux.
- **Réglages du streaming et des torrents :** Paramètres → Streaming configure le budget du cache de lecture anticipée sur disque et de mpv, le profil
  de pairs libtorrent (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), la redirection de ports du routeur et le profil de décodage / transcodage,
  et affiche l'état En ligne / Hors ligne des serveurs de streaming Stremio.
- **Quel lecteur :** Paramètres → Lecteur → *Lecteur vidéo* permet de choisir **Intégré (mpv)** (par défaut, avec repli sur VLC),
  **Intégré (VLC)** ou un **Lecteur externe** (mpv, [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna ou une commande personnalisée avec `{url}` et
  `{title}`). Les lecteurs intégrés conservent les commandes, le scrobbling Trakt, la reprise et À suivre ; les lecteurs externes ne
  reçoivent que le flux (mpv reçoit aussi le titre, la position de reprise, les sous-titres, l'apparence et les langues de vos sous-titres, ainsi que
  les en-têtes d'authentification ; VLC, vos langues de sous-titres). Dans le Flatpak, le
  lecteur externe s'exécute sur l'hôte.

### TV en direct et IPTV

**TV en direct** liste des chaînes gratuites par **Pays** et par **Catégories** (listes d'iptv-org), vos **Favoris**,
**Pluto TV**, ainsi que **Ma playlist** pour les URL de vos propres playlists M3U / M3U8, les **fichiers locaux `.m3u` / `.m3u8`
importés** (*Importer un M3U*) et l'EPG XMLTV (brut ou compressé en gzip, traité en flux pendant l'analyse, si bien que les gros guides de plusieurs jours de
plusieurs centaines de Mo fonctionnent). *Ajouter une URL de flux* lit n'importe quel flux en direct. Les chaînes géobloquées et à temps partiel
peuvent être masquées. Dans le lecteur, les flux en direct prennent en charge le timeshift (*GO LIVE* / **L**), le zapping (**N / P**,
**PgUp / PgDn**) et le guide des chaînes (**G**). CosmiStream ne fournit ni listes de chaînes ni identifiants de fournisseurs.

- **Xtream Codes :** connectez-vous avec le serveur, le nom d'utilisateur et le mot de passe de votre fournisseur. Les chaînes en direct et
  le guide des programmes du fournisseur se chargent depuis son API.
- **Portails Stalker / Ministra** (middleware des décodeurs MAG) : connectez-vous avec l'adresse du portail et l'adresse MAC
  enregistrée par votre fournisseur. Les chaînes arrivent avec leurs genres, identifiants de guide et logos.
- **Replay :** quand le fournisseur conserve une archive, le programme d'une chaîne liste les émissions déjà diffusées
  avec **Regarder**, et celle en cours avec **Depuis le début**. Cela fonctionne pour les playlists M3U dotées des attributs `catchup` /
  `catchup-source` / `catchup-days` (modes default, append, shift et Flussonic) et pour les chaînes Xtream Codes
  que le fournisseur archive.
- **Enregistrement** (bureau et téléphones / tablettes Android) :
  - **Enregistrer**, dans le lecteur en direct du bureau et dans le programme de chaque chaîne (**Enregistrer…** sur téléphone), propose : l'émission
    en cours (jusqu'à sa fin), la suivante, 30 minutes, 1 ou 2 heures, jusqu'à ce que vous l'arrêtiez (6 heures au maximum),
    ou **Programmer…** une heure de début et une durée de votre choix. Les enregistrements programmés démarrent et s'arrêtent tout seuls tant que
    l'application est ouverte.
  - **Enregistrer** télécharge une émission de replay depuis l'archive.
  - **Enregistrements** (dans l'en-tête de TV en direct sur ordinateur, une tuile parmi les sources sur téléphone) liste les enregistrements en cours,
    programmés et sauvegardés, y compris ceux des sessions précédentes, avec Arrêter, Lire et (sur ordinateur) Supprimer. Pendant un
    enregistrement, le bouton du bureau affiche un compteur rouge **● REC**.
  - Les flux simples sont copiés tels quels ; le HLS est suivi dans sa meilleure qualité, avec déchiffrement AES-128.
  - Les fichiers sont enregistrés dans `Videos/CosmiStream/Recordings` sur ordinateur et dans `Movies/CosmiStream` sur Android 10+.
  - L'application Android TV n'a pas d'enregistrement : lors des tests sur un boîtier de classe H618, il faisait saccader le défilement. La TV conserve
    le visionnage en replay.

### YouTube

Une page YouTube de style LibreTube, sans compte Google : **Abonnements** (le flux RSS public de chaque chaîne, stocké
localement), **Populaire**, **À regarder plus tard**, **Historique** et **Chaînes**, où vous pouvez importer vos abonnements depuis
NewPipe, LibreTube ou Google Takeout. Les vidéos sont lues dans le lecteur intégré via yt-dlp, avec le saut des segments SponsorBlock,
les compteurs Return YouTube Dislike et une qualité préférée (Paramètres → YouTube).

### Regarder ensemble

Regardez des films, des séries et la TV en direct de façon synchronisée avec vos amis sous GNU/Linux, Android et Android TV via le
protocole **Syncplay**. Définissez un serveur (le serveur public `syncplay.pl:8999` ou le vôtre), un nom de salon (*Aléatoire* en crée un,
*Copier* le partage), un nom d'affichage et un mot de passe facultatif sur la page **Regarder ensemble**, ou rejoignez un salon depuis le
bouton *Regarder ensemble* du lecteur. *Connexion auto à la lecture* rejoint le salon dès que vous lancez une vidéo.
La connexion passe en TLS quand le serveur le permet (c'est le cas de `syncplay.pl`), et **Masquer ce que je
regarde** envoie un titre générique au lieu du vrai. Seul le nom du fichier est partagé, jamais une URL ou un chemin complet.

### Téléchargements et fichiers locaux

- **Téléchargements :** les flux HTTP(S) directs et les torrents depuis les pages de titre, ainsi que les films / épisodes Jellyfin. La
  page Téléchargements affiche la progression, la taille, la vitesse, le temps restant et les pairs, avec Pause / Reprendre, Annuler, Supprimer le fichier, Ouvrir le dossier,
  Lire et *Lire pendant le téléchargement* pour les torrents. Les téléchargements HTTP s'exécutent deux à la fois, reprennent après un redémarrage et
  vérifient d'abord l'espace libre. *Partager après le téléchargement* (Paramètres → Téléchargements, désactivé par défaut) partage les torrents
  terminés jusqu'à la fermeture de CosmiStream. Les fichiers sont enregistrés dans `$XDG_VIDEOS_DIR/CosmiStream` (ou `~/Videos/CosmiStream`).
- **Fichiers locaux :** lisez les MKV / MP4 / WebM / AVI / MOV / TS / FLAC et d'autres formats via *Ouvrir un fichier…* (**Ctrl+O**), par glisser-déposer (un
  dossier est lu comme une playlist), en collant un chemin ou une URL `file://` dans *Rechercher ou coller un lien*, ou avec
  `cosmistream /path/movie.mkv`. Les sous-titres placés à côté de la vidéo avec le même nom de base se chargent automatiquement. La rangée
  *Fichiers locaux* de l'Accueil conserve les 12 fichiers les plus récents avec leur position de reprise.

### Extensions, Boutique et Sources web

- **Extensions** liste les extensions Stremio installées, les extensions Kodi importées en ZIP (activer / désactiver / **Installer dans Kodi**
  dans `~/.kodi/addons/` / supprimer) et les intégrations natives. **Ajouter l'extension** installe n'importe quelle extension compatible Stremio
  à partir de l'URL de son manifeste, et **Importer un ZIP Kodi** importe des fichiers `.zip` locaux d'extensions ou de dépôts Kodi.
  CosmiStream prend aussi en charge les liens `stremio://` natifs (avec enregistrement en un clic comme gestionnaire par défaut dans
  Paramètres → Sources et extensions sous GNU/Linux), de sorte que les boutons *Install* des sites d'extensions s'ouvrent directement dans CosmiStream.
  Les catalogues navigables des extensions Stremio activées apparaissent automatiquement sous forme de rangées sur l'Accueil.
- **Paramètres → Boutique** parcourt les extensions communautaires de [stremio-addons.net](https://stremio-addons.net/),
  la collection officielle de Stremio, **le dépôt officiel Omega de Kodi** et tous les **ZIP de dépôts Kodi importés** :
  recherche, filtre par type (Tous, Kodi, Flux, Catalogues, Sous-titres, Films, Séries, TV, Anime), vue en grille ou en liste,
  **Importer un ZIP Kodi**, **Installer / Désinstaller**, **Configurer** (Stremio) et **Ouvrir sur Kodi.tv / Télécharger le ZIP**
  (Kodi). Le catalogue est mis en cache pendant 12 heures (*Actualiser* le recharge).
- **Sources web** (Extensions → Sources web) est une liste configurable de sites proposant des médias gratuits : entrées
  intégrées pour [IHavenoTV](https://ihavenotv.com/) (documentaires), [Famelack](https://famelack.com/) (TV en direct,
  radio, webcams), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) et
  [supercartoons.net](https://supercartoons.net/), ainsi que vos propres sources HTTPS (*Ajouter une source web*).
- La recherche optionnelle dans des index torrent publics (Bitsearch, BT4G ; Paramètres → Streaming, sur ordinateur) est isolée derrière son propre
  fournisseur ; ses éventuelles défaillances n'affectent jamais le reste de la lecture. Les résultats apparaissent comme des sources distinctes dans le sélecteur de sources.

### Jellyfin, Emby et Silo

La même intégration fonctionne avec les serveurs **Jellyfin**, **Emby** et **Silo** (ils partagent l'API de Jellyfin ; le type de
serveur est détecté via `/System/Info/Public`, et le chemin de base `/emby` d'Emby est pris en charge). Connectez-vous dans **Paramètres →
Intégrations → Serveur Jellyfin / Emby / Silo** sur ordinateur ou **Paramètres → Jellyfin / Emby / Silo** sur Android (les adresses
du réseau local comme `192.168.1.10:8096` fonctionnent ; une URL `/web/…` collée est raccourcie). L'Accueil affiche les rangées *Reprendre la lecture*, *À suivre* et *Derniers ajouts* du serveur ; la Bibliothèque liste ses médiathèques.
La lecture se fait en lecture directe (les en-têtes d'authentification sont transmis à mpv via IPC, jamais sur sa ligne de commande), se replie sur le
transcodage HLS du serveur et propose un menu Qualité (Original, 20 … 1 Mbit/s) qui conserve la position et le choix des pistes, ainsi que
les sous-titres externes, la reprise, le suivi de progression et À suivre. La musique est lue comme une file audio, les photos s'ouvrent dans une
visionneuse plein écran, et les livres sont téléchargés puis ouverts dans votre application par défaut. Seul le jeton d'accès est stocké
(`jellyfin.properties`, mode 600) ; votre mot de passe n'est jamais enregistré.

### Trakt et trackers de visionnage

Tous les trackers de visionnage sont réunis dans **Paramètres → Trackers**, avec une vue d'ensemble unifiée **Tout synchroniser maintenant**. L'historique
synchronisé est fusionné directement dans la Bibliothèque, et la lecture est scrobblée vers chaque tracker connecté :

- **Trakt :** la connexion ouvre trakt.tv dans votre navigateur (PKCE, aucun secret nécessaire ; flux QR / code sur Android TV) ;
  autorisez-y CosmiStream puis revenez. Chaque partie peut être activée ou désactivée : **Scrobbling** (lecture / pause /
  arrêt depuis les flux d'extensions, les téléchargements et Jellyfin), **Historique des vus** (bidirectionnel, avec tous les titres vus
  visibles dans la Bibliothèque), **Liste à voir et bibliothèque** (bidirectionnel) et **À suivre sur l'accueil**. Vous pouvez aussi enregistrer votre propre
  application API Trakt. CosmiStream utilise Trakt mais n'est ni approuvé ni certifié par Trakt.
- **Trackers libres et auto-hébergés :** **MediaTracker** (MIT — historique complet, envoi de la liste de suivi et des titres vus), **Ryot**
  (GPL-3.0 — scrobbling par webhook « Jellyfin sink » + récupération optionnelle de l'historique via GraphQL), **Yamtrack** (AGPL-3.0 — scrobbling par
  webhook Jellyfin), **Watcharr** (MIT — authentification JWT + récupération des vus/prévus) et **Webhook de scrobbling personnalisé**
  (Jellyfin Webhook ou JSON CosmiStream pour Home Assistant, n8n ou tout récepteur auto-hébergé).
- **Trackers en ligne :** **Letterboxd** (synchro du flux RSS public du journal par nom d'utilisateur + import CSV de `watched.csv`,
  `diary.csv` et `watchlist.csv` sur ordinateur), **Simkl** (OAuth par PIN / jeton, historique des films, séries et anime,
  liste de suivi et scrobbling) et **MDBList** (clé d'API personnelle, synchro de l'historique des vus et de la liste de suivi).
- **Anime : AniList et MyAnimeList :** connectez-vous depuis **Paramètres → Trackers → Anime**. Le navigateur
  revient vers CosmiStream, ou vous collez l'adresse qu'il affiche. Quand vous avez vu 80 % d'un épisode ou d'un film
  d'anime, sa progression dans votre liste augmente (jamais l'inverse), et le dernier épisode le marque comme terminé. CosmiStream
  trouve la bonne entrée en recherchant l'identifiant IMDb du titre dans la table de correspondance ouverte [ARM](https://arm.haglund.dev).
  Les titres qui ne sont pas des anime n'y ont pas d'entrée, donc rien n'est envoyé pour eux.

Les identifiants sont stockés de façon privée (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`, mode 600
sur ordinateur ; exclus des sauvegardes Android).

### Référence des paramètres

Les Paramètres comportent un en-tête de profil, un champ **Rechercher dans les paramètres** (Entrée ouvre le premier résultat) et les sections suivantes :

| Groupe | Section | Contenu |
| --- | --- | --- |
| Préférences | **Interface** | Langue de l'application (détectée automatiquement d'après l'appareil parmi 14 langues), mode d'interface (Bureau / TV 10-foot), zoom de l'interface, taille du texte, disposition de la navigation (rail latéral / barre supérieure), barre de titre CosmiStream (GNU/Linux, BSD, GNU/Hurd ; après redémarrage), confidentialité |
| | **Lecteur** | Choix du lecteur vidéo et de sa fenêtre (intégrée X11/XWayland, Wayland natif HDR/VRR ou fenêtre séparée), options de lecture (son surround, décodage matériel, pause à la réduction de la fenêtre), options de l'application de bureau, segments à passer (intro/récapitulatif/générique), compte à rebours À suivre, politique HDR, style des commandes, shaders GLSL de mise à l'échelle et VapourSynth (`.vpy`) |
| | **Streaming** | Taille du cache, profil de pairs libtorrent (Par défaut / Doux / Rapide / Ultra rapide / Personnalisé), redirection de ports du routeur, profil de transcodage et vérification de l'état des serveurs de streaming Stremio |
| | **Sous-titres** | Langues préférées, chargement automatique, sources de sous-titres |
| | **Métadonnées** | Sources (Cinemeta ; TMDB avec une clé), langue (par défaut celle de l'appareil), clés d'API |
| | **Synchro et notes** | Sources de notes (MDBList, notes des épisodes), raccourci vers les Trackers |
| Intégrations | **Sources et extensions** | Vue d'ensemble des fournisseurs connectés, enregistrement comme gestionnaire par défaut de `stremio://`, gestionnaire d'extensions |
| | **Jellyfin** · **Trackers** · **YouTube** | Connexion et options pour Jellyfin, Trakt + les trackers libres/en ligne, et YouTube |
| Cet appareil | **Téléchargements** | Dossier de téléchargement, partage (seeding), historique des fichiers locaux |
| | **À propos** | Version, recherche de mises à jour, sauvegarde auto, export / restauration, code source et retours |
| Compte | **Gérer les profils** | Tuiles de profil (changer / modifier), ajout de profil, nom et image, sélecteur de profil |
| CosmiStream | **Thèmes** | 10 thèmes intégrés, thèmes personnalisés, import / export JSON |
| | **Boutique** | Catalogue d'extensions communautaires |

**Zoom de l'interface et taille du texte.** Sous X11, Java ne peut mettre à l'échelle les fenêtres entières que par des nombres entiers, CosmiStream gère donc
lui-même sa mise à l'échelle. **Zoom de l'interface** (80–200 %) met à l'échelle le texte, les icônes et les espacements ; **Auto** suit l'échelle de votre bureau (par
exemple, KDE Plasma à 150 % donne 135 %) ou la résolution de l'écran. **Taille du texte** (100–175 %) agrandit le texte en
plus du zoom. Les deux s'appliquent après un redémarrage.

**Profils et images.** Chaque profil peut utiliser une image intégrée, votre propre photo (recadrée en carré) ou son initiale sur
une couleur. Les profils n'existent que sur cet appareil.

**Thèmes.** Event Horizon (par défaut), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian et Cosmic Light, ainsi que vos propres thèmes (créez, importez ou exportez des palettes JSON).

**Métadonnées.** Les titres, synopsis et visuels proviennent de Cinemeta (avec les affiches et images de fond de metahub). Avec une clé
TMDB, TMDB ajoute la distribution complète avec photos, les bandes-annonces et les biographies dans votre langue de métadonnées ; MDBList (avec une clé) et
Rotten Tomatoes ajoutent les notes IMDb / RT / Metacritic.

**Sauvegarde, restauration et sélecteur de fichiers.** Paramètres → À propos exporte les profils, la bibliothèque, l'état « vu », les thèmes, les extensions
et les paramètres dans un fichier JSON portable, restaure les sauvegardes créées sur ordinateur ou sur Android, et conserve jusqu'à cinq instantanés
locaux automatiques (quotidiens, hebdomadaires ou à chaque démarrage). Depuis la 0.3.7, les sauvegardes contiennent aussi vos **dépôts et plugins
CloudStream** et vos **extensions Kodi** (les ZIP jusqu'à 16 Mo sont intégrés ; les plus volumineux installés depuis un dépôt sont téléchargés à nouveau).
Comme les extensions exécutent du code, la restauration liste chaque plugin et extension avec son hôte de téléchargement et n'installe que
ceux que vous laissez cochés ; les paramètres qui exécutent des commandes ou des scripts (commande de lecteur personnalisée, script VapourSynth) ne sont jamais
restaurés. Les sauvegardes contiennent les URL de vos extensions (qui incluent souvent des clés debrid) et vos identifiants IPTV : gardez-les donc privées. Les boîtes de dialogue d'ouverture / d'enregistrement / d'import de fichiers sur ordinateur sont celles du système (le portail XDG sous Linux, BSD et dans le Flatpak ; les boîtes natives sous Windows et macOS) ; en mode TV, ou sans portail, c'est le sélecteur de CosmiStream respectant le thème (barre latérale Emplacements, filtre
de recherche en direct, glisser-déposer) qui est utilisé ; sur Android, CosmiStream utilise le sélecteur de fichiers système quand il est disponible et
se replie automatiquement sur son propre sélecteur de fichiers intégré (avec Emplacements, accès au stockage USB/SD et à MediaStore) sur les
boîtiers Android TV et les appareils minimalistes qui n'ont pas de sélecteur local.

## Android et Android TV

Nécessite **Android 8.0 (API 26) ou plus récent** (utilise libmpv intégré avec repli automatique sur libVLC).
Paramètres → Lecture → *Moteur de lecture* peut aussi confier chaque
vidéo à [Just Player](https://github.com/moneytoo/Player), un bon choix pour le Dolby Vision sur les appareils compatibles
(les fichiers Profile 7 sont lus en Profile 8.1 sans la couche d'amélioration ; le résultat dépend du matériel de l'appareil).
CosmiStream transmet le titre, la position de départ et le flux (via un relais local quand des en-têtes de requête sont nécessaires) et
récupère la position d'arrêt, si bien que la reprise, les marques « vu » et Reprendre la lecture continuent de fonctionner. Il figure aussi dans le
panneau *Partager et caster* du lecteur sous le nom *Ouvrir dans Just Player*.

**Dolby Vision et HDR10+, dans l'application.** Les flux DV / HDR10+ sont lus dans le lecteur propre à CosmiStream (mêmes commandes, pistes,
reprise, saut de l'intro et À suivre). Sur ordinateur, le moteur est mpv avec libplacebo (`gpu-next`) : il applique le RPU Dolby
Vision (remodelage IPT du profil 5, profil 7 avec sa couche d'amélioration complète, profil 8) et les métadonnées HDR10+, avec un
tone mapping dynamique image par image. Le Dolby Vision est reconnu d'après le nom du flux et d'après le fichier lui-même (mpv indique
le profil DoVi, affiché dans le panneau Flux du lecteur). Paramètres → Lecteur → *Mode Dolby Vision et HDR10+* le désactive.
Le Flatpak embarque mpv 0.42 avec FFmpeg 9.1 et libplacebo ; l'AppImage utilise le mpv du système (0.36+ requis pour le
Dolby Vision). Sur Android, un moteur ExoPlayer (Media3) intégré utilise le décodeur Dolby Vision matériel de l'appareil, ou
Just Player peut être utilisé comme application externe.

L'application Android couvre le même terrain : Accueil (y compris **les rangées de catalogue des extensions installées**), Découvrir, Bibliothèque
(avec les filtres `All | History | Watchlist` affichant l'historique de visionnage complet de Trakt et des trackers), Calendrier, pages de titre avec
leurs flux, le lecteur mpv/libVLC (pistes, sous-titres en ligne, saut de l'intro / du récapitulatif / du générique, compte à rebours À suivre,
SponsorBlock, politique HDR, **les 18 shaders GLSL de mise à l'échelle** — NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS,
Anime4K, FSRCNNX — et la mise en mémoire tampon animée des torrents de style Stremio), les extensions compatibles Stremio (avec prise en charge native
des liens `stremio://`), **les dépôts CloudStream et les plugins `.cs3`** (exécutés nativement via DexClassLoader,
avec résolution Cloudflare dans une WebView et contournement SNI), **la Boutique communautaire et Kodi** ainsi que **Importer un ZIP Kodi**,
les torrents (avec, dans **Paramètres → Streaming**, l'état des serveurs, la taille du cache, les profils torrent et les options de transcodage),
Jellyfin, la TV en direct (avec **import local de M3U/M3U8 et d'EPG XMLTV**) et Pluto TV, les épisodes YouTube officiels (via
NewPipeExtractor) et une page YouTube, le menu unifié **Paramètres → Trackers** (Trakt, MediaTracker, Ryot, Yamtrack,
Watcharr, webhook personnalisé, Letterboxd, Simkl, MDBList), Regarder ensemble, la détection automatique de la langue de l'appareil parmi
14 langues, un sélecteur de fichiers Android intégré en repli sur les appareils sans sélecteur système local, des profils avec
images intégrées, les sauvegardes et **Sources** (Sources web). Les Paramètres sont identiques à ceux du bureau, avec recherche, cartes groupées et
un affichage sur deux volets sur tablette et TV. Android TV utilise une **interface TV cinéma** dédiée (rail gauche avec icônes et libellés pour
**Accueil**, **Découvrir**, **Documentaires**, **Théâtre**, **Dessins animés**, **Franchises**, **TV en direct**, **Bibliothèque** et **Paramètres**,
anneaux de focus à double contraste de style Stremio,
bandeau pleine largeur avec aperçu en direct de l'élément sélectionné, rangée Top 10 du jour, cartes Reprendre la lecture en 16:9 avec des légendes nettes
sur 2 lignes), publie une **chaîne CosmiStream sur l'écran d'accueil** et des entrées Reprendre la lecture dans **Lire ensuite** (« Sıradakine geç »)
directement dans le lanceur Android TV, et s'enregistre proprement auprès des distributeurs **UnifiedPush** (**Sunup**,
ntfy, NextPush) pour les notifications de sorties envoyées par votre
[notificateur auto-hébergé](#notificateur-auto-hébergé-nouveaux-épisodes-et-sorties). Aucun service Google n'est nécessaire.

### CosmiStream TV (application Android TV)

**CosmiStream TV** est un APK distinct de la même application, conçu pour les boîtiers Android TV / Google TV et les téléviseurs connectés
(`app.cosmistream.android.tv`, il s'installe donc à côté de l'application pour téléphone et conserve ses propres paramètres). Obtenez-le depuis le
[dépôt F-Droid de Barış](#installation), [Obtainium](#installation) ou la page des versions (`CosmiStream-TV-<version>-arm64.apk`
pour les boîtiers 64 bits, `…-armv7.apk` pour les anciens boîtiers 32 bits, `…-x86_64.apk` / `…-x86.apk` pour les boîtiers Intel). Son outil de mise à jour
intégré n'installe jamais que l'APK TV correspondant au processeur du boîtier. Ce qu'il fait différemment de l'application pour téléphone :

- **Toujours la mise en page TV « 10-foot »**, sur n'importe quel appareil, avec le rail pour croix directionnelle décrit plus haut.
- **La qualité d'image, à la manière du téléviseur.** *Paramètres → Pipeline vidéo et HDR → Traitement d'image TV* (activé par défaut) lit
  chaque vidéo via le décodeur matériel du téléviseur, directement sur son plan vidéo, afin que le processeur d'image du téléviseur
  y travaille pleinement : **Sony Cognitive Processor XR / X1** (mise à l'échelle XR, XR Contrast, XR Motion Clarity),
  LG α, Samsung, Philips, TCL et d'autres. Les shaders GLSL ne sont alors pas utilisés. Si un fichier ne peut pas être lu de cette façon, le
  lecteur se replie de lui-même sur mpv / libVLC. Les chaînes de TV en direct restent sur mpv (formats IPTV, zapping rapide).
- **HDR natif.** Le HDR10, le HLG, le Dolby Vision et le HDR10+ font passer le téléviseur en mode HDR avec les métadonnées propres au flux.
  Cela inclut les vidéos YouTube HDR (VP9.2 / AV1 10 bits), qui ne sont choisies que si l'écran signale le HDR. Sur un
  écran SDR, ou avec *Politique de négociation HDR* réglée sur TONE_MAP / FORCE_SDR, le HDR est converti par tone mapping dans mpv. (L'application pour
  téléphone ne le fait qu'avec la politique réglée sur PASSTHROUGH ; en AUTO, elle conserve mpv et ses shaders.)
- **Adapter la fréquence d'images** (activé par défaut) : l'écran passe à la fréquence d'images de la vidéo (23,976 / 24 / 25 / 50 /
  59,94 / 60 Hz), si bien que les films sont lus sans saccades 3:2. Il revient au mode normal à la fermeture du lecteur.
- **Des torrents plus rapides :** le profil de pairs *Rapide* par défaut, et le Wi-Fi maintenu en mode haute performance / faible latence
  pendant la lecture d'un torrent (les boîtiers TV économisent agressivement l'énergie du Wi-Fi). Une connexion filaire et, si votre routeur
  le permet, *Paramètres → Streaming → Ouvrir les ports du routeur* sont ce qui aide le plus.
- **Sa propre intégration au lanceur :** les chaînes de l'écran d'accueil, Lire ensuite et les tuiles des chaînes en direct ouvrent toujours
  CosmiStream TV, même si l'application pour téléphone est installée sur le même appareil.
- **Un sélecteur de fichiers adapté à la télécommande :** l'ouverture de fichiers M3U / XMLTV, de ZIP d'extensions, de sauvegardes et d'images utilise toujours
  le sélecteur de CosmiStream piloté à la croix directionnelle (clés USB, Download, Movies…) au lieu de celui du système, pensé pour le tactile.
- **Léger sur les boîtiers peu puissants :** un Accueil leanback dont les rangées ne construisent que les cartes visibles à l'écran, des visuels en 16 bits, pas d'animations
  de bannière ni de changements d'image de fond minutés, des tampons de lecture dimensionnés selon la RAM du boîtier, mpv démarré seulement quand une vidéo en a besoin
  et arrêté hors du thread de l'interface (aucun gel en quittant une vidéo ou l'application), et des formats YouTube limités à ce que
  le boîtier décode matériellement (H.264 sur les boîtiers sans VP9 / AV1). L'application TV n'a ni téléchargements ni enregistrement de la TV en
  direct (ce sont des fonctions pour téléphone / tablette) ; le visionnage en replay fonctionne.
- **YouTube dans le lecteur principal :** les vidéos YouTube, les bandes-annonces et les chaînes YouTube en direct s'ouvrent dans le lecteur propre à CosmiStream,
  avec reprise et SponsorBlock.
- **Des chaînes du lanceur toujours à jour :** les chaînes Populaire / À venir / Bibliothèque, et une chaîne **TV en direct** de vos chaînes
  favorites (iptv-org, Famelack, Pluto TV…) avec leurs logos, qui lit la chaîne en direct sur la tuile lorsqu'elle est
  sélectionnée. Les chaînes utilisent l'icône d'application que vous avez choisie dans *Paramètres → Thèmes → Icône de l'app*.

## Fichiers et confidentialité

CosmiStream n'a ni compte, ni publicité, ni statistiques, ni télémétrie. Sous GNU/Linux, tout se trouve dans
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (le Flatpak utilise son propre dossier de configuration isolé) :

| Fichier / dossier | Contenu |
| --- | --- |
| `profiles.txt`, `avatars/` | Noms et images des profils |
| `playback.properties` | Paramètres de l'application et du lecteur (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Bibliothèque et marques « vu » |
| `addons.txt`, `addons/` | Extensions Stremio installées et leurs manifestes en cache |
| `kodi-addons.json`, `kodi-addons/` | Archives ZIP d'extensions et de dépôts Kodi importées |
| `trakt.properties`, `trakt_state.json` | Jetons Trakt (mode 600) et état de synchro / d'historique |
| `trackers.properties`, `trackers_state.json` | Jetons / clés des autres trackers (mode 600) et historique en cache |
| `jellyfin.properties` | Serveur Jellyfin et jeton d'accès (mode 600) |
| `youtube.json` | Abonnements YouTube, À regarder plus tard, historique |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Favoris de la TV en direct et playlist M3U importée |
| `web_sources.txt` | Vos Sources web |
| `downloads.json`, `local_media.json` | Liste des téléchargements et historique des fichiers locaux |
| `themes/` | Thèmes personnalisés |
| `backups/` | Sauvegardes automatiques |
| `marketplace-*.json`, `marketplace-kodi.xml` | Cache du catalogue de la Boutique (Stremio et Kodi) |

Sur ordinateur, le dossier de configuration est réservé à votre utilisateur (mode 700) et les fichiers contenant des clés ou des jetons sont en mode 600.
Sur Android, les URL des extensions, les identifiants IPTV et le mot de passe de Regarder ensemble sont exclus de la sauvegarde dans le cloud et du
transfert entre appareils d'Android, et les jetons sont retirés des messages de journal.

Services réseau utilisés : Cinemeta / metahub (titres et visuels), les extensions que vous installez, les catalogues de la Boutique
(stremio-addons.net, api.strem.io, mirrors.kodi.tv et tout dépôt Kodi importé) quand vous ouvrez la Boutique,
TMDB / MDBList quand vous ajoutez leurs clés, Wikidata et Wikipédia (franchises, résumés, titres), Wikimedia Commons (logos des
franchises), l'Internet Archive, Odysee, PeerTube, BitChute et d'autres sites vidéo pour les sources issues de sites vidéo et les productions
de fans, TVmaze pour les affiches de saison sans clé TMDB (Paramètres → Métadonnées →
*Affiches de saison*), IntroDB / AniSkip / ani.zip / TheIntroDB pour les horodatages de saut, Bitsearch / BT4G
quand la recherche dans les index torrent est activée, Trakt (notes, commentaires et titres associés ; votre compte uniquement
si vous vous connectez), tous les autres trackers de visionnage que vous connectez (MediaTracker, Ryot, Yamtrack, Watcharr, RSS
Letterboxd, Simkl, MDBList ou webhooks personnalisés), YouTube (via yt-dlp / NewPipeExtractor), SponsorBlock, les extensions de sous-titres,
iptv-org et Pluto TV pour la TV en direct, CodeFloe pour la recherche de mises à jour, le serveur Syncplay que vous choisissez pour Regarder ensemble,
et les pairs BitTorrent quand vous lisez un torrent. Les pairs torrent voient votre adresse IP (un VPN est recommandé), et
la redirection de ports du routeur UPnP / NAT-PMP est désactivée sauf si vous l'activez (Paramètres → Streaming → Ouvrir les ports du routeur).

Les pages de titre interrogent aussi TVmaze (titre d'origine d'une série, son service de streaming et résumés
d'épisodes), tabii (résumés de ses séries) et les catalogues de National Theatre at Home, Marquee TV et Globe Player
(productions scéniques). Les logos sont chargés depuis les sites des services eux-mêmes ou depuis TMDB.

## Sécurité

- **Bac à sable des extensions :** sur ordinateur, les plugins CloudStream `.cs3` s'exécutent hors de l'application, dans un
  processus de travail par dépôt (quatre au plus à la fois), et chaque extension Kodi dans son propre processus Python.
  Ils gardent l'accès à Internet ; tout ce qu'ils renvoient (URL de flux, en-têtes, sous-titres) est validé. Sans bac à
  sable fonctionnel, ils ne s'exécutent pas. Paramètres → Extensions → **Bac à sable des plugins** indique le mode actif.
  - **GNU/Linux :** **bubblewrap** masque votre dossier personnel, les jetons de CosmiStream, D-Bus et l'affichage ; sur
    x86_64 et ARM64, un filtre seccomp bloque en plus les sockets Unix. Les plugins ne peuvent que lire le code converti.
  - **Flatpak :** un sous-bac à sable `flatpak-spawn --sandbox` avec le même filtre seccomp.
  - **Windows :** un AppContainer (Internet seulement, aucun accès à vos fichiers) et un objet de travail (job object)
    qui limite les processus et la mémoire.
  - **macOS :** un profil `sandbox-exec` sans accès à vos fichiers, au trousseau ni aux jetons de CosmiStream.
  - La CI lance l'autotest du bac à sable de l'application sous Windows et macOS ; au-delà, ces deux bacs à sable ont peu
    servi.
  - **BSD et GNU/Hurd :** il n'y a pas de bac à sable, les extensions ne s'exécutent donc pas.
- **Extensions sous Android :** les plugins CloudStream s'exécutent dans un processus isolé, sans autorisations ni réseau
  (l'application se connecte pour eux). Les extensions Kodi sont renforcées, mais considérez qu'elles peuvent atteindre
  tout ce qu'atteint CosmiStream, vos comptes compris : n'installez que celles en qui vous avez confiance.
- **Confiance envers les extensions :** l'ajout d'un dépôt CloudStream ou l'installation d'un ZIP Kodi demande une confirmation une fois, les plugins
  ne sont téléchargés qu'en HTTPS, et chaque `.cs3` installé est épinglé par son SHA-256 et vérifié avant son chargement. Les dépendances des extensions
  Kodi sont listées pour approbation avant leur installation.
- **Mises à jour signées :** chaque version fournit `SHA256SUMS` et `SHA256SUMS.sig` (Ed25519). L'outil de mise à jour du bureau vérifie
  les deux à l'aide de la clé publique intégrée à l'application ; les mises à jour Android sont protégées par la clé de signature de l'APK.
- **Réseau :** les extensions ne peuvent pas rediriger des requêtes vers votre réseau local, les identifiants Jellyfin et Kodi ne suivent jamais
  les redirections, les liens magnet et les liens venant d'autres applications demandent confirmation avant la lecture, et mpv vérifie toujours les certificats TLS.
- **Signalement :** merci de signaler les problèmes de sécurité en privé via le dépôt CodeFloe ou GitHub.

## Compiler depuis les sources

### Bureau (GNU/Linux ; le même jar fonctionne sur tous les systèmes de bureau)

Nécessite **JDK 17+** et **Gradle** (pour le module partagé `:core`) :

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

Pour les autres systèmes, copiez le jar dans `dist/desktop-jars/` et lancez `packaging/build-jpackage.sh windows` (sous
Windows, avec JDK 17+ et 7-Zip) ou `packaging/build-jpackage.sh macos` (sous macOS), ou `packaging/build-portable.sh`
pour l'archive BSD / GNU/Hurd. `packaging/natives/README.md` explique les compilations de libtorrent pour FreeBSD et GNU/Hurd.

`desktop/cloudstream-bridge/build.sh` compile le petit jar adaptateur qui permet à l'application de bureau d'exécuter les plugins CloudStream `.cs3`
(leur propre recherche, la recherche d'épisodes, `loadLinks` et les extracteurs), afin que leurs flux soient lus directement dans le
panneau Sources. L'environnement d'exécution des plugins qu'il utilise (la bibliothèque JVM de CloudStream, Kotlin, OkHttp, Jsoup et dex2jar, ~24 Mo,
épinglé par SHA-256 dans `desktop/src/main/resources/cloudstream/runtime.lock`) est téléchargé par l'application la première fois
qu'un plugin CloudStream est utilisé. Sans l'adaptateur, l'application se replie sur un simple extracteur de pages. Les requêtes
CloudStream fragmentent le ClientHello TLS afin que le filtrage par nom d'hôte (SNI) des FAI ne les réinitialise pas ; définissez
`COSMISTREAM_SNI_BYPASS=0` pour le désactiver. Les liens magnet / `.torrent` des plugins sont lus et téléchargés comme ceux de
Torrentio. Les sites protégés par une vérification Cloudflare sont ouverts dans un navigateur de la famille Chromium installé (Chromium,
Chrome, Brave, Edge, Vivaldi, ou `COSMISTREAM_BROWSER`) avec son propre profil CosmiStream ; la fenêtre n'apparaît à
l'écran que lorsque la vérification nécessite un clic, et le cookie d'autorisation obtenu est réutilisé pour ce site.

Sur Android, Paramètres → Sources et extensions → Plugins CloudStream ajoute des dépôts et installe des plugins `.cs3`,
qui s'exécutent nativement (DexClassLoader) avec la bibliothèque CloudStream fournie ; les vérifications Cloudflare utilisent une WebView.

Le lanceur passe `--add-exports=java.desktop/sun.awt` et `--add-opens=java.desktop/sun.awt.X11` afin que mpv puisse être
intégré à la fenêtre sous X11/XWayland (via l'identifiant de sa fenêtre X11). Le mode Wayland natif (Paramètres → Lecteur → Fenêtre
vidéo, ou repli automatique dans les sessions Wayland pures) exécute mpv directement sous Wayland via JSON IPC, sans avoir besoin
d'un identifiant de fenêtre X11.

- **AppImage :** `packaging/build-appimage.sh` (utilise `appimagetool` d'AppImageKit ; l'AppDir est généré dans
  `dist/CosmiStream.AppDir`).
- **Flatpak :** `packaging/build-flatpak.sh` (runtime Freedesktop 26.08 avec l'extension OpenJDK 17 ; manifeste
  dans `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

La signature des versions lit `COSMISTREAM_KEYSTORE` (chemin), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` et
`COSMISTREAM_KEY_PASSWORD` dans l'environnement ; sans eux, les APK de version sont signés avec la clé de débogage. Les règles keep de R8
se trouvent dans `android-app/proguard-rules.pro`.

## Notificateur auto-hébergé (nouveaux épisodes et sorties)

`notifier/` est un service optionnel et auto-hébergé (Java 17, aucune dépendance tierce, GPLv3) qui envoie
des notifications **UnifiedPush** à l'application Android pour les nouveaux épisodes des séries suivies ainsi que pour les films suivis à venir et
sortis, à partir des données de sortie de Cinemeta. Les messages sont au format WebPush standard (chiffrés selon la RFC 8291,
signés VAPID) et fonctionnent donc avec n'importe quel distributeur UnifiedPush, comme ntfy.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Placez-le derrière un proxy inverse TLS et saisissez son URL et son jeton dans l'application. Chaque appareil enregistre aussi sa propre
clé aléatoire, afin que les autres détenteurs du jeton ne puissent ni modifier ni supprimer son abonnement ; les points de terminaison push doivent être des hôtes
HTTPS publics, et `/test` est soumis à une limite de débit. Consultez
[`notifier/README.md`](notifier/README.md) pour la configuration, l'API HTTP et le format des messages.

## Compilations et publications automatisées

`.github/workflows/build.yml` compile, à chaque push et pull request, les APK Android de version minifiés par R8 (un par ABI plus un APK universel), une
AppImage GNU/Linux, un bundle Flatpak, l'installateur et le zip Windows, l'image disque macOS, l'archive portable BSD / GNU/Hurd,
les paquets TV Tizen et webOS et le jar du notificateur (ainsi qu'une compilation de test de l'image conteneur). Dans la CI, définissez les secrets du dépôt `COSMISTREAM_KEYSTORE_B64` (keystore en base64) et les trois secrets
de signature ci-dessus ; le fichier de mapping R8 est publié en tant qu'artefact pour désobfusquer les traces de plantage. Toutes les actions sont épinglées
sur des SHA de commit, et appimagetool ainsi que le runtime AppImage sont épinglés et leurs sommes de contrôle vérifiées.

Les tags correspondant à `v*` signent un fichier `SHA256SUMS` avec le secret `COSMISTREAM_UPDATE_SIGNING_KEY` (Ed25519, PEM PKCS#8 ;
la publication échoue sans lui) et le publient, avec son `SHA256SUMS.sig` et les artefacts, dans la GitHub Release ; le
même job les reproduit dans la [version CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases) correspondante (la source pour Obtainium et
le dépôt F-Droid de Barış) via `packaging/forgejo-release.sh`, en créant la version si nécessaire. Pour rester largement dans le
quota de pièces jointes de CodeFloe, les fichiers principaux (APK ARM, AppImage, Flatpak et jar du notificateur) sont envoyés
directement sur CodeFloe pour les 3 dernières versions, tandis que les APK universels et x86/x86_64, plus volumineux — ainsi que les pièces jointes
des versions plus anciennes ou remplacées — sont liés en tant que fichiers de version externes Forgejo pointant vers la GitHub Release.
Les tags avec un `-suffixe` (par exemple `v0.2.0-beta.1`) deviennent des préversions. Tout est compilé uniquement sur les runners GitHub,
et les jobs s'ignorent eux-mêmes si les Actions de CodeFloe récupèrent le workflow. L'étape de miroir nécessite un
secret `CODEFLOE_TOKEN` (jeton d'accès CodeFloe avec droit d'écriture sur le dépôt) et refuse de publier quand les
secrets de signature des versions sont absents, si bien que des APK signés avec la clé de débogage n'arrivent jamais sur CodeFloe.

## État des tests

Ce qui est vérifié, et comment, à la version 0.7. « Expérimental » dans
[Installation](#installation) signifie qu'une plateforme est compilée et vérifiée par la CI mais n'a guère été utilisée sur de vrais appareils.

**Vérifié par la CI à chaque push** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)) :

| Paquet | Vérifications automatiques |
|---|---|
| APK Android et Android TV | tests unitaires du cœur (`:core:jvmTest`), compilation de version avec R8 |
| AppImage et Flatpak GNU/Linux | tests unitaires du cœur, compilation |
| Windows `.msi` et `.zip` | compilation uniquement (pas encore de vérification du démarrage); autotest du bac à sable des plugins |
| macOS `.dmg`, Apple Silicon et Intel | l'application du `.dmg` démarre et tourne pendant 45 s sans rapport de plantage, avec une capture d'écran (celle d'Apple Silicon montre l'écran des profils, les menus dans la barre des menus de macOS et la barre de titre aux couleurs du thème) ; la bibliothèque libtorrent4j fournie se charge et une session torrent tourne pendant 15 s ; on vérifie que le lanceur et l'environnement Java correspondent au processeur du `.dmg`; autotest du bac à sable des plugins |
| Bibliothèque libtorrent4j pour macOS Intel | compilée à partir des sources v2.1.0-35 de libtorrent4j ; fonctions JNI exportées comparées à celles de l'amont, tests de fumée natifs et Java, liée uniquement aux bibliothèques du système |
| Application Samsung Tizen / LG webOS | vérification JavaScript |
| Notificateur auto-hébergé | tests unitaires |
| Bibliothèques torrent FreeBSD / GNU/Hurd (tags de version) | compilées dans des VM ; test de fumée natif, test de fumée Java sous FreeBSD |
| Versions publiées | `SHA256SUMS` signé et signature vérifiée avec la clé de mise à jour des applications |

**Essayé à la main :**

- GNU/Linux (KDE Plasma sous X11 et Wayland) : l'AppImage et le Flatpak, y compris la barre de titre propre à l'application et
  le menu global dans le panneau de Plasma.
- Android : les APK sur un téléphone, une tablette, un boîtier Android TV (Allwinner H618 : fonctionne bien, parfois un peu lent) et
  dans une machine virtuelle.
- Windows : l'installateur `.msi` dans une machine virtuelle (le `.zip` portable pas encore), y compris la barre de titre propre à
  l'application.
- Application Samsung Tizen / LG webOS : en tant que page web dans un navigateur de bureau.

**Pas encore testé. Testeurs bienvenus :** le mainteneur ne peut pas tester ces éléments. Si vous le pouvez, essayez la dernière version
et [ouvrez un ticket](https://codefloe.com/BarisBayraktar/CosmiStream/issues) en indiquant ce qui a fonctionné et ce qui n'a pas fonctionné
(Paramètres → À propos → Signaler un problème remplit les informations de votre système).

- Le `.wgt` Samsung et l'`.ipk` LG sur un vrai téléviseur (seule la version navigateur a été essayée).
- macOS à la main : le `.dmg` Apple Silicon et le `.dmg` Intel au-delà de la vérification du démarrage par la CI (la VM macOS ci-dessous
  n'a jamais réussi à terminer l'installation de Ventura, elle est donc mise de côté pour l'instant).
- Windows : le `.zip` portable (la CI se contente de le compiler ; il n'y a pas encore de vérification du démarrage).
- CosmiStream TV sur davantage de boîtiers et de téléviseurs, comme un téléviseur Sony Android TV (envoyez les lignes `CosmiFrames` de Paramètres →
  À propos → Journal de l'application ; elles indiquent quel profil de rendu l'appareil a reçu).

**Tester CosmiStream TV comme sur un boîtier TV d'entrée de gamme.** `packaging/android-tv-emulator.sh [app.apk]` crée et démarre un
émulateur Android TV 12 calqué sur un boîtier Allwinner H618 (4 cœurs, 4 Go de RAM, un tas Java de 384 Mo, un espace utilisateur
uniquement 32 bits) et installe l'APK indiqué. Utilisez l'APK `x86` : il s'exécute dans un processus 32 bits, comme `armeabi-v7a` sur ces
boîtiers. `SLOW_CORES=1` l'exécute sur les cœurs E d'un processeur Intel hybride, `HEAP_MB` / `RAM_MB` / `CORES` modifient le reste. Il
nécessite KVM et un affichage ; les plantages apparaissent avec `adb logcat -b crash -d` et dans le rapport propre à l'application au démarrage suivant.

**Tester l'application macOS Intel sans Mac.** `packaging/macos-vm-qemu.sh` exécute macOS Ventura dans QEMU/KVM avec
OpenCore (la configuration [OSX-KVM](https://github.com/kholia/OSX-KVM), épinglée) : il télécharge l'image de récupération de Ventura
auprès d'Apple, crée le disque et démarre l'installateur (`--no-installer` ensuite, `--delete` pour supprimer la VM ;
les téléchargements restent dans `~/.cache/cosmistream-macos-vm` jusqu'à ce que vous supprimiez ce dossier). Il
nécessite un processeur Intel avec VT-x, KVM avec `ignore_msrs=1` (le script affiche la commande) et, pour une fenêtre, le backend GTK
ou SDL de QEMU (sous Arch, `qemu-ui-gtk` ; sans lui, l'écran est accessible en VNC sur `localhost:5900`).
`packaging/macos-vm.sh` fait de même dans VirtualBox, mais la récupération de Ventura ne détecte pas le clavier de VirtualBox sur
tous les hôtes. La licence d'Apple n'autorise les VM macOS que sur du matériel Apple. État : sur le seul PC essayé jusqu'ici, l'installation de Ventura
n'a pas abouti (kernel panics) ; les scripts restent disponibles pour qui voudra aller plus loin.

## Organisation du projet et documentation complémentaire

| Chemin | Description |
| --- | --- |
| `core/` | Logique partagée Kotlin Multiplatform : fournisseurs, métadonnées, saut / À suivre, modèles de lecture, outil de mise à jour |
| `desktop/` | Application de bureau pour GNU/Linux, Windows, macOS, les BSD et GNU/Hurd (Java Swing, mpv intégré ou en fenêtre native via JSON IPC, libtorrent4j) |
| `tv-app/` | Application web TV pour Samsung Tizen / LG webOS |
| `android-app/` | Application Android et Android TV |
| `notifier/` | Notificateur UnifiedPush auto-hébergé optionnel |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), archives portables BSD / GNU/Hurd et Libre, bibliothèques natives libtorrent, métadonnées AppStream, scripts de publication |
| `guix.scm` | Paquets GNU Guix : CosmiStream Libre (compilé depuis les sources, GNU/Linux-libre) et son application web (GNU/Hurd) |
| `fastlane/` | Métadonnées F-Droid / boutiques et journaux des modifications |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) : vue d'ensemble de l'architecture
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md) : protocole des extensions Stremio, Trakt, Jellyfin, Kodi et limites des torrents
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md) : chaîne de lecture, segments à passer, À suivre et HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md) : feuille de route

## Licence

CosmiStream est un logiciel libre : vous pouvez le redistribuer et/ou le modifier selon les termes de la
[GNU General Public License](LICENSE) telle que publiée par la Free Software Foundation, soit la version 3 de la
licence, soit (à votre choix) toute version ultérieure.

Ce que contient aussi chaque paquet : [mentions des logiciels tiers](THIRD-PARTY-NOTICES.md) (en anglais).
