package fr.hexoria.volt.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import app.organicmaps.R
import app.organicmaps.base.BaseToolbarActivity
import fr.hexoria.volt.app.obd.ObdLabActivity
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.IrvePackUpdater
import fr.hexoria.volt.ev.VehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import kotlin.math.roundToInt

/** Vehicle settings: OBD2 adapter choice, simulation mode, live readout. */
class VoltVehicleActivity : BaseToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoltVehicleFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_vehicle_title
}

class VoltVehicleFragment : Fragment() {
    private lateinit var status: TextView
    private lateinit var devices: RadioGroup
    private lateinit var permissionButton: Button
    private lateinit var stationsInfo: TextView
    private lateinit var stationsButton: Button
    private lateinit var stationsCancel: Button
    private val stationsListener = IrvePackStore.Listener { if (isAdded) renderStations(it) }
    private val main = Handler(Looper.getMainLooper())
    private val listener = VehicleDataProvider.Listener { _, _ -> main.post { if (isAdded) renderStatus() } }
    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { renderDevices() }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val pad = (16 * resources.displayMetrics.density).roundToInt()
        status = TextView(ctx).apply { setTextAppearance(android.R.style.TextAppearance_Medium) }
        permissionButton = Button(ctx).apply {
            setText(R.string.volt_allow_bluetooth)
            setOnClickListener { requestPermission.launch(VoltSetup.bluetoothPermissions()) }
        }
        val simulation = SwitchCompat(ctx).apply {
            setText(R.string.volt_simulation_mode)
            isChecked = VoltSetup.isSimulation(ctx)
            setOnCheckedChangeListener { _, checked -> applySettings(VoltSetup.obdAddress(ctx), checked) }
        }
        devices = RadioGroup(ctx)
        stationsInfo = TextView(ctx).apply { setTextAppearance(android.R.style.TextAppearance_Small) }
        stationsButton = Button(ctx).apply {
            setText(R.string.volt_stations_update)
            setOnClickListener { IrvePackStore.update(requireContext()) }
        }
        stationsCancel = Button(ctx).apply {
            setText(R.string.volt_stations_cancel)
            setOnClickListener { IrvePackStore.cancel() }
        }
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(status)
            addView(
                Button(ctx).apply {
                    setText(R.string.volt_obd_lab_open)
                    setOnClickListener { startActivity(Intent(ctx, ObdLabActivity::class.java)) }
                },
            )
            addView(simulation)
            addView(TextView(ctx).apply { setText(R.string.volt_choose_adapter) })
            addView(permissionButton)
            addView(devices)
            addView(stationsInfo)
            addView(stationsButton)
            addView(stationsCancel)
        }
        return ScrollView(ctx).apply { addView(content) }
    }

    override fun onStart() {
        super.onStart()
        renderDevices()
        renderStatus()
        IrvePackStore.addListener(stationsListener)
        VoltVehicle.provider?.addListener(listener)
    }

    override fun onStop() {
        IrvePackStore.removeListener(stationsListener)
        VoltVehicle.provider?.removeListener(listener)
        super.onStop()
    }

    private fun applySettings(address: String?, simulation: Boolean) {
        VoltVehicle.provider?.removeListener(listener)
        VoltSetup.save(requireContext(), address, simulation)
        VoltVehicle.provider?.addListener(listener)
        renderStatus()
    }

    @SuppressLint("MissingPermission") // Guarded by hasBluetoothPermission().
    private fun renderDevices() {
        val ctx = requireContext()
        val granted = VoltSetup.hasBluetoothPermission(ctx)
        permissionButton.visibility = if (granted) View.GONE else View.VISIBLE
        devices.setOnCheckedChangeListener(null)
        devices.removeAllViews()
        if (!granted) return
        val bonded = BluetoothAdapter.getDefaultAdapter()?.bondedDevices.orEmpty()
        val selected = VoltSetup.obdAddress(ctx)
        bonded.sortedBy { it.name ?: it.address }.forEachIndexed { i, device ->
            devices.addView(
                RadioButton(ctx).apply {
                    id = i + 1
                    text = "${device.name ?: "?"}  (${device.address})"
                    tag = device.address
                    isChecked = device.address == selected
                },
            )
        }
        devices.setOnCheckedChangeListener { group, id ->
            val address = group.findViewById<RadioButton>(id)?.tag as? String
            applySettings(address, VoltSetup.isSimulation(ctx))
        }
    }

    private fun renderStatus() {
        val provider = VoltVehicle.provider
        val battery = provider?.lastBattery
        val lines = mutableListOf<String>()
        lines += getString(stateText(provider?.connectionState))
        if (battery != null) {
            val ageS = battery.ageMs(System.currentTimeMillis()) / 1000
            val origin = getString(
                if (battery.origin ==
                    DataOrigin.SIMULATED
                ) {
                    R.string.volt_origin_simulated
                } else {
                    R.string.volt_origin_measured
                },
            )
            lines += getString(R.string.volt_soc_line, battery.socPercent.roundToInt(), origin, ageS)
            battery.packVoltageV?.let { lines += "${it.roundToInt()} V" }
        }
        VoltVehicle.rangeKm()?.let { lines += getString(R.string.volt_range_line, it.roundToInt()) }
        status.text = lines.joinToString("\n")
    }

    private fun renderStations(state: IrvePackStore.State) {
        val lines = mutableListOf(getString(R.string.volt_stations_attribution, VoltRouteCharging.packDate ?: "?"))
        lines += getString(R.string.volt_stations_count, VoltRouteCharging.stationCount)
        when {
            state.running -> lines += progressText(state)
            state.lastCancelled -> lines += getString(R.string.volt_stations_cancelled)
            state.lastError != null -> lines += getString(R.string.volt_stations_failed, state.lastError)
        }
        stationsInfo.text = lines.joinToString("\n")
        stationsButton.visibility = if (state.running) View.GONE else View.VISIBLE
        stationsCancel.visibility = if (state.running) View.VISIBLE else View.GONE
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

    private fun stateText(state: ConnectionState?): Int = when (state) {
        null -> R.string.volt_state_no_source
        ConnectionState.DISCONNECTED -> R.string.volt_state_disconnected
        ConnectionState.CONNECTING -> R.string.volt_state_connecting
        ConnectionState.CONNECTED -> R.string.volt_state_connected
        ConnectionState.VEHICLE_ASLEEP -> R.string.volt_state_asleep
    }
}

private const val BYTES_PER_MB = 1024.0 * 1024.0
