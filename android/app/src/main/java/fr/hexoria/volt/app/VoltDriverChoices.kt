package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.trip.DriverChoices
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripSnapshot

/**
 * The driver's chargers for the current destination ([DriverChoices]: pinned with « Remplacer », excluded), kept on
 * disk at each change so a process death in planning, before any guidance, keeps them too (campaign 5, N3).
 */
internal object VoltDriverChoices {
    private const val KEY = "volt_driver_choices"
    private const val TAG = "VoltDriverChoices"

    val choices = DriverChoices()

    /** The trip goes to [key]: true when the destination changed (choices then read back from disk, or none). */
    fun forDestination(context: Context, key: String?, from: Pair<Double, Double>? = null): Boolean =
        choices.forDestination(key, prefs(context).getString(KEY, null), System.currentTimeMillis(), from)

    /** Excluded chargers the only feasible plan needs come back ([DriverChoices.release]). */
    fun release(context: Context, ids: Collection<String>) {
        val back = choices.release(ids)
        if (back.isEmpty()) return
        Log.w(TAG, "Excluded chargers $back are needed for a feasible trip: proposed again")
        changed(context)
    }

    /** The choices changed: written at once (commit: the next line may be a kill). */
    fun changed(context: Context) {
        val line = choices.encode(System.currentTimeMillis())
        prefs(context).edit(commit = true) { if (line == null) remove(KEY) else putString(KEY, line) }
    }

    fun restore(context: Context, key: String, pinned: List<String>, excluded: List<String>) {
        choices.restore(key, pinned, excluded)
        changed(context)
    }

    /** The driver's chargers of a resumed or kept trip ([TripSnapshot]) come back for its destination. */
    fun keep(context: Context, s: TripSnapshot) =
        restore(context, TripKey.place(s.destination.lat, s.destination.lon), s.pinnedIds, s.excludedIds)

    /** Chargers pinned and excluded for the destination [finish], for the trip snapshot; none for another one. */
    fun forSnapshot(finish: String?): Pair<List<String>, List<String>> {
        if (choices.destination == null || choices.destination != finish) return emptyList<String>() to emptyList()
        return choices.pinned.toList() to choices.excluded.toList()
    }

    /**
     * The pinned chargers for a plan along [aheadIds]: they stay pinned while ahead; one already passed (or off this
     * route) is dropped, with the reason in the log.
     */
    fun pinnedAhead(context: Context, aheadIds: Set<String>): Set<String> {
        val gone = choices.dropPinnedNotAhead(aheadIds)
        if (gone.isNotEmpty()) {
            Log.i(TAG, "Pinned chargers $gone no longer ahead on the route (passed or off it): dropped")
            changed(context)
        }
        return choices.pinned.toSet()
    }

    /** Stops a route check never takes off: the driver's own route points, and the chargers they chose. */
    fun keptStops(): (ChargeStop) -> Boolean {
        val driverPoints = VoltAutoStops.userStops().filterNot { it.mIsPassed }
        val pinned = choices.pinned.toSet()
        return { stop ->
            val st = stop.stationOnRoute.station
            st.id in pinned || driverPoints.any { VoltAutoStops.near(it.mLat, it.mLon, st.lat, st.lon) }
        }
    }

    /** The trip ended (the driver closed the planning, arrival): its choices are forgotten. */
    fun clear(context: Context) {
        choices.clear()
        prefs(context).edit(commit = true) { remove(KEY) }
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
