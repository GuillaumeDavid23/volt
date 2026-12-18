package fr.hexoria.volt.app

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.trip.ResumeLevel
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.TripSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Campaign 4, N3 and B5, through the app's stores: a charging session is bound to the trip it was started on, and the
 * resume card says the level that will be used, or that it will be asked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltTripResumeGlueTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(app)

    private fun trip(status: TripSnapshot.Status) = TripSnapshot(
        status = status,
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
        tripId = "trip-amiens",
    )

    @Before
    fun clean() {
        prefs.edit { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltTripResume.useContextForTests(app)
    }

    @After
    fun release() {
        prefs.edit(commit = true) { clear() }
        VoltChargeStore.forgetCacheForTests()
        VoltTripResume.useContextForTests(null)
    }

    private fun saved(): TripSnapshot = TripSnapshot.parse(prefs.getString("volt_trip_snapshot", null)!!)!!

    private fun session() =
        ChargeSession(VoltChargeStore.car(), ChargerKind.DC, 50.0, ChargeStart(20.0, 2.0, 1_000L), 80.0)

    @Test
    fun aSessionBelongsToTheTripItWasStartedOn() {
        prefs.edit(commit = true) { putString("volt_trip_snapshot", trip(TripSnapshot.Status.DRIVING).toJson()) }
        VoltChargeStore.start(app, session())
        assertEquals("trip-amiens", VoltChargeStore.openSession(app)?.tripId)
        assertEquals(TripSnapshot.Status.CHARGING, saved().status)
        assertTrue(saved().charging)

        // Still bound after a restart.
        VoltChargeStore.forgetCacheForTests()
        assertEquals("trip-amiens", VoltChargeStore.openSession(app)?.tripId)

        VoltChargeStore.end(app, null)
        assertNull(VoltChargeStore.openSession(app))
        assertEquals(TripSnapshot.Status.DRIVING, saved().status)
        assertFalse(saved().charging)
    }

    @Test
    fun aSessionOutsideALiveTripNeverChangesAKeptOne() {
        val kept = trip(TripSnapshot.Status.CANCELLED)
        prefs.edit(commit = true) { putString("volt_trip_snapshot", kept.toJson()) }
        VoltChargeStore.start(app, session())
        assertNull(VoltChargeStore.openSession(app)?.tripId)
        assertEquals(kept, saved())
        VoltChargeStore.end(app, null)
        assertEquals(kept, saved())
    }

    @Test
    fun theCardSaysTheLevelUsedOrThatItWillBeAsked() {
        assertEquals(
            "Battery level used: 60 % (typed by you, 12 min)",
            VoltTripResume.levelText(app, ResumeLevel.Used(60.0, DataOrigin.MANUAL, 12 * 60_000L)),
        )
        assertEquals(
            "Battery level used: 55 % (estimate, 40 s)",
            VoltTripResume.levelText(app, ResumeLevel.Used(55.0, DataOrigin.ESTIMATED, 40_000L)),
        )
        assertEquals(
            "The battery level will be asked: the last one, 80 %, is too old (32 min)",
            VoltTripResume.levelText(app, ResumeLevel.Asked(80.0, 32 * 60_000L)),
        )
        assertEquals("The battery level will be asked", VoltTripResume.levelText(app, ResumeLevel.Asked(null, null)))
    }

    @Test
    fun anEstimateIsToldByItsUncertaintyNeverByItsUpdateAge() {
        // Campaign 5, N2: « 80 % (estimate, 2 s) » and « too old (3 s) » on the card.
        assertEquals(
            "Battery level used: 80 % (estimate ± 7 points)",
            VoltTripResume.levelText(app, ResumeLevel.Used(80.0, DataOrigin.ESTIMATED, 2_000L, 6.5)),
        )
        assertEquals(
            "The battery level will be asked: the last estimate, 80 %, is too uncertain (± 9 points)",
            VoltTripResume.levelText(app, ResumeLevel.Asked(80.0, 3_000L, 9.0)),
        )
    }

    @Test
    fun aPlanScreenDroppedAfterADeathEndsNeitherTheTripNorItsChargers() {
        // Campaign 5, N1: relaunched from the recent apps, MwmActivity.onResumeFragments closes the plan screen
        // Android gave back (onPlanningCancelled) before the trip is restored: nothing of this process' trip.
        prefs.edit(commit = true) { putString("volt_trip_snapshot", trip(TripSnapshot.Status.CHARGING).toJson()) }
        VoltDriverChoices.restore(app, "49.8940,2.2960", listOf("FRORVP8001"), listOf("FRIZFPFAST555"))
        VoltDriverChoices.choices.clear() // the death: memory only
        VoltTripResume.onPlanningClosed()
        assertEquals("trip-amiens", saved().tripId)
        assertTrue(VoltDriverChoices.forDestination(app, "49.8940,2.2960"))
        assertEquals(setOf("FRORVP8001"), VoltDriverChoices.choices.pinned)
        assertEquals(setOf("FRIZFPFAST555"), VoltDriverChoices.choices.excluded)
        VoltDriverChoices.clear(app)
        assertNull(prefs.getString("volt_driver_choices", null))
    }
}
