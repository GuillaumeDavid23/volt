package fr.hexoria.volt.app.testers

import android.graphics.Bitmap
import android.view.View
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.telemetry.TelemetryPrefs
import fr.hexoria.volt.app.ui.VoltScreenshots
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.telemetry.ConsentLevel
import fr.hexoria.volt.ev.testers.RecoveryCode
import fr.hexoria.volt.ev.testers.ReportCategory
import fr.hexoria.volt.ev.testers.ReportMarker
import fr.hexoria.volt.ev.testers.SentReport
import fr.hexoria.volt.ev.testers.Suspension
import fr.hexoria.volt.ev.testers.TesterAccess
import fr.hexoria.volt.ev.testers.TesterCode
import fr.hexoria.volt.ev.testers.TesterMission
import fr.hexoria.volt.ev.testers.TesterProfile
import fr.hexoria.volt.ev.testers.UserProfile
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The tester screens with an invented tester, in French, at 412 dp by day and by night and at 320 dp with a double
 * font. They always run (each page must open); pictures are written only when VOLT_SCREENSHOTS_DIR is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltTesterScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "testers") }

    @After
    fun tearDown() {
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
    }

    @Test
    fun day() = captures("notnight", 412, 915, 1f)

    @Test
    fun night() = captures("night", 412, 915, 1f)

    @Test
    fun wholePages() = captures("notnight", 412, 2100, 1f)

    @Test
    fun smallScreenAndDoubleFont() = captures("notnight", 320, 3600, 2f)

    private fun captures(theme: String, width: Int, height: Int, font: Float) {
        for ((name, scene) in scenes()) {
            RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h${height}dp-port-$theme-xhdpi")
            RuntimeEnvironment.setFontScale(font)
            VoltVehicle.use(ManualVehicleDataProvider().apply { restore(64.0, System.currentTimeMillis()) })
            VoltGarage.resetForTests()
            VoltGarage.update(RuntimeEnvironment.getApplication()) {
                it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020))
            }
            val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
            controller.get().setTheme(R.style.MwmTheme)
            val activity = controller.setup().get()
            val bitmap = scene(activity)
            outDir?.let { dir ->
                dir.mkdirs()
                File(dir, "$name-$width-$height-$theme.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }
            bitmap.recycle()
            controller.pause().stop().destroy()
            TesterStore(activity).clear()
        }
    }

    private fun enrol(a: AppCompatActivity, welcomed: Boolean, user: UserProfile? = null) {
        VoltTesters.save(a, TesterAccess("d-1", "k", TesterProfile("Camille", "alpha", emptySet(), MISSIONS), user))
        TelemetryPrefs(a).setLevels(setOf(ConsentLevel.TECH, ConsentLevel.ENERGY), 1L, erase = false)
        TesterStore(a).welcomed = welcomed
    }

    private fun page(a: AppCompatActivity, change: (VoltTesterFragment, View) -> Unit = NO_REPORT): Bitmap {
        val f = VoltTesterFragment()
        VoltScreenshots.fragmentScreen(a, R.string.volt_testers_title, f).recycle()
        change(f, f.requireView())
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun profile(a: AppCompatActivity, page: VoltProfileFragment.Page, code: String? = null): Bitmap {
        val f = VoltProfileFragment()
        VoltScreenshots.fragmentScreen(a, R.string.volt_profile_title, f).recycle()
        f.show(f.requireView(), page)
        code?.let { f.requireView().findViewById<TextView>(R.id.volt_profile_code).text = RecoveryCode.show(it) }
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "1-inscription" to { a ->
            page(a) { _, v ->
                v.findViewById<TextView>(R.id.volt_testers_code).text = TesterCode.show("7K2MQ8XWP4RD")
                v.findViewById<TextView>(R.id.volt_testers_name).text = "Camille80"
            }
        },
        "2-partage" to { a ->
            enrol(a, welcomed = false)
            TelemetryPrefs(a).setLevels(emptySet(), 1L, erase = false)
            page(a) { _, v ->
                // Nothing may be on before the tester touches it.
                assertEquals(0, SHARES.count { v.findViewById<CompoundButton>(it).isChecked })
            }
        },
        "3-premiers-pas" to { a ->
            enrol(a, welcomed = false)
            page(a) { f, v -> f.show(v, VoltTesterFragment.Page.START) }
        },
        "4-espace" to { a ->
            enrol(a, welcomed = true)
            TesterStore(a).markers = listOf(ReportMarker(System.currentTimeMillis() - 1, emptyMap(), emptyMap()))
            page(a) { f, v -> f.fillReports(v, REPORTS) }
        },
        "5-acces-termine" to { a ->
            enrol(a, welcomed = true)
            TesterStore(a).accessEnded = true
            page(a)
        },
        "8-suspendu" to { a ->
            enrol(a, welcomed = true, SUSPENDED)
            page(a)
        },
        "profil-1-pseudo" to { a -> profile(a, VoltProfileFragment.Page.EDIT) },
        "profil-2-code" to { a -> profile(a, VoltProfileFragment.Page.CODE, "7K2MQ8XWP4RD9ZH3TB6V") },
        "profil-3-retrouver" to { a -> profile(a, VoltProfileFragment.Page.RECOVER) },
        "profil-4-accueil" to { a ->
            enrol(a, welcomed = true, UserProfile("u", "Camille", null, tester = true, telemetry = true))
            profile(a, VoltProfileFragment.Page.HOME)
        },
        "6-signaler" to { a ->
            enrol(a, welcomed = true)
            val f = VoltReportFragment()
            VoltScreenshots.fragmentScreen(a, R.string.volt_testers_report_title, f).recycle()
            val chips = f.requireView().findViewById<ChipGroup>(R.id.volt_report_categories)
            assertEquals(ReportCategory.entries.size, chips.childCount)
            (chips.getChildAt(1) as Chip).isChecked = true
            f.requireView().findViewById<TextView>(R.id.volt_report_comment).text =
                "La voix a annoncé la sortie trop tard."
            VoltScreenshots.capture(a.window.decorView)
        },
        "7-en-conduisant" to { a ->
            enrol(a, welcomed = true)
            val f = VoltReportFragment()
            VoltScreenshots.fragmentScreen(a, R.string.volt_testers_report_title, f).recycle()
            f.requireView().findViewById<View>(R.id.volt_report_driving).visibility = View.VISIBLE
            f.requireView().findViewById<View>(R.id.volt_report_form).visibility = View.GONE
            VoltScreenshots.capture(a.window.decorView)
        },
    )

    private companion object {
        val SHARES = listOf(
            R.id.volt_share_tech,
            R.id.volt_share_nav,
            R.id.volt_share_energy,
            R.id.volt_share_trace,
            R.id.volt_share_corpus,
        )
        val NO_REPORT = { f: VoltTesterFragment, v: View -> f.fillReports(v, emptyList()) }
        val SUSPENDED = UserProfile(
            "u",
            "Camille",
            null,
            tester = true,
            telemetry = true,
            suspension = Suspension(
                1_797_000_000_000L,
                "api_abuse",
                "Votre accès a demandé dix mille fois la même carte en une heure.",
                "C’était un essai de ma part, il est arrêté.",
                "Merci, nous vérifions et rétablissons l’accès cette semaine.",
            ),
        )
        val MISSIONS = listOf(
            TesterMission(
                "m1",
                "Chercher une adresse près de chez vous",
                "Avant de partir, cherchez une rue que vous connaissez et vérifiez qu’elle est au bon endroit.",
            ),
        )
        val REPORTS = listOf(
            SentReport(
                "r1",
                1_797_000_000_000,
                ReportCategory.EXIT,
                "Sortie annoncée trop tard sur la rocade.",
                "fixed",
                "Merci, l’annonce est avancée.",
                30_513_100,
            ),
            SentReport(
                "r2",
                1_796_800_000_000,
                ReportCategory.RANGE,
                "Arrivée à 31 % au lieu de 24 %.",
                "in_progress",
                null,
                null,
            ),
        )
    }
}
