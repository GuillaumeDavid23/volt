package fr.hexoria.volt.phone

import fr.hexoria.volt.ev.places.PackRegions
import fr.hexoria.volt.ev.testers.RecoveryCode
import fr.hexoria.volt.ev.testers.ReportOutbox
import fr.hexoria.volt.ev.testers.Suspension
import fr.hexoria.volt.ev.testers.TesterAccess
import fr.hexoria.volt.ev.testers.TesterClient
import fr.hexoria.volt.ev.testers.TesterCode
import fr.hexoria.volt.ev.testers.TesterMission
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.TesterReply
import fr.hexoria.volt.ev.testers.TesterTransport
import fr.hexoria.volt.ev.testers.UserProfile
import fr.hexoria.volt.ev.testers.UsernameRules
import java.io.File
import java.io.IOException

/** What the app keeps for [PhoneTesters], by name; null erases. */
interface PhoneTesterStore {
    fun read(name: String): String?

    fun write(name: String, value: String?)

    /** The key of the access, in the keychain. Null when there is none, or when the phone cannot open it now. */
    var secret: String?

    /** A random UUID. */
    fun randomId(): String
}

/** One request, to add to the address of the server. [login] and [key] go in the HTTP Basic header, null without. */
class PhoneTesterRequest internal constructor(
    val method: String,
    val path: String,
    val login: String?,
    val key: String?,
    val body: String?,
)

interface PhoneTesterNet {
    /** [done] on the main thread, with the status and the text of the answer; status 0 without one. */
    fun send(request: PhoneTesterRequest, done: (Int, String) -> Unit)
}

/** What the server answered. */
class PhoneTesterAnswer internal constructor(
    /** Null when it is done, else the short code of the refusal, or [UNREACHABLE]. */
    val error: String?,
    /** To show once, never stored: whoever holds it opens the profile. */
    val recoveryCode: String? = null,
    /** The answer itself, for a person who asks for their data. */
    val text: String = "",
    internal val value: Map<*, *>? = null,
) {
    val isDone: Boolean get() = error == null

    companion object {
        const val UNREACHABLE = "unreachable"

        internal fun of(reply: TesterReply): PhoneTesterAnswer = when (reply) {
            is TesterReply.Ok -> {
                val value = reply.value as? Map<*, *>
                PhoneTesterAnswer(null, value?.get("recovery_code") as? String, reply.text, value)
            }

            is TesterReply.Refused -> PhoneTesterAnswer(reply.error)

            TesterReply.Unreachable -> PhoneTesterAnswer(UNREACHABLE)
        }
    }
}

/** What the server says without being asked, to tell once. */
enum class PhoneTesterNews { SUSPENDED, APPEAL_ANSWERED, TESTER_ENDED, PROFILE_ENDED }

/** What a user can take back (docs/volt/IDENTITY.md §6). [ALL] includes the two others. */
enum class PhoneWithdrawal { TELEMETRY, PROGRAMME, ALL }

/**
 * The profile of the user of this phone and their part in the tester programme: VoltTesters and VoltProfiles of
 * Android, without the sharing of measurements, since the iPhone makes none. Nothing here is needed to navigate.
 *
 * Main thread only. Every call to the server ends with its `done`, once.
 */
