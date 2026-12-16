package fr.hexoria.volt.ev.places

import fr.hexoria.volt.ev.Geo
import java.util.Locale
import kotlin.math.roundToInt

/** The two personal places of the home sheet. */
enum class ShortcutKind(val key: String) {
    HOME("home"),
    WORK("work"),
}

/** A personal place: a name the user recognises and a WGS84 position. */
data class PlaceShortcut(val kind: ShortcutKind, val name: String, val lat: Double, val lon: Double) {
    init {
        require(name.isNotBlank()) { "name must not be blank" }
        require(isValidPosition(lat, lon)) { "invalid position $lat, $lon" }
    }

    /** Great-circle distance from a position, in km. Not a driving distance. */
    fun straightLineKmFrom(lat: Double, lon: Double): Double = Geo.distanceKm(lat, lon, this.lat, this.lon)

    companion object {
        private const val MAX_LAT = 90.0
        private const val MAX_LON = 180.0

        fun isValidPosition(lat: Double, lon: Double): Boolean =
            lat.isFinite() && lon.isFinite() && lat in -MAX_LAT..MAX_LAT && lon in -MAX_LON..MAX_LON
    }
}

/**
 * Text codec of a [PlaceShortcut] for local preferences: `lat;lon;name`.
 * Anything unreadable decodes to null, so a damaged value shows the shortcut as "not set" instead of a wrong place.
 */
object PlaceShortcutCodec {
    private const val SEPARATOR = ';'
    private const val FIELDS = 3

    fun encode(place: PlaceShortcut): String =
        String.format(Locale.ROOT, "%.7f%c%.7f%c%s", place.lat, SEPARATOR, place.lon, SEPARATOR, place.name.trim())

    fun decode(kind: ShortcutKind, value: String?): PlaceShortcut? {
        val parts = value?.split(SEPARATOR, limit = FIELDS)?.takeIf { it.size == FIELDS } ?: return null
        val lat = parts[0].toDoubleOrNull() ?: return null
        val lon = parts[1].toDoubleOrNull() ?: return null
        val name = parts[2].trim()
        if (name.isEmpty() || !PlaceShortcut.isValidPosition(lat, lon)) return null
        return PlaceShortcut(kind, name, lat, lon)
    }
}

/**
 * Distance label of a shortcut chip. It is a straight-line distance: the sheet never shows a driving time
 * it has not computed. Null when the position is unknown, so the chip shows the place name alone.
 */
object ShortcutDistance {
    private const val ONE_DECIMAL_BELOW_KM = 10.0
    private const val MIN_KM = 0.1

    fun label(km: Double?, locale: Locale = Locale.getDefault()): String? {
        if (km == null || !km.isFinite() || km < 0) return null
        return when {
            km < MIN_KM -> String.format(locale, "< %.1f km", MIN_KM)
            km < ONE_DECIMAL_BELOW_KM -> String.format(locale, "%.1f km", km)
            else -> "${km.roundToInt()} km"
        }
    }
}
