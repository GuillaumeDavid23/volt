package fr.hexoria.volt.app.updates

import android.app.Activity
import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.drawToBitmap
import androidx.preference.Preference
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.playupdate.StoreUpdate
import fr.hexoria.volt.app.playupdate.VoltStoreUpdate
import fr.hexoria.volt.app.tables.VoltTables
import java.io.File
import java.net.UnknownHostException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Réglages > Mises à jour. The screen is also drawn to VOLT_SCREENSHOTS_DIR/updates when that is set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
)
class VoltUpdateCenterTest {
    private class FixedStore(private val state: StoreUpdate.State) : StoreUpdate {
        var restarts = 0

        override fun check(done: (StoreUpdate.Status) -> Unit) = done(StoreUpdate.Status(state, 1))

        override fun download(activity: Activity) = Unit

        override fun restart() {
            restarts++
        }
    }

    private val app = RuntimeEnvironment.getApplication()
    private lateinit var framework: MockedStatic<Framework>
    private lateinit var fragment: VoltUpdateCenterFragment

    @Before
    fun setUp() {
        val maps = File(app.filesDir, "maps/261226").apply { mkdirs() }
        File(maps, "France_Picardy_Somme.mwm").writeText("map")
        framework = mockStatic(Framework::class.java)
        val root = maps.parent!!
        framework.`when`<String> { Framework.nativeGetWritableDir() }.thenReturn(root)
        VoltTables.resetForTests()
        VoltUpdateCenterFragment.io = java.util.concurrent.Executor { it.run() }
        VoltTables.worker = java.util.concurrent.Executor { it.run() }
        VoltDataManager.worker = java.util.concurrent.Executor { it.run() }
        VoltDataManager.setCatalogUrl(app, "https://volt.example/catalog.json")
        VoltDataManager.openConnection = { throw UnknownHostException("volt.example") }
        VoltStoreUpdate.resetForTests()
        VoltStoreUpdate.now = { VoltStoreUpdate.Now() }
    }

    @After
    fun tearDown() {
        framework.close()
        VoltStoreUpdate.resetForTests()
        VoltDataManager.resetForTests()
        VoltTables.resetForTests()
    }

    private fun open(store: StoreUpdate?): AppCompatActivity {
        VoltStoreUpdate.create = { store }
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val activity = controller.setup().get()
        fragment = VoltUpdateCenterFragment()
        activity.supportFragmentManager.beginTransaction().replace(android.R.id.content, fragment).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return activity
    }

    private fun row(key: String): Preference = fragment.findPreference(key)!!

    private fun text(id: Int) = app.getString(id)

    private fun draw(activity: AppCompatActivity, name: String) {
        val dir = File(System.getenv("VOLT_SCREENSHOTS_DIR") ?: return, "updates").apply { mkdirs() }
        val root = activity.findViewById<View>(android.R.id.content)
        shadowOf(Looper.getMainLooper()).idle()
        File(dir, "$name.png").outputStream().use {
            root.drawToBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun showsWhatThePhoneHasAndSaysWhenTheNetworkIsMissing() {
        val activity = open(store = null)
        assertEquals("26/12/2026", row("maps_version").summary)
        assertTrue(Regex("\\d\\d/\\d\\d/20\\d\\d").matches(row("cars_version").summary!!))
        assertTrue(Regex("Bornes : [\\d/]{10} · Tarifs : [\\d/]{10}").matches(row("charging_version").summary!!))
        assertEquals(text(R.string.volt_center_never), row("last_sync").summary)
        assertEquals(text(R.string.volt_center_app_other), row("app_version").summary)
        row("check_now").performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(text(R.string.volt_center_no_network), row("check_now").summary)
        assertFalse(row("app_action").isVisible)
        draw(activity, "sans-reseau")
    }

    @Test
    fun theNewVersionWaitsForTheEndOfTheTrip() {
        val store = FixedStore(StoreUpdate.State.READY)
        VoltStoreUpdate.now = { VoltStoreUpdate.Now(carConnected = true) }
        open(store)
        assertTrue(row("app_action").isVisible)
        assertFalse(row("app_action").isEnabled)
        assertEquals(text(R.string.volt_center_after_trip), row("app_action").summary)
        VoltStoreUpdate.now = { VoltStoreUpdate.Now() }
        val activity = open(store)
        assertTrue(row("app_action").isEnabled)
        row("app_action").performClick()
        assertEquals(1, store.restarts)
        draw(activity, "version-prete")
    }
}
