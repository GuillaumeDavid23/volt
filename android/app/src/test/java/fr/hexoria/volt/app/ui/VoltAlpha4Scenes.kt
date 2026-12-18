package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltVehicleFragment
import fr.hexoria.volt.app.obd.ObdSetupFragment
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle

/**
 * Alpha 4 scenes: the vehicle dashboard fed with the levels of the first real drive (38 %, 13.52 kWh read by OBD2),
 * once with the energy checked and once without, and the first step of the connection assistant. Sample readings,
 * not a capture of the car.
 */
object VoltAlpha4Scenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "50-a4-dashboard-checked" to { a -> dashboard(a, energyKwh = 13.52) },
        "51-a4-dashboard-learning" to { a -> dashboard(a, energyKwh = null) },
        "52-a4-setup" to { a -> VoltScreenshots.fragmentScreen(a, R.string.volt_setup_title, ObdSetupFragment()) },
    )

    private class Fixed(private val battery: BatteryState) : BaseVehicleDataProvider() {
        override fun start() = publish(ConnectionState.CONNECTED, battery)

        override fun stop() = Unit
    }

    private fun dashboard(a: AppCompatActivity, energyKwh: Double?): Bitmap {
        val reading = BatteryState(
            38.0,
            System.currentTimeMillis(),
            DataOrigin.MEASURED,
            energyKwh = energyKwh,
            source = TelemetrySource.OBD2,
            trust = DataTrust.APPROVED_BY_DRIVER,
        )
        VoltVehicle.use(Fixed(reading), VehicleProfile.PEUGEOT_E208_2020)
        try {
            return VoltScreenshots.fragmentScreen(a, R.string.volt_vehicle_title, VoltVehicleFragment())
        } finally {
            VoltVehicle.use(null, VehicleProfile.GENERIC_EV)
        }
    }
}
