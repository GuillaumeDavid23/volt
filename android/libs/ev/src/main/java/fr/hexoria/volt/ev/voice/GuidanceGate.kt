package fr.hexoria.volt.ev.voice

/**
 * Keeps VoltNav announcements quiet while Organic Maps says an instruction with the system voice, from the moment
 * the instruction is handed over: the engine reports its start a little later, and an announcement played in
 * between would cut it. Single-threaded.
 */
class GuidanceGate {
    private val audible = HashSet<String>()
    private var expectedUntilMs: Long? = null

    /** True from the hand-over of an instruction to the quiet after its last sentence. */
    var held = false
        private set

    val voiceBusy: Boolean get() = held || audible.isNotEmpty()

    val anyAudible: Boolean get() = audible.isNotEmpty()

    /** An instruction was handed to the system voice. Returns when to call [release], in ms from now. */
    fun onGuidance(nowMs: Long): Long {
        held = true
        expectedUntilMs = nowMs + START_MS
        return START_MS
    }

    /** [ours]: one of our own announcements on the system voice, which holds nothing. */
    fun onStarted(id: String, ours: Boolean) {
        audible += id
        if (ours) return
        held = true
        expectedUntilMs = null
    }

    /** Returns when to call [release], in ms from now, or null if nothing is to be released. */
    fun onEnded(id: String, nowMs: Long): Long? {
        audible -= id
        if (!held || audible.isNotEmpty()) return null
        return maxOf(GAP_MS, (expectedUntilMs ?: nowMs) - nowMs)
    }

    /** Returns true if the guidance is over and announcements may start. */
    fun release(nowMs: Long): Boolean {
        if (!held || audible.isNotEmpty() || expectedUntilMs?.let { nowMs < it } == true) return false
        held = false
        expectedUntilMs = null
        return true
    }

    companion object {
        /** An instruction that has not started by then will not be said (engine missing or refused). */
        const val START_MS = 3_000L

        /** Between two sentences of the same instruction ("tournez à droite", "puis tournez à gauche"). */
        const val GAP_MS = 300L
    }
}
