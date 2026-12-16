package fr.hexoria.volt.ev.garage

/**
 * The driver's vehicles and which one the next trip uses. Immutable: every change returns a new garage, which the
 * app stores ([GarageFile]). The app stays usable with an empty garage.
 *
 * @param selectedId vehicle of the current or last trip, preselected for the next one.
 * @param askBeforeEachTrip the driver wants to confirm the vehicle before every new trip.
 */
data class Garage(
    val vehicles: List<GarageVehicle> = emptyList(),
    val selectedId: String? = null,
    val askBeforeEachTrip: Boolean = false,
) {
    init {
        require(vehicles.map { it.id }.toSet().size == vehicles.size) { "Duplicate vehicle id" }
        require(selectedId == null || vehicles.any { it.id == selectedId }) { "Unknown selected vehicle $selectedId" }
    }

    val selected: GarageVehicle? get() = vehicles.firstOrNull { it.id == selectedId }

    fun vehicle(id: String): GarageVehicle? = vehicles.firstOrNull { it.id == id }

    /** Adds or replaces a vehicle. The first vehicle added becomes the selected one. */
    fun put(vehicle: GarageVehicle): Garage {
        val others = vehicles.filterNot { it.id == vehicle.id }
        val index = vehicles.indexOfFirst { it.id == vehicle.id }
        val list = if (index < 0) others + vehicle else others.toMutableList().apply { add(index, vehicle) }
        return copy(vehicles = list, selectedId = selectedId ?: vehicle.id)
    }

    /** Removes a vehicle; if it was selected, the selection falls to the first remaining one (or none). */
    fun remove(id: String): Garage {
        val list = vehicles.filterNot { it.id == id }
        val selection = if (selectedId == id) list.firstOrNull()?.id else selectedId
        return copy(vehicles = list, selectedId = selection)
    }

    /**
     * Explicit choice by the driver. The caller passes [navigating]: during guidance a change is refused unless the
     * driver confirmed it on a stopped vehicle ([confirmedWhileNavigating]), so the vehicle never changes silently.
     */
    fun select(id: String, navigating: Boolean = false, confirmedWhileNavigating: Boolean = false): Garage {
        require(vehicles.any { it.id == id }) { "Unknown vehicle $id" }
        if (navigating && !confirmedWhileNavigating) return this
        return copy(selectedId = id)
    }

    /** What the trip preparation screen shows before the route is computed. */
    fun forNextTrip(): TripVehicle {
        val current = selected
        return when {
            vehicles.isEmpty() -> TripVehicle.None
            current == null || askBeforeEachTrip -> TripVehicle.Ask(vehicles, current)
            else -> TripVehicle.Preselected(current, vehicles.size > 1)
        }
    }

    /**
     * Vehicle paired with an OBD2 adapter that just connected, as a *suggestion*: null when it is already selected,
     * unknown, or when the trip is under way (the driver is never interrupted to switch vehicles while driving).
     */
    fun suggestionForAdapter(address: String, navigating: Boolean): GarageVehicle? {
        if (navigating) return null
        val match = vehicles.firstOrNull { it.obdAdapter.equals(address, ignoreCase = true) } ?: return null
        return match.takeIf { it.id != selectedId }
    }
}

/** Vehicle state of the trip preparation screen. */
sealed interface TripVehicle {
    /** No vehicle configured: routes work, energy and cost figures are not shown. */
    data object None : TripVehicle

    /** Show [vehicle] clearly, with a change button when [canChange]. */
    data class Preselected(val vehicle: GarageVehicle, val canChange: Boolean) : TripVehicle

    /** Ask the driver; [suggested] is highlighted when known. */
    data class Ask(val choices: List<GarageVehicle>, val suggested: GarageVehicle?) : TripVehicle
}
