package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import app.organicmaps.car.screens.VoltCarAvoids

/** The phone's own choices to avoid, for the car's route options. */
class VoltCarAvoidsSource(private val context: Context) : VoltCarAvoids.Source {
    override fun items(): List<VoltCarAvoids.Item> {
        val on = VoltRouteAvoids.current()
        return VoltRouteAvoids.Avoid.entries.map { VoltCarAvoids.Item(it.name, context.getString(title(it)), it in on) }
    }

    override fun set(id: String, on: Boolean) = VoltRouteAvoids.set(VoltRouteAvoids.Avoid.valueOf(id), on)

    private fun title(avoid: VoltRouteAvoids.Avoid): Int = when (avoid) {
        VoltRouteAvoids.Avoid.MINOR_ROADS -> R.string.volt_avoid_minor_roads
        VoltRouteAvoids.Avoid.PARIS -> R.string.volt_avoid_paris
        VoltRouteAvoids.Avoid.BIG_CITIES -> R.string.volt_avoid_cities
    }
}
