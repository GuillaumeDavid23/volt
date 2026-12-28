package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.refuel.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChargerFoodTest {
    private val food = ChargerFood.parse(
        """
        # comment
        A1${'\t'}F|0|80|Burger|Mo-Su 11:00-23:00${'\t'}R|-200|0|Chez Paul|${'\t'}X|1|1|Unknown kind|${'\t'}broken
        """.trimIndent().reader().buffered(),
    )

    @Test
    fun readsThePlacesOfOneCharger() {
        assertEquals(1, food.size)
        val places = food.near("A1")
        assertEquals(listOf("Burger", "Chez Paul"), places.map { it.name })
        assertEquals(listOf(MealKind.FAST_FOOD, MealKind.RESTAURANT), places.map { it.kind })
        assertEquals(80, places[0].metres)
        assertNull(places[1].hours)
        assertEquals(emptyList<FoodPlace>(), food.near("B2"))
    }

    @Test
    fun aMissingHourIsNeverOpenNorClosed() {
        val (burger, paul) = food.near("A1")
        assertEquals(true, burger.isOpen(LocalTime(1, 12 * 60)))
        // Fifteen minutes before closing is still too short to order.
        assertEquals(false, burger.isOpen(LocalTime(1, 22 * 60 + 50)))
        assertNull(paul.isOpen(LocalTime(1, 12 * 60)))
    }

    @Test
    fun aPlaceIsPutBackWhereItIs() {
        val (lat, lon) = food.near("A1")[0].position(60.0, 2.0)
        assertEquals(60.0, lat, 1e-9)
        // One degree of longitude is half as long at 60 degrees.
        assertEquals(80.0, (lon - 2.0) * 111_195 / 2, 0.5)
        assertEquals(60.0 - 200 / 111_195.0, food.near("A1")[1].position(60.0, 2.0).first, 1e-9)
    }
}
