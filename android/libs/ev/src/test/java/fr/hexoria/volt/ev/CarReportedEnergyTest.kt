package fr.hexoria.volt.ev

import fr.hexoria.volt.ev.CarReportedEnergy.RawStatus
import fr.hexoria.volt.ev.CarReportedEnergy.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarReportedEnergyTest {
    private val now = 1_000_000L

    @Test
    fun freshValidBatteryIsShown() {
        val r = CarReportedEnergy.batteryPercent(RawStatus.SUCCESS, 54.4f, now - 1_000, now)
        assertEquals(Status.OK, r.status)
        assertEquals(54.4, r.value!!, 0.01)
    }

    @Test
    fun boundsAreInclusive() {
        assertEquals(Status.OK, CarReportedEnergy.batteryPercent(RawStatus.SUCCESS, 0f, now, now).status)
        assertEquals(Status.OK, CarReportedEnergy.batteryPercent(RawStatus.SUCCESS, 100f, now, now).status)
        assertEquals(Status.OK, CarReportedEnergy.rangeKm(RawStatus.SUCCESS, 0f, now, now).status)
    }

    @Test
    fun impossibleValuesAreInvalid() {
        for (v in listOf(-0.1f, 100.1f, Float.NaN, Float.POSITIVE_INFINITY, null)) {
            val r = CarReportedEnergy.batteryPercent(RawStatus.SUCCESS, v, now, now)
            assertEquals("$v", Status.INVALID, r.status)
            assertNull(r.value)
        }
        assertEquals(Status.INVALID, CarReportedEnergy.rangeKm(RawStatus.SUCCESS, -5f, now, now).status)
        assertEquals(Status.INVALID, CarReportedEnergy.rangeKm(RawStatus.SUCCESS, Float.NaN, now, now).status)
    }

    @Test
    fun oldValueIsStaleNotShown() {
        val old = now - CarReportedEnergy.MAX_AGE_MS - 1
        val r = CarReportedEnergy.batteryPercent(RawStatus.SUCCESS, 54f, old, now)
        assertEquals(Status.STALE, r.status)
        assertNull(r.value)
        val edge = CarReportedEnergy.batteryPercent(RawStatus.SUCCESS, 54f, now - CarReportedEnergy.MAX_AGE_MS, now)
        assertEquals(Status.OK, edge.status)
    }

    @Test
    fun statusesStayDistinct() {
        assertEquals(Status.WAITING, CarReportedEnergy.batteryPercent(RawStatus.SUCCESS, 54f, null, now).status)
        assertEquals(
            Status.NOT_PROVIDED,
            CarReportedEnergy.batteryPercent(RawStatus.UNIMPLEMENTED, null, now, now).status,
        )
        assertEquals(Status.UNAVAILABLE, CarReportedEnergy.batteryPercent(RawStatus.UNAVAILABLE, null, now, now).status)
        assertEquals(Status.UNAVAILABLE, CarReportedEnergy.batteryPercent(RawStatus.UNKNOWN, 54f, now, now).status)
    }

    @Test
    fun rangeIsConvertedToKm() {
        val r = CarReportedEnergy.rangeKm(RawStatus.SUCCESS, 182_400f, now, now)
        assertEquals(182.4, r.value!!, 0.01)
    }
}
