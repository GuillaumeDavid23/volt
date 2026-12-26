package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.ArrivalEstimate
import fr.hexoria.volt.ev.VehicleTelemetry
import fr.hexoria.volt.ev.energy.HeaterKind
import fr.hexoria.volt.ev.energy.MissingFigure
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.energy.WeatherSource
import fr.hexoria.volt.ev.garage.CatalogChoice
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.HybridKind
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.garage.TypedLimits
import fr.hexoria.volt.ev.ui.HomeVehicleSummary
import fr.hexoria.volt.ev.ui.LevelState
import kotlin.math.roundToInt

// What the screens of the iPhone read: figures and states only, the app words them.

/** A figure and where it comes from. */
class PhoneFigure(val value: Double, val origin: Provenance)

private fun Sourced<Double>?.figure(): PhoneFigure? = this?.let { PhoneFigure(it.value, it.provenance) }

private const val WH_KM_PER_KWH_100KM = 10.0

class PhoneVehicle internal constructor(vehicle: GarageVehicle, val active: Boolean, level: Sourced<Double>?) {
    val id: String = vehicle.id
    val name: String = vehicle.nameOnScreen
    val powertrain: Powertrain = vehicle.powertrain
    val fuelLeftLiters: PhoneFigure? = level.figure()
    val fuel: FuelType? = vehicle.fuel?.fuel
    val hybrid: HybridKind = vehicle.hybridKind()
    val heater: HeaterKind? = vehicle.heater
    val learnedTrips: Int = vehicle.learned.trips
    val learnedKm: Int = vehicle.learned.km.roundToInt()
    val learnedPercent: Int = ((vehicle.learned.factor - 1) * 100).roundToInt()
    val learningConfidence = vehicle.learned.confidence

    private val battery = vehicle.battery
    private val tank = vehicle.fuel

    /** Null when unknown, or when this car has none. */
    fun figure(field: PhoneField): PhoneFigure? = when (field) {
        PhoneField.USABLE_KWH -> battery?.usableKwh.figure()

        PhoneField.KWH_PER_100KM ->
            battery?.consumptionWhKm?.let { PhoneFigure(it.value / WH_KM_PER_KWH_100KM, it.provenance) }

        PhoneField.DC_KW -> battery?.maxDcKw.figure()

        PhoneField.AC_KW -> battery?.maxAcKw.figure()

        PhoneField.HEALTH_PERCENT -> battery?.healthPercent.figure()

        PhoneField.LITERS_PER_100KM -> tank?.consumptionL100km.figure()

        PhoneField.TANK_LITERS -> tank?.tankLiters.figure()
    }
}

/** A car of the catalogue. */
class PhoneChoice internal constructor(internal val choice: CatalogChoice) {
    private val entry = (choice as? CatalogChoice.Open)?.entry
    private val profile = (choice as? CatalogChoice.Curated)?.profile
    val title: String = choice.title
    val variant: String? = entry?.variant
    val powertrain: Powertrain = entry?.powertrain ?: Powertrain.ELECTRIC
    val usableKwh: Double? = entry?.usableKwh ?: profile?.usableCapacityKwh
    val maxDcKw: Double? = entry?.maxDcKw
    val litersPer100km: Double? = entry?.liters100km

    /** One of VoltNav's own profiles, with its charging curve. */
    val detailed: Boolean = profile != null
}

/** Figures typed in the garage, without the fields left empty. */
class PhoneFigures {
    private val typed = mutableMapOf<PhoneField, Double>()

    fun set(field: PhoneField, value: Double) {
        typed[field] = value
    }

    internal operator fun get(field: PhoneField): Double? = typed[field]

    internal val whKm: Double? get() = this[PhoneField.KWH_PER_100KM]?.let { it * WH_KM_PER_KWH_100KM }

    /** The fields that cannot be right for any car: the form stays open on them. */
    fun mistyped(): List<PhoneField> = typed.filter { (field, value) -> value !in field.least..field.most }.keys.toList()
}