@Suppress("TooManyFunctions")
class PhoneTesters(
    folder: String,
    private val store: PhoneTesterStore,
    private val net: PhoneTesterNet,
    private val versionCode: Int,
    private val clock: () -> Long,
) {
    constructor(folder: String, store: PhoneTesterStore, net: PhoneTesterNet, versionCode: Int) :
        this(folder, store, net, versionCode, System::currentTimeMillis)

    private class Access(val device: String, val key: String?)

    private val outbox = ReportOutbox(File(folder, "outbox"))
    private var profile = TesterProfile.decode(store.read(PROFILE))
    private var user = UserProfile.decode(store.read(USER))
    private var syncing = false

    /** Something here changed. */
    var onChange: (() -> Unit)? = null
    var onNews: ((PhoneTesterNews) -> Unit)? = null

    internal val moments = PhoneMoments(store, clock)

    // ---- state -----------------------------------------------------------------------------------------------------

    private val device: String get() = store.read(DEVICE).orEmpty()

    /** This phone has an access, as a tester or only as a user with a profile. */
    val isEnrolled: Boolean get() = device.isNotEmpty()

    /** The server answered that this access no longer exists. */
    val hasEnded: Boolean get() = isEnrolled && store.read(ENDED) != null
    val isActive: Boolean get() = isEnrolled && !hasEnded

    /** Takes part in the programme: reports, missions, private files. */
    val isTester: Boolean get() = isActive && user?.tester != false

    /** The access that ended was one of a tester, not only a profile. */
    val wasTester: Boolean get() = isEnrolled && user?.tester != false
    val isNamed: Boolean get() = isActive && user?.username != null

    /** A tester who came in before a user name was required. */
    val isNameless: Boolean get() = isTester && user?.let { it.username == null } == true

    val username: String? get() = user?.username
    val email: String? get() = user?.email

    /** How the programme greets this person. */
    val name: String get() = profile?.name.orEmpty()
    val suspension: Suspension? get() = user?.suspension.takeIf { isActive }

    /** The server says that the installed version has a known defect. */
    val isDefective: Boolean get() = versionCode.toLong() in profile?.held.orEmpty()

    val missions: List<TesterMission>
        get() = profile?.missions.orEmpty().filter { it.id !in list(MISSIONS) }

    /** Asked by the user, already done on this phone, not confirmed by the server yet. */
    val withdrawals: List<PhoneWithdrawal> get() = list(WITHDRAWALS).map(PhoneWithdrawal::valueOf)

    /** The deletion of everything was asked for and the server did not confirm it yet: nothing else may start. */
    val isLeaving: Boolean get() = PhoneWithdrawal.ALL in withdrawals

    /** A deletion never confirmed, asked for with an access this phone no longer has: only the team can say. */
    var hasOldRequest: Boolean
        get() = store.read(OLD_REQUEST) != null
        set(v) = store.write(OLD_REQUEST, FLAG.takeIf { v })

    /** Departments whose maps the invitation proposes, until they are asked for. The server does not know them. */
    var departments: List<String>
        get() = list(DEPARTMENTS)
        set(v) = store.write(DEPARTMENTS, v.joinToString(SEPARATOR).ifEmpty { null })

    /** Their names, for the first run. */
    val departmentNames: List<String> get() = departments.map { PackRegions.name("FR-$it") }

    /** Reports the server does not have yet. */
    val waitingReports: Int get() = outbox.pending().size

    /** The login and the key of the private files, for a tester only. */
    val filesLogin: String? get() = device.takeIf { isTester && !isLeaving }
    val filesKey: String? get() = store.secret.takeIf { filesLogin != null }

    private fun list(name: String) = store.read(name).orEmpty().split(SEPARATOR).filter { it.isNotEmpty() }

    private fun withdrawalsAre(all: Collection<PhoneWithdrawal>) =
        store.write(WITHDRAWALS, all.distinct().joinToString(SEPARATOR) { it.name }.ifEmpty { null })

    // ---- calls -----------------------------------------------------------------------------------------------------

    private fun access() = Access(device, store.secret)

    /** [TesterClient] knows the requests: here they are only written, the app carries them. */
    private fun send(ask: TesterClient.() -> TesterReply, done: (TesterReply) -> Unit) {
        lateinit var request: PhoneTesterRequest
        TesterClient(
            TesterTransport { method, path, access, body ->
                request = PhoneTesterRequest(method, path, access?.first, access?.second, body)
                TesterReply.Unreachable
            },
        ).ask()
        net.send(request) { status, text -> done(TesterReply.of(status, text)) }
    }

    /**
     * One call with this phone's access. A refused access ends the participation until a new invitation. An answer
     * that comes once the access was replaced or forgotten changes nothing here, and reads as no answer.
     */
    private fun call(
        ask: TesterClient.(login: String, key: String) -> TesterReply,
        apply: (Map<*, *>) -> Unit = {},
        done: (TesterReply) -> Unit,
    ) {
        val asked = access()
        // Asked without its key, the server would refuse, and the refusal would end the participation for good.
        val key = asked.key ?: return done(TesterReply.Unreachable)
        if (asked.device.isEmpty()) return done(TesterReply.Unreachable)
        send({ ask(asked.device, key) }) { reply ->
            if (device != asked.device) return@send done(TesterReply.Unreachable)
            if (reply is TesterReply.Refused && reply.status == UNAUTHORIZED) end()
            ((reply as? TesterReply.Ok)?.value as? Map<*, *>)?.let(apply)
            done(reply)
            changed()
        }
    }

    private fun changed() {
        onChange?.invoke()
    }

    private fun answered(done: (PhoneTesterAnswer) -> Unit): (TesterReply) -> Unit =
        { done(PhoneTesterAnswer.of(it)) }

    private fun installation(): TesterClient.Installation {
        val id = store.read(INSTALL) ?: store.randomId().also { store.write(INSTALL, it) }
        return TesterClient.Installation(id, versionCode, "ios")
    }

    // ---- entering --------------------------------------------------------------------------------------------------

    /** Null when the server did not answer; else "" for a free name, or why it is not. */
    fun checkUsername(name: String, done: (String?) -> Unit) = send({ username(name) }) { reply ->
        val m = (reply as? TesterReply.Ok)?.value as? Map<*, *>
        done(if (m?.get("available") == true) "" else m?.get("reason") as? String)
    }

    /** A new profile. */
    fun register(username: String, email: String, age15: Boolean, done: (PhoneTesterAnswer) -> Unit) =
        send({ register(username, email, age15, installation()) }) { adopt(it, done) }

    /** Finds a profile again, with the code of its owner. */
    fun recover(code: String, done: (PhoneTesterAnswer) -> Unit) =
        send({ recover(code, installation()) }) { adopt(it, done) }

    /** A new tester, or a tester who changes phones: that code needs no name. */
    fun enroll(code: String, username: String, email: String, age15: Boolean, done: (PhoneTesterAnswer) -> Unit) =
        send({ enroll(code, username, email, age15, installation()) }) { adopt(it, done) }

    /**
     * A phone that already has an access takes the name it lacks ([username], else empty), then accepts the invitation
     * ([code], null for who is a tester already). The recovery code comes with the name, even if the invitation fails.
     */
    fun enter(username: String, code: String?, done: (PhoneTesterAnswer) -> Unit) {
        val join = { recovery: String? ->
            call({ login, key -> join(login, key, code.orEmpty()) }, ::keep) { reply ->
                val answer = PhoneTesterAnswer.of(reply)
                done(PhoneTesterAnswer(answer.error, recovery ?: answer.recoveryCode, answer.text, answer.value))
            }
        }
        if (username.isEmpty()) return join(null)
        change(username, null) { if (!it.isDone || code == null) done(it) else join(it.recoveryCode) }
    }

    /** Null leaves a field as it is; an empty [email] erases it. */
    fun change(username: String?, email: String?, done: (PhoneTesterAnswer) -> Unit) =
        call({ login, key -> updateProfile(login, key, username, email) }, ::keep, answered(done))

    /** Replaces the last recovery code, which is worth nothing any more. */
    fun newRecoveryCode(done: (PhoneTesterAnswer) -> Unit) =
        call({ login, key -> newRecoveryCode(login, key) }, done = answered(done))

    /** A code for the next phone, already grouped to be read; null without one. */
    fun transferCode(done: (PhoneTesterAnswer, String?) -> Unit) =
        call({ login, key -> transfer(login, key) }) { reply ->
            val answer = PhoneTesterAnswer.of(reply)
            done(answer, (answer.value?.get("code") as? String)?.let(TesterCode::show))
        }

    /** Keeps the access that [reply] gives; an incomplete one is no answer at all. */
    private fun adopt(reply: TesterReply, done: (PhoneTesterAnswer) -> Unit) {
        val given = (reply as? TesterReply.Ok)?.let { TesterClient.access(it.value) }
        if (reply is TesterReply.Ok && given == null) return done(PhoneTesterAnswer.of(TesterReply.Unreachable))
        given?.let(::save)
        done(PhoneTesterAnswer.of(reply))
        changed()
    }

    private fun save(access: TesterAccess) {
        closeWithdrawals()
        store.secret = access.key
        store.write(DEVICE, access.device)
        store.write(ENDED, null)
        keep(access.profile, access.user)
    }

    private fun keep(m: Map<*, *>) = keep(TesterProfile.of(m), UserProfile.of(m))

    private fun keep(profile: TesterProfile, user: UserProfile?) {
        this.profile = profile
        this.user = user
        store.write(PROFILE, profile.encode())
        store.write(USER, user?.encode())
        store.write(LAST_SYNC, clock().toString())
        tell(user?.suspension)
    }

    /** One word for the suspension, one for each answer. */
    private fun tell(s: Suspension?) {
        val news = s?.let { "${it.sinceMs} ${it.answer.orEmpty()}" }
        if (news == store.read(TOLD)) return
        store.write(TOLD, news)
        if (s == null) return
        onNews?.invoke(if (s.answer == null) PhoneTesterNews.SUSPENDED else PhoneTesterNews.APPEAL_ANSWERED)
    }

    /** Revoked: nothing waiting is kept. Navigation, places and settings stay as they are. */
    private fun end() {
        if (!isActive) return
        val news = if (isTester) PhoneTesterNews.TESTER_ENDED else PhoneTesterNews.PROFILE_ENDED
        store.write(ENDED, FLAG)
        store.write(TOLD, FLAG)
        outbox.clear()
        // Who asked for the deletion knows; the screen says whether it was confirmed.
        if (withdrawals.isEmpty()) onNews?.invoke(news)
    }

    // ---- exchanges -------------------------------------------------------------------------------------------------

    /** Once a day, or as soon as something waits: to call each time the app comes to the front. */
    fun syncIfDue() {
        val last = store.read(LAST_SYNC)?.toLongOrNull() ?: 0L
        val waits = withdrawals.isNotEmpty() || (suspension == null && waitingReports > 0)
        if (isActive && (waits || clock() - last !in 0 until SYNC_EVERY_MS)) sync {}
    }

    /** Reads the profile (held versions, missions) and sends what waits. */
    fun sync(done: () -> Unit) {
        if (!isActive || syncing) return done()
        syncing = true
        val end = {
            syncing = false
            done()
        }
        val wasLeaving = isLeaving
        settle { settled ->
            if (wasLeaving || !settled) return@settle end()
            call({ login, key -> sync(login, key, versionCode) }, ::keep) { reply ->
                if (reply is TesterReply.Ok) flush(outbox.pending(), end) else end()
            }
        }
    }

    /** Oldest first, one after the other. Suspended: the reports wait on the phone. */
    private fun flush(reports: List<File>, done: () -> Unit) {
        val report = reports.firstOrNull()
        if (report == null || suspension != null || !isActive) return done()
        val body = try {
            report.readText()
        } catch (@Suppress("SwallowedException") e: IOException) {
            return flush(reports.drop(1), done)
        }
        call({ login, key -> report(login, key, body) }) { reply ->
            if (outbox.settle(report, reply)) flush(reports.drop(1), done) else done()
        }
    }

    /** Contests the suspension of this user. */
    fun appeal(message: String, done: (PhoneTesterAnswer) -> Unit) =
        call({ login, key -> appeal(login, key, message) }, ::keep, answered(done))

    /** `done`, `problem` or `skip`. */
    fun answer(mission: String, result: String, done: (PhoneTesterAnswer) -> Unit) =
        call({ login, key -> answer(login, key, mission, result, "") }) { reply ->
            if (reply is TesterReply.Ok) {
                store.write(MISSIONS, (list(MISSIONS) + mission).distinct().joinToString(SEPARATOR))
            }
            done(PhoneTesterAnswer.of(reply))
        }

    /** Everything the server holds about this user. */
    fun export(done: (PhoneTesterAnswer) -> Unit) = call({ login, key -> export(login, key) }, done = answered(done))

    // ---- reports ---------------------------------------------------------------------------------------------------

    /** Queues a report and sends it when there is a network. False when the phone cannot store it. */
    internal fun queue(id: String, body: String): Boolean {
        if (!isTester || !outbox.add(id, body)) return false
        sync {}
        changed()
        return true
    }

    /** The reports the server has, null when it did not answer. */
    fun reports(done: (List<PhoneSentReport>?) -> Unit) = call({ login, key -> reports(login, key) }) { reply ->
        done((reply as? TesterReply.Ok)?.let { PhoneSentReport.list(it.value) })
    }

    /** Takes back the agreement given for one report: it is erased with its picture. */
    fun eraseReport(id: String, done: (PhoneTesterAnswer) -> Unit) =
        call({ login, key -> eraseReport(login, key, id) }, done = answered(done))

    // ---- taking back -----------------------------------------------------------------------------------------------

    /**
     * Deletes the measurements of all this user's phones ([PhoneWithdrawal.TELEMETRY]), leaves the programme and keeps
     * the profile, or deletes everything. The access is kept until the server confirms: nothing else could ask again.
     * [done]: false when the server did not confirm; it is then asked again by [syncIfDue].
     */
    fun withdraw(what: PhoneWithdrawal, done: (Boolean) -> Unit) {
        withdrawalsAre(withdrawals + what)
        if (what != PhoneWithdrawal.TELEMETRY) outbox.clear()
        settle(done)
        changed()
    }

    /** Asks the server for what was withdrawn and is not confirmed yet; true when nothing waits. */
    private fun settle(done: (Boolean) -> Unit) {
        val next = if (isLeaving) PhoneWithdrawal.ALL else withdrawals.firstOrNull()
        if (next == null) return done(true)
        var confirmed = false
        val ask: TesterClient.(String, String) -> TesterReply = { login, key ->
            when (next) {
                PhoneWithdrawal.TELEMETRY -> eraseTelemetry(login, key)
                PhoneWithdrawal.PROGRAMME -> leaveProgramme(login, key)
                PhoneWithdrawal.ALL -> erase(login, key)
            }
        }
        call(ask, { answer ->
            confirmed = true
            if (next == PhoneWithdrawal.ALL || (next == PhoneWithdrawal.PROGRAMME && answer["erased"] == true)) {
                withdrawalsAre(emptyList())
                forget()
            } else {
                withdrawalsAre(withdrawals - next)
                if (next == PhoneWithdrawal.PROGRAMME) left(answer)
            }
        }) { if (confirmed) settle(done) else done(false) }
    }

    private fun left(answer: Map<*, *>) {
        keep(answer)
        outbox.clear()
        moments.clear()
        store.write(MISSIONS, null)
    }

    /**
     * The access and what waits are deleted from this phone, the install id included: enrolling again later is a new
     * phone for the server. Only the reminder of a deletion never confirmed stays.
     */
    fun forget() {
        closeWithdrawals()
        outbox.clear()
        moments.clear()
        profile = null
        user = null
        store.secret = null
        listOf(INSTALL, DEVICE, ENDED, PROFILE, USER, LAST_SYNC, MISSIONS, DEPARTMENTS, TOLD).forEach {
            store.write(it, null)
        }
        changed()
    }

    /** The access is about to be forgotten or replaced: what it could still ask becomes a reminder. */
    private fun closeWithdrawals() {
        if (withdrawals.isNotEmpty()) hasOldRequest = true
        withdrawalsAre(emptyList())
    }

    companion object {
        /** The invitation in [typed], a code or a whole link; null when it is not one. */
        fun invitation(typed: String): String? = TesterCode.normalize(typed)

        /** The departments whose maps the link in [typed] proposes. */
        fun departmentsIn(typed: String): List<String> = TesterCode.departments(typed)

        fun recoveryCode(typed: String): String? = RecoveryCode.normalize(typed)

        /** A recovery code grouped to be read. */
        fun shown(code: String): String = RecoveryCode.show(code)

        /** What can be said of a user name without the network. */
        fun isWellFormed(username: String): Boolean = UsernameRules.wellFormed(username)

        private const val INSTALL = "install_id"
        private const val DEVICE = "device"
        private const val ENDED = "access_ended"
        private const val PROFILE = "profile"
        private const val USER = "user"
        private const val LAST_SYNC = "last_sync_ms"
        private const val MISSIONS = "answered_missions"
        private const val WITHDRAWALS = "withdrawals_waiting"
        private const val OLD_REQUEST = "old_request"
        private const val DEPARTMENTS = "departments"
        private const val TOLD = "suspension_told"
        private const val FLAG = "true"
        private const val SEPARATOR = ","
        private const val UNAUTHORIZED = 401
        private const val SYNC_EVERY_MS = 24 * 60 * 60_000L
    }
}
