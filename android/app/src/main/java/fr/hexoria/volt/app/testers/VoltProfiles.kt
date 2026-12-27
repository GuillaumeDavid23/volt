package fr.hexoria.volt.app.testers

import android.content.Context
import fr.hexoria.volt.ev.testers.TesterReply

/**
 * The profile of this phone's user (docs/volt/IDENTITY.md): a name of their choice, and a code to find it again on
 * another phone. It opens neither the telemetry nor the tester programme. Every call blocks: [VoltTesters.background].
 */
object VoltProfiles {
    /** The server's answer, and the recovery code when it gave one: to be shown once, never stored. */
    class Answer(val reply: TesterReply, val recoveryCode: String?) {
        constructor(reply: TesterReply) :
            this(reply, ((reply as? TesterReply.Ok)?.value as? Map<*, *>)?.get("recovery_code") as? String)

        val ok: Boolean get() = reply is TesterReply.Ok
    }

    fun named(context: Context): Boolean = VoltTesters.active(context) && TesterStore(context).user?.username != null

    /** Null when the server did not answer; else "" for a free name, or why it is not. */
    fun check(username: String): String? {
        val m = (VoltTesters.client.username(username) as? TesterReply.Ok)?.value as? Map<*, *> ?: return null
        return if (m["available"] == true) "" else m["reason"] as? String
    }

    /** A new profile, or the first name of a phone that came in with an invitation. */
    fun create(context: Context, username: String, email: String, age15: Boolean): Answer = Answer(
        if (VoltTesters.active(context)) {
            change(context, username, email)
        } else {
            VoltTesters.adopt(
                context,
                VoltTesters.client.register(username, email, age15, VoltTesters.installation(context)),
            )
        },
    )

    /** A new tester: an invitation and a user name, in one request. A code for changing phones needs no name. */
    fun enroll(context: Context, code: String, username: String, email: String, age15: Boolean): Answer {
        val entered = Answer(VoltTesters.enroll(context, code, username, email, age15))
        // A server of an earlier version let the tester in and passed over the name: it is not asked for twice.
        val passedOver = entered.ok && username.isNotEmpty() && VoltTesters.nameless(context)
        return if (passedOver) Answer(change(context, username, null)) else entered
    }

    /**
     * A phone that already has an access takes the name it lacks ([username], else empty), then accepts the invitation
     * ([code], null for who is a tester already). The recovery code comes with the name, even if the invitation fails.
     */
    fun enter(context: Context, username: String, code: String?): Answer {
        val named = if (username.isEmpty()) null else Answer(change(context, username, null))
        if (named != null && (!named.ok || code == null)) return named
        val joined = code?.let { VoltTesters.join(context, it) } ?: TesterReply.Unreachable
        return Answer(joined, named?.recoveryCode)
    }

    /** Null leaves a field as it is; an empty [email] erases it. */
    fun change(context: Context, username: String?, email: String?): TesterReply =
        VoltTesters.call(context, request = { login, key -> updateProfile(login, key, username, email) }) {
            VoltTesters.keep(context, it)
        }

    fun recover(context: Context, code: String): Answer =
        Answer(VoltTesters.adopt(context, VoltTesters.client.recover(code, VoltTesters.installation(context))))

    /** Replaces the last code, which is worth nothing any more. */
    fun newCode(context: Context): Answer =
        Answer(VoltTesters.call(context) { login, key -> newRecoveryCode(login, key) })
}
