import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import com.android.build.api.variant.FilterConfiguration
import java.io.DataOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.tukaani.xz.ARM64Options
import org.tukaani.xz.ARMThumbOptions
import org.tukaani.xz.FilterOptions
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.X86Options
import org.tukaani.xz.XZOutputStream

buildscript {
    repositories { mavenCentral() }
    // Packs the download tools (PackTools below).
    dependencies { classpath("org.tukaani:xz:1.13") }
}

plugins {
    id("com.android.application")
    kotlin("android")
}

val baseVersionCode = 50
// Distinct versionCode offsets per ABI so F-Droid and Android install the matching split
// (higher code for 64-bit arm64-v8a ensures 64-bit devices prefer it over 32-bit armeabi-v7a).
val abiVersionOffsets = mapOf(
    "armeabi-v7a" to 1,
    "arm64-v8a" to 2,
    "x86" to 3,
    "x86_64" to 4,
)

android {
    namespace = "app.cosmistream.android"
    // libmpv 1.0.0's AAR metadata requires compileSdk >= 36.
    compileSdk = 36
    defaultConfig {
        applicationId = "app.cosmistream.android"
        minSdk = 26 // Android 8.0: libmpv and the isolated CloudStream plugins need it
        targetSdk = 35
        versionCode = baseVersionCode * 10
        versionName = "0.7.10"
        // The app's own languages (assets/i18n): the libraries bring their few texts in some eighty.
        @Suppress("DEPRECATION")
        resourceConfigurations += listOf("en", "ar", "de", "es", "fr", "it", "ja", "ko", "nl", "pl", "pt", "pt-rBR", "pt-rPT",
            "ru", "tr", "zh", "zh-rCN", "zh-rHK", "zh-rTW")
        // packaging/android-plugin-vm-test.sh: plugin isolation, checked in an emulator.
        // packaging/android-kodi-vm-test.sh passes its own.
        testInstrumentationRunner = providers.gradleProperty("vmRunner").orNull ?: "app.cosmistream.android.cs.CsVmTest"
        // Trakt API app (PKCE, no client secret). Its client ID is public by design; TRAKT_CLIENT_ID as a Gradle property
        // (-PTRAKT_CLIENT_ID=…) or environment variable overrides it. Redirect URI registered on the app (a bounce page that
        // forwards to cosmistream://trakt/callback or shows the code): https://barisbayraktar.codefloe.page/cosmistream/trakt/callback/
        val traktClientId = (providers.gradleProperty("TRAKT_CLIENT_ID").orNull ?: providers.environmentVariable("TRAKT_CLIENT_ID").orNull)
            ?.trim()?.takeIf { it.isNotEmpty() } ?: "29ptKY0HRLr8MqeK7j8JAIa1YKGjzVIvrUcIx-SnCmQ"
        buildConfigField("String", "TRAKT_CLIENT_ID", "\"${traktClientId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }}\"")
    }
    buildFeatures {
        buildConfig = true
        // The interface between the app and the isolated CloudStream plugin process.
        aidl = true
    }
    // Two apps: the phone / tablet app, and CosmiStream TV for Android TV boxes: its own app id (installs next to
    // the phone app), always the 10-foot layout, light on memory and GPU (16-bit images, no banner animations).
    // It offers no downloads, so it ships yt-dlp without the FFmpeg that merges them (about 30 MB per ABI).
    flavorDimensions += "device"
    productFlavors {
        create("mobile") {
            dimension = "device"
            buildConfigField("boolean", "TV_BUILD", "false")
        }
        create("tv") {
            dimension = "device"
            applicationIdSuffix = ".tv"
            buildConfigField("boolean", "TV_BUILD", "true")
        }
    }
    // libtorrent4j ships native libs for 4 ABIs; build one small APK per ABI plus a universal APK
    // (x86/x86_64 kept for emulators and x86 Android TV boxes).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = true
        }
    }
    packaging {
        jniLibs {
            // Compress native libs in the APK (libmpv's FFmpeg + libtorrent4j + libVLC are large uncompressed);
            // they're extracted at install time. Roughly halves the download size of the sideloaded APKs.
            useLegacyPackaging = true
            // Both libmpv and libvlc-all ship libc++_shared.so; keep one copy per ABI.
            pickFirsts += "**/libc++_shared.so"
            // Shipped as libpython.xz.so and libffmpeg.xz.so instead (PackTools below), much smaller.
            excludes += setOf("**/libpython.zip.so", "**/libffmpeg.zip.so")
            // libpython.xz.so refers to these by checksum, so they have to stay as they are.
            keepDebugSymbols += setOf("**/libkpy*.so", "**/libsqlite3.so", "**/libandroid-support.so")
        }
        resources {
            // Licence / index files that several of the CloudStream library's dependencies all ship.
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/LICENSE.md", "META-INF/NOTICE.md",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/*.version",
                // Sources of protobuf's own messages, which nothing reads at run time.
                "google/**/*.proto"
            )
            pickFirsts += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/io.netty.versions.properties")
        }
    }
    // Release signing comes from the environment (CI secrets). Without it, release builds fall back to
    // the debug key so the minified APK can still be installed and tested locally.
    val releaseKeystore = System.getenv("COSMISTREAM_KEYSTORE")?.let { file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                val storePass = System.getenv("COSMISTREAM_KEYSTORE_PASSWORD")
                storePassword = storePass
                keyAlias = System.getenv("COSMISTREAM_KEY_ALIAS")
                // keytool's default (RETURN at the key password prompt) gives the key the keystore's password.
                keyPassword = System.getenv("COSMISTREAM_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: storePass
            }
        }
    }
    buildTypes {
        // Debug builds install next to the release app (own package id, own data) and say so in the launcher.
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["appLabel"] = "CosmiStream Debug"
        }
        release {
            manifestPlaceholders["appLabel"] = "CosmiStream"
            // R8: shrink, optimize and obfuscate code, then drop unused resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
                "proguard-kodi.pro"
            )
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // NewPipeExtractor uses Java 9+ library APIs (List.of, Optional.isEmpty, …) missing below API 33/34.
        isCoreLibraryDesugaringEnabled = true
    }
}

