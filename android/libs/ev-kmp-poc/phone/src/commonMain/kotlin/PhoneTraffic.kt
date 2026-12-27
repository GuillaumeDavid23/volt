package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.traffic.ClosureAvoidance
import fr.hexoria.volt.ev.traffic.GeoPoint
import fr.hexoria.volt.ev.traffic.NationalTrafficFile
import fr.hexoria.volt.ev.traffic.RoadEvent
import fr.hexoria.volt.ev.traffic.RoadEventAhead
import fr.hexoria.volt.ev.traffic.RoadEventAlert
import fr.hexoria.volt.ev.traffic.RoadEventMark
import fr.hexoria.volt.ev.traffic.RoadEventOnRoute
import fr.hexoria.volt.ev.traffic.RoadEventRules
import fr.hexoria.volt.ev.traffic.RoadEventShown
import fr.hexoria.volt.ev.traffic.RoadEventsAhead
import fr.hexoria.volt.ev.traffic.RoadEventsAlongRoute
import fr.hexoria.volt.ev.traffic.RoadPolyline
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** What the traffic asks of the map. */
interface PhoneTrafficMap {
    /** The car roads around two places, as routing::volt::ForEachCarRoadLine writes them. Off the main thread. */
    fun carRoads(from: PhoneTripPlace, to: PhoneTripPlace, marginM: Double): List<String>

    /** Replaces the events drawn on the map. */
    fun show(marks: List<PhoneRoadMark>)

    /** Ids of the closures the route shown was built to avoid. */
    fun avoidedClosures(): List<String>

    /** The writable directory of the map engine, where the router reads the closures. */
    fun closuresFolder(): String
}

/** What happens on the road, one word of VoltRoadEventText each. */
enum class PhoneRoadKind {
    CLOSURE, LANES, ROADWORKS, ACCIDENT, OBSTRUCTION, QUEUE, SPEED, WEATHER, WINTER, DIVERSION, OTHER;

    internal companion object {
        fun of(event: RoadEvent) = if (event.closed) {
            CLOSURE
        } else {
            when (event.category) {
                "lanes" -> LANES
                "works" -> ROADWORKS
                "accident" -> ACCIDENT
                "obstruction" -> OBSTRUCTION
                "queue" -> QUEUE
                "speed" -> SPEED
                "weather", "conditions" -> WEATHER
                "winter" -> WINTER
                "diversion" -> DIVERSION
                else -> OTHER
            }
        }
    }
}

enum class PhoneRoadSide { SAME, OPPOSITE, UNKNOWN }

/** An event of the national file, as the screens tell it. Times are 0 when the file gives none. */
class PhoneRoadEvent internal constructor(
    private val event: RoadEvent,
    val shown: RoadEventShown,
    producedS: Long,
    val aheadKm: Double,
    sameWay: Boolean?,
) {
    val id: String = event.id
    val kind: PhoneRoadKind = PhoneRoadKind.of(event)

    /** As on its signs, empty when unknown. */
    val road: String = RoadEventRules.roadName(event.road)
    val side: PhoneRoadSide = when (sameWay) {
        true -> PhoneRoadSide.SAME
        false -> PhoneRoadSide.OPPOSITE
        null -> PhoneRoadSide.UNKNOWN
    }
    val startMs: Long = (event.startS ?: 0) * MS_PER_S
    val observedMs: Long = (event.observedS ?: 0) * MS_PER_S

    /** When it was seen on the road, else when the file was made. */
    val seenMs: Long = (event.observedS ?: producedS) * MS_PER_S
    val producer: String = event.producer.ifEmpty { SOURCE }

    /** Who reported it and when: the licence of the data asks for it wherever the event is shown. */
    fun attribution(time: String): String = RoadEventRules.attribution(event, time)

    internal companion object {
        const val MS_PER_S = 1000L
        const val SOURCE = "Bison Futé"
    }
}

/** An event to draw. [kind] and [state]: the values of TrafficEvent in C++. */
class PhoneRoadMark internal constructor(
    val latitude: Double,
    val longitude: Double,
    val kind: Int,
    val state: Int,
    val isOnRoute: Boolean,
    val event: PhoneRoadEvent,
)

/** The closures the route goes around: their roads, and when the latest was seen (0 when unknown). */
class PhoneAvoidedClosures internal constructor(val roads: List<String>, val seenMs: Long)

/**
 * The events of VoltNav's national traffic file, on the map and along the route followed: TrafficCenter of Android.
 * The file is the whole country's, so the position and the destination never leave the phone. Main thread only, but for
 * [install].
 */
