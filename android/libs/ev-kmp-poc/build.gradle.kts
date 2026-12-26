import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

// Compiles the sources and the tests of libs/ev for iOS, in place and unchanged (docs/volt/KMP.md).
// Android keeps building libs/ev as before; this build is never part of the Android app.
// Kotlin 2.4: the last one with a compiler for Intel Macs, the only free CI machines we get for the iPhone app.
plugins {
    kotlin("multiplatform") version "2.4.20"
    kotlin("jvm") version "2.4.20" apply false
}

// Files that need more of the JDK than src/commonMain/kotlin/jvm provides (files, gzip, XML, signatures, time
// zones), with the files that depend on them. Shorten this list, never add a rule of the model to it.
val jvmOnly = file("jvm-only.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
val jvmOnlyTests = file("jvm-only-tests.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

kotlin {
    // The framework of the app is made by :phone, with these sources in it. x64: simulator of the Intel CI machines.
    iosArm64()
    iosSimulatorArm64()
    iosX64()
    // Same native compiler and shims as iOS: lets a Linux machine run the tests before a Mac does.
    linuxX64()

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        // The shims stand in for names that the JVM imports by default (System, Math, String.format).
        freeCompilerArgs.addAll("-Xallow-kotlin-package", "-Xexpect-actual-classes", "-Xshort-module-name=Ev")
        optIn.add("kotlin.experimental.ExperimentalNativeApi") // assert() in the shared tests
    }

    sourceSets {
        commonMain {
            kotlin.srcDir("../ev/src/main/java")
            kotlin.exclude(jvmOnly)
        }
        commonTest {
            kotlin.srcDirs("../ev/src/test/java", "trace")
            kotlin.exclude(jvmOnlyTests)
            dependencies { implementation(kotlin("test")) }
        }
    }
}

// The tests read the files of libs/ev and the assets of the app; the simulator only passes on SIMCTL_CHILD_ names.
tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    val dir = file("../ev").absolutePath
    environment("VOLT_TEST_DIR", dir)
    environment("SIMCTL_CHILD_VOLT_TEST_DIR", dir)
}
