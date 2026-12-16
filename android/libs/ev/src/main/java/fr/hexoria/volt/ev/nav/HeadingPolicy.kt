package fr.hexoria.volt.ev.nav

/**
 * Decides which GPS bearing reaches the map engine during car guidance.
 *
 * Android reports a bearing even when the car is stopped or crawling, and that bearing jumps around
 * (it is derived from position noise). The engine follows it and spins the map at traffic lights.
 * Around 5 km/h, or when the receiver says the bearing is imprecise, the bearing is dropped: the
 * engine then keeps the last heading, or the route direction when the position matches the route.
 * Outside car guidance only invalid values are dropped (pedestrians rely on the compass and the raw
 * bearing).
 *
 * The speed threshold has a hysteresis: the bearing is trusted from [TRUST_SPEED_MPS] (about
 * 6 km/h) and stays trusted until the speed falls below [DISTRUST_SPEED_MPS] (about 4 km/h), so a
 * car rolling at 5 km/h in a queue does not flip between both states on every fix.
 * One instance follows one location stream; it is not thread-safe.
 */
class HeadingPolicy {
    private var trusted = false

    /**
     * @return the bearing to send in [0, 360), or null to send none.
     * @param speedMps null when the fix has no speed.
     * @param bearingAccuracyDeg null when the receiver does not report it.
     */
    fun bearingFor(bearing: Float?, speedMps: Float?, bearingAccuracyDeg: Float?, carGuidance: Boolean): Float? {
        val valid = normalize(bearing)
        if (!carGuidance) {
            trusted = false
            return valid
        }
        trusted = isMoving(validSpeed(speedMps))
        if (valid == null || !trusted) return null
        val accuracy = validAccuracy(bearingAccuracyDeg)
        if (accuracy != null && accuracy > MAX_BEARING_ACCURACY_DEG) return null
        return valid
    }

    private fun isMoving(speed: Float?): Boolean = when {
        speed == null -> false
        trusted -> speed >= DISTRUST_SPEED_MPS
        else -> speed >= TRUST_SPEED_MPS
    }

    companion object {
        /** About 6 km/h: from this speed a car's GNSS bearing is trusted. */
        const val TRUST_SPEED_MPS = 1.7f

        /** About 4 km/h: below this speed a trusted bearing is dropped again. */
        const val DISTRUST_SPEED_MPS = 1.1f

        /** Bearing accuracy (1 sigma) above which the bearing is not trusted. */
        const val MAX_BEARING_ACCURACY_DEG = 35f

        /** Maps a finite bearing into [0, 360); NaN, infinities and null give null. */
        @JvmStatic
        fun normalize(bearing: Float?): Float? {
            if (bearing == null || !bearing.isFinite()) return null
            val wrapped = bearing % FULL_TURN
            val positive = if (wrapped < 0f) wrapped + FULL_TURN else wrapped
            // -1e-8 % 360 + 360 rounds to 360 in float arithmetic.
            return if (positive >= FULL_TURN) 0f else positive
        }

        private fun validSpeed(speed: Float?): Float? = speed?.takeIf { it.isFinite() && it >= 0f }

        /** A negative or NaN accuracy is meaningless: treat it as unreported. Infinity means useless. */
        private fun validAccuracy(accuracy: Float?): Float? = accuracy?.takeIf { !it.isNaN() && it >= 0f }

        private const val FULL_TURN = 360f
    }
}
