package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.ask.DriverChoice
import fr.hexoria.volt.ev.ask.DriverQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class RoadLevelCheckTest {
    private val start = 1_700_000_000_000L
    private val doubtful = RoadLevelCheck.Arrival(14.0, 6.0, 10.0)

    private fun level(now: Long, toldAt: Long, origin: DataOrigin = DataOrigin.ESTIMATED) = BatteryState(
        54.4,
        now,
        origin,
        source = if (origin == DataOrigin.MEASURED) TelemetrySource.OBD2 else TelemetrySource.ESTIMATE,
        trust = if (origin == DataOrigin.MEASURED) DataTrust.VALIDATED_ON_VEHICLE else DataTrust.ESTIMATED,
        uncertaintyPoints = 6.0,
        sourceAtMs = toldAt,
    )

    /** Minutes at which the question appears in [minutes] of road, one look every 10 s. */
    private fun asked(
        minutes: Int,
        check: RoadLevelCheck = RoadLevelCheck(),
        moment: (Long) -> RoadLevelCheck.Moment = { RoadLevelCheck.Moment(it, 125.0, level(it, start), 30.0) },
    ): List<Int> {
        val out = ArrayList<Int>()
        var shown = false
        for (s in 0..minutes * 60 step 10) {
            val now = check.ask(moment(start + s * 1000L)) != null
            if (now && !shown) out += s / 60
            shown = now
        }
        return out
    }

    @Test
    fun askedOnceInALongWhileThenLeftAlone() {
        assertEquals(listOf(45, 90), asked(100))
        val check = RoadLevelCheck()
        asked(44, check)
        val at = start + 45 * 60_000L
        fun look(ms: Long) = check.ask(RoadLevelCheck.Moment(ms, 125.0, level(ms, start), 30.0))
        assertEquals(54, look(at))
        assertEquals(54, look(at + 19_000))
        assertNull("goes away by itself", look(at + 21_000))
    }

    @Test
    fun anOpenedCorrectionLeavesTheTimeToPick() {
        val check = RoadLevelCheck()
        asked(44, check)
        val at = start + 45 * 60_000L
        fun look(ms: Long) = check.ask(RoadLevelCheck.Moment(ms, 125.0, level(ms, start), 30.0), correcting = true)
        assertEquals(54, look(at))
        assertEquals(54, look(at + 70_000))
        assertNull("a forgotten list closes", look(at + 81_000))
    }

    @Test
    fun soonerWhenTheLevelDecidesOfTheStop() {
        assertEquals(
            listOf(20, 40),
            asked(50) { RoadLevelCheck.Moment(it, 125.0, level(it, start), 30.0, next = doubtful) },
        )
    }

    @Test
    fun neverWhenTheCarGivesItsLevel() {
        assertEquals(
            emptyList<Int>(),
            asked(100) { RoadLevelCheck.Moment(it, 125.0, level(it, start, DataOrigin.MEASURED), 30.0) },
        )
    }

    @Test
    fun neverNearATurnNorDuringAnAlertNorOnASlowRoad() {
        fun on(speed: Double, km: Double?, busy: Boolean) =
            asked(100) { RoadLevelCheck.Moment(it, speed, level(it, start), km, busy) }
        assertEquals(emptyList<Int>(), on(125.0, 4.0, false))
        assertEquals(emptyList<Int>(), on(125.0, null, false))
        assertEquals(emptyList<Int>(), on(125.0, 30.0, true))
        assertEquals(emptyList<Int>(), on(50.0, 30.0, false))
    }

    @Test
    fun aShownQuestionLeavesAtOnceForATurnOrAnAlert() {
        val check = RoadLevelCheck()
        asked(44, check)
        val at = start + 45 * 60_000L
        fun look(ms: Long, km: Double) = check.ask(RoadLevelCheck.Moment(ms, 125.0, level(ms, start), km))
        assertEquals(54, look(at, 5.0))
        assertEquals("not for a few hundred metres", 54, look(at + 5_000, 4.8))
        assertNull(look(at + 10_000, 2.0))
        assertNull("nor back just after", look(at + 60_000, 30.0))
    }

    @Test
    fun aCorrectionStaysABatteryLevel() {
        fun level(shown: Int, choice: DriverChoice) = DriverQuestion.CheckLevel(shown).levelOf(choice.answer!!)
        assertEquals(54.0, level(54, DriverChoice.YES)!!, 0.0)
        assertEquals(49.0, level(54, DriverChoice.LESS_5)!!, 0.0)
        assertEquals(100.0, level(98, DriverChoice.MORE_5)!!, 0.0)
        assertEquals(0.0, level(1, DriverChoice.LESS_2)!!, 0.0)
        assertNull(level(54, DriverChoice.NO))
        assertFalse("asked on the move", DriverQuestion.CheckLevel(54).needsStop)
    }
}
