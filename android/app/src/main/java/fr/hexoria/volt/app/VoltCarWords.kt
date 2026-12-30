package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import app.organicmaps.car.screens.VoltCarQuestion
import fr.hexoria.volt.ev.ask.DriverChoice
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestion

/** The phone's words for the questions shown in the car. */
class VoltCarWords(private val context: Context) : VoltCarQuestion.Words {
    override fun title(question: DriverQuestion) = VoltQuestionText.carTitle(context, question)

    override fun detail(question: DriverQuestion) = VoltQuestionText.carDetail(context, question)

    override fun button(question: DriverQuestion, choice: DriverChoice) =
        VoltQuestionText.button(context, question, choice)

    override fun notice(notice: DriverNotice): String = context.getString(
        when (notice) {
            DriverNotice.ADDING_STOP -> R.string.volt_a6_stop_adding
            DriverNotice.STOP_ADDED -> R.string.volt_a6_stop_added
            DriverNotice.STOP_REPLACED -> R.string.volt_a6_stop_replaced
            DriverNotice.STOPS_CHANGED -> R.string.volt_replan_stops_changed
            DriverNotice.STOPS_NOT_CHANGED -> R.string.volt_replan_stops_not_changed
            DriverNotice.STOP_NOT_ADDED -> R.string.volt_a6_stop_not_added
            DriverNotice.STOP_PARTLY_ADDED -> R.string.volt_a6_stop_partly_added
            DriverNotice.RETURN_TO_CHECK -> R.string.volt_a6_return_to_check
            DriverNotice.ROUTE_TO_CHECK -> R.string.volt_resume_route_to_check
            DriverNotice.CHANGING_ROUTE -> R.string.volt_route_changing
            DriverNotice.ROUTE_NOT_CHANGED -> R.string.volt_route_not_changed
            DriverNotice.CHARGER_OUT -> R.string.volt_a6_next_charger_out
        },
    )
}
