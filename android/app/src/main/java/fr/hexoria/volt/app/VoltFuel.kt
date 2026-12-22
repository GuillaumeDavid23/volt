package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.FuelModel
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.energy.TripEnergyPlanner
import fr.hexoria.volt.ev.garage.DrivenStretches
import fr.hexoria.volt.ev.garage.FuelTank
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced

/**
 * Fuel side of the active vehicle for every screen (phone, Android Auto): the tank it was last given, followed while
 * driving, and [outlook] of the route. Nothing for an electric car, whose figures stay in [VoltVehicle]. Main thread.
 */
object VoltFuel {
    private const val KEY_TANK = "volt_fuel_tank_"

    /** Vehicle the model below belongs to, compared by value: any change of its figures builds it again. */
    private var modelOf: GarageVehicle? = null
    private var model: FuelModel? = null

    /** Kilometres of this trip: the engine is cold on the first ones. */
    private var tripKm = 0.0
    private var appContext: Context? = null
    private val stretches = DrivenStretches(::drove)

    /** What the fuel is worth on [segments] (the route on screen or still ahead by default); null without an engine. */
    @JvmStatic
    @JvmOverloads
    fun outlook(
        context: Context,
        segments: List<RouteSegment>? = VoltSetup.reportSegments()?.first,
    ): TripEnergyOutlook? {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel } ?: return null
        val route = segments?.takeIf { it.isNotEmpty() } ?: return null
        return TripEnergyPlanner(vehicle, VoltVehicle.environment).outlook(route, level(context))
    }

    /** Fuel left in the active vehicle, with its provenance; null when nobody ever gave it. */
    @JvmStatic
    fun level(context: Context): Sourced<Double>? =
        VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel }?.let { tank(context, it.id).level() }

    fun tank(context: Context, vehicleId: String): FuelTank =
        FuelTank.decode(prefs(context).getString(KEY_TANK + vehicleId, null))

    /** The driver says what is left in [vehicleId], litres. */
    fun typed(context: Context, vehicleId: String, liters: Double) {
        val tank = tank(context, vehicleId).confirmed(liters, Provenance.MANUAL, System.currentTimeMillis())
        save(context, vehicleId, tank)
    }

    /** A stop at the pump. Two full tanks with the odometer of both teach this vehicle's real consumption. */
    fun filled(context: Context, vehicle: GarageVehicle, liters: Double, toFull: Boolean, odometerKm: Double?) {
        val (tank, sample) = tank(context, vehicle.id)
            .filled(liters, toFull, vehicle.fuel?.tankLiters?.value, odometerKm, System.currentTimeMillis())
        save(context, vehicle.id, tank)
        if (sample == null) return
        VoltGarage.update(context) { garage ->
            val current = garage.vehicle(vehicle.id) ?: return@update garage
            garage.put(current.copy(learnedFuel = current.learnedFuel.plus(sample)))
        }
    }

    /** « Oui, plein fait »: full when the tank's size is known, else the level is unknown again rather than guessed. */
    fun filledUp(context: Context) {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel } ?: return
        val size = vehicle.fuel?.tankLiters?.value
        // Without the litres and the odometer nothing is learned from this one: only the level is reset.
        if (size == null) save(context, vehicle.id, FuelTank()) else filled(context, vehicle, size, true, null)
    }

    internal fun onFix(context: Context, speedMps: Double, timeMs: Long) {
        appContext = context.applicationContext
        stretches.onFix(speedMps, timeMs)
    }

    /** Guidance started or stopped, or another vehicle is active: the stretch under way goes to the right trip. */
    internal fun onTripChanged() {
        stretches.flush()
        tripKm = 0.0
    }

    private fun drove(km: Double, speedKmh: Double) {
        val context = appContext ?: return
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel } ?: return
        val engine = modelFor(vehicle) ?: return
        val environment = VoltVehicle.environment.copy(
            departureMs = System.currentTimeMillis(),
            cabinCold = tripKm < FuelModel.WARM_UP_KM,
        )
        tripKm += km
        val road = listOf(RouteSegment(km, speedKmh))
        val liters = engine.liters(road, environment)
        val learned = vehicle.learnedFuel.effectiveFactor
        save(context, vehicle.id, tank(context, vehicle.id).drove(km, liters, liters / learned))
    }

    private fun modelFor(vehicle: GarageVehicle): FuelModel? {
        if (vehicle != modelOf) {
            modelOf = vehicle
            model = FuelModel.forVehicle(vehicle)
        }
        return model
    }

    private fun save(context: Context, vehicleId: String, tank: FuelTank) =
        prefs(context).edit { putString(KEY_TANK + vehicleId, tank.encode()) }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
