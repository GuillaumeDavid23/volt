package fr.hexoria.volt.app

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverChoice
import fr.hexoria.volt.ev.ask.DriverQuestion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The battery level asked on the motorway: one tap on the phone, and the level it gives. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-w360dp-h740dp")
class VoltRoadLevelTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val question = DriverQuestion.CheckLevel(54)

    /** A level typed without a vehicle chooses the usual one: both would stay for the tests after. */
    @After
    fun forget() {
        VoltSetup.manual.clear()
        VoltGarage.resetForTests()
    }

    private fun card(question: DriverQuestion, onChoice: (DriverChoice) -> Unit = {}): View {
        val themed = ContextThemeWrapper(context, R.style.MwmTheme)
        val card = LayoutInflater.from(themed).inflate(R.layout.volt_question_card, FrameLayout(themed), false)
        VoltQuestionCard.show(card, question, onChoice)
        card.isVisible = true
        val width = View.MeasureSpec.makeMeasureSpec(
            card.resources.displayMetrics.widthPixels,
            View.MeasureSpec.EXACTLY,
        )
        card.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        return card
    }

    private fun View.row(id: Int) = findViewById<ViewGroup>(id)

    private fun ViewGroup.texts() = children.map { (it as TextView).text.toString().replace('\u00a0', ' ') }.toList()

    @Test
    fun everyAnswerIsOneTapOnThePhone() {
        val taps = mutableListOf<DriverChoice>()
        val card = card(question) { taps += it }
        val title = card.findViewById<TextView>(R.id.volt_nav_question_title).text.toString()
        assertEquals("Batterie : environ 54 % ?", title.replace('\u00a0', ' '))
        assertEquals(listOf("C’est bon"), card.row(R.id.volt_nav_question_buttons).texts())
        val corrections = card.row(R.id.volt_nav_question_corrections)
        assertTrue(corrections.isVisible)
        assertEquals(listOf("−5 %", "−2 %", "+2 %", "+5 %"), corrections.texts())
        corrections.children.forEach {
            assertEquals("one line", 1, (it as TextView).lineCount)
            it.performClick()
        }
        assertEquals(question.corrections, taps)
    }

    @Test
    fun anotherQuestionShowsNoCorrection() {
        val card = card(DriverQuestion.ConfirmLevel(54))
        assertFalse(card.row(R.id.volt_nav_question_corrections).isVisible)
        assertEquals(2, card.row(R.id.volt_nav_question_buttons).childCount)
    }

    @Test
    fun theAnswerBecomesTheLevel() {
        VoltRoadLevel.answer(context, question, DriverAnswer.Correct(-5))
        assertEquals(49.0, VoltSetup.manual.lastBattery!!.socPercent, 0.0)
        VoltRoadLevel.answer(context, question, DriverAnswer.Yes)
        assertEquals(54.0, VoltSetup.manual.lastBattery!!.socPercent, 0.0)
        VoltRoadLevel.answer(context, question, DriverAnswer.No)
        assertEquals("no answer to this question", 54.0, VoltSetup.manual.lastBattery!!.socPercent, 0.0)
    }
}
