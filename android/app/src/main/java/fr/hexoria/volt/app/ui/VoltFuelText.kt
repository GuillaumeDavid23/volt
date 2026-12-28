package fr.hexoria.volt.app.ui

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.app.VoltUnknownArea
import fr.hexoria.volt.ev.energy.FuelUse
import fr.hexoria.volt.ev.energy.MissingFigure
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.fuel.BrandConfidence
import fr.hexoria.volt.ev.fuel.FileAge
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelStation
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.refuel.FuelStop
import fr.hexoria.volt.ev.refuel.LocalTime
import fr.hexoria.volt.ev.refuel.OpeningHours
import fr.hexoria.volt.ev.refuel.PumpPrice
import fr.hexoria.volt.ev.refuel.RefuelChoice
import fr.hexoria.volt.ev.refuel.RefuelPlanner
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Words for the fuel side of a trip, the same on the phone and in the car. */
object VoltFuelText {
    /**
     * What the route uses, then the refuel advice when there is one: « 6,2 l · 5,4 l/100 km ». Without the
     * consumption of the engine, the driver is asked for it: never an empty panel.
     */
    @JvmStatic
    fun trip(ctx: Context, outlook: TripEnergyOutlook): String? {
        val asked = if (MissingFigure.CONSUMPTION in outlook.missing) missing(ctx, outlook) else null
        val advice = outlook.fuel?.let { advice(ctx, it) }
        return (use(ctx, outlook) + listOfNotNull(asked, advice)).ifEmpty { null }?.joinToString("\n")
    }

    /** One line, and a second for a plug-in hybrid: its battery's part, or why everything is counted on fuel. */
    fun use(ctx: Context, outlook: TripEnergyOutlook): List<String> {
        val fuel = outlook.fuel?.takeIf { it.liters > 0 }
            ?.let { ctx.getString(R.string.volt_fuel_trip, number(ctx, it.liters), number(ctx, it.averageL100km)) }
        return listOfNotNull(fuel, if (outlook.powertrain == Powertrain.PLUG_IN_HYBRID) plugIn(ctx, outlook) else null)
    }

    /**
     * Why the trip does not use the figure of the vehicle's sheet; null when both are close, or when a plug-in hybrid
     * uses less: its battery drives a part of the way, which is said already.
     */
    fun why(ctx: Context, vehicle: GarageVehicle, outlook: TripEnergyOutlook): String? {
        val sheet = vehicle.fuel?.consumptionL100km ?: return null
        val trip = outlook.fuel?.averageL100km ?: return null
        if (abs(trip - sheet.value) < sheet.value * CLOSE_SHARE) return null
        if (outlook.powertrain == Powertrain.PLUG_IN_HYBRID && trip < sheet.value) return null
        val own = sheet.provenance == Provenance.MANUAL || sheet.provenance == Provenance.MEASURED
        val text = if (own) R.string.volt_fuel_why_average else R.string.volt_fuel_why_catalogue
        return ctx.getString(text, number(ctx, sheet.value))
    }

    private fun plugIn(ctx: Context, outlook: TripEnergyOutlook): String {
        val battery = outlook.battery
        val arrival = battery?.arrivalPercent?.roundToInt()
        return when {
            MissingFigure.BATTERY_CAPACITY in outlook.missing -> ctx.getString(R.string.volt_fuel_plug_in_no_capacity)
            battery == null || arrival == null -> ctx.getString(R.string.volt_fuel_plug_in_no_level)
            battery.kwh <= 0 -> ctx.getString(R.string.volt_fuel_plug_in_empty)
            outlook.fuelFree -> ctx.getString(R.string.volt_fuel_plug_in_battery, number(ctx, battery.kwh), arrival)
            else -> ctx.getString(R.string.volt_fuel_plug_in_both, number(ctx, battery.kwh))
        }
    }

    /** « Plein à prévoir d'ici 60 km environ », or how far the tank goes; null when the level is unknown. */
    @JvmStatic
    fun advice(ctx: Context, fuel: FuelUse): String? = when (fuel.refuel) {
        RefuelNeed.NEEDED -> {
            val km = roundedDown(fuel.refuelWithinKm ?: 0.0)
            if (km > 0) {
                ctx.getString(R.string.volt_fuel_refuel, km, TripEnergyOutlook.RESERVE_KM.toInt())
            } else {
                ctx.getString(R.string.volt_fuel_refuel_now)
            }
        }

        RefuelNeed.NOT_NEEDED -> fuel.rangeKm?.let { ctx.getString(R.string.volt_fuel_range, roundedDown(it)) }

        RefuelNeed.UNKNOWN -> null
    }

