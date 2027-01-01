package fr.hexoria.volt.app.testers

import android.content.Intent
import android.location.Location
import android.net.Uri
import android.os.Looper
import android.view.View
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.MapsReadiness
import com.google.android.material.textfield.TextInputLayout
import com.sun.net.httpserver.HttpServer
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.onboarding.VoltFirstRun
import fr.hexoria.volt.app.onboarding.VoltFirstRunActivity
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.ev.testers.ReportCategory
import fr.hexoria.volt.ev.testers.SentReport
import fr.hexoria.volt.ev.testers.Suspension
import fr.hexoria.volt.ev.testers.TesterClient
import fr.hexoria.volt.ev.testers.UserProfile
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Run on both test builds: testGoogleDebugUnitTest (private APK) and testGooglePlaytestUnitTest (Google Play). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltTesterScreenTest.ReadyApplication::class)
class VoltTesterScreenTest {
    /** Maps loaded, still without native code: the tester screen opens instead of the splash. */
    class ReadyApplication : VoltAppStartTest.NoCoreApplication() {
        private val ready = mock(MapsReadiness::class.java).also { `when`(it.isReady).thenReturn(true) }

        override fun getMapsReadiness(): MapsReadiness = ready
    }

    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val play = BuildConfig.VOLT_TESTERS_ALLOWED && !BuildConfig.VOLT_UPDATES_ALLOWED

    private val service = VoltTesters.client

    /** Never the real service: slow to answer, it held up the tester thread and failed the tests that came next. */
    @Before
    fun nobodyThere() {
        VoltTesters.client = TesterClient("http://127.0.0.1:1") { it }
    }

    @After
    fun leaveNothingRunning() {
        finishTesterWork()
        VoltTesters.client = service
    }

    private fun screen(first: Boolean): VoltTesterActivity = Robolectric.buildActivity(
        VoltTesterActivity::class.java,
        Intent(app, VoltTesterActivity::class.java).putExtra(VoltTesterActivity.EXTRA_FIRST_RUN, first),
    ).setup().get()

    @Test
    fun joiningFromTheFirstRunGoesBackToIt() {
        TesterStore(app).device = "d-1"
        val activity = screen(first = true)
        activity.findViewById<View>(R.id.volt_share_save).performClick()
        assertTrue(activity.isFinishing)
        assertTrue(TesterStore(app).welcomed)
    }

    @Test
    fun joiningFromALinkOnANewPhoneGoesOnWithTheFirstRun() {
        TesterStore(app).device = "d-1"
        val activity = screen(first = false)
        activity.findViewById<View>(R.id.volt_share_save).performClick()
        assertTrue(activity.isFinishing)
        val next = shadowOf(app).nextStartedActivity?.component?.className
        assertEquals(VoltFirstRunActivity::class.java.name, next)
    }

    @Test
    fun joiningOnAPhoneInUseShowsTheFirstSteps() {
        TesterStore(app).device = "d-1"
        VoltFirstRun.finish(app)
        val activity = screen(first = false)
        activity.findViewById<View>(R.id.volt_share_save).performClick()
        assertTrue(activity.findViewById<View>(R.id.volt_start_done).isShown)
    }

    /** Folded for reading, never left out: one press shows who can see what is shared. */
    @Test
    fun whoSeesWhatIsSharedIsOnePressAway() {
        TesterStore(app).device = "d-1"
        val a = screen(first = false)
        val detail = a.findViewById<TextView>(R.id.volt_share_detail)
        assertFalse(detail.isShown)
        a.findViewById<View>(R.id.volt_share_more).performClick()
        assertTrue(detail.isShown)
        assertEquals(app.getString(R.string.volt_testers_share_named), detail.text.toString())
    }

