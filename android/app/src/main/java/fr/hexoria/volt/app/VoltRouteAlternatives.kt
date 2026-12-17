package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.cost.TariffDefaults
import java.util.concurrent.Executors

/**
 * A charging plan for every route the router proposes, not only the active one: an alternative that looks slower
 * can need one charge less. Each option is compared on its total time (driving, detours and charging), its number
 * of stops, its energy cost and whether it has tolls. Computed on the route without charging stops, when the
 * router still has its alternatives; kept until the destination or the level changes.
 */
object VoltRouteAlternatives {
    data class Option(
        /** Position in the router's list, to select it. */
        val ordinal: Int,
        val active: Boolean,
        val facts: RouteFacts,
        val plan: ChargePlan,
        val energy: Money,
    ) {
        /** Driving (with detours to the chargers) plus charging and plugging in: what the trip really takes. */
        val totalTimeS: Double get() = plan.driveTimeS + plan.chargeTimeS
        val stops: Int get() = plan.stops.size
        val tolled: Boolean? get() = facts.tolledKm?.let { it > MIN_TOLLED_KM }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Plans every variant of the route just built. Keeps the previous list while the router shows only one route. */
    fun refresh(context: Context, generation: Int, soc: Double) {
        val variants = RouteVariant.fromFlat(Framework.nativeGetRouteVariants())
        if (variants.size < 2) return
        // Read the geometry on the main thread, where the routing session lives; plan off it.
        val corridors = variants.indices.map { i ->
            Framework.nativeGetRouteVariantEnergyProfile(i)?.let { RouteCorridor.fromFlat(it) }
        }
        val vehicle = VoltVehicle.planningProfile()
        val estimator = VoltVehicle.estimator
        val tariffs = TariffDefaults.filled(VoltGarage.selected(context)?.tariffs ?: EnergyTariffs())
        val prefs = VoltChargeTariffs.plannerPrefs(context)
        worker.execute {
            val options = variants.mapIndexedNotNull { i, v ->
                val corridor = corridors[i] ?: return@mapIndexedNotNull null
                val stations = VoltRouteCharging.stationsAlong(corridor)
                val plan = EVRoutePlanner(vehicle, estimator).plan(corridor.segments, soc, stations, prefs)
                val kwh = estimator.routeKwh(corridor.segments)
                val stops = plan.stops.map {
                    val stored = (it.departureSocPercent - it.arrivalSocPercent) / 100 * vehicle.usableCapacityKwh
                    val kind = if (it.stationOnRoute.station.maxPowerKw > AC_MAX_KW) ChargerKind.DC else ChargerKind.AC
                    val tariff = VoltChargeTariffs.tariff(it.stationOnRoute.station.id)
                    ChargeStopEnergy(stored, it.chargeTimeS / SECONDS_PER_MIN, kind, tariff)
                }
                val start = soc / 100 * vehicle.usableCapacityKwh
                val energy = RouteCostQuote.electric(kwh, start, stops, tariffs, v.facts).energy
                Option(i, v.active, v.facts, plan, energy)
            }
            main.post {
                if (VoltTripPrep.prep.isCurrent(generation)) {
                    VoltTripPrep.alternatives = options
                    VoltTripPrep.notifyChanged()
                }
            }
        }
    }

    /** Makes [option] the active route; the preparation cycle then plans it as any new route. */
    @JvmStatic
    fun select(option: Option): Boolean = Framework.nativeSelectRouteVariant(option.ordinal)

    private const val AC_MAX_KW = 22.0
    private const val SECONDS_PER_MIN = 60.0
    private const val MIN_TOLLED_KM = 0.2
}
