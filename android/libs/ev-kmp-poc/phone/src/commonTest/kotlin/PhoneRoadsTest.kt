package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.alerts.AlertKind
import fr.hexoria.volt.ev.traffic.NationalTrafficFile
import fr.hexoria.volt.ev.traffic.RoadEventShown
import java.io.File
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Traffic, danger zones and alerts on a road due north from 45° N on the meridian of 2° E. No real place. */
class PhoneRoadsTest {
    private var now = 1_780_000_000_000L
    private val nowS get() = now / 1000
    private val folder = File("/tmp/volt-roads-${Random.nextLong().toULong()}").apply { mkdirs() }.path
    private val tasks = ArrayDeque<() -> Unit>()

    private fun settle() {
        while (tasks.isNotEmpty()) tasks.removeFirst()()
    }

    private inner class Map : PhoneMap {
        var stops = emptyList<PhonePoint>()

        override fun points() = stops

        override fun roadChoice() = ""

        override fun removeStop(index: Int) = Unit

        override fun addStop(stop: PhoneStop) = Unit

        override fun addFuelStop(stop: PhoneRefuelStop) = Unit

        override fun build() = Unit

        override fun variants(): DoubleArray? = null

        override fun builtRoute(): DoubleArray? = null

        override fun variantRoads() = emptyList<List<String>>()

        override fun variantProfile(index: Int): DoubleArray? = null

        override fun selectVariant(index: Int) = false

        override fun access(asked: DoubleArray, budgetS: Double, waitS: Double): DoubleArray? = null

        override fun minuteOfWeek() = 0

        override fun background(work: () -> Unit) {
            tasks += work
        }

        override fun main(work: () -> Unit) {
            tasks += work
        }
    }

    private inner class Roads : PhoneTrafficMap {
        var marks = emptyList<PhoneRoadMark>()
        var draws = 0
        var avoided = emptyList<String>()

        /** The road itself, in segments of one kilometre, one way to the north. */
        override fun carRoads(from: PhoneTripPlace, to: PhoneTripPlace, marginM: Double): List<String> {
            val points = (0..40).joinToString(";") { "${45.0 + it / KM},2.0" }
            return listOf("France_Test\t261223\t7\tFR:A-road/A 13\t1\t0\t$points")
        }

        override fun show(marks: List<PhoneRoadMark>) {
            this.marks = marks
            draws++
        }

        override fun avoidedClosures() = avoided

        override fun closuresFolder() = folder
    }

    private class Speaker : PhoneSpeaker {
        val said = ArrayList<String>()
        var on = true
        var busy = false
        var toTurn = 5_000.0

        override fun isOn() = on

        override fun isSpeaking() = busy

        override fun metersToTurn() = toTurn

        override fun speak(text: String) {
            said += text
        }
    }

    private val map = Map()
    private val roads = Roads()
    private val speaker = Speaker()
    private val phone = VoltPhone(folder) { now }
    private val traffic = phone.trafficOn(map, roads)
    private val closures = File(folder, "volt_closures.tsv")

    @AfterTest
    fun clean() {
        VoltVehicle.setNavigating(false, now)
        File(folder).deleteRecursively()
    }

    private fun event(
        id: String,
        km: Double,
        category: String = "accident",
        closed: Boolean = false,
        certainty: String = "certain",
        startS: Long? = null,
        direction: String = "",
        toKm: Double? = null,
        lon: Double = 2.0,
    ): String {
        val points = listOfNotNull(km, toKm).joinToString("|") { "${45.0 + it / KM},$lon" }
        return listOf(
            id, 1, "bf", "DIR Test", category, "", if (closed) 1 else 0, certainty, "active", startS ?: "", "", "high",
            "A0013", direction, "", points, nowS - 120, "",
        ).joinToString("\t")
    }

    private fun install(vararg events: String, validForS: Long = 1200) {
        val head = "#volt-traffic-1\tproduced_s=$nowS"
        val text = (listOf(head, NationalTrafficFile.COLUMNS.joinToString("\t")) + events).joinToString("\n")
        val file = File(folder, "download")
        GZIPOutputStream(file.outputStream()).use { it.write(text.encodeToByteArray()) }
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
        val sha = digest.joinToString("") { it.toUByte().toString(16).padStart(2, '0') }
        traffic.install(file.path, sha, nowS + validForS)
        traffic.load()
        settle()
    }

    private fun drive(km: Int = 40) {
        phone.routeBuilt(
            DoubleArray((km + 1) * 5) { i ->
                val at = (i / 5).toDouble()
                when (i % 5) {
                    0 -> 45.0 + at / KM
                    1 -> 2.0
                    2 -> at * 1000
                    3 -> at * 40
                    else -> 50.0
                }
            },
        )
        phone.setNavigating(true)
    }

    private fun follow(passedKm: Double, remainingS: Double = 3_600.0) {
        traffic.follow(passedKm * 1000, remainingS)
        settle()
        traffic.follow(passedKm * 1000, remainingS)
    }

