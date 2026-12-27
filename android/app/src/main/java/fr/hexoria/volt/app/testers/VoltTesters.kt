package fr.hexoria.volt.app.testers

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.organicmaps.BuildConfig
import app.organicmaps.R
import fr.hexoria.volt.app.maps.VoltOfflineDownload
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.telemetry.VoltTelemetryHost
import fr.hexoria.volt.app.update.VoltUpdates
import fr.hexoria.volt.ev.telemetry.ConsentLevel
import fr.hexoria.volt.ev.testers.ReportOutbox
import fr.hexoria.volt.ev.testers.TesterAccess
import fr.hexoria.volt.ev.testers.TesterClient
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.TesterReply
import fr.hexoria.volt.ev.testers.TesterReport
import fr.hexoria.volt.ev.testers.UserProfile
import fr.hexoria.volt.ev.update.UpdateChannel
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The private tester programme on this phone (docs/volt/TESTERS.md). One invitation gives one access, for this phone
 * only: it opens the private updates and maps, and carries the reports. Test builds only.
 *
 * Nothing here is needed to navigate: every call to the server runs in the background and its failure changes nothing
 * on the map.
 */
@Suppress("TooManyFunctions")
object VoltTesters {
    private const val SYNC_WORK = "voltnav-testers-sync"
    private const val SEND_WORK = "voltnav-testers-send"
    private const val SYNC_HOURS = 24L

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "volt-testers").apply { isDaemon = true }
    }
    private val main by lazy { Handler(Looper.getMainLooper()) }

    /** Another server in tests. */
    internal var client = TesterClient(BuildConfig.VOLT_TESTERS_URL.ifEmpty { TesterClient.BASE }) {
        Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
    }

    val allowed: Boolean get() = BuildConfig.VOLT_TESTERS_ALLOWED

    /** This phone has an access, as a tester or only as a user with a profile. */
    @JvmStatic
    fun enrolled(context: Context): Boolean = allowed && TesterStore(context).device.isNotEmpty()

    /** An enrolled phone whose access still exists. */
    fun active(context: Context): Boolean = enrolled(context) && !TesterStore(context).accessEnded

    /** Takes part in the programme: reports, missions, private versions. */
    fun tester(context: Context): Boolean = active(context) && TesterStore(context).user?.tester != false

    /** A tester who came in before a user name was required: the programme asks for it, the navigation never does. */
    fun nameless(context: Context): Boolean =
        tester(context) && TesterStore(context).user?.let { it.username == null } == true

    /** Why the private files stay closed to this phone, so that a screen offers what helps. */
    enum class FilesAccess { NONE, REFUSED, ENDED }

    /** To be read once a private file was refused. Someone enrolled is never asked for an invitation again. */
    fun whyRefused(context: Context): FilesAccess = when {
        tester(context) -> FilesAccess.REFUSED

        // Without a name there is no recovery code: only an invitation helps.
        enrolled(context) && TesterStore(context).run { accessEnded && user?.username != null } -> FilesAccess.ENDED

        else -> FilesAccess.NONE
    }

    private fun outbox(context: Context) = ReportOutbox(File(context.filesDir, "testers/outbox"))

    /** Runs [work] on the tester thread, then [done] on the main one. */
    fun <T> background(work: () -> T, done: (T) -> Unit) = io.execute {
        val r = work()
        main.post { done(r) }
    }

    // ---- enrolment -------------------------------------------------------------------------------------------------

    internal fun installation(context: Context) =
        TesterClient.Installation(TesterStore(context).installId, BuildConfig.VERSION_CODE, "android")

    /** Exchanges an invitation for this phone's own access. Blocking. */
    fun enroll(context: Context, code: String, username: String, email: String?, age15: Boolean): TesterReply =
        adopt(context, client.enroll(code, username, email, age15, installation(context)))

    /** The same invitation, for a phone that already has a profile: nothing else changes. Blocking. */
    fun join(context: Context, code: String): TesterReply =
        call(context, request = { login, key -> join(login, key, code) }) { m ->
            keep(context, m)
            openFiles(context)
            start(context)
        }

    /** Keeps the access that [reply] gives; an incomplete one is no answer at all. */
    internal fun adopt(context: Context, reply: TesterReply): TesterReply {
        if (reply !is TesterReply.Ok) return reply
        save(context, TesterClient.access(reply.value) ?: return TesterReply.Unreachable)
        start(context)
        return reply
    }

    private fun start(context: Context) = main.post {
        VoltTelemetryHost.apply()
        VoltUpdates.applyMapsCredentials(context.applicationContext)
        // The access opens the search files of the maps already on the phone.
        VoltOfflineDownload.accessGranted(context)
        VoltUpdates.schedule(context.applicationContext)
        schedule(context.applicationContext)
    }

    /** Keeps the access, encrypted, with nothing shared yet. */
    internal fun save(context: Context, access: TesterAccess) = synchronized(identity) {
        TelemetryPrefs(context).run {
            deviceToken = "" // asked for with the first level chosen, see [openTelemetry]
            // A choice made for another access, or by hand before, is not a choice for this one.
            setLevels(emptySet(), System.currentTimeMillis(), erase = false)
        }
        TesterStore(context).run {
            device = access.device
            key = access.key
            accessEnded = false
            closeWithdrawals()
        }
        // A profile alone opens no private file: an access typed by hand before must keep working.
        if (access.user?.tester != false) openFiles(context)
        keep(context, access.profile, access.user)
    }

    /** A tester's access is also the one of the private updates and maps. */
    private fun openFiles(context: Context) {
        val store = TesterStore(context)
        VoltUpdates.prefs(context).run {
            login = store.device
            password = store.key
            autoCheck = true
            lastError = null
        }
    }

    /**
     * The access of a tester is on the phone, but the private files were asked for without it: its password could not
     * be read, or the user joined from another phone. Main thread; true when it was put back.
     */
    private fun openFilesAgain(context: Context): Boolean {
        val access = access(context)
        val prefs = VoltUpdates.prefs(context)
        if (!tester(context) || leaving(context) || access.key.isEmpty()) return false
        val missing = when (prefs.login) {
            "" -> true
            access.device -> prefs.password != access.key
            else -> false // an access typed by hand stays
        }
        if (!missing) return false
        openFiles(context)
        VoltUpdates.applyMapsCredentials(context)
        return true
    }

    /** The user asks again for the files that were refused. Main thread. */
    fun retryFiles(context: Context) {
        openFilesAgain(context)
        VoltOfflineDownload.accessGranted(context)
    }

    /** An access typed by hand is not this one, and stays. */
    private fun closeFiles(context: Context) {
        VoltUpdates.prefs(context).run {
            if (login == TesterStore(context).device) {
                login = ""
                password = ""
                clearOffer()
            }
        }
        VoltUpdates.applyMapsCredentials(context)
    }

    internal fun keep(context: Context, m: Map<*, *>) = keep(context, TesterProfile.of(m), UserProfile.of(m))

    private fun keep(context: Context, profile: TesterProfile, user: UserProfile?) {
        val store = TesterStore(context)
        UpdateChannel.of(profile.channel)?.takeIf { profile.channel != store.profile?.channel }
            ?.let { VoltUpdates.prefs(context).channel = it }
        store.profile = profile
        val before = store.user?.tester
        store.user = user
        if (user?.tester == true && before == false) {
            TelemetryPrefs(context).joinedProgramme()
            // Joined from another phone: this one gets the files too.
            main.post { if (openFilesAgain(context)) VoltOfflineDownload.accessGranted(context) }
        }
        if (user?.tester == false && before == true) stopTestSharing(context) // here, or on another phone
        store.lastSyncMs = System.currentTimeMillis()
        VoltSuspension.tell(context, user?.suspension)
    }

    // ---- consent ---------------------------------------------------------------------------------------------------

    /** Out of the programme: the sharing chosen for it stops, the one chosen before it goes on (IDENTITY.md §6). */
    private fun stopTestSharing(context: Context) {
        TelemetryPrefs(context).leftProgramme(System.currentTimeMillis())
        main.post { VoltTelemetryHost.apply() }
        send(context)
    }

    fun levels(context: Context): Set<ConsentLevel> = TelemetryPrefs(context).levels.orEmpty()

    /**
     * Applies the tester's choice at once on the phone (what waits is filtered, nothing withdrawn leaves any more),
     * then tells the server as soon as it can be reached. [erase]: also delete there what the withdrawn levels sent.
     */
    fun setLevels(context: Context, levels: Set<ConsentLevel>, erase: Boolean) {
        if (leaving(context)) return
        TelemetryPrefs(context).setLevels(levels, System.currentTimeMillis(), erase)
        VoltTelemetryHost.apply()
        send(context)
    }

    // ---- reports ---------------------------------------------------------------------------------------------------

    /** Queues a report and sends it when there is a network. False when the phone cannot store it. Blocking. */
    fun report(context: Context, report: TesterReport, screenshotBase64: String?): Boolean {
        if (!outbox(context).add(report.id, report.json(screenshotBase64))) return false
        send(context)
        return true
    }

    /** Takes back one report and its screenshot, erased from the server. Blocking. */
    fun eraseReport(context: Context, id: String): TesterReply =
        call(context) { login, key -> eraseReport(login, key, id) }

    fun waitingReports(context: Context): Int = outbox(context).pending().size

    // ---- exchanges with the server ---------------------------------------------------------------------------------

    /** The access of this phone at one moment: an answer only counts for the access that asked. */
    internal data class Access(val device: String, val key: String)

    /** Held while the access is made, replaced or forgotten, and while an answer is applied; never during a request. */
    private val identity = Any()

    internal fun access(context: Context) = TesterStore(context).run { Access(device, key) }

    /**
     * One call with this phone's access. A refused access ends the participation until a new invitation. [apply] gets
     * the object the server answers. An answer that comes once the access was replaced or forgotten changes nothing
     * here, and reads as no answer. Blocking.
     */
    internal fun call(
        context: Context,
        access: Access = access(context),
        request: TesterClient.(login: String, key: String) -> TesterReply,
        apply: (Map<*, *>) -> Unit = {},
    ): TesterReply {
        if (access(context) != access) return TesterReply.Unreachable
        // Asked without its key, the server would refuse, and the refusal would end the participation for good.
        if (access.key.isEmpty() && TesterStore(context).keyLocked) return TesterReply.Unreachable
        val reply = client.request(access.device, access.key)
        synchronized(identity) {
            if (access(context) != access) return TesterReply.Unreachable
            if (reply is TesterReply.Refused && reply.status == HttpURLConnection.HTTP_UNAUTHORIZED) end(context)
            ((reply as? TesterReply.Ok)?.value as? Map<*, *>)?.let(apply)
        }
        return reply
    }

    fun call(context: Context, request: TesterClient.(login: String, key: String) -> TesterReply): TesterReply =
        call(context, access(context), request)

    /** What to tell the user of a [reply] that is not Ok: a refusal is never said to be a silent server. */
    fun failure(context: Context, reply: TesterReply): Int = when {
        enrolled(context) && !active(context) -> VoltSuspension.endedTitle(context)
        reply is TesterReply.Refused && reply.error == "too_many" -> R.string.volt_testers_error_many
        reply is TesterReply.Refused -> R.string.volt_testers_refused
        else -> R.string.volt_testers_failed
    }

    /**
     * A private file was refused to this access: the tester server says whether it still exists, without waiting for
     * the daily exchange. Main thread.
     */
    fun verify(context: Context) {
        val app = context.applicationContext
        if (openFilesAgain(app)) return VoltOfflineDownload.accessGranted(app)
        if (tester(app) && VoltUpdates.prefs(app).login == TesterStore(app).device) background({ sync(app) }) {}
    }

    /** Revoked: collection stops and nothing waiting is kept. Navigation, places and settings stay as they are. */
    private fun end(context: Context) {
        if (!enrolled(context) || TesterStore(context).accessEnded) return
        TesterStore(context).accessEnded = true
        TelemetryPrefs(context).setLevels(emptySet(), System.currentTimeMillis(), erase = false)
        outbox(context).clear()
        // Who asked for the deletion knows; the screen says whether it was confirmed.
        if (TesterStore(context).withdrawals.isEmpty()) VoltSuspension.tellEnded(context)
        main.post {
            VoltTelemetryHost.apply()
            // From now on as a phone without an access, unless a new one came meanwhile.
            synchronized(identity) { if (!active(context)) closeFiles(context.applicationContext) }
        }
    }

    /** Reads the profile (held versions, missions) and sends what waits. Blocking; false when something remains. */
    fun sync(context: Context): Boolean {
        if (!active(context)) return true
        val leaving = leaving(context)
        val settled = settle(context)
        if (leaving || !settled) return settled
        var kept = false
        call(context, request = { login, key -> sync(login, key, BuildConfig.VERSION_CODE) }) { m ->
            keep(context, m)
            kept = true
            // Erased from another phone of the same user: nothing more leaves this one either.
            if (m["telemetry"] == false && TelemetryPrefs(context).deviceToken.isNotEmpty()) telemetryErased(context)
        }
        return kept && flush(context)
    }

    /** Contests the suspension of this user. Blocking. */
    fun appeal(context: Context, message: String): TesterReply =
        call(context, request = { login, key -> appeal(login, key, message) }) { keep(context, it) }

    /** One at a time: a replaced worker may still be in its last request. */
    private fun flush(context: Context): Boolean = synchronized(sending) { flushAlone(context) }

    private val sending = Any()

    private fun flushAlone(context: Context): Boolean {
        if (leaving(context)) return settle(context)
        if (!settle(context)) {
            VoltTelemetryHost.sendChoice(context) // the levels kept go on: the server must know the others stopped
            return false
        }
        // Suspended: the reports wait on the phone, and a withdrawal still reaches the telemetry.
        if (TesterStore(context).user?.suspension != null) return VoltTelemetryHost.sendChoice(context)
        // What this access wrote leaves with it only.
        val access = access(context)
        val reports = outbox(context).flush { body ->
            call(context, access, request = { login, key -> report(login, key, body) })
        }
        return openTelemetry(context) && VoltTelemetryHost.sendChoice(context) && reports
    }

    /** The right to send measurements, asked for only once a level is chosen. Blocking. */
    private fun openTelemetry(context: Context): Boolean {
        val prefs = TelemetryPrefs(context)
        if (prefs.levels.isNullOrEmpty() || prefs.deviceToken.isNotEmpty()) return true
        var opened = false
        call(context, request = { login, key -> openTelemetry(login, key) }) { m ->
            (m["telemetry_token"] as? String)?.let {
                prefs.deviceToken = it
                opened = true
            }
        }
        return opened
    }

    private fun telemetryErased(context: Context) {
        TelemetryPrefs(context).run {
            setLevels(emptySet(), System.currentTimeMillis(), erase = false)
            deviceToken = ""
            resetSalt()
        }
        main.post { VoltTelemetryHost.apply() }
    }

    // ---- taking back -----------------------------------------------------------------------------------------------

    /**
     * Deletes the measurements of all this user's phones; the rest stays. This phone stops sharing at once, whatever
     * the server answers. [done], on the main thread: false when the server did not confirm; it is then asked again
     * by itself, see [TesterStore.withdrawals].
     */
    fun eraseTelemetry(context: Context, done: (Boolean) -> Unit) = withdraw(context, Withdrawal.TELEMETRY, done)

    /**
     * Leaves the programme and keeps the profile. Only for a user who has a name: for anyone else the server erases
     * everything, which is what [eraseAll] says it does. Same [done] as [eraseTelemetry].
     */
    fun leaveProgramme(context: Context, done: (Boolean) -> Unit) = withdraw(context, Withdrawal.PROGRAMME, done)

    /**
     * Deletes everything the servers hold about this tester, telemetry included, then leaves the programme here.
     * The access is kept until the server confirms: nothing else could ask again. Same [done] as [eraseTelemetry].
     */
    fun eraseAll(context: Context, done: (Boolean) -> Unit) = withdraw(context, Withdrawal.ALL, done)

    /** The deletion of everything was asked for and the server did not confirm it yet: nothing else may start. */
    fun leaving(context: Context): Boolean = Withdrawal.ALL in TesterStore(context).withdrawals

    private fun withdraw(context: Context, what: Withdrawal, done: (Boolean) -> Unit) {
        val app = context.applicationContext
        TesterStore(app).run { withdrawals += what }
        TelemetryPrefs(app).run {
            val now = System.currentTimeMillis()
            if (what == Withdrawal.PROGRAMME) {
                stopTestLevels(now)
            } else {
                setLevels(emptySet(), now, erase = false)
                // Without its token this phone cannot send, even if a level is chosen before the server confirms.
                deviceToken = ""
                resetSalt()
            }
        }
        VoltTelemetryHost.apply()
        background({
            if (what != Withdrawal.TELEMETRY) outbox(app).clear()
            VoltDataExport.forget(app)
            settle(app)
        }) { confirmed ->
            if (!confirmed && active(app)) send(app)
            done(confirmed)
        }
    }

    /** Asks the server for what was withdrawn and is not confirmed yet. Blocking; true when nothing waits. */
    internal fun settle(context: Context): Boolean {
        val access = access(context)
        val waiting = TesterStore(context).withdrawals
        return if (Withdrawal.ALL in waiting) {
            ask(context, access, Withdrawal.ALL)
        } else {
            waiting.all { ask(context, access, it) }
        }
    }

    private fun ask(context: Context, access: Access, what: Withdrawal): Boolean {
        var confirmed = false
        val request: TesterClient.(String, String) -> TesterReply = { login, key ->
            when (what) {
                Withdrawal.TELEMETRY -> eraseTelemetry(login, key)
                Withdrawal.PROGRAMME -> leaveProgramme(login, key)
                Withdrawal.ALL -> erase(login, key)
            }
        }
        call(context, access, request) { answer ->
            confirmed = true
            if (what == Withdrawal.ALL || (what == Withdrawal.PROGRAMME && answer["erased"] == true)) {
                main.post { erased(context, access) }
            } else {
                TesterStore(context).run { withdrawals -= what }
                if (what == Withdrawal.PROGRAMME) left(context, answer)
            }
        }
        return confirmed
    }

    /** The server confirmed that [access] and all it held are gone: only that access is forgotten here. */
    private fun erased(context: Context, access: Access) = synchronized(identity) {
        if (access(context) != access) return
        TesterStore(context).withdrawals = emptySet() // confirmed
        leave(context)
    }

    internal fun left(context: Context, answer: Map<*, *>) {
        keep(context, answer)
        outbox(context).clear()
        TesterStore(context).run {
            markers = emptyList()
            answeredMissions = emptySet()
        }
    }

    /** Leaves the programme on this phone: the access, the sharing and what waits are deleted. Main thread. */
    fun leave(context: Context) = synchronized(identity) {
        val app = context.applicationContext
        TelemetryPrefs(app).forgetTester()
        closeFiles(app)
        TesterStore(app).clear()
        VoltTelemetryHost.apply()
        workManager(app)?.cancelUniqueWork(SYNC_WORK)
        io.execute {
            outbox(app).clear()
            VoltDataExport.forget(app)
        }
    }

    /** Once a day with a network. Called at application start. */
    fun schedule(context: Context) {
        if (!active(context)) return
        val request = PeriodicWorkRequestBuilder<SyncWorker>(
            SYNC_HOURS,
            TimeUnit.HOURS,
        ).setConstraints(online()).build()
        workManager(context)?.enqueueUniquePeriodicWork(SYNC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** A new try at once: behind the one before, it would wait for the end of its back-off, hours after failures. */
    private fun send(context: Context) {
        val request = OneTimeWorkRequestBuilder<SendWorker>().setConstraints(online()).build()
        workManager(context)?.enqueueUniqueWork(SEND_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Null when WorkManager is not ready (unit tests, a broken start-up provider): the next sync does the work. */
    private fun workManager(context: Context): WorkManager? = try {
        WorkManager.getInstance(context.applicationContext)
    } catch (@Suppress("SwallowedException") e: IllegalStateException) {
        null
    }

    class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result = if (sync(applicationContext)) Result.success() else Result.retry()
    }

    class SendWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            val done = !active(applicationContext) || flush(applicationContext)
            return if (done) Result.success() else Result.retry()
        }
    }
}
