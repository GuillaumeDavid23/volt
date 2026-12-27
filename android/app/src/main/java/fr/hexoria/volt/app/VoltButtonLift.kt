package fr.hexoria.volt.app

import android.view.View

/**
 * During guidance the search sheet opens up to the turn banner and pushes the map buttons above it. They never go
 * over the banner or the status bar: those without room hide (MapButtonsController).
 */
object VoltButtonLift {
    /** Moves [frame] so that it ends at [sheetTop], or back in place when the sheet is lower. */
    @JvmStatic
    fun above(frame: View, sheetTop: Float): Float {
        val shift = (sheetTop - frame.bottom).coerceAtMost(0f)
        if (frame.translationY != shift) frame.translationY = shift
        return shift
    }

    /** [button], in the column [frame] or in a group of it, would start above [ceiling], the bottom of the banner. */
    @JvmStatic
    fun leaves(frame: View, button: View, ceiling: Int): Boolean {
        val top = topIn(frame, button) ?: return false
        return frame.translationY < 0 && frame.top + frame.translationY + top < ceiling
    }

    private fun topIn(frame: View, button: View): Int? {
        var top = 0
        var view: View = button
        while (view !== frame) {
            top += view.top
            view = view.parent as? View ?: return null
        }
        return top
    }
}
