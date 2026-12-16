package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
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
import app.organicmaps.base.BaseToolbarActivity
import fr.hexoria.volt.app.obd.ObdLabActivity
import fr.hexoria.volt.app.ui.VoltHaptics
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.IrvePackUpdater
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import kotlin.math.roundToInt

/**
 * VoltNav vehicle screens opened from the settings hub: Electric vehicle (live battery, data source),
 * OBD2 adapter (choice of the paired adapter) and Charging (station database update).
 */
class VoltVehicleActivity : BaseToolbarActivity() {
    enum class Section(val title: Int) {
        VEHICLE(R.string.volt_vehicle_title),
        OBD(R.string.volt_obd_title),
        CHARGING(R.string.volt_charging_title),
    }

    private val section: Section
        get() = (intent.getStringExtra(EXTRA_SECTION) ?: "").let { name ->
            Section.entries.firstOrNull { it.name == name } ?: Section.VEHICLE
        }

    override fun getFragmentClass(): Class<out Fragment> = when (section) {
        Section.VEHICLE -> VoltVehicleFragment::class.java
        Section.OBD -> VoltObdFragment::class.java
        Section.CHARGING -> VoltChargingFragment::class.java
    }

    override fun getToolbarTitle(): Int = section.title

    companion object {
        private const val EXTRA_SECTION = "volt_section"

        @JvmStatic
        fun intent(context: Context, section: Section): Intent =
            Intent(context, VoltVehicleActivity::class.java).putExtra(EXTRA_SECTION, section.name)
    }
}

internal fun stateText(state: ConnectionState?): Int = when (state) {
    null -> R.string.volt_state_no_source
    ConnectionState.DISCONNECTED -> R.string.volt_state_disconnected
    ConnectionState.CONNECTING -> R.string.volt_state_connecting
    ConnectionState.CONNECTED -> R.string.volt_state_connected
    ConnectionState.VEHICLE_ASLEEP -> R.string.volt_state_asleep
}

/** Live battery card and data source. Shows nothing it does not measure: no data means "No data". */
class VoltVehicleFragment : Fragment() {
    private lateinit var state: TextView
    private lateinit var soc: TextView
    private lateinit var socBar: ProgressBar
    private lateinit var origin: TextView
    private lateinit var range: TextView
    private lateinit var source: TextView
    private lateinit var obdSummary: TextView
    private lateinit var simulation: SwitchCompat
    private lateinit var charge: android.widget.Button
    private val main = Handler(Looper.getMainLooper())
    private val listener = VehicleDataProvider.Listener { _, _ -> main.post { if (isAdded) render() } }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_vehicle, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        state = view.findViewById(R.id.volt_state)
        soc = view.findViewById(R.id.volt_soc)
        socBar = view.findViewById(R.id.volt_soc_bar)
        origin = view.findViewById(R.id.volt_soc_origin)
        range = view.findViewById(R.id.volt_range)
        source = view.findViewById(R.id.volt_source)
        obdSummary = view.findViewById(R.id.volt_obd_summary)
        simulation = view.findViewById(R.id.volt_simulation)
        view.findViewById<View>(R.id.volt_open_obd).setOnClickListener {
            startActivity(VoltVehicleActivity.intent(requireContext(), VoltVehicleActivity.Section.OBD))
        }
        view.findViewById<View>(R.id.volt_manual_level).setOnClickListener {
            VoltBatteryUi.askManualLevel(requireContext()) { if (isAdded) render() }
        }
        charge = view.findViewById(R.id.volt_start_charge)
        charge.setOnClickListener { startActivity(VoltChargeActivity.intent(requireContext())) }
        simulation.isChecked = VoltSetup.isSimulation(requireContext())
        simulation.setOnCheckedChangeListener { button, checked ->
            VoltHaptics.toggle(button)
            VoltVehicle.provider?.removeListener(listener)
            VoltSetup.save(requireContext(), VoltSetup.obdAddress(requireContext()), checked)
            VoltVehicle.provider?.addListener(listener)
            render()
        }
    }

    override fun onStart() {
        super.onStart()
        VoltVehicle.provider?.addListener(listener)
        render()
    }

    override fun onStop() {
        VoltVehicle.provider?.removeListener(listener)
        super.onStop()
    }

    /** Charging is offered for an electric car only (no garage = the historical electric profile). */
    private fun renderCharge(ctx: Context) {
        val electric = VoltGarage.selected(ctx)?.let { it.battery != null } ?: true
        charge.visibility = if (electric) View.VISIBLE else View.GONE
        charge.setText(
            if (VoltChargeStore.active(ctx) !=
                null
            ) {
                R.string.volt_vehicle_charge_running
            } else {
                R.string.volt_vehicle_charge
            },
        )
    }

    private fun render() {
        val ctx = requireContext()
        renderCharge(ctx)
        state.setText(stateText(VoltSetup.obdProvider?.connectionState))
        // One read (PR #9): percentage, colour and range all come from the same reading.
        val telemetry = VoltVehicle.snapshot()
        val battery = telemetry.battery
        if (battery == null) {
            soc.setText(R.string.volt_vehicle_no_data)
            socBar.progress = 0
        } else {
            soc.text = getString(R.string.volt_percent, battery.socPercent.roundToInt())
            socBar.progress = battery.socPercent.roundToInt()
        }
        // Source, age and navigation use come from the shared wording of the OBD2 lab (PR #9).
        val voltage = battery?.packVoltageV?.let { " · ${it.roundToInt()} V" } ?: ""
        val lines = VoltBatteryUi.provenanceLines(ctx)
        val withVoltage = lines.mapIndexed { i, line -> if (i == 0) line + voltage else line }
        origin.text = withVoltage.joinToString("\n")
        val notMeasured = battery != null && !telemetry.measured
        origin.setTextColor(
            ContextCompat.getColor(ctx, if (notMeasured) R.color.volt_warning else R.color.volt_on_surface_secondary),
        )
        range.text = telemetry.rangeKm?.let { getString(R.string.volt_range_short, it.roundToInt()) }
            ?: getString(R.string.volt_vehicle_no_data)
        val address = VoltSetup.obdAddress(ctx)
        source.setText(
            when {
                VoltSetup.isSimulation(ctx) -> R.string.volt_vehicle_source_simulation
                address != null -> R.string.volt_vehicle_source_obd
                VoltSetup.manual.lastBattery != null -> R.string.volt_vehicle_source_manual
                else -> R.string.volt_vehicle_source_none
            },
        )
        obdSummary.text = address ?: getString(R.string.volt_vehicle_configure_obd)
    }
}

