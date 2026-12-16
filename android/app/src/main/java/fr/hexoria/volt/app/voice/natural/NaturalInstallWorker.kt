package fr.hexoria.volt.app.voice.natural

import android.content.Context
import androidx.lifecycle.LiveData
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import fr.hexoria.volt.ev.voice.natural.InstallState

/**
 * Downloads, checks and installs the VoltNav Natural pack in the background, so leaving the settings screen does
 * not stop it. Only started by a tap in the settings; every file is checked (size, SHA-256) before use. Once the
 * pack is ready, older versions are removed: that is the update path when an app update ships a new pack.
 */
class NaturalInstallWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val installer = NaturalVoice.installer(applicationContext)
        val pack = NaturalVoice.pack
        val result = installer.install(pack, { state ->
            if (state is InstallState.Downloading) {
                setProgressAsync(Data.Builder().putLong(DONE, state.doneBytes).putLong(TOTAL, state.totalBytes).build())
            }
        }, { isStopped })
        return when (result) {
            InstallState.Ready -> {
                installer.deleteOthers(pack)
                Result.success()
            }

            is InstallState.Failed -> Result.failure(Data.Builder().putString(REASON, result.reason).build())

            else -> Result.failure()
        }
    }

    companion object {
        const val DONE = "done"
        const val TOTAL = "total"
        const val REASON = "reason"
        private const val NAME = "voltnav-natural-install"

        fun start(context: Context) {
            val request = OneTimeWorkRequestBuilder<NaturalInstallWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }

        fun observe(context: Context): LiveData<List<WorkInfo>> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkLiveData(NAME)
    }
}