    @Test
    fun theInvitationIsExplainedToWhoeverHasNoCode() {
        assertTrue(screen(first = true).findViewById<View>(R.id.volt_testers_join_what).isShown)
        val link = Intent(app, VoltTesterActivity::class.java)
            .setData(Uri.parse("https://volt.hexoria.fr/invitation#0123456789AB.80.62"))
        val invited = Robolectric.buildActivity(VoltTesterActivity::class.java, link).setup().get()
        assertEquals("0123-4567-89AB", invited.findViewById<TextView>(R.id.volt_testers_code).text.toString())
        assertEquals("kept for the maps screen", listOf("80", "62"), TesterStore(app).departments)
        assertFalse(invited.findViewById<View>(R.id.volt_testers_join_what).isShown)
    }

    /** Back from « Recover my profile », opened from this page: the tester is in, the code is not asked for again. */
    @Test
    fun aRecoveredTesterIsNotAskedForTheInvitation() {
        val a = Robolectric.buildActivity(VoltTesterActivity::class.java).setup()
        assertTrue(a.get().findViewById<View>(R.id.volt_testers_join).isShown)
        a.pause()
        tester()
        a.resume()
        assertFalse(a.get().findViewById<View>(R.id.volt_testers_join).isShown)
        assertTrue(a.get().findViewById<View>(R.id.volt_testers_home).isShown)
    }

    /** Whoever was removed and opens a new invitation keeps its page, also when the app comes back to the front. */
    @Test
    fun aNewInvitationAfterAnEndedAccessStaysOnItsPage() {
        TesterStore(app).accessEnded = true
        val link = Intent(app, VoltTesterActivity::class.java)
            .setData(Uri.parse("https://volt.hexoria.fr/invitation#0123456789AB"))
        val a = Robolectric.buildActivity(VoltTesterActivity::class.java, link).setup().pause().resume()
        assertEquals("0123-4567-89AB", a.get().findViewById<TextView>(R.id.volt_testers_code).text.toString())
        assertTrue(a.get().findViewById<View>(R.id.volt_testers_join).isShown)
    }

