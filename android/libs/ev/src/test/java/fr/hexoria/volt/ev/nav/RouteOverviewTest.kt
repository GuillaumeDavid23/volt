package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.nav.RouteOverview.Area
import fr.hexoria.volt.ev.nav.RouteOverview.Bounds
import fr.hexoria.volt.ev.nav.RouteOverview.Box
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.tan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    // Phone in portrait, 3 px per dp: 1080 x 2400, status bar 90, navigation bar 60.
    private val portrait = Box(0, 90, 1080, 2340)
    private val route = Bounds(48.85, 2.35, 50.63, 3.06)
    private val wide = Bounds(48.60, 2.30, 48.70, 5.20)

    private val upright = Area(1080, 2400, portrait, emptyList(), emptyList(), 3.0)
    private val sideways = Area(2400, 1080, Box(90, 70, 2340, 1020), emptyList(), emptyList(), 3.0)

    private fun fit(route: Bounds, area: Area, panels: List<Box>, buttons: List<Box> = emptyList()) =
        RouteOverview.fitted(route, area.copy(panels = panels, buttons = buttons))

    /** Where [route] is drawn when the engine fits [box] to a [w] x [h] map. */
    private fun pixels(route: Bounds, box: Bounds, w: Int, h: Int): Box {
        fun y(lat: Double) = ln(tan(PI / 4 + Math.toRadians(lat) / 2))
        fun px(lon: Double) = ((lon - box.minLon) / (box.maxLon - box.minLon) * w).roundToInt()
        fun py(lat: Double) = ((y(box.maxLat) - y(lat)) / (y(box.maxLat) - y(box.minLat)) * h).roundToInt()
        return Box(px(route.minLon), py(route.maxLat), px(route.maxLon), py(route.minLat))
    }

    private fun assertInside(inner: Box, outer: Box) = assertTrue(
        "$inner not in $outer",
        inner.left >= outer.left && inner.top >= outer.top &&
            inner.right <= outer.right && inner.bottom <= outer.bottom,
    )

    /** The engine keeps the zoom of the larger side: any other proportions would move the free part. */
    private fun assertProportions(box: Bounds, w: Int, h: Int) {
        fun y(lat: Double) = Math.toDegrees(ln(tan(PI / 4 + Math.toRadians(lat) / 2)))
        assertEquals(
            w.toDouble() / h,
            (box.maxLon - box.minLon) / (y(box.maxLat) - y(box.minLat)),
            1e-6,
        )
    }

    @Test
    fun routeIsAboveAPanelCoveringMoreThanHalfTheScreen() {
        val panel = Box(0, 990, 1080, 2400)
        for (r in listOf(route, wide)) {
            val box = fit(r, upright, listOf(panel))!!
            assertProportions(box, 1080, 2400)
            assertInside(pixels(r, box, 1080, 2400), Box(0, 90, 1080, 990))
        }
    }

    @Test
    fun routeAvoidsTheFloatingButtonsAndTheirSide() {
        val panel = Box(0, 1500, 1080, 2400)
        val zoom = Box(900, 700, 1050, 1000)
        val position = Box(900, 1200, 1050, 1350)
        val layers = Box(30, 120, 180, 270)
        val drawn = pixels(
            route,
            fit(route, upright, listOf(panel), listOf(zoom, position, layers))!!,
            1080,
            2400,
        )
        assertInside(drawn, Box(0, 90, 1080, 1500))
        listOf(zoom, position, layers).forEach { assertFalse(drawn.overlaps(it)) }
    }

    @Test
    fun routeIsBesideTheLandscapePanelOnEitherSide() {
        val left = pixels(route, fit(route, sideways, listOf(Box(90, 100, 1100, 1080)))!!, 2400, 1080)
        assertInside(left, Box(1100, 70, 2340, 1020))
        val right = pixels(route, fit(route, sideways, listOf(Box(1300, 100, 2340, 1080)))!!, 2400, 1080)
        assertInside(right, Box(90, 70, 1300, 1020))
    }

    @Test
    fun aFlatRouteIsBesideTheFoldedLandscapePanelToo() {
        // The strip above the folded panel is longer, but the route was squeezed at its top left.
        val panel = Box(90, 560, 1150, 1080)
        val buttons = listOf(Box(1170, 100, 1320, 250), Box(2170, 100, 2320, 250), Box(2170, 450, 2320, 750))
        val drawn = pixels(wide, fit(wide, sideways, listOf(panel), buttons)!!, 2400, 1080)
        assertInside(drawn, Box(1150, 70, 2170, 1020))
        val middle = (drawn.top + drawn.bottom) / 2
        assertTrue("$drawn", middle in 400..700)
    }

    @Test
    fun aFlatRouteIsInTheMiddleOfThePortraitMap() {
        val panel = Box(0, 1816, 1080, 2400)
        val buttons = listOf(Box(30, 120, 180, 270), Box(900, 1000, 1050, 1300), Box(900, 1500, 1050, 1650))
        val drawn = pixels(wide, fit(wide, upright, listOf(panel), buttons)!!, 1080, 2400)
        buttons.forEach { assertFalse(drawn.overlaps(it)) }
        val middle = (drawn.top + drawn.bottom) / 2
        assertTrue("$drawn", middle in 850..1150)
    }

    @Test
    fun aBubbleAboveTheRouteStaysOnTheScreen() {
        // 50 dp above the route's highest point, and half of its own height.
        val bubble = 66 * 3
        val panel = Box(0, 1500, 1080, 2400)
        for (r in listOf(route, wide)) {
            val box = RouteOverview.fitted(r, upright.copy(panels = listOf(panel)), bubbles = true)!!
            val drawn = pixels(r, box, 1080, 2400)
            assertInside(drawn.copy(top = drawn.top - bubble, bottom = drawn.bottom + bubble), Box(0, 90, 1080, 1500))
        }
    }

    @Test
    fun theArrivalIsNotUnderTheSpeedOfTheGuidance() {
        val speed = Box(24, 504, 300, 696)
        val covers = listOf(Box(30, 90, 1050, 480), speed, Box(0, 1920, 1080, 2400))
        for (r in listOf(route, wide)) {
            val drawn = pixels(r, fit(r, upright, covers)!!, 1080, 2400)
            assertInside(drawn, Box(0, 480, 1080, 1920))
            assertFalse(drawn.overlaps(speed))
        }
    }

    @Test
    fun theFlagIsNotUnderTheLandscapeManeuverCard() {
        // The flag stands 40 dp above the arrival, which may be the route's highest point.
        val flag = 40 * 3
        val speed = Box(1130, 24, 1400, 228)
        for (bannerBottom in 250..800 step 50) {
            val banner = Box(114, 24, 1106, bannerBottom)
            for (menu in listOf(Box(90, 900, 1130, 1080), Box(0, 900, 2400, 1080))) {
                for (r in listOf(route, wide)) {
                    val drawn = pixels(r, fit(r, sideways, listOf(banner, speed, menu))!!, 2400, 1080)
                    val withFlag = drawn.copy(top = drawn.top - flag)
                    listOf(banner, speed, menu).forEach { assertFalse("$withFlag $it", withFlag.overlaps(it)) }
                    assertInside(withFlag, sideways.screen)
                }
            }
        }
    }

    @Test
    fun bannerAndPanelOfTheGuidance() {
        val covers = listOf(Box(30, 90, 1050, 480), Box(0, 1920, 1080, 2400))
        val drawn = pixels(route, fit(route, upright, covers)!!, 1080, 2400)
        assertInside(drawn, Box(0, 480, 1080, 1920))
    }

    @Test
    fun theRouteFillsTheFreePart() {
        val drawn = pixels(route, fit(route, upright, listOf(Box(0, 1500, 1080, 2400)))!!, 1080, 2400)
        // 1410 px free in height: 132 px (44 dp, the flag) kept above, 120 px (40 dp) below.
        assertEquals(1158, drawn.height, 2)
        assertEquals(801, (drawn.top + drawn.bottom) / 2, 2)
    }

    @Test
    fun aPanelOverEverythingLeavesTheCameraAlone() {
        assertNull(fit(route, upright, listOf(Box(0, 200, 1080, 2400))))
        assertNull(RouteOverview.fitted(route, Area(0, 0, Box(0, 0, 0, 0), emptyList(), emptyList(), 3.0)))
    }

    @Test
    fun buttonsThatWouldLeaveNoRoomAreIgnored() {
        val panel = Box(0, 600, 1080, 2400)
        val buttons = listOf(Box(300, 100, 780, 590))
        assertNotNull(fit(route, upright, listOf(panel), buttons))
    }

    @Test
    fun aVeryShortTripStaysReadable() {
        val box = fit(Bounds(50.0, 3.0, 50.0, 3.0), upright, emptyList())!!
        // At least 1.5 km of latitude (about 0.0135°).
        assertTrue(box.maxLat - box.minLat > 0.0134)
        assertTrue(box.maxLon - box.minLon > 0.0134)
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) =
        assertTrue("$actual, expected $expected", abs(actual - expected) <= tolerance)
}
