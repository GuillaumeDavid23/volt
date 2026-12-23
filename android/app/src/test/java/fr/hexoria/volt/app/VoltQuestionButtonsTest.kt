package fr.hexoria.volt.app

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Alpha 6 campaign: the answers were at 2.7:1 by day, the main one at 1.0:1 by night. WCAG AA asks for 4.5:1. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltQuestionButtonsTest {
    @Test
    @Config(qualifiers = "notnight")
    fun theAnswersAreReadableByDay() = check()

    @Test
    @Config(qualifiers = "night")
    fun theAnswersAreReadableByNight() = check()

    private fun check() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(), R.style.MwmTheme)
        val card = ColorUtils.compositeColors(
            ContextCompat.getColor(context, R.color.volt_warning_container),
            ContextCompat.getColor(context, R.color.volt_surface),
        )
        for (layout in listOf(R.layout.volt_question_main, R.layout.volt_question_other)) {
            val button =
                LayoutInflater.from(context).inflate(layout, FrameLayout(context), false) as MaterialButton
            val tint = button.backgroundTintList?.getColorForState(button.drawableState, 0) ?: 0
            val behind = ColorUtils.compositeColors(tint, card)
            val contrast = ColorUtils.calculateContrast(button.currentTextColor, behind)
            assertTrue("${context.resources.getResourceEntryName(layout)}: $contrast", contrast >= AA)
        }
    }

    private companion object {
        const val AA = 4.5
    }
}
