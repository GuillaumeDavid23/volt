package fr.hexoria.volt.ev

/**
 * The Volt text next to the arrival time in Android Auto, before localisation. Null means show nothing: no fresh
 * battery reading, so no estimate. Every variant comes in a long and a short form for small screens, and every
 * battery figure is an estimate ("≈"), tagged with where the starting battery level came from.
 */
sealed interface CarTripText {
    val origin: OriginTag

    /** How the battery level the estimate starts from was obtained. Only [MEASURED] carries no tag. */
    enum class OriginTag {
        MEASURED,
        SIMULATED,

        /** Anything else: estimated, or typed by the driver (manual entry, PR #9). */
        NOT_MEASURED,
        ;

        companion object {
            @JvmStatic
            fun of(origin: DataOrigin?): OriginTag = when (origin) {
                DataOrigin.MEASURED -> MEASURED
                DataOrigin.SIMULATED -> SIMULATED
                else -> NOT_MEASURED
            }
        }
    }

    data class Arrival(val socPercent: Double, val low: Boolean, override val origin: OriginTag) : CarTripText

    data class Shortfall(val socPercent: Double, override val origin: OriginTag) : CarTripText

    /** Volt planned a charging stop ahead; [km] is null when its position along the route is unknown. */
    data class ChargingStop(val km: Long?, override val origin: OriginTag) : CarTripText

    companion object {
        /**
         * Reads the shared vehicle state once for the Android Auto trip text: the estimate and its origin tag come
         * from the same battery reading. If the provider publishes another reading while the estimate is computed,
         * shows nothing this time (the next refresh, at most 30 s later, will): never one reading's tag on another's
         * estimate. Uses [VoltVehicle.snapshot] (PR #9): estimate and origin come from one read.
         *
         * @param kmToNextStop called only when a charging stop is planned ahead.
         */
        @JvmStatic
        fun fromVehicle(
            remainingKm: Double,
            remainingS: Double,
            chargingStopsAhead: Boolean,
            kmToNextStop: () -> Double?,
            nowMs: Long,
        ): CarTripText? {
            val t = VoltVehicle.snapshot(remainingKm, remainingS, chargingStopsAhead, nowMs)
            val arrival = t.arrival ?: return null
            val km = if (arrival is ArrivalEstimate.ChargingPlanned) kmToNextStop() else null
            return of(arrival, km, t.origin)
        }

        /** [fromVehicle] with the vehicle reads injected, for tests. */
        internal fun fromReadings(
            readBattery: () -> BatteryState?,
            estimate: () -> ArrivalEstimate?,
            kmToNextStop: () -> Double?,
        ): CarTripText? {
            val battery = readBattery() ?: return null
            val arrival = estimate()
            if (readBattery() !== battery) return null
            val km = if (arrival is ArrivalEstimate.ChargingPlanned) kmToNextStop() else null
            return of(arrival, km, battery.origin)
        }

        /**
         * @param kmToNextStop distance along the route to the next Volt charging stop, if one is ahead.
         * @param origin origin of the battery reading [arrival] was computed from.
         */
        @JvmStatic
        fun of(arrival: ArrivalEstimate?, kmToNextStop: Double?, origin: DataOrigin?): CarTripText? {
            if (arrival == null) return null
            // The estimate's own flag wins: a simulated estimate is never shown untagged.
            val tag = if (arrival.simulated) OriginTag.SIMULATED else OriginTag.of(origin)
            return when (arrival) {
                is ArrivalEstimate.ChargingPlanned ->
                    ChargingStop(kmToNextStop?.takeIf { it.isFinite() && it >= 0 }?.let { Math.round(it) }, tag)

                is ArrivalEstimate.Ok -> Arrival(arrival.socPercent, low = false, origin = tag)

                is ArrivalEstimate.Low -> Arrival(arrival.socPercent, low = true, origin = tag)

                is ArrivalEstimate.Insufficient -> Shortfall(arrival.socPercent, tag)
            }
        }
    }
}