/** Consumption of a battery in kWh/100 km, as asked. */
enum class PhoneField(limits: ClosedFloatingPointRange<Double>) {
    USABLE_KWH(TypedLimits.USABLE_KWH),
    KWH_PER_100KM(TypedLimits.KWH_PER_100KM),
    DC_KW(TypedLimits.DC_KW),
    AC_KW(TypedLimits.AC_KW),
    HEALTH_PERCENT(TypedLimits.HEALTH_PERCENT),
    LITERS_PER_100KM(TypedLimits.LITERS_PER_100KM),
    TANK_LITERS(TypedLimits.TANK_LITERS),
    ;

    val least: Double = limits.start
    val most: Double = limits.endInclusive
}

/** The energy the active vehicle has left. [percent] is null for a car without a battery or an unknown level. */
class PhoneLevel internal constructor(
    val percent: Int?,
    val state: LevelState,
    /** When the level was typed or read, ms since 1970: an estimate has the time of the level it started from. */
    val sourceTimeMs: Long,
    /** Points the estimate may be wrong by, null for a level that is not estimated. */
    val uncertaintyPoints: Int?,
    val rangeKm: Int?,
    val fuelLiters: PhoneFigure?,
    val fuelRangeKm: Int?,
    val fuelPercent: Int?,
) {
    internal constructor(telemetry: VehicleTelemetry, summary: HomeVehicleSummary, fuel: PhoneFuel?) : this(
        summary.percent,
        summary.state,
        telemetry.battery?.sourceTimeMs ?: 0L,
        telemetry.uncertaintyPoints?.takeIf { summary.state == LevelState.ESTIMATED }?.roundToInt()?.coerceIn(1, 100),
        summary.rangeKm,
        fuel?.liters,
        fuel?.rangeKm,
        fuel?.percent,
    )
}

internal class PhoneFuel(val liters: PhoneFigure?, val rangeKm: Int?, val percent: Int?)

enum class PhoneArrivalKind {
    /** Charges are planned before: no figure, it depends on them. */
    CHARGES_PLANNED,
    OK,

    /** Under the reserve on arrival. */
    LOW,

    /** The battery runs out before: no figure, a charge is needed. */
    INSUFFICIENT,
}

class PhoneArrival internal constructor(val kind: PhoneArrivalKind, val percent: Int) {
    internal companion object {
        fun of(estimate: ArrivalEstimate?): PhoneArrival? = when (estimate) {
            is ArrivalEstimate.Ok -> PhoneArrival(PhoneArrivalKind.OK, estimate.socPercent.roundToInt())
            is ArrivalEstimate.Low -> PhoneArrival(PhoneArrivalKind.LOW, estimate.socPercent.roundToInt())
            is ArrivalEstimate.Insufficient -> PhoneArrival(PhoneArrivalKind.INSUFFICIENT, 0)
            is ArrivalEstimate.ChargingPlanned -> PhoneArrival(PhoneArrivalKind.CHARGES_PLANNED, 0)
            null -> null
        }
    }
}

/** The energy of the route being prepared. */
class PhoneTrip internal constructor(
    /** Level at the start; null when it must be asked first. */
    val departurePercent: Int?,
    val arrival: PhoneArrival?,
    /** Electricity the route takes; null for a car without a battery. */
    val kwh: Double?,
    /** Where the weather counted comes from; null without an estimate. */
    val weather: WeatherSource?,
    outlook: TripEnergyOutlook?,
) {
    val liters: Double? = outlook?.fuel?.liters?.takeIf { it > 0 }
    val litersPer100km: Double? = outlook?.fuel?.averageL100km
    val fuelRangeKm: Int? = outlook?.fuel?.rangeKm?.let { it.toInt() / RANGE_STEP_KM * RANGE_STEP_KM }
    val refuel: RefuelNeed = outlook?.fuel?.refuel ?: RefuelNeed.UNKNOWN
    val refuelWithinKm: Int = (outlook?.fuel?.refuelWithinKm ?: 0.0).toInt() / RANGE_STEP_KM * RANGE_STEP_KM
    val reserveKm: Int = TripEnergyOutlook.RESERVE_KM.toInt()
    val asksConsumption: Boolean = MissingFigure.CONSUMPTION in outlook?.missing.orEmpty()
    val asksFuelLevel: Boolean = MissingFigure.FUEL_LEVEL in outlook?.missing.orEmpty()
}

internal const val RANGE_STEP_KM = 10
