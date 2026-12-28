package fr.hexoria.volt.app

import android.content.Context
import android.os.SystemClock
import androidx.annotation.MainThread
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.alerts.DrivingAlertBoard
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ArrivalNow
import fr.hexoria.volt.ev.trip.RoadLevelCheck

/**
 * « Batterie : environ 54 % ? » on a long fast road without OBD2: [RoadLevelCheck] says when, [DriverQuestions] shows
 * it on the phone and in the car, [answer] applies what the driver said. Main thread only.
 */
object VoltRoadLevel {
    private val check = RoadLevelCheck()

    /** @param arrival at the next stop or the destination, null when the trip is not to be judged now (charging). */
    @MainThread
    internal fun onNavigationUpdate(context: Context, info: RoutingInfo, arrival: ArrivalNow?, reservePercent: Double) {
        if (arrival == null) return withdraw()
        val shown = DriverQuestions.board.current
        val busy = (shown != null && shown !is DriverQuestion.CheckLevel) ||
            DrivingAlertBoard.current(SystemClock.elapsedRealtime()) != null
        val moment = RoadLevelCheck.Moment(
            System.currentTimeMillis(),
            speedKmh(context),
            VoltVehicle.provider?.lastBattery,
            info.distToTurn.takeIf { it.isValid }?.let(VoltNavBattery::toKm),
            busy,
            RoadLevelCheck.Arrival(arrival.percent, arrival.prudentPercent, reservePercent),
        )
        val percent = check.ask(moment, DriverQuestions.board.isOpen(ID)) ?: return withdraw()
        val question = DriverQuestion.CheckLevel(percent)
        DriverQuestions.board.ask(question) { answer(context, question, it) }
    }

    @MainThread
    internal fun withdraw() = DriverQuestions.board.withdraw(ID)

    /** The one place where the answer becomes the level, whatever the screen it was given on. */
    internal fun answer(context: Context, question: DriverQuestion.CheckLevel, answer: DriverAnswer) {
        check.answered()
        val level = question.levelOf(answer) ?: return
        if (answer == DriverAnswer.Yes) {
            VoltSetup.confirmLevel(context, level)
        } else {
            VoltSetup.enterManual(context, level)
        }
    }

    private fun speedKmh(context: Context): Double = MwmApplication.from(context).locationHelper.savedLocation
        ?.takeIf { it.hasSpeed() }?.let { it.speed * MPS_TO_KMH } ?: 0.0

    private const val ID = "check-level"
    private const val MPS_TO_KMH = 3.6
}
