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

        /** Replaces an older file. */
        REPLACES,

        /**
         * Another file of the same date (campaign of 22/12: a small test file silently replaced the full pack of the
         * same date): refused, the user deletes the installed one first.
         */
        SAME_DATE,

        /** Older than the installed pack: refused, the user deletes the installed one first to go back. */
        OLDER,
    }

    fun outcome(generated: String, sha256: String, installedGenerated: String?, installedSha256: String?): Outcome =
        when {
            installedSha256 == null -> Outcome.NEW
            sha256.equals(installedSha256, ignoreCase = true) -> Outcome.SAME
            installedGenerated != null && generated < installedGenerated -> Outcome.OLDER
            installedGenerated != null && generated == installedGenerated -> Outcome.SAME_DATE
            else -> Outcome.REPLACES
        }

    /** True when the file declares a pack schema newer than this app reads: an app update is needed. */
    fun needsAppUpdate(kind: String?, schema: Long?): Boolean {
        val known = DataPackKind.of(kind)?.schemas ?: return false
        return schema != null && known.isNotEmpty() && schema > known.max()
    }
}

/**
 * A places-osm layer (ODbL) is only used with the places core of its zone and of the same build (PACK_FORMAT §6,
 * DATA_CONTRACT `requires`): campaign of 22/12, a layer without its core or of another build was loaded anyway.
 */
object PackLayers {
    enum class Problem { NO_CORE, OTHER_BUILD }

    /** Builds absent from both files (packs up to q3g) are compatible; absent from one only is not. */
    fun problem(coreInstalled: Boolean, coreBuild: String?, layerBuild: String?): Problem? = when {
        !coreInstalled -> Problem.NO_CORE
        coreBuild.orEmpty() != layerBuild.orEmpty() -> Problem.OTHER_BUILD
        else -> null
    }

    /** What [problem] compares: meta.build, or for packs without it (up to q3g) their version and source date. */
    fun identity(build: String?, version: String?, sourceDate: String?): String? = when {
        build != null -> build
        version == null && sourceDate == null -> null
        else -> "version=${version.orEmpty()};source_date=${sourceDate.orEmpty()}"
    }
}
