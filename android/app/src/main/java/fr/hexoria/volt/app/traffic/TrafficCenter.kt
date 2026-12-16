package fr.hexoria.volt.app.traffic

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import androidx.annotation.MainThread
import androidx.preference.PreferenceManager
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.RoutePoint
import fr.hexoria.volt.ev.traffic.BisonFuteDirProvider
import fr.hexoria.volt.ev.traffic.FileTrafficStore
import fr.hexoria.volt.ev.traffic.FreshnessPolicy
import fr.hexoria.volt.ev.traffic.RefreshStatus
import fr.hexoria.volt.ev.traffic.TrafficAlongRoute
import fr.hexoria.volt.ev.traffic.TrafficEventType
import fr.hexoria.volt.ev.traffic.TrafficOnRoute
import fr.hexoria.volt.ev.traffic.TrafficSnapshot
import fr.hexoria.volt.ev.traffic.UrlConnectionHttpFetcher
import java.io.File
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Experimental traffic information during navigation, display only (gate DISPLAY_ONLY): official open data
 * (Bison Futé / DIR, Licence Ouverte 2.0) reported near the route is shown in the navigation panel. It never
 * changes a route, and nothing is downloaded unless the setting is on. No position is sent: the whole national
 * file is downloaded and placed on the route on the phone.
 */
object TrafficCenter {
    const val KEY_ENABLED = "volt_traffic_enabled"

    private const val REFRESH_MS = 6 * FreshnessPolicy.MINUTE
    private const val RETRY_MS = FreshnessPolicy.MINUTE
    private const val SHOW_AHEAD_M = 30_000.0
    private const val METERS_PER_KM = 1000.0
    private const val FIELDS_PER_POINT = 5

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "volt-traffic").apply { isDaemon = true } }
    private val provider = BisonFuteDirProvider()
    private val policy = FreshnessPolicy()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var snapshot: TrafficSnapshot? = null

    @Volatile private var placed: List<TrafficOnRoute>? = null

    @Volatile private var placedFor: TrafficSnapshot? = null
    private var nextRefreshMs = 0L
    private var refreshing = false
    private var routeChanged = true
    private var listening = false

    @MainThread
    @JvmStatic
    fun onNavigationUpdate(context: Context) {
        val app = context.applicationContext
        if (!isEnabled(app)) {
            placed = null
            return
        }
        startListening()
        val now = System.currentTimeMillis()
        if (!refreshing && now >= nextRefreshMs) refresh(app, now)
        val snap = snapshot ?: return
        if (routeChanged || placedFor !== snap) {
            routeChanged = false
            placedFor = snap
            val profile = Framework.nativeGetRouteEnergyProfile() ?: return
            executor.execute { placed = place(profile, snap, now) }
        }
    }

    @MainThread
    @JvmStatic
    fun reset() {
        placed = null
        placedFor = null
        routeChanged = true
    }

    /** Banner for the navigation panel: the next event reported near the route, or null. */
    @JvmStatic
    fun banner(context: Context): String? {
        if (!isEnabled(context)) return null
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

    private fun isEnabled(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ENABLED, false)

    private fun startListening() {
        if (listening) return
        listening = true
        RoutingController.get().addRouteBuiltListener { routeChanged = true }
    }

    private fun refresh(app: Context, now: Long) {
        refreshing = true
        executor.execute {
            val update = runCatching {
                provider.refresh(UrlConnectionHttpFetcher(), FileTrafficStore(File(app.cacheDir, "traffic")), now)
            }.getOrNull()
            update?.snapshot?.let { snapshot = it }
            val ok = update != null && update.status != RefreshStatus.UNAVAILABLE
            main.post {
                nextRefreshMs = now + if (ok) REFRESH_MS else RETRY_MS
                refreshing = false
            }
        }
    }

    private fun place(profile: DoubleArray, snap: TrafficSnapshot, now: Long): List<TrafficOnRoute> {
        val points = (0 until profile.size / FIELDS_PER_POINT).map {
            val o = it * FIELDS_PER_POINT
            RoutePoint(profile[o], profile[o + 1], profile[o + 2], profile[o + 3])
        }
        if (points.size < 2) return emptyList()
        return TrafficAlongRoute(points).place(snap.events, now)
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
