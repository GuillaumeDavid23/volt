package fr.hexoria.volt.app.voice.natural

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.voice.natural.Fetcher
import fr.hexoria.volt.ev.voice.natural.InstallState
import fr.hexoria.volt.ev.voice.natural.NaturalInstaller
import fr.hexoria.volt.ev.voice.natural.NaturalPack
import fr.hexoria.volt.ev.voice.natural.NaturalPacks
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Where VoltNav Natural lives on the phone and whether it may be used. Two keys, both off by default: the pack
 * must be downloaded (from the voice lab, on the driver's request only) and the experimental switch must be on.
 * Without both, navigation keeps the system voice.
 */
object NaturalVoice {
    /** Experimental switch (voice lab), off by default. */
    const val KEY_ENABLED = "volt_voice_natural_experiment"

    val pack: NaturalPack = NaturalPacks.FRENCH_INT8

    val supported: Boolean get() = Build.VERSION.SDK_INT >= NaturalEngine.MIN_SDK

    // Not backed up: 120 MB that can be downloaded again.
    private fun root(context: Context) = File(context.noBackupFilesDir, "voltnav-natural")

    fun installer(context: Context, fetcher: Fetcher = HttpFetcher) = NaturalInstaller(root(context), fetcher)

    val httpFetcher: Fetcher get() = HttpFetcher

    fun isEnabled(context: Context): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) =
        PreferenceManager.getDefaultSharedPreferences(context).edit { putBoolean(KEY_ENABLED, enabled) }

    /** The installed pack directory, or null if the pack is missing or incomplete. */
    fun installedDir(context: Context): File? {
        val installer = installer(context)
        return if (installer.state(pack) == InstallState.Ready) installer.dir(pack) else null
    }

    /** Plain HTTPS download, no header beyond the defaults, no identifier sent. */
    private object HttpFetcher : Fetcher {
        private const val TIMEOUT_MS = 30_000
        private const val BUFFER = 1 shl 16

        override fun fetch(url: String, dest: File, progress: (Long) -> Unit, isCancelled: () -> Boolean) {
            require(url.startsWith("https://")) { "HTTPS only" }
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = TIMEOUT_MS
            c.readTimeout = TIMEOUT_MS
            c.instanceFollowRedirects = true
            try {
                if (c.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${c.responseCode} for $url")
                c.inputStream.use { input ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(BUFFER)
                        var total = 0L
                        while (!isCancelled()) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            total += n
                            progress(total)
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
        }
    }
}
