package fr.hexoria.volt.app.testers

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import app.organicmaps.R
import fr.hexoria.volt.app.telemetry.TelemetryHttp
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.ev.testers.TesterReply
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Everything the servers hold about this user, in one file handed to the app they choose. */
object VoltDataExport {
    /** [file], or why there is none. */
    internal class Copy(val file: File?, val reply: TesterReply)

    /** [failed]: the access may have ended, the screen has to say it. Main thread. */
    fun share(fragment: Fragment, failed: () -> Unit) {
        val app = fragment.requireContext().applicationContext
        VoltTesters.background({ zip(app) }) { copy ->
            val zip = copy.file
            val a = fragment.activity ?: return@background
            if (zip == null) {
                Toast.makeText(a, VoltTesters.failure(app, copy.reply), Toast.LENGTH_LONG).show()
                failed()
                return@background
            }
            val uri = FileProvider.getUriForFile(a, a.packageName + ".provider", zip)
            val send = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            a.startActivity(Intent.createChooser(send, a.getString(R.string.volt_testers_export_done)))
        }
    }

    /** Both servers' records, or none: half of someone's data would look like all of it. */
    @Suppress("SwallowedException")
    internal fun zip(app: Context): Copy = try {
        val reply = VoltTesters.call(app) { login, key -> export(login, key) }
        val account = reply as? TesterReply.Ok
        val t = TelemetryPrefs(app)
        val zip = file(app)
        val complete = account != null && ZipOutputStream(zip.outputStream().buffered()).use { out ->
            out.putNextEntry(ZipEntry("programme.json"))
            out.write(account.text.toByteArray())
            out.closeEntry()
            out.putNextEntry(ZipEntry("telemetrie.ndjson"))
            t.deviceToken.isEmpty() || TelemetryHttp.export(t.serverUrl, t.deviceToken, out)
        }
        if (!complete) forget(app)
        Copy(zip.takeIf { complete }, if (account == null) reply else TesterReply.Unreachable)
    } catch (e: IOException) {
        forget(app)
        Copy(null, TesterReply.Unreachable)
    }

    private fun file(app: Context) = File(app.cacheDir, "voltnav-mes-donnees.zip")

    /** The copy goes with the data: nothing of the user stays on the phone after a deletion. */
    internal fun forget(app: Context) {
        file(app).delete()
    }
}
