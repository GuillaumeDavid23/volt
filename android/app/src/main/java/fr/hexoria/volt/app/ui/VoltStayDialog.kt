package fr.hexoria.volt.app.ui

import android.content.Context
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import app.organicmaps.R
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltDestinationCharge
import fr.hexoria.volt.ev.trip.DestinationCharge.Return
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.OnSiteCharge
import java.text.NumberFormat
import kotlin.math.roundToInt

/** The charge at the destination and the way back: the line of the trip sheet, and what the driver can say of them. */
object VoltStayDialog {
    private const val MIN_PER_H = 60.0

    /** « À destination : recharge possible · ≈ 80 % au départ » ; how the way back is planned. */
    fun line(ctx: Context, shown: VoltDestinationCharge.Shown): String {
        val site = when (shown.stay.charge) {
            OnSiteCharge.YES -> R.string.volt_stay_yes
            OnSiteCharge.NO -> R.string.volt_stay_no
            OnSiteCharge.UNKNOWN -> R.string.volt_stay_unknown
            null -> R.string.volt_stay_unsaid
        }
        val leaving = shown.advice.leavingPercent?.let { ctx.getString(R.string.volt_stay_leaving, it.roundToInt()) }
        val back = when (shown.advice.back) {
            Return.COVERED -> R.string.volt_stay_back_covered
            Return.NEEDS_CHARGE -> R.string.volt_stay_back_charge
            Return.TO_CHECK -> R.string.volt_stay_back_check
            Return.NONE -> null
        }?.let(ctx::getString)
        return listOfNotNull(ctx.getString(site), leaving, back).joinToString(" · ")
    }

    fun show(ctx: Context, stay: DestinationStay) {
        val form = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = resources.getDimensionPixelSize(R.dimen.volt_space_l)
            setPadding(pad, pad, pad, 0)
            // No keyboard until the driver taps a field.
            isFocusableInTouchMode = true
            descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        }
        form.addView(label(ctx, R.string.volt_a6_ask_charge_there_unnamed))
        val charge = RadioGroup(ctx)
        val answers = listOf(
            OnSiteCharge.YES to R.string.volt_a6_yes,
            OnSiteCharge.NO to R.string.volt_a6_no,
            OnSiteCharge.UNKNOWN to R.string.volt_a6_do_not_know,
        )
        for ((value, text) in answers) {
            charge.addView(
                RadioButton(ctx).apply {
                    id = View.generateViewId()
                    setText(text)
                    tag = value
                    isChecked = stay.charge == value
                    minHeight = resources.getDimensionPixelSize(R.dimen.volt_finhome_row_min)
                },
            )
        }
        form.addView(charge)
        val back = MaterialCheckBox(ctx).apply {
            setText(R.string.volt_stay_return)
            isChecked = stay.returnPlanned
            buttonTintList = ContextCompat.getColorStateList(ctx, R.color.volt_brand)
        }
        form.addView(back)
        val hours = number(form, R.string.volt_stay_hours, stay.minutes?.div(MIN_PER_H))
        val kw = number(form, R.string.volt_stay_kw, stay.kw)
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_stay_title)
            .setView(ScrollView(ctx).apply { addView(form) })
            .setPositiveButton(R.string.ok) { _, _ ->
                VoltDestinationCharge.set(
                    ctx,
                    DestinationStay(
                        charge = charge.findViewById<View>(charge.checkedRadioButtonId)?.tag as? OnSiteCharge,
                        kw = kw.positive(),
                        minutes = hours.positive()?.let { (it * MIN_PER_H).roundToInt() },
                        returnPlanned = back.isChecked,
                    ),
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** « 7,4 » in the app's language. */
    fun kw(ctx: Context, value: Float): String =
        NumberFormat.getNumberInstance(uiLocale(ctx)).format(value.toString().toDouble())

    private fun number(form: LinearLayout, title: Int, value: Double?): EditText {
        form.addView(label(form.context, title))
        return EditText(form.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(value?.toString()?.removeSuffix(".0").orEmpty())
            form.addView(this)
        }
    }

    private fun EditText.positive(): Double? =
        text.toString().trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

    private fun label(ctx: Context, res: Int) = TextView(ctx).apply {
        setText(res)
        setTextAppearance(R.style.Volt_TextAppearance_Label)
        setPadding(0, resources.getDimensionPixelSize(R.dimen.volt_space_m), 0, 0)
    }
}
