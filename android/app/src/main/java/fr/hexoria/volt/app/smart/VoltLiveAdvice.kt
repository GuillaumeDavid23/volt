package fr.hexoria.volt.app.smart

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.ev.smart.LiveAdvice
import fr.hexoria.volt.ev.smart.LiveProposal
import fr.hexoria.volt.ev.smart.LiveTopic

/**
 * One quiet voice for what is optional during a trip: a proposal of the 6.2 is asked only when [LiveAdvice] agrees,
 * and a refusal is remembered for the trip, even when the app is killed and taken up again. What is needed to arrive (a
 * charge to add, a charger out of service) never waits here.
 */
object VoltLiveAdvice {
    private const val SAVED = "volt_smart_live_advice"
    private const val TRIP = "volt_smart_live_trip"

    /** The trip being driven, replaced by JVM tests. */
    internal var tripId: () -> String? = VoltTripResume::liveTripId

    private var trip: String? = null
    private var advice = LiveAdvice()

    /** The proposal on the driver's screen: it stays there while it holds. */
    private var open: LiveProposal? = null

    /** What each engine proposes now: one that has nothing to say must not start the others over. */
    private val found = HashMap<LiveTopic, LiveProposal>()

    /** Whether [p] may be asked now, or stay asked. Always yes with the planner off. */
    fun mayAsk(context: Context, p: LiveProposal, nowMs: Long): Boolean {
        if (!VoltSmart.isOn(context)) return true
        load(context)
        if (open?.isSame(p) == true) return true
        found[p.topic] = p
        if (advice.next(found.values.toList(), nowMs) != p) return false
        open = p
        change(context) { asked(nowMs) }
        return true
    }

    /** The guidance ended: what was refused is read again if the same trip is taken up. */
    fun reset() {
        trip = null
        open = null
        found.clear()
    }

    /** Nothing to propose any more about [topic]. */
    fun none(nowMs: Long, topic: LiveTopic) {
        if (open?.topic == topic) open = null
        found.remove(topic)
        advice.next(found.values.toList(), nowMs)
    }

    fun refused(context: Context, p: LiveProposal, nowMs: Long) {
        open = null
        change(context) { refused(p, nowMs) }
    }

    private fun LiveProposal.isSame(other: LiveProposal) = topic == other.topic && target == other.target

    private fun change(context: Context, what: LiveAdvice.() -> Unit) {
        if (!VoltSmart.isOn(context)) return
        load(context)
        advice.what()
        prefs(context).edit {
            putString(TRIP, trip)
            putString(SAVED, advice.save())
        }
    }

    /** The memory of another trip says nothing of this one, not even to the same place. */
    private fun load(context: Context) {
        val now = tripId().orEmpty()
        if (now == trip) return
        trip = now
        open = null
        val saved = prefs(context).takeIf { now.isNotEmpty() && it.getString(TRIP, null) == now }
        advice = LiveAdvice(saved?.getString(SAVED, null))
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
