package fr.hexoria.volt.app.obd

import android.content.Context
import fr.hexoria.volt.ev.obd.ObdCsv
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Appends OBD2 readings to one CSV file per day in the app's private storage (`files/obd/`), so a trip can be
 * analysed afterwards even if the app was killed. Files older than [KEEP_DAYS] are deleted. Called on the OBD thread.
 */
class ObdReadingsStore(context: Context) {
    private val dir = File(context.filesDir, "obd").apply { mkdirs() }
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    init {
        Thread({ prune() }, "volt-obd-prune").start()
    }

    @Synchronized
    fun append(line: String) {
        val file = File(dir, "voltnav-obd-${dayFormat.format(Date())}.csv")
        if (!file.exists()) file.writeText(ObdCsv.HEADER + "\n")
        file.appendText(line + "\n")
    }

    fun files(): List<File> = dir.listFiles { f -> f.name.endsWith(".csv") }.orEmpty().sortedBy { it.name }

    @Synchronized
    fun clear() = files().forEach { it.delete() }

    private fun prune() {
        val limit = System.currentTimeMillis() - KEEP_DAYS * DAY_MS
        files().filter { it.lastModified() < limit }.forEach { it.delete() }
    }

    private companion object {
        const val KEEP_DAYS = 30L
        const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
