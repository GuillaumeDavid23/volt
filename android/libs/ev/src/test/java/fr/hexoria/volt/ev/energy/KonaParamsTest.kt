package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.VehicleCatalog
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.RouteValidation
import fr.hexoria.volt.ev.trip.StopPruning
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hyundai Kona Electric 48 kWh: sourced physics instead of class defaults (docs/volt/ENERGY_MODEL.md §6). The
 * reference figures are ev-database's (car 1829), not measured on Guillaume's Kona.
 */
class KonaParamsTest {
    private val kona = VehicleProfile.HYUNDAI_KONA_SX2_48

    private fun estimator(params: VehicleEnergyParams, tempC: Double) = EnergyFixtures.physics(
        kona,
        EnergyEnvironment(measuredOutsideC = tempC, cabinCold = false),
        params,
    )

    private fun whKm(params: VehicleEnergyParams, speedKmh: Double, tempC: Double): Double {
        val segment = RouteSegment(10.0, speedKmh)
        return estimator(params, tempC).segmentKwh(segment) * 1000 / segment.lengthKm
    }

    @Test
    fun theKonaHasItsOwnSourcedParameters() {
        val p = EnergyParamsCatalog.forProfile(kona)
        assertEquals(ParamOrigin.PARTLY_PUBLISHED, p.origin)
        assertEquals(0.27 * 2.44, p.cdA, 0.01)
        assertEquals(1690.0, p.massKg, 0.0)
        // The heat pump depends on the country: the cautious heater until the driver can say.
        assertEquals(HeaterKind.RESISTIVE, p.heater)
        assertTrue(p.sources.any { "ESTIMATED" in it })
        val bigger = EnergyParamsCatalog.forProfile(kona, "openev:hyundai/kona_electric/2025/kona_electric_long_range")
        assertEquals(p.cdA, bigger.cdA, 0.0)
        // The open catalogue's entries of the same car get them too.
        val fromCatalog = EnergyParamsCatalog.forProfile(kona, "openev:hyundai/kona_electric/2024/kona_electric")
        assertEquals(p.cdA, fromCatalog.cdA, 0.0)
    }

    /** ev-database: 179 Wh/km on highway in mild weather (≈ 110 km/h). The class defaults overshoot it. */
    @Test
    fun highwayConsumptionIsCloseToThePublishedOne() {
        val sourced = whKm(EnergyParamsCatalog.forProfile(kona), 110.0, 15.0)
        val classDefault = whKm(EnergyParamsCatalog.classDefault(kona.massKg), 110.0, 15.0)
        assertTrue("sourced $sourced Wh/km", sourced in 150.0..195.0)
        assertTrue("class $classDefault vs sourced $sourced", classDefault > sourced * 1.05)
    }

    /** Winter: never under the mild figure, and the resistive heater keeps it on the cautious side. */
    @Test
    fun winterCostsMoreThanMildWeather() {
        val p = EnergyParamsCatalog.forProfile(kona)
        assertTrue(whKm(p, 110.0, 0.0) > whKm(p, 110.0, 15.0))
        val heatPump = p.copy(heater = HeaterKind.HEAT_PUMP)
        assertTrue(whKm(p, 90.0, 0.0) >= whKm(heatPump, 90.0, 0.0))
    }

    @Test
    fun partlyEstimatedParametersWidenThePredictionLessThanClassDefaults() {
        fun share(o: ParamOrigin) = EnergyUncertainty.share(o, WeatherSource.MEASURED, true, 0.0)
        assertTrue(share(ParamOrigin.PUBLISHED) < share(ParamOrigin.PARTLY_PUBLISHED))
        assertTrue(share(ParamOrigin.PARTLY_PUBLISHED) < share(ParamOrigin.CLASS_DEFAULT))
    }

