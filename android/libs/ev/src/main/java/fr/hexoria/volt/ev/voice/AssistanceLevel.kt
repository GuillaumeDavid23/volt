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

    /** Battery reading below the reserve: the driver must act. */
    EV_LOW_BATTERY(3),

    /** Danger zone, speeding, charging or fuel advice: worth saying over music, in a calm moment only. */
    DRIVING_ALERT(1),

    /** Any other spoken message (legacy `TtsPlayer.speak` callers). Informational only. */
    NOTICE(1),
    ;

    val isManeuver: Boolean get() = this == MANEUVER_PREVIEW || this == MANEUVER_NOW

    /** An advice cut by an urgent instruction is said again afterwards if still valid. */
    val isAdvice: Boolean
        get() = this == EV_CHARGE_STOP || this == EV_ARRIVAL_BATTERY || this == EV_LOW_BATTERY || this == DRIVING_ALERT
}

/**
 * Mirror of the Organic Maps `CarDirection` values (same names). [needsEarlyNotice] marks manoeuvres
 * a driver must prepare for (lane change, exit, roundabout, sharp or U-turn): ESSENTIAL keeps their preview.
 */
enum class ManeuverType(val needsEarlyNotice: Boolean) {
    NoTurn(false),
    GoStraight(false),
    TurnRight(false),
    TurnSharpRight(true),
    TurnSlightRight(true),
    TurnLeft(false),
    TurnSharpLeft(true),
    TurnSlightLeft(true),
    UTurnLeft(true),
    UTurnRight(true),
    EnterRoundAbout(true),
    LeaveRoundAbout(true),
    StayOnRoundAbout(true),
    StartAtEndOfStreet(false),
    ReachedYourDestination(false),
    ExitHighwayToLeft(true),
    ExitHighwayToRight(true),
    ;

    companion object {
        /** Null for an unknown name; [AnnouncementPolicy] then keeps the preview: when unsure, say more. */
        fun fromCarDirection(name: String?): ManeuverType? = entries.firstOrNull { it.name == name }
    }
}

object AnnouncementPolicy {
    /**
     * @param maneuver type of the manoeuvre announced, null if unknown or not a manoeuvre.
     * @param laneChange true when the lane guidance asks to change lanes before the manoeuvre.
     */
    fun shouldSpeak(
        kind: AnnouncementKind,
        level: AssistanceLevel,
        maneuver: ManeuverType? = null,
        laneChange: Boolean = false,
    ): Boolean = when (level) {
        AssistanceLevel.SILENT -> false

        AssistanceLevel.FULL -> true

        AssistanceLevel.ESSENTIAL -> when (kind) {
            AnnouncementKind.MANEUVER_PREVIEW -> laneChange || maneuver?.needsEarlyNotice ?: true
            AnnouncementKind.RECALCULATING, AnnouncementKind.EV_ARRIVAL_BATTERY, AnnouncementKind.NOTICE -> false
            else -> true
        }
    }

    /**
     * Classifies an Organic Maps French turn notification when the structured turn is not at hand.
     * Distance-prefixed strings and "Puis" chains are previews.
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
