package fr.hexoria.volt.app.maps

import android.app.Application
import app.organicmaps.R
import app.organicmaps.sdk.routing.ResultCodes
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltNoMapTest {
    private val ctx = RuntimeEnvironment.getApplication()
    private val nativePoints = VoltNoMap.routePoints
    private val nativeRegions = VoltNoMap.regions
    private var position = false

    @Before
    fun eastOfTheMeridianOnly() {
        VoltNoMap.regions = { _, lons -> lons.map { if (it > 0) "Region" else "" }.toTypedArray() }
    }

    @After
    fun release() {
        VoltNoMap.routePoints = nativePoints
        VoltNoMap.regions = nativeRegions
    }

    private fun trip(vararg lons: Double, passed: Int? = null) {
        VoltNoMap.routePoints = {
            lons.mapIndexed { i, lon ->
                val type = when (i) {
                    0 -> RouteMarkType.Start
                    lons.lastIndex -> RouteMarkType.Finish
                    else -> RouteMarkType.Intermediate
                }
                RouteMarkData("", "", type, 0, true, position && i == 0, i == passed, 47.0, lon)
            }.toTypedArray()
        }
    }

    private fun title(code: Int = ResultCodes.INTERNAL_ERROR) = VoltNoMap.message(ctx, code)?.first

    @Test
    fun thePointWithoutAMapIsNamed() {
        trip(-5.0, 5.0)
        assertEquals(ctx.getString(R.string.volt_no_map_start), title())
        position = true
        assertEquals(ctx.getString(R.string.volt_no_map_position), title())
        trip(5.0, 5.1, -5.0)
        assertEquals(ctx.getString(R.string.volt_no_map_finish), title())
        trip(5.0, -5.0, 5.1)
        assertEquals(ctx.getString(R.string.volt_no_map_stop), title())
        trip(-5.0, -5.1)
        assertEquals(ctx.getString(R.string.volt_no_map_several), title())
    }

    @Test
    fun anyOtherFailureKeepsItsOwnMessage() {
        trip(5.0, 5.1)
        assertNull(title())
        trip(5.0, -5.0, 5.1, passed = 1)
        assertNull("a stop already passed is not part of the route", title())
        trip(5.0, -5.0)
        assertNull(title(ResultCodes.ROUTE_NOT_FOUND))
    }
}