/** Choice of the paired OBD2 adapter. Pairing itself stays in the Android Bluetooth settings. */
class VoltObdFragment : Fragment() {
    private lateinit var state: TextView
    private lateinit var permission: View
    private lateinit var devices: RadioGroup
    private lateinit var nonePaired: View
    private lateinit var pairedHeader: View
    private lateinit var pairedCard: View
    private val main = Handler(Looper.getMainLooper())
    private val listener = VehicleDataProvider.Listener { _, _ -> main.post { if (isAdded) renderState() } }
    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { renderDevices() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_obd, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        state = view.findViewById(R.id.volt_state)
        permission = view.findViewById(R.id.volt_permission)
        devices = view.findViewById(R.id.volt_devices)
        nonePaired = view.findViewById(R.id.volt_none_paired)
        pairedHeader = view.findViewById(R.id.volt_paired_header)
        pairedCard = view.findViewById(R.id.volt_paired_card)
        view.findViewById<Button>(R.id.volt_permission_button).setOnClickListener {
            requestPermission.launch(VoltSetup.bluetoothPermissions())
        }
        view.findViewById<Button>(R.id.volt_open_obd_lab).setOnClickListener {
            startActivity(Intent(requireContext(), ObdLabActivity::class.java))
        }
        view.findViewById<Button>(R.id.volt_bluetooth_settings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }
    }

    override fun onStart() {
        super.onStart()
        VoltVehicle.provider?.addListener(listener)
        renderDevices()
        renderState()
    }

    override fun onStop() {
        VoltVehicle.provider?.removeListener(listener)
        super.onStop()
    }

    private fun renderState() {
        state.setText(stateText(VoltSetup.obdProvider?.connectionState))
    }

    private fun select(address: String?) {
        val ctx = requireContext()
        VoltVehicle.provider?.removeListener(listener)
        VoltSetup.save(ctx, address, VoltSetup.isSimulation(ctx))
        VoltVehicle.provider?.addListener(listener)
        renderState()
    }

