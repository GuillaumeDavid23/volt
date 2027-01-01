package fr.hexoria.volt.app.trips

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import android.widget.Toast
import app.organicmaps.MwmActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.settings.RoadType
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltAutoStops
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltDriverChoices
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.app.VoltRouteAvoids
import fr.hexoria.volt.app.VoltSavedState
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.app.ui.VoltForm
import fr.hexoria.volt.app.ui.VoltTurnedForm
import fr.hexoria.volt.app.ui.VoltVehicleSwitch
import fr.hexoria.volt.app.ui.home.VoltPlaceShortcuts
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.SavedTrip
import fr.hexoria.volt.ev.trip.SavedTrips
import fr.hexoria.volt.ev.trip.TripKey
import java.util.UUID

/**
 * « Mes trajets »: the trip under preparation is saved as it was asked (places, stops, chargers, vehicle, what to
 * avoid), and opening it prepares it again, from the level and the roads of that day. Main thread only.
 */
object VoltSavedTrips {
    private const val KEY = "volt_saved_trips"
    private const val EXTRA_TRIP = "fr.hexoria.volt.SAVED_TRIP"

    internal fun list(context: Context): SavedTrips = SavedTrips.parse(VoltSavedState.string(context, KEY))

    internal fun update(context: Context, change: (SavedTrips) -> SavedTrips) =
        VoltSavedState.put(context, KEY to change(list(context)).toJson())

    /** Asks for the name, already filled, then saves the trip on the map; [onSaved] once it is. */
    @JvmStatic
    fun saveCurrent(activity: Activity, onSaved: Runnable) {
        save(activity, current(activity) ?: return, onSaved)
    }

    private fun save(activity: Activity, trip: SavedTrip, onSaved: Runnable): EditText {
        val known = list(activity).sameRouteAs(trip)
        val turned = { screen: Activity -> save(screen, trip, onSaved) }
        return askName(activity, R.string.volt_trips_save_title, known?.name ?: trip.name, turned) { name ->
            update(activity) { it.put(trip.copy(id = known?.id ?: trip.id, name = name)) }
            Toast.makeText(activity, R.string.volt_trips_saved, Toast.LENGTH_LONG).show()
            onSaved.run()
        }
    }

    /** The trip under preparation, null when the route has no destination. */
    internal fun current(context: Context): SavedTrip? {
        val points = VoltTripResume.routePoints()
        val finish = points.lastOrNull { it.mPointType == RouteMarkType.Finish } ?: return null
        val start = points.firstOrNull { it.mPointType == RouteMarkType.Start && !it.mIsMyPosition }
        val (pinned, excluded) = VoltDriverChoices.forSnapshot(TripKey.place(finish.mLat, finish.mLon))
        val to = place(finish).title.ifBlank { context.getString(R.string.volt_trips_unnamed) }
        val from = start?.let { place(it).title }?.takeIf { it.isNotBlank() }
        return SavedTrip(
            id = UUID.randomUUID().toString(),
            name = if (from == null) to else context.getString(R.string.volt_trips_from_to, from, to),
            start = start?.let(::place),
            destination = place(finish),
            stops = points.filter { it.mPointType == RouteMarkType.Intermediate }.map(::place),
            vehicleId = VoltGarage.selected(context)?.id,
            avoids = avoided().sorted(),
            pinnedIds = pinned,
            excludedIds = excluded,
            km = RoutingController.get().cachedRoutingInfo?.distToTarget?.takeIf {
                it.isValid
            }?.let(VoltNavBattery::toKm),
            usedMs = System.currentTimeMillis(),
            departureMs = VoltDeparture.plannedMs,
        )
    }

    private fun place(p: RouteMarkData) = SavedStop(
        p.mLat,
        p.mLon,
        p.mTitle.orEmpty(),
        chargeId = if (p.mPointType == RouteMarkType.Intermediate) VoltAutoStops.entry(p)?.stationId else null,
        detail = p.mSubtitle?.takeIf { it.isNotBlank() },
    )

    /** Opens the map on [trip]: it is prepared there again. */
    internal fun openFrom(activity: Activity, trip: SavedTrip) {
        if (activity is MwmActivity) {
            open(activity, trip)
        } else {
            activity.startActivity(VoltPlaceShortcuts.mapIntent(activity).putExtra(EXTRA_TRIP, trip.id))
        }
    }

