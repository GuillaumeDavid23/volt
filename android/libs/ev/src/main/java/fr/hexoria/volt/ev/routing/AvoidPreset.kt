package fr.hexoria.volt.ev.routing

/**
 * Ready-made zones to avoid (cahier 6.1, 2.10): « Éviter Paris » and « Éviter les grandes villes ». Avoided, never
 * forbidden (strict = false), and ignored by the router for a journey that starts, stops or ends inside
 * ([AvoidZone.skipWhenInside]). Their ids start with [idPrefix] so the screen keeps them apart from the driver's own
 * zones in volt_avoid_areas.json.
 *
 * Centres are the usual city centres; radii are ESTIMATES of each built-up core (Paris: within the A86, about
 * 12 km), not measured boundaries, and they are capped at [AvoidAreasFile.MAX_RADIUS_M].
 */
enum class AvoidPreset(val idPrefix: String, private val cities: List<City>) {
    PARIS("preset:paris:", listOf(City("Paris", 48.8566, 2.3522, 12_000.0))),
    BIG_CITIES(
        "preset:cities:",
        listOf(
            City("Paris", 48.8566, 2.3522, 12_000.0),
            City("Lyon", 45.7640, 4.8357, 8_000.0),
            City("Marseille", 43.2965, 5.3698, 8_000.0),
            City("Toulouse", 43.6047, 1.4442, 7_000.0),
            City("Lille", 50.6292, 3.0573, 7_000.0),
            City("Bordeaux", 44.8378, -0.5792, 7_000.0),
            City("Nice", 43.7102, 7.2620, 5_000.0),
            City("Nantes", 47.2184, -1.5536, 6_000.0),
            City("Strasbourg", 48.5734, 7.7521, 5_000.0),
            City("Montpellier", 43.6108, 3.8767, 5_000.0),
            City("Rennes", 48.1173, -1.6778, 5_000.0),
            City("Grenoble", 45.1885, 5.7245, 5_000.0),
        ),
    ),
    ;

    /** The zones of this preset, with fixed ids ([idPrefix] + index) so writing them again changes nothing. */
    val zones: List<AvoidZone>
        get() = cities.mapIndexed { i, c ->
            AvoidZone(
                id = "$idPrefix$i",
                name = c.name,
                lat = c.lat,
                lon = c.lon,
                radiusM = c.radiusM,
                strict = false,
                skipWhenInside = true,
            )
        }

    private data class City(val name: String, val lat: Double, val lon: Double, val radiusM: Double)

    companion object {
        /** True for a zone written by a preset, whichever. */
        fun isPreset(zone: AvoidZone): Boolean = entries.any { zone.id.startsWith(it.idPrefix) }

        /**
         * [current] with the zones of [enabled] presets and no other preset zone: the driver's zones are kept as they
         * are, in their order, followed by the preset ones. A city in both presets is written twice: the router takes
         * the strictest factor of overlapping zones, so the route is the same.
         */
        fun apply(current: List<AvoidZone>, enabled: Set<AvoidPreset>): List<AvoidZone> =
            current.filterNot(::isPreset) + entries.filter { it in enabled }.flatMap { it.zones }

        /** The presets whose zones are all in [current]. */
        fun enabledIn(current: List<AvoidZone>): Set<AvoidPreset> {
            val ids = current.map { it.id }.toSet()
            return entries.filter { p -> p.zones.all { it.id in ids } }.toSet()
        }
    }
}
