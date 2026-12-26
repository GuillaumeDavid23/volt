package fr.hexoria.volt.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.LiveData
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.organicmaps.BuildConfig
import app.organicmaps.R
import app.organicmaps.sdk.downloader.MapManager
import fr.hexoria.volt.app.testers.SecretBox
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.ui.uiLocale
import fr.hexoria.volt.ev.telemetry.TelemetryTypes
import fr.hexoria.volt.ev.telemetry.VoltTelemetry
import fr.hexoria.volt.ev.update.ApkFacts
import fr.hexoria.volt.ev.update.ApkProblem
import fr.hexoria.volt.ev.update.DownloadedApkCheck
import fr.hexoria.volt.ev.update.InstalledApp
import fr.hexoria.volt.ev.update.ManifestProblem
import fr.hexoria.volt.ev.update.Sha256Stream
import fr.hexoria.volt.ev.update.SignedManifest
import fr.hexoria.volt.ev.update.UpdateChannel
import fr.hexoria.volt.ev.update.UpdateCheck
import fr.hexoria.volt.ev.update.UpdateDecision
import fr.hexoria.volt.ev.update.UpdateKeys
import fr.hexoria.volt.ev.update.UpdateManifest
import fr.hexoria.volt.ev.update.UpdateRelease
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Private updates of the test builds (docs/volt/UPDATES.md §6): signed manifests on volt.hexoria.fr/updates/, APK
 * downloaded with resume, every check of [DownloadedApkCheck] before PackageInstaller. Test builds only
 * ([BuildConfig.VOLT_UPDATES_ALLOWED]): a Play build must never update itself (Play policy).
 */
object VoltUpdates {
    const val BASE_URL = "https://volt.hexoria.fr/updates/v1"
    private const val PREFS = "volt_updates"
    private const val CHECK_WORK = "voltnav-update-check"
    private const val DOWNLOAD_WORK = "voltnav-update-download"
    private const val CHANNEL_ID = "volt_updates"
    private const val NOTIFICATION_ID = 0x5641
    private const val CHECK_HOURS = 12L

    val allowed: Boolean get() = BuildConfig.VOLT_UPDATES_ALLOWED

