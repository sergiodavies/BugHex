import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Windows and Linux app: the shared game code and screens (:shared) in a desktop window.
plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// One version for every build: the Android app's versionName (which the release workflow checks against the tag).
val appVersion: String = Regex("""versionName = "([^"]+)"""")
    .find(rootProject.file("app/build.gradle.kts").readText())!!.groupValues[1]

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":shared"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    implementation("org.jmdns:jmdns:3.6.5")
    // JmDNS logs through SLF4J; this discards the log instead of printing a warning about it
    runtimeOnly("org.slf4j:slf4j-nop:2.0.17")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.compose.ui:ui-test-junit4:1.10.3")
}

// The version, readable at runtime for the About box
val versionResource = tasks.register("versionResource") {
    val out = layout.buildDirectory.dir("generated/version")
    inputs.property("version", appVersion)
    outputs.dir(out)
    doLast { out.get().file("bughex-version.txt").asFile.apply { parentFile.mkdirs(); writeText(appVersion) } }
}
sourceSets.main { resources.srcDir(versionResource) }

tasks.test {
    useJUnit()
    systemProperty("bughex.screenshots", layout.buildDirectory.dir("screenshots").get().asFile.path)
    maxHeapSize = "2g"
    // No screen needed (screenshots are drawn off-screen). Without this, a DISPLAY that refuses the
    // connection (e.g. building the Arch package from a Wayland session) fails every Swing test.
    systemProperty("java.awt.headless", "true")
}

compose.desktop {
    application {
        mainClass = "io.github.sergiodavies.bughex.desktop.MainKt"
        jvmArgs += listOf("-Xss8m") // the AI searches deeply recursive positions

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Rpm)
            packageName = "BugHex"
            packageVersion = appVersion
            description = "Hexagonal bug strategy game for two, a port of Mzinga"
            vendor = "Sergio Davies"
            copyright = "Copyright (c) 2026 Sergio Davies. GPL-3.0-or-later."
            licenseFile.set(rootProject.file("LICENSE"))
            // Only the JDK modules the app uses, to keep the bundled runtime small
            modules("java.instrument", "jdk.unsupported") // as :desktop:suggestRuntimeModules reports

            linux {
                packageName = "bughex"
                iconFile.set(project.file("icons/bughex.png"))
                menuGroup = "Game"
                appCategory = "Game"
                shortcut = true
                debMaintainer = "sergio.davies@gmail.com"
                rpmLicenseType = "GPL-3.0-or-later"
            }
            windows {
                iconFile.set(project.file("icons/bughex.ico"))
                menu = true
                menuGroup = "BugHex"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                // Keep this constant: Windows uses it to recognise upgrades of the same app
                upgradeUuid = "6c1f0a52-3b7e-4d51-9a43-2a7c1e9b5d08"
            }
        }

        buildTypes.release.proguard {
            isEnabled.set(false) // a GPL app has nothing to hide, and ProGuard can break reflection in JmDNS
        }
    }
}

// Portable archives of the app with its own Java runtime, for people who'd rather not install:
// a .zip on Windows, a .tar.gz on Linux. Built from the same app image as the installers.
val osName = System.getProperty("os.name").lowercase()
val archName = when (val a = System.getProperty("os.arch").lowercase()) {
    "amd64", "x86_64" -> "x64"
    "aarch64", "arm64" -> "arm64"
    else -> a
}
val appImage = layout.buildDirectory.dir("compose/binaries/main/app")
val archiveOut = layout.buildDirectory.dir("compose/binaries/main/archive")

tasks.register<Zip>("packagePortableZip") {
    group = "compose desktop"
    description = "Zips the app image (for Windows)."
    dependsOn("createDistributable")
    from(appImage)
    archiveFileName.set("BugHex-$appVersion-windows-$archName.zip")
    destinationDirectory.set(archiveOut)
}

tasks.register<Tar>("packagePortableTarGz") {
    group = "compose desktop"
    description = "Archives the app image as .tar.gz (for Linux)."
    dependsOn("createDistributable")
    from(appImage)
    compression = Compression.GZIP
    archiveFileName.set("BugHex-$appVersion-linux-$archName.tar.gz")
    destinationDirectory.set(archiveOut)
}

/** Everything that can be built on the current system: installers and the portable archive. */
tasks.register("packageForThisOs") {
    group = "compose desktop"
    if (osName.contains("win")) dependsOn("packageMsi", "packagePortableZip")
    else dependsOn("packageDeb", "packageRpm", "packagePortableTarGz")
}
