package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.range.EnergyBasis

/**
 * The one battery capacity every VoltNav figure uses (docs/volt/ENERGY_MODEL.md §9): the range, the SoC estimate, the
 * consumption learning, the arrival in navigation, the charge planner, the energy lab and the telemetry all convert
 * kWh into SoC points with [effectiveKwh], obtained once by [of].
 *
 * The capacities, never mixed up:
 *  - gross ([grossKwh]): the whole pack, catalogue figure, shown only, never in a calculation (null when unknown);
 *  - nominal usable ([nominalUsableKwh]): what a new battery gives between 0 and 100 % on the dashboard (catalogue);
 *  - effective ([effectiveKwh]): what 100 points are worth on this car now. From the remaining energy read and checked
 *    on this car ([EnergyBasis.MEASURED_ENERGY], energy ÷ level, which already includes any ageing), otherwise
 *    nominal × a validated state of health ([EnergyBasis.SOC_AND_HEALTH]), otherwise nominal
 *    ([EnergyBasis.SOC_AND_NEW_CAPACITY], catalogue: optimistic for an aged battery). Never above nominal: an aged
 *    battery is never planned as new, and a reading above the catalogue is not trusted for more range;
 *  - SoH ([appliedSohPercent]): only set when it was applied, i.e. with [EnergyBasis.SOC_AND_HEALTH]. A SoH is never
 *    applied on top of a checked energy, and never twice (each consumer receives [effectiveKwh], never the SoH);
 *  - available energy ([availableKwh]): level × [effectiveKwh] (the checked energy itself when the reading has one).
 */
data class BatteryCapacity(
    val nominalUsableKwh: Double,
    val effectiveKwh: Double,
    val basis: EnergyBasis,
    val appliedSohPercent: Double? = null,
    val grossKwh: Double? = null,
    /** [appliedSohPercent] was given by the driver, not read on the car. */
    val sohGiven: Boolean = false,
) {
    /** Energy of one SoC point. */
    val kwhPerPoint: Double get() = effectiveKwh / PERCENT

    /** Usable energy at [socPercent] (0 % = what the dashboard calls empty). */
    fun energyAtKwh(socPercent: Double): Double = socPercent / PERCENT * effectiveKwh

    /** SoC points that [kwh] is worth. */
    fun points(kwh: Double): Double = kwh / effectiveKwh * PERCENT

    /** Energy left for [battery]: the checked energy when it has one (never above the capped capacity's figure). */
    fun availableKwh(battery: BatteryState): Double {
        val computed = energyAtKwh(battery.socPercent)
        val measured = battery.energyKwh?.takeIf { basis == EnergyBasis.MEASURED_ENERGY } ?: return computed
        return minOf(measured, computed).takeIf { battery.socPercent >= MIN_SOC_FOR_RATIO } ?: measured
    }

    /** Short provenance for telemetry and logs: `measured`, `validated_soh`, `typed_soh` or `catalogue`. */
    val provenance: String
        get() = when (basis) {
            EnergyBasis.MEASURED_ENERGY -> "measured"
            EnergyBasis.SOC_AND_HEALTH -> if (sohGiven) "typed_soh" else "validated_soh"
            EnergyBasis.SOC_AND_NEW_CAPACITY -> "catalogue"
        }

    companion object {
        private const val PERCENT = 100.0

        /** Below this level energy ÷ level says nothing: the SoH or the catalogue is used. */
        const val MIN_SOC_FOR_RATIO = 1.0

        /** A new battery of [nominalUsableKwh]: no reading, or nothing validated. */
        @JvmStatic
        @JvmOverloads
        fun catalogue(nominalUsableKwh: Double, grossKwh: Double? = null) =
            BatteryCapacity(nominalUsableKwh, nominalUsableKwh, EnergyBasis.SOC_AND_NEW_CAPACITY, null, grossKwh)

        /**
         * The capacity behind [battery] for a vehicle of [nominalUsableKwh]. Only validated values reach a
         * [BatteryState] (SoH and energy stay null until checked), so nothing else is filtered here. An estimate
         * ([SocEstimator]) carries the capacity of the reading it started from ([BatteryState.capacity]).
         */
        @JvmStatic
        @JvmOverloads
        fun of(nominalUsableKwh: Double, battery: BatteryState?, grossKwh: Double? = null): BatteryCapacity {
            val catalogue = catalogue(nominalUsableKwh, grossKwh)
            if (battery == null || !(nominalUsableKwh > 0)) return catalogue
            battery.capacity?.takeIf { it.nominalUsableKwh == nominalUsableKwh }?.let { return it }
            val soh = battery.sohPercent?.takeIf { it.isFinite() && it > 0 }
            val fromSoh = soh?.let { nominalUsableKwh * minOf(it, PERCENT) / PERCENT }
            val energy = battery.energyKwh?.takeIf { it.isFinite() && it >= 0 }
            if (energy != null) {
                val ratio = if (battery.socPercent >= MIN_SOC_FOR_RATIO) energy / battery.socPercent * PERCENT else null
                val effective = (ratio ?: fromSoh ?: nominalUsableKwh).coerceAtMost(nominalUsableKwh)
                return BatteryCapacity(nominalUsableKwh, effective, EnergyBasis.MEASURED_ENERGY, null, grossKwh)
            }
            if (fromSoh != null) {
                val given = battery.sohGiven
                return BatteryCapacity(nominalUsableKwh, fromSoh, EnergyBasis.SOC_AND_HEALTH, soh, grossKwh, given)
            }
            return catalogue
        }
    }
}

/**
 * What the driver said of the battery's ageing: its health, %, or that the capacity given is today's, so that no
 * health applies on top of it.
 */
data class GivenHealth(val percent: Double? = null, val capacityIsCurrent: Boolean = false) {
    /** [read] with the health the car gave, else the driver's: plugging OBD2 in alone changes nothing. */
    fun on(read: BatteryState): BatteryState {
        val measured = read.sohPercent.takeUnless { capacityIsCurrent }
        val given = percent.takeIf { measured == null }
        return read.copy(sohPercent = measured ?: given, sohGiven = given != null)
    }
}
