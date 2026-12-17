package fr.hexoria.volt.ev

/**
 * A charger name a driver can read. Many IRVE rows carry an identifier where the name should be ("LFR3108EVCP02",
 * "Tohmo/83989879-…"): those are replaced by the network, or null when there is none so the screen uses its own
 * generic wording. Real names are only trimmed of their spaces.
 */
object ChargerNames {
    private val UUID_PART = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}")
    private val CODE = Regex("^[A-Z0-9*_\\-]{6,}$")

    @JvmStatic
    fun readable(name: String?, network: String?): String? {
        val n = name?.trim().orEmpty()
        return if (n.isEmpty() || isIdentifier(n)) network?.trim()?.ifEmpty { null } else n
    }

    @JvmStatic
    fun readable(station: ChargingStation): String? = readable(station.name, station.network)

    internal fun isIdentifier(name: String): Boolean {
        if (UUID_PART.containsMatchIn(name)) return true
        // A single token made of capitals and digits, with at least three digits: an EVSE or station code.
        return CODE.matches(name) && name.count { it.isDigit() } >= MIN_DIGITS
    }

    private const val MIN_DIGITS = 3
}
