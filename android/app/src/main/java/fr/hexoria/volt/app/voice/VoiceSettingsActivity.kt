package fr.hexoria.volt.app.voice

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import app.organicmaps.R
import fr.hexoria.volt.app.VoltDevTools
import fr.hexoria.volt.app.ui.VoltToolbarActivity
import fr.hexoria.volt.app.voice.natural.NaturalEngine
import fr.hexoria.volt.app.voice.natural.NaturalLabActivity
import fr.hexoria.volt.app.voice.natural.NaturalVoiceCard
import fr.hexoria.volt.ev.voice.AssistanceLevel
import fr.hexoria.volt.ev.voice.ExternalTtsEngines
import fr.hexoria.volt.ev.voice.InstalledEngine
import fr.hexoria.volt.ev.voice.NaturalVoiceRecommender
import fr.hexoria.volt.ev.voice.NavVoiceChoice
import fr.hexoria.volt.ev.voice.NavVoiceMode
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.VoiceAvailability
import fr.hexoria.volt.ev.voice.VoiceBenchCorpus
import fr.hexoria.volt.ev.voice.VoiceSettings
import kotlin.math.roundToInt

/** Settings > Voix de navigation (toolbar screen, like the other VoltNav settings screens). */
class VoiceSettingsActivity : VoltToolbarActivity() {
    override fun getFragmentClass(): Class<out Fragment> = VoiceSettingsFragment::class.java

    override fun getToolbarTitle(): Int = R.string.volt_voice_settings_title
}

/**
 * System voice, recommended natural voice, or advanced choice (engine, voice, rate, assistance level), with
 * detection of the installed engines, guided installation and an immediate preview. The navigation switch is
 * off by default; see [VoltNavVoice]. Layout: `volt_fragment_voice_settings.xml`.
 */
class VoiceSettingsFragment : Fragment() {
    private lateinit var choice: NavVoiceChoice
    private lateinit var status: TextView
    private lateinit var modes: RadioGroup
    private lateinit var naturalButton: RadioButton
    private lateinit var advanced: View
    private lateinit var engineGroup: RadioGroup
    private lateinit var voiceGroup: RadioGroup
    private lateinit var install: View
    private lateinit var installButtons: LinearLayout
    private lateinit var focus: NavAudioFocus
    private var naturalCard: NaturalVoiceCard? = null
    private val modeListener = RadioGroup.OnCheckedChangeListener { _, id ->
        onMode(MODE_IDS.entries.first { it.value == id }.key)
    }

    private val engines = mutableListOf<InstalledEngine>()
    private val engineVoices = HashMap<String, List<Voice>>()
    private var probe: TtsEngineSession? = null
    private var probeQueue = ArrayDeque<Pair<String, String>>()
    private var previewSession: TtsEngineSession? = null

    // Engine whose store page was opened: checked again, and chosen, when the driver comes back.
    private var awaitingInstall: String? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.volt_fragment_voice_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        choice = VoltNavVoice.load(ctx)
        focus = NavAudioFocus(ctx) { previewSession?.cancelAll() }
        status = view.findViewById(R.id.volt_voice_status)
        modes = view.findViewById(R.id.volt_voice_modes)
        naturalButton = view.findViewById(R.id.volt_voice_mode_natural)
        advanced = view.findViewById(R.id.volt_voice_advanced)
        engineGroup = view.findViewById(R.id.volt_voice_engines)
        voiceGroup = view.findViewById(R.id.volt_voice_voices)
        install = view.findViewById(R.id.volt_voice_install)
        installButtons = view.findViewById(R.id.volt_voice_install_buttons)

        val inNavigation = view.findViewById<SwitchCompat>(R.id.volt_voice_in_navigation)
        inNavigation.isChecked = choice.inNavigation
        inNavigation.setOnCheckedChangeListener { _, on ->
            update(choice.copy(inNavigation = on))
            naturalCard?.refresh()
        }
        modes.check(modeId(choice.mode))
        modes.setOnCheckedChangeListener(modeListener)
        bindRate(view)
        bindLevels(view)
        view.findViewById<Button>(R.id.volt_voice_preview).setOnClickListener { preview() }
        view.findViewById<Button>(R.id.volt_voice_android_tts).setOnClickListener {
            tryStart(Intent("com.android.settings.TTS_SETTINGS"))
        }
        view.findViewById<Button>(R.id.volt_voice_open_lab).apply {
            visibility = if (VoltDevTools.enabled) View.VISIBLE else View.GONE
            setOnClickListener { startActivity(Intent(ctx, VoiceLabActivity::class.java)) }
        }
        naturalCard = NaturalVoiceCard(this, view) {
            // The VoltNav Natural switch saved another navigation voice: reload it.
            choice = VoltNavVoice.load(ctx)
            inNavigation.isChecked = choice.inNavigation
            modes.setOnCheckedChangeListener(null)
            modes.check(modeId(choice.mode))
            modes.setOnCheckedChangeListener(modeListener)
            refreshVisibility()
        }
        VoltNavVoice.lastTrip(ctx)?.let {
            view.findViewById<TextView>(R.id.volt_voice_last_trip).apply {
                text = getString(R.string.volt_voice_settings_last_trip, it)
                visibility = View.VISIBLE
            }
        }
        refreshVisibility()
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

