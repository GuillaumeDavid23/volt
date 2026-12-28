package fr.hexoria.volt.app

import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.sound.TtsPlayer
import app.organicmaps.sdk.util.log.Logger
import fr.hexoria.volt.app.voice.NavSpeechEngine
import fr.hexoria.volt.app.voice.VoltNavVoice
import fr.hexoria.volt.app.voice.natural.NaturalEngine
import fr.hexoria.volt.app.voice.natural.NaturalVoice
import fr.hexoria.volt.ev.voice.GuidanceGate
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.natural.NaturalInstaller
import java.io.File
import java.io.RandomAccessFile
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** Failures caused on purpose in the built-in voice: the system voice says the instruction, then the whole trip. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    shadows = [VoltNavigationServiceTest.Settings::class, VoltNavigationServiceTest.Sdk::class],
)
class VoltNaturalFailureTest {
    private class FakeVoice(val listener: NaturalEngine.Listener) : NavSpeechEngine {
        val said = mutableListOf<String>()
        var id = ""
        var closed = false
        override var tooSlow = false
        override val engineId = NaturalEngine.ENGINE_ID
        override val isReady get() = !closed
        override val coldStartMs = 1L

        override fun speak(
            text: String,
            id: String,
            volume: Float,
            startTimeoutMs: Long,
            totalTimeoutMs: Long,
        ): Boolean {
            said += text
            this.id = id
            return true
        }

        override fun playSilence(ms: Long, id: String) = true

        override fun cancelAll() = Unit

        override fun close() {
            closed = true
        }

        fun done() = listener.onUtteranceDone(id)

        fun fail(outcome: SynthesisOutcome) = listener.onUtteranceFailed(id, outcome)
    }

    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private lateinit var statics: List<MockedStatic<*>>
    private lateinit var system: TextToSpeech
    private val voices = mutableListOf<FakeVoice>()
    private val voice get() = voices.last()
    private val usualEngine = VoltNavVoice.openNaturalEngine

    @Before
    fun aTripWithTheBuiltInVoice() {
        VoltNavigationServiceTest.Settings.language = "fr"
        val controller = mock(RoutingController::class.java)
        `when`(controller.isNavigating).thenReturn(true)
        val routing = mockStatic(RoutingController::class.java)
        routing.`when`<RoutingController> { RoutingController.get() }.thenReturn(controller)
        statics = listOf(mockStatic(Logger::class.java), routing)

        system = TextToSpeech(context) {}
        val focus = Class.forName("app.organicmaps.sdk.sound.AudioFocusManager") // package-private
        ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mTts", system)
        val granted = mock(focus) { it.method.name == "requestAudioFocus" }
        ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mAudioFocusManager", granted)
        ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mHasUsableLanguage", true)

        installPack()
        VoltNavVoice.openNaturalEngine = { _, listener -> FakeVoice(listener).also { voices += it } }
        ReflectionHelpers.setField(VoltNavVoice, "app", null)
        VoltNavVoice.init(context)
        assertTrue(NaturalVoice.setUseInNavigation(context, true))
        idle()
        voice.listener.onReady(voice)
    }

    @After
    fun end() {
        systemDone()
        NaturalVoice.setUseInNavigation(context, false)
        idle(GuidanceGate.START_MS + GuidanceGate.GAP_MS)
        VoltNavVoice.openNaturalEngine = usualEngine
        ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mHasUsableLanguage", false)
        // Another test must not find a voice that has just spoken.
        ReflectionHelpers.setField(VoltNavVoice, "lastSpeechEndAt", 0L)
        ReflectionHelpers.setField(TtsPlayer.INSTANCE, "mTts", null)
        VoltNavigationServiceTest.Settings.language = ""
        statics.forEach { it.close() }
    }

    /** Files of the right size, without content: the engine is a fake. */
    private fun installPack() {
        val dir = NaturalVoice.installer(context).dir(NaturalVoice.pack)
        dir.mkdirs()
        NaturalVoice.pack.files.forEach { f ->
            RandomAccessFile(File(dir, f.name), "rw").use { it.setLength(f.bytes) }
        }
        File(dir, NaturalInstaller.READY).writeText("")
    }

    private fun idle(ms: Long = 300) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun say(text: String) = assertTrue(VoltNavVoice.playTurnNotifications(arrayOf(text)))

    private val saidBySystem get() = shadowOf(system).spokenTextList

    /** The system voice reports the end of what it says. */
    private fun systemDone() {
        val id = ReflectionHelpers.getField<String?>(VoltNavVoice, "ownSystemId") ?: return
        VoltNavVoice.onSystemVoiceEnded(id)
        idle()
    }

    @Test
    fun aHealthyVoiceSaysEverything() {
        say("Tournez à droite")
        voice.done()
        say("Tournez à gauche")
        voice.done()
        idle()
        assertEquals(listOf("Tournez à droite.", "Tournez à gauche."), voice.said)
        assertEquals(emptyList<String>(), saidBySystem)
    }

    @Test
    fun stuckInASentenceTheSystemVoiceSaysItAndTheRestOfTheTrip() {
        say("Prenez la sortie 5; A 39")
        voice.listener.onUtteranceStart(voice.id)
        // Later than the usual life of an urgent instruction.
        idle(6_500)
        voice.fail(SynthesisOutcome.STUCK)
        idle()
        assertEquals(1, saidBySystem.size)
        assertTrue(saidBySystem.single().startsWith("Prenez la sortie 5"))
        assertTrue(voice.closed)
        systemDone()
        say("Tournez à droite")
        idle()
        assertEquals("Tournez à droite.", saidBySystem.last())
        assertEquals(1, voices.size)
    }

    @Test
    fun aVoiceHeardInPiecesLeavesTheNextInstructionToTheSystemVoice() {
        say("Dans 300 mètres Tournez à droite")
        voice.tooSlow = true
        voice.done()
        say("Tournez à droite")
        idle()
        assertEquals(listOf("Tournez à droite."), saidBySystem)
        assertTrue(voice.closed)
    }

    @Test
    fun oneLateStartIsForgivenTheSecondIsNot() {
        say("Tournez à droite")
        voice.fail(SynthesisOutcome.TIMEOUT)
        idle()
        assertEquals(listOf("Tournez à droite."), saidBySystem)
        assertFalse(voice.closed)
        systemDone()
        say("Tournez à gauche")
        voice.fail(SynthesisOutcome.ERROR)
        idle()
        assertEquals(listOf("Tournez à droite.", "Tournez à gauche."), saidBySystem)
        assertTrue(voice.closed)
    }

    @Test
    fun aVoiceThatCannotLoadIsReplacedAtOnce() {
        voice.listener.onInitFailed(voice, "modèle illisible")
        say("Tournez à droite")
        idle()
        assertEquals(listOf("Tournez à droite."), saidBySystem)
    }

    @Test
    fun anUrgentInstructionCutsAPreviewAndIsNotLostIfTheVoiceFails() {
        say("Dans 300 mètres Tournez à droite")
        say("Tournez à droite")
        voice.fail(SynthesisOutcome.STUCK)
        idle()
        assertEquals("Tournez à droite.", saidBySystem.last())
    }

    @Test
    fun oneSwitchTurnsTheVoiceOnAndOff() {
        assertTrue(NaturalVoice.isUsed(context))
        NaturalVoice.setUseInNavigation(context, false)
        idle()
        assertFalse(NaturalVoice.isUsed(context))
        // The guidance is back on the unchanged path of the system voice.
        assertFalse(VoltNavVoice.playTurnNotifications(arrayOf("Tournez à droite")))
    }
}
