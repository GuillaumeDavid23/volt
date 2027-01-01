package fr.hexoria.volt.ev.trip

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Length of a trip as the preparation shows it, in km without the unit. One decimal below 10 km, like the guidance:
 * a trip prepared as « 2 km » must not start at « 1.5 km », nor a short one read « 0 km ».
 */
object TripDistance {
    private const val WHOLE_FROM_KM = 9.95
    private const val MIN_KM = 0.1

    @JvmStatic
    @JvmOverloads
    fun number(km: Double, locale: Locale = Locale.getDefault()): String = if (km < WHOLE_FROM_KM) {
        String.format(locale, "%.1f", km.coerceAtLeast(MIN_KM))
    } else {
        String.format(locale, "%d", km.roundToInt())
    }
}
