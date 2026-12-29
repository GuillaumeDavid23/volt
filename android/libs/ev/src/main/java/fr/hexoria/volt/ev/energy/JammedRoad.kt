package fr.hexoria.volt.ev.energy

/**
 * How much of the way was driven far under the speed the route counts: jams, works, a closed lane. The little used
 * there says nothing of the road that goes on at its own speed: 5 km of jam at the start of a motorway lifted the
 * arrival by 6 points and could take a charge alert back. Driving 110 where the route counts 130 is not a jam.
 */
class JammedRoad {
    private class Mark(val km: Double, val atMs: Long, val kmh: Double)

    private var from: Mark? = null
    private var km = 0.0
    private var jammedKm = 0.0

    /** 0..1, of the kilometres driven since [reset]. */
    val share: Double @Synchronized get() = if (km > 0) jammedKm / km else 0.0

    /** [remainingKm] left at [nowMs], on a stretch the route counts at [kmh]. */
    @Synchronized
    fun at(remainingKm: Double, kmh: Double, nowMs: Long) {
        val start = from
        val drivenKm = if (start == null) Double.NaN else start.km - remainingKm
        if (start != null && drivenKm in 0.0..STRETCH_KM) return
        from = Mark(remainingKm, nowMs, kmh)
        // Another route, or no figure for a while: nothing to say of what lies between.
        if (start == null || !(drivenKm > 0) || drivenKm > 2 * STRETCH_KM) return
        km += drivenKm
        val hours = (nowMs - start.atMs) / MS_PER_HOUR
        if (drivenKm < hours * JAM_SHARE * minOf(start.kmh, kmh)) jammedKm += drivenKm
    }

    @Synchronized
    fun reset() {
        from = null
        km = 0.0
        jammedKm = 0.0
    }

    private companion object {
        const val STRETCH_KM = 1.0

        /** Under this share of the speed of the route over a kilometre: a jam, not a driving style. */
        const val JAM_SHARE = 0.6
        const val MS_PER_HOUR = 3_600_000.0
    }
}
