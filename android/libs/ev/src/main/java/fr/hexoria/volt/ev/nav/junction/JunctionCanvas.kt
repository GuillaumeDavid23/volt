package fr.hexoria.volt.ev.nav.junction

/**
 * The few drawing calls the view needs. The phone, the car screen and the computer each have a thin one, so that the
 * image is the same everywhere. Colors are ARGB.
 */
interface JunctionCanvas {
    /** [xy] holds [count] points. */
    fun polygon(xy: FloatArray, count: Int, color: Int)

    /** A rectangle from [top] to [bottom], as wide as the view, going from one color to the other. */
    fun verticalGradient(top: Float, bottom: Float, from: Int, to: Int)

    /** A soft light. */
    fun glow(x: Float, y: Float, radius: Float, color: Int)

    fun ellipse(x: Float, y: Float, rx: Float, ry: Float, color: Int)

    /** Later calls use the plane of a sign: x' = a x + c y + e, y' = b x + d y + f. Ended by [restore]. */
    @Suppress("LongParameterList")
    fun transform(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float)

    fun restore()

    /** Filled when [stroke] is 0. */
    @Suppress("LongParameterList")
    fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float, stroke: Float, color: Int)

    /** [y] is the baseline. The typeface is a bold one, close to the one of road signs. */
    fun text(text: String, x: Float, y: Float, size: Float, color: Int)

    fun textWidth(text: String, size: Float): Float
}
