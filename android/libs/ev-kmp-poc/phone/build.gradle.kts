import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType

// What the iPhone app and CarPlay call, over the sources of libs/ev compiled by the parent build. Apart from them so
// that the framework only shows these few classes to Swift, and keeps only the code they use.
plugins {
    kotlin("multiplatform")
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach {
        it.binaries.framework(listOf(NativeBuildType.RELEASE)) {
            baseName = "VoltEvCore"
            binaryOption("bundleId", "fr.hexoria.volt.evcore")
        }
    }
    linuxX64()

    sourceSets {
        commonMain { dependencies { implementation(project(":")) } }
        commonTest { dependencies { implementation(kotlin("test")) } }
    }
}
