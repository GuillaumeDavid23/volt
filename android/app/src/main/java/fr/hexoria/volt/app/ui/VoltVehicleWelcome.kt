package fr.hexoria.volt.app.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.widget.Toast
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmActivity
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.bottomsheet.BottomSheetDialog
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity

/**
 * First configuration (ALPHA3_PLAN.md A3-2): once, on the map, when the garage is empty, a short sheet offers to pick
 * the driver's vehicle. « Later » is final: the offer never comes back, the garage stays in Settings. Never shown
 * while a route is planned or followed.
 */
object VoltVehicleWelcome {
    private const val KEY_DONE = "volt_vehicle_welcome_done"
    private const val DELAY_MS = 1500L

    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    @JvmStatic
    fun init(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity !is MwmActivity || !shouldOffer(activity) || routeOnScreen()) return
                val task = Runnable {
                    if (!activity.isFinishing && shouldOffer(activity) && !routeOnScreen()) show(activity)
                }
                pending = task
                // After the map settles, so the sheet does not fight with the start-up screens.
                main.postDelayed(task, DELAY_MS)
            }

            override fun onActivityPaused(activity: Activity) {
                pending?.let(main::removeCallbacks)
                pending = null
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

            override fun onActivityStarted(activity: Activity) = Unit

            override fun onActivityStopped(activity: Activity) = Unit

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Whether the offer is due: never made and the garage is still empty. */
    @JvmStatic
    fun shouldOffer(context: Context): Boolean =
        !PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_DONE, false) &&
            VoltGarage.get(context).vehicles.isEmpty()

    private fun routeOnScreen(): Boolean = RoutingController.get().let { it.isPlanning || it.isNavigating }

    @JvmStatic
    fun markDone(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_DONE, true) }

    private fun show(activity: Activity) {
        markDone(activity)
        val dialog = BottomSheetDialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.volt_vehicle_welcome, null)
        dialog.setContentView(view)
        view.findViewById<android.view.View>(R.id.volt_welcome_later).setOnClickListener { dialog.dismiss() }
        view.findViewById<android.view.View>(R.id.volt_welcome_choose).setOnClickListener {
            dialog.dismiss()
            VoltVehiclePicker.show(
                activity,
                onPicked = { build ->
                    VoltGarage.update(activity) { it.put(build(it)) }
                    VoltGarage.selected(activity)?.let { v ->
                        Toast.makeText(
                            activity,
                            activity.getString(R.string.volt_welcome_vehicle_done, v.name),
                            Toast.LENGTH_LONG,
                        )
                            .show()
                    }
                },
                onManual = { activity.startActivity(VoltGarageActivity.intent(activity)) },
            )
        }
        dialog.show()
    }
}
