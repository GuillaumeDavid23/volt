package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.app.smart.VoltSmartText
import fr.hexoria.volt.app.ui.VoltChargerHoursText
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.app.ui.VoltMealText
import fr.hexoria.volt.app.ui.VoltTripPanel
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverChoice
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.charge.ChargeNeed
import fr.hexoria.volt.ev.charge.ChargeProposal
import fr.hexoria.volt.ev.charge.ChargeSwap
import fr.hexoria.volt.ev.charge.SlowChargers
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelProposal
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** The words of a [DriverQuestion], the same on the phone banner and in the car. */
object VoltQuestionText {
    @JvmStatic
    fun title(context: Context, question: DriverQuestion): String = when (question) {
        is DriverQuestion.AddCharge -> title(context, question.proposal)

        is DriverQuestion.DropCharge -> context.getString(
            R.string.volt_spare_title,
            simulated(context),
            question.spare.arrivalPercent.roundToInt(),
        )

        is DriverQuestion.ReplaceCharge -> context.getString(R.string.volt_a6_ask_replace)

        is DriverQuestion.AddFuel -> title(context, question.proposal)

        is DriverQuestion.FuelFilled -> context.getString(R.string.volt_a6_ask_filled)

        is DriverQuestion.ConfirmLevel -> context.getString(R.string.volt_a6_ask_level, question.percent)

        is DriverQuestion.CheckLevel -> context.getString(R.string.volt_a6_ask_check_level, question.percent)

        is DriverQuestion.LevelAfterCharge -> context.getString(R.string.volt_a6_ask_after_charge)

        is DriverQuestion.MealStop -> context.getString(R.string.volt_meal_ask_stop, question.pause.stop.place.name)

        is DriverQuestion.ChargeThere -> chargeThere(context, question.place)

        is DriverQuestion.WayBack -> wayBack(context, question.place)

        is DriverQuestion.OtherRoute -> VoltSmartText.otherRoute(context, question.route)
    }

    private fun chargeThere(context: Context, place: String?): String = place
        ?.let { context.getString(R.string.volt_a6_ask_charge_there, it) }
        ?: context.getString(R.string.volt_a6_ask_charge_there_unnamed)

    /** « Abbeville : faut-il prévoir le retour ? » */
    internal fun wayBack(context: Context, place: String?): String = place?.takeIf { it.isNotEmpty() }
        ?.let { context.getString(R.string.volt_ask_way_back, it) }
        ?: context.getString(R.string.volt_ask_way_back_unnamed)

    /** What helps to answer, or null. */
    @JvmStatic
    fun detail(context: Context, question: DriverQuestion): String? = when (question) {
        is DriverQuestion.AddCharge -> detail(context, question.proposal)

        is DriverQuestion.DropCharge -> context.getString(
            R.string.volt_car_ask_station,
            km(context, question.spare.stop),
            name(context, question.spare.stop),
        )

        is DriverQuestion.ReplaceCharge -> detail(context, question.swap)

        is DriverQuestion.AddFuel -> question.proposal.choice?.let { VoltFuelText.stop(context, it) }
            ?: context.getString(
                if (question.proposal.noList) R.string.volt_fuel_no_list else R.string.volt_a6_ask_no_fuel,
            )

        is DriverQuestion.MealStop -> VoltMealText.pause(context, question.pause)

        is DriverQuestion.OtherRoute -> VoltSmartText.otherRouteDetail(context, question.route)

        else -> null
    }

    /** Read at a glance: the host cuts an alert after two lines, and the panel already shows the levels. */
    fun carTitle(context: Context, question: DriverQuestion): String = when (question) {
        is DriverQuestion.AddCharge -> simulated(context) + context.getString(
            if (question.critical) R.string.volt_car_ask_risk else R.string.volt_car_ask_comfort,
        )

        is DriverQuestion.AddFuel -> context.getString(
            if (question.critical) R.string.volt_car_ask_fuel_risk else R.string.volt_car_ask_fuel,
        )

        else -> title(context, question)
    }

