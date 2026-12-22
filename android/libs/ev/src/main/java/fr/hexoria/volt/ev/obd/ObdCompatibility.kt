package fr.hexoria.volt.ev.obd

import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.VehicleCatalog

/**
 * Which cars an OBD2 profile is written for. Kept apart from the vehicle catalogue: the catalogue describes cars, a
 * profile describes how to talk to a BMS, and one BMS is often shared by several makes (a platform).
 *
 * @param makes make names as catalogues spell them ("DS", "DS Automobiles").
 * @param models model names as a driver or a catalogue writes them; matched after [VehicleCatalog.normalize], so
 * "e-208", "E 208" and "e208" are the same.
 * @param years model years covered, null when the sources do not restrict them.
 * @param platform true when the car only shares the platform (same BMS family) with the cars the sources describe:
 * likely to answer, but a [ObdFit.PARTIAL] match the driver must confirm.
 */
data class ObdFitment(
    val makes: List<String>,
    val models: List<String>,
    val years: IntRange? = null,
    val platform: Boolean = false,
)

/** How well a garage vehicle matches a profile's [ObdFitment]s. */
enum class ObdFit { MODEL, PARTIAL, NONE }

/**
 * Compatibility matrix level. VoltNav never claims more than the evidence: a profile is [PHYSICALLY_TESTED] only once
 * its battery level was compared with a dashboard ([PidConfidence.VEHICLE_VALIDATED]).
 */
enum class ObdSupportLevel {
    /** Battery level compared with the dashboard of a real car and recorded in docs/volt/OBD2.md. */
    PHYSICALLY_TESTED,

    /** Requests and formulas from public sources, exercised end to end against the simulator only. */
    SIMULATED,

    /** Requests borrowed from a sibling generation or platform, no source for this car: unknown until tried. */
    THEORETICAL,

    /** No VoltNav profile: the car works with typed levels and estimates, the adapter is not read. */
    UNSUPPORTED,
}

/** What VoltNav can say about one garage vehicle and OBD2. */
sealed interface ObdMatch {
    /** Burns fuel: the standard parameters every car since about 2008 shares ([StandardObd]), not tried on it yet. */
    data object Standard : ObdMatch

    /** The driver associated [profile] with this vehicle. [fit] says whether its make and model are covered. */
    data class Associated(val profile: ObdVehicleProfile, val fit: ObdFit, val level: ObdSupportLevel) : ObdMatch

    /** Not associated yet: profiles written for this car ([ObdFit.MODEL] first), to propose to the driver. */
    data class Candidates(val profiles: List<Pair<ObdVehicleProfile, ObdFit>>) : ObdMatch

    /** Electric, but no profile covers it, even partially. */
    data object Unsupported : ObdMatch
}

/**
 * Brand-independent OBD2 compatibility. Every decision goes through [ObdVehicleProfile.fits] and the evidence level of
 * its signals: adding a car is adding a profile with its fitments to [ObdProfiles.ALL], nothing else.
 */
object ObdCompatibility {
    @JvmStatic
    fun level(profile: ObdVehicleProfile): ObdSupportLevel {
        if (profile == StandardObd.PROFILE) return ObdSupportLevel.SIMULATED
        val soc = profile.navigationSocConfidence ?: return ObdSupportLevel.UNSUPPORTED
        return when {
            soc.validatedOnVehicle -> ObdSupportLevel.PHYSICALLY_TESTED
            soc == PidConfidence.ASSUMED -> ObdSupportLevel.THEORETICAL
            else -> ObdSupportLevel.SIMULATED
        }
    }

    /** How [profile] fits a car described by [make], [model] and [year] (any may be unknown). */
    @JvmStatic
    fun fit(profile: ObdVehicleProfile, make: String?, model: String?, year: Int?): ObdFit {
        if (make.isNullOrBlank() || model.isNullOrBlank()) return ObdFit.NONE
        val m = VehicleCatalog.normalize(make)
        val name = VehicleCatalog.normalize(model).replace(" ", "")
        val hits = profile.fits.filter { f ->
            f.makes.any { VehicleCatalog.normalize(it) == m } &&
                f.models.any { VehicleCatalog.normalize(it).replace(" ", "") == name } &&
                (f.years == null || year == null || year in f.years)
        }
        return when {
            hits.any { !it.platform && (it.years == null || year != null) } -> ObdFit.MODEL
            hits.isNotEmpty() -> ObdFit.PARTIAL
            else -> ObdFit.NONE
        }
    }

