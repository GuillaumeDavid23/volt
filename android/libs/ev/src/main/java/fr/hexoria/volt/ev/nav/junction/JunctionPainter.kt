package fr.hexoria.volt.ev.nav.junction

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Draws a [JunctionScene] in perspective, from behind and above the car. The same code draws on the phone, on the car
 * screen and on a computer. It keeps its buffers from one frame to the next: use one painter per view.
 */
class JunctionPainter(private val scene: JunctionScene) {
    private lateinit var out: JunctionCanvas
    private lateinit var theme: JunctionTheme
    private var width = 0f
    private var height = 0f

    // Camera.
    private var camX = 0f
    private var camY = 0f
    private var camZ = 0f
    private var sinYaw = 0f
    private var cosYaw = 1f
    private var sinPitch = 0f
    private var cosPitch = 1f
    private var focal = 1f
    private var centerX = 0f
    private var centerY = 0f
    private var tilt = 1f

    // The polygon being built, in world meters, then clipped, then on the screen.
    private val px = FloatArray(MAX_POINTS)
    private val py = FloatArray(MAX_POINTS)
    private val pz = FloatArray(MAX_POINTS)
    private var count = 0
    private val vx = FloatArray(MAX_POINTS)
    private val vy = FloatArray(MAX_POINTS)
    private val vz = FloatArray(MAX_POINTS)
    private val screen = FloatArray(MAX_POINTS * 4)
    private val a = Pose()
    private val b = Pose()
    private val c = Pose()
    private val spot = FloatArray(3)

    private val uprights = Uprights.of(scene)
    private val order = LongArray(uprights.size)
    private val signPainter = SignPainter()

    /**
     * @param distance meters from the car to the fork, negative once it is passed.
     * @param opening 0 for the flat map seen from above, 1 for the full view.
     * @param phase position of the moving arrows of the route, from 0 to 1.
     */
    @Suppress("LongParameterList")
    fun draw(
        canvas: JunctionCanvas,
        w: Float,
        h: Float,
        colors: JunctionTheme,
        distance: Float,
        opening: Float,
        phase: Float,
    ) {
        out = canvas
        theme = colors
        width = w
        height = h
        val car = (-distance).coerceIn(CAR_FIRST, scene.routeEnd - 60f)
        placeCamera(car, smooth(0f, 1f, opening))

        background()
        roads()
        route(car, phase)
        laneMarks()
        standing(car)
        marker(car)
    }

    // ---- camera ----

    private fun placeCamera(car: Float, open: Float) {
        tilt = open
        val portrait = height >= width
        val up = lerp(64f, if (portrait) 15f else 11f, open)
        val pitch = lerp(1.05f, if (portrait) 0.31f else 0.25f, open)
        scene.route.at(car - lerp(30f, 22f, open), a)
        scene.route.at(car + 30f, b)
        camX = a.x
        camY = up
        camZ = a.z
        val yaw = atan2(b.x - a.x, b.z - a.z) * 0.72f
        sinYaw = sin(yaw)
        cosYaw = cos(yaw)
        sinPitch = sin(pitch)
        cosPitch = cos(pitch)
        focal = if (portrait) min(height * 1.02f, width * 1.3f) else height * 1.25f
        centerX = width / 2
        centerY = height * if (portrait) 0.5f else 0.52f
    }

    /** Screen place of a point, with the pixels of a meter there. False when it is behind the camera. */
    private fun project(x: Float, y: Float, z: Float): Boolean {
        val dx = x - camX
        val dz = z - camZ
        val dy = y - camY
        val right = dx * cosYaw - dz * sinYaw
        val ahead = dx * sinYaw + dz * cosYaw
        val depth = ahead * cosPitch - dy * sinPitch
        if (depth < NEAR) return false
        spot[2] = focal / depth
        spot[0] = centerX + right * spot[2]
        spot[1] = centerY - (dy * cosPitch + ahead * sinPitch) * spot[2]
        return true
    }

    private fun begin() {
        count = 0
    }

    private fun point(x: Float, y: Float, z: Float) {
        px[count] = x
        py[count] = y
        pz[count] = z
        count++
    }

