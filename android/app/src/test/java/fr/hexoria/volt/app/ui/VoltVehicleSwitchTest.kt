package fr.hexoria.volt.app.ui

import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltChargeStore
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageFragment
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageEntries
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** The windows about the vehicle come back when the screen is made again, as when the phone goes to night. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltVehicleSwitchTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var screen: ActivityController<VoltTurnedFormTest.Screen>

    @Before
    fun setUp() {
        clean()
        VoltGarage.update(app) {
            it.put(GarageEntries.manualElectric("small", "Petite", 40.0, null, null))
                .put(GarageEntries.manualElectric("big", "Grande", 70.0, null, null))
                .select("small")
        }
        screen = Robolectric.buildActivity(VoltTurnedFormTest.Screen::class.java).setup()
    }

    @After
    fun clean() {
        PreferenceManager.getDefaultSharedPreferences(app).edit(commit = true) { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltGarage.resetForTests()
    }

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun turn(): AlertDialog {
        val before = ShadowDialog.getLatestDialog()
        screen.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(before.isShowing)
        assertNotSame(before, dialog())
        assertTrue(dialog().isShowing)
        return dialog()
    }

    private fun press(button: Int) {
        dialog().getButton(button).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun pick(row: Int) {
        val list = dialog().listView
        list.performItemClick(null, row, list.adapter.getItemId(row))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun selected() = VoltGarage.selected(app)?.id

    @Test
    fun theChoiceComesBackAndRefreshesTheNewScreen() {
        VoltVehicleSwitch.choose(screen.get(), R.string.volt_home_vehicle_choose_title)
        // Twice: a window that came back is kept too.
        repeat(2) { turn() }
        assertEquals(0, dialog().listView.checkedItemPosition)
        var drawn = 0
        val shown = View(screen.get()).also { screen.get().setContentView(it) }
        shadowOf(Looper.getMainLooper()).idle()
        VoltVehicleSwitch.follow(shown) { drawn++ }
        pick(1)
        assertEquals("big", selected())
        assertEquals(1, drawn)
    }

    @Test
    fun aChoiceClosedStaysClosed() {
        VoltVehicleSwitch.choose(screen.get(), R.string.volt_home_vehicle_choose_title)
        val first = dialog()
        press(DialogInterface.BUTTON_NEGATIVE)
        screen.recreate()
        assertEquals(first, dialog())
    }

    @Test
    fun theQuestionAboutTheChargeComesBack() {
        val now = ChargeStart(20.0, 2.0, System.currentTimeMillis())
        VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, now, 80.0))
        VoltVehicleSwitch.choose(screen.get(), R.string.volt_home_vehicle_choose_title)
        pick(1)
        assertEquals("not before the answer", "small", selected())
        turn()
        press(DialogInterface.BUTTON_POSITIVE)
        assertEquals("big", selected())
    }

    @Test
    fun theWindowsOfTheGarageComeBack() {
        screen.get().supportFragmentManager.beginTransaction()
            .add(android.R.id.content, VoltGarageFragment()).commitNow()
        val garage = { screen.get().supportFragmentManager.fragments.single() as VoltGarageFragment }

        garage().askAdd()
        ShadowDialog.getLatestDialog().findViewById<EditText>(R.id.volt_picker_query).setText("zoe")
        screen.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        val picker = ShadowDialog.getLatestDialog()
        assertTrue(picker.isShowing)
        assertEquals("zoe", picker.findViewById<EditText>(R.id.volt_picker_query).text.toString())
        picker.dismiss()

        garage().askDelete(VoltGarage.get(app).vehicle("big")!!)
        turn()
        press(DialogInterface.BUTTON_POSITIVE)
        assertEquals(listOf("small"), VoltGarage.get(app).vehicles.map { it.id })
    }
}