    /** A vehicle made from the profile's own energy model is that car; otherwise its make, model and year decide. */
    @JvmStatic
    fun fit(profile: ObdVehicleProfile, vehicle: GarageVehicle): ObdFit {
        val own = profile.energyProfile?.id
        if (own != null && vehicle.catalogId == own) return ObdFit.MODEL
        return fit(profile, vehicle.make, vehicle.model, vehicle.year)
    }

    @JvmStatic
    @JvmOverloads
    fun forVehicle(vehicle: GarageVehicle, profiles: List<ObdVehicleProfile> = ObdProfiles.ALL): ObdMatch {
        vehicle.obdProfileId?.let { id ->
            (profiles + StandardObd.PROFILE).firstOrNull {
                it.id == id
            }?.let { return ObdMatch.Associated(it, fit(it, vehicle), level(it)) }
        }
        if (!vehicle.powertrain.hasBattery) return ObdMatch.Standard
        val candidates = profiles.map { it to fit(it, vehicle) }
            .filter { it.second != ObdFit.NONE }
            .sortedBy { it.second.ordinal }
        return when {
            candidates.isNotEmpty() -> ObdMatch.Candidates(candidates)
            vehicle.powertrain.burnsFuel -> ObdMatch.Standard
            else -> ObdMatch.Unsupported
        }
    }

    /**
     * Associates the lab profile [labProfileId] with a garage vehicle when that is unambiguous, for drivers who set up
     * the adapter before vehicles had an OBD2 profile of their own: the only electric vehicle whose make and model
     * the profile covers ([ObdFit.MODEL]). Anything else
     * stays unassociated and the adapter is not read until the driver picks the profile for that vehicle.
     */
    @JvmStatic
    @JvmOverloads
    fun migrate(garage: Garage, labProfileId: String?, profiles: List<ObdVehicleProfile> = ObdProfiles.ALL): Garage {
        val profile = profiles.firstOrNull { it.id == labProfileId } ?: return garage
        if (garage.vehicles.any { it.obdProfileId != null }) return garage
        val electric = garage.vehicles.filter { it.powertrain.hasBattery }
        val target = electric.filter { fit(profile, it) == ObdFit.MODEL }.singleOrNull() ?: return garage
        return garage.put(target.copy(obdProfileId = profile.id))
    }

    /**
     * The driver picked [profile] in the OBD lab: it becomes the OBD2 profile of the active electric vehicle, whatever
     * its make (a poor [fit] is shown, not refused: reading is harmless and navigation still needs the driver's
     * approval). Without an active electric vehicle, the vehicle already using [profile], or made from its energy
     * model, is selected, or created from that model; a profile without one changes nothing. [newId] names a created
     * vehicle. Other vehicles keep their own profile.
     */
    @JvmStatic
    fun associate(garage: Garage, profile: ObdVehicleProfile, navigating: Boolean, newId: () -> String): Garage {
        val active = garage.selected
        if (profile == StandardObd.PROFILE) {
            val burns = active?.powertrain?.burnsFuel == true
            return if (burns) garage.put(active!!.copy(obdProfileId = profile.id)) else garage
        }
        if (active != null && active.powertrain.hasBattery) {
            return garage.put(active.copy(obdProfileId = profile.id))
        }
        val energy = profile.energyProfile
        val existing = garage.vehicles.firstOrNull { it.obdProfileId == profile.id }
            ?: garage.vehicles.firstOrNull { energy != null && it.catalogId == energy.id }
        val vehicle = existing ?: energy?.let { GarageVehicle.fromProfile(it, newId()) } ?: return garage
        return garage.put(vehicle.copy(obdProfileId = profile.id)).select(vehicle.id, navigating)
    }
}
