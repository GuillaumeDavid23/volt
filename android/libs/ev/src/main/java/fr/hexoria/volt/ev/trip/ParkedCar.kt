package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.Geo

/**
 * The car stays at its charger while the driver walks to a restaurant with the phone: the route must not be worked out
 * again from there. In doubt the phone's position wins, so that a car driving off is never left behind: any speed no
 * walker has, any distance no walker covers, or a position without a speed.
 *
 * One per charging session. Nothing is saved: after a restart, a car that drives shows it within a few positions.
 */
class ParkedCar {
    private var quickFixes = 0
    private var lastQuickMs = 0L

    /** The phone moved as a car does: it is trusted until it is back at the charger. */
    private var released = false

    /** Whether the car is still at [spot], where it was plugged in, although the phone is at [fix]. */
    fun staysAt(spot: Pair<Double, Double>, fix: LevelWatch.Fix): Boolean {
        val km = Geo.distanceKm(spot.first, spot.second, fix.lat, fix.lon)
        if (fix.speedMps >= LevelWatch.MOVING_MPS) released = true
        if (fix.speedMps > WALKING_MPS) {
            // One a second at most: a burst of positions is a single glitch.
            if (quickFixes == 0 || fix.atMs - lastQuickMs >= QUICK_EVERY_MS) {
                quickFixes++
                lastQuickMs = fix.atMs
            }
            if (quickFixes >= LevelWatch.MOVING_FIXES) released = true
        } else {
            quickFixes = 0
            if (km <= AT_CHARGER_KM) released = false
        }
        return !released && km > AT_CHARGER_KM && km <= WALK_KM
    }

    companion object {
        /** 8 km/h: faster than a brisk walk, slower than a car leaving a car park. */
        const val WALKING_MPS = 2.2

        /** Closer, the phone's own position is the car's: it can be seen moving off at once. */
        const val AT_CHARGER_KM = 0.03

        /** Further, the phone was hardly carried there on foot. */
        const val WALK_KM = 1.0
        private const val QUICK_EVERY_MS = 900L
    }
}
