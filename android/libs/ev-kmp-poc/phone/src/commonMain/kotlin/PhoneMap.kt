package fr.hexoria.volt.phone

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

private const val KM_PER_DEGREE = 111.32

/** For places close to each other. */
internal fun kmBetween(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
    hypot(lat2 - lat1, (lon2 - lon1) * cos(lat1 * PI / 180)) * KM_PER_DEGREE

enum class PhonePointKind { START, STOP, FINISH }

/** A point of the route being prepared or followed. [index] counts the stops, as the map does. */
class PhonePoint(
    val latitude: Double,
    val longitude: Double,
    val title: String,
    val kind: PhonePointKind,
    val index: Int,
    val passed: Boolean,
)

/** What the trip preparation asks of the app: the map, the router and the queues. Main thread, unless said. */
interface PhoneMap {
    /** In route order. */
    fun points(): List<PhonePoint>

    /** Roads the driver avoids, in any form: a change makes a new trip. */
    fun roadChoice(): String

    fun removeStop(index: Int)

    /** Puts a charger on the route. Its title begins with [PhoneCharging.MARK]. */
    fun addStop(stop: PhoneStop)

    /** Puts a fuel station on the route. Its title begins with [PhoneRefuel.MARK]. */
    fun addFuelStop(stop: PhoneRefuelStop)

    /** Asks the router for the route through the points; its answer comes back by [PhoneCharging.routeBuilt]. */
    fun build()

    /**
     * The routes the router proposes for the trip, the ones without VoltNav's chargers while these are on the way: five
     * figures each, 1 for the route chosen, metres, seconds, metres with a toll, metres of motorway. Null without a route.
     */
    fun variants(): DoubleArray?

    /** The same figures for the route really built, through its stops. */
    fun builtRoute(): DoubleArray?

    /** The roads each of [variants] is recognised by, two at most. */
    fun variantRoads(): List<List<String>>

    /** One of [variants], as [VoltPhone.routeBuilt] is given the route built. */
    fun variantProfile(index: Int): DoubleArray?

    /**
     * Makes one of [variants] the route of the trip. Built at once, and answered by [PhoneCharging.routeBuilt], when no
     * charger is on the way; otherwise it only rules the next build. False when the router cannot.
     */
    fun selectVariant(index: Int): Boolean

    /**
     * Real way from the route to chargers and back, from any thread but the main one, which may wait [waitS] seconds:
     * see routing::volt::AccessResult. Null when the router cannot say.
     */
    fun access(asked: DoubleArray, budgetS: Double, waitS: Double): DoubleArray?

    /** Minutes since Monday 0:00, in France, where the hours and the prices of the chargers are. */
    fun minuteOfWeek(): Int

    /** One work after the other, off the main thread. */
    fun background(work: () -> Unit)

    fun main(work: () -> Unit)
}
