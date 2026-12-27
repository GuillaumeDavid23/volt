package fr.hexoria.volt.ev.nav.junction

import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The junction view on the real junctions of src/test/resources/junctions. */
class JunctionSceneTest {
    private val scenarios = File("src/test/resources/junctions").listFiles().orEmpty().sorted()
        .map { JunctionScenario.parse(it.readText()) }

    private fun scenario(id: String) = scenarios.single { it.id == id }

    private fun lanes(vararg ways: String) = ways.map { text ->
        val taken = text.endsWith("*")
        val set = text.removeSuffix("*").split("+").mapNotNull {
            when (it) {
                "L" -> LaneWay.LEFT
                "T" -> LaneWay.THROUGH
                "R" -> LaneWay.RIGHT
                else -> null
            }
        }.toSet()
        JunctionLane(set, if (taken) set.last() else null)
    }

    private fun split(side: ForkSide, vararg ways: String): LaneSplit? {
        val road = JunctionRoad(floatArrayOf(0f, -50f, 0f, 0f, 0f, 50f))
        return LaneSplit.of(JunctionData(side, road, 1, listOf(road), lanes(*ways)))
    }

    @Test
    fun lanesShareOutOnlyWhenTheMapAgreesWithTheFork() {
        assertEquals(LaneSplit(4, 1, 3), split(ForkSide.RIGHT, "T", "T", "T", "R*"))
        assertEquals(LaneSplit(4, 2, 2), split(ForkSide.LEFT, "L*", "L*", "R", "R"))
        // The last lane serves both roads.
        assertEquals(LaneSplit(3, 1, 3), split(ForkSide.RIGHT, "T", "T", "T+R*"))
        // Lanes without an arrow go on.
        assertEquals(LaneSplit(3, 1, 2), split(ForkSide.RIGHT, "-", "-", "R*"))
    }

    @Test
    fun aDoubtOnTheLanesRemovesThemAll() {
        assertNull("no lane in the map", split(ForkSide.RIGHT))
        assertNull("none is ours", split(ForkSide.RIGHT, "T", "T", "R"))
        assertNull("ours are on the other side", split(ForkSide.RIGHT, "L*", "T", "T"))
        assertNull("a hole between ours", split(ForkSide.RIGHT, "R*", "T", "R*"))
        assertNull("another lane has the same arrow", split(ForkSide.RIGHT, "T", "T", "T*"))
        assertNull("all are ours", split(ForkSide.RIGHT, "R*", "R*"))
        assertNull("the shared lane is not next to the other road", split(ForkSide.RIGHT, "T", "R*", "T+R*"))
    }

    private fun counted(before: Int, ours: Int, theirs: Int, joins: Boolean = false, vararg ways: String): LaneSplit? {
        val road = JunctionRoad(floatArrayOf(0f, -50f, 0f, 0f, 0f, 50f), lanes = ours)
        val other = JunctionRoad(floatArrayOf(0f, 0f, 5f, 50f), joins = joins, lanes = theirs)
        // A road further on has no say.
        val far = JunctionRoad(floatArrayOf(40f, 90f, 60f, 120f), lanes = 1)
        return LaneSplit.of(JunctionData(ForkSide.RIGHT, road, 1, listOf(other, far), lanes(*ways), before))
    }

    @Test
    fun countedLanesShareOutOnlyWhenTheyAddUp() {
        assertEquals(LaneSplit(3, 1, 2), counted(3, 1, 2))
        assertNull("one lane more after the fork", counted(3, 1, 3))
        assertNull("one lane less after the fork", counted(4, 1, 2))
        assertNull("the map does not count ours", counted(2, 0, 2))
        assertNull("the map does not count theirs", counted(1, 1, 0))
        assertNull("nor before the fork", counted(0, 1, 2))
        assertNull("the other road comes in", counted(3, 1, 2, joins = true))
    }

    @Test
    fun arrowsAndCountMustAgree() {
        assertEquals(LaneSplit(3, 1, 2), counted(3, 1, 2, false, "T", "T", "R*"))
        assertNull("four lanes, three arrows", counted(4, 1, 3, false, "T", "T", "R*"))
    }

