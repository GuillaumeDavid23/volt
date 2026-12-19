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
import fr.hexoria.volt.app.places.VoltPlaceSection
import fr.hexoria.volt.app.ui.home.VoltPlaceShortcuts
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Alpha 4.5 finishing: place card second level (quick actions, Information, More), the collapsed card and
 * the route planning header, on the real layouts. Captures are skipped unless VOLT_SCREENSHOTS_DIR is set.
 * Names, coordinates and durations are test fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "w412dp-h892dp-xxhdpi")
class VoltA45Fin2PlaceScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)

    @Test
    fun sectionTitleFollowsItsRows() {
        assertFalse(VoltPlaceSection.showTitle(0))
        assertTrue(VoltPlaceSection.showTitle(1))
        val a = newActivity()
        val details = LayoutInflater.from(a).inflate(R.layout.place_page_details, null)
        val more = details.findViewById<View>(R.id.ll__place_latlon).parent as VoltPlaceSection
        details.findViewById<View>(R.id.ll__place_latlon).visibility = View.GONE
        measure(details, 412)
        assertEquals(View.GONE, more.getChildAt(0).visibility)
        details.findViewById<View>(R.id.ll__place_latlon).visibility = View.VISIBLE
        measure(details, 412)
        assertEquals(View.VISIBLE, more.getChildAt(0).visibility)
    }

    @Test
    fun day() = captures("")

    // A separate test: colour state lists cached by a day pass would leak into night captures.
    @Test
    fun night() = captures("-night")

    private fun captures(night: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        run {
            for (width in listOf(320, 412, 480)) {
                for (font in listOf(1.0f, 2.0f)) {
                    RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h${HEIGHT}dp$night-xxhdpi")
                    RuntimeEnvironment.setFontScale(font)
                    SCENES.forEach { (name, scene) ->
                        val bitmap = scene(newActivity())
                        val file = File(
                            dir,
                            "$name-w$width-f${(font * 100).toInt()}${if (night.isEmpty()) "-jour" else "-nuit"}.png",
                        )
                        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    }
                }
            }
        }
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    companion object {
        private const val HEIGHT = 1400

        private val SCENES: List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
            "f1-fiche-depliee" to { a -> sheet(a, collapsed = false) },
            "f2-fiche-repos" to { a -> sheet(a, collapsed = true) },
            "f3-preparation" to ::planning,
        )

        private fun measure(v: View, widthDp: Int) {
            val px = (widthDp * v.resources.displayMetrics.density).toInt()
            v.measure(
                View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
        }

        private fun preview(a: AppCompatActivity): View {
            val v = LayoutInflater.from(a).inflate(R.layout.place_page_preview, null)
            v.findViewById<TextView>(R.id.tv__title).text = "Abbeville"
            v.findViewById<TextView>(R.id.tv__secondary_title).visibility = View.GONE
            v.findViewById<TextView>(R.id.tv__subtitle).text = "Ville"
            v.findViewById<TextView>(R.id.tv__address).text = "Somme, Hauts-de-France"
            v.findViewById<TextView>(R.id.tv__straight_distance).text =
                a.getString(R.string.volt_place_straight, "22 km")
            listOf(R.id.category_container, R.id.osm_description_container, R.id.ll__place_route_ref).forEach {
                v.findViewById<View>(it)?.visibility = View.GONE
            }
            return v
        }

        /** Fragments are not attached here: their content takes the container's place. */
        private fun replace(container: View, content: View) {
            val parent = container.parent as ViewGroup
            val index = parent.indexOfChild(container)
            parent.removeViewAt(index)
            parent.addView(
                content,
                index,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }

        private fun details(a: AppCompatActivity): View {
            val inflater = LayoutInflater.from(a)
            val d = inflater.inflate(R.layout.place_page_details, null)
            d.findViewById<View>(R.id.volt_charger_card)?.visibility = View.GONE
            val shortcuts = d.findViewById<View>(R.id.volt_place_shortcuts)
            shortcuts.visibility = View.VISIBLE
            VoltPlaceShortcuts.stackForLargeFont(shortcuts)
            val wiki = inflater.inflate(R.layout.place_page_wikipedia_fragment, null)
            wiki.findViewById<View>(R.id.poi_wiki_article_container)?.visibility = View.GONE
            replace(d.findViewById(R.id.place_page_wikipedia_fragment), wiki)
            val links = inflater.inflate(R.layout.place_page_links_fragment, null)
            links.findViewById<View>(R.id.ll__place_website).visibility = View.VISIBLE
            links.findViewById<TextView>(R.id.tv__place_website).text = "abbeville.fr"
            links.findViewById<View>(R.id.ll__place_email).visibility = View.VISIBLE
            links.findViewById<TextView>(R.id.tv__place_email).text = "contact@abbeville.fr"
            val phone = inflater.inflate(R.layout.place_page_phone_item, null)
            phone.visibility = View.VISIBLE
            phone.findViewById<TextView>(R.id.tv__place_phone).text = "03 22 25 40 00"
            replace(links.findViewById(R.id.place_page_phone_fragment), phone)
            replace(d.findViewById(R.id.place_page_links_fragment), links)
            d.findViewById<TextView>(R.id.tv__place_latlon).text = "50.106093, 1.833709"
            d.findViewById<View>(R.id.ll__place_open_in).visibility = View.VISIBLE
            d.findViewById<View>(R.id.ll__place_editor).visibility = View.VISIBLE
            return d
        }

        private fun bar(a: AppCompatActivity, parent: ViewGroup): View {
            val bar = LayoutInflater.from(a).inflate(R.layout.pp_buttons_fragment, parent, false)
            val container = bar.findViewById<LinearLayout>(R.id.container)
            container.addView(
                VoltPlaceActionBar.secondary(
                    container,
                    R.drawable.ic_route_from,
                    a.getString(R.string.p2p_from_here),
                    false,
                ),
            )
            container.addView(
                VoltPlaceActionBar.secondary(container, R.drawable.ic_bookmarks_off, a.getString(R.string.save), false),
            )
            container.addView(
                VoltPlaceActionBar.primary(
                    container,
                    R.drawable.ic_route_to,
                    a.getString(R.string.volt_place_route_short),
                ),
            )
            VoltPlaceActionBar.arrange(container)
            return bar
        }

        /** Collapsed: the sheet is as high as the preview plus the bar, as PlacePageController.calculatePeekHeight. */
        private fun sheet(a: AppCompatActivity, collapsed: Boolean): Bitmap {
            val root = FrameLayout(a).apply { setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map)) }
            val sheet = FrameLayout(a).apply { setBackgroundResource(R.drawable.bg_volt_sheet) }
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            val preview = preview(a)
            col.addView(preview)
            col.addView(details(a))
            sheet.addView(col)
            val bar = bar(a, sheet)
            sheet.addView(
                bar,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM,
                ),
            )
            var height = ViewGroup.LayoutParams.WRAP_CONTENT
            if (collapsed) {
                val w = a.resources.configuration.screenWidthDp
                measure(preview, w)
                measure(bar, w)
                height = preview.measuredHeight + bar.measuredHeight
            }
            root.addView(sheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.BOTTOM))
            a.setContentView(root)
            return VoltScreenshots.capture(a.window.decorView)
        }

        private fun planning(a: AppCompatActivity): Bitmap {
            val inflater = LayoutInflater.from(a)
            val col = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_volt_sheet)
            }
            col.addView(inflater.inflate(R.layout.bottom_sheet_handle, col, false))
            col.addView(inflater.inflate(R.layout.routing_plan_header, col, false))
            val chart = inflater.inflate(R.layout.altitude_chart_panel, col, false)
            chart.findViewById<View>(R.id.volt_trip_header).visibility = View.VISIBLE
            chart.findViewById<TextView>(R.id.volt_trip_destination).apply {
                visibility = View.VISIBLE
                text = a.getString(R.string.volt_trip_destination, "Abbeville")
            }
            chart.findViewById<TextView>(R.id.volt_trip_total).text = "29 min  26 km"
            chart.findViewById<View>(R.id.driving_options_badge).visibility = View.VISIBLE
            chart.findViewById<TextView>(R.id.driving_options_badge).text = "1"
            col.addView(chart)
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
