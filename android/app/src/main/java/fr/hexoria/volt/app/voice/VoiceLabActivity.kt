package fr.hexoria.volt.app.voice

import android.app.Activity
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import app.organicmaps.R
import fr.hexoria.volt.ev.voice.ExternalTtsEngines
import fr.hexoria.volt.ev.voice.LatencyStats
import fr.hexoria.volt.ev.voice.VoiceBenchCorpus
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.roundToInt

/**
 * Voice bench (docs/volt/VOICE.md, option E): drives any TTS engine installed on the phone through the
 * Android TextToSpeech API, so VoltNav embeds no engine. Lets the driver pick engine, voice and rate, hear a
 * preview with navigation audio attributes, and measure cold start and synthesis latency (P50/P95/P99).
 * Falls back to the system default engine if the chosen one fails to start. Not used by navigation yet.
 */
class VoiceLabActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var engines: RadioGroup
    private lateinit var voices: RadioGroup
    private lateinit var rateLabel: TextView
    private lateinit var output: TextView
    private var tts: TextToSpeech? = null
    private var enginePackage: String? = null
    private var coldStartMs = -1L
    private var rate = 1.0f
    private var benchRunning = false
    private val nav = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    // Typed Any so the field does not reference an API 26 class on older phones.
    private var focus: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.volt_voice_lab_title)
        val pad = (16 * resources.displayMetrics.density).roundToInt()
        engines = RadioGroup(this)
        voices = RadioGroup(this)
        rateLabel = TextView(this)
        output = TextView(this).apply { setTextIsSelectable(true) }
        val rateBar = SeekBar(this).apply {
            max = 50
            progress = 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) =
                    setRate(0.8f + value / 100f)

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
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
            addView(
                Button(this@VoiceLabActivity).apply {
                    setText(R.string.volt_voice_lab_preview)
                    setOnClickListener { preview() }
                },
            )
            addView(
                Button(this@VoiceLabActivity).apply {
                    setText(R.string.volt_voice_lab_bench)
                    setOnClickListener { bench() }
                },
            )
            addView(output)
        }
        setContentView(ScrollView(this).apply { addView(content) })
        setRate(1.0f)
        connect(null)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        abandonFocus()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun setRate(value: Float) {
        rate = value
        rateLabel.text = getString(R.string.volt_voice_lab_rate, (value * 100).roundToInt())
    }

    /** Starts [engine] (null = system default). Falls back to the default if it fails or hangs. */
    private fun connect(engine: String?) {
        tts?.shutdown()
        enginePackage = engine
        val started = SystemClock.elapsedRealtime()
        var settled = false
        lateinit var created: TextToSpeech
        val onInit = TextToSpeech.OnInitListener { status ->
            main.post {
                if (settled || tts !== created) return@post
                settled = true
                coldStartMs = SystemClock.elapsedRealtime() - started
                if (status == TextToSpeech.SUCCESS) onEngineReady() else fallBack(engine)
            }
        }
        created = if (engine == null) TextToSpeech(this, onInit) else TextToSpeech(this, onInit, engine)
        tts = created
        main.postDelayed({
            if (!settled && tts === created) {
                settled = true
                fallBack(engine)
            }
        }, INIT_TIMEOUT_MS)
    }

    private fun fallBack(failed: String?) {
        output.text = getString(R.string.volt_voice_lab_fallback, failed ?: "default")
        if (failed != null) connect(null)
    }

    private fun onEngineReady() {
        val t = tts ?: return
        t.setAudioAttributes(nav)
        t.setOnUtteranceProgressListener(progress)
        engines.setOnCheckedChangeListener(null)
        engines.removeAllViews()
        val current = enginePackage ?: t.defaultEngine
        for (info in t.engines) {
            val known = ExternalTtsEngines.byPackage(info.name)
            val label = info.label + (known?.let { " (${it.license})" } ?: "")
            engines.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text = label
                    tag = info.name
                    isChecked = info.name == current
                },
            )
        }
        engines.setOnCheckedChangeListener { group, id ->
            val pkg = group.findViewById<RadioButton>(id)?.tag as? String
            if (pkg != null && pkg != (enginePackage ?: tts?.defaultEngine)) connect(pkg)
        }
        voices.removeAllViews()
        val french = t.voices.orEmpty()
            .filter { it.locale.language == "fr" }
            .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality })
        for (v in french) {
            voices.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text =
                        if (v.isNetworkConnectionRequired) {
                            getString(
                                R.string.volt_voice_lab_network_voice,
                                v.name,
                            )
                        } else {
                            v.name
                        }
                    tag = v
                },
            )
        }
        (voices.getChildAt(0) as? RadioButton)?.isChecked = true
        output.text = getString(R.string.volt_voice_lab_ready, current, coldStartMs, french.size)
    }

    private fun selectedVoice(): Voice? = voices.findViewById<RadioButton>(voices.checkedRadioButtonId)?.tag as? Voice

    private fun prepare(): TextToSpeech? {
        val t = tts ?: return null
        selectedVoice()?.let { t.voice = it }
        t.setSpeechRate(rate)
        return t
    }

    private fun preview() {
        val t = prepare() ?: return
        requestFocus()
        t.speak(VoiceBenchCorpus.PREVIEW, TextToSpeech.QUEUE_FLUSH, Bundle(), PREVIEW_ID)
    }

    private fun audioManager() = getSystemService(AUDIO_SERVICE) as AudioManager

    private fun requestFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val request = AudioFocusRequest.Builder(
            AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
        ).setAudioAttributes(nav).build()
        focus = request
        audioManager().requestAudioFocus(request)
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        (focus as? AudioFocusRequest)?.let { audioManager().abandonAudioFocusRequest(it) }
        focus = null
    }

    // Synthesis to file, one phrase after the other, so latency is not hidden by queueing.
    private val dir by lazy { File(getExternalFilesDir(null), "voice-bench").apply { mkdirs() } }
    private val started = LongArray(VoiceBenchCorpus.PHRASES.size)
    private val firstAudio = LongArray(VoiceBenchCorpus.PHRASES.size)
    private val done = LongArray(VoiceBenchCorpus.PHRASES.size)

    private fun bench() {
        if (benchRunning) return
        benchRunning = true
        started.fill(-1)
        firstAudio.fill(-1)
        done.fill(-1)
        output.setText(R.string.volt_voice_lab_running)
        synthesize(0)
    }

    private fun synthesize(i: Int) {
        val t = prepare()
        if (t == null || i >= VoiceBenchCorpus.PHRASES.size) {
            report()
            return
        }
        started[i] = SystemClock.elapsedRealtime()
        val result = t.synthesizeToFile(VoiceBenchCorpus.PHRASES[i], Bundle(), File(dir, "p$i.wav"), "$BENCH_PREFIX$i")
        if (result != TextToSpeech.SUCCESS) synthesize(i + 1)
    }

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(id: String) = Unit

        override fun onAudioAvailable(id: String, audio: ByteArray) {
            val i = benchIndex(id) ?: return
            if (firstAudio[i] < 0) firstAudio[i] = SystemClock.elapsedRealtime()
        }

        override fun onDone(id: String) = finished(id)

        @Deprecated("Required override")
        override fun onError(id: String) = finished(id)

        override fun onError(id: String, errorCode: Int) = finished(id)

        private fun finished(id: String) {
            if (id == PREVIEW_ID) {
                main.post { abandonFocus() }
                return
            }
            val i = benchIndex(id) ?: return
            done[i] = SystemClock.elapsedRealtime()
            main.post { synthesize(i + 1) }
        }
    }

    private fun benchIndex(id: String) = id.removePrefix(BENCH_PREFIX).takeIf {
        id.startsWith(BENCH_PREFIX)
    }?.toIntOrNull()

    private fun report() {
        benchRunning = false
        val total = VoiceBenchCorpus.PHRASES.indices.map { if (done[it] < 0) -1 else done[it] - started[it] }
        val first = VoiceBenchCorpus.PHRASES.indices.map {
            if (firstAudio[it] <
                0
            ) {
                -1
            } else {
                firstAudio[it] - started[it]
            }
        }
        val audio = VoiceBenchCorpus.PHRASES.indices.map { wavSeconds(File(dir, "p$it.wav")) }
        val engine = enginePackage ?: tts?.defaultEngine
        val voice = selectedVoice()?.name
        val csv = buildString {
            appendLine("engine,voice,rate,cold_start_ms,phrase,synth_ms,first_audio_ms,audio_s")
            for (i in total.indices) {
                appendLine(
                    "$engine,$voice,$rate,$coldStartMs,$i,${total[i]},${first[i]},${audio[i]}",
                )
            }
        }
        File(dir, "bench-${System.currentTimeMillis()}.csv").writeText(csv)
        val s = LatencyStats.of(total.drop(1))
        val rtf = total.indices.filter {
            total[it] > 0 && audio[it] > 0
        }.map { total[it] / 1000.0 / audio[it] }.sorted()
        output.text = getString(
            R.string.volt_voice_lab_result,
            engine,
            voice ?: "-",
            coldStartMs,
            total.firstOrNull() ?: -1,
            s.p50 ?: -1,
            s.p95 ?: -1,
            s.p99 ?: -1,
            LatencyStats.of(first.drop(1)).p50 ?: -1,
            if (rtf.isEmpty()) -1.0 else rtf[rtf.size / 2],
            dir.absolutePath,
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
        const val INIT_TIMEOUT_MS = 10_000L
        const val PREVIEW_ID = "volt-preview"
        const val BENCH_PREFIX = "volt-bench-"
        const val HEADER = 44
    }
}
