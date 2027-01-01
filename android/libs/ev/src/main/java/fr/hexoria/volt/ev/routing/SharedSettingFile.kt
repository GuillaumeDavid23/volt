package fr.hexoria.volt.ev.routing

import java.io.File
import java.io.IOException

/**
 * Small settings files of the writable directory, shared with the C++ core. That directory outlives the app on some
 * phones (uninstalled, restored or copied), its files then belong to an app that no longer exists: one that cannot be
 * read counts as absent, the app must still start.
 */
internal object SharedSettingFile {
    /** Null when [file] is absent or cannot be read; [onUnreadable] hears about the second case. */
    fun read(file: File, onUnreadable: (IOException) -> Unit): String? = try {
        if (file.isFile) file.readText() else null
    } catch (e: IOException) {
        onUnreadable(e)
        null
    }

    /** Through a temporary file, so the core never reads a half-written one. Also replaces an unreadable [file]. */
    @Throws(IOException::class)
    fun write(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.delete()
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("Cannot replace $file")
        }
    }
}
