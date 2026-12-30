import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    id("com.android.library")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
            implementation("org.jetbrains.kotlinx:kotlinx-html-jvm:0.12.0")
            // HTTP client for web scraping: app.cosmistream.addon.http.HttpClient (in this module);
            // org.jetbrains.kotlinx:kotlinx-http-client does not exist on Maven Central.
        }
        
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
        }
    }
}

android {
    namespace = "app.cosmistream.core"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// TranslationTablesTest reads both apps' translation tables: re-run it when they change.
tasks.withType<Test>().configureEach {
    inputs.files(
        rootProject.file("android-app/src/main/kotlin/app/cosmistream/android/AppI18n.kt"),
        rootProject.file("desktop/src/main/java/app/cosmistream/I18n.java"),
        fileTree(rootProject.file("android-app/src/main/assets/i18n")),
        fileTree(rootProject.file("desktop/src/main/resources/i18n")),
    ).withPathSensitivity(PathSensitivity.RELATIVE).withPropertyName("translationTables")
}
