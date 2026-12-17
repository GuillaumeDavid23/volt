package fr.hexoria.volt.app

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.StopReplacement

/** « Remplacer » on a charging stop of [VoltTripPrep]'s ready plan; [VoltTripPrep.replaceStop] applies the pick. */
object VoltStopReplace {
    /**
     * Chargers able to take the place of [stationId] in the ready plan (« Remplacer »), best first, the other stops
     * kept when possible ([StopReplacement]); computed off the main thread, [done] called on it. Empty when the plan
     * changed meanwhile or nothing can replace it.
     */
    @JvmStatic
    fun choices(stationId: String, done: (List<StopReplacement.Choice>) -> Unit) {
        val p = VoltTripPrep
        val ready = p.prep.state as? PrepState.Ready
        val plan = ready?.plan ?: return done(emptyList())
        val ctx = p.appContext ?: return done(emptyList())
        val corridor = p.planCorridor ?: return done(emptyList())
        val soc = (p.batteryInput(p.finishKey()) as? BatteryInput.Use)?.socPercent ?: return done(emptyList())
        val gen = ready.generation
        val vehicle = p.profileOfPlan()
        val estimator = VoltVehicle.estimator
        val priced = VoltChargeTariffs.plannerPrefs(ctx, p.prep.prefs)
        val left = p.excluded.toSet()
        p.worker.execute {
            val stations = VoltChargeAvailability.mark(
                VoltRouteCharging.stationsAlong(corridor).filterNot { it.station.id in left },
            )
            val choices = StopReplacement.choices(
                corridor.segments,
                plan,
                stationId,
                stations,
                soc,
                vehicle,
                estimator,
                priced,
            )
            p.main.post {
                val current = p.prep.isCurrent(gen) && p.prep.state is PrepState.Ready
                done(if (current) choices else emptyList())
            }
        }
    }
}
