// Standalone build on purpose: not included in android/settings.gradle, so it never touches the app build or its CI.
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

rootProject.name = "ev-kmp-poc"
include(":jvm")
include(":phone")
