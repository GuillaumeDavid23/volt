package fr.hexoria.volt.ev.search

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fast typing replayed (VoltNav 6.1, mission §4.3): one character every 150 ms, each search answering late in one
 * to three batches that interleave with the next searches, an online complement arriving after the text changed,
 * and a finger on the list at random times. Whatever the timing: only rows of the text last typed are shown, the
 * rows under the finger do not change until release, and the list ends on the last search.
 */
class StableResultsReplayTest {
    private class Event(val atMs: Long, val order: Int, val run: () -> Unit)

    /** Rows a search for [text] finds, named « text#n ». */
    private fun found(text: String, n: Int, source: ResultSource = ResultSource.LOCAL) = (0 until n).map { i ->
        val name = "$text#$i"
        ResultRow("$name/$source", name, 50.0 + i * 0.001, 2.0, source, name)
    }

    private fun replay(seed: Int, word: String) {
        val random = Random(seed)
        val s = StableResults<String>()
        val events = ArrayList<Event>()
        var current = ""
        var frozen: List<String>? = null
        fun add(at: Long, run: () -> Unit) {
            events += Event(at, events.size, run)
        }
        for (end in 2..word.length) {
            val text = word.substring(0, end)
            val generation = end.toLong()
            val startAt = end * KEYSTROKE_MS
            add(startAt) {
                current = text
                s.start(generation) { it.name.startsWith("$text#") }
            }
            val batches = 1 + random.nextInt(3)
            var at = startAt
            for (b in 1..batches) {
                at += random.nextLong(20, 600)
                val last = b == batches
                val rows = found(text, if (last) 6 else 2 + random.nextInt(3))
                val time = at
                add(time) { s.onLocal(generation, rows, time, last) }
            }
            add(at + random.nextLong(100, 2_000)) { s.onOnline(generation, found(text, 2, ResultSource.ONLINE)) }
        }
        var touchAt = random.nextLong(0, 300)
        while (touchAt < word.length * KEYSTROKE_MS + 2_500) {
            add(touchAt) {
                s.hold(true)
                frozen = s.shown.map { it.name }
            }
            touchAt += random.nextLong(50, 400)
            add(touchAt) {
                frozen = null
                s.hold(false)
            }
            touchAt += random.nextLong(100, 900)
        }
        events.sortWith(compareBy<Event>({ it.atMs }, { it.order }))
        for (e in events) {
            e.run()
            val shown = s.shown.map { it.name }
            frozen?.let { assertEquals("seed $seed at ${e.atMs} ms: the rows moved under the finger", it, shown) }
            if (frozen == null) {
                assertTrue(
                    "seed $seed at ${e.atMs} ms, « $current » typed: $shown",
                    shown.all { it.startsWith("$current#") },
                )
            }
        }
        assertTrue("seed $seed: the list ends on « $word »", s.shown.isNotEmpty())
        assertTrue(s.shown.all { it.name.startsWith("$word#") })
    }

    @Test
    fun fastTypingShowsOnlyTheLastTextAndNothingMovesUnderTheFinger() {
        for (seed in 1..200) {
            replay(seed, "lille")
            replay(seed, "hopital amiens")
        }
    }

    @Test
    fun aLetterTypedWithTheFingerOnTheListRemovesOldRowsOnlyOnRelease() {
        val s = StableResults<String>()
        s.start(1)
        s.onLocal(1, found("ho", 3), 0, last = true)
        s.hold(true)
        s.start(2) { it.name.startsWith("hop#") }
        assertEquals(listOf("ho#0", "ho#1", "ho#2"), s.shown.map { it.name })
        s.onLocal(2, found("hop", 2), 100, last = true)
        assertEquals(3, s.shown.size)
        assertTrue(s.hold(false))
        assertEquals(listOf("hop#0", "hop#1"), s.shown.map { it.name })
    }

    private companion object {
        const val KEYSTROKE_MS = 150L
    }
}
