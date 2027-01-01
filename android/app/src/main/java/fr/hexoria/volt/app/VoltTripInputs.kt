package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.FirstCharger
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripRequest
import kotlin.math.roundToInt

/** Inputs of the route preparation ([VoltTripPrep]) read from the app: the trip key and the rescue charger. */
internal object VoltTripInputs {
    private const val TAG = "VoltTrip"

    /** The trip the route points describe now, null without a route. */
    fun asked(ctx: Context): TripRequest? {
        val points = Framework.nativeGetRoutePoints()
        if (points.size < 2) return null
        val start = points.first()
        val finish = points.last()
        return TripRequest(
            start = TripKey.startPlace(start.mLat, start.mLon),
            finish = TripKey.place(finish.mLat, finish.mLon),
            userStops = VoltAutoStops.userStops().map { TripKey.place(it.mLat, it.mLon) },
            vehicleId = VoltGarage.selected(ctx)?.id,
            routing = VoltRouteAvoids.routingKey(),
        )
    }

    fun keyFor(ctx: Context, asked: TripRequest, battery: BatteryInput, corridor: RouteCorridor): TripKey {
        (battery as? BatteryInput.Use)?.let { VoltDestinationCharge.prepare(ctx, corridor, it.socPercent) }
        val vehicle = VoltGarage.selected(ctx)
        val soc = (battery as? BatteryInput.Use)
        val variants = VoltRouteAlternatives.offered()
        return TripKey(
            start = asked.start,
            finish = asked.finish,
            userStops = asked.userStops,
            vehicleId = asked.vehicleId,
            usableKwh = VoltVehicle.profile.usableCapacityKwh,
            socPercent = soc?.socPercent?.roundToInt(),
            socOrigin = soc?.origin,
            routing = asked.routing,
            variant = variants.indexOfFirst { it.active }.coerceAtLeast(0),
            // Pricing and departure time are added when planning: they must not change the key.
            prefs = PlannerPreferences.of(vehicle?.chargeChoice ?: ChargeChoicePrefs())
                .copy(keepLastTopUp = VoltTopUp.keeps(asked.finish))
                .let { VoltDestinationCharge.applied(it, asked.finish) }
                .copy(meal = VoltMealBreak.wish(ctx, asked.finish))
                .startingFrom(VoltVehicle.freshBattery().takeUnless { soc == null || soc.assumedFull }),
            stationsVersion = listOf(
                VoltRouteCharging.packDate,
                VoltChargeTariffs.generated,
                VoltChargeAvailability.planVersion,
                prices(vehicle?.tariffs),
                VoltVehicle.planningProfile().connectors.sorted().joinToString("+"),
            ).joinToString("/"),
        )
    }

    /** The prices of the driver, which the choice of chargers and the cost of the trip come from. */
    internal fun prices(t: EnergyTariffs?): String =
        listOf(t?.homeEurPerKwh, t?.homeOffPeakEurPerKwh, t?.publicAcEurPerKwh, t?.publicDcEurPerKwh)
            .joinToString(" ", postfix = " ${t?.offPeakShare}") { "${it?.value}" }

    /** No plan from this level: a fast charger near the departure the car can still reach, to go there first. */
    fun firstCharger(
        corridor: RouteCorridor,
        soc: Double,
        ends: Pair<Pair<Double, Double>, Pair<Double, Double>>,
        refused: Set<String>,
    ): FirstCharger.Choice? {
        if (corridor.lengthKm <= 0) return null
        val kwhPerKm = VoltVehicle.planningEstimator().routeKwh(corridor.segments) / corridor.lengthKm
        val (start, finish) = ends
        val near = VoltRouteCharging.stationsNear(start.first, start.second, FirstCharger.SEARCH_RADIUS_KM)
            .filterNot { it.id in refused }
        return FirstCharger.pick(near, start, finish, soc, VoltVehicle.planningProfile(), kwhPerKm)
            ?.also { Log.i(TAG, "No plan from $soc %: first charger ${it.station.id}, ~${it.roadKm.roundToInt()} km") }
    }
}
