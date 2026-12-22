package fr.hexoria.volt.ev.packs

/**
 * What importing a pack file by hand does to the pack of the same id already on the phone. Campaign of 22/12: a
 * duplicate was announced as imported, an older file silently replaced a newer one and a pack of a later schema
 * got a generic error. [generated] is the pack's own date (meta), compared as ISO text like manifest versions.
 */
object PackImport {
    enum class Outcome {
        /** No pack of this id on the phone. */
        NEW,

        /** The very same file is installed: nothing to do. */
        SAME,

        /** Replaces an older or equally dated, different file. */
        REPLACES,

        /** Older than the installed pack: refused, the user deletes the installed one first to go back. */
        OLDER,
    }

    fun outcome(generated: String, sha256: String, installedGenerated: String?, installedSha256: String?): Outcome =
        when {
            installedSha256 == null -> Outcome.NEW
            sha256.equals(installedSha256, ignoreCase = true) -> Outcome.SAME
            installedGenerated != null && generated < installedGenerated -> Outcome.OLDER
            else -> Outcome.REPLACES
        }

    /** True when the file declares a pack schema newer than this app reads: an app update is needed. */
    fun needsAppUpdate(kind: String?, schema: Long?): Boolean {
        val known = DataPackKind.of(kind)?.schemas ?: return false
        return schema != null && known.isNotEmpty() && schema > known.max()
    }
}
