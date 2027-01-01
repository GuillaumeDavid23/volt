package fr.hexoria.volt.app.agenda

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.ui.VoltScreenshots
import fr.hexoria.volt.ev.agenda.Appointment
import fr.hexoria.volt.ev.agenda.AppointmentPlace
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What is read of the phone's calendar, only once allowed, and what the home sheet shows of it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltAgendaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    /** The calendar of a phone, with the columns it is asked for. */
    class FakeCalendar : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(projection!!).apply {
            queries++
            check(selection == "${Instances.VISIBLE} = 1")
            rows.forEach { row -> addRow(projection.map { row[it] }) }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri = error("read only")
        override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = error("read only")
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = error("read only")

        companion object {
            var queries = 0
            var rows: List<Map<String, Any?>> = emptyList()
        }
    }

    private fun event(title: String, location: String?, inH: Int, vararg more: Pair<String, Any?>) = mapOf(
        Instances.TITLE to title,
        Instances.EVENT_LOCATION to location,
        Instances.BEGIN to System.currentTimeMillis() + inH * H,
        Instances.END to System.currentTimeMillis() + (inH + 1) * H,
        Instances.ALL_DAY to 0,
        Instances.STATUS to Events.STATUS_CONFIRMED,
        Instances.SELF_ATTENDEE_STATUS to Attendees.ATTENDEE_STATUS_NONE,
    ) + more

    @Before
    fun calendar() {
        FakeCalendar.queries = 0
        Robolectric.buildContentProvider(FakeCalendar::class.java).create(CalendarContract.AUTHORITY)
        FakeCalendar.rows = listOf(
            event("Atelier", LECLERC, 2),
            event("Refusé", LECLERC, 3, Instances.SELF_ATTENDEE_STATUS to Attendees.ATTENDEE_STATUS_DECLINED),
            event("Annulé", LECLERC, 3, Instances.STATUS to Events.STATUS_CANCELED),
            event("Appel", null, 4),
        )
    }

    @After
    fun clean() {
        shadowOf(app).denyPermissions(VoltAgenda.PERMISSION)
        PreferenceManager.getDefaultSharedPreferences(app).edit(commit = true) { clear() }
        VoltAgenda.load(app) {}
    }

    private fun load(): List<Appointment> {
        var got: List<Appointment>? = null
        VoltAgenda.load(app) { got = it }
        val until = System.currentTimeMillis() + 5_000
        while (got == null && System.currentTimeMillis() < until) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertNotNull("The calendar never answered", got)
        return got!!
    }

    @Test
    fun nothingIsReadBeforeTheDriverAllowsIt() {
        assertTrue(load().isEmpty())
        shadowOf(app).grantPermissions(VoltAgenda.PERMISSION)
        VoltAgenda.setOn(app, false)
        assertTrue(load().isEmpty())
        assertEquals(0, FakeCalendar.queries)
    }

    @Test
    fun readsTheAppointmentsThatHaveAPlace() {
        shadowOf(app).grantPermissions(VoltAgenda.PERMISSION)
        assertEquals(listOf("Atelier"), load().map { it.title })
        assertEquals(load(), VoltAgenda.latest)
        VoltAgenda.setOn(app, false)
        load()
        assertTrue(VoltAgenda.latest.isEmpty())
    }

    private fun screen(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    private fun sheet(a: AppCompatActivity, list: List<Appointment>, onGo: (Appointment) -> Unit = {}): View {
        val view = LayoutInflater.from(a).inflate(R.layout.volt_home_sheet, null)
        VoltAgendaSection.bind(view, list, {}, {}, onGo)
        return view
    }

    @Test
    fun aTapGoesToTheAppointment() {
        shadowOf(app).grantPermissions(VoltAgenda.PERMISSION)
        var gone: Appointment? = null
        val list = load()
        val rows = sheet(screen(), list) { gone = it }.findViewById<ViewGroup>(R.id.volt_sheet_agenda)
        assertEquals(1, rows.childCount)
        val summary = rows.getChildAt(0).findViewById<TextView>(R.id.volt_agenda_summary).text
        assertTrue(summary.toString(), summary.endsWith(" · $LECLERC"))
        rows.getChildAt(0).performClick()
        assertEquals(list.single(), gone)
    }

    @Test
    fun asksOnceAndCanBePutAway() {
        val a = screen()
        val asking = sheet(a, emptyList())
        assertTrue(asking.findViewById<View>(R.id.volt_sheet_agenda_hide).isVisible)
        assertEquals(1, asking.findViewById<ViewGroup>(R.id.volt_sheet_agenda).childCount)
        VoltAgenda.setOn(app, false)
        val hidden = sheet(a, emptyList())
        assertFalse(hidden.findViewById<View>(R.id.volt_sheet_agenda_header).isVisible)
        assertFalse(hidden.findViewById<View>(R.id.volt_sheet_agenda).isVisible)
    }

    /** Skipped unless VOLT_SCREENSHOTS_DIR is set. The appointments are test fixtures. */
    @Test
    fun screenshots() {
        val dir = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "agenda") }
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val now = System.currentTimeMillis()
        val list = listOf("Atelier" to LECLERC, "Dentiste" to "12 bis Av. de la Gare, 80000 Amiens, France")
            .mapIndexed { i, (title, where) ->
                val start = now + (i * 100 + 3) * H
                Appointment(title, AppointmentPlace.parse(where)!!, start, start + H, false)
            }
        for (theme in listOf("notnight", "night")) {
            for (font in listOf(1f, 2f)) {
                RuntimeEnvironment.setQualifiers("fr-rFR-w412dp-h915dp-port-$theme-xhdpi")
                RuntimeEnvironment.setFontScale(font)
                for (allowed in listOf(false, true)) {
                    shadowOf(app).run {
                        if (allowed) grantPermissions(VoltAgenda.PERMISSION) else denyPermissions(VoltAgenda.PERMISSION)
                    }
                    val a = screen()
                    a.setContentView(sheet(a, if (allowed) list else emptyList()))
                    File(dir, "$theme-f${font.toInt()}-${if (allowed) "list" else "ask"}.png").outputStream().use {
                        VoltScreenshots.capture(a.window.decorView).compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                }
            }
        }
    }

    private companion object {
        const val H = 3_600_000L
        const val LECLERC = "25 rue du Marechal Leclerc 62000 Arras"
    }
}
