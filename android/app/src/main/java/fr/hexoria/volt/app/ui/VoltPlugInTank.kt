package fr.hexoria.volt.app.ui

import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.ev.range.RangeEstimator
import kotlin.math.roundToInt

/** Plug-in hybrid on the vehicle screen: range on the battery, fuel left, how far both go, and a way to enter it. */
internal object VoltPlugInTank {
    fun bind(screen: View, onChanged: () -> Unit) {
        val ctx = screen.context
        val tank = VoltFuelLevel.besideBattery(ctx)
        val button = screen.findViewById<View>(R.id.volt_fuel_level_button)
        screen.findViewById<View>(R.id.volt_tiles_fuel).isVisible = tank != null
        button.isVisible = tank != null
        if (tank == null) return
        val electricKm = VoltFuel.electricKm(ctx)?.roundToInt()
        if (electricKm != null) {
            val km = ctx.getString(R.string.volt_dash_range_value, electricKm)
            val basis = ctx.getString(R.string.volt_dash_range_basis, RangeEstimator.RANGE_SPEED_KMH.roundToInt())
            show(screen.findViewById(R.id.volt_tile_range), R.string.volt_fuel_electric_range, km, basis)
        }
        button.setOnClickListener { VoltFuelLevel.ask(ctx, onChanged) }
        val left = tank.liters ?: ctx.getString(R.string.volt_a451_coherence_level_unknown)
        show(screen.findViewById(R.id.volt_tile_tank), R.string.volt_fuel_tank_left, left, tank.origin)
        val total = tank.rangeKm?.let { fuel -> electricKm?.let { (fuel + it) / STEP_KM * STEP_KM } }
        val totalTile = screen.findViewById<View>(R.id.volt_tile_total)
        totalTile.isVisible = total != null
        if (total != null) {
            val value = ctx.getString(R.string.volt_dash_range_value, total)
            show(totalTile, R.string.volt_fuel_total_range, value, ctx.getString(R.string.volt_fuel_total_range_note))
        }
    }

    /** The step of the fuel range. */
    private const val STEP_KM = 10

    private fun show(tile: View, label: Int, value: String, note: String) {
        tile.findViewById<TextView>(R.id.volt_tile_label).setText(label)
        tile.findViewById<TextView>(R.id.volt_tile_value).text = value
        tile.findViewById<TextView>(R.id.volt_tile_sub).apply {
            text = note
            isVisible = true
        }
    }
}
