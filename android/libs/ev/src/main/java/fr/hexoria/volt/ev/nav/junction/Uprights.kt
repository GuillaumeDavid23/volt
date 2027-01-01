package fr.hexoria.volt.ev.nav.junction

/** Everything that stands on the ground, in flat arrays: the painter sorts them at each frame without allocating. */
@Suppress("LongParameterList")
internal class Uprights private constructor(
    val x: FloatArray,
    val z: FloatArray,
    val kind: IntArray,
    val index: IntArray,
    val part: IntArray,
    val noseX: Float,
    val noseZ: Float,
) {
    val size: Int get() = x.size

    /** Meters ahead of the camera from which it may show. A rail goes on after its first point. */
    fun reach(i: Int): Float = if (kind[i] == RAIL) -6f * RAIL_PART else 1f

    companion object {
        const val TREE = 0
        const val RAIL = 1
        const val NOSE = 2
        const val GANTRY = 3

        /** Pieces of a guard rail that are drawn at once. */
        const val RAIL_PART = 4

        fun of(scene: JunctionScene): Uprights {
            val x = ArrayList<Float>()
            val z = ArrayList<Float>()
            val tags = ArrayList<IntArray>()
            fun add(atX: Float, atZ: Float, kind: Int, index: Int, part: Int) {
                x += atX
                z += atZ
                tags += intArrayOf(kind, index, part)
            }
            scene.trees.forEachIndexed { i, t -> add(t.x, t.z, TREE, i, 0) }
            scene.rails.forEachIndexed { i, line ->
                for (k in 0 until line.size / 2 - 1 step RAIL_PART) add(line[2 * k], line[2 * k + 1], RAIL, i, k)
            }
            val g = scene.gore
            val last = if (g == null) 0 else 2 * (g.size - 1)
            val noseX = if (g == null) 0f else (g.left[last] + g.right[last]) / 2
            val noseZ = if (g == null) 0f else (g.left[last + 1] + g.right[last + 1]) / 2
            if (g != null) add(noseX, noseZ, NOSE, 0, 0)
            if (scene.signs.isNotEmpty()) {
                val at = scene.approach.axis.at(scene.signAt, Pose())
                add(at.x, at.z, GANTRY, 0, 0)
            }
            return Uprights(
                x.toFloatArray(),
                z.toFloatArray(),
                IntArray(tags.size) { tags[it][0] },
                IntArray(tags.size) { tags[it][1] },
                IntArray(tags.size) { tags[it][2] },
                noseX,
                noseZ,
            )
        }
    }
}
