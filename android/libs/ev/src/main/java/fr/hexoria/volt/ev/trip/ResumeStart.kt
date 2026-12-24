package fr.hexoria.volt.ev.trip

/**
 * The permission « Reprendre » gives to start the guidance once the route is ready. It is for one trip as it was asked
 * for ([planOf]: vehicle, driver's stops, destination): closing that trip, preparing another one, changing it or
 * waiting too long takes it back, so that a resume asked for one trip never starts another.
 */
class ResumeStart {
    /** [byHand]: the driver tapped « Start » before the position was known. */
    data class Permission(val tripId: String, val plan: String, val untilMs: Long, val byHand: Boolean)

    private var permission: Permission? = null

    fun allow(tripId: String, plan: String, nowMs: Long, byHand: Boolean = false) {
        permission = Permission(tripId, plan, nowMs + WINDOW_MS, byHand)
    }

    fun revoke() {
        permission = null
    }

    /**
     * The permission, if it holds for the trip under way [tripId] planned as [plan] ([planOf]; null while the
     * route points are being replaced: neither yes nor no). Otherwise it is lost for good.
     */
    fun of(tripId: String?, plan: String?, nowMs: Long): Permission? {
        val p = permission ?: return null
        val changed = plan != null && plan != p.plan
        if (tripId != p.tripId || nowMs > p.untilMs || changed) {
            permission = null
            return null
        }
        return p.takeIf { plan != null }
    }

    companion object {
        const val WINDOW_MS = 10 * 60_000L

        /**
         * What the driver decides in a trip: the vehicle, their own stops in order and the destination (places are
         * [TripKey.place]). VoltNav's charging stops are left out: they may be planned again.
         */
        @JvmStatic
        fun planOf(vehicleId: String?, driverStops: List<String>, finish: String): String =
            (listOf(vehicleId.orEmpty()) + driverStops + finish).joinToString(">")
    }
}
