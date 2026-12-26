package fr.hexoria.volt.ev.nav.junction

/** Colors of the view, as RGB. The route keeps the colors of the map: blue by day, cyan at night. */
@Suppress("LongParameterList")
class JunctionTheme private constructor(
    val night: Boolean,
    val skyTop: Int,
    val skyLow: Int,
    val haze: Int,
    val hillFar: Int,
    val hillNear: Int,
    val ground: Int,
    val groundPatch: Int,
    val asphalt: Int,
    val shoulder: Int,
    val line: Int,
    val rail: Int,
    val post: Int,
    val concrete: Int,
    val tree: Int,
    val treeLight: Int,
    val route: Int,
    val routeEdge: Int,
    val chevron: Int,
) {
    companion object {
        val DAY = JunctionTheme(
            night = false,
            skyTop = 0x4F93DB, skyLow = 0xDDEBF6, haze = 0xCEDEE9, hillFar = 0xA9C2CF, hillNear = 0x8FAEA9,
            ground = 0x86A263, groundPatch = 0x7A9859, asphalt = 0x6B7079, shoulder = 0x757A82, line = 0xF7F9FA,
            rail = 0xC3C9D0, post = 0x8A929C, concrete = 0xB9B9B3, tree = 0x3B6440, treeLight = 0x5D8850,
            route = 0x1470F0, routeEdge = 0x0A3F96, chevron = 0xFFFFFF,
        )
        val NIGHT = JunctionTheme(
            night = true,
            skyTop = 0x050A14, skyLow = 0x182C4E, haze = 0x14223C, hillFar = 0x0E1B34, hillNear = 0x0A1528,
            ground = 0x101A22, groundPatch = 0x0D161D, asphalt = 0x2A313B, shoulder = 0x2F3641, line = 0xD8E1EC,
            rail = 0x78869C, post = 0x546074, concrete = 0x465062, tree = 0x0D1D1F, treeLight = 0x16302F,
            route = 0x1FB4DA, routeEdge = 0x9AF0FF, chevron = 0xF2FDFF,
        )
    }
}
