package fr.hexoria.volt.app

import android.app.Activity
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import app.organicmaps.R
import app.organicmaps.sdk.routing.RoutingController
import fr.hexoria.volt.app.ui.VoltMapAttributionView

/**
 * Alpha 4: during guidance the map buttons sit right above the navigation panel as it really is (collapsed height,
 * system bar inset, landscape side panel), instead of a fixed 80sp margin that hid them behind a taller panel.
 * Checked on every layout pass: the panel grows and shrinks with its lines, and the buttons are re-inflated when
 * the layout mode changes.
 */
object VoltNavButtons {
    private val FRAMES = intArrayOf(R.id.map_buttons_inner_left, R.id.map_buttons_inner_right)

    @JvmStatic
    fun install(activity: Activity) {
        val decor = activity.window.decorView
        decor.viewTreeObserver.addOnGlobalLayoutListener {
            val routing = RoutingController.get()
            if (routing.isNavigating) follow(decor) else besidePlanningSheet(decor, routing.isPlanning)
            wholeTrip(decor, routing.isPlanning && routing.isBuilt)
        }
    }

    /** Moves the map button columns above the collapsed panel; also used by the screenshot tests. */
    @JvmStatic
    fun follow(root: View) {
        val header = root.findViewById<View>(R.id.line_frame) ?: return
        if (!header.isShown || header.height == 0) return
        val navBar = root.findViewById<View>(R.id.nav_bottom_sheet_nav_bar)?.height ?: 0
        val panel = boxOf(header)
        // Alpha 4.5.1: the collapsed panel stays under the banner and the speed above it.
        val gap = root.resources.getDimensionPixelSize(R.dimen.volt_space_s)
        val above = TOP_WIDGETS.mapNotNull { root.findViewById<View>(it) }
            .filter { it.isShown && it.width > 0 }
            .map { boxOf(it) }
            .filter { it.left < panel.right && it.right > panel.left }
            .maxOfOrNull { it.bottom }
        if (above != null) VoltNavPanelView.fit(root, boxOf(root).bottom - navBar - above - gap)
        // Collapsed top edge: the sheet may be expanded or sliding, the buttons follow its resting place.
        val collapsedTop = boxOf(root).bottom - header.height - navBar
        FRAMES.forEach { id -> root.findViewById<View>(id)?.let { place(it, panel, collapsedTop) } }
        SECONDARY.forEach { (frame, slot) -> fold(root, frame, slot) }
        followSideways(root)
    }

    /** The attribution starts after the left column; when that column moves beside a side panel, it moves too. */
    private fun followSideways(root: View) {
        val attribution = root.findViewById<View>(R.id.volt_map_attribution) ?: return
        val left = root.findViewById<View>(R.id.map_buttons_inner_left) ?: return
        val lp = attribution.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val default = (attribution.getTag(R.id.map_buttons_inner_left) as? Int)
            ?: lp.marginStart.also { attribution.setTag(R.id.map_buttons_inner_left, it) }
        val margin = default + left.translationX.toInt()
        if (lp.marginStart != margin) {
            lp.marginStart = margin
            attribution.layoutParams = lp
        }
    }

    /**
     * Alpha 4.5.1: on a short screen or with large fonts the panel and the banner leave little map. A column that
     * would climb into the banner, the speed or the lanes folds its groups in order (quick searches then the search
     * button; zoom), which come back when there is room again. Recentring always stays; the search on the route
     * stays in the panel commands.
     */
    private fun fold(root: View, frameId: Int, slotIds: List<Int>) {
        val frame = root.findViewById<ViewGroup>(frameId)?.takeIf { it.height > 0 } ?: return
        val parent = frame.parent as? View ?: return
        val bottom = columnBottom(frame, parent) ?: return
        val slots = slotsOf(frame, slotIds)
        // Height of the column's content with every group out, independent of where the column sits now.
        var content = contentHeight(frame) + slots.filter { folded(it) }.sumOf { heightWithMargins(it) }
        // With the sideways shift of place(), which the location in window already includes.
        val box = boxOf(frame)
        val room = bottom - (ceiling(root, box, bottom) ?: boxOf(parent).top) - gap(frame)
        val search = frame.findViewById<View>(R.id.btn_search)
        var right = box.right + slots.filter { folded(it) && beside(it, search) }.sumOf { widthWithMargins(it) }
        val limit = if (frameId == FRAMES[0]) rightLimit(root) else null
        for (slot in slots) {
            val tooWide = limit != null && beside(slot, search) && right > limit
            val fold = content > room || tooWide
            if (fold && beside(slot, search)) right -= widthWithMargins(slot)
            if (fold) content -= heightWithMargins(slot)
            setFolded(slot, fold)
        }
    }

