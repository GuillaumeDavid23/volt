package fr.hexoria.volt.ev.places

/**
 * Color of a bookmark list in My places, picked from the list id so a list keeps the same color on
 * every screen and on every platform. Values are 0xAARRGGBB.
 */
object ListPalette {
    val COLORS: List<Long> = listOf(
        0xFF0EA5E9,
        0xFF22C55E,
        0xFFF59E0B,
        0xFFEF4444,
        0xFFA855F7,
        0xFF14B8A6,
    )

    fun colorOf(listId: Long): Long = COLORS[Math.floorMod(listId, COLORS.size.toLong()).toInt()]
}
