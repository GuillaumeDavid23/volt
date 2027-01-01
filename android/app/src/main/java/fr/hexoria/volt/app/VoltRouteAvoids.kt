package fr.hexoria.volt.app

import android.view.View
import androidx.annotation.IdRes
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.util.Config
import fr.hexoria.volt.ev.routing.AvoidPreset

/**
 * VoltNav's own things to avoid by car, next to the tolls and motorways of the route options: Paris, the big cities
 * and the small roads. Avoided when the detour stays reasonable, never forbidden. Main thread only.
 */
object VoltRouteAvoids {
    enum class Avoid(@param:IdRes val button: Int) {
        MINOR_ROADS(R.id.volt_avoid_minor_roads_btn),
        PARIS(R.id.volt_avoid_paris_btn),
        BIG_CITIES(R.id.volt_avoid_cities_btn),
    }

    /** What was avoided before the first change of the options screen; null while nothing was touched. */
    private var before: Set<Avoid>? = null

    @JvmStatic
    fun current(): Set<Avoid> {
        val presets = VoltAvoidAreas.presets()
        return Avoid.entries.filterTo(mutableSetOf()) {
            when (it) {
                Avoid.MINOR_ROADS -> Config.isVoltAvoidMinorRoads()
                Avoid.PARIS -> AvoidPreset.PARIS in presets
                Avoid.BIG_CITIES -> AvoidPreset.BIG_CITIES in presets
            }
        }
    }

    /** Takes effect at the next route: the caller asks for it once its screen is left. */
    @JvmStatic
    fun set(avoid: Avoid, on: Boolean) = when (avoid) {
        Avoid.MINOR_ROADS -> Config.setVoltAvoidMinorRoads(on)
        Avoid.PARIS -> VoltAvoidAreas.setPreset(AvoidPreset.PARIS, on)
        Avoid.BIG_CITIES -> VoltAvoidAreas.setPreset(AvoidPreset.BIG_CITIES, on)
    }

    /** The switches of the route options screen, for the car only. */
    @JvmStatic
    fun bind(root: View, router: Router) {
        val on = if (router == Router.Vehicle) current() else null
        for (avoid in Avoid.entries) {
            val button = root.findViewById<SwitchCompat>(avoid.button)
            (button.parent as View).isVisible = on != null
            button.setOnCheckedChangeListener(null)
            button.isChecked = on != null && avoid in on
            button.jumpDrawablesToCurrentState()
            button.setOnCheckedChangeListener { _, checked ->
                if (before == null) before = current()
                set(avoid, checked)
                // The phone refused it: the switch shows what is really avoided.
                if (avoid in current() != checked) button.isChecked = !checked
            }
        }
    }

    /** The options screen is left: whether the car's route has to be built again. */
    @JvmStatic
    fun takeChanged(): Boolean {
        val old = before ?: return false
        before = null
        return old != current()
    }

    /** How many options of [router] are on: the badge of the route panel. */
    @JvmStatic
    fun countWithRoads(router: Router): Int =
        RoutingOptions.getActiveRoadTypes(router).size + if (router == Router.Vehicle) current().size else 0

    /**
     * Everything the driver asks the router to avoid by car, and when they leave: another answer means another choice
     * of routes.
     */
    internal fun routingKey(): String {
        val avoided = RoutingOptions.getActiveRoadTypes(Router.Vehicle).sorted() + current().sorted()
        return (avoided + listOf(VoltDeparture.key).filter { it.isNotEmpty() }).joinToString(",")
    }
}
