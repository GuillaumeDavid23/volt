package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * A phrase ready for the speech queue, from any VoltNav feature other than turn-by-turn guidance (EV alerts
 * today, VoltNav Natural prompts later). Everything spoken goes through the same [SpeechQueue], so an urgent
 * instruction is never cut by a secondary one and a secondary one never starts over the guidance.
 * [id] names the subject (e.g. one charging stop of one route) so the same message is never queued twice.
 */
data class Announcement(
    val kind: AnnouncementKind,
    val text: String,
    val id: String = kind.name,
    val validForMs: Long = DEFAULT_VALIDITY_MS,
) {
    companion object {
        const val DEFAULT_VALIDITY_MS = 30_000L
    }
}

/**
 * Builds the EV-specific phrases. Rules (see docs/volt/VOICE.md):
 * - invalid input (NaN, infinite, negative, out of range, reading from the future) gives no phrase;
 * - no phrase from stale battery data; simulated data is always introduced as a simulation;
 * - an estimate is always worded as an estimate, whatever the persona, and rounded down to 5 %;
 * - charger availability is only mentioned from a fresh real-time report, never as certain.
 */
class EvAnnouncements(private val nowMs: () -> Long) {
    fun arrivalBattery(battery: BatteryState?, estimatedArrivalSoc: Double?, persona: Persona): Announcement? {
        if (!usable(battery) || !speakable(battery!!, forArrival = true)) return null
        if (estimatedArrivalSoc == null || !estimatedArrivalSoc.isFinite()) return null
        if (estimatedArrivalSoc !in 0.0..100.0) return null
        val pct = floorTo5(estimatedArrivalSoc)
        val body = when (persona) {
            Persona.ATLAS -> "À l'arrivée, la batterie est estimée à environ $pct pour cent."
            Persona.PULSE -> "Batterie estimée à l'arrivée : $pct pour cent environ."
            Persona.NOVA, Persona.NEUTRAL -> "Batterie estimée à l'arrivée : environ $pct pour cent."
        }
        return Announcement(AnnouncementKind.EV_ARRIVAL_BATTERY, prefix(battery) + body)
    }

    fun lowBattery(battery: BatteryState?, reservePercent: Double, persona: Persona): Announcement? {
        if (!usable(battery) || !speakable(battery!!, forArrival = false)) return null
        if (!reservePercent.isFinite() || reservePercent !in 0.0..100.0) return null
        if (battery.socPercent >= reservePercent) return null
        val pct = battery.socPercent.toInt()
        val body = when (persona) {
            Persona.ATLAS -> "Attention, la batterie est à $pct pour cent."
            Persona.PULSE -> "Batterie à $pct pour cent."
            Persona.NOVA, Persona.NEUTRAL -> "Batterie faible : $pct pour cent."
        }
        return Announcement(AnnouncementKind.EV_LOW_BATTERY, prefix(battery) + body)
    }

    fun chargeStop(
        distanceKm: Double,
        stationName: String?,
        availability: Availability,
        availabilityAgeMs: Long?,
        persona: Persona,
    ): Announcement? {
        if (!distanceKm.isFinite() || distanceKm < 0.0) return null
        val km = if (distanceKm < 1.0) null else distanceKm.roundToInt()
        val name = stationName?.trim()?.takeIf { it.isNotEmpty() && persona != Persona.PULSE }
        val text = stopPhrase(km, name, persona) + availabilityNote(availability, availabilityAgeMs, persona)
        return Announcement(AnnouncementKind.EV_CHARGE_STOP, text)
    }

    private fun stopPhrase(km: Int?, name: String?, persona: Persona): String {
        val distance = km?.let { "dans $it kilomètres" } ?: "à proximité"
        return when {
            persona == Persona.ATLAS && name != null -> "Prochain arrêt recharge : $name, $distance."
            persona == Persona.PULSE -> "Recharge $distance."
            name != null -> "Arrêt recharge $distance, $name."
            else -> "Arrêt recharge $distance."
        }
    }

    private fun availabilityNote(availability: Availability, ageMs: Long?, persona: Persona): String {
        val fresh = ageMs != null && ageMs in 0..AVAILABILITY_MAX_AGE_MS
        if (!fresh || persona == Persona.PULSE) return ""
        return when (availability) {
            Availability.AVAILABLE -> " Bornes signalées libres récemment."
            Availability.OCCUPIED -> " Bornes signalées occupées récemment."
            Availability.OUT_OF_SERVICE -> " Station signalée hors service."
            Availability.UNKNOWN -> ""
        }
    }

    /** Fresh, and not stamped in the future (clock jump or bad adapter time). */
    private fun usable(b: BatteryState?): Boolean {
        if (b == null || !b.socPercent.isFinite()) return false
        val age = b.ageMs(nowMs())
        return age >= 0 && !b.isStale(nowMs())
    }

    /**
     * Origins a phrase may be built on. Exhaustive on purpose: a new origin (e.g. a level typed by the driver)
     * does not compile until someone decides how it is worded, so it is never spoken as a measure.
     */
    private fun speakable(b: BatteryState, forArrival: Boolean): Boolean = when (b.origin) {
        DataOrigin.MEASURED, DataOrigin.SIMULATED -> true

        // An estimate can feed the arrival estimate (said "estimée"), never a low battery warning.
        DataOrigin.ESTIMATED -> forArrival

        // A level typed by the driver (PR #9) is up to 30 min old and already known to them: never spoken.
        DataOrigin.MANUAL -> false
    }

    private fun prefix(b: BatteryState) = if (b.origin == DataOrigin.SIMULATED) "Simulation. " else ""

    private fun floorTo5(v: Double): Int = (floor(v / 5.0) * 5).toInt()

    companion object {
        const val AVAILABILITY_MAX_AGE_MS = 10 * 60 * 1000L
    }
}
