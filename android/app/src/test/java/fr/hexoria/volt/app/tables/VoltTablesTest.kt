package fr.hexoria.volt.app.tables

import android.app.Application
import android.os.Looper
import app.organicmaps.BuildConfig
import fr.hexoria.volt.app.VoltSavedState
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.ev.PlannerPreferences
import fr.hexoria.volt.ev.tables.DataTable
import fr.hexoria.volt.ev.tables.RemoteFeature
import fr.hexoria.volt.ev.tables.RemoteSettings
import fr.hexoria.volt.ev.tables.TableStore
import fr.hexoria.volt.ev.tables.TableUpdate
import java.io.File
import java.net.HttpURLConnection
import java.security.KeyPairGenerator
import java.security.Signature
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The national tables in the app: from the server to the planner, without a new version (REMOTE_UPDATES.md). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltTablesTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val server = mutableMapOf<String, ByteArray>()
    private var refusal: Int? = null

    @Before
    fun setUp() {
        // The local server is not https: a build for Google Play refuses it, as it must.
        assumeTrue(BuildConfig.DEBUG)
        VoltTables.resetForTests()
        VoltTables.worker = java.util.concurrent.Executor { it.run() }
        VoltDataManager.readKeys = { listOf(keys.public.encoded.takeLast(32).toByteArray()) }
        VoltDataManager.setCatalogUrl(app, "$BASE/catalog.json")
        VoltDataManager.openConnection = { url ->
            mock(HttpURLConnection::class.java).also { c ->
                val file = server[url]
                `when`(c.responseCode).thenReturn(refusal ?: if (file == null) 404 else 200)
                `when`(c.inputStream).thenReturn(file?.inputStream())
            }
        }
    }

    @After
    fun tearDown() {
        VoltTables.resetForTests()
        VoltDataManager.setCatalogUrl(app, "")
    }

    private fun publish(settings: String) {
        val file = settings.toByteArray()
        val sha = TableStore.sha256(file)
        server["$BASE/packs/XV/tables/settings.json"] = file
        val manifest = """{"schema": 2, "country": "XV", "issued_at": "2026-12-28T06:00:00Z", "files": [
            {"id": "tables/settings", "kind": "tables", "format_schema": 1, "version": "2026-12-28",
             "url": "$BASE/packs/XV/tables/settings.json", "compression": "none", "size": ${file.size},
             "sha256": "$sha", "installed_size": ${file.size}, "installed_sha256": "$sha"}]}
        """.toByteArray()
        server["$BASE/packs/XV/manifest.json"] = manifest
        server["$BASE/packs/XV/manifest.json.sig"] = Signature.getInstance("Ed25519").run {
            initSign(keys.private)
            update(manifest)
            sign()
        }
    }

    private fun check(): VoltTables.Result {
        var result: VoltTables.Result? = null
        VoltTables.check(app) { result = it }
        shadowOf(Looper.getMainLooper()).idle()
        return requireNotNull(result)
    }

    private fun startAgain() {
        VoltTables.resetForTests()
        VoltTables.start(app)
    }

    @Test
    fun publishedSettingsReachThePlannerAtTheNextStartWithoutATrip() {
        publish(
            """{"schema": 1, "generated": "2026-12-28", "features": {"meal_break": 0, "maps_from_catalog": 100},
               "numbers": {"planner.extra_stop_penalty_s": 900}}""",
        )
        assertEquals(VoltTables.Result.Done(TableUpdate.Outcome.STAGED), check())
        assertTrue(VoltTables.isStaged(app))
        assertEquals(1200.0, PlannerPreferences().extraStopPenaltyS, 0.0)
        VoltSavedState.put(app, "volt_trip_snapshot" to "a trip")
        startAgain()
        assertEquals(1200.0, PlannerPreferences().extraStopPenaltyS, 0.0)
        VoltSavedState.put(app, "volt_trip_snapshot" to null)
        startAgain()
        assertEquals(900.0, PlannerPreferences().extraStopPenaltyS, 0.0)
        assertFalse(RemoteSettings.isOn(RemoteFeature.MEAL_BREAK))
        assertTrue(RemoteSettings.isOn(RemoteFeature.MAPS_FROM_CATALOG))
        assertTrue(RemoteSettings.isOn(RemoteFeature.JUNCTION_VIEW))
        assertEquals(VoltTables.Result.Done(TableUpdate.Outcome.UP_TO_DATE), check())
        assertTrue(VoltTables.checkedAtMs(app)!! > 0)
    }

    @Test
    fun aRefusalOrNoNetworkKeepsTheApkTables() {
        refusal = 401
        assertEquals(VoltTables.Result.Failed(VoltDataManager.ACCESS_DENIED), check())
        VoltDataManager.openConnection = { throw java.net.UnknownHostException("volt") }
        assertEquals(VoltTables.Result.Failed(VoltDataManager.NO_NETWORK), check())
        assertNull(VoltTables.checkedAtMs(app))
        startAgain()
        for (table in DataTable.entries.filter { it.asset != null }) {
            assertTrue(table.id, VoltTables.open(app, table).use(table::rows) > 10)
            assertTrue(table.id, VoltTables.version(app, table)!!.startsWith("20"))
        }
    }

    @Test
    fun aSpoiledFolderNeverStopsTheApp() {
        File(app.filesDir, "volt-tables").writeText("not a folder")
        startAgain()
        assertEquals(1200.0, PlannerPreferences().extraStopPenaltyS, 0.0)
        assertTrue(VoltTables.open(app, DataTable.VEHICLES).use(DataTable.VEHICLES::rows) > 10)
    }

    private companion object {
        const val BASE = "http://10.0.2.2:8191"
    }
}
