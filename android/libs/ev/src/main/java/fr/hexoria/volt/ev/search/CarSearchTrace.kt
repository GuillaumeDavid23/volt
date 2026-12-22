package fr.hexoria.volt.ev.search

/**
 * What happened between the Android Auto host and VoltNav during the last car search, to tell where a voice search
 * stops: the host sent no text, the search gave nothing, or results came. Only counts, lengths and times are kept,
 * never the text. Events go to [sink] (the local diagnostics file). Main thread only.
 */
class CarSearchTrace(private val clock: () -> Long, private val sink: (String) -> Unit) {
    /** How far the last car search went. */
    enum class Verdict { NEVER_OPENED, NO_TEXT, NO_ANSWER, NOTHING_FOUND, RESULTS }

    var verdict: Verdict = Verdict.NEVER_OPENED
        private set

    private var openedAt = 0L
    private var searchedAt = 0L
    private var changes = 0
    private var submits = 0
    private var templates = 0
    private var answered = false

    fun opened(withQuery: Boolean, host: String) {
        openedAt = clock()
        changes = 0
        submits = 0
        templates = 0
        verdict = if (withQuery) Verdict.NO_ANSWER else Verdict.NO_TEXT
        sink("aa.search opened${if (withQuery) " with a query" else ""}, host $host")
    }

    fun templateSent() {
        templates++
    }

    /** Only the first partial text is logged: one line per keystroke would push everything else out of the file. */
    fun textChanged(length: Int) {
        if (changes++ == 0) sink("aa.search first text after ${since(openedAt)} ms, $length chars")
    }

    fun submitted(length: Int, source: String) {
        submits++
        sink("aa.search submitted by $source after ${since(openedAt)} ms, $length chars")
    }

    fun searchStarted(started: Boolean) {
        searchedAt = clock()
        answered = false
        verdict = Verdict.NO_ANSWER
        if (!started) sink("aa.search refused by the search engine")
    }

    fun results(count: Int) {
        verdict = if (count > 0) Verdict.RESULTS else Verdict.NOTHING_FOUND
        if (answered) return
        answered = true
        sink("aa.search first answer after ${since(searchedAt)} ms, $count results")
    }

    fun hidden() {
        val counts = "$changes texts, $submits submits, $templates templates"
        sink("aa.search hidden after ${since(openedAt)} ms: $counts, $verdict")
    }

    /** A step of VoltNav's own voice input, such as a recognizer error code. */
    fun voice(step: String) = sink("aa.voice $step")

    private fun since(startMs: Long) = clock() - startMs
}
