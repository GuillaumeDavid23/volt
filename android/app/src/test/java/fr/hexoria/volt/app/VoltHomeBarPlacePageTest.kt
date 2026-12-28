package fr.hexoria.volt.app

import android.app.Application
import android.view.View
import android.widget.FrameLayout
import fr.hexoria.volt.app.ui.home.VoltHomeBar
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** On arrival the page of the destination, shorter than the home bar, left half of « Où va-t-on ? » above it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltHomeBarPlacePageTest {
    private val bar by lazy { FrameLayout(RuntimeEnvironment.getApplication()) }

    @Test
    @Config(qualifiers = "port")
    fun hiddenWhileAPlaceIsOpenAndBackAfter() {
        VoltHomeBar.hideUnderPlacePage(bar, true)
        assertEquals(View.INVISIBLE, bar.visibility)
        VoltHomeBar.hideUnderPlacePage(bar, false)
        assertEquals(View.VISIBLE, bar.visibility)
    }

    @Test
    @Config(qualifiers = "land")
    fun keptBesideThePlaceInLandscape() {
        VoltHomeBar.hideUnderPlacePage(bar, true)
        assertEquals(View.VISIBLE, bar.visibility)
    }
}
