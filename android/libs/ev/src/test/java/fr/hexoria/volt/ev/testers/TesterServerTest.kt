package fr.hexoria.volt.ev.testers

import java.io.File
import java.net.ServerSocket
import java.util.Base64
import java.util.UUID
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

/** The app's client against the real server (tools/volt/testers), so that the two cannot drift apart. */
class TesterServerTest {
    @get:Rule
    val tmp = TemporaryFolder()
    private val dir = generateSequence(File(".").absoluteFile) { it.parentFile }
        .map { File(it, "tools/volt/testers") }.first { it.isDirectory }
    private val port = ServerSocket(0).use { it.localPort }
    private var server: Process? = null
    private val client =
        TesterClient("http://127.0.0.1:$port/api/v1") { Base64.getEncoder().encodeToString(it.toByteArray()) }

    private fun python(vararg args: String): Process? = runCatching {
        ProcessBuilder("python3", *args).directory(dir).redirectError(File(tmp.root, "log")).apply {
            environment() +=
                mapOf("DB_PATH" to File(tmp.root, "t.db").path, "PORT" to "$port", "PYTHONDONTWRITEBYTECODE" to "1")
        }.start()
    }.getOrNull()

    private fun invite(): String =
        python("manage.py", "invite", "Camille")!!.inputStream.bufferedReader().readText().substringBefore(':')

    @Before
    fun start() {
        server = python("server.py")
        assumeTrue("python3 is missing", server != null)
        val until = System.currentTimeMillis() + 10_000
        while (client.reports("x", "y") == TesterReply.Unreachable &&
            System.currentTimeMillis() < until
        ) {
            Thread.sleep(50)
        }
    }

    @After
    fun stop() {
        server?.destroy()
        server?.waitFor(5, TimeUnit.SECONDS)
    }

    private fun enroll(code: String, name: String = "Camille") =
        client.enroll(TesterCode.normalize(code)!!, name, "", true, phone())

    @Test
    fun fromInvitationToErasure() {
        val a = TesterClient.access((enroll(invite()) as TesterReply.Ok).value)!!
        assertEquals("Camille", a.profile.name)
        assertEquals("alpha", a.profile.channel)
        assertEquals("Camille", a.user?.username)
        val other = invite()
        assertEquals(TesterReply.Refused(400, "username_required"), enroll(other, ""))
        assertEquals(TesterReply.Refused(409, "taken"), enroll(other, "camille"))
        assertFalse(a.toString().contains(a.key))
        val profile = TesterProfile.of((client.sync(a.device, a.key, 30520101) as TesterReply.Ok).value as Map<*, *>)
        assertEquals(profile, TesterProfile.decode(profile.encode()))

        val box = ReportOutbox(File(tmp.root, "out"))
        val report = TesterReport(
            UUID.randomUUID().toString(),
            System.currentTimeMillis(),
            ReportCategory.EXIT,
            ReportSource.MARKER,
            "Sortie « ratée »\n2e ligne",
            mapOf("route" to mapOf("distance_km" to 61.5)),
            30520101,
        )
        assertTrue(box.add(report.id, report.json()))
        assertFalse(box.flush { client.report(a.device, "wrong", it) })
        assertEquals(1, box.pending().size)
        assertTrue(box.flush { client.report(a.device, a.key, it) })
        val sent = SentReport.list((client.reports(a.device, a.key) as TesterReply.Ok).value).single()
        assertEquals(report.comment to ReportCategory.EXIT, sent.comment to sent.category)

        val moved = (client.transfer(a.device, a.key) as TesterReply.Ok).value as Map<*, *>
        val b = TesterClient.access((enroll(moved["code"] as String, "") as TesterReply.Ok).value)!!
        assertEquals(TesterReply.Refused(401, "no_access"), client.sync(a.device, a.key, 1))
        assertEquals(1, SentReport.list((client.reports(b.device, b.key) as TesterReply.Ok).value).size)
        assertTrue(client.eraseReport(b.device, b.key, sent.id) is TesterReply.Ok)
        assertEquals(0, SentReport.list((client.reports(b.device, b.key) as TesterReply.Ok).value).size)
        assertTrue(client.export(b.device, b.key) is TesterReply.Ok)
        assertTrue(client.erase(b.device, b.key) is TesterReply.Ok)
        assertEquals(TesterReply.Refused(401, "no_access"), client.sync(b.device, b.key, 1))
    }

    private fun phone(id: String = UUID.randomUUID().toString()) = TesterClient.Installation(id, 30520100, "android")

    private fun access(r: TesterReply) = UserAccess.of((r as TesterReply.Ok).value)!!

