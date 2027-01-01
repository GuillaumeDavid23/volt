package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.SocEstimator
import fr.hexoria.volt.ev.garage.ManualLevels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** VoltNav closed on the road and opened again further on: the level the trip goes on with. */
class TripTakenUpTest {
    private var now = 1_000_000_000_000L
    private val home = SocEstimator.Position(48.0, 2.0)

    private fun estimator() = SocEstimator({ 0.15 * it.lengthKm }, { 46.0 }, { now })

    /** Emulator, 29/12: killed on the road, opened again 15 km further, « Reprendre » had no level to go on with. */
    @Test
    fun aTripTakenUpFurtherOnKeepsItsLevel() {
        // 60 km driven first: what following them left unsure is not a doubt on the time closed.
        val e = estimator().apply {
            anchor(ManualVehicleDataProvider { now }.apply { enter(90.0) }.lastBattery!!)
            onFix(0.0, now, home)
            repeat(36 * 60) {
                now += 1000
                onFix(100 / 3.6, now)
            }
        }
        val before = e.lastBattery!!
        for ((km, minutes) in listOf(5 to 3, 5 to 8, 15 to 9, 20 to 12, 20 to 15)) {
            val seen = SocEstimator.Seen(home, now)
            val saved = before.copy(timestampMs = now)
            now += minutes * 60_000L
            val again = estimator().apply {
                resume(saved, seen)
                onFix(25.0, now, SocEstimator.Position(home.lat + km / 111.195, home.lon))
            }
            fun level() = again.lastBattery!!
            val hold = ResumeLevelHold.decide(level(), level().usableAt(now) && again.carriesOn(level()), now)
            assertTrue("$km km: ${hold.level}", hold.level is ResumeLevel.Used)
            assertTrue("$km km: nothing to ask yet", again.awaitsWay)
            fun used() = (hold.input(level(), true, now) as BatteryInput.Use).socPercent
            val real = before.socPercent - km * 1.1 * 0.15 / 46 * 100
            // The route does not tell: the trip still goes on, never on a better level, and it is said.
            again.wayDriven(km * 0.5)
            assertTrue("$km km: ${used()} for $real", level().toConfirm && used() in real - 2..real)
            again.wayDriven(km * 1.1)
            assertFalse(level().toConfirm)
            assertFalse(again.awaitsWay)
            // Slowly enough for a stop, that time stays unseen.
            val moving = km * 60.0 / minutes > 50
            assertTrue("$km km: and for the rest of the trip", !moving || again.carriesOn(level()))
            assertTrue("$km km: ${used()} for $real", used() in real - 2..real + 0.1)
        }
    }

    /** The card said 80 % before the first position, which then came far away: that level never comes back. */
    @Test
    fun aLevelLostSinceTheCardIsAsked() {
        val card = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0)
        val hold = ResumeLevelHold.decide(card, true, now)
        now += 60_000L
        fun asked(level: BatteryState, usable: Boolean) =
            hold.input(level, usable, now) ?: BatteryInput.choose(level, usable, assumeFull = false)
        assertEquals(BatteryInput.Ask(60.0, DataOrigin.ESTIMATED), asked(card.copy(socPercent = 60.0), false))
        assertEquals(BatteryInput.Ask(80.0, DataOrigin.ESTIMATED), asked(card.copy(toConfirm = true), false))
        assertEquals(BatteryInput.Use(60.0, DataOrigin.ESTIMATED), asked(card.copy(socPercent = 60.0), true))

