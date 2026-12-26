package fr.hexoria.volt.ev.routing

import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.File
import java.io.IOException

/**
 * Size of the driver's vehicle, entered by hand (experimental). Every field is optional: a missing value is never
 * checked. Units match the restriction schema of docs/volt/VEHICLE_RESTRICTIONS.md (centimetres, kilograms).
 */
data class VehicleSize(
    val heightCm: Int? = null,
    val widthCm: Int? = null,
    val lengthCm: Int? = null,
    val weightKg: Int? = null,
    val trailer: Boolean = false,
) {
    val isSet: Boolean get() = heightCm != null || widthCm != null || lengthCm != null || weightKg != null || trailer
}

/** One road restriction met along the route; a null limit means the map gives no value for it. */
data class SizeRestriction(
    val distanceM: Double,
    val maxHeightCm: Int? = null,
    val maxWidthCm: Int? = null,
    val maxLengthCm: Int? = null,
    val maxWeightKg: Int? = null,
    val noTrailer: Boolean = false,
)

enum class SizeLimit { HEIGHT, WIDTH, LENGTH, WEIGHT, TRAILER }

data class SizeConflict(val distanceM: Double, val limit: SizeLimit)

sealed interface SizeCheck {
    /** No restriction data covers this route: nothing is known, nothing is promised. */
    data object NoData : SizeCheck

    /** Data covers the route and no known limit is below the vehicle. Unmapped limits may still exist. */
    data object NoKnownConflict : SizeCheck

    data class Conflicts(val conflicts: List<SizeConflict>) : SizeCheck
}

object VehicleSizeCheck {
    /**
     * [restrictions] are the mapped limits along the route; [covered] says whether restriction data exists for the
     * whole route at all. Without coverage the answer is always [SizeCheck.NoData], even with no restriction found.
     */
    fun check(size: VehicleSize, restrictions: List<SizeRestriction>, covered: Boolean): SizeCheck {
        if (!covered) return SizeCheck.NoData
        val conflicts = restrictions.flatMap { r ->
            listOfNotNull(
                SizeLimit.HEIGHT.takeIf { exceeds(size.heightCm, r.maxHeightCm) },
                SizeLimit.WIDTH.takeIf { exceeds(size.widthCm, r.maxWidthCm) },
                SizeLimit.LENGTH.takeIf { exceeds(size.lengthCm, r.maxLengthCm) },
                SizeLimit.WEIGHT.takeIf { exceeds(size.weightKg, r.maxWeightKg) },
                SizeLimit.TRAILER.takeIf { size.trailer && r.noTrailer },
            ).map { SizeConflict(r.distanceM, it) }
        }
        return if (conflicts.isEmpty()) SizeCheck.NoKnownConflict else SizeCheck.Conflicts(conflicts)
    }

    private fun exceeds(value: Int?, max: Int?) = value != null && max != null && value > max
}

/**
 * `volt_vehicle_size.json` in the writable directory, readable by both platforms (VEHICLE_RESTRICTIONS.md):
 * `{"version":1,"heightCm":280,"widthCm":210,"trailer":false}`; an absent or non-positive value is unknown.
 */
object VehicleSizeFile {
    const val FILE_NAME = "volt_vehicle_size.json"

    /** Unknown size when the file is absent, damaged or cannot be read. */
    fun read(file: File, onUnreadable: (IOException) -> Unit = {}): VehicleSize =
        SharedSettingFile.read(file, onUnreadable)?.let(::parse) ?: VehicleSize()

    @Throws(IOException::class)
    fun write(file: File, size: VehicleSize) = SharedSettingFile.write(file, toJson(size))

    fun parse(json: String): VehicleSize {
        val root = runCatching { MiniJson.parseDoubles(json) }.getOrNull() as? Map<*, *> ?: return VehicleSize()
        fun int(key: String) = (root[key] as? Double)?.toInt()?.takeIf { it > 0 }
        return VehicleSize(int("heightCm"), int("widthCm"), int("lengthCm"), int("weightKg"), root["trailer"] == true)
    }

    fun toJson(size: VehicleSize): String = buildString {
        append("{\"version\":1")
        size.heightCm?.let { append(",\"heightCm\":").append(it) }
        size.widthCm?.let { append(",\"widthCm\":").append(it) }
        size.lengthCm?.let { append(",\"lengthCm\":").append(it) }
        size.weightKg?.let { append(",\"weightKg\":").append(it) }
        append(",\"trailer\":").append(size.trailer).append('}')
    }
}
