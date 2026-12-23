package fr.hexoria.volt.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Privacy audit P5 and P6: the private test telemetry stays in Alpha (debug) builds only, and no
 * build claims an Organic Maps web domain. The packaged APK is checked too (checkXxxPublicApkManifest).
 */
class PublicBuildSeparationTest {
    private val app = File(".").absoluteFile.let { if (File(it, "src/main").isDirectory) it else File(it, "app") }

    private fun text(path: String) = File(app, path).readText()

    @Test
    fun testScreensAreDeclaredInDebugOnly() {
        for (screens in listOf("fr.hexoria.volt.app.telemetry.", "fr.hexoria.volt.app.testers.")) {
            assertFalse(text("src/main/AndroidManifest.xml").contains(screens))
            for (type in listOf("release", "beta", "profileable")) {
                val manifest = File(app, "src/$type/AndroidManifest.xml")
                assertFalse(type, manifest.exists() && manifest.readText().contains(screens))
            }
        }
        val debug = text("src/debug/AndroidManifest.xml")
        assertTrue(debug.contains("fr.hexoria.volt.app.telemetry.VoltTelemetryActivity"))
        assertTrue(debug.contains("fr.hexoria.volt.app.testers.VoltTesterActivity"))
    }

    /** The build types that set [flag] to true; every other one keeps the default, false. */
    private fun allowing(flag: String): List<String> {
        val lines = text("build.gradle").lines()
        assertTrue(lines.any { "'$flag', 'false'" in it })
        return lines.indices.filter { "'$flag', 'true'" in lines[it] }.map { at ->
            (at downTo 0).map { lines[it] }.first { Regex("^ {4}[a-z]+ *\\{").containsMatchIn(it) }
                .trim().removeSuffix("{").trim()
        }
    }

    @Test
    fun eachTestFeatureStaysInItsBuildTypes() {
        assertEquals(listOf("debug", "playtest"), allowing("VOLT_TELEMETRY_ALLOWED"))
        assertEquals(listOf("debug", "playtest"), allowing("VOLT_TESTERS_ALLOWED"))
        assertEquals(listOf("debug"), allowing("VOLT_DEV_TOOLS"))
        // Google Play forbids an app that updates itself.
        assertEquals(listOf("debug"), allowing("VOLT_UPDATES_ALLOWED"))
    }

    @Test
    fun playTestHasTheTesterProgrammeAndNoUpdater() {
        val manifest = text("src/playtest/AndroidManifest.xml")
        assertTrue(manifest.contains("fr.hexoria.volt.app.testers.VoltTesterActivity"))
        assertTrue(manifest.contains("fr.hexoria.volt.app.testers.VoltReportActivity"))
        assertTrue(manifest.contains("fr.hexoria.volt.app.testers.VoltProfileActivity"))
        for (kept in listOf("app.update.", "app.telemetry.", "REQUEST_INSTALL_PACKAGES")) {
            assertFalse(kept, manifest.contains(kept))
        }
    }

    @Test
    fun noOrganicMapsDomainIsClaimed() {
        for (type in listOf("main", "debug", "playtest", "release", "beta", "profileable", "google")) {
            val manifest = File(app, "src/$type/AndroidManifest.xml")
            if (!manifest.exists()) continue
            val xml = manifest.readText()
            assertFalse(type, Regex("android:host=\"(omaps\\.app|ge0\\.me)\"").containsMatchIn(xml))
        }
    }

    @Test
    fun onlyVoltNavLinksAreVerified() {
        val xml = text("src/main/AndroidManifest.xml")
        assertEquals(1, Regex("autoVerify").findAll(xml).count())
        val filter = xml.substringAfter("android:autoVerify=\"true\">").substringBefore("</intent-filter>")
        assertTrue(filter.contains("android:host=\"volt.hexoria.fr\""))
        assertTrue(filter.contains("android:pathPrefix=\"/l/\""))
        assertFalse(filter.contains("android:scheme=\"http\""))
    }

    @Test
    fun standardGeoLinksStillOpenVoltNav() {
        val xml = text("src/main/AndroidManifest.xml")
        assertTrue(xml.contains("android:scheme=\"geo\""))
        assertTrue(xml.contains("android:host=\"www.openstreetmap.org\""))
    }
}
