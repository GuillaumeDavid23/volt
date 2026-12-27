package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.VehicleProfile

/** What the last step of [VehicleChooser] offers: a version, and whether its source lists the year the driver gave. */
data class VersionChoice(val choice: CatalogChoice, val exactYear: Boolean)

/**
 * The driver's car in four short lists: make, model, year, powertrain, then the version when several remain. Each list
 * only holds what leads to a car, so no step is a dead end; a year the sources do not list offers the nearest known
 * version and says so ([VersionChoice.exactYear]). VoltNav's own profiles come first in the versions.
 */
class VehicleChooser(catalog: VehicleCatalog, private val currentYear: Int) {
    private class Car(val make: String, val model: String, val powertrain: Powertrain, val choice: CatalogChoice) {
        // Kept: each step compares it with every model of the make, and normalising is the slow part.
        val modelKey = modelKey(model)

        fun yearsFrom(year: Int): Int? = when (choice) {
            is CatalogChoice.Open -> choice.entry.yearsFrom(year)
            is CatalogChoice.Curated -> known(choice.profile)?.years?.let { maxOf(it.first - year, year - it.last, 0) }
        }

        fun knownYears(): IntRange? = when (choice) {
            is CatalogChoice.Open -> choice.entry.year?.let { it..(choice.entry.yearTo ?: it) }
            is CatalogChoice.Curated -> known(choice.profile)?.years
        }
    }

    private val cars: List<Car> = PROFILES.map {
        Car(it.make, it.model, Powertrain.ELECTRIC, CatalogChoice.Curated(it.profile))
    } + catalog.entries.map { Car(it.make, it.model, it.powertrain, CatalogChoice.Open(it)) }

    private val byMake = cars.groupBy { VehicleCatalog.normalize(it.make) }

    val makes: List<String> = byMake.values.map(::makeLabel).sortedBy(VehicleCatalog::normalize)

    fun models(make: String): List<String> = of(make).groupBy { it.modelKey }.values
        .map { same -> same.last().model }.sortedBy(VehicleCatalog::normalize)

    /** Newest first, from the first year a source lists it to this year: the gaps between sources are filled. */
    fun years(make: String, model: String): List<Int> {
        val first = of(make, model).mapNotNull { it.knownYears()?.first }.minOrNull() ?: return emptyList()
        return (first..maxOf(first, currentYear)).reversed().toList()
    }

    /** [year] null when the driver skipped it. */
    fun powertrains(make: String, model: String, year: Int?): List<Powertrain> {
        val same = of(make, model)
        // A powertrain sold years away from the one given is another generation, unless nothing is closer.
        val near = same.filter { year == null || (it.yearsFrom(year) ?: 0) <= NEAR_YEARS }.ifEmpty { same }
        return near.map { it.powertrain }.distinct().sorted()
    }

    fun versions(make: String, model: String, year: Int?, powertrain: Powertrain): List<VersionChoice> {
        val same = of(make, model).filter { it.powertrain == powertrain }
        if (year == null) return same.map { VersionChoice(it.choice, exactYear = false) }
        val gap = same.minOfOrNull { it.yearsFrom(year) ?: Int.MAX_VALUE } ?: return emptyList()
        return same.filter { (it.yearsFrom(year) ?: Int.MAX_VALUE) == gap }
            .map { VersionChoice(it.choice, exactYear = gap == 0) }
    }

    private fun of(make: String) = byMake[VehicleCatalog.normalize(make)].orEmpty()

    private fun of(make: String, model: String) = modelKey(model).let { key -> of(make).filter { it.modelKey == key } }

    private fun makeLabel(same: List<Car>) = same.first().make

    companion object {
        private const val NEAR_YEARS = 3

        /** "e-208", "e 208" and "E-208" are one model. */
        private fun modelKey(model: String) = VehicleCatalog.normalize(model).replace(" ", "")

        private class Known(val profile: VehicleProfile, val make: String, val model: String, val years: IntRange)

        /** Years sold, from the sources of VehicleProfile.kt; an open end is a car still sold. */
        private val PROFILES = listOf(
            Known(VehicleProfile.PEUGEOT_E208_2020, "Peugeot", "e-208", 2019..2022),
            Known(VehicleProfile.PEUGEOT_E208_2023, "Peugeot", "e-208", 2023..Int.MAX_VALUE),
            Known(VehicleProfile.HYUNDAI_KONA_SX2_48, "Hyundai", "Kona Electric", 2023..Int.MAX_VALUE),
        )

        private fun known(profile: VehicleProfile) = PROFILES.firstOrNull { it.profile.id == profile.id }

        internal fun soldIn(profile: VehicleProfile, year: Int) = known(profile)?.years?.contains(year) == true

        /** The garage vehicle for [choice], named with the [year] the driver gave. */
        @JvmStatic
        fun vehicle(choice: CatalogChoice, id: String, year: Int?): GarageVehicle = when (choice) {
            is CatalogChoice.Curated -> GarageVehicle.fromProfile(choice.profile, id)
            is CatalogChoice.Open -> VehicleCatalog.toVehicle(choice.entry, id, year)
        }
    }
}
