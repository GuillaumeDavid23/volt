package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.AvailabilityPolicy
import fr.hexoria.volt.ev.charge.ChargeAvailability
import fr.hexoria.volt.ev.charge.StationStatus
import fr.hexoria.volt.ev.charge.StatusShown
import fr.hexoria.volt.ev.tables.DataTable
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Charger statuses published by QualiCharge (IRVE dynamique, Licence Ouverte 2.0), downloaded only when the driver
 * asks (about 7 MB), never in the background. Used under [AvailabilityPolicy]: a recent « out of service » keeps a
 * charger out of the plan; « free » is shown only as a recent report for a near stop, never as a promise.
 */
object VoltChargeAvailability {
    private const val TAG = "VoltAvailability"
    private const val URL_DYNAMIC = "https://proxy.transport.data.gouv.fr/resource/qualicharge-irve-dynamique"
    private const val TIMEOUT_MS = 30_000

    /** For each address of the service, and it has nine: a silent one kept the driver waiting over four minutes. */
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val MS_PER_MIN = 60_000L

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var statuses: Map<String, StationStatus> = emptyMap()

    /** When the statuses were downloaded, epoch ms, or null. */
    @Volatile
    var fetchedAtMs: Long? = null
        private set

    @Volatile
    var busy = false
        private set

    /** Main thread: who asked during the running download; each one gets its answer. */
    private val waiting = mutableListOf<(Boolean) -> Unit>()

    /** Main thread. A call during a download waits for it instead of being dropped. */
    fun refresh(context: Context, done: (Boolean) -> Unit) {
        waiting += done
        if (busy) return
        busy = true
        val app = context.applicationContext
        worker.execute {
            val ok = runCatching { download(app) }
                .onFailure { Log.w(TAG, "Availability not downloaded", it) }
                .isSuccess
            main.post {
                busy = false
                val answered = waiting.toList()
                waiting.clear()
                answered.forEach { it(ok) }
            }
        }
    }

    private fun download(context: Context) {
        val points = ChargeAvailability.readPoints(VoltTables.open(context, DataTable.CHARGE_POINTS).bufferedReader())
        val connection = URL(URL_DYNAMIC).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode !=
                HttpURLConnection.HTTP_OK
            ) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            val parsed = connection.inputStream.bufferedReader().use { ChargeAvailability.parse(it) { p -> points[p] } }
            statuses = parsed
            fetchedAtMs = System.currentTimeMillis()
            val now = System.currentTimeMillis()
            val recent = parsed.values.count { now - it.reportedAtMs in 0..AvailabilityPolicy.SHOW_MAX_AGE_MS }
            val newest = parsed.values.maxOfOrNull { it.reportedAtMs }?.let { (now - it) / MS_PER_MIN }
            // The report time is the point's last change: most are hours old, and only recent ones are shown.
            Log.i(
                TAG,
                "Statuses of ${parsed.size} stations; $recent reported in the last 15 min; newest $newest min old",
            )
        } finally {
            connection.disconnect()
        }
    }

    /** [stations] with recent out-of-service ones marked, so the planner leaves them out. */
    fun mark(stations: List<StationOnRoute>, nowMs: Long = System.currentTimeMillis()): List<StationOnRoute> {
        val known = statuses
        // A fault reported now says nothing of a charger reached much later.
        if (known.isEmpty() || VoltDeparture.leadS() > AvailabilityPolicy.SHOW_MAX_ETA_S) return stations
        return stations.map { s ->
            if (AvailabilityPolicy.outOfService(known[s.station.id], nowMs)) {
                s.copy(station = s.station.copy(availability = Availability.OUT_OF_SERVICE))
            } else {
                s
            }
        }
    }

    /** What the line of a stop reached in [etaS] says: a recent report for a near stop, or why not. */
    fun explain(stationId: String, etaS: Double): StatusShown = AvailabilityPolicy.explain(
        statuses[stationId],
        fetchedAtMs != null,
        System.currentTimeMillis(),
        etaS + VoltDeparture.leadS(),
    )
}
