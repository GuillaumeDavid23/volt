package fr.hexoria.volt.app.ui

import android.graphics.Bitmap
import android.os.Looper
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R
import com.google.android.material.button.MaterialButtonToggleGroup
import fr.hexoria.volt.app.VoltGarage
import fr.hexoria.volt.app.VoltQuestionCard
import fr.hexoria.volt.app.smart.VoltSmart
import fr.hexoria.volt.app.smart.VoltSmartDetails
import fr.hexoria.volt.app.smart.VoltSmartPanel
import fr.hexoria.volt.app.smart.VoltSmartPrefsSheet
import fr.hexoria.volt.app.smart.VoltSmartStrip
import fr.hexoria.volt.app.smart.VoltSmartStudies
import fr.hexoria.volt.app.smart.VoltSmartText
import fr.hexoria.volt.ev.ChargePlan
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.cost.Money
import fr.hexoria.volt.ev.garage.Garage
import fr.hexoria.volt.ev.garage.GarageEntries
import fr.hexoria.volt.ev.garage.GarageFile
import fr.hexoria.volt.ev.routing.TollInfo
import fr.hexoria.volt.ev.smart.ChargeOption
import fr.hexoria.volt.ev.smart.ChargeWay
import fr.hexoria.volt.ev.smart.DepartureOption
import fr.hexoria.volt.ev.smart.Headline
import fr.hexoria.volt.ev.smart.LiveRoute
import fr.hexoria.volt.ev.smart.LiveTopic
import fr.hexoria.volt.ev.smart.RoadFigures
import fr.hexoria.volt.ev.smart.RouteFigures
import fr.hexoria.volt.ev.smart.Saving
import fr.hexoria.volt.ev.smart.SpeedOption
import fr.hexoria.volt.ev.smart.StudiedPlan
import fr.hexoria.volt.ev.smart.TripAdvisor
import fr.hexoria.volt.ev.smart.TripMoney
import fr.hexoria.volt.ev.smart.TripStyle
import fr.hexoria.volt.ev.toll.TollEstimate
import fr.hexoria.volt.ev.trip.PlannedDeparture
import fr.hexoria.volt.ev.trip.TripOption
import java.io.File
import java.time.ZoneId
import org.robolectric.Shadows.shadowOf

/**
 * The smart planner in the preparation sheet: the real layouts, the real advisor, made-up figures shaped like the
 * reference trips. Not a capture of a drive.
 */
object VoltSmartScenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "63a-smart-three" to { a -> scene(a, THREE) },
        "63b-smart-three-open" to { a -> scene(a, THREE, expanded = true) },
        "63c-smart-two" to { a -> scene(a, listOf(THREE[1].copy(active = false), THREE[0])) },
        "63d-smart-one" to { a -> scene(a, listOf(CHARGE)) },
        "63e-smart-one-open" to { a -> scene(a, listOf(CHARGE), expanded = true, studies = true) },
        "63f-smart-searching" to { a -> scene(a, listOf(CHARGE), searching = true) },
        "63g-smart-unknown-toll" to { a -> scene(a, UNPRICED, expanded = true) },
        "63i-smart-charges" to { a -> scene(a, CHARGES) },
        "63j-smart-arrive-by" to ::arriveBy,
        "63h-smart-preferences" to ::preferences,
        "63k-smart-other-route" to ::otherRoute,
    )

    /** While driving: another route became faster. */
    private fun otherRoute(a: AppCompatActivity): Bitmap {
        val root = FrameLayout(a).apply { setBackgroundResource(R.drawable.bg_volt_sheet) }
        val card = LayoutInflater.from(a).inflate(R.layout.volt_question_card, root, false)
        root.addView(card)
        a.setContentView(root)
        val saving = Saving(8.4, 0.0, false)
        val route = LiveRoute(1, LiveTopic.FASTER_ROUTE, 12 * M, saving, 19 * M, false, 14.0)
        card.isVisible = true
        VoltQuestionCard.show(card, DriverQuestion.OtherRoute(route)) {}
        shadowOf(Looper.getMainLooper()).idle()
        return VoltScreenshots.capture(card)
    }

    private const val M = 60.0
    private val LATER_MS = System.currentTimeMillis() + 3_600_000L

    @Suppress("LongParameterList")
    private fun route(n: Int, min: Int, km: Double, eur: Double, soc: Double, toll: TollEstimate): TripOption {
        val roads = if (toll == TollEstimate.NoToll) TollInfo.None else TollInfo.Tolled(km * TOLLED)
        return VoltTripSamples.option(n, n == 0, min * M, km, emptyList(), soc, eur, roads)
            .copy(tollPrice = toll, checked = true)
    }

    private val THREE = listOf(
        route(0, 121, 131.0, 4.6, 22.0, TollEstimate.NoToll),
        route(1, 96, 139.0, 5.4, 14.0, TollEstimate.Priced(14.7, listOf("grid"))),
        route(2, 104, 133.0, 5.0, 18.0, TollEstimate.Priced(5.2, listOf("grid"))),
    )

    private val UNPRICED = listOf(
        route(0, 96, 139.0, 5.4, 14.0, TollEstimate.Unknown(TollEstimate.NO_TARIFF)),
        route(1, 121, 131.0, 4.6, 22.0, TollEstimate.NoToll),
    )

    private val BEAUNE = VoltTripSamples.stop(
        "bea",
        "Aire de Beaune",
        "Ionity",
        350.0,
        96.0,
        16.0 to 56.0,
        21 * M,
        62 * M,
    )
    private val CHARGE = VoltTripSamples.option(0, true, 185 * M, 262.0, listOf(BEAUNE), 16.0, 14.1, TollInfo.None)
        .copy(tollPrice = TollEstimate.Priced(22.4, listOf("grid")), toll = TollInfo.Tolled(190.0))

    private val CHARGES = listOf(
        CHARGE,
        VoltTripSamples.option(1, false, 236 * M, 251.0, listOf(BEAUNE), 18.0, 12.2, TollInfo.None)
            .copy(tollPrice = TollEstimate.NoToll, checked = true),
    )

    private fun figures(o: TripOption) = RouteFigures(
        o,
        TripMoney(o.energyCost, RouteFigures.tollOf(o)),
        RoadFigures(o.distanceKm - 6, 0.0, 0.0, 6.0, 12, 0),
    )

    private fun found(shown: RouteFigures): VoltSmartStudies.Found {
        val plan = StudiedPlan(shown, ChargePlan(true, emptyList(), 16.0, 0.0, 0.0), null)
        val charges = listOf(
            ChargeOption(ChargeWay.CHEAPEST, plan, Headline.SavesMoney(4.2, true, 9, 0, false)),
            ChargeOption(ChargeWay.QUICKEST, plan, Headline.SavesTime(5, 1.8, true)),
        )
        val skip = shown.copy(
            option = shown.option.copy(stops = emptyList(), driveS = 200 * M, arrivalSocPercent = 12.0),
        )
        val slow = shown.copy(option = shown.option.copy(driveS = 191 * M, arrivalSocPercent = 19.0))
        val speeds = listOf(
            SpeedOption(null, shown, 0.0),
            SpeedOption(120, slow, 180.0, Headline.SavesMoney(1.6, true, 6, 0, false)),
            SpeedOption(110, skip, 180.0, Headline.SavesBoth(6, 5.1, true)),
        )
        return VoltSmartStudies.Found(
            shown.copy(
                money = shown.money.copy(
                    paidOnTheWay = Money.of(9.9, (shown.option.energyCost as Money.Known).provenance),
                ),
            ),
            charges,
            speeds,
            listOf(
                DepartureOption(LATER_MS, slow, Headline.Equivalent),
                DepartureOption(LATER_MS + 3_600_000L, slow, Headline.CostsMore(14, 2.1)),
            ),
        )
    }

    private fun scene(
        a: AppCompatActivity,
        options: List<TripOption>,
        expanded: Boolean = false,
        studies: Boolean = false,
        searching: Boolean = false,
    ): Bitmap {
        val active = options.first { it.active }
        val advice = TripAdvisor(TripStyle.SMART).advise(options.map(::figures), options.first().id, null)
        val shown = figures(active)
        val input = VoltTripSamples.input(VoltTripSamples.options(active), 84.0, "Dijon", emptyList())
        val details =
            VoltSmartDetails.Input(
                advice,
                shown,
                VoltSmartText.name(TripStyle.SMART),
                if (studies) found(shown) else null,
            )
        return VoltPrepScenes.sheet(a, input, expanded) { sheet, panel ->
            val strip = VoltSmartStrip.Input(advice, active.id.variant, searching)
            VoltSmartPanel.show(sheet, panel, strip, details, object : VoltSmartDetails.Actions {})
            VoltSmartPanel.replace(sheet, panel)
        }
    }

    private fun preferences(a: AppCompatActivity): Bitmap {
        VoltSmart.avoidsTolls = { false }
        VoltSmart.setStyle(a, TripStyle.SMART)
        val car = GarageEntries.manualElectric("e", "Peugeot e-208", 46.0, 100.0)
        val garage = File(a.applicationContext.filesDir, GarageFile.FILE_NAME)
        GarageFile.write(garage, Garage().put(car).select(car.id))
        VoltGarage.resetForTests()
        val form = VoltSmartPrefsSheet.show(a) {}
        shadowOf(Looper.getMainLooper()).idle()
        val image = VoltScreenshots.capture(form.rootView)
        garage.delete()
        VoltGarage.resetForTests()
        return image
    }

    private fun arriveBy(a: AppCompatActivity): Bitmap {
        val at = PlannedDeparture.at(System.currentTimeMillis(), 1, 8, 30, ZoneId.systemDefault())
        val form = VoltDepartureSheet.show(a, at, onArriveBy = {}) {}
        form.findViewById<MaterialButtonToggleGroup>(R.id.volt_departure_kind).check(R.id.volt_departure_by)
        shadowOf(Looper.getMainLooper()).idle()
        return VoltScreenshots.capture(form.rootView)
    }

    private const val TOLLED = 0.8
}