    fun prefs(context: Context): UpdatePrefs = UpdatePrefs(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    /**
     * The tester's login also opens the private map server of the build (-Pvolt.mapsBaseUrl, same HTTP Basic users
     * as the updates). Called once before the native framework starts; a changed login applies at the next start.
     */
    fun applyMapsCredentials(context: Context) {
        val p = prefs(context)
        MapManager.nativeSetServerCredentials(p.login, p.password)
    }

    /**
     * Periodic check, every 12 h with a network. Does nothing on builds without private updates. Called at application
     * start: a WorkManager that is not ready (unit tests, a broken start-up provider) only skips the check.
     */
    fun schedule(context: Context) {
        if (!allowed) return
        val work = try {
            WorkManager.getInstance(context)
        } catch (@Suppress("SwallowedException") e: IllegalStateException) {
            return
        }
        if (!prefs(context).autoCheck) {
            work.cancelUniqueWork(CHECK_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<CheckWorker>(CHECK_HOURS, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        work.enqueueUniquePeriodicWork(CHECK_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun startDownload(context: Context) {
        val wifiOnly = prefs(context).wifiOnly
        val network = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(DOWNLOAD_WORK, ExistingWorkPolicy.KEEP, request)
    }

    fun cancelDownload(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(DOWNLOAD_WORK)

    fun installedVersionCode(context: Context): Long = PackageInfoCompat.getLongVersionCode(packageInfo(context))

    @Suppress("DEPRECATION")
    private fun packageInfo(context: Context): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, 0)

    /** Downloads the channel manifests and decides. Network thread only. */
    fun check(context: Context): UpdateDecision {
        // First what the server holds back for this phone: a suspended version is not offered.
        VoltTesters.sync(context)
        val p = prefs(context)
        val app = InstalledApp(
            context.packageName,
            installedVersionCode(context),
            Build.VERSION.SDK_INT,
            Build.SUPPORTED_ABIS.toList(),
            p.channel,
        )
        val manifests = mutableListOf<SignedManifest>()
        var failed = false
        for (channel in p.channel.readable()) {
            val body = UpdateServer.get(p, "$BASE_URL/${channel.id}.json")
            val sig = UpdateServer.get(p, "$BASE_URL/${channel.id}.json.sig")
            if (body.code == 200 && sig.code == 200) {
                manifests += SignedManifest(channel, body.bytes, sig.bytes)
            } else if (body.code != HttpURLConnection.HTTP_NOT_FOUND) {
                failed = true
                p.lastError = if (body.code == HttpURLConnection.HTTP_UNAUTHORIZED) ERROR_ACCESS else ERROR_SERVER
            }
        }
        val checker = UpdateCheck(UpdateKeys.production())
        val decision = checker.decide(app, manifests, p.sequences(), System.currentTimeMillis(), held(context))
        checker.accepted.forEach { (channel, m) -> p.setSequence(channel, m.sequence) }
        p.lastCheckMs = System.currentTimeMillis()
        when (decision) {
            is UpdateDecision.Available -> {
                p.offer(decision.release, decision.revokedInstalled != null)
                if (!failed) p.lastError = null
            }

            is UpdateDecision.NoTrustedManifest -> p.lastError = problemCode(decision.problems.values.first())

            else -> if (!failed) {
                p.clearOffer()
                p.lastError = null
            }
        }
        return decision
    }

    private fun held(context: Context): Set<Long> =
        if (VoltTesters.enrolled(context)) TesterStore(context).profile?.held.orEmpty() else emptySet()

    /** Downloads [release] into the private files with resume, then checks it. Returns the file or null. */
    fun download(context: Context, release: UpdateRelease, stopped: () -> Boolean): File? {
        val p = prefs(context)
        p.lastError = null
        val dir = dir(context).apply { mkdirs() }
        if (!DownloadedApkCheck.hasRoomFor(release, StatFs(dir.path).availableBytes)) {
            p.lastError = ERROR_SPACE
            return null
        }
        dir.listFiles()?.filter { !it.name.startsWith("${release.versionCode}.") }?.forEach { it.delete() }
        val part = File(dir, "${release.versionCode}.apk.part")
        val done = File(dir, "${release.versionCode}.apk")
        if (!done.isFile) {
            if (!UpdateServer.download(p, release, part, stopped)) return null
            check(part.renameTo(done))
        }
        val problem = verify(context, done, release)
        if (problem != null) {
            done.delete()
            p.lastError = "apk_${problem.name.lowercase()}"
            return null
        }
        p.readyFile = done.path
        p.lastError = null
        return done
    }

    private fun dir(context: Context) = File(context.filesDir, "updates")

    /** The files of the version in use and of older ones: each weighs as much as the app. */
    internal fun dropInstalled(context: Context) {
        val installed = installedVersionCode(context)
        dir(context).listFiles().orEmpty()
            .filter { (it.name.substringBefore('.').toLongOrNull() ?: 0L) <= installed }
            .forEach { it.delete() }
    }

    /** What the download is doing, for the settings screen; null when WorkManager is not ready. */
    fun downloads(context: Context): LiveData<List<WorkInfo>>? = try {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkLiveData(DOWNLOAD_WORK)
    } catch (@Suppress("SwallowedException") e: IllegalStateException) {
        null
    }

    fun verify(context: Context, file: File, release: UpdateRelease): ApkProblem? {
        val info = archiveInfo(context, file)
        val facts = ApkFacts(
            packageName = info?.packageName,
            versionCode = info?.let { PackageInfoCompat.getLongVersionCode(it) } ?: 0L,
            signerSha256 = signers(info),
            fileSha256 = sha256(file),
            fileSize = file.length(),
        )
        return DownloadedApkCheck.problem(facts, release, context.packageName, installedVersionCode(context))
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(context: Context, file: File): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.P
        ) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return context.packageManager.getPackageArchiveInfo(file.path, flags)
    }

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo?): List<String> {
        info ?: return emptyList()
        val certs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val s = info.signingInfo ?: return emptyList()
            // With a key rotation the current signer is the last one of the history.
            if (s.hasMultipleSigners()) s.apkContentsSigners.toList() else s.signingCertificateHistory.takeLast(1)
        } else {
            info.signatures?.toList().orEmpty()
        }
        return certs.map { cert -> hex(MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())) }
    }

    private fun sha256(file: File): String {
        val s = Sha256Stream()
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                s.update(buf, 0, n)
            }
        }
        return s.hex()
    }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun problemCode(p: ManifestProblem) = "manifest_${p.name.lowercase()}"

