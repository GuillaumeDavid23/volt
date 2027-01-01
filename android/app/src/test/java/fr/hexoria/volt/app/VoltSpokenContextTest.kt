package fr.hexoria.volt.app

import android.app.Application
import app.organicmaps.R
import fr.hexoria.volt.app.voice.spokenContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A French voice reads French alerts, whatever the language of the app. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = Application::class,
    qualifiers = "en-rGB",
    shadows = [VoltNavigationServiceTest.Settings::class],
)
class VoltSpokenContextTest {
    private val app = RuntimeEnvironment.getApplication()

    @After
    fun reset() {
        VoltNavigationServiceTest.Settings.language = ""
    }

    private fun text() = spokenContext(app).getString(R.string.volt_a6_say_risk_none)

    @Test
    fun alertsFollowTheLanguageOfTheVoice() {
        val english = app.getString(R.string.volt_a6_say_risk_none)
        VoltNavigationServiceTest.Settings.language = "fr"
        assertNotEquals(english, text())
        VoltNavigationServiceTest.Settings.language = "de"
        assertEquals(english, text())
    }

    @Test
    fun theSameLanguageKeepsTheContext() {
        assertSame(app, spokenContext(app))
        VoltNavigationServiceTest.Settings.language = "en"
        assertSame(app, spokenContext(app))
    }
}
