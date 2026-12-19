package fr.hexoria.volt.app

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.EnergyColoring
import fr.hexoria.volt.ev.trip.PrepState

/**
 * Experimental energy coloring of the active route line (setting [KEY], off by default). Takes the trip
 * preparation's own check of the route shown ([VoltTripPrep.lastCheck]) and lets [EnergyColoring] turn it into
 * bands; the map engine draws them only while the route carries no traffic data (traffic has priority). Off, or
 * without an honest prediction (no physics model, simulated full battery, another route), the line stays as it is.
 */
internal object VoltEnergyColoring {
    const val KEY = "volt_energy_coloring"

    /** Bands were sent to the engine: an empty call is needed to restore the normal line. */
    private var sent = false
    private var prefs: SharedPreferences? = null

    private val onPref = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY) update() }

    /** Once, from [VoltTripPrep.init]. */
    fun watch(context: Context) {
        if (prefs != null) return
        prefs = PreferenceManager.getDefaultSharedPreferences(context).also {
            it.registerOnSharedPreferenceChangeListener(onPref)
        }
        VoltTripPrep.addListener { update() }
    }

    private fun isEnabled(): Boolean = prefs?.getBoolean(KEY, false) == true

    private fun update() {
        val flat = if (isEnabled()) bands() else null
        if (flat == null && !sent) return // Off and never drawn: the engine is never called.
        Framework.nativeSetRouteEnergyBands(flat)
        sent = flat != null
    }

    private fun bands(): DoubleArray? {
        if (VoltTripPrep.prep.state !is PrepState.Ready || VoltTripPrep.isAssumingFull()) return null
        val check = VoltTripPrep.lastCheck ?: return null
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } ?: return null
        val bands = EnergyColoring.bands(
            corridor.segments,
            check,
            VoltTripPrep.profileOfPlan(),
            VoltVehicle.estimator,
            VoltTripPrep.prep.configured,
        ) ?: return null
        return EnergyColoring.toFlatMeters(bands)
    }
}
