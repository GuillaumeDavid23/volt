package fr.hexoria.volt.app

import android.app.Application
import app.organicmaps.routing.RoutingPlanViewModel
import com.google.android.material.bottomsheet.BottomSheetBehavior
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltPlanningSheetStateTest {
    @Test
    fun theNextPlanningStartsFolded() {
        val model = RoutingPlanViewModel()
        model.setShowRoutingBottomSheet(true)
        model.setBottomSheetState(BottomSheetBehavior.STATE_EXPANDED)
        // Shown again after a search or a rotation: as it was.
        model.setShowRoutingBottomSheet(true)
        assertEquals(BottomSheetBehavior.STATE_EXPANDED, model.bottomSheetState)
        model.setShowRoutingBottomSheet(false)
        assertEquals(BottomSheetBehavior.STATE_COLLAPSED, model.bottomSheetState)
    }
}