class PhoneTraffic internal constructor(
    private val map: PhoneMap,
    private val roads: PhoneTrafficMap,
    folder: String,
    private val clock: () -> Long,
) {
    private class Live(val file: NationalTrafficFile, val validUntilS: Long)

    private val folder = File(folder, "traffic")
    private val file = File(this.folder, "traffic-FR.tsv.gz")
    private val validity = File(this.folder, "valid-until.txt")

    private var live: Live? = null
    private var route: List<GeoPoint>? = null
    private var placed: List<RoadEventOnRoute>? = null
    private var placing: Pair<List<GeoPoint>, Live>? = null
    private var events: List<RoadEventAhead> = emptyList()

    private var drawn: Pair<List<RoadEventOnRoute>?, Live>? = null
    private var drawnAtMs = 0L
    private var hasMarks = false

    private val alert = RoadEventAlert()
    private val told = mutableSetOf<String>()
    private var toldAtMs = 0L

    /** Called when [ahead] may have changed, or the file has. */
    var onChange: (() -> Unit)? = null

    /** Off, nothing is asked, shown or avoided. */
    var isOn: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) load() else forget()
        }

    val hasFile: Boolean get() = file.isFile

    /** The events still ahead on the route followed, the nearest first. */
    val ahead: List<PhoneRoadEvent>
        get() = live?.let { live -> events.map { view(it, live.file.producedS) } }.orEmpty()

    /** Those worth a line of the guidance: near, not known to be the other way's, and not out of date. */
    val near: List<PhoneRoadEvent>
        get() = ahead.filter {
            it.aheadKm * M_PER_KM <= SHOW_AHEAD_M && it.side != PhoneRoadSide.OPPOSITE && it.shown != RoadEventShown.STALE
        }

    private fun view(e: RoadEventAhead, producedS: Long) =
        PhoneRoadEvent(e.event, e.shown, producedS, e.aheadM / M_PER_KM, e.sameWay)

    /** The file kept on the phone. */
    fun load() = map.background {
        val kept = try {
            read()
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (kept != null) map.main { received(kept) }
    }

    private fun read(): Live? {
        if (!file.isFile) return null
        val parsed = NationalTrafficFile.parse(gunzip(file.readBytes()))
        // Without the validity of its index, a file is only worth the time it was made.
        val until = validity.takeIf { it.isFile }?.readText()?.toLongOrNull()?.takeIf { it > 0 }
        return Live(parsed, until ?: parsed.producedS)
    }

    /**
     * A file just downloaded, checked against the [sha256] of its index: a refused one leaves the last good one. Off
     * the main thread; [load] then shows it.
     */
    @Throws(Exception::class)
    fun install(path: String, sha256: String, validUntilS: Long) {
        val bytes = File(path).readBytes()
        val got = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        if (got != sha256) throw IOException("The traffic file does not match its index")
        NationalTrafficFile.parse(gunzip(bytes))
        folder.mkdirs()
        val part = File(folder, ".${file.name}.tmp")
        part.writeBytes(bytes)
        if (!part.renameTo(file)) throw IOException("The traffic file cannot be replaced")
        stillValid(validUntilS)
    }

    /** The same file, confirmed by the server until later. */
    fun stillValid(untilS: Long) = validity.writeText(untilS.toString())

    private fun gunzip(bytes: ByteArray) = GZIPInputStream(bytes.inputStream()).bufferedReader().readText()

    private fun received(kept: Live) {
        if (!isOn) return
        live = kept
        avoid(kept)
        onChange?.invoke()
    }

    private fun forget() {
        live = null
        clear()
        map.background { closures().delete() }
        onChange?.invoke()
    }

    private fun clear() {
        placed = null
        placing = null
        events = emptyList()
        drawn = null
        if (hasMarks) roads.show(emptyList())
        hasMarks = false
    }

    private fun closures() = File(roads.closuresFolder(), ClosureAvoidance.FILE_NAME)

    /** Writes what the router avoids: past the validity of the file, it ignores it. */
    private fun avoid(live: Live) = map.background {
        val segments = ClosureAvoidance.closedSegments(live.file.events, clock() / MS_PER_S, live.validUntilS) { a, b ->
            roads.carRoads(PhoneTripPlace(a.lat, a.lon, ""), PhoneTripPlace(b.lat, b.lon, ""), ClosureAvoidance.ROADS_MARGIN_M)
                .mapNotNull(RoadPolyline::parse)
        }
        val target = closures()
        val part = File(target.path + ".tmp")
        try {
            part.writeText(ClosureAvoidance.format(live.file.producedS, live.validUntilS, segments))
            if (!part.renameTo(target)) throw IOException("The closures cannot be replaced")
        } catch (_: IOException) {
            // No avoidance rather than older closures left behind.
            part.delete()
            target.delete()
        }
    }

    /** As [VoltPhone.routeBuilt]. Distances along the route before say nothing of this one. */
    internal fun routeBuilt(flat: DoubleArray?) {
        route = flat?.let { f ->
            List(f.size / FIELDS_PER_POINT) { GeoPoint(f[it * FIELDS_PER_POINT], f[it * FIELDS_PER_POINT + 1]) }
        }
        placed = null
        events = emptyList()
    }

    /** To call at each position of the guidance. */
    fun follow(passedM: Double, remainingS: Double) {
        val live = live ?: return
        val route = route ?: return
        val nowS = clock() / MS_PER_S
        place(route, live)
        draw(live)
        val arrivalS = remainingS.takeIf { it > 0 }?.let { nowS + it.toLong() }
        events = placed?.let { RoadEventsAhead.select(it, passedM, nowS, live.validUntilS, arrivalS) }.orEmpty()
    }

    private fun place(route: List<GeoPoint>, live: Live) {
        val wanted = placing
        if (wanted != null && wanted.first === route && wanted.second === live) return
        val asked = route to live
        placing = asked
        map.background {
            val found = RoadEventsAlongRoute(route).find(live.file.events)
            map.main { if (placing === asked) placed = found }
        }
    }

    /** Once a minute too: an event planned begins, a file gets old. */
    private fun draw(live: Live) {
        val now = clock()
        val onRoute = placed
        val same = drawn?.let { it.first === onRoute && it.second === live } == true
        if (same && now - drawnAtMs < MARKS_EVERY_MS) return
        drawn = onRoute to live
        drawnAtMs = now
        val ids = onRoute.orEmpty().mapTo(HashSet()) { it.event.id }
        val marks = live.file.events.mapNotNull { mark(it, live, now / MS_PER_S, it.id in ids) }
        roads.show(marks)
        hasMarks = marks.isNotEmpty()
    }

    private fun mark(event: RoadEvent, live: Live, nowS: Long, isOnRoute: Boolean): PhoneRoadMark? {
        val kind = RoadEventMark.of(event) ?: return null
        val shown = RoadEventRules.shown(event, nowS, live.validUntilS)
        val state = RoadEventMark.stateCode(shown) ?: return null
        val at = event.points.first()
        val view = PhoneRoadEvent(event, shown, live.file.producedS, 0.0, null)
        return PhoneRoadMark(at.lat, at.lon, kind.code, state, isOnRoute, view)
    }

    /** The guidance is over. */
    internal fun stopped() {
        clear()
        told.clear()
    }

    /** The event that may cover the map of the car for a moment, once. Null most of the time. */
    fun nextAlert(): PhoneRoadEvent? {
        val live = live ?: return null
        return alert.next(events, clock() / MS_PER_S)?.let { view(it, live.file.producedS) }
    }

    /** Null when the route shown goes around nothing. */
    fun avoided(): PhoneAvoidedClosures? {
        val ids = roads.avoidedClosures().toSet()
        if (ids.isEmpty()) return null
        val found = live?.file?.events.orEmpty().filter { it.id in ids }
        val seenS = found.mapNotNull { it.observedS }.maxOrNull() ?: live?.file?.producedS ?: 0
        val names = found.map { RoadEventRules.roadName(it.road) }.filter { it.isNotEmpty() }.distinct()
        return PhoneAvoidedClosures(names, seenS * MS_PER_S)
    }

    /** The same for the guidance: a moment only, not to hide what lies ahead. */
    fun avoidedWhileDriving(): PhoneAvoidedClosures? {
        val ids = roads.avoidedClosures()
        if (ids.isEmpty()) return null
        val now = clock()
        if (told.addAll(ids)) toldAtMs = now
        return if (now - toldAtMs < TOLD_MS) avoided() else null
    }

    private companion object {
        const val MS_PER_S = 1000L
        const val M_PER_KM = 1000.0
        const val FIELDS_PER_POINT = 5
        const val SHOW_AHEAD_M = 30_000.0
        const val MARKS_EVERY_MS = 60_000L
        const val TOLD_MS = 60_000L
    }
}
