package fr.hexoria.volt.app.voice.natural

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.organicmaps.R
import fr.hexoria.volt.app.voice.NavAudioFocus
import fr.hexoria.volt.app.voice.VoltNavVoice
import fr.hexoria.volt.ev.voice.BenchSummary
import fr.hexoria.volt.ev.voice.NavVoiceMode
import fr.hexoria.volt.ev.voice.SynthesisOutcome
import fr.hexoria.volt.ev.voice.SynthesisSample
import fr.hexoria.volt.ev.voice.VoiceBenchCorpus
import fr.hexoria.volt.ev.voice.natural.Fetcher
import fr.hexoria.volt.ev.voice.natural.InstallState
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * VoltNav Natural lab (docs/volt/reviews/GLOBAL_REVIEW_NATURAL.md): download or import the voice pack (size and
 * SHA-256 checked file by file), the experimental switch (off by default), an audible preview that reports when
 * the sound really started, and a synthesis bench (first chunk, total, real-time factor, P50/P95/P99).
 * Nothing is downloaded without a tap here; navigation keeps the system voice until the switch is on.
 */
@Suppress("DEPRECATION") // android.widget.Switch: the lab is a plain Activity without AppCompat theming.
class NaturalLabActivity :
    Activity(),
    NaturalEngine.Listener {
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var download: Button
    private lateinit var import: Button
    private lateinit var delete: Button
    private lateinit var preview: Button
    private lateinit var bench: Button
    private lateinit var useInNavigation: Switch
    private lateinit var focus: NavAudioFocus

    private var engine: NaturalEngine? = null
    private var installing: AtomicBoolean? = null
    private var previewAskedAt = 0L
    private var benchSamples: MutableList<SynthesisSample>? = null
    private val dir by lazy { File(getExternalFilesDir(null), "voice-bench").apply { mkdirs() } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(R.string.volt_natural_title)
        focus = NavAudioFocus(this) { engine?.cancelAll() }
        val pad = (16 * resources.displayMetrics.density).roundToInt()
        status = TextView(this)
        output = TextView(this).apply { setTextIsSelectable(true) }
        val mb = (NaturalVoice.pack.totalBytes / BYTES_PER_MB).toInt()
        download = button(getString(R.string.volt_natural_download, mb)) { toggleDownload(null) }
        import = button(getString(R.string.volt_natural_import)) { pickFiles() }
        delete = button(getString(R.string.volt_natural_delete)) { deletePack() }
        preview = button(getString(R.string.volt_voice_lab_preview)) { preview() }
        bench = button(getString(R.string.volt_natural_bench, VoiceBenchCorpus.PHRASES.size)) { startBench() }
        useInNavigation = Switch(this).apply {
            setText(R.string.volt_natural_use_in_navigation)
            isChecked = NaturalVoice.isEnabled(this@NaturalLabActivity)
            setOnCheckedChangeListener { _: CompoundButton, on: Boolean -> setUseInNavigation(on) }
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(TextView(this@NaturalLabActivity).apply { setText(R.string.volt_natural_intro) })
            addView(status)
            addView(download)
            addView(import)
            addView(useInNavigation)
            addView(preview)
            addView(bench)
            addView(delete)
            addView(output)
            addView(
                TextView(this@NaturalLabActivity).apply {
                    text = getString(R.string.volt_natural_credits, NaturalVoice.pack.attribution)
                },
            )
        }
        setContentView(ScrollView(this).apply { addView(content) })
        refresh()
    }

    override fun onStop() {
        benchSamples = null
        engine?.cancelAll()
        focus.abandon()
        super.onStop()
    }

    override fun onDestroy() {
        installing?.set(true)
        engine?.close()
        engine = null
        focus.abandon()
        super.onDestroy()
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
    }

    private fun installedDir(): File? = NaturalVoice.installedDir(this)

    private fun refresh() {
        val ready = installedDir() != null
        val busy = installing != null
        status.text = getString(
            when {
                !NaturalVoice.supported -> R.string.volt_natural_unsupported
                busy -> R.string.volt_natural_state_downloading
                ready -> R.string.volt_natural_state_ready
                else -> R.string.volt_natural_state_missing
            },
        )
        download.text = if (busy) {
            getString(R.string.volt_natural_cancel)
        } else {
            getString(R.string.volt_natural_download, (NaturalVoice.pack.totalBytes / BYTES_PER_MB).toInt())
        }
        refreshButtons(ready, busy)
    }

    private fun refreshButtons(ready: Boolean, busy: Boolean) {
        val supported = NaturalVoice.supported
        download.isEnabled = supported && (busy || !ready)
        import.isEnabled = supported && !busy && !ready
        delete.isEnabled = !busy && ready
        val engineIdle = engine.let { it == null || it.isReady }
        preview.isEnabled = ready && benchSamples == null && engineIdle
        bench.isEnabled = preview.isEnabled
        useInNavigation.isEnabled = ready || useInNavigation.isChecked
    }

    // --- Install: from the VoltNav release (HTTPS) or from files chosen on the phone; both checked by SHA-256.

    private fun toggleDownload(local: Map<String, Uri>?) {
        installing?.let {
            it.set(true)
            return
        }
        val cancel = AtomicBoolean(false)
        installing = cancel
        refresh()
        val installer = if (local == null) {
            NaturalVoice.installer(this)
        } else {
            NaturalVoice.installer(this, UriFetcher(local, NaturalVoice.httpFetcher))
        }
        Thread({
            installer.install(NaturalVoice.pack, { state -> runOnUiThread { showInstall(state) } }, { cancel.get() })
            runOnUiThread {
                installing = null
                refresh()
            }
        }, "voltnav-natural-install").start()
    }

    private fun showInstall(state: InstallState) {
        output.text = when (state) {
            is InstallState.Downloading -> getString(
                R.string.volt_natural_progress,
                (state.doneBytes / BYTES_PER_MB).toInt(),
                (state.totalBytes / BYTES_PER_MB).toInt(),
            )

            is InstallState.Failed -> getString(R.string.volt_natural_failed, state.reason)

            InstallState.Ready -> getString(R.string.volt_natural_installed)

            InstallState.NotInstalled -> ""
        }
    }

    private fun pickFiles() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        startActivityForResult(intent, PICK_FILES)
    }

    @Deprecated("Activity result API needs AndroidX; this lab is a plain Activity.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_FILES || resultCode != RESULT_OK || data == null) return
        val uris = buildList {
            data.data?.let { add(it) }
            val clip = data.clipData
            if (clip != null) for (i in 0 until clip.itemCount) add(clip.getItemAt(i).uri)
        }
        val byName = uris.mapNotNull { uri -> displayName(uri)?.let { it to uri } }.toMap()
        // Files not chosen (tokenizer, voice) come from their public source; every file is checked the same way.
        toggleDownload(byName)
    }

    private fun displayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    /** Copies chosen files by name; any other file goes to [fallback]. */
    private inner class UriFetcher(private val files: Map<String, Uri>, private val fallback: Fetcher) : Fetcher {
        override fun fetch(url: String, dest: File, progress: (Long) -> Unit, isCancelled: () -> Boolean) {
            val uri = files[url.substringAfterLast('/')] ?: return fallback.fetch(url, dest, progress, isCancelled)
            val input = contentResolver.openInputStream(uri) ?: throw IOException("cannot read $uri")
            input.use { src ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(BUFFER)
                    var total = 0L
                    while (!isCancelled()) {
                        val n = src.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        total += n
                        progress(total)
                    }
                }
            }
        }
    }

    private fun deletePack() {
        setUseInNavigation(false)
        useInNavigation.isChecked = false
        engine?.close()
        engine = null
        NaturalVoice.installer(this).delete(NaturalVoice.pack)
        output.setText(R.string.volt_natural_deleted)
        refresh()
    }

    // --- Experimental switch: the navigation voice becomes VoltNav Natural, with the system voice as fallback.

    private fun setUseInNavigation(on: Boolean) {
        val enabled = on && installedDir() != null && NaturalVoice.supported
        if (on && !enabled) useInNavigation.isChecked = false
        NaturalVoice.setEnabled(this, enabled)
        val choice = VoltNavVoice.load(this)
        val updated = when {
            enabled -> choice.copy(
                mode = NavVoiceMode.NATURAL,
                enginePackage = NaturalEngine.ENGINE_ID,
                voiceName = null,
            )

            choice.enginePackage == NaturalEngine.ENGINE_ID -> choice.copy(
                mode = NavVoiceMode.SYSTEM,
                enginePackage = null,
            )

            else -> choice
        }
        if (updated != choice) VoltNavVoice.save(this, updated)
        if (enabled && !choice.inNavigation) output.setText(R.string.volt_natural_needs_navigation_switch)
        refresh()
    }

    // --- Engine, preview and bench.

    private fun withEngine(action: (NaturalEngine) -> Unit) {
        val e = engine
        if (e != null) {
            if (e.isReady) action(e)
            return
        }
        val d = installedDir() ?: return
        output.setText(R.string.volt_natural_loading)
        pendingAction = action
        engine = NaturalEngine(d, NaturalVoice.pack, this)
        refresh()
    }

    private var pendingAction: ((NaturalEngine) -> Unit)? = null

    override fun onReady(engine: NaturalEngine) {
        if (engine !== this.engine) return
        output.text = getString(R.string.volt_natural_loaded, engine.coldStartMs)
        refresh()
        pendingAction?.invoke(engine)
        pendingAction = null
    }

    override fun onInitFailed(engine: NaturalEngine, reason: String) {
        if (engine !== this.engine) return
        engine.close()
        this.engine = null
        pendingAction = null
        output.text = getString(R.string.volt_natural_init_failed, reason)
        refresh()
    }

    private fun preview() = withEngine { e ->
        e.cancelAll()
        focus.request()
        previewAskedAt = SystemClock.elapsedRealtime()
        if (!e.speak(VoiceBenchCorpus.PREVIEW, PREVIEW_ID, 1f, PREVIEW_START_MS, PREVIEW_TOTAL_MS)) {
            onUtteranceFailed(PREVIEW_ID, SynthesisOutcome.REJECTED)
        }
    }

    override fun onUtteranceStart(id: String) {
        if (id == PREVIEW_ID) {
            output.text = getString(R.string.volt_natural_first_sound, SystemClock.elapsedRealtime() - previewAskedAt)
        }
    }

    override fun onFirstAudio(id: String) = Unit

    override fun onUtteranceDone(id: String) {
        if (id != PREVIEW_ID) return
        focus.abandon()
        val e = engine ?: return
        output.append(
            "\n" +
                getString(
                    R.string.volt_natural_preview_stats,
                    e.lastFirstChunkMs,
                    e.lastSynthesisMs,
                    e.lastAudioSeconds,
                ),
        )
    }

    override fun onUtteranceFailed(id: String, outcome: SynthesisOutcome) {
        if (id != PREVIEW_ID) return
        focus.abandon()
        output.text = getString(R.string.volt_natural_preview_failed, outcome.name)
    }

    private fun startBench() = withEngine { e ->
        e.cancelAll()
        benchSamples = mutableListOf()
        output.setText(R.string.volt_voice_lab_running)
        refresh()
        benchNext(e, 0)
    }

    private fun benchNext(e: NaturalEngine, index: Int) {
        val samples = benchSamples ?: return
        if (index >= VoiceBenchCorpus.PHRASES.size || engine !== e) {
            report(e, samples)
            return
        }
        e.measure(VoiceBenchCorpus.PHRASES[index]) { stats, audioSeconds ->
            if (benchSamples !== samples) return@measure
            samples += if (stats == null) {
                SynthesisSample(index, SynthesisOutcome.ERROR)
            } else {
                SynthesisSample(index, SynthesisOutcome.OK, stats.totalMs, stats.firstChunkMs, audioSeconds)
            }
            benchNext(e, index + 1)
        }
    }

    private fun report(e: NaturalEngine, samples: List<SynthesisSample>) {
        benchSamples = null
        val voice = NaturalEngine.VOICE_FILE.substringBefore('.')
        val csv = BenchSummary.csv(NaturalEngine.ENGINE_ID, voice, 1f, e.coldStartMs, samples)
        File(dir, "natural-bench-${System.currentTimeMillis()}.csv").writeText(csv)
        val sum = BenchSummary.of(samples)
        output.text = getString(R.string.volt_voice_lab_outcomes, sum.ok, sum.errors, sum.timeouts, sum.rejected) +
            "\n" + getString(
                R.string.volt_natural_bench_result,
                e.coldStartMs,
                sum.warmUpMs ?: -1,
                sum.firstAudio.p50 ?: -1,
                sum.firstAudio.p95 ?: -1,
                sum.firstAudio.p99 ?: -1,
                sum.latency.p50 ?: -1,
                sum.latency.p95 ?: -1,
                sum.latency.p99 ?: -1,
                sum.medianRtf ?: -1.0,
                dir.absolutePath,
            )
        refresh()
    }

    private companion object {
        const val PICK_FILES = 41
        const val PREVIEW_ID = "volt-natural-preview"
        const val PREVIEW_START_MS = 5_000L
        const val PREVIEW_TOTAL_MS = 20_000L
        const val BYTES_PER_MB = 1_000_000L
        const val BUFFER = 1 shl 16
    }
}
