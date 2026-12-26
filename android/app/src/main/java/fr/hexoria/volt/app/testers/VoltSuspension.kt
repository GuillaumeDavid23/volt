package fr.hexoria.volt.app.testers

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.ev.testers.Suspension
import fr.hexoria.volt.ev.testers.TesterReply
import java.text.DateFormat
import java.util.Date

/** Tells a suspended person why, and lets them contest. The navigation does not know about any of this. */
internal object VoltSuspension {
    private const val CHANNEL_ID = "volt_account"
    private const val NOTIFICATION_ID = 0x5C01
    private const val MAX_APPEAL = 2000
    private const val ENDED = "ended"

    /** One notification for the suspension, one for each answer; the card stays in the testers screen. */
    fun tell(context: Context, s: Suspension?) {
        val store = TesterStore(context)
        val news = s?.let { "${it.sinceMs} ${it.answer.orEmpty()}" }.orEmpty()
        if (news == store.suspensionTold) return
        store.suspensionTold = news
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (s == null) return nm.cancel(NOTIFICATION_ID)
        val title = if (s.answer == null) R.string.volt_suspended_title else R.string.volt_suspended_answered
        notify(context, nm, title, R.string.volt_suspended_open, VoltTesterActivity.intent(context))
    }

    /** The server no longer knows the access of this phone: said once, taken back by a new access ([tell]). */
    fun tellEnded(context: Context) {
        TesterStore(context).suspensionTold = ENDED
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val open = if (wasTester(context)) VoltTesterActivity.intent(context) else VoltProfileActivity.intent(context)
        val title = endedTitle(context)
        notify(context, nm, title, R.string.volt_access_ended_text, open)
        // Notifications refused: said on the screen in use, and the settings keep saying it.
        if (!nm.areNotificationsEnabled()) {
            Handler(Looper.getMainLooper()).post { Toast.makeText(context, title, Toast.LENGTH_LONG).show() }
        }
    }

    /** What ended: a tester's access, or only a profile. */
    fun endedTitle(context: Context): Int =
        if (wasTester(context)) R.string.volt_access_ended_tester else R.string.volt_access_ended_profile

    /** The row of the settings where the end of the access shows. */
    fun endedRow(context: Context): String = if (wasTester(context)) "volt_testers" else "volt_profile"

    private fun wasTester(context: Context) = TesterStore(context).user?.tester != false

    private fun notify(context: Context, nm: NotificationManager, title: Int, text: Int, screen: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = context.getString(R.string.volt_account_channel)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, name, NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            context,
            0,
            screen.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(app.organicmaps.branding.R.drawable.ic_volt_notification)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, n)
        } catch (@Suppress("SwallowedException") e: SecurityException) {
            // Notifications refused: the screens say it.
        }
    }

    fun fill(card: View, s: Suspension?, changed: () -> Unit) {
        card.isVisible = s != null
        if (s == null) return
        val ctx = card.context
        val since = DateFormat.getDateInstance(DateFormat.LONG).format(Date(s.sinceMs))
        card.findViewById<TextView>(R.id.volt_suspended_why).text =
            ctx.getString(R.string.volt_suspended_why, since, ctx.getString(reason(s.reason)), s.message)
        card.findViewById<TextView>(R.id.volt_suspended_appeal).run {
            isVisible = s.appeal != null
            val answer = s.answer ?: ctx.getString(R.string.volt_suspended_waiting)
            text = ctx.getString(R.string.volt_suspended_appeal, s.appeal.orEmpty(), answer)
        }
        card.findViewById<View>(R.id.volt_suspended_contest).run {
            isVisible = s.canAppeal
            setOnClickListener { contest(ctx, changed) }
        }
    }

    private fun reason(id: String) = when (id) {
        "fraud" -> R.string.volt_suspended_fraud
        "api_abuse" -> R.string.volt_suspended_api
        "attack" -> R.string.volt_suspended_attack
        else -> R.string.volt_suspended_terms
    }

    /** Written and not received by the server: found again in the next form. Never on the disk. */
    private var unsent = ""

    private fun contest(ctx: Context, changed: () -> Unit) {
        val view = LayoutInflater.from(ctx).inflate(R.layout.volt_dialog_appeal, null)
        val input = view.findViewById<TextView>(R.id.volt_appeal_text).apply {
            filters = arrayOf(InputFilter.LengthFilter(MAX_APPEAL))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            text = unsent
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.volt_suspended_contest)
            .setView(view)
            .setPositiveButton(R.string.volt_suspended_send) { _, _ ->
                send(ctx, input.text.toString().trim(), changed)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun send(ctx: Context, message: String, changed: () -> Unit) {
        if (message.isEmpty()) return
        val app = ctx.applicationContext
        unsent = message
        VoltTesters.background({ VoltTesters.appeal(app, message) }) { reply ->
            if (reply is TesterReply.Ok) unsent = ""
            val text = if (reply is TesterReply.Ok) R.string.volt_suspended_sent else VoltTesters.failure(app, reply)
            Toast.makeText(app, text, Toast.LENGTH_LONG).show()
            changed()
        }
    }
}
