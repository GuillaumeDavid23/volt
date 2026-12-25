package fr.hexoria.volt.app.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import app.organicmaps.MwmActivity
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import fr.hexoria.volt.app.VoltChargeStore
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.app.testers.VoltTesterActivity
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.ev.feedback.TripFeedback
import fr.hexoria.volt.ev.feedback.TripFeedbackFile
import fr.hexoria.volt.ev.feedback.TripPromptPolicy
import fr.hexoria.volt.ev.feedback.TripRating
import fr.hexoria.volt.ev.feedback.TripTopic
import fr.hexoria.volt.ev.testers.ReportCategory
import fr.hexoria.volt.ev.testers.ReportSource
import fr.hexoria.volt.ev.testers.TesterReport
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

/**
 * « Comment s'est passé votre trajet ? » (A3-12): after a guided trip of at least five minutes, once, back on the map,
 * a short sheet. Two taps are enough; nothing leaves the phone unless the driver shares it from Settings.
 */
object VoltTripFeedback {
    const val KEY_ASK = "volt_trip_feedback_ask"
    private const val KEY_ASKED_MS = "volt_trip_feedback_asked_ms"
    private const val KEY_IGNORED = "volt_trip_feedback_ignored"
    private const val DELAY_MS = 1500L
    private const val MS_PER_MIN = 60_000L

    private data class Trip(
        val startMs: Long,
        val endMs: Long,
        val distanceKm: Double?,
        val id: String?,
        /** What the driver had answered when the screen was turned. */
        val draft: Draft? = null,
    ) {
        val minutes = ((endMs - startMs) / MS_PER_MIN).toInt()
    }

    private class Draft(val rating: Int, val topics: Set<TripTopic>, val comment: String, val send: Boolean)

    private class Shown(val activity: Activity, val dialog: BottomSheetDialog, val turned: () -> Trip)

    private var shown: Shown? = null

    private val main = Handler(Looper.getMainLooper())
    private var startedMs = 0L
    private var routeKm: Double? = null
    private var pendingTrip: Trip? = null

    /** The trip guided: the same one before and after a charging stop. */
    private var tripId: String? = null

    /** Route changes since the start of the guidance. */
    var recalculations = 0
        private set

    @JvmStatic
    fun init(app: Application) {
        RoutingController.get().addNavigationStateListener { active -> onNavigation(app, active) }
        RoutingController.get().addRouteBuiltListener { if (RoutingController.get().isNavigating) recalculations++ }
        app.registerActivityLifecycleCallbacks(screens)
    }