    override fun onDestroyView() {
        probe?.close()
        probe = null
        previewSession?.close()
        previewSession = null
        focus.abandon()
        super.onDestroyView()
    }

    private fun update(c: NavVoiceChoice) {
        choice = c
        VoltNavVoice.save(requireContext(), c)
        refreshVisibility()
        naturalCard?.refresh()
    }

    private fun refreshVisibility() {
        advanced.visibility = if (choice.mode == NavVoiceMode.CUSTOM) View.VISIBLE else View.GONE
    }

    private fun modeId(mode: NavVoiceMode) = MODE_IDS.getValue(mode)

    private fun onMode(mode: NavVoiceMode) {
        if (mode != NavVoiceMode.NATURAL) {
            update(choice.copy(mode = mode))
            return
        }
        val best = NaturalVoiceRecommender.recommend(engines)
        if (best == null) {
            val why = if (probe !=
                null
            ) {
                R.string.volt_voice_settings_scanning
            } else {
                R.string.volt_voice_mode_natural_none
            }
            Toast.makeText(requireContext(), why, Toast.LENGTH_LONG).show()
            modes.check(modeId(choice.mode))
            return
        }
        update(choice.copy(mode = mode, enginePackage = best.packageName, voiceName = bestVoice(best.packageName)))
    }

    // --- Engine detection: connect to each installed engine in turn and list its French voices.

