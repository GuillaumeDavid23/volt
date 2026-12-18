package fr.hexoria.volt.ev.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceFilterTest {
    private val vlink = AdapterCandidate("AA:BB:CC:DD:53:7F", "Android-Vlink", DeviceKind.CLASSIC, bonded = true)
    private val buds = AdapterCandidate("AA:BB:CC:DD:26:E5", "Buds3 Pro de X", DeviceKind.LE, bonded = true, rssi = -40)

    @Test
    fun audioAndWearableClassesAreNeverAdapters() {
        listOf(BtMajorClass.AUDIO_VIDEO, BtMajorClass.WEARABLE, BtMajorClass.PHONE, BtMajorClass.COMPUTER).forEach {
            assertTrue(it.name, DeviceFilter.isNotAdapter("Generic BT", it))
            // Even a name that looks like an adapter does not override the class.
            assertTrue(it.name, DeviceFilter.isNotAdapter("OBDII", it))
        }
        assertFalse(DeviceFilter.isNotAdapter("OBDII", BtMajorClass.UNCATEGORIZED))
        assertFalse(DeviceFilter.isNotAdapter("Generic BT", BtMajorClass.UNKNOWN))
    }

    @Test
    fun namesCatchScanResultsWithoutAClass() {
        listOf(
            "Buds3 Pro de X", "Galaxy Buds2", "AirPods Pro", "WH-1000XM5", "JBL Flip 6", "Galaxy Watch6",
            "Pixel Buds Pro", "Casque Bose", "Car Kit",
        ).forEach { assertTrue(it, DeviceFilter.isNotAdapter(it, BtMajorClass.UNKNOWN)) }
        listOf("Android-Vlink", "IOS-Vlink", "OBDLink MX+", "vLinker FS", "V-LINK", "OBDII", "KIWI 3")
            .forEach { assertFalse(it, DeviceFilter.isNotAdapter(it, BtMajorClass.UNKNOWN)) }
        // Word starts only: "atv" or "Instv" are not "tv".
        assertFalse(DeviceFilter.isNotAdapter("ELM327 ATV", BtMajorClass.UNKNOWN))
    }

    @Test
    fun theBudsAreNeverPreselectedEvenRemembered() {
        // 17/12/2026: the earbuds became the adapter. Shown only with "show all", last, and never preselected.
        assertEquals(listOf(vlink), ObdSetup.rank(listOf(buds, vlink)))
        val all = ObdSetup.rank(listOf(buds, vlink), showAll = true)
        assertEquals(listOf(vlink, buds), all)
        assertNull(ObdSetup.preselect(ObdSetup.rank(listOf(buds), showAll = true), buds.address))
        assertEquals(vlink, ObdSetup.preselect(all, buds.address))
        assertTrue(ObdSetup.needsConfirmation(buds))
        assertFalse(ObdSetup.needsConfirmation(vlink))
    }

    @Test
    fun classMakesAnUnknownNameAnAudioDevice() {
        val speaker =
            AdapterCandidate("AA:BB:CC:DD:00:01", "Kitchen", DeviceKind.CLASSIC, true, null, BtMajorClass.AUDIO_VIDEO)
        val generic = AdapterCandidate("AA:BB:CC:DD:00:02", "BT-Serial", DeviceKind.CLASSIC, true)
        assertEquals(listOf(generic, speaker), ObdSetup.rank(listOf(speaker, generic), showAll = true))
        // The class learned from the paired list is kept when the scan saw the device without it.
        val seen = speaker.copy(majorClass = BtMajorClass.UNKNOWN, bonded = false, rssi = -50)
        assertEquals(BtMajorClass.AUDIO_VIDEO, ObdSetup.rank(listOf(seen, speaker), true).single().majorClass)
        assertEquals(BtMajorClass.AUDIO_VIDEO, BtMajorClass.of(0x0400))
        assertEquals(BtMajorClass.UNKNOWN, BtMajorClass.of(null))
        assertEquals(BtMajorClass.UNKNOWN, BtMajorClass.of(0x1234))
    }
}
