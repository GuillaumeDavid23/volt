package fr.hexoria.volt.app

import android.content.Context
import android.location.Location
import android.util.Log
import androidx.core.content.edit
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.R as CoreR
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.search.VoltOnlineSearch
import fr.hexoria.volt.app.ui.home.VoltPlaceStore
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.places.PlaceShortcut
import fr.hexoria.volt.ev.places.ShortcutKind
import fr.hexoria.volt.ev.trip.DestinationCharge
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.OnSiteCharge
import fr.hexoria.volt.ev.trip.TripKey
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Alpha 6, section 7: the charge at the destination and the way back, in the plan of an electric trip. Home and work
 * are said once ([VoltUsualCharge]); elsewhere one question is asked, only when its answer changes the trip. Answers
 * stay on the phone, by destination. Main thread.
 */
object VoltDestinationCharge {
    private const val TAG = "VoltTrip"
    private const val PREFS = "volt_places"
    private const val KEY = "stays"
    private const val MAX_STAYS = 60
    private const val SAME_PLACE_KM = 0.3
    private const val SAME_STAY_KM = 0.05
    private const val SAME_START_KM = 2.0
    private const val ROAD_FACTOR = 1.35
    private const val PUBLIC_RADIUS_KM = 40.0
    private const val PUBLIC_MIN_KW = 22.0
    private const val PERCENT = 100.0
    private val WITHOUT_CHARGER = setOf(OnSiteCharge.NO, OnSiteCharge.UNKNOWN)
    private const val M_PER_KM = 1000.0

    /** The destination on screen and what comes of it; kept while nothing it depends on changes. */
    class Shown(
        val finish: String,
        val stay: DestinationStay,
        val advice: DestinationCharge.Advice,
        val nearest: PublicCharger? = null,
        /** Not a precise place: see [isTown]. */
        val town: Boolean = false,
    )

    /** The public charger nearest to the destination that suits the car. */
    class PublicCharger(val name: String?, val km: Double)

    var shown: Shown? = null
        private set
    private var madeFor: List<Any?>? = null

    /** What is said of the destination, the last answer included, which [shown] waits for a plan to take. */
    private var said: DestinationStay? = null
    private var isHome = false
    private var town = false

    /** Whether a long trip asks about charging there, a wider question than [asking]. */
    internal val decides: Boolean get() = judged && matters
    private var matters = false

    /** The plan of the destination on screen has begun: what is asked about it is known. */
    internal val judged: Boolean get() = shown?.finish == VoltTripPrep.finishKey()

    /** The car cannot charge there, or perhaps not, and nothing was said of what it does then. */
    internal val afterAsked: Boolean
        get() = judged && !isHome && !town && said?.let { it.charge in WITHOUT_CHARGER && it.aroundKm == null } == true

    /** The road itself, looked at only while no charging stop is on it. */
    private var roadFor: List<Any?>? = null

    /**
     * Before each plan. The route through the chargers must not move the reserve: the trip counts, not its length.
     * Another variant without stops, or weather that changes what it takes, does.
     */
    internal fun prepare(context: Context, corridor: RouteCorridor, socPercent: Double) {
        listen()
        val points = Framework.nativeGetRoutePoints()
        val start = points.first()
        val end = points.last()
        val finish = TripKey.place(end.mLat, end.mLon)
        val stay = stay(context, finish, end)
        said = stay
        isHome = VoltPlaceStore.get(context, ShortcutKind.HOME)?.isAt(end) == true
        town = isTown(context, end)
        val vehicle = VoltGarage.selected(context) ?: return
        val bare = points.none { VoltAutoStops.isChargingStop(it) }
        if (bare || roadFor == null) {
            val kwh = VoltVehicle.planningEstimator().routeKwh(corridor.segments)
            roadFor = listOf(corridor.lengthKm.roundToInt(), kwh.roundToInt())
        }
        val inputs = listOf(
            TripKey.startPlace(start.mLat, start.mLon),
            finish,
            socPercent.roundToInt(),
            vehicle.id,
            vehicle.chargeChoice,
            stay,
            town,
            VoltRouteCharging.packDate,
            roadFor,
        )
        if (inputs == madeFor) return
        madeFor = inputs
        val trip = trip(context, corridor, socPercent, start to end, PlannerPreferences.of(vehicle.chargeChoice))
        val advice = DestinationCharge.advise(stay, trip)
        shown = Shown(finish, stay, advice, nearestPublic(end), town)
        val decides = if (town) {
            DestinationCharge.wayBackDecides(stay, trip)
        } else {
            DestinationCharge.decidesWhatFollows(stay, trip)
        }
        val worthAsking = if (town) {
            DestinationCharge.wayBackWorthAsking(stay, trip)
        } else {
            DestinationCharge.worthAsking(stay, trip)
        }
        matters = finish != passedFor && decides
        Log.i(TAG, "Destination: ${stay.charge}, return ${stay.returnPlanned}: arrive at ${advice.arrivalPercent} %")
        if (finish != passedFor && worthAsking) ask(context, finish, stay) else withdraw()
    }

