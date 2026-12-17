package fr.hexoria.volt.app

import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R

/** Puts a [VoltNavTrip.Panel] in the navigation panel (layout_nav_bottom). Hidden parts stay hidden, never guessed. */
object VoltNavPanelView {
    @JvmStatic
    fun bind(root: View, panel: VoltNavTrip.Panel?) {
        root.findViewById<TextView>(R.id.volt_nav_duration_label)?.let { label ->
            val note = panel?.chargeNote
            label.text = note ?: root.context.getString(R.string.volt_nav_duration)
            // « dont ⚡ 2 h 17 » may need a second line on a small phone with large fonts, never an ellipsis.
            label.maxLines = if (note != null) 2 else 1
            label.gravity = Gravity.CENTER
        }
        val battery = root.findViewById<View>(R.id.volt_nav_battery)
        val now = panel?.socNow
        val dest = panel?.socDestLabel
        battery.visibility = if (now != null || dest != null) View.VISIBLE else View.GONE
        if (panel != null) {
            root.text(R.id.volt_nav_battery_text, now)
            root.text(R.id.volt_nav_battery_source, panel.socNowSource?.takeIf { now != null })
            root.text(R.id.volt_nav_battery_dest, panel.socDest)
            root.text(R.id.volt_nav_battery_dest_label, dest)
            root.findViewById<View>(R.id.volt_nav_battery_arrow).visibility =
                if (now != null && dest != null) View.VISIBLE else View.GONE
            val look = VoltNavBattery.look(panel.destLevel)
            val context = root.context
            val color = ContextCompat.getColor(
                context,
                if (panel.destLevel == VoltNavBattery.Level.NORMAL) R.color.volt_on_surface else look.icon,
            )
            root.findViewById<TextView>(R.id.volt_nav_battery_dest).setTextColor(color)
            ImageViewCompat.setImageTintList(
                root.findViewById<ImageView>(R.id.volt_nav_battery_icon),
                ContextCompat.getColorStateList(context, look.icon),
            )
        }
        val next = panel?.nextName
        root.findViewById<View>(R.id.volt_nav_next_stop).visibility = if (next != null) View.VISIBLE else View.GONE
        if (next != null) {
            root.text(R.id.volt_nav_next_stop_name, next)
            root.text(R.id.volt_nav_next_stop_detail, panel.nextDetail)
        }
    }

    private fun View.text(id: Int, value: String?) {
        val view = findViewById<TextView>(id)
        view.text = value
        view.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
    }
}
