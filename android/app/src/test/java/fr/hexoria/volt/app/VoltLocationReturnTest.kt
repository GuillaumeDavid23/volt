package fr.hexoria.volt.app

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.lifecycle.LifecycleOwner
import app.organicmaps.sdk.location.LocationHelper
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The phone's location is turned off then on: the position comes back without a tap, when it was wanted. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltLocationReturnTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(app.getSystemService(LocationManager::class.java))
    private val helper = mock(LocationHelper::class.java)
    private var needed = true
    private var asked = 0
    private val watcher = VoltLocationReturn(app, helper, { needed }) { asked++ }

    @Before
    fun allowed() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    /** The system setting, and what Android tells about it. */
    private fun location(on: Boolean) {
        manager.setLocationEnabled(on)
        app.sendBroadcast(Intent(LocationManager.PROVIDERS_CHANGED_ACTION))
        app.sendBroadcast(Intent(LocationManager.MODE_CHANGED_ACTION))
        settle()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)

    @Test
    fun thePositionIsAskedForOnceWhenLocationIsBack() {
        location(on = false)
        watcher.onLocationDisabled()
        settle()
        assertEquals(0, asked)
        location(on = true)
        assertEquals(1, asked)
        location(on = true)
        assertEquals(1, asked)
    }

    @Test
    fun alsoAfterGooglesDialogWasRefused() {
        location(on = false)
        watcher.onLocationResolutionRequired(mock(PendingIntent::class.java))
        location(on = true)
        assertEquals(1, asked)
    }

    @Test
    fun aRefusalWhileLocationIsOnIsNotAskedAgain() {
        location(on = true)
        watcher.onLocationResolutionRequired(mock(PendingIntent::class.java))
        watcher.onStart(mock(LifecycleOwner::class.java))
        location(on = true)
        assertEquals(0, asked)
    }

    @Test
    fun backFromTheSettingsScreen() {
        location(on = false)
        watcher.onLocationDisabled()
        // Turned on in the system settings: the app is not shown yet.
        needed = false
        location(on = true)
        assertEquals(0, asked)
        needed = true
        watcher.onStart(mock(LifecycleOwner::class.java))
        settle()
        assertEquals(1, asked)
    }

    @Test
    fun nothingWhenThePositionAlreadyCameBack() {
        location(on = false)
        watcher.onLocationDisabled()
        // Google's dialog was accepted, or the button tapped.
        `when`(helper.isActive).thenReturn(true)
        watcher.onLocationUpdated(Location("gps"))
        `when`(helper.isActive).thenReturn(false)
        location(on = true)
        assertEquals(0, asked)
    }

    @Test
    fun nothingWithoutThePermission() {
        location(on = false)
        watcher.onLocationDisabled()
        shadowOf(app).denyPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        location(on = true)
        assertEquals(0, asked)
    }
}
