<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream（深色）" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream（浅色）" width="180" />
</p>

# CosmiStream

[![在 Obtainium 上获取](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![在 Barış 的 F-Droid 仓库获取](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · **中文** · [العربية](README.ar.md)

CosmiStream 是一款自由（GPLv3+）、隐私优先的媒体中心，面向 **GNU/Linux**、**Android** 和 **Android TV**，
并为 **Windows**、**macOS**、**BSD 系统**（FreeBSD、OpenBSD、NetBSD、DragonFly BSD）、
**GNU/Hurd** 以及 **Samsung（Tizen）/ LG（webOS）智能电视**提供实验性版本。
它把附加组件提供的流、种子、你自己的 Jellyfin / Emby / Silo 服务器、本地文件、直播电视和 YouTube 官方内容
汇聚到同一个播放器中，并提供 Trakt、FOSS 与云端观看追踪器、上映日历、Android TV 和 PC 上的 10 英尺电视界面，
以及一起看功能，且没有广告、分析、账号，也不依赖 Google 服务。

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **欢迎人工审查。** 如果你阅读了代码、测试了某个版本或检查了安全性，请在 [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream) 上提交 issue 或 pull request：每一个发现都有帮助。
>
> **AI 声明.** 我是一名天体物理学专业的学生，此前没有任何媒体中心应用的开发经验，因此 CosmiStream 是在我的指导、测试、审查和迭代下，
> 借助大量 AI 辅助开发而成的。
>
> 出于透明考虑，我把借助 AI 开发的软件项目托管在 CodeFloe 上（在适用时提供 GitHub 镜像），
> 而不是 Codeberg。我的 Codeberg 账号保留给研究工作以及未借助 AI 或仅少量借助 AI
> 开发的软件。
>
> CosmiStream 依然是自由软件：其源代码公开，其使用 AI 辅助的情况也公开披露，
> 欢迎社区审查和贡献。

## 截图

### 电视与手机

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Android TV 和手机上的首页" />
      <h3>首页</h3>
      热门内容大图展示、今日前 10，以及来自 Cinemeta、你的附加组件、Jellyfin 和 Trakt 的内容行。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="Android TV 和手机上的剧集页面" />
      <h3>作品页面</h3>
      评分、演职员、各季，以及来自附加组件、种子、插件和 Jellyfin 的所有流，集中在一个列表里。
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="Android TV 上一部电影的演职员和预告片" />
      <h3>演职员、剧集与预告片</h3>
      带有配图的季和集、演职员，以及可在应用内播放的预告片。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Android TV 上的卡通和手机上的发现页" />
      <h3>发现、纪录片与卡通</h3>
      按类型和流派浏览，另有来自各自网站的免费纪录片、卡通和剧场作品。
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Android TV 上的直播电视频道列表" />
      <h3>直播电视</h3>
      按国家/地区和分类整理的免费频道、Pluto TV、你自己的 M3U 播放列表、Xtream Codes 和 Stalker 门户，
      并提供电视节目指南和回看。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Android TV 上带实时预览的字幕外观设置" />
      <h3>字幕</h3>
      你所选语言的在线字幕，以及可实时预览的字号、颜色和背景设置。
    </td>
  </tr>
</table>

### 桌面端

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="GNU/Linux 桌面应用中的首页" />
      <h3>首页</h3>
      在 GNU/Linux、Windows、macOS 和 BSD 系统上使用同一个媒体库，窗口带有 CosmiStream 自己的标题栏。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="桌面应用中带有季和集的剧集页面" />
      <h3>作品页面</h3>
      季、集、评分和所有来源，并会记住上次的播放位置以便继续观看。
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="桌面播放器及其控件" />
      <h3>播放器</h3>
      嵌入窗口内的 mpv（在 Wayland 上原生运行），支持字幕、流、投屏和一起看。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="桌面应用中带节目指南的直播电视频道" />
      <h3>直播电视</h3>
      按国家/地区和分类整理的频道，显示当前和下一档节目，另有 Xtream Codes、Stalker 门户、你自己的
      播放列表、回看和录制。
    </td>
  </tr>
</table>

### 设置

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="界面设置" />
      <b>界面</b><br />缩放、文字大小、语言、电视模式、标题栏和导航布局。
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="带实时预览的字幕外观设置" />
      <b>音频与字幕</b><br />语言、在线字幕，以及可实时预览的字幕外观。
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="播放器设置" />
      <b>播放器</b><br />播放器引擎、Dolby Vision、硬件解码、环绕声和跳过片段。
    </td>
  </tr>
</table>

## 目录

- [截图](#截图)
- [亮点](#亮点)
- [更新日志](#更新日志)
- [安装](#安装)
- [快速上手](#快速上手)
- [桌面端指南](#桌面端指南)
  - [首页、发现、媒体库与日历](#首页发现媒体库与日历)
  - [系列宇宙](#系列宇宙)
  - [作品页面与流](#作品页面与流)
  - [播放器](#播放器)
  - [直播电视与 IPTV](#直播电视与-iptv)
  - [YouTube](#youtube)
  - [一起看](#一起看)
  - [下载与本地文件](#下载与本地文件)
  - [附加组件、市场与网络来源](#附加组件市场与网络来源)
  - [Jellyfin、Emby 与 Silo](#jellyfinemby-与-silo)
  - [Trakt 与观看追踪器](#trakt-与观看追踪器)
  - [设置参考](#设置参考)
- [Android 与 Android TV](#android-与-android-tv)
  - [CosmiStream TV（Android TV 应用）](#cosmistream-tvandroid-tv-应用)
- [文件与隐私](#文件与隐私)
- [安全](#安全)
- [从源代码构建](#从源代码构建)
- [自托管通知服务](#自托管通知服务新剧集与新上映)
- [自动构建与发布](#自动构建与发布)
- [测试状况](#测试状况)
- [项目结构与更多文档](#项目结构与更多文档)
- [AI 声明](#ai-disclosure)
- [许可证](#许可证)

## 亮点

- **一个媒体库容纳一切：** 兼容 Stremio 的附加组件、**CloudStream `.cs3` 仓库与插件**
  （在 Android 上原生运行，在 GNU/Linux 上通过 dex2jar 桥接运行，直接流显示在“来源”中）、Kodi 附加组件
  与仓库 ZIP（桌面端内置 Kodi 浏览器和 Python 运行时）、边下边播的种子、
  Jellyfin（电影、剧集、音乐、照片、图书）、本地文件、下载、直播电视 / IPTV、Pluto TV，以及
  来自认证 YouTube 频道的官方完整剧集。
- **系列宇宙：** 星际迷航、星球大战、MCU、DC、怪兽宇宙、中土世界、神秘博士等，
  每个系列宇宙都汇集了剧集、电影、纪录片、**花絮**和**粉丝作品**（Axanar、Roddenberry
  Archive 以及其他粉丝电影，直接从创作者发布的地方播放），内容来自 Wikidata、
  人工核对的列表和 YouTube。
- **真正的播放器，支持 GPU 超分：** mpv 在 X11/XWayland 上嵌入窗口，或在 Wayland 上原生运行，
  支持分数缩放、VRR 和 Wayland HDR（VLC 作为后备，也可选择任意外部播放器）；支持音轨
  选择、与正在播放的版本相匹配的在线字幕（控件显示时字幕会移到控件上方）、
  跳过片头 / 前情提要 / 片尾、接下来观看、SponsorBlock、HDR 处理、种子节点
  健康状况；桌面端和 Android 均提供 **18 种 GLSL 超分与锐化预设**（NVIDIA NIS、ArtCNN 神经网络超分、Sony Reality Creation
  XR 风格、AMD CAS、Anime4K v4、FSRCNNX），GNU/Linux 上还可选用 **VapourSynth / NVIDIA
  RTX VSR（`.vpy`）**滤镜钩子。
- **同步与追踪器：** 统一的 **设置 → 追踪器** 将 Trakt（记录观看、完整观看历史直接显示
  在媒体库中、双向待看列表和接下来观看）与 FOSS 自托管追踪器（**MediaTracker**、**Ryot**、
  **Yamtrack**、**Watcharr**、自定义 Jellyfin/JSON webhook）和云端追踪器（**Letterboxd**、**Simkl**、
  **MDBList**）整合在一起，并支持 **AniList / MyAnimeList** 动漫列表进度；每部作品都有已看标记，
  还有针对已关注剧集的上映日历。
- **10 英尺影院电视界面（Android TV、Samsung / LG 和 PC）：** 影院式布局，Android TV 上为左侧图标栏，
  Samsung / LG 上为顶栏（**首页**、**发现**、**纪录片**、**剧场**、**卡通**、**系列宇宙**
  （Android TV）、**直播电视**、**媒体库**、**设置**）；聚焦时显示主题强调色的细焦点环，聚焦的海报会像
  Android TV 启动器的卡片一样弹出；全出血大图并实时预览焦点内容、带编号的今日前 10 行、简洁的两行
  卡片标题、动画化的种子缓冲效果、**Android TV 主屏幕频道与“接下来播放”同步**（由你加星标的频道组成的直播电视频道，
  聚焦时直接播放直播）、PC 上流畅的遥控器 / 键盘导航，以及桌面 PC 上可即时切换的
  电视模式（`Ctrl+Shift+T`）。
- **一起看：** 通过 Syncplay 协议与朋友同步播放（桌面端、Android、电视）。
- **附加组件市场与首页目录：** 浏览并安装来自 stremio-addons.net、Stremio 官方合集和
  Kodi 官方仓库的 700 多个社区附加组件（还可上传 Kodi 附加组件与仓库 `.zip`
  压缩包，并支持原生 `stremio://` 链接）；已安装的目录类附加组件会自动作为内容行出现在首页。
- **属于你：** 自动检测设备语言，支持 **14 种语言**（可在 设置 →
  界面 中手动切换）；本地用户档案可使用内置头像或你自己的照片；“选择用户档案”页面
  可选多种手绘背景（天文与影院、科幻、漫画），并按你的主题着色；10 款主题以及自定义 JSON 主题；
  桌面端使用系统的文件对话框（TV 模式以及没有系统文件选择器的 Android / Android TV 设备上
  使用跟随主题的自带文件选择器）；界面缩放和文字大小；备份与恢复。
- **在桌面上宾至如归：** 以应用主题绘制的标题栏（Breeze 风格：应用图标、∨ ∧ 和圆形关闭
  按钮、圆角；对话框标题居中），Windows 上默认使用，GNU/Linux、BSD 和 GNU/Hurd 上可选；在 macOS 上为带有
  原生红绿灯按钮的主题化标题栏。菜单（**文件**、**前往**、**查看**、**帮助**）位于桌面的全局菜单中：X11 和 Wayland 上的
  Plasma 面板、Unity 风格面板，以及 macOS 菜单栏。
- **私密且经过加固：** 没有广告、没有分析、没有遥测、无需账号。所有内容都保存在你的设备上。
  在桌面端（GNU/Linux、Windows、macOS），CloudStream 和 Kodi 附加组件在无法访问你主目录的沙盒中运行，桌面端
  更新只有在发布签名验证通过后才会安装（参见[安全](#安全)）。

## 更新日志

以下是最新版本；完整说明见[所有版本](https://codefloe.com/BarisBayraktar/CosmiStream/releases)。桌面版、Android 和 Android TV 应用在安装更新之前会显示**新功能**，列出自您当前版本以来每个版本的说明（最多最近 10 个）。

**0.7.10**

- 全新桌面端、Android 与 YouTube 画中画（±10 秒、边角吸附、直播频道切换、真实画面比例）
- 桌面端应用背景（设置 → 主题）：璀璨星空、宇宙星云、极光、星座连线、影院光晕与自定义图片
- 插件列表显示真实图标，重新设计链接添加插件窗口并支持实时预览
- 悬停预告片预览现已支持声音与加载提示，并覆盖“继续观看”卡片
- 剧集详情页新增全 13 种语言的“接收新剧集通知”开关
- 修复日历抖动并重新设计 Google 日历 / `.ics` 导出菜单

**0.7.9**

- 手机和电视上现在也有日历：按月显示你关注的剧集
- 将所有即将播出的剧集或仅一集添加到你自己的日历；电视会显示供手机扫描的二维码
- 翻译了数百条仍为英文的文字，并修复了许多小问题
- 设置中的搜索现在也能找到各页面内的选项
- Android TV：一集结束时可用遥控器播放下一集；找不到字幕时不再有提示遮挡画面
- Samsung, LG：接下来观看：下一集自动开始，或先询问你（设置 → 播放）

**0.7.8**

- 作品页面显示可观看的平台及其标志；舞台作品会链接到 National Theatre at Home、Marquee TV 或 Globe Player，戏剧页面列出戏剧流媒体平台
- 每个配置文件都有自己的主题和强调色
- 以您的语言制作的剧集显示其本来的名称（“Çırak”），缺少的单集简介会被补全，并尽可能使用您的语言
- 在电视或其他设备上登录 Trakt：扫描二维码并在手机上批准，无需输入
- 没有该作品的来源不再显示“搜索失败”
- 搜索框和列表菜单已翻译；Android TV 侧边栏不再截断名称
- 手机的强制深色模式不再使按钮变暗，也不再让标题后面发光
- Samsung, LG: 这里同样支持观看平台、每个配置文件独立主题，以及您的语言的名称和单集简介；重命名正在使用的配置文件不再切换到其他配置文件

**0.7.7**

- 海报、主页、详情页和播放器中的片名以元数据语言显示（有译名时）
- 没有名称的剧集以应用语言标注
- 日期采用应用语言的格式

**0.7.6**

- Android, Android TV: 安装或移除插件时列表不再跳动，页面刷新时也会保持原位
- 桌面: 内存占用更少，新安装的 CloudStream 插件准备就绪所需时间不到原来的一半
- 桌面: 首页、发现和直播电视的滚动更流畅
- 直播电视：下一个节目不再显示为正在播出的节目
- 海报上新增“影院上映”和“剧院上演”徽标
- 从下次更新起，新功能将以应用的语言显示

**0.7.5**

- **Android 应用更小**：手机版减小约 37 MB，Android TV 版减小约 15 MB。
- **从主页继续观看**：看完一集后，下一集会从同一来源开始。
- **外部播放器**：桌面版和 Android 播放器中有了单独的按钮。手机上按钮更少，并有带标签页的面板；同步、画面和 HDR 在“更多”中。
- **HDR 标识**：播放器会显示 HDR10、HDR10+、HLG 或 Dolby Vision。
- Marketplace 新增社区 CloudStream 仓库；重新打开影片时来源列表不再丢失条目。
- 全新的更新、新功能和消息窗口，以及大量翻译。

**0.7.4**

- **插件与您的数据隔离**：在 Android 上，CloudStream 插件在隔离进程中运行；设备支持时，Kodi 插件也是如此。Windows 和 macOS 现在也在沙盒中运行插件，而在 GNU/Linux 上没有沙盒时插件不再运行。
- **用同一来源继续播放**：播放、继续观看和下一集会使用上次的来源，适用于桌面版、Android 和 Android TV。
- **环绕声**：为三星 / LG 电视转换的音频保留 5.1 声道，桌面版和 Android 新增音频直通设置。
- 桌面版和 Android 的市场现位于“附加组件”中，并加入了 CloudStream 插件。
- Android / Android TV：首页各行可以隐藏和重新排序，返回时回到原来的位置。电视应用缩小约 40 MB，并显示附加组件的目录。
- 桌面版：使用系统的文件对话框，播放器的流信息面板新增 HDR 一行，并为 Windows 提供 `.exe` 安装程序。
- Trakt 同步不会再删除媒体库中的项目，录制在网络中断后会继续。
- 现在支持的最低版本为 Android 8.0。

**0.7.3**

- 桌面版电视模式与 Android TV 应用一致：获得焦点的卡片会弹出，而不再显示白色边框；所在行在其下方滑动，页面跟随焦点所在行，横幅渐变切换到焦点作品。
- 新增适用于 ARM64 GNU/Linux 和 ARM 版 Windows 11 的安装包（ARM 版 Windows 无法播放种子）。
- 更新对话框中的**新功能**：Android 和 Android TV 首次加入，桌面版不再跳过，三星 / LG 电视上位于“设置”→“关于”。
- **三星 / LG 电视与电脑之间的通信已加密**：PIN 只在配对时使用一次，且从不发送。请在两端更新 CosmiStream，然后重新配对。
- **保存的登录信息和插件密钥已加密**：桌面版使用系统钥匙串，手机和 Android TV 使用 Android Keystore。备份可以设置密码。
- Android：应用关闭时和重启后，预约录制也会开始，中断的录制会继续。
- Android：在所有 Android 版本上更新时都会验证发布签名，手机应用不再请求访问所有文件。
- Android / Android TV：首页会立即以上次的列表打开，海报保存在设备上，不再在每次启动和滚动时重新下载。
- 所有应用中的多项安全与稳定性修复。

**0.7.2**

- 桌面版：在 KDE Plasma 的原生 Wayland 模式下，视频重新显示在播放器内。
- 桌面版：任务管理器中的进程名显示为 CosmiStream，而不是 java。

**0.7.1**

- 系列作品：Star Trek、Star Wars、MCU、DC、中土世界、Doctor Who 等，每个系列都有剧集、电影、纪录片、粉丝作品和花絮。
- 每个作品页面都有花絮：幕后、删减片段和 NG 镜头。
- 字幕会移到播放器控件上方，与正在播放的文件匹配，并记住延迟设置。
- 更多视频来源：Internet Archive、PeerTube、BitChute 和 Odysee。

**0.7.0**

- 电视直播：Xtream Codes、Stalker / Ministra 门户、回看和录制（桌面版、手机和平板）。
- 支持 AniList 和 MyAnimeList；支持多个 Jellyfin / Emby / Silo 服务器；应用提供 14 种语言。
- Android TV：悬浮导航、渲染配置，并修复了低速盒子上的卡死和内存占用问题。
- 桌面版：CosmiStream 自有标题栏和全局菜单；Intel Mac 支持种子流式播放。

## 安装

- **Barış 的 F-Droid 仓库（F-Droid / Droid-ify / Neo Store）：** [设置页面与二维码](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - 仓库 URL：`https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - 同时提供 **CosmiStream**（`app.cosmistream.android`，手机和平板）和 **CosmiStream TV**
    （`app.cosmistream.android.tv`，[Android TV 应用](#cosmistream-tvandroid-tv-应用)）。
  - 仓库 SHA-256 指纹：`C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium：** 点按上方的 *在 Obtainium 上获取* 徽章，即可直接跟踪 CodeFloe 上的发布。电视应用请使用
  [Obtainium 上的 CosmiStream TV](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D)（适用于 64 位盒子；在 32 位盒子上请把 APK 过滤器改为 `-armv7`）。
- **直接下载：** 每个 [CodeFloe 发布](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  （镜像于 [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)）都包含：
  - 按 ABI 区分的 Android APK（`arm64-v8a`、`armeabi-v7a`、`x86_64`、`x86`）以及一个通用 APK，
  - `CosmiStream-TV-<version>-arm64.apk`、`…-armv7.apk`、`…-x86_64.apk` 和 `…-x86.apk`，
    即适用于 Android TV / Google TV 的 [CosmiStream TV](#cosmistream-tvandroid-tv-应用)，
  - 适用于 GNU/Linux 的 `CosmiStream-x86_64.AppImage`，
  - `CosmiStream-x86_64.flatpak`，一个 Flatpak 包，
  - 适用于 ARM64 GNU/Linux 的 `CosmiStream-<version>-linux-arm64.tar.gz`（内含 Java），
  - 适用于 Windows 10/11 的 `CosmiStream-<version>-windows-x86_64.msi` / `.exe`（安装程序）和 `…-windows-x86_64.zip`（便携版），
  - 适用于 ARM 版 Windows 11 的 `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip`（不支持种子流式播放），
  - 适用于 Apple Silicon Mac 的 `CosmiStream-<version>-macos-arm64.dmg` 和适用于 Intel Mac 的 `…-macos-x86_64.dmg`
    （macOS 11 或更高版本），
  - 适用于 FreeBSD、OpenBSD、NetBSD、DragonFly BSD 和 GNU/Hurd 的 `CosmiStream-<version>-unix-portable.tar.gz`，
  - `CosmiStream-Libre-<version>-portable.tar.gz`，即面向 GNU/Linux-libre 和 GNU/Hurd 的
    [FSDG 自由版](#cosmistream-libre-fsdg)，
  - `CosmiStream-<version>.wgt`（Samsung Tizen）和 `app.cosmistream.tv_<version>_all.ipk`（LG webOS），
  - `cosmistream-notifier.jar`，可选的[自托管通知服务](#自托管通知服务新剧集与新上映)。

### GNU/Linux 要求

- AppImage 需要 **Java 17 或更新版本**（Flatpak 自带运行时）。
- 播放需要 **mpv**（`sudo pacman -S mpv`、`sudo apt install mpv`、`sudo dnf install mpv`）。**VLC** 可作为
  自动后备，也可作为所选播放器。
- **bubblewrap**（`bwrap`；CloudStream 和 Kodi 附加组件只在沙盒中运行，因此 AppImage 需要它）。大多数
  发行版已随 Flatpak 一起提供；Flatpak 版本则使用其自身的子沙盒。如果缺少它，或它无法创建沙盒
  （Ubuntu 用 AppArmor 限制非特权用户命名空间），附加组件不会运行，应用会告诉你原因。
- 桌面端运行 Kodi 附加组件需要 **Python 3**（`/usr/bin/python3`）。
- 同时支持 **X11** 和 **Wayland**（原生 Wayland 和 XWayland）：
  - **在 CosmiStream 内（X11 / XWayland）：** 将 mpv 直接嵌入 CosmiStream 窗口。
  - **原生 Wayland 窗口（设置 → 播放器 → 视频窗口，或在没有 XWayland 的纯 Wayland 环境中自动后备）：**
    通过 `--wayland-app-id` 在 Wayland 上原生启动 mpv，支持分数缩放、VRR、Wayland HDR
    （`--target-colorspace-hint=yes`），并通过 JSON IPC 提供完整的 CosmiStream 远程控制与全屏同步。
    在 **KDE Plasma**、**Hyprland** 和 **Sway**（以及其他支持 Sway IPC 的合成器）上，它会*在播放器内*播放：
    Wayland 无法把一个应用的窗口放进另一个应用的窗口里，因此由合成器把 mpv 的无边框窗口放在
    播放器的视频区域上方（KWin 通过一个小型 KWin 脚本，其他合成器通过 `hyprctl` / `swaymsg`），并在窗口
    移动、调整大小或进入全屏时让它保持在原位，CosmiStream 的控件显示在最上层。视频上的点击、滚轮
    以及播放器按键都会交给 CosmiStream 处理。GNOME 没有提供放置其他应用窗口的方法（那需要
    一个 Shell 扩展），因此在 GNOME 和其他环境中，mpv 使用自己的独立窗口。

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows（实验性）

安装程序和便携版 zip 都自带 Java 运行时、**mpv** 和 **yt-dlp**，无需安装其他任何东西。
使用 `.msi` 安装 CosmiStream（会添加开始菜单项，通过安装程序更新），或将 `.zip` 解压到
任意位置并运行 `CosmiStream.exe`（更新时会替换解压出的文件夹）。mpv 在 CosmiStream 窗口内播放。
**ffmpeg** 未随附：没有它时，YouTube 下载会使用单文件格式（不影响播放）；把
`ffmpeg.exe` 放到 `PATH` 中即可获得最佳画质。如果你想要比随附版本更新的 yt-dlp，设置 → YouTube → *安装自己的副本*
会下载 `yt-dlp.exe`。设置保存在 `%APPDATA%\CosmiStream`，缓存保存在
`%LOCALAPPDATA%\cosmistream`。VLC 引擎在 Windows 上不可用（VLC 在 Windows 上的远程控制没有本地
套接字），因此始终使用 mpv。附加组件在 Windows AppContainer 中运行（参见[安全](#安全)）。

卸载（`.msi` / `.exe` 安装版）会移除 CosmiStream 为当前用户注册的链接处理程序。删除解压出的便携版文件夹之前，
请运行 `CosmiStream.exe --unregister-links`。手动清理：在 `HKCU\Software\Classes` 下删除
`stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` 中仍指向 `CosmiStream.exe` 的键。

### macOS（实验性）

共有两个 `.dmg`：适用于 Apple Silicon 的 `…-macos-arm64.dmg` 和适用于 Intel Mac 的 `…-macos-x86_64.dmg`，两者都要求
macOS 11 或更高版本，都已包含 Java 和 yt-dlp，并支持种子流播放（上游 libtorrent4j 只提供
Apple Silicon 库；Intel 版本由 CI 从同一份源代码构建）。使用 Homebrew（`brew install mpv`）或 MacPorts
安装 mpv。mpv 在自己的窗口中播放，CosmiStream 的控件则作为遥控器使用。
把 CosmiStream 拖入*应用程序*文件夹。该应用采用 ad-hoc 签名，未经公证：首次运行时，请在
访达中右键点按它并选择*打开*。CosmiStream 的菜单位于屏幕顶部的菜单栏中。更新会下载适合你 Mac CPU 的
`.dmg`。设置保存在 `~/Library/Application Support/CosmiStream`。

### BSD 与 GNU/Hurd（实验性）

`CosmiStream-<version>-unix-portable.tar.gz` 使用系统自带的 Java 17+ 和 mpv 运行：

| 系统 | 安装依赖 |
| --- | --- |
| FreeBSD / DragonFly BSD | `pkg install openjdk17 mpv yt-dlp` |
| OpenBSD | `pkg_add jdk mpv yt-dlp` |
| NetBSD | `pkgin install openjdk17 mpv yt-dlp` |
| GNU/Hurd（Debian） | `apt install openjdk-17-jre mpv yt-dlp` |

```sh
tar -xzf CosmiStream-<version>-unix-portable.tar.gz && cd CosmiStream-<version>
./bin/cosmistream            # run in place
./install.sh                 # or install into ~/.local (PREFIX=/usr/local ./install.sh as root)
```

解压出的文件夹会自行更新（请保持它对你的用户可写；以 `PREFIX=/usr/local` 进行的系统级安装
则需要以 root 身份运行新 tarball 中的 `install.sh` 来更新；之后应用会链接到该版本）。

这些都是 X11 桌面，因此 mpv 会像在 GNU/Linux 上一样在 CosmiStream 窗口内播放。FreeBSD 上的种子流播放
使用 CosmiStream 自己构建的 libtorrent（`.github/workflows/natives.yml`）；上游 libtorrent4j 没有为它
提供构建，也没有为 OpenBSD、NetBSD 或 DragonFly BSD 提供，在这些系统上除种子来源外的一切功能均可使用。

**GNU/Hurd** 目前还没有 OpenJDK 移植版（最后一个是面向 32 位 Hurd 的实验性 OpenJDK 7），因此桌面
应用无法在其上运行。作为替代，`./bin/cosmistream` 会在 Firefox（`apt install firefox-esr`）中打开 **CosmiStream 网页应用**
（即电视应用，它也能在桌面浏览器中运行）。它可以自行浏览目录并播放附加组件提供的流和直接
流；如需播放种子以及 CloudStream / Kodi 插件，请在另一台电脑上运行 CosmiStream，在那里开启
**设置 → 流媒体 → 电视应用**，然后在网页应用的 **设置 → 你网络中的 CosmiStream** 中输入它的地址和 PIN。
任何系统都可以通过 `./bin/cosmistream --web` 打开网页应用。面向 Hurd 的 libtorrent 构建
（`natives.yml`，配合 `packaging/natives/hurd-libtorrent-routes.patch`）已准备就绪，只待 Java 到来。

### CosmiStream Libre (FSDG)

CosmiStream 在任何平台上都是自由软件（GPL-3.0-or-later）。**CosmiStream Libre** 还额外遵循 GNU
[自由系统发行版准则](https://www.gnu.org/distros/free-system-distribution-guidelines.html)（FSDG），面向
**GNU/Linux-libre**（GNU Guix、Trisquel、Parabola、PureOS……）和 **GNU/Hurd** 上经 FSF 认可的发行版：它
从不提供、推荐或安装非自由软件。与常规版本相比，它去掉了：

- CloudStream 插件仓库和 Kodi 附加组件仓库 / zip（许可证未知或非自由的第三方
  代码），
- UMedia（非自由软件）和 NVIDIA RTX VSR 预设（需要 NVIDIA 的非自由驱动）；VapourSynth 钩子
  保留，
- 用于 Cloudflare 验证的 Chrome、Edge 和 Vivaldi（仅保留 Chromium / ungoogled-chromium），
- 自更新程序和 yt-dlp 二进制文件下载：由你的发行版从源代码构建并更新所有内容。

网络服务（Stremio 附加组件、Trakt 及其他追踪器、Jellyfin、OpenSubtitles）并不是在你电脑上运行的软件，
因此仍然可用。种子流播放使用 libtorrent4j（MIT）和 libtorrent（BSD-3），两者均为自由软件。

**GNU Guix** 使用 [`guix.scm`](guix.scm) 从源代码构建全部内容，包括 libtorrent 和 libtorrent4j：

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

在 GNU/Hurd 上，Guix 没有 OpenJDK，`cosmistream-libre-web`（同样在 `guix.scm` 中）会安装网页应用，并附带一个
用于 GNU IceCat 或 Firefox 的 `cosmistream-web` 启动器。

在其他自由发行版上，请像上面的便携版 tarball 一样使用 `CosmiStream-Libre-<version>-portable.tar.gz`
（Trisquel / PureOS：`sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`；Parabola：
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`）。任何版本都可以通过 `-Dcosmistream.libre=true` 或
`COSMISTREAM_LIBRE=1` 以 Libre 模式启动。在 Guix 上，附加组件在 bubblewrap 沙盒中运行，对 `/gnu/store` 只有只读权限。

### 智能电视：Samsung Tizen 与 LG webOS（实验性）

`tv-app/` 是一个独立的网页应用，面向无法运行 Android 应用的电视，其顶栏中的板块与 Android TV 应用相同：
**首页**、**搜索**、**纪录片**、**卡通**、**剧场**、**直播电视**（来自 iptv-org、按国家/地区
整理的免费频道）、**媒体库**（继续观看，以及通过*添加到媒体库*保存的作品）和**设置**（包含
界面、主题、播放、流媒体、附加组件和关于等页面）。用户档案使用与其他应用相同的内置头像。
它本身就可以浏览目录、Stremio 附加组件、直接 / debrid 流以及直播电视。如果还想播放种子、
CloudStream 和 Kodi 来源、**剧场**以及免费纪录片和卡通网站，请将它与同一网络中一台电脑上的
CosmiStream 配对，就像 Stremio 的电视应用使用流媒体服务器那样：

1. 在电脑上开启 **设置 → 流媒体 → 电视应用（Samsung / LG）**。它会显示要输入的地址
   （例如 `192.168.1.20:11475`）和一个 6 位配对 PIN，每项旁边都有一个*复制*按钮。
2. 在电视上打开 **设置 → 流媒体**，输入该地址和 PIN。

电视会记住这两项，并在启动时自动重新连接。之后电脑会：

- 播放种子或插件来源并将其串流到电视；种子启动期间，播放器会显示其
  进度（*正在从 12 个节点获取种子信息…*）；
- 当文件的音频需要时（电视无法解码的格式，如 DTS 或 TrueHD，或您的音频语言不是第一条音轨），改播另一条音轨或用
  FFmpeg 转换（环绕声保持 5.1），视频原样传递；适用于种子和直接视频链接，播放列表（HLS / DASH）流则原样转发；
- 查找剧场作品以及免费纪录片（ihavenotv）和卡通（SuperCartoons）网站的内容——电视的
  浏览器自己无法读取这些网站——并向电视提供一个它能播放的流；
- 当应用在没有内置 HLS 的浏览器中运行时（在 PC 上测试），中继那些屏蔽浏览器的直播频道。

**画面与 HDR：** 视频在电视自己的播放器中播放，因此由电视的画面处理器（Samsung 的 Neural Quantum / Crystal
处理器、LG 的 α 系列）负责超分、运动、帧率和 HDR 处理，HDR10 / HLG / Dolby Vision 会以 HDR 显示。
同时含 HDR 和 SDR 版本的 HLS 流在 HDR 电视上播放 HDR 版本，否则播放 SDR 版本。来源会带有
HDR / HDR10+ / DV 标记。Samsung 电视无法显示 Dolby Vision，因此会回退到 HDR10：带有 HDR10 基础层的 Dolby Vision 文件
（配置文件 7 / 8，“DV HDR10”）以 HDR10 播放并作相应标注，HLS 流会选用其 HDR10
变体；而选择仅含 Dolby Vision 的来源（配置文件 5，内部没有 HDR10 画面，播放时会呈现
紫色 / 绿色）时，则会改为播放该作品最好的 HDR10 版本；此类来源排在列表末尾。
**设置 → 画面** 会显示电视上报的信息。

**安装与更新：**

- **Samsung：** 在 [TizenBrew](https://github.com/reisxd/TizenBrew) 中添加 npm 模块 **`cosmistream-tv`**。它
  会自行更新：每次启动 CosmiStream 时，TizenBrew 都会加载最新版本。
- **LG（已 root，Homebrew Channel）：** 在 *Settings → Extra repositories* 中添加
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json`，然后从应用列表中安装
  CosmiStream。新版本会作为更新出现在那里。
- **侧载**的 `.wgt` / `.ipk` 文件（Tizen CLI、webOS 开发者模式）不会自行更新；有新版本时应用会显示
  提示。

分步说明请参阅 [`tv-app/README.md`](tv-app/README.md)。

### 更新

桌面应用会在启动时到 CodeFloe 检查更新（设置 → 关于），并通过 **安装并重启** 进行安装：

| 版本 | 更新方式 |
| --- | --- |
| AppImage | 原地替换 |
| Flatpak | 下载并安装新的包 |
| Windows `.msi` | CosmiStream 关闭后运行新的安装程序，然后重新启动它 |
| Windows `.zip` | CosmiStream 关闭后替换解压出的文件夹，然后重新启动它 |
| macOS `.dmg` | 应用关闭后替换 `CosmiStream.app`，然后重新打开它 |
| 便携版 tarball（BSD、GNU/Hurd、GNU/Linux） | CosmiStream 关闭后替换解压出的文件夹 |
| Libre 版、发行版软件包、Guix | 没有自更新程序：通过你的包管理器更新 |

**早于 0.6.5** 的 Windows 和 macOS 版本还无法自行更新：请手动安装一次 0.6.5。只有当更新的
`SHA256SUMS` 文件的 Ed25519 签名和下载文件的 SHA-256 都验证通过后，才会安装该更新。
Android 更新（手机版和 CosmiStream TV）来自 F-Droid 仓库、Obtainium 或应用内更新程序，
后者会选择与应用及其所运行处理器相匹配的 APK；Samsung / LG 电视的更新方式见
[上文](#智能电视samsung-tizen-与-lg-webos实验性)。

## 快速上手

1. **选择或创建一个用户档案。** 每个用户档案都有各自的媒体库、观看历史、续播位置和设置。
2. 在**附加组件**中**添加来源**：从 **设置 → 市场** 安装流附加组件，通过 **添加附加组件** 粘贴附加组件
   清单 URL，或连接 Jellyfin 服务器。CosmiStream 本身不附带任何流来源。
3. 在首页和发现中**浏览**，打开一部作品，选择一个流并播放。
4. 可以选择打开 **设置 → 追踪器** 登录 **Trakt**，或连接 FOSS 自托管追踪器
   （MediaTracker、Ryot、Yamtrack、Watcharr、webhook）、Letterboxd、Simkl 或 MDBList。

## 桌面端指南

### 首页、发现、媒体库与日历

- **首页：** 大图轮播、*继续观看*、Trakt 的*接下来观看*、Jellyfin 内容行（*继续观看*、
  *接下来观看*、*最新的……*）、你的*本地文件*、**来自已安装 Stremio 附加组件的目录行**，以及
  热门目录。*停止观看*（悬停时点 × 或右键）可将作品从继续观看 / 接下来观看中移除。
  可通过顶栏、设置 → 界面 或 **Ctrl+Shift+T** 切换到 **电视界面（10 英尺）**，获得专门的
  Netflix/Prime 风格影院布局，包括可展开的左侧图标栏、带编号的今日前 10 行，以及随悬停/焦点
  实时预览的大图。
- **发现：** 按 全部 / 电影 / 剧集 和流派筛选，按 最近 / 标题 / 评分 / 年份 排序，并可隐藏
  已看作品。Jellyfin 的搜索结果也会显示在这里。
- **媒体库：** 你保存的作品**以及**来自 Trakt、其他追踪器和本地播放的完整观看历史
  （与待看列表分开保存，因此双向待看列表同步绝不会把历史记录塞进你的待看列表）。
  包含一个**类型**下拉菜单（全部、电影、剧集、已下载）和一个状态筛选器：
  - **全部：** 媒体库中保存的作品，以及所有已同步的观看历史，
  - **历史：** 来自 Trakt、已连接追踪器和本地历史的所有已看电影和剧集，按最近
    观看时间排序，
  - **已看：** 已标记为已看，或剧集的每一集都已看过，
  - **未看：** 已保存媒体库中尚未观看的作品，
  - **新上线：** 过去 30 天内有未看新集的剧集，以及今年或
    去年上映的未看电影。
- **日历：** 按月显示的网格，在播出日期上显示海报，右侧显示所选日期的剧集。
  它会跟踪你媒体库中的剧集、你的继续观看作品，以及你看过其中任意一集的
  所有剧集（例如通过 Trakt 历史）。

### 系列宇宙

侧边栏中的**系列宇宙**为每个系列宇宙显示一张卡片（包含其标志和配图，以及剧集和电影的数量）。
系列宇宙页面包含简介、指向其粉丝维基（Memory Alpha、Wookieepedia……）的链接，以及
**剧集**、**电影**、**纪录片**、**粉丝作品**和**花絮**等内容行，每行都有*查看全部*；从作品页返回
会回到系列宇宙页面或你进入时所在的网格。作品来自 Wikidata 以及人工核对的
列表（粉丝电影、纪录片、Wikidata 归入其剧集名下的怪兽宇宙电影、Battlestar
Galactica 迷你剧和网络短剧）。没有 IMDb 页面的作品会单独成行，并从
创作者发布的地方播放：**Axanar**（Internet Archive）、**Roddenberry Archive** 以及 *Inside the Roddenberry
Archive*（YouTube）。

### 作品页面与流

作品页面显示标志、年份、时长、年龄分级、IMDb 评分、流派、简介和演职员，剧集还会显示各季和
各集（带有已看和进度标记）。流面板列出你的附加组件、种子和
Jellyfin 为该作品或剧集返回的内容；在已聚焦的流上按 **D**（或点击下载按钮）即可下载。
作品的流会缓存半小时（也保存在磁盘上），CloudStream 插件结果缓存 15 分钟，因此
重新打开作品（或从播放器返回）时会立即显示，而无需再次向每个来源请求。
本身是作品列表的附加组件条目（例如 Based On 的 *Books* 或 *Comics*）会以这些作品的海报网格
打开，每部作品都可打开各自的页面。
如果你上传过 Kodi 附加组件或仓库 ZIP，它们会出现在来源面板顶部的
**Kodi 附加组件** 下，并直接在 CosmiStream 内打开（浏览仓库、安装插件与 Python 依赖、
浏览文件夹，并直接在 CosmiStream 内置的 mpv 播放器中播放解析出的流）。
**标记为已看**、⋯ 菜单和右键菜单提供 已看 / 未看、媒体库以及单部作品的元数据覆盖选项。

在预告片下方，**花絮**把该作品的幕后片段、
删减片段和 NG 镜头汇集成一行：来自 TMDB 的内容、YouTube 搜索结果、你的流附加组件返回的附加内容文件，
以及开启种子索引搜索时种子索引中的附加内容版本（位于该行最前面，使用作品的背景图）。
匹配很严格：作品名称必须在视频名称中独立出现（“Star Trek: The Next Generation”
不等于“Star Trek”），电影的附加内容必须标明年份，音乐循环、广告、冷知识列表、标题党、漫画
以及小于 10 MB 的版本都会被排除。视频网站来源也同样谨慎：当其他电影与之同名时
（*Macbeth*、*Dune*），上传内容必须标明年份才会计入。

### 播放器

mpv 在 X11/XWayland 上嵌入 CosmiStream 窗口，或作为原生 Wayland 窗口运行（支持分数
缩放、VRR 和 Wayland HDR）——两种模式下 CosmiStream 都通过 JSON IPC 控制播放。浮动控件
在顶部显示标题，底栏中有进度条、播放控制、速度、音量、**流**（流详情
和种子节点）、**一起看**、**频道**（直播电视）、字幕 / 音轨、截图和
全屏。鼠标三秒不动后控件会隐藏，移动鼠标时会重新出现。
控件默认是不透明卡片。**设置 → 播放器 → 控件样式 → 半透明** 会让它们变得透明：在
Windows 和 macOS 上，每张卡片单独绘制为半透明；在 GNU/Linux 和 BSD 系统上（X11 和 Wayland），它们是类似
KDE Plasma 面板的磨砂玻璃效果，整个控件窗口略微透明，卡片后方的内容由
KWin 进行模糊（其他合成器则没有模糊效果）。Windows 那种逐像素透明的窗口在
视频上方不会被 KWin 显示，这就是 Linux 上采用不同做法的原因。

| 按键 | 操作 | 按键 | 操作 |
| --- | --- | --- | --- |
| Space / K | 播放 / 暂停 | F | 全屏 |
| ← / → | −10 秒 / +10 秒 | Shift+← / → | −60 秒 / +60 秒 |
| ↑ / ↓ | 音量 | M | 静音 |
| C / A | 切换字幕 / 音频 | Z / X | 字幕延迟 −/+ 0.1 秒 |
| [ / ] | 减速 / 加速 | S | 截图 |
| I | 跳过片头 | T | 音轨面板 |
| PgUp / PgDn | 下一章 / 上一章（直播电视：频道） | N / P | 下一个 / 上一个频道 |
| G | 频道指南（直播电视） | L | 跳到直播（时移） |
| Esc, Backspace, Alt+← | 返回 | | |

- **曲目：** 字幕（包括关闭）、音频和视频轨道，显示语言、编码、声道和分辨率；
  字幕和音频延迟；播放速度。
- **在线字幕：** 来自 OpenSubtitles v3 和已安装的字幕附加组件，使用你的首选语言
  （设置 → 字幕），当流中没有你所选语言的字幕时会自动加载。搜索时会告知
  正在播放的是哪个文件（种子的文件名和大小，或流 URL 中的文件名），为
  该版本制作的字幕（按其来源、分辨率、编码和发布组匹配）排在最前面；已下载的文件还会按哈希值匹配。
  文件自带的首选语言字幕轨会被自动选中。
- **字幕位于控件上方：** 当播放器控件遮住画面底部时，字幕会上移到
  控件上方，控件隐藏后再移回原位（适用于使用 mpv 或 ExoPlayer 的桌面端和 Android，以及电视应用）。
- **字幕延迟**（Z / X）会按作品和文件分别记住，下次播放时自动恢复。
- **跳过片头 / 前情提要 / 片尾：** 使用来自 IntroDB、AniSkip（动漫）和 TheIntroDB 的社区时间戳，并以
  内嵌章节作为后备；每种片段类型都可以设为提示、自动跳过或关闭（设置 → 播放器）。
- **接下来观看：** 为下一集显示带倒计时的卡片，提供*立即播放* / *取消*。
- **种子：** Stremio 风格的动画缓冲遮罩（同心脉冲环、环形进度弧、
  呼吸效果的标题，以及实时节点 / 做种者 / 速度 / 百分比），并在播放器中实时显示节点健康状况（信号、节点 / 做种者、
  群体、↓ / ↑ 速度、进度、可用度）。
- **HDR 与 GPU 超分：** 原生 HDR10 / HLG / Dolby Vision 直通、HDR10 后备或 SDR 色调映射
  （设置 → 播放器 → HDR 协商策略），另有一键启用的 **GLSL 超分着色器**（NVIDIA NIS、ArtCNN HQ /
  Denoise+Sharpen / Fast、Sony Reality Creation Balanced / Cinema HQ、AMD CAS、Anime4K v4、FSRCNNX），以及 GNU/Linux 上
  可选的**自定义 VapourSynth / NVIDIA RTX VSR（`.vpy`）**钩子。
- **流媒体与种子调优：** 设置 → 流媒体 可配置磁盘与 mpv 预读缓存预算、libtorrent
  节点配置文件（`Default`、`Soft`、`Fast`、`Ultra Fast`、`Custom`）、路由器端口映射以及解码 / 转码
  配置文件，并显示 Stremio 流媒体服务器的在线/离线状态。
- **使用哪个播放器：** 设置 → 播放器 → *视频播放器* 可选择 **内置（mpv）**（默认，以 VLC 为后备）、
  **内置（VLC）** 或 **外部播放器**（mpv、[UMedia](https://umediaplayer.com/)、VLC、Celluloid、Haruna，或使用 `{url}` 和
  `{title}` 的自定义命令）。内置播放器保留控件、Trakt 观看记录、续播和接下来观看；外部播放器只
  获得流（mpv 还会收到标题、续播位置、字幕、你的字幕外观和语言，以及
  认证请求头；VLC 会收到你的字幕语言）。在 Flatpak 中，
  外部播放器在宿主系统上运行。

### 直播电视与 IPTV

**直播电视** 按**国家/地区**和**分类**（由 iptv-org 整理的列表）列出免费频道，另有你的**收藏**、
**Pluto TV**，以及用于你自己的 M3U / M3U8 播放列表 URL 的**我的播放列表**、**上传的本地 `.m3u` / `.m3u8`
文件**（*上传 M3U*）和 XMLTV EPG（普通或 gzip 压缩格式，边下载边解析，因此数百 MB 的
多日大型节目指南也能使用）。*添加流 URL* 可播放任意直播流。受地区限制和非全天播出的频道
可以隐藏。在播放器中，直播流支持时移（*GO LIVE* / **L**）、频道切换（**N / P**、
**PgUp / PgDn**）和频道指南（**G**）。CosmiStream 不附带任何频道列表或提供商凭据。

- **Xtream Codes：** 使用提供商的服务器、用户名和密码登录。直播频道和
  提供商自己的电视节目指南会通过其 API 加载。
- **Stalker / Ministra 门户**（MAG 机顶盒中间件）：使用门户地址和提供商登记的 MAC 地址
  登录。频道会附带其流派、指南 ID 和台标。
- **回看：** 当提供商保留存档时，频道节目表会为已播出的节目提供**观看**，
  为正在播出的节目提供**从头播放**。此功能适用于带有 `catchup` /
  `catchup-source` / `catchup-days` 属性的 M3U 播放列表（default、append、shift 和 Flussonic 模式），以及提供商有存档的
  Xtream Codes 频道。
- **录制**（桌面端和 Android 手机 / 平板）：
  - 桌面直播播放器和每个频道节目表中的**录制**（手机上为**录制…**）提供以下选项：
    正在播出的节目（直到结束）、下一档节目、30 分钟、1 或 2 小时、直到你手动停止（最长 6 小时），
    或通过**计划…**自行设定开始时间和时长。应用运行期间，计划录制会自动开始和停止。
  - **保存** 会从存档中下载回看节目。
  - **录像**（桌面端位于直播电视页头，手机上是来源中的一个磁贴）列出正在进行、
    已计划和已保存的录制，包括之前会话中的录制，并提供停止、播放和（桌面端）删除。正在
    录制时，桌面端按钮会显示红色的 **● REC** 计数。
  - 普通流按原样复制；HLS 会选取最高画质跟随下载，并解密 AES-128。
  - 文件在桌面端保存到 `Videos/CosmiStream/Recordings`，在 Android 10+ 上保存到 `Movies/CosmiStream`。
  - Android TV 应用没有录制功能：在一台 H618 级盒子上测试时，它会导致滚动卡顿。电视上仍保留
    回看观看。

### YouTube

一个 LibreTube 风格、无需 Google 账号的 YouTube 页面：**订阅**（每个频道的公开 RSS 订阅源，保存在
本地）、**热门**、**稍后观看**、**历史**和**频道**，你可以在其中从
NewPipe、LibreTube 或 Google Takeout 导入订阅。视频通过 yt-dlp 在内置播放器中播放，支持 SponsorBlock 片段
跳过、Return YouTube Dislike 点踩数以及首选画质（设置 → YouTube）。

### 一起看

通过 **Syncplay** 协议，在 GNU/Linux、Android 和 Android TV 上与朋友同步观看电影、剧集和直播电视。
在**一起看**页面上设置服务器（公共的 `syncplay.pl:8999` 或你自己的服务器）、房间名（*随机* 会生成一个，
*复制* 可分享）、显示名称和可选的密码，或通过播放器的*一起看*按钮加入。
*播放时自动加入* 会在你每次开始播放视频时连接到房间。
当服务器支持时，连接会升级为 TLS（`syncplay.pl` 支持），**隐藏我正在看的内容**
会发送一个通用标题而不是真实标题。只会共享文件名，绝不会共享完整的 URL 或路径。

### 下载与本地文件

- **下载：** 作品页面上的直接 HTTP(S) 流和种子，以及 Jellyfin 电影 / 剧集。
  下载页面显示进度、大小、速度、剩余时间和节点，并提供暂停 / 继续、取消、删除文件、打开文件夹、
  播放，以及针对种子的*边下边播*。HTTP 下载最多同时进行两个，重启后可继续，并会
  预先检查可用空间。*下载后做种*（设置 → 下载，默认关闭）会在 CosmiStream 退出前为已完成的
  种子做种。文件保存到 `$XDG_VIDEOS_DIR/CosmiStream`（或 `~/Videos/CosmiStream`）。
- **本地文件：** 可通过*打开文件…*（**Ctrl+O**）、拖放（文件夹会作为
  播放列表播放）、在*搜索或粘贴链接*中粘贴路径或 `file://` URL，或使用
  `cosmistream /path/movie.mkv` 播放 MKV / MP4 / WebM / AVI / MOV / TS / FLAC 等格式。视频旁边同名的字幕会自动加载。首页的
  *本地文件* 行会保留最近的 12 个文件及其续播位置。

### 附加组件、市场与网络来源

- **附加组件** 列出已安装的 Stremio 附加组件、上传的 Kodi ZIP 附加组件（启用 / 停用 / **安装到 Kodi**
  即 `~/.kodi/addons/` / 移除）以及内置集成。**添加附加组件** 可通过清单 URL 安装任意兼容 Stremio 的附加组件，
  **上传 Kodi ZIP** 可导入本地 Kodi 附加组件或 Kodi 仓库 `.zip` 文件。
  CosmiStream 还支持原生 `stremio://` 链接（在 GNU/Linux 上可于 设置 → 来源与附加组件 中一键注册为
  默认处理程序），这样附加组件网站上的*安装*按钮会直接在 CosmiStream 中打开。
  已启用的 Stremio 附加组件中可浏览的目录会自动作为内容行显示在首页。
- **设置 → 市场** 可浏览来自 [stremio-addons.net](https://stremio-addons.net/) 的社区附加组件、
  Stremio 官方合集、**Kodi 官方 Omega 仓库**以及任何**已上传的 Kodi 仓库 ZIP**：
  提供搜索、类型筛选（全部、Kodi、流、目录、字幕、电影、剧集、电视、动漫）、网格或列表视图、
  **上传 Kodi ZIP**、**安装 / 卸载**、**配置**（Stremio）以及 **在 Kodi.tv 上打开 / 下载 ZIP**
  （Kodi）。目录会缓存 12 小时（*刷新* 可重新加载）。
- **网络来源**（附加组件 → 网络来源）是一个可由用户配置的免费媒体网站列表：内置
  条目包括 [IHavenoTV](https://ihavenotv.com/)（纪录片）、[Famelack](https://famelack.com/)（直播电视、
  广播、网络摄像头）、[uflix.cc](https://uflix.cc/)、[dizilla.so](https://dizilla.so/) 和
  [supercartoons.net](https://supercartoons.net/)，另可添加你自己的 HTTPS 来源（*添加网络来源*）。
- 可选的公共种子索引搜索（Bitsearch、BT4G；设置 → 流媒体，桌面端）被隔离在其独立的
  提供程序之后；那里的故障绝不会影响其他播放。结果会作为独立来源出现在来源选择器中。

### Jellyfin、Emby 与 Silo

同一套集成适用于 **Jellyfin**、**Emby** 和 **Silo** 服务器（它们共用 Jellyfin 的 API；服务器
类型通过 `/System/Info/Public` 检测，并会处理 Emby 的 `/emby` 基础路径）。在桌面端的 **设置 →
集成 → Jellyfin / Emby / Silo 服务器** 或 Android 上的 **设置 → Jellyfin / Emby / Silo** 中登录（局域网
地址如 `192.168.1.10:8096` 可用；粘贴的 `/web/…` URL 会被自动截短）。首页会显示服务器的*继续观看*、*接下来观看*和*最新*内容行；媒体库会列出其各个媒体库。
播放使用直接播放（认证请求头通过 IPC 发送给 mpv，绝不出现在其命令行中），失败时回退到服务器的
HLS 转码，并提供一个画质菜单（原始、20 … 1 Mbps），切换时保留播放位置和音轨选择，另外还支持
外挂字幕、续播、进度上报和接下来观看。音乐以音频队列播放，照片在
全屏查看器中打开，图书会下载后用你的默认应用打开。只保存访问令牌
（`jellyfin.properties`，权限 600）；你的密码绝不会被保存。

### Trakt 与观看追踪器

所有观看追踪器都集中在 **设置 → 追踪器** 中，并提供统一的 **立即全部同步** 概览。已同步的
历史会直接合并到媒体库中，播放时会向每个已连接的追踪器记录观看：

- **Trakt：** 登录会在浏览器中打开 trakt.tv（PKCE，无需密钥；Android TV 上使用二维码 / 代码流程）；
  在那里批准 CosmiStream 后返回即可。每个部分都可以单独开启或关闭：**观看记录**（来自附加组件流、下载和 Jellyfin 的播放 / 暂停 /
  停止）、**观看历史**（双向，所有已看作品都
  显示在媒体库中）、**待看列表与媒体库**（双向）以及**首页显示接下来观看**。你也可以注册自己的
  Trakt API 应用。CosmiStream 使用 Trakt，但未获得 Trakt 的认可或认证。
- **FOSS 与自托管追踪器：** **MediaTracker**（MIT——完整历史、待看列表和已看推送）、**Ryot**
  （GPL-3.0——Jellyfin sink webhook 观看记录 + 可选的 GraphQL 历史拉取）、**Yamtrack**（AGPL-3.0——Jellyfin
  webhook 观看记录）、**Watcharr**（MIT——JWT 认证 + 已看/计划拉取）以及**自定义记录 Webhook**
  （Jellyfin Webhook 或 CosmiStream JSON，适用于 Home Assistant、n8n 或任何自托管接收端）。
- **云端追踪器：** **Letterboxd**（通过用户名同步公开日记 RSS + 在桌面端导入 `watched.csv`、
  `diary.csv` 和 `watchlist.csv` CSV 文件）、**Simkl**（PIN OAuth / 令牌，电影、电视和动漫历史、
  待看列表和观看记录）以及 **MDBList**（个人 API 密钥，同步观看历史和待看列表）。
- **动漫：AniList 和 MyAnimeList：** 在 **设置 → 追踪器 → 动漫** 中登录。浏览器
  会跳回 CosmiStream，或者你也可以粘贴它显示的地址。当你看完动漫剧集或电影的 80 % 时，
  它在你列表中的进度就会增加（绝不会减少），看完最后一集会将其标记为已完成。CosmiStream
  通过在开放的 [ARM](https://arm.haglund.dev) 映射中查询作品的 IMDb id 来找到正确的条目。
  不是动漫的作品在那里没有条目，因此不会为它们发送任何内容。

凭据会被私密保存（`trakt.properties` / `trackers.properties` / `anime-tracking.properties`，桌面端权限为 600；
不包含在 Android 备份中）。

### 设置参考

设置页面包含一个用户档案页头、一个**搜索设置**框（按 Enter 打开第一个匹配项）以及以下板块：

| 分组 | 板块 | 包含内容 |
| --- | --- | --- |
| 偏好设置 | **界面** | 应用语言（根据设备自动检测，支持 14 种语言）、界面模式（桌面 / 电视 10 英尺）、界面缩放、文字大小、导航布局（侧边栏 / 顶栏）、CosmiStream 标题栏（GNU/Linux、BSD、GNU/Hurd；重启后生效）、隐私 |
| | **播放器** | 视频播放器选择和窗口（X11/XWayland 嵌入、原生 Wayland HDR/VRR 或独立窗口）、播放开关（环绕声、硬件解码、最小化时暂停）、桌面应用选项、跳过片段（片头/前情提要/片尾）、接下来观看倒计时、HDR 策略、控件样式、GLSL 超分着色器和 VapourSynth（`.vpy`） |
| | **流媒体** | 缓存大小、libtorrent 节点配置文件（默认 / 柔和 / 快速 / 极快 / 自定义）、路由器端口映射、转码配置文件，以及 Stremio 流媒体服务器状态检查 |
| | **字幕** | 首选语言、自动加载、字幕来源 |
| | **元数据** | 来源（Cinemeta；提供密钥时使用 TMDB）、语言（默认跟随设备区域设置）、API 密钥 |
| | **同步与评分** | 评分来源（MDBList、单集评分）、追踪器快捷入口 |
| 集成 | **来源与附加组件** | 已连接提供程序概览、`stremio://` 默认处理程序注册、附加组件管理器 |
| | **Jellyfin** · **追踪器** · **YouTube** | Jellyfin、Trakt + FOSS/云端追踪器以及 YouTube 的登录和选项 |
| 本设备 | **下载** | 下载文件夹、做种、本地文件历史 |
| | **关于** | 版本、检查更新、自动备份、导出 / 恢复、源代码和反馈 |
| 账号 | **管理用户档案** | 用户档案磁贴（切换 / 编辑）、添加用户档案、名称和头像、用户档案选择器 |
| CosmiStream | **主题** | 10 款内置主题、自定义主题、JSON 导入 / 导出 |
| | **市场** | 社区附加组件目录 |

**界面缩放与文字大小。** X11 上的 Java 只能以整数倍缩放整个窗口，因此 CosmiStream 自行进行
缩放。**界面缩放**（80–200 %）缩放文字、图标和间距；**自动** 跟随你的桌面缩放比例（例如
KDE Plasma 设为 150 % 时为 135 %）或屏幕分辨率。**文字大小**（100–175 %）会在缩放的基础上进一步
放大文字。两者都在重启后生效。

**用户档案与头像。** 每个用户档案都可以使用内置头像、你自己的照片（方形裁剪），或在
彩色背景上显示其首字母。用户档案只保存在本设备上。

**主题。** Event Horizon（默认）、Cosmic Epoch、Cosmic Gold、Cosmic Latte、Midnight Violet、Deep Indigo、
Emerald Cinema、Crimson Theater、OLED Obsidian 和 Cosmic Light，以及你自己的主题（创建、导入或导出 JSON 调色板）。

**元数据。** 标题、简介和配图来自 Cinemeta（附带 metahub 海报和背景图）。提供 TMDB
密钥后，TMDB 会以你的元数据语言补充带照片的完整演职员表、预告片和人物简介；MDBList（需要密钥）和
Rotten Tomatoes 会补充 IMDb / RT / Metacritic 评分。

**备份与恢复及文件选择器。** 设置 → 关于 可将用户档案、媒体库、观看状态、主题、附加组件
和设置导出为一个便携的 JSON 文件，可恢复在桌面端或 Android 上创建的备份，并最多保留五个自动
本地快照（每天、每周或每次启动时）。自 0.3.7 起，备份还包含你的 **CloudStream 仓库
和插件**以及 **Kodi 附加组件**（16 MB 以内的 ZIP 会直接嵌入；通过仓库安装的较大附加组件会重新下载）。
由于附加组件会运行代码，恢复时会列出每个插件和附加组件及其下载主机，并只安装
你保持勾选的那些；会运行命令或脚本的设置（自定义播放器命令、VapourSynth 脚本）绝不会被
恢复。备份中包含你的附加组件 URL（通常含有 debrid 密钥）和 IPTV 登录信息，因此请妥善保管。桌面端的文件打开 / 保存 / 上传对话框使用系统自带的（Linux、BSD 和 Flatpak 上为 XDG 桌面门户，Windows 和 macOS 上为原生对话框）；在 TV 模式下或没有门户时，使用 CosmiStream 跟随主题的选择器（“位置”侧边栏、实时筛选搜索、拖放）；在 Android 上，CosmiStream 会在可用时使用系统文件选择器，在
缺少本地选择器的 Android TV 盒子和精简设备上则会自动回退到其内置的文件选择器（支持“位置”、USB/SD 存储和 MediaStore 访问）。

## Android 与 Android TV

需要 **Android 8.0（API 26）或更新版本**（使用内嵌的 libmpv，并可自动回退到 libVLC）。
设置 → 播放 → *播放器引擎* 还可以把所有
视频交给 [Just Player](https://github.com/moneytoo/Player) 播放，它是在兼容设备上播放 Dolby Vision 的不错选择
（配置文件 7 的文件会去掉增强层、以配置文件 8.1 播放；效果取决于设备硬件）。
CosmiStream 会传递标题、起始位置和流（需要请求头时通过本地中继），并在
播放结束后读回停止位置，因此续播、已看标记和继续观看都能照常工作。它也出现在
播放器的*分享与投屏*面板中，名为*在 Just Player 中打开*。

**Dolby Vision 与 HDR10+，就在应用内。** DV / HDR10+ 流在 CosmiStream 自己的播放器中播放（相同的控件、音轨、
续播、跳过片头和接下来观看）。在桌面端，引擎是搭配 libplacebo（`gpu-next`）的 mpv：它会应用 Dolby
Vision RPU（配置文件 5 的 IPT 重塑、带完整增强层的配置文件 7、配置文件 8）和 HDR10+ 元数据，并进行
逐帧动态色调映射。Dolby Vision 可通过流名称和文件本身识别（mpv 会报告
DoVi 配置文件，显示在播放器的流面板中）。设置 → 播放器 → *Dolby Vision 和 HDR10+ 模式* 可将其关闭。
Flatpak 随附 mpv 0.42、FFmpeg 9.1 和 libplacebo；AppImage 使用系统的 mpv（Dolby Vision 需要 0.36+）。
在 Android 上，应用内的 ExoPlayer（Media3）引擎会使用设备的硬件 Dolby Vision 解码器，也可以
将 Just Player 作为外部应用使用。

Android 应用提供同样的功能：首页（包括**已安装附加组件的目录行**）、发现、媒体库
（带有 `All | History | Watchlist` 筛选器，显示完整的 Trakt 与追踪器观看历史）、日历、带
流的作品页面、mpv/libVLC 播放器（音轨、在线字幕、跳过片头 / 前情提要 / 片尾、接下来观看倒计时、
SponsorBlock、HDR 策略、**全部 18 种 GLSL 超分着色器**——NVIDIA NIS、ArtCNN、Sony Reality Creation、AMD CAS、
Anime4K、FSRCNNX——以及 Stremio 风格的动画种子缓冲效果）、兼容 Stremio 的附加组件（支持原生
`stremio://` 链接处理）、**CloudStream 仓库与 `.cs3` 插件**（通过 DexClassLoader 原生运行，
并支持 WebView Cloudflare 验证和 SNI 绕过）、**社区与 Kodi 市场**以及**上传 Kodi ZIP**、
种子（在 **设置 → 流媒体** 中提供服务器状态、缓存大小、种子配置文件和转码选项）、
Jellyfin、直播电视（支持**上传本地 M3U/M3U8 与 XMLTV EPG**）和 Pluto TV、YouTube 官方剧集（通过
NewPipeExtractor）和 YouTube 页面、统一的 **设置 → 追踪器**（Trakt、MediaTracker、Ryot、Yamtrack、
Watcharr、自定义 Webhook、Letterboxd、Simkl、MDBList）、一起看、自动检测设备语言（支持
14 种语言）、在没有本地系统选择器的设备上作为后备的内置 Android 文件选择器、可使用
内置头像的用户档案、备份以及**来源**（网络来源）。设置与桌面端一致，提供搜索、分组卡片，
并在平板和电视上采用双栏布局。Android TV 使用专门的**影院电视界面**（左侧栏带有以下项目的图标和文字：
**首页**、**发现**、**纪录片**、**剧场**、**卡通**、**系列宇宙**、**直播电视**、**媒体库**和**设置**，
Stremio 风格的双重对比焦点环、
全出血大图并实时预览焦点内容、今日前 10 行、带简洁两行标题的 16:9 继续观看
卡片），会直接向 Android TV 启动器发布 **CosmiStream 主屏幕频道**和 **Play Next**（“Sıradakine geç”）继续观看
条目，并能顺利注册到 **UnifiedPush** 分发器（**Sunup**、
ntfy、NextPush），以接收来自你的
[自托管通知服务](#自托管通知服务新剧集与新上映)的上映通知。无需任何 Google 服务。

### CosmiStream TV（Android TV 应用）

**CosmiStream TV** 是同一应用的独立 APK，专为 Android TV / Google TV 盒子和智能电视构建
（`app.cosmistream.android.tv`，因此可与手机版并存安装，并拥有自己的设置）。可从
[Barış 的 F-Droid 仓库](#安装)、[Obtainium](#安装) 或发布页面获取（64 位盒子使用 `CosmiStream-TV-<version>-arm64.apk`，
较旧的 32 位盒子使用 `…-armv7.apk`，Intel 盒子使用 `…-x86_64.apk` / `…-x86.apk`）。它的应用内
更新程序只会安装适合该盒子处理器的电视版 APK。它与手机版的不同之处在于：

- **始终使用 10 英尺电视布局**，在任何设备上都是如此，并配有上述的方向键侧栏。
- **以电视的方式呈现画质。** *设置 → 视频与 HDR 管线 → 电视画面处理*（默认开启）会让
  每个视频都通过电视自身的硬件解码器直接输出到其视频平面，从而让电视的画面处理器
  充分发挥作用：**Sony Cognitive Processor XR / X1**（XR 超分、XR Contrast、XR Motion Clarity）、
  LG α、Samsung、Philips、TCL 等。此时不会使用 GLSL 着色器。如果某个文件无法以这种方式播放，
  播放器会自动回退到 mpv / libVLC。直播电视频道仍使用 mpv（IPTV 格式、快速换台）。
- **原生 HDR。** HDR10、HLG、Dolby Vision 和 HDR10+ 会使用流自身的元数据将电视切换到 HDR 模式。
  这也包括 YouTube HDR 视频（VP9.2 / 10 位 AV1），只有当屏幕报告支持 HDR 时才会选用。在
  SDR 屏幕上，或当 *HDR 协商策略* 设为 TONE_MAP / FORCE_SDR 时，HDR 由 mpv 进行色调映射。（手机
  版只有在策略设为 PASSTHROUGH 时才这样做；设为 AUTO 时它会保留 mpv 及其着色器。）
- **匹配帧率**（默认开启）：屏幕会切换到视频的帧率（23.976 / 24 / 25 / 50 /
  59.94 / 60 Hz），让电影播放时没有 3:2 抖动。播放器关闭后会恢复正常模式。
- **更快的种子：** 默认使用*快速*节点配置文件，种子串流时 Wi-Fi 保持在高性能 / 低延迟
  模式（电视盒子会激进地为 Wi-Fi 省电）。有线连接，以及在路由器允许时开启
  *设置 → 流媒体 → 打开路由器端口*，帮助最大。
- **独立的启动器集成：** 主屏幕频道、Play Next 和直播频道磁贴始终打开
  CosmiStream TV，即使同一设备上也安装了手机版。
- **适合遥控器的文件选择器：** 打开 M3U / XMLTV 文件、附加组件 ZIP、备份和图片时，始终使用
  CosmiStream 的方向键选择器（USB 驱动器、Download、Movies……），而不是面向触控的系统选择器。
- **在性能较弱的盒子上也很轻快：** leanback 风格的首页只构建屏幕上可见的卡片，使用 16 位配图，没有横幅
  动画或定时背景切换，播放缓冲区大小按盒子的内存调整，mpv 只在视频需要时才启动，
  并在 UI 线程之外关闭（离开视频或应用时不会卡死），YouTube 格式也仅限于
  盒子能够硬件解码的格式（在不支持 VP9 / AV1 的盒子上为 H.264）。电视应用没有下载功能，也没有直播电视
  录制功能（两者都是手机 / 平板功能）；回看观看可以正常使用。
- **YouTube 在主播放器中播放：** YouTube 视频、预告片和 YouTube 直播频道都在 CosmiStream 自己的
  播放器中打开，支持续播和 SponsorBlock。
- **紧跟内容的启动器频道：** 热门 / 即将上映 / 媒体库频道，以及一个由你加星标的频道
  （iptv-org、Famelack、Pluto TV……）组成的**直播电视**频道，带有台标，磁贴获得焦点时会直接在磁贴上
  播放该频道的直播。这些频道使用你在 *设置 → 主题 → 应用图标* 中选择的应用图标。

## 文件与隐私

CosmiStream 没有账号、广告、分析或遥测。在 GNU/Linux 上，所有数据都保存在
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` 中（Flatpak 使用其自身沙盒化的配置目录）：

| 文件 / 文件夹 | 内容 |
| --- | --- |
| `profiles.txt`, `avatars/` | 用户档案名称和头像 |
| `playback.properties` | 应用和播放器设置（`ui.zoom`、`player.engine`、`skip.intro`……） |
| `library.txt`, `watched.txt` | 媒体库和已看标记 |
| `addons.txt`, `addons/` | 已安装的 Stremio 附加组件及其缓存的清单 |
| `kodi-addons.json`, `kodi-addons/` | 上传的 Kodi 附加组件与仓库 ZIP 压缩包 |
| `trakt.properties`, `trakt_state.json` | Trakt 令牌（权限 600）和同步 / 历史状态 |
| `trackers.properties`, `trackers_state.json` | 其他追踪器的令牌 / 密钥（权限 600）和缓存的历史 |
| `jellyfin.properties` | Jellyfin 服务器和访问令牌（权限 600） |
| `youtube.json` | YouTube 订阅、稍后观看、历史 |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | 直播电视收藏和上传的 M3U 播放列表 |
| `web_sources.txt` | 你的网络来源 |
| `downloads.json`, `local_media.json` | 下载列表和本地文件历史 |
| `themes/` | 自定义主题 |
| `backups/` | 自动备份 |
| `marketplace-*.json`, `marketplace-kodi.xml` | 市场目录缓存（Stremio 与 Kodi） |

在桌面端，配置文件夹仅对你的用户可见（权限 700），存有密钥或令牌的文件权限为 600。
在 Android 上，附加组件 URL、IPTV 登录信息和一起看密码不会进入 Android 的云备份和
设备迁移，令牌也会从日志消息中删除。

使用的网络服务：Cinemeta / metahub（标题和配图）、你安装的附加组件、打开市场时使用的市场目录
（stremio-addons.net、api.strem.io、mirrors.kodi.tv 以及任何上传的 Kodi 仓库）、
添加密钥后的 TMDB / MDBList、Wikidata 和 Wikipedia（系列宇宙、简介、片名）、Wikimedia Commons（系列宇宙
标志）、用于视频网站来源和粉丝作品的 Internet Archive、Odysee、PeerTube、BitChute 及其他视频网站、
在没有 TMDB 密钥时提供季海报的 TVmaze（设置 → 元数据 →
*季海报*）、提供跳过时间戳的 IntroDB / AniSkip / ani.zip / TheIntroDB、开启种子索引搜索时的
Bitsearch / BT4G、Trakt（评分、评论和相关作品；仅在你登录时才涉及你的账号）、
你连接的任何其他观看追踪器（MediaTracker、Ryot、Yamtrack、Watcharr、Letterboxd
RSS、Simkl、MDBList 或自定义 webhook）、YouTube（通过 yt-dlp / NewPipeExtractor）、SponsorBlock、字幕附加组件、
用于直播电视的 iptv-org 和 Pluto TV、用于检查更新的 CodeFloe、你为一起看选择的 Syncplay 服务器，
以及串流种子时的 BitTorrent 节点。种子节点能看到你的 IP 地址（建议使用 VPN），
UPnP / NAT-PMP 路由器端口映射默认关闭，除非你手动开启（设置 → 流媒体 → 打开路由器端口）。

作品页面还会向 TVmaze 查询剧集的本来名称、流媒体平台和单集简介，向 tabii 查询其剧集的简介，并向 National Theatre at Home、Marquee TV 和 Globe Player
的目录查询舞台作品。平台标志从各平台自己的网站或 TMDB 加载。

## 安全

- **附加组件沙盒：** 在桌面端，CloudStream `.cs3` 插件在应用之外运行，每个仓库一个工作进程（同时最多四个），每个 Kodi
  附加组件在独立的 Python 进程中运行。它们保留互联网访问；返回的一切内容（流 URL、请求头、字幕）都会经过校验。没有可用的沙盒时
  它们不会运行。设置 → 附加组件 → **插件沙盒** 会显示当前模式。
  - **GNU/Linux：** **bubblewrap** 隐藏你的主目录、CosmiStream 的令牌、D-Bus 和显示器；在 x86_64 和 ARM64 上，seccomp 过滤器还会
    阻止 Unix 套接字。插件对转换后的代码只能读取。
  - **Flatpak：** 使用相同 seccomp 过滤器的 `flatpak-spawn --sandbox` 子沙盒。
  - **Windows：** AppContainer（仅互联网，无法访问你的文件），并用作业对象（job object）限制进程数和内存。
  - **macOS：** 无法访问你的文件、钥匙串或 CosmiStream 令牌的 `sandbox-exec` 配置。
  - CI 在 Windows 和 macOS 上运行应用的沙盒自检；除此之外，这两个沙盒很少被使用过。
  - **BSD 和 GNU/Hurd：** 没有沙盒，因此附加组件不会运行。
- **Android 上的附加组件：** CloudStream 插件在没有任何权限、没有网络的隔离进程中运行（由应用代为连接）。Kodi 附加组件经过加固，
  但请当作它们可以访问 CosmiStream 能访问的一切（包括你的账号）：只安装你信任的附加组件。
- **附加组件信任：** 添加 CloudStream 仓库或安装 Kodi ZIP 时会请求一次确认，插件
  只通过 HTTPS 下载，每个已安装的 `.cs3` 都按 SHA-256 固定，并在加载前进行校验。Kodi
  附加组件的依赖会在安装前列出，供你批准。
- **签名更新：** 每个发布都附带 `SHA256SUMS` 和 `SHA256SUMS.sig`（Ed25519）。桌面端更新程序会用
  内置于应用中的公钥校验这两者；Android 更新由 APK 签名密钥保护。
- **网络：** 附加组件无法将请求重定向到你的本地网络，Jellyfin 和 Kodi 凭据绝不会跟随
  重定向，磁力链接和来自其他应用的链接在播放前会先询问，mpv 始终验证 TLS 证书。
- **报告：** 请通过 CodeFloe 或 GitHub 仓库私下报告安全问题。

## 从源代码构建

### 桌面端（GNU/Linux；同一个 jar 可在所有桌面系统上运行）

需要 **JDK 17+** 和 **Gradle**（用于共享的 `:core` 模块）：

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

对于其他系统，请把 jar 复制到 `dist/desktop-jars/`，然后运行 `packaging/build-jpackage.sh windows`（在
Windows 上，需要 JDK 17+ 和 7-Zip）或 `packaging/build-jpackage.sh macos`（在 macOS 上），或运行 `packaging/build-portable.sh`
构建 BSD / GNU/Hurd tarball。`packaging/natives/README.md` 说明了 FreeBSD 和 GNU/Hurd 的 libtorrent 构建方法。

`desktop/cloudstream-bridge/build.sh` 会构建一个小型适配器 jar，让桌面应用能够运行 CloudStream `.cs3`
插件（包括它们自己的搜索、剧集查找、`loadLinks` 和提取器），使其流可以直接在
来源面板中播放。它所使用的插件运行时（CloudStream 的 JVM 库、Kotlin、OkHttp、Jsoup 和 dex2jar，约 24 MB，
在 `desktop/src/main/resources/cloudstream/runtime.lock` 中按 SHA-256 固定）会在首次使用 CloudStream 插件时
由应用下载。没有适配器时，应用会回退到一个简单的网页抓取器。CloudStream
请求会拆分 TLS ClientHello，使 ISP 的主机名（SNI）过滤不会重置连接；设置
`COSMISTREAM_SNI_BYPASS=0` 可关闭此功能。来自插件的磁力 / `.torrent` 链接可以像
Torrentio 的一样串流和下载。位于 Cloudflare 验证之后的网站会在已安装的 Chromium 系浏览器（Chromium、
Chrome、Brave、Edge、Vivaldi 或 `COSMISTREAM_BROWSER`）中使用其专属的 CosmiStream 配置文件打开；只有当验证需要点击时，
窗口才会出现在屏幕上，获得的 clearance cookie 会在该网站上重复使用。

在 Android 上，设置 → 来源与附加组件 → CloudStream 插件 可添加仓库并安装 `.cs3` 插件，
它们基于随附的 CloudStream 库原生运行（DexClassLoader）；Cloudflare 验证使用 WebView。

启动器会传递 `--add-exports=java.desktop/sun.awt` 和 `--add-opens=java.desktop/sun.awt.X11`，以便 mpv 能够
（通过其 X11 窗口 id）嵌入 X11/XWayland 上的窗口。原生 Wayland 模式（设置 → 播放器 → 视频
窗口，或在纯 Wayland 会话中自动后备）通过 JSON IPC 直接在 Wayland 上运行 mpv，不需要
X11 窗口 id。

- **AppImage：** `packaging/build-appimage.sh`（使用 AppImageKit 的 `appimagetool`；AppDir 生成在
  `dist/CosmiStream.AppDir` 下）。
- **Flatpak：** `packaging/build-flatpak.sh`（Freedesktop 26.08 运行时配合 OpenJDK 17 扩展；清单
  位于 `packaging/flatpak/`）。

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

发布签名会从环境变量中读取 `COSMISTREAM_KEYSTORE`（路径）、`COSMISTREAM_KEYSTORE_PASSWORD`、`COSMISTREAM_KEY_ALIAS` 和
`COSMISTREAM_KEY_PASSWORD`；没有这些变量时，发布版 APK 会使用调试密钥签名。R8 keep
规则位于 `android-app/proguard-rules.pro`。

## 自托管通知服务（新剧集与新上映）

`notifier/` 是一个可选的自托管服务（Java 17，无第三方依赖，GPLv3），它使用 Cinemeta 的上映数据，
为已关注剧集的新剧集以及已关注电影的即将上映和已上映信息，向 Android 应用发送
**UnifiedPush** 通知。消息采用标准 WebPush（RFC 8291 加密、
VAPID 签名），因此可与 ntfy 等任何 UnifiedPush 分发器配合使用。

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

请将它放在 TLS 反向代理之后，并在应用中输入它的 URL 和令牌。每台设备还会注册自己的
随机密钥，因此其他令牌持有者无法更改或删除它的订阅；推送端点必须是公开的 HTTPS
主机，`/test` 有速率限制。配置、HTTP API 和负载格式请参阅
[`notifier/README.md`](notifier/README.md)。

## 自动构建与发布

`.github/workflows/build.yml` 会在推送和拉取请求时构建经 R8 压缩的 Android 发布版 APK（每个 ABI 一个，外加一个通用 APK）、
GNU/Linux AppImage、Flatpak 包、Windows 安装程序和 zip、macOS 磁盘映像、BSD / GNU/Hurd
便携版 tarball、Tizen 和 webOS 电视软件包以及 notifier jar（外加一次容器镜像冒烟构建）。
在 CI 中，请设置仓库机密 `COSMISTREAM_KEYSTORE_B64`（base64 编码的密钥库）以及上述三个签名
机密；R8 映射文件会作为构建产物上传，用于对崩溃堆栈进行反混淆。所有 action 都固定到
提交 SHA，appimagetool 和 AppImage 运行时也已固定并经过校验和验证。

匹配 `v*` 的标签会使用 `COSMISTREAM_UPDATE_SIGNING_KEY` 机密（Ed25519，PKCS#8 PEM；
缺少该机密时发布会失败）为 `SHA256SUMS` 文件签名，并将它、它的 `SHA256SUMS.sig` 以及构建产物发布到 GitHub Release；
同一个作业还会通过 `packaging/forgejo-release.sh` 将它们镜像到对应的 [CodeFloe 发布](https://codefloe.com/BarisBayraktar/CosmiStream/releases)（Obtainium 和
Barış 的 F-Droid 仓库的来源），必要时会创建该发布。为了远低于
CodeFloe 的附件配额，主要资源（ARM APK、AppImage、Flatpak 和 notifier jar）只为最近 3 个发布
直接上传到 CodeFloe，而体积较大的通用 APK 和 x86/x86_64 APK——以及较旧或已被取代发布中的附件——
则以指向 GitHub Release 的 Forgejo 外部发布资源形式链接。
带有 `-suffix` 的标签（例如 `v0.2.0-beta.1`）会成为预发布版本。所有内容都只在 GitHub 运行器上构建，
如果 CodeFloe 的 Actions 拾取了该工作流，这些作业会自动跳过。镜像步骤需要一个
`CODEFLOE_TOKEN` 机密（具有仓库写入权限的 CodeFloe 访问令牌），并且在缺少发布签名机密时
会拒绝发布，因此使用调试密钥签名的 APK 绝不会进入 CodeFloe。

## 测试状况

截至 0.7 版，哪些内容经过了检查以及如何检查。[安装](#安装)中的
“实验性”表示该平台由 CI 构建并检查，但在真实设备上的使用还很少。

**每次推送时由 CI 检查**（GitHub Actions，[`build.yml`](.github/workflows/build.yml)）：

| 软件包 | 自动检查 |
|---|---|
| Android 和 Android TV APK | core 单元测试（`:core:jvmTest`）、使用 R8 的发布构建 |
| GNU/Linux AppImage 和 Flatpak | core 单元测试、构建 |
| Windows `.msi` 和 `.zip` | 仅构建（尚无启动检查）；插件沙盒自检 |
| macOS `.dmg`，Apple Silicon 和 Intel | 从 `.dmg` 启动的应用运行 45 秒且不产生崩溃报告，并截图（Apple Silicon 版截图显示用户档案界面、macOS 菜单栏中的菜单以及主题化标题栏）；随附的 libtorrent4j 库可以加载，种子会话运行 15 秒；检查启动器和 Java 运行时是否与 `.dmg` 的 CPU 相符；插件沙盒自检 |
| Intel macOS libtorrent4j 库 | 从 libtorrent4j 的 v2.1.0-35 源代码构建；与上游比较导出的 JNI 函数，进行原生和 Java 冒烟测试，仅链接系统库 |
| Samsung Tizen / LG webOS 应用 | JavaScript 检查 |
| 自托管通知服务 | 单元测试 |
| FreeBSD / GNU/Hurd 种子库（发布标签） | 在虚拟机中构建；原生冒烟测试，在 FreeBSD 上进行 Java 冒烟测试 |
| 发布 | 对 `SHA256SUMS` 签名，并用应用的更新密钥验证签名 |

**手动试用过：**

- GNU/Linux（X11 和 Wayland 上的 KDE Plasma）：AppImage 和 Flatpak，包括应用自己的标题栏和
  Plasma 面板中的全局菜单。
- Android：在手机、平板、Android TV 盒子（Allwinner H618：运行良好，偶尔稍慢）以及
  虚拟机中运行 APK。
- Windows：在虚拟机中运行 `.msi` 安装程序（便携版 `.zip` 尚未测试），包括应用自己的标题
  栏。
- Samsung Tizen / LG webOS 应用：作为网页在桌面浏览器中运行。

**尚未测试，欢迎测试者：** 维护者无法测试以下内容。如果你可以，请试用最新版本，
并[提交 issue](https://codefloe.com/BarisBayraktar/CosmiStream/issues)，说明哪些可用、哪些不可用
（设置 → 关于 → 报告问题 会自动填写你的系统信息）。

- 在真实电视上运行 Samsung `.wgt` 和 LG `.ipk`（目前只试过浏览器版本）。
- 手动测试 macOS：Apple Silicon `.dmg` 和 Intel `.dmg`，CI 启动检查之外的部分（下面的 macOS 虚拟机
  始终没能完成 Ventura 的安装，因此暂时搁置）。
- Windows：便携版 `.zip`（CI 只构建它，目前还没有启动检查）。
- 在更多盒子和电视上运行 CosmiStream TV，例如 Sony Android TV（请从 设置 →
  关于 → 应用日志 中发送 `CosmiFrames` 行；它们会说明设备获得了哪种渲染配置）。

**像低端电视盒子那样测试 CosmiStream TV。** `packaging/android-tv-emulator.sh [app.apk]` 会创建并启动一个
模拟 Allwinner H618 盒子的 Android TV 12 模拟器（4 核、4 GB 内存、384 MB Java 堆、仅 32 位的
用户空间），并安装指定的 APK。请使用 `x86` APK：它像此类盒子上的 `armeabi-v7a` 一样在 32 位进程中运行。
`SLOW_CORES=1` 让它运行在混合架构 Intel CPU 的能效核（E 核）上，`HEAP_MB` / `RAM_MB` / `CORES` 可修改其余参数。它
需要 KVM 和显示器；崩溃信息可通过 `adb logcat -b crash -d` 查看，也会在下次启动时出现在应用自己的报告中。

**在没有 Mac 的情况下测试 Intel macOS 应用。** `packaging/macos-vm-qemu.sh` 使用
OpenCore（固定版本的 [OSX-KVM](https://github.com/kholia/OSX-KVM) 方案）在 QEMU/KVM 中运行 macOS Ventura：它会从 Apple 下载 Ventura 的恢复映像，
创建磁盘并启动安装程序（之后使用 `--no-installer`，用 `--delete` 删除虚拟机；
下载的文件会保留在 `~/.cache/cosmistream-macos-vm` 中，直到你删除该文件夹）。它
需要支持 VT-x 的 Intel CPU、设置了 `ignore_msrs=1` 的 KVM（脚本会打印相应命令），如需窗口还需要 QEMU 的 GTK
或 SDL 后端（在 Arch 上为 `qemu-ui-gtk`；没有的话，画面通过 VNC 显示在 `localhost:5900`）。
`packaging/macos-vm.sh` 在 VirtualBox 中做同样的事，但 Ventura 的恢复环境并非在每台主机上都能识别 VirtualBox 的键盘。
Apple 的许可协议只允许在 Apple 硬件上运行 macOS 虚拟机。现状：在目前唯一试过的那台 PC 上，Ventura 的
安装没能完成（内核崩溃）；这些脚本会保留下来，留给想要继续推进的人。

## 项目结构与更多文档

| 路径 | 说明 |
| --- | --- |
| `core/` | Kotlin Multiplatform 共享逻辑：提供程序、元数据、跳过 / 接下来观看、播放模型、更新程序 |
| `desktop/` | 面向 GNU/Linux、Windows、macOS、BSD 系统和 GNU/Hurd 的桌面应用（Java Swing、通过 JSON IPC 控制的嵌入式或原生窗口 mpv、libtorrent4j） |
| `tv-app/` | Samsung Tizen / LG webOS 电视网页应用 |
| `android-app/` | Android 和 Android TV 应用 |
| `notifier/` | 可选的自托管 UnifiedPush 通知服务 |
| `packaging/` | AppImage、Flatpak、Windows / macOS（jpackage）、BSD / GNU/Hurd 便携版和 Libre tarball、libtorrent 原生库、AppStream 元数据、发布脚本 |
| `guix.scm` | GNU Guix 软件包：CosmiStream Libre（从源代码构建，GNU/Linux-libre）及其网页应用（GNU/Hurd） |
| `fastlane/` | F-Droid / 应用商店元数据和更新日志 |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)：架构概览
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md)：Stremio 附加组件协议、Trakt、Jellyfin、Kodi 和种子的边界
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md)：播放管线、跳过片段、接下来观看和 HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md)：计划

## 许可证

CosmiStream 是自由软件：你可以依据自由软件基金会发布的
[GNU 通用公共许可证](LICENSE)的条款重新分发和/或修改它，许可证版本可以是第 3 版，
也可以是（由你选择）任何更新的版本。

各安装包还包含哪些内容：[第三方声明](THIRD-PARTY-NOTICES.md)（英文）。
