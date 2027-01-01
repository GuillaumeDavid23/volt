package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.StationOnRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A plan is worked out aside for a while. The driver may ask for another trip meanwhile; its generation only comes once
 * the router built it: until then, the answer for the old trip must touch neither the new points nor the choices.
 */
class LateAnswerTest {
    private val a = TripRequest("47.32,5.040", "47.0200,4.8400", listOf("47.1000,4.9000"), "e208", "")
    private val prep = TripPreparation()
    private val charger = ChargeStop(
        StationOnRoute(
            ChargingStation("shared", "Izivia", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
            32.0,
            0.3,
        ),
        22.0,
        80.0,
        900.0,
    )

    private fun key(r: TripRequest, soc: Int = 50, stations: String = "1") = TripKey(
        r.start,
        r.finish,
        r.userStops,
        r.vehicleId,
        46.0,
        soc,
        DataOrigin.MANUAL,
        r.routing,
        0,
        PlannerPreferences(),
        stations,
    )

    private fun planning(r: TripRequest): Int = prep.request(key(r)).also {
        prep.routeBuilt(it, BatteryInput.Use(50.0, DataOrigin.MANUAL), reachesAlone = false)
    }

    @Test
    fun theAnswerForAIsNotForB() {
        val gen = planning(a)
        assertTrue(prep.answers(gen, a))
        val others = listOf(
            a.copy(finish = "47.0222,4.8400"),
            a.copy(userStops = emptyList()),
            a.copy(routing = "1"),
            a.copy(vehicleId = "kona"),
            a.copy(start = "47.30,5.040"),
        )
        others.forEach { b -> assertFalse("$b", prep.answers(gen, b)) }
        assertFalse("closed", prep.answers(gen, null))
    }

    @Test
    fun aToBToAKeepsOnlyTheLastRequestsAnswer() {
        val first = planning(a)
        planning(a.copy(finish = "47.0900,5.4900"))
        val last = planning(a)
        assertFalse(prep.answers(first, a))
        assertTrue(prep.answers(last, a))
    }

    @Test
    fun aLateAnswerNeverBringsBackAChargerExcludedForB() {
        val gen = planning(a)
        val choices = DriverChoices()
        choices.forDestination(a.finish, null, 0)
        choices.exclude("shared")
        // B is asked, through the same charger the driver excluded; A's answer comes now and needs it.
        val b = a.copy(finish = "47.0900,5.4900")
        choices.forDestination(b.finish, null, 0)
        choices.exclude("shared")
        if (prep.answers(gen, b)) choices.release(listOf("shared"))
        assertEquals(setOf("shared"), choices.excluded)
    }

    @Test
    fun chargersLeftOutAreCountedOverTheWholeRequest() {
        var gen = planning(a)
        repeat(TripPreparation.MAX_UNREACHABLE_PASSES) {
            finalizing(gen)
            assertTrue(prep.leaveOutUnreachable(gen))
        }
        // The charger list was refreshed meanwhile: same trip, same count.
        gen = prep.request(key(a, stations = "2"))
        finalizing(gen)
        assertFalse(prep.leaveOutUnreachable(gen))
        // Another level is another question.
        gen = prep.request(key(a, soc = 80))
        finalizing(gen)
        assertTrue(prep.leaveOutUnreachable(gen))
    }

    private fun finalizing(gen: Int) {
        prep.planned(gen, ChargePlan(true, listOf(charger), 15.0, 3240.0, 420.0))
        assertTrue(prep.state is PrepState.Finalizing)
    }
}
