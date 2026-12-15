package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.ui.MarkerStyle
import fr.hexoria.volt.ev.ui.VehicleAppearance

/** Saves the position marker preferences and sends them to the map engine. */
object VehicleAppearanceStore {
    private const val KEY_STYLE = "volt_marker_style"
    private const val KEY_COLOR = "volt_marker_color"
    private const val KEY_HALO = "volt_marker_halo"

    @JvmStatic
    fun load(context: Context): VehicleAppearance {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val halo = if (prefs.contains(KEY_HALO)) prefs.getBoolean(KEY_HALO, true) else null
        return VehicleAppearance.fromKeys(prefs.getString(KEY_STYLE, null), prefs.getString(KEY_COLOR, null), halo)
    }

    fun save(context: Context, appearance: VehicleAppearance) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putString(KEY_STYLE, appearance.style.key)
            putString(KEY_COLOR, appearance.color.key)
            putBoolean(KEY_HALO, appearance.halo)
        }
        applyToMap(appearance)
    }

    /** Applies the saved marker. Call once the native framework is initialized. */
    @JvmStatic
    fun apply(context: Context) = applyToMap(load(context))

    private fun applyToMap(appearance: VehicleAppearance) {
        Framework.nativeSetVehicleMarker(
            appearance.style == MarkerStyle.CAR,
            "car_${appearance.color.key}.png",
            appearance.color.argb,
            appearance.haloArgb,
        )
    }
}
