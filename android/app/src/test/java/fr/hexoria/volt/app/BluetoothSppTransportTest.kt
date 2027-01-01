package fr.hexoria.volt.app

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import fr.hexoria.volt.ev.obd.ObdConnectException
import fr.hexoria.volt.ev.obd.ObdFailureCause
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.doThrow
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Classic Bluetooth link of the Vgate adapter, without the adapter. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["android.bluetooth"],
)
class BluetoothSppTransportTest {
    private val adapter = mock(BluetoothAdapter::class.java)
    private val device = mock(BluetoothDevice::class.java)
    private val secure = mock(BluetoothSocket::class.java)
    private val insecure = mock(BluetoothSocket::class.java)
    private lateinit var adapters: MockedStatic<BluetoothAdapter>
    private val transport = BluetoothSppTransport("00:11:22:33:44:55", "Vgate")

    @Before
    fun setUp() {
        adapters = mockStatic(BluetoothAdapter::class.java)
        adapters.`when`<BluetoothAdapter> { BluetoothAdapter.getDefaultAdapter() }.thenReturn(adapter)
        `when`(adapter.isEnabled).thenReturn(true)
        `when`(adapter.getRemoteDevice("00:11:22:33:44:55")).thenReturn(device)
        `when`(device.bondState).thenReturn(BluetoothDevice.BOND_BONDED)
        `when`(device.createRfcommSocketToServiceRecord(any())).thenReturn(secure)
        `when`(device.createInsecureRfcommSocketToServiceRecord(any())).thenReturn(insecure)
        for (s in listOf(secure, insecure)) {
            `when`(s.inputStream).thenReturn(ByteArrayInputStream(ByteArray(0)))
            `when`(s.outputStream).thenReturn(ByteArrayOutputStream())
        }
    }

    @After
    fun tearDown() = adapters.close()

    private fun cause() = (runCatching { transport.open() }.exceptionOrNull() as? ObdConnectException)?.failure

    /** Connecting to an adapter that is not paired would show Android's pairing prompt while driving. */
    @Test
    fun anUnpairedAdapterIsNeverConnectedTo() {
        `when`(device.bondState).thenReturn(BluetoothDevice.BOND_NONE)
        assertEquals(ObdFailureCause.NOT_PAIRED, cause())
        verify(device, never()).createRfcommSocketToServiceRecord(any())
        verify(device, never()).createInsecureRfcommSocketToServiceRecord(any())
    }

    @Test
    fun bluetoothOffIsToldAsSuch() {
        `when`(adapter.isEnabled).thenReturn(false)
        assertEquals(ObdFailureCause.BLUETOOTH_OFF, cause())
    }

    @Test
    fun aRefusedConnectionIsTriedTheOtherWayAndTheOneThatWorksIsKept() {
        doThrow(IOException("read failed")).`when`(secure).connect()
        assertTrue(runCatching { transport.open() }.isFailure)
        verify(secure).close()
        transport.open()
        transport.open()
        verify(device).createRfcommSocketToServiceRecord(any())
        verify(insecure).close() // the first link, before the second was opened: the adapter accepts one at a time
    }

    @Test
    fun closingEndsAPendingConnectionWithoutBlamingTheAdapter() {
        val connecting = CountDownLatch(1)
        val closed = CountDownLatch(1)
        doAnswer {
            connecting.countDown()
            assertTrue(closed.await(WAIT_S, TimeUnit.SECONDS))
            throw IOException("socket closed")
        }.`when`(secure).connect()
        doAnswer { closed.countDown() }.`when`(secure).close()
        // The static mock only holds for this thread: the other one closes.
        thread {
            connecting.await(WAIT_S, TimeUnit.SECONDS)
            transport.close()
        }
        val failure = runCatching { transport.open() }.exceptionOrNull()
        assertTrue("$failure", failure is IOException)
        runCatching { transport.open() }
        verify(device, never()).createInsecureRfcommSocketToServiceRecord(any())
    }

    private companion object {
        const val WAIT_S = 5L
    }
}
