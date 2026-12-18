package fr.hexoria.volt.app.ui

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.preference.PreferenceFragmentCompat
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.util.WindowInsetUtils.BaselinePaddingInsetsListener

/**
 * Window insets of the Volt screens. Edge to edge is enforced from Android 15: the toolbar of
 * [app.organicmaps.base.BaseToolbarActivity] clears the status bar and the side cutouts, but the fragment below it
 * did not, so in landscape its content ran under the cutout and the navigation bar, and the last rows under the
 * gesture bar. Reuses Organic Maps' [BaselinePaddingInsetsListener] (XML padding kept, insets added).
 */
object VoltInsets {
    private const val VOLT_PACKAGE = "fr.hexoria.volt."

    /** Content under a toolbar: bottom, left and right; the toolbar already took the top. */
    @JvmStatic
    fun belowToolbar(view: View) = apply(view, BaselinePaddingInsetsListener.excludeTop())

    /** A whole screen without a toolbar: every side. */
    @JvmStatic
    fun wholeScreen(view: View) = apply(view, BaselinePaddingInsetsListener(true, true, true, true))

    /**
     * Applies [belowToolbar] to every Volt fragment view the activity shows under its toolbar. Organic Maps fragments
     * (Copyright, stacked from About) apply their own insets and are left alone.
     */
    @JvmStatic
    fun belowToolbar(fragments: FragmentManager) {
        fragments.registerFragmentLifecycleCallbacks(
            object : FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentViewCreated(
                    fm: FragmentManager,
                    f: Fragment,
                    v: View,
                    savedInstanceState: Bundle?,
                ) {
                    // Dialogs have their own window and insets.
                    if (f is DialogFragment || !f.javaClass.name.startsWith(VOLT_PACKAGE)) return
                    belowToolbar(if (f is PreferenceFragmentCompat) f.listView else v)
                }
            },
            false,
        )
    }

    private fun apply(view: View, listener: BaselinePaddingInsetsListener) {
        // A scrolling view keeps drawing under the bars; only its last row stops above them.
        if (view is ScrollView || view is NestedScrollView ||
            view is RecyclerView
        ) {
            (view as ViewGroup).clipToPadding = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(view, listener)
        ViewCompat.requestApplyInsets(view)
    }
}
