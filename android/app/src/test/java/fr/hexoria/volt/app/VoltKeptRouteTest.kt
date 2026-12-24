package fr.hexoria.volt.app

import app.organicmaps.sdk.routing.RoutingController
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

/**
 * Campaign 3: « Stop and keep the route », Home, system kill. MwmActivity.onSaveInstanceState ran while the kept route
 * was being rebuilt in planning, and Organic Maps' rule deleted the route points saved during the guidance.
 */
class VoltKeptRouteTest {
    @Test
    fun theKeptRouteIsNotDeletedWhileItIsRebuilt() {
        val routing = mock(RoutingController::class.java)
        mockStatic(RoutingController::class.java).use { singleton ->
            singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
            var saved = 0
            val native = VoltTripResume.saveRoutePointsNow
            val nativePoints = VoltTripResume.routePoints
            VoltTripResume.saveRoutePointsNow = { saved++ }
            VoltTripResume.routePoints = { emptyArray() }
            try {
                keep(routing) { saved }
            } finally {
                VoltTripResume.saveRoutePointsNow = native
                VoltTripResume.routePoints = nativePoints
            }
        }
    }

    private fun keep(routing: RoutingController, saved: () -> Int) {
        run {
            // The back dialog's choice, still guiding: the points are saved as they are.
            `when`(routing.isNavigating).thenReturn(true)
            VoltTripResume.onKeepRoute()
            assertEquals(1, saved())
            clearInvocations(routing)

            // Back in planning, route rebuilding: Home saves the activity, the saved points stay.
            `when`(routing.isNavigating).thenReturn(false)
            `when`(routing.isPlanning).thenReturn(true)
            `when`(routing.isBuilt).thenReturn(false)
            VoltTripResume.saveRoute()
            verify(routing, never()).saveRoute()

            // Rebuilt: Organic Maps' save as usual.
            `when`(routing.isBuilt).thenReturn(true)
            VoltTripResume.saveRoute()
            verify(routing, times(1)).saveRoute()
        }
    }
}
