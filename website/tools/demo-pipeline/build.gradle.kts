plugins {
    kotlin("jvm") version "2.5.0"
    application
}

val engineDir = (findProperty("engineDir") as String?) ?: "/home/user/engine"

kotlin {
    sourceSets["main"].kotlin.srcDir("$engineDir/android/libs/ev/src/main/java")
}

application {
    mainClass.set("fr.hexoria.volt.demo.DemoPipelineKt")
}

tasks.named<JavaExec>("run") {
    workingDir = projectDir
    maxHeapSize = "4g"
}

// Build outputs outside the website tree by default (-PbuildOut=... to change).
layout.buildDirectory.set(file((findProperty("buildOut") as String?) ?: "/tmp/volt-demo-pipeline-build"))
