package fr.hexoria.volt.app.maps

import android.content.Context
import android.location.Location
import android.net.ConnectivityManager
import android.net.NetworkInfo
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.downloader.MapManagerHelper
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.search.PlacesPacks
import app.organicmaps.sdk.util.ConnectionState
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.app.data.VoltDataManager
import fr.hexoria.volt.app.places.VoltPlacesStore
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.app.update.VoltUpdates
import fr.hexoria.volt.ev.packs.MapPart
import fr.hexoria.volt.ev.packs.OfflineStatus
import fr.hexoria.volt.ev.packs.SearchPart
import fr.hexoria.volt.ev.testers.TesterAccess
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.TesterReply
import fr.hexoria.volt.ev.testers.UserProfile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.Duration
import java.util.zip.GZIPOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.MockedStatic
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkInfo

private const val SOMME = "France_Picardy_Somme"
private const val OISE = "France_Picardy_Oise"
private const val NORD = "France_Nord-Pas-de-Calais_Pas-de-Calais"
private const val BASE = "http://10.0.2.2:8788"
private const val BRUGES = "Belgium_West Flanders"
private val BELGIUM = """{"country": "BE", "mwm_roots": ["Belgium"], "url": "$BASE/be.json",
    "sha256": "${"0".repeat(64)}", "size": 10},"""

