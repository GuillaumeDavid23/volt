package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.obd.LinkEvent
import fr.hexoria.volt.ev.obd.LinkLossKind
import fr.hexoria.volt.ev.obd.LinkLossReason
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.Outcome
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * What a tester's phone records, sent to the real server (tools/volt/telemetry) over a network that fails, then read
 * where the team reads it.
 */
class TesterFailuresServerTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private val dir = generateSequence(File(".").absoluteFile) { it.parentFile }
        .map { File(it, "tools/volt/telemetry") }.first { it.isDirectory }
    private val port = ServerSocket(0).use { it.localPort }
    private var server: Process? = null
    private var now = System.currentTimeMillis()

    private fun python(vararg args: String): Process? = runCatching {
        ProcessBuilder("python3", *args).directory(dir).redirectError(File(tmp.root, "log")).apply {
            environment() +=
                mapOf("DB_PATH" to File(tmp.root, "t.db").path, "PORT" to "$port", "PYTHONDONTWRITEBYTECODE" to "1")
        }.start()
    }.getOrNull()

    private fun client(role: String): String = python("manage.py", "add-$role", role)!!.inputStream.bufferedReader()
        .readText().substringAfter("token:").trim().substringBefore('\n')

    /** The HTTP status and the text of the answer; -1 without network. */
    private fun call(token: String, path: String, body: String? = null): Pair<Int, String> = try {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        code to (if (code < 400) c.inputStream else c.errorStream).bufferedReader().readText()
    } catch (@Suppress("SwallowedException") e: IOException) {
        -1 to ""
    }

    private fun startServer() {
        server = python("server.py")
        assumeTrue("python3 is missing", server != null)
        val until = System.currentTimeMillis() + 10_000
        while (call("", "/healthz").first != 200 && System.currentTimeMillis() < until) Thread.sleep(50)
    }

    private fun stopServer() {
        server?.destroy()
        server?.waitFor(5, TimeUnit.SECONDS)
    }

    @Before
    fun start() = startServer()

    @After
    fun stop() {
        VoltTelemetry.stop()
        stopServer()
    }

    /** One session of a tester: a map that fails to download, a route that fails, the adapter lost while driving. */
    private fun session(levels: Set<ConsentLevel>, queue: PersistentQueue) {
        VoltTelemetry.start(
            queue,
            TelemetryConsent.ofLevels(levels, now),
            "s-1",
            mapOf(
                "app_version" to "6.1",
                "version_code" to 30520101,
                "android_sdk" to 36,
                "device_model" to "SM-S948B",
            ),
        ) { now }
        VoltTelemetry.emit(TelemetryTypes.DOWNLOAD_ERROR, mapOf("kind" to "map", "reason" to "core_2"))
        RouteTimeline({ now }) { VoltTelemetry.emit(TelemetryTypes.ROUTE_BUILT, it) }.apply {
            buildStarted()
            failed()
        }
        val lost = LinkEvent(now, LinkLossReason.LINK_ERROR, LinkLossKind.ABNORMAL, moving = true, detail = "closed")
        VoltTelemetry.emit(TelemetryTypes.OBD_LINK, EnergyTelemetryFields.obdLinkLost(lost, "SPP"))
        VoltTelemetry.stop()
    }

    private fun agree(device: String, levels: Set<ConsentLevel>) {
        val ids = levels.joinToString(",") { "\"${it.id}\"" }
        val body = """{"levels":[$ids],"t":$now,"text_version":${ConsentLevels.TEXT_VERSION}}"""
        assertEquals(200, call(device, "/v1/me/consents", body).first)
    }

    private fun health(reader: String): Map<*, *> {
        val (code, text) = call(reader, "/v1/analysis/release-health?data=all")
        assertEquals(text, 200, code)
        return (MiniJson.parse(text) as List<*>).single() as Map<*, *>
    }

    private fun Map<*, *>.count(key: String) = (this[key] as Number).toInt()

    @Test
    fun failuresReachTheTeamOnceWhateverTheNetworkDoes() {
        val device = client("device")
        val reader = client("reader")
        val levels = setOf(ConsentLevel.TECH, ConsentLevel.NAV, ConsentLevel.ENERGY)
        agree(device, levels)
        val folder = tmp.newFolder()
        session(levels, PersistentQueue(folder))

        // A tunnel, then the application is closed: nothing is lost.
        stopServer()
        var loseAnswer = true
        fun send(body: String): SendResult = when (call(device, "/v1/ingest", body).first) {
            200 -> if (loseAnswer) SendResult.RETRY.also { loseAnswer = false } else SendResult.OK
            -1 -> SendResult.RETRY
            else -> SendResult.REJECTED
        }
        assertEquals(Outcome.BACKING_OFF, TelemetryUploader(PersistentQueue(folder), ::send, { now }).runOnce())
        startServer()

        // Opened again: the server stores the records but its answer is lost, so they are sent a second time.
        val queue = PersistentQueue(folder)
        val uploader = TelemetryUploader(queue, ::send, { now })
        assertEquals(Outcome.BACKING_OFF, uploader.runOnce())
        now += TelemetryUploader.MIN_BACKOFF_MS
        assertEquals(Outcome.SENT, uploader.runOnce())
        assertTrue(queue.closedSegments().isEmpty())
        assertEquals(0, uploader.rejectedSegments)

        val row = health(reader)
        for (key in listOf("sessions", "download_errors", "route_failed", "obd_lost")) {
            assertEquals(key, 1, row.count(key))
        }
    }

    @Test
    fun aLevelThatWasRefusedNeverLeavesThePhone() {
        val device = client("device")
        val reader = client("reader")
        agree(device, setOf(ConsentLevel.TECH))
        val queue = PersistentQueue(tmp.newFolder())
        session(setOf(ConsentLevel.TECH), queue)
        val sent = StringBuilder()
        val uploader = TelemetryUploader(queue, {
            sent.append(it)
            assertEquals(200, call(device, "/v1/ingest", it).first)
            SendResult.OK
        }, { now })
        assertEquals(Outcome.SENT, uploader.runOnce())
        assertFalse(sent.contains("route_built") || sent.contains("obd_link"))
        val row = health(reader)
        assertEquals(1, row.count("download_errors"))
        assertEquals(0, row.count("route_failed"))
        assertEquals(0, row.count("obd_lost"))
    }
}
