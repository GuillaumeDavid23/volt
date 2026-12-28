package fr.hexoria.volt.app

import android.app.Application
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.GarageVehicle
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Seen on the emulator, 14 km before the charger: « 7 % » at the charger became « 17 % », the figure of the plan, as
 * soon as the level of the battery was lost.
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltLostLevelTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val routing = mock(RoutingController::class.java)
    private val mocks = mutableListOf<MockedStatic<*>>()
    private lateinit var core: MockedStatic<Framework>

    private class Car : BaseVehicleDataProvider() {
        override fun start() = Unit

        override fun stop() = Unit

        fun read(soc: Double, atMs: Long, untilMs: Long?) = publish(
            ConnectionState.CONNECTED,
            BatteryState(
                soc,
                atMs,
                DataOrigin.ESTIMATED,
                source = TelemetrySource.ESTIMATE,
                validUntilMs = untilMs,
                trust = DataTrust.ESTIMATED,
            ),
        )
    }

    private val car = Car()

    @Before
    fun setUp() {
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        core = mockStatic(Framework::class.java).also { mocks += it }
        `when`(routing.isNavigating).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        VoltGarage.resetForTests()
        VoltGarage.update(app) { it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)) }
        VoltVehicle.use(car)
        val station = ChargingStation("a", "Borne A", 49.0, 2.0, 150.0, setOf(Connector.CCS), source = "test")
        val planned = ChargeStop(StationOnRoute(station, 150.0, 0.0), 17.0, 60.0, 1200.0)
        VoltAutoStops.put(49.0, 2.0, VoltAutoStops.Entry("a", planned, 1))
        points(charger = true)
    }

    @After
    fun tearDown() {
        VoltAutoStops.clear()
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
        mocks.asReversed().forEach { it.close() }
    }

    private fun points(charger: Boolean) {
        val stop = RouteMarkData("⚡ Borne A", "", RouteMarkType.Intermediate, 0, true, false, false, 49.0, 2.0)
        core.`when`<Array<RouteMarkData>> { Framework.nativeGetRoutePoints() }
            .thenReturn(if (charger) arrayOf(stop) else emptyArray())
    }

    private fun read(lost: Boolean) {
        val now = System.currentTimeMillis()
        car.read(17.0, now, if (lost) now - 1 else null)
    }

    private fun panel() = VoltNavTrip.panel(app, VoltGuidanceSignalTest.info(300.0))!!

    @Test
    fun theFiguresOfThePlanNeverComeBackOnceTheLevelIsLost() {
        read(lost = false)
        assertEquals("17\u00A0%", panel().socNow)
        assertFalse(panel().levelLost)
        assertEquals("the plan, as nothing better is known here", "17\u00A0%", panel().nextCellValue)

        assertFalse(VoltCarTripPlan(app).levelLost(VoltGuidanceSignalTest.info(300.0)))

        read(lost = true)
        assertTrue(VoltCarTripPlan(app).levelLost(VoltGuidanceSignalTest.info(300.0)))
        val lost = panel()
        assertTrue(lost.levelLost)
        assertFalse("${lost.nextCellValue}", lost.nextCellValue.orEmpty().contains('%'))
        assertNull(lost.socDest)
        assertFalse("${lost.stepLine}", lost.stepLine.orEmpty().contains('%'))
        val said = VoltNavTrip.notificationLines(app, lost)
        assertEquals("Niveau de batterie inconnu", said.first())
        assertFalse("$said", said.any { it.contains('%') })
        // The car's screens read the same summary.
        assertNull(VoltNavTrip.summary(app, VoltGuidanceSignalTest.info(300.0))!!.next!!.plannedArrivalSocPercent)
    }

    /** Emulator, 28/12: 0 % at the charger 145 km ahead, and still 12 % at the destination. */
    @Test
    fun aChargerOutOfReachPromisesNoArrival() {
        read(lost = false)
        VoltEnRouteCharge.arrivalAfterCharges = 12.0
        try {
            assertEquals("12\u00A0%", panel().socDest)
            assertFalse(VoltCarTripPlan(app).chargeOutOfReach())
            VoltEnRouteCharge.arrivalAfterCharges = -30.0
            assertNull(panel().socDest)
            assertEquals("Recharge nécessaire avant l'arrivée", panel().trioDestLabel)
            assertNull("nor in the car", VoltCarTripPlan(app).arrivalAfterCharges())
            assertTrue("which says it too", VoltCarTripPlan(app).chargeOutOfReach())
        } finally {
            VoltEnRouteCharge.arrivalAfterCharges = null
        }
    }

    @Test
    fun itIsSaidOnThePanelWithAndWithoutAStop() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(R.style.MwmTheme)
        val root = LayoutInflater.from(activity).inflate(R.layout.layout_nav_bottom, null)
        fun text(id: Int) = root.findViewById<TextView>(id).text.toString()
        read(lost = true)
        VoltNavPanelView.bind(root, panel())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.volt_nav_cell_now).visibility)
        assertEquals("Niveau de batterie inconnu", text(R.id.volt_nav_cell_now_label))
        points(charger = false)
        VoltNavPanelView.bind(root, panel())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.volt_nav_battery).visibility)
        assertEquals("Niveau de batterie inconnu", text(R.id.volt_nav_battery_text))
    }
}
