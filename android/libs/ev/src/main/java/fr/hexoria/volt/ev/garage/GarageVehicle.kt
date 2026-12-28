package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.ChargingCurve
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.energy.FuelModel
import fr.hexoria.volt.ev.energy.GaugeBehaviour
import fr.hexoria.volt.ev.energy.HeaterKind
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.range.LearnedFuel
import fr.hexoria.volt.ev.routing.VehicleSize

enum class VehicleKind { CAR, VAN, CAMPER }

enum class Powertrain(val hasBattery: Boolean, val burnsFuel: Boolean) {
    ELECTRIC(true, false),
    PETROL(false, true),
    DIESEL(false, true),

    /** Self-charging hybrid: drives on fuel, its small battery is part of the fuel consumption. */
    HYBRID(false, true),
    PLUG_IN_HYBRID(true, true),
}

/** [MILD] only assists its engine, [FULL] can drive with it stopped: they burn very differently in town. */
enum class HybridKind { MILD, FULL, UNKNOWN }

/** Fuels as named by the French price feed (data.gouv.fr « Prix des carburants », Licence Ouverte 2.0). */
enum class FuelType(val feedName: String) {
    SP95("SP95"),
    SP95_E10("E10"),
    SP98("SP98"),
    DIESEL("Gazole"),
    E85("E85"),
    LPG("GPLc"),
}

/**
 * French motorway toll classes (1 = light vehicle under 2 m, 2 = intermediate 2 to 3 m and at most 3.5 t, 3 and 4 =
 * heavy goods vehicles, 5 = motorcycles). Operators publish one price per class.
 */
enum class TollClass { CLASS_1, CLASS_2, CLASS_3, CLASS_4, CLASS_5 }

/** Battery side of an electric or plug-in hybrid vehicle. Null fields are unknown, never guessed. */
data class BatterySpec(
    val usableKwh: Sourced<Double>?,
    val maxAcKw: Sourced<Double>? = null,
    val maxDcKw: Sourced<Double>? = null,
    /** Measured or published DC curve; null when unknown (planning then uses [cautiousCurve]). */
    val dcCurve: Sourced<ChargingCurve>? = null,
    val connectors: Set<Connector> = emptySet(),
    val manufacturerRangeKm: Sourced<Double>? = null,
    /** Consumption in Wh/km at [referenceSpeedKmh]: catalogue, driver or learned value. */
    val consumptionWhKm: Sourced<Double>? = null,
    val referenceSpeedKmh: Double = DEFAULT_REFERENCE_SPEED_KMH,
    /** Battery health the driver knows (dealer's certificate), %. */
    val healthPercent: Sourced<Double>? = null,
) {
    /** The driver gave today's real capacity: it already holds the ageing, no state of health applies on top. */
    val capacityIsCurrent: Boolean get() = usableKwh?.provenance == Provenance.MANUAL

    /** The health to apply to [usableKwh], never on top of a capacity that already includes it. */
    val applicableHealthPercent: Double? get() = healthPercent?.value?.takeUnless { capacityIsCurrent }

    /** The mean consumption read on the dashboard, only when the driver gave it. */
    val dashboardWhKm: Double? get() = consumptionWhKm?.takeIf { it.provenance == Provenance.MANUAL }?.value

    /**
     * The curve the planner may use: the known one, or a cautious taper under [maxDcKw] marked as an estimate.
     * Null when even the peak power is unknown.
     */
    fun planningCurve(): Sourced<ChargingCurve>? = dcCurve ?: maxDcKw?.let {
        Sourced.estimated(cautiousCurve(it.value), "cautious default from the peak DC power")
    }

    companion object {
        const val DEFAULT_REFERENCE_SPEED_KMH = 90.0

        /**
         * Charging curve for a car whose real curve is unknown: 80 % of the peak up to 50 % SoC, then a steady
         * taper. Slower than nearly every published curve, so stops are planned long rather than short.
         */
        @JvmStatic
        fun cautiousCurve(peakKw: Double): ChargingCurve = ChargingCurve(
            listOf(
                0.0 to peakKw * 0.8,
                50.0 to peakKw * 0.8,
                80.0 to peakKw * 0.45,
                90.0 to peakKw * 0.2,
                100.0 to peakKw * 0.05,
            ),
        )
    }
}

