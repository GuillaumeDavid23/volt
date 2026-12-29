package fr.hexoria.volt.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import app.organicmaps.R
import com.google.android.material.slider.Slider
import fr.hexoria.volt.app.ui.VoltBatteryPicker
import fr.hexoria.volt.app.ui.VoltChargeGauge
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ArrivalGoal
import fr.hexoria.volt.ev.charge.ChargeCorrection
import fr.hexoria.volt.ev.charge.ChargeEta
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.LeaveOption
import fr.hexoria.volt.ev.charge.LongerReason
import fr.hexoria.volt.ev.charge.RestOfTrip
import fr.hexoria.volt.ev.charge.RoadAhead
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.ChargeScreen
import fr.hexoria.volt.ev.trip.ChargeScreen.Basis.ESTIMATED
import java.text.NumberFormat
import java.util.Date
import kotlin.math.ceil
import kotlin.math.floor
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
 * Before: the estimated charging time to the target and the departure if started now, station power and target,
 * « Démarrer la recharge » (the level when plugging in is asked if unknown). Already at or above the target: said
 * plainly, with « Repartir sans recharger » and a button raising the target.
 * During (Alpha 4.5): time left before leaving first, then a battery gauge with the target, the level (measured, typed
 * or estimated: said, an estimate is hatched on the gauge), the target and the estimated departure; power, energy
 * added; power and target changeable, level updatable from the dashboard.
 * Leaving: the driver confirms the level on the dashboard (slider preset on the estimate), which anchors the battery.
 * Only an OBD2 reading is a measure; the screen says which one it shows. The main action stays on screen (Alpha 4.5.1).
 */
class VoltChargeFragment : Fragment() {
    private data class Power(val kind: ChargerKind, val kw: Double)

    private val usualPowers = listOf(
        Power(ChargerKind.AC, 3.7),
        Power(ChargerKind.AC, 7.4),
        Power(ChargerKind.AC, 11.0),
        Power(ChargerKind.AC, 22.0),
        Power(ChargerKind.DC, 50.0),
        Power(ChargerKind.DC, 100.0),
        Power(ChargerKind.DC, 150.0),
        Power(ChargerKind.DC, 300.0),
    )

    /** [usualPowers], with the planned station's own (120 kW) when it is another. */
    private var powers = usualPowers

