package fr.hexoria.volt.app.smart

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import app.organicmaps.R
import kotlin.math.abs

/** A column whose sideways fling is told to [onSwipe], its children keeping their taps. */
class VoltSwipeLayout(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    /** +1 to the next one, -1 to the previous one; null for nothing. */
    var onSwipe: ((Int) -> Unit)? = null

    private val detector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = onSwipe != null

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                val swipe = onSwipe ?: return false
                if (abs(velocityX) < 2 * abs(velocityY) || scrolls()) return false
                swipe(if ((velocityX < 0) == (layoutDirection == LAYOUT_DIRECTION_LTR)) 1 else -1)
                return true
            }
        },
    )

    /** Cards wider than the sheet scroll under the finger instead. */
    private fun scrolls(): Boolean = findViewById<HorizontalScrollView>(R.id.volt_smart_scroll)
        ?.let { it.canScrollHorizontally(1) || it.canScrollHorizontally(-1) } == true

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean =
        detector.onTouchEvent(e) && e.actionMasked == MotionEvent.ACTION_UP

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean = detector.onTouchEvent(e) || super.onTouchEvent(e)
}
