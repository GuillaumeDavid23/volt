package fr.hexoria.volt.app.voice

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import app.organicmaps.R
import fr.hexoria.volt.ev.voice.AssistanceLevel
import fr.hexoria.volt.ev.voice.ExternalTtsEngines
import fr.hexoria.volt.ev.voice.InstalledEngine
import fr.hexoria.volt.ev.voice.NaturalVoiceRecommender
import fr.hexoria.volt.ev.voice.NavVoiceChoice
import fr.hexoria.volt.ev.voice.NavVoiceMode
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.VoiceBenchCorpus
import fr.hexoria.volt.ev.voice.VoiceSettings
import kotlin.math.roundToInt

/**
 * Settings > Voix de navigation: system voice, recommended natural voice, or advanced choice (engine, voice,
 * rate, assistance level), with detection of the installed engines, guided installation and an immediate
 * preview. The navigation switch is off by default; see [VoltNavVoice].
 */
class VoiceSettingsActivity : Activity() {
    private lateinit var choice: NavVoiceChoice
    private lateinit var status: TextView
    private lateinit var modes: RadioGroup
    private lateinit var naturalButton: RadioButton
    private lateinit var advanced: LinearLayout
    private lateinit var engineGroup: RadioGroup
    private lateinit var voiceGroup: RadioGroup
    private lateinit var install: LinearLayout
    private lateinit var focus: NavAudioFocus
    private var pad = 0

    private val engines = mutableListOf<InstalledEngine>()
    private val engineVoices = HashMap<String, List<Voice>>()
    private var probe: TtsEngineSession? = null
    private var probeQueue = ArrayDeque<Pair<String, String>>()
    private var previewSession: TtsEngineSession? = null

