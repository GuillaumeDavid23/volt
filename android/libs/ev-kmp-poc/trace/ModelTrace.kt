package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.EnergyParamsCatalog
import fr.hexoria.volt.ev.energy.PhysicsEnergyModel

/**
 * Same inputs on Android's JVM and on iOS: energy of a grid of segments, charging times and charging plans, for every
 * vehicle profile, printed at full precision. Synthetic inputs. tools/volt/compare_model_traces.py compares the two.
 */
object ModelTrace {
    private const val DEPARTURE_MS = 1_797_930_000_000L // 22/12/2026, fixed: the seasonal default depends on it

    fun print() {
        for (profile in VehicleProfile.ALL) {
            energy(profile)
            plans(profile)
        }
    }

    private fun estimator(profile: VehicleProfile, tempC: Double?) = EnergyConsumptionEstimator(
        profile,
        physics = PhysicsEnergyModel(EnergyParamsCatalog.forProfile(profile)),
        environment = EnergyEnvironment(measuredOutsideC = tempC, departureMs = DEPARTURE_MS, cabinCold = true),
    )

    private fun energy(profile: VehicleProfile) {
        for (temp in listOf(null, -10.0, 0.0, 7.5, 20.0, 35.0)) {
            val model = estimator(profile, temp)
            for (speed in listOf(20.0, 50.0, 80.0, 110.0, 130.0)) {
                for (climb in listOf(-120.0, -15.0, 0.0, 15.0, 120.0)) {
                    val segment = RouteSegment(2.3, speed, climb, headingDeg = 37.0, startS = speed, lat = 50.2, lon = 1.9)
                    line("energy ${profile.id} $temp $speed $climb", model.segmentKwh(segment), model.planningSegmentKwh(segment))
                }
            }
        }
    }

    private fun plans(profile: VehicleProfile) {
        for (toSoc in listOf(40.0, 63.0, 80.0, 100.0)) {
            line("charge ${profile.id} $toSoc", profile.dcCurve.chargeTimeS(12.0, toSoc, profile.usableCapacityKwh, 100.0))
        }
        val route = (0 until 420).map { i ->
            val speed = if (i % 60 < 12) 82.0 else 121.0
            RouteSegment(1.0, speed, 14.0 * kotlin.math.sin(i / 9.0), headingDeg = 160.0, startS = i * 30.0, lat = 50.0 - i / 111.0, lon = 2.3)
        }
        val stations = (15..410 step 23).map { km ->
            val kw = listOf(50.0, 150.0, 300.0)[km % 3]
            StationOnRoute(
                ChargingStation("s$km", "s$km", 0.0, 0.0, kw, setOf(Connector.CCS), network = null, source = "trace"),
                km.toDouble(),
                0.3 + km % 4,
            )
        }
        for (temp in listOf(-5.0, 12.0)) {
            for (soc in listOf(35.0, 60.0, 90.0)) {
                val plan = EVRoutePlanner(profile, estimator(profile, temp)).plan(route, soc, stations)
                val stops = plan.stops.joinToString("+") { it.stationOnRoute.station.id }.ifEmpty { "none" }
                line("plan ${profile.id} $temp $soc ${plan.feasible} $stops", plan.arrivalSocPercent, plan.driveTimeS, plan.chargeTimeS)
            }
        }
    }

    private fun line(case: String, vararg values: Double) = println("TRACE|$case|${values.joinToString("|")}")
}
