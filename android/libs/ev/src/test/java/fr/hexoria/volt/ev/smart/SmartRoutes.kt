package fr.hexoria.volt.ev.smart

import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.EnergyStatus
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId

/** SYNTHETIC routes, for one rule at a time. */
object SmartRoutes {
    @Suppress("LongParameterList")
    fun route(
        n: Int,
        minutes: Double,
        energyEur: Double? = 5.0,
        toll: Double? = 0.0,
        km: Double = 100.0,
        minorKm: Double? = 1.0,
        uTurns: Int = 0,
        tolled: Boolean = toll != 0.0,
        arrival: Double? = 40.0,
        status: EnergyStatus = EnergyStatus.WithinReserve,
        provenance: Provenance = Provenance.MANUAL,
    ): RouteFigures {
        val estimate = when {
            !tolled -> TollEstimate.NoToll
            toll == null -> TollEstimate.Unknown(TollEstimate.NO_TARIFF)
            else -> TollEstimate.Priced(toll, listOf("grid"))
        }
        val energy = energyEur?.let { Money.of(it, provenance) } ?: Money.unknown("fuel price")
        val option = TripOption(
            id = TripOptionId(1, n),
            active = n == 0,
            driveS = minutes * 60,
            distanceKm = km,
            stops = emptyList(),
            arrivalSocPercent = arrival,
            feasible = status != EnergyStatus.Unreachable,
            energyCost = energy,
            toll = if (tolled) TollInfo.Tolled(50.0) else TollInfo.None,
            checked = false,
            energy = status,
            tollPrice = estimate,
        )
        val roads = minorKm?.let { RoadFigures(0.0, km - it, 0.0, it, 5, uTurns) }
        return RouteFigures(option, TripMoney(energy, estimate), roads, consumedKwh = 15.0)
    }
}
