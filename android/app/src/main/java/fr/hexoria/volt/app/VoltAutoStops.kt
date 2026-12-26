package fr.hexoria.volt.app

import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.trip.TripKey
import kotlin.math.cos

/**
 * The charging stops VoltNav put on the route, known by their position and the charger id, never by their title:
 * a driver's own stop can be named anything, and two chargers can share a name. The driver's stops are never in
 * here, so a new plan replaces only VoltNav's own stops.
 */
object VoltAutoStops {
    /** @param afterCharge [stop] was counted again from the level confirmed after a charge: it goes before the plan. */
    data class Entry(
        val stationId: String,
        val stop: ChargeStop?,
        val generation: Int,
        val afterCharge: Boolean = false,
    )

    private val entries = LinkedHashMap<String, Entry>()

    /** Positions of [entries], for marks the core gives back a few metres off (rounding at a key boundary). */
    private val positions = LinkedHashMap<String, Pair<Double, Double>>()

    /** Key of the inputs the current stops were planned for, to tell a restored or unchanged trip from a new one. */
    var plannedFor: TripKey? = null
        private set

    private fun place(lat: Double, lon: Double) = TripKey.place(lat, lon)

    /** Chargers the driver put on the route themselves (« Recharger d'abord à … »): never VoltNav's, even when a plan
     * charges there. */
    private val driverChargers = mutableListOf<Pair<Double, Double>>()

    /** The plan's charge at each driver charger, keyed like [entries]; set with every new plan. */
    private val driverEntries = LinkedHashMap<String, Entry>()

    fun addDriverCharger(lat: Double, lon: Double) {
        driverChargers += lat to lon
    }

    /** Forgets those no longer on the route: a later trip may charge there as VoltNav's own stop. */
    fun dropDriverChargersOffRoute() {
        if (driverChargers.isEmpty()) return
        val stops = Framework.nativeGetRoutePoints().filter { it.mPointType == RouteMarkType.Intermediate }
        driverChargers.retainAll { (lat, lon) -> stops.any { near(it.mLat, it.mLon, lat, lon) } }
    }

    fun setDriverCharges(list: List<Triple<Double, Double, Entry>>) {
        driverEntries.clear()
        list.forEach { (lat, lon, e) -> driverEntries[place(lat, lon)] = e }
    }

    private fun driverEntry(p: RouteMarkData): Entry? = driverEntries.entries.firstOrNull { (key, _) ->
        val (lat, lon) = key.split(',').map { it.toDouble() }
        near(p.mLat, p.mLon, lat, lon)
    }?.value

    /** A stop where the plan charges: one of VoltNav's, or a driver's charger the plan uses. */
    @JvmStatic
    fun isChargingStop(p: RouteMarkData): Boolean =
        isAuto(p) || (p.mPointType == RouteMarkType.Intermediate && driverEntry(p) != null)

    /** What the plan does at [p], VoltNav's stop or driver's charger. */
    @JvmStatic
    fun chargeEntry(p: RouteMarkData): Entry? = entry(p) ?: driverEntry(p)

    @JvmStatic
    fun isAuto(p: RouteMarkData): Boolean {
        if (p.mPointType != RouteMarkType.Intermediate) return false
        if (driverChargers.any { (lat, lon) -> near(p.mLat, p.mLon, lat, lon) }) return false
        if (entry(p) != null) return true
        // A route restored without its registry (older version): fall back to the mark VoltNav puts in the title.
        return entries.isEmpty() && ChargingStopMarks.isChargingStop(p.mTitle)
    }

    @JvmStatic
    fun entry(p: RouteMarkData): Entry? = entries[place(p.mLat, p.mLon)] ?: positions.entries.firstOrNull { (_, ll) ->
        near(p.mLat, p.mLon, ll.first, ll.second)
    }?.let { entries[it.key] }

    /** Within [SAME_PLACE_M]: one place for the route, which the core refuses to build through twice. */
    @JvmStatic
    fun near(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Boolean {
        val dy = (lat2 - lat1) * M_PER_DEGREE
        val dx = (lon2 - lon1) * M_PER_DEGREE * cos(Math.toRadians(lat1))
        return dx * dx + dy * dy <= SAME_PLACE_M * SAME_PLACE_M
    }

    private const val SAME_PLACE_M = 30.0
    private const val M_PER_DEGREE = 111_320.0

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

    /**
     * Puts [stops] on the route, in this order; returns how many the core took. « Could add a point » is not asked
     * first: it is no as long as the route has failed, and the repair then went on without the charger.
     */
    fun addToRoute(stops: List<MapObject>): Int = stops.count {
        Framework.nativeAddRoutePoint(it.title, it.subtitle, RouteMarkType.Intermediate, false, it.lat, it.lon, true)
    }

    fun put(lat: Double, lon: Double, entry: Entry) {
        entries[place(lat, lon)] = entry
        positions[place(lat, lon)] = lat to lon
    }

    /** New figures for the charge planned at [p], from the level confirmed after another one; a new plan ends them. */
    fun afterCharge(p: RouteMarkData, stop: ChargeStop) {
        val entry = Entry(stop.stationOnRoute.station.id, stop, 0, afterCharge = true)
        if (entry(p) != null) {
            entries.entries.first { it.value === entry(p) }.setValue(entry)
        } else {
            driverEntries.entries.firstOrNull { it.value === driverEntry(p) }?.setValue(entry)
        }
    }

    fun replaceAll(key: TripKey?, list: List<Triple<Double, Double, Entry>>) {
        entries.clear()
        positions.clear()
        list.forEach { (lat, lon, e) -> put(lat, lon, e) }
        plannedFor = key
    }

    /** Restores the registry of a resumed trip: charger ids only, the plan details are computed again. */
    fun restore(list: List<Triple<Double, Double, String>>) {
        driverChargers.clear()
        driverEntries.clear()
        entries.clear()
        positions.clear()
        list.forEach { (lat, lon, id) -> put(lat, lon, Entry(id, null, 0)) }
        plannedFor = null
    }

    fun clear() {
        entries.clear()
        positions.clear()
        plannedFor = null
    }
}
