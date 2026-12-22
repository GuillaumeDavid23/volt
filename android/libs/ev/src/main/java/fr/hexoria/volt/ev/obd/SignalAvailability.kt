package fr.hexoria.volt.ev.obd

/** What one car really provides for a signal of its profile, learnt from the answers. */
enum class SignalStatus {
    /** Not asked yet, or not enough answers to tell. */
    UNKNOWN,

    /** At least one plausible value was read. */
    AVAILABLE,

    /** The ECU keeps answering, but never a plausible value: wrong formula or another meaning on this car. */
    IMPLAUSIBLE,

    /** No answer or a refusal while the car answers other requests: this car does not provide it. */
    ABSENT,
}

/**
 * Tracks which signals of a profile a given car really provides, so a partially compatible car works with what it
 * has and the lab can show it. Thread-safe; reset when the adapter or the profile changes.
 */
class SignalAvailability(private val threshold: Int = MISSES_BEFORE_VERDICT) {
    private val valid = HashSet<Signal>()
    private val implausible = HashMap<Signal, Int>()
    private val silent = HashMap<Signal, Int>()
    private val undeclared = HashSet<Signal>()

    /** The request answered and [signal] decoded to a plausible value ([ok]) or not. */
    @Synchronized
    fun answered(signal: Signal, ok: Boolean) {
        if (ok) valid += signal else implausible[signal] = (implausible[signal] ?: 0) + 1
    }

    /**
     * The request for [signals] got no data or a refusal. Only counted when [carAwake] (another request answered
     * lately): a sleeping car answers nothing, which says nothing about the signal.
     */
    @Synchronized
    fun silent(signals: List<Signal>, carAwake: Boolean) {
        if (!carAwake) return
        signals.forEach { silent[it] = (silent[it] ?: 0) + 1 }
    }

    /** The car itself listed what it supports (service 01), and [signals] are not in it. */
    @Synchronized
    fun undeclared(signals: List<Signal>) {
        undeclared += signals
    }

    @Synchronized
    fun status(signal: Signal): SignalStatus = when {
        signal in valid -> SignalStatus.AVAILABLE
        signal in undeclared -> SignalStatus.ABSENT
        (implausible[signal] ?: 0) >= threshold -> SignalStatus.IMPLAUSIBLE
        (silent[signal] ?: 0) >= threshold -> SignalStatus.ABSENT
        else -> SignalStatus.UNKNOWN
    }

    /** Status of every signal of [profile], in the profile's order. */
    fun of(profile: ObdVehicleProfile): Map<Signal, SignalStatus> =
        profile.requests.flatMap { r -> r.signals.map { it.signal } }.associateWith { status(it) }

    private companion object {
        const val MISSES_BEFORE_VERDICT = 3
    }
}
