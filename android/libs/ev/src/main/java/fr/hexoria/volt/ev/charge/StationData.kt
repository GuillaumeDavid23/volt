package fr.hexoria.volt.ev.charge

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Where the charger list (IRVE pack) stands. Planning charging stops needs it; the route itself does not, so the
 * router may work while it loads, and the preparation waits for [Available] before it plans (campaign 4, N1: route
 * built 120 ms before the pack, no plan ever followed).
 */
sealed interface StationData {
    /** The pack (downloaded update or the one in the app) is being read. */
    data object Loading : StationData

    /** [count] stations of the pack dated [version] can be planned with. */
    data class Available(val count: Int, val version: String?) : StationData

    /** No usable pack: none readable, or an empty one. */
    data class Unavailable(val reason: String) : StationData

    /** Reading the pack failed. */
    data class Error(val message: String) : StationData

    companion object {
        /** A loaded pack: available only with at least one station. */
        @JvmStatic
        fun loaded(count: Int, version: String?): StationData =
            if (count > 0) Available(count, version) else Unavailable("empty pack")
    }
}

/**
 * The one observable [StationData] of the app. A listener gets the current state as soon as it is added, then every
 * change: whichever comes first, the route or the charger list, no transition is missed.
 */
class StationDataStatus {
    @Volatile
    var state: StationData = StationData.Loading
        private set

    private val listeners = CopyOnWriteArrayList<(StationData) -> Unit>()

    fun set(newState: StationData) {
        state = newState
        listeners.forEach { it(newState) }
    }

    /** Delivers the current state at once, then every change. */
    fun addListener(listener: (StationData) -> Unit) {
        listeners += listener
        listener(state)
    }

    fun removeListener(listener: (StationData) -> Unit) {
        listeners -= listener
    }

    /**
     * « Réessayer »: back to [StationData.Loading] after a failure. True when the caller must read the pack again;
     * false while it loads or once it is available (nothing to retry).
     */
    @Synchronized
    fun retry(): Boolean {
        val failed = state is StationData.Unavailable || state is StationData.Error
        if (failed) set(StationData.Loading)
        return failed
    }
}
