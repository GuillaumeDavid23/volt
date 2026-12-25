package fr.hexoria.volt.app.ui

import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import app.organicmaps.R
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The numbers of a form read as they are typed in the driver's language, and every field says its name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class, qualifiers = "fr")
class VoltFormTest {
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).apply {
            get().setTheme(R.style.MwmTheme)
            setup()
        }.get()
    }

    @Test
    fun aPriceIsShownWithTheDecimalSignOfTheLanguage() {
        val field = VoltForm.number(VoltForm.column(activity), "Prix", 0.2001)
        assertEquals("0,2001", field.text.toString())
        assertEquals(0.2001, VoltForm.value(field)!!, 1e-9)
    }

    @Test
    fun aWholeNumberHasNeitherDecimalsNorGroups() {
        val field = VoltForm.number(VoltForm.column(activity), "Prix", 1200.0)
        assertEquals("1200", field.text.toString())
    }

    @Test
    fun eitherDecimalSignIsUnderstood() {
        val field = EditText(activity)
        for (typed in listOf("7,4", "7.4", " 7,4 ")) {
            field.setText(typed)
            assertEquals(typed, 7.4, VoltForm.value(field)!!, 1e-9)
        }
    }

    @Test
    fun anEmptyFieldHoldsNoNumber() {
        assertNull(VoltForm.value(VoltForm.number(VoltForm.column(activity), "Prix", null as Double?)))
    }

    @Test
    fun theLabelNamesItsField() {
        val form = VoltForm.column(activity)
        val field = VoltForm.field(form, "Nom", "Ma voiture", InputType.TYPE_CLASS_TEXT)
        val label = form.children.filterIsInstance<TextView>().first { it.text == "Nom" }
        assertEquals(field.id, label.labelFor)
    }
}
