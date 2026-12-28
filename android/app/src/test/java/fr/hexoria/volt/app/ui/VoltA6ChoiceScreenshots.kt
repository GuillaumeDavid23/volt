package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.isVisible
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import fr.hexoria.volt.app.VoltFuel
import fr.hexoria.volt.app.VoltFuelPlan
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltNearest
import fr.hexoria.volt.app.VoltSetup
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ChargingStation
import fr.hexoria.volt.ev.Connector
import fr.hexoria.volt.ev.StationOnRoute
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.fuel.FuelPrices
import fr.hexoria.volt.ev.fuel.FuelPricesInfo
import fr.hexoria.volt.ev.garage.FuelType
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.Powertrain
import fr.hexoria.volt.ev.garage.Provenance
import fr.hexoria.volt.ev.nearest.NearestFix
import fr.hexoria.volt.ev.refuel.FuelNeed
import fr.hexoria.volt.ev.refuel.FuelStop
import fr.hexoria.volt.ev.refuel.PumpPrice
import fr.hexoria.volt.ev.refuel.RefuelAdvisor
import fr.hexoria.volt.ev.refuel.RefuelPlanner
import fr.hexoria.volt.ev.trip.DestinationStay
import fr.hexoria.volt.ev.trip.OnSiteCharge
import fr.hexoria.volt.ev.trip.StopReplacement
import fr.hexoria.volt.ev.trip.TripSheet
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * Alpha 6: fuel stops and charge at the destination, with made-up stations.
 * Skipped unless VOLT_SCREENSHOTS_DIR is set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr-rFR-w360dp-h740dp-xhdpi")
class VoltA6ChoiceScreenshots {
    private val outDir: File? = System.getenv("VOLT_SCREENSHOTS_DIR")?.let(::File)
    private val nowS = System.currentTimeMillis() / 1000

    @Suppress("LongParameterList")
    private fun stop(brand: String, km: Double, detourMin: Int, eur: Double?, days: Int = 0, open: Boolean? = true) =
        FuelStop(
            brand,
            brand,
            km,
            detourMin * 0.8,
            detourMin * 60.0,
            setOf(FuelType.DIESEL),
            eur?.let { mapOf(FuelType.DIESEL to PumpPrice(it, nowS - days * 86_400L)) }.orEmpty(),
            open = open,
        )

    private val shown = VoltFuelPlan.Shown(
        RefuelPlanner.plan(
            listOf(
                stop("TotalEnergies, Assevillers", 118.0, 1, 1.989),
                stop("Intermarché, Péronne", 124.0, 7, 1.729, days = 1),
                stop("Carrefour Market, Bapaume", 150.0, 9, 1.719, days = 3, open = null),
                stop("Station-service, Arras", 171.0, 6, null, open = null),
            ),
            RefuelAdvisor.Request(FuelType.DIESEL, FuelNeed.COMFORT, 260.0, 42.0, 5.6, 120.0),
            420.0,
            RefuelPlanner.Tank(780.0, 50.0),
        ),
        FuelPrices(
            FuelPricesInfo("FR", "EUR", "1", nowS - 3600, nowS, "Prix des carburants en France, Licence Ouverte"),
            emptyList(),
        ),
    )

    @Suppress("LongParameterList")
    private fun replacement(name: String, network: String, kw: Double, extraS: Double, eur: Double?, km: Double) =
        StopReplacement.Choice(
            StationOnRoute(
                ChargingStation(name, name, 0.0, 0.0, kw, setOf(Connector.CCS), network = network, source = "sample"),
                180.0,
                km,
            ),
            ChargePlan(true, emptyList(), 15.0, 0.0, 0.0),
            extraS < 600,
            0.0,
            extraS,
            eur?.let { Money.Known(it, Provenance.ESTIMATED) } ?: Money.unknown("price"),
            0.0,
        )

    private val replacements = listOf(
        replacement("Aire de Rouillé Pamproux", "TotalEnergies", 175.0, 180.0, 14.2, 0.0),
        replacement("Fastned Poitiers", "Fastned", 300.0, 420.0, 13.1, 3.0),
        replacement("Supercharger Poitiers", "Tesla", 250.0, 660.0, null, 4.0),
    )

    private val electric = GarageEntries.manualElectric("e", "Peugeot e-208", 46.0, 100.0)

    private val near = listOf(
        "Ionity Aire de Poitiers Sud" to
            "≈ 2,1 km · jusqu’à 350 kW · 100 kW pour votre véhicule · 31 % à l'arrivée",
        "Fastned Poitiers" to "≈ 4,8 km, derrière vous · jusqu’à 300 kW · 100 kW pour votre véhicule",
        "Lidl" to "≈ 6,0 km · jusqu’à 50 kW",
    ).map { (name, detail) -> VoltNearest.Row(name, detail, null, 0.0, 0.0) }

    @Before
    fun emptyGarage() = VoltGarage.resetForTests()

    @Test
    fun light() = render("light")

    @Test
    fun darkLargeFont() {
        RuntimeEnvironment.setQualifiers("+night")
        RuntimeEnvironment.setFontScale(1.3f)
        render("dark-font130")
    }

