package fr.hexoria.volt.ev

enum class Connector { CCS, TYPE2, CHADEMO }

/**
 * Static description of a vehicle model. Add a new car by adding a new instance, nothing else.
 *
 * @param referenceConsumptionWhKm consumption at [referenceSpeedKmh] on flat road, mild weather.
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

        @JvmField
        val ALL = listOf(PEUGEOT_E208_2020)
    }
}
