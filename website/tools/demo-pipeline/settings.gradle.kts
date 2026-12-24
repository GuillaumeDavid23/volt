// Standalone build of the website demo pipeline: compiles VoltNav's android/libs/ev sources, unchanged, for the JVM,
// from an engine checkout given with -PengineDir (default /home/user/engine), plus the small driver in src/.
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

rootProject.name = "volt-demo-pipeline"
