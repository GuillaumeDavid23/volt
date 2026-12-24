package fr.hexoria.volt.app.testers

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.core.content.edit
import app.organicmaps.MwmActivity
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltTripResume

/**
 * The short tester presentation opens once, over the map, on every test build: neither Google Play nor an APK passed on
 * by hand gives a link to follow, so the app has to ask by itself. An update over an older version shows it too. Never
 * again once seen, whatever was answered, and never over a trip: it then waits for the next return to the map.
 */
object VoltTesterWelcome {
    const val EXTRA_FIRST_START = "first_start"
    private const val PREFS = "volt_tester_welcome"
    private const val KEY_SEEN = "seen"

    fun init(app: Application) {
        if (!due(app)) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity is MwmActivity && offer(activity)) app.unregisterActivityLifecycleCallbacks(this)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

            override fun onActivityStarted(activity: Activity) = Unit

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Opens the presentation over the map, true once done. */
    internal fun offer(map: Activity): Boolean {
        if (!due(map) || tripWaiting()) return false
        markSeen(map)
        map.startActivity(VoltTesterActivity.intent(map).putExtra(EXTRA_FIRST_START, true))
        return true
    }

    internal fun due(context: Context): Boolean =
        VoltTesters.allowed && !VoltTesters.enrolled(context) && !prefs(context).getBoolean(KEY_SEEN, false)

    private fun tripWaiting(): Boolean =
        VoltTripResume.hasTrip() || RoutingController.get().let { it.isPlanning || it.isNavigating }

    internal fun markSeen(context: Context) = prefs(context).edit { putBoolean(KEY_SEEN, true) }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
