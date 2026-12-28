package fr.hexoria.volt.app

import android.content.Context
import androidx.annotation.MainThread
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.MapManager
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.trip.UnknownArea
import kotlin.math.roundToInt

/**
 * What part of the route on screen lies in countries whose chargers or fuel stations VoltNav does not have yet: said
 * once, in place of « no station », which would be false. Read again only when the route changes.
 */
internal object VoltUnknownArea {
    /** Countries of the charger packs (IRVE, and Chargy for Luxembourg) and of the fuel price file. */
    internal val CHARGERS = setOf("France", "Luxembourg")
    internal val FUEL = setOf("France")

    private var route: List<Double>? = null
    private val areas = mutableMapOf<Set<String>, UnknownArea?>()

    @MainThread
    fun chargers(context: Context): String? = text(context, R.string.volt_a6_unknown_chargers, CHARGERS)

    /** The same for a trip that can be driven with [charges] stops; null when it changes nothing to it. */
    @MainThread
    fun chargers(context: Context, charges: Int): String? =
        if (current(CHARGERS)?.matters(charges) == true) chargers(context) else null

    /** In a few words, for the car; [charges] is null when no plan was found. */
    @MainThread
    fun inCar(context: Context, charges: Int?): String? {
        val area = current(CHARGERS)?.takeIf { charges == null || it.matters(charges) } ?: return null
        return context.getString(R.string.volt_car_prep_unknown_chargers, area.km.roundToInt())
    }

    @MainThread
    fun fuel(context: Context): String? = text(context, R.string.volt_a6_unknown_fuel, FUEL)

    private fun text(context: Context, res: Int, known: Set<String>) =
        current(known)?.let { context.getString(res, it.km.roundToInt()) }

    private fun current(known: Set<String>): UnknownArea? {
        val summary = Framework.nativeGetRouteSummary()?.toList() ?: return null
        if (summary != route) areas.clear()
        route = summary
        if (known in areas) return areas[known]
        val segments = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }?.segments
        return segments?.let {
            val samples = UnknownArea.samples(it)
            val regions = MapManager.nativeFindCountries(
                DoubleArray(samples.size) { i -> it[samples[i]].lat },
                DoubleArray(samples.size) { i -> it[samples[i]].lon },
            )
            UnknownArea.of(it, samples, regions.toList(), known)
        }.also { areas[known] = it }
    }
}
