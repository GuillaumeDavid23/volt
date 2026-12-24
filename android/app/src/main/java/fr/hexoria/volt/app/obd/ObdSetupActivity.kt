package fr.hexoria.volt.app.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import app.organicmaps.R
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.app.VoltVehicleActivity
import fr.hexoria.volt.app.ui.VoltHaptics
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.obd.AdapterCandidate
import fr.hexoria.volt.ev.obd.ObdCompatibility
import fr.hexoria.volt.ev.obd.ObdFit
import fr.hexoria.volt.ev.obd.ObdMatch
import fr.hexoria.volt.ev.obd.ObdSetup
import fr.hexoria.volt.ev.obd.ObdVehicleProfile
import fr.hexoria.volt.ev.obd.Signal
import fr.hexoria.volt.ev.obd.StandardObd
import kotlin.math.roundToInt

/**
 * First OBD2 connection in three steps (Alpha 4): plug in, choose the adapter among the likely ones, check that the
 * car really answers. Permissions, pairing and the choice between BLE and Bluetooth Classic are handled here; the
 * driver never sees an address, a protocol or an AT command. The OBD2 lab stays the advanced, manual path.
 */
class ObdSetupActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = ObdSetupFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_setup_title

    companion object {
        @JvmStatic
        fun intent(context: Context): Intent = Intent(context, ObdSetupActivity::class.java)
    }
}

@SuppressLint("MissingPermission") // Every Bluetooth call is guarded by VoltSetup.has*Permission().
@Suppress("TooManyFunctions") // One screen, three steps: each step keeps its own small functions.
class ObdSetupFragment : Fragment() {
    private enum class Step { PLUG, FIND, CHECK }

    private val main = Handler(Looper.getMainLooper())
    private var step = Step.PLUG
    private val found = linkedMapOf<String, AdapterCandidate>()
    private var scanning = false
    private var chosen: AdapterCandidate? = null
    private var checkStartMs = 0L
    private var profile: ObdVehicleProfile? = null
    private var finished = false

