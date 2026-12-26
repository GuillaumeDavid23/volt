package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VehicleAppearanceFragment
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.io.File
import org.junit.After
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
import org.robolectric.shadows.ShadowDialog

/**
 * Alpha 4.5 consistency sweep: every reachable Volt screen and dialog at 320 and 412 dp, font ×1.0 and ×2.0, day and
 * night, in French, reusing the scenes of the other capture tests. Skipped unless VOLT_SCREENSHOTS_DIR is set;
 * VOLT_SWEEP_ONLY (comma separated scene names) narrows the run, VOLT_SWEEP_EXTRA=1 widens it. Vehicles, levels
 * and places are test fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltA45P2SweepScreenshots {
    /** VOLT_SWEEP_DIR: this sweep alone, without the older capture tests that VOLT_SCREENSHOTS_DIR also starts. */
    private val outDir: File? =
        (System.getenv("VOLT_SWEEP_DIR") ?: System.getenv("VOLT_SCREENSHOTS_DIR"))?.let { File(it, "sweep") }
    private val only: Set<String>? = System.getenv("VOLT_SWEEP_ONLY")?.split(',')?.map { it.trim() }?.toSet()

    /** VOLT_SWEEP_EXTRA=1 adds 600 and 800 dp and font × 1.5 to the grid. */
    private val extra = System.getenv("VOLT_SWEEP_EXTRA") == "1"

    /** VOLT_SWEEP_QUICK=1: one phone at the normal text size, to look at a change while it is written. */
    private val quick = System.getenv("VOLT_SWEEP_QUICK") == "1"
    private val sizes = when {
        quick -> SIZES.takeLast(1)
        extra -> SIZES + EXTRA_SIZES
        else -> SIZES
    }
    private val fonts = when {
        quick -> FONTS.take(1)
        extra -> (FONTS + EXTRA_FONT).sorted()
        else -> FONTS
    }

    @After
    fun tearDown() {
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
        ShadowDialog.getLatestDialog()?.dismiss()
    }

    /** A row whose text would wrap inside a word becomes a column, and a row again once wide enough. */
    @Test
    fun adaptiveRowStacks() {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        val row = VoltAdaptiveRow(a)
        val label = TextView(a).apply { text = "Itinéraires" }
        row.addView(label, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(a).apply { text = "Comparer" })
        fun measure(px: Int) {
            row.measure(
                View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
        }
        measure(NARROW_PX)
        assertEquals(android.widget.LinearLayout.VERTICAL, row.orientation)
        assertFalse(VoltAdaptiveRow.breaksWord(label))
        measure(WIDE_PX)
        assertEquals(android.widget.LinearLayout.HORIZONTAL, row.orientation)
        assertEquals(0, (label.layoutParams as android.widget.LinearLayout.LayoutParams).width)
    }

    @Test
    fun adaptiveRowDecidesAgainWhenATextChanges() {
        val a = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        val row = VoltAdaptiveRow(a)
        val label = TextView(a).apply {
            text = "Renault Mégane"
            maxLines = 2
        }
        row.addView(label, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(TextView(a).apply { text = "Sans OBD2" })
        row.measure(
            View.MeasureSpec.makeMeasureSpec(WIDE_PX, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        row.layout(0, 0, row.measuredWidth, row.measuredHeight)
        assertFalse(row.isLayoutRequested)
        // Same height, so TextView itself asks for no new layout: the row must, or the new text may break a word.
        label.text = "Peugeot e-208"
        assertTrue(row.isLayoutRequested)
    }

    @Test
    fun day() = captures("notnight")

    @Test
    fun night() = captures("night")

    private fun captures(theme: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val scenes = scenes().filter { only == null || it.first in only }
        val report = StringBuilder()
        for ((name, scene) in scenes) {
            for ((width, height) in sizes) {
                for (font in fonts) {
                    RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h${height}dp-port-$theme-xhdpi")
                    RuntimeEnvironment.setFontScale(font)
                    fixtures()
                    val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
                    controller.get().setTheme(R.style.MwmTheme)
                    val activity = controller.setup().get()
                    val bitmap = scene(activity)
                    File(dir, "$name-$width-f${(font * 10).toInt()}-$theme.png").outputStream().use {
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                    }
                    bitmap.recycle()
                    val roots =
                        listOfNotNull(activity.window.decorView, ShadowDialog.getLatestDialog()?.window?.decorView)
                    val label = "$name-$width-f${(font * 10).toInt()}"
                    roots.flatMap(::brokenWords).forEach { report.append("$label: ").append(it).append('\n') }
                    ShadowDialog.getLatestDialog()?.dismiss()
                    controller.pause().stop().destroy()
                }
            }
        }
        File(dir, "mots-coupes-$theme.txt").writeText(report.toString())
    }

    /** Texts that wrap inside a word: listed in mots-coupes-<theme>.txt beside the captures. */
    private fun brokenWords(view: View): List<String> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> if (VoltAdaptiveRow.breaksWord(view)) listOf(view.text.toString()) else emptyList()
        view is ViewGroup -> (0 until view.childCount).flatMap { brokenWords(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun fixtures() {
        VoltVehicle.use(ManualVehicleDataProvider().apply { restore(82.0, System.currentTimeMillis() - 15 * MIN_MS) })
        VoltGarage.resetForTests()
        VoltGarage.update(RuntimeEnvironment.getApplication()) {
            it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020))
                .put(GarageEntries.manualElectric("other", "Renault Mégane E-Tech", 60.0, null, null))
        }
    }

    private fun vehicle(): GarageVehicle = VoltGarage.get(RuntimeEnvironment.getApplication()).vehicles.first()

    private fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> {
        val home = VoltA45FinHomeScreenshots()
        val dialogs = VoltA45Fin2DialogsScreenshots()
        val garage = VoltA45GarageScreenshots().scenes().toMap()
        val legacy = (
            VoltLot2Scenes.scenes() + VoltScreenshotScenes.scenes() + VoltAlpha3Scenes.scenes() +
                VoltAlpha4Scenes.scenes() + VoltNavScenes.scenes() + VoltPrepScenes.scenes()
            ).toMap()
        return listOf(
            "s01-accueil" to home::homeBar,
            "s02-accueil-deplie" to home::homeSheet,
            "s03-recherche" to legacy.getValue("20-search"),
            "s03b-historique" to legacy.getValue("20b-search-history"),
            "s04-prep-directe" to legacy.getValue("70-prep-amiens"),
            "s05-prep-chronologie" to legacy.getValue("70b-prep-amiens-open"),
            "s06-prep-recharges" to legacy.getValue("71-prep-royan"),
            "s07-prep-recharges-ouvert" to legacy.getValue("71b-prep-royan-open"),
            "s08-comparaison" to legacy.getValue("72-prep-compare"),
            "s08b-comparaison-cartes" to legacy.getValue("72b-prep-compare-cards"),
            "s09-recharge" to legacy.getValue("43-a3-charge"),
            "s10-guidage" to legacy.getValue("60-nav-royan"),
            "s11-guidage-deplie" to { a -> VoltNavScenes.nav(a, expanded = true) { p -> VoltNavScenes.fillRoyan(p) } },
            "s12-garage" to garage.getValue("g1-garage"),
            "s13-vehicule" to garage.getValue("g4-vehicle"),
            "s14-tableau" to home::dashboard,
            "s15-apparence" to { a ->
                VoltScreenshots.fragmentScreen(a, R.string.volt_nav_appearance_title, VehicleAppearanceFragment())
            },
            "s16-reglages" to garage.getValue("g2-settings"),
            "s17-reglages-nav" to legacy.getValue("10-settings-navigation"),
            "s18-cartes" to garage.getValue("g6-maps"),
            "s19-obd" to garage.getValue("g5-obd"),
            "s20-obd-config" to legacy.getValue("52-a4-setup"),
            "s21-apropos" to garage.getValue("g3-about"),
            "s22-menu-plus" to dialogs::menuGrid,
            "s23-niveau" to home::picker,
            "s24-remplacement" to dialogs::replace,
            "s25-choix-borne" to { a ->
                VoltChargeChoiceDialog.show(a, vehicle())
                dialogs.centered(a, ShadowDialog.getLatestDialog())
            },
            "s26-tarifs" to { a ->
                VoltTariffsDialog.show(a, vehicle()) {}
                dialogs.centered(a, ShadowDialog.getLatestDialog())
            },
            "s27-retour-nav" to dialogs::navBack,
            "s28-reprise" to dialogs::resume,
        ) + VoltA61FormScenes.scenes()
    }

    private companion object {
        const val MIN_MS = 60_000L
        const val NARROW_PX = 110
        const val WIDE_PX = 2000
        val SIZES = listOf(320 to 640, 412 to 915)
        val FONTS = listOf(1.0f, 2.0f)
        val EXTRA_SIZES = listOf(600 to 960, 800 to 1280)
        const val EXTRA_FONT = 1.5f
    }
}
