package fr.hexoria.volt.app.notification

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.os.ConfigurationCompat
import app.organicmaps.R
import app.organicmaps.routing.NavigationService
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingInfo
import app.organicmaps.sdk.sound.TtsPlayer
import app.organicmaps.sdk.util.Distance
import app.organicmaps.sdk.util.Graphics
import fr.hexoria.volt.app.VoltArrival
import fr.hexoria.volt.app.VoltEnRouteCharge
import fr.hexoria.volt.app.VoltEnRouteFuel
import fr.hexoria.volt.app.VoltGuidanceSignal
import fr.hexoria.volt.app.VoltMotorwayAreas
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.app.VoltStopAdder
import fr.hexoria.volt.app.alerts.DrivingAlertCenter
import fr.hexoria.volt.app.radar.SpeedAssistCenter
import fr.hexoria.volt.app.smart.VoltLiveRoutes
import fr.hexoria.volt.app.traffic.TrafficCenter
import fr.hexoria.volt.ev.nav.GuidanceSignal
import fr.hexoria.volt.ev.nav.NavDisplay
import fr.hexoria.volt.ev.notification.Maneuver
import fr.hexoria.volt.ev.notification.NavigationNotificationContent
import fr.hexoria.volt.ev.notification.NavigationNotificationFormatter
import fr.hexoria.volt.ev.notification.NavigationNotificationLabels
import fr.hexoria.volt.ev.notification.NavigationSnapshot
import fr.hexoria.volt.ev.notification.NotificationUpdateGate
import java.util.Date
import java.util.Locale

/**
 * VoltNav navigation notification, built with native Android templates only (no RemoteViews), so that:
 * - Android 16+ can promote it to a Live Update (status-bar chip, Samsung Now Bar) through ProgressStyle;
 * - older versions show a standard notification, BigTextStyle when expanded;
 * - Android Auto, Wear OS and the lock screen render it with their own system styles.
 *
 * Content rules live in [NavigationNotificationFormatter] (JVM-tested). See docs/volt/NOTIFICATIONS.md.
 */
class VoltNavigationNotification private constructor() : NavigationService.NotificationRenderer {
    private val gate = NotificationUpdateGate()
    private var lastTurnResId = 0
    private var lastTurnBitmap: Bitmap? = null

    override fun buildInitial(context: Context, carExtender: NotificationCompat.Extender?): Notification {
        val labels = AndroidLabels(context)
        // Alpha 4: the guidance is often already running (app reopened, service restarted): show it at once rather
        // than a bare « Navigation en cours » until the next location fix.
        val info = if (RoutingController.get().isNavigating) Framework.nativeGetRouteFollowingInfo() else null
        val content = info?.let { content(context, it) }
        val turnIcon = info?.let { turnIcon(context, it) }
        return build(context, content ?: NavigationNotificationFormatter.initial(labels), turnIcon, carExtender)
    }

    /** Driving alerts share this tick so they follow the same navigation lifecycle (no-op when disabled). */
    override fun onNavigationUpdate(context: Context, info: RoutingInfo) {
        if (VoltGuidanceSignal.of(info) != GuidanceSignal.LIVE) {
            // Off the route, what is left to drive is unknown: nothing about energy is judged on it.
            VoltStopAdder.tick(context.applicationContext, SystemClock.elapsedRealtime())
            return
        }
        DrivingAlertCenter.onNavigationUpdate(context, info)
        VoltEnRouteCharge.onNavigationUpdate(context, info)
        VoltEnRouteFuel.onNavigationUpdate(context, info)
        SpeedAssistCenter.onNavigationUpdate(context, info)
        TrafficCenter.onNavigationUpdate(context, info.totalTimeInSeconds)
        VoltMotorwayAreas.onNavigationUpdate(context, info)
        VoltLiveRoutes.onNavigationUpdate(context.applicationContext)
    }

    override fun buildUpdate(
        context: Context,
        info: RoutingInfo,
        carExtender: NotificationCompat.Extender?,
        force: Boolean,
    ): Notification? {
        val content = content(context, info)
        val voice = VoiceAction.current()
        // The voice state is part of what the user sees: include it so a toggle always refreshes.
        if (!gate.shouldPost(content to voice, content.title, SystemClock.elapsedRealtime(), force)) return null
        return build(context, content, turnIcon(context, info), carExtender, voice)
    }

    private fun content(context: Context, info: RoutingInfo): NavigationNotificationContent {
        val signal = VoltGuidanceSignal.of(info)
        val labels = AndroidLabels(context)
        if (signal == GuidanceSignal.LIVE) {
            return NavigationNotificationFormatter.format(info.toSnapshot(context), labels)
        }
        return NavigationNotificationFormatter.interrupted(
            VoltGuidanceSignal.title(context, signal),
            VoltGuidanceSignal.hint(context, signal, info),
        )
    }

