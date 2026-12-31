package fr.hexoria.volt.app.ui

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltAutoStops
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.VoltChargeAvailability
import fr.hexoria.volt.app.VoltDeparture
import fr.hexoria.volt.app.VoltDestinationCharge
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.app.VoltNavRoutes
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.app.VoltRouteAlternatives
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.app.VoltRouteChoice
import fr.hexoria.volt.app.VoltRouteFailure
import fr.hexoria.volt.app.VoltTolls
import fr.hexoria.volt.app.VoltTopUp
import fr.hexoria.volt.app.VoltTripAdvice
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.app.VoltUnknownArea
import fr.hexoria.volt.app.VoltWeather
import fr.hexoria.volt.app.maps.VoltNoMap
import fr.hexoria.volt.app.smart.VoltSmartPanel
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.TopUpChoice
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverQuestion.ChargeThere
import fr.hexoria.volt.ev.ask.DriverQuestion.WayBack
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChoiceReason
import fr.hexoria.volt.ev.charge.FavouriteChargers
import fr.hexoria.volt.ev.charge.PriceOrigin
import fr.hexoria.volt.ev.charge.StationStatus
import fr.hexoria.volt.ev.charge.StatusShown
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RouteChoice
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripSheet
import kotlin.math.roundToInt

/**
 * The VoltNav trip preparation inside the route planning sheet (Alpha 4): gathers what the map engine and the app
 * services know (route points, departure level, tolls, prices, availability) and hands it to [VoltTripSheetView],
 * which draws the summary, the route cards and the timeline from the one [TripSheet] model.
 *
 * It shows one state at a time from [VoltTripPrep]: while chargers are searched, the panel says so instead of an
 * alarming « range too short »; a real, unsolved energy problem stays shown as such.
 */
object VoltTripPanel {
    /** [anchor] is any view of the planning panel; returns true when the panel replaced the plain time line. */
    @JvmStatic
    fun bind(anchor: View, info: RoutingInfo?): Boolean {
        // The panel is a row of the sheet's list: it may not be attached to the window, unlike the compact part.
        val panel = generateSequence(anchor) { it.parent as? View }.first { it.id == R.id.altitude_chart_panel }
        val compact = panel.rootView.findViewById<View>(R.id.volt_trip_compact)
            ?: anchor.context.hostActivity()?.findViewById(R.id.volt_trip_compact) ?: return false
        val electric = VoltTripPrep.applies()
        val show = info != null && electric
        panel.findViewById<View>(R.id.volt_trip_summary).isVisible = show
        panel.findViewById<View>(R.id.volt_trip_details).isVisible = show
        if (!show) panel.findViewById<View>(R.id.volt_trip_energy).isVisible = false
        // Kept while a route is built again (a charging stop added): the sheet does not jump.
        compact.isVisible = electric && RoutingController.get().endPoint != null
        if (!electric && VoltSmartPanel.hasDriveSheet(panel.context)) VoltSmartPanel.bindDrive(compact, info)
        if (!electric || !compact.isVisible) return false
        val state = VoltTripPrep.state()
        if (info != null) {
            val input = advised(panel.context, input(panel.context, info, state))
            VoltTripSheetView.bind(compact, panel, input, Actions(panel))
            VoltStopSheet.restore(panel, input.sheet)
        } else {
            bindBuilding(compact)
        }
        if (info == null && VoltRouteFailure.isShownOnPlan()) bindFailed(compact) else bindStatus(compact, state)
        bindAsk(compact, state)
        return show
    }

    /** No route yet, or not any more: where to, without the figures of another route. */
    private fun bindBuilding(compact: View) {
        compact.findViewById<TextView>(R.id.volt_trip_destination).apply {
            val name = VoltNavTrip.destinationName()
            isVisible = name != null
            text = name?.let { context.getString(VoltNavRoutes.destinationText(), it) }
        }
        compact.findViewById<TextView>(R.id.volt_trip_total).text = "…"
        listOf(
            R.id.volt_trip_arrival,
            R.id.volt_prep_strip_block,
            R.id.volt_prep_first,
            R.id.volt_trip_compare,
            R.id.volt_trip_topup,
            R.id.volt_trip_slower,
        ).forEach { compact.findViewById<View>(it).isVisible = false }
    }

