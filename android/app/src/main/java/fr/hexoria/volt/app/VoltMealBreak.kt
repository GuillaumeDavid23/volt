package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.charge.ChargerFood
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.tables.DataTable
import fr.hexoria.volt.ev.tables.RemoteFeature
import fr.hexoria.volt.ev.tables.RemoteSettings
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealBreak
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.util.concurrent.Executors

/**
 * « Manger pendant la recharge » ([MealBreak]): what the driver answered for the trip being planned, and the places to
 * eat next to the chargers (assets/volt/charger_food.tsv.gz). The questions of the trip preparation ask it; nothing
 * here opens a screen. The answer stays on the phone.
 */
object VoltMealBreak {
    private const val TAG = "VoltMeal"
    private const val PREFS = "volt_meal"
    private const val LAST = "last"
    private const val ANSWER = "answer"

    /** Older, it was said for another trip to the same place. */
    private const val TRIP_MS = 12 * 3_600_000L

    /** Null until read, or when it cannot be: nothing is then asked. */
    @Volatile
    internal var food: ChargerFood? = null
        private set

    @JvmStatic
    fun init(context: Context) {
        if (!RemoteSettings.isOn(RemoteFeature.MEAL_BREAK)) return
        val app = context.applicationContext
        val worker = Executors.newSingleThreadExecutor()
        worker.execute {
            runCatching { VoltTables.open(app, DataTable.CHARGER_FOOD).bufferedReader().use { ChargerFood.parse(it) } }
                .onSuccess {
                    food = it
                    Log.i(TAG, "Places to eat next to ${it.size} chargers")
                }
                .onFailure { Log.e(TAG, "Places to eat unreadable", it) }
        }
        worker.shutdown()
    }

    /** The meals to ask about: the trip on screen has a charge and runs over them. Empty once answered. */
    @JvmStatic
    fun asked(context: Context): List<Meal> = if (current(context) == null) meals(context) else emptyList()

    /** The answer for this trip, empty for « No thanks »; null while there is none. */
    @JvmStatic
    fun current(context: Context): Set<MealKind>? = VoltTripPrep.finishKey()?.let { said(context, it) }

    /** What the driver chose the last time, to propose it again. */
    @JvmStatic
    fun last(context: Context): Set<MealKind> = decode(prefs(context).getString(LAST, null).orEmpty())

    /** The driver wants to eat something of [kinds], or nothing on this trip when empty. The trip is planned again. */
    @JvmStatic
    fun answer(context: Context, kinds: Set<MealKind>) {
        val finish = VoltTripPrep.finishKey() ?: return
        val codes = kinds.joinToString("") { it.code }
        prefs(context).edit {
            putString(ANSWER, "$finish|$codes|${System.currentTimeMillis()}")
            if (kinds.isNotEmpty()) putString(LAST, codes)
        }
        VoltTripPrep.onInputsChanged()
    }

    internal fun kinds(context: Context, finish: String): Set<MealKind> = said(context, finish).orEmpty()

    /** The trip on screen runs over these, whatever was answered. */
    internal fun meals(context: Context): List<Meal> {
        val option = VoltTripPrep.options.active?.takeIf { VoltTripPrep.applies() && it.feasible && it.stopCount > 0 }
        if (option == null || food == null) return emptyList()
        val departure = VoltChargeTariffs.plannerPrefs(context).departure ?: return emptyList()
        return MealBreak.meals(departure.minute, option.totalS)
    }

    /** The meal of a trip taken up again, unless the driver has charged on it already, and may have eaten. */
    internal fun resumed(
        plan: ChargePlan,
        snapshot: TripSnapshot,
        corridor: RouteCorridor,
        prefs: PlannerPreferences,
    ): ChargePlan {
        if (snapshot.stops.any { it.passed && it.chargeId != null }) return plan
        return plan.copy(stops = MealBreak.during(plan.stops, corridor.segments, prefs))
    }

    private fun said(context: Context, finish: String): Set<MealKind>? {
        val (at, codes, ms) = prefs(context).getString(ANSWER, null)?.split('|')?.takeIf { it.size == 3 } ?: return null
        val age = System.currentTimeMillis() - (ms.toLongOrNull() ?: return null)
        return decode(codes).takeIf { at == finish && age in 0..TRIP_MS }
    }

    private fun decode(codes: String): Set<MealKind> = MealKind.entries.filter { it.code in codes }.toSet()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
