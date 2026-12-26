package fr.hexoria.volt.ev.nav.junction

/**
 * How much the view draws. The roads, the lanes, the route and the signs are the same at every level: only the
 * surroundings, the materials and the number of images a second change.
 */
enum class JunctionQuality(
    /** Share of the trees that are drawn. */
    internal val trees: Float,
    /** Pixels of the ground materials, 0 for plain colors. */
    internal val ground: Int,
    /** Pixels of a tree. */
    internal val tree: Int,
    /** Shadows on the ground, clouds, and the shape of the guard rails. */
    internal val fine: Boolean,
    /** Shortest time between two images. */
    val frameMs: Long,
) {
    LOW(0.35f, 0, 64, false, 33),
    MEDIUM(0.7f, 256, 128, true, 33),
    HIGH(1f, 512, 256, true, 16),
    ;

    /** The level below, or this one when it is the lowest. */
    val lower: JunctionQuality get() = entries[(ordinal - 1).coerceAtLeast(0)]
}

/** Lowers the quality when the device does not keep up. It never goes up again: no switching back and forth. */
class JunctionPace(start: JunctionQuality) {
    var quality = start
        private set
    private var frames = 0
    private var late = 0

    /** True when the level has just changed. [seconds] is the time since the previous image. */
    fun onFrame(seconds: Float): Boolean {
        frames++
        if (seconds * 1000 > quality.frameMs * LATE + 4) late++
        if (frames < WINDOW) return false
        val slow = late > WINDOW / 3 && quality != quality.lower
        if (slow) quality = quality.lower
        frames = 0
        late = 0
        return slow
    }

    private companion object {
        const val WINDOW = 45
        const val LATE = 1.6f
    }
}
