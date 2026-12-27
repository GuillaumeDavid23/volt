package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.AccessCheck
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.StationAccess
import fr.hexoria.volt.ev.energy.FuelUse
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.fuel.BrandConfidence
import fr.hexoria.volt.ev.fuel.FileAge
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelPricesCache
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelStop
import fr.hexoria.volt.ev.refuel.FuelStopMarks
import fr.hexoria.volt.ev.refuel.FuelStops
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.OpeningHours
import fr.hexoria.volt.ev.refuel.RefuelAdvisor
import fr.hexoria.volt.ev.refuel.RefuelChoice
import fr.hexoria.volt.ev.refuel.RefuelPlanner
import fr.hexoria.volt.ev.refuel.RefuelPrefs
import fr.hexoria.volt.ev.refuel.RefuelRank
import java.io.File
import kotlin.math.roundToInt

/**
 * The fuel stops of the trip being prepared, as VoltFuelPlan on Android: advice, added only when the driver says so.
 * Main thread only, but for what is given to [PhoneMap.background] and [install].
 */
class PhoneRefuel internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val folder: String,
    private val clock: () -> Long,
) {
    private val prefsFile = File(folder, "volt_refuel_prefs.txt")
    private var prices: FuelPrices? = null

    /** The driver's choices, on the route they were made for. */
    private var chosen = emptySet<String>()
    private var chosenOn: RouteCorridor? = null
    private var key: List<Any?>? = null
    private var found: RefuelPlanner.Plan? = null

    /** The first station the preparation named, advised or picked: the guidance goes on with it. */
    internal var firstPlanned: String? = null
        private set

    /** Called when [plan] has changed. */
    var onChange: (() -> Unit)? = null

    /** Only a car with a tank ever needs the prices: the others never download them. */
    val needsPrices: Boolean get() = phone.selected?.powertrain?.burnsFuel == true

    val hasPrices: Boolean get() = prices != null
    internal val file: FuelPrices? get() = prices
    internal val nowS: Long get() = clock() / MS_PER_S

    /** Null without a refuel to plan, and while it is being looked for. */
    val plan: PhoneRefuelPlan?
        get() {
            val plan = found ?: return null
            val file = prices ?: return null
            return PhoneRefuelPlan(plan, file, clock() / MS_PER_S)
        }

    /** The prices kept on the phone, from an earlier download. */
    fun load() = map.background {
        val kept = FuelPricesCache(File(folder, DIR)).load(COUNTRY)
        map.main { if (kept != null) received(kept) }
    }

    /**
     * A file just downloaded, checked against the [sha256] of its index: a refused one leaves the last good one.
     * Slow, off the main thread; [load] then shows it.
     */
    @Throws(Exception::class)
    fun install(path: String, sha256: String, isBrands: Boolean) {
        val cache = FuelPricesCache(File(folder, DIR))
        File(path).inputStream().use {
            if (isBrands) cache.installBrands(COUNTRY, it, sha256) else cache.install(COUNTRY, it, sha256)
        }
    }

    internal fun received(file: FuelPrices) {
        prices = file
        refresh()
        onChange?.invoke()
    }

    var prefs: PhoneRefuelPrefs
        get() = PhoneRefuelPrefs.read(prefsFile.takeIf { it.isFile }?.readText().orEmpty())
        set(value) {
            prefsFile.writeText(value.write())
            refresh()
        }

    /** The usual brands of the file, most frequent first, for the preferences. */
    fun brands(): List<String> = prices?.stations.orEmpty().mapNotNull { it.brand }.groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }.take(BRANDS).map { it.key }

    /** Whether the file says which stations belong to a supermarket. */
    fun knowsSupermarkets(): Boolean = prices?.stations.orEmpty().any { it.supermarket == true }

    /** To call when the route, the car or the tank may have changed: looked for again only if one has. */
    fun refresh() {
        val corridor = phone.route
        if (corridor !== chosenOn) {
            chosenOn = corridor
            chosen = emptySet()
            if (!phone.isNavigating) firstPlanned = null
        }
        val vehicle = phone.selected
        val file = prices
        val use = if (phone.isNavigating || file == null || hasFuelStop()) null else phone.fuelToAdd()
        val wanted = if (use == null) null else listOf(corridor, vehicle, use.level?.value, prefs.write(), file, chosen)
        if (wanted == key) return
        key = wanted
        val had = found != null
        found = null
        if (had) onChange?.invoke()
        if (use == null || vehicle == null || corridor == null || file == null) return
        val size = vehicle.fuel?.tankLiters?.value
        val request = request(vehicle, use, FuelNeed.COMFORT)
        val full = size?.takeIf { request.l100km > 0 }?.let { it / request.l100km * 100 }
        val tank = RefuelPlanner.Tank(full, TripEnergyOutlook.RESERVE_KM)
        val now = localTime()
        val picked = chosen
        val road = Road(corridor, 0.0, corridor.segments.sumOf { it.lengthKm / it.speedKmh } * S_PER_H / corridor.lengthKm)
        map.background {
            val plan = search(road, file, request, now, { plan -> plan.stops.map { it.choice.stop.id }.toSet() }) {
                RefuelPlanner.plan(it, request, corridor.lengthKm, tank, picked)
            }
            map.main {
                // Too late when something changed meanwhile.
                if (key === wanted) {
                    found = plan
                    firstPlanned = plan.stops.firstOrNull()?.choice?.stop?.id
                    onChange?.invoke()
                }
            }
        }
    }

    private fun hasFuelStop() =
        map.points().any { it.kind == PhonePointKind.STOP && FuelStopMarks.isFuelStop(it.title) }

    /** Now, in the time the opening hours are written in. */
    internal fun localTime(): LocalTime = localTime(map.minuteOfWeek())

    internal fun request(vehicle: GarageVehicle, use: FuelUse, need: FuelNeed): RefuelAdvisor.Request {
        val size = vehicle.fuel?.tankLiters?.value
        val choice = vehicle.chargeChoice
        val level = use.level?.value
        val prefs = prefs.toRules()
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

    /** The way left on [corridor], at its mean pace: the opening hours are read at the time the car gets there. */
    internal class Road(val corridor: RouteCorridor, val drivenKm: Double, val secondsPerKm: Double)

    /**
     * Background: what [pick] makes of the stations, made again with the real way to those it would show ([idsOf]),
     * which only the router knows.
     */
    internal fun <T> search(
        road: Road,
        file: FuelPrices,
        request: RefuelAdvisor.Request,
        now: LocalTime,
        idsOf: (T) -> Set<String>,
        pick: (List<FuelStop>) -> T,
    ): T {
        // The tolled length is not asked of the map here: a possible toll is said, never excluded.
        val toll = FuelStops.TollCheck(road.corridor, null)
        var along = FuelStops.along(road.corridor, file, request).filter { it.routeKm > road.drivenKm }
        fun planned() = pick(
            FuelStops.of(along, file, road.drivenKm, clock() / MS_PER_S, toll) { km ->
                now.plusSeconds(km * road.secondsPerKm)
            },
        )
        var plan = planned()
        repeat(MAX_CHECKS) {
            val ids = idsOf(plan)
            val asked = along.filter { it.station.id in ids && it.access == AccessCheck.NOT_ASKED }
                .take(StationAccess.MAX_QUERIES)
            if (asked.isEmpty()) return plan
            val flat = map.access(StationAccess.encode(asked), StationAccess.BUDGET_S, StationAccess.BUDGET_S + 1) ?: return plan
            val checked = StationAccess.apply(along, StationAccess.decode(asked, flat), asked.map { it.station.id }.toSet())
            along = StationAccess.reachable(checked, emptySet())
            plan = planned()
        }
        return plan
    }

    /** The driver prefers [id] to the advised [instead]: the stops after it are planned again. */
    fun pick(id: String, instead: String) {
        chosen = chosen - instead + id
        refresh()
    }

    /** Puts the stops of the plan on the route, with one calculation at the end. */
    fun add() {
        val stops = plan?.stops.orEmpty()
        if (stops.isEmpty()) return
        stops.forEach(map::addFuelStop)
        map.build()
    }

    companion object {
        /** Begins the title of a fuel stop of VoltNav. */
        val MARK: String = FuelStopMarks.TITLE_PREFIX

        private const val DIR = "fuel-prices"
        private const val COUNTRY = "FR"
        private const val BRANDS = 25
        private const val MAX_CHECKS = 3
        private const val S_PER_H = 3600
    }
}

