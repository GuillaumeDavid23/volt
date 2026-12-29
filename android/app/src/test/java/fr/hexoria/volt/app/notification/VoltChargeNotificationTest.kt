package fr.hexoria.volt.app.notification

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltChargeStore
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The charge in the notifications: it follows the saved charge, with or without the app on screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltChargeNotificationTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val manager get() = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val alarms get() = shadowOf(app.getSystemService(Context.ALARM_SERVICE) as AlarmManager)
    private val shown: Notification? get() = shadowOf(manager).getNotification(VoltChargeNotification.ID)

    @Before
    fun clean() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PreferenceManager.getDefaultSharedPreferences(app).edit { clear() }
        VoltChargeStore.forgetCacheForTests()
    }

    /** The charge under way is kept in memory: the tests of other classes would find it. */
    @After
    fun end() = clean()

    private fun start(startedMinAgo: Int = 0): ChargeSession {
        val t0 = System.currentTimeMillis() - startedMinAgo * MIN
        val session = ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 100.0, ChargeStart(20.0, 2.0, t0), 60.0)
        VoltChargeStore.start(app, session)
        return session
    }

    private fun press(index: Int) {
        val sent = shadowOf(shown!!.actions[index].actionIntent).savedIntent
        VoltChargeNotification.Receiver().onReceive(app, sent)
    }

    @Test
    fun aChargeCountsDownToItsTargetAndGoesWithIt() {
        start()
        val note = shown!!
        assertTrue(note.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(note.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertTrue(note.extras.getCharSequence(Notification.EXTRA_TITLE)!!.contains("60"))
        assertEquals(2, note.actions.size)
        assertEquals("the alert comes at the time shown", note.`when`, alarms.scheduledAlarms.single().triggerAtMs)

        VoltChargeStore.end(app, null)
        assertNull(shown)
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test
    fun fiveMoreMinutesMoveTheTarget() {
        val session = start()
        val before = shown!!.`when`
        press(0)
        assertTrue(session.targetSoc > 60.0)
        val moved = shown!!.`when` - before
        assertTrue("about five minutes: $moved", moved in 4 * MIN..7 * MIN)
        VoltChargeStore.forgetCacheForTests()
        assertEquals(session.targetSoc, VoltChargeStore.active(app)!!.targetSoc, 0.0)
    }

    @Test
    fun aButtonOfAnEarlierChargeDoesNothing() {
        start(startedMinAgo = 5)
        val old = shadowOf(shown!!.actions[1].actionIntent).savedIntent.clone() as Intent
        VoltChargeStore.end(app, null)
        VoltChargeNotification.Receiver().onReceive(app, old)
        assertNull(shown)
        val next = start()
        VoltChargeNotification.Receiver().onReceive(app, old)
        assertEquals(60.0, next.targetSoc, 0.0)
    }

    @Test
    fun theTargetReachedIsSaidOnTheChannelThatRings() {
        start()
        val done = shadowOf(alarms.scheduledAlarms.single().operation).savedIntent
        VoltChargeNotification.Receiver().onReceive(app, done)
        assertEquals("not reached yet: still quiet", VoltChargeNotification.CHANNEL, shown!!.channelId)

        val long = start(startedMinAgo = 300)
        VoltChargeNotification.Receiver().onReceive(app, Intent(done).putExtra("start", long.startMs))
        assertEquals(VoltChargeNotification.CHANNEL_DONE, shown!!.channelId)
        assertEquals("one can still go on", 2, shown!!.actions.size)
    }

    @Test
    fun aPausedChargeRingsNothingAndGoesOnFromTheButton() {
        val session = start()
        VoltChargeStore.pause(app, session, paused = true)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertEquals(1, shown!!.actions.size)
        VoltChargeStore.forgetCacheForTests()
        assertNotNull(VoltChargeStore.active(app)!!.pausedMs)
        press(0)
        assertNull(VoltChargeStore.active(app)!!.pausedMs)
        assertEquals(2, shown!!.actions.size)
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    @Test
    fun theChargeIsBackAfterThePhoneRestarts() {
        start()
        manager.cancelAll()
        VoltChargeStore.forgetCacheForTests()
        VoltChargeNotification.Receiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNotNull(shown)
    }

    private companion object {
        const val MIN = 60_000L
    }
}
