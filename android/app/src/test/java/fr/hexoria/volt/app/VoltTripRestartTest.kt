package fr.hexoria.volt.app

import android.app.Activity
import android.content.DialogInterface
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.location.LocationListener
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import app.organicmaps.sdk.routing.RoutingController
import app.organicmaps.sdk.routing.RoutingOptions
import fr.hexoria.volt.app.maps.VoltNoMap
import fr.hexoria.volt.ev.PriorityVehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.ask.DriverNotice
import fr.hexoria.volt.ev.ask.DriverQuestions
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.ChargeDeparture
import fr.hexoria.volt.ev.trip.LevelWatch
import fr.hexoria.volt.ev.trip.ResumeLevel
import fr.hexoria.volt.ev.trip.RoutePick
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.MockedStatic
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.clearInvocations
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

/**
 * The app starts again after a kill during the guidance: the sheet is offered from the saved trip, and « Resume »
 * brings the route back from the car, even when the first position comes long after the route.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xxhdpi")
@Suppress("LargeClass") // One killed trip for every scenario.
class VoltTripRestartTest {
    private val app get() = RuntimeEnvironment.getApplication() as MwmApplication
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(app)
    private val routing = mock(RoutingController::class.java)
    private lateinit var singleton: MockedStatic<RoutingController>
    private val nativeSave = VoltTripResume.saveRoutePointsNow
    private val nativeStart = VoltTripResume.replaceStart
    private val nativePosition = VoltTripResume.mapHasPosition
    private val nativeBuilding = VoltTripResume.routeBuilding
    private val nativeFinish = VoltTripResume.routeFinish
    private val nativePlan = VoltTripResume.plan
    private val nativePoints = VoltTripResume.routePoints
    private val picks = mutableListOf<RoutePick?>()
    private val nativeWorking = VoltRouteFailure.working
    private var working = false
    private var finish: Pair<Double, Double>? = 47.32 to 5.04
    private var stops = listOf<Pair<Double, Double>>()
    private val planned = mutableListOf<Pair<Double, Double>>()
    private var mapHasPosition = true
    private val starts = mutableListOf<Pair<Double, Double>>()

    private val trip = TripSnapshot(
        status = TripSnapshot.Status.DRIVING,
        destination = SavedStop(47.32, 5.04, "Hôpital", detail = "Arrêt de bus"),
        stops = emptyList(),
        vehicleId = null,
        routing = "car",
        lastLat = 47.1,
        lastLon = 5.0,
        socPercent = null,
        socOrigin = null,
        socTimeMs = null,
        remainingKm = 27.0,
        remainingS = 1_740.0,
        lastActivityMs = System.currentTimeMillis() - 60_000,
        tripId = "trip-test",
    )

    @Before
    fun killedWhileGuiding() {
        prefs.edit(commit = true) { clear().putString(KEY, trip.toJson()) }
        VoltChargeStore.forgetCacheForTests()
        VoltTripResume.useContextForTests(app)
        VoltGuidanceReturn.resetForTests()
        VoltTripResume.saveRoutePointsNow = {}
        VoltTripResume.replaceStart = { _, lat, lon -> starts += lat to lon }
        VoltTripResume.mapHasPosition = { mapHasPosition }
        VoltTripResume.routeBuilding = { false }
        VoltTripResume.routeFinish = { finish }
        VoltTripResume.plan = { _, _, from, _ -> planned += from }
        VoltTripResume.setRoutePick = { _, _, pick -> picks += RoutePick.of(pick) }
        VoltTripResume.routePick = { null }
        VoltTripResume.routePoints = {
            stops.map { RouteMarkData("", "", RouteMarkType.Intermediate, 0, true, false, false, it.first, it.second) }
                .toTypedArray()
        }
        VoltRouteFailure.working = { working }
        singleton = mockStatic(RoutingController::class.java)
        singleton.`when`<RoutingController> { RoutingController.get() }.thenReturn(routing)
        `when`(routing.hasSavedRoute()).thenReturn(true)
        `when`(routing.restoreRoute()).thenReturn(true)
        `when`(routing.isVehicleRouterType).thenReturn(true)
        clearInvocations(routing)
    }

    @After
    fun release() {
        ShadowDialog.getLatestDialog()?.dismiss()
        singleton.close()
        VoltTripResume.saveRoutePointsNow = nativeSave
        VoltTripResume.replaceStart = nativeStart
        VoltTripResume.mapHasPosition = nativePosition
        VoltTripResume.routeBuilding = nativeBuilding
        VoltTripResume.routeFinish = nativeFinish
        VoltTripResume.plan = nativePlan
        VoltTripResume.routePoints = nativePoints
        VoltRouteFailure.working = nativeWorking
        VoltRouteFailure.forgetForTests()
        VoltNoMap.routePoints = nativeNoMapPoints
        VoltNoMap.regions = nativeRegions
        `when`(app.locationHelper.savedLocation).thenReturn(null)
        VoltTripResume.useContextForTests(null)
        prefs.edit(commit = true) { clear() }
    }

    private fun screen(): AppCompatActivity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()

    private fun start(activity: AppCompatActivity) {
        VoltTripResume.onStartup(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tap(id: Int) = ShadowDialog.getLatestDialog().findViewById<View>(id).performClick()

    private fun saved() = prefs.getString(KEY, null)?.let(TripSnapshot::parse)

    /** Killed on the toll-free route: « Reprendre » asks for that kind of route again, « Nouveau trajet » does not. */
    @Test
    @Config(instrumentedPackages = ["app.organicmaps.sdk"]) // So that Mockito can replace the native methods.
    fun resumeStaysOnTheKindOfRoute() {
        val second = RoutePick(tollFree = true, secondFrom = 47.1 to 5.0)
        prefs.edit(commit = true) { putString(KEY, trip.copy(routePick = second).toJson()) }
        mockStatic(RoutingOptions::class.java).use {
            mockStatic(Framework::class.java).use { core ->
                core.`when`<String> { Framework.nativeGetWritableDir() }.thenReturn("${app.filesDir}/")
                start(screen())
                assertEquals("While the card is shown", null, picks.last())
                tap(R.id.volt_resume_yes)
            }
        }
        assertEquals(second, picks.last())
        assertEquals(second, saved()!!.routePick)
    }

    /** The second toll-free route cannot be told from the first one any more: another one comes, and it is said. */
    @Test
    @Config(instrumentedPackages = ["app.organicmaps.sdk"])
    fun anotherRouteThanThePickedOneIsSaid() {
        val second = RoutePick(tollFree = true, secondFrom = 47.1 to 5.0, secondBy = 47.2 to 5.1)
        val toCheck = app.getString(R.string.volt_resume_route_to_check)
        val told = mutableListOf<DriverNotice>()
        val listen: (DriverNotice) -> Unit = { told += it }
        DriverQuestions.board.addNoticeListener(listen)
        val options = mockStatic(RoutingOptions::class.java)
        val core = mockStatic(Framework::class.java)
        core.`when`<String> { Framework.nativeGetWritableDir() }.thenReturn("${app.filesDir}/")
        try {
            for (found in listOf(second, RoutePick(tollFree = true))) {
                prefs.edit(commit = true) { putString(KEY, trip.copy(routePick = second).toJson()) }
                VoltTripResume.useContextForTests(app)
                ShadowToast.reset()
                resumedFrom(fromCar)
                assertEquals(second, picks.last())
                VoltTripResume.routePick = { found.values }
                repeat(2) { VoltTripResume.onRouteBuilt() }
                assertEquals(found != second, ShadowToast.showedToast(toCheck))
            }
            assertEquals("once", listOf(DriverNotice.ROUTE_TO_CHECK), told)
        } finally {
            core.close()
            options.close()
            DriverQuestions.board.removeNoticeListener(listen)
        }
    }

    @Test
    fun resumeRestoresTheRouteAndKeepsTheTrip() {
        start(screen())
        verify(routing, never()).restoreRoute()
        tap(R.id.volt_resume_yes)
        verify(routing).restoreRoute()
        assertEquals("trip-test", saved()?.tripId)
        // Killed again while the route is prepared: offered again, not guided.
        assertEquals(TripSnapshot.Status.DRIVING, saved()!!.status)
        assertFalse(saved()!!.guiding)
    }

    /** VoltNav closed since the level was typed: near its end, it is asked again instead of announced. */
    @Test
    fun aTypedLevelAboutToExpireIsAskedAgain() {
        fun decision(typedMinutesAgo: Int): ResumeLevel {
            VoltSetup.estimate.clear()
            VoltSetup.manual.clear()
            VoltSetup.manual.restore(50.0, System.currentTimeMillis() - typedMinutesAgo * 60_000L)
            VoltVehicle.use(PriorityVehicleDataProvider(listOf(VoltSetup.manual, VoltSetup.estimate)))
            VoltSetup.estimate.anchor(VoltSetup.manual.lastBattery!!)
            return VoltTripResume.levelDecision(app, trip).level
        }
        try {
            assertEquals(50.0, (decision(3) as ResumeLevel.Used).socPercent, 0.0)
            assertEquals(50.0, (decision(25) as ResumeLevel.Asked).lastSocPercent!!, 0.0)
        } finally {
            VoltVehicle.use(null)
            VoltSetup.manual.clear()
            VoltSetup.estimate.clear()
        }
    }

    /** « Resume » is tapped; the route comes back in planning from [start]. */
    private fun resumedFrom(start: MapObject): LocationListener {
        start(screen())
        tap(R.id.volt_resume_yes)
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(true)
        `when`(routing.startPoint).thenReturn(start)
        return listener.value
    }

    private fun fix(lat: Double, lon: Double, ageMs: Long = 0) = Location("gps").apply {
        latitude = lat
        longitude = lon
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - ageMs * 1_000_000
        `when`(app.locationHelper.savedLocation).thenReturn(this)
    }

    private val origin = MapObject.createMapObject(MapObject.POI, "Départ", "", 46.9, 4.8)

    @Test
    fun aLateFirstPositionBecomesTheStart() {
        val listener = resumedFrom(origin)
        assertFalse(VoltTripResume.routeStartsHere())
        listener.onLocationUpdated(fix(47.1, 5.01))
        assertEquals(listOf(47.1 to 5.01), starts)
        verify(routing, times(1)).checkAndBuildRoute()
        `when`(routing.startPoint).thenReturn(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 47.1, 5.01))
        assertTrue(VoltTripResume.routeStartsHere())
    }

    @Test
    fun theRouteWaitsForTheMapToGetThePosition() {
        val listener = resumedFrom(origin)
        mapHasPosition = false
        listener.onLocationUpdated(fix(47.1, 5.01))
        assertTrue(starts.isEmpty())
        mapHasPosition = true
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
        assertEquals(listOf(47.1 to 5.01), starts)
    }

    @Test
    fun theLastKnownPlaceNeverStartsTheGuidance() {
        // The phone's last known position, where the trip began: Organic Maps builds the route from it.
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 46.9, 4.8))
        SystemClock.setCurrentTimeMillis(HOUR_MS)
        listener.onLocationUpdated(fix(46.9, 4.8, ageMs = HOUR_MS / 2))
        assertFalse(VoltTripResume.routeStartsHere())
        assertTrue(starts.isEmpty())
        // The first real one, 20 km further.
        listener.onLocationUpdated(fix(47.05, 5.0))
        assertEquals(listOf(47.05 to 5.0), starts)
    }

    @Test
    fun aStartAlreadyAtThePositionIsLeftAlone() {
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 47.1, 5.0))
        listener.onLocationUpdated(fix(47.1, 5.0))
        assertTrue(starts.isEmpty())
        verify(routing, never()).checkAndBuildRoute()
        assertTrue(VoltTripResume.routeStartsHere())
    }

    private val fromCar = MapObject.createMapObject(MapObject.MY_POSITION, "", "", 47.1, 5.0)

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)

    /** The guidance ran a minute ago: « Resume » is the driver's word, nothing else is asked. */
    @Test
    fun aTripKilledAMomentAgoIsGuidedAgainFromTheCar() {
        onScreen()
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 46.9, 4.8))
        listener.onLocationUpdated(fix(46.9, 4.8, ageMs = 60_000))
        VoltGuidanceReturn.later()
        idle()
        verify(routing, never()).start()
        `when`(routing.startPoint).thenReturn(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, times(1)).start()
    }

    @Test
    fun anotherRouteChosenAfterResumeIsStartedByTheDriver() {
        onScreen()
        val listener = resumedFrom(fromCar)
        VoltGuidanceReturn.onRouteChosen()
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
    }

    /** Kept here: the application only holds it weakly. */
    private var shown: AppCompatActivity? = null

    private fun onScreen() {
        shown = screen()
        MwmApplication::class.java.getDeclaredField("mTopActivity").apply { isAccessible = true }
            .set(app, WeakReference<Activity>(shown))
    }

    @Test
    fun aTripStoppedForAWhileIsStartedByTheDriverOnly() {
        onScreen()
        val old = trip.copy(lastActivityMs = System.currentTimeMillis() - 2 * HOUR_MS)
        prefs.edit(commit = true) { putString(KEY, old.toJson()) }
        val listener = resumedFrom(fromCar)
        repeat(3) { listener.onLocationUpdated(fix(47.1, 5.0)) }
        idle()
        verify(routing, never()).start()
        assertTrue(VoltTripResume.mayStart())
    }

    @Test
    fun aTapOnStartBeforeThePositionIsNotKeptForLater() {
        val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", 46.9, 4.8))
        fix(46.9, 4.8, ageMs = 60_000)
        assertTrue(VoltTripResume.waitsForPosition())
        assertFalse(VoltTripResume.mayStart())
        assertEquals(app.getString(R.string.volt_resume_waiting), ShadowToast.getTextOfLatestToast())
        // The position is there, the route is built again from it: another result, the driver taps on it.
        `when`(routing.startPoint).thenReturn(fromCar)
        listener.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
        assertTrue(VoltTripResume.mayStart())
    }

    @Test
    fun pointsOfAnotherTripToTheSamePlaceNeverPassForTheTripKilledTwice() {
        stops = listOf(47.2 to 5.02)
        repeat(2) {
            VoltTripResume.useContextForTests(app)
            planned.clear()
            fix(47.1, 5.0)
            start(screen())
            tap(R.id.volt_resume_yes)
            // The trip announced on the sheet, without any stop, not the points found.
            assertEquals(listOf(47.1 to 5.0), planned)
            assertEquals("trip-test", saved()?.tripId)
        }
        verify(routing, never()).start()
    }

    /** Resumed from the restaurant while the car charges: the route starts from the charger. */
    @Test
    fun aTripResumedAwayFromTheChargerStartsFromTheCar() {
        val charge = ChargeStart(18.0, 2.0, System.currentTimeMillis() - 60_000)
        VoltChargeStore.start(app, ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 100.0, charge, 80.0))
        val seen = ChargeDeparture(charge.timeMs)
        seen.onFix(LevelWatch.Fix(charge.timeMs, 47.1, 5.0, 0.0), null)
        prefs.edit(commit = true) { putString("volt_charge_left", seen.encode()) }
        VoltLevelQuestions.forgetCacheForTests()
        try {
            val restaurant = 47.103
            val listener = resumedFrom(MapObject.createMapObject(MapObject.MY_POSITION, "", "", restaurant, 5.0))
            listener.onLocationUpdated(fix(restaurant, 5.0).apply { speed = 0f })
            assertEquals(listOf(47.1 to 5.0), starts)
            `when`(routing.startPoint).thenReturn(fromCar)
            assertTrue(VoltTripResume.routeStartsHere())
        } finally {
            VoltChargeStore.end(app, null)
            VoltLevelQuestions.reset(app)
        }
    }

    @Test
    fun aVehicleNoLongerInTheGarageIsSaid() {
        prefs.edit(commit = true) { putString(KEY, trip.copy(vehicleId = "sold").toJson()) }
        start(screen())
        tap(R.id.volt_resume_yes)
        assertEquals(app.getString(R.string.volt_resume_vehicle_gone), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun inTheCarTheTripComesBackInPlanningWithoutAnyScreen() {
        `when`(routing.restoreRoute()).thenAnswer {
            `when`(routing.isPlanning).thenReturn(true)
            true
        }
        assertEquals(VoltTripResume.CarRestore.PLANNING, VoltTripResume.restoreInCar(app))
        assertEquals("trip-test", VoltTripResume.resumedTripId())
        assertNull(ShadowDialog.getLatestDialog())
        // Asked again by the next screen of the car: nothing more is restored.
        assertEquals(VoltTripResume.CarRestore.PLANNING, VoltTripResume.restoreInCar(app))
        verify(routing, times(1)).restoreRoute()
        verify(routing, never()).start()
    }

    @Test
    fun inTheCarAnExpiredTripIsForgotten() {
        prefs.edit(commit = true) { putString(KEY, trip.copy(lastActivityMs = 1_000).toJson()) }
        assertEquals(VoltTripResume.CarRestore.NOTHING, VoltTripResume.restoreInCar(app))
        assertNull(saved())
        verify(routing).deleteSavedRoute()
    }

    @Test
    fun aPlainTripStartsAsBefore() {
        assertFalse(VoltTripResume.waitsForPosition())
        assertTrue(VoltTripResume.mayStart())
    }

    @Test
    fun aFailedRouteMayBeAskedAgain() {
        val a = screen()
        failedOn(a)
        idle()
        assertNotNull(saved())
        retryDialog()!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        idle()
        verify(routing).checkAndBuildRoute()
        verify(routing, never()).start()
    }

    @Test
    fun nothingIsToldWhileThePreparationStillLooksForAnotherWay() {
        working = true
        failedOn(screen())
        repeat(5) { idle() }
        assertNull(retryDialog())
        // It found a route: nothing to tell.
        working = false
        `when`(routing.isBuilt).thenReturn(true)
        idle()
        assertNull(retryDialog())
    }

    @Test
    fun severalFailuresOfOneRequestAreToldOnceAtTheEnd() {
        val a = screen()
        working = true
        failedOn(a)
        repeat(3) {
            idle()
            assertTrue(VoltRouteFailure.holds(a, ResultCodes.ROUTE_NOT_FOUND, emptyArray(), false))
        }
        assertNull(retryDialog())
        working = false
        idle()
        assertNotNull(retryDialog())
        retryDialog()!!.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        repeat(3) { idle() }
        assertNull(retryDialog())
    }

    /** A screen that shows Organic Maps' own message. */
    class PlanActivity :
        AppCompatActivity(),
        VoltRouteFailure.Screen {
        val told = mutableListOf<Int>()

        override fun showRouteFailure(failure: VoltRouteFailure.Failure) {
            told += failure.code
        }
    }

    @Test
    fun anyOtherTripIsToldItsFailureOnceToo() {
        val a = Robolectric.buildActivity(PlanActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }.setup()
            .get()
        `when`(routing.isPlanning).thenReturn(true)
        repeat(2) { assertTrue(VoltRouteFailure.holds(a, ResultCodes.ROUTE_NOT_FOUND, emptyArray(), false)) }
        assertTrue(a.told.isEmpty())
        repeat(3) { idle() }
        assertEquals(listOf(ResultCodes.ROUTE_NOT_FOUND), a.told)
    }

    @Test
    fun aFailureDuringARotationIsToldByTheNewScreen() {
        val first = Robolectric.buildActivity(PlanActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .setup()
        `when`(routing.isPlanning).thenReturn(true)
        assertTrue(VoltRouteFailure.holds(first.get(), ResultCodes.ROUTE_NOT_FOUND, emptyArray(), false))
        // Its state is saved, it is not destroyed yet: a message shown now would be lost with it.
        first.pause().stop()
        repeat(3) { idle() }
        assertTrue(first.get().told.isEmpty())
        first.destroy()
        val second = Robolectric.buildActivity(PlanActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
            .create()
        VoltRouteFailure.onPlanScreen(second.get())
        idle()
        assertTrue("not visible yet", second.get().told.isEmpty())
        second.start().resume()
        repeat(3) { idle() }
        assertEquals(listOf(ResultCodes.ROUTE_NOT_FOUND), second.get().told)
        assertTrue(first.get().told.isEmpty())
    }

    @Test
    fun aFailureBehindAnotherAppIsToldOnTheWayBack() {
        val a = Robolectric.buildActivity(PlanActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }.setup()
        `when`(routing.isPlanning).thenReturn(true)
        a.pause().stop()
        assertTrue(VoltRouteFailure.holds(a.get(), ResultCodes.ROUTE_NOT_FOUND, emptyArray(), false))
        repeat(3) { idle() }
        assertTrue(a.get().told.isEmpty())
        a.restart().start().resume()
        repeat(3) { idle() }
        assertEquals(listOf(ResultCodes.ROUTE_NOT_FOUND), a.get().told)
    }

    @Test
    fun aSlowRepairShowsNoAlertOnThePlanNorTwoMessages() {
        val a = Robolectric.buildActivity(PlanActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }.setup()
            .get()
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isErrorEncountered).thenReturn(true)
        // Refused through a charger, asked again as it is, refused again: another charger is looked for, slowly.
        repeat(2) { assertTrue(VoltRouteFailure.holds(a, ResultCodes.INTERNAL_ERROR, emptyArray(), false)) }
        assertFalse("before the preparation reacted", VoltRouteFailure.isShownOnPlan())
        working = true
        repeat(10) {
            idle()
            assertFalse(VoltRouteFailure.isShownOnPlan())
        }
        assertTrue(a.told.isEmpty())
        // Nothing left to try.
        working = false
        repeat(3) { idle() }
        assertTrue(VoltRouteFailure.isShownOnPlan())
        assertEquals(listOf(ResultCodes.INTERNAL_ERROR), a.told)
    }

    @Test
    fun whileGuidingAFailureIsNotHeld() {
        `when`(routing.isNavigating).thenReturn(true)
        assertFalse(VoltRouteFailure.holds(screen(), ResultCodes.ROUTE_NOT_FOUND, emptyArray(), false))
    }

    @Test
    fun theRetrySaysWhichPointHasNoMap() {
        val points = VoltNoMap.routePoints
        val regions = VoltNoMap.regions
        VoltNoMap.routePoints = {
            arrayOf(RouteMarkData("", "", RouteMarkType.Start, 0, true, true, false, 47.0, -5.0))
        }
        VoltNoMap.regions = { _, _ -> arrayOf("") }
        try {
            val a = screen()
            failedOn(a, ResultCodes.INTERNAL_ERROR)
            idle()
            val text = retryDialog()!!.findViewById<TextView>(android.R.id.message)!!.text.toString()
            assertTrue(text, text.startsWith(app.getString(R.string.volt_no_map_position_text)))
            assertTrue(text, text.endsWith(app.getString(R.string.volt_resume_failed_text)))
        } finally {
            VoltNoMap.routePoints = points
            VoltNoMap.regions = regions
        }
    }

    /** The first position is on a place without any map; the driver closes the message. Returns the wait. */
    private fun closedWithoutMap(covered: () -> Boolean): LocationListener {
        VoltNoMap.routePoints = {
            arrayOf(RouteMarkData("", "", RouteMarkType.Start, 0, true, true, false, 47.1, 5.0))
        }
        VoltNoMap.regions = { _, lons -> lons.map { if (covered() && it != 5.0) "Region" else "" }.toTypedArray() }
        `when`(routing.isErrorEncountered).thenReturn(true)
        failedOn(screen(), ResultCodes.INTERNAL_ERROR)
        idle()
        retryDialog()!!.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        return listener.value
    }

    private val nativeNoMapPoints = VoltNoMap.routePoints
    private val nativeRegions = VoltNoMap.regions

    @Test
    fun onceClosedTheRouteIsBuiltAsSoonAsAMapCoversTheCar() {
        var covered = false
        val listener = closedWithoutMap { covered }
        assertTrue(VoltRouteFailure.isShownOnPlan())
        repeat(3) { listener.onLocationUpdated(fix(47.1, 5.0)) }
        listener.onLocationUpdated(fix(47.1, 5.3))
        assertTrue(starts.isEmpty())
        verify(routing, never()).checkAndBuildRoute()
        // Back on the map, even a few hundred metres from where it failed.
        covered = true
        listener.onLocationUpdated(fix(47.1, 5.004))
        assertEquals(listOf(47.1 to 5.004), starts)
        verify(routing, times(1)).checkAndBuildRoute()
        verify(routing, never()).start()
    }

    @Test
    fun onceClosedTheSameFailureIsNotToldAgain() {
        closedWithoutMap { false }
        assertTrue(VoltRouteFailure.holds(screen(), ResultCodes.INTERNAL_ERROR, emptyArray(), false))
        idle()
        assertNull(retryDialog())
        // Asked again by the driver: told.
        VoltRouteFailure.retry(app)
        assertTrue(VoltRouteFailure.holds(screen(), ResultCodes.INTERNAL_ERROR, emptyArray(), false))
        idle()
        assertNotNull(retryDialog())
    }

    @Test
    fun anotherStartChosenByTheDriverIsLeftAlone() {
        val listener = closedWithoutMap { true }
        listener.onLocationUpdated(fix(47.1, 5.0))
        `when`(routing.startPoint).thenReturn(origin)
        listener.onLocationUpdated(fix(47.1, 5.3))
        assertTrue(starts.isEmpty())
        verify(app.locationHelper, atLeastOnce()).removeListener(listener)
    }

    @Test
    fun closingThePlanWithoutARouteKeepsTheTripAsTold() {
        closedWithoutMap { false }
        VoltTripResume.onPlanningClosed()
        assertEquals("trip-test", saved()?.tripId)
        assertNull(VoltTripResume.resumedTripId())
        // The next start offers it again.
        VoltTripResume.useContextForTests(app)
        `when`(routing.isPlanning).thenReturn(false)
        `when`(routing.hasSavedRoute()).thenReturn(false)
        start(screen())
        assertNotNull(ShadowDialog.getLatestDialog().findViewById<View>(R.id.volt_resume_yes))
    }

    @Test
    fun closingThePlanOnceARouteWasFoundEndsTheTrip() {
        closedWithoutMap { false }
        VoltRouteFailure.onRouteBuilt()
        VoltTripResume.onPlanningClosed()
        assertNull(saved())
    }

    @Test
    fun aRouteFoundMeanwhileClosesTheQuestion() {
        failedOn(screen())
        idle()
        assertNotNull(retryDialog())
        VoltRouteFailure.onRouteBuilt()
        idle()
        assertNull(retryDialog())
    }

    private fun failedOn(a: AppCompatActivity, code: Int = ResultCodes.ROUTE_NOT_FOUND) {
        start(a)
        tap(R.id.volt_resume_yes)
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.startPoint).thenReturn(fromCar)
        fix(47.1, 5.0)
        assertTrue(VoltRouteFailure.holds(a, code, emptyArray(), false))
    }

    private fun retryDialog() = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

    @Test
    fun aFailureIsToldByTheScreenThatReplacesTheOneClosedMeanwhile() {
        val first = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup()
        failedOn(first.get())
        first.pause().stop().destroy()
        idle()
        assertNull(retryDialog())
        VoltRouteFailure.onPlanScreen(screen())
        idle()
        assertNotNull(retryDialog())
        // Closed by the driver: not told again.
        retryDialog()!!.getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idle()
        VoltRouteFailure.onPlanScreen(screen())
        idle()
        assertNull(retryDialog())
    }

    @Test
    fun aDialogClosedByTheRotationComesBack() {
        val first = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup()
        failedOn(first.get())
        idle()
        assertNotNull(retryDialog())
        first.pause().stop().destroy()
        idle()
        assertNull(retryDialog())
        VoltRouteFailure.onPlanScreen(screen())
        idle()
        assertNotNull(retryDialog())
    }

    @Test
    fun aKeptRouteWithoutPlaceToStartFromWaitsForThePositionEvenKilledTwice() {
        val kept = trip.copy(status = TripSnapshot.Status.CANCELLED, guiding = false, lastLat = null, lastLon = null)
        prefs.edit(commit = true) { putString(KEY, kept.toJson()) }
        `when`(routing.restoreRoute()).thenReturn(false)
        start(screen())
        // Killed while waiting.
        VoltTripResume.useContextForTests(app)
        clearInvocations(app.locationHelper)
        start(screen())
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        listener.value.onLocationUpdated(fix(47.1, 5.0))
        assertEquals(listOf(47.1 to 5.0), planned)
        assertEquals("trip-test", saved()?.tripId)
        // Kept, not under way: the driver starts.
        `when`(routing.isPlanning).thenReturn(true)
        `when`(routing.isBuilt).thenReturn(true)
        `when`(routing.startPoint).thenReturn(fromCar)
        listener.value.onLocationUpdated(fix(47.1, 5.0))
        idle()
        verify(routing, never()).start()
    }

    @Test
    fun turningTheScreenWhileWaitingForThePositionAsksNothingAgain() {
        prefs.edit(commit = true) { putString(KEY, trip.copy(lastLat = null, lastLon = null).toJson()) }
        `when`(routing.restoreRoute()).thenReturn(false)
        start(screen())
        tap(R.id.volt_resume_yes)
        val before = ShadowDialog.getLatestDialog()
        start(screen())
        assertSame(before, ShadowDialog.getLatestDialog())
        assertFalse(before.isShowing)
    }

    @Test
    fun aRouteBuiltAgainByThePreparationIsNotAFailure() {
        failedOn(screen())
        VoltTripResume.routeBuilding = { true }
        idle()
        assertNull(retryDialog())
    }

    @Test
    fun aTripWithoutAnyPlaceToStartFromWaitsForThePosition() {
        prefs.edit(commit = true) { putString(KEY, trip.copy(lastLat = null, lastLon = null).toJson()) }
        `when`(routing.restoreRoute()).thenReturn(false)
        start(screen())
        tap(R.id.volt_resume_yes)
        assertTrue(planned.isEmpty())
        val listener = ArgumentCaptor.forClass(LocationListener::class.java)
        verify(app.locationHelper, atLeastOnce()).addListener(listener.capture() ?: NO_LISTENER)
        listener.value.onLocationUpdated(fix(47.1, 5.0, ageMs = 60_000))
        assertTrue(planned.isEmpty())
        listener.value.onLocationUpdated(fix(47.1, 5.0))
        assertEquals(listOf(47.1 to 5.0), planned)
        assertEquals("trip-test", saved()?.tripId)
    }

    @Test
    fun anOldPositionNeverErasesTheTrip() {
        SystemClock.setCurrentTimeMillis(HOUR_MS)
        // At the destination, an hour ago.
        fix(47.32, 5.04, ageMs = HOUR_MS / 2)
        start(screen())
        assertEquals(trip, saved())
    }

    @Test
    fun aVaguePositionNeverErasesTheTrip() {
        fix(47.32, 5.04).accuracy = 2_000f
        start(screen())
        assertEquals(trip, saved())
    }

    @Test
    fun aGoodPositionAtTheDestinationEndsTheTrip() {
        fix(47.32, 5.04).accuracy = 10f
        start(screen())
        assertNull(saved())
    }

    @Test
    fun aNewTripForgetsTheOldOneOnlyOnceConfirmed() {
        start(screen())
        tap(R.id.volt_resume_new)
        assertNotNull(saved())
        verify(routing, never()).deleteSavedRoute()
        tap(R.id.volt_resume_abandon)
        assertNull(saved())
        verify(routing).deleteSavedRoute()
        verify(routing, never()).restoreRoute()
    }

    @Test
    fun aScreenRebuiltUnderTheSheetOffersTheTripAgain() {
        start(screen())
        val first = ShadowDialog.getLatestDialog()
        start(screen())
        val second = ShadowDialog.getLatestDialog()
        assertTrue(first !== second && second.isShowing && !first.isShowing)
        assertEquals(trip, saved())
    }

    private companion object {
        const val KEY = "volt_trip_snapshot"
        const val HOUR_MS = 3_600_000L
        val NO_LISTENER = LocationListener { }
    }
}
