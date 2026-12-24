package fr.hexoria.volt.app

import android.app.Activity
import androidx.appcompat.app.AlertDialog
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.lang.ref.WeakReference

/**
 * Back button or gesture during guidance (Alpha 4, P0): never stops the navigation silently. Panels are closed first
 * by MwmActivity; then the driver chooses to go on, to stop and keep the destination planned to start again, or to end.
 */
object VoltNavBack {
    enum class Choice { CONTINUE, STOP, STOP_KEEP_ROUTE }

    // Weak: an activity destroyed with the dialog open never calls its dismiss listener, and a strong reference here
    // would keep that whole MwmActivity (map views included) until the next back press during guidance.
    private var shown: WeakReference<AlertDialog>? = null

    /** @return true when the back press is consumed (always while navigating). */
    @JvmStatic
    fun onBack(activity: Activity): Boolean {
        if (!RoutingController.get().isNavigating) return false
        confirmStop(activity)
        return true
    }

    /** The Stop button of the guidance panel asks the same three choices as Back (Alpha 5). */
    @JvmStatic
    fun onStopClicked(activity: Activity) {
        val routing = RoutingController.get()
        if (routing.isNavigating) confirmStop(activity) else routing.cancel()
    }

    private fun confirmStop(activity: Activity) {
        val routing = RoutingController.get()
        ask(activity) { choice ->
            when (choice) {
                Choice.CONTINUE -> Unit

                Choice.STOP -> routing.cancel()

                // The upstream back behaviour: route kept, back to planning, and kept across a process death.
                Choice.STOP_KEEP_ROUTE -> VoltNavRoutes.reopen()
            }
        }
    }

    /** Shows the three choices; a back press or a tap outside means « continue ». */
    @JvmStatic
    fun ask(activity: Activity, onChoice: (Choice) -> Unit): AlertDialog {
        shown?.get()?.takeIf { it.isShowing }?.let { return it }
        val choices = arrayOf(
            activity.getString(R.string.volt_nav_back_continue),
            activity.getString(R.string.volt_nav_back_keep),
            activity.getString(R.string.volt_nav_back_stop),
        )
        val order = arrayOf(Choice.CONTINUE, Choice.STOP_KEEP_ROUTE, Choice.STOP)
        return MaterialAlertDialogBuilder(activity, R.style.MwmTheme_AlertDialog)
            .setTitle(R.string.volt_nav_back_title)
            .setItems(choices) { _, which -> onChoice(order[which]) }
            .setOnDismissListener { shown = null }
            .show()
            .also { shown = WeakReference(it) }
    }
}
