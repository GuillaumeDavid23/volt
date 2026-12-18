package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import app.organicmaps.R
import app.organicmaps.sdk.location.LocationState
import com.google.android.material.floatingactionbutton.FloatingActionButton
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.places.VoltPlaceActionBar
import fr.hexoria.volt.app.places.VoltPlaceBarClearance
import java.io.File
import org.junit.Assert.assertEquals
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
 * Alpha 4.5 finishing P2: one optical size for the map control icons, the map attribution during guidance and
 * the place card action bar up to 200 % font. The layout checks always run; the captures need VOLT_SCREENSHOTS_DIR.
 * Names and values are test fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "w412dp-h892dp-xxhdpi")
class VoltA45P2UiScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)

    // ---- 1. Map controls ----------------------------------------------------------------------------------------

    @Test
    fun mapControlsDay() = controls("")

    @Test
    fun mapControlsNight() = controls("-night")

    private fun controls(night: String) {
        RuntimeEnvironment.setQualifiers("fr-rFR-w412dp-h892dp$night-xxhdpi")
        val a = newActivity()
        val inflater = LayoutInflater.from(a)
        val board = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (night.isEmpty()) MAP_DAY else MAP_NIGHT)
            setPadding(dp(a, 16), dp(a, 16), dp(a, 16), dp(a, 16))
        }
        val row1 = row(a)
        val singles = listOf(
            R.layout.map_buttons_layers,
            R.layout.map_buttons_myposition,
            R.layout.map_buttons_myposition,
            R.layout.map_buttons_search,
            R.layout.map_buttons_bookmarks,
            R.layout.map_buttons_menu,
            R.layout.map_buttons_help,
            R.layout.map_status_track_recording,
        ).map { inflater.inflate(it, row1, false) }
        // Same calls as MyPositionButton.update, which needs the engine.
        listOf(LocationState.NOT_FOLLOW to singles[1], LocationState.FOLLOW to singles[2]).forEach { (mode, v) ->
            val fab = v as FloatingActionButton
            fab.setImageResource(VoltMapControlIcons.myPosition(mode))
            fab.setMaxImageSize(a.resources.getDimensionPixelSize(VoltMapControlIcons.SIZE))
            fab.imageTintList = android.content.res.ColorStateList.valueOf(VoltMapControlIcons.myPositionTint(a, mode))
        }
        val firstRow = singles.take(FIRST_ROW)
        val secondRow = singles.drop(FIRST_ROW)
        firstRow.forEach { row1.addView(it, gap(a)) }
        board.addView(row1)
        val row2 = row(a)
        secondRow.forEach { row2.addView(it, gap(a)) }
        val zoom = inflater.inflate(R.layout.map_buttons_zoom, row2, false)
        row2.addView(zoom, gap(a))
        val quick = inflater.inflate(R.layout.map_buttons_search_frame, row2, false)
        row2.addView(quick, gap(a))
        board.addView(row2)
        val bitmap = VoltScreenshots.screen(a, board, keepBackground = true)
        save("m1-controles-carte${suffix(night)}", bitmap)

        val icon = dp(a, ICON_DP)
        singles.forEach { v ->
            assertTrue("touch target ${name(v)}", v.width >= dp(a, TOUCH_DP) && v.height >= dp(a, TOUCH_DP))
            val d = (v as ImageView).drawable
            assertEquals("icon size ${name(v)}", icon, d.intrinsicWidth)
        }
        listOf(R.id.nav_zoom_in, R.id.nav_zoom_out, R.id.search_charging, R.id.search_parking, R.id.search_eat)
            .map { board.findViewById<ImageView>(it) }
            .forEach { v ->
                assertTrue("touch target ${name(v)}", v.width >= dp(a, TOUCH_DP) && v.height >= dp(a, TOUCH_DP))
                assertEquals("icon size ${name(v)}", icon, v.drawable.intrinsicWidth)
            }
    }

    // ---- 2. Attribution during guidance -------------------------------------------------------------------------

    @Test
    fun navAttributionDay() = nav("")

    @Test
    fun navAttributionNight() = nav("-night")

    private fun nav(night: String) {
        val screens = listOf(
            "w320" to "w320dp-h640dp",
            "w412" to "w412dp-h892dp",
            "w480" to "w480dp-h960dp",
            "paysage-petit" to "w640dp-h320dp-land",
            "paysage" to "w892dp-h412dp-land",
        )
        for ((name, size) in screens) {
            RuntimeEnvironment.setQualifiers("fr-rFR-$size$night-xxhdpi")
            RuntimeEnvironment.setFontScale(1f)
            val (_, scene) = VoltNavScenes.scenes().first()
            val a = newActivity()
            val bitmap = scene(a)
            save("n-guidage-$name${suffix(night)}", bitmap)
            checkAttribution(a.window.decorView, name)
        }
    }

    private fun checkAttribution(root: View, screen: String) {
        val attribution = root.findViewById<TextView>(R.id.volt_map_attribution)
        assertTrue("$screen: attribution shown", attribution.isShown && attribution.width > 0)
        val box = box(attribution)
        assertTrue("$screen: attribution on screen", Rect(0, 0, root.width, root.height).contains(box))
        val layout = attribution.layout
        for (line in 0 until layout.lineCount) assertEquals("$screen: not cut", 0, layout.getEllipsisCount(line))
        listOf(
            R.id.line_frame,
            R.id.my_position,
            R.id.zoom_buttons_container,
            R.id.btn_search,
            R.id.search_button_frame,
            R.id.nav_speed_limit,
            R.id.search_frame,
        ).forEach { id ->
            val other = root.findViewById<View>(id)
            if (other != null && other.isShown && other.width > 0) {
                assertTrue("$screen: attribution over ${name(other)}", !Rect.intersects(box, box(other)))
            }
        }
    }

    // ---- 3. Place card up to 200 % -----------------------------------------------------------------------------

    private class Action(val icon: Int, val title: Int, val primary: Boolean = false)

    private enum class Kind(val label: String) { PLACE("lieu"), SHOP("commerce"), CHARGER("borne"), TRIP("trajet") }

    @Test
    fun placeCardDay() = placeCards("")

    @Test
    fun placeCardNight() = placeCards("-night")

    private fun placeCards(night: String) {
        val fonts = if (night.isEmpty()) listOf(1.3f, 1.6f, 2.0f) else listOf(2.0f)
        val widths = if (night.isEmpty()) listOf(320, 360, 412, 480) else listOf(412)
        val report = StringBuilder()
        for (font in fonts) {
            for (width in widths) {
                placeCardsAt(font, width, land = false, night, report)
                placeCardsAt(font, width, land = true, night, report)
            }
        }
        outDir?.let { File(it, "p-hauteurs-barre${suffix(night)}.txt").writeText(report.toString()) }
    }

    private fun placeCardsAt(font: Float, width: Int, land: Boolean, night: String, report: StringBuilder) {
        val size = if (land) "w${width * 2}dp-h${width}dp-land" else "w${width}dp-h${width * 2}dp"
        RuntimeEnvironment.setQualifiers("fr-rFR-$size$night-xxhdpi")
        RuntimeEnvironment.setFontScale(font)
        for (kind in Kind.values()) {
            for (collapsed in listOf(true, false)) {
                val name = "p-${kind.label}-${if (collapsed) "repos" else "depliee"}-w$width" +
                    "${if (land) "-paysage" else ""}-f${(font * 100).toInt()}${suffix(night)}"
                val bitmap = placeCard(newActivity(), kind, collapsed, name, report)
                if (captured(font, width, land)) save(name, bitmap)
            }
        }
    }

    /** Every case at 200 %, the others for the narrow and common widths. */
    private fun captured(font: Float, width: Int, land: Boolean): Boolean {
        val wanted = font == 2.0f || width == 320 || width == 412
        return wanted && !(land && width == 480)
    }

    private fun placeCard(
        a: AppCompatActivity,
        kind: Kind,
        collapsed: Boolean,
        name: String,
        report: StringBuilder,
    ): Bitmap {
        val land = a.resources.configuration.screenWidthDp > a.resources.configuration.screenHeightDp
        val root = FrameLayout(a).apply { setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map)) }
        val sheet = FrameLayout(a).apply { setBackgroundResource(R.drawable.bg_volt_sheet) }
        val scroll = NestedScrollView(a)
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val preview = preview(a, kind)
        col.addView(preview)
        val details = details(a, kind)
        col.addView(details)
        scroll.addView(col)
        sheet.addView(scroll, FrameLayout.LayoutParams(MATCH, WRAP))
        val bar = bar(a, sheet, if (kind == Kind.TRIP) TRIP else BASE)
        sheet.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
        val sheetWidth = if (land) a.resources.getDimensionPixelSize(R.dimen.bottom_sheet_widths) else MATCH
        root.addView(sheet, FrameLayout.LayoutParams(sheetWidth, MATCH, Gravity.BOTTOM or Gravity.START))
        a.setContentView(root)
        VoltScreenshots.capture(a.window.decorView)
        // What PlacePageController does with the measured bar: end space and peek height.
        VoltPlaceBarClearance.fitSpacer(details, bar.height)
        val row = VoltPlaceBarClearance.rowHeight(sheet, 0)
        if (collapsed) {
            val peek = (preview.height + row).coerceAtMost(root.height)
            sheet.layoutParams = (sheet.layoutParams as FrameLayout.LayoutParams).apply { height = peek }
        }
        VoltScreenshots.capture(a.window.decorView)
        if (!collapsed) scroll.scrollTo(0, col.height - scroll.height)
        val bitmap = VoltScreenshots.capture(a.window.decorView)
        val density = a.resources.displayMetrics.density
        report.append("$name barre=${(bar.height / density).toInt()}dp rangee=${(row / density).toInt()}dp\n")
        checkBar(bar, name)
        val barTop = box(bar).top
        if (collapsed) {
            // The preview (title, distance) is fully above the bar, unless the screen itself is shorter.
            if (preview.height + row <= root.height) {
                assertTrue("$name: preview under the bar", box(preview).bottom <= barTop)
            }
        } else {
            // Scrolled to the end: the last row of the details ends above the bar.
            val last = lastRow(details)
            assertTrue("$name: last row ${name(last)} under the bar", box(last).bottom <= barTop)
        }
        return bitmap
    }

    /** No label of the bar is cut or ellipsized, every action keeps a 48dp touch target. */
    private fun checkBar(bar: View, name: String) {
        val min = dp(bar.context, TOUCH_DP)
        fun walk(v: View) {
            if (!v.isShown) return
            if (v is TextView && v.text.isNotEmpty()) {
                val layout = v.layout
                for (line in 0 until layout.lineCount) {
                    assertEquals("$name: '${v.text}' ellipsized", 0, layout.getEllipsisCount(line))
                }
                val room = v.width - v.totalPaddingLeft - v.totalPaddingRight
                assertTrue(
                    "$name: '${v.text}' wider than its view",
                    (0 until layout.lineCount).all {
                        layout.getLineWidth(it) <= room + 1
                    },
                )
                assertTrue(
                    "$name: '${v.text}' clipped",
                    layout.height <= v.height - v.totalPaddingTop - v.totalPaddingBottom + 1,
                )
            }
            if (v.isClickable) assertTrue("$name: ${name(v)} touch target", v.width >= min && v.height >= min)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(bar)
    }

    private fun lastRow(details: View): View {
        val group = details as ViewGroup
        for (i in group.childCount - 1 downTo 0) {
            val child = group.getChildAt(i)
            if (child.id != R.id.volt_place_bar_spacer && child.isShown && child.height > 0) return child
        }
        error("no row")
    }

    private fun preview(a: AppCompatActivity, kind: Kind): View {
        val texts = when (kind) {
            Kind.SHOP -> listOf("Boulangerie du Château", "Boulangerie", "12 rue de Paris, Nemours", "350 m")
            Kind.CHARGER -> listOf("Ionity Aire de Nemours", "Borne de recharge", "A6, Seine-et-Marne", "8,4 km")
            else -> listOf("Mairie de Nemours", "Mairie", "Nemours, Seine-et-Marne", "1,2 km")
        }
        val (title, subtitle, address) = texts
        val km = texts[3]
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

    /** Fragments are not attached here: their content takes the container's place. */
    private fun replace(container: View, content: View) {
        val parent = container.parent as ViewGroup
        val index = parent.indexOfChild(container)
        parent.removeViewAt(index)
        parent.addView(content, index, ViewGroup.LayoutParams(MATCH, WRAP))
    }

    private fun details(a: AppCompatActivity, kind: Kind): View {
        val inflater = LayoutInflater.from(a)
        val d = inflater.inflate(R.layout.place_page_details, null)
        val charger = d.findViewById<View>(R.id.volt_charger_card)
        if (kind == Kind.CHARGER) VoltChargerSample.render(charger) else charger.visibility = View.GONE
        val shortcuts = d.findViewById<View>(R.id.volt_place_shortcuts)
        shortcuts.visibility = View.VISIBLE
        fr.hexoria.volt.app.ui.home.VoltPlaceShortcuts.stackForLargeFont(shortcuts)
        val wiki = inflater.inflate(R.layout.place_page_wikipedia_fragment, null)
        wiki.findViewById<View>(R.id.poi_wiki_article_container)?.visibility = View.GONE
        replace(d.findViewById(R.id.place_page_wikipedia_fragment), wiki)
        val links = inflater.inflate(R.layout.place_page_links_fragment, null)
        if (kind == Kind.SHOP) {
            links.findViewById<View>(R.id.ll__place_website).visibility = View.VISIBLE
            links.findViewById<TextView>(R.id.tv__place_website).text = "boulangerie-chateau.fr"
            val phone = inflater.inflate(R.layout.place_page_phone_item, null)
            phone.visibility = View.VISIBLE
            phone.findViewById<TextView>(R.id.tv__place_phone).text = "01 64 28 00 00"
            replace(links.findViewById(R.id.place_page_phone_fragment), phone)
        }
        replace(d.findViewById(R.id.place_page_links_fragment), links)
        d.findViewById<TextView>(R.id.tv__place_latlon).text = "48.267100, 2.693900"
        d.findViewById<View>(R.id.ll__place_open_in).visibility = View.VISIBLE
        return d
    }

    private fun bar(a: AppCompatActivity, parent: ViewGroup, actions: List<Action>): View {
        val bar = LayoutInflater.from(a).inflate(R.layout.pp_buttons_fragment, parent, false)
        val container = bar.findViewById<LinearLayout>(R.id.container)
        VoltPlaceActionBar.displayOrder(actions) { it.primary }.forEach {
            container.addView(
                if (it.primary) {
                    VoltPlaceActionBar.primary(container, it.icon, a.getString(it.title))
                } else {
                    VoltPlaceActionBar.secondary(container, it.icon, a.getString(it.title), false)
                },
            )
        }
        VoltPlaceActionBar.arrange(container)
        return bar
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    private fun save(name: String, bitmap: Bitmap) {
        val dir = outDir ?: return
        dir.mkdirs()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun suffix(night: String) = if (night.isEmpty()) "-jour" else "-nuit"

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    private fun row(a: AppCompatActivity) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.TOP
    }

    private fun gap(a: AppCompatActivity) = LinearLayout.LayoutParams(WRAP, WRAP).apply {
        setMargins(0, 0, dp(a, GAP_DP), dp(a, GAP_DP))
    }

    private fun dp(c: android.content.Context, v: Int) = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    private fun box(v: View): Rect {
        val xy = IntArray(2)
        v.getLocationInWindow(xy)
        return Rect(xy[0], xy[1], xy[0] + v.width, xy[1] + v.height)
    }

    private fun name(v: View): String =
        if (v.id == View.NO_ID) v.javaClass.simpleName else v.resources.getResourceEntryName(v.id)

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val TOUCH_DP = 48
        const val ICON_DP = 24
        const val GAP_DP = 12
        const val FIRST_ROW = 5
        val MAP_DAY = Color.rgb(0xEE, 0xF1, 0xF6)
        val MAP_NIGHT = Color.rgb(0x14, 0x20, 0x33)

        val BASE = listOf(
            Action(R.drawable.ic_route_from, R.string.p2p_from_here),
            Action(R.drawable.ic_bookmarks_off, R.string.save),
            Action(R.drawable.ic_share, R.string.share),
            Action(R.drawable.ic_route_to, R.string.volt_place_route_short, primary = true),
        )
        val TRIP = listOf(
            Action(R.drawable.ic_route_from, R.string.p2p_from_here),
            Action(R.drawable.ic_route_to, R.string.p2p_to_here),
            Action(R.drawable.ic_more, R.string.placepage_more_button),
            Action(R.drawable.ic_route_via, R.string.placepage_add_stop, primary = true),
        )
    }
}
