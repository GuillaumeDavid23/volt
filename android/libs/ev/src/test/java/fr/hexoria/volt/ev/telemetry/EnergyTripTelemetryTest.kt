package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.energy.ShownArrival
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.LinkEvent
import fr.hexoria.volt.ev.obd.LinkLossKind
import fr.hexoria.volt.ev.obd.LinkLossReason
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.PidConfidence
import fr.hexoria.volt.ev.obd.PolarityEnergy
import fr.hexoria.volt.ev.obd.PowerSample
import fr.hexoria.volt.ev.obd.Signal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trip records as the server reads them (tools/volt/telemetry/store.py): start, initial prediction, end. */
class EnergyTripTelemetryTest {
    private val out = mutableListOf<Pair<String, Map<String, Any?>>>()
    private val trips = EnergyTripTelemetry({ type, fields -> out += type to fields }, { "trip-1" })
    private val car = TripVehicle("ab12", "PEUGEOT_E208_2020", 46.3, null, "energy-2.0")

    private fun of(type: String) = out.filter { it.first == type }.map { it.second }

    private fun prediction(central: Double, prudent: Double, remainingM: Double, soc: TripSoc? = null) =
        TripPrediction(central, prudent, remainingM, soc)

    /** Rural start → next town as it was announced: 37 % at departure, 34 % predicted, about 30 % on arrival. */
    @Test
    fun aGuidedTripGivesTheServerItsErrorLine() {
        trips.navigationStarted(0L, car)
        val start = TripSoc(37.0, DataOrigin.MEASURED)
        assertTrue(trips.tick(5_000L, start, prediction(34.0, 31.0, 15_500.0, start)))
        assertFalse(trips.tick(35_000L, TripSoc(36.0, DataOrigin.MEASURED), prediction(33.0, 30.5, 12_000.0)))
        trips.navigationStopped(1_200_000L, TripSoc(30.0, DataOrigin.MEASURED), 15_300.0)

        val tripStart = of(TelemetryTypes.TRIP_START).single()
        assertEquals("trip-1", tripStart["trip"])
        assertEquals(37.0, tripStart["soc_start_pct"])
        assertEquals("ab12", tripStart["vehicle"])
        assertEquals("energy-2.0", tripStart["engine_version"])
        assertEquals(15_500.0, tripStart["distance_m"])
        val predictions = of(TelemetryTypes.ENERGY_PREDICTION)
        assertEquals(listOf("initial", "periodic"), predictions.map { it["reason"] })
        assertEquals(34.0, predictions[0]["soc_arrival_pct"])
        assertEquals(31.0, predictions[0]["soc_arrival_prudent_pct"])
        val end = of(TelemetryTypes.TRIP_END).single()
        assertEquals(30.0, end["soc_end_pct"])
        assertEquals(15_300.0, end["distance_m"])
        assertEquals("cancelled", end["reason"]) // stopped 12 km before the end (no later tick)
        // Records come in the order the server needs: trip_start before the initial prediction.
        assertEquals(TelemetryTypes.TRIP_START, out.first().first)
        assertNull(trips.tripId)
    }

    @Test
    fun theStartWaitsForALevelThenGoesWithoutOne() {
        trips.navigationStarted(0L, car)
        assertFalse(trips.tick(10_000L, null, null))
        assertTrue(of(TelemetryTypes.TRIP_START).isEmpty())
        trips.tick(EnergyTripTelemetry.START_WAIT_MS, null, null)
        val start = of(TelemetryTypes.TRIP_START).single()
        assertFalse(start.containsKey("soc_start_pct"))
    }

    @Test
    fun anEstimatedLevelIsNeverWrittenAsAMeasure() {
        trips.navigationStarted(0L, car)
        trips.tick(1_000L, TripSoc(37.0, DataOrigin.MANUAL), prediction(34.0, 31.0, 400.0))
        trips.navigationStopped(900_000L, TripSoc(31.2, DataOrigin.ESTIMATED), 15_000.0)
        assertEquals(37.0, of(TelemetryTypes.TRIP_START).single()["soc_start_pct"])
        assertEquals(DataOrigin.MANUAL, of(TelemetryTypes.TRIP_START).single()["soc_source"])
        val end = of(TelemetryTypes.TRIP_END).single()
        assertFalse(end.containsKey("soc_end_pct"))
        assertEquals(31.2, end["est_soc_end_pct"])
        assertEquals("arrived", end["reason"])
    }

