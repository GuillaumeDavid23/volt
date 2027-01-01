package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.refuel.LocalTime
import java.io.BufferedReader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What a driver may want to eat, with the time it takes: an order of magnitude, VoltNav's choice. */
enum class MealKind(val code: String, val minutes: Int) {
    FAST_FOOD("F", 30),
    RESTAURANT("R", 60),
    BAKERY("B", 20),
    GROCERY("G", 15),
}

/** The chains a driver may prefer, most frequent first. A place of one bears that name exactly (charger_food.py). */
object MealBrands {
    @JvmStatic
    fun of(kind: MealKind): List<String> = when (kind) {
        MealKind.FAST_FOOD ->
            listOf("McDonald's", "Burger King", "KFC", "Quick", "Subway", "O'Tacos", "Columbus Café")

        MealKind.RESTAURANT -> listOf("Buffalo Grill", "Courtepaille", "Flunch", "Domino's Pizza", "Pizza Hut")

        MealKind.BAKERY -> listOf("Marie Blachère", "Ange", "Paul")

        MealKind.GROCERY -> listOf(
            "Lidl",
            "Carrefour",
            "Intermarché",
            "Aldi",
            "E.Leclerc",
            "Magasins U",
            "Grand Frais",
            "Biocoop",
            "Auchan",
        )
    }
}

/**
 * A place to eat, [northM] and [eastM] metres away from its charger. [hours] are declared ones, null when unknown.
 */
data class FoodPlace(val kind: MealKind, val name: String, val northM: Int, val eastM: Int, val hours: String?) {
    /** In a straight line. */
    val metres: Int get() = hypot(northM.toDouble(), eastM.toDouble()).roundToInt()

    /** Where it is, from its charger at [lat], [lon]. */
    fun position(lat: Double, lon: Double): Pair<Double, Double> =
        lat + northM / M_PER_DEGREE to lon + eastM / (M_PER_DEGREE * cos(lat * PI / HALF_TURN))

    /** Open when the car gets there and for a while after; null when nothing tells. */
    fun isOpen(at: LocalTime): Boolean? = ChargerHours.isOpen(hours, at, ORDERING_S)

    private companion object {
        const val ORDERING_S = 15 * 60.0
        const val M_PER_DEGREE = 111_195.0
        const val HALF_TURN = 180.0
    }
}

/** Places to eat by IRVE station id (tools/volt/charger_food.py). A station it does not list has none known. */
class ChargerFood private constructor(private val rows: Map<String, String>) {
    val size: Int get() = rows.size

    /** Nearest first within a kind. Read on demand: a trip only looks at the chargers of its road. */
    fun near(stationId: String): List<FoodPlace> = rows[stationId]?.split('\t')?.mapNotNull(::place).orEmpty()

    private fun place(text: String): FoodPlace? {
        val f = text.split('|').takeIf { it.size == FIELDS } ?: return null
        val kind = MealKind.entries.firstOrNull { it.code == f[0] } ?: return null
        val north = f[1].toIntOrNull() ?: return null
        return FoodPlace(kind, f[3], north, f[2].toIntOrNull() ?: return null, f[4].ifEmpty { null })
    }

    companion object {
        private const val FIELDS = 5
        val EMPTY = ChargerFood(emptyMap())

        fun parse(reader: BufferedReader): ChargerFood {
            val rows = HashMap<String, String>()
            reader.forEachLine { line ->
                val tab = line.indexOf('\t')
                if (tab > 0 && !line.startsWith("#")) rows[line.substring(0, tab)] = line.substring(tab + 1)
            }
            return ChargerFood(rows)
        }
    }
}
