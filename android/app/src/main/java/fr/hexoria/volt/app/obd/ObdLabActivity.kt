package fr.hexoria.volt.app.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice.BOND_BONDED
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import app.organicmaps.BuildConfig
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltBatteryUi
import fr.hexoria.volt.app.VoltDevTools
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.obd.AdapterCandidate
import fr.hexoria.volt.ev.obd.DashboardNote
import fr.hexoria.volt.ev.obd.FieldRecord
import fr.hexoria.volt.ev.obd.ObdCompatibility
import fr.hexoria.volt.ev.obd.ObdFit
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdLogEntry
import fr.hexoria.volt.ev.obd.ObdProfiles
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.ObdSetup
import fr.hexoria.volt.ev.obd.ObdSupportLevel
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider
import fr.hexoria.volt.ev.obd.ObdVehicleProfile
import fr.hexoria.volt.ev.obd.PidConfidence
import fr.hexoria.volt.ev.obd.Signal
import fr.hexoria.volt.ev.obd.SignalStatus
import fr.hexoria.volt.ev.obd.SimulatedElm327
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Experimental OBD2 lab: adapter search (BLE and paired Classic), vehicle profile, live state, decoded and raw
 * values, simulator and anonymised log export. Meant for tests with the car parked; navigation does not need it.
 */
class ObdLabActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = ObdLabFragment::class.java

    override fun onSafeCreate(savedInstanceState: Bundle?) {
        // Development tool: never opened in a build that may reach testers (VoltDevTools).
        if (!VoltDevTools.enabled) {
            finish()
            return
        }
        super.onSafeCreate(savedInstanceState)
    }

    override fun getToolbarTitle(): Int = R.string.volt_obd_lab_title
}