    /** Fills the polygon with a color that is already lit. */
    private fun fill(color: Int) {
        for (i in 0 until count) {
            val dx = px[i] - camX
            val dy = py[i] - camY
            val dz = pz[i] - camZ
            val ahead = dx * sinYaw + dz * cosYaw
            vx[i] = dx * cosYaw - dz * sinYaw
            vy[i] = dy * cosPitch + ahead * sinPitch
            vz[i] = ahead * cosPitch - dy * sinPitch
        }
        var n = 0
        for (i in 0 until count) {
            val j = if (i + 1 == count) 0 else i + 1
            if (vz[i] >= NEAR) n = emit(n, vx[i], vy[i], vz[i])
            if ((vz[i] >= NEAR) != (vz[j] >= NEAR)) {
                val k = (NEAR - vz[i]) / (vz[j] - vz[i])
                n = emit(n, vx[i] + (vx[j] - vx[i]) * k, vy[i] + (vy[j] - vy[i]) * k, NEAR)
            }
        }
        if (n >= 3) out.polygon(screen, n, color)
    }

    private fun emit(n: Int, x: Float, y: Float, z: Float): Int {
        screen[2 * n] = centerX + focal * x / z
        screen[2 * n + 1] = centerY - focal * y / z
        return n + 1
    }

    // ---- light ----

    /** [color] at this place: head lights at night, then haze with the distance. */
    private fun lit(color: Int, x: Float, z: Float, gain: Float = 1f): Int {
        val d = hypot(x - camX, z - camZ)
        val light = gain * if (theme.night) 1f + 0.55f * exp(-d / 38f) * tilt else 1f
        val haze = smooth(80f, FAR, d) * 0.94f * tilt
        return OPAQUE or mixed(scaled(color, light), theme.haze, haze)
    }

    // ---- sky and ground ----

    private fun background() {
        val horizon = centerY - focal * tan(atan2(sinPitch, cosPitch))
        out.verticalGradient(0f, height, OPAQUE or theme.ground, OPAQUE or theme.ground)
        if (horizon > 0f) {
            out.verticalGradient(0f, horizon, OPAQUE or theme.skyTop, OPAQUE or theme.skyLow)
            hills(horizon, height * 0.075f, 2.1f, theme.hillFar)
            hills(horizon, height * 0.042f, 5.3f, theme.hillNear)
        }
        val top = max(0f, horizon)
        val far = OPAQUE or theme.haze
        val near = OPAQUE or theme.ground
        val mid = top + (height - top) * 0.2f
        out.verticalGradient(top, mid, if (tilt > 0.5f) far else near, OPAQUE or mixed(theme.haze, theme.ground, 0.85f))
        out.verticalGradient(mid, height, OPAQUE or mixed(theme.haze, theme.ground, 0.85f), near)
        grass()
    }

    private fun hills(horizon: Float, size: Float, seed: Float, color: Int) {
        val yaw = atan2(sinYaw, cosYaw)
        var n = 0
        for (i in 0..HILL_POINTS) {
            // Wider than the view: its surroundings may show beside it.
            val at = 3f * i / HILL_POINTS - 1f
            val t = at * 5f + yaw * 5f + seed
            val y = 0.45f + 0.3f * sin(t * 1.3f) + 0.17f * sin(t * 3.1f + seed) + 0.08f * sin(t * 7.3f)
            screen[2 * n] = at * width
            screen[2 * n + 1] = horizon - size * y
            n++
        }
        screen[2 * n] = 2 * width
        screen[2 * n + 1] = horizon + 2f
        screen[2 * n + 2] = -width
        screen[2 * n + 3] = horizon + 2f
        out.polygon(screen, n + 2, OPAQUE or color)
    }

    /** Uneven grass: large soft patches, fixed on the ground. */
    private fun grass() {
        val gx = (camX / GRASS).toInt()
        val gz = (camZ / GRASS).toInt()
        for (i in gx - 5..gx + 5) {
            for (j in gz..gz + 9) {
                val n = noise(i, j)
                if (n > 0.62f) continue
                val x = i * GRASS + n * 9f
                val z = j * GRASS + noise(j, i) * 9f
                begin()
                for (k in 0 until 7) {
                    val angle = k * TWO_PI / 7
                    val r = 4.5f + 5f * noise(i * 7 + k, j)
                    point(x + cos(angle) * r * 1.3f, 0f, z + sin(angle) * r)
                }
                fill(lit(if (n < 0.3f) theme.groundPatch else theme.ground, x, z, if (n < 0.3f) 1.04f else 1.03f))
            }
        }
    }

