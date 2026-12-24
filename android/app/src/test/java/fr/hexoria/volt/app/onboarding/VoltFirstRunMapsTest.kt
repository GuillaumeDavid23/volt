package fr.hexoria.volt.app.onboarding

import android.Manifest
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import app.organicmaps.MwmApplication
import app.organicmaps.sdk.downloader.CountryItem
import app.organicmaps.sdk.downloader.MapManager
import fr.hexoria.volt.app.testers.VoltTesterScreenTest
import java.time.Duration
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mockStatic
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltTesterScreenTest.ReadyApplication::class,
    // Robolectric gives a body to the native methods, which Mockito can then replace.
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltFirstRunMapsTest {
    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication

    @Test
    fun oneMapFromElsewhereIsNotTheMapOfHere() {
        val installed = mutableSetOf("Belgium_Flemish Brabant")
        mockStatic(MapManager::class.java).use { m ->
            m.`when`<Int> { MapManager.nativeGetDownloadedCount() }.thenAnswer { installed.size }
            m.`when`<Array<String>> { MapManager.nativeFindCountries(any(), any()) }.thenReturn(arrayOf(HERE))
            m.`when`<Int> { MapManager.nativeGetStatus(HERE) }.thenAnswer {
                if (HERE in installed) CountryItem.STATUS_UPDATABLE else CountryItem.STATUS_PROGRESS
            }
            // Position unknown: nothing tells that the map there is the right one.
            assertTrue(VoltFirstRun.anyMap())
            assertFalse(VoltFirstRun.mapsOnPhone(app))
            shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
            val gps = LocationManager.GPS_PROVIDER
            shadowOf(app.getSystemService(LocationManager::class.java)).run {
                setProviderEnabled(gps, true)
                setLastKnownLocation(
                    gps,
                    Location(gps).apply {
                        latitude = 49.9
                        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                    },
                )
            }
            assertFalse(VoltFirstRun.mapsOnPhone(app))
            installed += HERE
            assertTrue(VoltFirstRun.mapsOnPhone(app))
            // The position of two hours ago says nothing of where the phone is now.
            ShadowSystemClock.advanceBy(Duration.ofHours(2))
            assertFalse(VoltFirstRun.mapsOnPhone(app))
        }
    }

    private companion object {
        const val HERE = "France_Picardie_Somme"
    }
}
