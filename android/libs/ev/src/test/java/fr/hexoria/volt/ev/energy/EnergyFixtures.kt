package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.VehicleProfile

/** SYNTHETIC routes and estimators for the energy tests: none of these figures was measured on a road. */
object EnergyFixtures {
    val E208 = VehicleProfile.PEUGEOT_E208_2020

    /** e-208 2020 usable capacity × SoH read by OBD2 on 17/12/2026 (90.56 %): kWh per SoC point. */
    const val E208_KWH_PER_POINT_SOH = 46.3 * 0.9056 / 100

    fun physics(
        profile: VehicleProfile = E208,
        env: EnergyEnvironment = EnergyEnvironment(cabinCold = false),
        params: VehicleEnergyParams = EnergyParamsCatalog.forProfile(profile),
    ) = EnergyConsumptionEstimator(profile, physics = PhysicsEnergyModel(params), environment = env)

    fun at(tempC: Double, cabinCold: Boolean = false, profile: VehicleProfile = E208) =
        physics(profile, EnergyEnvironment(measuredOutsideC = tempC, cabinCold = cabinCold))

    /**
     * Rural start → next town, SYNTHETIC: 15.5 km (the two ends are 12.6 km apart as the crow flies; road ≈ 15 km),
     * village, D roads at 80-85 km/h over the plateau between the Authie and the Canche (+85 m, −90 m), a village,
     * and Hesdin's streets. Speeds are router-like guesses, not the router's output.
     *
     * @param scale stretches every leg (28 km variant: 1.81).
     */
    fun winterTownTrip(scale: Double = 1.0): RouteCorridor {
        val legs = listOf(
            Triple(1.0, 40.0, 45.0),
            Triple(3.0, 80.0, 110.0),
            Triple(2.0, 85.0, 120.0),
            Triple(1.0, 50.0, 115.0),
            Triple(4.0, 80.0, 105.0),
            Triple(2.0, 70.0, 40.0),
            Triple(2.5, 35.0, 30.0),
        )
        val total = legs.sumOf { it.first }
        val points = ArrayList<RoutePoint>()
        points += RoutePoint(RURAL_START.first, RURAL_START.second, 0.0, 0.0, 35.0)
        var m = 0.0
        var s = 0.0
        var done = 0.0
        for ((km, v, alt) in legs) {
            m += km * scale * 1000
            s += km * scale / v * 3600
            done += km
            val f = done / total
            points += RoutePoint(
                RURAL_START.first + (HESDIN.first - RURAL_START.first) * f,
                RURAL_START.second + (HESDIN.second - RURAL_START.second) * f,
                m,
                s,
                alt,
            )
        }
        return RouteCorridor(points)
    }

    /** Straight route of [km] at [speedKmh] heading [north] or south, flat unless [climbPerKm]. */
    fun straight(km: Int, speedKmh: Double, climbPerKm: Double = 0.0, north: Boolean = true): RouteCorridor {
        val dLat = (if (north) 1 else -1) / 111.0
        val points = (0..km).map {
            RoutePoint(48.0 + dLat * it, 2.0, it * 1000.0, it / speedKmh * 3600, 100.0 + climbPerKm * it)
        }
        return RouteCorridor(points)
    }

    val RURAL_START = 50.250 to 2.040
    val HESDIN = 50.3715 to 2.0275
}
