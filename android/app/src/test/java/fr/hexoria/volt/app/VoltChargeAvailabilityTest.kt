package fr.hexoria.volt.app

import android.os.Looper
import fr.hexoria.volt.app.ui.VoltTripPanel
import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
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

    private fun serve(vararg rows: String, sha: String? = null, madeMs: Long = now) {
        val text = "#volt-chargers-1\tproduced_s=${madeMs / 1000}\nstation\tfree\toccupied\tout\tunknown\tfast_free\t" +
            "fast_occupied\tfast_out\tfast_unknown\tchanged_min\tnetwork_min\tfast_changed_min\n" +
            rows.joinToString("\n") { it.replace(' ', '\t') }
        val data = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }
            .toByteArray()
        val real = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
        VoltChargeAvailability.fetch = { url ->
            asked += url
            if (url.endsWith(".json")) {
                """{"file": "chargers-FR-1.tsv.gz", "sha256": "${sha ?: real}"}""".toByteArray()
            } else {
                data
            }
        }
    }

    private fun load(atMs: Long = now): Boolean {
        var came = false
        VoltChargeAvailability.keepFresh(app, atMs) { came = true }
        while (VoltChargeAvailability.busy) {
            Thread.sleep(5)
            shadowOf(Looper.getMainLooper()).idle()
        }
        return came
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

    @Test
    fun theNextStopReportedOutOfServiceIsToldOnceWhileDriving() {
        serve("A 1 0 2 0 0 0 2 0 30 1 30", "B 2 0 0 0 2 0 0 0 30 1 30")
        load()
        val told = mutableListOf<DriverNotice>()
        val listen: (DriverNotice) -> Unit = { told += it }
        DriverQuestions.board.addNoticeListener(listen)
        try {
            VoltNextStopStatus.check(app, null)
            VoltNextStopStatus.check(app, "B")
            assertTrue("a charger that works is not a word", told.isEmpty())
            repeat(3) { VoltNextStopStatus.check(app, "A") }
            assertEquals(listOf(DriverNotice.CHARGER_OUT), told)
            VoltNextStopStatus.reset()
            VoltNextStopStatus.check(app, "A")
            assertEquals("another trip", 2, told.size)
        } finally {
            DriverQuestions.board.removeNoticeListener(listen)
            VoltNextStopStatus.reset()
        }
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

    @Test
    fun withoutTheServerNothingIsSaidNorAskedAgainAtOnce() {
        VoltChargeAvailability.fetch = {
            asked += it
            throw IOException("HTTP 404")
        }
        assertFalse(load())
        assertEquals("disponibilité inconnue", words("A"))
        load(System.currentTimeMillis() + 6 * 60_000)
        assertEquals("a server that does not answer is left alone for a while", 1, asked.size)
        serve("A 1 0 0 0 1 0 0 0 1 1 1", sha = "0".repeat(64))
        assertFalse("a damaged file", load(System.currentTimeMillis() + 16 * 60_000))
        assertFalse(VoltChargeAvailability.live)
    }
}
