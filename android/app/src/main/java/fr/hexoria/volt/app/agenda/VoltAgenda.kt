package fr.hexoria.volt.app.agenda

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.agenda.Appointment
import fr.hexoria.volt.ev.agenda.Appointments
import fr.hexoria.volt.ev.agenda.CalendarEvent
import java.time.ZoneId
import java.util.concurrent.Executors

/**
 * The next appointments of the phone's calendar that say where they are. Read only, on the phone, once the driver
 * allowed it; nothing is stored, logged nor sent.
 */
object VoltAgenda {
    const val KEY_ON = "volt_agenda"
    private const val KEY_REFUSED = "volt_agenda_refused"
    const val PERMISSION = Manifest.permission.READ_CALENDAR
    private const val TAG = "VoltAgenda"
    private const val DAY_MS = 24 * 3_600_000L
    private val COLUMNS = arrayOf(
        Instances.TITLE,
        Instances.EVENT_LOCATION,
        Instances.BEGIN,
        Instances.END,
        Instances.ALL_DAY,
        Instances.STATUS,
        Instances.SELF_ATTENDEE_STATUS,
    )

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "VoltAgenda") }

    /** The last reading, for the bar of the map, which cannot wait. Main thread. */
    internal var latest: List<Appointment> = emptyList()
        private set

    /** The driver wants them, allowed or not yet. */
    fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, true)

    fun setOn(context: Context, on: Boolean) = prefs(context).edit { putBoolean(KEY_ON, on) }

    internal fun wasRefused(context: Context): Boolean = prefs(context).getBoolean(KEY_REFUSED, false)

    internal fun onAnswer(context: Context, granted: Boolean) =
        prefs(context).edit { putBoolean(KEY_REFUSED, !granted) }

    fun isAllowed(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun isRead(context: Context): Boolean = isOn(context) && isAllowed(context)

    /** Gives the appointments on the main thread: at once when there is nothing to read. */
    fun load(context: Context, onReady: (List<Appointment>) -> Unit) {
        val app = context.applicationContext
        if (!isRead(app)) {
            latest = emptyList()
            onReady(latest)
            return
        }
        worker.execute {
            val now = System.currentTimeMillis()
            // The kind of failure only: a message could quote the calendar.
            val found = runCatching { Appointments.upcoming(read(app, now), now, ZoneId.systemDefault()) }
                .onFailure { Log.w(TAG, "Calendar not read: ${it.javaClass.simpleName}") }
                .getOrDefault(emptyList())
            main.post {
                latest = if (isRead(app)) found else emptyList()
                onReady(latest)
            }
        }
    }

    /** From yesterday: whole days are kept in UTC, and [Appointments] leaves out what is over. */
    private fun read(context: Context, nowMs: Long): List<CalendarEvent> {
        val span = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, nowMs - DAY_MS)
            ContentUris.appendId(it, nowMs + Appointments.DAYS_AHEAD * DAY_MS)
        }.build()
        // Only the calendars the person displays in their own calendar app.
        val events = mutableListOf<CalendarEvent>()
        context.contentResolver.query(span, COLUMNS, "${Instances.VISIBLE} = 1", null, Instances.BEGIN)?.use { c ->
            fun column(name: String) = c.getColumnIndexOrThrow(name)
            while (c.moveToNext()) {
                events += CalendarEvent(
                    title = c.getString(column(Instances.TITLE)),
                    location = c.getString(column(Instances.EVENT_LOCATION)),
                    startMs = c.getLong(column(Instances.BEGIN)),
                    endMs = c.getLong(column(Instances.END)),
                    allDay = c.getInt(column(Instances.ALL_DAY)) != 0,
                    off = c.getInt(column(Instances.STATUS)) == Events.STATUS_CANCELED ||
                        c.getInt(column(Instances.SELF_ATTENDEE_STATUS)) == Attendees.ATTENDEE_STATUS_DECLINED,
                )
            }
        }
        return events
    }

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
