package fr.hexoria.volt.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * The few haptic cues of VoltNav. They go through View.performHapticFeedback, so they follow the
 * system "touch feedback" setting and cost nothing when it is off.
 */
object VoltHaptics {
    /** A switch or a choice changed state. */
    @JvmStatic
    fun toggle(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.TOGGLE_ON
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(constant)
    }

    /** An action was accepted (start guidance, start an update). */
    @JvmStatic
    fun confirm(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        view.performHapticFeedback(constant)
    }
}
