package fr.hexoria.volt.app.ui

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import app.organicmaps.MwmActivity
import app.organicmaps.R

/**
 * The background of the system's three buttons. Our screens go down to the edge of the phone, and rows or street names
 * showed through behind these buttons. With gestures there is no button to tap, and no strip.
 */
object VoltButtonBar {
    @JvmStatic
    fun under(activity: Activity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        val strip = View(activity).apply {
            id = R.id.volt_button_bar
            val color = if (activity is MwmActivity) R.color.volt_surface_map else R.color.volt_bg
            setBackgroundColor(ContextCompat.getColor(activity, color))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        content.addView(strip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.BOTTOM))
        ViewCompat.setOnApplyWindowInsetsListener(strip) { view, insets ->
            val buttons = insets.getInsets(WindowInsetsCompat.Type.tappableElement()).bottom
            if (view.layoutParams.height != buttons) view.updateLayoutParams { height = buttons }
            insets
        }
        ViewCompat.requestApplyInsets(strip)
    }
}
