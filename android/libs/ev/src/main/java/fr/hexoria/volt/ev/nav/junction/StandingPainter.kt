package fr.hexoria.volt.ev.nav.junction

import kotlin.math.max
import kotlin.math.min

/** What stands on the ground, from the furthest to the nearest: plants, guard rails, signs. */
internal class StandingPainter(private val scene: JunctionScene, private val pen: Pen) {
    private val out get() = pen.out
    private lateinit var art: JunctionArt
    private lateinit var theme: JunctionTheme
    private val uprights = Uprights.of(scene)
    private val order = LongArray(uprights.size)
    private val signPainter = SignPainter()
    private val box = FloatArray(4)
    private val c = Pose()

    fun paint(art: JunctionArt, car: Float, tilt: Float) {
        this.art = art
        theme = art.theme
        var n = 0
        for (i in 0 until uprights.size) {
            val ahead = pen.ahead(uprights.x[i], uprights.z[i])
            if (ahead > uprights.reach(i) &&
                ahead < Pen.FAR
            ) {
                order[n++] = ((ahead * 16 + 9999).toLong() shl 20) or i.toLong()
            }
        }
        order.sort(0, n)
        for (k in n - 1 downTo 0) {
            val i = (order[k] and 0xFFFFF).toInt()
            when (uprights.kind[i]) {
                Uprights.TREE -> tree(scene.trees[uprights.index[i]], tilt)
                Uprights.RAIL -> rail(scene.rails[uprights.index[i]], uprights.part[i], tilt)
                Uprights.NOSE -> nose()
                else -> gantry(car)
            }
        }
    }

    /** [color] at this place, in the haze. */
    private fun lit(color: Int, x: Float, z: Float, gain: Float = 1f): Int =
        OPAQUE or mixed(scaled(color, gain), theme.haze, RoadPainter.hazeAt(pen.far(x, z)))

    private fun tree(t: SceneTree, tilt: Float) {
        if (t.rank > art.quality.trees || !pen.project(t.x, 0f, t.z)) return
        val size = t.height * pen.scale
        val x = pen.sx - size / 2
        // Wider than the view: its surroundings may show beside it.
        if (x > 2 * pen.width || x + size < -pen.width) return
        val image = art.trees[t.plant.ordinal].near(size)
        // A few steps of haze are enough, and let the canvas keep one filter for each.
        val haze = (RoadPainter.hazeAt(pen.far(t.x, t.z)) * tilt * HAZE_STEPS + 0.5f).toInt() / HAZE_STEPS
        out.sprite(image, x, pen.sy - size * 0.985f, size, size, see(theme.haze, haze), 1f)
    }

    // ---- guard rails ----

    private fun rail(line: FloatArray, from: Int, tilt: Float) {
        val to = min(line.size / 2 - 1, from + Uprights.RAIL_PART)
        val x = line[2 * from]
        val z = line[2 * from + 1]
        val far = pen.far(x, z)
        val close = art.quality.fine && far < 120f
        if (far < 120f) {
            for (i in from until to) post(line, i)
            pen.paint(lit(theme.steelDark, x, z))
        }
        if (!close) {
            band(line, from, to, 0.45f, 0.8f, theme.steel)
            return
        }
        // The two waves of the steel: each one is lit above and dark below.
        band(line, from, to, 0.45f, 0.8f, theme.steel)
        band(line, from, to, 0.45f, 0.5f, theme.steelDark)
        band(line, from, to, 0.53f, 0.575f, theme.steelLight)
        band(line, from, to, 0.6f, 0.665f, theme.steelDark)
        band(line, from, to, 0.7f, 0.76f, theme.steelLight)
        if (theme.night && tilt > 0.5f) reflector(x, z, far)
    }

    private fun post(line: FloatArray, i: Int) {
        val x = line[2 * i]
        val z = line[2 * i + 1]
        pen.point(x - 0.06f, 0f, z)
        pen.point(x - 0.06f, 0.7f, z)
        pen.point(x + 0.06f, 0.7f, z)
        pen.point(x + 0.06f, 0f, z)
        pen.close()
    }

    @Suppress("LongParameterList")
    private fun band(line: FloatArray, from: Int, to: Int, low: Float, high: Float, color: Int) {
        for (i in from..to) pen.point(line[2 * i], low, line[2 * i + 1])
        for (i in to downTo from) pen.point(line[2 * i], high, line[2 * i + 1])
        pen.close()
        pen.paint(lit(color, line[2 * from], line[2 * from + 1]))
    }

    /** The small reflectors of a rail answer the head lights. */
    private fun reflector(x: Float, z: Float, far: Float) {
        if (!pen.project(x, 0.86f, z)) return
        val size = max(5f, 0.75f * pen.scale)
        out.sprite(art.soft, pen.sx - size / 2, pen.sy - size / 2, size, size, REFLECTOR, 0.9f - far / 190f)
    }

    /** The green and white marker at the nose of a French fork. */
    private fun nose() {
        val x = uprights.noseX
        val z = uprights.noseZ
        if (!pen.project(x, 0f, z)) return
        val w = 2f * pen.scale
        val h = 1.7f * pen.scale
        val left = pen.sx - w / 2
        val top = pen.sy - h
        out.roundRect(left, top, w, h, w * 0.3f, 0f, lit(0x00693E, x, z))
        out.roundRect(left + w * 0.05f, top + h * 0.03f, w * 0.72f, h * 0.94f, w * 0.26f, 0f, lit(0x008A52, x, z))
        for (i in 0 until 3) {
            val y = top + h * (0.2f + i * 0.26f)
            chevronUp(left + w * 0.06f, left + w * 0.94f, y, w * 0.2f, h * 0.12f)
        }
        out.fill(lit(0xF6F8FA, x, z))
        out.clear()
    }

