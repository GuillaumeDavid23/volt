package fr.hexoria.volt.app

import android.text.InputType
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import app.organicmaps.R
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The keyboard turned « kona 2024 » into « Kong 2024 »: no vehicle found. A model name is never corrected. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = VoltAppStartTest.NoCoreApplication::class)
class VoltVehicleSearchFieldTest {
    @Test
    fun theKeyboardDoesNotCorrectAModelName() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java)
            .apply { get().setTheme(R.style.MwmTheme) }.setup().get()
        val view = activity.layoutInflater.inflate(R.layout.volt_vehicle_picker, null)
        val field = view.findViewById<EditText>(R.id.volt_picker_query)
        assertNotEquals(0, field.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
    }
}