    /** No route was found: said, with the way out, never « … » without an end. */
    internal fun bindFailed(compact: View) {
        val ctx = compact.context
        compact.findViewById<TextView>(R.id.volt_trip_total).text = ctx.getString(R.string.volt_resume_failed_title)
        val reason = VoltNoMap.message(ctx, ResultCodes.INTERNAL_ERROR)?.second
        compact.findViewById<TextView>(R.id.volt_trip_status_text).text = reason
        compact.findViewById<View>(R.id.volt_trip_progress).isVisible = false
        showNotice(compact.findViewById(R.id.volt_trip_status), shown = reason != null, warn = true)
        compact.findViewById<MaterialButton>(R.id.volt_trip_first_charger).apply {
            isVisible = true
            text = ctx.getString(R.string.volt_setup_retry)
            setOnClickListener { VoltRouteFailure.retry(ctx) }
        }
    }

    private fun showNotice(box: View, shown: Boolean, warn: Boolean) {
        box.isVisible = shown
        if (warn) box.setBackgroundResource(R.drawable.bg_volt_notice_warning) else box.background = null
        val pad = if (warn) box.resources.getDimensionPixelSize(R.dimen.volt_space_m) else 0
        box.setPaddingRelative(pad, box.paddingTop, pad, box.paddingBottom)
    }

    /** The optional charge of the plan, with the time it adds on the routes really built. */
    private fun topUp(info: RoutingInfo, state: PrepState, sheet: TripSheet?): TopUpChoice? {
        val finish = VoltTripPrep.finishKey()
        if (VoltAutoStops.ahead().isEmpty()) {
            VoltTopUp.builtWithoutStops(finish, info.totalTimeInSeconds.toDouble())
        }
        val choice = (state as? PrepState.Ready)?.plan?.topUp ?: return null
        val shown = sheet?.shown?.takeIf { it.checked && it.id.generation == state.generation }
        val withoutMealS = shown?.let { it.totalS - it.mealS }
        return choice.copy(extraS = VoltTopUp.extraS(choice, finish, withoutMealS, shown?.stopCount ?: 0))
    }

    internal data class Departure(val socPercent: Double?, val note: String? = null, val origin: String? = null)

    /** The level at departure and where it comes from; a full battery is the driver's answer: nothing to explain. */
    internal fun departure(ctx: Context): Departure {
        if (VoltTripPrep.isAssumingFull()) return Departure(FULL)
        val battery = VoltVehicle.freshBattery()
        return Departure(
            VoltTripPrep.lastCheck?.legs?.firstOrNull()?.socStart ?: battery?.socPercent,
            battery?.let { VoltBatteryUi.shortProvenance(ctx) },
            battery?.takeIf { it.origin == DataOrigin.ESTIMATED || it.origin == DataOrigin.SIMULATED }
                ?.let { ctx.getString(VoltNavTrip.sourceLabel(it)) },
        )
    }

    /** [input] with what [VoltTripAdvice] found of its plan. */
    private fun advised(ctx: Context, input: VoltTripSheetView.Input): VoltTripSheetView.Input {
        val advice = VoltTripAdvice.of(input.state as? PrepState.Ready) ?: return input
        return input.copy(
            // The route really built may need fewer stops than the plan the advice was made on.
            slower = advice.slower?.takeIf { it.planned.stops.size == input.sheet?.shown?.stopCount }
                ?.let { VoltAdviceText.slower(ctx, it) },
            // One that exists is in the sheet of the stop: the list stays short.
            noBackup = { step ->
                ctx.getString(R.string.volt_advice_no_backup)
                    .takeIf { step.stop.charge.stationOnRoute.station.id in advice.alone }
            },
        )
    }

