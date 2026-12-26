package fr.hexoria.volt.app.onboarding

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.widget.TextView
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.BuildConfig
import app.organicmaps.DownloadResourcesLegacyActivity
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.downloader.DownloaderActivity
import com.google.android.material.progressindicator.LinearProgressIndicator
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltTripResume
import fr.hexoria.volt.app.maps.VoltNearbyMapsActivity
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.testers.TesterStore
import fr.hexoria.volt.app.testers.VoltTesterActivity
import fr.hexoria.volt.app.testers.VoltTesterScreenTest
import fr.hexoria.volt.app.ui.VoltScreenshots
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.onboarding.FirstRunStep
import fr.hexoria.volt.ev.telemetry.ConsentLevel
import fr.hexoria.volt.ev.testers.UserProfile
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The first run from the launcher to the map. Pictures are written only when VOLT_SCREENSHOTS_DIR is set. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [34],
    application = VoltTesterScreenTest.ReadyApplication::class,
    qualifiers = "fr-rFR-w412dp-h915dp-xhdpi",
)
class VoltFirstRunTest {
    private val app: MwmApplication get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val launcher = Intent(Intent.ACTION_MAIN)
    private var maps = false
    private val before = VoltFirstRun.mapsOnPhone
    private val anyBefore = VoltFirstRun.anyMap
    private var others = false
    private var asked = false
    private val downloadBefore = VoltFirstRun.downloadAsked
    private val askedBefore = VoltFirstRun.locationAsked
    private val openedBefore = VoltFirstRun.mapOpened

    @Before
    fun setUp() {
        VoltFirstRun.mapsOnPhone = { maps }
        VoltFirstRun.anyMap = { others }
        VoltFirstRun.downloadAsked = { asked }
        VoltFirstRun.locationAsked = {}
        VoltFirstRun.mapOpened = {}
        VoltFirstRun.locationLater = false
        VoltGarage.resetForTests()
        VoltTripResume.useContextForTests(app)
    }

    @After
    fun tearDown() {
        VoltFirstRun.mapsOnPhone = before
        VoltFirstRun.anyMap = anyBefore
        VoltFirstRun.downloadAsked = downloadBefore
        VoltFirstRun.locationAsked = askedBefore
        VoltFirstRun.mapOpened = openedBefore
        VoltGarage.resetForTests()
        VoltTripResume.useContextForTests(null)
    }

    private fun splash() = Robolectric.buildActivity(Activity::class.java).get()

    private fun run(): VoltFirstRunActivity = Robolectric.buildActivity(VoltFirstRunActivity::class.java).setup().get()

    private fun Activity.press(id: Int) = findViewById<View>(id).performClick()

    private fun Activity.title() = findViewById<TextView>(R.id.volt_first_run_title).text.toString()

    private fun Activity.note() = findViewById<TextView>(R.id.volt_first_run_note).takeIf {
        it.isShown
    }?.text?.toString()

    private fun progress(a: Activity) = a.findViewById<LinearProgressIndicator>(R.id.volt_first_run_progress)
        .contentDescription.toString()

    private fun step() = VoltFirstRun.state(app).screen(VoltFirstRun.facts(app))

