package fr.hexoria.volt.app.testers

import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Looper
import android.util.Base64
import android.view.View
import android.widget.CompoundButton
import android.widget.TextView
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.downloader.MapManager
import com.google.android.material.textfield.TextInputLayout
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.update.VoltUpdates
import fr.hexoria.volt.ev.testers.RecoveryCode
import fr.hexoria.volt.ev.testers.TesterClient
import fr.hexoria.volt.ev.testers.TesterCode
import fr.hexoria.volt.ev.testers.TesterReply
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** The profile screens against the real server (tools/volt/testers), from the first name to the erasure. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltTesterScreenTest.ReadyApplication::class,
    shadows = [VoltProfileTest.NoMaps::class],
    instrumentedPackages = ["app.organicmaps.sdk.downloader"],
)
class VoltProfileTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val store get() = TesterStore(app)
    private val before = VoltTesters.client
    private val port = ServerSocket(0).use { it.localPort }
    private var server: Process? = null

    private fun python(vararg args: String): Process? = runCatching {
        val dir = generateSequence(File(".").absoluteFile) { it.parentFile }
            .map { File(it, "tools/volt/testers") }.first { it.isDirectory }
        ProcessBuilder("python3", *args).directory(dir).redirectError(File(tmp.root, "log")).apply {
            environment() +=
                mapOf("DB_PATH" to File(tmp.root, "t.db").path, "PORT" to "$port", "PYTHONDONTWRITEBYTECODE" to "1")
        }.start()
    }.getOrNull()

    @Before
    fun start() {
        VoltTesters.client = TesterClient("http://127.0.0.1:$port/api/v1") {
            Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
        }
        server = python("server.py")
        assumeTrue("python3 is missing", server != null)
        val until = System.currentTimeMillis() + 10_000
        while (VoltTesters.client.reports("x", "y") == TesterReply.Unreachable) {
            check(System.currentTimeMillis() < until) { File(tmp.root, "log").readText() }
            Thread.sleep(50)
        }
    }

    @After
    fun stop() {
        finishTesterWork()
        server?.destroy()
        server?.waitFor(5, TimeUnit.SECONDS)
        VoltTesters.client = before
    }

    private fun open(): ActivityController<VoltProfileActivity> =
        Robolectric.buildActivity(VoltProfileActivity::class.java).setup()

    private fun ActivityController<VoltProfileActivity>.v(id: Int): View = get().findViewById(id)

    private fun ActivityController<VoltProfileActivity>.type(id: Int, text: String) {
        (v(id) as TextView).text = text
    }

    private fun ActivityController<VoltProfileActivity>.sees(id: Int) = v(id).visibility == View.VISIBLE

    private fun ActivityController<VoltProfileActivity>.nameBox() = v(R.id.volt_profile_name_box) as TextInputLayout

    private fun wait(what: String, done: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < until) { what }
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            Thread.sleep(10)
        }
    }

    /** Fills the form and returns the code shown. */
    private fun ActivityController<VoltProfileActivity>.create(name: String): String {
        type(R.id.volt_profile_name, name)
        (v(R.id.volt_profile_age) as CompoundButton).isChecked = true
        v(R.id.volt_profile_save).performClick()
        wait("no code for $name") { sees(R.id.volt_profile_code_page) }
        return (v(R.id.volt_profile_code) as TextView).text.toString()
    }

    @Test
    fun aProfileIsMadeLostAndFoundAgain() {
        // An access to the private maps typed by hand: a profile opens no private file and must not take its place.
        VoltUpdates.prefs(app).run {
            login = "by-hand"
            password = "kept"
        }
        val a = open()
        assertTrue(a.sees(R.id.volt_profile_edit))
        a.type(R.id.volt_profile_name, "Zoé")
        wait("the name was not checked") {
            a.nameBox().helperText.toString() == app.getString(R.string.volt_profile_name_free)
        }
        // Without the age nothing is created.
        a.v(R.id.volt_profile_save).performClick()
        assertTrue(a.sees(R.id.volt_profile_error))
        assertFalse(VoltTesters.enrolled(app))

        val code = a.create("Zoé")
        assertEquals("Zoé", store.user?.username)
        assertFalse(VoltTesters.tester(app))
        assertEquals("", TelemetryPrefs(app).deviceToken)
        assertTrue(TelemetryPrefs(app).levels.isNullOrEmpty())
        assertEquals("by-hand" to "kept", VoltUpdates.prefs(app).run { login to password })
        // Shown again after a rotation, never written on the phone.
        a.recreate()
        assertEquals(code, (a.v(R.id.volt_profile_code) as TextView).text.toString())
        val raw = RecoveryCode.normalize(code)!!
        val files = app.dataDir.walk().filter { it.isFile }.map { it.readText() }.toList()
        assertFalse(files.any { raw in it || code in it })
        a.v(R.id.volt_profile_code_copy).performClick()
        val clip = app.getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals(code, clip.getItemAt(0).text.toString())
        assertTrue(clip.description.extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        a.v(R.id.volt_profile_code_done).performClick()
        assertTrue(a.sees(R.id.volt_profile_home))
        assertEquals("Zoé", (a.v(R.id.volt_profile_hello) as TextView).text.toString())
        a.recreate()
        assertTrue(a.sees(R.id.volt_profile_home))

        // The phone is lost: another one, with the code only.
        val user = store.user!!.userId
        a.pause().stop().destroy()
        VoltTesters.leave(app)
        assertEquals("by-hand", VoltUpdates.prefs(app).login)
        val b = open()
        b.v(R.id.volt_profile_known).performClick()
        b.type(R.id.volt_profile_recover_code, code.lowercase())
        b.v(R.id.volt_profile_recover).performClick()
        wait("not found again") { b.sees(R.id.volt_profile_code_page) }
        assertNotEquals(code, (b.v(R.id.volt_profile_code) as TextView).text.toString())
        assertEquals(user, store.user?.userId)

        var erased: Boolean? = null
        VoltTesters.eraseAll(app) { erased = it }
        wait("not erased") { erased != null }
        assertEquals(true, erased)
        assertFalse(VoltTesters.enrolled(app))
        assertEquals("", VoltProfiles.check("Zoé")) // free again
    }

    /** The code is given once: a rotation while the server answers must not lose it. */
    @Test
    fun theCodeComesToTheScreenThatIsThere() {
        val a = open()
        a.type(R.id.volt_profile_name, "Zoé")
        (a.v(R.id.volt_profile_age) as CompoundButton).isChecked = true
        a.v(R.id.volt_profile_save).performClick()
        a.recreate()
        wait("the code is lost") { a.sees(R.id.volt_profile_code_page) }
        assertTrue((a.v(R.id.volt_profile_code) as TextView).text.isNotEmpty())
    }

    @Test
    fun aTakenNameIsSaidWhereItIsTyped() {
        VoltTesters.client.register("Paul", null, true, TesterClient.Installation(OTHER_PHONE, 1, "android"))
        val a = open()
        a.type(R.id.volt_profile_name, "paul")
        (a.v(R.id.volt_profile_age) as CompoundButton).isChecked = true
        a.v(R.id.volt_profile_save).performClick()
        wait("no refusal") { a.nameBox().error != null }
        assertEquals(app.getString(R.string.volt_profile_name_taken), a.nameBox().error.toString())
        a.type(R.id.volt_profile_name, "a b")
        a.v(R.id.volt_profile_save).performClick()
        assertEquals(app.getString(R.string.volt_profile_name_bad), a.nameBox().error.toString())
        assertFalse(VoltTesters.enrolled(app))
    }

    @Test
    fun anInvitedTesterTakesANameAndStaysATester() {
        val out = python("manage.py", "invite", "Camille")!!.inputStream.bufferedReader().readText()
        val invitation = TesterCode.normalize(out.substringBefore(':'))!!
        assertTrue(VoltTesters.enroll(app, invitation, "Camille", null, true) is TesterReply.Ok)
        assertEquals(store.device, VoltUpdates.prefs(app).login)
        forgetTheName()
        assertFalse(VoltProfiles.named(app))
        val a = open()
        assertFalse(a.sees(R.id.volt_profile_age))
        a.create("Camille")
        assertTrue(VoltTesters.tester(app) && VoltProfiles.named(app))
        a.v(R.id.volt_profile_code_done).performClick()
        // Changing the name later gives no new code.
        a.v(R.id.volt_profile_row_name).performClick()
        a.type(R.id.volt_profile_name, "Camille2")
        a.v(R.id.volt_profile_save).performClick()
        wait("not renamed") { store.user?.username == "Camille2" && a.sees(R.id.volt_profile_home) }
    }

    /** As a tester who came in before a name was required. */
    private fun forgetTheName() {
        val forget = "import sqlite3; d = sqlite3.connect('${File(tmp.root, "t.db").path}'); " +
            "d.execute('UPDATE testers SET username=NULL, username_key=NULL, recovery_hash=NULL'); d.commit()"
        assertEquals(0, python("-c", forget)!!.waitFor())
        VoltTesters.sync(app)
        assertTrue(VoltTesters.nameless(app))
    }

    private fun invitation() = python("manage.py", "invite", "Camille")!!.inputStream.bufferedReader().readText()
        .substringBefore(':').trim()

    private fun View.id(id: Int): View = findViewById(id)

    private fun View.type(id: Int, text: String) {
        findViewById<TextView>(id).text = text
    }

    private fun joining(): ActivityController<VoltTesterActivity> =
        Robolectric.buildActivity(VoltTesterActivity::class.java).setup()

    @Test
    fun joiningTheTestsTakesANameNobodyHasAndShowsItsCode() {
        VoltTesters.client.register("Paul", null, true, TesterClient.Installation(OTHER_PHONE, 1, "android"))
        val a = joining()
        val v = a.get().findViewById<View>(android.R.id.content)
        val box = v.id(R.id.volt_testers_name_box) as TextInputLayout
        v.type(R.id.volt_testers_code, invitation())
        (v.id(R.id.volt_testers_age) as CompoundButton).isChecked = true
        for ((name, said) in listOf(
            "" to R.string.volt_testers_name_help,
            "a b" to R.string.volt_profile_name_bad,
            "PAUL" to R.string.volt_testers_name_taken,
        )) {
            v.type(R.id.volt_testers_name, name)
            v.id(R.id.volt_testers_enter).performClick()
            wait("nothing said for $name") { box.error?.toString() == app.getString(said) }
            assertFalse(VoltTesters.enrolled(app))
        }
        v.type(R.id.volt_testers_name, "Camille")
        v.id(R.id.volt_testers_enter).performClick()
        a.recreate() // the code is given once
        val w = a.get().findViewById<View>(android.R.id.content)
        wait("no code") { w.id(R.id.volt_profile_code_page).visibility == View.VISIBLE }
        assertTrue(w.findViewById<TextView>(R.id.volt_profile_code).text.length > 20)
        assertEquals("Camille", store.user?.username)
        assertTrue(VoltTesters.tester(app) && TelemetryPrefs(app).levels.isNullOrEmpty())
        w.id(R.id.volt_profile_code_done).performClick()
        assertEquals(View.VISIBLE, w.id(R.id.volt_testers_share).visibility)
    }

    @Test
    fun aTesterOfAnEarlierVersionIsAskedForANameOnly() {
        val code = TesterCode.normalize(invitation())!!
        assertTrue(VoltTesters.enroll(app, code, "Camille", null, true) is TesterReply.Ok)
        store.welcomed = true
        TelemetryPrefs(app).setLevels(emptySet(), 1L, erase = false)
        forgetTheName()
        val v = joining().get().findViewById<View>(android.R.id.content)
        assertEquals(View.VISIBLE, v.id(R.id.volt_testers_join).visibility)
        assertEquals(View.VISIBLE, v.id(R.id.volt_testers_name_box).visibility)
        val hidden = listOf(R.id.volt_testers_code_label, R.id.volt_testers_code_box, R.id.volt_testers_age) +
            listOf(R.id.volt_testers_email_label, R.id.volt_testers_email_box)
        for (id in hidden) {
            assertEquals(View.GONE, v.id(id).visibility)
        }
        v.type(R.id.volt_testers_name, "Camille80")
        v.id(R.id.volt_testers_enter).performClick()
        wait("no code") { v.id(R.id.volt_profile_code_page).visibility == View.VISIBLE }
        v.id(R.id.volt_profile_code_done).performClick()
        assertEquals(View.VISIBLE, v.id(R.id.volt_testers_home).visibility)
        assertEquals("Camille80", store.user?.username)
    }

    @Test
    fun aProfileThenAnInvitationOpensThePrivateFiles() {
        open().create("Lou")
        assertEquals("", VoltUpdates.prefs(app).login)
        val out = python("manage.py", "invite", "Lou")!!.inputStream.bufferedReader().readText()
        assertTrue(VoltTesters.join(app, TesterCode.normalize(out.substringBefore(':'))!!) is TesterReply.Ok)
        assertTrue(VoltTesters.tester(app))
        assertEquals("Lou", store.user?.username)
        assertEquals(store.device to store.key, VoltUpdates.prefs(app).run { login to password })
    }

    @Test
    fun withoutAServerNothingIsSavedAndItIsSaid() {
        server?.destroy()
        server?.waitFor(5, TimeUnit.SECONDS)
        val a = open()
        a.type(R.id.volt_profile_name, "Alix")
        (a.v(R.id.volt_profile_age) as CompoundButton).isChecked = true
        a.v(R.id.volt_profile_save).performClick()
        wait("nothing said") { a.sees(R.id.volt_profile_error) }
        assertEquals(
            app.getString(R.string.volt_testers_error_network),
            (a.v(R.id.volt_profile_error) as TextView).text.toString(),
        )
        assertFalse(VoltTesters.enrolled(app))
        assertTrue(a.v(R.id.volt_profile_save).isEnabled)
    }

    /** The native maps are not loaded here. */
    @Implements(MapManager::class)
    object NoMaps {
        @JvmStatic
        @Implementation
        @Suppress("UNUSED_PARAMETER")
        fun nativeSetServerCredentials(user: String, password: String) = Unit
    }

    private companion object {
        const val OTHER_PHONE = "5f0c1f0e-7a3b-4c55-9d7e-0d8c3b1a2f44"
    }
}
