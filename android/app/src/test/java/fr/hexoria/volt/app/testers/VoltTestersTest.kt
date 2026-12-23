package fr.hexoria.volt.app.testers

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.view.View
import android.widget.CompoundButton
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.update.VoltUpdates
import fr.hexoria.volt.ev.telemetry.ConsentLevel
import fr.hexoria.volt.ev.telemetry.LocationPrecision
import fr.hexoria.volt.ev.testers.Suspension
import fr.hexoria.volt.ev.testers.TesterAccess
import fr.hexoria.volt.ev.testers.TesterClient
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.TesterReply
import fr.hexoria.volt.ev.testers.UserProfile
import fr.hexoria.volt.ev.update.UpdateChannel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltTestersTest {
    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val prefs get() = TelemetryPrefs(app)

    private fun enrol(channel: String = "beta", user: UserProfile? = null) = VoltTesters.save(
        app,
        TesterAccess("d-1", "key-1", TesterProfile("Paul", channel, setOf(7L), emptyList()), user),
    )

    @Test
    fun joiningSharesNothingByItself() {
        // A phone that was set up by hand before: its old consent is not a consent for the programme.
        prefs.consent = prefs.consent.copy(enabled = true, version = 1, location = LocationPrecision.PRECISE)
        prefs.crashReports = true
        enrol()
        assertEquals(emptySet<ConsentLevel>(), prefs.levels)
        assertFalse(prefs.consent.enabled)
        assertFalse(prefs.crashReports)
        assertEquals("d-1", VoltUpdates.prefs(app).login)
        assertEquals("key-1", VoltUpdates.prefs(app).password)
        assertEquals(UpdateChannel.BETA, VoltUpdates.prefs(app).channel)
        assertTrue(VoltTesters.enrolled(app))
    }

    @Test
    fun deletionSaysWhatTheServersReallyHold() {
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        assertEquals(VoltDataDeletion.Case.NONE, VoltDataDeletion.case(activity))
        prefs.deviceToken = "typed by hand"
        assertEquals(VoltDataDeletion.Case.TELEMETRY, VoltDataDeletion.case(activity))
        enrol()
        assertEquals(VoltDataDeletion.Case.TESTER, VoltDataDeletion.case(activity))
        TesterStore(app).accessEnded = true
        assertEquals(VoltDataDeletion.Case.ENDED, VoltDataDeletion.case(activity))
    }

    /** Leaving, erasing the telemetry and deleting the profile are three acts: this one keeps profile and sharing. */
    @Test
    fun aSuspensionIsToldOnceAndTakesNothingFromTheNavigation() {
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        val s = Suspension(1L, "terms", "Raison", null, null)
        val user = UserProfile("u", "Zoé", null, tester = true, telemetry = true, suspension = s)
        enrol(user = user)
        assertEquals(1, nm.size())
        nm.allNotifications.clear()
        app.getSystemService(NotificationManager::class.java).cancelAll()
        VoltSuspension.tell(app, s)
        assertEquals(0, nm.size())
        VoltSuspension.tell(app, s.copy(appeal = "Non", answer = "Si"))
        assertEquals(1, nm.size())
        VoltSuspension.tell(app, null)
        assertEquals(0, nm.size())
        assertTrue(VoltTesters.active(app))
        assertEquals("d-1", VoltUpdates.prefs(app).login) // still opens the maps
    }

    @Test
    fun leavingTheProgrammeKeepsTheProfileAndStopsWhatWasSharedForIt() {
        val user = UserProfile("u-1", "Zoé", null, tester = true, telemetry = true)
        enrol(user = user)
        prefs.setLevels(setOf(ConsentLevel.TECH), 10L, erase = false)
        prefs.choiceSent(10L)
        assertTrue(VoltTesters.tester(app))
        VoltTesters.left(app, answer(tester = false))
        assertFalse(VoltTesters.tester(app))
        assertTrue(VoltTesters.active(app))
        assertEquals(user.copy(tester = false), TesterStore(app).user)
        assertEquals(emptySet<ConsentLevel>(), prefs.levels)
        assertTrue(prefs.choiceMs > 0) // the server is told
    }

    @Test
    fun whatWasSharedBeforeJoiningOutlivesTheProgramme() {
        enrol(user = UserProfile("u-1", "Zoé", null, tester = false, telemetry = true))
        prefs.setLevels(setOf(ConsentLevel.TECH, ConsentLevel.NAV), 10L, erase = false)
        VoltTesters.keep(app, answer(tester = true))
        assertEquals(setOf(ConsentLevel.TECH, ConsentLevel.NAV), prefs.levels)
        prefs.setLevels(setOf(ConsentLevel.TECH, ConsentLevel.ENERGY), 20L, erase = false)
        prefs.setLevels(setOf(ConsentLevel.TECH, ConsentLevel.NAV, ConsentLevel.ENERGY), 30L, erase = false)
        prefs.wifiOnly = true
        VoltTesters.keep(app, answer(tester = true)) // a synchronisation in between changes nothing
        VoltTesters.keep(app, answer(tester = false)) // left on another phone
        assertEquals(setOf(ConsentLevel.TECH), prefs.levels)
        assertTrue(prefs.wifiOnly)
        // Chosen after leaving: nothing to do with the tests any more.
        prefs.setLevels(setOf(ConsentLevel.TECH, ConsentLevel.NAV), 40L, erase = false)
        VoltTesters.keep(app, answer(tester = false))
        assertEquals(setOf(ConsentLevel.TECH, ConsentLevel.NAV), prefs.levels)
    }

    private fun answer(tester: Boolean) =
        mapOf("user_id" to "u-1", "username" to "Zoé", "tester" to tester, "telemetry" to true)

    @Test
    fun aReportNeedsItsOwnAgreementAndAsksAgainWhenItChanges() {
        enrol()
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        val f = VoltReportFragment()
        a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, f).commitNow()
        val v = f.requireView()
        val agree = v.findViewById<CompoundButton>(R.id.volt_report_consent)
        assertFalse(agree.isChecked)
        val chips = v.findViewById<ChipGroup>(R.id.volt_report_categories)
        (chips.getChildAt(0) as Chip).isChecked = true
        val outbox = File(app.filesDir, "testers/outbox")
        fun waiting() = outbox.listFiles().orEmpty().filter { it.name.endsWith(".json") }
        v.findViewById<View>(R.id.volt_report_send).performClick()
        assertTrue(v.findViewById<View>(R.id.volt_report_send).isEnabled) // nothing was started
        assertEquals(app.getString(R.string.volt_testers_report_consent_missing), ShadowToast.getTextOfLatestToast())
        assertEquals(0, waiting().size)

        agree.isChecked = true
        v.findViewById<CompoundButton>(R.id.volt_report_context).isChecked = false
        assertFalse(agree.isChecked)
        agree.isChecked = true
        v.findViewById<View>(R.id.volt_report_send).performClick()
        val end = System.currentTimeMillis() + 5_000
        while (waiting().isEmpty() && System.currentTimeMillis() < end) Thread.sleep(20)
        assertTrue("\"consent\":1" in waiting().single().readText())
        a.pause().stop().destroy()
    }

    @Test
    fun joiningAsksForNoTelemetryToken() {
        prefs.deviceToken = "typed by hand"
        enrol()
        assertEquals("", prefs.deviceToken)
    }

    @Test
    fun eachLevelStandsAlone() {
        enrol()
        prefs.setLevels(setOf(ConsentLevel.ENERGY), 10L, erase = false)
        assertTrue(prefs.consent.enabled)
        assertEquals(LocationPrecision.NONE, prefs.consent.location)
        assertFalse(prefs.crashReports)
        prefs.setLevels(setOf(ConsentLevel.TECH), 20L, erase = false)
        assertTrue(prefs.crashReports)
        assertEquals(20L, prefs.crashReportsSinceMs)
        prefs.setLevels(setOf(ConsentLevel.TECH, ConsentLevel.TRACE), 30L, erase = false)
        assertEquals(20L, prefs.crashReportsSinceMs)
        assertEquals(LocationPrecision.PRECISE, prefs.consent.location)
    }

    @Test
    fun anErasureNotYetSentSurvivesALaterChoice() {
        enrol()
        prefs.setLevels(setOf(ConsentLevel.NAV), 10L, erase = false)
        prefs.choiceSent(10L)
        assertEquals(0L, prefs.choiceMs)
        prefs.setLevels(emptySet(), 20L, erase = true)
        prefs.setLevels(setOf(ConsentLevel.TECH), 30L, erase = false)
        assertTrue(prefs.choice().contains("\"erase\":true"))
        // The answer to an older choice does not hide the newer one.
        prefs.choiceSent(20L)
        assertEquals(30L, prefs.choiceMs)
    }

    @Test
    fun aChoiceMadeForAnOlderTextIsAskedAgain() {
        enrol()
        prefs.setLevels(setOf(ConsentLevel.TECH), 10L, erase = false)
        app.getSharedPreferences("volt_test_telemetry", Context.MODE_PRIVATE).edit()
            .putInt("levels_text_version", 0).commit()
        assertTrue(prefs.levelsOutdated)
        assertEquals(emptySet<ConsentLevel>(), prefs.levels)
        assertFalse(prefs.consent.enabled)
    }

    @Test
    fun aRevokedPhoneStopsSharingAndKeepsItsLogin() {
        enrol()
        prefs.setLevels(setOf(ConsentLevel.TECH), 10L, erase = false)
        VoltTesters.call(app) { _, _ -> TesterReply.Unreachable }
        assertTrue(VoltTesters.active(app))
        VoltTesters.call(app) { _, _ -> TesterReply.Refused(401, "no_access") }
        assertTrue(VoltTesters.enrolled(app))
        assertFalse(VoltTesters.active(app))
        assertEquals(emptySet<ConsentLevel>(), prefs.levels)
    }

    @Test
    fun aHandMadeSetupKeepsItsOwnRules() {
        assertNull(prefs.levels)
        assertFalse(VoltTesters.enrolled(app))
        prefs.crashReports = true
        assertTrue(prefs.crashReports)
    }

    @Test
    fun theProfileRemembersWhatIsHeld() {
        enrol()
        assertEquals(setOf(7L), TesterStore(app).profile?.held)
        assertTrue(TesterClient.BASE.startsWith("https://"))
    }
}
