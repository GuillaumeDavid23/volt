package fr.hexoria.volt.app

import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.BackupCharger
import fr.hexoria.volt.ev.trip.BackupChargers
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.SlowerDrive

/**
 * What is worth knowing of the ready plan of [VoltTripPrep] beside the plan itself: a backup for each charger, and the
 * speed that saves a charge. Worked out after the plan is shown, on the same worker; it never changes the plan.
 */
object VoltTripAdvice {
    /**
     * @param backups by station id.
     * @param alone the stops with no other charger within reach further on.
     */
    data class Advice(val backups: Map<String, BackupCharger>, val alone: Set<String>, val slower: SlowerDrive?)

    private var askedFor: ChargePlan? = null
    private var found: Pair<ChargePlan, Advice>? = null

    /** The advice for [ready], null until it is worked out (the listeners of [VoltTripPrep] are then told). */
    fun of(ready: PrepState.Ready?): Advice? {
        val plan = ready?.plan?.takeIf { it.stops.isNotEmpty() } ?: return null
        found?.let { (p, advice) -> if (p === plan) return advice }
        if (askedFor !== plan) {
            askedFor = plan
            work(ready.generation, plan)
        }
        return null
    }

    private fun work(gen: Int, plan: ChargePlan) {
        val p = VoltTripPrep
        val ctx = p.appContext ?: return
        val corridor = p.planCorridor ?: return
        val soc = (p.batteryInput(p.finishKey()) as? BatteryInput.Use)?.socPercent ?: return
        val vehicle = p.profileOfPlan()
        val estimator = VoltVehicle.planningEstimator()
        val prefs = VoltChargeTariffs.plannerPrefs(ctx, p.prep.prefs)
        val left = p.excluded.toSet()
        p.worker.execute {
            val stations = VoltChargeAvailability.mark(
                VoltRouteCharging.stationsAlong(corridor).filterNot { it.station.id in left },
            )
            val planner = EVRoutePlanner(vehicle, estimator)
            val backups = BackupChargers(corridor.segments, vehicle, estimator, prefs).of(plan, stations)
            val advice = Advice(
                backups,
                plan.stops.map { it.stationOnRoute.station.id }.toSet() - backups.keys,
                SlowerDrive.advise(corridor.segments, plan) { planner.plan(it, soc, stations, prefs) },
            )
            p.main.post {
                if (askedFor !== plan || !p.stillAsked(gen)) return@post
                found = plan to advice
                p.notifyChanged()
            }
        }
    }
}
