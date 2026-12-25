package fr.hexoria.volt.app.ui

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.VoltChargeOffer
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltFuelPlan
import fr.hexoria.volt.app.VoltFuelPrices
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageActivity
import fr.hexoria.volt.app.VoltTolls
import fr.hexoria.volt.app.VoltTripPrep
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.cost.RouteCost
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.RouteVariant
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.cost.VariantComparison
import fr.hexoria.volt.ev.energy.MissingFigure
import fr.hexoria.volt.ev.energy.RefuelNeed
import fr.hexoria.volt.ev.energy.TripEnergyOutlook
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.garage.Sourced
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.TripComparison
import fr.hexoria.volt.ev.trip.TripOption
import java.text.NumberFormat
import java.util.Currency
import kotlin.math.roundToInt

/**
 * Cost line of the route planning panel (A3-5): energy the trip uses (planned charging stops included) and tolls.
 * An unknown part is said, never counted as zero; indicative prices are labelled as such and a tap sets one's own.
 */
object VoltRouteCost {
    /** Energy of the last route, so the 15-second refresh does not rebuild the corridor. */
    private var cachedFor: Pair<Double, Double>? = null
    private var cachedKwh = 0.0

    @JvmStatic
    fun bind(anchor: View, show: Boolean) {
        val row = anchor.rootView.findViewById<View>(R.id.volt_route_cost) ?: return
        val ctx = anchor.context
        val quote = if (show) quote(ctx) else null
        row.isVisible = quote != null
        if (quote == null) return
        val (cost, facts) = quote
        val outlook = VoltFuel.outlook(ctx, shownSegments())
        val fuel = outlook?.let { VoltFuelText.trip(ctx, it) }
        val why = outlook?.let { o -> VoltGarage.selected(ctx)?.let { VoltFuelText.why(ctx, it, o) } }
        val noConsumption = outlook != null && MissingFigure.CONSUMPTION in outlook.missing
        row.findViewById<TextView>(R.id.volt_route_cost_text).text =
            listOfNotNull(fuel, why, describe(ctx, cost, facts)).joinToString("\n")
        row.findViewById<TextView>(R.id.volt_route_cost_hint).text =
            ctx.getString(if (noConsumption) R.string.volt_cost_hint_vehicle else hint(cost.energy))
        row.findViewById<TextView>(R.id.volt_route_cost_compare).apply {
            val line = comparison(ctx)
            isVisible = line != null
            text = line
        }
        bindFuelStop(row, anchor, outlook)
        row.setOnClickListener {
            // A price is of no use without the consumption: that one is given in the garage.
            if (noConsumption) {
                ctx.startActivity(VoltGarageActivity.intent(ctx))
            } else {
                editPrices(ctx) { bind(anchor, true) }
            }
        }
    }

    /** The fuel stops advised on the way, or why there is none; a tap shows the other stations. */
    private fun bindFuelStop(row: View, anchor: View, outlook: TripEnergyOutlook?) {
        val ctx = anchor.context
        val needed = outlook?.fuel?.refuel == RefuelNeed.NEEDED
        // The search ends after the panel may be gone.
        val again = { if (row.isAttachedToWindow && row.isVisible) bind(anchor, true) }
        val shown = VoltFuelPlan.current(ctx) { again() }
        row.findViewById<TextView>(R.id.volt_route_cost_fuel).apply {
            if (askFuel(this, outlook, again)) return
            // The nearest stations are shown from the map: without this line VoltNav seems to know none.
            val noList = needed && VoltFuelPrices.missing
            isVisible = shown != null || noList
            if (shown == null) {
                text = if (noList) ctx.getString(R.string.volt_fuel_no_list_yet) else null
                setOnClickListener(null)
                isClickable = false
                return
            }
            val stops = shown.plan.stops.map { VoltFuelText.advised(ctx, it.choice) }
            text = (stops + listOfNotNull(VoltFuelText.coverage(ctx, shown.plan))).joinToString("\n")
            setOnClickListener { if (stops.isNotEmpty()) VoltFuelStopsDialog.show(ctx, shown) { again() } }
        }
    }

