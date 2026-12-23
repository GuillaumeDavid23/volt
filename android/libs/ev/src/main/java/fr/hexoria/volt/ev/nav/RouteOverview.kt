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
 * Fits a route in the part of the map its panels leave free, north up: the whole trip while planning
 * ([PlanningCamera]), the route still to drive during guidance. The result is a box with the proportions of the map
 * view, which the map engine then fits to the whole view: the free part and the zoom come from the route itself.
 */
object RouteOverview {
    /** WGS84 box. */
    data class Bounds(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double)

    /** A part of the map view, in pixels. */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width get() = right - left
        val height get() = bottom - top

        internal fun overlaps(o: Box) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
    }

    /**
     * What a fit depends on: the map view's size, the [screen] left by the system bars, the [panels] and [buttons]
     * over the map, all in the map view's pixels; [density] is pixels per dp.
     */
    data class Area(
        val width: Int,
        val height: Int,
        val screen: Box,
        val panels: List<Box>,
        val buttons: List<Box>,
        val density: Double,
    )

    private const val STRIDE = 5

    /** Room around the route for its end marks and line width, at most [MARGIN_SHARE] of the free part per side. */
    private const val MARGIN_DP = 40
    private const val MARGIN_SHARE = 0.15

    /** The arrival's flag stands above its point (route-point-finish.svg), however small the free part. */
    private const val FLAG_DP = 44

    /** The same with a duration bubble on each route: it stands above or below the route's middle. */
    private const val BUBBLE_MARGIN_DP = 76
    private const val BUBBLE_MARGIN_SHARE = 0.25

    /** How much smaller the route may be drawn to lie in a larger free part. */
    private const val ROOMY_SCALE = 1.4

    /** A smaller free part shows nothing useful. */
    private const val MIN_FREE_DP = 120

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
     * The box to show so that [route] lies in the part of the map [area] leaves free, large and with room around it.
     * Buttons are ignored when they would leave no room. Null when the panels cover nearly everything: the
     * camera then stays where it is. [bubbles]: several routes are drawn, each with its duration.
     */
    @JvmStatic
    @JvmOverloads
    fun fitted(route: Bounds, area: Area, bubbles: Boolean = false): Bounds? {
        if (area.width <= 0 || area.height <= 0) return null
        val b = atLeast(route)
        val spanX = b.maxLon - b.minLon
        val spanY = mercY(b.maxLat) - mercY(b.minLat)

        // Degrees per pixel of the route in a free part: the smaller, the larger the route is drawn.
        fun scale(free: Box): Double {
            val innerX = free.width - 2 * margin(free.width, area.density, bubbles)
            val bottom = margin(free.height, area.density, bubbles)
            val innerY = free.height - topMargin(free, area.density, bubbles) - bottom
            return max(spanX / innerX, spanY / innerY)
        }

        val minPx = MIN_FREE_DP * area.density

        // Beside, above and below what covers the map.
        fun parts(free: Box, covers: List<Box>): List<Box> {
            if (free.width < minPx || free.height < minPx) return emptyList()
            val cover = covers.firstOrNull { it.overlaps(free) } ?: return listOf(free)
            return listOf(
                free.copy(bottom = cover.top),
                free.copy(top = cover.bottom),
                free.copy(right = cover.left),
                free.copy(left = cover.right),
            ).flatMap { parts(it, covers) }
        }

        // The largest part among those which show the route nearly as large as the best one: a narrow strip above the
        // panel would squeeze a flat route against the edge while the rest of the map stays empty.
        fun best(covers: List<Box>): Box? {
            val parts = parts(area.screen, covers).distinct()
            val closest = parts.minOfOrNull(::scale) ?: return null
            return parts.filter { scale(it) <= closest * ROOMY_SCALE }.maxBy { it.width.toLong() * it.height }
        }

        val free = best(area.panels + area.buttons) ?: best(area.panels) ?: return null
        val s = scale(free)
        // The top margin may be the larger one: the route is centered in what the margins leave.
        val top = free.top + topMargin(free, area.density, bubbles)
        val bottom = free.bottom - margin(free.height, area.density, bubbles)
        val centerX = (b.minLon + b.maxLon) / 2 + (area.width / 2.0 - (free.left + free.right) / 2.0) * s
        val centerY = (mercY(b.minLat) + mercY(b.maxLat)) / 2 - (area.height / 2.0 - (top + bottom) / 2.0) * s
        return Bounds(
            latOf(centerY - area.height / 2.0 * s),
            centerX - area.width / 2.0 * s,
            latOf(centerY + area.height / 2.0 * s),
            centerX + area.width / 2.0 * s,
        )
    }

    private fun topMargin(free: Box, density: Double, bubbles: Boolean) =
        max(margin(free.height, density, bubbles), FLAG_DP * density)

    private fun margin(size: Int, density: Double, bubbles: Boolean): Double {
        val dp = if (bubbles) BUBBLE_MARGIN_DP else MARGIN_DP
        return min(dp * density, size * if (bubbles) BUBBLE_MARGIN_SHARE else MARGIN_SHARE)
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