    private fun input(ctx: Context, info: RoutingInfo, state: PrepState): VoltTripSheetView.Input {
        val ready = state as? PrepState.Ready
        val points = Framework.nativeGetRoutePoints()
            .filter { it.mPointType == RouteMarkType.Intermediate && !it.mIsPassed }
            .map { p ->
                val id = VoltAutoStops.chargeEntry(p)?.stationId?.takeIf { VoltAutoStops.isChargingStop(p) }
                TripSheet.RoutePoint(p.mTitle?.removePrefix(ChargingStopMarks.TITLE_PREFIX), id)
            }
        val departure = departure(ctx)
        val sheet = TripSheet.of(VoltTripPrep.options, departure.socPercent, points, VoltRouteAlternatives.ways) {
            VoltTolls.of(ctx, it)
        }
        val toll = VoltRouteCost.tollTexts(ctx)
        VoltTolls.whenReady(this) { VoltTripPrep.notifyChanged() }
        return VoltTripSheetView.Input(
            state = state,
            sheet = sheet,
            routerDriveS = info.totalTimeInSeconds.toLong(),
            routerKm = VoltNavBattery.remainingKm(info) ?: 0.0,
            destination = VoltNavTrip.destinationName(),
            destinationDetail = VoltNavTrip.destinationDetail(),
            destinationText = VoltNavRoutes.destinationText(),
            nowMs = VoltDeparture.atMs(),
            plannedMs = VoltDeparture.plannedMs,
            departureNote = departure.note,
            departureOrigin = departure.origin,
            tollPriced = toll?.first,
            tollDetail = toll?.second,
            pricesOwn = VoltRouteCost.ownPrices(ctx),
            alone = VoltCompareLine.alone(),
            reasons = if (ready != null) VoltTripPrep.reasons.map { reason(ctx, it) } else emptyList(),
            weatherNote = if (ready != null) VoltWeather.sourceNote(ctx, VoltTripPrep.planCorridor) else null,
            carMaxKw = VoltVehicle.profile.dcCurve.peakKw.roundToInt(),
            topUp = topUp(info, state, sheet),
            // Asked above (VoltQuestionCard): not a second time in the list.
            stay = VoltDestinationCharge.shown
                ?.takeUnless { DriverQuestions.board.current.let { it is ChargeThere || it is WayBack } }
                ?.let { VoltStayDialog.line(ctx, it) },
            meal = VoltMealText.line(ctx),
            reservePercent = VoltTripPrep.prep.configured.arrivalMinSocPercent,
            stopCost = { step -> stopCost(ctx, step) },
            availability = { step ->
                val along = step.stop.charge.stationOnRoute
                availability(ctx, along.station.id, along.routeKm.roundToInt(), brief = true)
            },
            accessNote = { step ->
                listOfNotNull(
                    ctx.getString(R.string.volt_trip_access_to_confirm)
                        .takeIf { step.stop.charge.stationOnRoute.accessToConfirm },
                    VoltChargerHoursText.atStop(ctx, step.stop.charge),
                    VoltMealText.place(ctx, step.stop.charge),
                ).joinToString(" · ").ifEmpty { null }
            },
        )
    }

    private class Actions(private val panel: View) : VoltTripSheetView.Actions {
        private val ctx: Context = panel.context

        override fun showTimeline() = reveal(panel, R.id.volt_trip_timeline_title)

        override fun showRoutes() = reveal(panel, R.id.volt_trip_alternatives_title)

        override fun showTopUp() = reveal(panel, R.id.volt_prep_topup)

        override fun chooseTopUp(keep: Boolean) = VoltTopUp.choose(keep)

