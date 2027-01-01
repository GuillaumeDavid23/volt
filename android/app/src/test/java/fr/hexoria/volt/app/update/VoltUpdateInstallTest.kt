package fr.hexoria.volt.app.update

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import app.organicmaps.MwmApplication
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.ev.update.UpdateRelease
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The private updates when the phone or the network says no. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltUpdateInstallTest {
    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val prefs get() = VoltUpdates.prefs(app)
    private val apk = ByteArray(1000) { it.toByte() }
    private val part get() = File(app.filesDir, "9.apk.part")
    private val real = UpdateServer.connection
    private val ranges = mutableListOf<String?>()

    @After
    fun stop() {
        UpdateServer.connection = real
    }

    private fun phone(installer: PackageInstaller): Context {
        val manager = mock(PackageManager::class.java)
        `when`(manager.packageInstaller).thenReturn(installer)
        return object : ContextWrapper(app) {
            override fun getPackageManager() = manager
        }
    }

    @Test
    fun aPhoneThatCannotStartTheInstallSaysSo() {
        val installer = mock(PackageInstaller::class.java)
        `when`(installer.createSession(any())).thenThrow(IOException("no space"))
        UpdateInstaller.install(phone(installer), part.apply { writeBytes(apk) })
        assertTrue(prefs.lastError!!.startsWith("install_"))
    }

    @Test
    fun anInstallThatStopsHalfwayLeavesNoCopy() {
        val installer = mock(PackageInstaller::class.java)
        `when`(installer.createSession(any())).thenReturn(7)
        `when`(installer.openSession(anyInt())).thenThrow(SecurityException("refused"))
        UpdateInstaller.install(phone(installer), part.apply { writeBytes(apk) })
        verify(installer).abandonSession(7)
        assertTrue(prefs.lastError!!.startsWith("install_"))
    }

    @Test
    fun sayingNoToAndroidIsNotAnError() {
        fun told(status: Int) = UpdateInstaller.StatusReceiver()
            .onReceive(app, Intent().putExtra(PackageInstaller.EXTRA_STATUS, status))
        told(PackageInstaller.STATUS_FAILURE_ABORTED)
        assertNull(prefs.lastError)
        told(PackageInstaller.STATUS_FAILURE_STORAGE)
        assertEquals("install_6", prefs.lastError)
    }

    private val release = UpdateRelease(
        9L, "9", "c", apk.size.toLong(), "", "https://volt.hexoria.fr/updates/v1/apk/9.apk", 23, emptyList(), 0L, "",
        emptyMap(), false,
    )

    /** Sends the file up to [end], then closes without an error. */
    private fun serve(end: Int = apk.size) {
        UpdateServer.connection = { url ->
            object : HttpURLConnection(URL(url)) {
                private val from
                    get() = getRequestProperty("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt() ?: 0

                override fun connect() = Unit

                override fun disconnect() = Unit

                override fun usingProxy() = false

                override fun getResponseCode(): Int {
                    ranges += getRequestProperty("Range")
                    return if (from >= apk.size) {
                        416
                    } else if (from > 0) {
                        HTTP_PARTIAL
                    } else {
                        HTTP_OK
                    }
                }

                override fun getInputStream() = ByteArrayInputStream(apk, from, end - from)
            }
        }
    }

    private fun download() = UpdateServer.download(prefs, release, part) { false }

    @Test
    fun aCutDownloadIsSaidAndGoesOn() {
        serve(end = 400)
        assertFalse(download())
        assertEquals(VoltUpdates.ERROR_NETWORK, prefs.lastError)
        serve()
        assertTrue(download())
        assertEquals(listOf(null, "bytes=400-"), ranges)
        assertArrayEquals(apk, part.readBytes())
    }

    @Test
    fun aFileAlreadyCompleteIsNotAskedFor() {
        serve()
        part.writeBytes(apk)
        assertTrue(download())
        assertEquals(emptyList<String?>(), ranges)
    }

    @Test
    fun theFilesOfAnInstalledVersionGo() {
        val dir = File(app.filesDir, "updates").apply { mkdirs() }
        val installed = VoltUpdates.installedVersionCode(app)
        val old = listOf("$installed.apk", "0.apk.part").map { File(dir, it).apply { writeText("x") } }
        val next = File(dir, "${installed + 1}.apk.part").apply { writeText("x") }
        VoltUpdates.dropInstalled(app)
        assertFalse(old.any { it.exists() })
        assertTrue(next.exists())
    }
}
