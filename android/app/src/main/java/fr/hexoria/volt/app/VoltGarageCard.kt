package fr.hexoria.volt.app

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.app.ui.VoltAdaptiveRow
import fr.hexoria.volt.app.ui.VoltFuelLevel
import fr.hexoria.volt.app.ui.uiLocale
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.ui.HomeVehicleSummary
import java.text.NumberFormat
import kotlin.math.roundToInt

/**
 * The vehicles of the garage as they are drawn: the active one with its look on the map, its range, its level and its
 * figures, the others as rows. A figure says where it comes from when touched, and to the screen reader; an estimated
 * one always carries « environ ».
 */
internal class VoltGarageCard(private val actions: Actions) {
    interface Actions {
        fun use(vehicle: GarageVehicle)
        fun edit(vehicle: GarageVehicle)
        fun prices(vehicle: GarageVehicle)
        fun delete(vehicle: GarageVehicle)
        fun changeLook()
        fun levelChanged()
    }

    fun selected(parent: ViewGroup, vehicle: GarageVehicle, others: Boolean): View {
        val ctx = parent.context
        val card = LayoutInflater.from(ctx).inflate(R.layout.volt_garage_item, parent, false)
        bindLook(card)
        name(card, vehicle)
        val kind = ctx.getString(VoltGarageFragment.kindLabel(vehicle.powertrain))
        card.findViewById<TextView>(R.id.volt_garage_detail).text =
            if (others) ctx.getString(R.string.volt_garage_active_of, kind) else kind
        card.findViewById<View>(R.id.volt_garage_edit).run {
            contentDescription = ctx.getString(R.string.volt_garage_edit) + ", " + vehicle.name
            setOnClickListener { actions.edit(vehicle) }
        }
        bindLevel(card, vehicle)
        bindTiles(card.findViewById(R.id.volt_garage_tiles), vehicle)
        return card
    }

    fun other(parent: ViewGroup, vehicle: GarageVehicle): View {
        val ctx = parent.context
        val row = LayoutInflater.from(ctx).inflate(R.layout.volt_garage_other_item, parent, false)
        name(row, vehicle)
        row.findViewById<TextView>(R.id.volt_garage_detail).text =
            ctx.getString(VoltGarageFragment.kindLabel(vehicle.powertrain))
        row.findViewById<View>(R.id.volt_garage_use).run {
            contentDescription = ctx.getString(R.string.volt_garage_use) + ", " + vehicle.name
            setOnClickListener { actions.use(vehicle) }
        }
        return row
    }

    private fun name(card: View, vehicle: GarageVehicle) {
        card.findViewById<TextView>(R.id.volt_garage_name).text = vehicle.nameOnScreen
        card.findViewById<ImageButton>(R.id.volt_garage_more).run {
            contentDescription = context.getString(R.string.volt_garage_more, vehicle.name)
            setOnClickListener { showMenu(it, vehicle) }
        }
    }

    private fun showMenu(anchor: View, vehicle: GarageVehicle) {
        val entries = listOf(
            R.string.volt_garage_edit to actions::edit,
            R.string.volt_garage_prices to actions::prices,
            R.string.volt_garage_delete to actions::delete,
        )
        val menu = PopupMenu(anchor.context, anchor)
        entries.forEachIndexed { i, (title, _) -> menu.menu.add(0, i, i, title) }
        menu.setOnMenuItemClickListener {
            entries[it.itemId].second(vehicle)
            true
        }
        menu.show()
    }

    /** The marker as navigation draws it (same painter), with its style and colour. */
    private fun bindLook(card: View) {
        val ctx = card.context
        val look = VehicleAppearanceStore.load(ctx)
        card.findViewById<VehicleMarkerView>(R.id.volt_garage_marker).run {
            showMap = true
            setAppearance(look, animate = false)
        }
        card.findViewById<View>(R.id.volt_garage_appearance).run {
            contentDescription = listOf(
                R.string.volt_garage_change_look,
                VehicleAppearanceFragment.styleName(look.style),
                VehicleAppearanceFragment.colorName(look.color),
            ).joinToString { ctx.getString(it) }
            setOnClickListener { actions.changeLook() }
        }
    }

    /** What is left and how far it goes, or the button that asks for it. */
    private class Level(
        val percent: Int?,
        val shown: String?,
        val rangeKm: Int?,
        val state: String,
        val warn: Boolean,
        val ask: () -> Unit,
    )

    private fun level(ctx: Context, vehicle: GarageVehicle): Level? {
        VoltFuelLevel.of(ctx)?.let { fuel ->
            return Level(fuel.percent, fuel.liters, fuel.rangeKm, fuel.origin, false) {
                VoltFuelLevel.ask(ctx, actions::levelChanged)
            }
        }
        if (vehicle.battery == null) return null
        val telemetry = VoltVehicle.snapshot()
        // The rules of the home card: no range from a level that is too old.
        val summary =
            HomeVehicleSummary.of(telemetry.battery, telemetry.status, telemetry.rangeKm, telemetry.measured)
        val percent = summary.percent
        return Level(
            percent,
            percent?.let { ctx.getString(R.string.volt_percent, it) },
            summary.rangeKm ?: VoltFuel.electricKm(ctx)?.roundToInt(),
            VoltBatteryUi.shortProvenance(ctx),
            summary.state.warn,
        ) { VoltBatteryUi.askManualLevel(ctx) { actions.levelChanged() } }
    }

