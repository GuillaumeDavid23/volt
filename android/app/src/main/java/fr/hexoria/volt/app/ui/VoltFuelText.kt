package fr.hexoria.volt.app.ui

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.ev.energy.FuelUse
import fr.hexoria.volt.ev.energy.MissingFigure
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import java.text.NumberFormat
import kotlin.math.roundToInt

/** Words for the fuel side of a trip, the same on the phone and in the car. */
object VoltFuelText {
    /** « ≈ 6,2 l · 5,4 l/100 km », then the refuel advice when there is one. Null when the figures are missing. */
    @JvmStatic
    fun trip(ctx: Context, outlook: TripEnergyOutlook): String? {
        val fuel = outlook.fuel ?: return null
        val use = ctx.getString(R.string.volt_fuel_trip, number(ctx, fuel.liters), number(ctx, fuel.averageL100km))
        return listOfNotNull(use, advice(ctx, fuel)).joinToString("\n")
    }

    /** « Plein à prévoir d'ici 60 km environ », or how far the tank goes; null when the level is unknown. */
    @JvmStatic
    fun advice(ctx: Context, fuel: FuelUse): String? = when (fuel.refuel) {
        RefuelNeed.NEEDED -> {
            val km = roundedDown(fuel.refuelWithinKm ?: 0.0)
            if (km > 0) ctx.getString(R.string.volt_fuel_refuel, km) else ctx.getString(R.string.volt_fuel_refuel_now)
        }

        RefuelNeed.NOT_NEEDED -> fuel.rangeKm?.let { ctx.getString(R.string.volt_fuel_range, roundedDown(it)) }

        RefuelNeed.UNKNOWN -> null
    }

    /** What to ask the driver first, null when nothing is missing. */
    @JvmStatic
    fun missing(ctx: Context, outlook: TripEnergyOutlook): String? = when {
        MissingFigure.CONSUMPTION in outlook.missing -> ctx.getString(R.string.volt_fuel_missing_consumption)
        MissingFigure.FUEL_LEVEL in outlook.missing -> ctx.getString(R.string.volt_fuel_missing_level)
        else -> null
    }

    /** An estimate is not good to the kilometre: 10 km steps, on the prudent side. */
    private fun roundedDown(km: Double): Int = (km / STEP_KM).toInt() * STEP_KM.roundToInt()

    private fun number(ctx: Context, value: Double): String =
        NumberFormat.getNumberInstance(ctx.resources.configuration.locales[0])
            .apply { maximumFractionDigits = 1 }.format(value)

    private const val STEP_KM = 10.0
}
