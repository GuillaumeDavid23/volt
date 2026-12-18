package fr.hexoria.volt.ev.lifecycle

/**
 * Where VoltNav stands for the system: what the driver sees, and whether a trip is under way. Read by the memory and
 * OBD2 policies below; pure so their every case is tested on the JVM.
 */
data class AppPresence(
    /** An activity of the app is started (phone screen). */
    val appVisible: Boolean,
    /** An Android Auto session is open. */
    val carConnected: Boolean,
    val navigating: Boolean,
    /** A route is being prepared (planning), not guided yet. */
    val planning: Boolean = false,
)

/** Whether the OBD2 adapter keeps being read. */
object ObdKeepAlive {
    /**
     * Read while the driver can see the data (phone or Android Auto) or while guiding, even locked or with another
     * app in front; paused otherwise, so a phone left in a pocket does not keep the adapter and the radio busy.
     */
    @JvmStatic
    fun shouldRun(p: AppPresence): Boolean = p.navigating || p.appVisible || p.carConnected
}

/** What is released when Android reports memory pressure (ComponentCallbacks2.onTrimMemory). */
object MemoryTrim {
    /** ComponentCallbacks2 levels (stable values of the Android API). */
    const val TRIM_MEMORY_RUNNING_MODERATE = 5
    const val TRIM_MEMORY_RUNNING_LOW = 10
    const val TRIM_MEMORY_RUNNING_CRITICAL = 15
    const val TRIM_MEMORY_UI_HIDDEN = 20
    const val TRIM_MEMORY_BACKGROUND = 40
    const val TRIM_MEMORY_MODERATE = 60
    const val TRIM_MEMORY_COMPLETE = 80

    enum class Release {
        /** The neural voice model (VoltNav Natural, about 110 MB of ONNX graphs loaded in native memory). */
        VOICE_MODEL,
    }

    /**
     * Nothing is ever released while guiding or with Android Auto open: the guidance, its voice and the car screen
     * come first. Otherwise the voice model goes as soon as the app is out of sight, or on pressure while visible
     * and not planning; it is loaded again when the next guidance starts.
     */
    @JvmStatic
    fun release(level: Int, p: AppPresence): Set<Release> {
        if (p.navigating || p.carConnected) return emptySet()
        val hidden = !p.appVisible || level >= TRIM_MEMORY_UI_HIDDEN
        val pressure = level >= TRIM_MEMORY_RUNNING_LOW
        return when {
            hidden -> setOf(Release.VOICE_MODEL)
            pressure && !p.planning -> setOf(Release.VOICE_MODEL)
            else -> emptySet()
        }
    }
}
