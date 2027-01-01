package fr.hexoria.volt.app.ui

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Pair
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.ev.trip.ResumeCard
import fr.hexoria.volt.ev.trip.TripDistance

/**
 * « Resume the trip? » after an interruption: destination, distance and time left, battery when reliable, « Resume »
 * and « New trip ». The trip is given up only after a confirmation, asked in the same sheet. It closes on one of
 * those answers only; a screen destroyed meanwhile (rotation) closes it without an answer, the trip is kept and the
 * new screen offers it again.
 */
object VoltResumeSheet {
    interface Trip {
        /** Asked again while the sheet waits: an OBD2 reading may arrive. */
        fun card(): ResumeCard

        fun resume()

        fun abandon()
    }

    private const val REFRESH_MS = 2_000L
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var shown: Dialog? = null

    fun show(activity: Activity, trip: Trip) {
        // The map surface may be created again under the same screen: never two sheets.
        shown?.dismiss()
        val dialog = BottomSheetDialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.volt_resume_sheet, null)
        bind(view, trip) { dialog.dismiss() }
        dialog.setContentView(view)
        dialog.setCancelable(false)
        // The actions stay visible in landscape.
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        val refresh = object : Runnable {
            override fun run() {
                bindCard(view, trip.card())
                main.postDelayed(this, REFRESH_MS)
            }
        }
        val credit = { sheet: View? ->
            activity.findViewById<VoltMapAttributionView>(R.id.volt_map_attribution)?.keepAbove(sheet)
        }
        // The sheet takes its place after its layout.
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            view.post { if (dialog.isShowing) credit(view.parent as? View) }
        }
        closeWith(activity, dialog) {
            main.removeCallbacks(refresh)
            credit(null)
        }
        shown = dialog
        dialog.show()
        main.postDelayed(refresh, REFRESH_MS)
    }

    private fun closeWith(activity: Activity, dialog: Dialog, onDismiss: () -> Unit = {}) {
        val screen = CloseWith(activity, dialog)
        dialog.setOnDismissListener {
            onDismiss()
            activity.application.unregisterActivityLifecycleCallbacks(screen)
            if (shown === dialog) shown = null
        }
        activity.application.registerActivityLifecycleCallbacks(screen)
    }

    /**
     * The resumed trip's route could not be built: the trip is kept. [answer] tells whether to ask for it again; it is
     * not called when the screen goes away without an answer. [reason]: title and message, when more is known.
     */
    fun askRetry(activity: Activity, reason: Pair<String, String>? = null, answer: (again: Boolean) -> Unit) {
        shown?.dismiss()
        val saved = activity.getString(R.string.volt_resume_failed_text)
        shown = MaterialAlertDialogBuilder(activity, R.style.MwmTheme_AlertDialog)
            .setTitle(reason?.first ?: activity.getString(R.string.volt_resume_failed_title))
            .setMessage(listOfNotNull(reason?.second, saved).joinToString("\n\n"))
            .setNegativeButton(R.string.close) { _, _ -> answer(false) }
            .setPositiveButton(R.string.volt_setup_retry) { _, _ -> answer(true) }
            .setOnCancelListener { answer(false) }
            .show()
            .also { closeWith(activity, it) }
    }

    /** A route was found meanwhile: the question of [askRetry] is over, without an answer. */
    fun closeRetry() {
        (shown as? AlertDialog)?.dismiss()
    }

    /** [close] runs before the answer, which may open another screen. */
    internal fun bind(view: View, trip: Trip, close: () -> Unit) {
        val offer = view.findViewById<View>(R.id.volt_resume_offer)
        val confirm = view.findViewById<View>(R.id.volt_resume_confirm)
        fun ask(abandoning: Boolean) {
            offer.isVisible = !abandoning
            confirm.isVisible = abandoning
        }
        bindCard(view, trip.card())
        ask(false)
        view.findViewById<View>(R.id.volt_resume_yes).setOnClickListener {
            close()
            trip.resume()
        }
        view.findViewById<View>(R.id.volt_resume_new).setOnClickListener { ask(true) }
        view.findViewById<View>(R.id.volt_resume_keep).setOnClickListener { ask(false) }
        view.findViewById<View>(R.id.volt_resume_abandon).setOnClickListener {
            close()
            trip.abandon()
        }
    }

    internal fun bindCard(view: View, card: ResumeCard) {
        val ctx = view.context
        val name = card.destination ?: ctx.getString(R.string.volt_resume_unnamed)
        val since = card.interruptedAtMs?.let { VoltBatteryUi.whenText(ctx, it) }
        view.line(
            R.id.volt_resume_label,
            since?.let { ctx.getString(R.string.volt_resume_label_when, it) }
                ?: ctx.getString(R.string.volt_resume_label),
        )
        view.line(R.id.volt_resume_destination, name)
        view.line(R.id.volt_resume_detail, card.detail)
        view.line(R.id.volt_resume_left, left(ctx, card))
        view.line(R.id.volt_resume_vehicle, VoltGarage.selected(ctx)?.nameOnScreen)
        val battery = card.battery
        view.line(
            R.id.volt_resume_battery,
            battery?.let {
                val res = if (it.estimated) R.string.volt_resume_battery_about else R.string.volt_percent
                ctx.getString(res, it.percent)
            },
        )
        view.findViewById<View>(R.id.volt_resume_battery).contentDescription =
            battery?.let {
                val res = if (it.estimated) R.string.volt_resume_battery_about_cd else R.string.volt_resume_battery_cd
                ctx.getString(res, it.percent)
            }
        bindCharge(view, card.charge)
        view.line(R.id.volt_resume_confirm_title, ctx.getString(R.string.volt_resume_confirm_title, name))
    }

    /** The charge that was open: when it started and its target. The level is asked on the charging screen. */
    private fun bindCharge(view: View, charge: ResumeCard.Charge?) {
        view.findViewById<View>(R.id.volt_resume_charge).isVisible = charge != null
        charge ?: return
        val ctx = view.context
        val started = VoltBatteryUi.whenText(ctx, charge.startedAtMs)
        view.line(R.id.volt_resume_charge_title, ctx.getString(R.string.volt_resume_charge_started, started))
        view.line(
            R.id.volt_resume_charge_text,
            ctx.getString(R.string.volt_resume_charge_target, charge.targetPercent),
        )
    }

    /** « 142 km · 2 h 10 · 1 charge left », null when nothing is known. */
    internal fun left(ctx: Context, card: ResumeCard): String? = listOfNotNull(
        card.remainingKm?.let { ctx.getString(R.string.volt_trip_km, TripDistance.number(it)) },
        card.remainingS?.let { VoltNavTrip.duration(ctx, it) },
        card.chargesLeft.takeIf { it > 0 }?.let {
            ctx.resources.getQuantityString(R.plurals.volt_trip_stops, it, it)
        },
    ).joinToString(" · ").ifEmpty { null }?.let { ctx.getString(R.string.volt_resume_left, it) }

    private fun View.line(id: Int, value: String?) = findViewById<TextView>(id).run {
        text = value
        isVisible = value != null
    }

    /** Closes [dialog] with its screen, without any answer. */
    private class CloseWith(private val screen: Activity, private val dialog: Dialog) :
        Application.ActivityLifecycleCallbacks {
        override fun onActivityDestroyed(activity: Activity) {
            if (activity === screen) dialog.dismiss()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }
}