androidComponents {
    onVariants { variant ->
        val tv = variant.flavorName == "tv"
        val debug = variant.buildType == "debug"
        // The phone app ships it as libvlc.xz.so (PackTools below).
        if (!tv) variant.packaging.jniLibs.excludes.add("**/libvlc.so")
        variant.manifestPlaceholders.put("appLabel", "CosmiStream" + (if (tv) " TV" else "") + (if (debug) " Debug" else ""))
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            val offset = abiVersionOffsets[abi] ?: 0
            output.versionCode.set(baseVersionCode * 10 + offset)
            // Phone APKs keep their names (CodeFloe, Obtainium, the F-Droid repo and the in-app updater match
            // "android-app-<abi>-release.apk"); TV APKs: CosmiStream-TV-<version>-<arm64|armv7|x86_64|x86|universal>.apk.
            val name = if (tv) {
                val short = when (abi) { "arm64-v8a" -> "arm64"; "armeabi-v7a" -> "armv7"; null -> "universal"; else -> abi }
                "CosmiStream-TV-" + android.defaultConfig.versionName + "-" + short + (if (debug) "-debug" else "") + ".apk"
            } else {
                "android-app-" + (abi ?: "universal") + "-" + variant.buildType + ".apk"
            }
            (output as? com.android.build.api.variant.impl.VariantOutputImpl)?.outputFileName?.set(name)
        }
    }
}

