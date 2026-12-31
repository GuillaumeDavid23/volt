package fr.hexoria.volt.app.smart

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltRouteAlternatives
import fr.hexoria.volt.app.VoltSpareCharge
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.app.traffic.TrafficCenter
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.smart.KnownRoute
import fr.hexoria.volt.ev.smart.LiveRoute
import fr.hexoria.volt.ev.smart.LiveRoutes
import fr.hexoria.volt.ev.smart.LiveTopic
import fr.hexoria.volt.ev.smart.TripAdvice
import java.util.concurrent.Executors

/**
 * « Autre itinéraire : 12 min de moins » while driving: the routes offered before leaving, compared again when the
 * traffic measured ahead changes things ([LiveRoutes]). Only on a trip without any stop left, and never without a yes.
 * Main thread, the comparison on a worker.
 */
internal object VoltLiveRoutes {
    private const val TAG = "VoltLiveRoutes"
    private const val QUESTION_ID = "other-route"
    private const val LOOK_MS = 10_000L
    private const val GIVE_UP_MS = 180_000L
    private const val FIELDS = 5
    private val TOPICS = listOf(LiveTopic.FASTER_ROUTE, LiveTopic.CHEAPER_ROUTE)

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "volt-live-routes").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    /** The routes of the trip to this finish, as they were offered. */
    private var known: Pair<String, List<KnownRoute>>? = null

    /** The route being driven, read again after each rebuild. */
    private var driven: List<RoutePoint>? = null
    private var lookedMs: Long? = null
    private var looking = false

    /** What was found last, for the log. */
    private var told = 0
    private var listening = false

    /** The route the driver just took, until it is there. */
    private var taking: Pair<Int, Long>? = null

    /** The preparation shows these routes: kept for the road. */
    fun remember(advice: TripAdvice) {
        val finish = VoltTripPrep.finishKey() ?: return
        val routes = (advice.cards.map { it.route } + advice.others.map { it.route }).distinctBy { it.id.variant }
        val same = known?.takeIf { it.first == finish }?.second?.map { it.figures } == routes
        if (same || routes.size < 2) return
        known = finish to routes.mapNotNull { r ->
            VoltRouteAlternatives.profile(r.option)?.let { KnownRoute(r, points(it)) }
        }
    }

    /** At each step of a guidance that follows its route. */
    fun onNavigationUpdate(context: Context) {
        val now = SystemClock.elapsedRealtime()
        checkTaken(context, now)
        if (looking || lookedMs?.let { now - it < LOOK_MS } == true) return
        lookedMs = now
        listen()
        val routes = known?.takeIf { it.first == VoltTripPrep.finishKey() }?.second?.takeIf { it.size > 1 }
        val measures = routes?.let { TrafficCenter.measures(context) }
        val route = if (measures != null && taking == null && ready(context)) route() else null
        if (routes == null || measures == null || route == null) return none(now)
        val passedM = Framework.nativeGetRouteDistanceFromBeginM()
        looking = true
        worker.execute {
            val engine = LiveRoutes(measures.first, measures.second)
            val found = engine.find(route, passedM, routes, System.currentTimeMillis())
            main.post {
                looking = false
                // Built again meanwhile: this says nothing of the new route.
                if (found.size != told) Log.i(TAG, "Of ${routes.size} routes, worth taking now: $found")
                told = found.size
                if (route === driven) propose(context, found, now) else none(now)
            }
        }
    }

    private fun ready(context: Context) = VoltSmart.isOn(context) && VoltSpareCharge.pointsAhead().isEmpty()

    private fun route(): List<RoutePoint>? =
        driven ?: Framework.nativeGetRouteEnergyProfile()?.let(::points)?.takeIf { it.size > 1 }?.also { driven = it }

    @VisibleForTesting
    internal fun propose(context: Context, found: List<LiveRoute>, now: Long) {
        val best = found.maxWithOrNull(compareBy({ it.topic == LiveTopic.FASTER_ROUTE }, { it.savedS }))
            ?: return none(now)
        TOPICS.filter { it != best.topic }.forEach { VoltLiveAdvice.none(now, it) }
        if (!VoltLiveAdvice.mayAsk(context, best.proposal, now)) return withdraw()
        DriverQuestions.board.ask(DriverQuestion.OtherRoute(best)) { answer ->
            if (answer == DriverAnswer.Yes) take(context, best) else VoltLiveAdvice.refused(context, best.proposal, now)
        }
    }

    private fun take(context: Context, route: LiveRoute) {
        Log.i(TAG, "Another route taken at the driver's request: ${route.topic}")
        if (Framework.nativeFollowVoltVariant(route.variant)) {
            taking = route.variant to SystemClock.elapsedRealtime()
            tell(context, R.string.volt_route_changing, DriverNotice.CHANGING_ROUTE)
        } else {
            tell(context, R.string.volt_route_not_changed, DriverNotice.ROUTE_NOT_CHANGED)
        }
    }

    /** The engine goes back to the former route when the other one cannot be built. */
    private fun checkTaken(context: Context, now: Long) {
        val (variant, since) = taking ?: return
        val active = RouteVariant.fromFlat(Framework.nativeGetRouteVariants()).indexOfFirst { it.active }
        if (active != variant) {
            taking = null
            tell(context, R.string.volt_route_not_changed, DriverNotice.ROUTE_NOT_CHANGED)
        } else if (now - since > GIVE_UP_MS) {
            taking = null
        }
    }

    private fun tell(context: Context, @StringRes text: Int, notice: DriverNotice) {
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        DriverQuestions.board.tell(notice)
    }

    private fun listen() {
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener {
            driven = null
            taking = null
        }
    }

    /** The guidance is over; the routes stay known, the same trip may start again. */
    fun reset() {
        driven = null
        lookedMs = null
        taking = null
        withdraw()
    }

    private fun none(now: Long) {
        TOPICS.forEach { VoltLiveAdvice.none(now, it) }
        withdraw()
    }

    private fun withdraw() = DriverQuestions.board.withdraw(QUESTION_ID)

    private fun points(flat: DoubleArray): List<RoutePoint> = (0 until flat.size / FIELDS).map {
        val at = it * FIELDS
        RoutePoint(flat[at], flat[at + 1], flat[at + 2], flat[at + 3])
    }

    @VisibleForTesting
    internal fun forgetForTests() {
        reset()
        known = null
        looking = false
    }
}
