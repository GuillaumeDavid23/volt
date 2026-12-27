package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.routing.AvoidAreasFile
import fr.hexoria.volt.ev.routing.AvoidCrossing
import fr.hexoria.volt.ev.routing.AvoidPreset
import fr.hexoria.volt.ev.routing.AvoidZone
import fr.hexoria.volt.ev.routing.RouteStop
import java.io.File
import java.io.IOException

/** Ready-made areas, avoided when the detour stays reasonable. */
enum class PhoneAvoidPreset(internal val preset: AvoidPreset) {
    PARIS(AvoidPreset.PARIS),
    BIG_CITIES(AvoidPreset.BIG_CITIES),
}

/** A circle that the car routes stay out of. */
class PhoneAvoidArea internal constructor(internal val zone: AvoidZone, now: Long) {
    val id: String = zone.id
    val name: String = zone.name
    val radiusM: Double = zone.radiusM

    /** Forbidden; else only avoided. */
    val strict: Boolean = zone.strict
    val enabled: Boolean = zone.enabled

    /** Epoch milliseconds, null for a permanent area. */
    val expiresAtMs: Long? = zone.expiresAtMs
    val expired: Boolean = zone.expiresAtMs?.let { it <= now } ?: false
}

/** An area that the route crosses although it is forbidden: no other route exists. */
class PhoneAvoidCrossed internal constructor(val name: String, val km: Double)

/**
 * « Zones à éviter », as VoltAvoidAreas on Android: the file that the C++ router reads for each car route, in [folder]
 * (its writable directory). Every function that writes is false when the phone refuses the file: nothing changes then.
 * Main thread only.
 */
class PhoneAvoids(folder: String, private val clock: () -> Long) {
    constructor(folder: String) : this(folder, System::currentTimeMillis)

    private val file = File(folder, AvoidAreasFile.FILE_NAME)

    /** The destination last looked at: a crossing is told once for each. */
    private var toldFor: RouteStop? = null

    /** The driver's own areas; the ready-made ones are options of the route. */
    val areas: List<PhoneAvoidArea> get() = own().map { PhoneAvoidArea(it, clock()) }

    fun isOn(preset: PhoneAvoidPreset): Boolean = preset.preset in presets()

    fun set(preset: PhoneAvoidPreset, on: Boolean): Boolean =
        write(own(), if (on) presets() + preset.preset else presets() - preset.preset)

    /** [id]: a new one; [hours]: 0 for a permanent area. */
    fun add(
        id: String,
        latitude: Double,
        longitude: Double,
        radiusM: Double,
        name: String,
        strict: Boolean,
        hours: Int,
    ): Boolean {
        val radius = radiusM.coerceIn(AvoidAreasFile.MIN_RADIUS_M, AvoidAreasFile.MAX_RADIUS_M)
        val end = if (hours > 0) clock() + hours * MS_PER_HOUR else null
        return write(own() + AvoidZone(id, name, latitude, longitude, radius, strict, expiresAtMs = end))
    }

    fun setEnabled(id: String, enabled: Boolean): Boolean = update(id) { it.copy(enabled = enabled) }

    fun setStrict(id: String, strict: Boolean): Boolean = update(id) { it.copy(strict = strict) }

    fun remove(id: String): Boolean = write(own().filterNot { it.id == id })

    /** Puts [area] back where it was, after [remove]. */
    fun restore(area: PhoneAvoidArea, position: Int): Boolean {
        val zones = own()
        if (zones.any { it.id == area.id }) return true
        return write(zones.toMutableList().apply { add(position.coerceIn(0, size), area.zone) })
    }

    /**
     * The forbidden areas on the way of [flat], see [PhoneMap] for its figures; none when already told for this
     * destination.
     */
    fun crossed(flat: DoubleArray, latitude: Double, longitude: Double): List<PhoneAvoidCrossed> {
        val count = flat.size / STRIDE
        if (count == 0) return emptyList()
        val lats = DoubleArray(count) { flat[it * STRIDE] }
        val lons = DoubleArray(count) { flat[it * STRIDE + 1] }
        val finish = RouteStop(latitude, longitude, intermediate = false)
        if (toldFor?.sameAs(finish) == true) return emptyList()
        toldFor = finish
        return AvoidCrossing.strictKm(lats, lons, own(), clock()).map { (zone, km) -> PhoneAvoidCrossed(zone.name, km) }
    }

    /** What the driver asks to avoid: another answer means another choice of routes. */
    val key: String
        get() = read().filter { it.isActive(clock()) }.joinToString { "${it.id}${it.strict}" }

    private fun read() = AvoidAreasFile.read(file)

    private fun own() = read().filterNot(AvoidPreset::isPreset)

    private fun presets() = AvoidPreset.enabledIn(read())

    private fun update(id: String, change: (AvoidZone) -> AvoidZone) =
        write(own().map { if (it.id == id) change(it) else it })

    private fun write(own: List<AvoidZone>, presets: Set<AvoidPreset> = presets()): Boolean = try {
        AvoidAreasFile.write(file, AvoidPreset.apply(own, presets))
        true
    } catch (_: IOException) {
        false
    }

    private companion object {
        const val STRIDE = 5
        const val MS_PER_HOUR = 3_600_000L
    }
}
