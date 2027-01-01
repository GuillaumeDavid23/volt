package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.TripOptionId
import java.util.zip.GZIPInputStream

/**
 * Routes VoltNav's own router finds between public places of France (docs/volt/BENCHMARK_PLANIFICATEUR.md), cut as the
 * app cuts them, with the chargers of the bundled pack along them and the tolls of the bundled grids. Written by
 * [SmartCorpusBuilder]; no position is kept, only what the planner reads.
 */
object SmartCorpus {
    /** One route: [road] as the app gives it to the planner, and which segments are motorway. */
    class Route(val road: RoadChoice, val motorway: List<Boolean>, val offered: Boolean)

    /** One trip. The routes the app of the 6.2 offers are [Route.offered]; the first one is the router's choice. */
    class Trip(val id: String, val category: String, val routes: List<Route>) {
        val offered: List<Route> get() = routes.filter { it.offered }
    }

    val trips: List<Trip> by lazy {
        val stream = checkNotNull(javaClass.getResourceAsStream("/smart/corpus.tsv.gz")) { "No corpus" }
        GZIPInputStream(stream).bufferedReader().useLines { read(it) }
    }

    fun trip(id: String): Trip = trips.first { it.id == id }

    private fun read(lines: Sequence<String>): List<Trip> {
        val trips = mutableListOf<Trip>()
        var id = ""
        var category = ""
        val routes = mutableListOf<Route>()
        var head: List<String> = emptyList()
        val segments = mutableListOf<RouteSegment>()
        val motorway = mutableListOf<Boolean>()
        val stations = mutableListOf<StationOnRoute>()

        fun closeRoute() {
            if (head.isEmpty()) return
            routes += route(routes.size, head, segments.toList(), stations.toList(), motorway.toList())
            head = emptyList()
            segments.clear()
            motorway.clear()
            stations.clear()
        }

        fun closeTrip() {
            closeRoute()
            if (routes.isNotEmpty()) trips += Trip(id, category, routes.toList())
            routes.clear()
        }
        var startS = 0.0
        for (line in lines) {
            val f = line.split('\t')
            when (f[0]) {
                "T" -> {
                    closeTrip()
                    id = f[1]
                    category = f[2]
                }

                "R" -> {
                    closeRoute()
                    head = f
                    startS = 0.0
                }

                "S" -> {
                    val km = f[1].toDouble()
                    val kmh = f[2].toDouble()
                    val heading = f[4].toDoubleOrNull() ?: Double.NaN
                    // One place for all: the weather of a scenario is the same everywhere.
                    segments += RouteSegment(km, kmh, f[3].toDouble(), heading, startS, WEATHER_LAT, WEATHER_LON)
                    motorway += f[5] == "1"
                    startS += km / kmh * 3600
                }

                "C" -> stations += station(f)
            }
        }
        closeTrip()
        return trips
    }

    private fun route(
        index: Int,
        f: List<String>,
        segments: List<RouteSegment>,
        stations: List<StationOnRoute>,
        motorway: List<Boolean>,
    ): Route {
        val roads = RoadFigures(
            motorwayKm = f[6].toDouble(),
            mainKm = f[7].toDouble(),
            countryKm = f[8].toDouble(),
            minorKm = f[9].toDouble(),
            turns = f[10].toInt(),
            uTurns = f[11].toInt(),
        )
        val toll = f[5].toDoubleOrNull()?.let { TollEstimate.Priced(it, listOf("published grids")) }
        val facts = RouteFacts(f[2].toDouble(), f[3].toDouble(), f[4].toDouble())
        val variant = RouteVariant(index == 0, facts, roads.motorwayKm)
        val road = RoadChoice(TripOptionId(1, index), variant, segments, stations, roads, toll)
        return Route(road, motorway, f[1] == "1")
    }

    private fun station(f: List<String>) = StationOnRoute(
        ChargingStation(
            id = f[1],
            name = f[1],
            lat = WEATHER_LAT,
            lon = WEATHER_LON,
            maxPowerKw = f[2].toDouble(),
            connectors = f[3].split(',').filter { it.isNotEmpty() }.map(Connector::valueOf).toSet(),
            pointCount = f[4].toIntOrNull(),
            network = f[5].ifEmpty { null },
            pricing = f[6].ifEmpty { null },
            source = "IRVE",
            hours = f[7].ifEmpty { null },
        ),
        routeKm = f[8].toDouble(),
        detourKm = f[9].toDouble(),
        farSide = f[10] == "1",
        nearFastRoad = f[11] == "1",
    )

    const val WEATHER_LAT = 48.0
    const val WEATHER_LON = 2.0
}