    /** The destination to ask « Can you charge there? » about, while the answer changes the trip; null otherwise. */
    @JvmStatic
    var asking: String? = null
        private set

    /** The answer to [asking], from the questions of the trip preparation. */
    @JvmStatic
    fun answer(context: Context, charge: OnSiteCharge) {
        val stay = said ?: return
        withdraw()
        set(context, stay.copy(charge = charge))
    }

    /** The answer about a town: « Faut-il prévoir le retour ? ». */
    internal fun answerWayBack(context: Context, returns: Boolean) {
        val stay = said ?: return
        withdraw()
        set(context, stay.answered(returns))
    }

    /**
     * The destination is a town, a village or a district, not an address or a place with a name: nobody can say
     * whether the car will charge « sur place ». Told by the type the search gave it, in the language of the app, or by
     * the online search.
     */
    internal fun isTown(context: Context): Boolean =
        Framework.nativeGetRoutePoints().lastOrNull()?.let { isTown(context, it) } == true

    private fun isTown(context: Context, end: RouteMarkData): Boolean {
        val type = end.mSubtitle?.substringBefore(TYPE_SEPARATOR)?.trim().orEmpty()
        val said = type.isNotEmpty() && TOWN_TYPES.any { context.getString(it).equals(type, ignoreCase = true) }
        if (!said && !VoltOnlineSearch.isTown(end.mLat, end.mLon)) return false
        return ShortcutKind.entries.none { VoltPlaceStore.get(context, it)?.isAt(end) == true }
    }

    /** What the car does once there: [aroundKm] on site, then the way back or not. */
    internal fun answerAfter(context: Context, returns: Boolean, aroundKm: Int) {
        set(context, (said ?: return).copy(returnPlanned = returns, aroundKm = aroundKm))
    }

    /** The driver passed the question: it is not put again on this trip, only offered under « Détails ». */
    internal fun pass(finish: String) {
        passedFor = finish
        matters = false
        withdraw()
    }

    /** The preparation is over: the question may come back another day. */
    internal fun forgetPassed() {
        passedFor = null
    }

    internal var passedFor: String? = null
        private set

    /** [prefs] with the level to keep at the destination of the trip being planned. */
    fun applied(prefs: PlannerPreferences, finish: String): PlannerPreferences {
        val advice = shown?.takeIf { it.finish == finish }?.advice ?: return prefs
        return prefs.copy(arrivalMinSocPercent = advice.arrivalPercent)
    }

    /**
     * While driving a charger at the destination avoids a needless proposal; a level wished for the way back is no
     * reason to interrupt the driver.
     */
    internal fun whileDriving(prefs: PlannerPreferences): PlannerPreferences =
        prefs.copy(arrivalMinSocPercent = min(prefs.arrivalMinSocPercent, onRoute(prefs).arrivalMinSocPercent))

    /** [applied] for the destination of the route on screen. */
    internal fun onRoute(prefs: PlannerPreferences): PlannerPreferences {
        val end = Framework.nativeGetRoutePoints().lastOrNull() ?: return prefs
        return applied(prefs, TripKey.place(end.mLat, end.mLon))
    }

    /** Level on arriving the way back counts on, for the destination being driven to; null when it is not covered. */
    internal fun returnNeedsPercent(): Double? = atTheEnd()?.advice?.returnNeedsPercent

    /** The driver said the car can charge at the destination being driven to. */
    internal fun chargesThere(): Boolean = atTheEnd()?.stay?.charge == OnSiteCharge.YES

