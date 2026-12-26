package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.fuel.FuelCode
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.nearest.ChargerChoice
import fr.hexoria.volt.ev.nearest.NearStop
import fr.hexoria.volt.ev.nearest.NearestFix
import fr.hexoria.volt.ev.nearest.NearestLabels
import fr.hexoria.volt.ev.nearest.NearestStops
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.OpeningHours
import kotlin.math.roundToInt

enum class PhoneNearestKind { CHARGER, FUEL }

/**
 * The position a request is made from, and how old it is.
 *
 * @param accuracyM under 0 when unknown, as [bearingDeg] and [speedMps].
 */
class PhoneFix(
    internal val latitude: Double,
    internal val longitude: Double,
    internal val accuracyM: Double,
    internal val ageMs: Long,
    bearingDeg: Double,
    speedMps: Double,
) {
    internal val fix = NearestFix(
        latitude,
        longitude,
        accuracyM.takeIf { it >= 0 },
        ageMs,
        bearingDeg.takeIf { it >= 0 },
        speedMps.takeIf { it >= 0 }?.let { it * KMH_PER_MPS },
    )

    /** False for a position too old or too vague: the stops of another place would be offered. */
    val isUsable: Boolean get() = fix.usable

    /** To say beside the list; null for a fresh position. */
    val staleMinutes: Int? get() = fix.staleMinutes

    private companion object {
        const val KMH_PER_MPS = 3.6
    }
}

/**
 * « La plus proche » at a touch, as VoltNearest on Android: strictly by distance, as the crow flies, from one position,
 * one car and one level. Main thread only.
 */
class PhoneNearest internal constructor(
    private val phone: VoltPhone,
    private val map: PhoneMap,
    private val charging: PhoneCharging,
    private val refuel: PhoneRefuel,
) {
    private var request = 0

    /** What the car fills with: both for a plug-in hybrid, chargers without a car. */
    val kinds: List<PhoneNearestKind>
        get() {
            val powertrain = phone.selected?.powertrain ?: return listOf(PhoneNearestKind.CHARGER)
            return buildList {
                if (powertrain.hasBattery) add(PhoneNearestKind.CHARGER)
                if (powertrain.burnsFuel) add(PhoneNearestKind.FUEL)
            }
        }

    /**
     * The nearest first, at most [MOST], once the chargers being read are there. Null when nothing can be said: the
     * chargers or the prices are not known. Only the last request is answered.
     */
    fun look(kind: PhoneNearestKind, from: PhoneFix, done: (List<PhoneNear>?) -> Unit) {
        val mine = ++request
        if (kind == PhoneNearestKind.FUEL) return answer(mine, kind, from, done)
        charging.afterLoading { if (mine == request) answer(mine, kind, from, done) }
    }

    private fun answer(mine: Int, kind: PhoneNearestKind, from: PhoneFix, done: (List<PhoneNear>?) -> Unit) {
        val fix = from.fix
        val now = localTime(map.minuteOfWeek())
        val car = car()
        val chargers = charging.known
        val fuel = phone.selected?.takeIf { it.powertrain.burnsFuel }?.fuel?.fuel
        val prices = refuel.file
        val nowS = refuel.nowS
        map.background {
            val found = when (kind) {
                PhoneNearestKind.CHARGER -> chargers?.let { chargers(it, fix, car, now) }
                PhoneNearestKind.FUEL -> if (prices == null || fuel == null) null else stations(prices, fuel, fix, now, nowS)
            }
            map.main { if (mine == request) done(found) }
        }
    }

    private fun car(): ChargerChoice.Car? {
        phone.selected?.batteryProfile() ?: return null
        return ChargerChoice.Car(
            VoltVehicle.planningProfile(phone.now),
            VoltVehicle.freshBattery(phone.now)?.socPercent,
            VoltVehicle.estimator.segmentKwh(RouteSegment(1.0, SPEED_KMH)),
        )
    }

    private fun chargers(all: PhoneChargers, fix: NearestFix, car: ChargerChoice.Car?, now: LocalTime): List<PhoneNear> {
        val around = ChargerChoice.around(all.index, fix.lat, fix.lon, car, fastFirst = false, now = now)
        return nearest(around.stations, fix) { it.lat to it.lon }.map { PhoneNear.charger(it, fix, car) }
    }

    private fun stations(prices: FuelPrices, fuel: FuelType, fix: NearestFix, now: LocalTime, nowS: Long): List<PhoneNear> {
        val around = NearestStops.fuel(prices, fuel, fix.lat, fix.lon, fix.heading, count = Int.MAX_VALUE)
        return around.sortedBy { it.distanceKm }.take(MOST).map { PhoneNear.station(it, now, nowS) }
    }

    /** By distance alone: a bearing does not prove that the road gets there, it only says « derrière vous ». */
    private fun <T> nearest(stops: List<T>, fix: NearestFix, at: (T) -> Pair<Double, Double>): List<NearStop<T>> =
        NearestStops.pick(stops, fix.lat, fix.lon, fix.heading, stops.size, at).sortedBy { it.distanceKm }.take(MOST)

    companion object {
        /** Shown first; the others when the driver asks. */
        const val FIRST: Int = NearestStops.COUNT
        const val MOST: Int = 10

        /** Main road speed: on the safe side for a short way. */
        private const val SPEED_KMH = 90.0
    }
}

