package fr.hexoria.volt.app.ui.home

import android.content.Context
import androidx.core.content.edit
import fr.hexoria.volt.ev.places.PlaceShortcut
import fr.hexoria.volt.ev.places.PlaceShortcutCodec
import fr.hexoria.volt.ev.places.ShortcutKind

/** Home and Work, kept in local preferences only (never sent anywhere). */
object VoltPlaceStore {
    private const val PREFS = "volt_places"

    /** Called after Home or Work changes, e.g. to refresh the collapsed home sheet. */
    var onChanged: (() -> Unit)? = null

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun get(context: Context, kind: ShortcutKind): PlaceShortcut? =
        PlaceShortcutCodec.decode(kind, prefs(context).getString(kind.key, null))

    fun set(context: Context, place: PlaceShortcut) {
        prefs(context).edit { putString(place.kind.key, PlaceShortcutCodec.encode(place)) }
        onChanged?.invoke()
    }

    fun clear(context: Context, kind: ShortcutKind) {
        prefs(context).edit { remove(kind.key) }
        onChanged?.invoke()
    }
}