    /** No arrow while there is no instruction to follow. */
    private fun turnIcon(context: Context, info: RoutingInfo): Bitmap? =
        if (VoltGuidanceSignal.of(info) != GuidanceSignal.LIVE) {
            null
        } else {
            turnBitmap(context, info.carDirection.getTurnRes(info.exitNum))
        }

    override fun onRouteFinished(context: Context) {
        DrivingAlertCenter.onRouteFinished(context)
        VoltArrival.onRouteFinished(context)
    }

    override fun reset() {
        DrivingAlertCenter.reset()
        SpeedAssistCenter.reset()
        TrafficCenter.reset()
        VoltMotorwayAreas.reset()
        VoltLiveRoutes.reset()
        gate.reset()
        lastTurnResId = 0
        lastTurnBitmap = null
    }

    private fun build(
        context: Context,
        content: NavigationNotificationContent,
        turnIcon: Bitmap?,
        carExtender: NotificationCompat.Extender?,
        voice: VoiceAction = VoiceAction.current(),
    ): Notification {
        val accent = ContextCompat.getColor(context, R.color.volt_nav_notif_accent)
        val builder = NotificationCompat.Builder(context, NavigationService.CHANNEL_ID)
            .setSmallIcon(app.organicmaps.branding.R.drawable.ic_volt_notification)
            .setColor(accent)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentTitle(content.title)
            .setContentText(content.text)
            .setSubText(content.summary)
            .setLargeIcon(turnIcon)

        NavigationService.getOpenAppPendingIntent()?.let { builder.setContentIntent(it) }
        addActions(context, builder, voice)
        applyStyle(context, builder, content, accent)
        carExtender?.let { builder.extend(it) }
        return builder.build()
    }

