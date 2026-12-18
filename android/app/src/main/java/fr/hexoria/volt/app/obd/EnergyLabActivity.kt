package fr.hexoria.volt.app.obd

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import app.organicmaps.BuildConfig
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltDevTools
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.energy.ArrivalJournal
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.EnergyCheck
import fr.hexoria.volt.ev.obd.EnergyLabExport
import fr.hexoria.volt.ev.obd.EnergyLabTrip
import fr.hexoria.volt.ev.obd.EnergyReportView
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider
import fr.hexoria.volt.ev.obd.Signal
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Energy lab (secondary screen, next to the OBD2 lab): prediction against the measured battery level over the current
 * or last trip, energy derived from voltage × current, contributions of the energy model, OBD2 values with their
 * validation status, calibration, sources and fallbacks, engine version; anonymisable export. Display only: nothing
 * here changes a setting or a parameter of the energy model.
 */
class EnergyLabActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = EnergyLabFragment::class.java

    override fun onSafeCreate(savedInstanceState: Bundle?) {
        // Development tool: never opened in a build that may reach testers (VoltDevTools).
        if (!VoltDevTools.enabled) {
            finish()
            return
        }
        super.onSafeCreate(savedInstanceState)
    }

    override fun getToolbarTitle(): Int = R.string.volt_energy_lab_title
}

