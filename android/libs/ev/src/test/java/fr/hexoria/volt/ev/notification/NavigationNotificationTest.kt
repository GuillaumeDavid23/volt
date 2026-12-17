package fr.hexoria.volt.ev.notification

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationNotificationTest {
    private object Labels : NavigationNotificationLabels {
        override val navigating = "Navigating"

        override fun maneuver(maneuver: Maneuver, roundaboutExit: Int): String? = when (maneuver) {
            Maneuver.NONE -> null
            Maneuver.ENTER_ROUNDABOUT -> "Roundabout, exit $roundaboutExit"
            else -> maneuver.name
        }

        override fun arrival(clock: String) = "Arrival $clock"

        override fun duration(seconds: Int) = "${seconds / 60} min"

        override fun clock(epochMs: Long) = "T${epochMs / 1000}"

        override fun onStreet(street: String) = "On $street"

        override fun then(instruction: String, street: String?) = "Then $instruction" + (street?.let { " / $it" } ?: "")
    }

    private val full = NavigationSnapshot(
        distanceToManeuver = "300 m",
        maneuver = Maneuver.TURN_RIGHT,
        nextStreet = "Rue de Rivoli",
        currentStreet = "Quai du Louvre",
        remainingDistance = "12 km",
        remainingSeconds = 900,
        completionPercent = 42.7,
        nowMs = 1_000_000L,
    )

    @Test
    fun maneuverAndDistanceComeFirst() {
        val c = NavigationNotificationFormatter.format(full, Labels)
        assertEquals("300 m · TURN_RIGHT", c.title)
        assertEquals("Rue de Rivoli", c.text)
        assertEquals("300 m", c.chip)
    }

    @Test
    fun summaryHasArrivalTimeLeftAndDistanceLeft() {
        val c = NavigationNotificationFormatter.format(full, Labels)
        // 1 000 000 ms + 900 s = 1 900 000 ms.
        assertEquals("Arrival T1900 · 15 min · 12 km", c.summary)
        assertEquals(42, c.progressPercent)
    }

    @Test
    fun unknownValuesAreLeftOutNotFaked() {
        val c = NavigationNotificationFormatter.format(
            full.copy(remainingSeconds = 0, remainingDistance = " ", completionPercent = Double.NaN),
            Labels,
        )
        assertNull(c.summary)
        assertNull(c.progressPercent)

        val noTime = NavigationNotificationFormatter.format(full.copy(remainingSeconds = null), Labels)
        assertEquals("12 km", noTime.summary)
    }

    @Test
    fun unnamedNextStreetFallsBackToCurrentStreet() {
        val c = NavigationNotificationFormatter.format(full.copy(nextStreet = ""), Labels)
        assertEquals("On Quai du Louvre", c.text)
        val none = NavigationNotificationFormatter.format(full.copy(nextStreet = null, currentStreet = null), Labels)
        assertNull(none.text)
    }

    @Test
    fun titleNeverEmpty() {
        val c = NavigationNotificationFormatter.format(
            full.copy(distanceToManeuver = null, maneuver = Maneuver.NONE),
            Labels,
        )
        assertEquals("Navigating", c.title)
        assertNull(c.chip)
        assertEquals("Navigating", NavigationNotificationFormatter.initial(Labels).title)
    }

    @Test
    fun roundaboutExitIsPassed() {
        val c = NavigationNotificationFormatter.format(
            full.copy(maneuver = Maneuver.ENTER_ROUNDABOUT, roundaboutExit = 2),
            Labels,
        )
        assertEquals("300 m · Roundabout, exit 2", c.title)
    }

    @Test
    fun thenLineOnlyForARealFollowingTurn() {
        val withThen = full.copy(thenManeuver = Maneuver.TURN_LEFT, thenStreet = "Rue du Bac")
        assertEquals("Then TURN_LEFT / Rue du Bac", NavigationNotificationFormatter.format(withThen, Labels).thenLine)
        assertNull(NavigationNotificationFormatter.format(full.copy(thenManeuver = Maneuver.STRAIGHT), Labels).thenLine)
        assertNull(NavigationNotificationFormatter.format(full, Labels).thenLine)
    }

    @Test
    fun progressIsClampedAndPointsSanitized() {
        val c = NavigationNotificationFormatter.format(
            full.copy(completionPercent = 140.0),
            Labels,
            progressPoints = listOf(80, -1, 30, 80, 101),
        )
        assertEquals(100, c.progressPercent)
        assertEquals(listOf(30, 80), c.progressPoints)
        assertNull(NavigationNotificationFormatter.format(full.copy(completionPercent = -3.0), Labels).progressPercent)
    }

    @Test
    fun carDirectionNamesAreMapped() {
        assertEquals(Maneuver.TURN_RIGHT, Maneuver.fromCarDirection("TurnRight"))
        assertEquals(Maneuver.EXIT_LEFT, Maneuver.fromCarDirection("ExitHighwayToLeft"))
        assertEquals(Maneuver.ARRIVE, Maneuver.fromCarDirection("ReachedYourDestination"))
        assertEquals(Maneuver.NONE, Maneuver.fromCarDirection("SomethingNew"))
    }

    @Test
    fun gateSkipsIdenticalAndThrottlesMinorChanges() {
        val gate = NotificationUpdateGate(minIntervalMs = 1000)
        assertTrue(gate.shouldPost("a", "turn1", nowMs = 0))
        assertFalse("identical content", gate.shouldPost("a", "turn1", nowMs = 300))
        assertFalse("too soon", gate.shouldPost("b", "turn1", nowMs = 500))
        assertTrue(gate.shouldPost("b", "turn1", nowMs = 1000))
        assertFalse("identical, long after", gate.shouldPost("b", "turn1", nowMs = 6000))
        assertTrue("new maneuver bypasses the interval", gate.shouldPost("c", "turn2", nowMs = 6100))
        assertTrue("user action", gate.shouldPost("c", "turn2", nowMs = 6200, force = true))
        gate.reset()
        assertTrue("first post after reset", gate.shouldPost("c", "turn2", nowMs = 6300))
    }

    @Test
    fun simulatedDataNeverReachesProduction() {
        val now = 10_000_000L
        val event = EvNotificationEvent.BatteryAlert(
            EvNotificationEvent.BatteryAlert.Level.LOW,
            15,
            DataOrigin.SIMULATED,
            now,
        )
        assertEquals(
            EvNotificationDecision.Hide(EvNotificationDecision.Reason.SIMULATED_IN_PRODUCTION),
            EvNotificationPolicy.decide(event, now, allowSimulated = false),
        )
        assertEquals(
            EvNotificationDecision.Show(EvValueLabel.SIMULATED),
            EvNotificationPolicy.decide(event, now, allowSimulated = true),
        )
    }

    @Test
    fun staleReadingsAreHidden() {
        val now = 10_000_000L
        val event = EvNotificationEvent.BatteryAlert(
            EvNotificationEvent.BatteryAlert.Level.CRITICAL,
            5,
            DataOrigin.MEASURED,
            now - BatteryState.DEFAULT_MAX_AGE_MS - 1,
        )
        assertEquals(
            EvNotificationDecision.Hide(EvNotificationDecision.Reason.STALE),
            EvNotificationPolicy.decide(event, now, allowSimulated = true),
        )
    }

    @Test
    fun modelOutputsAreLabelledEstimatedEvenFromMeasuredSoc() {
        val now = 10_000_000L
        val range = EvNotificationEvent.RangeEstimate(180, DataOrigin.MEASURED, now)
        val stop = EvNotificationEvent.NextChargingStop("Ionity", "42 km", 18, DataOrigin.MEASURED, now)
        val alert = EvNotificationEvent.BatteryAlert(
            EvNotificationEvent.BatteryAlert.Level.LOW,
            15,
            DataOrigin.MEASURED,
            now,
        )
        assertEquals(
            EvNotificationDecision.Show(EvValueLabel.ESTIMATED),
            EvNotificationPolicy.decide(range, now, false),
        )
        assertEquals(EvNotificationDecision.Show(EvValueLabel.ESTIMATED), EvNotificationPolicy.decide(stop, now, false))
        assertEquals(EvNotificationDecision.Show(EvValueLabel.MEASURED), EvNotificationPolicy.decide(alert, now, false))
    }
}