// QrCodeTest writes PBM files for checking with zbarimg when run with -Pqr.dump=<dir>.
tasks.withType<Test>().configureEach {
    providers.gradleProperty("qr.dump").orNull?.let { systemProperty("qr.dump", it) }
    providers.gradleProperty("pack.check").orNull?.let { systemProperty("pack.check", it) } // PackedToolsTest
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // The CloudStream library (below) brings kotlin-stdlib / kotlinx 2.4-era metadata, newer than this
        // build's Kotlin compiler reads by default. Only Java code (app/cosmistream/android/cs) uses the library.
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.leanback:leanback:1.2.0")
    // Installs the baseline profile (src/main/baseline-prof.txt) on sideloaded installs too: Home, the leanback rows
    // and image loading are compiled ahead of time instead of running interpreted on a slow TV box's first days.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    // Release notifications: UnifiedPush (push from the self-hosted notifier) + WorkManager (local fallback checks).
    implementation("org.unifiedpush.android:connector:3.3.6")
    implementation("androidx.work:work-runtime:2.10.0")
    // Playback engine: embedded libmpv (FFmpeg + libass) with libVLC fallback, native libs for all four ABIs.
    implementation("dev.jdtech.mpv:libmpv:1.0.0")
    implementation("org.videolan.android:libvlc-all:3.6.5")
    // Dolby Vision / HDR10+ engine (Apache-2.0 AndroidX Media3 ExoPlayer, as in Just Player): hardware MediaCodec
    // Dolby Vision / HEVC decoders straight to the player's SurfaceView, HLS / DASH, side-loaded subtitles drawn by
    // media3-ui's SubtitleView. 1.8.x needs compileSdk >= 35, minSdk 21, and no Kotlin stdlib of its own.
    val media3 = "1.8.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    // FFmpeg audio decoders for ExoPlayer (TrueHD, DTS…), Jellyfin's build of Media3's extension. GPL-3.0.
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:$media3+1")
    // BitTorrent streaming engine (Java API + 16 KB page-size aligned native libs per ABI)
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-arm:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-39")
    implementation("org.libtorrent4j:libtorrent4j-android-x86:2.1.0-39")
    // Official YouTube channel episodes (search + stream resolution); GPLv3 like this app. v0.27.1 is the newest tag
    // built without a Kotlin stdlib dependency (v0.27.2 pulls kotlin-stdlib 2.5, newer than this build's compiler).
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.1") {
        // Its protobuf-lite messages run on the full protobuf runtime UnifiedPush's Tink already brings (the full
        // runtime contains the lite classes; both together are duplicate classes).
        exclude(group = "com.google.protobuf", module = "protobuf-javalite")
    }
    // CloudStream plugins (.cs3): the CloudStream library they are compiled against (MainAPI, extractors, NiceHttp,
    // Jsoup, Jackson, coroutines). Plugins are loaded by app/cosmistream/android/cs/CsRunner in an isolated process.
    implementation("com.github.recloudstream.cloudstream:library-android:v4.8.0") {
        // The app's own NewPipeExtractor (TeamNewPipe, above) and full protobuf runtime serve the library too.
        exclude(group = "com.github.teamnewpipe")
        exclude(group = "com.google.protobuf", module = "protobuf-javalite")
    }
    // Exposed at compile time for CsEngine / CsGate / CloudflareKiller (NiceHttp pulls okhttp3).
    implementation("com.github.Blatzar:NiceHttp:0.4.18")
    // At least the protobuf version NewPipeExtractor's generated code was built with (Tink alone asks for 4.33).
    implementation("com.google.protobuf:protobuf-java:4.36.2")
    // yt-dlp downloads (GPLv3 youtubedl-android: bundled Python + yt-dlp, and FFmpeg for merging / remuxing).
    // FFmpeg only for downloads, which the TV app doesn't offer (YtDlp works without it).
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    "mobileImplementation"("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    // Unpacks libpython.xz.so and libffmpeg.xz.so (PackedTools).
    implementation("org.tukaani:xz:1.13")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    // Calls into CPython in the isolated Kodi add-on process (no JNI code of our own, so no NDK).
    implementation("net.java.dev.jna:jna:5.17.0@aar")

    // JVM unit tests for the pure notification logic (real org.json instead of android.jar's stubs).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    // Live-service checks (YouTube / iptv-org / Pluto TV) are skipped unless COSMISTREAM_LIVE_TESTS=1 is set.
}

// libc++_shared.so: libmpv and libvlc-all both ship one and only one is packaged per ABI (pickFirsts above). libVLC's
// armeabi-v7a / x86 copies are older and lack std::to_chars(float), which libmpv needs, so libmpv failed to load
// ("cannot locate symbol _ZNSt6__ndk18to_charsEPcS0_f") on 32-bit ARM TVs and x86 boxes and every file fell back
// to libVLC. libmpv's copy has every libc++ symbol libVLC uses (checked for all four ABIs), so it is extracted from
// the libmpv AAR into this module's own jniLibs, which are merged before the dependencies' and win pickFirsts.
val mpvLibcxxDir = layout.buildDirectory.dir("generated/mpv-libcxx")
val extractMpvLibcxx = tasks.register<Copy>("extractMpvLibcxx") {
    // libmpv's unpacked jni folder, as resolved for the app itself (no extra download; works offline).
    val jni = configurations.named("mobileReleaseRuntimeClasspath").map { cfg ->
        cfg.incoming.artifactView {
            attributes.attribute(Attribute.of("artifactType", String::class.java), "android-jni")
            componentFilter { it is ModuleComponentIdentifier && it.group == "dev.jdtech.mpv" && it.module == "libmpv" }
        }.files
    }
    from(jni) { include("*/libc++_shared.so") }
    includeEmptyDirs = false
    into(mpvLibcxxDir)
}
android { sourceSets["main"].jniLibs.srcDir(mpvLibcxxDir) }
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") || it.name.startsWith("merge") && it.name.endsWith("NativeLibs") }
    .configureEach { dependsOn(extractMpvLibcxx) }