    @Test
    fun aRecalculationNeverReplacesTheInitialPrediction() {
        trips.navigationStarted(0L, car)
        trips.recalculated("reroute", false, prediction(33.0, 30.0, 16_000.0))
        // Before the initial one: only the route_recalc record.
        assertTrue(of(TelemetryTypes.ENERGY_PREDICTION).isEmpty())
        trips.tick(2_000L, TripSoc(37.0, DataOrigin.MEASURED), prediction(34.0, 31.0, 15_500.0))
        trips.recalculated("charge_stops_changed", true, prediction(32.0, 29.0, 14_000.0))
        assertEquals(listOf("initial", "recalc"), of(TelemetryTypes.ENERGY_PREDICTION).map { it["reason"] })
        assertEquals(listOf(false, true), of(TelemetryTypes.ROUTE_RECALC).map { it["from_charge_plan"] })
    }

    @Test
    fun whatTheScreenShowedIsWrittenBesideTheEngine() {
        val shown = ShownArrival(5_000, 41.4, 36.2, 41.0, 36.0, 52.0)
        val p = prediction(41.5, 36.3, 60_000.0, TripSoc(52.0, DataOrigin.MEASURED))
        trips.navigationStarted(0L, car)
        trips.tick(1_000, p.soc, p)
        trips.tick(20_000, p.soc, p.copy(screen = ScreenArrival(shown, 700, 40.0, null, "NONE")))
        val (before, after) = of(TelemetryTypes.ENERGY_PREDICTION)
        assertTrue("nothing drawn yet", before.keys.none { it.startsWith("shown_") })
        assertEquals(41.5, after["soc_arrival_pct"])
        assertEquals(
            listOf(41.0, 36.0, 41.4),
            listOf("shown_arrival_pct", "shown_prudent_pct", "shown_raw_pct").map {
                after[it]
            },
        )
        assertEquals("NONE", after["charge_need"])
    }

    @Test
    fun energySamplesNameDerivedEnergyAndHideItWhileTheSignIsUnknown() {
        val soc =
            ObdReading(Signal.SOC_DISPLAY, 37.57, 0L, PidConfidence.SINGLE_SOURCE, DataOrigin.MEASURED, "ecmp-D410")
        val sample = PowerSample(1_000L, 390.88 * 0.84, 390.88, 0.84, 40L)
        val energy = PolarityEnergy(0.5, 0.1, 600.0, 0.0, 1.0)
        val unknown = EnergyTelemetryFields.energySample("t", soc, sample, energy, CurrentSign.UNKNOWN)
        assertFalse(unknown.containsKey("kwh_used"))
        assertFalse(unknown.containsKey("power_kw"))
        assertFalse(unknown.containsKey("current_a"))
        assertEquals(0.5, unknown["kwh_positive"])
        assertEquals("derived", unknown["trust"])
        val known = EnergyTelemetryFields.energySample("t", soc, sample, energy, CurrentSign.DISCHARGE_POSITIVE)
        assertEquals(0.5, known["kwh_used"])
        assertEquals(0.1, known["kwh_regen"])
        assertEquals(390.88 * 0.84 / 1000, known["power_kw"] as Double, 1e-12)
        assertEquals(37.57, known["soc_pct"])
        val negative = EnergyTelemetryFields.energySample("t", soc, sample, energy, CurrentSign.DISCHARGE_NEGATIVE)
        assertEquals(-0.84, negative["current_a"] as Double, 1e-12)
        assertEquals(0.1, negative["kwh_used"])
        // Every key passes the privacy filter and follows the unit-suffix rule.
        (unknown.keys + known.keys).forEach { assertTrue(it, TelemetryPolicy.allowedKey(it)) }
    }

    @Test
    fun obdRecordsPassThePrivacyFilter() {
        val reading =
            ObdReading(Signal.PACK_VOLTAGE, 390.88, 0L, PidConfidence.SINGLE_SOURCE, DataOrigin.MEASURED, "ecmp-D815")
        val sample = EnergyTelemetryFields.obdSample(reading)
        assertEquals("V", sample["unit"])
        assertEquals(Signal.PACK_VOLTAGE, sample[VoltTelemetry.SAMPLING_KEY])
        val lost = EnergyTelemetryFields.obdLinkLost(
            LinkEvent(0L, LinkLossReason.LINK_ERROR, LinkLossKind.ABNORMAL, true, "read failed"),
            "BLE",
        )
        assertEquals(true, lost["moving"])
        (sample.keys + lost.keys + EnergyTelemetryFields.obdLinkUp(1200L, "BLE").keys).forEach {
            assertTrue(it, TelemetryPolicy.allowedKey(it))
        }
    }

