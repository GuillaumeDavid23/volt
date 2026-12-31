package fr.hexoria.volt.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.MapObject
import fr.hexoria.volt.app.VoltFavouriteChargers
import fr.hexoria.volt.app.VoltRouteCharging
import fr.hexoria.volt.app.VoltStationClock
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargerSummary
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.VoltVehicle
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Charging station card of the place page, filled from the bundled IRVE open data.
 * It says only what the data says: no availability, no guessed compatibility.
 */
object VoltChargerCard {
    private const val DISTANCE_STEP_METERS = 5
    private const val MAX_OTHERS = 3

    /** Shows the card for [mapObject], or hides it when no station is at or near the place. */
    @JvmStatic
    fun bind(card: View?, mapObject: MapObject?) {
        if (card == null) return
        val summary = mapObject?.takeUnless {
            it.isMyPosition
        }?.let { VoltRouteCharging.chargerSummaryAt(it.lat, it.lon) }
        card.isVisible = summary != null
        if (summary != null) render(card, summary, VoltRouteCharging.packDate)
    }

    /** « 6, dont 2 de 50 kW ou plus »: a count of points, never of free ones. */
    fun points(ctx: Context, station: ChargingStation): String? =
        station.pointCount?.let { listOfNotNull("$it", fastPoints(ctx, station)).joinToString(", ") }

    private fun fastPoints(ctx: Context, station: ChargingStation): String? =
        station.fastAmongPoints?.let { ctx.getString(R.string.volt_charger_points_fast, it) }

    @JvmStatic
    fun render(card: View, summary: ChargerSummary, packDate: String?) {
        val ctx = card.context
        card.findViewById<TextView>(R.id.volt_charger_title).text = title(ctx, summary)
        card.findViewById<TextView>(R.id.volt_charger_network).text =
            ChargerNames.operator(summary.network) ?: ctx.getString(R.string.volt_charger_network_unknown)
        card.findViewById<TextView>(R.id.volt_charger_power).text = power(ctx, summary)
        card.findViewById<TextView>(R.id.volt_charger_power_class).setText(powerClassLabel(summary.powerClass))
        card.findViewById<TextView>(R.id.volt_charger_points).text =
            summary.pointCount?.toString() ?: ctx.getString(R.string.volt_value_unknown)
        card.findViewById<TextView>(R.id.volt_charger_points_label).text =
            listOfNotNull(ctx.getString(R.string.volt_charger_points_label), fastPoints(ctx, summary.station))
                .joinToString(", ")
        renderConnectors(card.findViewById(R.id.volt_charger_connectors), summary.connectors)
        renderCompatibility(card.findViewById(R.id.volt_charger_compatibility), summary)
        renderVehicleLimit(card.findViewById(R.id.volt_charger_vehicle_limit), summary)
        renderOthers(card.findViewById(R.id.volt_charger_others), summary.others)
        renderFavourite(card.findViewById(R.id.volt_charger_favourite), summary.station)
        val details = card.findViewById<TextView>(R.id.volt_charger_details)
        details.text = details(ctx, summary)
        details.isVisible = details.text.isNotEmpty()
        card.findViewById<TextView>(R.id.volt_charger_source).text = if (packDate == null) {
            ctx.getString(R.string.volt_charger_source)
        } else {
            ctx.getString(R.string.volt_charger_source_dated, packDate)
        }
    }

    private fun renderFavourite(button: TextView, station: ChargingStation) {
        val ctx = button.context
        button.isVisible = VoltFavouriteChargers.canPrefer(ctx, station)
        button.text = VoltFavouriteChargers.action(ctx, station)
        button.setOnClickListener {
            VoltFavouriteChargers.toggle(ctx, station)
            renderFavourite(button, station)
        }
    }

    /** Neighbouring stations, each with its own operator, power and distance; never merged into the card. */
    private fun renderOthers(view: TextView, others: List<ChargerSummary.Nearby>) {
        view.isVisible = others.isNotEmpty()
        if (others.isEmpty()) return
        val ctx = view.context
        val lines = others.take(MAX_OTHERS).map {
            val name = ChargerNames.operator(it.station.network) ?: ChargerNames.readable(it.station)
                ?: ctx.getString(R.string.volt_charger_generic_name)
            val kw = if (it.station.maxPowerKw >
                0
            ) {
                formatKw(it.station.maxPowerKw)
            } else {
                ctx.getString(R.string.volt_value_unknown)
            }
            ctx.getString(R.string.volt_charger_other_line, name, kw, roundMeters(it.distanceMeters))
        }
        val header = ctx.resources.getQuantityString(R.plurals.volt_charger_others, others.size, others.size)
        view.text = (listOf(header) + lines).joinToString("\n")
    }

