package fr.hexoria.volt.ev.tables

import fr.hexoria.volt.ev.voice.natural.MiniJson

/** A part of VoltNav already in the app that a published settings file can turn on or off, for a share of phones. */
enum class RemoteFeature(val id: String, val default: Boolean) {
    /** The 3D view of the lanes before a junction. */
    JUNCTION_VIEW("junction_view", true),

    /** « Manger pendant la recharge ». */
    MEAL_BREAK("meal_break", true),

    /** Google Play builds follow the map release of the signed catalog instead of the list they ship with. */
    MAPS_FROM_CATALOG("maps_from_catalog", false),
}

/** A number of the model that a published settings file may change, within bounds this app checks. */
enum class RemoteNumber(val id: String, val default: Double, val min: Double, val max: Double) {
    /** See `PlannerPreferences.extraStopPenaltyS`. */
    EXTRA_STOP_PENALTY_S("planner.extra_stop_penalty_s", 20 * 60.0, 5 * 60.0, 45 * 60.0),

    /** See `PlannerPreferences.stopOverheadS`. */
    STOP_OVERHEAD_S("planner.stop_overhead_s", 5 * 60.0, 2 * 60.0, 15 * 60.0),

    /** See `VehicleCatalog.wltpToReference`. */
    WLTP_TO_REFERENCE("energy.wltp_to_reference", 1.2, 1.1, 1.4),
}

/**
 * The settings VoltNav accepts from its server (docs/volt/REMOTE_UPDATES.md): only what [RemoteFeature] and
 * [RemoteNumber] list, never code nor a free-form value. Without a file, everything is as shipped.
 */
class RemoteSettings private constructor(
    val generated: String?,
    private val shares: Map<RemoteFeature, Int>,
    private val numbers: Map<RemoteNumber, Double>,
) {
    /** [bucket] 0 to 99 is the place of this phone for this feature: raising the share only adds phones. */
    fun isOn(feature: RemoteFeature, bucket: Int): Boolean = shares[feature]?.let { bucket < it } ?: feature.default

    fun number(number: RemoteNumber): Double = numbers[number] ?: number.default

    companion object {
        const val SCHEMA = 1L
        private const val ALL = 100L
        val SHIPPED = RemoteSettings(null, emptyMap(), emptyMap())

        /** In use since the app started; replaced only then, so that no trip sees its rules change under it. */
        @Volatile
        var current: RemoteSettings = SHIPPED
            private set

        @Volatile
        private var bucketOf: (RemoteFeature) -> Int = { 0 }

        fun use(settings: RemoteSettings, bucket: (RemoteFeature) -> Int) {
            bucketOf = bucket
            current = settings
        }

        @JvmStatic
        fun isOn(feature: RemoteFeature): Boolean = current.isOn(feature, bucketOf(feature))

        /**
         * Throws [IllegalArgumentException] for a malformed file or one value out of bounds: a mistake of the publisher
         * refuses the whole file. Names this app does not know are for newer versions.
         */
        fun parse(json: String): RemoteSettings {
            val root = requireNotNull(MiniJson.parse(json) as? Map<*, *>) { "settings are not an object" }
            require((root["schema"] as? Number)?.toLong() == SCHEMA) { "unknown settings schema ${root["schema"]}" }
            val features = root["features"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            val shares = RemoteFeature.entries.filter { it.id in features }.associateWith { f ->
                val percent = features[f.id] as? Long
                require(percent != null && percent in 0..ALL) { "${f.id} must be 0 to 100" }
                percent.toInt()
            }
            val given = root["numbers"] as? Map<*, *> ?: emptyMap<Any?, Any?>()
            val numbers = RemoteNumber.entries.filter { it.id in given }.associateWith { n ->
                val value = (given[n.id] as? Number)?.toDouble()
                require(value != null && value in n.min..n.max) { "${n.id} must be ${n.min} to ${n.max}" }
                value
            }
            return RemoteSettings(root["generated"] as? String, shares, numbers)
        }
    }
}
