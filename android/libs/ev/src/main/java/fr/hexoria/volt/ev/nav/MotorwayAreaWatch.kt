package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.Geo

/**
 * Which motorway area to show and to say while driving a long trip. An area with something to stop for is shown from
 * [SERVICES_M] and said once; a plain rest area is shown from [REST_M] and never said, as there is one every ten
 * minutes on many motorways. Main thread.
 */
class MotorwayAreaWatch {
    data class Ahead(val area: MotorwayArea, val distanceM: Double)

    /** [say] comes once per area, and may be further than [shown]: a plain rest area before it hides nothing. */
    data class Told(val shown: Ahead?, val say: Ahead?)

    private val said = HashSet<String>()

    /**
     * @param areas the areas a car on the route reaches ([MotorwayAreas.checked]).
     * @param stops (lat, lon) of the stops still ahead: the guidance already tells about an area the car stops at.
     */
    fun update(areas: List<MotorwayArea>, passedM: Double, lengthM: Double, stops: List<Pair<Double, Double>>): Told {
        val near = areas.map { Ahead(it, it.routeM - passedM) }
            .filter { it.distanceM > PASSED_M && it.distanceM <= if (isWorthStopping(it.area)) SERVICES_M else REST_M }
            .filter { lengthM - it.area.routeM >= NEAR_THE_END_M }
            .filterNot { stops.any { (lat, lon) -> it.area.isAt(lat, lon) } }
            .sortedBy { it.distanceM }
        val say = near.firstOrNull { isWorthStopping(it.area) && it.distanceM >= TOO_LATE_M && it.area.id !in said }
        say?.let { said += it.area.id }
        return Told(near.firstOrNull(), say)
    }

    fun reset() = said.clear()

    private fun isWorthStopping(area: MotorwayArea) =
        area.services || AreaOffer.CHARGE in area.offers || AreaOffer.FOOD in area.offers ||
            AreaOffer.FUEL in area.offers

    private fun MotorwayArea.isAt(lat: Double, lon: Double) =
        Geo.distanceKm(this.lat, this.lon, lat, lon) * M_PER_KM <= reachM + STOP_MARGIN_M

    companion object {
        const val SERVICES_M = 10_000.0
        const val REST_M = 5_000.0

        /** Closer, the slip road is there and its own signs say it all. */
        const val TOO_LATE_M = 2_000.0

        /** The slip road leaves about this far before the middle of the area. */
        const val PASSED_M = 400.0

        /** So close to the destination or the end of the trip, nobody stops. */
        const val NEAR_THE_END_M = 20_000.0
        private const val STOP_MARGIN_M = 200.0
        private const val M_PER_KM = 1000.0
    }
}
