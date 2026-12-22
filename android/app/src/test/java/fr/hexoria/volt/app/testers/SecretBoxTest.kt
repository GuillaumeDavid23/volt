package fr.hexoria.volt.app.testers

import android.content.Context
import android.content.SharedPreferences
import app.organicmaps.MwmApplication
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.update.VoltUpdates
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class SecretBoxTest {
    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val sp: SharedPreferences get() = app.getSharedPreferences("volt_updates", Context.MODE_PRIVATE)
    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Before
    fun key() {
        val k = newKey()
        SecretBox.key = { k }
    }

    @After
    fun tearDown() = SecretBox.resetForTests()

    @Test
    fun theFilesOfTheAppNeverHoldTheAccess() {
        VoltUpdates.prefs(app).password = "secret-of-paul"
        TelemetryPrefs(app).deviceToken = "token-of-paul"
        assertEquals("secret-of-paul", VoltUpdates.prefs(app).password)
        assertEquals("token-of-paul", TelemetryPrefs(app).deviceToken)
        val stored = sp.all.values + app.getSharedPreferences("volt_test_telemetry", Context.MODE_PRIVATE).all.values
        assertFalse(stored.any { "paul" in it.toString() })
    }

    @Test
    fun anAccessStoredByAnOlderVersionIsKeptAndEncrypted() {
        sp.edit().putString("password", "old-clear").commit()
        assertEquals("old-clear", VoltUpdates.prefs(app).password)
        assertTrue(sp.getString("password", "")!!.startsWith("k1:"))
        assertEquals("old-clear", VoltUpdates.prefs(app).password)
    }

    @Test
    fun aLostKeyReadsAsNoAccessAndABrokenKeystoreKeepsWorking() {
        VoltUpdates.prefs(app).password = "x"
        val other = newKey()
        SecretBox.resetForTests()
        SecretBox.key = { other }
        assertEquals("", VoltUpdates.prefs(app).password)
        SecretBox.key = { null }
        VoltUpdates.prefs(app).password = "y"
        assertEquals("y", VoltUpdates.prefs(app).password)
        VoltUpdates.prefs(app).password = ""
        assertEquals("", VoltUpdates.prefs(app).password)
    }
}
