package fr.hexoria.volt.ev.voice

import fr.hexoria.volt.ev.Availability
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTest {
    private val espeak = SpeechNormalizer("fr-FR", Phonemizer.ESPEAK_NG)
    private val system = SpeechNormalizer("fr-FR", Phonemizer.SYSTEM_ENGINE)

    @Test
    fun normalizerFixesOrganicMapsPhrasesForEveryEngine() {
        val text = "Dans un virgule cinq kilomètre Tournez à droite"
        assertEquals("Dans un kilomètre et demi Tournez à droite.", espeak.normalize(text))
        assertEquals("Dans un kilomètre et demi Tournez à droite.", system.normalize(text))
        assertEquals("Prenez le boulevard Sainte-Anne.", system.normalize("Prenez le Bd Ste-Anne"))
        assertEquals("Batterie : 18 pour cent, 12 kilomètres.", system.normalize("Batterie : 18 %, 12 km"))
    }

    @Test
    fun respellingsOnlyForTheirPhonemizer() {
        assertEquals("Direction Messe et Ausserre.", espeak.normalize("Direction Metz et Auxerre"))
        assertEquals("Direction Metz et Auxerre.", system.normalize("Direction Metz et Auxerre"))
        assertEquals("Rue du Faubourg-Sain-Tantoine.", espeak.normalize("Rue du Faubourg-Saint-Antoine"))
        assertEquals("Rue du Faubourg-Saint-Antoine.", system.normalize("Rue du Faubourg-Saint-Antoine"))
        assertEquals("Direction Metz.", SpeechNormalizer("en-GB", Phonemizer.ESPEAK_NG).normalize("Direction Metz"))
    }

    @Test
    fun eachVoiceHasItsOwnRespellings() {
        val natural = SpeechNormalizer("fr", Phonemizer.POCKET_TTS)
        assertEquals("Sortie vers Yveto.", natural.normalize("Sortie vers Yvetot"))
        assertEquals("Direction Metz.", natural.normalize("Direction Metz"))
        assertEquals("Sortie vers Yvetot.", system.normalize("Sortie vers Yvetot"))
        assertEquals("Sortie vers Yvetot.", espeak.normalize("Sortie vers Yvetot"))
    }

    @Test
    fun roadSignsAreSaidAsAFrenchSpeakerReadsThem() {
        assertEquals(
            "Dans un kilomètre Prenez la sortie 5, A 39, direction Dole, Lyon.",
            system.normalize("Dans un kilomètre Prenez la sortie 5; A 39; direction Dole, Lyon"),
        )
        assertEquals("Direction Saint Georges sur Loire.", system.normalize("Direction St Georges s/ Loire"))
    }

    @Test
    fun hautsDeFranceNamesForEspeak() {
        assertEquals("Direction Tourquoin et Lance.", espeak.normalize("Direction Tourcoing et Lens"))
        assertEquals("Vers Sain-Tomère puis Hondscote.", espeak.normalize("Vers Saint-Omer puis Hondschoote"))
        assertEquals("Vers Saint-Omer.", system.normalize("Vers Saint-Omer"))
        assertEquals("Aire de Beaune-Taillis.", espeak.normalize("Aire de Beaune-Tailly"))
    }

    @Test
    fun respellingsOnlyReplaceWholeWords() {
        assertEquals("Rue de Metzeral.", espeak.normalize("Rue de Metzeral"))
        assertEquals("Avenue de Saint-Mandé.", espeak.normalize("Avenue de Saint-Mandé"))
        assertEquals("", espeak.normalize("   "))
    }

    @Test
    fun silentAndFullLevels() {
        AnnouncementKind.entries.forEach {
            assertFalse(
                AnnouncementPolicy.shouldSpeak(it, AssistanceLevel.SILENT, ManeuverType.ExitHighwayToRight, true),
            )
            assertTrue(AnnouncementPolicy.shouldSpeak(it, AssistanceLevel.FULL))
        }
    }

    @Test
    fun essentialKeepsPreviewsDriversNeed() {
        val preview = AnnouncementKind.MANEUVER_PREVIEW
        val essential = AssistanceLevel.ESSENTIAL
        listOf(
            ManeuverType.ExitHighwayToRight,
            ManeuverType.ExitHighwayToLeft,
            ManeuverType.EnterRoundAbout,
            ManeuverType.LeaveRoundAbout,
            ManeuverType.TurnSlightLeft,
            ManeuverType.TurnSharpRight,
            ManeuverType.UTurnLeft,
        ).forEach { assertTrue(it.name, AnnouncementPolicy.shouldSpeak(preview, essential, it)) }
        assertFalse(AnnouncementPolicy.shouldSpeak(preview, essential, ManeuverType.TurnRight))
        assertFalse(AnnouncementPolicy.shouldSpeak(preview, essential, ManeuverType.GoStraight))
        assertTrue(AnnouncementPolicy.shouldSpeak(preview, essential, ManeuverType.TurnRight, laneChange = true))
        assertTrue(AnnouncementPolicy.shouldSpeak(preview, essential, maneuver = null))
        assertTrue(AnnouncementPolicy.shouldSpeak(AnnouncementKind.MANEUVER_NOW, essential, ManeuverType.TurnRight))
        assertTrue(AnnouncementPolicy.shouldSpeak(AnnouncementKind.EV_LOW_BATTERY, essential))
        assertFalse(AnnouncementPolicy.shouldSpeak(AnnouncementKind.RECALCULATING, essential))
        assertFalse(AnnouncementPolicy.shouldSpeak(AnnouncementKind.EV_ARRIVAL_BATTERY, essential))
    }

    @Test
    fun maneuverTypeMirrorsOrganicMapsNames() {
        assertEquals(ManeuverType.ExitHighwayToRight, ManeuverType.fromCarDirection("ExitHighwayToRight"))
        assertNull(ManeuverType.fromCarDirection("SomethingNew"))
        assertNull(ManeuverType.fromCarDirection(null))
    }

    @Test
    fun classifiesOrganicMapsTurnNotifications() {
        val c = AnnouncementPolicy::classifyTurnNotification
        assertEquals(AnnouncementKind.MANEUVER_PREVIEW, c("Dans six cents mètres Tournez à droite."))
        assertEquals(AnnouncementKind.MANEUVER_PREVIEW, c("Puis Tournez à gauche."))
        assertEquals(AnnouncementKind.MANEUVER_NOW, c("Tournez à droite."))
        assertEquals(AnnouncementKind.ARRIVAL, c("Vous êtes arrivé."))
        assertEquals(AnnouncementKind.RECALCULATING, c("Recalcul de l'itinéraire"))
    }

    @Test
    fun arrivalBatteryIsAlwaysWordedAsAnEstimate() {
        val ev = EvAnnouncements { 60_000 }
        val measured = BatteryState(42.0, 0, DataOrigin.MEASURED)
        Persona.entries.forEach {
            val text = ev.arrivalBattery(measured, 19.9, it)!!.text
            assertTrue(text, text.contains("estimée") && text.contains("15 pour cent"))
        }
        assertEquals(
            "Simulation. Batterie estimée à l'arrivée : environ 15 pour cent.",
            ev.arrivalBattery(measured.copy(origin = DataOrigin.SIMULATED), 19.9, Persona.NOVA)?.text,
        )
        assertEquals(
            "Batterie estimée à l'arrivée : environ 0 pour cent.",
            ev.arrivalBattery(measured, 0.0, Persona.NOVA)?.text,
        )
    }

    @Test
    fun arrivalBatteryRejectsInvalidOrStaleInput() {
        val ev = EvAnnouncements { 60_000 }
        val measured = BatteryState(42.0, 0, DataOrigin.MEASURED)
        listOf(null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -0.1, 100.1).forEach {
            assertNull("$it", ev.arrivalBattery(measured, it, Persona.NOVA))
        }
        assertNull(EvAnnouncements { 10 * 60_000 }.arrivalBattery(measured, 19.9, Persona.NOVA))
        assertNull(
            "reading from the future",
            ev.arrivalBattery(measured.copy(timestampMs = 120_000), 19.9, Persona.NOVA),
        )
        assertNull(ev.arrivalBattery(null, 19.9, Persona.NOVA))
    }

    @Test
    fun originsAreWordedExplicitly() {
        val ev = EvAnnouncements { 0 }
        val byOrigin = DataOrigin.entries.associateWith { origin ->
            ev.lowBattery(BatteryState(9.6, 0, origin), 10.0, Persona.NOVA) to
                ev.arrivalBattery(BatteryState(40.0, 0, origin), 19.9, Persona.NOVA)
        }
        // Only vehicle readings (or the simulator, said as such) may warn; an estimate only feeds an estimate;
        // a level typed by the driver (MANUAL) is never spoken.
        assertEquals(setOf(DataOrigin.MEASURED, DataOrigin.SIMULATED), byOrigin.filterValues { it.first != null }.keys)
        assertEquals(
            setOf(DataOrigin.MEASURED, DataOrigin.SIMULATED, DataOrigin.ESTIMATED),
            byOrigin.filterValues { it.second != null }.keys,
        )
    }

    @Test
    fun lowBatteryOnlyFromReadings() {
        val ev = EvAnnouncements { 0 }
        assertEquals(
            "Batterie faible : 9 pour cent.",
            ev.lowBattery(BatteryState(9.6, 0, DataOrigin.MEASURED), 10.0, Persona.NOVA)?.text,
        )
        assertEquals(
            "Simulation. Batterie à 9 pour cent.",
            ev.lowBattery(BatteryState(9.6, 0, DataOrigin.SIMULATED), 10.0, Persona.PULSE)?.text,
        )
        assertNull(ev.lowBattery(BatteryState(9.6, 0, DataOrigin.ESTIMATED), 10.0, Persona.NOVA))
        assertNull(ev.lowBattery(BatteryState(30.0, 0, DataOrigin.MEASURED), 10.0, Persona.NOVA))
        listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 101.0).forEach {
            assertNull("$it", ev.lowBattery(BatteryState(9.6, 0, DataOrigin.MEASURED), it, Persona.NOVA))
        }
    }

    @Test
    fun chargerAvailabilityOnlyWhenFreshAndNeverCertain() {
        val ev = EvAnnouncements { 0 }
        fun stop(km: Double, a: Availability, age: Long?, p: Persona = Persona.NOVA) =
            ev.chargeStop(km, "Aire de Beaune", a, age, p)?.text
        assertEquals("Arrêt recharge dans 12 kilomètres, Aire de Beaune.", stop(12.3, Availability.UNKNOWN, null))
        assertEquals(
            "Arrêt recharge dans 12 kilomètres, Aire de Beaune. Bornes signalées libres récemment.",
            stop(12.3, Availability.AVAILABLE, 60_000),
        )
        assertEquals(
            "Arrêt recharge dans 12 kilomètres, Aire de Beaune.",
            stop(12.3, Availability.AVAILABLE, 3_600_000),
        )
        assertEquals("Arrêt recharge dans 12 kilomètres, Aire de Beaune.", stop(12.3, Availability.AVAILABLE, -5))
        assertEquals("Recharge dans 12 kilomètres.", stop(12.3, Availability.AVAILABLE, 0, Persona.PULSE))
        assertEquals(
            "Prochain arrêt recharge : Aire de Beaune, dans 12 kilomètres.",
            stop(12.3, Availability.UNKNOWN, null, Persona.ATLAS),
        )
        assertEquals("Arrêt recharge à proximité, Aire de Beaune.", stop(0.4, Availability.UNKNOWN, null))
        assertEquals(
            "Arrêt recharge à proximité.",
            ev.chargeStop(0.4, "  ", Availability.UNKNOWN, null, Persona.NOVA)?.text,
        )
        listOf(Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, -1.0).forEach {
            assertNull("$it", stop(it, Availability.UNKNOWN, null))
        }
    }

    @Test
    fun routerKeepsTimingOverTimbre() {
        val nova = VoiceSettings(VoiceProfile.NOVA)
        fun route(s: VoiceSettings, ready: Boolean, cached: Boolean, fits: Boolean, speak: Boolean = true) =
            SpeechRouter.choose(s, speak, ready, cached, fits)
        assertEquals(SpeechSource.CACHE, route(nova, ready = false, cached = true, fits = true))
        assertEquals(SpeechSource.NEURAL, route(nova, ready = true, cached = false, fits = true))
        assertEquals(SpeechSource.SYSTEM, route(nova, ready = true, cached = false, fits = false))
        assertEquals(SpeechSource.SYSTEM, route(nova, ready = false, cached = false, fits = true))
        assertEquals(SpeechSource.SYSTEM, route(VoiceSettings(), ready = true, cached = true, fits = true))
        assertEquals(SpeechSource.NONE, route(nova, ready = true, cached = true, fits = true, speak = false))
    }

    @Test
    fun latencyModelLearnsAndIgnoresInvalidSamples() {
        val m = SynthesisLatencyModel(initialMsPerChar = 25.0, alpha = 0.5)
        val before = m.predictMs(40)
        m.record(0, 100)
        m.record(40, -1)
        assertEquals(before, m.predictMs(40))
        repeat(10) { m.record(40, 120) }
        assertTrue(m.predictMs(40) < before)
        assertEquals(3.0, m.msPerChar, 0.05)
        assertTrue(m.fits(40, 500))
        assertFalse(m.fits(400, 500))
        assertEquals(SynthesisLatencyModel.FIXED_OVERHEAD_MS.toLong(), m.predictMs(-3))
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
        cache.put("a", ByteArray(2))
        assertEquals(6, cache.bytes)
        cache.put("huge", ByteArray(11))
        assertNull(cache["huge"])
        assertEquals(2, cache.size)
    }

    @Test
    fun cacheKeyChangesWithVoiceRateAndNormalizerVersion() {
        val text = "Tournez à droite."
        val nova = SpeechRouter.cacheKey(VoiceSettings(VoiceProfile.NOVA), text)
        assertTrue(nova.contains(VoicePacks.PIPER_FR_SIWIS_MEDIUM.version))
        assertTrue(nova.contains("n${SpeechNormalizer.VERSION}"))
        assertNotEquals(nova, SpeechRouter.cacheKey(VoiceSettings(VoiceProfile.PULSE), text))
        assertNotEquals(nova, SpeechRouter.cacheKey(VoiceSettings(VoiceProfile.NOVA, rate = 1.1f), text))
        assertEquals(nova, SpeechRouter.cacheKey(VoiceSettings(VoiceProfile.NOVA, persona = Persona.PULSE), text))
    }

    @Test
    fun identityAxesAreIndependent() {
        assertEquals(VoiceProfile.SYSTEM, VoiceProfile.byId("unknown"))
        assertEquals(VoiceProfile.ATLAS, VoiceProfile.byId("atlas"))
        assertFalse(VoiceProfile.SYSTEM.needsDownload)
        val atlasVoicePulseWords =
            VoiceSettings(VoiceProfile.ATLAS, persona = Persona.PULSE, level = AssistanceLevel.ESSENTIAL)
        assertEquals(1, atlasVoicePulseWords.profile.acoustic.speakerId)
        assertEquals(Persona.PULSE, atlasVoicePulseWords.persona)
        assertEquals(1.026f, VoiceSettings(VoiceProfile.PULSE, rate = 0.95f).effectiveRate, 0.001f)
        val distinct = VoiceProfile.entries.filter {
            it.needsDownload
        }.map { it.acoustic.pack to it.acoustic.speakerId }.toSet()
        assertEquals("Nova, Atlas and Pulse must sound different", 3, distinct.size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rateIsBounded() {
        VoiceSettings(rate = 2.0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun volumeIsBounded() {
        VoiceSettings(volume = -0.1f)
    }
}
