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

/** The way driven with VoltNav closed, told by the route once another level took the place of the one it corrects. */
class LateDistanceTest {
    private var now = 1_000_000_000_000L
    private val home = SocEstimator.Position(48.0, 2.0)
    private val saved = BatteryState(80.0, now, DataOrigin.ESTIMATED, uncertaintyPoints = 2.0, unseenPoints = 2.0)

    private fun far(km: Double) = SocEstimator.Position(home.lat + km / 111.195, home.lon)

    private fun estimator() = SocEstimator({ 0.15 * it.lengthKm }, { 46.0 }, { now })

    /** Opened again after [km] of road, nothing else known yet. */
    private fun reopened(km: Double): SocEstimator {
        val seen = SocEstimator.Seen(home, now)
        now += (km * 33_333).toLong() // 108 km/h
        return estimator().apply { resume(saved, seen) }
    }

    private fun SocEstimator.type(level: Double) =
        anchor(ManualVehicleDataProvider { now }.apply { enter(level) }.lastBattery!!)

    /** The position of before the closure, with its old time or as new, then the true one. */
    private fun SocEstimator.found(km: Double, old: Boolean?) {
        if (old != null) {
            onFix(0.0, if (old) now - 500_000L else now, home)
            now += 1000
        }
        repeat(2) {
            onFix(0.0, now, far(km))
            now += 1000
        }
    }

    private fun assertTyped(label: String, e: SocEstimator) {
        val level = e.lastBattery!!
        assertEquals(label, 65.0, level.socPercent, 0.05)
        assertFalse(label, level.toConfirm || e.awaitsWay)
        assertTrue("$label: $level", level.usableAt(now) && e.carriesOn(level))
    }

    @Test
    fun aLevelTypedAfterThePositionStays() {
        for (km in listOf(5.0, 15.0, 20.0)) {
            for (old in listOf(null, true, false)) {
                val e = reopened(km)
                e.found(km, old)
                assertTrue(e.awaitsWay)
                e.type(65.0)
                e.wayDriven(km * 1.1)
                assertTyped("$km km, old position $old", e)
                now += 1000
                e.found(km, null)
                e.wayDriven(km * 1.1)
                assertTyped("$km km, old position $old, later", e)
            }
        }
    }

    @Test
    fun aLevelTypedBeforeAnyPositionStays() {
        val parked = SocEstimator.Stood(home, now - 60_000L)
        for (km in listOf(5.0, 15.0, 20.0)) {
            for (old in listOf(null, true, false)) {
                for (stood in listOf(null, parked)) {
                    val e = reopened(km)
                    e.type(65.0)
                    now += 1000
                    if (old != null) e.onFix(0.0, if (old) now - 500_000L else now, home, stood)
                    now += 1000
                    e.onFix(0.0, now, far(km), stood)
                    e.wayDriven(km * 1.1)
                    assertTyped("$km km, old position $old, $stood", e)
                }
            }
        }
    }

    /** Typed, then no position for a while: that way is not the one of the trip, which cannot make it sure. */
    @Test
    fun theTripDoesNotConfirmAWayDrivenSinceTheLevelWasTyped() {
        val stood = SocEstimator.Stood(home, now - 60_000L)
        val e = reopened(15.0)
        e.type(65.0)
        now += 10 * 60_000L
        e.onFix(25.0, now, far(15.0), stood)
        e.wayDriven(16.5)
        assertTrue("${e.lastBattery}", e.lastBattery!!.toConfirm && !e.awaitsWay)
    }

    /** A tunnel just after the level was typed is a way driven, not an old position. */
    @Test
    fun aTunnelJustAfterTheLevelIsCounted() {
        val e = estimator().apply { type(65.0) }
        e.onFix(25.0, now, home)
        now += 80_000L
        e.onFix(25.0, now, far(2.0))
        assertEquals(65 - 2 * 0.15 / 46 * 100, e.lastBattery!!.socPercent, 0.05)
    }

    @Test
    fun theDistanceToldTwiceCountsOnce() {
        val e = reopened(15.0)
        e.found(15.0, false)
        e.wayDriven(16.5)
        val level = e.lastBattery!!.socPercent
        assertEquals(80 - 16.5 * 0.15 / 46 * 100, level, 0.15)
        e.wayDriven(16.5)
        e.wayDriven(20.0)
        assertEquals(level, e.lastBattery!!.socPercent, 0.001)
    }

    /** Taken up again while the first distance is still awaited, then found 5 km further. */
    @Test
    fun aSecondClosureDoesNotTakeTheDistanceOfTheFirst() {
        val e = reopened(15.0)
        e.found(15.0, null)
        now += 1000
        val again = saved.copy(socPercent = 74.0, timestampMs = now)
        val seen = SocEstimator.Seen(far(15.0), now)
        now += 5 * 33_333L
        e.resume(again, seen)
        e.wayDriven(16.5)
        assertEquals(74.0, e.lastBattery!!.socPercent, 0.001)
        e.found(20.0, null)
        e.wayDriven(5.5)
        assertEquals(74 - 5.5 * 0.15 / 46 * 100, e.lastBattery!!.socPercent, 0.15)
        assertFalse(e.lastBattery!!.toConfirm)
    }

    /** Another vehicle while the distance is awaited, then the first one again: each keeps its own level. */
    @Test
    fun theFirstVehicleComesBackWithItsLevel() {
        val e = reopened(15.0)
        e.found(15.0, null)
        val left = ManualLevels.EMPTY.leave("kona", e.lastBattery, e.lastSeen)
        val level = e.lastBattery!!
        e.clear()
        e.resume(saved.copy(socPercent = 55.0, timestampMs = now))
        e.wayDriven(16.5)
        assertEquals(55.0, e.lastBattery!!.socPercent, 0.001)
        e.clear()
        e.resume(left.levelOf("kona", now)!!.asEstimate())
        e.wayDriven(16.5)
        assertEquals(level.socPercent, e.lastBattery!!.socPercent, 0.001)
        assertTrue("its doubt too", e.lastBattery!!.toConfirm)
    }
}
