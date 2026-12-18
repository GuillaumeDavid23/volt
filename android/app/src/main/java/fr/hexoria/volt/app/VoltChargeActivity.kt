package fr.hexoria.volt.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import app.organicmaps.R
import com.google.android.material.slider.Slider
import fr.hexoria.volt.app.ui.VoltBatteryPicker
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeEta
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.ChargeScreen
import java.text.NumberFormat
import java.util.Date
import kotlin.math.roundToInt

/** Charging stop screen (A3-4), opened from a planned stop, the vehicle screen or the navigation battery line. */
class VoltChargeActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltChargeFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_charge_title

    companion object {
        const val EXTRA_KW = "volt_charge_kw"
        const val EXTRA_TARGET = "volt_charge_target"

        /** [stationKw] and [targetSoc] prefill a new session (planned stop), null when unknown. */
        @JvmStatic
        @JvmOverloads
        fun intent(context: Context, stationKw: Double? = null, targetSoc: Double? = null): Intent =
            Intent(context, VoltChargeActivity::class.java).apply {
                stationKw?.let { putExtra(EXTRA_KW, it) }
                targetSoc?.let { putExtra(EXTRA_TARGET, it) }
            }
    }
}

/**
 * Before: station power and target, « Démarrer la recharge » (the level when plugging in is asked if unknown).
 * During (Alpha 4.5): time left before leaving first, then the level (measured, typed or estimated: said), the target
 * and the estimated departure; power, energy added; power and target changeable, level updatable from the dashboard.
 * Leaving: the driver confirms the level on the dashboard (slider preset on the estimate), which anchors the battery.
 * Only an OBD2 reading is a measure; the screen says which one it shows.
 */
class VoltChargeFragment : Fragment() {
    private data class Power(val kind: ChargerKind, val kw: Double)

    private val powers = listOf(
        Power(ChargerKind.AC, 3.7),
        Power(ChargerKind.AC, 7.4),
        Power(ChargerKind.AC, 11.0),
        Power(ChargerKind.AC, 22.0),
        Power(ChargerKind.DC, 50.0),
        Power(ChargerKind.DC, 100.0),
        Power(ChargerKind.DC, 150.0),
        Power(ChargerKind.DC, 300.0),
    )

