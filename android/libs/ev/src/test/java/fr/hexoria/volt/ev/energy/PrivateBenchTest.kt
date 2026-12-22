package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.range.FuelSample
import fr.hexoria.volt.ev.range.LearnedFuel
import java.io.File
import org.junit.Assume.assumeNotNull
import org.junit.Test

/**
 * The real trips, in a folder outside the repository that `tools/volt/energy_bench/bench.py` fills, reads back and
 * deletes. Skipped without it. The scores of each trip go to that folder only: nothing about a trip is printed, and a
 * failure names none.
 */
class PrivateBenchTest {
    @Test
    fun scoreThePrivateTrips() {
        val folder = System.getenv("VOLT_PRIVATE_CORPUS")?.let(::File)
        assumeNotNull(folder)
        val text = { file: String ->
            File(folder, file).takeIf { it.exists() }?.readLines().orEmpty().drop(1).filter { it.isNotEmpty() }
                .map { it.split(",") }
        }
        val battery = EnergyCorpus.trips(text).flatMap { trip ->
            EnergyCorpus.READINGS.map { (reading, how) -> "${trip.name},$reading,${EnergyCorpus.scores(trip, how)}" }
        }
        File(folder, "scores.csv").writeText(battery.joinToString("\n", "$BATTERY\n", "\n"))
        File(folder, "fuel-scores.csv").writeText(fuel(text("fuel.csv")).joinToString("\n", "$FUEL\n", "\n"))
    }

    /** Litres announced at departure against litres burnt, by the model alone then with what that car's trips taught. */
    private fun fuel(trips: List<List<String>>): List<String> {
        val learned = HashMap<String, LearnedFuel>()
        return trips.map { (trip, car, learns, km, modelLiters, usedLiters) ->
            val known = learned[car] ?: LearnedFuel()
            val model = modelLiters.toDouble()
            val used = usedLiters.toDouble()
            // A plug-in hybrid never teaches: its electric share would pass for a frugal engine.
            if (learns == "1") learned[car] = known.plus(FuelSample(km.toDouble(), used, model))
            "$trip,${error(model, used)},${error(model * known.effectiveFactor, used)}"
        }
    }

    private fun error(announced: Double, used: Double) = (announced / used - 1) * PERCENT

    private operator fun <T> List<T>.component6() = this[5]

    private companion object {
        const val BATTERY = "trip,reading,initial,in_trip,instability,detection"
        const val FUEL = "trip,model_error_pct,learned_error_pct"
        const val PERCENT = 100.0
    }
}
