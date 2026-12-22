package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import fr.hexoria.volt.ev.places.ShortcutKind

/** Whether the car usually charges at home and at work, and how fast. Kept on the phone with those places. */
object VoltUsualCharge {
    private const val PREFS = "volt_places"

    /** Power of the usual charge at [kind], kW; null when the driver did not say there is one. */
    fun kw(context: Context, kind: ShortcutKind): Double? =
        prefs(context).getFloat(key(kind), 0f).toDouble().takeIf { it > 0 }

    fun set(context: Context, kind: ShortcutKind, kw: Double?) = prefs(context).edit {
        if (kw == null) remove(key(kind)) else putFloat(key(kind), kw.toFloat())
    }

    private fun key(kind: ShortcutKind) = "charge_" + kind.key

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
