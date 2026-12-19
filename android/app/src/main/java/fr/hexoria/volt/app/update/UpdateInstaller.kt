package fr.hexoria.volt.app.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.organicmaps.sdk.routing.RoutingController
import java.io.File

/**
 * Installs a checked APK with a PackageInstaller session (UPDATES.md §6). Never while a trip is planned or guided: an
 * install kills the process. The first time, Android asks the tester to allow VoltNav to install apps and to confirm.
 */
object UpdateInstaller {
    private const val ACTION = "fr.hexoria.volt.UPDATE_INSTALL_STATUS"

    /** True while guidance or trip preparation runs: the install waits for the end of the trip. */
    fun busy(): Boolean {
        val routing = RoutingController.get()
        return routing.isNavigating || routing.isPlanning
    }

    fun canRequestInstalls(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Starts the install of [apk] (already checked by [VoltUpdates.verify]). The result comes to [StatusReceiver]. */
    fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) setRequestUpdateOwnership(true)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("voltnav.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val status = PendingIntent.getBroadcast(
                context,
                id,
                Intent(ACTION).setPackage(context.packageName).setClass(context, StatusReceiver::class.java),
                flags,
            )
            session.commit(status.intentSender)
        }
    }

    /** Shows Android's confirmation when needed; records failures for the settings screen. */
    class StatusReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }

                PackageInstaller.STATUS_SUCCESS -> VoltUpdates.prefs(context).clearOffer()

                else -> VoltUpdates.prefs(context).lastError = "install_$status"
            }
        }
    }
}
