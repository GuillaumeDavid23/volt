package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChargeTariffPack
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.tables.DataTable
import java.util.concurrent.Executors

/**
 * Ad hoc charging prices from QualiCharge (assets/volt/charge_tariffs.tsv.gz in the sources, shipped gunzipped by the
 * Gradle plugin, or newer ones: [VoltTables]), read once in the background. Until it is read, or for a station it
 * does not list, an indicative price applies ([ChargePricing]).
 */
object VoltChargeTariffs {
    private const val TAG = "VoltTariffs"
    private const val FRANCE = "FR"

    @Volatile
    private var pack: ChargeTariffPack = ChargeTariffPack.EMPTY
    private val worker = Executors.newSingleThreadExecutor()

    /** Date of the loaded tariffs, for the attribution and the plan key. */
    val generated: String? get() = pack.generated

    @JvmStatic
    fun init(context: Context) {
        val app = context.applicationContext
        worker.execute {
            runCatching {
                VoltTables.open(app, DataTable.CHARGE_TARIFFS).bufferedReader().use { ChargeTariffPack.parse(it) }
            }.onSuccess {
                pack = it
                Log.i(TAG, "Charging tariffs: ${it.size} stations, ${it.generated}")
            }.onFailure { Log.e(TAG, "Charging tariffs unreadable", it) }
        }
    }

    /** Prices for [vehicle], from the station's own down to an estimate ([ChargePricing]). */
    fun pricing(vehicle: GarageVehicle?): ChargePricing {
        val loaded = pack
        return ChargePricing(
            tariffOf = { station, minute -> loaded.tariff(station.id, minute) },
            fallback = vehicle?.tariffs ?: fr.hexoria.volt.ev.cost.EnergyTariffs(),
            prefs = vehicle?.chargeChoice ?: ChargeChoicePrefs(),
            usualOf = { loaded.usual(it.id, it.maxPowerKw) },
        )
    }

    /** What the clock of the chargers says at [ms]. */
    fun clock(ms: Long) = VoltStationClock.at(FRANCE, ms)

    /** [base] with the selected vehicle's choice, prices and the time of the departure. */
    fun plannerPrefs(context: Context, base: PlannerPreferences? = null): PlannerPreferences {
        val vehicle = VoltGarage.selected(context)
        val prefs = base ?: PlannerPreferences.of(vehicle?.chargeChoice ?: ChargeChoicePrefs())
        // Prices and hours of the chargers are both those of the French file.
        val leaving = clock(VoltDeparture.atMs())
        return prefs.copy(pricing = pricing(vehicle), food = VoltMealBreak.food).leavingAt(leaving)
    }
}