class EnergyLabFragment : Fragment() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var trip: TextView
    private lateinit var derived: TextView
    private lateinit var model: TextView
    private lateinit var obd: TextView
    private lateinit var calibration: TextView
    private lateinit var sources: TextView
    private lateinit var link: TextView
    private lateinit var positions: CheckBox
    private lateinit var arrivals: ArrivalCheckSection

    private val refresh = object : Runnable {
        override fun run() {
            if (!isAdded) return
            render()
            main.postDelayed(this, REFRESH_MS)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val pad = dp(16)
        val content = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        content.addView(text(R.string.volt_energy_lab_warning, small = true))
        trip = section(content, R.string.volt_energy_lab_trip)
        derived = section(content, R.string.volt_energy_lab_derived)
        model = section(content, R.string.volt_energy_lab_model)
        obd = section(content, R.string.volt_energy_lab_obd)
        calibration = section(content, R.string.volt_energy_lab_calibration)
        sources = section(content, R.string.volt_energy_lab_sources)
        link = section(content, R.string.volt_energy_lab_link)
        arrivals = ArrivalCheckSection(requireContext(), content, ::header)
        content.addView(header(R.string.volt_energy_lab_export))
        positions = CheckBox(requireContext()).apply { setText(R.string.volt_energy_lab_export_positions) }
        content.addView(positions)
        content.addView(text(R.string.volt_energy_lab_export_note, small = true))
        content.addView(
            Button(requireContext()).apply {
                setText(R.string.volt_energy_lab_export)
                setOnClickListener { export() }
            },
        )
        return ScrollView(requireContext()).apply { addView(content) }
    }

    override fun onStart() {
        super.onStart()
        main.post(refresh)
    }

    override fun onStop() {
        main.removeCallbacks(refresh)
        super.onStop()
    }

    private fun render() {
        val provider = VoltSetup.obdProvider
        val report = runCatching { EnergyLabRecorder.reportSource?.report() }.getOrNull()
        trip.text = tripLines(EnergyLabRecorder.trip).joinToString("\n")
        derived.text = derivedLines().joinToString("\n")
        model.text = modelLines(report).joinToString("\n")
        obd.text = obdLines(provider).joinToString("\n")
        calibration.text = calibrationLines(provider).joinToString("\n")
        sources.text = sourceLines(report).joinToString("\n")
        link.text = provider?.linkQuality?.summary()?.lines()?.joinToString("\n") ?: na()
        arrivals.render()
    }

    private fun tripLines(t: EnergyLabTrip?): List<String> {
        if (t == null) return listOf(getString(R.string.volt_energy_lab_no_trip))
        val state = getString(
            if (t.finishedAtMs == null) R.string.volt_energy_lab_trip_running else R.string.volt_energy_lab_trip_last,
        )
        val last = t.samples().lastOrNull()
        return listOf(
            state,
            getString(R.string.volt_energy_lab_start_soc, pct(t.startSoc?.socPercent)),
            getString(R.string.volt_energy_lab_now_soc, pct(last?.socPercent), originLabel(last?.socOrigin)),
            getString(R.string.volt_energy_lab_prediction, pct(t.initialPrediction), pct(t.latestPrediction)),
            getString(R.string.volt_energy_lab_drop, pts(t.realDropPoints), pts(t.predictedDropSoFarPoints)),
            getString(R.string.volt_energy_lab_error, pts(t.errorSoFarPoints)),
            getString(R.string.volt_energy_lab_arrival_error, pts(t.arrivalErrorPoints), num(t.dropRatio, "%.2f")),
            getString(R.string.volt_energy_lab_distance, num(last?.kmDriven, "%.1f"), num(t.routeKm, "%.1f")),
        )
    }

    private fun derivedLines(): List<String> {
        val i = EnergyLabRecorder.integrator
        val sign = i.sign
        val lines = mutableListOf(getString(R.string.volt_energy_lab_derived_note))
        lines += getString(
            when (sign) {
                CurrentSign.UNKNOWN -> R.string.volt_energy_lab_sign_unknown
                else -> R.string.volt_energy_lab_sign_found
            },
            i.detector.evidence,
        )
        val meter = i.meter()
        val raw = i.snapshot()
        lines += if (meter != null) {
            getString(R.string.volt_energy_lab_meter, kwh(meter.usedKwh), kwh(meter.regenKwh))
        } else {
            getString(R.string.volt_energy_lab_polarity, kwh(raw.positiveKwh), kwh(raw.negativeKwh))
        }
        lines += getString(
            R.string.volt_energy_lab_coverage,
            (raw.coveredS / SECONDS_PER_MIN).roundToInt(),
            (raw.gapS / SECONDS_PER_MIN).roundToInt(),
            i.samples,
        )
        i.lastSample()?.let {
            lines += getString(R.string.volt_energy_lab_power, num(it.powerW / W_PER_KW, "%.2f"), it.skewMs.toInt())
        }
        return lines
    }

    private fun modelLines(report: EnergyReportView?): List<String> {
        if (report == null) return listOf(na())
        val lines = mutableListOf(getString(R.string.volt_energy_lab_predicted_kwh, kwh(report.predictedKwh)))
        report.contributionsWh.forEach { (cause, wh) -> lines += "$cause : ${num(wh, "%.0f")} Wh" }
        if (report.contributionsWh.isEmpty()) lines += na()
        return lines
    }

    private fun obdLines(p: ObdVehicleDataProvider?): List<String> {
        if (p == null) return listOf(getString(R.string.volt_obd_lab_no_values))
        val now = System.currentTimeMillis()
        return Signal.entries.mapNotNull { s ->
            val r = p.readings[s] ?: return@mapNotNull null
            val status = getString(
                when {
                    r.origin == DataOrigin.SIMULATED -> R.string.volt_energy_lab_status_simulated
                    p.feedsNavigation(r) -> R.string.volt_energy_lab_status_navigation
                    s == Signal.AVAILABLE_ENERGY && p.energyValidated -> R.string.volt_energy_lab_status_checked
                    else -> R.string.volt_energy_lab_status_lab_only
                },
            )
            String.format(
                Locale.ROOT,
                "%s %.2f %s · %s · %s · %d s",
                s.name,
                r.value,
                s.unit,
                r.confidence.name,
                status,
                (now - r.timestampMs) / MS_PER_S,
            )
        }.ifEmpty { listOf(getString(R.string.volt_obd_lab_no_values)) }
    }

    private fun calibrationLines(p: ObdVehicleDataProvider?): List<String> {
        val ctx = requireContext()
        val lines = mutableListOf<String>()
        val profile = p?.profile ?: VoltSetup.selectedProfile(ctx)
        lines += getString(
            if (profile != null && VoltSetup.isApproved(ctx, profile)) {
                R.string.volt_energy_lab_approved
            } else {
                R.string.volt_energy_lab_not_approved
            },
        )
        val check = p?.energyCheck
        val capacity = p?.usableCapacityKwh
        if (check == null || capacity == null) return lines + getString(R.string.volt_energy_lab_check_none)
        lines += getString(
            R.string.volt_energy_lab_check,
            (check.evaluate(capacity)).name,
            check.levels.joinToString(" · ") { "$it %" }.ifEmpty { "—" },
        )
        val fit = check.fit() ?: return lines
        lines += getString(
            R.string.volt_energy_lab_fit,
            kwh(fit.ratioFullKwh),
            kwh(fit.pointsToFullKwh),
            num(fit.zeroEnergySocPercent, "%.1f"),
            kwh(fit.maxResidualKwh),
        )
        val soh = p.readings[Signal.SOH]?.value
        if (soh !=
            null
        ) {
            lines += getString(R.string.volt_energy_lab_soh_basis, kwh(capacity * soh / PERCENT), kwh(capacity))
        }
        lines += getString(R.string.volt_energy_lab_interpretation, interpretation(fit.interpretation(capacity)))
        return lines
    }

    private fun interpretation(i: EnergyCheck.Interpretation): String = getString(
        when (i) {
            EnergyCheck.Interpretation.SINGLE_LEVEL -> R.string.volt_energy_lab_fit_single
            EnergyCheck.Interpretation.TOO_CLOSE -> R.string.volt_energy_lab_fit_close
            EnergyCheck.Interpretation.PROPORTIONAL -> R.string.volt_energy_lab_fit_proportional
            EnergyCheck.Interpretation.BOTTOM_RESERVE_EXCLUDED -> R.string.volt_energy_lab_fit_reserve
            EnergyCheck.Interpretation.ENERGY_BELOW_ZERO_DISPLAYED -> R.string.volt_energy_lab_fit_below_zero
        },
    )

    private fun sourceLines(report: EnergyReportView?): List<String> {
        val snap = VoltVehicle.snapshot(nowMs = System.currentTimeMillis())
        val lines = mutableListOf(
            getString(
                R.string.volt_energy_lab_battery_source,
                snap.source?.name ?: "—",
                snap.origin?.name ?: "—",
                snap.trust?.name ?: "—",
            ),
        )
        snap.range?.let {
            lines += getString(R.string.volt_energy_lab_range_basis, it.energyBasis.name, it.consumptionBasis.name)
        }
        report?.sources?.forEach { lines += "· $it" }
        report?.fallbacks?.forEach { lines += getString(R.string.volt_energy_lab_fallback, it) }
        report?.calibration?.let { lines += it }
        lines += getString(R.string.volt_energy_lab_engine, report?.engineVersion ?: na())
        return lines
    }

    private fun export() {
        val ctx = requireContext()
        val t = EnergyLabRecorder.trip
        val checks = ArrivalCheckRecorder.checks()
        if (t == null && checks.isEmpty()) {
            MaterialAlertDialogBuilder(ctx).setMessage(R.string.volt_energy_lab_no_trip)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val provider = VoltSetup.obdProvider
        val meta = listOfNotNull(
            "obd_profile ${provider?.profile?.id ?: "none"}",
            "current_sign ${EnergyLabRecorder.integrator.sign} (${EnergyLabRecorder.integrator.detector.evidence})",
            provider?.energyCheck?.fit()?.let { "energy_fit $it" },
        ) + calibrationLines(provider) + provider?.linkQuality?.summary()?.lines().orEmpty()
        val tripCsv = t?.let {
            EnergyLabExport.csv(
                it,
                EnergyLabRecorder.vehiclePseudonym(ctx),
                "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                meta,
                runCatching { EnergyLabRecorder.reportSource?.report() }.getOrNull(),
                positions.isChecked,
            )
        }
        // Departure/arrival comparisons appended as a second table, anonymised (no destination, no position).
        val text = listOfNotNull(tripCsv, checks.takeIf { it.isNotEmpty() }?.let(ArrivalJournal::csv))
            .joinToString("\n")
        val dir = File(ctx.cacheDir, "obd").apply { mkdirs() }
        val stamp = (t?.startedAtMs ?: System.currentTimeMillis()) / MS_PER_S
        val file = File(dir, "voltnav-energy-lab-$stamp.csv")
        file.writeText(text)
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".provider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/csv")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.volt_energy_lab_export)))
    }

    // ---- Formatting ----

    private fun na() = getString(R.string.volt_energy_lab_not_available)

    private fun num(v: Double?, format: String) =
        v?.takeIf { it.isFinite() }?.let { String.format(Locale.ROOT, format, it) } ?: "—"

    private fun pct(v: Double?) = v?.let { num(it, "%.1f") + " %" } ?: "—"

    private fun pts(v: Double?) = v?.let { num(it, "%+.1f") } ?: "—"

    private fun kwh(v: Double?) = v?.let { num(it, "%.2f") + " kWh" } ?: "—"

    private fun originLabel(o: DataOrigin?) = o?.name ?: "—"

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun section(content: LinearLayout, title: Int): TextView {
        content.addView(header(title))
        return text(null, mono = true).also(content::addView)
    }

    private fun header(res: Int) = TextView(requireContext()).apply {
        setText(res)
        setTextAppearance(android.R.style.TextAppearance_Medium)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(4))
    }

    private fun text(res: Int?, mono: Boolean = false, small: Boolean = false) = TextView(requireContext()).apply {
        res?.let { setText(it) }
        setTextAppearance(if (small) android.R.style.TextAppearance_Small else android.R.style.TextAppearance)
        if (mono) typeface = Typeface.MONOSPACE
        setTextIsSelectable(mono)
    }

    private companion object {
        const val REFRESH_MS = 2_000L
        const val MS_PER_S = 1000L
        const val SECONDS_PER_MIN = 60.0
        const val W_PER_KW = 1000.0
        const val PERCENT = 100.0
    }
}
