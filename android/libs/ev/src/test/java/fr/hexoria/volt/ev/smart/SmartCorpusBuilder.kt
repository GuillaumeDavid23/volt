package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.ChargerDoubt
import fr.hexoria.volt.ev.GridStationIndex
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.garage.TollClass
import fr.hexoria.volt.ev.toll.TollClock
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.toll.TollPricer
import fr.hexoria.volt.ev.toll.TollTariffFile
import java.io.File
import java.util.Locale
import java.util.zip.GZIPOutputStream
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Writes [SmartCorpus] from the dumps of `volt_routing_bench --variants_dir`. Run by hand only:
 *
 *     export VOLT_SMART_DUMPS=<dir with planner.tsv, var/ and var2/>
 *     ./gradlew :libs:ev:testDebugUnitTest --tests '*SmartCorpusBuilder'
 */
class SmartCorpusBuilder {
    private val assets = File("../../app/src/main/assets/volt")

    private class Dump(val etaS: Double, val tollM: Double, val profile: DoubleArray, val kinds: IntArray)

    @Test
    fun write() {
        val folder = System.getenv("VOLT_SMART_DUMPS")?.let(::File)
        assumeTrue(folder != null)
        val index = GridStationIndex(
            File(assets, "irve_stations.pack").inputStream().use { IrvePack.readGzip(it) }.stations,
        )
        val pricer = TollPricer(checkNotNull(TollTariffFile.parse(File(assets, "toll_tariffs.json").readText())))
        val out = File("src/test/resources/smart").apply { mkdirs() }
        GZIPOutputStream(File(out, "corpus.tsv.gz").outputStream()).bufferedWriter().use { w ->
            for (line in File(folder, "planner.tsv").readLines().filterNot { it.startsWith("#") || it.isBlank() }) {
                val (id, category) = line.split('\t')
                val routes = LinkedHashMap<String, Pair<Dump, Boolean>>()
                // The app's own routes first, then those another profile or « no toll » would add.
                for (name in listOf(
                    "fast_$id",
                    "fast_${id}_notoll",
                    "economic_$id",
                    "comfort_$id",
                    "intelligent_$id",
                )) {
                    // var2: the long trips again, with the toll-free route the 6.3 asks for.
                    val dumps = if (File(folder, "var2/${name}_0.tsv").exists()) "var2" else "var"
                    for (n in 0..MAX_ROUTES) {
                        val file = File(folder, "$dumps/${name}_$n.tsv").takeIf { it.exists() } ?: continue
                        val dump = read(file)
                        val key = "%.0f %.0f".format(
                            Locale.ROOT,
                            dump.etaS / 5,
                            dump.profile[dump.profile.size - 3] / 50,
                        )
                        routes.putIfAbsent(key, dump to (name == "fast_$id"))
                    }
                }
                if (routes.isEmpty()) continue
                w.appendLine("T\t$id\t$category")
                routes.values.forEach { (dump, offered) -> w.append(text(dump, offered, index, pricer)) }
            }
        }
    }

    private fun read(file: File): Dump {
        val lines = file.readLines()
        val head = lines.first().split('\t')
        val points = lines.drop(1).map { it.split('\t') }
        return Dump(
            head[1].toDouble(),
            head[3].toDouble(),
            points.flatMap { p -> (0..4).map { p[it].toDoubleOrNull() ?: Double.NaN } }.toDoubleArray(),
            points.flatMap { p -> listOf(p[5].toInt(), p[6].toInt()) }.toIntArray(),
        )
    }

    private fun text(d: Dump, offered: Boolean, index: GridStationIndex, pricer: TollPricer): String {
        val corridor = checkNotNull(RouteCorridor.fromFlat(d.profile))
        val points = (0 until d.profile.size / 5).map { i ->
            RoutePoint(d.profile[i * 5], d.profile[i * 5 + 1], d.profile[i * 5 + 2], d.profile[i * 5 + 3])
        }
        val tolled = d.tollM > 200
        // A Tuesday in spring, in the middle of the day: the normal price of every grid.
        val toll = if (tolled) {
            pricer.estimate(points, true, TollClass.CLASS_1, DEPART_MS) { TollClock.at(DEPART_MS, it) }
        } else {
            TollEstimate.NoToll
        }
        val roads = checkNotNull(RoadFigures.of(d.profile, d.kinds)) { "Unknown roads" }
        val motorway = checkNotNull(SpeedStudy.motorwayOf(corridor.segments, d.profile, d.kinds))
        return buildString {
            val head = listOf(
                if (offered) "1" else "0",
                n(corridor.lengthKm),
                n(d.etaS),
                n(d.tollM / 1000),
                (toll as? TollEstimate.Priced)?.let { n(it.eur) } ?: if (tolled) "?" else "-",
                n(roads.motorwayKm),
                n(roads.mainKm),
                n(roads.countryKm),
                n(roads.minorKm),
                roads.turns,
                roads.uTurns,
            )
            appendLine("R\t" + head.joinToString("\t"))
            corridor.segments.forEachIndexed { i, s ->
                val heading = if (s.headingDeg.isFinite()) "%.0f".format(Locale.ROOT, s.headingDeg) else ""
                val row = listOf(n(s.lengthKm), n(s.speedKmh), n(s.elevationDeltaM), heading, if (motorway[i]) 1 else 0)
                appendLine("S\t" + row.joinToString("\t"))
            }
            corridor.stationsAlong(index).filter { usable(it) }.forEach { appendLine("C\t" + row(it)) }
        }
    }

    /** The planner never takes the others: too slow, or in doubt while there are so many sure ones. */
    private fun usable(s: StationOnRoute) =
        s.station.maxPowerKw >= 40 && s.station.doubts.none { it in ChargerDoubt.entries } && s.detourKm < 6

    private fun row(s: StationOnRoute): String = listOf(
        s.station.id,
        n(s.station.maxPowerKw),
        s.station.connectors.joinToString(","),
        s.station.pointCount ?: "",
        s.station.network.orEmpty(),
        s.station.pricing.orEmpty(),
        s.station.hours.orEmpty(),
        n(s.routeKm),
        n(s.detourKm),
        if (s.farSide) 1 else 0,
        if (s.nearFastRoad) 1 else 0,
    ).joinToString("\t") { it.toString().replace(Regex("[\t\n\r]"), " ") }

    private fun n(v: Double) = "%.2f".format(Locale.ROOT, v).trimEnd('0').trimEnd('.')

    private companion object {
        const val MAX_ROUTES = 5

        /** 13/04/2027 12:00 UTC. */
        const val DEPART_MS = 1_807_617_600_000L
    }
}