    private fun atTheEnd(): Shown? {
        val end = Framework.nativeGetRoutePoints().lastOrNull() ?: return null
        return shown?.takeIf { it.finish == TripKey.place(end.mLat, end.mLon) }
    }

    /** Level on arriving that spares a charge on the way back from the destination of [corridor]; null without one. */
    internal fun wayBackPercent(context: Context, corridor: RouteCorridor, socPercent: Double): Double? {
        val points = Framework.nativeGetRoutePoints()
        val start = points.firstOrNull() ?: return null
        val end = points.last()
        val vehicle = VoltGarage.selected(context) ?: return null
        val stay = stay(context, TripKey.place(end.mLat, end.mLon), end)
        if (!stay.returnPlanned) return null
        val prefs = PlannerPreferences.of(vehicle.chargeChoice)
        return DestinationCharge.wayBackPercent(
            stay,
            trip(context, corridor, socPercent, start to end, prefs),
        )
    }

    /** The driver said more about the destination on screen. */
    fun set(context: Context, stay: DestinationStay) {
        val finish = shown?.finish ?: return
        said = stay
        matters = matters && stay.charge == null && stay.aroundKm == null
        val written = "${stay.encode()}|${System.currentTimeMillis()}"
        val kept = stays(context).filterNot { it.first == finish }.takeLast(MAX_STAYS - 1) + (finish to written)
        prefs(context).edit { putString(KEY, kept.joinToString("\n") { "${it.first}|${it.second}" }) }
        VoltTripPrep.onInputsChanged()
    }

    private fun stay(context: Context, finish: String, end: RouteMarkData): DestinationStay {
        val home = VoltPlaceStore.get(context, ShortcutKind.HOME)
        val kind = ShortcutKind.entries.firstOrNull { VoltPlaceStore.get(context, it)?.isAt(end) == true }
        // The same place picked by its address one day and by its name the next is a few metres away.
        val kept = stays(context)
        val before = (kept.firstOrNull { it.first == finish } ?: kept.lastOrNull { near(end, it.first, SAME_STAY_KM) })
            ?.let { decode(it.second) }
            ?: DestinationStay(returnPlanned = home != null && kind != ShortcutKind.HOME)
        val usualKw = kind?.let { VoltUsualCharge.kw(context, it) } ?: return before
        return before.copy(charge = before.charge ?: OnSiteCharge.YES, kw = before.kw ?: usualKw)
    }

    /** The driver said once that the car can charge at the place [isHere] tells. */
    internal fun saidToCharge(context: Context, isHere: (Double, Double) -> Boolean): Boolean =
        stays(context).any { (key, said) ->
            decode(said)?.charge == OnSiteCharge.YES && position(key)?.let { isHere(it.first, it.second) } == true
        }

    private fun near(end: RouteMarkData, key: String, km: Double): Boolean =
        position(key)?.let { straightKm(end, it.first, it.second) <= km } == true

    private fun position(key: String): Pair<Double, Double>? {
        val (lat, lon) = key.split(',').map { it.toDoubleOrNull() }.takeIf { it.size == 2 } ?: return null
        return if (lat == null || lon == null) null else lat to lon
    }

    /** « stay|when »; without a date it was said by an older version, for another visit. */
    private fun decode(said: String): DestinationStay? {
        val atMs = said.substringAfter('|', "").toLongOrNull() ?: 0L
        return DestinationStay.decode(said.substringBefore('|'))?.asOf(System.currentTimeMillis() - atMs)
    }

    private fun trip(
        context: Context,
        corridor: RouteCorridor,
        socPercent: Double,
        ends: Pair<RouteMarkData, RouteMarkData>,
        prefs: PlannerPreferences,
    ): DestinationCharge.Trip {
        val (start, end) = ends
        val profile = VoltVehicle.planningProfile()
        val estimator = VoltVehicle.planningEstimator()
        fun percent(kwh: Double) = kwh / profile.usableCapacityKwh * PERCENT
        val out = percent(estimator.routeKwh(corridor.segments))
        val perKm = if (corridor.lengthKm > 0) out / corridor.lengthKm else 0.0
        val home = VoltPlaceStore.get(context, ShortcutKind.HOME)
        val sameRoad = home == null || home.straightLineKmFrom(start.mLat, start.mLon) <= SAME_START_KM
        val back = if (home == null || sameRoad) {
            percent(estimator.routeKwh(DestinationCharge.reversed(corridor.segments)))
        } else {
            home.straightLineKmFrom(end.mLat, end.mLon) * ROAD_FACTOR * perKm
        }
        return DestinationCharge.Trip(
            withoutStopPercent = socPercent - out,
            wishPercent = prefs.arrivalMinSocPercent,
            imposed = prefs.strictArrivalReserve || prefs.choice.arrivalReservePercent != null,
            stationMinPercent = prefs.stationMinSocPercent,
            usableKwh = profile.usableCapacityKwh,
            carAcKw = profile.maxAcKw,
            returnPercent = back,
            toPublicPercent = nearestPublic(end)?.let { it.km * ROAD_FACTOR * perKm },
            returnRough = !sameRoad,
            strict = prefs.strictArrivalReserve,
            perKmPercent = perKm,
        )
    }