private const val MS_PER_S = 1000L

/** The stops as planned; [isOld] tells that the file was not refreshed for days. */
class PhoneRefuelPlan internal constructor(private val plan: RefuelPlanner.Plan, file: FuelPrices, private val nowS: Long) {
    val stops: List<PhoneRefuelStop> = plan.stops.map { PhoneRefuelStop(it.choice, nowS) }

    /** False when the last known station does not lead to the destination; null when the size of the tank is unknown. */
    val reachesEnd: Boolean? = when (plan.coverage) {
        RefuelPlanner.Coverage.COMPLETE -> true
        RefuelPlanner.Coverage.INCOMPLETE -> false
        RefuelPlanner.Coverage.UNKNOWN -> null
    }
    val fetchedS: Long = file.fetchedEpochS
    val attribution: String = file.attribution
    val isOld: Boolean = file.info.fileAge(nowS) == FileAge.OLDER

    /** The stations that can take the place of the stop number [index], best first. */
    fun others(index: Int, by: PhoneRefuelRank): List<PhoneRefuelStop> =
        plan.stops.getOrNull(index)?.ranked(by.rule).orEmpty().take(SHOWN).map { PhoneRefuelStop(it, nowS) }

    private companion object {
        const val SHOWN = 8
    }
}

enum class PhoneRefuelRank(internal val rule: RefuelRank) {
    RECOMMENDED(RefuelRank.RECOMMENDED),
    CHEAPEST(RefuelRank.CHEAPEST),
    FASTEST(RefuelRank.FASTEST),
}

