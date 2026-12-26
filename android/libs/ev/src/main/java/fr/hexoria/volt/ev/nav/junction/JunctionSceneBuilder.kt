package fr.hexoria.volt.ev.nav.junction

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Turns the roads of a fork into a scene. The shape is the one of the map. The map draws a road as one line, and both
 * branches leave from the middle of the carriageway: they are moved to their own lanes at the fork, and come back to
 * their line as soon as the real roads are far enough from each other.
 */
object JunctionSceneBuilder {
    const val LANE = 3.5f
    private const val BEHIND = 90f
    private const val BEYOND = 140f
    private const val SIGN_AT = -45f

    // Shoulders, in meters.
    private const val LEFT = 0.9f
    private const val RIGHT = 2.4f
    private const val INNER = 0.3f
    private const val CORNER = 0.6f

    /** Null when the data cannot make a scene: the usual guidance stays alone. */
    fun build(data: JunctionData): JunctionScene? {
        val sibling = sibling(data) ?: return null
        val sizes = Sizes.of(data, sibling)
        val points = data.route.points.copyOfRange(0, 2 * data.forkIndex + 2)
        val routeOnly = Axis.of(data.route.points, data.forkIndex, BEHIND, BEYOND)
        val otherOnly =
            Axis.of(points + sibling.points.copyOfRange(2, sibling.points.size), data.forkIndex, BEHIND, BEYOND)
        val routeLine = routeOnly.joined(otherOnly)
        val otherLine = otherOnly.joined(routeOnly)
        val before = routeOnly.middle(otherOnly)

        val apart = abs(sizes.routeOffset - sizes.otherOffset)
        val route = routeLine.shifted { sizes.routeOffset * together(routeLine, otherLine, it, apart) }
        val other = otherLine.shifted { sizes.otherOffset * together(otherLine, routeLine, it, apart) }

        val right = data.side == ForkSide.RIGHT
        val approach = SceneRoad(before, sizes.half, before.start, 0.5f, LEFT, RIGHT, sizes.split?.total ?: 0)
        val ours = SceneRoad(
            route,
            sizes.routeHalf,
            0f,
            route.end,
            if (right) INNER else LEFT,
            if (right) RIGHT else INNER,
            sizes.split?.route ?: 0,
        )
        val theirs = SceneRoad(
            other,
            sizes.otherHalf,
            0f,
            other.end,
            if (right) LEFT else INNER,
            if (right) INNER else RIGHT,
            sizes.split?.other ?: 0,
        )
        val others = data.others.filter { it !== sibling && it.points.size >= 4 }.map { sideRoad(it, route, sizes) }
        val roads = listOf(approach, ours, theirs) + others
        return JunctionScene(
            approach = approach,
            branches = listOf(theirs, ours),
            others = others,
            route = route,
            routeHalf = sizes.routeHalf - 0.22f,
            routeLanes = sizes.split?.route ?: 1,
            routeEnd = route.end - BEYOND + 30f,
            split = sizes.split,
            side = data.side,
            gore = gore(ours, theirs, right),
            laneMarks = laneMarks(data, sizes),
            rails = rails(roads),
            trees = trees(roads),
            signs = signs(data, sibling, sizes),
            signAt = SIGN_AT,
        )
    }

    /** The other road of the fork. Null when the data are not those of a fork. */
    private fun sibling(data: JunctionData): JunctionRoad? {
        val points = data.route.points.size / 2
        if (points < 3 || data.forkIndex !in 1..points - 2) return null
        return data.others.firstOrNull { !it.joins && it.points.size >= 4 && startsAtFork(it) }
    }

    private fun startsAtFork(road: JunctionRoad) = hypot(road.points[0], road.points[1]) < 1f

