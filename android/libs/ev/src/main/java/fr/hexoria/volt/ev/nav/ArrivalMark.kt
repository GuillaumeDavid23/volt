package fr.hexoria.volt.ev.nav

import java.net.URLEncoder
import java.util.Locale

/**
 * FB-029: after an arrival, the destination stays on the map as a pin with its place page, so the trip can be
 * started again from it. The pin is an Organic Maps API mark, described by an `om://map` link.
 */
object ArrivalMark {
    /** `om://map` link of a single pin at ([lat], [lon]) named [name] (empty or null: no name). */
    fun url(lat: Double, lon: Double, name: String?): String {
        val ll = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon)
        val label = name?.trim().orEmpty()
        return if (label.isEmpty()) {
            "om://map?v=1&ll=$ll"
        } else {
            "om://map?v=1&ll=$ll&n=" + URLEncoder.encode(label, Charsets.UTF_8.name()).replace("+", "%20")
        }
    }
}