    @SuppressLint("MissingPermission") // Guarded by hasBluetoothPermission().
    private fun renderDevices() {
        val ctx = requireContext()
        val granted = VoltSetup.hasBluetoothPermission(ctx)
        permission.visibility = if (granted) View.GONE else View.VISIBLE
        pairedHeader.visibility = if (granted) View.VISIBLE else View.GONE
        pairedCard.visibility = if (granted) View.VISIBLE else View.GONE
        devices.setOnCheckedChangeListener(null)
        devices.removeAllViews()
        if (!granted) return
        val bonded = BluetoothAdapter.getDefaultAdapter()?.bondedDevices.orEmpty()
        nonePaired.visibility = if (bonded.isEmpty()) View.VISIBLE else View.GONE
        val selected = VoltSetup.obdAddress(ctx)
        val inflater = LayoutInflater.from(ctx)
        bonded.sortedBy { it.name ?: it.address }.forEachIndexed { i, device ->
            devices.addView(
                deviceRow(inflater, i + 1, "${device.name ?: "?"}\n${device.address}", device.address, selected),
            )
        }
        if (bonded.isNotEmpty()) {
            devices.addView(
                deviceRow(inflater, bonded.size + 1, getString(R.string.volt_obd_disconnect), null, selected),
            )
        }
        devices.setOnCheckedChangeListener { group, id ->
            VoltHaptics.toggle(group)
            select(group.findViewById<RadioButton>(id)?.tag as? String)
        }
    }

    private fun deviceRow(
        inflater: LayoutInflater,
        id: Int,
        label: String,
        address: String?,
        selected: String?,
    ): RadioButton = (inflater.inflate(R.layout.volt_item_radio, devices, false) as RadioButton).apply {
        this.id = id
        text = label
        tag = address
        isChecked = address == selected
    }
}

/** Charging station database: size, date, update with progress, and the limits of the data. */
class VoltChargingFragment : Fragment() {
    private lateinit var count: TextView
    private lateinit var date: TextView
    private lateinit var progressText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var update: Button
    private lateinit var cancel: Button
    private lateinit var hint: View
    private lateinit var attribution: TextView
    private val stationsListener = IrvePackStore.Listener { if (isAdded) render(it) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_charging, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        count = view.findViewById(R.id.volt_count)
        date = view.findViewById(R.id.volt_date)
        progressText = view.findViewById(R.id.volt_progress_text)
        progress = view.findViewById(R.id.volt_progress)
        update = view.findViewById(R.id.volt_update)
        cancel = view.findViewById(R.id.volt_cancel)
        hint = view.findViewById(R.id.volt_update_hint)
        attribution = view.findViewById(R.id.volt_attribution)
        update.setOnClickListener {
            VoltHaptics.confirm(it)
            IrvePackStore.update(requireContext())
        }
        cancel.setOnClickListener { IrvePackStore.cancel() }
    }

    override fun onStart() {
        super.onStart()
        IrvePackStore.addListener(stationsListener)
    }

    override fun onStop() {
        IrvePackStore.removeListener(stationsListener)
        super.onStop()
    }

    private fun render(state: IrvePackStore.State) {
        count.text = getString(R.string.volt_charging_count, VoltRouteCharging.stationCount)
        val packDate = VoltRouteCharging.packDate
        date.text = packDate?.let { getString(R.string.volt_charging_date, it) }
            ?: getString(R.string.volt_charging_date_unknown)
        attribution.text = packDate?.let { getString(R.string.volt_stations_attribution, it) }
            ?: getString(R.string.volt_stations_attribution_undated)
        val message = when {
            state.running -> progressText(state)
            state.lastCancelled -> getString(R.string.volt_stations_cancelled)
            state.lastError != null -> getString(R.string.volt_stations_failed, state.lastError)
            else -> null
        }
        progressText.text = message
        progressText.visibility = if (message == null) View.GONE else View.VISIBLE
        renderProgress(state)
        update.visibility = if (state.running) View.GONE else View.VISIBLE
        hint.visibility = update.visibility
        cancel.visibility = if (state.running) View.VISIBLE else View.GONE
    }

    private fun renderProgress(state: IrvePackStore.State) {
        progress.visibility = if (state.running) View.VISIBLE else View.GONE
        val total = state.totalBytes
        progress.isIndeterminate = state.phase != IrvePackUpdater.Phase.DOWNLOADING || total == null || total <= 0
        if (!progress.isIndeterminate && total != null) {
            progress.progress = (state.bytesRead * PROGRESS_MAX / total).toInt()
        }
    }

    private fun progressText(state: IrvePackStore.State): String {
        val readMb = (state.bytesRead / BYTES_PER_MB).toInt()
        return when (state.phase) {
            IrvePackUpdater.Phase.CHECKING -> getString(R.string.volt_stations_checking)

            IrvePackUpdater.Phase.INSTALLING -> getString(R.string.volt_stations_installing)

            else -> state.totalBytes?.let {
                getString(R.string.volt_stations_progress, readMb, (it / BYTES_PER_MB).toInt())
            } ?: getString(R.string.volt_stations_progress_unknown, readMb)
        }
    }
}

private const val BYTES_PER_MB = 1024.0 * 1024.0
private const val PROGRESS_MAX = 1000
