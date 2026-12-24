package fr.hexoria.volt.ev

import kotlin.jvm.JvmField

enum class Connector { CCS, TYPE2, CHADEMO }

/**
 * Static description of a vehicle model. Add a new car by adding a new instance, nothing else.
 *
 * @param referenceConsumptionWhKm consumption at [referenceSpeedKmh] on flat road, mild weather.
 * @param plugInHybrid an engine takes over when the battery is low: the battery alone then says neither how far the
 * car goes nor what it arrives with ([fr.hexoria.volt.ev.energy.TripEnergyPlanner] does).
 */
data class VehicleProfile(
    val id: String,
    val displayName: String,
    val usableCapacityKwh: Double,
    val dcCurve: ChargingCurve,
    val maxAcKw: Double,
    val connectors: Set<Connector>,
    val massKg: Double,
    val referenceConsumptionWhKm: Double,
    val referenceSpeedKmh: Double,
    val plugInHybrid: Boolean = false,
) {
    companion object {
        /**
         * Peugeot e-208, MY2020 (e-CMP, 50 kWh gross).
         * Sources (docs/volt/OBD2.md): usable 46.3 kWh and AC 7.4 kW (11 kW option) from ev-database.org;
         * DC curve from the Fastned test reported by InsideEVs (peak ~100 kW, ~76 kW 21-48 %, ~27 kW 74-84 %).
         * Consumption/mass are typical published values and are corrected by learning on real trips.
         */
        @JvmField
        val PEUGEOT_E208_2020 = VehicleProfile(
            id = "peugeot-e208-2020",
            displayName = "Peugeot e-208 (2020)",
            usableCapacityKwh = 46.3,
            dcCurve = ChargingCurve(
                listOf(
                    0.0 to 80.0,
                    12.0 to 99.0,
                    20.0 to 95.0,
                    21.0 to 76.0,
                    48.0 to 76.0,
                    52.0 to 50.0,
                    65.0 to 50.0,
                    68.0 to 43.0,
                    71.0 to 43.0,
                    74.0 to 27.0,
                    84.0 to 27.0,
                    86.0 to 11.0,
                    93.0 to 10.0,
                    100.0 to 3.0,
                ),
            ),
            maxAcKw = 7.4,
            connectors = setOf(Connector.CCS, Connector.TYPE2),
            massKg = 1530.0,
            referenceConsumptionWhKm = 160.0,
            referenceSpeedKmh = 90.0,
        )

        /**
         * Peugeot e-208 51 kWh, 115 kW / 156 ch (2023+). ev-database (car 1836): 48.1 kWh usable, 100 kW DC,
         * 11 kW AC, 1530 kg. No published DC curve: the 2020 curve is reused (same 100 kW peak, conservative), and the
         * reference consumption is the 2020 value until trips correct it.
         */
        @JvmField
        val PEUGEOT_E208_2023 = PEUGEOT_E208_2020.copy(
            id = "peugeot-e208-2023",
            displayName = "Peugeot e-208 51 kWh (2023+)",
            usableCapacityKwh = 48.1,
            maxAcKw = 11.0,
        )

        /**
         * Hyundai Kona Electric SX2 48 kWh (2023+). ev-database (car 1829): 48.4 kWh usable, 75 kW DC peak, 10→80 %
         * in 43 min (about 50 kW on average), 11 kW AC (7.2 kW in some countries), 1690 kg, 179 Wh/km on highway in
         * mild weather. No published curve: 50 kW flat to 80 % (the documented average), then a cautious taper.
         * 141 Wh/km at 90 km/h is the highway figure brought back from about 110 km/h with VoltNav's own model.
         */
        @JvmField
        val HYUNDAI_KONA_SX2_48 = VehicleProfile(
            id = "hyundai-kona-sx2-48",
            displayName = "Hyundai Kona Electric 48 kWh (2023+)",
            usableCapacityKwh = 48.4,
            dcCurve = ChargingCurve(
                listOf(
                    0.0 to 50.0,
                    80.0 to 50.0,
                    81.0 to 20.0,
                    90.0 to 20.0,
                    91.0 to 7.0,
                    100.0 to 3.0,
                ),
            ),
            maxAcKw = 11.0,
            connectors = setOf(Connector.CCS, Connector.TYPE2),
            massKg = 1690.0,
            referenceConsumptionWhKm = 141.0,
            referenceSpeedKmh = 90.0,
        )

        @JvmField
        val ALL = listOf(PEUGEOT_E208_2020, PEUGEOT_E208_2023, HYUNDAI_KONA_SX2_48)

        /**
         * Placeholder while no vehicle is configured: a cautious compact EV of no make (50 kWh usable, 170 Wh/km at
         * 90 km/h, 50 kW DC tapering from 80 %). Estimates made with it are shown as estimates; it is never offered
         * in the catalogue and never named to the driver as their car.
         */
        @JvmField
        val GENERIC_EV = VehicleProfile(
            id = "generic-ev",
            displayName = "Generic electric vehicle",
            usableCapacityKwh = 50.0,
            dcCurve = ChargingCurve(listOf(0.0 to 50.0, 80.0 to 50.0, 90.0 to 22.0, 100.0 to 7.0)),
            maxAcKw = 7.4,
            connectors = setOf(Connector.CCS, Connector.TYPE2),
            massKg = 1600.0,
            referenceConsumptionWhKm = 170.0,
            referenceSpeedKmh = 90.0,
        )
    }
}
