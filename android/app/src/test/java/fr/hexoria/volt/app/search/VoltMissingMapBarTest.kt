package fr.hexoria.volt.app.search

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import androidx.core.view.isVisible
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr")
class VoltMissingMapBarTest {
    private val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.MwmTheme)

    // The app theme is Material Components: a Material 3 colour role made the search screen fail to inflate.
    @Test
    fun theSearchScreenInflatesWithTheBarInTheAppTheme() {
        val root = LayoutInflater.from(context).inflate(R.layout.fragment_search, null)
        val bar = root.findViewById<VoltMissingMapBar>(R.id.volt_missing_map)
        assertNotNull(bar)
        assertFalse(bar.isVisible)
    }

    @Test
    @Config(qualifiers = "fr-night")
    fun theNightThemeInflatesTheBarToo() {
        assertFalse(VoltMissingMapBar(context).isVisible)
    }
}
