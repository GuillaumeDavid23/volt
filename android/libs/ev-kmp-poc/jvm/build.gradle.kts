// The unchanged sources of libs/ev on the JVM, only to print the reference of the Android/iOS comparison.
plugins {
    kotlin("jvm")
    application
}

sourceSets.main {
    kotlin.srcDirs("../../ev/src/main/java", "../trace", "src")
}

application {
    mainClass = "fr.hexoria.volt.ev.MainKt"
}
