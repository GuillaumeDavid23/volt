package fr.hexoria.volt.app

import android.app.Application
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltNotificationAskTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun aRefusalIsKept() {
        assertTrue(VoltNotificationAsk.allowed(context))
        VoltNotificationAsk.onAnswer(context, granted = false)
        assertFalse(VoltNotificationAsk.allowed(context))
        VoltNotificationAsk.onAnswer(context, granted = true)
        assertTrue(VoltNotificationAsk.allowed(context))
    }
}
