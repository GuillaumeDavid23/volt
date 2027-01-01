package fr.hexoria.volt.app.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.organicmaps.R
import app.organicmaps.routing.ChartHeaderAdapter
import app.organicmaps.routing.ManageRouteAdapter
import app.organicmaps.sdk.routing.RouteMarkData
import app.organicmaps.sdk.routing.RouteMarkType
import com.google.android.material.bottomsheet.BottomSheetBehavior
import fr.hexoria.volt.app.VoltQuestionCard
import fr.hexoria.volt.app.ui.VoltTripQuestionSheet.Shown
import fr.hexoria.volt.ev.ask.DriverQuestion
import fr.hexoria.volt.ev.charge.MealKind
import fr.hexoria.volt.ev.trip.PlannedDeparture
import java.time.ZoneId
import org.mockito.Mockito.mock
import org.robolectric.Shadows.shadowOf

/**
 * Route preparation sheet (Alpha 4 UI review): the real layouts drawn by VoltTripSheetView from the sample trips of
 * VoltTripSamples, the sheet collapsed at the height RoutingPlanFragment gives it (VoltCompactPanel) or
 * expanded, the map buttons moved as MapButtonsController and VoltNavButtons move them. Not a capture of a drive.
 */
object VoltPrepScenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "69-prep-one-charge" to { a ->
            sheet(a, VoltTripSamples.oneChargeInput(), expanded = false, question = true)
        },
        "69b-prep-one-charge-open" to { a ->
            sheet(a, VoltTripSamples.oneChargeInput(), expanded = true, question = true)
        },
        "70-prep-amiens" to { a -> sheet(a, VoltTripSamples.amiensInput(), expanded = false) },
        "70b-prep-amiens-open" to { a -> sheet(a, VoltTripSamples.amiensInput(), expanded = true) },
        "71-prep-royan" to { a -> sheet(a, VoltTripSamples.royanInput(), expanded = false) },
        "71b-prep-royan-open" to { a -> sheet(a, VoltTripSamples.royanInput(), expanded = true, openFirst = true) },
        "71c-prep-repas" to { a -> sheet(a, VoltTripSamples.mealInput(a), expanded = true) },
        "72-prep-compare" to { a -> sheet(a, VoltTripSamples.royanInput(routes = 3), expanded = true) },
        "72b-prep-compare-cards" to { a ->
            sheet(a, VoltTripSamples.royanInput(routes = 3), expanded = true, scrollToRoutes = true)
        },
        "72c-prep-three-routes" to { a ->
            sheet(a, VoltTripSamples.threeRoutesInput(), expanded = true, scrollToRoutes = true)
        },
        "73-prep-searching" to { a -> sheet(a, VoltTripSamples.searchingInput(), expanded = false) },
        "74b-prep-recharge-facultative" to { a ->
            sheet(a, VoltTripSamples.hesdinInput(kept = true), expanded = false)
        },
        "74-prep-hesdin-topup" to { a -> sheet(a, VoltTripSamples.hesdinInput(), expanded = true) },
        "76-prep-other-routes-coming" to { a ->
            sheet(a, VoltTripSamples.hesdinInput().copy(alone = R.string.volt_drive_routes_searching), expanded = true)
        },
        "76b-prep-three-folded" to { a -> sheet(a, VoltTripSamples.threeRoutesInput(), expanded = false) },
        "76c-prep-no-other" to { a ->
            val alone = R.string.volt_drive_routes_none_options
            sheet(a, VoltTripSamples.amiensInput().copy(alone = alone), expanded = false)
        },
        "75-prep-petrol-routes" to { a -> petrol(a) },
        "75b-prep-no-vehicle" to ::noVehicle,
        "78-prep-guidance-paused" to { a ->
            val paused = R.string.volt_trip_destination_paused
            sheet(a, VoltTripSamples.amiensInput().copy(destinationText = paused), expanded = false)
        },
        "79-prep-stops" to ::stops,
        "80-prep-departure" to { a -> sheet(a, tomorrow(VoltTripSamples.amiensInput()), expanded = false) },
        "81-departure-sheet" to ::departure,
        "82a-quick-battery" to { a -> quick(a, Shown.Battery(64)) },
        "82b-quick-departure" to { a -> quick(a, Shown.Departure) },
        "82c-quick-meal" to { a -> quick(a, Shown.Meal(setOf(MealKind.BAKERY))) },
        "82d-quick-arrival" to { a -> quick(a, Shown.Arrival("Dole")) },
        "82i-quick-way-back" to { a -> quick(a, Shown.WayBack("Abbeville")) },
        "82g-quick-after" to { a -> quick(a, Shown.After) },
        "82h-quick-changed" to { a -> quick(a, Shown.Changed(listOf("Borne B"), listOf("Borne A"))) },
        "82e-quick-wait" to { a -> quick(a, Shown.Wait) },
        "82f-quick-fuel" to { a -> quick(a, Shown.Fuel) },
        "77-prep-closure-avoided" to { a ->
            sheet(a, VoltTripSamples.hesdinInput(), expanded = true, closure = true)
        },
        "77b-prep-petrol-closure-avoided" to { a -> petrol(a, closure = true) },
    )

    /** The same trip, leaving tomorrow at 07:30. */
    private fun tomorrow(input: VoltTripSheetView.Input): VoltTripSheetView.Input {
        val at = PlannedDeparture.at(System.currentTimeMillis(), 1, 7, 30, ZoneId.systemDefault())
        return input.copy(nowMs = at, plannedMs = at)
    }

    /** The form over the preparation, with a day and a time already chosen. */
    private fun departure(a: AppCompatActivity): Bitmap {
        val at = tomorrow(VoltTripSamples.amiensInput()).plannedMs
        val form = VoltDepartureSheet.show(a, at) {}
        shadowOf(Looper.getMainLooper()).idle()
        return VoltScreenshots.capture(form.rootView)
    }

    /** One of the quick questions before a long trip. */
    private fun quick(a: AppCompatActivity, shown: Shown): Bitmap {
        val sheet = VoltTripQuestionSheet(a, object : VoltTripQuestionSheet.Answers {})
        sheet.show(shown)
        sheet.dialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        return VoltScreenshots.capture(sheet.view.rootView)
    }

    private fun askCharge(sheet: View, where: String?) = sheet.findViewById<View>(R.id.volt_nav_question).run {
        isVisible = true
        VoltQuestionCard.show(this, DriverQuestion.ChargeThere(where)) {}
    }

    /** The panel of a petrol car opened on its routes. */
    private fun petrol(a: AppCompatActivity, closure: Boolean = false): Bitmap {
        val root = FrameLayout(a).apply { setBackgroundResource(R.drawable.bg_volt_sheet) }
        val panel = LayoutInflater.from(a).inflate(R.layout.altitude_chart_panel, root, false)
        root.addView(panel)
        a.setContentView(root)
        panel.findViewById<TextView>(R.id.time).isVisible = false
        val row = panel.findViewById<View>(R.id.volt_route_cost).apply { isVisible = true }
        row.findViewById<TextView>(R.id.volt_route_cost_text).text = "environ 11,80 € de carburant · sans péage"
        row.findViewById<TextView>(R.id.volt_route_cost_hint).setText(R.string.volt_cost_hint_estimated)
        VoltRouteCost.bindRoutes(row, VoltTripSamples.driveRoutes())
        if (closure) showClosure(panel)
        return VoltScreenshots.capture(a.window.decorView)
    }

    /** The stops of the trip, the charger's long name included. */
    private fun stops(a: AppCompatActivity): Bitmap {
        val list = RecyclerView(a).apply { setBackgroundResource(R.drawable.bg_volt_sheet) }
        list.layoutManager = LinearLayoutManager(a)
        fun point(title: String, type: RouteMarkType) = RouteMarkData(title, "", type, 0, true, false, false, 49.0, 2.0)
        val points = arrayOf(
            point("Amiens", RouteMarkType.Start),
            point("Auchan - Villers-Bretonneux", RouteMarkType.Intermediate),
            point("Reims", RouteMarkType.Finish),
        )
        list.adapter = ManageRouteAdapter(a, points, mock(ManageRouteAdapter.ManageRouteListener::class.java))
        a.setContentView(list)
        return VoltScreenshots.capture(a.window.decorView)
    }

    /** The top of the planning sheet without a vehicle in the garage. */
    private fun noVehicle(a: AppCompatActivity): Bitmap {
        val root = FrameLayout(a).apply { setBackgroundColor(MAP_LIGHT) }
        val planning = LayoutInflater.from(a).inflate(R.layout.routing_bottom_sheet, root, false)
        root.addView(planning)
        val sheet = planning.findViewById<View>(R.id.routing_sheet_frame).apply { isVisible = true }
        val bar = planning.findViewById<View>(R.id.routing_bottom_buttons).apply { isVisible = true }
        val panel = LayoutInflater.from(a).inflate(R.layout.altitude_chart_panel, root, false) as ViewGroup
        panel.findViewById<TextView>(R.id.time).isVisible = false
        planning.findViewById<TextView>(R.id.volt_plan_total).run {
            isVisible = true
            text = VoltTripSheetView.total(a, 5760, 118.0, "10:36")
        }
        val list = planning.findViewById<RecyclerView>(R.id.manage_route_list)
        list.layoutManager = LinearLayoutManager(a)
        list.adapter = ChartHeaderAdapter(panel)
        val row = panel.findViewById<View>(R.id.volt_route_cost).apply { isVisible = true }
        VoltRouteCost.bindRoutes(row, VoltTripSamples.driveRoutes())
        a.setContentView(root)
        val behavior = BottomSheetBehavior.from(sheet)
        VoltCompactPanel(sheet, panel, bar, behavior) { it.getString(R.string.volt_trip_destination, "Abbeville") }
            .update()
        behavior.state = BottomSheetBehavior.STATE_EXPANDED
        VoltScreenshots.capture(a.window.decorView)
        return VoltScreenshots.capture(a.window.decorView)
    }

    /** As VoltRouteClosures, which needs the engine; the road and the time are made up. */
    private fun showClosure(panel: View) = panel.findViewById<TextView>(R.id.volt_route_closure).run {
        text = context.getString(R.string.volt_traffic_route_avoids_closure, "N22, Bison Futé, 22:40")
        isVisible = true
    }

    @Suppress("LongMethod", "LongParameterList", "CyclomaticComplexMethod")
    internal fun sheet(
        a: AppCompatActivity,
        input: VoltTripSheetView.Input,
        expanded: Boolean,
        openFirst: Boolean = false,
        scrollToRoutes: Boolean = false,
        closure: Boolean = false,
        question: Boolean = false,
        after: (View, View) -> Unit = { _, _ -> },
    ): Bitmap {
        val night = a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val inflater = LayoutInflater.from(a)
        val root = FrameLayout(a).apply { setBackgroundColor(if (night) MAP_DARK else MAP_LIGHT) }
        val buttons = inflater.inflate(R.layout.map_buttons_layout_regular, root, false)
        root.addView(buttons)
        // The home bar is hidden while a route is planned.
        buttons.findViewById<View>(R.id.map_buttons_bottom)?.isVisible = false
        val planning = inflater.inflate(R.layout.routing_bottom_sheet, root, false)
        root.addView(planning)
        val sheet = planning.findViewById<View>(R.id.routing_sheet_frame).apply { isVisible = true }
        val bar = planning.findViewById<View>(R.id.routing_bottom_buttons).apply { isVisible = true }
        val panel = inflater.inflate(R.layout.altitude_chart_panel, root, false) as ViewGroup
        val list = planning.findViewById<RecyclerView>(R.id.manage_route_list)
        list.layoutManager = LinearLayoutManager(a)
        list.adapter = ChartHeaderAdapter(panel)
        fill(planning, panel, input, openFirst)
        after(planning, panel)
        if (closure) showClosure(panel)
        if (question) askCharge(planning, input.destination)
        bar.findViewById<TextView>(R.id.start).run {
            isEnabled = input.sheet != null
            if (input.destinationText != R.string.volt_trip_destination) setText(R.string.volt_trip_resume_guidance)
        }
        val behavior = BottomSheetBehavior.from(sheet)
        val controls = VoltCompactPanel(sheet, panel, bar, behavior) { null }
        a.setContentView(root)
        controls.update()
        VoltScreenshots.capture(a.window.decorView)
        val screenH = root.height
        behavior.maxHeight = screenH
        behavior.peekHeight = controls.peekHeight(screenH)!!
        if (expanded) behavior.state = BottomSheetBehavior.STATE_EXPANDED
        VoltScreenshots.capture(a.window.decorView)
        repeat(2) {
            controls.update()
            behavior.peekHeight = controls.peekHeight(screenH)!!
            VoltScreenshots.capture(a.window.decorView)
        }
        // There since the route was built, before the panel was opened.
        fr.hexoria.volt.app.VoltNavButtons.wholeTrip(a.window.decorView, ready = input.sheet != null)
        VoltScreenshots.capture(a.window.decorView)
        val height = screenH - sheet.top
        val side = sheet.width < root.width
        if (!side) {
            buttons.findViewById<View>(R.id.map_buttons_inner_right)?.let {
                val t = (screenH - height) - it.bottom
                it.translationY = if (t < 0) t.toFloat() else 0f
                // As MapButtonsController.updateButtonsVisibility.
                val margin = (it.layoutParams as ViewGroup.MarginLayoutParams).topMargin
                it.findViewById<View>(R.id.zoom_buttons_container).run { isVisible = top + minOf(t, 0) >= -margin }
            }
        }
        fr.hexoria.volt.app.VoltNavButtons.besidePlanningSheet(a.window.decorView, planning = true)
        fr.hexoria.volt.app.VoltNavButtons.wholeTrip(a.window.decorView, ready = input.sheet != null)
        if (scrollToRoutes) {
            // The route cards (« Compare · 3 » opens the sheet there): the list from its title on.
            val title = panel.findViewById<View>(R.id.volt_trip_alternatives_title)
            val r = android.graphics.Rect()
            title.getDrawingRect(r)
            (panel as ViewGroup).offsetDescendantRectToMyCoords(title, r)
            list.scrollBy(0, r.top)
        }
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun fill(sheet: View, p: View, input: VoltTripSheetView.Input, openFirst: Boolean) {
        VoltTripSheetView.collapseAll()
        sheet.findViewById<View>(R.id.volt_trip_compact).isVisible = true
        p.findViewById<View>(R.id.volt_trip_summary).isVisible = true
        p.findViewById<View>(R.id.volt_trip_details).isVisible = true
        p.findViewById<View>(R.id.volt_route_vehicle).isVisible = true
        p.findViewById<TextView>(R.id.volt_route_vehicle_name).text = "Peugeot e-208 (2020)"
        p.findViewById<View>(R.id.time_elevation_line).isVisible = false
        VoltTripSheetView.bind(
            sheet,
            p,
            input,
            object : VoltTripSheetView.Actions {},
        )
        if (input.sheet == null) {
            // Same line as VoltTripPanel.bindStatus while chargers are searched.
            sheet.findViewById<View>(R.id.volt_trip_status).isVisible = true
            sheet.findViewById<TextView>(R.id.volt_trip_status_text).setText(R.string.volt_trip_searching)
            sheet.findViewById<View>(R.id.volt_trip_status).apply {
                background = null
                setPaddingRelative(0, paddingTop, 0, paddingBottom)
            }
        }
        if (openFirst) {
            val list = p.findViewById<LinearLayout>(R.id.volt_trip_timeline)
            (0 until list.childCount).map { list.getChildAt(it) }
                .firstOrNull { it.findViewById<View>(R.id.volt_trip_stop_bar).isVisible }?.performClick()
        }
    }

    private val MAP_LIGHT = Color.rgb(0xEC, 0xEF, 0xE6)
    private val MAP_DARK = Color.rgb(0x1E, 0x26, 0x30)
}
