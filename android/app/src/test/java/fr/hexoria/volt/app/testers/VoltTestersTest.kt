package fr.hexoria.volt.app.testers

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.sun.net.httpserver.HttpServer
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
import java.net.InetSocketAddress
import java.util.Collections
import javax.crypto.KeyGenerator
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"], // gives a body to the native methods
)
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

    /** What is sent is what was shown when the tester agreed, whatever way the phone is held. */
    @Test
    fun turningThePhoneKeepsTheReport() {
        enrol()
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        a.setup().get().supportFragmentManager.beginTransaction()
            .add(android.R.id.content, VoltReportFragment()).commitNow()
        fun form() = a.get().supportFragmentManager.fragments.filterIsInstance<VoltReportFragment>().single()
        fun preview() = form().requireView().findViewById<TextView>(R.id.volt_report_preview).text.toString()
        val picture = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        form().show(byteArrayOf(1, 2, 3), picture)
        val before = form().requireView()
        (before.findViewById<ChipGroup>(R.id.volt_report_categories).getChildAt(2) as Chip).isChecked = true
        before.findViewById<CompoundButton>(R.id.volt_report_consent).isChecked = true
        val shown = preview()
        Thread.sleep(1_100) // the moment is shown to the second
        a.get().setTheme(R.style.MwmTheme)
        a.recreate()
        val v = form().requireView()
        assertFalse(v === before)
        assertEquals(shown, preview())
        assertTrue((v.findViewById<ChipGroup>(R.id.volt_report_categories).getChildAt(2) as Chip).isChecked)
        assertTrue(v.findViewById<View>(R.id.volt_report_shot_view).isVisible)
        assertTrue(v.findViewById<CompoundButton>(R.id.volt_report_consent).isChecked)
        v.findViewById<View>(R.id.volt_report_send).performClick()
        val outbox = File(app.filesDir, "testers/outbox")
        waitFor { outbox.listFiles().orEmpty().any { it.name.endsWith(".json") } }
        assertTrue("AQID" in outbox.listFiles()!!.single { it.name.endsWith(".json") }.readText())
        a.pause().stop().destroy()
    }

    @Test
    fun theExportedCopyGoesWithTheData() {
        sharing()
        val copy = File(app.cacheDir, "voltnav-mes-donnees.zip")
        serving({ line ->
            when (line) {
                "GET /me/export" -> 200 to "{}"
                "DELETE /me" -> 200 to "{\"erased\": true}"
                else -> null
            }
        }) {
            prefs.deviceToken = "" // nothing on the telemetry server
            assertEquals(copy, VoltDataExport.zip(app).file)
            assertTrue(copy.isFile)
            VoltTesters.eraseAll(app) {}
            waitFor { !VoltTesters.enrolled(app) }
            waitFor { !copy.exists() }
        }
    }

    @Test
    fun aHalfExportIsNotLeftBehind() {
        sharing()
        prefs.serverUrl = "https://127.0.0.1:1"
        serving({ 200 to "{}" }) {
            assertNull(VoltDataExport.zip(app).file)
            assertFalse(File(app.cacheDir, "voltnav-mes-donnees.zip").exists())
        }
    }

    /** Behind one that failed, it would wait for the end of its back-off: hours. */
    @Test
    fun aNewReportDoesNotWaitBehindAFailedOne() {
        WorkManager.initialize(app, Configuration.Builder().build())
        enrol()
        prefs.setLevels(setOf(ConsentLevel.TECH), 10L, erase = false)
        repeat(2) { VoltTesters.setLevels(app, emptySet(), erase = false) }
        val works = WorkManager.getInstance(app).getWorkInfosForUniqueWork("voltnav-testers-send").get()
        assertEquals(listOf(WorkInfo.State.ENQUEUED), works.map { it.state })
    }

    /** A keystore that does not answer for a moment must not end the participation. */
    @Test
    fun aLockedKeyIsNotAnEndedAccess() {
        val real = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        SecretBox.resetForTests()
        SecretBox.key = { real }
        try {
            enrol()
            SecretBox.resetForTests() // the next process
            SecretBox.key = { null }
            serving({ if (SecretBox.key() == null) 401 to "{\"error\": \"no_access\"}" else 200 to "{}" }) { asked ->
                assertFalse(VoltTesters.sync(app))
                assertTrue(VoltTesters.active(app))
                assertEquals(emptyList<String>(), asked)
                SecretBox.key = { real }
                VoltTesters.sync(app)
                assertTrue("POST /me" in asked)
            }
            // Another key: this one is lost for good, and only a new invitation helps.
            val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            SecretBox.resetForTests()
            SecretBox.key = { other }
            serving({ 401 to "{\"error\": \"no_access\"}" }) {
                VoltTesters.sync(app)
                assertFalse(VoltTesters.active(app))
            }
        } finally {
            SecretBox.resetForTests()
        }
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

    private fun gone(): Pair<Int, String> = 401 to "{\"error\": \"no_access\"}"

    private val notified get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
        .map { it.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }

    /** Erased by the team, seen on an emulator: the app kept the profile and said that the server did not answer. */
    @Test
    fun anAccessErasedOnTheServerIsToldAndThePhoneGoesBackToNormalUse() {
        sharing(UserProfile("u-1", "Zoé", null, tester = true, telemetry = true))
        serving({ gone() }) {
            val copy = VoltDataExport.zip(app)
            assertNull(copy.file)
            assertEquals(R.string.volt_access_ended_tester, VoltTesters.failure(app, copy.reply))
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(listOf(app.getString(R.string.volt_access_ended_tester)), notified)
        assertFalse(VoltProfiles.named(app))
        assertEquals(emptySet<ConsentLevel>(), prefs.levels)
        // A dead access would be refused even what is open to everyone.
        assertEquals("", VoltUpdates.prefs(app).login)
        enrol()
        assertEquals("d-1", VoltUpdates.prefs(app).login)
        assertEquals("a new access takes the news back", emptyList<String>(), notified)
    }

    @Test
    fun aPhoneThatRefusesNotificationsIsToldOnTheScreen() {
        val told = app.getString(R.string.volt_access_ended_tester)
        val nm = shadowOf(app.getSystemService(NotificationManager::class.java))
        listOf(true to null, false to told).forEach { (allowed, toast) ->
            nm.setNotificationsEnabled(allowed)
            ShadowToast.reset()
            enrol()
            serving({ gone() }) {
                VoltTesters.verify(app)
                waitForTesters()
            }
            assertFalse(VoltTesters.active(app))
            assertEquals(toast, ShadowToast.getTextOfLatestToast())
        }
    }

    @Test
    fun aRefusedPrivateFileAsksWhetherTheAccessStillExists() {
        enrol()
        serving({ gone() }) {
            VoltTesters.verify(app)
            waitForTesters()
            assertFalse(VoltTesters.active(app))
        }
        enrol()
        serving({ null }) { asked ->
            VoltTesters.verify(app)
            waitFor { asked.isNotEmpty() }
            assertTrue("a server away ends nothing", VoltTesters.active(app))
        }
        // The shared password, typed by hand: it says nothing of this access.
        VoltUpdates.prefs(app).login = "phone"
        serving({ gone() }) { asked ->
            VoltTesters.verify(app)
            VoltTesters.background({}) {}
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(emptyList<String>(), asked)
        }
    }

    @Test
    fun aRefusalIsNotASilentServer() {
        enrol()
        assertEquals(R.string.volt_testers_failed, VoltTesters.failure(app, TesterReply.Unreachable))
        assertEquals(R.string.volt_testers_refused, VoltTesters.failure(app, TesterReply.Refused(400, "bad")))
        assertEquals(R.string.volt_testers_error_many, VoltTesters.failure(app, TesterReply.Refused(429, "too_many")))
    }

    /** « My profile » is open while the server forgets it. */
    @Test
    @Config(application = VoltTesterScreenTest.ReadyApplication::class)
    fun theProfileScreenSaysThatTheAccessIsGone() {
        sharing(UserProfile("u-1", "Zoé", null, tester = true, telemetry = true))
        serving({ gone() }) {
            val a = Robolectric.buildActivity(VoltProfileActivity::class.java).setup()
            fun text(id: Int) = a.get().findViewById<TextView>(id)
            waitFor { text(R.id.volt_profile_recover_error).isShown }
            assertEquals(
                app.getString(R.string.volt_profile_ended),
                text(R.id.volt_profile_recover_error).text.toString(),
            )
            assertFalse(text(R.id.volt_profile_hello).isShown)
            a.pause().stop().destroy()
        }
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

    /** A tester server on this machine: [answer] gives the status and the body, null cuts the connection. */
    private fun serving(answer: (String) -> Pair<Int, String>?, block: (List<String>) -> Unit) {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") { x ->
            val line = x.requestMethod + " " + x.requestURI.path
            asked += line
            answer(line)?.let { (code, body) ->
                x.sendResponseHeaders(code, body.length.toLong())
                x.responseBody.write(body.toByteArray())
            }
            x.close()
        }
        http.start()
        val real = VoltTesters.client
        VoltTesters.client = TesterClient("http://127.0.0.1:${http.address.port}") { it }
        try {
            block(asked)
        } finally {
            VoltTesters.client = real
            http.stop(0)
        }
    }

    private fun waitFor(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!done() && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue(done())
    }

    /** All that the tester thread had to do is done, with what it posted to the main one. */
    private fun waitForTesters() {
        var done = false
        VoltTesters.background({}) { done = true }
        waitFor { done }
    }

    private fun sharing(user: UserProfile? = null) {
        enrol(user = user)
        prefs.setLevels(setOf(ConsentLevel.TECH, ConsentLevel.TRACE), 10L, erase = false)
        prefs.deviceToken = "tok"
    }

    @Test
    fun aDeletionStopsThePhoneAtOnceAndIsAskedAgainUntilTheServerConfirms() {
        sharing()
        var up = false
        serving({ if (up) 200 to "{\"erased\": true}" else null }) { asked ->
            var confirmed: Boolean? = null
            VoltTesters.eraseAll(app) { confirmed = it }
            // Before any answer.
            assertEquals(emptySet<ConsentLevel>(), prefs.levels)
            assertFalse(prefs.consent.enabled)
            assertEquals("", prefs.deviceToken)
            waitFor { confirmed != null }
            assertEquals(false, confirmed)
            assertTrue("kept to ask again", VoltTesters.active(app))
            assertTrue(VoltTesters.leaving(app))
            VoltTesters.setLevels(app, setOf(ConsentLevel.TECH), erase = false)
            assertEquals("nothing starts again meanwhile", emptySet<ConsentLevel>(), prefs.levels)
            up = true
            assertTrue(VoltTesters.sync(app)) // the daily exchange, or the retry
            waitFor { !VoltTesters.enrolled(app) }
            assertFalse(VoltTesters.leaving(app))
            assertFalse("confirmed: nothing to remind", TesterStore(app).oldRequest)
            assertEquals(setOf("DELETE /me"), asked.toSet())
        }
    }

    /** 6.1, audit: whatever an old request ends up answering, the account made since is not concerned. */
    @Test
    fun aLateAnswerNeverTouchesTheNextAccount() {
        val next = TesterAccess("d-2", "key-2", TesterProfile("Zoé", "beta", emptySet(), emptyList()), null)
        val late = listOf(
            200 to "{\"erased\": true}",
            200 to "{\"device\": \"d-1\", \"name\": \"Paul\", \"telemetry\": false}",
            401 to "{\"error\": \"no_access\"}",
        )
        for (answer in late) {
            for (erasing in listOf(false, true)) {
                sharing()
                if (erasing) TesterStore(app).withdrawals = setOf(Withdrawal.ALL)
                serving({
                    // The new account is made while the server still thinks.
                    VoltTesters.save(app, next)
                    prefs.setLevels(setOf(ConsentLevel.NAV), 20L, erase = false)
                    prefs.deviceToken = "tok-2"
                    answer
                }) {
                    assertFalse(VoltTesters.sync(app))
                    shadowOf(Looper.getMainLooper()).idle()
                }
                assertEquals(VoltTesters.Access("d-2", "key-2"), VoltTesters.access(app))
                assertTrue(VoltTesters.active(app))
                assertEquals("Zoé", TesterStore(app).profile?.name)
                assertEquals(setOf(ConsentLevel.NAV) to "tok-2", prefs.levels to prefs.deviceToken)
                assertEquals("d-2", VoltUpdates.prefs(app).login)
            }
        }
    }

    /** The confirmation waits for the main thread, where a new account can come first. */
    @Test
    fun aConfirmationReadAfterANewAccountForgetsNothingOfIt() {
        sharing()
        TesterStore(app).withdrawals = setOf(Withdrawal.ALL)
        serving({ 200 to "{\"erased\": true}" }) { assertTrue(VoltTesters.settle(app)) }
        val next = TesterAccess("d-2", "key-2", TesterProfile("Zoé", "beta", emptySet(), emptyList()), null)
        VoltTesters.save(app, next)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(VoltTesters.active(app))
        assertEquals("d-2", TesterStore(app).device)
    }

    @Test
    fun aConfirmedDeletionLeavesNothing() {
        sharing()
        serving({ 200 to "{\"erased\": true}" }) {
            var confirmed: Boolean? = null
            VoltTesters.eraseAll(app) { confirmed = it }
            waitFor { confirmed != null }
            assertEquals(true, confirmed)
            assertFalse(VoltTesters.enrolled(app))
        }
    }

    @Test
    fun anAccessTheServerNoLongerKnowsIsNotSaidToBeErased() {
        sharing()
        serving({ 401 to "{\"error\": \"no_access\"}" }) { asked ->
            var confirmed: Boolean? = null
            VoltTesters.eraseAll(app) { confirmed = it }
            waitFor { confirmed != null }
            assertEquals(false, confirmed)
            assertFalse(VoltTesters.active(app))
            assertTrue(VoltTesters.sync(app)) // and it is not asked for ever
            assertEquals(1, asked.size)
            assertFalse("the screen says it already", TesterStore(app).oldRequest)
            enrol() // a new invitation starts afresh, without hiding that the old request was never confirmed
            assertFalse(VoltTesters.leaving(app))
            assertTrue(VoltTesters.active(app))
            assertTrue(TesterStore(app).oldRequest)
            VoltTesters.leave(app)
            assertTrue("nor when this phone forgets the access", TesterStore(app).oldRequest)
        }
    }

    @Test
    fun aLevelChosenWhileTheTelemetryIsBeingErasedWaitsForTheServer() {
        sharing()
        var up = false
        val profile = "{\"user_id\": \"u-1\", \"telemetry\": false}"
        serving({ line ->
            when {
                !up -> null
                line == "POST /me/telemetry" -> 503 to "{}"
                else -> 200 to profile
            }
        }) { asked ->
            var confirmed: Boolean? = null
            VoltTesters.eraseTelemetry(app) { confirmed = it }
            waitFor { confirmed != null }
            assertEquals(false, confirmed)
            VoltTesters.setLevels(app, setOf(ConsentLevel.TECH), erase = false)
            up = true
            VoltTesters.sync(app)
            assertEquals(
                listOf("DELETE /me/telemetry", "POST /me", "POST /me/telemetry"),
                asked.dropWhile { it == "DELETE /me/telemetry" }.let { listOf("DELETE /me/telemetry") + it },
            )
            assertEquals("the new choice is kept", setOf(ConsentLevel.TECH), prefs.levels)
            assertEquals(emptySet<Withdrawal>(), TesterStore(app).withdrawals)
        }
    }

    @Test
    fun leavingWithoutAnAnswerStopsOnlyWhatWasSharedForTheTest() {
        enrol(user = UserProfile("u-1", "Zoé", null, tester = false, telemetry = true))
        prefs.setLevels(setOf(ConsentLevel.TECH), 10L, erase = false)
        VoltTesters.keep(app, answer(tester = true))
        prefs.setLevels(setOf(ConsentLevel.TECH, ConsentLevel.TRACE), 20L, erase = false)
        var up = false
        val left = "{\"user_id\": \"u-1\", \"username\": \"Zoe\", \"tester\": false, \"telemetry\": true}"
        serving({ if (up) 200 to left else null }) {
            var confirmed: Boolean? = null
            VoltTesters.leaveProgramme(app) { confirmed = it }
            assertEquals(setOf(ConsentLevel.TECH), prefs.levels)
            waitFor { confirmed != null }
            assertTrue(VoltTesters.tester(app))
            up = true
            assertTrue(VoltTesters.settle(app))
            assertFalse(VoltTesters.tester(app))
            assertEquals("stopped once, not twice", setOf(ConsentLevel.TECH), prefs.levels)
        }
    }

    @Test
    fun theContactIsReadableWhenNothingCanOpenThePage() {
        sharing()
        TesterStore(app).accessEnded = true
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        a.setup()
        shadowOf(app).checkActivities(true) // no browser on this phone
        VoltDataDeletion.ask(a.get())
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val text = dialog.findViewById<TextView>(android.R.id.message)?.text.toString()
        assertTrue(text, VoltDataDeletion.CONTACT in text)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(VoltDataDeletion.CONTACT in ShadowToast.getTextOfLatestToast())
        assertTrue(VoltDataDeletion.PAGE_URL in ShadowToast.getTextOfLatestToast())
        a.pause().stop().destroy()
    }
}
