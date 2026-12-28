package fr.hexoria.volt.ev.energy

import fr.hexoria.volt.ev.VehicleProfile

/**
 * How the cabin is heated: a heat pump needs less battery energy for the same heat in mild cold. [UNKNOWN] when the
 * sources disagree or the trim decides (an option): the model then takes the mean of the two electric powers.
 */
enum class HeaterKind { RESISTIVE, HEAT_PUMP, UNKNOWN }

/** Where a vehicle's physical parameters come from. Shown in the energy report. */
enum class ParamOrigin {
    /** Published figures for this model (sources listed in [VehicleEnergyParams.sources]). */
    PUBLISHED,

    /**
     * Published figures for this model with one or more parameters derived or left cautious where nothing is
     * published (named in [VehicleEnergyParams.sources]): the prediction is wider than [PUBLISHED].
     */
    PARTLY_PUBLISHED,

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
 * @param driveLossKw electric losses of the drivetrain that do not scale with the wheel work (inverter and motor at
 *   light load, cooling, converter), fitted per model on its official WLTP battery-side consumption (see
 *   [EnergyParamsCatalog]); never fitted on a driver's trips.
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
    val driveLossKw: Double = DEFAULT_DRIVE_LOSS_KW,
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

        /**
         * Battery to wheel at a good load: inverter 0.97 × motor 0.95 × reduction gear 0.97 ≈ 0.89 (usual published
         * component efficiencies). What is lost at light load is [DEFAULT_DRIVE_LOSS_KW], not a lower efficiency.
         */
        const val DEFAULT_DRIVETRAIN_EFFICIENCY = 0.89

        /** Wheel to battery when braking or descending: lower than traction (two conversions, friction braking). */
        const val DEFAULT_REGEN_EFFICIENCY = 0.70
        const val DEFAULT_MAX_REGEN_KW = 50.0
        const val DEFAULT_BASE_AUX_KW = 0.25

        /**
         * The higher of the two models fitted on WLTP (e-208 1.17 kW, Kona 0.75 kW): any other car gets the cautious
         * one, with its class-default uncertainty.
         */
        const val DEFAULT_DRIVE_LOSS_KW = 1.17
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
    private const val EV_DATABASE_E208 =
        "ev-database.org car 1168 (Peugeot e-208 MY20-21): 1530 kg EU, WLTP 340 km, vehicle consumption 136 Wh/km " +
            "(battery side, TEL; 139 TEH), heat pump listed as standard"
    private const val FICHES_AUTO_E208 = "fiches-auto.fr e-208 Electric 136 ch 50 kWh (2019): heat pump as an option"
    private const val EVKX_E208 = "evkx.net Peugeot e-208 50 kWh gen1: Cd 0.33, frontal area 2.25 m²"

    /**
     * e-208 MY2020: ev-database mass, evkx Cd × frontal area (0.33 × 2.25). Heat pump: ev-database says standard,
     * fiches-auto an option, so [HeaterKind.UNKNOWN] until the driver says. [VehicleEnergyParams.driveLossKw] 1.17 kW
     * brings the model's WLTP cycle (EnergyParamsWltpTest) to the published 136 Wh/km at the battery.
     */
    @JvmField
    val PEUGEOT_E208_2020 = VehicleEnergyParams(
        massKg = 1530.0,
        cdA = 0.33 * 2.25,
        heater = HeaterKind.UNKNOWN,
        maxRegenKw = 50.0,
        driveLossKw = 1.17,
        origin = ParamOrigin.PUBLISHED,
        sources = listOf(EV_DATABASE_E208, FICHES_AUTO_E208, EVKX_E208),
    )

    /** Same body as 2020; mass of the 2023 profile (ev-database car 1836). */
    @JvmField
    val PEUGEOT_E208_2023 = PEUGEOT_E208_2020.copy(
        sources = listOf("ev-database.org car 1836 (Peugeot e-208 51 kWh): 1530 kg", EVKX_E208 + " (same body)"),
    )

