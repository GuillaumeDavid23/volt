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

    /** Null when the data cannot make a scene: the usual guidance stays alone. */
    fun build(data: JunctionData): JunctionScene? {
        val sibling = sibling(data) ?: return null
        val sizes = Sizes.of(data, sibling)
        val points = data.route.points.copyOfRange(0, 2 * data.forkIndex + 2)
        val routeOnly = Axis.of(data.route.points, data.forkIndex, BEHIND, BEYOND)
        val otherOnly =
            Axis.of(points + sibling.points.copyOfRange(2, sibling.points.size), data.forkIndex, BEHIND, BEYOND)
        val toRoute = sizes.routeOffset + sizes.shift
        val toOther = sizes.otherOffset + sizes.shift
        val apart = abs(toRoute - toOther)
        // The road that both branches follow until they part. Each one has its share of it by its own distance to the
        // middle: that way none of them bends at the fork.
        val road = routeOnly.middle(otherOnly, if (apart > 0f) abs(toOther) / apart else 0.5f)
        val before = road.shifted { sizes.shift }
        val route = routeOnly.leaving(road, otherOnly, toRoute, apart)
        val other = otherOnly.leaving(road, routeOnly, toOther, apart)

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
        val main = listOf(ours, theirs, approach)
        val others = data.others.filter {
            it !== sibling && it.points.size >= 4
        }.map { sideRoad(it, main) }
        val roads = listOf(approach, ours, theirs) + others
        return JunctionScene(
            approach = approach,
            branches = listOf(theirs, ours),
            others = others,
            route = route,
            routeHalf = sizes.routeHalf - 0.22f,
            routeLanes = sizes.split?.route ?: 1,
            carFirst = before.start + BEHIND,
            routeEnd = route.end - BEYOND + 30f,
            split = sizes.split,
            side = data.side,
            gore = gore(ours, theirs, right),
            laneMarks = laneMarks(data, sizes),
            rails = rails(roads, setOf(ours, theirs)),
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
    @Suppress("LongParameterList")
    private class Sizes(
        val split: LaneSplit?,
        val half: Float,
        val routeHalf: Float,
        val otherHalf: Float,
        val routeOffset: Float,
        val otherOffset: Float,
        /**
         * The main road goes straight on through the map, and a slip road leaves it: the carriageway before the fork
         * is moved to continue the main road, else both branches would bend at the fork.
         */
        val shift: Float,
    ) {
        companion object {
            fun of(data: JunctionData, sibling: JunctionRoad): Sizes {
                val split = LaneSplit.of(data)
                // Without lanes, widths only tell a slip road from a carriageway: no line is drawn on them.
                val route = split?.route?.toFloat() ?: plainWidth(data.route, sibling)
                val other = split?.other?.toFloat() ?: plainWidth(sibling, data.route)
                val total = split?.total?.toFloat() ?: (route + other)
                val ours = data.side.sign * (total - route) * LANE / 2
                val theirs = -data.side.sign * (total - other) * LANE / 2
                return Sizes(
                    split,
                    total * LANE / 2,
                    route * LANE / 2,
                    other * LANE / 2,
                    ours,
                    theirs,
                    if (data.route.isLink == sibling.isLink) {
                        0f
                    } else if (sibling.isLink) {
                        -ours
                    } else {
                        -theirs
                    },
                )
            }

            private fun plainWidth(road: JunctionRoad, next: JunctionRoad): Float = when {
                road.isLink && !next.isLink -> 1.25f
                !road.isLink && next.isLink -> 2.5f
                else -> 1.8f
            }
        }
    }

    /** A road that leaves or joins somewhere else on the route: it starts from the edge of the road, not its middle. */
    private fun sideRoad(road: JunctionRoad, main: List<SceneRoad>): SceneRoad {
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
        val axis = alongside(line, road.joins, half, main)
        val reach = beforeCrossing(axis, half, road.joins, main)
        val from = if (road.joins) axis.end - reach else axis.start
        return SceneRoad(axis, half, from, if (road.joins) axis.end else axis.start + reach, 0.8f, 1.2f, 0)
    }

    /**
     * The map draws a side road from the middle of the main one, often with a sharp corner. The real one runs along the
     * edge first: from there it slides to its own line.
     */
    private fun alongside(line: Axis, joins: Boolean, half: Float, main: List<SceneRoad>): Axis {
        val way = if (joins) -1f else 1f
        val start = line.at(if (joins) line.end else line.start, Pose())
        val (ours, _, approach) = main
        val beside = if (approach.axis.nearest(start.x, start.z) < 0f) approach else ours
        val route = beside.axis
        val edge = max(0f, beside.half - half)
        val node = route.nearest(start.x, start.z)
        val length = line.end - line.start
        val seen = line.at(if (joins) line.end - min(SLIDE, length) else line.start + min(SLIDE, length), Pose())
        val near = route.at(route.nearest(seen.x, seen.z), Pose())
        val side = if ((seen.x - near.x) * near.tz - (seen.z - near.z) * near.tx > 0f) edge else -edge
        val points = ArrayList<Float>()
        var s = -TAPER
        while (s <= length) {
            val own = line.at(if (joins) line.end - s else line.start + s, Pose())
            val k = smooth(0f, SLIDE, s)
            if (k < 1f) {
                val main = route.at(node + way * s, Pose())
                points += lerp(main.sideX(side), own.x, k)
                points += lerp(main.sideZ(side), own.z, k)
            } else {
                points += own.x
                points += own.z
            }
            s += 2 * Axis.STEP
        }
        if (joins) {
            val back = points.chunked(2).reversed().flatten()
            return Axis.of(back.toFloatArray(), 0)
        }
        return Axis.of(points.toFloatArray(), 0)
    }

    /**
     * How far a side road can be shown. One that comes back over or under the roads of the fork stops beside them: the
     * map does not say here which one is above, and a crossing on the level would be a junction that does not exist.
     */
    private fun beforeCrossing(axis: Axis, half: Float, backwards: Boolean, main: List<SceneRoad>): Float {
        val p = Pose()
        val length = axis.end - axis.start
        var away = false
        var s = 0f
        while (s < length) {
            axis.at(if (backwards) axis.end - s else axis.start + s, p)
            val gap = main.minOf { it.axis.distanceTo(p.x, p.z) - it.half } - half
            if (gap > AWAY) away = true
            if (away && gap < BESIDE) return s
            s += Axis.STEP
        }
        return length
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

    /** Guard rails along the edges, cut where another road passes and on the painted wedge. x, z pairs. */
    private fun rails(roads: List<SceneRoad>, branches: Set<SceneRoad>): List<FloatArray> {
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
                    val cut = roads.any {
                        it !== road && onRoad(listOf(it), x, z, if (it in branches && road in branches) WEDGE else 0.2f)
                    }
                    if (cut) {
                        if (line.size >= 4) res += line.toFloatArray()
                        line.clear()
                    } else {
                        line += x
                        line += z
                    }
                    if (s == road.to) break
                    s = min(road.to, s + 2 * Axis.STEP)
                }
                if (line.size >= 4) res += line.toFloatArray()
            }
        }
        return res
    }

    /**
     * Always the same plants for the same place, in groves with clear fields between them. They dress the view: no tree
     * is presented as a landmark.
     */
    private fun trees(roads: List<SceneRoad>): List<SceneTree> {
        val random = Random(7)
        val res = ArrayList<SceneTree>()
        repeat(TREE_TRIES) {
            val x = (random.nextFloat() - 0.5f) * 300f
            val z = random.nextFloat() * 830f - 460f
            val rank = random.nextFloat()
            val pick = random.nextFloat()
            val size = random.nextFloat()
            val grove = JunctionArt.tile((x + 400f).toInt(), (z + 512f).toInt(), 1024, 23, 5)
            val plant = when {
                pick < 0.3f -> JunctionArt.Plant.BUSH
                pick < 0.62f -> JunctionArt.Plant.OAK
                pick < 0.92f -> JunctionArt.Plant.ASH
                else -> JunctionArt.Plant.POPLAR
            }
            val height = when (plant) {
                JunctionArt.Plant.BUSH -> 1.6f + 1.8f * size
                JunctionArt.Plant.POPLAR -> 10f + 5f * size
                else -> 6f + 5.5f * size
            }
            val margin = if (plant == JunctionArt.Plant.BUSH) 2.5f + height * 0.5f else 6f + height * 0.45f
            if (grove > GROVE && !onRoad(roads, x, z, margin)) res += SceneTree(x, z, height, plant, rank)
        }
        return res
    }

    private const val WEDGE = 3.5f

    /** Meters of a side road beside the main one, then until its own line. */
    private const val TAPER = 40f
    private const val SLIDE = 60f

    /** A side road has left the fork, then is back beside it. */
    private const val AWAY = 12f
    private const val BESIDE = 6f
    private const val TREE_TRIES = 2220
    private const val GROVE = 0.47f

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
