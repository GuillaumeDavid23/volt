package fr.hexoria.volt.app.agenda

import android.content.Context
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltDepartureSheet
import fr.hexoria.volt.app.ui.home.HomeShortcut
import fr.hexoria.volt.ev.agenda.Appointment
import fr.hexoria.volt.ev.agenda.Appointments

/** « Rendez-vous » of the home sheet, and the shortcut of the next one on the bar of the map. */
internal object VoltAgendaSection {
    /**
     * The next appointments with a place; before the calendar is allowed, one row that asks for it ([onAllow]) and can
     * be put away for good ([onHide], back in the settings). Nothing without any appointment.
     */
    fun bind(
        view: View,
        appointments: List<Appointment>,
        onAllow: () -> Unit,
        onHide: () -> Unit,
        onGo: (Appointment) -> Unit,
    ) {
        val context = view.context
        val list = view.findViewById<ViewGroup>(R.id.volt_sheet_agenda)
        val ask = VoltAgenda.isOn(context) && !VoltAgenda.isAllowed(context)
        list.removeAllViews()
        if (ask) {
            val title = context.getString(R.string.volt_agenda_ask)
            row(list, title, context.getString(R.string.volt_agenda_ask_why), onAllow)
        } else {
            appointments.take(Appointments.MAX_SHOWN).forEach { a ->
                val where = context.getString(R.string.volt_agenda_when_where, time(context, a), a.place.query)
                row(list, a.title, where) { onGo(a) }
            }
        }
        val shown = list.childCount > 0
        list.isVisible = shown
        view.findViewById<View>(R.id.volt_sheet_agenda_header).isVisible = shown
        view.findViewById<View>(R.id.volt_sheet_agenda_hide).apply {
            isVisible = ask
            setOnClickListener { onHide() }
        }
    }

    private fun row(list: ViewGroup, title: String, summary: String, onClick: () -> Unit) {
        val row = LayoutInflater.from(list.context).inflate(R.layout.volt_agenda_row, list, false)
        row.findViewById<TextView>(R.id.volt_agenda_title).text = title
        row.findViewById<TextView>(R.id.volt_agenda_summary).text = summary
        row.setOnClickListener { onClick() }
        list.addView(row)
    }

    /** « 18:30 », « demain à 09:00 », « mar. 9 févr. à 09:00 »; the day alone when no hour is set. */
    internal fun time(context: Context, a: Appointment): String {
        if (!a.allDay) return VoltDepartureSheet.text(context, a.startMs)
        val day = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
        return DateUtils.formatDateTime(context, a.startMs, day)
    }

    fun chip(context: Context, a: Appointment, onGo: () -> Unit) = HomeShortcut(
        R.drawable.ic_volt_agenda,
        a.title,
        time(context, a),
        onClick = onGo,
    )
}
