package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import app.organicmaps.R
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

    /** « À destination : recharge possible · 80 % en repartant » ; how the way back is planned. */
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
        val form = VoltForm.column(ctx)
        val charge = VoltForm.answers(
            form,
            ctx.getString(R.string.volt_a6_ask_charge_there_unnamed),
            listOf(
                OnSiteCharge.YES to ctx.getString(R.string.volt_a6_yes),
                OnSiteCharge.NO to ctx.getString(R.string.volt_a6_no),
                OnSiteCharge.UNKNOWN to ctx.getString(R.string.volt_a6_do_not_know),
            ),
            stay.charge,
        )
        val back = VoltForm.toggle(form, ctx.getString(R.string.volt_stay_return), stay.returnPlanned)
        val hours = number(form, R.string.volt_stay_hours, stay.minutes?.div(MIN_PER_H))
        val kw = number(form, R.string.volt_stay_kw, stay.kw)
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_stay_title)
            .setPositiveButton(R.string.volt_form_save) { _, _ ->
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
        VoltForm.show(builder, form)
    }

    /** « 7,4 » in the app's language. */
    fun kw(ctx: Context, value: Float): String =
        NumberFormat.getNumberInstance(uiLocale(ctx)).format(value.toString().toDouble())

    private fun number(form: LinearLayout, title: Int, value: Double?): EditText =
        VoltForm.number(form, form.context.getString(title), value)

    private fun EditText.positive(): Double? = VoltForm.value(this)?.takeIf { it > 0 }
}
