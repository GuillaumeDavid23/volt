package fr.hexoria.volt.app.ui

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.FoodPlace
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.Meal
import fr.hexoria.volt.ev.trip.MealBreak
import fr.hexoria.volt.ev.trip.MealStop
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.RouteWay
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripOptions
import fr.hexoria.volt.ev.trip.TripSheet
import fr.hexoria.volt.ev.trip.TripStop
import java.util.Calendar

/**
 * Sample trips of the Alpha 4 UI review, shaped like the field test (Rural start → Amiens with no charge, Rural start →
 * Royan with three). Planned figures, not a capture of a drive; IRVE-like names in capitals on purpose.
 */
object VoltTripSamples {
    const val GEN = 7
    private const val H = 3600.0
    private const val M = 60.0

    /** 16:43 today: with 9 h 42 to go, Royan is reached at 02:25 as in the field test. */
    fun at1643(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 16)
        set(Calendar.MINUTE, 43)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Suppress("LongParameterList")
    private fun stop(
        id: String,
        name: String,
        network: String,
        kw: Double,
        km: Double,
        soc: Pair<Double, Double>,
        s: Double,
        at: Double,
    ) = TripStop(
        ChargeStop(
            StationOnRoute(
                ChargingStation(id, name, 0.0, 0.0, kw, setOf(Connector.CCS), network = network, source = "sample"),
                km,
                0.4,
            ),
            soc.first,
            soc.second,
            s,
        ),
        at,
    )

    private val royanStops = listOf(
        stop("ion", "IONITY AIRE DE POITIERS SUD", "IONITY", 350.0, 180.0, 14.0 to 72.0, 45 * M, 2 * H + 10 * M),
        stop("fas", "FASTNED NIORT", "Fastned", 300.0, 350.0, 12.0 to 75.0, 52 * M, 4 * H + 45 * M),
        stop("tot", "TOTALENERGIES SAINTES", "TotalEnergies", 175.0, 520.0, 15.0 to 60.0, 40 * M, 7 * H + 5 * M),
    )

    @Suppress("LongParameterList")
    private fun option(
        variant: Int,
        active: Boolean,
        driveS: Double,
        km: Double,
        stops: List<TripStop>,
        soc: Double,
        eur: Double,
        toll: TollInfo,
    ) = TripOption(
        TripOptionId(GEN, variant),
        active,
        driveS,
        km,
        stops,
        soc,
        true,
        Money.of(eur, Provenance.ESTIMATED),
        toll,
        checked = active,
    )

    val amiens = option(0, true, 58 * M, 63.0, emptyList(), 52.0, 2.1, TollInfo.None)

    val royan = option(0, true, 7 * H + 25 * M, 681.0, royanStops, 15.0, 38.4, TollInfo.Tolled(412.0))

    private val royanNoToll =
        option(1, false, 7 * H + 4 * M, 664.0, royanStops + royanStops.first(), 17.0, 35.2, TollInfo.None)
    private val royanLonger = option(2, false, 8 * H + 2 * M, 702.0, royanStops, 14.0, 37.9, TollInfo.Unknown)

    fun options(vararg all: TripOption): TripOptions = TripOptions().apply {
        reset(GEN)
        offer(all.filterNot { it.checked })
        all.filter { it.checked }.forEach { settle(it) }
    }

    val ready = PrepState.Ready(GEN, null, null)

    fun amiensInput() = input(options(amiens), 62.0, "Amiens", emptyList())

    fun royanInput(routes: Int = 2) = input(
        options(*listOf(royan, royanNoToll, royanLonger).take(routes).toTypedArray()),
        62.0,
        "Royan",
        listOf(TripSheet.RoutePoint("x", "ion"), TripSheet.RoutePoint("x", "fas"), TripSheet.RoutePoint("x", "tot")),
    )

    /** [royanInput] with the dinner at the first charge: an hour at a restaurant instead of 45 minutes of charge. */
    fun mealInput(ctx: Context): VoltTripSheetView.Input {
        val dinner = MealStop(Meal.DINNER, FoodPlace(MealKind.RESTAURANT, "Le Relais du Marais", 100, 73, null), false)
        val first = royanStops.first()
        val stops = listOf(first.copy(charge = MealBreak.eatingAt(first.charge, dinner))) + royanStops.drop(1)
        return input(
            options(royan.copy(stops = stops)),
            62.0,
            "Royan",
            stops.map { TripSheet.RoutePoint("x", it.charge.stationOnRoute.station.id) },
        ).copy(accessNote = { VoltMealText.place(ctx, it.stop.charge) })
    }

