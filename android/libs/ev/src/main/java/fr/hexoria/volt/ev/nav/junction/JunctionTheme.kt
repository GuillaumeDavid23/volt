package fr.hexoria.volt.ev.nav.junction

/** Colors of the view, as RGB. The route has the colors of the map, in data/styles/vehicle. */
@Suppress("LongParameterList")
class JunctionTheme private constructor(
    val night: Boolean,
    val skyTop: Int,
    val skyMiddle: Int,
    val skyLow: Int,
    val haze: Int,
    val ground: Int,
    val groundDark: Int,
    val groundLight: Int,
    val asphalt: Int,
    val shoulder: Int,
    val line: Int,
    val steel: Int,
    val steelDark: Int,
    val steelLight: Int,
    val leaf: Int,
    val leafDark: Int,
    val leafLight: Int,
    val trunk: Int,
    val route: Int,
    val routeEdge: Int,
    val chevron: Int,
) {
    companion object {
        val DAY = JunctionTheme(
            night = false,
            skyTop = 0x3E86D3, skyMiddle = 0x9CC6EC, skyLow = 0xEAF1F3, haze = 0xC4D3CE,
            ground = 0x7D9656, groundDark = 0x47632F, groundLight = 0xBDBF7C,
            asphalt = 0x5D6167, shoulder = 0x6A6E73, line = 0xF4F5F2,
            steel = 0xB4BBC1, steelDark = 0x6D757D, steelLight = 0xEEF2F4,
            leaf = 0x456833, leafDark = 0x17301C, leafLight = 0x93AC58, trunk = 0x5E5142,
            route = 0x0B63E5, routeEdge = 0x062B66, chevron = 0xFFFFFF,
        )
        val NIGHT = JunctionTheme(
            night = true,
            skyTop = 0x040810, skyMiddle = 0x0B1629, skyLow = 0x22344F, haze = 0x17243A,
            ground = 0x0F1A1C, groundDark = 0x060C0D, groundLight = 0x26372E,
            asphalt = 0x20252D, shoulder = 0x262B34, line = 0xC9D3DE,
            steel = 0x566172, steelDark = 0x252D39, steelLight = 0xA9B6C8,
            leaf = 0x142621, leafDark = 0x060D10, leafLight = 0x2E4A3C, trunk = 0x1C2024,
            route = 0x2BC4FF, routeEdge = 0x041A29, chevron = 0xF2FDFF,
        )
    }
}
