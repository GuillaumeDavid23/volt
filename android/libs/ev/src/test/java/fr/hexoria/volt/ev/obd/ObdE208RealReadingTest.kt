package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Answers copied byte for byte from the first real export: Peugeot e-208 2020, Vgate iCar Pro (ELM327 v2.3, SPP),
 * 17/12/2026, car on, parked (dashboard 37.6 %, confirmed by the driver). Guards the decoding against regressions.
 */
class ObdE208RealReadingTest {
    private val p = ObdProfiles.PEUGEOT_E208_2020

    private fun decode(signal: Signal, raw: String): Double? {
        val request = p.requests.first { r -> r.signals.any { it.signal == signal } }
        val def = request.signals.first { it.signal == signal }
        val data = Elm327.parsePayload(raw, request.rxHeader)?.let { request.dataBytes(it) } ?: return null
        return def.decode(data)?.takeIf { it in def.plausible }
    }

    @Test
    fun everyAnswerOfTheExportDecodesToPlausibleValues() {
        assertEquals(37.57, decode(Signal.SOC_DISPLAY, "6940562D4104B24\r\r")!!, 0.01)
        assertEquals(390.88, decode(Signal.PACK_VOLTAGE, "6940562D815186E\r\r")!!, 0.01)
        assertEquals(0.84, decode(Signal.PACK_CURRENT, "6940762D81600012C36\r\r")!!, 0.01)
        assertEquals(13.52, decode(Signal.AVAILABLE_ENERGY, "6940562D8650361\r\r")!!, 0.01)
        assertEquals(90.56, decode(Signal.SOH, "6940662D8600105A9\r\r")!!, 0.01)
    }

    @Test
    fun batteryTemperatureIsOneByteMinus40() {
        // Rejected as implausible by the Alpha 3 decoder (two bytes expected): 0x30 is 8 °C, a December morning.
        assertEquals(8.0, decode(Signal.BATTERY_TEMP_AVG, "6940462D87730\r\r")!!, 1e-9)
    }

    @Test
    fun initNoLongerSendsTheFlowControlModeTheVgateRejects() {
        assertFalse(p.init.any { it.startsWith("ATFC") })
        assertTrue(p.requests.none { it.multiFrame })
        assertTrue(p.init.all { Elm327.isAllowed(it) })
    }

    @Test
    fun theDecoderChangeAsksForANewDriverApproval() {
        // Fingerprint of the Alpha 3 decoder approved in the export: an approval never carries over a decoding change.
        assertNotEquals("cde3c6f67b09", p.fingerprint)
    }

    @Test
    fun theVgateIsListedAndTheEarbudsAreNot() {
        assertTrue(BleSerialProfiles.looksLikeObdAdapter("Android-Vlink"))
        assertFalse(BleSerialProfiles.looksLikeObdAdapter("Buds3 Pro de Guillaume"))
        val ranked = ObdSetup.rank(
            listOf(
                AdapterCandidate("AA:BB:CC:DD:26:E5", "Buds3 Pro", DeviceKind.LE, bonded = true, rssi = -40),
                AdapterCandidate("AA:BB:CC:DD:53:7F", "Android-Vlink", DeviceKind.CLASSIC, bonded = true, rssi = -70),
            ),
            showAll = false,
        )
        assertEquals(listOf("Android-Vlink"), ranked.map { it.name })
        assertEquals(ObdSetup.Transport.SPP, ranked.single().transport)
    }
}
