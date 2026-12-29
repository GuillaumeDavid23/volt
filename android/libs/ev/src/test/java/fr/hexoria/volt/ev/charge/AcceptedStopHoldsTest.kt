package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.EnergyFixtures
import fr.hexoria.volt.ev.energy.EnergyFixtures.E208
import fr.hexoria.volt.ev.energy.WeatherField
import fr.hexoria.volt.ev.energy.WeatherPoint
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.PlanCheckResult
import fr.hexoria.volt.ev.trip.TripPreparation
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A charger accepted after a charge is still good once the route is built through it. Lengths, levels, consumption
 * and forecasts of two emulator trips where another charger took its place, 1.01 then 0.23 point short: the proposal
 * looked the weather up at the hours of the trip as planned, the check at the real ones and with the cabin to warm
 * again, on a road 1.8 km longer. The roads between are SYNTHETIC.
 */
class AcceptedStopHoldsTest {
    /** Temperature, wind speed and direction, rain by hour of the evening from 19 h, in the middle of the way left. */
    private class Trip(val soc: Double, val ratio: Double, val minutesDriven: Double, val hours: List<List<Double>>)

    private val first = Trip(
        69.0,
        1.1568,
        17.7,
        listOf(
            listOf(9.4, 6.0, 226.1, 0.2),
            listOf(9.7, 6.4, 225.4, 0.0),
            listOf(9.7, 7.1, 227.6, 0.0),
        ),
    )
    private val second = Trip(
        70.0,
        1.1755,
        18.2,
        listOf(
            listOf(10.1, 6.3, 218.9, 0.0),
            listOf(9.9, 6.8, 222.5, 0.0),
            listOf(10.0, 6.8, 225.8, 0.0),
        ),
    )

    private val prefs = PlannerPreferences()
    private val nineteen = 19 * HOUR_MS

    /** Real time after the charge; the trip as planned would only be there more than an hour later. */
    private val now = nineteen + 14 * MINUTE_MS

    private fun estimator(trip: Trip): EnergyConsumptionEstimator {
        val points = trip.hours.mapIndexed { i, h ->
            WeatherPoint(LAT, LON, nineteen + i * HOUR_MS, h[0], h[1], h[2], h[3], nineteen)
        }
        val start = now - (trip.minutesDriven * MINUTE_MS).toLong()
        val env = EnergyEnvironment(weather = WeatherField(points, now), departureMs = start, cabinCold = false)
        return EnergyFixtures.physics(env = env).withTripRatio(trip.ratio)
    }

    /** The way left, south-west by motorway; [moreKm] of streets just before the kilometre [at]. */
    private fun wayLeft(startS: Double, moreKm: Double = 0.0, at: Double = 0.0): List<RouteSegment> {
        var s = startS
        var km = 0.0
        val out = ArrayList<RouteSegment>()
        fun add(length: Double, speed: Double) {
            out += RouteSegment(length, speed, startS = s, lat = LAT, lon = LON, headingDeg = 235.0)
            s += length / speed * 3600
        }
        while (km < LEFT_KM - 1e-9) {
            val step = minOf(1.0, LEFT_KM - km)
            if (moreKm > 0 && km <= at && at < km + step) add(moreKm, 50.0)
            add(step, if (km < 6 || km > 95) 60.0 else 112.0)
            km += step
        }
        return out
    }

    private fun proposed(
        trip: Trip,
        stations: List<StationOnRoute>,
        estimator: EnergyConsumptionEstimator,
    ): ChargeStop {
        val route = listOf(RouteSegment(DRIVEN_KM, 104.0, startS = 0.0, lat = LAT, lon = LON)) +
            wayLeft(DRIVEN_KM / 104.0 * 3600)
        val replan = ChargeReplanner(EVRoutePlanner(E208, estimator))
            .replan(route, DRIVEN_KM, trip.soc, stations, emptyList(), prefs)
        return (replan as Replan.NewStops).plan.stops.single()
    }

    private fun checked(trip: Trip, stop: ChargeStop, moreKm: Double, e: EnergyConsumptionEstimator): PlanCheckResult {
        val km = stop.stationOnRoute.routeKm - DRIVEN_KM
        val route = wayLeft(0.0, moreKm, km - 0.5)
        return PlanCheck.run(route, listOf(km + moreKm), listOf(stop), trip.soc, E208, e, prefs)
    }

    private fun station(km: Double) = StationOnRoute(
        ChargingStation("s$km", "S", LAT, LON, 150.0, setOf(Connector.CCS), source = "t"),
        DRIVEN_KM + km,
        0.0,
    )

    private val everyFewKm = (20..100 step 5).map { station(it + 0.7) }

    @Test
    fun theProposalAndTheCheckCountTheSame() {
        for (trip in listOf(first, second)) {
            val e = estimator(trip).goingOnAt(now)
            val stop = proposed(trip, everyFewKm, e)
            val leg = checked(trip, stop, 0.0, e).legs.first()
            assertTrue("same level", abs(stop.arrivalSocPercent - leg.socArrival) < 1.0)
            // As the trip was planned: other hours, so another level at the same charger.
            val late = checked(trip, stop, 0.0, estimator(trip)).legs.first()
            assertEquals(leg.socArrival, late.socArrival, 1.0)
        }
    }

    @Test
    fun theChargerAcceptedHoldsOnTheRoadReallyBuilt() {
        for (trip in listOf(first, second)) {
            val e = estimator(trip).goingOnAt(now)
            val stop = proposed(trip, everyFewKm, e)
            for (more in listOf(0.0, 1.0, REAL_MORE_KM)) {
                val check = checked(trip, stop, more, e)
                assertTrue("${trip.soc} %, $more km: ${check.shortfallPercent}", TripPreparation.holds(check))
            }
        }
    }

    /** Whatever the level, never one of the last chargers within reach when an earlier one costs no more stops. */
    @Test
    fun noLevelProposesAChargerTheCheckRefuses() {
        val e = estimator(second).goingOnAt(now)
        for (level in 50..75) {
            val trip = Trip(level.toDouble(), second.ratio, second.minutesDriven, second.hours)
            val stop = proposed(trip, everyFewKm, e)
            val check = checked(trip, stop, REAL_MORE_KM, e)
            assertTrue("$level %: ${check.shortfallPercent} short", TripPreparation.holds(check))
        }
    }

    /** The only charger within reach is still proposed, at its very limit. */
    @Test
    fun theOnlyChargerIsStillProposed() {
        val e = estimator(second).goingOnAt(now)
        val limit = (20..100).last { km ->
            val replan = ChargeReplanner(EVRoutePlanner(E208, e)).replan(
                listOf(RouteSegment(DRIVEN_KM, 104.0, startS = 0.0, lat = LAT, lon = LON)) + wayLeft(5400.0),
                DRIVEN_KM,
                60.0,
                listOf(station(km.toDouble())),
                emptyList(),
                prefs,
            )
            replan is Replan.NewStops
        }
        val trip = Trip(60.0, second.ratio, second.minutesDriven, second.hours)
        assertEquals(
            DRIVEN_KM + limit,
            proposed(trip, listOf(station(limit.toDouble())), e).stationOnRoute.routeKm,
            1e-6,
        )
    }

    private companion object {
        const val LAT = 49.25
        const val LON = 0.15
        const val HOUR_MS = 3_600_000L
        const val MINUTE_MS = 60_000L
        const val DRIVEN_KM = 155.5
        const val LEFT_KM = 104.1

        /** 105.9 km built through the charger for 104.1 left on the route. */
        const val REAL_MORE_KM = 1.8
    }
}
