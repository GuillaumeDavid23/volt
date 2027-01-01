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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.obd.ObdDevicePicker
import fr.hexoria.volt.app.obd.ObdLabActivity
import fr.hexoria.volt.app.obd.ObdStatusUi
import fr.hexoria.volt.app.ui.VoltFuelLevel
import fr.hexoria.volt.app.ui.VoltHaptics
import fr.hexoria.volt.app.ui.VoltPlugInTank
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.IrvePackUpdater
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.obd.AdapterCandidate
import fr.hexoria.volt.ev.obd.EnergyCheck
import fr.hexoria.volt.ev.obd.ObdLinkState
import fr.hexoria.volt.ev.obd.ObdLog
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider
import fr.hexoria.volt.ev.range.ConsumptionBasis
import fr.hexoria.volt.ev.range.EnergyBasis
import fr.hexoria.volt.ev.range.RangeEstimate
import fr.hexoria.volt.ev.range.RangeEstimator
import fr.hexoria.volt.ev.ui.LevelState
import kotlin.math.roundToInt

/**
 * VoltNav vehicle screens opened from the settings hub: Electric vehicle (live battery, data source),
 * OBD2 adapter (choice of the paired adapter) and Charging (station database update).
 */
class VoltVehicleActivity : VoltToolbarActivity() {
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

    override fun getToolbarTitle(): Int {
        val fuelOnly = VoltGarage.selected(this)?.powertrain?.hasBattery == false
        return if (section == Section.VEHICLE && fuelOnly) R.string.volt_a6_vehicle_title else section.title
    }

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

/**
 * Dashboard of the selected vehicle (Alpha 4): connection, level, VoltNav's range, energy left, and the battery health
 * and temperature only once their decoding is validated. No address, no technical wording; actions appear only when
 * nothing is read automatically. The labs and the simulator are under Advanced settings, in debug builds only.
 */
class VoltVehicleFragment : Fragment() {
    private lateinit var vehicle: TextView
    private lateinit var state: TextView
    private lateinit var soc: TextView
    private lateinit var socBar: ProgressBar
    private lateinit var origin: TextView
    private lateinit var rangeTile: Tile
    private lateinit var energyTile: Tile
    private lateinit var sohTile: Tile
    private lateinit var tempTile: Tile
    private lateinit var batteryTiles: View
    private lateinit var note: TextView
    private lateinit var explain: View
    private lateinit var obdTitle: TextView
    private lateinit var obdSummary: TextView
    private lateinit var reconnectRow: View
    private lateinit var manageRow: View
    private lateinit var simulation: SwitchCompat
    private lateinit var manual: View
    private lateinit var charge: android.widget.Button
    private val main = Handler(Looper.getMainLooper())
    private val listener = VehicleDataProvider.Listener { _, _ -> main.post { if (isAdded) render() } }
    private val tick = object : Runnable {
        override fun run() {
            if (!isAdded) return
            render() // ages and staleness move on even without a new reading
            main.postDelayed(this, TICK_MS)
        }
    }

    private class Tile(root: View) {
        val root = root
        val label: TextView = root.findViewById(R.id.volt_tile_label)
        val value: TextView = root.findViewById(R.id.volt_tile_value)
        val sub: TextView = root.findViewById(R.id.volt_tile_sub)

        fun show(labelText: String, valueText: String, subText: String?) {
            root.visibility = View.VISIBLE
            label.text = labelText
            value.text = valueText
            sub.text = subText
            sub.visibility = if (subText == null) View.GONE else View.VISIBLE
        }

