package fr.hexoria.volt.ev.radar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedAssistTest {
    // --- country rules ------------------------------------------------------------------------------

    @Test
    fun onlyFranceHasDangerZonesEverythingElseIsOff() {
        for (id in listOf(
            "France_Picardy_Somme",
            "France_Nord-Pas-de-Calais_Pas-de-Calais",
            "France_Corsica",
            "Martinique",
        )) {
            assertEquals(id, CameraRule.DANGER_ZONE_ONLY, SpeedCameraRules.ruleFor(id))
        }
        for (id in listOf(
            "Germany_Saarland",
            "Switzerland_Central",
            "Belgium_West Flanders",
            "UK_England_Kent",
            "Monaco",
        )) {
            assertEquals(id, CameraRule.FORBIDDEN, SpeedCameraRules.ruleFor(id))
        }
    }

    // --- zones --------------------------------------------------------------------------------------

    private fun cam(d: Double, lat: Double = 50.1, motorway: Boolean = false, limit: Int? = 80) =
        RouteCamera(d, lat, 1.83, motorway, limit)

    @Test
    fun lengthDependsOnTheRoad() {
        assertEquals(500.0, DangerZonePlanner.lengthFor(cam(0.0, limit = 50)), 0.0)
        assertEquals(2_000.0, DangerZonePlanner.lengthFor(cam(0.0, limit = 80)), 0.0)
        assertEquals(2_000.0, DangerZonePlanner.lengthFor(cam(0.0, limit = null)), 0.0)
        assertEquals(4_000.0, DangerZonePlanner.lengthFor(cam(0.0, motorway = true, limit = 130)), 0.0)
    }

    @Test
    fun cameraIsInsideItsZoneButNotAtAFixedPlace() {
        val fractions = (0 until 200).map { DangerZonePlanner.offsetFraction(cam(0.0, lat = 49.0 + it * 0.01)) }
        assertTrue(fractions.all { it >= 0.25 && it < 0.75 })
        assertTrue("spread", fractions.max() - fractions.min() > 0.4)
        val c = cam(10_000.0)
        val zone = DangerZonePlanner.plan(listOf(c)).single()
        assertTrue(zone.contains(c.distanceM))
        assertTrue(zone.endM - c.distanceM >= 0.25 * 2_000.0 - 1e-9)
        assertTrue(c.distanceM - zone.startM >= 0.25 * 2_000.0 - 1e-9)
    }

    @Test
    fun sameCameraAlwaysGivesTheSameOffset() {
        assertEquals(DangerZonePlanner.offsetFraction(cam(1.0)), DangerZonePlanner.offsetFraction(cam(99.0)), 0.0)
        assertNotEquals(
            DangerZonePlanner.offsetFraction(cam(0.0, lat = 50.1)),
            DangerZonePlanner.offsetFraction(cam(0.0, lat = 50.2)),
            0.0,
        )
    }

    @Test
    fun closeCamerasMergeIntoOneZone() {
        val zones = DangerZonePlanner.plan(listOf(cam(10_000.0, lat = 50.1), cam(11_000.0, lat = 50.2), cam(40_000.0)))
        assertEquals(2, zones.size)
        assertTrue(zones[0].contains(10_000.0) && zones[0].contains(11_000.0))
        assertTrue(zones[1].contains(40_000.0))
    }

    @Test
    fun zoneNeverStartsBeforeTheRoute() {
        assertEquals(0.0, DangerZonePlanner.plan(listOf(cam(100.0))).single().startM, 0.0)
    }

    // --- engine -------------------------------------------------------------------------------------

    private val zone = DangerZone(1_000.0, 3_000.0)
    private val prefs = SpeedAssistPrefs()

    @Test
    fun zoneAnnouncedOnceOnEntry() {
        val e = SpeedAssistEngine()
        val before = e.update(900.0, 70.0, 80, listOf(zone), CameraRule.DANGER_ZONE_ONLY, prefs, 0)
        assertNull(before.zone)
        val entry = e.update(1_100.0, 70.0, 80, listOf(zone), CameraRule.DANGER_ZONE_ONLY, prefs, 1_000)
        assertEquals(zone, entry.zone)
        assertEquals(1_900.0, entry.zoneRemainingM!!, 1e-9)
        assertEquals(SpeedAssistCueKind.DANGER_ZONE, entry.cues.single().kind)
        assertEquals(2_000.0, entry.cues.single().zoneLengthM!!, 0.0)
        val inside = e.update(2_000.0, 70.0, 80, listOf(zone), CameraRule.DANGER_ZONE_ONLY, prefs, 2_000)
        assertTrue(inside.cues.isEmpty())
        assertNull(e.update(3_100.0, 70.0, 80, listOf(zone), CameraRule.DANGER_ZONE_ONLY, prefs, 3_000).zone)
    }

    @Test
    fun forbiddenCountryOrSwitchOffShowsNothing() {
        val e = SpeedAssistEngine()
        val off = e.update(1_500.0, 70.0, 80, listOf(zone), CameraRule.FORBIDDEN, prefs, 0)
        assertNull(off.zone)
        assertTrue(off.cues.isEmpty())
        val disabled = e.update(
            1_500.0,
            70.0,
            80,
            listOf(zone),
            CameraRule.DANGER_ZONE_ONLY,
            prefs.copy(dangerZones = false),
            0,
        )
        assertNull(disabled.zone)
        val silent = SpeedAssistEngine().update(
            1_500.0,
            70.0,
            80,
            listOf(zone),
            CameraRule.DANGER_ZONE_ONLY,
            prefs.copy(dangerZoneVoice = false),
            0,
        )
        assertEquals(zone, silent.zone)
        assertTrue(silent.cues.isEmpty())
    }

    @Test
    fun overspeedMustBeSustainedAndIsSpokenOncePerEpisode() {
        val e = SpeedAssistEngine()
        val p = prefs.copy(overspeedVoice = true)
        fun at(t: Long, speed: Double, limit: Int = 80) =
            e.update(0.0, speed, limit, emptyList(), CameraRule.FORBIDDEN, p, t)

        assertFalse("within tolerance", at(0, 82.0).overspeed)
        assertFalse("not yet sustained", at(1_000, 90.0).overspeed)
        val warned = at(4_100, 90.0)
        assertTrue(warned.overspeed)
        assertEquals("overspeed.80", warned.cues.single().id)
        assertTrue(at(6_000, 92.0).cues.isEmpty())
        assertEquals("new limit", "overspeed.50", at(7_000, 92.0, 50).cues.single().id)
        assertFalse(at(8_000, 45.0, 50).overspeed)
        assertTrue(at(9_000, 60.0, 50).cues.isEmpty())
        assertEquals("new episode", 1, at(12_100, 60.0, 50).cues.size)
    }

    @Test
    fun overspeedIsSilentByDefaultAndNeedsALimit() {
        val e = SpeedAssistEngine()
        e.update(0.0, 120.0, 80, emptyList(), CameraRule.FORBIDDEN, prefs, 0)
        val s = e.update(0.0, 120.0, 80, emptyList(), CameraRule.FORBIDDEN, prefs, 5_000)
        assertTrue(s.overspeed)
        assertTrue(s.cues.isEmpty())
        assertFalse(SpeedAssistEngine().update(0.0, 120.0, null, emptyList(), CameraRule.FORBIDDEN, prefs, 0).overspeed)
    }

    // --- board shared with Android Auto -------------------------------------------------------------

    @Test
    fun boardCountsEntriesAndForgetsOldStates() {
        SpeedAssistBoard.clear()
        val before = SpeedAssistBoard.zoneEntries
        val inZone = SpeedAssistState(zone, 500.0, false, emptyList())
        SpeedAssistBoard.publish(inZone, 1_000)
        SpeedAssistBoard.publish(inZone, 2_000)
        assertEquals(before + 1, SpeedAssistBoard.zoneEntries)
        assertEquals(inZone, SpeedAssistBoard.current(3_000))
        assertEquals(SpeedAssistState.NONE, SpeedAssistBoard.current(2_000 + SpeedAssistBoard.MAX_AGE_MS + 1))
        SpeedAssistBoard.publish(SpeedAssistState.NONE, 4_000)
        SpeedAssistBoard.publish(inZone, 5_000)
        assertEquals(before + 2, SpeedAssistBoard.zoneEntries)
        SpeedAssistBoard.clear()
    }
}