    /** The entry shows whether the service is open or not: nothing is asked of the server before a tap. */
    @Test
    fun aClosedServiceSaysSoAndKeepsTheCode() {
        val real = VoltTesters.client
        idle() // what another test left on the network thread
        // The answer of the proxy while the route is closed: a page, not one of our refusals.
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val calls = mutableListOf<String>()
        http.createContext("/") {
            calls += it.requestURI.path
            it.requestBody.readBytes()
            it.sendResponseHeaders(HttpURLConnection.HTTP_NOT_FOUND, -1)
            it.close()
        }
        http.start()
        VoltTesters.client = TesterClient("http://127.0.0.1:${http.address.port}") { it }
        try {
            val activity = screen(first = true)
            idle()
            assertEquals(emptyList<String>(), calls)
            val code = activity.findViewById<TextView>(R.id.volt_testers_code)
            code.text = CODE
            activity.findViewById<CompoundButton>(R.id.volt_testers_age).isChecked = true
            val enter = activity.findViewById<View>(R.id.volt_testers_enter)
            enter.performClick()
            val limit = System.currentTimeMillis() + WAIT_MS
            while (!enter.isEnabled && System.currentTimeMillis() < limit) {
                Thread.sleep(POLL_MS)
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertEquals(listOf("/enroll"), calls)
            val error = activity.findViewById<TextView>(R.id.volt_testers_error)
            assertTrue(error.isShown)
            assertEquals(app.getString(R.string.volt_testers_error_network), error.text.toString())
            assertEquals(CODE, code.text.toString())
            assertFalse(VoltTesters.enrolled(app))
        } finally {
            finishTesterWork()
            VoltTesters.client = real
            http.stop(0)
        }
    }

    /** Nothing asks again by itself for one report: the tester must not believe it is taken care of. */
    @Test
    fun aReportNotDeletedIsSaidSo() {
        TesterStore(app).device = "d-1"
        TesterStore(app).key = "key"
        TesterStore(app).welcomed = true
        val real = VoltTesters.client
        VoltTesters.client = TesterClient("http://127.0.0.1:1") { it } // nobody there
        try {
            val activity = screen(first = false)
            val fragment = activity.supportFragmentManager.fragments.filterIsInstance<VoltTesterFragment>().single()
            idle()
            shadowOf(Looper.getMainLooper()).idle()
            val sent = SentReport("r-1", 1L, ReportCategory.OTHER, "", "new", null, null)
            fragment.fillReports(fragment.requireView(), listOf(sent))
            fragment.requireView().findViewById<View>(R.id.volt_mine_delete).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val ask = ShadowDialog.getLatestDialog() as AlertDialog
            ask.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            idle()
            shadowOf(Looper.getMainLooper()).idle()
            val told = ShadowDialog.getLatestDialog() as AlertDialog
            assertEquals(
                app.getString(R.string.volt_testers_failed),
                told.findViewById<TextView>(android.R.id.message)!!.text.toString(),
            )
        } finally {
            VoltTesters.client = real
        }
    }

    /** Seen on a phone: the server in service took the code, passed over the name, and it was asked for twice. */
    @Test
    @Config(instrumentedPackages = ["app.organicmaps.sdk"]) // gives a body to the native methods
    fun theNameTypedWithTheCodeIsAskedForAgainOnlyWhenItIsRefused() {
        fun user(name: String?) = "\"device\": \"d-1\", \"key\": \"k\", \"name\": \"pilot\", \"channel\": \"alpha\", " +
            "\"user_id\": \"u-1\", \"tester\": true, \"username\": " + (name?.let { "\"$it\"" } ?: "null")
        val saved = 200 to "{${user("Zoe")}, \"recovery_code\": \"ABCDEFGHJKMNPQRSTVWX\"}"
        val answers = listOf(
            saved to null,
            (409 to "{\"error\": \"taken\"}") to R.string.volt_testers_name_taken,
            null to R.string.volt_testers_error_network,
        )
        for ((answer, said) in answers) {
            var naming = answer
            serving({ if (it == "POST /enroll") 200 to "{${user(null)}}" else naming }) { asked ->
                val a = Robolectric.buildActivity(VoltTesterActivity::class.java).setup()
                fun text(id: Int) = a.get().findViewById<TextView>(id)
                fun shown(id: Int) = a.get().findViewById<View>(id).isShown
                text(R.id.volt_testers_code).text = "0123-4567-89AB"
                text(R.id.volt_testers_name).text = "Zoe"
                a.get().findViewById<CompoundButton>(R.id.volt_testers_age).isChecked = true
                text(R.id.volt_testers_enter).performClick()
                finishTesterWork()
                assertEquals(listOf("POST /enroll", "POST /me/profile"), asked.distinct())
                if (said != null) {
                    assertTrue(shown(R.id.volt_testers_name))
                    assertEquals("Zoe", text(R.id.volt_testers_name).text.toString())
                    assertFalse("the code is used up", shown(R.id.volt_testers_code_box))
                    val box = a.get().findViewById<TextInputLayout>(R.id.volt_testers_name_box)
                    val error = text(R.id.volt_testers_error).takeIf { it.isShown }?.text ?: box.error
                    assertEquals(app.getString(said), error.toString())
                    naming = saved
                    text(R.id.volt_testers_enter).performClick()
                    finishTesterWork()
                }
                assertTrue(shown(R.id.volt_profile_code))
                assertEquals("Zoe", TesterStore(app).user?.username)
                a.pause().stop().destroy()
            }
            VoltTesters.leave(app)
            finishTesterWork()
        }
    }

    private fun tester() = TesterStore(app).run {
        device = "d-1"
        key = "key"
        welcomed = true
    }

    /** Every request gets [body] with 200, or no answer at all. */
    private fun answering(body: String?, block: () -> Unit) {
        val real = VoltTesters.client
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") {
            it.requestBody.readBytes()
            if (body != null) {
                it.sendResponseHeaders(HttpURLConnection.HTTP_OK, body.length.toLong())
                it.responseBody.write(body.toByteArray())
            }
            it.close()
        }
        http.start()
        VoltTesters.client = TesterClient("http://127.0.0.1:${http.address.port}") { it }
        try {
            block()
        } finally {
            settle()
            VoltTesters.client = real
            http.stop(0)
        }
    }

