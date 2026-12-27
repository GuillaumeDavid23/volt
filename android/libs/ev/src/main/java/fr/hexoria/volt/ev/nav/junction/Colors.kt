package fr.hexoria.volt.ev.nav.junction

internal const val OPAQUE = 0xFF shl 24

internal fun lerp(from: Float, to: Float, k: Float) = from + (to - from) * k

internal fun smooth(from: Float, to: Float, x: Float): Float {
    val k = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return k * k * (3 - 2 * k)
}

/** Always the same value between 0 and 1 for the same place. */
internal fun noise(x: Int, y: Int): Float {
    var h = x * 374761393 + y * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

/** RGB between two colors. */
internal fun mixed(from: Int, to: Int, k: Float): Int {
    fun part(shift: Int): Int {
        val p = (from ushr shift) and 0xFF
        return (p + (((to ushr shift) and 0xFF) - p) * k).toInt().coerceIn(0, 255) shl shift
    }
    return part(16) or part(8) or part(0)
}

internal fun scaled(color: Int, k: Float): Int {
    fun part(shift: Int) = (((color ushr shift) and 0xFF) * k).toInt().coerceIn(0, 255) shl shift
    return part(16) or part(8) or part(0)
}

/** [color] with this opacity, from 0 to 1. */
internal fun see(color: Int, alpha: Float) = ((alpha * 255).toInt().coerceIn(0, 255) shl 24) or (color and 0xFFFFFF)