    private fun startProbe() {
        probe?.close()
        engines.clear()
        engineVoices.clear()
        status.setText(R.string.volt_voice_settings_scanning)
        probe = TtsEngineSession(
            requireContext(),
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
        if (!isAdded) return
        val (pkg, label) = probeQueue.removeFirstOrNull() ?: return probeDone()
        status.text = getString(R.string.volt_voice_settings_scanning_engine, label)
        probe = TtsEngineSession(
            requireContext(),
            pkg,
            object : ProbeListener() {
                override fun onReady(session: TtsEngineSession) {
                    val french = runCatching { session.tts.voices.orEmpty() }.getOrDefault(emptySet())
                        .filter { it.locale.language == "fr" }
                        .sortedWith(VOICE_ORDER)
                    engineVoices[pkg] = french
                    engines += InstalledEngine(
                        pkg,
                        label,
                        french.count { it.availability == VoiceAvailability.OFFLINE },
                        french.count { it.availability != VoiceAvailability.OFFLINE },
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
        if (!isAdded) return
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
            modes.check(modeId(NavVoiceMode.NATURAL))
            fillEngines()
        }
        status.text = getString(R.string.volt_voice_settings_installed_selected, engine.label)
    }

    private abstract class ProbeListener : TtsEngineSession.Listener {
        override fun onUtteranceDone(id: String) = Unit

        override fun onUtteranceFailed(id: String, outcome: SynthesisOutcome) = Unit
    }

    private fun bestVoice(pkg: String): String? =
        engineVoices[pkg]?.firstOrNull { it.availability == VoiceAvailability.OFFLINE }?.name

    private fun fillEngines() {
        engineGroup.setOnCheckedChangeListener(null)
        engineGroup.removeAllViews()
        for (e in engines) {
            val license = ExternalTtsEngines.byPackage(e.packageName)?.license
            val label =
                getString(R.string.volt_voice_engine_line, e.label, e.offlineFrenchVoices, e.networkFrenchVoices) +
                    (license?.let { " · $it" } ?: "")
            engineGroup.addView(
                RadioButton(requireContext()).apply {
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
        val ctx = requireContext()
        for (v in engineVoices[pkg].orEmpty()) {
            voiceGroup.addView(
                RadioButton(ctx).apply {
                    id = View.generateViewId()
                    text = ctx.voiceLabel(v)
                    tag = v.name
                    isChecked = v.name == choice.voiceName
                },
            )
        }
        if (voiceGroup.childCount == 0) {
            voiceGroup.addView(
                Button(ctx).apply {
                    setText(R.string.volt_voice_settings_get_voices)
                    setOnClickListener {
                        tryStart(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).setPackage(pkg))
                    }
                },
            )
        }
        voiceGroup.setOnCheckedChangeListener { group, id ->
            val name = group.findViewById<RadioButton>(id)?.tag as? String
            update(choice.copy(voiceName = name))
        }
    }

    private fun bindRate(view: View) {
        val label = view.findViewById<TextView>(R.id.volt_voice_rate_label)
        fun show(rate: Float) {
            label.text = getString(R.string.volt_voice_lab_rate, (rate * 100).roundToInt())
        }
        show(choice.rate)
        view.findViewById<SeekBar>(R.id.volt_voice_rate).apply {
            max = ((VoiceSettings.MAX_RATE - VoiceSettings.MIN_RATE) * 100).roundToInt()
            progress = ((choice.rate - VoiceSettings.MIN_RATE) * 100).roundToInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) =
                    show(VoiceSettings.MIN_RATE + value / 100f)

                override fun onStartTrackingTouch(bar: SeekBar) = Unit

                override fun onStopTrackingTouch(bar: SeekBar) =
                    update(choice.copy(rate = VoiceSettings.MIN_RATE + bar.progress / 100f))
            })
        }
    }

    private fun bindLevels(view: View) {
        val group = view.findViewById<RadioGroup>(R.id.volt_voice_levels)
        group.check(LEVEL_IDS.getValue(choice.level))
        group.setOnCheckedChangeListener { _, id ->
            LEVEL_IDS.entries.firstOrNull { it.value == id }?.let { update(choice.copy(level = it.key)) }
        }
    }

    // --- Guided installation.

    private fun fillInstall() {
        installButtons.removeAllViews()
        val missing = NaturalVoiceRecommender.missing(engines.map { it.packageName })
        install.visibility = if (missing.isEmpty()) View.GONE else View.VISIBLE
        for (e in missing) {
            val url = e.installUrl ?: continue
            installButtons.addView(
                Button(requireContext()).apply {
                    text = getString(R.string.volt_voice_settings_install, e.label, e.distribution)
                    setOnClickListener {
                        awaitingInstall = e.packageName
                        openStore(e.packageName, url)
                    }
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
                Log.i(TAG, "No F-Droid client, opening the web page", e)
            }
        }
        tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun tryStart(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No activity for $intent", e)
            Toast.makeText(requireContext(), R.string.volt_voice_settings_no_app, Toast.LENGTH_LONG).show()
        }
    }

    // --- Preview with the voice navigation would use, falling back to the system voice like navigation does.

    private fun preview() {
        // The built-in voice is not an Android TTS engine: its preview lives in its own lab.
        if (choice.engine == NaturalEngine.ENGINE_ID) {
            startActivity(Intent(requireContext(), NaturalLabActivity::class.java))
            return
        }
        connectPreview(choice.engine, fallback = true)
    }

    private fun connectPreview(engine: String?, fallback: Boolean) {
        previewSession?.close()
        previewSession = TtsEngineSession(
            requireContext(),
            engine,
            object : TtsEngineSession.Listener {
                override fun onReady(session: TtsEngineSession) {
                    val t = session.tts
                    t.setAudioAttributes(NavAudioFocus.ATTRIBUTES)
                    t.setSpeechRate(if (engine == null) 1f else choice.rate)
                    val offline = runCatching { t.voices.orEmpty() }.getOrDefault(emptySet())
                        .filter { it.locale.language == "fr" && it.availability == VoiceAvailability.OFFLINE }
                    val voice = offline.firstOrNull { it.name == choice.voice } ?: offline.maxByOrNull { it.quality }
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
                    if (!isAdded) return
                    status.text = getString(R.string.volt_voice_lab_preview_failed, engine ?: "default", outcome.name)
                    if (fallback && engine != null) connectPreview(null, fallback = false)
                }
            },
        )
    }

    private companion object {
        const val TAG = "VoltVoice"
        const val PREVIEW_ID = "volt-settings-preview"
        const val START_MS = 5_000L
        const val TOTAL_MS = 20_000L
        const val FDROID_WEB = "https://f-droid.org/"
        const val FDROID_CLIENT = "org.fdroid.fdroid"
        val MODE_IDS = mapOf(
            NavVoiceMode.SYSTEM to R.id.volt_voice_mode_system,
            NavVoiceMode.NATURAL to R.id.volt_voice_mode_natural,
            NavVoiceMode.CUSTOM to R.id.volt_voice_mode_custom,
        )
        val LEVEL_IDS = mapOf(
            AssistanceLevel.FULL to R.id.volt_voice_level_full,
            AssistanceLevel.ESSENTIAL to R.id.volt_voice_level_essential,
            AssistanceLevel.SILENT to R.id.volt_voice_level_silent,
        )
    }
}
