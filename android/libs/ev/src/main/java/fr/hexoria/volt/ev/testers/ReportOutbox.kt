package fr.hexoria.volt.ev.testers

import java.io.File
import java.io.IOException

/**
 * Reports waiting for the network, one file each (`<id>.json`), kept until the server says it has them. Bounded: a
 * tester who never sends loses the oldest first. The server knows ids it already has, so sending twice is harmless.
 */
class ReportOutbox(private val dir: File, private val max: Int = MAX) {
    /** False when the disk refuses it: the screen keeps what was typed. */
    @Synchronized
    fun add(id: String, body: String): Boolean = try {
        dir.mkdirs()
        val tmp = File(dir, "$id.tmp")
        tmp.writeText(body)
        val ok = tmp.renameTo(File(dir, "$id.json"))
        pending().dropLast(max).forEach { it.delete() }
        ok
    } catch (@Suppress("SwallowedException") e: IOException) {
        false
    }

    @Synchronized
    fun pending(): List<File> = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().sortedBy { it.lastModified() }

    /** Sends what waits, oldest first. Stops when the server cannot be reached; true once nothing waits. */
    fun flush(send: (String) -> TesterReply): Boolean {
        for (f in pending()) {
            val body = try {
                f.readText()
            } catch (@Suppress("SwallowedException") e: IOException) {
                continue
            }
            when (val r = send(body)) {
                is TesterReply.Ok -> f.delete()

                // Refused for good (malformed, too large). A lost access or a daily limit leaves it for later.
                is TesterReply.Refused -> if (r.status in LATER) return false else f.delete()

                TesterReply.Unreachable -> return false
            }
        }
        return true
    }

    @Synchronized
    fun clear() {
        dir.listFiles().orEmpty().forEach { it.delete() }
    }

    private companion object {
        const val MAX = 50
        val LATER = setOf(401, 403, 429)
    }
}
