<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (escuro)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (claro)" width="180" />
</p>

# CosmiStream

[![Get it on Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Get it on Barış' F-Droid Repo](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · **Português** · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

O CosmiStream é um media center livre (GPLv3+) e focado em privacidade para **GNU/Linux**, **Android** e **Android TV**, com
builds experimentais para **Windows**, **macOS**, os **BSDs** (FreeBSD, OpenBSD, NetBSD, DragonFly BSD),
**GNU/Hurd** e **smart TVs Samsung (Tizen) / LG (webOS)**.
Ele reúne em um só reprodutor os streams das suas extensões, torrents, seu próprio servidor Jellyfin / Emby / Silo, arquivos locais, TV ao vivo e conteúdo
oficial do YouTube — com Trakt, rastreadores de exibição FOSS e na nuvem, um calendário de lançamentos, interface de TV de 10 pés
tanto no Android TV quanto no PC, e Assistir juntos, sem anúncios, analytics, contas ou serviços do Google.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **A revisão humana é bem-vinda.** Se você ler o código, testar uma versão ou verificar a segurança, abra uma issue ou um pull request no [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream): cada achado ajuda.
>
> **Divulgação sobre IA.** Sou estudante de astrofísica, sem experiência prévia no desenvolvimento de apps de media center, por isso o CosmiStream foi desenvolvido
> com ampla assistência de IA, sob minha direção, testes, revisão e iteração.
>
> Por transparência, hospedo meus projetos de software assistidos por IA no CodeFloe, com um espelho no GitHub quando aplicável,
> e não no Codeberg. Reservo minha conta no Codeberg para pesquisa e para software sem assistência de IA ou apenas
> levemente assistido por IA.
>
> O CosmiStream continua sendo software livre: seu código-fonte é público, o uso de assistência de IA é divulgado abertamente,
> e a revisão e as contribuições da comunidade são bem-vindas.

## Capturas de tela

### TV e celular

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Início no Android TV e em um celular" />
      <h3>Início</h3>
      Um destaque com o que está em alta, Top 10 de hoje e fileiras do Cinemeta, das suas extensões, do Jellyfin e do Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="A página de uma série no Android TV e em um celular" />
      <h3>Páginas de títulos</h3>
      Notas, elenco, temporadas e todos os streams das suas extensões, torrents, plugins e do Jellyfin em uma única lista.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="O elenco e os trailers de um filme no Android TV" />
      <h3>Elenco, episódios e trailers</h3>
      Temporadas e episódios com suas artes, o elenco e trailers que são reproduzidos no app.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Desenhos animados no Android TV e Descobrir em um celular" />
      <h3>Descobrir, documentários e desenhos animados</h3>
      Navegue por tipo e gênero, além de documentários, desenhos animados e teatro gratuitos direto dos seus próprios sites.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Uma lista de canais de TV ao vivo no Android TV" />
      <h3>TV ao vivo</h3>
      Canais gratuitos por país e categoria, Pluto TV, suas próprias playlists M3U, portais Xtream Codes e Stalker, com
      guias de programação e catch-up.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Configurações de aparência das legendas com pré-visualização ao vivo no Android TV" />
      <h3>Legendas</h3>
      Legendas online nos seus idiomas, com tamanho, cor e fundo ajustáveis e pré-visualização ao vivo.
    </td>
  </tr>
</table>

### No desktop

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="Início no app de desktop no GNU/Linux" />
      <h3>Início</h3>
      A mesma biblioteca no GNU/Linux, Windows, macOS e nos BSDs, em uma janela com a barra de título própria do CosmiStream.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="A página de uma série com suas temporadas e episódios no app de desktop" />
      <h3>Páginas de títulos</h3>
      Temporadas, episódios, notas e todas as fontes, com o ponto de onde continuar guardado.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="O reprodutor do desktop com seus controles" />
      <h3>Reprodutor</h3>
      mpv dentro da janela (nativamente no Wayland), com legendas, streams, transmissão e Assistir juntos.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Canais de TV ao vivo com seu guia de programação no app de desktop" />
      <h3>TV ao vivo</h3>
      Canais por país e categoria com o que está passando agora e a seguir, além de Xtream Codes, portais Stalker, suas próprias
      playlists, catch-up e gravação.
    </td>
  </tr>
</table>

### Configurações

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Configurações de interface" />
      <b>Interface</b><br />Zoom, tamanho do texto, idioma, modo TV, barra de título e layout de navegação.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Configurações de aparência das legendas com pré-visualização ao vivo" />
      <b>Áudio e legendas</b><br />Idiomas, legendas online e sua aparência com pré-visualização ao vivo.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Configurações do reprodutor" />
      <b>Reprodutor</b><br />Motor do player, Dolby Vision, decodificação por hardware, som surround e pular segmentos.
    </td>
  </tr>
</table>

## Sumário

- [Capturas de tela](#capturas-de-tela)
- [Destaques](#destaques)
- [Registo de alterações](#registo-de-alterações)
- [Instalação](#instalação)
- [Primeiros passos](#primeiros-passos)
- [Guia do desktop](#guia-do-desktop)
  - [Início, Descobrir, Biblioteca e Calendário](#início-descobrir-biblioteca-e-calendário)
  - [Franquias](#franquias)
  - [Páginas de títulos e streams](#páginas-de-títulos-e-streams)
  - [O reprodutor](#o-reprodutor)
  - [TV ao vivo e IPTV](#tv-ao-vivo-e-iptv)
  - [YouTube](#youtube)
  - [Assistir juntos](#assistir-juntos)
  - [Downloads e arquivos locais](#downloads-e-arquivos-locais)
  - [Extensões, Loja e Fontes web](#extensões-loja-e-fontes-web)
  - [Jellyfin, Emby e Silo](#jellyfin-emby-e-silo)
  - [Trakt e rastreadores](#trakt-e-rastreadores)
  - [Referência das configurações](#referência-das-configurações)
- [Android e Android TV](#android-e-android-tv)
  - [CosmiStream TV (o app para Android TV)](#cosmistream-tv-o-app-para-android-tv)
- [Arquivos e privacidade](#arquivos-e-privacidade)
- [Segurança](#segurança)
- [Compilar a partir do código-fonte](#compilar-a-partir-do-código-fonte)
- [Notificador auto-hospedado](#notificador-auto-hospedado-novos-episódios-e-lançamentos)
- [Builds e lançamentos automatizados](#builds-e-lançamentos-automatizados)
- [Estado dos testes](#estado-dos-testes)
- [Estrutura do projeto e mais documentação](#estrutura-do-projeto-e-mais-documentação)
- [Divulgação sobre IA](#ai-disclosure)
- [Licença](#licença)

## Destaques

- **Uma biblioteca para tudo:** extensões compatíveis com o Stremio, **repositórios e plugins `.cs3` do CloudStream**
  (rodando nativamente no Android e por meio de uma ponte dex2jar no GNU/Linux, com streams diretos em Fontes), extensões
  e repositórios ZIP do Kodi (com um navegador do Kodi e runtime Python integrados ao app no desktop), torrents transmitidos enquanto
  são baixados, Jellyfin (filmes, séries, música, fotos, livros), arquivos locais, downloads, TV ao vivo / IPTV, Pluto TV e
  episódios completos oficiais de canais verificados do YouTube.
- **Franquias:** Star Trek, Star Wars, o MCU, a DC, o MonsterVerse, a Terra-média, Doctor Who e
  outras, cada uma com suas séries, filmes, documentários, **featurettes** e **produções de fãs** (Axanar, o
  Roddenberry Archive e outros filmes de fãs reproduzidos direto de onde seus criadores os publicam), a partir do Wikidata,
  de listas verificadas à mão e do YouTube.
- **Um reprodutor de verdade com upscaling por GPU:** mpv embutido na janela no X11/XWayland ou rodando nativamente no Wayland
  com escala fracionária, VRR e HDR no Wayland (VLC como alternativa, ou qualquer reprodutor externo que você escolher), com seleção
  de faixas, legendas online correspondentes ao lançamento em reprodução (e erguidas acima dos controles enquanto eles aparecem),
  pular abertura / recapitulação / créditos, A seguir, SponsorBlock, tratamento de HDR, saúde dos peers
  do torrent, **18 predefinições GLSL de upscaling e nitidez** (NVIDIA NIS, upscaling neural ArtCNN, estilo Sony Reality Creation
  XR, AMD CAS, Anime4K v4, FSRCNNX) tanto no desktop quanto no Android, e um hook de filtro opcional **VapourSynth / NVIDIA
  RTX VSR (`.vpy`)** no GNU/Linux.
- **Sincronização e rastreadores:** **Configurações → Rastreadores** unificado, combinando o Trakt (scrobbling, histórico completo direto
  na Biblioteca, lista para assistir bidirecional e A seguir) com rastreadores FOSS auto-hospedados (**MediaTracker**, **Ryot**,
  **Yamtrack**, **Watcharr**, webhooks personalizados Jellyfin/JSON) e rastreadores na nuvem (**Letterboxd**, **Simkl**,
  **MDBList**), progresso de listas de anime no **AniList / MyAnimeList**; selos de assistido por título e um
  Calendário de lançamentos para as séries acompanhadas.
- **Interface de TV Cinema de 10 pés (Android TV, Samsung / LG e PC):** layout de cinema com uma barra lateral de ícones à esquerda no Android TV e
  uma barra superior na Samsung / LG (**Início**, **Descobrir**, **Documentários**, **Teatro**, **Desenhos animados**, **Franquias**
  no Android TV, **TV ao vivo**, **Biblioteca**, **Configurações**), um anel de foco fino na cor de destaque do tema, com o pôster focado saltando como
  os cards do launcher do Android TV, destaque em tela cheia com pré-visualização ao vivo do foco, fileira numerada Top 10 de hoje, legendas limpas
  de 2 linhas nos cards, buffering animado de torrents, **canais na tela inicial do Android TV e sincronização com Reproduzir a seguir** (um canal de TV ao vivo
  com seus canais favoritos que começa a passar ao vivo quando focado), navegação suave por controle remoto / teclado no PC e uma alternância
  instantânea do modo TV no PC desktop (`Ctrl+Shift+T`).
- **Assistir juntos:** reprodução sincronizada com amigos pelo protocolo Syncplay (desktop, Android, TV).
- **Loja de extensões e catálogos no Início:** navegue e instale mais de 700 extensões da comunidade de stremio-addons.net,
  da coleção oficial do Stremio e do repositório oficial do Kodi (além de enviar arquivos `.zip` de extensões e repositórios do Kodi
  e links nativos `stremio://`); as extensões de catálogo instaladas aparecem automaticamente como fileiras no Início.
- **Do seu jeito:** detecção automática do idioma do dispositivo entre **14 idiomas** (com ajuste manual em Configurações →
  Interface), perfis locais com fotos de perfil integradas ou uma foto sua, uma escolha de fundos desenhados para "Escolha um perfil"
  (astro e cinema, ficção científica, quadrinhos) tingidos com o seu tema, 10 temas mais temas JSON personalizados,
  as caixas de diálogo de arquivos do sistema no desktop (com um seletor próprio que acompanha o tema no modo TV e em dispositivos Android / Android TV
  sem seletor de arquivos do sistema), zoom da interface e tamanho do texto, backup e restauração.
- **Em casa no desktop:** uma barra de título desenhada no tema do app (estilo Breeze: o ícone do app, ∨ ∧ e um círculo
  de fechar, cantos arredondados; os diálogos mostram o título centralizado) no Windows e, opcionalmente, no GNU/Linux, BSD e GNU/Hurd; no macOS, uma barra de título
  com o tema e os semáforos nativos. Menus (**Arquivo**, **Ir**, **Visualização**, **Ajuda**) no menu global do desktop: o painel
  do Plasma no X11 e no Wayland, painéis no estilo Unity e a barra de menus do macOS.
- **Privado e reforçado:** sem anúncios, sem analytics, sem telemetria, sem conta. Tudo fica armazenado no seu dispositivo.
  No desktop (GNU/Linux, Windows, macOS), as extensões do CloudStream e do Kodi rodam em uma sandbox sem acesso à sua pasta pessoal, e as atualizações
  do desktop só são instaladas quando a assinatura do lançamento é verificada (veja [Segurança](#segurança)).

## Registo de alterações

As versões mais recentes; [todas as versões](https://codefloe.com/BarisBayraktar/CosmiStream/releases) têm as notas
completas. As aplicações de desktop, Android e Android TV mostram as **Novidades** antes de instalar uma
atualização, com as notas de cada versão desde a sua (no máximo, as 10 últimas).

**0.7.10**

- Picture-in-Picture redesenhado no PC, Android e YouTube (±10 s, encaixe nos cantos, troca de canal e proporção real)
- Planos de fundo no PC (Configurações → Temas): Noite estrelada, Nebulosa cósmica, Aurora boreal, Constelações, Brilho de cinema e imagem personalizada
- Logotipos reais de complementos e janela «Adicionar complemento» redesenhada com prévia ao vivo
- Prévia de trailers ao passar o mouse agora com som, indicador de carregamento e em «Continuar assistindo»
- Botão «Receber notificações de novos episódios» nas páginas de séries em todos os 13 idiomas
- Corrigida a trepidação do Calendário e redesenhado o menu de exportação Google Agenda / `.ics`

**0.7.9**

- O Calendário agora também está em celulares e TVs: os episódios das séries que você segue, mês a mês
- Adicione todos os próximos episódios, ou só um, ao seu próprio calendário; a TV mostra um código QR para o celular
- Centenas de textos que ainda estavam em inglês foram traduzidos, e muitos erros menores foram corrigidos
- A busca nas Configurações também encontra as opções de cada página
- Android TV: no fim de um episódio, o próximo pode ser iniciado com o controle, e nenhuma mensagem cobre a imagem
  quando não há legendas
- Samsung, LG: A seguir: o próximo episódio começa sozinho ou pergunta antes (Configurações → Reprodução)

**0.7.8**

- As páginas dos títulos mostram onde assistir, com os logotipos dos serviços; produções teatrais levam ao National
  Theatre at Home, Marquee TV ou Globe Player, e a página Teatro lista os serviços de teatro
- Cada perfil tem seu próprio tema e cor de destaque
- Séries feitas no seu idioma mostram o próprio título ("Çırak"), e sinopses de episódios que faltavam são
  preenchidas, no seu idioma quando há
- Login do Trakt na TV ou em outro dispositivo: escaneie um QR code e aprove no celular, sem digitar nada
- Fontes que não têm um título não dizem mais "falha na pesquisa"
- Campos de busca e menus de lista estão traduzidos; no Android TV a barra lateral não corta mais os nomes
- O modo escuro forçado do celular não escurece mais os botões nem põe um brilho atrás dos títulos
- Samsung, LG: Onde assistir, um tema por perfil e títulos e sinopses de episódios no seu idioma também estão aqui;
  renomear o perfil em uso não muda mais para outro

**0.7.7**

- Os títulos aparecem no idioma dos metadados nos pôsteres, no Início, nas páginas dos títulos e no player (quando
  há tradução)
- Episódios sem nome próprio são identificados no idioma do aplicativo
- As datas seguem o formato do idioma do aplicativo

**0.7.6**

- Android, Android TV: Instalar ou remover um plugin não faz mais a lista pular, e as páginas mantêm a posição ao
  atualizar
- Desktop: Usa menos memória, e os plugins do CloudStream recém-instalados ficam prontos em menos da metade do tempo
- Desktop: Rolagem mais fluida em Início, Descobrir e TV ao vivo
- TV ao vivo: o próximo programa não é mais o que já está no ar
- Selos "Nos cinemas" e "No teatro" nos pôsteres
- A partir da próxima atualização, as Novidades aparecem no idioma do aplicativo

**0.7.5**

- **Apps Android menores**: o app do celular tem cerca de 37 MB a menos e o do Android TV cerca de 15 MB.
- **Continuar pelo Início**: depois de um episódio terminado, o próximo começa na mesma fonte.
- **Reprodutor externo**: um botão próprio no reprodutor, no desktop e no Android. Nos celulares o reprodutor tem
  menos botões e um painel com abas; sincronização, imagem e HDR ficam em Mais.
- **Selo HDR**: o reprodutor mostra HDR10, HDR10+, HLG ou Dolby Vision.
- Repositórios CloudStream da comunidade no Marketplace; as listas de fontes não perdem mais itens ao reabrir um
  título.
- Novas janelas de atualização, novidades e mensagens, e muitas traduções.

**0.7.4**

- **As extensões ficam longe dos seus dados**: no Android, os plugins do CloudStream correm num processo isolado,
  tal como as extensões do Kodi onde o dispositivo o permite. O Windows e o macOS também as executam agora numa
  sandbox, e no GNU/Linux já não são executadas sem ela.
- **Retomar com a mesma fonte**: Reproduzir, Continuar assistindo e o episódio seguinte iniciam a última fonte
  usada, no desktop, Android e Android TV.
- **Som surround**: o áudio convertido para TVs Samsung / LG mantém o 5.1, e o desktop e o Android têm uma nova
  definição de passthrough de áudio.
- O Marketplace está em Extensões no desktop e no Android, agora com plugins do CloudStream.
- Android / Android TV: as linhas do Início podem ser ocultadas e reordenadas, e Voltar regressa ao mesmo lugar. A
  aplicação de TV tem cerca de 40 MB a menos e mostra os catálogos das extensões.
- Desktop: as janelas de ficheiros do sistema, uma linha HDR no painel da transmissão do leitor e um instalador
  `.exe` para Windows.
- A sincronização com o Trakt já não pode apagar itens da Biblioteca, e as gravações resistem a falhas de rede.
- O Android 8.0 é agora a versão mais antiga suportada.

**0.7.3**

- O modo TV do desktop funciona como a aplicação Android TV: o cartão em foco destaca-se em vez de ter uma moldura
  branca, a sua linha desliza por baixo, a página segue a linha em foco e o banner muda gradualmente para o título
  em foco.
- Novos pacotes para GNU/Linux em ARM64 e Windows 11 em ARM (o Windows em ARM não reproduz torrents).
- **Novidades** na janela de atualização: novo no Android e Android TV, já não é saltado no desktop, e em
  Definições → Sobre nas TVs Samsung / LG.
- **As TVs Samsung / LG e o PC comunicam de forma cifrada**: o PIN é usado uma vez para emparelhar e nunca é
  enviado. Atualize o CosmiStream em ambos e emparelhe de novo.
- **Os inícios de sessão guardados e as chaves dos complementos estão cifrados**: com o porta-chaves do sistema no
  desktop e com o Android Keystore nos telemóveis e no Android TV. As cópias de segurança podem ter senha.
- Android: as gravações agendadas começam com a aplicação fechada e após um reinício, e uma interrompida continua.
- Android: as atualizações verificam a assinatura da versão em todas as versões do Android, e a aplicação para
  telemóvel já não pede acesso a todos os ficheiros.
- Android / Android TV: o Início abre de imediato com as últimas listas, e os cartazes ficam no dispositivo em vez
  de serem descarregados de novo a cada arranque e deslocamento.
- Muitas correções de segurança e estabilidade em todas as aplicações.

**0.7.2**

- Desktop: o vídeo volta a aparecer dentro do leitor no modo Wayland nativo no KDE Plasma.
- Desktop: os gestores de tarefas mostram o processo como CosmiStream em vez de java.

**0.7.1**

- Franquias: Star Trek, Star Wars, MCU, DC, Terra Média, Doctor Who e outras, cada uma com séries, filmes,
  documentários, produções de fãs e conteúdos extra.
- Conteúdos extra na página de cada título: bastidores, cenas eliminadas e erros de gravação.
- As legendas sobem acima dos controlos do leitor, correspondem ao ficheiro em reprodução e lembram o seu atraso.
- Mais fontes de vídeo: Internet Archive, PeerTube, BitChute e Odysee.

**0.7.0**

- TV em direto: Xtream Codes, portais Stalker / Ministra, catch-up e gravação (desktop, telemóveis e tablets).
- AniList e MyAnimeList; mais de um servidor Jellyfin / Emby / Silo; as aplicações em 14 idiomas.
- Android TV: navegação flutuante, perfis de renderização e correções de bloqueios e uso de memória em boxes
  lentas.
- Desktop: barra de título própria do CosmiStream e menu global; streaming de torrents em Macs Intel.

## Instalação

- **Barış' F-Droid Repo (F-Droid / Droid-ify / Neo Store):** [página de configuração e QR code](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - URL do repositório: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Contém tanto o **CosmiStream** (`app.cosmistream.android`, celulares e tablets) quanto o **CosmiStream TV**
    (`app.cosmistream.android.tv`, [o app para Android TV](#cosmistream-tv-o-app-para-android-tv)).
  - Impressão digital SHA-256 do repositório: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** toque no selo *Get it on Obtainium* acima para acompanhar os lançamentos do CodeFloe diretamente. Para o app de TV, use
  [CosmiStream TV no Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (aparelhos de 64 bits; em um aparelho de 32 bits, mude o filtro de APK para `-armv7`).
- **Download direto:** cada [lançamento no CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (espelhado no [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)) traz:
  - APKs Android por ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) e um APK universal,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` e `…-x86.apk`,
    o [CosmiStream TV](#cosmistream-tv-o-app-para-android-tv) para Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` para GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, um pacote Flatpak,
  - `CosmiStream-<version>-linux-arm64.tar.gz` para GNU/Linux em ARM64 (Java incluído),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (instalador) e `…-windows-x86_64.zip` (portátil) para Windows 10/11,
  - `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` para Windows 11 em ARM (sem streaming de torrents),
  - `CosmiStream-<version>-macos-arm64.dmg` para macOS em Apple Silicon e `…-macos-x86_64.dmg` para Macs Intel
    (macOS 11 ou posterior),
  - `CosmiStream-<version>-unix-portable.tar.gz` para FreeBSD, OpenBSD, NetBSD, DragonFly BSD e GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, a [edição livre FSDG](#cosmistream-libre-fsdg) para
    GNU/Linux-libre e GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) e `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, o [notificador auto-hospedado](#notificador-auto-hospedado-novos-episódios-e-lançamentos) opcional.

### Requisitos no GNU/Linux

- **Java 17 ou mais recente** para o AppImage (o Flatpak traz seu próprio runtime).
- **mpv** para a reprodução (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). O **VLC** funciona como
  alternativa automática ou como reprodutor escolhido.
- **bubblewrap** (`bwrap`; o AppImage precisa dele para as extensões do CloudStream e do Kodi, que só rodam em sandbox).
  A maioria das distribuições já o inclui junto com o Flatpak; o build Flatpak usa sua própria sub-sandbox. Se ele faltar
  ou não conseguir criar uma sandbox (o Ubuntu restringe com AppArmor os namespaces de usuário sem privilégios), as
  extensões não rodam e o app diz o motivo.
- **Python 3** (`/usr/bin/python3`) para extensões do Kodi no desktop.
- Funciona tanto no **X11** quanto no **Wayland** (Wayland nativo e XWayland):
  - **Dentro do CosmiStream (X11 / XWayland):** embute o mpv diretamente na janela do CosmiStream.
  - **Janela nativa do Wayland (Configurações → Reprodutor → Janela de vídeo, ou alternativa automática em Wayland puro sem XWayland):**
    inicia o mpv nativamente no Wayland com `--wayland-app-id`, escala fracionária, VRR, HDR no Wayland
    (`--target-colorspace-hint=yes`) e controles remotos completos do CosmiStream e sincronização de tela cheia via JSON IPC.
    No **KDE Plasma**, **Hyprland** e **Sway** (e em outros compositores com o IPC do Sway), ele reproduz *dentro do reprodutor*:
    o Wayland não permite colocar a janela de um app dentro da de outro, então o compositor posiciona a janela sem bordas do mpv sobre a
    área de vídeo do reprodutor (o KWin por meio de um pequeno script do KWin, os outros por meio de `hyprctl` / `swaymsg`) e a mantém
    ali enquanto a janela se move, é redimensionada ou vai para tela cheia, com os controles do CosmiStream por cima. Cliques, a roda do mouse
    e as teclas do reprodutor sobre o vídeo vão para o CosmiStream. O GNOME não oferece meio de posicionar a janela de outro app (isso
    exigiria uma extensão do Shell), então lá e em outros ambientes o mpv mantém sua própria janela.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (experimental)

O instalador e o zip portátil incluem seu próprio runtime Java, o **mpv** e o **yt-dlp**; não é preciso mais nada.
Use o `.msi` para instalar o CosmiStream (entrada no menu Iniciar, atualizações pelo instalador) ou descompacte o `.zip`
em qualquer lugar e execute `CosmiStream.exe` (as atualizações substituem a pasta descompactada). O mpv reproduz dentro da janela do CosmiStream.
O **ffmpeg** não vem incluído: sem ele, os downloads do YouTube usam formatos de arquivo único (a reprodução não é afetada); coloque
o `ffmpeg.exe` no `PATH` para obter a melhor qualidade. Configurações → YouTube → *Instalar cópia própria* baixa o `yt-dlp.exe` se você
quiser um yt-dlp mais recente que o incluído. As configurações ficam em `%APPDATA%\CosmiStream`, os caches em
`%LOCALAPPDATA%\cosmistream`. O motor VLC não está disponível no Windows (o controle remoto do VLC lá não tem socket
local), então o mpv é sempre usado. As extensões rodam em um
AppContainer do Windows (veja [Segurança](#segurança)).

A desinstalação (`.msi` / `.exe`) remove os manipuladores de links que o CosmiStream registrou para o seu usuário.
Antes de apagar uma pasta portátil descompactada, execute `CosmiStream.exe --unregister-links`. Manualmente: apague em
`HKCU\Software\Classes` as chaves `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` que ainda apontem para `CosmiStream.exe`.

### macOS (experimental)

Há dois `.dmg`: `…-macos-arm64.dmg` para Apple Silicon e `…-macos-x86_64.dmg` para Macs Intel, ambos para
macOS 11 ou posterior, ambos com Java e yt-dlp incluídos e com streaming de torrents (o libtorrent4j upstream traz uma
biblioteca só para Apple Silicon; a de Intel é compilada a partir do mesmo código-fonte no CI). Instale o mpv com o Homebrew
(`brew install mpv`) ou o MacPorts. O mpv reproduz na sua própria janela, com os controles do CosmiStream funcionando como controle remoto.
Arraste o CosmiStream para *Aplicativos*. O app tem assinatura ad hoc, sem notarização: na primeira vez, clique nele com o botão direito no
Finder e escolha *Abrir*. Os menus do CosmiStream ficam na barra de menus no topo da tela. As atualizações baixam o
`.dmg` para a CPU do seu Mac. As configurações ficam em `~/Library/Application Support/CosmiStream`.

### BSD e GNU/Hurd (experimental)

`CosmiStream-<version>-unix-portable.tar.gz` roda com o Java 17+ e o mpv do sistema:

| Sistema | Instalar os requisitos |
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

A pasta descompactada se atualiza sozinha (mantenha-a gravável pelo seu usuário; uma instalação para todo o sistema com `PREFIX=/usr/local`
é atualizada executando como root o `install.sh` do novo tarball; o app então leva até o lançamento).

Esses são desktops X11, então o mpv reproduz dentro da janela do CosmiStream, como no GNU/Linux. O streaming de torrents no FreeBSD
usa o build próprio do libtorrent do CosmiStream (`.github/workflows/natives.yml`); o libtorrent4j upstream não tem build para
ele, nem para OpenBSD, NetBSD ou DragonFly BSD, onde tudo funciona, exceto as fontes de torrent.

O **GNU/Hurd** ainda não tem port do OpenJDK (o último foi um OpenJDK 7 experimental para o Hurd de 32 bits), então o app de desktop
não roda nele. Em vez disso, `./bin/cosmistream` abre o **app web do CosmiStream** (o app de TV, que também funciona em
navegadores de desktop) no Firefox (`apt install firefox-esr`). Ele navega pelos catálogos e reproduz por conta própria os streams diretos e
de extensões; para torrents e plugins do CloudStream / Kodi, execute o CosmiStream em outro computador, ative
**Configurações → Streaming → App de TV** nele e informe o endereço e o PIN em **Configurações → CosmiStream
na sua rede** do app web. Qualquer sistema pode abrir o app web com `./bin/cosmistream --web`. O build do libtorrent para o Hurd
(`natives.yml`, com `packaging/natives/hurd-libtorrent-routes.patch`) está pronto para quando o Java chegar.

### CosmiStream Libre (FSDG)

O CosmiStream é software livre (GPL-3.0-or-later) em todas as plataformas. O **CosmiStream Libre** segue, além disso, as
[Free System Distribution Guidelines](https://www.gnu.org/distros/free-system-distribution-guidelines.html) do GNU, para
distribuições endossadas pela FSF no **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) e no **GNU/Hurd**: ele
nunca oferece, recomenda ou instala software não livre. Em comparação com o build normal, ele deixa de fora:

- repositórios de plugins do CloudStream e repositórios / zips de extensões do Kodi (código de terceiros com licença desconhecida
  ou não livre),
- o UMedia (não é software livre) e a predefinição NVIDIA RTX VSR (exige o driver não livre da NVIDIA); o hook do VapourSynth
  continua,
- Chrome, Edge e Vivaldi para a verificação do Cloudflare (apenas Chromium / ungoogled-chromium),
- o atualizador automático e o download do binário do yt-dlp: sua distribuição compila e atualiza tudo a partir do código-fonte.

Serviços de rede (extensões do Stremio, Trakt e outros rastreadores, Jellyfin, OpenSubtitles) não são software rodando no
seu computador e continuam disponíveis. O streaming de torrents usa o libtorrent4j (MIT) com o libtorrent (BSD-3), ambos livres.

O **GNU Guix** compila tudo a partir do código-fonte, incluindo libtorrent e libtorrent4j, com o [`guix.scm`](guix.scm):

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

No GNU/Hurd, onde o Guix não tem OpenJDK, `cosmistream-libre-web` (também no `guix.scm`) instala o app web com um
inicializador `cosmistream-web` para o GNU IceCat ou o Firefox.

Em outras distribuições livres, use `CosmiStream-Libre-<version>-portable.tar.gz` como o tarball portátil acima
(Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Qualquer build inicia como Libre com `-Dcosmistream.libre=true` ou
`COSMISTREAM_LIBRE=1`. No Guix, as extensões rodam na sandbox do bubblewrap com acesso somente leitura a `/gnu/store`.

### Smart TVs: Samsung Tizen e LG webOS (experimental)

`tv-app/` é um app web separado para TVs que não rodam apps Android, com as mesmas seções do app para Android TV na
barra superior: **Início**, **Pesquisar**, **Documentários**, **Desenhos animados**, **Teatro**, **TV ao vivo** (canais gratuitos por país,
do iptv-org), **Biblioteca** (Continuar assistindo mais os títulos salvos com *Adicionar à Biblioteca*) e **Configurações** (páginas de
Interface, Temas, Reprodução, Streaming, Extensões e Sobre). Os perfis usam as mesmas fotos integradas dos outros
apps. Sozinho, ele navega por catálogos, extensões do Stremio, streams diretos / debrid e TV ao vivo. Para reproduzir também torrents,
fontes do CloudStream e do Kodi, **Teatro** e os sites gratuitos de documentários e desenhos animados, pareie-o com o CosmiStream em um
computador na mesma rede, do jeito que os apps de TV do Stremio usam um servidor de streaming:

1. No computador, ative **Configurações → Streaming → App de TV (Samsung / LG)**. Ele mostra o endereço a ser informado
   (por exemplo `192.168.1.20:11475`) e um PIN de pareamento de 6 dígitos, cada um com um botão *Copiar*.
2. Na TV, abra **Configurações → Streaming** e informe esse endereço e o PIN.

A TV guarda os dois e se reconecta ao iniciar. O computador então:

- reproduz a fonte de torrent ou de plugin e a transmite para a TV; enquanto um torrent inicia, o reprodutor mostra seu
  progresso (*Obtendo informações do torrent de 12 peers...*);
- quando o áudio do arquivo exige (um formato que a TV não decodifica, como DTS ou TrueHD, ou o seu idioma de áudio
  não é a primeira faixa), reproduz outra faixa ou a converte com o FFmpeg (o surround continua 5.1) e repassa o vídeo
  sem alterações; isso vale para torrents e links diretos de vídeo, enquanto transmissões com playlist (HLS / DASH)
  são repassadas como estão;
- encontra as produções de Teatro e os sites gratuitos de documentários (ihavenotv) e desenhos animados (SuperCartoons), que o navegador da TV
  não consegue ler sozinho, e entrega à TV um stream que ela consegue reproduzir;
- retransmite canais ao vivo que bloqueiam navegadores, quando o app roda em um navegador sem HLS integrado (testes em um PC).

**Imagem e HDR:** os vídeos são reproduzidos no reprodutor da própria TV, então o processador de imagem dela (os processadores Neural Quantum / Crystal
da Samsung, a série α da LG) cuida do upscaling, do movimento, da taxa de quadros e do HDR, e HDR10 / HLG / Dolby Vision aparecem em HDR.
Um stream HLS com versões HDR e SDR reproduz a HDR em uma TV HDR e a SDR nos demais casos. As fontes exibem selos
HDR / HDR10+ / DV. As TVs Samsung não exibem Dolby Vision, então nelas há o recurso ao HDR10: arquivos Dolby Vision
com base HDR10 (perfis 7 / 8, "DV HDR10") são reproduzidos como HDR10 e rotulados assim, streams HLS usam sua variante HDR10,
e escolher uma fonte somente Dolby Vision (perfil 5, que não tem imagem HDR10 dentro e seria reproduzida com
cores roxas / verdes) reproduz em vez disso a melhor cópia HDR10 do título; essas fontes são listadas por último.
**Configurações → Imagem** mostra o que a TV informa.

**Instalação e atualização:**

- **Samsung:** no [TizenBrew](https://github.com/reisxd/TizenBrew), adicione o módulo npm **`cosmistream-tv`**. Ele
  se atualiza sozinho: o TizenBrew carrega o lançamento mais recente toda vez que você inicia o CosmiStream.
- **LG (com root, Homebrew Channel):** em *Settings → Extra repositories*, adicione
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json` e depois instale o
  CosmiStream pela lista de apps. Os novos lançamentos aparecem lá como atualizações.
- Arquivos `.wgt` / `.ipk` **instalados manualmente (sideload)** (Tizen CLI, modo de desenvolvedor do webOS) não se atualizam sozinhos; o app mostra
  um aviso quando sai uma nova versão.

Veja [`tv-app/README.md`](tv-app/README.md) para as instruções passo a passo.

### Atualizações

O app de desktop procura atualizações no CodeFloe ao iniciar (Configurações → Sobre) e as instala com **Instalar e
reiniciar**:

| Build | Como é atualizado |
| --- | --- |
| AppImage | substituído no lugar |
| Flatpak | baixa e instala o novo pacote |
| Windows `.msi` | executa o novo instalador depois que o CosmiStream fecha e então o inicia de novo |
| Windows `.zip` | substitui a pasta descompactada depois que o CosmiStream fecha e então o inicia de novo |
| macOS `.dmg` | substitui o `CosmiStream.app` depois que ele fecha e então o abre de novo |
| Tarball portátil (BSD, GNU/Hurd, GNU/Linux) | substitui a pasta descompactada depois que o CosmiStream fecha |
| Edição Libre, pacotes de distribuições, Guix | sem atualizador automático: atualize pelo seu gerenciador de pacotes |

Cópias para Windows e macOS **anteriores à 0.6.5** ainda não conseguem se atualizar sozinhas: instale a 0.6.5 manualmente uma vez. Uma atualização
só é instalada depois que a assinatura Ed25519 do seu arquivo `SHA256SUMS` e o SHA-256 do download são verificados.
As atualizações para Android (celular e CosmiStream TV) vêm do repositório F-Droid, do Obtainium ou do atualizador do app,
que escolhe o APK do app e do processador em que ele roda; as atualizações das TVs Samsung / LG estão descritas
[acima](#smart-tvs-samsung-tizen-e-lg-webos-experimental).

## Primeiros passos

1. **Escolha ou crie um perfil.** Cada perfil tem sua própria biblioteca, histórico de assistidos, pontos de retomada e configurações.
2. **Adicione fontes** em **Extensões**: instale extensões de streams em **Configurações → Loja**, cole a URL do manifesto de uma
   extensão com **Adicionar extensão** ou conecte um servidor Jellyfin. O CosmiStream não traz nenhuma fonte de streams própria.
3. **Navegue** pelo Início e por Descobrir, abra um título, escolha um stream e reproduza.
4. Se quiser, abra **Configurações → Rastreadores** para entrar no **Trakt** ou conectar rastreadores FOSS auto-hospedados
   (MediaTracker, Ryot, Yamtrack, Watcharr, webhooks), Letterboxd, Simkl ou MDBList.

## Guia do desktop

### Início, Descobrir, Biblioteca e Calendário

- **Início:** um carrossel de destaque, *Continuar assistindo*, *A seguir* do Trakt, fileiras do Jellyfin (*Continuar assistindo*,
  *A seguir*, *Novidades em …*), seus *Arquivos locais*, **fileiras de catálogo das extensões do Stremio instaladas** e
  catálogos em alta. *Parar de assistir* (× ao passar o mouse ou clique com o botão direito) remove um título de Continuar assistindo / A seguir.
  Mude para a **interface de TV (10 pés)** pela barra superior, por Configurações → Interface ou com **Ctrl+Shift+T** para um layout
  de cinema dedicado no estilo Netflix/Prime, com uma barra lateral de ícones expansível à esquerda, fileira numerada Top 10 de hoje e pré-visualização
  ao vivo do destaque ao passar o mouse / focar.
- **Descobrir:** filtre por Tudo / Filmes / Séries e gênero, ordene por Recentes / Título / Nota / Ano e oculte
  os títulos assistidos. Os resultados de pesquisa do Jellyfin também aparecem aqui.
- **Biblioteca:** seus títulos salvos **e** todo o seu histórico de exibição do Trakt, de rastreadores alternativos e da reprodução
  local (mantido separado da sua lista para assistir, para que a sincronização bidirecional da lista nunca despeje o histórico nela).
  Inclui uma lista suspensa **Tipo** (Tudo, Filmes, Séries, Baixado) e um filtro de status:
  - **Tudo:** títulos salvos na Biblioteca mais todo o histórico de exibição sincronizado,
  - **Histórico:** todos os filmes e séries assistidos do Trakt, dos rastreadores conectados e do histórico local, ordenados do
    assistido mais recentemente para o mais antigo,
  - **Assistido:** marcados como assistidos, ou séries com todos os episódios assistidos,
  - **Não assistido:** títulos não assistidos na sua Biblioteca salva,
  - **Lançamentos:** séries com um episódio não assistido dos últimos 30 dias e filmes não assistidos deste ano ou do
    ano passado.
- **Calendário:** uma grade mensal com os pôsteres dos lançamentos nas datas de exibição e os episódios do dia selecionado à direita.
  Ele acompanha as séries da sua Biblioteca, seus títulos em Continuar assistindo e todas as séries de que você assistiu a algum
  episódio (por exemplo, pelo histórico do Trakt).

### Franquias

**Franquias** na barra lateral mostra um card por franquia (seu logotipo e arte, com a contagem de séries e filmes).
A página de uma franquia tem seu resumo, um link para sua wiki de fãs (Memory Alpha, Wookieepedia, …) e fileiras de
**Séries**, **Filmes**, **Documentários**, **Produções de fãs** e **Featurettes**, cada uma com *Ver tudo*; Voltar
a partir de um título retorna à página da franquia ou à grade de onde você veio. Os títulos vêm do Wikidata mais listas verificadas
à mão (filmes de fãs, documentários, os filmes do MonsterVerse que o Wikidata cataloga sob suas séries, a minissérie e os webisódios
de Battlestar Galactica). Produções sem página no IMDb ganham fileiras próprias e são reproduzidas de onde
seus criadores as publicam: **Axanar** (Internet Archive), o **Roddenberry Archive** e *Inside the Roddenberry
Archive* (YouTube).

### Páginas de títulos e streams

A página de um título mostra o logotipo, ano, duração, classificação indicativa, nota do IMDb, gêneros, sinopse e elenco, além de temporadas e
episódios no caso de séries (com selos de assistido e de progresso). O painel de streams lista o que suas extensões, torrents e o
Jellyfin retornam para o título ou episódio; pressione **D** em um stream focado (ou o botão de download) para baixá-lo.
Os streams de um título ficam guardados por meia hora, também em disco, e os resultados de plugins do CloudStream por 15 minutos, então
reabrir um título (ou voltar do reprodutor) os mostra na hora, em vez de consultar todas as fontes de novo.
Entradas de extensões que são listas de títulos (como *Books* ou *Comics* do Based On) abrem como uma grade de pôsteres desses
títulos, cada um abrindo sua própria página.
Se você enviou ZIPs de extensões ou repositórios do Kodi, eles aparecem no topo do painel Fontes, em
**Extensões do Kodi**, e abrem dentro do próprio CosmiStream (navegue por repositórios, instale plugins e dependências Python,
percorra pastas e reproduza streams resolvidos diretamente no reprodutor mpv integrado do CosmiStream).
**Marcar como assistido**, o menu ⋯ e o clique com o botão direito oferecem assistido / não assistido, biblioteca e ajustes de metadados por título.

Abaixo dos trailers, **Featurettes** reúne em uma fileira os bastidores, as cenas excluídas e os erros de gravação do título:
os do TMDB, uma pesquisa no YouTube, os arquivos de extras que suas extensões de streams retornam e,
com a pesquisa em índices de torrents ativada, os lançamentos de extras desses índices (primeiros na fileira, sobre o fundo do título). A
correspondência é rigorosa: o nome do título precisa aparecer por si só no nome do vídeo ("Star Trek: The Next Generation"
não é "Star Trek"), os extras de um filme precisam citar o ano, e loops musicais, anúncios, listas de curiosidades, clickbait, quadrinhos
e lançamentos com menos de 10 MB ficam de fora. As fontes de sites de vídeo seguem o mesmo cuidado: quando outros filmes têm o mesmo título
(*Macbeth*, *Dune*), um upload precisa citar o ano para contar.

### O reprodutor

O mpv é embutido na janela do CosmiStream no X11/XWayland ou roda como uma janela nativa do Wayland (com escala
fracionária, VRR e HDR no Wayland) — nos dois modos, o CosmiStream controla a reprodução via JSON IPC. Os controles flutuantes
mostram o título no topo e, na barra inferior, a barra de busca, os controles de transporte, velocidade, volume, **Stream** (detalhes do stream
e peers do torrent), **Assistir juntos**, **Canais** (TV ao vivo), faixas de legenda / áudio, captura de tela e
tela cheia. Os controles se escondem após três segundos sem movimento do mouse e voltam quando você move o mouse.
Por padrão, eles são cards sólidos. **Configurações → Reprodutor → Estilo dos controles → Translúcido** os deixa transparentes: no
Windows e no macOS, cada card é desenhado translúcido; no GNU/Linux e nos BSDs (X11 e Wayland), eles são vidro fosco
como o painel do KDE Plasma, com a janela inteira dos controles um pouco transparente e o que está atrás dos cards desfocado pelo
KWin (outros compositores sem o desfoque). Uma janela transparente por pixel, como no Windows, não é exibida sobre o
vídeo pelo KWin, e é por isso que o Linux faz isso de outro jeito.

| Tecla | Ação | Tecla | Ação |
| --- | --- | --- | --- |
| Space / K | Reproduzir / pausar | F | Tela cheia |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Volume | M | Silenciar |
| C / A | Alternar legendas / áudio | Z / X | Atraso da legenda −/+ 0,1 s |
| [ / ] | Mais lento / mais rápido | S | Captura de tela |
| I | Pular abertura | T | Painel de faixas |
| PgUp / PgDn | Próximo / anterior capítulo (TV ao vivo: canal) | N / P | Próximo / anterior canal |
| G | Guia de canais (TV ao vivo) | L | Ir para o ao vivo (timeshift) |
| Esc, Backspace, Alt+← | Voltar | | |

- **Faixas:** legendas (incluindo Desligado), faixas de áudio e vídeo com idioma, codec, canais e resolução;
  atraso de legenda e de áudio; velocidade.
- **Legendas online:** do OpenSubtitles v3 e das extensões de legendas instaladas, nos seus idiomas preferidos
  (Configurações → Legendas), carregadas automaticamente quando o stream não tem nenhuma no seu idioma. A pesquisa recebe
  o arquivo em reprodução (o nome e o tamanho do arquivo de um torrent, ou o nome do arquivo na URL de um stream), e as legendas feitas para
  aquele lançamento (sua origem, resolução, codec e grupo) vêm primeiro; um arquivo baixado também é identificado pelo seu hash.
  A faixa de legenda do próprio arquivo em um idioma preferido é escolhida automaticamente.
- **Legendas acima dos controles:** enquanto os controles do reprodutor cobrem a parte de baixo da imagem, as legendas sobem
  acima deles e voltam a descer quando os controles se escondem (desktop e Android com mpv ou ExoPlayer, e o app de TV).
- O **atraso da legenda** (Z / X) é lembrado para cada título e arquivo e aplicado de novo na próxima reprodução.
- **Pular abertura / recapitulação / créditos:** marcações de tempo da comunidade do IntroDB, AniSkip (anime) e TheIntroDB, com
  recurso aos capítulos embutidos; cada tipo de segmento pode perguntar, pular automaticamente ou ficar desligado (Configurações → Reprodutor).
- **A seguir:** um card com contagem regressiva para o próximo episódio, com *Reproduzir agora* / *Cancelar*.
- **Torrents:** sobreposição animada de buffering no estilo do Stremio (anéis pulsantes concêntricos, arco de progresso orbital,
  título pulsante e peers / seeds / velocidade / % ao vivo) mais a saúde dos peers ao vivo no reprodutor (sinal, peers / seeds,
  swarm, velocidade ↓ / ↑, progresso, disponibilidade).
- **HDR e upscaling por GPU:** passthrough nativo de HDR10 / HLG / Dolby Vision, recurso ao HDR10 ou tone mapping para SDR
  (Configurações → Reprodutor → Política de negociação de HDR), além de **shaders GLSL de upscaling** com um clique (NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX) e um hook
  opcional **VapourSynth / NVIDIA RTX VSR personalizado (`.vpy`)** no GNU/Linux.
- **Ajuste de streaming e torrents:** Configurações → Streaming define o orçamento de cache de leitura antecipada em disco e do mpv, o perfil
  de peers do libtorrent (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), o mapeamento de portas do roteador e o perfil de decodificação /
  transcodificação, e mostra o status Online/Offline dos servidores de streaming do Stremio.
- **Qual reprodutor:** Configurações → Reprodutor → *Reprodutor de vídeo* escolhe **Integrado (mpv)** (padrão, com VLC como alternativa),
  **Integrado (VLC)** ou um **Reprodutor externo** (mpv, [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna ou um comando personalizado com `{url}` e
  `{title}`). Os reprodutores integrados mantêm os controles, o scrobbling do Trakt, a retomada e o A seguir; os reprodutores externos só
  recebem o stream (o mpv também recebe o título, a posição de retomada, as legendas, a aparência e os idiomas das suas legendas e os
  cabeçalhos de autenticação; o VLC, os idiomas das suas legendas). No Flatpak, o
  reprodutor externo roda no host.

### TV ao vivo e IPTV

**TV ao vivo** lista canais gratuitos por **Países** e **Categorias** (listas do iptv-org), seus **Favoritos**,
**Pluto TV** e **Minha playlist** para as URLs das suas próprias playlists M3U / M3U8, **arquivos locais `.m3u` / `.m3u8`
enviados** (*Enviar M3U*) e EPG XMLTV (simples ou em gzip, processado em streaming durante a leitura, então guias grandes de vários dias com
centenas de MB funcionam). *Adicionar URL de stream* reproduz qualquer stream ao vivo. Canais com bloqueio geográfico e de meio período
podem ser ocultados. No reprodutor, os streams ao vivo suportam timeshift (*GO LIVE* / **L**), troca de canais (**N / P**,
**PgUp / PgDn**) e o guia de canais (**G**). O CosmiStream não inclui listas de canais nem credenciais de provedores.

- **Xtream Codes:** entre com o servidor, o nome de usuário e a senha do seu provedor. Os canais ao vivo e o
  guia de programação do próprio provedor são carregados pela API dele.
- **Portais Stalker / Ministra** (middleware de set-top boxes MAG): entre com o endereço do portal e o endereço MAC
  que seu provedor registrou. Os canais vêm com seus gêneros, ids de guia e logotipos.
- **Catch-up:** quando o provedor mantém um arquivo, a programação de um canal lista os programas que já foram ao ar
  com **Assistir**, e o que está passando agora com **Desde o início**. Isso funciona para playlists M3U com os atributos `catchup` /
  `catchup-source` / `catchup-days` (modos default, append, shift e Flussonic) e para canais Xtream Codes
  que o provedor arquiva.
- **Gravação** (desktop e celulares / tablets Android):
  - **Gravar** no reprodutor ao vivo do desktop e na programação de cada canal (**Gravar…** nos celulares) oferece: o
    programa que está passando agora (até terminar), o próximo, 30 minutos, 1 ou 2 horas, até você parar (no máximo 6 horas)
    ou **Agendar…** um horário de início e uma duração à sua escolha. As gravações agendadas começam e terminam sozinhas enquanto o
    app está rodando.
  - **Salvar** baixa um programa de catch-up do arquivo.
  - **Gravações** (no cabeçalho de TV ao vivo no desktop, um bloco entre as fontes nos celulares) lista as em andamento, as
    agendadas e as salvas, também de sessões anteriores, com Parar, Reproduzir e (no desktop) Excluir. Enquanto algo
    está sendo gravado, o botão do desktop mostra uma contagem vermelha **● REC**.
  - Streams simples são copiados como chegam; o HLS é acompanhado na melhor qualidade, com AES-128 descriptografado.
  - Os arquivos vão para `Videos/CosmiStream/Recordings` no desktop e `Movies/CosmiStream` no Android 10+.
  - O app para Android TV não tem gravação: nos testes em um aparelho da classe H618, ela fazia a rolagem travar. A TV mantém
    a exibição de catch-up.

### YouTube

Uma página do YouTube no estilo do LibreTube, sem conta Google: **Inscrições** (o feed RSS público de cada canal, armazenado
localmente), **Populares**, **Assistir mais tarde**, **Histórico** e **Canais**, onde você pode importar inscrições do
NewPipe, do LibreTube ou do Google Takeout. Os vídeos são reproduzidos no reprodutor integrado via yt-dlp, com pulo de segmentos
do SponsorBlock, contagens do Return YouTube Dislike e uma qualidade preferida (Configurações → YouTube).

### Assistir juntos

Assista a filmes, séries e TV ao vivo em sincronia com amigos no GNU/Linux, Android e Android TV pelo
protocolo **Syncplay**. Defina um servidor (o público `syncplay.pl:8999` ou o seu próprio), um nome de sala (*Aleatório* cria um,
*Copiar* o compartilha), um nome de exibição e uma senha opcional na página **Assistir juntos**, ou entre pelo
botão *Assistir juntos* do reprodutor. *Entrar automaticamente ao reproduzir* conecta à sala sempre que você inicia um vídeo.
A conexão passa para TLS quando o servidor oferece suporte (o `syncplay.pl` oferece), e **Ocultar o que estou
assistindo** envia um título genérico em vez do real. Só o nome do arquivo é compartilhado, nunca uma URL ou um caminho completos.

### Downloads e arquivos locais

- **Downloads:** streams HTTP(S) diretos e torrents das páginas de títulos, e filmes / episódios do Jellyfin. A
  página Downloads mostra progresso, tamanho, velocidade, tempo restante e peers, com Pausar / Continuar, Cancelar, Excluir arquivo, Abrir pasta,
  Reproduzir e *Reproduzir enquanto baixa* para torrents. Os downloads HTTP rodam dois de cada vez, continuam após reiniciar e
  verificam antes se há espaço livre. *Semear após o download* (Configurações → Downloads, desligado por padrão) semeia os torrents
  concluídos até o CosmiStream ser fechado. Os arquivos vão para `$XDG_VIDEOS_DIR/CosmiStream` (ou `~/Videos/CosmiStream`).
- **Arquivos locais:** reproduza MKV / MP4 / WebM / AVI / MOV / TS / FLAC e outros via *Abrir arquivo…* (**Ctrl+O**), arrastar e soltar (uma
  pasta é reproduzida como playlist), colando um caminho ou uma URL `file://` em *Pesquisar ou colar link*, ou
  `cosmistream /path/movie.mkv`. Legendas ao lado do vídeo com o mesmo nome base são carregadas automaticamente. A fileira
  *Arquivos locais* do Início guarda os 12 arquivos mais recentes com suas posições de retomada.

### Extensões, Loja e Fontes web

- **Extensões** lista as extensões do Stremio instaladas, as extensões ZIP do Kodi enviadas (ativar / desativar / **Instalar no Kodi**
  em `~/.kodi/addons/` / remover) e as integrações embutidas. **Adicionar extensão** instala qualquer extensão compatível com o Stremio
  a partir da URL do manifesto, e **Enviar ZIP do Kodi** importa arquivos `.zip` locais de extensões ou repositórios do Kodi.
  O CosmiStream também suporta links nativos `stremio://` (com registro como manipulador padrão em um clique em
  Configurações → Fontes e extensões no GNU/Linux), para que os botões *Install* dos sites de extensões abram direto no CosmiStream.
  Os catálogos navegáveis das extensões do Stremio ativadas aparecem automaticamente como fileiras no Início.
- **Configurações → Loja** navega pelas extensões da comunidade de [stremio-addons.net](https://stremio-addons.net/),
  pela coleção oficial do Stremio, pelo **repositório oficial Omega do Kodi** e por quaisquer **ZIPs de repositórios do Kodi enviados**:
  pesquisa, um filtro de tipo (Tudo, Kodi, Streams, Catálogos, Legendas, Filmes, Séries, TV, Anime), visualização em grade ou lista,
  **Enviar ZIP do Kodi**, **Instalar / Desinstalar**, **Configurar** (Stremio) e **Abrir no Kodi.tv / Baixar ZIP**
  (Kodi). O catálogo fica em cache por 12 horas (*Atualizar* o recarrega).
- **Fontes web** (Extensões → Fontes web) é uma lista configurável de sites com mídia gratuita: entradas
  integradas para [IHavenoTV](https://ihavenotv.com/) (documentários), [Famelack](https://famelack.com/) (TV ao vivo,
  rádio, webcams), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) e
  [supercartoons.net](https://supercartoons.net/), além das suas próprias fontes HTTPS (*Adicionar fonte web*).
- A pesquisa opcional em índices públicos de torrents (Bitsearch, BT4G; Configurações → Streaming, desktop) fica isolada atrás do seu próprio
  provedor; falhas ali nunca afetam o restante da reprodução. Os resultados aparecem como fontes próprias no seletor de fontes.

### Jellyfin, Emby e Silo

A mesma integração funciona com servidores **Jellyfin**, **Emby** e **Silo** (eles compartilham a API do Jellyfin; o tipo de
servidor é detectado por `/System/Info/Public`, e o caminho base `/emby` do Emby é tratado). Entre em **Configurações →
Integrações → Servidor Jellyfin / Emby / Silo** no desktop ou em **Configurações → Jellyfin / Emby / Silo** no Android (endereços
de LAN como `192.168.1.10:8096` funcionam; uma URL `/web/…` colada é aparada). O Início mostra as fileiras *Continuar assistindo*, *A seguir* e *Mais recente* do servidor; a Biblioteca lista as bibliotecas dele.
A reprodução usa a reprodução direta (os cabeçalhos de autenticação vão para o mpv via IPC, nunca pela linha de comando), recorre à
transcodificação HLS do servidor e oferece um menu de Qualidade (Original, 20 … 1 Mbps) que mantém a posição e as faixas escolhidas, além de
legendas externas, retomada, envio de progresso e A seguir. Música é reproduzida como fila de áudio, fotos abrem em um
visualizador de tela cheia e livros são baixados e abertos no seu app padrão. Só o token de acesso é armazenado
(`jellyfin.properties`, modo 600); sua senha nunca é salva.

### Trakt e rastreadores

Todos os rastreadores de exibição ficam juntos em **Configurações → Rastreadores**, com uma visão geral unificada **Sincronizar tudo agora**. O
histórico sincronizado é mesclado direto na Biblioteca, e a reprodução faz scrobble para todos os rastreadores conectados:

- **Trakt:** Entrar abre o trakt.tv no seu navegador (PKCE, sem necessidade de segredo; fluxo por QR / código no Android TV);
  aprove o CosmiStream lá e volte. Cada parte pode ser ligada ou desligada: **Scrobbling** (reproduzir / pausar /
  parar em streams de extensões, downloads e Jellyfin), **Histórico de assistidos** (bidirecional, com todos os títulos assistidos
  visíveis na Biblioteca), **Lista e Biblioteca** (bidirecional) e **A seguir no Início**. Você também pode registrar seu próprio
  app da API do Trakt. O CosmiStream usa o Trakt, mas não é endossado nem certificado pelo Trakt.
- **Rastreadores FOSS e auto-hospedados:** **MediaTracker** (MIT — histórico completo, lista para assistir e envio de vistos), **Ryot**
  (GPL-3.0 — scrobbling via webhook sink do Jellyfin + importação opcional do histórico via GraphQL), **Yamtrack** (AGPL-3.0 — scrobbling via webhook
  do Jellyfin), **Watcharr** (MIT — autenticação JWT + importação de assistidos/planejados) e **Webhook de scrobble personalizado**
  (Jellyfin Webhook ou JSON do CosmiStream para Home Assistant, n8n ou qualquer receptor auto-hospedado).
- **Rastreadores na nuvem:** **Letterboxd** (sincronização do RSS público do diário pelo nome de usuário + importação de CSV para `watched.csv`,
  `diary.csv` e `watchlist.csv` no desktop), **Simkl** (OAuth por PIN / token, histórico de filmes, TV e anime,
  lista para assistir e scrobbling) e **MDBList** (chave de API pessoal, sincronização do histórico de assistidos e da lista para assistir).
- **Anime: AniList e MyAnimeList:** entre em **Configurações → Rastreadores → Anime**. O navegador
  volta para o CosmiStream, ou você cola o endereço que ele mostra. Quando você assiste a 80 % de um episódio ou
  filme de anime, o progresso dele na sua lista sobe (nunca desce), e o último episódio o marca como concluído. O CosmiStream
  encontra a entrada certa procurando o id do IMDb do título no mapeamento aberto [ARM](https://arm.haglund.dev).
  Títulos que não são anime não têm entrada lá, então nada é enviado para eles.

As credenciais são armazenadas de forma privada (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`, modo 600
no desktop; excluídas dos backups do Android).

### Referência das configurações

As Configurações têm um cabeçalho de perfil, uma caixa **Pesquisar configurações** (Enter abre o primeiro resultado) e estas seções:

| Grupo | Seção | O que contém |
| --- | --- | --- |
| Preferências | **Interface** | Idioma do app (detectado automaticamente a partir do dispositivo entre 14 idiomas), Modo da interface (Desktop / TV 10 pés), zoom da interface, tamanho do texto, layout de navegação (barra lateral / barra superior), barra de título do CosmiStream (GNU/Linux, BSD, GNU/Hurd; após reiniciar), privacidade |
| | **Reprodutor** | Escolha do reprodutor de vídeo e da janela (embutido no X11/XWayland, Wayland nativo HDR/VRR ou janela separada), opções de reprodução (som surround, decodificação por hardware, pausar ao minimizar), opções do app de desktop, pular segmentos (abertura/recapitulação/créditos), contagem regressiva do A seguir, política de HDR, estilo dos controles, shaders GLSL de upscaling e VapourSynth (`.vpy`) |
| | **Streaming** | Tamanho do cache, perfil de peers do libtorrent (Default / Soft / Fast / Ultra Fast / Custom), mapeamento de portas do roteador, perfil de transcodificação e uma verificação de status dos servidores de streaming do Stremio |
| | **Legendas** | Idiomas preferidos, carregamento automático, fontes de legendas |
| | **Metadados** | Fontes (Cinemeta; TMDB com uma chave), idioma (o padrão é a localidade do dispositivo), chaves de API |
| | **Sincronização e notas** | Fontes de notas (MDBList, notas de episódios), atalho para Rastreadores |
| Integrações | **Fontes e extensões** | Visão geral dos provedores conectados, registro do manipulador padrão `stremio://`, gerenciador de extensões |
| | **Jellyfin** · **Rastreadores** · **YouTube** | Login e opções para Jellyfin, Trakt + rastreadores FOSS/na nuvem e YouTube |
| Este dispositivo | **Downloads** | Pasta de download, semeadura, histórico de arquivos locais |
| | **Sobre** | Versão, verificação de atualizações, backup automático, exportar / restaurar, código-fonte e feedback |
| Conta | **Gerenciar perfis** | Blocos de perfis (trocar / editar), adicionar perfil, nome e foto, seletor de perfis |
| CosmiStream | **Temas** | 10 temas integrados, temas personalizados, importação / exportação JSON |
| | **Loja** | Catálogo de extensões da comunidade |

**Zoom da interface e tamanho do texto.** O Java no X11 só consegue escalar janelas inteiras por números inteiros, então o CosmiStream faz
a própria escala. **Zoom da interface** (80–200 %) escala textos, ícones e espaçamentos; **Automático** segue a escala do seu desktop (por
exemplo, o KDE Plasma em 150 % resulta em 135 %) ou a resolução da tela. **Tamanho do texto** (100–175 %) aumenta o texto
sobre o zoom. Ambos se aplicam após reiniciar.

**Perfis e fotos.** Cada perfil pode usar uma foto integrada, uma foto sua (recorte quadrado) ou sua inicial sobre
uma cor. Os perfis existem apenas neste dispositivo.

**Temas.** Event Horizon (padrão), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian e Cosmic Light, além dos seus próprios temas (crie, importe ou exporte paletas JSON).

**Metadados.** Títulos, sinopses e artes vêm do Cinemeta (com pôsteres e fundos do metahub). Com uma chave do TMDB,
o TMDB adiciona o elenco completo com fotos, trailers e biografias no seu idioma de metadados; o MDBList (com uma chave) e o
Rotten Tomatoes adicionam notas do IMDb / RT / Metacritic.

**Backup e restauração e seletor de arquivos.** Configurações → Sobre exporta perfis, biblioteca, status de assistido, temas, extensões
e configurações para um arquivo JSON portátil, restaura backups feitos no desktop ou no Android e mantém até cinco snapshots
locais automáticos (diários, semanais ou a cada inicialização). Desde a 0.3.7, os backups também contêm seus **repositórios
e plugins do CloudStream** e as **extensões do Kodi** (ZIPs de até 16 MB são embutidos; os maiores, instalados por repositório, são baixados de novo).
Como as extensões executam código, a restauração lista cada plugin e extensão com seu host de download e só instala os
que você mantiver marcados; configurações que executam comandos ou scripts (comando de reprodutor personalizado, script do VapourSynth) nunca são
restauradas. Os backups contêm as URLs das suas extensões (que muitas vezes incluem chaves de debrid) e logins de IPTV, então mantenha-os privados. Os diálogos de abrir / salvar / enviar arquivos do desktop são os do próprio sistema (o portal XDG no Linux, BSD e no Flatpak; os nativos no Windows e macOS); no modo TV, ou sem portal, usa-se o seletor do CosmiStream que acompanha o tema (barra lateral de Locais, pesquisa com
filtro ao vivo e arrastar e soltar); no Android, o CosmiStream usa o seletor de arquivos do sistema quando disponível e
recorre automaticamente ao seu próprio seletor de arquivos integrado (com Locais, armazenamento USB/SD e acesso ao MediaStore) em
aparelhos Android TV e dispositivos mínimos que não têm um seletor local.

## Android e Android TV

Requer **Android 8.0 (API 26) ou mais recente** (usa libmpv embutido com recurso automático ao libVLC).
Configurações → Reprodução → *Motor do player* também pode entregar todo
vídeo ao [Just Player](https://github.com/moneytoo/Player), uma boa escolha para Dolby Vision em dispositivos compatíveis
(arquivos Profile 7 são reproduzidos como Profile 8.1 sem a camada de aprimoramento; os resultados dependem do hardware do dispositivo).
O CosmiStream passa o título, a posição inicial e o stream (por um relay local quando precisa de cabeçalhos de requisição) e
lê de volta a posição de parada, então a retomada, as marcações de assistido e o Continuar assistindo continuam funcionando. Ele também aparece na
folha *Compartilhar e transmitir* do reprodutor como *Abrir no Just Player*.

**Dolby Vision e HDR10+, no app.** Streams DV / HDR10+ são reproduzidos no reprodutor próprio do CosmiStream (mesmos controles, faixas,
retomada, pular abertura e A seguir). No desktop, o motor é o mpv com libplacebo (`gpu-next`): ele aplica o RPU do Dolby
Vision (remodelagem IPT do perfil 5, perfil 7 com sua camada de aprimoramento completa, perfil 8) e os metadados HDR10+, com
tone mapping dinâmico quadro a quadro. O Dolby Vision é reconhecido pelo nome do stream e pelo próprio arquivo (o mpv informa
o perfil DoVi, mostrado no painel Stream do reprodutor). Configurações → Reprodutor → *Modo Dolby Vision e HDR10+* o desativa.
O Flatpak inclui o mpv 0.42 com FFmpeg 9.1 e libplacebo; o AppImage usa o mpv do sistema (0.36+ é necessário para
Dolby Vision). No Android, um motor ExoPlayer (Media3) dentro do app usa o decodificador Dolby Vision por hardware do dispositivo, ou
o Just Player pode ser usado como app externo.

O app Android cobre o mesmo terreno: Início (incluindo **fileiras de catálogo das extensões instaladas**), Descobrir, Biblioteca
(com filtros `All | History | Watchlist` mostrando todo o histórico de exibição do Trakt e dos rastreadores), Calendário, páginas de títulos com
streams, o reprodutor mpv/libVLC (faixas, legendas online, pular abertura / recapitulação / créditos, contagem regressiva do A seguir,
SponsorBlock, política de HDR, **todos os 18 shaders GLSL de upscaling** — NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS,
Anime4K, FSRCNNX — e buffering animado de torrents no estilo do Stremio), extensões compatíveis com o Stremio (com tratamento nativo
de links `stremio://`), **repositórios do CloudStream e plugins `.cs3`** (rodando nativamente via DexClassLoader
com resolução do Cloudflare por WebView e bypass de SNI), **Loja da comunidade e do Kodi** mais **Enviar ZIP do Kodi**,
torrents (com status do servidor, tamanho do cache, perfis de torrent e opções de transcodificação em **Configurações → Streaming**),
Jellyfin, TV ao vivo (com **envio local de M3U/M3U8 e EPG XMLTV**) e Pluto TV, episódios oficiais do YouTube (via
NewPipeExtractor) e uma página do YouTube, **Configurações → Rastreadores** unificado (Trakt, MediaTracker, Ryot, Yamtrack,
Watcharr, webhook personalizado, Letterboxd, Simkl, MDBList), Assistir juntos, detecção automática do idioma do dispositivo entre
14 idiomas, um seletor de arquivos Android integrado como alternativa em dispositivos sem seletor local do sistema, perfis com
fotos integradas, backups e **Fontes** (Fontes web). As Configurações acompanham as do desktop, com pesquisa, cards agrupados e
divisão em dois painéis em tablets e TV. O Android TV usa uma **interface de TV de cinema** dedicada (barra lateral à esquerda com ícones e rótulos para
**Início**, **Descobrir**, **Documentários**, **Teatro**, **Desenhos animados**, **Franquias**, **TV ao vivo**, **Biblioteca** e **Configurações**,
anéis de foco de duplo contraste no estilo do Stremio,
destaque em tela cheia com pré-visualização ao vivo do foco, fileira Top 10 de hoje, cards 16:9 de Continuar assistindo com legendas limpas
de 2 linhas), publica um **canal do CosmiStream na tela inicial** e entradas de Continuar assistindo em **Reproduzir a seguir** ("Sıradakine geç")
diretamente no launcher do Android TV e se registra corretamente com distribuidores **UnifiedPush** (**Sunup**,
ntfy, NextPush) para notificações de lançamentos do seu
[notificador auto-hospedado](#notificador-auto-hospedado-novos-episódios-e-lançamentos). Nenhum serviço do Google é necessário.

### CosmiStream TV (o app para Android TV)

O **CosmiStream TV** é um APK separado do mesmo app, feito para aparelhos Android TV / Google TV e smart TVs
(`app.cosmistream.android.tv`, então ele é instalado ao lado do app de celular e mantém suas próprias configurações). Obtenha-o no
[Barış' F-Droid Repo](#instalação), no [Obtainium](#instalação) ou na página de lançamentos (`CosmiStream-TV-<version>-arm64.apk`
para aparelhos de 64 bits, `…-armv7.apk` para os mais antigos de 32 bits, `…-x86_64.apk` / `…-x86.apk` para aparelhos Intel). Seu atualizador
interno só instala o APK de TV para o processador do próprio aparelho. O que ele faz de diferente do app de celular:

- **Sempre o layout de TV de 10 pés**, em qualquer dispositivo, com a barra lateral para D-pad descrita acima.
- **Qualidade de imagem, do jeito da TV.** *Configurações → Pipeline de vídeo e HDR → Processamento de imagem da TV* (ligado por padrão) reproduz
  todo vídeo pelo decodificador de hardware da própria TV direto no seu plano de vídeo, para que o processador de imagem do aparelho
  trabalhe nele ao máximo: **Sony Cognitive Processor XR / X1** (XR upscaling, XR Contrast, XR Motion Clarity),
  LG α, Samsung, Philips, TCL e outros. Os shaders GLSL não são usados nesse caso. Se um arquivo não puder ser reproduzido assim, o
  reprodutor recorre sozinho ao mpv / libVLC. Os canais de TV ao vivo continuam no mpv (formatos IPTV, troca rápida de canais).
- **HDR nativo.** HDR10, HLG, Dolby Vision e HDR10+ colocam a TV no modo HDR com os próprios metadados do stream.
  Isso inclui vídeos HDR do YouTube (VP9.2 / AV1 de 10 bits), que só são escolhidos quando a tela informa HDR. Em uma
  tela SDR, ou com a *Política de negociação de HDR* em TONE_MAP / FORCE_SDR, o HDR passa por tone mapping no mpv. (O app de
  celular só faz isso com a política em PASSTHROUGH; em AUTO, ele mantém o mpv e seus shaders.)
- **Ajustar taxa de quadros** (ligado por padrão): a tela muda para a taxa de quadros do vídeo (23,976 / 24 / 25 / 50 /
  59,94 / 60 Hz), para que os filmes sejam reproduzidos sem o judder 3:2. Ela volta ao modo normal quando o reprodutor fecha.
- **Torrents mais rápidos:** o perfil de peers *Fast* por padrão, e o Wi-Fi mantido no modo de alto desempenho / baixa latência
  enquanto um torrent é transmitido (os aparelhos de TV economizam energia no Wi-Fi de forma agressiva). Uma conexão cabeada e, se o seu roteador
  permitir, *Configurações → Streaming → Abrir portas do roteador* são o que mais ajuda.
- **Integração própria com o launcher:** os canais da tela inicial, o Reproduzir a seguir e os blocos de canais ao vivo sempre abrem
  o CosmiStream TV, mesmo com o app de celular instalado no mesmo dispositivo.
- **Seletor de arquivos amigável ao controle remoto:** abrir arquivos M3U / XMLTV, ZIPs de extensões, backups e fotos sempre usa o
  seletor para D-pad do CosmiStream (pendrives USB, Download, Movies…) em vez do seletor do sistema pensado para toque.
- **Leve em aparelhos fracos:** um Início leanback cujas fileiras só montam os cards que estão na tela, artes de 16 bits, sem animações de
  banner nem trocas temporizadas de fundo, buffers de reprodução dimensionados para a RAM do aparelho, o mpv iniciado só quando um vídeo precisa dele
  e encerrado fora da thread da interface (sem congelamento ao sair de um vídeo ou do app), e formatos do YouTube limitados ao que
  o aparelho decodifica por hardware (H.264 em aparelhos sem VP9 / AV1). O app de TV não tem downloads nem gravação de TV
  ao vivo (os dois são recursos de celular / tablet); a exibição de catch-up funciona.
- **YouTube no reprodutor principal:** vídeos do YouTube, trailers e canais ao vivo do YouTube abrem no reprodutor próprio do CosmiStream,
  com retomada e SponsorBlock.
- **Canais do launcher sempre atualizados:** canais Populares / Em breve / Biblioteca, e um canal de **TV ao vivo** com seus canais
  favoritos (iptv-org, Famelack, Pluto TV…) e seus logotipos, que reproduz o canal ao vivo no bloco quando ele está
  focado. Os canais usam o ícone do app que você escolheu em *Configurações → Temas → Ícone do app*.

## Arquivos e privacidade

O CosmiStream não tem conta, anúncios, analytics nem telemetria. No GNU/Linux, tudo fica em
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (o Flatpak usa seu próprio diretório de configuração em sandbox):

| Arquivo / pasta | Conteúdo |
| --- | --- |
| `profiles.txt`, `avatars/` | Nomes e fotos dos perfis |
| `playback.properties` | Configurações do app e do reprodutor (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Biblioteca e marcações de assistido |
| `addons.txt`, `addons/` | Extensões do Stremio instaladas e seus manifestos em cache |
| `kodi-addons.json`, `kodi-addons/` | Arquivos ZIP de extensões e repositórios do Kodi enviados |
| `trakt.properties`, `trakt_state.json` | Tokens do Trakt (modo 600) e estado de sincronização / histórico |
| `trackers.properties`, `trackers_state.json` | Tokens / chaves de rastreadores alternativos (modo 600) e histórico em cache |
| `jellyfin.properties` | Servidor Jellyfin e token de acesso (modo 600) |
| `youtube.json` | Inscrições, Assistir mais tarde e histórico do YouTube |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Favoritos da TV ao vivo e playlist M3U enviada |
| `web_sources.txt` | Suas Fontes web |
| `downloads.json`, `local_media.json` | Lista de downloads e histórico de arquivos locais |
| `themes/` | Temas personalizados |
| `backups/` | Backups automáticos |
| `marketplace-*.json`, `marketplace-kodi.xml` | Cache do catálogo da Loja (Stremio e Kodi) |

No desktop, a pasta de configuração é privada do seu usuário (modo 700), e os arquivos que guardam chaves ou tokens têm modo 600.
No Android, as URLs das extensões, os logins de IPTV e a senha do Assistir juntos ficam de fora do backup na nuvem e da
transferência entre dispositivos do Android, e os tokens são removidos das mensagens de log.

Serviços de rede usados: Cinemeta / metahub (títulos e artes), as extensões que você instala, os catálogos da Loja
(stremio-addons.net, api.strem.io, mirrors.kodi.tv e quaisquer repositórios do Kodi enviados) quando você abre a Loja,
TMDB / MDBList quando você adiciona as chaves deles, Wikidata e Wikipedia (franquias, resumos, títulos), Wikimedia Commons (logotipos
das franquias), o Internet Archive, Odysee, PeerTube, BitChute e outros sites de vídeo para fontes de sites de vídeo e produções
de fãs, TVmaze para pôsteres de temporadas sem chave do TMDB (Configurações → Metadados →
*Pôsteres de temporadas*), IntroDB / AniSkip / ani.zip / TheIntroDB para as marcações de pulo, Bitsearch / BT4G
quando a pesquisa em índices de torrents está ativada, Trakt (notas, comentários e títulos relacionados; sua conta só
se você entrar), quaisquer rastreadores de exibição alternativos que você conectar (MediaTracker, Ryot, Yamtrack, Watcharr, RSS do Letterboxd,
Simkl, MDBList ou webhooks personalizados), YouTube (via yt-dlp / NewPipeExtractor), SponsorBlock, extensões de legendas,
iptv-org e Pluto TV para a TV ao vivo, CodeFloe para verificar atualizações, o servidor Syncplay que você escolher para o Assistir juntos
e peers do BitTorrent quando você transmite um torrent. Os peers de torrents veem seu endereço IP (recomenda-se uma VPN), e o
mapeamento de portas do roteador via UPnP / NAT-PMP fica desligado a menos que você o ative (Configurações → Streaming → Abrir portas do roteador).

As páginas dos títulos também consultam o TVmaze (título próprio de uma série, serviço de streaming e sinopses de
episódios), o tabii (sinopses das suas séries) e os catálogos do National Theatre at Home, Marquee TV e Globe Player
(produções teatrais). Os logotipos são carregados dos sites dos próprios serviços ou do TMDB.

## Segurança

- **Sandbox de extensões:** no desktop, os plugins `.cs3` do CloudStream rodam fora do app, em um processo worker por
  repositório (no máximo quatro ao mesmo tempo), e cada extensão do Kodi em seu próprio processo Python. Eles mantêm o
  acesso à internet; tudo o que retornam (URLs de streams, cabeçalhos, legendas) é validado. Sem uma sandbox funcionando,
  eles não rodam. Configurações → Extensões → **Sandbox de plugins** mostra o modo ativo.
  - **GNU/Linux:** o **bubblewrap** esconde sua pasta pessoal, os tokens do CosmiStream, o D-Bus e a tela; em x86_64 e
    ARM64, um filtro seccomp também bloqueia sockets Unix. Os plugins só podem ler o código convertido.
  - **Flatpak:** uma sub-sandbox `flatpak-spawn --sandbox` com o mesmo filtro seccomp.
  - **Windows:** um AppContainer (só internet, sem acesso aos seus arquivos) e um job object que limita processos e
    memória.
  - **macOS:** um perfil do `sandbox-exec` sem acesso aos seus arquivos, às chaves do sistema (keychain) nem aos tokens
    do CosmiStream.
  - A CI roda o autoteste de sandbox do app no Windows e no macOS; fora isso, essas duas sandboxes foram pouco usadas.
  - **BSD e GNU/Hurd:** não há sandbox, então as extensões não rodam.
- **Extensões no Android:** os plugins do CloudStream rodam em um processo isolado, sem permissões nem rede (o app conecta
  por eles). As extensões do Kodi são reforçadas, mas considere que elas podem alcançar tudo o que o CosmiStream alcança,
  inclusive suas contas: instale só as de sua confiança.
- **Confiança nas extensões:** adicionar um repositório do CloudStream ou instalar um ZIP do Kodi pede confirmação uma vez, os plugins
  só são baixados via HTTPS, e cada `.cs3` instalado é fixado por SHA-256 e verificado antes de carregar. As dependências das
  extensões do Kodi são listadas para aprovação antes de serem instaladas.
- **Atualizações assinadas:** todo lançamento traz `SHA256SUMS` e `SHA256SUMS.sig` (Ed25519). O atualizador do desktop verifica
  ambos com a chave pública embutida no app; as atualizações do Android são protegidas pela chave de assinatura do APK.
- **Rede:** as extensões não podem redirecionar requisições para a sua rede local, as credenciais do Jellyfin e do Kodi nunca seguem
  redirecionamentos, links magnet e links de outros apps pedem confirmação antes de reproduzir, e o mpv sempre verifica os certificados TLS.
- **Relatos:** por favor, relate problemas de segurança de forma privada pelo repositório no CodeFloe ou no GitHub.

## Compilar a partir do código-fonte

### Desktop (GNU/Linux; o mesmo jar roda em todos os sistemas desktop)

Requer **JDK 17+** e **Gradle** (para o módulo compartilhado `:core`):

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

Para os outros sistemas, copie o jar para `dist/desktop-jars/` e execute `packaging/build-jpackage.sh windows` (no
Windows, com JDK 17+ e 7-Zip) ou `packaging/build-jpackage.sh macos` (no macOS), ou `packaging/build-portable.sh`
para o tarball de BSD / GNU/Hurd. `packaging/natives/README.md` explica os builds do libtorrent para FreeBSD e GNU/Hurd.

`desktop/cloudstream-bridge/build.sh` compila o pequeno jar adaptador que permite ao app de desktop rodar plugins `.cs3` do CloudStream
(a pesquisa própria deles, a busca de episódios, `loadLinks` e os extratores), para que seus streams sejam reproduzidos diretamente no
painel Fontes. O runtime de plugins que ele usa (a biblioteca JVM do CloudStream, Kotlin, OkHttp, Jsoup e dex2jar, ~24 MB,
fixado por SHA-256 em `desktop/src/main/resources/cloudstream/runtime.lock`) é baixado pelo app na primeira vez
que um plugin do CloudStream é usado. Sem o adaptador, o app recorre a um extrator de páginas simples. As requisições do CloudStream
dividem o ClientHello do TLS para que a filtragem de nomes de host (SNI) do provedor de internet não as interrompa; defina
`COSMISTREAM_SNI_BYPASS=0` para desativar isso. Links magnet / `.torrent` dos plugins são transmitidos e baixados como os do
Torrentio. Sites atrás de um desafio do Cloudflare são abertos em um navegador da família Chromium instalado (Chromium,
Chrome, Brave, Edge, Vivaldi ou `COSMISTREAM_BROWSER`) com seu próprio perfil do CosmiStream; a janela só aparece na
tela quando a verificação precisa de um clique, e o cookie de liberação resultante é reutilizado para aquele site.

No Android, Configurações → Fontes e extensões → Plugins CloudStream adiciona repositórios e instala plugins `.cs3`,
que rodam nativamente (DexClassLoader) com a biblioteca do CloudStream incluída; as verificações do Cloudflare usam um WebView.

O inicializador passa `--add-exports=java.desktop/sun.awt` e `--add-opens=java.desktop/sun.awt.X11` para que o mpv possa ser
embutido na janela no X11/XWayland (pelo id da janela X11). O modo Wayland nativo (Configurações → Reprodutor → Janela
de vídeo, ou alternativa automática em sessões Wayland puras) roda o mpv diretamente no Wayland via JSON IPC, sem precisar
de um id de janela X11.

- **AppImage:** `packaging/build-appimage.sh` (usa o `appimagetool` do AppImageKit; o AppDir é gerado em
  `dist/CosmiStream.AppDir`).
- **Flatpak:** `packaging/build-flatpak.sh` (runtime Freedesktop 26.08 com a extensão OpenJDK 17; manifesto
  em `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

A assinatura de release lê `COSMISTREAM_KEYSTORE` (caminho), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` e
`COSMISTREAM_KEY_PASSWORD` do ambiente; sem eles, os APKs de release são assinados com a chave de debug. As regras keep do R8
estão em `android-app/proguard-rules.pro`.

## Notificador auto-hospedado (novos episódios e lançamentos)

`notifier/` é um serviço opcional e auto-hospedado (Java 17, sem dependências de terceiros, GPLv3) que envia
notificações **UnifiedPush** ao app Android para novos episódios de séries acompanhadas e para filmes acompanhados futuros e
lançados, usando os dados de lançamento do Cinemeta. As mensagens são WebPush padrão (criptografadas conforme a RFC 8291,
assinadas com VAPID), então funcionam com qualquer distribuidor UnifiedPush, como o ntfy.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Coloque-o atrás de um proxy reverso com TLS e informe a URL e o token dele no app. Cada dispositivo também registra sua própria
chave aleatória, para que outros detentores do token não possam alterar nem remover a inscrição dele; os endpoints de push precisam ser hosts
HTTPS públicos, e `/test` tem limite de requisições. Veja
[`notifier/README.md`](notifier/README.md) para a configuração, a API HTTP e o formato do payload.

## Builds e lançamentos automatizados

`.github/workflows/build.yml` compila APKs Android de release minificados com R8 (um por ABI mais um APK universal), um
AppImage para GNU/Linux, um pacote Flatpak, o instalador e o zip para Windows, a imagem de disco para macOS, o tarball portátil
de BSD / GNU/Hurd, os pacotes de TV Tizen e webOS e o jar do notificador (mais um build de teste da imagem de contêiner) em pushes e pull
requests. No CI, defina os secrets do repositório `COSMISTREAM_KEYSTORE_B64` (keystore em base64) e os três secrets de assinatura
acima; o arquivo de mapeamento do R8 é enviado como artefato para desofuscar stack traces de falhas. Todas as actions são fixadas
em SHAs de commits, e o appimagetool e o runtime do AppImage são fixados e têm o checksum verificado.

Tags que correspondem a `v*` assinam um arquivo `SHA256SUMS` com o secret `COSMISTREAM_UPDATE_SIGNING_KEY` (Ed25519, PKCS#8 PEM;
o lançamento falha sem ele) e o publicam, junto com seu `SHA256SUMS.sig` e os artefatos, no GitHub Release, e
o mesmo job os espelha no [lançamento correspondente no CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases) (a fonte para o Obtainium e o
Barış' F-Droid Repo) via `packaging/forgejo-release.sh`, criando o lançamento se necessário. Para ficar bem dentro
da cota de anexos do CodeFloe, os assets principais (APKs ARM, AppImage, Flatpak e jar do notificador) são enviados
diretamente ao CodeFloe para os 3 lançamentos mais recentes, enquanto os APKs maiores, universal e x86/x86_64 — e os anexos
de lançamentos mais antigos ou substituídos — são vinculados como assets externos de lançamento do Forgejo apontando para o GitHub Release.
Tags com um `-suffix` (por exemplo `v0.2.0-beta.1`) se tornam pré-lançamentos. Tudo é compilado apenas em runners do GitHub,
e os jobs se pulam sozinhos se as Actions do CodeFloe pegarem o workflow. A etapa de espelhamento precisa de um
secret `CODEFLOE_TOKEN` (token de acesso do CodeFloe com escopo de escrita no repositório) e se recusa a publicar quando os
secrets de assinatura de lançamento estão ausentes, para que APKs assinados com a chave de debug nunca cheguem ao CodeFloe.

## Estado dos testes

O que é verificado, e como, na versão 0.7. "Experimental" em
[Instalação](#instalação) significa que uma plataforma é compilada e verificada pelo CI, mas foi pouco usada em dispositivos reais.

**Verificado pelo CI a cada push** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Pacote | Verificações automáticas |
|---|---|
| APKs para Android e Android TV | testes unitários do core (`:core:jvmTest`), build de release com R8 |
| AppImage e Flatpak para GNU/Linux | testes unitários do core, build |
| Windows `.msi` e `.zip` | só o build (ainda sem verificação de inicialização); autoteste da sandbox de plugins |
| macOS `.dmg`, Apple Silicon e Intel | o app do `.dmg` inicia e continua rodando por 45 s sem relatório de falha, com uma captura de tela (a de Apple Silicon mostra a tela de perfis, os menus na barra de menus do macOS e a barra de título com o tema); a biblioteca libtorrent4j incluída carrega e uma sessão de torrent roda por 15 s; verifica-se que o inicializador e o runtime Java correspondem à CPU do `.dmg`; autoteste da sandbox de plugins |
| Biblioteca libtorrent4j para macOS Intel | compilada a partir do código-fonte v2.1.0-35 do libtorrent4j; funções JNI exportadas comparadas com as do upstream, testes de fumaça nativos e em Java, vinculada apenas a bibliotecas do sistema |
| App Samsung Tizen / LG webOS | verificação do JavaScript |
| Notificador auto-hospedado | testes unitários |
| Bibliotecas de torrent para FreeBSD / GNU/Hurd (tags de lançamento) | compiladas em VMs; teste de fumaça nativo, teste de fumaça em Java no FreeBSD |
| Lançamentos | `SHA256SUMS` assinado e a assinatura verificada com a chave de atualização dos apps |

**Testado manualmente:**

- GNU/Linux (KDE Plasma no X11 e no Wayland): o AppImage e o Flatpak, incluindo a barra de título própria do app e
  o menu global no painel do Plasma.
- Android: os APKs em um celular, um tablet, um aparelho Android TV (Allwinner H618: funciona bem, às vezes um pouco lento) e
  em uma máquina virtual.
- Windows: o instalador `.msi` em uma máquina virtual (o `.zip` portátil ainda não), incluindo a barra de título própria
  do app.
- App Samsung Tizen / LG webOS: como página web em um navegador de desktop.

**Ainda não testado. Testadores são bem-vindos:** o mantenedor não consegue testar estes. Se você puder, experimente o lançamento mais recente
e [abra uma issue](https://codefloe.com/BarisBayraktar/CosmiStream/issues) contando o que funcionou e o que não funcionou
(Configurações → Sobre → Relatar um problema preenche os detalhes do seu sistema).

- O `.wgt` da Samsung e o `.ipk` da LG em uma TV real (só a versão para navegador foi experimentada).
- macOS manualmente: o `.dmg` de Apple Silicon e o `.dmg` de Intel além da verificação de inicialização do CI (a VM de macOS abaixo
  nunca passou da instalação do Ventura, então está deixada de lado por enquanto).
- Windows: o `.zip` portátil (o CI só o compila; ainda não há verificação de inicialização).
- CosmiStream TV em mais aparelhos e TVs, como uma Android TV da Sony (envie as linhas `CosmiFrames` de Configurações →
  Sobre → Log do app; elas dizem qual perfil de renderização o dispositivo recebeu).

**Testando o CosmiStream TV como um aparelho de TV de baixo custo.** `packaging/android-tv-emulator.sh [app.apk]` cria e inicia um
emulador de Android TV 12 configurado como um aparelho Allwinner H618 (4 núcleos, 4 GB de RAM, heap Java de 384 MB, userland
somente de 32 bits) e instala o APK indicado. Use o APK `x86`: ele roda em um processo de 32 bits como o `armeabi-v7a` nesses
aparelhos. `SLOW_CORES=1` o executa nos E-cores de uma CPU Intel híbrida; `HEAP_MB` / `RAM_MB` / `CORES` mudam o resto. Ele
precisa de KVM e de um display; as falhas aparecem com `adb logcat -b crash -d` e no relatório próprio do app na inicialização seguinte.

**Testando o app de macOS Intel sem um Mac.** `packaging/macos-vm-qemu.sh` roda o macOS Ventura no QEMU/KVM com
OpenCore (a configuração do [OSX-KVM](https://github.com/kholia/OSX-KVM), fixada): ele baixa a imagem de recuperação do Ventura
da Apple, cria o disco e inicia o instalador (`--no-installer` depois, `--delete` para remover a VM;
os downloads ficam em `~/.cache/cosmistream-macos-vm` até você apagar essa pasta). Ele
precisa de uma CPU Intel com VT-x, KVM com `ignore_msrs=1` (o script imprime o comando) e, para ter uma janela, do backend GTK
ou SDL do QEMU (no Arch, `qemu-ui-gtk`; sem um deles, a tela fica no VNC em `localhost:5900`).
`packaging/macos-vm.sh` faz o mesmo no VirtualBox, mas a recuperação do Ventura não reconhece o teclado do VirtualBox em
todos os hosts. A licença da Apple só permite VMs de macOS em hardware da Apple. Situação: no único PC testado até agora, a instalação
do Ventura não foi concluída (kernel panics); os scripts ficam para quem quiser levar isso adiante.

## Estrutura do projeto e mais documentação

| Caminho | O que é |
| --- | --- |
| `core/` | Lógica compartilhada em Kotlin Multiplatform: provedores, metadados, pulo / A seguir, modelos de reprodução, atualizador |
| `desktop/` | App de desktop para GNU/Linux, Windows, macOS, os BSDs e GNU/Hurd (Java Swing, mpv embutido ou em janela nativa via JSON IPC, libtorrent4j) |
| `tv-app/` | App web de TV para Samsung Tizen / LG webOS |
| `android-app/` | App para Android e Android TV |
| `notifier/` | Notificador UnifiedPush auto-hospedado opcional |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), tarballs portáteis de BSD / GNU/Hurd e Libre, bibliotecas nativas do libtorrent, metadados AppStream, scripts de lançamento |
| `guix.scm` | Pacotes do GNU Guix: CosmiStream Libre (compilado a partir do código-fonte, GNU/Linux-libre) e seu app web (GNU/Hurd) |
| `fastlane/` | Metadados e changelogs para F-Droid / lojas |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): visão geral da arquitetura
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): protocolo de extensões do Stremio, Trakt, Jellyfin, Kodi e limites dos torrents
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): pipeline de reprodução, pular segmentos, A seguir e HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): planos

## Licença

O CosmiStream é software livre: você pode redistribuí-lo e/ou modificá-lo sob os termos da
[GNU General Public License](LICENSE) conforme publicada pela Free Software Foundation, seja a versão 3 da
Licença ou (a seu critério) qualquer versão posterior.

O que mais vem em cada pacote: [avisos de terceiros](THIRD-PARTY-NOTICES.md) (em inglês).
