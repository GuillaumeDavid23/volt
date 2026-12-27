package fr.hexoria.volt.app

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import app.organicmaps.R
import app.organicmaps.car.junction.VoltJunctionArt
import app.organicmaps.car.junction.VoltJunctionView

/** The junction view of the phone, between the banner and the bottom panel. A tap gives the map back for this fork. */
class VoltJunctionOverlay @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    VoltJunctionView(context, attrs, VoltJunctionArt.qualityFor(context)) {
    private lateinit var banner: View
    private lateinit var panel: View

    init {
        contentDescription = context.getString(R.string.volt_junction_view)
        setOnClickListener { dismiss() }
    }

    fun setNeighbors(banner: View, panel: View) {
        this.banner = banner
        this.panel = panel
    }

    override fun measureFree(free: Rect) {
        when {
            banner.width >= width * SIDE_BY_SIDE ->
                free.set(0, banner.bottom, width, panel.top.coerceAtLeast(banner.bottom + height / 3))

            // Landscape: both are on the same side.
            banner.left > 0 -> free.set(0, 0, banner.left, height)

            else -> free.set(banner.right, 0, width, height)
        }
    }

    private companion object {
        const val SIDE_BY_SIDE = 0.8f
    }
}
