package fr.hexoria.volt.app.ui

import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R
import app.organicmaps.util.bottomsheet.MenuAdapter
import app.organicmaps.util.bottomsheet.MenuBottomSheetItem
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltNavBack
import fr.hexoria.volt.app.ui.home.VoltMenuGrid
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.trip.ResumeCard
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Alpha 4.5 finishing, dialogs and menus: the app theme gives every Material dialog, bottom sheet, menu and snackbar
 * the Volt look. Captures (skipped unless VOLT_SCREENSHOTS_DIR is set) at 320 and 412 dp, font ×1.0 and ×2.0, day and
 * night, in French. Titles, places and levels are test fixtures, never data read by the app.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltA45Fin2DialogsScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "dialogues") }

    @After
    fun tearDown() = VoltVehicle.use(null)

    /** The theme hooks resolve to the Volt styles (runs without screenshots). */
    @Test
    fun themeHooks() {
        val a = newActivity()
        fun resolve(attr: Int): Int {
            val array = a.obtainStyledAttributes(intArrayOf(attr))
            val id = array.getResourceId(0, 0)
            array.recycle()
            return id
        }
        assertEquals(
            R.style.Volt_Fin2_MaterialAlertDialog,
            resolve(com.google.android.material.R.attr.materialAlertDialogTheme),
        )
        assertEquals(
            R.style.Volt_Fin2_BottomSheetDialog,
            resolve(com.google.android.material.R.attr.bottomSheetDialogTheme),
        )
        assertEquals(R.style.Volt_Fin2_Snackbar, resolve(com.google.android.material.R.attr.snackbarStyle))
        assertEquals(R.style.Volt_Fin2_PopupMenu, resolve(androidx.appcompat.R.attr.popupMenuStyle))
    }

    /** The "Plus" grid never breaks a word: fewer columns, then rows, as the text grows. */
    @Test
    fun menuColumns() {
        // Alpha 5: two columns, a list at large text or on a narrow screen.
        assertEquals(2, VoltMenuGrid.columns(412, 1.0f))
        assertEquals(1, VoltMenuGrid.columns(360, 1.0f))
        assertEquals(1, VoltMenuGrid.columns(320, 1.0f))
        assertEquals(1, VoltMenuGrid.columns(412, 1.3f))
        assertEquals(1, VoltMenuGrid.columns(320, 1.3f))
        assertEquals(1, VoltMenuGrid.columns(412, 2.0f))
        assertEquals(1, VoltMenuGrid.columns(320, 2.0f))
        assertEquals(1, VoltMenuGrid.columns(360, 0.85f))
        assertEquals(2, VoltMenuGrid.span(6, 7, 2))
        assertEquals(1, VoltMenuGrid.span(5, 7, 2))
    }

    @Test
    fun captures() {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val scenes = listOf(
            "picker" to ::picker,
            "resume" to ::resume,
            "resume-new" to { a -> resumeSheet(a, confirm = true) },
            "resume-charge" to { a -> resumeSheet(a, confirm = false, charging = true) },
            "replace" to ::replace,
            "navback" to ::navBack,
            "nearest" to ::nearest,
            "menu-plus" to ::menuGrid,
            "menu-rows" to ::menuRows,
            "snackbar" to ::snackbar,
        )
        // Day first: Robolectric keeps some night colour state lists once night was drawn.
        for (theme in THEMES) {
            for ((name, scene) in scenes) {
                for ((width, height) in SIZES) {
                    for (font in FONTS) {
                        RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h${height}dp-port-$theme-xhdpi")
                        RuntimeEnvironment.setFontScale(font)
                        VoltVehicle.use(ManualVehicleDataProvider().apply { restore(82.0, System.currentTimeMillis()) })
                        val bitmap = scene(newActivity())
                        File(dir, "$name-$width-f${(font * 10).toInt()}-$theme.png").outputStream().use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                        ShadowDialog.getLatestDialog()?.dismiss()
                    }
                }
            }
        }
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val a = controller.setup().get()
        a.setContentView(View(a).apply { setBackgroundColor(ContextCompat.getColor(a, R.color.volt_preview_map)) })
        return a
    }

    internal fun picker(a: AppCompatActivity): Bitmap {
        VoltBatteryPicker.show(a) {}
        return sheet(a, ShadowDialog.getLatestDialog())
    }

    internal fun resume(a: AppCompatActivity): Bitmap = resumeSheet(a, confirm = false)

    internal fun resumeSheet(a: AppCompatActivity, confirm: Boolean, charging: Boolean = false): Bitmap {
        val now = System.currentTimeMillis()
        val charge = ResumeCard.Charge(now - 40 * MIN, 80).takeIf { charging }
        VoltResumeSheet.show(
            a,
            object : VoltResumeSheet.Trip {
                private val battery = ResumeCard.Battery(72, estimated = false).takeIf { !charging }
                private val at = now - 25 * MIN

                override fun card() = ResumeCard("Lyon Part-Dieu", "Gare", 142.0, 7_800L, 1, battery, charge, at)

                override fun resume() = Unit

                override fun abandon() = Unit
            },
        )
        val dialog = ShadowDialog.getLatestDialog()
        dialog.findViewById<TextView>(R.id.volt_resume_vehicle).run {
            text = "Peugeot e-208 (2020)"
            isVisible = true
        }
        if (confirm) dialog.findViewById<View>(R.id.volt_resume_new).performClick()
        return sheet(a, dialog)
    }

    /** Same builder calls as VoltReplaceDialog, fixture chargers. */
    internal fun replace(a: AppCompatActivity): Bitmap {
        val d = MaterialAlertDialogBuilder(a)
            .setTitle(a.getString(R.string.volt_replace_title, "Ionity Mâcon"))
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.volt_replace_auto, null)
            .setItems(arrayOf("Tesla Mâcon · 150 kW · +4 min", "Electra Tournus · 150 kW · +9 min"), null)
            .show()
        return centered(a, d)
    }

    /** Same builder calls as VoltNearest.present, fixture chargers. */
    internal fun nearest(a: AppCompatActivity): Bitmap {
        val list = a.layoutInflater.inflate(R.layout.volt_nearest_list, null) as LinearLayout
        val access = a.getString(R.string.volt_nearest_access_unconfirmed)
        val rows = listOf(
            Triple("Ionity Mâcon", "2,1 km à vol d’oiseau · jusqu’à 350 kW · $access", null),
            Triple("Electra Tournus", "4,8 km à vol d’oiseau · jusqu’à 150 kW · $access", null),
            Triple("Freshmile", "9 km à vol d’oiseau · jusqu’à 22 kW · $access", R.string.volt_nearest_out_of_reach),
        )
        rows.forEach { (name, detail, warning) ->
            val row = a.layoutInflater.inflate(R.layout.volt_nearest_row, list, false)
            row.findViewById<TextView>(R.id.volt_nearest_row_title).text = name
            row.findViewById<TextView>(R.id.volt_nearest_row_detail).text = detail
            row.findViewById<TextView>(R.id.volt_nearest_row_warning).run {
                isVisible = warning != null
                warning?.let(::setText)
            }
            list.addView(row)
        }
        val d = MaterialAlertDialogBuilder(a)
            .setTitle(a.resources.getQuantityString(R.plurals.volt_nearest_chargers_n, rows.size, rows.size))
            .setView(ScrollView(a).apply { addView(list) })
            .setNeutralButton(R.string.volt_nearest_more, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        return centered(a, d)
    }

    internal fun navBack(a: AppCompatActivity): Bitmap = centered(a, VoltNavBack.ask(a) {})

    internal fun menuGrid(a: AppCompatActivity): Bitmap = menu(a, wantGrid = true)

    internal fun menuRows(a: AppCompatActivity): Bitmap = menu(a, wantGrid = false)

    /** MenuBottomSheetFragment's layout and adapter, main menu items in MwmActivity's order. */
    private fun menu(a: AppCompatActivity, wantGrid: Boolean): Bitmap {
        val columns = VoltMenuGrid.columns(a.resources.configuration)
        val grid = wantGrid && columns > 1
        val dialog = BottomSheetDialog(a)
        val view = LayoutInflater.from(a).inflate(R.layout.bottom_sheet, null)
        view.findViewById<TextView>(R.id.bottomSheetTitle).visibility = View.GONE
        // MwmActivity.getMenuBottomSheetItems(MAIN_MENU_ID), Alpha 5 order and labels.
        val items = arrayListOf(
            MenuBottomSheetItem(R.string.volt_my_places, R.drawable.ic_volt_star) {},
            MenuBottomSheetItem(R.string.volt_menu_offline_maps, R.drawable.ic_download, 2) {},
            MenuBottomSheetItem(R.string.volt_menu_garage, R.drawable.ic_volt_car) {},
            MenuBottomSheetItem(R.string.volt_home_avoid_areas, R.drawable.ic_volt_route) {},
            // ic_track_recording_off would ask the native track recorder (not loaded here).
            MenuBottomSheetItem(R.string.volt_menu_record, R.drawable.ic_track_recording_on) {},
            MenuBottomSheetItem(R.string.volt_menu_share, R.drawable.ic_share) {},
            MenuBottomSheetItem(R.string.settings, R.drawable.ic_settings) {},
        )
        val list = view.findViewById<RecyclerView>(R.id.bottomSheetMenuContainer)
        list.layoutParams.height = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        list.adapter =
            MenuAdapter(items, null, if (grid) R.layout.volt_menu_grid_item else R.layout.bottom_sheet_menu_item)
        list.layoutManager = if (grid) {
            GridLayoutManager(a, columns).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int) = VoltMenuGrid.span(position, items.size, columns)
                }
            }
        } else {
            LinearLayoutManager(a)
        }
        if (grid) {
            val padding = a.resources.getDimensionPixelSize(R.dimen.volt_space_m)
            list.setPadding(padding, 0, padding, padding)
        }
        dialog.setContentView(view)
        dialog.show()
        return sheet(a, dialog)
    }

    private fun snackbar(a: AppCompatActivity): Bitmap {
        val root = a.findViewById<View>(android.R.id.content)
        Snackbar.make(root, a.getString(R.string.volt_charge_offer, "Ionity Mâcon"), Snackbar.LENGTH_INDEFINITE)
            .setAction(R.string.volt_charge_offer_action) {}
            .show()
        shadowOf(Looper.getMainLooper()).idle()
        return VoltScreenshots.capture(a.window.decorView)
    }

    /** Draws a bottom sheet dialog's sheet at the bottom of the screen, over a scrim. */
    internal fun sheet(a: AppCompatActivity, dialog: Dialog): Bitmap {
        shadowOf(Looper.getMainLooper()).idle()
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
        return screen
    }

    /** Draws an alert dialog's window centred on the screen, over a scrim. */
    internal fun centered(a: AppCompatActivity, dialog: Dialog): Bitmap {
        shadowOf(Looper.getMainLooper()).idle()
        val screen = VoltScreenshots.capture(a.window.decorView)
        val canvas = Canvas(screen)
        canvas.drawColor(SCRIM)
        val decor = dialog.window!!.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(screen.width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(screen.height, View.MeasureSpec.AT_MOST),
        )
        decor.layout(0, 0, decor.measuredWidth, decor.measuredHeight)
        canvas.save()
        canvas.translate(
            ((screen.width - decor.measuredWidth) / 2f).coerceAtLeast(0f),
            ((screen.height - decor.measuredHeight) / 2f).coerceAtLeast(0f),
        )
        decor.draw(canvas)
        canvas.restore()
        return screen
    }

    private companion object {
        const val MIN = 60_000L
        val SCRIM = Color.argb(0x66, 0, 0, 0)
        val SIZES = listOf(320 to 640, 360 to 780, 390 to 844, 412 to 915)
        val FONTS = listOf(1.0f, 2.0f)
        val THEMES = listOf("notnight", "night")
    }
}
