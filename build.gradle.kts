plugins {
    kotlin("multiplatform") version "2.5.0" apply false
    kotlin("android") version "2.5.0" apply false
    kotlin("plugin.serialization") version "2.5.0" apply false
    id("com.android.application") version "8.13.2" apply false
    id("com.android.library") version "8.13.2" apply false
}

// Add common dependencies to all Kotlin Multiplatform modules (web scraping / JSON parsing).
// The core module is the only multiplatform module; it can't depend on itself, and the Kotlin
// stdlib is added automatically by the Kotlin plugin.
subprojects {
    pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension> {
            sourceSets.getByName("commonMain").dependencies {
                // HTML DSL for web scraping (the HTTP client lives in core: app.cosmistream.addon.http)
                implementation("org.jetbrains.kotlinx:kotlinx-html-jvm:0.12.0")
                // JSON parsing
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
            }
        }
    }
}
