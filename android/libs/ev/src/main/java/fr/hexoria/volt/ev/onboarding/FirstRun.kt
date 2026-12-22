package fr.hexoria.volt.ev.onboarding

/**
 * First-run steps, shared by Android and iOS. Only the last one is required: every other step can be
 * skipped, and navigation works without a profile, a vehicle, telemetry or a location permission.
 */
enum class FirstRunStep(val optional: Boolean) {
    PROFILE(true),
    VEHICLE(true),
    MAPS(true),
    TESTERS(true),
    READY(false),
}

/** What the device already has, so an existing install upgrading to the flow never repeats a step. */
data class FirstRunFacts(
    val hasProfile: Boolean = false,
    val hasVehicle: Boolean = false,
    val hasMaps: Boolean = false,
    val testersAnswered: Boolean = false,
)

/**
 * Where the person is in the first run. Saved as one line of text after each step, so closing the app
 * resumes at the same screen. A line that cannot be read starts the flow again rather than guessing.
 */
data class FirstRunState(
    val current: FirstRunStep = FirstRunStep.entries.first(),
    val done: Set<FirstRunStep> = emptySet(),
    val skipped: Set<FirstRunStep> = emptySet(),
    val finished: Boolean = false,
) {
    /** Steps still shown; one the device already satisfies is left out. */
    fun visible(facts: FirstRunFacts): List<FirstRunStep> = FirstRunStep.entries.filter { step ->
        when (step) {
            FirstRunStep.PROFILE -> !facts.hasProfile || step in done
            FirstRunStep.VEHICLE -> !facts.hasVehicle || step in done
            FirstRunStep.MAPS -> !facts.hasMaps || step in done
            FirstRunStep.TESTERS -> !facts.testersAnswered || step in done
            FirstRunStep.READY -> true
        }
    }

    /** The screen to show: the current one, or the first visible one after it. */
    fun screen(facts: FirstRunFacts): FirstRunStep? {
        if (finished) return null
        val steps = visible(facts)
        return steps.firstOrNull { it.ordinal >= current.ordinal } ?: steps.last()
    }

    /** 1-based position and count, for the step dots. */
    fun progress(facts: FirstRunFacts): Pair<Int, Int> {
        val steps = visible(facts)
        val at = screen(facts) ?: return steps.size to steps.size
        return steps.indexOf(at) + 1 to steps.size
    }

    fun complete(step: FirstRunStep, facts: FirstRunFacts): FirstRunState =
        moveOn(step, facts, copy(done = done + step, skipped = skipped - step))

    fun skip(step: FirstRunStep, facts: FirstRunFacts): FirstRunState {
        require(step.optional) { "$step cannot be skipped" }
        return moveOn(step, facts, copy(skipped = skipped + step, done = done - step))
    }

    fun back(facts: FirstRunFacts): FirstRunState {
        val steps = visible(facts)
        val at = screen(facts) ?: return this
        val previous = steps.getOrNull(steps.indexOf(at) - 1) ?: return this
        return copy(current = previous)
    }

    private fun moveOn(step: FirstRunStep, facts: FirstRunFacts, next: FirstRunState): FirstRunState {
        if (step == FirstRunStep.READY) return next.copy(current = step, finished = true)
        val steps = visible(facts)
        val following = steps.firstOrNull { it.ordinal > step.ordinal } ?: FirstRunStep.READY
        return next.copy(current = following)
    }

    /** Steps the person skipped and can still do later from Settings. */
    val laterInSettings: List<FirstRunStep> get() = FirstRunStep.entries.filter { it in skipped }

    fun encode(): String = listOf(
        FORMAT,
        "current=${current.name}",
        "done=${done.sorted().joinToString(",") { it.name }}",
        "skipped=${skipped.sorted().joinToString(",") { it.name }}",
        "finished=$finished",
    ).joinToString(";")

    companion object {
        const val FORMAT = "firstrun-1"

        fun decode(line: String?): FirstRunState {
            val parts = line?.split(';') ?: return FirstRunState()
            if (parts.firstOrNull() != FORMAT) return FirstRunState()
            val fields = parts.drop(1).mapNotNull { p ->
                p.indexOf('=').takeIf { it > 0 }?.let { p.substring(0, it) to p.substring(it + 1) }
            }.toMap()
            val current = step(fields["current"]) ?: return FirstRunState()
            val done = steps(fields["done"]) ?: return FirstRunState()
            val skipped = steps(fields["skipped"]) ?: return FirstRunState()
            val finished = fields["finished"]?.toBooleanStrictOrNull() ?: return FirstRunState()
            return FirstRunState(current, done, skipped - done, finished)
        }

        private fun step(name: String?): FirstRunStep? = FirstRunStep.entries.firstOrNull { it.name == name }

        private fun steps(list: String?): Set<FirstRunStep>? {
            if (list == null) return null
            if (list.isEmpty()) return emptySet()
            val names = list.split(',')
            val parsed = names.mapNotNull(::step)
            return if (parsed.size == names.size) parsed.toSet() else null
        }
    }
}
