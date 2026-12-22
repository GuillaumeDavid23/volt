package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.RouteSegment

/**
 * The part of a route where VoltNav has no station list. A route that crosses a border goes on normally, but « no
 * charger there » and « chargers unknown there » are not the same thing to a driver, and only the second is true.
 *
 * @param km length of the route outside the known countries; [fromKm] where it first leaves them.
 */
data class UnknownArea(val km: Double, val fromKm: Double) {
    companion object {
        /** A shorter stretch (a border village, a tunnel exit) changes nothing to the choice of a stop. */
        private const val MIN_KM = 5.0

        /** The segments to locate: one every [stepKm] or so, by index. */
        fun samples(segments: List<RouteSegment>, stepKm: Double = 2.0): List<Int> {
            var next = 0.0
            var km = 0.0
            return segments.indices.filter { i ->
                val taken = km >= next && segments[i].hasPlace()
                if (taken) next = km + stepKm
                km += segments[i].lengthKm
                taken
            }
        }

        /**
         * @param regions map region of each of [samples] (« France_Picardie_Somme », empty at sea or when not known:
         * the previous one then goes on).
         * @param known countries with a station list, as the region ids start.
         */
        fun of(
            segments: List<RouteSegment>,
            samples: List<Int>,
            regions: List<String>,
            known: Set<String>,
        ): UnknownArea? {
            var km = 0.0
            var unknown = 0.0
            var from: Double? = null
            var outside = false
            var next = 0
            segments.forEachIndexed { i, segment ->
                if (samples.getOrNull(next) == i) {
                    val country = regions.getOrNull(next).orEmpty().substringBefore('_')
                    if (country.isNotEmpty()) outside = country !in known
                    next++
                }
                if (outside) {
                    unknown += segment.lengthKm
                    if (from == null) from = km
                }
                km += segment.lengthKm
            }
            return from?.takeIf { unknown >= MIN_KM }?.let { UnknownArea(unknown, it) }
        }

        private fun RouteSegment.hasPlace() = lat.isFinite() && lon.isFinite()
    }
}
