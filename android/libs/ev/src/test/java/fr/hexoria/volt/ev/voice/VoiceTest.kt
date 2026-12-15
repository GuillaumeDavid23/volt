package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTest {
    private val normalizer = FrenchSpeechNormalizer()

    @Test
    fun normalizerFixesOrganicMapsPhrasesAndNames() {
        assertEquals(
            "Dans un kilomètre et demi Tournez à droite.",
            normalizer.normalize("Dans un virgule cinq kilomètre Tournez à droite"),
        )
        assertEquals("Direction Messe et Ausserre.", normalizer.normalize("Direction Metz et Auxerre"))
        assertEquals("Rue du Faubourg-Sain-Tantoine.", normalizer.normalize("Rue du Faubourg-Saint-Antoine"))
        assertEquals("Prenez le boulevard Sainte-Anne.", normalizer.normalize("Prenez le Bd Ste-Anne"))
        assertEquals("Batterie : 18 pour cent, 12 kilomètres.", normalizer.normalize("Batterie : 18 %, 12 km"))
    }

    @Test
    fun overridesOnlyReplaceWholeWords() {
        assertEquals("Rue de Metzeral.", normalizer.normalize("Rue de Metzeral"))
        assertEquals("Avenue de Saint-Mandé.", normalizer.normalize("Avenue de Saint-Mandé"))
    }

    @Test
    fun levelsFilterAnnouncements() {
        AnnouncementKind.entries.forEach { assertFalse(AnnouncementPolicy.shouldSpeak(it, AssistanceLevel.SILENT)) }
        AnnouncementKind.entries.forEach { assertTrue(AnnouncementPolicy.shouldSpeak(it, AssistanceLevel.FULL)) }
        assertTrue(AnnouncementPolicy.shouldSpeak(AnnouncementKind.MANEUVER_NOW, AssistanceLevel.ESSENTIAL))
        assertTrue(AnnouncementPolicy.shouldSpeak(AnnouncementKind.EV_LOW_BATTERY, AssistanceLevel.ESSENTIAL))
        assertFalse(AnnouncementPolicy.shouldSpeak(AnnouncementKind.MANEUVER_PREVIEW, AssistanceLevel.ESSENTIAL))
        assertFalse(AnnouncementPolicy.shouldSpeak(AnnouncementKind.EV_ARRIVAL_BATTERY, AssistanceLevel.ESSENTIAL))
    }

    @Test
    fun classifiesOrganicMapsTurnNotifications() {
        assertEquals(
            AnnouncementKind.MANEUVER_PREVIEW,
            AnnouncementPolicy.classifyTurnNotification("Dans six cents mètres Tournez à droite."),
        )
        assertEquals(
            AnnouncementKind.MANEUVER_PREVIEW,
            AnnouncementPolicy.classifyTurnNotification("Puis Tournez à gauche."),
        )
        assertEquals(AnnouncementKind.MANEUVER_NOW, AnnouncementPolicy.classifyTurnNotification("Tournez à droite."))
        assertEquals(AnnouncementKind.ARRIVAL, AnnouncementPolicy.classifyTurnNotification("Vous êtes arrivé."))
        assertEquals(
            AnnouncementKind.RECALCULATING,
            AnnouncementPolicy.classifyTurnNotification("Recalcul de l'itinéraire"),
        )
    }

    @Test
    fun evPhrasesNeverUseStaleOrUnlabelledSimulatedData() {
        val ev = EvAnnouncements { 60_000 }
        val measured = BatteryState(42.0, 0, DataOrigin.MEASURED)
        assertEquals(
            "Batterie estimée à l'arrivée : environ 15 pour cent.",
            ev.arrivalBattery(measured, 19.9, concise = false)?.text,
        )
        assertEquals(
            "Simulation. Batterie à l'arrivée : environ 15 pour cent.",
            ev.arrivalBattery(measured.copy(origin = DataOrigin.SIMULATED), 19.9, concise = true)?.text,
        )
        assertNull(EvAnnouncements { 10 * 60_000 }.arrivalBattery(measured, 19.9, concise = false))
        assertNull(ev.arrivalBattery(measured, null, concise = false))
    }

    @Test
    fun lowBatteryOnlyFromReadings() {
        val ev = EvAnnouncements { 0 }
        assertEquals(
            "Batterie faible : 9 pour cent.",
            ev.lowBattery(BatteryState(9.6, 0, DataOrigin.MEASURED), 10.0)?.text,
        )
        assertNull(ev.lowBattery(BatteryState(9.6, 0, DataOrigin.ESTIMATED), 10.0))
        assertNull(ev.lowBattery(BatteryState(30.0, 0, DataOrigin.MEASURED), 10.0))
    }

    @Test
    fun chargerAvailabilityOnlyWhenFreshAndNeverCertain() {
        val ev = EvAnnouncements { 0 }
        assertEquals(
            "Arrêt recharge dans 12 kilomètres, Aire de Beaune.",
            ev.chargeStop(12.3, "Aire de Beaune", Availability.UNKNOWN, null, concise = false).text,
        )
        assertEquals(
            "Arrêt recharge dans 12 kilomètres, Aire de Beaune. Bornes signalées libres récemment.",
            ev.chargeStop(12.3, "Aire de Beaune", Availability.AVAILABLE, 60_000, concise = false).text,
        )
        assertEquals(
            "Arrêt recharge dans 12 kilomètres, Aire de Beaune.",
            ev.chargeStop(12.3, "Aire de Beaune", Availability.AVAILABLE, 3_600_000, concise = false).text,
        )
        assertEquals(
            "Arrêt recharge à proximité.",
            ev.chargeStop(0.4, "Aire", Availability.AVAILABLE, 0, concise = true).text,
        )
    }

    @Test
    fun routerKeepsTimingOverTimbre() {
        val nova = VoiceSettings(VoiceProfile.NOVA)
        fun route(s: VoiceSettings, ready: Boolean, cached: Boolean, fits: Boolean) =
            SpeechRouter.choose(s, AnnouncementKind.MANEUVER_NOW, ready, cached, fits)
        assertEquals(SpeechSource.CACHE, route(nova, ready = false, cached = true, fits = true))
        assertEquals(SpeechSource.NEURAL, route(nova, ready = true, cached = false, fits = true))
        assertEquals(SpeechSource.SYSTEM, route(nova, ready = true, cached = false, fits = false))
        assertEquals(SpeechSource.SYSTEM, route(nova, ready = false, cached = false, fits = true))
        assertEquals(SpeechSource.SYSTEM, route(VoiceSettings(), ready = true, cached = true, fits = true))
        assertEquals(
            SpeechSource.NONE,
            route(nova.copy(level = AssistanceLevel.SILENT), ready = true, cached = true, fits = true),
        )
    }

    @Test
    fun latencyModelLearnsFromThePhone() {
        val m = SynthesisLatencyModel(initialMsPerChar = 25.0, alpha = 0.5)
        val before = m.predictMs(40)
        repeat(10) { m.record(40, 120) }
        assertTrue(m.predictMs(40) < before)
        assertTrue(m.fits(40, 500))
        assertFalse(m.fits(400, 500))
        assertEquals(3.0, m.msPerChar, 0.05)
    }

    @Test
    fun cacheEvictsLeastRecentlyUsedByBytes() {
        val cache = UtteranceCache<ByteArray>(maxBytes = 10) { it.size.toLong() }
        cache.put("a", ByteArray(4))
        cache.put("b", ByteArray(4))
        cache["a"]
        cache.put("c", ByteArray(4))
        assertNull(cache["b"])
        assertEquals(8, cache.bytes)
        cache.put("huge", ByteArray(11))
        assertNull(cache["huge"])
    }

    @Test
    fun settingsAndProfiles() {
        assertEquals(VoiceProfile.SYSTEM, VoiceProfile.byId("unknown"))
        assertEquals(VoiceProfile.ATLAS, VoiceProfile.byId("atlas"))
        assertFalse(VoiceProfile.SYSTEM.needsDownload)
        assertEquals(1.12f, VoiceSettings(VoiceProfile.PULSE).rate)
        val key1 = SpeechRouter.cacheKey(VoiceSettings(VoiceProfile.NOVA), "Tournez à droite.")
        val key2 = SpeechRouter.cacheKey(VoiceSettings(VoiceProfile.PULSE), "Tournez à droite.")
        assertTrue(key1 != key2)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rateIsBounded() {
        VoiceSettings(rate = 2.0f)
    }
}
