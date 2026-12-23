pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // NewPipeExtractor (official YouTube channel episodes in the Android app) is published on JitPack only.
        maven("https://jitpack.io") {
            content {
                includeGroupByRegex("com\\.github\\.TeamNewPipe.*")
                // CloudStream plugin runtime (Android): the CloudStream library and its NiceHttp client.
                includeGroupByRegex("com\\.github\\.recloudstream.*")
                includeGroupByRegex("com\\.github\\.Blatzar.*")
            }
        }
    }
}

rootProject.name = "CosmiStream"
include(":core", ":android-app")
include(":notifier")