@SuppressLint("MissingPermission") // Every Bluetooth call is guarded by VoltSetup.has*Permission().
class ObdLabFragment : Fragment() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var adapterInfo: TextView
    private lateinit var permissionButton: Button
    private lateinit var scanButton: Button
    private lateinit var devices: RadioGroup
    private lateinit var profileNote: TextView
    private lateinit var simulation: SwitchCompat
    private lateinit var scenario: Spinner
    private lateinit var status: TextView
    private lateinit var values: TextView
    private lateinit var navigation: TextView
    private lateinit var rawLog: TextView
    private lateinit var approveButton: Button
    private lateinit var revokeButton: Button

    private val found = linkedMapOf<String, AdapterCandidate>()
    private var scanning = false
    private lateinit var showAll: SwitchCompat

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { renderDevices() }

    private val refresh = object : Runnable {
        override fun run() {
            if (!isAdded) return
            renderLive()
            main.postDelayed(this, REFRESH_MS)
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val d = result.device
            val name = result.scanRecord?.deviceName ?: runCatching { d.name }.getOrNull()
            found[d.address] = ObdDevicePicker.candidate(d, d.bondState == BOND_BONDED, result.rssi, name)
            main.post { if (isAdded) renderDevices() }
        }

        override fun onScanFailed(errorCode: Int) {
            VoltSetup.obdLog.error("BLE scan failed: $errorCode")
            main.post { stopScan() }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val pad = dp(16)
        val content = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        content.addView(text(R.string.volt_obd_lab_warning, bold = true))
        content.addView(
            SwitchCompat(requireContext()).apply {
                setText(R.string.volt_obd_enabled)
                isChecked = VoltSetup.isObdEnabled(context)
                setOnCheckedChangeListener { _, on -> VoltSetup.setObdEnabled(context, on) }
            },
        )
        content.addView(text(R.string.volt_obd_enabled_hint, small = true))
        addProfileSection(content)
        addAdapterSection(content)
        addSimulatorSection(content)
        addLiveSection(content)
        return ScrollView(requireContext()).apply { addView(content) }
    }

    private fun addProfileSection(content: LinearLayout) {
        val ctx = requireContext()
        content.addView(header(R.string.volt_obd_lab_profile))
        val profileSpinner = Spinner(ctx)
        // Entry 0 is "choose": no profile is ever picked for the driver, a real car is queried only once they choose.
        profileSpinner.adapter = ArrayAdapter(
            ctx,
            android.R.layout.simple_spinner_dropdown_item,
            listOf(getString(R.string.volt_obd_lab_profile_choose)) + ObdProfiles.ALL.map(::profileLabel),
        )
        profileSpinner.setSelection(VoltSetup.selectedProfile(ctx)?.let { ObdProfiles.ALL.indexOf(it) + 1 } ?: 0)
        profileSpinner.onItemSelectedListener = selection { i ->
            val p = ObdProfiles.ALL.getOrNull(i - 1)
            if (p != null && p != VoltSetup.selectedProfile(ctx)) VoltSetup.saveProfile(ctx, p)
            renderProfile()
        }
        content.addView(profileSpinner)
        profileNote = text(null, small = true)
        content.addView(profileNote)
    }

    private fun addAdapterSection(content: LinearLayout) {
        val ctx = requireContext()
        content.addView(header(R.string.volt_obd_lab_adapter))
        adapterInfo = text(null)
        content.addView(adapterInfo)
        permissionButton = button(R.string.volt_allow_bluetooth) {
            requestPermissions.launch(VoltSetup.scanPermissions())
        }
        content.addView(permissionButton)
        scanButton = button(R.string.volt_obd_lab_scan) { if (scanning) stopScan() else startScan() }
        content.addView(scanButton)
        // Audio and wearable devices (the earbuds of 17/12/2026) and unknown names only appear when asked for.
        showAll = SwitchCompat(ctx).apply {
            setText(R.string.volt_setup_show_all)
            setOnCheckedChangeListener { _, _ -> renderDevices() }
        }
        content.addView(showAll)
        devices = RadioGroup(ctx)
        content.addView(devices)
        content.addView(
            button(R.string.volt_obd_lab_forget) {
                VoltSetup.saveAdapter(ctx, null, null, VoltSetup.Transport.SPP)
                renderDevices()
            },
        )
    }

    private fun addSimulatorSection(content: LinearLayout) {
        val ctx = requireContext()
        content.addView(header(R.string.volt_obd_lab_simulator))
        simulation = SwitchCompat(ctx).apply {
            setText(R.string.volt_obd_lab_simulator_switch)
            isChecked = VoltSetup.isSimulation(ctx)
            setOnCheckedChangeListener { _, on ->
                VoltSetup.saveSimulation(ctx, on, SimulatedElm327.Scenario.entries[scenario.selectedItemPosition])
                renderDevices()
            }
        }
        content.addView(simulation)
        scenario = Spinner(ctx).apply {
            adapter = ArrayAdapter(
                ctx,
                android.R.layout.simple_spinner_dropdown_item,
                resources.getStringArray(R.array.volt_obd_lab_scenarios).toList(),
            )
            setSelection(VoltSetup.simulationScenario(ctx).ordinal)
            onItemSelectedListener = selection { i ->
                if (VoltSetup.isSimulation(ctx)) {
                    VoltSetup.saveSimulation(ctx, true, SimulatedElm327.Scenario.entries[i])
                }
            }
        }
        content.addView(scenario)
    }

    private fun addLiveSection(content: LinearLayout) {
        content.addView(header(R.string.volt_obd_lab_state))
        status = text(null, mono = true)
        content.addView(status)
        content.addView(header(R.string.volt_obd_lab_values))
        values = text(null, mono = true)
        content.addView(values)
        content.addView(text(R.string.volt_obd_lab_confidence_legend, small = true))
        content.addView(header(R.string.volt_obd_lab_navigation))
        navigation = text(null)
        content.addView(navigation)
        approveButton = button(R.string.volt_obd_approve) { askApproval() }
        content.addView(approveButton)
        revokeButton = button(R.string.volt_obd_revoke) {
            val profile = VoltSetup.obdProvider?.profile ?: VoltSetup.selectedProfile(requireContext())
            if (profile != null) VoltSetup.setApproved(requireContext(), profile, null, "revoked in lab")
        }
        content.addView(revokeButton)
        content.addView(button(R.string.volt_manual_button) { VoltBatteryUi.askManualLevel(requireContext()) })
        // The driver asks: restarts polling even if it stopped for a sleeping car (a few probes, then stops again).
        content.addView(button(R.string.volt_obd_lab_read_now) { VoltSetup.obdProvider?.wake("read now in lab") })
        content.addView(button(R.string.volt_field_note) { askDashboardNote() })
        content.addView(
            button(R.string.volt_energy_lab_title) {
                startActivity(Intent(requireContext(), EnergyLabActivity::class.java))
            },
        )
        content.addView(button(R.string.volt_obd_export_readings) { exportReadings() })
        val actions = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(button(R.string.volt_obd_lab_export) { exportLog() })
        actions.addView(button(R.string.volt_obd_lab_clear) { VoltSetup.obdLog.clear() })
        content.addView(actions)
        content.addView(
            SwitchCompat(requireContext()).apply {
                setText(R.string.volt_obd_diagnostic)
                isChecked = VoltSetup.isDiagnosticJournal(context)
                setOnCheckedChangeListener { _, on -> VoltSetup.setDiagnosticJournal(context, on) }
            },
        )
        content.addView(button(R.string.volt_obd_diagnostic_export) { exportDiagnostic() })
        content.addView(header(R.string.volt_obd_lab_raw))
        rawLog = text(null, mono = true, small = true)
        content.addView(rawLog)
    }

    override fun onStart() {
        super.onStart()
        renderProfile()
        renderDevices()
        main.post(refresh)
    }

    override fun onStop() {
        main.removeCallbacks(refresh)
        stopScan()
        super.onStop()
    }

    // ---- Adapter search ----

    private fun bluetooth(): BluetoothAdapter? =
        requireContext().getSystemService(BluetoothManager::class.java)?.adapter

    private fun startScan() {
        val ctx = requireContext()
        if (!VoltSetup.hasScanPermission(ctx)) {
            requestPermissions.launch(VoltSetup.scanPermissions())
            return
        }
        val scanner = bluetooth()?.takeIf { it.isEnabled }?.bluetoothLeScanner
        if (scanner == null) {
            adapterInfo.setText(R.string.volt_obd_lab_bluetooth_off)
            return
        }
        found.clear()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        scanner.startScan(null, settings, scanCallback)
        scanning = true
        VoltSetup.obdLog.event("BLE scan started")
        main.postDelayed({ stopScan() }, SCAN_MS)
        renderDevices()
    }

    private fun stopScan() {
        if (!scanning) return
        scanning = false
        if (VoltSetup.hasScanPermission(requireContext())) {
            runCatching { bluetooth()?.bluetoothLeScanner?.stopScan(scanCallback) }
        }
        if (isAdded) renderDevices()
    }

    private fun renderDevices() {
        val ctx = requireContext()
        val canScan = VoltSetup.hasScanPermission(ctx)
        permissionButton.visibility = if (canScan) View.GONE else View.VISIBLE
        scanButton.setText(if (scanning) R.string.volt_obd_lab_scan_stop else R.string.volt_obd_lab_scan)
        scanButton.isEnabled = canScan
        adapterInfo.text = adapterText()
        val selected = VoltSetup.obdAddress(ctx)
        devices.setOnCheckedChangeListener(null)
        devices.removeAllViews()
        knownDevices().forEachIndexed { i, f -> devices.addView(deviceRow(i + 1, f, f.address == selected)) }
        devices.setOnCheckedChangeListener { group, id ->
            (group.findViewById<RadioButton>(id)?.tag as? AdapterCandidate)?.let { c ->
                ObdDevicePicker.confirm(requireContext(), c) { select(c) }
            }
        }
    }

    private fun adapterText(): String {
        val ctx = requireContext()
        val selected = VoltSetup.obdAddress(ctx)
        return when {
            VoltSetup.isSimulation(ctx) -> getString(R.string.volt_obd_lab_adapter_simulated)

            selected == null -> getString(R.string.volt_obd_lab_adapter_none)

            else -> getString(
                R.string.volt_obd_lab_adapter_selected,
                VoltSetup.obdName(ctx) ?: "?",
                ObdLog.shortAddress(selected),
                VoltSetup.transportType(ctx).name,
            )
        }
    }

    /**
     * Paired devices plus scan results, ranked by the assistant's rules ([ObdSetup.rank]): likely adapters only, or
     * every named device with "show all", audio and wearable devices last.
     */
    private fun knownDevices(): List<AdapterCandidate> {
        val list = mutableListOf<AdapterCandidate>()
        if (VoltSetup.hasBluetoothPermission(requireContext())) {
            bluetooth()?.bondedDevices.orEmpty().forEach { list += ObdDevicePicker.candidate(it, bonded = true) }
        }
        list += found.values
        val selected = VoltSetup.obdAddress(requireContext())
        val ranked = ObdSetup.rank(list, showAll.isChecked)
        // The adapter in use stays visible even when hidden by the filter, so it can be seen and replaced.
        val current = list.firstOrNull { it.address.equals(selected, true) }
            ?.takeIf { c -> ranked.none { it.address.equals(c.address, true) } }
        return ranked + listOfNotNull(current)
    }

    private fun deviceRow(id: Int, c: AdapterCandidate, checked: Boolean) = RadioButton(requireContext()).apply {
        val kind = if (c.transport == ObdSetup.Transport.BLE) "BLE" else getString(R.string.volt_obd_lab_paired)
        val rssi = c.rssi?.let { " · $it dBm" } ?: ""
        val hint = when {
            c.likelyObd -> " ★"
            c.notAdapter -> " · " + getString(R.string.volt_obd_not_adapter_label)
            else -> ""
        }
        this.id = id
        text = "${c.name ?: "?"}$hint\n$kind · ${ObdLog.shortAddress(c.address)}$rssi"
        tag = c
        isChecked = checked
    }

    private fun select(c: AdapterCandidate) {
        val ctx = requireContext()
        stopScan()
        if (VoltSetup.isSimulation(ctx)) simulation.isChecked = false // a real adapter replaces the simulator
        val transport = VoltSetup.Transport.valueOf(c.transport.name)
        VoltSetup.saveAdapter(ctx, c.address, c.name, transport)
        VoltSetup.obdLog.event(
            "adapter selected: ${c.name} $transport likely=${c.likelyObd} notAdapter=${c.notAdapter}",
        )
        renderDevices()
    }

    // ---- Live data ----

    private fun renderProfile() {
        val p = VoltSetup.selectedProfile(requireContext())
        if (p == null) {
            profileNote.setText(R.string.volt_obd_lab_profile_none)
            return
        }
        val socConf = p.navigationSocConfidence
        val usable = socConf == PidConfidence.CROSS_CHECKED || socConf == PidConfidence.VEHICLE_VALIDATED
        profileNote.text = listOfNotNull(
            p.generationNote,
            fitLine(p),
            getString(levelRes(ObdCompatibility.level(p))),
            getString(if (usable) R.string.volt_obd_lab_profile_nav_ok else R.string.volt_obd_lab_profile_nav_blocked),
            getString(R.string.volt_obd_lab_profile_no_energy).takeIf { p.energyProfile == null },
        ).joinToString("\n")
    }

    /** How the chosen profile fits the active vehicle: the same wording for every make. */
    private fun fitLine(p: ObdVehicleProfile): String? {
        val vehicle = VoltGarage.selected(requireContext())?.takeIf { it.powertrain.hasBattery } ?: return null
        val known = (vehicle.make != null && vehicle.model != null) || vehicle.catalogId == p.energyProfile?.id
        val res = when (ObdCompatibility.fit(p, vehicle)) {
            ObdFit.MODEL -> R.string.volt_obd_lab_fit_model
            ObdFit.PARTIAL -> R.string.volt_obd_lab_fit_partial
            ObdFit.NONE -> if (known) R.string.volt_obd_lab_fit_none else R.string.volt_obd_lab_fit_unknown
        }
        return getString(res, vehicle.name)
    }

    private fun levelRes(level: ObdSupportLevel): Int = when (level) {
        ObdSupportLevel.PHYSICALLY_TESTED -> R.string.volt_obd_lab_level_tested
        ObdSupportLevel.SIMULATED -> R.string.volt_obd_lab_level_simulated
        else -> R.string.volt_obd_lab_level_theoretical
    }

    /** Signals this car does not provide, or answers wrongly: a partially compatible car shows what it has. */
    private fun availabilityLines(obd: ObdVehicleDataProvider): List<String> {
        val statuses = obd.availability.of(obd.profile)
        fun names(status: SignalStatus) = statuses.filterValues { it == status }.keys.joinToString(", ") { label(it) }
        return listOfNotNull(
            names(SignalStatus.ABSENT).takeIf { it.isNotEmpty() }?.let { getString(R.string.volt_obd_lab_absent, it) },
            names(SignalStatus.IMPLAUSIBLE).takeIf { it.isNotEmpty() }
                ?.let { getString(R.string.volt_obd_lab_implausible, it) },
        )
    }

    private fun renderLive() {
        val obd = VoltSetup.obdProvider
        val now = System.currentTimeMillis()
        status.text = statusLines(obd, now).joinToString("\n")
        renderRest(obd, now)
    }

    private fun statusLines(obd: ObdVehicleDataProvider?, now: Long): List<String> {
        val lines = mutableListOf<String>()
        lines += getString(stateRes(obd?.connectionState))
        if (!VoltSetup.isObdEnabled(requireContext())) lines += getString(R.string.volt_obd_disabled)
        when (obd?.dormancy) {
            ObdVehicleDataProvider.Dormancy.VEHICLE_ASLEEP -> lines += getString(R.string.volt_obd_stopped_asleep)
            ObdVehicleDataProvider.Dormancy.LINK_UNAVAILABLE -> lines += getString(R.string.volt_obd_stopped_link)
            null -> Unit
        }
        if (obd != null) {
            val s = obd.stats
            lines += obd.transportDescription
            lines += getString(
                R.string.volt_obd_lab_link_times,
                s.linkUpSinceMs?.let { VoltBatteryUi.age(requireContext(), now - it) } ?: "—",
                s.lastValidMs?.let { VoltBatteryUi.age(requireContext(), now - it) } ?: "—",
            )
            lines += getString(R.string.volt_obd_lab_adapter_version, s.adapterVersion ?: "?", s.adapterVoltage ?: "?")
            lines += getString(
                R.string.volt_obd_lab_counters,
                s.exchanges,
                s.validAnswers,
                s.noData,
                s.invalidAnswers,
                s.timeouts,
                s.reconnections,
            )
            s.lastError?.let { lines += getString(R.string.volt_obd_lab_last_error, it) }
        }
        return lines
    }

    private fun renderApproval(obd: ObdVehicleDataProvider?, now: Long) {
        val ctx = requireContext()
        val profile = obd?.profile ?: VoltSetup.selectedProfile(ctx)
        val saved = profile?.let { VoltSetup.approval(ctx, it) }
        val approved = profile != null && VoltSetup.isApproved(ctx, profile)
        val approval = when {
            approved && saved != null -> getString(
                R.string.volt_obd_approved_since,
                DATE_FORMAT.format(Date(saved.approvedAtMs)),
                saved.comparisonsSoc.joinToString(" · ") { "$it %" },
            )

            saved != null -> getString(R.string.volt_obd_approval_outdated)

            else -> getString(R.string.volt_obd_not_approved)
        }
        navigation.text = (VoltBatteryUi.provenanceLines(ctx, now) + approval).joinToString("\n")
        val measured = obd != null && VoltSetup.simulator == null
        approveButton.visibility = if (measured) View.VISIBLE else View.GONE
        approveButton.setText(if (approved) R.string.volt_obd_add_comparison else R.string.volt_obd_approve)
        revokeButton.visibility = if (approved) View.VISIBLE else View.GONE
    }

    private fun renderRest(obd: ObdVehicleDataProvider?, now: Long) {
        values.text = obd?.let { (listOf(renderReadings(it.readings, now)) + availabilityLines(it)).joinToString("\n") }
            ?: getString(R.string.volt_obd_lab_no_values)

        renderApproval(obd, now)

        val entries = VoltSetup.obdLog.snapshot().takeLast(RAW_LINES)
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
        rawLog.text = entries.asReversed().joinToString("\n") { e ->
            val raw = e.raw?.replace("\r", "⏎")?.trim('⏎')
            when (e.kind) {
                ObdLogEntry.Kind.EXCHANGE -> "${fmt.format(
                    Date(e.timestampMs),
                )} > ${e.command}  < $raw  ${e.detail.orEmpty()}"

                else -> "${fmt.format(Date(e.timestampMs))} ${e.kind}: ${e.command.orEmpty()} ${e.detail.orEmpty()}"
            }
        }
    }

    private fun renderReadings(readings: Map<Signal, ObdReading>, now: Long): String {
        if (readings.isEmpty()) return getString(R.string.volt_obd_lab_no_values)
        val lines = Signal.entries.mapNotNull { s ->
            val r = readings[s] ?: return@mapNotNull null
            val origin = if (r.origin == DataOrigin.SIMULATED) "SIM" else getString(R.string.volt_obd_lab_measured)
            String.format(
                Locale.ROOT,
                "%-16s %8.2f %-3s %s · %s · %ds",
                label(s),
                r.value,
                s.unit,
                origin,
                confidenceLabel(r.confidence),
                (now - r.timestampMs) / MS_PER_S,
            )
        }.toMutableList()
        val u = readings[Signal.PACK_VOLTAGE]
        val i = readings[Signal.PACK_CURRENT]
        if (u != null && i != null) {
            lines += String.format(
                Locale.ROOT,
                "%-16s %8.2f kW  %s",
                getString(R.string.volt_obd_lab_power),
                u.value * i.value / 1000,
                getString(R.string.volt_obd_lab_power_note),
            )
        }
        val e = readings[Signal.AVAILABLE_ENERGY]
        val soc = readings[Signal.SOC_DISPLAY]
        if (e != null && soc != null && soc.value > MIN_SOC_FOR_CAPACITY) {
            lines += String.format(
                Locale.ROOT,
                "%-16s %8.1f kWh %s",
                getString(R.string.volt_obd_lab_capacity),
                e.value / (soc.value / 100),
                getString(R.string.volt_obd_lab_capacity_note),
            )
        }
        return lines.joinToString("\n")
    }

    private fun label(s: Signal): String = getString(
        when (s) {
            Signal.SOC_DISPLAY -> R.string.volt_obd_signal_soc_display
            Signal.SOC_BMS -> R.string.volt_obd_signal_soc_bms
            Signal.SOH -> R.string.volt_obd_signal_soh
            Signal.PACK_VOLTAGE -> R.string.volt_obd_signal_voltage
            Signal.PACK_CURRENT -> R.string.volt_obd_signal_current
            Signal.BATTERY_TEMP_AVG -> R.string.volt_obd_signal_temp_avg
            Signal.BATTERY_TEMP_MIN -> R.string.volt_obd_signal_temp_min
            Signal.BATTERY_TEMP_MAX -> R.string.volt_obd_signal_temp_max
            Signal.AVAILABLE_ENERGY -> R.string.volt_obd_signal_energy
        },
    )

    private fun confidenceLabel(c: PidConfidence): String = getString(
        when (c) {
            PidConfidence.VEHICLE_VALIDATED -> R.string.volt_obd_conf_validated
            PidConfidence.CROSS_CHECKED -> R.string.volt_obd_conf_cross_checked
            PidConfidence.SINGLE_SOURCE -> R.string.volt_obd_conf_single
            PidConfidence.ASSUMED -> R.string.volt_obd_conf_assumed
        },
    )

    private fun stateRes(state: ConnectionState?): Int = when (state) {
        null -> R.string.volt_state_no_source
        ConnectionState.DISCONNECTED -> R.string.volt_state_disconnected
        ConnectionState.CONNECTING -> R.string.volt_state_connecting
        ConnectionState.CONNECTED -> R.string.volt_state_connected
        ConnectionState.VEHICLE_ASLEEP -> R.string.volt_state_asleep
    }

    // ---- Export ----

    /** Approval needs a fresh measured battery level and the driver's comparison with the dashboard. */
    private fun askApproval() {
        val ctx = requireContext()
        val obd = VoltSetup.obdProvider ?: return
        val profile = obd.profile
        val soc = obd.readings[profile.navigationSoc]
        if (soc == null || System.currentTimeMillis() - soc.timestampMs > APPROVAL_MAX_AGE_MS) {
            MaterialAlertDialogBuilder(ctx).setMessage(R.string.volt_obd_approve_need_reading)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val value = soc.value.roundToInt()
        val warning = if (soc.confidence ==
            PidConfidence.ASSUMED
        ) {
            "\n\n" + getString(R.string.volt_obd_approve_assumed)
        } else {
            ""
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_obd_approve)
            .setMessage(getString(R.string.volt_obd_approve_question, value) + warning)
            .setPositiveButton(R.string.volt_obd_approve_yes) { _, _ ->
                VoltSetup.setApproved(ctx, profile, value, "obd=${"%.1f".format(Locale.ROOT, soc.value)} % confirmed")
            }
            .setNegativeButton(R.string.volt_obd_approve_no) { _, _ ->
                VoltSetup.obdLog.event("driver says dashboard differs from obd=${soc.value}")
            }
            .show()
    }

    private fun exportReadings() {
        val ctx = requireContext()
        val files = VoltSetup.readingsStore(ctx).files()
        if (files.isEmpty()) {
            MaterialAlertDialogBuilder(ctx).setMessage(R.string.volt_obd_export_none)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val uris = ArrayList(files.map { FileProvider.getUriForFile(ctx, ctx.packageName + ".provider", it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("text/csv")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.volt_obd_export_readings)))
    }

    private fun exportLog() {
        val ctx = requireContext()
        val obd = VoltSetup.obdProvider
        val header = listOf(
            "app ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "android ${Build.VERSION.SDK_INT} ${Build.MANUFACTURER} ${Build.MODEL}",
            "profile ${VoltSetup.profile(ctx).id}",
            "simulation ${VoltSetup.isSimulation(ctx)} ${VoltSetup.simulationScenario(ctx)}",
            "transport ${obd?.transportDescription ?: "none"}",
            "stats ${obd?.stats}",
        ) + obd?.linkQuality?.summary()?.lines().orEmpty() + listOf(
            "exported ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date())}",
        )
        val dir = File(ctx.cacheDir, "obd").apply { mkdirs() }
        val file = File(dir, "voltnav-obd-${System.currentTimeMillis() / MS_PER_S}.txt")
        file.writeText(VoltSetup.obdLog.export(header))
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".provider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.volt_obd_lab_export)))
    }

    /** No profile is checked on a car yet: each says so, none reads as officially compatible. */
    private fun profileLabel(p: ObdVehicleProfile): String {
        val validated = p.navigationSocConfidence?.validatedOnVehicle == true
        return if (validated) p.displayName else getString(R.string.volt_obd_profile_experimental, p.displayName)
    }

    private fun exportDiagnostic() {
        val ctx = requireContext()
        val files = VoltSetup.diagnosticJournal(ctx).files()
        if (files.isEmpty()) {
            MaterialAlertDialogBuilder(ctx).setMessage(R.string.volt_obd_export_none)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        val uris = ArrayList(files.map { FileProvider.getUriForFile(ctx, ctx.packageName + ".provider", it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("text/plain")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.volt_obd_diagnostic_export)))
    }

    /**
     * Road tests (Alpha 4): the driver types what the car's dashboard shows; one CSV line keeps it next to every
     * OBD2 value and VoltNav's range of that moment. Exported with the readings.
     */
    private fun askDashboardNote() {
        val ctx = requireContext()
        fun field(hint: Int) = android.widget.EditText(ctx).apply {
            setHint(hint)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL or
                android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
        }
        val soc = field(R.string.volt_field_note_soc)
        val range = field(R.string.volt_field_note_range)
        val temp = field(R.string.volt_field_note_temp)
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(text(R.string.volt_field_note_hint, small = true))
            addView(soc)
            addView(range)
            addView(temp)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_field_note)
            .setView(box)
            .setPositiveButton(R.string.volt_field_note_save) { _, _ ->
                fun value(e: android.widget.EditText) = e.text.toString().replace(',', '.').toDoubleOrNull()
                saveDashboardNote(DashboardNote(System.currentTimeMillis(), value(soc), value(range), value(temp)))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun saveDashboardNote(note: DashboardNote) {
        val ctx = requireContext()
        val obd = VoltSetup.obdProvider
        val row = FieldRecord.row(
            note,
            obd?.readings.orEmpty(),
            fr.hexoria.volt.ev.VoltVehicle.snapshot().range,
            VoltSetup.energyCheckResult(),
            obd?.energyCheck?.levels.orEmpty(),
        )
        val file = File(File(ctx.filesDir, "obd").apply { mkdirs() }, FieldRecord.FILE_NAME)
        if (!file.exists()) file.writeText(FieldRecord.HEADER + "\n")
        file.appendText(row + "\n")
        VoltSetup.obdLog.event("dashboard note saved")
        android.widget.Toast.makeText(ctx, R.string.volt_field_note_saved, android.widget.Toast.LENGTH_SHORT).show()
    }

    // ---- Small view helpers ----

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun header(res: Int) = TextView(requireContext()).apply {
        setText(res)
        setTextAppearance(android.R.style.TextAppearance_Medium)
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(20), 0, dp(4))
    }

    private fun text(res: Int?, bold: Boolean = false, mono: Boolean = false, small: Boolean = false) =
        TextView(requireContext()).apply {
            res?.let { setText(it) }
            setTextAppearance(if (small) android.R.style.TextAppearance_Small else android.R.style.TextAppearance)
            if (mono) typeface = Typeface.MONOSPACE
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setTextIsSelectable(mono)
        }

    private fun button(res: Int, onClick: () -> Unit) = Button(requireContext()).apply {
        setText(res)
        setOnClickListener { onClick() }
    }

    private fun selection(onSelect: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = onSelect(position)

        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
    }

    private companion object {
        const val REFRESH_MS = 1_000L
        const val SCAN_MS = 12_000L
        const val RAW_LINES = 60
        const val MS_PER_S = 1000
        const val MIN_SOC_FOR_CAPACITY = 20.0
        const val APPROVAL_MAX_AGE_MS = 30_000L
        val DATE_FORMAT = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    }
}
