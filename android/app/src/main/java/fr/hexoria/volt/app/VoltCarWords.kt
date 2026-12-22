package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.car.screens.VoltCarQuestion
import fr.hexoria.volt.ev.ask.DriverChoice
import fr.hexoria.volt.ev.ask.DriverQuestion

/** The phone's words for the questions shown in the car. */
class VoltCarWords(private val context: Context) : VoltCarQuestion.Words {
    override fun title(question: DriverQuestion) = VoltQuestionText.title(context, question)

    override fun detail(question: DriverQuestion) = VoltQuestionText.detail(context, question)

    override fun button(question: DriverQuestion, choice: DriverChoice) =
        VoltQuestionText.button(context, question, choice)
}
