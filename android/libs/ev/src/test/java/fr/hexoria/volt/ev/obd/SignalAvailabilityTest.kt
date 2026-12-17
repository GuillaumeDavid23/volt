package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Test

class SignalAvailabilityTest {
    @Test
    fun aCarIsJudgedOnWhatItAnswersWhileAwake() {
        val a = SignalAvailability()
        a.answered(Signal.SOC_DISPLAY, ok = true)
        repeat(3) { a.silent(listOf(Signal.SOH), carAwake = true) }
        repeat(5) { a.silent(listOf(Signal.PACK_CURRENT), carAwake = false) }
        repeat(3) { a.answered(Signal.PACK_VOLTAGE, ok = false) }
        a.silent(listOf(Signal.BATTERY_TEMP_AVG), carAwake = true)
        assertEquals(SignalStatus.AVAILABLE, a.status(Signal.SOC_DISPLAY))
        assertEquals(SignalStatus.ABSENT, a.status(Signal.SOH))
        // Silence of a sleeping car says nothing about the signal.
        assertEquals(SignalStatus.UNKNOWN, a.status(Signal.PACK_CURRENT))
        assertEquals(SignalStatus.IMPLAUSIBLE, a.status(Signal.PACK_VOLTAGE))
        assertEquals(SignalStatus.UNKNOWN, a.status(Signal.BATTERY_TEMP_AVG))
        // One good value is enough, whatever came before.
        a.answered(Signal.SOH, ok = true)
        assertEquals(SignalStatus.AVAILABLE, a.status(Signal.SOH))
        assertEquals(ObdProfiles.PEUGEOT_E208_2020.requests.size, a.of(ObdProfiles.PEUGEOT_E208_2020).size)
    }
}
