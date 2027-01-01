package fr.hexoria.volt.app.traffic

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import androidx.annotation.MainThread
import androidx.annotation.VisibleForTesting
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.TrafficEventMark
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.app.data.VoltLiveData
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.traffic.BisonFuteDirProvider
import fr.hexoria.volt.ev.traffic.ClosureAvoidance
import fr.hexoria.volt.ev.traffic.FileTrafficStore
import fr.hexoria.volt.ev.traffic.FreshnessPolicy
import fr.hexoria.volt.ev.traffic.GeoPoint
import fr.hexoria.volt.ev.traffic.MeasuredAhead
import fr.hexoria.volt.ev.traffic.MeasuredStretch
import fr.hexoria.volt.ev.traffic.MeasuredTraffic
import fr.hexoria.volt.ev.traffic.NationalTrafficFile
import fr.hexoria.volt.ev.traffic.RefreshStatus
import fr.hexoria.volt.ev.traffic.RoadEventMark
import fr.hexoria.volt.ev.traffic.RoadEventOnRoute
import fr.hexoria.volt.ev.traffic.RoadEventRules
import fr.hexoria.volt.ev.traffic.RoadEventShown
import fr.hexoria.volt.ev.traffic.RoadEventsAhead
import fr.hexoria.volt.ev.traffic.RoadEventsAlongRoute
import fr.hexoria.volt.ev.traffic.RoadEventsBoard
import fr.hexoria.volt.ev.traffic.RoadPolyline
import fr.hexoria.volt.ev.traffic.StationSpeed
import fr.hexoria.volt.ev.traffic.TrafficAlongRoute
import fr.hexoria.volt.ev.traffic.TrafficEventType
import fr.hexoria.volt.ev.traffic.TrafficExposure
import fr.hexoria.volt.ev.traffic.TrafficLocation
import fr.hexoria.volt.ev.traffic.TrafficOnRoute
import fr.hexoria.volt.ev.traffic.TrafficSnapshot
import fr.hexoria.volt.ev.traffic.UrlConnectionHttpFetcher
import java.io.File
import java.io.IOException
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Experimental traffic information during navigation, display only (gate DISPLAY_ONLY): official open data
 * (Bison Futé / DIR, Licence Ouverte 2.0) reported near the route is shown in the navigation panel. It never
 * changes a route, and nothing is downloaded unless the setting is on. No position is sent: the whole national
 * file is downloaded and placed on the route on the phone.
 *
 * A build with a VoltNav server reads the server's national file instead (Bison Futé Action B and C plus the open
 * feed, `tools/volt/traffic/relay`), through [VoltLiveData]; other builds keep reading the open feed directly.
 */
object TrafficCenter {
    const val KEY_ENABLED = "volt_traffic_enabled"

    /** Measured slowdowns ([measuredAhead]): experimental, off until seen on an emulator, then on the road. */
    const val KEY_MEASURED = "volt_traffic_measured"
    private const val TAG = "VoltTraffic"

