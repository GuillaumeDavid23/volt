package fr.hexoria.volt.app.ui

import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import com.google.android.material.chip.Chip
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltMealBreak
import fr.hexoria.volt.ev.ChargerSummary.PowerClass
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ArrivalMargin
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargeStrategy
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.OnSiteCharge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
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

/** The price and charging forms opened from the map, whose screen is made again when the phone is turned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltTurnedFormTest {
    /** Themed before its views, also when it is made again. */
    class Screen : AppCompatActivity() {
        override fun onCreate(savedInstanceState: android.os.Bundle?) {
            setTheme(R.style.MwmTheme)
            super.onCreate(savedInstanceState)
        }
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val car = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
        .copy(chargeChoice = ChargeChoicePrefs(preferredNetworks = setOf("Ionity", "Fastned")))

    @Before
    fun setUp() {
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(car) }
    }

    @After
    fun tearDown() = VoltGarage.resetForTests()

    private fun dialog() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun views(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (i in 0 until root.childCount) yieldAll(views(root.getChildAt(i)))
    }

    private fun price(label: Int): EditText {
        val all = views(dialog().window!!.decorView).toList()
        val at = all.indexOfFirst { it is TextView && it.text.startsWith(app.getString(label)) }
        return all.drop(at + 1).first { it is EditText } as EditText
    }

    private fun ok() {
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun thePricesTypedComeBackOnTheTurnedScreen() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        var saved = 0
        VoltTariffsDialog.show(screen.get(), car) { saved++ }
        val first = dialog()
        price(R.string.volt_tariff_home).setText("0.31")

        // Twice: a form that came back is kept too.
        repeat(2) { screen.recreate() }
        assertFalse(first.isShowing)
        assertNotSame(first, dialog())
        assertEquals("0.31", price(R.string.volt_tariff_home).text.toString())
        ok()
        assertEquals(1, saved)
        assertEquals(0.31, VoltGarage.selected(app)!!.tariffs.homeEurPerKwh!!.value, 0.0)

        val last = dialog()
        screen.recreate()
        assertSame("closed: it does not come back", last, dialog())
    }

    @Test
    fun theChargingChoicesComeBackToo() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        VoltChargeChoiceDialog.show(screen.get(), car)
        val other = ChargeStrategy.entries.last()
        (views(dialog().window!!.decorView).first { it is Spinner } as Spinner).setSelection(other.ordinal)
        val networks = views(dialog().window!!.decorView).first { it.tag is VoltTurnedForm.Held }
        (networks.tag as VoltTurnedForm.Held).value = "Fastned"

        screen.recreate()
        ok()
        val choice = VoltGarage.selected(app)!!.chargeChoice
        assertEquals(other, choice.strategy)
        assertEquals(setOf("Fastned"), choice.preferredNetworks)
    }

    /** The plugs come from the car, the rest is a wish; what is ticked survives a turn of the phone. */
    @Test
    fun thePlugsThePowersAndTheBrandsAreKept() {
        VoltMealBreak.open(app)
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        VoltChargeChoiceDialog.show(screen.get(), car)
        fun chip(value: Any) = views(dialog().window!!.decorView).first { it is Chip && it.tag == value } as Chip
        assertTrue(chip(Connector.CCS).isChecked)
        assertFalse(chip(Connector.CHADEMO).isChecked)
        chip(Connector.CHADEMO).isChecked = true
        chip(Connector.CCS).isChecked = false
        chip(PowerClass.FAST).isChecked = true
        val brands = views(dialog().window!!.decorView).last { it.tag is VoltTurnedForm.Held }
        (brands.tag as VoltTurnedForm.Held).value = "Lidl\nKFC"

        screen.recreate()
        ok()
        val saved = VoltGarage.selected(app)!!
        assertEquals(setOf(Connector.TYPE2, Connector.CHADEMO), saved.battery!!.connectors)
        assertEquals(setOf(PowerClass.FAST), saved.chargeChoice.powers)
        assertEquals(setOf("Lidl", "KFC"), VoltMealBreak.brands)
        VoltMealBreak.brands = emptySet()
    }

    @Test
    fun theRareLimitsOpenOnRequestOrWhenOneIsSet() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        val title = app.getString(R.string.volt_form_advanced)
        fun name() = views(dialog().window!!.decorView).first { it is TextView && it.text == title }
        VoltChargeChoiceDialog.show(screen.get(), car)
        assertFalse(price(R.string.volt_choice_max_price).isShown)
        name().performClick()
        assertTrue(price(R.string.volt_choice_max_price).isShown)
        dialog().dismiss()

        val limited = car.copy(chargeChoice = ChargeChoicePrefs(maxDetourMin = 10.0))
        VoltChargeChoiceDialog.show(screen.get(), limited)
        assertTrue(price(R.string.volt_choice_max_detour).isShown)
        assertFalse(name().isShown)
    }

    /** How long and how strong are asked with a charger there only; what was said of them is kept. */
    @Test
    fun theStayAsksOfTheChargerOnlyWhenThereIsOne() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        VoltStayDialog.show(screen.get(), DestinationStay(charge = OnSiteCharge.NO, kw = 7.4))
        assertTrue(price(R.string.volt_stay_around_km).isShown)
        assertFalse(price(R.string.volt_stay_kw).isShown)
        val yes = views(dialog().window!!.decorView).first { it.tag == OnSiteCharge.YES } as RadioButton
        yes.isChecked = true
        assertTrue(price(R.string.volt_stay_kw).isShown)
        assertTrue(price(R.string.volt_stay_hours).isShown)
        assertEquals("7", price(R.string.volt_stay_kw).text.toString().take(1))
    }

    /** One setting given two ways: a margin writes its level, a level typed shows its margin or « my own ». */
    @Test
    fun theMarginOnArrivalAndItsLevelStayTogether() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        VoltChargeChoiceDialog.show(screen.get(), car)
        fun margin() = views(dialog().window!!.decorView).filterIsInstance<Spinner>().toList()[1]
        fun idle() = shadowOf(Looper.getMainLooper()).idle()
        idle()
        assertEquals("the default is not changed", 0, margin().selectedItemPosition)
        margin().setSelection(1 + ArrivalMargin.SERENE.ordinal)
        idle()
        assertEquals("35", price(R.string.volt_choice_reserve).text.toString())
        price(R.string.volt_choice_reserve).setText("28")
        idle()
        assertEquals(margin().count - 1, margin().selectedItemPosition)
        screen.recreate()
        idle()
        assertEquals("28", price(R.string.volt_choice_reserve).text.toString())
        price(R.string.volt_choice_reserve).setText("22")
        ok()
        val percent = VoltGarage.selected(app)!!.chargeChoice.arrivalReservePercent
        assertEquals(ArrivalMargin.COMFORT, ArrivalMargin.of(percent))
    }
}
