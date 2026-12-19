package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Alpha 4.5.1 guidance: the navigation screen from 320 to 800 dp wide, font ×1.0 to ×2.0, portrait and landscape.
 * Always checks that nothing overlaps (speed, banner, map buttons, attribution, panel) and that no figure of the
 * panel is cut; with VOLT_SCREENSHOTS_DIR set, saves every capture in a51-nav/ and runs the full grid (night too).
 * Values are the Royan and short trip samples of VoltNavScenes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltA451NavScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "a451-nav") }

    @Test
    fun guidanceHoldsFrom320To800dpAndUpTo200PercentFont() {
        outDir?.mkdirs()
        val problems = cases(full = outDir != null).flatMap(::render)
        outDir?.let { File(it, "problemes.txt").writeText(problems.joinToString("\n")) }
        assertEquals("", problems.joinToString("\n"))
    }

    /** Core grid on every run; with captures, every width, 150 % font, night and the opened panel too. */
    private fun cases(full: Boolean): List<Case> {
        val cases = mutableListOf<Case>()
        for (screen in SCREENS.filter { full || it.core }) {
            for (font in if (full) FONTS else CORE_FONTS) {
                val themes = if (full && screen.night && font != MID_FONT) listOf(false, true) else listOf(false)
                for (night in themes) {
                    SCENES.filter { (_, expanded) -> !expanded || (full && !screen.land) }
                        .forEach { (scene, expanded) -> cases += Case(screen, font, night, scene, expanded) }
                }
            }
        }
        return cases
    }

    private fun render(case: Case): List<String> {
        val screen = case.screen
        val orientation = if (screen.land) "land" else "port"
        RuntimeEnvironment.setQualifiers(
            "fr-rFR-w${screen.w}dp-h${screen.h}dp-$orientation-${if (case.night) "night" else "notnight"}-xhdpi",
        )
        RuntimeEnvironment.setFontScale(case.font)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val a = controller.setup().get()
        val bitmap = VoltNavScenes.nav(a, case.expanded) { p ->
            if (case.scene.startsWith("royan")) VoltNavScenes.fillRoyan(p) else VoltNavScenes.fillShort(p)
        }
        outDir?.let { dir ->
            File(dir, "${case.name}.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        bitmap.recycle()
        val problems = if (case.expanded) emptyList() else check(a.window.decorView).map { "${case.name}: $it" }
        controller.pause().stop().destroy()
        return problems
    }

    /** Overlaps between the screen's parts, parts off screen and cut texts of the collapsed panel. */
    private fun check(root: View): List<String> {
        val problems = mutableListOf<String>()
        val screen = Rect(0, 0, root.width, root.height)
        val attribution = root.findViewById<TextView>(R.id.volt_map_attribution)?.takeIf { it.isShown }
        if (attribution == null) problems += "attribution absente"
        if (attribution != null &&
            attribution.lineCount != 1
        ) {
            problems += "attribution sur ${attribution.lineCount} lignes"
        }
        if (shown(root, R.id.line_frame) == null) problems += "panneau absent"
        val parts = listOfNotNull(
            shown(root, R.id.volt_nav_banner_card)?.let { "bandeau" to it },
            shown(root, R.id.nav_speed_limit)?.let { "vitesse" to it },
            shown(root, R.id.line_frame)?.let { "panneau" to it },
            attribution?.let { "attribution" to words(it) },
        ) + CONTROLS.mapNotNull { (label, id) -> shown(root, id)?.let { label to it } }
        parts.filterNot { screen.contains(it.second) }.forEach { problems += "${it.first} hors écran ${it.second}" }
        parts.forEachIndexed { i, (label, box) ->
            parts.drop(i + 1).filter { Rect.intersects(it.second, box) }.forEach { problems += "$label/${it.first}" }
        }
        root.findViewById<View>(R.id.line_frame)?.let { problems += cutTexts(it) }
        return problems
    }

    /** The words of [text], not the 48 dp touch target around them. */
    private fun words(text: TextView): Rect = box(text).let {
        val top = it.top + text.totalPaddingTop
        Rect(it.left, top, it.right, top + (text.layout?.height ?: it.height()))
    }

    private fun cutTexts(view: View): List<String> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> cut(view)?.let { listOf("texte coupé « ${view.text} » ($it)") } ?: emptyList()
        view is ViewGroup -> (0 until view.childCount).flatMap { cutTexts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun cut(text: TextView): String? {
        val layout = text.layout ?: return null
        if (text.text.isNullOrEmpty() || text.width == 0) return null
        val last = layout.lineCount - 1
        val room = text.width - text.totalPaddingLeft - text.totalPaddingRight + 1
        return when {
            layout.getLineEnd(last) < layout.text.length && (0..last).none { layout.getEllipsisCount(it) > 0 } ->
                "tronqué"

            (0..last).any { layout.getLineWidth(it) > room } -> "dépasse"

            VoltAdaptiveRow.breaksWord(text) -> "mot coupé"

            // A long station name may end with « … »; a figure never.
            text.id != R.id.volt_nav_cell_next_label && (0..last).any { layout.getEllipsisCount(it) > 0 } -> "…"

            else -> null
        }
    }

    private fun shown(root: View, id: Int): Rect? = root.findViewById<View>(id)?.takeIf { it.isShown }?.let(::box)

    private fun box(view: View): Rect {
        val xy = IntArray(2)
        view.getLocationInWindow(xy)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }

    private data class Case(
        val screen: Screen,
        val font: Float,
        val night: Boolean,
        val scene: String,
        val expanded: Boolean,
    ) {
        val name = "${screen.name}-f${(font * 100).toInt()}-$scene${if (night) "-nuit" else "-jour"}"
    }

    private data class Screen(
        val name: String,
        val w: Int,
        val h: Int,
        val land: Boolean = false,
        val core: Boolean = false,
        val night: Boolean = false,
    )

    private companion object {
        val SCREENS = listOf(
            Screen("w320", 320, 640, core = true, night = true),
            Screen("w360", 360, 740),
            Screen("w412", 412, 915, core = true, night = true),
            Screen("w600", 600, 960),
            Screen("w800", 800, 1280, core = true),
            Screen("paysage-640x320", 640, 320, land = true, core = true, night = true),
            Screen("paysage-740x360", 740, 360, land = true),
            Screen("paysage-915x412", 915, 412, land = true),
        )
        const val MID_FONT = 1.5f
        val FONTS = listOf(1.0f, MID_FONT, 2.0f)
        val CORE_FONTS = listOf(1.0f, 2.0f)
        val SCENES = listOf("royan" to false, "court" to false, "royan-deplie" to true)
        val CONTROLS = listOf(
            "recherches rapides" to R.id.search_frame,
            "recherche" to R.id.btn_search,
            "favoris" to R.id.btn_bookmarks,
            "zoom" to R.id.zoom_buttons_container,
            "position" to R.id.my_position,
        )
    }
}
