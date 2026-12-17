package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.routing.MiniJson
import fr.hexoria.volt.ev.routing.VehicleSize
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
) {
    /** Name shown in lists and given to the garage vehicle: "Peugeot e-208 (2023)". */
    val title: String get() = "$make $model" + (year?.let { " ($it)" } ?: "")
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

/**
 * The catalogue the driver picks a vehicle from. VoltNav's own profiles ([VehicleProfile.ALL], with charging curves)
 * come first; the open catalogue covers the rest. Its figures are third-party data ([Provenance.PROVIDER]) of uneven
 * quality: everything stays editable, and the charging curve and consumption are cautious estimates.
 */
class VehicleCatalog(
    val entries: List<CatalogEntry>,
    private val curated: List<VehicleProfile> = VehicleProfile.ALL,
    /** Attribution lines required by the source licences, shown in the add screen and the about page. */
    val attributions: List<String> = emptyList(),
) {
    private val keys = entries.map { normalize("${it.make} ${it.model} ${it.year ?: ""} ${it.variant ?: ""}") }
    private val curatedKeys = curated.map { normalize(it.displayName) }

    /**
     * Entries whose make, model, year and variant contain every word of [query] (accents, case and dashes ignored:
     * "e208", "e-208" and "E 208" all match). VoltNav profiles first, then the newest years. At most [limit].
     */
    fun search(query: String, limit: Int = DEFAULT_LIMIT): List<CatalogChoice> {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return curated.map { CatalogChoice.Curated(it) }.take(limit)
        fun matches(key: String) = words.all { w -> key.contains(w) || key.replace(" ", "").contains(w) }
        val own = curated.indices.filter { matches(curatedKeys[it]) }.map { CatalogChoice.Curated(curated[it]) }
        val open = entries.indices.filter { matches(keys[it]) }.map { CatalogChoice.Open(entries[it]) }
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
        const val WLTP_TO_REFERENCE = 1.2

        @JvmStatic
        fun parse(json: String): VehicleCatalog {
            val root =
                runCatching { MiniJson.parse(json) }.getOrNull() as? Map<*, *> ?: return VehicleCatalog(emptyList())
            if ((root["version"] as? Double)?.toInt() != VERSION) return VehicleCatalog(emptyList())
            val entries = (root["entries"] as? List<*>).orEmpty().mapNotNull { e ->
                (e as? Map<*, *>)?.let { runCatching { entry(it) }.getOrNull() }
            }
            val attributions = (root["sources"] as? List<*>).orEmpty().mapNotNull { s ->
                (s as? Map<*, *>)?.let { "${it["name"]} (${it["licence"]}), ${it["url"]}" }
            }
            return VehicleCatalog(entries, attributions = attributions)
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
            )
        }

        /** Lower case, no accents, every non-alphanumeric run turned into one space. */
        @JvmStatic
        fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

        /**
         * Garage vehicle prefilled from [entry]. Catalogue figures are [Provenance.PROVIDER] with the source cited;
         * the consumption (from the WLTP range) and the charging curve (from the peak power) are estimates.
         */
        @JvmStatic
        fun toVehicle(entry: CatalogEntry, id: String): GarageVehicle {
            val source = when (entry.source) {
                "openev" -> "OpenEV Data, ${entry.id.removePrefix("openev:")}"
                "ademe" -> "ADEME Car Labelling"
                else -> entry.source
            }
            fun <T : Any> provider(value: T) = Sourced(value, Provenance.PROVIDER, source)
            val battery = if (entry.powertrain.hasBattery) batteryOf(entry, source) else null
            val fuel = if (entry.powertrain.burnsFuel) {
                FuelSpec(
                    fuel = entry.fuel ?: FuelType.SP95_E10,
                    consumptionL100km = entry.liters100km?.let(::provider),
                )
            } else {
                null
            }
            return GarageVehicle(
                id = id,
                name = entry.title,
                powertrain = entry.powertrain,
                kind = entry.kind,
                make = entry.make,
                model = entry.model,
                year = entry.year,
                variant = entry.variant,
                catalogId = entry.id,
                battery = battery,
                fuel = fuel,
                massKg = entry.massKg?.let(::provider),
                size = VehicleSize(heightCm = entry.heightMm?.let { (it / MM_PER_CM).roundToInt() }),
            )
        }

        private fun batteryOf(entry: CatalogEntry, source: String): BatterySpec {
            fun <T : Any> provider(value: T) = Sourced(value, Provenance.PROVIDER, source)
            val electric = entry.powertrain == Powertrain.ELECTRIC
            val wltpConsumption = entry.usableKwh?.let { kwh ->
                entry.wltpKm?.let { km -> (kwh * WH_PER_KWH / km * WLTP_TO_REFERENCE).roundToInt().toDouble() }
            }
            // A missing figure of an electric car gets the same cautious default as a car typed by hand.
            val consumption =
                wltpConsumption?.let { Sourced.estimated(it, "WLTP range x $WLTP_TO_REFERENCE ($source)") }
                    ?: Sourced.estimated(GarageEntries.DEFAULT_CONSUMPTION_WH_KM, GarageEntries.DEFAULT_SOURCE)
                        .takeIf { electric }
            val dc = entry.maxDcKw?.let(::provider)
                ?: Sourced.estimated(GarageEntries.DEFAULT_DC_KW, GarageEntries.DEFAULT_SOURCE).takeIf { electric }
            val connectors = if (electric) setOf(Connector.CCS, Connector.TYPE2) else setOf(Connector.TYPE2)
            return BatterySpec(
                usableKwh = entry.usableKwh?.let(::provider),
                maxAcKw = entry.maxAcKw?.let(::provider),
                maxDcKw = dc,
                connectors = connectors,
                manufacturerRangeKm = entry.wltpKm?.let(::provider),
                consumptionWhKm = consumption,
            )
        }

        private const val WH_PER_KWH = 1000.0
        private const val MM_PER_CM = 10.0
    }
}
