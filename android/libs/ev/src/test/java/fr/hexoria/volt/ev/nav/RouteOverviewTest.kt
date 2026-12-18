package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.nav.RouteOverview.Bounds
import fr.hexoria.volt.ev.nav.RouteOverview.Box
import fr.hexoria.volt.ev.nav.RouteOverview.Insets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteOverviewTest {
    /** Paris → Lille-ish, 4 points: [lat, lon, distM, timeS, altM]. */
    private val profile = doubleArrayOf(
        48.85, 2.35, 0.0, 0.0, 35.0,
        49.40, 2.80, 70_000.0, 2_700.0, 60.0,
        50.00, 2.90, 140_000.0, 5_400.0, 80.0,
        50.63, 3.06, 220_000.0, 8_400.0, 20.0,
    )

    @Test
    fun wholeRouteBeforeDeparture() {
        assertEquals(Bounds(48.85, 2.35, 50.63, 3.06), RouteOverview.remaining(profile, 0.0))
    }

    @Test
    fun passedPointsLeaveTheBoxButTheCurrentSegmentStays() {
        // 100 km driven: on the segment from point 1 to point 2, point 1 stays in.
        val box = RouteOverview.remaining(profile, 100_000.0, doubleArrayOf(49.7, 2.85))!!
        assertEquals(49.40, box.minLat, 1e-9)
        assertEquals(2.80, box.minLon, 1e-9)
        assertEquals(50.63, box.maxLat, 1e-9)
        assertEquals(3.06, box.maxLon, 1e-9)
    }

    @Test
    fun carOffTheRouteIsInTheBox() {
        val box = RouteOverview.remaining(profile, 0.0, doubleArrayOf(48.70, 2.20))!!
        assertEquals(48.70, box.minLat, 1e-9)
        assertEquals(2.20, box.minLon, 1e-9)
    }

    @Test
    fun nothingWithoutRouteOrAtItsEnd() {
        assertNull(RouteOverview.remaining(null, 0.0))
        assertNull(RouteOverview.remaining(doubleArrayOf(1.0, 2.0, 0.0, 0.0, 0.0), 0.0))
        assertNull(RouteOverview.remaining(profile, 220_000.0))
    }

    @Test
    fun portraitBannerAndPanelTakeTopAndBottom() {
        val insets = RouteOverview.insets(
            1080,
            2400,
            listOf(Box(0, 0, 1080, 480), Box(0, 1920, 1080, 2400)),
        )
        assertEquals(0.2, insets.top, 1e-9)
        assertEquals(0.2, insets.bottom, 1e-9)
        assertEquals(0.0, insets.left, 1e-9)
        assertEquals(0.0, insets.right, 1e-9)
    }

    @Test
    fun landscapeSidePanelTakesItsSide() {
        val insets = RouteOverview.insets(2400, 1080, listOf(Box(0, 0, 840, 1080)))
        assertEquals(0.35, insets.left, 1e-9)
        assertEquals(0.0, insets.top, 1e-9)
    }

    @Test
    fun hugeViewsAreCappedAndEmptyOnesIgnored() {
        val insets = RouteOverview.insets(1000, 1000, listOf(Box(0, 100, 1000, 1000), Box(5, 5, 5, 5)))
        assertEquals(0.45, insets.bottom, 1e-9)
        assertEquals(Insets.NONE, RouteOverview.insets(0, 0, emptyList()))
    }

    @Test
    fun framedBoxContainsTheRouteWithRoomForThePanel() {
        val route = Bounds(48.85, 2.35, 50.63, 3.06)
        val framed = RouteOverview.framed(route, Insets(0.2, 0.3, 0.0, 0.0))
        assertTrue(framed.minLat < route.minLat && framed.maxLat > route.maxLat)
        assertTrue(framed.minLon < route.minLon && framed.maxLon > route.maxLon)
        // More room is left below (panel 30 %) than above (banner 20 %).
        assertTrue(route.minLat - framed.minLat > framed.maxLat - route.maxLat)
    }

    @Test
    fun tinyBoxNearTheArrivalStaysReadable() {
        val framed = RouteOverview.framed(Bounds(50.0, 3.0, 50.0, 3.0), Insets.NONE)
        // At least 1.5 km of latitude (about 0.0135°).
        assertTrue(framed.maxLat - framed.minLat > 0.0134)
        assertTrue(framed.maxLon - framed.minLon > 0.0134)
    }
}