    private fun roundMeters(meters: Double): Int = (meters / DISTANCE_STEP_METERS).roundToInt() * DISTANCE_STEP_METERS

    private fun title(ctx: Context, summary: ChargerSummary): String = if (summary.isAtPlace) {
        ctx.getString(R.string.volt_charger_here)
    } else {
        ctx.getString(R.string.volt_charger_nearby, roundMeters(summary.distanceMeters))
    }

    private fun power(ctx: Context, summary: ChargerSummary): String =
        if (summary.powerClass == ChargerSummary.PowerClass.UNKNOWN) {
            ctx.getString(R.string.volt_value_unknown)
        } else {
            ctx.getString(R.string.volt_charger_power_kw, formatKw(summary.maxPowerKw))
        }

    private fun formatKw(kw: Double): String =
        if (kw % 1.0 == 0.0) kw.toInt().toString() else String.format(Locale.getDefault(), "%.1f", kw)

    private fun powerClassLabel(powerClass: ChargerSummary.PowerClass): Int = when (powerClass) {
        ChargerSummary.PowerClass.NORMAL -> R.string.volt_charger_class_normal
        ChargerSummary.PowerClass.FAST -> R.string.volt_charger_class_fast
        ChargerSummary.PowerClass.ULTRA_FAST -> R.string.volt_charger_class_ultra
        ChargerSummary.PowerClass.UNKNOWN -> R.string.volt_charger_class_unknown
    }

    private fun renderConnectors(row: LinearLayout, connectors: Set<Connector>) {
        row.removeAllViews()
        row.isVisible = connectors.isNotEmpty()
        val vehicle = VoltVehicle.profile.connectors
        val inflater = LayoutInflater.from(row.context)
        connectors.forEach { connector ->
            val chip = inflater.inflate(R.layout.volt_chip, row, false) as TextView
            chip.setText(connectorName(connector))
            if (connector !in vehicle) {
                chip.setBackgroundResource(R.drawable.bg_volt_chip_muted)
                chip.setTextColor(ContextCompat.getColor(row.context, R.color.volt_on_surface_secondary))
            }
            row.addView(chip)
        }
    }

    private fun connectorName(connector: Connector): Int = when (connector) {
        Connector.CCS -> R.string.volt_connector_ccs
        Connector.TYPE2 -> R.string.volt_connector_type2
        Connector.CHADEMO -> R.string.volt_connector_chademo
    }

    private fun renderCompatibility(view: TextView, summary: ChargerSummary) {
        val ctx = view.context
        val vehicle = VoltVehicle.profile
        val (text, icon, tint) = when (summary.compatibleWith(vehicle.connectors)) {
            true -> Triple(
                ctx.getString(R.string.volt_charger_compatible, vehicle.displayName),
                R.drawable.ic_volt_car,
                R.color.volt_energy,
            )

            false -> Triple(
                ctx.getString(R.string.volt_charger_incompatible, vehicle.displayName),
                R.drawable.ic_volt_car,
                R.color.volt_warning,
            )

            null -> Triple(
                ctx.getString(R.string.volt_charger_connectors_unknown),
                0,
                R.color.volt_on_surface_secondary,
            )
        }
        view.text = text
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
            view,
            ContextCompat.getColorStateList(ctx, tint),
        )
    }

    /** What the car itself accepts on each shared connector: the station maximum is not what the car gets. */
    private fun renderVehicleLimit(view: TextView, summary: ChargerSummary) {
        val vehicle = VoltVehicle.profile
        val limits = summary.vehicleLimitsKw(vehicle)
        view.isVisible = limits.isNotEmpty()
        if (limits.isEmpty()) return
        val ctx = view.context
        val items = limits.entries.sortedByDescending { it.value }.joinToString(" · ") {
            ctx.getString(
                R.string.volt_charger_vehicle_limit_item,
                formatKw(it.value),
                ctx.getString(connectorName(it.key)),
            )
        }
        view.text = ctx.getString(R.string.volt_charger_vehicle_limit, vehicle.displayName, items)
    }

    private fun details(ctx: Context, summary: ChargerSummary): String = listOfNotNull(
        when (summary.cardPayment) {
            true -> ctx.getString(R.string.volt_charger_card_yes)
            false -> ctx.getString(R.string.volt_charger_card_no)
            null -> null
        },
        VoltChargerHoursText.today(ctx, summary.station.hours, VoltStationClock.now("FR")),
        summary.pricing,
    ).joinToString(" · ")
}
