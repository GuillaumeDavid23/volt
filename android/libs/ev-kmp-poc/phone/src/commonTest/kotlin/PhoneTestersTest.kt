package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.feedback.TripRating
import fr.hexoria.volt.ev.feedback.TripTopic
import fr.hexoria.volt.ev.maps.MapBatchPlan
import fr.hexoria.volt.ev.maps.NearbySection
import fr.hexoria.volt.ev.maps.NetworkKind
import fr.hexoria.volt.ev.maps.RegionState
import fr.hexoria.volt.ev.onboarding.FirstRunFacts
import fr.hexoria.volt.ev.onboarding.FirstRunStep
import fr.hexoria.volt.ev.testers.ReportCategory
import java.io.File
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PROFILE = """"user_id":"u1","username":"Camille","email":null"""
private const val TESTER = """{"device":"d1","key":"k1","name":"Camille","channel":"alpha","held":[7],""" +
    """"missions":[{"id":"m1","title":"T","body":"B"}],$PROFILE,"tester":true,"recovery_code":"ABCD"}"""
private const val PLAIN = """{"device":"d1","key":"k1",$PROFILE,"tester":false,"recovery_code":"ABCD"}"""

class PhoneTestersTest {
    private var now = 1_780_000_000_000L
    private val folder = File("/tmp/volt-testers-${Random.nextLong().toULong()}").apply { mkdirs() }.path

    private class Store : PhoneTesterStore {
        val values = mutableMapOf<String, String>()
        var ids = 0
        override var secret: String? = null

        override fun read(name: String) = values[name]

        override fun write(name: String, value: String?) {
            if (value == null) values.remove(name) else values[name] = value
        }

        override fun randomId() = "install-${++ids}"
    }

    /** Answers at once, unless [held] keeps the answers. */
    private class Net : PhoneTesterNet {
        val sent = mutableListOf<PhoneTesterRequest>()
        val answers = mutableMapOf<String, Pair<Int, String>>()
        var held: MutableList<() -> Unit>? = null

        override fun send(request: PhoneTesterRequest, done: (Int, String) -> Unit) {
            sent += request
            val (status, text) = answers["${request.method} ${request.path}"] ?: (0 to "")
            held?.add { done(status, text) } ?: done(status, text)
        }

        fun paths() = sent.map { "${it.method} ${it.path}" }
    }

    private val store = Store()
    private val net = Net()
    private val news = mutableListOf<PhoneTesterNews>()

    private fun testers() = PhoneTesters(folder, store, net, 7) { now }.apply { onNews = { news += it } }

    private fun joined(): PhoneTesters {
        net.answers["POST enroll"] = 200 to TESTER
        net.answers["POST me"] = 200 to TESTER
        return testers().apply { enroll("0123456789AB", "Camille", "", true) {} }.also { net.sent.clear() }
    }

    private fun reports(testers: PhoneTesters) = VoltPhone(folder) { now }.reportsOn(NoMap, testers)

    private fun context(here: PhoneSpot? = null) =
        PhoneReportContext("1 (7)", "18.0", "iPhone", 12.34, false, here)

    private object NoMap : PhoneMap {
        override fun points(): List<PhonePoint> = emptyList()

        override fun roadChoice() = ""

        override fun removeStop(index: Int) = Unit

        override fun addStop(stop: PhoneStop) = Unit

        override fun addFuelStop(stop: PhoneRefuelStop) = Unit

        override fun build() = Unit

        override fun variants(): DoubleArray? = null

        override fun builtRoute(): DoubleArray? = null

        override fun variantRoads(): List<List<String>> = emptyList()

        override fun variantProfile(index: Int): DoubleArray? = null

        override fun selectVariant(index: Int) = false

        override fun access(asked: DoubleArray, budgetS: Double, waitS: Double): DoubleArray? = null

        override fun minuteOfWeek() = 0

        override fun background(work: () -> Unit) = work()

        override fun main(work: () -> Unit) = work()
    }

    @AfterTest
    fun leaveNothingBehind() {
        VoltVehicle.use(null)
        VoltVehicle.useLegacyEnergyModel()
    }

    @Test
    fun aFreshPhoneHasNoAccessAndAsksNothing() {
        val t = testers()
        assertFalse(t.isEnrolled || t.isTester || t.isNamed || t.hasEnded)
        t.syncIfDue()
        assertTrue(net.sent.isEmpty())
        assertTrue(store.values.isEmpty())
    }

