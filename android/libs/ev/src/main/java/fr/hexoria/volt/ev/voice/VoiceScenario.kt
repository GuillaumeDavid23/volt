package fr.hexoria.volt.ev.voice

/**
 * Scripted navigation-voice scenario played from the voice lab, through the real navigation queue, with the
 * driver's current voice settings. It exercises what cannot be seen in unit tests: the audio itself. Each step
 * says what should be heard, so the tester can compare by ear (docs/volt/VOICE_TEST_PROTOCOL.md).
 */
sealed interface ScenarioStep {
    val atMs: Long

    /** Expected result, shown in the lab log. */
    val expect: String

    data class Guidance(override val atMs: Long, val text: String, override val expect: String) : ScenarioStep

    /** Through the policy, like a real EV alert: may be refused (busy, too close, music). */
    data class Announce(override val atMs: Long, val announcement: Announcement, override val expect: String) :
        ScenarioStep

    /** Straight into the queue, skipping the policy, to test pre-emption by an urgent instruction. */
    data class ForceAnnounce(override val atMs: Long, val announcement: Announcement, override val expect: String) :
        ScenarioStep

    data class Recalculation(override val atMs: Long, override val expect: String) : ScenarioStep
}

object VoiceScenario {
    const val DURATION_MS = 26_000L

    val STEPS: List<ScenarioStep> = listOf(
        ScenarioStep.Guidance(0, "Dans 600 mètres, tournez à droite.", "aperçu dit en entier"),
        ScenarioStep.Announce(
            1_000,
            Announcement(AnnouncementKind.EV_CHARGE_STOP, "Arrêt de recharge à Amiens dans 40 kilomètres.", "lab-a"),
            "refusée (voix occupée), rien ne chevauche l'aperçu",
        ),
        ScenarioStep.ForceAnnounce(
            5_000,
            Announcement(
                AnnouncementKind.EV_CHARGE_STOP,
                "Prochain arrêt de recharge : Amiens, borne rapide, dans 40 kilomètres environ.",
                "lab-b",
            ),
            "annonce VE commencée",
        ),
        ScenarioStep.Guidance(6_000, "Tournez à droite.", "coupe l'annonce VE, qui est redite ensuite"),
        ScenarioStep.Guidance(
            13_000,
            "Dans 300 mètres, au rond-point, prenez la deuxième sortie.",
            "aperçu commencé",
        ),
        ScenarioStep.Recalculation(14_000, "recalcul : l'aperçu est coupé et jamais redit"),
        ScenarioStep.Guidance(15_500, "Dans 200 mètres, tournez à gauche sur la D 1001.", "nouvel itinéraire"),
        ScenarioStep.Announce(
            21_000,
            Announcement(
                AnnouncementKind.EV_ARRIVAL_BATTERY,
                "Batterie estimée à l'arrivée : environ 35 pour cent.",
                "lab-c",
            ),
            "dite sans musique ; avec musique, non dite (information seulement)",
        ),
    )
}
