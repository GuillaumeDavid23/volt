package fr.hexoria.volt.app.ui

import android.text.InputType
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import app.organicmaps.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.hexoria.volt.app.VoltAppStartTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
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

    /** As the keyboard types: one sign at a time, through what the field accepts. */
    private fun type(field: EditText, text: String) = text.forEach { field.text.append(it) }

    @Test
    fun theCommaOfTheKeyboardIsKept() {
        val field = VoltForm.number(VoltForm.column(activity), "Prix", null as Double?)
        type(field, "0,25")
        assertEquals("0,25", field.text.toString())
        assertEquals(0.25, VoltForm.value(field)!!, 1e-9)
        assertEquals(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL, field.inputType)
    }

    @Test
    fun aNumberHasOneDecimalSignAndNoLetter() {
        val field = VoltForm.number(VoltForm.column(activity), "Prix", null as Double?)
        type(field, "1,2.3,x4")
        assertEquals("1,234", field.text.toString())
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

    @Test
    fun aTouchBesideTheFormDoesNotCloseIt() {
        val dialog = VoltForm.show(MaterialAlertDialogBuilder(activity), VoltForm.column(activity))
        assertFalse(shadowOf(dialog).isCancelableOnTouchOutside)
        assertTrue(shadowOf(dialog).isCancelable)
    }
}