    private val threeWays = listOf(
        RouteWay(listOf("N 6", "D 905"), 0.0),
        RouteWay(listOf("D 965"), 0.0),
        RouteWay(listOf("A 5", "A 31"), 96.0),
    )

    /** Three proposals: the shown toll-free route, another one by other roads for 5 min more, a faster tolled one. */
    fun threeRoutesInput(): VoltTripSheetView.Input {
        val best = option(0, true, 96 * M, 118.0, emptyList(), 31.0, 5.9, TollInfo.None)
        val other = option(1, false, 101 * M, 112.0, emptyList(), 34.0, 5.6, TollInfo.None)
        val toll = option(2, false, 79 * M, 131.0, emptyList(), 22.0, 7.4, TollInfo.Tolled(84.0))
        return input(options(best, other, toll), 62.0, "Dijon", emptyList(), threeWays)
    }

    /** The same three routes for a petrol car: the router's figures and the fuel, nothing on charging. */
    fun driveRoutes(): List<TripSheet.RouteCard> {
        fun drive(variant: Int, min: Int, km: Double, eur: Double, tolledKm: Double) = TripOption.drive(
            TripOptionId(GEN, variant),
            RouteVariant(variant == 0, RouteFacts(km, min * M, tolledKm)),
            Money.of(eur, Provenance.ESTIMATED),
        )
        val all =
            listOf(drive(0, 96, 118.0, 11.8, 0.0), drive(1, 101, 112.0, 10.9, 0.0), drive(2, 79, 131.0, 14.2, 84.0))
        return TripSheet.cards(all[0], all, threeWays)
    }

    /** One charge on the way, and only one route: the most common long trip. */
    fun oneChargeInput(): VoltTripSheetView.Input {
        val charge = stop("bea", "Aire de Beaune", "Ionity", 350.0, 96.0, 16.0 to 56.0, 21 * M, 62 * M)
        val trip = option(0, true, 85 * M, 130.0, listOf(charge), 16.0, 11.1, TollInfo.None)
        return input(options(trip), 41.0, "Dole", listOf(TripSheet.RoutePoint("x", "bea")))
            .copy(alone = R.string.volt_drive_routes_none_options)
    }

    /** Rural start → next town from 20 % in winter: a 7 min charge 2 km before arriving would keep the 15 % reserve. */
    private val hesdin = option(0, true, 19 * M, 16.9, emptyList(), 14.0, 0.9, TollInfo.None)
    private val hesdinTopUp = fr.hexoria.volt.ev.TopUpChoice(
        stop = stop("act", "ACTION SAINTE-AUSTREBERTHE", "Izivia", 50.0, 14.8, 14.0 to 16.0, 6 * M, 17 * M).charge,
        kmBeforeArrival = 2.1,
        extraS = 7 * M,
        arrivalWithPercent = 15.0,
        arrivalWithoutPercent = 14.0,
        kept = false,
    )

    fun hesdinInput(kept: Boolean = false) = input(options(hesdin), 20.0, "Hesdin", emptyList())
        .copy(topUp = hesdinTopUp.copy(kept = kept))

    fun searchingInput() = VoltTripSheetView.Input(
        state = PrepState.Planning(GEN, chargingNeeded = true),
        sheet = null,
        routerDriveS = (7 * H + 25 * M).toLong(),
        routerKm = 681.0,
        destination = "Royan",
        nowMs = at1643(),
    )

    private fun input(
        options: TripOptions,
        departure: Double,
        destination: String,
        points: List<TripSheet.RoutePoint>,
        ways: List<RouteWay> = emptyList(),
    ) = VoltTripSheetView.Input(
        state = ready,
        sheet = TripSheet.of(options, departure, points, ways),
        routerDriveS = options.active!!.driveS.toLong(),
        routerKm = options.active!!.distanceKm,
        destination = destination,
        nowMs = at1643(),
        departureNote = "OBD2 · il y a 1 min",
        tollDetail = "péage sur 412 km, prix inconnu (hors APRR/AREA)".takeIf {
            options.active!!.toll is TollInfo.Tolled
        },
        carMaxKw = 100,
        stopCost = { "≈ 13,80 € à la borne (prix estimé)" },
        availability = { "disponibilité inconnue" },
    )
}
