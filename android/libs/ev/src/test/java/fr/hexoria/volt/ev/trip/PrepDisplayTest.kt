package fr.hexoria.volt.ev.trip

import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargeStop
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.charge.ChargeEta
import fr.hexoria.volt.ev.charge.ChargeReading
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.ChargingCar
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.ui.EnergyStrip
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Display choices of the preparation sheet, the comparison and the charging screen (Alpha 4.5). */
class PrepDisplayTest {
    private fun stop(id: String, km: Double, driveS: Double, driver: Boolean = false) = TripStop(
        ChargeStop(
            StationOnRoute(ChargingStation(id, id, 0.0, 0.0, 150.0, setOf(Connector.CCS), source = "t"), km, 0.0),
            15.0,
            80.0,
            30 * 60.0,
        ),
        driveS,
        driver,
    )

    private fun sheet(stops: List<TripStop>, steps: List<TripSheet.Step>): TripSheet {
        val option = TripOption(
            TripOptionId(1, 0),
            true,
            3 * 3600.0,
            300.0,
            stops,
            21.0,
            true,
            Money.unknown("price"),
            TollInfo.Unknown,
            true,
        )
        return TripSheet(option, emptyList(), steps)
    }

    @Test
    fun aTripWithoutChargeIsOneDirectLine() {
        val s = sheet(emptyList(), listOf(TripSheet.Step.Departure(82.0), TripSheet.Step.Arrival(21.0)))
        val e = PrepEnergy.of(s, 82.0, 0L)
        assertEquals(PrepEnergy.Direct(82.0, 21.0), e)
    }

    @Test
    fun aDriverChargerTheTripDoesNotNeedDrawsNoStrip() {
        val own = stop("own", 120.0, 3600.0, driver = true)
        val s = sheet(listOf(own), listOf(TripSheet.Step.Charge(own, "Own", useful = false)))
        assertTrue(PrepEnergy.of(s, null, 0L) is PrepEnergy.Direct)
    }

    @Test
    fun chargesDrawTheStripAndNameTheFirstOne() {
        val a = stop("a", 150.0, 5400.0)
        val b = stop("b", 75.0, 2700.0)
        // Steps are in route order: b (75 km) first.
        val steps = listOf(TripSheet.Step.Charge(b, "B", true), TripSheet.Step.Charge(a, "A", true))
        val e = PrepEnergy.of(sheet(listOf(b, a), steps), 95.0, 1_000L) as PrepEnergy.WithCharges
        assertEquals(2, e.strip.chargeCount)
        assertEquals(EnergyStrip.of(300.0, listOf(75.0, 150.0)), e.strip)
        assertEquals("B", e.first.name)
        assertEquals(1_000L + 2700 * 1000L, e.firstArrivalMs)
        assertEquals(95.0, e.departureSocPercent!!, 0.0)
        assertEquals(21.0, e.arrivalSocPercent!!, 0.0)
    }

    @Test
    fun comparisonGoesTwoByTwoWithALargeFont() {
        assertEquals(4, RouteCardGrid.columns(1.0f, 380))
        assertEquals(4, RouteCardGrid.columns(1.15f, 380))
        assertEquals(2, RouteCardGrid.columns(1.3f, 380))
        assertEquals(2, RouteCardGrid.columns(2.0f, 600))
        assertEquals(2, RouteCardGrid.columns(1.0f, 280))
    }

    private val e208 = VehicleProfile.PEUGEOT_E208_2020
    private val car = ChargingCar(e208.usableCapacityKwh, e208.dcCurve, e208.maxAcKw)
    private val min = 60_000L
    private val start = 1_000_000L

    private fun session() = ChargeSession(car, ChargerKind.DC, 100.0, ChargeStart(20.0, 2.0, start), 80.0)

    @Test
    fun withoutAReadingTheScreenSaysEstimateWithItsPoints() {
        val s = session()
        val now = start + 10 * min
        val v = ChargeScreen.of(s, null, now)
        val p = s.progressAt(now)
        assertEquals(ChargeScreen.Basis.ESTIMATED, v.basis)
        assertTrue(v.isEstimate)
        assertEquals(p.socPercent.roundToInt(), v.socPercent)
        assertTrue(v.uncertaintyPoints!! >= 1)
        val eta = v.eta as ChargeEta.Minutes
        assertEquals(ChargeEta.of(p.socPercent, 80.0, p.remainingMin), eta)
        assertEquals(now + eta.minutes * min, v.departureMs)
    }

