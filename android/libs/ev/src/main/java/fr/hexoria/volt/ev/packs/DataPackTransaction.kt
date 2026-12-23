package fr.hexoria.volt.ev.packs

import java.io.File
import java.io.IOException

/**
 * Installs several packs as one unit (a places core and its places-osm layer): either all the new files are in use
 * or all the previous ones are, also after a failure, a full disk or the app being killed at any point.
 *
 * 1. The free space is checked first: what is left to download plus the decompressed sizes.
 * 2. Every file is downloaded and checked aside ([DataPackInstaller.prepare]); the installed packs are untouched.
 * 3. A journal is written, then each installed pack is moved to `.prev` and its staged file takes its place.
 * 4. [validate] (the native search opening the new files) decides: kept, `.prev` removed; refused, rolled back.
 *
 * [recover] must run before the native search opens the folder: it rolls back a switch the app did not finish or
 * validate, and completes the cleanup of a validated one. One transaction at a time per folder (the app's single
 * pack worker). Same Android-free design as [DataPackInstaller].
 *
 * @param freeBytes free space of the folder's volume.
 * @param validate opens the switched-in files the way the app will use them; false rolls everything back.
 * @param switchLock held while files are renamed, validated or recovered (the downloads run outside it): the app
 *   passes the object that guards its loading of the folder, so a reload never sees a half-switched folder.
 */
class DataPackTransaction(
    private val dir: File,
    private val installer: DataPackInstaller,
    private val freeBytes: () -> Long,
    private val validate: (List<File>) -> Boolean,
    private val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
    private val switchLock: Any = Any(),
) {
    class NotEnoughSpace(val needed: Long, val free: Long) :
        IOException("Not enough space for the update: $needed bytes needed, $free free")

    /** Bytes the update of [entries] needs on the volume before it starts. */
    fun neededBytes(entries: List<DataPackEntry>): Long =
        entries.sumOf { if (installer.isStaged(it)) 0L else installer.remainingDownload(it) + it.installedSize }

    /** Bytes of [entries] still to receive. */
    fun remainingDownload(entries: List<DataPackEntry>): Long = entries.sumOf { installer.remainingDownload(it) }

    /** Downloads, checks and switches in [entries] together. Returns the installed files. */
    @Throws(IOException::class)
    fun install(
        entries: List<DataPackEntry>,
        opener: DataPackInstaller.Opener,
        isCancelled: () -> Boolean = { false },
    ): List<File> {
        require(entries.isNotEmpty() && entries.map { it.fileName }.toSet().size == entries.size) {
            "One transaction installs distinct files"
        }
        recover()
        val staged = stage(entries, opener, isCancelled)
        return synchronized(switchLock) { switchIn(entries, staged) }
    }

    private fun switchIn(entries: List<DataPackEntry>, staged: List<File>): List<File> {
        val targets = entries.map { File(dir, it.fileName) }
        writeJournal(SWITCHING, targets.map { it.name to it.exists() })
        for ((from, to) in staged.zip(targets)) {
            // recover() above removed any leftover .prev, so the move cannot clobber one.
            if ((to.exists() && !rename(to, prevOf(to))) || !rename(from, to)) {
                abort("Cannot switch in ${to.name}: previous packs kept")
            }
        }
        writeJournal(SWITCHED, targets.map { it.name to prevOf(it).exists() })
        var ok = false
        try {
            ok = validate(targets)
        } finally {
            // Refused, or the native opening threw: the previous packs come back before anything reads the folder.
            if (!ok) recover()
        }
        if (!ok) throw IOException("The new packs cannot be opened: previous packs kept")
        writeJournal(VALIDATED, targets.map { it.name to false })
        recover()
        return targets
    }

    /**
     * Checks the space, then downloads and checks every file aside. A failure, a pause or a killed app leaves what was
     * received, `.part` and staged files, for the next try.
     */
    private fun stage(
        entries: List<DataPackEntry>,
        opener: DataPackInstaller.Opener,
        isCancelled: () -> Boolean,
    ): List<File> {
        val needed = neededBytes(entries)
        val free = freeBytes()
        if (needed > free) throw NotEnoughSpace(needed, free)
        val staged = entries.map { installer.prepare(it, opener, isCancelled) }
        if (isCancelled()) throw IOException("Cancelled")
        return staged
    }

    private fun abort(message: String): Nothing {
        recover()
        throw IOException(message)
    }

    /**
     * Finishes or undoes an interrupted transaction. Before validation, every file goes back to its previous
     * version (a file that had none is removed); after validation, only the `.prev` copies are removed.
     * Returns true when a transaction was found.
     */
    fun recover(): Boolean = synchronized(switchLock) { recoverLocked() }

    private fun recoverLocked(): Boolean {
        val journal = journalFile()
        File(dir, "$JOURNAL.tmp").delete()
        dropForgotten()
        if (!journal.exists()) {
            return false
        }
        val lines = journal.readLines().filter { it.isNotBlank() }
        val state = lines.firstOrNull()
        val files = lines.drop(1).map { it.substringBefore('\t') to (it.substringAfter('\t') == "1") }
        for ((name, hadPrevious) in files) {
            val target = File(dir, name)
            val prev = prevOf(target)
            when {
                state == VALIDATED -> prev.delete()

                prev.exists() -> {
                    target.delete()
                    rename(prev, target)
                }

                // No .prev: either the previous pack was never moved (still in place) or there was none.
                !hadPrevious -> target.delete()
            }
            File(dir, name + DataPackInstaller.STAGED).delete()
        }
        journal.delete()
        return true
    }

    /** Staged files of a download nobody went on with. */
    private fun dropForgotten() {
        val before = System.currentTimeMillis() - KEEP_STAGED_MS
        dir.listFiles { f -> f.name.endsWith(DataPackInstaller.STAGED) && f.lastModified() < before }
            ?.forEach { it.delete() }
    }

    private fun prevOf(target: File) = File(dir, target.name + PREV)

    private fun journalFile() = File(dir, JOURNAL)

    /** Written aside then renamed: a killed app leaves the old journal or the new one, never half of one. */
    private fun writeJournal(state: String, files: List<Pair<String, Boolean>>) {
        val tmp = File(dir, "$JOURNAL.tmp")
        tmp.writeText(state + "\n" + files.joinToString("") { (n, p) -> n + "\t" + (if (p) "1" else "0") + "\n" })
        if (!rename(tmp, journalFile())) {
            tmp.delete()
            throw IOException("Cannot write the update journal")
        }
    }

    companion object {
        const val JOURNAL = "packs-update.journal"
        const val PREV = ".prev"
        private const val KEEP_STAGED_MS = 7 * 24 * 3600_000L
        private const val SWITCHING = "switching"
        private const val SWITCHED = "switched"
        private const val VALIDATED = "validated"
    }
}
