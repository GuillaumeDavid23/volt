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
import fr.hexoria.volt.app.VoltAppStartTest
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
    private lateinit var ctx: Context
    private lateinit var anchor: View
    private lateinit var line: TextView

    @Before
    fun setUp() {
        framework = mockStatic(Framework::class.java)
        framework.`when`<Array<String>?> { Framework.nativeGetVoltAvoidedClosures() }.thenAnswer { closures }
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
