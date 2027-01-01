package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.VoltMealText
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealPause
import fr.hexoria.volt.ev.trip.MealPauses
import java.util.concurrent.Executors

/**
 * « S'arrêter manger à … ? », when the driver wants to eat and no charge of the trip can be the meal: a trip without
 * any charge, a petrol, diesel or hybrid car. Added to the route only when the driver says so. Main thread.
 */
object VoltMealPause {
    private const val QUESTION_ID = "meal-stop"

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var app: Context? = null

    /** The trip looked at, so that a rebuild of the same one asks nothing again. */
    private var lookedFor: Any? = null
    private val settled = HashSet<Meal>()

    private var kept: MealPause? = null

    /** The place the driver added, to say so in the trip details; null once taken off the route. */
    val added: String?
        get() = kept?.takeIf { p ->
            Framework.nativeGetRoutePoints().any { VoltAutoStops.near(it.mLat, it.mLon, p.lat, p.lon) }
        }?.stop?.place?.name

    /** Nothing suits along the road. */
    var none = false
        private set

    internal fun init(context: Context) {
        app = context
        VoltMealStay.init(context)
        VoltTripPrep.addListener { look() }
        RoutingController.get().addRouteBuiltListener { main.post { look() } }
        RoutingController.get().addNavigationStateListener { active ->
            withdraw()
            if (!active) DriverQuestions.alert.forget(QUESTION_ID)
        }
    }

    /** Another answer, or another trip. */
    internal fun forget() {
        // The stop already on the route stays the meal, whatever is answered next.
        kept = kept.takeIf { added != null }
        settled.clear()
        kept?.let { settled += it.stop.meal }
        lookedFor = null
        none = false
        withdraw()
    }

    internal fun look() {
        val context = app?.takeIf { VoltMealBreak.answered(it) } ?: return
        val finish = VoltTripPrep.finishKey()
        val meal = finish?.let { missing(context, it) }
        if (finish == null || meal == null) return withdraw()
        val stops = VoltTripPrep.options.active?.stops.orEmpty().takeIf { VoltTripPrep.applies() }.orEmpty()
            .map { it.charge }
        val wish = VoltMealBreak.wish(context, finish)
        val prefs = VoltChargeTariffs.plannerPrefs(context).copy(meal = wish)
        val key = listOf(finish, meal, wish, prefs.departure?.weekday, Framework.nativeGetRouteSummary()?.toList())
        if (key == lookedFor) return
        lookedFor = key
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } ?: return
        worker.execute {
            val along = VoltRouteCharging.stationsAlong(corridor)
            val found = MealPauses.along(corridor.segments, along, stops, prefs, meal)
            main.post {
                if (key != lookedFor) return@post
                none = found.isEmpty()
                if (found.isEmpty()) withdraw() else ask(meal, found, 0, corridor)
                // No plan is made for such a car: its line says « nothing found » from here.
                if (!VoltTripPrep.applies()) VoltTripPrep.notifyChanged()
            }
        }
    }

    /** The first meal of the trip that the driver wants and that has no place yet. */
    private fun missing(context: Context, finish: String): Meal? {
        if (VoltMealBreak.wish(context, finish).kinds.isEmpty()) return null
        val option = VoltTripPrep.options.active
        if (VoltTripPrep.applies() && option?.checked != true) return null
        val eaten = option?.stops.orEmpty().mapNotNull { it.charge.meal?.meal }.toSet()
        return VoltMealBreak.meals(context).firstOrNull { it !in eaten && it !in settled }
    }

    private fun ask(meal: Meal, found: List<MealPause>, i: Int, corridor: RouteCorridor) {
        val pause = found[i]
        DriverQuestions.board.ask(DriverQuestion.MealStop(pause, found.size > 1)) { answer ->
            when (answer) {
                DriverAnswer.Another -> ask(meal, found, (i + 1) % found.size, corridor)

                DriverAnswer.Yes -> {
                    settled += meal
                    app?.let { add(it, pause, corridor) }
                }

                else -> settled += meal
            }
        }
    }

    /** Puts [pause] on the route where [corridor], the route it was found along, passes it, and builds again. */
    internal fun add(context: Context, pause: MealPause, corridor: RouteCorridor) {
        val place = pause.stop.place
        val kind = context.getString(VoltMealText.name(place.kind))
        val point = MapObject.createMapObject(MapObject.POI, place.name, kind, pause.lat, pause.lon)
        val placed = listOf(VoltStopOrder.Placed(point, pause.routeKm))
        if (!VoltStopOrder.addAndBuild(context, placed, corridor)) return
        kept = pause
        VoltMealStay.keep(pause)
    }

    private fun withdraw() = DriverQuestions.board.withdraw(QUESTION_ID)
}