class NavigationNotificationTripTest {
    private val labels = object : NavigationNotificationLabels {
        override fun maneuver(maneuver: Maneuver, roundaboutExit: Int): String? = maneuver.name
        override fun arrival(clock: String) = "Arrival $clock"
        override fun duration(seconds: Int) = "${seconds / 60} min"
        override fun clock(epochMs: Long) = "T${epochMs / 1000}"
        override fun onStreet(street: String) = "On $street"
        override fun then(instruction: String, street: String?) = "Then $instruction"
        override val navigating = "Navigating"
    }

    private val snapshot = NavigationSnapshot(
        distanceToManeuver = "300 m",
        maneuver = Maneuver.TURN_RIGHT,
        nextStreet = "Rue de Rivoli",
        remainingDistance = "612 km",
        remainingSeconds = 600,
        completionPercent = 10.0,
        nowMs = 0L,
    )

    @Test
    fun arrivalAndTimeLeftIncludePlannedCharging() {
        val c = NavigationNotificationFormatter.format(
            snapshot.copy(chargeSeconds = 1200, destination = "Royan", energyLines = listOf("62 % → 18 %", " ")),
            labels,
        )
        assertEquals("Arrival T1800 · 30 min · 612 km", c.summary)
        assertEquals(listOf("Royan · Arrival T1800", "62 % → 18 %"), c.details)
        assertEquals("Rue de Rivoli\nRoyan · Arrival T1800\n62 % → 18 %", c.expandedText)
    }

    @Test
    fun noDestinationNoDetails() {
        val c = NavigationNotificationFormatter.format(snapshot, labels)
        assertEquals(emptyList<String>(), c.details)
        assertEquals("Arrival T600 · 10 min · 612 km", c.summary)
    }
}
