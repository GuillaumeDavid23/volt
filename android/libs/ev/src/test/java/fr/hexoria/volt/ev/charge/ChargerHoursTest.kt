package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.refuel.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The forms are those of the national file. */
class ChargerHoursTest {
    private fun at(day: Int, hour: Int, minute: Int = 0) = LocalTime(day, hour * 60 + minute)

    private fun open(hours: String?, day: Int, hour: Int, minute: Int = 0) =
        ChargerHours.isOpen(hours, at(day, hour, minute))

    @Test
    fun `always open however it is written`() {
        val forms = listOf(
            "24/7",
            "Mo-Su 00:00-23:57",
            "Mo-Su 00:00-24:00",
            "Mo-Su 00:00-00:00",
            "Mo 00:00-23:59, Tu 00:00-23:59, We 00:00-23:59, Th 00:00-23:59, Fr 00:00-23:59, Sa 00:00-23:59, " +
                "Su 00:00-23:59",
            "Ma-Di 00:00-23:59; Lu 00:00-23:59",
        )
        for (f in forms) {
            assertTrue(f, ChargerHours.isAlways(f))
            for (day in 1..7) for (hour in 0..23) assertEquals(f, true, open(f, day, hour, 59))
        }
        assertFalse(ChargerHours.isAlways("Mo-Su 09:00-17:00"))
        assertFalse(ChargerHours.isAlways(null))
    }

    @Test
    fun `several ranges in a day add up`() {
        val f = "Mo-Fr 08:00-12:00,Mo-Fr 14:00-18:00"
        assertEquals(true, open(f, 1, 8))
        assertEquals(false, open(f, 1, 12))
        assertEquals(false, open(f, 1, 13))
        assertEquals(true, open(f, 5, 17, 59))
        assertEquals(false, open(f, 6, 10))
        assertEquals(listOf(480 to 720, 840 to 1080), ChargerHours.dayRanges(f, at(3, 0)))
        assertEquals(emptyList<Pair<Int, Int>>(), ChargerHours.dayRanges(f, at(7, 0)))
        // A second range without its day is of the same days.
        assertEquals(true, open("Mo-Fr 08:00-12:00,14:00-18:00", 2, 15))
    }

    @Test
    fun `days listed before their hours`() {
        val f = "Su 08:15-12:45,Tu,Sa,Fr,Mo,We,Th 08:15-20:15"
        assertEquals(true, open(f, 4, 20))
        assertEquals(true, open(f, 7, 12))
        assertEquals(false, open(f, 7, 13))
    }

    @Test
    fun `days in French or as numbers`() {
        val french = "Ma 08:30-20:00; Lu 08:30-12:15; Me-Di 08:30-20:00"
        assertEquals(false, open(french, 1, 13))
        assertEquals(true, open(french, 2, 13))
        assertEquals(true, open(french, 7, 13))
        val numbers = "1: 00:00-00:59, 1: 08:30-23:59, 2: 00:00-00:59, 2: 08:30-23:59"
        assertEquals(true, open(numbers, 1, 0, 30))
        assertEquals(false, open(numbers, 1, 5))
        assertEquals(true, open(numbers, 2, 23, 59))
        assertEquals(true, open("MO-FR 08:00-18:00", 5, 9))
        assertEquals(false, open("Lun-Ven 08:00–19:00, Sam 09:00-18:00", 6, 8))
        assertEquals(true, open("Mo-Fri 08:00-19:00,Sat 09:00-18:00", 6, 9))
    }

    @Test
    fun `hours after midnight belong to the day before`() {
        val f = "Mo 06:30-00:30,Tu 06:30-00:30"
        assertEquals(true, open(f, 2, 0, 15))
        assertEquals(true, open(f, 3, 0, 15))
        assertEquals(false, open(f, 1, 0, 15))
        assertEquals(false, open(f, 2, 0, 45))
    }

    @Test
    fun `what cannot be read is unknown and never closed`() {
        val forms = listOf(null, "", " ", "Mo-Su", "selon magasin", "Mo-Fr 8h-12h", "Mo 25:00-26:00", "9: 08:00-10:00")
        for (f in forms) {
            assertNull(f, open(f, 1, 10))
            assertNull(f, ChargerHours.dayRanges(f, at(1, 10)))
        }
        // Public holidays are not in the clock of the plan: the ordinary day stands.
        assertEquals(true, open("Mo-Su 08:00-20:00; PH off", 1, 10))
    }

    @Test
    fun `open until the end of the charge`() {
        val f = "Mo-Su 08:00-19:00"
        assertEquals(true, ChargerHours.isOpen(f, at(1, 18, 30), 20 * 60.0))
        assertEquals(false, ChargerHours.isOpen(f, at(1, 18, 50), 20 * 60.0))
    }
}
