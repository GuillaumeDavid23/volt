package fr.hexoria.volt.app

import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.SwitchCompat
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingOptions
import app.organicmaps.sdk.util.Config
import fr.hexoria.volt.app.VoltRouteAvoids.Avoid
import fr.hexoria.volt.ev.routing.AvoidAreasFile
import fr.hexoria.volt.ev.routing.VehicleSize
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config as RoboConfig

/** Paris, the big cities and the small roads in the route options of the car. */
@RunWith(RobolectricTestRunner::class)
@RoboConfig(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltRouteAvoidsTest {
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val routing = mock(RoutingController::class.java)
    private var minorRoads = false
    private lateinit var root: View

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        mockStatic(Framework::class.java).also { mocks += it }
            .`when`<String> { Framework.nativeGetWritableDir() }.thenReturn(app.filesDir.path)
        mocks += mockStatic(RoutingOptions::class.java)
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        val config = mockStatic(Config::class.java).also { mocks += it }
        config.`when`<Boolean> { Config.isVoltAvoidMinorRoads() }.thenAnswer { minorRoads }
        config.`when`<Unit> { Config.setVoltAvoidMinorRoads(anyBoolean()) }
            .thenAnswer {
                minorRoads = it.getArgument(0)
                null
            }
        val themed = ContextThemeWrapper(app, R.style.MwmTheme)
        root = LayoutInflater.from(themed).inflate(R.layout.fragment_driving_options, null)
        VoltRouteAvoids.takeChanged()
    }

    @After
    fun tearDown() = mocks.forEach { it.close() }

    private fun switch(avoid: Avoid) = root.findViewById<SwitchCompat>(avoid.button)

    @Test
    fun eachSwitchIsKeptAndTheDriversAreasStayTheirs() {
        VoltAvoidAreas.addCircle(48.0, 2.0, 1000.0, "Travaux", strict = true, expiresAtMs = null)
        VoltRouteAvoids.bind(root, Router.Vehicle)
        Avoid.entries.forEach { switch(it).isChecked = true }
        assertEquals(Avoid.entries.toSet(), VoltRouteAvoids.current())
        // The ready-made areas never show among the driver's, and a change of theirs keeps the switches.
        val own = VoltAvoidAreas.list().single()
        assertEquals("Travaux", own.name)
        VoltAvoidAreas.remove(own.id)
        assertEquals(Avoid.entries.toSet(), VoltRouteAvoids.current())
        switch(Avoid.BIG_CITIES).isChecked = false
        assertEquals(setOf(Avoid.MINOR_ROADS, Avoid.PARIS), VoltRouteAvoids.current())
    }

    @Test
    fun theRouteIsBuiltAgainOnceOnLeavingAndOnlyForARealChange() {
        VoltRouteAvoids.bind(root, Router.Vehicle)
        assertFalse(VoltRouteAvoids.takeChanged())
        val key = VoltRouteAvoids.routingKey()
        switch(Avoid.PARIS).isChecked = true
        verify(routing, never()).onRoutingOptionsChanged()
        assertNotEquals(key, VoltRouteAvoids.routingKey())
        assertTrue(VoltRouteAvoids.takeChanged())
        assertFalse(VoltRouteAvoids.takeChanged())
        switch(Avoid.PARIS).isChecked = false
        switch(Avoid.PARIS).isChecked = true
        assertFalse(VoltRouteAvoids.takeChanged())
    }

    @Test
    fun onFootTheyAreNotOffered() {
        VoltRouteAvoids.bind(root, Router.Pedestrian)
        Avoid.entries.forEach { assertEquals(View.GONE, (switch(it).parent as View).visibility) }
    }

    /** The badge of the route panel is read when the app starts: it closed at once on such a phone. */
    @Test
    fun anUnreadableFileNeverStopsTheApp() {
        val file = File(RuntimeEnvironment.getApplication().filesDir, AvoidAreasFile.FILE_NAME)
        Files.createSymbolicLink(file.toPath(), Paths.get("/proc/self/mem"))
        assertEquals(0, VoltRouteAvoids.countWithRoads(Router.Vehicle))
        assertEquals(VehicleSize(), VoltVehicleSize.loadLegacy())
        VoltRouteAvoids.set(Avoid.PARIS, true)
        assertEquals(setOf(Avoid.PARIS), VoltRouteAvoids.current())
    }

    @Test
    fun aSwitchThatCannotBeSavedGoesBack() {
        val dir = RuntimeEnvironment.getApplication().filesDir
        dir.deleteRecursively()
        VoltRouteAvoids.bind(root, Router.Vehicle)
        switch(Avoid.PARIS).isChecked = true
        assertFalse(switch(Avoid.PARIS).isChecked)
        assertNull(VoltAvoidAreas.addCircle(48.0, 2.0, 1000.0, "Travaux", strict = true, expiresAtMs = null))
        assertFalse(VoltRouteAvoids.takeChanged())
    }
}
