package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.nav.RouteOverview.Bounds
import fr.hexoria.volt.ev.nav.RouteOverview.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanningCameraTest {
    private val route = Bounds(48.85, 2.35, 50.63, 3.06)
    private val viaCharger = Bounds(48.85, 2.35, 50.63, 3.40)
    private val camera = PlanningCamera()

    private fun portrait(panelTop: Int) = RouteOverview.Area(
        1080,
        2400,
        Box(0, 90, 1080, 2340),
        listOf(Box(0, panelTop, 1080, 2400)),
        emptyList(),
        3.0,
    )

    private val landscape = RouteOverview.Area(
        2400,
        1080,
        Box(90, 70, 2340, 1020),
        listOf(Box(90, 200, 1100, 1080)),
        emptyList(),
        3.0,
    )

    @Test
    fun framesOnceTheRouteAndThePanelAreKnownInEitherOrder() {
        assertNull(camera.onRoute("a", route))
        val box = camera.onArea(portrait(1400))
        assertNotNull(box)
        val other = PlanningCamera()
        assertNull(other.onArea(portrait(1400)))
        assertEquals(box, other.onRoute("a", route))
    }

    @Test
    fun framesAgainWhenThePanelChangesOrTheScreenTurns() {
        camera.onRoute("a", route)
        val compact = camera.onArea(portrait(1700))!!
        assertNull("nothing changed", camera.onArea(portrait(1700)))
        val taller = camera.onArea(portrait(1200))!!
        assertNotEquals(compact, taller)
        assertNotNull(camera.onArea(landscape))
        assertEquals(compact, camera.onArea(portrait(1700)))
    }

    @Test
    fun aNewMapViewIsFramedAgainEvenWithTheSamePanel() {
        camera.onRoute("a", route)
        val box = camera.onArea(landscape)!!
        assertNull(camera.onArea(landscape))
        camera.onNewView()
        assertEquals(box, camera.onArea(landscape))
        camera.onMovedByDriver()
        camera.onNewView()
        assertNull("the driver's view stays", camera.onArea(portrait(1700)))
    }

    @Test
    fun theWholeTripIsShownOnDemandAfterAGesture() {
        assertNull("no trip yet", camera.onWholeTripAsked())
        camera.onRoute("a", route)
        val box = camera.onArea(portrait(1700))!!
        camera.onMovedByDriver()
        assertNull(camera.onRoute("a", viaCharger))
        val asked = camera.onWholeTripAsked()!!
        assertNotEquals("the charger added meanwhile is in it", box, asked)
        assertEquals("asked again, shown again", asked, camera.onWholeTripAsked())
        assertNotNull("the framing follows the panel again", camera.onArea(portrait(1200)))
        camera.onMovedByDriver()
        assertNull("another gesture is respected", camera.onArea(portrait(1700)))
        camera.end()
        assertNull(camera.onWholeTripAsked())
    }

    @Test
    fun onlyAnotherTripReplacesThePlannedOne() {
        assertFalse(camera.replaces("a"))
        camera.onRoute("a", route)
        assertFalse(camera.replaces("a"))
        assertTrue(camera.replaces("b"))
        camera.end()
        assertFalse(camera.replaces("b"))
    }

    @Test
    fun aFullyOpenedPanelKeepsTheCameraAndFoldingItBackToo() {
        camera.onRoute("a", route)
        camera.onArea(portrait(1700))
        assertNull(camera.onArea(portrait(150)))
        assertNull(camera.onArea(portrait(1700)))
    }

    @Test
    fun theDriversMoveWinsForThisTrip() {
        camera.onArea(portrait(1700))
        camera.onRoute("a", route)
        camera.onMovedByDriver()
        assertNull(camera.onArea(portrait(1200)))
        assertNull(camera.onArea(landscape))
        assertNull("a charging stop was added", camera.onRoute("a", viaCharger))
    }

    @Test
    fun anotherTripFramesAgainAfterAMove() {
        camera.onArea(portrait(1700))
        camera.onRoute("a", route)
        camera.onMovedByDriver()
        assertNotNull(camera.onRoute("b", viaCharger))
        assertNotNull(camera.onArea(portrait(1200)))
    }

    @Test
    fun aMoveBeforeTheRouteIsNotAboutIt() {
        camera.onArea(portrait(1700))
        camera.onMovedByDriver()
        assertNotNull(camera.onRoute("a", route))
    }

    @Test
    fun aMoveWhileTheFirstRouteIsBuiltIsKept() {
        camera.onArea(portrait(1700))
        camera.onMovedByDriver()
        camera.onRouteAsked("a")
        camera.onMovedByDriver()
        // Asked again (first position, repair) before any route: still the driver's view.
        camera.onRouteAsked("a")
        assertNull(camera.onRoute("a", route))
        camera.onRouteAsked("a")
        assertNull("a charging stop was added", camera.onRoute("a", viaCharger))
        assertNotNull("asked by the driver", camera.onWholeTripAsked())
    }

    @Test
    fun aMoveBeforeTheRouteIsAskedForIsNotAboutIt() {
        camera.onArea(portrait(1700))
        camera.onMovedByDriver()
        camera.onRouteAsked("a")
        assertNotNull(camera.onRoute("a", route))
    }

    @Test
    fun aMoveAboutTheFormerTripDoesNotHoldTheNextOne() {
        camera.onArea(portrait(1700))
        camera.onRoute("a", route)
        camera.onMovedByDriver()
        camera.onRouteAsked("b")
        assertNotNull(camera.onRoute("b", viaCharger))
        // While the next one is built, it is.
        camera.onRouteAsked("c")
        camera.onMovedByDriver()
        assertNull(camera.onRoute("c", route))
        // Another destination chosen meanwhile, or the planning closed: not any more.
        camera.onRouteAsked("d")
        camera.onMovedByDriver()
        camera.onRouteAsked("e")
        assertNotNull(camera.onRoute("e", viaCharger))
        camera.onRouteAsked("f")
        camera.onMovedByDriver()
        camera.end()
        assertNotNull(camera.onRoute("f", route))
    }

    @Test
    fun guidanceStopsTheOverviewAndComingBackToThePlanFramesAgain() {
        camera.onArea(portrait(1700))
        val box = camera.onRoute("a", route)
        camera.onMovedByDriver()
        camera.end()
        assertNull(camera.onArea(portrait(1200)))
        assertNull(camera.onArea(portrait(1700)))
        assertEquals(box, camera.onRoute("a", route))
    }

    @Test
    fun aTapIsNotAMove() {
        val g = PlanningCamera.Gestures(24f, 300)
        assertFalse(g.down(500f, 500f, 0))
        assertFalse(g.move(510f, 505f, 1))
        assertTrue(g.move(560f, 505f, 1))
        assertTrue(g.move(510f, 505f, 2))
        assertFalse("two separate taps", g.down(500f, 500f, 1_000))
        assertTrue("double tap", g.down(505f, 500f, 1_200))
        assertFalse("elsewhere", g.down(900f, 900f, 1_300))
    }

    @Test
    fun durationBubblesGetMoreRoom() {
        camera.onArea(portrait(1700))
        val alone = camera.onRoute("a", route)!!
        val withBubbles = camera.onRoute("a", route, bubbles = true)!!
        assertTrue(withBubbles.maxLat - withBubbles.minLat > alone.maxLat - alone.minLat)
    }
}
