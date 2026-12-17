package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.charge.AvailabilityPolicy
import fr.hexoria.volt.ev.charge.ChargeAvailability
import fr.hexoria.volt.ev.charge.StationStatus
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

/**
 * Charger statuses published by QualiCharge (IRVE dynamique, Licence Ouverte 2.0), downloaded only when the driver
 * asks (about 7 MB), never in the background. Used under [AvailabilityPolicy]: a recent « out of service » keeps a
 * charger out of the plan; « free » is shown only as a recent report for a near stop, never as a promise.
 */
object VoltChargeAvailability {
    private const val TAG = "VoltAvailability"
    private const val URL_DYNAMIC = "https://proxy.transport.data.gouv.fr/resource/qualicharge-irve-dynamique"
    private const val POINTS_ASSET = "volt/charge_points.tsv.gz"
    private const val TIMEOUT_MS = 30_000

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

    fun refresh(context: Context, done: (Boolean) -> Unit) {
        if (busy) return
        busy = true
        val app = context.applicationContext
        worker.execute {
            val ok = runCatching { download(app) }
                .onFailure { Log.w(TAG, "Availability not downloaded", it) }
                .isSuccess
            main.post {
                busy = false
                done(ok)
            }
        }
    }

    private fun download(context: Context) {
        val points = HashMap<String, String>()
        GZIPInputStream(context.assets.open(POINTS_ASSET)).bufferedReader().useLines { lines ->
            lines.filterNot { it.startsWith("#") }.forEach { line ->
                val tab = line.indexOf('\t')
                if (tab > 0) points[line.substring(0, tab)] = line.substring(tab + 1)
            }
        }
        val connection = URL(URL_DYNAMIC).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            if (connection.responseCode !=
                HttpURLConnection.HTTP_OK
            ) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            val parsed = connection.inputStream.bufferedReader().use { ChargeAvailability.parse(it) { p -> points[p] } }
            statuses = parsed
            fetchedAtMs = System.currentTimeMillis()
            Log.i(TAG, "Statuses of ${parsed.size} stations")
        } finally {
            connection.disconnect()
        }
    }

    /** [stations] with recent out-of-service ones marked, so the planner leaves them out. */
    fun mark(stations: List<StationOnRoute>, nowMs: Long = System.currentTimeMillis()): List<StationOnRoute> {
        val known = statuses
        if (known.isEmpty()) return stations
        return stations.map { s ->
            if (AvailabilityPolicy.outOfService(known[s.station.id], nowMs)) {
                s.copy(station = s.station.copy(availability = Availability.OUT_OF_SERVICE))
            } else {
                s
            }
        }
    }

    /** What may be shown for a stop reached in [etaS]; [Availability.UNKNOWN] unless recent and near. */
    fun shown(stationId: String, etaS: Double): Pair<Availability, Long?> {
        val s = statuses[stationId]
        val shown = AvailabilityPolicy.shown(s, System.currentTimeMillis(), etaS)
        return shown to s?.reportedAtMs?.takeIf { shown != Availability.UNKNOWN }
    }
}
