package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.routing.VehicleSize
import fr.hexoria.volt.ev.tables.RemoteNumber
import fr.hexoria.volt.ev.tables.RemoteSettings
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.text.Normalizer
import kotlin.math.roundToInt

/**
 * One vehicle of the open catalogue (`vehicle_catalog.json`, built by tools/volt/vehicle_catalog.py from OpenEV Data
 * and ADEME Car Labelling, format in docs/volt/VEHICLE_CATALOG.md). Null figures are unknown in the source.
 */
data class CatalogEntry(
    val id: String,
    val make: String,
    val model: String,
    val year: Int?,
    val variant: String?,
    val powertrain: Powertrain,
    val fuel: FuelType?,
    val kind: VehicleKind,
    val usableKwh: Double?,
    val maxAcKw: Double?,
    val maxDcKw: Double?,
    val wltpKm: Double?,
    val liters100km: Double?,
    val massKg: Double?,
    val heightMm: Double?,
    val source: String,
    /** Last year the source lists it, [year] being the first; null when it knows one year only. */
    val yearTo: Int? = null,
    /** [liters100km] was measured on the NEDC cycle, before WLTP: lower than what WLTP would say. */
    val nedc: Boolean = false,
    /** Mean consumption published for the car, when the source has no WLTP range. */
    val meanWhKm: Double? = null,
    val connectors: Set<Connector> = emptySet(),
    val dcCurve: ChargingCurve? = null,
    /** The source says the car has no fast charging socket, which is not the same as an unknown power. */
    val noDc: Boolean = false,
    /** Plug-in hybrid: official consumption on the battery and distance covered on it. */
    val electricWhKm: Double? = null,
    val electricRangeKm: Double? = null,
) {
    /** Name shown in lists and given to the garage vehicle: "Peugeot e-208 (2023)", "Renault Clio (2013-2015)". */
    val title: String get() = "$make $model" + (year?.let { " ($it${lastYear(it)})" } ?: "")

    private fun lastYear(first: Int) = yearTo?.takeIf { it != first }?.let { "-$it" }.orEmpty()

    /** Years between [wanted] and those the source lists, 0 when it is one of them; null when it gives no year. */
    fun yearsFrom(wanted: Int): Int? = year?.let { first ->
        val last = yearTo ?: first
        maxOf(first - wanted, wanted - last, 0)
    }
}

/** A search hit: a VoltNav profile with a known charging curve, or an open-catalogue entry. */
sealed interface CatalogChoice {
    val title: String

    data class Curated(val profile: VehicleProfile) : CatalogChoice {
        override val title: String get() = profile.displayName
    }

    data class Open(val entry: CatalogEntry) : CatalogChoice {
        override val title: String get() = entry.title
    }
}

/** Where figures of the catalogue come from, and under which licence. */
data class CatalogSource(val name: String, val licence: String, val url: String)

/**
 * The catalogue the driver picks a vehicle from. VoltNav's own profiles ([VehicleProfile.ALL], with charging curves)
 * come first; the open catalogue covers the rest. Its figures are third-party data ([Provenance.PROVIDER]) of uneven
 * quality: everything stays editable, and the charging curve and consumption are cautious estimates.
 */
