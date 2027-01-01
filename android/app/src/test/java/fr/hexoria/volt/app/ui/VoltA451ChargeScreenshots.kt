package fr.hexoria.volt.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltChargeActivity
import fr.hexoria.volt.app.VoltChargeFragment
import fr.hexoria.volt.app.VoltChargeStore
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltRoadAhead
import fr.hexoria.volt.ev.BaseVehicleDataProvider
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.ConnectionState
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.EnergyConsumptionEstimator
import fr.hexoria.volt.ev.ManualVehicleDataProvider
import fr.hexoria.volt.ev.RouteSegment
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.charge.ChargeSession
import fr.hexoria.volt.ev.charge.ChargeStart
import fr.hexoria.volt.ev.charge.RestOfTrip
import fr.hexoria.volt.ev.charge.RoadAhead
import fr.hexoria.volt.ev.cost.ChargerKind
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.garage.GarageVehicle
import java.io.File
import org.junit.After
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
 * Alpha 4.5.1 charging stop screen in all its states (not charging, target already reached or equal, target raised,
 * charging with an estimated, OBD2 or typed level, target reached while charging, no vehicle) at 320, 412 and 600 dp,
 * fonts ×1.0, ×1.5 and ×2.0, day and night, in French. At ×2.0 the screen is also captured scrolled to the bottom.
 * Skipped unless VOLT_SCREENSHOTS_DIR is set; VOLT_CHARGE_ONLY (comma separated scene names) narrows the run.
 * Levels, vehicles and sessions are test fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w412dp-h915dp-xhdpi")
