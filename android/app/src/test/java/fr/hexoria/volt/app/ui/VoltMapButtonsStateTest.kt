package fr.hexoria.volt.app.ui

import android.app.Application
import android.os.Parcelable
import android.util.SparseArray
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Campaign 3: a process death during guidance saves the navigation map buttons, and the relaunch restores
 * them into the regular layout, whose home bar reuses the ids btn_search and btn_bookmarks with plain views.
 * A Material button's saved state there crashed MwmActivity.onStart ("Wrong state class").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltMapButtonsStateTest {
    private fun inflate(layout: Int): View {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup().get()
        return LayoutInflater.from(a).inflate(layout, null)
    }

    private fun View.saved() = SparseArray<Parcelable>().also { saveHierarchyState(it) }

    @Test
    fun navigationButtonsRestoreIntoTheHomeBar() {
        val navigation = inflate(R.layout.map_buttons_layout_navigation)
        assertNotNull(navigation.findViewById(R.id.btn_search))
        assertNotNull(navigation.findViewById(R.id.btn_bookmarks))
        val regular = inflate(R.layout.map_buttons_layout_regular)
        assertNotNull(regular.findViewById(R.id.volt_home_bar))
        regular.restoreHierarchyState(navigation.saved())
    }

    @Test
    fun homeBarRestoresIntoTheNavigationButtons() {
        inflate(R.layout.map_buttons_layout_navigation).restoreHierarchyState(
            inflate(R.layout.map_buttons_layout_regular).saved(),
        )
    }
}
