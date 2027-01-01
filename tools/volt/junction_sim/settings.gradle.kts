// Standalone on purpose: not part of android/settings.gradle, so it never touches the app build or its CI.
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

rootProject.name = "volt-junction-sim"
