package fr.hexoria.volt.app.data

import app.organicmaps.sdk.Framework
import java.io.File

/** Dates carried by the offline data itself, shown in « Mises à jour ». None is a date of field verification. */
object VoltDataDates {
    private val MAP_VERSION_DIR = Regex("^(\\d{2})(\\d{2})(\\d{2})$")

    /** Newest map folder holding a downloaded region, as dd/MM/yyyy. */
    fun mapsVersion(): String? = File(Framework.nativeGetWritableDir())
        .listFiles { f -> f.isDirectory && MAP_VERSION_DIR.matches(f.name) }.orEmpty()
        .filter { dir ->
            dir.listFiles { f -> f.name.endsWith(".mwm") && !f.name.startsWith("World") }?.isNotEmpty() ==
                true
        }
        .maxOfOrNull { it.name }
        ?.let { MAP_VERSION_DIR.matchEntire(it)!!.destructured.let { (y, m, d) -> "$d/$m/20$y" } }

    /** 2026-12-18 → 18/12/2026; anything else is shown as is. */
    internal fun frenchDate(iso: String): String {
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(iso) ?: return iso
        val (y, mo, d) = m.destructured
        return "$d/$mo/$y"
    }
}
