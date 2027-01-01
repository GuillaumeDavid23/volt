package fr.hexoria.volt.app

import android.app.Dialog
import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import com.google.android.material.slider.Slider
import fr.hexoria.volt.app.ui.VoltBatteryPicker
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.nearest.NearestFix
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The battery level form and the nearest stops, open while the phone is turned. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    // Robolectric gives the native methods an empty body.
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltTurnedSheetsTest {
    open class Screen : AppCompatActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.MwmTheme)
            super.onCreate(savedInstanceState)
        }
    }

    class ChargeScreen : Screen() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            if (savedInstanceState != null) return
            supportFragmentManager.beginTransaction().add(android.R.id.content, VoltChargeFragment()).commitNow()
        }
    }

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    @After
    fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltSetup.estimate.clear()
        VoltVehicle.use(null)
    }

    private fun dialog(): Dialog = ShadowDialog.getLatestDialog()

    private fun slider() = dialog().findViewById<Slider>(R.id.volt_battery_picker_slider)

    private fun tap(id: Int) {
        dialog().findViewById<View>(id).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun theLevelComesBackAndAnswersTheTurnedScreen() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        val done = mutableListOf<Pair<Context, Int>>()
        VoltBatteryPicker.showOn(screen.get(), 40) { on, level -> done += on to level }
        val first = dialog()
        slider().value = 63f

        repeat(2) { screen.recreate() }
        assertFalse(first.isShowing)
        assertEquals(63, slider().value.toInt())
        val shown = dialog().findViewById<TextView>(R.id.volt_battery_picker_value).text
        assertEquals(app.getString(R.string.volt_battery_picker_value, 63), shown.toString())
        tap(R.id.volt_battery_picker_ok)
        assertEquals(listOf<Pair<Context, Int>>(screen.get() to 63), done)

        val last = dialog()
        screen.recreate()
        assertSame("confirmed: it does not come back", last, dialog())
    }

    @Test
    fun theChargeEndsFromTheTurnedScreen() {
        val session = ChargeSession(
            VoltChargeStore.car(),
            ChargerKind.DC,
            50.0,
            ChargeStart(30.0, 2.0, System.currentTimeMillis()),
            80.0,
        )
        VoltChargeStore.start(app, session)
        val screen = Robolectric.buildActivity(ChargeScreen::class.java).setup()
        screen.get().findViewById<View>(R.id.volt_charge_main).performClick()
        slider().value = 71f

        screen.recreate()
        assertNotNull(VoltChargeStore.active(app))
        tap(R.id.volt_battery_picker_ok)
        assertNull(VoltChargeStore.active(app))
        assertTrue("the screen on display leaves, not the former one", screen.get().isFinishing)
    }

    @Test
    fun theNearestStopsComeBack() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        val fix = NearestFix(48.0, 2.0, 5.0, 0L, null, null)
        val snapshot = VoltNearest.Snapshot(VoltNearest.Kind.CHARGER, fix, null, null, null, VoltNearest.request)
        val rows = (1..5).map { VoltNearest.Row("Stop $it", "", null, 48.0, 2.0) }
        VoltNearest.present(screen.get(), snapshot, rows, expanded = true)
        val first = dialog()

        screen.recreate()
        assertFalse(first.isShowing)
        assertNotSame(first, dialog())
        assertTrue(dialog().isShowing)
        val list = dialog().findViewById<View>(R.id.volt_nearest_freshness).parent as ViewGroup
        val titles = (0 until list.childCount).mapNotNull {
            list.getChildAt(it).findViewById<TextView>(R.id.volt_nearest_row_title)?.text?.toString()
        }
        assertEquals(rows.map { it.title }, titles)
        dialog().cancel()

        val closed = dialog()
        screen.recreate()
        assertSame("closed: it does not come back", closed, dialog())
    }

    /** The first look opens on the stations of the map: the prices downloaded meanwhile go on the same lines. */
    @Test
    fun thePricesThatComeLaterAreWrittenOnTheOpenList() {
        val now = System.currentTimeMillis() / 1000
        val file = "# kind=fuel-prices\tschema=2\tcountry=FR\tcurrency=EUR\tversion=1\tfetched=$now\t" +
            "latest_price=$now\n# attribution=test\nfr:1\t48.0105\t2.0\t100\t\tE10:1.814:$now\t\t\t\t10000\tVille\n"
        val bytes = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(file.toByteArray()) } }
            .toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        val fix = NearestFix(48.0, 2.0, 5.0, 0L, null, null)
        val snapshot =
            VoltNearest.Snapshot(VoltNearest.Kind.FUEL, fix, null, FuelType.SP95_E10, null, VoltNearest.request)
        val unknown = app.getString(R.string.volt_nearest_no_price)
        val rows = listOf(48.01, 48.02).map { VoltNearest.Row("Station $it", unknown, null, it, 2.0) }
        VoltNearest.present(screen.get(), snapshot, rows)
        val list = dialog().findViewById<View>(R.id.volt_nearest_freshness).parent as ViewGroup
        fun details() = (0 until list.childCount).mapNotNull {
            list.getChildAt(it).findViewById<TextView>(R.id.volt_nearest_row_detail)?.text?.toString()
        }
        assertEquals(listOf(unknown, unknown), details())

        VoltFuelPrices.cache(app).install("FR", bytes.inputStream(), sha)
        VoltFuelPrices.refresh(app)
        val end = System.currentTimeMillis() + 10_000
        while (details().first() == unknown && System.currentTimeMillis() < end) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(details().toString(), "1.814" in details()[0])
        assertEquals("another station keeps its line", unknown, details()[1])
    }
}
