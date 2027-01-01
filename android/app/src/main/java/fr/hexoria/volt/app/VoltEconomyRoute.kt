package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.Config
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.routing.EconomyCandidate
import fr.hexoria.volt.ev.routing.EconomyChoice
import fr.hexoria.volt.ev.routing.NavigationProfile
import fr.hexoria.volt.ev.routing.RouteShape
import fr.hexoria.volt.ev.routing.TollChoice
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptions

/**
 * « Economic » profile: among the routes the router proposes, shows the one that really costs the selected vehicle
 * less ([EconomyChoice]), once per trip and never over the route the driver then taps. Main thread only.
 */
object VoltEconomyRoute {
    private const val TAG = "VoltEconomy"
    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var chosenFor: String? = null

    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        RoutingController.get().addRouteBuiltListener(
            object : RoutingController.RouteBuiltListener {
                override fun onRouteBuilt() = this@VoltEconomyRoute.onRouteBuilt()

                override fun onRouteVariantsReady() = this@VoltEconomyRoute.onRouteBuilt()
            },
        )
    }

    /** The planning was closed: the same trip asked again is a new choice. */
    internal fun forget() {
        chosenFor = null
    }

    internal fun isOn(): Boolean {
        val profile = NavigationProfile.fromSettings(Config.getVoltNavigationProfile())
        return profile == NavigationProfile.ECONOMIC
    }

    /** Shape of the [ordinal]-th route proposed, read only when the profile needs it. */
    internal fun shape(ordinal: Int, profile: DoubleArray?): RouteShape? =
        if (isOn()) RouteShape.of(profile, Framework.nativeGetRouteVariantRoadProfile(ordinal)) else null

    /**
     * Cars that burn fuel, economic profile: the cheapest route. Otherwise, without an electric car (whose trip
     * preparation weighs tolls with charging counted, [TripOptions.preferred]): the toll-free route when tolls gain
     * too little ([TollChoice]). An electric trip of the economic profile waits for its charging plans ([electric]).
     */
    private fun onRouteBuilt() {
        val context = appContext ?: return
        if (planning()) choose(context, VoltGarage.selected(context))
    }

    private fun choose(context: Context, selected: GarageVehicle?) {
        val economic = isOn() && selected?.powertrain?.burnsFuel == true
        val electric = selected?.powertrain?.let { it.hasBattery && !it.burnsFuel } == true
        val waits = !economic && electric
        if (VoltSmart.isOn(context) || waits || VoltPreferredRoute.isDrivers()) return
        val roads = VoltRouteAvoids.routingKey()
        val key = Framework.nativeGetRoutePoints().joinToString { "${it.mLat} ${it.mLon}" } + selected?.id + roads
        if (key == chosenFor) return
        val variants = VoltRouteAlternatives.offered()
        val shown = variants.indexOfFirst { it.active }
        if (variants.size < 2 || shown < 0) return
        val best = if (economic) {
            val candidates = variants.mapIndexed { i, v -> fuelCandidate(context, i, v) ?: return }
            EconomyChoice.pick(candidates, shown)
        } else {
            TollChoice.pick(variants, shown)
        }
        chosenFor = key
        show(best, shown, if (economic) "uses less than" else "is hardly slower without tolls than")
    }

    private fun planning(): Boolean {
        val c = RoutingController.get()
        return c.isPlanning && c.isVehicleRouterType && !c.isFollowingTrack
    }

    private fun show(best: Int, shown: Int, why: String) {
        if (best == shown) return
        Log.i(TAG, "Route $best $why the recommended $shown: showing it")
        val route = chosenFor
        main.post {
            if (route == chosenFor) {
                VoltPreferredRoute.showing(best)
                Framework.nativeSelectRouteVariant(best)
                appContext?.let(VoltPreferredRoute::tell)
            }
        }
    }

    /** Null when the consumption of the vehicle is unknown: nothing is compared then. */
    private fun fuelCandidate(context: Context, ordinal: Int, v: RouteVariant): EconomyCandidate? {
        val flat = Framework.nativeGetRouteVariantEnergyProfile(ordinal) ?: return null
        val outlook = VoltFuel.outlook(context, RouteCorridor.fromFlat(flat)?.segments) ?: return null
        // Kilowatt-hours and litres only add up in money: without both prices a plug-in hybrid keeps its route.
        val energy = if (outlook.powertrain == Powertrain.PLUG_IN_HYBRID) {
            (outlook.cost as? Money.Known)?.eur
        } else {
            outlook.fuel?.liters
        } ?: return null
        val shape = shape(ordinal, flat)
        return EconomyCandidate(
            v.facts.totalTimeS,
            v.facts.distanceKm,
            energy,
            outlook.cost,
            shape?.minorKm,
            v.facts.tolledKm,
            shape?.uTurns ?: 0,
        )
    }

    /**
     * The electric route to show instead of the active one. Once an automatic choice was made ([alreadyChosen]), a
     * merely faster route never takes the economic one back.
     */
    internal fun better(options: TripOptions, alreadyChosen: Boolean): TripOption? =
        electric(options.all) ?: options.preferred().takeIf { !(alreadyChosen && isOn()) }

    /**
     * The electric route to show instead of the active one, charging time and price counted; null to keep it. A route
     * with one more charging stop is never the economic one.
     */
    private fun electric(options: List<TripOption>): TripOption? {
        val shown = options.firstOrNull { it.active && it.checked && it.feasible }
        if (!isOn() || shown == null) return null
        val usable = options.filter { it == shown || (it.comparable && it.stopCount <= shown.stopCount) }
        val candidates = usable.map { VoltRouteAlternatives.economy(it) ?: return null }
        val at = usable.indexOf(shown)
        val best = EconomyChoice.pick(candidates, at)
        return usable[best].takeIf { best != at }
    }
}
