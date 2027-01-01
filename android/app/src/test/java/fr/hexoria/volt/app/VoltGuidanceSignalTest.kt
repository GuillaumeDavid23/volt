package fr.hexoria.volt.app

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.location.Location
import androidx.core.app.NotificationCompat
import app.organicmaps.MwmApplication
import app.organicmaps.routing.NavigationService
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.CarDirection
import app.organicmaps.sdk.routing.JunctionView
import app.organicmaps.sdk.routing.LaneInfo
import app.organicmaps.sdk.routing.PedestrianDirection
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.routing.roadshield.RoadShieldInfo
import app.organicmaps.sdk.util.Distance
import fr.hexoria.volt.ev.nav.GuidanceSignal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** GPS lost, car off the route, notifications refused: what the guidance says, and what goes on without them. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr-rFR",
    // Robolectric gives a body to the native methods, which Mockito can then replace.
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltGuidanceSignalTest {
    private val app get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val routing = mock(RoutingController::class.java)
    private val renderer = Renderer()
    private lateinit var singleton: MockedStatic<RoutingController>
    private lateinit var core: MockedStatic<Framework>

    private class Renderer : NavigationService.NotificationRenderer {
        var ticks = 0
        var built = 0

        private fun any(context: Context) =
            NotificationCompat.Builder(context, NavigationService.CHANNEL_ID).setSmallIcon(1).build()

        override fun buildInitial(context: Context, carExtender: NotificationCompat.Extender?) = any(context)

        override fun buildUpdate(
            context: Context,
            info: RoutingInfo,
            carExtender: NotificationCompat.Extender?,
            force: Boolean,
        ): Notification {
            built++
            return any(context)
        }

        override fun onNavigationUpdate(context: Context, info: RoutingInfo) {
            ticks++
        }

        override fun reset() = Unit
    }

    @Before
    fun setUp() {
        singleton = mockStatic(RoutingController::class.java)
        singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        core = mockStatic(Framework::class.java)
        `when`(routing.isNavigating).thenReturn(true)
        NavigationService.setNotificationRenderer(renderer)
    }

    @After
    fun tearDown() {
        VoltGuidanceSignal.onLocationUpdated(Location("test"))
        NavigationService.setNotificationRenderer(null)
        core.close()
        singleton.close()
    }

    @Test
    fun aLostPositionIsToldThenForgottenAtTheNextFix() {
        val live = info(300.0)
        assertEquals(GuidanceSignal.LIVE, VoltGuidanceSignal.of(live))
        VoltGuidanceSignal.onLocationUpdateTimeout()
        val lost = VoltGuidanceSignal.of(live)
        assertEquals(GuidanceSignal.POSITION_LOST, lost)
        assertEquals("Position perdue", VoltGuidanceSignal.title(app, lost))
        shadowOf(app as Application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        // The distance is the one of the last fix: never repeated as current.
        assertEquals(
            "Dernière indication\u00a0: Tournez à droite, Rue Neuve",
            VoltGuidanceSignal.hint(app, lost, live),
        )
        val onFoot = info(300.0, CarDirection.NoTurn)
        assertEquals("Dernière indication\u00a0: Rue Neuve", VoltGuidanceSignal.hint(app, lost, onFoot))
        VoltGuidanceSignal.onLocationUpdated(Location("test"))
        assertEquals(GuidanceSignal.LIVE, VoltGuidanceSignal.of(live))
    }

    @Test
    fun offTheRouteIsNeverStraightOn() {
        val left = offRoute()
        core.`when`<Boolean> { Framework.nativeIsRouteBuilding() }.thenReturn(true)
        assertEquals(GuidanceSignal.RECALCULATING, VoltGuidanceSignal.of(left))
        core.`when`<Boolean> { Framework.nativeIsRouteBuilding() }.thenReturn(false)
        assertEquals(GuidanceSignal.OFF_ROUTE, VoltGuidanceSignal.of(left))
        assertEquals("Hors itinéraire", VoltGuidanceSignal.title(app, GuidanceSignal.OFF_ROUTE))
    }

    @Test
    fun theGuidanceTickDoesNotNeedTheRightToNotify() {
        val live = info(300.0)
        core.`when`<RoutingInfo?> { Framework.nativeGetRouteFollowingInfo() }.thenReturn(live)
        val service = Robolectric.buildService(NavigationService::class.java).get()
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java))

        shadowOf(app as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        service.onLocationUpdated(Location("test"))
        assertEquals("alerts, traffic and stops being added go on", 1, renderer.ticks)
        assertEquals(0, renderer.built)
        assertEquals(0, shown.size())

        shadowOf(app as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        service.onLocationUpdated(Location("test"))
        assertEquals(2, renderer.ticks)
        assertEquals(1, shown.size())
        // The position is lost: the notification says so without waiting for a fix, and nothing is judged on it.
        service.onLocationUpdateTimeout()
        assertEquals(2, renderer.built)
        assertEquals(2, renderer.ticks)
    }

    @Test
    fun theSignalFollowsTheGuidance() {
        VoltGuidanceSignal.init(app)
        val listener = org.mockito.ArgumentCaptor.forClass(RoutingController.NavigationStateListener::class.java)
        verify(routing).addNavigationStateListener(listener.capture() ?: RoutingController.NavigationStateListener {})
        listener.value.onNavigationStateChanged(true)
        verify(app.locationHelper).addListener(VoltGuidanceSignal)
        VoltGuidanceSignal.onLocationDisabled()
        assertTrue(VoltGuidanceSignal.positionLost)
        listener.value.onNavigationStateChanged(false)
        assertFalse(VoltGuidanceSignal.positionLost)
    }

    /** In a tunnel the phone gives the network's position: not the car's, and « Position perdue » is said. */
    @Test
    fun onlyTheGuidanceRefusesAVaguePosition() {
        fun at(accuracyM: Float) = Location("test").apply { accuracy = accuracyM }
        assertTrue(VoltGuidanceSignal.usable(at(5f)))
        assertFalse(VoltGuidanceSignal.usable(at(800f)))
        `when`(routing.isNavigating).thenReturn(false)
        assertTrue(VoltGuidanceSignal.usable(at(800f)))
    }

    /** Only the approximate position is allowed: no precise one will come, and the driver is told what to do. */
    @Test
    fun theApproximatePositionAloneIsToldWithWhatToDo() {
        shadowOf(app as Application).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertEquals(
            "Autorisez la position précise pour être guidé",
            VoltGuidanceSignal.hint(app, GuidanceSignal.POSITION_LOST, info(300.0)),
        )
    }

    companion object {
        @Suppress("LongParameterList")
        fun info(
            turnM: Double,
            direction: CarDirection = CarDirection.TurnRight,
            street: String = "Rue Neuve",
            shields: RoadShieldInfo? = null,
            lanes: Array<LaneInfo>? = null,
            junction: JunctionView? = null,
        ) = RoutingInfo::class.java.declaredConstructors.single { it.parameterCount == ARGS }
            .apply { isAccessible = true }.newInstance(
                Distance(12.0, "12", Distance.Units.Kilometers.ordinal.toByte()),
                Distance(turnM, turnM.toInt().toString(), Distance.Units.Meters.ordinal.toByte()),
                "",
                street,
                shields,
                "",
                null,
                10.0,
                direction,
                CarDirection.NoTurn,
                PedestrianDirection.values()[0],
                0,
                600,
                lanes,
                13.0,
                false,
                false,
                junction,
            ) as RoutingInfo

        /** What the router gives once the car left the route: no maneuver, no distance to it. */
        fun offRoute() = info(-1.0, CarDirection.NoTurn, "")

        private const val ARGS = 18
    }
}
