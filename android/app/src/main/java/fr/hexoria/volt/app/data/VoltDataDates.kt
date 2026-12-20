package fr.hexoria.volt.app.data

import android.content.Context
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.app.places.VoltPlacesStore
import java.io.File

/**
 * One line per offline data type with the date of its data, for « Cartes et affichage ». Each date is the one the
 * data itself carries (map version, BAN batch, pack build, IRVE file); « — » when the type is absent. None of them is
 * a date of field verification.
 */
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

    /** Background thread: reads the packs through the native search. */
    fun summary(context: Context): String {
        val packs = VoltPlacesStore.installed(context)
        fun newest(addresses: Boolean) = packs.filter { !it.isNationalIndex && it.isAddresses == addresses }
            .maxOfOrNull { it.generated.take(10) }
            ?.let(::frenchDate)
        val none = context.getString(R.string.volt_data_date_none)
        return context.getString(
            R.string.volt_data_dates,
            mapsVersion() ?: none,
            newest(addresses = true) ?: none,
            newest(addresses = false) ?: none,
            VoltRouteCharging.packDate?.let(::frenchDate) ?: none,
        )
    }

    /** 2026-12-18 → 18/12/2026; anything else is shown as is. */
    internal fun frenchDate(iso: String): String {
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})").find(iso) ?: return iso
        val (y, mo, d) = m.destructured
        return "$d/$mo/$y"
    }
}
