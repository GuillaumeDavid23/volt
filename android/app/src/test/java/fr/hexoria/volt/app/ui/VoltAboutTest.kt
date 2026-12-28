package fr.hexoria.volt.app.ui

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "fr")
class VoltAboutTest {
    /** The licences of the data behind the tolls ask for it (ODbL, ODC-By, Licence Ouverte). */
    @Test
    fun theSourcesOfTheTollsAreNamed() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.MwmTheme)
        val screen = LayoutInflater.from(context).inflate(R.layout.volt_screen_about, null)
        val tolls = screen.findViewById<TextView>(R.id.volt_about_tolls).text
        val sources = listOf("Sanef", "Cofiroute", "APRR", "Journal officiel", "data.gouv.fr", "OpenStreetMap", "ODbL")
        sources.forEach { assertTrue(it, it in tolls) }
    }
}
