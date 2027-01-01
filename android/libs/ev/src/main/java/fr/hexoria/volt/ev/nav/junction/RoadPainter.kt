package fr.hexoria.volt.ev.nav.junction

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What lies on the ground: grass, roads, paint, shadows and the route. Then the haze and the lights over it all. */
internal class RoadPainter(private val scene: JunctionScene, private val pen: Pen) {
    private val out get() = pen.out
    private lateinit var art: JunctionArt
    private lateinit var theme: JunctionTheme
    private val roads = scene.others + scene.branches + scene.approach
    private val a = Pose()
    private val b = Pose()
    private val c = Pose()

    fun paint(art: JunctionArt, car: Float, tilt: Float, phase: Float) {
        this.art = art
        theme = art.theme
        ground()
        surfaces()
        lines()
        route(car, phase)
        laneMarks()
        if (art.quality.fine) shadows()
        haze(tilt)
        if (theme.night) headlights(car, tilt)
    }

    private fun ground() {
        val top = (pen.horizon.toInt() - 1f).coerceAtLeast(0f)
        out.verticalGradient(top, pen.height, OPAQUE or theme.ground, OPAQUE or theme.ground)
        val grass = art.grass ?: return
        screen()
        // Twice the same image: large patches, then the grass itself.
        pen.material(grass, JunctionArt.GRASS * 7.3f, 0.5f)
        pen.material(grass, JunctionArt.GRASS, 0.62f)
        out.clear()
    }

    private val corners = FloatArray(8)

    private fun screen() {
        val top = pen.horizon.coerceAtLeast(0f)
        // Wider than the view: its surroundings may show beside it.
        corners[0] = -pen.width
        corners[1] = top
        corners[2] = 2 * pen.width
        corners[3] = top
        corners[4] = 2 * pen.width
        corners[5] = pen.height
        corners[6] = -pen.width
        corners[7] = pen.height
        out.add(corners, 4)
    }

    private inline fun each(shape: (SceneRoad) -> Unit) {
        for (i in roads.indices) shape(roads[i])
    }

    private fun surfaces() {
        // Each layer goes over the previous one for all roads: where two roads meet, no line crosses the other road.
        if (art.quality.fine) {
            each { r ->
                pen.strip(r.axis, -r.half - r.shoulderLeft - 0.7f, r.half + r.shoulderRight + 0.7f, r.from, r.to)
            }
            pen.paint(see(mixed(theme.ground, theme.trunk, 0.55f), 0.75f))
        }
        each { r -> pen.strip(r.axis, -r.half - r.shoulderLeft, r.half + r.shoulderRight, r.from, r.to) }
        scene.gore?.let { goreGround(it) }
        out.fill(OPAQUE or theme.shoulder)
        art.asphalt?.let { pen.material(it, JunctionArt.ASPHALT, 0.5f) }
        out.clear()

        each { r ->
            pen.strip(r.axis, -r.half - LINE, -r.half + LINE, r.from, r.to)
            // A French motorway has a broken line on its hard shoulder.
            if (r === scene.approach) {
                pen.dashes(r.axis, r.half, LINE, r.from, -30f, 38f, 52f)
                pen.strip(r.axis, r.half - LINE, r.half + LINE, -30f, r.to)
            } else {
                pen.strip(r.axis, r.half - LINE, r.half + LINE, r.from, r.to)
            }
        }
        pen.paint(OPAQUE or theme.line)

        each { r -> pen.strip(r.axis, -r.half + LINE, r.half - LINE, r.from, r.to) }
        out.fill(OPAQUE or theme.asphalt)
        art.asphalt?.let { pen.material(it, JunctionArt.ASPHALT, 0.6f) }
        out.clear()
        if (art.quality != JunctionQuality.LOW) wear()
    }

    /** Darker where the wheels pass, twice for a soft edge, and the joint of the asphalt between two lanes. */
    private fun wear() {
        for (wide in WEAR) {
            each { r ->
                val from = max(r.from, scene.lanesFrom)
                for (lane in 0 until r.lanes) {
                    val left = -r.half + lane * JunctionSceneBuilder.LANE
                    for (track in WHEELS) pen.strip(r.axis, left + track - wide, left + track + wide, from, r.to)
                }
            }
            pen.paint(see(0, if (theme.night) 0.12f else 0.055f))
        }
    }