    @Test
    fun theEventsAheadAreToldInOrderWithTheirDoubts() {
        traffic.isOn = true
        install(
            event("behind", 2.0),
            event("later", 30.0, category = "works", startS = nowS + 1800),
            event("doubt", 12.0, category = "queue", certainty = "probable"),
            event("other", 9.0, direction = "southBound"),
            event("away", 10.0, lon = 2.1),
        )
        drive()
        follow(5.0)
        assertEquals(listOf("other", "doubt", "later"), traffic.ahead.map { it.id })
        assertEquals(listOf("doubt", "later"), traffic.near.map { it.id })
        val doubt = traffic.near.first()
        assertEquals(PhoneRoadKind.QUEUE, doubt.kind)
        assertEquals(RoadEventShown.UNCONFIRMED, doubt.shown)
        assertEquals("A13", doubt.road)
        assertEquals(7.0, doubt.aheadKm, 0.05)
        assertEquals(PhoneRoadSide.UNKNOWN, doubt.side)
        assertEquals((nowS - 120) * 1000, doubt.seenMs)
        assertEquals("Information fournie par DIR Test · 10:00", doubt.attribution("10:00"))
        assertEquals(RoadEventShown.PLANNED, traffic.near.last().shown)
    }

    @Test
    fun everyEventIsDrawnOnceAndTakenOffAtTheEnd() {
        traffic.isOn = true
        install(event("near", 10.0), event("away", 10.0, lon = 2.5), event("note", 11.0, category = "speed"))
        drive()
        follow(0.0)
        assertEquals(listOf("near" to true, "away" to false), roads.marks.map { it.event.id to it.isOnRoute })
        val draws = roads.draws
        follow(1.0)
        assertEquals(draws, roads.draws)
        now += 60_000
        follow(1.0)
        assertEquals(draws + 1, roads.draws)
        phone.setNavigating(false)
        assertTrue(roads.marks.isEmpty())
        assertTrue(traffic.ahead.isEmpty())
    }

    @Test
    fun anOldFileIsNeverAnnounced() {
        traffic.isOn = true
        install(event("near", 9.0), validForS = 60)
        drive()
        follow(0.0)
        assertNotNull(traffic.nextAlert())
        assertNull(traffic.nextAlert())
        now += 120_000
        follow(0.0)
        assertEquals(RoadEventShown.STALE, traffic.ahead.single().shown)
        assertTrue(traffic.near.isEmpty())
    }

    @Test
    fun theFileComesBackWithItsValidity() {
        traffic.isOn = true
        install(event("near", 10.0))
        drive()
        val again = phone.trafficOn(map, roads)
        again.isOn = true
        settle()
        phone.routeBuilt(doubleArrayOf(45.0, 2.0, 0.0, 0.0, 0.0, 45.36, 2.0, 40_000.0, 1_600.0, 0.0))
        again.follow(0.0, 1_600.0)
        settle()
        again.follow(0.0, 1_600.0)
        assertEquals(RoadEventShown.CONFIRMED, again.ahead.single().shown)
    }

    @Test
    fun aRouteMadeAgainForgetsTheDistancesOfTheLast() {
        traffic.isOn = true
        install(event("near", 10.0))
        drive()
        follow(0.0)
        assertEquals(1, traffic.ahead.size)
        drive(5)
        assertTrue(traffic.ahead.isEmpty())
        follow(0.0)
        assertTrue(traffic.ahead.isEmpty())
    }

    @Test
    fun aDamagedFileLeavesTheLastOne() {
        traffic.isOn = true
        install(event("near", 10.0))
        val bad = File(folder, "bad").apply { writeText("nothing") }
        assertFailsWith<Exception> { traffic.install(bad.path, "00", nowS + 9_999) }
        traffic.load()
        settle()
        drive()
        follow(0.0)
        assertEquals("near", traffic.ahead.single().id)
    }

    @Test
    fun aSureClosureIsWrittenForTheRouterAndRemovedWhenOff() {
        traffic.isOn = true
        install(
            event("closed", 10.0, category = "closure", closed = true, direction = "northBound", toKm = 14.0),
            event("maybe", 20.0, category = "closure", closed = true, certainty = "probable", toKm = 24.0),
        )
        val lines = closures.readText().trim().lines()
        assertTrue(lines.first().startsWith("#volt-closures-1\t"))
        assertTrue(lines.size > 2)
        assertTrue(lines.drop(2).all { it.startsWith("closed\tA13\tFrance_Test\t261223\t7\t") })
        traffic.isOn = false
        settle()
        assertFalse(closures.exists())
        drive()
        follow(0.0)
        assertTrue(roads.marks.isEmpty() && traffic.ahead.isEmpty())
    }

    @Test
    fun theClosureAvoidedIsToldForAMomentWhileDriving() {
        traffic.isOn = true
        install(event("closed", 10.0, closed = true))
        assertNull(traffic.avoided())
        roads.avoided = listOf("closed")
        assertEquals(listOf("A13"), traffic.avoided()?.roads)
        drive()
        assertEquals((nowS - 120) * 1000, traffic.avoidedWhileDriving()?.seenMs)
        now += 61_000
        assertNull(traffic.avoidedWhileDriving())
        assertNotNull(traffic.avoided())
        phone.setNavigating(false)
        drive()
        assertNotNull(traffic.avoidedWhileDriving())
    }

