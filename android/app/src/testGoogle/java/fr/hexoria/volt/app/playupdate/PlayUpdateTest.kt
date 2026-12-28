package fr.hexoria.volt.app.playupdate

import android.app.Activity
import android.app.Application
import android.os.Looper
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.google.android.play.core.install.model.AppUpdateType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The flexible flow with the fake of Google's library. The real one needs two versions on Google Play. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayUpdateTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val play = FakeAppUpdateManager(app)
    private val update = PlayUpdate(play)
    private val told = mutableListOf<StoreUpdate.State>()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun check() {
        update.check { told += it.state }
        idle()
    }

    @Test
    fun nothingNew() {
        play.setUpdateNotAvailable()
        check()
        assertEquals(listOf(StoreUpdate.State.UP_TO_DATE), told)
    }

    @Test
    fun aVersionIsDownloadedInTheBackgroundThenInstalledAtTheRestart() {
        play.setUpdateAvailable(42, AppUpdateType.FLEXIBLE)
        check()
        assertEquals(StoreUpdate.State.AVAILABLE, told.last())
        update.download(Robolectric.buildActivity(Activity::class.java).setup().get())
        idle()
        assertTrue(play.isConfirmationDialogVisible)
        play.userAcceptsUpdate()
        play.downloadStarts()
        idle()
        assertEquals(StoreUpdate.State.DOWNLOADING, told.last())
        play.downloadCompletes()
        idle()
        assertEquals(StoreUpdate.State.READY, told.last())
        assertFalse(play.isInstallSplashScreenVisible)
        update.restart()
        idle()
        assertTrue(play.isInstallSplashScreenVisible)
    }

    @Test
    fun aRefusedOrFailedDownloadIsOfferedAgain() {
        play.setUpdateAvailable(42, AppUpdateType.FLEXIBLE)
        check()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        update.download(activity)
        play.userRejectsUpdate()
        idle()
        assertEquals(StoreUpdate.State.AVAILABLE, told.last())
        update.download(activity)
        play.userAcceptsUpdate()
        play.downloadStarts()
        play.downloadFails()
        idle()
        assertEquals(StoreUpdate.State.AVAILABLE, told.last())
    }

    @Test
    fun anUpdateOnlyAllowedInTheImmediateFlowIsLeftToGooglePlay() {
        play.setUpdateAvailable(42, AppUpdateType.IMMEDIATE)
        check()
        assertEquals(StoreUpdate.State.UP_TO_DATE, told.last())
    }

    @Test
    fun anApkInstalledByHandHasNoStore() = assertNull(StoreUpdates.of(app))
}
