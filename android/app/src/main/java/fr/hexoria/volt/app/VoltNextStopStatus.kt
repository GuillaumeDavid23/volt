package fr.hexoria.volt.app

import android.content.Context
import android.util.Log
import android.widget.Toast
import androidx.annotation.MainThread
import app.organicmaps.R
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions

/**
 * While driving, says once that the next charging stop is now reported out of service. The route is left as it is: the
 * driver chooses what to do of a report that may be wrong.
 */
internal object VoltNextStopStatus {
    private const val TAG = "VoltNextStop"
    private val told = mutableSetOf<String>()

    /** [stationId]: the next charger of the route, null without one ahead. Called as often as wanted. */
    @MainThread
    fun check(context: Context, stationId: String?) {
        if (stationId == null) return
        VoltChargeAvailability.keepFresh(context) {}
        if (!VoltChargeAvailability.anyBroken(listOf(stationId)) || !told.add(stationId)) return
        Log.i(TAG, "The next charging stop is reported out of service")
        Toast.makeText(context, R.string.volt_a6_next_charger_out, Toast.LENGTH_LONG).show()
        DriverQuestions.board.tell(DriverNotice.CHARGER_OUT)
    }

    fun reset() = told.clear()
}
