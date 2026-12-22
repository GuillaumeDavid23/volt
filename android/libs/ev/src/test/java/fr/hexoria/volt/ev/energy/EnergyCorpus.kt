package fr.hexoria.volt.ev.energy

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor

/**
 * The permanent corpus of real trips (`energy-replay/`, format in its README): each trip is replayed and judged on four
 * figures kept apart, since improving one may spoil another.
 */
internal object EnergyCorpus {
    class Row(val s: Double, val remaining: Double, val level: Double, val meter: Double, val newRoute: Boolean)

    class Trip(val name: String, val vehicle: String, val kwhPerPoint: Double, val rows: List<Row>)

    /**
     * Points of battery, but for [detection].
     *
     * @param initial first arrival shown minus the real one: positive, the trip was announced too easy.
     * @param inTrip mean distance to the real arrival over the trip.
     * @param instability back and forth of the arrival shown, beyond going from its first to its last value.
     * @param detection share of a sudden real extra consumption of a quarter already in the arrival at half way: 0.5 is
     * the part already burnt, 1 the part still to come too.
     */
    class Scores(val initial: Double, val inTrip: Double, val instability: Double, val detection: Double) {
        override fun toString() = "%.2f,%.2f,%.2f,%.2f".format(Locale.ROOT, initial, inTrip, instability, detection)
    }

    /** What the car gives: [step] rounds the level down as a coarser gauge would show it (0: as read). */
    class Reading(val step: Double = 0.0, val meter: Boolean = false, val gauge: GaugeBehaviour = GaugeBehaviour())

    fun trips(): List<Trip> = text("index.csv").map { (name, vehicle, kwhPerPoint) ->
        Trip(
            name,
            vehicle,
            kwhPerPoint.toDouble(),
            text("trip-$name.csv").map { c ->
                Row(c[0].toDouble(), c[1].toDouble(), c[2].toDouble(), c[3].toDouble(), c[4] == "1")
            },
        )
    }

    fun text(file: String): List<List<String>> =
        checkNotNull(javaClass.getResource("/energy-replay/$file")).readText().trim().lines().drop(1).map {
            it.split(",")
        }

    fun scores(trip: Trip, reading: Reading = Reading()): Scores {
        val shown = shown(trip, reading, 1.0)
        val truth = arrival(trip, 1.0)
        val half = trip.rows.indexOfFirst { it.remaining < trip.rows.first().remaining / 2 }
        val seen = shown[half] - shown(trip, reading, EXTRA)[half]
        return Scores(
            initial = shown.first() - truth,
            inTrip = shown.sumOf { abs(it - truth) } / shown.size,
            instability = shown.zipWithNext { a, b -> abs(b - a) }.sum() - abs(shown.last() - shown.first()),
            detection = seen / (truth - arrival(trip, EXTRA)),
        )
    }

    /** Level at the destination: the last one read, less what was left to drive. */
    private fun arrival(trip: Trip, extra: Double) =
        level(trip, trip.rows.last(), extra) - trip.rows.last().remaining / trip.kwhPerPoint

    private fun level(trip: Trip, row: Row, extra: Double) =
        trip.rows.first().level.let { start -> start - (start - row.level) * extra }

    /** The arrival as the screens show it, with everything the car used multiplied by [extra]. */
    private fun shown(trip: Trip, reading: Reading, extra: Double): List<Double> {
        val energy = InTripEnergy(reservePercent = 15.0)
        energy.gauge = reading.gauge
        val steady = SteadyArrival()
        var counted = 0.0
        if (reading.meter) energy.meter = ObservedEnergySource { ObservedEnergy(counted, 1.0, 0.0) }
        return trip.rows.map { row ->
            if (row.newRoute) {
                energy.routeChanged()
                steady.reset()
            }
            counted = row.meter * extra
            val level = level(trip, row, extra)
            val read = if (reading.step > 0) floor(level / reading.step) * reading.step else level
            val now = checkNotNull(energy.observe(read, row.remaining, trip.kwhPerPoint, 0.0))
            steady.steady(now.centralArrivalSocPercent, now.prudentArrivalSocPercent).first
        }
    }

    private const val EXTRA = 1.25
}
