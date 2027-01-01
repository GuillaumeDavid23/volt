package fr.hexoria.volt.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.app.ui.VoltDepartureSheet
import fr.hexoria.volt.app.ui.VoltFuelLevel
import fr.hexoria.volt.app.ui.VoltRouteSummary
import fr.hexoria.volt.app.ui.VoltTripQuestionSheet
import fr.hexoria.volt.app.ui.VoltTripQuestionSheet.Shown
import fr.hexoria.volt.app.ui.VoltTurnedForm
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.trip.OnSiteCharge
import fr.hexoria.volt.ev.trip.PlannedDeparture
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.TripQuestion
import fr.hexoria.volt.ev.trip.TripQuestions
import fr.hexoria.volt.ev.trip.TripQuestions.Step
import java.lang.ref.WeakReference
import java.time.ZoneId

/**
 * The quick questions before a long trip ([TripQuestions]), one at a time in a sheet, once per destination while it is
 * being prepared. Every answer goes where the same line of the preparation puts it, and is changed there afterwards.
 * Main thread.
 */
object VoltTripQuestions {
    /** Destination whose questions were asked, or closed by the driver. */
    private var askedFor: String? = null

    /** A trip taken up again: everything was said when it was prepared. */
    private var leftOut = false
    private var flow: Flow? = null
    private val ABOUT_DESTINATION = setOf(TripQuestion.ARRIVAL, TripQuestion.AFTER)

    /** What is known of the trip on screen, which takes this many seconds to drive; replaced by JVM tests. */
    internal var known: (Context, Double) -> TripQuestions.Trip = ::trip

    /** Chargers of the plan on screen; null while there is no finished plan. Replaced by JVM tests. */
    internal var chargers: () -> List<ChargingStation>? = {
        (VoltTripPrep.state() as? PrepState.Ready)?.let { ready ->
            ready.plan?.stops.orEmpty().map { it.stationOnRoute.station }
        }
    }

    /** The questions of the planned trip, while [anchor], a view of the planning panel, is on screen. */
    internal fun onTrip(anchor: View, info: RoutingInfo) {
        flow?.let { if (it.finish == VoltTripPrep.finishKey()) return it.onTrip(info) else it.end() }
        val finish = VoltTripPrep.finishKey() ?: return
        if (leftOut || finish == askedFor) return
        val activity = activityOf(anchor.context) ?: return
        if ((activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) != true) return
        val trip = known(activity, info.totalTimeInSeconds.toDouble())
        // Without a level yet, the charges of a shorter trip are not known: asked on the sheet, as before.
        if (!TripQuestions.isLong(trip) || TripQuestions.next(trip, emptySet()) == Step.Done) return
        askedFor = finish
        flow = Flow(finish, WeakReference(anchor), info).also { it.open(activity) }
    }

    internal fun leaveOut() {
        leftOut = true
    }

    /** The preparation is over. */
    internal fun forget() {
        askedFor = null
        VoltDestinationCharge.forgetPassed()
        leftOut = false
        flow?.end()
    }

    private fun trip(context: Context, driveS: Double): TripQuestions.Trip {
        val electric = VoltTripPrep.applies()
        val state = VoltTripPrep.state()
        val canEat = VoltMealBreak.food != null && VoltMealBreak.current(context) == null
        return TripQuestions.Trip(
            driveS = driveS,
            charges = (state as? PrepState.Ready)?.plan?.stops?.size ?: 0,
            levelMissing = if (electric) state is PrepState.NeedsBattery else VoltFuelLevel.isGaugeMissing(context),
            // Another car has no plan to wait for, only the route of the time just chosen.
            working = if (electric) VoltTripPrep.isWorking() else RoutingController.get().isBuilding,
            departureKnown = VoltDeparture.isPlanned,
            leaveMinute = PlannedDeparture.localTime(VoltDeparture.atMs(), ZoneId.systemDefault()).minute
                .takeIf { canEat },
            mealAsked = VoltMealBreak.asked(context).isNotEmpty(),
            arrivalAsked = electric && VoltDestinationCharge.decides,
            arrivalPending = electric && !VoltDestinationCharge.judged,
            afterAsked = electric && VoltDestinationCharge.afterAsked,
        )
    }

