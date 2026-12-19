package fr.hexoria.volt.ev.ui

/**
 * The trip's energy signature (Alpha 4.5): departure, charging stops and arrival placed along one line, in the order
 * and at the distance they are driven. Shared by preparation, the timeline and guidance so the driver sees the same
 * drawing everywhere.
 *
 * A trip without charging stops has no strip ([of] returns null): a 15 km drive shows one line of text instead.
 *
 * @param progress share of the trip already driven, null before departure.
 */
data class EnergyStrip(val nodes: List<Node>, val progress: Double?) {
    enum class Kind { START, CHARGE, END }

    /** @param fraction position along the trip, 0 at departure and 1 at arrival. */
    data class Node(val kind: Kind, val fraction: Double)

    val chargeCount: Int get() = nodes.count { it.kind == Kind.CHARGE }

    companion object {
        /**
         * Stops this close (share of the strip) are spread apart so their markers never overlap; they keep their
         * order. The drawing stays a diagram, distances are written next to it.
         */
        const val MIN_GAP = 0.06

        /**
         * @param totalKm route length, departure to arrival.
         * @param chargeKms distance from departure of each charging stop.
         * @param travelledKm distance already driven during guidance, null before departure.
         */
        fun of(totalKm: Double, chargeKms: List<Double>, travelledKm: Double? = null): EnergyStrip? {
            if (totalKm <= 0.0 || chargeKms.isEmpty()) return null
            val raw = chargeKms.map { (it / totalKm).coerceIn(0.0, 1.0) }.sorted()
            val spread = spread(raw)
            val nodes = buildList {
                add(Node(Kind.START, 0.0))
                spread.forEach { add(Node(Kind.CHARGE, it)) }
                add(Node(Kind.END, 1.0))
            }
            val progress = travelledKm?.let { (it / totalKm).coerceIn(0.0, 1.0) }
            return EnergyStrip(nodes, progress)
        }

        /** Keeps [MIN_GAP] between neighbours and from both ends, as long as the stops fit at all. */
        internal fun spread(sorted: List<Double>): List<Double> {
            val n = sorted.size
            val gap = minOf(MIN_GAP, 1.0 / (n + 1))
            val out = sorted.toMutableList()
            for (i in out.indices) {
                val min = (if (i == 0) 0.0 else out[i - 1]) + gap
                out[i] = maxOf(out[i], min)
            }
            for (i in out.indices.reversed()) {
                val max = (if (i == n - 1) 1.0 else out[i + 1]) - gap
                out[i] = minOf(out[i], max)
            }
            return out
        }
    }
}