    /** The car was left 370 m from the destination, navigation on, and the trip never ended. */
    @Test
    fun aCarParkedNearTheDestinationEndsTheTrip() {
        trips.navigationStarted(0L, car)
        val start = TripSoc(58.6, DataOrigin.MEASURED)
        trips.tick(5_000L, start, prediction(55.0, 52.0, 5_300.0, start))
        trips.tick(400_000L, TripSoc(57.0, DataOrigin.MEASURED), prediction(56.6, 54.0, 370.0))
        // GPS noise only, and no fresh level once the car sleeps.
        trips.tick(500_000L, null, prediction(56.6, 54.0, 385.0))
        assertTrue(of(TelemetryTypes.TRIP_END).isEmpty())
        trips.tick(400_000L + EnergyTripTelemetry.PARKED_MS, null, null)
        val end = of(TelemetryTypes.TRIP_END).single()
        assertEquals("arrived", end["reason"])
        assertEquals("parked", end["ended_by"])
        assertEquals(57.0, end["soc_end_pct"])
        assertEquals(null, trips.tripId)
        // Navigation stopped later: nothing more.
        trips.navigationStopped(900_000L, null, null)
        assertEquals(1, of(TelemetryTypes.TRIP_END).size)
    }

    @Test
    fun aLongStopFarFromTheDestinationDoesNotEndTheTrip() {
        trips.navigationStarted(0L, car)
        val start = TripSoc(58.6, DataOrigin.MEASURED)
        trips.tick(5_000L, start, prediction(40.0, 37.0, 80_000.0, start))
        trips.tick(3_600_000L, null, prediction(40.0, 37.0, 80_000.0))
        assertTrue(of(TelemetryTypes.TRIP_END).isEmpty())
    }

    /** Navigation started 2 s before the OBD2 link reopened; the start waits for the measured level. */
    @Test
    fun theStartWaitsBrieflyForAMeasuredLevel() {
        trips.navigationStarted(0L, car)
        assertFalse(trips.tick(1_000L, TripSoc(52.26, DataOrigin.ESTIMATED), prediction(49.4, 49.0, 8_500.0)))
        assertTrue(of(TelemetryTypes.TRIP_START).isEmpty())
        trips.tick(15_000L, TripSoc(52.56, DataOrigin.MEASURED), prediction(49.7, 49.3, 8_469.0))
        assertEquals(52.56, of(TelemetryTypes.TRIP_START).single()["soc_start_pct"])
    }

    @Test
    fun withoutAMeasureTheEstimateStartsTheTripAfterTheWait() {
        trips.navigationStarted(0L, car)
        trips.tick(EnergyTripTelemetry.MEASURED_WAIT_MS, TripSoc(52.26, DataOrigin.ESTIMATED), null)
        assertEquals(52.26, of(TelemetryTypes.TRIP_START).single()["est_soc_start_pct"])
    }

    /**
     * Parked 1 km short of the destination, the car fell asleep (no more OBD2 level) and navigation stayed on
     * for 23 min. The trip ends after [EnergyTripTelemetry.PARKED_AWAY_MS] with the level read on arrival.
     */
    @Test
    fun parkedShortOfTheDestinationEndsWithTheLevelReadOnArrival() {
        trips.navigationStarted(0L, car)
        trips.tick(1_000L, TripSoc(54.06, DataOrigin.MEASURED), prediction(52.8, 52.6, 4_300.0))
        trips.tick(300_000L, TripSoc(52.86, DataOrigin.MEASURED), prediction(52.4, 52.2, 1_100.0))
        var t = 315_000L
        while (t < 300_000L + EnergyTripTelemetry.PARKED_AWAY_MS) {
            trips.tick(t, TripSoc(52.5, DataOrigin.ESTIMATED), prediction(52.1, 51.9, 1_100.0))
            assertTrue(of(TelemetryTypes.TRIP_END).isEmpty())
            t += 15_000L
        }
        trips.tick(t, TripSoc(52.4, DataOrigin.ESTIMATED), prediction(52.0, 51.8, 1_100.0))
        val end = of(TelemetryTypes.TRIP_END).single()
        assertEquals(52.86, end["soc_end_pct"])
        assertEquals("parked", end["ended_by"])
        assertEquals("cancelled", end["reason"])
    }

    @Test
    fun aLevelReadBeforeTheCarMovedIsNotTheEndLevel() {
        trips.navigationStarted(0L, car)
        trips.tick(1_000L, TripSoc(54.0, DataOrigin.MEASURED), prediction(52.8, 52.6, 4_300.0))
        trips.tick(60_000L, TripSoc(53.5, DataOrigin.ESTIMATED), prediction(52.7, 52.5, 3_000.0))
        trips.navigationStopped(70_000L, TripSoc(53.4, DataOrigin.ESTIMATED), 1_300.0)
        assertEquals(53.4, of(TelemetryTypes.TRIP_END).single()["est_soc_end_pct"])
    }