    private fun settle() = repeat(2) {
        shadowOf(Looper.getMainLooper()).idle()
        idle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun message() = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }
        ?.findViewById<TextView>(android.R.id.message)?.text?.toString().orEmpty()

    @Test
    fun theTransferCodeOutlivesARotation() {
        tester()
        answering("{\"code\": \"$CODE\"}") {
            val a = Robolectric.buildActivity(
                VoltTesterActivity::class.java,
                Intent(app, VoltTesterActivity::class.java),
            ).setup()
            settle()
            a.get().findViewById<View>(R.id.volt_home_transfer).performClick()
            settle()
            assertTrue(message(), "ABCD-EFGH-JKMN" in message())
            ShadowDialog.reset()
            a.recreate()
            settle()
            assertTrue(message(), "ABCD-EFGH-JKMN" in message())
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            settle()
            ShadowDialog.reset()
            a.recreate()
            settle()
            assertEquals("read: not shown again", "", message())
        }
    }

    @Test
    fun backFromTheSharingGoesToTheTestersPage() {
        tester()
        TelemetryPrefs(app).setLevels(emptySet(), 1L, erase = false)
        answering(null) {
            val activity = screen(first = false)
            settle()
            activity.findViewById<View>(R.id.volt_home_sharing).performClick()
            assertTrue(activity.findViewById<View>(R.id.volt_testers_share).isShown)
            activity.onBackPressedDispatcher.onBackPressed()
            assertTrue(activity.findViewById<View>(R.id.volt_testers_home).isShown)
            assertFalse(activity.isFinishing)
        }
    }

    @Test
    fun anAppealNotReceivedIsNotToBeWrittenAgain() {
        tester()
        TesterStore(app).user =
            UserProfile("u", "Zoé", null, true, true, Suspension(1L, "terms", "Raison", null, null))
        answering(null) {
            val activity = screen(first = false)
            settle()
            fun form(): AlertDialog {
                activity.findViewById<View>(R.id.volt_suspended_contest).performClick()
                shadowOf(Looper.getMainLooper()).idle()
                return ShadowDialog.getLatestDialog() as AlertDialog
            }
            form().run {
                findViewById<TextView>(R.id.volt_appeal_text)!!.text = "Ce n'est pas moi"
                getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            }
            settle()
            assertEquals("Ce n'est pas moi", form().findViewById<TextView>(R.id.volt_appeal_text)!!.text.toString())
        }
    }

    @Test
    fun anOldPositionIsNotHere() {
        val now = 10 * 60_000L
        assertNull(ReportContext.recent(null, now))
        assertNull(ReportContext.recent(Location("gps").apply { time = 7 * 60_000L }, now))
        assertEquals(9 * 60_000L, ReportContext.recent(Location("gps").apply { time = 9 * 60_000L }, now)?.time)
    }

    @Test
    fun theUpdateRowNamesWhoInstalls() {
        TesterStore(app).device = "d-1"
        TesterStore(app).welcomed = true
        val row = screen(first = false).findViewById<View>(R.id.volt_home_updates)
        val expected = if (play) R.string.volt_testers_updates_play else R.string.volt_testers_updates_text
        assertEquals(app.getString(expected), row.findViewById<TextView>(android.R.id.summary).text)
    }

    private fun idle() = CountDownLatch(1).run {
        VoltTesters.background({ countDown() }) {}
        assertTrue(await(WAIT_MS, TimeUnit.MILLISECONDS))
    }

    private companion object {
        const val CODE = "ABCDEFGHJKMN"
        const val WAIT_MS = 10_000L
        const val POLL_MS = 20L
    }
}