    @Test
    fun aLevelTypedBeforePluggingInIsTheStartNotAReading() {
        val typed = BatteryState(20.0, start - min, DataOrigin.MANUAL)
        assertEquals(ChargeScreen.Basis.ESTIMATED, ChargeScreen.of(session(), typed, start + 5 * min).basis)
    }

    @Test
    fun simulatedOrFutureLevelsAreNeverReadings() {
        val now = start + 5 * min
        val simulated = BatteryState(60.0, now, DataOrigin.SIMULATED)
        val future = BatteryState(60.0, now + min, DataOrigin.MEASURED)
        assertEquals(ChargeScreen.Basis.ESTIMATED, ChargeScreen.of(session(), simulated, now).basis)
        assertEquals(ChargeScreen.Basis.ESTIMATED, ChargeScreen.of(session(), future, now).basis)
    }

    @Test
    fun aMeasureDuringTheChargeGivesTheTimeFromThatLevel() {
        val s = session()
        val now = start + 10 * min
        val measured = BatteryState(50.0, now, DataOrigin.MEASURED)
        val v = ChargeScreen.of(s, measured, now)
        assertEquals(ChargeScreen.Basis.MEASURED, v.basis)
        assertEquals(50, v.socPercent)
        assertNull(v.uncertaintyPoints)
        val expected = ChargeEta.of(50.0, 80.0, s.minutesBetween(50.0, 80.0))
        assertEquals(expected, v.eta)
    }

    @Test
    fun aTypedLevelCountsFromTheTimeItWasTyped() {
        val s = session()
        val typedAt = start + 10 * min
        val typed = BatteryState(50.0, typedAt, DataOrigin.MANUAL)
        val atTyping = ChargeScreen.of(s, typed, typedAt).eta as ChargeEta.Minutes
        val later = ChargeScreen.of(s, typed, typedAt + 5 * min)
        assertEquals(ChargeScreen.Basis.TYPED, later.basis)
        assertEquals(typedAt, later.levelAtMs)
        assertEquals(atTyping.minutes - 5.0, (later.eta as ChargeEta.Minutes).minutes.toDouble(), 1.0)
        // The level goes on from the one typed, and is then said to be an estimate.
        assertTrue("${later.socPercent}", later.socPercent > 52)
        assertTrue(later.isEstimate)
        assertFalse(ChargeScreen.of(s, typed, typedAt).isEstimate)
        // Kept by the session, it no longer needs the reading, which is forgotten after half an hour.
        s.observe(ChargeReading(50.0, typedAt, measured = false))
        assertEquals(later, ChargeScreen.of(s, null, typedAt + 5 * min))
    }

    @Test
    fun aLostAdapterLeavesAnEstimateFromItsLastReading() {
        val s = session()
        val read = ChargeReading(50.0, start + 10 * min, measured = true)
        s.observe(read)
        val v = ChargeScreen.of(s, null, start + 15 * min)
        assertEquals(ChargeScreen.Basis.ESTIMATED, v.basis)
        assertEquals(read, v.measuredBefore)
        assertTrue("${v.socPercent}", v.socPercent > 52)
        // Back again: the measure is shown, and the same charge goes on.
        val back = BatteryState(55.0, start + 16 * min, DataOrigin.MEASURED)
        assertEquals(55, ChargeScreen.of(s, back, start + 16 * min).socPercent)
        assertEquals(start, s.startMs)
    }

    @Test
    fun aMeasureAtTheTargetSaysReachedWithoutDeparture() {
        val now = start + 30 * min
        val v = ChargeScreen.of(session(), BatteryState(81.0, now, DataOrigin.MEASURED), now)
        assertEquals(ChargeEta.Reached, v.eta)
        assertNull(v.departureMs)
    }

    @Test
    fun timeLeftSplitsInHoursAndMinutes() {
        assertEquals(ChargeScreen.Duration(0, 15), ChargeScreen.split(15))
        assertEquals(ChargeScreen.Duration(1, 5), ChargeScreen.split(65))
        assertEquals(ChargeScreen.Duration(2, 0), ChargeScreen.split(120))
        assertEquals(ChargeScreen.Duration(0, 0), ChargeScreen.split(-3))
    }
}
