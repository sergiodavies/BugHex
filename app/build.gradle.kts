import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.sergiodavies.bughex"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.sergiodavies.bughex"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.5.0"
    }

    // Release signing: from keystore.properties (local builds) or environment variables (CI).
    // Neither the key nor its passwords are ever committed. Without them, release builds fall back
    // to the debug key, which is fine for testing but not for publishing.
    val keystoreProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun signingValue(prop: String, env: String): String? = keystoreProps.getProperty(prop) ?: System.getenv(env)
    val releaseStoreFile = signingValue("storeFile", "BUGHEX_KEYSTORE_FILE")

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = signingValue("storePassword", "BUGHEX_KEYSTORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "BUGHEX_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "BUGHEX_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/*.kotlin_module")
        }
        jniLibs {
            // From androidx.graphics (used by Compose), and already stripped upstream. Without the
            // NDK the build can't strip it again and says so on every build; keep it as it is.
            keepDebugSymbols += "**/libandroidx.graphics.path.so"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "3g"
                // Robolectric runs offline with the Android framework jar that Gradle downloads
                // (see robolectricRuntime below), instead of fetching it itself during the tests,
                // which Gradle can neither cache nor retry.
                it.dependsOn(copyRobolectricJars)
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", robolectricJarsDir.get().asFile.absolutePath)
            }
        }
    }

    dependenciesInfo {
        // F-Droid does not want the encrypted dependency metadata blob
        includeInApk = false
        includeInBundle = false
    }
}

// The Android framework jar Robolectric runs the tests on: Android 15 (sdk 35, as in the tests'
// @Config) for Robolectric 4.16.1. Update it together with the Robolectric version; the matching
// name is in Robolectric's release notes, or in ~/.m2 after one online run.
val robolectricRuntime: Configuration by configurations.creating
val robolectricJarsDir = layout.buildDirectory.dir("robolectric-jars")
val copyRobolectricJars = tasks.register<Sync>("copyRobolectricJars") {
    from(robolectricRuntime)
    into(robolectricJarsDir)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":engine"))
    implementation(project(":shared"))

    implementation(platform("androidx.compose:compose-bom:2025.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // UI tests on the JVM (Robolectric with native graphics, so screens can be rendered to images)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    robolectricRuntime("org.robolectric:android-all-instrumented:15-robolectric-13954326-i7")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
