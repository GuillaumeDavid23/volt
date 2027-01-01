package fr.hexoria.volt.app

import android.content.Context
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.nearest.ChargerChoice

/** The chargers of the offline catalogue worth proposing around a position, for the selected vehicle and its level. */
object VoltNearestChargers {
    /**
     * By distance, a slow charger near included ([ChargerChoice.around] fastFirst false). Any thread. Null while the
     * catalogue is not loaded or could not be: not to be shown as « no charger ».
     */
    fun around(lat: Double, lon: Double, car: ChargerChoice.Car?): ChargerChoice.Candidates? =
        if (VoltRouteCharging.stationCount == 0) {
            null
        } else {
            ChargerChoice.around(
                VoltRouteCharging::stationsNear,
                lat,
                lon,
                car,
                fastFirst = false,
                now = VoltStationClock.now("FR"),
            )
        }

    /** Main thread (the garage is read there). The selected vehicle, null without one or a described battery. */
    fun car(context: Context): ChargerChoice.Car? {
        val vehicle = VoltGarage.selected(context)?.takeIf { it.batteryProfile() != null } ?: return null
        return ChargerChoice.Car(
            VoltVehicle.planningProfile(),
            VoltVehicle.freshBattery()?.socPercent,
            VoltVehicle.estimator.segmentKwh(RouteSegment(1.0, SPEED_KMH)),
            hideSlow = vehicle.chargeChoice.hideSlow,
            powers = vehicle.chargeChoice.powers,
        )
    }

    /** Main road speed: on the safe side for a short way. */
    private const val SPEED_KMH = 90.0
}
