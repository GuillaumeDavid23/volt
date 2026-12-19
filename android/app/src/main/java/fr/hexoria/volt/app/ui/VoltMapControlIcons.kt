package fr.hexoria.volt.app.ui

import android.content.Context
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import app.organicmaps.R
import app.organicmaps.sdk.location.LocationState
import app.organicmaps.util.ThemeUtils

/**
 * Alpha 4.5: the my-position button wears the same 24dp outline icons and tint as the other map controls
 * (MyPositionButton used 32 to 48dp filled icons). Following modes keep the accent colour.
 */
object VoltMapControlIcons {
    @JvmField
    val SIZE = R.dimen.volt_p2ui_map_control_icon

    @JvmStatic
    @DrawableRes
    fun myPosition(mode: Int): Int = when (mode) {
        LocationState.PENDING_POSITION -> R.drawable.ic_volt_p2ui_position_pending
        LocationState.NOT_FOLLOW_NO_POSITION -> R.drawable.ic_volt_p2ui_position_off
        LocationState.NOT_FOLLOW -> R.drawable.ic_volt_p2ui_position
        LocationState.FOLLOW -> R.drawable.ic_volt_p2ui_follow
        LocationState.FOLLOW_AND_ROTATE -> R.drawable.ic_volt_p2ui_follow_rotate
        else -> throw IllegalArgumentException("Invalid button mode: $mode")
    }

    @JvmStatic
    @ColorInt
    fun myPositionTint(context: Context, mode: Int): Int = when (mode) {
        LocationState.FOLLOW, LocationState.FOLLOW_AND_ROTATE, LocationState.PENDING_POSITION ->
            ThemeUtils.getColor(context, androidx.appcompat.R.attr.colorAccent)

        else -> ContextCompat.getColor(context, R.color.volt_icon)
    }
}
