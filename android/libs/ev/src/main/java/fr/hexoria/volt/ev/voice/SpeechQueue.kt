package fr.hexoria.volt.ev.voice

/** Identifies one announcement: the same key is never spoken twice. */
data class AnnouncementKey(val routeVersion: Int, val maneuverIndex: Int, val kind: AnnouncementKind)

/**
 * @param deadlineMs latest start that keeps the instruction useful; past it, a pending neural synthesis
 *   is abandoned for the system voice.
 * @param expiresAtMs past it the instruction is obsolete (manoeuvre passed) and is dropped unspoken.
 * @param replayIfInterrupted replay once if an interruption (call, focus loss) cuts it.
 */
data class SpeechRequest(
    val key: AnnouncementKey,
    val text: String,
    val deadlineMs: Long,
    val expiresAtMs: Long,
    val replayIfInterrupted: Boolean = key.kind.priority >= AnnouncementKind.MANEUVER_NOW.priority,
)

enum class DropReason { DUPLICATE, STALE_ROUTE, SUPERSEDED, EXPIRED, INTERRUPTED, MUTED, PREEMPTED }

/** What the Android layer must do. Actions are returned in order and must be executed in order. */
sealed interface SpeechAction {
    val request: SpeechRequest

    data class Synthesize(override val request: SpeechRequest) : SpeechAction

    data class CancelSynthesis(override val request: SpeechRequest) : SpeechAction

    data class Play(override val request: SpeechRequest, val source: SpeechSource) : SpeechAction

    data class Stop(override val request: SpeechRequest) : SpeechAction

    data class Dropped(override val request: SpeechRequest, val reason: DropReason) : SpeechAction
}

/**
 * Announcement scheduler, pure and single-threaded (drive it from one handler thread). Guarantees:
 * - one announcement plays at a time, highest priority first;
 * - an announcement key is spoken at most once, a late neural result after a fallback is ignored;
 * - a new manoeuvre supersedes the queued ones before it of the same or lower priority, a route change drops
 *   everything queued;
 * - a pending synthesis past its deadline falls back to the system voice; an expired request is dropped;
 * - while held (phone call, focus lost), nothing starts; on resume, expired requests are dropped;
 * - an urgent request ([URGENT_PRIORITY]: act now, arrival, low battery) cuts a secondary one being said. The
 *   cut request is said again once afterwards if it is an EV announcement still valid; a cut manoeuvre
 *   preview is obsolete and dropped.
 *
 * Call [tick] regularly (every location update is enough) so deadlines are enforced.
 */
class SpeechQueue(private val nowMs: () -> Long) {
    companion object {
        val URGENT_PRIORITY = AnnouncementKind.MANEUVER_NOW.priority

        /** Time left to the system voice to start saying an instruction the chosen engine did not finish. */
        const val RETRY_MS = 2_000L
    }

    private enum class State { SYNTHESIZING, READY, PLAYING }

    private class Entry(
        val request: SpeechRequest,
        var source: SpeechSource,
        var state: State,
        var replayed: Boolean = false,
        var expiresAtMs: Long = request.expiresAtMs,
    )

    private val entries = LinkedHashMap<AnnouncementKey, Entry>()
    private val done = HashSet<AnnouncementKey>()
    private var routeVersion = 0
    private var held = false

    val playing: SpeechRequest? get() = entries.values.firstOrNull { it.state == State.PLAYING }?.request
    val pendingCount: Int get() = entries.size

    fun isPending(key: AnnouncementKey): Boolean = key in entries

    fun submit(request: SpeechRequest, source: SpeechSource): List<SpeechAction> {
        val out = mutableListOf<SpeechAction>()
        val key = request.key
        when {
            key in done || key in entries -> return listOf(SpeechAction.Dropped(request, DropReason.DUPLICATE))

            key.routeVersion != routeVersion -> return listOf(SpeechAction.Dropped(request, DropReason.STALE_ROUTE))

            source == SpeechSource.NONE -> {
                done += key
                return listOf(SpeechAction.Dropped(request, DropReason.MUTED))
            }
        }
        // A newer instruction replaces older queued ones of the same or lower priority. An older "act now"
        // instruction is never replaced by a newer preview: it plays first, or expires.
        entries.values.filter {
            it.state != State.PLAYING &&
                it.request.key.maneuverIndex < key.maneuverIndex &&
                it.request.key.kind.priority <= key.kind.priority
        }.forEach { drop(it, DropReason.SUPERSEDED, out) }
        if (source == SpeechSource.NEURAL) {
            entries[key] = Entry(request, source, State.SYNTHESIZING)
            out += SpeechAction.Synthesize(request)
        } else {
            entries[key] = Entry(request, source, State.READY)
        }
        pump(out)
        return out
    }

    /** Neural audio is ready (or failed). Ignored if the request already fell back or was dropped. */
    fun onSynthesized(key: AnnouncementKey, success: Boolean): List<SpeechAction> {
        val e = entries[key]?.takeIf { it.state == State.SYNTHESIZING } ?: return emptyList()
        e.state = State.READY
        if (!success) e.source = SpeechSource.SYSTEM
        return mutableListOf<SpeechAction>().also { pump(it) }
    }

