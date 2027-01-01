package fr.hexoria.volt.app

import android.content.ComponentCallbacks2
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.location.LocationHelper
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.app.testers.VoltTesters
import fr.hexoria.volt.ev.testers.TesterClient
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Non-regression for the Alpha 2 crash at every start (bc0ad2c6): Application.onCreate called the native core
 * (speed camera mode) before the splash screen created it, and the core aborted on `CHECK(p)`.
 *
 * The native library is not loaded here, so any native call made by the start hooks throws
 * UnsatisfiedLinkError and fails this test, as it would have aborted on the phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltAppStartTest {
    /** The application as Application.onCreate leaves it before the core: its Java helpers exist, no native code. */
    open class NoCoreApplication : MwmApplication() {
        private val location = mock(LocationHelper::class.java)

        /** Not the real one, which loads the native library. No test may ask the server in service. */
        override fun onCreate() {
            VoltTesters.client = TesterClient("http://127.0.0.1:1") { it }
        }

        override fun getLocationHelper(): LocationHelper = location
    }

    @Before
    fun setUp() {
        VoltSmart.tellEngine = {}
    }

    @Test
    fun applicationStartHooksNeverCallTheNativeCore() {
        VoltAppStart.beforeCore(RuntimeEnvironment.getApplication())
    }

    /** The default agent of Android names the phone model to every server. */
    @Test
    fun theAppNeverNamesThePhoneToAServer() {
        VoltAppStart.beforeCore(RuntimeEnvironment.getApplication())
        assertTrue(System.getProperty("http.agent")!!.startsWith("VoltNav/"))
    }

    /** Android may report memory pressure before the splash screen created the core: nothing native is called. */
    @Test
    fun memoryPressureBeforeTheCoreNeverCallsIt() {
        val app = RuntimeEnvironment.getApplication()
        VoltAppStart.beforeCore(app)
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        // Registered once per process: called directly too, as the sandbox may keep an earlier application's hooks.
        VoltLifecycle.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
        assertFalse(VoltLifecycle.presence().navigating)
        // Android Auto opening and closing before the core: telemetry and OBD2 hooks only.
        VoltLifecycle.onCarSession(true)
        VoltLifecycle.onCarSession(false)
    }
}
