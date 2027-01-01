package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.trip.DestinationCharge
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.OnSiteCharge
import fr.hexoria.volt.ev.trip.TripKey
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/** « Pouvez-vous recharger sur place ? »: not said yet, or what the driver answered. */
enum class PhoneOnSite { UNSAID, YES, NO, UNKNOWN }

enum class PhoneWayBack { NONE, TO_CHECK, COVERED, NEEDS_CHARGE }

/** What the driver said of the destination on screen, and what the plan makes of it; 0 for a number not given. */
class PhoneStayView internal constructor(stay: DestinationStay, advice: DestinationCharge.Advice, val asks: Boolean) {
    val onSite: PhoneOnSite = when (stay.charge) {
        null -> PhoneOnSite.UNSAID
        OnSiteCharge.YES -> PhoneOnSite.YES
        OnSiteCharge.NO -> PhoneOnSite.NO
        OnSiteCharge.UNKNOWN -> PhoneOnSite.UNKNOWN
    }
    val kw: Double = stay.kw ?: 0.0
    val hours: Double = (stay.minutes ?: 0) / MIN_PER_H
    val drivesBack: Boolean = stay.returnPlanned

    /** An estimate; null when the charge on site is not known well enough. */
    val leavingPercent: Int? = advice.leavingPercent?.roundToInt()
    val wayBack: PhoneWayBack = when (advice.back) {
        DestinationCharge.Return.NONE -> PhoneWayBack.NONE
        DestinationCharge.Return.TO_CHECK -> PhoneWayBack.TO_CHECK
        DestinationCharge.Return.COVERED -> PhoneWayBack.COVERED
        DestinationCharge.Return.NEEDS_CHARGE -> PhoneWayBack.NEEDS_CHARGE
    }
}

/**
 * The charge at the destination and the way back, in the plan of an electric trip: VoltDestinationCharge of Android,
 * over the same [DestinationCharge]. Answers stay on the phone, by destination. Main thread only.
 */
