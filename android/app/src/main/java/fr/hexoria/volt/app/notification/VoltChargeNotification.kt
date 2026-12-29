package fr.hexoria.volt.app.notification

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.organicmaps.R
import fr.hexoria.volt.app.VoltChargeActivity
import fr.hexoria.volt.app.VoltChargeStore
import fr.hexoria.volt.app.VoltLevelQuestions
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.trip.ChargeScreen
import java.util.Date

/**
 * The charge under way, in the notifications: the target, when it should be reached (Android counts down by itself, so
 * nothing runs in the background) and +5 / +10 min. One alert when the target should be reached. Both follow the saved
 * charge: they come back after a restart of the app or of the phone, and end with it. Levels are said to be estimated
 * unless the car was read.
 */
object VoltChargeNotification {
    internal const val ID = 0x0A1E31
    internal const val CHANNEL = "volt_charge"
    internal const val CHANNEL_DONE = "volt_charge_done"
    private const val DONE = "fr.hexoria.volt.CHARGE_DONE"
    private const val MORE = "fr.hexoria.volt.CHARGE_MORE"
    private const val RESUME = "fr.hexoria.volt.CHARGE_RESUME"
    private const val EXTRA_MINUTES = "minutes"
    private const val EXTRA_START = "start"
    private val CHOICES = listOf(5, 10)

    /** The charge started, changed or ended: called at each save, and when the app starts. */
    fun refresh(context: Context, nowMs: Long = System.currentTimeMillis(), alert: Boolean = false) {
        val ctx = context.applicationContext
        val session = VoltChargeStore.active(ctx)
        if (session == null || VoltLevelQuestions.leftAtMs(ctx, session) != null) {
            NotificationManagerCompat.from(ctx).cancel(ID)
            alarms(ctx).cancel(done(ctx, 0L))
            return
        }
        val shown = ChargeScreen.of(session, VoltVehicle.freshBattery(nowMs), nowMs)
        val readyMs = shown.departureMs
        if (readyMs != null) {
            alarms(ctx).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, readyMs, done(ctx, session.startMs))
        } else {
            alarms(ctx).cancel(done(ctx, 0L))
        }
        post(ctx, session, shown, readyMs, alert && readyMs == null)
    }

    private fun post(ctx: Context, session: ChargeSession, shown: ChargeScreen, readyMs: Long?, alert: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        createChannels(ctx)
        val time = DateFormat.getTimeFormat(ctx)
        val percent = if (shown.isEstimate) R.string.volt_resume_battery_about else R.string.volt_percent
        val level = ctx.getString(percent, shown.socPercent)
        val title = when {
            session.pausedMs != null -> ctx.getString(R.string.volt_charge_paused)
            readyMs == null -> ctx.getString(R.string.volt_charge_note_reached, shown.targetPercent)
            else -> ctx.getString(R.string.volt_charge_note_title, shown.targetPercent, time.format(Date(readyMs)))
        }
        val builder = NotificationCompat.Builder(ctx, if (alert) CHANNEL_DONE else CHANNEL)
            .setSmallIcon(app.organicmaps.branding.R.drawable.ic_volt_notification)
            .setColor(ContextCompat.getColor(ctx, R.color.volt_notification_accent))
            .setContentTitle(title)
            .setContentText(ctx.getString(R.string.volt_charge_note_text, level, time.format(Date())))
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(!alert)
            .setSilent(!alert)
            .setContentIntent(open(ctx))
        if (readyMs != null) builder.setWhen(readyMs).setUsesChronometer(true).setChronometerCountDown(true)
        if (session.pausedMs != null) {
            builder.addAction(0, ctx.getString(R.string.volt_charge_resume), resume(ctx, session))
        } else if (session.targetSoc < FULL) {
            for (minutes in CHOICES) {
                val label = ctx.getString(R.string.volt_charge_note_more, minutes)
                builder.addAction(0, label, more(ctx, session, minutes))
            }
        }
        NotificationManagerCompat.from(ctx).notify(ID, builder.build())
    }

    private fun open(ctx: Context) = PendingIntent.getActivity(
        ctx,
        0,
        VoltChargeActivity.intent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun done(ctx: Context, startMs: Long) =
        broadcast(ctx, 0, Intent(ctx, Receiver::class.java).setAction(DONE).putExtra(EXTRA_START, startMs))

    private fun more(ctx: Context, session: ChargeSession, minutes: Int) = broadcast(
        ctx,
        minutes,
        Intent(ctx, Receiver::class.java).setAction(MORE)
            .putExtra(EXTRA_START, session.startMs).putExtra(EXTRA_MINUTES, minutes),
    )

    private fun resume(ctx: Context, session: ChargeSession) = broadcast(
        ctx,
        0,
        Intent(ctx, Receiver::class.java).setAction(RESUME).putExtra(EXTRA_START, session.startMs),
    )

    private fun broadcast(ctx: Context, code: Int, intent: Intent) = PendingIntent.getBroadcast(
        ctx,
        code,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun alarms(ctx: Context) = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun createChannels(ctx: Context) {
        val manager = NotificationManagerCompat.from(ctx)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(ctx.getString(R.string.volt_charge_note_channel)).build(),
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_DONE, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(ctx.getString(R.string.volt_charge_note_channel_done)).build(),
        )
    }

    private const val FULL = 100.0

    /** The buttons, the end of the charge, and the phone starting again. */
    class Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = VoltChargeStore.active(context)
            // Another charge since: the button or the alarm is not about it.
            val same = session?.startMs == intent.getLongExtra(EXTRA_START, 0L)
            when (intent.action) {
                Intent.ACTION_BOOT_COMPLETED -> refresh(context)

                DONE -> if (same) refresh(context, alert = true)

                RESUME -> if (same) VoltChargeStore.pause(context, session, paused = false)

                MORE -> if (same) {
                    val now = System.currentTimeMillis()
                    val target = session.targetAfter(intent.getIntExtra(EXTRA_MINUTES, 0), now)
                    VoltChargeStore.changeTarget(context, session, target)
                }
            }
        }
    }
}
