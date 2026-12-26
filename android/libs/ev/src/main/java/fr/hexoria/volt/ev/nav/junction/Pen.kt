package fr.hexoria.volt.ev.nav.junction

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The camera, and shapes given in meters. The shapes go to the current path of the canvas, cut in front of the camera.
 * Its buffers are kept from one frame to the next.
 */
internal class Pen {
    lateinit var out: JunctionCanvas
    var width = 0f
        private set
    var height = 0f
        private set

    var camX = 0f
        private set
    var camZ = 0f
        private set
    private var camY = 0f
    private var sinYaw = 0f
    private var cosYaw = 1f
    private var sinPitch = 0f
    private var cosPitch = 1f
    private var focal = 1f
    private var centerX = 0f
    private var centerY = 0f

    var yaw = 0f
        private set
    var horizon = 0f
        private set

    // Results of [project].
    var sx = 0f
        private set
    var sy = 0f
        private set
    var scale = 0f
        private set

    private val px = FloatArray(MAX_POINTS)
    private val py = FloatArray(MAX_POINTS)
    private val pz = FloatArray(MAX_POINTS)
    private var count = 0
    private val screen = FloatArray(MAX_POINTS * 4)
    private var written = 0
    private val matrix = FloatArray(9)
    private val a = Pose()
    private val b = Pose()

    fun size(canvas: JunctionCanvas, w: Float, h: Float) {
        out = canvas
        width = w
        height = h
    }

    @Suppress("LongParameterList")
    fun look(x: Float, y: Float, z: Float, yaw: Float, pitch: Float, focal: Float, centerY: Float) {
        camX = x
        camY = y
        camZ = z
        this.yaw = yaw
        sinYaw = sin(yaw)
        cosYaw = cos(yaw)
        sinPitch = sin(pitch)
        cosPitch = cos(pitch)
        this.focal = focal
        this.centerY = centerY
        centerX = width / 2
        horizon = centerY - focal * tan(pitch)
    }

    /** Pixels between two directions that are [angle] apart. */
    fun across(angle: Float) = angle * focal

    fun ahead(x: Float, z: Float) = (x - camX) * sinYaw + (z - camZ) * cosYaw

    fun far(x: Float, z: Float): Float {
        val dx = x - camX
        val dz = z - camZ
        return sqrt(dx * dx + dz * dz)
    }

    /** Line of the screen where the flat ground is [d] meters from the camera. */
    fun groundLine(d: Float): Float {
        val ahead = max(0f, d * d - camY * camY)
        val ground = sqrt(ahead)
        val depth = max(NEAR, ground * cosPitch + camY * sinPitch)
        return centerY - focal * (ground * sinPitch - camY * cosPitch) / depth
    }

    /** False when the point is behind the camera. */
    fun project(x: Float, y: Float, z: Float): Boolean {
        val dx = x - camX
        val dz = z - camZ
        val dy = y - camY
        val ahead = dx * sinYaw + dz * cosYaw
        val depth = ahead * cosPitch - dy * sinPitch
        if (depth < NEAR) return false
        scale = focal / depth
        sx = centerX + (dx * cosYaw - dz * sinYaw) * scale
        sy = centerY - (dy * cosPitch + ahead * sinPitch) * scale
        return true
    }

    // ---- shapes ----

    fun point(x: Float, y: Float, z: Float) {
        if (count == MAX_POINTS) return
        px[count] = x
        py[count] = y
        pz[count] = z
        count++
    }

    fun close() {
        written = 0
        var before = count - 1
        for (i in 0 until count) {
            cut(before, i)
            before = i
        }
        count = 0
        if (written >= 3) out.add(screen, written)
    }

    /** The edge between two points, as far as it is in front of the camera. */
    private fun cut(i: Int, j: Int) {
        val di = depth(i)
        val dj = depth(j)
        if ((di >= NEAR) != (dj >= NEAR)) {
            val k = (NEAR - di) / (dj - di)
            emit(lerp(px[i], px[j], k), lerp(py[i], py[j], k), lerp(pz[i], pz[j], k), NEAR)
        }
        if (dj >= NEAR) emit(px[j], py[j], pz[j], dj)
    }

    private fun depth(i: Int) =
        ((px[i] - camX) * sinYaw + (pz[i] - camZ) * cosYaw) * cosPitch - (py[i] - camY) * sinPitch

    private fun emit(x: Float, y: Float, z: Float, depth: Float) {
        val dx = x - camX
        val dz = z - camZ
        val up = (y - camY) * cosPitch + (dx * sinYaw + dz * cosYaw) * sinPitch
        screen[2 * written] = centerX + focal * (dx * cosYaw - dz * sinYaw) / depth
        screen[2 * written + 1] = centerY - focal * up / depth
        written++
    }

