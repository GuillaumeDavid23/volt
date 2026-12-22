package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.obd.LinkEvent
import fr.hexoria.volt.ev.obd.ObdMeasurementListener
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.ObdVehicleDataProvider
import fr.hexoria.volt.ev.obd.Signal
import fr.hexoria.volt.ev.obd.StandardObd
import fr.hexoria.volt.ev.range.FuelMeter
import fr.hexoria.volt.ev.range.FuelSample

/**
 * Fuel read on the car, handed to [VoltFuel]. Only real readings of the active vehicle, once its driver said that the
 * gauge shows the same level; the lab and the telemetry see the others. State touched on the main thread only.
 */
internal object VoltFuelObd {
    private val main = Handler(Looper.getMainLooper())
    private var vehicleId: String? = null
    private var meter: FuelMeter? = null
    private var anotherCar = false

    /** [next] with the fuel readings of [obd] also sent here, for the vehicle active now. */
    fun around(context: Context, next: ObdMeasurementListener, obd: ObdVehicleDataProvider): ObdMeasurementListener {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.powertrain.burnsFuel }
        vehicleId = vehicle?.id
        anotherCar = false
        meter = vehicle?.let {
            FuelMeter(it.fuel?.tankLiters?.value, learns = it.powertrain != Powertrain.PLUG_IN_HYBRID)
        }
        if (vehicle == null) return next
        val app = context.applicationContext
        return object : ObdMeasurementListener by next {
            override fun onReading(reading: ObdReading) {
                next.onReading(reading)
                if (reading.origin != DataOrigin.MEASURED || !obd.navigationApproved) return
                main.post { onFuel(app, vehicle, reading) }
            }

            override fun onLinkLoss(event: LinkEvent) {
                next.onLinkLoss(event)
                main.post { interrupt(vehicle.id) }
            }
        }
    }

    private fun onFuel(context: Context, vehicle: GarageVehicle, reading: ObdReading) {
        val into = meter?.takeIf { vehicleId == vehicle.id } ?: return
        if (reading.signal == Signal.FUEL_TYPE) {
            anotherCar = StandardObd.isAnotherCar(reading.value.toInt(), vehicle.fuel!!.fuel)
            if (anotherCar) into.interrupt()
        }
        if (anotherCar) return
        when (reading.signal) {
            Signal.FUEL_LEVEL -> into.onLevel(reading.value)?.let { VoltFuel.measured(context, vehicle.id, it) }
            Signal.FUEL_RATE -> into.onRate(reading.value, reading.timestampMs)
            else -> Unit
        }
    }

    /** The driver gave the level or filled up: older readings must not bring the previous one back. */
    fun interrupt(id: String) {
        if (id == vehicleId) meter?.interrupt()
    }

    fun drove(id: String, km: Double, hours: Double, modelLiters: Double): FuelSample? =
        meter?.takeIf { id == vehicleId && !anotherCar }?.drove(km, hours, modelLiters)
}
