package fr.hexoria.volt.ev.nav.junction

import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Draws a [JunctionScene] in perspective, from behind and above the car. The same code draws on the phone, on the car
 * screen and on a computer. It keeps its buffers from one frame to the next: use one painter per view.
 */
class JunctionPainter(private val scene: JunctionScene) {
    private val pen = Pen()
    private val road = RoadPainter(scene, pen)
    private val standing = StandingPainter(scene, pen)
    private val a = Pose()
    private val b = Pose()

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
        art: JunctionArt,
        distance: Float,
        opening: Float,
        phase: Float,
    ) {
        scenery(canvas, w, h, art, distance, opening, phase)
        marker(art, carAt(distance))
    }

    /** One image that tells the whole fork, for a screen that must not move. No car: it would seem to stand there. */
    fun still(canvas: JunctionCanvas, w: Float, h: Float, art: JunctionArt) =
        scenery(canvas, w, h, art, STILL_AT, 1f, 0.5f)

    private fun carAt(distance: Float) = (-distance).coerceIn(scene.carFirst, scene.routeEnd - 60f)

    @Suppress("LongParameterList")
    private fun scenery(
        canvas: JunctionCanvas,
        w: Float,
        h: Float,
        art: JunctionArt,
        distance: Float,
        opening: Float,
        phase: Float,
    ) {
        val car = carAt(distance)
        val tilt = smooth(0f, 1f, opening)
        pen.size(canvas, w, h)
        placeCamera(car, tilt)
        sky(art, tilt)
        road.paint(art, car, tilt, phase)
        standing.paint(art, car, tilt)
    }

    private fun placeCamera(car: Float, open: Float) {
        val portrait = pen.height >= pen.width
        val up = lerp(64f, if (portrait) 14f else 11f, open)
        val pitch = lerp(1.05f, if (portrait) 0.29f else 0.25f, open)
        scene.route.at(car - lerp(30f, 22f, open), a)
        scene.route.at(car + 30f, b)
        val yaw = atan2(b.x - a.x, b.z - a.z) * 0.72f
        val focal = if (portrait) min(pen.height * 1.02f, pen.width * 1.3f) else pen.height * 1.25f
        pen.look(a.x, up, a.z, yaw, pitch, focal, pen.height * if (portrait) 0.5f else 0.52f)
    }

    /** A flat country: the map does not tell the relief here, so no hill is drawn. */
    private fun sky(art: JunctionArt, tilt: Float) {
        val horizon = pen.horizon
        val theme = art.theme
        val out = pen.out
        if (horizon <= 0f) return
        val middle = (horizon * 0.55f).toInt().toFloat()
        out.verticalGradient(0f, middle, OPAQUE or theme.skyTop, OPAQUE or theme.skyMiddle)
        out.verticalGradient(middle, horizon + 1f, OPAQUE or theme.skyMiddle, OPAQUE or theme.skyLow)
        // The clouds and the woods are far away: they only turn with the car.
        val turn = pen.across(pen.yaw)
        art.clouds?.let { repeated(it, horizon * 0.16f, horizon * 0.62f, horizon * 2.9f, turn * 0.8f, 0, tilt) }
        val woods = pen.across(0.034f)
        val wide = woods * art.woods.width / art.woods.height
        val haze = if (theme.night) 0.55f else 0.84f
        repeated(art.woods, horizon - woods * 0.93f, woods, wide, turn, see(theme.haze, haze), tilt)
    }

    @Suppress("LongParameterList")
    private fun repeated(image: JunctionImage, y: Float, h: Float, w: Float, turn: Float, tint: Int, alpha: Float) {
        // Wider than the view: its surroundings may show beside it.
        val wide = w.roundToInt().toFloat()
        var x = -(((turn % wide) + wide) % wide).roundToInt() - wide * (1 + (pen.width / wide).toInt())
        val copy = image.near(h)
        while (x < pen.width * 1.5f) {
            pen.out.sprite(copy, x, y, wide, h, tint, alpha)
            x += wide
        }
    }

    // ---- the car ----

    /**
     * In the middle of a lane as soon as there are lanes, never on the line between two. When several are right, it
     * takes the one on the right, as the law asks: the position of a phone does not tell the real lane.
     */
    private fun marker(art: JunctionArt, car: Float) {
        scene.route.at(car, a)
        val night = art.theme.night
        val offset = scene.markerOffset(car)
        val x = a.sideX(offset)
        val z = a.sideZ(offset)
        pen.pool(art.soft, x + 0.25f, z - 0.3f, 5.6f, 7.4f, 0x050A12, if (night) 0.85f else 0.7f)
        arrowhead(x, z, 1f, 0.05f, false, if (night) 0x7D8FA6 else 0x9AA7B8)
        arrowhead(x, z, 1f, 0.5f, false, 0xFFFFFF)
        arrowhead(x, z, 0.76f, 0.5f, false, if (night) 0x0B66D8 else 0x0B1F44)
        arrowhead(x, z, 0.76f, 0.5f, true, if (night) 0x2A90FF else 0x213F78)
    }

    @Suppress("LongParameterList")
    private fun arrowhead(x: Float, z: Float, size: Float, up: Float, half: Boolean, color: Int) {
        for (i in 0 until if (half) 3 else 4) {
            val across = MARKER[2 * i] * size
            val along = MARKER[2 * i + 1] * size
            pen.point(x + a.tz * across + a.tx * along, up, z - a.tx * across + a.tz * along)
        }
        pen.close()
        pen.paint(OPAQUE or color)
    }

    private companion object {
        /** Past the sign, whose words are on the card of the car, so that the fork is seen with its arrows. */
        const val STILL_AT = 42f
        val MARKER = floatArrayOf(0f, 2.75f, 1.42f, -2.05f, 0f, -1.15f, -1.42f, -2.05f)
    }
}