    // ---- roads ----

    /** Calls [quad] for each piece of a strip between two offsets. Pieces get longer with the distance. */
    private inline fun strip(axis: Axis, from: Float, to: Float, step: Float, quad: (Float, Float) -> Unit) {
        var s = max(from, axis.start)
        val end = min(to, axis.end)
        while (s < end - 0.01f) {
            axis.at(s, a)
            val d = hypot(a.x - camX, a.z - camZ)
            val next = min(
                end,
                s + if (d > 140f) {
                    step * 3
                } else if (d > 70f) {
                    step * 2
                } else {
                    step
                },
            )
            if (d < FAR + 20f) {
                // A little further: pieces that only touch show a thin line between them.
                axis.at(next + 0.3f, b)
                quad(s, next)
            }
            s = next
        }
    }

    private fun quad(left: Float, right: Float, color: Int) {
        begin()
        point(a.sideX(left), 0f, a.sideZ(left))
        point(a.sideX(right), 0f, a.sideZ(right))
        point(b.sideX(right), 0f, b.sideZ(right))
        point(b.sideX(left), 0f, b.sideZ(left))
        fill(color)
    }

    @Suppress("LongParameterList")
    private fun band(axis: Axis, left: Float, right: Float, from: Float, to: Float, color: Int, step: Float = 5f) =
        strip(axis, from, to, step) { _, _ -> quad(left, right, lit(color, a.x, a.z)) }

    @Suppress("LongParameterList")
    private fun dashes(axis: Axis, at: Float, half: Float, from: Float, to: Float, on: Float, off: Float, color: Int) {
        var s = (from / (on + off)).toInt() * (on + off)
        if (s < from) s += on + off
        while (s < to) {
            axis.at(s, a)
            axis.at(min(to, s + on), b)
            if (hypot(a.x - camX, a.z - camZ) < FAR) quad(at - half, at + half, lit(color, a.x, a.z))
            s += on + off
        }
    }

    private fun roads() {
        val all = scene.others + scene.branches + scene.approach
        // Each layer goes over the previous one for all roads: where two roads meet, no line crosses the other road.
        for (r in all) {
            band(r.axis, -r.half - r.shoulderLeft, r.half + r.shoulderRight, r.from, r.to, theme.shoulder)
        }
        scene.gore?.let { goreGround(it) }
        for (r in all) {
            band(r.axis, -r.half - LINE, -r.half + LINE, r.from, r.to, theme.line)
            band(r.axis, r.half - LINE, r.half + LINE, r.from, r.to, theme.line)
        }
        for ((i, r) in all.withIndex()) surface(r, i)
        scene.gore?.let { goreMarks(it) }
        lanes()
    }

    private fun surface(r: SceneRoad, index: Int) {
        val inner = r.half - LINE
        strip(r.axis, r.from, r.to, 6f) { s, _ ->
            val tone = 0.975f + 0.05f * noise((s / 6f).toInt(), index)
            quad(-inner, inner, lit(theme.asphalt, a.x, a.z, tone))
        }
        // Wear along the road, and the darker wheel tracks when the lanes are known.
        for (k in 0 until 6) {
            val at = -inner + 2 * inner * noise(k, index + 11)
            if (abs(at) < inner - 0.4f) {
                strip(r.axis, r.from, min(r.to, 90f), 9f) { _, _ ->
                    quad(at, at + 0.16f, lit(theme.asphalt, a.x, a.z, 0.95f + 0.09f * noise(index, k)))
                }
            }
        }
        for (lane in 0 until r.lanes) {
            val left = -r.half + lane * JunctionSceneBuilder.LANE
            for (track in WHEELS) {
                strip(r.axis, r.from, r.to, 9f) { _, _ ->
                    quad(left + track, left + track + 0.55f, lit(theme.asphalt, a.x, a.z, 0.93f))
                }
            }
        }
        grain(r)
    }