/** Maps and search files as one download, with a fake core and a fake server: no native code, no network. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    // Robolectric gives a body to the native methods, which Mockito can then replace.
    instrumentedPackages = ["app.organicmaps.sdk"],
    shadows = [VoltOfflineDownloadTest.Regions::class],
)
@Suppress("LargeClass") // One fake phone and server for every scenario.
class VoltOfflineDownloadTest {
    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val mocks = mutableListOf<MockedStatic<*>>()
    private val phone = Phone()
    private val server = Server()

    /** The native storage, reduced to what the download asks it. */
    private class Phone {
        val status = listOf(SOMME, OISE, NORD).associateWith { CountryItem.STATUS_DOWNLOADABLE }.toMutableMap()
        val left = mutableMapOf(SOMME to 1000L, OISE to 500L, NORD to 800L)
        val observers = mutableListOf<MapManager.StorageCallback>()
        val asked = mutableListOf<String>()
        var outside = emptyArray<String>()

        /** Stops one map; like the core, the queue then gives its turn to the next one. */
        fun stop(id: String) {
            set(id, CountryItem.STATUS_DOWNLOADABLE)
            status.entries.firstOrNull { it.value == CountryItem.STATUS_ENQUEUED }
                ?.let { set(it.key, CountryItem.STATUS_PROGRESS) }
        }

        fun set(id: String, to: Int, error: Int = CountryItem.ERROR_NONE) {
            status[id] = to
            if (to == CountryItem.STATUS_DONE) left[id] = 0
            observers.toList().forEach {
                it.onStatusChanged(listOf(MapManager.StorageCallbackData(id, to, error, true)))
            }
        }
    }

    /** Addresses for the Somme only, as today. */
    private class Server {
        val content = ByteArray(200_000) { (it * 31 % 251).toByte() }
        val gz: ByteArray = ByteArrayOutputStream().also { b ->
            GZIPOutputStream(b).use { it.write(content) }
        }.toByteArray()
        var down = false
        var denied = false

        /** Whether the login kept for the private files opens them: it is only sent to the real server. */
        var accepts = { true }

        /** Answers 200 and the whole file to a request for its end. */
        var ignoresRanges = false

        /** Another pack of the same region, which always fails. */
        var brokenToo = false

        /** A second country, whose list is not the one the catalog tells. */
        var badCountry = false

        /** The connection drops after this many bytes of the pack. */
        var cutAt: Int? = null
        val ranges = mutableListOf<String?>()
        var catalogReads = 0

        private fun sha(b: ByteArray) =
            MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

        private fun file(id: String, url: String) = """
            {"id": "$id/FR-80", "kind": "$id", "zones": ["FR-80"], "mwm": ["$SOMME"],
             "format": "sqlite", "format_schema": 1, "version": "2026-12-18", "source_date": "2026-12-18",
             "generated": "2026-12-20T15:01:03Z", "url": "$BASE/$url", "compression": "gzip",
             "size": ${gz.size}, "sha256": "${sha(gz)}",
             "installed_size": ${content.size}, "installed_sha256": "${sha(content)}",
             "license": "etalab-2.0", "attribution": "BAN"}"""
        private val manifest get() = """{"schema": 2, "country": "FR", "issued_at": "2026-12-20T15:00:00Z", "files": [
            ${if (brokenToo) file("places", "broken.gz") + "," else ""}
            ${file("addresses", "addresses.gz")}]}""".toByteArray()
        private val catalog get() = """{"schema": 2, "issued_at": "2026-12-21T09:00:00Z",
            "packs": [${if (badCountry) BELGIUM else ""}{"country": "FR", "mwm_roots": ["France"], "url": "$BASE/manifest.json",
                       "sha256": "${sha(manifest)}", "size": ${manifest.size}}]}""".toByteArray()

        fun open(url: String): HttpURLConnection = object : HttpURLConnection(URL(url)) {
            private val from get() = getRequestProperty("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                ?: 0
            private val body = when (url.substringAfterLast('/')) {
                "catalog.json" -> catalog
                "manifest.json" -> manifest
                "broken.gz" -> ByteArray(0)
                else -> gz
            }

            override fun connect() = Unit

            override fun disconnect() = Unit

            override fun usingProxy() = false

            override fun getResponseCode(): Int {
                if (url.endsWith("catalog.json")) catalogReads++
                if (url.endsWith("broken.gz")) return HTTP_INTERNAL_ERROR
                if (down) throw IOException("no server")
                return if (denied || !accepts()) {
                    HTTP_UNAUTHORIZED
                } else if (from > 0 && !ignoresRanges) {
                    HTTP_PARTIAL
                } else {
                    HTTP_OK
                }
            }

            override fun getInputStream(): InputStream {
                val cut = cutAt.takeIf { body === gz }
                if (body === gz) ranges += getRequestProperty("Range")
                val start = if (ignoresRanges) 0 else from
                val rest = ByteArrayInputStream(body, start, (cut ?: body.size) - start)
                return object : FilterInputStream(rest) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        super.read(b, off, len).also { if (it < 0 && cut != null) throw IOException("cut") }
                }
            }
        }
    }

    private lateinit var maps: File

    /** The network in use, told as Android does when it changes. */
    @Suppress("DEPRECATION")
    private fun network(type: Int) {
        val manager = shadowOf(app.getSystemService(ConnectivityManager::class.java))
        manager.setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, true),
        )
        SystemClock.sleep(2000)
        manager.networkCallbacks.toList().forEach { it.onAvailable(ShadowNetwork.newInstance(type)) }
        idle()
    }

    @Before
    fun start() {
        // The local server is neither https nor signed: a build for Google Play refuses it, as it must.
        assumeTrue(BuildConfig.DEBUG)
        maps = File(app.filesDir, "maps").apply { mkdirs() }
        mockStatic(Framework::class.java).also { mocks += it }
            .`when`<String> { Framework.nativeGetWritableDir() }.thenReturn(maps.path)
        mockStatic(PlacesPacks::class.java).also { mocks += it }
            .`when`<String?> { PlacesPacks.nativeInspect(anyString()) }.thenAnswer { call ->
                listOf("FR-80", "1", "2026-12-18", "BAN", call.getArgument<String>(0), "addresses")
                    .joinToString(PlacesPacks.FIELD_SEPARATOR)
            }
        ConnectionState.INSTANCE.initialize(app)
        network(ConnectivityManager.TYPE_WIFI)
        mockCore()
        VoltDataManager.worker = java.util.concurrent.Executor { it.run() }
        VoltDataManager.openConnection = server::open
        VoltDataManager.readKeys = { emptyList() }
        VoltDataManager.setCatalogUrl(app, "$BASE/catalog.json")
        VoltDataManager.setWifiOnly(app, false)
        VoltDataManager.privateServer = true // the check of a real start
        launch()
    }

    private fun mockCore() {
        val core = mockStatic(MapManager::class.java).also { mocks += it }
        fun ids(a: Any) = (a as Array<*>).map { it as String }
        core.`when`<Int> { MapManager.nativeSubscribe(any()) }.thenAnswer {
            phone.observers += it.getArgument<MapManager.StorageCallback>(0)
            phone.observers.size
        }
        core.`when`<Int> { MapManager.nativeGetStatus(anyString()) }.thenAnswer { phone.status[it.getArgument(0)] }
        core.`when`<Boolean> { MapManager.nativeHasLatestVersion(anyString()) }
            .thenAnswer { phone.status[it.getArgument(0)] == CountryItem.STATUS_DONE }
        core.`when`<Long> { MapManager.nativeGetRemainingDownloadSize(any(), anyBoolean()) }
            .thenAnswer { call -> ids(call.getArgument(0)).sumOf { phone.left.getValue(it) } }
        core.`when`<Unit> { MapManager.nativeGetAttributes(any()) }.thenAnswer { call ->
            call.getArgument<CountryItem>(0).run {
                status = phone.status.getValue(id)
                name = id
            }
        }
        core.`when`<Boolean> { MapManager.isDownloading() }.thenReturn(true)
        core.`when`<Unit> { MapManager.startDownload(any(), anyBoolean()) }.thenAnswer { call ->
            ids(call.getArgument(0)).forEach {
                phone.asked += it
                phone.set(it, CountryItem.STATUS_ENQUEUED)
            }
        }
        core.`when`<String> { MapManager.nativeGetName(anyString()) }
            .thenAnswer { it.getArgument<String>(0).substringAfterLast('_') }
        core.`when`<Array<String>> { MapManager.nativeGetNamesOutsideTheList() }.thenAnswer { phone.outside }
        for (stop in listOf({ MapManager.nativePause(anyString()) }, { MapManager.cancel(anyString()) })) {
            core.`when`<Unit> { stop() }.thenAnswer { phone.stop(it.getArgument(0)) }
        }
    }

    @After
    fun stop() {
        if (mocks.isEmpty()) return // not run
        VoltMapsDownload.resetForTests()
        VoltOfflineDownload.resetForTests()
        VoltDataManager.resetForTests()
        mocks.forEach { it.close() }
    }

    private fun idle(ms: Long = 1000) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun launch() {
        VoltOfflineDownload.init(app)
        VoltOfflineDownload.resumeAtStart()
        idle()
    }

    /** The process dies; prefs and files stay. */
    private fun restart() {
        VoltOfflineDownload.resetForTests()
        VoltDataManager.resetForTests()
        phone.observers.clear()
        for ((id, s) in phone.status) {
            if (s !=
                CountryItem.STATUS_DONE
            ) {
                phone.status[id] = CountryItem.STATUS_DOWNLOADABLE
            }
        }
        phone.asked.clear()
        launch()
    }

    private fun ask(vararg ids: String) {
        MapManager.startDownload(arrayOf(*ids), true)
        idle()
    }

    private fun mapArrives(id: String) {
        File(maps, "261223").apply { mkdirs() }.resolve("$id.mwm").writeText("map")
        phone.set(id, CountryItem.STATUS_DONE)
        idle()
    }

    private val view get() = VoltOfflineDownload.view
    private val pack get() = File(VoltPlacesStore.dir(app), "addresses-FR-80.sqlite")

    @Test
    fun oneActionBringsTheMapAndItsSearch() {
        ask(SOMME)
        assertEquals(OfflineStatus.RUNNING, view?.status)
        assertTrue("the pack does not wait for the map", pack.exists())
        assertEquals(1000L + server.gz.size, view?.totalBytes)
        assertEquals(server.gz.size.toLong(), view?.doneBytes)
        phone.left[SOMME] = 400
        phone.observers.forEach { it.onProgress(SOMME, MapManager.Progress(600, 1000, 1, 1)) }
        idle()
        assertEquals(600L + server.gz.size, view?.doneBytes)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.READY, view?.status)
        assertEquals(SearchPart.READY, view?.search)
        assertEquals(100, view?.percent)
    }

    @Test
    fun aRegionWithoutPackIsSaidSo() {
        ask(OISE)
        mapArrives(OISE)
        assertEquals(OfflineStatus.READY to SearchPart.NONE, view?.status to view?.search)
        assertFalse(pack.exists())
    }

    @Test
    fun theMapsDoNotNeedTheTesterServerAndTheSearchFollowsWhenItIsBack() {
        server.down = true
        ask(SOMME)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.MAPS_READY to SearchPart.UNREACHABLE, view?.status to view?.search)
        server.down = false
        idle(11 * 60_000)
        assertTrue(pack.exists())
        assertEquals(OfflineStatus.READY, view?.status)
    }

    /** A Belgian map of the Alpha 5 under the France-only list: named and explained, never silently stale. */
    @Test
    @Config(qualifiers = "fr-rFR")
    fun aMapOutsideTheListIsExplained() {
        fun outside(vararg names: String): View {
            phone.outside = arrayOf(*names)
            val a = Robolectric.buildActivity(AppCompatActivity::class.java)
            a.get().setTheme(R.style.MwmTheme)
            val screen = VoltNearbyMapsFragment()
            a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
            return screen.requireView().findViewById(R.id.volt_nearby_outside)
        }

        fun View.text(id: Int) = findViewById<TextView>(id).text.toString()
        assertEquals(View.GONE, outside().visibility)
        val one = outside("Hainaut")
        assertEquals(View.VISIBLE, one.visibility)
        assertEquals("Hainaut", one.text(R.id.volt_nearby_outside_names))
        assertTrue(one.text(R.id.volt_nearby_outside_detail).startsWith("Cette carte n’est plus proposée"))
        val two = outside("Hainaut", "Anvers")
        assertEquals("Anvers, Hainaut", two.text(R.id.volt_nearby_outside_names))
        assertTrue(two.text(R.id.volt_nearby_outside_detail).startsWith("Ces cartes ne sont plus proposées"))
    }

    /** Emulator, 23/12: the screen and the download asked each other for the catalog again, every second. */
    @Test
    fun aMissingSearchServerIsAskedLessAndLessWithTheScreenOpen() {
        val location = Location("test").apply {
            latitude = 49.89
            longitude = 2.29
        }
        `when`(app.locationHelper.savedLocation).thenReturn(location)
        ConnectionState.INSTANCE.initialize(app)
        val a = Robolectric.buildActivity(AppCompatActivity::class.java)
        a.get().setTheme(R.style.MwmTheme)
        val screen = VoltNearbyMapsFragment()
        server.down = true
        a.setup().get().supportFragmentManager.beginTransaction().add(android.R.id.content, screen).commitNow()
        val list = screen.requireView().findViewById<ViewGroup>(R.id.volt_nearby_list)
        val until = System.currentTimeMillis() + 10_000
        while (list.childCount == 0 && System.currentTimeMillis() < until) idle(10)
        assertTrue("no region shown", list.childCount > 0)

        ask(SOMME)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.MAPS_READY, view?.status)
        val row = list.getChildAt(1)
        server.catalogReads = 0
        repeat(200) { idle(1000) }
        assertTrue("${server.catalogReads} reads in 200 s", server.catalogReads in 1..6)
        assertSame("the list is rebuilt", row, list.getChildAt(1))
        assertEquals(OfflineStatus.MAPS_READY, view?.status)
    }

    /** Asked from the thread of the screen, where Mockito does not reach. */
    @Implements(MapManager::class)
    object Regions {
        @JvmStatic
        @Implementation
        @Suppress("UNUSED_PARAMETER")
        fun nativeFindCountries(lats: DoubleArray, lons: DoubleArray): Array<String> = Array(lats.size) { SOMME }
    }

    @Test
    fun aCutPackGoesOnFromWhatWasReceived() {
        val half = server.gz.size / 2
        server.cutAt = half
        ask(SOMME)
        assertFalse(pack.exists())
        server.cutAt = null
        restart()
        assertTrue(pack.exists())
        assertEquals("bytes=$half-", server.ranges.last())
        assertEquals(listOf(SOMME), phone.asked)
    }

    /** 200 instead of 206: the file starts again from its first byte, never the whole after the half. */
    @Test
    fun aServerThatCannotResumeSendsTheFileAgain() {
        server.cutAt = server.gz.size / 2
        ask(SOMME)
        server.cutAt = null
        server.ignoresRanges = true
        restart()
        assertEquals("bytes=${server.gz.size / 2}-", server.ranges.last())
        assertTrue(server.content.contentEquals(pack.readBytes()))
    }

    @Test
    fun aPackThatFailsDoesNotHoldTheOthersBack() {
        server.brokenToo = true
        ask(SOMME)
        mapArrives(SOMME)
        assertTrue(pack.exists())
        mocks[1].verify({ PlacesPacks.nativeLoadDirectory(anyString()) }, atLeastOnce())
        assertEquals(OfflineStatus.MAPS_READY to SearchPart.UNREACHABLE, view?.status to view?.search)
    }

    /** The plan was made on Wi-Fi; the Wi-Fi goes before the second file: it does not come over mobile data. */
    @Test
    fun withoutTheWifiTheNextPackWaits() {
        val manager = shadowOf(app.getSystemService(ConnectivityManager::class.java))
        fun network(type: Int) = manager.setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(NetworkInfo.DetailedState.CONNECTED, type, 0, true, true),
        )
        VoltDataManager.setWifiOnly(app, true)
        network(ConnectivityManager.TYPE_WIFI)
        server.brokenToo = true
        VoltDataManager.openConnection = { url ->
            server.open(url).also { if (url.endsWith("broken.gz")) network(ConnectivityManager.TYPE_MOBILE) }
        }
        mapArrives(SOMME)
        VoltDataManager.keepUpToDate(app)
        idle()
        assertEquals(emptyList<String?>(), server.ranges)
        assertEquals(SearchPart.WAITING_WIFI, VoltOfflineDownload.search(SOMME))
        server.brokenToo = false
        network(ConnectivityManager.TYPE_WIFI)
        VoltDataManager.keepUpToDate(app)
        idle()
        assertTrue(pack.exists())
    }

    @Test
    fun aCountryThatCannotBeReadLeavesTheOthers() {
        server.badCountry = true
        File(maps, "261223").apply { mkdirs() }.resolve("$BRUGES.mwm").writeText("map")
        mapArrives(SOMME)
        VoltDataManager.keepUpToDate(app)
        idle()
        assertTrue(pack.exists())
        assertEquals(SearchPart.READY, VoltOfflineDownload.search(SOMME))
        assertEquals("not « nothing there »", SearchPart.UNREACHABLE, VoltOfflineDownload.search(BRUGES))
    }

    @Test
    fun aCutMapIsAskedAgainWithoutTheUser() {
        ask(SOMME)
        phone.asked.clear()
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_NO_INTERNET)
        assertEquals(OfflineStatus.INTERRUPTED, view?.status)
        idle(31_000)
        assertEquals(listOf(SOMME), phone.asked)
        assertEquals(OfflineStatus.RUNNING, view?.status)
    }

    /** Asked for on Wi-Fi: the maps left do not go through on mobile data without the user. */
    @Test
    fun leavingTheWifiHoldsTheMapsUntilItIsBackOrTheUserAccepts() {
        ask(SOMME, OISE)
        phone.asked.clear()
        network(ConnectivityManager.TYPE_MOBILE)
        idle(20 * 60_000)
        assertEquals(emptyList<String>(), phone.asked)
        assertFalse(phone.status.values.any { it == CountryItem.STATUS_ENQUEUED || it == CountryItem.STATUS_PROGRESS })
        assertEquals("both regions stay in the download", 2, view?.maps)
        assertEquals(OfflineStatus.INTERRUPTED to true, view?.status to VoltOfflineDownload.waitingForWifi)
        network(ConnectivityManager.TYPE_WIFI)
        assertEquals(setOf(SOMME, OISE), phone.asked.toSet())
        assertEquals(OfflineStatus.RUNNING to false, view?.status to VoltOfflineDownload.waitingForWifi)
    }

    /** Hours without Wi-Fi: the list of packs is not read again and again over mobile data. */
    @Test
    fun waitingForTheWifiAsksTheServerNothing() {
        VoltDataManager.setWifiOnly(app, true)
        network(ConnectivityManager.TYPE_WIFI)
        ask(SOMME, OISE)
        val asked = mutableListOf<String>()
        VoltDataManager.openConnection = { url -> server.open(url).also { asked += url } }
        network(ConnectivityManager.TYPE_MOBILE)
        idle(60 * 60_000)
        assertTrue(VoltOfflineDownload.waitingForWifi)
        assertEquals(emptyList<String>(), asked)
        network(ConnectivityManager.TYPE_WIFI)
        assertTrue("the search files come with the Wi-Fi", asked.isNotEmpty())
        assertTrue(pack.exists())
    }

    @Test
    fun aStartOnMobileDataWaitsForTheUser() {
        ask(SOMME)
        network(ConnectivityManager.TYPE_MOBILE)
        restart()
        assertEquals(emptyList<String>(), phone.asked)
        assertTrue(VoltOfflineDownload.waitingForWifi)
        VoltOfflineDownload.resume() // the caller asked about mobile data
        assertEquals(listOf(SOMME), phone.asked)
        assertFalse(VoltOfflineDownload.waitingForWifi)
    }

    @Test
    fun acceptedMobileDataGoesOnAlone() {
        mocks[2].`when`<Boolean> { MapManager.nativeIsDownloadOn3gEnabled() }.thenReturn(true)
        ask(SOMME)
        network(ConnectivityManager.TYPE_MOBILE)
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_NO_INTERNET)
        phone.asked.clear()
        idle(31_000)
        assertEquals(listOf(SOMME), phone.asked)
    }

    private fun planning(): RoutingController {
        val routing = mock(RoutingController::class.java)
        mockStatic(RoutingController::class.java).also { mocks += it }
            .`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.isPlanning).thenReturn(true)
        val end = RouteMarkData("", "", RouteMarkType.Finish, 0, true, false, false, 47.0, 5.0)
        `when`(Framework.nativeGetRoutePoints()).thenReturn(arrayOf(end))
        `when`(MapManager.getOverallProgressBytes(any())).thenReturn(longArrayOf(0, 1000))
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(true)
        return routing
    }

    private fun screen() = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()

    private fun sheet() = ShadowDialog.getLatestDialog()
    private fun press(id: Int) = sheet().findViewById<View>(id)!!.performClick().also { idle() }
    private fun said() = sheet().findViewById<TextView>(R.id.volt_maps_dl_progress)!!.text.toString()

    /** The cut comes first, as a failure of the map, then the phone goes to mobile data. */
    @Test
    fun aMapOfATripCutWithTheWifiSaysItWaitsForIt() {
        planning()
        assertTrue(VoltMapsDownload.showIfMapsMissing(screen(), ResultCodes.NEED_MORE_MAPS, arrayOf(SOMME)))
        press(R.id.volt_maps_dl_main)
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_NO_INTERNET)
        assertEquals(app.getString(R.string.volt_maps_dl_failed), said())
        network(ConnectivityManager.TYPE_MOBILE)
        assertEquals(app.getString(R.string.volt_maps_dl_wifi), said())
        // The failure told late.
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_NO_INTERNET)
        assertEquals(app.getString(R.string.volt_maps_dl_wifi), said())
        network(ConnectivityManager.TYPE_WIFI)
        assertEquals(CountryItem.STATUS_ENQUEUED, phone.status[SOMME])
        assertTrue("its progress, no longer the failure", said().contains("0 of 1"))
    }

    /** No other network: it fails, then goes on alone and no longer says it failed. */
    @Test
    fun aMapOfATripThatGoesOnAloneShowsItsProgress() {
        planning()
        assertTrue(VoltMapsDownload.showIfMapsMissing(screen(), ResultCodes.NEED_MORE_MAPS, arrayOf(SOMME)))
        press(R.id.volt_maps_dl_main)
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_NO_INTERNET)
        idle(31_000)
        assertEquals(CountryItem.STATUS_ENQUEUED, phone.status[SOMME])
        assertTrue("its progress, no longer the failure", said().contains("0 of 1"))
    }

    /** The app is killed while the maps of the trip wait: the trip is saved, and its maps are not asked for again. */
    @Test
    fun aTripWaitingForItsMapsOutlivesTheApp() {
        val routing = planning()
        var saved = 0
        val native = VoltTripResume.saveRoutePointsNow
        VoltTripResume.saveRoutePointsNow = { saved++ }
        try {
            assertTrue(VoltMapsDownload.showIfMapsMissing(screen(), ResultCodes.NEED_MORE_MAPS, arrayOf(SOMME)))
            assertEquals("not accepted yet", 0, saved)
            press(R.id.volt_maps_dl_main)
            assertEquals(1, saved)
            VoltTripResume.saveRoute()
            assertEquals(2, saved)
            verify(routing, never()).saveRoute() // it deletes the points until a route is built
            network(ConnectivityManager.TYPE_MOBILE)
            VoltMapsDownload.resetForTests()
            restart()
            assertTrue(VoltMapsDownload.showIfMapsMissing(screen(), ResultCodes.NEED_MORE_MAPS, arrayOf(SOMME)))
            assertEquals(app.getString(R.string.volt_maps_dl_wifi), said())
            network(ConnectivityManager.TYPE_WIFI)
            assertEquals(CountryItem.STATUS_ENQUEUED, phone.status[SOMME])
            phone.set(SOMME, CountryItem.STATUS_DONE)
            idle()
            verify(routing).checkAndBuildRoute()
        } finally {
            VoltTripResume.saveRoutePointsNow = native
        }
    }

    /** The card and the sheet say what a cut map waits for: no error box over them. */
    @Test
    fun aCutMapOpensNoErrorBox() {
        `when`(MapManager.isAutoRetryFailed()).thenReturn(true)
        ask(SOMME)
        fun failed(id: String) = MapManager.StorageCallbackData(
            id,
            CountryItem.STATUS_FAILED,
            CountryItem.ERROR_NO_INTERNET,
            true,
        )
        val screen = screen()
        MapManagerHelper.showError(screen, failed(SOMME), null)
        assertNull(ShadowDialog.getLatestDialog())
        MapManagerHelper.showError(screen, failed(OISE), null)
        assertTrue("nothing brings this one back", sheet().isShowing)
        sheet().dismiss()
    }

    @Test
    fun aStartThatWaitsForTheWifiReadsNothing() {
        VoltDataManager.setWifiOnly(app, true)
        ask(SOMME)
        network(ConnectivityManager.TYPE_MOBILE)
        val before = server.catalogReads
        restart()
        idle(60 * 60_000)
        assertEquals(before, server.catalogReads)
        network(ConnectivityManager.TYPE_WIFI)
        assertTrue(server.catalogReads > before)
    }

    /** The maps of a trip, asked for on the Wi-Fi, its sheet closed: the driver is told once that they wait. */
    @Test
    fun theMapsOfATripWaitForTheWifiAndSaySo() {
        val routing = planning()
        val screen = screen()
        assertTrue(VoltMapsDownload.showIfMapsMissing(screen, ResultCodes.NEED_MORE_MAPS, arrayOf(SOMME)))
        press(R.id.volt_maps_dl_main)
        press(R.id.volt_maps_dl_second)
        assertFalse(sheet().isShowing)

        network(ConnectivityManager.TYPE_MOBILE)
        assertEquals(CountryItem.STATUS_DOWNLOADABLE, phone.status[SOMME])
        assertTrue(sheet().isShowing)
        assertEquals(app.getString(R.string.volt_maps_dl_wifi), said())
        press(R.id.volt_maps_dl_second)
        network(ConnectivityManager.TYPE_MOBILE)
        assertFalse("told once", sheet().isShowing)

        network(ConnectivityManager.TYPE_WIFI)
        assertEquals(CountryItem.STATUS_ENQUEUED, phone.status[SOMME])
        network(ConnectivityManager.TYPE_MOBILE)
        assertTrue("another wait is told again", sheet().isShowing)
        `when`(MapManager.nativeIsDownloadOn3gEnabled()).thenReturn(true)
        press(R.id.volt_maps_dl_main)
        assertEquals("the driver accepted the mobile data", CountryItem.STATUS_ENQUEUED, phone.status[SOMME])
        verify(routing, never()).checkAndBuildRoute()
        phone.set(SOMME, CountryItem.STATUS_DONE)
        idle()
        assertFalse(sheet().isShowing)
        verify(routing).checkAndBuildRoute()
    }

    /** No network brings a map the phone cannot write: said at once, tried again only by the user. */
    @Test
    fun aMapThatCannotBeWrittenIsNotALostConnection() {
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(true)
        ask(SOMME)
        phone.asked.clear()
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_UNKNOWN)
        assertEquals(MapPart.NOT_WRITTEN, view?.regions?.single()?.map)
        assertEquals(true, view?.notWritten)
        idle(20 * 60_000)
        assertEquals(emptyList<String>(), phone.asked)
        VoltOfflineDownload.resume()
        assertEquals(listOf(SOMME), phone.asked)
    }

    /** Full while the map arrives: the storage is named, never the network. */
    @Test
    fun aFullPhoneIsNotALostConnection() {
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(false)
        ask(SOMME)
        phone.asked.clear()
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_UNKNOWN)
        assertEquals(MapPart.NO_SPACE, view?.regions?.single()?.map)
        val card = VoltOfflineCard(ContextThemeWrapper(app, R.style.MwmTheme)).apply { show(view) }
        fun said(id: Int) = card.findViewById<TextView>(id).text.toString()
        assertEquals(app.getString(R.string.volt_offline_no_space, view!!.percent), said(R.id.volt_offline_title))
        assertEquals(app.getString(R.string.volt_offline_region_map_space), said(R.id.volt_offline_region_state))
        // The bubble on the map says the same.
        fun why(error: Int) = VoltOfflineDownload.whyFailed(SOMME, error)
        assertEquals(R.string.volt_offline_region_map_space, why(CountryItem.ERROR_UNKNOWN))
        assertEquals(R.string.volt_offline_region_map_missing, why(CountryItem.ERROR_NO_INTERNET))
        assertEquals(R.string.volt_offline_region_map_denied, why(CountryItem.ERROR_ACCESS_DENIED))
        assertEquals(app.getString(R.string.volt_offline_retry), said(R.id.volt_offline_main))
        idle(20 * 60_000)
        assertEquals("nothing is downloaded again onto a full phone", emptyList<String>(), phone.asked)
        VoltOfflineDownload.resume()
        assertEquals(listOf(SOMME), phone.asked)
    }

    /** The user makes room: the map goes on without a press on « Try again ». */
    @Test
    fun aFullPhoneGoesOnOnceThereIsRoom() {
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(false)
        ask(SOMME)
        phone.asked.clear()
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_UNKNOWN)
        idle(60_000)
        assertEquals(emptyList<String>(), phone.asked)
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(true)
        idle(11_000)
        assertEquals(listOf(SOMME), phone.asked)
        idle(60_000)
        assertEquals("asked for once", listOf(SOMME), phone.asked)
    }

    /**
     * The core puts the map back in its queue by itself when the map surface is created again (seen on an
     * emulator): the detailed search said « not enough storage » until « Resume » was pressed.
     */
    @Test
    fun theSearchFollowsAMapThatWentOnAloneOnceThereIsRoom() {
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(false)
        VoltDataManager.freeBytes = { 0L }
        ask(SOMME)
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_UNKNOWN)
        assertEquals(SearchPart.NO_SPACE, view?.search)
        val reads = server.catalogReads
        phone.set(SOMME, CountryItem.STATUS_ENQUEUED)
        phone.set(SOMME, CountryItem.STATUS_DONE)
        idle(60_000)
        assertEquals(SearchPart.NO_SPACE, view?.search)
        assertEquals("a full phone asks the server nothing", reads, server.catalogReads)
        VoltDataManager.freeBytes = { Long.MAX_VALUE }
        idle(11_000)
        assertEquals(OfflineStatus.READY, view?.status)
        assertEquals(SearchPart.READY, view?.search)
    }

    @Test
    fun aPausedDownloadStaysPausedWhenThereIsRoomAgain() {
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(false)
        ask(SOMME)
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_UNKNOWN)
        VoltOfflineDownload.pause()
        phone.asked.clear()
        `when`(MapManager.nativeHasSpaceToDownloadAmount(anyLong())).thenReturn(true)
        idle(60_000)
        assertEquals(emptyList<String>(), phone.asked)
    }

    @Test
    fun aRefusalIsNotAskedAgain() {
        server.denied = true
        ask(SOMME)
        phone.asked.clear()
        phone.set(SOMME, CountryItem.STATUS_FAILED, CountryItem.ERROR_ACCESS_DENIED)
        idle(20 * 60_000)
        assertEquals(OfflineStatus.REFUSED, view?.status)
        assertEquals(emptyList<String>(), phone.asked)
    }

    @Test
    fun withoutInvitationTheMapIsReadyAndTheSearchIsExplained() {
        server.denied = true
        ask(SOMME)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.READY to SearchPart.DENIED, view?.status to view?.search)
        // The invitation is accepted later: the search comes for the maps already there.
        server.denied = false
        VoltDataManager.keepUpToDate(app)
        idle()
        assertTrue(pack.exists())
    }

    @Test
    fun aPauseHoldsUntilTheUserResumesEvenAfterARestart() {
        ask(SOMME, OISE)
        VoltOfflineDownload.pause()
        idle(20 * 60_000)
        assertEquals(OfflineStatus.PAUSED, view?.status)
        assertEquals(2, view?.maps)
        restart()
        assertEquals(OfflineStatus.PAUSED, view?.status)
        assertEquals(emptyList<String>(), phone.asked)
        VoltOfflineDownload.resume()
        idle()
        assertEquals(setOf(SOMME, OISE), phone.asked.toSet())
    }

    /** The check of the packs at each start must not do what the user paused, the map being here or not. */
    @Test
    fun aPausedDownloadGetsNoPackAtTheNextStart() {
        server.down = true
        ask(SOMME)
        VoltOfflineDownload.pause()
        for (mapHere in listOf(false, true)) {
            if (mapHere) mapArrives(SOMME)
            VoltOfflineDownload.pause()
            server.down = false
            server.ranges.clear()
            restart()
            assertEquals(OfflineStatus.PAUSED, view?.status)
            VoltDataManager.keepUpToDate(app) // an invitation accepted meanwhile
            idle(20 * 60_000)
            assertEquals("map here: $mapHere", emptyList<String?>(), server.ranges)
            assertFalse(pack.exists())
        }
        VoltOfflineDownload.resume()
        idle()
        assertTrue(pack.exists())
        assertEquals(OfflineStatus.READY, view?.status)
    }

    /** 6.1, audit: one more region asked for used to wake every paused one, maps and search files. */
    @Test
    fun aNewRegionDoesNotWakeThePausedOnes() {
        server.down = true
        ask(SOMME, OISE)
        VoltOfflineDownload.pause()
        server.down = false
        idle()
        phone.asked.clear()
        ask(NORD)
        idle(20 * 60_000)
        fun check() {
            assertEquals(listOf(NORD), phone.asked)
            assertEquals(OfflineStatus.RUNNING, view?.status)
            assertEquals(setOf(SOMME, OISE), view?.paused)
            assertEquals(3, view?.maps)
            assertFalse("no search file for a paused region", pack.exists())
        }
        check()
        restart() // with the new region still in the queue
        check()
        phone.set(NORD, CountryItem.STATUS_FAILED, CountryItem.ERROR_NO_INTERNET)
        idle(31_000)
        assertEquals(listOf(NORD, NORD), phone.asked)
        mapArrives(NORD)
        assertEquals(OfflineStatus.PAUSED, view?.status)
        VoltOfflineDownload.accessGranted(app) // an invitation accepted meanwhile
        idle()
        assertEquals(listOf(NORD, NORD), phone.asked)
        assertFalse(pack.exists())
        restart()
        assertEquals(OfflineStatus.PAUSED to setOf(SOMME, OISE), view?.status to view?.paused)
        VoltOfflineDownload.resume(setOf(SOMME))
        idle()
        assertEquals(listOf(SOMME), phone.asked)
        assertTrue(pack.exists())
        assertEquals(setOf(OISE), view?.paused)
    }

    @Test
    fun aPausedRegionAskedForAgainGoesOn() {
        ask(SOMME, OISE)
        VoltOfflineDownload.pause()
        ask(OISE)
        assertEquals(OfflineStatus.RUNNING to setOf(SOMME), view?.status to view?.paused)
    }

    /** The maps are finished without an invitation; accepting one completes them, and it shows. */
    @Test
    fun aFinishedDownloadShowsTheSearchThatComesWithTheInvitation() {
        server.denied = true
        ask(SOMME)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.READY to SearchPart.DENIED, view?.status to view?.search)
        acceptInvitation()
        assertTrue(pack.exists())
        assertEquals(OfflineStatus.READY to SearchPart.READY, view?.status to view?.search)
        // And a server that no longer answers takes nothing back.
        server.down = true
        VoltDataManager.keepUpToDate(app)
        idle()
        assertEquals(OfflineStatus.READY to SearchPart.READY, view?.status to view?.search)
    }

    /** One line for each state, and a button on the paused ones only. */
    @Test
    fun theCardTellsEachRegionApart() {
        val card = VoltOfflineCard(ContextThemeWrapper(app, R.style.MwmTheme))
        VoltOfflineDownload.addListener { card.show(it) }
        ask(OISE)
        VoltOfflineDownload.pause()
        ask(SOMME, NORD)
        mapArrives(SOMME)
        val rows = card.findViewById<ViewGroup>(R.id.volt_offline_regions)
        fun row(i: Int, id: Int) = rows.getChildAt(i).findViewById<TextView>(id)
        val said = (0 until rows.childCount).associate {
            row(it, R.id.volt_offline_region_name).text.toString() to
                row(it, R.id.volt_offline_region_state).text.toString()
        }
        val expected = mapOf(
            "Oise" to app.getString(R.string.volt_offline_region_paused),
            "Somme" to app.getString(R.string.volt_offline_region_ready),
            "Pas-de-Calais" to app.getString(R.string.volt_offline_region_map_active),
        )
        assertEquals(expected, said)
        val resume = (0 until rows.childCount).map { row(it, R.id.volt_offline_region_resume).visibility }
        assertEquals(1, resume.count { it == View.VISIBLE })
    }

    /** The first check fails for lack of network and no download is going on: the next network completes the search. */
    @Test
    fun withoutADownloadTheSearchStillComesWithTheNetwork() {
        ask(SOMME)
        mapArrives(SOMME)
        pack.delete()
        server.down = true
        restart()
        assertNull(view)
        server.down = false
        idle(2000)
        val callbacks = shadowOf(app.getSystemService(ConnectivityManager::class.java)).networkCallbacks
        assertEquals(1, callbacks.size)
        callbacks.forEach { it.onAvailable(ShadowNetwork.newInstance(7)) }
        idle()
        assertTrue(pack.exists())
    }

    /** Paused right after the request, before the packs were asked for. */
    @Test
    fun aPauseAlsoStopsWhatWasAboutToStart() {
        MapManager.startDownload(arrayOf(SOMME), true)
        VoltOfflineDownload.pause()
        idle()
        assertEquals(emptyList<String?>(), server.ranges)
        assertEquals(OfflineStatus.PAUSED, view?.status)
    }

    /** One region with its search file, the other without: one download, and the truth for each. */
    @Test
    fun aMixedDownloadNamesTheRegionWithoutSearch() {
        val card = VoltOfflineCard(ContextThemeWrapper(app, R.style.MwmTheme))
        VoltOfflineDownload.addListener { card.show(it) }
        ask(SOMME, OISE)
        mapArrives(SOMME)
        mapArrives(OISE)
        assertEquals(OfflineStatus.READY to SearchPart.PARTIAL, view?.status to view?.search)
        assertEquals(setOf(OISE), view?.without)
        fun text(id: Int) = card.findViewById<TextView>(id).text.toString()
        assertEquals(app.getString(R.string.volt_offline_ready_maps), text(R.id.volt_offline_title))
        assertEquals(app.getString(R.string.volt_offline_search_partial, "Oise"), text(R.id.volt_offline_search))
    }

    @Test
    fun aKilledDownloadGoesOnAtTheNextStart() {
        ask(SOMME, OISE)
        mapArrives(OISE)
        restart()
        assertEquals(listOf(SOMME), phone.asked)
        assertEquals(1, view?.mapsReady)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.READY, view?.status)
        restart()
        assertNull("a finished download is not shown again", view)
    }

    @Test
    fun aRegionCancelledElsewhereLeavesTheDownload() {
        ask(SOMME, OISE)
        phone.set(OISE, CountryItem.STATUS_DOWNLOADABLE)
        idle()
        assertEquals(1, view?.maps)
        phone.set(SOMME, CountryItem.STATUS_DOWNLOADABLE)
        idle()
        assertNull(view)
    }

    /** Everything installed, then no server at all: nothing on the phone changes, at start or later. */
    @Test
    fun withTheServerGoneNothingInstalledIsLost() {
        ask(SOMME)
        mapArrives(SOMME)
        server.down = true
        restart()
        VoltDataManager.keepUpToDate(app)
        idle(60 * 60_000)
        server.down = false
        server.denied = true
        VoltDataManager.keepUpToDate(app)
        idle()
        assertTrue(pack.exists())
        assertEquals(setOf(SOMME), VoltDataManager.mapRegions())
        assertEquals(listOf("addresses/FR-80"), VoltDataManager.installed(app).map { it.id })
    }

    /** The real signed files served by the emulator's host: only the address changes, never on another catalog. */
    @Test
    fun aLocalCopyOfTheServerIsReadOnlyFromTheEmulatorHost() {
        val prod = "https://volt.hexoria.fr/"
        val pack = "${prod}packs/FR/x.gz"
        assertEquals("$BASE/packs/FR/x.gz", VoltDataManager.located(pack, "$BASE/catalog.json", prod))
        assertEquals(pack, VoltDataManager.located(pack, "${prod}catalog.json", prod))
        assertEquals(pack, VoltDataManager.located(pack, "https://10.0.2.2.example/catalog.json", prod))
        assertEquals(pack, VoltDataManager.located(pack, "$BASE/catalog.json", ""))
        assertEquals("https://other/x", VoltDataManager.located("https://other/x", "$BASE/catalog.json", prod))
    }

    /** The build for Google Play reads the packs of its own server too, and no other. */
    @Test
    fun aPublicBuildReadsOnlyTheCatalogOfItsServer() {
        val prod = "https://volt.hexoria.fr/"
        assertEquals("${prod}catalog.json", VoltDataManager.catalogUrl("", prod, development = false))
        assertEquals("${prod}catalog.json", VoltDataManager.catalogUrl("https://other/x", prod, development = false))
        assertNull(VoltDataManager.catalogUrl("$BASE/catalog.json", "", development = false))
        assertEquals("$BASE/catalog.json", VoltDataManager.catalogUrl("$BASE/catalog.json", prod, development = true))
    }

    @Test
    fun aDeletedPackComesBackOnlyWhenTheUserAsks() {
        ask(SOMME)
        mapArrives(SOMME)
        VoltPlacesStore.delete(app, VoltPlacesStore.installed(app).single())
        VoltDataManager.keepUpToDate(app)
        idle()
        assertFalse(pack.exists())
        VoltDataManager.downloadAll(app)
        idle()
        assertTrue(pack.exists())
    }

    /** The answer of the tester server to an invitation. */
    private fun acceptInvitation() {
        val answer = mapOf("device" to "d-1", "key" to "key-1", "name" to "Paul", "channel" to "beta", "tester" to true)
        assertTrue(VoltTesters.adopt(app, TesterReply.Ok(answer)) is TesterReply.Ok)
        server.denied = false
        idle()
    }

    /** Whatever comes first, the invitation or the maps, nothing else is asked of the tester. */
    @Test
    fun aNewInstallationJoinsThenDownloadsInOneAction() {
        server.denied = true
        assertFalse(VoltTesters.enrolled(app))
        acceptInvitation()
        assertTrue(VoltTesters.enrolled(app))
        ask(SOMME)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.READY to SearchPart.READY, view?.status to view?.search)
        assertTrue(pack.exists())
    }

    /** An old Alpha: maps of another version, the login typed by hand, no tester access yet. */
    @Test
    fun anOldAlphaJoinsAndKeepsItsMapsWhileTheSearchComes() {
        val old = File(maps, "261110").apply { mkdirs() }.resolve("$SOMME.mwm").apply { writeText("old map") }
        VoltUpdates.prefs(app).run {
            login = "shared"
            password = "old"
        }
        server.denied = true
        restart()
        assertNull("nothing starts by itself on the maps", view)
        assertFalse(VoltTesters.enrolled(app))
        acceptInvitation()
        assertEquals("d-1" to "key-1", VoltUpdates.prefs(app).run { login to password })
        assertTrue(pack.exists())
        assertEquals("old map", old.readText())
        assertEquals(emptyList<String>(), phone.asked)
    }

    @Test
    fun theCardSaysWhatHappensAndOffersOneAction() {
        val themed: Context = ContextThemeWrapper(app, R.style.MwmTheme)
        val card = VoltOfflineCard(themed)
        VoltOfflineDownload.addListener { card.show(it) }
        fun text(id: Int) = card.findViewById<TextView>(id).text.toString()
        assertEquals(View.GONE, card.visibility)
        ask(SOMME)
        assertEquals(View.VISIBLE, card.visibility)
        assertEquals(app.getString(R.string.volt_offline_pause), text(R.id.volt_offline_main))
        card.findViewById<Button>(R.id.volt_offline_main).performClick()
        assertEquals(app.getString(R.string.volt_offline_resume), text(R.id.volt_offline_main))
        mapArrives(SOMME)
        assertEquals(app.getString(R.string.volt_offline_ready), text(R.id.volt_offline_title))
        assertEquals(View.GONE, card.findViewById<View>(R.id.volt_offline_main).visibility)
        card.findViewById<Button>(R.id.volt_offline_second).performClick()
        assertEquals(View.GONE, card.visibility)
    }

    private fun card() = VoltOfflineCard(ContextThemeWrapper(app, R.style.MwmTheme)).also { card ->
        VoltOfflineDownload.addListener { card.show(it) }
    }

    private fun said(card: VoltOfflineCard) = listOf(R.id.volt_offline_search, R.id.volt_offline_main)
        .map { card.findViewById<TextView>(it).text.toString() }

    private fun words(vararg ids: Int) = ids.map { app.getString(it) }

    /** 27/12: a tester already enrolled read « for invited testers », with an invitation as the only way out. */
    @Test
    fun aTesterWhoseAccessIsRefusedTriesAgainInsteadOfBeingInvited() {
        acceptInvitation()
        server.denied = true
        val card = card()
        ask(SOMME)
        mapArrives(SOMME)
        assertEquals(OfflineStatus.READY to SearchPart.DENIED, view?.status to view?.search)
        assertEquals(words(R.string.volt_offline_search_refused, R.string.volt_offline_retry), said(card))
        server.denied = false
        card.findViewById<Button>(R.id.volt_offline_main).performClick()
        idle()
        assertTrue(pack.exists())
        assertEquals(OfflineStatus.READY to SearchPart.READY, view?.status to view?.search)
        assertEquals(View.GONE, card.findViewById<View>(R.id.volt_offline_main).visibility)
    }

    /** The refusal used to stay on the screen, and nothing was tried again, once the server only failed to answer. */
    @Test
    fun aRefusalDoesNotOutliveTheAccessThatCameSince() {
        server.denied = true
        ask(SOMME)
        mapArrives(SOMME)
        server.down = true
        acceptInvitation()
        assertEquals(SearchPart.UNREACHABLE, view?.search)
        server.down = false
        idle(20 * 60_000)
        assertTrue(pack.exists())
        assertEquals(OfflineStatus.READY to SearchPart.READY, view?.status to view?.search)
    }

    /** The access is on the phone, but the private files were asked for without its password. */
    @Test
    fun anAccessMissingFromTheDownloadsIsPutBackByItself() {
        acceptInvitation()
        VoltUpdates.prefs(app).password = ""
        server.accepts = { VoltUpdates.prefs(app).password == "key-1" }
        ask(SOMME)
        mapArrives(SOMME)
        assertEquals("d-1" to "key-1", VoltUpdates.prefs(app).run { login to password })
        assertTrue(pack.exists())
        assertEquals(OfflineStatus.READY to SearchPart.READY, view?.status to view?.search)
    }

    @Test
    fun someoneWithoutAnAccessIsToldNothingOfTesters() {
        server.denied = true
        val card = card()
        ask(SOMME)
        mapArrives(SOMME)
        val action = card.findViewById<View>(R.id.volt_offline_main)

        fun assertPlain() {
            assertEquals(app.getString(R.string.volt_offline_search_denied), said(card).first())
            assertEquals(View.GONE, action.visibility)
        }
        assertPlain()
        // An access that ended: the recovery code for who has a name, nothing for the others.
        for (name in listOf("paul", null)) {
            val profile = TesterProfile("Paul", "beta", emptySet(), emptyList())
            val user = UserProfile("u", name, null, tester = true, telemetry = false)
            VoltTesters.save(app, TesterAccess("d-1", "key-1", profile, user))
            TesterStore(app).accessEnded = true
            card.show(view)
            if (name == null) {
                assertPlain()
            } else {
                assertEquals(words(R.string.volt_offline_search_ended, R.string.volt_offline_recover), said(card))
                assertEquals(View.VISIBLE, action.visibility)
            }
        }
    }
}
