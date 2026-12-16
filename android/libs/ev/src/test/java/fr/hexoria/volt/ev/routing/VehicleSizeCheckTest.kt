package fr.hexoria.volt.ev.routing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VehicleSizeCheckTest {
    private val van = VehicleSize(heightCm = 280, widthCm = 210, weightKg = 3500, trailer = true)

    @Test
    fun withoutDataNothingIsPromised() {
        assertEquals(SizeCheck.NoData, VehicleSizeCheck.check(van, emptyList(), covered = false))
        val bridge = SizeRestriction(100.0, maxHeightCm = 250)
        assertEquals(SizeCheck.NoData, VehicleSizeCheck.check(van, listOf(bridge), covered = false))
    }

    @Test
    fun knownLimitsBelowTheVehicleAreConflicts() {
        val restrictions = listOf(
            SizeRestriction(1200.0, maxHeightCm = 250),
            SizeRestriction(3400.0, maxWeightKg = 3500, noTrailer = true),
            SizeRestriction(5000.0, maxWidthCm = 200, maxLengthCm = 500),
        )
        val check = VehicleSizeCheck.check(van, restrictions, covered = true)
        val expected = listOf(
            SizeConflict(1200.0, SizeLimit.HEIGHT),
            SizeConflict(3400.0, SizeLimit.TRAILER),
            SizeConflict(5000.0, SizeLimit.WIDTH),
        )
        assertEquals(SizeCheck.Conflicts(expected), check)
    }

    @Test
    fun unknownValuesOnEitherSideAreNeverConflicts() {
        val car = VehicleSize(heightCm = 160)
        val restrictions = listOf(SizeRestriction(10.0, maxWeightKg = 1000), SizeRestriction(20.0))
        assertEquals(SizeCheck.NoKnownConflict, VehicleSizeCheck.check(car, restrictions, covered = true))
    }

    @Test
    fun emptyProfileIsNotSet() {
        assertFalse(VehicleSize().isSet)
        assertTrue(VehicleSize(trailer = true).isSet)
    }

    @Test
    fun sizeFileRoundTripsAndKeepsUnknownsUnknown() {
        assertEquals(van, VehicleSizeFile.parse(VehicleSizeFile.toJson(van)))
        assertEquals(VehicleSize(), VehicleSizeFile.parse("{\"version\":1,\"heightCm\":0}"))
        assertEquals(VehicleSize(), VehicleSizeFile.parse("broken"))
    }
}
