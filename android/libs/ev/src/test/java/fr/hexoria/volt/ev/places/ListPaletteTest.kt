package fr.hexoria.volt.ev.places

import org.junit.Assert.assertEquals
import org.junit.Test

class ListPaletteTest {
    @Test
    fun sameIdGivesSameColor() {
        assertEquals(ListPalette.colorOf(42), ListPalette.colorOf(42))
    }

    @Test
    fun consecutiveIdsCycleThroughPalette() {
        val colors = (0L until ListPalette.COLORS.size).map(ListPalette::colorOf)
        assertEquals(ListPalette.COLORS, colors)
        assertEquals(ListPalette.colorOf(0), ListPalette.colorOf(ListPalette.COLORS.size.toLong()))
    }

    @Test
    fun negativeAndHugeIdsStayInPalette() {
        assert(ListPalette.colorOf(-1) in ListPalette.COLORS)
        assert(ListPalette.colorOf(Long.MAX_VALUE) in ListPalette.COLORS)
        assert(ListPalette.colorOf(Long.MIN_VALUE) in ListPalette.COLORS)
    }
}
