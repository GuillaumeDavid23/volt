package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageMigration
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.obd.ObdCompatibility
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.routing.VehicleSize
import java.io.File
import java.util.UUID

/**
 * The driver's garage on this phone (`volt_garage.json` in the app files, a neutral format a future iOS app reads
 * too). Created on first use from what the driver had already set up, so an update loses nothing. Main thread only.
 */
object VoltGarage {
    private const val KEY_SIZE_ADOPTED = "volt_garage_size_adopted"

    private var cached: Garage? = null
    private var coreReady = false

    private fun file(context: Context) = File(context.applicationContext.filesDir, GarageFile.FILE_NAME)

    @JvmStatic
    fun get(context: Context): Garage = cached ?: load(context).also { cached = it }

    @JvmStatic
    fun selected(context: Context): GarageVehicle? = get(context).selected

    /**
     * What the telemetry calls the car: its catalogue entry or powertrain, never the name the driver gave it. Without a
     * battery the energy engine keeps the profile of an electric car, which must not be taken for this one.
     */
    fun telemetryProfile(context: Context, electricProfile: String): String {
        val car = selected(context)?.takeIf { it.powertrain.burnsFuel } ?: return electricProfile
        return car.catalogId ?: car.powertrain.name
    }

    private fun load(context: Context): Garage {
        val f = file(context)
        if (f.isFile) {
            // Garages from before per-vehicle OBD2 profiles: the lab profile joins its car if unambiguous.
            val read = GarageFile.read(f)
            val migrated = ObdCompatibility.migrate(read, VoltSetup.selectedProfile(context)?.id)
            if (migrated != read) GarageFile.write(f, migrated)
            return migrated
        }
        // The vehicle size lives in the core's directory, not reachable before the maps: adopted in [onCoreReady].
        var first = GarageMigration.firstGarage(
            VoltSetup.selectedProfile(context)?.energyProfile,
            VoltSetup.hasTypedLevel(context),
            VehicleSize(),
        )
        // The factor learned on OBD2 trips before the garage belongs to the vehicle driven then.
        val legacy = PreferenceManager.getDefaultSharedPreferences(context)
            .getFloat(VoltRouteCharging.KEY_CORRECTION, 1f).toDouble()
        val selected = first.selected
        if (legacy != 1.0 &&
            selected != null
        ) {
            first = first.put(selected.copy(learned = GarageMigration.legacyLearning(legacy)))
        }
        first = ObdCompatibility.migrate(first, VoltSetup.selectedProfile(context)?.id)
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
        if (before.selectedId != after.selectedId) {
            VoltFuel.onTripChanged()
            closeCharge(context, after.selectedId)
        }
        GarageFile.write(file(context), after)
        cached = after
        val vehicleChanged = before.selectedId != after.selectedId
        val energyChanged = before.selected?.batteryProfile() != after.selected?.batteryProfile() ||
            before.selected?.powertrain != after.selected?.powertrain ||
            before.selected?.heater != after.selected?.heater ||
            before.selected?.battery?.applicableHealthPercent != after.selected?.battery?.applicableHealthPercent
        when {
            vehicleChanged -> VoltSetup.onVehicleChanged(context, clearBattery = true, before.selectedId)
            energyChanged -> VoltSetup.onVehicleChanged(context, clearBattery = false)
        }
        if (coreReady) applyEnergyToMap(after.selected)
        // Slow chargers hidden or not, by vehicle.
        VoltMapChargers.refresh()
        // A route being planned follows the new vehicle, also when it was chosen or added in the garage screen: built
        // again when the map is back, else its charging stops would never be planned.
        if (vehicleChanged && RoutingController.get().isPlanning) RoutingController.get().onRoutingOptionsChanged()
        // Vehicle or charging choices: the interrupted trip is saved with them at once.
        VoltTripResume.onTripChanged()
    }

    /**
     * The charge under way is the vehicle's that was plugged in: it is closed with that vehicle's figures and level
     * before another one is selected. The driver was asked first ([VoltVehicleSwitch]).
     */
    private fun closeCharge(context: Context, nextId: String?) {
        if (VoltChargeStore.active(context) == null) return
        // Plugged in before any vehicle was described: the one added now is that car.
        val charging = VoltChargeStore.vehicleId(context) ?: return
        if (charging != nextId) VoltLevelQuestions.closeForAnotherVehicle(context)
    }

    /**
     * Once the core is ready: the size typed before the garage existed joins the active vehicle (or brings back the
     * historical default vehicle it was typed for). Done once.
     */
    @JvmStatic
    fun onCoreReady(context: Context) {
        coreReady = true
        applyEnergyToMap(selected(context))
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

    /**
     * New knowledge about [vehicleId]'s consumption: saved, and applied at once when it is the active vehicle. The
     * data sources keep running (no reconnection of the adapter while driving).
     */
    @JvmStatic
    fun recordLearning(context: Context, vehicleId: String, learned: LearnedConsumption) {
        val vehicle = get(context).vehicle(vehicleId) ?: return
        val after = record(context, vehicle.copy(learned = learned))
        if (after.selectedId == vehicleId) VoltVehicle.restoreLearning(learned)
    }

    /** Saves [vehicle] with something learned on it, without restarting the data sources. */
    internal fun record(context: Context, vehicle: GarageVehicle): Garage {
        val after = get(context).put(vehicle)
        GarageFile.write(file(context), after)
        cached = after
        return after
    }

    /**
     * The id of a vehicle being added: random, never made from its plate, its VIN or its model (docs/volt/IDENTITY.md).
     * Vehicles added before Alpha 6 keep their readable id, unique in this garage only.
     */
    @JvmStatic
    fun newId(): String = UUID.randomUUID().toString()

    /** While navigating, the map hides the chargers or the fuel stations that the vehicle cannot use. */
    private fun applyEnergyToMap(vehicle: GarageVehicle?) {
        Framework.nativeSetVehicleEnergy(
            when (vehicle?.powertrain) {
                null -> Framework.VEHICLE_ENERGY_UNKNOWN
                Powertrain.ELECTRIC -> Framework.VEHICLE_ENERGY_ELECTRIC
                Powertrain.PLUG_IN_HYBRID -> Framework.VEHICLE_ENERGY_HYBRID
                Powertrain.PETROL, Powertrain.DIESEL, Powertrain.HYBRID -> Framework.VEHICLE_ENERGY_THERMAL
            },
        )
    }

    /** Tests only: forget the cached garage. */
    @JvmStatic
    fun resetForTests() {
        cached = null
    }
}
