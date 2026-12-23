package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.Map
import app.organicmaps.sdk.location.LocationHelper
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.location.LocationState
import app.organicmaps.sdk.location.LocationUtils
import app.organicmaps.sdk.routing.RoutingController

/**
 * Organic Maps stops asking for positions when the phone's location is turned off, and waits for a tap on « My
 * position ». The driver who turns it on again expects the position, and a guidance under way needs it: it is asked
 * for again by itself. Never after the driver stopped it with the button, nor after a refusal while it is on.
 */
internal class VoltLocationReturn(
    private val context: Context,
    private val helper: LocationHelper,
    /** The map is there, and shown, guiding or in the car. */
    private val needed: () -> Boolean,
    private val askAgain: () -> Unit,
) : LocationListener,
    DefaultLifecycleObserver {
    private val main = Handler(Looper.getMainLooper())
    private val check = Runnable { resume() }

    /** Registered while the phone's location is off; null otherwise. */
    private var receiver: BroadcastReceiver? = null

    override fun onLocationUpdated(location: Location) {
        // A saved position is replayed to a new listener: it says nothing about the present.
        if (helper.isActive) forget()
    }

    override fun onLocationDisabled() = watch()

    override fun onLocationResolutionRequired(pendingIntent: PendingIntent) = watch()

    /** Back from the system settings. */
    override fun onStart(owner: LifecycleOwner) = checkSoon()

    private fun watch() {
        if (receiver != null || LocationUtils.areLocationServicesTurnedOn(context)) return
        val onChange = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = checkSoon()
        }
        receiver = onChange
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION)
        filter.addAction(LocationManager.MODE_CHANGED_ACTION)
        ContextCompat.registerReceiver(context, onChange, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun forget() {
        main.removeCallbacks(check)
        receiver?.let(context::unregisterReceiver)
        receiver = null
    }

    // The providers come back one by one, and Google's own dialog restarts the position when it is accepted.
    private fun checkSoon() {
        if (receiver == null) return
        main.removeCallbacks(check)
        main.postDelayed(check, SETTLE_MS)
    }

    private fun resume() {
        if (helper.isActive) return forget()
        if (!LocationUtils.areLocationServicesTurnedOn(context)) return
        if (!LocationUtils.checkLocationPermission(context) || !needed()) return
        forget()
        Log.i(TAG, "Location is on again: asking for the position")
        askAgain()
    }

    companion object {
        private const val TAG = "VoltLocationReturn"
        private const val SETTLE_MS = 1_000L

        /** Once the core is ready, for the life of the process. */
        @JvmStatic
        fun install(app: MwmApplication) {
            val helper = app.locationHelper
            val lifecycle = ProcessLifecycleOwner.get().lifecycle
            val needed = {
                Map.isEngineCreated() &&
                    (
                        lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) ||
                            RoutingController.get().isNavigating ||
                            app.displayManager.isCarDisplayUsed
                        )
            }
            val again = VoltLocationReturn(app, helper, needed) { askAgain(helper) }
            helper.addListener(again)
            lifecycle.addObserver(again)
        }

        @SuppressLint("MissingPermission") // checked by resume()
        private fun askAgain(helper: LocationHelper) {
            // What a tap on « My position » does; in the car, or without the map screen, nobody else starts it.
            if (LocationState.getMode() == LocationState.NOT_FOLLOW_NO_POSITION) LocationState.nativeSwitchToNextMode()
            if (!helper.isActive) helper.start()
        }
    }
}
