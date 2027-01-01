package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import java.io.File
import java.util.Locale
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Tables of docs/volt/BENCHMARK_PLANIFICATEUR.md: `VOLT_SMART_REPORT=<file>` writes them. */
class SmartReportTest {
    @Test
    fun write() {
        val out = System.getenv("VOLT_SMART_REPORT")?.let(::File)
        assumeTrue(out != null)
        out!!.writeText(
            buildString {
                for (trip in SmartCorpus.trips) {
                    appendLine("## ${trip.id}")
                    for (car in listOf(SmartCars.E208, SmartCars.MODEL_3)) {
                        val study = SmartCars.electricStudy(car, 80.0)
                        section(car.displayName, trip.routes.map { it to study.study(it.road).figures })
                    }
                    val study = SmartCars.fuelStudy(SmartCars.PETROL)
                    section("essence", trip.routes.map { it to study.study(it.road).figures })
                }
            },
        )
    }

    private fun StringBuilder.section(car: String, routes: List<Pair<SmartCorpus.Route, RouteFigures>>) {
        appendLine("- $car")
        for ((r, f) in routes) {
            val total = (f.money.total as? Money.Known)?.eur
            appendLine(
                "    %d%s %4.0f min %5.0f km %s€ (péage %s) %d arrêts, petites %.1f arr %s %s".format(
                    Locale.ROOT,
                    f.id.variant,
                    if (r.offered) "*" else " ",
                    f.totalS / 60,
                    f.distanceKm,
                    total?.let { "%.2f".format(Locale.ROOT, it) } ?: "?",
                    (f.money.toll.money as? Money.Known)?.eur ?: "?",
                    f.stopCount,
                    f.roads?.minorKm,
                    f.option.arrivalSocPercent?.toInt(),
                    f.option.energy,
                ),
            )
        }
        policies(car, routes)
    }

    private fun StringBuilder.policies(car: String, routes: List<Pair<SmartCorpus.Route, RouteFigures>>) {
        appendLine("    POLITIQUE $car")
        for (style in TripStyle.entries) {
            val given = routes.filter { it.first.offered }.map { it.second }
            val advice = TripAdvisor(style).advise(given, engineChoice = given.first().id)
            val r = advice.recommended?.route ?: continue
            val saved = r.money.savedOn(given.first().money)
            appendLine(
                "    @ %-8s route %d, %+.0f min, %+.2f euros (doute %.2f), %d cartes".format(
                    Locale.ROOT,
                    style,
                    r.id.variant,
                    (r.totalS - given.first().totalS) / 60,
                    -(saved?.eur ?: Double.NaN),
                    saved?.doubtEur ?: Double.NaN,
                    advice.cards.size,
                ),
            )
        }
        for (style in TripStyle.entries) {
            for (all in listOf(false, true)) {
                val given = routes.filter { all || it.first.offered }.map { it.second }
                val advice = TripAdvisor(style).advise(given, engineChoice = given.first().id)
                append("    $style${if (all) "+" else ""}: ")
                appendLine(advice.cards.joinToString(" | ") { "${it.id.variant} ${it.roles} ${it.headline}" })
            }
        }
    }
}
