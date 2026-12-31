package fr.hexoria.volt.app

import android.content.Context
import app.organicmaps.R
import fr.hexoria.volt.ev.ChargerNames
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.FavouriteChargers

/**
 * « Préférer cette borne »: the chargers the driver wants on every trip, kept with the charging choices of the
 * selected vehicle ([fr.hexoria.volt.ev.charge.ChargeChoicePrefs.favouriteStations]).
 */
object VoltFavouriteChargers {
    /** Only a charger that trips can use: offering it for a slower one would promise what never happens. */
    fun canPrefer(ctx: Context, station: ChargingStation): Boolean = VoltGarage.selected(ctx)?.battery != null &&
        (isPreferred(ctx, station) || FavouriteChargers.usable(station.powerForKw(VoltVehicle.profile)))

    fun isPreferred(ctx: Context, station: ChargingStation): Boolean =
        VoltGarage.selected(ctx)?.chargeChoice?.favouriteStations?.containsKey(station.id) == true

    /** The words of the button that [toggle]s [station]. */
    fun action(ctx: Context, station: ChargingStation): String =
        ctx.getString(if (isPreferred(ctx, station)) R.string.volt_favourite_remove else R.string.volt_favourite_add)

    /** Prefers [station], or no longer; a trip being prepared is worked out again. */
    fun toggle(ctx: Context, station: ChargingStation) {
        val vehicle = VoltGarage.selected(ctx) ?: return
        val name = ChargerNames.readable(station) ?: ChargerNames.operator(station.network)
            ?: ctx.getString(R.string.volt_charger_generic_name)
        VoltGarage.update(ctx) { garage ->
            garage.edit(vehicle.id) {
                val mine = it.chargeChoice.favouriteStations
                val next = if (station.id in mine) mine - station.id else mine + (station.id to name)
                it.copy(chargeChoice = it.chargeChoice.copy(favouriteStations = next))
            }
        }
        VoltTripPrep.onPricesChanged()
    }
}