// Python for the isolated Kodi add-on process (KodiPluginService). That process can open none of the app's files, so
// it loads CPython from the APK's native libraries: libraries and compiled modules are unpacked from
// youtubedl-android's libpython.zip.so under lib*.so names, and the standard library is one stored (uncompressed,
// so that nothing is needed to read it) zip that Python imports straight from there. With a CPython 3.12 at hand
// (KODI_PYTHON312, as a property or in the environment, else python3.12 on PATH) the zip holds bytecode, which the
// add-on process would otherwise compile at every start (tools/kodi_compile_stdlib.py).
abstract class ExtractKodiPython : DefaultTask() {
    @get:InputFiles abstract val jni: ConfigurableFileCollection
    @get:InputFile abstract val compiler: RegularFileProperty
    /** The build machine's Python 3.12, or "" when there is none. */
    @get:Input abstract val python: Property<String>
    /** Only for trying the task on another Python: its bytecode does not run on the device. */
    @get:Input abstract val anyPythonForTests: Property<Boolean>
    @get:OutputDirectory abstract val output: DirectoryProperty

    @TaskAction
    fun extract() {
        val out = output.get().asFile
        out.deleteRecursively()
        val archives = jni.asFileTree.matching { include("**/libpython.zip.so") }.files
        check(archives.isNotEmpty()) { "libpython.zip.so not found in youtubedl-android" }
        for (archive in archives) unpack(archive, out.resolve(archive.parentFile.name).apply { mkdirs() })
    }

    /** [plain] (the stdlib as sources) as bytecode, or unchanged when that can't be done: a build never fails on it. */
    private fun compile(plain: ByteArray): ByteArray {
        fun unchanged(why: String): ByteArray {
            logger.warn("WARNING: Kodi add-ons' Python library is not precompiled ($why): slower add-on starts. Set KODI_PYTHON312 to a CPython 3.12.")
            return plain
        }
        return if (python.get().isEmpty()) {
            unchanged("no python3.12 found")
        } else {
            val source = temporaryDir.resolve("plain.zip").apply { writeBytes(plain) }
            val target = temporaryDir.resolve("compiled.zip").apply { delete() }
            val command = mutableListOf(python.get(), "-S", "-B", "-P", compiler.get().asFile.path, source.path, target.path)
            if (anyPythonForTests.get()) {
                logger.warn("WARNING: kodiPythonAnyVersionForTests is set: this APK's add-on isolation may not work.")
                command += "--any-version-for-tests"
            }
            try {
                val builder = ProcessBuilder(command).redirectErrorStream(true)
                builder.environment().keys.removeIf { it.startsWith("PYTHON") }
                builder.environment()["PYTHONHASHSEED"] = "0"
                val process = builder.start()
                val said = process.inputStream.bufferedReader().readText().trim()
                if (process.waitFor() == 0) target.readBytes() else unchanged(said.takeLast(300))
            } catch (e: IOException) {
                unchanged(e.message ?: "python could not be run")
            }
        }
    }

