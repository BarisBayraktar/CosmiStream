// CosmiStream notifier: self-hosted UnifiedPush/WebPush notifier for followed series and movies.
// Runtime has no third-party dependencies (JDK HttpServer, HttpClient and JCA only).
plugins {
    application
}

val appVersion = rootProject.file("VERSION").takeIf { it.exists() }?.readText()?.trim() ?: "dev"
version = appVersion

application {
    mainClass.set("app.cosmistream.notifier.Main")
    applicationName = "cosmistream-notifier"
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-serial"))
}

tasks.jar {
    archiveFileName.set("cosmistream-notifier.jar")
    manifest {
        attributes(
            "Main-Class" to "app.cosmistream.notifier.Main",
            "Implementation-Title" to "CosmiStream Notifier",
            "Implementation-Version" to appVersion,
        )
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
    testLogging {
        events("passed", "failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
