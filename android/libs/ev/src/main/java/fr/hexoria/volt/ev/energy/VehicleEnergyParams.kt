package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.VehicleProfile

/** How the cabin is heated: a heat pump needs less battery energy for the same heat in mild cold. */
enum class HeaterKind { RESISTIVE, HEAT_PUMP }

/** Where a vehicle's physical parameters come from. Shown in the energy report. */
enum class ParamOrigin {
    /** Published figures for this model (sources listed in [VehicleEnergyParams.sources]). */
    PUBLISHED,

    /** Conservative defaults for a compact EV, derived from the mass: the prediction is wider. */
    CLASS_DEFAULT,
}

/**
 * Physical parameters of one vehicle for [PhysicsEnergyModel]. Efficiencies are battery-to-wheel
 * ([drivetrainEfficiency]) and wheel-to-battery ([regenEfficiency]). The default values are orders of magnitude from
 * the literature, not fitted on a trip (docs/volt/ENERGY_MODEL.md §3).
 *
 * @param massKg EU unladen mass (driver of 75 kg included, as ev-database gives it).
 * @param payloadKg passengers and luggage beyond the driver.
 * @param cdA drag coefficient × frontal area, m².
 * @param crr tyre rolling resistance coefficient at 20 °C, dry road.
 * @param maxRegenKw highest regenerative power the car accepts (warm battery).
 * @param baseAuxKw 12 V network, electronics, pumps and fans, always on while driving.
 * @param heatLossKwPerC heat the cabin loses per °C between inside and outside, ventilation included.
 * @param warmUpKwhPerC heat to bring a cold cabin (and its surfaces) to temperature, per °C of difference.
 */
data class VehicleEnergyParams(
    val massKg: Double,
    val payloadKg: Double = 0.0,
    val cdA: Double,
    val crr: Double = DEFAULT_CRR,
    val drivetrainEfficiency: Double = DEFAULT_DRIVETRAIN_EFFICIENCY,
    val regenEfficiency: Double = DEFAULT_REGEN_EFFICIENCY,
    val maxRegenKw: Double = DEFAULT_MAX_REGEN_KW,
    val baseAuxKw: Double = DEFAULT_BASE_AUX_KW,
    val heater: HeaterKind = HeaterKind.RESISTIVE,
    val heaterMaxKw: Double = DEFAULT_HEATER_MAX_KW,
    val heatLossKwPerC: Double = DEFAULT_HEAT_LOSS_KW_PER_C,
    val warmUpKwhPerC: Double = DEFAULT_WARM_UP_KWH_PER_C,
    val origin: ParamOrigin,
    val sources: List<String>,
) {
    val totalMassKg: Double get() = massKg + payloadKg

    companion object {
        /** Low rolling resistance EV tyres, 0.007-0.010 in published tyre labels (class B-C). */
        const val DEFAULT_CRR = 0.009

        /** Battery to wheel, inverter and motor included: 85-90 % for current EVs. */
        const val DEFAULT_DRIVETRAIN_EFFICIENCY = 0.85

        /** Wheel to battery when braking or descending: lower than traction (two conversions, friction braking). */
        const val DEFAULT_REGEN_EFFICIENCY = 0.70
        const val DEFAULT_MAX_REGEN_KW = 50.0
        const val DEFAULT_BASE_AUX_KW = 0.25
        const val DEFAULT_HEATER_MAX_KW = 5.0

        /** About 1.7 kW to keep a compact cabin at 21 °C when it is 0 °C outside (fresh air included). */
        const val DEFAULT_HEAT_LOSS_KW_PER_C = 0.08

        /** About 0.45 kWh to warm a compact cabin from 3 °C. */
        const val DEFAULT_WARM_UP_KWH_PER_C = 0.025

        /** Class default: a compact car body is about 0.30 × 2.3 m². Errs on the high side. */
        const val CLASS_CDA = 0.72
        const val CLASS_CRR = 0.010
    }
}

/** Physical parameters of VoltNav's vehicles, with sources; any other vehicle gets class defaults. */
object EnergyParamsCatalog {
    private const val EV_DATABASE_E208 = "ev-database.org car 1168 (Peugeot e-208 MY20-21): 1530 kg EU, heat pump"
    private const val EVKX_E208 = "evkx.net Peugeot e-208 50 kWh gen1: Cd 0.33, frontal area 2.25 m²"

    /** e-208 MY2020: ev-database mass and heat pump, evkx Cd × frontal area (0.33 × 2.25). */
    @JvmField
    val PEUGEOT_E208_2020 = VehicleEnergyParams(
        massKg = 1530.0,
        cdA = 0.33 * 2.25,
        heater = HeaterKind.HEAT_PUMP,
        maxRegenKw = 50.0,
        origin = ParamOrigin.PUBLISHED,
        sources = listOf(EV_DATABASE_E208, EVKX_E208),
    )

    /** Same body as 2020; mass of the 2023 profile (ev-database car 1836). */
    @JvmField
    val PEUGEOT_E208_2023 = PEUGEOT_E208_2020.copy(
        sources = listOf("ev-database.org car 1836 (Peugeot e-208 51 kWh): 1530 kg", EVKX_E208 + " (same body)"),
    )

    /**
     * Parameters for [profile]: a known VoltNav profile by id or catalogue id, otherwise class defaults from its mass,
     * marked [ParamOrigin.CLASS_DEFAULT].
     */
    @JvmStatic
    fun forProfile(profile: VehicleProfile, catalogId: String? = null): VehicleEnergyParams =
        when (catalogId ?: profile.id) {
            VehicleProfile.PEUGEOT_E208_2020.id -> PEUGEOT_E208_2020.copy(massKg = profile.massKg)
            VehicleProfile.PEUGEOT_E208_2023.id -> PEUGEOT_E208_2023.copy(massKg = profile.massKg)
            else -> classDefault(profile.massKg)
        }

    /** Compact EV of [massKg]: resistive heater, Cd·A and rolling resistance on the high side. */
    @JvmStatic
    fun classDefault(massKg: Double) = VehicleEnergyParams(
        massKg = massKg,
        cdA = VehicleEnergyParams.CLASS_CDA,
        crr = VehicleEnergyParams.CLASS_CRR,
        heater = HeaterKind.RESISTIVE,
        origin = ParamOrigin.CLASS_DEFAULT,
        sources = listOf("VoltNav class default (compact EV), not specific to this model"),
    )
}