        /**
         * A route keeping the reserves is chosen at once; any other first says why (arrival under the reserve, not
         * reachable, not kept once built) and offers explicit actions: never a tap that does nothing visible.
         */
        override fun chooseRoute(option: TripOption) {
            val why = choiceWarning(ctx, option.energy)
            if (why == null) {
                VoltTripPrep.chooseAlternative(option)
                return
            }
            val go = if (option.energy is EnergyStatus.BelowReserve) {
                R.string.volt_trip_choice_plan_charge
            } else {
                R.string.volt_trip_choice_try
            }
            MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.volt_trip_choice_title)
                .setMessage(why)
                .setPositiveButton(go) { _, _ -> VoltTripPrep.chooseAlternative(option) }
                .setNegativeButton(R.string.volt_trip_choice_keep, null)
                .show()
        }

        override fun editStay() {
            VoltDestinationCharge.shown?.let { VoltStayDialog.show(ctx, it.stay, it.town) }
        }

        override fun editMeal() = VoltMealText.edit(ctx)

        override fun askLevel() {
            VoltBatteryPicker.show(ctx) { VoltTripPrep.onInputsChanged() }
        }

        override fun setPrices() = VoltRouteCost.editPrices(ctx) { VoltTripPrep.onPricesChanged() }

        override fun replaceCharger(stationId: String) = VoltReplaceDialog.show(ctx, stationId) { removeStop(it) }

        override fun removeStop(stationId: String) {
            Framework.nativeGetRoutePoints()
                .firstOrNull { !it.mIsPassed && VoltAutoStops.chargeEntry(it)?.stationId == stationId }
                ?.let { VoltTripPrep.removeStop(it) }
        }

        override fun chargerDetails(step: TripSheet.Step.Charge) = VoltStopSheet.show(ctx, step)

