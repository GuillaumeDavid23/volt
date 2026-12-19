package fr.hexoria.volt.app.obd

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import app.organicmaps.R
import com.google.android.material.button.MaterialButton

/**
 * Alpha 4.5.1: the views of the OBD2 and energy labs in the app's own styles (text sizes and colours for day and
 * night, the tonal secondary button with its disabled state) instead of the platform defaults.
 */
internal object LabViews {
    fun header(ctx: Context, res: Int): TextView = TextView(ctx).apply {
        setText(res)
        setTextAppearance(R.style.Volt_TextAppearance_Title)
        setTextColor(ctx.getColor(R.color.volt_on_surface))
        val top = ctx.resources.getDimensionPixelSize(R.dimen.volt_space_xl)
        val bottom = ctx.resources.getDimensionPixelSize(R.dimen.volt_space_xs)
        setPadding(0, top, 0, bottom)
    }

    /** Body text; [mono] keeps aligned columns for raw values and exchanges, [small] is a secondary note. */
    fun text(ctx: Context, res: Int?, mono: Boolean = false, small: Boolean = false, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            res?.let { setText(it) }
            setTextAppearance(if (small) R.style.Volt_TextAppearance_Label else R.style.Volt_TextAppearance_Body)
            if (!small) setTextColor(ctx.getColor(R.color.volt_on_surface))
            if (mono) typeface = Typeface.MONOSPACE
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setTextIsSelectable(mono)
        }

    fun button(ctx: Context, res: Int, onClick: () -> Unit): MaterialButton =
        (LayoutInflater.from(themed(ctx)).inflate(R.layout.volt_a451_lab_button, null, false) as MaterialButton).apply {
            setText(res)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = ctx.resources.getDimensionPixelSize(R.dimen.volt_space_s) }
        }

    /** The app theme when [ctx] has none (application context): a Material button needs one. */
    private fun themed(ctx: Context): Context {
        val probe = TypedValue()
        val material = ctx.theme.resolveAttribute(com.google.android.material.R.attr.colorPrimaryVariant, probe, true)
        return if (material) ctx else ContextThemeWrapper(ctx, R.style.MwmTheme)
    }
}
