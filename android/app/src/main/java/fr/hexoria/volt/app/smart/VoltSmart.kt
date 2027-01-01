package fr.hexoria.volt.app.smart

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.settings.RoadType
import app.organicmaps.sdk.util.Config
import fr.hexoria.volt.ev.routing.NavigationProfile
import fr.hexoria.volt.ev.smart.TripLimits
import fr.hexoria.volt.ev.smart.TripStyle

/**
 * The smart planner (VoltNav 6.3, docs/volt/PLANIFICATEUR_INTELLIGENT.md): its switch and what the driver told it. Off,
 * the preparation is the one of the 6.2, engine included.
 */
object VoltSmart {
    private const val ENABLED = "volt_smart_planner"
    private const val STYLE = "volt_smart_style"
    private const val EXTRA_MIN = "volt_smart_max_extra_min"
    private const val TOLL_EUR = "volt_smart_max_toll_eur"
    private const val TOTAL_EUR = "volt_smart_max_total_eur"
    private const val STOPS = "volt_smart_max_stops"
    private const val MAIN_ROADS = "volt_smart_main_roads"

    /** `Framework.nativeSetVoltLongTripAlternatives`, replaced by JVM tests. */
    internal var tellEngine: (Boolean) -> Unit = Framework::nativeSetVoltLongTripAlternatives

    /** The router's own setting, replaced by JVM tests. */
    internal var avoidsTolls: () -> Boolean = { RoutingOptions.hasOption(Router.Vehicle, RoadType.Toll) }

    fun init(context: Context) = tellEngine(isOn(context))

    fun isOn(context: Context): Boolean = prefs(context).getBoolean(ENABLED, true)

    fun setOn(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(ENABLED, on) }
        tellEngine(on)
    }

    /** What the driver prefers; before any choice here, the navigation profile they had set, if any. */
    fun style(context: Context): TripStyle {
        val chosen = prefs(context).getString(STYLE, null)
        return TripStyle.entries.firstOrNull { it.name == chosen }
            ?: when (NavigationProfile.fromSettings(Config.getVoltNavigationProfile())) {
                NavigationProfile.ECONOMIC -> TripStyle.ECONOMY
                NavigationProfile.COMFORT -> TripStyle.COMFORT
                else -> TripStyle.SMART
            }
    }

    fun setStyle(context: Context, style: TripStyle) = prefs(context).edit { putString(STYLE, style.name) }

    /** The limits of the driver; the tolls they avoid are the setting of the router, never a second one. */
    fun limits(context: Context): TripLimits = prefs(context).run {
        TripLimits(
            avoidTolls = avoidsTolls(),
            maxExtraMin = int(EXTRA_MIN),
            maxTollEur = int(TOLL_EUR)?.toDouble(),
            maxTotalEur = int(TOTAL_EUR)?.toDouble(),
            maxStops = int(STOPS),
            avoidSmallRoads = getBoolean(MAIN_ROADS, false),
        )
    }

    /** [limits] without its tolls and arrival level, which have their own settings. */
    fun setLimits(context: Context, limits: TripLimits) = prefs(context).edit {
        int(EXTRA_MIN, limits.maxExtraMin)
        int(TOLL_EUR, limits.maxTollEur?.toInt())
        int(TOTAL_EUR, limits.maxTotalEur?.toInt())
        int(STOPS, limits.maxStops)
        putBoolean(MAIN_ROADS, limits.avoidSmallRoads)
    }

    private fun SharedPreferences.int(key: String): Int? = if (contains(key)) getInt(key, 0) else null

    private fun SharedPreferences.Editor.int(key: String, value: Int?) {
        if (value == null) remove(key) else putInt(key, value)
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
