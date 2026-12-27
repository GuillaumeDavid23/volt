package fr.hexoria.volt.ev.search

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSearchConsentTest {
    private val first = ConsentState(asked = false, enabled = false, configured = true, online = true, guiding = false)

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
    fun nothingIsSentBeforeTheAnswerNorAfterStayingOffline() {
        // Before the answer and after « Rester hors ligne » or a closed question the switch stays off.
        assertFalse(OnlineSearchPolicy.shouldAskAtStart("vienne", enabled = false, online = true))
        // Once asked, whatever the answer, the question never comes back.
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(asked = true)))
        assertFalse(OnlineSearchConsent.shouldAsk("vienne", first.copy(enabled = true)))
    }
}
