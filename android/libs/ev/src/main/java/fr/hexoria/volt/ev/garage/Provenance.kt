package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.DataOrigin

/**
 * Where a figure comes from. Shared by the garage, the energy model, the cost and toll engines: the UI shows it next
 * to the value and only [MEASURED] may be presented as a measure (docs/volt/VISION_PRODUCT.md, principle 7).
 */
enum class Provenance {
    /** Read from the vehicle (OBD2) or observed on a finished trip. */
    MEASURED,

    /** Published by the manufacturer or a catalogue copying it (WLTP, datasheet). */
    MANUFACTURER,

    /** Third-party data source (charger operator, toll tariff file, fuel price feed). */
    PROVIDER,

    /** Typed by the driver. */
    MANUAL,

    /** Computed by VoltNav from a model or a cautious default. */
    ESTIMATED,

    /** Produced by a simulator: never a measure, never shown outside test screens. */
    SIMULATED,

    /** Nobody knows. A value with this provenance is never used in a calculation. */
    UNKNOWN,
    ;

    /** Only figures that can enter range, planning and cost calculations. */
    val usableInCalculations: Boolean get() = this != UNKNOWN

    companion object {
        @JvmStatic
        fun of(origin: DataOrigin): Provenance = when (origin) {
            DataOrigin.MEASURED -> MEASURED
            DataOrigin.ESTIMATED -> ESTIMATED
            DataOrigin.SIMULATED -> SIMULATED
            DataOrigin.MANUAL -> MANUAL
        }
    }
}

/**
 * A value with its provenance. [source] cites where it was read (for example "ev-database.org car 1836"), so a
 * reviewer can check it; [asOfMs] dates prices and tariffs, which change.
 */
data class Sourced<out T : Any>(
    val value: T,
    val provenance: Provenance,
    val source: String? = null,
    val asOfMs: Long? = null,
) {
    companion object {
        @JvmStatic
        fun <T : Any> manual(value: T): Sourced<T> = Sourced(value, Provenance.MANUAL)

        @JvmStatic
        fun <T : Any> manufacturer(value: T, source: String): Sourced<T> =
            Sourced(value, Provenance.MANUFACTURER, source)

        @JvmStatic
        fun <T : Any> estimated(value: T, source: String? = null): Sourced<T> =
            Sourced(value, Provenance.ESTIMATED, source)
    }
}

/** Picks the first known value in preference order: measured, then typed by the driver, then catalogue, then model. */
fun <T : Any> preferred(vararg candidates: Sourced<T>?): Sourced<T>? {
    val known = candidates.filterNotNull().filter { it.provenance.usableInCalculations }
    return PREFERENCE.firstNotNullOfOrNull { p -> known.firstOrNull { it.provenance == p } }
}

private val PREFERENCE = listOf(
    Provenance.MEASURED,
    Provenance.MANUAL,
    Provenance.MANUFACTURER,
    Provenance.PROVIDER,
    Provenance.ESTIMATED,
    Provenance.SIMULATED,
)
