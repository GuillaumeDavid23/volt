package fr.hexoria.volt.app

import android.app.Application
import android.os.Looper
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.nav.MapBox
import fr.hexoria.volt.ev.nav.RestArea
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The line of the guidance panel, with a map of our own: the engine's reading is tested in routing_tests. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr-rFR")
class VoltRestAreasTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val realWorker = VoltRestAreas.worker
    private val realRead = VoltRestAreas.read
    private val asked = mutableListOf<MapBox>()
    private val waiting = mutableListOf<Runnable>()
    private val map = mutableListOf(at(30.0, "Aire du Test"), at(120.0, "Aire du Lac", services = true))

    private fun latAt(km: Double) = 45.0 + km / 111.195

    private fun at(km: Double, name: String?, services: Boolean = false) = RestArea(latAt(km), 2.0015, services, name)

    private fun motorway() =
        RouteCorridor((0..2000).map { RoutePoint(latAt(it / 10.0), 2.0, it * 100.0, it * 360.0 / 130.0) })

    @Before
    fun setUp() {
        VoltRestAreas.reset()
        VoltRestAreas.worker = Executor { waiting += it }
        VoltRestAreas.read = { box ->
            asked += box
            map.filter { it.lat in box.south..box.north && it.lon in box.west..box.east }
        }
    }

    @After
    fun tearDown() {
        VoltRestAreas.reset()
        VoltRestAreas.worker = realWorker
        VoltRestAreas.read = realRead
    }

    private fun finishReading() {
        waiting.toList().also { waiting.clear() }.forEach { it.run() }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun lineAt(route: RouteCorridor, km: Double): String? {
        VoltRestAreas.line(context, route, route.lengthKm - km)
        finishReading()
        return VoltRestAreas.line(context, route, route.lengthKm - km)
    }

    @Test
    fun theNextAreaIsReadOnTheWayAndDropsAtItsExit() {
        val route = motorway()
        assertNull(VoltRestAreas.line(context, route, route.lengthKm))
        assertTrue("nothing read on the main thread", asked.isEmpty())
        assertNull(lineAt(route, 0.0))
        assertEquals("Aire du Test · 9\u00A0km", lineAt(route, 20.0))
        assertNull(lineAt(route, 29.6))
        assertEquals("Aire du Lac · Aire de services · 9\u00A0km", lineAt(route, 110.0))
        assertNull(lineAt(route, 199.0))
    }

    @Test
    fun aStretchIsReadOnce() {
        val route = motorway()
        for (km in 0..199) lineAt(route, km.toDouble())
        // 200 km in boxes of 5 km, plus one per stretch where two of them meet.
        assertTrue("${asked.size}", asked.size in 40..60)
    }

    @Test
    fun whatWasReadForAnOldRouteIsDropped() {
        val old = motorway()
        VoltRestAreas.line(context, old, old.lengthKm - 20.0)
        val reading = waiting.toList().also { waiting.clear() }
        map.clear()
        val new = motorway()
        VoltRestAreas.line(context, new, new.lengthKm - 20.0)
        map += at(30.0, "old map")
        reading.forEach { it.run() }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(VoltRestAreas.line(context, new, new.lengthKm - 20.0))
    }

    @Test
    fun offNothingIsRead() {
        PreferenceManager.getDefaultSharedPreferences(context).edit().putBoolean(VoltRestAreas.KEY_ON, false).commit()
        assertNull(lineAt(motorway(), 20.0))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun anAreaWithoutANameIsSaidByItsKind() {
        assertEquals("Aire de repos · 1\u00A0km", VoltRestAreas.text(context, at(0.0, null), 0.2))
        assertEquals("Aire de services · 8\u00A0km", VoltRestAreas.text(context, at(0.0, null, services = true), 8.1))
    }
}
