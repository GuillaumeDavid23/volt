package fr.hexoria.volt.ev

/** How Volt names the route stops it adds for charging, so the screens can tell them from the user's own stops. */
object ChargingStopMarks {
    const val TITLE_PREFIX = "⚡ "

    @JvmStatic
    fun title(stationName: String): String = TITLE_PREFIX + stationName

    @JvmStatic
    fun isChargingStop(title: String?): Boolean = title?.startsWith(TITLE_PREFIX) == true
}