    /**
     * Hyundai Kona Electric 2nd generation, 48.4 kWh (SX2, 2023+). Mass and dimensions from ev-database (car 1829), Cd
     * 0.27 from Hyundai's launch release. No frontal area is published: 1.825 m × 1.575 m × 0.85 (the usual fill
     * ratio of a car's outline) = 2.44 m², an ESTIMATE, hence [ParamOrigin.PARTLY_PUBLISHED]. The heat pump depends on
     * the country and trim (ev-database): resistive heating, the cautious case, until the driver can say.
     */
    @JvmField
    val HYUNDAI_KONA_SX2_48 = VehicleEnergyParams(
        massKg = 1690.0,
        cdA = KONA_SX2_CD * KONA_SX2_FRONTAL_M2,
        heater = HeaterKind.RESISTIVE,
        // WLTP 377 km, 128 Wh/km at the battery (ev-database car 1829): EnergyParamsWltpTest.
        driveLossKw = 0.75,
        origin = ParamOrigin.PARTLY_PUBLISHED,
        sources = listOf(
            "ev-database.org car 1829 (Hyundai Kona Electric 48 kWh MY24-25): 1690 kg EU, 1825 × 1575 mm, " +
                "heat pump varies by country",
            "Hyundai Europe press release « All-new Kona » (2023): Cd 0.27",
            "frontal area ESTIMATED 2.44 m² (width × height × 0.85, none published); heater assumed resistive",
            "ev-database.org car 1829: WLTP 377 km, vehicle consumption 128 Wh/km (battery side)",
        ),
    )

    /** The 65.4 kWh version: same body and drive loss, its own mass (Executive trims alone have a heat pump). */
    @JvmField
    val HYUNDAI_KONA_SX2_65 = HYUNDAI_KONA_SX2_48.copy(
        massKg = 1773.0,
        sources = listOf(
            "Hyundai France, « Fiche technique KONA Electric », November 2026: 65.4 kWh, 1773 kg, WLTP 514 km, heat " +
                "pump on Executive trims only",
        ) + HYUNDAI_KONA_SX2_48.sources.filter { "Cd 0.27" in it || "ESTIMATED" in it },
    )

    /** Open catalogue entries of the same car (OpenEV Data, corrected at generation: tools/volt/vehicle_catalog.py). */
    private val KONA_SX2_48_CATALOG_IDS = (2023..2025).map { "openev:hyundai/kona_electric/$it/kona_electric" }.toSet()
    private val KONA_SX2_65_CATALOG_IDS = KONA_SX2_48_CATALOG_IDS.map { "${it}_long_range" }.toSet()

    private const val KONA_SX2_CD = 0.27
    private const val KONA_SX2_FRONTAL_M2 = 1.825 * 1.575 * 0.85

    /**
     * Parameters for [profile]: a known VoltNav profile by id or catalogue id, otherwise class defaults from its mass,
     * marked [ParamOrigin.CLASS_DEFAULT].
     */
    @JvmStatic
    fun forProfile(
        profile: VehicleProfile,
        catalogId: String? = null,
        heater: HeaterKind? = null,
    ): VehicleEnergyParams = catalogued(profile, catalogId).let { if (heater == null) it else it.copy(heater = heater) }

    private fun catalogued(profile: VehicleProfile, catalogId: String?): VehicleEnergyParams =
        when (catalogId ?: profile.id) {
            VehicleProfile.PEUGEOT_E208_2020.id -> PEUGEOT_E208_2020.copy(massKg = profile.massKg)

            VehicleProfile.PEUGEOT_E208_2023.id -> PEUGEOT_E208_2023.copy(massKg = profile.massKg)

            VehicleProfile.HYUNDAI_KONA_SX2_48.id, in KONA_SX2_48_CATALOG_IDS ->
                HYUNDAI_KONA_SX2_48.copy(massKg = profile.massKg)

            in KONA_SX2_65_CATALOG_IDS -> HYUNDAI_KONA_SX2_65.copy(massKg = profile.massKg)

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
