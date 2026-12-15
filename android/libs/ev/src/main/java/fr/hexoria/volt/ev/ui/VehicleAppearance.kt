package fr.hexoria.volt.ev.ui

/** Shape of the position marker drawn by the map engine. */
enum class MarkerStyle(val key: String) {
    CAR("car"),
    ARROW("arrow"),
}

/**
 * Vehicle colors offered in Settings. [argb] tints the marker; [haloArgb] is the translucent glow drawn
 * under it. Dark bodies get a light halo so the marker stays visible on the night map.
 */
@Suppress("MagicNumber")
enum class VehicleColor(val key: String, val argb: Int, val haloArgb: Int) {
    ELECTRIC_BLUE("electric_blue", 0xFF1E8BFF.toInt(), 0x7322A6FF),
    WHITE("white", 0xFFF2F4F7.toInt(), 0x66BFE4FF),
    BLACK("black", 0xFF353A42.toInt(), 0x66BFE4FF),
    GRAY("gray", 0xFF8C95A1.toInt(), 0x66BFE4FF),
    RED("red", 0xFFE3262F.toInt(), 0x73FF4B55),
    GREEN("green", 0xFF22C98A.toInt(), 0x7330E0A0),
    YELLOW("yellow", 0xFFFFC21A.toInt(), 0x73FFD24D),
    ORANGE("orange", 0xFFFF7A1A.toInt(), 0x73FF9040),
    VIOLET("violet", 0xFF8B5CF6.toInt(), 0x73A07CFF),
    ;

    companion object {
        fun fromKey(key: String?): VehicleColor? = entries.firstOrNull { it.key == key }
    }
}

/** Position marker preferences. Unknown or missing saved values fall back to [DEFAULT]. */
data class VehicleAppearance(
    val style: MarkerStyle = MarkerStyle.CAR,
    val color: VehicleColor = VehicleColor.ELECTRIC_BLUE,
    val halo: Boolean = true,
) {
    /** Halo color for the engine, 0 when the halo is off. */
    val haloArgb: Int get() = if (halo) color.haloArgb else 0

    companion object {
        @JvmField
        val DEFAULT = VehicleAppearance()

        @JvmStatic
        fun fromKeys(style: String?, color: String?, halo: Boolean?): VehicleAppearance = VehicleAppearance(
            style = MarkerStyle.entries.firstOrNull { it.key == style } ?: DEFAULT.style,
            color = VehicleColor.fromKey(color) ?: DEFAULT.color,
            halo = halo ?: DEFAULT.halo,
        )
    }
}
