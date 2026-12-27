package fr.hexoria.volt.ev.nav.junction

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The materials and the plants of the view, computed and not stored in the app. They take some time to make: build them
 * out of the main thread. Nothing in them comes from the map: they are a decor and never a landmark.
 */
class JunctionArt(val theme: JunctionTheme, val quality: JunctionQuality) {
    /** Light and dark grains over a plain color, on [ASPHALT] and [GRASS] meters. */
    internal val asphalt: JunctionImage? = if (quality.ground > 0) asphalt(quality.ground) else null
    internal val grass: JunctionImage? = if (quality.ground > 0) grass(quality.ground) else null
    internal val trees: List<JunctionImage> = Plant.entries.map { plant(it, quality.tree) }
    internal val woods: JunctionImage = woods(quality.tree * 4, quality.tree / 2)
    internal val clouds: JunctionImage? = if (quality.fine && !theme.night) clouds() else null

    /** A white disc that fades out: lights and shadows. */
    internal val soft: JunctionImage = soft()

    /** Memory of all the images. */
    val bytes: Int get() = (trees + listOfNotNull(asphalt, grass, woods, clouds, soft)).sumOf { it.bytes }

    internal enum class Plant(val width: Float, val low: Float, val clusters: Int, val ball: Float) {
        OAK(0.47f, 0.16f, 150, 0.085f),
        ASH(0.36f, 0.2f, 130, 0.08f),
        POPLAR(0.16f, 0.07f, 110, 0.06f),
        BUSH(0.48f, 0f, 90, 0.1f),
    }

    private fun asphalt(size: Int): JunctionImage {
        val cells = size / 2
        return over(size) { x, y ->
            val fine = noise(x + 911, y * 3 + 5) - 0.5f
            val stones = tile(x, y, size, cells, 3) - 0.5f
            val worn = tile(x, y, size, 5, 9) - 0.5f + 0.6f * (tile(x, y, size, 14, 23) - 0.5f)
            0.34f * fine + 0.42f * stones + 0.3f * worn
        }
    }

    private fun grass(size: Int): JunctionImage {
        val dark = theme.groundDark
        val light = theme.groundLight
        return JunctionImage(
            size,
            size,
            IntArray(size * size) {
                val x = it % size
                val y = it / size
                val v = 0.55f * (tile(x, y, size, 7, 31) - 0.5f) + 0.5f * (tile(x, y, size, 26, 37) - 0.5f) +
                    0.5f * (tile(x, y, size, size / 5, 41) - 0.5f) + 0.35f * (noise(x, y + 77) - 0.5f)
                see(if (v > 0) light else dark, min(0.9f, abs(v) * 2.3f))
            },
        )
    }

    /** White where [value] is above 0, black under it. */
    private inline fun over(size: Int, value: (Int, Int) -> Float) = JunctionImage(
        size,
        size,
        IntArray(size * size) {
            val v = value(it % size, it / size)
            see(if (v > 0) 0xFFFFFF else 0, min(1f, abs(v) * if (v > 0) 0.62f else 0.95f))
        },
    )

    /** Light on balls of leaves: a round mass, then small clusters that catch the sun from the upper left. */
    private fun plant(kind: Plant, size: Int): JunctionImage {
        val random = Random(kind.ordinal * 31 + 5)
        val middle = (1f + kind.low) / 2
        val tall = (0.97f - kind.low) / 2
        val balls = FloatArray(kind.clusters * 4)
        for (i in 0 until kind.clusters) {
            // Around the outside of the crown, where the leaves are. The first ones fill the middle.
            val core = i < kind.clusters / 6
            val angle = random.nextFloat() * 6.283f
            val up = random.nextFloat() * 2 - 1f
            val out = sqrt(1 - up * up) * if (core) 0.45f else 0.72f + 0.28f * random.nextFloat()
            val r = kind.ball * (if (core) 1.8f else 0.55f + 0.7f * random.nextFloat())
            balls[4 * i] = cos(angle) * out * (kind.width - r * 0.6f)
            balls[4 * i + 1] = middle + up * (tall - r * 0.6f) * if (core) 0.6f else 1f
            balls[4 * i + 2] = sin(angle) * out * kind.width
            balls[4 * i + 3] = r
        }
        return JunctionImage(
            size,
            size,
            IntArray(size * size) {
                val x = it % size
                val y = it / size
                leaf(balls, x, y, size, kind)
            },
        )
    }

