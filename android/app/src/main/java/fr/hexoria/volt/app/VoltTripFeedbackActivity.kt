package fr.hexoria.volt.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.app.ui.VoltTripFeedback
import fr.hexoria.volt.ev.feedback.TripFeedback
import fr.hexoria.volt.ev.feedback.TripRating
import java.util.Date

/** Settings > Trip feedback (A3-12): the driver's own notes, shared only if they choose to. */
class VoltTripFeedbackActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltTripFeedbackFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_feedback_settings_title

    companion object {
        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, VoltTripFeedbackActivity::class.java)
    }
}

class VoltTripFeedbackFragment : Fragment() {
    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_trip_feedback, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        view.findViewById<CompoundButton>(R.id.volt_feedback_ask).apply {
            isChecked = VoltTripFeedback.asks(ctx)
            setOnCheckedChangeListener { _, checked -> VoltTripFeedback.setAsks(ctx, checked) }
        }
        view.findViewById<View>(R.id.volt_feedback_share).setOnClickListener {
            val text = report(ctx, VoltTripFeedback.all(ctx))
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(send, getString(R.string.volt_feedback_share)))
        }
        view.findViewById<View>(R.id.volt_feedback_clear).setOnClickListener {
            MaterialAlertDialogBuilder(ctx)
                .setMessage(R.string.volt_feedback_clear_confirm)
                .setPositiveButton(R.string.volt_feedback_clear) { _, _ ->
                    VoltTripFeedback.clear(ctx)
                    render(view)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        render(view)
    }

    private fun render(view: View) {
        val ctx = requireContext()
        val all = VoltTripFeedback.all(ctx)
        view.findViewById<TextView>(R.id.volt_feedback_list).text =
            if (all.isEmpty()) getString(R.string.volt_feedback_empty) else report(ctx, all)
        view.findViewById<View>(R.id.volt_feedback_share).isEnabled = all.isNotEmpty()
        view.findViewById<View>(R.id.volt_feedback_clear).isEnabled = all.isNotEmpty()
    }

    /** Newest first, one paragraph per trip, in the driver's language. */
    private fun report(ctx: Context, all: List<TripFeedback>): String = all.sortedByDescending { it.timeMs }
        .joinToString("\n\n") { f ->
            val date = DateFormat.getMediumDateFormat(ctx).format(Date(f.timeMs)) + " " +
                DateFormat.getTimeFormat(ctx).format(Date(f.timeMs))
            val rating = getString(
                when (f.rating) {
                    TripRating.GOOD -> R.string.volt_feedback_good
                    TripRating.MIXED -> R.string.volt_feedback_mixed
                    TripRating.BAD -> R.string.volt_feedback_bad
                },
            )
            val topics = f.topics.joinToString(", ") { getString(VoltTripFeedback.topicLabel(it)) }
            listOfNotNull(
                "$date · $rating",
                getString(R.string.volt_feedback_trip, f.durationMin) +
                    (f.distanceKm?.let { " · ${it.toInt()} km" } ?: "") + (f.vehicle?.let { " · $it" } ?: ""),
                topics.takeIf { it.isNotEmpty() },
                f.comment.takeIf { it.isNotEmpty() },
            ).joinToString("\n")
        }
}
