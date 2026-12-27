package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltGarageFragment
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.app.trips.VoltSavedTrips
import fr.hexoria.volt.app.trips.VoltSavedTripsFragment
import fr.hexoria.volt.ev.VehicleProfile
import fr.hexoria.volt.ev.VoltVehicle
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageVehicle
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.trip.SavedStop
import fr.hexoria.volt.ev.trip.SavedTrip
import fr.hexoria.volt.ev.trip.SavedTrips
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * « Mes véhicules » and « Mes trajets » of the 6.1: electric with and without a level, petrol, plug-in hybrid, empty;
 * day, night, large text. Skipped unless VOLT_SCREENSHOTS_DIR is set. Vehicles, places and levels are test fixtures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w384dp-h854dp-xxhdpi")
class VoltTripsGarageScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)
    private val app get() = RuntimeEnvironment.getApplication()

    private val peugeot = GarageVehicle.fromProfile(VehicleProfile.PEUGEOT_E208_2020)
    private val petrol = GarageEntries
        .manualFuel("petrol", "Renault Clio", Powertrain.PETROL, FuelType.SP95_E10, 5.6).corrected(tankLiters = 42.0)
    private val plugIn = GarageEntries
        .manualPlugIn("phev", "Peugeot 3008 hybride rechargeable", FuelType.SP95_E10, 11.0, 6.4)
        .corrected(tankLiters = 43.0)

    @Test
    fun day() = renderAll("jour")

    @Test
    fun night() {
        RuntimeEnvironment.setQualifiers("+night")
        renderAll("nuit")
    }

    @Test
    fun largeText() {
        RuntimeEnvironment.setQualifiers("w360dp-h780dp-night")
        RuntimeEnvironment.setFontScale(LARGE)
        renderAll("nuit-texte-200")
    }

    private fun renderAll(suffix: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        val scenes = listOf(
            "garage-electrique" to garage(level = LEVEL, peugeot),
            "garage-sans-niveau" to garage(level = null, peugeot),
            "garage-plusieurs" to garage(level = LEVEL, peugeot, petrol, plugIn),
            "garage-essence" to garage(level = LEVEL, petrol, peugeot),
            "garage-hybride" to garage(level = LEVEL, plugIn),
            "garage-vide" to garage(level = null),
            "trajets" to ::trips,
            "trajets-vide" to { a ->
                VoltSavedTrips.update(app) { SavedTrips() }
                VoltScreenshots.fragmentScreen(a, R.string.volt_trips_title, VoltSavedTripsFragment())
            },
        )
        scenes.forEach { (name, scene) ->
            val bitmap = scene(newActivity())
            File(dir, "$name-$suffix.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            reset()
        }
    }

    /** The first of [vehicles] is the active one. */
    private fun garage(level: Double?, vararg vehicles: GarageVehicle): (AppCompatActivity) -> Bitmap = { a ->
        reset()
        val active = vehicles.firstOrNull()
        VoltGarage.update(app) { old ->
            val empty = old.vehicles.fold(old) { garage, v -> garage.remove(v.id) }
            vehicles.fold(empty) { garage, v -> garage.put(v) }.let { if (active == null) it else it.select(active.id) }
        }
        if (level != null && active != null) {
            if (active.powertrain.burnsFuel) VoltFuel.typed(app, active.id, active.fuel!!.tankLiters!!.value / 2)
            if (active.powertrain.hasBattery) VoltSetup.enterManual(app, level)
        }
        VoltScreenshots.fragmentScreen(a, R.string.volt_garage_title, VoltGarageFragment())
    }

    private fun trips(a: AppCompatActivity): Bitmap {
        VoltGarage.update(app) { it.put(peugeot) }
        val lake = SavedStop(46.0, 6.0, "Lac d'essai")
        val charger = SavedStop(46.5, 5.5, "Aire d'essai", chargeId = "FR*1")
        val lea = SavedStop(46.7, 5.2, "Chez Léa")
        val trip =
            SavedTrip("1", "Vacances au lac", null, lake, listOf(lea, charger), peugeot.id, km = 412.0, usedMs = 3)
        VoltSavedTrips.update(app) {
            it.put(trip)
                .put(
                    trip.copy(
                        id = "2",
                        name = "Gare → Bureau",
                        start = lea.copy(title = "Gare"),
                        stops = emptyList(),
                        km = 18.0,
                        usedMs = 2,
                    ),
                )
                .put(trip.copy(id = "3", name = "Chez mes parents", stops = listOf(charger), km = 236.0, usedMs = 1))
        }
        return VoltScreenshots.fragmentScreen(a, R.string.volt_trips_title, VoltSavedTripsFragment())
    }

    private fun reset() {
        VoltGarage.resetForTests()
        VoltSetup.manual.clear()
        VoltVehicle.use(null)
    }

    private fun newActivity(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.MwmTheme)
        return controller.setup().get()
    }

    private companion object {
        const val LEVEL = 62.0
        const val LARGE = 2f
    }
}
