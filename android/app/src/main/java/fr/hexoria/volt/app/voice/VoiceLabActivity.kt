package fr.hexoria.volt.app.voice

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.Voice
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import app.organicmaps.R
import fr.hexoria.volt.app.ui.VoltInsets
import fr.hexoria.volt.ev.voice.BenchSummary
import fr.hexoria.volt.ev.voice.ExternalTtsEngines
import fr.hexoria.volt.ev.voice.ScenarioStep
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.SynthesisSample
import fr.hexoria.volt.ev.voice.VoiceBenchCorpus
import fr.hexoria.volt.ev.voice.VoiceScenario
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.roundToInt

/**
 * Voice bench (docs/volt/VOICE.md, option E): drives any TTS engine installed on the phone through the
 * Android TextToSpeech API, so VoltNav embeds no engine. Lets the driver pick engine, voice and rate, hear a
 * preview with navigation audio attributes, and measure cold start and synthesis latency (P50/P95/P99 of
 * successful syntheses only; errors and timeouts are counted apart). Controls are locked while measuring.
 * If the chosen engine fails to start or to speak, the lab goes back to the system default engine.
 */
class VoiceLabActivity :
    Activity(),
    TtsEngineSession.Listener {
    private lateinit var engines: RadioGroup
    private lateinit var voices: RadioGroup
    private lateinit var rateLabel: TextView
    private lateinit var rateBar: SeekBar
    private lateinit var previewButton: Button
    private lateinit var benchButton: Button
    private lateinit var scenarioButton: Button
    private val handler = Handler(Looper.getMainLooper())
    private var scenarioRun = 0
    private var scenarioStartedAt = 0L
    private lateinit var output: TextView
    private lateinit var focus: NavAudioFocus
    private var session: TtsEngineSession? = null
    private var rate = 1.0f
    private var replayPreviewOnReady = false

    // Bench state: one phrase at a time, so latency is not hidden by queueing.
    private var bench: MutableList<SynthesisSample>? = null
    private var benchIndex = 0
    private var benchStartedAt = 0L
    private var benchFirstAudioAt = -1L
    private val dir by lazy { File(getExternalFilesDir(null), "voice-bench").apply { mkdirs() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.volt_voice_lab_title)
        focus = NavAudioFocus(this) { cancelSpeech() }
        val pad = (16 * resources.displayMetrics.density).roundToInt()
        engines = RadioGroup(this)
        voices = RadioGroup(this)
        rateLabel = TextView(this)
        output = TextView(this).apply { setTextIsSelectable(true) }
        rateBar = SeekBar(this).apply {
            max = 50
            progress = 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) =
                    setRate(0.8f + value / 100f)

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        previewButton = Button(this).apply {
            setText(R.string.volt_voice_lab_preview)
            setOnClickListener { preview() }
        }
        benchButton = Button(this).apply {
            setText(R.string.volt_voice_lab_bench)
            setOnClickListener {
                if (bench ==
                    null
                ) {
                    startBench()
                } else {
                    stopBench(getString(R.string.volt_voice_lab_stopped))
                }
            }
        }
        scenarioButton = Button(this).apply {
            setText(R.string.volt_voice_lab_scenario)
            setOnClickListener { if (VoltNavVoice.observer == null) runScenario() else stopScenario() }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(TextView(this@VoiceLabActivity).apply { setText(R.string.volt_voice_lab_intro) })
            addView(TextView(this@VoiceLabActivity).apply { setText(R.string.volt_voice_lab_engine) })
            addView(engines)
            addView(TextView(this@VoiceLabActivity).apply { setText(R.string.volt_voice_lab_voice) })
            addView(voices)
            addView(rateLabel)
            addView(rateBar)
            addView(previewButton)
            addView(benchButton)
            addView(TextView(this@VoiceLabActivity).apply { setText(R.string.volt_voice_lab_scenario_intro) })
            addView(scenarioButton)
            addView(output)
        }
        setContentView(ScrollView(this).apply { addView(content) }.also(VoltInsets::wholeScreen))
        setRate(1.0f)
        connect(null)
    }

    override fun onStop() {
        // Leaving the screen ends any sound and measure: nothing keeps the focus in the background.
        if (bench != null) stopBench(getString(R.string.volt_voice_lab_stopped))
        if (VoltNavVoice.observer != null) stopScenario()
        cancelSpeech()
        super.onStop()
    }

    override fun onDestroy() {
        bench = null
        session?.close()
        session = null
        focus.abandon()
        super.onDestroy()
    }

    /**
     * Plays [VoiceScenario] through the real navigation queue with the saved navigation voice settings, and
     * logs what the queue and the engines report. Times are software events, not the sound at the speaker.
     */
    private fun runScenario() {
        if (bench != null) return
        cancelSpeech()
        val run = ++scenarioRun
        scenarioStartedAt = SystemClock.elapsedRealtime()
        output.text = getString(R.string.volt_voice_lab_scenario_log_header)
        VoltNavVoice.observer = { line(it) }
        scenarioButton.setText(R.string.volt_voice_lab_scenario_stop)
        for (step in VoiceScenario.STEPS) {
            handler.postDelayed({
                if (run != scenarioRun) return@postDelayed
                line("▶ ${step.expect}")
                when (step) {
                    is ScenarioStep.Guidance -> VoltNavVoice.labGuidance(step.text)

                    is ScenarioStep.Announce -> line(
                        "→ " + VoltNavVoice.announce(step.announcement.copy(id = "${step.announcement.id}-$run"), null),
                    )

                    is ScenarioStep.ForceAnnounce -> line(
                        "→ " + VoltNavVoice.labForce(step.announcement.copy(id = "${step.announcement.id}-$run")),
                    )

                    is ScenarioStep.Recalculation -> VoltNavVoice.labRecalculation()
                }
            }, step.atMs)
        }
        handler.postDelayed({ if (run == scenarioRun) stopScenario() }, VoiceScenario.DURATION_MS)
    }

    private fun stopScenario() {
        scenarioRun++
        handler.removeCallbacksAndMessages(null)
        VoltNavVoice.observer = null
        VoltNavVoice.labRecalculation() // clears whatever is still queued or said
        scenarioButton.setText(R.string.volt_voice_lab_scenario)
        line(getString(R.string.volt_voice_lab_scenario_done))
    }

    private fun line(text: String) {
        output.append("\n+${SystemClock.elapsedRealtime() - scenarioStartedAt} ms  $text")
    }

    private fun setRate(value: Float) {
        rate = value
        rateLabel.text = getString(R.string.volt_voice_lab_rate, (value * 100).roundToInt())
    }

    /** Starts [engine] (null = system default). The session falls back by itself after its init timeout. */
    private fun connect(engine: String?) {
        session?.close()
        setControlsEnabled(false)
        session = TtsEngineSession(this, engine, this)
    }

    override fun onReady(session: TtsEngineSession) {
        if (session !== this.session) return
        session.tts.setAudioAttributes(NavAudioFocus.ATTRIBUTES)
        fillEngines(session)
        val french = fillVoices(session)
        val name = session.enginePackage ?: session.actualEngine
        output.text = getString(R.string.volt_voice_lab_ready, name, session.coldStartMs, french)
        setControlsEnabled(true)
        if (replayPreviewOnReady) {
            replayPreviewOnReady = false
            preview()
        }
    }

    override fun onInitFailed(session: TtsEngineSession) {
        if (session !== this.session) return
        fallBack(session.enginePackage)
    }

    private fun fallBack(failed: String?) {
        output.text = getString(R.string.volt_voice_lab_fallback, failed ?: "default")
        if (failed != null) {
            connect(null)
        } else {
            setControlsEnabled(false)
        }
    }

    private fun fillEngines(s: TtsEngineSession) {
        engines.setOnCheckedChangeListener(null)
        engines.removeAllViews()
        val current = s.enginePackage ?: s.actualEngine
        for (info in s.tts.engines) {
            val known = ExternalTtsEngines.byPackage(info.name)
            engines.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text = info.label + (known?.let { " (${it.license})" } ?: "")
                    tag = info.name
                    isChecked = info.name == current
                },
            )
        }
        engines.setOnCheckedChangeListener { group, id ->
            val pkg = group.findViewById<RadioButton>(id)?.tag as? String
            val now = session?.let { it.enginePackage ?: it.actualEngine }
            if (pkg != null && pkg != now && bench == null) connect(pkg)
        }
    }

    private fun fillVoices(s: TtsEngineSession): Int {
        voices.removeAllViews()
        val french = runCatching { s.tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == "fr" }
            .sortedWith(VOICE_ORDER)
        for (v in french) {
            voices.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text = voiceLabel(v)
                    tag = v
                },
            )
        }
        (voices.getChildAt(0) as? RadioButton)?.isChecked = true
        return french.size
    }

    private fun setControlsEnabled(enabled: Boolean) {
        for (group in listOf(engines, voices)) setEnabledDeep(group, enabled)
        rateBar.isEnabled = enabled
        previewButton.isEnabled = enabled
        benchButton.isEnabled = enabled || bench != null
    }

    private fun setEnabledDeep(v: View, enabled: Boolean) {
        v.isEnabled = enabled
        if (v is ViewGroup) for (i in 0 until v.childCount) setEnabledDeep(v.getChildAt(i), enabled)
    }

    private fun selectedVoice(): Voice? = voices.findViewById<RadioButton>(voices.checkedRadioButtonId)?.tag as? Voice

    private fun prepare(): TtsEngineSession? {
        val s = session?.takeIf { it.isReady } ?: return null
        selectedVoice()?.let { v -> runCatching { s.tts.voice = v } }
        s.tts.setSpeechRate(rate)
        return s
    }

    private fun preview() {
        val s = prepare() ?: return
        cancelSpeech()
        focus.request()
        val ok = s.speak(VoiceBenchCorpus.PREVIEW, PREVIEW_ID, Bundle(), PREVIEW_START_MS, PREVIEW_TOTAL_MS)
        if (!ok) onUtteranceFailed(PREVIEW_ID, SynthesisOutcome.REJECTED)
    }

    private fun cancelSpeech() {
        if (bench == null) session?.cancelAll()
        focus.abandon()
    }

    override fun onUtteranceDone(id: String) {
        if (id == PREVIEW_ID) focus.abandon() else benchEnded(id, SynthesisOutcome.OK)
    }

    override fun onUtteranceFailed(id: String, outcome: SynthesisOutcome) {
        if (id != PREVIEW_ID) {
            benchEnded(id, outcome)
            return
        }
        focus.abandon()
        val engine = session?.enginePackage
        output.text = getString(R.string.volt_voice_lab_preview_failed, engine ?: "default", outcome.name)
        if (engine != null) {
            // Guaranteed fallback: the same preview with the system voice.
            replayPreviewOnReady = true
            connect(null)
        }
    }

    override fun onFirstAudio(id: String) {
        if (id == benchId(benchIndex) && benchFirstAudioAt < 0) benchFirstAudioAt = SystemClock.elapsedRealtime()
    }

    private fun startBench() {
        if (prepare() == null) return
        cancelSpeech()
        bench = mutableListOf()
        setControlsEnabled(false)
        benchButton.setText(R.string.volt_voice_lab_stop)
        output.setText(R.string.volt_voice_lab_running)
        benchIndex = -1
        nextPhrase()
    }

    private fun nextPhrase() {
        val samples = bench ?: return
        val s = session?.takeIf { it.isReady }
        benchIndex++
        if (s == null || benchIndex >= VoiceBenchCorpus.PHRASES.size) {
            report(samples)
            return
        }
        val file = File(dir, "p$benchIndex.wav").apply { delete() }
        benchStartedAt = SystemClock.elapsedRealtime()
        benchFirstAudioAt = -1
        val text = VoiceBenchCorpus.PHRASES[benchIndex]
        if (!s.synthesizeToFile(text, file, benchId(benchIndex), BENCH_TIMEOUT_MS)) {
            samples += SynthesisSample(benchIndex, SynthesisOutcome.REJECTED)
            output.post { nextPhrase() }
        }
    }

    private fun benchEnded(id: String, outcome: SynthesisOutcome) {
        val samples = bench ?: return
        if (id != benchId(benchIndex)) return // late callback of a stopped measure
        val total = SystemClock.elapsedRealtime() - benchStartedAt
        val first = if (benchFirstAudioAt < 0) -1 else benchFirstAudioAt - benchStartedAt
        val audio = if (outcome == SynthesisOutcome.OK) wavSeconds(File(dir, "p$benchIndex.wav")) else -1.0
        samples += SynthesisSample(benchIndex, outcome, total, first, audio)
        nextPhrase()
    }

    private fun stopBench(message: String) {
        bench = null
        session?.cancelAll()
        benchButton.setText(R.string.volt_voice_lab_bench)
        setControlsEnabled(session?.isReady == true)
        output.text = message
    }

    private fun report(samples: List<SynthesisSample>) {
        val s = session
        val engine = s?.enginePackage ?: s?.actualEngine
        val voice = selectedVoice()?.name
        val cold = s?.coldStartMs ?: -1
        File(
            dir,
            "bench-${System.currentTimeMillis()}.csv",
        ).writeText(BenchSummary.csv(engine, voice, rate, cold, samples))
        val sum = BenchSummary.of(samples)
        stopBench(
            getString(R.string.volt_voice_lab_outcomes, sum.ok, sum.errors, sum.timeouts, sum.rejected) + "\n" +
                getString(
                    R.string.volt_voice_lab_result,
                    engine,
                    voice ?: "-",
                    cold,
                    sum.warmUpMs ?: -1,
                    sum.latency.p50 ?: -1,
                    sum.latency.p95 ?: -1,
                    sum.latency.p99 ?: -1,
                    sum.firstAudio.p50 ?: -1,
                    sum.medianRtf ?: -1.0,
                    dir.absolutePath,
                ),
        )
    }

    /** Duration of a PCM WAV file, -1 if unreadable. */
    private fun wavSeconds(f: File): Double = runCatching {
        RandomAccessFile(f, "r").use { r ->
            val h = ByteArray(HEADER)
            r.readFully(h)
            fun le(o: Int, n: Int) =
                (0 until n).fold(0L) { acc, k -> acc or ((h[o + k].toLong() and 0xFF) shl (8 * k)) }
            val byteRate = le(28, 4)
            if (byteRate <= 0) -1.0 else (r.length() - HEADER) / byteRate.toDouble()
        }
    }.getOrDefault(-1.0)

    private companion object {
        const val PREVIEW_ID = "volt-preview"
        const val PREVIEW_START_MS = 5_000L
        const val PREVIEW_TOTAL_MS = 20_000L
        const val BENCH_TIMEOUT_MS = 15_000L
        const val HEADER = 44

        fun benchId(i: Int) = "volt-bench-$i"
    }
}
