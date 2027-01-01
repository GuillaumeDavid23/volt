package fr.hexoria.volt.ev.nav.junction

import fr.hexoria.volt.ev.voice.natural.MiniJson

/**
 * A real junction saved in a file, to look at it again without driving there: see docs/volt/JUNCTION_VIEW.md.
 * Files come from routing_integration_tests (VoltJunctionScenarios), one junction per line.
 */
class JunctionScenario(
    val id: String,
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val data: JunctionData,
) {
    companion object {
        /** @throws IllegalArgumentException when the text is not a scenario. */
        fun parse(json: String): JunctionScenario {
            val o = MiniJson.parseDoubles(json).asObject()
            val data = JunctionData(
                side = if (o.text("side") == "Left") ForkSide.LEFT else ForkSide.RIGHT,
                route = road(o["road"].asObject()),
                forkIndex = o.number("forkIndex").toInt(),
                others = o.list("others").map { road(it.asObject()) },
                lanes = o.list("lanes").map { lane(it.asObject()) },
                lanesBefore = o.number("lanesBefore").toInt(),
                lanesSince = o.number("lanesSince").toFloat(),
            )
            return JunctionScenario(o.text("id"), o.text("title"), o.number("lat"), o.number("lon"), data)
        }

        private fun road(o: Map<*, *>): JunctionRoad {
            val points = o.list("points")
            return JunctionRoad(
                points = FloatArray(points.size) { (points[it] as Double).toFloat() },
                joins = o["joins"] == true,
                isLink = o["link"] == true,
                lanes = o.number("lanes").toInt(),
                label = JunctionLabel(o.text("exit"), o.text("ref"), o.text("destinationRef"), o.text("destination")),
            )
        }

        private fun lane(o: Map<*, *>) = JunctionLane(
            o.list("ways").mapNotNull { way(it as String) }.toSet(),
            way(o.text("taken")),
        )

        /** Null for a lane without arrow. */
        private fun way(name: String): LaneWay? = when {
            name == "None" || name.isEmpty() -> null
            name.contains("Left") -> LaneWay.LEFT
            name.contains("Right") -> LaneWay.RIGHT
            else -> LaneWay.THROUGH
        }

        private fun Any?.asObject(): Map<*, *> = requireNotNull(this as? Map<*, *>) { "not a junction scenario" }
        private fun Map<*, *>.text(key: String) = this[key] as? String ?: ""
        private fun Map<*, *>.number(key: String) = this[key] as? Double ?: 0.0
        private fun Map<*, *>.list(key: String) = this[key] as? List<*> ?: emptyList<Any?>()
    }
}