    /** Widths, and the middle of each branch from the middle of the carriageway before the fork. */
    private class Sizes(
        val split: LaneSplit?,
        val half: Float,
        val routeHalf: Float,
        val otherHalf: Float,
        val routeOffset: Float,
        val otherOffset: Float,
    ) {
        companion object {
            fun of(data: JunctionData, sibling: JunctionRoad): Sizes {
                val split = LaneSplit.of(data)
                // Without lanes, widths only tell a slip road from a carriageway: no line is drawn on them.
                val route = split?.route?.toFloat() ?: plainWidth(data.route, sibling)
                val other = split?.other?.toFloat() ?: plainWidth(sibling, data.route)
                val total = split?.total?.toFloat() ?: (route + other)
                val sign = data.side.sign
                return Sizes(
                    split,
                    total * LANE / 2,
                    route * LANE / 2,
                    other * LANE / 2,
                    sign * (total - route) * LANE / 2,
                    -sign * (total - other) * LANE / 2,
                )
            }

            private fun plainWidth(road: JunctionRoad, next: JunctionRoad): Float = when {
                road.isLink && !next.isLink -> 1.25f
                !road.isLink && next.isLink -> 2.5f
                else -> 1.8f
            }
        }
    }

    /** 1 at the fork, 0 once the real roads are [apart] meters from each other: until then the branches touch. */
    private fun together(line: Axis, from: Axis, at: Float, apart: Float): Float {
        if (at <= 0f || apart <= 0f) return 1f
        val p = line.at(at, Pose())
        val real = from.distanceTo(p.x, p.z) / apart
        // The largest of the real distance and of the one of the lanes, without a corner between the two.
        val shown = when {
            real < 1f - CORNER -> 1f
            real > 1f + CORNER -> real
            else -> 1f + (real - 1f + CORNER) * (real - 1f + CORNER) / (4 * CORNER)
        }
        return shown - real
    }

    /** A road that leaves or joins somewhere else on the route: it starts from the edge of the road, not its middle. */
    private fun sideRoad(road: JunctionRoad, route: Axis, sizes: Sizes): SceneRoad {
        val lanes = if (road.lanes in 1..6) road.lanes else 0
        val half = (
            if (lanes > 0) {
                lanes.toFloat()
            } else if (road.isLink) {
                1.25f
            } else {
                2f
            }
            ) * LANE / 2
        val line = Axis.of(road.points, 0, if (road.joins) BEYOND else 0f, if (road.joins) 0f else BEYOND)
        val far = line.at(if (road.joins) line.start else line.end, Pose())
        val near = route.at(route.nearest(far.x, far.z), Pose())
        val right = (far.x - near.x) * near.tz - (far.z - near.z) * near.tx > 0f
        val edge = max(0f, sizes.half - half) * if (right) 1f else -1f
        val axis = line.shifted {
            val p = line.at(it, Pose())
            val d = route.distanceTo(p.x, p.z)
            edge * (1f - d / max(1f, abs(edge))).coerceIn(0f, 1f)
        }
        return SceneRoad(axis, half, axis.start, axis.end, 0.8f, 1.2f, 0)
    }

    private fun gore(ours: SceneRoad, theirs: SceneRoad, oursRight: Boolean): Gore? {
        val left = if (oursRight) theirs else ours
        val right = if (oursRight) ours else theirs
        val a = ArrayList<Float>()
        val b = ArrayList<Float>()
        val l = Pose()
        val r = Pose()
        var s = 0f
        while (s < 200f) {
            left.axis.at(s, l)
            // Facing point: the right branch may be shorter or longer to the same place.
            right.axis.at(right.axis.nearest(l.x, l.z), r)
            val gap = hypot(r.x - l.x, r.z - l.z) - left.half - right.half
            if (gap > GORE_END) break
            if (gap > 0.05f) {
                a += l.sideX(left.half)
                a += l.sideZ(left.half)
                b += r.sideX(-right.half)
                b += r.sideZ(-right.half)
            }
            s += Axis.STEP
        }
        return if (a.size < 4) null else Gore(a.toFloatArray(), b.toFloatArray())
    }

    private const val GORE_END = 5.5f

