package fr.hexoria.volt.app.playupdate

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.view.View
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.app.VoltSavedState
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit

/**
 * When VoltNav speaks of a new version of the store (docs/volt/REMOTE_UPDATES.md): never while a trip is prepared or
 * driven, never while the car shows VoltNav or moves. The user starts the download, then chooses to restart. Main
 * thread.
 */
object VoltStoreUpdate {
    /** What the phone is doing that a dialog or a restart would disturb. */
    internal data class Now(
        val navigating: Boolean = false,
        val planning: Boolean = false,
        val carConnected: Boolean = false,
        val tripToResume: Boolean = false,
        val moving: Boolean = false,
    ) {
        val quiet get() = !navigating && !planning && !carConnected && !tripToResume && !moving
    }

    private const val PREFS = "volt_store_update"
    private const val KEY_VERSION = "offered_version"
    private const val KEY_AT = "offered_ms"

    /** The same version is not offered on the map again before. */
    private val AGAIN_MS = TimeUnit.DAYS.toMillis(7)

    /** Walking pace: above, the phone is in a car. */
    private const val MOVING_MPS = 1.5f
    private val FRESH_NS = TimeUnit.MINUTES.toNanos(1)

    internal var create: (Context) -> StoreUpdate? = StoreUpdates::of
    internal var now: (Context) -> Now = ::read
    private var store: StoreUpdate? = null
    private var created = false
    private var shownOn = WeakReference<Activity>(null)
    private var bar = WeakReference<Snackbar>(null)
    private var listens = false
    private val observers = mutableSetOf<Runnable>()

    var status = StoreUpdate.Status(StoreUpdate.State.UNKNOWN)
        private set

    /** Whether a store updates this build at all. */
    fun exists(context: Context): Boolean {
        if (!created) {
            created = true
            store = create(context.applicationContext)
        }
        return store != null
    }

    fun mayRestart(context: Context): Boolean = now(context).quiet

    fun observe(changed: Runnable) = observers.add(changed)

    fun forget(changed: Runnable) = observers.remove(changed)

    /** From the map screen, each time it comes to the front. */
    @JvmStatic
    fun onShown(activity: Activity) {
        if (!exists(activity)) return
        shownOn = WeakReference(activity)
        if (!listens) {
            listens = true
            // The end of the guidance is the moment to speak of a version downloaded on the way.
            RoutingController.get().addNavigationStateListener { active ->
                if (active) bar.get()?.dismiss() else shownOn.get()?.let(::propose)
            }
        }
        if (now(activity).quiet) check(activity)
    }

    fun check(context: Context) {
        if (!exists(context)) return
        store?.check {
            status = it
            observers.toList().forEach(Runnable::run)
            shownOn.get()?.let(::propose)
        }
    }

    /** From the settings screen, or the message on the map. */
    fun download(activity: Activity) {
        store?.download(activity)
    }

    /** False when a trip is under way: nothing happens. */
    fun restart(context: Context): Boolean {
        if (status.state != StoreUpdate.State.READY || !mayRestart(context)) return false
        store?.restart()
        return true
    }

    private fun propose(activity: Activity) {
        // Another screen of the app is in front: said when the map comes back.
        val inFront = (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
        if (!inFront || !now(activity).quiet) return
        val (text, action) = when (status.state) {
            StoreUpdate.State.READY -> R.string.volt_center_ready to R.string.volt_center_restart

            StoreUpdate.State.AVAILABLE -> {
                if (!isNewOffer(activity)) return
                R.string.volt_center_available to R.string.volt_center_download
            }

            else -> return
        }
        val root = activity.findViewById<View>(android.R.id.content) ?: return
        if (bar.get()?.isShownOrQueued == true) return
        val ready = status.state == StoreUpdate.State.READY
        val duration = if (ready) Snackbar.LENGTH_INDEFINITE else OFFER_MS
        Snackbar.make(root, text, duration)
            .setAction(action) { if (ready) restart(activity) else download(activity) }
            .also { bar = WeakReference(it) }
            .show()
    }

    /** True once per version and week. */
    private fun isNewOffer(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = System.currentTimeMillis()
        val same = prefs.getInt(KEY_VERSION, 0) == status.versionCode
        if (same && at - prefs.getLong(KEY_AT, 0) in 0 until AGAIN_MS) return false
        prefs.edit {
            putInt(KEY_VERSION, status.versionCode)
            putLong(KEY_AT, at)
        }
        return true
    }

    private fun read(context: Context): Now {
        val app = MwmApplication.from(context)
        val routing = RoutingController.get()
        val at = app.locationHelper.savedLocation
        return Now(
            navigating = routing.isNavigating,
            planning = routing.isPlanning,
            carConnected = app.displayManager.isCarConnected,
            tripToResume = VoltSavedState.string(context, "volt_trip_snapshot") != null,
            moving = at != null && at.hasSpeed() && at.speed > MOVING_MPS &&
                SystemClock.elapsedRealtimeNanos() - at.elapsedRealtimeNanos < FRESH_NS,
        )
    }

    /** Long enough to be read; the settings keep the offer. */
    private const val OFFER_MS = 10_000

    /** Tests share one process. */
    internal fun resetForTests() {
        create = StoreUpdates::of
        now = ::read
        store = null
        created = false
        listens = false
        status = StoreUpdate.Status(StoreUpdate.State.UNKNOWN)
        observers.clear()
        bar = WeakReference(null)
    }
}
