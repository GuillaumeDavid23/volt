package fr.hexoria.volt.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.telemetry.VoltTelemetryHost
import fr.hexoria.volt.app.voice.VoltNavVoice
import fr.hexoria.volt.ev.lifecycle.AppPresence
import fr.hexoria.volt.ev.lifecycle.MemoryTrim

/**
 * VoltNav's side of the process lifecycle: whether the driver sees the app (phone or Android Auto) and what to free
 * when Android reports memory pressure. The decisions are [MemoryTrim] and [fr.hexoria.volt.ev.lifecycle.ObdKeepAlive]
 * (libs/ev, tested on the JVM); nothing is released while guiding or with Android Auto open.
 *
 * Organic Maps' own caches are not handled here: MwmActivity.onTrimMemory calls `Framework.nativeMemoryWarning`
 * and the core clears its caches when it goes to the background (Framework::EnterBackground). No native call here,
 * so this can be registered before the core exists (VoltAppStartTest).
 */
object VoltLifecycle : ComponentCallbacks2 {
    private const val TAG = "VoltLifecycle"

    @Volatile
    var carConnected = false
        private set

    private var installed = false

    /** From Application.onCreate (VoltAppStart.beforeCore). */
    @JvmStatic
    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerComponentCallbacks(this)
    }

    /** From AndroidAutoSession.onCreate / onDestroy. */
    @JvmStatic
    fun onCarSession(connected: Boolean) {
        carConnected = connected
        VoltTelemetryHost.onCarSession(connected)
        VoltSetup.onCarSession(connected)
    }

    @JvmStatic
    fun presence(): AppPresence {
        val routing = RoutingController.get()
        return AppPresence(
            appVisible = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
            carConnected = carConnected,
            navigating = routing.isNavigating,
            planning = routing.isPlanning,
        )
    }

    override fun onTrimMemory(level: Int) {
        val presence = presence()
        val release = MemoryTrim.release(level, presence)
        var freed = false
        if (MemoryTrim.Release.VOICE_MODEL in release) freed = VoltNavVoice.releaseIdle()
        Log.i(TAG, "Trim memory $level ($presence): released ${if (freed) release else "nothing"}")
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() = onTrimMemory(MemoryTrim.TRIM_MEMORY_COMPLETE)
}
