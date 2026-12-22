package fr.hexoria.volt.ev.obd

import java.io.IOException

/** Cuts hung connection attempts; one daemon thread for the whole process. */
private val WATCHDOG = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
    Thread(r, "volt-obd-watchdog").apply { isDaemon = true }
}

/** Opens the transport, closing it from a timer if it hangs longer than [timeoutMs]. */
internal fun ObdTransport.openWithin(timeoutMs: Long) {
    val fired = java.util.concurrent.atomic.AtomicBoolean()
    val watchdog = WATCHDOG.schedule(
        {
            fired.set(true)
            runCatching { close() }
        },
        timeoutMs,
        java.util.concurrent.TimeUnit.MILLISECONDS,
    )
    val failure = try {
        open()
        null
    } catch (e: IOException) {
        e
    } finally {
        watchdog.cancel(false)
    }
    if (fired.get()) {
        runCatching { close() }
        throw ObdConnectException(ObdFailureCause.CONNECT_TIMEOUT, "no connection after $timeoutMs ms")
    }
    failure?.let { throw it }
}
