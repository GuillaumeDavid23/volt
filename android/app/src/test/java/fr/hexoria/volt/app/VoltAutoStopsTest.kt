package fr.hexoria.volt.app

import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** The chargers of a plan go back on the route after a failed build, when the core says no point could be added. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    shadows = [VoltAutoStopsTest.FailedRoute::class],
)
class VoltAutoStopsTest {
    /** The core after a route that could not be built: nothing is routed, the points stay and can be edited. */
    @Implements(Framework::class)
    object FailedRoute {
        val points = mutableListOf<String>()
        var room = Int.MAX_VALUE

        @JvmStatic
        @Implementation
        @Suppress("FunctionOnlyReturningConstant")
        fun nativeCouldAddIntermediatePoint() = false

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
        ): Boolean = (points.size < room).also { if (it) points += title.orEmpty() }
    }

    private fun charger(name: String, lon: Double) = MapObject.createMapObject(MapObject.POI, name, "", 47.3, lon)

    private val two = listOf(charger("a", 5.0), charger("b", 5.1))

    @Before
    fun clean() {
        FailedRoute.points.clear()
        FailedRoute.room = Int.MAX_VALUE
    }

    @Test
    fun chargersGoBackOnARouteThatFailed() {
        assertEquals(2, VoltAutoStops.addToRoute(two))
        assertEquals(listOf("a", "b"), FailedRoute.points)
    }

    @Test
    fun aStopTheCoreDoesNotTakeIsNotCounted() {
        FailedRoute.room = 1
        assertEquals(1, VoltAutoStops.addToRoute(two))
    }

    @Test
    fun aLevelConfirmedAfterAChargeGoesBeforeThePlan() {
        val station = ChargingStation("s", "Lidl", 47.3, 5.0, 150.0, setOf(Connector.CCS), source = "t")
        fun stop(arrival: Double) = ChargeStop(StationOnRoute(station, 10.0, 0.0), arrival, 60.0, 600.0)
        val mark = RouteMarkData("", "", RouteMarkType.Intermediate, 0, true, false, false, 47.3, 5.0)
        val planned = VoltAutoStops.Entry("s", stop(29.0), 1)
        VoltAutoStops.replaceAll(null, listOf(Triple(47.3, 5.0, planned)))
        VoltAutoStops.afterCharge(mark, stop(22.0))
        val after = VoltAutoStops.chargeEntry(mark)!!
        assertEquals(22.0, after.stop!!.arrivalSocPercent, 0.0)
        assertTrue(after.afterCharge)
        VoltAutoStops.replaceAll(null, listOf(Triple(47.3, 5.0, planned)))
        assertEquals("a new plan", planned, VoltAutoStops.chargeEntry(mark))

        // The same at a charger the driver chose.
        VoltAutoStops.clear()
        VoltAutoStops.addDriverCharger(47.3, 5.0)
        VoltAutoStops.setDriverCharges(listOf(Triple(47.3, 5.0, planned)))
        VoltAutoStops.afterCharge(mark, stop(22.0))
        assertEquals(22.0, VoltAutoStops.chargeEntry(mark)!!.stop!!.arrivalSocPercent, 0.0)
        VoltAutoStops.restore(emptyList())
    }
}
