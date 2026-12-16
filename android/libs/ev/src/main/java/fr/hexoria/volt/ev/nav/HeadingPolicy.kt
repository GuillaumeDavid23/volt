package fr.hexoria.volt.ev.nav

/**
 * Decides which GPS bearing reaches the map engine during car guidance.
 *
 * Android reports a bearing even when the car is stopped or crawling, and that bearing jumps around
 * (it is derived from position noise). The engine follows it and spins the map at traffic lights.
 * Below [MIN_SPEED_MPS], or when the receiver says the bearing is imprecise, the bearing is dropped:
 * the engine then keeps the last heading, or the route direction when the position matches the route.
 * Outside car guidance nothing changes (pedestrians rely on the compass and the raw bearing).
 */
object HeadingPolicy {
    /** About 5 km/h: below this, GNSS bearings of a car are mostly noise. */
    const val MIN_SPEED_MPS = 1.4f

    /** Bearing accuracy (1 sigma) above which the bearing is not trusted. */
    const val MAX_BEARING_ACCURACY_DEG = 35f

    /**
     * @return the bearing to send, or null to send none.
     * @param speedMps null when the fix has no speed.
     * @param bearingAccuracyDeg null when the receiver does not report it.
     */
    @JvmStatic
    fun bearingFor(bearing: Float?, speedMps: Float?, bearingAccuracyDeg: Float?, carGuidance: Boolean): Float? {
        if (bearing == null || !carGuidance) return bearing
        if (speedMps == null || speedMps < MIN_SPEED_MPS) return null
        if (bearingAccuracyDeg != null && bearingAccuracyDeg > MAX_BEARING_ACCURACY_DEG) return null
        return bearing
    }
}
