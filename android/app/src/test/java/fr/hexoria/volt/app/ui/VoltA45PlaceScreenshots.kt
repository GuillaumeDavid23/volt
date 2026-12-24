package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.places.VoltPlaceActionBar
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Alpha 4.5 place card: the real upstream preview layout, the Volt second level and the A3 action bar,
 * at 320 to 480dp, portrait and landscape, 100/130/200 % fonts, day and night.
 * Skipped unless VOLT_SCREENSHOTS_DIR is set (see [VoltScreenshots]). Names and distances are test fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "w412dp-h892dp-xxhdpi")
class VoltA45PlaceScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)

    @Test
    fun ctaGoesLast() {
        assertEquals(listOf("a", "c", "B"), VoltPlaceActionBar.displayOrder(listOf("a", "B", "c")) { it == "B" })
    }

    @Test
    fun day() = renderSizes("")

    @Test
    fun night() = renderSizes("-night")

    private fun renderSizes(night: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val sizes = listOf(
            "w320dp-h640dp",
            "w360dp-h740dp",
            "w390dp-h844dp",
            "w412dp-h892dp",
            "w480dp-h960dp",
            "w800dp-h360dp-land",
        )
        for (size in sizes) {
            for (font in listOf(1.0f, 1.3f, 2.0f)) {
                if (size.endsWith("land") && font == 1.3f) continue
                RuntimeEnvironment.setQualifiers("fr-rFR-$size$night-xxhdpi")
                RuntimeEnvironment.setFontScale(font)
                SCENES.forEach { (name, scene) ->
                    val bitmap = scene(newActivity())
                    val file = File(
                        dir,
                        "$name-${size.substringBefore('-')}${if (size.endsWith("land")) "-land" else ""}" +
                            "-f${(font * 100).toInt()}${if (night.isEmpty()) "-jour" else "-nuit"}.png",
                    )
                    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                }
            }
        }
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    private class Action(val icon: Int, val title: Int, val primary: Boolean = false, val active: Boolean = false)

    companion object {
        private val SCENES: List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
            "p1-lieu" to { a ->
                sheet(a, preview(a, "Mairie de Nemours", "Mairie", "Nemours, Seine-et-Marne", "1,2 km"), listOf(), BASE)
            },
            "p2-commerce" to { a ->
                sheet(
                    a,
                    preview(a, "Boulangerie du Château", "Boulangerie", "12 rue de Paris, Nemours", "350 m"),
                    listOf(),
                    BASE,
                )
            },
            "p3-borne" to { a ->
                val card = LayoutInflater.from(a).inflate(R.layout.volt_place_charger, null)
                VoltChargerSample.render(card)
                sheet(
                    a,
                    preview(a, "Ionity Aire de Nemours", "Borne de recharge", "A6, Seine-et-Marne", "8,4 km"),
                    listOf(card),
                    BASE,
                )
            },
            "p4-enregistre" to { a ->
                sheet(
                    a,
                    preview(a, "Mairie de Nemours", "Mairie", "Nemours, Seine-et-Marne", "1,2 km"),
                    listOf(),
                    listOf(Action(R.drawable.ic_bookmarks_on, R.string.delete, active = true)) +
                        Action(R.drawable.ic_route_to, R.string.volt_place_route_short, primary = true),
                )
            },
            "p5-trajet" to { a ->
                sheet(
                    a,
                    preview(a, "Mairie de Nemours", "Mairie", "Nemours, Seine-et-Marne", "1,2 km"),
                    listOf(),
                    listOf(
                        Action(R.drawable.ic_route_from, R.string.p2p_from_here),
                        Action(R.drawable.ic_route_to, R.string.p2p_to_here),
                        Action(R.drawable.ic_more, R.string.placepage_more_button),
                        Action(R.drawable.ic_route_via, R.string.placepage_add_stop, primary = true),
                    ),
                )
            },
            "p6-deplie" to { a ->
                val shortcuts = LayoutInflater.from(a).inflate(R.layout.volt_place_shortcuts, null)
                shortcuts.visibility = View.VISIBLE
                fr.hexoria.volt.app.ui.home.VoltPlaceShortcuts.stackForLargeFont(shortcuts)
                sheet(
                    a,
                    preview(a, "Mairie de Nemours", "Mairie", "Nemours, Seine-et-Marne", "1,2 km"),
                    listOf(shortcuts),
                    BASE,
                )
            },
        )

        private val BASE = listOf(
            Action(R.drawable.ic_route_from, R.string.p2p_from_here),
            Action(R.drawable.ic_bookmarks_off, R.string.save),
            Action(R.drawable.ic_route_to, R.string.volt_place_route_short, primary = true),
        )

        private fun preview(a: AppCompatActivity, title: String, subtitle: String, address: String, km: String): View {
            val v = LayoutInflater.from(a).inflate(R.layout.place_page_preview, null)
            v.findViewById<TextView>(R.id.tv__title).text = title
            v.findViewById<TextView>(R.id.tv__secondary_title).visibility = View.GONE
            v.findViewById<TextView>(R.id.tv__subtitle).text = subtitle
            v.findViewById<TextView>(R.id.tv__address).text = address
            v.findViewById<TextView>(R.id.tv__straight_distance).text = a.getString(R.string.volt_place_straight, km)
            listOf(R.id.category_container, R.id.osm_description_container, R.id.ll__place_route_ref).forEach {
                v.findViewById<View>(it)?.visibility = View.GONE
            }
            return v
        }

        private fun sheet(a: AppCompatActivity, preview: View, extra: List<View>, actions: List<Action>): Bitmap {
            val col = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_volt_sheet)
            }
            col.addView(preview)
            extra.forEach(col::addView)
            val bar = LayoutInflater.from(a).inflate(R.layout.pp_buttons_fragment, col, false)
            val container = bar.findViewById<ViewGroup>(R.id.container)
            VoltPlaceActionBar.displayOrder(actions) { it.primary }.forEach {
                container.addView(
                    if (it.primary) {
                        VoltPlaceActionBar.primary(container, it.icon, a.getString(it.title))
                    } else {
                        VoltPlaceActionBar.secondary(container, it.icon, a.getString(it.title), it.active)
                    },
                )
            }
            VoltPlaceActionBar.arrange(container as LinearLayout)
            col.addView(bar)
            val root = FrameLayout(a).apply {
                setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map))
                addView(
                    col,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM,
                    ),
                )
            }
            a.setContentView(root)
            return VoltScreenshots.capture(a.window.decorView)
        }
    }
}
