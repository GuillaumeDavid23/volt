plugins {
    kotlin("jvm") version "2.5.0"
    application
}

val ev = file("../../../android/libs/ev/src/main/java")

// The very sources of the app: what the simulator draws is what the phone draws.
kotlin {
    sourceSets["main"].kotlin {
        srcDir(ev)
        include("**/sim/**", "**/ev/nav/junction/**", "**/ev/voice/natural/MiniJson.kt")
    }
}

application {
    mainClass.set("fr.hexoria.volt.sim.JunctionSimKt")
}

tasks.named<JavaExec>("run") {
    workingDir = rootDir
    systemProperty("java.awt.headless", "true")
}

layout.buildDirectory.set(file((findProperty("buildOut") as String?) ?: "/tmp/volt-junction-sim"))