    @Test
    fun aProfileFromCreationToErasure() {
        assertEquals(true, ((client.username("Zoé") as TesterReply.Ok).value as Map<*, *>)["available"])
        val a = access(client.register("Zoé", "zoe@example.org", true, phone()))
        assertEquals("Zoé" to "zoe@example.org", a.profile.username to a.profile.email)
        assertFalse(a.profile.tester || a.profile.telemetry)
        assertEquals(a.profile, UserProfile.decode(a.profile.encode()))
        assertFalse(a.toString().contains(a.key) || a.toString().contains(a.recoveryCode!!))
        assertEquals("taken", ((client.username("zoe") as TesterReply.Ok).value as Map<*, *>)["reason"])
        assertEquals(TesterReply.Refused(409, "taken"), client.register("ZOE", null, true, phone()))

        val renamed = client.updateProfile(a.device, a.key, username = "Zoé80", email = "") as TesterReply.Ok
        assertEquals(a.profile.copy(username = "Zoé80", email = null), UserProfile.of(renamed.value))
        val joined = client.join(a.device, a.key, TesterCode.normalize(invite())!!) as TesterReply.Ok
        assertTrue(UserProfile.of(joined.value)!!.tester)
        val left = client.leaveProgramme(a.device, a.key) as TesterReply.Ok
        assertEquals(UserProfile.of(renamed.value), UserProfile.of(left.value))

        val b = access(client.recover(RecoveryCode.normalize(RecoveryCode.show(a.recoveryCode!!))!!, phone()))
        assertEquals(a.profile.userId, b.profile.userId)
        assertEquals(TesterReply.Refused(404, "unknown_code"), client.recover(a.recoveryCode!!, phone()))
        assertEquals(TesterReply.Unreachable, client.openTelemetry(b.device, b.key)) // no telemetry service here
        assertTrue(client.erase(b.device, b.key) is TesterReply.Ok)
        assertEquals(TesterReply.Refused(401, "no_access"), client.sync(a.device, a.key, 1))
    }

    @Test
    fun aVolunteerHasNoName() {
        val v = access(client.volunteer(true, phone()))
        assertEquals(null to null, v.profile.username to v.recoveryCode)
        assertTrue(client.leaveProgramme(v.device, v.key) is TesterReply.Ok)
        assertEquals(TesterReply.Refused(401, "no_access"), client.sync(v.device, v.key, 1))
    }

    @Test
    fun underFifteenNothingIsCreated() {
        val refused = TesterReply.Refused(400, "age_required")
        assertEquals(refused, client.enroll(TesterCode.normalize(invite())!!, "Camille", null, false, phone()))
        assertEquals(refused, client.register("Camille", null, false, phone()))
        assertEquals(refused, client.volunteer(false, phone()))
    }

    @Test
    fun aSuspensionIsReadContestedAndKept() {
        val a = access(client.register("Zoé", null, true, phone()))
        python("-c", SUSPEND, a.profile.userId)!!.waitFor()
        val told = UserProfile.of((client.sync(a.device, a.key, 1) as TesterReply.Ok).value)!!
        assertEquals("api_abuse" to "Trop de demandes.", told.suspension!!.reason to told.suspension!!.message)
        assertTrue(told.suspension!!.canAppeal)
        assertEquals(told, UserProfile.decode(told.encode()))
        val after = UserProfile.of((client.appeal(a.device, a.key, "Une erreur.") as TesterReply.Ok).value)!!
        assertEquals("Une erreur." to false, after.suspension!!.appeal to after.suspension!!.canAppeal)
        assertEquals(TesterReply.Refused(409, "appeal_waiting"), client.appeal(a.device, a.key, "Encore"))
        assertEquals(TesterReply.Refused(403, "suspended"), client.transfer(a.device, a.key))
        assertTrue(client.export(a.device, a.key) is TesterReply.Ok)
        assertTrue(client.erase(a.device, a.key) is TesterReply.Ok)
    }

    /** What the phone accepts while typing is what the server accepts (reserved and taken names aside). */
    @Test
    fun namesAreJudgedTheSameWay() {
        val names = listOf("Zoé", "a.b", "a.b-c", "x_80", "ab", "...", "a b c", "zоe", "Straße", "€uro") +
            listOf(UsernameRules.MAX, UsernameRules.MAX + 1).map { "a".repeat(it) }
        names.forEach {
            val answer = (client.username(it) as TesterReply.Ok).value as Map<*, *>
            assertEquals(it, answer["reason"] != "bad_username", UsernameRules.wellFormed(it))
        }
    }

    @Test
    fun wrongCodeAndNoServerAreTwoDifferentThings() {
        assertEquals(TesterReply.Refused(404, "unknown_code"), enroll("0000-0000-0000"))
        stop()
        assertEquals(TesterReply.Unreachable, enroll("0000-0000-0000"))
    }

    private companion object {
        const val SUSPEND = "import os, sys; from store import Store; " +
            "Store(os.environ['DB_PATH']).suspend(sys.argv[1], 'api_abuse', 'Trop de demandes.')"
    }
}
