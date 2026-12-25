package fr.hexoria.volt.app.testers

import android.content.Intent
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
import com.sun.net.httpserver.HttpServer
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.onboarding.VoltFirstRun
import fr.hexoria.volt.app.onboarding.VoltFirstRunActivity
import fr.hexoria.volt.ev.testers.ReportCategory
import fr.hexoria.volt.ev.testers.SentReport
import fr.hexoria.volt.ev.testers.TesterClient
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun theInvitationIsExplainedToWhoeverHasNoCode() {
        assertTrue(screen(first = true).findViewById<View>(R.id.volt_testers_join_what).isShown)
        val link = Intent(app, VoltTesterActivity::class.java)
            .setData(Uri.parse("https://volt.hexoria.fr/invitation#0123456789AB"))
        val invited = Robolectric.buildActivity(VoltTesterActivity::class.java, link).setup().get()
        assertEquals("0123-4567-89AB", invited.findViewById<TextView>(R.id.volt_testers_code).text.toString())
        assertFalse(invited.findViewById<View>(R.id.volt_testers_join_what).isShown)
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