    private fun unpack(archive: File, dir: File) = ZipFile(archive).use { zip ->
        fun read(path: String): ByteArray {
            val entry = zip.getEntry(path) ?: error("$path missing from ${archive.name}")
            return zip.getInputStream(entry).use { it.readBytes() }
        }
        // For the .so files only: a symbolic link is an entry whose text is its target.
        fun library(name: String): ByteArray {
            var path = name
            repeat(5) {
                val data = read(path)
                if (data.size > 4 && data[1] == 'E'.code.toByte() && data[2] == 'L'.code.toByte()) return data
                path = path.substringBeforeLast('/') + "/" + String(data)
            }
            error("$name: too many links")
        }
        fun copy(from: String, to: String) = dir.resolve(to).writeBytes(library(from))
        for ((from, to) in LIBRARIES) copy("usr/lib/$from", to)
        dir.resolve("libkpy_cacert.so").writeBytes(read("usr/etc/tls/cert.pem"))
        val stdlib = sortedMapOf<String, ByteArray>()
        val prefix = "usr/lib/python3.12/"
        for (entry in zip.entries()) {
            val name = entry.name
            if (entry.isDirectory || !name.startsWith(prefix)) continue
            val rel = name.removePrefix(prefix)
            val file = rel.substringAfterLast('/')
            val top = rel.removePrefix("site-packages/").substringBefore('/')
            if (rel.startsWith("lib-dynload/")) {
                val module = file.substringBefore('.')
                if (SKIP_MODULES.none { module.startsWith(it) }) copy(name, "libkpym_$module.so")
            } else if (rel.startsWith("site-packages/Cryptodome/") && file.endsWith(".so")) {
                copy(name, "libkpyc_" + rel.removePrefix("site-packages/").substringBeforeLast('/').replace('/', '-') + "-" + file)
            } else if (file.endsWith(".py") && top !in SKIP_PACKAGES && "/test/" !in "/$rel" && "/tests/" !in "/$rel" &&
                (!rel.startsWith("site-packages/") || top == "Cryptodome" || top == "mutagen")) {
                stdlib[rel] = read(name)
            }
        }
        val plain = ByteArrayOutputStream()
        ZipOutputStream(plain).use { z ->
            for ((name, data) in stdlib) {
                val entry = ZipEntry(name)
                entry.method = ZipEntry.STORED
                entry.size = data.size.toLong()
                entry.crc = CRC32().apply { update(data) }.value
                entry.time = 0 // reproducible builds
                z.putNextEntry(entry)
                z.write(data)
            }
        }
        dir.resolve("libkpy_stdlib.so").writeBytes(compile(plain.toByteArray()))
    }

    private companion object {
        // A renamed library is found by the SONAME inside it. libandroid-support.so has none, so it keeps its name.
        val LIBRARIES = mapOf(
            "libpython3.12.so.1.0" to "libkpy_python.so", "libandroid-support.so" to "libandroid-support.so",
            "libz.so.1" to "libkpy_z.so", "libcrypto.so.3" to "libkpy_crypto.so", "libssl.so.3" to "libkpy_ssl.so",
            "libsqlite3.so" to "libsqlite3.so", "libbz2.so.1.0" to "libkpy_bz2.so", "liblzma.so.5" to "libkpy_lzma.so",
            "libffi.so" to "libkpy_ffi.so", "libexpat.so.1" to "libkpy_expat.so"
        )
        val SKIP_MODULES = listOf("_test", "_xx", "xx", "_ctypes_test", "_curses", "_dbm", "_gdbm", "readline", "ossaudiodev", "syslog", "_crypt", "_multiprocessing", "_posixshmem")
        val SKIP_PACKAGES = setOf("idlelib", "tkinter", "turtledemo", "ensurepip", "lib2to3", "pydoc_data", "curses")
    }
}

val extractKodiPython = tasks.register<ExtractKodiPython>("extractKodiPython") {
    jni.from(configurations.named("mobileReleaseRuntimeClasspath").map { cfg ->
        cfg.incoming.artifactView {
            attributes.attribute(Attribute.of("artifactType", String::class.java), "android-jni")
            componentFilter { it is ModuleComponentIdentifier && it.group == "io.github.junkfood02.youtubedl-android" && it.module == "library" }
        }.files
    })
    compiler.set(layout.projectDirectory.file("tools/kodi_compile_stdlib.py"))
    python.set(
        providers.gradleProperty("KODI_PYTHON312")
            .orElse(providers.environmentVariable("KODI_PYTHON312"))
            .orElse(providers.environmentVariable("PATH").map { path ->
                path.split(File.pathSeparator).map { File(it, "python3.12") }.firstOrNull { it.canExecute() }?.path ?: ""
            })
            .orElse("")
    )
    anyPythonForTests.set(providers.gradleProperty("kodiPythonAnyVersionForTests").map { true }.orElse(false))
    output.set(layout.buildDirectory.dir("generated/kodi-python"))
}
android { sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("generated/kodi-python")) }
tasks.matching { it.name.startsWith("merge") && (it.name.endsWith("JniLibFolders") || it.name.endsWith("NativeLibs")) }
    .configureEach { dependsOn(extractKodiPython) }