    private const val REFRESH_MS = 6 * FreshnessPolicy.MINUTE
    private const val NATIONAL_REFRESH_MS = 5 * FreshnessPolicy.MINUTE
    private const val MS_PER_S = 1000L
    private const val MARKS_EVERY_MS = 60_000L
    private const val RETRY_MS = FreshnessPolicy.MINUTE
    private const val SHOW_AHEAD_M = 30_000.0
    private const val METERS_PER_KM = 1000.0
    private const val FIELDS_PER_POINT = 5

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "volt-traffic").apply { isDaemon = true } }
    private val provider = BisonFuteDirProvider()

    // With the server's national file, the speeds still come from the open DIR feed: the file has no speeds.
    private val speedsProvider = BisonFuteDirProvider(eventsUrl = null)
    private val policy = FreshnessPolicy()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var snapshot: TrafficSnapshot? = null

    @Volatile private var placed: List<TrafficOnRoute>? = null

    @Volatile private var placedFor: TrafficSnapshot? = null

    @Volatile private var national: List<RoadEventOnRoute>? = null

    @Volatile private var nationalFor: NationalTrafficFile? = null

    /** Last snapshot holding speeds and the table locating their stations (open DIR feed). */
    @Volatile private var speeds: TrafficSnapshot? = null

    @Volatile private var speedSites: Map<String, TrafficLocation> = emptyMap()

    /** The measured stretches of the current route, with the route they were placed on. */
    @Volatile private var measured: Pair<MeasuredTraffic, List<MeasuredStretch>>? = null

    @Volatile private var measuredFor: TrafficSnapshot? = null
    private var measuredRouteChanged = true
    private var nextRefreshMs = 0L
    private var refreshing = false
    private var routeChanged = true
    private var listening = false

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context, secondsLeft: Int = 0) {
        val app = context.applicationContext
        if (!isEnabled(app)) {
            placed = null
            measured = null
            RoadEventsBoard.publish(emptyList())
            clearMarks()
            removeClosures()
            return
        }
        startListening()
        val now = System.currentTimeMillis()
        if (!refreshing && now >= nextRefreshMs) refresh(app, now)
        if (isMeasuredOn(app)) placeMeasured(now) else measured = null
        if (VoltLiveData.enabled()) {
            onNationalUpdate(app, now, secondsLeft)
            return
        }
        val snap = snapshot ?: return
        if (routeChanged || placedFor !== snap) {
            routeChanged = false
            placedFor = snap
            val profile = Framework.nativeGetRouteEnergyProfile() ?: return
            executor.execute { placed = place(profile, snap, now) }
        }
    }

    @Volatile private var marksFor: List<RoadEventOnRoute>? = null
    private var marksAtMs = 0L
    private var marksShown = false

    /**
     * Draws the events on the map (engine of the map thread). Redone when the file or the route placement changes,
     * and once a minute so an event turns planned → current → stale on time; the engine skips identical lists.
     */
    private fun drawMarks(context: Context, live: VoltLiveData.Traffic, now: Long) {
        val onRoute = national
        if (onRoute === marksFor && now - marksAtMs < MARKS_EVERY_MS) return
        marksFor = onRoute
        marksAtMs = now
        val nowS = now / MS_PER_S
        val ids = onRoute.orEmpty().mapTo(HashSet()) { it.event.id }
        val time = DateFormat.getTimeFormat(context)
        val marks = live.file.events.mapNotNull { e ->
            val kind = RoadEventMark.of(e)?.code ?: return@mapNotNull null
            val state =
                RoadEventMark.stateCode(RoadEventRules.shown(e, nowS, live.validUntilS)) ?: return@mapNotNull null
            val p = e.points.first()
            val seen = time.format(Date((e.observedS ?: live.file.producedS) * MS_PER_S))
            val title = listOf(VoltRoadEventText.label(context, e), RoadEventRules.roadName(e.road))
                .filter { it.isNotEmpty() }.joinToString(" · ")
            TrafficEventMark(p.lat, p.lon, kind, state, e.id in ids, title, RoadEventRules.attribution(e, seen))
        }
        Framework.nativeSetTrafficEvents(marks.toTypedArray())
        marksShown = marks.isNotEmpty()
    }

    private fun clearMarks() {
        if (!marksShown) return
        Framework.nativeSetTrafficEvents(emptyArray())
        marksShown = false
        marksFor = null
    }

    private fun onNationalUpdate(context: Context, now: Long, secondsLeft: Int) {
        val live = VoltLiveData.traffic ?: return
        updateClosures(live)
        drawMarks(context, live, now)
        val file = live.file
        if (routeChanged) {
            // Distances along the previous route say nothing about this one.
            national = null
            RoadEventsBoard.publish(emptyList())
        }
        national?.let { onRoute ->
            // Android Auto reads the same selection (libs/car), with its own texts.
            val nowS = now / MS_PER_S
            val arrivalS = if (secondsLeft > 0) nowS + secondsLeft else null
            val passed = Framework.nativeGetRouteDistanceFromBeginM()
            RoadEventsBoard.publish(RoadEventsAhead.select(onRoute, passed, nowS, live.validUntilS, arrivalS))
        }
        if (routeChanged || nationalFor !== file) {
            routeChanged = false
            nationalFor = file
            val profile = Framework.nativeGetRouteEnergyProfile() ?: return
            executor.execute {
                val found = placeNational(profile, file)
                main.post { if (nationalFor === file && !routeChanged) national = found }
            }
        }
    }

    /** Places the measured speeds on the route, again for a new route or new measurements (worker thread). */
    private fun placeMeasured(now: Long) {
        val snap = speeds ?: return
        if (!measuredRouteChanged && measuredFor === snap) return
        if (measuredRouteChanged) measured = null
        measuredRouteChanged = false
        measuredFor = snap
        val profile = Framework.nativeGetRouteEnergyProfile() ?: return
        val sites = speedSites
        executor.execute {
            val points = routePoints(profile)
            if (points.size < 2) return@execute
            val route = MeasuredTraffic(points)
            val measures = snap.speeds.map { StationSpeed(it.siteId, it.speedKmh, it.measuredAtMs) }
            val found = route.place(measures, sites, now)
            main.post { if (measuredFor === snap && !measuredRouteChanged) measured = route to found }
        }
    }

    /**
     * What the state's counting stations measure on the route ahead, null without measurements placed on it (traffic
     * off, no feed, or a route the stations do not cover): unknown traffic, never « fluid ».
     */
    @MainThread
    fun measuredAhead(): MeasuredAhead? {
        val (route, stretches) = measured ?: return null
        return route.ahead(stretches, Framework.nativeGetRouteDistanceFromBeginM(), System.currentTimeMillis())
    }

    /** What the stations measured last and where they are, to compare other routes; null without any. */
    @MainThread
    internal fun measures(context: Context): Pair<List<StationSpeed>, Map<String, TrafficLocation>>? {
        val snap = speeds?.takeIf { isEnabled(context) && isMeasuredOn(context) } ?: return null
        return snap.speeds.map { StationSpeed(it.siteId, it.speedKmh, it.measuredAtMs) } to speedSites
    }

    /** Seconds the arrival time gains from slowdowns measured ahead; 0 when nothing measured says so. */
    @MainThread
    @JvmStatic
    fun measuredDelaySeconds(): Long = measuredAhead()?.delayS ?: 0L

    /** The next measured slowdown within [SHOW_AHEAD_M], with its speed and the time of the measurement. */
    private fun measuredBanner(context: Context): String? {
        val ahead = measuredAhead() ?: return null
        val next = ahead.nextSlow ?: return null
        val passed = Framework.nativeGetRouteDistanceFromBeginM()
        if (next.startM - passed > SHOW_AHEAD_M) return null
        val km = String.format(Locale.getDefault(), "%.0f", ((next.startM - passed) / METERS_PER_KM).coerceAtLeast(1.0))
        val road = next.roadRef?.let { " · $it" }.orEmpty()
        val time = DateFormat.getTimeFormat(context).format(Date(next.measuredAtMs))
        return context.getString(R.string.volt_traffic_measured_slow, km, road, next.measuredKmh.toInt(), time)
    }

    /** Traffic reported on the route ahead; null when nothing recent enough says so, which is not « no traffic ». */
    @MainThread
    fun exposure(): TrafficExposure? {
        val live = VoltLiveData.traffic?.takeIf { VoltLiveData.enabled() && national != null } ?: return null
        val fresh = System.currentTimeMillis() / MS_PER_S <= live.validUntilS
        return if (fresh) TrafficExposure.of(RoadEventsBoard.current) else null
    }

    @MainThread
    @JvmStatic
    fun reset() {
        VoltRouteClosures.reset()
        RoadEventsBoard.publish(emptyList())
        clearMarks()
        placed = null
        placedFor = null
        measured = null
        measuredFor = null
        measuredRouteChanged = true
        national = null
        nationalFor = null
        routeChanged = true
    }

    /** Banner for the navigation panel: the next event reported near the route, or null. */
    @JvmStatic
    fun banner(context: Context): String? {
        if (!isEnabled(context)) return null
        val event = if (VoltLiveData.enabled()) nationalBanner(context) else openBanner(context)
        return event ?: measuredBanner(context)
    }

    private fun openBanner(context: Context): String? {
        val snap = snapshot ?: return null
        val feed = snap.eventsFeed ?: return null
        val now = System.currentTimeMillis()
        if (policy.eventsAge(feed.referenceMs, now) == FreshnessPolicy.Age.EXPIRED) return null
        val passed = Framework.nativeGetRouteDistanceFromBeginM()
        val ahead = placed.orEmpty().filter { it.routeM - passed in 0.0..SHOW_AHEAD_M }
        val next = ahead.firstOrNull() ?: return null
        val km = String.format(Locale.getDefault(), "%.0f", ((next.routeM - passed) / METERS_PER_KM).coerceAtLeast(1.0))
        val road = next.event.location.roadRef?.let { " · $it" }.orEmpty()
        val time = DateFormat.getTimeFormat(context).format(Date(feed.referenceMs))
        val text = context.getString(R.string.volt_traffic_banner, label(context, next.event.type), km, road, time)
        return if (ahead.size > 1) context.getString(R.string.volt_traffic_banner_more, text, ahead.size - 1) else text
    }

    private fun isMeasuredOn(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_MEASURED, false)

    private fun isEnabled(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ENABLED, VoltLiveData.enabled())

    /**
     * Alpha 6: shown by default where the server's national file exists (Guillaume, 22/12), off elsewhere; a choice
     * the person made is never changed. Written once so the settings switch shows the real state.
     */
    @JvmStatic
    fun applyDefault(context: Context) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        if (!prefs.contains(KEY_ENABLED)) prefs.edit { putBoolean(KEY_ENABLED, VoltLiveData.enabled()) }
    }

    @Volatile private var closuresFor: VoltLiveData.Traffic? = null

    /**
     * At start: fetches the national file once, so a route planned before any guidance already avoids the certain
     * closures (the file is small and asked without position). Nothing when traffic is off or without a server.
     */
    @JvmStatic
    fun warmUp(context: Context) {
        val app = context.applicationContext
        if (!VoltLiveData.enabled() || !isEnabled(app)) {
            removeClosures()
            return
        }
        executor.execute {
            VoltLiveData.refresh(app, VoltLiveData.Feed.TRAFFIC)
            VoltLiveData.traffic?.let { main.post { updateClosures(it) } }
        }
    }

    /**
     * Writes the closures the router avoids ([ClosureAvoidance]) for a new national file. The router reads them at
     * each route; past the file's validity it ignores them and routes as without traffic.
     */
    private fun updateClosures(live: VoltLiveData.Traffic) {
        if (closuresFor === live) return
        closuresFor = live
        executor.execute {
            val nowS = System.currentTimeMillis() / MS_PER_S
            val segments = runCatching {
                ClosureAvoidance.closedSegments(live.file.events, nowS, live.validUntilS) { a, b ->
                    Framework.nativeVoltCarRoadsAround(a.lat, a.lon, b.lat, b.lon, ClosureAvoidance.ROADS_MARGIN_M)
                        .mapNotNull(RoadPolyline::parse)
                }
            }.getOrDefault(emptyList())
            val target = closuresFile()
            val tmp = File(target.path + ".tmp")
            try {
                tmp.writeText(ClosureAvoidance.format(live.file.producedS, live.validUntilS, segments))
                if (!tmp.renameTo(target)) throw IOException("rename to ${target.name}")
            } catch (e: IOException) {
                // Unwritable folder or full disk: no avoidance rather than a crash, and no older closures left behind.
                Logger.w(TAG, "Closures not written", e)
                tmp.delete()
                target.delete()
            }
        }
    }

    /**
     * The sentence telling why the current route leaves the obvious way: the closures it was rebuilt to avoid (null
     * when none), with their roads and the time of the source data.
     */
    @JvmStatic
    fun avoidedClosuresText(context: Context): String? {
        val ids = Framework.nativeGetVoltAvoidedClosures()?.toSet().orEmpty()
        if (ids.isEmpty()) return null
        val live = VoltLiveData.traffic
        val events = live?.file?.events.orEmpty().filter { it.id in ids }
        val roads = events.map { RoadEventRules.roadName(it.road) }.filter { it.isNotEmpty() }.distinct()
        val seenS = events.mapNotNull { it.observedS }.maxOrNull() ?: live?.file?.producedS
        val time = seenS?.let { DateFormat.getTimeFormat(context).format(Date(it * MS_PER_S)) }.orEmpty()
        val detail = (roads + "Bison Futé" + time).filter { it.isNotEmpty() }.joinToString(", ")
        return context.getString(R.string.volt_traffic_route_avoids_closure, detail)
    }

    private fun removeClosures() {
        if (closuresFor == null && !closuresFile().exists()) return
        closuresFor = null
        executor.execute { closuresFile().delete() }
    }

    private fun closuresFile() = File(Framework.nativeGetWritableDir(), ClosureAvoidance.FILE_NAME)

    private fun startListening() {
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener {
            routeChanged = true
            measuredRouteChanged = true
        }
    }

    private fun refresh(app: Context, now: Long) {
        refreshing = true
        if (VoltLiveData.enabled()) {
            executor.execute {
                val ok = VoltLiveData.refresh(app, VoltLiveData.Feed.TRAFFIC) !is VoltLiveData.Outcome.Failed
                if (isMeasuredOn(app)) refreshSpeeds(app, now, speedsProvider)
                main.post {
                    nextRefreshMs = now + if (ok) NATIONAL_REFRESH_MS else RETRY_MS
                    refreshing = false
                }
            }
            return
        }
        executor.execute {
            val update = runCatching {
                provider.refresh(UrlConnectionHttpFetcher(), FileTrafficStore(File(app.cacheDir, "traffic")), now)
            }.getOrNull()
            update?.snapshot?.let { snapshot = it }
            update?.let { keepSpeeds(it.snapshot, it.speedLocations) }
            val ok = update != null && update.status != RefreshStatus.UNAVAILABLE
            main.post {
                nextRefreshMs = now + if (ok) REFRESH_MS else RETRY_MS
                refreshing = false
            }
        }
    }

    /** Worker thread. A failed download keeps the last speeds, which age out by themselves ([MeasuredTraffic]). */
    private fun refreshSpeeds(app: Context, now: Long, from: BisonFuteDirProvider) {
        val update = runCatching {
            from.refresh(UrlConnectionHttpFetcher(), FileTrafficStore(File(app.cacheDir, "traffic-speeds")), now)
        }.getOrNull() ?: return
        keepSpeeds(update.snapshot, update.speedLocations)
    }

    @VisibleForTesting
    internal fun keepSpeeds(snap: TrafficSnapshot?, sites: Map<String, TrafficLocation>) {
        if (snap == null || snap.speeds.isEmpty()) return
        if (sites.isNotEmpty()) speedSites = sites
        speeds = snap
    }

    private fun routePoints(profile: DoubleArray): List<RoutePoint> = (0 until profile.size / FIELDS_PER_POINT).map {
        val o = it * FIELDS_PER_POINT
        RoutePoint(profile[o], profile[o + 1], profile[o + 2], profile[o + 3])
    }

    private fun place(profile: DoubleArray, snap: TrafficSnapshot, now: Long): List<TrafficOnRoute> {
        val points = (0 until profile.size / FIELDS_PER_POINT).map {
            val o = it * FIELDS_PER_POINT
            RoutePoint(profile[o], profile[o + 1], profile[o + 2], profile[o + 3])
        }
        if (points.size < 2) return emptyList()
        return TrafficAlongRoute(points).place(snap.events, now)
    }

    private fun placeNational(profile: DoubleArray, file: NationalTrafficFile): List<RoadEventOnRoute> {
        val points = (0 until profile.size / FIELDS_PER_POINT).map {
            GeoPoint(profile[it * FIELDS_PER_POINT], profile[it * FIELDS_PER_POINT + 1])
        }
        return RoadEventsAlongRoute(points).find(file.events)
    }

    /** Stale or hidden events are not announced; an unconfirmed or planned one says so. */
    private fun nationalBanner(context: Context): String? {
        val live = VoltLiveData.traffic ?: return null
        val nowS = System.currentTimeMillis() / MS_PER_S
        val passed = Framework.nativeGetRouteDistanceFromBeginM()
        // An event on the opposite carriageway is not announced; an unverified direction still is.
        val near = national.orEmpty().filter { it.routeM - passed in 0.0..SHOW_AHEAD_M && it.sameWay != false }
        val ahead = near.mapNotNull { hit ->
            val what = VoltRoadEventText.label(context, hit.event)
            when (RoadEventRules.shown(hit.event, nowS, live.validUntilS)) {
                RoadEventShown.CONFIRMED -> hit to what

                RoadEventShown.UNCONFIRMED ->
                    hit to context.getString(R.string.volt_traffic_unconfirmed, what)

                RoadEventShown.PLANNED ->
                    hit to context.getString(R.string.volt_traffic_planned, what)

                RoadEventShown.STALE, RoadEventShown.HIDDEN -> null
            }
        }
        val (next, what) = ahead.firstOrNull() ?: return null
        val km = String.format(Locale.getDefault(), "%.0f", ((next.routeM - passed) / METERS_PER_KM).coerceAtLeast(1.0))
        val road = next.event.road.takeIf { it.isNotEmpty() }?.let { " · ${RoadEventRules.roadName(it)}" }.orEmpty()
        val seen = next.event.observedS ?: live.file.producedS
        val time = DateFormat.getTimeFormat(context).format(Date(seen * MS_PER_S))
        val producer = next.event.producer.ifEmpty { "Bison Futé" }
        val text = context.getString(R.string.volt_traffic_banner_by, what, km, road, producer, time)
        return if (ahead.size > 1) context.getString(R.string.volt_traffic_banner_more, text, ahead.size - 1) else text
    }

    private fun label(context: Context, type: TrafficEventType): String = context.getString(
        when (type) {
            TrafficEventType.CLOSURE -> R.string.volt_traffic_closure
            TrafficEventType.LANE_RESTRICTION -> R.string.volt_traffic_lanes
            TrafficEventType.ROADWORKS -> R.string.volt_traffic_roadworks
            TrafficEventType.ACCIDENT -> R.string.volt_traffic_accident
            TrafficEventType.OBSTRUCTION -> R.string.volt_traffic_obstruction
            TrafficEventType.CONGESTION -> R.string.volt_traffic_congestion
            TrafficEventType.SPEED_RESTRICTION -> R.string.volt_traffic_speed
            TrafficEventType.WEATHER -> R.string.volt_traffic_weather
            TrafficEventType.OTHER -> R.string.volt_traffic_other
        },
    )
}