    /** True when [intent] asked the map for a saved trip. */
    @JvmStatic
    fun handleIntent(activity: MwmActivity, intent: Intent): Boolean {
        val id = intent.getStringExtra(EXTRA_TRIP) ?: return false
        list(activity).trip(id)?.let { open(activity, it) }
        return true
    }

    /** Puts [trip] back in preparation; the guidance starts only with « Démarrer ». */
    internal fun open(context: Context, trip: SavedTrip) {
        val from = trip.start?.let { it.lat to it.lon } ?: position(context)
        if (from == null || RoutingController.get().isNavigating) {
            val why = if (from == null) R.string.volt_trips_no_position else R.string.volt_trips_navigating
            Toast.makeText(context, why, Toast.LENGTH_LONG).show()
            return
        }
        val garage = VoltGarage.get(context)
        val vehicle = trip.vehicleId?.takeIf { it != garage.selectedId }
        when {
            vehicle == null -> prepare(context, trip, from)

            // The vehicle first: the plan and the level are its own.
            garage.vehicle(vehicle) != null -> VoltVehicleSwitch.ask(context) {
                VoltGarage.update(context) { it.select(vehicle) }
                prepare(context, trip, from)
            }

            else -> {
                Toast.makeText(context, R.string.volt_resume_vehicle_gone, Toast.LENGTH_LONG).show()
                prepare(context, trip, from)
            }
        }
    }

    private fun prepare(context: Context, trip: SavedTrip, from: Pair<Double, Double>) {
        val now = System.currentTimeMillis()
        update(context) { it.put(trip.copy(usedMs = now)) }
        avoid(trip.avoids.toSet())
        VoltTripPrep.forgetTrip()
        trip.departureAt(now)?.let(VoltDeparture::restore)
        // VoltNav's own stops are checked from here, and planned again only if they no longer fit.
        VoltAutoStops.restore(trip.stops.mapNotNull { s -> s.chargeId?.let { Triple(s.lat, s.lon, it) } })
        val snapshot = trip.snapshot(now)
        VoltTripPrep.resumeFrom(snapshot)
        val title = trip.start?.title ?: context.getString(app.organicmaps.sdk.R.string.core_my_position)
        VoltTripResume.plan(title, snapshot, from, trip.start == null)
    }

    private fun avoid(wanted: Set<String>) {
        val now = avoided()
        (wanted - now).forEach { setAvoided(it, true) }
        (now - wanted).forEach { setAvoided(it, false) }
    }

    /** The car's position and the route options of the engine, replaced by JVM tests. */
    internal var position: (Context) -> Pair<Double, Double>? = { context ->
        MwmApplication.from(context).locationHelper.savedLocation?.let { it.latitude to it.longitude }
    }
    internal var avoided: () -> Set<String> = {
        RoutingOptions.getActiveRoadTypes(Router.Vehicle).map { it.name }.toSet() +
            VoltRouteAvoids.current().map { it.name }
    }
    internal var setAvoided: (String, Boolean) -> Unit = { name, on ->
        VoltRouteAvoids.Avoid.entries.firstOrNull { it.name == name }?.let { VoltRouteAvoids.set(it, on) }
        val road = RoadType.entries.firstOrNull { it.name == name }
        when {
            road == null -> Unit
            on -> RoutingOptions.addOption(Router.Vehicle, road)
            else -> RoutingOptions.removeOption(Router.Vehicle, road)
        }
    }

    /**
     * One field with the name selected: typing replaces it, « Enregistrer » keeps it. [turned] asks again on a screen
     * made again, with what was typed.
     */
    internal fun askName(
        activity: Activity,
        title: Int,
        name: String,
        turned: (Activity) -> EditText?,
        onNamed: (String) -> Unit,
    ): EditText {
        val form = VoltForm.column(activity)
        val type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val field = VoltForm.field(form, activity.getString(R.string.volt_trips_name), name, type)
        field.setSelectAllOnFocus(true)
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setPositiveButton(R.string.volt_form_save, null)
            .setNegativeButton(R.string.cancel, null)
        val dialog = VoltForm.show(builder, form)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            dialog.dismiss()
            onNamed(field.text.toString().trim().ifEmpty { name })
        }
        VoltTurnedForm.keep(dialog, field, turned)
        return field
    }
}
