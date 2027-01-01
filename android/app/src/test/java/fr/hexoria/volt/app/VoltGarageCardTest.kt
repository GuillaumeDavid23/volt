package fr.hexoria.volt.app

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The cards of « Mes véhicules »: what is asked, what is shown, and what one touch does. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR")
class VoltGarageCardTest {
    private val touched = mutableListOf<String>()
    private val actions = object : VoltGarageCard.Actions {
        override fun use(vehicle: GarageVehicle) {
            touched += "use ${vehicle.id}"
        }
        override fun edit(vehicle: GarageVehicle) {
            touched += "edit ${vehicle.id}"
        }
        override fun prices(vehicle: GarageVehicle) {
            touched += "prices"
        }
        override fun delete(vehicle: GarageVehicle) {
            touched += "delete"
        }
        override fun changeLook() {
            touched += "look"
        }
        override fun levelChanged() {
            touched += "level"
        }
    }
    private val electric = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
    private val petrol = GarageEntries.manualFuel("petrol", "Clio", Powertrain.PETROL, FuelType.SP95_E10, 5.6)
    private lateinit var parent: FrameLayout

    @Before
    fun setUp() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        parent = FrameLayout(controller.setup().get())
    }

    @After
    fun tearDown() {
        VoltSetup.manual.clear()
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
    }

    private fun card(vehicle: GarageVehicle): View {
        VoltGarage.update(parent.context) { it.put(vehicle).select(vehicle.id) }
        return VoltGarageCard(actions).selected(parent, vehicle, others = true)
    }

    private fun texts(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun anUnknownLevelIsAskedAndNoRangeIsShown() {
        val card = card(electric)
        assertTrue(card.findViewById<View>(R.id.volt_garage_enter_level).isShownIn(card))
        assertFalse(card.findViewById<View>(R.id.volt_garage_range).isShownIn(card))
    }

    @Test
    fun aKnownLevelGivesAnApproximateRange() {
        VoltGarage.update(parent.context) { it.put(electric).select(electric.id) }
        VoltSetup.enterManual(parent.context, 62.0)
        val card = VoltGarageCard(actions).selected(parent, electric, others = false)
        assertFalse(card.findViewById<View>(R.id.volt_garage_enter_level).isShownIn(card))
        assertTrue(card.findViewById<TextView>(R.id.volt_garage_range).text.first().isDigit())
    }

    @Test
    fun aPetrolCarShowsItsConsumptionAndNoBattery() {
        val shown = texts(card(petrol)).joinToString("|")
        assertTrue(shown, shown.contains("5,6"))
        assertFalse(shown, shown.contains("kWh"))
    }

    @Test
    fun theOriginOfAFigureIsSaidToAScreenReader() {
        val tiles = card(electric).findViewById<LinearLayout>(R.id.volt_garage_tiles)
        val tile = (tiles.getChildAt(0) as LinearLayout).getChildAt(0)
        assertTrue(
            tile.contentDescription.contains(
                parent.context.getString(VoltGarageFragment.provenanceLabel(electric.battery!!.usableKwh!!.provenance)),
            ),
        )
    }

    @Test
    fun oneTouchChangesTheActiveCar() {
        VoltGarageCard(actions).other(parent, petrol).findViewById<View>(R.id.volt_garage_use).performClick()
        assertEquals(listOf("use petrol"), touched)
    }

    private fun View.isShownIn(root: View): Boolean {
        var v: View? = this
        while (v != null) {
            if (v.visibility != View.VISIBLE) return false
            if (v === root) return true
            v = v.parent as? View
        }
        return true
    }
}
