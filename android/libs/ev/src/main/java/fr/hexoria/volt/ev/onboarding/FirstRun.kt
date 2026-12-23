package fr.hexoria.volt.ev.onboarding

/**
 * First-run screens, shared by Android and iOS: a word of presentation with the choice to join the testers, the
 * vehicle, the maps, then the map itself. Every screen can be passed: navigation needs neither an account, nor a
 * vehicle, nor a location permission.
 */
enum class FirstRunStep { WELCOME, VEHICLE, MAPS }

/** What the phone already has, so an existing install only sees what it lacks. */
data class FirstRunFacts(
    val hasVehicle: Boolean = false,
    /** The map of where the phone is; any map when its position is unknown. One still on its way is not there. */
    val hasMaps: Boolean = false,
    /** The build has a tester programme and this phone is not in it. */
    val testersOpen: Boolean = false,
)

/**
 * Where the person is in the first run. Saved as one line of text after each screen, so closing the app resumes at
 * the same place. A line that cannot be read starts again rather than guessing.
 */
data class FirstRunState(
    val current: FirstRunStep = FirstRunStep.entries.first(),
    /** Passed or done: still reachable with "back", even once the phone has the vehicle or the map. */
    val answered: Set<FirstRunStep> = emptySet(),
    val finished: Boolean = false,
) {
    fun visible(facts: FirstRunFacts): List<FirstRunStep> = FirstRunStep.entries.filter { step ->
        step in answered || when (step) {
            FirstRunStep.WELCOME -> facts.testersOpen || (!facts.hasVehicle && !facts.hasMaps)
            FirstRunStep.VEHICLE -> !facts.hasVehicle
            FirstRunStep.MAPS -> !facts.hasMaps
        }
    }

    /** The screen to show, null when only the map is left. */
    fun screen(facts: FirstRunFacts): FirstRunStep? =
        if (finished) null else visible(facts).firstOrNull { it >= current }

    /** 1-based position and count, for the progress mark. */
    fun progress(facts: FirstRunFacts): Pair<Int, Int> {
        val steps = visible(facts)
        val at = screen(facts) ?: return steps.size to steps.size
        return steps.indexOf(at) + 1 to steps.size
    }

    /** The current screen was answered, whatever the answer. */
    fun next(facts: FirstRunFacts): FirstRunState {
        val at = screen(facts) ?: return copy(finished = true)
        val after = copy(answered = answered + at)
        val following = after.visible(facts).firstOrNull { it > at } ?: return after.copy(finished = true)
        return after.copy(current = following)
    }

    /** The screen before, null on the first one. */
    fun back(facts: FirstRunFacts): FirstRunState? {
        val at = screen(facts) ?: return null
        return visible(facts).lastOrNull { it < at }?.let { copy(current = it) }
    }

    fun encode(): String = listOf(
        FORMAT,
        "current=${current.name}",
        "answered=${answered.sorted().joinToString(",") { it.name }}",
        "finished=$finished",
    ).joinToString(";")

    companion object {
        const val FORMAT = "firstrun-2"

        fun decode(line: String?): FirstRunState {
            val parts = line?.split(';') ?: return FirstRunState()
            if (parts.first() != FORMAT) return FirstRunState()
            val fields = parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val current = step(fields["current"]) ?: return FirstRunState()
            val names = fields["answered"]?.split(',')?.filter { it.isNotEmpty() } ?: return FirstRunState()
            val answered = names.mapNotNull(::step).toSet()
            val finished = fields["finished"]?.toBooleanStrictOrNull() ?: return FirstRunState()
            return if (answered.size == names.size) FirstRunState(current, answered, finished) else FirstRunState()
        }

        private fun step(name: String?): FirstRunStep? = FirstRunStep.entries.firstOrNull { it.name == name }
    }
}
