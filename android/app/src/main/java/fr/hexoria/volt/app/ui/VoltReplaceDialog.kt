package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltStopReplace
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.charge.Networks
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.trip.StopReplacement
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * « Remplacer » on a charging stop: the chargers able to take its place, best first ([StopReplacement]), each with
 * its time against the current plan, its cost and its detour. Picking one replaces that stop only (or says that the
 * stops after it are planned again); « Laisser VoltNav choisir » keeps the former behaviour, a new plan without it.
 */
object VoltReplaceDialog {
    private const val SEP = " · "
    private const val MIN_SHOWN_S = 60.0

    fun show(ctx: Context, stationId: String, letVoltNavChoose: (String) -> Unit) {
        val name = VoltTripPrep.options.active?.stops
            ?.firstOrNull { it.charge.stationOnRoute.station.id == stationId }
            ?.let { ChargerNames.readable(it.charge.stationOnRoute.station) }
            ?: ctx.getString(R.string.volt_charger_generic_name)
        val waiting = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.volt_replace_title, name))
            .setMessage(R.string.volt_replace_searching)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        VoltStopReplace.choices(stationId) { choices ->
            if (!waiting.isShowing) return@choices
            waiting.dismiss()
            present(ctx, stationId, name, choices, letVoltNavChoose)
        }
    }

    internal fun present(
        ctx: Context,
        stationId: String,
        name: String,
        choices: List<StopReplacement.Choice>,
        letVoltNavChoose: (String) -> Unit,
    ) {
        val builder = MaterialAlertDialogBuilder(ctx)
            .setTitle(ctx.getString(R.string.volt_replace_title, name))
            .setNegativeButton(android.R.string.cancel, null)
        if (choices.isEmpty()) {
            // No other charger keeps the trip possible: « Laisser VoltNav choisir » would only take this one off
            // (campaign 6 C1).
            builder.setMessage(R.string.volt_replace_none)
        } else {
            builder.setNeutralButton(R.string.volt_replace_auto) { _, _ -> letVoltNavChoose(stationId) }
            val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            builder.setView(ScrollView(ctx).apply { addView(list) })
            val dialog = builder.create()
            choices.forEach { list.addView(row(ctx, list, it, dialog, stationId)) }
            dialog.show()
            return
        }
        builder.show()
    }

    private fun row(
        ctx: Context,
        list: LinearLayout,
        choice: StopReplacement.Choice,
        dialog: AlertDialog,
        stationId: String,
    ): View {
        val (name, detail) = line(ctx, choice).split('\n', limit = 2)
        val row = LayoutInflater.from(ctx).inflate(R.layout.volt_nearest_row, list, false)
        row.findViewById<TextView>(R.id.volt_nearest_row_title).text = name
        row.findViewById<TextView>(R.id.volt_nearest_row_detail).text = detail
        row.setOnClickListener {
            dialog.dismiss()
            if (!VoltTripPrep.replaceStop(stationId, choice)) {
                Toast.makeText(ctx, R.string.volt_replace_failed, Toast.LENGTH_LONG).show()
            }
        }
        return row
    }

    private fun drivesTesla(ctx: Context): Boolean =
        VoltGarage.selected(ctx)?.let { Networks.isTesla(it.make ?: it.name) } == true

    /** « Aire de X · Ionity · 350 kW\n+3 min · environ 12,40 € · détour 1 km » */
    internal fun line(ctx: Context, c: StopReplacement.Choice): String {
        val s = c.station.station
        val head = listOfNotNull(
            ChargerNames.readable(s) ?: ctx.getString(R.string.volt_charger_generic_name),
            ChargerNames.operator(s.network)?.takeIf { ChargerNames.readable(s)?.contains(it) != true },
            ctx.getString(R.string.volt_charger_power_kw, s.maxPowerKw.roundToInt().toString()),
        ).joinToString(SEP)
        val time = when {
            abs(c.extraS) < MIN_SHOWN_S -> ctx.getString(R.string.volt_replace_same_time)
            c.extraS > 0 -> ctx.getString(R.string.volt_replace_more_time, VoltTripSheetView.duration(ctx, c.extraS))
            else -> ctx.getString(R.string.volt_replace_less_time, VoltTripSheetView.duration(ctx, -c.extraS))
        }
        val detail = listOfNotNull(
            time,
            (c.price as? Money.Known)?.let {
                ctx.getString(R.string.volt_replace_cost, VoltRouteCost.euros(ctx, it.eur))
            },
            c.station.detourKm.roundToInt().takeIf { it > 0 }?.let { ctx.getString(R.string.volt_replace_detour, it) },
            ctx.getString(R.string.volt_replace_replans).takeIf { !c.keepsOthers },
            c.plan.stops.firstOrNull { it.stationOnRoute.station.id == s.id }
                ?.let { VoltChargerHoursText.atStop(ctx, it) },
            ctx.getString(R.string.volt_replace_tesla).takeIf { Networks.isTesla(s.network) && !drivesTesla(ctx) },
        ).joinToString(SEP)
        return head + "\n" + detail
    }
}
