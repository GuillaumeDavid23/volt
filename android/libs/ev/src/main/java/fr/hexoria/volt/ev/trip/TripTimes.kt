package fr.hexoria.volt.ev.trip

/**
 * Remaining trip times shared by the planner and the navigation screens: driving, charging and the total
 * (charging included) must always add up, and the arrival time must include the charging stops.
 */
object TripTimes {
    /**
     * @param nowMs current wall-clock time in ms.
     * @param remainingDriveSeconds driving time left to the destination.
     * @param remainingChargeSeconds planned charging time of each stop still ahead.
     */
    fun remaining(nowMs: Long, remainingDriveSeconds: Long, remainingChargeSeconds: List<Long>): Remaining {
        val charge = remainingChargeSeconds.sum()
        val total = remainingDriveSeconds + charge
        return Remaining(remainingDriveSeconds, charge, total, nowMs + total * 1000L)
    }
}

/** Remaining times in seconds; [arrivalMs] is the destination arrival, charging included. */
data class Remaining(val driveSeconds: Long, val chargeSeconds: Long, val totalSeconds: Long, val arrivalMs: Long)
