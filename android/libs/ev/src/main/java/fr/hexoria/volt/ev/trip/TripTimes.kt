package fr.hexoria.volt.ev.trip

/**
 * Time left on a trip, charging included.
 *
 * The router only knows driving time; an EV trip also spends time at the charging stops still ahead. Planning and
 * navigation both use this one rule, so the arrival shown while driving matches the one shown when planning.
 */
object TripTimes {
    private const val MS_PER_SECOND = 1000L

    /**
     * @param nowMs current wall-clock time (epoch ms).
     * @param remainingDriveSeconds driving time left, as the router gives it; negative values count as 0.
     * @param remainingChargeSeconds planned charging duration of each stop not passed yet; negative values count as 0.
     * @return drive, charge and total seconds, and arrival at the destination = now + total.
     */
    fun remaining(nowMs: Long, remainingDriveSeconds: Long, remainingChargeSeconds: List<Long>): Remaining {
        val drive = remainingDriveSeconds.coerceAtLeast(0)
        val charge = remainingChargeSeconds.sumOf { it.coerceAtLeast(0) }
        val total = drive + charge
        return Remaining(drive, charge, total, nowMs + total * MS_PER_SECOND)
    }
}

/** Result of [TripTimes.remaining]; [arrivalMs] is the destination arrival in epoch ms. */
data class Remaining(val driveSeconds: Long, val chargeSeconds: Long, val totalSeconds: Long, val arrivalMs: Long)
