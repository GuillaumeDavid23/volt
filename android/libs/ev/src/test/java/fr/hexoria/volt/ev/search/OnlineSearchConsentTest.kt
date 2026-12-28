package fr.hexoria.volt.ev.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSearchConsentTest {
    private val first = ConsentState(
        asked = false,
        enabled = false,
        configured = true,
        serviceReady = true,
        online = true,
        guiding = false,
    )

    @Test
    fun askedOnceAtTheFirstSearchWithANetwork() {
        assertTrue(OnlineSearchConsent.shouldAsk("vienne", first))
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(online = false)))
        assertFalse(OnlineSearchConsent.shouldAsk("vi", first))
        assertFalse(OnlineSearchConsent.shouldAsk("?debug-info", first))
    }

    @Test
    fun neverAskedWhileGuidingNorBeforeTheServiceIsConfigured() {
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(guiding = true)))
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(configured = false)))
    }

    @Test
    fun neverAskedWhileTheServiceDoesNotAnswer() {
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(serviceReady = false)))
        val end = OnlineSearchPolicy.DEFAULT_ENDPOINT
        assertEquals("https://volt.hexoria.fr/search/healthz", OnlineSearchPolicy.healthUrl(end))
        assertEquals(null, OnlineSearchPolicy.healthUrl("https://volt.hexoria.fr/other"))
        assertTrue(OnlineSearchPolicy.isHealthy(200, """{"ok": true, "provider": "ign"}"""))
        // Not deployed yet (404), a captive portal page, a service saying no: still locked.
        assertFalse(OnlineSearchPolicy.isHealthy(404, """{"ok": true}"""))
        assertFalse(OnlineSearchPolicy.isHealthy(200, "<html>Wi-Fi login</html>"))
        assertFalse(OnlineSearchPolicy.isHealthy(200, """{"ok": false}"""))
    }

    @Test
    fun theHealthCheckIsRareAndGoesStale() {
        val h = 60 * 60 * 1000L
        assertTrue(OnlineSearchPolicy.shouldProbe(0, 10 * h))
        assertFalse(OnlineSearchPolicy.shouldProbe(10 * h, 15 * h))
        assertTrue(OnlineSearchPolicy.shouldProbe(10 * h, 16 * h))
        assertFalse(OnlineSearchPolicy.isReady(0, 10 * h))
        assertTrue(OnlineSearchPolicy.isReady(10 * h, 30 * h))
        assertFalse(OnlineSearchPolicy.isReady(10 * h, 35 * h))
    }

    @Test
    fun nothingIsSentBeforeTheAnswerNorAfterStayingOffline() {
        // Before the answer and after « Rester hors ligne » or a closed question the switch stays off.
        assertFalse(OnlineSearchPolicy.shouldAskAtStart("vienne", enabled = false, online = true))
        // Once asked, whatever the answer, the question never comes back.
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(asked = true)))
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(enabled = true)))
    }
}
