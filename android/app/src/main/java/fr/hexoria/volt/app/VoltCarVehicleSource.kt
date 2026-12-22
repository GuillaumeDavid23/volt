package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.car.screens.VoltCarVehicle
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VoltVehicle
import kotlin.math.roundToInt

/** The phone's garage and battery level for the Android Auto vehicle screen: same data, same words. */
class VoltCarVehicleSource(private val context: Context) : VoltCarVehicle.Source {
    override fun vehicles(): List<VoltCarVehicle.Item> {
        val garage = VoltGarage.get(context)
        return garage.vehicles.map { VoltCarVehicle.Item(it.id, it.name, it.id == garage.selectedId) }
    }

    override fun select(id: String): Boolean {
        val garage = VoltGarage.get(context)
        if (garage.selectedId == id) return true
        if (garage.vehicle(id) == null || RoutingController.get().isNavigating) return false
        VoltGarage.update(context) { it.select(id) }
        return true
    }

    override fun hasBattery() = VoltGarage.selected(context)?.powertrain?.hasBattery ?: true

    override fun burnsFuel() = VoltGarage.selected(context)?.powertrain?.burnsFuel ?: false

    override fun battery(): VoltCarVehicle.Battery {
        val telemetry = VoltVehicle.snapshot()
        return VoltCarVehicle.Battery(
            telemetry.battery?.socPercent?.roundToInt(),
            VoltBatteryUi.stateLine(context, telemetry),
            telemetry.status == TelemetryStatus.LIVE_MEASURED || telemetry.status == TelemetryStatus.LIVE_SIMULATED,
        )
    }

    override fun enterLevel(percent: Int) = VoltSetup.enterManual(context, percent.toDouble())
}
