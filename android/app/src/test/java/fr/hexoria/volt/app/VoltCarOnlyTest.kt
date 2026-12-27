package fr.hexoria.volt.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import app.organicmaps.R
import app.organicmaps.maplayer.LayersUtils
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.location.TrackRecorder
import app.organicmaps.sdk.maplayer.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowToast

/** Nothing for walking or cycling is offered, and what an older version left on is closed without losing a track. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = Application::class,
    shadows = [VoltCarOnlyTest.RecorderShadow::class, VoltCarOnlyTest.FrameworkShadow::class],
)
class VoltCarOnlyTest {
    @Implements(value = TrackRecorder::class, isInAndroidSdk = false)
    object RecorderShadow {
        var running = false
        var hasPoints = false
        var calls = mutableListOf<String>()

        @Implementation
        @JvmStatic
        fun nativeIsTrackRecordingEnabled(): Boolean = running

        @Implementation
        @JvmStatic
        fun nativeSaveTrackRecordingWithName(name: String): Boolean {
            calls += "save$name"
            running = false
            return hasPoints
        }

        @Implementation
        @JvmStatic
        fun nativeDiscardTrackRecording() {
            calls += "discard"
        }
    }

    @Implements(value = Framework::class, isInAndroidSdk = false)
    object FrameworkShadow {
        val on = mutableSetOf<String>()
        var tilesUrl = "https://example.org"

        private fun set(layer: String, enabled: Boolean) {
            if (enabled) on += layer else on -= layer
        }

        @Implementation
        @JvmStatic
        fun nativeIsOutdoorsLayerEnabled(): Boolean = "outdoors" in on

        @Implementation
        @JvmStatic
        fun nativeSetOutdoorsLayerEnabled(enabled: Boolean) = set("outdoors", enabled)

        @Implementation
        @JvmStatic
        fun nativeIsHikingLayerEnabled(): Boolean = "hiking" in on

        @Implementation
        @JvmStatic
        fun nativeSetHikingLayerEnabled(enabled: Boolean) = set("hiking", enabled)

        @Implementation
        @JvmStatic
        fun nativeIsCyclingLayerEnabled(): Boolean = "cycling" in on

        @Implementation
        @JvmStatic
        fun nativeSetCyclingLayerEnabled(enabled: Boolean) = set("cycling", enabled)

        @Implementation
        @JvmStatic
        fun nativeGetBackgroundTilesUrl(): String = tilesUrl
    }

    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        RecorderShadow.running = false
        RecorderShadow.hasPoints = false
        RecorderShadow.calls.clear()
        FrameworkShadow.on.clear()
    }

    @Test
    fun aRunningRecordingIsSavedNeverDiscarded() {
        RecorderShadow.running = true
        RecorderShadow.hasPoints = true
        assertTrue(VoltCarOnly.finishRecording(context))
        assertEquals(listOf("save"), RecorderShadow.calls)
        assertEquals(context.getString(R.string.volt_recording_saved), ShadowToast.getTextOfLatestToast())
        assertFalse(VoltCarOnly.finishRecording(context))
    }

    @Test
    fun anEmptyRecordingStopsSilently() {
        RecorderShadow.running = true
        assertTrue(VoltCarOnly.finishRecording(context))
        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun withoutARecordingNothingHappens() {
        assertFalse(VoltCarOnly.finishRecording(context))
        assertTrue(RecorderShadow.calls.isEmpty())
    }

    @Test
    fun layersLeftOnAreTurnedOff() {
        FrameworkShadow.on += setOf("outdoors", "hiking", "cycling")
        VoltCarOnly.applyAtStart()
        assertTrue(FrameworkShadow.on.isEmpty())
    }

    @Test
    fun theLayersMenuHasNoWalkingOrCyclingLayer() {
        val layers = LayersUtils.getAvailableLayers()
        assertTrue(layers.none { it == Mode.OUTDOORS || it == Mode.HIKING || it == Mode.CYCLING })
        assertTrue(layers.containsAll(listOf(Mode.SUBWAY, Mode.SATELLITE)))
    }

    @Test
    fun theRecordingChannelLeavesTheSystemSettings() {
        val id = "TRACK RECORDING"
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(id, "x", NotificationManager.IMPORTANCE_LOW))
        VoltCarOnly.removeRecordingChannel(context)
        assertNull(manager.getNotificationChannel(id))
    }
}