class PhoneStay internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val charging: PhoneCharging,
    private val places: PhonePlaces,
    folder: String,
    private val clock: () -> Long,
) {
    private class Shown(
        val finish: String,
        val stay: DestinationStay,
        val advice: DestinationCharge.Advice,
        val asks: Boolean,
    )

    private val file = File(folder, "volt_stays.txt")

    /** Kept while nothing it depends on changes. */
    private var shown: Shown? = null
    private var madeFor: List<Any?>? = null

    /** The road itself, looked at only while no charger is on it. */
    private var roadFor: List<Any?>? = null

    /** Null when the trip on screen has no plan to speak of. */
    val view: PhoneStayView?
        get() = shown?.takeIf { it.finish == finish() }?.let { PhoneStayView(it.stay, it.advice, it.asks) }

    /** The driver said more about the destination on screen; 0 for a number not given. */
    fun set(onSite: PhoneOnSite, kw: Double, hours: Double, drivesBack: Boolean) {
        val finish = shown?.finish ?: return
        val charge = OnSiteCharge.entries.firstOrNull { it.name == onSite.name }
        val minutes = (hours * MIN_PER_H).takeIf { it.isFinite() }?.roundToInt()?.takeIf { it > 0 }
        val stay = DestinationStay(charge, kw.takeIf { it.isFinite() && it > 0 }, minutes, drivesBack, shown?.stay?.aroundKm)
        val kept = stays().filterNot { it.first == finish }.takeLast(MAX_STAYS - 1) +
            (finish to "${stay.encode()}|${clock()}")
        file.writeText(kept.joinToString("\n") { "${it.first}|${it.second}" })
        charging.inputsChanged()
    }

    /** The answer to the question alone, the rest stays as it was said. */
    fun answer(onSite: PhoneOnSite) {
        val now = view ?: return
        set(onSite, now.kw, now.hours, now.drivesBack)
    }

    /**
     * Before each plan. The route through the chargers must not move the reserve: the trip counts, not its length.
     * Another route without stops, or weather that changes what it takes, does.
     */
    internal fun prepare(corridor: RouteCorridor, socPercent: Double) {
        val vehicle = phone.selected ?: return
        val points = map.points()
        val start = points.first()
        val end = points.last()
        val finish = TripKey.place(end.latitude, end.longitude)
        val stay = stay(finish, end)
        if (roadFor == null || points.none(charging::isCharge)) {
            val kwh = VoltVehicle.planningEstimator(clock()).routeKwh(corridor.segments)
            roadFor = listOf(corridor.lengthKm.roundToInt(), kwh.roundToInt())
        }
        val inputs = listOf(
            TripKey.startPlace(start.latitude, start.longitude), finish, socPercent.roundToInt(), vehicle.id,
            vehicle.chargeChoice, stay, charging.known?.date, roadFor,
        )
        if (inputs == madeFor) return
        madeFor = inputs
        val trip = trip(corridor, socPercent, start, end, PlannerPreferences.of(vehicle.chargeChoice))
        shown = Shown(finish, stay, DestinationCharge.advise(stay, trip), DestinationCharge.worthAsking(stay, trip))
    }

    /** [prefs] with the level to keep at the destination [finish]. */
    internal fun applied(prefs: PlannerPreferences, finish: String?): PlannerPreferences {
        val advice = shown?.takeIf { it.finish == finish }?.advice ?: return prefs
        return prefs.copy(arrivalMinSocPercent = advice.arrivalPercent)
    }

    internal fun onRoute(prefs: PlannerPreferences): PlannerPreferences = applied(prefs, finish())

    /**
     * While driving a charger at the destination avoids a needless proposal; a level wished for the way back is no
     * reason to interrupt the driver.
     */
    internal fun whileDriving(prefs: PlannerPreferences): PlannerPreferences =
        prefs.copy(arrivalMinSocPercent = min(prefs.arrivalMinSocPercent, onRoute(prefs).arrivalMinSocPercent))

    /** Level on arriving the way back counts on; null when it is not covered. */
    internal fun returnNeedsPercent(): Double? =
        shown?.takeIf { it.finish == finish() }?.advice?.returnNeedsPercent

    /** Level on arriving that spares a charge on the way back; null without one. */
    internal fun wayBackPercent(corridor: RouteCorridor, socPercent: Double): Double? {
        val vehicle = phone.selected ?: return null
        val points = map.points()
        val end = points.lastOrNull() ?: return null
        val stay = stay(TripKey.place(end.latitude, end.longitude), end)
        if (!stay.returnPlanned) return null
        val prefs = PlannerPreferences.of(vehicle.chargeChoice)
        return DestinationCharge.wayBackPercent(stay, trip(corridor, socPercent, points.first(), end, prefs))
    }

    /** The driver said once that the car charges here: Home, Work or a destination. */
    internal fun chargesAt(latitude: Double, longitude: Double, withinKm: Double): Boolean {
        fun isHere(lat: Double, lon: Double) = kmBetween(latitude, longitude, lat, lon) <= withinKm
        val usual = ShortcutKind.entries.any { kind ->
            places.chargeKw(kind) > 0 && places.get(kind)?.let { isHere(it.latitude, it.longitude) } == true
        }
        return usual || stays().any { (key, said) ->
            decode(said)?.charge == OnSiteCharge.YES && position(key)?.let { isHere(it.first, it.second) } == true
        }
    }

    private fun finish(): String? = map.points().lastOrNull()?.let { TripKey.place(it.latitude, it.longitude) }

    private fun stay(finish: String, end: PhonePoint): DestinationStay {
        fun kmTo(lat: Double, lon: Double) = kmBetween(end.latitude, end.longitude, lat, lon)
        val kind = ShortcutKind.entries.firstOrNull { k ->
            places.get(k)?.let { kmTo(it.latitude, it.longitude) <= SAME_PLACE_KM } == true
        }
        // The same place picked by its address one day and by its name the next is a few metres away.
        val kept = stays()
        val same = kept.firstOrNull { it.first == finish }
            ?: kept.lastOrNull { (key, _) -> position(key)?.let { kmTo(it.first, it.second) <= SAME_STAY_KM } == true }
        val said = same?.let { decode(it.second) }
            ?: DestinationStay(returnPlanned = places.get(ShortcutKind.HOME) != null && kind != ShortcutKind.HOME)
        val usualKw = kind?.let(places::chargeKw)?.takeIf { it > 0 } ?: return said
        return said.copy(charge = said.charge ?: OnSiteCharge.YES, kw = said.kw ?: usualKw)
    }

    private fun trip(
        corridor: RouteCorridor,
        socPercent: Double,
        start: PhonePoint,
        end: PhonePoint,
        prefs: PlannerPreferences,
    ): DestinationCharge.Trip {
        val now = clock()
        val profile = VoltVehicle.planningProfile(now)
        val estimator = VoltVehicle.planningEstimator(now)
        fun percent(kwh: Double) = kwh / profile.usableCapacityKwh * 100
        val out = percent(estimator.routeKwh(corridor.segments))
        val perKm = if (corridor.lengthKm > 0) out / corridor.lengthKm else 0.0
        val home = places.get(ShortcutKind.HOME)
            ?.takeIf { kmBetween(it.latitude, it.longitude, start.latitude, start.longitude) > SAME_START_KM }
        val back = if (home == null) {
            percent(estimator.routeKwh(DestinationCharge.reversed(corridor.segments)))
        } else {
            kmBetween(home.latitude, home.longitude, end.latitude, end.longitude) * ROAD_FACTOR * perKm
        }
        val public = charging.known?.index?.stationsNear(end.latitude, end.longitude, PUBLIC_RADIUS_KM).orEmpty()
            .filter { it.maxPowerKw >= PUBLIC_MIN_KW && it.connectors.any { c -> c in profile.connectors } }
            .minOfOrNull { kmBetween(end.latitude, end.longitude, it.lat, it.lon) }
        return DestinationCharge.Trip(
            withoutStopPercent = socPercent - out,
            wishPercent = prefs.arrivalMinSocPercent,
            imposed = prefs.strictArrivalReserve || prefs.choice.arrivalReservePercent != null,
            strict = prefs.strictArrivalReserve,
            stationMinPercent = prefs.stationMinSocPercent,
            usableKwh = profile.usableCapacityKwh,
            carAcKw = profile.maxAcKw,
            returnPercent = back,
            toPublicPercent = public?.let { it * ROAD_FACTOR * perKm },
            returnRough = home != null,
            perKmPercent = perKm,
        )
    }

    /** « place|stay|when » */
    private fun stays(): List<Pair<String, String>> = file.takeIf { it.isFile }?.readText().orEmpty().lines()
        .filter { '|' in it }.map { it.substringBefore('|') to it.substringAfter('|') }

    private fun position(key: String): Pair<Double, Double>? {
        val (lat, lon) = key.split(',').map { it.toDoubleOrNull() }.takeIf { it.size == 2 } ?: return null
        return if (lat == null || lon == null) null else lat to lon
    }

    private fun decode(said: String): DestinationStay? {
        val atMs = said.substringAfter('|', "").toLongOrNull() ?: 0L
        return DestinationStay.decode(said.substringBefore('|'))?.asOf(clock() - atMs)
    }

    private companion object {
        const val MAX_STAYS = 60
        const val SAME_PLACE_KM = 0.3
        const val SAME_STAY_KM = 0.05
        const val SAME_START_KM = 2.0
        const val ROAD_FACTOR = 1.35
        const val PUBLIC_RADIUS_KM = 40.0
        const val PUBLIC_MIN_KW = 22.0
    }
}

private const val MIN_PER_H = 60.0
