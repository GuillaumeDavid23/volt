package fr.hexoria.volt.app.alerts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.organicmaps.R
import app.organicmaps.routing.NavigationService
import fr.hexoria.volt.ev.alerts.AlertKind
import fr.hexoria.volt.ev.alerts.AlertPriority
import fr.hexoria.volt.ev.alerts.DrivingAlert
import java.util.EnumMap

/**
 * Posts driving alerts. Three channels, one per [AlertPriority], so the driver can tune them in Android settings:
 * critical (heads-up with sound), warning (shown without sound, vibration nor heads-up) and information (silent).
 * One notification slot per priority: a new alert replaces the previous one of the same level only, so an
 * information never replaces a critical alert that is still relevant. An alert is withdrawn as soon as its condition
 * is over, at the end of the trip, or when alerts are turned off. Channels are created only when an alert is posted.
 * Main thread only.
 */
object DrivingAlertNotifier {
    const val CHANNEL_CRITICAL = "volt_alerts_critical"
    const val CHANNEL_WARNING = "volt_alerts_warning"
    const val CHANNEL_INFO = "volt_alerts_info"

    /** Channel of the first PR #10 build (critical and warning together), removed on first use. */
    private const val LEGACY_CHANNEL_URGENT = "volt_alerts_urgent"
    private const val ID_CRITICAL = 0x0A1E27
    private const val ID_WARNING = 0x0A1E28
    private const val ID_INFO = 0x0A1E29
    private const val INFO_TIMEOUT_MS = 2 * 60_000L
    private const val WARNING_TIMEOUT_MS = 10 * 60_000L
    private const val CRITICAL_TIMEOUT_MS = 30 * 60_000L

    /** What each slot currently shows, to withdraw it when its condition is over. */
    private val posted = EnumMap<AlertPriority, AlertKind>(AlertPriority::class.java)
    private var channelsReady = false

    fun post(context: Context, alert: DrivingAlert) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        createChannels(context)
        val priority = alert.priority
        val builder = NotificationCompat.Builder(context, channelOf(priority))
            .setSmallIcon(app.organicmaps.branding.R.drawable.ic_volt_notification)
            .setColor(ContextCompat.getColor(context, R.color.volt_notification_accent))
            .setContentTitle(DrivingAlertText.title(context, alert))
            .setContentText(DrivingAlertText.text(context, alert))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(
                when (priority) {
                    AlertPriority.CRITICAL -> NotificationCompat.PRIORITY_HIGH
                    AlertPriority.WARNING -> NotificationCompat.PRIORITY_DEFAULT
                    AlertPriority.INFO -> NotificationCompat.PRIORITY_LOW
                },
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSilent(priority != AlertPriority.CRITICAL)
            .setAutoCancel(true)
            .setTimeoutAfter(
                when (priority) {
                    AlertPriority.CRITICAL -> CRITICAL_TIMEOUT_MS
                    AlertPriority.WARNING -> WARNING_TIMEOUT_MS
                    AlertPriority.INFO -> INFO_TIMEOUT_MS
                },
            )
        NavigationService.getOpenAppPendingIntent()?.let { builder.setContentIntent(it) }
        NotificationManagerCompat.from(context).notify(idOf(priority), builder.build())
        posted[priority] = alert.kind
    }

    /** Withdraws the slots showing one of [kinds], whose condition is over. */
    fun withdraw(context: Context, kinds: Set<AlertKind>) {
        val over = posted.filterValues { it in kinds }.keys
        over.forEach { cancel(context, it) }
    }

    /** End of the trip: everything goes except the arrival notice, which is about the trip that just ended. */
    fun withdrawTrip(context: Context) {
        val stale = posted.filterValues { it != AlertKind.ARRIVED }.keys
        stale.forEach { cancel(context, it) }
    }

    fun withdrawAll(context: Context) {
        posted.keys.toList().forEach { cancel(context, it) }
    }

    private fun cancel(context: Context, priority: AlertPriority) {
        NotificationManagerCompat.from(context).cancel(idOf(priority))
        posted.remove(priority)
    }

    private fun idOf(priority: AlertPriority): Int = when (priority) {
        AlertPriority.CRITICAL -> ID_CRITICAL
        AlertPriority.WARNING -> ID_WARNING
        AlertPriority.INFO -> ID_INFO
    }

    private fun channelOf(priority: AlertPriority): String = when (priority) {
        AlertPriority.CRITICAL -> CHANNEL_CRITICAL
        AlertPriority.WARNING -> CHANNEL_WARNING
        AlertPriority.INFO -> CHANNEL_INFO
    }

    private fun createChannels(context: Context) {
        if (channelsReady) return
        val manager = NotificationManagerCompat.from(context)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_URGENT)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_CRITICAL, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.volt_alert_channel_critical))
                .setDescription(context.getString(R.string.volt_alert_channel_critical_desc))
                .setVibrationEnabled(false)
                .setLightsEnabled(false)
                .build(),
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_WARNING, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.volt_alert_channel_warning))
                .setDescription(context.getString(R.string.volt_alert_channel_warning_desc))
                .setSound(null, null)
                .setVibrationEnabled(false)
                .setLightsEnabled(false)
                .build(),
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_INFO, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.volt_alert_channel_info))
                .setDescription(context.getString(R.string.volt_alert_channel_info_desc))
                .build(),
        )
        channelsReady = true
    }
}
