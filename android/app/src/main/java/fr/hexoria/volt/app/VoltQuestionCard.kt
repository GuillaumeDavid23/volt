package fr.hexoria.volt.app

import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.organicmaps.MwmApplication
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverAnswer
import fr.hexoria.volt.ev.ask.DriverChoice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.ask.DriverQuestions

/** Shows the question waiting in [DriverQuestions], in the guidance panel or above the planned trip. */
object VoltQuestionCard {
    @JvmStatic
    fun install(activity: AppCompatActivity, root: View) = install(activity, activity, root)

    /** @param owner the screen [root] lives in, when it does not last as long as the activity. */
    @JvmStatic
    fun install(activity: AppCompatActivity, owner: LifecycleOwner, root: View) {
        val bind = { bind(activity, root) }
        owner.lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    DriverQuestions.board.addListener(bind)
                    bind()
                }

                override fun onStop(owner: LifecycleOwner) = DriverQuestions.board.removeListener(bind)
            },
        )
    }

    private fun bind(activity: AppCompatActivity, root: View) {
        val card = root.findViewById<View>(R.id.volt_nav_question) ?: return
        val question = DriverQuestions.board.current
        card.visibility = if (question == null) View.GONE else View.VISIBLE
        if (question == null) return
        val title = root.findViewById<TextView>(R.id.volt_nav_question_title)
        val text = VoltQuestionText.title(activity, question)
        // Read aloud by the screen reader when it changes, not at every kilometre.
        if (title.text.toString() != text) title.text = text
        val detail = VoltQuestionText.detail(activity, question)
        root.findViewById<TextView>(R.id.volt_nav_question_detail).let {
            it.text = detail
            it.visibility = if (detail == null) View.GONE else View.VISIBLE
        }
        bindButtons(activity, root.findViewById(R.id.volt_nav_question_buttons), question)
    }

    private fun bindButtons(activity: AppCompatActivity, row: ViewGroup, question: DriverQuestion) {
        val choices = question.choices
        val key = question.id to choices
        // The same buttons stay in place while the figures change: a tap is never lost.
        if (row.tag == key) return
        row.tag = key
        row.removeAllViews()
        choices.forEach { choice ->
            val style = if (choice == choices.first()) R.style.Volt_Button else R.style.Volt_Button_Text
            val button = MaterialButton(ContextThemeWrapper(activity, style), null, 0)
            button.text = VoltQuestionText.button(activity, question, choice)
            button.setOnClickListener { choose(activity, question.id, choice) }
            row.addView(button)
        }
    }

    private fun choose(activity: AppCompatActivity, id: String, choice: DriverChoice) {
        val answer = choice.answer
        if (answer != null) {
            DriverQuestions.board.answer(id, answer)
        } else if (!isMoving(activity)) {
            VoltBatteryUi.askManualLevel(activity) {
                VoltVehicle.freshBattery()?.let { DriverQuestions.board.answer(id, DriverAnswer.Level(it.socPercent)) }
            }
        }
    }

    private fun isMoving(activity: AppCompatActivity): Boolean {
        val location = MwmApplication.from(activity).locationHelper.savedLocation ?: return false
        return location.hasSpeed() && location.speed >= MOVING_MPS
    }

    private const val MOVING_MPS = 2f
}
