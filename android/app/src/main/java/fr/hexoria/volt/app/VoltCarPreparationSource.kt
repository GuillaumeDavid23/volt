package fr.hexoria.volt.app

import android.content.Context
import androidx.annotation.VisibleForTesting
import app.organicmaps.R
import app.organicmaps.car.screens.VoltCarPreparation
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.smart.VoltSmartText
import fr.hexoria.volt.app.smart.VoltSmartTrip
import fr.hexoria.volt.app.ui.VoltRouteCards
import fr.hexoria.volt.app.ui.VoltTripSheetView
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.smart.TripAdvice
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.TripDistance
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripSheet
import kotlin.math.roundToInt

/** The phone's trip preparation for the car: the same rule for Start, in words short enough for its screen. */
class VoltCarPreparationSource(private val context: Context) : VoltCarPreparation.Source {
    override fun state(): VoltCarPreparation.State = state(
        context,
        VoltTripPrep.state(),
        VoltTripPrep.canStart(),
        VoltRouteChoice.notKept != null,
    ).let { withUnknown(it, unknownChargers()) }.let { withArrival(it, VoltArrivalShift.text(context)) }
        .let {
            if (VoltResumeStart.mayLeaveAnyway() ||
                outOfReach()
            ) {
                anyway(it, VoltResumeStart.missing(context))
            } else {
                it
            }
        }

    /** A resumed trip out of reach keeps its charges on the route: « no charge planned » would be wrong. */
    private fun outOfReach() = VoltTripPrep.state() is PrepState.Unreachable && VoltResumedStops.checking &&
        VoltAutoStops.ahead().isNotEmpty()

    private fun unknownChargers(): String? = when (val s = VoltTripPrep.state()) {
        is PrepState.Ready -> s.plan?.let { VoltUnknownArea.inCar(context, it.stops.size) }
        is PrepState.Unreachable -> VoltUnknownArea.inCar(context, null)
        else -> null
    }

    override fun trip(): VoltCarPreparation.Trip? {
        if (!VoltTripPrep.applies()) return VoltCarPreparation.Trip(advised(plainRoutes()), emptyList())
        if (!VoltTripPrep.canStart()) return null
        val sheet = TripSheet.of(VoltTripPrep.options, null, emptyList(), VoltRouteAlternatives.ways) {
            VoltTolls.of(context, it)
        }
        return sheet?.let { trip(context, it) }?.let { VoltCarPreparation.Trip(advised(it.routes()), it.stops()) }
    }

    /** The smart planner's few routes, in the words of the phone; every route when it is off. */
    private fun advised(routes: List<VoltCarPreparation.Route>) =
        VoltSmartTrip.advice(context)?.let { advised(context, routes, it) } ?: routes

    override fun choose(route: VoltCarPreparation.Route): Boolean {
        if (!VoltTripPrep.applies()) {
            if (!advised(plainRoutes()).contains(route)) return false
            VoltPreferredRoute.driverChose()
            return Framework.nativeSelectRouteVariant(route.variant())
        }
        val id = TripOptionId(route.generation(), route.variant())
        val option = VoltTripPrep.options.all.firstOrNull { it.id == id } ?: return false
        if (!VoltTripPrep.canStart()) return false
        VoltTripPrep.chooseAlternative(option)
        return true
    }

    /** The router's own routes: without a battery to follow, nothing is planned on them. */
    private fun plainRoutes(): List<VoltCarPreparation.Route> {
        val c = RoutingController.get()
        val comparable = c.isVehicleRouterType && !c.isFollowingTrack
        if (!c.isPlanning || !c.isBuilt || !comparable) return emptyList()
        val variants = VoltRouteAlternatives.offered()
        return plainRoutes(context, variants) { ordinal ->
            val segments = Framework.nativeGetRouteVariantEnergyProfile(ordinal)?.let { RouteCorridor.fromFlat(it) }
            VoltFuel.outlook(context, segments?.segments)?.cost
        }
    }

    override fun waitsForPosition(): Boolean = VoltTripResume.waitsForPosition()

    override fun onStartAnyway() = VoltResumeStart.leaveAnyway()

    override fun onPlanningClosed() = VoltTripResume.onPlanningClosed()