    @Test
    fun everyRealJunctionMakesASceneWithTheRouteOnItsSide() {
        assertTrue(scenarios.size >= 10)
        for (s in scenarios) {
            val scene = requireNotNull(JunctionSceneBuilder.build(s.data)) { s.id }
            val (other, ours) = scene.branches
            val a = Pose()
            val b = Pose()
            for (d in 0..120 step 6) {
                ours.axis.at(d.toFloat(), a)
                val near = other.axis.at(other.axis.nearest(a.x, a.z), b)
                val gap = hypot(a.x - near.x, a.z - near.z)
                assertTrue("${s.id}: branches overlap at $d m", gap > (ours.half + other.half) * SHARED - 0.6f)
                val right = (a.x - near.x) * near.tz - (a.z - near.z) * near.tx
                assertTrue("${s.id}: wrong side at $d m", right * s.data.side.sign > 0f)
            }
        }
    }

    @Test
    fun theRoadHasNoStepAtTheFork() {
        for (s in scenarios) {
            val scene = requireNotNull(JunctionSceneBuilder.build(s.data))
            val a = Pose()
            val b = Pose()
            for (r in scene.branches) {
                for (d in -30..60 step 3) {
                    r.axis.at(d.toFloat(), a)
                    r.axis.at(d + 3f, b)
                    val turn = abs(a.tx * b.tz - a.tz * b.tx)
                    assertTrue("${s.id}: a corner at $d m ($turn)", turn < 0.2f)
                }
            }
            val before = scene.approach.axis.at(0f, a)
            val ours = scene.route.at(0f, b)
            val edge = scene.approach.half - scene.branches[1].half
            assertEquals(s.id, edge, hypot(before.x - ours.x, before.z - ours.z), 0.5f)
        }
    }

    @Test
    fun theCarIsInTheMiddleOfALane() {
        for (s in scenarios) {
            val scene = requireNotNull(JunctionSceneBuilder.build(s.data))
            val lane = 2 * scene.routeHalf / scene.routeLanes
            val fromEdge = (scene.markerOffset(0f) + scene.routeHalf) / lane
            assertEquals(s.id, scene.routeLanes - 0.5f, fromEdge, 0.01f)
        }
    }

    @Test
    fun lanesStartWhereTheMapCountsThem() {
        for (s in scenarios.filter { JunctionSceneBuilder.build(it.data)?.hasLanes == true }) {
            val scene = requireNotNull(JunctionSceneBuilder.build(s.data))
            assertTrue(s.id, s.data.lanesSince > 30f)
            assertEquals(s.id, -s.data.lanesSince, scene.lanesFrom, 0f)
            // Before, no lane is known: the car is in the middle of its side.
            assertEquals(s.id, 0f, scene.markerOffset(scene.lanesFrom - 1f), 0f)
        }
        // The lane of this exit opens less than 100 m before it.
        assertEquals(-96.5f, JunctionSceneBuilder.build(scenario("sortie-2-voies-sur-5-comptees").data)!!.lanesFrom, 0f)
    }

    @Test
    fun theRouteHasTheColorsOfTheMap() {
        for ((theme, style) in listOf(JunctionTheme.DAY to "light", JunctionTheme.NIGHT to "dark")) {
            val css = File("../../../data/styles/vehicle/$style/style.mapcss").readText()
            fun color(name: String) = Regex("$name-color: *#([0-9A-Fa-f]{6})").find(css)?.groupValues?.get(1)?.toInt(16)
            assertEquals(style, color("Route"), theme.route)
            assertEquals(style, color("RouteOutline"), theme.routeEdge)
        }
    }

    @Test
    fun aRoadThatPassesOverTheForkIsNotDrawnAsACrossing() {
        val scene = requireNotNull(JunctionSceneBuilder.build(scenario("sortie-2-voies-sur-3").data))
        val loop = scene.others.single()
        val end = loop.axis.at(loop.to, Pose())
        assertTrue(loop.to < loop.axis.end)
        assertTrue(scene.approach.axis.distanceTo(end.x, end.z) > scene.approach.half + loop.half)
        assertTrue(scene.route.distanceTo(end.x, end.z) > scene.routeHalf + loop.half)
    }

    @Test
    fun unknownLanesStayUnknown() {
        val scene = requireNotNull(JunctionSceneBuilder.build(scenario("voies-inconnues-gauche").data))
        assertFalse(scene.hasLanes)
        assertEquals(0, scene.approach.lanes)
        assertTrue(scene.laneMarks.isEmpty())
        assertEquals(1, scene.routeLanes)
    }

