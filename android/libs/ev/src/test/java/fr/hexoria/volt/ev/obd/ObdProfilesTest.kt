package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObdProfilesTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16) }.toIntArray()

    @Test
    fun noProfileClaimsVehicleValidation() {
        // Only a test on a real car, written up in docs/volt/OBD2.md, may change this.
        ObdProfiles.ALL.flatMap { p -> p.requests.flatMap { it.signals } }
            .forEach { assertTrue(it.confidence != PidConfidence.VEHICLE_VALIDATED) }
    }

    @Test
    fun everySignalCitesASource() {
        ObdProfiles.ALL.flatMap { p -> p.requests.flatMap { it.signals } }
            .forEach { assertTrue(it.signal.name, it.sources.isNotEmpty()) }
    }

    @Test
    fun documentedIsNotValidated() {
        assertEquals(PidConfidence.CROSS_CHECKED, ObdProfiles.PEUGEOT_E208_2020.navigationSocConfidence)
        assertEquals(PidConfidence.CROSS_CHECKED, ObdProfiles.HYUNDAI_KONA_EV_GEN1.navigationSocConfidence)
        ObdProfiles.ALL.forEach {
            assertTrue(it.navigationSocConfidence!!.documentedOnly)
            assertFalse(it.navigationSocConfidence!!.validatedOnVehicle)
        }
        // Generations without their own source stay "assumed".
        assertEquals(PidConfidence.ASSUMED, ObdProfiles.PEUGEOT_E208_2023.navigationSocConfidence)
        assertEquals(PidConfidence.ASSUMED, ObdProfiles.HYUNDAI_KONA_EV_GEN2_48.navigationSocConfidence)
        assertEquals(
            PidConfidence.ASSUMED,
            ObdProfiles.PEUGEOT_E208_2023.signal(Signal.SOH)!!.confidence,
        )
    }

    @Test
    fun singleSourceEcmpValuesStaySingleSource() {
        val p = ObdProfiles.PEUGEOT_E208_2020
        assertEquals(PidConfidence.CROSS_CHECKED, p.signal(Signal.SOC_DISPLAY)!!.confidence)
        listOf(Signal.SOH, Signal.PACK_CURRENT, Signal.PACK_VOLTAGE, Signal.AVAILABLE_ENERGY, Signal.BATTERY_TEMP_AVG)
            .forEach { assertEquals(it.name, PidConfidence.SINGLE_SOURCE, p.signal(it)!!.confidence) }
    }

    @Test
    fun decodesEcmpFormulas() {
        val p = ObdProfiles.PEUGEOT_E208_2020
        assertEquals(50.0, p.signal(Signal.SOC_DISPLAY)!!.decode(hex("6400"))!!, 1e-9) // 25600/512
        assertEquals(360.0, p.signal(Signal.PACK_VOLTAGE)!!.decode(hex("1680"))!!, 1e-9) // 5760/16
        assertEquals(20.0, p.signal(Signal.BATTERY_TEMP_AVG)!!.decode(hex("0258"))!!, 1e-9) // 600/10-40
        assertEquals(97.0, p.signal(Signal.SOH)!!.decode(hex("00" + "0610"))!!, 1e-9) // 1552/16, skips byte A
        assertEquals(0.0, p.signal(Signal.PACK_CURRENT)!!.decode(hex("00012C00"))!!, 1e-9) // 76800/64-1200
        assertNull(p.signal(Signal.SOH)!!.decode(hex("0006"))) // too short
    }

    @Test
    fun decodesKonaByteOffsetsFromSources() {
        // Byte letters of the JejuSoul sheet: a = index 0 after "62 01 01". e = SoC BMS, K-L current, M-N voltage.
        val d0101 = IntArray(40)
        d0101[4] = 0x9B // 155 / 2 = 77.5 %
        d0101[10] = 0xFF
        d0101[11] = 0x38 // -200 / 10 = -20 A
        d0101[12] = 0x0E
        d0101[13] = 0x10 // 3600 / 10 = 360 V
        d0101[14] = 0x15 // 21 °C
        d0101[15] = 0xFE // -2 °C
        val p = ObdProfiles.HYUNDAI_KONA_EV_GEN1
        assertEquals(77.5, p.signal(Signal.SOC_BMS)!!.decode(d0101)!!, 1e-9)
        assertEquals(-20.0, p.signal(Signal.PACK_CURRENT)!!.decode(d0101)!!, 1e-9)
        assertEquals(360.0, p.signal(Signal.PACK_VOLTAGE)!!.decode(d0101)!!, 1e-9)
        assertEquals(21.0, p.signal(Signal.BATTERY_TEMP_MAX)!!.decode(d0101)!!, 1e-9)
        assertEquals(-2.0, p.signal(Signal.BATTERY_TEMP_MIN)!!.decode(d0101)!!, 1e-9)
        // 0105: z-aa = SoH, af = SoC display.
        val d0105 = IntArray(40)
        d0105[25] = 0x03
        d0105[26] = 0xC5 // 965 / 10
        d0105[31] = 0x96 // 150 / 2
        assertEquals(96.5, p.signal(Signal.SOH)!!.decode(d0105)!!, 1e-9)
        assertEquals(75.0, p.signal(Signal.SOC_DISPLAY)!!.decode(d0105)!!, 1e-9)
    }

    @Test
    fun profilesHaveEnergyModelsWhereDocumented() {
        assertNotNull(ObdProfiles.HYUNDAI_KONA_EV_GEN2_48.energyProfile)
        assertEquals(48.4, ObdProfiles.HYUNDAI_KONA_EV_GEN2_48.energyProfile!!.usableCapacityKwh, 1e-9)
        assertNull(ObdProfiles.HYUNDAI_KONA_EV_GEN1.energyProfile)
        assertEquals(ObdProfiles.PEUGEOT_E208_2020, ObdProfiles.byId("peugeot-e208-2020"))
    }
}
