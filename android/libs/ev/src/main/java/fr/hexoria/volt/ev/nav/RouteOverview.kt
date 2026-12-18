package fr.hexoria.volt.ev.nav

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Overview of the route still to drive during guidance (Alpha 4.5): the box of the route ahead and the car, grown so
 * that it lies in the part of the screen the banner and the panel leave free. North up; the map engine fits it.
 */
object RouteOverview {
    /** WGS84 box. */
    data class Bounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double)

    /** Share of the screen (0..1) covered at each edge. */
    data class Insets(val top: Double, val bottom: Double, val left: Double, val right: Double) {
        companion object {
            val NONE = Insets(0.0, 0.0, 0.0, 0.0)
        }
    }

    /** A view over the map, in screen pixels. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private const val STRIDE = 5
    private const val WIDE_SHARE = 0.6
    private const val MAX_INSET = 0.45

    /** Room around the route inside the free part, on each side. */
    private const val MARGIN = 0.08

    /** Never closer than this span: near the arrival the box shrinks to a point. */
    private const val MIN_SPAN_M = 1500.0
    private const val M_PER_DEG_LAT = 111_320.0

    /**
     * Box of the route from [travelledM] on, from the router's flat profile ([lat, lon, distM, timeS, altM] per
     * point), with the car at [here] when known. Null without a route or at its end.
     */
    @JvmStatic
    fun remaining(profile: DoubleArray?, travelledM: Double, here: DoubleArray? = null): Bounds? {
        if (profile == null || profile.size < 2 * STRIDE) return null
        val count = profile.size / STRIDE
        // The point where the car's current segment starts stays in: the box always joins the car to the route.
        var first = 0
        while (first + 1 < count && profile[(first + 1) * STRIDE + 2] <= travelledM) first++
        if (first == count - 1) return null
        var minLat = Double.POSITIVE_INFINITY
        var minLon = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        fun add(lat: Double, lon: Double) {
            minLat = min(minLat, lat)
            maxLat = max(maxLat, lat)
            minLon = min(minLon, lon)
            maxLon = max(maxLon, lon)
        }
        for (i in first until count) add(profile[i * STRIDE], profile[i * STRIDE + 1])
        if (here != null && here.size >= 2) add(here[0], here[1])
        return Bounds(minLat, minLon, maxLat, maxLon)
    }

    /**
     * Which edges the views over the map cover: a wide view at the top or the bottom takes that edge, a narrow one
     * at a side (landscape panel) takes that side.
     */
    @JvmStatic
    fun insets(width: Int, height: Int, views: List<Box>): Insets {
        if (width <= 0 || height <= 0) return Insets.NONE
        var top = 0.0
        var bottom = 0.0
        var left = 0.0
        var right = 0.0
        for (v in views) {
            if (v.right <= v.left || v.bottom <= v.top) continue
            val wide = (v.right - v.left) >= width * WIDE_SHARE
            val centerY = (v.top + v.bottom) / 2.0
            val centerX = (v.left + v.right) / 2.0
            when {
                wide && centerY < height / 2.0 -> top = max(top, v.bottom.toDouble() / height)
                wide -> bottom = max(bottom, (height - v.top).toDouble() / height)
                centerX < width / 2.0 -> left = max(left, v.right.toDouble() / width)
                else -> right = max(right, (width - v.left).toDouble() / width)
            }
        }
        // A view taller than the screen share left to the map is ignored rather than leaving no room at all.
        fun clamp(v: Double) = v.coerceIn(0.0, MAX_INSET)
        return Insets(clamp(top), clamp(bottom), clamp(left), clamp(right))
    }

    /**
     * [bounds] grown in Mercator projection so that, fitted to the whole screen, it lies in the part [insets] leave
     * free with a small margin. At least [MIN_SPAN_M] across.
     */
    @JvmStatic
    fun framed(bounds: Bounds, insets: Insets): Bounds {
        val b = atLeast(bounds)
        val x0 = b.minLon
        val x1 = b.maxLon
        val y0 = mercY(b.minLat)
        val y1 = mercY(b.maxLat)
        val freeX = 1.0 - insets.left - insets.right
        val freeY = 1.0 - insets.top - insets.bottom
        val width = (x1 - x0) / (freeX * (1 - 2 * MARGIN))
        val height = (y1 - y0) / (freeY * (1 - 2 * MARGIN))
        val minX = x0 - width * (insets.left + freeX * MARGIN)
        val maxX = x1 + width * (insets.right + freeX * MARGIN)
        val minY = y0 - height * (insets.bottom + freeY * MARGIN)
        val maxY = y1 + height * (insets.top + freeY * MARGIN)
        return Bounds(latOf(minY), minX, latOf(maxY), maxX)
    }

    private fun atLeast(b: Bounds): Bounds {
        val halfLat = MIN_SPAN_M / M_PER_DEG_LAT / 2
        val midLat = (b.minLat + b.maxLat) / 2
        val halfLon = halfLat / cos(midLat * DEG).coerceAtLeast(MIN_COS)
        val midLon = (b.minLon + b.maxLon) / 2
        return Bounds(
            min(b.minLat, midLat - halfLat),
            min(b.minLon, midLon - halfLon),
            max(b.maxLat, midLat + halfLat),
            max(b.maxLon, midLon + halfLon),
        )
    }

    private const val DEG = PI / 180
    private const val MIN_COS = 0.01

    /** Mercator y in degrees, so that it compares with longitudes. */
    private fun mercY(lat: Double) = ln(tan(PI / 4 + lat * DEG / 2)) / DEG

    private fun latOf(y: Double) = (2 * atan(exp(y * DEG)) - PI / 2) / DEG
}
