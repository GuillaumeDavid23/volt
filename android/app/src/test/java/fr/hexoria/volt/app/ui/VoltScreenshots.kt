package fr.hexoria.volt.app.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.preference.PreferenceFragmentCompat
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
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
 * Renders the main non-map screens to PNG for the before/after review of the UI redesign.
 * Skipped unless VOLT_SCREENSHOTS_DIR is set:
 * `VOLT_SCREENSHOTS_DIR=/tmp/shots ./gradlew :app:testGoogleDebugUnitTest --tests '*VoltScreenshots*'`.
 * Screens that need the map engine are not covered: they are captured on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "w412dp-h892dp-xxhdpi")
class VoltScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)

    @Test
    fun light() = renderAll("light")

    @Test
    fun dark() {
        RuntimeEnvironment.setQualifiers("+night")
        renderAll("dark")
    }

    /** Landscape phone, tablet and 130 % font: the screens most likely to clip or overflow. */
    @Test
    fun landscape() {
        RuntimeEnvironment.setQualifiers("w892dp-h412dp-land-xxhdpi")
        renderAll("land", ADAPTIVE)
    }

    @Test
    fun tablet() {
        RuntimeEnvironment.setQualifiers("sw800dp-w800dp-h1280dp-xhdpi")
        renderAll("tablet", ADAPTIVE)
    }

    @Test
    fun largeFont() {
        RuntimeEnvironment.setFontScale(LARGE_FONT_SCALE)
        renderAll("font130", ADAPTIVE)
    }

    /** French texts are longer than English ones: every screen, then the worst case with 130 % fonts. */
    @Test
    fun french() {
        RuntimeEnvironment.setQualifiers("+fr-rFR")
        renderAll("fr")
    }

    @Test
    fun frenchLargeFont() {
        RuntimeEnvironment.setQualifiers("+fr-rFR")
        RuntimeEnvironment.setFontScale(LARGE_FONT_SCALE)
        renderAll("fr-font130", ADAPTIVE)
    }

    private fun renderAll(theme: String, only: Set<String>? = null) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        SCENES.filter { only == null || it.first in only }.forEach { (name, scene) ->
            val bitmap = scene(newActivity())
            File(dir, "$name-$theme.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    companion object {
        private const val LARGE_FONT_SCALE = 1.3f
        private val ADAPTIVE = setOf(
            "01-settings", "10-settings-navigation", "14-vehicle", "20-search", "21-place-charger", "22-route-plan",
            "23-nav-panel", "24-offline-maps", "25-empty-state", "26-favorites", "03-splash-legacy", "06-about",
            "16-charging", "30-home-bar", "31-home-sheet", "32-plus-grid",
        )

        private val SCENES: List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
            "01-settings" to { a -> settings(a, null, R.string.settings) },
            "02-splash-android12" to ::systemSplash,
            "03-splash-legacy" to { a -> screen(a, LayoutInflater.from(a).inflate(R.layout.activity_splash, null)) },
            "04-main-menu" to ::mainMenu,
            "05-dialog" to ::dialog,
            "06-about" to { a -> withToolbar(a, R.string.volt_cat_about, inflateAbout(a)) },
        ) + extraScenes()

        /** Screens added by the redesign; see VoltScreenshotScenes. */
        private fun extraScenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> =
            VoltScreenshotScenes.scenes() + VoltLot2Scenes.scenes() + VoltUi21Scenes.scenes() +
                VoltAlpha3Scenes.scenes() + VoltAlpha4Scenes.scenes() + VoltNavScenes.scenes()

        fun settings(activity: AppCompatActivity, root: String?, title: Int): Bitmap {
            val container = FrameLayout(activity).apply { id = View.generateViewId() }
            val content = withToolbarView(activity, title, container)
            activity.setContentView(content)
            val fragment = PrefsPreview().apply { arguments = Bundle().apply { putString(ROOT, root) } }
            activity.supportFragmentManager.beginTransaction().add(container.id, fragment).commitNow()
            return capture(activity.window.decorView)
        }

        fun withToolbar(activity: AppCompatActivity, title: Int, body: View): Bitmap {
            activity.setContentView(withToolbarView(activity, title, body))
            return capture(activity.window.decorView)
        }

        fun fragmentScreen(activity: AppCompatActivity, title: Int, fragment: Fragment): Bitmap {
            val container = FrameLayout(activity).apply { id = View.generateViewId() }
            activity.setContentView(withToolbarView(activity, title, container))
            activity.supportFragmentManager.beginTransaction().add(container.id, fragment).commitNow()
            return capture(activity.window.decorView)
        }

        private fun withToolbarView(activity: AppCompatActivity, title: Int, body: View): View {
            val toolbar = LayoutInflater.from(activity).inflate(R.layout.toolbar_default, null) as Toolbar
            toolbar.setTitle(title)
            toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            return LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(ContextCompat.getColor(activity, R.color.bg_window))
                addView(toolbar)
                addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            }
        }

        fun screen(activity: AppCompatActivity, view: View, keepBackground: Boolean = false): Bitmap {
            activity.setContentView(view)
            if (!keepBackground) {
                view.setBackgroundColor(
                    resolveColor(activity, android.R.attr.windowBackground, R.style.MwmTheme_Splash),
                )
            }
            return capture(activity.window.decorView)
        }

        /** Android 12+ system splash: theme background and animated icon clipped to the 160dp icon circle. */
        private fun systemSplash(activity: AppCompatActivity): Bitmap {
            val metrics = activity.resources.displayMetrics
            val bitmap = Bitmap.createBitmap(metrics.widthPixels, metrics.heightPixels, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(
                resolveColor(activity, android.R.attr.windowSplashScreenBackground, R.style.MwmTheme_Splash),
            )
            val icon = resolveDrawable(activity, android.R.attr.windowSplashScreenAnimatedIcon, R.style.MwmTheme_Splash)
            val size = (SPLASH_ICON_DP * metrics.density).toInt()
            val left = (metrics.widthPixels - size) / 2
            val top = (metrics.heightPixels - size) / 2
            icon.setBounds(left, top, left + size, top + size)
            canvas.save()
            canvas.clipPath(
                Path().apply {
                    addCircle(
                        metrics.widthPixels / 2f,
                        metrics.heightPixels / 2f,
                        SPLASH_MASK_DP / 2 * metrics.density,
                        Path.Direction.CW,
                    )
                },
            )
            icon.draw(canvas)
            canvas.restore()
            return bitmap
        }

        private fun mainMenu(activity: AppCompatActivity): Bitmap {
            val inflater = LayoutInflater.from(activity)
            val sheet = inflater.inflate(R.layout.bottom_sheet, null) as ViewGroup
            sheet.findViewById<View>(R.id.bottomSheetTitle).visibility = View.GONE
            val list = sheet.findViewById<ViewGroup>(R.id.bottomSheetMenuContainer)
            val index = sheet.indexOfChild(list)
            sheet.removeView(list)
            val rows = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            MAIN_MENU.forEach { (title, icon) ->
                val row = inflater.inflate(R.layout.bottom_sheet_menu_item, rows, false)
                row.findViewById<TextView>(R.id.bottom_sheet_menu_item_text).setText(title)
                row.findViewById<ImageView>(R.id.bottom_sheet_menu_item_icon).setImageResource(icon)
                rows.addView(row)
            }
            sheet.addView(rows, index)
            sheet.setBackgroundResource(R.drawable.bg_volt_sheet)
            val root = FrameLayout(activity).apply {
                setBackgroundColor(ContextCompat.getColor(activity, R.color.volt_preview_map))
                addView(
                    sheet,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.BOTTOM,
                    ),
                )
            }
            activity.setContentView(root)
            return capture(activity.window.decorView)
        }

        private fun dialog(activity: AppCompatActivity): Bitmap {
            activity.setContentView(
                View(activity).apply { setBackgroundColor(ContextCompat.getColor(activity, R.color.volt_preview_map)) },
            )
            val dialog = MaterialAlertDialogBuilder(activity, R.style.MwmTheme_AlertDialog)
                .setTitle(R.string.delete)
                .setMessage(R.string.downloader_delete_map_dialog)
                .setPositiveButton(R.string.delete, null)
                .setNegativeButton(R.string.cancel, null)
                .show()
            shadowOf(Looper.getMainLooper()).idle()
            val screen = capture(activity.window.decorView)
            val canvas = Canvas(screen)
            canvas.drawColor(SCRIM)
            val decor = dialog.window!!.decorView
            val width = (screen.width * DIALOG_WIDTH).toInt()
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(screen.height, View.MeasureSpec.AT_MOST),
            )
            decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
            canvas.save()
            canvas.translate((screen.width - width) / 2f, (screen.height - decor.measuredHeight) / 2f)
            decor.draw(canvas)
            canvas.restore()
            return screen
        }

        private fun inflateAbout(activity: AppCompatActivity): View =
            LayoutInflater.from(activity).inflate(ABOUT_LAYOUT, null)

        fun capture(view: View): Bitmap {
            shadowOf(Looper.getMainLooper()).idle()
            val metrics = view.resources.displayMetrics
            view.measure(
                View.MeasureSpec.makeMeasureSpec(metrics.widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, metrics.widthPixels, metrics.heightPixels)
            shadowOf(Looper.getMainLooper()).idle()
            val bitmap = Bitmap.createBitmap(metrics.widthPixels, metrics.heightPixels, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLACK)
            view.draw(canvas)
            return bitmap
        }

        private fun resolveDrawable(
            activity: AppCompatActivity,
            attr: Int,
            style: Int,
        ): android.graphics.drawable.Drawable {
            val array = activity.obtainStyledAttributes(style, intArrayOf(attr))
            val drawable = array.getDrawable(0)!!
            array.recycle()
            return drawable
        }

        private fun resolveColor(activity: AppCompatActivity, attr: Int, style: Int): Int {
            val array = activity.obtainStyledAttributes(style, intArrayOf(attr))
            val color = array.getColor(0, Paint().color)
            array.recycle()
            return color
        }

        private const val ROOT = "root"
        private const val SPLASH_ICON_DP = 240f
        private const val SPLASH_MASK_DP = 160f
        private const val DIALOG_WIDTH = 0.86f
        private const val SCRIM = 0x99000000.toInt()
        private val ABOUT_LAYOUT = R.layout.volt_screen_about
        private val MAIN_MENU = listOf(
            R.string.placepage_add_place_button to R.drawable.ic_plus,
            R.string.download_maps to R.drawable.ic_download,
            R.string.settings to R.drawable.ic_settings,
            R.string.start_track_recording to R.drawable.ic_track_recording_off,
            R.string.share_my_location to R.drawable.ic_share,
        )
    }

    /** Inflates the settings XML without the native-backed callbacks of SettingsPrefsFragment. */
    class PrefsPreview : PreferenceFragmentCompat() {
        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(R.xml.prefs_main, requireArguments().getString(ROOT))
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            view.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bg_window))
            VoltSettingsCards.install(this)
        }
    }
}
