package fr.hexoria.volt.ev.trip

/** Which points of a planned trip no map of VoltNav covers, to tell the driver what to change. */
enum class PointsWithoutMap {
    POSITION,
    START,
    STOP,
    FINISH,
    SEVERAL,
    ;

    companion object {
        /**
         * [regions]: for each point in route order, the region of the maps it is in, empty when there is none (the
         * engine's own answer, the one it refuses the route on). Null when every point has a region.
         */
        @JvmStatic
        fun of(regions: List<String>, startIsPosition: Boolean): PointsWithoutMap? {
            val bare = regions.indices.filter { regions[it].isEmpty() }
            return when {
                bare.isEmpty() -> null
                bare.size > 1 -> SEVERAL
                bare.single() == 0 -> if (startIsPosition) POSITION else START
                bare.single() == regions.lastIndex -> FINISH
                else -> STOP
            }
        }
    }
}