    /** What to ask the driver first, null when nothing is missing. */
    @JvmStatic
    fun missing(ctx: Context, outlook: TripEnergyOutlook): String? = when {
        MissingFigure.CONSUMPTION in outlook.missing -> ctx.getString(
            if (outlook.powertrain == Powertrain.PLUG_IN_HYBRID) {
                R.string.volt_fuel_plug_in_missing_consumption
            } else {
                R.string.volt_fuel_missing_consumption
            },
        )

        MissingFigure.FUEL_LEVEL in outlook.missing -> ctx.getString(R.string.volt_fuel_missing_level)

        else -> null
    }

    fun station(ctx: Context, stop: FuelStop): String = stop.name ?: ctx.getString(R.string.volt_fuel_station)

    /**
     * « TotalEnergies, Roye dans 42 km », then « 1,729 €/l (Gazole), prix de moins de 24 h · détour 4 min » and the
     * saving when there is one, then what is not certain.
     */
    fun stop(ctx: Context, choice: RefuelChoice): String {
        val stop = choice.stop
        val km = ctx.getString(R.string.volt_nav_next_km, stop.kmAhead.roundToInt().coerceAtLeast(1))
        val facts = listOfNotNull(
            price(ctx, choice),
            detour(ctx, stop),
            saving(ctx, choice),
        )
        val doubts = listOfNotNull(
            ctx.getString(R.string.volt_trip_access_to_confirm).takeIf { stop.accessToConfirm },
            stop.hours?.let { hours(ctx, it) }
                ?: ctx.getString(R.string.volt_fuel_hours_unknown).takeIf { stop.open == null },
            ctx.getString(R.string.volt_fuel_card_pump).takeIf { stop.cardPump24h },
            brand(ctx, stop),
            ctx.getString(R.string.volt_fuel_toll_unknown).takeIf { stop.tollUnknown },
        )
        val place = ctx.getString(R.string.volt_fuel_station_in, station(ctx, stop), km)
        return listOf(place, facts.joinToString(" · "), doubts.joinToString(" · "))
            .filter { it.isNotEmpty() }.joinToString("\n")
    }

    /** « horaires annoncés : 06:00-21:00 », of the day the car is there; null when closed that day. */
    fun hours(ctx: Context, ranges: List<Pair<Int, Int>>): String? = if (OpeningHours.isAllDay(ranges)) {
        ctx.getString(R.string.volt_fuel_hours_always)
    } else {
        OpeningHours.text(ranges)?.let { ctx.getString(R.string.volt_fuel_hours, it) }
    }

    /** The hours of [station] today, whether it takes cards at any hour, or that nothing is known of them. */
    fun hoursAt(ctx: Context, station: FuelStation, now: LocalTime): List<String> {
        val ranges = station.openingHours?.let { OpeningHours.dayRanges(it, now) }
        val unknown = ranges == null && !station.payAtPump24h
        return listOfNotNull(
            ranges?.let { hours(ctx, it) },
            ctx.getString(R.string.volt_fuel_hours_unknown).takeIf { unknown },
            ctx.getString(R.string.volt_fuel_card_pump).takeIf { station.payAtPump24h },
        )
    }

    /** Known to sell nothing now; false when the hours are unknown. */
    fun isShut(station: FuelStation, now: LocalTime): Boolean =
        !station.payAtPump24h && station.openingHours?.let { OpeningHours.isOpen(it, now) } == false

    /** A brand read from the map is said as sure as it is. */
    private fun brand(ctx: Context, stop: FuelStop): String? = when {
        stop.brand == null || stop.brandTrust == BrandConfidence.HIGH -> null
        stop.brandSure -> ctx.getString(R.string.volt_fuel_brand_probable)
        else -> ctx.getString(R.string.volt_fuel_brand_unsure)
    }

    /** What to tell of a plan that is not known to lead to the destination; null when it does. */
    fun coverage(ctx: Context, plan: RefuelPlanner.Plan): String? = when (plan.coverage) {
        RefuelPlanner.Coverage.COMPLETE -> null

        RefuelPlanner.Coverage.INCOMPLETE ->
            VoltUnknownArea.fuel(ctx) ?: ctx.getString(R.string.volt_fuel_no_station)

        RefuelPlanner.Coverage.UNKNOWN -> ctx.getString(R.string.volt_fuel_tank_unknown)
    }

