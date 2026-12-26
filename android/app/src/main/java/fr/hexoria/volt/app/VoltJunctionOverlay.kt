package fr.hexoria.volt.app

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import androidx.core.view.isVisible
import app.organicmaps.R
import app.organicmaps.car.junction.VoltJunctionCanvas
import app.organicmaps.car.junction.VoltJunctions
import app.organicmaps.sdk.routing.JunctionView
import app.organicmaps.sdk.routing.RoutingInfo
import fr.hexoria.volt.ev.nav.junction.JunctionMotion
import fr.hexoria.volt.ev.nav.junction.JunctionPainter
import fr.hexoria.volt.ev.nav.junction.JunctionScene
import fr.hexoria.volt.ev.nav.junction.JunctionSceneBuilder
import fr.hexoria.volt.ev.nav.junction.JunctionTheme

/**
 * The junction view of the phone: the map tips into the road ahead when a fork of a fast road is near, and comes back
 * after it. It covers the map between the banner and the bottom panel. A tap gives the map back for this fork.
 */
class VoltJunctionOverlay @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {
    private val canvas = VoltJunctionCanvas()
    private val motion = JunctionMotion(ValueAnimator.areAnimatorsEnabled())
    private var painter: JunctionPainter? = null
    private var scene: JunctionScene? = null
    private var shape: FloatArray? = null
    private var dismissed: FloatArray? = null
    private var lastFrame = 0L

    /** The part that the banner and the bottom panel leave free. */
    private val free = Rect()
    private lateinit var banner: View
    private lateinit var panel: View

    init {
        isVisible = false
        contentDescription = context.getString(R.string.volt_junction_view)
        setOnClickListener {
            dismissed = shape
            hide()
        }
    }

    /** True when the view shows the lanes itself: the lane bar would say the same twice. */
    val showsLanes: Boolean get() = isVisible && scene?.hasLanes == true

    /** The road is drawn beside or between the [banner] and the [panel], and only its surroundings go under them. */
    fun setNeighbors(banner: View, panel: View) {
        this.banner = banner
        this.panel = panel
    }

    private fun measureFree() {
        when {
            banner.width >= width * SIDE_BY_SIDE ->
                free.set(0, banner.bottom, width, panel.top.coerceAtLeast(banner.bottom + height / 3))

            // Landscape: both are on the same side.
            banner.left > 0 -> free.set(0, 0, banner.left, height)

            else -> free.set(banner.right, 0, width, height)
        }
    }

    /** Null when the guidance has nothing sure to show. */
    fun update(info: RoutingInfo?, metersPerSecond: Float) {
        val view = info?.junctionView
        if (view == null) {
            hide()
            return
        }
        if (!view.route.points.contentEquals(shape)) load(view, info)
        if (scene == null || dismissed === shape) {
            hide()
            return
        }
        motion.onPosition(view.distanceMeters.toFloat(), metersPerSecond)
        if (!isVisible) {
            isVisible = true
            lastFrame = 0L
        }
        invalidate()
    }

    private fun load(view: JunctionView, info: RoutingInfo) {
        shape = view.route.points
        dismissed = null
        scene = JunctionSceneBuilder.build(VoltJunctions.convert(view, info.lanes))
        painter = scene?.let(::JunctionPainter)
        motion.reset()
    }

    private fun hide() {
        if (!isVisible) return
        motion.close()
        if (motion.closed) isVisible = false else invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val current = painter ?: return
        val now = System.nanoTime()
        if (lastFrame != 0L) motion.step((now - lastFrame) / 1e9f)
        lastFrame = now
        if (motion.closed) {
            post { isVisible = false }
            return
        }
        measureFree()
        val theme = if (isNight()) JunctionTheme.NIGHT else JunctionTheme.DAY
        // The view fades in over the map while it tips.
        val fade = (motion.opening * FADE).coerceAtMost(1f)
        val layer = if (fade < 1f) canvas.saveLayerAlpha(null, (fade * 255).toInt()) else canvas.save()
        canvas.drawColor(OPAQUE or theme.ground)
        canvas.save()
        canvas.clipRect(0, 0, width, free.top + 1)
        canvas.drawColor(OPAQUE or if (motion.opening > 0.5f) theme.skyTop else theme.ground)
        canvas.restore()
        canvas.translate(free.left.toFloat(), free.top.toFloat())
        current.draw(
            this.canvas.on(canvas),
            free.width().toFloat(),
            free.height().toFloat(),
            theme,
            motion.distance,
            motion.opening,
            motion.phase,
        )
        canvas.restoreToCount(layer)
        if (motion.still) lastFrame = 0L else postInvalidateDelayed(FRAME_MS)
    }

    private fun isNight(): Boolean {
        val mode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    private companion object {
        const val OPAQUE = 0xFF shl 24
        const val FADE = 3f
        const val SIDE_BY_SIDE = 0.8f

        /** 30 images a second at most: enough for a road, and half the work of the map. */
        const val FRAME_MS = 24L
    }
}
