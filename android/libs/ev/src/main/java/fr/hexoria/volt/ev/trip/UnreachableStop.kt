package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ChargeStop

/**
 * The router could not build the route through the planned chargers (D4 of the planner audit: with « sans
 * autoroute », a charger reached only from a motorway makes the whole trip fail). Rather than giving up, VoltNav
 * leaves one charger out and plans again, a few times at most ([TripPreparation.leaveOutUnreachable]).
 *
 * The router does not say which point it could not reach, so the most suspect one goes first: the charger the most
 * routes refused for this trip went through (Amiens to Annecy without motorways: four plans in a row kept the same
 * unreachable first charger), then the charger farthest from the route as the planner estimated it (off the roads the
 * route takes, it is the one most likely to need other roads), the later one on equal estimates. The driver's own
 * stops and the chargers they chose are never left out.
 */
object UnreachableStop {
    /** Index in [stops] of the charger to leave out, or null when every stop is the driver's. */
    @JvmStatic
    fun suspect(stops: List<ChargeStop>, refused: RefusedRoutes, isDriverStop: (ChargeStop) -> Boolean): Int? =
        stops.indices
            .filterNot { isDriverStop(stops[it]) }
            .maxWithOrNull(
                compareBy<Int> { refused.through(stops[it].stationOnRoute.station.id) }
                    .thenBy { stops[it].stationOnRoute.detourKm }
                    .thenBy { it },
            )
}