        fun hide() {
            root.visibility = View.INVISIBLE
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_screen_vehicle, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        vehicle = view.findViewById(R.id.volt_dash_vehicle)
        state = view.findViewById(R.id.volt_state)
        soc = view.findViewById(R.id.volt_soc)
        socBar = view.findViewById(R.id.volt_soc_bar)
        origin = view.findViewById(R.id.volt_soc_origin)
        rangeTile = Tile(view.findViewById(R.id.volt_tile_range))
        energyTile = Tile(view.findViewById(R.id.volt_tile_energy))
        sohTile = Tile(view.findViewById(R.id.volt_tile_soh))
        tempTile = Tile(view.findViewById(R.id.volt_tile_temp))
        batteryTiles = view.findViewById(R.id.volt_tiles_battery)
        note = view.findViewById(R.id.volt_dash_note)
        explain = view.findViewById(R.id.volt_dash_explain)
        obdTitle = view.findViewById(R.id.volt_obd_title)
        obdSummary = view.findViewById(R.id.volt_obd_summary)
        simulation = view.findViewById(R.id.volt_simulation)
        // The whole row toggles the switch, as every settings row does (tapping « Simulation » did nothing).
        view.findViewById<View>(R.id.volt_simulation_row).setOnClickListener { simulation.toggle() }
        view.findViewById<View>(R.id.volt_open_setup).setOnClickListener {
            startActivity(fr.hexoria.volt.app.obd.ObdSetupActivity.intent(requireContext()))
        }
        reconnectRow = view.findViewById(R.id.volt_obd_reconnect)
        manageRow = view.findViewById(R.id.volt_obd_manage)
        reconnectRow.setOnClickListener {
            VoltSetup.reconnect(requireContext())
            obdSummary.setText(R.string.volt_obd_reconnect_done)
        }
        manageRow.setOnClickListener { manageAdapter() }
        view.findViewById<View>(R.id.volt_open_obd).setOnClickListener {
            startActivity(VoltVehicleActivity.intent(requireContext(), VoltVehicleActivity.Section.OBD))
        }
        view.findViewById<View>(R.id.volt_open_lab).setOnClickListener {
            startActivity(Intent(requireContext(), ObdLabActivity::class.java))
        }
        view.findViewById<View>(R.id.volt_open_energy_lab).setOnClickListener {
            startActivity(Intent(requireContext(), fr.hexoria.volt.app.obd.EnergyLabActivity::class.java))
        }
        manual = view.findViewById(R.id.volt_manual_level)
        manual.setOnClickListener {
            val onDone = { if (isAdded) render() }
            if (VoltFuelLevel.of(requireContext()) != null) {
                VoltFuelLevel.ask(requireContext(), onDone)
            } else {
                VoltBatteryUi.askManualLevel(requireContext(), onDone)
            }
        }
        charge = view.findViewById(R.id.volt_start_charge)
        charge.setOnClickListener { startActivity(VoltChargeOffer.screen(requireContext())) }
        // OBD2 lab, energy lab and simulator: development tools, absent from builds that may reach testers.
        view.findViewById<View>(R.id.volt_dev_tools).visibility = if (VoltDevTools.enabled) View.VISIBLE else View.GONE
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
        // The driver looks at the car's data: a car switched on since the last silence gets one new try.
        VoltSetup.obdProvider?.wake("vehicle screen opened")
        main.post(tick)
    }

    override fun onStop() {
        main.removeCallbacks(tick)
        VoltVehicle.provider?.removeListener(listener)
        super.onStop()
    }

    private fun render() {
        val ctx = requireContext()
        VoltFuelLevel.of(ctx)?.let { return renderFuel(ctx, it) }
        // One read (PR #9): level, colour, range and energy all come from the same reading.
        val telemetry = VoltVehicle.snapshot()
        val battery = telemetry.battery
        vehicle.text = VoltGarage.selected(ctx)?.nameOnScreen ?: getString(R.string.volt_dash_no_vehicle)
        state.setText(dashboardState(ctx))
        if (battery == null) {
            soc.setText(R.string.volt_a451_coherence_level_unknown)
            socBar.progress = 0
        } else {
            // No « ? »: the state line below says « Old, to confirm » (LevelState, same words as the home card).
            soc.text = getString(R.string.volt_percent, battery.socPercent.roundToInt())
            socBar.progress = battery.socPercent.roundToInt()
        }
        // No level: the same words as the home card (« Niveau inconnu · à saisir »), not a bare « Inconnu ».
        origin.text =
            if (battery == null) getString(R.string.volt_finhome_set_level) else VoltBatteryUi.shortProvenance(ctx)
        val notMeasured = battery != null && LevelState.of(battery, telemetry.status).warn
        origin.setTextColor(
            ContextCompat.getColor(ctx, if (notMeasured) R.color.volt_warning else R.color.volt_on_surface_secondary),
        )
        renderRange(telemetry.range)
        VoltPlugInTank.bind(requireView()) { if (isAdded) render() }
        renderBatteryTiles(if (telemetry.usable) battery else null)
        renderActions(ctx, telemetry.measured)
        renderConnection(ctx)
    }

