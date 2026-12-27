package fr.hexoria.volt.app.playupdate

import android.app.Activity
import android.os.Looper
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A new version is neither offered nor installed while a trip, the car screen or the road has the driver. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltStoreUpdateTest {
    private class FakeStore : StoreUpdate {
        var answer = StoreUpdate.Status(StoreUpdate.State.UP_TO_DATE)
        var asked = 0
        var downloads = 0
        var restarts = 0
        lateinit var tell: (StoreUpdate.Status) -> Unit

        override fun check(done: (StoreUpdate.Status) -> Unit) {
            asked++
            tell = done
            done(answer)
        }

        override fun download(activity: Activity) {
            downloads++
        }

        override fun restart() {
            restarts++
        }
    }

    private val store = FakeStore()
    private var now = VoltStoreUpdate.Now()
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        VoltStoreUpdate.resetForTests()
        VoltStoreUpdate.create = { store }
        VoltStoreUpdate.now = { now }
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        activity = controller.setup().visible().get()
        activity.setContentView(FrameLayout(activity))
    }

    @After
    fun tearDown() = VoltStoreUpdate.resetForTests()

    private fun message(): String? {
        shadowOf(Looper.getMainLooper()).idle()
        return activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.text?.toString()
    }

    private fun tapAction() =
        activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_action).performClick()

    @Test
    fun aNewVersionIsOfferedOnceThenLeftInTheSettings() {
        store.answer = StoreUpdate.Status(StoreUpdate.State.AVAILABLE, 7)
        VoltStoreUpdate.onShown(activity)
        assertEquals(activity.getString(R.string.volt_center_available), message())
        tapAction()
        assertEquals(1, store.downloads)
        VoltStoreUpdate.resetForTests()
        VoltStoreUpdate.create = { store }
        VoltStoreUpdate.now = { now }
        activity.setContentView(FrameLayout(activity))
        VoltStoreUpdate.onShown(activity)
        assertNull(message())
        store.answer = StoreUpdate.Status(StoreUpdate.State.AVAILABLE, 8)
        VoltStoreUpdate.onShown(activity)
        assertEquals(activity.getString(R.string.volt_center_available), message())
    }

    @Test
    fun nothingIsAskedNorShownOnATrip() {
        store.answer = StoreUpdate.Status(StoreUpdate.State.READY, 7)
        val busy = listOf(
            VoltStoreUpdate.Now(navigating = true),
            VoltStoreUpdate.Now(planning = true),
            VoltStoreUpdate.Now(carConnected = true),
            VoltStoreUpdate.Now(tripToResume = true),
            VoltStoreUpdate.Now(moving = true),
        )
        for (n in busy) {
            now = n
            VoltStoreUpdate.onShown(activity)
            assertEquals("$n", 0, store.asked)
            assertFalse("$n", VoltStoreUpdate.mayRestart(activity))
        }
        // Opened from the settings, a check still answers, and the restart still waits.
        VoltStoreUpdate.check(activity)
        assertNull(message())
        assertFalse(VoltStoreUpdate.restart(activity))
        assertEquals(0, store.restarts)
    }

    @Test
    fun aDownloadedVersionIsInstalledOnlyWhenTheUserSaysSoAndNothingStartedMeanwhile() {
        store.answer = StoreUpdate.Status(StoreUpdate.State.READY, 7)
        VoltStoreUpdate.onShown(activity)
        assertEquals(activity.getString(R.string.volt_center_ready), message())
        assertEquals(0, store.restarts)
        now = VoltStoreUpdate.Now(navigating = true)
        tapAction()
        assertEquals(0, store.restarts)
        now = VoltStoreUpdate.Now()
        assertTrue(VoltStoreUpdate.restart(activity))
        assertEquals(1, store.restarts)
    }

    @Test
    fun aBuildWithoutAStoreIsSilent() {
        VoltStoreUpdate.create = { null }
        VoltStoreUpdate.onShown(activity)
        assertFalse(VoltStoreUpdate.exists(activity))
        assertEquals(0, store.asked)
    }
}
