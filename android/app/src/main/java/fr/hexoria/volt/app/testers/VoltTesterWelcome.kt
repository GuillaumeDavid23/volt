package fr.hexoria.volt.app.testers

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.core.content.edit
import app.organicmaps.MwmActivity
import fr.hexoria.volt.app.update.VoltUpdates

/**
 * First start of the Google Play test build: the short tester presentation opens once, over the map. A tester coming
 * from Play has no link to follow (Play passes nothing on), so the app has to ask by itself. Never on the private
 * debug builds, never again once seen, whatever was answered.
 */
object VoltTesterWelcome {
    const val EXTRA_FIRST_START = "first_start"
    private const val PREFS = "volt_tester_welcome"
    private const val KEY_SEEN = "seen"

    fun init(app: Application) {
        if (!due(app)) return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity !is MwmActivity || !due(activity)) return
                markSeen(activity)
                app.unregisterActivityLifecycleCallbacks(this)
                activity.startActivity(VoltTesterActivity.intent(activity).putExtra(EXTRA_FIRST_START, true))
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

            override fun onActivityStarted(activity: Activity) = Unit

            override fun onActivityPaused(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    internal fun due(context: Context): Boolean =
        VoltTesters.allowed && !VoltUpdates.allowed && !VoltTesters.enrolled(context) &&
            !prefs(context).getBoolean(KEY_SEEN, false)

    internal fun markSeen(context: Context) = prefs(context).edit { putBoolean(KEY_SEEN, true) }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
