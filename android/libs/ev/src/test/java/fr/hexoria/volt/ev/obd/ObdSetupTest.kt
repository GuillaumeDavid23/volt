package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.obd.ObdSetup.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdSetupTest {
    private val vgate = AdapterCandidate("AA:BB:CC:DD:EE:01", "IOS-Vlink", DeviceKind.LE, bonded = false, rssi = -60)
    private val obdlink = AdapterCandidate("AA:BB:CC:DD:EE:02", "OBDLink MX+", DeviceKind.CLASSIC, bonded = true)
    private val headset = AdapterCandidate("AA:BB:CC:DD:EE:03", "Car kit", DeviceKind.CLASSIC, bonded = true)
    private val beacon = AdapterCandidate("AA:BB:CC:DD:EE:04", null, DeviceKind.LE, bonded = false, rssi = -40)

    @Test
    fun likelyAdaptersFirstAndNoiseHidden() {
        val ranked = ObdSetup.rank(listOf(beacon, headset, obdlink, vgate))
        assertEquals(listOf(obdlink, vgate), ranked)
        val all = ObdSetup.rank(listOf(beacon, headset, obdlink, vgate), showAll = true)
        assertEquals(listOf(obdlink, vgate, headset), all)
    }

    @Test
    fun theTransportIsChosenFromTheDeviceNeverByTheDriver() {
        assertEquals(ObdSetup.Transport.BLE, vgate.transport)
        assertEquals(ObdSetup.Transport.SPP, obdlink.transport)
        assertFalse(obdlink.needsPairing)
        val unpairedClassic = obdlink.copy(bonded = false)
        assertTrue(unpairedClassic.needsPairing)
        assertEquals(ObdSetup.Transport.SPP, vgate.copy(kind = DeviceKind.DUAL, bonded = true).transport)
        assertEquals(ObdSetup.Transport.BLE, vgate.copy(kind = DeviceKind.DUAL).transport)
        assertFalse(vgate.needsPairing)
    }

    @Test
    fun scanAndPairedListsMergeIntoOneDevice() {
        val seen = vgate.copy(address = obdlink.address.lowercase(), name = null, kind = DeviceKind.UNKNOWN, rssi = -50)
        val ranked = ObdSetup.rank(listOf(obdlink, seen))
        assertEquals(1, ranked.size)
        assertEquals("OBDLink MX+", ranked[0].name)
        assertTrue(ranked[0].bonded)
        assertEquals(-50, ranked[0].rssi)
    }

    @Test
    fun preselectionAndLabelsWithoutAddresses() {
        val ranked = ObdSetup.rank(listOf(vgate))
        assertEquals(vgate, ObdSetup.preselect(ranked, null))
        assertNull(ObdSetup.preselect(ObdSetup.rank(listOf(vgate, obdlink)), null))
        assertEquals(obdlink, ObdSetup.preselect(ObdSetup.rank(listOf(vgate, obdlink)), obdlink.address.lowercase()))
        assertEquals("IOS-Vlink", ObdSetup.label(vgate, ranked))
        val twin = vgate.copy(address = "11:22:33:44:55:66")
        val label = ObdSetup.label(twin, listOf(vgate, twin))
        assertEquals("IOS-Vlink (5566)", label)
        assertFalse(label.contains(":"))
    }

    @Test
    fun verdictsTellTheDriverWhatToDo() {
        val linkUp = ObdStats(linkUpSinceMs = 1L)
        val elm = linkUp.copy(adapterVersion = "ELM327 v2.1")
        fun v(state: ConnectionState?, stats: ObdStats?, battery: Boolean = false, answer: Boolean = false, ms: Long) =
            ObdSetup.verdict(ObdSetup.Observation(state, stats, battery, answer, hasProfile = true, elapsedMs = ms))
        assertEquals(Verdict.SUCCESS, v(ConnectionState.CONNECTED, elm, battery = true, ms = 3_000))
        assertEquals(Verdict.CAR_ASLEEP, v(ConnectionState.VEHICLE_ASLEEP, elm, ms = 3_000))
        assertEquals(Verdict.WAITING, v(ConnectionState.CONNECTING, null, ms = 3_000))
        assertEquals(Verdict.UNREACHABLE, v(ConnectionState.DISCONNECTED, null, ms = 30_000))
        assertEquals(Verdict.ADAPTER_SILENT, v(ConnectionState.CONNECTING, linkUp, ms = 30_000))
        assertEquals(Verdict.CAR_ASLEEP, v(ConnectionState.CONNECTING, elm, ms = 30_000))
        assertEquals(Verdict.NO_BATTERY_DATA, v(ConnectionState.CONNECTED, elm, answer = true, ms = 30_000))
        assertEquals(
            Verdict.NO_PROFILE,
            ObdSetup.verdict(
                ObdSetup.Observation(ConnectionState.CONNECTED, elm, true, true, hasProfile = false, elapsedMs = 0),
            ),
        )
    }
}