    private fun addVehicle() = VoltGarage.update(app) {
        it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020))
    }

    private fun profile(tester: Boolean) =
        UserProfile(userId = "u-1", username = "essai", email = null, tester = tester, telemetry = false)

    /** The maps named by the invitation are offered before any question on the location. */
    @Test
    fun theInvitationProposesMapsWithoutTheLocation() {
        TesterStore(app).departments = listOf("80", "62")
        val a = run()
        a.press(R.id.volt_first_run_main)
        a.press(R.id.volt_first_run_second)
        val text = a.findViewById<TextView>(R.id.volt_first_run_text).text.toString()
        assertEquals(app.getString(R.string.volt_first_run_maps_proposed, "Somme, Pas-de-Calais"), text)
        a.press(R.id.volt_first_run_main)
        assertEquals(VoltNearbyMapsActivity::class.java.name, nextStarted())
        assertNull(shadowOf(a).lastRequestedPermission)
    }

    private fun nextStarted(): String? = shadowOf(app).nextStartedActivity?.component?.className

    @Test
    fun anyoneReachesTheMapInThreePressesWithoutAnyRequest() {
        assertTrue(VoltFirstRun.open(splash(), launcher))
        assertEquals(VoltFirstRunActivity::class.java.name, nextStarted())
        val a = run()
        assertEquals(app.getString(R.string.volt_first_run_title), a.title())
        a.press(R.id.volt_first_run_main)
        assertEquals(app.getString(R.string.volt_welcome_vehicle_title), a.title())
        assertEquals(app.getString(R.string.volt_first_run_progress, 2, 3), progress(a))
        a.press(R.id.volt_first_run_second)
        assertEquals(app.getString(R.string.volt_first_run_maps_title), a.title())
        assertEquals(app.getString(R.string.volt_first_run_progress, 3, 3), progress(a))
        a.press(R.id.volt_first_run_second)
        assertTrue(a.isFinishing)
        assertEquals(DownloadResourcesLegacyActivity::class.java.name, nextStarted())
        assertNull(shadowOf(a).lastRequestedPermission)
        // The map does not ask for the location at once either, but the position button still does.
        assertTrue(VoltFirstRun.takeLocationLater())
        assertFalse(VoltFirstRun.takeLocationLater())
        assertFalse(VoltFirstRun.open(splash(), launcher))
    }

    @Test
    fun anInvitationOpensTheTesterScreenThenTheFlowGoesOn() {
        assertTrue(BuildConfig.VOLT_TESTERS_ALLOWED)
        val c = Robolectric.buildActivity(VoltFirstRunActivity::class.java).setup()
        c.get().press(R.id.volt_first_run_second)
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(VoltTesterActivity::class.java.name, opened.component?.className)
        assertTrue(opened.getBooleanExtra(VoltTesterActivity.EXTRA_FIRST_RUN, false))
        // Back without joining: the choice is still there.
        c.pause().resume()
        assertEquals(FirstRunStep.WELCOME, step())
        // A profile alone is not the programme: the invitation stays on offer.
        TesterStore(app).device = "d-1"
        TesterStore(app).user = profile(tester = false)
        c.pause().resume()
        assertEquals(app.getString(R.string.volt_first_run_title), c.get().title())
        assertTrue(c.get().findViewById<View>(R.id.volt_first_run_second).isShown)
        assertEquals(
            app.getString(R.string.volt_first_run_start),
            c.get().findViewById<TextView>(R.id.volt_first_run_main).text.toString(),
        )
        TesterStore(app).user = profile(tester = true)
        c.pause().resume()
        assertEquals(FirstRunStep.VEHICLE, step())
    }

    @Test
    fun closingAndGoingBackKeepThePlace() {
        run().press(R.id.volt_first_run_main)
        val again = run()
        assertEquals(app.getString(R.string.volt_welcome_vehicle_title), again.title())
        again.onBackPressedDispatcher.onBackPressed()
        assertEquals(app.getString(R.string.volt_first_run_title), again.title())
        assertFalse(again.isFinishing)
        again.onBackPressedDispatcher.onBackPressed()
        assertTrue(again.isFinishing)
    }

    @Test
    fun theLocationIsAskedOnlyToFindTheMaps() {
        val a = run()
        a.press(R.id.volt_first_run_main)
        a.press(R.id.volt_first_run_second)
        a.press(R.id.volt_first_run_main)
        val asked = shadowOf(a).lastRequestedPermission
        assertTrue(Manifest.permission.ACCESS_FINE_LOCATION in asked.requestedPermissions)
    }

    @Test
    fun withTheLocationTheNearbyMapsOpenAndADownloadEndsTheFlow() {
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
        val c = Robolectric.buildActivity(VoltFirstRunActivity::class.java).setup()
        val a = c.get()
        a.press(R.id.volt_first_run_main)
        a.press(R.id.volt_first_run_second)
        a.press(R.id.volt_first_run_main)
        assertEquals(VoltNearbyMapsActivity::class.java.name, nextStarted())
        // Back without a download: the maps are still offered.
        c.pause().resume()
        assertEquals(app.getString(R.string.volt_first_run_maps_title), a.title())
        // Asked for, not there yet: the map opens all the same, the maps are not said to be there.
        asked = true
        c.pause().resume()
        assertTrue(a.isFinishing)
        assertEquals(DownloadResourcesLegacyActivity::class.java.name, nextStarted())
        assertTrue(VoltFirstRun.state(app).finished)
        assertFalse(VoltFirstRun.facts(app).hasMaps)
    }

    @Test
    fun aRefusedLocationLeadsToTheListOfRegions() {
        val c = Robolectric.buildActivity(VoltFirstRunActivity::class.java).setup()
        val a = c.get()
        a.press(R.id.volt_first_run_main)
        a.press(R.id.volt_first_run_second)
        a.press(R.id.volt_first_run_main)
        val asked = shadowOf(a).lastRequestedPermission
        a.onRequestPermissionsResult(
            asked.requestCode,
            asked.requestedPermissions,
            IntArray(asked.requestedPermissions.size) { android.content.pm.PackageManager.PERMISSION_DENIED },
        )
        a.press(R.id.volt_first_run_main)
        assertEquals(DownloaderActivity::class.java.name, nextStarted())
    }

    @Test
    fun mapsWhosePlaceIsUnknownAreSaidAndDoNotHoldAnyoneBack() {
        others = true
        addVehicle()
        val a = run()
        a.press(R.id.volt_first_run_main)
        assertEquals(app.getString(R.string.volt_first_run_maps_title), a.title())
        assertEquals(app.getString(R.string.volt_first_run_maps_other), a.note())
        val next = a.findViewById<TextView>(R.id.volt_first_run_second)
        assertEquals(app.getString(R.string.volt_first_run_continue), next.text.toString())
        next.performClick()
        assertTrue(a.isFinishing)
        assertTrue(VoltFirstRun.state(app).finished)
    }

    @Test
    fun anUpdateOnlyShowsTheTesterChoiceOnce() {
        maps = true
        addVehicle()
        assertTrue(VoltFirstRun.open(splash(), launcher))
        val a = run()
        assertEquals(View.INVISIBLE, a.findViewById<View>(R.id.volt_first_run_progress).visibility)
        a.press(R.id.volt_first_run_main)
        assertTrue(a.isFinishing)
        assertFalse(VoltFirstRun.open(splash(), launcher))
    }

    @Test
    fun anEquippedTesterGoesStraightToTheMap() {
        maps = true
        addVehicle()
        TesterStore(app).device = "d-1"
        assertFalse(VoltFirstRun.open(splash(), launcher))
        assertFalse(VoltFirstRun.mayOpen(app, launcher))
    }

    @Test
    fun nothingIsSaidToBeOffWhenASharingIsOn() {
        val c = Robolectric.buildActivity(VoltFirstRunActivity::class.java).setup()
        assertEquals(app.getString(R.string.volt_first_run_privacy), c.get().note())
        TelemetryPrefs(app).setLevels(setOf(ConsentLevel.TECH), 1L, erase = false)
        c.pause().resume()
        assertNull(c.get().note())
    }

    @Test
    fun aPassedVehicleOfferIsNotMadeAgain() {
        PreferenceManager.getDefaultSharedPreferences(app).edit { putBoolean("volt_vehicle_welcome_done", true) }
        assertTrue(VoltFirstRun.facts(app).hasVehicle)
    }

    @Test
    fun aSharedPlaceOrATripInHandComesFirst() {
        assertFalse(VoltFirstRun.open(splash(), Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))))
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        prefs.edit(commit = true) { putString("volt_trip_snapshot", TRIP.toJson()) }
        VoltTripResume.useContextForTests(app)
        assertFalse(VoltFirstRun.open(splash(), launcher))
        prefs.edit(commit = true) { remove("volt_trip_snapshot") }
        VoltTripResume.useContextForTests(app)
        assertTrue(VoltFirstRun.open(splash(), launcher))
    }

    // One test for each: a colour list read by day stays in the cache of the process at night.
    @Test
    fun picturesByDay() = pictures("412-jour")

    @Test
    @Config(qualifiers = "fr-rFR-w412dp-h915dp-night-xhdpi")
    fun picturesByNight() = pictures("412-nuit")

    @Test
    @Config(qualifiers = "fr-rFR-w320dp-h568dp-xhdpi", fontScale = 2f)
    fun picturesNarrowWithLargeText() = pictures("320-police-200")

    @Test
    @Config(qualifiers = "fr-rFR-w915dp-h412dp-land-night-xhdpi")
    fun picturesInLandscape() = pictures("paysage-nuit")

    private fun pictures(name: String) {
        val a = run()
        picture(a, "1-accueil", name)
        a.press(R.id.volt_first_run_main)
        picture(a, "2-vehicule", name)
        a.press(R.id.volt_first_run_second)
        picture(a, "3-cartes", name)
    }

    private fun picture(a: Activity, name: String, qualifiers: String) {
        val bitmap = VoltScreenshots.capture(a.window.decorView)
        for (id in listOf(R.id.volt_first_run_main, R.id.volt_first_run_second)) {
            val v = a.findViewById<View>(id)
            assertTrue("$name $qualifiers", v.height > 0 && v.isShown)
        }
        System.getenv("VOLT_SCREENSHOTS_DIR")?.let { dir ->
            File(dir, "onboarding").mkdirs()
            File(dir, "onboarding/$name-$qualifiers.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        bitmap.recycle()
    }

    private companion object {
        val TRIP = TripSnapshot(
            status = TripSnapshot.Status.DRIVING,
            destination = SavedStop(49.894, 2.296, "Amiens"),
            stops = emptyList(),
            vehicleId = null,
            routing = "car",
            lastLat = null,
            lastLon = null,
            socPercent = null,
            socOrigin = null,
            socTimeMs = null,
            remainingKm = null,
            remainingS = null,
            lastActivityMs = System.currentTimeMillis(),
            guiding = false,
            tripId = "trip",
        )
    }
}