    /** The gravel of the asphalt, near the car only: further away it could not be seen. */
    private fun grain(r: SceneRoad) {
        if (tilt < 0.9f) return
        val middle = r.axis.nearest(camX, camZ)
        val first = (max(r.from, middle + 8f) / GRAIN).toInt()
        val last = (min(r.to, middle + 46f) / GRAIN).toInt()
        for (i in first..last) {
            for (k in 0 until 5) {
                val n = noise(i, k)
                val at = (noise(k, i) * 2 - 1f) * (r.half - 0.5f)
                r.axis.at((i + n) * GRAIN, a)
                r.axis.at((i + n) * GRAIN + 0.12f + 0.2f * n, b)
                quad(at, at + 0.05f + 0.06f * n, lit(theme.asphalt, a.x, a.z, if (n > 0.5f) 1.13f else 0.86f))
            }
        }
    }

    private fun lanes() {
        val split = scene.split ?: return
        val lane = JunctionSceneBuilder.LANE
        val border = if (scene.side == ForkSide.RIGHT) split.total - split.route else split.route
        val approach = scene.approach
        for (i in 1 until split.total) {
            val at = -approach.half + i * lane
            // The line between the two directions is thicker and closer: the warning before the lanes part.
            if (i == border) {
                dashes(approach.axis, at, 0.17f, approach.from, 0f, 3f, 3.5f, theme.line)
            } else {
                dashes(approach.axis, at, 0.09f, approach.from, 0f, 3f, 10f, theme.line)
            }
        }
        for (r in scene.branches) {
            for (i in 1 until r.lanes) {
                dashes(r.axis, -r.half + i * lane, 0.09f, 0f, LANES_AFTER, 3f, 10f, theme.line)
            }
        }
    }

