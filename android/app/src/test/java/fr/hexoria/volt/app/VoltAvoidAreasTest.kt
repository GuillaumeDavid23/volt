package fr.hexoria.volt.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.Spinner
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The screen of the areas to avoid: nothing typed or saved is lost by turning the phone or by one wrong tap. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltAvoidAreasTest {
    private val mocks = mutableListOf<MockedStatic<*>>()

    @Before
    fun setUp() {
        val core = mockStatic(Framework::class.java).also { mocks += it }
        core.`when`<String> { Framework.nativeGetWritableDir() }
            .thenReturn(RuntimeEnvironment.getApplication().filesDir.path)
        core.`when`<DoubleArray> { Framework.nativeGetScreenRectCenter() }.thenReturn(doubleArrayOf(48.5, 2.5))
        val routing = mock(RoutingController::class.java)
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
    }

    @After
    fun tearDown() = mocks.forEach { it.close() }

    private fun screen() = Robolectric.buildActivity(AppCompatActivity::class.java).apply {
        get().setTheme(R.style.MwmTheme)
        setup()
        get().supportFragmentManager.beginTransaction().add(android.R.id.content, VoltAvoidAreasFragment()).commitNow()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun theNewAreaKeepsWhatWasTypedWhenThePhoneTurns() {
        val screen = screen()
        screen.get().findViewById<View>(R.id.volt_avoid_add).performClick()
        idle()
        ShadowDialog.getLatestDialog().run {
            findViewById<EditText>(R.id.volt_avoid_name).setText("Travaux")
            findViewById<Spinner>(R.id.volt_avoid_radius).setSelection(3)
            findViewById<CompoundButton>(R.id.volt_avoid_strict).isChecked = false
        }
        screen.recreate()
        idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idle()
        val zone = VoltAvoidAreas.list().single()
        assertEquals(listOf("Travaux", 5000.0, false), listOf(zone.name, zone.radiusM, zone.strict))
        assertEquals(48.5 to 2.5, zone.lat to zone.lon)
        assertEquals(1, screen.get().findViewById<ViewGroup>(R.id.volt_avoid_list).childCount)
    }

    @Test
    fun aDeletedAreaCanBePutBack() {
        for (name in listOf("A", "B", "C")) {
            VoltAvoidAreas.addCircle(48.5, 2.5, 500.0, name, strict = true, expiresAtMs = null)
        }
        val before = VoltAvoidAreas.list()
        val screen = screen()
        val list = screen.get().findViewById<ViewGroup>(R.id.volt_avoid_list)
        list.getChildAt(1).findViewById<View>(R.id.volt_avoid_delete).performClick()
        idle()
        assertEquals(listOf("A", "C"), VoltAvoidAreas.list().map { it.name })
        screen.get().findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        idle()
        assertEquals(before, VoltAvoidAreas.list())
        assertEquals(3, list.childCount)
    }
}
