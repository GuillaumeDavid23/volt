package fr.hexoria.volt.app.search

import android.app.Application
import android.view.ContextThemeWrapper
import android.view.View
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import app.organicmaps.R
import com.google.android.material.button.MaterialButton
import java.util.Date
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en")
class VoltSearchNotFoundViewTest {
    private lateinit var view: VoltSearchNotFoundView
    private val retried = mutableListOf<String>()

    @Before
    fun setUp() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.MwmTheme)
        view = VoltSearchNotFoundView(context)
        view.listener = object : VoltSearchNotFoundView.Listener {
            override fun onRetry(query: String) {
                retried += query
            }

            override fun onDownloadMaps() = Unit

            override fun onAddPlace() = Unit
        }
    }

    @Test
    fun offersAShorterQueryForANameAbsentFromTheMap() {
        view.bind("My Kebab House", Date(0), canAddPlace = true)

        val retry = view.findViewById<MaterialButton>(R.id.volt_not_found_retry)
        assertEquals(View.VISIBLE, retry.visibility)
        assertEquals("Search “Kebab”", retry.text.toString())
        retry.performClick()
        assertEquals(listOf("Kebab"), retried)
    }

    @Test
    fun hidesTheRetryWhenNothingCanBeDropped() {
        view.bind("Amiens", Date(0), canAddPlace = true)

        assertEquals(View.GONE, view.findViewById<View>(R.id.volt_not_found_retry).visibility)
    }

    @Test
    fun saysWhichMapsDateIsSearched() {
        view.bind("Amiens", Date(0), canAddPlace = true)

        val body = view.findViewById<TextView>(R.id.volt_not_found_body).text.toString()
        assertTrue(body, body.contains("OpenStreetMap maps of") && body.contains("1970"))
    }

    @Test
    fun worksWithoutAMapsDate() {
        view.bind("Amiens", null, canAddPlace = true)

        val body = view.findViewById<TextView>(R.id.volt_not_found_body).text.toString()
        assertEquals(view.context.getString(R.string.volt_search_not_found_body_no_date), body)
    }

    @Test
    fun hidesTheMapEditorDuringNavigation() {
        view.bind("Amiens", null, canAddPlace = false)

        assertEquals(View.GONE, view.findViewById<View>(R.id.volt_not_found_add_place).visibility)
    }
}
