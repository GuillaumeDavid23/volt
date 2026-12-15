package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import kotlin.math.floor
import kotlin.math.roundToInt

/** A phrase ready for the speech queue. */
data class Announcement(val kind: AnnouncementKind, val text: String)

/**
 * Builds the EV-specific phrases. Rules (see docs/volt/VOICE.md):
 * - no phrase from stale battery data; simulated data is always introduced as a simulation;
 * - estimates are said as estimates and rounded down to 5 %;
 * - charger availability is only mentioned when a real-time report exists, never as certain.
 */
class EvAnnouncements(private val nowMs: () -> Long) {
    fun arrivalBattery(battery: BatteryState?, estimatedArrivalSoc: Double?, concise: Boolean): Announcement? {
        if (battery == null || estimatedArrivalSoc == null || battery.isStale(nowMs())) return null
        val pct = floorTo5(estimatedArrivalSoc)
        val label = if (concise) "Batterie à l'arrivée" else "Batterie estimée à l'arrivée"
        val body = "$label : environ $pct pour cent."
        return Announcement(AnnouncementKind.EV_ARRIVAL_BATTERY, prefix(battery) + body)
    }

    fun lowBattery(battery: BatteryState?, reservePercent: Double): Announcement? {
        if (battery == null || battery.isStale(nowMs()) || battery.origin == DataOrigin.ESTIMATED) return null
        if (battery.socPercent >= reservePercent) return null
        val pct = battery.socPercent.toInt()
        return Announcement(AnnouncementKind.EV_LOW_BATTERY, prefix(battery) + "Batterie faible : $pct pour cent.")
    }

    fun chargeStop(
        distanceKm: Double,
        stationName: String?,
        availability: Availability,
        availabilityAgeMs: Long?,
        concise: Boolean,
    ): Announcement {
        val km = if (distanceKm < 1.0) null else distanceKm.roundToInt()
        val where = if (km == null) "Arrêt recharge à proximité" else "Arrêt recharge dans $km kilomètres"
        val name = stationName?.takeIf { it.isNotBlank() && !concise }?.let { ", $it" }.orEmpty()
        val fresh = availabilityAgeMs != null && availabilityAgeMs <= AVAILABILITY_MAX_AGE_MS
        val status = when {
            concise || !fresh -> ""
            availability == Availability.AVAILABLE -> " Bornes signalées libres récemment."
            availability == Availability.OCCUPIED -> " Bornes signalées occupées récemment."
            availability == Availability.OUT_OF_SERVICE -> " Station signalée hors service."
            else -> ""
        }
        return Announcement(AnnouncementKind.EV_CHARGE_STOP, "$where$name.$status")
    }

    private fun prefix(b: BatteryState) = if (b.origin == DataOrigin.SIMULATED) "Simulation. " else ""

    private fun floorTo5(v: Double): Int = (floor(v.coerceIn(0.0, 100.0) / 5.0) * 5).toInt()

    companion object {
        const val AVAILABILITY_MAX_AGE_MS = 10 * 60 * 1000L
    }
}
