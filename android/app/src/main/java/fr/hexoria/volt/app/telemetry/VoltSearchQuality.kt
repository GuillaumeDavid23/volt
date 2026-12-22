package fr.hexoria.volt.app.telemetry

import android.os.SystemClock
import fr.hexoria.volt.ev.search.SearchQualityMeter
import fr.hexoria.volt.ev.telemetry.TelemetryTypes
import fr.hexoria.volt.ev.telemetry.VoltTelemetry

/** The search screen's meter. Main thread. Writes nothing unless the navigation level is shared. */
object VoltSearchQuality {
    @JvmField
    val METER =
        SearchQualityMeter(SystemClock::elapsedRealtime) { VoltTelemetry.emit(TelemetryTypes.SEARCH_QUALITY, it) }
}