    /** Tells the tester a version is available or ready, without ever installing by itself. */
    fun notify(context: Context, release: UpdateRelease, ready: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.volt_update_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            VoltUpdatesActivity.intent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val title = if (ready) R.string.volt_update_notif_ready else R.string.volt_update_notif_available
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(app.organicmaps.branding.R.drawable.ic_volt_notification)
            .setContentTitle(context.getString(title, release.versionName))
            .setContentText(release.notesFor(uiLocale(context).language)?.title.orEmpty())
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, n)
        } catch (@Suppress("SwallowedException") e: SecurityException) {
            // Notifications refused: the settings screen still shows the update.
        }
    }

    const val ERROR_ACCESS = "access"
    const val ERROR_SERVER = "server"
    const val ERROR_SPACE = "space"
    const val ERROR_SIZE = "apk_size"
    const val ERROR_NETWORK = "network"
    private const val MAX_RETRIES = 10
    private const val BUFFER = 64 * 1024

    class CheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            if (!allowed) return Result.success()
            dropInstalled(applicationContext)
            val p = prefs(applicationContext)
            val known = p.offeredVersionCode
            val d = check(applicationContext)
            if (d is UpdateDecision.Available &&
                d.release.versionCode != known
            ) {
                notify(applicationContext, d.release, false)
            }
            if (d is UpdateDecision.Available && p.wifiOnly) startDownload(applicationContext)
            return Result.success()
        }
    }

    class DownloadWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            val release = prefs(applicationContext).offered() ?: return Result.success()
            val file = download(applicationContext, release) { isStopped }
            if (file == null) {
                val away = prefs(applicationContext).lastError in setOf(ERROR_NETWORK, ERROR_SERVER)
                // Goes on from what was received, once the network is back.
                if (isStopped || (away && runAttemptCount < MAX_RETRIES)) return Result.retry()
                VoltTelemetry.emit(
                    TelemetryTypes.DOWNLOAD_ERROR,
                    mapOf("kind" to "update", "reason" to prefs(applicationContext).lastError),
                )
                return Result.failure()
            }
            notify(applicationContext, release, ready = file.isFile)
            return Result.success()
        }
    }
}

/** Settings and state of the private updates. Basic-auth access is per tester and stays in the private preferences. */
class UpdatePrefs(private val sp: SharedPreferences) {
    var channel: UpdateChannel
        get() = UpdateChannel.of(sp.getString(KEY_CHANNEL, null)) ?: UpdateChannel.ALPHA
        set(v) = sp.edit().putString(KEY_CHANNEL, v.id).apply()
    var wifiOnly: Boolean
        get() = sp.getBoolean(KEY_WIFI, true)
        set(v) = sp.edit().putBoolean(KEY_WIFI, v).apply()
    var autoCheck: Boolean
        get() = sp.getBoolean(KEY_AUTO, true)
        set(v) = sp.edit().putBoolean(KEY_AUTO, v).apply()
    var login: String
        get() = sp.getString(KEY_LOGIN, "").orEmpty()
        set(v) = sp.edit().putString(KEY_LOGIN, v.trim()).apply()
    var password: String
        get() = SecretBox.read(sp, KEY_PASSWORD)
        set(v) = SecretBox.write(sp, KEY_PASSWORD, v)
    var lastCheckMs: Long
        get() = sp.getLong(KEY_LAST_CHECK, 0)
        set(v) = sp.edit().putLong(KEY_LAST_CHECK, v).apply()
    var lastError: String?
        get() = sp.getString(KEY_ERROR, null)
        set(v) = sp.edit().putString(KEY_ERROR, v).apply()
    var readyFile: String?
        get() = sp.getString(KEY_READY, null)
        set(v) = sp.edit().putString(KEY_READY, v).apply()

    val offeredVersionCode: Long get() = sp.getLong(KEY_OFFER_VC, 0)
    val offeredBecauseRevoked: Boolean get() = sp.getBoolean(KEY_OFFER_REVOKED, false)

    fun sequences(): Map<UpdateChannel, Long> = UpdateChannel.entries.mapNotNull { c ->
        sp.getLong("seq_${c.id}", -1).takeIf { it >= 0 }?.let { c to it }
    }.toMap()

    fun setSequence(channel: UpdateChannel, sequence: Long) = sp.edit().putLong("seq_${channel.id}", sequence).apply()

    /** The offered release is kept as its manifest entry, re-checked against the signed manifest at each check. */
    fun offer(release: UpdateRelease, revoked: Boolean) {
        sp.edit()
            .putLong(KEY_OFFER_VC, release.versionCode)
            .putString(KEY_OFFER, ReleaseCodec.encode(release))
            .putBoolean(KEY_OFFER_REVOKED, revoked)
            .apply()
    }

    fun offered(): UpdateRelease? = sp.getString(KEY_OFFER, null)?.let { ReleaseCodec.decode(it) }

    fun clearOffer() =
        sp.edit().remove(KEY_OFFER).remove(KEY_OFFER_VC).remove(KEY_OFFER_REVOKED).remove(KEY_READY).apply()

    private companion object {
        const val KEY_CHANNEL = "channel"
        const val KEY_WIFI = "wifi_only"
        const val KEY_AUTO = "auto_check"
        const val KEY_LOGIN = "login"
        const val KEY_PASSWORD = "password"
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_ERROR = "last_error"
        const val KEY_READY = "ready_file"
        const val KEY_OFFER = "offer"
        const val KEY_OFFER_VC = "offer_vc"
        const val KEY_OFFER_REVOKED = "offer_revoked"
    }
}

