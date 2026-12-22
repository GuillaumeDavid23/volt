import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

// Compiles the sources and the tests of libs/ev for iOS, in place and unchanged (docs/volt/KMP.md).
// Android keeps building libs/ev as before; this build is never part of the app.
plugins {
    kotlin("multiplatform") version "2.5.0"
    kotlin("jvm") version "2.5.0" apply false
}

// Files that need more of the JDK than src/commonMain/kotlin/jvm provides (files, gzip, XML, signatures, time
// zones), with the files that depend on them. Shorten this list, never add a rule of the model to it.
val jvmOnly = file("jvm-only.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
val jvmOnlyTests = file("jvm-only-tests.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

// Native tests have no class path: the resources they read are compiled in.
val embedTestResources = tasks.register("embedTestResources") {
    val root = file("../ev/src/test/resources")
    val inputs = fileTree(root) { include("energy/**", "energy-replay/**") }
    val output = layout.buildDirectory.dir("generated/testResources")
    this.inputs.files(inputs)
    outputs.dir(output)
    doLast {
        val entries = inputs.files.sorted().joinToString("") { f ->
            val lines = f.readText().chunked(4000) { it.toString().map { c -> "\\u%04x".format(c.code) }.joinToString("") }
            "    \"${f.relativeTo(root).invariantSeparatorsPath}\" to\n        \"${lines.joinToString("\" +\n            \"")}\",\n"
        }
        output.get().file("TestResources.kt").asFile.writeText("package testresources\n\nval testResources: Map<String, String> = mapOf(\n$entries)\n")
    }
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "VoltEvCore"
            isStatic = true
        }
    }
    // Same native compiler and shims as iOS: lets a Linux machine run the tests before a Mac does.
    linuxX64()

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        // The shims stand in for names that the JVM imports by default (System, Math, String.format).
        freeCompilerArgs.addAll("-Xallow-kotlin-package", "-Xexpect-actual-classes")
        optIn.add("kotlin.experimental.ExperimentalNativeApi") // assert() in the shared tests
    }

    sourceSets {
        commonMain {
            kotlin.srcDir("../ev/src/main/java")
            kotlin.exclude(jvmOnly)
        }
        commonTest {
            kotlin.srcDirs("../ev/src/test/java", "trace", embedTestResources)
            kotlin.exclude(jvmOnlyTests)
            dependencies { implementation(kotlin("test")) }
        }
    }
}
