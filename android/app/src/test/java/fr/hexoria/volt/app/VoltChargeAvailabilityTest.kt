package fr.hexoria.volt.app

import android.net.ConnectivityManager
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import fr.hexoria.volt.app.tables.VoltTables
import fr.hexoria.volt.app.ui.VoltTripPanel
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.tables.DataTable
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The files of VoltNav's server with [rows], columns separated by a space, as [VoltChargeAvailability] reads them. */
internal fun serveChargerStates(
    rows: List<String>,
    madeMs: Long = System.currentTimeMillis(),
    sha: String? = null,
    onAsked: (String) -> Unit = {},
) {
    val text = "#volt-chargers-1\tproduced_s=${madeMs / 1000}\nstation\tfree\toccupied\tout\tunknown\tfast_free\t" +
        "fast_occupied\tfast_out\tfast_unknown\tchanged_min\tnetwork_min\tfast_changed_min\n" +
        rows.joinToString("\n") { it.replace(' ', '\t') }
    val data = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }
        .toByteArray()
    val real = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    VoltChargeAvailability.fetch = { url, _ ->
        onAsked(url)
        if (url.endsWith(".json")) {
            """{"file": "chargers-FR-1.tsv.gz", "sha256": "${sha ?: real}", "produced_s": ${madeMs / 1000}}"""
                .toByteArray()
        } else {
            data
        }
    }
}

