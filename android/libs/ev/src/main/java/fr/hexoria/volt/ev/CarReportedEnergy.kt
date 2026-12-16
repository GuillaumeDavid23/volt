package fr.hexoria.volt.ev

/**
 * What the car itself reports through Android Auto (`CarInfo`), classified for display. Diagnostic only: nothing
 * here feeds [VoltVehicle] or the planner until a road test shows the values are reliable.
 */
object CarReportedEnergy {
    /** Raw status as the car app library reports it (`CarValue.STATUS_*`), decoupled from Android. */
    enum class RawStatus { SUCCESS, UNIMPLEMENTED, UNAVAILABLE, UNKNOWN }

    /** Why a value is or is not shown. Each case gets its own wording so a road test can tell them apart. */
    enum class Status {
        /** Valid and fresh. */
        OK,

        /** Listener registered, nothing received yet. */
        WAITING,

        /** The vehicle does not provide this value (`STATUS_UNIMPLEMENTED`). */
        NOT_PROVIDED,

        /** Temporarily missing (`STATUS_UNAVAILABLE` or `STATUS_UNKNOWN`). */
        UNAVAILABLE,

        /** Received, but older than [MAX_AGE_MS]. */
        STALE,

        /** Received with SUCCESS, but not a number or outside physical bounds. */
        INVALID,

        /** The `CAR_FUEL` permission is missing or was refused. */
        PERMISSION_DENIED,

        /** The Android Auto host does not support car hardware data. */
        HOST_UNSUPPORTED,
    }

    data class Reading(val status: Status, val value: Double? = null)

    /** Same freshness rule as the OBD2 battery reading. */
    const val MAX_AGE_MS = BatteryState.DEFAULT_MAX_AGE_MS

    /**
     * @param receivedAtMs when the value was received or measured, on the same clock as [nowMs]; null if never.
     */
    @JvmStatic
    fun batteryPercent(raw: RawStatus, value: Float?, receivedAtMs: Long?, nowMs: Long): Reading =
        classify(raw, value, receivedAtMs, nowMs) { it in 0.0..100.0 }

    /** Range in km, from the metres the car reports. */
    @JvmStatic
    fun rangeKm(raw: RawStatus, meters: Float?, receivedAtMs: Long?, nowMs: Long): Reading {
        val reading = classify(raw, meters, receivedAtMs, nowMs) { it >= 0.0 }
        return if (reading.value == null) reading else reading.copy(value = reading.value / M_PER_KM)
    }

    private inline fun classify(
        raw: RawStatus,
        value: Float?,
        receivedAtMs: Long?,
        nowMs: Long,
        inBounds: (Double) -> Boolean,
    ): Reading {
        if (receivedAtMs == null) return Reading(Status.WAITING)
        return when (raw) {
            RawStatus.UNIMPLEMENTED -> Reading(Status.NOT_PROVIDED)

            RawStatus.UNAVAILABLE, RawStatus.UNKNOWN -> Reading(Status.UNAVAILABLE)

            RawStatus.SUCCESS -> {
                val v = value?.toDouble()
                when {
                    v == null || !v.isFinite() || !inBounds(v) -> Reading(Status.INVALID)
                    nowMs - receivedAtMs > MAX_AGE_MS -> Reading(Status.STALE)
                    else -> Reading(Status.OK, v)
                }
            }
        }
    }

    private const val M_PER_KM = 1000.0
}
