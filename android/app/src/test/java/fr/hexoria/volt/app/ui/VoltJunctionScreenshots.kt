package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.routing.NavigationController
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.CarDirection
import app.organicmaps.sdk.routing.JunctionView
import app.organicmaps.sdk.routing.LaneInfo
import app.organicmaps.sdk.routing.LaneWay
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.StringUtils
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGuidanceSignalTest
import fr.hexoria.volt.app.VoltJunctionOverlay
import fr.hexoria.volt.ev.nav.junction.ForkSide
import fr.hexoria.volt.ev.nav.junction.JunctionRoad
import fr.hexoria.volt.ev.nav.junction.JunctionScenario
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyDouble
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The guidance screen of the phone at real junctions, with the drawing of Android and without an emulator. The
 * scenarios are those of libs/ev. With VOLT_SCREENSHOTS_DIR set, saves the captures in junctions/.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = PORTRAIT,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltJunctionScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "junctions") }
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()

    @Before
    fun setUp() {
        outDir?.mkdirs()
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        mockStatic(Framework::class.java).also { mocks += it }
            .`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(emptyArray())
        val units = mockStatic(StringUtils::class.java).also { mocks += it }
        units.`when`<String> { StringUtils.nativeGetLocalizedSpeedUnits() }.thenReturn("km/h")
        units.`when`<Int> { StringUtils.nativeFormatSpeed(anyDouble()) }.thenReturn(110)
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
    }

    @After
    fun tearDown() {
        mocks.asReversed().forEach { it.close() }
    }

    @Test
    fun theLanesOfTheMapReplaceTheLaneBar() {
        val screen = Screen(PORTRAIT)
        screen.show("sortie-1-voie-sur-4", 120.0)
        assertTrue(screen.junction.isShown)
        assertTrue(screen.junction.showsLanes())
        assertFalse(screen.shown(R.id.lanes))
        screen.save("sortie-jour")
        screen.close()
    }

    @Test
    fun atNightTheViewFollowsTheTheme() {
        val screen = Screen(PORTRAIT.replace("notnight", "night"))
        screen.show("bifurcation-droite-2-voies-sur-5", 90.0)
        assertTrue(screen.junction.isShown)
        screen.save("bifurcation-nuit")
        screen.close()
    }

    @Test
    fun withoutLanesInTheMapTheViewShowsTheRoadsOnly() {
        val screen = Screen(LANDSCAPE)
        screen.show("voies-inconnues-gauche", 60.0)
        assertTrue(screen.junction.isShown)
        assertFalse(screen.junction.showsLanes())
        screen.save("voies-inconnues-paysage")
        screen.close()
    }

    @Test
    fun aTapGivesTheMapBackUntilTheNextFork() {
        val screen = Screen(PORTRAIT)
        screen.show("sortie-1-voie-sur-4", 120.0)
        screen.junction.performClick()
        screen.show("sortie-1-voie-sur-4", 100.0)
        assertFalse(screen.junction.showsLanes() && screen.junction.alphaOfView() > 0f)
        screen.show("bifurcation-droite-2-voies-sur-5", 300.0)
        assertTrue(screen.junction.isShown)
        screen.controller.update(VoltGuidanceSignalTest.offRoute())
        screen.settle()
        assertEquals(View.GONE, screen.junction.visibility)
        screen.close()
    }

    private fun VoltJunctionOverlay.alphaOfView() = if (visibility == View.VISIBLE) 1f else 0f

    private inner class Screen(qualifiers: String) {
        private val activityController = run {
            RuntimeEnvironment.setQualifiers(qualifiers)
            Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }.setup()
        }
        private val activity: AppCompatActivity = activityController.get()
        val controller: NavigationController
        val junction: VoltJunctionOverlay

        init {
            activity.setContentView(R.layout.layout_nav)
            controller = NavigationController(activity, {}, {}, {})
            activity.findViewById<View>(R.id.navigation_frame).visibility = View.VISIBLE
            junction = activity.findViewById(R.id.volt_junction_view)
        }

        fun shown(id: Int) = activity.findViewById<View>(id).isShown

        fun show(scenario: String, meters: Double) {
            val s = JunctionScenario.parse(File(SCENARIOS, "$scenario.json").readText())
            val direction = if (s.data.side == ForkSide.RIGHT) {
                CarDirection.ExitHighwayToRight
            } else {
                CarDirection.ExitHighwayToLeft
            }
            val street = s.data.route.label.run {
                listOf(exit, shields(1).joinToString { it.text }, destinations(2).joinToString(" · "))
                    .filter { it.isNotEmpty() }.joinToString(" ")
            }
            controller.update(
                VoltGuidanceSignalTest.info(meters, direction, street, null, lanes(s), junctionOf(s, meters)),
            )
            settle()
        }

        /** Until the opening is over. */
        fun settle() {
            val root = activity.window.decorView
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            repeat(12) {
                Thread.sleep(100)
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                root.draw(Canvas(image))
            }
            image.recycle()
        }

        fun save(name: String) {
            val dir = outDir ?: return
            val root = activity.window.decorView as ViewGroup
            val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(image))
            File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            image.recycle()
        }

        fun close() {
            activityController.pause().stop().destroy()
        }
    }

    private fun lanes(s: JunctionScenario): Array<LaneInfo>? = s.data.lanes.map { lane ->
        LaneInfo(lane.ways.map(::wayOf).toTypedArray().ifEmpty { arrayOf(LaneWay.None) }, wayOf(lane.taken))
    }.toTypedArray().ifEmpty { null }

    private fun wayOf(way: fr.hexoria.volt.ev.nav.junction.LaneWay?) = when (way) {
        null -> LaneWay.None
        fr.hexoria.volt.ev.nav.junction.LaneWay.LEFT -> LaneWay.SlightLeft
        fr.hexoria.volt.ev.nav.junction.LaneWay.THROUGH -> LaneWay.Through
        fr.hexoria.volt.ev.nav.junction.LaneWay.RIGHT -> LaneWay.SlightRight
    }

    private fun junctionOf(s: JunctionScenario, meters: Double) = JunctionView(
        s.data.side == ForkSide.RIGHT,
        meters,
        s.data.forkIndex,
        s.data.lanesBefore,
        s.data.lanesSince,
        roadOf(s.data.route),
        s.data.others.map(::roadOf).toTypedArray(),
    )

    private fun roadOf(r: JunctionRoad) = JunctionView.Road(
        r.points,
        r.joins,
        r.isLink,
        r.lanes,
        r.label.exit,
        r.label.ref,
        r.label.destinationRef,
        r.label.destination,
    )

    private companion object {
        const val LANDSCAPE = "fr-rFR-w800dp-h360dp-land-notnight-xhdpi"
        const val SCENARIOS = "../libs/ev/src/test/resources/junctions"
    }
}

private const val PORTRAIT = "fr-rFR-w412dp-h915dp-port-notnight-xhdpi"
