package fr.hexoria.volt.ev.trip

/**
 * Which way a proposed route goes, as the map says it, so the driver recognises roads they like: « Par N 25 et D 929 ».
 *
 * @param roads at most two, in driving order; empty when the map names none.
 * @param motorwayKm null when unknown.
 */
data class RouteWay(val roads: List<String>, val motorwayKm: Double?) {
    /** How much of the route is motorway, said only when it sets the routes apart. */
    enum class Motorway { NONE, MOSTLY }

    companion object {
        /** Less than this is a map artefact or a short link, not a motorway drive. */
        private const val NO_MOTORWAY_KM = 0.5

        /** A motorway drive worth telling from a route without any. */
        private const val MOTORWAY_KM = 5.0
        private const val MOSTLY_SHARE = 0.6
        private const val LITTLE_SHARE = 0.4

        /** Motorway trait of a route of [km] against the [others], each given as its way and length. */
        fun motorway(way: RouteWay?, km: Double, others: List<Pair<RouteWay?, Double>>): Motorway? {
            val mine = way?.motorwayKm ?: return null
            if (km <= 0) return null
            val known = others.mapNotNull { (w, length) -> w?.motorwayKm?.takeIf { length > 0 }?.let { it to length } }
            return when {
                mine < NO_MOTORWAY_KM && known.any { it.first >= MOTORWAY_KM } -> Motorway.NONE

                mine >= MOTORWAY_KM && mine / km >= MOSTLY_SHARE &&
                    known.any { it.first / it.second <= LITTLE_SHARE } -> Motorway.MOSTLY

                else -> null
            }
        }
    }
}
