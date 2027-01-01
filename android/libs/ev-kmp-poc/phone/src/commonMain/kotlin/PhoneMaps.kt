package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.maps.DepartmentMaps
import fr.hexoria.volt.ev.maps.GeoPoint
import fr.hexoria.volt.ev.maps.MapBatchPlan
import fr.hexoria.volt.ev.maps.MapBatchPlanner
import fr.hexoria.volt.ev.maps.NearbyRadius
import fr.hexoria.volt.ev.maps.NearbyRegions
import fr.hexoria.volt.ev.maps.NearbySection
import fr.hexoria.volt.ev.maps.NearbySections
import fr.hexoria.volt.ev.maps.NetworkKind
import fr.hexoria.volt.ev.maps.RegionCandidate
import fr.hexoria.volt.ev.maps.RegionState
import fr.hexoria.volt.ev.onboarding.FirstRunFacts
import fr.hexoria.volt.ev.onboarding.FirstRunState
import fr.hexoria.volt.ev.onboarding.FirstRunStep

/** The storage of the maps of the app. */
interface PhoneMapStorage {
    /** For each point, the id of the map that holds it; empty at sea. */
    fun mapsAt(points: List<PhoneSpot>): List<String>

    /** The map as it is now, null for an id the list does not have. */
    fun map(id: String): PhoneMapState?

    fun freeBytes(): Long

    fun network(): NetworkKind
}

class PhoneMapState(val name: String, val state: RegionState, val downloadBytes: Long)

/** A map around the phone, or named by the invitation. */
class PhoneNearbyMap internal constructor(internal val region: RegionCandidate, val isTicked: Boolean) {
    val id: String get() = region.id
    val name: String get() = region.name

    /** Null for a map named by the invitation, whose distance is not known. */
    val distanceKm: Double? get() = region.distanceKm.takeIf { it.isFinite() }
    val state: RegionState get() = region.state
    val downloadBytes: Long get() = region.downloadBytes
}

class PhoneMapSection internal constructor(val kind: NearbySection, val maps: List<PhoneNearbyMap>)

/**
 * « Maps around you »: VoltNearbyMapsActivity of Android. Nothing is downloaded before the user presses the button.
 * Main thread only.
 */
class PhoneNearbyMaps(private val storage: PhoneMapStorage, private val proposed: List<String>) {
    private var candidates: List<RegionCandidate> = emptyList()
    private val selected = LinkedHashSet<String>()

    /** Ticked or unticked by hand: kept with another radius, where the proposal is made again. */
    private val choices = LinkedHashMap<String, Boolean>()

    /** What the detailed search of the maps chosen adds to their download. */
    var searchBytes: Long = 0

    /** Null position: only the maps of the invitation. */
    fun search(here: PhoneSpot?, radiusKm: Int) {
        val found = here?.let {
            val center = GeoPoint(it.latitude, it.longitude)
            val points = NearbyRegions.samplePoints(center, radiusKm.toDouble())
            NearbyRegions.rank(center, points, storage.mapsAt(points.map { p -> PhoneSpot(p.lat, p.lon) }))
        }.orEmpty()
        val named = proposed.flatMap(DepartmentMaps::of).distinct() - found.map { it.id }.toSet()
        candidates = found.mapNotNull { candidate(it.id, it.distanceKm) } +
            named.mapNotNull { candidate(it, Double.POSITIVE_INFINITY) }
        val offered = MapBatchPlanner.offer(candidates)
        selected.clear()
        selected += MapBatchPlanner.defaultSelection(offered).filter { choices[it] != false }
    }

    /** The same maps in their new state. */
    fun refresh() {
        candidates = candidates.mapNotNull { candidate(it.id, it.distanceKm) }
        selected.retainAll(MapBatchPlanner.offer(candidates).map { it.id }.toSet())
    }

    private fun candidate(id: String, distanceKm: Double): RegionCandidate? =
        storage.map(id)?.let { RegionCandidate(id, it.name, distanceKm, it.state, it.downloadBytes) }

    fun tick(id: String, isOn: Boolean) {
        choices[id] = isOn
        if (isOn) selected += id else selected -= id
    }

    val sections: List<PhoneMapSection>
        get() = NearbySections.of(candidates).map { (kind, maps) ->
            PhoneMapSection(kind, maps.map { PhoneNearbyMap(it, it.id in selected) })
        }

    /** Maps within the radius: all, on the phone, and on their way. */
    val foundCount: Int get() = near.size
    val presentCount: Int get() = near.count { it.state == RegionState.INSTALLED || it.state == RegionState.OUTDATED }
    val queuedCount: Int get() = near.count { it.state == RegionState.IN_QUEUE }
    val isAnyOffered: Boolean get() = MapBatchPlanner.offer(near).isNotEmpty()
    private val near get() = candidates.filter { it.distanceKm.isFinite() }

    val plan: MapBatchPlan
        get() = MapBatchPlanner.plan(candidates, selected, storage.freeBytes() - searchBytes, storage.network())

    companion object {
        val radii: List<Int> = NearbyRadius.entries.map { it.km }
        val defaultRadius: Int = NearbyRadius.DEFAULT.km

        /** More at once asks for a confirmation ([MapBatchPlan.overLimits]). */
        val maxMaps: Int = MapBatchPlanner.MAX_REGIONS
        val maxBytes: Long = MapBatchPlanner.MAX_BYTES

        /** Kept free on the phone. */
        val marginBytes: Long = MapBatchPlanner.FREE_SPACE_MARGIN_BYTES
    }
}

/** The first run: the rules of VoltFirstRunActivity on Android, [FirstRunState], kept in one line of text. */
class PhoneFirstRun(line: String?, private val facts: () -> FirstRunFacts, private val save: (String) -> Unit) {
    private var state = FirstRunState.decode(line)

    /** The screen to show, null when only the map is left. */
    val step: FirstRunStep? get() = state.screen(facts())

    /** From 1. */
    val position: Int get() = state.progress(facts()).first
    val count: Int get() = state.progress(facts()).second

    /** The screen was answered, whatever the answer. */
    fun next() = keep(state.next(facts()))

    fun back() {
        state.back(facts())?.let(::keep)
    }

    /** Over for good, whatever maps are there. */
    fun finish() = keep(state.copy(finished = true))

    private fun keep(new: FirstRunState) {
        state = new
        save(new.encode())
    }
}
