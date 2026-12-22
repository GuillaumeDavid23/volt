package fr.hexoria.volt.app.testers

import android.content.Context
import android.view.View
import android.widget.Toast
import app.organicmaps.R

/** One tap while driving, nothing to read or type: the moment is kept on the phone and described on arrival. */
object VoltTesterMarks {
    @JvmStatic
    fun mark(context: Context) {
        val store = TesterStore(context)
        store.markers = store.markers + ReportContext.now(context)
        Toast.makeText(context, R.string.volt_testers_mark_done, Toast.LENGTH_SHORT).show()
    }

    fun forget(context: Context, timeMs: Long) {
        val store = TesterStore(context)
        store.markers = store.markers.filter { it.timeMs != timeMs }
    }

    /** The navigation command, for testers only. */
    fun bind(command: View, done: () -> Unit) {
        command.visibility = if (VoltTesters.tester(command.context)) View.VISIBLE else View.GONE
        command.setOnClickListener {
            mark(it.context)
            done()
        }
    }
}
