package fr.hexoria.volt.app

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import fr.hexoria.volt.app.ui.VoltFuelText
import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.energy.FuelUse
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelStop
import fr.hexoria.volt.ev.refuel.FuelStopMarks
import fr.hexoria.volt.ev.refuel.FuelStops
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.RefuelAdvisor
import fr.hexoria.volt.ev.refuel.RefuelChoice
import fr.hexoria.volt.ev.refuel.RefuelPrefs
import fr.hexoria.volt.ev.refuel.RefuelRank
import java.util.Calendar
import java.util.TimeZone

/** What the trip preparation and the guidance share to choose a fuel station. */
internal object VoltFuelStops {
    /** What the driver would put in and pays attention to, for [vehicle] with [use] in its tank. */
    fun request(context: Context, vehicle: GarageVehicle, use: FuelUse, need: FuelNeed): RefuelAdvisor.Request {
        val prefs = prefs(context)
        val choice = vehicle.chargeChoice
        val size = vehicle.fuel?.tankLiters?.value
        val level = use.level?.value
        return RefuelAdvisor.Request(
            fuel = use.fuel,
            need = need,
            rangeKm = use.rangeKm ?: 0.0,
            liters = RefuelAdvisor.litersToAdd(size, level, prefs.liters),
            l100km = use.prudentL100km,
            secondsPerEuro = choice.secondsPerEuro ?: choice.strategy.secondsPerEuro,
            prefs = prefs,
            tank = if (size == null || level == null) null else RefuelAdvisor.TankNow(size, level),
        )
    }

    /** Tolled length of a [Framework.nativeGetRouteSummary]; null when the map does not say. */
    fun tolledKm(summary: List<Double>?): Double? =
        summary?.getOrNull(2)?.takeIf { it.isFinite() && it >= 0 }?.div(M_PER_KM)

    /** VoltNav's fuel stops on the route, passed or not. */
    fun onRoute(): List<RouteMarkData> = Framework.nativeGetRoutePoints()
        .filter { it.mPointType == RouteMarkType.Intermediate && FuelStopMarks.isFuelStop(it.mTitle) }

    fun mark(context: Context, choice: RefuelChoice): MapObject = MapObject.createMapObject(
        MapObject.POI,
        FuelStopMarks.title(VoltFuelText.station(context, choice.stop)),
        VoltFuelText.price(context, choice),
        choice.stop.lat,
        choice.stop.lon,
    )

    fun prefs(context: Context): RefuelPrefs {
        val p = PreferenceManager.getDefaultSharedPreferences(context)
        fun number(key: String) = p.getString(key, null)?.toDoubleOrNull()?.takeIf { it > 0 }
        return RefuelPrefs(
            preferredBrands = p.getStringSet(KEY_PREFERRED, null).orEmpty().toSet(),
            avoidedBrands = p.getStringSet(KEY_AVOIDED, null).orEmpty().toSet(),
            maxDetourMin = number(KEY_DETOUR),
            liters = number(KEY_LITERS),
            rank = RefuelRank.entries.firstOrNull { it.name == p.getString(KEY_RANK, null) } ?: RefuelRank.RECOMMENDED,
            acceptsE10 = p.getBoolean(KEY_E10, false),
            supermarkets = p.getBoolean(KEY_SUPERMARKETS, false),
        )
    }

    fun save(context: Context, prefs: RefuelPrefs) = PreferenceManager.getDefaultSharedPreferences(context).edit {
        putStringSet(KEY_PREFERRED, prefs.preferredBrands)
        putStringSet(KEY_AVOIDED, prefs.avoidedBrands)
        putString(KEY_DETOUR, prefs.maxDetourMin?.toString())
        putString(KEY_LITERS, prefs.liters?.toString())
        putString(KEY_RANK, prefs.rank.name)
        putBoolean(KEY_E10, prefs.acceptsE10)
        putBoolean(KEY_SUPERMARKETS, prefs.supermarkets)
    }

    private const val M_PER_KM = 1000.0
    private const val KEY_PREFERRED = "volt_fuel_brands_preferred"
    private const val KEY_AVOIDED = "volt_fuel_brands_avoided"
    private const val KEY_DETOUR = "volt_fuel_max_detour"
    private const val KEY_LITERS = "volt_fuel_usual_liters"
    private const val KEY_RANK = "volt_fuel_rank"
    private const val KEY_E10 = "volt_fuel_accepts_e10"
    private const val KEY_SUPERMARKETS = "volt_fuel_supermarkets"
}

/** The time the opening hours of a price file are written in. */
internal object VoltStationClock {
    private const val DAYS = 7

    /** Calendar counts from Sunday 1, [LocalTime] from Monday 1. */
    private const val SUNDAY_LAST = 5
    private const val MIN = 60

    /** The hours of the French file are Paris time, wherever the phone is set. */
    fun now(prices: FuelPrices): LocalTime = now(prices.country)

    fun now(country: String?): LocalTime {
        val paris = TimeZone.getTimeZone("Europe/Paris").takeIf { country == "FR" }
        val at = if (paris == null) Calendar.getInstance() else Calendar.getInstance(paris)
        return LocalTime(
            (at[Calendar.DAY_OF_WEEK] + SUNDAY_LAST) % DAYS + 1,
            at[Calendar.HOUR_OF_DAY] * MIN + at[Calendar.MINUTE],
        )
    }
}

/**
 * The stations ahead on [corridor], for one search in the background.
 *
 * @param secondsPerKm mean pace left on the route: opening hours are read at the time the car gets there.
 * @param tolledKm of the whole route, null when unknown.
 */
internal class VoltFuelSearch(
    corridor: RouteCorridor,
    private val drivenKm: Double,
    private val prices: FuelPrices,
    request: RefuelAdvisor.Request,
    private val secondsPerKm: Double,
    tolledKm: Double?,
) {
    private val toll = FuelStops.TollCheck(corridor, tolledKm)
    private var along = FuelStops.along(corridor, prices, request).filter { it.routeKm > drivenKm }
    private val nowMs = System.currentTimeMillis()
    private val now = VoltStationClock.now(prices)

    private fun stops(): List<FuelStop> =
        FuelStops.of(along, prices, drivenKm, nowMs / MS_PER_S, toll) { km -> now.plusSeconds(km * secondsPerKm) }

    /**
     * What [pick] makes of the stations, made again with the real detour of those it would show ([idsOf]): the router
     * gives it, a straight line does not. Blocks: worker thread only.
     */
    fun <T> checked(pick: (List<FuelStop>) -> T, idsOf: (T) -> Set<String>): T {
        var found = pick(stops())
        repeat(MAX_CHECKS) {
            val ids = idsOf(found)
            val unknown = along.filter { it.station.id in ids && it.access == AccessCheck.NOT_ASKED }
                .take(StationAccess.MAX_QUERIES)
            val ticket = VoltStationAccess.askFromWorker(unknown) ?: return found
            along = StationAccess.reachable(VoltStationAccess.applied(along, ticket, "fuel"), emptySet())
            found = pick(stops())
        }
        return found
    }

    private companion object {
        const val MAX_CHECKS = 3
        const val MS_PER_S = 1000L
    }
}
