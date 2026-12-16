package fr.hexoria.volt.ev

/**
 * The Volt text next to the arrival time in Android Auto, before localisation. Null means show nothing: no fresh
 * battery reading, so no estimate. Every variant comes in a long and a short form for small screens.
 */
sealed interface CarTripText {
    val simulated: Boolean

    data class Arrival(val socPercent: Double, val low: Boolean, override val simulated: Boolean) : CarTripText

    data class Shortfall(val socPercent: Double, override val simulated: Boolean) : CarTripText

    /** Volt planned a charging stop ahead; [km] is null when its position along the route is unknown. */
    data class ChargingStop(val km: Long?, override val simulated: Boolean) : CarTripText

    companion object {
        /** @param kmToNextStop distance along the route to the next Volt charging stop, if one is ahead. */
        @JvmStatic
        fun of(arrival: ArrivalEstimate?, kmToNextStop: Double?): CarTripText? = when (arrival) {
            null -> null

            is ArrivalEstimate.ChargingPlanned ->
                ChargingStop(
                    kmToNextStop?.takeIf {
                        it.isFinite() && it >= 0
                    }?.let { Math.round(it) },
                    arrival.simulated,
                )

            is ArrivalEstimate.Ok -> Arrival(arrival.socPercent, low = false, simulated = arrival.simulated)

            is ArrivalEstimate.Low -> Arrival(arrival.socPercent, low = true, simulated = arrival.simulated)

            is ArrivalEstimate.Insufficient -> Shortfall(arrival.socPercent, arrival.simulated)
        }
    }
}
