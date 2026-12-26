package fr.hexoria.volt.app.testers

import android.os.Looper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.robolectric.Shadows.shadowOf

/** More than the 15 s after which a request without an answer gives up. */
private const val LIMIT_S = 20L

/**
 * Waits for all that [VoltTesters] has to do in the background, and for what it posts to the main thread. That thread
 * lives as long as the process: a request still running when its test ends would hold up the next one, then ask the
 * server of a later one. To be called before the server of a test stops. False when it takes too long.
 */
internal fun finishTesterWork(): Boolean = (1..2).all {
    // Twice: what the main thread does may start some more.
    val done = CountDownLatch(1)
    shadowOf(Looper.getMainLooper()).idle()
    VoltTesters.background({ done.countDown() }) {}
    done.await(LIMIT_S, TimeUnit.SECONDS).also { shadowOf(Looper.getMainLooper()).idle() }
}
