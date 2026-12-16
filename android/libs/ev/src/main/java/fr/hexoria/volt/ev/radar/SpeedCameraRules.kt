package fr.hexoria.volt.ev.radar

/** What the law of a country allows a navigation app to say about fixed speed cameras. */
enum class CameraRule {
    /** Only "danger zones" that hide where the camera is (France). */
    DANGER_ZONE_ONLY,

    /** Nothing at all: forbidden, or not verified yet (Guillaume's rule: when in doubt, off). */
    FORBIDDEN,
}

/**
 * Speed camera rules per country. Sources and limits: docs/volt/reviews/pr11-radars.md.
 *
 * - France forbids announcing the precise location of a speed camera (décret n° 2012-3, article R413-15 du
 *   Code de la route); "danger zones" that do not reveal the camera's position are allowed.
 * - Germany and Switzerland forbid any warning.
 * - Every other country is FORBIDDEN until its rule has been checked and written down here: Guillaume asked
 *   (16/12/2026) to switch a feature off wherever the regulation is uncertain.
 *
 * The exact-position mode inherited from Organic Maps is therefore never used by VoltNav.
 * Countries are matched on Organic Maps map ids ("France_Picardy_Somme"), like
 * `routing::AreSpeedCamerasProhibited`.
 */
object SpeedCameraRules {
    private val dangerZoneCountries = listOf(
        // Metropolitan France, Corsica, overseas regions (French Guiana, Southern Islands…).
        "France",
        "Guadeloupe",
        "Martinique",
        "Saint Martin",
        "Saint Barthelemy",
    )

    fun ruleFor(countryId: String): CameraRule =
        if (dangerZoneCountries.any { countryId.startsWith(it) }) CameraRule.DANGER_ZONE_ONLY else CameraRule.FORBIDDEN
}
