import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import com.android.build.api.variant.FilterConfiguration
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    kotlin("android")
}

val baseVersionCode = 44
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
        versionName = "0.7.4"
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
        }
        resources {
            // Licence / index files that several of the CloudStream library's dependencies all ship.
            excludes += setOf(
                "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/LICENSE.md", "META-INF/NOTICE.md",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/*.version"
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
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.leanback:leanback:1.2.0")
    // Installs the baseline profile (src/main/baseline-prof.txt) on sideloaded installs too: Home, the leanback rows
    // and image loading are compiled ahead of time instead of running interpreted on a slow TV box's first days.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    // Release notifications: UnifiedPush (push from the self-hosted notifier) + WorkManager (local fallback checks).
    implementation("org.unifiedpush.android:connector:3.3.6")
    implementation("androidx.work:work-runtime:2.12.0")
    // Playback engine: embedded libmpv (FFmpeg + libass) with libVLC fallback, native libs for all four ABIs.
    implementation("dev.jdtech.mpv:libmpv:1.1.0")
    implementation("org.videolan.android:libvlc-all:3.7.8")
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
    implementation("com.google.protobuf:protobuf-java:4.37.1")
    // yt-dlp downloads (GPLv3 youtubedl-android: bundled Python + yt-dlp, and FFmpeg for merging / remuxing).
    // FFmpeg only for downloads, which the TV app doesn't offer (YtDlp works without it).
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    "mobileImplementation"("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
    // Calls into CPython in the isolated Kodi add-on process (no JNI code of our own, so no NDK).
    implementation("net.java.dev.jna:jna:5.19.1@aar")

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

// The licence texts ship inside the APKs, as assets/licences/.
val noticeAssets = tasks.register<Copy>("noticeAssets") {
    from(rootProject.file("LICENSE"), rootProject.file("THIRD-PARTY-NOTICES.md"))
    into(layout.buildDirectory.dir("generated/notices/licences"))
}
android { sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/notices")) }
tasks.named("preBuild") { dependsOn(noticeAssets) }
