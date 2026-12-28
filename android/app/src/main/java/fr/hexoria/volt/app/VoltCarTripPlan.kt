package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.car.screens.VoltCarTripSource
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.ev.nav.NavTripSummary

/**
 * The phone's trip figures for Android Auto. The levels at the next charge and at the destination are only those worked
 * out from the battery now ([VoltEnRouteCharge]): the plan made before leaving does not know what the road took.
 */
class VoltCarTripPlan(private val context: Context) : VoltCarTripSource.Source {
    override fun summary(info: RoutingInfo): NavTripSummary? = VoltNavTrip.summary(context, info)?.let(::live)

    override fun levelLost(info: RoutingInfo): Boolean = VoltNavTrip.levelLost(context, info)

    override fun arrivalAfterCharges(): Double? = VoltEnRouteCharge.arrivalAfterCharges?.takeIf { it > 0 }

    override fun chargeOutOfReach(): Boolean = VoltEnRouteCharge.arrivalAfterCharges?.let { it <= 0 } == true

    internal fun live(summary: NavTripSummary): NavTripSummary =
        summary.copy(next = summary.next?.copy(plannedArrivalSocPercent = null))
            .following(VoltEnRouteCharge.nextStopArrival)
}
