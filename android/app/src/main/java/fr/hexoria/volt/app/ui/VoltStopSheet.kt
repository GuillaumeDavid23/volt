package fr.hexoria.volt.app.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltFavouriteChargers
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.PriceOrigin
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.trip.TripSheet
import kotlin.math.roundToInt

/** The screen a view or a dialog belongs to. */
internal fun Context.hostActivity(): Activity? =
    generateSequence(this) { (it as? ContextWrapper)?.baseContext }.firstNotNullOfOrNull { it as? Activity }

/**
 * Charger sheet of a planned stop. First what decides: the charge, the station, and what may go wrong there. The rest
 * (access checked, detour, price source) is one touch away. Availability is never shown as certain.
 */
internal object VoltStopSheet {
    /** The sheet on screen, to open again when Android rebuilds the screen under it (day to night). */
    private data class Open(val stationId: String, val full: Boolean, val dialog: Dialog?)

    private var open: Open? = null

    fun show(ctx: Context, step: TripSheet.Step.Charge, full: Boolean = false) {
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(step.name ?: ctx.getString(R.string.volt_charger_generic_name))
            .setMessage(VoltStyledText.sections(ctx, if (full) full(ctx, step) else short(ctx, step)))
            .setPositiveButton(android.R.string.ok, null)
        val station = step.stop.charge.stationOnRoute.station
        if (!full) {
            builder.setNeutralButton(R.string.volt_trip_more) { _, _ -> show(ctx, step, full = true) }
        } else if (VoltFavouriteChargers.canPrefer(ctx, station)) {
            builder.setNegativeButton(VoltFavouriteChargers.action(ctx, station)) { _, _ ->
                VoltFavouriteChargers.toggle(ctx, station)
            }
        }
        val dialog = builder.create()
        val mine = Open(station.id, full, dialog)
        open = mine
        dialog.show()
        val activity = ctx.hostActivity()
        // Closed, or taken away with a screen being rebuilt: only the second one comes back.
        dialog.window?.decorView?.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit

            override fun onViewDetachedFromWindow(v: View) {
                if (open === mine) open = mine.copy(dialog = null).takeIf { activity?.isChangingConfigurations == true }
            }
        })
    }

    /** Opens the sheet again on the rebuilt screen, as long as the trip still stops there. */
    fun restore(panel: View, sheet: TripSheet?) {
        val lost = open?.takeIf { it.dialog == null } ?: return
        val step = sheet?.steps.orEmpty().filterIsInstance<TripSheet.Step.Charge>()
            .firstOrNull { it.stop.charge.stationOnRoute.station.id == lost.stationId } ?: return
        show(panel.context, step, lost.full)
    }

    /** What decides, without titles: a glance is enough. */
    private fun short(ctx: Context, step: TripSheet.Step.Charge): List<Pair<String?, List<String>>> {
        val stop = step.stop.charge
        val s = stop.stationOnRoute.station
        return listOf(
            null to charge(ctx, step),
            "" to listOfNotNull(
                favourite(ctx, stop),
                "${network(ctx, stop)} · ${power(ctx, stop)}",
                points(ctx, stop),
                VoltMealText.place(ctx, stop),
                report(ctx, stop) ?: ctx.getString(R.string.volt_charger_availability_short),
                access(ctx, stop.stationOnRoute).takeIf { stop.stationOnRoute.access != AccessCheck.VERIFIED },
                VoltChargerHoursText.atStop(ctx, stop),
                ctx.getString(R.string.volt_charger_card_no).takeIf { s.cardPayment == false },
                VoltAdviceText.backupOf(ctx, s.id),
            ),
        )
    }

    private fun full(ctx: Context, step: TripSheet.Step.Charge): List<Pair<String?, List<String>>> {
        val stop = step.stop.charge
        val s = stop.stationOnRoute.station
        val before = listOfNotNull(
            VoltMealText.place(ctx, stop),
            report(ctx, stop) ?: ctx.getString(R.string.volt_charger_availability_unknown),
            access(ctx, stop.stationOnRoute),
            VoltChargerHoursText.atStop(ctx, stop) ?: ctx.getString(R.string.volt_charger_hours_unknown)
                .takeIf { s.hours == null },
            detour(ctx, stop),
            VoltAdviceText.backupOf(ctx, s.id),
        )
        val charger = listOfNotNull(
            favourite(ctx, stop),
            power(ctx, stop),
            network(ctx, stop),
            points(ctx, stop),
            s.cardPayment?.let {
                ctx.getString(if (it) R.string.volt_charger_card_yes else R.string.volt_charger_card_no)
            },
            s.pricing,
            priceSource(ctx, stop.price),
            ctx.getString(R.string.volt_charger_source),
        )
        return listOf(
            null to charge(ctx, step),
            ctx.getString(R.string.volt_charger_section_before) to before,
            ctx.getString(R.string.volt_charger_section_charger) to charger,
        )
    }

    /** Time, levels in and out, cost; nothing for a charger the trip does not need. */
    private fun charge(ctx: Context, step: TripSheet.Step.Charge): List<String> {
        if (!step.useful) return emptyList()
        val levels = ctx.getString(
            R.string.volt_prep_soc_range,
            step.arrivalSocPercent.roundToInt().coerceAtLeast(0),
            step.departureSocPercent.roundToInt(),
        )
        return listOf(
            VoltMealText.time(ctx, step.stop.charge),
            listOfNotNull(levels, VoltTripPanel.stopCost(ctx, step)).joinToString(" · "),
        )
    }

    private fun favourite(ctx: Context, stop: ChargeStop): String? = ctx.getString(R.string.volt_favourite_mine)
        .takeIf { VoltFavouriteChargers.isPreferred(ctx, stop.stationOnRoute.station) }

    private fun network(ctx: Context, stop: ChargeStop): String =
        ChargerNames.operator(stop.stationOnRoute.station.network)
            ?: ctx.getString(R.string.volt_charger_network_unknown)

    private fun power(ctx: Context, stop: ChargeStop): String {
        val kw = stop.stationOnRoute.station.maxPowerKw
        val carMax = VoltVehicle.profile.dcCurve.peakKw.roundToInt()
        return listOfNotNull(
            ctx.getString(R.string.volt_trip_station_power, kw.roundToInt()),
            carMax.takeIf { it < kw }?.let { ctx.getString(R.string.volt_trip_stop_car_max, it) },
        ).joinToString(" · ")
    }

    private fun points(ctx: Context, stop: ChargeStop): String? {
        val points = VoltChargerCard.points(ctx, stop.stationOnRoute.station) ?: return null
        return "${ctx.getString(R.string.volt_charger_points_label)} : $points"
    }

    /** The dated report (QualiCharge) in the words of the timeline; null without one. */
    private fun report(ctx: Context, stop: ChargeStop): String? =
        VoltTripPanel.availability(ctx, stop.stationOnRoute.station.id, stop.stationOnRoute.routeKm.roundToInt())
            .takeIf { it != ctx.getString(R.string.volt_trip_availability_unknown) }

    /** What the router said of the stop's access; nothing for a stop away from fast roads (nothing to cross). */
    private fun access(ctx: Context, along: StationOnRoute): String? = when {
        !along.nearFastRoad -> null
        along.access == AccessCheck.VERIFIED -> ctx.getString(R.string.volt_trip_access_verified)
        along.access == AccessCheck.UNREACHABLE -> ctx.getString(R.string.volt_trip_access_unreachable)
        else -> ctx.getString(R.string.volt_trip_access_unchecked)
    }

    /** What leaving the road for it takes, energy at the price of the charge; nothing under a kilometre. */
    private fun detour(ctx: Context, stop: ChargeStop): String? {
        val on = stop.stationOnRoute
        val km = on.detourKm.roundToInt()
        val speed = VoltTripPrep.prep.configured.detourSpeedKmh
        val perKwh = VoltTripPanel.eurPerKwh(ctx, stop.price)
        if (km < 1 || perKwh == null) return null
        val kwh = VoltVehicle.planningEstimator().segmentKwh(RouteSegment(on.detourKm, speed))
        return ctx.getString(
            R.string.volt_charger_detour_cost,
            km,
            VoltTripSheetView.duration(ctx, on.detourS(speed)),
            VoltRouteCost.euros(ctx, kwh / ChargeStopEnergy.DC_EFFICIENCY * perKwh),
        )
    }

    /** Where an indicative price comes from; nothing for the station's own or a mere estimate. */
    private fun priceSource(ctx: Context, price: ChargePricing.Price?): String? {
        val res = when (price?.origin) {
            PriceOrigin.DECLARED -> R.string.volt_charger_price_declared
            PriceOrigin.OPERATOR -> R.string.volt_charger_price_operator
            else -> return null
        }
        return ctx.getString(res)
    }
}
