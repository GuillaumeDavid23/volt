package fr.hexoria.volt.app

import android.util.Log
import android.widget.Toast
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.StopReplacement

/** « Remplacer » on a charging stop of [VoltTripPrep]'s ready plan; [VoltTripPrep.replaceStop] applies the pick. */
object VoltStopReplace {
    private const val TAG = "VoltStopReplace"

    /** The driver's last replacement (old charger, new one), until a plan of the trip shows it leaves no trip. */
    private var last: Pair<String, String>? = null

    /** [VoltTripPrep.replaceStop] put [newId] in place of [oldId]. */
    internal fun replacing(gen: Int, oldId: String, newId: String) {
        last = oldId to newId
        Log.i(TAG, "Replacement $oldId -> $newId kept from plan $gen on, while the trip stays feasible")
    }

    /**
     * A plan of [gen] found no feasible trip: when it follows a replacement, the replaced charger comes back and the
     * new one is no longer pinned, the trip planned again (campaign 5, N4: never left with « no plan » because of a
     * proposed charger). False when there is nothing to revert.
     */
    internal fun revert(gen: Int): Boolean = back(gen, neverAgain = false)

    /**
     * The router cannot build the route of [plan] through the charger the driver picked: the one it replaced comes
     * back, rather than other chargers being left out one after the other. False when the pick is not at stake.
     */
    internal fun refused(gen: Int, plan: ChargePlan): Boolean {
        val newId = last?.second ?: return false
        if (plan.stops.none { it.stationOnRoute.station.id == newId }) return false
        if (!VoltStopChecks.canPlanAgain() || !VoltTripPrep.prep.leaveOutUnreachable(gen)) return false
        return back(gen, neverAgain = true)
    }

    private fun back(gen: Int, neverAgain: Boolean): Boolean {
        val (oldId, newId) = last ?: return false
        last = null
        val ctx = VoltTripPrep.appContext ?: return false
        VoltDriverChoices.choices.revert(oldId, newId)
        if (neverAgain) VoltDriverChoices.choices.exclude(newId)
        VoltDriverChoices.changed(ctx)
        // Their choice is undone: never silently.
        Toast.makeText(ctx, R.string.volt_replace_reverted, Toast.LENGTH_LONG).show()
        Log.w(TAG, "Replacement by $newId not kept: no feasible trip through it, $oldId back")
        if (!VoltTripPrep.planAgain(gen)) return false
        VoltTripResume.onTripChanged()
        return true
    }

    /** The trip ended or changed destination. */
    internal fun forget() {
        last = null
    }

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
        val estimator = VoltVehicle.planningEstimator()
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
