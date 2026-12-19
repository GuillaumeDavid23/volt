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
            // there can be added as a stop from its card. Also when the button is folded on a short screen.
            activity.findViewById<View>(R.id.btn_search)
                ?.takeIf { it.isShown || it.getTag(R.id.volt_nav_fit_folded) == true }
                ?.performClick()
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
            // Alpha 4.5.1: only the charging time included; a « Duration » label repeated what the line says.
            val note = panel?.chargeNote
            label.text = note
            label.visibility = if (note != null) View.VISIBLE else View.GONE
            // « dont 2 h 17 de recharge » may need a second line on a small phone with large fonts, never an ellipsis.
            label.maxLines = 2
        }
        root.findViewById<View>(R.id.line_frame)?.setTag(R.id.volt_a451_nav_panel, panel)
        applyLevel(root, panel, level(root))
        val next = panel?.nextName
        root.findViewById<View>(R.id.volt_nav_next_stop).visibility = if (next != null) View.VISIBLE else View.GONE
        if (next != null) {
            root.text(R.id.volt_nav_next_stop_name, next)
            root.text(R.id.volt_nav_next_stop_detail, panel.nextDetail)
        }
    }

    /**
     * Alpha 4.5.1: keeps the collapsed panel within [maxHeight] (the room left under the banner and the speed) on
     * a short screen or with large fonts. The trio first drops the stop's name and distance and the destination
     * name (they stay in the commands part), then gives way to the one battery line « now → at arrival · planned »,
     * then the charging time included leaves the time line. Only where the banner would be covered otherwise (a
     * landscape phone 320 dp high at 200 %), the battery line goes too: the turn comes first.
     * The level now keeps its source and the later levels stay marked as planned at every step.
     */
    @JvmStatic
    fun fit(root: View, maxHeight: Int) {
        val header = root.findViewById<View>(R.id.line_frame) ?: return
        val panel = header.getTag(R.id.volt_a451_nav_panel) as? VoltNavTrip.Panel
        val width = header.width
        if (width == 0 || panel == null || panel.energy == NavDisplay.EnergyLayout.NONE) return
        val key = listOf(width, maxHeight, panel)
        if (header.getTag(R.id.volt_a451_nav_fit_key) == key) return
        header.setTag(R.id.volt_a451_nav_fit_key, key)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        var chosen = LEVEL_TIME
        for (level in LEVEL_FULL until LEVEL_TIME) {
            applyLevel(root, panel, level)
            header.measure(widthSpec, heightSpec)
            if (header.measuredHeight <= maxHeight) {
                chosen = level
                break
            }
        }
        header.setTag(R.id.volt_a451_nav_level, chosen)
        applyLevel(root, panel, chosen)
    }

    private fun level(root: View): Int =
        root.findViewById<View>(R.id.line_frame)?.getTag(R.id.volt_a451_nav_level) as? Int ?: LEVEL_FULL

    private fun applyLevel(root: View, panel: VoltNavTrip.Panel?, level: Int) {
        val energy = panel?.energy ?: NavDisplay.EnergyLayout.NONE
        val trio = energy == NavDisplay.EnergyLayout.TRIO
        bindSimple(
            root,
            panel?.takeIf {
                (energy == NavDisplay.EnergyLayout.SIMPLE && level < LEVEL_TIME) ||
                    (trio && level in LEVEL_LINE..LEVEL_TIGHT)
            },
        )
        bindTrio(root, panel?.takeIf { trio && level < LEVEL_LINE })
        // Last step, landscape phones at large fonts: the time left keeps its figure, the charging part goes.
        root.findViewById<TextView>(R.id.volt_nav_duration_label)?.let { label ->
            val keep = !label.text.isNullOrEmpty() && level < LEVEL_TIGHT
            label.visibility = if (keep) View.VISIBLE else View.GONE
        }
        if (trio && level == LEVEL_SHORT) {
            // A shortfall at the destination has no figure: its words stay.
            listOfNotNull(
                R.id.volt_nav_cell_next_label,
                R.id.volt_nav_cell_next_detail,
                R.id.volt_nav_cell_dest_label.takeIf { panel?.socDest != null },
            ).forEach { root.findViewById<View>(it).visibility = View.GONE }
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
        // The strip repeats the stops of the trio as a drawing; at large font sizes the room goes to the figures.
        val roomy = root.resources.configuration.fontScale < STRIP_MAX_FONT_SCALE
        val strip = panel.strip?.takeIf { roomy && root.resources.getBoolean(R.bool.volt_nav_show_strip) }
        root.findViewById<VoltEnergyStripView>(R.id.volt_nav_strip).apply {
            this.strip = strip
            visibility = if (strip != null) View.VISIBLE else View.GONE
        }
        cell(root, nowCell, panel.socNow, panel.trioNowLabel)
        cell(root, nextCell, panel.nextCellValue, panel.nextCellLabel)
        root.text(R.id.volt_nav_cell_next_detail, panel.nextCellDetail)
        cell(root, destCell, panel.socDest, panel.trioDestLabel)
        // A shortfall has no figure but must still be said.
        if (panel.socDest == null && panel.trioDestLabel != null) {
            root.findViewById<View>(R.id.volt_nav_cell_dest).visibility = View.VISIBLE
        }
        root.text(R.id.volt_nav_trio_note, panel.trioNote)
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
    private const val STRIP_MAX_FONT_SCALE = 1.5f
    private const val LEVEL_FULL = 0
    private const val LEVEL_SHORT = 1
    private const val LEVEL_LINE = 2
    private const val LEVEL_TIGHT = 3
    private const val LEVEL_TIME = 4
}
