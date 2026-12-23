package fr.hexoria.volt.ev.energy

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * No trip of the corpus may get worse on any of the four figures (`reference.csv`). When a change improves some, or
 * trades one for another on purpose, the new reference is printed by the failure and goes with that change.
 */
class EnergyCorpusTest {
    private fun current() = EnergyCorpus.trips().flatMap { trip ->
        EnergyCorpus.READINGS.map { (name, reading) -> Triple(trip.name, name, EnergyCorpus.scores(trip, reading)) }
    }

    @Test
    fun noTripGetsWorse() {
        val reference = EnergyCorpus.text("reference.csv").associate { c ->
            (c[0] to c[1]) to EnergyCorpus.Scores(c[2].toDouble(), c[3].toDouble(), c[4].toDouble(), c[5].toDouble())
        }
        val now = current()
        val table = now.joinToString("\n", "\n") { (trip, reading, scores) -> "$trip,$reading,$scores" }
        now.forEach { (trip, reading, s) ->
            val known = reference[trip to reading]
            assertTrue("$trip $reading has no reference$table", known != null)
            if (known == null) return@forEach
            assertTrue("$trip $reading, first arrival$table", abs(s.initial) <= abs(known.initial) + TOLERANCE)
            assertTrue("$trip $reading, on the way$table", s.inTrip <= known.inTrip + TOLERANCE)
            assertTrue("$trip $reading, stability$table", s.instability <= known.instability + STABILITY_TOLERANCE)
            assertTrue("$trip $reading, extra use$table", s.detection >= known.detection - TOLERANCE)
        }
    }

    /**
     * A steady display never hides a real loss of range: at half way most of what is burnt already shows. Under 2 kWh
     * that loss is half a point, less than what the display keeps still on purpose ([SteadyArrival]).
     */
    @Test
    fun aRealExtraConsumptionShowsOnEveryTrip() {
        val long = EnergyCorpus.trips().filter { it.rows.first().remaining >= 2 }.map { it.name }
        assertEquals(4, long.size)
        current().filter { it.first in long }.forEach { (trip, reading, s) ->
            assertTrue(
                "$trip $reading ${s.detection}",
                s.detection > 0.4,
            )
        }
    }

    /** With the level read finely, at half way most of what is still to come shows too, not only what is burnt. */
    @Test
    fun aFineLevelAnnouncesMostOfTheExtraStillToCome() {
        val seen = current().filter { it.second == "fine" }.map { it.third.detection }
        assertTrue("$seen", seen.average() > 0.85)
    }

    /** The doubt on an unknown car, and what the trips of this one teach, must both keep the trips right. */
    @Test
    fun aCarWithAPerfectGaugeIsNotJudgedLikeThisOne() {
        val perfect = List(GaugeBehaviour.MAX_TRIPS) { GaugeTrip(0.0, 0.46, 0.1, 10.0) }
        val trusted = EnergyCorpus.Reading(gauge = GaugeBehaviour(perfect))
        val doubted = EnergyCorpus.Reading()
        // The gauge of trip c lags: trusting it wholly makes the arrival wander, which is why each car has its own.
        val c = EnergyCorpus.trips().first { it.name == "c" }
        assertTrue(EnergyCorpus.scores(c, trusted).instability > EnergyCorpus.scores(c, doubted).instability)
    }

    @Test
    fun theGaugeOfThisCarIsLearnedOnItsOwnTrips() {
        val learned = EnergyCorpus.trips().mapNotNull { trip ->
            val watch = GaugeWatch()
            trip.rows.forEach { watch.observe(it.level, (it.s * 1000).toLong(), ObservedEnergy(it.meter, 1.0, 0.0)) }
            watch.finish()
        }
        // Trip a is too short to judge a gauge.
        assertEquals(4, learned.size)
        assertTrue(learned.all { it.hiddenPoints in 0.5..1.5 })
        assertEquals(1.0, learned.fold(GaugeBehaviour()) { known, trip -> known.plus(trip) }.lagPoints, 0.05)
    }

    /** The repository is public: a real series would print the road it was driven on (`public_trip.py` makes these). */
    @Test
    fun everyTripFollowsTheSameMadeUpRoad() {
        val shares = EnergyCorpus.trips().map { trip ->
            val first = trip.rows.first()
            assertEquals(0.0, first.level % LEVEL_STEP, 0.0)
            assertEquals(0.0, trip.rows.last().s % DURATION_STEP_S, 0.0)
            // Route changes left out, every trip has used the same share of its energy at the same share of its time.
            val used = trip.rows.zipWithNext { a, b -> if (b.newRoute) null else a.remaining - b.remaining }
            val total = used.filterNotNull().sum()
            List(TENTHS) { k -> used.take(used.size * k / TENTHS).filterNotNull().sum() / total }
        }
        shares.forEach { trip ->
            trip.zip(shares.first()).forEach { (a, b) -> assertEquals(b, a, SAME_ROAD) }
        }
    }

    private companion object {
        const val LEVEL_STEP = 10.0
        const val DURATION_STEP_S = 300.0
        const val TENTHS = 10
        const val SAME_ROAD = 0.03
        const val TOLERANCE = 0.1
        const val STABILITY_TOLERANCE = 0.5
    }
}