    /** A car without a traction battery: its tank and the adapter, no battery figure and no charge. */
    private fun renderFuel(ctx: Context, fuel: VoltFuelLevel) {
        VoltPlugInTank.bind(requireView()) {}
        vehicle.text = VoltGarage.selected(ctx)?.nameOnScreen
        state.setText(dashboardState(ctx))
        soc.text = fuel.liters ?: getString(R.string.volt_a451_coherence_level_unknown)
        socBar.progress = fuel.percent ?: 0
        socBar.visibility = if (fuel.percent == null) View.GONE else View.VISIBLE
        origin.text = fuel.origin
        origin.setTextColor(ContextCompat.getColor(ctx, R.color.volt_on_surface_secondary))
        val range = fuel.rangeKm
        if (range == null) {
            rangeTile.root.visibility = View.GONE
        } else {
            val basis = getString(R.string.volt_dash_range_basis, RangeEstimator.RANGE_SPEED_KMH.roundToInt())
            rangeTile.show(getString(R.string.volt_dash_range), getString(R.string.volt_dash_range_value, range), basis)
        }
        energyTile.root.visibility = View.GONE
        batteryTiles.visibility = View.GONE
        note.visibility = View.GONE
        explain.visibility = View.GONE
        charge.visibility = View.GONE
        (manual as TextView).setText(R.string.volt_a6_fuel_button)
        renderConnection(ctx)
        if (VoltSetup.obdAddress(ctx) == null) obdSummary.setText(R.string.volt_a6_obd_summary)
    }

    private fun renderRange(range: RangeEstimate?) {
        if (range == null) {
            rangeTile.show(
                getString(R.string.volt_dash_range),
                getString(R.string.volt_a451_coherence_range_unknown),
                null,
            )
            energyTile.hide()
            explain.visibility = View.GONE
            note.text = energyCheckLine()
            note.visibility = if (note.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            return
        }
        val low = range.lowKm.roundToInt()
        val high = range.highKm.roundToInt()
        val band = when (range.consumptionBasis) {
            ConsumptionBasis.LEARNED -> getString(R.string.volt_dash_range_learned, low, high)

            ConsumptionBasis.MODEL_AT_TEMPERATURE -> getString(
                R.string.volt_dash_range_temperature,
                low,
                high,
                (VoltVehicle.snapshot().battery?.outsideTempC ?: 0.0).roundToInt(),
            )

            ConsumptionBasis.MODEL_ONLY -> getString(R.string.volt_dash_range_model, low, high)
        }
        // A8: what the figure is (central estimate at a stated speed and temperature), and the motorway figure to
        // compare with a trip plan, which keeps a safety margin on top.
        val basis = range.outsideTempC?.let {
            getString(R.string.volt_dash_range_basis_temp, RangeEstimator.RANGE_SPEED_KMH.roundToInt(), it.roundToInt())
        } ?: getString(R.string.volt_dash_range_basis, RangeEstimator.RANGE_SPEED_KMH.roundToInt())
        val motorway = range.motorwayKm?.let {
            getString(
                R.string.volt_dash_range_motorway,
                it.roundToInt(),
                RangeEstimator.MOTORWAY_SPEED_KMH.roundToInt(),
            )
        }
        rangeTile.show(
            getString(R.string.volt_dash_range),
            getString(R.string.volt_dash_range_value, range.km.roundToInt()),
            listOfNotNull(basis, motorway).joinToString("\n"),
        )
        energyTile.show(
            getString(R.string.volt_dash_energy),
            getString(R.string.volt_dash_energy_value, range.energyKwh),
            getString(energyBasisText(range.energyBasis)),
        )
        // The spread stays in sight; how the figures are made opens on request.
        note.visibility = View.VISIBLE
        note.text = listOfNotNull(band.replaceFirstChar(Char::titlecase), energyCheckLine()).joinToString("\n")
        explain.visibility = View.VISIBLE
        explain.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext(), R.style.MwmTheme_AlertDialog)
                .setTitle(R.string.volt_dash_explain)
                .setMessage(
                    listOf(R.string.volt_dash_note, R.string.volt_dash_range_planner_note)
                        .joinToString("\n\n") { getString(it) },
                )
                .setPositiveButton(R.string.ok, null)
                .show()
        }
    }

