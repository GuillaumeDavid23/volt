package fr.hexoria.volt.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class VoltMenuGridTest {
    private fun rows(count: Int, columns: Int) = (0 until count).sumOf { VoltMenuGrid.span(it, count, columns) }

    @Test
    fun everyRowIsFull() {
        // Six entries today: Settings sits beside the fifth. With seven it takes its own row.
        assertEquals(1, VoltMenuGrid.span(5, 6, 2))
        assertEquals(2, VoltMenuGrid.span(6, 7, 2))
        assertEquals(6, rows(6, 2))
        assertEquals(8, rows(7, 2))
        assertEquals(1, VoltMenuGrid.span(5, 6, 1))
    }
}