/** Stores one release as a one-release manifest, so the same parser reads it back. */
internal object ReleaseCodec {
    fun encode(r: UpdateRelease): String = buildString {
        append("{\"schema\":1,\"channel\":\"alpha\",\"sequence\":0,\"issued_at\":\"1970-01-01T00:00:00Z\",")
        append("\"expires_at\":\"2999-01-01T00:00:00Z\",\"key_id\":\"local\",\"app_id\":\"\",")
        append("\"signing_cert_sha256\":[\"${UpdateKeys.K1_SHA256}\"],\"releases\":[{")
        append("\"version_code\":${r.versionCode},\"version_name\":${q(r.versionName)},\"commit\":${q(r.commit)},")
        append("\"size\":${r.size},\"sha256\":\"${r.sha256}\",\"url\":${q(r.url)},\"min_sdk\":${r.minSdk},")
        append(
            "\"abis\":[${r.abis.joinToString(",") {
                q(it)
            }}],\"min_installed_version_code\":${r.minInstalledVersionCode},",
        )
        append("\"published_at\":${q(r.publishedAt)},\"critical\":${r.critical},\"notes\":{")
        append(
            r.notes.entries.joinToString(",") { (lang, n) ->
                "${q(lang)}:{\"title\":${q(n.title)},\"highlights\":[${n.highlights.joinToString(",") { q(it) }}]}"
            },
        )
        append("}}]}")
    }

    fun decode(s: String): UpdateRelease? = try {
        UpdateManifest.parse(s).releases.firstOrNull()
    } catch (@Suppress("SwallowedException") e: IllegalArgumentException) {
        null
    }

    private fun q(s: String) = buildString {
        append('"')
        for (c in s) {
            when {
                c == '"' || c == '\\' -> append('\\').append(c)
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}

/** HTTPS with the tester's basic-auth access. Never follows a redirect to another host or to plain HTTP. */
internal object UpdateServer {
    private const val TIMEOUT_MS = 20_000

    /** Replaced in tests. */
    internal var connection: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection }

    class Reply(val code: Int, val bytes: ByteArray)

    private fun open(p: UpdatePrefs, url: String): HttpURLConnection {
        require(url.startsWith("https://volt.hexoria.fr/")) { "update url outside volt.hexoria.fr" }
        return connection(url).apply {
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = false
            // The default names the phone model and Android version: the server needs neither (privacy policy §12).
            setRequestProperty("User-Agent", "VoltNav-updates/1")
            if (p.login.isNotEmpty()) {
                val auth = Base64.encodeToString("${p.login}:${p.password}".toByteArray(), Base64.NO_WRAP)
                setRequestProperty("Authorization", "Basic $auth")
            }
        }
    }

    fun get(p: UpdatePrefs, url: String): Reply = try {
        val c = open(p, url)
        try {
            val code = c.responseCode
            Reply(code, if (code == 200) c.inputStream.use { it.readBytes() } else ByteArray(0))
        } finally {
            c.disconnect()
        }
    } catch (@Suppress("SwallowedException") e: IOException) {
        Reply(-1, ByteArray(0))
    }

    /** Resumes [part] with HTTP Range. Returns true once the file has the announced size. */
    fun download(p: UpdatePrefs, release: UpdateRelease, part: File, stopped: () -> Boolean): Boolean {
        if (part.length() > release.size) part.delete()
        // Cut between the last byte and the checks: the server has nothing more to send.
        if (part.length() == release.size) return true
        return try {
            val c = open(p, release.url)
            if (part.length() > 0) c.setRequestProperty("Range", "bytes=${part.length()}-")
            try {
                val code = c.responseCode
                if (code == 200) part.delete() // the server ignored the range: start again
                if (code != 200 && code != HttpURLConnection.HTTP_PARTIAL) {
                    p.lastError =
                        if (code ==
                            HttpURLConnection.HTTP_UNAUTHORIZED
                        ) {
                            VoltUpdates.ERROR_ACCESS
                        } else {
                            VoltUpdates.ERROR_SERVER
                        }
                    return false
                }
                c.inputStream.use { receive(it, part, release.size, stopped) }
            } finally {
                c.disconnect()
            }
            val left = release.size - part.length()
            if (left > 0 && !stopped()) p.lastError = VoltUpdates.ERROR_NETWORK
            if (left < 0) p.lastError = VoltUpdates.ERROR_SIZE
            left == 0L
        } catch (@Suppress("SwallowedException") e: IOException) {
            p.lastError = VoltUpdates.ERROR_NETWORK
            false
        }
    }

    /** Adds to [part] what comes, and stops once it is larger than [size]. */
    private fun receive(input: InputStream, part: File, size: Long, stopped: () -> Boolean) =
        RandomAccessFile(part, "rw").use { out ->
            out.seek(out.length())
            val buf = ByteArray(64 * 1024)
            while (!stopped() && out.length() <= size) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
            }
        }
}
