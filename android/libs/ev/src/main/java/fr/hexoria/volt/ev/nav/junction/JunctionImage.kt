package fr.hexoria.volt.ev.nav.junction

/** An image made by [JunctionArt], as ARGB pixels. Smaller copies come with it: far things need less detail. */
class JunctionImage(val width: Int, val height: Int, pixels: IntArray) {
    /** Half the size, null when the image is already tiny. */
    val half: JunctionImage? = if (min(width, height) >= SMALLEST) halved(pixels) else null

    /** Memory of the image and of its smaller copies. */
    val bytes: Int get() = width * height * 4 + (half?.bytes ?: 0)

    /** The image of the platform, made at the first use. */
    @Volatile
    private var made: Any? = null
    private var source: IntArray? = pixels

    /** The image for this platform. The pixels are dropped once it is made: one copy is enough. */
    @Synchronized
    fun shared(make: (IntArray) -> Any): Any = made ?: make(checkNotNull(source)).also {
        made = it
        source = null
    }

    /** The copy that has at least [wanted] pixels in height, when there is one. */
    fun near(wanted: Float): JunctionImage {
        var image = this
        while (true) {
            val next = image.half ?: return image
            if (next.height < wanted) return image
            image = next
        }
    }

    private fun halved(from: IntArray): JunctionImage {
        val w = width / 2
        val h = height / 2
        return JunctionImage(
            w,
            h,
            IntArray(w * h) {
                val at = (it / w) * 2 * width + (it % w) * 2
                average(from[at], from[at + 1], from[at + width], from[at + width + 1])
            },
        )
    }

    /** Colors count as much as they show: a transparent pixel has no color. */
    private fun average(a: Int, b: Int, c: Int, d: Int): Int {
        val alpha = (a ushr 24) + (b ushr 24) + (c ushr 24) + (d ushr 24)
        if (alpha == 0) return 0
        fun part(shift: Int): Int {
            fun of(color: Int) = ((color ushr shift) and 0xFF) * (color ushr 24)
            return (of(a) + of(b) + of(c) + of(d)) / alpha shl shift
        }
        return (alpha / 4 shl 24) or part(16) or part(8) or part(0)
    }

    private fun min(a: Int, b: Int) = if (a < b) a else b

    private companion object {
        const val SMALLEST = 16
    }
}
