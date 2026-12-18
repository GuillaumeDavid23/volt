package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.range.RangeEstimate
import java.util.Locale

/**
 * What the driver read on the car's own dashboard at one moment, typed in the OBD2 lab during a road test. Any field
 * may be left empty.
 */
data class DashboardNote(
    val atMs: Long,
    val socPercent: Double? = null,
    val rangeKm: Double? = null,
    val outsideTempC: Double? = null,
)

/**
 * One line per dashboard note, with every OBD2 value read at that moment (even the ones kept out of the calculations)
 * and VoltNav's own range: the material to compare the code with the car (Alpha 4 field tests). No address, no
 * position, no vehicle identifier.
 */
object FieldRecord {
    const val FILE_NAME = "voltnav-releves-tableau-de-bord.csv"

    @JvmField
    val HEADER: String = (
        listOf("time_ms", "dash_soc", "dash_range_km", "dash_outside_c") +
            Signal.entries.flatMap { listOf("obd_${it.name.lowercase()}", "obd_${it.name.lowercase()}_age_s") } +
            listOf(
                "voltnav_range_km",
                "range_low_km",
                "range_high_km",
                "energy_kwh",
                "energy_basis",
                "consumption_basis",
                "wh_km",
                "energy_check",
                "energy_check_levels",
            )
        ).joinToString(",")

    @JvmStatic
    fun row(
        note: DashboardNote,
        readings: Map<Signal, ObdReading>,
        range: RangeEstimate?,
        energyCheck: EnergyCheck.Result?,
        checkedLevels: List<Int>,
    ): String {
        val obd = Signal.entries.flatMap { s ->
            val r = readings[s]
            listOf(num(r?.value), r?.let { ((note.atMs - it.timestampMs) / MS_PER_S).toString() } ?: "")
        }
        return (
            listOf(note.atMs.toString(), num(note.socPercent), num(note.rangeKm), num(note.outsideTempC)) + obd +
                listOf(
                    num(range?.km),
                    num(range?.lowKm),
                    num(range?.highKm),
                    num(range?.energyKwh),
                    range?.energyBasis?.name ?: "",
                    range?.consumptionBasis?.name ?: "",
                    num(range?.whKm),
                    energyCheck?.name ?: "",
                    checkedLevels.joinToString(" "),
                )
            ).joinToString(",")
    }

    private fun num(v: Double?) = v?.let { String.format(Locale.ROOT, "%.3f", it) } ?: ""

    private const val MS_PER_S = 1000L
}
