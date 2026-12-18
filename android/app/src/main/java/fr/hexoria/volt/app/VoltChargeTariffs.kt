package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import fr.hexoria.volt.ev.PackedAsset
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.charge.ChargeChoicePrefs
import fr.hexoria.volt.ev.charge.ChargePricing
import fr.hexoria.volt.ev.charge.ChargeTariffPack
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Ad hoc charging prices from QualiCharge (assets/volt/charge_tariffs.tsv.gz in the sources, shipped gunzipped by the
 * Gradle plugin: [PackedAsset]), read once in the background. Until it is read, or for a station it does not list,
 * prices are unknown and the vehicle's fallback price applies.
 */
object VoltChargeTariffs {
    private const val TAG = "VoltTariffs"
    private const val ASSET = "volt/charge_tariffs.tsv"
    private const val MIN_PER_HOUR = 60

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
                PackedAsset.reader(ASSET, app.assets::open).use { ChargeTariffPack.parse(it) }
            }.onSuccess {
                pack = it
                Log.i(TAG, "Charging tariffs: ${it.size} stations, ${it.generated}")
            }.onFailure { Log.e(TAG, "Charging tariffs unreadable", it) }
        }
    }

    /** Prices for [vehicle]: QualiCharge tariffs, the driver's network prices, then the vehicle's fallback. */
    fun pricing(vehicle: GarageVehicle?): ChargePricing {
        val loaded = pack
        return ChargePricing(
            tariffOf = { station, minute -> loaded.tariff(station.id, minute) },
            fallback = vehicle?.tariffs ?: fr.hexoria.volt.ev.cost.EnergyTariffs(),
            prefs = vehicle?.chargeChoice ?: ChargeChoicePrefs(),
        )
    }

    /** The station's published tariff at the cheapest hour, or null when unknown. */
    fun tariff(stationId: String) = pack.tariff(stationId)

    /** [base] with the selected vehicle's choice, prices and the current time of day. */
    fun plannerPrefs(context: Context, base: PlannerPreferences? = null): PlannerPreferences {
        val vehicle = VoltGarage.selected(context)
        val prefs = base ?: PlannerPreferences(choice = vehicle?.chargeChoice ?: ChargeChoicePrefs())
        return prefs.copy(pricing = pricing(vehicle), departureMinuteOfDay = minuteOfDayNow())
    }

    fun minuteOfDayNow(): Int {
        val now = Calendar.getInstance()
        return now.get(Calendar.HOUR_OF_DAY) * MIN_PER_HOUR + now.get(Calendar.MINUTE)
    }
}