    /** Nothing can be said about refuelling before the driver gives the level: asked for here, as a battery's is. */
    internal fun askFuel(line: TextView, outlook: TripEnergyOutlook?, onGiven: () -> Unit): Boolean {
        val asked = outlook != null && !outlook.fuelFree && MissingFigure.FUEL_LEVEL in outlook.missing
        if (!asked) return false
        line.isVisible = true
        line.setText(R.string.volt_fuel_missing_level)
        line.setOnClickListener { VoltFuelLevel.ask(line.context, onGiven) }
        return true
    }

    /**
     * Tolls of the route on screen for the trip sheet: the priced short text when a grid matched its booths
     * (« péage ≈ 31,20 € »), and the full explanation for the details; null without a route.
     */
    fun tollTexts(ctx: Context): Pair<String?, String>? {
        val (cost, facts) = quote(ctx) ?: return null
        val priced = (cost.toll as? TollEstimate.Priced)?.let {
            ctx.getString(R.string.volt_trip_toll_priced, euros(ctx, it.eur))
        }
        return priced to tollText(ctx, cost, facts)
    }

    /** The driver set their own prices for the selected vehicle. */
    fun ownPrices(ctx: Context): Boolean {
        val energy = quote(ctx)?.first?.energy as? Money.Known ?: return false
        return energy.provenance == Provenance.MANUAL
    }

    /** Opens the price dialog of the selected vehicle (or the garage without one). */
    fun editPrices(ctx: Context, onDone: () -> Unit) {
        val vehicle = VoltGarage.selected(ctx)
        if (vehicle == null) {
            ctx.startActivity(Intent(ctx, VoltGarageActivity::class.java))
        } else {
            VoltTariffsDialog.show(ctx, vehicle) { onDone() }
        }
    }

    @JvmStatic
    fun energyText(ctx: Context, energy: Money): String = when (energy) {
        is Money.Known -> ctx.getString(R.string.volt_energy_cost, euros(ctx, energy.eur))
        is Money.Unknown -> ctx.getString(R.string.volt_energy_cost_unknown)
    }

    private fun quote(ctx: Context): Pair<RouteCost, RouteFacts>? {
        val summary = Framework.nativeGetRouteSummary() ?: return null
        val (distM, timeS, tollM) = Triple(summary[0], summary[1], summary[2])
        if (!(distM > 0 && timeS > 0)) return null
        val facts = RouteFacts(distM / M_PER_KM, timeS, tollM.takeIf { it.isFinite() && it >= 0 }?.div(M_PER_KM))
        val vehicle = VoltGarage.selected(ctx)
        if (vehicle != null && vehicle.toEnergyProfile() == null) {
            return fuelCost(ctx, vehicle, facts, shownSegments())
                ?.let { priceTolls(ctx, it, distM to timeS) to facts }
        }
        val tariffs = TariffDefaults.filled(vehicle?.tariffs ?: EnergyTariffs())
        val startSoc = if (fr.hexoria.volt.app.VoltTripPrep.isAssumingFull()) {
            FULL
        } else {
            VoltVehicle.freshBattery()?.socPercent
        }
        val start = startSoc?.let { VoltVehicle.capacity().energyAtKwh(it) }
        val cost = RouteCostQuote.electric(
            consumedKwh(distM, timeS),
            start,
            VoltChargeOffer.plannedStops(),
            tariffs,
            facts,
        )
        return priceTolls(ctx, cost, distM to timeS) to facts
    }

