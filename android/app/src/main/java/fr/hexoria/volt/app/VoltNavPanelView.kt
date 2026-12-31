package fr.hexoria.volt.app

import android.app.Activity
import android.content.Intent
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import app.organicmaps.sdk.car.renderer.ArrivalIcon
import com.google.android.material.bottomsheet.BottomSheetBehavior
import fr.hexoria.volt.app.testers.VoltTesterMarks
import fr.hexoria.volt.app.ui.VoltEnergyStripView
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.nav.NavDisplay

/**
 * Puts a [VoltNavTrip.Panel] in the navigation panel (layout_nav_bottom). Hidden parts stay hidden, never guessed.
 * Alpha 4.5 (A3 hybride): a direct trip shows one battery line; a trip with charging ahead shows the trio
 * now / next charging stop / arrival, and the strip of what is left to drive once opened.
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
        // The level on the panel is the one to correct, without leaving the guidance; read on the car, nothing to type.
        val battery = View.OnClickListener {
            if (VoltVehicle.snapshot().measured) vehicle.onClick(it) else VoltBatteryUi.askManualLevel(activity)
        }
        root.findViewById<View>(R.id.volt_nav_battery).setOnClickListener(battery)
        root.findViewById<View>(R.id.volt_nav_cell_now).setOnClickListener(battery)
        listOf(R.id.volt_nav_fuel, R.id.volt_nav_fuel_open).forEach {
            root.findViewById<View>(it).setOnClickListener(vehicle)
        }
        root.findViewById<View>(R.id.volt_nav_more).setOnClickListener { toggle.run() }
        root.findViewById<View>(R.id.volt_nav_cmd_voice_settings).setOnClickListener { voiceSettings.run() }
        root.findViewById<View>(R.id.volt_nav_cmd_overview).setOnClickListener {
            toggle.run()
            VoltNavOverview.show(activity)
        }
        root.findViewById<View>(R.id.volt_nav_cmd_routes).setOnClickListener {
            toggle.run()
            VoltNavRoutes.reopen(paused = true)
        }
        VoltTesterMarks.bind(root.findViewById(R.id.volt_nav_cmd_mark)) { toggle.run() }
        root.findViewById<View>(R.id.volt_nav_cmd_search).setOnClickListener {
            toggle.run()
            // The map search button opens the along-route search (charging, parking, food, any place); a place found
            // there can be added as a stop from its card. Also when the button is folded on a short screen.
            activity.findViewById<View>(R.id.btn_search)
                ?.takeIf { it.isShown || it.getTag(R.id.volt_nav_fit_folded) == true }
                ?.performClick()
        }
    }

    /**
     * Stabilisation 4.5.1: the opened commands stop under the manoeuvre banner instead of covering it on a small
     * phone; their part scrolls. Kept up to date when the banner or the screen changes size.
     */
    @JvmStatic
    fun capSheet(activity: Activity, behavior: BottomSheetBehavior<View>) {
        val parent = activity.findViewById<View>(R.id.nav_bottom_sheet_coordinator) ?: return
        val banner = activity.findViewById<View>(R.id.volt_nav_banner_card) ?: return
        val update = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val max = sheetMaxHeight(parent, banner)
            if (behavior.maxHeight != max) behavior.maxHeight = max
        }
        parent.addOnLayoutChangeListener(update)
        banner.addOnLayoutChangeListener(update)
    }

    /** Room for the opened sheet under the banner, or -1 (no limit) while the banner is not laid out. */
    @JvmStatic
    fun sheetMaxHeight(parent: View, banner: View): Int {
        if (parent.height == 0 || banner.height == 0 || !banner.isShown) return NO_LIMIT
        val parentAt = IntArray(2).also { parent.getLocationInWindow(it) }
        val bannerAt = IntArray(2).also { banner.getLocationInWindow(it) }
        val bannerBottom = bannerAt[1] + banner.height - parentAt[1]
        val gap = parent.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        return (parent.height - bannerBottom - gap).coerceAtLeast(0)
    }

    /** Turns the « more » button over while the commands are open. */
    @JvmStatic
    fun onExpanded(root: View, expanded: Boolean) {
        root.findViewById<View>(R.id.volt_nav_more)?.rotation = if (expanded) HALF_TURN else 0f
    }

    /** The sheet is at rest, open or folded: an open one shortens its header for the commands (see [fit]). */
    @JvmStatic
    fun onSettled(root: View, expanded: Boolean) {
        val header = root.findViewById<View>(R.id.line_frame) ?: return
        if ((header.getTag(R.id.volt_nav_more) == true) == expanded) return
        header.setTag(R.id.volt_nav_more, expanded)
        header.requestLayout()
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
        bindRestArea(root, panel)
        bindStrip(root, panel)
        val next = panel?.nextName
        root.findViewById<View>(R.id.volt_nav_next_stop).visibility = if (next != null) View.VISIBLE else View.GONE
        if (next != null) {
            root.text(R.id.volt_nav_next_stop_name, next)
            root.text(R.id.volt_nav_next_stop_detail, panel.nextDetail)
        }
    }

    /**
     * The figures are those of the last position or of the route being replaced: dimmed and said so, until the next
     * [bind]. The commands, the arrival offer and the traffic stay as they are.
     */
    @JvmStatic
    fun outdated(root: View, outdated: Boolean) {
        figures.forEach { root.findViewById<View>(it)?.alpha = if (outdated) OUTDATED_ALPHA else 1f }
        if (!outdated) return
        root.findViewById<TextView>(R.id.volt_nav_duration_label)?.let {
            it.setText(R.string.volt_nav_last_figures)
            it.maxLines = 2
        }
        val header = root.findViewById<View>(R.id.line_frame) ?: return
        applyLevel(root, header.getTag(R.id.volt_a451_nav_panel) as? VoltNavTrip.Panel, level(root))
    }

    private val figures = listOf(
        R.id.volt_nav_arrival,
        R.id.volt_nav_figures,
        R.id.volt_nav_battery,
        R.id.volt_nav_energy_trio,
        R.id.volt_nav_fuel,
        R.id.volt_nav_fuel_open,
        R.id.volt_nav_strip,
        R.id.volt_nav_rest_area,
        R.id.volt_nav_next_stop,
        R.id.navigation_progress,
    )

    /**
     * Alpha 4.5.1: keeps the collapsed panel within [maxHeight] (the room left under the banner and the speed) on
     * a short screen or with large fonts. The trio first drops the stop's name and distance and the destination
     * name (they stay in the commands part), then gives way to the one battery line « now → at arrival · planned »,
     * then the charging time included leaves the time line, then the remaining time and distance (they stay in the
     * commands part) so the battery line keeps its place next to the arrival time. Only where the banner would still
     * be covered (none of the captured screens), the battery line goes too: the turn comes first.
     * The level now keeps its source and the later levels stay marked as planned at every step.
     *
     * Alpha 6.1: once the panel is open, the header aims at half of that room, down to the arrival time alone: in
     * landscape at 200 % « Arrêter » could not be reached. The battery is back once the panel is folded.
     */
    @JvmStatic
    fun fit(root: View, maxHeight: Int) {
        val header = root.findViewById<View>(R.id.line_frame) ?: return
        val panel = header.getTag(R.id.volt_a451_nav_panel) as? VoltNavTrip.Panel
        val width = header.width
        if (width == 0 || panel == null || !panel.hasEnergy) return
        val open = header.getTag(R.id.volt_nav_more) == true
        val note = root.findViewById<TextView>(R.id.volt_nav_duration_label)?.text?.toString()
        val key = listOf(width, maxHeight, panel, open, note)
        if (header.getTag(R.id.volt_a451_nav_fit_key) == key) return
        header.setTag(R.id.volt_a451_nav_fit_key, key)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        val rest = root.findViewById<View>(R.id.volt_nav_rest_area)
        rest.setTag(R.id.volt_nav_rest_area, null)
        bindRestArea(root, panel)
        fun first(levels: IntRange, limit: Int): Int? = levels.firstOrNull { level ->
            applyLevel(root, panel, level)
            header.measure(widthSpec, heightSpec)
            header.measuredHeight <= limit
        }
        // The rest area is the first to give way: nothing else is shortened for it.
        val room = if (open) maxHeight / 2 else maxHeight
        if (panel.restArea != null && first(LEVEL_FULL..LEVEL_FULL, room) == null) {
            rest.setTag(R.id.volt_nav_rest_area, NO_ROOM)
            rest.visibility = View.GONE
        }
        val chosen = if (panel.energy == NavDisplay.EnergyLayout.NONE) {
            // Only the fuel line can give way, to the commands part.
            first(LEVEL_FULL..LEVEL_FULL, room) ?: LEVEL_SHORT
        } else {
            energyLevel(open, maxHeight, ::first)
        }
        header.setTag(R.id.volt_a451_nav_level, chosen)
        applyLevel(root, panel, chosen)
    }

    private fun energyLevel(open: Boolean, maxHeight: Int, first: (IntRange, Int) -> Int?): Int {
        val folded = first(LEVEL_FULL until LEVEL_TIME, maxHeight) ?: LEVEL_TIME
        if (!open) return folded
        return first(folded..LEVEL_ENERGY, maxHeight / 2)
            ?: first(LEVEL_ENERGY..LEVEL_ENERGY, maxHeight * 2 / 3) // the battery is worth a line of commands
            ?: LEVEL_ARRIVAL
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
                    (trio && level in LEVEL_LINE..LEVEL_ENERGY_SHORT)
            },
        )
        bindTrio(root, panel?.takeIf { trio && level < LEVEL_LINE })
        bindFuel(root, panel?.fuel, inHeader = !trio && level == LEVEL_FULL)
        // Last step, landscape phones at large fonts: the time left keeps its figure, the charging part goes.
        root.findViewById<TextView>(R.id.volt_nav_duration_label)?.let { label ->
            val keep = !label.text.isNullOrEmpty() && level < LEVEL_TIGHT
            label.visibility = if (keep) View.VISIBLE else View.GONE
        }
        energyFirst(root, panel, level)
        if (trio && level == LEVEL_SHORT) {
            // A shortfall at the destination has no figure: its words stay.
            listOfNotNull(
                R.id.volt_nav_cell_next_label,
                R.id.volt_nav_cell_next_detail,
                R.id.volt_nav_cell_dest_label.takeIf { panel?.socDest != null },
            ).forEach { root.findViewById<View>(it).visibility = View.GONE }
        }
    }

    /**
     * Stabilisation 4.5.1: on a landscape phone at 200 % the battery line outranks the remaining time (it stays in
     * the commands part), then « à l'arrivée · prévu » becomes « prévu »; the level keeps its source.
     */
    private fun energyFirst(root: View, panel: VoltNavTrip.Panel?, level: Int) {
        val energyFirst = level == LEVEL_ENERGY || level == LEVEL_ENERGY_SHORT || level == LEVEL_ARRIVAL
        root.findViewById<View>(R.id.volt_nav_figures)?.visibility = if (energyFirst) View.GONE else View.VISIBLE
        if (level == LEVEL_ENERGY_SHORT && panel?.socDest != null) {
            root.text(R.id.volt_nav_battery_dest_label, root.context.getString(R.string.volt_nav_planned))
        }
        // Last resort before giving the battery up: a smaller arrival time.
        root.findViewById<TextView>(R.id.time_estimate)?.let { eta ->
            val full = eta.getTag(R.id.volt_a451_nav_level) as? Float ?: eta.textSize.also {
                eta.setTag(R.id.volt_a451_nav_level, it)
            }
            val size = if (level == LEVEL_ENERGY_SHORT) full * SMALL_ETA else full
            if (eta.textSize != size) eta.setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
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

    /** The tank, in the folded panel when there is room for it, else with the commands: one place, never neither. */
    private fun bindFuel(root: View, fuel: VoltNavTrip.Fuel?, inHeader: Boolean) {
        val color = if (fuel?.low == true) R.color.volt_warning else R.color.volt_on_surface_secondary
        fuelRows.forEach { (ids, header) ->
            root.findViewById<View>(ids.cell).visibility =
                if (fuel != null && header == inHeader) View.VISIBLE else View.GONE
            root.text(ids.value, fuel?.liters)
            root.text(ids.label, fuel?.detail)
        }
        listOf(R.id.volt_nav_fuel_icon, R.id.volt_nav_fuel_open_icon).forEach {
            ImageViewCompat.setImageTintList(
                root.findViewById<ImageView>(it),
                ContextCompat.getColorStateList(root.context, color),
            )
        }
    }

    /** One plain line, left out where [fit] found no room for it. */
    private fun bindRestArea(root: View, panel: VoltNavTrip.Panel?) {
        val view = root.findViewById<TextView>(R.id.volt_nav_rest_area) ?: return
        view.text = panel?.restArea
        val noRoom = panel?.hasEnergy == true && view.getTag(R.id.volt_nav_rest_area) == NO_ROOM
        val shown = panel?.restArea != null && !noRoom
        view.visibility = if (shown) View.VISIBLE else View.GONE
    }

    /** The drawing of what is left to drive, in the opened panel: the folded one keeps the map and the figures. */
    private fun bindStrip(root: View, panel: VoltNavTrip.Panel?) {
        val shown = panel?.energy == NavDisplay.EnergyLayout.TRIO &&
            root.resources.getBoolean(R.bool.volt_nav_show_strip)
        val strip = panel?.strip?.takeIf { shown }
        root.findViewById<VoltEnergyStripView>(R.id.volt_nav_strip).apply {
            this.strip = strip
            visibility = if (strip != null) View.VISIBLE else View.GONE
        }
    }

    private fun bindTrio(root: View, panel: VoltNavTrip.Panel?) {
        root.findViewById<View>(R.id.volt_nav_energy_trio).visibility = if (panel != null) View.VISIBLE else View.GONE
        if (panel == null) return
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
        root.findViewById<ImageView>(R.id.volt_nav_cell_dest_icon).apply {
            val color = if (panel.destLevel == VoltNavBattery.Level.NORMAL) {
                R.color.volt_arrival
            } else {
                VoltNavBattery.look(panel.destLevel).icon
            }
            setImageDrawable(ArrivalIcon(context, panel.destPercent ?: 0.0))
            ImageViewCompat.setImageTintList(this, ContextCompat.getColorStateList(context, color))
        }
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

    /** Where the tank may be shown, and whether that is the folded panel. */
    private val fuelRows = listOf(
        Cell(R.id.volt_nav_fuel, R.id.volt_nav_fuel_text, R.id.volt_nav_fuel_detail) to true,
        Cell(R.id.volt_nav_fuel_open, R.id.volt_nav_fuel_open_text, R.id.volt_nav_fuel_open_detail) to false,
    )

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
    private const val NO_LIMIT = -1
    private const val NO_ROOM = "no room"
    private const val SMALL_ETA = 0.6f
    private const val OUTDATED_ALPHA = 0.5f
    private const val LEVEL_FULL = 0
    private const val LEVEL_SHORT = 1
    private const val LEVEL_LINE = 2
    private const val LEVEL_TIGHT = 3
    private const val LEVEL_ENERGY = 4
    private const val LEVEL_ENERGY_SHORT = 5
    private const val LEVEL_TIME = 6

    /** Open panel only: the arrival time, the rest of the room is for the commands. */
    private const val LEVEL_ARRIVAL = 7
}
