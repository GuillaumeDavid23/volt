package fr.hexoria.volt.app

import android.util.Log
import fr.hexoria.volt.ev.charge.StationData

/**
 * Links the charger list ([VoltRouteCharging.data]) to the trip preparation: a trip held while the list loads is
 * planned as soon as it is there, on the route already built, without any action of the driver (campaign 4, N1:
 * route 120 ms before the pack, then stuck on « not loaded yet » for 10 minutes).
 */
internal object VoltTripStations {
    private const val TAG = "VoltTrip"

    /** Once, from [VoltTripPrep.init]. */
    fun watch() {
        // Delivered at once, then on every change; read again on the main thread, so the order of posts never matters.
        VoltRouteCharging.data.addListener { VoltTripPrep.main.post { onChange(VoltRouteCharging.data.state) } }
    }

    private fun onChange(data: StationData) {
        if (!VoltTripPrep.applies()) return
        if (VoltTripPrep.prep.stationsChanged(data)) {
            Log.i(TAG, "Charger list ready ($data): planning the trip")
            VoltTripPrep.onInputsChanged()
        } else {
            VoltTripPrep.notifyChanged()
        }
    }
}
