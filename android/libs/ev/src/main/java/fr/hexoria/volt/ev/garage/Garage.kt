package fr.hexoria.volt.ev.garage

import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.obd.StandardObd
import fr.hexoria.volt.ev.range.ConsumptionLearner
import fr.hexoria.volt.ev.range.LearnedConsumption
import fr.hexoria.volt.ev.routing.VehicleSize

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

    /** [change] applied to vehicle [id] as it is now, never to an older copy of it; nothing when it is gone. */
    fun edit(id: String, change: (GarageVehicle) -> GarageVehicle): Garage =
        vehicle(id)?.let { put(change(it)) } ?: this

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

/** Which garage vehicle the phone's OBD2 adapter may be read for. */
object ObdOwnership {
    /**
     * Whether the adapter at [adapterAddress], set up in the lab with the OBD2 profile [labProfileId], may be queried
     * while [active] is the selected vehicle. Reading one car's battery while another is selected, or with another
     * car's identifiers, would show a wrong level as measured, so the decision is the same for every make:
     *  - the vehicle must be associated with that very profile ([GarageVehicle.obdProfileId], chosen by the driver or
     *    migrated when unambiguous, see ObdCompatibility);
     *  - the standard profile is answered by nearly every car: it also needs this vehicle's own adapter, known;
     *  - an adapter paired with the vehicle ([GarageVehicle.obdAdapter]) is read for that vehicle only.
     * An empty garage ([active] null) keeps the pre-garage behaviour: the profile picked in the lab decides.
     */
    fun mayRead(active: GarageVehicle?, adapterAddress: String, labProfileId: String?): Boolean {
        if (active == null) return labProfileId != null
        if (labProfileId == null) return false
        val paired = active.obdAdapter
        val standard = labProfileId == StandardObd.PROFILE.id
        val readable = if (standard) paired != null && active.powertrain.burnsFuel else active.powertrain.hasBattery
        if (!readable) return false
        if (paired != null && !paired.equals(adapterAddress, ignoreCase = true)) return false
        return active.obdProfileId == labProfileId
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

/** Builds the first garage of a driver who used VoltNav before the garage existed. */
object GarageMigration {
    /**
     * The global factor Alpha 1 and 2 learned from OBD2 measures during navigation (bounded, fed only by measures),
     * moved to the vehicle driven then. Counted as just enough driving to apply.
     */
    @JvmStatic
    fun legacyLearning(factor: Double): LearnedConsumption = LearnedConsumption(
        factor = factor.coerceIn(ConsumptionLearner.MIN_FACTOR, ConsumptionLearner.MAX_FACTOR),
        trips = LearnedConsumption.MIN_TRIPS,
        km = LearnedConsumption.MIN_KM,
        measured = true,
    )

    /**
     * @param obdProfile energy profile of the OBD2 profile the driver picked in the lab, if any.
     * @param usedBefore the driver already relied on the default vehicle (typed a battery level, set a size): their
     * car is then the historical default, kept as their vehicle so nothing changes for them.
     * @param size vehicle size typed before the garage existed.
     * @return an empty garage for a new driver: VoltNav asks nothing and keeps working.
     */
    @JvmStatic
    fun firstGarage(obdProfile: VehicleProfile?, usedBefore: Boolean, size: VehicleSize): Garage {
        val profile = obdProfile ?: VehicleProfile.PEUGEOT_E208_2020.takeIf { usedBefore || size.isSet }
        return profile?.let { GarageFile.migrate(it, size) } ?: Garage()
    }
}
