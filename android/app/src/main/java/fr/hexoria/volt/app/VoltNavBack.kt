package fr.hexoria.volt.app

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AlertDialog
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import com.google.android.material.bottomsheet.BottomSheetBehavior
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

    /** Back on the opened planning panel folds it (the comparison was opened from there) before leaving the trip. */
    @JvmStatic
    fun foldPlanning(activity: Activity): Boolean {
        if (!RoutingController.get().isPlanning) return false
        val sheet = activity.findViewById<View>(R.id.routing_sheet_frame)?.takeIf { it.isShown } ?: return false
        val behavior = BottomSheetBehavior.from(sheet)
        // A panel no higher than when it is folded has nothing to fold.
        if (behavior.state != BottomSheetBehavior.STATE_EXPANDED || sheet.height <= behavior.peekHeight) return false
        behavior.state = BottomSheetBehavior.STATE_COLLAPSED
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
                Choice.STOP_KEEP_ROUTE -> VoltNavRoutes.reopen(paused = false)
            }
        }
    }

    /** Shows the three choices; a back press or a tap outside means « continue ». */
    @JvmStatic
    fun ask(activity: Activity, onChoice: (Choice) -> Unit): AlertDialog {
        shown?.get()?.takeIf { it.isShowing }?.let { return it }
        val view = LayoutInflater.from(activity).inflate(R.layout.volt_nav_stop_dialog, null)
        val dialog = MaterialAlertDialogBuilder(activity, R.style.MwmTheme_AlertDialog)
            .setView(view)
            .setOnDismissListener { shown = null }
            .show()
        for ((id, choice) in buttons) {
            view.findViewById<View>(id).setOnClickListener {
                dialog.dismiss()
                onChoice(choice)
            }
        }
        shown = WeakReference(dialog)
        return dialog
    }

    private val buttons = listOf(
        R.id.volt_nav_stop_continue to Choice.CONTINUE,
        R.id.volt_nav_stop_keep to Choice.STOP_KEEP_ROUTE,
        R.id.volt_nav_stop_end to Choice.STOP,
    )
}
