package fr.hexoria.volt.app

import android.app.Application
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Offline, the update of the chargers showed the raw text of the exception (emulator, 26/12). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class IrvePackStoreTest {
    @Test
    fun aMissingNetworkIsToldFromARefusal() {
        val offline = IrvePackStore.Failure.NO_CONNECTION
        assertEquals(offline, IrvePackStore.failure(UnknownHostException("host")))
        assertEquals(offline, IrvePackStore.failure(IOException("read", SocketTimeoutException())))
        assertEquals(IrvePackStore.Failure.OTHER, IrvePackStore.failure(IOException("HTTP 500")))
        assertEquals(IrvePackStore.Failure.OTHER, IrvePackStore.failure(OutOfMemoryError()))
    }
}
