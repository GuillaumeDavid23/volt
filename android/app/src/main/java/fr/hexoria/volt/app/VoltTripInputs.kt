package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.RoutingOptions
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.FirstCharger
import fr.hexoria.volt.ev.trip.TripKey
import kotlin.math.roundToInt

/** Inputs of the route preparation ([VoltTripPrep]) read from the app: the trip key and the rescue charger. */
internal object VoltTripInputs {
    private const val TAG = "VoltTrip"

    fun keyFor(ctx: Context, battery: BatteryInput, corridor: RouteCorridor): TripKey {
        (battery as? BatteryInput.Use)?.let { VoltDestinationCharge.prepare(ctx, corridor, it.socPercent) }
        val points = Framework.nativeGetRoutePoints()
        val startPoint = points.first()
        val finish = points.last()
        val vehicle = VoltGarage.selected(ctx)
        val soc = (battery as? BatteryInput.Use)
        val variants = fr.hexoria.volt.ev.cost.RouteVariant.fromFlat(Framework.nativeGetRouteVariants())
        return TripKey(
            start = TripKey.startPlace(startPoint.mLat, startPoint.mLon),
            finish = TripKey.place(finish.mLat, finish.mLon),
            userStops = VoltAutoStops.userStops().map { TripKey.place(it.mLat, it.mLon) },
            vehicleId = vehicle?.id,
            usableKwh = VoltVehicle.profile.usableCapacityKwh,
            socPercent = soc?.socPercent?.roundToInt(),
            socOrigin = soc?.origin,
            routing = RoutingOptions.getActiveRoadTypes(Router.Vehicle).sorted().joinToString(","),
            variant = variants.indexOfFirst { it.active }.coerceAtLeast(0),
            // Pricing and departure time are added when planning: they must not change the key.
            prefs = PlannerPreferences.of(vehicle?.chargeChoice ?: ChargeChoicePrefs())
                .copy(keepLastTopUp = VoltTopUp.keeps(TripKey.place(finish.mLat, finish.mLon)))
                .let { VoltDestinationCharge.applied(it, TripKey.place(finish.mLat, finish.mLon)) },
            stationsVersion = listOf(
                VoltRouteCharging.packDate,
                VoltChargeTariffs.generated,
                VoltChargeAvailability.fetchedAtMs,
            ).joinToString("/"),
        )
    }

    /** No plan from this level: a fast charger near the departure the car can still reach, to go there first. */
    fun firstCharger(
        corridor: RouteCorridor,
        soc: Double,
        ends: Pair<Pair<Double, Double>, Pair<Double, Double>>,
    ): FirstCharger.Choice? {
        if (corridor.lengthKm <= 0) return null
        val kwhPerKm = VoltVehicle.estimator.routeKwh(corridor.segments) / corridor.lengthKm
        val (start, finish) = ends
        val near = VoltRouteCharging.stationsNear(start.first, start.second, FirstCharger.SEARCH_RADIUS_KM)
        return FirstCharger.pick(near, start, finish, soc, VoltVehicle.planningProfile(), kwhPerKm)
            ?.also { Log.i(TAG, "No plan from $soc %: first charger ${it.station.id}, ~${it.roadKm.roundToInt()} km") }
    }
}