    private class Flow(val finish: String, private val anchor: WeakReference<View>, private var info: RoutingInfo) :
        VoltTripQuestionSheet.Answers {
        private val done = mutableSetOf<TripQuestion>()
        private val onPrep: () -> Unit = { update() }
        private var sheet: VoltTripQuestionSheet? = null
        private var context: Context? = null

        /** The chargers planned before the driver spoke of the destination; null when none had been worked out. */
        private var before: List<ChargingStation>? = null

        fun open(activity: Activity): View? {
            val opened = VoltTripQuestionSheet(activity, this)
            sheet = opened
            context = activity
            VoltTripPrep.removeListener(onPrep)
            VoltTripPrep.addListener(onPrep)
            update()
            if (sheet == null) return null
            opened.dialog.show()
            VoltTurnedForm.keep(opened.dialog, opened.view) { turned -> if (flow === this) open(turned) else null }
            return opened.view
        }

        fun onTrip(info: RoutingInfo) {
            this.info = info
            update()
        }

        fun end() {
            if (flow === this) flow = null
            VoltTripPrep.removeListener(onPrep)
            sheet?.dialog?.dismiss()
            sheet = null
            context = null
        }

        private fun update() {
            val ctx = context ?: return
            val sheet = sheet ?: return
            if (!RoutingController.get().isPlanning) return end()
            val trip = known(ctx, info.totalTimeInSeconds.toDouble())
            when (val step = TripQuestions.next(trip, done)) {
                is Step.Ask -> sheet.show(shown(ctx, step.question))
                Step.Wait -> sheet.show(Shown.Wait)
                Step.Done -> finish(sheet, trip.working)
            }
        }

        /** The driver is told when the answers moved the charge, once the new plan is there. */
        private fun finish(sheet: VoltTripQuestionSheet, working: Boolean) {
            val old = before ?: return end()
            if (working) return sheet.show(Shown.Wait)
            val now = chargers() ?: return end()
            if (now.map { it.id }.toSet() == old.map { it.id }.toSet()) return end()
            sheet.show(Shown.Changed(names(now), names(old)))
        }

        private fun names(stations: List<ChargingStation>): List<String> = stations.map {
            ChargerNames.readable(it) ?: context?.getString(R.string.volt_charger_generic_name).orEmpty()
        }

        private fun shown(ctx: Context, question: TripQuestion): Shown = when (question) {
            TripQuestion.LEVEL -> {
                val state = VoltTripPrep.state() as? PrepState.NeedsBattery
                if (state != null) Shown.Battery(state.prefill?.toInt()) else Shown.Fuel
            }

            TripQuestion.DEPARTURE -> Shown.Departure

            TripQuestion.MEAL -> Shown.Meal(VoltMealBreak.last(ctx))

            TripQuestion.ARRIVAL -> {
                val place = VoltNavTrip.destinationName().orEmpty()
                if (VoltDestinationCharge.isTown(ctx)) Shown.WayBack(place) else Shown.Arrival(place)
            }

            TripQuestion.AFTER -> Shown.After
        }

        /** [question] first counted as done: what [say] changes calls [update] at once. */
        private fun answered(question: TripQuestion, say: (Context) -> Unit) {
            val ctx = context ?: return
            done += question
            if (before == null && question in ABOUT_DESTINATION) before = chargers()
            say(ctx)
            update()
        }

        override fun level(percent: Int) = answered(TripQuestion.LEVEL) {
            VoltSetup.enterManual(it, percent.toDouble())
            VoltTripPrep.onInputsChanged()
        }

        override fun fuel(which: Int) = answered(TripQuestion.LEVEL) {
            VoltFuelLevel.gauge(it, which)
            anchor.get()?.let { panel -> VoltRouteSummary.bind(panel, info) }
        }

        override fun leavesNow() = answered(TripQuestion.DEPARTURE) {}

        /** Nothing is answered until a time is confirmed. */
        override fun leavesLater() {
            VoltDepartureSheet.show(context ?: return) { ms ->
                answered(TripQuestion.DEPARTURE) { VoltDeparture.set(ms) }
            }
        }

        override fun meal(kinds: Set<MealKind>) = answered(TripQuestion.MEAL) { VoltMealBreak.answer(it, kinds) }

        override fun arrival(charge: OnSiteCharge) =
            answered(TripQuestion.ARRIVAL) { VoltDestinationCharge.answer(it, charge) }

        override fun wayBack(returns: Boolean) =
            answered(TripQuestion.ARRIVAL) { VoltDestinationCharge.answerWayBack(it, returns) }

        override fun after(returns: Boolean, aroundKm: Int) =
            answered(TripQuestion.AFTER) { VoltDestinationCharge.answerAfter(it, returns, aroundKm) }

        override fun skip() {
            val ctx = context ?: return
            val step = TripQuestions.next(known(ctx, info.totalTimeInSeconds.toDouble()), done)
            val question = (step as? Step.Ask)?.question ?: return end()
            answered(question) { if (question == TripQuestion.ARRIVAL) VoltDestinationCharge.pass(finish) }
        }

        override fun closed() {
            if (TripQuestion.ARRIVAL !in done) VoltDestinationCharge.pass(finish)
            end()
        }
    }

    private tailrec fun activityOf(context: Context?): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> activityOf(context.baseContext)
        else -> null
    }
}
