<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream（ダーク）" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream（ライト）" width="180" />
</p>

# CosmiStream

[![Obtainium で入手](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Barış の F-Droid リポジトリで入手](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · **日本語** · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream は、**GNU/Linux**、**Android**、**Android TV** 向けの、自由（GPLv3+）でプライバシーを最優先するメディアセンターです。
**Windows**、**macOS**、**BSD 系**（FreeBSD、OpenBSD、NetBSD、DragonFly BSD）、**GNU/Hurd**、
**Samsung（Tizen）/ LG（webOS）スマート TV** 向けの実験的なビルドもあります。
アドオンのストリーム、torrent、自分の Jellyfin / Emby / Silo サーバー、ローカルファイル、ライブ TV、YouTube の公式
コンテンツを 1 つのプレーヤーにまとめます。Trakt、FOSS およびクラウドの視聴トラッカー、リリースカレンダー、
Android TV と PC の両方で使える 10 フィート TV UI、Watch Together を備え、広告、アナリティクス、アカウント、Google サービスは一切ありません。

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **人の目によるレビューを歓迎します。** コードを読んだり、ビルドを試したり、セキュリティを確認したりした際は、[CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream) で issue または pull request を開いてください。どんな指摘も助けになります。
>
> **AI の利用に関する開示.** 私はメディアセンターアプリの開発経験のない天体物理学の学生です。そのため CosmiStream は、私の指示、テスト、レビュー、
> 改良の繰り返しのもとで、AI の多大な支援を受けて開発されました。
>
> 透明性のために、私は AI の支援を受けたソフトウェアプロジェクトを、Codeberg ではなく CodeFloe でホストし、必要に応じて
> GitHub にミラーしています。Codeberg のアカウントは、研究用のものと、AI の支援を受けていない、またはごくわずかしか受けていない
> ソフトウェアのために使っています。
>
> CosmiStream は引き続き自由ソフトウェアです: ソースコードは公開されており、AI の支援を受けていることは公に開示されており、
> コミュニティによるレビューと貢献を歓迎します。

## スクリーンショット

### TV とスマートフォン

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Android TV とスマートフォンのホーム" />
      <h3>ホーム</h3>
      人気作品のビルボード、今日のトップ 10、そして Cinemeta、アドオン、Jellyfin、Trakt の各行。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="Android TV とスマートフォンのシリーズのページ" />
      <h3>作品ページ</h3>
      評価、キャスト、シーズン、そしてアドオン、torrent、プラグイン、Jellyfin からのすべてのストリームを 1 つのリストに。
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="Android TV での映画のキャストと予告編" />
      <h3>キャスト、エピソード、予告編</h3>
      アートワーク付きのシーズンとエピソード、キャスト、そしてアプリ内で再生できる予告編。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Android TV のカートゥーンとスマートフォンの発見" />
      <h3>発見、ドキュメンタリー、カートゥーン</h3>
      種類とジャンルで探せるほか、無料のドキュメンタリー、カートゥーン、舞台作品をそれぞれのサイトから視聴できます。
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Android TV のライブ TV チャンネル一覧" />
      <h3>ライブ TV</h3>
      国別・カテゴリ別の無料チャンネル、Pluto TV、自分の M3U プレイリスト、Xtream Codes と Stalker ポータルを、
      番組表とキャッチアップ付きで。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Android TV でライブプレビュー付きの字幕の外観設定" />
      <h3>字幕</h3>
      自分の言語のオンライン字幕と、そのサイズ、色、背景をライブプレビューで調整。
    </td>
  </tr>
</table>

### デスクトップ

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="GNU/Linux のデスクトップアプリのホーム" />
      <h3>ホーム</h3>
      GNU/Linux、Windows、macOS、BSD 系で同じライブラリを、CosmiStream 独自のタイトルバーを持つウィンドウで。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="デスクトップアプリでシーズンとエピソードが表示されたシリーズのページ" />
      <h3>作品ページ</h3>
      シーズン、エピソード、評価、すべてのソース、そして続きから再生するための位置の記憶。
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="コントロールが表示されたデスクトップのプレーヤー" />
      <h3>プレーヤー</h3>
      ウィンドウ内の mpv（Wayland ではネイティブ）に、字幕、ストリーム、キャスト、Watch Together。
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="デスクトップアプリで番組表が表示されたライブ TV チャンネル" />
      <h3>ライブ TV</h3>
      国別・カテゴリ別のチャンネルと現在・次の番組、さらに Xtream Codes、Stalker ポータル、自分の
      プレイリスト、キャッチアップ、録画。
    </td>
  </tr>
</table>

### 設定

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="インターフェース設定" />
      <b>インターフェース</b><br />ズーム、テキストサイズ、言語、TV モード、タイトルバー、ナビゲーションのレイアウト。
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="ライブプレビュー付きの字幕の外観設定" />
      <b>音声と字幕</b><br />言語、オンライン字幕、そしてライブプレビュー付きの見た目の調整。
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="プレーヤー設定" />
      <b>プレーヤー</b><br />プレーヤーエンジン、Dolby Vision、ハードウェアデコード、サラウンド音声、スキップ区間。
    </td>
  </tr>
</table>

## 目次

- [スクリーンショット](#スクリーンショット)
- [主な機能](#主な機能)
- [変更履歴](#変更履歴)
- [インストール](#インストール)
- [はじめに](#はじめに)
- [デスクトップガイド](#デスクトップガイド)
  - [ホーム、見つける、ライブラリ、カレンダー](#ホーム見つけるライブラリカレンダー)
  - [フランチャイズ](#フランチャイズ)
  - [作品ページとストリーム](#作品ページとストリーム)
  - [プレーヤー](#プレーヤー)
  - [ライブTV と IPTV](#ライブtv-と-iptv)
  - [YouTube](#youtube)
  - [Watch Together](#watch-together)
  - [ダウンロードとローカルファイル](#ダウンロードとローカルファイル)
  - [アドオン、マーケットプレイス、Web ソース](#アドオンマーケットプレイスweb-ソース)
  - [Jellyfin、Emby、Silo](#jellyfinembysilo)
  - [Trakt と視聴トラッカー](#trakt-と視聴トラッカー)
  - [設定リファレンス](#設定リファレンス)
- [Android と Android TV](#android-と-android-tv)
  - [CosmiStream TV (Android TV アプリ)](#cosmistream-tv-android-tv-アプリ)
- [ファイルとプライバシー](#ファイルとプライバシー)
- [セキュリティ](#セキュリティ)
- [ソースからのビルド](#ソースからのビルド)
- [セルフホスト型通知サーバー](#セルフホスト型通知サーバー-新エピソードとリリース)
- [自動ビルドとリリース](#自動ビルドとリリース)
- [テスト状況](#テスト状況)
- [プロジェクト構成と関連ドキュメント](#プロジェクト構成と関連ドキュメント)
- [AI の利用に関する開示](#ai-disclosure)
- [ライセンス](#ライセンス)

## 主な機能

- **すべてを 1 つのライブラリに:** Stremio 互換アドオン、**CloudStream の `.cs3` リポジトリとプラグイン**
  （Android ではネイティブに、GNU/Linux では dex2jar ブリッジ経由で動作し、ソースに直接ストリームを表示）、Kodi のアドオン
  およびリポジトリ ZIP（デスクトップではアプリ内の Kodi ブラウザーと Python ランタイム付き）、ダウンロードしながら
  ストリーミングする torrent、Jellyfin（映画、シリーズ、音楽、写真、書籍）、ローカルファイル、ダウンロード、ライブ TV / IPTV、Pluto TV、
  認証済み YouTube チャンネルの公式フルエピソード。
- **フランチャイズ:** Star Trek、Star Wars、MCU、DC、MonsterVerse、中つ国、Doctor Who など。
  それぞれにシリーズ、映画、ドキュメンタリー、**特典映像**、**ファン作品**（Axanar、Roddenberry
  Archive、その他のファン映画を制作者が公開している場所から直接再生）があり、Wikidata、
  手作業で確認したリスト、YouTube から集めています。
- **GPU アップスケーリング付きの本格的なプレーヤー:** X11/XWayland ではウィンドウに埋め込まれ、Wayland ではネイティブに動作する mpv
  （分数スケーリング、VRR、Wayland HDR に対応。フォールバックに VLC、または任意の外部プレーヤーを選択可能）。トラック
  選択、再生中のリリースに合わせたオンライン字幕（コントロール表示中はその上に移動）、
  イントロ / あらすじ / クレジットのスキップ、次に見る、SponsorBlock、HDR 処理、torrent のピアの
  状態表示、デスクトップと Android の両方で使える **18 種類の GLSL アップスケーリング・シャープニングプリセット**（NVIDIA NIS、ArtCNN ニューラルアップスケーリング、Sony Reality Creation
  XR 風、AMD CAS、Anime4K v4、FSRCNNX）、さらに GNU/Linux では任意の **VapourSynth / NVIDIA
  RTX VSR（`.vpy`）** フィルターフック。
- **同期とトラッカー:** 統合された **設定 → トラッカー** で、Trakt（スクロブル、ライブラリ内での完全な視聴履歴、
  双方向のウォッチリストと次に見る）と、FOSS のセルフホスト型トラッカー（**MediaTracker**、**Ryot**、
  **Yamtrack**、**Watcharr**、カスタム Jellyfin/JSON Webhook）、クラウドトラッカー（**Letterboxd**、**Simkl**、
  **MDBList**）、**AniList / MyAnimeList** のアニメリスト進捗をまとめて管理。作品ごとの視聴済みバッジと、フォロー中のシリーズの
  リリースカレンダー。
- **10 フィートのシネマ TV UI（Android TV、Samsung / LG、PC）:** Android TV では左側のアイコンレール、
  Samsung / LG では上部バーを備えたシネマレイアウト（**ホーム**、**発見**、**ドキュメンタリー**、**劇場**、**カートゥーン**、Android TV では **フランチャイズ**、
  **ライブ TV**、**ライブラリ**、**設定**）。テーマのアクセントカラーの細いフォーカスリングで、フォーカスしたポスターが
  Android TV ランチャーのカードのように浮き上がります。全面表示のヒーローとフォーカス時のライブプレビュー、番号付きの「今日のトップ 10」行、すっきりした 2 行の
  カードキャプション、アニメーション付きの torrent バッファリング表示、**Android TV のホーム画面チャンネルと「次に再生」の同期**（スター付きチャンネルの
  ライブ TV チャンネルで、フォーカスするとライブ再生）、PC でのスムーズなリモコン / キーボード操作、そしてデスクトップ PC での
  TV モードの即時切り替え（`Ctrl+Shift+T`）。
- **Watch Together:** Syncplay プロトコルを使った友人との同期再生（デスクトップ、Android、TV）。
- **アドオンマーケットプレイスとホームのカタログ:** stremio-addons.net、Stremio の公式コレクション、Kodi の公式リポジトリから
  700 以上のコミュニティアドオンを閲覧・インストール（Kodi のアドオンやリポジトリの `.zip`
  アーカイブのアップロード、ネイティブの `stremio://` リンクにも対応）。インストールしたカタログアドオンは自動的にホームの行として表示されます。
- **自分好みに:** **14 言語** に対応したデバイス言語の自動検出（設定 →
  インターフェース で手動変更も可能）、内蔵のプロフィール画像または自分の写真を使えるローカルプロファイル、テーマに合わせて色付けされる
  「プロファイルを選択」画面の描画背景（天文とシネマ、SF、コミック）、10 種類のテーマとカスタム JSON テーマ、
  デスクトップではシステムのファイルダイアログ（TV モードと、システムのファイルピッカーがない Android / Android TV
  デバイスではテーマ対応の独自ファイルピッカー）、インターフェースのズームとテキストサイズ、バックアップと復元。
- **デスクトップになじむ:** アプリのテーマで描画されるタイトルバー（Breeze 風: アプリアイコン、∨ ∧ と円形の閉じるボタン、
  角丸。ダイアログはタイトルを中央に表示）を Windows で、また任意で GNU/Linux、BSD、GNU/Hurd で使用可能。macOS ではネイティブの
  信号機ボタン付きのテーマ対応タイトルバー。メニュー（**ファイル**、**移動**、**表示**、**ヘルプ**）はデスクトップのグローバルメニューに表示されます: X11 と Wayland の
  Plasma のパネル、Unity 風のパネル、macOS のメニューバー。
- **プライベートで堅牢:** 広告なし、アナリティクスなし、テレメトリなし、アカウントなし。すべてはデバイスに保存されます。
  デスクトップ（GNU/Linux、Windows、macOS）では CloudStream と Kodi のアドオンはホームフォルダーにアクセスできないサンドボックス内で動作し、デスクトップの
  アップデートはリリース署名の検証に成功した場合にのみインストールされます（[セキュリティ](#セキュリティ) を参照）。

## 変更履歴

最新のバージョンです。完全なノートは[すべてのリリース](https://codefloe.com/BarisBayraktar/CosmiStream/releases)にあります。デスクトップ、Android、Android TV のアプリは、更新をインストールする前に **新機能** を表示し、お使いのバージョン以降の各バージョン（最大で直近 10 件）のノートを示します。

**0.7.10**

- PC・Android・YouTube のピクチャーインピクチャーを刷新（±10秒・角スナップ・ライブTVチャンネル切替・正確なアスペクト比）
- PC アプリ背景を追加（設定 → テーマ）：星空、コズミック星雲、オーロラ、星座、シネマグロー、カスタム画像
- アドオン一覧に実際のロゴを表示し、ライブプレビュー付き「アドオンを追加」ダイアログを刷新
- ホバー予告編プレビューに音声・読み込み表示を追加し、「視聴を続ける」カードにも対応
- 全13言語でシリーズ詳細に「新しいエピソードの通知を受け取る」トグルを追加
- カレンダーのガタつきを修正し、Google カレンダー / `.ics` エクスポートメニューを刷新

**0.7.9**

- カレンダーがスマートフォンとテレビでも使えるようになりました。フォロー中のシリーズのエピソードを月ごとに表示します
- 今後のエピソードをすべて、または 1 つだけ自分のカレンダーに追加できます。テレビではスマートフォン用の QR コードを表示します
- 英語のまま残っていた数百のテキストを翻訳し、多くの細かな不具合を修正しました
- 設定の検索で、各ページ内の項目も見つかるようになりました
- Android TV：エピソードの終わりに次のエピソードをリモコンで再生できるようになり、字幕が見つからないときのメッセージが映像を隠さなくなりました
- Samsung, LG：次に見る：次のエピソードが自動で始まるか、先に確認します（設定 → 再生）

**0.7.8**

- 作品ページに視聴できるサービスをロゴ付きで表示。舞台作品は National Theatre at Home、Marquee TV、Globe Player のページへ、演劇ページには舞台配信サービスの一覧を表示
- プロフィールごとにテーマとアクセントカラーを設定可能
- お使いの言語で制作されたシリーズは本来のタイトル（「Çırak」）で表示。不足していたエピソードのあらすじを、可能な場合はお使いの言語で補完
- テレビや他の端末での Trakt サインイン: QR コードをスキャンしてスマートフォンで承認するだけで、入力は不要
- 作品が見つからないソースに「検索に失敗しました」と表示しなくなりました
- 検索欄とリストメニューを翻訳。Android TV のサイドバーで名前が途切れなくなりました
- 端末の強制ダークモードでボタンが暗くなったり、タイトルの背後が光ったりしなくなりました
- Samsung, LG: 視聴できるサービス、プロフィールごとのテーマ、お使いの言語でのタイトルとエピソードのあらすじに対応。使用中のプロフィール名を変更しても別のプロフィールに切り替わらなくなりました

**0.7.7**

- ポスター、ホーム、作品ページ、プレーヤーの作品名をメタデータの言語で表示（翻訳がある場合）
- 固有の名前がないエピソードはアプリの言語で表示
- 日付はアプリの言語の形式で表示

**0.7.6**

- Android, Android TV: プラグインをインストールまたは削除してもリストが飛ばなくなり、ページは更新時も位置を保ちます
- デスクトップ: メモリ使用量が減り、インストールしたばかりの CloudStream プラグインが半分以下の時間で使えるようになりました
- デスクトップ: ホーム、見つける、ライブTVのスクロールがより滑らかに
- ライブTV：放送中の番組が次の番組として表示されなくなりました
- ポスターに「劇場公開中」と「舞台上演中」のバッジ
- 次回の更新から、新機能がアプリの言語で表示されます

**0.7.5**

- **Android アプリを小型化**：スマートフォン版は約 37 MB、Android TV 版は約 15 MB 小さくなりました。
- **ホームから再開**：エピソードを見終わると、次のエピソードが同じソースで始まります。
- **外部プレーヤー**：デスクトップと Android のプレーヤーに専用ボタンを追加。スマートフォンではボタンを減らし、タブ付きパネルにまとめました。同期、画面、HDR は「その他」にあります。
- **HDR バッジ**：プレーヤーが HDR10、HDR10+、HLG、Dolby Vision を表示します。
- マーケットプレイスにコミュニティの CloudStream リポジトリを追加。作品を開き直してもソース一覧の項目が消えなくなりました。
- アップデート、新機能、メッセージのウィンドウを一新し、翻訳を多数追加しました。

**0.7.4**

- **アドオンをあなたのデータから隔離**：Android では CloudStream プラグインが隔離されたプロセスで動作し、端末が対応していれば Kodi アドオンも同様です。Windows と macOS でもアドオンがサンドボックス内で動作するようになり、GNU/Linux ではサンドボックスなしでは動作しなくなりました。
- **同じソースで再開**：再生、「視聴を続ける」、次のエピソードが、前回使用したソースで始まります（デスクトップ、Android、Android TV）。
- **サラウンド音声**：Samsung / LG のテレビ向けに変換した音声が 5.1 を維持し、デスクトップと Android に音声パススルーの設定が加わりました。
- マーケットプレイスがデスクトップと Android の「アドオン」に入り、CloudStream プラグインにも対応しました。
- Android / Android TV：ホームの行を非表示にしたり並べ替えたりでき、「戻る」で同じ位置に戻ります。TV アプリは約 40 MB 小さくなり、アドオンのカタログを表示します。
- デスクトップ：システムのファイルダイアログ、プレーヤーのストリームパネルの HDR 表示、Windows 用の `.exe` インストーラー。
- Trakt の同期でライブラリの項目が削除されることがなくなり、録画はネットワークが途切れても続きます。
- 対応する最も古いバージョンは Android 8.0 になりました。

**0.7.3**

- デスクトップの TV モードが Android TV アプリと同じ動きになりました。フォーカスしたカードは白い枠の代わりに浮き上がり、行がその下をスライドし、ページはフォーカスした行に追従し、バナーはフォーカスした作品へフェードします。
- ARM64 の GNU/Linux と ARM 版 Windows 11 向けの新しいパッケージ（ARM 版 Windows ではトレントをストリーミングできません）。
- 更新ダイアログの **新機能**：Android と Android TV に新しく追加、デスクトップでは飛ばされなくなり、Samsung / LG のテレビでは「設定」→「情報」に表示されます。
- **Samsung / LG のテレビと PC の通信を暗号化**：PIN はペアリングに一度使うだけで、送信されることはありません。両方の CosmiStream を更新してから、もう一度ペアリングしてください。
- **保存されたログイン情報とアドオンのキーを暗号化**：デスクトップではシステムのキーチェーン、スマートフォンと Android TV では Android Keystore を使います。バックアップにはパスワードを設定できます。
- Android：予約録画はアプリを閉じていても再起動後でも始まり、途切れた録画は続きから録画されます。
- Android：すべての Android バージョンで更新時にリリースの署名を確認します。スマートフォン版は全ファイルへのアクセスを求めなくなりました。
- Android / Android TV：ホームが前回のリストですぐに開き、ポスターは起動やスクロールのたびに再ダウンロードせず端末に保存されます。
- すべてのアプリでセキュリティと安定性を多数修正。

**0.7.2**

- デスクトップ：KDE Plasma のネイティブ Wayland モードで、映像が再びプレーヤー内に表示されます。
- デスクトップ：タスクマネージャーでプロセス名が java ではなく CosmiStream と表示されます。

**0.7.1**

- フランチャイズ：Star Trek、Star Wars、MCU、DC、中つ国、Doctor Who など。それぞれにシリーズ、映画、ドキュメンタリー、ファン作品、特典映像があります。
- すべての作品ページに特典映像：舞台裏、未公開シーン、NG 集。
- 字幕がプレーヤーの操作ボタンの上に移動し、再生中のファイルに合ったものが選ばれ、遅延の設定が記憶されます。
- 動画ソースの追加：Internet Archive、PeerTube、BitChute、Odysee。

**0.7.0**

- ライブ TV：Xtream Codes、Stalker / Ministra ポータル、見逃し視聴、録画（デスクトップ、スマートフォン、タブレット）。
- AniList と MyAnimeList、複数の Jellyfin / Emby / Silo サーバー、14 言語に対応したアプリ。
- Android TV：フローティングナビゲーション、描画プロファイル、低速な端末でのフリーズとメモリ使用量の修正。
- デスクトップ：CosmiStream 独自のタイトルバーとグローバルメニュー、Intel Mac でのトレントストリーミング。

## インストール

- **Barış の F-Droid リポジトリ（F-Droid / Droid-ify / Neo Store）:** [セットアップページと QR コード](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - リポジトリ URL: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - **CosmiStream**（`app.cosmistream.android`、スマートフォンとタブレット向け）と **CosmiStream TV**
    （`app.cosmistream.android.tv`、[Android TV アプリ](#cosmistream-tv-android-tv-アプリ)）の両方を配布しています。
  - リポジトリの SHA-256 フィンガープリント: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** 上の *Get it on Obtainium* バッジをタップすると、CodeFloe のリリースを直接追跡できます。TV アプリには
  [Obtainium の CosmiStream TV](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) を使ってください（64 ビットのボックス向け。32 ビットのボックスでは APK フィルターを `-armv7` に変更してください）。
- **直接ダウンロード:** すべての [CodeFloe のリリース](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  （[GitHub](https://github.com/BarisBayraktar/CosmiStream/releases) にミラー）には次のものがあります:
  - ABI ごとの Android APK（`arm64-v8a`、`armeabi-v7a`、`x86_64`、`x86`）とユニバーサル APK
  - `CosmiStream-TV-<version>-arm64.apk`、`…-armv7.apk`、`…-x86_64.apk`、`…-x86.apk`:
    Android TV / Google TV 向けの [CosmiStream TV](#cosmistream-tv-android-tv-アプリ)
  - GNU/Linux 向けの `CosmiStream-x86_64.AppImage`
  - Flatpak バンドルの `CosmiStream-x86_64.flatpak`
  - ARM64 の GNU/Linux 向けの `CosmiStream-<version>-linux-arm64.tar.gz`（Java 同梱）
  - Windows 10/11 向けの `CosmiStream-<version>-windows-x86_64.msi` / `.exe`（インストーラー）と `…-windows-x86_64.zip`（ポータブル版）
  - ARM 版 Windows 11 向けの `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip`（トレントのストリーミングは非対応）
  - Apple Silicon の macOS 向けの `CosmiStream-<version>-macos-arm64.dmg` と Intel Mac 向けの `…-macos-x86_64.dmg`
    （macOS 11 以降）
  - FreeBSD、OpenBSD、NetBSD、DragonFly BSD、GNU/Hurd 向けの `CosmiStream-<version>-unix-portable.tar.gz`
  - GNU/Linux-libre と GNU/Hurd 向けの [FSDG 準拠の自由版](#cosmistream-libre-fsdg)
    `CosmiStream-Libre-<version>-portable.tar.gz`
  - `CosmiStream-<version>.wgt`（Samsung Tizen）と `app.cosmistream.tv_<version>_all.ipk`（LG webOS）
  - 任意の [セルフホスト型通知サーバー](#セルフホスト型通知サーバー-新エピソードとリリース) である `cosmistream-notifier.jar`

### GNU/Linux の動作要件

- AppImage には **Java 17 以降** が必要です（Flatpak は独自のランタイムを同梱しています）。
- 再生には **mpv**（`sudo pacman -S mpv`、`sudo apt install mpv`、`sudo dnf install mpv`）。**VLC** は
  自動フォールバックとして、または選択したプレーヤーとして使えます。
- CloudStream と Kodi のアドオンに必要な **bubblewrap**（`bwrap`。アドオンはサンドボックス内でのみ動作するため、AppImage では必須）。
  ほとんどのディストリビューションでは Flatpak と一緒にすでに入っています。Flatpak 版は代わりに独自のサブサンドボックスを使います。
  bubblewrap がない場合やサンドボックスを作成できない場合（Ubuntu は AppArmor で非特権ユーザー名前空間を制限します）、
  アドオンは実行されず、アプリが理由を表示します。
- デスクトップで Kodi アドオンを使うには **Python 3**（`/usr/bin/python3`）。
- **X11** と **Wayland**（ネイティブ Wayland と XWayland）の両方で動作します:
  - **CosmiStream 内（X11 / XWayland）:** mpv を CosmiStream のウィンドウ内に直接埋め込みます。
  - **ネイティブ Wayland ウィンドウ（設定 → プレーヤー → ビデオウィンドウ、または XWayland のない純粋な Wayland での自動フォールバック）:**
    `--wayland-app-id`、分数スケーリング、VRR、Wayland HDR（`--target-colorspace-hint=yes`）を使って mpv を
    Wayland 上でネイティブに起動し、JSON IPC で CosmiStream のリモート操作と全画面の同期をすべて行います。
    **KDE Plasma**、**Hyprland**、**Sway**（および Sway の IPC を持つ他のコンポジター）では *プレーヤー内* で再生されます:
    Wayland ではあるアプリのウィンドウを別のアプリのウィンドウの中に入れられないため、コンポジターが mpv の枠なしウィンドウを
    プレーヤーの映像領域の上に配置し（KWin では小さな KWin スクリプト、その他では `hyprctl` / `swaymsg` を使用）、
    ウィンドウの移動、サイズ変更、全画面化に合わせてその位置を保ち、CosmiStream のコントロールを最前面に表示します。映像上でのクリック、ホイール
    操作、プレーヤーのキー操作は CosmiStream に送られます。GNOME には他のアプリのウィンドウを配置する手段がない（Shell 拡張機能が
    必要になります）ため、GNOME やその他の環境では mpv は独自のウィンドウを使います。

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (実験的)

インストーラーとポータブル版 zip には、独自の Java ランタイム、**mpv**、**yt-dlp** が含まれており、他に必要なものはありません。
`.msi` で CosmiStream をインストールする（スタートメニューに登録され、インストーラー経由で更新）か、`.zip` を
任意の場所に展開して `CosmiStream.exe` を実行してください（更新時は展開したフォルダーが置き換えられます）。mpv は CosmiStream のウィンドウ内で再生されます。
**ffmpeg** は同梱されていません。ffmpeg がない場合、YouTube のダウンロードは単一ファイルの形式を使います（再生には影響しません）。最高画質を得るには
`ffmpeg.exe` を `PATH` に置いてください。同梱版より新しい yt-dlp を使いたい場合は、設定 → YouTube → *自分用のコピーをインストール* で
`yt-dlp.exe` を取得できます。設定は `%APPDATA%\CosmiStream` に、キャッシュは
`%LOCALAPPDATA%\cosmistream` に保存されます。Windows では VLC エンジンは使えない（Windows の VLC のリモート制御にはローカル
ソケットがない）ため、常に mpv が使われます。アドオンは Windows の AppContainer 内で実行されます（[セキュリティ](#セキュリティ) を参照）。

アンインストール（`.msi` / `.exe` 版）すると、CosmiStream がユーザー用に登録したリンクの関連付けも削除されます。
展開したポータブル版のフォルダーを削除する前には、`CosmiStream.exe --unregister-links` を実行してください。
手動の場合は、`HKCU\Software\Classes` の下のキー `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` のうち、
まだ `CosmiStream.exe` を指しているものを削除してください。

### macOS (実験的)

`.dmg` は 2 種類あります: Apple Silicon 向けの `…-macos-arm64.dmg` と Intel Mac 向けの `…-macos-x86_64.dmg` で、どちらも
macOS 11 以降に対応し、Java と yt-dlp を同梱し、torrent ストリーミングに対応しています（上流の libtorrent4j は
Apple Silicon 用のライブラリしか配布していないため、Intel 用は同じソースから CI でビルドしています）。mpv は Homebrew
（`brew install mpv`）または MacPorts でインストールしてください。mpv は独自のウィンドウで再生され、CosmiStream のコントロールがリモコンとして機能します。
CosmiStream を *アプリケーション* にドラッグしてください。アプリはアドホック署名で、公証（notarization）されていません。初回は Finder で右クリックし、
*開く* を選んでください。CosmiStream のメニューは画面上部のメニューバーにあります。アップデートでは Mac の CPU に合った
`.dmg` がダウンロードされます。設定は `~/Library/Application Support/CosmiStream` に保存されます。

### BSD と GNU/Hurd (実験的)

`CosmiStream-<version>-unix-portable.tar.gz` は、システムの Java 17+ と mpv で動作します:

| システム | 必要なもののインストール |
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

展開したフォルダーは自動的に更新されます（ユーザーが書き込める状態にしておいてください。システム全体への `PREFIX=/usr/local` インストールの場合は、
代わりに新しい tarball の `install.sh` を root で実行して更新します。その後、アプリはリリースへのリンクを表示します）。

これらは X11 デスクトップなので、GNU/Linux と同様に mpv は CosmiStream のウィンドウ内で再生されます。FreeBSD での torrent ストリーミングには
CosmiStream 独自の libtorrent ビルド（`.github/workflows/natives.yml`）を使います。上流の libtorrent4j には FreeBSD 用のビルドがなく、
OpenBSD、NetBSD、DragonFly BSD 用もありません。これらのシステムでは torrent ソース以外のすべてが動作します。

**GNU/Hurd** にはまだ OpenJDK の移植版がない（最後のものは 32 ビット Hurd 向けの実験的な OpenJDK 7 でした）ため、デスクトップ
アプリは動作しません。代わりに `./bin/cosmistream` は Firefox（`apt install firefox-esr`）で **CosmiStream Web アプリ**（TV アプリで、
デスクトップのブラウザーでも動作します）を開きます。Web アプリ単体でカタログの閲覧と、アドオンおよび直接ストリームの再生ができます。
torrent や CloudStream / Kodi のプラグインを使うには、別のコンピューターで CosmiStream を実行し、そちらで
**設定 → ストリーミング → TV アプリ** をオンにして、そのアドレスと PIN を Web アプリの **設定 → ネットワーク上の CosmiStream** に
入力してください。どのシステムでも `./bin/cosmistream --web` で Web アプリを開けます。Hurd 用の libtorrent ビルド
（`natives.yml`、`packaging/natives/hurd-libtorrent-routes.patch` 付き）は、Java が使えるようになったときのために準備済みです。

### CosmiStream Libre (FSDG)

CosmiStream はどこでも自由ソフトウェア（GPL-3.0-or-later）です。**CosmiStream Libre** はさらに GNU の
[自由なシステムディストリビューションのガイドライン（FSDG）](https://www.gnu.org/distros/free-system-distribution-guidelines.html) に従っており、
**GNU/Linux-libre**（GNU Guix、Trisquel、Parabola、PureOS…）および **GNU/Hurd** 上の FSF 推奨ディストリビューション向けです。
非自由なソフトウェアを提供、推奨、インストールすることは一切ありません。通常のビルドと比べて、次のものが含まれていません:

- CloudStream のプラグインリポジトリと Kodi のアドオンリポジトリ / zip（ライセンスが不明または非自由なサードパーティの
  コード）
- UMedia（自由ソフトウェアではありません）と NVIDIA RTX VSR プリセット（NVIDIA の非自由なドライバーが必要）。VapourSynth フックは
  残ります
- Cloudflare チェック用の Chrome、Edge、Vivaldi（Chromium / ungoogled-chromium のみ）
- 自動アップデーターと yt-dlp バイナリのダウンロード: ディストリビューションがすべてをソースからビルドして更新します。

ネットワークサービス（Stremio アドオン、Trakt などのトラッカー、Jellyfin、OpenSubtitles）はコンピューター上で動作する
ソフトウェアではないため、引き続き利用できます。torrent ストリーミングには libtorrent4j（MIT）と libtorrent（BSD-3）を使っており、どちらも自由ソフトウェアです。

**GNU Guix** は、libtorrent と libtorrent4j を含むすべてを [`guix.scm`](guix.scm) でソースからビルドします:

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Guix に OpenJDK がない GNU/Hurd では、`cosmistream-libre-web`（これも `guix.scm` 内）が GNU IceCat または Firefox 用の
`cosmistream-web` ランチャー付きで Web アプリをインストールします。

その他の自由なディストリビューションでは、上記のポータブル tarball と同じように `CosmiStream-Libre-<version>-portable.tar.gz` を使ってください
（Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`、Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`）。どのビルドも `-Dcosmistream.libre=true` または
`COSMISTREAM_LIBRE=1` で Libre として起動します。Guix では、アドオンは `/gnu/store` への読み取り専用アクセス付きの bubblewrap サンドボックス内で動作します。

### スマート TV: Samsung Tizen と LG webOS (実験的)

`tv-app/` は Android アプリを動かせない TV 向けの独立した Web アプリで、上部バーには Android TV アプリと同じセクションがあります:
**ホーム**、**検索**、**ドキュメンタリー**、**カートゥーン**、**劇場**、**ライブ TV**（iptv-org による国別の無料チャンネル）、
**ライブラリ**（視聴を続ける と、*ライブラリに追加* で保存した作品）、**設定**（インターフェース、テーマ、再生、ストリーミング、アドオン、情報の
各ページ）。プロファイルには他のアプリと同じ内蔵画像を使います。単体でカタログ、Stremio アドオン、直接 / debrid ストリーム、ライブ TV を閲覧できます。
さらに torrent、CloudStream と Kodi のソース、**劇場**、無料のドキュメンタリーやカートゥーンのサイトも再生するには、Stremio の TV アプリがストリーミングサーバーを
使うのと同じように、同じネットワーク上のコンピューターで動く CosmiStream とペアリングします:

1. コンピューターで **設定 → ストリーミング → TV アプリ（Samsung / LG）** をオンにします。入力するアドレス
   （例: `192.168.1.20:11475`）と 6 桁のペアリング PIN が、それぞれ *コピー* ボタン付きで表示されます。
2. TV で **設定 → ストリーミング** を開き、そのアドレスと PIN を入力します。

TV は両方を記憶し、起動時に再接続します。その後、コンピューターは次のことを行います:

- torrent やプラグインのソースを再生して TV にストリーミングします。torrent の開始中は、プレーヤーにその
  進行状況が表示されます（*Fetching torrent info from 12 peers…*）。
- ファイルの音声に必要な場合（DTS や TrueHD のように TV がデコードできない形式、または希望の音声言語が最初の
  トラックでない場合）は、別のトラックを再生するか FFmpeg で変換し（サラウンドは 5.1 を維持）、映像はそのまま
  送ります。対象はトレントと直接の動画リンクで、プレイリスト形式（HLS / DASH）のストリームはそのまま送ります。
- TV のブラウザーでは読み取れない劇場作品や、無料のドキュメンタリー（ihavenotv）およびカートゥーン（SuperCartoons）のサイトを探し、
  TV が再生できるストリームを渡します。
- HLS を内蔵していないブラウザーでアプリを動かしている場合（PC でのテスト時）、ブラウザーをブロックするライブチャンネルを中継します。

**映像と HDR:** 動画は TV 自身のプレーヤーで再生されるため、TV の映像プロセッサー（Samsung の Neural Quantum / Crystal
プロセッサー、LG の α シリーズ）がアップスケーリング、動き、フレームレート、HDR を処理し、HDR10 / HLG / Dolby Vision は HDR で表示されます。
HDR 版と SDR 版を持つ HLS ストリームは、HDR TV では HDR 版を、それ以外では SDR 版を再生します。ソースには
HDR / HDR10+ / DV のバッジが付きます。Samsung の TV は Dolby Vision を表示できないため、HDR10 にフォールバックします: HDR10 ベースを持つ
Dolby Vision ファイル（プロファイル 7 / 8、「DV HDR10」）は HDR10 として再生され、そのように表示されます。HLS ストリームは HDR10 の
バリアントを使い、Dolby Vision のみのソース（プロファイル 5。内部に HDR10 の映像を持たず、紫 / 緑の色で
再生されてしまうもの）を選ぶと、代わりにその作品の最良の HDR10 版が再生されます。こうしたソースは最後に表示されます。
**設定 → 画質** で TV が報告する情報を確認できます。

**インストールと更新:**

- **Samsung:** [TizenBrew](https://github.com/reisxd/TizenBrew) で npm モジュール **`cosmistream-tv`** を追加します。
  自動的に更新されます: TizenBrew は CosmiStream を起動するたびに最新のリリースを読み込みます。
- **LG（root 化済み、Homebrew Channel）:** *Settings → Extra repositories* で
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json` を追加し、アプリ一覧から
  CosmiStream をインストールします。新しいリリースはそこにアップデートとして表示されます。
- **サイドロードした** `.wgt` / `.ipk` ファイル（Tizen CLI、webOS 開発者モード）は自動では更新されません。新しいバージョンが出ると
  アプリに通知が表示されます。

手順の詳細は [`tv-app/README.md`](tv-app/README.md) を参照してください。

### アップデート

デスクトップアプリは起動時に CodeFloe でアップデートを確認し（設定 → 情報）、**インストールして
再起動** でインストールします:

| ビルド | 更新方法 |
| --- | --- |
| AppImage | その場で置き換え |
| Flatpak | 新しいバンドルをダウンロードしてインストール |
| Windows `.msi` | CosmiStream の終了後に新しいインストーラーを実行し、再起動 |
| Windows `.zip` | CosmiStream の終了後に展開したフォルダーを置き換え、再起動 |
| macOS `.dmg` | 終了後に `CosmiStream.app` を置き換え、再度開く |
| ポータブル tarball（BSD、GNU/Hurd、GNU/Linux） | CosmiStream の終了後に展開したフォルダーを置き換え |
| Libre 版、ディストリビューションのパッケージ、Guix | 自動アップデーターなし: パッケージマネージャーで更新 |

**0.6.5 より古い** Windows 版と macOS 版はまだ自動更新できません: 一度だけ手動で 0.6.5 をインストールしてください。アップデートは
`SHA256SUMS` ファイルの Ed25519 署名とダウンロードしたファイルの SHA-256 の両方が検証できた場合にのみインストールされます。
Android のアップデート（スマートフォン版と CosmiStream TV）は F-Droid リポジトリ、Obtainium、またはアプリ内アップデーターから提供され、
アプリ内アップデーターは実行中のアプリとプロセッサーに合った APK を選びます。Samsung / LG TV のアップデートについては
[上記](#スマート-tv-samsung-tizen-と-lg-webos-実験的) を参照してください。

## はじめに

1. **プロファイルを選ぶか作成します。** プロファイルごとに独自のライブラリ、視聴履歴、再開位置、設定があります。
2. **アドオン** で **ソースを追加します**: **設定 → マーケットプレイス** からストリームアドオンをインストールするか、**アドオンを追加** で
   アドオンのマニフェスト URL を貼り付けるか、Jellyfin サーバーに接続します。CosmiStream 自体はストリームソースを一切同梱していません。
3. ホームと見つけるで **作品を探し**、作品を開いてストリームを選び、再生します。
4. 必要に応じて **設定 → トラッカー** を開き、**Trakt** にサインインするか、FOSS のセルフホスト型トラッカー
   （MediaTracker、Ryot、Yamtrack、Watcharr、Webhook）、Letterboxd、Simkl、MDBList に接続します。

## デスクトップガイド

### ホーム、見つける、ライブラリ、カレンダー

- **ホーム:** ヒーローカルーセル、*視聴を続ける*、Trakt の *次に見る*、Jellyfin の行（*視聴を続ける*、
  *次に見る*、*最新：…*）、*ローカルファイル*、**インストールした Stremio アドオンのカタログ行**、そして
  トレンドのカタログ。*視聴をやめる*（ホバーして × または右クリック）で、作品を 視聴を続ける / 次に見る から削除できます。
  上部バー、設定 → インターフェース、または **Ctrl+Shift+T** で **TV UI（10 フィート）** に切り替えると、
  展開可能な左側のアイコンレール、番号付きの「今日のトップ 10」行、ホバー / フォーカス時のライブプレビュー付きヒーローを備えた、
  Netflix/Prime 風の専用シネマレイアウトになります。
- **見つける:** すべて / 映画 / シリーズ とジャンルで絞り込み、最近 / タイトル / 評価 / 年 で並べ替え、
  視聴済みの作品を非表示にできます。Jellyfin の検索結果もここに表示されます。
- **ライブラリ:** 保存した作品 **と**、Trakt、代替トラッカー、ローカル再生からの完全な視聴履歴
  （ウォッチリストとは分けて管理されるので、ウォッチリストの双方向同期で履歴がウォッチリストに流れ込むことはありません）。
  **種類** のドロップダウン（すべて、映画、シリーズ、ダウンロード済み）とステータスフィルターがあります:
  - **すべて:** 保存したライブラリの作品と、同期したすべての視聴履歴
  - **履歴:** Trakt、接続したトラッカー、ローカル履歴からの視聴済みの映画とシリーズすべてを、最近
    視聴した順に表示
  - **視聴済み:** 視聴済みにした作品、またはすべてのエピソードを視聴したシリーズ
  - **未視聴:** 保存したライブラリ内の未視聴の作品
  - **新着:** 過去 30 日以内に未視聴のエピソードがあるシリーズと、今年または
    昨年の未視聴の映画
- **カレンダー:** 放送日にリリースのポスターを並べた月表示のグリッドで、選択した日のエピソードが右側に表示されます。
  ライブラリ内のシリーズ、視聴を続けるの作品、そしてエピソードを 1 話でも視聴したすべてのシリーズ
  （たとえば Trakt の履歴経由）を追跡します。

### フランチャイズ

サイドバーの **フランチャイズ** には、フランチャイズごとのカード（ロゴとアート、シリーズ数と映画数）が表示されます。
フランチャイズのページには概要、ファン wiki（Memory Alpha、Wookieepedia など）へのリンク、そして
**シリーズ**、**映画**、**ドキュメンタリー**、**ファン作品**、**特典映像** の各行があり、それぞれに *すべて表示* があります。作品から
戻ると、元のフランチャイズのページまたはグリッドに戻ります。作品は Wikidata と手作業で確認した
リスト（ファン映画、ドキュメンタリー、Wikidata がシリーズの下に分類している MonsterVerse の映画、Battlestar
Galactica のミニシリーズとウェビソード）から取得しています。IMDb のページがない作品は専用の行を持ち、制作者が
公開している場所から再生されます: **Axanar**（Internet Archive）、**Roddenberry Archive** と *Inside the Roddenberry
Archive*（YouTube）。

### 作品ページとストリーム

作品ページには、ロゴ、公開年、上映時間、年齢レーティング、IMDb 評価、ジャンル、あらすじ、キャストが表示され、シリーズでは
シーズンとエピソード（視聴済みと進捗のバッジ付き）も表示されます。ストリームパネルには、アドオン、torrent、
Jellyfin がその作品やエピソードに対して返したものが一覧表示されます。フォーカスしたストリームで **D** を押す（またはダウンロードボタンを押す）とダウンロードできます。
作品のストリームは 30 分間（ディスクにも）保持され、CloudStream プラグインの結果は 15 分間保持されるため、
作品を開き直したとき（またはプレーヤーから戻ったとき）には、すべてのソースに再度問い合わせることなくすぐに表示されます。
作品のリストになっているアドオンの項目（Based On の *Books* や *Comics* など）は、それらの作品のポスターグリッドとして開き、
各作品はそれぞれのページを開きます。
Kodi のアドオンやリポジトリの ZIP をアップロードしている場合、それらはソースパネルの最上部の
**Kodi アドオン** の下に表示され、CosmiStream 内でそのまま開きます（リポジトリの閲覧、プラグインと Python の依存関係のインストール、
フォルダーの移動、解決したストリームの CosmiStream 内蔵 mpv プレーヤーでの直接再生）。
**視聴済みにする**、⋯ メニュー、右クリックで、視聴済み / 未視聴、ライブラリ、作品ごとのメタデータの上書きを設定できます。

予告編の下の **特典映像** には、その作品のメイキング、
未公開シーン、NG 集が 1 つの行にまとめられます: TMDB のもの、YouTube の検索結果、ストリームアドオンが返す特典ファイル、そして
torrent インデックス検索がオンの場合は torrent インデックスの特典リリース（行の先頭に、作品の背景画像付きで表示）。
照合は厳密です: 作品名が動画の名前の中で独立して現れる必要があり（"Star Trek: The Next Generation"
は "Star Trek" ではありません）、映画の特典には公開年が含まれている必要があります。また、音楽のループ、広告、トリビアのリスト、釣り動画、コミック、
10 MB 未満のリリースは除外されます。動画サイトのソースにも同じ注意が払われています: 他の映画と同じタイトルの場合
（*Macbeth*、*Dune*）、アップロードは公開年が含まれている場合にのみ対象になります。

### プレーヤー

mpv は X11/XWayland では CosmiStream のウィンドウ内に埋め込まれ、それ以外ではネイティブの Wayland ウィンドウ（分数
スケーリング、VRR、Wayland HDR 対応）として動作します。どちらのモードでも CosmiStream が JSON IPC で再生を制御します。フローティングコントロールは
上部に作品名を表示し、下部のバーにはシークバー、再生操作、速度、音量、**ストリーム**（ストリームの詳細
と torrent のピア）、**Watch Together**、**チャンネル**（ライブTV）、字幕 / 音声トラック、スクリーンショット、
全画面表示があります。コントロールはマウスを 3 秒間動かさないと隠れ、マウスを動かすと再び表示されます。
既定では不透明なカードです。**設定 → プレーヤー → コントロールのスタイル → 半透明** にすると透けて見えるようになります:
Windows と macOS では各カードが透過して描画され、GNU/Linux と BSD 系（X11 と Wayland）では KDE Plasma のパネルのような
すりガラスになり、コントロールウィンドウ全体が少し透け、カードの背後は KWin によってぼかされます
（他のコンポジターではぼかしなし）。Windows 方式のピクセル単位で透過するウィンドウは、KWin では映像の上に
表示されないため、Linux では異なる方法を採っています。

| キー | 操作 | キー | 操作 |
| --- | --- | --- | --- |
| Space / K | 再生 / 一時停止 | F | 全画面表示 |
| ← / → | −10 秒 / +10 秒 | Shift+← / → | −60 秒 / +60 秒 |
| ↑ / ↓ | 音量 | M | ミュート |
| C / A | 字幕 / 音声の切り替え | Z / X | 字幕の遅延 −/+ 0.1 秒 |
| [ / ] | 遅く / 速く | S | スクリーンショット |
| I | イントロをスキップ | T | トラックパネル |
| PgUp / PgDn | 次 / 前のチャプター（ライブTV: チャンネル） | N / P | 次 / 前のチャンネル |
| G | 番組表（ライブTV） | L | ライブに戻る（タイムシフト） |
| Esc, Backspace, Alt+← | 戻る | | |

- **トラック:** 字幕（オフを含む）、音声トラック、映像トラックを、言語、コーデック、チャンネル数、解像度付きで表示。
  字幕と音声の遅延、速度。
- **オンライン字幕:** OpenSubtitles v3 とインストールした字幕アドオンから、優先する言語で取得し
  （設定 → 字幕）、ストリームに自分の言語の字幕がない場合は自動的に読み込みます。検索にはどのファイルが再生中か
  （torrent のファイル名とサイズ、またはストリーム URL 内のファイル名）が伝えられ、そのリリース向けに作られた字幕
  （ソース、解像度、コーデック、グループ）が優先されます。ダウンロード済みのファイルはハッシュでも照合されます。
  ファイル自体に優先言語の字幕トラックがあれば、それが自動的に選ばれます。
- **コントロールの上に字幕:** プレーヤーのコントロールが映像の下部を覆っている間は字幕がその上に移動し、
  コントロールが隠れると元に戻ります（mpv または ExoPlayer を使うデスクトップと Android、および TV アプリ）。
- **字幕の遅延**（Z / X）は作品とファイルごとに記憶され、次に再生するときに再び適用されます。
- **イントロ / あらすじ / クレジットのスキップ:** IntroDB、AniSkip（アニメ）、TheIntroDB のコミュニティによるタイムスタンプを使い、
  埋め込みチャプターへのフォールバックもあります。区間の種類ごとに、確認、自動スキップ、オフを選べます（設定 → プレーヤー）。
- **次に見る:** 次のエピソードのカウントダウンカードと、*今すぐ再生* / *キャンセル*。
- **torrent:** Stremio 風のアニメーション付きバッファリングオーバーレイ（同心円状に広がるリング、周回する進捗の弧、
  呼吸するように明滅する作品名、ピア / シード / 速度 / % のライブ表示）と、プレーヤー内でのピアの状態のライブ表示（信号、ピア / シード、
  スウォーム、↓ / ↑ 速度、進捗、可用性）。
- **HDR と GPU アップスケーリング:** HDR10 / HLG / Dolby Vision のネイティブパススルー、HDR10 へのフォールバック、または SDR トーンマッピング
  （設定 → プレーヤー → HDR ネゴシエーションポリシー）、さらにワンクリックの **GLSL アップスケーリングシェーダー**（NVIDIA NIS、ArtCNN HQ /
  Denoise+Sharpen / Fast、Sony Reality Creation Balanced / Cinema HQ、AMD CAS、Anime4K v4、FSRCNNX）と、GNU/Linux では
  任意の **カスタム VapourSynth / NVIDIA RTX VSR（`.vpy`）** フック。
- **ストリーミングと torrent の調整:** 設定 → ストリーミング で、ディスクと mpv の先読みキャッシュの容量、libtorrent の
  ピアプロファイル（`Default`、`Soft`、`Fast`、`Ultra Fast`、`Custom`）、ルーターのポートマッピング、デコード / トランスコードの
  プロファイルを設定でき、Stremio ストリーミングサーバーのオンライン / オフライン状態も表示されます。
- **どのプレーヤーを使うか:** 設定 → プレーヤー → *動画プレーヤー* で、**内蔵（mpv）**（既定、VLC にフォールバック）、
  **内蔵（VLC）**、または **外部プレーヤー**（mpv、[UMedia](https://umediaplayer.com/)、VLC、Celluloid、Haruna、または `{url}` と
  `{title}` を使うカスタムコマンド）を選べます。内蔵プレーヤーではコントロール、Trakt のスクロブル、再開、次に見る が使えます。外部プレーヤーには
  ストリームだけが渡されます（mpv には作品名、再開位置、字幕、字幕の見た目と言語、認証ヘッダーも渡され、
  VLC には字幕の言語が渡されます）。Flatpak では
  外部プレーヤーはホスト上で実行されます。

### ライブTV と IPTV

**ライブTV** には、**国** と **カテゴリ** 別の無料チャンネル（iptv-org によるリスト）、**お気に入り**、
**Pluto TV**、そして自分の M3U / M3U8 プレイリスト URL、**アップロードしたローカルの `.m3u` / `.m3u8`
ファイル**（*M3U をアップロード*）、XMLTV EPG（非圧縮または gzip 圧縮、解析しながらストリーミングで読み込むため、数百 MB に及ぶ
複数日分の大きな番組表も扱えます）のための **マイプレイリスト** が表示されます。*ストリーム URL を追加* で任意のライブストリームを再生できます。地域制限のある
チャンネルや放送時間が限られたチャンネルは非表示にできます。プレーヤーでは、ライブストリームでタイムシフト（*ライブへ* / **L**）、チャンネルの切り替え（**N / P**、
**PgUp / PgDn**）、番組表（**G**）が使えます。CosmiStream はチャンネルリストやプロバイダーの認証情報を同梱していません。

- **Xtream Codes:** プロバイダーのサーバー、ユーザー名、パスワードでサインインします。ライブチャンネルと
  プロバイダー独自の番組表が API から読み込まれます。
- **Stalker / Ministra ポータル**（MAG セットトップボックスのミドルウェア）: ポータルのアドレスと、プロバイダーに登録した MAC アドレスで
  サインインします。チャンネルにはジャンル、番組表 ID、ロゴが付きます。
- **キャッチアップ:** プロバイダーがアーカイブを保持している場合、チャンネルの番組表には放送済みの番組が
  **視聴** 付きで、放送中の番組が **最初から** 付きで表示されます。これは `catchup` /
  `catchup-source` / `catchup-days` 属性を持つ M3U プレイリスト（default、append、shift、Flussonic モード）と、プロバイダーがアーカイブしている
  Xtream Codes のチャンネルで動作します。
- **録画**（デスクトップと Android のスマートフォン / タブレット）:
  - デスクトップのライブプレーヤーと各チャンネルの番組表にある **録画**（スマートフォンでは **録画…**）では、次の選択肢があります:
    放送中の番組（終了まで）、次の番組、30 分、1 時間または 2 時間、停止するまで（最大 6 時間）、
    または **予約…** で開始時刻と長さを自分で指定。予約録画は、アプリの実行中に自動的に開始・停止します。
  - **保存** はアーカイブからキャッチアップ番組をダウンロードします。
  - **録画**（デスクトップではライブTV のヘッダー内、スマートフォンではソースの中のタイル）には、実行中、
    予約済み、保存済みの録画が、以前のセッションのものも含めて一覧表示され、停止、再生、（デスクトップでは）削除ができます。録画中は
    デスクトップのボタンに赤い **● REC** の件数が表示されます。
  - 通常のストリームはそのままコピーされます。HLS は最高画質で追従し、AES-128 は復号されます。
  - ファイルはデスクトップでは `Videos/CosmiStream/Recordings` に、Android 10+ では `Movies/CosmiStream` に保存されます。
  - Android TV アプリには録画機能がありません: H618 クラスのボックスでのテストで、スクロールがカクつく原因になったためです。TV では
    キャッチアップ視聴は引き続き使えます。

### YouTube

Google アカウント不要の LibreTube 風 YouTube ページ: **登録チャンネル**（各チャンネルの公開 RSS フィードで、ローカルに
保存）、**人気**、**後で見る**、**履歴**、**チャンネル** があり、チャンネルでは
NewPipe、LibreTube、Google Takeout から登録チャンネルをインポートできます。動画は yt-dlp 経由で内蔵プレーヤーで再生され、SponsorBlock による区間の
スキップ、Return YouTube Dislike の低評価数、優先する画質（設定 → YouTube）に対応しています。

### Watch Together

**Syncplay** プロトコルを使って、GNU/Linux、Android、Android TV で友人と映画、シリーズ、ライブTV を同期して視聴できます。
**Watch Together** ページでサーバー（公開サーバーの `syncplay.pl:8999` または自分のサーバー）、ルーム名（*ランダム* で作成、
*コピー* で共有）、表示名、任意のパスワードを設定するか、プレーヤーの *Watch Together* ボタンから参加します。
*再生時に自動参加* を使うと、動画を再生するたびにルームに接続します。
サーバーが対応していれば接続は TLS にアップグレードされ（`syncplay.pl` は対応しています）、**視聴中の内容を
隠す** を使うと実際の作品名の代わりに汎用的なタイトルが送られます。共有されるのはファイル名だけで、完全な URL やパスが共有されることはありません。

### ダウンロードとローカルファイル

- **ダウンロード:** 作品ページからの直接 HTTP(S) ストリームと torrent、および Jellyfin の映画 / エピソード。
  ダウンロードページには進捗、サイズ、速度、残り時間、ピアが表示され、一時停止 / 再開、キャンセル、ファイルを削除、フォルダーを開く、
  再生、そして torrent では *ダウンロードしながら再生* ができます。HTTP ダウンロードは 2 件ずつ同時に実行され、再起動後に再開し、
  事前に空き容量が確認されます。*ダウンロード後にシード*（設定 → ダウンロード、既定ではオフ）を使うと、完了した
  torrent を CosmiStream の終了までシードします。ファイルは `$XDG_VIDEOS_DIR/CosmiStream`（または `~/Videos/CosmiStream`）に保存されます。
- **ローカルファイル:** MKV / MP4 / WebM / AVI / MOV / TS / FLAC などを、*ファイルを開く…*（**Ctrl+O**）、ドラッグ＆ドロップ（
  フォルダーはプレイリストとして再生）、*検索またはリンクを貼り付け* へのパスや `file://` URL の貼り付け、または
  `cosmistream /path/movie.mkv` で再生できます。動画と同じベース名を持つ隣の字幕ファイルは自動的に読み込まれます。ホームの
  *ローカルファイル* 行には、最近の 12 ファイルが再開位置とともに保持されます。

### アドオン、マーケットプレイス、Web ソース

- **アドオン** には、インストールした Stremio アドオン、アップロードした Kodi ZIP アドオン（有効化 / 無効化 / `~/.kodi/addons/` への
  **Kodi にインストール** / 削除）、内蔵の連携機能が一覧表示されます。**アドオンを追加** はマニフェスト URL から任意の Stremio 互換アドオンを
  インストールし、**Kodi ZIP をアップロード** はローカルの Kodi アドオンや Kodi リポジトリの `.zip` ファイルを取り込みます。
  CosmiStream はネイティブの `stremio://` リンクにも対応しており（GNU/Linux では 設定 → ソースとアドオン で
  ワンクリックで既定のハンドラーとして登録可能）、アドオンの Web サイトの *インストール* ボタンから直接 CosmiStream で開けます。
  有効な Stremio アドオンの閲覧可能なカタログは、自動的にホームの行として表示されます。
- **設定 → マーケットプレイス** では、[stremio-addons.net](https://stremio-addons.net/) のコミュニティアドオン、
  Stremio の公式コレクション、**Kodi の公式 Omega リポジトリ**、そして **アップロードした Kodi リポジトリ ZIP** を閲覧できます:
  検索、種類フィルター（すべて、Kodi、ストリーム、カタログ、字幕、映画、シリーズ、TV、アニメ）、グリッド表示またはリスト表示、
  **Kodi ZIP をアップロード**、**インストール / アンインストール**、**設定**（Stremio）、**Kodi.tv で開く / ZIP をダウンロード**
  （Kodi）。カタログは 12 時間キャッシュされます（*更新* で再読み込み）。
- **Web ソース**（アドオン → Web ソース）は、無料のメディアがある Web サイトをユーザーが設定できるリストです: 内蔵の
  項目として [IHavenoTV](https://ihavenotv.com/)（ドキュメンタリー）、[Famelack](https://famelack.com/)（ライブ TV、
  ラジオ、Web カメラ）、[uflix.cc](https://uflix.cc/)、[dizilla.so](https://dizilla.so/)、
  [supercartoons.net](https://supercartoons.net/) があり、さらに自分の HTTPS ソースを追加できます（*Web ソースを追加*）。
- 任意の公開 torrent インデックス検索（Bitsearch、BT4G。設定 → ストリーミング、デスクトップ）は、独自のプロバイダーの背後に
  分離されています。そこでの失敗が他の再生に影響することはありません。結果はソースピッカーに独立したソースとして表示されます。

### Jellyfin、Emby、Silo

同じ連携機能が **Jellyfin**、**Emby**、**Silo** のサーバーで動作します（これらは Jellyfin の API を共有しています。サーバーの
種類は `/System/Info/Public` から判別され、Emby の `/emby` ベースパスにも対応しています）。デスクトップでは **設定 →
連携 → Jellyfin / Emby / Silo サーバー**、Android では **設定 → Jellyfin / Emby / Silo** でサインインします（
`192.168.1.10:8096` のような LAN アドレスも使えます。貼り付けた `/web/…` URL は切り詰められます）。ホームにはサーバーの *視聴を続ける*、*次に見る*、*最新* の行が表示され、ライブラリにはサーバーのライブラリが一覧表示されます。
再生はダイレクトプレイを使い（認証ヘッダーはコマンドラインではなく IPC 経由で mpv に渡されます）、サーバーの
HLS トランスコードにフォールバックし、再生位置とトラックの選択を保持する画質メニュー（オリジナル、20 … 1 Mbps）を備えています。さらに
外部字幕、再開、進捗の報告、次に見る にも対応しています。音楽はオーディオキューとして再生され、写真は
全画面ビューアーで開き、書籍はダウンロードされて既定のアプリで開きます。保存されるのはアクセストークンだけで
（`jellyfin.properties`、モード 600）、パスワードが保存されることはありません。

### Trakt と視聴トラッカー

すべての視聴トラッカーは **設定 → トラッカー** にまとめられており、統合された **今すぐすべて同期** の概要があります。同期した
履歴はそのままライブラリに統合され、再生内容は接続したすべてのトラッカーにスクロブルされます:

- **Trakt:** サインインするとブラウザーで trakt.tv が開きます（PKCE、シークレット不要。Android TV では QR / コードによるフロー）。
  そこで CosmiStream を承認して戻ってきてください。各機能は個別にオン / オフできます: **スクロブル**（アドオンのストリーム、ダウンロード、Jellyfin からの再生 / 一時停止 /
  停止）、**視聴履歴**（双方向で、視聴済みのすべての作品が
  ライブラリに表示）、**ウォッチリストとライブラリ**（双方向）、**ホームの次に見る**。自分の
  Trakt API アプリを登録することもできます。CosmiStream は Trakt を使用していますが、Trakt によって推奨または認定されたものではありません。
- **FOSS とセルフホスト型のトラッカー:** **MediaTracker**（MIT — 完全な履歴、ウォッチリストと視聴済みのプッシュ）、**Ryot**
  （GPL-3.0 — Jellyfin シンク Webhook によるスクロブル + 任意の GraphQL による履歴の取得）、**Yamtrack**（AGPL-3.0 — Jellyfin
  Webhook によるスクロブル）、**Watcharr**（MIT — JWT 認証 + 視聴済み / 予定の取得）、**カスタムスクロブル Webhook**
  （Home Assistant、n8n、または任意のセルフホスト型受信側向けの Jellyfin Webhook または CosmiStream JSON）。
- **クラウドトラッカー:** **Letterboxd**（ユーザー名による公開日記 RSS の同期 + デスクトップでの `watched.csv`、
  `diary.csv`、`watchlist.csv` の CSV インポート）、**Simkl**（PIN OAuth / トークン、映画、TV、アニメの履歴、
  ウォッチリストとスクロブル）、**MDBList**（個人の API キー、視聴履歴とウォッチリストの同期）。
- **アニメ: AniList と MyAnimeList:** **設定 → トラッカー → アニメ** からサインインします。ブラウザーは
  CosmiStream に戻ってくるか、表示されたアドレスを貼り付けます。アニメのエピソードや映画を 80 % 視聴すると、
  リスト上の進捗が上がり（下がることはありません）、最終話で完了になります。CosmiStream は
  オープンな [ARM](https://arm.haglund.dev) のマッピングで作品の IMDb ID を調べて正しい項目を見つけます。
  アニメではない作品はそこに項目がないため、何も送信されません。

認証情報は非公開で保存されます（`trakt.properties` / `trackers.properties` / `anime-tracking.properties`、デスクトップではモード 600。
Android ではバックアップから除外）。

### 設定リファレンス

設定にはプロファイルのヘッダー、**設定を検索** ボックス（Enter で最初の一致項目を開く）と、次のセクションがあります:

| グループ | セクション | 内容 |
| --- | --- | --- |
| 環境設定 | **インターフェース** | アプリの言語（14 言語でデバイスから自動検出）、UI モード（デスクトップ / TV 10 フィート）、インターフェースのズーム、テキストサイズ、ナビゲーションのレイアウト（サイドレール / 上部バー）、CosmiStream のタイトルバー（GNU/Linux、BSD、GNU/Hurd。再起動後に適用）、プライバシー |
| | **プレーヤー** | 動画プレーヤーの選択とウィンドウ（X11/XWayland 埋め込み、ネイティブ Wayland HDR/VRR、または別ウィンドウ）、再生の切り替え（サラウンド音声、ハードウェアデコード、最小化時に一時停止）、デスクトップアプリのオプション、スキップ区間（イントロ / あらすじ / クレジット）、次に見る のカウントダウン、HDR ポリシー、コントロールのスタイル、GLSL アップスケーリングシェーダーと VapourSynth（`.vpy`） |
| | **ストリーミング** | キャッシュサイズ、libtorrent のピアプロファイル（Default / Soft / Fast / Ultra Fast / Custom）、ルーターのポートマッピング、トランスコードのプロファイル、Stremio ストリーミングサーバーの状態確認 |
| | **字幕** | 優先する言語、自動読み込み、字幕のソース |
| | **メタデータ** | ソース（Cinemeta、キーがあれば TMDB）、言語（既定はデバイスのロケール）、API キー |
| | **同期と評価** | 評価のソース（MDBList、エピソードの評価）、トラッカーへのショートカット |
| 連携 | **ソースとアドオン** | 接続しているプロバイダーの概要、`stremio://` の既定のハンドラー登録、アドオンマネージャー |
| | **Jellyfin** · **トラッカー** · **YouTube** | Jellyfin、Trakt + FOSS / クラウドトラッカー、YouTube のサインインとオプション |
| このデバイス | **ダウンロード** | ダウンロードフォルダー、シード、ローカルファイルの履歴 |
| | **情報** | バージョン、アップデートの確認、自動バックアップ、エクスポート / 復元、ソースコードとフィードバック |
| アカウント | **プロファイルを管理** | プロファイルのタイル（切り替え / 編集）、プロファイルの追加、名前と画像、プロファイル選択 |
| CosmiStream | **テーマ** | 10 種類の内蔵テーマ、カスタムテーマ、JSON のインポート / エクスポート |
| | **マーケットプレイス** | コミュニティのアドオンカタログ |

**インターフェースのズームとテキストサイズ。** X11 上の Java はウィンドウ全体を整数倍でしか拡大できないため、CosmiStream は
自分自身で拡大縮小します。**インターフェースのズーム**（80〜200 %）はテキスト、アイコン、余白を拡大縮小します。**自動** はデスクトップの拡大率
（たとえば KDE Plasma で 150 % なら 135 %）または画面の解像度に従います。**テキストサイズ**（100〜175 %）はズームに加えて
テキストをさらに大きくします。どちらも再起動後に適用されます。

**プロファイルと画像。** 各プロファイルには、内蔵の画像、自分の写真（正方形に切り抜き）、または色の上に頭文字を表示したものを
使えます。プロファイルはこのデバイスにのみ保存されます。

**テーマ。** Event Horizon（既定）、Cosmic Epoch、Cosmic Gold、Cosmic Latte、Midnight Violet、Deep Indigo、
Emerald Cinema、Crimson Theater、OLED Obsidian、Cosmic Light、そして自分のテーマ（JSON パレットの作成、インポート、エクスポート）。

**メタデータ。** 作品名、あらすじ、アートワークは Cinemeta（metahub のポスターと背景画像付き）から取得します。TMDB の
キーがあれば、TMDB によって写真付きの全キャスト、予告編、メタデータの言語での経歴が追加されます。MDBList（キーが必要）と
Rotten Tomatoes によって IMDb / RT / Metacritic の評価が追加されます。

**バックアップと復元、ファイルピッカー。** 設定 → 情報 では、プロファイル、ライブラリ、視聴状態、テーマ、アドオン、
設定をポータブルな JSON ファイルにエクスポートでき、デスクトップや Android で作成したバックアップを復元でき、最大 5 つの自動
ローカルスナップショット（毎日、毎週、または起動ごと）を保持します。0.3.7 以降、バックアップには **CloudStream のリポジトリ
とプラグイン** および **Kodi アドオン** も含まれます（16 MB までの ZIP は埋め込まれ、それより大きいリポジトリからインストールしたものは再ダウンロードされます）。
アドオンはコードを実行するため、復元時にはすべてのプラグインとアドオンがダウンロード元のホストとともに一覧表示され、チェックを付けたままにした
ものだけがインストールされます。コマンドやスクリプトを実行する設定（カスタムプレーヤーコマンド、VapourSynth スクリプト）は決して
復元されません。バックアップにはアドオンの URL（debrid のキーを含むことが多い）と IPTV のログイン情報が含まれるため、他人に見せないでください。デスクトップのファイルを開く / 保存 / アップロードのダイアログはシステム標準のものです（Linux・BSD・Flatpak では XDG デスクトップポータル、
Windows と macOS ではネイティブのダイアログ）。TV モードやポータルがない環境では、CosmiStream のテーマ対応ピッカー（場所のサイドバー、ライブフィルター検索、ドラッグ＆ドロップ）を使います。Android では、CosmiStream は利用可能であればシステムのファイルピッカーを使い、
ローカルのピッカーがない Android TV ボックスや最小構成のデバイスでは、内蔵の独自ファイルピッカー（場所、USB/SD ストレージ、MediaStore へのアクセス付き）に
自動的にフォールバックします。

## Android と Android TV

**Android 8.0（API 26）以降** が必要です（libVLC への自動フォールバック付きで組み込みの libmpv を使います）。
設定 → 再生 → *プレーヤーエンジン* では、すべての
動画を [Just Player](https://github.com/moneytoo/Player) に渡すこともできます。対応デバイスで Dolby Vision を再生するのに適した選択肢です
（プロファイル 7 のファイルはエンハンスメントレイヤーなしでプロファイル 8.1 として再生されます。結果はデバイスのハードウェアによって異なります）。
CosmiStream は作品名、開始位置、ストリーム（リクエストヘッダーが必要な場合はローカルのリレー経由）を渡し、
停止位置を読み戻すので、再開、視聴済みマーク、視聴を続ける は引き続き機能します。プレーヤーの
*共有とキャスト* シートにも *Just Player で開く* として表示されます。

**Dolby Vision と HDR10+ をアプリ内で。** DV / HDR10+ のストリームは CosmiStream 独自のプレーヤーで再生されます（同じコントロール、トラック、
再開、イントロのスキップ、次に見る）。デスクトップのエンジンは libplacebo（`gpu-next`）を使う mpv で、Dolby
Vision の RPU（プロファイル 5 の IPT リシェーピング、完全なエンハンスメントレイヤー付きのプロファイル 7、プロファイル 8）と HDR10+ のメタデータを、
フレームごとの動的なトーンマッピングで適用します。Dolby Vision はストリーム名とファイル自体から認識されます（mpv が
DoVi プロファイルを報告し、プレーヤーのストリームパネルに表示されます）。設定 → プレーヤー → *Dolby Vision / HDR10+ モード* でオフにできます。
Flatpak は FFmpeg 9.1 と libplacebo を含む mpv 0.42 を同梱しています。AppImage はシステムの mpv を使います（Dolby
Vision には 0.36+ が必要）。Android では、アプリ内の ExoPlayer（Media3）エンジンがデバイスのハードウェア Dolby Vision デコーダーを使うか、
Just Player を外部アプリとして使えます。

Android アプリも同じ範囲をカバーしています: ホーム（**インストールしたアドオンのカタログ行** を含む）、発見、ライブラリ
（`All | History | Watchlist` フィルターで Trakt とトラッカーの完全な視聴履歴を表示）、カレンダー、ストリーム付きの作品ページ、
mpv/libVLC プレーヤー（トラック、オンライン字幕、イントロ / あらすじ / クレジットのスキップ、次に見る のカウントダウン、
SponsorBlock、HDR ポリシー、**18 種類すべての GLSL アップスケーリングシェーダー** — NVIDIA NIS、ArtCNN、Sony Reality Creation、AMD CAS、
Anime4K、FSRCNNX — と Stremio 風のアニメーション付き torrent バッファリング表示）、Stremio 互換アドオン（ネイティブの
`stremio://` リンク処理付き）、**CloudStream のリポジトリと `.cs3` プラグイン**（DexClassLoader でネイティブに動作し、
WebView による Cloudflare の突破と SNI バイパス付き）、**コミュニティと Kodi のマーケットプレイス** および **Kodi ZIP をアップロード**、
torrent（**設定 → ストリーミング** でサーバーの状態、キャッシュサイズ、torrent プロファイル、トランスコードのオプション）、
Jellyfin、ライブ TV（**ローカルの M3U/M3U8 と XMLTV EPG のアップロード** 付き）と Pluto TV、YouTube の公式エピソード（
NewPipeExtractor 経由）と YouTube ページ、統合された **設定 → トラッカー**（Trakt、MediaTracker、Ryot、Yamtrack、
Watcharr、カスタム Webhook、Letterboxd、Simkl、MDBList）、Watch Together、14 言語に対応したデバイス言語の自動検出、
ローカルのシステムピッカーがないデバイス向けの内蔵 Android ファイルピッカーへのフォールバック、内蔵画像付きの
プロファイル、バックアップ、そして **ソース**（Web ソース）。設定はデスクトップと同じく、検索、グループ化されたカード、
タブレットと TV での 2 ペイン分割を備えています。Android TV では専用の **シネマ TV UI** を使い（
**ホーム**、**発見**、**ドキュメンタリー**、**劇場**、**カートゥーン**、**フランチャイズ**、**ライブ TV**、**ライブラリ**、**設定** のアイコンとラベル付きの左レール、
Stremio 風の二重コントラストのフォーカスリング、
フォーカス時のライブプレビュー付きの全面表示ヒーロー、「今日のトップ 10」行、すっきりした 2 行のキャプション付きの 16:9 の 視聴を続ける
カード）、**CosmiStream のホーム画面チャンネル** と **次に再生**（"Sıradakine geç"）の 視聴を続ける
項目を Android TV ランチャーに直接公開し、**UnifiedPush** のディストリビューター（**Sunup**、
ntfy、NextPush）にきちんと登録して、
[セルフホスト型通知サーバー](#セルフホスト型通知サーバー-新エピソードとリリース) からリリース通知を受け取ります。Google サービスは不要です。

### CosmiStream TV (Android TV アプリ)

**CosmiStream TV** は同じアプリの独立した APK で、Android TV / Google TV ボックスとスマート TV 向けにビルドされています
（`app.cosmistream.android.tv` なので、スマートフォン版アプリと並べてインストールでき、独自の設定を保持します）。
[Barış の F-Droid リポジトリ](#インストール)、[Obtainium](#インストール)、またはリリースページ（64 ビットのボックス向けの `CosmiStream-TV-<version>-arm64.apk`、
古い 32 ビットのボックス向けの `…-armv7.apk`、Intel のボックス向けの `…-x86_64.apk` / `…-x86.apk`）から入手できます。アプリ内の
アップデーターは、ボックスのプロセッサーに合った TV 版 APK だけをインストールします。スマートフォン版アプリとの違いは次のとおりです:

- **常に 10 フィートの TV レイアウト** を、どのデバイスでも、上記の D-pad 用レールとともに使います。
- **TV 流の画質。** *設定 → 映像と HDR のパイプライン → TV の映像処理*（既定でオン）では、
  すべての動画を TV 自身のハードウェアデコーダーで再生し、そのままビデオプレーンに送るため、TV の映像プロセッサーが
  その性能を最大限に発揮できます: **Sony Cognitive Processor XR / X1**（XR アップスケーリング、XR Contrast、XR Motion Clarity）、
  LG α、Samsung、Philips、TCL など。この場合 GLSL シェーダーは使われません。ファイルをこの方法で再生できない場合、
  プレーヤーは自動的に mpv / libVLC にフォールバックします。ライブ TV のチャンネルは mpv のままです（IPTV の形式、高速なチャンネル切り替え）。
- **ネイティブ HDR。** HDR10、HLG、Dolby Vision、HDR10+ は、ストリーム自体のメタデータで TV を HDR モードに切り替えます。
  これには YouTube の HDR 動画（VP9.2 / 10 ビット AV1）も含まれ、画面が HDR を報告する場合にのみ選ばれます。SDR の
  画面、または *HDR ネゴシエーションポリシー* を TONE_MAP / FORCE_SDR に設定している場合、HDR は mpv によってトーンマッピングされます。（スマートフォン版
  アプリでは、ポリシーを PASSTHROUGH に設定した場合にのみこの動作になり、AUTO では mpv とそのシェーダーを使い続けます。）
- **フレームレートを合わせる**（既定でオン）: 画面が動画のフレームレート（23.976 / 24 / 25 / 50 /
  59.94 / 60 Hz）に切り替わるため、映画が 3:2 ジャダーなしで再生されます。プレーヤーを閉じると通常のモードに戻ります。
- **より速い torrent:** 既定で *Fast* ピアプロファイルを使い、torrent のストリーミング中は Wi-Fi を高パフォーマンス / 低遅延
  モードに保ちます（TV ボックスは Wi-Fi の省電力を積極的に行うため）。有線接続と、ルーターが
  許可していれば *設定 → ストリーミング → ルーターのポートを開く* が最も効果的です。
- **独自のランチャー連携:** ホーム画面のチャンネル、次に再生、ライブチャンネルのタイルは、同じデバイスにスマートフォン版アプリが
  インストールされていても、常に CosmiStream TV を開きます。
- **リモコンで扱いやすいファイルピッカー:** M3U / XMLTV ファイル、アドオンの ZIP、バックアップ、画像を開くときは、タッチ操作向けのシステムのピッカーではなく、
  常に CosmiStream の D-pad 用ピッカー（USB ドライブ、Download、Movies…）を使います。
- **非力なボックスでも軽快:** 画面上のカードだけを生成する行を持つ leanback のホーム、16 ビットのアートワーク、バナーの
  アニメーションや時間ごとの背景画像の切り替えなし、ボックスの RAM に合わせたサイズの再生バッファー、動画で必要になったときだけ起動し、
  UI スレッドの外で終了する mpv（動画やアプリを離れるときにフリーズしない）、そしてボックスがハードウェアでデコードできるものに限定した
  YouTube の形式（VP9 / AV1 のないボックスでは H.264）。TV アプリにはダウンロードとライブ TV の
  録画がありません（どちらもスマートフォン / タブレットの機能です）。キャッチアップ視聴は使えます。
- **メインプレーヤーで YouTube:** YouTube の動画、予告編、YouTube のライブチャンネルは、再開と SponsorBlock に対応した
  CosmiStream 独自のプレーヤーで開きます。
- **最新の状態を保つランチャーチャンネル:** 人気 / 近日公開 / ライブラリのチャンネルと、スター付きチャンネル
  （iptv-org、Famelack、Pluto TV…）をロゴ付きでまとめた **ライブ TV** チャンネルがあり、タイルにフォーカスするとそのチャンネルがタイル上でライブ再生されます。
  チャンネルには *設定 → テーマ → アプリアイコン* で選んだアプリアイコンが使われます。

## ファイルとプライバシー

CosmiStream にはアカウント、広告、アナリティクス、テレメトリはありません。GNU/Linux では、すべてが
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` に保存されます（Flatpak はサンドボックス化された独自の設定ディレクトリを使います）:

| ファイル / フォルダー | 内容 |
| --- | --- |
| `profiles.txt`, `avatars/` | プロファイル名とプロフィール画像 |
| `playback.properties` | アプリとプレーヤーの設定（`ui.zoom`、`player.engine`、`skip.intro` など） |
| `library.txt`, `watched.txt` | ライブラリと視聴済みマーク |
| `addons.txt`, `addons/` | インストールした Stremio アドオンとキャッシュしたマニフェスト |
| `kodi-addons.json`, `kodi-addons/` | アップロードした Kodi アドオンとリポジトリの ZIP アーカイブ |
| `trakt.properties`, `trakt_state.json` | Trakt のトークン（モード 600）と同期 / 履歴の状態 |
| `trackers.properties`, `trackers_state.json` | 代替トラッカーのトークン / キー（モード 600）とキャッシュした履歴 |
| `jellyfin.properties` | Jellyfin サーバーとアクセストークン（モード 600） |
| `youtube.json` | YouTube の登録チャンネル、後で見る、履歴 |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | ライブ TV のお気に入りとアップロードした M3U プレイリスト |
| `web_sources.txt` | 自分の Web ソース |
| `downloads.json`, `local_media.json` | ダウンロードの一覧とローカルファイルの履歴 |
| `themes/` | カスタムテーマ |
| `backups/` | 自動バックアップ |
| `marketplace-*.json`, `marketplace-kodi.xml` | マーケットプレイスのカタログキャッシュ（Stremio と Kodi） |

デスクトップでは、設定フォルダーはユーザー専用（モード 700）で、キーやトークンを含むファイルはモード 600 です。
Android では、アドオンの URL、IPTV のログイン情報、Watch Together のパスワードは Android のクラウドバックアップと
デバイス間の転送から除外され、トークンはログメッセージから取り除かれます。

使用するネットワークサービス: Cinemeta / metahub（作品名とアートワーク）、インストールしたアドオン、マーケットプレイスを開いたときのマーケットプレイスのカタログ
（stremio-addons.net、api.strem.io、mirrors.kodi.tv、およびアップロードした Kodi リポジトリ）、
キーを追加した場合の TMDB / MDBList、Wikidata と Wikipedia（フランチャイズ、概要、作品名）、Wikimedia Commons（フランチャイズの
ロゴ）、動画サイトのソースとファン作品のための Internet Archive、Odysee、PeerTube、BitChute などの動画サイト、
TMDB のキーがない場合のシーズンポスター用の TVmaze（設定 → メタデータ →
*シーズンポスター*）、スキップのタイムスタンプ用の IntroDB / AniSkip / ani.zip / TheIntroDB、torrent インデックス検索がオンの場合の
Bitsearch / BT4G、Trakt（評価、コメント、関連作品。アカウントはサインインした場合のみ）、
接続した代替の視聴トラッカー（MediaTracker、Ryot、Yamtrack、Watcharr、Letterboxd
RSS、Simkl、MDBList、またはカスタム Webhook）、YouTube（yt-dlp / NewPipeExtractor 経由）、SponsorBlock、字幕アドオン、
ライブ TV 用の iptv-org と Pluto TV、アップデート確認用の CodeFloe、Watch Together 用に選んだ Syncplay サーバー、
そして torrent をストリーミングする場合の BitTorrent のピア。torrent のピアには IP アドレスが見えます（VPN の使用を推奨します）。また、
UPnP / NAT-PMP によるルーターのポートマッピングは、有効にしない限りオフです（設定 → ストリーミング → ルーターのポートを開く）。

作品ページでは、シリーズ本来のタイトル・配信サービス・エピソードのあらすじを TVmaze に、自社シリーズのあらすじを tabii に、舞台作品を National Theatre at Home、Marquee TV、Globe
Player のカタログにも問い合わせます。配信サービスのロゴは各サービスのサイトまたは TMDB から読み込みます。

## セキュリティ

- **アドオンのサンドボックス:** デスクトップでは、CloudStream の `.cs3` プラグインはアプリの外で、リポジトリごとに 1 つのワーカープロセス
  （同時に最大 4 つ）として、Kodi アドオンはそれぞれ別の Python プロセスとして実行されます。インターネットにはアクセスできます。
  返されるもの（ストリーム URL、ヘッダー、字幕）はすべて検証されます。サンドボックスが機能しない場合は実行されません。
  設定 → アドオン → **プラグインのサンドボックス** で現在のモードを確認できます。
  - **GNU/Linux:** **bubblewrap** がホームフォルダー、CosmiStream のトークン、D-Bus、ディスプレイを隠します。x86_64 と ARM64 では
    seccomp フィルターが Unix ソケットも遮断します。変換後のプラグインコードはプラグインからは読み取り専用です。
  - **Flatpak:** 同じ seccomp フィルターを使う `flatpak-spawn --sandbox` のサブサンドボックス。
  - **Windows:** AppContainer（インターネットのみで、ファイルにはアクセス不可）と、プロセス数とメモリを制限するジョブオブジェクト。
  - **macOS:** ファイル、キーチェーン、CosmiStream のトークンにアクセスできない `sandbox-exec` プロファイル。
  - CI は Windows と macOS でアプリのサンドボックス自己テストを実行します。この 2 つのサンドボックスは、それ以外ではほとんど使われていません。
  - **BSD と GNU/Hurd:** サンドボックスがないため、アドオンは実行されません。
- **Android のアドオン:** CloudStream プラグインは、権限もネットワークもない分離プロセスで実行されます（接続はアプリが行います）。
  Kodi アドオンは強化されていますが、アカウントを含め CosmiStream がアクセスできるものすべてにアクセスできると考えて、
  信頼できるものだけをインストールしてください。
- **アドオンの信頼:** CloudStream リポジトリの追加や Kodi ZIP のインストールでは一度だけ確認を求め、プラグインは
  HTTPS でのみダウンロードされ、インストールした各 `.cs3` は SHA-256 で固定され、読み込み前に検証されます。Kodi
  アドオンの依存関係は、インストール前に承認のために一覧表示されます。
- **署名付きアップデート:** すべてのリリースには `SHA256SUMS` と `SHA256SUMS.sig`（Ed25519）が含まれます。デスクトップのアップデーターは
  アプリに組み込まれた公開鍵で両方を検証します。Android のアップデートは APK の署名鍵で保護されています。
- **ネットワーク:** アドオンはリクエストをローカルネットワークにリダイレクトできず、Jellyfin と Kodi の認証情報はリダイレクトに
  追従せず、マグネットリンクや他のアプリからのリンクは再生前に確認を求め、mpv は常に TLS 証明書を検証します。
- **報告:** セキュリティ上の問題は、CodeFloe または GitHub のリポジトリから非公開で報告してください。

## ソースからのビルド

### デスクトップ (GNU/Linux。同じ jar がすべてのデスクトップシステムで動作します)

**JDK 17+** と **Gradle**（共有の `:core` モジュール用）が必要です:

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

他のシステム向けには、jar を `dist/desktop-jars/` にコピーし、`packaging/build-jpackage.sh windows`（
Windows 上で、JDK 17+ と 7-Zip を用意して）または `packaging/build-jpackage.sh macos`（macOS 上で）を実行するか、BSD / GNU/Hurd の tarball 用に
`packaging/build-portable.sh` を実行してください。`packaging/natives/README.md` では FreeBSD と GNU/Hurd の libtorrent ビルドについて説明しています。

`desktop/cloudstream-bridge/build.sh` は、デスクトップアプリで CloudStream の `.cs3`
プラグイン（独自の検索、エピソードの取得、`loadLinks`、エクストラクター）を実行できるようにする小さなアダプター jar をビルドし、
そのストリームをソースパネルで直接再生できるようにします。アダプターが使うプラグインランタイム（CloudStream の JVM ライブラリ、Kotlin、OkHttp、Jsoup、dex2jar、約 24 MB、
`desktop/src/main/resources/cloudstream/runtime.lock` で SHA-256 により固定）は、CloudStream プラグインが初めて使われたときに
アプリによってダウンロードされます。アダプターがない場合、アプリは簡易的なページスクレイパーにフォールバックします。CloudStream の
リクエストは、ISP によるホスト名（SNI）のフィルタリングでリセットされないように TLS ClientHello を分割します。これをオフにするには
`COSMISTREAM_SNI_BYPASS=0` を設定してください。プラグインからのマグネット / `.torrent` リンクは、
Torrentio のものと同じようにストリーミング・ダウンロードできます。Cloudflare のチャレンジの背後にあるサイトは、インストールされている Chromium 系ブラウザー（Chromium、
Chrome、Brave、Edge、Vivaldi、または `COSMISTREAM_BROWSER`）で専用の CosmiStream プロファイルを使って開かれます。ウィンドウは、チェックで
クリックが必要な場合にのみ画面に表示され、得られた clearance Cookie はそのサイトで再利用されます。

Android では、設定 → ソースとアドオン → CloudStream プラグイン でリポジトリを追加して `.cs3` プラグインをインストールします。
プラグインは同梱の CloudStream ライブラリに対してネイティブに（DexClassLoader で）動作し、Cloudflare のチェックには WebView を使います。

ランチャーは `--add-exports=java.desktop/sun.awt` と `--add-opens=java.desktop/sun.awt.X11` を渡すので、mpv を
X11/XWayland でウィンドウ内に（X11 のウィンドウ ID 経由で）埋め込めます。ネイティブ Wayland モード（設定 → プレーヤー → ビデオ
ウィンドウ、または純粋な Wayland セッションでの自動フォールバック）は、X11 のウィンドウ ID を必要とせず、JSON IPC で mpv を Wayland 上で直接実行します。

- **AppImage:** `packaging/build-appimage.sh`（AppImageKit の `appimagetool` を使用。AppDir は
  `dist/CosmiStream.AppDir` に生成されます）。
- **Flatpak:** `packaging/build-flatpak.sh`（OpenJDK 17 拡張付きの Freedesktop 26.08 ランタイム。マニフェストは
  `packaging/flatpak/` にあります）。

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

リリース署名では、環境変数 `COSMISTREAM_KEYSTORE`（パス）、`COSMISTREAM_KEYSTORE_PASSWORD`、`COSMISTREAM_KEY_ALIAS`、
`COSMISTREAM_KEY_PASSWORD` を読み込みます。これらがない場合、リリース APK はデバッグ鍵で署名されます。R8 の keep
ルールは `android-app/proguard-rules.pro` にあります。

## セルフホスト型通知サーバー (新エピソードとリリース)

`notifier/` は任意のセルフホスト型サービス（Java 17、サードパーティの依存関係なし、GPLv3）で、Cinemeta のリリースデータを使って、
フォロー中のシリーズの新しいエピソードや、フォロー中の映画の公開予定・公開について Android アプリに
**UnifiedPush** 通知を送ります。メッセージは標準の WebPush（RFC 8291 で暗号化、
VAPID で署名）なので、ntfy などの任意の UnifiedPush ディストリビューターで動作します。

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

TLS リバースプロキシの背後に置き、その URL とトークンをアプリに入力してください。各デバイスは独自の
ランダムな鍵も登録するため、他のトークン保持者がそのデバイスの購読を変更・削除することはできません。プッシュのエンドポイントは公開された HTTPS
ホストである必要があり、`/test` にはレート制限があります。設定、HTTP API、ペイロードの形式については
[`notifier/README.md`](notifier/README.md) を参照してください。

## 自動ビルドとリリース

`.github/workflows/build.yml` は、プッシュとプルリクエストのたびに、R8 で最小化した Android のリリース APK（ABI ごとに 1 つとユニバーサル APK）、
GNU/Linux の AppImage、Flatpak バンドル、Windows のインストーラーと zip、macOS のディスクイメージ、BSD / GNU/Hurd の
ポータブル tarball、Tizen と webOS の TV パッケージ、通知サーバーの jar（およびコンテナイメージのスモークビルド）をビルドします。
CI では、リポジトリのシークレット `COSMISTREAM_KEYSTORE_B64`（base64 のキーストア）と上記の 3 つの署名用
シークレットを設定してください。R8 のマッピングファイルは、クラッシュトレースの難読化解除用にアーティファクトとしてアップロードされます。すべてのアクションは
コミット SHA で固定され、appimagetool と AppImage ランタイムは固定されたうえでチェックサムが検証されます。

`v*` に一致するタグでは、`COSMISTREAM_UPDATE_SIGNING_KEY` シークレット（Ed25519、PKCS#8 PEM。
ない場合はリリースが失敗します）で `SHA256SUMS` ファイルに署名し、それと `SHA256SUMS.sig`、アーティファクトを GitHub Release に公開します。さらに
同じジョブが `packaging/forgejo-release.sh` を使ってそれらを対応する [CodeFloe のリリース](https://codefloe.com/BarisBayraktar/CosmiStream/releases)（Obtainium と
Barış の F-Droid リポジトリの取得元）にミラーし、必要に応じてリリースを作成します。CodeFloe の添付ファイルの容量制限を
十分に下回るよう、主要なアセット（ARM APK、AppImage、Flatpak、通知サーバーの jar）は最新の 3 リリースについてのみ
CodeFloe に直接アップロードされ、より大きなユニバーサル APK と x86/x86_64 APK、そして
古いリリースや置き換えられたリリースの添付ファイルは、GitHub Release を指す Forgejo の外部リリースアセットとしてリンクされます。
`-suffix` 付きのタグ（例: `v0.2.0-beta.1`）はプレリリースになります。すべては GitHub のランナーでのみビルドされ、
CodeFloe の Actions がワークフローを拾った場合はジョブ自体がスキップされます。ミラーの手順には
`CODEFLOE_TOKEN` シークレット（リポジトリへの書き込みスコープを持つ CodeFloe のアクセストークン）が必要で、リリース署名用のシークレットが
ない場合は公開を拒否するため、デバッグ署名の APK が CodeFloe に届くことはありません。

## テスト状況

0.7 時点で何を、どのように確認しているか。[インストール](#インストール) の「実験的」とは、
そのプラットフォームが CI でビルド・確認されているものの、実機ではほとんど使われていないことを意味します。

**プッシュのたびに CI で確認**（GitHub Actions、[`build.yml`](.github/workflows/build.yml)）:

| パッケージ | 自動チェック |
|---|---|
| Android と Android TV の APK | core のユニットテスト（`:core:jvmTest`）、R8 を使ったリリースビルド |
| GNU/Linux の AppImage と Flatpak | core のユニットテスト、ビルド |
| Windows の `.msi` と `.zip` | ビルドのみ（起動チェックはまだなし）、プラグインのサンドボックス自己テスト |
| macOS の `.dmg`、Apple Silicon と Intel | `.dmg` のアプリが起動し、クラッシュレポートなしで 45 秒間動作し続けることをスクリーンショット付きで確認（Apple Silicon 版ではプロファイル画面、macOS のメニューバーのメニュー、テーマ対応のタイトルバーを表示）。同梱の libtorrent4j ライブラリが読み込まれ、torrent セッションが 15 秒間動作すること。ランチャーと Java ランタイムが `.dmg` の CPU 向けであること、プラグインのサンドボックス自己テスト |
| Intel macOS 用 libtorrent4j ライブラリ | libtorrent4j の v2.1.0-35 のソースからビルド。エクスポートされた JNI 関数を上流のものと比較、ネイティブと Java のスモークテスト、システムライブラリのみにリンク |
| Samsung Tizen / LG webOS アプリ | JavaScript のチェック |
| セルフホスト型通知サーバー | ユニットテスト |
| FreeBSD / GNU/Hurd の torrent ライブラリ（リリースタグ） | VM 内でビルド。ネイティブのスモークテスト、FreeBSD では Java のスモークテスト |
| リリース | `SHA256SUMS` に署名し、その署名をアプリのアップデート用の鍵で検証 |

**手作業で試したもの:**

- GNU/Linux（X11 と Wayland の KDE Plasma）: AppImage と Flatpak。アプリ独自のタイトルバーと
  Plasma のパネルのグローバルメニューを含みます。
- Android: スマートフォン、タブレット、Android TV ボックス（Allwinner H618: 問題なく動作しますが、時々少し遅くなります）、
  仮想マシン上の APK。
- Windows: 仮想マシン上の `.msi` インストーラー（ポータブル版 `.zip` はまだ）。アプリ独自のタイトル
  バーを含みます。
- Samsung Tizen / LG webOS アプリ: デスクトップのブラウザーで Web ページとして。

**まだテストされていないもの。テスターを歓迎します:** メンテナーはこれらをテストできません。もし可能であれば、最新のリリースを試して、
うまくいったこととうまくいかなかったことを [Issue で報告](https://codefloe.com/BarisBayraktar/CosmiStream/issues) してください
（設定 → 情報 → 問題を報告 でシステムの詳細が自動入力されます）。

- 実際の TV での Samsung の `.wgt` と LG の `.ipk`（試したのはブラウザー版のみです）。
- 手作業での macOS: Apple Silicon の `.dmg` と、CI の起動チェック以上の Intel の `.dmg`（下記の macOS VM は
  Ventura のインストールを最後まで終えられなかったため、今のところ保留しています）。
- Windows: ポータブル版 `.zip`（CI はビルドするだけで、起動チェックはまだありません）。
- より多くのボックスや TV での CosmiStream TV、たとえば Sony の Android TV（設定 →
  情報 → アプリログ から `CosmiFrames` の行を送ってください。デバイスにどのレンダリングプロファイルが割り当てられたかがわかります）。

**ローエンドの TV ボックスを想定した CosmiStream TV のテスト。** `packaging/android-tv-emulator.sh [app.apk]` は、
Allwinner H618 ボックスを模した Android TV 12 エミュレーター（4 コア、4 GB RAM、384 MB の Java ヒープ、32 ビット専用の
ユーザーランド）を作成・起動し、指定した APK をインストールします。`x86` APK を使ってください: そうしたボックスでの `armeabi-v7a` と同様に
32 ビットのプロセスで動作します。`SLOW_CORES=1` はハイブリッド構成の Intel CPU の E コアで実行し、`HEAP_MB` / `RAM_MB` / `CORES` でその他を変更できます。
KVM とディスプレイが必要です。クラッシュは `adb logcat -b crash -d` と、次回起動時のアプリ自身のレポートで確認できます。

**Mac なしでの Intel macOS アプリのテスト。** `packaging/macos-vm-qemu.sh` は、OpenCore を使って QEMU/KVM 上で macOS Ventura を実行します
（[OSX-KVM](https://github.com/kholia/OSX-KVM) のセットアップを固定バージョンで使用）: Apple から Ventura のリカバリーイメージをダウンロードし、
ディスクを作成してインストーラーを起動します（その後は `--no-installer`、VM を削除するには `--delete`。
ダウンロードしたファイルは、そのフォルダーを削除するまで `~/.cache/cosmistream-macos-vm` に残ります）。
VT-x 対応の Intel CPU、`ignore_msrs=1` を設定した KVM（スクリプトがコマンドを表示します）、そしてウィンドウ表示には QEMU の GTK
または SDL バックエンド（Arch では `qemu-ui-gtk`。ない場合、画面は `localhost:5900` の VNC になります）が必要です。
`packaging/macos-vm.sh` は同じことを VirtualBox で行いますが、Ventura のリカバリーはすべてのホストで VirtualBox のキーボードを認識するわけでは
ありません。Apple のライセンスでは、macOS の VM は Apple のハードウェア上でのみ許可されています。現状: これまでに試した 1 台の PC では、Ventura の
インストールを完了できませんでした（カーネルパニック）。スクリプトは、この先に進めたい人のために残してあります。

## プロジェクト構成と関連ドキュメント

| パス | 内容 |
| --- | --- |
| `core/` | Kotlin Multiplatform の共有ロジック: プロバイダー、メタデータ、スキップ / 次に見る、再生モデル、アップデーター |
| `desktop/` | GNU/Linux、Windows、macOS、BSD 系、GNU/Hurd 向けのデスクトップアプリ（Java Swing、JSON IPC で制御する埋め込みまたはネイティブウィンドウの mpv、libtorrent4j） |
| `tv-app/` | Samsung Tizen / LG webOS TV の Web アプリ |
| `android-app/` | Android と Android TV のアプリ |
| `notifier/` | 任意のセルフホスト型 UnifiedPush 通知サーバー |
| `packaging/` | AppImage、Flatpak、Windows / macOS（jpackage）、BSD / GNU/Hurd 向けポータブル版と Libre 版の tarball、libtorrent のネイティブライブラリ、AppStream メタデータ、リリーススクリプト |
| `guix.scm` | GNU Guix のパッケージ: CosmiStream Libre（ソースからビルド、GNU/Linux-libre）とその Web アプリ（GNU/Hurd） |
| `fastlane/` | F-Droid / ストアのメタデータと変更履歴 |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): アーキテクチャの概要
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): Stremio アドオンのプロトコル、Trakt、Jellyfin、Kodi、torrent の境界
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): 再生パイプライン、スキップ区間、次に見る、HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): 今後の計画

## ライセンス

CosmiStream は自由ソフトウェアです: Free Software Foundation が公開している
[GNU General Public License](LICENSE) のバージョン 3、または（任意で）それ以降のバージョンの条件のもとで、
再配布および改変することができます。

各パッケージに含まれるその他のソフトウェア：[サードパーティーに関する通知](THIRD-PARTY-NOTICES.md)（英語）。