    fun onPlaybackDone(key: AnnouncementKey): List<SpeechAction> {
        val e = entries[key]?.takeIf { it.state == State.PLAYING } ?: return emptyList()
        entries.remove(key)
        done += e.request.key
        return mutableListOf<SpeechAction>().also { pump(it) }
    }

    /**
     * Playback failed (engine error): say it once more with the system voice. It started in time but may fail near
     * its expiry, so it gets [RETRY_MS] more. A newer instruction already waiting replaces it.
     */
    fun onPlaybackFailed(key: AnnouncementKey): List<SpeechAction> {
        val e = entries[key]?.takeIf { it.state == State.PLAYING } ?: return emptyList()
        val out = mutableListOf<SpeechAction>()
        if (e.source == SpeechSource.SYSTEM) {
            entries.remove(key)
            done += key
        } else {
            e.source = SpeechSource.SYSTEM
            e.state = State.READY
            e.expiresAtMs = maxOf(e.expiresAtMs, nowMs() + RETRY_MS)
            if (key.kind.isManeuver && entries.keys.any { it.replacesManeuver(key) }) {
                drop(e, DropReason.SUPERSEDED, out)
            }
        }
        pump(out)
        return out
    }

    /** The car went past this manoeuvre: anything about it, or before it, is obsolete. */
    fun onManeuverPassed(routeVersion: Int, maneuverIndex: Int): List<SpeechAction> {
        val out = mutableListOf<SpeechAction>()
        for (e in entries.values.toList()) {
            val k = e.request.key
            if (k.routeVersion != routeVersion || k.maneuverIndex > maneuverIndex) continue
            if (e.state == State.PLAYING) {
                out += SpeechAction.Stop(e.request)
                entries.remove(k)
                done += k
            } else {
                drop(e, DropReason.EXPIRED, out)
            }
        }
        pump(out)
        return out
    }

    /** Recalculation or new route: whatever was queued or playing may now be wrong. */
    fun onRouteChanged(newVersion: Int): List<SpeechAction> {
        val out = mutableListOf<SpeechAction>()
        routeVersion = newVersion
        for (e in entries.values.toList()) {
            if (e.state == State.PLAYING) {
                out += SpeechAction.Stop(e.request)
                entries.remove(e.request.key)
            } else {
                drop(e, DropReason.STALE_ROUTE, out)
            }
        }
        done.clear()
        return out
    }

    /** Phone call or audio focus lost: stop now, keep urgent instructions for later. */
    fun hold(): List<SpeechAction> {
        held = true
        val out = mutableListOf<SpeechAction>()
        val e = entries.values.firstOrNull { it.state == State.PLAYING } ?: return out
        out += SpeechAction.Stop(e.request)
        if (e.request.replayIfInterrupted && !e.replayed) {
            e.replayed = true
            e.state = State.READY
        } else {
            entries.remove(e.request.key)
            done += e.request.key
            out += SpeechAction.Dropped(e.request, DropReason.INTERRUPTED)
        }
        return out
    }

    fun resume(): List<SpeechAction> {
        held = false
        return mutableListOf<SpeechAction>().also { pump(it) }
    }

    fun tick(): List<SpeechAction> = mutableListOf<SpeechAction>().also { pump(it) }

    private fun AnnouncementKey.replacesManeuver(older: AnnouncementKey) =
        kind.isManeuver && maneuverIndex > older.maneuverIndex && kind.priority >= older.kind.priority

    private fun pump(out: MutableList<SpeechAction>) {
        val now = nowMs()
        for (e in entries.values.toList()) {
            if (e.state == State.PLAYING) continue
            if (now > e.expiresAtMs) {
                drop(e, DropReason.EXPIRED, out)
            } else if (e.state == State.SYNTHESIZING && now >= e.request.deadlineMs) {
                out += SpeechAction.CancelSynthesis(e.request)
                e.source = SpeechSource.SYSTEM
                e.state = State.READY
            }
        }
        if (held) return
        val current = entries.values.firstOrNull { it.state == State.PLAYING }
        if (current != null) {
            if (!preempt(current, out)) return
        }
        val next =
            entries.values.filter { it.state == State.READY }.maxByOrNull { it.request.key.kind.priority } ?: return
        next.state = State.PLAYING
        out += SpeechAction.Play(next.request, next.source)
    }

    /** Cuts [current] if an urgent request waits and [current] is not urgent. Returns true if it was cut. */
    private fun preempt(current: Entry, out: MutableList<SpeechAction>): Boolean {
        if (current.request.key.kind.priority >= URGENT_PRIORITY) return false
        val urgent = entries.values.any { it.state == State.READY && it.request.key.kind.priority >= URGENT_PRIORITY }
        if (!urgent) return false
        out += SpeechAction.Stop(current.request)
        if (current.request.key.kind.isAdvice && !current.replayed) {
            current.replayed = true
            current.state = State.READY
        } else {
            out += SpeechAction.Dropped(current.request, DropReason.PREEMPTED)
            entries.remove(current.request.key)
            done += current.request.key
        }
        return true
    }

    private fun drop(e: Entry, reason: DropReason, out: MutableList<SpeechAction>) {
        if (e.state == State.SYNTHESIZING) out += SpeechAction.CancelSynthesis(e.request)
        out += SpeechAction.Dropped(e.request, reason)
        entries.remove(e.request.key)
        done += e.request.key
    }
}
