package fr.hexoria.volt.app.search

import android.view.View
import android.widget.PopupMenu
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController

/**
 * Long press on a search result: add it as a stop of the route being planned or driven, or look for the other places
 * of the same name (another Lidl, another Crédit Agricole). Only the actions that apply are listed; none, no menu.
 */
object VoltSearchResultActions {
    fun canAddStop(): Boolean {
        val routing = RoutingController.get()
        return !routing.isWaitingPoiPick && (routing.isNavigating || (routing.isPlanning && routing.isBuilt))
    }

    /** Returns false when no action applies, so the press falls through. */
    fun show(anchor: View, name: String?, onAddStop: Runnable, onSameName: SameName): Boolean {
        val brand = name?.trim().orEmpty()
        val addStop = canAddStop()
        if (!addStop && brand.isEmpty()) return false
        val menu = PopupMenu(anchor.context, anchor)
        if (addStop) menu.menu.add(0, ADD_STOP, 0, R.string.volt_a5_search_add_stop)
        if (brand.isNotEmpty()) {
            menu.menu.add(0, SAME_NAME, 1, anchor.context.getString(R.string.volt_a5_search_same_brand, brand))
        }
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                ADD_STOP -> onAddStop.run()
                SAME_NAME -> onSameName.search(brand)
            }
            true
        }
        menu.show()
        return true
    }

    fun interface SameName {
        fun search(name: String)
    }

    private const val ADD_STOP = 1
    private const val SAME_NAME = 2
}
