package fr.hexoria.volt.ev

/**
 * Why a charger is shown « à confirmer »: what its open data says against it, never a test on the spot. Such a charger
 * stays on the map, and the planner and « la plus proche » take it only after the confirmed ones
 * (docs/volt/MAP_CHARGERS.md).
 */
enum class ChargerDoubt(val letter: Char) {
    /** Its IRVE id is the operator's prefix alone: a record cut short by its producer. */
    ID_CUT_SHORT('I'),

    /** Its IRVE record was not updated for [IrveDoubts.OLD_YEARS] years. */
    NOT_UPDATED('O'),

    /** The file of its producer was not published again for [IrveDoubts.STALE_YEARS] years. */
    NOT_REPUBLISHED('S'),

    /** Mapped in OpenStreetMap only: the IRVE file has no charger there. */
    OSM_ONLY('M'),
    ;

    companion object {
        /** The letters of a pack column, unknown ones left out (a newer pack may say more). */
        fun of(letters: String): Set<ChargerDoubt> = entries.filterTo(mutableSetOf()) { it.letter in letters }

        fun letters(doubts: Set<ChargerDoubt>): String =
            entries.filter { it in doubts }.joinToString("") { "${it.letter}" }
    }
}

/** The doubts of an IRVE station, the same as `station_doubts` of tools/volt/irve_pack.py. */
object IrveDoubts {
    const val OLD_YEARS = 3
    const val STALE_YEARS = 2

    /** An id is FR, three characters of the operator, P and at least one more. */
    private const val SHORT_ID = 6

    /**
     * @param updated newest `date_maj` of its points, [published] newest `datagouv_last_modified`, [newest] the
     * newest of the whole file; all as yyyy-MM-dd, an empty one says nothing.
     */
    fun of(id: String, updated: String, published: String, newest: String): Set<ChargerDoubt> = buildSet {
        if (id.replace("*", "").length <= SHORT_ID) add(ChargerDoubt.ID_CUT_SHORT)
        if (newest.isNotEmpty() && updated.isNotEmpty() && updated < yearsBefore(newest, OLD_YEARS)) {
            add(ChargerDoubt.NOT_UPDATED)
        }
        if (newest.isNotEmpty() && published.isNotEmpty() && published < yearsBefore(newest, STALE_YEARS)) {
            add(ChargerDoubt.NOT_REPUBLISHED)
        }
    }

    /** The same day [years] earlier; 29 February falls back to the 28th, as in the script. */
    internal fun yearsBefore(day: String, years: Int): String {
        val (y, m, d) = day.take(DATE_LENGTH).split('-').map { it.toInt() }
        val dd = if (m == FEBRUARY) minOf(d, LAST_SURE_DAY) else d
        return "%04d-%02d-%02d".format(java.util.Locale.ROOT, y - years, m, dd)
    }

    private const val DATE_LENGTH = 10
    private const val FEBRUARY = 2
    private const val LAST_SURE_DAY = 28
}
