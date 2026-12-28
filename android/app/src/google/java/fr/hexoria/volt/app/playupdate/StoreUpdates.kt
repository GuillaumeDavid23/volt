package fr.hexoria.volt.app.playupdate

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

object StoreUpdates {
    private const val PLAY = "com.android.vending"

    /** Null for an APK installed by hand: Google Play would refuse to answer for it. */
    fun of(context: Context): StoreUpdate? {
        val installer =
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(context.packageName)
        return if (installer == PLAY) PlayUpdate(AppUpdateManagerFactory.create(context.applicationContext)) else null
    }
}

/** Play In-App Updates, flexible flow (https://developer.android.com/guide/playcore/in-app-updates). Main thread. */
internal class PlayUpdate(private val manager: AppUpdateManager) : StoreUpdate {
    /** Good for one flow only: asked again after. */
    private var info: AppUpdateInfo? = null
    private var tell: (StoreUpdate.Status) -> Unit = {}
    private val listener = InstallStateUpdatedListener { state ->
        // Read again rather than guessed from the state: a cancelled or failed download can be offered anew.
        if (state.installStatus() != InstallStatus.DOWNLOADING) ask() else tell(status(state.installStatus()))
    }
    private var listens = false

    override fun check(done: (StoreUpdate.Status) -> Unit) {
        tell = done
        ask()
    }

    private fun ask() {
        manager.appUpdateInfo
            .addOnSuccessListener {
                info = it
                tell(status(it.installStatus()))
            }
            .addOnFailureListener {
                Log.w(TAG, "Google Play does not answer: ${it.message}")
                tell(StoreUpdate.Status(StoreUpdate.State.UNKNOWN))
            }
    }

    private fun status(install: Int): StoreUpdate.Status {
        val i = info ?: return StoreUpdate.Status(StoreUpdate.State.UNKNOWN)
        val state = when {
            install == InstallStatus.DOWNLOADED -> StoreUpdate.State.READY

            install == InstallStatus.PENDING || install == InstallStatus.DOWNLOADING -> StoreUpdate.State.DOWNLOADING

            i.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                i.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> StoreUpdate.State.AVAILABLE

            else -> StoreUpdate.State.UP_TO_DATE
        }
        return StoreUpdate.Status(state, i.availableVersionCode())
    }

    override fun download(activity: Activity) {
        val offered = info ?: return
        info = null
        if (!listens) {
            listens = true
            manager.registerListener(listener)
        }
        manager.startUpdateFlow(offered, activity, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build())
            .addOnCompleteListener { ask() }
    }

    override fun restart() {
        manager.completeUpdate().addOnFailureListener { Log.w(TAG, "Not installed: ${it.message}") }
    }

    private companion object {
        const val TAG = "VoltPlayUpdate"
    }
}
