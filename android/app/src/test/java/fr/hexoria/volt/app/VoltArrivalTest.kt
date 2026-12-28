package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.api.RequestType
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.display.DisplayManager
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.home.VoltPlaceShortcuts
import fr.hexoria.volt.ev.places.PlaceShortcut
import fr.hexoria.volt.ev.places.ShortcutKind
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    qualifiers = "fr",
    shadows = [VoltArrivalTest.Core::class, VoltArrivalTest.Pin::class],
)
class VoltArrivalTest {
    /** Whether the arrival opens the place page of the destination. */
    private fun opensThePlace(inCar: Boolean): Boolean {
        val display = mock(DisplayManager::class.java)
        `when`(display.isCarDisplayUsed).thenReturn(inCar)
        val app = mock(MwmApplication::class.java)
        `when`(app.displayManager).thenReturn(display)
        val context = mock(Context::class.java)
        `when`(context.applicationContext).thenReturn(app)
        val routing = mock(RoutingController::class.java)
        `when`(routing.endPoint).thenReturn(MapObject.createMapObject(MapObject.POI, "Dole", "", 47.09, 5.49))
        mockStatic(RoutingController::class.java).use { controller ->
            controller.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
            Core.opened = 0
            VoltArrival.onRouteFinished(context)
            ShadowLooper.idleMainLooper()
        }
        return Core.opened == 1
    }

    @Test
    fun theDestinationStaysOnThePhone() = assertEquals(true, opensThePlace(inCar = false))

    @Test
    fun theCarIsNotSentBackToTheTripJustFinished() = assertEquals(false, opensThePlace(inCar = true))

    @Test
    fun homeIsNamedHomeWhateverNameWasKept() {
        val home = PlaceShortcut(ShortcutKind.HOME, "Position du 01/01/2026", 47.09, 5.49)
        val target = VoltPlaceShortcuts.destination(RuntimeEnvironment.getApplication(), home)
        assertEquals("Domicile", target.title)
        assertEquals(47.09, target.lat, 0.0)
    }

    @Suppress("FunctionOnlyReturningConstant", "UnusedParameter") // mirrors the native signatures
    @Implements(Framework::class)
    object Core {
        var opened = 0

        @JvmStatic
        @Implementation
        fun nativeParseAndSetApiUrl(url: String): Int = RequestType.MAP
    }

    @Implements(Map::class)
    object Pin {
        @JvmStatic
        @Implementation
        fun executeMapApiRequest() {
            Core.opened++
        }
    }
}
