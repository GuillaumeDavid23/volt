package fr.hexoria.volt.app.search

import app.organicmaps.sdk.search.SearchResult
import app.organicmaps.sdk.util.ConnectionState
import com.sun.net.httpserver.HttpServer
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.ev.search.OnlineSearchPolicy
import java.net.InetAddress
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowToast

/** The online search with a service that fails, over real HTTP: the local list is left alone and nothing is said. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltOnlineSearchFailureTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val asked = CountDownLatch(1)
    private var status = 200
    private var body = """{"results":[{"name":"Mairie","address":"","lat":49.9,"lon":2.3,"source":"BAN"}]}"""
    private lateinit var server: HttpServer

    @Before
    fun setUp() {
        ConnectionState.INSTANCE.initialize(app)
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") {
            it.requestBody.readBytes()
            val answer = body.toByteArray()
            it.sendResponseHeaders(status, answer.size.toLong())
            it.responseBody.use { out -> out.write(answer) }
            asked.countDown()
        }
        server.start()
        VoltOnlineSearch.setEndpoint(app, "http://127.0.0.1:${server.address.port}/")
        VoltOnlineSearch.setEnabled(app, true)
    }

    @After
    fun tearDown() {
        VoltOnlineSearch.setEnabled(app, false)
        VoltOnlineSearch.setEndpoint(app, "")
        server.stop(0)
    }

    /** The rows added below the local ones, or null when the list was not touched. */
    private fun search(): List<String>? {
        var rows: List<String>? = null
        VoltOnlineSearch.onLocalResults(app, "mairie", emptyArray<SearchResult>()) { rows = it.map { r -> r.name } }
        ShadowLooper.idleMainLooper(OnlineSearchPolicy.DEBOUNCE_MS, TimeUnit.MILLISECONDS)
        assertTrue("the service was not asked", asked.await(5, TimeUnit.SECONDS))
        val end = System.nanoTime() + Duration.ofSeconds(1).toNanos()
        while (rows == null && System.nanoTime() < end) {
            Thread.sleep(20)
            shadowOf(app.mainLooper).idle()
        }
        return rows
    }

    @Test
    fun anAnswerIsAdded() = assertEquals(listOf("Mairie"), search())

    @Test
    fun aGatewayTimeoutLeavesTheLocalListWithoutAWord() {
        status = 504
        assertEquals(null, search())
        assertEquals(0, ShadowToast.shownToastCount())
    }

    @Test
    fun aPageInsteadOfResultsLeavesTheLocalListWithoutAWord() {
        body = "<html><body>504 Gateway Time-out</body></html>"
        assertEquals(null, search())
        assertEquals(0, ShadowToast.shownToastCount())
    }
}
