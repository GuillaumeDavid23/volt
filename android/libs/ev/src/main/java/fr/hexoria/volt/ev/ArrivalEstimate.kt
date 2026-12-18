package fr.hexoria.volt.ev

/**
 * What the navigation screens may say about the battery at the destination.
 *
 * A deficit is kept as a negative percentage: it is never rounded to 0 %, so the driver sees how much is missing.
 */
sealed interface ArrivalEstimate {
    /** True when the reading behind the estimate comes from the simulator. */
    val simulated: Boolean

    /** Estimated SoC at the destination, at or above [LOW_ARRIVAL_SOC_PERCENT]. */
    data class Ok(val socPercent: Double, override val simulated: Boolean) : ArrivalEstimate

    /** The car should arrive, with less than [LOW_ARRIVAL_SOC_PERCENT] left. */
    data class Low(val socPercent: Double, override val simulated: Boolean) : ArrivalEstimate

    /** The battery runs out before the destination: [socPercent] is negative, [missingPercent] positive. */
    data class Insufficient(val socPercent: Double, override val simulated: Boolean) : ArrivalEstimate {
        val missingPercent: Double get() = -socPercent
    }

    /**
     * Charging stops are planned on the route. The SoC at the destination depends on how much is charged there,
     * which Volt does not know, so no figure is shown.
     */
    data class ChargingPlanned(override val simulated: Boolean) : ArrivalEstimate

    companion object {
        /** Same margin as the planner's default destination reserve, so both agree on what is "low". */
        val LOW_ARRIVAL_SOC_PERCENT = PlannerPreferences().arrivalMinSocPercent

        /**
         * Classifies a raw arrival SoC. Returns null for a value that is not a number, so nothing is shown.
         * A value above the current SoC cannot happen with the consumption model and is capped to [currentSoc].
         *
         * @param prudentSoc the prudent arrival (physics engine): the estimate shown stays [arrivalSoc], but the
         * warning is raised as soon as the prudent figure falls under the reserve.
         */
        @JvmStatic
        @JvmOverloads
        fun of(
            arrivalSoc: Double,
            currentSoc: Double,
            simulated: Boolean,
            prudentSoc: Double = arrivalSoc,
        ): ArrivalEstimate? {
            if (!arrivalSoc.isFinite() || !currentSoc.isFinite()) return null
            val soc = arrivalSoc.coerceAtMost(currentSoc)
            val prudent = if (prudentSoc.isFinite()) prudentSoc.coerceAtMost(soc) else soc
            return when {
                soc < 0 -> Insufficient(soc, simulated)
                prudent < LOW_ARRIVAL_SOC_PERCENT -> Low(soc, simulated)
                else -> Ok(soc, simulated)
            }
        }
    }
}