    // Danger zones and speed

    private var country: String? = "France_Test"
    private val assist = phone.assistOn(
        object : PhoneAssistMap {
            override fun routeCameras() = doubleArrayOf(20_000.0, 45.18, 2.0, 0.0, 80.0)

            override fun mapAt(latitude: Double, longitude: Double) = country
        },
        speaker,
    ).apply {
        zoneWords = { "zone ${it.toInt()}" }
        overspeedWords = { "limit $it" }
    }

    private fun assist(passedKm: Double, kmh: Double = 80.0) =
        assist.follow(45.0, 2.0, passedKm * 1000, kmh / 3.6, 80 / 3.6)

    @Test
    fun aZoneIsSaidOnceWithoutThePlaceOfTheCamera() {
        drive()
        assist(17.9)
        assertNull(assist.zoneLeftM)
        assist(20.0)
        val left = assertNotNull(assist.zoneLeftM)
        assertTrue(left in 500.0..1_500.0)
        assertEquals(listOf("zone 2000"), speaker.said)
        assist(20.1)
        assertEquals(1, assist.zoneEntries)
        assertEquals(1, speaker.said.size)
        now += 6_000
        assertNull(assist.zoneLeftM)
    }

    @Test
    fun nothingIsSaidWhereTheLawIsNotKnown() {
        country = "Germany_Test"
        drive()
        assist(20.0)
        assertNull(assist.zoneLeftM)
        assertTrue(speaker.said.isEmpty())
    }

    @Test
    fun theVoiceWaitsForTheManoeuvre() {
        drive()
        speaker.toTurn = 100.0
        assist(20.0)
        assertTrue(speaker.said.isEmpty())
        speaker.toTurn = 3_000.0
        speaker.busy = true
        now += 1_000
        phone.moved(45.0, 2.0, 22.0, 5.0, now)
        assist(20.0)
        speaker.busy = false
        now += 5_000
        assist(20.1)
        assertTrue(speaker.said.isEmpty())
        now += 5_000
        assist(20.2)
        assertEquals(1, speaker.said.size)
    }

    @Test
    fun aLastingSpeedIsSaidOnlyWhenAsked() {
        drive()
        repeat(5) {
            assist(1.0, kmh = 95.0)
            now += 1_000
        }
        assertTrue(speaker.said.isEmpty())
        assist.saysOverspeed = true
        repeat(5) {
            assist(1.0, kmh = 95.0)
            now += 1_000
        }
        assertEquals(listOf("limit 80"), speaker.said)
    }

    // Alerts

    private val told = ArrayList<PhoneAlert>()
    private val alerts = phone.alertsOn(map, speaker).apply {
        onAlert = { told += it }
        words = { it.kind.name }
    }

    private fun turnOn(voice: Boolean = false) =
        alerts.use(PhoneAlertPrefs(true, true, true, true, true, true, voice, 15))

    private fun electricCar(level: Int) {
        val catalog = PhoneCatalog("""{"version":1,"sources":[],"vehicles":[]}""")
        phone.add(catalog.search("").first { it.usableKwh != null }, "car")
        phone.enterLevel(level)
    }

    @Test
    fun theAlertsAreOffUntilAskedFor() {
        electricCar(5)
        drive()
        alerts.follow(40.0, 1_600.0, 0.0, 20.0)
        assertTrue(told.isEmpty())
        turnOn()
        alerts.follow(40.0, 1_600.0, 0.0, 20.0)
        assertEquals(AlertKind.BATTERY_CRITICAL, told.single().kind)
        assertEquals(5, told.single().batteryPercent)
        assertTrue(speaker.said.isEmpty())
    }

    @Test
    fun aLowBatteryIsSaidWhenTheVoiceIsAskedFor() {
        electricCar(12)
        drive()
        turnOn(voice = true)
        alerts.follow(2.0, 80.0, 0.0, 20.0)
        assertEquals(listOf("BATTERY_LOW"), speaker.said)
        val over = ArrayList<AlertKind>()
        alerts.onOver = { over += it }
        alerts.arrived()
        phone.setNavigating(false)
        assertEquals(AlertKind.ARRIVED, told.last().kind)
        assertTrue(AlertKind.BATTERY_LOW in over && AlertKind.ARRIVED !in over)
    }

    @Test
    fun theChargerAheadIsNamed() {
        electricCar(80)
        map.stops = listOf(
            PhonePoint(45.0 + 10 / KM, 2.0, PhoneCharging.MARK + "Station", PhonePointKind.STOP, 0, false),
        )
        drive()
        turnOn()
        alerts.follow(35.0, 1_400.0, 12.5, 20.0)
        assertTrue(told.isEmpty())
        now += 60_000
        alerts.follow(31.0, 1_240.0, 22.5, 20.0)
        assertEquals("Station", told.single().station)
        assertEquals(1.0, told.single().distanceKm!!, 0.6)
    }

    private companion object {
        const val KM = 111.195
    }
}
