package fr.hexoria.volt.app

import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkType
import org.junit.Assert.assertEquals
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
}
