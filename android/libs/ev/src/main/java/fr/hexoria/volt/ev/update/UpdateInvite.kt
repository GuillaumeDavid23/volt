package fr.hexoria.volt.ev.update

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * One-time enrolment of a tester's device to the private updates (docs/volt/UPDATES.md §11).
 *
 * Link, also shown as a QR code:
 * `https://volt.hexoria.fr/inscription-mises-a-jour#v1&u=<login>&p=<password>&c=<channel>`.
 * Everything sits in the fragment, which browsers never send to the server: the access never reaches a log. The app
 * keeps the access afterwards, so the tester types nothing, neither now nor at each update.
 */
data class UpdateInvite(val login: String, val password: String, val channel: UpdateChannel?) {
    /** Hides the password, for logs and debugging. */
    override fun toString(): String = "UpdateInvite(login=$login, channel=${channel?.id})"

    fun link(): String = buildString {
        append(BASE).append("#").append(VERSION)
        append("&u=").append(enc(login))
        append("&p=").append(enc(password))
        channel?.let { append("&c=").append(it.id) }
    }

    companion object {
        const val HOST = "volt.hexoria.fr"
        const val PATH = "/inscription-mises-a-jour"
        const val BASE = "https://$HOST$PATH"
        private const val VERSION = "v1"
        private const val MIN_PASSWORD = 16
        private const val MAX_PASSWORD = 128
        private val LOGIN = Regex("[a-z0-9][a-z0-9._-]{0,31}")
        private val PRINTABLE = Regex("[\\x21-\\x7e]+")

        /**
         * Reads a link's parts; null for anything else than a well-formed v1 invitation of the VoltNav host. A wrong
         * link is refused as a whole: no partial access is ever stored.
         */
        fun parse(scheme: String?, host: String?, path: String?, fragment: String?): UpdateInvite? {
            val ours = scheme == "https" && host == HOST && path?.trimEnd('/') == PATH
            if (!ours || fragment == null) return null
            val parts = fragment.split('&')
            if (parts.firstOrNull() != VERSION) return null
            val fields = parts.drop(1).map { it.split('=', limit = 2) }
            if (fields.any { it.size != 2 }) return null
            val map = fields.associate { (k, v) -> k to dec(v) }
            if (map.size != fields.size || map.keys.any { it !in setOf("u", "p", "c") }) return null
            val login = map["u"]?.takeIf { LOGIN.matches(it) } ?: return null
            val password = map["p"]?.takeIf { it.length in MIN_PASSWORD..MAX_PASSWORD && PRINTABLE.matches(it) }
                ?: return null
            val channel = map["c"]?.let { UpdateChannel.of(it) ?: return null }
            return UpdateInvite(login, password, channel)
        }

        private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8.name()).replace("+", "%20")

        private fun dec(s: String): String? = try {
            URLDecoder.decode(s.replace("+", "%2B"), Charsets.UTF_8.name())
        } catch (@Suppress("SwallowedException") e: IllegalArgumentException) {
            null
        }
    }
}