    /** OpenEV gave the 2nd generation 36/58 kWh (none of its versions): corrected at generation. */
    @Test
    fun theShippedCatalogueHasTheRealKonaBatteries() {
        val text = File("../../app/src/main/assets/volt/${VehicleCatalog.FILE_NAME}").readText()
        val konas = VehicleCatalog.parse(text).entries.filter { it.make == "Hyundai" && it.model == "Kona Electric" }
        assertTrue(konas.isNotEmpty())
        konas.filter { (it.year ?: 0) >= 2023 }.forEach {
            assertTrue("${it.id}: ${it.usableKwh}", it.usableKwh == 48.4 || it.usableKwh == 65.4)
        }
    }

    /**
     * Amiens → Beauvais, Kona 40 % in summer (site/moteur/ANOMALIES_HESDIN_ROYAN.md §1.4): a top-up 1.2 km before
     * arriving came back after two retries. SYNTHETIC 60 km of highway; the start level is the one where the
     * planner drops that top-up.
     */
    @Test
    fun aKonaTopUpJustBeforeArrivingStaysDropped() {
        val estimator = estimator(EnergyParamsCatalog.forProfile(kona), 20.0)
        val planner = EVRoutePlanner(kona, estimator)
        val route = (1..60).map { RouteSegment(1.0, 110.0) }
        val station = StationOnRoute(
            ChargingStation("beauvais", "Beauvais", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"),
            58.8,
            0.2,
        )
        val start = (200..500).map { it / 10.0 }
            .firstOrNull { planner.plan(route, it, listOf(station)).relaxedArrivalPercent != null }
        assertNotNull("some start level drops the last top-up", start)
        var plans = 0
        val v = RouteValidation.validate(route, start!!, kona, estimator, PlannerPreferences()) {
            plans++
            planner.plan(route, start, listOf(station), it)
        }
        assertEquals(1, plans)
        assertTrue(v.plan.stops.isEmpty())
        assertTrue(v.status is EnergyStatus.BelowReserve)
    }

    /**
     * A long winter road from a full battery: the estimate alone reaches the destination, not its prudent side. The
     * stop was then planned for nothing (45 to 45 %, or 18 to 19 %). SYNTHETIC roads.
     */
    @Test
    fun aStopMadeForSafetyIsWorthStopping() {
        val estimator = estimator(EnergyParamsCatalog.forProfile(kona), 5.0)
        val prefs = PlannerPreferences()
        var raised = 0
        for (km in 150..240) {
            val route = List(km) { RouteSegment(1.0, 110.0) }
            val at = listOf(km * 0.65)
            val charger = ChargingStation("c", "C", 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t")
            val plan = EVRoutePlanner(kona, estimator).plan(route, 100.0, listOf(StationOnRoute(charger, at[0], 0.4)))
            val stop = plan.stops.singleOrNull()?.takeIf { plan.feasible }
            stop?.let { assertTrue("$km km: $it", it.departureSocPercent - it.arrivalSocPercent >= 3.0) }
            if (stop == null || stop.atLeastPoints == 0.0) continue
            raised++
            val pruned = StopPruning.prune(route, at, plan.stops, 100.0, kona, estimator, prefs, { false })
            assertEquals(plan.stops, pruned.kept)
            val check = PlanCheck.run(route, at, plan.stops, 100.0, kona, estimator, prefs)
            val leg = check.legs.first()
            assertEquals(stop.atLeastPoints, leg.chargedPoints, 1e-6)
            // The trip taken up: its stop comes back bare, and is given the same charge.
            val bare = listOf(ChargeStop(stop.stationOnRoute, 0.0, 0.0, 0.0))
            val again = StopPruning.prune(route, at, bare, 100.0, kona, estimator, prefs, { false })
            val same = PlanCheck.run(route, at, again.onRouteOf(bare), 100.0, kona, estimator, prefs)
            assertEquals("$km km", check.arrivalSocPercent, same.arrivalSocPercent, 1e-6)
        }
        assertTrue("never met", raised > 0)
    }
}