    /** The distance and the doubts first: only the name of the charger may be cut. */
    fun carDetail(context: Context, question: DriverQuestion): String? {
        val stop = when (question) {
            is DriverQuestion.AddCharge -> question.proposal.first
            is DriverQuestion.ReplaceCharge -> question.swap.stop
            else -> return detail(context, question)
        }
        val on = stop?.stationOnRoute ?: return context.getString(R.string.volt_car_ask_no_station)
        val place = context.getString(R.string.volt_car_ask_station, km(context, on), carName(context, on))
        return if (on.accessToConfirm) "${context.getString(R.string.volt_trip_access_to_confirm)}\n$place" else place
    }

    @JvmStatic
    fun button(context: Context, question: DriverQuestion, choice: DriverChoice): String = context.getString(
        when (choice) {
            DriverChoice.ADD_STOP, DriverChoice.REMOVE_STOP, DriverChoice.REPLACE_STOP, DriverChoice.KEEP_STOP,
            DriverChoice.CHANGE_ROUTE, DriverChoice.KEEP_ROUTE,
            -> stopOrRoute(choice)

            DriverChoice.GO_ON -> R.string.volt_a6_go_on

            DriverChoice.YES ->
                if (question is DriverQuestion.CheckLevel) R.string.volt_a6_level_right else R.string.volt_a6_yes

            DriverChoice.CORRECT -> R.string.volt_a6_level_correct

            DriverChoice.LESS_10, DriverChoice.LESS_5, DriverChoice.LESS_2,
            DriverChoice.MORE_2, DriverChoice.MORE_5, DriverChoice.MORE_10,
            -> correction(choice)

            DriverChoice.NO ->
                if (question is DriverQuestion.LevelAfterCharge) R.string.volt_a6_not_charged else R.string.volt_a6_no

            DriverChoice.ANOTHER -> R.string.volt_meal_another

            DriverChoice.DO_NOT_KNOW -> R.string.volt_a6_do_not_know

            DriverChoice.ENTER_LEVEL ->
                if (question is DriverQuestion.ConfirmLevel) {
                    R.string.volt_a6_change_level
                } else {
                    R.string.volt_a6_enter_level
                }
        },
    )

    private fun stopOrRoute(choice: DriverChoice): Int = when (choice) {
        DriverChoice.REMOVE_STOP -> R.string.volt_replan_remove
        DriverChoice.REPLACE_STOP -> R.string.volt_trip_stop_replace
        DriverChoice.CHANGE_ROUTE -> R.string.volt_route_change
        DriverChoice.KEEP_STOP, DriverChoice.KEEP_ROUTE -> R.string.volt_spare_keep
        else -> R.string.volt_a6_add_stop
    }

    private fun correction(choice: DriverChoice): Int = when (choice) {
        DriverChoice.LESS_10 -> R.string.volt_a6_less_10
        DriverChoice.LESS_5 -> R.string.volt_a6_less_5
        DriverChoice.LESS_2 -> R.string.volt_a6_less_2
        DriverChoice.MORE_2 -> R.string.volt_a6_more_2
        DriverChoice.MORE_5 -> R.string.volt_a6_more_5
        else -> R.string.volt_a6_more_10
    }

    /** Said once, short: the figure, and where to charge. */
    fun spoken(context: Context, p: ChargeProposal): String {
        val km = p.first?.stationOnRoute?.routeKm?.roundToInt()?.coerceAtLeast(1)
        return when {
            km == null -> context.getString(R.string.volt_a6_say_risk_none)
            p.need == ChargeNeed.BREAKDOWN -> context.getString(R.string.volt_a6_say_risk, km)
            p.atStop -> context.getString(R.string.volt_a6_say_comfort_stop, km)
            else -> context.getString(R.string.volt_a6_say_comfort, p.arrivalWithoutPercent.roundToInt(), km)
        }
    }

    fun spoken(context: Context, p: FuelProposal): String {
        val km = p.choice?.stop?.kmAhead?.roundToInt()?.coerceAtLeast(1)
        return when {
            km == null && p.noList -> context.getString(R.string.volt_a6_say_fuel_risk_no_list)
            km == null -> context.getString(R.string.volt_a6_say_fuel_risk_none)
            p.need == FuelNeed.BREAKDOWN -> context.getString(R.string.volt_a6_say_fuel_risk, km)
            else -> context.getString(R.string.volt_a6_say_fuel_comfort, km)
        }
    }

