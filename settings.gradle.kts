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
    }
}

rootProject.name = "bughex"

include(":engine") // Kotlin port of Mzinga's rules engine and AI (pure Kotlin, no Android code)
include(":cli") // UHP command-line engine, used to compare the port against Mzinga
include(":app") // Android app
