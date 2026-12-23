package fr.hexoria.volt.app

import android.content.Context
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.nearest.ChargerChoice

/** The chargers of the offline catalogue worth proposing around a position, for the selected vehicle and its level. */
object VoltNearestChargers {
    /** Null while the catalogue is not loaded or could not be: not to be shown as « no charger ». */
    fun around(context: Context, lat: Double, lon: Double): ChargerChoice.Candidates? =
        if (VoltRouteCharging.stationCount == 0) {
            null
        } else {
            ChargerChoice.around(VoltRouteCharging::stationsNear, lat, lon, car(context))
        }

    /** The selected vehicle, null without one or when its battery is not described well enough. */
    fun car(context: Context): ChargerChoice.Car? {
        VoltGarage.selected(context)?.batteryProfile() ?: return null
        return ChargerChoice.Car(
            VoltVehicle.planningProfile(),
            VoltVehicle.freshBattery()?.socPercent,
            VoltVehicle.estimator.segmentKwh(RouteSegment(1.0, SPEED_KMH)),
        )
    }

    /** Main road speed: on the safe side for a short way. */
    private const val SPEED_KMH = 90.0
}
