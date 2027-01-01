package fr.hexoria.volt.ev.smart

import kotlin.math.max

/** What VoltNav may propose during a trip. The order is the one of importance. */
enum class LiveTopic(val urgent: Boolean = false, internal val holdMs: Long = LiveAdvice.HOLD_MS) {
    /** The next charger is out of service, or the battery no longer reaches it. */
    CHARGER_DOWN(urgent = true),
    CHARGE_NEEDED(urgent = true),

    /** [fr.hexoria.volt.ev.charge.SpareChargeWatch] already waited: the exit may be a few kilometres ahead. */
    CHARGE_USELESS(holdMs = 0),
    BETTER_CHARGER,
    FASTER_ROUTE,
    CHEAPER_ROUTE,
    SLOWER_SPEED,
}

/**
 * One proposal found by the engines in guidance.
 *
 * @param target what it is about (a charger, a route): refusing it says nothing of the others.
 * @param savedS time gained, [savedEur] money saved for sure ([Saving.sureEur]), 0 when none.
 */
data class LiveProposal(val topic: LiveTopic, val target: String, val savedS: Double = 0.0, val savedEur: Double = 0.0)

/**
 * Decides when a proposal may disturb the driver. It never changes a route or a stop: it only lets the question be
 * asked, by the same cards as the 6.2 (docs/volt/PLANIFICATEUR_INTELLIGENT.md, « En roulant »).
 *
 * A proposal must bring enough, hold for a while (a gain that comes and goes is noise), and respect the last question
 * and the refusals. An urgent topic only waits for a refusal of the same thing. The state can be saved and restored,
 * so an app killed and taken up again does not ask twice.
 */
class LiveAdvice(saved: String? = null) {
    private class Refusal(val atMs: Long, val savedS: Double, val savedEur: Double)

    private val since = HashMap<Pair<LiveTopic, String>, Long>()
    private val refused = HashMap<Pair<LiveTopic, String>, Refusal>()
    private var lastAskedMs: Long? = null

    init {
        saved?.lineSequence()?.forEach(::restore)
    }

    /**
     * The proposal to ask now among those [found] this time, or null. To call at each new estimate, with an empty
     * list when there is nothing: what is no longer found starts over.
     */
    fun next(found: List<LiveProposal>, nowMs: Long): LiveProposal? {
        val keys = found.map { it.topic to it.target }.toSet()
        since.keys.retainAll(keys)
        keys.forEach { since.putIfAbsent(it, nowMs) }
        return found.filter { ready(it, nowMs) }
            .minWithOrNull(compareBy({ it.topic }, { -it.savedS - it.savedEur * TripStyle.SMART.secondsPerEuro }))
    }

    private fun ready(p: LiveProposal, nowMs: Long): Boolean {
        val key = p.topic to p.target
        refused[key]?.let { if (!muchBetter(p, it, nowMs)) return false }
        if (p.topic.urgent) return true
        val quiet = lastAskedMs?.let { nowMs - it >= QUIET_MS } ?: true
        val held = nowMs - (since[key] ?: nowMs) >= p.topic.holdMs
        return quiet && held && worth(p)
    }

    private fun worth(p: LiveProposal): Boolean = when (p.topic) {
        LiveTopic.CHARGE_USELESS -> true
        LiveTopic.CHEAPER_ROUTE, LiveTopic.SLOWER_SPEED -> p.savedEur >= MIN_EUR || p.savedS >= MIN_S
        else -> p.savedS >= MIN_S
    }

    /** A refusal holds until the end of the trip, unless what was refused becomes a clearly better offer. */
    private fun muchBetter(p: LiveProposal, r: Refusal, nowMs: Long): Boolean {
        if (nowMs - r.atMs < AGAIN_MS) return false
        val time = p.savedS >= max(MIN_S, r.savedS * AGAIN_RATIO)
        val money = p.savedEur >= max(MIN_EUR, r.savedEur * AGAIN_RATIO)
        return p.topic.urgent || time || money
    }

    fun asked(nowMs: Long) {
        lastAskedMs = nowMs
    }

    fun refused(p: LiveProposal, nowMs: Long) {
        refused[p.topic to p.target] = Refusal(nowMs, p.savedS, p.savedEur)
    }

    /** One line per fact, for [LiveAdvice] of the trip taken up. */
    fun save(): String = buildString {
        lastAskedMs?.let { append("asked\t").append(it) }
        refused.forEach { (key, r) ->
            if (isNotEmpty()) append('\n')
            append(listOf("no", key.first.name, key.second, r.atMs, r.savedS, r.savedEur).joinToString("\t"))
        }
    }

    private fun restore(line: String) {
        val f = line.split('\t')
        when {
            f.size == ASKED_FIELDS && f[0] == "asked" -> lastAskedMs = f[1].toLongOrNull()

            f.size == REFUSED_FIELDS && f[0] == "no" -> {
                val topic = LiveTopic.entries.firstOrNull { it.name == f[1] } ?: return
                val at = f[3].toLongOrNull() ?: return
                refused[topic to f[2]] = Refusal(at, f[4].toDoubleOrNull() ?: 0.0, f[5].toDoubleOrNull() ?: 0.0)
            }
        }
    }

    companion object {
        /** What a question is worth: under it the driver is left alone. */
        const val MIN_S = 5 * 60.0
        const val MIN_EUR = 3.0

        /** A gain must last this long before it is told. */
        const val HOLD_MS = 90_000L

        /** Between two questions that are not urgent. */
        const val QUIET_MS = 10 * 60_000L

        /** A refused offer comes back after this, and only if it became twice as good. */
        const val AGAIN_MS = 20 * 60_000L
        const val AGAIN_RATIO = 2.0

        private const val ASKED_FIELDS = 2
        private const val REFUSED_FIELDS = 6
    }
}
