package fr.hexoria.volt.app.tables

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import app.organicmaps.BuildConfig
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.VoltSavedState
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.ev.PackedAsset
import fr.hexoria.volt.ev.tables.DataTable
import fr.hexoria.volt.ev.tables.RemoteSettings
import fr.hexoria.volt.ev.tables.RolloutBucket
import fr.hexoria.volt.ev.tables.TableStore
import fr.hexoria.volt.ev.tables.TableUpdate
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The national data files of VoltNav (vehicles, prices, tolls, chargers, settings), from the APK or from a newer signed
 * release of our server, without a new version of the app (docs/volt/REMOTE_UPDATES.md). Asked for once a day in the
 * background and from Réglages > Mises à jour; a release comes into use when the app starts with no trip to resume.
 */
object VoltTables {
    private const val TAG = "VoltTables"
    private const val DIR = "volt-tables"
    private const val PREFS = "volt_tables"
    private const val KEY_PHONE = "phone"
    private const val KEY_CHECKED = "checked_ms"
    private const val WORK = "volt-tables"

    /** Set while a trip is under way, until its end ([fr.hexoria.volt.app.VoltTripResume]). */
    private const val KEY_TRIP = "volt_trip_snapshot"

    /** Files up to this come on mobile data too, whatever the Wi-Fi setting: the whole set is about 2.5 MB. */
    private const val SMALL_BYTES = 4L * 1024 * 1024

    /** What the last check of this process gave. */
    sealed interface Result {
        data class Done(val outcome: TableUpdate.Outcome) : Result

        /** [reason] is one of the constants of [VoltDataManager] or the text of the error. */
        data class Failed(val reason: String) : Result
    }

    internal var worker: Executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var store: TableStore? = null

    private fun store(context: Context): TableStore = store ?: synchronized(this) {
        store ?: TableStore(File(context.applicationContext.filesDir, DIR)).also { store = it }
    }

    /** First thing when the process starts: decides which tables this process uses. Never stops the app. */
    @Suppress("TooGenericExceptionCaught")
    fun start(app: Application) {
        try {
            val tripUnderWay = VoltSavedState.string(app, KEY_TRIP) != null
            if (store(app).start(crashed(app), tripUnderWay)) Log.w(TAG, "The last release of the tables is taken back")
            val settings = store(app).open(DataTable.SETTINGS, null) ?: return
            val phone = bucket(app)
            RemoteSettings.use(
                RemoteSettings.parse(
                    settings.bufferedReader().use {
                        it.readText()
                    },
                ),
            ) { phone.of(it.id) }
        } catch (e: Exception) {
            Log.e(TAG, "The tables of the APK are used", e)
        }
    }

    /** The previous process ended in a crash. Android tells from version 11 on; before, only the server takes back. */
    private fun crashed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val last = context.getSystemService(ActivityManager::class.java)
            ?.getHistoricalProcessExitReasons(context.packageName, 0, 1)?.firstOrNull()
        return last?.reason == ApplicationExitInfo.REASON_CRASH ||
            last?.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
    }

    /** The file of [table] in use: the published one when it is newer, else the one of the APK. */
    fun open(context: Context, table: DataTable): InputStream =
        store(context).open(table, bundledVersion(context, table)) ?: requireNotNull(bundled(context, table)) {
            "${table.id} is not in the APK"
        }

    /** Date of [table] in use; null when it has none. */
    fun version(context: Context, table: DataTable): String? =
        store(context).version(table, bundledVersion(context, table))

    /** A release waits for the next start of the app. */
    fun isStaged(context: Context): Boolean = store(context).staged != null

    private fun bundled(context: Context, table: DataTable): InputStream? =
        table.asset?.let { PackedAsset.stream("volt/$it", context.assets::open) }

    private val versions = mutableMapOf<DataTable, String?>()

    private fun bundledVersion(context: Context, table: DataTable): String? = synchronized(versions) {
        versions.getOrPut(table) { bundled(context, table)?.use(table::dateOf) }
    }

    /** A random number of this phone, for the progressive releases; never sent. */
    private fun bucket(context: Context): RolloutBucket {
        val prefs = prefs(context)
        val phone = prefs.getString(KEY_PHONE, null)
            ?: UUID.randomUUID().toString().also { prefs.edit { putString(KEY_PHONE, it) } }
        return RolloutBucket(phone)
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Last time the server answered with a release that could be read, epoch ms. */
    fun checkedAtMs(context: Context): Long? = prefs(context).getLong(KEY_CHECKED, 0).takeIf { it > 0 }

    /** Asks the server and downloads what is new. [done] on the main thread. */
    fun check(context: Context, done: (Result) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val result = checkNow(app)
            main.post { done(result) }
        }
    }

    @Synchronized
    @Suppress("TooGenericExceptionCaught")
    private fun checkNow(context: Context): Result = try {
        val (url, fetch) = VoltDataManager.tables(context) ?: return Result.Failed(VoltDataManager.NO_CATALOG)
        val app = TableUpdate.App(
            BuildConfig.VERSION_CODE.toLong(),
            VoltDataManager.readKeys(context),
            allowTestHost = BuildConfig.DEBUG,
        )
        val update = TableUpdate(store(context), app, bucket(context), { bundled(context, it) }, fetch)
        val outcome = update.run(url) { bytes ->
            bytes <= SMALL_BYTES || !VoltDataManager.isWifiOnly(context) || !VoltDataManager.metered(context)
        }
        prefs(context).edit { putLong(KEY_CHECKED, System.currentTimeMillis()) }
        Log.i(TAG, "Tables: $outcome")
        Result.Done(outcome)
    } catch (e: Exception) {
        // Network, bad file, full disk: the tables in use stay, the next check tries again.
        Log.w(TAG, "Tables: ${e.message}")
        Result.Failed(VoltDataManager.said(e))
    }

    /** Once a day with a network, on builds that have a server. */
    fun schedule(context: Context) {
        if (!VoltDataManager.privateServer) return
        val request = PeriodicWorkRequestBuilder<CheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        try {
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "No background check in this process: ${e.message}") // unit tests, a broken start-up provider
        }
    }

    class CheckWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result {
            // The guidance has the network and the processor for itself; tomorrow is soon enough.
            if (!RoutingController.get().isNavigating) checkNow(applicationContext)
            return Result.success()
        }
    }

    /** Tests share one process. */
    internal fun resetForTests() {
        store = null
        RemoteSettings.use(RemoteSettings.SHIPPED) { 0 }
    }
}
