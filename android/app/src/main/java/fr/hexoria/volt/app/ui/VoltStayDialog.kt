package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.core.view.isVisible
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
    private val WITHOUT_CHARGER = setOf(OnSiteCharge.NO, OnSiteCharge.UNKNOWN)

    /**
     * « À destination : recharge possible · 80 % au départ » ; how the way back is planned, and without a charger the
     * public one to charge at before it.
     */
    fun line(ctx: Context, shown: VoltDestinationCharge.Shown): String {
        val site = site(shown)
        val leaving = shown.advice.leavingPercent?.let { ctx.getString(R.string.volt_stay_leaving, it.roundToInt()) }
        val back = back(shown, site == null)?.let(ctx::getString)
        val around = shown.stay.aroundKm?.takeIf { it > 0 }?.let { ctx.getString(R.string.volt_stay_around, it) }
        val drives = shown.stay.returnPlanned || around != null
        val nearest = if (drives) nearest(ctx, shown) else null
        return listOfNotNull(site?.let(ctx::getString), leaving, around, back, nearest).joinToString(" · ")
    }

    /** What is said of the site; of a town, only that the way back is still to tell. */
    private fun site(shown: VoltDestinationCharge.Shown): Int? = when (shown.stay.charge) {
        OnSiteCharge.YES -> R.string.volt_stay_yes
        OnSiteCharge.NO -> R.string.volt_stay_no
        OnSiteCharge.UNKNOWN -> R.string.volt_stay_unknown.takeUnless { shown.town }
        null -> if (shown.town) unsaidTown(shown) else R.string.volt_stay_unsaid
    }

    private fun unsaidTown(shown: VoltDestinationCharge.Shown): Int? =
        R.string.volt_stay_unsaid_town.takeIf { shown.advice.back != Return.COVERED }

    /** @param alone nothing is said of the site: something must remain to touch. */
    private fun back(shown: VoltDestinationCharge.Shown, alone: Boolean): Int? = when (shown.advice.back) {
        Return.COVERED -> R.string.volt_stay_back_covered
        Return.NEEDS_CHARGE -> R.string.volt_stay_back_charge
        Return.TO_CHECK -> R.string.volt_stay_back_check.takeUnless { shown.town && shown.stay.charge == null }
        Return.NONE -> R.string.volt_stay_back_none.takeIf { alone }
    }

    /** Where to charge before leaving, when the way back is not covered and nothing charges the car on site. */
    private fun nearest(ctx: Context, shown: VoltDestinationCharge.Shown): String? = shown.nearest
        ?.takeIf { shown.advice.back != Return.COVERED && shown.stay.charge in WITHOUT_CHARGER }
        ?.let {
            val name = it.name ?: ctx.getString(R.string.volt_charger_generic_name)
            ctx.getString(R.string.volt_stay_nearest, name, it.km.roundToInt().coerceAtLeast(1))
        }

    /** @param town only the way back is spoken of: a town is no place to charge at. */
    fun show(ctx: Context, stay: DestinationStay, town: Boolean = false) {
        val form = VoltForm.column(ctx)
        val site = VoltForm.part(form)
        site.isVisible = !town
        val charge = VoltForm.answers(
            site,
            ctx.getString(R.string.volt_a6_ask_charge_there_unnamed),
            listOf(
                OnSiteCharge.YES to ctx.getString(R.string.volt_a6_yes),
                OnSiteCharge.NO to ctx.getString(R.string.volt_a6_no),
                OnSiteCharge.UNKNOWN to ctx.getString(R.string.volt_a6_do_not_know),
            ),
            stay.charge,
        )
        val back = VoltForm.toggle(form, ctx.getString(R.string.volt_stay_return), stay.returnPlanned)
        val around = number(form, R.string.volt_stay_around_km, stay.aroundKm?.toDouble())
        // How long and how strong only matter with a charger there.
        val charger = VoltForm.part(form)
        val hours = number(charger, R.string.volt_stay_hours, stay.minutes?.div(MIN_PER_H))
        val kw = number(charger, R.string.volt_stay_kw, stay.kw)
        fun chosen() = charge.findViewById<View>(charge.checkedRadioButtonId)?.tag as? OnSiteCharge
        charger.isVisible = chosen() == OnSiteCharge.YES
        charge.setOnCheckedChangeListener { _, _ -> charger.isVisible = chosen() == OnSiteCharge.YES }
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_stay_title)
            .setPositiveButton(R.string.volt_form_save) { _, _ ->
                VoltDestinationCharge.set(
                    ctx,
                    DestinationStay(
                        charge = chosen() ?: OnSiteCharge.UNKNOWN.takeIf { town },
                        kw = kw.positive(),
                        minutes = hours.positive()?.let { (it * MIN_PER_H).roundToInt() },
                        returnPlanned = back.isChecked,
                        // Said here, the way back from a town is not asked about again.
                        aroundKm = VoltForm.value(around)?.takeIf { it >= 0 }?.roundToInt()
                            ?: 0.takeIf { town },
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