    private fun lines() {
        scene.gore?.let { goreMarks(it) }
        val split = scene.split
        if (split != null) {
            val lane = JunctionSceneBuilder.LANE
            val border = if (scene.side == ForkSide.RIGHT) split.total - split.route else split.route
            val approach = scene.approach
            val from = max(approach.from, scene.lanesFrom)
            for (i in 1 until split.total) {
                val at = -approach.half + i * lane
                // The line between the two directions is thicker and closer: the warning before the lanes part.
                if (i == border) {
                    pen.dashes(approach.axis, at, 0.17f, from, 0f, 3f, 6.5f)
                } else {
                    pen.dashes(approach.axis, at, 0.09f, from, 0f, 3f, 13f)
                }
            }
            for (r in scene.branches) {
                for (i in 1 until r.lanes) {
                    pen.dashes(r.axis, -r.half + i * lane, 0.09f, 0f, LANES_AFTER, 3f, 13f)
                }
            }
        }
        pen.paint(OPAQUE or theme.line)
    }

    private fun goreGround(g: Gore) {
        for (i in 0 until g.size) pen.point(g.left[2 * i], 0f, g.left[2 * i + 1])
        for (i in g.size - 1 downTo 0) pen.point(g.right[2 * i], 0f, g.right[2 * i + 1])
        pen.close()
    }

    /** White chevrons, pointing to the coming traffic. */
    private fun goreMarks(g: Gore) {
        var i = 2
        while (i < g.size) {
            val lx = g.left[2 * i]
            val lz = g.left[2 * i + 1]
            val rx = g.right[2 * i]
            val rz = g.right[2 * i + 1]
            val gap = hypot(rx - lx, rz - lz)
            if (gap > 2f) goreMark(lx, lz, (rx - lx) / gap, (rz - lz) / gap, gap)
            i += 2
        }
    }

    /** [ux], [uz] is the unit vector across: turned, it goes back to the car. */
    private fun goreMark(lx: Float, lz: Float, ux: Float, uz: Float, gap: Float) {
        val inset = 0.3f
        val mx = lx + ux * gap / 2 + uz * gap * 0.55f
        val mz = lz + uz * gap / 2 - ux * gap * 0.55f
        val far = gap - inset
        pen.point(lx + ux * inset, 0f, lz + uz * inset)
        pen.point(mx, 0f, mz)
        pen.point(lx + ux * far, 0f, lz + uz * far)
        pen.point(lx + ux * far - uz, 0f, lz + uz * far + ux)
        pen.point(mx - uz, 0f, mz + ux)
        pen.point(lx + ux * inset - uz, 0f, lz + uz * inset + ux)
        pen.close()
    }

    // ---- the route ----

    /** All the lanes that lead there get the same color: any of them is right. */
    private fun route(car: Float, phase: Float) {
        val axis = scene.route
        val half = scene.routeHalf
        val end = scene.routeEnd
        val lanes = scene.routeLanes
        val lane = 2 * half / lanes
        val lanesFrom = max(axis.start, scene.lanesFrom)
        // The asphalt still shows through.
        pen.strip(axis, -half, half, axis.start, end)
        out.fill(see(theme.route, if (theme.night) 0.82f else 0.9f))
        art.asphalt?.let { pen.material(it, JunctionArt.ASPHALT, 0.26f) }
        out.clear()
        if (art.quality.fine) {
            // Lighter in the middle of each lane.
            for (i in 0 until lanes) {
                val at = -half + (i + 0.5f) * lane
                pen.strip(axis, at - lane * 0.3f, at + lane * 0.3f, lanesFrom, end)
            }
            pen.paint(see(0xFFFFFF, 0.07f))
        }
        pen.strip(axis, -half, -half + EDGE, axis.start, end)
        pen.strip(axis, half - EDGE, half, axis.start, end)
        pen.paint(OPAQUE or theme.routeEdge)
        for (i in 1 until lanes) pen.dashes(axis, -half + i * lane, 0.09f, lanesFrom, end, 3f, 13f)
        pen.paint(see(theme.line, 0.85f))

        val mine = scene.markerOffset(car)
        var s = ((car - 30f) / CHEVRON).toInt() * CHEVRON + phase * CHEVRON
        while (s < min(end, car + 170f)) {
            val rows = if (s < lanesFrom) 1 else lanes
            for (i in 0 until rows) {
                val at = -half + (2 * i + 1) * half / rows
                val hidden = s > car - 6f && s < car + 4f && kotlin.math.abs(at - mine) < 1f
                if (!hidden) chevron(axis, s, at)
            }
            s += CHEVRON
        }
        pen.paint(see(theme.chevron, 0.92f))
    }

    private fun chevron(axis: Axis, s: Float, at: Float) {
        axis.at(s, a)
        axis.at(s + 1.1f, b)
        axis.at(s + 1.6f, c)
        pen.point(a.sideX(at - CHEVRON_HALF), 0f, a.sideZ(at - CHEVRON_HALF))
        pen.point(c.sideX(at), 0f, c.sideZ(at))
        pen.point(a.sideX(at + CHEVRON_HALF), 0f, a.sideZ(at + CHEVRON_HALF))
        pen.point(b.sideX(at + CHEVRON_HALF), 0f, b.sideZ(at + CHEVRON_HALF))
        axis.at(s + 2.7f, c)
        pen.point(c.sideX(at), 0f, c.sideZ(at))
        pen.point(b.sideX(at - CHEVRON_HALF), 0f, b.sideZ(at - CHEVRON_HALF))
        pen.close()
    }

