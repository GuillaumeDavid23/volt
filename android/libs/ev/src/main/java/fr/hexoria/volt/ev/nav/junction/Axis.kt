package fr.hexoria.volt.ev.nav.junction

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A point of an [Axis] with its direction. Reused by the painter to avoid allocations. */
class Pose {
    var x = 0f
    var z = 0f
    var tx = 0f
    var tz = 1f

    /** The point [offset] meters to the right. */
    fun sideX(offset: Float) = x + tz * offset
    fun sideZ(offset: Float) = z - tx * offset
}

/** A line on the ground, in meters: x to the right, z ahead. Distances along it are 0 at the fork. */
class Axis private constructor(private val x: FloatArray, private val z: FloatArray, val start: Float) {
    private val tx = FloatArray(x.size)
    private val tz = FloatArray(x.size)

    init {
        for (i in x.indices) {
            val a = max(0, i - 1)
            val b = min(x.size - 1, i + 1)
            val length = max(MIN_LENGTH, hypot(x[b] - x[a], z[b] - z[a]))
            tx[i] = (x[b] - x[a]) / length
            tz[i] = (z[b] - z[a]) / length
        }
    }

    val end: Float = start + (x.size - 1) * STEP

    fun at(distance: Float, out: Pose): Pose {
        val at = ((distance - start) / STEP).coerceIn(0f, (x.size - 1).toFloat())
        val lo = min(at.toInt(), x.size - 2)
        val hi = lo + 1
        val k = at - lo
        out.x = x[lo] + (x[hi] - x[lo]) * k
        out.z = z[lo] + (z[hi] - z[lo]) * k
        out.tx = tx[lo] + (tx[hi] - tx[lo]) * k
        out.tz = tz[lo] + (tz[hi] - tz[lo]) * k
        return out
    }

    /** Distance along the axis of its place nearest to a point. */
    fun nearest(px: Float, pz: Float): Float {
        var best = 0
        var least = Float.MAX_VALUE
        for (i in x.indices) {
            val d = (x[i] - px) * (x[i] - px) + (z[i] - pz) * (z[i] - pz)
            if (d < least) {
                least = d
                best = i
            }
        }
        val beside = (px - x[best]) * tx[best] + (pz - z[best]) * tz[best]
        return (start + best * STEP + beside.coerceIn(-STEP / 2, STEP / 2)).coerceIn(start, end)
    }

    /** Distance from a point to the axis. */
    fun distanceTo(px: Float, pz: Float): Float {
        var best = Float.MAX_VALUE
        for (i in 0 until x.size - 1) {
            val dx = x[i + 1] - x[i]
            val dz = z[i + 1] - z[i]
            val k = (((px - x[i]) * dx + (pz - z[i]) * dz) / max(MIN_LENGTH, dx * dx + dz * dz)).coerceIn(0f, 1f)
            best = min(best, hypot(x[i] + dx * k - px, z[i] + dz * k - pz))
        }
        return best
    }

    /** The same line moved to the right by [offset] meters, read at each node. Distances stay those of the road. */
    fun shifted(offset: (Float) -> Float): Axis {
        val by = FloatArray(x.size) { offset(start + it * STEP) }
        return Axis(
            FloatArray(x.size) { x[it] + tz[it] * by[it] },
            FloatArray(x.size) { z[it] - tx[it] * by[it] },
            start,
        )
    }

    /**
     * A branch of a fork: beside [road] by [offset] meters until this line, the one of the map, is as far from [other]
     * as the lanes are wide, then this line. [apart] is the distance between the middles of both branches at the fork.
     */
    fun leaving(road: Axis, other: Axis, offset: Float, apart: Float): Axis {
        val p = Pose()
        val nx = FloatArray(x.size)
        val nz = FloatArray(x.size)
        var left = 0f
        for (i in x.indices) {
            val d = start + i * STEP
            road.at(d, p)
            if (d > 0f && left < 1f) {
                val real = if (apart > 0f) other.distanceTo(x[i], z[i]) / apart else 2f
                left = max(left, ease((real - PARTING) / (PARTED - PARTING)))
            }
            nx[i] = p.sideX(offset) + (x[i] - p.sideX(offset)) * left
            nz[i] = p.sideZ(offset) + (z[i] - p.sideZ(offset)) * left
        }
        // A long curve, as the one of a real slip road. The fork itself does not move.
        val fork = (-start / STEP).roundToInt()
        return Axis(smoothed(nx, fork), smoothed(nz, fork), start)
    }

