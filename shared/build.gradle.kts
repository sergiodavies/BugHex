import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Game logic, networking and Compose screens shared by the Android app (:app) and the desktop app (:desktop).
// Both targets run on the JVM, so the shared code may use the JDK (sockets, threads).
plugins {
    kotlin("multiplatform")
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

// Compose Multiplatform libraries; on Android they resolve to the matching androidx.compose ones.
val cmp = "1.10.3"
val cmpMaterial3 = "1.9.0"
val cmpIcons = "1.7.3"
val coroutines = "1.10.2"

kotlin {
    androidTarget {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":engine"))
            api("org.jetbrains.compose.runtime:runtime:$cmp")
            api("org.jetbrains.compose.foundation:foundation:$cmp")
            api("org.jetbrains.compose.ui:ui:$cmp")
            api("org.jetbrains.compose.material3:material3:$cmpMaterial3")
            implementation("org.jetbrains.compose.material:material-icons-core:$cmpIcons")
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutines")
        }
        androidMain.dependencies {
            implementation("androidx.activity:activity-compose:1.12.1")
        }
    }
}

android {
    namespace = "io.github.sergiodavies.bughex.shared"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