    override fun addListener(listener: Runnable) {
        val l: () -> Unit = { listener.run() }
        listeners.put(listener, l)?.let(VoltTripPrep::removeListener)
        VoltTripPrep.addListener(l)
    }

    override fun removeListener(listener: Runnable) {
        listeners.remove(listener)?.let(VoltTripPrep::removeListener)
    }

    companion object {
        private val listeners = mutableMapOf<Runnable, () -> Unit>()

        /** The driver left the trip on the phone: the preparation, which has none any more, does not tell it. */
        @JvmStatic
        fun onClosedOnPhone() = listeners.keys.toList().forEach(Runnable::run)

        /** All the work in progress is one text: the car is redrawn for a result, not for each step. */
        @VisibleForTesting
        internal fun state(
            context: Context,
            state: PrepState,
            canStart: Boolean,
            notKept: Boolean = false,
        ): VoltCarPreparation.State {
            val text = when (state) {
                is PrepState.Idle -> if (canStart) null else context.getString(R.string.volt_car_prep_busy)
                is PrepState.NeedsBattery -> context.getString(R.string.volt_car_prep_level)
                is PrepState.Unreachable -> context.getString(unreachable(state.reason))
                is PrepState.Ready -> ready(context, state, notKept)
                else -> context.getString(R.string.volt_car_prep_busy)
            }
            return VoltCarPreparation.State(
                if (canStart) state.generation else 0,
                canStart,
                state is PrepState.NeedsBattery,
                state is PrepState.Unreachable,
                text,
            )
        }

        /** A trip taken up that never gets ready: Start is there, with what is not checked. */
        @VisibleForTesting
        internal fun anyway(state: VoltCarPreparation.State, missing: String) =
            VoltCarPreparation.State(state.generation(), true, state.asksLevel(), true, missing)

        /** Chargers VoltNav does not have abroad: before the charges, or a cut row would only say the good news. */
        @VisibleForTesting
        internal fun withUnknown(state: VoltCarPreparation.State, unknown: String?): VoltCarPreparation.State {
            if (unknown == null) return state
            val text = listOfNotNull(unknown, state.text()).joinToString(SEPARATOR)
            return VoltCarPreparation.State(
                state.generation(),
                state.canStart(),
                state.asksLevel(),
                state.warning(),
                text,
            )
        }

        /** Where the route ends comes last: the charges and a warning matter more, and the row may be cut. */
        @VisibleForTesting
        internal fun withArrival(state: VoltCarPreparation.State, arrival: String?): VoltCarPreparation.State {
            if (arrival == null || !state.canStart()) return state
            val text = listOfNotNull(state.text(), arrival).joinToString(SEPARATOR)
            return VoltCarPreparation.State(state.generation(), true, state.asksLevel(), state.warning(), text)
        }

        private fun unreachable(reason: PrepState.Reason) = when (reason) {
            PrepState.Reason.STATIONS_UNAVAILABLE, PrepState.Reason.STATIONS_ERROR -> R.string.volt_car_prep_unchecked
            PrepState.Reason.ROUTE_FAILED -> R.string.volt_car_prep_route_failed
            else -> R.string.volt_car_prep_unreachable
        }

        private fun ready(context: Context, state: PrepState.Ready, notKept: Boolean): String? {
            val plan = state.plan ?: return null
            val stops = plan.stops.size
            val charges = when (stops) {
                0 -> context.getString(R.string.volt_car_prep_no_charge)
                else -> context.resources.getQuantityString(R.plurals.volt_car_prep_charges, stops, stops)
            }
            val tight = plan.lowFirstLeg || state.check?.comfortable == false
            val arrival = state.check?.arrivalSocPercent ?: plan.arrivalSocPercent
            return listOfNotNull(
                context.getString(R.string.volt_car_prep_not_kept).takeIf { notKept },
                charges,
                context.getString(R.string.volt_car_prep_arrival, percent(arrival)),
                context.getString(R.string.volt_car_prep_tight).takeIf { tight },
            ).joinToString(SEPARATOR)
        }

        /** The phone's cards and timeline, in two lines each. */
        @VisibleForTesting
        internal fun trip(context: Context, sheet: TripSheet) = VoltCarPreparation.Trip(
            sheet.routes.map { route(context, it, sheet.shown) },
            sheet.steps.filterIsInstance<TripSheet.Step.Charge>().filter { it.useful }.map { stop(context, it) },
        )

        private fun route(context: Context, card: TripSheet.RouteCard, shown: TripOption): VoltCarPreparation.Route {
            val o = card.option
            val warning = !o.comparable
            val energy = VoltRouteCards.cardEnergy(context, o)
            val arrival = o.arrivalSocPercent?.let { context.getString(R.string.volt_car_prep_arrival, percent(it)) }
            return VoltCarPreparation.Route(
                o.id.generation,
                o.variant,
                title(context, o.totalS, o.distanceKm),
                listOfNotNull(
                    card.tag?.let { context.getString(VoltRouteCards.tagText(it)) },
                    VoltRouteCards.way(context, card)
                        ?.replaceFirstChar { if (card.tag == null) it else it.lowercaseChar() },
                    // « Sans péage » once is enough.
                    VoltRouteCards.tollCard(context, o.toll, o.tollPrice)
                        .takeIf { card.tag !in VoltRouteCards.TOLL_TAGS || o.tollPrice is TollEstimate.Priced },
                    (o.energyCost as? Money.Known)?.let { VoltRouteCards.energy(context, o) },
                ).joinToString(SEPARATOR),
                if (warning) "⚠ $energy" else listOfNotNull(energy, arrival).joinToString(SEPARATOR),
                o.id == shown.id,
                warning,
            )
        }

        private fun stop(context: Context, step: TripSheet.Step.Charge) = VoltCarPreparation.Stop(
            step.name ?: context.getString(R.string.volt_charger_generic_name),
            listOf(
                context.getString(R.string.volt_trip_km, TripDistance.number(step.stop.charge.stationOnRoute.routeKm)),
                context.getString(
                    R.string.volt_prep_soc_range,
                    percent(step.arrivalSocPercent),
                    percent(step.departureSocPercent),
                ),
                VoltTripSheetView.duration(context, step.chargeS),
            ).joinToString(SEPARATOR),
        )

        @VisibleForTesting
        internal fun plainRoutes(
            context: Context,
            variants: List<RouteVariant>,
            cost: (Int) -> Money?,
        ): List<VoltCarPreparation.Route> {
            if (variants.size < 2) return emptyList()
            // The same routes with another one shown are another list: an old tap on it is refused.
            val generation = variants.hashCode()
            return variants.mapIndexed { i, v ->
                VoltCarPreparation.Route(
                    generation,
                    i,
                    title(context, v.facts.totalTimeS, v.facts.distanceKm),
                    listOfNotNull(
                        VoltRouteCards.tollCard(context, v.toll),
                        (cost(i) as? Money.Known)?.let { VoltRouteCards.energy(context, it, v.toll) },
                    ).joinToString(SEPARATOR),
                    null,
                    v.active,
                    false,
                )
            }
        }

        /** At most three routes, the recommended one first: what each is for and its whole price, then its arrival. */
        @VisibleForTesting
        internal fun advised(
            context: Context,
            routes: List<VoltCarPreparation.Route>,
            advice: TripAdvice,
        ): List<VoltCarPreparation.Route> {
            val shown = advice.cards.mapNotNull { card ->
                val route = routes.firstOrNull { it.variant() == card.id.variant } ?: return@mapNotNull null
                val price = VoltSmartText.price(context, card.route.money.total, working = false)
                VoltCarPreparation.Route(
                    route.generation(),
                    route.variant(),
                    route.title(),
                    listOfNotNull(VoltSmartText.role(context, card.roles), price).joinToString(SEPARATOR),
                    route.energy(),
                    route.shown(),
                    route.warning(),
                )
            }
            // The route on the map is always in the list: a car must never show a choice that is not the phone's.
            return if (shown.size > 1 && shown.any { it.shown() }) shown else routes
        }

        private fun title(context: Context, seconds: Double, km: Double): String {
            val distance = context.getString(R.string.volt_trip_km, TripDistance.number(km))
            return VoltTripSheetView.duration(context, seconds) + SEPARATOR + distance
        }

        private fun percent(soc: Double) = soc.roundToInt().coerceIn(0, MAX_PERCENT)

        private const val SEPARATOR = " · "
        private const val MAX_PERCENT = 100
    }
}
