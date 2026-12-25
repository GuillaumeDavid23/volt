package fr.hexoria.volt.ev.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NearbyMapsTest {
    private val crecy = GeoPoint(50.2517, 1.8817)

    // Simplified regions: sea west of 1.55° E, Somme south of 50.37° N, Pas-de-Calais up to 50.9° N, then Nord.
    private fun fakeRegion(p: GeoPoint): String = when {
        p.lon < 1.55 -> ""
        p.lat < 50.37 -> "France_Picardy_Somme"
        p.lat < 50.9 -> "France_Nord-Pas-de-Calais_Pas-de-Calais"
        else -> "France_Nord-Pas-de-Calais_Nord"
    }

    private fun regionsWithin(radius: NearbyRadius): List<RegionDistance> {
        val points = NearbyRegions.samplePoints(crecy, radius.km.toDouble())
        return NearbyRegions.rank(crecy, points, points.map(::fakeRegion))
    }

    @Test
    fun radiusDefaultsTo25AndFallsBackOnUnknownValues() {
        assertEquals(NearbyRadius.KM_25, NearbyRadius.DEFAULT)
        assertEquals(NearbyRadius.KM_50, NearbyRadius.ofKm(50))
        assertEquals(NearbyRadius.KM_25, NearbyRadius.ofKm(7))
    }

    @Test
    fun at25KmFromCrecyOffersSommeThenPasDeCalaisOnly() {
        val r = regionsWithin(NearbyRadius.KM_25)
        assertEquals(listOf("France_Picardy_Somme", "France_Nord-Pas-de-Calais_Pas-de-Calais"), r.map { it.id })
        assertEquals(0.0, r[0].distanceKm, 0.0)
        // The border is 0.118° of latitude north, about 13 km; the 1 km grid finds it within a step.
        assertEquals(13.1, r[1].distanceKm, 1.0)
    }

    @Test
    fun at100KmTheNextRegionAppearsAndSeaIsIgnored() {
        val r = regionsWithin(NearbyRadius.KM_100)
        assertEquals(3, r.size)
        assertEquals("France_Nord-Pas-de-Calais_Nord", r[2].id)
        assertTrue(r.none { it.id.isEmpty() })
    }

    /** Emulator, 25/12: the same region was 32 km away, then 36 km after a tap on another radius. */
    @Test
    fun aRegionIsAtTheSameDistanceWhateverTheRadius() {
        for (step in 0..40) {
            val border = crecy.lat + step * 0.0103
            val distances = NearbyRadius.entries.mapNotNull { radius ->
                val points = NearbyRegions.samplePoints(crecy, radius.km.toDouble())
                val ids = points.map { if (it.lat > border && it.lon > crecy.lon) "North" else "Here" }
                NearbyRegions.rank(crecy, points, ids).firstOrNull { it.id == "North" }?.distanceKm
            }
            assertEquals("border at $border: $distances", 1, distances.distinct().size)
        }
    }

    @Test
    fun everySampleStaysInsideTheCircle() {
        for (radius in NearbyRadius.entries) {
            val points = NearbyRegions.samplePoints(crecy, radius.km.toDouble())
            assertTrue("${radius.km}: ${points.size}", points.size in 1900..5500)
            val far = points.maxOf { fr.hexoria.volt.ev.Geo.distanceKm(crecy.lat, crecy.lon, it.lat, it.lon) }
            assertTrue("${radius.km}: $far", far <= radius.km * 1.01)
        }
    }

    private fun candidate(id: String, d: Double, s: RegionState, mb: Long) =
        RegionCandidate(id, id, d, s, mb * 1_000_000)

    private val around = listOf(
        candidate("Somme", 0.0, RegionState.INSTALLED, 0),
        candidate("PasDeCalais", 13.1, RegionState.ABSENT, 83),
        candidate("Nord", 60.0, RegionState.OUTDATED, 53),
        candidate("Oise", 40.0, RegionState.IN_QUEUE, 0),
    )

    @Test
    fun offersOnlyMissingOrOutdatedRegionsNearestFirst() {
        val offered = MapBatchPlanner.offer(around)
        assertEquals(listOf("PasDeCalais", "Nord"), offered.map { it.id })
        assertEquals(setOf("PasDeCalais", "Nord"), MapBatchPlanner.defaultSelection(offered))
    }

    @Test
    fun planTotalsSelectionAndFlagsMobileData() {
        val plan = MapBatchPlanner.plan(around, setOf("PasDeCalais"), 5_000_000_000, NetworkKind.MOBILE)
        assertTrue(plan.canDownload)
        assertEquals(83_000_000L, plan.totalBytes)
        assertEquals(4_917_000_000L, plan.freeBytesAfter)
        assertTrue(plan.usesMobileData)
        assertFalse(MapBatchPlanner.plan(around, setOf("PasDeCalais"), 5_000_000_000, NetworkKind.WIFI).usesMobileData)
    }

    @Test
    fun installedOrQueuedRegionsCannotBeSelected() {
        val plan = MapBatchPlanner.plan(around, setOf("Somme", "Oise"), 5_000_000_000, NetworkKind.WIFI)
        assertEquals(MapBatchPlan.Blocker.NOTHING_SELECTED, plan.blocker)
    }

    @Test
    fun blocksWhenSpaceWouldDropUnderTheMargin() {
        val plan = MapBatchPlanner.plan(around, setOf("PasDeCalais", "Nord"), 600_000_000, NetworkKind.WIFI)
        assertEquals(MapBatchPlan.Blocker.NOT_ENOUGH_SPACE, plan.blocker)
        assertEquals(464_000_000L, plan.freeBytesAfter)
    }

    @Test
    fun blocksOfflineButOnlyFlagsOversizedBatches() {
        assertEquals(
            MapBatchPlan.Blocker.OFFLINE,
            MapBatchPlanner.plan(around, setOf("Nord"), 5_000_000_000, NetworkKind.OFFLINE).blocker,
        )
        val many = (1..11).map { candidate("R$it", it.toDouble(), RegionState.ABSENT, 10) }
        val tooMany = MapBatchPlanner.plan(many, many.map { it.id }.toSet(), 9_000_000_000, NetworkKind.WIFI)
        assertTrue(tooMany.canDownload)
        assertEquals(setOf(MapBatchPlan.OverLimit.REGIONS), tooMany.overLimits)
        val big = (1..3).map { candidate("B$it", it.toDouble(), RegionState.ABSENT, 400) }
        val tooBig = MapBatchPlanner.plan(big, big.map { it.id }.toSet(), 9_000_000_000, NetworkKind.WIFI)
        assertTrue(tooBig.canDownload)
        assertEquals(setOf(MapBatchPlan.OverLimit.SIZE), tooBig.overLimits)
        val ok = MapBatchPlanner.plan(big, setOf("B1", "B2"), 9_000_000_000, NetworkKind.WIFI)
        assertNull(ok.blocker)
        assertTrue(ok.overLimits.isEmpty())
    }

    @Test
    fun storageMarginStillWinsOverAnOversizedBatch() {
        val big = (1..3).map { candidate("B$it", it.toDouble(), RegionState.ABSENT, 400) }
        val plan = MapBatchPlanner.plan(big, big.map { it.id }.toSet(), 1_500_000_000, NetworkKind.WIFI)
        assertEquals(MapBatchPlan.Blocker.NOT_ENOUGH_SPACE, plan.blocker)
        assertFalse(plan.canDownload)
    }
}
