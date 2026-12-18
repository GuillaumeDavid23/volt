package fr.hexoria.volt.app.obd

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.energy.ArrivalCaveat
import fr.hexoria.volt.ev.energy.ArrivalCheck
import fr.hexoria.volt.ev.energy.ArrivalChecks
import fr.hexoria.volt.ev.energy.ArrivalMeasure
import fr.hexoria.volt.ev.energy.ArrivalSummary
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Energy lab block "departure forecast vs arrival": the summary on the counted trips, the last trips with their
 * labels, typing the arrival level, deletion. Display only: figures come from [ArrivalCheck] and [ArrivalSummary].
 */
class ArrivalCheckSection(private val ctx: Context, content: LinearLayout, header: (Int) -> View) {
    private val body = TextView(ctx).apply {
        setTextAppearance(android.R.style.TextAppearance)
        typeface = Typeface.MONOSPACE
        setTextIsSelectable(true)
    }
    private val type = Button(ctx).apply {
        setText(R.string.volt_arrival_check_type)
        setOnClickListener { askLevel() }
    }
    private val delete = Button(ctx).apply {
        setText(R.string.volt_arrival_check_delete)
        setOnClickListener { confirmDelete() }
    }
    private var shown: List<ArrivalCheck>? = null

    init {
        content.addView(header(R.string.volt_arrival_check_title))
        content.addView(
            TextView(ctx).apply {
                setText(R.string.volt_arrival_check_note)
                setTextAppearance(android.R.style.TextAppearance_Small)
            },
        )
        content.addView(body)
        content.addView(type)
        content.addView(delete)
    }

    fun render() {
        val checks = ArrivalCheckRecorder.checks()
        type.visibility = if (typable(checks) != null) View.VISIBLE else View.GONE
        delete.visibility = if (checks.isEmpty()) View.GONE else View.VISIBLE
        if (checks === shown) return
        shown = checks
        body.text = if (checks.isEmpty()) {
            ctx.getString(R.string.volt_arrival_check_empty)
        } else {
            (listOf(summary(ArrivalSummary.of(checks))) + checks.asReversed().take(MAX_ROWS).map(::row))
                .joinToString("\n\n")
        }
    }

    private fun summary(s: ArrivalSummary): String {
        if (s.counted == 0) return ctx.getString(R.string.volt_arrival_check_summary_none, s.trips)
        return ctx.getString(
            R.string.volt_arrival_check_summary,
            s.counted,
            s.trips,
            s.obd,
            s.typed,
            num(s.meanErrorPoints, "%+.1f"),
            num(s.meanAbsErrorPoints, "%.1f"),
            s.withinBandShare?.let { "${num(it * PERCENT, "%.0f")} % (${s.withBand})" } ?: "—",
        )
    }

    private fun row(c: ArrivalCheck): String {
        val f = c.forecast
        val lines = mutableListOf(
            ctx.getString(
                R.string.volt_arrival_check_row_head,
                time(f.startedAtMs),
                f.destination ?: "—",
                num(f.distanceKm, "%.0f"),
            ),
            ctx.getString(
                R.string.volt_arrival_check_row_departure,
                pct(f.departure.percent),
                origin(f.departure.origin),
                pct(f.centralPercent),
                f.band?.let { "${pct(it.start)}–${pct(it.endInclusive)}" } ?: "—",
            ),
        )
        if (f.plannedStops > 0) lines += ctx.getString(R.string.volt_arrival_check_with_stops, f.plannedStops)
        val error = c.errorPoints
        lines += if (error != null) {
            ctx.getString(
                R.string.volt_arrival_check_row_arrival,
                pct(c.arrival?.percent),
                measure(c.measure),
                num(error, "%+.1f"),
                ctx.getString(
                    when (c.withinBand) {
                        true -> R.string.volt_arrival_check_in_band
                        false -> R.string.volt_arrival_check_out_band
                        null -> R.string.volt_arrival_check_no_band
                    },
                ),
            )
        } else {
            ctx.getString(R.string.volt_arrival_check_row_arrival_none, pct(c.arrival?.percent), measure(c.measure))
        }
        c.caveats.forEach { lines += caveat(it) }
        return lines.joinToString("\n")
    }

    /** The latest trip, when its arrival level may still be typed. */
    private fun typable(checks: List<ArrivalCheck>): ArrivalCheck? {
        val last = checks.lastOrNull() ?: return null
        val now = System.currentTimeMillis()
        return last.takeIf { !it.measure.counted && now - it.arrivedAtMs in 0..ArrivalChecks.MANUAL_AFTER_MS }
    }

    private fun askLevel() {
        val check = typable(ArrivalCheckRecorder.checks()) ?: return
        val input = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_arrival_check_type)
            .setMessage(
                ctx.getString(
                    R.string.volt_arrival_check_type_message,
                    time(System.currentTimeMillis()),
                    time(check.arrivedAtMs),
                ),
            )
            .setView(input)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = input.text.toString().replace(',', '.').toDoubleOrNull()
                if (value == null || !ArrivalCheckRecorder.typeArrivalLevel(check, value)) {
                    Toast.makeText(ctx, R.string.volt_arrival_check_type_refused, Toast.LENGTH_LONG).show()
                }
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete() {
        MaterialAlertDialogBuilder(ctx)
            .setMessage(R.string.volt_arrival_check_delete_confirm)
            .setPositiveButton(R.string.volt_arrival_check_delete) { _, _ ->
                ArrivalCheckRecorder.clear()
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun origin(o: DataOrigin) = ctx.getString(
        when (o) {
            DataOrigin.MEASURED -> R.string.volt_arrival_check_origin_measured
            DataOrigin.MANUAL -> R.string.volt_arrival_check_origin_manual
            DataOrigin.ESTIMATED -> R.string.volt_arrival_check_origin_estimated
            DataOrigin.SIMULATED -> R.string.volt_arrival_check_origin_simulated
        },
    )

    private fun measure(m: ArrivalMeasure) = ctx.getString(
        when (m) {
            ArrivalMeasure.OBD_MEASURED -> R.string.volt_arrival_check_measure_obd
            ArrivalMeasure.MANUAL_AT_ARRIVAL -> R.string.volt_arrival_check_measure_typed
            ArrivalMeasure.MANUAL_EARLIER -> R.string.volt_arrival_check_measure_typed_earlier
            ArrivalMeasure.ESTIMATED -> R.string.volt_arrival_check_measure_estimated
            ArrivalMeasure.STALE -> R.string.volt_arrival_check_measure_stale
            ArrivalMeasure.UNVERIFIED -> R.string.volt_arrival_check_measure_unverified
            ArrivalMeasure.SIMULATED -> R.string.volt_arrival_check_measure_simulated
            ArrivalMeasure.NONE -> R.string.volt_arrival_check_measure_none
        },
    )

    private fun caveat(c: ArrivalCaveat) = ctx.getString(
        when (c) {
            ArrivalCaveat.CHARGE_STOPS_UNVERIFIED -> R.string.volt_arrival_check_caveat_stops
            ArrivalCaveat.PLAN_CHANGED -> R.string.volt_arrival_check_caveat_plan
            ArrivalCaveat.DEPARTURE_SIMULATED -> R.string.volt_arrival_check_caveat_simulated
        },
    )

    private fun time(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))

    private fun num(v: Double?, format: String) =
        v?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, format, it) } ?: "—"

    private fun pct(v: Double?) = v?.let { num(it, "%.1f") + " %" } ?: "—"

    private companion object {
        const val MAX_ROWS = 30
        const val PERCENT = 100.0
    }
}