    private fun laneMarks(data: JunctionData, sizes: Sizes): List<LaneMark> {
        if (sizes.split == null) return emptyList()
        return data.lanes.mapIndexedNotNull { i, lane ->
            if (lane.taken != null) null else LaneMark((i + 0.5f) * LANE - sizes.half, lane.ways)
        }
    }

    private fun onRoad(roads: List<SceneRoad>, x: Float, z: Float, margin: Float): Boolean {
        val p = Pose()
        return roads.any { road ->
            val s = road.axis.nearest(x, z)
            if (s < road.from - Axis.STEP || s > road.to + Axis.STEP) return@any false
            road.axis.at(s, p)
            val isRight = (x - p.x) * p.tz - (z - p.z) * p.tx > 0f
            hypot(p.x - x, p.z - z) < road.half + (if (isRight) road.shoulderRight else road.shoulderLeft) + margin
        }
    }

    /** Guard rails along the outer edges, cut where another road passes. x, z pairs. */
    private fun rails(roads: List<SceneRoad>): List<FloatArray> {
        val res = ArrayList<FloatArray>()
        val p = Pose()
        for (road in roads) {
            for (offset in floatArrayOf(-road.half - road.shoulderLeft - 0.5f, road.half + road.shoulderRight + 0.5f)) {
                val line = ArrayList<Float>()
                var s = road.from
                while (s <= road.to) {
                    road.axis.at(s, p)
                    val x = p.sideX(offset)
                    val z = p.sideZ(offset)
                    if (roads.any { it !== road && onRoad(listOf(it), x, z, 0.35f) }) {
                        if (line.size >= 4) res += line.toFloatArray()
                        line.clear()
                    } else {
                        line += x
                        line += z
                    }
                    s += 2 * Axis.STEP
                }
                if (line.size >= 4) res += line.toFloatArray()
            }
        }
        return res
    }

    /** Always the same trees for the same place. They dress the view: no tree is presented as a landmark. */
    private fun trees(roads: List<SceneRoad>): List<SceneTree> {
        val random = Random(7)
        val res = ArrayList<SceneTree>()
        repeat(TREE_TRIES) {
            val x = (random.nextFloat() - 0.5f) * 240f
            val z = random.nextFloat() * 520f - 190f
            val height = 5f + random.nextFloat() * 5.5f
            val seed = random.nextInt(1000)
            if (!onRoad(roads, x, z, 5f + height * 0.35f)) res += SceneTree(x, z, height, seed)
        }
        return res
    }

    private const val TREE_TRIES = 330

    private fun signs(data: JunctionData, sibling: JunctionRoad, sizes: Sizes): List<SignPanel> {
        fun panel(road: JunctionRoad, offset: Float, half: Float, ours: Boolean): SignPanel? {
            if (road.label.isEmpty) return null
            val toRight = (data.side == ForkSide.RIGHT) == ours
            // The inner edge of the panel stays above its own lanes, the outer one may go past the road.
            val inner = offset + (if (toRight) -half + 0.35f else half - 0.35f)
            val width = min(MAX_SIGN, max(MIN_SIGN, 2 * half - 0.7f))
            val outer = inner + if (toRight) width else -width
            val shields = road.label.shields(2)
            return SignPanel(
                min(inner, outer),
                max(inner, outer),
                road.label.exit,
                shields,
                road.label.destinations(2),
                shields.any { it.kind == RoadShield.Kind.MOTORWAY },
                if (!road.isLink) {
                    LaneWay.THROUGH
                } else if (toRight) {
                    LaneWay.RIGHT
                } else {
                    LaneWay.LEFT
                },
                ours,
            )
        }
        return listOfNotNull(
            panel(sibling, sizes.otherOffset, sizes.otherHalf, false),
            panel(data.route, sizes.routeOffset, sizes.routeHalf, true),
        )
    }

    private const val MIN_SIGN = 5.2f
    private const val MAX_SIGN = 7f
}
