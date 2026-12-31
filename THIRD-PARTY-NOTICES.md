# Third-party notices

CosmiStream is Copyright its contributors and licensed under the **GNU General Public License, version 3 or (at your
option) any later version** (SPDX `GPL-3.0-or-later`, see [LICENSE](LICENSE)). The packages CosmiStream releases also
contain the software listed here, each under its own licence and copyright. This file says what is in each package and
where its source is.

How it is kept current: `packaging/check-notices.py` (run by CI) fails when `gradle/verification-metadata.xml` lists a
component that is neither named here nor listed as a build-only tool in `packaging/notices-build-only.txt`.

## Android: phone / tablet and TV apps

Both apps contain the same libraries, except where a row says otherwise.

| Component | Version | Licence | Source |
|---|---|---|---|
| `androidx.activity:activity` | 1.7.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/activity#1.7.0> |
| `androidx.annotation:annotation` `androidx.annotation:annotation-jvm` | 1.10.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/annotation#1.10.0> |
| `androidx.annotation:annotation-experimental` | 1.4.1 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/annotation#1.4.1> |
| `androidx.appcompat:appcompat` `androidx.appcompat:appcompat-resources` | 1.7.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/appcompat#1.7.0> |
| `androidx.arch.core:core-common` `androidx.arch.core:core-runtime` | 2.2.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/arch-core#2.2.0> |
| `androidx.asynclayoutinflater:asynclayoutinflater` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.collection:collection` `androidx.collection:collection-jvm` | 1.4.2 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/collection#1.4.2> |
| `androidx.concurrent:concurrent-futures` `androidx.concurrent:concurrent-futures-ktx` | 1.1.0 | Apache-2.0 | <https://developer.android.com/topic/libraries/architecture/index.html> |
| `androidx.coordinatorlayout:coordinatorlayout` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.core:core` `androidx.core:core-ktx` | 1.15.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/core#1.15.0> |
| `androidx.cursoradapter:cursoradapter` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.customview:customview` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.customview:customview-poolingcontainer` | 1.0.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/customview#1.0.0> |
| `androidx.documentfile:documentfile` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.drawerlayout:drawerlayout` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.emoji2:emoji2` `androidx.emoji2:emoji2-views-helper` | 1.3.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/emoji2#1.3.0> |
| `androidx.exifinterface:exifinterface` | 1.3.6 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/exifinterface#1.3.6> |
| `androidx.fragment:fragment` | 1.5.4 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/fragment#1.5.4> |
| `androidx.interpolator:interpolator` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.leanback:leanback` | 1.2.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/leanback#1.2.0> |
| `androidx.leanback:leanback-grid` | 1.0.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/leanback#1.0.0> |
| `androidx.legacy:legacy-support-core-ui` `androidx.legacy:legacy-support-core-utils` `androidx.legacy:legacy-support-v4` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.lifecycle:lifecycle-common` `androidx.lifecycle:lifecycle-livedata` `androidx.lifecycle:lifecycle-livedata-core` `androidx.lifecycle:lifecycle-process` `androidx.lifecycle:lifecycle-runtime` `androidx.lifecycle:lifecycle-service` `androidx.lifecycle:lifecycle-viewmodel` `androidx.lifecycle:lifecycle-viewmodel-savedstate` | 2.6.2 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/lifecycle#2.6.2> |
| `androidx.loader:loader` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.localbroadcastmanager:localbroadcastmanager` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.media:media` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.media3:media3-common` `androidx.media3:media3-container` `androidx.media3:media3-database` `androidx.media3:media3-datasource` `androidx.media3:media3-decoder` `androidx.media3:media3-exoplayer` `androidx.media3:media3-exoplayer-dash` `androidx.media3:media3-exoplayer-hls` `androidx.media3:media3-extractor` `androidx.media3:media3-ui` | 1.8.0 | Apache-2.0 | <https://github.com/androidx/media> |
| `androidx.print:print` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.profileinstaller:profileinstaller` | 1.4.1 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/profileinstaller#1.4.1> |
| `androidx.recyclerview:recyclerview` | 1.3.2 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/recyclerview#1.3.2> |
| `androidx.resourceinspection:resourceinspection-annotation` | 1.0.1 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/resourceinspection#1.0.1> |
| `androidx.room:room-common` `androidx.room:room-ktx` `androidx.room:room-runtime` | 2.6.1 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/room#2.6.1> |
| `androidx.savedstate:savedstate` | 1.2.1 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/savedstate#1.2.1> |
| `androidx.slidingpanelayout:slidingpanelayout` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.sqlite:sqlite` `androidx.sqlite:sqlite-framework` | 2.4.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/sqlite#2.4.0> |
| `androidx.startup:startup-runtime` | 1.2.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/startup#1.2.0> |
| `androidx.swiperefreshlayout:swiperefreshlayout` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.tracing:tracing` `androidx.tracing:tracing-ktx` | 1.2.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/tracing#1.2.0> |
| `androidx.tvprovider:tvprovider` | 1.1.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/tvprovider#1.1.0> |
| `androidx.vectordrawable:vectordrawable` `androidx.vectordrawable:vectordrawable-animated` | 1.1.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx> |
| `androidx.versionedparcelable:versionedparcelable` | 1.1.1 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.viewpager:viewpager` | 1.0.0 | Apache-2.0 | <http://developer.android.com/tools/extras/support-library.html> |
| `androidx.work:work-runtime` | 2.10.0 | Apache-2.0 | <https://developer.android.com/jetpack/androidx/releases/work#2.10.0> |
| `co.touchlab:stately-concurrency` `co.touchlab:stately-concurrency-jvm` `co.touchlab:stately-strict` `co.touchlab:stately-strict-jvm` | 2.1.0 | Apache-2.0 | <https://github.com/touchlab/Stately> |
| `com.fasterxml.jackson.core:jackson-annotations` `com.fasterxml.jackson.core:jackson-databind` | 2.13.1 | Apache-2.0 | <https://github.com/FasterXML/jackson> |
| `com.fasterxml.jackson.core:jackson-core` | 2.13.1 | Apache-2.0 | <https://github.com/FasterXML/jackson-core> |
| `com.fasterxml.jackson.module:jackson-module-kotlin` | 2.13.1 | Apache-2.0 | <https://github.com/FasterXML/jackson-module-kotlin> |
| `com.fleeksoft.charset:charset` `com.fleeksoft.charset:charset-android` | 0.0.8 | Apache-2.0 | <https://github.com/fleeksoft/charset> |
| `com.fleeksoft.io:io-core` `com.fleeksoft.io:io-core-android` | 0.0.8 | Apache-2.0 | <https://github.com/fleeksoft/fleeksoft-io> |
| `com.fleeksoft.ksoup:ksoup` `com.fleeksoft.ksoup:ksoup-android` | 0.2.6 | MIT | <https://github.com/fleeksoft/ksoup> |
| `com.github.Blatzar:NiceHttp` | 0.4.18 | GPL-3.0 | <https://github.com/Blatzar/NiceHttp> |
| `com.github.TeamNewPipe:NewPipeExtractor` | v0.27.1 | GPL-3.0-or-later | <https://github.com/TeamNewPipe/NewPipeExtractor> |
| `com.github.TeamNewPipe:nanojson` | e9d656ddb49a | MIT OR Apache-2.0 | <https://github.com/TeamNewPipe/nanojson> |
| `com.github.recloudstream.cloudstream:library-android` | v4.8.0 | GPL-3.0 | <https://github.com/recloudstream/cloudstream> |
| `com.google.code.findbugs:jsr305` | 3.0.2 | Apache-2.0 | <http://findbugs.sourceforge.net/> |
| `com.google.code.gson:gson` | 2.13.2 | Apache-2.0 | <https://github.com/google/gson> |
| `com.google.crypto.tink:tink` | 1.24.0 | Apache-2.0 | <https://github.com/tink-crypto/tink-java> |
| `com.google.errorprone:error_prone_annotations` | 2.41.0 | Apache-2.0 | <https://errorprone.info> |
| `com.google.guava:failureaccess` | 1.0.2 | Apache-2.0 | <https://github.com/google/guava> |
| `com.google.guava:guava` | 33.3.1-android | Apache-2.0 | <https://github.com/google/guava> |
| `com.google.guava:listenablefuture` | 9999.0-empty-to-avoid-conflict-with-guava | Apache-2.0 | <https://github.com/google/guava> |
| `com.google.protobuf:protobuf-java` | 4.36.2 | BSD-3-Clause | <https://developers.google.com/protocol-buffers/> |
| `com.squareup.okhttp3:okhttp` `com.squareup.okhttp3:okhttp-android` `com.squareup.okhttp3:okhttp-dnsoverhttps` | 5.3.2 | Apache-2.0 | <https://square.github.io/okhttp/> |
| `com.squareup.okio:okio` `com.squareup.okio:okio-jvm` | 3.16.4 | Apache-2.0 | <https://github.com/square/okio/> |
| `com.squareup.retrofit2:converter-gson` `com.squareup.retrofit2:retrofit` | 2.11.0 | Apache-2.0 | <https://github.com/square/retrofit> |
| `com.uwetrottmann.tmdb2:tmdb-java` | 2.13.0 | Apache-2.0 | <https://github.com/UweTrottmann/tmdb-java> |
| `commons-io:commons-io` | 2.5 | Apache-2.0 | <http://commons.apache.org/proper/commons-io/> |
| `dev.jdtech.mpv:libmpv` | 1.0.0 | MIT | <https://github.com/jarnedemeulemeester/libmpv-android> |
| `dev.whyoleg.cryptography:cryptography-bigint` `dev.whyoleg.cryptography:cryptography-bigint-jvm` `dev.whyoleg.cryptography:cryptography-core` `dev.whyoleg.cryptography:cryptography-core-jvm` `dev.whyoleg.cryptography:cryptography-provider-base` `dev.whyoleg.cryptography:cryptography-provider-base-jvm` `dev.whyoleg.cryptography:cryptography-provider-jdk` `dev.whyoleg.cryptography:cryptography-provider-jdk-jvm` `dev.whyoleg.cryptography:cryptography-provider-optimal` `dev.whyoleg.cryptography:cryptography-provider-optimal-jvm` `dev.whyoleg.cryptography:cryptography-random` `dev.whyoleg.cryptography:cryptography-random-jvm` `dev.whyoleg.cryptography:cryptography-serialization-asn1` `dev.whyoleg.cryptography:cryptography-serialization-asn1-jvm` `dev.whyoleg.cryptography:cryptography-serialization-asn1-modules` `dev.whyoleg.cryptography:cryptography-serialization-asn1-modules-jvm` `dev.whyoleg.cryptography:cryptography-serialization-pem` `dev.whyoleg.cryptography:cryptography-serialization-pem-jvm` | 0.6.0 | Apache-2.0 | <https://github.com/whyoleg/cryptography-kotlin> |
| `io.github.junkfood02.youtubedl-android:common` `io.github.junkfood02.youtubedl-android:library` | 0.18.1 | GPL-3.0 | <https://github.com/yausername/youtubedl-android> |
| `io.github.junkfood02.youtubedl-android:ffmpeg` (phone app only) | 0.18.1 | GPL-3.0 | <https://github.com/yausername/youtubedl-android> |
| `io.ktor:ktor-http` `io.ktor:ktor-http-jvm` `io.ktor:ktor-io` `io.ktor:ktor-io-jvm` `io.ktor:ktor-utils` `io.ktor:ktor-utils-jvm` | 3.5.0 | Apache-2.0 | <https://github.com/ktorio/ktor> |
| `me.xdrop:fuzzywuzzy` | 1.4.0 | GPL-2.0 (see note 1) | <https://github.com/xdrop/fuzzywuzzy> |
| `net.java.dev.jna:jna` | 5.17.0 | Apache-2.0 OR LGPL-2.1-or-later | <https://github.com/java-native-access/jna> |
| `org.apache.commons:commons-compress` | 1.12 | Apache-2.0 | <http://commons.apache.org/proper/commons-compress/> |
| `org.jellyfin.media3:media3-ffmpeg-decoder` | 1.8.0+1 | GPL-3.0 | <https://github.com/jellyfin/jellyfin-androidx-media> |
| `org.jetbrains:annotations` | 23.0.0 | Apache-2.0 | <https://github.com/JetBrains/java-annotations> |
| `org.jetbrains.kotlin:kotlin-reflect` `org.jetbrains.kotlin:kotlin-stdlib-jdk7` `org.jetbrains.kotlin:kotlin-stdlib-jdk8` | 2.3.20 | Apache-2.0 | <https://kotlinlang.org/> |
| `org.jetbrains.kotlin:kotlin-stdlib` | 2.3.21 | Apache-2.0 | <https://kotlinlang.org/> |
| `org.jetbrains.kotlinx:atomicfu` `org.jetbrains.kotlinx:atomicfu-jvm` | 0.33.0 | Apache-2.0 | <https://github.com/Kotlin/kotlinx.atomicfu> |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` `org.jetbrains.kotlinx:kotlinx-coroutines-core` `org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm` | 1.11.0 | Apache-2.0 | <https://github.com/Kotlin/kotlinx.coroutines> |
| `org.jetbrains.kotlinx:kotlinx-datetime` `org.jetbrains.kotlinx:kotlinx-datetime-jvm` | 0.8.0 | Apache-2.0 | <https://github.com/Kotlin/kotlinx-datetime> |
| `org.jetbrains.kotlinx:kotlinx-html-jvm` | 0.12.0 | Apache-2.0 | <https://github.com/Kotlin/kotlinx.html> |
| `org.jetbrains.kotlinx:kotlinx-io-bytestring` `org.jetbrains.kotlinx:kotlinx-io-bytestring-jvm` `org.jetbrains.kotlinx:kotlinx-io-core` `org.jetbrains.kotlinx:kotlinx-io-core-jvm` | 0.9.0 | Apache-2.0 | <https://github.com/Kotlin/kotlinx-io> |
| `org.jetbrains.kotlinx:kotlinx-serialization-core` `org.jetbrains.kotlinx:kotlinx-serialization-core-jvm` `org.jetbrains.kotlinx:kotlinx-serialization-json` `org.jetbrains.kotlinx:kotlinx-serialization-json-jvm` | 1.11.0 | Apache-2.0 | <https://github.com/Kotlin/kotlinx.serialization> |
| `org.json:json` | 20251224 | Public domain | <https://github.com/douglascrockford/JSON-java> |
| `org.jsoup:jsoup` | 1.24.1 | MIT | <https://jsoup.org/> |
| `org.jspecify:jspecify` | 1.0.0 | Apache-2.0 | <http://jspecify.org/> |
| `org.libtorrent4j:libtorrent4j` `org.libtorrent4j:libtorrent4j-android-arm` `org.libtorrent4j:libtorrent4j-android-arm64` `org.libtorrent4j:libtorrent4j-android-x86` `org.libtorrent4j:libtorrent4j-android-x86_64` | 2.1.0-39 | MIT | <https://github.com/aldenml/libtorrent4j> |
| `org.mozilla:rhino` `org.mozilla:rhino-engine` | 1.8.1 | MPL-2.0 | <https://mozilla.github.io/rhino/> |
| `org.slf4j:slf4j-api` | 2.0.18 | MIT | <http://www.slf4j.org> |
| `org.unifiedpush.android:connector` | 3.3.6 | Apache-2.0 | <https://unifiedpush.org/developers/android/> |
| `org.tukaani:xz` | 1.13 | 0BSD | <https://tukaani.org/xz/java.html> |
| `org.videolan.android:libvlc-all` | 3.6.5 | LGPL-2.1 (see note 2) | <https://code.videolan.org/videolan/libvlcjni> |

