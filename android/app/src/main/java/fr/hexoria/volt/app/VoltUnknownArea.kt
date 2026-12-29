package fr.hexoria.volt.app

import android.content.Context
import androidx.annotation.MainThread
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.MapManager
import fr.hexoria.volt.ev.IrvePack
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.trip.UnknownArea
import kotlin.math.roundToInt

/**
 * What part of the route on screen lies in countries whose chargers or fuel stations VoltNav does not have yet: said
 * once, in place of « no station », which would be false. Read again only when the route changes.
 */
internal object VoltUnknownArea {
    /** Countries whose chargers and fuel prices are all there. Not Luxembourg: one network only ([IrvePack.CHARGY]). */
    private val KNOWN = setOf("France")

    private var route: List<Double>? = null
    private var area: UnknownArea? = null

    @MainThread
    fun chargers(context: Context): String? = text(context, R.string.volt_a6_unknown_chargers)

    /** The same for a trip that can be driven with [charges] stops; null when it changes nothing to it. */
    @MainThread
    fun chargers(context: Context, charges: Int): String? =
        if (current()?.matters(charges) == true) chargers(context) else null

    /** In a few words, for the car; [charges] is null when no plan was found. */
    @MainThread
    fun inCar(context: Context, charges: Int?): String? {
        val area = current()?.takeIf { charges == null || it.matters(charges) } ?: return null
        return context.getString(R.string.volt_car_prep_unknown_chargers, area.km.roundToInt())
    }

    @MainThread
    fun fuel(context: Context): String? = text(context, R.string.volt_a6_unknown_fuel)

    private fun text(context: Context, res: Int) = current()?.let { context.getString(res, it.km.roundToInt()) }

    private fun current(): UnknownArea? {
        val summary = Framework.nativeGetRouteSummary()?.toList() ?: return null
        if (summary == route) return area
        val segments = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }?.segments
        route = summary
        area = segments?.let {
            val samples = UnknownArea.samples(it)
            val regions = MapManager.nativeFindCountries(
                DoubleArray(samples.size) { i -> it[samples[i]].lat },
                DoubleArray(samples.size) { i -> it[samples[i]].lon },
            )
            UnknownArea.of(it, samples, regions.toList(), KNOWN)
        }
        return area
    }
}