/** One station of the plan. Nothing here is certain but its place: every doubt has its own field. */
class PhoneRefuelStop internal constructor(choice: RefuelChoice, nowS: Long) {
    private val stop = choice.stop
    private val pump = choice.price ?: stop.oldPrices[choice.fuel]

    val id: String = stop.id
    val name: String? = stop.name
    val latitude: Double = stop.lat
    val longitude: Double = stop.lon
    val km: Int = stop.kmAhead.roundToInt().coerceAtLeast(1)
    val detourS: Double = stop.detourS
    val detourKm: Int = stop.detourKm.roundToInt()
    val fuel: FuelType = choice.fuel

    /** Null when unknown. */
    val eurPerLiter: Double? = pump?.eurPerLiter

    /** Days since the station declared this price, 0 under a day. */
    val priceDays: Int = pump?.let { ((nowS - it.atS) / S_PER_DAY).toInt().coerceAtLeast(0) } ?: 0

    /** Worth a word only: null under a euro. The fuel of the detour is paid. */
    val savingEur: Int? = choice.netSavingEur?.takeIf { it >= 1 }?.roundToInt()
    val liters: Int = choice.liters.roundToInt()
    val accessToConfirm: Boolean = stop.accessToConfirm
    val tollUnknown: Boolean = stop.tollUnknown
    val cardPump24h: Boolean = stop.cardPump24h

    /** On the day the car gets there. */
    val hours: PhoneHours = PhoneHours.of(stop.hours)

    /** A brand read from the map: null when it is sure or there is none, then whether it is at least probable. */
    val brandProbable: Boolean? =
        if (stop.brand == null || stop.brandTrust == BrandConfidence.HIGH) null else stop.brandSure

    private companion object {
        const val S_PER_DAY = 86_400L
    }
}

/** What the driver prefers at the pump; 0 for a number not given. */
class PhoneRefuelPrefs(
    val preferredBrands: List<String>,
    val avoidedBrands: List<String>,
    val maxDetourMin: Double,
    val liters: Double,
    val rank: PhoneRefuelRank,
    val acceptsE10: Boolean,
    val supermarkets: Boolean,
) {
    internal fun toRules() = RefuelPrefs(
        preferredBrands = preferredBrands.toSet() - avoidedBrands.toSet(),
        avoidedBrands = avoidedBrands.toSet(),
        maxDetourMin = maxDetourMin.takeIf { it > 0 },
        liters = liters.takeIf { it > 0 },
        rank = rank.rule,
        acceptsE10 = acceptsE10,
        supermarkets = supermarkets,
    )

    internal fun write(): String = listOf(
        preferredBrands.sorted().joinToString("\t"),
        avoidedBrands.sorted().joinToString("\t"),
        "$maxDetourMin",
        "$liters",
        rank.name,
        "$acceptsE10",
        "$supermarkets",
    ).joinToString("\n")

    internal companion object {
        fun read(text: String): PhoneRefuelPrefs {
            val lines = text.split('\n')
            fun list(at: Int) = lines.getOrNull(at).orEmpty().split('\t').filter { it.isNotEmpty() }
            fun number(at: Int) = lines.getOrNull(at)?.toDoubleOrNull() ?: 0.0
            return PhoneRefuelPrefs(
                list(0),
                list(1),
                number(2),
                number(3),
                PhoneRefuelRank.entries.firstOrNull { it.name == lines.getOrNull(4) } ?: PhoneRefuelRank.RECOMMENDED,
                lines.getOrNull(5) == "true",
                lines.getOrNull(6) == "true",
            )
        }
    }
}