    /** « Plein conseillé : TotalEnergies, Roye dans 42 km · environ 6 € d'économie · péage éventuel non compris ». */
    fun advised(ctx: Context, choice: RefuelChoice): String {
        val km = ctx.getString(R.string.volt_nav_next_km, choice.stop.kmAhead.roundToInt().coerceAtLeast(1))
        val place = ctx.getString(R.string.volt_fuel_station_in, station(ctx, choice.stop), km)
        return listOfNotNull(
            ctx.getString(R.string.volt_fuel_advised, place),
            saving(ctx, choice),
            ctx.getString(R.string.volt_fuel_toll_unknown).takeIf { choice.stop.tollUnknown },
            ctx.getString(R.string.volt_fuel_hours_unknown).takeIf { choice.stop.open == null },
        ).joinToString(" · ")
    }

    /** « détour 4 min, 3 km »: under a kilometre only the time is worth reading. */
    private fun detour(ctx: Context, stop: FuelStop): String {
        val time = VoltNavTrip.duration(ctx, stop.detourS.roundToLong())
        val km = stop.detourKm.roundToInt()
        return if (km < 1) {
            ctx.getString(R.string.volt_fuel_detour, time)
        } else {
            ctx.getString(R.string.volt_fuel_detour_km, time, km)
        }
    }

    /** With the day the station declared it; an old price is shown as such, an unknown one is said. */
    fun price(ctx: Context, choice: RefuelChoice): String {
        val price: PumpPrice = choice.price ?: choice.stop.oldPrices[choice.fuel]
            ?: return ctx.getString(R.string.volt_fuel_price_unknown)
        val days = ((System.currentTimeMillis() / MS_PER_S - price.atS) / S_PER_DAY).toInt()
        val age = if (days < 1) {
            ctx.getString(R.string.volt_fuel_price_today)
        } else {
            ctx.resources.getQuantityString(R.plurals.volt_fuel_price_days, days, days)
        }
        return ctx.getString(
            R.string.volt_fuel_price,
            perLiter(ctx, price.eurPerLiter),
            ctx.getString(name(choice.fuel)),
            age,
        )
    }

    /** Only a saving worth a word, in whole euros, the fuel of the detour paid, for the litres it was counted on. */
    private fun saving(ctx: Context, choice: RefuelChoice): String? =
        choice.netSavingEur?.takeIf { it >= SHOWN_SAVING_EUR }?.let {
            ctx.getString(R.string.volt_fuel_saving, it.roundToInt(), choice.liters.roundToInt())
        }

    /** How old the file is, apart from each price, and who publishes it. */
    fun source(ctx: Context, prices: FuelPrices): String {
        val at = Date(prices.fetchedEpochS * MS_PER_S)
        val locale = uiLocale(ctx)
        val date = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale).format(at)
        val old = prices.info.fileAge(System.currentTimeMillis() / MS_PER_S) == FileAge.OLDER
        val text = if (old) R.string.volt_fuel_file_old else R.string.volt_fuel_file
        return ctx.getString(text, date, prices.attribution)
    }

    fun name(fuel: FuelType): Int = when (fuel) {
        FuelType.DIESEL -> R.string.volt_fuel_name_diesel
        FuelType.SP95 -> R.string.volt_fuel_name_sp95
        FuelType.SP95_E10 -> R.string.volt_fuel_name_e10
        FuelType.SP98 -> R.string.volt_fuel_name_sp98
        FuelType.E85 -> R.string.volt_fuel_name_e85
        FuelType.LPG -> R.string.volt_fuel_name_lpg
    }

    private fun perLiter(ctx: Context, eur: Double): String = NumberFormat.getNumberInstance(uiLocale(ctx)).apply {
        minimumFractionDigits = PUMP_DIGITS
        maximumFractionDigits = PUMP_DIGITS
    }.format(eur)

    /** An estimate is not good to the kilometre: 10 km steps, on the prudent side. */
    private fun roundedDown(km: Double): Int = (km / STEP_KM).toInt() * STEP_KM.roundToInt()

    private fun number(ctx: Context, value: Double): String = NumberFormat.getNumberInstance(uiLocale(ctx))
        .apply { maximumFractionDigits = 1 }.format(value)

    private const val STEP_KM = 10.0
    private const val CLOSE_SHARE = 0.1
    private const val SHOWN_SAVING_EUR = 1.0
    private const val PUMP_DIGITS = 3
    private const val MS_PER_S = 1000L
    private const val S_PER_DAY = 86_400L
}
