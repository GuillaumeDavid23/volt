package fr.hexoria.volt.phone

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
