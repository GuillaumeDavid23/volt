package fr.hexoria.volt.ev.telemetry

/**
 * Last records written before a crash: time, type and a short summary. Attached to the crash record so the server
 * shows what happened just before; VoltTelemetry also saves them to disk every few seconds so a native crash or a
 * system kill, which no handler sees, still has them at the next start.
 */
class Breadcrumbs(private val capacity: Int = DEFAULT_CAPACITY) {
    private val items = ArrayDeque<String>(capacity)

    /** Changes at every [add]: lets the writer skip saving an unchanged ring. */
    @Volatile
    var version: Long = 0L
        private set

    @Synchronized
    fun add(timeMs: Long, type: String, summary: String) {
        if (items.size == capacity) items.removeFirst()
        items.addLast("$timeMs $type ${summary.take(MAX_SUMMARY)}")
        version++
    }

    @Synchronized
    fun clear() {
        items.clear()
        version++
    }

    @Synchronized
    fun snapshot(): List<String> = items.toList()

    companion object {
        const val DEFAULT_CAPACITY = 100
        private const val MAX_SUMMARY = 120
    }
}
