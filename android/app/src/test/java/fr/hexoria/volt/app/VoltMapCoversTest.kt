package fr.hexoria.volt.app

import android.app.Application
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentContainerView
import app.organicmaps.R
import app.organicmaps.sdk.Framework
import fr.hexoria.volt.app.ui.VoltScreenshots
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The map keeps knowing what covers it when its screen is created again, at a day or night change for example. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class VoltMapCoversTest {
    /** As MwmActivity: the system restores the buttons, then the screen replaces them. */
    class Screen : AppCompatActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.MwmTheme)
            super.onCreate(savedInstanceState)
            val root = FrameLayout(this)
            root.addView(View(this).apply { id = R.id.map })
            root.addView(FragmentContainerView(this).apply { id = R.id.map_buttons })
            setContentView(root)
            supportFragmentManager.beginTransaction().replace(R.id.map_buttons, Buttons()).commit()
        }
    }

    class Buttons : Fragment() {
        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View {
            val frame = inflater.inflate(R.layout.map_buttons_layout_regular, container, false)
            frame.findViewById<View>(R.id.volt_map_attribution).addOnAttachStateChangeListener(
                object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = VoltMapCovers.attach(v)

                    override fun onViewDetachedFromWindow(v: View) = VoltMapCovers.detach(v)
                },
            )
            return frame
        }
    }

    private val told = mutableListOf<List<Int>>()

    @Before
    fun setUp() {
        VoltMapCovers.tell = { told += it.toList() }
    }

    @After
    fun tearDown() {
        VoltMapCovers.tell = { Framework.nativeSetScreenObstacles(it) }
    }

    private fun draw(a: AppCompatActivity) {
        VoltScreenshots.capture(a.window.decorView)
        a.window.decorView.viewTreeObserver.dispatchOnPreDraw()
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.SECONDS)
    }

    @Test
    fun theMapKeepsItsCoversWhileTheScreenIsCreatedAgain() {
        val screen = Robolectric.buildActivity(Screen::class.java).setup()
        draw(screen.get())
        val covers = told.single()
        assertTrue("$covers", covers.isNotEmpty())
        screen.recreate()
        draw(screen.get())
        assertEquals("nothing else told", listOf(covers), told)
        // The new screen is followed.
        screen.get().findViewById<View>(R.id.zoom_buttons_container).visibility = View.GONE
        draw(screen.get())
        assertEquals(covers.size - 4, told.last().size)
        screen.destroy()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(emptyList<Int>(), told.last())
    }
}
