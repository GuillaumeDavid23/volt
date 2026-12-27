package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.slider.Slider
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.ev.VoltVehicle
import kotlin.math.roundToInt

/**
 * Battery level read on the dashboard (Smart Range, A3-3). Starts on the level VoltNav currently believes (estimate
 * or last value), so a correction is one slide or a few taps on − / +, then « Valider ». The value is recorded as
 * typed by the driver, never as a measure.
 */
object VoltBatteryPicker {
    private const val DEFAULT_LEVEL = 50
    private const val MAX_LEVEL = 100

    @JvmStatic
    @JvmOverloads
    fun show(context: Context, onDone: (Int) -> Unit = {}) = show(context, null, null, onDone)

    /**
     * A level belongs to the vehicle on screen when the picker opened: with another one selected meanwhile, or when
     * [accept] refuses it, nothing is recorded and [onDone] is not called.
     *
     * [preset] starts the slider elsewhere than VoltNav's current level (a charging estimate), described by
     * [presetSource]. [onDone] receives the confirmed level, already recorded as typed by the driver.
     */
    @JvmStatic
    fun show(context: Context, preset: Int?, presetSource: String?, onDone: (Int) -> Unit) =
        showOn(context, preset, presetSource) { _, level -> onDone(level) }

    /**
     * For a screen that acts on its own views: the form comes back when the phone is turned, and [onDone] receives
     * the context of the screen it is then on, not of the one that asked.
     */
    fun showOn(
        context: Context,
        preset: Int? = null,
        presetSource: String? = null,
        accept: () -> Boolean = { true },
        onDone: (Context, Int) -> Unit,
    ) {
        ask(context, Request(VoltGarage.selected(context)?.id, preset, presetSource, accept, onDone))
    }

    private class Request(
        val vehicleId: String?,
        val preset: Int?,
        val presetSource: String?,
        val accept: () -> Boolean,
        val onDone: (Context, Int) -> Unit,
    )

    private fun ask(context: Context, request: Request): View {
        val dialog = BottomSheetDialog(context)
        val view = LayoutInflater.from(context).inflate(R.layout.volt_battery_picker, null)
        dialog.setContentView(view)
        // Fully open: at half height the actions are off the screen in landscape.
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
        val slider = bindLevel(context, view, request.preset, request.presetSource)
        view.findViewById<Button>(R.id.volt_battery_picker_ok).setOnClickListener {
            val level = slider.value.roundToInt()
            if (VoltGarage.selected(context)?.id != request.vehicleId || !request.accept()) {
                dialog.dismiss()
                Toast.makeText(context, R.string.volt_battery_picker_outdated, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            VoltSetup.enterManual(context, level.toDouble())
            dialog.dismiss()
            request.onDone(context, level)
        }
        dialog.show()
        VoltTurnedForm.keep(dialog, view) { turned -> ask(turned, request) }
        return view
    }

    /** The slider of volt_battery_level in [view], on the level VoltNav believes; its value is the level chosen. */
    internal fun bindLevel(context: Context, view: View, preset: Int?, presetSource: String?): Slider {
        val value = view.findViewById<TextView>(R.id.volt_battery_picker_value)
        val slider = view.findViewById<Slider>(R.id.volt_battery_picker_slider)
        val source = view.findViewById<TextView>(R.id.volt_battery_picker_source)
        val snapshot = VoltVehicle.snapshot(nowMs = System.currentTimeMillis())
        val known = snapshot.battery
        val start = (preset ?: known?.socPercent?.roundToInt())?.coerceIn(0, MAX_LEVEL) ?: DEFAULT_LEVEL
        // « Last level: 96 % · Old, to confirm · yesterday at 10:06 »: the same words as the home card.
        val believed = presetSource ?: VoltBatteryUi.levelLine(context, snapshot)
            ?.let { context.getString(R.string.volt_finhome_picker_last, it) }
        source.isVisible = believed != null
        believed?.let { source.text = it }

        fun show(level: Int) {
            value.text = context.getString(R.string.volt_battery_picker_value, level)
            if (slider.value.roundToInt() != level) slider.value = level.toFloat()
        }
        slider.addOnChangeListener { _, v, _ -> show(v.roundToInt()) }
        view.findViewById<Button>(R.id.volt_battery_picker_minus).setOnClickListener {
            show((slider.value.roundToInt() - 1).coerceAtLeast(0))
        }
        view.findViewById<Button>(R.id.volt_battery_picker_plus).setOnClickListener {
            show((slider.value.roundToInt() + 1).coerceAtMost(MAX_LEVEL))
        }
        slider.tag = object : VoltTurnedForm.Held {
            override var value: String
                get() = slider.value.roundToInt().toString()
                set(typed) = show(typed.toInt())
        }
        show(start)
        return slider
    }
}
