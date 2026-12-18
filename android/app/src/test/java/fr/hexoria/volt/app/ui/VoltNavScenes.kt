package fr.hexoria.volt.app.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import fr.hexoria.volt.app.VoltNavBack
import fr.hexoria.volt.app.VoltNavBattery
import fr.hexoria.volt.app.VoltNavButtons
import fr.hexoria.volt.app.VoltNavPanelView
import fr.hexoria.volt.app.VoltNavTrip
import fr.hexoria.volt.ev.BatteryState
import fr.hexoria.volt.ev.DataOrigin
import fr.hexoria.volt.ev.DataTrust
import fr.hexoria.volt.ev.TelemetrySource
import fr.hexoria.volt.ev.nav.NavTripSummary
import fr.hexoria.volt.ev.nav.StopAhead
import java.util.Calendar
import org.robolectric.Shadows.shadowOf

/**
 * Alpha 4 navigation panel: Royan sample (612 km left, 3 charging stops planned), a short trip without charge and the
 * back confirmation. Collapsed panel over a plain map background with the navigation map buttons placed by
 * VoltNavButtons, so overlaps show. Sample values worded by VoltNavTrip, not a capture of a drive.
 */
object VoltNavScenes {
    fun scenes(): List<Pair<String, (AppCompatActivity) -> Bitmap>> = listOf(
        "60-nav-royan" to { a -> nav(a) { p -> fillRoyan(p) } },
        "61-nav-short" to { a -> nav(a) { p -> fillShort(p) } },
        "62-nav-back" to ::back,
    )

    internal fun nav(a: AppCompatActivity, expanded: Boolean = false, fill: (View) -> Unit): Bitmap {
        val night = a.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val land = a.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = FrameLayout(a).apply { setBackgroundColor(if (night) MAP_DARK else MAP_LIGHT) }
        val inflater = LayoutInflater.from(a)
        root.addView(inflater.inflate(R.layout.layout_nav_top, root, false))
        root.addView(inflater.inflate(R.layout.map_buttons_layout_navigation, root, false))
        val sheet = FrameLayout(a).apply { setBackgroundResource(R.drawable.bg_volt_sheet) }
        val panel = inflater.inflate(R.layout.layout_nav_bottom, sheet, false)
        sheet.addView(panel)
        root.addView(
            sheet,
            // Same as layout-land/layout_nav: a side panel in landscape.
            FrameLayout.LayoutParams(
                if (land) a.resources.getDimensionPixelSize(R.dimen.nav_menu_landscape_width) else MATCH,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { gravity = Gravity.BOTTOM or Gravity.START },
        )
        root.findViewById<TextView>(R.id.street).text = "A10 · L'Aquitaine"
        fill(panel)
        a.setContentView(root)
        VoltScreenshots.capture(a.window.decorView)
        // Collapsed: only the header is on screen, the buttons below it are off screen.
        if (!expanded) sheet.translationY = panel.findViewById<View>(R.id.content_frame).height.toFloat()
        VoltNavButtons.follow(a.window.decorView)
        return VoltScreenshots.capture(a.window.decorView)
    }

    /** 16:43 today, local time: with 9 h 42 left the arrival is 02:25, as planned for Royan. */
    private fun at1643(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 16)
        set(Calendar.MINUTE, 43)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun obd(soc: Double) = BatteryState(
        soc,
        System.currentTimeMillis(),
        DataOrigin.MEASURED,
        source = TelemetrySource.OBD2,
        trust = DataTrust.APPROVED_BY_DRIVER,
    )

    /** Royan: 7 h 25 of driving and 3 stops (2 h 17 of charging) left; the plan arrives with 15 %. */
    internal fun fillRoyan(p: View) {
        val summary = NavTripSummary.compute(
            at1643(),
            7 * H + 25 * M,
            612.0,
            listOf(
                StopAhead("Ionity Poitiers Sud", 180.0, 14.0, 45 * M),
                StopAhead("Fastned Niort", 350.0, 12.0, 52 * M),
                StopAhead("Tesla Saintes", 520.0, 15.0, 40 * M),
            ),
        )
        val panel = VoltNavTrip.panel(
            p.context,
            summary,
            obd(62.0),
            VoltNavTrip.Destination(15.0, planned = true, level = VoltNavBattery.Level.NORMAL),
        )
        show(p, panel, "612")
    }

    /** Short trip, no charge: the destination level is an estimate from a typed level. */
    private fun fillShort(p: View) {
        val summary = NavTripSummary.compute(at1643(), 1 * H + 5 * M, 82.0, emptyList())
        val manual = BatteryState(38.0, System.currentTimeMillis(), DataOrigin.MANUAL, source = TelemetrySource.MANUAL)
        val panel = VoltNavTrip.panel(
            p.context,
            summary,
            manual,
            VoltNavTrip.Destination(19.0, planned = false, level = VoltNavBattery.Level.NORMAL),
        )
        show(p, panel, "82")
    }

    private fun show(p: View, panel: VoltNavTrip.Panel, km: String) {
        val minutes = (panel.totalSeconds + M - 1) / M
        p.set(R.id.time_estimate, panel.arrivalClock).set(R.id.time_hour_value, "${minutes / 60}")
            .set(R.id.time_hour_dimen, "h").set(R.id.time_minute_value, "${minutes % 60}")
            .set(R.id.time_minute_dimen, "min").set(R.id.distance_value, km).set(R.id.distance_dimen, "km")
        VoltNavPanelView.bind(p, panel)
    }

    /** Back pressed during guidance: the three choices over the navigation screen. */
    private fun back(a: AppCompatActivity): Bitmap {
        val screen = nav(a) { p -> fillRoyan(p) }
        val dialog = VoltNavBack.ask(a) {}
        shadowOf(Looper.getMainLooper()).idle()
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
        dialog.dismiss()
        return screen
    }

    private fun View.set(id: Int, text: String): View {
        findViewById<TextView>(id).text = text
        return this
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val H = 3600L
    private const val M = 60L
    private const val DIALOG_WIDTH = 0.86f
    private const val SCRIM = 0x99000000.toInt()
    private val MAP_LIGHT = Color.rgb(0xEC, 0xEF, 0xE6)
    private val MAP_DARK = Color.rgb(0x1E, 0x26, 0x30)
}
