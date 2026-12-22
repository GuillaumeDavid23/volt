package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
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
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** The words of a [DriverQuestion], the same on the phone banner and in the car. */
object VoltQuestionText {
    @JvmStatic
    fun title(context: Context, question: DriverQuestion): String = when (question) {
        is DriverQuestion.AddCharge -> title(context, question.proposal)

        is DriverQuestion.ConfirmLevel -> context.getString(R.string.volt_a6_ask_level, question.percent)

        is DriverQuestion.LevelAfterCharge -> context.getString(R.string.volt_a6_ask_after_charge)

        is DriverQuestion.ChargeThere ->
            question.place?.let { context.getString(R.string.volt_a6_ask_charge_there, it) }
                ?: context.getString(R.string.volt_a6_ask_charge_there_unnamed)
    }

    /** What helps to answer, or null. */
    @JvmStatic
    fun detail(context: Context, question: DriverQuestion): String? =
        (question as? DriverQuestion.AddCharge)?.let { detail(context, it.proposal) }

    @JvmStatic
    fun button(context: Context, question: DriverQuestion, choice: DriverChoice): String = context.getString(
        when (choice) {
            DriverChoice.ADD_STOP -> R.string.volt_a6_add_stop

            DriverChoice.GO_ON -> R.string.volt_a6_go_on

            DriverChoice.YES -> R.string.volt_a6_yes

            DriverChoice.NO ->
                if (question is DriverQuestion.LevelAfterCharge) R.string.volt_a6_not_charged else R.string.volt_a6_no

            DriverChoice.DO_NOT_KNOW -> R.string.volt_a6_do_not_know

            DriverChoice.ENTER_LEVEL ->
                if (question is DriverQuestion.ConfirmLevel) {
                    R.string.volt_a6_change_level
                } else {
                    R.string.volt_a6_enter_level
                }
        },
    )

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

    private fun title(context: Context, p: ChargeProposal): String {
        val tag = if (VoltVehicle.telemetryStatus() == TelemetryStatus.LIVE_SIMULATED) {
            context.getString(R.string.volt_sim_prefix)
        } else {
            ""
        }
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
        val doubts = listOfNotNull(
            context.getString(R.string.volt_trip_access_to_confirm).takeIf { on.accessToConfirm },
            VoltTripPanel.availability(context, on.station.id, on.routeKm.roundToInt()),
        )
        lines += doubts.joinToString(" · ")
        // A fallback matters when the choice is not comfortable: a real risk, or a charger that is not certain.
        val backup = p.backup?.takeIf { p.need == ChargeNeed.BREAKDOWN || on.accessToConfirm }
        if (backup !=
            null
        ) {
            lines += context.getString(R.string.volt_a6_ask_backup, name(context, backup), km(context, backup))
        }
        return lines.joinToString("\n")
    }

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

    private fun km(context: Context, s: StationOnRoute): String =
        context.getString(R.string.volt_nav_next_km, s.routeKm.roundToInt().coerceAtLeast(1))
}