    private fun ease(k: Float): Float {
        val c = k.coerceIn(0f, 1f)
        return c * c * (3 - 2 * c)
    }

    /** Between both lines, with this share of this one. */
    fun middle(other: Axis, mine: Float): Axis {
        val p = Pose()
        val n = min(x.size, other.x.size)
        return Axis(
            FloatArray(n) { x[it] * mine + other.at(start + it * STEP, p).x * (1 - mine) },
            FloatArray(n) { z[it] * mine + other.at(start + it * STEP, p).z * (1 - mine) },
            start,
        )
    }

    companion object {
        private const val PARTING = 0.6f
        private const val PARTED = 1.9f
        const val STEP = 3f
        private const val MIN_LENGTH = 1e-4f
        private const val SMOOTH = 4

        /**
         * From x, y pairs, resampled every [STEP] meters and smoothed: the map gives a point every 20 to 80 m, a road
         * has no corner. Both ends go on straight for [before] and [after] meters. The point [zero] gets distance 0.
         */
        fun of(points: FloatArray, zero: Int, before: Float = 0f, after: Float = 0f): Axis {
            val raw = extended(points, before, after)
            var length = 0f
            for (i in 2 until raw.size step 2) {
                if (i / 2 <= zero + (if (before > 0f) 1 else 0)) {
                    length += hypot(raw[i] - raw[i - 2], raw[i + 1] - raw[i - 1])
                }
            }
            return resampled(raw, length)
        }

        private fun extended(points: FloatArray, before: Float, after: Float): FloatArray {
            val n = points.size
            var res = points
            if (after > 0f) res += beyond(points[n - 4], points[n - 3], points[n - 2], points[n - 1], after)
            if (before > 0f) res = beyond(points[2], points[3], points[0], points[1], before) + res
            return res
        }

        private fun beyond(ax: Float, ay: Float, bx: Float, by: Float, meters: Float): FloatArray {
            val length = max(MIN_LENGTH, hypot(bx - ax, by - ay))
            return floatArrayOf(bx + (bx - ax) / length * meters, by + (by - ay) / length * meters)
        }

        private fun resampled(raw: FloatArray, zeroAt: Float): Axis {
            val xs = ArrayList<Float>()
            val zs = ArrayList<Float>()
            // Nodes fall on the fork, so that it does not move.
            var next = zeroAt % STEP
            val start = next - zeroAt
            var done = 0f
            for (i in 2 until raw.size step 2) {
                val d = hypot(raw[i] - raw[i - 2], raw[i + 1] - raw[i - 1])
                while (next <= done + d + MIN_LENGTH && d > 0f) {
                    val k = (next - done) / d
                    xs += raw[i - 2] + (raw[i] - raw[i - 2]) * k
                    zs += raw[i - 1] + (raw[i + 1] - raw[i - 1]) * k
                    next += STEP
                }
                done += d
            }
            return Axis(smoothed(xs.toFloatArray(), 0), smoothed(zs.toFloatArray(), 0), start)
        }

        /** Nothing changes until the node [first]. */
        private fun smoothed(v: FloatArray, first: Int): FloatArray {
            var current = v
            repeat(2) {
                val from = current
                current = FloatArray(from.size) { i ->
                    val reach = min(SMOOTH, min(i - first, from.size - 1 - i)).coerceAtLeast(0)
                    var sum = 0f
                    for (j in i - reach..i + reach) sum += from[j]
                    sum / (2 * reach + 1)
                }
            }
            return current
        }
    }
}
