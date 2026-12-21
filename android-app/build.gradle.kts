import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "app.cosmistream.android"
    // libmpv 1.0.0's AAR metadata requires compileSdk >= 36 and minSdk >= 26 (Android 8.0).
    compileSdk = 36
    defaultConfig {
        applicationId = "app.cosmistream.android"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-alpha"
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
            // Compress native libs in the APK (libmpv's FFmpeg + libtorrent4j are ~40 MB per ABI uncompressed);
            // they're extracted at install time. Roughly halves the download size of the sideloaded APKs.
            useLegacyPackaging = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.leanback:leanback:1.2.0")
    implementation("androidx.tvprovider:tvprovider:1.1.0")
    // Release notifications: UnifiedPush (push from the self-hosted notifier) + WorkManager (local fallback checks).
    implementation("org.unifiedpush.android:connector:3.3.6")
    implementation("androidx.work:work-runtime:2.10.0")
    // Playback engine: embedded libmpv (FFmpeg + libass) with native libs for all four ABIs.
    implementation("dev.jdtech.mpv:libmpv:1.0.0")
    // BitTorrent streaming engine (Java API + native libs per ABI)
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-35")
    implementation("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-35")
    implementation("org.libtorrent4j:libtorrent4j-android-arm:2.1.0-35")
    implementation("org.libtorrent4j:libtorrent4j-android-x86_64:2.1.0-35")
    implementation("org.libtorrent4j:libtorrent4j-android-x86:2.1.0-35")

    // JVM unit tests for the pure notification logic (real org.json instead of android.jar's stubs).
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