    /** Cost of [segments] for a car with an engine, unknown while its consumption is missing and needed. */
    private fun fuelCost(
        ctx: Context,
        vehicle: GarageVehicle,
        facts: RouteFacts,
        segments: List<RouteSegment>?,
    ): RouteCost? {
        val outlook = VoltFuel.outlook(ctx, segments)
        val whole = vehicle.powertrain == Powertrain.PLUG_IN_HYBRID
        if (outlook != null && (whole || MissingFigure.CONSUMPTION in outlook.missing)) {
            return RouteCostQuote.plugIn(facts, outlook.cost)
        }
        return RouteCostQuote.fuel(
            facts,
            outlook?.fuel?.let { Sourced.estimated(it.averageL100km) },
            vehicle.tariffs,
        )
    }

    private fun shownSegments(): List<RouteSegment>? =
        Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }?.segments

    /** A tolled route gets its price once the booths are matched to a grid; never priced from its length. */
    private fun priceTolls(ctx: Context, cost: RouteCost, route: Pair<Double, Double>): RouteCost {
        if (cost.toll is TollEstimate.NoToll) return cost
        val tollClass = VoltGarage.selected(ctx)?.effectiveTollClass()?.value
        return VoltTolls.estimate(ctx, route, tollClass)?.let { cost.copy(toll = it) } ?: cost
    }

    private fun consumedKwh(distM: Double, timeS: Double): Double {
        val key = distM to timeS
        if (key == cachedFor) return cachedKwh
        val corridor = Framework.nativeGetRouteEnergyProfile()?.let { RouteCorridor.fromFlat(it) }
        val kwh = corridor?.let { VoltVehicle.planningEstimator().routeKwh(it.segments) }
            ?: VoltVehicle.planningEstimator().segmentKwh(
                RouteSegment(
                    distM / M_PER_KM,
                    distM / M_PER_KM / (timeS / S_PER_H),
                ),
            )
        cachedFor = key
        cachedKwh = kwh
        return kwh
    }

    /**
     * « Par rapport à l'autre itinéraire : 20 min plus rapide, 0,60 € d'énergie en plus, avec péage ». Both routes
     * are priced with the same simple model (length and mean speed), so the difference is fair; null with one route.
     */
    private fun comparison(ctx: Context): String? {
        // Electric trip being prepared: the same options as the summary, charging included, once the stops are known.
        if (VoltTripPrep.applies()) {
            return VoltTripPrep.options.comparisons().firstOrNull()?.let { tripPhrase(ctx, it) }
        }
        val vehicle = VoltGarage.selected(ctx)
        val electric = vehicle == null || vehicle.toEnergyProfile() != null
        val tariffs = TariffDefaults.filled(vehicle?.tariffs ?: EnergyTariffs())
        val c = VariantComparison.of(RouteVariant.fromFlat(Framework.nativeGetRouteVariants())) { facts ->
            if (electric) {
                val kwh = VoltVehicle.planningEstimator().segmentKwh(
                    RouteSegment(facts.distanceKm, facts.distanceKm / (facts.totalTimeS / S_PER_H)),
                )
                RouteCostQuote.electric(kwh, null, emptyList(), tariffs, facts).energy
            } else {
                val mean = listOf(RouteSegment(facts.distanceKm, facts.distanceKm / (facts.totalTimeS / S_PER_H)))
                fuelCost(ctx, vehicle!!, facts, mean)?.energy ?: Money.unknown(EnergyTariffs.FUEL_PRICE)
            }
        } ?: return null
        return phrase(ctx, c)
    }

    private fun phrase(ctx: Context, c: VariantComparison): String {
        if (c.equivalent) return ctx.getString(R.string.volt_compare_equivalent)
        val parts = listOfNotNull(
            c.minutesFaster.takeIf { c.timeMatters }?.let {
                if (it > 0) {
                    ctx.getString(R.string.volt_compare_faster, it)
                } else {
                    ctx.getString(R.string.volt_compare_slower, -it)
                }
            },
            c.energyEurMore.takeIf { c.costMatters }?.let {
                if (it > 0) {
                    ctx.getString(R.string.volt_compare_more, euros(ctx, it))
                } else {
                    ctx.getString(R.string.volt_compare_less, euros(ctx, -it))
                }
            },
            when (c.toll) {
                VariantComparison.TollChange.ADDS_TOLL -> ctx.getString(R.string.volt_compare_adds_toll)
                VariantComparison.TollChange.AVOIDS_TOLL -> ctx.getString(R.string.volt_compare_avoids_toll)
                else -> null
            },
        )
        return ctx.getString(R.string.volt_compare_line, parts.joinToString(", "))
    }

    private fun tripPhrase(ctx: Context, c: TripComparison): String {
        if (c.equivalent) return ctx.getString(R.string.volt_compare_equivalent)
        val parts = listOfNotNull(
            c.minutesSaved.takeIf { c.timeMatters }?.let {
                if (it > 0) {
                    ctx.getString(R.string.volt_compare_faster, it)
                } else {
                    ctx.getString(R.string.volt_compare_slower, -it)
                }
            },
            c.extraStops.takeIf { it != 0 }?.let {
                if (it > 0) {
                    ctx.resources.getQuantityString(R.plurals.volt_compare_more_stops, it, it)
                } else {
                    ctx.resources.getQuantityString(R.plurals.volt_compare_fewer_stops, -it, -it)
                }
            },
            c.energyEurMore.takeIf { c.costMatters }?.let {
                if (it > 0) {
                    ctx.getString(R.string.volt_compare_more, euros(ctx, it))
                } else {
                    ctx.getString(R.string.volt_compare_less, euros(ctx, -it))
                }
            },
            when (c.toll) {
                TripComparison.TollChange.ADDS_TOLL -> ctx.getString(R.string.volt_compare_adds_toll)
                TripComparison.TollChange.AVOIDS_TOLL -> ctx.getString(R.string.volt_compare_avoids_toll)
                else -> null
            },
        )
        return ctx.getString(R.string.volt_compare_line, parts.joinToString(", "))
    }

    /** « ≈ 4,10 € d'énergie · péage sur 85 km, prix inconnu ». */
    private fun describe(ctx: Context, cost: RouteCost, facts: RouteFacts): String {
        val energy = when (val e = cost.energy) {
            is Money.Known -> ctx.getString(R.string.volt_cost_energy, euros(ctx, e.eur))
            is Money.Unknown -> ctx.getString(R.string.volt_cost_energy_missing)
        }
        return ctx.getString(R.string.volt_cost_line, energy, tollText(ctx, cost, facts))
    }

    private fun tollText(ctx: Context, cost: RouteCost, facts: RouteFacts): String = when (cost.toll) {
        is TollEstimate.NoToll -> ctx.getString(R.string.volt_cost_no_toll)

        is TollEstimate.Priced -> ctx.getString(
            R.string.volt_cost_toll,
            euros(ctx, (cost.toll as TollEstimate.Priced).eur),
        )

        else -> facts.tolledKm?.takeIf { it > 0 }
            ?.let { ctx.getString(R.string.volt_cost_toll_unknown, it.roundToInt().coerceAtLeast(1)) }
            ?: ctx.getString(R.string.volt_cost_toll_unchecked)
    }

    private fun hint(energy: Money): Int = when {
        energy is Money.Unknown -> R.string.volt_cost_hint_missing
        (energy as Money.Known).provenance == Provenance.MANUAL -> R.string.volt_cost_hint_own
        else -> R.string.volt_cost_hint_estimated
    }

    /** In the app's language (« 4,10 € » in French), whatever the JVM default locale. */
    @JvmStatic
    fun euros(ctx: Context, eur: Double): String = NumberFormat.getCurrencyInstance(uiLocale(ctx))
        .apply { currency = Currency.getInstance("EUR") }.format(eur)

    private const val FULL = 100.0
    private const val M_PER_KM = 1000.0
    private const val S_PER_H = 3600.0
}
