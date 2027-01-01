package fr.hexoria.volt.ev.toll

import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.garage.TollClass
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Toll of a whole route: the stations it goes through, found by their position, then the stretches of the published
 * grids that explain all of them. A station that no grid explains leaves the toll unknown, and so do two readings
 * with different prices: never a guess, never 0 €.
 */
class TollPricer(private val grid: TollGrid) {
    /** The car goes through [station], [timeS] after the start. */
    internal data class Passage(val station: Int, val timeS: Double)

    private val byCell: Map<Pair<Int, Int>, List<TollGrid.Gate>> = grid.gates.groupBy { cell(it.lat) to cell(it.lon) }

    /**
     * @param route the route's points, in driving order.
     * @param tolledInMap whether the map marks a road of the route as tolled; null when it says nothing.
     * @param tollClass null = unknown, so nothing can be priced.
     * @param momentAt the clock of a time after the start, for the tolls that change with it.
     */
    fun estimate(
        route: List<RoutePoint>,
        tolledInMap: Boolean?,
        tollClass: TollClass?,
        departMs: Long,
        momentAt: (timeS: Double) -> TollMoment?,
    ): TollEstimate {
        val visits = visits(route)
        // The car leaves at a ramp to charge and comes back by the same one: two passages, read as one otherwise.
        val twice = visits.fold(ArrayList<Visit>()) { kept, v ->
            kept.apply { if (lastOrNull()?.let { it.station == v.station && it.number == v.number } != true) add(v) }
        }.map { Passage(it.station, it.timeS) }
        val passages = twice.fold(ArrayList<Passage>()) { kept, p ->
            kept.apply { if (lastOrNull()?.station != p.station) add(p) }
        }
        return when {
            passages.isEmpty() -> TollEstimate.fromMap(tolledInMap)

            tollClass == null -> TollEstimate.Unknown(TollEstimate.NO_CLASS)

            else ->
                twice.takeIf { it.size > passages.size }
                    ?.let { explain(it, tollClass, departMs, momentAt) as? TollEstimate.Priced }
                    ?: explain(passages, tollClass, departMs, momentAt)
        }
    }

    /** One gate passed; [number] grows each time the car comes back to a ramp [station]. */
    private class Visit(val station: Int, val number: Int, val timeS: Double)

    /** The gates passed, in driving order. */
    private fun visits(route: List<RoutePoint>): List<Visit> {
        val nearest = LinkedHashMap<Pair<TollGrid.Gate, Int>, Pair<Double, Double>>()
        val lastSeen = HashMap<Int, Pair<Int, Double>>()
        for ((a, b) in route.zipWithNext()) {
            val perLon = M_PER_LAT * cos(a.lat * PI / HALF_TURN)
            val dx = (b.lon - a.lon) * perLon
            val dy = (b.lat - a.lat) * M_PER_LAT
            val length = hypot(dx, dy)
            if (length == 0.0) continue
            for (gate in gatesAround(a, b)) {
                val x = (gate.lon - a.lon) * perLon
                val y = (gate.lat - a.lat) * M_PER_LAT
                val t = ((x * dx + y * dy) / (length * length)).coerceIn(0.0, 1.0)
                val far = hypot(x - t * dx, y - t * dy)
                if (far > gate.toleranceM) continue
                val atM = a.distM + t * (b.distM - a.distM)
                val (number, seenM) = lastSeen[gate.station] ?: (0 to atM)
                val back = atM - seenM > BACK_M && grid.stations[gate.station].kind == TollStation.Kind.RAMP
                val visit = if (back) number + 1 else number
                lastSeen[gate.station] = visit to maxOf(atM, seenM)
                val best = nearest[gate to visit]
                if (best == null || far < best.first) {
                    nearest[gate to visit] = far to a.timeS + t * (b.timeS - a.timeS)
                }
            }
        }
        return nearest.entries.sortedBy { it.value.second }
            .map { (key, value) -> Visit(key.first.station, key.second, value.second) }
    }

    private fun gatesAround(a: RoutePoint, b: RoutePoint): List<TollGrid.Gate> {
        val rows = cell(minOf(a.lat, b.lat)) - 1..cell(maxOf(a.lat, b.lat)) + 1
        val columns = cell(minOf(a.lon, b.lon)) - 1..cell(maxOf(a.lon, b.lon)) + 1
        return rows.flatMap { row -> columns.flatMap { byCell[row to it].orEmpty() } }
    }

    private fun cell(degrees: Double): Int = floor(degrees * CELLS_PER_DEGREE).toInt()

    /** A reading of the first passages: [missing] of them unexplained, [units] tolls paid. */
    private data class Reading(
        val missing: List<Int> = emptyList(),
        val units: Int = 0,
        val eur: Double = 0.0,
        val sources: Set<String> = emptySet(),
        val varies: Boolean = false,
        val ambiguous: Boolean = false,
    ) {
        fun plus(price: TollGrid.Price) = copy(
            units = units + 1,
            eur = eur + price.eur,
            sources = sources + price.source,
            varies = varies || price.varies,
        )

        fun sameRank(o: Reading) = missing.size == o.missing.size && units == o.units
    }

    /**
     * Fewest unexplained stations, then fewest tolls: a published price from A to C is what the car pays even when
     * A to B and B to C are published too.
     */
    private fun explain(
        passages: List<Passage>,
        tollClass: TollClass,
        departMs: Long,
        momentAt: (Double) -> TollMoment?,
    ): TollEstimate {
        val best = arrayListOf(Reading())
        for (j in passages.indices) {
            val at = momentAt(passages[j].timeS)
            val open = grid.open(passages[j].station, tollClass, departMs, at)
            val readings = arrayListOf(
                if (open != null) best[j].plus(open) else best[j].run { copy(missing = missing + passages[j].station) },
            )
            // The car left the motorway at a ramp: no stretch goes on beyond it.
            val from = (0 until j).lastOrNull { kind(passages[it]) == TollStation.Kind.RAMP } ?: 0
            for (i in from until j) {
                val toll = grid.closed(passages[i].station, passages[j].station, tollClass, departMs, at) ?: continue
                readings += best[i].plus(toll)
                // The barrier that ended the stretch before also starts this one.
                if (i > 0 && kind(passages[i]) != TollStation.Kind.RAMP) readings += best[i + 1].plus(toll)
            }
            best += choose(readings)
        }
        return conclude(best.last(), passages.size)
    }

    private fun kind(p: Passage) = grid.stations[p.station].kind

    private fun choose(readings: List<Reading>): Reading {
        val first = readings.minWith(compareBy({ it.missing.size }, { it.units }))
        val twoPrices = readings.any { it.sameRank(first) && kotlin.math.abs(it.eur - first.eur) > HALF_CENT }
        return if (twoPrices) first.copy(ambiguous = true) else first
    }

    private fun conclude(r: Reading, passed: Int): TollEstimate = when {
        r.ambiguous || r.missing.size == passed -> TollEstimate.Unknown(TollEstimate.NO_TARIFF)
        r.missing.isNotEmpty() -> TollEstimate.Partial(r.eur, r.missing.map { grid.stations[it].name })
        else -> TollEstimate.Priced(r.eur, r.sources.toList(), r.varies)
    }

    private companion object {
        const val M_PER_LAT = 110_574.0
        const val HALF_TURN = 180.0
        const val CELLS_PER_DEGREE = 50.0
        const val HALF_CENT = 0.005

        /** Road driven between two passages at one ramp: its lanes are all within a few tens of metres. */
        const val BACK_M = 300.0
    }
}
