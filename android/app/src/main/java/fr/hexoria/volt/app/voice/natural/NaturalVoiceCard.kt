package fr.hexoria.volt.app.voice.natural

import android.content.Intent
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import androidx.work.WorkInfo
import app.organicmaps.R
import fr.hexoria.volt.app.VoltDevTools
import fr.hexoria.volt.app.voice.VoltNavVoice

/**
 * The VoltNav Natural card of Settings › Navigation voice: download, update and delete the voice pack (in the
 * background, see [NaturalInstallWorker]) and the experimental switch, off by default. The system voice stays the
 * default: nothing is downloaded or switched on without a tap here. [onChoiceChanged] runs when the switch changed
 * the saved navigation voice, so the screen reloads it.
 */
class NaturalVoiceCard(private val fragment: Fragment, view: View, private val onChoiceChanged: () -> Unit) {
    private val status: TextView = view.findViewById(R.id.volt_natural_status)
    private val progress: ProgressBar = view.findViewById(R.id.volt_natural_progress)
    private val use: SwitchCompat = view.findViewById(R.id.volt_natural_use)
    private val action: Button = view.findViewById(R.id.volt_natural_action)
    private val delete: Button = view.findViewById(R.id.volt_natural_delete)
    private var work: WorkInfo? = null

    init {
        val ctx = fragment.requireContext()
        if (!NaturalVoice.supported) {
            view.findViewById<View>(R.id.volt_natural_card).visibility = View.GONE
        }
        view.findViewById<Button>(R.id.volt_voice_open_natural).apply {
            visibility = if (VoltDevTools.enabled) View.VISIBLE else View.GONE
            setOnClickListener { fragment.startActivity(Intent(ctx, NaturalLabActivity::class.java)) }
        }
        action.setOnClickListener {
            if (isRunning()) NaturalInstallWorker.cancel(ctx) else NaturalInstallWorker.start(ctx)
        }
        delete.setOnClickListener {
            NaturalVoice.deleteAll(ctx)
            onChoiceChanged()
            refresh()
        }
        NaturalInstallWorker.observe(ctx).observe(fragment.viewLifecycleOwner) { infos ->
            work = infos.lastOrNull()
            refresh()
        }
        refresh()
    }

    private fun isRunning() = work?.state?.isFinished == false

    /** Also called by the screen after any change of the navigation voice. */
    fun refresh() {
        val ctx = fragment.context ?: return
        val pack = NaturalVoice.packStatus(ctx)
        val running = isRunning()
        val ready = pack == NaturalVoice.PackStatus.READY
        status.text = statusText(pack, running)
        progress.visibility = if (running) View.VISIBLE else View.GONE
        action.visibility = if (ready && !running) View.GONE else View.VISIBLE
        action.text = actionText(pack, running)
        delete.visibility = if (pack == NaturalVoice.PackStatus.MISSING || running) View.GONE else View.VISIBLE
        val used = NaturalVoice.isEnabled(ctx) && VoltNavVoice.load(ctx).engine == NaturalEngine.ENGINE_ID
        use.setOnCheckedChangeListener(null)
        use.isChecked = used && ready
        use.isEnabled = ready && !running
        use.setOnCheckedChangeListener { _, on ->
            NaturalVoice.setUseInNavigation(ctx, on)
            onChoiceChanged()
            refresh()
        }
    }

    private fun statusText(pack: NaturalVoice.PackStatus, running: Boolean): String {
        val ctx = fragment.requireContext()
        val failed = work?.state == WorkInfo.State.FAILED && pack != NaturalVoice.PackStatus.READY
        return when {
            running -> runningText()

            failed -> ctx.getString(
                R.string.volt_natural_failed,
                work?.outputData?.getString(NaturalInstallWorker.REASON) ?: "-",
            )

            pack == NaturalVoice.PackStatus.READY ->
                ctx.getString(
                    R.string.volt_natural_status_ready,
                    (NaturalVoice.bytesOnDisk(ctx) / BYTES_PER_MB).toInt(),
                )

            pack == NaturalVoice.PackStatus.UPDATE_AVAILABLE -> ctx.getString(
                R.string.volt_natural_status_update,
                packMb(),
            )

            else -> ctx.getString(R.string.volt_natural_status_missing, packMb())
        }
    }

    private fun actionText(pack: NaturalVoice.PackStatus, running: Boolean): String {
        val ctx = fragment.requireContext()
        return when {
            running -> ctx.getString(R.string.volt_natural_cancel)
            pack == NaturalVoice.PackStatus.UPDATE_AVAILABLE -> ctx.getString(R.string.volt_natural_update, packMb())
            else -> ctx.getString(R.string.volt_natural_download, packMb())
        }
    }

    private fun packMb() = (NaturalVoice.pack.totalBytes / BYTES_PER_MB).toInt()

    private fun runningText(): String {
        val ctx = fragment.requireContext()
        val w = work ?: return ""
        val done = w.progress.getLong(NaturalInstallWorker.DONE, -1)
        val total = w.progress.getLong(NaturalInstallWorker.TOTAL, -1)
        if (w.state != WorkInfo.State.RUNNING || done < 0 || total <= 0) {
            progress.isIndeterminate = true
            val waiting = w.state != WorkInfo.State.RUNNING
            return ctx.getString(
                if (waiting) R.string.volt_natural_status_queued else R.string.volt_natural_state_downloading,
            )
        }
        progress.isIndeterminate = false
        progress.progress = (done * PROGRESS_MAX / total).toInt()
        return ctx.getString(
            R.string.volt_natural_progress,
            (done / BYTES_PER_MB).toInt(),
            (total / BYTES_PER_MB).toInt(),
        )
    }

    private companion object {
        const val BYTES_PER_MB = 1_000_000L
        const val PROGRESS_MAX = 1000L
    }
}
