package fr.hexoria.volt.app

import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.trip.TripKey

/**
 * The charging stops VoltNav put on the route, known by their position and the charger id, never by their title:
 * a driver's own stop can be named anything, and two chargers can share a name. The driver's stops are never in
 * here, so a new plan replaces only VoltNav's own stops.
 */
object VoltAutoStops {
    data class Entry(val stationId: String, val stop: ChargeStop?, val generation: Int)

    private val entries = LinkedHashMap<String, Entry>()

    /** Key of the inputs the current stops were planned for, to tell a restored or unchanged trip from a new one. */
    var plannedFor: TripKey? = null
        private set

    private fun place(lat: Double, lon: Double) = TripKey.place(lat, lon)

    @JvmStatic
    fun isAuto(p: RouteMarkData): Boolean {
        if (p.mPointType != RouteMarkType.Intermediate) return false
        if (entries.containsKey(place(p.mLat, p.mLon))) return true
        // A route restored without its registry (older version): fall back to the mark VoltNav puts in the title.
        return entries.isEmpty() && ChargingStopMarks.isChargingStop(p.mTitle)
    }

    @JvmStatic
    fun entry(p: RouteMarkData): Entry? = entries[place(p.mLat, p.mLon)]

    /** VoltNav's stops on the current route, passed or not, in route order. */
    @JvmStatic
    fun onRoute(): List<RouteMarkData> = Framework.nativeGetRoutePoints().filter { isAuto(it) }

    /** VoltNav's stops still ahead. */
    @JvmStatic
    fun ahead(): List<RouteMarkData> = onRoute().filterNot { it.mIsPassed }

    /** The driver's own intermediate stops. */
    @JvmStatic
    fun userStops(): List<RouteMarkData> =
        Framework.nativeGetRoutePoints().filter { it.mPointType == RouteMarkType.Intermediate && !isAuto(it) }

    fun put(lat: Double, lon: Double, entry: Entry) {
        entries[place(lat, lon)] = entry
    }

    fun replaceAll(key: TripKey?, list: List<Triple<Double, Double, Entry>>) {
        entries.clear()
        list.forEach { (lat, lon, e) -> put(lat, lon, e) }
        plannedFor = key
    }

    /** Restores the registry of a resumed trip: charger ids only, the plan details are computed again. */
    fun restore(list: List<Triple<Double, Double, String>>) {
        entries.clear()
        list.forEach { (lat, lon, id) -> put(lat, lon, Entry(id, null, 0)) }
        plannedFor = null
    }

    fun clear() {
        entries.clear()
        plannedFor = null
    }
}
