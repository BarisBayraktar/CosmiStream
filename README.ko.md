<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (다크)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (라이트)" width="180" />
</p>

# CosmiStream

[![Obtainium에서 받기](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Barış의 F-Droid 저장소에서 받기](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · **한국어** · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream은 **GNU/Linux**, **Android**, **Android TV**용 자유 소프트웨어(GPLv3+)이자 개인정보 보호를 최우선으로 하는 미디어 센터이며,
**Windows**, **macOS**, **BSD 계열**(FreeBSD, OpenBSD, NetBSD, DragonFly BSD),
**GNU/Hurd**, **Samsung(Tizen) / LG(webOS) 스마트 TV**용 실험적 빌드도 제공합니다.
애드온 스트림, 토렌트, 직접 운영하는 Jellyfin / Emby / Silo 서버, 로컬 파일, 라이브 TV, 공식 YouTube
콘텐츠를 하나의 플레이어에 모아 주며, Trakt, FOSS 및 클라우드 시청 트래커, 출시 캘린더, Android TV와 PC
모두에서 쓸 수 있는 10피트 TV UI, 함께 보기를 광고, 분석, 계정, Google 서비스 없이 제공합니다.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **사람의 검토를 환영합니다.** 코드를 읽거나 빌드를 시험하거나 보안을 점검하셨다면 [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream)에 이슈나 풀 리퀘스트를 열어 주세요. 모든 발견이 도움이 됩니다.
>
> **AI 사용 고지.** 저는 미디어 센터 앱 개발 경험이 없던 천체물리학 전공 학생이라, CosmiStream은 제가 방향을 정하고 테스트, 검토,
> 반복 개선을 하는 가운데 AI의 상당한 도움을 받아 개발되었습니다.
>
> 투명성을 위해 AI의 도움을 받은 소프트웨어 프로젝트는 Codeberg가 아닌 CodeFloe에 호스팅하고, 필요한 경우 GitHub
> 미러를 둡니다. Codeberg 계정은 연구용, 그리고 AI의 도움을 받지 않았거나 아주 조금만 받은 소프트웨어를 위해
> 남겨 두고 있습니다.
>
> CosmiStream은 여전히 자유 소프트웨어입니다: 소스 코드는 공개되어 있고, AI 도움을 받았다는 사실을 공개적으로 밝히며,
> 커뮤니티의 검토와 기여를 환영합니다.

## 스크린샷

### TV 및 휴대폰

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Android TV와 휴대폰의 홈 화면" />
      <h3>홈</h3>
      인기 콘텐츠 빌보드, 오늘의 TOP 10, 그리고 Cinemeta, 애드온, Jellyfin, Trakt에서 가져온 행.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="Android TV와 휴대폰의 시리즈 페이지" />
      <h3>작품 페이지</h3>
      평점, 출연진, 시즌, 그리고 애드온, 토렌트, 플러그인, Jellyfin의 모든 스트림을 하나의 목록으로.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="Android TV의 영화 출연진과 예고편" />
      <h3>출연진, 에피소드, 예고편</h3>
      아트워크가 있는 시즌과 에피소드, 출연진, 앱 안에서 재생되는 예고편.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Android TV의 만화와 휴대폰의 탐색 화면" />
      <h3>탐색, 다큐멘터리, 만화</h3>
      유형과 장르별 둘러보기, 그리고 각 사이트에서 제공하는 무료 다큐멘터리, 만화, 극장.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Android TV의 라이브 TV 채널 목록" />
      <h3>라이브 TV</h3>
      국가와 카테고리별 무료 채널, Pluto TV, 내 M3U 재생목록, Xtream Codes 및 Stalker 포털을
      TV 편성표와 다시보기(catch-up)와 함께.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Android TV에서 실시간 미리보기가 있는 자막 모양 설정" />
      <h3>자막</h3>
      원하는 언어의 온라인 자막, 그리고 실시간 미리보기로 조정하는 크기, 색상, 배경.
    </td>
  </tr>
</table>

### 데스크톱

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="GNU/Linux 데스크톱 앱의 홈 화면" />
      <h3>홈</h3>
      GNU/Linux, Windows, macOS, BSD에서 같은 라이브러리를, CosmiStream 자체 제목 표시줄이 있는 창으로.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="데스크톱 앱에서 시즌과 에피소드가 표시된 시리즈 페이지" />
      <h3>작품 페이지</h3>
      시즌, 에피소드, 평점, 모든 소스, 그리고 이어서 볼 위치 기억.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="컨트롤이 표시된 데스크톱 플레이어" />
      <h3>플레이어</h3>
      창 안의 mpv(Wayland에서는 네이티브), 자막, 스트림, 캐스팅, 함께 보기.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="데스크톱 앱에서 편성표와 함께 표시된 라이브 TV 채널" />
      <h3>라이브 TV</h3>
      국가와 카테고리별 채널과 현재 및 다음 방송, 그리고 Xtream Codes, Stalker 포털, 내
      재생목록, 다시보기, 녹화.
    </td>
  </tr>
</table>

### 설정

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="인터페이스 설정" />
      <b>인터페이스</b><br />확대/축소, 텍스트 크기, 언어, TV 모드, 제목 표시줄, 탐색 레이아웃.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="실시간 미리보기가 있는 자막 모양 설정" />
      <b>오디오 및 자막</b><br />언어, 온라인 자막, 실시간 미리보기로 보는 자막 모양.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="플레이어 설정" />
      <b>플레이어</b><br />플레이어 엔진, Dolby Vision, 하드웨어 디코딩, 서라운드 사운드, 구간 건너뛰기.
    </td>
  </tr>
</table>

## 목차

- [스크린샷](#스크린샷)
- [주요 기능](#주요-기능)
- [변경 기록](#변경-기록)
- [설치](#설치)
- [시작하기](#시작하기)
- [데스크톱 가이드](#데스크톱-가이드)
  - [홈, 탐색, 라이브러리, 캘린더](#홈-탐색-라이브러리-캘린더)
  - [프랜차이즈](#프랜차이즈)
  - [작품 페이지와 스트림](#작품-페이지와-스트림)
  - [플레이어 사용하기](#플레이어-사용하기)
  - [라이브 TV와 IPTV](#라이브-tv와-iptv)
  - [YouTube](#youtube)
  - [함께 보기](#함께-보기)
  - [다운로드와 로컬 파일](#다운로드와-로컬-파일)
  - [애드온, 마켓플레이스, 웹 소스](#애드온-마켓플레이스-웹-소스)
  - [Jellyfin, Emby & Silo](#jellyfin-emby--silo)
  - [Trakt와 시청 트래커](#trakt와-시청-트래커)
  - [설정 참조](#설정-참조)
- [Android 및 Android TV](#android-및-android-tv)
  - [CosmiStream TV (Android TV 앱)](#cosmistream-tv-android-tv-앱)
- [파일과 개인정보 보호](#파일과-개인정보-보호)
- [보안](#보안)
- [소스에서 빌드하기](#소스에서-빌드하기)
- [자체 호스팅 알림 서버](#자체-호스팅-알림-서버-새-에피소드-및-출시)
- [자동 빌드와 릴리스](#자동-빌드와-릴리스)
- [테스트 현황](#테스트-현황)
- [프로젝트 구조와 추가 문서](#프로젝트-구조와-추가-문서)
- [AI 사용 고지](#ai-disclosure)
- [라이선스](#라이선스)

## 주요 기능

- **모든 것을 위한 하나의 라이브러리:** Stremio 호환 애드온, **CloudStream `.cs3` 저장소 및 플러그인**
  (Android에서는 네이티브로, GNU/Linux에서는 dex2jar 브리지를 통해 실행되며 소스에 직접 스트림 제공), Kodi 애드온
  및 저장소 ZIP(데스크톱에서는 앱 내 Kodi 브라우저와 Python 런타임 포함), 다운로드하면서 스트리밍되는
  토렌트, Jellyfin(영화, 시리즈, 음악, 사진, 도서), 로컬 파일, 다운로드, 라이브 TV / IPTV, Pluto TV,
  그리고 인증된 YouTube 채널의 공식 전체 에피소드.
- **프랜차이즈:** Star Trek, Star Wars, MCU, DC, MonsterVerse, Middle-earth, Doctor Who 등
  여러 프랜차이즈를 각각의 시리즈, 영화, 다큐멘터리, **특별 영상**, **팬 제작물**(Axanar,
  Roddenberry Archive 및 제작자가 공개한 곳에서 바로 재생되는 그 밖의 팬 영화)과 함께 제공하며, 데이터는 Wikidata,
  직접 검증한 목록, YouTube에서 가져옵니다.
- **GPU 업스케일링을 갖춘 진짜 플레이어:** X11/XWayland에서는 창에 임베드된 mpv, Wayland에서는 분수 배율,
  VRR, Wayland HDR을 지원하는 네이티브 mpv(대체 플레이어로 VLC, 또는 원하는 외부 플레이어 선택 가능). 트랙
  선택, 재생 중인 릴리스에 맞춘 온라인 자막(컨트롤이 표시되는 동안에는 컨트롤 위로 올라감),
  인트로 / 지난 줄거리 / 엔딩 크레딧 건너뛰기, 다음 볼 항목, SponsorBlock, HDR 처리, 토렌트 피어
  상태, Desktop과 Android 모두에서 쓸 수 있는 **18가지 GLSL 업스케일링 및 샤프닝 프리셋**(NVIDIA NIS, ArtCNN 신경망 업스케일링,
  Sony Reality Creation XR 스타일, AMD CAS, Anime4K v4, FSRCNNX), 그리고 GNU/Linux의 선택적 **VapourSynth / NVIDIA
  RTX VSR (`.vpy`)** 필터 훅.
- **동기화 및 트래커:** 통합된 **설정 → 트래커**에서 Trakt(스크로블링, 라이브러리에 바로 표시되는 전체 시청
  기록, 양방향 워치리스트와 다음 볼 항목)와 FOSS 자체 호스팅 트래커(**MediaTracker**, **Ryot**,
  **Yamtrack**, **Watcharr**, 사용자 지정 Jellyfin/JSON 웹훅), 클라우드 트래커(**Letterboxd**, **Simkl**,
  **MDBList**), **AniList / MyAnimeList** 애니메이션 목록 진행 상황을 함께 관리합니다. 작품별 시청함 배지와
  팔로우 중인 시리즈의 출시 캘린더도 제공합니다.
- **10피트 시네마 TV UI(Android TV, Samsung / LG 및 PC):** Android TV에서는 왼쪽 아이콘 레일,
  Samsung / LG에서는 상단 바가 있는 시네마 레이아웃(Android TV의 **홈**, **탐색**, **다큐멘터리**, **극장**, **만화**, **프랜차이즈**,
  **라이브 TV**, **라이브러리**, **설정**), 테마 강조 색상의 얇은 포커스 링과 Android TV 런처 카드처럼
  튀어나오는 포커스된 포스터, 실시간 포커스 미리보기가 있는 전체 화면 히어로, 번호가 매겨진 오늘의 TOP 10 행, 깔끔한 2줄
  카드 캡션, 애니메이션 토렌트 버퍼링, **Android TV 홈 화면 채널 및 Play Next 동기화**(즐겨찾기한 채널로 구성되며
  포커스하면 실시간으로 재생되는 라이브 TV 채널 포함), PC에서 부드러운 리모컨 / 키보드 탐색, 그리고 Desktop PC에서 즉시
  전환되는 TV 모드(`Ctrl+Shift+T`).
- **함께 보기:** Syncplay 프로토콜로 친구와 재생을 동기화합니다(데스크톱, Android, TV).
- **애드온 마켓플레이스 및 홈 카탈로그:** stremio-addons.net, Stremio 공식 컬렉션, Kodi 공식 저장소의
  700개 이상의 커뮤니티 애드온을 둘러보고 설치할 수 있습니다(Kodi 애드온 및 저장소 `.zip` 아카이브 업로드와
  네이티브 `stremio://` 링크도 지원). 설치한 카탈로그 애드온은 자동으로 홈에 행으로 표시됩니다.
- **나만의 앱:** **14개 언어**에 걸친 기기 언어 자동 감지(설정 → 인터페이스에서 직접 변경 가능),
  내장 프로필 사진이나 내 사진을 쓰는 로컬 프로필, 테마 색으로 물드는 여러 가지 그림 "프로필 선택"
  배경(천문 및 영화, SF, 만화), 10가지 테마와 사용자 지정 JSON 테마, 데스크톱에서는 시스템 파일 대화 상자(TV 모드와 시스템 파일 선택기가
  없는 Android / Android TV 기기에서는 테마 대응 자체 파일 선택기),
  인터페이스 확대/축소와 텍스트 크기, 백업 및 복원.
- **데스크톱에 녹아드는 앱:** Windows에서, 그리고 선택적으로 GNU/Linux, BSD, GNU/Hurd에서 앱 테마로 그린 제목 표시줄(Breeze 스타일: 앱 아이콘, ∨ ∧와
  원형 닫기 버튼, 둥근 모서리, 대화 상자는 제목을 가운데에 표시). macOS에서는 네이티브 신호등 버튼이 있는 테마 제목 표시줄.
  메뉴(**파일**, **이동**, **보기**, **도움말**)는 데스크톱의 전역 메뉴에 표시됩니다: X11과 Wayland의 Plasma
  패널, Unity 스타일 패널, macOS 메뉴 막대.
- **개인정보 보호와 보안 강화:** 광고, 분석, 원격 측정, 계정이 없습니다. 모든 데이터는 기기에 저장됩니다.
  데스크톱(GNU/Linux, Windows, macOS)에서는 CloudStream 및 Kodi 애드온이 홈 폴더에 접근할 수 없는 샌드박스에서 실행되며, 데스크톱
  업데이트는 릴리스 서명이 검증된 경우에만 설치됩니다([보안](#보안) 참조).

## 변경 기록

최신 버전입니다. 전체 노트는 [모든 릴리스](https://codefloe.com/BarisBayraktar/CosmiStream/releases)에 있습니다. 데스크톱, Android, Android TV 앱은 업데이트를 설치하기 전에 **새로운 기능**을 표시하며, 사용 중인 버전 이후 모든 버전(최대 최근 10개)의 노트를 보여 줍니다.

**0.7.10**

- PC, Android 및 YouTube용 PIP 모드 개편 (±10초, 모서리 스냅, 라이브 TV 채널 전환, 원본 화면비)
- PC 앱 배경 추가 (설정 → 테마): 별이 빛나는 밤, 우주 성운, 오로라, 별자리, 시네마 글로우 및 사용자 이미지
- 애드온 목록에 실제 로고 표시 및 실시간 미리보기가 포함된 링크 추가 대화상자 개편
- 마우스 호버 예고편에 소리 및 로딩 표시를 추가하고 이어보기 카드에도 지원
- 13개 언어로 시리즈 상세 페이지에 "새 에피소드 알림 받기" 토글 추가
- 캘린더 떨림 수정 및 Google 캘린더 / `.ics` 내보내기 메뉴 개편

**0.7.9**

- 이제 휴대폰과 TV에도 캘린더가 있습니다. 팔로우하는 시리즈의 에피소드를 월별로 보여 줍니다
- 예정된 모든 에피소드 또는 하나만 내 캘린더에 추가하세요. TV에는 휴대폰용 QR 코드가 표시됩니다
- 영어로 남아 있던 텍스트 수백 개를 번역하고 작은 오류를 많이 고쳤습니다
- 설정 검색에서 각 페이지 안의 옵션도 찾을 수 있습니다
- Android TV: 에피소드가 끝나면 리모컨으로 다음 에피소드를 재생할 수 있고, 자막을 찾지 못해도 메시지가 화면을 가리지 않습니다
- Samsung, LG: 다음 볼 항목: 다음 에피소드가 자동으로 시작되거나 먼저 물어봅니다(설정 → 재생)

**0.7.8**

- 작품 페이지에 시청 가능한 서비스를 로고와 함께 표시합니다. 무대 공연은 National Theatre at Home, Marquee TV, Globe Player로 연결되고, 연극 페이지에는 공연 서비스
  목록이 표시됩니다
- 프로필마다 고유한 테마와 강조 색상을 사용합니다
- 사용자의 언어로 제작된 시리즈는 원래 제목("Çırak")으로 표시되고, 빠진 에피소드 줄거리를 가능하면 사용자의 언어로 채웁니다
- TV나 다른 기기에서 Trakt 로그인: QR 코드를 스캔하고 휴대전화에서 승인하면 되며 입력할 것이 없습니다
- 작품이 없는 소스에 더 이상 "검색 실패"가 표시되지 않습니다
- 검색창과 목록 메뉴를 번역했습니다. Android TV 사이드바에서 이름이 잘리지 않습니다
- 휴대전화의 강제 다크 모드 때문에 버튼이 어두워지거나 제목 뒤에 빛 번짐이 생기지 않습니다
- Samsung, LG: 시청 가능한 곳, 프로필별 테마, 사용자 언어의 제목과 에피소드 줄거리를 여기서도 지원합니다. 사용 중인 프로필의 이름을 바꿔도 다른 프로필로 전환되지 않습니다

**0.7.7**

- 포스터, 홈, 작품 페이지, 플레이어의 제목을 메타데이터 언어로 표시(번역이 있는 경우)
- 고유한 이름이 없는 에피소드는 앱 언어로 표시
- 날짜를 앱 언어의 형식으로 표시

**0.7.6**

- Android, Android TV: 플러그인을 설치하거나 제거해도 목록이 튀지 않으며, 페이지가 새로 고쳐져도 위치를 유지합니다
- 데스크톱: 메모리를 덜 사용하고, 새로 설치한 CloudStream 플러그인이 절반도 안 되는 시간에 준비됩니다
- 데스크톱: 홈, 탐색, 라이브 TV의 스크롤이 더 부드러워졌습니다
- 라이브 TV: 이미 방송 중인 프로그램이 다음 프로그램으로 표시되지 않습니다
- 포스터에 '영화관 상영 중' 및 '공연 중' 배지
- 다음 업데이트부터 새로운 기능이 앱 언어로 표시됩니다

**0.7.5**

- **더 작아진 Android 앱**: 휴대폰 앱은 약 37MB, Android TV 앱은 약 15MB 작아졌습니다.
- **홈에서 이어보기**: 에피소드를 다 보면 다음 에피소드가 같은 소스로 시작됩니다.
- **외부 플레이어**: 데스크톱과 Android 플레이어에 전용 버튼이 생겼습니다. 휴대폰에서는 버튼이 줄고 탭이 있는 패널이 생겼으며, 동기화, 화면, HDR은 더 보기에 있습니다.
- **HDR 배지**: 플레이어가 HDR10, HDR10+, HLG, Dolby Vision을 표시합니다.
- 마켓플레이스에 커뮤니티 CloudStream 저장소가 추가되었고, 작품을 다시 열어도 소스 목록이 줄어들지 않습니다.
- 업데이트, 새 기능, 메시지 창이 새로워졌고 번역이 많이 추가되었습니다.

**0.7.4**

- **애드온을 내 데이터와 분리합니다**: Android에서 CloudStream 플러그인이 격리된 프로세스에서 실행되며, 기기가 지원하면 Kodi 애드온도 마찬가지입니다. Windows와 macOS도 이제 애드온을 샌드박스에서 실행하고, GNU/Linux에서는 샌드박스 없이는 더 이상 실행되지 않습니다.
- **같은 소스로 이어 보기**: 재생, 계속 보기, 다음 에피소드가 마지막에 사용한 소스로 시작됩니다(데스크톱, Android, Android TV).
- **서라운드 사운드**: 삼성 / LG TV용으로 변환한 오디오가 5.1을 유지하고, 데스크톱과 Android에 오디오 패스스루 설정이 새로 생겼습니다.
- 마켓플레이스가 데스크톱과 Android의 애드온에 들어갔으며, 이제 CloudStream 플러그인도 제공합니다.
- Android / Android TV: 홈의 행을 숨기거나 순서를 바꿀 수 있고, 뒤로 가기를 누르면 같은 위치로 돌아갑니다. TV 앱은 약 40MB 작아졌고 애드온 카탈로그를 표시합니다.
- 데스크톱: 시스템 파일 대화 상자, 플레이어 스트림 패널의 HDR 항목, Windows용 `.exe` 설치 프로그램.
- Trakt 동기화가 더 이상 라이브러리 항목을 삭제할 수 없고, 녹화는 네트워크가 끊겨도 이어집니다.
- 이제 지원하는 가장 오래된 버전은 Android 8.0입니다.

**0.7.3**

- 데스크톱 TV 모드가 Android TV 앱처럼 동작합니다. 포커스된 카드가 흰색 테두리 대신 튀어나오고, 행이 그 아래로 움직이며, 페이지가 포커스된 행을 따라가고, 배너가 포커스된 작품으로 부드럽게 바뀝니다.
- ARM64용 GNU/Linux와 ARM용 Windows 11을 위한 새 패키지(ARM용 Windows에서는 토렌트를 스트리밍할 수 없습니다).
- 업데이트 창의 **새로운 기능**: Android와 Android TV에 새로 추가되었고, 데스크톱에서 더 이상 건너뛰지 않으며, Samsung / LG TV에서는 설정 → 정보에 표시됩니다.
- **삼성 / LG TV와 PC가 암호화해 통신합니다**: PIN은 페어링할 때 한 번만 쓰이고 전송되지 않습니다. 양쪽의 CosmiStream을 업데이트한 뒤 다시 페어링하세요.
- **저장된 로그인 정보와 애드온 키를 암호화합니다**: 데스크톱은 시스템 키체인, 휴대전화와 Android TV는 Android Keystore를 사용합니다. 백업에 비밀번호를 설정할 수 있습니다.
- Android: 예약 녹화가 앱이 닫혀 있거나 재시작한 뒤에도 시작되고, 끊긴 녹화는 이어집니다.
- Android: 모든 Android 버전에서 업데이트할 때 릴리스 서명을 확인하며, 휴대전화 앱은 더 이상 모든 파일 접근 권한을 요청하지 않습니다.
- Android / Android TV: 홈이 마지막 목록으로 바로 열리고, 포스터는 시작하거나 스크롤할 때마다 다시 내려받지 않고 기기에 저장됩니다.
- 모든 앱에서 보안과 안정성을 다수 개선했습니다.

**0.7.2**

- 데스크톱: KDE Plasma의 네이티브 Wayland 모드에서 영상이 다시 플레이어 안에 표시됩니다.
- 데스크톱: 작업 관리자에 프로세스가 java 대신 CosmiStream으로 표시됩니다.

**0.7.1**

- 프랜차이즈: Star Trek, Star Wars, MCU, DC, 가운데땅, Doctor Who 등. 각각 시리즈, 영화, 다큐멘터리, 팬 제작물, 부가 영상을 제공합니다.
- 모든 작품 페이지의 부가 영상: 비하인드, 삭제 장면, NG 장면.
- 자막이 플레이어 컨트롤 위로 이동하고, 재생 중인 파일과 맞으며, 지연 설정을 기억합니다.
- 더 많은 동영상 소스: Internet Archive, PeerTube, BitChute, Odysee.

**0.7.0**

- 라이브 TV: Xtream Codes, Stalker / Ministra 포털, 다시 보기, 녹화(데스크톱, 휴대전화, 태블릿).
- AniList와 MyAnimeList, 둘 이상의 Jellyfin / Emby / Silo 서버, 14개 언어를 지원하는 앱.
- Android TV: 플로팅 내비게이션, 렌더링 프로필, 느린 기기의 멈춤과 메모리 사용 문제 수정.
- 데스크톱: CosmiStream 자체 제목 표시줄과 전역 메뉴, Intel Mac에서 토렌트 스트리밍.

## 설치

- **Barış의 F-Droid 저장소(F-Droid / Droid-ify / Neo Store):** [설정 페이지 및 QR 코드](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - 저장소 URL: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - **CosmiStream**(`app.cosmistream.android`, 휴대폰 및 태블릿)과 **CosmiStream TV**
    (`app.cosmistream.android.tv`, [Android TV 앱](#cosmistream-tv-android-tv-앱))를 모두 제공합니다.
  - 저장소 SHA-256 지문: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** 위의 *Get it on Obtainium* 배지를 눌러 CodeFloe 릴리스를 직접 추적하세요. TV 앱은
  [Obtainium의 CosmiStream TV](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D)를 사용하세요(64비트 박스용이며, 32비트 박스에서는 APK 필터를 `-armv7`로 바꾸세요).
- **직접 다운로드:** 모든 [CodeFloe 릴리스](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  ([GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)에 미러링됨)에는 다음이 포함됩니다:
  - ABI별 Android APK(`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`)와 유니버설 APK,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk`, `…-x86.apk`:
    Android TV / Google TV용 [CosmiStream TV](#cosmistream-tv-android-tv-앱),
  - GNU/Linux용 `CosmiStream-x86_64.AppImage`,
  - Flatpak 번들인 `CosmiStream-x86_64.flatpak`,
  - ARM64용 GNU/Linux를 위한 `CosmiStream-<version>-linux-arm64.tar.gz`(Java 포함),
  - Windows 10/11용 `CosmiStream-<version>-windows-x86_64.msi` / `.exe`(설치 프로그램)와 `…-windows-x86_64.zip`(포터블),
  - ARM용 Windows 11을 위한 `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip`(토렌트 스트리밍 없음),
  - Apple Silicon Mac용 `CosmiStream-<version>-macos-arm64.dmg`와 Intel Mac용 `…-macos-x86_64.dmg`
    (macOS 11 이상),
  - FreeBSD, OpenBSD, NetBSD, DragonFly BSD, GNU/Hurd용 `CosmiStream-<version>-unix-portable.tar.gz`,
  - GNU/Linux-libre와 GNU/Hurd용 [FSDG 자유 에디션](#cosmistream-libre-fsdg)인
    `CosmiStream-Libre-<version>-portable.tar.gz`,
  - `CosmiStream-<version>.wgt`(Samsung Tizen)와 `app.cosmistream.tv_<version>_all.ipk`(LG webOS),
  - 선택 사항인 [자체 호스팅 알림 서버](#자체-호스팅-알림-서버-새-에피소드-및-출시) `cosmistream-notifier.jar`.

### GNU/Linux 요구 사항

- AppImage에는 **Java 17 이상**이 필요합니다(Flatpak은 자체 런타임을 포함합니다).
- 재생에는 **mpv**가 필요합니다(`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC**는
  자동 대체 플레이어나 선택한 플레이어로 사용할 수 있습니다.
- CloudStream 및 Kodi 애드온에 필요한 **bubblewrap**(`bwrap`, 애드온은 샌드박스에서만 실행되므로 AppImage에는 필수). 대부분의
  배포판은 Flatpak과 함께 이미 이를 제공하며, Flatpak 빌드는 대신 자체 하위 샌드박스를 사용합니다. bubblewrap이 없거나
  샌드박스를 만들 수 없으면(Ubuntu는 AppArmor로 비특권 사용자 네임스페이스를 제한합니다) 애드온은 실행되지 않으며, 앱이 이유를
  알려 줍니다.
- 데스크톱에서 Kodi 애드온을 쓰려면 **Python 3**(`/usr/bin/python3`)가 필요합니다.
- **X11**과 **Wayland**(네이티브 Wayland 및 XWayland) 모두에서 작동합니다:
  - **CosmiStream 내부(X11 / XWayland):** mpv를 CosmiStream 창 안에 직접 임베드합니다.
  - **네이티브 Wayland 창(설정 → 플레이어 → 동영상 창, 또는 XWayland가 없는 순수 Wayland에서 자동 대체):**
    `--wayland-app-id`, 분수 배율, VRR, Wayland HDR(`--target-colorspace-hint=yes`)과 함께 mpv를 Wayland에서
    네이티브로 실행하며, JSON IPC를 통해 CosmiStream의 원격 제어와 전체 화면 동기화를 모두 지원합니다.
    **KDE Plasma**, **Hyprland**, **Sway**(및 Sway의 IPC를 쓰는 다른 컴포지터)에서는 *플레이어 안에서* 재생됩니다:
    Wayland에서는 한 앱의 창을 다른 앱의 창 안에 넣을 수 없으므로, 컴포지터가 mpv의 테두리 없는 창을
    플레이어의 동영상 영역 위에 배치하고(KWin은 작은 KWin 스크립트로, 나머지는 `hyprctl` / `swaymsg`로) 창을
    이동하거나 크기를 바꾸거나 전체 화면으로 전환해도 그 자리에 유지하며, CosmiStream의 컨트롤이 그 위에 표시됩니다. 동영상 위의 클릭, 휠,
    플레이어 단축키는 CosmiStream으로 전달됩니다. GNOME은 다른 앱의 창을 배치할 방법을 제공하지 않으므로(Shell
    확장이 필요함), GNOME 및 그 밖의 환경에서는 mpv가 별도 창을 사용합니다.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (실험적)

설치 프로그램과 포터블 zip에는 자체 Java 런타임, **mpv**, **yt-dlp**가 포함되어 있어 다른 것은 필요하지 않습니다.
`.msi`로 CosmiStream을 설치하거나(시작 메뉴 항목, 설치 프로그램을 통한 업데이트), `.zip`을 원하는 곳에
풀고 `CosmiStream.exe`를 실행하세요(업데이트 시 압축을 푼 폴더가 교체됩니다). mpv는 CosmiStream 창 안에서 재생됩니다.
**ffmpeg**는 포함되어 있지 않습니다: ffmpeg가 없으면 YouTube 다운로드는 단일 파일 형식을 사용하며(재생에는 영향 없음),
최고 화질을 원하면 `ffmpeg.exe`를 `PATH`에 두세요. 번들된 것보다 새로운 yt-dlp가 필요하면 설정 → YouTube → *내 사본 설치*로
`yt-dlp.exe`를 받을 수 있습니다. 설정은 `%APPDATA%\CosmiStream`에, 캐시는
`%LOCALAPPDATA%\cosmistream`에 저장됩니다. Windows에서는 VLC 엔진을 사용할 수 없으므로(Windows의 VLC 원격 제어에는 로컬
소켓이 없음) 항상 mpv가 사용됩니다. 애드온은 Windows AppContainer에서 실행됩니다([보안](#보안) 참조).

제거(`.msi` / `.exe` 설치)하면 CosmiStream이 사용자 계정에 등록한 링크 처리기도 함께 삭제됩니다. 압축을 푼
포터블 폴더를 지우기 전에는 `CosmiStream.exe --unregister-links`를 실행하세요. 직접 지우려면
`HKCU\Software\Classes` 아래의 `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` 키 중
아직 `CosmiStream.exe`를 가리키는 것을 삭제하세요.

### macOS (실험적)

`.dmg`는 두 가지입니다: Apple Silicon용 `…-macos-arm64.dmg`와 Intel Mac용 `…-macos-x86_64.dmg`이며, 둘 다
macOS 11 이상용이고 Java와 yt-dlp가 포함되어 있으며 토렌트 스트리밍을 지원합니다(업스트림 libtorrent4j는
Apple Silicon 라이브러리만 제공하므로 Intel용은 같은 소스로 CI에서 빌드합니다). mpv는 Homebrew
(`brew install mpv`)나 MacPorts로 설치하세요. mpv는 별도 창에서 재생되며, CosmiStream 컨트롤은 리모컨처럼 작동합니다.
CosmiStream을 *응용 프로그램*으로 드래그하세요. 앱은 공증(notarize)되지 않은 ad-hoc 서명 상태이므로, 처음 실행할 때는 Finder에서
마우스 오른쪽 버튼으로 클릭한 뒤 *열기*를 선택하세요. CosmiStream의 메뉴는 화면 상단의 메뉴 막대에 있습니다. 업데이트는
Mac의 CPU에 맞는 `.dmg`를 다운로드합니다. 설정은 `~/Library/Application Support/CosmiStream`에 저장됩니다.

### BSD 및 GNU/Hurd (실험적)

`CosmiStream-<version>-unix-portable.tar.gz`는 시스템의 Java 17+와 mpv로 실행됩니다:

| 시스템 | 요구 사항 설치 |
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

압축을 푼 폴더는 스스로 업데이트됩니다(사용자가 쓸 수 있는 상태로 유지하세요. 시스템 전역 `PREFIX=/usr/local` 설치는
대신 새 tarball의 `install.sh`를 root로 실행해 업데이트하며, 이때 앱은 릴리스로 링크합니다).

이들은 X11 데스크톱이므로 GNU/Linux와 마찬가지로 mpv가 CosmiStream 창 안에서 재생됩니다. FreeBSD의 토렌트 스트리밍은
CosmiStream 자체 libtorrent 빌드(`.github/workflows/natives.yml`)를 사용합니다. 업스트림 libtorrent4j에는 FreeBSD용 빌드가
없으며, OpenBSD, NetBSD, DragonFly BSD용 빌드도 없습니다. 이 시스템들에서는 토렌트 소스를 제외한 모든 기능이 작동합니다.

**GNU/Hurd**에는 아직 OpenJDK 포트가 없으므로(마지막 포트는 32비트 Hurd용 실험적 OpenJDK 7이었음) 데스크톱
앱을 실행할 수 없습니다. 대신 `./bin/cosmistream`은 Firefox(`apt install firefox-esr`)에서 **CosmiStream 웹 앱**(데스크톱
브라우저에서도 작동하는 TV 앱)을 엽니다. 웹 앱은 카탈로그를 둘러보고 애드온 스트림과 직접 스트림을 자체적으로
재생합니다. 토렌트와 CloudStream / Kodi 플러그인을 쓰려면 다른 컴퓨터에서 CosmiStream을 실행하고 그 컴퓨터에서
**설정 → 스트리밍 → TV 앱**을 켠 다음, 웹 앱의 **설정 → 네트워크의 CosmiStream**에 그 주소와 PIN을
입력하세요. 어떤 시스템이든 `./bin/cosmistream --web`으로 웹 앱을 열 수 있습니다. Hurd용 libtorrent 빌드
(`natives.yml`, `packaging/natives/hurd-libtorrent-routes.patch` 포함)는 Java가 지원될 때를 위해 준비되어 있습니다.

### CosmiStream Libre (FSDG)

CosmiStream은 어디에서나 자유 소프트웨어(GPL-3.0-or-later)입니다. **CosmiStream Libre**는 여기에 더해 GNU
[자유 시스템 배포 지침(Free System Distribution Guidelines)](https://www.gnu.org/distros/free-system-distribution-guidelines.html)을 따르며,
**GNU/Linux-libre**(GNU Guix, Trisquel, Parabola, PureOS…)와 **GNU/Hurd**의 FSF 인증 배포판을 위한 것입니다: 비자유
소프트웨어를 절대 제공, 권장, 설치하지 않습니다. 일반 빌드와 비교해 다음이 빠져 있습니다:

- CloudStream 플러그인 저장소와 Kodi 애드온 저장소 / zip(라이선스를 알 수 없거나 비자유인 서드파티
  코드),
- UMedia(자유 소프트웨어가 아님)와 NVIDIA RTX VSR 프리셋(NVIDIA의 비자유 드라이버가 필요함). VapourSynth 훅은
  남아 있습니다,
- Cloudflare 확인용 Chrome, Edge, Vivaldi(Chromium / ungoogled-chromium만 사용),
- 자체 업데이터와 yt-dlp 바이너리 다운로드: 배포판이 모든 것을 소스에서 빌드하고 업데이트합니다.

네트워크 서비스(Stremio 애드온, Trakt 및 기타 트래커, Jellyfin, OpenSubtitles)는 컴퓨터에서 실행되는 소프트웨어가
아니므로 계속 사용할 수 있습니다. 토렌트 스트리밍은 libtorrent4j(MIT)와 libtorrent(BSD-3)를 사용하며, 둘 다 자유 소프트웨어입니다.

**GNU Guix**는 [`guix.scm`](guix.scm)으로 libtorrent와 libtorrent4j를 포함한 모든 것을 소스에서 빌드합니다:

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Guix에 OpenJDK가 없는 GNU/Hurd에서는 `cosmistream-libre-web`(역시 `guix.scm`에 있음)이 GNU IceCat 또는 Firefox용
`cosmistream-web` 실행기와 함께 웹 앱을 설치합니다.

그 밖의 자유 배포판에서는 위의 포터블 tarball처럼 `CosmiStream-Libre-<version>-portable.tar.gz`를 사용하세요
(Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`, Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). 어떤 빌드든 `-Dcosmistream.libre=true` 또는
`COSMISTREAM_LIBRE=1`로 Libre로 시작합니다. Guix에서는 애드온이 `/gnu/store`에 읽기 전용으로 접근하는 bubblewrap 샌드박스에서 실행됩니다.

### 스마트 TV: Samsung Tizen 및 LG webOS (실험적)

`tv-app/`은 Android 앱을 실행할 수 없는 TV를 위한 별도의 웹 앱으로, 상단 바에 Android TV 앱과 같은 섹션이
있습니다: **홈**, **검색**, **다큐멘터리**, **만화**, **극장**, **라이브 TV**(iptv-org의 국가별 무료
채널), **라이브러리**(계속 보기와 *라이브러리에 추가*로 저장한 작품), **설정**(인터페이스, 테마, 재생,
스트리밍, 애드온, 정보 페이지). 프로필은 다른 앱과 같은 내장 사진을 사용합니다. 단독으로도 카탈로그, Stremio 애드온,
직접 / debrid 스트림, 라이브 TV를 이용할 수 있습니다. 토렌트, CloudStream 및 Kodi 소스, **극장**, 무료 다큐멘터리 및
만화 사이트까지 재생하려면, Stremio의 TV 앱이 스트리밍 서버를 쓰는 것처럼 같은 네트워크에 있는 컴퓨터의 CosmiStream과
페어링하세요:

1. 컴퓨터에서 **설정 → 스트리밍 → TV 앱(Samsung / LG)** 항목을 켭니다. 입력할 주소
   (예: `192.168.1.20:11475`)와 6자리 페어링 PIN이 각각 *복사* 버튼과 함께 표시됩니다.
2. TV에서 **설정 → 스트리밍**을 열고 그 주소와 PIN을 입력합니다.

TV는 둘 다 기억하고 시작할 때 다시 연결합니다. 그러면 컴퓨터는:

- 토렌트나 플러그인 소스를 재생해 TV로 스트리밍합니다. 토렌트가 시작되는 동안 플레이어에 진행 상황이
  표시됩니다(*Fetching torrent info from 12 peers…*);
- 파일의 오디오에 필요할 때(DTS, TrueHD처럼 TV가 디코딩할 수 없는 형식이거나 원하는 오디오 언어가 첫 번째 트랙이
  아닌 경우) 다른 트랙을 재생하거나 FFmpeg로 변환하고(서라운드는 5.1 유지) 비디오는 그대로 전달합니다. 토렌트와
  직접 비디오 링크에 적용되며, 재생목록(HLS / DASH) 스트림은 그대로 전달합니다.
- TV 브라우저가 직접 읽을 수 없는 극장 작품과 무료 다큐멘터리(ihavenotv) 및 만화(SuperCartoons) 사이트를
  찾아 TV가 재생할 수 있는 스트림을 넘겨줍니다;
- 앱이 내장 HLS가 없는 브라우저에서 실행될 때(PC에서 테스트하는 경우) 브라우저를 차단하는 라이브 채널을 중계합니다.

**화질과 HDR:** 동영상은 TV 자체 플레이어에서 재생되므로, TV의 화질 프로세서(Samsung의 Neural Quantum / Crystal
프로세서, LG의 α 시리즈)가 업스케일링, 모션, 프레임 레이트, HDR을 처리하며 HDR10 / HLG / Dolby Vision이 HDR로 표시됩니다.
HDR과 SDR 버전이 모두 있는 HLS 스트림은 HDR TV에서는 HDR 버전을, 그렇지 않으면 SDR 버전을 재생합니다. 소스에는
HDR / HDR10+ / DV 배지가 붙습니다. Samsung TV는 Dolby Vision을 표시할 수 없으므로 HDR10으로 대체됩니다: HDR10 베이스가
있는 Dolby Vision 파일(프로파일 7 / 8, "DV HDR10")은 HDR10으로 재생되고 그렇게 표시되며, HLS 스트림은 HDR10
변형을 사용합니다. Dolby Vision 전용 소스(내부에 HDR10 화면이 없어 보라색 / 녹색으로 재생될 프로파일 5)를
선택하면 대신 해당 작품의 가장 좋은 HDR10 사본을 재생하며, 이런 소스는 목록 맨 끝에 표시됩니다.
**설정 → 화면**에서 TV가 보고하는 정보를 확인할 수 있습니다.

**설치 및 업데이트:**

- **Samsung:** [TizenBrew](https://github.com/reisxd/TizenBrew)에서 **`cosmistream-tv`** npm 모듈을 추가하세요.
  자동으로 업데이트됩니다: CosmiStream을 시작할 때마다 TizenBrew가 최신 릴리스를 불러옵니다.
- **LG(루팅, Homebrew Channel):** *Settings → Extra repositories*에서
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json`을 추가한 다음, 앱 목록에서
  CosmiStream을 설치하세요. 새 릴리스는 그곳에 업데이트로 표시됩니다.
- **사이드로드한** `.wgt` / `.ipk` 파일(Tizen CLI, webOS Developer Mode)은 자동으로 업데이트되지 않으며, 새 버전이
  나오면 앱이 알림을 표시합니다.

단계별 안내는 [`tv-app/README.md`](tv-app/README.md)를 참조하세요.

### 업데이트

데스크톱 앱은 시작할 때 CodeFloe에서 업데이트를 확인하고(설정 → 정보) **설치 후 다시
시작**으로 설치합니다:

| 빌드 | 업데이트 방식 |
| --- | --- |
| AppImage | 제자리에서 교체 |
| Flatpak | 새 번들을 다운로드해 설치 |
| Windows `.msi` | CosmiStream이 종료된 뒤 새 설치 프로그램을 실행하고 다시 시작 |
| Windows `.zip` | CosmiStream이 종료된 뒤 압축을 푼 폴더를 교체하고 다시 시작 |
| macOS `.dmg` | 앱이 종료된 뒤 `CosmiStream.app`을 교체하고 다시 열기 |
| 포터블 tarball (BSD, GNU/Hurd, GNU/Linux) | CosmiStream이 종료된 뒤 압축을 푼 폴더를 교체 |
| Libre 에디션, 배포판 패키지, Guix | 자체 업데이터 없음: 패키지 관리자로 업데이트 |

**0.6.5보다 오래된** Windows 및 macOS 사본은 아직 스스로 업데이트할 수 없으므로, 한 번은 0.6.5를 직접 설치하세요. 업데이트는
`SHA256SUMS` 파일의 Ed25519 서명과 다운로드 파일의 SHA-256이 모두 검증된 뒤에만 설치됩니다.
Android 업데이트(휴대폰 및 CosmiStream TV)는 F-Droid 저장소, Obtainium 또는 앱 내 업데이터에서 받으며,
앱 내 업데이터는 실행 중인 앱과 프로세서에 맞는 APK를 고릅니다. Samsung / LG TV 업데이트는
[위](#스마트-tv-samsung-tizen-및-lg-webos-실험적)에 설명되어 있습니다.

## 시작하기

1. **프로필을 선택하거나 만드세요.** 프로필마다 라이브러리, 시청 기록, 이어서 볼 위치, 설정이 따로 있습니다.
2. **애드온**에서 **소스를 추가하세요**: **설정 → 마켓플레이스**에서 스트림 애드온을 설치하거나, **애드온 추가**로 애드온
   매니페스트 URL을 붙여넣거나, Jellyfin 서버를 연결하세요. CosmiStream에는 자체 스트림 소스가 포함되어 있지 않습니다.
3. 홈과 탐색을 **둘러보고**, 작품을 열어 스트림을 고른 뒤 재생하세요.
4. 필요하면 **설정 → 트래커**를 열어 **Trakt**에 로그인하거나 FOSS 자체 호스팅 트래커
   (MediaTracker, Ryot, Yamtrack, Watcharr, 웹훅), Letterboxd, Simkl, MDBList를 연결하세요.

## 데스크톱 가이드

### 홈, 탐색, 라이브러리, 캘린더

- **홈:** 히어로 캐러셀, *계속 보기*, Trakt *다음 볼 항목*, Jellyfin 행(*계속 보기*,
  *다음 볼 항목*, *최신 …*), *로컬 파일*, **설치한 Stremio 애드온의 카탈로그 행**, 그리고
  인기 카탈로그. *시청 중단*(× 위에 마우스를 올리거나 마우스 오른쪽 클릭)은 계속 보기 / 다음 볼 항목에서 작품을 제거합니다.
  상단 바, 설정 → 인터페이스 또는 **Ctrl+Shift+T**로 **TV UI(10피트)** 모드로 전환하면, 펼칠 수 있는 왼쪽 아이콘 레일,
  번호가 매겨진 오늘의 TOP 10 행, 마우스 오버/포커스 시 실시간 히어로 미리보기가 있는
  Netflix/Prime 스타일의 전용 시네마 레이아웃을 쓸 수 있습니다.
- **탐색:** 전체 / 영화 / 시리즈와 장르로 필터링하고, 최근 / 제목 / 평점 / 연도로 정렬하며, 시청한 작품을
  숨길 수 있습니다. Jellyfin 검색 결과도 여기에 표시됩니다.
- **라이브러리:** 저장한 작품 **그리고** Trakt, 대체 트래커, 로컬 재생에서 가져온 전체 시청 기록
  (워치리스트와 분리되어 있으므로 양방향 워치리스트 동기화가 기록을 워치리스트에 쏟아붓는 일이 없습니다).
  **유형** 드롭다운(전체, 영화, 시리즈, 다운로드됨)과 상태 필터가 있습니다:
  - **전체:** 저장한 라이브러리 작품과 동기화된 모든 시청 기록,
  - **기록:** Trakt, 연결된 트래커, 로컬 기록의 모든 시청한 영화와 시리즈를 가장 최근에 본 순서대로
    정렬,
  - **시청함:** 시청함으로 표시했거나 모든 에피소드를 본 시리즈,
  - **시청 안 함:** 저장한 라이브러리 중 보지 않은 작품,
  - **신작:** 최근 30일 안에 공개된 안 본 에피소드가 있는 시리즈, 그리고 올해 또는 작년에 나온 안 본
    영화.
- **캘린더:** 방영일에 출시 포스터가 표시되는 월간 그리드와, 오른쪽에 선택한 날의 에피소드.
  라이브러리의 시리즈, 계속 보기 작품, 그리고 한 에피소드라도 본 모든 시리즈(예: Trakt 기록을 통해)를
  따라갑니다.

### 프랜차이즈

사이드 바의 **프랜차이즈**는 프랜차이즈마다 카드를 하나씩 보여 줍니다(로고와 아트, 시리즈와 영화 수).
프랜차이즈 페이지에는 요약, 팬 위키 링크(Memory Alpha, Wookieepedia, …), 그리고
**시리즈**, **영화**, **다큐멘터리**, **팬 제작물**, **특별 영상** 행이 있으며, 각 행에는 *모두 보기*가 있습니다. 작품에서
뒤로 가면 원래 있던 프랜차이즈 페이지나 그리드로 돌아갑니다. 작품은 Wikidata와 직접 검증한
목록(팬 영화, 다큐멘터리, Wikidata가 시리즈 아래에 분류한 MonsterVerse 영화, Battlestar
Galactica 미니시리즈와 웹 에피소드)에서 가져옵니다. IMDb 페이지가 없는 작품은 별도의 행으로 표시되며
제작자가 공개한 곳에서 재생됩니다: **Axanar**(Internet Archive), **Roddenberry Archive**, *Inside the Roddenberry
Archive*(YouTube).

### 작품 페이지와 스트림

작품 페이지에는 로고, 연도, 상영 시간, 관람 등급, IMDb 평점, 장르, 줄거리, 출연진이 표시되며, 시리즈의 경우 시즌과
에피소드도 표시됩니다(시청함 및 진행률 배지 포함). 스트림 패널에는 애드온, 토렌트,
Jellyfin이 해당 작품이나 에피소드에 대해 반환한 항목이 나열됩니다. 포커스된 스트림에서 **D**를 누르거나(또는 다운로드 버튼) 다운로드합니다.
작품의 스트림은 30분 동안(디스크에도) 보관되고 CloudStream 플러그인 결과는 15분 동안 보관되므로,
작품을 다시 열거나 플레이어에서 돌아오면 모든 소스에 다시 묻지 않고 바로 표시됩니다.
작품 목록인 애드온 항목(예: Based On의 *Books*나 *Comics*)은 해당 작품들의 포스터 그리드로 열리며,
각 작품은 자체 페이지로 열립니다.
Kodi 애드온이나 저장소 ZIP을 업로드했다면 소스 패널 맨 위의
**Kodi 애드온** 아래에 표시되며 CosmiStream 안에서 바로 열립니다(저장소 둘러보기, 플러그인 및 Python 의존성 설치,
폴더 탐색, 해석된 스트림을 CosmiStream의 내장 mpv 플레이어에서 바로 재생).
**시청함으로 표시**, ⋯ 메뉴, 마우스 오른쪽 클릭으로 시청함 / 시청 안 함, 라이브러리, 작품별 메타데이터 재정의를 할 수 있습니다.

예고편 아래의 **특별 영상**은 작품의 비하인드 영상,
삭제 장면, NG 장면을 한 행에 모아 줍니다: TMDB의 영상, YouTube 검색 결과, 스트림 애드온이 반환한 부가 영상 파일, 그리고
토렌트 인덱스 검색을 켠 경우 토렌트 인덱스의 부가 영상 릴리스(행의 맨 앞, 작품 배경 이미지 위에 표시)입니다.
일치 판정은 엄격합니다: 동영상 이름에 작품 이름이 독립적으로 들어 있어야 하고("Star Trek: The Next Generation"은
"Star Trek"이 아님), 영화의 부가 영상은 연도를 명시해야 하며, 음악 루프, 광고, 트리비아 목록, 낚시성 영상, 만화,
10 MB 미만의 릴리스는 제외됩니다. 동영상 사이트 소스도 같은 기준을 따릅니다: 다른 영화와 제목이 같으면
(*Macbeth*, *Dune*) 업로드에 연도가 있어야 인정됩니다.

### 플레이어 사용하기

mpv는 X11/XWayland에서는 CosmiStream 창 안에 임베드되고, 그렇지 않으면 네이티브 Wayland 창으로 실행됩니다(분수
배율, VRR, Wayland HDR 지원). 두 모드 모두에서 CosmiStream이 JSON IPC로 재생을 제어합니다. 떠 있는 컨트롤은
위쪽에 제목을, 아래쪽 바에 탐색 바, 재생 제어, 속도, 볼륨, **스트림**(스트림 세부 정보
및 토렌트 피어), **함께 보기**, **채널**(라이브 TV), 자막 / 오디오 트랙, 스크린샷,
전체 화면을 표시합니다. 컨트롤은 마우스를 3초 동안 움직이지 않으면 숨겨지고, 마우스를 움직이면 다시 나타납니다.
기본값은 불투명 카드입니다. **설정 → 플레이어 → 컨트롤 스타일 → 반투명**으로 반투명하게 만들 수 있습니다:
Windows와 macOS에서는 각 카드가 반투명하게 그려지고, GNU/Linux와 BSD(X11 및 Wayland)에서는 KDE Plasma 패널처럼
젖빛 유리 효과가 적용되어 컨트롤 창 전체가 약간 비치고 카드 뒤쪽이 KWin에 의해 흐려집니다
(다른 컴포지터에서는 흐림 효과 없음). Windows 방식인 픽셀 단위 반투명 창은 KWin이 동영상 위에 표시하지 않으므로,
Linux에서는 다른 방식을 씁니다.

| 키 | 동작 | 키 | 동작 |
| --- | --- | --- | --- |
| Space / K | 재생 / 일시정지 | F | 전체 화면 |
| ← / → | −10초 / +10초 | Shift+← / → | −60초 / +60초 |
| ↑ / ↓ | 볼륨 | M | 음소거 |
| C / A | 자막 / 오디오 전환 | Z / X | 자막 지연 −/+ 0.1초 |
| [ / ] | 느리게 / 빠르게 | S | 스크린샷 |
| I | 인트로 건너뛰기 | T | 트랙 패널 |
| PgUp / PgDn | 다음 / 이전 챕터 (라이브 TV: 채널) | N / P | 다음 / 이전 채널 |
| G | 채널 편성표 (라이브 TV) | L | 라이브로 이동 (타임시프트) |
| Esc, Backspace, Alt+← | 뒤로 | | |

- **트랙:** 언어, 코덱, 채널, 해상도가 표시되는 자막(끄기 포함), 오디오, 비디오 트랙,
  자막 및 오디오 지연, 속도.
- **온라인 자막:** OpenSubtitles v3와 설치한 자막 애드온에서 선호 언어로 가져오며
  (설정 → 자막), 스트림에 해당 언어 자막이 없으면 자동으로 불러옵니다. 검색 시 어떤 파일이 재생 중인지
  (토렌트의 파일 이름과 크기, 또는 스트림 URL 속 파일 이름) 전달되므로 그 릴리스에 맞춘 자막(소스,
  해상도, 코덱, 그룹)이 먼저 표시됩니다. 다운로드한 파일은 해시로도 일치시킵니다.
  파일 자체에 선호 언어 자막 트랙이 있으면 자동으로 선택됩니다.
- **컨트롤 위의 자막:** 플레이어 컨트롤이 화면 아래쪽을 가리는 동안에는 자막이 컨트롤 위로
  올라가고, 컨트롤이 숨겨지면 다시 내려옵니다(mpv 또는 ExoPlayer를 쓰는 데스크톱 및 Android, 그리고 TV 앱).
- **자막 지연**(Z / X)은 작품과 파일별로 기억되며, 다음에 재생할 때 다시 적용됩니다.
- **인트로 / 지난 줄거리 / 엔딩 크레딧 건너뛰기:** IntroDB, AniSkip(애니메이션), TheIntroDB의 커뮤니티 타임스탬프를 사용하며,
  내장 챕터로 대체합니다. 구간 유형마다 묻기, 자동 건너뛰기, 끄기를 설정할 수 있습니다(설정 → 플레이어).
- **다음 볼 항목:** 다음 에피소드 카운트다운 카드와 *지금 재생* / *취소*.
- **토렌트:** Stremio 스타일 애니메이션 버퍼링 오버레이(동심원 펄스 링, 궤도형 진행률 호,
  숨 쉬듯 움직이는 제목, 실시간 피어 / 시드 / 속도 / %)와 플레이어의 실시간 피어 상태(신호, 피어 / 시드,
  스웜, ↓ / ↑ 속도, 진행률, 가용성).
- **HDR 및 GPU 업스케일링:** 네이티브 HDR10 / HLG / Dolby Vision 패스스루, HDR10 대체 또는 SDR 톤 매핑
  (설정 → 플레이어 → HDR 협상 정책), 원클릭 **GLSL 업스케일링 셰이더**(NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX), 그리고
  GNU/Linux의 선택적 **Custom VapourSynth / NVIDIA RTX VSR (`.vpy`)** 훅.
- **스트리밍 및 토렌트 조정:** 설정 → 스트리밍에서 디스크 및 mpv 미리 읽기 캐시 용량, libtorrent
  피어 프로필(`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), 라우터 포트 매핑, 디코딩 / 트랜스코딩
  프로필을 설정하고, Stremio 스트리밍 서버의 온라인/오프라인 상태를 확인할 수 있습니다.
- **플레이어 선택:** 설정 → 플레이어 → *동영상 플레이어*에서 **내장 (mpv)**(기본값, VLC 대체),
  **내장 (VLC)** 또는 **외부 플레이어**(mpv, [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna 또는 `{url}`과
  `{title}`을 쓰는 사용자 지정 명령)를 고릅니다. 내장 플레이어는 컨트롤, Trakt 스크로블링, 이어서 재생, 다음 볼 항목을 유지하며, 외부 플레이어는
  스트림만 받습니다(mpv는 제목, 이어서 볼 위치, 자막, 자막 모양과 언어, 인증 헤더도 받으며,
  VLC는 자막 언어를 받습니다). Flatpak에서는
  외부 플레이어가 호스트에서 실행됩니다.

### 라이브 TV와 IPTV

**라이브 TV**는 **국가**와 **카테고리**별 무료 채널(iptv-org 목록), **즐겨찾기**,
**Pluto TV**, 그리고 내 M3U / M3U8 재생목록 URL, **업로드한 로컬 `.m3u` / `.m3u8`
파일**(*M3U 업로드*), XMLTV EPG(일반 또는 gzip, 파싱하면서 스트리밍하므로 수백 MB에 이르는 여러 날짜의 대용량
편성표도 작동)를 위한 **내 재생목록**을 제공합니다. *스트림 URL 추가*로 어떤 라이브 스트림이든 재생할 수 있습니다. 지역 차단 채널과 시간제 채널은
숨길 수 있습니다. 플레이어에서 라이브 스트림은 타임시프트(*라이브로 이동* / **L**), 채널 서핑(**N / P**,
**PgUp / PgDn**), 채널 편성표(**G**)를 지원합니다. CosmiStream에는 채널 목록이나 제공업체 인증 정보가 포함되어 있지 않습니다.

- **Xtream Codes:** 제공업체의 서버, 사용자 이름, 비밀번호로 로그인합니다. 라이브 채널과
  제공업체 자체 TV 편성표는 API에서 불러옵니다.
- **Stalker / Ministra 포털**(MAG 셋톱박스 미들웨어): 포털 주소와 제공업체에 등록된 MAC 주소로
  로그인합니다. 채널은 장르, 편성표 ID, 로고와 함께 제공됩니다.
- **다시보기(catch-up):** 제공업체가 아카이브를 보관하는 경우, 채널 편성표에 이미 방송된 프로그램이
  **시청**과 함께, 현재 방송 중인 프로그램이 **처음부터**와 함께 표시됩니다. `catchup` /
  `catchup-source` / `catchup-days` 속성이 있는 M3U 재생목록(default, append, shift, Flussonic 모드)과
  제공업체가 아카이브하는 Xtream Codes 채널에서 작동합니다.
- **녹화**(데스크톱 및 Android 휴대폰 / 태블릿):
  - 데스크톱 라이브 플레이어와 각 채널 편성표의 **녹화**(휴대폰에서는 **녹화…**)는 다음을 제공합니다: 현재 방송 중인
    프로그램(끝날 때까지), 다음 프로그램, 30분, 1시간 또는 2시간, 직접 멈출 때까지(최대 6시간),
    또는 **예약…** 메뉴로 원하는 시작 시간과 길이 지정. 예약 녹화는 앱이 실행 중이면 자동으로 시작하고
    멈춥니다.
  - **저장**은 아카이브에서 다시보기 프로그램을 다운로드합니다.
  - **녹화**(데스크톱에서는 라이브 TV 헤더, 휴대폰에서는 소스 사이의 타일)에는 진행 중인 녹화,
    예약된 녹화, 저장된 녹화가 이전 세션의 것까지 표시되며, 중지, 재생, (데스크톱) 삭제를 할 수 있습니다. 녹화가
    진행되는 동안 데스크톱 버튼에 빨간색 **● REC** 개수가 표시됩니다.
  - 일반 스트림은 들어오는 그대로 복사하고, HLS는 최고 화질을 따라가며 AES-128을 복호화합니다.
  - 파일은 데스크톱에서는 `Videos/CosmiStream/Recordings`에, Android 10+에서는 `Movies/CosmiStream`에 저장됩니다.
  - Android TV 앱에는 녹화 기능이 없습니다: H618급 박스에서 테스트했을 때 스크롤이 끊겼기 때문입니다. TV에서는
    다시보기 시청을 계속 지원합니다.

### YouTube

Google 계정 없이 쓰는 LibreTube 스타일의 YouTube 페이지: **구독**(각 채널의 공개 RSS 피드를 로컬에
저장), **인기**, **나중에 볼 동영상**, **기록**, **채널**이 있으며, 채널에서는
NewPipe, LibreTube, Google Takeout의 구독을 가져올 수 있습니다. 동영상은 yt-dlp를 통해 내장 플레이어에서 재생되며, SponsorBlock 구간
건너뛰기, Return YouTube Dislike 수, 선호 화질(설정 → YouTube)을 지원합니다.

### 함께 보기

**Syncplay** 프로토콜로 GNU/Linux, Android, Android TV에서 친구와 영화, 시리즈, 라이브 TV를 동기화해
시청하세요. **함께 보기** 페이지에서 서버(공개 서버 `syncplay.pl:8999` 또는 직접 운영하는 서버), 방 이름(*무작위*로 생성,
*복사*로 공유), 표시 이름, 선택 사항인 비밀번호를 설정하거나, 플레이어의 *함께 보기* 버튼으로
참여하세요. *재생 시 자동 참여*를 켜면 동영상을 시작할 때마다 방에 연결됩니다.
서버가 지원하면(`syncplay.pl`은 지원) 연결이 TLS로 업그레이드되며, **시청 중인 항목 숨기기**는 실제 제목 대신
일반적인 제목을 보냅니다. 전체 URL이나 경로는 절대 공유되지 않고 파일 이름만 공유됩니다.

### 다운로드와 로컬 파일

- **다운로드:** 작품 페이지의 직접 HTTP(S) 스트림과 토렌트, 그리고 Jellyfin 영화 / 에피소드. 다운로드
  페이지에는 진행률, 크기, 속도, 남은 시간, 피어가 표시되며 일시정지 / 이어서 재생, 취소, 파일 삭제, 폴더 열기,
  재생, 토렌트의 경우 *다운로드하면서 재생*을 할 수 있습니다. HTTP 다운로드는 두 개씩 실행되고, 다시 시작한 뒤 이어서 받으며,
  먼저 여유 공간을 확인합니다. *다운로드 후 시드*(설정 → 다운로드, 기본값 꺼짐)는 완료된
  토렌트를 CosmiStream이 종료될 때까지 시드합니다. 파일은 `$XDG_VIDEOS_DIR/CosmiStream`(또는 `~/Videos/CosmiStream`)에 저장됩니다.
- **로컬 파일:** *파일 열기…*(**Ctrl+O**), 드래그 앤 드롭(폴더는
  재생목록으로 재생), *검색 또는 링크 붙여넣기*에 경로나 `file://` URL 붙여넣기, 또는
  `cosmistream /path/movie.mkv`로 MKV / MP4 / WebM / AVI / MOV / TS / FLAC 등을 재생합니다. 동영상 옆에 같은 기본 이름을 가진 자막은 자동으로 불러옵니다. 홈의
  *로컬 파일* 행에는 가장 최근 파일 12개가 이어서 볼 위치와 함께 보관됩니다.

### 애드온, 마켓플레이스, 웹 소스

- **애드온**에는 설치한 Stremio 애드온, 업로드한 Kodi ZIP 애드온(활성화 / 비활성화 / `~/.kodi/addons/`에
  **Kodi에 설치** / 제거), 내장 연동이 나열됩니다. **애드온 추가**는 매니페스트 URL로 Stremio 호환 애드온을
  설치하고, **Kodi ZIP 업로드**는 로컬 Kodi 애드온이나 Kodi 저장소 `.zip` 파일을 가져옵니다.
  CosmiStream은 네이티브 `stremio://` 링크도 지원하므로(GNU/Linux에서는 설정 → 소스 및 애드온에서 원클릭으로
  기본 처리기 등록) 애드온 웹사이트의 *Install* 버튼이 CosmiStream에서 바로 열립니다.
  활성화한 Stremio 애드온의 탐색 가능한 카탈로그는 자동으로 홈에 행으로 표시됩니다.
- **설정 → 마켓플레이스**에서는 [stremio-addons.net](https://stremio-addons.net/)의 커뮤니티 애드온,
  Stremio 공식 컬렉션, **Kodi 공식 Omega 저장소**, 그리고 **업로드한 Kodi 저장소 ZIP**을 둘러볼 수 있습니다:
  검색, 유형 필터(전체, Kodi, 스트림, 카탈로그, 자막, 영화, 시리즈, TV, 애니메이션), 그리드 또는 목록 보기,
  **Kodi ZIP 업로드**, **설치 / 제거**, **구성**(Stremio), **Open on Kodi.tv / Download ZIP**
  (Kodi). 카탈로그는 12시간 동안 캐시됩니다(*새로 고침*으로 다시 불러오기).
- **웹 소스**(애드온 → 웹 소스)는 무료 미디어가 있는 웹사이트를 사용자가 구성할 수 있는 목록입니다: 내장
  항목으로 [IHavenoTV](https://ihavenotv.com/)(다큐멘터리), [Famelack](https://famelack.com/)(라이브 TV,
  라디오, 웹캠), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/),
  [supercartoons.net](https://supercartoons.net/)이 있고, 직접 추가한 HTTPS 소스(*웹 소스 추가*)도 넣을 수 있습니다.
- 선택 사항인 공개 토렌트 인덱스 검색(Bitsearch, BT4G; 설정 → 스트리밍, 데스크톱)은 별도의
  제공자 뒤에 격리되어 있어, 그곳의 오류가 다른 재생에 영향을 주지 않습니다. 결과는 소스 선택기에 별도의 소스로 표시됩니다.

### Jellyfin, Emby & Silo

같은 연동이 **Jellyfin**, **Emby**, **Silo** 서버에서 작동합니다(모두 Jellyfin의 API를 공유하며, 서버
유형은 `/System/Info/Public`으로 감지하고 Emby의 `/emby` 기본 경로도 처리합니다). 데스크톱에서는 **설정 →
연동 → Jellyfin / Emby / Silo Server**, Android에서는 **설정 → Jellyfin / Emby / Silo**에서 로그인하세요(`192.168.1.10:8096` 같은
LAN 주소도 작동하며, 붙여넣은 `/web/…` URL은 잘라 냅니다). 홈에는 서버의 *계속 보기*, *다음 볼 항목*, *최신* 행이 표시되고, 라이브러리에는 서버의 라이브러리가 나열됩니다.
재생은 직접 재생을 사용하며(인증 헤더는 명령줄이 아닌 IPC로 mpv에 전달), 실패하면 서버의
HLS 트랜스코딩으로 대체하고, 재생 위치와 트랙 선택을 유지하는 화질 메뉴(Original, 20 … 1 Mbps)와
외부 자막, 이어서 재생, 진행 상황 보고, 다음 볼 항목을 제공합니다. 음악은 오디오 대기열로 재생되고, 사진은
전체 화면 뷰어로 열리며, 도서는 다운로드한 뒤 기본 앱으로 엽니다. 액세스 토큰만 저장되며
(`jellyfin.properties`, mode 600) 비밀번호는 절대 저장되지 않습니다.

### Trakt와 시청 트래커

모든 시청 트래커는 **설정 → 트래커**에 모여 있으며, 통합된 **지금 모두 동기화** 개요를 제공합니다. 동기화된
기록은 라이브러리에 바로 합쳐지고, 재생은 연결된 모든 트래커로 스크로블됩니다:

- **Trakt:** 로그인하면 브라우저에서 trakt.tv가 열립니다(PKCE, 시크릿 불필요, Android TV에서는 QR / 코드 방식).
  그곳에서 CosmiStream을 승인하고 돌아오세요. 각 기능을 개별적으로 켜거나 끌 수 있습니다: **스크로블링**(애드온 스트림, 다운로드,
  Jellyfin의 재생 / 일시정지 / 정지), **시청 기록**(양방향, 시청한 모든 작품이
  라이브러리에 표시), **워치리스트 및 라이브러리**(양방향), **홈에 다음 볼 항목 표시**. 직접 만든
  Trakt API 앱을 등록할 수도 있습니다. CosmiStream은 Trakt를 사용하지만 Trakt의 보증이나 인증을 받지 않았습니다.
- **FOSS 및 자체 호스팅 트래커:** **MediaTracker**(MIT — 전체 기록, 워치리스트 및 시청 기록 전송), **Ryot**
  (GPL-3.0 — Jellyfin sink 웹훅 스크로블링 + 선택적 GraphQL 기록 가져오기), **Yamtrack**(AGPL-3.0 — Jellyfin
  웹훅 스크로블링), **Watcharr**(MIT — JWT 인증 + 시청함/계획됨 가져오기), **Custom Scrobble Webhook**
  (Home Assistant, n8n 또는 모든 자체 호스팅 수신기를 위한 Jellyfin Webhook 또는 CosmiStream JSON).
- **클라우드 트래커:** **Letterboxd**(사용자 이름으로 공개 다이어리 RSS 동기화 + 데스크톱에서 `watched.csv`,
  `diary.csv`, `watchlist.csv` CSV 가져오기), **Simkl**(PIN OAuth / 토큰, 영화, TV 및 애니메이션 기록,
  워치리스트 및 스크로블링), **MDBList**(개인 API 키, 시청 기록 및 워치리스트 동기화).
- **애니메이션: AniList와 MyAnimeList:** **설정 → 트래커 → 애니메이션**에서 로그인하세요. 브라우저가
  CosmiStream으로 돌아오거나, 브라우저에 표시된 주소를 붙여넣으면 됩니다. 애니메이션 에피소드나 영화를 80 % 시청하면
  목록의 진행 상황이 올라가며(내려가지는 않음), 마지막 에피소드를 보면 완료로 표시됩니다. CosmiStream은
  공개 [ARM](https://arm.haglund.dev) 매핑에서 작품의 IMDb ID를 조회해 올바른 항목을 찾습니다.
  애니메이션이 아닌 작품은 그곳에 항목이 없으므로 아무것도 전송되지 않습니다.

인증 정보는 비공개로 저장됩니다(데스크톱에서는 `trakt.properties` / `trackers.properties` / `anime-tracking.properties`, mode 600,
Android 백업에서는 제외).

### 설정 참조

설정에는 프로필 헤더, **설정 검색** 상자(Enter를 누르면 첫 번째 결과가 열림)와 다음 섹션이 있습니다:

| 그룹 | 섹션 | 내용 |
| --- | --- | --- |
| 환경설정 | **인터페이스** | 앱 언어(14개 언어 중 기기에서 자동 감지), UI 모드(데스크톱 / TV 10피트), 인터페이스 확대/축소, 텍스트 크기, 탐색 레이아웃(사이드 레일 / 상단 바), CosmiStream 제목 표시줄(GNU/Linux, BSD, GNU/Hurd, 다시 시작 후 적용), 개인정보 보호 |
| | **플레이어** | 동영상 플레이어 선택과 창(X11/XWayland 임베드, 네이티브 Wayland HDR/VRR 또는 별도 창), 재생 토글(서라운드 사운드, 하드웨어 디코딩, 최소화 시 일시정지), 데스크톱 앱 옵션, 구간 건너뛰기(인트로/지난 줄거리/엔딩 크레딧), 다음 볼 항목 카운트다운, HDR 정책, 컨트롤 스타일, GLSL 업스케일링 셰이더와 VapourSynth(`.vpy`) |
| | **스트리밍** | 캐시 크기, libtorrent 피어 프로필(Default / Soft / Fast / Ultra Fast / Custom), 라우터 포트 매핑, 트랜스코딩 프로필, Stremio 스트리밍 서버 상태 확인 |
| | **자막** | 선호 언어, 자동 불러오기, 자막 소스 |
| | **메타데이터** | 소스(Cinemeta, 키가 있으면 TMDB), 언어(기본값은 기기 로캘), API 키 |
| | **동기화 및 평점** | 평점 소스(MDBList, 에피소드 평점), 트래커 바로가기 |
| 연동 | **소스 및 애드온** | 연결된 제공자 개요, `stremio://` 기본 처리기 등록, 애드온 관리자 |
| | **Jellyfin** · **트래커** · **YouTube** | Jellyfin, Trakt + FOSS/클라우드 트래커, YouTube의 로그인 및 옵션 |
| 이 기기 | **다운로드** | 다운로드 폴더, 시딩, 로컬 파일 기록 |
| | **정보** | 버전, 업데이트 확인, 자동 백업, 내보내기 / 복원, 소스 코드 및 피드백 |
| 계정 | **프로필 관리** | 프로필 타일(전환 / 편집), 프로필 추가, 이름과 사진, 프로필 선택기 |
| CosmiStream | **테마** | 내장 테마 10가지, 사용자 지정 테마, JSON 가져오기 / 내보내기 |
| | **마켓플레이스** | 커뮤니티 애드온 카탈로그 |

**인터페이스 확대/축소와 텍스트 크기.** X11의 Java는 창 전체를 정수 배율로만 확대할 수 있으므로, CosmiStream이 직접
배율을 조정합니다. **인터페이스 확대/축소**(80–200 %)는 텍스트, 아이콘, 간격의 크기를 조정합니다. **자동**은 데스크톱 배율(예:
KDE Plasma가 150 %이면 135 %)이나 화면 해상도를 따릅니다. **텍스트 크기**(100–175 %)는 확대/축소에 더해
텍스트를 더 크게 만듭니다. 둘 다 다시 시작한 뒤 적용됩니다.

**프로필과 사진.** 각 프로필은 내장 사진, 내 사진(정사각형으로 자르기) 또는 색상 위의 이니셜을 사용할 수
있습니다. 프로필은 이 기기에만 저장됩니다.

**테마.** Event Horizon(기본값), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian, Cosmic Light, 그리고 직접 만든 테마(JSON 팔레트 만들기, 가져오기, 내보내기).

**메타데이터.** 제목, 줄거리, 아트워크는 Cinemeta(metahub 포스터 및 배경 이미지 포함)에서 가져옵니다. TMDB
키가 있으면 TMDB가 메타데이터 언어로 사진이 포함된 전체 출연진, 예고편, 인물 소개를 추가합니다. MDBList(키 필요)와
Rotten Tomatoes는 IMDb / RT / Metacritic 평점을 추가합니다.

**백업 및 복원과 파일 선택기.** 설정 → 정보에서 프로필, 라이브러리, 시청 상태, 테마, 애드온,
설정을 포터블 JSON 파일로 내보내고, 데스크톱이나 Android에서 만든 백업을 복원하며, 최대 다섯 개의 자동
로컬 스냅샷(매일, 매주 또는 시작할 때마다)을 보관합니다. 0.3.7부터 백업에는 **CloudStream 저장소와
플러그인** 및 **Kodi 애드온**도 포함됩니다(16 MB 이하의 ZIP은 포함되고, 저장소에서 설치한 더 큰 것은 다시 다운로드됩니다).
애드온은 코드를 실행하므로, 복원할 때 모든 플러그인과 애드온이 다운로드 호스트와 함께 나열되며 체크를 유지한
항목만 설치됩니다. 명령이나 스크립트를 실행하는 설정(사용자 지정 플레이어 명령, VapourSynth 스크립트)은 절대
복원되지 않습니다. 백업에는 애드온 URL(debrid 키가 포함된 경우가 많음)과 IPTV 로그인 정보가 들어 있으므로 비공개로 보관하세요. 데스크톱의 파일 열기 / 저장 / 업로드 대화 상자는 시스템의 것을 사용합니다(Linux, BSD, Flatpak에서는 XDG 데스크톱 포털,
Windows와 macOS에서는 기본 대화 상자). TV 모드이거나 포털이 없으면 CosmiStream의 테마 대응 선택기(위치 사이드바, 실시간 필터 검색, 드래그 앤 드롭)를 사용합니다. Android에서는 CosmiStream이 가능하면 시스템 파일 선택기를 사용하고,
로컬 선택기가 없는 Android TV 박스와 최소 구성 기기에서는 자동으로 자체 내장 파일 선택기(위치, USB/SD 저장소,
MediaStore 접근 지원)로 대체합니다.

## Android 및 Android TV

**Android 8.0(API 26) 이상**이 필요합니다(libVLC 자동 대체가 있는 임베드 libmpv를 사용합니다).
설정 → 재생 → *플레이어 엔진*에서 모든
동영상을 [Just Player](https://github.com/moneytoo/Player)로 넘길 수도 있으며, 호환 기기에서 Dolby Vision을 보기에 좋은 선택입니다
(프로파일 7 파일은 향상 레이어 없이 프로파일 8.1로 재생되며, 결과는 기기 하드웨어에 따라 다릅니다).
CosmiStream은 제목, 시작 위치, 스트림을 전달하고(요청 헤더가 필요하면 로컬 릴레이를 거침) 정지 위치를
다시 읽어 오므로, 이어서 재생, 시청함 표시, 계속 보기가 계속 작동합니다. 플레이어의 *공유 및 캐스트*
시트에도 *Just Player에서 열기*로 들어 있습니다.

**앱 안에서 Dolby Vision 및 HDR10+.** DV / HDR10+ 스트림은 CosmiStream 자체 플레이어에서 재생됩니다(같은 컨트롤, 트랙,
이어서 재생, 인트로 건너뛰기, 다음 볼 항목). 데스크톱에서는 libplacebo(`gpu-next`)를 쓰는 mpv가 엔진이며, Dolby
Vision RPU(프로파일 5 IPT 리셰이핑, 전체 향상 레이어가 있는 프로파일 7, 프로파일 8)와 HDR10+ 메타데이터를 적용하고
프레임별 동적 톤 매핑을 수행합니다. Dolby Vision은 스트림 이름과 파일 자체에서 인식합니다(mpv가 DoVi
프로파일을 보고하며, 플레이어의 스트림 패널에 표시됩니다). 설정 → 플레이어 → *Dolby Vision 및 HDR10+ 모드*로 끌 수 있습니다.
Flatpak에는 FFmpeg 9.1과 libplacebo가 포함된 mpv 0.42가 번들되어 있고, AppImage는 시스템의 mpv를 사용합니다(Dolby Vision에는
0.36+ 필요). Android에서는 앱 내 ExoPlayer(Media3) 엔진이 기기의 하드웨어 Dolby Vision 디코더를 사용하거나,
Just Player를 외부 앱으로 사용할 수 있습니다.

Android 앱도 같은 기능을 갖추고 있습니다: 홈(**설치한 애드온 카탈로그 행** 포함), 탐색, 라이브러리
(Trakt 및 트래커 전체 시청 기록을 보여 주는 `All | History | Watchlist` 필터 포함), 캘린더, 스트림이 있는
작품 페이지, mpv/libVLC 플레이어(트랙, 온라인 자막, 인트로 / 지난 줄거리 / 엔딩 크레딧 건너뛰기, 다음 볼 항목 카운트다운,
SponsorBlock, HDR 정책, **18가지 GLSL 업스케일링 셰이더 전체** — NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS,
Anime4K, FSRCNNX — 및 Stremio 스타일 애니메이션 토렌트 버퍼링), Stremio 호환 애드온(네이티브
`stremio://` 링크 처리 포함), **CloudStream 저장소 및 `.cs3` 플러그인**(WebView Cloudflare 해결과 SNI 우회를 갖추고
DexClassLoader로 네이티브 실행), **커뮤니티 및 Kodi 마켓플레이스**와 **Kodi ZIP 업로드**,
토렌트(**설정 → 스트리밍**의 서버 상태, 캐시 크기, 토렌트 프로필, 트랜스코딩 옵션 포함),
Jellyfin, 라이브 TV(**로컬 M3U/M3U8 및 XMLTV EPG 업로드** 포함)와 Pluto TV, 공식 YouTube 에피소드(
NewPipeExtractor 사용)와 YouTube 페이지, 통합된 **설정 → 트래커**(Trakt, MediaTracker, Ryot, Yamtrack,
Watcharr, Custom Webhook, Letterboxd, Simkl, MDBList), 함께 보기, 14개 언어에 걸친 기기 언어 자동 감지,
로컬 시스템 선택기가 없는 기기를 위한 내장 Android 파일 선택기 대체, 내장 사진을 쓰는 프로필,
백업, **소스**(웹 소스). 설정은 데스크톱과 마찬가지로 검색, 그룹화된 카드, 태블릿과 TV에서의
2단 분할 화면을 제공합니다. Android TV는 전용 **시네마 TV UI**(**홈**, **탐색**, **다큐멘터리**, **극장**,
**만화**, **프랜차이즈**, **라이브 TV**, **라이브러리**, **설정**의 아이콘과 레이블이 있는 왼쪽 레일,
Stremio 스타일의 이중 대비 포커스 링,
실시간 포커스 미리보기가 있는 전체 화면 히어로, 오늘의 TOP 10 행, 깔끔한 2줄 캡션의 16:9 계속 보기
카드)를 사용하고, **CosmiStream 홈 화면 채널**과 **Play Next**("Sıradakine geç") 계속 보기
항목을 Android TV 런처에 직접 게시하며,
[자체 호스팅 알림 서버](#자체-호스팅-알림-서버-새-에피소드-및-출시)의 출시 알림을 위해 **UnifiedPush** 배포자(**Sunup**,
ntfy, NextPush)에 깔끔하게 등록됩니다. Google 서비스는 필요하지 않습니다.

### CosmiStream TV (Android TV 앱)

**CosmiStream TV**는 같은 앱의 별도 APK로, Android TV / Google TV 박스와 스마트 TV용으로 빌드되었습니다
(`app.cosmistream.android.tv`이므로 휴대폰 앱과 나란히 설치되며 설정도 따로 유지됩니다).
[Barış의 F-Droid 저장소](#설치), [Obtainium](#설치) 또는 릴리스 페이지에서 받으세요(64비트 박스용 `CosmiStream-TV-<version>-arm64.apk`,
오래된 32비트 박스용 `…-armv7.apk`, Intel 박스용 `…-x86_64.apk` / `…-x86.apk`). 앱 내
업데이터는 항상 박스 자체 프로세서에 맞는 TV APK만 설치합니다. 휴대폰 앱과 다른 점은 다음과 같습니다:

- **항상 10피트 TV 레이아웃**을 어떤 기기에서든 사용하며, 위에서 설명한 D-pad 레일을 갖춥니다.
- **TV 방식의 화질.** *설정 → 비디오 및 HDR 파이프라인 → TV 화면 처리*(기본값 켜짐)는 모든
  동영상을 TV 자체 하드웨어 디코더를 거쳐 비디오 플레인으로 바로 재생하므로, TV의 화질 프로세서가
  최대한으로 작동합니다: **Sony Cognitive Processor XR / X1**(XR 업스케일링, XR Contrast, XR Motion Clarity),
  LG α, Samsung, Philips, TCL 등. 이때는 GLSL 셰이더를 사용하지 않습니다. 파일을 이 방식으로 재생할 수 없으면
  플레이어가 자동으로 mpv / libVLC로 대체합니다. 라이브 TV 채널은 mpv를 그대로 사용합니다(IPTV 형식, 빠른 채널 전환).
- **네이티브 HDR.** HDR10, HLG, Dolby Vision, HDR10+는 스트림 자체 메타데이터로 TV를 HDR 모드로 전환합니다.
  YouTube HDR 동영상(VP9.2 / 10비트 AV1)도 포함되며, 이는 화면이 HDR을 보고할 때만 선택됩니다.
  SDR 화면이거나 *HDR 협상 정책*이 TONE_MAP / FORCE_SDR로 설정된 경우 mpv가 HDR을 톤 매핑합니다. (휴대폰
  앱은 정책이 PASSTHROUGH일 때만 이렇게 하며, AUTO에서는 mpv와 셰이더를 유지합니다.)
- **프레임 레이트 맞추기**(기본값 켜짐): 화면이 동영상의 프레임 레이트(23.976 / 24 / 25 / 50 /
  59.94 / 60 Hz)로 전환되므로 영화가 3:2 저더 없이 재생됩니다. 플레이어가 닫히면 원래 모드로 돌아갑니다.
- **더 빠른 토렌트:** 기본값이 *Fast* 피어 프로필이며, 토렌트 스트리밍 중에는 Wi-Fi를 고성능 / 저지연
  모드로 유지합니다(TV 박스는 Wi-Fi 전력을 공격적으로 절약합니다). 유선 연결, 그리고 라우터가
  허용한다면 *설정 → 스트리밍 → 라우터 포트 열기*가 가장 도움이 됩니다.
- **독자적인 런처 연동:** 홈 화면 채널, Play Next, 라이브 채널 타일은 같은 기기에 휴대폰 앱이 설치되어
  있어도 항상 CosmiStream TV를 엽니다.
- **리모컨에 친화적인 파일 선택기:** M3U / XMLTV 파일, 애드온 ZIP, 백업, 사진을 열 때는 터치 중심의 시스템
  선택기 대신 항상 CosmiStream의 D-pad 선택기(USB 드라이브, Download, Movies…)를 사용합니다.
- **저사양 박스에서도 가볍게:** 화면에 보이는 카드만 만드는 행으로 구성된 leanback 홈, 16비트 아트워크, 배너
  애니메이션이나 시간에 따른 배경 이미지 교체 없음, 박스 RAM에 맞춘 재생 버퍼, 동영상에 필요할 때만 시작하고
  UI 스레드 밖에서 종료하는 mpv(동영상이나 앱을 떠날 때 멈춤 없음), 박스가 하드웨어로 디코딩할 수 있는
  형식으로 제한한 YouTube 형식(VP9 / AV1이 없는 박스에서는 H.264). TV 앱에는 다운로드와 라이브 TV
  녹화가 없으며(둘 다 휴대폰 / 태블릿 기능), 다시보기 시청은 작동합니다.
- **메인 플레이어에서 YouTube:** YouTube 동영상, 예고편, YouTube 라이브 채널이 CosmiStream 자체
  플레이어에서 이어서 재생 및 SponsorBlock과 함께 열립니다.
- **최신 상태를 유지하는 런처 채널:** 인기 / 공개 예정 / 라이브러리 채널, 그리고 즐겨찾기한 채널
  (iptv-org, Famelack, Pluto TV…)을 로고와 함께 모은 **라이브 TV** 채널은 타일에 포커스하면 해당 채널을
  실시간으로 재생합니다. 채널은 *설정 → 테마 → 앱 아이콘*에서 고른 앱 아이콘을 사용합니다.

## 파일과 개인정보 보호

CosmiStream에는 계정, 광고, 분석, 원격 측정이 없습니다. GNU/Linux에서는 모든 데이터가
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/`에 저장됩니다(Flatpak은 자체 샌드박스 구성 디렉터리를 사용):

| 파일 / 폴더 | 내용 |
| --- | --- |
| `profiles.txt`, `avatars/` | 프로필 이름과 프로필 사진 |
| `playback.properties` | 앱 및 플레이어 설정(`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | 라이브러리와 시청함 표시 |
| `addons.txt`, `addons/` | 설치한 Stremio 애드온과 캐시된 매니페스트 |
| `kodi-addons.json`, `kodi-addons/` | 업로드한 Kodi 애드온 및 저장소 ZIP 아카이브 |
| `trakt.properties`, `trakt_state.json` | Trakt 토큰(mode 600)과 동기화 / 기록 상태 |
| `trackers.properties`, `trackers_state.json` | 대체 트래커 토큰 / 키(mode 600)와 캐시된 기록 |
| `jellyfin.properties` | Jellyfin 서버와 액세스 토큰(mode 600) |
| `youtube.json` | YouTube 구독, 나중에 볼 동영상, 기록 |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | 라이브 TV 즐겨찾기와 업로드한 M3U 재생목록 |
| `web_sources.txt` | 내 웹 소스 |
| `downloads.json`, `local_media.json` | 다운로드 목록과 로컬 파일 기록 |
| `themes/` | 사용자 지정 테마 |
| `backups/` | 자동 백업 |
| `marketplace-*.json`, `marketplace-kodi.xml` | 마켓플레이스 카탈로그 캐시(Stremio 및 Kodi) |

데스크톱에서 구성 폴더는 사용자 전용(mode 700)이며, 키나 토큰이 들어 있는 파일은 mode 600입니다.
Android에서는 애드온 URL, IPTV 로그인 정보, 함께 보기 비밀번호가 Android 클라우드 백업과
기기 간 전송에서 제외되며, 로그 메시지에서 토큰이 제거됩니다.

사용하는 네트워크 서비스: Cinemeta / metahub(제목과 아트워크), 설치한 애드온, 마켓플레이스를 열 때의 마켓플레이스 카탈로그
(stremio-addons.net, api.strem.io, mirrors.kodi.tv 및 업로드한 Kodi 저장소), 키를 추가한 경우 TMDB / MDBList,
Wikidata와 Wikipedia(프랜차이즈, 요약, 제목), Wikimedia Commons(프랜차이즈
로고), 동영상 사이트 소스와 팬 제작물을 위한 Internet Archive, Odysee, PeerTube, BitChute 및 기타 동영상 사이트,
TMDB 키가 없을 때 시즌 포스터를 위한 TVmaze(설정 → 메타데이터 →
*시즌 포스터*), 건너뛰기 타임스탬프를 위한 IntroDB / AniSkip / ani.zip / TheIntroDB, 토렌트 인덱스 검색을 켠 경우
Bitsearch / BT4G, Trakt(평점, 댓글, 관련 작품; 계정은 로그인한 경우에만),
연결한 대체 시청 트래커(MediaTracker, Ryot, Yamtrack, Watcharr, Letterboxd
RSS, Simkl, MDBList 또는 사용자 지정 웹훅), YouTube(yt-dlp / NewPipeExtractor 사용), SponsorBlock, 자막 애드온,
라이브 TV를 위한 iptv-org와 Pluto TV, 업데이트 확인을 위한 CodeFloe, 함께 보기에 선택한 Syncplay 서버,
그리고 토렌트를 스트리밍할 때의 BitTorrent 피어. 토렌트 피어에게는 IP 주소가 보이며(VPN 사용 권장),
UPnP / NAT-PMP 라우터 포트 매핑은 직접 켜지 않는 한 꺼져 있습니다(설정 → 스트리밍 → 라우터 포트 열기).

작품 페이지는 시리즈의 원래 제목, 스트리밍 서비스, 에피소드 줄거리를 TVmaze에, 자체 시리즈의 줄거리를 tabii에, 무대 공연을 National Theatre at Home, Marquee TV,
Globe Player 카탈로그에 요청합니다. 스트리밍 서비스 로고는 각 서비스의 사이트 또는 TMDB에서 불러옵니다.

## 보안

- **애드온 샌드박스:** 데스크톱에서 CloudStream `.cs3` 플러그인은 앱 밖에서 저장소마다 하나의 워커 프로세스(동시에 최대 4개)로,
  Kodi 애드온은 각각 별도의 Python 프로세스로 실행됩니다. 인터넷에는 접근할 수 있으며, 반환하는 모든 것(스트림 URL, 헤더, 자막)은
  검증됩니다. 작동하는 샌드박스가 없으면 실행되지 않습니다. 설정 → 애드온 → **플러그인 샌드박스**에서 현재 모드를 확인할 수
  있습니다.
  - **GNU/Linux:** **bubblewrap**이 홈 폴더, CosmiStream의 토큰, D-Bus, 디스플레이를 숨기고, x86_64와 ARM64에서는 seccomp 필터가
    Unix 소켓도 차단합니다. 변환된 플러그인 코드는 플러그인에게 읽기 전용입니다.
  - **Flatpak:** 같은 seccomp 필터를 쓰는 `flatpak-spawn --sandbox` 하위 샌드박스.
  - **Windows:** AppContainer(인터넷만 가능, 파일 접근 불가)와 프로세스 수 및 메모리를 제한하는 작업 개체(job object).
  - **macOS:** 파일, 키체인, CosmiStream의 토큰에 접근할 수 없는 `sandbox-exec` 프로필.
  - CI는 Windows와 macOS에서 앱의 샌드박스 자체 테스트를 실행합니다. 이 두 샌드박스는 그 밖에는 거의 사용되지 않았습니다.
  - **BSD 및 GNU/Hurd:** 샌드박스가 없으므로 애드온은 실행되지 않습니다.
- **Android의 애드온:** CloudStream 플러그인은 권한도 네트워크도 없는 격리된 프로세스에서 실행됩니다(연결은 앱이 대신합니다). Kodi
  애드온은 보안이 강화되어 있지만, 계정을 포함해 CosmiStream이 접근할 수 있는 모든 것에 접근할 수 있다고 생각하고 신뢰하는 것만
  설치하세요.
- **애드온 신뢰:** CloudStream 저장소를 추가하거나 Kodi ZIP을 설치할 때 한 번 확인을 요청하고, 플러그인은
  HTTPS로만 다운로드되며, 설치된 각 `.cs3`는 SHA-256으로 고정되어 불러오기 전에 확인됩니다. Kodi
  애드온 의존성은 설치하기 전에 승인을 받도록 나열됩니다.
- **서명된 업데이트:** 모든 릴리스에는 `SHA256SUMS`와 `SHA256SUMS.sig`(Ed25519)가 포함됩니다. 데스크톱 업데이터는
  앱에 내장된 공개 키로 둘 다 확인하며, Android 업데이트는 APK 서명 키로 보호됩니다.
- **네트워크:** 애드온은 요청을 로컬 네트워크로 리디렉션할 수 없고, Jellyfin과 Kodi 인증 정보는 리디렉션을
  따라가지 않으며, 마그넷 링크와 다른 앱에서 온 링크는 재생 전에 확인을 요청하고, mpv는 항상 TLS 인증서를 검증합니다.
- **신고:** 보안 문제는 CodeFloe 또는 GitHub 저장소를 통해 비공개로 신고해 주세요.

## 소스에서 빌드하기

### 데스크톱 (GNU/Linux; 같은 jar가 모든 데스크톱 시스템에서 실행됨)

**JDK 17+** 및 **Gradle**(공유 `:core` 모듈용)이 필요합니다:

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

다른 시스템용으로는 jar를 `dist/desktop-jars/`에 복사한 뒤 `packaging/build-jpackage.sh windows`(Windows에서
JDK 17+와 7-Zip 필요) 또는 `packaging/build-jpackage.sh macos`(macOS에서)를 실행하거나, BSD / GNU/Hurd tarball용으로
`packaging/build-portable.sh`를 실행하세요. `packaging/natives/README.md`에 FreeBSD 및 GNU/Hurd libtorrent 빌드 설명이 있습니다.

`desktop/cloudstream-bridge/build.sh`는 데스크톱 앱이 CloudStream `.cs3`
플러그인(자체 검색, 에피소드 조회, `loadLinks`, 추출기)을 실행할 수 있게 해 주는 작은 어댑터 jar를 빌드하므로, 플러그인의 스트림이
소스 패널에서 바로 재생됩니다. 어댑터가 사용하는 플러그인 런타임(CloudStream의 JVM 라이브러리, Kotlin, OkHttp, Jsoup, dex2jar, ~24 MB,
`desktop/src/main/resources/cloudstream/runtime.lock`에서 SHA-256으로 고정)은 CloudStream 플러그인을 처음
사용할 때 앱이 다운로드합니다. 어댑터가 없으면 앱은 단순한 페이지 스크레이퍼로 대체합니다. CloudStream
요청은 TLS ClientHello를 분할하므로 ISP의 호스트 이름(SNI) 필터링으로 연결이 끊기지 않습니다. 끄려면
`COSMISTREAM_SNI_BYPASS=0`을 설정하세요. 플러그인의 마그넷 / `.torrent` 링크는 Torrentio의 링크처럼 스트리밍되고
다운로드됩니다. Cloudflare 확인이 걸린 사이트는 설치된 Chromium 계열 브라우저(Chromium,
Chrome, Brave, Edge, Vivaldi 또는 `COSMISTREAM_BROWSER`)에서 자체 CosmiStream 프로필로 열립니다. 창은 확인에
클릭이 필요할 때만 화면에 나타나며, 그 결과로 얻은 clearance 쿠키는 해당 사이트에 재사용됩니다.

Android에서는 설정 → 소스 및 애드온 → CloudStream 플러그인에서 저장소를 추가하고 `.cs3` 플러그인을 설치하며,
플러그인은 번들된 CloudStream 라이브러리를 대상으로 네이티브(DexClassLoader)로 실행됩니다. Cloudflare 확인에는 WebView를 사용합니다.

실행기는 `--add-exports=java.desktop/sun.awt`와 `--add-opens=java.desktop/sun.awt.X11`을 전달하므로 X11/XWayland에서
mpv를 창 안에 임베드할 수 있습니다(X11 창 ID 사용). 네이티브 Wayland 모드(설정 → 플레이어 → 동영상
창, 또는 순수 Wayland 세션에서 자동 대체)는 X11 창 ID 없이 JSON IPC로 mpv를 Wayland에서 직접
실행합니다.

- **AppImage:** `packaging/build-appimage.sh`(AppImageKit `appimagetool` 사용, AppDir은
  `dist/CosmiStream.AppDir`에 생성됨).
- **Flatpak:** `packaging/build-flatpak.sh`(OpenJDK 17 확장이 있는 Freedesktop 26.08 런타임, 매니페스트는
  `packaging/flatpak/`에 있음).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

릴리스 서명은 환경 변수에서 `COSMISTREAM_KEYSTORE`(경로), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS`,
`COSMISTREAM_KEY_PASSWORD`를 읽습니다. 이 값이 없으면 릴리스 APK는 디버그 키로 서명됩니다. R8 keep
규칙은 `android-app/proguard-rules.pro`에 있습니다.

## 자체 호스팅 알림 서버 (새 에피소드 및 출시)

`notifier/`는 선택 사항인 자체 호스팅 서비스(Java 17, 서드파티 의존성 없음, GPLv3)로, Cinemeta 출시 데이터를 사용해
팔로우 중인 시리즈의 새 에피소드와 팔로우 중인 영화의 공개 예정 및 출시 소식을 Android 앱에
**UnifiedPush** 알림으로 보냅니다. 메시지는 표준 WebPush(RFC 8291 암호화,
VAPID 서명)이므로 ntfy 같은 모든 UnifiedPush 배포자에서 작동합니다.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

TLS 리버스 프록시 뒤에 두고, 앱에 그 URL과 토큰을 입력하세요. 각 기기는 자체 무작위 키도 등록하므로,
다른 토큰 보유자가 해당 기기의 구독을 변경하거나 삭제할 수 없습니다. 푸시 엔드포인트는 공개 HTTPS
호스트여야 하며, `/test`에는 요청 빈도 제한이 있습니다. 구성, HTTP API, 페이로드 형식은
[`notifier/README.md`](notifier/README.md)를 참조하세요.

## 자동 빌드와 릴리스

`.github/workflows/build.yml`은 푸시와 풀 리퀘스트마다 R8로 축소한 Android 릴리스 APK(ABI별 하나와 유니버설 APK),
GNU/Linux AppImage, Flatpak 번들, Windows 설치 프로그램과 zip, macOS 디스크 이미지, BSD / GNU/Hurd
포터블 tarball, Tizen 및 webOS TV 패키지, 알림 서버 jar(그리고 컨테이너 이미지 스모크 빌드)를
빌드합니다. CI에서는 저장소 시크릿 `COSMISTREAM_KEYSTORE_B64`(base64 키스토어)와 위의 서명
시크릿 세 개를 설정하세요. R8 매핑 파일은 크래시 트레이스 난독화 해제를 위해 아티팩트로 업로드됩니다. 모든 액션은
커밋 SHA로 고정되며, appimagetool과 AppImage 런타임은 고정되고 체크섬이 검증됩니다.

`v*`에 맞는 태그는 `COSMISTREAM_UPDATE_SIGNING_KEY` 시크릿(Ed25519, PKCS#8 PEM, 없으면
릴리스가 실패함)으로 `SHA256SUMS` 파일에 서명하고, 그 파일과 `SHA256SUMS.sig`, 아티팩트를 GitHub Release에 게시하며,
같은 작업이 `packaging/forgejo-release.sh`를 통해 이를 해당 [CodeFloe 릴리스](https://codefloe.com/BarisBayraktar/CosmiStream/releases)(Obtainium과
Barış의 F-Droid 저장소의 소스)로 미러링하고, 필요하면 릴리스를 생성합니다. CodeFloe의 첨부 파일 할당량을 넉넉히
지키기 위해, 주요 에셋(ARM APK, AppImage, Flatpak, 알림 서버 jar)은 최신 3개 릴리스에 대해서만 CodeFloe에
직접 업로드하고, 더 큰 유니버설 및 x86/x86_64 APK와 오래되거나 대체된 릴리스의 첨부 파일은
GitHub Release를 가리키는 Forgejo 외부 릴리스 에셋으로 연결합니다.
`-suffix`가 붙은 태그(예: `v0.2.0-beta.1`)는 사전 릴리스가 됩니다. 모든 빌드는 GitHub 러너에서만
이루어지며, CodeFloe의 Actions가 워크플로를 가져가면 작업이 스스로 건너뜁니다. 미러링 단계에는
`CODEFLOE_TOKEN` 시크릿(저장소 쓰기 권한이 있는 CodeFloe 액세스 토큰)이 필요하며, 릴리스 서명 시크릿이
없으면 게시를 거부하므로 디버그 키로 서명된 APK가 CodeFloe에 올라가는 일은 없습니다.

## 테스트 현황

0.7 기준으로 무엇을 어떻게 확인하는지 정리합니다.
[설치](#설치)의 "실험적"은 해당 플랫폼이 CI에서 빌드되고 확인되지만 실제 기기에서는 거의 사용되지 않았다는 뜻입니다.

**모든 푸시마다 CI에서 확인**(GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| 패키지 | 자동 확인 |
|---|---|
| Android 및 Android TV APK | core 단위 테스트(`:core:jvmTest`), R8 릴리스 빌드 |
| GNU/Linux AppImage 및 Flatpak | core 단위 테스트, 빌드 |
| Windows `.msi` 및 `.zip` | 빌드만(아직 시작 확인 없음); 플러그인 샌드박스 자체 테스트 |
| macOS `.dmg`, Apple Silicon 및 Intel | `.dmg`의 앱이 시작되어 크래시 보고서 없이 45초 동안 계속 실행되는지 스크린샷과 함께 확인(Apple Silicon 쪽은 프로필 화면, macOS 메뉴 막대의 메뉴, 테마 제목 표시줄이 보임), 번들된 libtorrent4j 라이브러리가 로드되고 토렌트 세션이 15초 동안 실행되는지 확인, 실행기와 Java 런타임이 `.dmg`의 CPU용인지 확인; 플러그인 샌드박스 자체 테스트 |
| Intel macOS libtorrent4j 라이브러리 | libtorrent4j v2.1.0-35 소스로 빌드, 내보낸 JNI 함수를 업스트림과 비교, 네이티브 및 Java 스모크 테스트, 시스템 라이브러리에만 링크 |
| Samsung Tizen / LG webOS 앱 | JavaScript 검사 |
| 자체 호스팅 알림 서버 | 단위 테스트 |
| FreeBSD / GNU/Hurd 토렌트 라이브러리(릴리스 태그) | VM에서 빌드, 네이티브 스모크 테스트, FreeBSD에서 Java 스모크 테스트 |
| 릴리스 | `SHA256SUMS`에 서명하고 앱의 업데이트 키로 서명 검증 |

**직접 사용해 본 환경:**

- GNU/Linux(X11 및 Wayland의 KDE Plasma): AppImage와 Flatpak, 앱 자체 제목 표시줄과
  Plasma 패널의 전역 메뉴 포함.
- Android: 휴대폰, 태블릿, Android TV 박스(Allwinner H618: 잘 작동하며 가끔 조금 느림),
  가상 머신에서 APK.
- Windows: 가상 머신에서 `.msi` 설치 프로그램(포터블 `.zip`은 아직), 앱 자체 제목
  표시줄 포함.
- Samsung Tizen / LG webOS 앱: 데스크톱 브라우저의 웹 페이지로.

**아직 테스트되지 않음. 테스터를 환영합니다:** 관리자가 테스트할 수 없는 항목입니다. 가능하다면 최신 릴리스를 사용해 보고
무엇이 작동했고 무엇이 작동하지 않았는지 [이슈를 열어](https://codefloe.com/BarisBayraktar/CosmiStream/issues) 알려 주세요
(설정 → 정보 → 문제 신고를 쓰면 시스템 정보가 자동으로 채워집니다).

- 실제 TV에서의 Samsung `.wgt`와 LG `.ipk`(브라우저 버전만 사용해 봄).
- 직접 사용한 macOS: Apple Silicon `.dmg`와, CI의 시작 확인 이상의 Intel `.dmg`(아래의 macOS VM은
  Ventura 설치를 끝내지 못해 당분간 보류 중).
- Windows: 포터블 `.zip`(CI에서 빌드만 하며 아직 시작 확인이 없음).
- 더 많은 박스와 TV에서의 CosmiStream TV, 예를 들어 Sony Android TV(설정 →
  정보 → 앱 로그의 `CosmiFrames` 줄을 보내 주세요. 기기가 어떤 렌더링 프로필을 받았는지 알 수 있습니다).

**저사양 TV 박스처럼 CosmiStream TV 테스트하기.** `packaging/android-tv-emulator.sh [app.apk]`는 Allwinner H618 박스와
비슷한 Android TV 12 에뮬레이터(코어 4개, 4 GB RAM, 384 MB Java 힙, 32비트 전용
유저랜드)를 만들어 시작하고 지정한 APK를 설치합니다. `x86` APK를 사용하세요: 이런 박스의 `armeabi-v7a`처럼 32비트 프로세스에서
실행됩니다. `SLOW_CORES=1`은 하이브리드 Intel CPU의 E-코어에서 실행하고, `HEAP_MB` / `RAM_MB` / `CORES`로 나머지를 바꿀 수 있습니다.
KVM과 디스플레이가 필요하며, 크래시는 `adb logcat -b crash -d`와 다음 시작 시 앱 자체 보고서에서 확인할 수 있습니다.

**Mac 없이 Intel macOS 앱 테스트하기.** `packaging/macos-vm-qemu.sh`는 QEMU/KVM에서
OpenCore([OSX-KVM](https://github.com/kholia/OSX-KVM) 구성, 고정 버전)로 macOS Ventura를 실행합니다: Apple에서 Ventura 복구 이미지를
다운로드하고, 디스크를 만든 뒤 설치 프로그램을 부팅합니다(이후에는 `--no-installer`, VM 삭제는 `--delete`;
다운로드한 파일은 직접 삭제할 때까지 `~/.cache/cosmistream-macos-vm`에 남습니다). 이
스크립트에는 VT-x를 지원하는 Intel CPU, `ignore_msrs=1`이 설정된 KVM(스크립트가 명령을 출력함), 그리고 창을 쓰려면 QEMU의 GTK
또는 SDL 백엔드(Arch에서는 `qemu-ui-gtk`, 없으면 화면은 `localhost:5900`의 VNC로)가 필요합니다.
`packaging/macos-vm.sh`는 같은 작업을 VirtualBox에서 하지만, Ventura 복구 환경이 일부 호스트에서는 VirtualBox의 키보드를
인식하지 못합니다. Apple의 라이선스는 Apple 하드웨어에서만 macOS VM을 허용합니다. 현황: 지금까지 시도한 PC 한 대에서는 Ventura
설치가 끝나지 않았습니다(커널 패닉). 이 작업을 더 진행하고 싶은 분을 위해 스크립트는 남겨 둡니다.

## 프로젝트 구조와 추가 문서

| 경로 | 설명 |
| --- | --- |
| `core/` | Kotlin Multiplatform 공유 로직: 제공자, 메타데이터, 건너뛰기 / 다음 볼 항목, 재생 모델, 업데이터 |
| `desktop/` | GNU/Linux, Windows, macOS, BSD, GNU/Hurd용 데스크톱 앱(Java Swing, JSON IPC로 제어하는 임베드 또는 네이티브 창 mpv, libtorrent4j) |
| `tv-app/` | Samsung Tizen / LG webOS TV 웹 앱 |
| `android-app/` | Android 및 Android TV 앱 |
| `notifier/` | 선택 사항인 자체 호스팅 UnifiedPush 알림 서버 |
| `packaging/` | AppImage, Flatpak, Windows / macOS(jpackage), 포터블 BSD / GNU/Hurd 및 Libre tarball, libtorrent 네이티브, AppStream 메타데이터, 릴리스 스크립트 |
| `guix.scm` | GNU Guix 패키지: CosmiStream Libre(소스에서 빌드, GNU/Linux-libre)와 그 웹 앱(GNU/Hurd) |
| `fastlane/` | F-Droid / 스토어 메타데이터와 변경 내역 |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): 아키텍처 개요
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): Stremio 애드온 프로토콜, Trakt, Jellyfin, Kodi, 토렌트의 경계
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): 재생 파이프라인, 구간 건너뛰기, 다음 볼 항목, HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): 계획

## 라이선스

CosmiStream은 자유 소프트웨어입니다: 자유 소프트웨어 재단(Free Software Foundation)이 발표한
[GNU General Public License](LICENSE) 버전 3 또는 (선택에 따라) 그 이후 버전의 조건에 따라 재배포하거나
수정할 수 있습니다.

각 패키지에 함께 들어 있는 것: [서드파티 고지](THIRD-PARTY-NOTICES.md)(영어).