        // The same, played: 12 km further in 25 min, slow enough for a stop.
        val seen = SocEstimator.Seen(home, now)
        val saved = card.copy(timestampMs = now)
        now += 25 * 60_000L
        val e = estimator().apply { resume(saved, seen) }
        val early = ResumeLevelHold.decide(card, true, now)
        onFar(e, 12.0)
        val level = e.lastBattery!!
        val input = early.input(level, level.usableAt(now), now)
            ?: BatteryInput.choose(level, level.usableAt(now), assumeFull = false)
        assertTrue("$level: $input", input is BatteryInput.Ask)
    }

    private fun onFar(e: SocEstimator, km: Double) =
        e.onFix(25.0, now, SocEstimator.Position(home.lat + km / 111.195, home.lon))

    /** Closed twice in a row on the road, the trip taken up in between. */
    @Test
    fun aTripTakenUpTwiceKeepsItsLevel() {
        var level = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0, unseenPoints = 2.0)
        var at = home
        for (km in listOf(5, 15, 20, 15)) {
            val seen = SocEstimator.Seen(at, now)
            val saved = ManualLevels.EMPTY.leave("kona", level.copy(timestampMs = now), seen).encode(now)
            now += km * 36_000L // 100 km/h
            at = SocEstimator.Position(at.lat + km / 111.195 / 1.1, at.lon)
            val levels = ManualLevels.decode(saved)
            val e = estimator().apply {
                resume(levels.estimateAfterRestart("kona", null, now)!!, levels.seenAt("kona"))
                onFix(25.0, now, at)
            }
            assertTrue("$km km: ${e.lastBattery}", e.lastBattery!!.usableAt(now) && e.carriesOn(e.lastBattery!!))
            e.wayDriven(km.toDouble())
            assertFalse(e.lastBattery!!.toConfirm)
            val expected = level.socPercent - km * 0.15 / 46 * 100
            level = e.lastBattery!!
            assertEquals("$km km", expected, level.socPercent, 0.15)
        }
    }

    /** Little way for the time closed: there may have been a charge, that time stays unseen. */
    @Test
    fun aStopWhileClosedIsNotForgotten() {
        val level = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0)
        val seen = SocEstimator.Seen(home, now)
        now += 11 * 60_000L
        val e = estimator().apply {
            resume(level, seen)
            onFix(25.0, now, SocEstimator.Position(home.lat + 5 / 111.195, home.lon))
            wayDriven(6.0)
        }
        assertFalse(e.carriesOn(e.lastBattery!!))
        assertTrue(e.lastBattery!!.uncertaintyPoints!! > 7)
        // Nobody took the trip up: after a while the driver is asked.
        val alone = estimator().apply {
            resume(level.copy(timestampMs = now), SocEstimator.Seen(home, now))
            now += 5 * 60_000L
            onFix(25.0, now, SocEstimator.Position(home.lat + 5 / 111.195, home.lon))
        }
        assertTrue(alone.awaitsWay)
        now += 4 * 60_000L
        assertFalse(alone.awaitsWay)
        assertTrue(alone.lastBattery!!.toConfirm)
    }

    /** Emulator: the resume card is read before the first position, when only the time closed is known. */
    @Test
    fun theCardReadBeforeAnyPositionKeepsTheLevel() {
        for (closures in listOf(listOf(5, 15), listOf(15), listOf(20), listOf(5, 20, 15))) {
            var level = BatteryState(87.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.2, unseenPoints = 2.2)
            var at = home
            for (km in closures) {
                val label = "$closures, $km km"
                val saved = ManualLevels.EMPTY.leave("kona", level.copy(timestampMs = now), SocEstimator.Seen(at, now))
                val text = saved.encode(now)
                now += km * 33_333L // 108 km/h
                at = SocEstimator.Position(at.lat + km / 111.195 / 1.1, at.lon)
                val levels = ManualLevels.decode(text)
                val e = estimator().apply {
                    resume(levels.estimateAfterRestart("kona", null, now)!!, levels.seenAt("kona"))
                }
                fun shown() = e.lastBattery!!
                fun usable() = shown().usableAt(now)
                val hold = ResumeLevelHold.decide(shown(), usable() && e.carriesOn(shown()), now)
                assertTrue("$label: ${hold.level}", hold.level is ResumeLevel.Used)
                now += 5_000L
                e.onFix(0.0, now, at)
                e.wayDriven(km.toDouble())
                val real = level.socPercent - km * 0.15 / 46 * 100
                val used = (hold.input(shown(), usable(), now) as BatteryInput.Use).socPercent
                assertTrue("$label: $used for $real", used in real - 0.2..real + 1.1)
                assertTrue(label, e.carriesOn(shown()) && !shown().toConfirm)
                level = shown()
            }
        }
    }

    /** Emulator: the first position is the one from before the closure, with its old time or given again as new. */
    @Test
    fun anOldPositionFirstChangesNothing() {
        for (km in listOf(5, 15, 20)) {
            for (offKm in listOf(0.0, 0.8)) {
                for (old in listOf(true, false)) {
                    val label = "$km km, $offKm km off, old time $old"
                    val saved =
                        BatteryState(87.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.2, unseenPoints = 2.2)
                    val closedAt = now
                    now += km * 33_333L // 108 km/h
                    val e = estimator().apply { resume(saved, SocEstimator.Seen(home, closedAt)) }
                    val before = SocEstimator.Position(home.lat + offKm / 111.195, home.lon)
                    repeat(3) {
                        now += 1000
                        e.onFix(0.0, if (old) closedAt + it else now, before)
                    }
                    fun shown() = e.lastBattery!!
                    fun usable() = shown().usableAt(now)
                    val hold = ResumeLevelHold.decide(shown(), usable() && e.carriesOn(shown()), now)
                    assertTrue("$label: ${hold.level}", hold.level is ResumeLevel.Used)
                    val at = SocEstimator.Position(home.lat + km / 111.195 / 1.1, home.lon)
                    repeat(3) {
                        now += 1000
                        e.onFix(0.0, now, at)
                    }
                    assertTrue("$label: the route will tell", shown().toConfirm && e.awaitsWay)
                    e.wayDriven(km.toDouble())
                    val real = saved.socPercent - km * 0.15 / 46 * 100
                    assertEquals(label, real, shown().socPercent, 0.15)
                    assertEquals(label, real, (hold.input(shown(), usable(), now) as BatteryInput.Use).socPercent, 1.1)
                    assertTrue(label, e.carriesOn(shown()) && !shown().toConfirm)
                }
            }
        }
    }

    /** A position far off for one second takes nothing off for good; nor does a car really found where it was. */
    @Test
    fun aWrongPositionJustOpenedIsForgotten() {
        val saved = BatteryState(87.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.2, unseenPoints = 2.2)
        val seen = SocEstimator.Seen(home, now)
        now += 8 * 60_000L
        val e = estimator().apply { resume(saved, seen) }
        for (km in listOf(0.0, 15.0, 0.0, 0.0)) {
            now += 1000
            e.onFix(0.0, now, SocEstimator.Position(home.lat + km / 111.195, home.lon))
        }
        val level = e.lastBattery!!
        assertEquals(87.0, level.socPercent, 0.01)
        assertTrue("$level", e.carriesOn(level) && !level.toConfirm)
    }

    /** No position comes: after a while the level is lost, and the one of the card with it. */
    @Test
    fun withoutAnyPositionTheLevelIsAsked() {
        val saved = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.2, unseenPoints = 2.2)
        val seen = SocEstimator.Seen(home, now)
        now += 14 * 60_000L
        val e = estimator().apply { resume(saved, seen) }
        val card = e.lastBattery!!
        assertTrue("shown as to confirm", card.toConfirm && !e.lastBattery!!.isStale(now))
        val hold = ResumeLevelHold.decide(card, card.usableAt(now) && e.carriesOn(card), now)
        assertTrue(hold.level is ResumeLevel.Used)
        now += 4 * 60_000L
        e.refresh()
        val late = e.lastBattery!!
        val input = hold.input(late, late.usableAt(now), now) ?: BatteryInput.choose(late, late.usableAt(now), false)
        assertTrue("$late", !late.usableAt(now) && input is BatteryInput.Ask)
    }

    private fun waitingForDistance(): SocEstimator {
        val saved = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0)
        val seen = SocEstimator.Seen(home, now)
        now += 9 * 60_000L
        return estimator().apply {
            resume(saved, seen)
            onFix(25.0, now, SocEstimator.Position(home.lat + 15.0 / 111.195, home.lon))
            assertTrue(awaitsWay)
        }
    }

    @Test
    fun aLateDistanceCannotChangeANewerReading() {
        val e = waitingForDistance()
        now += 1000L
        e.anchor(ManualVehicleDataProvider { now }.apply { enter(65.0) }.lastBattery!!)
        assertFalse(e.awaitsWay)
        e.wayDriven(16.5)
        assertEquals(65.0, e.lastBattery!!.socPercent, 0.001)
    }

    @Test
    fun anotherVehicleDoesNotInheritThePendingDistance() {
        val e = waitingForDistance()
        e.resume(BatteryState(55.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0))
        assertFalse(e.awaitsWay)
        e.wayDriven(16.5)
        assertEquals(55.0, e.lastBattery!!.socPercent, 0.001)
    }

    @Test
    fun clearingTheVehicleForgetsItsPositionAndDistance() {
        val e = waitingForDistance()
        e.clear()
        assertFalse(e.awaitsWay)
        assertTrue(e.lastSeen == null)
    }

    @Test
    fun anInvalidDistanceLeavesTheRealOnePending() {
        val e = waitingForDistance()
        val before = e.lastBattery!!.socPercent
        e.wayDriven(Double.NaN)
        assertTrue(e.awaitsWay)
        assertEquals(before, e.lastBattery!!.socPercent, 0.001)
        e.wayDriven(16.5)
        assertFalse(e.awaitsWay)
        assertFalse(e.lastBattery!!.toConfirm)
    }
}