    /** A strip of ground between two offsets of a road, as one shape. */
    fun strip(axis: Axis, left: Float, right: Float, from: Float, to: Float) {
        val near = axis.nearest(camX, camZ)
        var s = max(from, near - FAR)
        val end = min(to, near + FAR + 20f)
        if (s >= end) return
        var n = 0
        while (n < STATIONS - 1 && s < end) {
            stations[n++] = s
            val d = abs(s - near)
            s += if (d < 45f) {
                3f
            } else if (d < 110f) {
                6f
            } else {
                14f
            }
        }
        stations[n++] = end
        for (i in 0 until n) {
            axis.at(stations[i], a)
            point(a.sideX(left), 0f, a.sideZ(left))
        }
        for (i in n - 1 downTo 0) {
            axis.at(stations[i], a)
            point(a.sideX(right), 0f, a.sideZ(right))
        }
        close()
    }

    private val stations = FloatArray(STATIONS)

    /** Paint of [on] meters every [period] meters. */
    @Suppress("LongParameterList")
    fun dashes(axis: Axis, at: Float, half: Float, from: Float, to: Float, on: Float, period: Float) {
        val near = axis.nearest(camX, camZ)
        val end = min(to, near + LINES)
        var s = (max(from, near) / period).toInt() * period
        if (s < from) s += period
        while (s < end) {
            axis.at(s, a)
            axis.at(min(end, s + on), b)
            point(a.sideX(at - half), 0f, a.sideZ(at - half))
            point(b.sideX(at - half), 0f, b.sideZ(at - half))
            point(b.sideX(at + half), 0f, b.sideZ(at + half))
            point(a.sideX(at + half), 0f, a.sideZ(at + half))
            close()
            s += period
        }
    }

    fun paint(color: Int) {
        out.fill(color)
        out.clear()
    }

    /**
     * Lays a material on the current path. The canvas has no smaller copies of an image to choose from, and far grains
     * would twinkle: each band of the ground uses the copy that suits its distance.
     */
    fun material(image: JunctionImage, meters: Float, alpha: Float) {
        var copy = image
        var top = height
        for (level in 0 until LEVELS) {
            // Pixels of the image per meter, against those of the screen, along and across.
            val dense = copy.width / meters / SHARP
            val reach = if (level == LEVELS - 1) REACH else (focal * sqrt(camY) / dense).pow(2f / 3f)
            if (reach > camY + 1f || level == LEVELS - 1) {
                val line = groundLine(min(reach, REACH)).coerceIn(0f, top).toInt().toFloat()
                val fade = 1f - level * 0.1f
                if (top - line > 0.5f) out.texture(copy, toScreen(copy, meters), line, top, alpha * fade)
                top = line
                if (reach >= REACH) return
            }
            copy = copy.half ?: return
        }
    }

    /** From a pixel of the image, laid flat on the ground, to the screen. */
    private fun toScreen(image: JunctionImage, meters: Float): FloatArray {
        val m = meters / image.width
        // The image starts close to the camera: large numbers lose their precision on some devices.
        val ox = kotlin.math.floor(camX / meters) * meters - camX
        val oz = kotlin.math.floor(camZ / meters) * meters - camZ
        val rx = cosYaw * m
        val rz = -sinYaw * m
        val r0 = ox * cosYaw - oz * sinYaw
        val ax = sinYaw * m
        val az = cosYaw * m
        val a0 = ox * sinYaw + oz * cosYaw
        val d0 = a0 * cosPitch + camY * sinPitch
        val u0 = a0 * sinPitch - camY * cosPitch
        matrix[0] = focal * rx + centerX * ax * cosPitch
        matrix[1] = focal * rz + centerX * az * cosPitch
        matrix[2] = focal * r0 + centerX * d0
        matrix[3] = (centerY * cosPitch - focal * sinPitch) * ax
        matrix[4] = (centerY * cosPitch - focal * sinPitch) * az
        matrix[5] = centerY * d0 - focal * u0
        matrix[6] = ax * cosPitch
        matrix[7] = az * cosPitch
        matrix[8] = d0
        return matrix
    }

    /** A light or a shadow lying on the ground, [long] meters along the view and [wide] across. */
    @Suppress("LongParameterList")
    fun pool(soft: JunctionImage, x: Float, z: Float, wide: Float, long: Float, color: Int, alpha: Float) {
        val back = long / 2
        if (!project(x + sinYaw * back, 0f, z + cosYaw * back)) return
        val top = sy
        if (!project(x - sinYaw * back, 0f, z - cosYaw * back)) return
        val bottom = sy
        if (!project(x, 0f, z)) return
        val w = wide * scale
        out.sprite(soft, sx - w / 2, top, w, bottom - top, OPAQUE or color, alpha)
    }

    companion object {
        const val FAR = 300f
        private const val LINES = 210f
        private const val NEAR = 0.6f
        private const val MAX_POINTS = 260
        private const val STATIONS = 128
        private const val LEVELS = 5
        private const val SHARP = 1.5f
        private const val REACH = 330f
    }
}
