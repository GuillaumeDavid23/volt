package fr.hexoria.volt.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.AvailabilityPolicy
import fr.hexoria.volt.ev.charge.ChargeAvailability
import fr.hexoria.volt.ev.charge.LiveChargers
import fr.hexoria.volt.ev.charge.StationStatus
import fr.hexoria.volt.ev.charge.StatusShown
import fr.hexoria.volt.ev.tables.DataTable
import fr.hexoria.volt.ev.trip.PrepState
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import org.json.JSONObject

/**
 * Charger statuses of the national file (IRVE dynamique, Licence Ouverte 2.0). VoltNav's server makes a small file of
 * it (tools/volt/chargers_live, about 300 kB for the whole country), read on its own while a trip with charges is
 * prepared or driven: nothing sent says which charger is looked at. Without the server, the file of QualiCharge is
 * downloaded only when the driver asks (about 7 MB). Used under [AvailabilityPolicy]: a recent « out of service »
 * keeps a charger out of the plan; « free » is shown only as a recent report for a near stop, never as a promise.
 */
object VoltChargeAvailability {
    private const val TAG = "VoltAvailability"
    private const val URL_DYNAMIC = "https://proxy.transport.data.gouv.fr/resource/qualicharge-irve-dynamique"
    internal const val LIVE_URL = "https://volt.hexoria.fr/bornes/"
    private const val INDEX = "chargers-FR.json"
    private const val TIMEOUT_MS = 30_000
    private const val LIVE_TIMEOUT_MS = 10_000

    /** The server makes a file every three minutes. */
    private const val LIVE_EVERY_MS = 5 * 60_000L
    private const val LIVE_RETRY_MS = 15 * 60_000L

    /** Ten times the size of today: anything larger is not this file. */
    private const val LIVE_MAX_BYTES = 3_000_000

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

    /** Changed when a plan is worth making again, not at each file: the trip would change under the driver's eyes. */
    @Volatile
    var planVersion = 0
        private set

    /** The statuses come from VoltNav's server. */
    @Volatile
    var live = false
        private set

    @Volatile
    var busy = false
        private set

    /** The driver asked: the national file will do if the server does not answer. */
    @Volatile
    private var nationalAsked = false
    private var liveTriedMs = 0L
    private var liveFailed = false

    /** The body of an address of the server, replaced by the tests. */
    internal var fetch: (String) -> ByteArray = ::httpBytes

    /** Main thread: who asked during the running download; each one gets its answer. */
    private val waiting = mutableListOf<(Boolean) -> Unit>()

    /** A trip with charges is prepared: its stops are looked at again, and one that broke down is left out. */
    fun init(context: Context) = VoltTripPrep.addListener {
        if (chargers().isNotEmpty()) {
            keepFresh(context) {
                if (anyBroken(chargers())) {
                    planVersion++
                    VoltTripPrep.onInputsChanged()
                } else {
                    VoltTripPrep.notifyChanged()
                }
            }
        }
    }

    private fun chargers(): List<String> = (VoltTripPrep.prep.state as? PrepState.Ready)?.plan
        ?.takeIf { VoltTripPrep.applies() }?.stops.orEmpty().map { it.stationOnRoute.station.id }

    /** The driver asks. Main thread. A call during a download waits for it instead of being dropped. */
    fun refresh(context: Context, done: (Boolean) -> Unit) {
        nationalAsked = true
        start(context, done)
    }

    /**
     * Statuses young enough for the trip under way, from the server only. Main thread; called as often as wanted.
     * [done] only when new ones came.
     */
    fun keepFresh(context: Context, nowMs: Long = System.currentTimeMillis(), done: () -> Unit) {
        val every = if (liveFailed) LIVE_RETRY_MS else LIVE_EVERY_MS
        if (busy || nowMs - liveTriedMs in 0 until every) return
        start(context) { if (it) done() }
    }