class VoltA451ChargeScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let { File(it, "charge") }
    private val only: Set<String>? = System.getenv("VOLT_CHARGE_ONLY")?.split(',')?.map { it.trim() }?.toSet()

    private class Fixed(private val battery: BatteryState) : BaseVehicleDataProvider() {
        override fun start() = publish(ConnectionState.CONNECTED, battery)

        override fun stop() = Unit
    }

    /** One state of the screen: the battery VoltNav knows, the session in progress, the asked target. */
    private class Scene(
        val name: String,
        val vehicle: Boolean = true,
        val battery: (Long) -> BatteryState? = { null },
        val session: ((Long) -> ChargeSession)? = null,
        val target: Double? = null,
        val road: RoadAhead? = null,
    )

    private val onRoute = VoltRoadAhead.now

    /** 220 km of motorway with a charge planned half way. */
    private val trip = VehicleProfile.PEUGEOT_E208_2020.let { car ->
        val station = ChargingStation("s", "", 0.0, 0.0, 100.0, setOf(Connector.CCS), source = "test")
        val route = List(22) { RouteSegment(10.0, 110.0) }
        RestOfTrip(route, listOf(StationOnRoute(station, 110.0, 0.0)), car, EnergyConsumptionEstimator(car))
    }

    private val direct = VehicleProfile.PEUGEOT_E208_2020.let { car ->
        RestOfTrip(List(11) { RouteSegment(10.0, 110.0) }, emptyList(), car, EnergyConsumptionEstimator(car))
    }

    @After
    fun tearDown() {
        VoltRoadAhead.now = onRoute
        VoltChargeStore.end(RuntimeEnvironment.getApplication(), null)
        VoltVehicle.use(null)
        VoltGarage.resetForTests()
        ShadowDialog.getLatestDialog()?.dismiss()
    }

    @Test
    fun day() = captures("notnight")

    @Test
    fun night() = captures("night")

    private fun captures(theme: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        for (scene in scenes().filter { only == null || it.name in only }) {
            for ((width, height) in SIZES) {
                for (font in FONTS) {
                    RuntimeEnvironment.setQualifiers("fr-rFR-w${width}dp-h${height}dp-port-$theme-xhdpi")
                    RuntimeEnvironment.setFontScale(font)
                    val label = "${scene.name}-$width-f${(font * 10).toInt()}-$theme"
                    render(scene, label, dir, scrolled = font >= LARGE_FONT)
                }
            }
        }
    }

    private fun render(scene: Scene, label: String, dir: File, scrolled: Boolean) {
        val app = RuntimeEnvironment.getApplication()
        val now = System.currentTimeMillis()
        VoltChargeStore.end(app, null)
        File(app.filesDir, GarageFile.FILE_NAME).delete()
        VoltGarage.resetForTests()
        if (scene.vehicle) {
            VoltGarage.update(app) {
                it.put(GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020))
                    .put(GarageEntries.manualElectric("other", "Renault Mégane E-Tech", 60.0, null, null))
            }
        }
        val battery = scene.battery(now)
        VoltVehicle.use(battery?.let(::Fixed), VehicleProfile.PEUGEOT_E208_2020)
        scene.session?.let { VoltChargeStore.start(app, it(now)) }
        VoltRoadAhead.now = { scene.road?.let { VoltRoadAhead.Seen(it, if (it.toNextCharge) trip else direct) } }
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        val activity = controller.setup().get()
        scene.target?.let { activity.intent = Intent().putExtra(VoltChargeActivity.EXTRA_TARGET, it) }
        save(VoltScreenshots.fragmentScreen(activity, R.string.volt_charge_title, VoltChargeFragment()), dir, label)
        if (scrolled) {
            findScroll(activity.window.decorView)?.let { s ->
                s.scrollTo(0, (s.getChildAt(0)?.height ?: 0) - s.height)
                save(VoltScreenshots.capture(activity.window.decorView), dir, "$label-bas")
            }
        }
        ShadowDialog.getLatestDialog()?.dismiss()
        controller.pause().stop().destroy()
        VoltChargeStore.end(app, null)
    }

    private fun save(bitmap: Bitmap, dir: File, label: String) {
        File(dir, "$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun findScroll(view: View): ScrollView? = when (view) {
        is ScrollView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findScroll(view.getChildAt(it)) }
        else -> null
    }

    private fun scenes(): List<Scene> = listOf(
        Scene("c1-pret", battery = { now -> typed(54.0, now - 15 * MIN_MS) }),
        Scene("c2-deja-au-dessus", battery = { now -> typed(82.0, now - 15 * MIN_MS) }),
        Scene("c3-egal-cible", battery = { now -> typed(80.0, now - 15 * MIN_MS) }),
        Scene("c4-cible-relevee", battery = { now -> typed(82.0, now - 15 * MIN_MS) }, target = 90.0),
        Scene(
            "c5-en-cours-estime",
            battery = { now -> typed(38.0, now - 15 * MIN_MS) },
            session = { now -> session(38.0, now - 14 * MIN_MS) },
        ),
        Scene(
            "c6-en-cours-obd",
            battery = { now -> obd(61.0, now - MIN_MS) },
            session = { now -> session(38.0, now - 14 * MIN_MS) },
        ),
        Scene(
            "c7-en-cours-saisi",
            battery = { now -> typed(58.0, now - 3 * MIN_MS) },
            session = { now -> session(38.0, now - 14 * MIN_MS) },
        ),
        Scene(
            "c8-en-cours-atteint",
            battery = { now -> typed(38.0, now - 95 * MIN_MS) },
            session = { now -> session(38.0, now - 90 * MIN_MS) },
        ),
        Scene("c9-sans-vehicule", vehicle = false),
        Scene(
            "c10-en-cours-arrivee",
            battery = { now -> typed(52.0, now - 3 * MIN_MS) },
            session = { now -> session(38.0, now - 14 * MIN_MS) },
            road = RoadAhead(41.3, 3.2, toNextCharge = true),
        ),
        Scene(
            "c11-en-cours-conseil",
            battery = { now -> typed(52.0, now - 3 * MIN_MS) },
            session = { now -> session(38.0, now - 14 * MIN_MS).apply { changeTarget(60.0) } },
            road = RoadAhead(48.9, 3.8, toNextCharge = false),
        ),
    )

    private fun session(startSoc: Double, startMs: Long) = ChargeSession(
        VoltChargeStore.car(),
        ChargerKind.DC,
        DC_KW,
        ChargeStart(startSoc, 2.0, startMs),
        TARGET,
    )

    private fun typed(soc: Double, atMs: Long): BatteryState =
        ManualVehicleDataProvider().apply { restore(soc, atMs) }.lastBattery!!

    private fun obd(soc: Double, atMs: Long) = BatteryState(
        soc,
        atMs,
        DataOrigin.MEASURED,
        source = TelemetrySource.OBD2,
        trust = DataTrust.APPROVED_BY_DRIVER,
    )

    private companion object {
        const val MIN_MS = 60_000L
        const val DC_KW = 50.0
        const val TARGET = 80.0
        const val LARGE_FONT = 2.0f
        val SIZES = listOf(320 to 640, 412 to 915, 600 to 960)
        val FONTS = listOf(1.0f, 1.5f, 2.0f)
    }
}
