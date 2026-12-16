package fr.hexoria.volt.ev.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavVoiceTest {
    private val turn = TurnContext(routeVersion = 1, sequence = 4, carDirection = "TurnRight", hasLanes = false)

    @Test
    fun choiceIsOffAndSystemByDefault() {
        val c = NavVoiceChoice()
        assertFalse(c.inNavigation)
        assertEquals(NavVoiceMode.SYSTEM, c.mode)
        assertNull(c.engine)
    }

    @Test
    fun systemModeIgnoresStaleEngine() {
        val c = NavVoiceChoice(mode = NavVoiceMode.SYSTEM, enginePackage = "app.marmalade.tts", voiceName = "x")
        assertNull(c.engine)
        assertNull(c.voice)
        assertEquals("app.marmalade.tts", c.copy(mode = NavVoiceMode.CUSTOM).engine)
    }

    @Test
    fun parseToleratesGarbage() {
        val c = NavVoiceChoice.parse("BOGUS", " ", "", Float.NaN, "LOUD")
        assertEquals(NavVoiceMode.SYSTEM, c.mode)
        assertFalse(c.inNavigation)
        assertNull(c.enginePackage)
        assertNull(c.voiceName)
        assertEquals(1f, c.rate)
        assertEquals(AssistanceLevel.FULL, c.level)
        assertEquals(VoiceSettings.MAX_RATE, NavVoiceChoice.parse("NATURAL", "a", null, 9f, "SILENT").rate)
        assertEquals(AssistanceLevel.SILENT, NavVoiceChoice.parse("NATURAL", "a", null, 1f, "SILENT").level)
    }

    @Test
    fun recommendationFollowsTestPriorityAndNeedsOfflineFrench() {
        val google = InstalledEngine("com.google.android.tts", "Google", 3, 2)
        val samsung = InstalledEngine("com.samsung.SMT", "Samsung", 2, 0)
        val marmaladeNoFr = InstalledEngine("app.marmalade.tts", "Marmalade", 0, 0)
        val sherpa = InstalledEngine("org.woheller69.ttsengine", "SherpaTTS", 1, 0)
        val unknown = InstalledEngine("x.y", "Other", 4, 0)
        assertEquals(google, NaturalVoiceRecommender.recommend(listOf(samsung, google, marmaladeNoFr, unknown)))
        assertEquals(sherpa, NaturalVoiceRecommender.recommend(listOf(samsung, google, sherpa)))
        assertEquals(unknown, NaturalVoiceRecommender.recommend(listOf(unknown)))
        assertNull(NaturalVoiceRecommender.recommend(listOf(marmaladeNoFr, InstalledEngine("n", "net", 0, 5))))
    }

    @Test
    fun missingEnginesHaveInstallLinks() {
        val missing = NaturalVoiceRecommender.missing(listOf("app.marmalade.tts"))
        assertEquals(listOf(ExternalTtsEngines.SHERPA_TTS, ExternalTtsEngines.HAYAI), missing)
        assertTrue(NaturalVoiceRecommender.TO_INSTALL.all { it.installUrl?.startsWith("https://") == true })
    }

    @Test
    fun planJoinsBatchAndClassifiesFromFirstPart() {
        val r = NavAnnouncementPlanner.plan(
            listOf("Dans 300 mètres, tournez à droite", "Puis à gauche"),
            turn,
            AssistanceLevel.FULL,
            1_000,
        )
        assertNotNull(r)
        assertEquals(AnnouncementKind.MANEUVER_PREVIEW, r!!.key.kind)
        assertEquals("Dans 300 mètres, tournez à droite. Puis à gauche.", r.text)
        assertEquals(1_000 + 2_500L, r.deadlineMs)
        assertEquals(1_000 + 20_000L, r.expiresAtMs)
        assertEquals(AnnouncementKey(1, 4, AnnouncementKind.MANEUVER_PREVIEW), r.key)
    }

    @Test
    fun planHonoursLevels() {
        val preview = listOf("Dans 300 mètres, tournez à droite")
        assertNull(NavAnnouncementPlanner.plan(preview, turn, AssistanceLevel.ESSENTIAL, 0))
        assertNotNull(NavAnnouncementPlanner.plan(preview, turn.copy(hasLanes = true), AssistanceLevel.ESSENTIAL, 0))
        assertNotNull(
            NavAnnouncementPlanner.plan(
                preview,
                turn.copy(carDirection = "EnterRoundAbout"),
                AssistanceLevel.ESSENTIAL,
                0,
            ),
        )
        assertNotNull(NavAnnouncementPlanner.plan(listOf("Tournez à droite"), turn, AssistanceLevel.ESSENTIAL, 0))
        assertNull(NavAnnouncementPlanner.plan(listOf("Tournez à droite"), turn, AssistanceLevel.SILENT, 0))
        assertNull(NavAnnouncementPlanner.plan(listOf(" ", ""), turn, AssistanceLevel.FULL, 0))
    }

    @Test
    fun planNormalizesWhenAsked() {
        val n = SpeechNormalizer("fr", Phonemizer.SYSTEM_ENGINE)
        val r = NavAnnouncementPlanner.plan(listOf("Tournez à droite sur Bd Carnot"), turn, AssistanceLevel.FULL, 0, n)
        assertEquals("Tournez à droite sur boulevard Carnot.", r!!.text)
    }

    @Test
    fun nowExpiresQuickly() {
        val (deadline, expiry) = NavAnnouncementPlanner.window(AnnouncementKind.MANEUVER_NOW)
        assertTrue(deadline < expiry)
        assertTrue(expiry <= 6_000)
    }

    @Test
    fun breakerOpensAfterFailuresAndHalfOpensAfterCoolDown() {
        val b = EngineCircuitBreaker(maxFailures = 2, coolDownMs = 1_000)
        b.onFailure(0)
        assertTrue(b.allows(0))
        b.onFailure(10)
        assertFalse(b.allows(500))
        assertTrue(b.allows(1_010))
        b.onFailure(1_020)
        assertFalse(b.allows(1_500))
        assertTrue(b.allows(2_100))
        b.onSuccess()
        b.onFailure(2_200)
        assertTrue(b.allows(2_200))
    }

    @Test
    fun benchSummarySeparatesErrorsFromLatency() {
        val samples = listOf(
            SynthesisSample(0, SynthesisOutcome.OK, 900, 300, 2.0),
            SynthesisSample(1, SynthesisOutcome.OK, 100, 40, 2.0),
            SynthesisSample(2, SynthesisOutcome.ERROR, 5),
            SynthesisSample(3, SynthesisOutcome.TIMEOUT, 8_000),
            SynthesisSample(4, SynthesisOutcome.OK, 200, 60, 1.0),
            SynthesisSample(5, SynthesisOutcome.REJECTED),
        )
        val s = BenchSummary.of(samples)
        assertEquals(3, s.ok)
        assertEquals(1, s.errors)
        assertEquals(1, s.timeouts)
        assertEquals(1, s.rejected)
        assertEquals(3, s.failed)
        assertEquals(900L, s.warmUpMs)
        assertEquals(2, s.latency.count)
        assertEquals(200L, s.latency.max)
        assertEquals(40L, s.firstAudio.p50)
        assertEquals(0.2, s.medianRtf!!, 1e-9)
        val csv = BenchSummary.csv("e", "v", 1f, 50, samples).lines()
        assertEquals(BenchSummary.CSV_HEADER, csv[0])
        assertTrue(csv[4].contains(",TIMEOUT,8000,"))
    }

    @Test
    fun benchSummaryOfFailuresOnly() {
        val s = BenchSummary.of(listOf(SynthesisSample(0, SynthesisOutcome.ERROR)))
        assertEquals(0, s.ok)
        assertNull(s.warmUpMs)
        assertNull(s.latency.p50)
        assertNull(s.medianRtf)
    }

    @Test
    fun plannedBatchesFlowThroughQueueLikeNavigation() {
        var now = 0L
        val q = SpeechQueue { now }
        fun plan(text: String, seq: Int) = NavAnnouncementPlanner.plan(
            listOf(text),
            turn.copy(sequence = seq, routeVersion = 0),
            AssistanceLevel.FULL,
            now,
        )!!
        val first = plan("Dans 300 mètres, tournez à droite", 1)
        val a = q.submit(first, SpeechSource.NEURAL)
        // An installed engine synthesizes while speaking: ready at once, then played.
        assertEquals(listOf(SpeechAction.Synthesize(first)), a)
        assertEquals(listOf(SpeechAction.Play(first, SpeechSource.NEURAL)), q.onSynthesized(first.key, true))
        // While it plays, the "act now" instruction arrives: it cuts the preview, which is not repeated.
        val second = plan("Tournez à droite", 2)
        q.submit(second, SpeechSource.NEURAL)
        assertEquals(
            listOf(
                SpeechAction.Stop(first),
                SpeechAction.Dropped(first, DropReason.PREEMPTED),
                SpeechAction.Play(second, SpeechSource.NEURAL),
            ),
            q.onSynthesized(second.key, true),
        )
        // A newer preview never replaces nor cuts the act-now instruction.
        val third = plan("Dans 200 mètres, tournez à gauche", 3)
        val c = q.submit(third, SpeechSource.NEURAL)
        assertTrue(c.none { it is SpeechAction.Dropped })
        q.onSynthesized(third.key, true)
        assertEquals(second, q.playing)
        assertEquals(emptyList<SpeechAction>(), q.onPlaybackDone(first.key)) // late end of the cut preview
        // The engine fails on the second: the system voice says it instead, once, before the preview.
        assertEquals(listOf(SpeechAction.Play(second, SpeechSource.SYSTEM)), q.onPlaybackFailed(second.key))
        assertEquals(listOf(SpeechAction.Play(third, SpeechSource.NEURAL)), q.onPlaybackDone(second.key))
        // A late failure or end of the second, after it was said, changes nothing: no double, no loss.
        assertEquals(emptyList<SpeechAction>(), q.onPlaybackFailed(second.key))
        assertEquals(emptyList<SpeechAction>(), q.onPlaybackDone(second.key))
        assertEquals(third, q.playing)
        // A "now" instruction held during a call is dropped if the call outlasts it.
        val now1 = plan("Tournez à gauche", 4)
        q.onPlaybackDone(third.key)
        q.submit(now1, SpeechSource.NEURAL)
        q.onSynthesized(now1.key, true)
        q.hold()
        now += 7_000
        assertTrue(q.resume().contains(SpeechAction.Dropped(now1, DropReason.EXPIRED)))
    }
}