/** Fuel side of a combustion, hybrid or plug-in hybrid vehicle. */
data class FuelSpec(
    val fuel: FuelType,
    val tankLiters: Sourced<Double>? = null,
    /** Litres per 100 km in mixed driving: catalogue, driver or learned value. */
    val consumptionL100km: Sourced<Double>? = null,
    /** [Powertrain.HYBRID] only: which kind, as the driver said; null: guessed from the name ([GarageVehicle]). */
    val hybrid: HybridKind? = null,
)

/**
 * One vehicle of the garage. Only the fields the powertrain needs are set: an electric car has no [fuel], a petrol
 * car no [battery]. Everything else is optional, and the app works with nothing but a name and a powertrain.
 *
 * @param catalogId id of the catalogue entry the figures were prefilled from (for example a [VehicleProfile] id), or
 * null for a vehicle configured by hand.
 * @param obdAdapter Bluetooth address of the OBD2 adapter paired with this vehicle, used to *suggest* it, never to
 * switch silently.
 */
data class GarageVehicle(
    val id: String,
    val name: String,
    val powertrain: Powertrain,
    val kind: VehicleKind = VehicleKind.CAR,
    val make: String? = null,
    val model: String? = null,
    val year: Int? = null,
    val variant: String? = null,
    val catalogId: String? = null,
    val battery: BatterySpec? = null,
    val fuel: FuelSpec? = null,
    val massKg: Sourced<Double>? = null,
    val size: VehicleSize = VehicleSize(),
    val tollClass: Sourced<TollClass>? = null,
    val tariffs: EnergyTariffs = EnergyTariffs(),
    val obdAdapter: String? = null,
    /**
     * OBD2 profile ([fr.hexoria.volt.ev.obd.ObdProfiles]) the driver associated with this vehicle, kept apart from
     * [catalogId]: the catalogue says what the car is, this says how its BMS is read. Null: the adapter is not read
     * for this vehicle, whatever its make.
     */
    val obdProfileId: String? = null,
    /** Consumption learned on this vehicle's trips (Smart Range); applied on top of [BatterySpec.consumptionWhKm]. */
    val learned: LearnedConsumption = LearnedConsumption(),
    /** How the charge planner picks chargers for this vehicle; the default needs no configuration. */
    val chargeChoice: ChargeChoicePrefs = ChargeChoicePrefs(),
    /**
     * Cabin heating as the driver gave it in the Garage (heat pump or not); null: not asked, the catalogue's value
     * ([fr.hexoria.volt.ev.energy.EnergyParamsCatalog]) stays, UNKNOWN for a model sold with and without one.
     */
    val heater: HeaterKind? = null,
    /** Fuel consumption learned on this vehicle, on top of [FuelSpec.consumptionL100km]. */
    val learnedFuel: LearnedFuel = LearnedFuel(),
    /** How this vehicle's displayed battery level behaves, seen on its own trips only. */
    val gauge: GaugeBehaviour = GaugeBehaviour(),
) {
    init {
        require(id.isNotBlank()) { "Vehicle id is blank" }
        require((battery != null) == powertrain.hasBattery) { "Battery spec does not match $powertrain" }
        require((fuel != null) == powertrain.burnsFuel) { "Fuel spec does not match $powertrain" }
    }

    /** [name] for a line on screen: a capacity never breaks between its number and its unit (« 48 kWh »). */
    val nameOnScreen: String get() = name.replace(CAPACITY, "$1\u00A0kWh")

    /**
     * The driver corrects figures in « Mes véhicules ». A given value that differs from the current one becomes
     * [Provenance.MANUAL]; null or unchanged values keep their value and provenance. Values that do not apply to the
     * powertrain are ignored. A corrected peak power drops a cautious curve but keeps a published one.
     */
    @Suppress("LongParameterList") // One optional correction per field, all named at the call site.
    fun corrected(
        usableKwh: Double? = null,
        consumptionWhKm: Double? = null,
        maxDcKw: Double? = null,
        maxAcKw: Double? = null,
        liters100km: Double? = null,
        tankLiters: Double? = null,
        healthPercent: Double? = null,
    ): GarageVehicle {
        fun fix(current: Sourced<Double>?, typed: Double?): Sourced<Double>? =
            if (typed == null || typed <= 0 || typed == current?.value) current else Sourced.manual(typed)
        val b = battery?.let { spec ->
            val dc = fix(spec.maxDcKw, maxDcKw)
            val keepCurve = dc == spec.maxDcKw || spec.dcCurve?.provenance != Provenance.ESTIMATED
            spec.copy(
                usableKwh = fix(spec.usableKwh, usableKwh),
                consumptionWhKm = fix(spec.consumptionWhKm, consumptionWhKm),
                maxDcKw = dc,
                maxAcKw = fix(spec.maxAcKw, maxAcKw),
                dcCurve = spec.dcCurve?.takeIf { keepCurve },
                healthPercent = fix(spec.healthPercent, healthPercent?.takeIf { it in PLAUSIBLE_HEALTH }),
            )
        }
        val f = fuel?.let {
            it.copy(
                consumptionL100km = fix(it.consumptionL100km, liters100km),
                tankLiters = fix(it.tankLiters, tankLiters),
            )
        }
        return copy(battery = b, fuel = f)
    }

    /**
     * The fuel the driver puts in. A litre of E85 or LPG holds less energy: a catalogue consumption follows, the
     * driver's own figure stays as given, and what was learned with the other fuel is dropped.
     */
    fun runningOn(type: FuelType): GarageVehicle {
        val spec = fuel?.takeIf { it.fuel != type } ?: return this
        val ratio = FuelModel.mjPerLiter(spec.fuel) / FuelModel.mjPerLiter(type)
        if (ratio == 1.0) return copy(fuel = spec.copy(fuel = type))
        val own = spec.consumptionL100km?.provenance.let { it == Provenance.MANUAL || it == Provenance.MEASURED }
        val liters = spec.consumptionL100km?.let {
            if (own) it else Sourced.estimated(it.value * ratio, "${it.source ?: "catalogue"}, energy of a litre")
        }
        return copy(fuel = spec.copy(fuel = type, consumptionL100km = liters), learnedFuel = LearnedFuel())
    }

    /**
     * The driver's answer, else what the commercial name says: the official catalogue calls a mild hybrid « hybrid »
     * too. [HybridKind.UNKNOWN] when the name says nothing.
     */
    fun hybridKind(): HybridKind = fuel?.hybrid
        ?: if (MILD_NAMES.containsMatchIn("$name ${variant.orEmpty()}")) HybridKind.MILD else HybridKind.UNKNOWN

    /**
     * Toll class to use: the one set by the driver or a catalogue, else derived from the size, else class 1 for an
     * ordinary car ([tollClassSupposed]), else null (the toll engine then says the price is unknown).
     */
    fun effectiveTollClass(): Sourced<TollClass>? = tollClass ?: derivedTollClass()

    /**
     * Class 1 only because a car is under 2 m high, its real height being unknown: most of the catalogue has none.
     * The screen says so.
     */
    val tollClassSupposed: Boolean
        get() = tollClass == null && size.heightCm == null && effectiveTollClass() != null

    private fun derivedTollClass(): Sourced<TollClass>? {
        // A trailer, a motorcycle or a heavy vehicle depends on rules not modelled here: ask the driver.
        if (size.trailer) return null
        val weight = size.weightKg
        val height = size.heightCm ?: return Sourced.estimated(TollClass.CLASS_1, "car, height unknown").takeIf {
            kind == VehicleKind.CAR && !TALL_NAMES.containsMatchIn(name + " " + model.orEmpty()) &&
                (weight == null || weight <= LIGHT_MAX_WEIGHT_KG)
        }
        return when {
            height < CLASS_1_MAX_HEIGHT_CM && (weight == null || weight <= LIGHT_MAX_WEIGHT_KG) ->
                Sourced.estimated(TollClass.CLASS_1, "height under 2 m")

            height <= CLASS_2_MAX_HEIGHT_CM && weight != null && weight <= LIGHT_MAX_WEIGHT_KG ->
                Sourced.estimated(TollClass.CLASS_2, "height 2 to 3 m, at most 3.5 t")

            else -> null
        }
    }

    /**
     * Energy profile for the existing electric engines (consumption estimator, charge planner), or null when a
     * figure they cannot do without is unknown: usable capacity, consumption, a charging curve. The mass falls back
     * to [DEFAULT_MASS_KG], used only for the elevation term. Null too for a plug-in hybrid: these engines plan fast
     * charging stops along the road, which it neither needs nor accepts ([batteryProfile] has its battery).
     */
    fun toEnergyProfile(): VehicleProfile? = if (powertrain.burnsFuel) null else batteryProfile()

    /**
     * What follows the battery level: [toEnergyProfile] of an electric car, and the battery side of a plug-in hybrid as
     * soon as its capacity is known. A hybrid's level never plans a charge, so its missing peak power and consumption
     * take the cautious defaults of the garage.
     */
    fun batteryProfile(): VehicleProfile? {
        val spec = battery ?: return null
        val plugIn = powertrain.burnsFuel
        val capacity = spec.usableKwh?.takeIf { it.provenance.usableInCalculations } ?: return null
        val consumption = spec.consumptionWhKm?.takeIf { it.provenance.usableInCalculations }
            ?: Sourced.estimated(GarageEntries.DEFAULT_CONSUMPTION_WH_KM, GarageEntries.DEFAULT_SOURCE).takeIf {
                plugIn
            }
            ?: return null
        val curve = spec.planningCurve()
            ?: Sourced.estimated(BatterySpec.cautiousCurve(DEFAULT_AC_KW), GarageEntries.DEFAULT_SOURCE).takeIf {
                plugIn
            }
            ?: return null
        return VehicleProfile(
            id = id,
            displayName = name,
            usableCapacityKwh = capacity.value,
            dcCurve = curve.value,
            maxAcKw = spec.maxAcKw?.value ?: DEFAULT_AC_KW,
            connectors = spec.connectors,
            massKg = massKg?.value ?: DEFAULT_MASS_KG,
            referenceConsumptionWhKm = consumption.value,
            referenceSpeedKmh = spec.referenceSpeedKmh,
            plugInHybrid = plugIn,
        )
    }

    companion object {
        private val CAPACITY = Regex("(\\d) kWh")
        private val MILD_NAMES = Regex("mild|mhev|48 ?v|etsi", RegexOption.IGNORE_CASE)

        /** Vans the official lists, or the driver, call cars: some are over 2 m, so class 1 would be a guess. */
        private val TALL_NAMES = Regex(
            "\\b(boxer|caravelle|classe v|v-class|crafter|custom|daily|ducato|eqv|expert|ev80|h-?1|hiace|interstar|" +
                "jumper|jumpy|kombi|master|movano|multivan|nv300|nv400|primastar|scudo|spacetourer|sprinter|talento|" +
                "tge|tpmr|trafic|transit|transporter|traveller|ulysse|viano|vito|vivaro|california beach|" +
                "volkswagen california|proace(?! city)|fourgon|camping[- ]?car|camper|van)\\b",
            RegexOption.IGNORE_CASE,
        )

        /** Outside of it the driver typed something else. */
        val PLAUSIBLE_HEALTH = 50.0..100.0

        const val CLASS_1_MAX_HEIGHT_CM = 200
        const val CLASS_2_MAX_HEIGHT_CM = 300
        const val LIGHT_MAX_WEIGHT_KG = 3500

        /** Only used for the climb term of the energy model when the mass is unknown. */
        const val DEFAULT_MASS_KG = 1700.0

        /** Single-phase 7.4 kW: what nearly every European EV accepts. */
        const val DEFAULT_AC_KW = 7.4

        /**
         * Garage entry prefilled from one of VoltNav's own profiles. Capacity, AC power and mass come from
         * ev-database.org ([Provenance.PROVIDER]); the DC curve and the consumption are partly reconstructed by
         * VoltNav (see VehicleProfile.kt), so they stay [Provenance.ESTIMATED] until trips or OBD2 confirm them.
         */
        @JvmStatic
        fun fromProfile(profile: VehicleProfile, id: String = profile.id): GarageVehicle {
            val source = "VoltNav catalogue ${profile.id} (sources in VehicleProfile.kt)"
            fun <T : Any> provider(value: T) = Sourced(value, Provenance.PROVIDER, source)
            return GarageVehicle(
                id = id,
                name = profile.displayName,
                powertrain = Powertrain.ELECTRIC,
                catalogId = profile.id,
                battery = BatterySpec(
                    usableKwh = provider(profile.usableCapacityKwh),
                    maxAcKw = provider(profile.maxAcKw),
                    maxDcKw = provider(profile.dcCurve.peakKw),
                    dcCurve = Sourced.estimated(profile.dcCurve, source),
                    connectors = profile.connectors,
                    consumptionWhKm = Sourced.estimated(profile.referenceConsumptionWhKm, source),
                    referenceSpeedKmh = profile.referenceSpeedKmh,
                ),
                massKg = provider(profile.massKg),
            )
        }
    }
}
