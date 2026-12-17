package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeAvailabilityTest {
    private val csv = """
        id_pdc_itinerance,etat_pdc,occupation_pdc,horodatage,etat_prise_type_2,etat_prise_type_combo_ccs,etat_prise_type_chademo,etat_prise_type_ef
        A1,en_service,occupe,2026-12-17 09:00:00+00:00,,,,
        A1,en_service,libre,2026-12-17 09:50:00.123000+00:00,,,,
        A2,en_service,occupe,2026-12-17 09:40:00+00:00,,,,
        B1,hors_service,inconnu,2026-12-17 09:30:00+00:00,,,,
        C1,en_service,libre,2026-07-30 09:55:04+00:00,,,,
        X9,en_service,libre,2026-12-17 09:50:00+00:00,,,,
    """.trimIndent()

    private val stations = mapOf("A1" to "A", "A2" to "A", "B1" to "B", "C1" to "C")
    private val status = ChargeAvailability.parse(csv.reader().buffered()) { stations[it] }
    private val now = ChargeAvailability.epochMs("2026-12-17 10:00:00+00:00")!!

    @Test
    fun keepsTheNewestReportPerPointAndGroupsByStation() {
        val a = status.getValue("A")
        assertEquals(1, a.free)
        assertEquals(1, a.occupied)
        assertEquals(ChargeAvailability.epochMs("2026-12-17 09:50:00.123+00:00"), a.reportedAtMs)
        assertFalse("unknown point ignored", "X" in status)
    }

    @Test
    fun aRecentFreeReportIsShownOnlyForANearStop() {
        val a = status.getValue("A")
        assertEquals(Availability.AVAILABLE, AvailabilityPolicy.shown(a, now, etaS = 10 * 60.0))
        assertEquals("two hours away: no promise", Availability.UNKNOWN, AvailabilityPolicy.shown(a, now, 2 * 3600.0))
    }

    @Test
    fun anOldReportIsUnknown() {
        assertEquals(Availability.UNKNOWN, AvailabilityPolicy.shown(status.getValue("C"), now, 0.0))
        assertFalse(AvailabilityPolicy.outOfService(status.getValue("C"), now))
    }

    @Test
    fun outOfServiceOnlyWhenEveryPointSaysSoRecently() {
        assertTrue(AvailabilityPolicy.outOfService(status.getValue("B"), now))
        assertFalse(AvailabilityPolicy.outOfService(status.getValue("B"), now + 3 * 3600_000L))
        assertFalse(AvailabilityPolicy.outOfService(status.getValue("A"), now))
    }
}