    private val up = FloatArray(12)

    private fun chevronUp(left: Float, right: Float, y: Float, rise: Float, thick: Float) {
        val middle = (left + right) / 2
        up[0] = left
        up[1] = y + rise
        up[2] = middle
        up[3] = y
        up[4] = right
        up[5] = y + rise
        up[6] = right
        up[7] = y + rise + thick
        up[8] = middle
        up[9] = y + thick
        up[10] = left
        up[11] = y + rise + thick
        out.add(up, 6)
    }

    // ---- signs ----

    private fun gantry(car: Float) {
        val s = scene.signAt
        // It fades before it hides the fork.
        val shown = smooth(SIGN_GONE, SIGN_FULL, s - car)
        if (scene.signs.isEmpty() || shown <= 0f) return
        scene.approach.axis.at(s, c)
        val left = min(scene.signs.minOf { it.x0 } - 1.2f, -scene.approach.half - scene.approach.shoulderLeft - 1.2f)
        val right = max(scene.signs.maxOf { it.x1 } + 0.8f, scene.approach.half + scene.approach.shoulderRight + 1.2f)
        if (!bounds(left, right)) return
        out.layer(box[0], box[1], box[2], box[3], shown)
        frame(left, right)
        for (sign in scene.signs) panel(sign)
        out.restore()
    }

    private fun bounds(left: Float, right: Float): Boolean {
        if (!pen.project(c.sideX(left - 1f), SIGN_TOP + 1f, c.sideZ(left - 1f))) return false
        box[0] = pen.sx
        box[1] = pen.sy
        if (!pen.project(c.sideX(right + 1f), -0.3f, c.sideZ(right + 1f))) return false
        box[2] = pen.sx
        box[3] = pen.sy
        if (pen.project(c.sideX(left - 1f), -0.3f, c.sideZ(left - 1f))) box[3] = max(box[3], pen.sy)
        if (pen.project(c.sideX(right + 1f), SIGN_TOP + 1f, c.sideZ(right + 1f))) box[1] = min(box[1], pen.sy)
        return true
    }

    /** Two posts and a beam of steel tubes. */
    private fun frame(left: Float, right: Float) {
        beam(left - 0.2f, left + 0.2f, 0f, 9.2f)
        beam(right - 0.2f, right + 0.2f, 0f, 9.2f)
        beam(left, right, 7.1f, 7.3f)
        beam(left, right, 8.9f, 9.1f)
        val steps = ((right - left) / 2f).toInt().coerceAtLeast(1)
        val wide = (right - left) / steps
        if (art.quality.fine) {
            for (i in 0 until steps) brace(left + i * wide, left + (i + 1) * wide, i % 2 == 0)
        }
        pen.paint(lit(theme.steel, c.x, c.z, 0.85f))
        beam(left + 0.04f, left + 0.2f, 0f, 9.2f)
        beam(right + 0.04f, right + 0.2f, 0f, 9.2f)
        beam(left, right, 7.1f, 7.18f)
        beam(left, right, 8.9f, 8.98f)
        pen.paint(lit(theme.steelDark, c.x, c.z))
    }

    private fun brace(left: Float, right: Float, rises: Boolean) {
        val from = if (rises) 7.3f else 8.9f
        val to = if (rises) 8.9f else 7.3f
        corner(left, from)
        corner(right, to)
        corner(right + 0.12f, to)
        corner(left + 0.12f, from)
        pen.close()
    }

    private fun corner(at: Float, up: Float) = pen.point(c.sideX(at), up, c.sideZ(at))

    private fun beam(left: Float, right: Float, low: Float, high: Float) {
        corner(left, low)
        corner(left, high)
        corner(right, high)
        corner(right, low)
        pen.close()
    }

    private fun panel(sign: SignPanel) {
        if (!pen.project(c.sideX(sign.x0), SIGN_TOP, c.sideZ(sign.x0))) return
        val x = pen.sx
        val y = pen.sy
        if (!pen.project(c.sideX(sign.x1), SIGN_TOP, c.sideZ(sign.x1))) return
        val ax = pen.sx - x
        val ay = pen.sy - y
        if (!pen.project(c.sideX(sign.x0), SIGN_LOW, c.sideZ(sign.x0))) return
        val w = (sign.x1 - sign.x0) * SignPainter.UNITS
        val h = (SIGN_TOP - SIGN_LOW) * SignPainter.UNITS
        out.transform(ax / w, ay / w, (pen.sx - x) / h, (pen.sy - y) / h, x, y)
        signPainter.paint(out, sign, w, h, theme.night)
        out.restore()
    }

    private companion object {
        const val HAZE_STEPS = 12f
        const val SIGN_LOW = 6.1f
        const val SIGN_TOP = 9.9f

        /** Meters from the car to the sign when it starts to fade, and when it is gone. */
        const val SIGN_FULL = 34f
        const val SIGN_GONE = 12f
        const val REFLECTOR = OPAQUE or 0xFFC46B
    }
}
