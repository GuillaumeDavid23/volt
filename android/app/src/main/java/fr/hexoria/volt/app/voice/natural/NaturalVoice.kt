package fr.hexoria.volt.app.voice.natural

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.app.voice.VoltNavVoice
import fr.hexoria.volt.ev.voice.NavVoiceMode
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

    enum class PackStatus { MISSING, UPDATE_AVAILABLE, READY }

    /** READY: this app's pack is installed and checked. UPDATE_AVAILABLE: only an older version is on the phone. */
    fun packStatus(context: Context): PackStatus {
        val installer = installer(context)
        return when {
            installer.state(pack) == InstallState.Ready -> PackStatus.READY
            installer.others(pack).isNotEmpty() -> PackStatus.UPDATE_AVAILABLE
            else -> PackStatus.MISSING
        }
    }

    /** Android is about to close apps: loading the model (about 110 MB) would put the guidance itself at risk. */
    fun isMemoryShort(context: Context): Boolean {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(info) ?: return false
        return info.lowMemory
    }

    /** Whether the guidance is said by this voice: pack, choice and navigation switch all agree. */
    fun isUsed(context: Context): Boolean {
        val choice = VoltNavVoice.load(context)
        return isEnabled(context) && choice.inNavigation && choice.engine == NaturalEngine.ENGINE_ID
    }

    fun bytesOnDisk(context: Context): Long = installer(context).bytesOnDisk(pack)

    /**
     * The one switch of this voice. On (pack ready, Android 7+): the guidance is said by VoltNav Natural, the
     * system voice staying the fallback. Off: back to the system voice if VoltNav Natural was chosen.
     * Returns whether VoltNav Natural is now used.
     */
    fun setUseInNavigation(context: Context, on: Boolean): Boolean {
        val enabled = on && supported && installedDir(context) != null
        setEnabled(context, enabled)
        val choice = VoltNavVoice.load(context)
        val updated = when {
            enabled -> choice.copy(
                mode = NavVoiceMode.NATURAL,
                enginePackage = NaturalEngine.ENGINE_ID,
                voiceName = null,
                inNavigation = true,
            )

            choice.enginePackage == NaturalEngine.ENGINE_ID -> choice.copy(
                mode = NavVoiceMode.SYSTEM,
                enginePackage = null,
                inNavigation = false,
            )

            else -> choice
        }
        if (updated != choice) VoltNavVoice.save(context, updated)
        return enabled
    }

    /** Deletes every version of the pack; navigation goes back to the system voice. */
    fun deleteAll(context: Context) {
        setUseInNavigation(context, false)
        installer(context).delete(pack)
        installer(context).deleteOthers(pack)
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