    private fun leaf(balls: FloatArray, x: Int, y: Int, size: Int, kind: Plant): Int {
        val grain = 128f / size
        val gx = (x * grain).toInt()
        val gy = (y * grain).toInt()
        val u = (x + 0.5f) / size - 0.5f + (noise(gx, gy) - 0.5f) * 0.045f
        val v = 1f - (y + 0.5f) / size + (noise(gy + 50, gx) - 0.5f) * 0.045f
        var depth = -9f
        var light = 0f
        for (i in 0 until balls.size / 4) {
            val dx = u - balls[4 * i]
            val dy = v - balls[4 * i + 1]
            val r = balls[4 * i + 3]
            val rest = r * r - dx * dx - dy * dy
            if (rest <= 0f) continue
            val rise = sqrt(rest)
            val z = balls[4 * i + 2] + rise
            if (z > depth) {
                depth = z
                // The whole crown is lit like one ball, its clusters only break that light.
                val crown = -0.5f * u / kind.width + 0.62f * (v - (1 + kind.low) / 2) / ((1 - kind.low) / 2)
                light = 0.45f * (-0.5f * dx + 0.68f * dy + 0.53f * rise) / r + 0.36f + 0.36f * crown
            }
        }
        if (depth < -5f) return trunk(x, y, size, kind)
        // Darker inside, under the crown, and between the leaves.
        val inside = smooth(-0.3f, 0.25f, depth)
        val high = smooth(kind.low, 1f, v)
        val leaves = 0.36f * (noise(gx * 3 + 7, gy * 5 + 1) - 0.5f) + 0.26f * (noise(gx / 3, gy / 3 + 9) - 0.5f)
        val shown = (0.1f + 0.68f * max(0f, light)) * (0.55f + 0.45f * inside) * (0.75f + 0.3f * high) + leaves * 0.55f
        val k = shown.coerceIn(0f, 1f)
        val color = if (k < 0.4f) {
            mixed(theme.leafDark, theme.leaf, k / 0.4f)
        } else {
            mixed(theme.leaf, theme.leafLight, (k - 0.4f) / 0.6f)
        }
        return OPAQUE or color
    }

    private fun trunk(x: Int, y: Int, size: Int, kind: Plant): Int {
        if (kind == Plant.BUSH) return 0
        val u = (x + 0.5f) / size - 0.5f
        val v = 1f - (y + 0.5f) / size
        val half = 0.02f + 0.014f * (1f - v / 0.4f)
        if (v > 0.45f || abs(u) > half) return 0
        return OPAQUE or scaled(theme.trunk, 0.75f - 0.35f * u / half)
    }

    /** The edge of far woods. It repeats, and its foot is straight: it stands on the horizon. */
    private fun woods(w: Int, h: Int): JunctionImage = JunctionImage(
        w,
        h,
        IntArray(w * h) {
            val x = it % w
            val y = it / w
            val top =
                0.2f + 0.42f * tile(x, 0, w, 5, 61) + 0.22f * tile(x, 0, w, 27, 67) + 0.12f * tile(x, 0, w, 90, 71)
            val v = 1f - (y + 0.5f) / h
            val inside = smooth(-0.02f, 0.05f, top - v)
            val k = 0.25f + 0.5f * v / top + 0.4f * (tile(x, y, w, 60, 73) - 0.5f)
            see(mixed(theme.leafDark, theme.leaf, k.coerceIn(0f, 1f)), inside)
        },
    )

    private fun clouds(): JunctionImage {
        val w = 512
        val h = 128
        return JunctionImage(
            w,
            h,
            IntArray(w * h) {
                val x = it % w
                val y = it / w
                val v = 0.5f * tile(x, y * 2, w, 5, 81) + 0.27f * tile(x, y * 2, w, 11, 83) +
                    0.15f * tile(x, y * 2, w, 24, 87) + 0.08f * tile(x, y * 2, w, 50, 89)
                val at = y.toFloat() / h
                val edge = smooth(0f, 0.35f, at) * smooth(1f, 0.6f, at)
                see(mixed(0xFFFFFF, 0xDCE6F0, at), smooth(0.44f, 0.8f, v) * edge * 0.85f)
            },
        )
    }

    private fun soft(): JunctionImage {
        val n = 64
        return JunctionImage(
            n,
            n,
            IntArray(n * n) {
                val dx = (it % n + 0.5f) / n * 2 - 1
                val dy = (it / n + 0.5f) / n * 2 - 1
                val far = 1f - min(1f, sqrt(dx * dx + dy * dy))
                see(0xFFFFFF, far * far * (3 - 2 * far))
            },
        )
    }

    internal companion object {
        const val ASPHALT = 7f
        const val GRASS = 19f

        /** Smooth noise that repeats after [size] pixels, with [cells] waves in it. */
        fun tile(x: Int, y: Int, size: Int, cells: Int, seed: Int): Float {
            val fx = x.toFloat() * cells / size
            val fy = y.toFloat() * cells / size
            val ix = fx.toInt()
            val iy = fy.toInt()
            val kx = fx - ix
            val ky = fy - iy
            val sx = kx * kx * (3 - 2 * kx)
            val sy = ky * ky * (3 - 2 * ky)
            fun at(i: Int, j: Int) = noise((i % cells) + seed * 101, (j % cells) + seed * 57)
            return lerp(lerp(at(ix, iy), at(ix + 1, iy), sx), lerp(at(ix, iy + 1), at(ix + 1, iy + 1), sx), sy)
        }
    }
}
