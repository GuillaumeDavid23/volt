package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageMigration
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.routing.VehicleSize
import java.io.File

/**
 * The driver's garage on this phone (`volt_garage.json` in the app files, a neutral format a future iOS app reads
 * too). Created on first use from what the driver had already set up, so an update loses nothing. Main thread only.
 */
object VoltGarage {
    private const val KEY_SIZE_ADOPTED = "volt_garage_size_adopted"

    private var cached: Garage? = null

    private fun file(context: Context) = File(context.applicationContext.filesDir, GarageFile.FILE_NAME)

    @JvmStatic
    fun get(context: Context): Garage = cached ?: load(context).also { cached = it }

    @JvmStatic
    fun selected(context: Context): GarageVehicle? = get(context).selected

    private fun load(context: Context): Garage {
        val f = file(context)
        if (f.isFile) return GarageFile.read(f)
        // The vehicle size lives in the core's directory, not reachable before the maps: adopted in [onCoreReady].
        val first = GarageMigration.firstGarage(
            VoltSetup.selectedProfile(context)?.energyProfile,
            VoltSetup.hasTypedLevel(context),
            VehicleSize(),
        )
        GarageFile.write(f, first)
        return first
    }

    /**
     * Applies [change] and saves. When the active vehicle changes, the battery level typed for the previous one is
     * dropped and the data sources restart with the new vehicle.
     */
    @JvmStatic
    fun update(context: Context, change: (Garage) -> Garage) {
        val before = get(context)
        val after = change(before)
        if (after == before) return
        GarageFile.write(file(context), after)
        cached = after
        val vehicleChanged = before.selectedId != after.selectedId
        val energyChanged = before.selected?.toEnergyProfile() != after.selected?.toEnergyProfile() ||
            before.selected?.powertrain != after.selected?.powertrain
        when {
            vehicleChanged -> VoltSetup.onVehicleChanged(context, clearBattery = true)
            energyChanged -> VoltSetup.onVehicleChanged(context, clearBattery = false)
        }
    }

    /**
     * Once the core is ready: the size typed before the garage existed joins the active vehicle (or brings back the
     * historical default vehicle it was typed for). Done once.
     */
    @JvmStatic
    fun onCoreReady(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (prefs.getBoolean(KEY_SIZE_ADOPTED, false)) return
        val size = VoltVehicleSize.loadLegacy()
        if (size.isSet) {
            val garage = get(context)
            val selected = garage.selected
            when {
                selected == null -> update(context) { GarageMigration.firstGarage(null, true, size) }
                !selected.size.isSet -> update(context) { it.put(selected.copy(size = size)) }
            }
        }
        prefs.edit { putBoolean(KEY_SIZE_ADOPTED, true) }
    }

    /** An id not used in [garage], readable when possible ([base], then base-2, base-3…). */
    @JvmStatic
    fun newId(garage: Garage, base: String): String {
        if (garage.vehicle(base) == null) return base
        return generateSequence(2) { it + 1 }.map { "$base-$it" }.first { garage.vehicle(it) == null }
    }

    /** Tests only: forget the cached garage. */
    @JvmStatic
    fun resetForTests() {
        cached = null
    }
}