    @Test
    fun aRoadThatNoLongerForksMakesNoScene() {
        val s = scenario("sortie-1-voie-sur-4").data
        assertNull(JunctionSceneBuilder.build(JunctionData(s.side, s.route, s.forkIndex, emptyList(), s.lanes)))
        assertNull(JunctionSceneBuilder.build(JunctionData(s.side, s.route, 0, s.others, s.lanes)))
    }

    @Test
    fun signsSayWhatTheMapSays() {
        val label = JunctionLabel("5", "", "FR:A-road/A 22;e-road/E 17;A22", "Bruxelles; Gand;Gand; Tourcoing")
        assertEquals(listOf("Bruxelles", "Gand"), label.destinations(2))
        assertEquals(listOf(RoadShield("A 22", RoadShield.Kind.MOTORWAY)), label.shields(2))
        assertEquals(RoadShield.Kind.METROPOLITAN, RoadShield.parseAll("M 651").single().kind)
        assertEquals(RoadShield.Kind.OTHER, RoadShield.parseAll("Rocade").single().kind)
        assertTrue(JunctionLabel(ref = "e-road/E 17").isEmpty)
        val signs = requireNotNull(JunctionSceneBuilder.build(scenario("sortie-1-voie-sur-4").data)).signs
        assertEquals("5", signs.single { it.ours }.exit)
        assertFalse(signs.single { it.ours }.motorway)
    }

    private val arts = JunctionQuality.entries.flatMap {
        listOf(JunctionArt(JunctionTheme.DAY, it), JunctionArt(JunctionTheme.NIGHT, it))
    }

    /** Draws every scene, and checks what reaches the screen. */
    @Test
    fun theViewIsDrawnAtEveryDistance() {
        for (s in scenarios) {
            val painter = JunctionPainter(requireNotNull(JunctionSceneBuilder.build(s.data)))
            for (art in arts) {
                for (distance in listOf(500f, 150f, 60f, 0f, -90f, -400f)) {
                    val canvas = CountingCanvas()
                    painter.draw(canvas, 800f, 1000f, art, distance, 1f, 0.5f)
                    assertTrue("${s.id} at $distance: ${canvas.calls}", canvas.calls in 50..MOST_CALLS)
                    assertEquals(0, canvas.open)
                }
            }
        }
    }

    @Test
    fun aBrokenFileIsRefused() {
        assertNotNull(runCatching { JunctionScenario.parse("[]") }.exceptionOrNull())
        assertNotNull(runCatching { JunctionScenario.parse("{\"road\":") }.exceptionOrNull())
    }

    private class CountingCanvas : JunctionCanvas {
        var calls = 0
        var open = 0

        private fun seen(vararg v: Float) {
            calls++
            assertTrue(v.all { it.isFinite() })
        }

        private var path = 0

        override fun add(xy: FloatArray, count: Int) {
            assertTrue(count >= 3)
            path++
            assertTrue(xy.copyOf(2 * count).all { it.isFinite() })
        }

        override fun fill(color: Int) = seen()

        override fun texture(image: JunctionImage, toScreen: FloatArray, top: Float, bottom: Float, alpha: Float) {
            assertTrue(bottom > top)
            seen(*toScreen)
        }

        override fun clear() {
            path = 0
        }

        override fun verticalGradient(top: Float, bottom: Float, from: Int, to: Int) = seen(top, bottom)
        override fun sprite(image: JunctionImage, x: Float, y: Float, w: Float, h: Float, tint: Int, alpha: Float) =
            seen(x, y, w, h, alpha)

        override fun layer(left: Float, top: Float, right: Float, bottom: Float, alpha: Float) {
            open++
            seen(left, top, right, bottom, alpha)
        }

        override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
            open++
            seen(a, b, c, d, e, f)
        }

        override fun restore() {
            open--
        }

        override fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, stroke: Float, color: Int) =
            seen(x, y, w, h)

        override fun text(text: String, x: Float, y: Float, size: Float, color: Int) = seen(x, y, size)
        override fun textWidth(text: String, size: Float) = text.length * size * 0.5f
    }

    private companion object {
        /** A shared lane belongs to both branches: they start over each other. */
        const val SHARED = 0.6f
        const val MOST_CALLS = 1500
    }
}