### Native code and programs inside those libraries

| Component | Version | Licence | Source | Comes with |
|---|---|---|---|---|
| mpv (`libmpv.so`) | 0.41.0 | GPL-2.0-or-later | <https://github.com/mpv-player/mpv> | `dev.jdtech.mpv:libmpv` |
| FFmpeg (mpv's copy) | n8.1 | GPL-3.0-or-later | <https://ffmpeg.org> | `dev.jdtech.mpv:libmpv` |
| FFmpeg audio decoders (`libffmpegJNI.so`) | 6.0 | GPL-3.0 | <https://github.com/jellyfin/jellyfin-androidx-media> | `org.jellyfin.media3:media3-ffmpeg-decoder` |
| VLC / libVLC and its plugins | 3.0.22-rc1 | GPL-2.0-or-later (core: LGPL-2.1-or-later) | <https://code.videolan.org/videolan/vlc> | `org.videolan.android:libvlc-all` |
| libtorrent (rasterbar), with Boost and OpenSSL | built into libtorrent4j 2.1.0-39 | BSD-3-Clause, BSL-1.0, Apache-2.0 | <https://github.com/arvidn/libtorrent> | `org.libtorrent4j` |
| libc++ | NDK | Apache-2.0 WITH LLVM-exception | <https://github.com/llvm/llvm-project> | several |
| CPython, precompiled standard library | 3.12.11 | PSF-2.0 | <https://www.python.org> | `youtubedl-android:library` |
| QuickJS | 2025-04-26 | MIT | <https://bellard.org/quickjs/> | `youtubedl-android:library` |
| yt-dlp and yt-dlp-ejs (the app can update yt-dlp) | 2025.11.12 | Unlicense | <https://github.com/yt-dlp/yt-dlp> | `youtubedl-android:library` |

Libraries packed next to Python (built by Termux, <https://github.com/termux/termux-packages>): OpenSSL (Apache-2.0),
zlib (Zlib), bzip2 (bzip2-1.0.6), XZ Utils liblzma (0BSD), libffi (MIT), SQLite (public domain), Expat (MIT), libxcrypt (LGPL-2.1-or-later),
libandroid-support and libandroid-posix-semaphore (MIT / BSD).

### FFmpeg for downloads (phone app only)

`io.github.junkfood02.youtubedl-android:ffmpeg` holds FFmpeg 7.1.1, configured with `--enable-gpl --enable-version3`
(GPL-3.0-or-later), and these libraries, also built by Termux:

| Licence | Libraries |
|---|---|
| GPL-2.0-or-later | x264, x265, Xvid, Rubber Band, vid.stab, FFTW |
| LGPL (2.1 or 3.0, or later) | FriBidi and GLib, GnuTLS, libiconv, libidn2, libunistring, GMP, Nettle, LAME, libmpg123, libbluray, libudfread, soxr, libssh, Game_Music_Emu |
| BSD / ISC / MIT / zlib style | libaom, dav1d, SVT-AV1, rav1e, libvpx, libwebp, libvmaf, libass, FreeType (FTL), HarfBuzz, Graphite2 (also LGPL), fontconfig, Little CMS, libxml2, PCRE2, libpng, Ogg, Vorbis, Theora, Opus, libopenmpt, libsamplerate, libsodium, zimg, Brotli, zlib, bzip2, OpenCL loader (Apache-2.0) |
| Apache-2.0 | opencore-amr, vo-amrwbenc |
| MPL-2.0 | SRT, ZeroMQ |
| 0BSD / public domain | liblzma |

### Icons and shaders

- Some icons in `res/drawable` use path data from Google's Material Icons (Apache-2.0,
  <https://github.com/google/material-design-icons>).
- The "AMD CAS" sharpen shader in the app is derived from AMD FidelityFX CAS (MIT,
  <https://github.com/GPUOpen-Effects/FidelityFX-CAS>).
- The other upscaling shaders are downloaded from their authors when you choose them; CosmiStream doesn't ship them.

## Desktop (GNU/Linux, Windows, macOS, BSD, GNU/Hurd)

| Component | Version | Licence | Source | In |
|---|---|---|---|---|
| OpenJDK runtime (Eclipse Temurin; Microsoft Build of OpenJDK on Windows ARM64) | 17 | GPL-2.0-only WITH Classpath-exception-2.0 | <https://github.com/openjdk/jdk17u> | AppImage, Flatpak, ARM64 tarball, Windows, macOS; licence texts in the runtime's `legal/` folder |
| libtorrent4j (Java API and natives) | 2.1.0-35 | MIT | <https://github.com/aldenml/libtorrent4j> | all except Windows ARM64 |
| libtorrent, with Boost and OpenSSL | built into the natives above | BSD-3-Clause, BSL-1.0, Apache-2.0 | <https://github.com/arvidn/libtorrent> | all except Windows ARM64 |
| AppImage runtime | 20251108 | MIT | <https://github.com/AppImage/type2-runtime> | AppImage |
| mpv | 0.42.0 | GPL-2.0-or-later | <https://github.com/mpv-player/mpv> | Flatpak |
| VLC | 3.0.24 | GPL-2.0-or-later | <https://www.videolan.org/vlc/> | Flatpak |
| FFmpeg | n9.1 | GPL-3.0-or-later | <https://ffmpeg.org> | Flatpak |
| libplacebo | 7.387.0 | LGPL-2.1-or-later | <https://code.videolan.org/videolan/libplacebo> | Flatpak |
| libass | 0.17.3 | ISC | <https://github.com/libass/libass> | Flatpak |
| uchardet | 0.0.8 | MPL-1.1 | <https://www.freedesktop.org/wiki/Software/uchardet/> | Flatpak |
| libXpresent | 1.0.2 | MIT | <https://gitlab.freedesktop.org/xorg/lib/libxpresent> | Flatpak |
| xprop | 1.2.8 | MIT | <https://gitlab.freedesktop.org/xorg/app/xprop> | Flatpak |
| mpv for Windows (shinchiro's build, with FFmpeg and other libraries built in) | 20261210 (afd386480c) | GPL-3.0-or-later | <https://github.com/shinchiro/mpv-winbuild-cmake> | Windows |
| Direct3D compiler (`d3dcompiler_43.dll`, when the mpv build includes it) | 43 | Microsoft redistributable | <https://learn.microsoft.com/windows/win32/direct3dhlsl/dx-graphics-hlsl-part1> | Windows |
| Vulkan loader | 1.4.317 | Apache-2.0 | <https://github.com/KhronosGroup/Vulkan-Loader> | Windows (licence file next to the DLL) |
| yt-dlp (standalone build with Python and its libraries) | 2026.12.12 | Unlicense (bundled parts under their own licences) | <https://github.com/yt-dlp/yt-dlp> | Windows, macOS |

The `.tar.gz` packages for BSD and GNU/Hurd use the system's Java and mpv; they carry libtorrent4j and the web app
below (the Libre edition too). macOS uses the mpv you install. The AppImage uses the system's mpv and yt-dlp.

Shaders: as on Android, only the AMD CAS derivative (MIT) is included.

### CloudStream plugin runtime (downloaded on first use, not part of any package)

Only when you use CloudStream plugins, CosmiStream downloads these files, pinned by SHA-256, from their publishers:

| File | Licence | Downloaded from |
|---|---|---|
| NiceHttp-0.4.18.jar | GPL-3.0 | <https://jitpack.io/com/github/Blatzar/NiceHttp/0.4.18/NiceHttp-0.4.18.jar> |
| library-jvm-master-e873fe0c2e-1.jar | GPL-3.0 | <https://jitpack.io/com/github/recloudstream/cloudstream/library-jvm/master-e873fe0c2e-1/library-jvm-master-e873fe0c2e-1.jar> |
| nanojson-e9d656ddb49a412a5a0a5d5ef20ca7ef09549996.jar | MIT OR Apache-2.0 | <https://jitpack.io/com/github/TeamNewPipe/nanojson/e9d656ddb49a412a5a0a5d5ef20ca7ef09549996/nanojson-e9d656ddb49a412a5a0a5d5ef20ca7ef09549996.jar> |
| NewPipeExtractor-v0.26.3.jar | GPL-3.0-or-later | <https://jitpack.io/com/github/teamnewpipe/NewPipeExtractor/v0.26.3/NewPipeExtractor-v0.26.3.jar> |
| annotation-jvm-1.10.0.jar | Apache-2.0 | <https://maven.google.com/androidx/annotation/annotation-jvm/1.10.0/annotation-jvm-1.10.0.jar> |
| jackson-annotations-2.13.5.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/fasterxml/jackson/core/jackson-annotations/2.13.5/jackson-annotations-2.13.5.jar> |
| jackson-core-2.13.5.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/fasterxml/jackson/core/jackson-core/2.13.5/jackson-core-2.13.5.jar> |
| jackson-databind-2.13.5.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/fasterxml/jackson/core/jackson-databind/2.13.5/jackson-databind-2.13.5.jar> |
| jackson-module-kotlin-2.13.5.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/fasterxml/jackson/module/jackson-module-kotlin/2.13.5/jackson-module-kotlin-2.13.5.jar> |
| charset-jvm-0.0.8.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/fleeksoft/charset/charset-jvm/0.0.8/charset-jvm-0.0.8.jar> |
| io-core-jvm-0.0.8.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/fleeksoft/io/io-core-jvm/0.0.8/io-core-jvm-0.0.8.jar> |
| ksoup-jvm-0.2.6.jar | MIT | <https://repo1.maven.org/maven2/com/fleeksoft/ksoup/ksoup-jvm/0.2.6/ksoup-jvm-0.2.6.jar> |
| jsr305-3.0.2.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/google/code/findbugs/jsr305/3.0.2/jsr305-3.0.2.jar> |
| protobuf-javalite-4.35.0.jar | BSD-3-Clause | <https://repo1.maven.org/maven2/com/google/protobuf/protobuf-javalite/4.35.0/protobuf-javalite-4.35.0.jar> |
| okhttp-dnsoverhttps-5.3.2.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/squareup/okhttp3/okhttp-dnsoverhttps/5.3.2/okhttp-dnsoverhttps-5.3.2.jar> |
| okhttp-jvm-5.3.2.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/squareup/okhttp3/okhttp-jvm/5.3.2/okhttp-jvm-5.3.2.jar> |
| okio-jvm-3.16.4.jar | Apache-2.0 | <https://repo1.maven.org/maven2/com/squareup/okio/okio-jvm/3.16.4/okio-jvm-3.16.4.jar> |
| stately-concurrency-jvm-2.1.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/co/touchlab/stately-concurrency-jvm/2.1.0/stately-concurrency-jvm-2.1.0.jar> |
| stately-strict-jvm-2.1.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/co/touchlab/stately-strict-jvm/2.1.0/stately-strict-jvm-2.1.0.jar> |
| d2j-base-cmd-2.4.39.jar | Apache-2.0 | <https://repo1.maven.org/maven2/de/femtopedia/dex2jar/d2j-base-cmd/2.4.39/d2j-base-cmd-2.4.39.jar> |
| d2j-external-2.4.39.jar | Apache-2.0 | <https://repo1.maven.org/maven2/de/femtopedia/dex2jar/d2j-external/2.4.39/d2j-external-2.4.39.jar> |
| dex-ir-2.4.39.jar | Apache-2.0 | <https://repo1.maven.org/maven2/de/femtopedia/dex2jar/dex-ir/2.4.39/dex-ir-2.4.39.jar> |
| dex-reader-2.4.39.jar | Apache-2.0 | <https://repo1.maven.org/maven2/de/femtopedia/dex2jar/dex-reader/2.4.39/dex-reader-2.4.39.jar> |
| dex-reader-api-2.4.39.jar | Apache-2.0 | <https://repo1.maven.org/maven2/de/femtopedia/dex2jar/dex-reader-api/2.4.39/dex-reader-api-2.4.39.jar> |
| dex-translator-2.4.39.jar | Apache-2.0 | <https://repo1.maven.org/maven2/de/femtopedia/dex2jar/dex-translator/2.4.39/dex-translator-2.4.39.jar> |
| cryptography-bigint-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-bigint-jvm/0.6.0/cryptography-bigint-jvm-0.6.0.jar> |
| cryptography-core-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-core-jvm/0.6.0/cryptography-core-jvm-0.6.0.jar> |
| cryptography-provider-base-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-provider-base-jvm/0.6.0/cryptography-provider-base-jvm-0.6.0.jar> |
| cryptography-provider-jdk-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-provider-jdk-jvm/0.6.0/cryptography-provider-jdk-jvm-0.6.0.jar> |
| cryptography-provider-optimal-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-provider-optimal-jvm/0.6.0/cryptography-provider-optimal-jvm-0.6.0.jar> |
| cryptography-random-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-random-jvm/0.6.0/cryptography-random-jvm-0.6.0.jar> |
| cryptography-serialization-asn1-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-serialization-asn1-jvm/0.6.0/cryptography-serialization-asn1-jvm-0.6.0.jar> |
| cryptography-serialization-asn1-modules-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-serialization-asn1-modules-jvm/0.6.0/cryptography-serialization-asn1-modules-jvm-0.6.0.jar> |
| cryptography-serialization-pem-jvm-0.6.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/dev/whyoleg/cryptography/cryptography-serialization-pem-jvm/0.6.0/cryptography-serialization-pem-jvm-0.6.0.jar> |
| ktor-http-jvm-3.5.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/io/ktor/ktor-http-jvm/3.5.0/ktor-http-jvm-3.5.0.jar> |
| ktor-io-jvm-3.5.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/io/ktor/ktor-io-jvm/3.5.0/ktor-io-jvm-3.5.0.jar> |
| ktor-utils-jvm-3.5.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/io/ktor/ktor-utils-jvm/3.5.0/ktor-utils-jvm-3.5.0.jar> |
| annotations-23.0.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/annotations/23.0.0/annotations-23.0.0.jar> |
| kotlin-reflect-2.4.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-reflect/2.4.0/kotlin-reflect-2.4.0.jar> |
| kotlin-stdlib-2.4.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/2.4.0/kotlin-stdlib-2.4.0.jar> |
| kotlin-stdlib-jdk7-2.3.20.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib-jdk7/2.3.20/kotlin-stdlib-jdk7-2.3.20.jar> |
| kotlin-stdlib-jdk8-2.3.20.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib-jdk8/2.3.20/kotlin-stdlib-jdk8-2.3.20.jar> |
| atomicfu-jvm-0.33.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlinx/atomicfu-jvm/0.33.0/atomicfu-jvm-0.33.0.jar> |
| kotlinx-coroutines-core-jvm-1.11.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.11.0/kotlinx-coroutines-core-jvm-1.11.0.jar> |
| kotlinx-datetime-jvm-0.8.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-datetime-jvm/0.8.0/kotlinx-datetime-jvm-0.8.0.jar> |
| kotlinx-io-bytestring-jvm-0.9.1.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-io-bytestring-jvm/0.9.1/kotlinx-io-bytestring-jvm-0.9.1.jar> |
| kotlinx-io-core-jvm-0.9.1.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-io-core-jvm/0.9.1/kotlinx-io-core-jvm-0.9.1.jar> |
| kotlinx-serialization-core-jvm-1.11.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-core-jvm/1.11.0/kotlinx-serialization-core-jvm-1.11.0.jar> |
| kotlinx-serialization-json-jvm-1.11.0.jar | Apache-2.0 | <https://repo1.maven.org/maven2/org/jetbrains/kotlinx/kotlinx-serialization-json-jvm/1.11.0/kotlinx-serialization-json-jvm-1.11.0.jar> |
| json-20251224.jar | Public domain | <https://repo1.maven.org/maven2/org/json/json/20251224/json-20251224.jar> |
| jsoup-1.22.2.jar | MIT | <https://repo1.maven.org/maven2/org/jsoup/jsoup/1.22.2/jsoup-1.22.2.jar> |
| rhino-1.8.1.jar | MPL-2.0 | <https://repo1.maven.org/maven2/org/mozilla/rhino/1.8.1/rhino-1.8.1.jar> |
| rhino-engine-1.8.1.jar | MPL-2.0 | <https://repo1.maven.org/maven2/org/mozilla/rhino-engine/1.8.1/rhino-engine-1.8.1.jar> |
| asm-analysis-9.11.1.jar | BSD-3-Clause | <https://repo1.maven.org/maven2/org/ow2/asm/asm-analysis/9.11.1/asm-analysis-9.11.1.jar> |
| asm-commons-9.11.1.jar | BSD-3-Clause | <https://repo1.maven.org/maven2/org/ow2/asm/asm-commons/9.11.1/asm-commons-9.11.1.jar> |
| asm-tree-9.11.1.jar | BSD-3-Clause | <https://repo1.maven.org/maven2/org/ow2/asm/asm-tree/9.11.1/asm-tree-9.11.1.jar> |
| asm-util-9.11.1.jar | BSD-3-Clause | <https://repo1.maven.org/maven2/org/ow2/asm/asm-util/9.11.1/asm-util-9.11.1.jar> |
| slf4j-api-2.0.18.jar | MIT | <https://repo1.maven.org/maven2/org/slf4j/slf4j-api/2.0.18/slf4j-api-2.0.18.jar> |

The desktop app itself carries modified copies of two dex-ir classes (`UnSSATransformer`, `Ir2JRegAssignTransformer`; dex2jar,
Copyright (c) 2009-2013 Panxiaobo and contributors, Apache-2.0), changed to use less memory. The changes are named in
their sources in `desktop/cloudstream-bridge/src/com/googlecode/dex2jar/ir/ts/`.

## Samsung Tizen and LG webOS TV app (and the web app in the desktop tarballs)

| Component | Version | Licence | Source |
|---|---|---|---|
| hls.js (`vendor/hls.js`, with its licence text) | 1.5.20 | Apache-2.0 | <https://github.com/video-dev/hls.js> |

## Notifier (`cosmistream-notifier.jar`)

No third-party code in the jar. The container image is built on Eclipse Temurin's images, which carry their own
licences (OpenJDK: GPL-2.0-only WITH Classpath-exception-2.0).

## Notes

1. `me.xdrop:fuzzywuzzy` (a dependency of the CloudStream library, in the Android apps) declares "GPL 2" in its own
   metadata.
2. `org.videolan.android:libvlc-all` declares LGPL 2.1; the VLC build inside also contains GPL-2.0-or-later modules.

## Licence texts

The GPL-3.0 text is in [LICENSE](LICENSE). The others: <https://spdx.org/licenses/>. The source of CosmiStream,
including the scripts that build every package, is at <https://codefloe.com/BarisBayraktar/CosmiStream>.
