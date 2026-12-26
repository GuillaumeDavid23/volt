package fr.hexoria.volt.ev.nav.junction

import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * A direction sign, with the colors of French signs. Blue only when it leads to a motorway: the map does not tell the
 * color of the real sign, so the others stay white.
 */
internal class SignPainter {
    private lateinit var out: JunctionCanvas
    private val xy = FloatArray(14)

    fun paint(canvas: JunctionCanvas, sign: SignPanel, w: Float, h: Float, night: Boolean) {
        out = canvas
        val back = if (sign.motorway) {
            BLUE
        } else if (night) {
            WHITE_NIGHT
        } else {
            WHITE
        }
        val ink = if (sign.motorway) WHITE else BLACK
        out.roundRect(-3f, -3f, w + 6f, h + 8f, 15f, 0f, EDGE)
        out.roundRect(0f, 0f, w, h, 12f, 0f, back)
        sheen(w, h)
        out.roundRect(5f, 5f, w - 10f, h - 10f, 9f, 3.5f, ink)

        var x = 18f
        if (sign.exit.isNotEmpty()) x = exit(sign.exit, x, ink) + 8f
        for (shield in sign.shields) x = shield(shield, x) + 8f
        val top = if (x > 18f) 82f else 50f
        val room = w - 36f - ARROW_ROOM
        for ((i, name) in sign.places.withIndex()) {
            // French signs write towns in capitals.
            val place = name.uppercase(Locale.FRENCH)
            val full = out.textWidth(place, TEXT)
            out.text(place, 18f, top + i * 38f, TEXT * min(1f, room / full), ink)
        }
        arrow(w - 34f, h - 44f, sign.arrow, ink)
        if (!sign.ours) out.roundRect(-3f, -3f, w + 6f, h + 6f, 13f, 0f, DIM)
    }

    private fun shape(points: Int, color: Int) {
        out.add(xy, points)
        out.fill(color)
        out.clear()
    }

    /** The light of the sky on the upper part of the panel. */
    private fun sheen(w: Float, h: Float) {
        floatArrayOf(4f, 4f, w - 4f, 4f, w - 4f, h * 0.3f, 4f, h * 0.62f).copyInto(xy)
        shape(4, SHEEN)
    }

    private fun exit(number: String, x: Float, ink: Int): Float {
        val w = out.textWidth(number, SMALL) + 44f
        out.roundRect(x, 16f, w, 34f, 6f, 3f, ink)
        // The slip road of the exit symbol.
        fun slip(vararg v: Float) {
            v.copyInto(xy)
            shape(v.size / 2, ink)
        }
        slip(x + 9f, 43f, x + 9f, 23f, x + 13f, 23f, x + 13f, 43f)
        slip(x + 13f, 37f, x + 21f, 27f, x + 18f, 24f, x + 28f, 22f, x + 27f, 32f, x + 24f, 30f, x + 13f, 43f)
        out.text(number, x + 34f, 42f, SMALL, ink)
        return x + w
    }

    private fun shield(shield: RoadShield, x: Float): Float {
        val w = out.textWidth(shield.text, SMALL) + 20f
        val (back, ink) = when (shield.kind) {
            RoadShield.Kind.MOTORWAY, RoadShield.Kind.NATIONAL -> RED to WHITE
            RoadShield.Kind.DEPARTMENTAL -> YELLOW to BLACK
            RoadShield.Kind.METROPOLITAN -> CYAN to WHITE
            RoadShield.Kind.OTHER -> WHITE to BLACK
        }
        out.roundRect(x, 16f, w, 34f, 6f, 0f, back)
        out.roundRect(x + 1f, 17f, w - 2f, 32f, 5f, 2f, ink)
        out.text(shield.text, x + 10f, 42f, SMALL, ink)
        return x + w
    }

    private fun arrow(x: Float, y: Float, way: LaneWay, ink: Int) {
        val angle = when (way) {
            LaneWay.LEFT -> -0.8f
            LaneWay.THROUGH -> 0f
            LaneWay.RIGHT -> 0.8f
        }
        val c = cos(angle)
        val s = sin(angle)
        for (i in ARROW.indices step 2) {
            xy[i] = x + ARROW[i] * c - ARROW[i + 1] * s
            xy[i + 1] = y + ARROW[i] * s + ARROW[i + 1] * c
        }
        shape(ARROW.size / 2, ink)
    }

    companion object {
        /** Units of a sign per meter. */
        const val UNITS = 42f
        private const val TEXT = 32f
        private const val SMALL = 26f
        private const val ARROW_ROOM = 34f
        private const val BLUE = OPAQUE or 0x0A4C9E
        private const val WHITE = OPAQUE or 0xFFFFFF
        private const val WHITE_NIGHT = OPAQUE or 0xE4E9F0
        private const val BLACK = OPAQUE or 0x101418
        private const val RED = OPAQUE or 0xC8102E
        private const val YELLOW = OPAQUE or 0xFFD100
        private const val CYAN = OPAQUE or 0x00A3D9
        private const val EDGE = OPAQUE or 0x8B95A2
        private const val DIM = 0x4D101A2A
        private const val SHEEN = 0x14FFFFFF
        private val ARROW = floatArrayOf(
            -4.5f, 22f, -4.5f, -4f, -16f, -4f, 0f, -26f, 16f, -4f, 4.5f, -4f, 4.5f, 22f,
        )
    }
}