    /** In steps of 10 km, on the prudent side: an estimate is no better. */
    private fun title(context: Context, p: FuelProposal): String = context.getString(
        if (p.need == FuelNeed.BREAKDOWN) R.string.volt_a6_ask_fuel_risk else R.string.volt_a6_ask_fuel,
        (p.rangeKm / RANGE_STEP_KM).toInt() * RANGE_STEP_KM,
    )

    private fun simulated(context: Context): String =
        if (VoltVehicle.telemetryStatus() == TelemetryStatus.LIVE_SIMULATED) {
            context.getString(R.string.volt_sim_prefix)
        } else {
            ""
        }

    private fun title(context: Context, p: ChargeProposal): String {
        val tag = simulated(context)
        if (p.need == ChargeNeed.BREAKDOWN) {
            return context.getString(if (p.atStop) R.string.volt_a6_ask_risk_stop else R.string.volt_a6_ask_risk, tag)
        }
        val text = if (p.atStop) R.string.volt_a6_ask_comfort_stop else R.string.volt_a6_ask_comfort
        return context.getString(text, tag, p.arrivalWithoutPercent.roundToInt())
    }

    private fun detail(context: Context, p: ChargeProposal): String {
        val stop = p.first ?: return context.getString(R.string.volt_a6_ask_no_station)
        val lines = mutableListOf(station(context, p, stop))
        val on = stop.stationOnRoute
        lines += doubts(context, stop)
        // A fallback matters when the choice is not comfortable: a real risk, or a charger that is not certain.
        val backup = p.backup?.takeIf { p.need == ChargeNeed.BREAKDOWN || on.accessToConfirm }
        if (backup !=
            null
        ) {
            lines += context.getString(R.string.volt_a6_ask_backup, name(context, backup), km(context, backup))
        }
        return lines.joinToString("\n")
    }

    private fun doubts(context: Context, stop: ChargeStop): String {
        val on = stop.stationOnRoute
        val hidden = VoltGarage.selected(context)?.chargeChoice?.hideSlow == true
        return listOfNotNull(
            context.getString(R.string.volt_slow_back).takeIf { hidden && SlowChargers.isSlow(on.station) },
            context.getString(R.string.volt_trip_access_to_confirm).takeIf { on.accessToConfirm },
            VoltChargerHoursText.atStop(context, stop),
            VoltTripPanel.availability(context, on.station.id, on.routeKm.roundToInt(), brief = true),
        ).joinToString(" · ")
    }

    private fun detail(context: Context, swap: ChargeSwap): String = context.getString(
        R.string.volt_a6_ask_station,
        name(context, swap.stop.stationOnRoute),
        km(context, swap.stop.stationOnRoute),
        VoltNavTrip.duration(context, swap.detourS.roundToLong()),
        VoltNavTrip.duration(context, swap.stop.chargeTimeS.roundToLong()),
        swap.arrivalPercent.roundToInt(),
    ) + "\n" + doubts(context, swap.stop)

    private fun station(context: Context, p: ChargeProposal, stop: ChargeStop): String = context.getString(
        if (p.atStop) R.string.volt_a6_ask_station_stop else R.string.volt_a6_ask_station,
        name(context, stop.stationOnRoute),
        km(context, stop.stationOnRoute),
        VoltNavTrip.duration(context, p.detourS.roundToLong()),
        VoltNavTrip.duration(context, p.added.sumOf { it.chargeTimeS }.roundToLong()),
        (p.arrivalPercent ?: 0.0).roundToInt(),
    )

    private fun name(context: Context, s: StationOnRoute): String =
        ChargerNames.readable(s.station) ?: context.getString(R.string.volt_charger_generic_name)

    private fun carName(context: Context, s: StationOnRoute): String =
        ChargerNames.brief(s.station) ?: context.getString(R.string.volt_charger_generic_name)

    private fun km(context: Context, s: StationOnRoute): String =
        context.getString(R.string.volt_nav_next_km, s.routeKm.roundToInt().coerceAtLeast(1))

    private const val RANGE_STEP_KM = 10
}