/** The statuses made by VoltNav's server, from the download to the words shown. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fr", application = VoltAppStartTest.NoCoreApplication::class)
class VoltChargeAvailabilityTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()
    private val asked = mutableListOf<String>()

    @Before
    @After
    fun clean() {
        VoltGarage.resetForTests()
        VoltChargeAvailability.forgetForTests()
    }

    private fun serve(vararg rows: String, sha: String? = null, madeMs: Long = now) =
        serveChargerStates(rows.toList(), madeMs, sha) { asked += it }

    private fun load(atMs: Long = now): Boolean {
        var came = false
        VoltChargeAvailability.keepFresh(app, atMs) { came = true }
        await()
        return came
    }

    private fun await() {
        while (VoltChargeAvailability.busy) {
            Thread.sleep(5)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun ask(): Boolean? {
        var answer: Boolean? = null
        VoltChargeAvailability.refresh(app) { answer = it }
        await()
        return answer
    }

    private fun words(id: String, km: Int = 10) = VoltTripPanel.availability(app, id, km)

    private fun on(id: String) = StationOnRoute(
        ChargingStation(
            id = id,
            name = id,
            lat = 47.0,
            lon = 5.0,
            maxPowerKw = 150.0,
            connectors = setOf(Connector.CCS),
            source = "test",
        ),
        routeKm = 10.0,
        detourKm = 0.0,
    )

    @Test
    fun theStopSaysHowManyFastPlugsAreFreeAndSinceWhenItIsKnown() {
        serve(
            "A 5 1 0 0 3 1 0 0 420 2 420",
            "B 2 2 0 0 0 2 0 0 5 2 5",
            "C 1 0 0 0 0 0 0 0 5 2 5",
            "D 3 1 0 0 3 1 0 0 1 90 1",
        )
        assertTrue(load())
        assertTrue(words("A").startsWith("3 prises rapides signalées libres sur 4 · dernier changement "))
        assertTrue(words("B").startsWith("aucune prise rapide signalée libre sur 2 · "))
        assertTrue(words("C").startsWith("1 prise signalée libre sur 1 · "))
        assertTrue("its network went silent", words("D").startsWith("statut trop ancien"))
        assertEquals("disponibilité inconnue", words("E"))
        assertTrue("reached too late to say", words("A", km = 200).startsWith("statut non utilisé"))
    }

    /** Second review of 6.2: a state of several weeks was shown « 2 min ago » because its network was active. */
    @Test
    fun anOldStateOnAnActiveNetworkNeverPassesForFresh() {
        serve("A 3 1 0 0 3 1 0 0 180 2 180", "B 3 1 0 0 3 1 0 0 2 2 43200", "C 0 0 2 0 0 0 2 0 180 2 180")
        load()
        val seen = words("A")
        val changed = seen.substringAfter(" · dernier changement ").substringBefore(" · ")
        assertTrue(seen, seen.startsWith("3 prises rapides signalées libres sur 4 · dernier changement "))
        assertTrue(seen, seen.endsWith(" · réseau actualisé il y a 2 min"))
        val brief = VoltTripPanel.availability(app, "A", 10, brief = true)
        assertEquals("in the list, the age of the plugs", seen.substringBefore(" · réseau"), brief)
        assertFalse("three hours, not two minutes: $seen", "2 min" in changed)
        assertEquals("a month ago, on an active network", "disponibilité inconnue", words("B"))
        assertTrue(words("C"), words("C").startsWith("signalée hors service · dernier changement "))
    }

    @Test
    fun aBrokenChargerIsLeftOutOfThePlan() {
        serve("A 1 0 2 0 0 0 2 0 30 1 30", "B 2 0 0 0 2 0 0 0 30 1 30")
        load()
        val marked = VoltChargeAvailability.mark(listOf(on("A"), on("B"), on("C")))
        assertEquals(
            listOf("A"),
            marked.filter { it.station.availability == Availability.OUT_OF_SERVICE }
                .map { it.station.id },
        )
        assertTrue(VoltChargeAvailability.anyBroken(listOf("B", "A")))
        assertFalse(VoltChargeAvailability.anyBroken(listOf("B", "C")))
    }

    @Test
    fun theFileIsReadAgainOnlyOnceItIsOld() {
        serve("A 1 0 0 0 1 0 0 0 1 1 1")
        val before = VoltChargeAvailability.planVersion
        load()
        assertEquals(2, asked.size)
        assertFalse(load(System.currentTimeMillis() + 60_000))
        assertEquals(2, asked.size)
        assertTrue(load(System.currentTimeMillis() + 6 * 60_000))
        assertEquals(4, asked.size)
        assertTrue(
            "nothing says which charger is looked at",
            asked.all {
                it.startsWith(VoltChargeAvailability.LIVE_URL)
            },
        )
        assertEquals("a file that came by itself never changes the plan", before, VoltChargeAvailability.planVersion)
    }

    /** Emulator campaign, 29/12: « Démarrer » stayed grey for half a minute, the trip was planned again for nothing. */
    @Test
    fun askingPlansAgainOnlyWhenAStationOfTheTripBrokeDownOrIsBack() {
        fun changes(vararg rows: String): Boolean {
            serve(*rows)
            val before = VoltChargeAvailability.planVersion
            assertEquals(true, ask())
            return VoltChargeAvailability.planVersion != before
        }
        val free = "A 2 0 0 0 2 0 0 0 5 1 5"
        val broken = "B 0 0 2 0 0 0 2 0 30 1 30"
        VoltChargeAvailability.plannedAmong(listOf(on("A"), on("B")))
        assertFalse("the first statuses, nothing broken", changes(free))
        val taken = "A 0 2 0 0 0 2 0 0 1 1 1"
        assertFalse("taken since, one down elsewhere", changes(taken, "Z 0 0 1 0 0 0 1 0 5 1 5"))
        assertTrue("one of the trip broke down", changes(free, broken))
        VoltChargeAvailability.plannedAmong(listOf(on("A"), on("B")))
        assertFalse("already left out", changes(free, broken))
        assertTrue("it works again", changes(free, "B 2 0 0 0 2 0 0 0 1 1 1"))
    }

    /** What came by itself did not change the plan: the driver who asks next still gets it. */
    @Test
    fun aBreakdownReadWithoutAskingIsNotLostForTheDriverWhoAsks() {
        VoltChargeAvailability.plannedAmong(listOf(on("A"), on("B")))
        serve("A 0 0 2 0 0 0 2 0 30 1 30")
        load()
        val before = VoltChargeAvailability.planVersion
        assertEquals(true, ask())
        assertEquals(before + 1, VoltChargeAvailability.planVersion)
    }

    @Test
    fun withoutTheServerNothingIsSaidNorAskedAgainAtOnce() {
        refuse()
        assertFalse(load())
        assertEquals("disponibilité inconnue", words("A"))
        load(System.currentTimeMillis() + 4 * 60_000)
        assertEquals("a server that does not answer is left alone for a while", 1, asked.size)
        serve("A 1 0 0 0 1 0 0 0 1 1 1", sha = "0".repeat(64))
        assertFalse("a damaged file", load(System.currentTimeMillis() + 6 * 60_000))
        assertFalse(VoltChargeAvailability.live)
    }

    private fun refuse() {
        VoltChargeAvailability.fetch = { url, _ ->
            asked += url
            throw IOException("HTTP 404")
        }
    }

    /** A server gone while driving: what it said grows old on screen, it is neither lost nor refreshed. */
    @Test
    fun aServerThatStopsLeavesTheLastStatusesToGrowOld() {
        serve("A 1 0 0 0 1 0 0 0 1 1 1", "B 0 0 2 0 0 0 2 0 30 1 30")
        load()
        refuse()
        assertFalse(load(now + 6 * 60_000))
        assertTrue(words("A"), words("A").startsWith("1 prise rapide signalée libre sur 1"))
        assertTrue("still left out of the plan", VoltChargeAvailability.anyBroken(listOf("B")))
        assertFalse("but not for ever", VoltChargeAvailability.anyBroken(listOf("B"), now + 3 * 3600_000L))
    }

    @Test
    fun aSilentNetworkIsGivenUpAndWhatItBringsLaterIsDropped() {
        val started = CountDownLatch(1)
        val silent = CountDownLatch(1)
        val gone = CountDownLatch(1)
        VoltChargeAvailability.nationalUrl = "http://127.0.0.1:1/"
        VoltChargeAvailability.fetch = { _, _ ->
            started.countDown()
            silent.await()
            gone.countDown()
            throw IOException("too late")
        }
        val answers = mutableListOf<Boolean>()
        VoltChargeAvailability.keepFresh(app, now) { answers += true }
        VoltChargeAvailability.refresh(app) { answers += it }
        assertTrue(started.await(WAIT_S, TimeUnit.SECONDS))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(VoltChargeAvailability.LIMIT_MS - 1))
        assertTrue(answers.isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1))
        assertEquals("the driver has an answer", listOf(false), answers)
        assertFalse(VoltChargeAvailability.busy)

        serve("A 1 0 0 0 1 0 0 0 1 1 1")
        assertEquals("the one given up does not hold the next one", true, ask())
        silent.countDown()
        assertTrue(gone.await(WAIT_S, TimeUnit.SECONDS))
        Thread.sleep(50)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("answered once", listOf(false), answers)
        assertTrue(VoltChargeAvailability.live)
    }

    /** Emulator campaign, 29/12: nothing wrote the line again on a sheet left open without a network. */
    @Test
    fun aSheetLeftOpenIsWrittenAgainAsTimeGoesBy() {
        serve("A 1 0 0 0 1 0 0 0 1 1 1")
        load()
        var written = 0
        val listener = {
            written++
            Unit
        }
        VoltTripPrep.addListener(listener)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        val screen = owner.lifecycle
        screen.currentState = Lifecycle.State.CREATED
        try {
            VoltChargeAvailability.growOldOnScreen(owner)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
            assertEquals("not on screen", 0, written)
            screen.currentState = Lifecycle.State.STARTED
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(16))
            assertTrue("$written", written in 32..34)
            screen.currentState = Lifecycle.State.CREATED
            val before = written
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
            assertEquals("no more once hidden", before, written)
        } finally {
            VoltTripPrep.removeListener(listener)
        }
    }

    @Test
    fun anOlderFileNeverReplacesANewerOne() {
        serve("A 1 0 0 0 1 0 0 0 1 1 1")
        load()
        serve("A 0 1 0 0 0 1 0 0 1 1 1", madeMs = now - 10 * 60_000)
        assertFalse(load(now + 6 * 60_000))
        assertTrue(words("A"), words("A").startsWith("1 prise rapide signalée libre sur 1"))
    }

    @Test
    fun theFirstCallBackOnlineAsksAtOnceAfterAFailure() {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val network = shadowOf(manager)

        @Suppress("DEPRECATION")
        val connected = manager.activeNetworkInfo
        refuse()
        load()
        network.setActiveNetworkInfo(null)
        serve("A 1 0 0 0 1 0 0 0 1 1 1")
        assertFalse(load(now + 60_000))
        assertEquals("nothing is tried without a network", 1, asked.size)
        network.setActiveNetworkInfo(connected)
        assertTrue(load(now + 61_000))
        network.setActiveNetworkInfo(null)
        load(now + 62_000)
        network.setActiveNetworkInfo(connected)
        assertFalse("fresh statuses are not asked again after a tunnel", load(now + 63_000))
    }

    /** The server answers, but its own source stopped: the driver who asks gets the national file. */
    @Test
    fun aDriverWhoAsksDoesNotGetTheOldFileOfTheServer() {
        val (point, station) = VoltTables.open(app, DataTable.CHARGE_POINTS).bufferedReader().useLines { lines ->
            lines.first { !it.startsWith("#") }.split('\t')
        }
        serve("$station 1 0 0 0 1 0 0 0 1 1 1", madeMs = now - 40 * 60_000)
        load()
        assertTrue(words(station), words(station).startsWith("statut trop ancien"))
        val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssxxx").withZone(ZoneOffset.UTC)
            .format(Instant.now().minusSeconds(120))
        val csv = "id_pdc_itinerance,etat_pdc,occupation_pdc,horodatage\n$point,en_service,occupe,$time\n"
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        thread {
            server.accept().use { socket ->
                val asking = socket.getInputStream().bufferedReader()
                while (!asking.readLine().isNullOrEmpty()) Unit
                val head = "HTTP/1.1 200 OK\r\nContent-Length: ${csv.length}\r\nConnection: close\r\n\r\n"
                socket.getOutputStream().write((head + csv).toByteArray())
            }
        }
        VoltChargeAvailability.nationalUrl = "http://127.0.0.1:${server.localPort}/"
        assertEquals(true, ask())
        server.close()
        assertFalse(VoltChargeAvailability.live)
        assertFalse(words(station), words(station).startsWith("statut trop ancien"))
        assertFalse(words(station), words(station).startsWith("disponibilité inconnue"))
    }

    private companion object {
        const val WAIT_S = 30L
    }
}
