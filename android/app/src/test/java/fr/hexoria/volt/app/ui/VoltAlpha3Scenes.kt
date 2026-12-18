package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.slider.Slider
import fr.hexoria.volt.app.VoltChargeFragment
import fr.hexoria.volt.app.VoltTripFeedbackFragment
import fr.hexoria.volt.ev.feedback.TripTopic

/**
 * Alpha 3 scenes (garage offer, battery level, route cost and comparison, charging stop, trip feedback). Texts in
 * the route rows are fixed samples, not values computed by the app: the planning panel needs the map engine.
 */
object VoltAlpha3Scenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "40-a3-vehicle-welcome" to { a -> sheet(a, inflate(a, R.layout.volt_vehicle_welcome)) },
        "41-a3-battery-picker" to ::batteryPicker,
        "42-a3-route-cost" to ::routeCost,
        "43-a3-charge" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_charge_title, VoltChargeFragment()) },
        "44-a3-trip-feedback" to ::tripFeedback,
        "45-a3-trip-feedback-settings" to { a ->
            VoltScreenshots.fragmentScreen(a, R.string.volt_feedback_settings_title, VoltTripFeedbackFragment())
        },
        "46-a3-replan-after-charge" to ::replan,
    )

    /** « Suite du trajet » after a charge shorter than planned (sample stations and levels). */
    private fun replan(a: AppCompatActivity): Bitmap {
        val message = a.getString(R.string.volt_replan_new, 42, "Ionity Aire de Beaune-Tailly", 21)
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(ContextCompat.getColor(a, R.color.volt_surface))
            addView(
                TextView(a).apply {
                    setText(R.string.volt_replan_title)
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_HeadlineSmall)
                },
            )
            addView(
                TextView(a).apply {
                    text = message
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                    setPadding(0, pad / 2, 0, pad / 2)
                },
            )
            val buttons = LinearLayout(a).apply { gravity = Gravity.END }
            buttons.addView(
                com.google.android.material.button.MaterialButton(
                    a,
                    null,
                    androidx.appcompat.R.attr.borderlessButtonStyle,
                )
                    .apply { setText(R.string.volt_replan_keep) },
            )
            buttons.addView(
                com.google.android.material.button.MaterialButton(
                    a,
                    null,
                    androidx.appcompat.R.attr.borderlessButtonStyle,
                )
                    .apply { setText(R.string.volt_replan_update) },
            )
            addView(buttons)
        }
        val root = FrameLayout(a).apply {
            setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map))
            val margin = (24 * resources.displayMetrics.density).toInt()
            addView(
                box,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply {
                        gravity = Gravity.CENTER
                        setMargins(margin, 0, margin, 0)
                    },
            )
        }
        a.setContentView(root)
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun inflate(a: AppCompatActivity, layout: Int): View = LayoutInflater.from(a).inflate(layout, null)

    private fun sheet(a: AppCompatActivity, content: View): Bitmap {
        content.setBackgroundColor(ContextCompat.getColor(a, R.color.volt_surface))
        val root = FrameLayout(a).apply {
            setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map))
            addView(
                content,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { gravity = Gravity.BOTTOM },
            )
        }
        a.setContentView(root)
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun batteryPicker(a: AppCompatActivity): Bitmap {
        val v = inflate(a, R.layout.volt_battery_picker)
        v.findViewById<Slider>(R.id.volt_battery_picker_slider).value = SAMPLE_SOC.toFloat()
        v.findViewById<TextView>(R.id.volt_battery_picker_value).text = a.getString(R.string.volt_percent, SAMPLE_SOC)
        return sheet(a, v)
    }

    private fun routeCost(a: AppCompatActivity): Bitmap {
        val column = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            val pad = resources.getDimensionPixelSize(R.dimen.volt_space_m)
            setPadding(pad, pad, pad, pad)
        }
        val vehicle = inflate(a, R.layout.volt_route_vehicle).apply { isVisible = true }
        vehicle.findViewById<TextView>(R.id.volt_route_vehicle_name).text = "Peugeot e-208 (2020)"
        val battery = inflate(a, R.layout.volt_route_ev_summary).apply { isVisible = true }
        battery.findViewById<TextView>(R.id.volt_route_ev_battery).text =
            a.getString(R.string.volt_nav_battery_arrival, "", SAMPLE_ARRIVAL)
        battery.findViewById<TextView>(R.id.volt_route_ev_departure).apply {
            isVisible = true
            text = a.getString(R.string.volt_route_departure, "62 %")
        }
        val cost = inflate(a, R.layout.volt_route_cost).apply { isVisible = true }
        val energy = a.getString(R.string.volt_cost_energy, VoltRouteCost.euros(a, SAMPLE_EUR))
        val toll = a.getString(R.string.volt_cost_toll_unknown, SAMPLE_TOLL_KM)
        cost.findViewById<TextView>(R.id.volt_route_cost_text).text = a.getString(R.string.volt_cost_line, energy, toll)
        cost.findViewById<TextView>(R.id.volt_route_cost_hint).setText(R.string.volt_cost_hint_estimated)
        cost.findViewById<TextView>(R.id.volt_route_cost_compare).apply {
            isVisible = true
            text = a.getString(
                R.string.volt_compare_line,
                listOf(
                    a.getString(R.string.volt_compare_faster, SAMPLE_MINUTES),
                    a.getString(R.string.volt_compare_more, VoltRouteCost.euros(a, SAMPLE_EXTRA_EUR)),
                    a.getString(R.string.volt_compare_adds_toll),
                ).joinToString(", "),
            )
        }
        listOf(vehicle, battery, cost).forEach(column::addView)
        return sheet(a, column)
    }

    private fun tripFeedback(a: AppCompatActivity): Bitmap {
        val v = inflate(a, R.layout.volt_trip_feedback)
        v.findViewById<TextView>(R.id.volt_feedback_trip).text =
            a.getString(R.string.volt_feedback_trip_km, SAMPLE_TRIP_MIN, SAMPLE_TRIP_KM)
        val chips = v.findViewById<ChipGroup>(R.id.volt_feedback_topics)
        TripTopic.entries.forEach { t ->
            chips.addView(
                Chip(a).apply {
                    setText(VoltTripFeedback.topicLabel(t))
                    isCheckable = true
                    isChecked = t == TripTopic.CHARGING
                },
            )
        }
        return sheet(a, v)
    }

    private const val SAMPLE_SOC = 62
    private const val SAMPLE_ARRIVAL = 31
    private const val SAMPLE_EUR = 4.10
    private const val SAMPLE_TOLL_KM = 85
    private const val SAMPLE_MINUTES = 20
    private const val SAMPLE_EXTRA_EUR = 0.60
    private const val SAMPLE_TRIP_MIN = 48
    private const val SAMPLE_TRIP_KM = 61
}
