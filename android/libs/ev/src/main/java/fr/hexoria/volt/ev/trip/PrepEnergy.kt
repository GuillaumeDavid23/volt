package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.ui.EnergyStrip
import kotlin.math.roundToLong

/**
 * The energy line of the preparation sheet (Alpha 4.5, A3 hybrid). A trip with charges shows the [EnergyStrip], the
 * departure and arrival levels at its ends and the first charge; a trip without one shows a single line
 * « 82 % → 78 % on arrival », with neither strip nor timeline. No wording here: the app words it.
 */
sealed interface PrepEnergy {
    /** Departure level, null when not known yet. */
    val departureSocPercent: Double?

    /** Arrival level of the shown option, null when not computed. */
    val arrivalSocPercent: Double?

    data class Direct(override val departureSocPercent: Double?, override val arrivalSocPercent: Double?) : PrepEnergy

    /** [first] is the first charge the trip needs; [firstArrivalMs] when the car reaches it (timeline's figure). */
    data class WithCharges(
        val strip: EnergyStrip,
        override val departureSocPercent: Double?,
        override val arrivalSocPercent: Double?,
        val first: TripSheet.Step.Charge,
        val firstArrivalMs: Long,
    ) : PrepEnergy

    companion object {
        private const val MS = 1000.0

        /**
         * Reads only [sheet]: its shown option and its charge steps. A driver's own charger the trip does not need
         * ([TripSheet.Step.Charge.useful] false) is no charge, so a trip with only such stops stays [Direct].
         */
        fun of(sheet: TripSheet, departureSocPercent: Double?, nowMs: Long): PrepEnergy {
            val option = sheet.shown
            val charges = sheet.steps.filterIsInstance<TripSheet.Step.Charge>().filter { it.useful }
            val strip = EnergyStrip.of(option.distanceKm, charges.map { it.stop.charge.stationOnRoute.routeKm })
            val first = charges.firstOrNull()
            if (strip == null || first == null) return Direct(departureSocPercent, option.arrivalSocPercent)
            return WithCharges(
                strip,
                departureSocPercent,
                option.arrivalSocPercent,
                first,
                nowMs + (first.stop.driveFromStartS * MS).roundToLong(),
            )
        }
    }
}
