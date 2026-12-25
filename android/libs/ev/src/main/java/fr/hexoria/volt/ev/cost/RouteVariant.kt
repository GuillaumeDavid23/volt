package fr.hexoria.volt.ev.cost

import fr.hexoria.volt.ev.routing.TollInfo

/**
 * One route of the planned result (the active one or an alternative the map shows), as the engine summarises it.
 *
 * @param motorwayKm length on motorways, null when unknown.
 */
data class RouteVariant(val active: Boolean, val facts: RouteFacts, val motorwayKm: Double? = null) {
    /** [TollInfo.Unknown] when the map data says nothing; a few metres are a map artefact, as in [RouteCostQuote]. */
    val toll: TollInfo
        get() = when (val km = facts.tolledKm) {
            null -> TollInfo.Unknown
            else -> if (km > MIN_TOLLED_KM) TollInfo.Tolled(km) else TollInfo.None
        }

    companion object {
        private const val MIN_TOLLED_KM = 0.2
        private const val STRIDE = 5
        private const val M_PER_KM = 1000.0

        /** Reads the flat [active, distM, timeS, tollM, motorwayM] array of the JNI; invalid entries are skipped. */
        @JvmStatic
        fun fromFlat(values: DoubleArray?): List<RouteVariant> {
            if (values == null) return emptyList()
            return (0 until values.size / STRIDE).mapNotNull {
                val o = it * STRIDE
                val (dist, time, toll) = Triple(values[o + 1], values[o + 2], values[o + 3])
                if (!(dist > 0 && time > 0)) return@mapNotNull null
                RouteVariant(values[o] == 1.0, RouteFacts(dist / M_PER_KM, time, km(toll)), km(values[o + 4]))
            }
        }

        private fun km(meters: Double): Double? = meters.takeIf { it.isFinite() && it >= 0 }?.div(M_PER_KM)
    }
}
