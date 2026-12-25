package fr.hexoria.volt.app.onboarding

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.location.LocationUtils
import app.organicmaps.sdk.util.Config
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.maps.VoltOfflineDownload
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.ev.onboarding.FirstRunFacts
import fr.hexoria.volt.ev.onboarding.FirstRunState

/**
 * The first run on Android ([FirstRunState] has the rules, shared with iOS): it opens between the splash and the map,
 * only from the launcher icon, so a shared place or an invitation link goes straight to its own screen.
 */
object VoltFirstRun {
    private const val KEY_STATE = "volt_first_run"

    /** The offer Alpha 3 to 6 made over the map: whoever answered "later" then is not asked again. */
    private const val KEY_VEHICLE_ASKED = "volt_vehicle_welcome_done"

    /**
     * The map of where the phone is. Position unknown: false, whatever maps are there, since nothing tells that they
     * are the right ones; the maps screen says so and can be passed. Replaced in tests, which have no native library.
     */
    internal var mapsOnPhone: (Context) -> Boolean = { context ->
        lastPosition(context)?.let { p ->
            val here = MapManager.nativeFindCountries(doubleArrayOf(p.latitude), doubleArrayOf(p.longitude)).orEmpty()
            if (here.isEmpty()) anyMap() else here.any { MapManager.nativeGetStatus(it) in ON_PHONE }
        } ?: false
    }

    /**
     * At least one map, wherever it is. The count of the core is never 0: it has the two world files of the app.
     * Replaced in tests too.
     */
    internal var anyMap: () -> Boolean = { VoltDataManager.mapRegions().isNotEmpty() }

    /**
     * A download was asked for: the maps screen has its answer, though the maps are not there yet. What is left of it
     * is on the home bar and in "Maps around you" (VoltOfflineCard). Replaced in tests.
     */
    internal var downloadAsked: (Context) -> Boolean = {
        VoltOfflineDownload.view != null || VoltOfflineDownload.job(it) != null
    }

    /** What the core remembers of the first start, so that the map does not ask again. Replaced in tests too. */
    internal var locationAsked: () -> Unit = { Config.setLocationRequested() }
    internal var mapOpened: (Context) -> Unit = { Config.setFirstStartDialogSeen(it) }

    /** After an update, a sharing chosen earlier may still be on. */
    internal fun sharesNothing(context: Context): Boolean =
        VoltTesters.levels(context).isEmpty() && !TelemetryPrefs(context).consent.enabled

    /** Over for good, whatever maps are there: "finished" says nothing of the maps. */
    fun finish(context: Context) = save(context, state(context).copy(finished = true))

    /** Before the core is loaded: the first run may still ask for the location itself, at the maps screen. */
    @JvmStatic
    fun mayOpen(context: Context, intent: Intent): Boolean =
        intent.action == Intent.ACTION_MAIN && !state(context).finished && !VoltTripResume.hasTrip()

    /** Once the core is loaded. True when the first run was opened in place of the map, which it opens at its end. */
    @JvmStatic
    fun open(splash: Activity, intent: Intent): Boolean {
        if (!mayOpen(splash, intent)) return false
        if (state(splash).screen(facts(splash)) == null) {
            finish(splash)
            return false
        }
        splash.startActivity(Intent(splash, VoltFirstRunActivity::class.java))
        return true
    }

    /**
     * The person passed the maps screen without giving the location: the map opens without the system question, once.
     * The position button and the route planner ask for it when it is needed.
     */
    @JvmStatic
    fun takeLocationLater(): Boolean = locationLater.also { locationLater = false }

    internal var locationLater = false

    internal fun state(context: Context): FirstRunState =
        FirstRunState.decode(prefs(context).getString(KEY_STATE, null))

    internal fun save(context: Context, state: FirstRunState) =
        prefs(context).edit { putString(KEY_STATE, state.encode()) }

    internal fun facts(context: Context) = FirstRunFacts(
        hasVehicle = VoltGarage.get(context).vehicles.isNotEmpty() ||
            prefs(context).getBoolean(KEY_VEHICLE_ASKED, false),
        hasMaps = mapsOnPhone(context),
        testersOpen = VoltTesters.allowed && !VoltTesters.enrolled(context),
    )

    /** Without waiting for a fix, and without asking for anything. An old one may be from another region: unknown. */
    @SuppressLint("MissingPermission")
    private fun lastPosition(context: Context): Location? {
        if (!LocationUtils.checkLocationPermission(context)) return null
        val manager = context.getSystemService(LocationManager::class.java)
        val known = manager?.getProviders(true).orEmpty().mapNotNull { manager?.getLastKnownLocation(it) } +
            listOfNotNull(MwmApplication.from(context).locationHelper.savedLocation)
        return known.maxByOrNull { it.elapsedRealtimeNanos }
            ?.takeIf { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos <= MAX_AGE_NS }
    }

    private const val MAX_AGE_NS = 3_600_000_000_000L // one hour

    private val ON_PHONE = setOf(CountryItem.STATUS_DONE, CountryItem.STATUS_UPDATABLE)

    private fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context)
}
