package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.EconomyCandidate
import fr.hexoria.volt.ev.routing.EconomyChoice
import java.io.File
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The tables of docs/volt/BENCHMARK_PLANIFICATEUR.md: `VOLT_SMART_BENCHMARK=<file>` writes them. */
class SmartBenchmarkTest {
    @Test
    fun write() {
        val out = System.getenv("VOLT_SMART_BENCHMARK")?.let(::File)
        assumeTrue(out != null)
        val cars = listOf<Pair<String, (RoadChoice) -> RouteFigures>>(
            "e-208, 80 %" to { r -> SmartCars.electricStudy(SmartCars.E208, 80.0).study(r).figures },
            "Model 3, 80 %" to { r -> SmartCars.electricStudy(SmartCars.MODEL_3, 80.0).study(r).figures },
            "essence" to { r -> SmartCars.fuelStudy(SmartCars.PETROL).study(r).figures },
        )
        out!!.writeText(cars.joinToString("\n") { (name, work) -> table(name, work) } + "\n" + times())
    }

    private fun table(car: String, work: (RoadChoice) -> RouteFigures) = buildString {
        appendLine("### $car\n")
        appendLine("| Trajet | Moteur | Économique 6.2 | Intelligent 6.3 | Économique 6.3 | Cartes |")
        appendLine("|---|---|---|---|---|---|")
        for (trip in SmartCorpus.trips) {
            val routes = trip.offered.map { work(it.road) }
            val first = routes.first()
            val advice = TripAdvisor(TripStyle.SMART).advise(routes, first.id)
            val thrifty = TripAdvisor(TripStyle.ECONOMY).advise(routes, first.id).recommended?.route
            val cells = listOf(
                trip.id,
                "${(first.totalS / S).toInt()} min, ${eur(first)}",
                against(routes[EconomyChoice.pick(routes.map(::candidate), 0)], first),
                advice.recommended?.route?.let { against(it, first) } ?: "aucun trajet possible",
                thrifty?.let { against(it, first) } ?: "aucun trajet possible",
                "${advice.cards.size}",
            )
            appendLine(cells.joinToString(" | ", "| ", " |"))
        }
    }

    private fun candidate(r: RouteFigures) = EconomyCandidate(
        r.totalS,
        r.distanceKm,
        r.consumedKwh ?: r.liters ?: 0.0,
        r.money.energyUsed,
        r.roads?.minorKm,
        r.option.tolledKm(),
        r.roads?.uTurns ?: 0,
    )

    private fun fr.hexoria.volt.ev.trip.TripOption.tolledKm() =
        (toll as? fr.hexoria.volt.ev.routing.TollInfo.Tolled)?.tolledKm ?: 0.0

    private fun against(r: RouteFigures, first: RouteFigures): String {
        if (r.id == first.id) return "le même"
        val saved = r.money.savedOn(first.money)?.eur
        return "%+d min, %s".format(
            Locale.FRANCE,
            Math.round((r.totalS - first.totalS) / S),
            saved?.let { "%+.2f €".format(Locale.FRANCE, -it) } ?: "prix inconnu",
        )
    }

    private fun eur(r: RouteFigures) =
        (r.money.total as? Money.Known)?.let { "%.2f €".format(Locale.FRANCE, it.eur) } ?: "prix inconnu"

    private fun times() = buildString {
        appendLine("### Temps de calcul\n")
        appendLine("| Étape | Médiane | Pire trajet |")
        appendLine("|---|---|---|")
        val study = SmartCars.electricStudy(SmartCars.E208, 80.0)
        val steps = listOf<Pair<String, (SmartCorpus.Trip) -> () -> Any>>(
            "Étudier un itinéraire (recharges, énergie, coût)" to { t -> { study.study(t.offered.first().road) } },
            "Classer les itinéraires et écrire les cartes" to { t ->
                val routes = t.offered.map { study.study(it.road).figures }
                ({ TripAdvisor().advise(routes, routes.first().id) })
            },
            "Autres façons de recharger" to { t ->
                val road = t.offered.first().road
                val planned = study.study(road)
                ({ ChargeStrategies(study).compare(road, planned) })
            },
            "Vitesses 110 et 120 km/h" to { t ->
                val r = t.offered.first()
                val planned = study.study(r.road).figures
                val work = SpeedStudy { s, eta -> study.study(r.road, segments = s, etaS = eta).figures }
                ({ work.compare(r.road.segments, r.motorway, r.road.variant.facts.totalTimeS, planned) })
            },
        )
        for ((name, step) in steps) {
            val ms = SmartCorpus.trips.map { t ->
                val run = step(t)
                (0 until RUNS).minOf { System.nanoTime().let { t0 -> run().let { System.nanoTime() - t0 } } } / NS
            }.sorted()
            appendLine("| %s | %.1f ms | %.1f ms |".format(Locale.FRANCE, name, ms[ms.size / 2], ms.last()))
        }
    }

    private companion object {
        const val S = 60.0
        const val NS = 1e6
        const val RUNS = 3
    }
}
