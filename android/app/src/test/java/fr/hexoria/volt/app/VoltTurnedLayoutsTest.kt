package fr.hexoria.volt.app

import android.os.Parcelable
import android.util.SparseArray
import android.view.View
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Turning the phone hands the state of each view to the view of the same id in the other layout: another kind of
 * button there closes the app ("Wrong state class", home screen, 25/12/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltTurnedLayoutsTest {
    private val shapes = listOf("w360dp-h780dp-port", "w360dp-h390dp-port", "w780dp-h360dp-land", "w1100dp-h700dp-land")

    private fun inflate(layout: Int, shape: String): View {
        RuntimeEnvironment.setQualifiers("+$shape")
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup().get()
        return activity.layoutInflater.inflate(layout, FrameLayout(activity), false)
    }

    @Test
    fun everyLayoutTakesTheStateOfItsOtherShapes() {
        // Mere frames around a fragment are left out: the fragment needs its real screen.
        val names = File("src/main/res").listFiles { f -> f.name.startsWith("layout-") }!!
            .flatMap { it.listFiles()!!.toList() }.filter { "FragmentContainerView" !in it.readText() }
            .map { it.nameWithoutExtension }.toSortedSet()
        assertTrue(names.size >= MIN_LAYOUTS)
        val failures = names.flatMap { name ->
            val app = RuntimeEnvironment.getApplication()
            val layout = app.resources.getIdentifier(name, "layout", app.packageName)
            val states = shapes.associateWith { shape ->
                SparseArray<Parcelable>().also { inflate(layout, shape).saveHierarchyState(it) }
            }
            shapes.flatMap { to ->
                val turned = inflate(layout, to)
                (shapes - to).mapNotNull { from ->
                    runCatching { turned.restoreHierarchyState(states.getValue(from)) }
                        .exceptionOrNull()?.let { "$name, $from to $to: ${it.message}" }
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    private companion object {
        const val MIN_LAYOUTS = 10
    }
}
