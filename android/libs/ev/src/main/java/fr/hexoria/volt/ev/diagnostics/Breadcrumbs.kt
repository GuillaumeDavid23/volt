package fr.hexoria.volt.ev.diagnostics

import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * What the app was doing just before it ended: a few states (graphics API in use, surfaces attached on the phone and
 * on Android Auto, Android Auto session…) and the last lifecycle events (surface created/changed/destroyed, render
 * paused/resumed, display switched, memory trims). The whole file is rewritten at each change, which is rare, so it
 * always holds a complete picture when the process aborts. No position, no address: only names and sizes.
 */
class Breadcrumbs(
    private val file: File,
    private val header: String,
    private val maxEvents: Int = DEFAULT_MAX_EVENTS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val events = ArrayDeque<String>()
    private val states = LinkedHashMap<String, String>()
    private val timeFormat =
        SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }

    @Volatile
    var failures = 0
        private set

    /** Message of the last failed write, for the diagnostics summary. */
    @Volatile
    var lastFailure: String? = null
        private set

    @Synchronized
    fun event(text: String) {
        add(text)
        flush()
    }

    /** Sets a state; an unchanged value writes nothing. A change is also recorded as an event. */
    @Synchronized
    fun state(key: String, value: String) {
        val clean = LogRedaction.redact(value)
        if (states[key] == clean) return
        states[key] = clean
        add("$key = $clean")
        flush()
    }

    @Synchronized
    fun render(): String = buildString {
        append(header.trimEnd()).append('\n')
        append("\nstate:\n")
        for ((k, v) in states) append("  ").append(k).append(": ").append(v).append('\n')
        append("\nlast ${events.size} events (UTC, oldest first):\n")
        for (e in events) append("  ").append(e).append('\n')
    }

    private fun add(text: String) {
        val line = text.replace('\n', ' ').let { if (it.length > MAX_EVENT_CHARS) it.take(MAX_EVENT_CHARS) else it }
        events.addLast("${timeFormat.format(Date(clock()))} ${LogRedaction.redact(line)}")
        while (events.size > maxEvents) events.removeFirst()
    }

    private fun flush() {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.writeText(render())
            if (!tmp.renameTo(file)) {
                file.delete()
                tmp.renameTo(file)
            }
        } catch (e: IOException) {
            failures++
            lastFailure = e.message
        }
    }

    companion object {
        const val DEFAULT_MAX_EVENTS = 80
        const val MAX_EVENT_CHARS = 200

        /** First lines of the file: they carry the pid that ties the file to an exit record. */
        fun header(pid: Int, startMs: Long, appVersion: String, device: String): String = buildString {
            appendLine("VoltNav breadcrumbs (local, last states and lifecycle events of one process)")
            appendLine("pid: $pid")
            appendLine("process start: ${DiagnosticFiles.iso(startMs)} ($startMs)")
            appendLine("app: $appVersion")
            appendLine("device: $device")
        }
    }
}