    // Engine whose store page was opened: checked again, and chosen, when the driver comes back.
    private var awaitingInstall: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.volt_voice_settings_title)
        pad = (16 * resources.displayMetrics.density).roundToInt()
        choice = VoltNavVoice.load(this)
        focus = NavAudioFocus(this) { previewSession?.cancelAll() }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        content.addView(text(getString(R.string.volt_voice_settings_intro)))
        content.addView(
            Switch(this).apply {
                setText(R.string.volt_voice_settings_in_navigation)
                isChecked = choice.inNavigation
                setOnCheckedChangeListener { _, on -> update(choice.copy(inNavigation = on)) }
            },
        )
        modes = RadioGroup(this)
        modes.addView(radio(getString(R.string.volt_voice_mode_system), NavVoiceMode.SYSTEM))
        naturalButton = radio(getString(R.string.volt_voice_mode_natural_searching), NavVoiceMode.NATURAL)
        modes.addView(naturalButton)
        modes.addView(radio(getString(R.string.volt_voice_mode_custom), NavVoiceMode.CUSTOM))
        content.addView(modes)
        advanced = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        engineGroup = RadioGroup(this)
        voiceGroup = RadioGroup(this)
        advanced.addView(text(getString(R.string.volt_voice_lab_engine)))
        advanced.addView(engineGroup)
        advanced.addView(text(getString(R.string.volt_voice_lab_voice)))
        advanced.addView(voiceGroup)
        addRate(advanced)
        addLevels(advanced)
        content.addView(advanced)
        content.addView(button(getString(R.string.volt_voice_lab_preview)) { preview() })
        status = text("")
        content.addView(status)
        install = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(install)
        content.addView(button(getString(R.string.volt_voice_settings_android_tts)) { openTtsSettings() })
        content.addView(
            button(getString(R.string.volt_voice_lab_title)) {
                startActivity(Intent(this, VoiceLabActivity::class.java))
            },
        )
        VoltNavVoice.lastTrip(this)?.let {
            content.addView(text(getString(R.string.volt_voice_settings_last_trip, it)))
        }
        setContentView(ScrollView(this).apply { addView(content) })
        modes.check(modes.findViewWithTag<RadioButton>(choice.mode).id)
        modes.setOnCheckedChangeListener { group, id ->
            onMode(group.findViewById<RadioButton>(id).tag as NavVoiceMode)
        }
        refreshVisibility()
        status.setText(R.string.volt_voice_settings_scanning)
        startProbe()
    }

    override fun onResume() {
        super.onResume()
        if (awaitingInstall != null && probe == null) startProbe()
    }

    override fun onStop() {
        previewSession?.cancelAll()
        focus.abandon()
        super.onStop()
    }

    override fun onDestroy() {
        probe?.close()
        previewSession?.close()
        focus.abandon()
        super.onDestroy()
    }

    private fun update(c: NavVoiceChoice) {
        choice = c
        VoltNavVoice.save(this, c)
        refreshVisibility()
    }

    private fun refreshVisibility() {
        advanced.visibility = if (choice.mode == NavVoiceMode.CUSTOM) View.VISIBLE else View.GONE
    }

    private fun onMode(mode: NavVoiceMode) {
        when (mode) {
            NavVoiceMode.SYSTEM -> update(choice.copy(mode = mode))

            NavVoiceMode.NATURAL -> {
                val best = NaturalVoiceRecommender.recommend(engines)
                if (best == null) {
                    val why = if (probe !=
                        null
                    ) {
                        R.string.volt_voice_settings_scanning
                    } else {
                        R.string.volt_voice_mode_natural_none
                    }
                    Toast.makeText(this, why, Toast.LENGTH_LONG).show()
                    modes.check(modes.findViewWithTag<RadioButton>(choice.mode).id)
                    return
                }
                update(
                    choice.copy(mode = mode, enginePackage = best.packageName, voiceName = bestVoice(best.packageName)),
                )
            }

            NavVoiceMode.CUSTOM -> update(choice.copy(mode = mode))
        }
    }

    // --- Engine detection: connect to each installed engine in turn and list its French voices.

    private fun startProbe() {
        probe?.close()
        engines.clear()
        engineVoices.clear()
        status.setText(R.string.volt_voice_settings_scanning)
        probe = TtsEngineSession(
            this,
            null,
            object : ProbeListener() {
                override fun onReady(session: TtsEngineSession) {
                    probeQueue = ArrayDeque(session.tts.engines.map { it.name to it.label })
                    session.close()
                    probeNext()
                }

                override fun onInitFailed(session: TtsEngineSession) = probeDone()
            },
        )
    }

    private fun probeNext() {
        val (pkg, label) = probeQueue.removeFirstOrNull() ?: return probeDone()
        status.text = getString(R.string.volt_voice_settings_scanning_engine, label)
        probe = TtsEngineSession(
            this,
            pkg,
            object : ProbeListener() {
                override fun onReady(session: TtsEngineSession) {
                    val french = runCatching { session.tts.voices.orEmpty() }.getOrDefault(emptySet())
                        .filter { it.locale.language == "fr" }
                        .sortedWith(compareBy<Voice> { it.isNetworkConnectionRequired }.thenByDescending { it.quality })
                    engineVoices[pkg] = french
                    engines += InstalledEngine(
                        pkg,
                        label,
                        french.count { !it.isNetworkConnectionRequired },
                        french.count { it.isNetworkConnectionRequired },
                    )
                    session.close()
                    probeNext()
                }

                override fun onInitFailed(session: TtsEngineSession) {
                    engines += InstalledEngine(pkg, label, 0, 0)
                    probeNext()
                }
            },
        )
    }

    private fun probeDone() {
        probe = null
        val best = NaturalVoiceRecommender.recommend(engines)
        naturalButton.text = if (best == null) {
            getString(R.string.volt_voice_mode_natural_none)
        } else {
            getString(R.string.volt_voice_mode_natural, best.label)
        }
        status.text = getString(R.string.volt_voice_settings_found, engines.size)
        fillEngines()
        fillInstall()
        awaitingInstall?.let { onInstallChecked(it) }
    }

    private fun onInstallChecked(pkg: String) {
        val engine = engines.firstOrNull { it.packageName == pkg } ?: return // not installed yet: check on next return
        awaitingInstall = null
        if (engine.offlineFrenchVoices == 0) {
            status.text = getString(R.string.volt_voice_settings_installed_no_voice, engine.label)
            return
        }
        if (choice.mode != NavVoiceMode.CUSTOM) {
            update(choice.copy(mode = NavVoiceMode.NATURAL, enginePackage = pkg, voiceName = bestVoice(pkg)))
            modes.check(modes.findViewWithTag<RadioButton>(NavVoiceMode.NATURAL).id)
            fillEngines()
        }
        status.text = getString(R.string.volt_voice_settings_installed_selected, engine.label)
    }

    private abstract class ProbeListener : TtsEngineSession.Listener {
        override fun onUtteranceDone(id: String) = Unit

        override fun onUtteranceFailed(id: String, outcome: SynthesisOutcome) = Unit
    }

    private fun bestVoice(pkg: String): String? =
        engineVoices[pkg]?.firstOrNull { !it.isNetworkConnectionRequired }?.name

    private fun fillEngines() {
        engineGroup.setOnCheckedChangeListener(null)
        engineGroup.removeAllViews()
        for (e in engines) {
            val license = ExternalTtsEngines.byPackage(e.packageName)?.license
            val label =
                getString(R.string.volt_voice_engine_line, e.label, e.offlineFrenchVoices, e.networkFrenchVoices) +
                    (license?.let { " · $it" } ?: "")
            engineGroup.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    text = label
                    tag = e.packageName
                    isChecked = e.packageName == choice.enginePackage
                },
            )
        }
        engineGroup.setOnCheckedChangeListener { group, id ->
            val pkg = group.findViewById<RadioButton>(id)?.tag as? String ?: return@setOnCheckedChangeListener
            update(choice.copy(enginePackage = pkg, voiceName = bestVoice(pkg)))
            fillVoices()
        }
        fillVoices()
    }

    private fun fillVoices() {
        voiceGroup.setOnCheckedChangeListener(null)
        voiceGroup.removeAllViews()
        val pkg = choice.enginePackage ?: return
        for (v in engineVoices[pkg].orEmpty()) {
            voiceGroup.addView(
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
                    tag = v.name
                    isChecked = v.name == choice.voiceName
                },
            )
        }
        if (voiceGroup.childCount == 0) {
            voiceGroup.addView(button(getString(R.string.volt_voice_settings_get_voices)) { installVoices(pkg) })
        }
        voiceGroup.setOnCheckedChangeListener { group, id ->
            val name = group.findViewById<RadioButton>(id)?.tag as? String
            update(choice.copy(voiceName = name))
        }
    }

    private fun addRate(parent: LinearLayout) {
        val label = text("")
        fun show(rate: Float) {
            label.text = getString(R.string.volt_voice_lab_rate, (rate * 100).roundToInt())
        }
        show(choice.rate)
        parent.addView(label)
        parent.addView(
            SeekBar(this).apply {
                max = ((VoiceSettings.MAX_RATE - VoiceSettings.MIN_RATE) * 100).roundToInt()
                progress = ((choice.rate - VoiceSettings.MIN_RATE) * 100).roundToInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) =
                        show(VoiceSettings.MIN_RATE + value / 100f)

                    override fun onStartTrackingTouch(bar: SeekBar) = Unit

                    override fun onStopTrackingTouch(bar: SeekBar) =
                        update(choice.copy(rate = VoiceSettings.MIN_RATE + bar.progress / 100f))
                })
            },
        )
    }

    private fun addLevels(parent: LinearLayout) {
        parent.addView(text(getString(R.string.volt_voice_level)))
        val group = RadioGroup(this)
        val labels = mapOf(
            AssistanceLevel.FULL to R.string.volt_voice_level_full,
            AssistanceLevel.ESSENTIAL to R.string.volt_voice_level_essential,
            AssistanceLevel.SILENT to R.string.volt_voice_level_silent,
        )
        for ((level, res) in labels) {
            group.addView(
                RadioButton(this).apply {
                    id = View.generateViewId()
                    setText(res)
                    tag = level
                    isChecked = level == choice.level
                },
            )
        }
        group.setOnCheckedChangeListener { g, id ->
            (g.findViewById<RadioButton>(id)?.tag as? AssistanceLevel)?.let { update(choice.copy(level = it)) }
        }
        parent.addView(group)
    }

    // --- Guided installation.

    private fun fillInstall() {
        install.removeAllViews()
        val missing = NaturalVoiceRecommender.missing(engines.map { it.packageName })
        if (missing.isEmpty()) return
        install.addView(text(getString(R.string.volt_voice_settings_install_intro)))
        for (e in missing) {
            val url = e.installUrl ?: continue
            install.addView(
                button(getString(R.string.volt_voice_settings_install, e.label, e.distribution)) {
                    awaitingInstall = e.packageName
                    openStore(e.packageName, url)
                },
            )
        }
    }

    /** Opens the app in the F-Droid client when there is one (one tap to install), else its web page. */
    private fun openStore(pkg: String, url: String) {
        if (url.startsWith(FDROID_WEB)) {
            val client = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).setPackage(FDROID_CLIENT)
            try {
                startActivity(client)
                return
            } catch (e: ActivityNotFoundException) {
                Log.i("VoltVoice", "No F-Droid client, opening the web page", e)
            }
        }
        tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun installVoices(pkg: String) =
        tryStart(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(pkg))

    private fun openTtsSettings() = tryStart(Intent("com.android.settings.TTS_SETTINGS"))

    private fun tryStart(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w("VoltVoice", "No activity for $intent", e)
            Toast.makeText(this, R.string.volt_voice_settings_no_app, Toast.LENGTH_LONG).show()
        }
    }

    // --- Preview with the voice navigation would use, falling back to the system voice like navigation does.

    private fun preview() {
        connectPreview(choice.engine, fallback = true)
    }

    private fun connectPreview(engine: String?, fallback: Boolean) {
        previewSession?.close()
        previewSession = TtsEngineSession(
            this,
            engine,
            object : TtsEngineSession.Listener {
                override fun onReady(session: TtsEngineSession) {
                    val t = session.tts
                    t.setAudioAttributes(NavAudioFocus.ATTRIBUTES)
                    t.setSpeechRate(if (engine == null) 1f else choice.rate)
                    val voice = choice.voice?.let { n ->
                        runCatching { t.voices.orEmpty() }.getOrNull()?.firstOrNull {
                            it.name ==
                                n
                        }
                    }
                    if (voice != null) t.voice = voice else t.setLanguage(java.util.Locale.FRANCE)
                    focus.request()
                    if (!session.speak(VoiceBenchCorpus.PREVIEW, PREVIEW_ID, Bundle(), START_MS, TOTAL_MS)) {
                        onUtteranceFailed(PREVIEW_ID, SynthesisOutcome.REJECTED)
                    }
                }

                override fun onInitFailed(session: TtsEngineSession) = failed(SynthesisOutcome.ERROR)

                override fun onUtteranceDone(id: String) = focus.abandon()

                override fun onUtteranceFailed(id: String, outcome: SynthesisOutcome) = failed(outcome)

                private fun failed(outcome: SynthesisOutcome) {
                    focus.abandon()
                    status.text = getString(R.string.volt_voice_lab_preview_failed, engine ?: "default", outcome.name)
                    if (fallback && engine != null) connectPreview(null, fallback = false)
                }
            },
        )
    }

    private fun text(s: String) = TextView(this).apply {
        text = s
        setPadding(0, pad / 2, 0, pad / 2)
    }

    private fun radio(label: String, mode: NavVoiceMode) = RadioButton(this).apply {
        id = View.generateViewId()
        text = label
        tag = mode
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private companion object {
        const val PREVIEW_ID = "volt-settings-preview"
        const val FDROID_WEB = "https://f-droid.org/"
        const val FDROID_CLIENT = "org.fdroid.fdroid"
        const val START_MS = 5_000L
        const val TOTAL_MS = 20_000L
    }
}
