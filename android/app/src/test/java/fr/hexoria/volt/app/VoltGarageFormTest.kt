package fr.hexoria.volt.app

import android.content.ComponentName
import android.content.DialogInterface
import android.content.pm.ActivityInfo
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltTariffsDialog
import fr.hexoria.volt.app.ui.VoltTurnedFormTest
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.FuelSpec
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.range.LearnedConsumption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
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

/** « Modifier » in the garage: what the driver did not touch keeps its value, its source and what was learned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltGarageFormTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val catalogue = Sourced(46.32, Provenance.PROVIDER, "catalogue")
    private val car = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020).let {
        it.copy(
            battery = it.battery!!.copy(
                usableKwh = catalogue,
                consumptionWhKm = Sourced(163.7, Provenance.PROVIDER, "catalogue"),
            ),
        )
    }
    private val learned = LearnedConsumption(1.12, 3, 180.0)

    @Before
    fun clean() {
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
    }

    @After
    fun forget() = VoltGarage.resetForTests()

    private fun edit(vehicle: GarageVehicle): AlertDialog {
        VoltGarage.update(app) { it.put(vehicle) }
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val activity = controller.setup().get()
        val container = FrameLayout(activity).apply { id = View.generateViewId() }
        activity.setContentView(container)
        activity.supportFragmentManager.beginTransaction().add(container.id, VoltGarageFragment()).commitNow()
        container.findViewById<Button>(R.id.volt_garage_edit).performClick()
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    private fun ok(dialog: AlertDialog) {
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    /** The field under the label that starts with [label]. */
    private fun field(dialog: AlertDialog, label: Int): EditText {
        val all = views(dialog.window!!.decorView).toList()
        val at = all.indexOfFirst { it is TextView && it.text.startsWith(app.getString(label)) }
        return all.drop(at + 1).first { it is EditText } as EditText
    }

    @Test
    fun anUntouchedFormChangesNothing() {
        ok(edit(car))
        assertEquals(car.battery, VoltGarage.selected(app)!!.battery)
    }

    @Test
    fun anUntouchedFuelFormChangesNothing() {
        val spec = FuelSpec(
            FuelType.DIESEL,
            consumptionL100km = Sourced(5.24, Provenance.PROVIDER, "catalogue"),
            tankLiters = Sourced(48.25, Provenance.PROVIDER, "catalogue"),
        )
        ok(edit(GarageVehicle(id = "d", name = "Diesel", powertrain = Powertrain.DIESEL, fuel = spec)))
        assertEquals(spec, VoltGarage.selected(app)!!.fuel)
    }

    @Test
    fun onlyTheFieldTheDriverChangedBecomesTheirs() {
        val dialog = edit(car)
        field(dialog, R.string.volt_garage_edit_battery).setText("44,5")
        ok(dialog)
        val after = VoltGarage.selected(app)!!.battery!!
        assertEquals(44.5, after.usableKwh!!.value, 0.0)
        assertEquals(Provenance.MANUAL, after.usableKwh!!.provenance)
        assertEquals(car.battery!!.consumptionWhKm, after.consumptionWhKm)
    }

    @Test
    fun whatIsLearnedOrResetWhileTheFormIsOpenIsKept() {
        val dialog = edit(car)
        VoltGarage.recordLearning(app, car.id, learned)
        ok(dialog)
        assertEquals(learned, VoltGarage.selected(app)!!.learned)
    }

    @Test
    fun thePricesKeepWhatWasLearnedMeanwhile() {
        val dialog = edit(car)
        VoltTariffsDialog.show(dialog.context, VoltGarage.selected(app)!!) {}
        VoltGarage.recordLearning(app, car.id, learned)
        ok(ShadowDialog.getLatestDialog() as AlertDialog)
        assertEquals(learned, VoltGarage.selected(app)!!.learned)
    }

    @Test
    fun aTypedBatteryHealthCountsAtOnce() {
        VoltGarage.update(app) { it.put(car) }
        VoltSetup.enterManual(app, 80.0)
        val dialog = edit(car)
        field(dialog, R.string.volt_a6_garage_health).setText("80")
        ok(dialog)
        VoltSetup.enterManual(app, 80.0)
        assertEquals(46.32 * 0.8, VoltVehicle.capacity().effectiveKwh, 0.01)
    }

    @Test
    fun moreFuelThanTheTankHoldsIsAFullTank() {
        val dialog = edit(
            GarageVehicle(
                id = "d",
                name = "Diesel",
                powertrain = Powertrain.DIESEL,
                fuel = FuelSpec(FuelType.DIESEL, tankLiters = Sourced.manual(45.0)),
            ),
        )
        field(dialog, R.string.volt_fuel_level).setText("90")
        ok(dialog)
        assertEquals(45.0, VoltFuel.level(app)!!.value, 0.0)
    }

    @Test
    fun theFuelIsTheDriversChoice() {
        val spec = FuelSpec(FuelType.SP95_E10, consumptionL100km = Sourced(6.0, Provenance.PROVIDER, "catalogue"))
        val petrol = GarageVehicle(id = "p", name = "Essence", powertrain = Powertrain.PETROL, fuel = spec)
        val dialog = edit(petrol)
        val fuels = views(dialog.window!!.decorView).filterIsInstance<Spinner>().single()
        fuels.setSelection((0 until fuels.count).first { fuels.getItemAtPosition(it) == "SP98" })
        ok(dialog)
        assertEquals(spec.copy(fuel = FuelType.SP98), VoltGarage.selected(app)!!.fuel)
    }

    @Test
    fun aPlugInHybridCanBeTyped() {
        val dialog = manualForm()
        dialog.findViewById<EditText>(R.id.volt_garage_manual_name)!!.setText("Ma PHEV")
        val battery = dialog.findViewById<EditText>(R.id.volt_garage_manual_battery)!!
        val energy = dialog.findViewById<Spinner>(R.id.volt_garage_manual_energy)!!
        val shown = {
            shadowOf(Looper.getMainLooper()).idle()
            battery.visibility == View.VISIBLE
        }
        energy.setSelection(1)
        assertFalse("a petrol car has no battery to describe", shown())
        val plugIn = app.getString(R.string.volt_garage_kind_plugin)
        energy.setSelection((0 until energy.count).first { energy.getItemAtPosition(it) == plugIn })
        assertTrue(shown())
        assertEquals(View.GONE, dialog.findViewById<EditText>(R.id.volt_garage_manual_dc)!!.visibility)
        battery.setText("10,5")
        dialog.findViewById<EditText>(R.id.volt_garage_manual_consumption)!!.setText("6,8")
        val label = dialog.findViewById<TextView>(R.id.volt_garage_manual_battery_label)!!
        assertEquals(app.getString(R.string.volt_garage_battery_plugin_hint), label.text.toString())
        dialog.findViewById<EditText>(R.id.volt_garage_manual_tank)!!.setText("43")
        val fuels = dialog.findViewById<Spinner>(R.id.volt_garage_manual_fuel)!!
        fuels.setSelection((0 until fuels.count).first { fuels.getItemAtPosition(it) == "SP98" })
        ok(dialog)
        val added = VoltGarage.get(app).vehicles.single { it.name == "Ma PHEV" }
        assertEquals(Powertrain.PLUG_IN_HYBRID, added.powertrain)
        assertEquals(Sourced.manual(10.5), added.battery!!.usableKwh)
        assertEquals(FuelSpec(FuelType.SP98, Sourced.manual(43.0), Sourced.manual(6.8)), added.fuel)
    }

    @Test
    fun aDieselIsAskedItsTankNotItsFuel() {
        val dialog = manualForm()
        val tank = dialog.findViewById<EditText>(R.id.volt_garage_manual_tank)!!
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("an electric car has no tank", View.GONE, tank.visibility)
        dialog.findViewById<Spinner>(R.id.volt_garage_manual_energy)!!.setSelection(2)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, tank.visibility)
        assertEquals(View.GONE, dialog.findViewById<Spinner>(R.id.volt_garage_manual_fuel)!!.visibility)
        dialog.findViewById<EditText>(R.id.volt_garage_manual_name)!!.setText("Mon diesel")
        tank.setText("5000")
        ok(dialog)
        assertTrue("no car has such a tank", dialog.isShowing)
        tank.setText("50")
        ok(dialog)
        val added = VoltGarage.get(app).vehicles.single { it.name == "Mon diesel" }
        assertEquals(FuelSpec(FuelType.DIESEL, Sourced.manual(50.0)), added.fuel)
    }

    @Test
    fun aMissingCapacityKeepsTheFormOpen() {
        val dialog = manualForm()
        dialog.findViewById<EditText>(R.id.volt_garage_manual_name)!!.setText("Ma voiture")
        ok(dialog)
        assertTrue("still open, with what was typed", dialog.isShowing)
        dialog.findViewById<EditText>(R.id.volt_garage_manual_battery)!!.setText("50")
        ok(dialog)
        assertTrue(VoltGarage.get(app).vehicles.any { it.name == "Ma voiture" })
    }

    private fun manualForm(): AlertDialog {
        edit(car)
        val list = Robolectric.buildActivity(AppCompatActivity::class.java)
        list.get().setTheme(R.style.MwmTheme)
        val activity = list.setup().get()
        val fragment = VoltGarageFragment()
        val container = FrameLayout(activity).apply { id = View.generateViewId() }
        activity.setContentView(container)
        activity.supportFragmentManager.beginTransaction().add(container.id, fragment).commitNow()
        fragment.askManual()
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    @Test
    fun aFigureNoCarHasKeepsTheFormOpen() {
        val dialog = edit(car)
        field(dialog, R.string.volt_garage_edit_battery).setText("999")
        field(dialog, R.string.volt_garage_edit_ac).setText("7")
        ok(dialog)
        assertTrue(dialog.isShowing)
        assertNotNull(field(dialog, R.string.volt_garage_edit_battery).error)
        assertNull(field(dialog, R.string.volt_garage_edit_ac).error)
        assertEquals(car.battery, VoltGarage.selected(app)!!.battery)

        field(dialog, R.string.volt_garage_edit_battery).setText("45")
        ok(dialog)
        assertFalse(dialog.isShowing)
        assertEquals(45.0, VoltGarage.selected(app)!!.battery!!.usableKwh!!.value, 0.0)
    }

    private val diesel = GarageVehicle(
        id = "d",
        name = "Diesel",
        powertrain = Powertrain.DIESEL,
        fuel = FuelSpec(FuelType.DIESEL),
    )

    private fun refuel(form: AlertDialog, liters: String): AlertDialog {
        val filled = app.getString(R.string.volt_fuel_filled)
        views(form.window!!.decorView).first { it is Button && it.text == filled }.performClick()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        field(dialog, R.string.volt_fuel_filled_liters).setText(liters)
        ok(dialog)
        return dialog
    }

    @Test
    fun aFullTankSetsTheLevelOfTheFormBelow() {
        val form = edit(diesel)
        field(form, R.string.volt_fuel_level).setText("8")
        field(form, R.string.volt_fuel_tank).setText("50")
        assertFalse(refuel(form, "").isShowing)
        assertEquals("50", field(form, R.string.volt_fuel_level).text.toString())
        ok(form)
        assertEquals(50.0, VoltFuel.level(app)!!.value, 0.0)
        assertEquals(50.0, VoltGarage.selected(app)!!.fuel!!.tankLiters!!.value, 0.0)
    }

    @Test
    fun aFullTankWithNoFigureAtAllSaysWhatIsMissing() {
        val form = edit(diesel)
        val dialog = refuel(form, "")
        assertTrue(dialog.isShowing)
        assertNotNull(field(dialog, R.string.volt_fuel_filled_liters).error)
        field(form, R.string.volt_fuel_level).setText("8")
        field(dialog, R.string.volt_fuel_filled_liters).setText("30,5")
        ok(dialog)
        assertFalse(dialog.isShowing)
        assertEquals(38.5, VoltFuel.level(app)!!.value, 0.0)
    }

    @Test
    fun thePricesOpenOverTheFormAndLeaveItOpen() {
        val form = edit(car)
        field(form, R.string.volt_garage_edit_battery).setText("44,5")
        form.getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
        val prices = ShadowDialog.getLatestDialog() as AlertDialog
        assertNotSame(form, prices)
        ok(prices)
        assertTrue(form.isShowing)
        assertEquals("44,5", field(form, R.string.volt_garage_edit_battery).text.toString())
    }

    @Test
    fun theFormsComeBackWhenThePhoneGoesDark() {
        VoltGarage.update(app) { it.put(car) }
        val screen = Robolectric.buildActivity(VoltTurnedFormTest.Screen::class.java).setup()
        screen.get().supportFragmentManager.beginTransaction()
            .add(android.R.id.content, VoltGarageFragment()).commitNow()
        val garage = { screen.get().supportFragmentManager.fragments.single() as VoltGarageFragment }
        garage().askManual().findViewById<EditText>(R.id.volt_garage_manual_battery).setText("51,5")
        screen.recreate()
        var dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(dialog.isShowing)
        assertEquals("51,5", dialog.findViewById<EditText>(R.id.volt_garage_manual_battery)!!.text.toString())
        dialog.dismiss()

        garage().requireView().findViewById<Button>(R.id.volt_garage_edit).performClick()
        dialog = ShadowDialog.getLatestDialog() as AlertDialog
        field(dialog, R.string.volt_garage_edit_name).setText("La bleue")
        screen.recreate()
        val back = ShadowDialog.getLatestDialog() as AlertDialog
        assertNotSame(dialog, back)
        ok(back)
        assertEquals("La bleue", VoltGarage.selected(app)!!.name)
    }

    /** The screen stays when the phone is turned, so its forms do too. */
    @Test
    @Suppress("DEPRECATION")
    fun turningThePhoneKeepsTheGarageScreen() {
        val info = app.packageManager.getActivityInfo(ComponentName(app, VoltGarageActivity::class.java), 0)
        val turned = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE
        assertEquals(turned, info.configChanges and turned)
    }
}