    /** Navigation went on 24 m from the destination after the arrival; that is no trip. */
    @Test
    fun aNavigationRestartedAtTheDestinationSendsNothing() {
        val open = mutableListOf<String?>()
        val t = EnergyTripTelemetry({ type, fields -> out += type to fields }, { "trip-2" }, { open += it })
        t.navigationStarted(0L, car)
        t.tick(1_000L, TripSoc(47.9, DataOrigin.MEASURED), prediction(47.9, 47.8, 24.0))
        assertTrue(out.isEmpty())
        assertNull(t.tripId)
        assertEquals(listOf("trip-2", null), open)
    }

    /** A native crash left a trip open; the next one names it. */
    @Test
    fun aTripResumedAfterTheAppDiedNamesThePreviousOne() {
        trips.navigationStarted(0L, car, resumedFrom = "trip-0")
        trips.tick(1_000L, TripSoc(54.06, DataOrigin.MEASURED), prediction(52.8, 52.6, 4_300.0))
        assertEquals("trip-0", of(TelemetryTypes.TRIP_START).single()["resumed_from"])
    }

    @Test
    fun theStartSaysHowTheTripIsDriven() {
        val driven = mapOf("map_version" to 261220L, "car_screen" to true, "obd_paired" to false)
        trips.navigationStarted(0L, car, context = driven)
        trips.tick(1_000L, TripSoc(54.0, DataOrigin.MANUAL), prediction(52.8, 52.6, 4_300.0))
        val start = of(TelemetryTypes.TRIP_START).single()
        assertEquals(driven, start.filterKeys { it in driven })
        assertEquals(DataOrigin.MANUAL, start["soc_source"])
        trips.navigationStarted(9_000L, car)
        trips.tick(10_000L, TripSoc(54.0, DataOrigin.MANUAL), prediction(52.8, 52.6, 4_300.0))
        assertNull(of(TelemetryTypes.TRIP_START).last()["map_version"])
    }

    private var tank: Sourced<Double>? = null
    private val petrol = TripVehicle(
        "cd34",
        "PETROL",
        null,
        null,
        "energy-2.1",
        garage = GarageEntries.manualFuel("p", "Clio", Powertrain.PETROL, FuelType.SP95_E10, null),
        tank = TripTank({ tank }, { 4.2 }),
    )

    private fun petrolTrip(vararg levels: Sourced<Double>?): Map<String, Any?> {
        trips.navigationStarted(0L, petrol)
        levels.forEachIndexed { i, level ->
            tank = level
            trips.tick(5_000L + i * 60_000L, null, TripPrediction(null, null, 60_000.0 - i * 20_000))
        }
        trips.navigationStopped(3_600_000L, null, 60_000.0)
        return of(TelemetryTypes.TRIP_END).last()
    }

    private fun liters(value: Double, from: Provenance, at: Long) = Sourced(value, from, asOfMs = at)

    @Test
    fun aPetrolCarSendsItsLitresAndNoBatteryFigure() {
        val end = petrolTrip(liters(30.0, Provenance.MANUAL, 1), liters(25.5, Provenance.MEASURED, 2))
        val start = of(TelemetryTypes.TRIP_START).single()
        assertEquals(30.0, start["fuel_start_l"])
        assertEquals(Provenance.MANUAL, start["fuel_source"])
        assertEquals(4.2, start["fuel_pred_l"])
        listOf("usable_kwh", "effective_kwh", "heater", "soc_start_pct").forEach { assertNull(it, start[it]) }
        assertEquals(4.5, end["fuel_used_l"] as Double, 1e-9)
        assertTrue(of(TelemetryTypes.ENERGY_PREDICTION).isEmpty())
    }

    @Test
    fun litresBurntAreNeverTheModelsOwnNorAcrossARefuel() {
        val read = liters(30.0, Provenance.MANUAL, 1)
        assertNull(petrolTrip(read, liters(26.0, Provenance.ESTIMATED, 1))["fuel_used_l"])
        assertNull(petrolTrip(read)["fuel_used_l"])
        val low = liters(10.0, Provenance.MEASURED, 2)
        assertNull(petrolTrip(read, low, liters(28.0, Provenance.MEASURED, 3))["fuel_used_l"])
        val unknown = petrolTrip(null)
        assertNull(unknown["fuel_end_l"])
        assertNull(unknown["fuel_used_l"])
    }
}
