package fr.hexoria.volt.ev.lifecycle

import fr.hexoria.volt.ev.lifecycle.MemoryTrim.Release
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLifecycleTest {
    private val visible = AppPresence(appVisible = true, carConnected = false, navigating = false)
    private val background = visible.copy(appVisible = false)

    @Test
    fun obdIsReadWhenSomeoneCanUseIt() {
        assertTrue(ObdKeepAlive.shouldRun(visible))
        // Locked phone or another app in front, guidance running.
        assertTrue(ObdKeepAlive.shouldRun(background.copy(navigating = true)))
        // Android Auto shows the battery without guidance.
        assertTrue(ObdKeepAlive.shouldRun(background.copy(carConnected = true)))
        // Pocket: nobody looks, no guidance.
        assertFalse(ObdKeepAlive.shouldRun(background))
    }

    @Test
    fun nothingIsReleasedWhileGuidingOrInTheCar() {
        for (level in listOf(MemoryTrim.TRIM_MEMORY_RUNNING_CRITICAL, MemoryTrim.TRIM_MEMORY_BACKGROUND, 80)) {
            assertEquals(emptySet<Release>(), MemoryTrim.release(level, background.copy(navigating = true)))
            assertEquals(emptySet<Release>(), MemoryTrim.release(level, background.copy(carConnected = true)))
        }
    }

    @Test
    fun theVoiceModelGoesOnceOutOfSight() {
        assertEquals(setOf(Release.VOICE_MODEL), MemoryTrim.release(MemoryTrim.TRIM_MEMORY_UI_HIDDEN, visible))
        assertEquals(setOf(Release.VOICE_MODEL), MemoryTrim.release(MemoryTrim.TRIM_MEMORY_BACKGROUND, background))
        // Visible and preparing a trip: kept under moderate pressure, released under real pressure.
        val planning = visible.copy(planning = true)
        assertEquals(emptySet<Release>(), MemoryTrim.release(MemoryTrim.TRIM_MEMORY_RUNNING_MODERATE, planning))
        assertEquals(emptySet<Release>(), MemoryTrim.release(MemoryTrim.TRIM_MEMORY_RUNNING_LOW, planning))
        assertEquals(setOf(Release.VOICE_MODEL), MemoryTrim.release(MemoryTrim.TRIM_MEMORY_RUNNING_LOW, visible))
    }
}
