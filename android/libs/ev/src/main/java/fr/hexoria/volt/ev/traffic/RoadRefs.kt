package fr.hexoria.volt.ev.traffic

/** The numbers of roads, written each in its own way by the feeds and by the map. */
object RoadRefs {
    /** `A0016` → `A16`, `N0025` → `N25`, `D 8` → `D8`, `RN 25` → `N25`. Other strings are kept trimmed. */
    fun normalise(raw: String): String? {
        val compact = raw.replace(" ", "").uppercase()
        if (compact.isEmpty()) return null
        val match = ROAD_REF.matchEntire(compact) ?: return compact
        val prefix = match.groupValues[1].removePrefix("R")
        val number = match.groupValues[2].trimStart('0').ifEmpty { "0" }
        return prefix + number + match.groupValues[3]
    }

    private val ROAD_REF = Regex("^(A|N|D|RN|RD|M|E)0*(\\d+)([A-Z]?)$")
}
