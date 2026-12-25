package fr.hexoria.volt.ev.telemetry

import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.obd.CurrentSign
import fr.hexoria.volt.ev.obd.ObdReading
import fr.hexoria.volt.ev.obd.PidConfidence
import fr.hexoria.volt.ev.obd.PolarityEnergy
import fr.hexoria.volt.ev.obd.PowerSample
import fr.hexoria.volt.ev.obd.Signal
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.Outcome
import fr.hexoria.volt.ev.telemetry.TelemetryUploader.SendResult
import fr.hexoria.volt.ev.voice.natural.MiniJson
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the app records against the real server (tools/volt/telemetry), so that the two cannot drift apart. */
class TelemetryServerTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private val dir = generateSequence(File(".").absoluteFile) { it.parentFile }
        .map { File(it, "tools/volt/telemetry") }.first { it.isDirectory }
    private val port = ServerSocket(0).use { it.localPort }
    private var server: Process? = null
    private lateinit var token: String

    private fun python(vararg args: String): Process? = runCatching {
        ProcessBuilder("python3", *args).directory(dir).redirectError(File(tmp.root, "log")).apply {
            environment() +=
                mapOf("DB_PATH" to File(tmp.root, "t.db").path, "PORT" to "$port", "PYTHONDONTWRITEBYTECODE" to "1")
        }.start()
    }.getOrNull()

    private fun call(method: String, path: String, body: String? = null, key: String = token): Pair<Int, String> = try {
        val c = URL("http://127.0.0.1:$port/v1/$path").openConnection() as HttpURLConnection
        c.requestMethod = method
        c.setRequestProperty("Authorization", "Bearer $key")
        if (body != null) {
            val gz = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(body.toByteArray()) } }
            c.doOutput = true
            c.setRequestProperty("Content-Encoding", "gzip")
            c.outputStream.use { gz.writeTo(it) }
        }
        val code = c.responseCode
        code to (if (code < 400) c.inputStream else c.errorStream).bufferedReader().readText()
    } catch (e: IOException) {
        0 to e.toString()
    }

    private fun json(text: String) = MiniJson.parse(text) as Map<*, *>

    private fun exported(kind: String) =
        call("GET", "me/export").second.lines().filter { it.isNotEmpty() }.map(::json).filter { it["kind"] == kind }

    @Before
    fun start() {
        val made = python("manage.py", "add-device", "essai")
        assumeTrue("python3 is missing", made != null)
        token = made!!.inputStream.bufferedReader().readText().substringAfter("token: ").substringBefore('\n').trim()
        server = python("server.py")
        val until = System.currentTimeMillis() + 10_000
        while (call("GET", "me").first == 0 && System.currentTimeMillis() < until) Thread.sleep(50)
        assertEquals(200, call("GET", "me").first)
    }

    @After
    fun stop() {
        VoltTelemetry.stop()
        server?.destroy()
        server?.waitFor(5, TimeUnit.SECONDS)
    }

    /** A guided trip with OBD2, through the recorder the app uses. The place is invented. */
    private fun drive(consent: TelemetryConsent, session: String): PersistentQueue {
        val queue = PersistentQueue(tmp.newFolder())
        var now = System.currentTimeMillis() - 3_600_000L
        VoltTelemetry.start(queue, consent, session, mapOf("app_version" to "6.1", "version_code" to 7)) { now }
        val trips = EnergyTripTelemetry({ type, fields -> VoltTelemetry.emit(type, fields) }, { "$session-trip" })
        val soc = TripSoc(37.0, DataOrigin.MEASURED)
        trips.navigationStarted(0L, TripVehicle("ab12", "PEUGEOT_E208_2020", 46.3, null, "energy-2.0"))
        trips.tick(5_000L, soc, TripPrediction(34.0, 31.0, 15_500.0, soc))
        VoltTelemetry.emit(TelemetryTypes.GPS, mapOf("lat" to 50.123456, "lon" to 2.5, "speed_mps" to 20.0))
        val read = { s: Signal, v: Double ->
            ObdReading(s, v, 0L, PidConfidence.SINGLE_SOURCE, DataOrigin.MEASURED, "ecmp")
        }
        val volts = read(Signal.PACK_VOLTAGE, 390.88)
        VoltTelemetry.emit(TelemetryTypes.OBD_SAMPLE, EnergyTelemetryFields.obdSample(volts))
        VoltTelemetry.emit(
            TelemetryTypes.ENERGY_SAMPLE,
            EnergyTelemetryFields.energySample(
                "$session-trip",
                read(Signal.SOC_DISPLAY, 36.5),
                PowerSample(1_000L, 8_000.0, 400.0, 20.0, 40L),
                PolarityEnergy(0.5, 0.1, 600.0, 0.0, 1.0),
                CurrentSign.DISCHARGE_POSITIVE,
            ),
        )
        VoltTelemetry.emit(TelemetryTypes.OBD_LINK, EnergyTelemetryFields.obdLinkUp(1_200L, "BLE"))
        now += 1_200_000L
        trips.recalculated("rebuilt", false, TripPrediction(33.0, 30.0, 9_000.0, soc))
        trips.navigationStopped(1_200_000L, TripSoc(33.0, DataOrigin.MEASURED), 15_300.0)
        VoltTelemetry.stop("test")
        return queue
    }

    private fun send(body: String, key: String = token): SendResult = when (call("POST", "ingest", body, key).first) {
        200 -> SendResult.OK
        401, 403 -> SendResult.AUTH_FAILED
        400, 413, 422 -> SendResult.REJECTED
        else -> SendResult.RETRY
    }

    @Test
    fun aTripIsStoredAsItWasRecordedThenErased() {
        val queue = drive(TelemetryConsent(enabled = true), "s1")
        val written = queue.closedSegments().flatMap { PersistentQueue.readSegment(it) }.map(::json)
        assertEquals(Outcome.AUTH_FAILED, TelemetryUploader(queue, { send(it, "wrong") }).runOnce())
        assertTrue("a refused key loses nothing", queue.closedSegments().isNotEmpty())

        var body = ""
        val uploader = TelemetryUploader(queue, { send(it.also { sent -> body = sent }) })
        assertEquals(Outcome.SENT, uploader.runOnce())
        assertEquals(0, uploader.rejectedSegments)
        val shape = { r: Map<*, *> -> Triple(r["t"], r["type"], r["f"]) }
        assertEquals(written.map(shape).toSet(), exported("record").map(shape).toSet())

        // The answer was lost and the phone sends the segment again.
        val again = json(call("POST", "ingest", body).second)
        assertEquals(0 to 0, (again["accepted"] as Number).toInt() to (again["rejected"] as Number).toInt())
        assertEquals(written.size, (again["duplicates"] as Number).toInt())
        assertEquals("6.1", exported("session").single()["app_version"])

        assertEquals(200, call("DELETE", "me/data").first)
        assertEquals(emptyList<Any>(), exported("record") + exported("session") + exported("trip"))
    }

    @Test
    fun theServerAppliesTheLevelsTheAppSends() {
        val chosen = setOf(ConsentLevel.ENERGY)
        val choice = ConsentLevels.choice(chosen, System.currentTimeMillis(), erase = false)
        assertEquals(200, call("POST", "me/consents", choice).first)
        assertEquals(listOf("energy"), json(call("GET", "me/consents").second)["levels"])
        // Both sides filter alike: nothing the app lets through is refused, and an app that forgot is stopped.
        val kept = drive(TelemetryConsent.ofLevels(chosen, 1L), "s2")
        val careless = drive(TelemetryConsent(enabled = true, location = LocationPrecision.PRECISE), "s3")
        listOf(kept, careless).forEach { assertEquals(Outcome.SENT, TelemetryUploader(it, ::send).runOnce()) }
        val records = exported("record").groupBy { (it["trip"] ?: "") as String }
        assertEquals(
            records.getValue("s2-trip").map { it["type"] to it["f"] }.toSet(),
            records.getValue("s3-trip").map { it["type"] to it["f"] }.map { (type, f) ->
                type to (f as Map<*, *>).mapValues { (k, v) -> if (k == "trip") "s2-trip" else v }
            }.toSet(),
        )
        exported("record").forEach { r ->
            assertFalse("$r", (r["f"] as Map<*, *>).keys.any { it == "lat" || it == "lon" })
        }
    }

    /** event_schema.json is what the server, the dashboard and the privacy file describe. */
    @Test
    fun everythingWrittenIsInThePublishedSchema() {
        val types = json(File(dir, "event_schema.json").readText())["types"] as Map<*, *>
        val declared = types.mapValues { (_, t) ->
            Regex("[a-z][a-z0-9_]*").findAll(((t as Map<*, *>)["fields"] as List<*>).joinToString(" "))
                .map { it.value }.toSet()
        }
        val constants = TelemetryTypes::class.java.declaredFields.filter { it.type == String::class.java }
            .map { it.get(null) as String }
        assertEquals(emptySet<String>(), constants.toSet() - declared.keys)
        val queue = drive(TelemetryConsent(enabled = true, location = LocationPrecision.PRECISE), "s4")
        val missing = queue.closedSegments().flatMap { PersistentQueue.readSegment(it) }.map(::json).flatMap { r ->
            ((r["f"] as Map<*, *>).keys - declared.getValue(r["type"])).map { "${r["type"]}.$it" }
        }
        assertEquals(emptySet<String>(), missing.toSet())
    }
}
