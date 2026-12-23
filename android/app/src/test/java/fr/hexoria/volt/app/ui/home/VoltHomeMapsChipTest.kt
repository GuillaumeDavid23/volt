package fr.hexoria.volt.app.ui.home

import android.app.Activity
import android.app.Application
import app.organicmaps.R
import fr.hexoria.volt.app.maps.VoltNearbyMapsActivity
import fr.hexoria.volt.ev.packs.OfflineStatus
import fr.hexoria.volt.ev.packs.OfflineView
import fr.hexoria.volt.ev.packs.SearchPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltHomeMapsChipTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).get()

    private fun chip(status: OfflineStatus?, search: SearchPart = SearchPart.CHECKING) =
        VoltHomeBar.unfinishedDownload(activity, status?.let { OfflineView(it, 0, 0, 1, 1, search) })

    @Test
    fun aDownloadCutShortStaysOneTapAway() {
        for (status in listOf(OfflineStatus.PAUSED, OfflineStatus.INTERRUPTED, OfflineStatus.REFUSED)) {
            assertEquals(activity.getString(R.string.volt_home_maps_left), chip(status)?.subtitle)
        }
        assertEquals(activity.getString(R.string.volt_home_maps_running), chip(OfflineStatus.RUNNING)?.subtitle)
        chip(OfflineStatus.INTERRUPTED)?.onClick?.invoke()
        val opened = shadowOf(activity).nextStartedActivity.component?.className
        assertEquals(VoltNearbyMapsActivity::class.java.name, opened)
    }

    @Test
    fun theDetailedSearchHeldUpStaysOneTapAwayOnceTheMapsAreThere() {
        for (search in listOf(SearchPart.UNREACHABLE, SearchPart.WAITING_WIFI, SearchPart.NO_SPACE)) {
            val chip = chip(OfflineStatus.MAPS_READY, search)
            assertEquals(activity.getString(R.string.volt_home_maps_search), chip?.subtitle)
        }
    }

    @Test
    fun usableMapsAskForNothing() {
        for (status in listOf(null, OfflineStatus.READY, OfflineStatus.MAPS_READY)) assertNull(chip(status))
        // Not invited, or no search file for the region: nothing to finish.
        for (search in listOf(SearchPart.DENIED, SearchPart.NONE)) assertNull(chip(OfflineStatus.READY, search))
    }
}
