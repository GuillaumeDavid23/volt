package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.util.StringUtils
import app.organicmaps.util.Utils
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltAutoStops
import fr.hexoria.volt.app.VoltChargeAvailability
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChoiceReason
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.Leg
import fr.hexoria.volt.ev.trip.PrepState
import kotlin.math.roundToInt

/**
 * The VoltNav trip preparation inside the route planning sheet, in three levels as the sheet opens:
 * compact (total time with charging, distance, arrival level, number of charges, cost), intermediate (vehicle,
 * departure level, driving and charging times, routes compared) and detailed (timeline of stops and charges).
 *
 * It shows one state at a time from [VoltTripPrep]: while chargers are searched, the panel says so instead of an
 * alarming « range too short »; a real, unsolved energy problem stays shown as such.
 */
object VoltTripPanel {
    /** [anchor] is any view of the planning panel; returns true when the panel replaced the plain time line. */
    @JvmStatic
    fun bind(anchor: View, info: RoutingInfo?): Boolean {
        val root = anchor.rootView
        val header = root.findViewById<View>(R.id.volt_trip_header) ?: return false
        val details = root.findViewById<View>(R.id.volt_trip_details)
        val show = info != null && VoltTripPrep.applies()
        header.isVisible = show
        details?.isVisible = show
        if (!show) return false
        val state = VoltTripPrep.state()
        bindTotal(header, info!!, state)
        bindStatus(header, state)
        bindAsk(header, state)
        details?.let { bindDetails(it, info, state) }
        return true
    }

    /** The checked figures of the shown route, once the trip is ready: what every line of the panel reads. */
    private fun shown(state: PrepState) = VoltTripPrep.options.active
        ?.takeIf { it.checked && state is PrepState.Ready && it.id.generation == state.generation }

    private fun bindTotal(header: View, info: RoutingInfo, state: PrepState) {
        val ctx = header.context
        val ready = state as? PrepState.Ready
        val option = shown(state)
        val chargeS = option?.chargeS ?: ready?.let { it.check?.chargeTimeS ?: it.plan?.chargeTimeS } ?: 0.0
        val totalS = option?.totalS?.roundToInt() ?: (info.totalTimeInSeconds + chargeS.roundToInt())
        header.findViewById<TextView>(R.id.volt_trip_total).text = ctx.getString(
            R.string.volt_trip_total,
            StringUtils.nativeFormatRoutingDuration(totalS),
            info.distToTarget.toString(ctx),
        )
        val facts = header.findViewById<TextView>(R.id.volt_trip_facts)
        facts.isVisible = ready != null
        if (ready == null) return
        val stops = option?.stopCount ?: ready.plan?.stops?.size ?: 0
        val arrival = option?.arrivalSocPercent ?: ready.check?.arrivalSocPercent ?: ready.plan?.arrivalSocPercent
        val parts = listOfNotNull(
            ctx.getString(R.string.volt_trip_arrival_at, Utils.formatArrivalTime(ctx, totalS)),
            if (stops == 0) {
                ctx.getString(R.string.volt_trip_no_stop)
            } else {
                ctx.resources.getQuantityString(R.plurals.volt_trip_stops, stops, stops)
            },
            arrival?.let {
                val res = if (VoltTripPrep.isAssumingFull()) {
                    R.string.volt_trip_arrival_soc_assumed
                } else {
                    R.string.volt_trip_arrival_soc
                }
                ctx.getString(res, it.roundToInt().coerceAtLeast(0))
            },
            VoltRouteCost.shortEnergy(ctx),
        )
        facts.text = parts.joinToString(" · ")
    }

