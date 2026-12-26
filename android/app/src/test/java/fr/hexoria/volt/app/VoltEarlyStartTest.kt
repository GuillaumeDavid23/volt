package fr.hexoria.volt.app

import android.app.Application
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import app.organicmaps.widget.RoutingProgressButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/** Emulator run of 26/12: « Start » tapped at the end of a route computation did nothing and said nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class VoltEarlyStartTest {
    private val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
        .apply { get().setTheme(R.style.MwmTheme) }.setup().get()
    private var building = true
    private var clicks = 0
    private val button = RoutingProgressButton(activity).apply {
        setOnClickListener { clicks++ }
        onDisabledTap = Runnable { VoltTripResume.onEarlyStart(activity, building) }
        activity.setContentView(this)
        measure(
            View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(SIZE, View.MeasureSpec.EXACTLY),
        )
        layout(0, 0, SIZE, SIZE)
    }

    private fun tap(between: () -> Unit = {}) {
        val t = SystemClock.uptimeMillis()
        button.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, SIZE / 2f, SIZE / 2f, 0))
        between()
        button.dispatchTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, SIZE / 2f, SIZE / 2f, 0))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Test
    fun aTapDuringTheComputationIsAnswered() {
        button.isEnabled = false
        tap()
        assertEquals(activity.getString(R.string.volt_start_preparing), ShadowToast.getTextOfLatestToast())
        assertEquals(0, clicks)
    }

    @Test
    fun aRouteReadyUnderTheFingerDoesNotSwallowTheTap() {
        button.isEnabled = false
        tap { button.isEnabled = true }
        assertEquals(activity.getString(R.string.volt_start_preparing), ShadowToast.getTextOfLatestToast())
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals(0, clicks)
    }

    @Test
    fun aComputationStartedUnderTheFingerIsAnswered() {
        tap { button.isEnabled = false }
        assertEquals(1, ShadowToast.shownToastCount())
        assertEquals(0, clicks)
    }

    @Test
    fun aReadyRouteStartsWithoutAWord() {
        tap()
        assertEquals(1, clicks)
        assertNull(ShadowToast.getLatestToast())
    }

    @Test
    fun withNothingUnderWayThePanelSaysWhy() {
        building = false
        button.isEnabled = false
        tap()
        assertNull(ShadowToast.getLatestToast())
    }

    private companion object {
        const val SIZE = 200
    }
}
