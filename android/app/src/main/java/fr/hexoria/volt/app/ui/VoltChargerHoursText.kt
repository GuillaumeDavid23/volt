package fr.hexoria.volt.app.ui

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.charge.ChargerHours
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.OpeningHours

/** Words for the declared hours of a charger: what the operator wrote, never « open ». */
object VoltChargerHoursText {
    /** At the time the car gets there: closed, or its hours when it has some; null when there is nothing to say. */
    fun atStop(ctx: Context, stop: ChargeStop): String? {
        val hours = stop.stationOnRoute.station.hours
        val ranges = stop.arrivalAt?.let { ChargerHours.dayRanges(hours, it) } ?: return null
        val text = OpeningHours.text(ranges)
        return when {
            stop.closedThen && text == null -> ctx.getString(R.string.volt_charger_closed_that_day)
            stop.closedThen -> ctx.getString(R.string.volt_charger_closed_then, text)
            text == null -> null
            else -> ctx.getString(R.string.volt_charger_hours, text)
        }
    }

    /** For the card of a charger, today. */
    fun today(ctx: Context, hours: String?, now: LocalTime): String {
        val ranges = ChargerHours.dayRanges(hours, now)
        return when {
            ranges == null -> ctx.getString(R.string.volt_charger_hours_unknown)
            ChargerHours.isAlways(hours) -> ctx.getString(R.string.volt_charger_hours_always)
            ranges.isEmpty() -> ctx.getString(R.string.volt_charger_hours_closed_today)
            else -> ctx.getString(R.string.volt_charger_hours, OpeningHours.text(ranges) ?: ALL_DAY)
        }
    }

    private const val ALL_DAY = "00:00-24:00"
}
