package fr.hexoria.volt.ev.voice

/** How much Volt talks. SILENT keeps guidance on screen only. */
enum class AssistanceLevel { FULL, ESSENTIAL, SILENT }

/** What an utterance is about, so the level and the queue can treat it differently. */
enum class AnnouncementKind(val priority: Int) {
    /** First notice of a manoeuvre, far ahead ("Dans 600 mètres, tournez à droite"). */
    MANEUVER_PREVIEW(2),

    /** Manoeuvre close or now ("Tournez à droite"). */
    MANEUVER_NOW(3),
    ARRIVAL(3),
    RECALCULATING(1),

    /** Charging stop coming up on the route. */
    EV_CHARGE_STOP(2),

    /** Estimated battery at destination. Informational only. */
    EV_ARRIVAL_BATTERY(1),

    /** Measured battery below the reserve: the driver must act. */
    EV_LOW_BATTERY(3),
}

object AnnouncementPolicy {
    fun shouldSpeak(kind: AnnouncementKind, level: AssistanceLevel): Boolean = when (level) {
        AssistanceLevel.SILENT -> false
        AssistanceLevel.FULL -> true
        AssistanceLevel.ESSENTIAL -> kind in ESSENTIAL
    }

    private val ESSENTIAL = setOf(
        AnnouncementKind.MANEUVER_NOW,
        AnnouncementKind.ARRIVAL,
        AnnouncementKind.EV_CHARGE_STOP,
        AnnouncementKind.EV_LOW_BATTERY,
    )

    /**
     * Classifies an Organic Maps French turn notification. The core sends a distance-prefixed
     * string for the preview and a bare one when the manoeuvre is near; "Puis" chains are previews.
     */
    fun classifyTurnNotification(text: String): AnnouncementKind {
        val t = text.trim().lowercase()
        return when {
            t.startsWith("vous êtes arrivé") -> AnnouncementKind.ARRIVAL
            t.startsWith("recalcul") -> AnnouncementKind.RECALCULATING
            t.startsWith("dans ") || t.startsWith("puis") -> AnnouncementKind.MANEUVER_PREVIEW
            else -> AnnouncementKind.MANEUVER_NOW
        }
    }
}
