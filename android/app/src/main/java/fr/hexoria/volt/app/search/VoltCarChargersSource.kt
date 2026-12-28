package fr.hexoria.volt.app.search

import android.content.Context
import app.organicmaps.car.screens.VoltCarChargers
import app.organicmaps.sdk.search.SearchResult

/** The phone's rule for the slow chargers, for the car's lists. */
class VoltCarChargersSource(private val context: Context) : VoltCarChargers.Source {
    override fun visible(results: Array<SearchResult>) = VoltSlowChargers.visible(context, results)

    override fun slowNote(result: SearchResult) = VoltSlowChargers.note(context, result)
}
