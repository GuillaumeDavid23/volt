package fr.hexoria.volt.ev.nav.junction

/** A strip of road. [half] is its half width between the edge lines, the shoulders come on top. */
@Suppress("LongParameterList")
class SceneRoad(
    val axis: Axis,
    val half: Float,
    val from: Float,
    val to: Float,
    val shoulderLeft: Float,
    val shoulderRight: Float,
    /** 0 when the map does not tell: no lane line, no wheel track. */
    val lanes: Int = 0,
)

/** The painted wedge between the two branches: [left] and [right] are the edges, from the nose on. */
class Gore(val left: FloatArray, val right: FloatArray) {
    val size: Int get() = left.size / 2
}

/** [rank] goes from 0 to 1: the lower levels of quality only draw the first ones. */
internal class SceneTree(val x: Float, val z: Float, val height: Float, val plant: JunctionArt.Plant, val rank: Float)

/** Arrows painted on a lane before the fork. */
class LaneMark(val offset: Float, val ways: Set<LaneWay>)

/** A sign above the road, from [x0] to [x1]. */
@Suppress("LongParameterList")
class SignPanel(
    val x0: Float,
    val x1: Float,
    val exit: String,
    val shields: List<RoadShield>,
    val places: List<String>,
    val motorway: Boolean,
    val arrow: LaneWay,
    val ours: Boolean,
)

/** Everything the painter needs, computed once per junction: nothing here depends on the car or on the theme. */
@Suppress("LongParameterList")
class JunctionScene internal constructor(
    val approach: SceneRoad,
    val branches: List<SceneRoad>,
    val others: List<SceneRoad>,
    /** The middle of our lanes, from far behind the fork to the end of the view. */
    val route: Axis,
    val routeHalf: Float,
    val routeLanes: Int,
    /** Where the lanes start, negative: before, the map does not say that they exist, and no lane is drawn. */
    val lanesFrom: Float,
    /** Where the known road starts, on [approach]: the car is never shown before. */
    val carFirst: Float,
    val routeEnd: Float,
    val split: LaneSplit?,
    val side: ForkSide,
    val gore: Gore?,
    val laneMarks: List<LaneMark>,
    val rails: List<FloatArray>,
    internal val trees: List<SceneTree>,
    val signs: List<SignPanel>,
    val signAt: Float,
) {
    /** True when the lanes come from the map. Otherwise the view shows the roads only. */
    val hasLanes: Boolean get() = split != null

    /**
     * Where the car is drawn at [s], from the middle of our side of the road: there until the lanes start, then in the
     * middle of the one on the right.
     */
    fun markerOffset(s: Float): Float =
        routeHalf * (routeLanes - 1) / routeLanes * smooth(lanesFrom, lanesFrom + CHANGE, s)

    private companion object {
        /** Meters to go from one place to the other. */
        const val CHANGE = 30f
    }
}
