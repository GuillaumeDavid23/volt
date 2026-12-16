package fr.hexoria.volt.app

import app.organicmaps.MwmApplication
import app.organicmaps.sdk.location.LocationHelper
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Non-regression for the crash at every start (Alpha 2 bc0ad2c6, and this branch before the fix):
 * Application.onCreate called the native core (speed camera mode) before the splash screen created it, and
 * the core aborted on `CHECK(p)`.
 *
 * The native library is not loaded here, so any native call made by the start hooks throws
 * UnsatisfiedLinkError and fails this test, as it would have aborted on the phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltAppStartTest {
    /** The application as Application.onCreate leaves it before the core: its Java helpers exist, no native code. */
    class NoCoreApplication : MwmApplication() {
        private val location = mock(LocationHelper::class.java)

        override fun onCreate() = Unit // the real one loads the native library

        override fun getLocationHelper(): LocationHelper = location
    }

    @Test
    fun applicationStartHooksNeverCallTheNativeCore() {
        VoltAppStart.beforeCore(RuntimeEnvironment.getApplication())
    }
}
