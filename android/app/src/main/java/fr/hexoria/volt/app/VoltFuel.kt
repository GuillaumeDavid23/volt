package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.energy.EnergyEnvironment
import fr.hexoria.volt.ev.energy.FuelModel
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.energy.TripEnergyPlanner
import fr.hexoria.volt.ev.garage.DrivenStretches
import fr.hexoria.volt.ev.garage.FuelTank
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.range.FuelSample
import fr.hexoria.volt.ev.range.RangeEstimator
import fr.hexoria.volt.ev.smart.FuelStudy

/**
 * Fuel side of the active vehicle for every screen (phone, Android Auto): the tank it was last given, followed while
 * driving, and [outlook] of the route. Nothing for an electric car, whose figures stay in [VoltVehicle]. Main thread.
 */
object VoltFuel {
    private const val KEY_TANK = "volt_fuel_tank_"
    private const val PER_100_KM = 100.0

    /** A finer figure would promise more than a fuel gauge can. */
    private const val RANGE_STEP_KM = 10

    /** Beyond the battery of any plug-in hybrid. */
    private const val MOST_ELECTRIC_KM = 300
    private const val RANGE_SPEED_KMH = RangeEstimator.RANGE_SPEED_KMH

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
        return planner(context, vehicle).outlook(route, level(context), percent(vehicle))
    }

    /** The same car leaving at [departMs], with the forecast of those hours; it may then work on any thread. */
    internal fun study(context: Context, departMs: Long): FuelStudy? {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel } ?: return null
        val then = VoltVehicle.environment.copy(departureMs = departMs)
        return FuelStudy(planner(context, vehicle, then), level(context), percent(vehicle))
    }

    private fun percent(vehicle: GarageVehicle) =
        if (followed(vehicle)) VoltVehicle.freshBattery()?.socPercent else null

    /** Range a plug-in hybrid has on its battery, on a flat road at [RANGE_SPEED_KMH]; null when unknown. */
    @JvmStatic
    fun electricKm(context: Context): Double? {
        val vehicle = VoltGarage.selected(context)?.takeIf(::followed) ?: return null
        val flat = List(MOST_ELECTRIC_KM) { RouteSegment(1.0, RANGE_SPEED_KMH) }
        return planner(context, vehicle).electricKm(flat, VoltVehicle.freshBattery()?.socPercent)
    }

    /** The plug-in hybrid whose battery level is the one VoltNav follows. */
    private fun followed(vehicle: GarageVehicle) =
        VoltVehicle.profile.plugInHybrid && VoltVehicle.profile.id == vehicle.id

    private fun planner(
        context: Context,
        vehicle: GarageVehicle,
        environment: EnergyEnvironment = VoltVehicle.environment,
    ): TripEnergyPlanner {
        val followed = followed(vehicle)
        return TripEnergyPlanner(
            vehicle,
            environment,
            VoltVehicle.estimator.takeIf { followed }?.withEnvironment(environment),
            VoltVehicle.capacity().effectiveKwh.takeIf { followed },
            // The electricity of a plug-in hybrid gets the indicative price an electric car has.
            tariffs(context, vehicle).let { if (followed) TariffDefaults.filled(it) else it },
        )
    }

    /** The driver's prices; without theirs for the fuel, the usual official one around the car, as an estimate. */
    fun tariffs(context: Context, vehicle: GarageVehicle): EnergyTariffs {
        val own = vehicle.tariffs
        val fuel = vehicle.fuel?.fuel ?: return own
        if (own.fuelEurPerLiter != null) return own
        val usual = VoltFuelPrices.usual(context, fuel) ?: return own
        return own.copy(fuelEurPerLiter = Sourced.estimated(usual, "prix-carburants.gouv.fr"))
    }

    /** As [outlook] counts them: a plug-in hybrid drives on its battery while it knows it has some left. */
    private fun onBattery(vehicle: GarageVehicle): Boolean = vehicle.powertrain == Powertrain.PLUG_IN_HYBRID &&
        VoltVehicle.profile.id == vehicle.id &&
        TripEnergyOutlook.onBattery(VoltVehicle.freshBattery()?.socPercent)

    /** Fuel left in the active vehicle, with its provenance; null when nobody ever gave it. */
    @JvmStatic
    fun level(context: Context): Sourced<Double>? =
        VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel }?.let { tank(context, it.id).level() }

    /** How far [level] goes on a flat road at [RANGE_SPEED_KMH], as the range of an electric car is given. */
    @JvmStatic
    fun rangeKm(context: Context): Int? {
        val liters = level(context)?.value ?: return null
        val engine = VoltGarage.selected(context)?.let(::modelFor) ?: return null
        val environment = VoltVehicle.environment.copy(cabinCold = false)
        val per100 = engine.liters(listOf(RouteSegment(PER_100_KM, RANGE_SPEED_KMH)), environment)
        return (liters / per100 * PER_100_KM / RANGE_STEP_KM).toInt() * RANGE_STEP_KM
    }

    fun tank(context: Context, vehicleId: String): FuelTank =
        FuelTank.decode(prefs(context).getString(KEY_TANK + vehicleId, null))

    /** The driver says what is left in [vehicleId], litres. */
    fun typed(context: Context, vehicleId: String, liters: Double) {
        val tank = tank(context, vehicleId).confirmed(liters, Provenance.MANUAL, System.currentTimeMillis())
        save(context, vehicleId, tank)
        VoltFuelObd.interrupt(vehicleId)
    }

    /** The car itself says what is left in [vehicleId], litres. */
    internal fun measured(context: Context, vehicleId: String, liters: Double) {
        val tank = tank(context, vehicleId).confirmed(liters, Provenance.MEASURED, System.currentTimeMillis())
        save(context, vehicleId, tank)
    }

    /** A stop at the pump. Two full tanks with the odometer of both teach this vehicle's real consumption. */
    fun filled(context: Context, vehicle: GarageVehicle, liters: Double, toFull: Boolean, odometerKm: Double?) {
        val (tank, sample) = tank(context, vehicle.id)
            .filled(liters, toFull, vehicle.fuel?.tankLiters?.value, odometerKm, System.currentTimeMillis())
        save(context, vehicle.id, tank)
        VoltFuelObd.interrupt(vehicle.id)
        // The share a plug-in hybrid drove on its battery would pass for a frugal engine.
        sample?.takeIf { vehicle.powertrain != Powertrain.PLUG_IN_HYBRID }?.let { learn(context, vehicle.id, it) }
    }

    private fun learn(context: Context, vehicleId: String, sample: FuelSample) = VoltGarage.update(context) { garage ->
        val current = garage.vehicle(vehicleId) ?: return@update garage
        garage.put(current.copy(learnedFuel = current.learnedFuel.plus(sample)))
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
        if (onBattery(vehicle)) return save(context, vehicle.id, tank(context, vehicle.id).drove(km, 0.0, 0.0))
        val environment = VoltVehicle.environment.copy(
            departureMs = System.currentTimeMillis(),
            cabinCold = tripKm < FuelModel.WARM_UP_KM,
        )
        tripKm += km
        val road = listOf(RouteSegment(km, speedKmh))
        val liters = engine.liters(road, environment)
        val learned = vehicle.learnedFuel.effectiveFactor
        save(context, vehicle.id, tank(context, vehicle.id).drove(km, liters, liters / learned))
        VoltFuelObd.drove(vehicle.id, km, km / speedKmh, liters / learned)?.let { learn(context, vehicle.id, it) }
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
