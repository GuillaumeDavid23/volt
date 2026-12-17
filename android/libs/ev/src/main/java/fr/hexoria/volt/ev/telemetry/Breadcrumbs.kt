package fr.hexoria.volt.ev.telemetry

/**
 * Last records written before a crash, kept in memory only: time, type and a short summary. Attached to the crash
 * record so the server shows what happened just before.
 */
class Breadcrumbs(private val capacity: Int = DEFAULT_CAPACITY) {
    private val items = ArrayDeque<String>(capacity)

    @Synchronized
    fun add(timeMs: Long, type: String, summary: String) {
        if (items.size == capacity) items.removeFirst()
        items.addLast("$timeMs $type ${summary.take(MAX_SUMMARY)}")
    }

    @Synchronized
    fun snapshot(): List<String> = items.toList()

    companion object {
        const val DEFAULT_CAPACITY = 100
        private const val MAX_SUMMARY = 120
    }
}
