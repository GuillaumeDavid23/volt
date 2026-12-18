// Proof of concept (docs/volt/reviews/KMP_POC.md): compiles existing libs/ev algorithms, unchanged and without
// copies, for the JVM (Android) and for iOS with Kotlin Multiplatform. Not used by the app.
plugins {
    kotlin("multiplatform") version "2.5.0"
}

// The files below are read from libs/ev directly: this proves they are shareable as they are.
val sharedFiles = listOf(
    "fr/hexoria/volt/ev/ChargingCurve.kt",
    "fr/hexoria/volt/ev/EnergyConsumptionEstimator.kt",
    "fr/hexoria/volt/ev/VehicleProfile.kt",
)

kotlin {
    // Same bytecode level as the Android modules (Java 17); runs on whatever JDK Gradle uses.
    jvm {
        compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
    // iOS: the klibs compile on Linux; linking the framework and running the iOS tests need macOS + Xcode.
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "VoltEvCore"
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir("../ev/src/main/java")
            kotlin.include(sharedFiles)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
