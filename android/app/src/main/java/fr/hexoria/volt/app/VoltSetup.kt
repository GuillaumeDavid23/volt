package fr.hexoria.volt.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.SimulatedVehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider

/** Chooses the vehicle data source from saved settings. Called at app start and after a settings change. */
object VoltSetup {
    private const val KEY_OBD_ADDRESS = "volt_obd_address"
    private const val KEY_SIMULATION = "volt_simulation"

    @JvmStatic
    fun start(context: Context) {
        fr.hexoria.volt.app.ui.VoltHeading.install()
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val address = prefs.getString(KEY_OBD_ADDRESS, null)
        val provider = when {
            prefs.getBoolean(KEY_SIMULATION, false) -> SimulatedVehicleDataProvider()
            address != null && hasBluetoothPermission(context) -> ObdVehicleDataProvider(BluetoothSppTransport(address))
            else -> null
        }
        VoltVehicle.use(provider)
    }

    fun obdAddress(context: Context): String? =
        PreferenceManager.getDefaultSharedPreferences(context).getString(KEY_OBD_ADDRESS, null)

    fun isSimulation(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_SIMULATION, false)

    fun save(context: Context, obdAddress: String?, simulation: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context).edit {
            putString(KEY_OBD_ADDRESS, obdAddress)
            putBoolean(KEY_SIMULATION, simulation)
        }
        start(context)
    }

    fun bluetoothPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        emptyArray() // BLUETOOTH is a normal permission granted at install.
    }

    fun hasBluetoothPermission(context: Context): Boolean = bluetoothPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }
}
