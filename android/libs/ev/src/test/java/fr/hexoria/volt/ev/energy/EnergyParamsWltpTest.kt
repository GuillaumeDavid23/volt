package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.RouteSegment
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The only fitted parameter of a catalogue car, [VehicleEnergyParams.driveLossKw], against the model's official WLTP
 * consumption at the battery (ev-database « Vehicle » figure = usable capacity / WLTP range): never a driver's trip.
 *
 * The WLTC class 3b cycle is represented by its four phases (distance, mean speed: published cycle definition, UN
 * GTR 15), 23 °C, no climate control, warm battery, flat. The model's own slowdown pattern stands for the stops: the
 * fit absorbs that simplification, which is why it is checked against highway references too
 * ([ReferenceConsumptionTest]).
 */
class EnergyParamsWltpTest {
    private fun wltpWhKm(params: VehicleEnergyParams): Double {
        val model = PhysicsEnergyModel(params)
        val c = SegmentConditions(WLTP_TEMP_C, batteryTempC = WLTP_TEMP_C, hvacOn = false)
        var wh = 0.0
        for ((km, kmh) in PHASES) {
            val n = (km * PER_KM).toInt()
            wh += (0 until n).sumOf { model.segment(RouteSegment(km / n, kmh, 0.0, 0.0, 1.0 + it), c).totalWh }
        }
        return wh / PHASES.sumOf { it.first }
    }

    @Test
    fun e208MatchesItsPublishedWltpConsumption() {
        // ev-database car 1168: 46.3 kWh usable, WLTP 340 km (TEL) → 136 Wh/km at the battery.
        assertEquals(136.0, wltpWhKm(EnergyParamsCatalog.PEUGEOT_E208_2020), 136.0 * TOLERANCE)
    }

    @Test
    fun konaMatchesItsPublishedWltpConsumption() {
        // ev-database car 1829: 48.4 kWh usable, WLTP 377 km → 128 Wh/km at the battery.
        assertEquals(128.0, wltpWhKm(EnergyParamsCatalog.HYUNDAI_KONA_SX2_48), 128.0 * TOLERANCE)
    }

    @Test
    fun theBiggerKonaMatchesItsPublishedWltpConsumption() {
        // Hyundai France, November 2026: 65.4 kWh usable, WLTP 514 km → 127 Wh/km at the battery.
        assertEquals(127.0, wltpWhKm(EnergyParamsCatalog.HYUNDAI_KONA_SX2_65), 127.0 * 0.04)
    }

    @Test
    fun withoutTheLightLoadLossesTheModelWasOptimisticOnTheCycle() {
        // The gap the parameter closes (energy-2.0 before 4.5.3: about −15 % for the e-208, −8 % for the Kona).
        val before = EnergyParamsCatalog.PEUGEOT_E208_2020.copy(driveLossKw = 0.0, drivetrainEfficiency = 0.85)
        assertEquals(116.0, wltpWhKm(before), 2.0)
    }

    private companion object {
        val PHASES = listOf(3.095 to 18.9, 4.756 to 39.5, 7.162 to 56.7, 8.254 to 91.7)
        const val WLTP_TEMP_C = 23.0
        const val PER_KM = 10
        const val TOLERANCE = 0.02
    }
}
