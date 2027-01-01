package fr.hexoria.volt.app

import android.bluetooth.BluetoothManager
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class BleObdTransportTest {
    /** The adapter never answers: closing must not leave the reading thread waiting for the whole timeout. */
    @Test
    fun closingWhileItConnectsEndsTheWaitAtOnce() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
        val transport = BleObdTransport(app, "00:11:22:33:44:55", "OBD")
        val worker = Executors.newSingleThreadExecutor()
        val opened = worker.submit<Throwable?> { runCatching { transport.open() }.exceptionOrNull() }
        Thread.sleep(PAUSE_MS)
        assertTrue("still connecting", !opened.isDone)

        transport.close()
        assertTrue(opened.get(FAST_S, TimeUnit.SECONDS) is IOException)
        worker.shutdown()
    }

    private companion object {
        const val PAUSE_MS = 500L
        const val FAST_S = 3L
    }
}
