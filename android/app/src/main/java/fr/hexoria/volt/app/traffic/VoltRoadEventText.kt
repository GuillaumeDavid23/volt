package fr.hexoria.volt.app.traffic

import android.content.Context
import android.text.format.DateUtils
import app.organicmaps.R
import app.organicmaps.car.screens.VoltCarRoadEvents
import fr.hexoria.volt.ev.traffic.RoadEvent
import fr.hexoria.volt.ev.traffic.RoadEventAhead
import fr.hexoria.volt.ev.traffic.RoadEventRules
import fr.hexoria.volt.ev.traffic.RoadEventShown
import java.text.NumberFormat
import java.util.Locale

/** Words for an event of the national traffic file, the same on the phone and in the car. */
class VoltRoadEventText(private val context: Context) : VoltCarRoadEvents.Words {
    override fun title(ahead: RoadEventAhead): String =
        listOf(label(context, ahead.event), RoadEventRules.roadName(ahead.event.road))
            .filter { it.isNotEmpty() }.joinToString(" · ")

    override fun state(ahead: RoadEventAhead): String {
        val km = NumberFormat.getIntegerInstance(Locale.getDefault())
            .format((ahead.aheadM / METRES_PER_KM).coerceAtLeast(1.0))
        val sure = when (ahead.shown) {
            RoadEventShown.CONFIRMED -> context.getString(R.string.volt_a6_event_confirmed)

            RoadEventShown.PLANNED -> context.getString(R.string.volt_a6_event_planned, time(ahead.event.startS))

            RoadEventShown.STALE -> context.getString(R.string.volt_a6_event_stale)

            RoadEventShown.UNCONFIRMED, RoadEventShown.HIDDEN ->
                context.getString(R.string.volt_a6_event_unconfirmed)
        }
        val distance = context.getString(R.string.volt_a6_event_distance, km)
        val direction = when (ahead.sameWay) {
            true -> null
            false -> context.getString(R.string.volt_a6_event_other_way)
            null -> context.getString(R.string.volt_a6_event_direction)
        }
        return listOfNotNull(distance, sure, direction).joinToString(" · ")
    }

    override fun attribution(ahead: RoadEventAhead): String =
        RoadEventRules.attribution(ahead.event, time(ahead.event.observedS))

    private fun time(seconds: Long?): String {
        if (seconds == null) return context.getString(R.string.volt_a6_event_no_time)
        val ms = seconds * DateUtils.SECOND_IN_MILLIS
        val day = if (DateUtils.isToday(ms)) 0 else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NUMERIC_DATE
        return DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_TIME or day)
    }

    companion object {
        private const val METRES_PER_KM = 1000.0

        /** What happens, in a few words. */
        fun label(context: Context, event: RoadEvent): String = context.getString(
            when {
                event.closed -> R.string.volt_traffic_closure

                else -> when (event.category) {
                    "lanes" -> R.string.volt_traffic_lanes
                    "works" -> R.string.volt_traffic_roadworks
                    "accident" -> R.string.volt_traffic_accident
                    "obstruction" -> R.string.volt_traffic_obstruction
                    "queue" -> R.string.volt_traffic_queue
                    "speed" -> R.string.volt_traffic_speed
                    "weather", "conditions" -> R.string.volt_traffic_weather
                    "winter" -> R.string.volt_traffic_winter
                    "diversion" -> R.string.volt_traffic_diversion
                    else -> R.string.volt_traffic_other
                }
            },
        )
    }
}