    private fun nearestPublic(end: RouteMarkData): PublicCharger? {
        val connectors = VoltVehicle.planningProfile().connectors
        return VoltRouteCharging.stationsNear(end.mLat, end.mLon, PUBLIC_RADIUS_KM)
            .filter { it.maxPowerKw >= PUBLIC_MIN_KW && it.connectors.any { c -> c in connectors } }
            .map { PublicCharger(ChargerNames.readable(it), straightKm(end, it.lat, it.lon)) }
            .minByOrNull { it.km }
    }

    private fun straightKm(from: RouteMarkData, lat: Double, lon: Double): Double {
        val meters = FloatArray(1)
        Location.distanceBetween(from.mLat, from.mLon, lat, lon, meters)
        return meters[0] / M_PER_KM
    }

    private fun ask(context: Context, finish: String, stay: DestinationStay) {
        val name = VoltNavTrip.destinationName()
        if (town) {
            DriverQuestions.board.withdraw(QUESTION_ID)
            DriverQuestions.board.ask(DriverQuestion.WayBack(name)) { answer ->
                if (shown?.finish == finish) set(context, stay.answered(answer == DriverAnswer.Yes))
            }
            return
        }
        DriverQuestions.board.withdraw(TOWN_QUESTION_ID)
        asking = name.orEmpty()
        DriverQuestions.board.ask(DriverQuestion.ChargeThere(name)) { answer ->
            val charge = when (answer) {
                DriverAnswer.Yes -> OnSiteCharge.YES
                DriverAnswer.No -> OnSiteCharge.NO
                else -> OnSiteCharge.UNKNOWN
            }
            asking = null
            if (shown?.finish == finish) set(context, stay.copy(charge = charge))
        }
    }

    private fun withdraw() {
        asking = null
        DriverQuestions.board.withdraw(QUESTION_ID)
        DriverQuestions.board.withdraw(TOWN_QUESTION_ID)
    }

    private var listening = false

    /** Asked while the trip is prepared only: on the road, or on another screen, it is out of place. */
    private fun listen() {
        if (listening) return
        listening = true
        RoutingController.get().addNavigationStateListener { withdraw() }
        VoltTripPrep.addListener { if (!VoltTripPrep.applies()) withdraw() }
    }

    private fun PlaceShortcut.isAt(p: RouteMarkData) = straightLineKmFrom(p.mLat, p.mLon) <= SAME_PLACE_KM

    private fun stays(context: Context): List<Pair<String, String>> = prefs(context).getString(KEY, null).orEmpty()
        .lines().filter { '|' in it }.map { it.substringBefore('|') to it.substringAfter('|') }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private const val QUESTION_ID = "charge-there"
    private const val TOWN_QUESTION_ID = "way-back"

    /** feature::kFieldsSeparator, between the type of a place and what else is said of it. */
    private const val TYPE_SEPARATOR = '•'
    private val TOWN_TYPES = listOf(
        CoreR.string.type_place_city,
        CoreR.string.type_place_city_capital,
        CoreR.string.type_place_city_capital_2,
        CoreR.string.type_place_town,
        CoreR.string.type_place_village,
        CoreR.string.type_place_hamlet,
        CoreR.string.type_place_locality,
        CoreR.string.type_place_suburb,
        CoreR.string.type_place_quarter,
        CoreR.string.type_place_neighbourhood,
        CoreR.string.type_place_county,
        CoreR.string.type_place_region,
        CoreR.string.type_place_state,
        CoreR.string.type_place_country,
        CoreR.string.type_place_island,
    )
}
