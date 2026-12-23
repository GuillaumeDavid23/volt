package fr.hexoria.volt.ev.trip

/**
 * The permission « Reprendre » gives to start the guidance once the route is ready. It is for one trip and one
 * destination: closing that trip, preparing another one or waiting too long takes it back, so that a resume asked for
 * one trip never starts another.
 */
class ResumeStart {
    /** [byHand]: the driver tapped « Start » before the position was known. */
    data class Permission(val tripId: String, val finish: String, val untilMs: Long, val byHand: Boolean)

    private var permission: Permission? = null

    fun allow(tripId: String, finish: String, nowMs: Long, byHand: Boolean = false) {
        permission = Permission(tripId, finish, nowMs + WINDOW_MS, byHand)
    }

    fun revoke() {
        permission = null
    }

    /**
     * The permission, if it holds for the trip under way [tripId] and the planned destination [finish]
     * ([TripKey.place]; null while the route points are being replaced: neither yes nor no). Otherwise it is lost
     * for good.
     */
    fun of(tripId: String?, finish: String?, nowMs: Long): Permission? {
        val p = permission ?: return null
        val elsewhere = finish != null && finish != p.finish
        if (tripId != p.tripId || nowMs > p.untilMs || elsewhere) {
            permission = null
            return null
        }
        return p.takeIf { finish != null }
    }

    companion object {
        const val WINDOW_MS = 10 * 60_000L
    }
}