    private fun bindLevel(card: View, vehicle: GarageVehicle) {
        val ctx = card.context
        val level = level(ctx, vehicle)
        val row = card.findViewById<View>(R.id.volt_garage_level_row)
        val missing = card.findViewById<View>(R.id.volt_garage_no_level)
        row.isVisible = level?.shown != null
        missing.isVisible = level != null && level.shown == null
        if (level == null) return
        card.findViewById<TextView>(R.id.volt_garage_no_level_text).setText(
            if (vehicle.powertrain.hasBattery) {
                R.string.volt_garage_no_battery_level
            } else {
                R.string.volt_garage_no_fuel_level
            },
        )
        card.findViewById<View>(R.id.volt_garage_enter_level).setOnClickListener { level.ask() }
        val range = card.findViewById<TextView>(R.id.volt_garage_range)
        range.isVisible = level.rangeKm != null
        range.text = level.rangeKm?.let { ctx.getString(R.string.volt_garage_range, it) }
        card.findViewById<TextView>(R.id.volt_garage_level).text = level.shown
        card.findViewById<LinearProgressIndicator>(R.id.volt_garage_level_bar).run {
            isVisible = level.percent != null
            progress = level.percent ?: 0
        }
        card.findViewById<TextView>(R.id.volt_garage_source).run {
            text = level.state
            if (level.warn) setTextColor(ContextCompat.getColor(ctx, R.color.volt_warning))
        }
        row.contentDescription = ctx.getString(
            R.string.volt_garage_level_desc,
            listOfNotNull(range.text.takeIf { range.isVisible }, level.shown, level.state).joinToString(),
        )
        row.setOnClickListener { level.ask() }
    }

    private class Figure(val label: Int, val value: Sourced<Double>?, val format: Int)

    private fun figures(vehicle: GarageVehicle): List<Figure> = buildList {
        val battery = vehicle.battery
        val fuel = vehicle.fuel
        if (battery != null) {
            add(Figure(R.string.volt_garage_tile_battery, battery.usableKwh, R.string.volt_garage_tile_kwh))
        }
        if (fuel != null) {
            add(Figure(R.string.volt_garage_tile_tank, fuel.tankLiters, R.string.volt_garage_tile_l))
            add(Figure(R.string.volt_garage_tile_consumption, fuel.consumptionL100km, R.string.volt_garage_tile_l100))
        } else if (battery != null) {
            val kwh = battery.consumptionWhKm?.let {
                Sourced(it.value / VoltGarageFragment.WH_KM_PER_KWH_100KM, it.provenance, it.source)
            }
            add(Figure(R.string.volt_garage_tile_consumption, kwh, R.string.volt_garage_tile_kwh100))
        }
    }

    /** Two by two; one under the other when a word would be cut. */
    private fun bindTiles(tiles: LinearLayout, vehicle: GarageVehicle) {
        val ctx = tiles.context
        val gap = ctx.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        figures(vehicle).chunked(2).forEach { pair ->
            val row = VoltAdaptiveRow(ctx)
            pair.forEachIndexed { i, figure ->
                val tile = tile(row, vehicle, figure)
                if (i > 0) (tile.layoutParams as LinearLayout.LayoutParams).marginStart = gap
                row.addView(tile)
            }
            tiles.addView(
                row,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = gap },
            )
        }
    }

    private fun tile(row: ViewGroup, vehicle: GarageVehicle, figure: Figure): View {
        val ctx = row.context
        val tile = LayoutInflater.from(ctx).inflate(R.layout.volt_garage_tile, row, false)
        val label = ctx.getString(figure.label)
        val value = figure.value?.let { shown(ctx, it, figure.format) }
        tile.findViewById<TextView>(R.id.volt_garage_tile_label).text = label
        tile.findViewById<TextView>(R.id.volt_garage_tile_value).run {
            text = value?.let(::smallUnit) ?: ctx.getString(R.string.volt_garage_tile_missing)
            if (value == null) setTextColor(ContextCompat.getColor(ctx, R.color.volt_brand))
        }
        val origin = figure.value?.let { ctx.getString(VoltGarageFragment.provenanceLabel(it.provenance)) }
        tile.contentDescription =
            listOfNotNull(label, value ?: ctx.getString(R.string.volt_garage_tile_missing), origin).joinToString()
        tile.setOnClickListener {
            if (value == null || origin == null) {
                actions.edit(vehicle)
            } else {
                MaterialAlertDialogBuilder(ctx)
                    .setTitle("$label : $value")
                    .setMessage(ctx.getString(R.string.volt_garage_tile_origin, origin))
                    .setPositiveButton(R.string.ok, null)
                    .setNeutralButton(R.string.volt_garage_edit) { _, _ -> actions.edit(vehicle) }
                    .show()
            }
        }
        return tile
    }

    private fun shown(ctx: Context, value: Sourced<Double>, format: Int): String {
        val number = NumberFormat.getNumberInstance(uiLocale(ctx)).apply { maximumFractionDigits = 1 }
        val text = ctx.getString(format, number.format(value.value))
        val known = value.provenance in SURE
        return if (known) text else ctx.getString(R.string.volt_garage_approx, text)
    }

    /** « 16 kWh/100 km » holds on one line of half a phone, the number first. */
    private fun smallUnit(text: String): CharSequence {
        val unit = text.indexOfFirst(Char::isLetter).takeIf { it > 0 } ?: return text
        return SpannableString(text).apply {
            setSpan(RelativeSizeSpan(UNIT_SIZE), unit, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private companion object {
        const val UNIT_SIZE = 0.78f
        val SURE = setOf(Provenance.MEASURED, Provenance.MANUFACTURER, Provenance.PROVIDER, Provenance.MANUAL)
    }
}