    private fun render(theme: String) {
        val dir = outDir
        assumeTrue("VOLT_SCREENSHOTS_DIR not set", dir != null)
        dir!!.mkdirs()
        scenes().forEach { (name, scene) ->
            val a = Robolectric.buildActivity(AppCompatActivity::class.java).apply { get().setTheme(R.style.MwmTheme) }
                .setup().get()
            File(dir, "$name-$theme.png").outputStream().use { scene(a).compress(Bitmap.CompressFormat.PNG, 100, it) }
            ShadowDialog.getLatestDialog()?.dismiss()
        }
    }

    private fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "80-fuel-row" to ::row,
        "81-fuel-stops" to { a -> dialog(a) { VoltFuelStopsDialog.show(a, shown) {} } },
        "82-fuel-others" to { a ->
            dialog(a) {
                VoltFuelStopsDialog.show(a, shown) {}
                val other = a.getString(R.string.volt_fuel_other_stations)
                views(ShadowDialog.getLatestDialog().window!!.decorView)
                    .first { (it as? TextView)?.text?.toString() == other }.performClick()
            }
        },
        "84-petrol-unknown" to { a -> petrol(a, null) },
        "85-petrol-gauge" to { a -> dialog(a) { VoltFuelLevel.ask(a) {} } },
        "86-petrol-home" to { a -> petrol(a, 21.0) },
        "87-petrol-vehicle" to { a -> VoltA45FinHomeScreenshots().dashboard(a) },
        "93-plug-in-home" to { a ->
            plugIn(a)
            VoltA45FinHomeScreenshots().homeBar(a)
        },
        "94-plug-in-vehicle" to { a ->
            plugIn(a)
            VoltA45FinHomeScreenshots().dashboard(a)
        },
        "88-charger-details" to { a ->
            val step = VoltTripSamples.royanInput().sheet!!.steps.filterIsInstance<TripSheet.Step.Charge>().first()
            dialog(a) { VoltStopSheet.show(a, step) }
        },
        "88b-charger-more" to { a ->
            val step = VoltTripSamples.royanInput().sheet!!.steps.filterIsInstance<TripSheet.Step.Charge>().first()
            dialog(a) { VoltStopSheet.show(a, step, full = true) }
        },
        "89-replace" to { a ->
            dialog(a) { VoltReplaceDialog.present(a, "ion", "Ionity Aire de Poitiers Sud", replacements) {} }
        },
        "90-charge-choice" to { a -> dialog(a) { VoltChargeChoiceDialog.show(a, electric) } },
        "91-tariffs" to { a -> dialog(a) { VoltTariffsDialog.show(a, electric) {} } },
        "92-nearest" to { a ->
            val fix = NearestFix(49.9, 2.3, 8.0, 1_000, null, null)
            val snapshot = VoltNearest.Snapshot(VoltNearest.Kind.CHARGER, fix, null, null, null, 0)
            dialog(a) { VoltNearest.present(a, snapshot, near) }
        },
        "83-stay" to { a ->
            dialog(a) { VoltStayDialog.show(a, DestinationStay(OnSiteCharge.YES, 7.4, 180, returnPlanned = true)) }
        },
    )

    /** The home bar with a petrol car, whose gauge the driver gave when [level] is set. */
    private fun petrol(a: AppCompatActivity, level: Double?): Bitmap {
        val car = GarageEntries.manualFuel("p", "Renault Clio TCe 90", Powertrain.PETROL, FuelType.SP95_E10, 6.0)
            .corrected(tankLiters = 42.0)
        if (VoltGarage.selected(a) == null) VoltGarage.update(a) { it.put(car) }
        level?.let { VoltFuel.typed(a, "p", it) }
        return VoltA45FinHomeScreenshots().homeBar(a)
    }

    /** A plug-in hybrid with both levels typed by the driver. */
    private fun plugIn(a: AppCompatActivity) {
        val car = GarageEntries.manualPlugIn("h", "Peugeot 308 Hybrid", FuelType.SP95_E10, 10.0, 6.4)
            .corrected(tankLiters = 40.0)
        VoltGarage.update(a) { it.put(car).select(car.id) }
        VoltSetup.enterManual(a, 80.0)
        VoltFuel.typed(a, car.id, 20.0)
    }

    private fun row(a: AppCompatActivity): Bitmap {
        val root = FrameLayout(a)
        val row = LayoutInflater.from(a).inflate(R.layout.volt_route_cost, root, false)
        row.isVisible = true
        row.findViewById<TextView>(R.id.volt_route_cost_text).text =
            "≈ 23,4 l · 5,6 l/100 km\nPlein à prévoir d'ici 200 km environ, pour garder 50 km de réserve"
        row.findViewById<TextView>(R.id.volt_route_cost_hint).text = "Prix indicatifs"
        row.findViewById<TextView>(R.id.volt_route_cost_fuel).apply {
            isVisible = true
            text = VoltFuelText.advised(a, shown.plan.stops.first().choice)
        }
        root.addView(row)
        a.setContentView(root)
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun dialog(a: AppCompatActivity, show: () -> Unit): Bitmap {
        a.setContentView(FrameLayout(a))
        show()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        return VoltA45Fin2DialogsScreenshots().centered(a, ShadowDialog.getLatestDialog())
    }

    private fun views(v: View): Sequence<View> =
        sequenceOf(v) + ((v as? ViewGroup)?.children?.flatMap(::views) ?: emptySequence())
}
