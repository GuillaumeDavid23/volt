package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.widget.Button
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.slider.Slider
import fr.hexoria.volt.app.VoltBatteryUi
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
    fun show(context: Context, onDone: () -> Unit = {}) {
        val dialog = BottomSheetDialog(context)
        val view = LayoutInflater.from(context).inflate(R.layout.volt_battery_picker, null)
        dialog.setContentView(view)
        val value = view.findViewById<TextView>(R.id.volt_battery_picker_value)
        val slider = view.findViewById<Slider>(R.id.volt_battery_picker_slider)
        val source = view.findViewById<TextView>(R.id.volt_battery_picker_source)

        val now = System.currentTimeMillis()
        val known = VoltVehicle.snapshot(nowMs = now).battery
        val start = known?.socPercent?.roundToInt()?.coerceIn(0, MAX_LEVEL) ?: DEFAULT_LEVEL
        source.isVisible = known != null
        if (known != null) {
            source.text = context.getString(
                R.string.volt_battery_picker_current,
                VoltBatteryUi.provenanceLines(context, now).firstOrNull().orEmpty(),
            )
        }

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
        view.findViewById<Button>(R.id.volt_battery_picker_ok).setOnClickListener {
            VoltSetup.enterManual(context, slider.value.roundToInt().toDouble())
            dialog.dismiss()
            onDone()
        }
        show(start)
        dialog.show()
    }
}
