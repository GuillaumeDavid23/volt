package fr.hexoria.volt.app.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import app.organicmaps.R

/**
 * Route preparation sheet (Alpha 4 UI review): the real layouts drawn by VoltTripSheetView from the sample trips of
 * VoltTripSamples, the sheet collapsed at the height RoutingPlanFragment gives it (VoltTripPanel.peekHeight) or
 * expanded, the map buttons moved as MapButtonsController and VoltNavButtons move them. Not a capture of a drive.
 */
object VoltPrepScenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "70-prep-amiens" to { a -> sheet(a, VoltTripSamples.amiensInput(), expanded = false) },
        "70b-prep-amiens-open" to { a -> sheet(a, VoltTripSamples.amiensInput(), expanded = true) },
        "71-prep-royan" to { a -> sheet(a, VoltTripSamples.royanInput(), expanded = false) },
        "71b-prep-royan-open" to { a -> sheet(a, VoltTripSamples.royanInput(), expanded = true, openFirst = true) },
        "72-prep-compare" to { a -> sheet(a, VoltTripSamples.royanInput(routes = 3), expanded = true) },
        "72b-prep-compare-cards" to { a ->
            sheet(a, VoltTripSamples.royanInput(routes = 3), expanded = true, scrollToRoutes = true)
        },
        "73-prep-searching" to { a -> sheet(a, VoltTripSamples.searchingInput(), expanded = false) },
        "74-prep-hesdin-topup" to { a -> sheet(a, VoltTripSamples.hesdinInput(), expanded = true) },
    )

    @Suppress("LongMethod")
    private fun sheet(
        a: AppCompatActivity,
        input: VoltTripSheetView.Input,
        expanded: Boolean,
        openFirst: Boolean = false,
        scrollToRoutes: Boolean = false,
    ): Bitmap {
        val night = a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val inflater = LayoutInflater.from(a)
        val root = FrameLayout(a).apply { setBackgroundColor(if (night) MAP_DARK else MAP_LIGHT) }
        val buttons = inflater.inflate(R.layout.map_buttons_layout_regular, root, false)
        root.addView(buttons)
        // The home bar is hidden while a route is planned.
        buttons.findViewById<View>(R.id.map_buttons_bottom)?.isVisible = false
        val sheet = LinearLayout(a).apply {
            id = R.id.routing_sheet_frame
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_volt_sheet)
        }
        sheet.addView(inflater.inflate(R.layout.bottom_sheet_handle, sheet, false))
        val header = inflater.inflate(R.layout.routing_plan_header, sheet, false)
        sheet.addView(header)
        val panel = inflater.inflate(R.layout.altitude_chart_panel, sheet, false)
        fill(panel, input, openFirst)
        val scroll = android.widget.ScrollView(a).apply { addView(panel) }
        sheet.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val bar = inflater.inflate(R.layout.routing_bottom_sheet, null)
            .findViewById<ViewGroup>(R.id.routing_bottom_buttons)
        (bar.parent as ViewGroup).removeView(bar)
        bar.isVisible = true
        sheet.addView(bar, LinearLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT))
        // -1px (match parent) on phones in portrait, 380dp side panel in landscape and on tablets.
        val width = a.resources.getDimensionPixelSize(R.dimen.bottom_sheet_widths)
        root.addView(sheet, FrameLayout.LayoutParams(width, MATCH, Gravity.BOTTOM or Gravity.START))
        a.setContentView(root)
        VoltScreenshots.capture(a.window.decorView)
        val screenH = root.height
        // Collapsed height as RoutingPlanFragment computes it, with the Volt hook.
        val peek = header.height + VoltTripPanel.peekHeight(panel) + bar.height +
            a.resources.getDimensionPixelSize(R.dimen.routing_margin_peek_height)
        val side = width > 0
        val height = if (expanded || side) screenH else peek.coerceAtMost(screenH)
        (sheet.layoutParams as FrameLayout.LayoutParams).height = height
        sheet.requestLayout()
        VoltScreenshots.capture(a.window.decorView)
        if (!side) {
            buttons.findViewById<View>(R.id.map_buttons_inner_right)?.let {
                val t = (screenH - height) - it.bottom
                it.translationY = if (t < 0) t.toFloat() else 0f
            }
        }
        fr.hexoria.volt.app.VoltNavButtons.besidePlanningSheet(a.window.decorView, planning = true)
        if (scrollToRoutes) {
            // The route cards (« Compare · 3 » opens the sheet there): the list from its title on.
            val title = panel.findViewById<View>(R.id.volt_trip_alternatives_title)
            val r = android.graphics.Rect()
            title.getDrawingRect(r)
            (panel as ViewGroup).offsetDescendantRectToMyCoords(title, r)
            scroll.scrollTo(0, r.top)
        }
        return VoltScreenshots.capture(a.window.decorView)
    }

    private fun fill(p: View, input: VoltTripSheetView.Input, openFirst: Boolean) {
        VoltTripSheetView.collapseAll()
        p.findViewById<View>(R.id.volt_trip_header).isVisible = true
        p.findViewById<View>(R.id.volt_trip_summary).isVisible = true
        p.findViewById<View>(R.id.volt_trip_details).isVisible = true
        p.findViewById<View>(R.id.volt_route_vehicle).isVisible = true
        p.findViewById<TextView>(R.id.volt_route_vehicle_name).text = "Peugeot e-208 (2020)"
        p.findViewById<View>(R.id.time_elevation_line).isVisible = false
        VoltTripSheetView.bind(
            p.findViewById(R.id.volt_trip_header),
            p.findViewById(R.id.volt_trip_details),
            input,
            object : VoltTripSheetView.Actions {},
        )
        if (input.sheet == null) {
            // Same line as VoltTripPanel.bindStatus while chargers are searched.
            p.findViewById<View>(R.id.volt_trip_status).isVisible = true
            p.findViewById<TextView>(R.id.volt_trip_status_text).setText(R.string.volt_trip_searching)
            p.findViewById<View>(R.id.volt_trip_status).apply {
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

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val MAP_LIGHT = Color.rgb(0xEC, 0xEF, 0xE6)
    private val MAP_DARK = Color.rgb(0x1E, 0x26, 0x30)
}