    private fun goreGround(g: Gore) {
        for (i in 0 until g.size - 1) {
            begin()
            point(g.left[2 * i], 0f, g.left[2 * i + 1])
            point(g.right[2 * i], 0f, g.right[2 * i + 1])
            point(g.right[2 * i + 2], 0f, g.right[2 * i + 3])
            point(g.left[2 * i + 2], 0f, g.left[2 * i + 3])
            fill(lit(theme.shoulder, g.left[2 * i], g.left[2 * i + 1]))
        }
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
            if (gap > 1.3f) {
                // Unit vector across, then the one that goes back to the car.
                val ux = (rx - lx) / gap
                val uz = (rz - lz) / gap
                val inset = 0.3f
                val point = gap * 0.55f
                val mx = (lx + rx) / 2 + uz * point
                val mz = (lz + rz) / 2 - ux * point
                val tx = -uz * 1.0f
                val tz = ux * 1.0f
                begin()
                point(lx + ux * inset, 0f, lz + uz * inset)
                point(mx, 0f, mz)
                point(rx - ux * inset, 0f, rz - uz * inset)
                point(rx - ux * inset + tx, 0f, rz - uz * inset + tz)
                point(mx + tx, 0f, mz + tz)
                point(lx + ux * inset + tx, 0f, lz + uz * inset + tz)
                fill(lit(theme.line, mx, mz))
            }
            i++
        }
    }

    // ---- the route ----

    private fun route(car: Float, phase: Float) {
        val axis = scene.route
        val half = scene.routeHalf
        val body = mixed(theme.asphalt, theme.route, if (theme.night) 0.8f else 0.92f)
        val end = scene.routeEnd
        band(axis, -half, half, axis.start, end, body, 4f)
        band(axis, -half, -half + 0.2f, axis.start, end, theme.routeEdge, 4f)
        band(axis, half - 0.2f, half, axis.start, end, theme.routeEdge, 4f)
        val lanes = scene.routeLanes
        val lane = 2 * half / lanes
        for (i in 1 until lanes) {
            dashes(axis, -half + i * lane, 0.09f, axis.start, end, 3f, 10f, mixed(body, theme.line, 0.8f))
        }
        val color = mixed(body, theme.chevron, 0.9f)
        var s = ((car - 30f) / CHEVRON).toInt() * CHEVRON + phase * CHEVRON
        while (s < min(end, car + 170f)) {
            val hidden = s > car - 5f && s < car + 4f
            if (!hidden) for (i in 0 until lanes) chevron(axis, s, -half + (i + 0.5f) * lane, color)
            s += CHEVRON
        }
    }

    private fun chevron(axis: Axis, s: Float, at: Float, color: Int) {
        axis.at(s, a)
        axis.at(s + 1.1f, b)
        axis.at(s + 2.7f, c)
        val tipX = c.sideX(at)
        val tipZ = c.sideZ(at)
        axis.at(s + 1.6f, c)
        begin()
        point(a.sideX(at - 0.95f), 0f, a.sideZ(at - 0.95f))
        point(c.sideX(at), 0f, c.sideZ(at))
        point(a.sideX(at + 0.95f), 0f, a.sideZ(at + 0.95f))
        point(b.sideX(at + 0.95f), 0f, b.sideZ(at + 0.95f))
        point(tipX, 0f, tipZ)
        point(b.sideX(at - 0.95f), 0f, b.sideZ(at - 0.95f))
        fill(lit(color, a.x, a.z))
    }

    /** White arrows on the lanes that are not ours. Ours carry the route. */
    private fun laneMarks() {
        for (mark in scene.laneMarks) {
            for (s in MARKS_AT) for (way in mark.ways) arrow(s, mark.offset, way)
        }
    }

    private fun arrow(s: Float, at: Float, way: LaneWay) {
        val shape = if (way == LaneWay.THROUGH) STRAIGHT else BENT
        val side = if (way == LaneWay.LEFT) -1f else 1f
        begin()
        for (i in shape.indices step 2) {
            scene.approach.axis.at(s + shape[i + 1], a)
            val x = at + side * shape[i]
            point(a.sideX(x), 0f, a.sideZ(x))
        }
        fill(lit(theme.line, a.x, a.z))
    }

    private fun marker(car: Float) {
        scene.route.at(car, c)
        if (!project(c.x, 0f, c.z)) return
        out.glow(spot[0], spot[1], 2.7f * spot[2], if (theme.night) 0x66000000 else 0x44000000)
        arrowhead(1f, OPAQUE or 0xFFFFFF, false)
        arrowhead(0.74f, OPAQUE or (if (theme.night) 0x0B66D8 else 0x0B1F44), false)
        arrowhead(0.74f, OPAQUE or (if (theme.night) 0x1E86FF else 0x1D3A70), true)
    }

    private fun arrowhead(size: Float, color: Int, half: Boolean) {
        begin()
        val last = if (half) 3 else 4
        for (i in 0 until last) {
            val x = MARKER[2 * i] * size
            val z = MARKER[2 * i + 1] * size
            point(c.x + c.tz * x + c.tx * z, 0.15f, c.z - c.tx * x + c.tz * z)
        }
        fill(color)
    }

    // ---- what stands up ----

    private fun standing(car: Float) {
        var n = 0
        for (i in 0 until uprights.size) {
            val dx = uprights.x[i] - camX
            val dz = uprights.z[i] - camZ
            val ahead = dx * sinYaw + dz * cosYaw
            if (ahead > 1f && ahead < FAR) order[n++] = ((ahead * 16).toLong() shl 20) or i.toLong()
        }
        order.sort(0, n)
        for (k in n - 1 downTo 0) {
            val i = (order[k] and 0xFFFFF).toInt()
            when (uprights.kind[i]) {
                Uprights.TREE -> tree(scene.trees[uprights.index[i]])
                Uprights.RAIL -> rail(uprights.index[i], uprights.part[i])
                Uprights.NOSE -> nose()
                else -> gantry(car)
            }
        }
    }

    private fun tree(t: SceneTree) {
        if (!project(t.x, 0f, t.z)) return
        val k = spot[2]
        val size = t.height * k
        val x = spot[0]
        val y = spot[1]
        if (x < -size || x > width + size) return
        if (!theme.night) out.ellipse(x + size * 0.22f, y, size * 0.42f, size * 0.07f, 0x2A1C2A1C)
        out.polygon(trunk(x, y, size), 4, lit(theme.post, t.x, t.z, 0.7f))
        val dark = lit(theme.tree, t.x, t.z)
        val mid = lit(mixed(theme.tree, theme.treeLight, 0.5f), t.x, t.z)
        val light = lit(theme.treeLight, t.x, t.z)
        for (i in CROWN.indices step 4) {
            val wobble = 0.9f + 0.2f * noise(t.seed, i)
            val color = if (CROWN[i + 3] > 1.5f) {
                light
            } else if (CROWN[i + 3] > 0.5f) {
                mid
            } else {
                dark
            }
            val r = CROWN[i + 2] * size * wobble
            out.ellipse(x + CROWN[i] * size * wobble, y - CROWN[i + 1] * size, r, r * 0.92f, color)
        }
    }

    private fun trunk(x: Float, y: Float, size: Float): FloatArray {
        val w = size * 0.03f
        screen[0] = x - w
        screen[1] = y
        screen[2] = x + w
        screen[3] = y
        screen[4] = x + w
        screen[5] = y - size * 0.4f
        screen[6] = x - w
        screen[7] = y - size * 0.4f
        return screen
    }

    private fun rail(index: Int, i: Int) {
        val line = scene.rails[index]
        val x0 = line[2 * i]
        val z0 = line[2 * i + 1]
        val x1 = line[2 * i + 2]
        val z1 = line[2 * i + 3]
        val post = lit(theme.post, x0, z0)
        begin()
        point(x0, 0f, z0)
        point(x0, 0.78f, z0)
        point(x0 + 0.14f, 0.78f, z0)
        point(x0 + 0.14f, 0f, z0)
        fill(post)
        plank(x0, z0, x1, z1, 0.46f, 0.86f, lit(theme.rail, x0, z0))
        plank(x0, z0, x1, z1, 0.60f, 0.68f, lit(theme.rail, x0, z0, 0.72f))
        plank(x0, z0, x1, z1, 0.80f, 0.86f, lit(theme.rail, x0, z0, 1.12f))
    }

    @Suppress("LongParameterList")
    private fun plank(x0: Float, z0: Float, x1: Float, z1: Float, low: Float, high: Float, color: Int) {
        begin()
        point(x0, low, z0)
        point(x1, low, z1)
        point(x1, high, z1)
        point(x0, high, z0)
        fill(color)
    }

    /** The green and white marker at the nose of a French fork. */
    private fun nose() {
        val x = uprights.noseX
        val z = uprights.noseZ
        if (!project(x, 0f, z)) return
        val w = 2f * spot[2]
        val h = 1.7f * spot[2]
        val left = spot[0] - w / 2
        val top = spot[1] - h
        val green = lit(0x007A48, x, z)
        val white = lit(0xF6F8FA, x, z)
        out.roundRect(left, top, w, h, w * 0.3f, 0f, green)
        for (i in 0 until 3) {
            val y = top + h * (0.2f + i * 0.26f)
            screen[0] = left + w * 0.06f
            screen[1] = y + w * 0.2f
            screen[2] = left + w / 2
            screen[3] = y
            screen[4] = left + w * 0.94f
            screen[5] = y + w * 0.2f
            screen[6] = screen[4]
            screen[7] = screen[5] + h * 0.12f
            screen[8] = screen[2]
            screen[9] = screen[3] + h * 0.12f
            screen[10] = screen[0]
            screen[11] = screen[7]
            out.polygon(screen, 6, white)
        }
    }

    private fun gantry(car: Float) {
        // Gone before it hides the fork.
        val s = scene.signAt
        if (scene.signs.isEmpty() || s - car < 20f) return
        scene.approach.axis.at(s, c)
        val left = scene.signs.minOf { it.x0 } - 1.2f
        val right = scene.signs.maxOf { it.x1 } + 0.8f
        val steel = lit(theme.concrete, c.x, c.z)
        val shade = lit(theme.concrete, c.x, c.z, 0.75f)
        val postLeft = min(left, -scene.approach.half - scene.approach.shoulderLeft - 1.2f)
        val postRight = max(right, scene.approach.half + scene.approach.shoulderRight + 1.2f)
        beam(postLeft - 0.22f, postLeft + 0.22f, 0f, 8.9f, steel)
        beam(postRight - 0.22f, postRight + 0.22f, 0f, 8.9f, steel)
        beam(postLeft, postRight, 7.2f, 7.45f, shade)
        beam(postLeft, postRight, 8.6f, 8.85f, steel)
        for (sign in scene.signs) panel(sign)
    }

    private fun beam(left: Float, right: Float, low: Float, high: Float, color: Int) {
        begin()
        point(c.sideX(left), low, c.sideZ(left))
        point(c.sideX(right), low, c.sideZ(right))
        point(c.sideX(right), high, c.sideZ(right))
        point(c.sideX(left), high, c.sideZ(left))
        fill(color)
    }

    private fun panel(sign: SignPanel) {
        if (!project(c.sideX(sign.x0), SIGN_TOP, c.sideZ(sign.x0))) return
        val x = spot[0]
        val y = spot[1]
        if (!project(c.sideX(sign.x1), SIGN_TOP, c.sideZ(sign.x1))) return
        val ax = spot[0] - x
        val ay = spot[1] - y
        if (!project(c.sideX(sign.x0), SIGN_LOW, c.sideZ(sign.x0))) return
        val w = (sign.x1 - sign.x0) * SignPainter.UNITS
        val h = (SIGN_TOP - SIGN_LOW) * SignPainter.UNITS
        out.transform(ax / w, ay / w, (spot[0] - x) / h, (spot[1] - y) / h, x, y)
        signPainter.paint(out, sign, w, h, theme.night)
        out.restore()
    }

    private companion object {
        const val OPAQUE = 0xFF shl 24
        const val MAX_POINTS = 48
        const val HILL_POINTS = 80
        const val NEAR = 0.6f
        const val FAR = 300f
        const val CAR_FIRST = -150f
        const val LINE = 0.11f
        const val LANES_AFTER = 130f
        const val CHEVRON = 13f
        const val GRASS = 17f
        const val GRAIN = 0.5f
        const val SIGN_LOW = 6.1f
        const val SIGN_TOP = 9.9f
        const val TWO_PI = (2 * PI).toFloat()
        val WHEELS = floatArrayOf(0.75f, 2.2f)
        val MARKS_AT = floatArrayOf(-118f, -72f, -30f)

        /** Painted arrows, x and along, three times longer than wide as on real roads. */
        val STRAIGHT = floatArrayOf(-0.13f, 0f, -0.13f, 4f, -0.5f, 4f, 0f, 6.4f, 0.5f, 4f, 0.13f, 4f, 0.13f, 0f)
        val BENT = floatArrayOf(
            -0.33f, 0f, -0.33f, 2.6f, 0.23f, 4.6f, -0.05f, 5.1f, 0.95f, 6.2f, 0.98f, 3.1f, 0.62f, 3.8f, -0.07f, 2.1f,
            -0.07f, 0f,
        )
        val MARKER = floatArrayOf(0f, 3f, 1.7f, -2.3f, 0f, -1.25f, -1.7f, -2.3f)

        /** x, height, radius, light: from the back to the front. */
        val CROWN = floatArrayOf(
            0.02f, 0.58f, 0.33f, 0f, -0.2f, 0.45f, 0.22f, 0f, 0.21f, 0.46f, 0.23f, 0f, 0.05f, 0.8f, 0.2f, 0f,
            -0.08f, 0.62f, 0.24f, 1f, -0.18f, 0.5f, 0.13f, 1f, 0.12f, 0.56f, 0.12f, 1f,
            -0.12f, 0.74f, 0.13f, 2f, -0.2f, 0.56f, 0.07f, 2f, 0.03f, 0.66f, 0.07f, 2f,
        )

        fun lerp(from: Float, to: Float, k: Float) = from + (to - from) * k

        fun smooth(from: Float, to: Float, x: Float): Float {
            val k = ((x - from) / (to - from)).coerceIn(0f, 1f)
            return k * k * (3 - 2 * k)
        }

        /** Always the same value between 0 and 1 for the same place. */
        fun noise(x: Int, y: Int): Float {
            var h = x * 374761393 + y * 668265263
            h = (h xor (h ushr 13)) * 1274126177
            return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
        }

        fun mixed(from: Int, to: Int, k: Float): Int {
            fun part(shift: Int): Int {
                val p = (from ushr shift) and 0xFF
                return (p + (((to ushr shift) and 0xFF) - p) * k).toInt().coerceIn(0, 255) shl shift
            }
            return part(16) or part(8) or part(0)
        }

        fun scaled(color: Int, k: Float): Int {
            fun part(shift: Int) = (((color ushr shift) and 0xFF) * k).toInt().coerceIn(0, 255) shl shift
            return part(16) or part(8) or part(0)
        }
    }
}
