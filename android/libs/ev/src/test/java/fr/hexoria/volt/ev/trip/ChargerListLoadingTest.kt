package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.charge.StationData
import fr.hexoria.volt.ev.charge.StationDataStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Campaign 4, N1: after a cold start by link, the Amiens route was built at 05:57:44.07, the charger pack loaded at
 * 05:57:44.19, and no plan ever followed (« The charger list is not loaded yet » for 10 minutes). The preparation now
 * waits for the list, says the trip is not energy-checked, and plans by itself once the list is there.
 */
class ChargerListLoadingTest {
    private val battery = BatteryInput.Use(50.0, DataOrigin.MANUAL)
    private val available = StationData.Available(44480, "2026-12-15")

    private fun key(version: String?) = TripKey(
        TripKey.startPlace(50.258, 2.019),
        "49.8940,2.2957",
        emptyList(),
        "e208",
        46.3,
        50,
        DataOrigin.MANUAL,
        "car",
        0,
        PlannerPreferences(),
        version,
    )

    /**
     * The app's cycle reduced to its order of events ([fr.hexoria.volt.app.VoltTripPrep]): a route built starts a
     * request and asks for the list; a change of the list restarts a held request. [planned] counts the plans.
     */
    private inner class Cycle(val data: StationDataStatus) {
        val prep = TripPreparation()
        var planned = 0
        private var battery: BatteryInput? = null

        init {
            data.addListener { onStationData() }
        }

        fun route(b: BatteryInput) {
            battery = b
            val version = (data.state as? StationData.Available)?.version
            val gen = prep.request(key(version))
            prep.routeBuilt(gen, b, reachesAlone = true)
            if (b !is BatteryInput.Use) return
            if (prep.stationsFor(gen, data.state)) {
                planned++
                prep.planned(gen, ChargePlan(true, emptyList(), 27.0, 3240.0, 0.0))
            }
        }

        private fun onStationData() {
            if (prep.stationsChanged(data.state)) battery?.let { route(it) }
        }
    }

    @Test
    fun routeBeforeTheListIsPlannedAsSoonAsTheListLoads() {
        val data = StationDataStatus()
        val cycle = Cycle(data)
        cycle.route(battery)
        assertTrue(cycle.prep.state is PrepState.WaitingForStations)
        // Not energy-checked: Start held, nothing planned, never « ready ».
        assertFalse(cycle.prep.canStart)
        assertEquals(0, cycle.planned)
        data.set(available)
        assertEquals(1, cycle.planned)
        assertTrue(cycle.prep.state is PrepState.Ready)
        assertEquals("2026-12-15", cycle.prep.key?.stationsVersion)
    }

    @Test
    fun routeAfterTheListIsPlannedAtOnceAndOnlyOnce() {
        val data = StationDataStatus()
        data.set(available)
        val cycle = Cycle(data)
        cycle.route(battery)
        assertEquals(1, cycle.planned)
        // The same state delivered again (a late post) does not plan twice.
        data.set(available)
        assertEquals(1, cycle.planned)
        assertTrue(cycle.prep.state is PrepState.Ready)
    }

    @Test
    fun aMissingListIsExplainedAndARetryPlansByItself() {
        val data = StationDataStatus()
        val cycle = Cycle(data)
        cycle.route(battery)
        data.set(StationData.Error("out of memory"))
        val failed = cycle.prep.state as PrepState.Unreachable
        assertEquals(PrepState.Reason.STATIONS_ERROR, failed.reason)
        // Existing rule kept: an unreachable trip may still start, warned (the panel says so).
        assertTrue(cycle.prep.canStart)
        assertTrue(data.retry())
        assertTrue(cycle.prep.state is PrepState.WaitingForStations)
        data.set(StationData.Unavailable("no usable pack"))
        assertEquals(PrepState.Reason.STATIONS_UNAVAILABLE, (cycle.prep.state as PrepState.Unreachable).reason)
        assertTrue(data.retry())
        data.set(available)
        assertEquals(1, cycle.planned)
        assertTrue(cycle.prep.state is PrepState.Ready)
    }

    @Test
    fun theListBeforeTheLevelWaitsForTheLevel() {
        val data = StationDataStatus()
        val cycle = Cycle(data)
        cycle.route(BatteryInput.Ask(null, null))
        data.set(available)
        assertTrue(cycle.prep.state is PrepState.NeedsBattery)
        assertEquals(0, cycle.planned)
    }

    @Test
    fun anOlderRequestNeverTakesTheList() {
        val p = TripPreparation()
        val old = p.request(key(null))
        p.routeBuilt(old, battery, reachesAlone = true)
        assertFalse(p.stationsFor(old, StationData.Loading))
        val now = p.request(key(null))
        assertFalse(p.stationsFor(old, available))
        assertTrue(p.state is PrepState.Routing)
        p.routeBuilt(now, battery, reachesAlone = true)
        assertTrue(p.stationsFor(now, available))
    }

    @Test
    fun aPlannedTripIsNotRestartedByAnUpdateOfTheList() {
        val p = TripPreparation()
        val g = p.request(key("2026-12-15"))
        p.routeBuilt(g, battery, reachesAlone = true)
        assertTrue(p.stationsFor(g, available))
        p.planned(g, ChargePlan(true, emptyList(), 27.0, 3240.0, 0.0))
        assertFalse(p.stationsChanged(StationData.Available(44500, "2026-12-20")))
        assertFalse(p.stationsChanged(StationData.Loading))
        assertTrue(p.state is PrepState.Ready)
    }
}
