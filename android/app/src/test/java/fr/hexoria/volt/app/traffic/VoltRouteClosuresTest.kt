package fr.hexoria.volt.app.traffic

import android.content.Context
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import app.organicmaps.sdk.util.Distance
import app.organicmaps.sdk.util.StringUtils
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltArrivalShift
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.MockedStatic
import org.mockito.Mockito.mockStatic
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

/** The sentence telling that the route goes around a closure: while it is prepared, then for a moment on the way. */
@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VoltAppStartTest.NoCoreApplication::class,
    instrumentedPackages = ["app.organicmaps.sdk"],
)
class VoltRouteClosuresTest {
    private lateinit var framework: MockedStatic<Framework>
    private var closures: Array<String>? = null
    private var shift: DoubleArray? = null
    private lateinit var ctx: Context
    private lateinit var anchor: View
    private lateinit var line: TextView

    @Before
    fun setUp() {
        framework = mockStatic(Framework::class.java)
        framework.`when`<Array<String>?> { Framework.nativeGetVoltAvoidedClosures() }.thenAnswer { closures }
        framework.`when`<DoubleArray?> { Framework.nativeGetVoltArrivalShift() }.thenAnswer { shift }
        ctx = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.MwmTheme)
        val root = FrameLayout(ctx)
        LayoutInflater.from(ctx).inflate(R.layout.altitude_chart_panel, root as ViewGroup)
        anchor = root.findViewById(R.id.time)
        line = root.findViewById(R.id.volt_route_closure)
        VoltRouteClosures.reset()
    }

    @After
    fun tearDown() {
        framework.close()
        VoltRouteClosures.reset()
    }

    @Test
    fun `the prepared route says it avoids a closure`() {
        closures = arrayOf("a")
        VoltRouteClosures.bind(anchor, show = true)
        assertTrue(line.isVisible)
        assertEquals(ctx.getString(R.string.volt_traffic_route_avoids_closure, "Bison Futé"), line.text.toString())
    }

    @Test
    fun `the prepared route says that it ends beside the destination`() {
        mockStatic(StringUtils::class.java).use { units ->
            units.`when`<Distance> { StringUtils.nativeFormatDistance(180.0) }
                .thenReturn(Distance(180.0, "180", Distance.Units.Meters.ordinal.toByte()))
            shift = doubleArrayOf(180.0, 1.0)
            VoltRouteClosures.bind(anchor, show = true)
            val end = ctx.getString(R.string.volt_arrival_closed_now, "180\u00A0m")
            assertTrue(line.isVisible)
            assertEquals(end, line.text.toString())

            closures = arrayOf("a")
            VoltRouteClosures.bind(anchor, show = true)
            val avoids = ctx.getString(R.string.volt_traffic_route_avoids_closure, "Bison Futé")
            assertEquals("$end\n$avoids", line.text.toString())

            val close = Distance(0.9, "0.9", Distance.Units.Kilometers.ordinal.toByte())
            val far = Distance(1.2, "1.2", Distance.Units.Kilometers.ordinal.toByte())
            assertEquals(end, VoltArrivalShift.nearTheEnd(ctx, close))
            assertNull(VoltArrivalShift.nearTheEnd(ctx, far))
            assertNull(VoltArrivalShift.nearTheEnd(ctx, Distance(-1.0, "", 0)))

            shift = doubleArrayOf(180.0, 0.0)
            assertEquals(ctx.getString(R.string.volt_arrival_beside, "180\u00A0m"), VoltArrivalShift.text(ctx))
        }
    }

    @Test
    fun `another chosen route, or another mode, takes the sentence away`() {
        closures = arrayOf("a")
        VoltRouteClosures.bind(anchor, show = true)
        closures = emptyArray()
        VoltRouteClosures.bind(anchor, show = true)
        assertFalse(line.isVisible)
        closures = arrayOf("a")
        VoltRouteClosures.bind(anchor, show = false)
        assertFalse(line.isVisible)
    }

    @Test
    fun `no route, no sentence`() {
        closures = null
        VoltRouteClosures.bind(anchor, show = true)
        assertFalse(line.isVisible)
        assertNull(VoltRouteClosures.whileDriving(ctx))
    }

    @Test
    fun `on the way it is said for a minute, and again only for a new closure or a new trip`() {
        closures = arrayOf("a")
        assertNotNull(VoltRouteClosures.whileDriving(ctx))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(59))
        assertNotNull(VoltRouteClosures.whileDriving(ctx))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        assertNull("at ${SystemClock.elapsedRealtime()}", VoltRouteClosures.whileDriving(ctx))
        // Lost while the route is adjusted, then back: the same closure is not news.
        closures = emptyArray()
        assertNull(VoltRouteClosures.whileDriving(ctx))
        closures = arrayOf("a")
        assertNull(VoltRouteClosures.whileDriving(ctx))
        closures = arrayOf("a", "b")
        assertNotNull(VoltRouteClosures.whileDriving(ctx))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(61))
        VoltRouteClosures.reset()
        assertNotNull(VoltRouteClosures.whileDriving(ctx))
    }
}