class VehicleCatalog(
    val entries: List<CatalogEntry>,
    private val curated: List<VehicleProfile> = VehicleProfile.ALL,
    /** The sources to credit, as their licences require, shown in the add screen. */
    val sources: List<CatalogSource> = emptyList(),
) {
    private val keys = entries.map { normalize("${it.make} ${it.model} ${it.year ?: ""} ${it.variant ?: ""}") }
    private val curatedKeys = curated.map { normalize(it.displayName) }

    /**
     * Entries whose make, model, year and variant contain every word of [query] (accents, case and dashes ignored:
     * "e208", "e-208" and "E 208" all match). VoltNav profiles first, then the newest years. At most [limit].
     * When nothing matches, one wrong letter per word is accepted: keyboards "correct" model names ("kona" typed,
     * "Kong" written).
     */
    fun search(query: String, limit: Int = DEFAULT_LIMIT): List<CatalogChoice> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return curated.map { CatalogChoice.Curated(it) }.take(limit)
        fun contains(key: String, w: String) = key.contains(w) || key.replace(" ", "").contains(w)
        return choices(limit) { key, sold -> words.all { contains(key, it) || sold(it) } }.ifEmpty {
            choices(limit) { key, sold ->
                val keyWords = key.split(' ')
                words.all { w -> contains(key, w) || sold(w) || keyWords.any { oneLetterApart(w, it) } }
            }
        }
    }

    /** [matches] gets the words of a car and whether a word is a year it was sold: « kona 2026 » for a 2023+ car. */
    private fun choices(limit: Int, matches: (String, (String) -> Boolean) -> Boolean): List<CatalogChoice> {
        val own = curated.indices.filter { i ->
            matches(curatedKeys[i]) { w -> w.toIntOrNull()?.let { VehicleChooser.soldIn(curated[i], it) } == true }
        }.map { CatalogChoice.Curated(curated[it]) }
        val open = entries.indices.filter { i ->
            matches(keys[i]) { w -> w.toIntOrNull()?.let { entries[i].yearsFrom(it) } == 0 }
        }.map { CatalogChoice.Open(entries[it]) }
        return (own + open).take(limit)
    }

    companion object {
        const val FILE_NAME = "vehicle_catalog.json"
        const val VERSION = 1
        const val DEFAULT_LIMIT = 60

        /**
         * WLTP ranges are measured at low average speed: VoltNav's reference consumption is at 90 km/h. 1.2 brings the
         * catalogued cars close to the published highway figures of the profiles VoltNav checked by hand (e-208 160
         * Wh/km, Kona 141 Wh/km), on the cautious side.
         */
        private val wltpToReference get() = RemoteSettings.current.number(RemoteNumber.WLTP_TO_REFERENCE)

        @JvmStatic
        fun parse(json: String): VehicleCatalog {
            val root =
                runCatching { MiniJson.parseDoubles(json) }.getOrNull() as? Map<*, *>
                    ?: return VehicleCatalog(emptyList())
            if ((root["version"] as? Double)?.toInt() != VERSION) return VehicleCatalog(emptyList())
            val entries = (root["entries"] as? List<*>).orEmpty().mapNotNull { e ->
                (e as? Map<*, *>)?.let { runCatching { entry(it) }.getOrNull() }
            }
            val sources = (root["sources"] as? List<*>).orEmpty().mapNotNull { s ->
                (s as? Map<*, *>)?.let { CatalogSource("${it["name"]}", "${it["licence"]}", "${it["url"]}") }
            }
            return VehicleCatalog(entries, sources = sources)
        }

        private fun entry(m: Map<*, *>): CatalogEntry {
            fun d(key: String) = (m[key] as? Double)?.takeIf { it > 0 }
            return CatalogEntry(
                id = m["id"] as String,
                make = m["make"] as String,
                model = m["model"] as String,
                year = d("year")?.toInt(),
                variant = (m["variant"] as? String)?.takeIf { it.isNotBlank() },
                powertrain = Powertrain.valueOf(m["powertrain"] as String),
                fuel = (m["fuel"] as? String)?.let { FuelType.valueOf(it) },
                kind = (m["kind"] as? String)?.let { VehicleKind.valueOf(it) } ?: VehicleKind.CAR,
                usableKwh = d("usableKwh"),
                maxAcKw = d("maxAcKw"),
                maxDcKw = d("maxDcKw"),
                wltpKm = d("wltpKm"),
                liters100km = d("liters100km"),
                massKg = d("massKg"),
                heightMm = d("heightMm"),
                source = m["source"] as? String ?: "?",
                yearTo = d("yearTo")?.toInt(),
                nedc = m["cycle"] == "NEDC",
                meanWhKm = d("meanWhKm") ?: d("electricWhKm"),
                connectors = (m["connectors"] as? List<*>).orEmpty().map { Connector.valueOf(it as String) }.toSet(),
                dcCurve = (m["dcCurve"] as? List<*>)?.let(::curve),
                noDc = m["noDc"] == true,
                electricWhKm = d("electricWhKm"),
                electricRangeKm = d("electricRangeKm"),
            )
        }

        private fun curve(points: List<*>) = ChargingCurve(
            points.map { p ->
                val (soc, kw) = (p as List<*>).map { it as Double }
                soc to kw
            },
        )

        /** Lower case, no accents, every non-alphanumeric run turned into one space. */
        @JvmStatic
        fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

        /** One letter replaced, added or missing. Never on short words or on numbers: "208" is not "308". */
        internal fun oneLetterApart(a: String, b: String): Boolean {
            if (minOf(a.length, b.length) < MIN_TYPO_LETTERS || (a + b).any { it.isDigit() }) return false
            if (a.length < b.length) return oneLetterApart(b, a)
            val start = a.commonPrefixWith(b).length
            val rest = b.drop(if (a.length == b.length) start + 1 else start)
            return a != b && a.drop(start + 1) == rest
        }

        private const val MIN_TYPO_LETTERS = 4

        /**
         * Garage vehicle prefilled from [entry]. Catalogue figures are [Provenance.PROVIDER] with the source cited;
         * the consumption (from the WLTP range) and the charging curve (from the peak power) are estimates. [year] is
         * the one the driver chose, which the source may not list.
         */
        @JvmStatic
        @JvmOverloads
        fun toVehicle(entry: CatalogEntry, id: String, year: Int? = null): GarageVehicle {
            val source = sourceName(entry)
            fun <T : Any> provider(value: T) = Sourced(value, Provenance.PROVIDER, source)
            val battery = if (entry.powertrain.hasBattery) batteryOf(entry, source) else null
            val fuel = if (entry.powertrain.burnsFuel) {
                FuelSpec(
                    fuel = entry.fuel ?: FuelType.SP95_E10,
                    consumptionL100km = entry.liters100km?.let {
                        if (entry.nedc) fromNedc(it, entry, source) else provider(it)
                    },
                )
            } else {
                null
            }
            return GarageVehicle(
                id = id,
                name = if (year == null) entry.title else "${entry.make} ${entry.model} ($year)",
                powertrain = entry.powertrain,
                kind = entry.kind,
                make = entry.make,
                model = entry.model,
                year = year ?: entry.year,
                variant = entry.variant,
                catalogId = entry.id,
                battery = battery,
                fuel = fuel,
                massKg = entry.massKg?.let(::provider),
                size = VehicleSize(heightCm = entry.heightMm?.let { (it / MM_PER_CM).roundToInt() }),
            )
        }

        private fun sourceName(entry: CatalogEntry): String = when (entry.source) {
            "openev" -> "OpenEV Data, ${entry.id.removePrefix("openev:")}"
            "openev2020" -> "Open EV Data 2020"
            "ademe" -> "ADEME Car Labelling"
            "ademe-old" -> "ADEME 2012-2015"
            "hyundai" -> "Hyundai, ev-database.org"
            else -> entry.source
        }

        /** ICCT, « On the way to real-world CO2 values », May 2020, p. 12: cars approved on both cycles in 2018. */
        private const val WLTP_OVER_NEDC_PETROL = 1.19
        private const val WLTP_OVER_NEDC_DIESEL = 1.24

        private fun fromNedc(liters: Double, entry: CatalogEntry, source: String): Sourced<Double> {
            val ratio = if (entry.fuel == FuelType.DIESEL) WLTP_OVER_NEDC_DIESEL else WLTP_OVER_NEDC_PETROL
            return Sourced.estimated((liters * ratio * 10).roundToInt() / 10.0, "NEDC $liters x $ratio ($source)")
        }

        /** A car without a fast charging socket charges at its AC power wherever it stops. */
        private fun acOnly(entry: CatalogEntry): Sourced<ChargingCurve>? = entry.maxAcKw?.takeIf { entry.noDc }?.let {
            Sourced.estimated(ChargingCurve(listOf(0.0 to it, 100.0 to it)), "no fast charging socket")
        }

        /**
         * No capacity is published for a plug-in hybrid. Its official electric range times the consumption measured
         * with it stands for the energy of a full battery: charging losses, counted in that consumption, and the charge
         * the car keeps for itself, left out of that range, pull it in opposite directions. The driver can correct it.
         */
        private fun plugInCapacity(entry: CatalogEntry, source: String): Sourced<Double>? {
            val whKm = entry.electricWhKm ?: return null
            val km = entry.electricRangeKm ?: return null
            val kwh = (whKm * km / WH_PER_KWH * 10).roundToInt() / 10.0
            return Sourced.estimated(kwh, "electric range $km km x $whKm Wh/km ($source)")
        }

        private fun batteryOf(entry: CatalogEntry, source: String): BatterySpec {
            fun <T : Any> provider(value: T) = Sourced(value, Provenance.PROVIDER, source)
            val electric = entry.powertrain == Powertrain.ELECTRIC
            val wltpConsumption = entry.usableKwh?.let { kwh ->
                entry.wltpKm?.let { km -> (kwh * WH_PER_KWH / km * wltpToReference).roundToInt().toDouble() }
            }
            // A missing figure of an electric car gets the same cautious default as a car typed by hand.
            val consumption =
                wltpConsumption?.let { Sourced.estimated(it, "WLTP range x $wltpToReference ($source)") }
                    ?: entry.meanWhKm?.let { Sourced.estimated(it, source) }
                    ?: Sourced.estimated(GarageEntries.DEFAULT_CONSUMPTION_WH_KM, GarageEntries.DEFAULT_SOURCE)
                        .takeIf { electric }
            val dc = entry.maxDcKw?.let(::provider)
                ?: Sourced.estimated(GarageEntries.DEFAULT_DC_KW, GarageEntries.DEFAULT_SOURCE)
                    .takeIf { electric && !entry.noDc }
            val connectors = entry.connectors.ifEmpty {
                if (electric) setOf(Connector.CCS, Connector.TYPE2) else setOf(Connector.TYPE2)
            }
            return BatterySpec(
                usableKwh = entry.usableKwh?.let(::provider) ?: plugInCapacity(entry, source),
                maxAcKw = entry.maxAcKw?.let(::provider),
                maxDcKw = dc,
                dcCurve = entry.dcCurve?.let { Sourced.estimated(it, source) } ?: acOnly(entry),
                connectors = connectors,
                manufacturerRangeKm = entry.wltpKm?.let(::provider),
                consumptionWhKm = consumption,
            )
        }

        private const val WH_PER_KWH = 1000.0
        private const val MM_PER_CM = 10.0
    }
}
