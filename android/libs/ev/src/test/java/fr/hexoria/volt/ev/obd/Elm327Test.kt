package fr.hexoria.volt.ev.obd

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Elm327Test {
    @Test
    fun allowsOnlyReadServicesAndAdapterCommands() {
        listOf("22D410", "22D4101", "0100", "0902", "ATSH6B4", "ATCRA694", "ATSP6", "ATFCSD300000").forEach {
            assertTrue(it, Elm327.isAllowed(it))
        }
        // Session control, reset, clear DTC, write, actuate, routine, tester present, security access, raw junk.
        listOf("1003", "1101", "14FFFFFF", "2ED41000", "2F123403", "3101FF00", "3E00", "2701")
            .plus(listOf("ATMA", "ATBD", "XYZ", "22"))
            .forEach { assertFalse(it, Elm327.isAllowed(it)) }
    }

    @Test
    fun parsesSingleFrameSocFromGoingElectricSample() {
        // 0x6E3D / 512 = 55.1 %, reading reported with 56 % shown in the Opel app.
        val payload = Elm327.parsePayload("694 05 62 D4 10 6E 3D\r\r>", "694")!!
        assertEquals(55.12, EcmpPids.SOC.decodePayload(payload)!!, 0.01)
    }

    @Test
    fun parsesMultiFrame() {
        val raw = "694 10 10 62 D8 60 64 00 11\r694 21 22 33 44 55 66 77 88\r694 22 99 AA BB 00 00 00 00\r>"
        val payload = Elm327.parsePayload(raw, "694")!!
        assertEquals(16, payload.size)
        assertEquals(0x62, payload[0].toInt() and 0xFF)
    }

    @Test
    fun rejectsNegativeNoDataAndOtherEcu() {
        assertNull(Elm327.parsePayload("694 03 7F 22 31\r>", "694"))
        assertNull(Elm327.parsePayload("NO DATA\r>", "694"))
        assertNull(Elm327.parsePayload("682 05 62 D4 10 6E 3D\r>", "694"))
    }

    @Test
    fun decodeChecksDid() {
        val payload = Elm327.parsePayload("694 05 62 D8 15 0D 80\r>", "694")!!
        assertNull(EcmpPids.SOC.decodePayload(payload))
        assertEquals(216.0, EcmpPids.PACK_VOLTAGE.decodePayload(payload)!!, 1e-9)
    }

    @Test
    fun providerReadsSocAndHandlesSleepAndLinkLoss() {
        val sent = mutableListOf<String>()
        var mode = "awake"
        val transport = object : ObdTransport {
            override fun open() = Unit

            override fun close() = Unit

            override fun exchange(command: String, timeoutMs: Long): String {
                sent += command
                if (mode == "lost") throw IOException("link lost")
                return when {
                    command.startsWith("AT") -> "OK\r>"
                    mode == "asleep" -> "NO DATA\r>"
                    command == "22D4101" -> "694 05 62 D4 10 6E 3D\r>"
                    command == "22D8151" -> "694 05 62 D8 15 0D 80\r>"
                    else -> "NO DATA\r>"
                }
            }
        }
        val provider = ObdVehicleDataProvider(transport, clock = { 1000L })
        provider.pollOnce()
        assertEquals(fr.hexoria.volt.ev.ConnectionState.CONNECTED, provider.connectionState)
        assertEquals(55.12, provider.lastBattery!!.socPercent, 0.01)
        assertEquals(fr.hexoria.volt.ev.DataOrigin.MEASURED, provider.lastBattery!!.origin)
        assertTrue(sent.all { Elm327.isAllowed(it) })

        mode = "asleep"
        provider.pollOnce()
        assertEquals(fr.hexoria.volt.ev.ConnectionState.VEHICLE_ASLEEP, provider.connectionState)
        assertEquals(55.12, provider.lastBattery!!.socPercent, 0.01) // last reading kept

        mode = "lost"
        try {
            provider.pollOnce()
            error("expected IOException")
        } catch (expected: IOException) {
        }
    }
}
