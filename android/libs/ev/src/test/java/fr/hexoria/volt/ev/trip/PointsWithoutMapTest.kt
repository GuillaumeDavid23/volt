package fr.hexoria.volt.ev.trip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PointsWithoutMapTest {
    private fun of(vararg regions: String, position: Boolean = false) =
        PointsWithoutMap.of(regions.toList(), startIsPosition = position)

    @Test
    fun everyPointOnAMap() {
        assertNull(of("France_A", "France_B"))
        assertNull(of())
    }

    @Test
    fun onePointOffTheMaps() {
        assertEquals(PointsWithoutMap.START, of("", "France_A"))
        assertEquals(PointsWithoutMap.POSITION, of("", "France_A", position = true))
        assertEquals(PointsWithoutMap.FINISH, of("France_A", "France_A", "", position = true))
        assertEquals(PointsWithoutMap.STOP, of("France_A", "", "France_B"))
    }

    @Test
    fun severalPointsOffTheMaps() {
        assertEquals(PointsWithoutMap.SEVERAL, of("", "", position = true))
        assertEquals(PointsWithoutMap.SEVERAL, of("France_A", "", ""))
    }
}