    private fun energyBasisText(basis: EnergyBasis): Int = when (basis) {
        // The simulator feeds the same provider: never call its figures measured.
        EnergyBasis.MEASURED_ENERGY -> if (VoltSetup.simulator != null) {
            R.string.volt_dash_energy_simulated
        } else {
            R.string.volt_dash_energy_measured
        }

        EnergyBasis.SOC_AND_HEALTH -> R.string.volt_dash_energy_soh

        EnergyBasis.SOC_AND_NEW_CAPACITY -> R.string.volt_dash_energy_new
    }

    /** Progress of the automatic energy check, while it matters: OBD2 on, energy not validated yet. */
    private fun energyCheckLine(): String? {
        val obd = VoltSetup.obdProvider ?: return null
        if (VoltSetup.simulator != null) return null
        return when (VoltSetup.energyCheckResult()) {
            EnergyCheck.Result.COLLECTING -> {
                val levels = obd.energyCheck?.samples?.size ?: 0
                if (levels >= EnergyCheck.MIN_LEVELS) {
                    getString(R.string.volt_dash_energy_check_throughput)
                } else {
                    getString(R.string.volt_dash_energy_check, levels)
                }
            }

            EnergyCheck.Result.INCONSISTENT -> getString(R.string.volt_dash_energy_check_failed)

            else -> null
        }
    }

    /** Health and temperature reach a battery reading only once their decoding is validated: absent means hidden. */
    private fun renderBatteryTiles(battery: BatteryState?) {
        val soh = battery?.sohPercent
        val temp = battery?.batteryTempC
        if (soh !=
            null
        ) {
            val given = getString(R.string.volt_provenance_manual).takeIf { battery.sohGiven }
            sohTile.show(getString(R.string.volt_dash_soh), getString(R.string.volt_dash_soh_value, soh), given)
        } else {
            sohTile.hide()
        }
        if (temp != null) {
            tempTile.show(
                getString(R.string.volt_dash_temp),
                getString(R.string.volt_dash_temp_value, temp.roundToInt()),
                null,
            )
        } else {
            tempTile.hide()
        }
        batteryTiles.visibility = if (soh == null && temp == null) View.GONE else View.VISIBLE
    }

    /**
     * Typing the level is offered only when nothing is read live; the charging screen only for an electric car, and
     * while a reading is live only to reopen a charge already running (the car's level is followed by itself).
     */
    private fun renderActions(ctx: Context, live: Boolean) {
        manual.visibility = if (live) View.GONE else View.VISIBLE
        val electric = VoltGarage.selected(ctx)?.let { it.battery != null } ?: true
        val running = VoltChargeStore.active(ctx) != null
        charge.visibility = if (electric && (!live || running)) View.VISIBLE else View.GONE
        charge.setText(if (running) R.string.volt_vehicle_charge_running else R.string.volt_vehicle_charge)
    }

    private fun renderConnection(ctx: Context) {
        val address = VoltSetup.obdAddress(ctx)
        val saved = address != null && VoltSetup.isObdEnabled(ctx)
        reconnectRow.visibility = if (saved && !VoltSetup.isSimulation(ctx)) View.VISIBLE else View.GONE
        manageRow.visibility = if (address != null) View.VISIBLE else View.GONE
        if (!saved) {
            obdTitle.setText(R.string.volt_dash_connect_car)
            obdSummary.setText(R.string.volt_dash_connect_car_summary)
        } else {
            obdTitle.text = getString(R.string.volt_dash_adapter_saved, VoltSetup.obdName(ctx) ?: "OBD2")
            val obd = VoltSetup.obdProvider
            obdSummary.text = if (obd == null || VoltSetup.isSimulation(ctx)) {
                getString(R.string.volt_obd_title)
            } else {
                listOfNotNull(getString(ObdStatusUi.title(obd.linkState)), ObdStatusUi.help(ctx, obd))
                    .joinToString("\n")
            }
        }
    }