    private lateinit var root: View
    private val main = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!isAdded) return
            render()
            VoltTripResume.touch()
            main.postDelayed(this, REFRESH_MS)
        }
    }
    private var binding = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_charge, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        root = view
        val ctx = requireContext()
        val spinner = view.findViewById<Spinner>(R.id.volt_charge_power)
        spinner.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, powers.map(::label))
        val session = VoltChargeStore.active(ctx)
        val askedKw = activity?.intent?.getDoubleExtra(VoltChargeActivity.EXTRA_KW, Double.NaN) ?: Double.NaN
        val initialKw = session?.stationKw ?: askedKw.takeIf { it.isFinite() } ?: DEFAULT_KW
        spinner.setSelection(closest(session?.kind, initialKw))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                if (binding) return
                val s = VoltChargeStore.active(ctx) ?: return render()
                val p = powers[position]
                if (p.kind != s.kind || p.kw == s.stationKw) return render()
                VoltChargeStore.changePower(ctx, s, p.kw, System.currentTimeMillis())
                render()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        val target = view.findViewById<Slider>(R.id.volt_charge_target)
        val askedTarget = activity?.intent?.getDoubleExtra(VoltChargeActivity.EXTRA_TARGET, Double.NaN) ?: Double.NaN
        target.value = snap(session?.targetSoc ?: askedTarget.takeIf { it.isFinite() } ?: DEFAULT_TARGET)
        target.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            VoltChargeStore.active(ctx)?.let { VoltChargeStore.changeTarget(ctx, it, value.toDouble()) }
            render()
        }
        view.findViewById<Button>(R.id.volt_charge_main).setOnClickListener { onMain() }
        view.findViewById<Button>(R.id.volt_prep_charge_update).setOnClickListener { updateLevel() }
        view.findViewById<Button>(R.id.volt_charge_cancel).setOnClickListener {
            VoltChargeStore.end(ctx, null)
            render()
        }
    }

    override fun onStart() {
        super.onStart()
        main.post(tick)
    }

    override fun onStop() {
        main.removeCallbacks(tick)
        super.onStop()
    }

    private fun onMain() {
        val ctx = requireContext()
        val session = VoltChargeStore.active(ctx)
        if (session == null) {
            startSession()
            return
        }
        val now = System.currentTimeMillis()
        val p = session.progressAt(now)
        // Leaving: one gesture on the dashboard level, preset on a fresh OBD2 measure when there is one, else on the
        // estimate. Either way the driver confirms it.
        val measured = VoltVehicle.freshBattery(now)?.takeIf { it.origin == DataOrigin.MEASURED }
        // VoltNav was closed for a while during the charge: it may have stopped (unplugged, target reached, fault).
        // The estimate then starts from the level when VoltNav was last alive, and says the range.
        val lastAlive = VoltTripResume.closedSince(CLOSED_GAP_MS)?.takeIf { it > session.startMs }
        val low = lastAlive?.let { session.progressAt(it).socPercent.roundToInt() }
        val preset = measured?.socPercent?.roundToInt() ?: low ?: p.socPercent.roundToInt()
        val source = when {
            measured != null -> getString(R.string.volt_charge_measured_line, preset)

            low != null && low < p.socPercent.roundToInt() ->
                getString(R.string.volt_charge_resumed_line, low, p.socPercent.roundToInt())

            else -> getString(R.string.volt_charge_estimate_line, preset, p.uncertaintyPoints.roundToInt())
        }
        VoltBatteryPicker.show(ctx, preset, source) { level ->
            val result = session.finish(System.currentTimeMillis(), level.toDouble())
            VoltChargeStore.end(ctx, result.stop)
            Toast.makeText(ctx, getString(R.string.volt_charge_done, level), Toast.LENGTH_LONG).show()
            val activity = activity ?: return@show
            // The rest of the trip with this level: next stops kept, dropped or replaced (A3-4).
            VoltChargeReplan.check(
                activity,
                level.toDouble(),
                onDone = { activity.finish() },
                onChargeMore = { if (isAdded) startSession() },
            )
        }
    }

    /**
     * The driver reads the dashboard while charging: the level is recorded as typed (never as a measure) and the time
     * left is counted from it ([ChargeScreen]).
     */
    private fun updateLevel() {
        val ctx = requireContext()
        val session = VoltChargeStore.active(ctx) ?: return
        val now = System.currentTimeMillis()
        val shown = ChargeScreen.of(session, VoltVehicle.freshBattery(now), now)
        val source = basisText(shown)
        VoltBatteryPicker.show(ctx, shown.socPercent, source) { if (isAdded) render() }
    }

    private fun startSession() {
        val ctx = requireContext()
        val battery = VoltVehicle.freshBattery()
        if (battery == null) {
            // The level when plugging in is needed: asked once, then the session starts.
            VoltBatteryPicker.show(ctx) { if (isAdded) startSession() }
            return
        }
        val power = powers[root.findViewById<Spinner>(R.id.volt_charge_power).selectedItemPosition]
        val target = root.findViewById<Slider>(R.id.volt_charge_target).value.toDouble()
        val uncertainty = battery.uncertaintyPoints ?: START_UNCERTAINTY
        val session = ChargeSession(
            VoltChargeStore.car(),
            power.kind,
            power.kw,
            ChargeStart(battery.socPercent, uncertainty, System.currentTimeMillis()),
            target,
        )
        VoltChargeStore.start(ctx, session)
        render()
    }

    private fun render() {
        val ctx = context ?: return
        val v = root
        val session = VoltChargeStore.active(ctx)
        val target = v.findViewById<Slider>(R.id.volt_charge_target).value.roundToInt()
        v.findViewById<TextView>(R.id.volt_charge_target_label).text = getString(R.string.volt_charge_target, target)
        v.findViewById<View>(R.id.volt_charge_cancel).visibility = if (session == null) View.GONE else View.VISIBLE
        if (session == null) renderIdle(ctx, v, target) else renderRunning(v, session)
    }

    /** Not charging: level now, preview of the time to the target, vehicle. */
    private fun renderIdle(ctx: Context, v: View, target: Int) {
        showRunning(v, false)
        val battery = VoltVehicle.freshBattery()
        v.findViewById<TextView>(R.id.volt_charge_state).setText(R.string.volt_charge_ready)
        v.findViewById<TextView>(R.id.volt_charge_soc).text =
            battery?.let { getString(R.string.volt_percent, it.socPercent.roundToInt()) } ?: "—"
        v.findViewById<ProgressBar>(R.id.volt_charge_bar).progress = battery?.socPercent?.roundToInt() ?: 0
        val power = powers[v.findViewById<Spinner>(R.id.volt_charge_power).selectedItemPosition]
        val preview = battery?.let {
            val minutes = ChargeSession(
                VoltChargeStore.car(),
                power.kind,
                power.kw,
                ChargeStart(it.socPercent, 0.0, 0L),
                target.toDouble(),
            )
                .minutesBetween(it.socPercent, target.toDouble())
            ChargeEta.of(it.socPercent, target.toDouble(), minutes)
        }
        v.findViewById<TextView>(R.id.volt_charge_eta).text = when (preview) {
            null -> getString(R.string.volt_charge_level_needed)
            ChargeEta.Reached -> getString(R.string.volt_charge_already_above, target)
            is ChargeEta.Minutes -> getString(R.string.volt_charge_eta_preview, preview.minutes, target)
        }
        v.findViewById<TextView>(R.id.volt_charge_detail).text =
            VoltGarage.selected(ctx)?.name ?: getString(R.string.volt_vehicle_unconfigured)
        v.findViewById<Button>(R.id.volt_charge_main).setText(R.string.volt_charge_start)
    }

    /** Charging: time left first, then level, target and departure, with where the level comes from. */
    private fun renderRunning(v: View, session: ChargeSession) {
        val now = System.currentTimeMillis()
        val p = session.progressAt(now)
        binding = true
        v.findViewById<Spinner>(R.id.volt_charge_power).setSelection(closest(session.kind, session.stationKw))
        binding = false
        showRunning(v, true)
        val shown = ChargeScreen.of(session, VoltVehicle.freshBattery(now), now)
        v.findViewById<TextView>(R.id.volt_charge_state).setText(R.string.volt_prep_charging)
        v.findViewById<TextView>(R.id.volt_prep_charge_time_label).setText(
            if (shown.isEstimate) R.string.volt_prep_time_left_estimate else R.string.volt_prep_time_left,
        )
        v.findViewById<TextView>(R.id.volt_prep_charge_time).text = heroText(shown)
        v.findViewById<TextView>(R.id.volt_prep_charge_level).text = getString(
            if (shown.isEstimate) R.string.volt_charge_soc else R.string.volt_percent,
            shown.socPercent,
        )
        v.findViewById<TextView>(R.id.volt_prep_charge_target).text =
            getString(R.string.volt_percent, shown.targetPercent)
        v.findViewById<TextView>(R.id.volt_prep_charge_departure).text = shown.departureMs?.let(::clock) ?: "—"
        v.findViewById<ProgressBar>(R.id.volt_charge_bar).progress = shown.socPercent
        v.findViewById<TextView>(R.id.volt_charge_eta).apply {
            isVisible = shown.eta == ChargeEta.Reached
            text = getString(R.string.volt_charge_target_reached, shown.targetPercent).takeIf { isVisible }
        }
        v.findViewById<TextView>(R.id.volt_charge_detail).text =
            getString(R.string.volt_charge_detail, number(p.powerKw), number(p.deliveredKwh), minutes(p.elapsedMin))
        v.findViewById<TextView>(R.id.volt_prep_charge_basis).apply {
            text = basisText(shown)
            if (shown.isEstimate) setBackgroundResource(R.drawable.bg_volt_notice_warning) else background = null
            val pad = if (shown.isEstimate) resources.getDimensionPixelSize(R.dimen.volt_space_m) else 0
            setPadding(pad, pad, pad, pad)
        }
        // A measure needs no correction; a typed or estimated level can be read again on the dashboard.
        v.findViewById<View>(R.id.volt_prep_charge_update).isVisible = shown.basis != ChargeScreen.Basis.MEASURED
        v.findViewById<View>(R.id.volt_charge_note).isVisible = shown.isEstimate
        v.findViewById<Button>(R.id.volt_charge_main).setText(R.string.volt_charge_leave)
    }

    private fun heroText(shown: ChargeScreen): String = when (val e = shown.eta) {
        is ChargeEta.Minutes -> timeLeft(e.minutes)

        ChargeEta.Reached -> getString(
            if (shown.basis == ChargeScreen.Basis.MEASURED) {
                R.string.volt_prep_reached_measured
            } else {
                R.string.volt_prep_reached_estimate
            },
        )
    }

    /** Running: time left, level, target and departure; idle: level now and the preview to the target. */
    private fun showRunning(v: View, running: Boolean) {
        listOf(
            R.id.volt_prep_charge_time_label,
            R.id.volt_prep_charge_time,
            R.id.volt_prep_charge_cells,
            R.id.volt_prep_charge_basis,
        ).forEach { v.findViewById<View>(it).isVisible = running }
        v.findViewById<View>(R.id.volt_charge_soc).isVisible = !running
        if (!running) {
            v.findViewById<View>(R.id.volt_prep_charge_update).isVisible = false
            v.findViewById<View>(R.id.volt_charge_note).isVisible = true
            v.findViewById<View>(R.id.volt_charge_eta).isVisible = true
        }
    }

    private fun basisText(shown: ChargeScreen): String = when (shown.basis) {
        ChargeScreen.Basis.MEASURED -> getString(R.string.volt_prep_basis_measured)
        ChargeScreen.Basis.TYPED -> getString(R.string.volt_prep_basis_typed, clock(shown.levelAtMs))
        ChargeScreen.Basis.ESTIMATED -> getString(R.string.volt_prep_basis_estimated, shown.uncertaintyPoints ?: 1)
    }

    private fun timeLeft(minutes: Int): String {
        val d = ChargeScreen.split(minutes)
        return if (d.hours == 0) {
            getString(R.string.volt_prep_time_min, d.minutes)
        } else {
            getString(R.string.volt_prep_time_hours, d.hours, d.minutes)
        }
    }

    private fun clock(ms: Long): String = DateFormat.getTimeFormat(requireContext()).format(Date(ms))

    private fun label(p: Power): String = getString(
        if (p.kind == ChargerKind.AC) R.string.volt_charge_power_ac else R.string.volt_charge_power_dc,
        number(p.kw),
    )

    private fun closest(kind: ChargerKind?, kw: Double): Int = powers.indices
        .filter { kind == null || powers[it].kind == kind }
        .minByOrNull { kotlin.math.abs(powers[it].kw - kw) } ?: 0

    private fun snap(soc: Double): Float =
        ((soc / TARGET_STEP).roundToInt() * TARGET_STEP).coerceIn(MIN_TARGET, 100.0).toFloat()

    private fun minutes(m: Double): Int = m.roundToInt().coerceAtLeast(1)

    private fun number(value: Double): String =
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

    private companion object {
        const val REFRESH_MS = 10_000L

        /** VoltNav silent this long during a charge: it was closed, the charge may have stopped meanwhile. */
        const val CLOSED_GAP_MS = 5 * 60_000L
        const val DEFAULT_KW = 50.0
        const val DEFAULT_TARGET = 80.0
        const val TARGET_STEP = 5.0
        const val MIN_TARGET = 20.0

        /** A typed or measured level when plugging in, as the battery estimator counts it. */
        const val START_UNCERTAINTY = 2.0
    }
}