/** What to warn of before going to a charger, by the estimate. */
enum class PhoneReach { NONE, UNDER_RESERVE, CANNOT_REACH }

/** One of the nearest stops. Its place is certain; every other word is the one of the open data. */
class PhoneNear private constructor(
    val latitude: Double,
    val longitude: Double,
    /** Null when the data names nothing a driver can read. */
    val name: String?,
    /** As the crow flies. */
    val distanceKm: Double,
    /** Only known on the move. */
    val isBehind: Boolean,
    val charge: PhoneNearCharge?,
    val pump: PhoneNearPump?,
) {
    internal companion object {
        fun charger(near: NearStop<ChargingStation>, fix: NearestFix, car: ChargerChoice.Car?): PhoneNear {
            val s = near.stop
            val name = NearestLabels.chargerName(s)
            return PhoneNear(s.lat, s.lon, name, near.distanceKm, near.ahead == false, PhoneNearCharge(s, fix, car), null)
        }

        fun station(near: NearStop<NearestStops.FuelChoice>, now: LocalTime, nowS: Long): PhoneNear {
            val s = near.stop.station
            val name = listOfNotNull(s.brand, s.city.ifBlank { null }).joinToString(" · ").ifBlank { null }
            val pump = PhoneNearPump(near.stop, now, nowS)
            return PhoneNear(s.lat, s.lon, name, near.distanceKm, near.ahead == false, null, pump)
        }
    }
}

class PhoneNearCharge internal constructor(station: ChargingStation, fix: NearestFix, car: ChargerChoice.Car?) {
    private val power = NearestLabels.chargerPower(station, car?.profile)

    /** Null when unknown or not plausible. */
    val stationKw: Int? = power?.stationKw

    /** Only when the car takes less than the station gives. */
    val carKw: Int? = power?.carKw

    /** The power may be the one of another connector than the car's. */
    val isMixedSite: Boolean = NearestLabels.mixedSite(station)

    /** No car, so every connector is offered. */
    val connectorToCheck: Boolean = car == null
    val reach: PhoneReach = when (NearestLabels.reach(station, fix.lat, fix.lon, car)) {
        NearestLabels.Reach.NONE -> PhoneReach.NONE
        NearestLabels.Reach.UNDER_RESERVE -> PhoneReach.UNDER_RESERVE
        NearestLabels.Reach.CANNOT_REACH -> PhoneReach.CANNOT_REACH
    }

    /** Null when the level is unknown, or when [reach] says it all. */
    val arrivalPercent: Int? = ChargerChoice.arrivalPercent(station, fix.lat, fix.lon, car)
        ?.takeIf { it >= 0 && reach == PhoneReach.NONE }?.roundToInt()
}

class PhoneNearPump internal constructor(choice: NearestStops.FuelChoice, now: LocalTime, nowS: Long) {
    private val station = choice.station
    val fuel: FuelType = when (choice.code) {
        FuelCode.B7 -> FuelType.DIESEL
        FuelCode.E5_95 -> FuelType.SP95
        FuelCode.E5_98 -> FuelType.SP98
        FuelCode.E10 -> FuelType.SP95_E10
        FuelCode.E85 -> FuelType.E85
        FuelCode.LPG -> FuelType.LPG
    }
    val eurPerLiter: Double? = choice.price?.perLitre

    /** Days since the station declared this price, 0 under a day. */
    val priceDays: Int = choice.price?.let { ((nowS - it.updatedEpochS) / S_PER_DAY).toInt().coerceAtLeast(0) } ?: 0
    val cardPump24h: Boolean = station.payAtPump24h
    val hours: PhoneHours = PhoneHours.of(station.openingHours?.let { OpeningHours.dayRanges(it, now) })

    /** By its declared hours; false when they are unknown. */
    val isShut: Boolean = !cardPump24h && station.openingHours?.let { OpeningHours.isOpen(it, now) } == false

    private companion object {
        const val S_PER_DAY = 86_400L
    }
}
