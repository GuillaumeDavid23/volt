package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.ChargingCar
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ResumeCardTest {
    private fun trip(title: String = "Hôpital", detail: String? = "Arrêt de bus") = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = SavedStop(47.32, 5.04, title, detail = detail),
        stops = listOf(
            SavedStop(47.1, 5.0, "A", chargeId = "a", passed = true),
            SavedStop(47.2, 5.0, "B", chargeId = "b"),
            SavedStop(47.3, 5.0, "C"),
        ),
        vehicleId = null,
        routing = "car",
        lastLat = null,
        lastLon = null,
        socPercent = null,
        socOrigin = null,
        socTimeMs = null,
        remainingKm = 26.6,
        remainingS = 1_740.4,
        lastActivityMs = 0L,
    )

    @Test
    fun theCardTellsWhereToAndWhatIsLeft() {
        val card = ResumeCard.of(trip(), ResumeLevel.Used(71.6, DataOrigin.MEASURED, 1_000L))
        assertEquals("Hôpital", card.destination)
        assertEquals("Arrêt de bus", card.detail)
        assertEquals(26.6, card.remainingKm!!, 0.0)
        assertEquals(1_740L, card.remainingS)
        assertEquals(1, card.chargesLeft)
        assertEquals(ResumeCard.Battery(72, estimated = false), card.battery)
    }

    @Test
    fun anEstimateIsToldApartAndAnUnreliableLevelIsNotShown() {
        val estimate = ResumeCard.of(trip(), ResumeLevel.Used(72.0, DataOrigin.ESTIMATED, 0L, 2.0))
        assertEquals(ResumeCard.Battery(72, estimated = true), estimate.battery)
        assertNull(ResumeCard.of(trip(), ResumeLevel.Asked(72.0, 3_600_000L)).battery)
        assertNull(ResumeCard.of(trip(), ResumeLevel.Asked(72.0, 0L, 9.0)).battery)
    }

    @Test
    fun aDetailRepeatingTheNameIsNotShown() {
        assertNull(ResumeCard.of(trip("Gare", "Gare"), ResumeLevel.Asked(null, null)).detail)
        val unnamed = ResumeCard.of(trip("", " "), ResumeLevel.Asked(null, null))
        assertNull(unnamed.destination)
        assertNull(unnamed.detail)
    }

    @Test
    fun theKindOfPlaceIsSavedAndOlderFilesHaveNone() {
        val s = trip()
        assertEquals(s, TripSnapshot.parse(s.toJson()))
        assertNull(TripSnapshot.parse(s.toJson().replace(",\"detail\":\"Arrêt de bus\"", ""))!!.destination.detail)
    }

    @Test
    fun anOpenChargeSaysWhatWasSetAndNoLevelReachedMeanwhile() {
        val car = ChargingCar(46.0, ChargingCurve(listOf(0.0 to 100.0, 100.0 to 20.0)), 7.4)
        val session = ChargeSession(car, ChargerKind.DC, 50.0, ChargeStart(20.0, 2.0, 60_000L), 80.0)
        val card = ResumeCard.of(trip().copy(lastActivityMs = 120_000L), ResumeLevel.Asked(null, null), session)
        assertEquals(ResumeCard.Charge(60_000L, 80), card.charge)
        assertEquals(120_000L, card.interruptedAtMs)
        assertNull(card.battery)
        assertNull(ResumeCard.of(trip(), ResumeLevel.Asked(null, null)).charge)
    }

    @Test
    fun anOpenChargeHidesTheLevelFromBeforeIt() {
        val car = ChargingCar(46.0, ChargingCurve(listOf(0.0 to 100.0, 100.0 to 20.0)), 7.4)
        val session = ChargeSession(car, ChargerKind.DC, 50.0, ChargeStart(34.0, 2.0, 60_000L), 80.0)
        val before = ResumeLevel.Used(34.0, DataOrigin.ESTIMATED, 0L, 2.0)
        assertNull(ResumeCard.of(trip(), before, session).battery)
        assertNull(ResumeCard.of(trip(), before.copy(origin = DataOrigin.MANUAL), session).battery)
        assertEquals(34, ResumeCard.of(trip(), before).battery?.percent)
        val read = ResumeLevel.Used(45.0, DataOrigin.MEASURED, 1_000L)
        assertEquals(45, ResumeCard.of(trip(), read, session).battery?.percent)
    }
}
