package fr.hexoria.volt.ev.packs

/** A pack shipped in the APK (the national index): installed unless the phone already has a copy as recent. */
object BundledPack {
    /** [installed] and [bundled] are ISO dates (the pack's generation date); null when nothing is installed. */
    fun shouldInstall(installed: String?, bundled: String): Boolean = installed.isNullOrBlank() || installed < bundled
}
