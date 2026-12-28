package fr.hexoria.volt.app.trips

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import app.organicmaps.R
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.trip.SavedTrip
import fr.hexoria.volt.ev.trip.SavedTrips
import kotlin.math.roundToInt

class VoltSavedTripsActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltSavedTripsFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_trips_title

    companion object {
        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, VoltSavedTripsActivity::class.java)
    }
}

class VoltSavedTripsFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_trips, container, false)

    override fun onStart() {
        super.onStart()
        render()
    }

    private fun render() {
        val view = view ?: return
        val trips = VoltSavedTrips.list(requireContext()).trips
        val list = view.findViewById<LinearLayout>(R.id.volt_trips_list)
        view.findViewById<View>(R.id.volt_trips_empty).isVisible = trips.isEmpty()
        list.removeAllViews()
        for (trip in trips) list.addView(row(trip, list))
    }

    private fun row(trip: SavedTrip, list: ViewGroup): View {
        val item = layoutInflater.inflate(R.layout.volt_trips_item, list, false)
        item.findViewById<TextView>(R.id.volt_trips_name).text = trip.name
        item.findViewById<TextView>(R.id.volt_trips_route).text = route(trip)
        item.findViewById<TextView>(R.id.volt_trips_detail).run {
            text = detail(trip)
            isVisible = text.isNotEmpty()
        }
        item.clipToOutline = true
        item.findViewById<View>(R.id.volt_trips_open).setOnClickListener {
            VoltSavedTrips.openFrom(requireActivity(), trip)
        }
        item.findViewById<View>(R.id.volt_trips_more).run {
            contentDescription = getString(R.string.volt_trips_options, trip.name)
            setOnClickListener { showActions(it, trip) }
        }
        return item
    }

    /** « Depuis votre position, par Chez Léa »: what the name may not say. */
    private fun route(trip: SavedTrip): String {
        val from = trip.start?.let { getString(R.string.volt_trips_from, it.title) }
            ?: getString(R.string.volt_trips_from_here)
        val stops = trip.driverStops.map { it.title }.filter { it.isNotBlank() }
        if (stops.isEmpty()) return from
        return from + ", " + getString(R.string.volt_trips_via, stops.joinToString(", "))
    }

    private fun detail(trip: SavedTrip): String = listOfNotNull(
        trip.km?.let { getString(R.string.volt_trips_km, it.roundToInt()) },
        trip.chargeStops.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.volt_trips_charges, it, it) },
        trip.vehicleId?.let { VoltGarage.get(requireContext()).vehicle(it)?.nameOnScreen },
    ).joinToString(" · ")

    private fun showActions(anchor: View, trip: SavedTrip) {
        val menu = PopupMenu(anchor.context, anchor)
        menu.menu.add(0, RENAME, 0, R.string.volt_trips_rename)
        menu.menu.add(0, DELETE, 1, R.string.volt_trips_delete)
        menu.setOnMenuItemClickListener {
            if (it.itemId == RENAME) rename(trip) else delete(trip)
            true
        }
        menu.show()
    }

    internal fun rename(trip: SavedTrip): EditText {
        val turned = { screen: Activity ->
            (screen as FragmentActivity).supportFragmentManager.fragments
                .firstNotNullOfOrNull { it as? VoltSavedTripsFragment }?.rename(trip)
        }
        return VoltSavedTrips.askName(requireActivity(), R.string.volt_trips_rename, trip.name, turned) { name ->
            change { it.put(trip.copy(name = name)) }
        }
    }

    internal fun delete(trip: SavedTrip) {
        change { it.remove(trip.id) }
        Snackbar.make(requireView(), getString(R.string.volt_trips_deleted, trip.name), UNDO_MS)
            .setAction(R.string.volt_avoid_put_back) { change { it.put(trip) } }
            .show()
    }

    private fun change(change: (SavedTrips) -> SavedTrips) {
        VoltSavedTrips.update(requireContext().applicationContext, change)
        if (isAdded) render()
    }

    private companion object {
        const val RENAME = 1
        const val DELETE = 2

        /** As for the areas to avoid: time to read the name and change one's mind. */
        const val UNDO_MS = 10_000
    }
}
