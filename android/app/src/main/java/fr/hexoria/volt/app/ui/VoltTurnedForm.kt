package fr.hexoria.volt.app.ui

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.Spinner

/**
 * A form in a dialog, for the screens that are made again when the phone is turned: it comes back on the next one with
 * what the driver had typed. Main thread only.
 */
internal object VoltTurnedForm {
    /** What a view that is no field holds, set as its tag. */
    interface Held {
        var value: String
    }

    /** @param reopen shows the same form again on the new screen and returns its root; null when it no longer can. */
    fun keep(dialog: Dialog, form: View, reopen: (Activity) -> View?) {
        val activity = activityOf(dialog.context) ?: return
        val screens = Screens(activity, dialog, form, reopen)
        activity.application.registerActivityLifecycleCallbacks(screens)
    }

    /** The same for a dialog without fields: a question or a list. */
    fun again(dialog: Dialog, reopen: (Activity) -> Unit) = keep(dialog, View(dialog.context)) {
        reopen(it)
        null
    }

    private class Screens(
        private val activity: Activity,
        private val dialog: Dialog,
        private val form: View,
        private val reopen: (Activity) -> View?,
    ) : Application.ActivityLifecycleCallbacks {
        private var typed: List<String>? = null

        override fun onActivityDestroyed(activity: Activity) {
            if (activity !== this.activity) return
            if (dialog.isShowing && activity.isChangingConfigurations) {
                typed = fields(form).map(::read)
            } else {
                activity.application.unregisterActivityLifecycleCallbacks(this)
            }
            dialog.dismiss()
        }

        override fun onActivityResumed(activity: Activity) {
            val values = typed ?: return
            if (activity.javaClass != this.activity.javaClass) return
            activity.application.unregisterActivityLifecycleCallbacks(this)
            val fields = reopen(activity)?.let(::fields) ?: return
            if (fields.size == values.size) fields.zip(values).forEach { (view, value) -> write(view, value) }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityStarted(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    }

    private fun fields(view: View): List<View> = when {
        view is EditText || view is Spinner || view is CompoundButton || view.tag is Held -> listOf(view)
        view is ViewGroup -> (0 until view.childCount).flatMap { fields(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun read(view: View): String = when (view) {
        is EditText -> view.text.toString()
        is Spinner -> view.selectedItemPosition.toString()
        is CompoundButton -> view.isChecked.toString()
        else -> (view.tag as Held).value
    }

    private fun write(view: View, value: String) = when (view) {
        is EditText -> view.setText(value)
        is Spinner -> view.setSelection(value.toInt())
        is CompoundButton -> view.isChecked = value.toBoolean()
        else -> (view.tag as Held).value = value
    }

    private tailrec fun activityOf(context: Context?): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> activityOf(context.baseContext)
        else -> null
    }
}
