package fr.hexoria.volt.ev.charge

import fr.hexoria.volt.ev.refuel.LocalTime
import java.io.BufferedReader

/** What a driver may want to eat, with the time it takes: an order of magnitude, VoltNav's choice. */
enum class MealKind(val code: String, val minutes: Int) {
    FAST_FOOD("F", 30),
    RESTAURANT("R", 60),
    BAKERY("B", 20),
    GROCERY("G", 15),
}

/** A place to eat [metres] away from a charger in a straight line. [hours] are declared ones, null when unknown. */
data class FoodPlace(val kind: MealKind, val name: String, val metres: Int, val hours: String?) {
    /** Open when the car gets there and for a while after; null when nothing tells. */
    fun isOpen(at: LocalTime): Boolean? = ChargerHours.isOpen(hours, at, ORDERING_S)

    private companion object {
        const val ORDERING_S = 15 * 60.0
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
        return FoodPlace(kind, f[2], f[1].toIntOrNull() ?: return null, f[3].ifEmpty { null })
    }

    companion object {
        private const val FIELDS = 4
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
