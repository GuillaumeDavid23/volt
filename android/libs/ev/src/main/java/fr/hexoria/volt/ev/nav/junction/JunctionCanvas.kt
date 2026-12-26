package fr.hexoria.volt.ev.nav.junction

/**
 * The few drawing calls the view needs. The phone, the car screen and the computer each have a thin one, so that the
 * image is the same everywhere. Colors are ARGB.
 */
interface JunctionCanvas {
    /** Adds a polygon to the current path. [xy] holds [count] points. */
    fun add(xy: FloatArray, count: Int)

    /** Fills the current path, where the polygons may overlap. It stays there until [clear]. */
    fun fill(color: Int)

    /**
     * Covers the current path with a repeated image, between two lines of the screen. [toScreen] holds the 9 numbers,
     * row by row, that send a pixel of the image to the screen, in perspective.
     */
    @Suppress("LongParameterList")
    fun texture(image: JunctionImage, toScreen: FloatArray, top: Float, bottom: Float, alpha: Float)

    fun clear()

    /** A rectangle from [top] to [bottom], as wide as the view, going from one color to the other. */
    fun verticalGradient(top: Float, bottom: Float, from: Int, to: Int)

    /** An image, with [tint] laid over its own colors as much as its alpha tells. */
    @Suppress("LongParameterList")
    fun sprite(image: JunctionImage, x: Float, y: Float, w: Float, h: Float, tint: Int, alpha: Float)

    /** Later calls are drawn together, then shown with this opacity. Ended by [restore]. */
    @Suppress("LongParameterList")
    fun layer(left: Float, top: Float, right: Float, bottom: Float, alpha: Float)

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
