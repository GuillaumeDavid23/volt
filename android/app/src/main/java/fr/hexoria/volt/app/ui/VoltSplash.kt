package fr.hexoria.volt.app.ui

import android.animation.ValueAnimator
import android.app.Activity
import android.os.Build
import android.view.View
import android.view.animation.PathInterpolator
import android.window.SplashScreenView
import androidx.annotation.RequiresApi
import app.organicmaps.R

/**
 * Splash hand-over: the system splash fades out over the identical mark of activity_splash, then the
 * wordmark rises in. Durations follow the system animation scale (instant when animations are off).
 */
object VoltSplash {
    private const val EXIT_MS = 220L
    private const val REVEAL_DELAY_MS = 120L
    private const val REVEAL_MS = 280L
    private const val REVEAL_OFFSET_DP = 10f
    private val EASE_OUT = PathInterpolator(0.2f, 0f, 0f, 1f)

    private fun animatorsEnabled() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

    @JvmStatic
    @RequiresApi(Build.VERSION_CODES.S)
    fun exit(view: SplashScreenView) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            view.remove()
            return
        }
        view.animate()
            .alpha(0f)
            .setDuration(EXIT_MS)
            .setInterpolator(EASE_OUT)
            .withEndAction { view.remove() }
            .start()
    }

    @JvmStatic
    fun revealWordmark(activity: Activity) {
        val wordmark = activity.findViewById<View>(R.id.volt_splash_wordmark) ?: return
        // Animations off: the wordmark simply stays where the layout puts it.
        if (!animatorsEnabled()) return
        wordmark.alpha = 0f
        wordmark.translationY = REVEAL_OFFSET_DP * activity.resources.displayMetrics.density
        wordmark.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(REVEAL_DELAY_MS)
            .setDuration(REVEAL_MS)
            .setInterpolator(EASE_OUT)
            .start()
    }
}
