package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager

/**
 * Values of the default preferences that only make sense together (the open charge, its cost, the trip's snapshot, the
 * level): inside [together] they are written in one commit, so a death at any moment leaves either all the old ones or
 * all the new ones. Main thread only.
 */
internal object VoltSavedState {
    /** What [together] will write, null when none is under way. A null value removes the key. */
    private var pending: MutableMap<String, Any?>? = null

    /** Everything [put] by [block] is on disk when this returns, or nothing if [block] throws. */
    fun <T> together(context: Context, block: () -> T): T {
        if (pending != null) return block()
        val values = LinkedHashMap<String, Any?>()
        pending = values
        val result = try {
            block()
        } finally {
            pending = null
        }
        write(context, values)
        return result
    }

    fun put(context: Context, vararg values: Pair<String, Any?>) {
        pending?.putAll(values) ?: write(context, values.toMap())
    }

    /** The text of [key], as it will be once [together] is written. */
    fun string(context: Context, key: String): String? {
        val waiting = pending
        return if (waiting != null && key in waiting) waiting[key] as String? else prefs(context).getString(key, null)
    }

    // commit(): the next line of code may be a crash, the save must be on disk.
    private fun write(context: Context, values: Map<String, Any?>) {
        if (values.isEmpty()) return
        prefs(context).edit(commit = true) {
            values.forEach { (key, value) ->
                when (value) {
                    null -> remove(key)
                    is String -> putString(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    else -> error("Unsupported value for $key: $value")
                }
            }
        }
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