    /** Change adapter, automatic connection on/off, forget: never an Android unpairing. */
    private fun manageAdapter() {
        val ctx = requireContext()
        val auto = VoltSetup.isObdAutomatic(ctx)
        val items = arrayOf(
            getString(R.string.volt_obd_manage_change),
            getString(if (auto) R.string.volt_obd_manage_auto_off else R.string.volt_obd_manage_auto_on),
            getString(R.string.volt_obd_manage_forget),
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_obd_manage)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> startActivity(fr.hexoria.volt.app.obd.ObdSetupActivity.intent(ctx))
                    1 -> VoltSetup.setObdAutomatic(ctx, !auto)
                    else -> confirmForget(ctx)
                }
                if (isAdded) render()
            }
            .show()
    }

    private fun confirmForget(ctx: Context) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_obd_manage_forget)
            .setMessage(getString(R.string.volt_obd_forget_confirm, VoltSetup.obdName(ctx) ?: "OBD2"))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.volt_obd_manage_forget) { _, _ ->
                VoltVehicle.provider?.removeListener(listener)
                VoltSetup.forgetAdapter(ctx)
                VoltVehicle.provider?.addListener(listener)
                if (isAdded) render()
            }
            .show()
    }

    private fun dashboardState(ctx: Context): Int {
        if (VoltSetup.isSimulation(ctx)) return R.string.volt_dash_state_simulation
        val obd = VoltSetup.obdProvider ?: return R.string.volt_dash_state_none
        return when (obd.linkState) {
            ObdLinkState.CONNECTED -> R.string.volt_dash_state_live
            ObdLinkState.VEHICLE_SILENT, ObdLinkState.VEHICLE_ASLEEP -> R.string.volt_dash_state_asleep
            ObdLinkState.CONNECTING -> R.string.volt_dash_state_connecting
            else -> R.string.volt_dash_state_lost
        }
    }

    private companion object {
        const val TICK_MS = 5_000L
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
        view.findViewById<View>(R.id.volt_obd_lab_card).visibility =
            if (VoltDevTools.enabled) View.VISIBLE else View.GONE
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
        val all = BluetoothAdapter.getDefaultAdapter()?.bondedDevices.orEmpty()
            .map { ObdDevicePicker.candidate(it, bonded = true) }
        nonePaired.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        val selected = VoltSetup.obdAddress(ctx)
        // Earbuds, headsets and watches are hidden unless asked for: the adapter in use always stays listed.
        val hidden = all.count { it.notAdapter && !it.address.equals(selected, true) }
        val shown = all.filter { showAudio || !it.notAdapter || it.address.equals(selected, true) }
        val inflater = LayoutInflater.from(ctx)
        shown.sortedWith(compareBy<AdapterCandidate> { it.notAdapter }.thenBy { it.name ?: it.address })
            .forEachIndexed { i, c ->
                val label = listOfNotNull(
                    c.name ?: "?",
                    getString(R.string.volt_obd_not_adapter_label).takeIf { c.notAdapter },
                ).joinToString(" · ") + "\n" + ObdLog.shortAddress(c.address)
                devices.addView(deviceRow(inflater, i + 1, label, c, selected))
            }
        if (all.isNotEmpty()) {
            devices.addView(
                deviceRow(inflater, shown.size + 1, getString(R.string.volt_obd_disconnect), null, selected),
            )
        }
        showAudioSwitch(ctx, hidden)
        devices.setOnCheckedChangeListener { group, id ->
            VoltHaptics.toggle(group)
            val c = group.findViewById<RadioButton>(id)?.tag as? AdapterCandidate
            if (c == null) {
                select(null)
            } else {
                ObdDevicePicker.confirm(ctx, c) { select(c.address) }
            }
        }
    }

    private var showAudio = false
    private var showAudioView: SwitchCompat? = null

    /** "Show audio devices (n)": the explicit way to list a device that does not look like an adapter. */
    private fun showAudioSwitch(ctx: Context, hidden: Int) {
        val view = showAudioView ?: SwitchCompat(ctx).also { sw ->
            val pad = resources.getDimensionPixelSize(R.dimen.volt_space_l)
            sw.setPadding(pad, pad, pad, pad)
            sw.setOnCheckedChangeListener { _, on ->
                showAudio = on
                renderDevices()
            }
            (devices.parent as ViewGroup).addView(sw)
            showAudioView = sw
        }
        view.text = getString(R.string.volt_obd_show_audio, hidden)
        view.visibility = if (hidden > 0 || showAudio) View.VISIBLE else View.GONE
    }

    private fun deviceRow(
        inflater: LayoutInflater,
        id: Int,
        label: String,
        candidate: AdapterCandidate?,
        selected: String?,
    ): RadioButton = (inflater.inflate(R.layout.volt_item_radio, devices, false) as RadioButton).apply {
        this.id = id
        text = label
        tag = candidate
        isChecked = candidate?.address == selected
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
            state.lastFailure == IrvePackStore.Failure.NO_CONNECTION -> getString(R.string.volt_stations_offline)
            state.lastFailure != null -> getString(R.string.volt_stations_failed)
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
