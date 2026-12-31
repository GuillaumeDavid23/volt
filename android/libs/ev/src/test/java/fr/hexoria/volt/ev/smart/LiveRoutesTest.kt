package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.traffic.EventDirection
import fr.hexoria.volt.ev.traffic.GeoPoint
import fr.hexoria.volt.ev.traffic.StationSpeed
import fr.hexoria.volt.ev.traffic.TrafficLocation
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two roads to the same place that part at 20 km and meet again at the end, 60 km from the start. */
class LiveRoutesTest {
    private val t0 = 1_800_000_000_000L

    /** One point per kilometre; [east] is how far the road goes aside after the fork. */
    private fun road(kmh: Double, east: Double): List<RoutePoint> {
        var s = 0.0
        return (0..60).map { km ->
            if (km > 0) s += 3600 / (if (km > FORK_KM) kmh else 120.0)
            val aside = if (km > FORK_KM && km < 60) east else 0.0
            RoutePoint(45.0 + km * KM_LAT, 4.0 + aside, km * 1000.0, s)
        }
    }

    private val motorway = road(120.0, 0.05)
    private val national = road(90.0, -0.05)

    private fun known(variant: Int, points: List<RoutePoint>, eur: Double?): KnownRoute {
        val facts = RouteFacts(points.last().distM / 1000, points.last().timeS, 0.0)
        val cost = eur?.let { Money.Known(it, Provenance.MANUAL) } ?: Money.unknown("price")
        val option = TripOption.drive(TripOptionId(0, variant), RouteVariant(variant == 0, facts), cost)
        return KnownRoute(RouteFigures(option, TripMoney(cost, TollEstimate.NoToll)), points)
    }

    /** A jam on ten kilometres of the motorway, after the fork. */
    private fun site(east: Double) = TrafficLocation(
        listOf(GeoPoint(45.0 + 25 * KM_LAT, 4.0 + east), GeoPoint(45.0 + 35 * KM_LAT, 4.0 + east)),
        "A1",
        EventDirection.ALONG,
    )

    private fun find(
        kmh: Double?,
        passedKm: Double = 5.0,
        routes: List<KnownRoute> = listOf(known(0, motorway, 20.0), known(1, national, 10.0)),
        otherKmh: Double? = null,
    ): List<LiveRoute> {
        val speeds = listOfNotNull(
            kmh?.let { StationSpeed("jam", it, t0) },
            otherKmh?.let { StationSpeed("other", it, t0) },
        )
        val sites = mapOf("jam" to site(0.05), "other" to site(-0.05))
        return LiveRoutes(speeds, sites).find(motorway, passedKm * 1000, routes, t0)
    }

    @Test
    fun nothingIsSaidWithoutASlowdownMeasured() {
        assertTrue(find(null).isEmpty())
        assertTrue("as fast as planned", find(115.0).isEmpty())
    }

    @Test
    fun aJamMakesTheOtherRouteFaster() {
        // 10 km at 20 km/h: 30 min instead of 5; the national road takes 6 min 40 more.
        val found = find(20.0).single()
        assertEquals(LiveTopic.FASTER_ROUTE, found.topic)
        assertEquals(1, found.variant)
        assertEquals(1500.0 - 400.0, found.savedS, 30.0)
        assertEquals(1500.0, found.lostS, 30.0)
        assertEquals(10.0, requireNotNull(found.saving).eur, 0.01)
        assertEquals(15.0, found.forkKm, 0.01)
        assertFalse("nothing measures the other road", found.measured)
        assertTrue(find(20.0, otherKmh = 85.0).single().measured)
    }

    @Test
    fun theForkUsesEachRoutesOwnStartIndex() {
        val routes = listOf(known(0, motorway, 20.0), known(1, national.drop(4), 10.0))
        val expected = find(20.0).single()
        val result = find(20.0, routes = routes).single()
        assertEquals(expected.forkKm, result.forkKm, 0.001)
        assertEquals(expected.savedS, result.savedS, 0.001)
    }

    @Test
    fun aSmallerJamLeavesTheMoney() {
        // 10 km at 45 km/h: 8 min 20 lost, against 6 min 40.
        val found = find(45.0).single()
        assertEquals(LiveTopic.CHEAPER_ROUTE, found.topic)
        assertTrue(find(45.0, routes = listOf(known(0, motorway, 20.0), known(1, national, null))).isEmpty())
        assertTrue(find(45.0, routes = listOf(known(0, motorway, 20.0), known(1, national, 19.0))).isEmpty())
    }

    @Test
    fun aJamOnBothRoutesChangesNothing() {
        assertTrue(find(20.0, otherKmh = 18.0).isEmpty())
    }

    @Test
    fun theForkMustStillBeAheadWithTimeToAnswer() {
        assertTrue(find(20.0, passedKm = 16.0).isNotEmpty())
        assertTrue("under 90 s from the fork", find(20.0, passedKm = 18.5).isEmpty())
        assertTrue("past it", find(20.0, passedKm = 24.0).isEmpty())
    }

    @Test
    fun aRouteBuiltAgainKeepsTheOthersButNotTheirPrice() {
        // Only the second route was offered: the one driven is not one of them, so its price is unknown.
        val found = find(20.0, routes = listOf(known(1, national, 10.0))).single()
        assertNull(found.saving)
        assertEquals(LiveTopic.FASTER_ROUTE, found.topic)
    }

    @Test
    fun aRouteToAnotherPlaceIsLeftOut() {
        val elsewhere = national.dropLast(5)
        assertTrue(find(20.0, routes = listOf(known(0, motorway, 20.0), known(1, elsewhere, 10.0))).isEmpty())
    }

    private companion object {
        const val FORK_KM = 20
        const val KM_LAT = 1 / 111.195
    }
}
