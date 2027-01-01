package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.StringUtils
import fr.hexoria.volt.app.voice.spokenContext
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.announce.AnnouncementUrgency
import fr.hexoria.volt.ev.announce.DriverAnnouncement
import fr.hexoria.volt.ev.announce.DriverAnnouncements
import fr.hexoria.volt.ev.announce.PendingAnnouncement
import fr.hexoria.volt.ev.charge.SlowChargers
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.nav.AreaOffer
import fr.hexoria.volt.ev.nav.MotorwayArea
import fr.hexoria.volt.ev.nav.MotorwayAreaWatch
import fr.hexoria.volt.ev.nav.MotorwayAreas
import fr.hexoria.volt.ev.trip.TripQuestions
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * « Aire dans 10 km, avec recharge et restauration » on a long trip. The map gives the areas near the road ahead, the
 * router keeps those this carriageway reaches ([MotorwayAreas]), [MotorwayAreaWatch] tells which one to show and say.
 * Main thread, the search on a worker.
 */
object VoltMotorwayAreas {
    const val KEY = "volt_motorway_areas"

    /** The trip found long: what is left of it no longer tells, after a stop or once taken up again. */
    private const val KEY_LONG_TRIP = "volt_motorway_areas_trip"
    private const val TAG = "VoltAreas"
    private const val VOICE_ID_PREFIX = "volt.area."

    /** At motorway speed the distance said is 1.5 km off after that. */
    private const val VOICE_VALIDITY_MS = 45_000L
    private const val SEARCH_M = 40_000.0

    /** Searched again when less than this is known ahead: before the first distance anything is told at. */
    private const val KEEP_M = 15_000.0
    private const val RETRY_MS = 30_000L
    private const val ANSWER_MARGIN_S = 1.0
    private const val MIN_CHARGE_KW = SlowChargers.LIMIT_KW
    private const val POINT_FIELDS = 5
    private const val M_PER_KM = 1000.0

    /** The part of the route a search looks at. */
    private class Stretch(val points: List<RoutePoint>, val fromM: Double, val toM: Double)

    /** What the car can use, read on the main thread. */
    private class Car(val profile: VehicleProfile?, val burnsFuel: Boolean)

    @VisibleForTesting
    internal var worker: (Runnable) -> Unit = Executors.newSingleThreadExecutor {
        Thread(it, "volt-areas").apply { isDaemon = true }
    }::execute
    private val main = Handler(Looper.getMainLooper())

    private val watch = MotorwayAreaWatch()
    private val voice = PendingAnnouncement()
    private var listening = false
    private var longTrip = false

    /** Changes with the route: the answer to a search on the previous one is thrown away. */
    private var generation = 0
    private var areas = emptyList<MotorwayArea>()
    private var routeM = 0.0
    private var searchedToM = 0.0
    private var searching = false
    private var notBeforeMs = 0L
    private var ahead: MotorwayAreaWatch.Ahead? = null

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        val app = context.applicationContext
        if (!isEnabled(app) || !RoutingController.get().isVehicleRouterType || !isLongTrip(app, info)) {
            ahead = null
            voice.clear()
            return
        }
        startListening()
        val now = SystemClock.elapsedRealtime()
        val passedM = Framework.nativeGetRouteDistanceFromBeginM()
        if (passedM < 0) return
        if (!searching && now >= notBeforeMs && needsMore(passedM)) search(app, passedM)

