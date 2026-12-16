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
import fr.hexoria.volt.ev.alerts.AlertPriority
import fr.hexoria.volt.ev.alerts.DrivingAlert

/**
 * Posts driving alerts. One notification slot: a new alert replaces the previous one, so alerts never pile up.
 * Two channels so the driver can tune them in Android settings: urgent (heads-up, default sound) and information
 * (silent). Channels are created only when alerts are enabled, so they do not appear for nothing.
 */
object DrivingAlertNotifier {
    const val CHANNEL_URGENT = "volt_alerts_urgent"
    const val CHANNEL_INFO = "volt_alerts_info"
    private const val NOTIFICATION_ID = 0x0A1E27
    private const val INFO_TIMEOUT_MS = 2 * 60_000L
    private const val URGENT_TIMEOUT_MS = 10 * 60_000L

    fun post(context: Context, alert: DrivingAlert) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        createChannels(context)
        val info = alert.priority == AlertPriority.INFO
        val builder = NotificationCompat.Builder(context, if (info) CHANNEL_INFO else CHANNEL_URGENT)
            .setSmallIcon(app.organicmaps.branding.R.drawable.ic_volt_notification)
            .setColor(ContextCompat.getColor(context, R.color.volt_notification_accent))
            .setContentTitle(DrivingAlertText.title(context, alert))
            .setContentText(DrivingAlertText.text(context, alert))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(
                when (alert.priority) {
                    AlertPriority.CRITICAL -> NotificationCompat.PRIORITY_HIGH
                    AlertPriority.WARNING -> NotificationCompat.PRIORITY_DEFAULT
                    AlertPriority.INFO -> NotificationCompat.PRIORITY_LOW
                },
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(false)
            .setSilent(info)
            .setAutoCancel(true)
            .setTimeoutAfter(if (info) INFO_TIMEOUT_MS else URGENT_TIMEOUT_MS)
        NavigationService.getOpenAppPendingIntent()?.let { builder.setContentIntent(it) }
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
    }

    private fun createChannels(context: Context) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_URGENT, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.volt_alert_channel_urgent))
                .setDescription(context.getString(R.string.volt_alert_channel_urgent_desc))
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
    }
}
