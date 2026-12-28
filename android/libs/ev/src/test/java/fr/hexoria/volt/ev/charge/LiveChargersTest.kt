package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveChargersTest {
    private val made = 1_800_000_000L
    private val now = made * 1000 + 4 * MIN
    private val columns = "station\tfree\toccupied\tout\tunknown\tfast_free\tfast_occupied\tfast_out\tfast_unknown\t" +
        "changed_min\tnetwork_min\tfast_changed_min"

    private fun read(
        vararg rows: String,
        head: String = "#volt-chargers-1\tproduced_s=$made",
        names: String = columns,
    ) = LiveChargers.parse(
        (
            listOf(head, names) + rows.map {
                it.replace(' ', '\t')
            }
            ).joinToString("\n").reader().buffered(),
    )

    private fun shown(row: String, fastCar: Boolean = true, atMs: Long = now, etaS: Double = 600.0): StatusShown =
        AvailabilityPolicy.explain(read(row)!!.getValue("A").seenBy(fastCar), loaded = true, nowMs = atMs, etaS = etaS)

    @Test
    fun aChargerFreeForHoursIsBelievedWhileItsNetworkReports() {
        val seen = shown("A 3 1 0 0 3 1 0 0 420 2 420") as StatusShown.Reported
        assertEquals(Availability.AVAILABLE, seen.availability)
        assertEquals("the age is the one of the network", 6 * MIN, seen.ageMs)
        assertEquals(3 to 4, seen.points!!.free to seen.points!!.points)
    }

    @Test
    fun theLastChangeIsNeverTheAgeOfTheNetwork() {
        val seen = shown("A 3 1 0 0 3 1 0 0 1 2 180") as StatusShown.Reported
        assertEquals("the network", 6 * MIN, seen.ageMs)
        assertEquals("the fast plugs, not a slow one that just changed", 184 * MIN, now - seen.points!!.reportedAtMs)
    }

    @Test
    fun aStateOfMoreThan48HoursIsUnknownEvenOnAnActiveNetwork() {
        fun after(hours: Int) = (shown("A 3 1 0 0 3 1 0 0 1 2 ${hours * 60}") as StatusShown.Reported).availability
        assertEquals(Availability.AVAILABLE, after(47))
        assertEquals(Availability.UNKNOWN, after(48))
        assertEquals("weeks", Availability.UNKNOWN, after(24 * 20))
    }

    @Test
    fun aSilentNetworkIsTooOldWhateverTheFileSays() {
        assertTrue(shown("A 3 1 0 0 3 1 0 0 1 60 1") is StatusShown.TooOld)
        assertTrue(
            "a file kept too long",
            shown("A 3 1 0 0 3 1 0 0 1 1 1", atMs = now + 20 * MIN) is StatusShown.TooOld,
        )
        assertTrue(
            "a clock that is late",
            shown("A 3 1 0 0 3 1 0 0 1 1 1", atMs = now - 60 * MIN) is StatusShown.NoReport,
        )
    }

    @Test
    fun aFreeSlowPointIsNoUseToACarThatChargesFast() {
        val row = "A 2 2 0 0 0 2 0 0 5 1 5"
        assertEquals(Availability.OCCUPIED, (shown(row) as StatusShown.Reported).availability)
        assertEquals(Availability.AVAILABLE, (shown(row, fastCar = false) as StatusShown.Reported).availability)
        // Without any fast point the slow ones are what there is.
        assertEquals(Availability.AVAILABLE, (shown("A 2 0 0 0 0 0 0 0 5 1 5") as StatusShown.Reported).availability)
    }

    @Test
    fun theFastPointsAllBrokenLeaveTheStationOut() {
        val status = read("A 2 0 2 0 0 0 2 0 90 1 90")!!.getValue("A")
        assertTrue(AvailabilityPolicy.outOfService(status.seenBy(true), now))
        assertFalse(AvailabilityPolicy.outOfService(status.seenBy(false), now))
        assertFalse("an hour and a half: may be repaired", AvailabilityPolicy.lastingFault(status.seenBy(true), now))
        val old = read("A 0 0 2 0 0 0 2 0 3000 1 3000")!!.getValue("A").seenBy(true)
        assertTrue(AvailabilityPolicy.lastingFault(old, now))
        assertFalse(
            "one point nobody knows of",
            AvailabilityPolicy.outOfService(
                read("A 0 0 1 1 0 0 1 1 3000 1 3000")!!.getValue("A").seenBy(true),
                now,
            ),
        )
    }

    @Test
    fun aStopReachedLaterIsNotPromised() {
        assertTrue(shown("A 3 1 0 0 3 1 0 0 5 1 5", etaS = 3600.0) is StatusShown.TooFarAhead)
    }

    @Test
    fun onlyAKnownFormatIsRead() {
        assertNull(read("A 1 0 0 0 0 0 0 0 1 1 1", head = "#volt-chargers-2\tproduced_s=$made"))
        assertNull(read("A 1 0 0 0 0 0 0 0 1 1 1", names = "station\tfree"))
        assertNull(LiveChargers.parse("".reader().buffered()))
        assertEquals(setOf("A"), read("A 1 0 0 0 0 0 0 0 1 1 1 9", "B 1 x", names = "$columns\tnew")!!.keys)
    }

    private companion object {
        const val MIN = 60_000L
    }
}