    @Test
    fun anInvitationGivesTheAccessKeptAtTheNextStart() {
        net.answers["POST enroll"] = 200 to TESTER
        var answer: PhoneTesterAnswer? = null
        testers().enroll("0123456789AB", "Camille", "", true) { answer = it }
        assertTrue(answer!!.isDone)
        assertEquals("ABCD", answer!!.recoveryCode)
        assertTrue(net.sent.single().body!!.contains(""""platform":"ios""""))
        assertNull(net.sent.single().login)
        val t = testers()
        assertTrue(t.isTester && t.isNamed && !t.isNameless && t.isDefective)
        assertEquals("k1", store.secret)
        assertEquals(listOf("d1", "k1"), listOf(t.filesLogin, t.filesKey))
        assertFalse(store.values.values.any { "k1" in it || "ABCD" in it }, "a secret out of the keychain")
    }

    @Test
    fun aRefusalOrNoAnswerChangesNothing() {
        val errors = mutableListOf<String?>()
        val t = testers()
        t.register("Camille", "", true) { errors += it.error }
        net.answers["POST profile"] = 409 to """{"error":"taken"}"""
        t.register("Camille", "", true) { errors += it.error }
        net.answers["POST profile"] = 502 to "<html>"
        t.register("Camille", "", true) { errors += it.error }
        net.answers["POST profile"] = 200 to """{"device":"d1"}"""
        t.register("Camille", "", true) { errors += it.error }
        assertEquals(listOf<String?>("unreachable", "taken", "unreachable", "unreachable"), errors)
        assertFalse(t.isEnrolled)
        // Sent again, it is the same phone.
        assertEquals(1, store.ids)
    }

    @Test
    fun aProfileAloneOpensNoPrivateFileUntilItJoins() {
        net.answers["POST profile"] = 200 to PLAIN
        net.answers["POST me/join"] = 200 to TESTER
        val t = testers()
        t.register("Camille", "", true) {}
        assertTrue(t.isNamed && !t.isTester)
        assertNull(t.filesLogin)
        t.enter("", "0123456789AB") {}
        assertTrue(t.isTester)
        assertEquals("d1", t.filesLogin)
    }

    @Test
    fun theRecoveryCodeOfTheNameSurvivesARefusedInvitation() {
        net.answers["POST enroll"] = 200 to TESTER.replace(""""username":"Camille"""", """"username":null""")
        val t = testers()
        t.enroll("0123456789AB", "", "", true) {}
        assertTrue(t.isNameless)
        net.answers["POST me/profile"] = 200 to TESTER
        net.answers["POST me/join"] = 410 to """{"error":"expired"}"""
        var answer: PhoneTesterAnswer? = null
        t.enter("Camille", "0123456789AB") { answer = it }
        assertEquals("expired" to "ABCD", answer!!.error to answer!!.recoveryCode)
    }

    @Test
    fun aRevokedAccessEndsOnce() {
        val t = joined()
        net.answers["POST me"] = 401 to """{"error":"no_access"}"""
        t.sync {}
        assertTrue(t.hasEnded && !t.isTester && t.wasTester)
        assertNull(t.filesLogin)
        t.sync {}
        assertEquals(listOf(PhoneTesterNews.TESTER_ENDED), news)
        assertEquals(1, net.sent.size)
    }

    /** Asked without its key, the server would refuse and the access would be lost for good. */
    @Test
    fun aLockedKeychainAsksNothing() {
        val t = joined()
        store.secret = null
        t.sync {}
        assertTrue(net.sent.isEmpty() && t.isTester)
    }

    @Test
    fun anAnswerForAForgottenAccessIsIgnored() {
        val t = joined()
        net.held = mutableListOf()
        var error: String? = null
        t.change("Autre", null) { error = it.error }
        t.forget()
        net.held!!.forEach { it() }
        assertFalse(t.isEnrolled)
        assertEquals("unreachable", error)
        assertNull(store.read("user"))
    }

    @Test
    fun aDeletionIsAskedAgainUntilTheServerConfirms() {
        val t = joined()
        var confirmed: Boolean? = null
        t.withdraw(PhoneWithdrawal.ALL) { confirmed = it }
        assertEquals(false, confirmed)
        assertTrue(t.isLeaving && t.isEnrolled)
        assertNull(t.filesLogin)
        net.answers["DELETE me"] = 200 to """{"erased":true}"""
        testers().syncIfDue()
        assertEquals(listOf("DELETE me", "DELETE me"), net.paths())
        assertTrue(store.values.isEmpty(), store.values.toString())
        assertNull(store.secret)
    }

    @Test
    fun leavingTheProgrammeKeepsTheProfile() {
        val t = joined()
        t.apply { reports(this).mark(context()) }
        net.answers["DELETE me/programme"] = 200 to PLAIN
        var confirmed: Boolean? = null
        t.withdraw(PhoneWithdrawal.PROGRAMME) { confirmed = it }
        assertEquals(true, confirmed)
        assertTrue(t.isNamed && !t.isTester && t.withdrawals.isEmpty())
        assertTrue(reports(t).marked.isEmpty())
    }

    @Test
    fun anUnconfirmedDeletionLeavesAReminder() {
        val t = joined()
        t.withdraw(PhoneWithdrawal.ALL) {}
        t.forget()
        assertTrue(testers().hasOldRequest && !t.isEnrolled)
    }

    @Test
    fun aReportSaysOnlyWhatWasAgreedAndWaitsForTheNetwork() {
        val t = joined()
        val r = reports(t)
        r.mark(context(PhoneSpot(1.5, 2.5)))
        val moment = r.marked.single()
        assertTrue(moment.isMarked && moment.hasPlace)
        assertEquals("12.3", moment.fields(withContext = true, withPlace = false).first { it.name == "remaining_km" }.text)
        assertEquals(listOf("lat", "lon"), moment.fields(withContext = false, withPlace = true).map { it.name })
        assertTrue(r.send("r1", moment, ReportCategory.ROUTE, " mot ", true, false, 7, null))
        assertTrue(r.marked.isEmpty())
        assertEquals(1, t.waitingReports)
        net.answers["POST reports"] = 200 to "{}"
        net.sent.clear()
        t.syncIfDue()
        assertEquals(listOf("POST me", "POST reports"), net.paths())
        val body = net.sent.last().body!!
        assertTrue(""""comment":"mot"""" in body && """"consent":1""" in body && """"source":"marker"""" in body, body)
        assertFalse("1.5" in body, body)
        assertEquals(0, t.waitingReports)
    }

    @Test
    fun aSuspensionIsToldOnceAndKeepsTheReports() {
        val t = joined()
        val suspended = TESTER.dropLast(1) + ""","suspension":{"since_ms":5,"reason":"terms","message":"m"}}"""
        net.answers["POST me"] = 200 to suspended
        reports(t).run { send("r1", now(context()), ReportCategory.OTHER, "", false, false, 7, null) }
        t.sync {}
        assertEquals(listOf(PhoneTesterNews.SUSPENDED), news)
        assertTrue(t.suspension!!.canAppeal)
        assertEquals(1, t.waitingReports)
        assertFalse("POST reports" in net.paths())
    }

    @Test
    fun aMissionAnsweredIsNotProposedAgain() {
        val t = joined()
        t.answer("m1", "done") { assertFalse(it.isDone) }
        assertEquals(1, t.missions.size)
        net.answers["POST missions/m1/answer"] = 200 to "{}"
        t.answer("m1", "done") { assertTrue(it.isDone) }
        assertTrue(t.missions.isEmpty())
    }

    @Test
    fun theProfileIsReadOnceADay() {
        val t = joined()
        t.syncIfDue()
        assertTrue(net.sent.isEmpty())
        now += 24 * 60 * 60_000L
        t.syncIfDue()
        assertEquals(listOf("POST me"), net.paths())
    }

    // ---- first run and maps ----------------------------------------------------------------------------------------

    @Test
    fun theFirstRunResumesWhereItWas() {
        var line: String? = null
        var facts = FirstRunFacts(testersOpen = true)
        fun run() = PhoneFirstRun(line, { facts }) { line = it }
        assertEquals(FirstRunStep.WELCOME, run().step)
        run().next()
        assertEquals(FirstRunStep.VEHICLE to 2, run().step to run().position)
        facts = facts.copy(hasVehicle = true)
        assertEquals(FirstRunStep.MAPS, run().step)
        run().back()
        assertEquals(FirstRunStep.WELCOME, run().step)
        run().finish()
        assertNull(run().step)
    }

    private class Storage(val states: MutableMap<String, RegionState>) : PhoneMapStorage {
        override fun mapsAt(points: List<PhoneSpot>) = points.map { if (it.latitude > 49) "North" else "" }

        override fun map(id: String) =
            states[id]?.let { PhoneMapState(id, it, if (it == RegionState.ABSENT) 100_000_000 else 0) }

        override fun freeBytes() = 10_000_000_000

        override fun network() = NetworkKind.WIFI
    }

    @Test
    fun theMapsAroundAreProposedAndNothingUnknownIs() {
        val storage = Storage(mutableMapOf("North" to RegionState.ABSENT))
        val maps = PhoneNearbyMaps(storage, listOf("80", "ZZ"))
        maps.search(null, PhoneNearbyMaps.defaultRadius)
        assertTrue(maps.sections.isEmpty(), "the map of the invitation is not in the list of the storage")
        maps.search(PhoneSpot(50.0, 2.0), PhoneNearbyMaps.defaultRadius)
        val map = maps.sections.single().maps.single()
        assertTrue(map.isTicked && map.distanceKm == 0.0)
        assertTrue(maps.plan.canDownload)
        maps.tick("North", false)
        maps.search(PhoneSpot(50.0, 2.0), 50)
        assertEquals(MapBatchPlan.Blocker.NOTHING_SELECTED, maps.plan.blocker)
        maps.tick("North", true)
        storage.states["North"] = RegionState.IN_QUEUE
        maps.refresh()
        assertEquals(NearbySection.IN_PROGRESS, maps.sections.single().kind)
        assertEquals(1, maps.queuedCount)
        assertNotNull(maps.plan.blocker)
    }

    private fun guided(phone: VoltPhone, minutes: Int) {
        phone.setNavigating(true)
        now += minutes * 60_000L
        phone.setNavigating(false)
    }

    @Test
    fun aTripIsAskedAboutOnceAndItsNoteStaysOnThePhone() {
        val phone = VoltPhone(folder) { now }
        val notes = phone.notesOn(testers())
        guided(phone, 4)
        assertNull(notes.pending, "Too short to ask")
        guided(phone, 12)
        val trip = assertNotNull(notes.pending)
        assertEquals(12, trip.minutes)
        assertEquals(0, trip.marks)
        notes.save(trip, TripRating.MIXED, listOf(TripTopic.BATTERY), " Un \"détour\" ")
        assertNull(notes.pending)
        val kept = assertNotNull(phone.notesOn(testers()).all.singleOrNull())
        assertEquals("Un \"détour\"", kept.comment)
        assertEquals(listOf(TripTopic.BATTERY), kept.topics)
        assertEquals(0, kept.charges)
        assertTrue(net.sent.isEmpty() && store.values.isEmpty(), "Nothing leaves the phone")
        guided(phone, 12)
        assertNull(notes.pending, "Not after every trip")
        notes.clear()
        assertTrue(notes.all.isEmpty())
    }

    @Test
    fun theDriverWhoRefusesIsAskedLessThenNoMore() {
        val phone = VoltPhone(folder) { now }
        val notes = phone.notesOn(testers())
        guided(phone, 12)
        notes.skip()
        now += 5 * DAY_MS
        guided(phone, 12)
        assertNull(notes.pending, "Ignored once: ten days")
        now += 6 * DAY_MS
        guided(phone, 12)
        assertNotNull(notes.pending)
        notes.asks = false
        assertNull(notes.pending)
        now += 60 * DAY_MS
        val later = VoltPhone(folder) { now }
        val again = later.notesOn(testers())
        guided(later, 12)
        assertFalse(again.asks)
        assertNull(again.pending)
    }

    @Test
    fun aTesterMaySendTheNoteWithoutAnyPlace() {
        val tester = joined()
        val phone = VoltPhone(folder) { now }
        val notes = phone.notesOn(tester)
        val reports = phone.reportsOn(NoMap, tester)
        phone.setNavigating(true)
        now += 60_000
        reports.mark(context(PhoneSpot(48.0, 2.0)))
        phone.setNavigating(false)
        val trip = assertNotNull(notes.pending, "A marked moment deserves the question, however short the trip")
        assertEquals(1, trip.marks)
        net.answers["POST reports"] = 200 to "{}"
        notes.save(trip, TripRating.BAD, emptyList(), "")
        assertTrue(net.sent.none { "reports" in it.path }, "Kept here only, unless the tester says otherwise")
        assertTrue(notes.send("n1", trip, TripRating.BAD, "Itinéraire", 7))
        val body = assertNotNull(net.sent.firstOrNull { it.method == "POST" && "report" in it.path }?.body)
        assertTrue("\"rating\":\"bad\"" in body && "\"source\":\"trip\"" in body, body)
        assertFalse("\"lat\"" in body, body)
    }

    private companion object {
        const val DAY_MS = 24 * 3_600_000L
    }
}