    private fun applyStyle(
        context: Context,
        builder: NotificationCompat.Builder,
        content: NavigationNotificationContent,
        accent: Int,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            // Live Update: needs ongoing, a title, no colorize, no custom views, channel above MIN.
            builder.setRequestPromotedOngoing(true)
            content.chip?.let { builder.setShortCriticalText(it) }
            val style = NotificationCompat.ProgressStyle()
                .setStyledByProgress(false)
                .setProgressTrackerIcon(
                    IconCompat.createWithResource(context, app.organicmaps.branding.R.drawable.ic_volt_notification),
                )
            val progress = content.progressPercent
            if (progress == null) {
                style.setProgressIndeterminate(true)
            } else {
                style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(PROGRESS_MAX).setColor(accent))
                style.setProgress(progress)
                content.progressPoints.forEach {
                    style.addProgressPoint(
                        NotificationCompat.ProgressStyle.Point(it).setColor(
                            ContextCompat.getColor(context, R.color.volt_nav_notif_stop),
                        ),
                    )
                }
            }
            builder.setStyle(style)
            // ProgressStyle has no big text: the expanded card shows the content text on several lines.
            if (content.details.isNotEmpty()) builder.setContentText(content.expandedText)
        } else {
            val expanded = content.expandedText
            if (expanded.isNotEmpty()) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            }
        }
    }

    private fun addActions(context: Context, builder: NotificationCompat.Builder, voice: VoiceAction) {
        NavigationService.getOpenAppPendingIntent()?.let {
            builder.addAction(
                R.drawable.ic_volt_notif_open,
                context.getString(R.string.volt_notif_action_open),
                it,
            )
        }
        if (voice != VoiceAction.UNAVAILABLE) {
            val on = voice == VoiceAction.ON
            builder.addAction(
                NotificationCompat.Action.Builder(
                    if (on) R.drawable.ic_volt_notif_voice_off else R.drawable.ic_volt_notif_voice_on,
                    context.getString(if (on) R.string.volt_notif_action_mute else R.string.volt_notif_action_unmute),
                    action(context, NavigationService.ACTION_TOGGLE_VOICE),
                ).setShowsUserInterface(false).build(),
            )
        }
        builder.addAction(
            NotificationCompat.Action.Builder(
                R.drawable.ic_volt_notif_stop,
                context.getString(R.string.volt_notif_action_stop),
                action(context, NavigationService.ACTION_STOP_NAVIGATION),
            ).setShowsUserInterface(false).build(),
        )
    }

    private fun action(context: Context, name: String): PendingIntent =
        NavigationService.getActionPendingIntent(context, name)

    private fun turnBitmap(context: Context, resId: Int): Bitmap? {
        if (resId != lastTurnResId || lastTurnBitmap == null) {
            val drawable = AppCompatResources.getDrawable(context, resId) ?: return null
            lastTurnBitmap = Graphics.drawableToBitmapWithTint(
                drawable,
                ContextCompat.getColor(context, R.color.volt_nav_notif_accent),
            )
            lastTurnResId = resId
        }
        return lastTurnBitmap
    }

    /** Voice button state; hidden when no voice is usable (no TTS engine or language). */
    private enum class VoiceAction {
        ON,
        OFF,
        UNAVAILABLE,
        ;

        companion object {
            fun current(): VoiceAction = when (TtsPlayer.getState()) {
                TtsPlayer.State.READY_ON -> ON
                TtsPlayer.State.READY_OFF -> OFF
                else -> UNAVAILABLE
            }
        }
    }

    private class AndroidLabels(private val context: Context) : NavigationNotificationLabels {
        override val navigating: String = context.getString(R.string.volt_notif_navigating)

        override fun maneuver(maneuver: Maneuver, roundaboutExit: Int): String? = when {
            maneuver in ROUNDABOUT && roundaboutExit > 0 ->
                context.getString(R.string.volt_notif_roundabout_exit, roundaboutExit)

            maneuver in ROUNDABOUT -> context.getString(R.string.volt_notif_roundabout)

            else -> MANEUVER_TEXT[maneuver]?.let(context::getString)
        }

        override fun arrival(clock: String): String = context.getString(R.string.volt_notif_arrival, clock)

        override fun duration(seconds: Int): String {
            val minutes = (seconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE
            return if (minutes < MINUTES_PER_HOUR) {
                context.getString(R.string.volt_notif_duration_min, minutes)
            } else {
                context.getString(
                    R.string.volt_notif_duration_h_min,
                    minutes / MINUTES_PER_HOUR,
                    minutes % MINUTES_PER_HOUR,
                )
            }
        }

        override fun clock(epochMs: Long): String = DateFormat.getTimeFormat(context).format(Date(epochMs))

        override fun onStreet(street: String): String = context.getString(R.string.volt_notif_on_street, street)

        override fun then(instruction: String, street: String?): String {
            // "Turn left" becomes "Then turn left".
            val locale = ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
            val lower = instruction.replaceFirstChar { it.lowercase(locale) }
            return if (street == null) {
                context.getString(R.string.volt_notif_then, lower)
            } else {
                context.getString(R.string.volt_notif_then_street, lower, street)
            }
        }
    }

    companion object {
        private const val PROGRESS_MAX = 100
        private const val SECONDS_PER_MINUTE = 60
        private const val MINUTES_PER_HOUR = 60

        private val ROUNDABOUT = setOf(
            Maneuver.ENTER_ROUNDABOUT,
            Maneuver.STAY_ON_ROUNDABOUT,
            Maneuver.LEAVE_ROUNDABOUT,
        )

        private val MANEUVER_TEXT = mapOf(
            Maneuver.STRAIGHT to R.string.volt_notif_straight,
            Maneuver.TURN_RIGHT to R.string.volt_notif_turn_right,
            Maneuver.SHARP_RIGHT to R.string.volt_notif_sharp_right,
            Maneuver.SLIGHT_RIGHT to R.string.volt_notif_slight_right,
            Maneuver.TURN_LEFT to R.string.volt_notif_turn_left,
            Maneuver.SHARP_LEFT to R.string.volt_notif_sharp_left,
            Maneuver.SLIGHT_LEFT to R.string.volt_notif_slight_left,
            Maneuver.U_TURN_LEFT to R.string.volt_notif_u_turn,
            Maneuver.U_TURN_RIGHT to R.string.volt_notif_u_turn,
            Maneuver.EXIT_LEFT to R.string.volt_notif_exit_left,
            Maneuver.EXIT_RIGHT to R.string.volt_notif_exit_right,
            Maneuver.ARRIVE to R.string.volt_notif_arrive,
        )

        /** Installs the renderer. Called once at app start. */
        @JvmStatic
        fun install() = NavigationService.setNotificationRenderer(VoltNavigationNotification())

        private fun Distance.formatted(context: Context): String? = if (isValid) toString(context) else null

        private fun RoutingInfo.toSnapshot(context: Context): NavigationSnapshot {
            val now = System.currentTimeMillis()
            // Same figures as the in-app panel: planned charging included, battery with its provenance.
            val summary = VoltNavTrip.summary(context, this, now)
            val panel = VoltNavTrip.panel(context, this)
            return baseSnapshot(context, now).copy(
                chargeSeconds = summary?.times?.chargeSeconds ?: 0,
                // Shortened like the panel's arrival cell, so the arrival time after it stays visible.
                destination = NavDisplay.shorten(VoltNavTrip.destinationName(), NavDisplay.DEST_MAX_CHARS),
                energyLines = panel?.let { VoltNavTrip.notificationLines(context, it) }.orEmpty(),
            )
        }

        private fun RoutingInfo.baseSnapshot(context: Context, now: Long) = NavigationSnapshot(
            distanceToManeuver = distToTurn.formatted(context),
            maneuver = Maneuver.fromCarDirection(carDirection.name),
            roundaboutExit = exitNum,
            nextStreet = nextStreet,
            currentStreet = currentStreet,
            // Same rule as the in-app panel: the core fills these only when the following turn is close.
            thenManeuver = if (hasNextNextTurn()) Maneuver.fromCarDirection(nextCarDirection.name) else Maneuver.NONE,
            thenStreet = nextNextStreet,
            remainingDistance = distToTarget.formatted(context),
            remainingSeconds = totalTimeInSeconds,
            completionPercent = completionPercent,
            nowMs = now,
        )
    }
}
