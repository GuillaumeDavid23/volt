package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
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
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageFragment
import fr.hexoria.volt.app.VoltVehicleFragment
import fr.hexoria.volt.app.ui.home.HomeShortcut
import fr.hexoria.volt.app.ui.home.VoltHomeBar
import fr.hexoria.volt.app.ui.home.VoltHomeSheet
import fr.hexoria.volt.app.ui.home.VoltHomeVehicle
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.io.File
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Alpha 4.5 finishing: home (collapsed and open sheet), level entry, garage and vehicle dashboard at 320, 360, 390,
 * 412 and 480 dp, portrait and landscape, font ×1.0, ×1.3 and ×2.0, day and night, in French. Skipped unless
 * VOLT_SCREENSHOTS_DIR is set; VOLT_FINHOME_ONLY (comma separated scene names) narrows the run. The vehicles and
 * levels are test fixtures, never data read by the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltA45FinHomeScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "finhome") }
    private val only: Set<String>? = System.getenv("VOLT_FINHOME_ONLY")?.split(',')?.map { it.trim() }?.toSet()

    @After
    fun tearDown() {
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
    }

    /** Every width, orientation, font and theme for the home bar (the screen Guillaume sees most). */
    @Test
    fun homeMatrix() = matrix(listOf("home-bar" to ::homeBar, "home-sheet" to ::homeSheet))

    /** Level entry, garage and dashboard: every width and font, portrait, day and night. */
    @Test
    fun levelScreens() = matrix(
        listOf("picker" to ::picker, "garage" to ::garage, "dashboard" to ::dashboard),
        orientations = listOf("port"),
    )

    /** The level states side by side on the reference width: typed recently, old typed level, none. */
    @Test
    fun levelStates() {
        val dir = start() ?: return
        for (theme in THEMES) {
            for ((state, level) in STATES) {
                for ((name, scene) in listOf("home-bar" to ::homeBar, "picker" to ::picker, "garage" to ::garage)) {
                    if (only != null && name !in only) continue
                    RuntimeEnvironment.setQualifiers("fr-rFR-w412dp-h915dp-port-$theme-xhdpi")
                    RuntimeEnvironment.setFontScale(1f)
                    level()
                    save(dir, "state-$state-$name-412-$theme", scene(newActivity()))
                }
            }
        }
    }

    private fun matrix(
        scenes: List<Pair<String, (AppCompatActivity) -> Bitmap>>,
        orientations: List<String> = listOf("port", "land"),
    ) {
        val dir = start() ?: return
        for ((name, scene) in scenes) {
            if (only != null && name !in only) continue
            for ((width, height) in SIZES) {
                for (orientation in orientations) {
                    for (font in FONTS) {
                        for (theme in THEMES) {
                            val (w, h) = if (orientation == "land") height to width else width to height
                            RuntimeEnvironment.setQualifiers("fr-rFR-w${w}dp-h${h}dp-$orientation-$theme-xhdpi")
                            RuntimeEnvironment.setFontScale(font)
                            typedRecently()
                            val label = "$name-$width-$orientation-f${(font * 10).toInt()}-$theme"
                            save(dir, label, scene(newActivity()))
                        }
                    }
                }
            }
        }
    }

    private fun start(): File? {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val app = RuntimeEnvironment.getApplication()
        VoltGarage.resetForTests()
        VoltGarage.update(app) {
            it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020))
                .put(GarageEntries.manualElectric("other", "Renault Mégane E-Tech", 60.0, null, null))
        }
        return dir
    }

    private fun save(dir: File, name: String, bitmap: Bitmap) {
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    /** Home bar as VoltHomeBar lays it out, with the real vehicle card binding over the map placeholder. */
    internal fun homeBar(a: AppCompatActivity): Bitmap {
        val bottom = LayoutInflater.from(a).inflate(R.layout.map_buttons_bottom, null)
        val chips = bottom.findViewById<ViewGroup>(R.id.volt_home_chips)
        val fixed = chips.findViewById<View>(R.id.btn_bookmarks)
        chips.removeAllViews()
        // Alpha 5 idle bar: Home set (compact, no distance), Work not set (so absent), My places in the menu.
        chips.addView(
            VoltHomeBar.chip(
                chips,
                HomeShortcut(R.drawable.ic_volt_home, a.getString(R.string.volt_place_home), null) {
                },
            ),
        )
        fixed.visibility = View.GONE
        chips.addView(fixed)
        VoltHomeVehicle.bind(bottom, a) {}
        return overMap(a, bottom, share = true)
    }

    /** Open home sheet (half level drawn from the top of its content). */
    internal fun homeSheet(a: AppCompatActivity): Bitmap {
        val inflater = LayoutInflater.from(a)
        val sheet = inflater.inflate(R.layout.volt_home_sheet, null)
        sheet.setBackgroundResource(R.drawable.bg_volt_sheet)
        val tiles = sheet.findViewById<ViewGroup>(R.id.volt_sheet_tiles)
        VoltHomeSheet.layoutTiles(tiles, sampleShortcuts(a)) { row, shortcut ->
            val tile = inflater.inflate(R.layout.volt_home_tile, row, false)
            tile.findViewById<ImageView>(R.id.volt_tile_icon).setImageResource(shortcut.icon)
            tile.findViewById<TextView>(R.id.volt_tile_title).text = shortcut.title
            tile.findViewById<TextView>(R.id.volt_tile_subtitle).apply {
                text = shortcut.subtitle
                isVisible = !shortcut.subtitle.isNullOrEmpty()
            }
            if (row.childCount > 0) {
                (tile.layoutParams as LinearLayout.LayoutParams).marginStart =
                    a.resources.getDimensionPixelSize(R.dimen.volt_space_s)
            }
            row.addView(tile)
        }
        sheet.findViewById<View>(R.id.volt_sheet_places_empty)?.isVisible = false
        VoltHomeVehicle.bind(sheet, a) {}
        val top = (a.resources.displayMetrics.heightPixels * (1 - HALF_RATIO)).toInt()
        return overMap(a, sheet, top = top)
    }

    internal fun picker(a: AppCompatActivity): Bitmap {
        a.setContentView(View(a).apply { setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map)) })
        VoltBatteryPicker.show(a) {}
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val screen = VoltScreenshots.capture(a.window.decorView)
        val canvas = Canvas(screen)
        canvas.drawColor(SCRIM)
        val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        sheet.measure(
            View.MeasureSpec.makeMeasureSpec(screen.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(screen.height, View.MeasureSpec.AT_MOST),
        )
        sheet.layout(0, 0, sheet.measuredWidth, sheet.measuredHeight)
        canvas.save()
        canvas.translate(0f, (screen.height - sheet.measuredHeight).toFloat().coerceAtLeast(0f))
        sheet.draw(canvas)
        canvas.restore()
        dialog.dismiss()
        return screen
    }

    internal fun garage(a: AppCompatActivity): Bitmap =
        VoltScreenshots.fragmentScreen(a, R.string.volt_garage_title, VoltGarageFragment())

    internal fun dashboard(a: AppCompatActivity): Bitmap =
        VoltScreenshots.fragmentScreen(a, R.string.volt_vehicle_title, VoltVehicleFragment())

    private fun sampleShortcuts(a: AppCompatActivity): List<HomeShortcut> = listOf(
        HomeShortcut(
            R.drawable.ic_volt_home,
            a.getString(R.string.volt_place_home),
            a.getString(R.string.volt_home_place_straight, "< 0,1 km"),
        ) {},
        HomeShortcut(
            R.drawable.ic_volt_work,
            a.getString(R.string.volt_place_work),
            a.getString(R.string.volt_home_place_set_address),
            accentSubtitle = true,
        ) {},
        HomeShortcut(
            R.drawable.ic_volt_charging,
            a.getString(R.string.volt_home_chargers),
            a.getString(R.string.volt_home_chargers_nearby),
            energy = true,
        ) {},
        HomeShortcut(R.drawable.ic_volt_star, a.getString(R.string.volt_my_places), null) {},
    )

    /**
     * [content] at the bottom (or from [top]) over the map placeholder. With [share], a line marks 30 % of the screen
     * height from the bottom, the target of the collapsed bar.
     */
    private fun overMap(a: AppCompatActivity, content: View, top: Int? = null, share: Boolean = false): Bitmap {
        val root = FrameLayout(a).apply {
            setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map))
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            if (top == null) {
                params.gravity = Gravity.BOTTOM
            } else {
                params.height = ViewGroup.LayoutParams.MATCH_PARENT
                params.topMargin = top
            }
            addView(content, params)
        }
        a.setContentView(root)
        val bitmap = VoltScreenshots.capture(a.window.decorView)
        if (share) {
            val y = (bitmap.height * (1 - TARGET_SHARE)).toInt()
            for (x in 0 until bitmap.width step 2) bitmap.setPixel(x, y, Color.RED)
        }
        return bitmap
    }

    internal companion object {
        const val HALF_RATIO = 0.55f
        const val TARGET_SHARE = 0.30f
        const val MIN_MS = 60_000L
        val SCRIM = Color.argb(0x66, 0, 0, 0)

        // Width × height in dp of common phones (portrait); landscape swaps them.
        val SIZES = listOf(320 to 640, 360 to 780, 390 to 844, 412 to 915, 480 to 1000)
        val FONTS = listOf(1.0f, 1.3f, 2.0f)
        val THEMES = listOf("notnight", "night")

        fun provider(soc: Double, ageMs: Long) {
            val manual = ManualVehicleDataProvider()
            manual.restore(soc, System.currentTimeMillis() - ageMs)
            VoltVehicle.use(manual)
        }

        fun typedRecently() = provider(82.0, 15 * MIN_MS)

        val STATES: List<Pair<String, () -> Unit>> = listOf(
            "typed15min" to ::typedRecently,
            "old-yesterday" to { provider(96.0, 28 * 60 * MIN_MS) },
            "unknown" to { VoltVehicle.use(null) },
        )
    }
}