    private lateinit var stepLabel: TextView
    private lateinit var title: TextView
    private lateinit var stepsBar: ProgressBar
    private lateinit var plug: View
    private lateinit var find: View
    private lateinit var check: View
    private lateinit var findStatus: TextView
    private lateinit var findProgress: ProgressBar
    private lateinit var devices: RadioGroup
    private lateinit var showAll: SwitchCompat
    private lateinit var findAction: Button
    private lateinit var findNext: Button
    private lateinit var checkIcon: TextView
    private lateinit var checkStatus: TextView
    private lateinit var checkHelp: TextView
    private lateinit var checkProgress: ProgressBar
    private lateinit var primary: Button
    private lateinit var secondary: Button

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { startSearch() }
    private val enableBluetooth =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { startSearch() }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val d = result.device
            val name = result.scanRecord?.deviceName ?: runCatching { d.name }.getOrNull()
            add(ObdDevicePicker.candidate(d, d.bondState == BluetoothDevice.BOND_BONDED, result.rssi, name))
        }

        override fun onScanFailed(errorCode: Int) {
            VoltSetup.obdLog.error("setup: BLE scan failed $errorCode")
        }
    }

    /** Bluetooth Classic discovery (unpaired SPP adapters) and pairing results. */
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val d = deviceOf(intent) ?: return
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> add(ObdDevicePicker.candidate(d, bonded = false))
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> onBondChanged(d)
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!isAdded || step != Step.CHECK || finished) return
            renderCheck()
            main.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_obd_setup, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        stepLabel = view.findViewById(R.id.volt_setup_step)
        title = view.findViewById(R.id.volt_setup_title)
        stepsBar = view.findViewById(R.id.volt_setup_progress_steps)
        plug = view.findViewById(R.id.volt_setup_plug)
        find = view.findViewById(R.id.volt_setup_find)
        check = view.findViewById(R.id.volt_setup_check)
        findStatus = view.findViewById(R.id.volt_setup_find_status)
        findProgress = view.findViewById(R.id.volt_setup_find_progress)
        devices = view.findViewById(R.id.volt_setup_devices)
        showAll = view.findViewById(R.id.volt_setup_show_all)
        findAction = view.findViewById(R.id.volt_setup_find_action)
        findNext = view.findViewById(R.id.volt_setup_find_next)
        checkIcon = view.findViewById(R.id.volt_setup_check_icon)
        checkStatus = view.findViewById(R.id.volt_setup_check_status)
        checkHelp = view.findViewById(R.id.volt_setup_check_help)
        checkProgress = view.findViewById(R.id.volt_setup_check_progress)
        primary = view.findViewById(R.id.volt_setup_check_primary)
        secondary = view.findViewById(R.id.volt_setup_check_secondary)
        view.findViewById<View>(R.id.volt_setup_plug_next).setOnClickListener { show(Step.FIND) }
        view.findViewById<View>(R.id.volt_setup_without_obd).setOnClickListener { withoutAdapter() }
        view.findViewById<View>(R.id.volt_setup_advanced).setOnClickListener {
            startActivity(VoltVehicleActivity.intent(requireContext(), VoltVehicleActivity.Section.OBD))
        }
        showAll.setOnCheckedChangeListener { _, _ -> renderDevices() }
        findNext.setOnClickListener { chosen?.let { c -> ObdDevicePicker.confirm(requireContext(), c) { connect(c) } } }
        show(Step.PLUG)
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND).apply {
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(requireContext(), receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        if (step == Step.FIND) startSearch()
        if (step == Step.CHECK) main.post(tick)
    }

    override fun onStop() {
        stopSearch()
        main.removeCallbacksAndMessages(null)
        runCatching { requireContext().unregisterReceiver(receiver) }
        super.onStop()
    }

    private fun show(next: Step) {
        step = next
        plug.visibility = if (next == Step.PLUG) View.VISIBLE else View.GONE
        find.visibility = if (next == Step.FIND) View.VISIBLE else View.GONE
        check.visibility = if (next == Step.CHECK) View.VISIBLE else View.GONE
        stepLabel.text = getString(R.string.volt_setup_step, next.ordinal + 1)
        stepsBar.progress = next.ordinal + 1
        title.setText(
            when (next) {
                Step.PLUG -> R.string.volt_setup_plug_title
                Step.FIND -> R.string.volt_setup_find_title
                Step.CHECK -> R.string.volt_setup_check_title
            },
        )
        when (next) {
            Step.PLUG -> Unit
            Step.FIND -> startSearch()
            Step.CHECK -> startCheck()
        }
    }

    private fun withoutAdapter() {
        val ctx = requireContext()
        if (VoltSetup.isObdEnabled(ctx)) VoltSetup.setObdEnabled(ctx, false)
        show(Step.CHECK)
        finish(icon = "✎", status = getString(R.string.volt_setup_without_obd_done))
    }

    // ---- Step 2: find ----

    private fun bluetooth(): BluetoothAdapter? =
        (requireContext().getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private fun startSearch() {
        if (!isAdded || step != Step.FIND) return
        val ctx = requireContext()
        val permissions = VoltSetup.scanPermissions() + VoltSetup.bluetoothPermissions()
        if (!VoltSetup.hasScanPermission(ctx) || !VoltSetup.hasBluetoothPermission(ctx)) {
            findStatus.setText(R.string.volt_setup_permission)
            findProgress.visibility = View.GONE
            val askedBefore = permissions.any { shouldShowRequestPermissionRationale(it) }
            findAction.setText(
                if (askedBefore) R.string.volt_setup_permission_grant else R.string.volt_setup_permission_settings,
            )
            findAction.setOnClickListener {
                if (askedBefore || !asked) {
                    asked = true
                    requestPermissions.launch(permissions.distinct().toTypedArray())
                } else {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)),
                    )
                }
            }
            if (!asked) {
                asked = true
                requestPermissions.launch(permissions.distinct().toTypedArray())
            }
            return
        }
        val adapter = bluetooth()
        if (adapter == null || !adapter.isEnabled) {
            findStatus.setText(R.string.volt_setup_bluetooth_off)
            findProgress.visibility = View.GONE
            findAction.setText(R.string.volt_setup_bluetooth_on)
            findAction.setOnClickListener { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
            return
        }
        adapter.bondedDevices.orEmpty().forEach {
            add(ObdDevicePicker.candidate(it, bonded = true))
        }
        if (!scanning) {
            scanning = true
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            runCatching { adapter.bluetoothLeScanner?.startScan(null, settings, scanCallback) }
            runCatching { adapter.startDiscovery() }
            VoltSetup.obdLog.event("setup: search started")
            main.postDelayed({ stopSearch() }, SEARCH_MS)
        }
        findAction.setText(R.string.volt_setup_search_again)
        findAction.setOnClickListener {
            stopSearch()
            found.clear()
            startSearch()
        }
        renderDevices()
    }

    private var asked = false

    private fun stopSearch() {
        if (!scanning) return
        scanning = false
        val ctx = context ?: return
        if (VoltSetup.hasScanPermission(ctx)) {
            runCatching { bluetooth()?.bluetoothLeScanner?.stopScan(scanCallback) }
            runCatching { bluetooth()?.cancelDiscovery() }
        }
        if (isAdded) renderDevices()
    }

    private fun add(candidate: AdapterCandidate) {
        val key = candidate.address.uppercase()
        val before = found[key]
        found[key] = if (before == null) {
            candidate
        } else {
            ObdSetup.rank(listOf(before, candidate), true).firstOrNull()
                ?: candidate
        }
        main.post { if (isAdded && step == Step.FIND) renderDevices() }
    }

    private fun renderDevices() {
        val ranked = ObdSetup.rank(found.values, showAll.isChecked)
        val remembered = VoltGarage.selected(requireContext())?.obdAdapter ?: VoltSetup.obdAddress(requireContext())
        if (chosen == null || ranked.none { it.address == chosen?.address }) {
            chosen = ObdSetup.preselect(ranked, remembered)
        }
        findProgress.visibility = if (scanning) View.VISIBLE else View.GONE
        findStatus.setText(
            when {
                ranked.isEmpty() && scanning -> R.string.volt_setup_searching
                ranked.isEmpty() -> R.string.volt_setup_none_found
                ranked.size == 1 -> R.string.volt_setup_found_one
                else -> R.string.volt_setup_found
            },
        )
        devices.setOnCheckedChangeListener(null)
        devices.removeAllViews()
        ranked.forEachIndexed { i, c ->
            devices.addView(
                RadioButton(requireContext()).apply {
                    id = i + 1
                    text = rowText(c, ranked)
                    tag = c
                    isChecked = c.address == chosen?.address
                    minHeight = (MIN_ROW_DP * resources.displayMetrics.density).roundToInt()
                },
            )
        }
        devices.setOnCheckedChangeListener { group, id ->
            VoltHaptics.toggle(group)
            chosen = group.findViewById<RadioButton>(id)?.tag as? AdapterCandidate
            findNext.isEnabled = chosen != null
        }
        findNext.isEnabled = chosen != null
    }

    private fun rowText(c: AdapterCandidate, all: List<AdapterCandidate>): String {
        val details = listOfNotNull(
            getString(R.string.volt_setup_likely).takeIf { c.likelyObd },
            getString(R.string.volt_obd_not_adapter_label).takeIf { c.notAdapter },
            getString(R.string.volt_setup_paired).takeIf { c.bonded },
            getString(R.string.volt_setup_needs_pairing).takeIf { c.needsPairing },
        )
        return ObdSetup.label(c, all) + if (details.isEmpty()) "" else "\n" + details.joinToString(" · ")
    }

    private fun connect(candidate: AdapterCandidate) {
        stopSearch()
        if (candidate.needsPairing) {
            findStatus.setText(R.string.volt_setup_pairing)
            findProgress.visibility = View.VISIBLE
            val device = runCatching { bluetooth()?.getRemoteDevice(candidate.address) }.getOrNull()
            if (device?.createBond() != true) findStatus.setText(R.string.volt_setup_pairing_failed)
            return
        }
        show(Step.CHECK)
    }

    private fun onBondChanged(device: BluetoothDevice) {
        val c = chosen ?: return
        if (!device.address.equals(c.address, true) || step != Step.FIND) return
        when (device.bondState) {
            BluetoothDevice.BOND_BONDED -> {
                chosen = c.copy(bonded = true)
                show(Step.CHECK)
            }

            BluetoothDevice.BOND_NONE -> {
                findProgress.visibility = View.GONE
                findStatus.setText(R.string.volt_setup_pairing_failed)
            }
        }
    }

    // ---- Step 3: check with the car ----

    /** The OBD2 profile of the active vehicle, associated now if only one fits its make and model. */
    private fun resolveProfile(ctx: Context): ObdVehicleProfile? {
        val vehicle = VoltGarage.selected(ctx) ?: return VoltSetup.selectedProfile(ctx)
        val match = ObdCompatibility.forVehicle(vehicle)
        val resolved = when (match) {
            is ObdMatch.Associated -> match.profile
            is ObdMatch.Candidates -> match.profiles.filter { it.second == ObdFit.MODEL }.singleOrNull()?.first
            ObdMatch.Standard -> StandardObd.PROFILE
            ObdMatch.Unsupported -> null
        }
        if (resolved != null && match !is ObdMatch.Associated) VoltSetup.saveProfile(ctx, resolved)
        return resolved
    }

    private fun startCheck() {
        val ctx = requireContext()
        val c = chosen ?: return
        finished = false
        checkStartMs = System.currentTimeMillis()
        profile = resolveProfile(ctx)
        if (!VoltSetup.isObdEnabled(ctx)) VoltSetup.setObdEnabled(ctx, true)
        if (VoltSetup.isSimulation(ctx)) VoltSetup.saveSimulation(ctx, false, VoltSetup.simulationScenario(ctx))
        VoltSetup.saveAdapter(ctx, c.address, c.name, VoltSetup.Transport.valueOf(c.transport.name))
        VoltSetup.obdLog.event("setup: adapter ${c.transport} likely=${c.likelyObd} bonded=${c.bonded}")
        VoltSetup.obdProvider?.wake("first connection assistant", byDriver = true)
        main.removeCallbacks(tick)
        main.post(tick)
    }

    private fun renderCheck() {
        val ctx = requireContext()
        val p = profile
        val obd = VoltSetup.obdProvider?.takeIf { p != null && it.profile.id == p.id }
        val since = checkStartMs
        val signal = if (p == StandardObd.PROFILE) Signal.FUEL_LEVEL else p?.navigationSoc
        val soc = obd?.readings?.get(signal)?.takeIf { it.timestampMs >= since }
        val verdict = ObdSetup.verdict(
            ObdSetup.Observation(
                state = obd?.connectionState,
                stats = obd?.stats,
                batteryRead = soc != null,
                anyVehicleAnswer = obd?.standardPidsKnown == true ||
                    obd?.readings?.values?.any { it.timestampMs >= since } == true,
                hasProfile = p != null,
                elapsedMs = System.currentTimeMillis() - since,
            ),
        )
        when (verdict) {
            ObdSetup.Verdict.WAITING -> waiting()
            ObdSetup.Verdict.SUCCESS -> success(ctx, p!!, soc!!.value)
            ObdSetup.Verdict.NO_PROFILE -> noProfile(ctx)
            else -> failure(verdict)
        }
    }

    private fun waiting() {
        checkIcon.text = "…"
        checkStatus.setText(R.string.volt_setup_checking)
        checkHelp.visibility = View.GONE
        checkProgress.visibility = View.VISIBLE
        primary.visibility = View.GONE
        secondary.visibility = View.GONE
    }

    private fun success(ctx: Context, p: ObdVehicleProfile, socPercent: Double) {
        val level = socPercent.roundToInt()
        val fuel = p == StandardObd.PROFILE
        val connected = getString(if (fuel) R.string.volt_a6_obd_success else R.string.volt_setup_success, level)
        checkIcon.text = "✓"
        checkProgress.visibility = View.GONE
        checkStatus.text = connected
        // Validated in the code, or already compared by the driver: nothing more to ask.
        val trusted = p.navigationSocConfidence?.validatedOnVehicle == true || VoltSetup.isApproved(ctx, p)
        if (trusted) {
            finish(icon = "✓", status = connected, help = R.string.volt_setup_ready)
            return
        }
        finished = true // the question stays on screen while the driver looks at the dashboard
        checkHelp.visibility = View.VISIBLE
        checkHelp.text = getString(if (fuel) R.string.volt_a6_obd_confirm else R.string.volt_setup_confirm_level, level)
        buttons(R.string.volt_setup_confirm_yes, R.string.volt_setup_confirm_no, {
            VoltSetup.setApproved(ctx, p, level, "first connection assistant")
            finish(icon = "✓", status = connected, help = R.string.volt_setup_ready)
        }, {
            finish(icon = "!", status = getString(R.string.volt_setup_confirm_no_done))
        })
    }

    private fun noProfile(ctx: Context) {
        finished = true
        checkIcon.text = "!"
        checkProgress.visibility = View.GONE
        val noVehicle = VoltGarage.selected(ctx) == null
        checkStatus.setText(if (noVehicle) R.string.volt_setup_no_vehicle else R.string.volt_setup_no_profile)
        checkHelp.visibility = View.GONE
        buttons(R.string.volt_setup_open_garage, R.string.volt_setup_finish, {
            startActivity(VoltGarageActivity.intent(ctx))
        }, { requireActivity().finish() })
    }

    private fun noLevel() =
        if (profile == StandardObd.PROFILE) R.string.volt_a6_obd_no_level else R.string.volt_setup_no_battery

    private fun failure(verdict: ObdSetup.Verdict) {
        finished = true
        checkIcon.text = "!"
        checkProgress.visibility = View.GONE
        checkStatus.setText(
            when (verdict) {
                ObdSetup.Verdict.CAR_ASLEEP -> R.string.volt_setup_asleep
                ObdSetup.Verdict.NO_BATTERY_DATA -> noLevel()
                ObdSetup.Verdict.ADAPTER_SILENT -> R.string.volt_setup_adapter_silent
                else -> R.string.volt_setup_unreachable
            },
        )
        checkHelp.visibility = View.GONE
        buttons(R.string.volt_setup_retry, R.string.volt_setup_other_adapter, { show(Step.CHECK) }, {
            found.clear()
            show(Step.FIND)
        })
    }

    private fun finish(icon: String, status: String, help: Int? = null) {
        finished = true
        checkIcon.text = icon
        checkStatus.text = status
        checkProgress.visibility = View.GONE
        checkHelp.visibility = if (help == null) View.GONE else View.VISIBLE
        help?.let { checkHelp.setText(it) }
        primary.visibility = View.VISIBLE
        primary.setText(R.string.volt_setup_finish)
        primary.setOnClickListener { requireActivity().finish() }
        secondary.visibility = View.GONE
    }

    private fun buttons(first: Int, second: Int, onFirst: () -> Unit, onSecond: () -> Unit) {
        primary.visibility = View.VISIBLE
        primary.setText(first)
        primary.setOnClickListener {
            VoltHaptics.confirm(it)
            onFirst()
        }
        secondary.visibility = View.VISIBLE
        secondary.setText(second)
        secondary.setOnClickListener { onSecond() }
    }

    private companion object {
        const val SEARCH_MS = 12_000L
        const val TICK_MS = 1_000L
        const val MIN_ROW_DP = 56

        @Suppress("DEPRECATION") // getParcelableExtra(String, Class) needs API 33.
        fun deviceOf(intent: Intent): BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
    }
}
