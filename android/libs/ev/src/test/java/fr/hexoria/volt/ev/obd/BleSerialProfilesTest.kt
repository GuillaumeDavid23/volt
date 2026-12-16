package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BleSerialProfilesTest {
    private fun c(
        service: String,
        uuid: String,
        notify: Boolean = false,
        write: Boolean = false,
        wnr: Boolean = false,
    ) = GattCharacteristicInfo(service, uuid, notify, false, write, wnr)

    private val u = BleSerialProfiles::uuid16

    @Test
    fun vgateLayoutFromStackOverflowGivesBothKnownChannelsFirst() {
        // Layout reported for a Vgate iCar Pro BLE (Stack Overflow #61427535), upper case as Android prints it.
        val chars = listOf(
            c(u("180a"), u("2a29"), write = false),
            c(u("18F0"), u("2AF0"), notify = true),
            c(u("18F0"), u("2AF1"), write = true),
            c(
                "E7810A71-73AE-499D-8C15-FAA9AEF0C3F2",
                "BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F",
                notify = true,
                write = true,
                wnr = true,
            ),
        )
        val candidates = BleSerialProfiles.candidates(chars)
        assertEquals(2, candidates.size)
        assertEquals("Vgate/vLinker E7810A71", candidates[0].origin)
        assertEquals(candidates[0].notify, candidates[0].write)
        assertEquals("Vgate 18F0", candidates[1].origin)
        assertEquals(u("2af1"), candidates[1].write.uuid)
    }

    @Test
    fun unknownVendorServiceFoundGenerically() {
        val chars = listOf(
            c(u("1800"), u("2a00"), notify = true, write = true),
            c("12345678-0000-1000-8000-00805f9b34fb", "aaaa0001-0000-1000-8000-00805f9b34fb", notify = true),
            c("12345678-0000-1000-8000-00805f9b34fb", "aaaa0002-0000-1000-8000-00805f9b34fb", wnr = true),
        )
        val candidates = BleSerialProfiles.candidates(chars)
        assertEquals(1, candidates.size)
        assertTrue(candidates[0].origin.startsWith("generic"))
        assertEquals("aaaa0002-0000-1000-8000-00805f9b34fb", candidates[0].write.uuid)
    }

    @Test
    fun nothingForAHeadset() {
        assertTrue(BleSerialProfiles.candidates(listOf(c(u("180f"), u("2a19"), notify = true))).isEmpty())
    }

    @Test
    fun nameHints() {
        assertTrue(BleSerialProfiles.looksLikeObdAdapter("IOS-Vlink"))
        assertTrue(BleSerialProfiles.looksLikeObdAdapter("Android-Vlink"))
        assertTrue(BleSerialProfiles.looksLikeObdAdapter("OBDII"))
        assertFalse(BleSerialProfiles.looksLikeObdAdapter("Galaxy Buds"))
        assertFalse(BleSerialProfiles.looksLikeObdAdapter(null))
    }
}