    /** Ours to fold: shown, or folded by us before (a group hidden by its controller stays as it is). */
    private fun slotsOf(frame: View, slotIds: List<Int>): List<View> = slotIds
        .mapNotNull { frame.findViewById<View>(it) }
        .filter { it.visibility != View.GONE || folded(it) }

    /** Where the column's content ends, with the margin place() gave it. */
    private fun columnBottom(frame: View, parent: View): Int? {
        val lp = frame.layoutParams as? ViewGroup.MarginLayoutParams ?: return null
        return boxOf(parent).bottom - parent.paddingBottom - lp.bottomMargin - frame.paddingBottom
    }

    /** Lowest bottom of the banner, speed and lanes above the column [box], or null when none is above it. */
    private fun ceiling(root: View, box: Rect, bottom: Int): Int? = TOP_WIDGETS
        .mapNotNull { root.findViewById<View>(it) }
        .filter { it.isShown && it.width > 0 }
        .map { boxOf(it) }
        .filter { it.left < box.right && it.right > box.left && it.top < bottom }
        .maxOfOrNull { it.bottom }

    /**
     * Landscape row of quick searches beside the search button: it must end before the other column, leaving the
     * attribution its narrowest width between them.
     */
    private fun rightLimit(root: View): Int? {
        val other = root.findViewById<View>(FRAMES[1]) ?: return null
        val attribution = (root.findViewById<View>(R.id.volt_map_attribution) as? VoltMapAttributionView)
            ?.let { it.minFitWidth() + gap(it) } ?: 0
        return boxOf(other).left - gap(other) - attribution
    }

    private fun setFolded(slot: View, fold: Boolean) {
        val visibility = if (fold) View.GONE else View.VISIBLE
        if (fold != folded(slot) || slot.visibility != visibility) {
            slot.setTag(R.id.volt_nav_fit_folded, fold)
            slot.visibility = visibility
        }
    }

    private fun folded(view: View) = view.getTag(R.id.volt_nav_fit_folded) == true

    /** The group sits beside the search button (landscape row), not above it; positions of its last layout. */
    private fun beside(slot: View, search: View?) = search != null && slot !== search && slot.left >= search.right

    private fun gap(view: View) = view.resources.getDimensionPixelSize(R.dimen.volt_space_s)

    private fun widthWithMargins(view: View): Int {
        if (view.visibility == View.GONE) view.measure(UNSPECIFIED, UNSPECIFIED)
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
        return view.measuredWidth + (lp?.leftMargin ?: 0) + (lp?.rightMargin ?: 0)
    }

    private fun heightWithMargins(view: View): Int {
        if (view.visibility == View.GONE) view.measure(UNSPECIFIED, UNSPECIFIED)
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
        return view.measuredHeight + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
    }

    /** From the top of the highest shown child to the bottom of the lowest one. */
    private fun contentHeight(frame: ViewGroup): Int {
        var top = Int.MAX_VALUE
        var bottom = Int.MIN_VALUE
        for (i in 0 until frame.childCount) {
            val child = frame.getChildAt(i)
            if (child.visibility == View.GONE || child.height == 0) continue
            top = minOf(top, child.top)
            bottom = maxOf(bottom, child.bottom)
        }
        return if (top == Int.MAX_VALUE) 0 else bottom - top
    }

