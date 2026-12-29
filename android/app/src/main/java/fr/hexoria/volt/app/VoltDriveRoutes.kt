package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.VoltRouteCost
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripOptions
import fr.hexoria.volt.ev.trip.TripSheet
import kotlin.math.roundToInt

/**
 * The routes proposed to a car that needs no charging plan (engine, hybrid, or no car chosen): the same cards and the
 * same rule on tolls as an electric trip ([VoltRouteAlternatives]), read straight from the router. Main thread only.
 */
object VoltDriveRoutes {
    private const val TAG = "VoltDriveRoutes"
    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null

    /** What the cards were worked out for: the panel asks again every 15 s. */
    private data class Key(val variants: List<RouteVariant>, val vehicle: GarageVehicle?, val soc: Int?)

    private var key: Key? = null
    private var options: List<TripOption> = emptyList()

    /** The trip whose first route was already judged: after that only the driver changes it. */
    private var judged: String? = null

    internal fun resetForTests() {
        key = null
        options = emptyList()
        judged = null
    }

    @JvmStatic
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        RoutingController.get().addRouteBuiltListener(
            object : RoutingController.RouteBuiltListener {
                override fun onRouteBuilt() = this@VoltDriveRoutes.onRouteBuilt()

                override fun onRouteVariantsReady() = this@VoltDriveRoutes.onRouteBuilt()
            },
        )
    }

    /** One card per route worth proposing, none when the router offers a single one or the trip is electric. */
    fun cards(context: Context): List<TripSheet.RouteCard> {
        if (!applies(context)) return emptyList()
        val variants = VoltRouteAlternatives.offered()
        val asked = Key(variants, VoltGarage.selected(context), VoltVehicle.freshBattery()?.socPercent?.roundToInt())
        if (asked != key) {
            key = asked
            options = if (variants.size < 2) emptyList() else options(context, variants)
        }
        // Outside the key: the tolls and the meal come a moment after the routes.
        val mealS = VoltMealStay.seconds().toDouble()
        val options = options.map { it.copy(tollPrice = VoltTolls.of(context, it), mealS = mealS) }
        val shown = options.firstOrNull { it.active }
        return shown?.let { TripSheet.cards(it, options, VoltRouteAlternatives.waysOf(variants)) }.orEmpty()
    }

    /** The driver's choice. */
    fun choose(option: TripOption) {
        VoltPreferredRoute.driverChose()
        Framework.nativeSelectRouteVariant(option.variant)
    }

    private fun onRouteBuilt() = appContext?.let(::considerPreferred) ?: Unit

    /**
     * The toll route the router puts first gives way, once per trip, to a toll-free one it hardly beats
     * ([TripOptions.preferred]). The economic profile makes its own choice ([VoltEconomyRoute]).
     */
    internal fun considerPreferred(context: Context) {
        if (!applies(context) || VoltEconomyRoute.isOn() || VoltPreferredRoute.isDrivers()) return
        val variants = VoltRouteAlternatives.offered()
        if (variants.size < 2) return
        val roads = VoltRouteAvoids.routingKey()
        val trip = Framework.nativeGetRoutePoints().joinToString { "${it.mLat} ${it.mLon}" } + roads
        if (trip == judged) return
        judged = trip
        val found = options(context, variants)
        val better = TripOptions().apply { offer(found) }.preferred() ?: return
        Log.i(TAG, "Route ${better.variant} is the better first one: showing it")
        main.post {
            if (trip == judged) {
                VoltPreferredRoute.showing(better.variant)
                Framework.nativeSelectRouteVariant(better.variant)
                VoltPreferredRoute.tell(context)
            }
        }
    }

    private fun applies(context: Context): Boolean {
        val c = RoutingController.get()
        return c.isPlanning && c.isVehicleRouterType && !c.isFollowingTrack &&
            VoltGarage.selected(context)?.toEnergyProfile() == null
    }

    private fun options(context: Context, variants: List<RouteVariant>): List<TripOption> =
        variants.mapIndexed { i, v -> TripOption.drive(TripOptionId(0, i), v, energy(context, i, v)) }

    private fun energy(context: Context, ordinal: Int, v: RouteVariant): Money {
        val corridor = Framework.nativeGetRouteVariantEnergyProfile(ordinal)?.let { RouteCorridor.fromFlat(it) }
        return VoltRouteCost.fuelEnergy(context, v.facts, corridor?.segments)
    }
}
