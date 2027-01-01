package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.Availability
import java.io.File
import java.util.zip.GZIPInputStream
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
    fun twoReportsOfTheSameTimeThatDisagreeAreNotBelieved() {
        val lines = listOf(
            "A1,en_service,libre,2026-12-17 09:50:00+00:00",
            "A1,hors_service,inconnu,2026-12-17 09:50:00+00:00",
        )
        listOf(lines, lines.reversed()).forEach { order ->
            val text = (listOf(csv.lines()[0].substringBefore(",etat_prise")) + order).joinToString("\n")
            val a = ChargeAvailability.parse(text.reader().buffered()) { stations[it] }.getValue("A")
            assertEquals(1, a.unknown)
            assertEquals(1, a.points)
        }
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

    private fun station(vararg points: String): StationStatus {
        val lines = points.mapIndexed { i, point -> "A$i,$point" }
        val text = (listOf("id_pdc_itinerance,etat_pdc,occupation_pdc,horodatage") + lines).joinToString("\n")
        return ChargeAvailability.parse(text.reader().buffered()) { "A" }.getValue("A")
    }

    @Test
    fun theChangeOfAnotherPointDoesNotRefreshAState() {
        val oldFree = "en_service,libre,2026-12-17 06:50:00+00:00"
        val recentFree = "en_service,libre,2026-12-17 09:50:00+00:00"
        val oldOccupied = "en_service,occupe,2026-12-17 06:50:00+00:00"
        val broken = "hors_service,inconnu,2026-12-17 09:59:00+00:00"
        fun occupied(at: String) = "en_service,occupe,2026-12-17 $at:00+00:00"

        // The old « free » is not shown, and the station is not called occupied: that point may still be free.
        val mixed = station(oldFree, occupied("09:59"))
        assertEquals(
            StatusShown.Reported(Availability.UNKNOWN, 60_000L),
            AvailabilityPolicy.explain(mixed, true, now, 0.0),
        )
        assertEquals(Availability.UNKNOWN, AvailabilityPolicy.shown(station(oldFree, broken), now, 0.0))
        assertEquals(Availability.UNKNOWN, AvailabilityPolicy.shown(station(oldOccupied, broken), now, 0.0))
        // Each state is told with its own age.
        assertEquals(
            StatusShown.Reported(Availability.AVAILABLE, 10 * 60_000L),
            AvailabilityPolicy.explain(station(recentFree, occupied("09:59")), true, now, 0.0),
        )
        assertEquals(
            StatusShown.Reported(Availability.OCCUPIED, 5 * 60_000L),
            AvailabilityPolicy.explain(station(occupied("09:55"), oldOccupied, broken), true, now, 0.0),
        )
    }

    /** Seen in the national file on 29/12/2026: three points broken for a day, the last one for an hour. */
    @Test
    fun aStationWhoseLastPointJustBrokeDownIsOutOfService() {
        val old = "hors_service,inconnu,2026-12-16 05:00:00+00:00"
        val s = station(old, old, "hors_service,inconnu,2026-12-17 09:00:00+00:00", old)
        assertTrue(AvailabilityPolicy.outOfService(s, now))
    }

    @Test
    fun outOfServiceOnlyWhenEveryPointSaysSoRecently() {
        assertTrue(AvailabilityPolicy.outOfService(status.getValue("B"), now))
        assertFalse(AvailabilityPolicy.outOfService(status.getValue("B"), now + 3 * 3600_000L))
        assertFalse(AvailabilityPolicy.outOfService(status.getValue("A"), now))
    }

    /**
     * Campaign 3 (« Statuses of 21111 stations », every stop « availability unknown »): lines as QualiCharge publishes
     * them on 18/12 (02:27 UTC) for Relais la Dentelle d'Alençon and e-Vadea Vivy, read through the shipped
     * `charge_points.tsv`. The ids match (points FRHPCE… to station FRHPCP…TOTEM); the stops were « unknown » because
     * each report is the point's last change, hours old, and the stops were hours ahead. Same rule, told as such.
     */
    @Test
    fun realLinesMatchTheShippedPointsAndOldReportsAreSaidTooOld() {
        val file = File("../../app/src/main/assets/volt/charge_points.tsv.gz")
        val points = ChargeAvailability.readPoints(GZIPInputStream(file.inputStream()).bufferedReader())
        val real = """
            id_pdc_itinerance,etat_pdc,occupation_pdc,horodatage,etat_prise_type_2,etat_prise_type_combo_ccs,etat_prise_type_chademo,etat_prise_type_ef
            FRHPCENF078556001,en_service,libre,2026-12-17 19:04:12.220000+00:00,fonctionnel,fonctionnel,fonctionnel,
            FRHPCENF078556003,en_service,libre,2026-12-18 02:05:21.671000+00:00,,fonctionnel,,
            FRHPCENF078556007,hors_service,inconnu,2026-11-12 15:02:06.088000+00:00,,fonctionnel,,
            FREVAE49378AB1CCS1,en_service,libre,2026-12-17 18:20:11+00:00,,fonctionnel,,
            FREVAE49378AB2CCS2,en_service,libre,2026-12-17 08:58:16+00:00,,fonctionnel,,
        """.trimIndent()
        val parsed = ChargeAvailability.parse(real.reader().buffered()) { points[it] }
        val relais = parsed.getValue("FRHPCPNF078556TOTEM")
        val vivy = parsed.getValue("FREVAP49378A")
        assertEquals(2, relais.free)
        assertEquals(1, relais.outOfService)
        assertEquals(2, vivy.free)
        val at = ChargeAvailability.epochMs("2026-12-18 02:10:00+00:00")!!
        // Vivy: newest report 7 h 50 old: too old, whatever the distance.
        val old = AvailabilityPolicy.explain(vivy, loaded = true, nowMs = at, etaS = 5 * 60.0)
        assertTrue(old is StatusShown.TooOld)
        assertEquals(469L, (old as StatusShown.TooOld).ageMs / 60_000)
        // Relais: a report 5 min old, but the stop is 3 h ahead: not used, said as such.
        assertTrue(AvailabilityPolicy.explain(relais, true, at, 3 * 3600.0) is StatusShown.TooFarAhead)
        // Near and recent: « reported free 5 min ago ».
        assertEquals(
            StatusShown.Reported(Availability.AVAILABLE, 4 * 60_000L + 38_329L),
            AvailabilityPolicy.explain(relais, true, at, 10 * 60.0),
        )
        assertEquals(StatusShown.NotChecked, AvailabilityPolicy.explain(relais, false, at, 0.0))
        assertEquals(StatusShown.NoReport, AvailabilityPolicy.explain(null, true, at, 0.0))
    }

    @Test
    fun aRecentOutOfServiceReportIsToldWithItsAge() {
        val b = status.getValue("B")
        val tenMinLater = ChargeAvailability.epochMs("2026-12-17 09:40:00+00:00")!!
        assertEquals(
            StatusShown.Reported(Availability.OUT_OF_SERVICE, 10 * 60_000L),
            AvailabilityPolicy.explain(b, true, tenMinLater, 0.0),
        )
        assertEquals(StatusShown.TooOld(30 * 60_000L), AvailabilityPolicy.explain(b, true, now, 0.0))
    }
}
