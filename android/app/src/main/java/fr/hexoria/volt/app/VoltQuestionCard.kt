package fr.hexoria.volt.app

import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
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
        card.isVisible = question != null && (root.id != R.id.altitude_chart_panel || onPlainPanel(question))
        // The same question once: the usual form of the planned trip comes back when this one is gone.
        root.findViewById<View>(R.id.volt_trip_ask_slot)?.isVisible = question !is DriverQuestion.ConfirmLevel
        if (question != null) show(card, question) { choose(activity, question.id, it) }
    }

    /** The panel of a car without the electric trip sheet, which has its own card. */
    private fun onPlainPanel(question: DriverQuestion): Boolean =
        question is DriverQuestion.MealStop && !VoltTripPrep.applies()

    /** [question] in [card] (volt_question_card), each answer given to [onChoice]. */
    internal fun show(card: View, question: DriverQuestion, onChoice: (DriverChoice) -> Unit) {
        val ctx = card.context
        card.findViewById<ImageView>(R.id.volt_nav_question_icon).run {
            setImageResource(icon(question))
            val color = if (question.critical) R.color.volt_warning else R.color.volt_brand
            imageTintList = ContextCompat.getColorStateList(ctx, color)
        }
        val title = card.findViewById<TextView>(R.id.volt_nav_question_title)
        val text = VoltQuestionText.title(ctx, question)
        // Read aloud by the screen reader when it changes, not at every kilometre.
        if (title.text.toString() != text) title.text = text
        val detail = VoltQuestionText.detail(ctx, question)
        card.findViewById<TextView>(R.id.volt_nav_question_detail).let {
            it.text = detail
            it.visibility = if (detail == null) View.GONE else View.VISIBLE
        }
        val corrections = (question as? DriverQuestion.CheckLevel)?.corrections.orEmpty()
        val choices = question.choices.filter { corrections.isEmpty() || it != DriverChoice.CORRECT }
        bindButtons(card.findViewById(R.id.volt_nav_question_buttons), question, choices, onChoice)
        // On the phone the corrections are one tap away; nothing to open first.
        val row = card.findViewById<ViewGroup>(R.id.volt_nav_question_corrections)
        row.isVisible = corrections.isNotEmpty()
        bindButtons(row, question, corrections, onChoice)
    }

    private fun icon(question: DriverQuestion): Int = when (question) {
        is DriverQuestion.AddCharge,
        is DriverQuestion.DropCharge,
        is DriverQuestion.ReplaceCharge,
        is DriverQuestion.ChargeThere,
        is DriverQuestion.WayBack,
        -> R.drawable.ic_volt_set_charging

        is DriverQuestion.AddFuel, is DriverQuestion.FuelFilled -> R.drawable.ic_volt_a451_fuel

        is DriverQuestion.MealStop -> R.drawable.ic_volt_meal

        is DriverQuestion.OtherRoute -> R.drawable.ic_volt_route

        is DriverQuestion.ConfirmLevel,
        is DriverQuestion.CheckLevel,
        is DriverQuestion.LevelAfterCharge,
        -> R.drawable.ic_volt_battery
    }

    private fun bindButtons(
        row: ViewGroup,
        question: DriverQuestion,
        choices: List<DriverChoice>,
        onChoice: (DriverChoice) -> Unit,
    ) {
        val key = Triple(question.id, question.critical, choices)
        // The same buttons stay in place while the figures change: a tap is never lost.
        if (row.tag == key) return
        row.tag = key
        row.removeAllViews()
        choices.forEachIndexed { i, choice ->
            // From a layout: a style given as the theme of the view loses to the library's own button colours.
            val main = question.critical && i == 0
            val layout = if (main) R.layout.volt_question_main else R.layout.volt_question_other
            val button = LayoutInflater.from(row.context).inflate(layout, row, false) as MaterialButton
            button.text = VoltQuestionText.button(row.context, question, choice)
            button.setOnClickListener { onChoice(choice) }
            if (i > 0) {
                button.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    marginStart = row.resources.getDimensionPixelSize(R.dimen.volt_space_s)
                }
            }
            row.addView(button)
        }
    }

    private fun choose(activity: AppCompatActivity, id: String, choice: DriverChoice) {
        val answer = choice.answer
        if (answer != null) {
            DriverQuestions.board.answer(id, answer)
        } else if (isStopped(activity)) {
            VoltBatteryUi.askManualLevel(activity) {
                VoltVehicle.freshBattery()?.let { DriverQuestions.board.answer(id, DriverAnswer.Level(it.socPercent)) }
            }
        } else {
            // Never a silent tap: the question stays and says why the form waits.
            Toast.makeText(activity, R.string.volt_ask_level_when_stopped, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * The typed level waits for a stop: a recent fix must report a low speed. A recent fix without speed cannot
     * confirm a stop; no recent fix at all means the phone is not following the car (parked indoors), so the form
     * opens.
     */
    private fun isStopped(activity: AppCompatActivity): Boolean {
        val location = MwmApplication.from(activity).locationHelper.savedLocation ?: return true
        val ageMs = (SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos) / NANOS_PER_MS
        if (ageMs > RECENT_FIX_MS) return true
        return location.hasSpeed() && location.speed < MOVING_MPS
    }

    private const val MOVING_MPS = 2f
    private const val RECENT_FIX_MS = 30_000L
    private const val NANOS_PER_MS = 1_000_000L
}