    /** White arrows on the lanes that are not ours. Ours carry the route. */
    private fun laneMarks() {
        for (mark in scene.laneMarks) {
            for (s in MARKS_AT) if (s > scene.lanesFrom) for (way in mark.ways) arrow(s, mark.offset, way)
        }
        pen.paint(see(theme.line, 0.95f))
    }

    private fun arrow(s: Float, at: Float, way: LaneWay) {
        val shape = if (way == LaneWay.THROUGH) STRAIGHT else BENT
        val side = if (way == LaneWay.LEFT) -1f else 1f
        for (i in shape.indices step 2) {
            scene.approach.axis.at(s + shape[i + 1], a)
            val x = at + side * shape[i]
            pen.point(a.sideX(x), 0f, a.sideZ(x))
        }
        pen.close()
    }

    // ---- light ----

    /** The sun is on the left, behind: shadows go to the right, away from us. */
    private fun shadows() {
        val strong = if (theme.night) 0.25f else 0.34f
        for (t in scene.trees) {
            val ahead = pen.ahead(t.x, t.z)
            if (ahead < 5f || ahead > 170f || t.rank > art.quality.trees) continue
            val wide = t.height * t.plant.width * 2
            pen.pool(art.soft, t.x + wide * 0.4f, t.z + wide * 0.12f, wide * 2.1f, wide * 1.2f, 0x0C160C, strong * 1.4f)
        }
        for (line in scene.rails) railShadow(line)
        pen.paint(see(0x0A100C, strong * 0.8f))
    }

    private fun railShadow(line: FloatArray) {
        for (i in 0 until line.size / 2 - 1) {
            val x0 = line[2 * i]
            val z0 = line[2 * i + 1]
            if (pen.far(x0, z0) > 110f) continue
            val x1 = line[2 * i + 2]
            val z1 = line[2 * i + 3]
            pen.point(x0, 0f, z0)
            pen.point(x1, 0f, z1)
            pen.point(x1 + 0.45f, 0f, z1)
            pen.point(x0 + 0.45f, 0f, z0)
            pen.close()
        }
    }

    private fun haze(tilt: Float) {
        var from = pen.height
        var before = see(theme.haze, 0f)
        for (d in HAZE) {
            val line = pen.groundLine(d).coerceIn(-1f, from).toInt().toFloat()
            val color = see(theme.haze, hazeAt(d) * tilt)
            out.verticalGradient(line, from, color, before)
            from = line
            before = color
        }
        val top = pen.horizon.toInt() - 1f
        if (from > top) out.verticalGradient(top, from, before, before)
    }

    private fun headlights(car: Float, tilt: Float) {
        val light = tilt * 0.3f
        val mine = scene.markerOffset(car)
        scene.route.at(car + 16f, a)
        pen.pool(art.soft, a.sideX(mine), a.sideZ(mine), 13f, 44f, BEAM, light)
        scene.route.at(car + 30f, a)
        pen.pool(art.soft, a.sideX(mine), a.sideZ(mine), 26f, 90f, BEAM, light * 0.6f)
    }

    companion object {
        private const val LINE = 0.115f
        private const val EDGE = 0.17f
        private const val LANES_AFTER = 130f
        private const val CHEVRON = 13f
        private const val CHEVRON_HALF = 0.95f
        private const val BEAM = 0xF1F3F6
        private val HAZE = floatArrayOf(75f, 110f, 150f, 200f, 260f, 340f, 600f)
        private val WHEELS = floatArrayOf(0.95f, 2.55f)
        private val WEAR = floatArrayOf(0.42f, 0.26f)
        private val MARKS_AT = floatArrayOf(-405f, -335f, -262f, -190f, -118f, -72f, -30f)

        fun hazeAt(d: Float) = smooth(70f, Pen.FAR + 60f, d) * 0.8f

        /** Painted arrows, x and along, three times longer than wide as on real roads. */
        private val STRAIGHT = floatArrayOf(-0.13f, 0f, -0.13f, 4f, -0.5f, 4f, 0f, 6.4f, 0.5f, 4f, 0.13f, 4f, 0.13f, 0f)
        private val BENT = floatArrayOf(
            -0.33f, 0f, -0.33f, 2.6f, 0.23f, 4.6f, -0.05f, 5.1f, 0.95f, 6.2f, 0.98f, 3.1f, 0.62f, 3.8f, -0.07f, 2.1f,
            -0.07f, 0f,
        )
    }
}