        override fun checkAvailability(button: View) {
            button.isEnabled = false
            VoltChargeAvailability.refresh(ctx) { ok ->
                button.isEnabled = true
                if (!ok) Toast.makeText(ctx, R.string.volt_trip_availability_failed, Toast.LENGTH_LONG).show()
                VoltTripPrep.onInputsChanged()
                VoltTripPrep.notifyChanged()
            }
        }
    }

    /**
     * Opens the planning sheet fully, then scrolls its list to [id] (timeline or routes), so « See the full timeline »
     * and « Compare » lead somewhere visible instead of needing a drag.
     */
    internal fun reveal(panel: View, id: Int) {
        val target = panel.findViewById<View>(id)?.takeIf { it.isVisible } ?: return
        val parents = generateSequence(target.parent as? View) { it.parent as? View }.toList()
        parents.firstNotNullOfOrNull { (it.layoutParams as? CoordinatorLayout.LayoutParams)?.behavior }
            .let { it as? BottomSheetBehavior<*> }
            ?.state = BottomSheetBehavior.STATE_EXPANDED
        val list = parents.firstOrNull { it is RecyclerView } as? RecyclerView ?: return
        list.postDelayed({
            if (!target.isAttachedToWindow) return@postDelayed
            val rect = Rect()
            target.getDrawingRect(rect)
            list.offsetDescendantRectToMyCoords(target, rect)
            list.smoothScrollBy(0, rect.top - list.paddingTop)
        }, SETTLE_MS)
    }

    /** About the sheet's expand animation: the list is scrolled once it has its full height. */
    private const val SETTLE_MS = 300L

    private fun bindStatus(header: View, state: PrepState) {
        val ctx = header.context
        val box = header.findViewById<View>(R.id.volt_trip_status)
        val text = header.findViewById<TextView>(R.id.volt_trip_status_text)
        val progress = header.findViewById<ProgressBar>(R.id.volt_trip_progress)
        val (message, busy, alert) = when (state) {
            is PrepState.Routing -> Triple(ctx.getString(R.string.volt_trip_routing), true, false)

            // Not energy-checked yet: said, with Start held until the check, never a ready-looking trip.
            is PrepState.WaitingForStations -> Triple(
                ctx.getString(R.string.volt_trip_waiting_stations) + "\n" +
                    ctx.getString(R.string.volt_trip_start_after_check),
                true,
                false,
            )

            is PrepState.Planning -> Triple(
                ctx.getString(if (state.chargingNeeded) R.string.volt_trip_searching else R.string.volt_trip_checking),
                true,
                false,
            )

            is PrepState.Finalizing -> Triple(ctx.getString(R.string.volt_trip_finalizing), true, false)

            is PrepState.Unreachable -> Triple(unreachable(ctx, state), false, true)

            is PrepState.Ready -> Triple(ready(ctx, state), false, true)

            else -> Triple(null, false, false)
        }
        // The route the driver chose and the preparation could not validate: told until another choice or trip.
        val notice = VoltRouteChoice.notKept?.let { notKept(ctx, it) }
        val shown = listOfNotNull(notice, message).joinToString("\n").ifEmpty { null }
        text.text = shown
        progress.isVisible = busy
        // Work in progress is a plain line with a spinner; only a real problem gets the warning container.
        showNotice(box, shown != null, warn = alert || notice != null)
        bindAction(header, state)
    }

    /** The one action under the status: load the charger list again, or charge first at a nearby charger. */
    private fun bindAction(header: View, state: PrepState) {
        val ctx = header.context
        val rescue = VoltTripPrep.firstCharger.takeIf { state is PrepState.Unreachable }
        val stationsFailed = (state as? PrepState.Unreachable)?.reason in STATION_REASONS
        header.findViewById<MaterialButton>(R.id.volt_trip_first_charger).apply {
            isVisible = rescue != null || stationsFailed
            when {
                // Missing or failed charger list: one explicit action, the preparation plans by itself once loaded.
                stationsFailed -> {
                    this.text = ctx.getString(R.string.volt_trip_stations_retry)
                    setOnClickListener { VoltRouteCharging.retry() }
                }

                rescue != null -> {
                    this.text = ctx.getString(
                        R.string.volt_trip_first_charger,
                        ChargerNames.readable(rescue.station) ?: ctx.getString(R.string.volt_charger_generic_name),
                        rescue.roadKm.roundToInt(),
                    )
                    setOnClickListener { VoltTripPrep.goViaFirstCharger(ctx) }
                }
            }
        }
    }

    private val STATION_REASONS = setOf(PrepState.Reason.STATIONS_UNAVAILABLE, PrepState.Reason.STATIONS_ERROR)

    /** Why a route card is not simply chosen; null for a route keeping the reserves. */
    internal fun choiceWarning(ctx: Context, energy: EnergyStatus): String? = when (energy) {
        EnergyStatus.WithinReserve -> null

        is EnergyStatus.BelowReserve -> ctx.getString(
            if (energy.atCharger) R.string.volt_trip_choice_below_charger else R.string.volt_trip_choice_below,
            energy.arrivalPercent.roundToInt().coerceAtLeast(0),
            energy.reservePercent.roundToInt(),
        ) + "\n" + ctx.getString(R.string.volt_trip_choice_below_action)

        EnergyStatus.Unreachable -> ctx.getString(R.string.volt_trip_choice_unreachable)

        EnergyStatus.NotKept -> ctx.getString(R.string.volt_trip_choice_not_kept)
    }

    private fun notKept(ctx: Context, n: RouteChoice.Outcome.NotKept): String = ctx.getString(
        when (n.reason) {
            RouteChoice.Reason.NO_PLAN -> R.string.volt_trip_choice_refused
            RouteChoice.Reason.OTHER_ROUTE -> R.string.volt_trip_choice_other_route
        },
        n.km.roundToInt(),
    )

    private fun unreachable(ctx: Context, state: PrepState.Unreachable): String = when (state.reason) {
        PrepState.Reason.STATIONS_UNAVAILABLE -> ctx.getString(R.string.volt_trip_stations_unavailable)

        PrepState.Reason.STATIONS_ERROR -> ctx.getString(R.string.volt_trip_stations_error)

        PrepState.Reason.ROUTE_FAILED -> ctx.getString(R.string.volt_trip_route_failed)

        else -> ctx.getString(R.string.volt_trip_unreachable) + "\n" +
            (VoltUnknownArea.chargers(ctx) ?: ctx.getString(R.string.volt_trip_unreachable_hint))
    } + "\n" + ctx.getString(R.string.volt_trip_start_anyway)

    private fun ready(ctx: Context, state: PrepState.Ready): String? {
        val lowFirst = state.plan?.takeIf { it.lowFirstLeg }?.stops?.firstOrNull()
        val first = state.check?.legs?.firstOrNull()?.socArrival ?: lowFirst?.arrivalSocPercent
        return listOfNotNull(
            lowFirst?.let { ctx.getString(R.string.volt_trip_low_first_leg, first!!.toInt()) },
            ctx.getString(R.string.volt_trip_tight).takeIf { state.check?.comfortable == false },
            state.plan?.let { VoltUnknownArea.chargers(ctx, it.stops.size) },
        ).joinToString("\n").ifEmpty { null }
    }

    private fun bindAsk(header: View, state: PrepState) {
        val ask = header.findViewById<View>(R.id.volt_trip_ask)
        ask.isVisible = state is PrepState.NeedsBattery
        if (state !is PrepState.NeedsBattery) return
        val ctx = header.context
        ask.findViewById<View>(R.id.volt_trip_ask_level).setOnClickListener {
            VoltBatteryPicker.show(ctx, state.prefill?.roundToInt(), null) { VoltTripPrep.onInputsChanged() }
        }
        ask.findViewById<View>(R.id.volt_trip_ask_full).setOnClickListener { VoltTripPrep.assumeFullBattery() }
    }

    /**
     * « signalée libre il y a 6 min » only for a recent report on a near stop (km at about 100 km/h); otherwise why
     * not: no status downloaded or published (« disponibilité inconnue »), report too old, or stop too far ahead.
     * [brief], where the line has little room: only the last change, since nothing is said once the network is silent.
     */
    internal fun availability(ctx: Context, stationId: String, km: Int, brief: Boolean = false): String =
        when (val s = VoltChargeAvailability.explain(stationId, km * SECONDS_PER_KM_AT_100)) {
            StatusShown.NotChecked, StatusShown.NoReport -> ctx.getString(R.string.volt_trip_availability_unknown)

            is StatusShown.TooOld -> ctx.getString(R.string.volt_trip_availability_too_old, age(ctx, s.ageMs))

            is StatusShown.TooFarAhead -> ctx.getString(R.string.volt_trip_availability_too_far)

            is StatusShown.Reported -> s.points?.takeIf { s.availability != Availability.UNKNOWN }
                ?.let { live(ctx, it, s.ageMs.takeUnless { brief }) } ?: ctx.reported(s.availability, age(ctx, s.ageMs))
        }

    private fun Context.reported(availability: Availability, age: String): String = when (availability) {
        Availability.AVAILABLE -> getString(R.string.volt_trip_availability_free, age)
        Availability.OCCUPIED -> getString(R.string.volt_trip_availability_busy, age)
        Availability.OUT_OF_SERVICE -> getString(R.string.volt_trip_availability_out, age)
        Availability.UNKNOWN -> getString(R.string.volt_trip_availability_unknown)
    }

    /**
     * « 3 prises rapides signalées libres sur 4 · dernier changement à 14:10 · réseau actualisé il y a 2 min »: an old
     * state must not pass for a fresh one because its network reports about other chargers.
     */
    private fun live(ctx: Context, s: StationStatus, networkAgeMs: Long?): String {
        val fast = s.live?.fastOnly == true
        val said = when {
            s.free > 0 -> ctx.resources.getQuantityString(
                if (fast) R.plurals.volt_live_free_fast else R.plurals.volt_live_free,
                s.free,
                s.free,
                s.points,
            )

            s.occupied > 0 ->
                ctx.getString(if (fast) R.string.volt_live_none_fast else R.string.volt_live_none, s.points)

            else -> ctx.getString(R.string.volt_live_out)
        }
        val now = System.currentTimeMillis()
        val changed = VoltBatteryUi.whenText(ctx, s.reportedAtMs, now)
        if (networkAgeMs == null) return ctx.getString(R.string.volt_live_changed, said, changed)
        return ctx.getString(R.string.volt_live_ages, said, changed, age(ctx, networkAgeMs))
    }

    /** « 6 min ago », « yesterday at 10:06 »: when a report was made, the same words as a battery level. */
    private fun age(ctx: Context, ms: Long): String {
        val now = System.currentTimeMillis()
        return VoltBatteryUi.whenText(ctx, now - ms, now)
    }

    /** One plain sentence per reason (Guillaume's wording, 17/12). */
    private fun reason(ctx: Context, r: ChoiceReason): String = when (r) {
        is ChoiceReason.Saving -> if (r.extraS < SECONDS_PER_MIN) {
            ctx.getString(R.string.volt_reason_saving_free, VoltRouteCost.euros(ctx, r.eur))
        } else {
            ctx.getString(
                R.string.volt_reason_saving,
                VoltRouteCost.euros(ctx, r.eur),
                VoltTripSheetView.duration(ctx, r.extraS),
            )
        }

        is ChoiceReason.PreferredCosts -> r.extraS?.let {
            ctx.getString(
                R.string.volt_reason_preferred_detour,
                VoltTripSheetView.duration(ctx, it),
            )
        } ?: ctx.getString(R.string.volt_reason_preferred_impossible)

        is ChoiceReason.FavouriteCosts ->
            ctx.getString(R.string.volt_reason_favourite, VoltTripSheetView.duration(ctx, r.extraS))

        is ChoiceReason.FavouriteLeft -> ctx.getString(
            R.string.volt_reason_favourite_left,
            r.name,
            VoltTripSheetView.duration(ctx, FavouriteChargers.MAX_EXTRA_S),
        )

        is ChoiceReason.OverPriceLimit -> ctx.resources.getQuantityString(R.plurals.volt_reason_over_limit, r.stops)
    }

    private const val FULL = 100.0
    private const val SECONDS_PER_MIN = 60.0
    private const val SECONDS_PER_KM_AT_100 = 36.0

    internal fun eurPerKwh(ctx: Context, price: ChargePricing.Price?): Double? = price?.eurPerKwh
        ?: TariffDefaults.filled(VoltGarage.selected(ctx)?.tariffs ?: EnergyTariffs()).publicDcEurPerKwh?.value

    /** The station's published price when known, else an indicative or estimated one, said as such. */
    internal fun stopCost(ctx: Context, step: TripSheet.Step.Charge): String? {
        if (!step.useful) return null
        val stored = (step.departureSocPercent - step.arrivalSocPercent).coerceAtLeast(0.0) / 100 *
            VoltVehicle.planningProfile().usableCapacityKwh
        return stopCost(ctx, stored, step.stop.charge.price)
    }

    private fun stopCost(ctx: Context, kwh: Double, price: ChargePricing.Price?): String? {
        val perKwh = eurPerKwh(ctx, price) ?: return null
        val res = when {
            price?.known == true && price.partial -> R.string.volt_trip_stop_cost_partial
            price?.known == true -> R.string.volt_trip_stop_cost_published
            price == null || price.origin == PriceOrigin.ESTIMATED -> R.string.volt_trip_stop_cost
            else -> R.string.volt_trip_stop_cost_indicative
        }
        return ctx.getString(res, VoltRouteCost.euros(ctx, kwh / ChargeStopEnergy.DC_EFFICIENCY * perKwh))
    }
}