    /**
     * Route planning in landscape or on a tablet: the sheet is a side panel at the start edge, full height, and the
     * layers button (top start) sat under it. It moves beside the panel; back in place otherwise. In portrait the
     * bottom sheet already moves the right column (MapButtonsController.move) and its peek ends at the summary.
     */
    @JvmStatic
    fun besidePlanningSheet(root: View, planning: Boolean) {
        val top = root.findViewById<View>(R.id.map_buttons_top) ?: return
        val sheet = root.findViewById<View>(R.id.routing_sheet_frame)
        val parent = top.parent as? View ?: return
        var shift = 0f
        if (planning && sheet?.isShown == true && sheet.width > 0) {
            val panel = boxOf(sheet)
            val box = boxOf(top).apply { offset(-top.translationX.toInt(), 0) }
            // A side panel leaves room for the button beside it (a portrait phone sheet spans the whole width).
            val room = boxOf(parent).right - panel.right >= box.width()
            if (room && box.left < panel.right && box.right > panel.left) shift = (panel.right - box.left).toFloat()
        }
        if (top.translationX != shift) top.translationX = shift
    }

    /**
     * « Voir tout le trajet », once the prepared trip has a route. The panel pushes the column up: without room left
     * under the top of the map or the recording button, it hides but keeps its place.
     */
    internal fun wholeTrip(root: View, ready: Boolean) {
        val button = root.findViewById<View>(R.id.volt_whole_trip) ?: return
        if (!button.hasOnClickListeners()) button.setOnClickListener { VoltPlanningCamera.showWholeTrip() }
        val frame = (button.parent as View).parent as View
        val recording = root.findViewById<View>(R.id.track_recording_status)?.takeIf { it.isShown }
        val limit = recording?.let { boxOf(it).bottom } ?: (boxOf(frame).top + frame.paddingTop)
        val visibility = when {
            !ready -> View.GONE
            button.height > 0 && boxOf(button).top < limit -> View.INVISIBLE
            else -> View.VISIBLE
        }
        if (button.visibility != visibility) button.visibility = visibility
    }

    private fun boxOf(view: View): Rect {
        val xy = IntArray(2)
        view.getLocationInWindow(xy)
        return Rect(xy[0], xy[1], xy[0] + view.width, xy[1] + view.height)
    }

    private fun place(frame: View, panel: Rect, collapsedTop: Int) {
        val lp = frame.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val parent = frame.parent as? View ?: return
        val default = (frame.getTag(R.id.map_buttons_inner_left) as? Int)
            ?: lp.bottomMargin.also { frame.setTag(R.id.map_buttons_inner_left, it) }
        // Position without our own shift, so the result does not depend on the previous pass.
        val box = boxOf(frame).apply { offset(-frame.translationX.toInt(), 0) }
        val overlapsSideways = box.left < panel.right && box.right > panel.left
        val parentBox = boxOf(parent)
        var margin = default
        var shift = 0f
        if (overlapsSideways) {
            if (panel.width() < parentBox.width() * SIDE_PANEL_SHARE && box.left < panel.left + panel.width() / 2) {
                // Landscape side panel: there is no room above it on a phone, the column goes beside it.
                shift = (panel.right - box.left).toFloat()
            } else {
                margin = (parentBox.bottom - parent.paddingBottom - collapsedTop).coerceAtLeast(0)
            }
        }
        if (frame.translationX != shift) frame.translationX = shift
        if (lp.bottomMargin != margin) {
            lp.bottomMargin = margin
            frame.layoutParams = lp
        }
    }

    private const val SIDE_PANEL_SHARE = 0.6
    private val UNSPECIFIED = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)

    /** Each column and its groups, in the order they fold. */
    private val SECONDARY = listOf(
        R.id.map_buttons_inner_left to listOf(R.id.search_button_frame, R.id.btn_search),
        R.id.map_buttons_inner_right to listOf(R.id.volt_nav_zoom_slot),
    )

    /** What the map buttons must stay below: the turn banner, the speed and the lanes. */
    private val TOP_WIDGETS = listOf(R.id.volt_nav_banner_card, R.id.nav_speed_limit, R.id.lanes)
}
