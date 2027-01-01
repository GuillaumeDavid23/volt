package fr.hexoria.volt.app

import android.content.Context
import androidx.annotation.VisibleForTesting
import app.organicmaps.R
import app.organicmaps.car.screens.VoltCarVehicle
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.app.ui.VoltRouteCost
import fr.hexoria.volt.ev.TelemetryStatus
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.garage.Sourced
import java.text.NumberFormat
import java.util.Locale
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
        // Ending a charge is a decision made on the phone ([fr.hexoria.volt.app.ui.VoltVehicleSwitch]).
        if (VoltChargeStore.active(context) != null) return false
        VoltGarage.update(context) { it.select(id) }
        return true
    }

    override fun hasBattery() =
        VoltGarage.selected(context)?.powertrain?.hasBattery ?: (VoltVehicle.snapshot().battery != null)

    override fun burnsFuel() = VoltGarage.selected(context)?.powertrain?.burnsFuel ?: false

    override fun battery(): VoltCarVehicle.Battery {
        val telemetry = VoltVehicle.snapshot()
        return VoltCarVehicle.Battery(
            telemetry.battery?.socPercent?.roundToInt(),
            VoltBatteryUi.stateLine(context, telemetry),
            telemetry.status == TelemetryStatus.LIVE_MEASURED || telemetry.status == TelemetryStatus.LIVE_SIMULATED,
        )
    }

    override fun fuelLines(): List<String> = fuelLines(context, VoltFuel.level(context), VoltFuel.outlook(context))

    /** The level is an input of the trip being prepared: as on the phone, its charges are planned again. */
    override fun enterLevel(percent: Int) {
        VoltSetup.enterManual(context, percent.toDouble())
        VoltTripPrep.onInputsChanged()
    }

    companion object {
        /** What is left and how far it goes, then what the route burns and costs. A missing figure is asked for. */
        @VisibleForTesting
        internal fun fuelLines(context: Context, level: Sourced<Double>?, outlook: TripEnergyOutlook?): List<String> {
            val left = level?.let {
                val liters = NumberFormat.getNumberInstance(Locale.getDefault())
                    .apply { maximumFractionDigits = 0 }.format(it.value)
                val origin = context.getString(VoltGarageFragment.provenanceLabel(it.provenance))
                context.getString(R.string.volt_car_fuel_level, liters, origin)
            }
            val fuel = outlook?.fuel
            val tank = listOfNotNull(left, fuel?.let { VoltFuelText.advice(context, it) })
            val trip = outlook?.let {
                val cost = (outlook.cost as? Money.Known)?.let { cost -> VoltRouteCost.energyText(context, cost) }
                VoltFuelText.use(context, outlook) + listOfNotNull(cost)
            }
            val first = tank.ifEmpty {
                val missing = outlook?.let { VoltFuelText.missing(context, it) }
                listOf(missing ?: context.getString(R.string.volt_fuel_missing_level))
            }
            return listOfNotNull(first, trip?.ifEmpty { null }).map { it.joinToString(" · ") }
        }
    }
}