        val stops = Framework.nativeGetRoutePoints().filter { !it.mIsPassed }.map { it.mLat to it.mLon }
        val told = watch.update(areas, passedM, routeM, stops)
        ahead = told.shown
        told.say?.let { next ->
            val text = spoken(spokenContext(app), next.area, next.distanceM)
            Log.i(TAG, "Said: $text")
            voice.set(
                DriverAnnouncement(
                    VOICE_ID_PREFIX + next.area.id,
                    text,
                    AnnouncementUrgency.SECONDARY,
                    VOICE_VALIDITY_MS,
                ),
                now,
            )
        }
        val speed = MwmApplication.from(app).locationHelper.savedLocation?.takeIf { it.hasSpeed() }?.speed?.toDouble()
        voice.flush(now, speed, DriverAnnouncements::submit)
    }

    /** The line of the navigation panel, or null. */
    @JvmStatic
    fun banner(context: Context): String? {
        val shown = ahead ?: return null
        val title = context.getString(
            R.string.volt_area_banner,
            name(context, shown.area),
            StringUtils.nativeFormatDistance(shown.distanceM).toString(context),
        )
        val offers = offers(context, shown.area)
        return if (offers.isEmpty()) {
            title
        } else {
            "$title\n${offers.joinToString(
                " · ",
            ).replaceFirstChar(Char::uppercase)}"
        }
    }

    /** Navigation stopped. */
    @MainThread
    @JvmStatic
    fun reset() {
        onNewRoute()
        watch.reset()
        voice.clear()
        ahead = null
        longTrip = false
    }

    private fun isEnabled(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY, true)

    private fun isLongTrip(context: Context, info: RoutingInfo): Boolean {
        if (longTrip) return true
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val trip = VoltTripResume.liveTripId()
        val charges = Framework.nativeGetRoutePoints().count { !it.mIsPassed && VoltAutoStops.isChargingStop(it) }
        val long = TripQuestions.isLong(TripQuestions.Trip(info.totalTimeInSeconds.toDouble(), charges))
        if (long && trip != null) prefs.edit { putString(KEY_LONG_TRIP, trip) }
        longTrip = long || (trip != null && trip == prefs.getString(KEY_LONG_TRIP, null))
        return longTrip
    }

    private fun startListening() {
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener { onNewRoute() }
    }

    private fun onNewRoute() {
        generation++
        areas = emptyList()
        routeM = 0.0
        searchedToM = 0.0
        searching = false
        notBeforeMs = 0L
    }

    /** Nothing is known of a new route yet, not even its length. */
    private fun needsMore(passedM: Double) =
        searchedToM == 0.0 || (searchedToM < routeM && searchedToM - passedM < KEEP_M)

    private fun search(context: Context, passedM: Double) {
        val stretch = stretch(maxOf(passedM, searchedToM)) ?: return
        val vehicle = VoltGarage.selected(context)
        val car = Car(
            vehicle?.batteryProfile()?.let { VoltVehicle.planningProfile() },
            vehicle?.powertrain != Powertrain.ELECTRIC,
        )
        val asked = generation
        searching = true
        worker {
            val found = runCatching { find(stretch, car) }
                .onFailure { Log.e(TAG, "Areas not read", it) }
                .getOrDefault(emptyList())
            main.post { if (asked == generation) check(found, stretch.toM, asked) }
        }
    }

    /** The route from [fromM] on, read again each time: it is a few arrays, needed once every 25 km. */
    private fun stretch(fromM: Double): Stretch? {
        val flat = Framework.nativeGetRouteEnergyProfile() ?: return null
        val count = flat.size / POINT_FIELDS
        if (count < 2) return null
        routeM = flat[(count - 1) * POINT_FIELDS + 2]
        val toM = minOf(fromM + SEARCH_M, routeM)
        // One point more on each side: the stretch starts and ends inside a segment.
        val first = ((0 until count).firstOrNull { flat[it * POINT_FIELDS + 2] > fromM } ?: count - 1).minus(1)
        val last = (0 until count).firstOrNull { flat[it * POINT_FIELDS + 2] >= toM } ?: (count - 1)
        val range = first.coerceAtLeast(0)..last
        val points = range.map {
            val o = it * POINT_FIELDS
            RoutePoint(flat[o], flat[o + 1], flat[o + 2], flat[o + 3])
        }
        return Stretch(points, fromM, toM)
    }

    /** Worker thread: reads the map. */
    private fun find(stretch: Stretch, car: Car): List<MotorwayArea> {
        if (stretch.points.size < 2) return emptyList()
        val polyline = DoubleArray(stretch.points.size * 2) { i ->
            stretch.points[i / 2].let { if (i % 2 == 0) it.lat else it.lon }
        }
        val lines = Framework.nativeVoltMotorwayAreasAlong(polyline)
        return MotorwayAreas.parse(lines.asIterable(), stretch.points.first().distM)
            .filter { it.routeM > stretch.fromM && it.routeM <= stretch.toM }
            .filter { MotorwayAreas.onFastRoad(stretch.points, it.routeM) }
            .map { area ->
                val chargers = VoltRouteCharging.stationsNear(area.lat, area.lon, area.reachM / M_PER_KM)
                val seen = if (car.burnsFuel) area else area.copy(offers = area.offers - AreaOffer.FUEL)
                MotorwayAreas.withChargers(seen, stretch.points, chargers.filter { car.canUse(it) })
            }
    }

    /** A charger not confirmed, or too slow for a stop, is not told. */
    private fun Car.canUse(station: ChargingStation) =
        profile != null && !station.toConfirm && station.powerForKw(profile) >= MIN_CHARGE_KW

    /** Asks the router which of [found] this carriageway reaches: two areas often face each other. */
    private fun check(found: List<MotorwayArea>, toM: Double, asked: Int) {
        if (found.isEmpty()) return done(MotorwayAreas.Checked(emptyList(), emptyList()), toM)
        val id = Framework.nativeVoltRequestStationAccess(MotorwayAreas.encode(found), StationAccess.BUDGET_S)
        if (id == 0L) return done(MotorwayAreas.checked(found, null), toM)
        worker {
            val flat = Framework.nativeVoltTakeStationAccess(id, StationAccess.BUDGET_S + ANSWER_MARGIN_S)
            val checked = MotorwayAreas.checked(found, flat)
            main.post { if (asked == generation) done(checked, toM) }
        }
    }

    private fun done(checked: MotorwayAreas.Checked, toM: Double) {
        searching = false
        areas = (areas + checked.reached).distinctBy { it.id }
        // Without an answer for one of them, nothing is said of it: the stretch is searched again from there.
        val unanswered = checked.unanswered.minOfOrNull { it.routeM }
        searchedToM = if (unanswered == null) toM else maxOf(searchedToM, unanswered - 1)
        if (unanswered != null) notBeforeMs = SystemClock.elapsedRealtime() + RETRY_MS
        Log.i(TAG, "${checked.reached.size} areas up to ${(toM / M_PER_KM).roundToInt()} km, next at $unanswered")
    }

    private fun name(context: Context, area: MotorwayArea): String = area.name.ifEmpty {
        context.getString(if (area.services) R.string.volt_area_services else R.string.volt_area_rest)
    }

    private fun spoken(context: Context, area: MotorwayArea, distanceM: Double): String {
        val km = (distanceM / M_PER_KM).roundToInt()
        val offers = offers(context, area)
        val name = name(context, area)
        if (offers.isEmpty()) return context.getString(R.string.volt_area_spoken, name, km)
        val list = if (offers.size == 1) {
            offers.single()
        } else {
            context.getString(R.string.volt_area_and, offers.dropLast(1).joinToString(", "), offers.last())
        }
        return context.getString(R.string.volt_area_spoken_with, name, km, list)
    }

    private fun offers(context: Context, area: MotorwayArea): List<String> =
        AreaOffer.entries.filter { it in area.offers }.map {
            context.getString(
                when (it) {
                    AreaOffer.CHARGE -> R.string.volt_area_charge
                    AreaOffer.FOOD -> R.string.volt_area_food
                    AreaOffer.FUEL -> R.string.volt_area_fuel
                    AreaOffer.TOILETS -> R.string.volt_area_toilets
                },
            )
        }
}