// youtubedl-android ships Python and FFmpeg as zips inside its native libraries, half of the APK's size. PackTools
// writes the same files as one xz stream each, which app/cosmistream/android/PackedTools.kt unpacks on first use:
//  - libraries nothing links to (gio, FFTW's other precisions, ncurses…), static libraries and tests are left out,
//  - files the APK already holds for the isolated Kodi process (ExtractKodiPython) are only referred to,
//  - yt-dlp's own zip goes in uncompressed, so that it is compressed together with Python's library.
// The file: "CSPK", a version byte, the SHA-256 of the contents, then the xz stream of entries (see [write]).
@CacheableTask
abstract class PackTools : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val jni: ConfigurableFileCollection
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val resources: ConfigurableFileCollection
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val kodi: DirectoryProperty
    @get:OutputDirectory abstract val python: DirectoryProperty
    @get:OutputDirectory abstract val ffmpeg: DirectoryProperty
    @get:OutputDirectory abstract val vlc: DirectoryProperty

    private class Item(val name: String, val data: ByteArray, val link: Boolean)

    @TaskAction
    fun pack() {
        val files = jni.asFileTree.files
        fun find(abi: String, name: String) = files.firstOrNull { it.name == name && it.parentFile.name == abi }
            ?: error("$name for $abi not found in youtubedl-android")
        val ytdlp = resources.asFileTree.files.single { it.name == "ytdlp" && it.parentFile.name == "raw" }
        listOf(python, ffmpeg, vlc).forEach { it.get().asFile.deleteRecursively() }
        // Each encoder takes up to 200 MB.
        val pool = Executors.newFixedThreadPool(minOf(4, Runtime.getRuntime().availableProcessors()))
        try {
            val jobs = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").flatMap { abi ->
                val py = unzip(find(abi, "libpython.zip.so")).filter { wantedPython(it.name) }
                val ff = unzip(find(abi, "libffmpeg.zip.so")).filter { LIBRARY.matches(it.name) }
                val starts = listOf("libpython.so", "libqjs.so", "libffmpeg.so", "libffprobe.so").map { find(abi, it).readBytes() } +
                    py.filter { !it.link && it.name.endsWith(".so") && !LIBRARY.matches(it.name) }.map { it.data }
                val used = reachable(starts, py, ff)
                val shared = kodi.get().asFile.resolve(abi).listFiles().orEmpty().associateBy { sha(it.readBytes()) }
                listOf(
                    Callable { write(python.get().asFile.resolve("$abi/libpython.xz.so"), abi, py.filter { it in used || !LIBRARY.matches(it.name) }, shared, ytdlp) },
                    Callable { write(ffmpeg.get().asFile.resolve("$abi/libffmpeg.xz.so"), abi, ff.filter { it in used }, emptyMap(), null) },
                    // The backup player: most people never need it.
                    Callable { write(vlc.get().asFile.resolve("$abi/libvlc.xz.so"), abi, listOf(Item("libvlc.so", find(abi, "libvlc.so").readBytes(), false)), emptyMap(), null) }
                )
            }
            pool.invokeAll(jobs).forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun wantedPython(name: String): Boolean {
        if (LIBRARY.matches(name)) return true
        if (!name.startsWith("usr/lib/python3.12/")) return name.startsWith("usr/etc/tls/") || name.startsWith("usr/lib/ossl-modules/")
        val rel = name.removePrefix("usr/lib/python3.12/")
        val file = rel.substringAfterLast('/')
        if (rel.startsWith("lib-dynload/")) return SKIP_MODULES.none { file.startsWith(it) }
        return (file.endsWith(".py") || file.endsWith(".so")) && rel.substringBefore('/') !in SKIP_PACKAGES &&
            "/test/" !in "/$rel" && "/tests/" !in "/$rel"
    }

    /** The zip's files; a symbolic link has its target as [Item.data]. */
    private fun unzip(file: File): List<Item> {
        val raw = file.readBytes()
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        var end = raw.size - 22
        while (buf.getInt(end) != 0x06054b50) end--
        var at = buf.getInt(end + 16)
        val links = HashSet<String>()
        repeat(buf.getShort(end + 10).toInt() and 0xffff) {
            check(buf.getInt(at) == 0x02014b50) { "${file.name}: damaged" }
            val length = buf.getShort(at + 28).toInt() and 0xffff
            if (buf.getInt(at + 38) ushr 28 == 0xA) links += String(raw, at + 46, length)
            at += 46 + length + (buf.getShort(at + 30).toInt() and 0xffff) + (buf.getShort(at + 32).toInt() and 0xffff)
        }
        return ZipFile(file).use { zip ->
            zip.entries().asSequence().filter { !it.isDirectory }
                .map { e -> Item(e.name, zip.getInputStream(e).use { it.readBytes() }, e.name in links) }
                .sortedBy { it.name }.toList()
        }
    }

    /** What the programs and modules in [starts] link to, directly or not. Python's folder is searched first, as on the device. */
    private fun reachable(starts: List<ByteArray>, vararg folders: List<Item>): Set<Item> {
        val byName = folders.map { f -> f.filter { LIBRARY.matches(it.name) }.associateBy { it.name.substringAfterLast('/') } }
        val used = LinkedHashSet<Item>()
        val open = ArrayDeque(starts)
        while (open.isNotEmpty()) for (name in needed(open.removeFirst())) {
            val folder = byName.firstOrNull { name in it }
            if (folder == null) {
                check(name in SYSTEM) { "youtubedl-android needs $name, which it doesn't have" }
                continue
            }
            var item = folder.getValue(name)
            while (used.add(item)) {
                if (!item.link) { open += item.data; break }
                val target = String(item.data).substringAfterLast('/')
                item = folder[target] ?: error("${item.name}: link to nothing")
            }
        }
        return used
    }

    /** The DT_NEEDED names of an ELF file. */
    private fun needed(elf: ByteArray): List<String> {
        val b = ByteBuffer.wrap(elf).order(ByteOrder.LITTLE_ENDIAN)
        if (elf.size < 64 || b.getInt(0) != 0x464c457f) return emptyList()
        val wide = elf[4].toInt() == 2
        fun word(at: Int) = if (wide) b.getLong(at).toInt() else b.getInt(at)
        val table = word(if (wide) 32 else 28)
        val step = b.getShort(if (wide) 54 else 42).toInt()
        // type, file offset, address, size in the file
        val segments = (0 until b.getShort(if (wide) 56 else 44)).map { table + it * step }.map { p ->
            if (wide) listOf(b.getInt(p), word(p + 8), word(p + 16), word(p + 32)) else listOf(b.getInt(p), b.getInt(p + 4), b.getInt(p + 8), b.getInt(p + 16))
        }
        val dynamic = segments.firstOrNull { it[0] == 2 } ?: return emptyList()
        val size = if (wide) 8 else 4
        val tags = (dynamic[1] until dynamic[1] + dynamic[3] step size * 2).map { word(it) to word(it + size) }.takeWhile { it.first != 0 }
        val address = tags.first { it.first == 5 }.second
        val segment = segments.first { it[0] == 1 && address >= it[2] && address < it[2] + it[3] }
        val strings = segment[1] + address - segment[2]
        return tags.filter { it.first == 1 }.map { (_, v) ->
            val from = strings + v
            String(elf, from, (from until elf.size).first { elf[it].toInt() == 0 } - from)
        }
    }

    private fun write(target: File, abi: String, items: List<Item>, shared: Map<String, File>, ytdlp: File?) {
        val (links, files) = items.partition { it.link }
        val (copies, own) = files.partition { sha(it.data) in shared }
        val (binaries, texts) = own.partition { it.name.contains(".so") }
        val names = own.map { it.name } + copies.map { it.name }
        // Machine code and text in blocks of their own, each with settings that suit it.
        val dictionary = LZMA2Options(9).apply { dictSize = 16 shl 20; niceLen = 273; depthLimit = 512 }
        fun lzma(lc: Int, lp: Int, pb: Int) = (dictionary.clone() as LZMA2Options).apply { setLcLp(lc, lp); setPb(pb) }
        val code: Array<FilterOptions> = when (abi) {
            "arm64-v8a" -> arrayOf(ARM64Options(), lzma(2, 2, 2))
            "armeabi-v7a" -> arrayOf(ARMThumbOptions(), lzma(2, 1, 1))
            else -> arrayOf(X86Options(), lzma(3, 0, 1))
        }
        val packed = ByteArrayOutputStream()
        val digest = MessageDigest.getInstance("SHA-256")
        val xz = XZOutputStream(packed, code, org.tukaani.xz.XZ.CHECK_CRC32)
        var written = 0L
        val out = DataOutputStream(object : FilterOutputStream(xz) {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
            override fun write(b: ByteArray, off: Int, len: Int) {
                xz.write(b, off, len); digest.update(b, off, len); written += len
            }
            override fun flush() = Unit
        })
        /** 1 = a file: name, size, up to 15 zero bytes to the next multiple of 16 (code filters need it), contents. */
        fun file(name: String, data: ByteArray) {
            out.writeByte(1); out.writeUTF(name); out.writeInt(data.size)
            out.write(ByteArray(((16 - written % 16) % 16).toInt()))
            out.write(data)
        }
        binaries.forEach { file(it.name, it.data) }
        xz.endBlock()
        xz.updateFilters(lzma(4, 0, 0))
        texts.forEach { file(it.name, it.data) }
        /** 2 = a symbolic link: name, target. */
        for (l in links) if (resolves(l, links, names)) { out.writeByte(2); out.writeUTF(l.name); out.writeUTF(String(l.data)) }
        /** 3 = a file the APK also has among its libraries: name, library, size, CRC-32. */
        for (c in copies) {
            out.writeByte(3); out.writeUTF(c.name); out.writeUTF(shared.getValue(sha(c.data)).name)
            out.writeInt(c.data.size); out.writeInt(CRC32().apply { update(c.data) }.value.toInt())
        }
        /** 4 = yt-dlp: the number of files in its zip, then for each the name, the size and the contents. */
        if (ytdlp != null) ZipFile(ytdlp).use { zip ->
            val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            out.writeByte(4); out.writeInt(entries.size)
            for (e in entries) {
                val data = zip.getInputStream(e).use { it.readBytes() }
                out.writeUTF(e.name); out.writeInt(data.size); out.write(data)
            }
        }
        out.writeByte(0)
        xz.finish()
        target.parentFile.mkdirs()
        target.outputStream().use { it.write("CSPK\u0001".toByteArray()); it.write(digest.digest()); packed.writeTo(it) }
    }

    private fun resolves(link: Item, links: List<Item>, names: List<String>): Boolean {
        var name = link.name
        repeat(5) {
            val next = links.firstOrNull { it.name == name } ?: return name in names
            name = name.substringBeforeLast('/') + "/" + String(next.data)
        }
        return false
    }

    private fun sha(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    private companion object {
        /** A shared library right in usr/lib. */
        val LIBRARY = Regex("usr/lib/[^/]+\\.so(\\.[0-9.]+)?")
        val SYSTEM = setOf("libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libmediandk.so", "libOpenSLES.so", "libEGL.so", "libGLESv2.so")
        val SKIP_MODULES = listOf("_test", "_xx", "xx", "_ctypes_test", "_curses", "_dbm", "_gdbm", "readline", "ossaudiodev")
        val SKIP_PACKAGES = setOf("idlelib", "tkinter", "turtledemo", "ensurepip", "lib2to3", "pydoc_data", "curses", "venv")
    }
}

val packTools = tasks.register<PackTools>("packTools") {
    fun artifacts(type: String) = configurations.named("mobileReleaseRuntimeClasspath").map { cfg ->
        cfg.incoming.artifactView {
            attributes.attribute(Attribute.of("artifactType", String::class.java), type)
            componentFilter { it is ModuleComponentIdentifier && (it.group == "io.github.junkfood02.youtubedl-android" || it.module == "libvlc-all") }
        }.files
    }
    jni.from(artifacts("android-jni"))
    resources.from(artifacts("android-res"))
    kodi.set(extractKodiPython.flatMap { it.output })
    python.set(layout.buildDirectory.dir("generated/packed-python"))
    ffmpeg.set(layout.buildDirectory.dir("generated/packed-ffmpeg"))
    vlc.set(layout.buildDirectory.dir("generated/packed-vlc"))
}
android {
    sourceSets["main"].jniLibs.srcDir(layout.buildDirectory.dir("generated/packed-python"))
    // Not in the TV app: it offers no downloads, and unpacking libVLC would keep a slow box busy for many seconds.
    sourceSets["mobile"].jniLibs.srcDir(layout.buildDirectory.dir("generated/packed-vlc"))
    sourceSets["mobile"].jniLibs.srcDir(layout.buildDirectory.dir("generated/packed-ffmpeg"))
}
tasks.matching { it.name.startsWith("merge") && (it.name.endsWith("JniLibFolders") || it.name.endsWith("NativeLibs")) }
    .configureEach { dependsOn(packTools) }

// The licence texts ship inside the APKs, as assets/licences/.
val noticeAssets = tasks.register<Copy>("noticeAssets") {
    from(rootProject.file("LICENSE"), rootProject.file("THIRD-PARTY-NOTICES.md"))
    into(layout.buildDirectory.dir("generated/notices/licences"))
}
android { sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/notices")) }
tasks.named("preBuild") { dependsOn(noticeAssets) }
