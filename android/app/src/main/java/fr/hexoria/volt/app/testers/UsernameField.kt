package fr.hexoria.volt.app.testers

import android.view.View
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import app.organicmaps.R
import com.google.android.material.textfield.TextInputLayout
import fr.hexoria.volt.ev.testers.UsernameRules

/** A user name being typed, on the profile screen and on the invitation one: the same checks, said under the field. */
internal class UsernameField(
    private val box: TextInputLayout,
    private val input: TextView,
    private val help: Int,
    private val taken: Int = R.string.volt_profile_name_taken,
) {
    private val check = Runnable { check() }

    /** The name the user already has: nothing to ask about it. */
    var own: String? = null

    val typed: String get() = input.text.toString().trim()

    init {
        input.doAfterTextChanged {
            say(null)
            input.removeCallbacks(check)
            if (box.visibility == View.VISIBLE) input.postDelayed(check, TYPING_PAUSE_MS)
        }
    }

    /** Before saving: the answer of the server decides, a check still waiting has nothing to add. */
    fun settle() {
        input.removeCallbacks(check)
    }

    /** [why]: null when nothing is known, "" when the name is free, else the reason given by the server. */
    fun say(why: String?) {
        box.error = why?.ifEmpty { null }?.let { box.context.getString(text(it)) }
        box.helperText = box.context.getString(if (why == "") R.string.volt_profile_name_free else help)
    }

    private fun text(why: String) = when (why) {
        "taken" -> taken
        "reserved" -> R.string.volt_profile_name_reserved
        "username_required" -> R.string.volt_testers_name_help
        else -> R.string.volt_profile_name_bad
    }

    /** Asked after a pause in the typing. Without an answer nothing is said: saving decides. */
    private fun check() {
        val name = typed
        if (name.isEmpty() || name == own) return
        if (!UsernameRules.wellFormed(name)) return say("bad_username")
        VoltTesters.background({ VoltProfiles.check(name) }) { why ->
            if (input.isAttachedToWindow && typed == name) say(why)
        }
    }

    companion object {
        private const val TYPING_PAUSE_MS = 600L
        val ERRORS = setOf("taken", "reserved", "bad_username", "username_required")
    }
}
