package fr.hexoria.volt.ev.packs

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Failures that only say the server could not be reached: shown as « no connection », never as raw text. */
object Offline {
    fun means(error: Throwable?): Boolean {
        var e = error
        var depth = 0
        while (e != null && depth < MAX_CAUSES) {
            if (KINDS.any { it.isInstance(e) }) return true
            e = e.cause
            depth++
        }
        return false
    }

    private const val MAX_CAUSES = 8
    private val KINDS = listOf(
        UnknownHostException::class.java,
        ConnectException::class.java,
        NoRouteToHostException::class.java,
        SocketTimeoutException::class.java,
    )
}
