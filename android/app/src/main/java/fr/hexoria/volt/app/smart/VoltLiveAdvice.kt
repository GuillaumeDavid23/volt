package fr.hexoria.volt.app.smart

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.smart.LiveAdvice
import fr.hexoria.volt.ev.smart.LiveProposal

/**
 * One quiet voice for what is optional during a trip: a proposal of the 6.2 is asked only when [LiveAdvice] agrees,
 * and a refusal is remembered for the trip, even when the app is killed and taken up again. What is needed to arrive (a
 * charge to add, a charger out of service) never waits here.
 */
object VoltLiveAdvice {
    private const val SAVED = "volt_smart_live_advice"
    private const val TRIP = "volt_smart_live_trip"

    private var trip: String? = null
    private var advice = LiveAdvice()

    /** The proposal on the driver's screen: it stays there while it holds. */
    private var open: LiveProposal? = null

    /** Whether [p] may be asked now, or stay asked. Always yes with the planner off. */
    fun mayAsk(context: Context, p: LiveProposal, nowMs: Long): Boolean {
        if (!VoltSmart.isOn(context)) return true
        load(context)
        if (open?.isSame(p) == true) return true
        if (advice.next(listOf(p), nowMs) != p) return false
        open = p
        change(context) { asked(nowMs) }
        return true
    }

    /** Nothing to propose any more. */
    fun none(nowMs: Long) {
        open = null
        advice.next(emptyList(), nowMs)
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

    /** The memory of another destination says nothing of this one. */
    private fun load(context: Context) {
        val now = VoltTripPrep.finishKey().orEmpty()
        if (now == trip) return
        trip = now
        open = null
        val saved = prefs(context).takeIf { it.getString(TRIP, null) == now }?.getString(SAVED, null)
        advice = LiveAdvice(saved)
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
