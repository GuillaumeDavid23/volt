package fr.hexoria.volt.app.agenda

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import app.organicmaps.MwmActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.search.SearchEngine
import app.organicmaps.sdk.search.SearchListener
import app.organicmaps.sdk.search.SearchResult
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.app.smart.VoltArriveBy
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.ev.agenda.Appointment
import fr.hexoria.volt.ev.agenda.AppointmentMatch
import fr.hexoria.volt.ev.agenda.AppointmentPlace
import fr.hexoria.volt.ev.agenda.FoundPlace

/**
 * One tap on an appointment: its trip is prepared, to be there on time. Its address is looked for on the phone; when it
 * is not found beyond doubt, the search opens on it and the driver picks the place. Main thread.
 */
object VoltAgendaRoute {
    private const val SEARCH_MS = 5_000L
    private val main = Handler(Looper.getMainLooper())
    private var running: AddressSearch? = null

    fun go(activity: MwmActivity, appointment: Appointment) {
        running?.drop()
        when (val place = appointment.place) {
            is AppointmentPlace.Point -> prepare(activity, appointment, place.lat, place.lon)

            is AppointmentPlace.Named -> activity.showSearch(place.query)

            is AppointmentPlace.Address -> {
                Toast.makeText(activity, R.string.volt_agenda_searching, Toast.LENGTH_SHORT).show()
                running = AddressSearch(activity, appointment, place).also { it.start() }
            }
        }
    }

    private fun prepare(activity: MwmActivity, appointment: Appointment, lat: Double, lon: Double) {
        activity.startLocationToPoint(
            MapObject.createMapObject(MapObject.API_POINT, appointment.title, appointment.place.query, lat, lon),
        )
        // After: opening another trip forgets the hour asked for the one before.
        val at = appointment.arriveByMs(System.currentTimeMillis()) ?: return
        if (!VoltSmart.isOn(activity)) return
        VoltArriveBy.set(at)
        VoltTripPrep.notifyChanged()
    }

    /** The search of the maps and address packs on the phone; never the online one. */
    private class AddressSearch(
        val activity: MwmActivity,
        val appointment: Appointment,
        val address: AppointmentPlace.Address,
    ) : SearchListener {
        private val stamp = System.nanoTime()
        private var results: Array<SearchResult> = emptyArray()
        private val timeout = Runnable { finish() }

        fun start() {
            val engine = SearchEngine.INSTANCE
            engine.addListener(this)
            val here = MwmApplication.from(activity).locationHelper.savedLocation
            val lat = here?.latitude ?: 0.0
            val lon = here?.longitude ?: 0.0
            if (engine.search(activity, address.query, false, stamp, here != null, lat, lon)) {
                main.postDelayed(timeout, SEARCH_MS)
            } else {
                finish()
            }
        }

        override fun onResultsUpdate(results: Array<SearchResult>, timestamp: Long) {
            if (timestamp == stamp) this.results = results
        }

        override fun onResultsEnd(timestamp: Long) {
            if (timestamp == stamp) finish()
        }

        fun drop() {
            main.removeCallbacks(timeout)
            SearchEngine.INSTANCE.removeListener(this)
            if (running === this) running = null
        }

        private fun finish() {
            if (running !== this) return
            drop()
            // The driver went on to something else meanwhile: another search, a trip, another screen.
            val engine = SearchEngine.INSTANCE
            val asked = engine.cachedSearchBarQuery
            if (asked != null && asked != address.query) return
            engine.cancelInteractiveSearch()
            val onATrip = RoutingController.get().run { isPlanning || isNavigating }
            if (activity.isFinishing || activity.isDestroyed || onATrip) return
            val found = results.filter { it.type == SearchResult.TYPE_RESULT }
                .map { FoundPlace(it.name, it.description?.region.orEmpty(), it.lat, it.lon) }
            val sure = AppointmentMatch.sure(address, found)
            if (sure == null) {
                activity.showSearch(address.query)
            } else {
                prepare(activity, appointment, sure.lat, sure.lon)
            }
        }
    }
}