    private lateinit var root: View
    private val main = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (!isAdded) return
            lookAhead()
            render()
            VoltTripResume.touch()
            main.postDelayed(this, REFRESH_MS)
        }
    }
    private var binding = false

    /** Not charging and already at or above the target: the main button leaves instead of starting. */
    private var idleReached = false

    /** The road after this charge, looked at again from time to time: the car is parked, the route may change. */
    private var road: RoadAhead? = null
    private var trip: RestOfTrip? = null
    private var roadAtMs = 0L

    /** The level on arriving asked for while one charge cannot give it, to say so. */
    private var wantedArrival: Int? = null

    /** The sliders, asked for with « Régler autrement » while the departures are shown. */
    private var tuning = false

    /** Start of the charge whose advice was answered: it is given once. */
    private var advisedMs: Long? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_charge, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        root = view
        val ctx = requireContext()
        val spinner = view.findViewById<Spinner>(R.id.volt_charge_power)
        val session = VoltChargeStore.active(ctx)
        val askedKw = activity?.intent?.getDoubleExtra(VoltChargeActivity.EXTRA_KW, Double.NaN) ?: Double.NaN
        val initialKw = session?.stationKw ?: askedKw.takeIf { it.isFinite() && it > 0 } ?: DEFAULT_KW
        powers = powersWith(session?.kind, initialKw)
        spinner.adapter = ArrayAdapter(ctx, R.layout.volt_a451_charge_power_item, powers.map(::label))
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
        target.value = session?.targetSoc?.roundToInt()?.toFloat()?.coerceIn(target.valueFrom, target.valueTo)
            ?: snap(askedTarget.takeIf { it.isFinite() } ?: DEFAULT_TARGET)
        target.addOnChangeListener { _, value, fromUser -> if (fromUser) aim(value.roundToInt()) }
        view.findViewById<Slider>(R.id.volt_charge_arrival).addOnChangeListener { _, value, fromUser ->
            if (fromUser) aimAtArrival(value.roundToInt())
        }
        view.findViewById<Button>(R.id.volt_charge_main).setOnClickListener { onMain() }
        view.findViewById<Button>(R.id.volt_prep_charge_update).setOnClickListener { updateLevel() }
        view.findViewById<Button>(R.id.volt_charge_pause).setOnClickListener {
            VoltChargeStore.active(ctx)?.let { VoltChargeStore.pause(ctx, it, paused = it.pausedMs == null) }
            render()
        }
        view.findViewById<Button>(R.id.volt_charge_tune).setOnClickListener {
            tuning = true
            render()
        }
        view.findViewById<Button>(R.id.volt_charge_cancel).setOnClickListener {
            VoltChargeStore.end(ctx, null)
            render()
        }
        val activity = requireActivity()
        VoltChargeReplan.resume(activity, { activity.finish() }, ::chargeMore)
    }

    private fun chargeMore() {
        if (isAdded) startSession()
    }

    override fun onStart() {
        super.onStart()
        main.post(tick)
    }

    override fun onStop() {
        main.removeCallbacks(tick)
        super.onStop()
    }

    /** Now, or when the car left without the guidance: nothing was charged since. Shown and recorded alike. */
    private fun chargedUntil(ctx: Context, session: ChargeSession): Long =
        VoltLevelQuestions.leftAtMs(ctx, session) ?: System.currentTimeMillis()

    private fun onMain() {
        val ctx = requireContext()
        val session = VoltChargeStore.active(ctx)
        if (session == null) {
            // At or above the target before charging: the main action is to leave.
            if (idleReached) activity?.finish() else startSession()
            return
        }
        val now = System.currentTimeMillis()
        val p = session.progressAt(chargedUntil(ctx, session))
        // Leaving: one gesture on the dashboard level, preset on a fresh OBD2 measure when there is one, else on the
        // estimate. Either way the driver confirms it.
        val measured = VoltVehicle.freshBattery(now)?.takeIf { it.origin == DataOrigin.MEASURED }
        // VoltNav was closed for a while during the charge: it may have stopped (unplugged, target reached, fault).
        // The estimate then starts from the level when VoltNav was last alive, and says the range.
        val lastAlive = VoltTripResume.closedSince(VoltLevelQuestions.CLOSED_GAP_MS)?.takeIf { it > session.startMs }
        val low = lastAlive?.let { session.progressAt(it).socPercent.roundToInt() }
        val preset = measured?.socPercent?.roundToInt() ?: low ?: p.socPercent.roundToInt()
        val source = when {
            measured != null -> getString(R.string.volt_charge_measured_line, preset)

            low != null && low < p.socPercent.roundToInt() ->
                getString(R.string.volt_charge_resumed_line, low, p.socPercent.roundToInt())

            else -> getString(R.string.volt_charge_estimate_line, preset, p.uncertaintyPoints.roundToInt())
        }
        val app = ctx.applicationContext
        VoltBatteryPicker.showOn(ctx, preset, source, { VoltChargeStore.isLast(app, session) }) { screen, level ->
            on(screen)?.leave(session, level)
        }
    }

    private fun leave(session: ChargeSession, level: Int) {
        val activity = requireActivity()
        val stop = session.finish(chargedUntil(activity, session), level.toDouble()).stop
        if (!VoltChargeStore.endOnce(activity, session, stop)) {
            // The car left while the level was being typed: the charge is already recorded, only the level is new.
            Toast.makeText(activity, getString(R.string.volt_charge_done_late, level), Toast.LENGTH_LONG).show()
            VoltTripPrep.onInputsChanged()
            activity.finish()
            return
        }
        Toast.makeText(activity, getString(R.string.volt_charge_done, level), Toast.LENGTH_LONG).show()
        // The rest of the trip with this level: next stops kept, dropped or replaced (A3-4).
        VoltChargeReplan.check(activity, level.toDouble(), { activity.finish() }, ::chargeMore)
    }

    /** This screen as it is now: made again when the phone was turned while the level was being typed. */
    private fun on(screen: Context): VoltChargeFragment? = (screen as? FragmentActivity)?.supportFragmentManager
        ?.fragments?.filterIsInstance<VoltChargeFragment>()?.firstOrNull { it.isAdded }

    /**
     * The driver reads the dashboard while charging: the level is recorded as typed (never as a measure) and the time
     * left is counted from it ([ChargeScreen]).
     */
    private fun updateLevel() {
        val ctx = requireContext()
        val session = VoltChargeStore.active(ctx)
        if (session == null) {
            // Not charging: the level now, typed from the dashboard.
            VoltBatteryPicker.showOn(ctx) { screen, _ -> on(screen)?.render() }
            return
        }
        val shown = ChargeScreen.of(session, VoltVehicle.freshBattery(), chargedUntil(ctx, session))
        val source = basisText(shown)
        val app = ctx.applicationContext
        VoltBatteryPicker.showOn(ctx, shown.socPercent, source, { VoltChargeStore.isLast(app, session) }) { screen, _ ->
            VoltChargeStore.sync(app)?.let { tell(app, it) }
            on(screen)?.render()
        }
    }

    private fun tell(ctx: Context, correction: ChargeCorrection) {
        val text = when (correction.pace) {
            ChargeCorrection.Pace.KEPT -> return

            ChargeCorrection.Pace.SLOWER ->
                ctx.getString(R.string.volt_charge_slower, correction.expectedPercent.roundToInt())

            ChargeCorrection.Pace.NONE -> ctx.getString(R.string.volt_charge_stalled)
        }
        Toast.makeText(ctx, text, Toast.LENGTH_LONG).show()
    }

    private fun startSession() {
        val ctx = requireContext()
        // Started from another screen while the level was being typed: never replaced without being closed.
        if (VoltChargeStore.active(ctx) != null) return render()
        val battery = VoltVehicle.freshBattery()
        if (battery == null) {
            // The level when plugging in is needed: asked once, then the session starts.
            VoltBatteryPicker.showOn(ctx) { screen, _ -> on(screen)?.startSession() }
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
        v.findViewById<TextView>(R.id.volt_charge_target_label).text = getString(R.string.volt_percent, target)
        v.findViewById<View>(R.id.volt_charge_cancel).isVisible = session != null
        v.findViewById<Button>(R.id.volt_charge_pause).apply {
            isVisible = session != null && VoltLevelQuestions.leftAtMs(ctx, session) == null
            setText(if (session?.pausedMs == null) R.string.volt_charge_pause else R.string.volt_charge_resume)
        }
        v.findViewById<TextView>(R.id.volt_charge_vehicle).text = VoltGarage.selected(ctx)?.nameOnScreen
            ?.let { getString(R.string.volt_a451_charge_vehicle, it) }
            ?: getString(R.string.volt_vehicle_unconfigured)
        if (session == null) renderIdle(v, target) else renderRunning(v, session)
    }

    /**
     * Not charging: the estimated charging time to the target and the departure if started now, or, at or above the
     * target, « target already reached » with leaving or raising the target; with no level, how to give one.
     */
    private fun renderIdle(v: View, target: Int) {
        val battery = VoltVehicle.freshBattery()
        v.findViewById<TextView>(R.id.volt_charge_state).setText(R.string.volt_a451_charge_idle)
        v.findViewById<View>(R.id.volt_charge_detail).isVisible = false
        v.findViewById<Button>(R.id.volt_charge_main).setText(R.string.volt_charge_start)
        idleReached = false
        leaveInline(v, false)
        val update = v.findViewById<Button>(R.id.volt_prep_charge_update)
        showArrival(v, battery?.let { planned(v, it.socPercent, target) }, battery?.socPercent)
        if (battery == null) {
            renderNoLevel(v, target)
            return
        }
        val now = System.currentTimeMillis()
        val level = battery.socPercent.roundToInt()
        val basis = when (battery.origin) {
            DataOrigin.MEASURED -> ChargeScreen.Basis.MEASURED
            DataOrigin.MANUAL -> ChargeScreen.Basis.TYPED
            DataOrigin.ESTIMATED, DataOrigin.SIMULATED -> ChargeScreen.Basis.ESTIMATED
        }
        val preview = preview(v, battery.socPercent, target)
        showGauge(v, level, target, basis)
        val departure = (preview as? ChargeEta.Minutes)?.let { clock(now + it.minutes * MS_PER_MIN) }
        showCells(v, level, basis == ChargeScreen.Basis.ESTIMATED, target, departure)
        showBasis(v, idleBasisText(battery, basis), basis == ChargeScreen.Basis.ESTIMATED)
        update.isVisible = basis == ChargeScreen.Basis.ESTIMATED
        update.setText(R.string.volt_prep_update_level)
        when (preview) {
            ChargeEta.Reached -> {
                idleReached = true
                showHero(v, null, null)
                val raiseTo = raiseTarget(level, target)
                showReached(
                    v,
                    getString(R.string.volt_a451_charge_reached_title),
                    getString(
                        if (raiseTo ==
                            null
                        ) {
                            R.string.volt_a451_charge_reached_full
                        } else {
                            R.string.volt_a451_charge_reached_body
                        },
                    ),
                    raiseTo,
                )
                v.findViewById<Button>(R.id.volt_charge_main).setText(R.string.volt_a451_charge_leave_now)
                leaveInline(v, true)
            }

            is ChargeEta.Minutes -> {
                showHero(v, getString(R.string.volt_a451_charge_preview_label), timeLeft(preview.minutes))
                showReached(v, null, null, null)
            }
        }
    }

    /** No level known yet: an empty battery with the target, and the way to give the level. */
    private fun renderNoLevel(v: View, target: Int) {
        showGauge(v, null, target, null)
        showHero(v, null, null)
        showReached(v, null, getString(R.string.volt_charge_level_needed), null)
        v.findViewById<View>(R.id.volt_prep_charge_cells).isVisible = false
        v.findViewById<View>(R.id.volt_prep_charge_basis).isVisible = false
        v.findViewById<Button>(R.id.volt_prep_charge_update).apply {
            isVisible = true
            setText(R.string.volt_a451_charge_set_level)
        }
    }

    /** Time from [soc] to [target] at the selected station power, before any session. */
    private fun preview(v: View, soc: Double, target: Int): ChargeEta =
        ChargeEta.of(soc, target.toDouble(), planned(v, soc, target).minutesBetween(soc, target.toDouble()))

    /** The charge as it would start now at the selected station power. */
    private fun planned(v: View, soc: Double, target: Int): ChargeSession {
        val power = powers[v.findViewById<Spinner>(R.id.volt_charge_power).selectedItemPosition]
        val start = ChargeStart(soc, 0.0, 0L)
        return ChargeSession(VoltChargeStore.car(), power.kind, power.kw, start, target.toDouble())
    }

    private fun idleBasisText(battery: BatteryState, basis: ChargeScreen.Basis): String = when (basis) {
        ChargeScreen.Basis.MEASURED -> getString(R.string.volt_prep_basis_measured)

        ChargeScreen.Basis.TYPED -> getString(R.string.volt_a451_charge_basis_typed, clock(battery.timestampMs))

        ChargeScreen.Basis.ESTIMATED ->
            battery.uncertaintyPoints
                ?.let { getString(R.string.volt_a451_charge_basis_estimated, it.roundToInt().coerceAtLeast(1)) }
                ?: getString(R.string.volt_a451_charge_basis_estimated_plain)
    }

    /** Charging: time left first, then the gauge, level, target and departure, with where the level comes from. */
    private fun renderRunning(v: View, session: ChargeSession) {
        VoltChargeStore.sync(v.context)
        val leftMs = VoltLevelQuestions.leftAtMs(v.context, session)
        val until = leftMs ?: System.currentTimeMillis()
        val p = session.progressAt(until)
        binding = true
        v.findViewById<Spinner>(R.id.volt_charge_power).setSelection(closest(session.kind, session.stationKw))
        binding = false
        idleReached = false
        leaveInline(v, false)
        val shown = ChargeScreen.of(session, VoltVehicle.freshBattery(), until)
        v.findViewById<TextView>(R.id.volt_charge_state).setText(
            if (session.pausedMs == null) R.string.volt_prep_charging else R.string.volt_charge_paused,
        )
        showGauge(v, shown.socPercent, shown.targetPercent, if (shown.isEstimate) ESTIMATED else shown.basis)
        showCells(
            v,
            shown.socPercent,
            shown.isEstimate,
            shown.targetPercent,
            shown.departureMs?.takeIf { leftMs == null }?.let(::clock),
        )
        showBasis(v, basisText(shown), shown.isEstimate)
        showArrival(v, session.takeIf { leftMs == null && it.pausedMs == null }, shown.socPercent.toDouble())
        v.findViewById<TextView>(R.id.volt_charge_detail).apply {
            isVisible = true
            text = getString(
                R.string.volt_a451_charge_detail,
                number(p.powerKw),
                number(p.deliveredKwh),
                minutes(p.elapsedMin),
            )
        }
        // A measure needs no correction; a typed or estimated level can be read again on the dashboard.
        v.findViewById<Button>(R.id.volt_prep_charge_update).apply {
            isVisible = shown.basis != ChargeScreen.Basis.MEASURED
            setText(R.string.volt_prep_update_level)
        }
        if (leftMs != null) {
            showHero(v, null, null)
            showReached(v, null, getString(R.string.volt_charge_left_line, clock(leftMs)), null)
        } else if (session.pausedMs != null) {
            showHero(v, null, null)
            showReached(v, null, getString(R.string.volt_charge_paused_line, clock(session.pausedMs ?: until)), null)
        } else {
            showTimeLeft(v, shown)
            if (session.stalled) showReached(v, null, getString(R.string.volt_charge_stalled), null)
            if (VoltLevelQuestions.mayHaveLeft(v.context, session)) {
                showReached(v, null, getString(R.string.volt_charge_maybe_left), null)
            }
        }
        v.findViewById<Button>(R.id.volt_charge_main).setText(R.string.volt_charge_leave)
    }

    private fun showTimeLeft(v: View, shown: ChargeScreen) {
        when (val e = shown.eta) {
            is ChargeEta.Minutes -> {
                showHero(
                    v,
                    getString(
                        if (shown.isEstimate) R.string.volt_prep_time_left_estimate else R.string.volt_prep_time_left,
                    ),
                    timeLeft(e.minutes),
                )
                showReached(v, null, null, null)
            }

            ChargeEta.Reached -> {
                showHero(v, null, null)
                val measured = shown.basis == ChargeScreen.Basis.MEASURED
                showReached(
                    v,
                    getString(
                        if (measured) R.string.volt_prep_reached_measured else R.string.volt_prep_reached_estimate,
                    ),
                    if (measured) null else getString(R.string.volt_a451_charge_reached_check),
                    raiseTarget(shown.socPercent, shown.targetPercent),
                )
            }
        }
    }

    /** The time left (or charging time) and its label; both hidden when null. */
    private fun showHero(v: View, label: String?, time: String?) {
        v.findViewById<TextView>(R.id.volt_prep_charge_time_label).apply {
            isVisible = label != null
            text = label
        }
        v.findViewById<TextView>(R.id.volt_prep_charge_time).apply {
            isVisible = time != null
            text = time
        }
    }

    /**
     * Stabilisation 4.5.1: with the target already reached before charging, « leave » sits right under that message
     * in the card instead of at the bottom of the screen, far from it.
     */
    private fun leaveInline(v: View, inline: Boolean) {
        v.findViewById<View>(R.id.volt_charge_bar).isVisible = !inline
        v.findViewById<Button>(R.id.volt_charge_leave_inline).apply {
            isVisible = inline
            setOnClickListener { activity?.finish() }
        }
    }

    /** Target reached (or no level): a title, a line, and the button raising the target to [raiseTo]. */
    private fun showReached(v: View, title: String?, body: String?, raiseTo: Int?) {
        v.findViewById<TextView>(R.id.volt_charge_reached_title).apply {
            isVisible = title != null
            text = title
        }
        v.findViewById<TextView>(R.id.volt_charge_eta).apply {
            isVisible = body != null
            text = body
        }
        v.findViewById<Button>(R.id.volt_charge_raise).apply {
            isVisible = raiseTo != null
            if (raiseTo != null) {
                text = getString(R.string.volt_a451_charge_raise, raiseTo)
                setOnClickListener { aim(raiseTo) }
            }
        }
    }

    private fun showGauge(v: View, level: Int?, target: Int, basis: ChargeScreen.Basis?) {
        v.findViewById<VoltChargeGauge>(R.id.volt_charge_gauge).apply {
            show(level, target, basis == ChargeScreen.Basis.ESTIMATED)
            contentDescription = if (level == null) {
                getString(R.string.volt_a451_charge_gauge_unknown, target)
            } else {
                val how = when (basis) {
                    ChargeScreen.Basis.MEASURED -> R.string.volt_a451_charge_gauge_measured
                    ChargeScreen.Basis.TYPED -> R.string.volt_a451_charge_gauge_typed
                    else -> R.string.volt_a451_charge_gauge_estimated
                }
                getString(R.string.volt_a451_charge_gauge, level, getString(how), target)
            }
        }
    }

    /** Level, target and departure; no departure cell once the target is reached (the driver can leave now). */
    private fun showCells(v: View, level: Int, estimate: Boolean, target: Int, departure: String?) {
        v.findViewById<View>(R.id.volt_prep_charge_cells).isVisible = true
        v.findViewById<TextView>(R.id.volt_prep_charge_level).text =
            getString(if (estimate) R.string.volt_charge_soc else R.string.volt_percent, level)
        v.findViewById<TextView>(R.id.volt_prep_charge_target).text = getString(R.string.volt_percent, target)
        v.findViewById<TextView>(R.id.volt_prep_charge_departure).text = departure
        v.findViewById<View>(R.id.volt_prep_charge_departure_cell).isVisible = departure != null
    }

    /** Where the level comes from; an estimate stands out (warning tint), a measure or a typed level does not. */
    private fun showBasis(v: View, text: String, estimate: Boolean) {
        v.findViewById<TextView>(R.id.volt_prep_charge_basis).apply {
            isVisible = true
            this.text = text
            if (estimate) setBackgroundResource(R.drawable.bg_volt_notice_warning) else background = null
            val pad = if (estimate) resources.getDimensionPixelSize(R.dimen.volt_space_m) else 0
            setPadding(pad, pad, pad, pad)
        }
    }

    /** The charge goes on up to [target] %; [wanted] is the level on arriving asked for when it cannot be given. */
    private fun aim(target: Int, wanted: Int? = null) {
        val ctx = context ?: return
        wantedArrival = wanted
        root.findViewById<Slider>(R.id.volt_charge_target).value = target.toFloat()
        VoltChargeStore.active(ctx)?.let { VoltChargeStore.changeTarget(ctx, it, target.toDouble()) }
        render()
    }

    /** « Arriver avec X % »: the target that gives it, or a full battery when one charge cannot. */
    private fun aimAtArrival(percent: Int) {
        val leaveAt = road?.leaveAt(percent) ?: return
        aim(leaveAt.coerceIn(MIN_TARGET.toInt(), MAX_SOC), percent.takeIf { leaveAt > MAX_SOC })
    }

    private fun lookAhead() {
        val now = SystemClock.elapsedRealtime()
        if (roadAtMs != 0L && now - roadAtMs < ROAD_MS) return
        roadAtMs = now
        val seen = VoltRoadAhead.now(requireContext())
        road = seen?.road
        trip = seen?.trip
    }

    /** What leaving at the target gives on arriving, from [level]; hidden without a route or once the car left. */
    private fun showArrival(v: View, session: ChargeSession?, level: Double?) {
        val ahead = road.takeIf { session != null && level != null }
        v.findViewById<View>(R.id.volt_charge_arrival_card).isVisible = ahead != null
        showLeave(v, session, level)
        if (ahead == null || session == null || level == null) return
        val goal = ArrivalGoal.of(session, level, ahead, wantedArrival)
        val arrival = ahead.arrivalPercent(session.targetSoc)
        v.findViewById<TextView>(R.id.volt_charge_arrival_title).setText(
            if (ahead.toNextCharge) R.string.volt_charge_arrival_next else R.string.volt_charge_arrival_end,
        )
        v.findViewById<TextView>(R.id.volt_charge_arrival_label).text =
            getString(R.string.volt_charge_soc, (wantedArrival ?: arrival).coerceAtLeast(0))
        v.findViewById<Slider>(R.id.volt_charge_arrival).apply {
            value = (wantedArrival ?: arrival).toFloat().coerceIn(valueFrom, valueTo)
        }
        val text = when {
            goal.arrivalPercent <= 0 && goal is ArrivalGoal.OutOfReach -> getString(R.string.volt_charge_arrival_no)
            goal.arrivalPercent <= 0 -> getString(R.string.volt_charge_arrival_short)
            else -> arrivalText(goal)
        }
        v.findViewById<TextView>(R.id.volt_charge_arrival_text).text = text
        v.findViewById<TextView>(R.id.volt_charge_arrival_spread).text =
            getString(R.string.volt_charge_arrival_spread, ceil(ahead.spreadPoints).toInt().coerceAtLeast(1))
    }

    /** « Quand repartir ? »: each row says what leaving then gives, and sets the target when touched. */
    private fun showLeave(v: View, session: ChargeSession?, level: Double?) {
        val rest = trip.takeIf { session != null && level != null }
        v.findViewById<View>(R.id.volt_charge_leave_card).isVisible = rest != null
        foldSliders(v, rest != null && !tuning)
        if (rest == null || session == null || level == null) return
        showAdvice(v, session, LeaveOption.advise(session, level, rest).takeIf { advisedMs != session.startMs })
        val options = LeaveOption.of(session, level, rest)
        val earliest = LeaveOption.earliest(options)
        val rows = v.findViewById<LinearLayout>(R.id.volt_charge_leave_rows)
        while (rows.childCount > options.size) rows.removeViewAt(rows.childCount - 1)
        while (rows.childCount < options.size) layoutInflater.inflate(R.layout.volt_charge_leave_row, rows)
        val now = System.currentTimeMillis()
        options.forEachIndexed { i, option ->
            val row = rows.getChildAt(i)
            row.findViewById<TextView>(R.id.volt_leave_when).text = if (option.minutes == 0) {
                getString(R.string.volt_charge_leave_now)
            } else {
                getString(R.string.volt_charge_leave_in, wait(option.minutes), clock(now + option.minutes * MS_PER_MIN))
            }
            row.findViewById<TextView>(R.id.volt_leave_level).text = getString(R.string.volt_percent, option.leaveAt)
            row.findViewById<TextView>(R.id.volt_leave_then).text = leaveText(option, now)
            row.findViewById<View>(R.id.volt_leave_earliest).isVisible = option == earliest
            row.isSelected = option.leaveAt == session.targetSoc.roundToInt()
            row.setOnClickListener { aim(option.leaveAt) }
            row.isClickable = option.minutes > 0 && option.leaveAt >= MIN_TARGET
        }
    }

    private fun foldSliders(v: View, folded: Boolean) {
        v.findViewById<View>(R.id.volt_charge_tune).isVisible = folded
        v.findViewById<View>(R.id.volt_charge_target_row).isVisible = !folded
        v.findViewById<View>(R.id.volt_charge_target).isVisible = !folded
        if (folded) v.findViewById<View>(R.id.volt_charge_arrival_card).isVisible = false
    }

    /** « 10 min de plus et vous arrivez avec 33 % au lieu de 15 % »: only an advice, the target stays until touched. */
    private fun showAdvice(v: View, session: ChargeSession, advice: LeaveOption.Advice?) {
        v.findViewById<View>(R.id.volt_charge_advice).isVisible = advice != null
        if (advice == null) return
        val longer = advice.longer
        val gain = getString(
            R.string.volt_charge_advice_gain,
            wait(longer.minutes),
            advice.option.outcome.arrivalPercent,
            floor(longer.planned.arrivalPercent).toInt(),
        )
        val why = when (longer.reason) {
            LongerReason.AVOIDS_STOP -> getString(R.string.volt_charge_advice_stop, wait(longer.minutes))
            LongerReason.SAFER -> gain + " " + getString(R.string.volt_charge_advice_safer)
            LongerReason.MORE_RANGE -> gain
        }
        v.findViewById<TextView>(R.id.volt_charge_advice_text).text = why
        v.findViewById<TextView>(R.id.volt_charge_advice_yes).apply {
            text = getString(R.string.volt_charge_advice_yes, advice.option.leaveAt)
            setOnClickListener {
                advisedMs = session.startMs
                aim(advice.option.leaveAt)
            }
        }
        v.findViewById<View>(R.id.volt_charge_advice_no).setOnClickListener {
            advisedMs = session.startMs
            render()
        }
    }

    private fun leaveText(option: LeaveOption, now: Long): String {
        val rest = option.outcome
        if (!rest.reached) return getString(R.string.volt_charge_leave_short)
        val arrival = clock(now + (option.totalS * MS_PER_S).toLong())
        return when (rest.laterCharges) {
            0 -> getString(R.string.volt_charge_leave_direct, arrival, rest.arrivalPercent)

            else -> resources.getQuantityString(
                R.plurals.volt_charge_leave_later,
                rest.laterCharges,
                arrival,
                rest.arrivalPercent,
                rest.laterCharges,
            )
        }
    }

    /** « 1 h 05 » or « 10 min »: a wait the driver chooses, not an estimate. */
    private fun wait(minutes: Int): String = timeLeft(minutes)

    private fun arrivalText(goal: ArrivalGoal): String = when (goal) {
        is ArrivalGoal.ChargeMore ->
            getString(R.string.volt_charge_arrival_more, goal.arrivalPercent, timeLeft(goal.minutes), goal.leaveAt)

        is ArrivalGoal.Ready -> getString(R.string.volt_charge_arrival_ready, goal.arrivalPercent)

        is ArrivalGoal.OutOfReach -> getString(R.string.volt_charge_arrival_out, goal.arrivalPercent)
    }

    /** Next ten above both the level and the target (90 % at 82 %), none once the battery is full. */
    private fun raiseTarget(level: Int, target: Int): Int? =
        ((maxOf(level, target) / RAISE_STEP + 1) * RAISE_STEP).takeIf { it <= MAX_SOC }

    private fun basisText(shown: ChargeScreen): String = when (shown.basis) {
        ChargeScreen.Basis.MEASURED -> getString(R.string.volt_prep_basis_measured)

        ChargeScreen.Basis.TYPED -> {
            val typed = clock(shown.levelAtMs)
            shown.uncertaintyPoints?.let { getString(R.string.volt_charge_basis_since_typed, it, typed) }
                ?: getString(R.string.volt_a451_charge_basis_typed, typed)
        }

        ChargeScreen.Basis.ESTIMATED -> {
            val points = shown.uncertaintyPoints ?: 1
            shown.measuredBefore?.let {
                val read = it.socPercent.roundToInt()
                getString(R.string.volt_charge_basis_since_measured, points, read, clock(it.atMs))
            } ?: getString(R.string.volt_a451_charge_basis_estimated, points)
        }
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

    private fun powersWith(kind: ChargerKind?, kw: Double): List<Power> {
        val station = Power(kind ?: if (kw > MAX_AC_KW) ChargerKind.DC else ChargerKind.AC, kw)
        return (usualPowers + station).distinct().sortedWith(compareBy({ it.kind != ChargerKind.AC }, { it.kw }))
    }

    /** The slider's step at or above [soc]: never less than the plan needs to go on. */
    private fun snap(soc: Double): Float =
        (ceil(soc / TARGET_STEP - STEP_TOLERANCE) * TARGET_STEP).coerceIn(MIN_TARGET, 100.0).toFloat()

    private fun minutes(m: Double): Int = m.roundToInt().coerceAtLeast(1)

    private fun number(value: Double): String =
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(value)

    private companion object {
        const val REFRESH_MS = 10_000L
        const val ROAD_MS = 60_000L

        const val DEFAULT_KW = 50.0
        const val DEFAULT_TARGET = 80.0
        const val TARGET_STEP = 5.0
        const val STEP_TOLERANCE = 0.01
        const val MAX_AC_KW = 22.0
        const val MIN_TARGET = 20.0
        const val MAX_SOC = 100
        const val RAISE_STEP = 10
        const val MS_PER_MIN = 60_000L
        const val MS_PER_S = 1000.0

        /** A typed or measured level when plugging in, as the battery estimator counts it. */
        const val START_UNCERTAINTY = 2.0
    }
}
