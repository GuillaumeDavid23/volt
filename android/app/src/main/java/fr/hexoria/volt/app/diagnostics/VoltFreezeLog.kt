package fr.hexoria.volt.app.diagnostics

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Debug builds only: when the main thread answers nothing for more than [LATE_MS], what it is doing goes to logcat.
 * The emulator trips count the freezes (tools/volt-e2e/trip.sh); this names their cause.
 */
object VoltFreezeLog {
    private const val TAG = "VoltFreeze"
    private const val LATE_MS = 700L
    private const val EVERY_MS = 500L
    private const val DEPTH = 40

    fun start() {
        val main = Handler(Looper.getMainLooper())
        thread(name = "volt-freeze-log", isDaemon = true) {
            while (true) {
                val answered = CountDownLatch(1)
                main.post(answered::countDown)
                while (!answered.await(LATE_MS, TimeUnit.MILLISECONDS)) {
                    Log.w(TAG, describe(Looper.getMainLooper().thread))
                }
                Thread.sleep(EVERY_MS)
            }
        }
    }

    internal fun describe(of: Thread): String =
        "${of.name} busy: ${of.state}\n" + of.stackTrace.take(DEPTH).joinToString("\n") { "  $it" }
}
