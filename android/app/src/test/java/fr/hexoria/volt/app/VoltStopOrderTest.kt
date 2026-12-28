package fr.hexoria.volt.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealPause
import fr.hexoria.volt.ev.trip.MealStop
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** A stop added by VoltNav comes where the route passes it, with the core's points played by a list. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    shadows = [VoltStopOrderTest.Core::class],
)
class VoltStopOrderTest {
    class Point(val name: String, val lat: Double, val passed: Boolean = false)

    @Implements(Framework::class)
    object Core {
        val points = ArrayList<Point>()
        var full = false

        @JvmStatic
        @Implementation
        fun nativeGetRoutePoints(): Array<RouteMarkData> = points.mapIndexed { i, p ->
            val type = when (i) {
                0 -> RouteMarkType.Start
                points.lastIndex -> RouteMarkType.Finish
                else -> RouteMarkType.Intermediate
            }
            RouteMarkData(p.name, "", type, maxOf(0, i - 1), true, false, p.passed, p.lat, 0.0)
        }.toTypedArray()

        @JvmStatic
        @Implementation
        @Suppress("LongParameterList", "UNUSED_PARAMETER")
        fun nativeAddRoutePoint(
            title: String?,
            subtitle: String?,
            type: RouteMarkType,
            isMyPosition: Boolean,
            lat: Double,
            lon: Double,
            allowOptimization: Boolean,
        ): Boolean {
            if (!full) points.add(points.size - 1, Point(title.orEmpty(), lat))
            return !full
        }

        @JvmStatic
        @Implementation
        @Suppress("UNUSED_PARAMETER")
        fun nativeRemoveRoutePoint(type: RouteMarkType, intermediateIndex: Int) {
            points.removeAt(1 + intermediateIndex)
        }

        @JvmStatic
        @Implementation
        fun nativeMoveRoutePoint(currentIndex: Int, targetIndex: Int) {
            points.add(targetIndex, points.removeAt(currentIndex))
        }
    }

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val controller = mock(RoutingController::class.java)
    private val points = Core.points
    private lateinit var routing: MockedStatic<RoutingController>

    /** Due north, 1 km every 0.009 degree. */
    private val road = RouteCorridor(
        (0..222).map { RoutePoint(45.0 + it * STEP, 0.0, it * 1000.0, it * 40.0) },
    )

    @Before
    fun core() {
        points.clear()
        points += listOf(Point("start", 45.0), Point("finish", 47.0))
        Core.full = false
        routing = mockStatic(RoutingController::class.java)
        routing.`when`<Any> { RoutingController.get() }.thenReturn(controller)
    }

    @After
    fun close() {
        points.clear()
        VoltMealPause.forget()
        VoltAutoStops.clear()
        routing.close()
    }

    private fun has(name: String, km: Int, passed: Boolean = false) =
        points.add(points.size - 1, Point(name, 45.0 + km * STEP, passed))

    private fun charge(name: String, km: Int) = VoltStopOrder.Placed(
        MapObject.createMapObject(MapObject.POI, name, "", 45.0 + km * STEP, 0.0),
        km.toDouble(),
    )

    private fun names() = points.map { it.name }.drop(1).dropLast(1)

    private fun pause(km: Int): MealPause {
        val stop = MealStop(Meal.LUNCH, FoodPlace(MealKind.BAKERY, "Chez Paul", 60, 80, null), true)
        return MealPause(stop, 45.0 + km * STEP, 0.0, km.toDouble(), LocalTime(3, 12 * 60 + 40), 230.0)
    }

    @Test
    fun aChargeBeforeTheDriversStopIsDrivenFirst() {
        has("friend", 90)
        assertEquals(2, VoltStopOrder.add(listOf(charge("a", 40), charge("b", 150)), road))
        assertEquals(listOf("a", "friend", "b"), names())
    }

    @Test
    fun theStopsAlreadyPassedStayFirst() {
        has("gone", 10, passed = true)
        has("friend", 90)
        VoltStopOrder.add(listOf(charge("a", 40)), road)
        assertEquals(listOf("gone", "a", "friend"), names())
    }

    @Test
    fun withoutTheRouteTheCorePlacesTheStop() {
        has("friend", 90)
        VoltStopOrder.add(listOf(charge("a", 40)), null)
        assertEquals(listOf("friend", "a"), names())
    }

    @Test
    fun theMealGoesBetweenTheChargesAndTheRouteIsBuiltAgain() {
        has("a", 40)
        has("b", 150)
        VoltMealPause.add(context, pause(85), road)
        assertEquals(listOf("a", "Chez Paul", "b"), names())
        assertEquals("Chez Paul", VoltMealPause.added)
        verify(controller).checkAndBuildRoute()
    }

    @Test
    fun theFuelComesBeforeTheMealFurtherOn() {
        has("Chez Paul", 85)
        VoltStopOrder.addAndBuild(context, listOf(charge("fuel 1", 60), charge("fuel 2", 190)), road)
        assertEquals(listOf("fuel 1", "Chez Paul", "fuel 2"), names())
        verify(controller).checkAndBuildRoute()
    }

    @Test
    fun aMealTakenOffTheRouteIsNoLongerAnnounced() {
        VoltMealPause.add(context, pause(85), road)
        points.removeAt(1)
        assertNull(VoltMealPause.added)
    }

    @Test
    fun aRouteThatIsFullGetsNoMealAndSaysNothingWasAdded() {
        Core.full = true
        VoltMealPause.add(context, pause(85), road)
        assertNull(VoltMealPause.added)
        verify(controller, never()).checkAndBuildRoute()
    }

    /** After a charge, a new charger at km 40 went after the driver's own stop at km 90: the route went back. */
    @Test
    fun aChargerFoundAfterAChargeComesWhereTheRoutePassesIt() {
        has("left", 10, passed = true)
        has("closed", 50)
        has("the driver's own", 90)
        val add = listOf(40, 150).map { km ->
            ChargeStop(station(km), 15.0, 60.0, 900.0) to charge("new $km", km).point
        }
        assertTrue(VoltChargeReplan.apply(listOf(station(50)), add, road))
        assertEquals(listOf("left", "new 40", "the driver's own", "new 150"), names())
        verify(controller).checkAndBuildRoute()

        assertFalse("nothing to change", VoltChargeReplan.apply(emptyList(), emptyList(), road))
    }

    private fun station(km: Int): StationOnRoute {
        val lat = 45.0 + km * STEP
        val station = ChargingStation("$km", "S$km", lat, 0.0, 150.0, emptySet(), source = "test")
        return StationOnRoute(station, km.toDouble(), 0.0)
    }

    private companion object {
        const val STEP = 0.009
    }
}
