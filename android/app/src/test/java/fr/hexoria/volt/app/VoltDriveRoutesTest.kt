package fr.hexoria.volt.app

import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.util.Config as AppConfig
import fr.hexoria.volt.app.ui.VoltPlanningPanel
import fr.hexoria.volt.app.ui.VoltRouteCost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The routes proposed to a car without any charge to plan: here no car chosen, so no price either. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltDriveRoutesTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var framework: MockedStatic<Framework>
    private lateinit var routing: RoutingController

    @Before
    fun setUp() {
        routing = mock(RoutingController::class.java)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        mocks += mockStatic(RoutingController::class.java).also {
            it.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        }
        mocks += mockStatic(RoutingOptions::class.java)
        mocks += mockStatic(AppConfig::class.java)
        framework = mockStatic(Framework::class.java)
        mocks += framework
        framework.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }.thenReturn(emptyArray())
        framework.`when`<Array<Array<String>>> { Framework.nativeGetRouteVariantRoads() }
            .thenReturn(arrayOf(arrayOf("A 5", "A 31"), arrayOf("N 6", "D 905"), arrayOf("D 965")))
        VoltGarage.resetForTests()
        VoltDriveRoutes.resetForTests()
        VoltPreferredRoute.forget()
    }

    @After
    fun tearDown() {
        mocks.reversed().forEach { it.close() }
        VoltDriveRoutes.resetForTests()
        VoltPreferredRoute.forget()
        VoltGarage.resetForTests()
    }

    /** Minutes of each route with its tolled kilometres; the first one is shown. */
    private fun routes(vararg routes: Pair<Int, Double>, shown: Int = 0) {
        val flat = routes.flatMapIndexed { i, (min, tollKm) ->
            listOf(if (i == shown) 1.0 else 0.0, 120_000.0 + i * 1_000, min * 60.0, tollKm * 1000, tollKm * 1000)
        }
        framework.`when`<DoubleArray> { Framework.nativeGetRouteVariants() }.thenReturn(flat.toDoubleArray())
    }

    private fun considered() {
        VoltDriveRoutes.considerPreferred(app)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun texts(v: View): List<String> = when {
        !v.isVisible -> emptyList()
        v is TextView -> listOf(v.text.toString().replace(Regex("[\u00A0\u202F]"), " "))
        v is android.view.ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun aTollThatSavesLittleGivesWayOnce() {
        routes(97 to 80.0, 100 to 0.0, 106 to 0.0)
        considered()
        framework.verify { Framework.nativeSelectRouteVariant(1) }
        // The driver takes the toll route back: never changed again for this trip.
        considered()
        framework.verify({ Framework.nativeSelectRouteVariant(1) }, times(1))
    }

    /** The route tapped on the map is the driver's: planned again from further on, no other one takes its place. */
    @Test
    fun theDriversRouteOutlivesAStop() {
        fun points(startLat: Double) = framework.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }
            .thenReturn(
                arrayOf(
                    RouteMarkData("", "", RouteMarkType.Start, 0, true, true, false, startLat, 5.0),
                    RouteMarkData("", "", RouteMarkType.Finish, 0, true, false, false, 48.0, 5.0),
                ),
            )
        points(47.0)
        routes(79 to 80.0, 100 to 0.0)
        considered()
        routes(79 to 80.0, 100 to 0.0, shown = 1)
        considered()
        routes(79 to 80.0, 100 to 0.0)
        considered()
        // Back to the plan with a stop taken off on the way.
        VoltTripPrep.forgetTrip(routeToo = false)
        points(47.1)
        routes(97 to 80.0, 100 to 0.0)
        considered()
        framework.verify({ Framework.nativeSelectRouteVariant(org.mockito.ArgumentMatchers.anyInt()) }, never())
        // The planning closed: proposed afresh.
        VoltPreferredRoute.forget()
        points(47.2)
        considered()
        framework.verify { Framework.nativeSelectRouteVariant(1) }
    }

    /** The router shows its first route at once: the panel says that others are coming, then shows them. */
    @Test
    fun theOtherRoutesAreAnnouncedThenShown() {
        framework.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }
            .thenReturn(arrayOf(mock(RouteMarkData::class.java), mock(RouteMarkData::class.java)))
        routes(97 to 80.0)
        VoltRouteSearch.onRouteBuilt()
        considered()
        assertTrue(VoltRouteSearch.isSearching())
        routes(97 to 80.0, 100 to 0.0)
        VoltRouteSearch.onRouteVariantsReady()
        considered()
        assertFalse(VoltRouteSearch.isSearching())
        framework.verify { Framework.nativeSelectRouteVariant(1) }
        // The start of the navigation, or a failure, ends the search without that signal.
        routes(97 to 80.0)
        VoltRouteSearch.onRouteBuilt()
        `when`(routing.isPlanning).thenReturn(false)
        assertFalse(VoltRouteSearch.isSearching())
        `when`(routing.isPlanning).thenReturn(true)
        assertTrue(VoltRouteSearch.isSearching())
        VoltRouteSearch.onRouteFailed(0)
        assertFalse(VoltRouteSearch.isSearching())
    }

    /** One route in the end: said once the search is over, and not left from the trip before. */
    @Test
    fun noOtherRouteIsSaid() {
        framework.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }
            .thenReturn(arrayOf(mock(RouteMarkData::class.java), mock(RouteMarkData::class.java)))
        routes(97 to 80.0)
        VoltRouteSearch.onRouteBuilt()
        assertFalse(VoltRouteSearch.foundNone())
        VoltRouteSearch.onRouteVariantsReady()
        assertTrue(VoltRouteSearch.foundNone())
        VoltRouteSearch.onRouteBuilt()
        assertFalse("Searched again", VoltRouteSearch.foundNone())
        routes(97 to 80.0, 100 to 0.0)
        VoltRouteSearch.onRouteVariantsReady()
        assertFalse(VoltRouteSearch.foundNone())
    }

    @Test
    fun aTollWorthItAndASingleRouteStay() {
        routes(79 to 80.0, 100 to 0.0)
        considered()
        VoltDriveRoutes.resetForTests()
        VoltPreferredRoute.forget()
        routes(79 to 80.0)
        considered()
        framework.verify({ Framework.nativeSelectRouteVariant(org.mockito.ArgumentMatchers.anyInt()) }, never())
    }

    @Test
    fun eachRouteIsACardWithoutAWordOnCharging() {
        routes(79 to 84.0, 96 to 0.0, 101 to 0.0)
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        val panel = VoltPlanningPanel.inflate(a)
        val row = panel.findViewById<View>(R.id.volt_route_cost)
        VoltRouteCost.bindRoutes(row, VoltDriveRoutes.cards(a))
        assertEquals("Comparer les 3 itinéraires", row.findViewById<TextView>(R.id.volt_route_cost_compare).text)
        val list = panel.findViewById<LinearLayout>(R.id.volt_drive_routes_list)
        assertTrue(panel.findViewById<View>(R.id.volt_drive_routes).isVisible)
        assertEquals(3, list.childCount)
        val second = texts(list.getChildAt(1))
        assertTrue(second.toString(), "Le plus rapide sans péage" in second)
        assertTrue(second.toString(), "+17 min" in second)
        assertFalse(texts(list).any { "recharge" in it || "inconnu" in it })
        list.getChildAt(1).performClick()
        framework.verify { Framework.nativeSelectRouteVariant(1) }
        // One route only: no comparison, no empty title.
        routes(79 to 84.0)
        VoltRouteCost.bindRoutes(row, VoltDriveRoutes.cards(a))
        assertFalse(panel.findViewById<View>(R.id.volt_drive_routes).isVisible)
        assertFalse(row.findViewById<View>(R.id.volt_route_cost_compare).isVisible)
    }
}
