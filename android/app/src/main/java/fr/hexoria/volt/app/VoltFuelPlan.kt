package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.MainThread
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.RefuelChoice
import fr.hexoria.volt.ev.refuel.RefuelPlanner
import java.util.concurrent.Executors

/**
 * Fuel stops of the trip being prepared, as the charging stops of an electric car: found in the background from the
 * route on screen, shown as advice, added only when the driver says so. Main thread, except the search.
 */
internal object VoltFuelPlan {
    class Shown(val plan: RefuelPlanner.Plan, val prices: FuelPrices)

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var key: Any? = null
    private var shown: Shown? = null

    /** Stations picked by the driver instead of the advised ones, for the route on screen. */
    private var chosen = emptySet<String>()
    private var chosenOn: Any? = null

    /**
     * The plan of the route on screen; null when no refuel is needed or known, when a fuel stop is already on the
     * route, and while it is being looked for: [onReady] is then called once.
     */
    @MainThread
    fun current(context: Context, onReady: () -> Unit): Shown? {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel } ?: return null
        val prices = VoltFuelPrices.current(context, onReady) ?: return null
        val summary = Framework.nativeGetRouteSummary()?.toList() ?: return null
        val level = VoltFuel.level(context)?.value ?: return null
        if (VoltFuelStops.onRoute().isNotEmpty()) return null
        if (summary != chosenOn) chosen = emptySet()
        chosenOn = summary
        val wanted =
            listOf(
                summary,
                vehicle.id,
                level,
                VoltFuelStops.prefs(context),
                VoltFuelPrices.version,
                chosen,
                VoltDeparture.key,
            )
        if (wanted == key) return shown
        key = wanted
        shown = null
        search(context, vehicle, prices, summary) { found ->
            if (key != wanted) return@search
            if (found == null) {
                key = null // looked for again at the next look at the route
            } else {
                shown = Shown(found, prices)
                onReady()
            }
        }
        return null
    }

    private fun search(
        context: Context,
        vehicle: GarageVehicle,
        prices: FuelPrices,
        summary: List<Double>,
        onFound: (RefuelPlanner.Plan?) -> Unit,
    ) {
        val corridor =
            Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) } ?: return onFound(null)
        val use =
            VoltFuel.outlook(context, corridor.segments)?.fuel?.takeIf { it.refuel == RefuelNeed.NEEDED } ?: return
        val request = VoltFuelStops.request(context, vehicle, use, FuelNeed.COMFORT)
        val full = vehicle.fuel?.tankLiters?.value?.takeIf { request.l100km > 0 }?.let { it / request.l100km * PER_100 }
        val tank = RefuelPlanner.Tank(full, TripEnergyOutlook.RESERVE_KM)
        val picked = chosen
        worker.execute {
            runCatching {
                val pace = summary[1] / corridor.lengthKm
                VoltFuelSearch(corridor, 0.0, prices, request, pace, VoltFuelStops.tolledKm(summary)).checked(
                    pick = { RefuelPlanner.plan(it, request, corridor.lengthKm, tank, picked) },
                    idsOf = { plan -> plan.stops.map { it.choice.stop.id }.toSet() },
                )
            }.onFailure { Log.e(TAG, "Fuel plan failed", it) }.getOrNull().let { main.post { onFound(it) } }
        }
    }

    /** The first station the preparation named, advised or picked: the guidance goes on with it. */
    @MainThread
    fun firstStation(): String? = shown?.plan?.stops?.firstOrNull()?.choice?.stop?.id

    /** The driver prefers [id] to the advised [instead]: the stops after it are planned again. */
    fun pick(id: String, instead: String) {
        chosen = chosen - instead + id
    }

    /** Puts [stops] on the route, with one rebuild at the end. */
    fun add(context: Context, stops: List<RefuelChoice>) {
        val marks = stops.map { VoltFuelStops.mark(context, it) }
        for (m in marks.dropLast(1)) {
            if (!Framework.nativeCouldAddIntermediatePoint()) break
            Framework.nativeAddRoutePoint(m.title, m.subtitle, RouteMarkType.Intermediate, false, m.lat, m.lon, true)
        }
        marks.lastOrNull()?.let { RoutingController.get().addStop(it) }
    }

    private const val TAG = "VoltFuelPlan"
    private const val PER_100 = 100.0
}
