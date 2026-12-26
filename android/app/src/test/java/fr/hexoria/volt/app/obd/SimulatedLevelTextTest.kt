package fr.hexoria.volt.app.obd

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.obd.SimulatedElm327
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Navigation uses a simulated level without approval, by design: the laboratories must not say the contrary. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class SimulatedLevelTextTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
    }

    @After
    fun tearDown() {
        simulate(false)
        VoltGarage.resetForTests()
    }

    private fun simulate(on: Boolean) = VoltSetup.saveSimulation(app, on, SimulatedElm327.Scenario.NORMAL)

    private fun texts(root: View): List<String> = when (root) {
        is ViewGroup -> (0 until root.childCount).flatMap { texts(root.getChildAt(it)) }
        is TextView -> listOf(root.text.toString())
        else -> emptyList()
    }

    private fun shown(fragment: Fragment): String {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val activity = controller.setup().get()
        val container = FrameLayout(activity).apply { id = View.generateViewId() }
        activity.setContentView(container)
        activity.supportFragmentManager.beginTransaction().add(container.id, fragment).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        return texts(container).joinToString("\n").also { controller.pause().stop().destroy() }
    }

    private fun check(notUsed: Int, screen: () -> Fragment) {
        simulate(true)
        val simulated = shown(screen())
        assertTrue(simulated, app.getString(R.string.volt_obd_simulated_used) in simulated)
        assertFalse(app.getString(notUsed) in simulated)

        simulate(false)
        val real = shown(screen())
        assertTrue(real, app.getString(notUsed) in real)
        assertFalse(app.getString(R.string.volt_obd_simulated_used) in real)
    }

    @Test
    fun theObdLaboratory() = check(R.string.volt_obd_not_approved) { ObdLabFragment() }

    @Test
    fun theEnergyLaboratory() = check(R.string.volt_energy_lab_not_approved) { EnergyLabFragment() }
}
