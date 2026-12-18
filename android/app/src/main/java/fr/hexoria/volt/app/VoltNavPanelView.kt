package fr.hexoria.volt.app

import android.app.Activity
import android.content.Intent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltEnergyStripView
import fr.hexoria.volt.ev.nav.NavDisplay

/**
 * Puts a [VoltNavTrip.Panel] in the navigation panel (layout_nav_bottom). Hidden parts stay hidden, never guessed.
 * Alpha 4.5 (A3 hybride): a direct trip shows one battery line; a trip with charging ahead shows the strip of what
 * is left to drive and the trio now / next charging stop / arrival.
 */
object VoltNavPanelView {
    /**
     * Wires the Volt commands of the panel once. [toggle] opens or folds the commands, [voiceSettings] opens the
     * voice instructions settings (the same entry as when no voice is available). Overview and routes fold the
     * commands first, so the map (or the preparation) is seen at once.
     */
    @JvmStatic
    fun install(activity: Activity, root: View, toggle: Runnable, voiceSettings: Runnable) {
        val vehicle = View.OnClickListener { activity.startActivity(Intent(activity, VoltVehicleActivity::class.java)) }
        root.findViewById<View>(R.id.volt_nav_battery).setOnClickListener(vehicle)
        root.findViewById<View>(R.id.volt_nav_cell_now).setOnClickListener(vehicle)
        root.findViewById<View>(R.id.volt_nav_more).setOnClickListener { toggle.run() }
        root.findViewById<View>(R.id.volt_nav_cmd_voice_settings).setOnClickListener { voiceSettings.run() }
        root.findViewById<View>(R.id.volt_nav_cmd_overview).setOnClickListener {
            toggle.run()
            VoltNavOverview.show(activity)
        }
        root.findViewById<View>(R.id.volt_nav_cmd_routes).setOnClickListener {
            toggle.run()
            VoltNavRoutes.reopen()
        }
        root.findViewById<View>(R.id.volt_nav_cmd_search).setOnClickListener {
            toggle.run()
            // The map search button opens the along-route search (charging, parking, food, any place); a place found
            // there can be added as a stop from its card.
            activity.findViewById<View>(R.id.btn_search)?.takeIf { it.isShown }?.performClick()
        }
    }

    /** Turns the « more » button over while the commands are open. */
    @JvmStatic
    fun onExpanded(root: View, expanded: Boolean) {
        root.findViewById<View>(R.id.volt_nav_more)?.rotation = if (expanded) HALF_TURN else 0f
    }

    @JvmStatic
    fun bind(root: View, panel: VoltNavTrip.Panel?) {
        root.findViewById<TextView>(R.id.volt_nav_duration_label)?.let { label ->
            val note = panel?.chargeNote
            label.text = note ?: root.context.getString(R.string.volt_nav_duration)
            // « dont ⚡ 2 h 17 » may need a second line on a small phone with large fonts, never an ellipsis.
            label.maxLines = if (note != null) 2 else 1
        }
        val energy = panel?.energy ?: NavDisplay.EnergyLayout.NONE
        bindSimple(root, panel?.takeIf { energy == NavDisplay.EnergyLayout.SIMPLE })
        bindTrio(root, panel?.takeIf { energy == NavDisplay.EnergyLayout.TRIO })
        val next = panel?.nextName
        root.findViewById<View>(R.id.volt_nav_next_stop).visibility = if (next != null) View.VISIBLE else View.GONE
        if (next != null) {
            root.text(R.id.volt_nav_next_stop_name, next)
            root.text(R.id.volt_nav_next_stop_detail, panel.nextDetail)
        }
    }

    private fun bindSimple(root: View, panel: VoltNavTrip.Panel?) {
        val now = panel?.socNow
        val dest = panel?.socDestLabel
        root.findViewById<View>(R.id.volt_nav_battery).visibility =
            if (now != null || dest != null) View.VISIBLE else View.GONE
        if (panel == null) return
        root.text(R.id.volt_nav_battery_text, now)
        root.text(R.id.volt_nav_battery_source, panel.socNowSource?.takeIf { now != null })
        root.text(R.id.volt_nav_battery_dest, panel.socDest)
        root.text(R.id.volt_nav_battery_dest_label, dest)
        root.findViewById<View>(R.id.volt_nav_battery_arrow).visibility =
            if (now != null && dest != null) View.VISIBLE else View.GONE
        destColors(root, panel, R.id.volt_nav_battery_dest, R.id.volt_nav_battery_icon)
    }

    private fun bindTrio(root: View, panel: VoltNavTrip.Panel?) {
        root.findViewById<View>(R.id.volt_nav_energy_trio).visibility = if (panel != null) View.VISIBLE else View.GONE
        if (panel == null) return
        val strip = panel.strip?.takeIf { root.resources.getBoolean(R.bool.volt_nav_show_strip) }
        root.findViewById<VoltEnergyStripView>(R.id.volt_nav_strip).apply {
            this.strip = strip
            visibility = if (strip != null) View.VISIBLE else View.GONE
        }
        val context = root.context
        val nowLabel = listOfNotNull(context.getString(R.string.volt_nav_trio_now), panel.socNowSource)
            .joinToString(NavDisplay.SEPARATOR)
        cell(root, nowCell, panel.socNow, nowLabel)
        cell(root, nextCell, panel.nextCellValue, panel.nextCellLabel)
        cell(root, destCell, panel.socDest, panel.destCellLabel)
        // A shortfall has no figure but must still be said.
        if (panel.socDest == null && panel.destCellLabel != null) {
            root.findViewById<View>(R.id.volt_nav_cell_dest).visibility = View.VISIBLE
        }
        destColors(root, panel, R.id.volt_nav_cell_dest_value, null)
    }

    /** A trio cell is shown only with its figure; its label alone would be a promise without a value. */
    private fun cell(root: View, ids: Cell, value: String?, label: String?) {
        root.findViewById<View>(ids.cell).visibility = if (value != null) View.VISIBLE else View.GONE
        root.text(ids.value, value)
        root.text(ids.label, label)
    }

    private data class Cell(val cell: Int, val value: Int, val label: Int)

    private val nowCell = Cell(R.id.volt_nav_cell_now, R.id.volt_nav_cell_now_value, R.id.volt_nav_cell_now_label)
    private val nextCell = Cell(R.id.volt_nav_cell_next, R.id.volt_nav_cell_next_value, R.id.volt_nav_cell_next_label)
    private val destCell = Cell(R.id.volt_nav_cell_dest, R.id.volt_nav_cell_dest_value, R.id.volt_nav_cell_dest_label)

    private fun destColors(root: View, panel: VoltNavTrip.Panel, valueId: Int, iconId: Int?) {
        val context = root.context
        val look = VoltNavBattery.look(panel.destLevel)
        val color = ContextCompat.getColor(
            context,
            if (panel.destLevel == VoltNavBattery.Level.NORMAL) R.color.volt_on_surface else look.icon,
        )
        root.findViewById<TextView>(valueId).setTextColor(color)
        iconId?.let {
            ImageViewCompat.setImageTintList(
                root.findViewById<ImageView>(it),
                ContextCompat.getColorStateList(context, look.icon),
            )
        }
    }

    private fun View.text(id: Int, value: String?) {
        val view = findViewById<TextView>(id)
        view.text = value
        view.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    private const val HALF_TURN = 180f
}
