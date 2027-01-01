package fr.hexoria.volt.app.search

/** The categories of the search screen: the engine's, with the charging stations first. */
object VoltSearchCategories {
    /** Named like the engine's keys: a string of this name, and a drawable « ic_ » + this name. */
    const val CHARGING = "volt_category_charging"

    @JvmStatic
    fun withCharging(keys: Array<String>): Array<String> = arrayOf(CHARGING) + keys
}
