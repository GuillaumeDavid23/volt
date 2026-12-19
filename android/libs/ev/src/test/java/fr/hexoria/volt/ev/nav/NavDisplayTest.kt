package fr.hexoria.volt.ev.nav

import fr.hexoria.volt.ev.nav.NavDisplay.EnergyLayout
import fr.hexoria.volt.ev.ui.EnergyStrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavDisplayTest {
    private val min = 60L
    private val now = 1_000_000L

    private val labels = object : NavDisplay.StepLabels {
        override val unnamed = "Next charging stop"

        override fun km(km: Int) = "$km km"

        override fun plannedSoc(percent: Int) = "$percent % planned"

        override fun arrival(epochMs: Long) = "arr. ${epochMs / 1000}"

        override fun charge(seconds: Long) = "⚡ ${seconds / 60} min"
    }

    private fun summary(stops: List<StopAhead>, remainingKm: Double? = 691.0) =
        NavTripSummary.compute(now, 6 * 3600L, remainingKm, stops)

    private val lidl = StopAhead("Lidl", 155.0, 15.0, 30 * min)
    private val ionity = StopAhead("Ionity", 400.0, 12.0, 40 * min)

    @Test
    fun trioWithChargingStopsAhead() {
        assertEquals(EnergyLayout.TRIO, NavDisplay.layout(summary(listOf(lidl, ionity)), hasNow = true, hasDest = true))
        // Even without a battery reading, the stop ahead is a plan figure worth showing.
        assertEquals(EnergyLayout.TRIO, NavDisplay.layout(summary(listOf(lidl)), hasNow = false, hasDest = false))
    }

    @Test
    fun simpleOnDirectTrip() {
        assertEquals(EnergyLayout.SIMPLE, NavDisplay.layout(summary(emptyList()), hasNow = true, hasDest = true))
        assertEquals(EnergyLayout.SIMPLE, NavDisplay.layout(summary(emptyList()), hasNow = false, hasDest = true))
        assertEquals(EnergyLayout.SIMPLE, NavDisplay.layout(null, hasNow = true, hasDest = false))
    }

    @Test
    fun nothingWithoutAnyFigure() {
        assertEquals(EnergyLayout.NONE, NavDisplay.layout(summary(emptyList()), hasNow = false, hasDest = false))
        assertEquals(EnergyLayout.NONE, NavDisplay.layout(null, hasNow = false, hasDest = false))
    }

    @Test
    fun stripPlacesCarStopsAndDestination() {
        val strip = NavDisplay.strip(summary(listOf(lidl, ionity), remainingKm = 691.0))
        assertNotNull(strip)
        strip!!
        assertEquals(
            listOf(EnergyStrip.Kind.START, EnergyStrip.Kind.CHARGE, EnergyStrip.Kind.CHARGE, EnergyStrip.Kind.END),
            strip.nodes.map {
                it.kind
            },
        )
        assertEquals(155.0 / 691.0, strip.nodes[1].fraction, 1e-9)
        // The car is at the start of what is left to drive.
        assertEquals(0.0, strip.progress!!, 0.0)
    }

    @Test
    fun noStripOnDirectTripOrUnknownGeometry() {
        assertNull(NavDisplay.strip(summary(emptyList())))
        assertNull(NavDisplay.strip(summary(listOf(lidl), remainingKm = null)))
        // A stop without a position would be missing from the line: no strip rather than a wrong one.
        assertNull(NavDisplay.strip(summary(listOf(lidl, StopAhead("X", null, null, null)))))
        assertNull(NavDisplay.strip(null))
    }

    @Test
    fun stepLineOrderIsNameDistanceLevelThenTimes() {
        val next = NextStop("Lidl", 155.4, 5_000_000L, 15.2, 30 * min)
        assertEquals("Lidl · 155 km · 15 % planned", NavDisplay.stepLine(next, labels, full = false))
        assertEquals(
            "Lidl · 155 km · 15 % planned · arr. 5000 · ⚡ 30 min",
            NavDisplay.stepLine(next, labels, full = true),
        )
        assertEquals("155 km · 15 % planned", NavDisplay.stepDetail(next, labels, full = false))
    }

    @Test
    fun stepLineLeavesOutUnknownParts() {
        val restored = NextStop(null, null, null, null, null)
        assertEquals("Next charging stop", NavDisplay.stepLine(restored, labels, full = true))
        assertNull(NavDisplay.stepDetail(restored, labels, full = true))
        val blank = NextStop("  ", Double.NaN, null, Double.NaN, 0L)
        assertEquals("Next charging stop", NavDisplay.stepLine(blank, labels, full = true))
        assertEquals("Lidl · 0 % planned", NavDisplay.stepLine(NextStop("Lidl", null, null, -3.0, null), labels, false))
    }

    @Test
    fun stepLineMatchesNavSummaryNextStop() {
        val next = summary(listOf(lidl, ionity)).next!!
        assertTrue(NavDisplay.stepLine(next, labels, full = false).startsWith("Lidl · 155 km · 15 % planned"))
    }

    @Test
    fun shortenKeepsShortNames() {
        assertEquals("Royan", NavDisplay.shorten("  Royan ", NavDisplay.DEST_MAX_CHARS))
        assertNull(NavDisplay.shorten("   ", 10))
        assertNull(NavDisplay.shorten(null, 10))
        assertEquals("Saint Jean", NavDisplay.shorten("Saint \n Jean", 20))
    }

    @Test
    fun shortenCutsAtWordWithEllipsis() {
        val long = "Centre commercial Les Portes de l'Océan, Royan"
        val short = NavDisplay.shorten(long, NavDisplay.DEST_MAX_CHARS)!!
        assertEquals("Centre commercial Les…", short)
        assertTrue(short.length <= NavDisplay.DEST_MAX_CHARS)
    }

    @Test
    fun shortenCutsInsideOneLongWord() {
        assertEquals("Abcdefghi…", NavDisplay.shorten("Abcdefghijklmnopqrstuvwxyz", 10))
        assertEquals("Ab, cdefg…", NavDisplay.shorten("Ab, cdefghijklmnop", 10))
    }
}
