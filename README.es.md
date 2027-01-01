<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (oscuro)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (claro)" width="180" />
</p>

# CosmiStream

[![Disponible en Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Disponible en el repositorio F-Droid de Barış](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · **Español** · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream es un centro multimedia libre (GPLv3+) que antepone la privacidad, para **GNU/Linux**, **Android** y **Android TV**, con
compilaciones experimentales para **Windows**, **macOS**, los **BSD** (FreeBSD, OpenBSD, NetBSD, DragonFly BSD),
**GNU/Hurd** y **smart TV Samsung (Tizen) / LG (webOS)**.
Reúne en un solo reproductor las fuentes de tus complementos, torrents, tu propio servidor Jellyfin / Emby / Silo, archivos locales, TV en vivo y contenido oficial
de YouTube, con Trakt, rastreadores de visionado FOSS y en la nube, un calendario de estrenos, interfaz de TV de 10 pies tanto en
Android TV como en PC, y Ver juntos (Watch Together), sin anuncios, analíticas, cuentas ni servicios de Google.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **La revisión humana es bienvenida.** Si lees el código, pruebas una compilación o revisas la seguridad, abre una incidencia o un pull request en [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream): cada hallazgo ayuda.
>
> **Aviso sobre el uso de IA.** Soy estudiante de astrofísica y no tenía experiencia previa desarrollando apps de centro multimedia, así que CosmiStream se ha desarrollado
> con una ayuda sustancial de IA bajo mi dirección, pruebas, revisión e iteración.
>
> Por transparencia, alojo mis proyectos de software desarrollados con ayuda de IA en CodeFloe, con una réplica en GitHub cuando procede,
> y no en Codeberg. Reservo mi cuenta de Codeberg para la investigación y el software sin ayuda de IA o con muy poca
> ayuda de IA.
>
> CosmiStream sigue siendo software libre: su código fuente es público, su uso de ayuda de IA se declara abiertamente,
> y la revisión y las contribuciones de la comunidad son bienvenidas.

## Capturas de pantalla

### TV y móvil

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Inicio en Android TV y en un móvil" />
      <h3>Inicio</h3>
      Un cartel de lo más popular, el Top 10 de hoy y filas de Cinemeta, tus complementos, Jellyfin y Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="La página de una serie en Android TV y en un móvil" />
      <h3>Páginas de títulos</h3>
      Valoraciones, reparto, temporadas y todas las fuentes de tus complementos, torrents, plugins y Jellyfin en una sola lista.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="El reparto y los tráileres de una película en Android TV" />
      <h3>Reparto, episodios y tráileres</h3>
      Temporadas y episodios con sus imágenes, el reparto y tráileres que se reproducen en la app.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Dibujos animados en Android TV y Descubrir en un móvil" />
      <h3>Descubrir, documentales y dibujos animados</h3>
      Explora por tipo y género, además de documentales, dibujos animados y teatro gratuitos desde sus propios sitios.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Una lista de canales de TV en vivo en Android TV" />
      <h3>TV en vivo</h3>
      Canales gratuitos por país y categoría, Pluto TV, tus propias listas M3U, portales Xtream Codes y Stalker, con
      guías de TV y catch-up (TV a la carta).
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Ajustes de apariencia de los subtítulos con vista previa en vivo en Android TV" />
      <h3>Subtítulos</h3>
      Subtítulos en línea en tus idiomas, y su tamaño, color y fondo con vista previa en vivo.
    </td>
  </tr>
</table>

### En el escritorio

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="Inicio en la app de escritorio en GNU/Linux" />
      <h3>Inicio</h3>
      La misma biblioteca en GNU/Linux, Windows, macOS y los BSD, en una ventana con la barra de título propia de CosmiStream.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="La página de una serie con sus temporadas y episodios en la app de escritorio" />
      <h3>Páginas de títulos</h3>
      Temporadas, episodios, valoraciones y todas las fuentes, con un punto recordado desde el que reanudar.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="El reproductor de escritorio con sus controles" />
      <h3>Reproductor</h3>
      mpv dentro de la ventana (de forma nativa en Wayland), con subtítulos, fuentes, envío a otros dispositivos y Ver juntos.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Canales de TV en vivo con su guía de programación en la app de escritorio" />
      <h3>TV en vivo</h3>
      Canales por país y categoría con lo que se emite ahora y a continuación, además de Xtream Codes, portales Stalker, tus propias
      listas de reproducción, catch-up y grabación.
    </td>
  </tr>
</table>

### Ajustes

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Ajustes de la interfaz" />
      <b>Interfaz</b><br />Zoom, tamaño del texto, idioma, modo TV, barra de título y diseño de navegación.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Ajustes de apariencia de los subtítulos con vista previa en vivo" />
      <b>Audio y subtítulos</b><br />Idiomas, subtítulos en línea y su aspecto con vista previa en vivo.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Ajustes del reproductor" />
      <b>Reproductor</b><br />Motor del reproductor, Dolby Vision, decodificación por hardware, sonido envolvente y saltar segmentos.
    </td>
  </tr>
</table>

## Contenido

- [Capturas de pantalla](#capturas-de-pantalla)
- [Características destacadas](#características-destacadas)
- [Registro de cambios](#registro-de-cambios)
- [Instalación](#instalación)
- [Primeros pasos](#primeros-pasos)
- [Guía de escritorio](#guía-de-escritorio)
  - [Inicio, Descubrir, Biblioteca y Calendario](#inicio-descubrir-biblioteca-y-calendario)
  - [Franquicias](#franquicias)
  - [Páginas de títulos y fuentes](#páginas-de-títulos-y-fuentes)
  - [El reproductor](#el-reproductor)
  - [TV en vivo e IPTV](#tv-en-vivo-e-iptv)
  - [YouTube](#youtube)
  - [Ver juntos](#ver-juntos)
  - [Descargas y archivos locales](#descargas-y-archivos-locales)
  - [Complementos, Tienda y Fuentes web](#complementos-tienda-y-fuentes-web)
  - [Jellyfin, Emby y Silo](#jellyfin-emby-y-silo)
  - [Trakt y rastreadores](#trakt-y-rastreadores)
  - [Referencia de ajustes](#referencia-de-ajustes)
- [Android y Android TV](#android-y-android-tv)
  - [CosmiStream TV (la app de Android TV)](#cosmistream-tv-la-app-de-android-tv)
- [Archivos y privacidad](#archivos-y-privacidad)
- [Seguridad](#seguridad)
- [Compilar desde el código fuente](#compilar-desde-el-código-fuente)
- [Notificador autoalojado](#notificador-autoalojado-nuevos-episodios-y-estrenos)
- [Compilaciones y publicaciones automatizadas](#compilaciones-y-publicaciones-automatizadas)
- [Estado de las pruebas](#estado-de-las-pruebas)
- [Estructura del proyecto y más documentación](#estructura-del-proyecto-y-más-documentación)
- [Aviso sobre el uso de IA](#ai-disclosure)
- [Licencia](#licencia)

## Características destacadas

- **Una biblioteca para todo:** complementos compatibles con Stremio, **repositorios y plugins `.cs3` de CloudStream**
  (de forma nativa en Android y mediante un puente dex2jar en GNU/Linux, con fuentes directas en Fuentes), ZIP de
  complementos y repositorios de Kodi (con un navegador de Kodi y un entorno de ejecución de Python integrados en escritorio), torrents que se reproducen mientras
  se descargan, Jellyfin (películas, series, música, fotos, libros), archivos locales, descargas, TV en vivo / IPTV, Pluto TV y
  episodios completos oficiales de canales de YouTube verificados.
- **Franquicias:** Star Trek, Star Wars, el MCU, DC, el MonsterVerse, la Tierra Media, Doctor Who y
  más, cada una con sus series, películas, documentales, **reportajes** y **producciones de fans** (Axanar, el
  Roddenberry Archive y otras películas de fans reproducidas directamente desde donde las publican sus autores), a partir de Wikidata,
  listas revisadas a mano y YouTube.
- **Un reproductor de verdad con escalado por GPU:** mpv integrado en la ventana en X11/XWayland o ejecutándose de forma nativa en Wayland
  con escalado fraccionario, VRR y HDR de Wayland (VLC como alternativa, o cualquier reproductor externo que elijas), con selección
  de pistas, subtítulos en línea emparejados con la versión que se reproduce (y elevados por encima de los controles mientras estos se muestran),
  saltar intro / resumen / créditos, A continuación, SponsorBlock, gestión de HDR, estado de los pares
  del torrent, **18 preajustes GLSL de escalado y nitidez** (NVIDIA NIS, escalado neuronal ArtCNN, estilo Sony Reality Creation
  XR, AMD CAS, Anime4K v4, FSRCNNX) tanto en escritorio como en Android, y un gancho de filtro opcional **VapourSynth / NVIDIA
  RTX VSR (`.vpy`)** en GNU/Linux.
- **Sincronización y rastreadores:** **Ajustes → Rastreadores** unificado, que combina Trakt (scrobbling, historial de visionado completo directamente
  en la Biblioteca, lista de seguimiento bidireccional y A continuación) con rastreadores FOSS autoalojados (**MediaTracker**, **Ryot**,
  **Yamtrack**, **Watcharr**, webhooks personalizados de Jellyfin/JSON) y rastreadores en la nube (**Letterboxd**, **Simkl**,
  **MDBList**), progreso de listas de anime en **AniList / MyAnimeList**; insignias de visto por título y un
  Calendario de estrenos de las series que sigues.
- **Interfaz de TV de cine de 10 pies (Android TV, Samsung / LG y PC):** diseño de cine con una barra lateral de iconos a la izquierda en Android TV y
  una barra superior en Samsung / LG (**Inicio**, **Descubrir**, **Documentales**, **Teatro**, **Dibujos animados**, **Franquicias**
  en Android TV, **TV en vivo**, **Biblioteca**, **Ajustes**), un fino anillo de foco en el color de acento del tema con el póster enfocado resaltando como
  las tarjetas del lanzador de Android TV, cabecera a sangre completa con vista previa en vivo del elemento enfocado, fila numerada Top 10 de hoy, títulos de tarjeta
  limpios en 2 líneas, almacenamiento en búfer animado de torrents, **canales de la pantalla de inicio de Android TV y sincronización con Play Next** (un canal de TV en vivo
  con tus canales destacados que se reproduce en directo al enfocarlo), navegación fluida con mando / teclado en PC y un cambio instantáneo
  al modo TV en el PC de escritorio (`Ctrl+Shift+T`).
- **Ver juntos:** reproducción sincronizada con amigos mediante el protocolo Syncplay (escritorio, Android, TV).
- **Tienda de complementos y catálogos de Inicio:** explora e instala más de 700 complementos de la comunidad desde stremio-addons.net,
  la colección oficial de Stremio y el repositorio oficial de Kodi (además de subir archivos `.zip` de complementos y repositorios
  de Kodi y enlaces nativos `stremio://`); los complementos de catálogo instalados aparecen automáticamente como filas en Inicio.
- **A tu manera:** detección automática del idioma del dispositivo entre **14 idiomas** (con selección manual en Ajustes →
  Interfaz), perfiles locales con imágenes de perfil integradas o tu propia foto, una selección de fondos dibujados para "Elige un perfil"
  (astro y cine, ciencia ficción, cómic) teñidos según tu tema, 10 temas más temas JSON personalizados,
  los diálogos de archivos del sistema en escritorio (con un selector propio adaptado al tema para el modo TV y para dispositivos Android / Android TV
  sin selector de archivos del sistema), zoom de la interfaz y tamaño del texto, copia de seguridad y restauración.
- **Como en casa en el escritorio:** una barra de título dibujada con el tema de la app (estilo Breeze: el icono de la app, ∨ ∧ y un círculo
  de cierre, esquinas redondeadas; los diálogos muestran su título centrado) en Windows, y opcionalmente en GNU/Linux, BSD y GNU/Hurd; en macOS una barra de título con el tema
  y los semáforos nativos. Menús (**Archivo**, **Ir**, **Vista**, **Ayuda**) en el menú global del escritorio: el panel de
  Plasma en X11 y Wayland, paneles de estilo Unity y la barra de menús de macOS.
- **Privado y reforzado:** sin anuncios, sin analíticas, sin telemetría, sin cuenta. Todo se guarda en tu dispositivo.
  En el escritorio (GNU/Linux, Windows, macOS), los complementos de CloudStream y Kodi se ejecutan en un sandbox sin acceso a tu carpeta personal, y las actualizaciones
  de escritorio solo se instalan si su firma de publicación se verifica (consulta [Seguridad](#seguridad)).

## Registro de cambios

Las versiones más recientes; [todas las versiones](https://codefloe.com/BarisBayraktar/CosmiStream/releases) tienen
sus notas completas. Las aplicaciones de escritorio, Android y Android TV muestran **Novedades** antes de instalar
una actualización, con las notas de todas las versiones desde la tuya (como máximo, las 10 últimas).

**0.7.10**

- Picture-in-Picture rediseñado en PC, Android y YouTube (±10 s, ajuste a esquinas, cambio de canal y relación de aspecto real)
- Fondos de la aplicación en PC (Ajustes → Temas): Noche estrellada, Nebulosa cósmica, Aurora boreal, Constelaciones, Brillo de cine e imagen personalizada
- Logotipos reales de complementos y diálogo «Añadir complemento» rediseñado con vista previa en vivo
- Vista previa de tráilers al pasar el cursor ahora con sonido, indicador de carga y en «Seguir viendo»
- Interruptor «Recibir notificaciones de nuevos episodios» en series en los 13 idiomas
- Corregido el temblor del Calendario y rediseñado el menú de exportación a Google Calendar y `.ics`

**0.7.9**

- El Calendario ya está también en móviles y TV: los episodios de las series que sigues, mes a mes
- Añade todos los próximos episodios, o solo uno, a tu propio calendario; la TV muestra un código QR para el
  teléfono
- Cientos de textos que seguían en inglés están traducidos y se han corregido muchos errores menores
- La búsqueda de Ajustes también encuentra las opciones de cada página
- Android TV: al terminar un episodio, el siguiente se puede iniciar con el mando, y ningún mensaje tapa la imagen
  cuando no hay subtítulos
- Samsung, LG: A continuación: el siguiente episodio empieza solo o te pregunta antes (Ajustes → Reproducción)

**0.7.8**

- Las páginas de título muestran dónde ver, con los logotipos de los servicios; las producciones teatrales enlazan a
  National Theatre at Home, Marquee TV o Globe Player, y la página Teatro enumera los servicios de teatro
- Cada perfil tiene su propio tema y color de acento
- Las series rodadas en tu idioma muestran su propio título («Çırak»), y se completan las sinopsis de episodios que
  faltan, en tu idioma si existe
- Inicio de sesión de Trakt en la TV u otro dispositivo: escanea un código QR y aprueba en el móvil, sin escribir nada
- Las fuentes que no tienen un título ya no dicen «la búsqueda falló»
- Los campos de búsqueda y los menús de lista están traducidos; en Android TV la barra lateral ya no corta los nombres
- El modo oscuro forzado del móvil ya no atenúa los botones ni pone un brillo tras los títulos
- Samsung, LG: Dónde ver, un tema por perfil y títulos y sinopsis de episodios en tu idioma también están aquí;
  cambiar el nombre del perfil en uso ya no pasa a otro

**0.7.7**

- Los títulos se muestran en el idioma de los metadatos en los pósteres, en Inicio, en las fichas y en el
  reproductor (si hay traducción)
- Los episodios sin nombre propio se nombran en el idioma de la aplicación
- Las fechas siguen el formato del idioma de la aplicación

**0.7.6**

- Android, Android TV: Instalar o quitar un plugin ya no hace saltar la lista, y las páginas conservan su posición
  al actualizarse
- Escritorio: Usa menos memoria, y los plugins de CloudStream recién instalados están listos en menos de la mitad de
  tiempo
- Escritorio: Desplazamiento más fluido en Inicio, Descubrir y TV en vivo
- TV en vivo: el programa siguiente ya no es el que se está emitiendo
- Insignias «En cines» y «En el teatro» en los carteles
- A partir de la próxima actualización, las Novedades se muestran en el idioma de la aplicación

**0.7.5**

- **Apps de Android más pequeñas**: la del teléfono ocupa unos 37 MB menos y la de Android TV unos 15 MB menos.
- **Continuar desde Inicio**: al terminar un episodio, el siguiente empieza desde la misma fuente.
- **Reproductor externo**: un botón propio en el reproductor, en el escritorio y en Android. En teléfonos el
  reproductor tiene menos botones y un panel con pestañas; sincronización, imagen y HDR están en Más.
- **Distintivo HDR**: el reproductor muestra HDR10, HDR10+, HLG o Dolby Vision.
- Repositorios de CloudStream de la comunidad en el Marketplace; las listas de fuentes ya no pierden entradas al
  volver a abrir un título.
- Nuevas ventanas de actualización, novedades y mensajes, y muchas traducciones.

**0.7.4**

- **Los complementos, lejos de tus datos**: en Android, los plugins de CloudStream se ejecutan en un proceso
  aislado, y también los complementos de Kodi donde el dispositivo lo permite. Windows y macOS ahora también los
  ejecutan en un sandbox, y en GNU/Linux ya no se ejecutan sin él.
- **Reanudar con la misma fuente**: Reproducir, Seguir viendo y el siguiente episodio inician la última fuente
  usada, en el escritorio, Android y Android TV.
- **Sonido envolvente**: el audio convertido para televisores Samsung / LG conserva el 5.1, y el escritorio y
  Android tienen un nuevo ajuste de passthrough de audio.
- La Tienda está en Complementos en el escritorio y Android, ahora con plugins de CloudStream.
- Android / Android TV: las filas de Inicio se pueden ocultar y reordenar, y Atrás vuelve al mismo lugar. La
  aplicación de TV ocupa unos 40 MB menos y muestra los catálogos de los complementos.
- Escritorio: los diálogos de archivos del sistema, una fila HDR en el panel de transmisión del reproductor y un
  instalador `.exe` para Windows.
- La sincronización con Trakt ya no puede borrar elementos de la Biblioteca, y las grabaciones sobreviven a los
  cortes de red.
- Android 8.0 es ahora la versión más antigua compatible.

**0.7.3**

- El modo TV del escritorio funciona como la aplicación de Android TV: la tarjeta enfocada resalta en lugar de
  llevar un marco blanco, su fila se desliza por debajo, la página sigue a la fila enfocada y el banner cambia con
  un fundido al título enfocado.
- Nuevos paquetes para GNU/Linux en ARM64 y Windows 11 en ARM (Windows en ARM no puede reproducir torrents).
- **Novedades** en el diálogo de actualización: nuevo en Android y Android TV, ya no se salta en el escritorio, y
  en Ajustes → Acerca de en los televisores Samsung / LG.
- **Los televisores Samsung / LG y el PC se comunican cifrados**: el PIN se usa una vez para emparejar y nunca se
  envía. Actualiza CosmiStream en ambos y vuelve a emparejarlos.
- **Los inicios de sesión guardados y las claves de los complementos están cifrados**: con el llavero del sistema en
  el escritorio y con Android Keystore en móviles y Android TV. Las copias de seguridad pueden llevar contraseña.
- Android: las grabaciones programadas empiezan con la aplicación cerrada y tras un reinicio, y una interrumpida
  continúa.
- Android: las actualizaciones comprueban la firma de la versión en todas las versiones de Android, y la aplicación
  del móvil ya no pide acceso a todos los archivos.
- Android / Android TV: Inicio se abre al instante con sus últimas listas, y los pósteres se guardan en el
  dispositivo en lugar de descargarse de nuevo en cada inicio y desplazamiento.
- Muchas correcciones de seguridad y estabilidad en todas las aplicaciones.

**0.7.2**

- Escritorio: el vídeo vuelve a verse dentro del reproductor en el modo Wayland nativo de KDE Plasma.
- Escritorio: los gestores de tareas muestran el proceso como CosmiStream en lugar de java.

**0.7.1**

- Franquicias: Star Trek, Star Wars, el MCU, DC, la Tierra Media, Doctor Who y más, cada una con sus series,
  películas, documentales, producciones de fans y contenidos extra.
- Contenidos extra en cada ficha: detrás de las cámaras, escenas eliminadas y tomas falsas.
- Los subtítulos suben por encima de los controles del reproductor, corresponden al archivo en reproducción y
  recuerdan su retardo.
- Más fuentes de vídeo: Internet Archive, PeerTube, BitChute y Odysee.

**0.7.0**

- TV en directo: Xtream Codes, portales Stalker / Ministra, catch-up y grabación (escritorio, teléfonos y
  tabletas).
- AniList y MyAnimeList; más de un servidor Jellyfin / Emby / Silo; las aplicaciones en 14 idiomas.
- Android TV: navegación flotante, perfiles de renderizado y correcciones de bloqueos y uso de memoria en
  dispositivos lentos.
- Escritorio: barra de título propia de CosmiStream y menú global; streaming de torrents en Mac con Intel.

## Instalación

- **Repositorio F-Droid de Barış (F-Droid / Droid-ify / Neo Store):** [página de configuración y código QR](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - URL del repositorio: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Incluye tanto **CosmiStream** (`app.cosmistream.android`, móviles y tabletas) como **CosmiStream TV**
    (`app.cosmistream.android.tv`, [la app de Android TV](#cosmistream-tv-la-app-de-android-tv)).
  - Huella SHA-256 del repositorio: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** pulsa la insignia *Disponible en Obtainium* de arriba para seguir directamente las versiones de CodeFloe. Para la app de TV usa
  [CosmiStream TV en Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (dispositivos de 64 bits; en uno de 32 bits cambia el filtro de APK a `-armv7`).
- **Descarga directa:** cada [versión en CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (replicada en [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)) incluye:
  - APK de Android por ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) y un APK universal,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` y `…-x86.apk`,
    [CosmiStream TV](#cosmistream-tv-la-app-de-android-tv) para Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` para GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, un paquete Flatpak,
  - `CosmiStream-<version>-linux-arm64.tar.gz` para GNU/Linux en ARM64 (Java incluido),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (instalador) y `…-windows-x86_64.zip` (portátil) para Windows 10/11,
  - `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` para Windows 11 en ARM (sin streaming de torrents),
  - `CosmiStream-<version>-macos-arm64.dmg` para macOS en Apple Silicon y `…-macos-x86_64.dmg` para Mac con Intel
    (macOS 11 o posterior),
  - `CosmiStream-<version>-unix-portable.tar.gz` para FreeBSD, OpenBSD, NetBSD, DragonFly BSD y GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, la [edición libre FSDG](#cosmistream-libre-fsdg) para
    GNU/Linux-libre y GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) y `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, el [notificador autoalojado](#notificador-autoalojado-nuevos-episodios-y-estrenos) opcional.

### Requisitos en GNU/Linux

- **Java 17 o posterior** para el AppImage (el Flatpak incluye su propio entorno de ejecución).
- **mpv** para la reproducción (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC** sirve como
  alternativa automática o como reproductor elegido.
- **bubblewrap** (`bwrap`; el AppImage lo necesita para los complementos de CloudStream y Kodi, que solo se ejecutan en un
  sandbox). La mayoría de las distribuciones ya lo incluyen junto con Flatpak; la versión Flatpak usa en su lugar su
  propio sub-sandbox. Si falta o no puede crear un sandbox (Ubuntu restringe con AppArmor los espacios de nombres de
  usuario sin privilegios), los complementos no se ejecutan y la app te dice por qué.
- **Python 3** (`/usr/bin/python3`) para los complementos de Kodi en escritorio.
- Funciona tanto en **X11** como en **Wayland** (Wayland nativo y XWayland):
  - **Dentro de CosmiStream (X11 / XWayland):** integra mpv directamente en la ventana de CosmiStream.
  - **Ventana nativa de Wayland (Ajustes → Reproductor → Ventana de vídeo, o alternativa automática en Wayland puro sin XWayland):**
    lanza mpv de forma nativa en Wayland con `--wayland-app-id`, escalado fraccionario, VRR, HDR de Wayland
    (`--target-colorspace-hint=yes`) y control remoto completo de CosmiStream y sincronización de pantalla completa mediante JSON IPC.
    En **KDE Plasma**, **Hyprland** y **Sway** (y otros compositores con el IPC de Sway) se reproduce *dentro del reproductor*:
    Wayland no permite colocar la ventana de una app dentro de la de otra, así que el compositor sitúa la ventana sin bordes de mpv sobre
    el área de vídeo del reproductor (KWin mediante un pequeño script de KWin, los demás mediante `hyprctl` / `swaymsg`) y la mantiene
    ahí cuando la ventana se mueve, cambia de tamaño o pasa a pantalla completa, con los controles de CosmiStream encima. Los clics, la rueda
    y las teclas del reproductor sobre el vídeo van a CosmiStream. GNOME no ofrece ninguna forma de colocar la ventana de otra app (haría
    falta una extensión de Shell), así que allí y en otros entornos mpv mantiene su propia ventana.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (experimental)

El instalador y el zip portátil incluyen su propio entorno de ejecución de Java, **mpv** y **yt-dlp**; no hace falta nada más.
Usa el `.msi` para instalar CosmiStream (entrada en el menú Inicio, actualizaciones mediante el instalador), o descomprime el `.zip`
en cualquier lugar y ejecuta `CosmiStream.exe` (las actualizaciones sustituyen la carpeta descomprimida). mpv se reproduce dentro de la ventana de CosmiStream.
**ffmpeg** no viene incluido: sin él, las descargas de YouTube usan formatos de un solo archivo (la reproducción no se ve afectada); pon
`ffmpeg.exe` en el `PATH` para obtener la mejor calidad. Ajustes → YouTube → *Instalar copia propia* descarga `yt-dlp.exe` si
quieres un yt-dlp más reciente que el incluido. Los ajustes se guardan en `%APPDATA%\CosmiStream` y las cachés en
`%LOCALAPPDATA%\cosmistream`. El motor VLC no está disponible en Windows (el control remoto de VLC allí no tiene socket
local), así que siempre se usa mpv. Los complementos se
ejecutan en un AppContainer de Windows (consulta [Seguridad](#seguridad)).

La desinstalación (`.msi` / `.exe`) quita los controladores de enlaces que CosmiStream registró para tu usuario. Antes
de borrar una carpeta portátil descomprimida, ejecuta `CosmiStream.exe --unregister-links`. A mano: borra en
`HKCU\Software\Classes` las claves `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` que sigan apuntando a `CosmiStream.exe`.

### macOS (experimental)

Hay dos `.dmg`: `…-macos-arm64.dmg` para Apple Silicon y `…-macos-x86_64.dmg` para Mac con Intel, ambos para
macOS 11 o posterior, ambos con Java y yt-dlp incluidos y con streaming de torrents (libtorrent4j original solo publica una
biblioteca para Apple Silicon; la de Intel se compila desde el mismo código fuente en la CI). Instala mpv con Homebrew
(`brew install mpv`) o MacPorts. mpv se reproduce en su propia ventana, y los controles de CosmiStream funcionan como mando a distancia.
Arrastra CosmiStream a *Aplicaciones*. La app está firmada ad hoc, no notarizada: la primera vez, haz clic derecho sobre ella en
el Finder y elige *Abrir*. Los menús de CosmiStream están en la barra de menús de la parte superior de la pantalla. Las actualizaciones descargan el
`.dmg` para la CPU de tu Mac. Los ajustes se guardan en `~/Library/Application Support/CosmiStream`.

### BSD y GNU/Hurd (experimental)

`CosmiStream-<version>-unix-portable.tar.gz` se ejecuta con el Java 17+ y el mpv del sistema:

| Sistema | Instalar los requisitos |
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

La carpeta descomprimida se actualiza sola (mantenla con permisos de escritura para tu usuario; una instalación para todo el sistema con `PREFIX=/usr/local` se
actualiza ejecutando como root el `install.sh` del nuevo tarball; después la app enlaza a la versión publicada).

Son escritorios X11, así que mpv se reproduce dentro de la ventana de CosmiStream, como en GNU/Linux. El streaming de torrents en FreeBSD
usa la compilación propia de libtorrent de CosmiStream (`.github/workflows/natives.yml`); libtorrent4j original no tiene compilación para
él, ni para OpenBSD, NetBSD o DragonFly BSD, donde funciona todo excepto las fuentes de torrents.

**GNU/Hurd** aún no tiene una adaptación de OpenJDK (la última fue un OpenJDK 7 experimental para Hurd de 32 bits), así que la app de
escritorio no puede ejecutarse allí. En su lugar, `./bin/cosmistream` abre la **app web de CosmiStream** (la app de TV, que también funciona en
navegadores de escritorio) en Firefox (`apt install firefox-esr`). Por sí sola explora catálogos y reproduce fuentes de complementos y fuentes
directas; para torrents y plugins de CloudStream / Kodi, ejecuta CosmiStream en otro ordenador, activa allí
**Ajustes → Streaming → App de TV** e introduce su dirección y PIN en **Ajustes → CosmiStream en tu red**
de la app web. Cualquier sistema puede abrir la app web con `./bin/cosmistream --web`. La compilación de libtorrent para Hurd
(`natives.yml`, con `packaging/natives/hurd-libtorrent-routes.patch`) está lista para cuando llegue Java.

### CosmiStream Libre (FSDG)

CosmiStream es software libre (GPL-3.0-or-later) en todas partes. **CosmiStream Libre** sigue además las
[Directrices para distribuciones de sistemas libres](https://www.gnu.org/distros/free-system-distribution-guidelines.html) de GNU, para
distribuciones avaladas por la FSF en **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) y en **GNU/Hurd**: nunca
ofrece, recomienda ni instala software privativo. En comparación con la versión normal, prescinde de:

- repositorios de plugins de CloudStream y repositorios / zips de complementos de Kodi (código de terceros con licencia desconocida o
  privativa),
- UMedia (no es software libre) y el preajuste NVIDIA RTX VSR (requiere el controlador privativo de NVIDIA); el gancho de VapourSynth
  se mantiene,
- Chrome, Edge y Vivaldi para la comprobación de Cloudflare (solo Chromium / ungoogled-chromium),
- el actualizador automático y la descarga del binario de yt-dlp: tu distribución compila y actualiza todo desde el código fuente.

Los servicios de red (complementos de Stremio, Trakt y otros rastreadores, Jellyfin, OpenSubtitles) no son software que se ejecute en
tu ordenador y siguen disponibles. El streaming de torrents usa libtorrent4j (MIT) con libtorrent (BSD-3), ambos libres.

**GNU Guix** lo compila todo desde el código fuente, libtorrent y libtorrent4j incluidos, con [`guix.scm`](guix.scm):

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

En GNU/Hurd, donde Guix no tiene OpenJDK, `cosmistream-libre-web` (también en `guix.scm`) instala la app web con un
lanzador `cosmistream-web` para GNU IceCat o Firefox.

En otras distribuciones libres, usa `CosmiStream-Libre-<version>-portable.tar.gz` como el tarball portátil anterior
(Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Cualquier compilación arranca como Libre con `-Dcosmistream.libre=true` o
`COSMISTREAM_LIBRE=1`. En Guix, los complementos se ejecutan en el sandbox de bubblewrap con acceso de solo lectura a `/gnu/store`.

### Smart TV: Samsung Tizen y LG webOS (experimental)

`tv-app/` es una app web independiente para televisores que no pueden ejecutar apps de Android, con las mismas secciones que la app de Android TV en
su barra superior: **Inicio**, **Buscar**, **Documentales**, **Dibujos animados**, **Teatro**, **TV en vivo** (canales gratuitos por país
de iptv-org), **Biblioteca** (Seguir viendo más los títulos guardados con *Añadir a la biblioteca*) y **Ajustes** (páginas de
Interfaz, Temas, Reproducción, Streaming, Complementos y Acerca de). Los perfiles usan las mismas imágenes integradas que las demás
apps. Por sí sola explora catálogos, complementos de Stremio, fuentes directas / debrid y TV en vivo. Para reproducir también torrents,
fuentes de CloudStream y Kodi, **Teatro** y los sitios gratuitos de documentales y dibujos animados, emparéjala con CosmiStream en un
ordenador de la misma red, igual que las apps de TV de Stremio usan un servidor de streaming:

1. En el ordenador, activa **Ajustes → Streaming → App de TV (Samsung / LG)**. Muestra la dirección que hay que introducir
   (por ejemplo `192.168.1.20:11475`) y un PIN de emparejamiento de 6 dígitos, cada uno con un botón *Copiar*.
2. En la TV, abre **Ajustes → Streaming** e introduce esa dirección y ese PIN.

La TV recuerda ambos y se vuelve a conectar al iniciarse. A partir de ahí, el ordenador:

- reproduce la fuente de torrent o de plugin y la transmite a la TV; mientras arranca un torrent, el reproductor muestra su
  progreso (*Obteniendo info del torrent de 12 pares…*);
- cuando el audio del archivo lo requiere (un formato que la TV no decodifica, como DTS o TrueHD, o tu idioma de audio
  no es la primera pista), reproduce otra pista o la convierte con FFmpeg (el surround se mantiene en 5.1) y deja pasar
  el vídeo sin cambios; esto vale para torrents y enlaces de vídeo directos, mientras que las emisiones con lista de
  reproducción (HLS / DASH) se envían tal cual;
- encuentra las producciones de Teatro y los sitios gratuitos de documentales (ihavenotv) y dibujos animados (SuperCartoons), que el navegador
  de la TV no puede leer por sí mismo, y le entrega a la TV una transmisión que puede reproducir;
- retransmite los canales en directo que bloquean los navegadores, cuando la app se ejecuta en un navegador sin HLS integrado (pruebas en un PC).

**Imagen y HDR:** los vídeos se reproducen en el reproductor propio de la TV, así que su procesador de imagen (los procesadores Neural Quantum / Crystal
de Samsung, la serie α de LG) se encarga del escalado, el movimiento, la frecuencia de imagen y el HDR, y HDR10 / HLG / Dolby Vision se muestran en HDR.
Una transmisión HLS con versiones HDR y SDR reproduce la HDR en una TV con HDR y la SDR en caso contrario. Las fuentes llevan
insignias HDR / HDR10+ / DV. Los televisores Samsung no pueden mostrar Dolby Vision, así que en ellos se recurre a HDR10: los archivos Dolby Vision
con base HDR10 (perfiles 7 / 8, "DV HDR10") se reproducen como HDR10 y se etiquetan así, las transmisiones HLS toman su variante
HDR10, y elegir una fuente solo Dolby Vision (perfil 5, que no contiene imagen HDR10 y se reproduciría con
colores morados / verdes) reproduce en su lugar la mejor copia HDR10 del título; esas fuentes aparecen al final.
**Ajustes → Imagen** muestra lo que informa la TV.

**Instalación y actualización:**

- **Samsung:** en [TizenBrew](https://github.com/reisxd/TizenBrew), añade el módulo npm **`cosmistream-tv`**. Se
  actualiza solo: TizenBrew carga la versión más reciente cada vez que inicias CosmiStream.
- **LG (con root, Homebrew Channel):** en *Settings → Extra repositories*, añade
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json` y después instala
  CosmiStream desde la lista de apps. Las nuevas versiones aparecen allí como actualizaciones.
- Los archivos `.wgt` / `.ipk` **instalados manualmente** (Tizen CLI, modo desarrollador de webOS) no se actualizan solos; la app muestra
  un aviso cuando sale una nueva versión.

Consulta [`tv-app/README.md`](tv-app/README.md) para ver las instrucciones paso a paso.

### Actualizaciones

La app de escritorio busca actualizaciones en CodeFloe al iniciarse (Ajustes → Acerca de) y las instala con **Instalar y
reiniciar**:

| Versión | Cómo se actualiza |
| --- | --- |
| AppImage | se sustituye en el mismo lugar |
| Flatpak | descarga e instala el nuevo paquete |
| Windows `.msi` | ejecuta el nuevo instalador cuando CosmiStream se cierra y luego lo vuelve a iniciar |
| Windows `.zip` | sustituye la carpeta descomprimida cuando CosmiStream se cierra y luego lo vuelve a iniciar |
| macOS `.dmg` | sustituye `CosmiStream.app` cuando se cierra y luego lo vuelve a abrir |
| Tarball portátil (BSD, GNU/Hurd, GNU/Linux) | sustituye la carpeta descomprimida cuando CosmiStream se cierra |
| Edición Libre, paquetes de distribuciones, Guix | sin actualizador automático: actualiza mediante tu gestor de paquetes |

Las copias de Windows y macOS **anteriores a la 0.6.5** aún no pueden actualizarse solas: instala la 0.6.5 a mano una vez. Una actualización
solo se instala después de que se verifiquen tanto la firma Ed25519 de su archivo `SHA256SUMS` como el SHA-256 de la descarga.
Las actualizaciones de Android (móvil y CosmiStream TV) llegan desde el repositorio F-Droid, Obtainium o el actualizador integrado,
que elige el APK de la app y el procesador en el que se ejecuta; las actualizaciones de las TV Samsung / LG se describen
[más arriba](#smart-tv-samsung-tizen-y-lg-webos-experimental).

## Primeros pasos

1. **Elige o crea un perfil.** Cada perfil tiene su propia biblioteca, historial de visionado, puntos de reanudación y ajustes.
2. **Añade fuentes** en **Complementos**: instala complementos de fuentes desde **Ajustes → Tienda**, pega la URL del manifiesto de
   un complemento con **Añadir complemento** o conecta un servidor Jellyfin. CosmiStream no incluye fuentes propias.
3. **Explora** Inicio y Descubrir, abre un título, elige una fuente y reprodúcela.
4. Si quieres, abre **Ajustes → Rastreadores** para iniciar sesión en **Trakt** o conectar rastreadores FOSS autoalojados
   (MediaTracker, Ryot, Yamtrack, Watcharr, webhooks), Letterboxd, Simkl o MDBList.

## Guía de escritorio

### Inicio, Descubrir, Biblioteca y Calendario

- **Inicio:** un carrusel destacado, *Seguir viendo*, *A continuación* de Trakt, filas de Jellyfin (*Seguir viendo*,
  *A continuación*, *Más recientes en …*), tus *Archivos locales*, **filas de catálogo de tus complementos de Stremio instalados** y
  catálogos de tendencias. *Dejar de ver* (× al pasar el ratón o clic derecho) quita un título de Seguir viendo / A continuación.
  Cambia a la **interfaz de TV (10 pies)** desde la barra superior, Ajustes → Interfaz o con **Ctrl+Shift+T** para un diseño de cine
  dedicado al estilo de Netflix/Prime, con una barra lateral de iconos desplegable a la izquierda, la fila numerada Top 10 de hoy y vista previa
  destacada en vivo al pasar el ratón o enfocar.
- **Descubrir:** filtra por Todos / Películas / Series y género, ordena por Recientes / Título / Valoración / Año y oculta
  los títulos vistos. Los resultados de búsqueda de Jellyfin también aparecen aquí.
- **Biblioteca:** tus títulos guardados **y** todo tu historial de visionado de Trakt, rastreadores alternativos y la reproducción
  local (separado de tu lista de seguimiento, para que la sincronización bidireccional de la lista nunca vuelque el historial en ella).
  Incluye un desplegable **Tipo** (Todos, Películas, Series, Descargado) y un filtro de estado:
  - **Todos:** los títulos guardados en la Biblioteca más todo el historial de visionado sincronizado,
  - **Historial:** todas las películas y series vistas de Trakt, los rastreadores conectados y el historial local, ordenadas de la vista
    más recientemente a la más antigua,
  - **Visto:** marcados como vistos, o series con todos sus episodios vistos,
  - **No visto:** títulos sin ver de tu Biblioteca guardada,
  - **Novedades:** series con un episodio sin ver de los últimos 30 días, y películas sin ver de este año o
    del anterior.
- **Calendario:** una cuadrícula mensual con los pósteres de los estrenos en sus fechas de emisión y los episodios del día seleccionado a la derecha.
  Sigue las series de tu Biblioteca, tus títulos de Seguir viendo y todas las series de las que hayas visto algún
  episodio (por ejemplo, a través del historial de Trakt).

### Franquicias

**Franquicias**, en la barra lateral, muestra una tarjeta por franquicia (su logotipo e imagen, con su número de series y películas).
La página de una franquicia tiene su resumen, un enlace a su wiki de fans (Memory Alpha, Wookieepedia, …) y filas de sus
**Series**, **Películas**, **Documentales**, **Producciones de fans** y **Reportajes**, cada una con *Ver todo*; volver atrás
desde un título te lleva a la página de la franquicia o a la cuadrícula de la que venías. Los títulos proceden de Wikidata más listas
revisadas a mano (películas de fans, documentales, las películas del MonsterVerse que Wikidata clasifica bajo su serie, la miniserie y los webisodios de
Battlestar Galactica). Las producciones sin página en IMDb tienen filas propias y se reproducen desde donde
las publican sus autores: **Axanar** (Internet Archive), el **Roddenberry Archive** e *Inside the Roddenberry
Archive* (YouTube).

### Páginas de títulos y fuentes

La página de un título muestra el logotipo, el año, la duración, la clasificación por edades, la valoración de IMDb, los géneros, la sinopsis y el reparto, además de las temporadas y
los episodios de las series (con insignias de visto y de progreso). El panel de fuentes enumera lo que devuelven tus complementos, torrents y
Jellyfin para el título o el episodio; pulsa **D** sobre una fuente enfocada (o el botón de descarga) para descargarla.
Las fuentes de un título se conservan media hora, también en disco, y los resultados de los plugins de CloudStream 15 minutos, así que
volver a abrir un título (o regresar desde el reproductor) las muestra al instante en lugar de volver a preguntar a todas las fuentes.
Las entradas de complementos que son listas de títulos (como *Books* o *Comics* de Based On) se abren como una cuadrícula de pósteres de esos
títulos, y cada uno abre su propia página.
Si has subido ZIP de complementos o repositorios de Kodi, aparecen en la parte superior del panel Fuentes, bajo
**Complementos de Kodi**, y se abren directamente dentro de CosmiStream (explora repositorios, instala plugins y dependencias de Python,
navega por carpetas y reproduce las transmisiones resueltas directamente en el reproductor mpv integrado de CosmiStream).
**Marcar como visto**, el menú ⋯ y el clic derecho ofrecen visto / no visto, biblioteca y ajustes de metadatos propios por título.

Debajo de los tráileres, **Reportajes** reúne en una sola fila las piezas del making-of,
escenas eliminadas y tomas falsas del título: las de TMDB, una búsqueda en YouTube, los archivos de extras que devuelven tus complementos de fuentes y,
con la búsqueda en índices de torrents activada, las versiones de extras de esos índices (primero en la fila, sobre la imagen de fondo del título). El
emparejamiento es estricto: el nombre del título debe aparecer por sí solo en el nombre del vídeo ("Star Trek: The Next Generation"
no es "Star Trek"), los extras de una película deben indicar su año, y se descartan los bucles musicales, anuncios, listas de curiosidades, clickbait, cómics
y versiones de menos de 10 MB. Las fuentes de sitios de vídeo siguen el mismo cuidado: cuando otras películas comparten título
(*Macbeth*, *Dune*), una subida tiene que indicar el año para contar.

### El reproductor

mpv se integra dentro de la ventana de CosmiStream en X11/XWayland o se ejecuta como ventana nativa de Wayland (con escalado fraccionario,
VRR y HDR de Wayland); en ambos modos CosmiStream controla la reproducción mediante JSON IPC. Los controles flotantes
muestran el título arriba y, en la barra inferior, la barra de progreso, los controles de transporte, la velocidad, el volumen, **Transmisión** (detalles de la transmisión
y pares del torrent), **Ver juntos**, **Canales** (TV en vivo), pistas de subtítulos / audio, captura de pantalla y
pantalla completa. Los controles se ocultan tras tres segundos sin mover el ratón y vuelven a aparecer cuando lo mueves.
Por defecto son tarjetas opacas. **Ajustes → Reproductor → Estilo de controles → Translúcido** los hace transparentes: en
Windows y macOS cada tarjeta se dibuja translúcida; en GNU/Linux y los BSD (X11 y Wayland) son de cristal esmerilado
como el panel de KDE Plasma, con toda la ventana de controles un poco transparente y lo que hay detrás de las tarjetas difuminado por
KWin (otros compositores sin el difuminado). Una ventana transparente por píxel, como en Windows, no se muestra sobre el
vídeo en KWin, y por eso Linux lo hace de otra manera.

| Tecla | Acción | Tecla | Acción |
| --- | --- | --- | --- |
| Space / K | Reproducir / pausa | F | Pantalla completa |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Volumen | M | Silenciar |
| C / A | Cambiar subtítulos / audio | Z / X | Retardo de subtítulos −/+ 0.1 s |
| [ / ] | Más lento / más rápido | S | Captura de pantalla |
| I | Saltar intro | T | Panel de pistas |
| PgUp / PgDn | Capítulo siguiente / anterior (TV en vivo: canal) | N / P | Canal siguiente / anterior |
| G | Guía de canales (TV en vivo) | L | Ir al directo (timeshift) |
| Esc, Backspace, Alt+← | Atrás | | |

- **Pistas:** subtítulos (incluido Desactivado), pistas de audio y vídeo con idioma, códec, canales y resolución;
  retardo de subtítulos y de audio; velocidad.
- **Subtítulos en línea:** de OpenSubtitles v3 y de los complementos de subtítulos instalados, en tus idiomas preferidos
  (Ajustes → Subtítulos), cargados automáticamente cuando la transmisión no tiene ninguno en tu idioma. A la búsqueda se le indica
  qué archivo se reproduce (el nombre y el tamaño del archivo de un torrent, o el nombre del archivo en la URL de una transmisión) y los subtítulos hechos para
  esa versión (su origen, resolución, códec y grupo) aparecen primero; un archivo descargado también se empareja por su hash.
  La pista de subtítulos propia del archivo en un idioma preferido se selecciona sola.
- **Subtítulos por encima de los controles:** mientras los controles del reproductor cubren la parte inferior de la imagen, los subtítulos suben
  por encima de ellos, y vuelven a bajar cuando los controles se ocultan (escritorio y Android con mpv o ExoPlayer, y la app de TV).
- **El retardo de subtítulos** (Z / X) se recuerda para cada título y archivo, y se vuelve a aplicar la próxima vez que se reproduce.
- **Saltar intro / resumen / créditos:** marcas de tiempo de la comunidad de IntroDB, AniSkip (anime) y TheIntroDB, con
  los capítulos incrustados como alternativa; cada tipo de segmento puede preguntar, saltarse automáticamente o estar desactivado (Ajustes → Reproductor).
- **A continuación:** una tarjeta con cuenta atrás para el siguiente episodio con *Reproducir ahora* / *Cancelar*.
- **Torrents:** superposición animada de carga al estilo de Stremio (anillos de pulso concéntricos, arco de progreso orbital,
  título que respira y pares / semillas / velocidad / % en vivo) más el estado de los pares en vivo en el reproductor (señal, pares / semillas,
  enjambre, velocidad ↓ / ↑, progreso, disponibilidad).
- **HDR y escalado por GPU:** paso directo nativo de HDR10 / HLG / Dolby Vision, alternativa HDR10 o mapeo de tonos a SDR
  (Ajustes → Reproductor → Política de negociación HDR), además de **shaders de escalado GLSL** con un clic (NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX) y un gancho
  opcional **VapourSynth personalizado / NVIDIA RTX VSR (`.vpy`)** en GNU/Linux.
- **Ajuste fino del streaming y los torrents:** Ajustes → Streaming configura el presupuesto de caché de disco y de lectura anticipada de mpv, el perfil
  de pares de libtorrent (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), la asignación de puertos del router y el perfil de decodificación / transcodificación,
  y muestra el estado En línea/Sin conexión de los servidores de streaming de Stremio.
- **Qué reproductor:** Ajustes → Reproductor → *Reproductor de vídeo* elige entre **Integrado (mpv)** (predeterminado, con VLC como alternativa),
  **Integrado (VLC)** o un **Reproductor externo** (mpv, [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna o un comando personalizado con `{url}` y
  `{title}`). Los reproductores integrados mantienen los controles, el scrobbling de Trakt, la reanudación y A continuación; los reproductores externos solo
  reciben la transmisión (mpv recibe también el título, la posición de reanudación, los subtítulos, el aspecto y los idiomas de tus subtítulos, y las
  cabeceras de autenticación; VLC, tus idiomas de subtítulos). En el Flatpak, el
  reproductor externo se ejecuta en el sistema anfitrión.

### TV en vivo e IPTV

**TV en vivo** enumera canales gratuitos por **Países** y **Categorías** (listas de iptv-org), tus **Favoritos**,
**Pluto TV** y **Mi lista de reproducción** para tus propias URL de listas M3U / M3U8, **archivos locales `.m3u` / `.m3u8`
subidos** (*Subir M3U*) y EPG XMLTV (sin comprimir o en gzip, procesada en flujo mientras se analiza, así que funcionan guías grandes de varios días de
varios cientos de MB). *Añadir URL de transmisión* reproduce cualquier emisión en directo. Los canales con bloqueo geográfico y los de emisión parcial
se pueden ocultar. En el reproductor, las emisiones en directo admiten timeshift (*IR AL DIRECTO* / **L**), zapping (**N / P**,
**PgUp / PgDn**) y la guía de canales (**G**). CosmiStream no incluye listas de canales ni credenciales de proveedores.

- **Xtream Codes:** inicia sesión con el servidor, el nombre de usuario y la contraseña de tu proveedor. Los canales en directo y la
  guía de TV propia del proveedor se cargan desde su API.
- **Portales Stalker / Ministra** (middleware para decodificadores MAG): inicia sesión con la dirección del portal y la dirección MAC
  que registró tu proveedor. Los canales llegan con sus géneros, identificadores de guía y logotipos.
- **Catch-up:** cuando el proveedor guarda un archivo, la programación de un canal enumera los programas ya emitidos
  con **Ver**, y el que se emite ahora con **Desde el principio**. Funciona con listas M3U que tengan los atributos `catchup` /
  `catchup-source` / `catchup-days` (modos default, append, shift y Flussonic) y con los canales de Xtream Codes
  que el proveedor archiva.
- **Grabación** (escritorio y móviles / tabletas Android):
  - **Grabar** en el reproductor en directo de escritorio y en la programación de cada canal (**Grabar…** en móviles) ofrece: el
    programa que se emite ahora (hasta que termine), el siguiente, 30 minutos, 1 o 2 horas, hasta que la detengas (como máximo 6 horas),
    o **Programar…** una hora de inicio y una duración a tu elección. Las grabaciones programadas empiezan y terminan solas mientras la
    app está abierta.
  - **Guardar** descarga un programa de catch-up desde el archivo.
  - **Grabaciones** (en la cabecera de TV en vivo en escritorio, un mosaico entre las fuentes en móviles) enumera las grabaciones en curso, las
    programadas y las guardadas, también de sesiones anteriores, con Detener, Reproducir y (en escritorio) Eliminar. Mientras algo
    se graba, el botón de escritorio muestra un contador rojo **● REC**.
  - Las transmisiones simples se copian tal como llegan; HLS se sigue desde su mejor calidad, con AES-128 descifrado.
  - Los archivos se guardan en `Videos/CosmiStream/Recordings` en escritorio y en `Movies/CosmiStream` en Android 10+.
  - La app de Android TV no tiene grabación: en las pruebas con un dispositivo de la clase H618 hacía que el desplazamiento fuera a tirones. La TV mantiene
    el visionado de catch-up.

### YouTube

Una página de YouTube al estilo de LibreTube sin cuenta de Google: **Suscripciones** (el feed RSS público de cada canal, guardado
localmente), **Populares**, **Ver más tarde**, **Historial** y **Canales**, donde puedes importar suscripciones desde
NewPipe, LibreTube o Google Takeout. Los vídeos se reproducen en el reproductor integrado mediante yt-dlp, con salto de segmentos de
SponsorBlock, recuentos de Return YouTube Dislike y una calidad preferida (Ajustes → YouTube).

### Ver juntos

Mira películas, series y TV en vivo sincronizados con amigos en GNU/Linux, Android y Android TV mediante el protocolo
**Syncplay**. Configura un servidor (el público `syncplay.pl:8999` o uno propio), un nombre de sala (*Aleatorio* crea uno,
*Copiar* lo comparte), un nombre visible y una contraseña opcional en la página **Ver juntos**, o únete desde el
botón *Ver juntos* del reproductor. *Unirse automáticamente al reproducir* se conecta a la sala cada vez que inicias un vídeo.
La conexión pasa a TLS cuando el servidor lo admite (`syncplay.pl` lo hace), y **Ocultar lo que estoy
viendo** envía un título genérico en lugar del real. Solo se comparte el nombre del archivo, nunca una URL ni una ruta completas.

### Descargas y archivos locales

- **Descargas:** transmisiones HTTP(S) directas y torrents desde las páginas de títulos, y películas / episodios de Jellyfin. La
  página Descargas muestra el progreso, el tamaño, la velocidad, el tiempo restante y los pares, con Pausa / Reanudar, Cancelar, Eliminar archivo, Abrir carpeta,
  Reproducir y *Reproducir mientras se descarga* para los torrents. Las descargas HTTP se ejecutan de dos en dos, se reanudan tras un reinicio y
  comprueban antes el espacio libre. *Sembrar tras descargar* (Ajustes → Descargas, desactivado por defecto) siembra los torrents
  terminados hasta que se cierra CosmiStream. Los archivos se guardan en `$XDG_VIDEOS_DIR/CosmiStream` (o `~/Videos/CosmiStream`).
- **Archivos locales:** reproduce MKV / MP4 / WebM / AVI / MOV / TS / FLAC y más mediante *Abrir archivo…* (**Ctrl+O**), arrastrando y soltando (una
  carpeta se reproduce como lista), pegando una ruta o una URL `file://` en *Busca o pega un enlace*, o con
  `cosmistream /path/movie.mkv`. Los subtítulos junto al vídeo con el mismo nombre base se cargan automáticamente. La fila
  *Archivos locales* de Inicio guarda los 12 archivos más recientes con sus posiciones de reanudación.

### Complementos, Tienda y Fuentes web

- **Complementos** enumera los complementos de Stremio instalados, los complementos ZIP de Kodi subidos (activar / desactivar / **Instalar en Kodi**
  en `~/.kodi/addons/` / quitar) y las integraciones incorporadas. **Añadir complemento** instala cualquier complemento compatible con Stremio
  desde la URL de su manifiesto, y **Subir ZIP de Kodi** importa archivos `.zip` locales de complementos o repositorios de Kodi.
  CosmiStream también admite enlaces nativos `stremio://` (con registro como gestor predeterminado en un clic en
  Ajustes → Fuentes y complementos en GNU/Linux), para que los botones *Install* de las webs de complementos se abran directamente en CosmiStream.
  Los catálogos explorables de los complementos de Stremio activados aparecen automáticamente como filas en Inicio.
- **Ajustes → Tienda** explora complementos de la comunidad de [stremio-addons.net](https://stremio-addons.net/),
  la colección oficial de Stremio, el **repositorio oficial Omega de Kodi** y cualquier **ZIP de repositorio de Kodi subido**:
  búsqueda, filtro por tipo (Todos, Kodi, Fuentes, Catálogos, Subtítulos, Películas, Series, TV, Anime), vista de cuadrícula o lista,
  **Subir ZIP de Kodi**, **Instalar / Desinstalar**, **Configurar** (Stremio) y **Abrir en Kodi.tv / Descargar ZIP**
  (Kodi). El catálogo se guarda en caché durante 12 horas (*Actualizar* lo recarga).
- **Fuentes web** (Complementos → Fuentes web) es una lista configurable de sitios web con contenido gratuito: entradas
  integradas para [IHavenoTV](https://ihavenotv.com/) (documentales), [Famelack](https://famelack.com/) (TV en vivo,
  radio, webcams), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) y
  [supercartoons.net](https://supercartoons.net/), además de tus propias fuentes HTTPS (*Añadir fuente web*).
- La búsqueda opcional en índices públicos de torrents (Bitsearch, BT4G; Ajustes → Streaming, escritorio) está aislada tras su propio
  proveedor; sus fallos nunca afectan al resto de la reproducción. Los resultados aparecen como fuentes propias en el selector de fuentes.

### Jellyfin, Emby y Silo

La misma integración funciona con servidores **Jellyfin**, **Emby** y **Silo** (comparten la API de Jellyfin; el tipo de
servidor se detecta a partir de `/System/Info/Public`, y se tiene en cuenta la ruta base `/emby` de Emby). Inicia sesión en **Ajustes →
Integraciones → Servidor Jellyfin / Emby / Silo** en escritorio o en **Ajustes → Jellyfin / Emby / Silo** en Android (funcionan direcciones
de la red local como `192.168.1.10:8096`; una URL `/web/…` pegada se recorta). Inicio muestra las filas *Seguir viendo*, *A continuación* y *Más recientes* del servidor; la Biblioteca enumera sus bibliotecas.
La reproducción usa reproducción directa (las cabeceras de autenticación llegan a mpv mediante IPC, nunca en su línea de comandos), recurre a la
transcodificación HLS del servidor y ofrece un menú de Calidad (Original, 20 … 1 Mbps) que conserva la posición y las pistas elegidas, además de
subtítulos externos, reanudación, informe de progreso y A continuación. La música se reproduce como una cola de audio, las fotos se abren en un
visor a pantalla completa y los libros se descargan y se abren en tu app predeterminada. Solo se guarda el token de acceso
(`jellyfin.properties`, modo 600); tu contraseña nunca se guarda.

### Trakt y rastreadores

Todos los rastreadores de visionado están juntos en **Ajustes → Rastreadores**, con una vista general unificada **Sincronizar todo ahora**. El historial
sincronizado se integra directamente en la Biblioteca, y la reproducción hace scrobbling a todos los rastreadores conectados:

- **Trakt:** al iniciar sesión se abre trakt.tv en tu navegador (PKCE, sin necesidad de secreto; flujo con QR / código en Android TV);
  autoriza allí a CosmiStream y vuelve. Cada parte se puede activar o desactivar: **Scrobbling** (reproducir / pausar /
  detener desde fuentes de complementos, descargas y Jellyfin), **Historial de vistos** (bidireccional, con todos los títulos vistos
  visibles en la Biblioteca), **Lista de seguimiento y biblioteca** (bidireccional) y **A continuación en Inicio**. También puedes registrar tu propia
  app de la API de Trakt. CosmiStream usa Trakt, pero Trakt no lo respalda ni lo certifica.
- **Rastreadores FOSS y autoalojados:** **MediaTracker** (MIT: historial completo, lista de seguimiento y envío de vistos), **Ryot**
  (GPL-3.0: scrobbling mediante webhook sink de Jellyfin + obtención opcional del historial por GraphQL), **Yamtrack** (AGPL-3.0: scrobbling mediante webhook de
  Jellyfin), **Watcharr** (MIT: autenticación JWT + obtención de vistos/planificados) y **Webhook de scrobble personalizado**
  (Jellyfin Webhook o JSON de CosmiStream para Home Assistant, n8n o cualquier receptor autoalojado).
- **Rastreadores en la nube:** **Letterboxd** (sincronización del RSS público del diario por nombre de usuario + importación CSV de `watched.csv`,
  `diary.csv` y `watchlist.csv` en escritorio), **Simkl** (OAuth con PIN / token, historial de películas, TV y anime,
  lista de seguimiento y scrobbling) y **MDBList** (clave de API personal, sincronización del historial de vistos y de la lista de seguimiento).
- **Anime: AniList y MyAnimeList:** inicia sesión desde **Ajustes → Rastreadores → Anime**. El navegador
  vuelve a CosmiStream, o pegas la dirección que muestra. Cuando has visto el 80 % de un episodio
  o película de anime, su progreso en tu lista sube (nunca baja), y el último episodio lo marca como completado. CosmiStream
  encuentra la entrada correcta buscando el id de IMDb del título en el mapeo abierto [ARM](https://arm.haglund.dev).
  Los títulos que no son anime no tienen entrada allí, así que no se envía nada por ellos.

Las credenciales se guardan de forma privada (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`, modo 600
en escritorio; excluidas de las copias de seguridad de Android).

### Referencia de ajustes

Ajustes tiene una cabecera de perfil, un cuadro **Buscar en los ajustes** (Intro abre la primera coincidencia) y estas secciones:

| Grupo | Sección | Qué contiene |
| --- | --- | --- |
| Preferencias | **Interfaz** | Idioma de la app (detectado automáticamente del dispositivo entre 14 idiomas), modo de interfaz (escritorio / TV de 10 pies), zoom de la interfaz, tamaño del texto, diseño de navegación (barra lateral / barra superior), barra de título de CosmiStream (GNU/Linux, BSD, GNU/Hurd; tras reiniciar), privacidad |
| | **Reproductor** | Elección del reproductor de vídeo y de la ventana (integrada en X11/XWayland, Wayland nativo con HDR/VRR o ventana separada), opciones de reproducción (sonido envolvente, decodificación por hardware, pausar al minimizar), opciones de la app de escritorio, saltar segmentos (intro/resumen/créditos), cuenta atrás de A continuación, política HDR, estilo de controles, shaders de escalado GLSL y VapourSynth (`.vpy`) |
| | **Streaming** | Tamaño de la caché, perfil de pares de libtorrent (Default / Soft / Fast / Ultra Fast / Custom), asignación de puertos del router, perfil de transcodificación y comprobación del estado de los servidores de streaming de Stremio |
| | **Subtítulos** | Idiomas preferidos, carga automática, fuentes de subtítulos |
| | **Metadatos** | Fuentes (Cinemeta; TMDB con una clave), idioma (por defecto, el del dispositivo), claves de API |
| | **Sincronización y valoraciones** | Fuentes de valoraciones (MDBList, valoraciones de episodios), acceso directo a Rastreadores |
| Integraciones | **Fuentes y complementos** | Vista general de los proveedores conectados, registro como gestor predeterminado de `stremio://`, gestor de complementos |
| | **Jellyfin** · **Rastreadores** · **YouTube** | Inicio de sesión y opciones de Jellyfin, Trakt + rastreadores FOSS/en la nube, y YouTube |
| Este dispositivo | **Descargas** | Carpeta de descargas, siembra, historial de archivos locales |
| | **Acerca de** | Versión, búsqueda de actualizaciones, copia de seguridad automática, exportar / restaurar, código fuente y comentarios |
| Cuenta | **Gestionar perfiles** | Mosaicos de perfil (cambiar / editar), añadir perfil, nombre e imagen, selector de perfil |
| CosmiStream | **Temas** | 10 temas integrados, temas personalizados, importar / exportar JSON |
| | **Tienda** | Catálogo de complementos de la comunidad |

**Zoom de la interfaz y tamaño del texto.** Java en X11 solo puede escalar ventanas completas en números enteros, así que CosmiStream se escala
a sí mismo. **Zoom de la interfaz** (80–200 %) escala el texto, los iconos y los espaciados; **Automático** sigue la escala de tu escritorio (por
ejemplo, KDE Plasma al 150 % da 135 %) o la resolución de la pantalla. **Tamaño del texto** (100–175 %) agranda el texto además
del zoom. Ambos se aplican tras reiniciar.

**Perfiles e imágenes.** Cada perfil puede usar una imagen integrada, tu propia foto (recorte cuadrado) o su inicial sobre
un color. Los perfiles solo existen en este dispositivo.

**Temas.** Event Horizon (predeterminado), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian y Cosmic Light, además de tus propios temas (crea, importa o exporta paletas JSON).

**Metadatos.** Los títulos, las sinopsis y las imágenes proceden de Cinemeta (con pósteres e imágenes de fondo de metahub). Con una clave de
TMDB, TMDB añade el reparto completo con fotos, tráileres y biografías en tu idioma de metadatos; MDBList (con una clave) y
Rotten Tomatoes añaden las valoraciones de IMDb / RT / Metacritic.

**Copia de seguridad, restauración y selector de archivos.** Ajustes → Acerca de exporta perfiles, biblioteca, estado de visto, temas, complementos
y ajustes a un archivo JSON portátil, restaura copias de seguridad hechas en escritorio o en Android y conserva hasta cinco instantáneas
locales automáticas (diarias, semanales o en cada inicio). Desde la 0.3.7, las copias de seguridad también contienen tus **repositorios
y plugins de CloudStream** y tus **complementos de Kodi** (los ZIP de hasta 16 MB se incrustan; los más grandes instalados desde un repositorio se vuelven a descargar).
Como los complementos ejecutan código, al restaurar se enumeran todos los plugins y complementos con su servidor de descarga y solo se instalan los
que dejes marcados; los ajustes que ejecutan comandos o scripts (comando de reproductor personalizado, script de VapourSynth) nunca se
restauran. Las copias de seguridad contienen las URL de tus complementos (que a menudo incluyen claves de debrid) y tus inicios de sesión de IPTV, así que guárdalas en privado. Los diálogos de abrir / guardar / subir archivos en escritorio son los del propio sistema (el portal XDG en Linux, BSD y en el Flatpak; los nativos en Windows y macOS); en modo TV, o si no hay portal, se usa el selector de CosmiStream adaptado al tema (barra lateral de Lugares, búsqueda con
filtro en vivo y arrastrar y soltar); en Android, CosmiStream usa el selector de archivos del sistema cuando está disponible y
recurre automáticamente a su propio selector integrado (con Lugares, almacenamiento USB/SD y acceso a MediaStore) en
dispositivos Android TV y dispositivos mínimos que no tienen un selector local.

## Android y Android TV

Requiere **Android 8.0 (API 26) o posterior** (usa libmpv integrado con libVLC como alternativa automática).
Ajustes → Reproducción → *Motor del reproductor* también puede pasar cada
vídeo a [Just Player](https://github.com/moneytoo/Player), una buena opción para Dolby Vision en dispositivos compatibles
(los archivos de perfil 7 se reproducen como perfil 8.1 sin la capa de mejora; los resultados dependen del hardware del dispositivo).
CosmiStream le pasa el título, la posición de inicio y la transmisión (a través de un relé local cuando necesita cabeceras de petición) y
lee de vuelta la posición en la que se detuvo, así que la reanudación, las marcas de visto y Seguir viendo siguen funcionando. También aparece en la
hoja *Compartir y enviar* del reproductor como *Abrir en Just Player*.

**Dolby Vision y HDR10+, en la app.** Las transmisiones DV / HDR10+ se reproducen en el reproductor propio de CosmiStream (los mismos controles, pistas,
reanudación, saltar intro y A continuación). En escritorio, el motor es mpv con libplacebo (`gpu-next`): aplica la RPU de Dolby
Vision (remodelado IPT del perfil 5, perfil 7 con su capa de mejora completa, perfil 8) y los metadatos HDR10+, con
mapeo de tonos dinámico por fotograma. Dolby Vision se reconoce por el nombre de la transmisión y por el propio archivo (mpv informa del
perfil DoVi, que se muestra en el panel Transmisión del reproductor). Ajustes → Reproductor → *Modo Dolby Vision y HDR10+* lo desactiva.
El Flatpak incluye mpv 0.42 con FFmpeg 9.1 y libplacebo; el AppImage usa el mpv del sistema (se necesita 0.36+ para
Dolby Vision). En Android, un motor ExoPlayer (Media3) integrado en la app usa el decodificador Dolby Vision por hardware del dispositivo, o
se puede usar Just Player como app externa.

La app de Android abarca lo mismo: Inicio (incluidas las **filas de catálogo de complementos instalados**), Descubrir, Biblioteca
(con los filtros `All | History | Watchlist` que muestran todo el historial de visionado de Trakt y de los rastreadores), Calendario, páginas de títulos con
fuentes, el reproductor mpv/libVLC (pistas, subtítulos en línea, saltar intro / resumen / créditos, cuenta atrás de A continuación,
SponsorBlock, política HDR, **los 18 shaders de escalado GLSL**: NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS,
Anime4K, FSRCNNX, y carga animada de torrents al estilo de Stremio), complementos compatibles con Stremio (con gestión nativa
de enlaces `stremio://`), **repositorios de CloudStream y plugins `.cs3`** (ejecutándose de forma nativa mediante DexClassLoader
con resolución de Cloudflare en WebView y elusión de SNI), **Tienda de la comunidad y de Kodi** más **Subir ZIP de Kodi**,
torrents (con estado del servidor en **Ajustes → Streaming**, tamaño de caché, perfiles de torrent y opciones de transcodificación),
Jellyfin, TV en vivo (con **subida de M3U/M3U8 locales y EPG XMLTV**) y Pluto TV, episodios oficiales de YouTube (mediante
NewPipeExtractor) y una página de YouTube, **Ajustes → Rastreadores** unificado (Trakt, MediaTracker, Ryot, Yamtrack,
Watcharr, webhook personalizado, Letterboxd, Simkl, MDBList), Ver juntos, detección automática del idioma del dispositivo entre
14 idiomas, un selector de archivos integrado de Android como alternativa en dispositivos sin selector local del sistema, perfiles con
imágenes integradas, copias de seguridad y **Fuentes** (Fuentes web). Ajustes coincide con el de escritorio, con búsqueda, tarjetas agrupadas y
una vista dividida en dos paneles en tabletas y TV. Android TV usa una **interfaz de TV de cine** dedicada (barra lateral izquierda con iconos y etiquetas para
**Inicio**, **Descubrir**, **Documentales**, **Teatro**, **Dibujos animados**, **Franquicias**, **TV en vivo**, **Biblioteca** y **Ajustes**,
anillos de foco de doble contraste al estilo de Stremio,
cabecera a sangre completa con vista previa en vivo del elemento enfocado, fila Top 10 de hoy, tarjetas 16:9 de Seguir viendo con títulos limpios
en 2 líneas), publica un **canal de CosmiStream en la pantalla de inicio** y entradas de Seguir viendo en **Play Next** ("Sıradakine geç")
directamente en el lanzador de Android TV, y se registra correctamente con distribuidores de **UnifiedPush** (**Sunup**,
ntfy, NextPush) para recibir notificaciones de estrenos desde tu
[notificador autoalojado](#notificador-autoalojado-nuevos-episodios-y-estrenos). No se necesitan servicios de Google.

### CosmiStream TV (la app de Android TV)

**CosmiStream TV** es un APK independiente de la misma app, creado para dispositivos Android TV / Google TV y smart TV
(`app.cosmistream.android.tv`, así que se instala junto a la app para móviles y mantiene sus propios ajustes). Consíguelo en el
[repositorio F-Droid de Barış](#instalación), en [Obtainium](#instalación) o en la página de versiones (`CosmiStream-TV-<version>-arm64.apk`
para dispositivos de 64 bits, `…-armv7.apk` para los más antiguos de 32 bits, `…-x86_64.apk` / `…-x86.apk` para dispositivos Intel). Su actualizador
integrado solo instala el APK de TV para el procesador del propio dispositivo. Lo que hace de forma distinta a la app para móviles:

- **Siempre el diseño de TV de 10 pies**, en cualquier dispositivo, con la barra para la cruceta descrita arriba.
- **Calidad de imagen, a la manera de la TV.** *Ajustes → Canal de vídeo y HDR → Procesamiento de imagen de TV* (activado por defecto) reproduce
  cada vídeo con el decodificador por hardware propio de la TV, directamente en su plano de vídeo, para que el procesador de imagen del televisor
  trabaje sobre él al máximo: **Sony Cognitive Processor XR / X1** (escalado XR, XR Contrast, XR Motion Clarity),
  LG α, Samsung, Philips, TCL y otros. En ese caso no se usan los shaders GLSL. Si un archivo no se puede reproducir así, el
  reproductor recurre a mpv / libVLC por sí solo. Los canales de TV en vivo siguen en mpv (formatos IPTV, zapping rápido).
- **HDR nativo.** HDR10, HLG, Dolby Vision y HDR10+ ponen la TV en modo HDR con los metadatos propios de la transmisión.
  Esto incluye los vídeos HDR de YouTube (VP9.2 / AV1 de 10 bits), que solo se eligen cuando la pantalla informa de HDR. En una
  pantalla SDR, o con la *Política de negociación HDR* en TONE_MAP / FORCE_SDR, mpv aplica el mapeo de tonos al HDR. (La app para
  móviles solo hace esto con la política en PASSTHROUGH; en AUTO mantiene mpv y sus shaders).
- **Ajustar la frecuencia de imagen** (activado por defecto): la pantalla cambia a la frecuencia de imagen del vídeo (23.976 / 24 / 25 / 50 /
  59.94 / 60 Hz), para que las películas se reproduzcan sin el temblor del 3:2. Vuelve al modo normal cuando se cierra el reproductor.
- **Torrents más rápidos:** el perfil de pares *Fast* por defecto, y la Wi-Fi mantenida en su modo de alto rendimiento / baja latencia
  mientras se transmite un torrent (los dispositivos de TV ahorran energía en la Wi-Fi de forma agresiva). Una conexión por cable y, si tu router
  lo permite, *Ajustes → Streaming → Abrir puertos del router* son lo que más ayuda.
- **Integración propia con el lanzador:** los canales de la pantalla de inicio, Play Next y los mosaicos de canales en directo siempre abren
  CosmiStream TV, aunque la app para móviles esté instalada en el mismo dispositivo.
- **Selector de archivos apto para mando:** al abrir archivos M3U / XMLTV, ZIP de complementos, copias de seguridad e imágenes siempre se usa
  el selector para cruceta de CosmiStream (unidades USB, Download, Movies…) en lugar del del sistema, pensado para pantallas táctiles.
- **Ligera en dispositivos modestos:** un Inicio de tipo leanback cuyas filas solo construyen las tarjetas visibles en pantalla, imágenes de 16 bits, sin animaciones
  de banner ni cambios temporizados de la imagen de fondo, búferes de reproducción dimensionados según la RAM del dispositivo, mpv iniciado solo cuando un vídeo lo necesita
  y cerrado fuera del hilo de la interfaz (sin congelaciones al salir de un vídeo o de la app), y formatos de YouTube limitados a lo que
  el dispositivo decodifica por hardware (H.264 en dispositivos sin VP9 / AV1). La app de TV no tiene descargas ni grabación de TV en
  vivo (ambas son funciones de móvil / tableta); el visionado de catch-up funciona.
- **YouTube en el reproductor principal:** los vídeos de YouTube, los tráileres y los canales en directo de YouTube se abren en el reproductor propio de
  CosmiStream, con reanudación y SponsorBlock.
- **Canales del lanzador que se mantienen al día:** canales de Populares / Próximamente / Biblioteca, y un canal de **TV en vivo** con tus canales
  destacados (iptv-org, Famelack, Pluto TV…) con sus logotipos, que reproduce el canal en directo en el mosaico cuando está
  enfocado. Los canales usan el icono de la app que hayas elegido en *Ajustes → Temas → Icono de la app*.

## Archivos y privacidad

CosmiStream no tiene cuenta, anuncios, analíticas ni telemetría. En GNU/Linux todo se guarda en
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (el Flatpak usa su propio directorio de configuración aislado):

| Archivo / carpeta | Contenido |
| --- | --- |
| `profiles.txt`, `avatars/` | Nombres e imágenes de perfil |
| `playback.properties` | Ajustes de la app y del reproductor (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Biblioteca y marcas de visto |
| `addons.txt`, `addons/` | Complementos de Stremio instalados y sus manifiestos en caché |
| `kodi-addons.json`, `kodi-addons/` | Archivos ZIP de complementos y repositorios de Kodi subidos |
| `trakt.properties`, `trakt_state.json` | Tokens de Trakt (modo 600) y estado de sincronización / historial |
| `trackers.properties`, `trackers_state.json` | Tokens / claves de rastreadores alternativos (modo 600) e historial en caché |
| `jellyfin.properties` | Servidor Jellyfin y token de acceso (modo 600) |
| `youtube.json` | Suscripciones de YouTube, Ver más tarde, historial |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Favoritos de TV en vivo y lista M3U subida |
| `web_sources.txt` | Tus Fuentes web |
| `downloads.json`, `local_media.json` | Lista de descargas e historial de archivos locales |
| `themes/` | Temas personalizados |
| `backups/` | Copias de seguridad automáticas |
| `marketplace-*.json`, `marketplace-kodi.xml` | Caché del catálogo de la Tienda (Stremio y Kodi) |

En escritorio, la carpeta de configuración es privada para tu usuario (modo 700) y los archivos que contienen claves o tokens tienen modo 600.
En Android, las URL de los complementos, los inicios de sesión de IPTV y la contraseña de Ver juntos quedan fuera de la copia de seguridad en la nube y de la
transferencia entre dispositivos de Android, y los tokens se eliminan de los mensajes de registro.

Servicios de red utilizados: Cinemeta / metahub (títulos e imágenes), los complementos que instales, los catálogos de la Tienda
(stremio-addons.net, api.strem.io, mirrors.kodi.tv y cualquier repositorio de Kodi subido) cuando abres la Tienda,
TMDB / MDBList cuando añades sus claves, Wikidata y Wikipedia (franquicias, resúmenes, títulos), Wikimedia Commons (logotipos de
franquicias), el Internet Archive, Odysee, PeerTube, BitChute y otros sitios de vídeo para las fuentes de sitios de vídeo y las producciones
de fans, TVmaze para los pósteres de temporada sin clave de TMDB (Ajustes → Metadatos →
*Pósteres de temporada*), IntroDB / AniSkip / ani.zip / TheIntroDB para las marcas de tiempo de salto, Bitsearch / BT4G
cuando la búsqueda en índices de torrents está activada, Trakt (valoraciones, comentarios y títulos relacionados; tu cuenta solo
si inicias sesión), cualquier rastreador de visionado alternativo que conectes (MediaTracker, Ryot, Yamtrack, Watcharr, RSS de
Letterboxd, Simkl, MDBList o webhooks personalizados), YouTube (mediante yt-dlp / NewPipeExtractor), SponsorBlock, complementos de subtítulos,
iptv-org y Pluto TV para la TV en vivo, CodeFloe para buscar actualizaciones, el servidor Syncplay que elijas para Ver juntos,
y los pares de BitTorrent cuando transmites un torrent. Los pares del torrent ven tu dirección IP (se recomienda una VPN), y
la asignación de puertos del router mediante UPnP / NAT-PMP está desactivada salvo que la actives (Ajustes → Streaming → Abrir puertos del router).

Las páginas de título también consultan TVmaze (título propio de una serie, su servicio de streaming y sinopsis de
episodios), tabii (sinopsis de sus series) y los catálogos de National Theatre at Home, Marquee TV y Globe Player
(producciones teatrales). Los logotipos se cargan desde los sitios de los propios servicios o desde TMDB.

## Seguridad

- **Sandbox de complementos:** en el escritorio, los plugins `.cs3` de CloudStream se ejecutan fuera de la app, en un
  proceso de trabajo por repositorio (cuatro como máximo a la vez), y cada complemento de Kodi en su propio proceso de
  Python. Conservan el acceso a internet; todo lo que devuelven (URL de transmisiones, cabeceras, subtítulos) se valida.
  Sin un sandbox que funcione, no se ejecutan. Ajustes → Complementos → **Sandbox de plugins** muestra el modo activo.
  - **GNU/Linux:** **bubblewrap** oculta tu carpeta personal, los tokens de CosmiStream, D-Bus y la pantalla; en x86_64 y
    ARM64, un filtro seccomp bloquea además los sockets Unix. Los plugins solo pueden leer el código convertido.
  - **Flatpak:** un sub-sandbox de `flatpak-spawn --sandbox` con el mismo filtro seccomp.
  - **Windows:** un AppContainer (solo internet, sin acceso a tus archivos) y un objeto de trabajo (job object) que
    limita procesos y memoria.
  - **macOS:** un perfil de `sandbox-exec` sin acceso a tus archivos, al llavero ni a los tokens de CosmiStream.
  - La CI ejecuta la autocomprobación del sandbox de la app en Windows y macOS; más allá de eso, esos dos sandboxes se
    han usado poco.
  - **BSD y GNU/Hurd:** no hay sandbox, así que los complementos no se ejecutan.
- **Complementos en Android:** los plugins de CloudStream se ejecutan en un proceso aislado, sin permisos ni red (la app
  se conecta por ellos). Los complementos de Kodi están reforzados, pero considera que pueden llegar a todo lo que llega
  CosmiStream, tus cuentas incluidas: instala solo los que te merezcan confianza.
- **Confianza en los complementos:** añadir un repositorio de CloudStream o instalar un ZIP de Kodi pide confirmación una vez, los plugins
  solo se descargan por HTTPS, y cada `.cs3` instalado queda fijado por SHA-256 y se comprueba antes de cargarse. Las dependencias de los
  complementos de Kodi se muestran para su aprobación antes de instalarse.
- **Actualizaciones firmadas:** cada versión incluye `SHA256SUMS` y `SHA256SUMS.sig` (Ed25519). El actualizador de escritorio comprueba
  ambos con la clave pública integrada en la app; las actualizaciones de Android están protegidas por la clave de firma del APK.
- **Red:** los complementos no pueden redirigir peticiones hacia tu red local, las credenciales de Jellyfin y Kodi nunca siguen
  redirecciones, los enlaces magnet y los enlaces de otras apps piden confirmación antes de reproducirse, y mpv siempre verifica los certificados TLS.
- **Informes:** informa de los problemas de seguridad de forma privada a través del repositorio de CodeFloe o de GitHub.

## Compilar desde el código fuente

### Escritorio (GNU/Linux; el mismo jar funciona en todos los sistemas de escritorio)

Requiere **JDK 17+** y **Gradle** (para el módulo compartido `:core`):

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

Para los demás sistemas, copia el jar en `dist/desktop-jars/` y ejecuta `packaging/build-jpackage.sh windows` (en
Windows, con JDK 17+ y 7-Zip) o `packaging/build-jpackage.sh macos` (en macOS), o `packaging/build-portable.sh`
para el tarball de BSD / GNU/Hurd. `packaging/natives/README.md` explica las compilaciones de libtorrent para FreeBSD y GNU/Hurd.

`desktop/cloudstream-bridge/build.sh` compila el pequeño jar adaptador que permite a la app de escritorio ejecutar plugins `.cs3` de CloudStream
(su propia búsqueda, búsqueda de episodios, `loadLinks` y extractores), de modo que sus transmisiones se reproducen directamente en el
panel Fuentes. El entorno de ejecución de plugins que usa (la biblioteca JVM de CloudStream, Kotlin, OkHttp, Jsoup y dex2jar, ~24 MB,
fijado por SHA-256 en `desktop/src/main/resources/cloudstream/runtime.lock`) lo descarga la app la primera vez
que se usa un plugin de CloudStream. Sin el adaptador, la app recurre a un extractor de páginas sencillo. Las peticiones de CloudStream
dividen el ClientHello de TLS para que el filtrado por nombre de host (SNI) del proveedor de Internet no las corte; define
`COSMISTREAM_SNI_BYPASS=0` para desactivarlo. Los enlaces magnet / `.torrent` de los plugins se transmiten y descargan como los de
Torrentio. Los sitios protegidos por un desafío de Cloudflare se abren en un navegador instalado de la familia Chromium (Chromium,
Chrome, Brave, Edge, Vivaldi o `COSMISTREAM_BROWSER`) con su propio perfil de CosmiStream; la ventana solo aparece en
pantalla cuando la comprobación necesita un clic, y la cookie de autorización resultante se reutiliza para ese sitio.

En Android, Ajustes → Fuentes y complementos → Plugins de CloudStream añade repositorios e instala plugins `.cs3`,
que se ejecutan de forma nativa (DexClassLoader) con la biblioteca de CloudStream incluida; las comprobaciones de Cloudflare usan un WebView.

El lanzador pasa `--add-exports=java.desktop/sun.awt` y `--add-opens=java.desktop/sun.awt.X11` para que mpv pueda
integrarse dentro de la ventana en X11/XWayland (mediante su id de ventana X11). El modo Wayland nativo (Ajustes → Reproductor → Ventana
de vídeo, o alternativa automática en sesiones de Wayland puro) ejecuta mpv directamente en Wayland mediante JSON IPC sin necesitar
un id de ventana X11.

- **AppImage:** `packaging/build-appimage.sh` (usa `appimagetool` de AppImageKit; el AppDir se genera en
  `dist/CosmiStream.AppDir`).
- **Flatpak:** `packaging/build-flatpak.sh` (runtime Freedesktop 26.08 con la extensión OpenJDK 17; manifiesto
  en `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

La firma de versiones lee `COSMISTREAM_KEYSTORE` (ruta), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` y
`COSMISTREAM_KEY_PASSWORD` del entorno; sin ellas, los APK de versión se firman con la clave de depuración. Las reglas keep de R8
están en `android-app/proguard-rules.pro`.

## Notificador autoalojado (nuevos episodios y estrenos)

`notifier/` es un servicio opcional y autoalojado (Java 17, sin dependencias de terceros, GPLv3) que envía
notificaciones **UnifiedPush** a la app de Android cuando hay nuevos episodios de las series que sigues y para las películas seguidas
próximas y ya estrenadas, usando los datos de estrenos de Cinemeta. Los mensajes son WebPush estándar (cifrados según RFC 8291,
firmados con VAPID), así que funcionan con cualquier distribuidor de UnifiedPush, como ntfy.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Colócalo detrás de un proxy inverso con TLS e introduce su URL y su token en la app. Cada dispositivo registra además su propia
clave aleatoria, para que otros poseedores del token no puedan cambiar ni eliminar su suscripción; los endpoints de push deben ser hosts HTTPS
públicos, y `/test` tiene limitación de frecuencia. Consulta
[`notifier/README.md`](notifier/README.md) para la configuración, la API HTTP y el formato de la carga útil.

## Compilaciones y publicaciones automatizadas

`.github/workflows/build.yml` compila APK de versión de Android minimizados con R8 (uno por ABI más un APK universal), un
AppImage para GNU/Linux, un paquete Flatpak, el instalador y el zip de Windows, la imagen de disco de macOS, el tarball portátil
de BSD / GNU/Hurd, los paquetes de TV para Tizen y webOS y el jar del notificador (más una compilación de prueba de la imagen de contenedor) en cada push y pull
request. En la CI, define los secretos del repositorio `COSMISTREAM_KEYSTORE_B64` (keystore en base64) y los tres secretos de
firma anteriores; el archivo de mapeo de R8 se sube como artefacto para desofuscar las trazas de fallos. Todas las acciones están fijadas
a SHA de commits, y appimagetool y el runtime de AppImage están fijados y con suma de verificación comprobada.

Las etiquetas que coinciden con `v*` firman un archivo `SHA256SUMS` con el secreto `COSMISTREAM_UPDATE_SIGNING_KEY` (Ed25519, PEM PKCS#8;
la publicación falla sin él) y lo publican, junto con su `SHA256SUMS.sig` y los artefactos, en la GitHub Release, y
el mismo trabajo los replica en la [versión de CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases) correspondiente (la fuente para Obtainium y
el repositorio F-Droid de Barış) mediante `packaging/forgejo-release.sh`, creando la versión si hace falta. Para no acercarse a
la cuota de adjuntos de CodeFloe, los recursos principales (APK ARM, AppImage, Flatpak y jar del notificador) se suben
directamente a CodeFloe para las 3 últimas versiones, mientras que los APK universales y x86/x86_64, más grandes, y los adjuntos
de versiones antiguas o reemplazadas se enlazan como recursos de versión externos de Forgejo que apuntan a la GitHub Release.
Las etiquetas con un `-suffix` (por ejemplo `v0.2.0-beta.1`) se convierten en versiones preliminares. Todo se compila solo en runners de GitHub,
y los trabajos se omiten si las Actions de CodeFloe recogen el flujo de trabajo. El paso de réplica necesita un
secreto `CODEFLOE_TOKEN` (token de acceso de CodeFloe con permiso de escritura en el repositorio) y se niega a publicar si faltan los
secretos de firma de versiones, para que los APK firmados con la clave de depuración nunca lleguen a CodeFloe.

## Estado de las pruebas

Qué se comprueba, y cómo, a fecha de la 0.7. "Experimental" en
[Instalación](#instalación) significa que una plataforma se compila y la CI la comprueba, pero apenas se ha usado en dispositivos reales.

**Comprobado por la CI en cada push** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Paquete | Comprobaciones automáticas |
|---|---|
| APK de Android y Android TV | pruebas unitarias del núcleo (`:core:jvmTest`), compilación de versión con R8 |
| AppImage y Flatpak de GNU/Linux | pruebas unitarias del núcleo, compilación |
| Windows `.msi` y `.zip` | solo compilación (aún sin comprobación de arranque); autocomprobación del sandbox de plugins |
| macOS `.dmg`, Apple Silicon e Intel | la app del `.dmg` arranca y sigue funcionando durante 45 s sin informe de fallo, con una captura de pantalla (la de Apple Silicon muestra la pantalla de perfiles, los menús en la barra de menús de macOS y la barra de título con el tema); la biblioteca libtorrent4j incluida se carga y una sesión de torrent funciona durante 15 s; se comprueba que el lanzador y el entorno de ejecución de Java corresponden a la CPU del `.dmg`; autocomprobación del sandbox de plugins |
| Biblioteca libtorrent4j para macOS Intel | compilada desde el código fuente v2.1.0-35 de libtorrent4j; funciones JNI exportadas comparadas con las del proyecto original, pruebas de humo nativas y de Java, enlazada solo con bibliotecas del sistema |
| App Samsung Tizen / LG webOS | comprobación de JavaScript |
| Notificador autoalojado | pruebas unitarias |
| Bibliotecas de torrent para FreeBSD / GNU/Hurd (etiquetas de versión) | compiladas en máquinas virtuales; prueba de humo nativa, prueba de humo de Java en FreeBSD |
| Versiones | `SHA256SUMS` firmado y la firma verificada con la clave de actualización de las apps |

**Probado a mano:**

- GNU/Linux (KDE Plasma en X11 y Wayland): el AppImage y el Flatpak, incluidas la barra de título propia de la app y
  el menú global en el panel de Plasma.
- Android: los APK en un móvil, una tableta, un dispositivo Android TV (Allwinner H618: funciona bien, a veces un poco lento) y
  en una máquina virtual.
- Windows: el instalador `.msi` en una máquina virtual (el `.zip` portátil todavía no), incluida la barra de título propia
  de la app.
- App Samsung Tizen / LG webOS: como página web en un navegador de escritorio.

**Aún sin probar. Se buscan testers:** el mantenedor no puede probar lo siguiente. Si puedes, prueba la última versión
y [abre una incidencia](https://codefloe.com/BarisBayraktar/CosmiStream/issues) con lo que funcionó y lo que no
(Ajustes → Acerca de → Informar de un problema rellena los datos de tu sistema).

- El `.wgt` de Samsung y el `.ipk` de LG en una TV real (solo se ha probado la versión para navegador).
- macOS a mano: el `.dmg` de Apple Silicon y el `.dmg` de Intel más allá de la comprobación de arranque de la CI (la máquina virtual de macOS descrita abajo
  nunca superó la instalación de Ventura, así que se ha dejado de lado por ahora).
- Windows: el `.zip` portátil (la CI solo lo compila; todavía no hay comprobación de arranque).
- CosmiStream TV en más dispositivos y televisores, como un Sony Android TV (envía las líneas `CosmiFrames` de Ajustes →
  Acerca de → Registro de la app; indican qué perfil de renderizado recibió el dispositivo).

**Probar CosmiStream TV como en un dispositivo de TV de gama baja.** `packaging/android-tv-emulator.sh [app.apk]` crea e inicia un
emulador de Android TV 12 configurado como un dispositivo Allwinner H618 (4 núcleos, 4 GB de RAM, un heap de Java de 384 MB, un espacio de usuario
solo de 32 bits) e instala el APK indicado. Usa el APK `x86`: se ejecuta en un proceso de 32 bits como `armeabi-v7a` en esos
dispositivos. `SLOW_CORES=1` lo ejecuta en los E-cores de una CPU Intel híbrida, y `HEAP_MB` / `RAM_MB` / `CORES` cambian el resto.
Necesita KVM y una pantalla; los fallos se ven con `adb logcat -b crash -d` y en el informe propio de la app en el siguiente arranque.

**Probar la app de macOS para Intel sin un Mac.** `packaging/macos-vm-qemu.sh` ejecuta macOS Ventura en QEMU/KVM con
OpenCore (la configuración de [OSX-KVM](https://github.com/kholia/OSX-KVM), fijada): descarga la imagen de recuperación de Ventura
desde Apple, crea el disco y arranca el instalador (`--no-installer` después, `--delete` para eliminar la máquina virtual;
las descargas se quedan en `~/.cache/cosmistream-macos-vm` hasta que borres esa carpeta).
Necesita una CPU Intel con VT-x, KVM con `ignore_msrs=1` (el script muestra el comando) y, para tener ventana, el backend GTK
o SDL de QEMU (en Arch `qemu-ui-gtk`; sin ninguno, la pantalla está en VNC en `localhost:5900`).
`packaging/macos-vm.sh` hace lo mismo en VirtualBox, pero la recuperación de Ventura no detecta el teclado de VirtualBox en
todos los equipos. La licencia de Apple solo permite máquinas virtuales de macOS en hardware de Apple. Estado: en el único PC probado hasta ahora, la
instalación de Ventura no llegó a completarse (kernel panics); los scripts se mantienen para quien quiera llevarlo más lejos.

## Estructura del proyecto y más documentación

| Ruta | Qué es |
| --- | --- |
| `core/` | Lógica compartida en Kotlin Multiplatform: proveedores, metadatos, saltos / A continuación, modelos de reproducción, actualizador |
| `desktop/` | App de escritorio para GNU/Linux, Windows, macOS, los BSD y GNU/Hurd (Java Swing, mpv integrado o en ventana nativa mediante JSON IPC, libtorrent4j) |
| `tv-app/` | App web de TV para Samsung Tizen / LG webOS |
| `android-app/` | App de Android y Android TV |
| `notifier/` | Notificador UnifiedPush autoalojado opcional |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), tarballs portátiles de BSD / GNU/Hurd y Libre, bibliotecas nativas de libtorrent, metadatos AppStream, scripts de publicación |
| `guix.scm` | Paquetes de GNU Guix: CosmiStream Libre (compilado desde el código fuente, GNU/Linux-libre) y su app web (GNU/Hurd) |
| `fastlane/` | Metadatos y registros de cambios para F-Droid / tiendas |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): visión general de la arquitectura
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): protocolo de complementos de Stremio, Trakt, Jellyfin, Kodi y límites de los torrents
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): cadena de reproducción, saltar segmentos, A continuación y HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): planes

## Licencia

CosmiStream es software libre: puedes redistribuirlo y/o modificarlo según los términos de la
[GNU General Public License](LICENSE) publicada por la Free Software Foundation, ya sea la versión 3 de la
Licencia o (a tu elección) cualquier versión posterior.

Qué más incluye cada paquete: [avisos de terceros](THIRD-PARTY-NOTICES.md) (en inglés).
