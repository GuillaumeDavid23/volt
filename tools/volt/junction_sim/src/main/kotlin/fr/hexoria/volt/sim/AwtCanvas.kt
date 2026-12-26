package fr.hexoria.volt.sim

import fr.hexoria.volt.ev.nav.junction.JunctionCanvas
import fr.hexoria.volt.ev.nav.junction.JunctionImage
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.font.TextAttribute
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.util.stream.IntStream
import kotlin.math.floor

/** Draws the junction view into an image, without a screen. */
class AwtCanvas(private val image: BufferedImage) : JunctionCanvas {
    private class Saved(val g: Graphics2D, val transform: AffineTransform, val layer: BufferedImage?, val alpha: Float)

    private var g: Graphics2D = graphics(image)
    private val saved = ArrayDeque<Saved>()
    private val path = Path2D.Float(Path2D.WIND_NON_ZERO)
    private val font = Font("Roboto", Font.PLAIN, 1).deriveFont(mapOf(TextAttribute.WEIGHT to TextAttribute.WEIGHT_BOLD))

    private fun graphics(on: BufferedImage) = on.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    }

    override fun add(xy: FloatArray, count: Int) {
        path.moveTo(xy[0], xy[1])
        for (i in 1 until count) path.lineTo(xy[2 * i], xy[2 * i + 1])
        path.closePath()
    }

    override fun fill(color: Int) {
        g.paint = Color(color, true)
        g.fill(path)
    }

    override fun clear() = path.reset()

    /** Java has no paint in perspective: the band is computed pixel by pixel, then used as a plain image. */
    override fun texture(image: JunctionImage, toScreen: FloatArray, top: Float, bottom: Float, alpha: Float) {
        val from = pictureOf(image)
        val source = from.getRGB(0, 0, from.width, from.height, null, 0, from.width)
        val first = floor(top).toInt().coerceAtLeast(0)
        val last = kotlin.math.ceil(bottom).toInt().coerceAtMost(this.image.height)
        if (last <= first) return
        val w = this.image.width
        val inverse = inverted(toScreen)
        val pixels = IntArray(w * (last - first))
        IntStream.range(first, last).parallel().forEach { y ->
            for (x in 0 until w) {
                val sx = x + 0.5
                val sy = y + 0.5
                val d = inverse[6] * sx + inverse[7] * sy + inverse[8]
                val u = (inverse[0] * sx + inverse[1] * sy + inverse[2]) / d - 0.5
                val v = (inverse[3] * sx + inverse[4] * sy + inverse[5]) / d - 0.5
                pixels[(y - first) * w + x] = sample(source, from.width, from.height, u, v)
            }
        }
        val band = BufferedImage(w, last - first, BufferedImage.TYPE_INT_ARGB)
        band.setRGB(0, 0, w, last - first, pixels, 0, w)
        val clip = g.clip
        g.clip(Rectangle2D.Float(0f, top, w.toFloat(), bottom - top))
        g.paint = java.awt.TexturePaint(band, Rectangle2D.Float(0f, first.toFloat(), w.toFloat(), (last - first).toFloat()))
        g.composite = AlphaComposite.SrcOver.derive(alpha)
        g.fill(path)
        g.composite = AlphaComposite.SrcOver
        g.clip = clip
    }

    private fun sample(from: IntArray, w: Int, h: Int, u: Double, v: Double): Int {
        val x = floor(u)
        val y = floor(v)
        val kx = u - x
        val ky = v - y
        val x0 = Math.floorMod(x.toInt(), w)
        val y0 = Math.floorMod(y.toInt(), h)
        val x1 = (x0 + 1) % w
        val y1 = (y0 + 1) % h
        val colors = intArrayOf(from[y0 * w + x0], from[y0 * w + x1], from[y1 * w + x0], from[y1 * w + x1])
        val shares = doubleArrayOf((1 - kx) * (1 - ky), kx * (1 - ky), (1 - kx) * ky, kx * ky)
        var alpha = 0.0
        for (i in 0..3) alpha += (colors[i] ushr 24) * shares[i]
        if (alpha < 0.5) return 0
        fun part(shift: Int): Int {
            var sum = 0.0
            for (i in 0..3) sum += ((colors[i] ushr shift) and 0xFF) * (colors[i] ushr 24) * shares[i]
            return (sum / alpha).toInt().coerceIn(0, 255) shl shift
        }
        return (alpha.toInt() shl 24) or part(16) or part(8) or part(0)
    }

    private fun inverted(m: FloatArray): DoubleArray {
        fun minor(a: Int, b: Int, c: Int, d: Int) = m[a].toDouble() * m[d] - m[b].toDouble() * m[c]
        return doubleArrayOf(
            minor(4, 5, 7, 8), -minor(1, 2, 7, 8), minor(1, 2, 4, 5),
            -minor(3, 5, 6, 8), minor(0, 2, 6, 8), -minor(0, 2, 3, 5),
            minor(3, 4, 6, 7), -minor(0, 1, 6, 7), minor(0, 1, 3, 4),
        )
    }

    private fun pictureOf(image: JunctionImage) = image.shared { pixels ->
        BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
            .apply { setRGB(0, 0, width, height, pixels, 0, width) }
    } as BufferedImage

    override fun verticalGradient(top: Float, bottom: Float, from: Int, to: Int) {
        if (bottom <= top) return
        g.paint = GradientPaint(0f, top, Color(from, true), 0f, bottom, Color(to, true))
        g.fill(Rectangle2D.Float(0f, top, image.width.toFloat(), bottom - top))
    }

    override fun sprite(image: JunctionImage, x: Float, y: Float, w: Float, h: Float, tint: Int, alpha: Float) {
        val picture = if (tint ushr 24 == 0) pictureOf(image) else TINTED.getOrPut(image to tint) { tinted(pictureOf(image), tint) }
        g.composite = AlphaComposite.SrcOver.derive(alpha.coerceIn(0f, 1f))
        val place = AffineTransform(w / picture.width.toDouble(), 0.0, 0.0, h / picture.height.toDouble(), x.toDouble(), y.toDouble())
        g.drawImage(picture, place, null)
        g.composite = AlphaComposite.SrcOver
    }

    private fun tinted(from: BufferedImage, tint: Int) =
        BufferedImage(from.width, from.height, BufferedImage.TYPE_INT_ARGB).apply {
            createGraphics().run {
                drawImage(from, 0, 0, null)
                composite = AlphaComposite.SrcAtop
                color = Color(tint, true)
                fillRect(0, 0, from.width, from.height)
                dispose()
            }
        }

    override fun layer(left: Float, top: Float, right: Float, bottom: Float, alpha: Float) {
        val layer = BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_ARGB)
        saved.addLast(Saved(g, g.transform, layer, alpha))
        g = graphics(layer)
    }

    override fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) {
        saved.addLast(Saved(g, g.transform, null, 1f))
        g.transform(AffineTransform(a, b, c, d, e, f))
    }

    override fun restore() {
        val last = saved.removeLast()
        g = last.g
        g.transform = last.transform
        last.layer?.let {
            g.composite = AlphaComposite.SrcOver.derive(last.alpha)
            g.drawImage(it, 0, 0, null)
            g.composite = AlphaComposite.SrcOver
        }
    }

    override fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, stroke: Float, color: Int) {
        g.paint = Color(color, true)
        val shape = RoundRectangle2D.Float(x, y, w, h, 2 * radius, 2 * radius)
        if (stroke > 0f) {
            g.stroke = BasicStroke(stroke)
            g.draw(shape)
        } else {
            g.fill(shape)
        }
    }

    override fun text(text: String, x: Float, y: Float, size: Float, color: Int) {
        g.paint = Color(color, true)
        g.fill(font.deriveFont(size).createGlyphVector(g.fontRenderContext, text).getOutline(x, y))
    }

    override fun textWidth(text: String, size: Float): Float =
        font.deriveFont(size).getStringBounds(text, g.fontRenderContext).width.toFloat()

    private companion object {
        val TINTED = HashMap<Pair<JunctionImage, Int>, BufferedImage>()
    }
}
