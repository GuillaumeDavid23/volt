package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStopMarks
import fr.hexoria.volt.ev.EVRoutePlanner
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.RouteCorridor
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeChoiceExplainer
import fr.hexoria.volt.ev.charge.ChoiceReason
import fr.hexoria.volt.ev.cost.ChargeStopEnergy
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.EnergyTariffs
import fr.hexoria.volt.ev.cost.RouteCostQuote
import fr.hexoria.volt.ev.cost.RouteFacts
import fr.hexoria.volt.ev.cost.TariffDefaults
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.trip.BatteryInput
import fr.hexoria.volt.ev.trip.FirstCharger
import fr.hexoria.volt.ev.trip.PlanCheck
import fr.hexoria.volt.ev.trip.PlanCheckResult
import fr.hexoria.volt.ev.trip.PrepState
import fr.hexoria.volt.ev.trip.ResumedStops
import fr.hexoria.volt.ev.trip.RoadDetours
import fr.hexoria.volt.ev.trip.StopPruning
import fr.hexoria.volt.ev.trip.StopReplacement
import fr.hexoria.volt.ev.trip.TripKey
import fr.hexoria.volt.ev.trip.TripOption
import fr.hexoria.volt.ev.trip.TripOptionId
import fr.hexoria.volt.ev.trip.TripOptions
import fr.hexoria.volt.ev.trip.TripPreparation
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Map objects for VoltNav charging stops (moved out of [VoltTripPrep]). */
object VoltStopObjects {
    /**
     * Route point for a charging stop: remembered by [VoltChargeOffer] (target, energy for the trip cost), subtitle
     * with the network, power and planned levels; a readable name even when the source only has an identifier.
     */
    fun of(context: Context, stop: ChargeStop): MapObject {
        val s = stop.stationOnRoute.station
        val title = ChargingStopMarks.title(
            ChargerNames.readable(s) ?: context.getString(R.string.volt_charger_generic_name),
        )
        val stored = (stop.departureSocPercent - stop.arrivalSocPercent).coerceAtLeast(0.0) / 100 *
            VoltTripPrep.profileOfPlan().usableCapacityKwh
        val kind = if (s.maxPowerKw > AC_MAX_KW) ChargerKind.DC else ChargerKind.AC
        VoltChargeOffer.remember(
            title,
            s.maxPowerKw,
            stop.departureSocPercent,
            ChargeStopEnergy(stored, stop.chargeTimeS / 60, kind),
        )
        val subtitle = context.getString(
            R.string.volt_stop_subtitle,
            ChargerNames.operator(s.network) ?: "",
            s.maxPowerKw.roundToInt(),
            stop.arrivalSocPercent.roundToInt(),
            stop.departureSocPercent.roundToInt(),
        )
        return MapObject.createMapObject(MapObject.POI, title, subtitle, s.lat, s.lon)
    }

    /** Above this power a station is a fast (DC) one. */
    private const val AC_MAX_KW = 22.0
}