    private fun start(context: Context, done: (Boolean) -> Unit) {
        waiting += done
        if (busy) return
        busy = true
        liveTriedMs = System.currentTimeMillis()
        val app = context.applicationContext
        worker.execute {
            val fromServer = runCatching { downloadLive() }
                .onFailure { Log.w(TAG, "No statuses from the server: ${it.message}") }
                .isSuccess
            val ok = fromServer || (
                nationalAsked && runCatching { download(app) }
                    .onFailure { Log.w(TAG, "Availability not downloaded", it) }
                    .isSuccess
                )
            main.post {
                busy = false
                liveFailed = !fromServer
                if (nationalAsked && ok) planVersion++
                nationalAsked = false
                val answered = waiting.toList()
                waiting.clear()
                answered.forEach { it(ok) }
            }
        }
    }

    private fun downloadLive() {
        val index = JSONObject(String(fetch(LIVE_URL + INDEX), Charsets.UTF_8))
        val name = index.getString("file")
        require(FILE.matches(name)) { "unexpected file name" }
        val data = fetch(LIVE_URL + name)
        val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        require(sha == index.getString("sha256")) { "file does not match its index" }
        val read = GZIPInputStream(data.inputStream()).bufferedReader().use(LiveChargers::parse)
        require(!read.isNullOrEmpty()) { "unknown format" }
        statuses = read
        live = true
        fetchedAtMs = System.currentTimeMillis()
        Log.i(TAG, "Statuses of ${read.size} stations from the server")
    }

    private val FILE = Regex("chargers-FR-[0-9]{1,12}\\.tsv\\.gz")

    private fun httpBytes(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = LIVE_TIMEOUT_MS
            connection.readTimeout = LIVE_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val out = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val block = ByteArray(1 shl 14)
                while (true) {
                    val n = input.read(block)
                    if (n < 0) break
                    out.write(block, 0, n)
                    if (out.size() > LIVE_MAX_BYTES) throw IOException("file too large")
                }
            }
            return out.toByteArray()
        } finally {
            connection.disconnect()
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
            live = false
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

    private fun fastCar(): Boolean =
        VoltVehicle.planningProfile().connectors.any { it == Connector.CCS || it == Connector.CHADEMO }

    /** Reported out of service now, for a car that leaves in [leadS]: a fault of today may be repaired by then. */
    private fun broken(status: StationStatus?, nowMs: Long, leadS: Double): Boolean =
        if (leadS > AvailabilityPolicy.SHOW_MAX_ETA_S) {
            leadS <= DAY_S && AvailabilityPolicy.lastingFault(status, nowMs)
        } else {
            AvailabilityPolicy.outOfService(status, nowMs)
        }

    /** [stations] with recent out-of-service ones marked, so the planner leaves them out. */
    fun mark(stations: List<StationOnRoute>, nowMs: Long = System.currentTimeMillis()): List<StationOnRoute> {
        val known = statuses
        if (known.isEmpty()) return stations
        val fastCar = fastCar()
        val leadS = VoltDeparture.leadS()
        return stations.map { s ->
            if (broken(known[s.station.id]?.seenBy(fastCar), nowMs, leadS)) {
                s.copy(station = s.station.copy(availability = Availability.OUT_OF_SERVICE))
            } else {
                s
            }
        }
    }

    /** What the line of a stop reached in [etaS] says: a recent report for a near stop, or why not. */
    fun explain(stationId: String, etaS: Double, nowMs: Long = System.currentTimeMillis()): StatusShown =
        AvailabilityPolicy.explain(
            statuses[stationId]?.seenBy(fastCar()),
            fetchedAtMs != null,
            nowMs,
            etaS + VoltDeparture.leadS(),
        )

    /** One of the stations [ids] of a plan is now reported out of service. */
    internal fun anyBroken(ids: Collection<String>, nowMs: Long = System.currentTimeMillis()): Boolean {
        val fastCar = fastCar()
        return ids.any { broken(statuses[it]?.seenBy(fastCar), nowMs, VoltDeparture.leadS()) }
    }

    internal fun forgetForTests() {
        statuses = emptyMap()
        fetchedAtMs = null
        live = false
        liveTriedMs = 0L
        liveFailed = false
        fetch = ::httpBytes
    }

    private const val DAY_S = 24 * 3600.0
}