    internal val screens = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            if (activity !is MwmActivity || pendingTrip == null) return
            main.postDelayed({ maybeShow(activity) }, DELAY_MS)
        }

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) {
            val open = shown?.takeIf { it.activity === activity } ?: return
            // Turned: the same question, half answered, comes back on the next screen.
            if (activity.isChangingConfigurations) {
                pendingTrip = open.turned()
                open.dialog.setOnDismissListener(null)
            }
            shown = null
            open.dialog.dismiss()
        }
    }

    @JvmStatic
    fun asks(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ASK, true)

    @JvmStatic
    fun setAsks(context: Context, ask: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_ASK, ask) }

    private fun onNavigation(app: Context, active: Boolean) {
        val now = System.currentTimeMillis()
        if (active) {
            startedMs = now
            tripId = VoltTripResume.liveTripId() // saved just before: its listener comes first
            recalculations = 0
            routeKm = Framework.nativeGetRouteSummary()?.get(0)?.div(1000.0)
            return
        }
        if (startedMs == 0L) return
        val guided = now - startedMs
        val marks = markers(app, startedMs)
        if (asks(app) &&
            TripPromptPolicy.shouldAsk(promptState(app), now, guided, recalculations, marks)
        ) {
            pendingTrip =
                Trip(startedMs, now, routeKm, tripId)
        }
        startedMs = 0L
    }

    private fun markers(context: Context, sinceMs: Long) =
        if (VoltTesters.tester(context)) TesterStore(context).markers.count { it.timeMs >= sinceMs } else 0

    private fun promptState(context: Context) = PreferenceManager.getDefaultSharedPreferences(context).let {
        TripPromptPolicy.State(it.getLong(KEY_ASKED_MS, 0L), it.getInt(KEY_IGNORED, 0))
    }

    private fun asked(context: Context, answered: Boolean) {
        val s = TripPromptPolicy.asked(promptState(context), System.currentTimeMillis(), answered)
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putLong(KEY_ASKED_MS, s.lastAskedMs)
            putInt(KEY_IGNORED, s.ignored)
        }
    }

    /** A tester can also send the answer: the same words as on the phone, without any place. */
    private fun send(context: Context, f: TripFeedback) {
        val app = context.applicationContext
        val topics = f.topics.joinToString { app.getString(topicLabel(it)) }
        val report = TesterReport(
            UUID.randomUUID().toString(),
            f.timeMs,
            ReportCategory.OTHER,
            ReportSource.TRIP,
            listOf(topics, f.comment).filter { it.isNotEmpty() }.joinToString("\n"),
            mapOf(
                "rating" to f.rating.name.lowercase(),
                "trip_min" to f.durationMin,
                "recalculations" to recalculations,
            ) +
                f.distanceKm?.let { mapOf("trip_km" to it.roundToInt()) }.orEmpty(),
            BuildConfig.VERSION_CODE,
        )
        VoltTesters.background({ VoltTesters.report(app, report, null) }) { }
    }

    internal fun maybeShow(activity: Activity) {
        val trip = pendingTrip ?: return
        val routing = RoutingController.get()
        if (activity.isFinishing || routing.isPlanning || routing.isNavigating) return
        pendingTrip = null
        show(activity, trip)
    }

    private fun show(activity: Activity, trip: Trip) {
        val dialog = BottomSheetDialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.volt_trip_feedback, null)
        dialog.setContentView(view)
        // Fully open: at half height the actions are off the screen in landscape.
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        val minutes = trip.minutes
        view.findViewById<TextView>(R.id.volt_feedback_trip).text = summary(activity, trip)
        val tester = VoltTesters.tester(activity)
        val sendToo = view.findViewById<CompoundButton>(R.id.volt_feedback_send).apply { isVisible = tester }
        bindMarkers(activity, view, dialog, trip.startMs)
        var answered = false
        val topics = view.findViewById<ChipGroup>(R.id.volt_feedback_topics)
        val chips = TripTopic.entries.map { topicChip(activity, it) }
        chips.forEach { topics.addView(it) }
        val rating = view.findViewById<MaterialButtonToggleGroup>(R.id.volt_feedback_rating)
        val save = view.findViewById<View>(R.id.volt_feedback_save)
        rating.addOnButtonCheckedListener { group, _, _ -> save.isEnabled = group.checkedButtonId != View.NO_ID }
        val comment = view.findViewById<EditText>(R.id.volt_feedback_comment)
        fun picked() = chips.filter { it.isChecked }.map { it.tag as TripTopic }.toSet()
        trip.draft?.run {
            if (this.rating != View.NO_ID) rating.check(this.rating)
            chips.forEach { it.isChecked = it.tag in this.topics }
            comment.setText(this.comment)
            sendToo.isChecked = send
        }
        save.setOnClickListener {
            val feedback =
                TripFeedback(
                    trip.endMs,
                    minutes,
                    trip.distanceKm,
                    VoltGarage.selected(activity)?.name,
                    ratingOf(rating.checkedButtonId),
                    picked(),
                    comment.text.toString().trim(),
                    VoltChargeStore.stopsOn(activity, trip.id),
                )
            record(activity, feedback)
            if (tester && sendToo.isChecked) send(activity, feedback)
            answered = true
            Toast.makeText(activity, R.string.volt_feedback_thanks, Toast.LENGTH_SHORT).show()
            dialog.dismiss()
        }
        view.findViewById<View>(R.id.volt_feedback_skip).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.volt_feedback_never).setOnClickListener {
            setAsks(activity, false)
            Toast.makeText(activity, R.string.volt_feedback_never_done, Toast.LENGTH_LONG).show()
            dialog.dismiss()
        }
        dialog.setOnDismissListener {
            shown = null
            asked(activity, answered)
        }
        shown = Shown(activity, dialog) {
            trip.copy(draft = Draft(rating.checkedButtonId, picked(), comment.text.toString(), sendToo.isChecked))
        }
        dialog.show()
    }

    private fun summary(context: Context, trip: Trip) = trip.distanceKm
        ?.let { context.getString(R.string.volt_feedback_trip_km, trip.minutes, it.roundToInt()) }
        ?: context.getString(R.string.volt_feedback_trip, trip.minutes)

    private fun ratingOf(button: Int) = when (button) {
        R.id.volt_feedback_good -> TripRating.GOOD
        R.id.volt_feedback_bad -> TripRating.BAD
        else -> TripRating.MIXED
    }

    /** As after a trip that just ended. */
    internal fun endedForTests(startMs: Long, endMs: Long) {
        pendingTrip = Trip(startMs, endMs, null, null)
    }

    /** The moments marked while driving, to describe now that the car is stopped. */
    private fun bindMarkers(activity: Activity, view: View, dialog: BottomSheetDialog, sinceMs: Long) {
        val marks = markers(activity, sinceMs)
        view.findViewById<TextView>(R.id.volt_feedback_markers).run {
            isVisible = marks > 0
            text = activity.getString(R.string.volt_testers_trip_markers, marks)
            setOnClickListener {
                activity.startActivity(VoltTesterActivity.intent(activity))
                dialog.dismiss()
            }
        }
    }

    private fun topicChip(activity: Activity, topic: TripTopic) = Chip(activity).apply {
        text = activity.getString(topicLabel(topic))
        isCheckable = true
        tag = topic
    }

    @JvmStatic
    fun topicLabel(topic: TripTopic): Int = when (topic) {
        TripTopic.ROUTE -> R.string.volt_feedback_topic_route
        TripTopic.BATTERY -> R.string.volt_feedback_topic_battery
        TripTopic.CHARGING -> R.string.volt_feedback_topic_charging
        TripTopic.GUIDANCE -> R.string.volt_feedback_topic_guidance
        TripTopic.COST -> R.string.volt_feedback_topic_cost
        TripTopic.APP -> R.string.volt_feedback_topic_app
    }

    private fun file(context: Context) = File(context.filesDir, TripFeedbackFile.FILE_NAME)

    @JvmStatic
    fun record(context: Context, feedback: TripFeedback) =
        file(context).appendText(TripFeedbackFile.line(feedback) + "\n")

    @JvmStatic
    fun all(context: Context): List<TripFeedback> =
        file(context).takeIf { it.isFile }?.let { TripFeedbackFile.parseAll(it.readText()) }.orEmpty()

    @JvmStatic
    fun clear(context: Context) {
        file(context).delete()
    }
}
