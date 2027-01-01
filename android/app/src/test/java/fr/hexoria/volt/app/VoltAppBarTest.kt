package fr.hexoria.volt.app

import android.app.Application
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.children
import app.organicmaps.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The app bar of the secondary screens has the color of the screen and stays readable (one test per theme). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class VoltAppBarTest {
    private fun context(): Context =
        Robolectric.buildActivity(AppCompatActivity::class.java).get().apply { setTheme(R.style.MwmTheme) }

    private fun assertBarFollowsTheme() {
        val context = context()
        val bar = LayoutInflater.from(context).inflate(R.layout.toolbar_default, FrameLayout(context), false) as Toolbar
        val background = (bar.background as ColorDrawable).color
        assertEquals(ContextCompat.getColor(context, R.color.volt_bg), background)
        bar.title = "Titre"
        val title = bar.children.filterIsInstance<TextView>().first()
        assertTrue(ColorUtils.calculateContrast(title.currentTextColor, background) >= READABLE)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `by day the bar is light with a dark title`() = assertBarFollowsTheme()

    @Test
    @Config(qualifiers = "night")
    fun `at night the bar is dark with a light title`() = assertBarFollowsTheme()

    @Test
    fun `the search screen leaves by the back arrow, first on the row`() {
        val context = context()
        val row = LayoutInflater.from(context)
            .inflate(R.layout.toolbar_search_controls_sheet, FrameLayout(context), false) as ViewGroup
        val close = row.findViewById<View>(R.id.close_search)
        assertEquals(0, row.indexOfChild(close))
        assertEquals(context.getString(R.string.back), close.contentDescription)
    }

    private companion object {
        const val READABLE = 4.5
    }
}