    private fun bindStatus(header: View, state: PrepState) {
        val ctx = header.context
        val box = header.findViewById<View>(R.id.volt_trip_status)
        val text = header.findViewById<TextView>(R.id.volt_trip_status_text)
        val progress = header.findViewById<ProgressBar>(R.id.volt_trip_progress)
        val (message, busy, alert) = when (state) {
            is PrepState.Routing -> Triple(ctx.getString(R.string.volt_trip_routing), true, false)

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
        box.isVisible = message != null
        text.text = message
        progress.isVisible = busy
        box.setBackgroundResource(if (alert) R.drawable.bg_volt_notice_warning else R.drawable.bg_volt_notice)
        val rescue = VoltTripPrep.firstCharger.takeIf { state is PrepState.Unreachable }
        header.findViewById<MaterialButton>(R.id.volt_trip_first_charger).apply {
            isVisible = rescue != null
            rescue?.let {
                this.text = ctx.getString(
                    R.string.volt_trip_first_charger,
                    ChargerNames.readable(it.station) ?: ctx.getString(R.string.volt_charger_generic_name),
                    it.roadKm.roundToInt(),
                )
            }
            setOnClickListener { VoltTripPrep.goViaFirstCharger(ctx) }
        }
    }

    private fun unreachable(ctx: Context, state: PrepState.Unreachable): String = when (state.reason) {
        PrepState.Reason.NO_STATIONS_LOADED -> ctx.getString(R.string.volt_trip_no_stations)

        PrepState.Reason.ROUTE_FAILED -> ctx.getString(R.string.volt_trip_route_failed)

        else -> ctx.getString(R.string.volt_trip_unreachable) + "\n" +
            ctx.getString(R.string.volt_trip_unreachable_hint)
    } + "\n" + ctx.getString(R.string.volt_trip_start_anyway)

    private fun ready(ctx: Context, state: PrepState.Ready): String? {
        val lowFirst = state.plan?.takeIf { it.lowFirstLeg }?.stops?.firstOrNull()
        val first = state.check?.legs?.firstOrNull()?.socArrival ?: lowFirst?.arrivalSocPercent
        return listOfNotNull(
            lowFirst?.let { ctx.getString(R.string.volt_trip_low_first_leg, first!!.toInt()) },
            ctx.getString(R.string.volt_trip_tight).takeIf { state.check?.comfortable == false },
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

    private fun bindDetails(details: View, info: RoutingInfo, state: PrepState) {
        val ctx = details.context
        val ready = state as? PrepState.Ready
        val option = shown(state)
        val chargeS = option?.chargeS ?: ready?.let { it.check?.chargeTimeS ?: it.plan?.chargeTimeS } ?: 0.0
        val driveS = option?.driveS?.roundToInt() ?: info.totalTimeInSeconds
        details.findViewById<TextView>(R.id.volt_trip_split).apply {
            isVisible = chargeS > 0
            text = ctx.getString(
                R.string.volt_trip_split,
                StringUtils.nativeFormatRoutingDuration(driveS),
                StringUtils.nativeFormatRoutingDuration(chargeS.roundToInt()),
            )
        }
        details.findViewById<TextView>(R.id.volt_trip_reasons).apply {
            val lines = if (ready != null) VoltTripPrep.reasons.map { reason(ctx, it) } else emptyList()
            isVisible = lines.isNotEmpty()
            text = lines.joinToString("\n")
        }
        bindAlternatives(details, state)
        bindTimeline(details, ready)
        details.findViewById<MaterialButton>(R.id.volt_trip_check_availability).apply {
            isVisible = ready?.plan?.stops?.isNotEmpty() == true
            isEnabled = !VoltChargeAvailability.busy
            setOnClickListener { button ->
                button.isEnabled = false
                VoltChargeAvailability.refresh(ctx) { ok ->
                    if (!ok) Toast.makeText(ctx, R.string.volt_trip_availability_failed, Toast.LENGTH_LONG).show()
                    VoltTripPrep.onInputsChanged()
                    VoltTripPrep.notifyChanged()
                }
            }
        }
    }

    /**
     * « signalée libre il y a 6 min » only for a recent report on a near stop (km at about 100 km/h);
     * otherwise « disponibilité inconnue ».
     */
    private fun availability(ctx: Context, stationId: String, km: Int): String {
        val (shown, at) = VoltChargeAvailability.shown(stationId, km * SECONDS_PER_KM_AT_100)
        val minutes = at?.let { ((System.currentTimeMillis() - it) / MS_PER_MIN).toInt() }
        return when {
            minutes == null -> ctx.getString(R.string.volt_trip_availability_unknown)
            shown == Availability.AVAILABLE -> ctx.getString(R.string.volt_trip_availability_free, minutes)
            shown == Availability.OCCUPIED -> ctx.getString(R.string.volt_trip_availability_busy, minutes)
            else -> ctx.getString(R.string.volt_trip_availability_unknown)
        }
    }

    /** One plain sentence per reason (Guillaume's wording, 17/12). */
    private fun reason(ctx: Context, r: ChoiceReason): String = when (r) {
        is ChoiceReason.Saving -> if (r.extraS < SECONDS_PER_MIN) {
            ctx.getString(R.string.volt_reason_saving_free, VoltRouteCost.euros(ctx, r.eur))
        } else {
            ctx.getString(
                R.string.volt_reason_saving,
                VoltRouteCost.euros(ctx, r.eur),
                StringUtils.nativeFormatRoutingDuration(r.extraS.roundToInt()),
            )
        }

        is ChoiceReason.PreferredCosts -> r.extraS?.let {
            ctx.getString(
                R.string.volt_reason_preferred_detour,
                StringUtils.nativeFormatRoutingDuration(it.roundToInt()),
            )
        } ?: ctx.getString(R.string.volt_reason_preferred_impossible)

        is ChoiceReason.OverPriceLimit -> ctx.resources.getQuantityString(R.plurals.volt_reason_over_limit, r.stops)
    }

    /**
     * Every route of the current request from [VoltTripPrep.options]: the shown one with the figures of the route
     * built through its stops (the same as the summary above), the others with their own plan.
     */
    private fun bindAlternatives(details: View, state: PrepState) {
        val ctx = details.context
        val list = details.findViewById<LinearLayout>(R.id.volt_trip_alternatives)
        val options = VoltTripPrep.options.all.filter { it.id.generation == state.generation }
        details.findViewById<View>(R.id.volt_trip_alternatives_title).isVisible = options.size >= 2
        list.removeAllViews()
        if (options.size < 2) return
        val inflater = LayoutInflater.from(ctx)
        for (o in options.sortedBy { it.totalS }) {
            val row = inflater.inflate(R.layout.volt_trip_alternative, list, false)
            val stops = if (o.stopCount == 0) {
                ctx.getString(R.string.volt_trip_no_stop)
            } else {
                ctx.resources.getQuantityString(R.plurals.volt_trip_stops, o.stopCount, o.stopCount)
            }
            val title = ctx.getString(
                R.string.volt_trip_alt_title,
                StringUtils.nativeFormatRoutingDuration(o.totalS.roundToInt()),
                if (o.feasible) stops else ctx.getString(R.string.volt_trip_alt_infeasible),
            )
            row.findViewById<TextView>(R.id.volt_trip_alt_title).text =
                if (o.active) "$title ${ctx.getString(R.string.volt_trip_alt_active)}" else title
            row.findViewById<TextView>(R.id.volt_trip_alt_text).text = ctx.getString(
                R.string.volt_trip_alt_text,
                "${o.distanceKm.roundToInt()} km",
                VoltRouteCost.energyText(ctx, o.energyCost),
                ctx.getString(
                    when (o.toll) {
                        is TollInfo.Tolled -> R.string.volt_trip_alt_toll
                        TollInfo.None -> R.string.volt_trip_alt_no_toll
                        TollInfo.Unknown -> R.string.volt_trip_alt_toll_unknown
                    },
                ),
            )
            row.isActivated = o.active
            if (!o.active) row.setOnClickListener { VoltTripPrep.chooseAlternative(o) }
            list.addView(row)
        }
    }

    private fun bindTimeline(details: View, ready: PrepState.Ready?) {
        val list = details.findViewById<LinearLayout>(R.id.volt_trip_timeline)
        list.removeAllViews()
        val title = details.findViewById<View>(R.id.volt_trip_timeline_title)
        title.isVisible = ready != null
        if (ready == null) return
        val legs = ready.check?.legs.orEmpty()
        val legByStation = legs.mapNotNull { l -> l.stop?.let { it.stationOnRoute.station.id to l } }.toMap()
        departureSoc(legs)?.let { addRow(list, departure(list, it)) }
        val points = Framework.nativeGetRoutePoints().filter { it.mPointType == RouteMarkType.Intermediate }
        for (p in points.filterNot { it.mIsPassed }) {
            val row = if (VoltAutoStops.isChargingStop(p)) {
                val entry = VoltAutoStops.chargeEntry(p)
                val stop = entry?.stop
                    ?: ready.plan?.stops?.firstOrNull { it.stationOnRoute.station.id == entry?.stationId }
                charge(list, p, stop, entry?.stationId?.let { legByStation[it] })
            } else {
                userStop(list, p)
            }
            addRow(list, row)
        }
        val arrival = ready.check?.arrivalSocPercent ?: ready.plan?.arrivalSocPercent
        arrival?.let { addRow(list, arrivalRow(list, it)) }
    }

    private fun addRow(list: LinearLayout, row: View) = list.addView(row)

    private fun departureSoc(legs: List<Leg>): Double? = legs.firstOrNull()?.socStart
        ?: if (VoltTripPrep.isAssumingFull()) FULL else VoltVehicle.freshBattery()?.socPercent

    private const val FULL = 100.0
    private const val SECONDS_PER_MIN = 60.0
    private const val SECONDS_PER_KM_AT_100 = 36.0
    private const val MS_PER_MIN = 60_000L

    private fun baseRow(list: LinearLayout, icon: Int, tint: Int, name: String): View {
        val row = LayoutInflater.from(list.context).inflate(R.layout.volt_trip_stop, list, false)
        row.findViewById<ImageView>(R.id.volt_trip_stop_icon).apply {
            setImageResource(icon)
            ImageViewCompat.setImageTintList(this, ContextCompat.getColorStateList(context, tint))
        }
        row.findViewById<TextView>(R.id.volt_trip_stop_name).text = name
        row.findViewById<View>(R.id.volt_trip_stop_line1).isVisible = false
        row.findViewById<View>(R.id.volt_trip_stop_line2).isVisible = false
        row.findViewById<View>(R.id.volt_trip_stop_bar).isVisible = false
        row.findViewById<View>(R.id.volt_trip_stop_actions).isVisible = false
        return row
    }

    private fun departure(list: LinearLayout, soc: Double): View = baseRow(
        list,
        R.drawable.ic_volt_battery,
        R.color.volt_success,
        list.context.getString(R.string.volt_trip_start_line, soc.roundToInt()),
    )

    private fun userStop(list: LinearLayout, p: RouteMarkData): View {
        val row = baseRow(list, R.drawable.ic_volt_pin, R.color.volt_on_surface_secondary, p.mTitle.orEmpty())
        row.findViewById<TextView>(R.id.volt_trip_stop_line1).apply {
            isVisible = true
            text = list.context.getString(R.string.volt_trip_user_stop)
        }
        return row
    }

    private fun arrivalRow(list: LinearLayout, soc: Double): View = baseRow(
        list,
        R.drawable.ic_volt_flag,
        R.color.volt_brand,
        list.context.getString(R.string.volt_trip_arrival_line, soc.roundToInt().coerceAtLeast(0)),
    )

    private fun charge(list: LinearLayout, p: RouteMarkData, stop: ChargeStop?, leg: Leg?): View {
        val ctx = list.context
        val station = stop?.stationOnRoute?.station
        val name = station?.let { ChargerNames.readable(it) }
            ?: p.mTitle.orEmpty().removePrefix(fr.hexoria.volt.ev.ChargingStopMarks.TITLE_PREFIX)
        val row = baseRow(list, R.drawable.ic_volt_charging, R.color.volt_brand, name)
        if (station != null) {
            val km = (leg?.endKm ?: stop.stationOnRoute.routeKm).roundToInt()
            val carMax = VoltVehicle.profile.dcCurve.peakKw.roundToInt()
            val parts = listOfNotNull(
                ctx.getString(R.string.volt_trip_stop_where, km, station.maxPowerKw.roundToInt()),
                ctx.getString(R.string.volt_trip_stop_car_max, carMax).takeIf { carMax < station.maxPowerKw },
                availability(ctx, station.id, km),
            )
            row.findViewById<TextView>(R.id.volt_trip_stop_line1).apply {
                isVisible = true
                text = parts.joinToString(" · ")
            }
            val arrive = leg?.socArrival ?: stop.arrivalSocPercent
            val leave = leg?.chargeTo ?: stop.departureSocPercent
            val seconds = leg?.chargeTimeS ?: stop.chargeTimeS
            val stored = (leave - arrive).coerceAtLeast(0.0) / 100 * VoltVehicle.profile.usableCapacityKwh
            val cost = stopCost(ctx, stored, stop.price)
            row.findViewById<TextView>(R.id.volt_trip_stop_line2).apply {
                isVisible = true
                // A driver's own stop the trip does not need to charge at: said, never shown as a 0 % charge.
                if (leg != null && !leg.chargesUsefully) {
                    text = ctx.getString(R.string.volt_trip_stop_no_charge, arrive.roundToInt())
                    return@apply
                }
                text = listOfNotNull(
                    ctx.getString(
                        R.string.volt_trip_stop_levels,
                        arrive.roundToInt(),
                        leave.roundToInt(),
                        StringUtils.nativeFormatRoutingDuration(seconds.roundToInt()),
                    ),
                    cost,
                ).joinToString(" · ")
            }
            row.findViewById<ProgressBar>(R.id.volt_trip_stop_bar).apply {
                isVisible = true
                progress = arrive.roundToInt().coerceIn(0, 100)
                secondaryProgress = leave.roundToInt().coerceIn(0, 100)
            }
        }
        row.findViewById<View>(R.id.volt_trip_stop_actions).isVisible = true
        row.findViewById<View>(R.id.volt_trip_stop_details).setOnClickListener { showDetails(ctx, name, stop) }
        row.findViewById<View>(R.id.volt_trip_stop_remove).setOnClickListener { VoltTripPrep.removeStop(p) }
        return row
    }

    /** The station's published price when known, else the vehicle's fallback price, shown as an estimate. */
    private fun stopCost(ctx: Context, kwh: Double, price: ChargePricing.Price?): String? {
        val published = price?.takeIf { it.known }?.eurPerKwh
        if (published != null) {
            val eur = VoltRouteCost.euros(ctx, kwh / ChargeStopEnergy.DC_EFFICIENCY * published)
            val res = when {
                price.partial -> R.string.volt_trip_stop_cost_partial
                else -> R.string.volt_trip_stop_cost_published
            }
            return ctx.getString(res, eur)
        }
        val tariffs = TariffDefaults.filled(VoltGarage.selected(ctx)?.tariffs ?: EnergyTariffs())
        val price = tariffs.publicDcEurPerKwh?.value ?: return null
        return ctx.getString(
            R.string.volt_trip_stop_cost,
            VoltRouteCost.euros(ctx, kwh / ChargeStopEnergy.DC_EFFICIENCY * price),
        )
    }

    private fun showDetails(ctx: Context, name: String, stop: ChargeStop?) {
        val s = stop?.stationOnRoute?.station
        val lines = listOfNotNull(
            s?.network ?: ctx.getString(R.string.volt_charger_network_unknown),
            s?.let { ctx.getString(R.string.volt_charger_power_kw, it.maxPowerKw.roundToInt().toString()) },
            s?.pointCount?.let { "${ctx.getString(R.string.volt_charger_points_label)} : $it" },
            s?.cardPayment?.let {
                ctx.getString(if (it) R.string.volt_charger_card_yes else R.string.volt_charger_card_no)
            },
            s?.pricing,
            ctx.getString(R.string.volt_charger_availability_unknown),
            ctx.getString(R.string.volt_charger_source),
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(name)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
